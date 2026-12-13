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
 * {@code docs/design/FACTOR_SPEC.md}，这里不复述。</p>
 *
 * <p><b>{@code output.contact_curve_k} 的默认值 2.0、范围 {@code [0.01, 20.0]} 是用户
 * 2026-11-29 正式裁决值</b>。该因子已注册，不再是「先落地、后补数值」的临时条目。</p>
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
    /** 维度 1「批量加成」：Σ基数，加在基础批次上（ADD）。 */
    public static final String THROUGHPUT_BATCH_BONUS = id("throughput.batch_bonus");
    /** 维度 2「批次比例」：Σ比例，最终乘数 (1 + Σ)（ADD，**不是复利**）。 */
    public static final String THROUGHPUT_BATCH_RATIO = id("throughput.batch_ratio");
    /** 维度 3「间隔剩余」：吞噬间隔 = 基础间隔 × 本值（MULTIPLY_RAW，写 0.9 = 0.9 倍）。 */
    public static final String THROUGHPUT_INTERVAL_REMAINING =
            id("throughput.interval_remaining");

    /**
     * 旧因子 id：吞吐升级的「每级增量」，<b>Phase 2 已退役</b>（不在 REGISTRY 里）。
     *
     * <p><b>历史与教训</b>：Phase 0 的 R1 回归就是把它从 REGISTRY 删掉、
     * 却没同步改 {@code bandwidth.json} 的 effects 造成的 ——
     * 校验器报 {@code UNKNOWN_FACTOR}(fatal) → 隔离该节点 → 购买闸门报 {@code NO_NODE}
     * → <b>玩家买不了吞吐升级</b>，且编译通过、无异常日志。</p>
     *
     * <p>Phase 2 按正确顺序退役：<b>先把 {@code bandwidth.json} 改成引用
     * {@code throughput.batch_bonus}，再移除本注册</b>，同一次改动完成。
     * 保留常量只为让第三方数据包仍写旧名时得到可读的 {@code UNKNOWN_FACTOR} 诊断。</p>
     */
    @Deprecated
    public static final String THROUGHPUT_PER_LEVEL = id("throughput.per_level");
    public static final String OUTPUT_MAX_VOID_ENERGY = id("output.max_void_energy");
    public static final String OUTPUT_MULTIPLIER_BONUS = id("output.multiplier_bonus");
    /**
     * {@code output.contact_curve_k}（k）的 id 常量。
     *
     * <p><b>默认值 2.0、范围 {@code [0.01, 20.0]} 为用户 2026-11-29 正式裁决值</b>
     * （此前的 {@code [1, 20]} 已作废）。该常量已注册，见 {@code REGISTRY}
     * 里对应的 {@code reg(...)} 调用；数值改动只需改那一行，不影响任何调用点。</p>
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
                "联系度曲线的参考吞吐；默认 Q_ref=64、k=1 时对应 25% 联系度。对数曲线的横轴尺度。");

        reg(CONTACT_LOG_BEND, FactorDef.FactorType.DOUBLE, 1.0D,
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

        reg(CONTACT_DECAY_TICKS, FactorDef.FactorType.INT, 0.0D,
                MergeRule.ADD, onlyAdd(),
                0.0D, 180000.0D, Stage.CONTACT_FOLLOW,
                "ticks",
                "节点对基础下降时长的累加量；默认 0，由配置提供基础值。");

        // ---- ① 吞吐（Phase 2 / M2-061：三维结构）-------------------------------------------
        //
        // 用户 2026-11-29 定案的**三维**结构（不是一个标量）：
        //
        //   维度 1  批量加成 batch_bonus      Σ 加法，加在基础批次上
        //   维度 2  批次比例 batch_ratio      Σ 比例，1 + Σ 后乘上去
        //   维度 3  间隔剩余 interval_remaining Π 各节点的绝对倍率
        //
        //   单次吞吐量 Q_batch = (throughput.base + Σ batch_bonus) × (1 + Σ batch_ratio)
        //   吞噬间隔   I       = 20t × Π interval_remaining          下限 1t
        //   吞吐速率   Q_tick  = Q_batch / I
        //   每秒吞吐   Q_second = Q_batch × 20 / I
        //
        // ⚠ 这三个维度**不是**完备定义（用户明确要求记录下来）：
        //   将来允许继续加入新的吞吐影响因素（例如「并行通道数」「突发倍率」）。
        //   现在的三个维度只是**当前版本**的全部影响因素，不宣称已封闭。
        //
        // 三个因子 + base 的分工（互不重叠）：
        //     throughput.base               基础批次量（不被节点改，留给配置/模块/时代）
        //     throughput.batch_bonus        Σ基数：每个节点 +N（ADD，线性累加）
        //     throughput.batch_ratio        Σ比例：每个节点 +x%（ADD 求和后 1+Σ，**不是复利**）
        //     throughput.interval_remaining 间隔剩余比例（MULTIPLY_RAW，写 0.9 = 变成 0.9 倍）
        //
        // ⚠ 为什么 batch_ratio 用 ADD 而不是 MULTIPLY（Phase 2 修正）：
        //   用户裁决原文「两个节点各 +10% 应当得到 1.20，不是 1.21」。
        //   用 MULTIPLY（复利）：(1+0.1)×(1+0.1) = 1.21 —— 多出来的 0.01 是复利效应，
        //   与「比例相加」的直觉不符。用 ADD 累计 Σ=0.20，再统一 1+Σ = 1.20。
        //
        // ⚠ 为什么 interval_remaining 用 MULTIPLY_RAW 而不是 MULTIPLY（Phase 2 修正）：
        //   MULTIPLY 乘的是 (1+v)，写 0.9 会变成 ×1.9 —— 间隔变长 3.6 倍，荒谬且无报错。
        //   MULTIPLY_RAW 乘的是 v 本身，写 0.9 就是「变成 0.9 倍」。
        //   这正是 Phase 1 引入 MULTIPLY_RAW 的目的。
        reg(THROUGHPUT_BASE, FactorDef.FactorType.DOUBLE, 20.0D,
                MergeRule.ADD, Set.of(MergeRule.ADD, MergeRule.MULTIPLY,
                        MergeRule.OVERRIDE),
                0.0D, 1.0E9D, Stage.THROUGHPUT,
                "items/event",
                "基础批次量：每次吞噬的基础个数。默认 20 = 间隔 20t 时恰好 1 个/tick。"
                        + "这是**测试值**，不是最终平衡设计。");

        reg(THROUGHPUT_BATCH_BONUS, FactorDef.FactorType.DOUBLE, 0.0D,
                MergeRule.ADD, Set.of(MergeRule.ADD),
                0.0D, 1.0E9D, Stage.THROUGHPUT,
                "items",
                "Σ基数（维度 1）：所有「+N 单次吞吐」节点的累加量，加在 throughput.base 上。"
                        + "默认 0 = 不加成。");

        reg(THROUGHPUT_BATCH_RATIO, FactorDef.FactorType.DOUBLE, 0.0D,
                MergeRule.ADD, Set.of(MergeRule.ADD),
                -0.99D, 1.0E6D, Stage.THROUGHPUT,
                "ratio",
                "Σ比例（维度 2）：所有「+x% 单次吞吐」节点的**求和**。"
                        + "最终乘数为 (1 + Σ)，所以两个 +10% 得到 ×1.20 而不是 ×1.21。"
                        + "默认 0 = 不加成（1+0 = 1）。");

        reg(THROUGHPUT_INTERVAL_REMAINING, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.MULTIPLY_RAW, Set.of(MergeRule.MULTIPLY_RAW),
                0.01D, 100.0D, Stage.THROUGHPUT,
                "ratio",
                "间隔剩余比例（维度 3）：吞噬间隔 = 基础间隔 × 本值。"
                        + "每个「−10% 间隔」节点写 0.9，两个这样的节点得到 0.81。"
                        + "默认 1.0 = 间隔不变（**不是 0** —— 0 会让间隔归零）。"
                        + "下限 0.01 防止把间隔压成 0；实际间隔另有 1 tick 的地板。");

        // ⚠ Phase 0 / R1 兼容修复 + Phase 2 退役：旧因子。
        //
        // 它当前**已从 REGISTRY 移除**（见下方说明），但带宽节点改成引用
        // throughput.batch_bonus，所以内置数据包不再引用它。
        // 保留常量只为让第三方数据包引用旧名时能得到 UNKNOWN_FACTOR 的可读诊断，
        // 而不是静默无效果。

        // ---- ④ 输出 ----------------------------------------------------------------------
        // 完整公式（因子规格唯一权威表见 docs/design/FACTOR_SPEC.md）：
        //   P_AE = P_base + V_max · F(C,k) · M_C · η · M_o
        //   F(C) = (e^{kC} - 1) / (e^k - 1)，M_C = 1 + B_C，M_o = 1 + B_o
        // 六个输出因子职责互不重叠，任何一个都不能被另一个替代。

        // ⚠ 旧名 output.base 已改为 output.max_void_energy（2026-11-29）。
        // 它放大的是「虚空能获取量 V」，不是最终 AE/t 硬上限 ——
        // 旧名会被读成「产出不能超过 256」，那是对本因子的误读。
        reg(OUTPUT_MAX_VOID_ENERGY, FactorDef.FactorType.DOUBLE, 36864.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.ADD, MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                0.0D, 1.0E9D, Stage.OUTPUT,
                "void_energy",
                "V_max：虚空能获取基数，放大整个 V（不是最终 AE/t 硬上限）；ADD 提升基数，MULTIPLY 按 (1 + value) 复利缩放，例如 value=0.03 表示 +3%。");

        // ⚠⚠ contact_curve_k 与 contact.log_bend（k_g）是**两个不同参数**。
        // 前者决定 F(C) 的曲线形状，后者决定 G(Q) 的弯曲度，禁止混用。
        //
        // 默认值 2.0、范围 [0.01, 20.0] 为用户 2026-11-29 正式裁决值。
        // 允许 MULTIPLY / OVERRIDE（不允许 ADD：k 是形状参数不是增量）。
        reg(OUTPUT_CONTACT_CURVE_K, FactorDef.FactorType.DOUBLE, 2.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.MULTIPLY, MergeRule.OVERRIDE),
                0.01D, 20.0D, Stage.OUTPUT,
                "dimensionless",
                "F(C) 的曲线形状参数 k：F(C)=(e^{kC}-1)/(e^k-1)。"
                        + "与 contact.log_bend（k_g，G(Q) 的弯曲度）是不同参数，禁止混用。"
                        + "默认值 2.0、范围 [0.01, 20.0] 为用户 2026-11-29 正式裁决值。");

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
        // 而 η=0 会让整条产出归零且除零风险高。
        // 下限 0.01 为用户 2026-11-29 正式裁决值。
        reg(OUTPUT_EFFICIENCY, FactorDef.FactorType.DOUBLE, 1.0D,
                MergeRule.MULTIPLY, Set.of(MergeRule.ADD, MergeRule.MULTIPLY),
                0.01D, 4.0D, Stage.OUTPUT,
                "ratio",
                "η：虚空能转化为 AE/FE 的效率。下限 0.01 为用户 2026-11-29 正式裁决值"
                        + "（η=0 会让产出归零且除零风险高）。");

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
