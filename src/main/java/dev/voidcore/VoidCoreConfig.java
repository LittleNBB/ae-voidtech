package dev.voidcore;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端/服务端共享的 COMMON 配置（生成 {@code run/config/voidcore-common.toml}）。
 *
 * <p>键表机械转录自 PLAN §5.3 常量表；Slice 1 起带宽整数化（1.0/tick = 20 个/秒，每级 +1），
 * 并删除已废除的缓冲上限键（核心不存物质，供给缓存在外部）。分组：generation / feeding /
 * economy / link / debug。C 环通过 {@link #PARAMS} 与 {@link Params} 取值，**不得**在逻辑里
 * 硬编码这些常量。</p>
 *
 * <p>注意：{@code ModConfigSpec} 的 {@code get()} 只在配置加载完成后可用（服务端启动后），
 * 在 {@code @Mod} 构造函数里读取会抛 {@code IllegalStateException}。</p>
 */
public final class VoidCoreConfig {

    private VoidCoreConfig() {
    }

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ---- generation --------------------------------------------------------------------
    public static final ModConfigSpec.DoubleValue BASE_AE_PER_TICK;
    public static final ModConfigSpec.DoubleValue MAX_AE_PER_TICK;
    public static final ModConfigSpec.DoubleValue CONTACT_CURVE_EXP;
    public static final ModConfigSpec.DoubleValue OUTPUT_BONUS_PER_LEVEL;

    // ---- feeding ----------------------------------------------------------------------
    public static final ModConfigSpec.DoubleValue BANDWIDTH_BASE;
    public static final ModConfigSpec.DoubleValue BANDWIDTH_PER_LEVEL;
    public static final ModConfigSpec.DoubleValue CONTACT_GAIN_PER_UNIT;
    public static final ModConfigSpec.DoubleValue CONTACT_DECAY_PER_TICK;
    public static final ModConfigSpec.IntValue EMA_WINDOW_TICKS;

    // ---- contact（2026-11-29 对数型目标映射 + 平滑追随）----------------------------------
    /** 达到 {@code C_max} 所需的参考吞吐（个/tick）。联系度曲线的横轴尺度。 */
    public static final ModConfigSpec.DoubleValue CONTACT_Q_REFERENCE;
    /** 对数曲线弯曲程度。越大越接近「硬阈值」。 */
    public static final ModConfigSpec.DoubleValue CONTACT_LOG_BEND;
    /** 输入映射能给出的联系度上限（时代上限 {@code C_cap} 另行施加）。 */
    public static final ModConfigSpec.DoubleValue CONTACT_MAX;
    /** 上升速率**下限**（个/tick）。实际步长是 {@code max(它, gap/riseTicksMax)}。 */
    public static final ModConfigSpec.DoubleValue CONTACT_RISE_MIN_PER_TICK;
    /** 任何上升都必须在这个 tick 数内完成（200 = 10 秒）。速率上不封顶。 */
    public static final ModConfigSpec.IntValue CONTACT_RISE_TICKS_MAX;
    /** 满量程下降所需 tick 数（20000 = 1000 秒）。刻意比上升慢 100 倍。 */
    public static final ModConfigSpec.IntValue CONTACT_DECAY_TICKS;

    // ---- economy ----------------------------------------------------------------------
    public static final ModConfigSpec.DoubleValue FE_PER_AE;
    public static final ModConfigSpec.IntValue FE_BUFFER_CAPACITY;

    // ---- link -------------------------------------------------------------------------
    public static final ModConfigSpec.DoubleValue LINK_MAX_DISTANCE;
    public static final ModConfigSpec.BooleanValue LINK_CROSS_DIMENSION;

    // ---- debug ------------------------------------------------------------------------
    public static final ModConfigSpec.BooleanValue DEBUG_LOG_ENERGY_PER_SECOND;

    public static final ModConfigSpec SPEC;

    static {
        BUILDER.comment("Contact / generation curve (PLAN 5.3 step 8-9).").push("generation");
        BASE_AE_PER_TICK = BUILDER
                .comment("Fallback output at contact = 0, in AE/t.")
                .defineInRange("baseAePerTick", 1.0D, 0.0D, 10000.0D);
        MAX_AE_PER_TICK = BUILDER
                .comment("Reference output at contact = 1, in AE/t.")
                .defineInRange("maxAePerTick", 256.0D, 0.0D, 100000.0D);
        CONTACT_CURVE_EXP = BUILDER
                .comment("Curve steepness of pow(contact, exp).")
                .defineInRange("contactCurveExp", 2.0D, 1.0D, 6.0D);
        OUTPUT_BONUS_PER_LEVEL = BUILDER
                .comment("Multiplier added per output upgrade level (+50% per level by default).")
                .defineInRange("outputBonusPerLevel", 0.5D, 0.0D, 10.0D);
        BUILDER.pop();

        BUILDER.comment("Feeding speed model (PLAN 5.3 step 1-7).").push("feeding");
        BANDWIDTH_BASE = BUILDER
                .comment("Base digestion bandwidth, in items per tick (1.0 = 20 items per second).")
                .defineInRange("bandwidthBase", 1.0D, 1.0D, 100.0D);
        BANDWIDTH_PER_LEVEL = BUILDER
                .comment("Bandwidth added per bandwidth upgrade level, in items per tick.")
                .defineInRange("bandwidthPerLevel", 1.0D, 0.0D, 100.0D);
        CONTACT_GAIN_PER_UNIT = BUILDER
                .comment("Contact gained per digested unit at full speed.")
                .defineInRange("contactGainPerUnit", 0.0025D, 0.0D, 1.0D);
        CONTACT_DECAY_PER_TICK = BUILDER
                .comment("Contact lost per tick while idling (multiplied by 1 - speedRatio).")
                .defineInRange("contactDecayPerTick", 0.0002D, 0.0D, 1.0D);
        EMA_WINDOW_TICKS = BUILDER
                .comment("Window of the feeding-speed moving average, in ticks (100 = 5 seconds).")
                .defineInRange("emaWindowTicks", 100, 5, 1200);
        BUILDER.pop();

        // ---- 联系度目标映射（2026-11-29 用户裁决：对数型）----------------------------------
        //
        // C_target = C_max * ln(1 + k*Q) / ln(1 + k*Q_ref)
        //
        // 设计目标：前期提高供料速度能以较小投入获得明显提升；后期想继续提高需要越来越大的
        // 吞吐量。这是「手动喂料 → 漏斗 → 自动化」的成长曲线。
        BUILDER.comment("Contact target curve (2026-11-29 verdict: logarithmic mapping).")
                .push("contact");
        CONTACT_Q_REFERENCE = BUILDER
                .comment("Reference throughput, in items per tick, at which C_target reaches C_max.",
                        "This is the throughput axis' scale: feed below it and contact is partial.",
                        "TEST VALUE (64/t = 1280 items/s). Real numbers are still undecided.")
                .defineInRange("qReference", 64.0D, 1.0E-6D, 1.0E9D);
        CONTACT_LOG_BEND = BUILDER
                .comment("How sharply the logarithmic curve bends. Larger = closer to a hard threshold.",
                        "TEST VALUE. Real balance is still undecided.")
                .defineInRange("logBend", 10.0D, 1.0E-6D, 1.0E6D);
        CONTACT_MAX = BUILDER
                .comment("Upper bound of contact from the input mapping alone.",
                        "The era cap (C_cap) is applied on top of this elsewhere.")
                .defineInRange("contactMax", 1.0D, 0.0D, 1.0D);
        CONTACT_RISE_MIN_PER_TICK = BUILDER
                .comment("MINIMUM contact rise per tick. Not a constant rate: the actual step is",
                        "max(this, gap / riseTicksMax) — so it accelerates for large gaps and is",
                        "never slower than this floor.")
                .defineInRange("riseMinPerTick", 0.005D, 1.0E-6D, 1.0D);
        CONTACT_RISE_TICKS_MAX = BUILDER
                .comment("Upper bound on how long any rise may take, in ticks (200 = 10s at 20 TPS).",
                        "Any gap is closed within this many ticks, no matter how large.")
                .defineInRange("riseTicksMax", 200, 1, 20000);
        CONTACT_DECAY_TICKS = BUILDER
                .comment("How long a full-range contact DROP takes, in ticks (20000 = 1000s).",
                        "Deliberately 100x slower than the rise: brief supply gaps must not crash it.")
                .defineInRange("decayTicks", 20000, 200, 200000);
        BUILDER.pop();

        BUILDER.comment("Energy economy (PLAN 5.6 / 5.7).").push("economy");
        FE_PER_AE = BUILDER
                .comment("FE produced per AE when the compatibility card is installed.")
                .defineInRange("fePerAe", 2.0D, 0.01D, 100.0D);
        FE_BUFFER_CAPACITY = BUILDER
                .comment("Internal FE buffer capacity in compatibility-card mode.")
                .defineInRange("feBufferCapacity", 100000, 0, Integer.MAX_VALUE);
        BUILDER.pop();

        BUILDER.comment("Panel <-> core binding (PLAN 6.4).").push("link");
        LINK_MAX_DISTANCE = BUILDER
                .comment("Max distance between panel and core; 0 disables the check.")
                .defineInRange("maxDistance", 32.0D, 0.0D, 512.0D);
        LINK_CROSS_DIMENSION = BUILDER
                .comment("Whether a panel may bind to a core in another dimension.")
                .define("crossDimension", true);
        BUILDER.pop();

        BUILDER.comment("Diagnostics only; leave disabled in normal play.").push("debug");
        DEBUG_LOG_ENERGY_PER_SECOND = BUILDER
                .comment("Log the produced AE per second of every core (spammy).")
                .define("logEnergyPerSecond", false);
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    /**
     * {@code CoreMath} 的入参快照（PLAN §5.3 的常量集合）。
     *
     * <p>record 而非静态字段直读，是为了让 {@code CoreMath} 保持纯函数、可单测（M2 加 JUnit）。</p>
     */
    /** 兼容构造器用的联系度默认值（与 {@code BUILDER} 里的默认值保持一致）。 */
    private static final double DEFAULT_Q_REFERENCE = 64.0D;
    private static final double DEFAULT_LOG_BEND = 10.0D;
    private static final double DEFAULT_RISE_MIN = 0.005D;
    private static final int DEFAULT_RISE_TICKS_MAX = 200;
    private static final int DEFAULT_DECAY_TICKS = 20000;

    public record Params(
            double baseAePerTick,
            double maxAePerTick,
            double contactCurveExp,
            double outputBonusPerLevel,
            double bandwidthBase,
            double bandwidthPerLevel,
            double contactGainPerUnit,
            double contactDecayPerTick,
            int emaWindowTicks,
            // ---- 联系度目标映射（2026-11-29 对数型）--------------------------------------
            double contactQReference,
            double contactLogBend,
            double contactMax,
            double contactRiseMinPerTick,
            int contactRiseTicksMax,
            int contactDecayTicks) {

        /**
         * 兼容旧签名的构造器（13 参 → 9 参）。
         *
         * <p>保留它只为让还没跟上改造的调用点继续编译；新代码一律用完整 15 参版本。
         * 联系度相关的新字段给「旧模型会用到的等价默认值」，不至于一构造就得到 0
         * （那会让 target 恒为 0，核心永远不发电）。</p>
         */
        public Params(double baseAePerTick, double maxAePerTick, double contactCurveExp,
                      double outputBonusPerLevel, double bandwidthBase, double bandwidthPerLevel,
                      double contactGainPerUnit, double contactDecayPerTick, int emaWindowTicks) {
            this(baseAePerTick, maxAePerTick, contactCurveExp, outputBonusPerLevel,
                    bandwidthBase, bandwidthPerLevel, contactGainPerUnit, contactDecayPerTick,
                    emaWindowTicks,
                    DEFAULT_Q_REFERENCE, DEFAULT_LOG_BEND, 1.0D,
                    DEFAULT_RISE_MIN, DEFAULT_RISE_TICKS_MAX, DEFAULT_DECAY_TICKS);
        }

        /** 读当前配置值构造快照。只能在配置加载后调用（服务端 tick / 事件里）。 */
        public static Params fromConfig() {
            return new Params(
                    BASE_AE_PER_TICK.get(),
                    MAX_AE_PER_TICK.get(),
                    CONTACT_CURVE_EXP.get(),
                    OUTPUT_BONUS_PER_LEVEL.get(),
                    BANDWIDTH_BASE.get(),
                    BANDWIDTH_PER_LEVEL.get(),
                    CONTACT_GAIN_PER_UNIT.get(),
                    CONTACT_DECAY_PER_TICK.get(),
                    EMA_WINDOW_TICKS.get(),
                    CONTACT_Q_REFERENCE.get(),
                    CONTACT_LOG_BEND.get(),
                    CONTACT_MAX.get(),
                    CONTACT_RISE_MIN_PER_TICK.get(),
                    CONTACT_RISE_TICKS_MAX.get(),
                    CONTACT_DECAY_TICKS.get());
        }
    }

    /** 便捷常量：逻辑代码里统一的浮点容差。 */
    public static Params PARAMS() {
        return Params.fromConfig();
    }
}
