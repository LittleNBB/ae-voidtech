package dev.voidcore;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 客户端/服务端共享的 COMMON 配置（生成 {@code run/config/voidcore-common.toml}）。
 *
 * <p>键表机械转录自 PLAN §5.3 常量表，默认值与范围一字不改。分组：generation / feeding /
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
    public static final ModConfigSpec.DoubleValue PENDING_BUFFER_UNITS;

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
                .comment("Base digestion bandwidth, in units per tick (0.05 = 1 item per second).")
                .defineInRange("bandwidthBase", 0.05D, 0.001D, 100.0D);
        BANDWIDTH_PER_LEVEL = BUILDER
                .comment("Bandwidth added per bandwidth upgrade level, in units per tick.")
                .defineInRange("bandwidthPerLevel", 0.05D, 0.0D, 100.0D);
        CONTACT_GAIN_PER_UNIT = BUILDER
                .comment("Contact gained per digested unit at full speed.")
                .defineInRange("contactGainPerUnit", 0.0025D, 0.0D, 1.0D);
        CONTACT_DECAY_PER_TICK = BUILDER
                .comment("Contact lost per tick while idling (multiplied by 1 - speedRatio).")
                .defineInRange("contactDecayPerTick", 0.0002D, 0.0D, 1.0D);
        EMA_WINDOW_TICKS = BUILDER
                .comment("Window of the feeding-speed moving average, in ticks (100 = 5 seconds).")
                .defineInRange("emaWindowTicks", 100, 5, 1200);
        PENDING_BUFFER_UNITS = BUILDER
                .comment("Cap of the pending-units buffer; overflow is discarded and counted as waste.")
                .defineInRange("pendingBufferUnits", 256.0D, 0.0D, 10000.0D);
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
            double pendingBufferUnits) {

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
                    PENDING_BUFFER_UNITS.get());
        }
    }

    /** 便捷常量：逻辑代码里统一的浮点容差。 */
    public static Params PARAMS() {
        return Params.fromConfig();
    }
}
