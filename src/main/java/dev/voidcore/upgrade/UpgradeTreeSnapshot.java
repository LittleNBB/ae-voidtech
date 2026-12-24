package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 升级树的<b>不可变规则快照</b>：经过校验、可供游戏只读消费的那一份数据。
 *
 * <p>对应 {@code docs/design/RULE_COMPONENTS_DESIGN.md} §5（组件④）。本类是规则层唯一「数据成品」，
 * 判定器（②）、外部扩展（③）与后续 GUI 都只读它，不直接读注册表原文。</p>
 *
 * <p><b>为什么要有快照而不是直接用注册表</b>（§5.2）：注册表每次查询都要过一遍全部定义，
 * 且无法表达「隔离之后的有效子集」；重载期间注册表还可能处在半更新状态。
 * 快照一次构建、多次读，并且是原子替换 —— 重载时把旧快照整体换掉即可，没有中间态。</p>
 *
 * <p><b>构造纪律</b>（§5.3）：构造器私有，唯一入口是
 * {@link #from(List, UpgradeTreeValidator.Result)}。这不是形式主义 —— 若允许任何人拿原始定义
 * 直接造快照，隔离结果就可以被绕过：被校验器判定「应隔离」的节点会重新出现在玩家可见的树里。</p>
 *
 * <p><b>不可变 = 线程安全</b>（§5.4）：所有容器在构造期一次性冻结，此后没有任何写方法。
 * 服务端构建、客户端读取、GUI 渲染线程同时持有同一个实例也不需要加锁。</p>
 *
 * <p><b>零 Minecraft / NeoForge 依赖</b>：{@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 要求规则层能在
 * 没有 MC 运行时的环境里跑完（像 {@code dag_rules.py} 一样）。节点 id 因此是 {@link String}
 * 而不是 {@code ResourceLocation}（同 {@link UpgradeNode} 的设计前提）。</p>
 */
public final class UpgradeTreeSnapshot {

    /** 通过校验的节点：id → 节点，保持首次出现顺序（与校验器的 {@code byId} 对齐）。 */
    private final Map<String, UpgradeNode> byId;

    /** 被隔离的节点 id → 原因（§5.4：不在 {@link #allNodes()} 里，但这里查得到）。 */
    private final Map<String, String> quarantined;

    /** 校验器的硬错误：{@code validation.ok() == false} 时调用方需要据此决定拒载还是继续。 */
    private final List<UpgradeTreeValidator.Issue> errors;

    /** 校验器的警告：不阻止发布，但值得记录（例如缺缓冲、孤立节点）。 */
    private final List<UpgradeTreeValidator.Issue> warnings;

    /** {@link #allNodes()} 的预计算视图（避免每次调用都重建集合）。 */
    private final Set<UpgradeNode> allNodes;

    /** 全部 root（正常情况下恰好一个；多于一个说明校验已报 {@code ROOT_COUNT}）。 */
    private final List<UpgradeNode> roots;

    /** 快照内最大的时代编号（root 的 {@code era == null} 按 0 计）。空快照为 0。 */
    private final int maxEra;

    /**
     * 快照代数：每次成功发布 +1，从 1 开始。
     *
     * <p><b>为什么需要</b>：客户端同步包要带版本号，否则客户端可能把「晚到的旧包」
     * 覆盖到「已应用的新包」上（用户裁决 §4）。服务端用它单调递增，客户端只接受更新的。</p>
     */
    private final int generation;

    /**
     * 唯一构造入口：输入必须来自 {@link UpgradeTreeValidator#validate(List)} 的产出。
     *
     * <p><b>为什么把「原始定义」和「校验结果」一起要求</b>：快照要做的事恰恰是
     * 「原始定义 ∩ 非隔离集」，单给其中任何一半都得不到这个交集 ——
     * 只给结果没有节点内容，只给定义则无从知道谁该被排除。</p>
     *
     * <p><b>{@code validation.ok() == false} 时仍然构造快照，不抛异常。</b>
     * 理由：校验器（§2.4）刻意把「整体拒载还是继续」的决定权交给调用方，
     * 而拒载策略是按来源分级的（{@code docs/design/PREREQUISITE_MODEL.md} §7.2：内置数据出错应拒载，
     * 第三方数据出错应隔离）。数据加载器要在<b>拿到快照和错误列表之后</b>才能做出这个判断；
     * 如果这里抛异常，加载器就只能靠 try/catch 去还原「到底哪几条错」，错误码也丢了。
     * 所以这里把 {@link #errors()} 原样存下来，由 {@link #ok()} 暴露给调用方检查：
     * 严格模式（内置数据）看到 {@code ok() == false} 就拒载，宽松模式可以只用未隔离的子集。
     * 注意内置节点出错时 {@code quarantine} 是空的（校验器不隔离内置节点），
     * 所以这种情况下快照<b>确实会包含出错节点</b> —— 这正是 {@link #errors()} 必须存在的原因。</p>
     *
     * @param allNodes   原始节点定义（可含被隔离者；{@code null} 视为空树）
     * @param validation 校验结果（{@code null} 会被记成一条 {@code VALIDATION_MISSING} 硬错误）
     * @return 不可变快照
     */
    public static UpgradeTreeSnapshot from(List<UpgradeNode> allNodes,
                                           UpgradeTreeValidator.Result validation) {
        return new UpgradeTreeSnapshot(allNodes, validation, 1);
    }

    /**
     * 带代数地构造快照。{@code /reload} 成功发布新快照时用这个。
     *
     * @param generation 单调递增的代数（&gt;= 1），客户端据此拒绝过期包
     */
    public static UpgradeTreeSnapshot from(List<UpgradeNode> allNodes,
                                           UpgradeTreeValidator.Result validation,
                                           int generation) {
        return new UpgradeTreeSnapshot(allNodes, validation, generation);
    }

    private UpgradeTreeSnapshot(List<UpgradeNode> rawNodes, UpgradeTreeValidator.Result validation,
                                int generation) {
        this.generation = Math.max(1, generation);
        Map<String, String> rawQuarantine = validation == null ? Map.of() : validation.quarantine();

        // 隔离清单：过滤 null 键后逐条拷贝（Map.copyOf 会丢顺序且对 null 敏感，
        // 而这张表是「调试用」的，顺序稳定便于对照日志）。
        Map<String, String> quarantineCopy = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : rawQuarantine.entrySet()) {
            if (entry.getKey() != null) {
                quarantineCopy.put(entry.getKey(), entry.getValue());
            }
        }
        this.quarantined = Collections.unmodifiableMap(quarantineCopy);

        // 错误/警告：直接把校验器的产出存下来，不重排、不改文案 ——
        // 错误码是稳定契约（§2.3），测试与交叉验证都按码断言。
        List<UpgradeTreeValidator.Issue> errorCopy = new ArrayList<>();
        List<UpgradeTreeValidator.Issue> warningCopy = new ArrayList<>();
        if (validation == null) {
            errorCopy.add(new UpgradeTreeValidator.Issue("VALIDATION_MISSING",
                    "快照缺少校验结果：只能由 UpgradeTreeValidator.validate 的产出驱动构造", null));
        } else {
            errorCopy.addAll(validation.errors());
            warningCopy.addAll(validation.warnings());
        }
        this.errors = List.copyOf(errorCopy);
        this.warnings = List.copyOf(warningCopy);

        // 有效子集 = 原始定义 - 隔离集。按 id 建表、后者覆盖前者，
        // 与校验器内部 byId 的语义一致（同 id 重复时「最后一条」生效，键的插入位置保留首次出现的位置），
        // 这样「快照里有哪条」与「校验对象是哪条」不会出现两个真相。
        Map<String, UpgradeNode> kept = new LinkedHashMap<>();
        if (rawNodes != null) {
            for (UpgradeNode node : rawNodes) {
                if (node == null || quarantineCopy.containsKey(node.id())) {
                    continue;   // 被隔离的节点绝不进有效树（§5.4），但仍能从 quarantined() 查到
                }
                kept.put(node.id(), node);
            }
        }
        this.byId = Collections.unmodifiableMap(kept);

        this.allNodes = Collections.unmodifiableSet(new LinkedHashSet<>(kept.values()));

        List<UpgradeNode> rootList = new ArrayList<>();
        int eraMax = 0;
        for (UpgradeNode node : kept.values()) {
            if (node.role() == UpgradeNode.Role.ROOT) {
                rootList.add(node);
            }
            // eraRank() 把 root 的 null 时代折算成 0，和校验器的时代比较口径保持一致。
            eraMax = Math.max(eraMax, node.eraRank());
        }
        this.roots = List.copyOf(rootList);
        this.maxEra = eraMax;
    }

    // -----------------------------------------------------------------------
    // 查询
    // -----------------------------------------------------------------------

    /**
     * 按 id 取节点。
     *
     * <p>用 {@link Optional} 而不是返回 {@code null}：判定器几乎每一步都要问
     * 「这个前置存在吗」（悬空引用、被隔离的节点都会走到这里），
     * 返回值类型强迫调用方显式处理「不存在」，而不是让 null 一路流进 `node.layer()`。</p>
     *
     * <p>注意 {@code null} id 也返回空：读路径来自 GUI/命令的字符串，容错优于抛异常。</p>
     */
    public Optional<UpgradeNode> getNode(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(this.byId.get(id));
    }

    /**
     * 全部<b>通过校验</b>的节点（不可变，保持定义顺序）。
     *
     * <p>这个集合是判定与 GUI 的唯一数据来源：被隔离的节点不在这里（§5.4），
     * 否则玩家会看到一个永远点不亮的节点 —— 它的前置已经被判为错误了。</p>
     */
    /**
     * 用新的 generation 复制一份快照（其余内容完全不变）。
     *
     * <p><b>为什么需要它</b>：generation 必须在「成功发布」那一刻分配，
     * 而发布发生在 {@code UpgradeTreeHolder.publish} 的锁内。候选快照在
     * {@code prepare} 阶段就已构建好（那时还不知道自己会是第几版），
     * 所以发布时要能「补上版本号」而不重建整个快照。</p>
     *
     * <p>浅复制是安全的：其余所有字段本来就不可变（{@code List.copyOf} /
     * {@code unmodifiableMap}），共享引用不会互相影响。</p>
     */
    public UpgradeTreeSnapshot withGeneration(int newGeneration) {
        if (newGeneration == this.generation) {
            return this;
        }
        return new UpgradeTreeSnapshot(this, newGeneration);
    }

    private UpgradeTreeSnapshot(UpgradeTreeSnapshot original, int generation) {
        this.byId = original.byId;
        this.quarantined = original.quarantined;
        this.errors = original.errors;
        this.warnings = original.warnings;
        this.allNodes = original.allNodes;
        this.roots = original.roots;
        this.maxEra = original.maxEra;
        this.generation = Math.max(1, generation);
    }

    /**
     * 快照代数（单调递增，从 1 起）。客户端同步用它拒绝过期包。
     */
    public int generation() {
        return this.generation;
    }

    /**
     * 有效节点列表（不可变，按 id 首次出现顺序）。
     *
     * <p>与 {@link #allNodes()} 是同一份数据，两个名字是因为读法不同：
     * {@code allNodes()} 强调「全部」，{@code validNodes()} 强调「已排除隔离节点」。
     * 判定器与 Loader 用后者读起来更明确。</p>
     */
    public List<UpgradeNode> validNodes() {
        return List.copyOf(this.byId.values());
    }

    public Set<UpgradeNode> allNodes() {
        return this.allNodes;
    }

    /**
     * 某时代对应的入口节点。
     *
     * <p>判定条件严格按 {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0.1：
     * {@code eraEntry == 自己的 id}（入口自己声明）+ {@code era == 参数}。
     * 两个条件必须同时成立 —— 只看 {@code eraEntry != null} 会把「声明自己是入口但时代不同」
     * 的节点也捞出来，而这个组合本身是校验错误（{@code ERA_ENTRY_NO_ERA} / 规则 A/B）。</p>
     *
     * <p>同代多入口时取<b>后出现</b>的那个：校验器对这种数据已报 {@code ERA_ENTRY_DUPLICATE}
     * （属于硬错误，调用方应拒载），这里选后者只是为了让查询仍能给出一个可定位的结果，
     * 而不是在错误数据上再抛出第二个异常。口径与校验器的 {@code entryNodesByEra} 保持一致。</p>
     */
    public Optional<UpgradeNode> entryOf(int era) {
        UpgradeNode found = null;
        for (UpgradeNode node : this.byId.values()) {
            if (node.isEraEntry() && node.era() != null && node.era() == era) {
                found = node;
            }
        }
        return Optional.ofNullable(found);
    }

    /**
     * 被隔离的节点 id → 原因，<b>调试用</b>。
     *
     * <p>为什么不在这张表里放 {@link UpgradeNode} 对象：被隔离的节点按定义就是「不该被消费」的，
     * 把对象交出来会诱使调用方绕过 {@link #getNode(String)} 去读它。
     * 知道「谁被隔离、为什么」足够定位数据问题。</p>
     */
    public Map<String, String> quarantined() {
        return this.quarantined;
    }

    /**
     * 全部 root 节点（不可变）。
     *
     * <p>返回列表而不是单个值：正常数据里恰好一个 root（否则校验器报 {@code ROOT_COUNT}），
     * 但快照在 {@code ok() == false} 时仍然存在。返回全部比返回「第一个」更诚实 ——
     * 后者会让「有第二个 root」这件事在快照层被悄悄抹掉。</p>
     */
    public List<UpgradeNode> roots() {
        return this.roots;
    }

    /**
     * 快照内最大的时代编号；空快照返回 0。
     *
     * <p>root 的 {@code era == null} 按 0 计（{@link UpgradeNode#eraRank()}），
     * 与校验器的时代比较同一口径 —— 否则「只有 root」的树会得到 0 与 -1 两种说法。</p>
     */
    public int maxEra() {
        return this.maxEra;
    }

    /** 快照是否为空（一个有效节点都没有）。 */
    public boolean isEmpty() {
        return this.byId.isEmpty();
    }

    // -----------------------------------------------------------------------
    // 校验状态（供加载器决定拒载还是继续）
    // -----------------------------------------------------------------------

    /**
     * 是否通过校验（无硬错误）。
     *
     * <p>严格模式（处理 {@code builtin} 数据）应在 {@code false} 时拒载；
     * 宽松模式可用 {@link #allNodes()} 这个已剔除隔离节点的子集继续。
     * 决定权不在本类，所以本类既不抛异常也不自行清空。</p>
     */
    public boolean ok() {
        return this.errors.isEmpty();
    }

    /** 校验硬错误（不可变）：数据出错时加载器据此决定是否拒载。 */
    public List<UpgradeTreeValidator.Issue> errors() {
        return this.errors;
    }

    /**
     * 单条错误是否致命：只有「错误归属的节点仍在隔离表里」才豁免。
     *
     * <p>{@code nodeId == null} 表示与具体节点无关的全局错误（例如 {@code ROOT_COUNT}、
     * {@code VALIDATION_MISSING}），一律视为致命；同一隔离节点的全部错误按 id 一起豁免。
     * 警告不参与这个判断。<b>publish 与 isAvailable 共用本方法</b>，避免两处各写一份规则。</p>
     */
    private boolean isFatal(UpgradeTreeValidator.Issue issue) {
        String nodeId = issue.nodeId();
        return nodeId == null || !this.quarantined.containsKey(nodeId);
    }

    /**
     * 致命错误：不属于任何被隔离节点的硬错误，保持 {@link #errors()} 的原始诊断顺序。
     *
     * <p>与 {@link #ok()} 的区别：{@code ok()} 回答「校验器有没有报过任何硬错误」；
     * 本方法回答「这些错误里有没有仍留在有效树上的节点产生的」。被隔离节点的错误全部豁免，
     * 所以 {@code ok() == false} 并不必然意味着不可发布 —— 这正是隔离的意义。</p>
     *
     * @return 不可变列表；没有致命错误时为空表
     */
    public List<UpgradeTreeValidator.Issue> fatalErrors() {
        List<UpgradeTreeValidator.Issue> fatal = new ArrayList<>();
        for (UpgradeTreeValidator.Issue issue : this.errors) {
            if (isFatal(issue)) {
                fatal.add(issue);
            }
        }
        return List.copyOf(fatal);
    }

    /**
     * 是否存在致命错误（规则同 {@link #fatalErrors()}）。
     *
     * <p>按需短路：遇到第一条致命错误立即返回，不构建列表。{@code isAvailable()} 这类
     * 只需要布尔答案的调用方应使用本方法，而不是先物化 {@code fatalErrors()}。</p>
     */
    public boolean hasFatalErrors() {
        for (UpgradeTreeValidator.Issue issue : this.errors) {
            if (isFatal(issue)) {
                return true;
            }
        }
        return false;
    }

    /** 校验警告（不可变）：不阻止发布，用于日志与内容审查。 */
    public List<UpgradeTreeValidator.Issue> warnings() {
        return this.warnings;
    }

    @Override
    public String toString() {
        return "UpgradeTreeSnapshot{nodes=" + this.byId.size()
                + ", quarantined=" + this.quarantined.size()
                + ", errors=" + this.errors.size()
                + ", maxEra=" + this.maxEra + '}';
    }
}
