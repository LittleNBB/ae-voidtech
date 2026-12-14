package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 升级树节点的**纯数据**定义，行为基准是 {@code tools/dag_rules.py} 的 {@code Node}。
 *
 * <p><b>为什么这里用 {@link String} 而不是 {@code ResourceLocation}：</b>
 * {@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 要求规则层「能在一个没有 MC 运行时的环境里跑完」，
 * {@code docs/design/PREREQUISITE_MODEL.md} §6 又禁止规则层依赖数据加载层。
 * 一旦这个 record 引用 {@code net.minecraft.resources.ResourceLocation}，
 * 校验器就再也不能在纯 JDK 环境（单测、离线工具）里加载 —— 那时「规则层」就变成了
 * 「只能在游戏里跑的规则层」，正是 §7 要堵的那条依赖方向。
 * id 的合法性（namespace/path 格式）属于数据加载层的职责，不在这里判断。</p>
 *
 * <p><b>字段职责边界（2026-11-28 冻结，见 {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0）：</b></p>
 * <ul>
 *   <li>{@code layer} / {@code era} 是<b>设计数据</b>，由作者填写；
 *       {@link UpgradeTreeValidator} 只检查它们之间的一致性，<b>绝不反推覆盖</b>。</li>
 *   <li>{@code eraEntry} 存的是「入口节点自己的 id」，不是时代编号；
 *       要拿时代编号看 {@code era}。两者混用会让「时代2入口」这类命名影响数据语义。</li>
 *   <li>{@code source} <b>不是作者字段</b>，是加载器记录的运行时元数据
 *       （{@code builtin} / {@code datapack:<packId>}）。Codec 不应反序列化它，
 *       否则数据包作者可以自称 {@code builtin} 从而绕过隔离分级。</li>
 *   <li>{@code enabled=false} 的语义固定为「参与拓扑校验，但不进购买与效果计算」，
 *       <b>绝不能</b>被当成「已完成」。</li>
 * </ul>
 *
 * <p>{@code all} / {@code any} 只是语法糖，判定与校验统一走 {@link #effectiveGroups()}，
 * 避免两条路径迟早不一致（{@code docs/design/PREREQUISITE_MODEL.md} §2.4）。</p>
 *
 * <h2>⚠ 已登记的架构取舍：{@code costs} 打破了「零 MC 依赖」（2026-11-28）</h2>
 *
 * <p><b>事实</b>：{@code costs} 的元素类型 {@link dev.voidcore.logic.CostEntry} 持有
 * {@code ResourceLocation} / {@code TagKey} / {@code ItemStack}（{@code CostEntry.java}
 * 的 import 段），于是本类从「纯数据」变成了「间接依赖 {@code net.minecraft.*}」。
 * 上面那段「为什么这里用 {@link String} 而不是 {@code ResourceLocation}」的理由，
 * <b>对 {@code costs} 已经不再成立</b>——本类现在无法在零 MC classpath 下构造。</p>
 *
 * <p><b>受影响的是哪条约束</b>：{@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 的验收标准
 * 「Java 校验器能在一个没有 MC 运行时的环境里跑完」，以及 {@code build.gradle}
 * 里「test 源集零 Minecraft 依赖」这条纪律（该处注释明确写了不要给 test 加 MC 依赖）。</p>
 *
 * <p><b>这条破坏目前是「潜伏」的，不是立刻爆炸的</b> —— 实测结果（{@code testCompileClasspath}
 * 与 {@code testRuntimeClasspath} 都只有 JUnit，没有 MC）：
 * <ul>
 *   <li>{@code compileTestJava} 与全部测试<b>仍然通过</b>，因为 record 字段是
 *       {@code List<CostEntry>}，擦除后签名里只剩 {@code List}，类加载器无需解析
 *       {@code ResourceLocation}；而且现有测试里<b>没有任何一个真正构造 {@code CostEntry}</b>
 *       （{@code CostEntryCodecTest} 只访问 {@code MAX_COUNT} 这个编译期常量，
 *       并明确记录「连构造都要先解析 {@code ResourceLocation}」）。</li>
 *   <li>一旦有测试写出 {@code CostEntry.ofItem(...)} / {@code tagKey()} / {@code expand()}
 *       这类真正用到 {@code ResourceLocation} 的代码，就<b>编译期报「找不到符号」</b>；
 *       而若只是让含成本项的节点参与 {@code equals} / {@code hashCode}（record 会逐字段比较，
 *       非空列表才逐元素触发），则可能在运行期抛 {@code NoClassDefFoundError}。</li>
 * </ul>
 * 也就是说：本类不再「保证」离线可用，只是「离线时暂时没被触发」。后续任何用到成本的
 * 单测都必须自带 MC 类型（或改用下面说的 {@code CostSpec} 拆分），不能再假定零 MC 可用。</p>
 *
 * <p><b>为什么还是这样加了</b>：成本是节点定义的一部分（{@code docs/design/UPGRADE_COST_DESIGN.md} §1
 * 把 {@code costs} 放在节点 JSON 里），而支付与加载期诊断都按节点取成本；
 * 若把成本挂在节点之外，就出现了「同一份节点数据分两处存放」的第二个真相。
 * 用 {@code CostEntry} 而不是这里自定义一个纯 record，是为了让
 * {@code Payments} / 校验器拿到的就是同一个类型，不必在边界上再转一次。</p>
 *
 * <p><b>如果日后要恢复纯度</b>，正解是抽一个纯 JDK 的 {@code CostSpec(ResourceLocation→String)}
 * 放在规则层，由 {@code CostEntry} 与之互转；但那属于独立重构，不在本次改动范围。</p>
 *
 * @param id       节点身份（全局唯一，存档按它存等级）
 * @param layer    垂直层级；所有依赖边必须满足 {@code layer(目标) > layer(前置)}
 * @param kind     节点内容类型
 * @param role     拓扑角色；<b>不参与效果分类</b>
 * @param pacing   机制节奏定位；只影响校验器判定（数值缓冲）
 * @param all      全部满足（语法糖，展开为 {@code minRequired = size()}）
 * @param any      至少一个（语法糖，展开为 {@code minRequired = 1}）
 * @param groups   N of M 条件组
 * @param notNodes 否定条件；第一版只允许表达「该节点未达某等级」
 * @param costs    购买成本（{@code item} / {@code tag} + 数量）。
 *                 <b>Phase 3 起只用下标 0</b>：节点是一次性购买，故只有一份价格。
 *                 空表 = 纯前置条件节点，不等于免费（见 {@code docs/design/UPGRADE_COST_DESIGN.md} §1）
 * @param enabled  是否参与实际游戏
 * @param era      时代编号（严格递增）；root 用 {@code null}
 * @param eraEntry 本节点是哪个时代的入口（值是入口节点自己的 id）；非入口为 {@code null}
 * @param note     备注（禁用节点应说明原因）
 * @param source   运行时元数据：{@code builtin} / {@code datapack:<packId>}
 * @param effects  本节点声明升级效果（2026-11-29 Step 2 新增）。
 *                 <b>空列表是合法的</b>（纯拓扑节点，如 root），旧 JSON 缺这个字段
 *                 同样解析成空列表 —— 见 {@code UpgradeNodeCodec} 的
 *                 {@code optionalFieldOf("effects", List.of())}。
 */
public record UpgradeNode(
        String id,
        int layer,
        Kind kind,
        Role role,
        Pacing pacing,
        List<String> all,
        List<String> any,
        List<PrereqGroup> groups,
        List<String> notNodes,
        List<dev.voidcore.logic.CostEntry> costs,
        boolean enabled,
        Integer era,
        String eraEntry,
        String note,
        String source,
        List<dev.voidcore.modifier.NodeEffect> effects,
        /**
         * 设计侧分类的<b>原始字符串</b>（{@code null} = JSON 里没写）。
         *
         * <p><b>为什么存 String 而不是 {@link Category} 枚举</b>：加载期必须能区分
         * 「没写」与「写错了」——前者是合法的旧数据包（警告），后者是作者错误
         * （错误 + 隔离该节点）。若直接反序列化成枚举，未知值会变成 {@code null}，
         * 两种情况就混在一起，作者永远不知道自己拼错了。</p>
         *
         * <p>这与 {@code NodeEffect} 存 {@code op} 字符串的理由完全一致
         * （见 {@code NodeEffect} 的类注释）。解码成枚举用 {@link #category()}。</p>
         */
        String categoryRaw) {

    /**
     * 规范化：列表永不为 {@code null} 且不可变，保证 record 的「不可变」承诺成立；
     * {@code note} / {@code source} 在 Python 侧有默认值（{@code ""} / {@code "builtin"}），
     * Java record 缺省为 {@code null}，这里补齐默认值 —— 这样两侧对同一份输入的行为一致。
     *
     * <p>注意：这里<b>只</b>补运行时默认值与容器规范化，
     * 不碰 {@code layer} / {@code era} / {@code role} 等设计数据（那是作者的选择）。</p>
     */
    public UpgradeNode {
        Objects.requireNonNull(id, "id 不能为空");
        all = copy(all);
        any = copy(any);
        groups = copy(groups);
        notNodes = copy(notNodes);
        costs = copy(costs);
        note = note == null ? "" : note;
        source = source == null ? "builtin" : source;
        // effects 同理：null / 空都规范化成不可变空列表。
        // 旧 JSON 没有这个字段时 Codec 给 List.of()，第三方数据包也走这条路径，
        // 所以「缺 effects」永远不会变成解析失败。
        effects = copy(effects);
        // categoryRaw：null / 空白一律规范化成 null（= 没写）。
        // 空串来自「作者写了 ""」，它与「没写」在实践中同义，没必要区分。
        categoryRaw = (categoryRaw == null || categoryRaw.isBlank()) ? null : categoryRaw.trim();
    }

    /**
     * 解析后的设计侧分类；{@code null} = 没写<b>或</b>写错了。
     *
     * <p>要区分这两种情况请用 {@link #categoryRaw()}：非 null 而本方法返回 null，
     * 就是「写错了」。校验器正是这样判断的。</p>
     */
    public Category category() {
        return Category.fromId(this.categoryRaw);
    }

    /**
     * 一次性购买的索要成本；{@code null} = 免费节点（纯前置 / 解锁类）。
     *
     * <p><b>Phase 3：节点一次可买，所以只有</b>{@code costs.get(0)}<b> 有意义</b>。
     * {@code costs.size() > 1} 是作者错误（旧的多级成本表没裁），由
     * {@code UpgradeTreeValidator} 报 {@code COST_COUNT_INVALID}。</p>
     *
     * <p>这里对 {@code size() > 1} 只取第 0 项、不抛异常：
     * 加载期已经报过错，运行期不该因为一份坏数据让整个核心停摆。
     * 与「隔离该节点」的处置相比，这条路径更温和，且症状可见（成本只收了第一项）。</p>
     */
    public dev.voidcore.logic.CostEntry singleCost() {
        return this.costs.isEmpty() ? null : this.costs.get(0);
    }

    /** 本节点是否已购买（{@code true} 即生效；等级概念已退役）。 */
    public static boolean isPurchased(dev.voidcore.logic.UpgradeLevels levels, String nodeId) {
        return levels != null && nodeId != null
                && levels.levelOf(dev.voidcore.logic.NodeIds.idOf(nodeId)) >= 1;
    }

    /**
     * 兼容旧 17 参构造（M2-060 之前的所有调用点，含测试）。
     *
     * <p><b>Phase 3：`maxLevel` 参数仍接受但被忽略。</b>
     * 保留这个签名是为了让旧调用点不必在同一提交里全部改写 ——
     * 但语义已经变成「节点一次可买」，传进来的任何值都不再影响行为。
     * 逐步清理后用 {@code -Xlint:deprecation} 找出残留调用点。</p>
     *
     * @deprecated 新代码请用不带 {@code maxLevel} 的构造器
     */
    @Deprecated
    public UpgradeNode(String id, int layer, Kind kind, Role role, Pacing pacing,
                       List<String> all, List<String> any, List<PrereqGroup> groups,
                       List<String> notNodes, List<dev.voidcore.logic.CostEntry> costs,
                       int maxLevel, boolean enabled, Integer era, String eraEntry,
                       String note, String source,
                       List<dev.voidcore.modifier.NodeEffect> effects) {
        this(id, layer, kind, role, pacing, all, any, groups, notNodes, costs,
                enabled, era, eraEntry, note, source, effects,
                (String) null);
    }

    /**
     * 便捷构造：直接给枚举（测试与内部构造用）。
     *
     * @deprecated 新代码请用不带 {@code maxLevel} 的构造器
     */
    @Deprecated
    public UpgradeNode(String id, int layer, Kind kind, Role role, Pacing pacing,
                       List<String> all, List<String> any, List<PrereqGroup> groups,
                       List<String> notNodes, List<dev.voidcore.logic.CostEntry> costs,
                       int maxLevel, boolean enabled, Integer era, String eraEntry,
                       String note, String source,
                       List<dev.voidcore.modifier.NodeEffect> effects,
                       Category category) {
        this(id, layer, kind, role, pacing, all, any, groups, notNodes, costs,
                enabled, era, eraEntry, note, source, effects,
                category == null ? null : category.id());
    }

    /**
     * 兼容旧 16 参构造（Step 2 之前的所有调用点，含测试）。
     *
     * @deprecated 新代码请用不带 {@code maxLevel} 的构造器
     */
    @Deprecated
    public UpgradeNode(String id, int layer, Kind kind, Role role, Pacing pacing,
                       List<String> all, List<String> any, List<PrereqGroup> groups,
                       List<String> notNodes, List<dev.voidcore.logic.CostEntry> costs,
                       int maxLevel, boolean enabled, Integer era, String eraEntry,
                       String note, String source) {
        this(id, layer, kind, role, pacing, all, any, groups, notNodes, costs,
                enabled, era, eraEntry, note, source,
                List.<dev.voidcore.modifier.NodeEffect>of(), (String) null);
    }

    /**
     * <p><b>Phase 3 无需额外构造器</b>：record 的<b>规范构造器</b>本来就是
     * 「无 {@code maxLevel}」的那一版（字段已删）。新代码直接用它即可。</p>
     */

    /** Phase 3 便捷版：给 {@link Category} 枚举而不是原始字符串。 */
    public UpgradeNode(String id, int layer, Kind kind, Role role, Pacing pacing,
                       List<String> all, List<String> any, List<PrereqGroup> groups,
                       List<String> notNodes, List<dev.voidcore.logic.CostEntry> costs,
                       boolean enabled, Integer era, String eraEntry,
                       String note, String source,
                       List<dev.voidcore.modifier.NodeEffect> effects,
                       Category category) {
        this(id, layer, kind, role, pacing, all, any, groups, notNodes, costs,
                enabled, era, eraEntry, note, source, effects,
                category == null ? null : category.id());
    }

    private static <T> List<T> copy(List<T> src) {
        return src == null || src.isEmpty() ? List.of() : List.copyOf(src);
    }

    /**
     * 所有前置 id（去重保序）。对应 {@code dag_rules.py: Node.all_prereq_ids}。
     *
     * <p><b>为什么去重：</b>同一个 id 同时出现在 {@code all} 与 {@code groups} 里时，
     * 若不去重，拓扑规则（{@code NOT_UPWARD} / {@code DANGLING}）会对同一条边报两次错，
     * 让「一条边一条信息」的对照关系失效。</p>
     *
     * <p>刻意<b>不</b>包含 {@code notNodes}：{@code not} 是排除条件，不是出边，
     * 不参与向上规则、不可达性与时代边界判定（{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0.3）。</p>
     */
    public List<String> allPrereqIds() {
        Set<String> ordered = new LinkedHashSet<>();
        ordered.addAll(all);
        ordered.addAll(any);
        for (PrereqGroup group : groups) {
            ordered.addAll(group.nodes());
        }
        return List.copyOf(ordered);
    }

    /**
     * 把 {@code all} / {@code any} 展开成统一的 group 列表。
     * 对应 {@code dag_rules.py: Node.effective_groups}。
     *
     * <p><b>为什么必须展开：</b>{@code docs/design/PREREQUISITE_MODEL.md} §2.4 —— 判定实现只走
     * {@code groups} 一套逻辑。否则 {@code all} 会走出第二条分支，迟早出现
     * 「{@code all} 忘了检查节点是否存在」这类只在一处出现的 bug。</p>
     *
     * <p>顺序与 Python 一致：显式 {@code groups} 在前，{@code all} 组、{@code any} 组依次追加。</p>
     */
    public List<UpgradeNode.PrereqGroup> effectiveGroups() {
        List<PrereqGroup> out = new ArrayList<>(groups.size() + 2);
        out.addAll(groups);
        if (!all.isEmpty()) {
            out.add(new PrereqGroup(all, all.size()));
        }
        if (!any.isEmpty()) {
            out.add(new PrereqGroup(any, 1));
        }
        return List.copyOf(out);
    }

    /**
     * 是否有任何前置条件。对应 {@code dag_rules.py: Node.has_any_prereq}。
     *
     * <p>空前置 ≠ 节点已完成（{@code docs/design/PREREQUISITE_MODEL.md} §3.1）：
     * 空前置只表示「没有解锁门槛，可以购买」，与「已支付并拥有」是两件事。
     * 本方法只回答「有没有门槛」，不回答「能不能买」。</p>
     */
    public boolean hasAnyPrereq() {
        return !all.isEmpty() || !any.isEmpty() || !groups.isEmpty();
    }

    /**
     * 时代排序键：{@code era == null}（root）视为 0。
     * 对应 {@code dag_rules.py: Node.era_rank}。
     */
    public int eraRank() {
        return era == null ? 0 : era;
    }

    /**
     * 本节点是否声明自己是某个时代的入口（{@code eraEntry} 指向自己）。
     * 对应 {@code dag_rules.py: Node.is_era_entry}。
     */
    /**
     * 显示名 lang key，例如 {@code voidcore.upgrade.bandwidth}。
     *
     * <p>沿用旧约定（{@code voidcore.upgrade.<id>}）而不是新增 JSON 字段：
     * 迁移的目标是「换数据来源」而不是「改文案体系」，lang 文件里已有的条目要能继续用。</p>
     */
    public String nameKey() {
        return "voidcore.upgrade." + id;
    }

    public boolean isEraEntry() {
        return eraEntry != null && eraEntry.equals(id);
    }

    /** 节点内容类型（{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0 的 {@code kind}）。 */
    public enum Kind {
        ROOT("root"),
        NUMERIC("numeric"),
        SYSTEM("system"),
        CONTENT("content"),
        RULE("rule");

        private final String id;

        Kind(String id) {
            this.id = id;
        }

        /** JSON 里的稳定写法，供后续 Codec 反序列化使用。 */
        public String id() {
            return id;
        }

        /** 由 JSON 字符串取枚举；未知取值返回 {@code null}，由加载层决定是报错还是兜底。 */
        public static Kind fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "root" -> ROOT;
                case "numeric" -> NUMERIC;
                case "system" -> SYSTEM;
                case "content" -> CONTENT;
                case "rule" -> RULE;
                default -> null;
            };
        }
    }

    /**
     * 拓扑角色（{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.1 的 {@code topologyRole}）。
     *
     * <p>只影响拓扑表达与 UI 连线形态，<b>不参与效果分类</b>：换角色不该改变节点能做什么。</p>
     */
    public enum Role {
        ROOT("root"),
        MAINLINE("mainline"),
        BRANCH("branch"),
        SUB_BRANCH("sub_branch"),
        JUNCTION("junction"),
        LEAF_REWARD("leaf_reward");

        private final String id;

        Role(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Role fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "root" -> ROOT;
                case "mainline" -> MAINLINE;
                case "branch" -> BRANCH;
                case "sub_branch" -> SUB_BRANCH;
                case "junction" -> JUNCTION;
                case "leaf_reward" -> LEAF_REWARD;
                default -> null;
            };
        }
    }

    /**
     * 设计侧分类（2026-11-29 用户裁决：保留）。
     *
     * <h2>它是什么</h2>
     * <p>给<b>设计者与数据包作者</b>看的「这条升级属于哪个设计方向」标签。
     * 四个取值对应设计方向：吞吐、联系度、输出、便利。</p>
     *
     * <h2>它不是什么（四条独立，逐条裁决）</h2>
     * <ul>
     *   <li><b>不决定拓扑</b>——连接关系由 {@code prerequisites} + {@code layer} 决定，
     *       与 {@link Role} 无关，也与本字段无关；</li>
     *   <li><b>不决定游戏机制</b>——那是 {@link Kind} 的职责；</li>
     *   <li><b>不参与数值计算</b>——效果只由 {@code effects} 里的因子贡献决定；</li>
     *   <li><b>不在玩家 GUI 显示</b>——{@code ROADMAP}` D15 明确「玩家不可见」。</li>
     * </ul>
     *
     * <p><b>因此本字段缺失不影响任何行为</b>：{@code null} 是合法的，
     * 只为兼容 M2-060 之前的数据包；校验器给它一条 {@code CATEGORY_MISSING} 警告
     * （提醒作者补上），而不是错误。</p>
     *
     * <p><b>为什么不做成必填</b>：必填会让所有既有数据包（含第三方附属）在升级后
     * 直接解析失败。用户裁决明确要求「缺失时兼容旧数据，并给出适当警告」。</p>
     */
    public enum Category {
        /** 吞吐方向：提高核心的处理能力。 */
        THROUGHPUT("throughput"),
        /** 联系度方向：提高联系度本身的价值（不是提高联系度数值）。 */
        CONTACT("contact"),
        /** 输出方向：提高虚空能获取基数或能量转换效率。 */
        OUTPUT("output"),
        /** 便利方向：自动化、队列、信息展示等不直接提升产能的。 */
        CONVENIENCE("convenience");

        private final String id;

        Category(String id) {
            this.id = id;
        }

        /** JSON 里的稳定写法。 */
        public String id() {
            return id;
        }

        /**
         * 由 JSON 字符串取枚举；未知取值返回 {@code null}。
         *
         * <p>与 {@link Kind#fromId} 一致：解析层不兜底，由调用方决定报错还是忽略。
         * 这里<b>必须</b>报错（用户裁决：非法分类值应明确报错并隔离该节点）——
         * 静默当作{@code null}会让「写错一个字母」变成「节点没有分类」，
         * 而作者以为自己写了。</p>
         */
        public static Category fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "throughput" -> THROUGHPUT;
                case "contact" -> CONTACT;
                case "output" -> OUTPUT;
                case "convenience" -> CONVENIENCE;
                default -> null;
            };
        }
    }

    /**
     * 机制节奏定位（{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §3）。
     *
     * <p><b>为什么它必须独立于 {@code kind} / {@code role}：</b>它只影响
     * 「两个 {@code major_mechanism} 之间是否需要 {@code numeric_progression} 缓冲」
     * 这一条校验（见 {@code dag_rules.py: rule_pacing_buffer}），
     * 混进内容分类后就会变成「为了通过校验而改节点类型」。
     */
    public enum Pacing {
        MAJOR_MECHANISM("major_mechanism"),
        MINOR_UNLOCK("minor_unlock"),
        NUMERIC_PROGRESSION("numeric_progression"),
        MILESTONE("milestone");

        private final String id;

        Pacing(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Pacing fromId(String id) {
            if (id == null) {
                return null;
            }
            return switch (id) {
                case "major_mechanism" -> MAJOR_MECHANISM;
                case "minor_unlock" -> MINOR_UNLOCK;
                case "numeric_progression" -> NUMERIC_PROGRESSION;
                case "milestone" -> MILESTONE;
                default -> null;
            };
        }
    }

    /**
     * N of M 条件组（{@code docs/design/PREREQUISITE_MODEL.md} §2）。
     *
     * <p>{@code all} / {@code any} 解析后也变成这个类型：
     * {@code all -> minRequired = nodes.size()}，{@code any -> minRequired = 1}。
     * 于是校验与判定只有一套逻辑（{@code 1 <= minRequired <= nodes.size()}）。</p>
     *
     * @param nodes       候选节点 id（组内不应重复）
     * @param minRequired 需要满足的个数，必须 ≥ 1
     */
    public record PrereqGroup(List<String> nodes, int minRequired) {

        public PrereqGroup {
            nodes = nodes == null || nodes.isEmpty() ? List.of() : List.copyOf(nodes);
        }
    }
}
