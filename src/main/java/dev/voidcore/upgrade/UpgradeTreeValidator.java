package dev.voidcore.upgrade;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.voidcore.logic.CostEntry;

/**
 * 升级树定义的校验器，<b>行为基准是 {@code tools/dag_rules.py}</b>（逐条对照翻译）。
 *
 * <p><b>为什么是纯函数类：</b>{@code docs/design/RULE_COMPONENTS_DESIGN.md} §7 与
 * {@code docs/design/PREREQUISITE_MODEL.md} §6 把「规则层不得依赖数据加载层 / GUI / 命令 / 网络」
 * 定为架构硬约束（GameStages 的真实模块环就是反例）。
 * 于是本类<b>零</b> {@code net.minecraft.*} / {@code net.neoforged.*} 引用：
 * 不读注册表、不写文件、不碰玩家状态、不改任何全局量。
 * 代价是节点 id 用 {@link String} 表示 —— 这正是 {@link UpgradeNode} 的设计前提，
 * 也让本类能在纯 JDK 单测里跑完（§9 验收标准 3/4）。</p>
 *
 * <p><b>三条不可违反的行为约束：</b></p>
 * <ol>
 *   <li><b>不自动修正</b>：{@code layer} / {@code era} 是作者填的设计数据，
 *       本类只检查一致性，<b>绝不</b>反推后覆盖作者的值（{@code docs/design/RULE_COMPONENTS_DESIGN.md} §2.4）。</li>
 *   <li><b>不删边</b>：发现环只把节点写进 {@link Result#quarantine()}，
 *       不修改任何节点的前置列表 —— 删边可能把「三前置」变成「免费解锁」
 *       （{@code docs/design/PREREQUISITE_MODEL.md} §7）。</li>
 *   <li><b>错误码稳定</b>：与 Python 版保持<b>同一批字符串</b>，
 *       这样两侧可以拿同一份测试数据交叉验证（§2.5），测试也只按码断言、不依赖文案。</li>
 * </ol>
 *
 * <p>输入是 {@code List<UpgradeNode>}（原始定义，含 {@code source} 元数据），
 * 输出是 {@link Result}：错误 / 警告 / 隔离 / 可达集。
 * 是否「整体拒载」由调用方按 {@code source} 决定（内置数据出错应拒载，
 * 第三方数据出错应隔离），本类不替调用方做这个决定。</p>
 */
public final class UpgradeTreeValidator {

    /** {@code source} 的合法前缀（{@code dag_rules.py: rule_source_is_runtime}）。 */
    private static final String SOURCE_BUILTIN = "builtin";
    private static final String SOURCE_DATAPACK_PREFIX = "datapack";

    private UpgradeTreeValidator() {
        // 纯静态工具类：禁止实例化，避免有人以为它可以持有状态。
    }

    /**
     * 一条校验信息。
     *
     * <p><b>为什么没有 {@code level} 字段：</b>级别已由它落在
     * {@link Result#errors()} 还是 {@link Result#warnings()} 里表达，
     * 再存一份就会给「同一条信息出现在两个列表里」留下口子。</p>
     *
     * @param code    稳定错误码（与 Python 版完全相同）
     * @param message 人类可读说明
     * @param nodeId  相关节点 id；{@code null} 表示与具体节点无关（如 {@code ROOT_COUNT}）
     */
    public record Issue(String code, String message, String nodeId) {
    }

    /**
     * 校验结果。
     *
     * <p>{@code quarantine} 是「应被隔离的节点 → 原因」：只装第三方（非 {@code builtin}）节点，
     * 因为内置数据出错的处理是<b>整体拒载</b>而不是隔离（{@code docs/design/PREREQUISITE_MODEL.md} §7.2）。</p>
     *
     * <p>{@code reachable} 与 Python 的 {@code reachable_all} 对齐：<b>含禁用节点</b>，
     * 因为可达性是拓扑事实，与「是否参与游戏」是两个维度。
     * 需要「可达且启用」的集合请用 {@link #reachableEnabled(Result, List)}。</p>
     *
     * @param errors     硬错误，任一存在即整体不可发布
     * @param warnings   警告，不阻止发布
     * @param quarantine 应隔离的节点 id → 原因
     * @param reachable  从 root 出发可达的全部节点 id（含禁用）
     */
    public record Result(
            List<Issue> errors,
            List<Issue> warnings,
            Map<String, String> quarantine,
            Set<String> reachable) {

        /** 规范化：四个容器都不可变，快照可以安全地长期持有与跨线程读。 */
        public Result {
            errors = errors == null ? List.of() : List.copyOf(errors);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            quarantine = quarantine == null
                    ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(quarantine));
            reachable = reachable == null
                    ? Set.of()
                    : Collections.unmodifiableSet(new LinkedHashSet<>(reachable));
        }

        /** 是否通过（无硬错误）。 */
        public boolean ok() {
            return errors.isEmpty();
        }

        /** 是否出现过某错误码（测试按码断言，不依赖文案）。 */
        public boolean hasError(String code) {
            for (Issue issue : errors) {
                if (issue.code().equals(code)) {
                    return true;
                }
            }
            return false;
        }

        /** 是否出现过某警告码。 */
        public boolean hasWarning(String code) {
            for (Issue issue : warnings) {
                if (issue.code().equals(code)) {
                    return true;
                }
            }
            return false;
        }

        /** 全部错误码（保持顺序，用于交叉验证 Python 与 Java 的结果是否一致）。 */
        public List<String> errorCodes() {
            List<String> out = new ArrayList<>(errors.size());
            for (Issue issue : errors) {
                out.add(issue.code());
            }
            return out;
        }

        /** 全部警告码。 */
        public List<String> warningCodes() {
            List<String> out = new ArrayList<>(warnings.size());
            for (Issue issue : warnings) {
                out.add(issue.code());
            }
            return out;
        }
    }

    /**
     * 主入口：跑全部规则。对应 {@code dag_rules.py: validate}。
     *
     * <p>顺序与 Python 版一致。<b>顺序有意义</b>：隔离计算必须在可达性之前，
     * 否则被隔离的节点会被误报成 {@code UNREACHABLE_ENABLED}。</p>
     *
     * @param nodes 原始节点定义（不可为 {@code null}；允许为空列表 —— 空树会报 {@code ROOT_COUNT}）
     * @return 校验结果（不可变）
     */
    public static Result validate(List<UpgradeNode> nodes) {
        // 与 Python 的 {n.id: n} 一致：同 id 重复时后者覆盖前者，但键的插入位置保留首次出现的顺序
        //（LinkedHashMap.put 的语义与 Python dict 相同，后续所有遍历顺序才与 Python 对齐）。
        Map<String, UpgradeNode> byId = new LinkedHashMap<>();
        if (nodes != null) {
            for (UpgradeNode node : nodes) {
                if (node != null) {
                    byId.put(node.id(), node);
                }
            }
        }

        List<Issue> errors = new ArrayList<>();
        List<Issue> warnings = new ArrayList<>();

        // 前置形状 → 引用完整性 → 拓扑 → 时代 → 其他（与 Python 的调用顺序一一对应）
        rulePrereqShape(errors, byId);
        rulePrereqRefs(errors, byId);
        rulePrereqNot(errors, warnings, byId);
        ruleSourceIsRuntime(errors, byId);
        ruleRoot(errors, warnings, byId);
        ruleUpward(errors, byId);
        ruleCycle(errors, byId);
        ruleEraEntryValidity(errors, byId);
        ruleEraBoundary(errors, byId);
        ruleEraEntryOrBranch(errors, byId);
        rulePacingBuffer(warnings, byId);
        ruleLeaf(warnings, byId);
        ruleOrphan(warnings, byId);
        ruleDisabledNote(warnings, byId);
        // 成本表规则：Java 侧新增（Python 基准 dag_rules.py 尚无对应实现），
        // 放在最后是为了不打乱已有错误码的输出顺序（两侧交叉验证按码顺序比对）。
        ruleCosts(errors, warnings, byId);
        // 2026-11-29 Step 2：升级效果（effects）规则。同样放最后，理由同上。
        ruleEffects(errors, warnings, byId);
        // M2-060：设计侧分类（category）。同样放最后。
        ruleCategory(errors, warnings, byId);

        Map<String, String> quarantine = computeQuarantine(byId);
        Set<String> reachable = computeReachability(errors, warnings, byId, quarantine);

        return new Result(errors, warnings, quarantine, reachable);
    }

    // -----------------------------------------------------------------------
    // 升级效果（effects）—— 2026-11-29 Step 2
    // -----------------------------------------------------------------------

    /**
     * 校验节点声明的升级效果。
     *
     * <h2>四条规则（用户裁决）</h2>
     * <ol>
     *   <li><b>未知因子 ID</b> → {@code UNKNOWN_FACTOR}，<b>隔离该节点</b>；</li>
     *   <li><b>不允许的 operation</b>（含无法解析的 op）→ {@code FACTOR_OP_NOT_ALLOWED} /
     *       {@code INVALID_FACTOR_OP}，<b>隔离该节点</b>；</li>
     *   <li><b>非有限值</b>（NaN / Infinity）→ {@code FACTOR_NON_FINITE}，<b>隔离该节点</b>；</li>
     *   <li><b>超出范围</b> → {@code FACTOR_OUT_OF_RANGE}，<b>警告并夹取</b>，不隔离。</li>
     * </ol>
     *
     * <h2>为什么一个效果非法就隔离整个节点</h2>
     * <p>用户明确要求：「如果一个节点有多个效果，其中一个效果非法，必须明确采用整节点隔离，
     * <b>不能只丢掉非法效果后继续让节点生效</b>。」</p>
     *
     * <p>理由：节点的多个效果通常是一个整体（「+1 吞吐 且 +50% 输出」）。
     * 丢掉一半会让玩家买到半个东西，而他付的是全额成本 —— 这比买不到更糟，
     * 因为玩家<b>看不出</b>自己少了什么。</p>
     *
     * <h2>与既有 quarantine 的关系</h2>
     * <p>既有机制里 {@code builtin} 节点出错走「整体拒载」，第三方才逐个隔离。
     * 但<b>效果错误对两者一视同仁</b>：内置节点的效果写错同样只隔离该节点，
     * 因为一个内置节点的效果坏掉不足以让整棵树失去意义 —— 隔离它，
     * 其余节点照常可用，玩家只是少一个升级项。这比「整棵树不可用」温和得多。</p>
     *
     * <p>「隔离」的落地方式：把节点写进 {@link #EFFECT_QUARANTINE}。
     * 该集合由 {@code computeQuarantine} 合并进正式的 quarantine 表。</p>
     */
    private static void ruleEffects(List<Issue> errors, List<Issue> warnings,
                                    Map<String, UpgradeNode> byId) {
        EFFECT_QUARANTINE.clear();

        for (UpgradeNode node : byId.values()) {
            List<dev.voidcore.modifier.NodeEffect> effects = node.effects();
            if (effects == null || effects.isEmpty()) {
                continue;   // 旧 JSON / 纯拓扑节点：合法，什么都不报
            }

            String firstFatal = null;
            for (dev.voidcore.modifier.NodeEffect effect : effects) {
                if (effect == null) {
                    continue;
                }
                dev.voidcore.modifier.NodeEffect.Validation v = effect.validate();
                if (v.ok()) {
                    continue;
                }
                if (v.fatal()) {
                    String code = switch (v.issue()) {
                        case UNKNOWN_FACTOR -> "UNKNOWN_FACTOR";
                        case INVALID_OP -> "INVALID_FACTOR_OP";
                        case OP_NOT_ALLOWED -> "FACTOR_OP_NOT_ALLOWED";
                        case NON_FINITE_VALUE -> "FACTOR_NON_FINITE";
                        case OUT_OF_RANGE -> "FACTOR_OUT_OF_RANGE";  // 不会走到（非 fatal）
                    };
                    err(errors, code,
                            "节点 " + node.id() + " 的效果 " + effect.describe()
                                    + " 非法：" + v.message() + " —— 该节点已被隔离"
                                    + "（同一节点的其它效果一并失效，不会只生效一部分）",
                            node.id());
                    if (firstFatal == null) {
                        firstFatal = v.message();
                    }
                } else {
                    // 越界：警告 + 夹取（FactorContribution 展开时会 clamp）
                    warn(warnings, "FACTOR_OUT_OF_RANGE",
                            "节点 " + node.id() + " 的效果 " + effect.describe()
                                    + "：" + v.message(),
                            node.id());
                }
            }

            if (firstFatal != null) {
                EFFECT_QUARANTINE.put(node.id(), "升级效果非法：" + firstFatal);
            }
        }
    }

    // -----------------------------------------------------------------------
    // 设计侧分类（category）—— 2026-11-29 M2-060 用户裁决
    // -----------------------------------------------------------------------

    /**
     * 校验节点的 {@code category}（设计侧分类）。
     *
     * <h2>两条规则的严重性不同（用户裁决）</h2>
     * <ul>
     *   <li><b>缺失</b>（{@code categoryRaw == null}）→ {@code CATEGORY_MISSING} <b>警告</b>。
     *       老数据包没有这个字段是正常的，不能因此让节点不可用 ——
     *       用户明确要求「缺失时兼容旧数据，并给出适当警告」。</li>
     *   <li><b>非法值</b>（写了但解析不出）→ {@code CATEGORY_INVALID} <b>错误并隔离该节点</b>。
     *       作者写了一个不存在的分类，说明他以为那个分类有效；
     *       静默当作「没写」会让他永远不知道自己拼错了。</li>
     * </ul>
     *
     * <h2>为什么能区分两者</h2>
     * <p>{@link UpgradeNode} 同时保留了原始串 {@code categoryRaw()} 与解析结果
     * {@code category()}。判断式是：</p>
     * <pre>
     *   raw == null        → 没写（警告）
     *   raw != null, cat == null → 写错（错误 + 隔离）
     *   cat != null        → 合法
     * </pre>
     * <p>如果只存枚举（未知值变成 null），这两种情况就混在一起了 ——
     * 这正是 {@code NodeEffect} 存 {@code op} 字符串的同一个理由。</p>
     */
    private static void ruleCategory(List<Issue> errors, List<Issue> warnings,
                                     Map<String, UpgradeNode> byId) {
        CATEGORY_QUARANTINE.clear();

        // 合法值列表放进诊断信息：作者看到「允许的是 …」能直接改对。
        String allowed = java.util.Arrays.stream(UpgradeNode.Category.values())
                .map(UpgradeNode.Category::id).sorted()
                .collect(java.util.stream.Collectors.joining(" / "));

        for (UpgradeNode node : byId.values()) {
            String raw = node.categoryRaw();

            if (raw == null) {
                // 没写：警告，不隔离。措辞要让作者知道「这不是错误，但建议补」。
                warn(warnings, "CATEGORY_MISSING",
                        "节点 " + node.id() + " 没有声明 category（设计侧分类）。"
                                + "这不影响运行，但新编写的数据包建议填写；"
                                + "合法值：" + allowed,
                        node.id());
                continue;
            }

            if (node.category() == null) {
                // 写了但解析不出：错误 + 隔离。
                err(errors, "CATEGORY_INVALID",
                        "节点 " + node.id() + " 的 category=\"" + raw + "\" 不是合法分类"
                                + "（允许：" + allowed + "）—— 该节点已被隔离",
                        node.id());
                CATEGORY_QUARANTINE.put(node.id(),
                        "category 非法：" + raw);
            }
        }
    }

    /**
     * category 非法而应被隔离的节点（{@link #ruleCategory} 填充，
     * {@code computeQuarantine} 读取）。用静态字段的理由与 {@link #EFFECT_QUARANTINE} 相同。
     */
    private static final Map<String, String> CATEGORY_QUARANTINE = new java.util.LinkedHashMap<>();

    /** 只读访问：本次校验中因 category 非法而被隔离的节点（测试用）。 */
    public static Map<String, String> categoryQuarantine() {
        return java.util.Collections.unmodifiableMap(CATEGORY_QUARANTINE);
    }

    /**
     * 效果非法而应被隔离的节点（{@link #ruleEffects} 填充，{@code computeQuarantine} 读取）。
     *
     * <p>用静态字段而不是返回值，是因为 {@code computeQuarantine} 的签名已被
     * Python 交叉验证的测试固定住（它只吃 {@code byId}）。改动它的签名会波及
     * {@code dag_rules.py} 的对照逻辑，代价大于收益。</p>
     *
     * <p><b>线程</b>：校验只在加载线程（{@code AddReloadListenerEvent}）执行，
     * 且每次 {@link #validate} 开头先 {@code clear()}，不会有跨调用残留。</p>
     */
    private static final Map<String, String> EFFECT_QUARANTINE = new LinkedHashMap<>();

    /** 只读访问：本次校验中因效果非法而被隔离的节点（测试用）。 */
    public static Map<String, String> effectQuarantine() {
        return Collections.unmodifiableMap(EFFECT_QUARANTINE);
    }

    /**
     * 「可达且启用」的节点集合。
     *
     * <p>这就是 Python 的 {@code reachable_enabled}。因为契约里的 {@link Result#reachable()}
     * 只有一份集合（含禁用节点），需要这个视图时在此按定义算，避免再往 Result 里塞冗余字段
     * （两份数据就有两个真相）。</p>
     */
    public static Set<String> reachableEnabled(Result result, List<UpgradeNode> nodes) {
        Set<String> out = new LinkedHashSet<>();
        if (result == null || nodes == null) {
            return Collections.unmodifiableSet(out);
        }
        for (UpgradeNode node : nodes) {
            if (node != null && node.enabled() && result.reachable().contains(node.id())) {
                out.add(node.id());
            }
        }
        return Collections.unmodifiableSet(out);
    }

    // -----------------------------------------------------------------------
    // 前置条件专项（docs/design/PREREQUISITE_MODEL.md §4）
    // -----------------------------------------------------------------------

    /**
     * 每组 N of M 自身的形状校验。对应 {@code rule_prereq_shape}。
     *
     * <p><b>为什么 group 自己校验形状、而不在外面汇总：</b>
     * 「只违反一条规则」的最小图才便于单测；把 {@code min_required} / 空候选 / 重复 / 自引用
     * 全塞进一个函数，测试就无法区分到底是哪条先触发。</p>
     */
    private static void rulePrereqShape(List<Issue> errors, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            for (UpgradeNode.PrereqGroup group : node.effectiveGroups()) {
                validateGroup(errors, node.id(), group);
            }
        }
    }

    /**
     * 单个组的形状校验，对应 {@code dag_rules.py: PrereqGroup.validate}。
     *
     * <p>注意 {@code PREREQ_EMPTY_GROUP} 与 {@code PREREQ_TOO_MANY} 在 Python 里是
     * {@code if / elif}：空候选时只报 {@code PREREQ_EMPTY_GROUP}，<b>不再</b>叠加
     * {@code PREREQ_TOO_MANY}（{@code min_required=1} 对空候选当然「超过」，
     * 但那是同一件事的两种描述，报两次只会淹没真正的原因）。</p>
     */
    private static void validateGroup(List<Issue> errors, String owner, UpgradeNode.PrereqGroup group) {
        if (group.minRequired() < 1) {
            // min_required=0 也必须拒绝：那等于「一个都不需要满足」，
            // 会让作者写出「看起来有门槛、实际永远满足」的节点，比不写更误导（§3.3）。
            err(errors, "PREREQ_MIN_REQUIRED",
                    owner + ": min_required=" + group.minRequired() + " 必须 >= 1", owner);
        }
        if (group.nodes().isEmpty()) {
            err(errors, "PREREQ_EMPTY_GROUP",
                    owner + ": 空 nodes 却设置了 min_required=" + group.minRequired(), owner);
        } else if (group.minRequired() > group.nodes().size()) {
            err(errors, "PREREQ_TOO_MANY",
                    owner + ": min_required=" + group.minRequired()
                            + " 超过候选数 " + group.nodes().size(), owner);
        }
        List<String> duplicated = duplicatesIn(group.nodes());
        if (!duplicated.isEmpty()) {
            err(errors, "PREREQ_DUPLICATE", owner + ": 候选重复 " + duplicated, owner);
        }
        if (group.nodes().contains(owner)) {
            // 自引用不只是「无意义」，它会让该节点永久不可解锁，而且会伪造出一个长度为 1 的环。
            err(errors, "PREREQ_SELF", owner + ": 不能把自己作为前置", owner);
        }
    }

    /**
     * 前置引用必须存在、且启用节点不得依赖禁用节点。对应 {@code rule_prereq_refs}。
     *
     * <p><b>为什么「禁用节点作为启用节点的前置」是硬错误而不是警告：</b>
     * {@code docs/design/PREREQUISITE_MODEL.md} §4.1 —— 它不会报错，只会<b>悄悄降低</b>该组有效候选数。
     * 例如 {@code [A,B,C] min_required=3} 里 {@code C} 被禁用，节点就永久不可解锁，
     * 而作者看到的只是一棵「看起来很完整」的树。这类静默死节点必须在加载期拒绝。</p>
     */
    private static void rulePrereqRefs(List<Issue> errors, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            for (String prereqId : node.allPrereqIds()) {
                UpgradeNode source = byId.get(prereqId);
                if (source == null) {
                    err(errors, "DANGLING", node.id() + " 的前置 " + prereqId + " 不存在", node.id());
                    continue;
                }
                if (node.enabled() && !source.enabled()) {
                    err(errors, "ENABLED_DEPENDS_DISABLED",
                            "启用节点 " + node.id() + " 的前置 " + prereqId + " 是禁用节点"
                                    + "（会让该组有效候选数悄悄减少，可能导致永久不可解锁）", node.id());
                }
            }
        }
    }

    /**
     * {@code not} 条件：第一版<b>只</b>允许「某节点未达某等级」。对应 {@code rule_prereq_not}。
     *
     * <p>用户裁决（2026-11-28）：「不要把 not 做成任意布尔表达式，也不要让它绕过时代边界、
     * 购买权限和资源支付规则。」数据结构层面 {@code List<String>} 天然限制住了嵌套，
     * 所以这里只做两件事：引用的节点必须存在；引用 {@code root} 无意义（root 人人可达）。</p>
     */
    private static void rulePrereqNot(List<Issue> errors, List<Issue> warnings, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            for (String notId : node.notNodes()) {
                UpgradeNode source = byId.get(notId);
                if (source == null) {
                    err(errors, "DANGLING", node.id() + " 的 not 条件引用 " + notId + " 不存在", node.id());
                    continue;
                }
                if (source.role() == UpgradeNode.Role.ROOT) {
                    warn(warnings, "NOT_ROOT_MEANINGLESS",
                            node.id() + " 的 not 条件引用了 root（root 本就人人可达）", node.id());
                }
            }
        }
    }

    /**
     * {@code source} 是加载器记录的运行时元数据，不是 JSON 字段。对应 {@code rule_source_is_runtime}。
     *
     * <p>这里检查的是「作者不能把 source 填成自身不可知的取值」。
     * 在 Java 侧的正确形态是 <b>Codec 不反序列化 source</b>（{@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §5.0.5）；
     * 本规则是那层防护的兜底：万一有人手工构造数据，至少能报出来而不是当成内置数据逃过隔离分级。</p>
     */
    private static void ruleSourceIsRuntime(List<Issue> errors, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            String source = node.source();
            if (!(source.startsWith(SOURCE_BUILTIN) || source.startsWith(SOURCE_DATAPACK_PREFIX))) {
                err(errors, "SOURCE_INVALID",
                        node.id() + " 的 source=" + quote(source) + " 非法"
                                + "（只能由加载器写 builtin / datapack:<packId>）", node.id());
            }
        }
    }

    // -----------------------------------------------------------------------
    // 拓扑规则
    // -----------------------------------------------------------------------

    /**
     * root 规则。对应 {@code rule_root}。
     *
     * <p>三条判断刻意不同级：
     * <ul>
     *   <li>root 数量 ≠ 1、root 有前置 → <b>错误</b>：拓扑自身不成立，可达性无从定义；</li>
     *   <li>非 root 无前置 → <b>警告</b>：这是<b>合法</b>的（{@code docs/design/PREREQUISITE_MODEL.md} §3.1，
     *       空前置 = 无门槛可购买，不等于自动完成），只是提醒作者确认是否有意。</li>
     * </ul>
     * 若把第三项也判成错误，就等于回到 FTB 那套「空子项 = 自动完成」的错误假设。</p>
     */
    private static void ruleRoot(List<Issue> errors, List<Issue> warnings, Map<String, UpgradeNode> byId) {
        List<UpgradeNode> roots = new ArrayList<>();
        for (UpgradeNode node : byId.values()) {
            if (node.role() == UpgradeNode.Role.ROOT) {
                roots.add(node);
            }
        }
        if (roots.size() != 1) {
            err(errors, "ROOT_COUNT", "应恰好 1 个 root，实际 " + roots.size(), null);
        }
        for (UpgradeNode node : byId.values()) {
            if (node.role() == UpgradeNode.Role.ROOT && node.hasAnyPrereq()) {
                err(errors, "ROOT_HAS_PRE", node.id() + " 是 root 却有前置", node.id());
            }
            if (node.role() != UpgradeNode.Role.ROOT && !node.hasAnyPrereq()) {
                warn(warnings, "NO_PREREQ",
                        node.id() + " 无前置条件（可无条件购买，确认是否有意）", node.id());
            }
        }
    }

    /**
     * 所有连接只能向上：{@code layer(目标) > layer(前置)}，<b>同层也禁止</b>。
     * 对应 {@code rule_upward} 与 {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §1.0。
     *
     * <p><b>为什么同层也不行：</b>允许同层边就等于允许「两个节点互为前置」的雏形，
     * 向上规则是 DAG 得以成立的结构保证；一旦放松，布局层就再也不能假定边一定是跨层的。</p>
     */
    private static void ruleUpward(List<Issue> errors, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            for (String prereqId : node.allPrereqIds()) {
                UpgradeNode source = byId.get(prereqId);
                if (source == null) {
                    continue;   // 悬空引用已由 DANGLING 报过，这里不重复
                }
                if (node.layer() <= source.layer()) {
                    String kind = switch (Integer.compare(node.layer(), source.layer())) {
                        case 0 -> "同层";
                        default -> "向下";
                    };
                    err(errors, "NOT_UPWARD",
                            kind + "连接：" + prereqId + "(L" + source.layer() + ") → "
                                    + node.id() + "(L" + node.layer() + ")，"
                                    + "要求 layer(目标) > layer(前置)", node.id());
                }
            }
        }
    }

    /**
     * 循环依赖。对应 {@code rule_cycle}。
     *
     * <p><b>不删边</b>（{@code docs/design/PREREQUISITE_MODEL.md} §7）：FTB 的 {@code clearDependencies()}
     * 会把节点所有依赖清空，{@code A→B→C→A} 里清掉 C 的依赖后，C 可能变成无前置节点，
     * 于是「三个节点的门槛」直接变成免费解锁。依赖边表达的是作者的设计意图，
     * 所以这里只把环上节点标成隔离候选，由 {@link #computeQuarantine} 按来源分级处理。</p>
     *
     * <p>颜色标记：0 = 未访问，1 = 在当前 DFS 栈上，2 = 已完成。
     * 命中「栈上节点」说明找到了环，截取栈中从 v 开始的部分即环本身。</p>
     */
    private static void ruleCycle(List<Issue> errors, Map<String, UpgradeNode> byId) {
        Set<String> inCycle = findCycleNodes(byId);
        List<String> sorted = new ArrayList<>(inCycle);
        Collections.sort(sorted);
        for (String nodeId : sorted) {
            err(errors, "CYCLE", "循环依赖涉及节点 " + nodeId + "（将按来源隔离，不删边）", nodeId);
        }
    }

    /**
     * 环检测本体（{@code rule_cycle} 与 {@code compute_quarantine} 共用）。
     *
     * <p>两处共用同一份实现，是因为 Python 版也重复写了两遍同样的 DFS ——
     * 两份实现一旦漂移，就会出现「报了 CYCLE 但没被隔离」或反之的静默不一致。</p>
     */
    private static Set<String> findCycleNodes(Map<String, UpgradeNode> byId) {
        Map<String, Integer> color = new LinkedHashMap<>();
        Set<String> inCycle = new LinkedHashSet<>();
        for (String nodeId : byId.keySet()) {
            if (color.getOrDefault(nodeId, 0) == 0) {
                dfsCycle(nodeId, new ArrayList<>(), color, inCycle, byId);
            }
        }
        return inCycle;
    }

    private static void dfsCycle(String u, List<String> stack, Map<String, Integer> color,
                                 Set<String> inCycle, Map<String, UpgradeNode> byId) {
        color.put(u, 1);
        stack.add(u);
        UpgradeNode node = byId.get(u);
        if (node != null) {
            for (String v : node.allPrereqIds()) {
                if (!byId.containsKey(v)) {
                    continue;
                }
                int vColor = color.getOrDefault(v, 0);
                if (vColor == 1) {
                    int from = stack.indexOf(v);
                    if (from >= 0) {
                        inCycle.addAll(stack.subList(from, stack.size()));
                    } else {
                        inCycle.add(u);
                        inCycle.add(v);
                    }
                } else if (vColor == 0) {
                    dfsCycle(v, stack, color, inCycle, byId);
                }
            }
        }
        stack.remove(stack.size() - 1);
        color.put(u, 2);
    }

    // -----------------------------------------------------------------------
    // 时代规则（era_entry 是入口节点 id，不是时代编号）
    // -----------------------------------------------------------------------

    /**
     * 时代入口自身的合法性。对应 {@code rule_era_entry_validity}。
     *
     * <p>四项检查都指向同一个设计意图：<b>入口身份必须由节点自己声明</b>。
     * 如果允许 A 的 {@code era_entry} 指向 B，那么「谁是时代 2 的入口」就有两种说法，
     * 规则 A/B/C 的判定对象随之变得不确定。</p>
     */
    private static void ruleEraEntryValidity(List<Issue> errors, Map<String, UpgradeNode> byId) {
        // 1/2：era_entry 必须指向自己
        for (UpgradeNode node : byId.values()) {
            String eraEntry = node.eraEntry();
            if (eraEntry == null) {
                continue;
            }
            if (!byId.containsKey(eraEntry)) {
                err(errors, "ERA_ENTRY_DANGLING",
                        node.id() + " 的 era_entry 指向不存在的节点 " + eraEntry, node.id());
            } else if (!eraEntry.equals(node.id())) {
                err(errors, "ERA_ENTRY_NOT_SELF",
                        node.id() + " 的 era_entry=" + eraEntry + " 不等于自身 id"
                                + "（入口应由入口节点自己声明）", node.id());
            }
            if (node.era() == null) {
                err(errors, "ERA_ENTRY_NO_ERA",
                        node.id() + " 声明为时代入口但没有 era 编号", node.id());
            }
        }

        Map<Integer, List<String>> entriesByEra = entriesByEra(byId);

        // 3：每个时代恰好一个入口（多于一个就没有唯一的入口对象）
        List<Integer> eras = new ArrayList<>(entriesByEra.keySet());
        Collections.sort(eras);
        for (Integer era : eras) {
            List<String> ids = entriesByEra.get(era);
            if (ids.size() > 1) {
                err(errors, "ERA_ENTRY_DUPLICATE",
                        "时代" + era + " 有多个入口 " + ids + "（应恰好一个）", null);
            }
        }

        // 4：era >= 2 必须有入口，否则规则 A/B 无从判定
        Set<Integer> allEras = new LinkedHashSet<>();
        for (UpgradeNode node : byId.values()) {
            if (node.era() != null) {
                allEras.add(node.era());
            }
        }
        List<Integer> sortedEras = new ArrayList<>(allEras);
        Collections.sort(sortedEras);
        for (Integer era : sortedEras) {
            if (era >= 2 && !entriesByEra.containsKey(era)) {
                err(errors, "ERA_ENTRY_MISSING",
                        "时代" + era + " 存在节点但没有声明入口（era_entry 指向自己的节点）", null);
            }
        }
    }

    /**
     * 按时代建入口索引（只有 {@code era_entry == id} 且 {@code era != null} 的节点算入口）。
     *
     * <p>用 {@code put} 覆盖而非 {@code putIfAbsent}：与 Python 的
     * {@code entries[n.era] = n} 一致。同代多入口已由 {@code ERA_ENTRY_DUPLICATE} 报出，
     * 这里选「最后一个」只为让规则 A/B/C 仍能给出可定位的信息，而不是静默跳过。</p>
     */
    private static Map<Integer, List<String>> entriesByEra(Map<String, UpgradeNode> byId) {
        Map<Integer, List<String>> out = new LinkedHashMap<>();
        for (UpgradeNode node : byId.values()) {
            if (node.isEraEntry() && node.era() != null) {
                out.computeIfAbsent(node.era(), k -> new ArrayList<>()).add(node.id());
            }
        }
        return out;
    }

    /** 时代编号 → 入口节点（同代多入口时后者覆盖，见 {@link #entriesByEra}）。 */
    private static Map<Integer, UpgradeNode> entryNodesByEra(Map<String, UpgradeNode> byId) {
        Map<Integer, UpgradeNode> out = new LinkedHashMap<>();
        for (UpgradeNode node : byId.values()) {
            if (node.isEraEntry() && node.era() != null) {
                out.put(node.era(), node);
            }
        }
        return out;
    }

    /**
     * 时代边界规则 A/B/C。对应 {@code rule_era_boundary}，
     * 依据 {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §4.0。
     *
     * <pre>
     * A  前一时代的所有节点必须严格低于入口层（同层也禁止）
     * B  本时代的非入口节点必须严格高于入口层
     * C  本时代节点不得直接依赖更早时代的节点（必须经入口）
     * </pre>
     *
     * <p><b>为什么 A 连「同层」也禁止：</b>入口与前一时代节点同层时，
     * 玩家可以在「还没进新时代」的状态下买到与入口并列的东西，
     * 入口就不再是结构边界，而只是一个普通节点。</p>
     *
     * <p><b>规则 C 的唯一豁免：</b>三个物质转化端口研究节点
     * （{@code matter_port_item} / {@code matter_port_fluid} / {@code matter_port_chemical}）
     * 按需求把对应的时代Ⅰ旧解锁节点与 {@code era2_entry} 同列在显式 {@code all} 里。
     * 只有「入口与该旧解锁都在本节点的 {@code all} 中」且
     * {@link dev.voidcore.logic.MatterPortGate#acceptsLegacyPrerequisite} 为真时才放行；
     * 旧解锁被放进 {@code any} 或 {@code groups} 不放宽（{@code tools/dag_rules.py} 同款判定）。</p>
     */
    private static void ruleEraBoundary(List<Issue> errors, Map<String, UpgradeNode> byId) {
        Map<Integer, UpgradeNode> entries = entryNodesByEra(byId);
        List<Integer> eras = new ArrayList<>(entries.keySet());
        Collections.sort(eras);

        for (Integer k : eras) {
            UpgradeNode entry = entries.get(k);

            // 规则 A：前一时代严格低于入口（同层也禁止）
            for (UpgradeNode node : byId.values()) {
                if (node.id().equals(entry.id())) {
                    continue;
                }
                if (node.eraRank() < k && node.layer() >= entry.layer()) {
                    String rel = switch (Integer.compare(node.layer(), entry.layer())) {
                        case 0 -> "同层";
                        default -> "更高";
                    };
                    err(errors, "ERA_BELOW_ENTRY",
                            "时代" + (k - 1) + " 节点 " + node.id() + "(L" + node.layer() + ") " + rel
                                    + "于时代" + k + " 入口 " + entry.id() + "(L" + entry.layer() + ")", node.id());
                }
            }

            // 规则 B：本时代（非入口）严格高于入口
            for (UpgradeNode node : byId.values()) {
                if (node.id().equals(entry.id()) || node.eraRank() != k) {
                    continue;
                }
                if (node.layer() <= entry.layer()) {
                    err(errors, "ERA_ABOVE_ENTRY",
                            "时代" + k + " 节点 " + node.id() + "(L" + node.layer() + ") 不高于入口 "
                                    + entry.id() + "(L" + entry.layer() + ")", node.id());
                }
            }

            // 规则 C：不得绕过入口
            // 注意：前置恰好是入口本身时跳过 —— 那正是「经入口跨代」的合法写法。
            for (UpgradeNode node : byId.values()) {
                if (node.id().equals(entry.id()) || node.eraRank() != k) {
                    continue;
                }
                for (String prereqId : node.allPrereqIds()) {
                    UpgradeNode source = byId.get(prereqId);
                    if (source == null || source.id().equals(entry.id())) {
                        continue;
                    }
                    // 端口研究节点的旧解锁前置：必须「入口」与「该前置」都出现在本节点的显式
                    // all 里才放行。判定式与 tools/dag_rules.py 完全一致
                    // （entry.id in n.all and p in n.all and _accepts_legacy_prerequisite(...)）。
                    // 为什么必须逐个检查 all 而不是只看 allPrereqIds()：allPrereqIds() 把 any
                    // 与 groups 也展开进来，只看它会让「旧解锁放进 any/group」也被豁免 ——
                    // 那样 Java 放行、Python 报 ERA_CROSS_WITHOUT_ENTRY，两侧交叉验证就失去意义。
                    if (node.all().contains(entry.id())
                            && node.all().contains(prereqId)
                            && dev.voidcore.logic.MatterPortGate.acceptsLegacyPrerequisite(node.id(), prereqId)) {
                        continue;
                    }
                    if (source.eraRank() < k) {
                        err(errors, "ERA_CROSS_WITHOUT_ENTRY",
                                "时代" + k + " 节点 " + node.id() + " 直接依赖时代" + source.eraRank()
                                        + " 节点 " + prereqId + "，绕过入口 " + entry.id(), node.id());
                    }
                }
            }
        }
    }

    /**
     * 时代入口的 {@code any} 分支必须至少有一个可用。对应 {@code rule_era_entry_or_branch}。
     *
     * <p>入口常写成「任一前置满足即可」的分叉，若所有分支都指向不存在或禁用的节点，
     * 入口就永久无法进入 —— 而这个失败在拓扑上完全看不出来（边都在，只是没有一条能走通）。</p>
     */
    private static void ruleEraEntryOrBranch(List<Issue> errors, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            if (node.eraEntry() == null || node.eraEntry().isEmpty() || node.any().isEmpty()) {
                continue;
            }
            List<String> live = new ArrayList<>();
            for (String p : node.any()) {
                UpgradeNode candidate = byId.get(p);
                if (candidate != null && candidate.enabled()) {
                    live.add(p);
                }
            }
            if (live.isEmpty()) {
                err(errors, "ERA_OR_DEAD", node.id() + " 的 OR 分支没有可用节点", node.id());
            }
        }
    }

    // -----------------------------------------------------------------------
    // 其他规则（节奏缓冲 / 叶子 / 孤立 / 禁用说明）
    // -----------------------------------------------------------------------

    /**
     * {@code major_mechanism} 之间必须有 {@code numeric_progression} 缓冲。
     * 对应 {@code rule_pacing_buffer}，依据 {@code docs/design/UPGRADE_TREE_GRAPH_DESIGN.md} §3。
     *
     * <p><b>为什么按 pacing 而不是按内容类型判定：</b>节奏权重是独立维度（§2.1），
     * 混进内容分类就会出现「为了通过校验而改节点类型」，那等于让校验器改数据。</p>
     *
     * <p>沿前置方向回溯，遇到第一个 {@code major_mechanism} 就停：
     * 两个大机制之间若没有任何 {@code numeric_progression}，玩家会连着吃两次
     * 「机制级」进度，节奏上是断档的（这是<b>警告</b>而非错误：它属于设计取舍）。</p>
     */
    private static void rulePacingBuffer(List<Issue> warnings, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            if (!isMajorMechanism(node)) {
                continue;
            }
            for (String prereqId : node.allPrereqIds()) {
                walkPacing(prereqId, node.id(), false, new LinkedHashSet<>(), warnings, byId);
            }
        }
    }

    private static void walkPacing(String nodeId, String upstream, boolean sawNumeric,
                                   Set<String> seen, List<Issue> warnings, Map<String, UpgradeNode> byId) {
        UpgradeNode node = byId.get(nodeId);
        if (node == null || seen.contains(nodeId)) {
            return;
        }
        // 分支各自独立：seen 复制一份再递归，避免「A 分支走过后 B 分支被误判已访问」
        // （Python 同样用 `seen | {nid}` 的不可变并集）。
        Set<String> nextSeen = new LinkedHashSet<>(seen);
        nextSeen.add(nodeId);

        if (isMajorMechanism(node)) {
            if (upstream != null && !sawNumeric) {
                warn(warnings, "NO_BUFFER",
                        upstream + " 与 " + node.id() + " 之间没有 numeric_progression 缓冲", node.id());
            }
            return;
        }
        boolean nowNumeric = sawNumeric || node.pacing() == UpgradeNode.Pacing.NUMERIC_PROGRESSION;
        for (String prereqId : node.allPrereqIds()) {
            walkPacing(prereqId, upstream, nowNumeric, nextSeen, warnings, byId);
        }
    }

    /** {@code leaf_reward} 不应有后继。对应 {@code rule_leaf}。 */
    private static void ruleLeaf(List<Issue> warnings, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            if (node.role() != UpgradeNode.Role.LEAF_REWARD) {
                continue;
            }
            List<String> dependents = new ArrayList<>();
            for (UpgradeNode other : byId.values()) {
                if (other.allPrereqIds().contains(node.id())) {
                    dependents.add(other.id());
                }
            }
            if (!dependents.isEmpty()) {
                warn(warnings, "LEAF_HAS_CHILD",
                        node.id() + " 是 leaf_reward 却有后继 " + dependents, node.id());
            }
        }
    }

    /**
     * 孤立节点：既无前置也无后继。对应 {@code rule_orphan}。
     *
     * <p>注意「无前置但有后继」是合法的（时代入口早期形态），
     * 所以这里必须<b>两个条件同时成立</b>才算孤立 —— 只看「无前置」会误报大量合法节点。</p>
     */
    private static void ruleOrphan(List<Issue> warnings, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            if (node.role() == UpgradeNode.Role.ROOT) {
                continue;
            }
            List<String> prereqs = node.allPrereqIds();
            boolean hasNext = false;
            for (UpgradeNode other : byId.values()) {
                if (other.allPrereqIds().contains(node.id())) {
                    hasNext = true;
                    break;
                }
            }
            if (prereqs.isEmpty() && !hasNext) {
                warn(warnings, "ORPHAN", node.id() + " 无前置也无后继", node.id());
            }
        }
    }

    /**
     * 禁用节点应说明原因。对应 {@code rule_disabled_note}。
     *
     * <p>第一版里 {@code enabled=false} 常用来占位（「将来会做」vs「永不进游戏」），
     * 没有 note 时两者无法区分，后续清理就容易误删还需要的占位节点。</p>
     */
    private static void ruleDisabledNote(List<Issue> warnings, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            if (!node.enabled() && (node.note() == null || node.note().isEmpty())) {
                warn(warnings, "DISABLED_NO_NOTE", node.id() + " 被禁用但没有说明原因", node.id());
            }
        }
    }

    // -----------------------------------------------------------------------
    // 成本表规则（docs/design/UPGRADE_COST_DESIGN.md §1.4 / §2）
    // -----------------------------------------------------------------------

    /**
     * 成本表规则总入口。依据 {@code docs/design/UPGRADE_COST_DESIGN.md} §1.4（四条验证规则）与
     * §2（加载期诊断），以及 {@code docs/reports/UPGRADE_COST_AUDIT.md} P0-1
     * （{@code stack()} 解析失败会静默退化成 {@code ItemStack.EMPTY}，使整表失效、升级变免费）。
     *
     * <h2>为什么本类能在只检查「纯数据属性」的同时仍然零 MC 引用</h2>
     * {@link CostEntry} 的两个 {@code ResourceLocation} 字段<b>只被当作取值比较</b>：
     * 本类从不解析标签、不查注册表、不构造 {@code ItemStack}，所以规则层仍然不依赖任何
     * 注册表状态，可以在一份数据包被 {@code /reload} 之前就给出结论。
     *
     * <p><b>与「零 MC 依赖」的边界（重要，别误读）</b>：本文件仍然<b>一行</b>
     * {@code net.minecraft.*} 都没有 import。但 {@link CostEntry} 的两个字段类型是
     * {@code ResourceLocation}，所以本类的<b>传递</b>依赖里确实出现了 MC 类型 ——
     * 这条不是新引进的方向，而是「成本是数据模型的一部分」这一事实的必然结果：
     * 成本表挂在 {@link UpgradeNode} 上，规则层要检查它就必须能读到它。</p>
     *
     * <p>保持的纪律是：<b>本类绝不调用任何需要注册表的操作</b>（不展开标签、不查
     * {@code BuiltInRegistries}、不构造 {@code ItemStack}），因此所有结论在
     * {@code /reload} 的解析阶段就能算出，与注册表是否已冻结无关。</p>
     *
     * <h2>{@code costs} 的两种（且只有两种）合法形态（Phase 3 更新）</h2>
     * <ol>
     *   <li><b>空列表</b> = 免费，纯前置解锁节点（{@code docs/design/UPGRADE_COST_DESIGN.md} §2
     *       「空 costs ✅ 允许」）。root 就是这一形态。</li>
     *   <li><b>长度恰好为 1</b> = 一次性购买的单价。运行时只读 {@code costs.get(0)}
     *       （见 {@link UpgradeNode#singleCost()}）。</li>
     * </ol>
     *
     * <p><b>长度 &gt; 1 报 {@code COST_COUNT_INVALID}</b>（warn）：多出来的条目
     * <b>永远不会被读到</b>，属于「写了但不生效」的静默缺口。典型来源是把旧的
     * 多级成本表留下了 —— Phase 3 之前 {@code costs.get(level)} 按等级取价，
     * 现在只有一份价格。修法：删掉多余条目；若原本想「多级更强」，
     * 应改为多个节点副本，每个一份价格（用户裁决）。</p>
     *
     * <p><b>历史</b>：这条规则原本校验「长度 == maxLevel」（每级一条），
     * 因为旧实现按等级取价。{@code max_level} 退役后该约束失去意义。</p>
     *
     * <h2>为什么「标签与物品重叠」不在这里检查</h2>
     * <p>{@code #c:ingots/iron} 与 {@code minecraft:iron_ingot} 可能指向同一个物品
     * （甚至同一批库存），但<b>校验期无法展开标签</b>：{@code UpgradeNodeLoader} 用裸
     * {@code JsonOps}，这里没有 {@code RegistryAccess}，标签内容还可能由别的模组在
     * 加载顺序更晚时才填进去（{@code docs/design/UPGRADE_COST_DESIGN.md} §1.4 的 ⚠️ 注）。
     * 所以本规则<b>只</b>拒绝「字段完全相同的重复项」，跨形态重叠交给运行时：
     * {@code planInventoryPayment} 用<b>同一份共享扣除计划</b>（影子数量 → 预留 → 统一执行）
     * 结算所有成本项，因此两条争用同一批铁的成本项不会被重复计算。</p>
     *
     * <p><b>为什么这里仍然检查空 / 双填 / 数量越界</b>：这三条本应由 {@link CostEntry} 的
     * 紧凑构造器当场拒绝（会抛 {@link IllegalArgumentException}）。但校验器不能假定所有
     * {@link UpgradeNode} 都来自 Codec —— 手工构造、旧快照回放、第三方工具生成数据都绕过
     * 它。加载期宁可多一条可定位的错误码，也不要让 {@code count=0} 的成本项走到支付层变成
     * 「免费」（P0-1 的同类失效模式）。</p>
     */
    private static void ruleCosts(List<Issue> errors, List<Issue> warnings, Map<String, UpgradeNode> byId) {
        for (UpgradeNode node : byId.values()) {
            List<CostEntry> costs = node.costs();
            validateCostEntries(errors, node.id(), costs);
            ruleCostLevelShape(warnings, node, costs);
        }
    }

    /**
     * 单节点内的成本项形状与重复检查。
     *
     * <p>三个错误码各自对应 {@code docs/design/UPGRADE_COST_DESIGN.md} §1.4 的一行：
     * 互斥（{@code COST_BOTH_SOURCE}）、非空（{@code COST_EMPTY_ENTRY}）、
     * 正数且在合理上限内（{@code COST_INVALID_COUNT}）；外加 §2 的「完全重复项不得静默保留」
     * （{@code COST_DUPLICATE_ITEM} / {@code COST_DUPLICATE_TAG}）。</p>
     *
     * <p>重复项按<b>同类内</b>完全相同的 id 判定：物品与物品比、标签与标签比。
     * 一条 {@code item} 与一条 {@code tag} 即使字面相同也<b>不算</b>重复 —— 它们字段不同，
     * 且是否真重叠取决于运行期标签内容（见 {@link #ruleCosts} 的说明）。</p>
     */
    private static void validateCostEntries(List<Issue> errors, String owner, List<CostEntry> costs) {
        if (costs.isEmpty()) {
            return;   // 空列表 = 免费，合法形态之一
        }

        Set<String> seenItems = new LinkedHashSet<>();
        Set<String> seenTags = new LinkedHashSet<>();
        List<String> duplicatedItems = new ArrayList<>();
        List<String> duplicatedTags = new ArrayList<>();

        for (int i = 0; i < costs.size(); i++) {
            CostEntry entry = costs.get(i);
            String at = owner + " 第 " + (i + 1) + " 项成本";

            if (entry == null) {
                // 列表里塞 null 只可能来自手工构造；不 NPE，报成「空成本项」以便定位。
                err(errors, "COST_EMPTY_ENTRY", at + " 是 null", owner);
                continue;
            }

            boolean hasItem = entry.item() != null;
            boolean hasTag = entry.tag() != null;
            if (!hasItem && !hasTag) {
                err(errors, "COST_EMPTY_ENTRY",
                        at + " 既没有 item 也没有 tag（无法支付，不能当成免费）", owner);
            } else if (hasItem && hasTag) {
                err(errors, "COST_BOTH_SOURCE",
                        at + " 同时给了 item=" + entry.item() + " 与 tag=" + entry.tag()
                                + "（必须恰好其一）", owner);
            }

            if (entry.count() <= 0) {
                err(errors, "COST_INVALID_COUNT",
                        at + " 的 count=" + entry.count() + " 必须 > 0"
                                + "（<= 0 会让这一级静默变成免费，见 P0-1）", owner);
            } else if (entry.count() > CostEntry.MAX_COUNT) {
                err(errors, "COST_INVALID_COUNT",
                        at + " 的 count=" + entry.count() + " 超过上限 " + CostEntry.MAX_COUNT
                                + "（需要更多时请改用更高级的材料）", owner);
            }

            if (hasItem && !seenItems.add(entry.item().toString())) {
                addOnce(duplicatedItems, entry.item().toString());
            }
            if (hasTag && !seenTags.add(entry.tag().toString())) {
                addOnce(duplicatedTags, entry.tag().toString());
            }
        }

        if (!duplicatedItems.isEmpty()) {
            err(errors, "COST_DUPLICATE_ITEM",
                    owner + ": 同一节点内 item 重复 " + duplicatedItems
                            + "（重复项会被扣两次，必须合并成一条或删除）", owner);
        }
        if (!duplicatedTags.isEmpty()) {
            err(errors, "COST_DUPLICATE_TAG",
                    owner + ": 同一节点内 tag 重复 " + duplicatedTags
                            + "（重复项会被扣两次，必须合并成一条或删除）", owner);
        }
    }

    /**
     * {@code costs.size()} 与 {@code maxLevel} 的一致性。对应 {@code COST_LEVEL_MISMATCH}（warn）。
     *
     * <p><b>Phase 3 新规则：合法形态只有 {@code size == 0}（免费）或 {@code size == 1}。</b>
     * 节点一次可买，所以只有一份价格。{@code size > 1} 说明作者把旧的多级成本表留下了 ——
     * 那多出来的条目<b>永远不会被读到</b>（运行时只取 {@code costs.get(0)}），
     * 属于「写了但不生效」的静默缺口，必须提醒作者裁掉。</p>
     *
     * <p>为什么是 warn 而非 error：多出的条目不影响游戏正确性（第 0 项仍是权威价格），
     * 只是数据冗余。定为 error 会让一份能正常玩的旧数据包整棵树不可用，代价过大。</p>
     *
     * <p>历史：这条规则原本校验「{@code size == maxLevel}」（每级一条），
     * 因为旧实现用 {@code costs.get(level)} 按等级取价。等级退役后该约束失去意义。</p>
     */
    private static void ruleCostLevelShape(List<Issue> warnings, UpgradeNode node, List<CostEntry> costs) {
        int size = costs.size();
        if (size <= 1) {
            return;   // 免费（0）或单份价格（1），都是合法形态
        }
        warn(warnings, "COST_COUNT_INVALID",
                node.id() + ": costs 有 " + size + " 条，但节点是**一次性购买**，"
                        + "只有第 1 条会被读取，其余永远不会生效。"
                        + "请把剩下的条目删掉（若原本是「多级价格」，"
                        + "应改为多个节点副本，每个一份价格）", node.id());
    }

    // -----------------------------------------------------------------------
    // 分级隔离（docs/design/PREREQUISITE_MODEL.md §7）
    // -----------------------------------------------------------------------

    /**
     * 基于已报告的硬错误构造「应被隔离的节点集合」。对应 {@code compute_quarantine}。
     *
     * <p>分级处理的边界（§7.2）：{@code builtin} 节点出错<b>不</b>写进 quarantine ——
     * 内置数据出错的处理是整体拒载，由调用方决定；只有第三方节点（{@code datapack:*}）
     * 才逐个隔离。</p>
     *
     * <p><b>隔离必须传递</b>（§7.3）：一个节点的前置被隔离，它的解锁条件就永远无法满足，
     * 留着只会让玩家看到一个点不亮的节点。所以「以被隔离节点为前置」的第三方节点继续被隔离，
     * 直到不再变化。</p>
     */
    private static Map<String, String> computeQuarantine(Map<String, UpgradeNode> byId) {
        Set<String> seeds = new LinkedHashSet<>();

        // 环涉及的点：内置节点不隔离（整体拒载由调用方决定）
        for (String nodeId : findCycleNodes(byId)) {
            UpgradeNode node = byId.get(nodeId);
            if (node != null && !isBuiltin(node)) {
                seeds.add(nodeId);
            }
        }

        // 悬空引用 / 形状非法的第三方节点
        for (UpgradeNode node : byId.values()) {
            if (isBuiltin(node)) {
                continue;
            }
            boolean bad = false;
            for (UpgradeNode.PrereqGroup group : node.effectiveGroups()) {
                if (group.minRequired() < 1
                        || group.nodes().isEmpty()
                        || group.minRequired() > group.nodes().size()) {
                    bad = true;
                }
            }
            Set<String> referenced = new LinkedHashSet<>(node.allPrereqIds());
            referenced.addAll(node.notNodes());
            for (String ref : referenced) {
                if (!byId.containsKey(ref)) {
                    bad = true;
                }
            }
            if (bad) {
                seeds.add(node.id());
            }
        }

        // 传播：以被隔离节点为前置的第三方节点也隔离（递归到不动点）
        boolean changed = true;
        while (changed) {
            changed = false;
            for (UpgradeNode node : byId.values()) {
                if (seeds.contains(node.id())) {
                    continue;
                }
                boolean dependsOnQuarantined = false;
                for (String prereqId : node.allPrereqIds()) {
                    if (seeds.contains(prereqId)) {
                        dependsOnQuarantined = true;
                        break;
                    }
                }
                if (dependsOnQuarantined && !isBuiltin(node)) {
                    seeds.add(node.id());
                    changed = true;
                }
            }
        }

        Map<String, String> quarantined = new LinkedHashMap<>();
        List<String> sorted = new ArrayList<>(seeds);
        Collections.sort(sorted);
        for (String nodeId : sorted) {
            quarantined.put(nodeId, "依赖链含错误节点，已隔离");
        }

        // 2026-11-29 Step 2：效果非法的节点<b>无差别</b>隔离（含 builtin）。
        // 与上面「依赖链传播」分开合并，是因为两者的判定口径不同：
        // 传播只针对第三方（内置节点出错应由调用方整体拒载），
        // 而效果错误隔离的是<em>节点自己</em>——内置节点也一样，
        // 一个节点的效果坏掉不足以让整棵树失去意义。
        for (Map.Entry<String, String> e : EFFECT_QUARANTINE.entrySet()) {
            quarantined.putIfAbsent(e.getKey(), e.getValue());
        }

        // M2-060：category 非法的节点同样无差别隔离（含 builtin）。
        // 口径与 effects 一致：一个节点的分类写错不足以让整棵树失去意义。
        for (Map.Entry<String, String> e : CATEGORY_QUARANTINE.entrySet()) {
            quarantined.putIfAbsent(e.getKey(), e.getValue());
        }
        return quarantined;
    }

    // -----------------------------------------------------------------------
    // 可达性
    // -----------------------------------------------------------------------

    /**
     * 从 root 出发计算可达性并报告不可达节点。对应 {@code compute_reachability}。
     *
     * <p>被隔离的节点<b>不</b>报不可达：它没进有效树是<b>预期结果</b>，
     * 再报一次只会让真正的数据错误被噪音淹没。</p>
     *
     * <p>{@code UNREACHABLE_ENABLED} 是错误、{@code UNREACHABLE_SAMPLE} 是警告：
     * 启用节点够不到意味着它永远买不到（硬问题），禁用节点只是样例/占位。</p>
     */
    private static Set<String> computeReachability(List<Issue> errors, List<Issue> warnings,
                                                   Map<String, UpgradeNode> byId,
                                                   Map<String, String> quarantine) {
        Set<String> reachable = new LinkedHashSet<>();
        UpgradeNode root = null;
        for (UpgradeNode node : byId.values()) {
            if (node.role() == UpgradeNode.Role.ROOT) {
                root = node;
                break;  // 与 Python 的 next(...) 一致：按插入顺序取第一个 root
            }
        }
        if (root == null) {
            // 没有 root 时可达性无从定义，ROOT_COUNT 已报错；此时不额外制造不可达噪音。
            return Collections.unmodifiableSet(reachable);
        }
        markDownstream(root.id(), reachable, byId);

        for (Map.Entry<String, UpgradeNode> entry : byId.entrySet()) {
            String nodeId = entry.getKey();
            if (reachable.contains(nodeId) || quarantine.containsKey(nodeId)) {
                continue;
            }
            UpgradeNode node = entry.getValue();
            if (node.enabled()) {
                err(errors, "UNREACHABLE_ENABLED", "启用节点不可达：" + nodeId, nodeId);
            } else {
                warn(warnings, "UNREACHABLE_SAMPLE", "禁用/样例节点不可达：" + nodeId, nodeId);
            }
        }
        return Collections.unmodifiableSet(reachable);
    }

    /**
     * 沿<b>边方向</b>标记下游：前置 → 依赖它的节点。
     *
     * <p>可达性的定义是「root 能走到谁」，所以必须按 {@code 前置 → 后继} 走，
     * 而不是顺着 {@code allPrereqIds} 反向爬 —— 反爬算出来的是「root 依赖了谁」，恰好相反。</p>
     */
    private static void markDownstream(String nodeId, Set<String> seen, Map<String, UpgradeNode> byId) {
        if (!seen.add(nodeId)) {
            return;
        }
        for (UpgradeNode other : byId.values()) {
            if (other.allPrereqIds().contains(nodeId)) {
                markDownstream(other.id(), seen, byId);
            }
        }
    }

    // -----------------------------------------------------------------------
    // 小工具
    // -----------------------------------------------------------------------

    private static void err(List<Issue> sink, String code, String message, String nodeId) {
        sink.add(new Issue(code, message, nodeId));
    }

    private static void warn(List<Issue> sink, String code, String message, String nodeId) {
        sink.add(new Issue(code, message, nodeId));
    }

    private static boolean isBuiltin(UpgradeNode node) {
        return SOURCE_BUILTIN.equals(node.source());
    }

    private static boolean isMajorMechanism(UpgradeNode node) {
        return switch (node.pacing()) {
            case MAJOR_MECHANISM -> true;
            case MINOR_UNLOCK, NUMERIC_PROGRESSION, MILESTONE -> false;
        };
    }

    private static List<String> duplicatesIn(List<String> values) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String value : values) {
            if (!seen.add(value) && !out.contains(value)) {
                out.add(value);
            }
        }
        return out;
    }

    /** 加入去重列表（保持首次出现的顺序，重复调用不产生第二个副本）。 */
    private static void addOnce(List<String> sink, String value) {
        if (!sink.contains(value)) {
            sink.add(value);
        }
    }

    private static String quote(String value) {
        return "'" + value + "'";
    }

    // ---- 拓扑统计（调试/审查用，不属于校验结果）--------------------------------------------

    /**
     * 拓扑统计：分岔点与两种汇合点。
     *
     * <p><b>为什么不放进 {@link Result}</b>：它不是「校验结论」，而是**审查数据** ——
     * 用来回答「这棵树到底有没有表达出多层分岔 / 真 AND 汇合」。
     * 混进 {@code Result} 会让「校验通过」和「拓扑够复杂」这两件事混为一谈，
     * 而前者是硬门禁、后者只是内容充实度。</p>
     *
     * <p><b>为什么现在补上</b>：Python 版 {@code dag_rules.compute_topology_stats} 有它，
     * 而交叉验证需要两侧产出一致。命令行报告与样例审查都依赖这些数字。</p>
     *
     * @param nodes 整个节点表
     * @return 统计结果（三个容器都不可变）
     */
    public static TopologyStats topologyStats(List<UpgradeNode> nodes) {
        Map<String, List<String>> forkMap = new LinkedHashMap<>();
        List<String> pureAnd = new ArrayList<>();
        List<String> composite = new ArrayList<>();

        if (nodes != null) {
            // 分岔：某节点被 ≥2 个节点当作前置
            for (UpgradeNode node : nodes) {
                for (String prereq : node.allPrereqIds()) {
                    forkMap.computeIfAbsent(prereq, k -> new ArrayList<>()).add(node.id());
                }
            }
            forkMap.values().forEach(Collections::sort);

            for (UpgradeNode node : nodes) {
                if (node.allPrereqIds().size() < 2) {
                    continue;
                }
                // 纯 AND：只有 all（且 ≥2 项），没有 any、没有 groups
                boolean pureAll = node.all().size() >= 2
                        && node.any().isEmpty()
                        && node.groups().isEmpty();
                if (pureAll) {
                    pureAnd.add(node.id());
                } else {
                    composite.add(node.id());
                }
            }
        }

        Map<String, List<String>> forks = new LinkedHashMap<>();
        forkMap.forEach((k, v) -> {
            if (v.size() >= 2) {
                forks.put(k, List.copyOf(v));
            }
        });

        return new TopologyStats(forks, List.copyOf(pureAnd), List.copyOf(composite));
    }

    /**
     * 拓扑统计结果。
     *
     * @param forks           分岔点：节点 id → 依赖它的节点列表（仅出度 ≥2）
     * @param pureAndMerges   **纯 AND 汇合**：只有 {@code all}，所有前置都必须完成
     * @param compositeMerges **复合汇合**：含 {@code any} 或 {@code groups}，
     *                        即「主门槛 + 备选」或 N-of-M。与纯 AND 分开统计，
     *                        否则内容设计人员会误以为两者是同一种结构。
     */
    public record TopologyStats(
            Map<String, List<String>> forks,
            List<String> pureAndMerges,
            List<String> compositeMerges) {
    }
}
