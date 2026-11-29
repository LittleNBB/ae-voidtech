package dev.voidcore.modifier;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;


/**
 * 因子注册表：全部数值因子的<b>唯一</b>声明处。
 *
 * <h2>加一个新因子的代价</h2>
 * <p>在这个类里加一行 {@code reg(...)}，然后在 {@code CalculationContext} 加一个字段。
 * <b>不用改</b> {@code CoreMath} 的计算流程、不用改任何构造器、不用改调用点。</p>
 *
 * <h2>为什么因子必须在这里注册，不能由数据包定义</h2>
 * <p>用户要求：「不允许通过 JSON 指定任意 Java 类名、脚本或代码执行入口。」
 * 数据包只能引用这里已有的 id；未知 id 在加载期隔离该节点。</p>
 *
 * <h2>上限为什么拆成三个因子（2026-11-29 用户裁决）</h2>
 * <pre>
 * C_max = min(cap_base + cap_bonus, cap_limit)
 * </pre>
 * <ul>
 *   <li>{@code cap_base}：基础允许上限，{@code OVERRIDE}（作者可整体替换基准）；</li>
 *   <li>{@code cap_bonus}：<b>升级带来的上限提升</b>，{@code ADD}。
 *       允许超过 {@code cap_base}——它表达「开发者希望允许到多高」；</li>
 *   <li>{@code cap_limit}：<b>外部限制</b>（时代边界 / 环境 / 状态），{@code MIN}，取最严。</li>
 * </ul>
 * <p>若把升级提升也放进 {@code MIN}，{@code min(1.0, 1.2) = 1.0} ——
 * 升级<b>完全失效且没有任何报错</b>。这是最难查的一类静默失效。</p>
 *
 * <h2>输出为什么拆开（历史与现状）</h2>
 * <p><b>Step 1 时期</b>只拆成两个：{@code output.base} × (1 + {@code output.multiplier_bonus})。
 * 当时 {@code multiplier_bonus} 用 {@code ADD} 累加而非复利，理由是
 * 「现有 2 级是 2.0×，改复利会变 2.25×，那是重新平衡数值，不属于架构升级」。</p>
 *
 * <p><b>2026-11-29 裁决后</b>扩展为六个因子（见下一节）。{@code output.base} 更名为
 * {@code output.max_void_energy}，原因是旧名会被误读为「最终 AE/t 硬上限」，
 * 而它实际表达的是虚空能获取基数 V_max。旧的 {@code output.contact_exp}
 * （曲线指数）由 {@code output.contact_curve_k} 取代。</p>
 *
 * <h2>输出侧三分离 + 保底（2026-11-29 裁决）</h2>
 * <p>输出侧现在有<b>六个</b>职责互不重叠的因子：</p>
 * <pre>
 *   output.max_void_energy   V_max —— 虚空能获取基数（放大整个 V）
 *   output.contact_curve_k   k     —— F(C) 的曲线形状
 *   output.contact_bonus     B_C   —— M_C = 1 + B_C，联系度专精倍率（只允许 ADD）
 *   output.efficiency        η     —— 虚空能 → AE/FE 的转化效率
 *   output.multiplier_bonus  B_o   —— M_o = 1 + B_o，输出能力倍率
 *   output.base_ae           P_base—— 独立保底发电量（不是虚空能）
 * </pre>
 * <p>完整数值规格（默认值 / 范围 / 允许 op）的<b>唯一权威表</b>是
 * {@code FACTOR_SPEC.md}，这里不复述。</p>
 *
 * <p><b>{@code output.contact_curve_k} 的默认值 2.0 与范围 {@code [1, 20]} 是占位值，
 * 标 {@code OPEN}</b>：k 的基数与范围用户尚未裁决。注册它是为了让 Step 3a 的消费路径
 * 与数据包结构可以先落地；一旦用户裁决，只需改这一个 {@code reg(...)} 的数值，
 * 不需要动任何调用点。<b>不得</b>把占位值当作已裁决的数值对外宣称。</p>
 *
 * <p>注意两个容易混的同名概念：{@code output.contact_curve_k}（k，F(C) 的形状）
 * 与 {@code contact.log_bend}（k_g，G(Q) 的弯曲度）是<b>不同</b>参数；
 * {@code output.base_ae}（P_base，保底发电量）与 {@code output.max_void_energy}
 * （V_max，虚空能基数）也<b>不是</b>同一件事。</p>
 */
public final class FactorRegistry {

    private FactorRegistry() {
    }

    // =====================================================================================
    // 因子 id（常量，避免手写字符串拼错）
    // =====================================================================================

    public static final String CONTACT_Q_REFERENCE = id("contact.q_reference");
    public static final String CONTACT_LOG_BEND = id("contact.log_bend");
    public static final String CONTACT_CAP_BONUS = id("contact.cap_bonus");
    public static final String CONTACT_CAP_BASE = id("contact.cap_base");
    public static final String CONTACT_CAP_LIMIT = id("contact.cap_limit");
    public static final String CONTACT_RISE_MIN = id("contact.rise_min");
    public static final String CONTACT_RISE_TICKS = id("contact.rise_ticks");
    public static final String CONTACT_DECAY_TICKS = id("contact.decay_ticks");
    public static final String THROUGHPUT_BASE = id("throughput.base");
    public static final String THROUGHPUT_PER_LEVEL = id("throughput.per_level");
    public static final String OUTPUT_MAX_VOID_ENERGY = id("output.max_void_energy");
    public static final String OUTPUT_MULTIPLIER_BONUS = id("output.multiplier_bonus");
    /**
     * {@code output.contact_curve_k}（k）的 id 常量。
     *
     * <p><b>默认值 2.0 与范围 {@code [1, 20]} 是占位值，标 {@code OPEN}</b> ——
     * 用户尚未裁决 k 的基数与范围。注册它是为了让 Step 3a 的消费路径与数据包结构
     * 可以先落地；裁决后只需改 {@code REGISTRY} 里那一行 {@code reg(...)} 的数值，
     * 不影响任何调用点。占位值不得对外宣称是已裁决数值。</p>
     */
    public static final String OUTPUT_CONTACT_CURVE_K = id("output.contact_curve_k");
    public static final String OUTPUT_CONTACT_BONUS = id("output.contact_bonus");
    public static final String OUTPUT_EFFICIENCY = id("output.efficiency");
    public static final String OUTPUT_BASE_AE = id("output.base_ae");

    /**
     * 构造完整的因子 id：{@code voidcore:<path>}。
     *
     * <p><b>为什么用 {@link String} 而不是 {@code ResourceLocation}</b>：本包必须能在
     * <b>没有 Minecraft classpath 的 test 源集</b>里运行（{@code build.gradle} 的硬约束，
     * 已被踩过两次）。{@code ResourceLocation} 是 MC 类型，用它在纯 JUnit 里
     * 连类加载都会 {@code NoClassDefFoundError}。</p>
     *
     * <p>用 {@code voidcore:} 前缀而不是裸名，是因为因子 id 会写进数据包 JSON，
     * 带命名空间才能避免与将来其它模组的因子撞名。解析与比较都是纯字符串操作，
     * 不需要 MC。</p>
     */
    private static String id(String path) {
        return "voidcore:" + path;
    }

    // =====================================================================================
    // 注册表
    // =====================================================================================

    private static final Map<String, FactorDef> REGISTRY = new LinkedHashMap<>();

    private static void reg(String id, FactorDef.FactorType type, double def,
                            MergeRule defaultRule, Set<MergeRule> allowedOps,
                            double min, double max, Stage stage,
                            String unit, String doc) {
        if (REGISTRY.containsKey(id)) {
            throw new IllegalStateException("因子重复注册: " + id);
        }
        REGISTRY.put(id, new FactorDef(id, type, def, defaultRule, allowedOps,
                min, max, stage, unit, doc));
    }

    /** {@code ADD} 专用因子的便捷写法（只允许 ADD）。 */
    private static Set<MergeRule> onlyAdd() {
        return Set.of(MergeRule.ADD);
    }

    /** {@code MIN} 专用因子的便捷写法（只允许 MIN）。 */
    private static Set<MergeRule> onlyMin() {
        return Set.of(MergeRule.MIN);
    }

    /** {@code OVERRIDE} 专用因子的便捷写法。 */
    private static Set<MergeRule> onlyOverride() {
        return Set.of(MergeRule.OVERRIDE);
    }

    static {
        // ---- ② 目标联系度映射 ------------------------------------------------------------
        reg(CONTACT_Q_REFERENCE, FactorDef.FactorType.DOUBLE, 64.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                1.0E-6D, 1.0E9D, Stage.CONTACT_TARGET,
                "items/tick",
                "达到 C_max 所需的参考吞吐。对数曲线的横轴尺度。");

        reg(CONTACT_LOG_BEND, FactorDef.FactorType.DOUBLE, 10.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                1.0E-6D, 1.0E6D, Stage.CONTACT_TARGET,
                "dimensionless",
                "对数曲线弯曲程度。越大越接近硬阈值。");

        // ⚠ cap_bonus 只允许 ADD —— 它是「升级带来的提升」。
        // 若允许 MIN，会把「提升」误当成「限制」，出现 min(1.0, 1.2)=1.0 的静默失效。
        reg(CONTACT_CAP_BONUS, FactorDef.FactorType.DOUBLE, 0.0D,
                MergeRule.ADD, onlyAdd(),
                -1.0D, 1.0D, Stage.CONTACT_TARGET,
                "ratio",
                "升级带来的联系度上限提升（ADD 累加，可超过 cap_base）。");

        reg(CONTACT_CAP_BASE, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.OVERRIDE, onlyOverride(),
                0.0D, 1.0D, Stage.CONTACT_TARGET,
                "ratio",
                "基础允许的联系度上限（作者可整体替换基准）。");

        // ⚠ cap_limit 只允许 MIN —— 它是「外部限制」，多个限制取最严。
        reg(CONTACT_CAP_LIMIT, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.MIN, onlyMin(),
                0.0D, 1.0D, Stage.CONTACT_TARGET,
                "ratio",
                "外部施加的联系度上限（时代边界/环境/状态），MIN 取最严。");

        // ---- ③ 联系度追随 ---------------------------------------------------------------
        reg(CONTACT_RISE_MIN, FactorDef.FactorType.DOUBLE, 0.005D,
                MergeRule.MULTIPLY, Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                1.0E-6D, 1.0D, Stage.CONTACT_FOLLOW,
                "ratio/tick",
                "上升速率下限（实际步长 = max(它, gap/rise_ticks)）。");

        reg(CONTACT_RISE_TICKS, FactorDef.FactorType.INT, 200.0D,
                MergeRule.MIN, Set.of(MergeRule.MIN, MergeRule.OVERRIDE),
                1.0D, 20000.0D, Stage.CONTACT_FOLLOW,
                "ticks",
                "任何上升必须在这个 tick 数内完成（200 = 10 秒）。");

        reg(CONTACT_DECAY_TICKS, FactorDef.FactorType.INT, 20000.0D,
                MergeRule.MAX, Set.of(MergeRule.MAX, MergeRule.OVERRIDE),
                200.0D, 200000.0D, Stage.CONTACT_FOLLOW,
                "ticks",
                "满量程下降所需 tick 数（20000 = 1000 秒）。");

        // ---- ① 吞吐 ----------------------------------------------------------------------
        // ⚠ 注意：throughput.base / per_level 在 Step 1 **不参与计算**。
        // 现有的带宽计算是 CoreMath.bandwidth(params, bandwidthLevel)，
        // 由 VoidCoreConfig.Params 提供 base/perLevel。这两个因子的作用是
        // 为 Step 3 的迁移预留声明（届时 applyEffects 改为往这里贡献）。
        // Step 1 注册它们但不消费，因此不影响任何现有数值。
        reg(THROUGHPUT_BASE, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.ADD, Set.of(MergeRule.ADD, MergeRule.MULTIPLY,
                        MergeRule.OVERRIDE),
                0.0D, 1.0E9D, Stage.THROUGHPUT,
                "items/tick",
                "基础吞吐量。");

        reg(THROUGHPUT_PER_LEVEL, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.ADD, Set.of(MergeRule.ADD, MergeRule.MULTIPLY),
                0.0D, 1.0E9D, Stage.THROUGHPUT,
                "items/tick/level",
                "吞吐升级每级增量。");

        // ---- ④ 输出 ----------------------------------------------------------------------
        // 完整公式（因子规格唯一权威表见 FACTOR_SPEC.md）：
        //   P_AE = P_base + V_max · F(C,k) · M_C · η · M_o
        //   F(C) = (e^{kC} - 1) / (e^k - 1)，M_C = 1 + B_C，M_o = 1 + B_o
        // 六个输出因子职责互不重叠，任何一个都不能被另一个替代。

        // ⚠ 旧名 output.base 已改为 output.max_void_energy（2026-11-29）。
        // 它放大的是「虚空能获取量 V」，不是最终 AE/t 硬上限 ——
        // 旧名会被读成「产出不能超过 256」，那是对本因子的误读。
        reg(OUTPUT_MAX_VOID_ENERGY, FactorDef.FactorType.DOUBLE, 256.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                0.0D, 1.0E9D, Stage.OUTPUT,
                "void_energy",
                "V_max：虚空能获取基数，放大整个 V（不是最终 AE/t 硬上限）。");

        // ⚠⚠ contact_curve_k 与 contact.log_bend（k_g）是**两个不同参数**。
        // 前者决定 F(C) 的曲线形状，后者决定 G(Q) 的弯曲度，禁止混用。
        //
        // 默认值 2.0 与范围 [1, 20] 是**占位值，标 OPEN** ——
        // 用户尚未裁决 k 的基数与范围。注册它是为了让 Step 3a 的消费路径
        // 与数据包结构可以先落地；裁决后只需改这一行的数值。
        // 不得把这些占位值当作已裁决数值对外宣称。
        reg(OUTPUT_CONTACT_CURVE_K, FactorDef.FactorType.DOUBLE, 2.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                1.0D, 20.0D, Stage.OUTPUT,
                "dimensionless",
                "F(C) 的曲线形状参数 k：F(C)=(e^{kC}-1)/(e^k-1)。"
                        + "与 contact.log_bend（k_g，G(Q) 的弯曲度）是不同参数，禁止混用。"
                        + "默认值 2.0 与范围 [1,20] 为占位值，OPEN：k 的基数与范围待裁决。");

        // ⚠ contact_bonus 只允许 ADD —— 用户裁决：第一版避免合并歧义，
        // 将来确认需要乘法叠加再扩展 allowedOps。
        // F(1)=1 与 k 无关，所以联系度本身在满值时不给任何额外收益：
        // 这条 ADD 增量是让「联系度升级在 C=1 时仍然有效」的**唯一**途径（ADR-F1）。
        reg(OUTPUT_CONTACT_BONUS, FactorDef.FactorType.DOUBLE, 0.0D,
                MergeRule.ADD, onlyAdd(),
                0.0D, 100.0D, Stage.OUTPUT,
                "ratio",
                "M_C 的增量 B_C：实际倍率恒为 1 + B_C（默认 0 表示未升级时倍率为 1，不是 0）。"
                        + "只允许 ADD。F(1)=1 与 k 无关，因此这是让联系度升级在 C=1 时"
                        + "仍然有效的唯一途径。");

        // 范围下界用 0.01 而不是 0：FactorDef 只支持闭区间，
        // 而 η=0 会让整条产出归零且除零风险高。真实下界 OPEN。
        reg(OUTPUT_EFFICIENCY, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.ADD, MergeRule.MULTIPLY),
                0.01D, 4.0D, Stage.OUTPUT,
                "ratio",
                "η：虚空能转化为 AE/FE 的效率。下界 0.01 是技术性下限（η=0 会让产出归零"
                        + "且除零风险高），真实下界 OPEN。");

        // ⚠ P_base 不是虚空能获取量 —— 与 max_void_energy 职责完全不同。
        // 保留它是为了维持已验收行为 V5：断料后最终稳定在基础输出而非归零。
        reg(OUTPUT_BASE_AE, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.ADD, Set.of(MergeRule.ADD, MergeRule.OVERRIDE),
                0.0D, 1.0E6D, Stage.OUTPUT,
                "AE/t",
                "P_base：独立保底发电量，P_AE = P_base + V_max·F(C,k)·M_C·η·M_o 的加性首项。"
                        + "不是虚空能获取量（那是 max_void_energy）。");

        // ⚠ multiplier_bonus 只允许 ADD —— 用户裁决：不复利。
        reg(OUTPUT_MULTIPLIER_BONUS, FactorDef.FactorType.DOUBLE, 0.0D,
                MergeRule.ADD, onlyAdd(),
                0.0D, 100.0D, Stage.OUTPUT,
                "ratio",
                "M_o 的增量 B_o：M_o = 1 + B_o，输出能力倍率（ADD 累加，不复利）。");
    }

    // =====================================================================================
    // 查询
    // =====================================================================================

    /** 按 id 查因子；未知返回 {@code null}（调用方负责报诊断）。 */
    public static FactorDef get(String id) {
        return id == null ? null : REGISTRY.get(id);
    }

    /** 按 id 查因子（Optional 形式）。 */
    public static Optional<FactorDef> find(String id) {
        return Optional.ofNullable(get(id));
    }

    /** 全部因子（不可变，按注册顺序）。 */
    public static Map<String, FactorDef> all() {
        return Collections.unmodifiableMap(REGISTRY);
    }

    /** 某阶段的全部因子（诊断 / 未来按阶段构建 Context 用）。 */
    public static List<FactorDef> byStage(Stage stage) {
        return REGISTRY.values().stream()
                .filter(f -> f.stage() == stage)
                .toList();
    }

    /** 因子总数（测试用，防止加因子时忘了同步 Context）。 */
    public static int count() {
        return REGISTRY.size();
    }

    /** 全部因子 id（测试 / 诊断用）。 */
    public static List<String> ids() {
        return List.copyOf(REGISTRY.keySet());
    }
}
