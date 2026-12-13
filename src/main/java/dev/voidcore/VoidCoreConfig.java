package dev.voidcore;

import dev.voidcore.logic.VoidPortalRules;
import java.util.function.Consumer;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 配置定义与 {@code CoreMath} 的入参快照。
 *
 * <h2>加一个新数值参数：改三行，不碰任何调用点</h2>
 *
 * <ol>
 *   <li>{@code [section]} 段里加一行 {@code NUM("名字", 默认值, 最小, 最大, "注释"...)}
 *       或 {@code INT(...)}；</li>
 *   <li>{@link Params} 的 {@link Params.Mutable} 里加一个同名字段；</li>
 *   <li>{@link Params} 主类里加一个同名字段（给同一个初值）。</li>
 * </ol>
 *
 * <p><b>不需要</b>改：任何构造器、{@code fromConfig}（它按名字自动认领）、
 * 任何调用点、任何测试的位置参数。</p>
 *
 * <h2>为什么废弃了「15 个位置参数的 record」</h2>
 *
 * <p>改造前 {@code Params} 是 15 参 record，加参数要同步改 6 处，更糟的是它会
 * <b>静默出错</b>：{@code UpgradeTree#applyEffects} 用 9 参兼容构造器重建 Params，
 * 于是 2026-11-29 新增的 6 个联系度参数在「买了 contact 升级」之后<b>全部退回默认值</b>。
 * 编译器不报警——那个重载看起来完全合法。</p>
 *
 * <p>现在 {@code Params} 是不可变类 + <b>具名字段</b>，派生用
 * {@link Params#derive}：只写要改的那一个字段，其余自动带过去。
 * 「漏传导致退默认」在结构上不可能再发生。</p>
 */
public final class VoidCoreConfig {

    private VoidCoreConfig() {
    }

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // =====================================================================================
    // 声明助手
    // =====================================================================================

    /** 声明一个 double 数值参数。参数名必须与 {@code Params} 的字段名一致。 */
    private static void NUM(String name, double def, double min, double max, String... comment) {
        BUILDER.comment(comment);
        BUILDER.defineInRange(key(name), def, min, max);
    }

    /** 声明一个 int 数值参数。参数名必须与 {@code Params} 的字段名一致。 */
    private static void INT(String name, int def, int min, int max, String... comment) {
        BUILDER.comment(comment);
        BUILDER.defineInRange(key(name), def, min, max);
    }

    /**
     * 参数名 → 配置键。
     *
     * <p>去掉 {@code contact}/{@code link} 前缀，让 toml 里的键与既有文档/用户习惯一致
     * （{@code contact.qReference} 而不是 {@code contact.contactQReference}）。
     * 其它名字原样使用。</p>
     */
    private static String key(String name) {
        if (name.startsWith("contact") && name.length() > "contact".length()
                && Character.isUpperCase(name.charAt("contact".length()))) {
            return Character.toLowerCase(name.charAt("contact".length()))
                    + name.substring("contact".length() + 1);
        }
        if (name.startsWith("link") && name.length() > "link".length()
                && Character.isUpperCase(name.charAt("link".length()))) {
            return Character.toLowerCase(name.charAt("link".length()))
                    + name.substring("link".length() + 1);
        }
        return name;
    }

    // =====================================================================================
    // 参数声明 —— 加参数只改这一段
    // =====================================================================================

    // ---- generation ----------------------------------------------------------------------
    private static ModConfigSpec.DoubleValue BASE_AE_PER_TICK;
    private static ModConfigSpec.DoubleValue MAX_AE_PER_TICK;
    private static ModConfigSpec.DoubleValue CONTACT_CURVE_EXP;
    private static ModConfigSpec.DoubleValue OUTPUT_BONUS_PER_LEVEL;

    // ---- feeding -------------------------------------------------------------------------
    private static ModConfigSpec.DoubleValue BANDWIDTH_BASE;
    private static ModConfigSpec.DoubleValue BANDWIDTH_PER_LEVEL;
    private static ModConfigSpec.DoubleValue CONTACT_GAIN_PER_UNIT;
    private static ModConfigSpec.DoubleValue CONTACT_DECAY_PER_TICK;
    private static ModConfigSpec.IntValue EMA_WINDOW_TICKS;

    // ---- contact -------------------------------------------------------------------------
    private static ModConfigSpec.DoubleValue CONTACT_Q_REFERENCE;
    private static ModConfigSpec.DoubleValue CONTACT_LOG_BEND;
    private static ModConfigSpec.DoubleValue CONTACT_MAX;
    private static ModConfigSpec.DoubleValue CONTACT_RISE_MIN_PER_TICK;
    private static ModConfigSpec.IntValue CONTACT_RISE_TICKS_MAX;
    private static ModConfigSpec.IntValue CONTACT_DECAY_TICKS;

    // ---- weaving -------------------------------------------------------------------------
    private static ModConfigSpec.IntValue WEAVING_FULL_PROGRESS_COST;
    private static ModConfigSpec.DoubleValue WEAVING_CONTACT_BONUS;

    // ---- economy -------------------------------------------------------------------------
    private static ModConfigSpec.DoubleValue FE_PER_AE;
    private static ModConfigSpec.IntValue FE_BUFFER_CAPACITY;

    // ---- link ----------------------------------------------------------------------------
    private static ModConfigSpec.DoubleValue LINK_MAX_DISTANCE;

    public static final ModConfigSpec.IntValue PORTAL_MAX_DISTANCE;

    // ---- 开关（不是数值参数，不进 Params）--------------------------------------------------
    public static final ModConfigSpec.BooleanValue LINK_CROSS_DIMENSION;
    public static final ModConfigSpec.BooleanValue DEBUG_LOG_ENERGY_PER_SECOND;

    public static final ModConfigSpec SPEC;

    static {
        BUILDER.comment("Void portals.").push("portal");
        PORTAL_MAX_DISTANCE = BUILDER.comment("Maximum distance in blocks between the two ends of a portal opened with the crosshair.")
                .translation("voidcore.configuration.portal.maxDistance")
                .defineInRange("maxDistance", VoidPortalRules.DEFAULT_MAX_PAIR_DISTANCE, 2, 512);
        BUILDER.pop();

        BUILDER.comment("Contact / generation curve.").push("generation");
        BUILDER.comment("Fallback output at contact = 0, in AE/t.", "Default: 1.0");
        BASE_AE_PER_TICK = BUILDER.defineInRange("baseAePerTick", 1.0D, 0.0D, 10000.0D);
        BUILDER.comment("Reference output at contact = 1, in AE/t.", "Default: 256.0");
        MAX_AE_PER_TICK = BUILDER.defineInRange("maxAePerTick", 256.0D, 0.0D, 100000.0D);
        BUILDER.comment("Curve steepness of pow(contact, exp).", "Default: 2.0");
        CONTACT_CURVE_EXP = BUILDER.defineInRange("contactCurveExp", 2.0D, 1.0D, 6.0D);
        BUILDER.comment("Multiplier added per output upgrade level (+50% per level by default).",
                "Default: 0.5");
        OUTPUT_BONUS_PER_LEVEL = BUILDER.defineInRange("outputBonusPerLevel", 0.5D, 0.0D, 10.0D);
        BUILDER.pop();

        BUILDER.comment("Feeding speed model.").push("feeding");
        BUILDER.comment("Base digestion bandwidth, in items per tick (1.0 = 20 items per second).",
                "Default: 1.0");
        BANDWIDTH_BASE = BUILDER.defineInRange("bandwidthBase", 1.0D, 0.0D, 1.0E9D);
        BUILDER.comment("Bandwidth added per bandwidth upgrade level, in items per tick.",
                "Default: 1.0");
        BANDWIDTH_PER_LEVEL = BUILDER.defineInRange("bandwidthPerLevel", 1.0D, 0.0D, 1.0E9D);
        BUILDER.comment("Legacy knob kept for config compatibility. The log-target contact model",
                "no longer uses it directly (contact is driven by contact.qReference / logBend).",
                "Default: 0.0025");
        CONTACT_GAIN_PER_UNIT = BUILDER.defineInRange("contactGainPerUnit", 0.0025D, 0.0D, 1.0D);
        BUILDER.comment("Legacy knob kept for config compatibility. See contact.decayTicks instead.",
                "Default: 2.0E-4");
        CONTACT_DECAY_PER_TICK = BUILDER.defineInRange("contactDecayPerTick", 0.0002D, 0.0D, 1.0D);
        BUILDER.comment("Window of the feeding-speed moving average, in ticks (100 = 5 seconds).",
                "Default: 100");
        EMA_WINDOW_TICKS = BUILDER.defineInRange("emaWindowTicks", 100, 5, 1200);
        BUILDER.pop();

        BUILDER.comment("Contact target curve (logarithmic input mapping).").push("contact");
        BUILDER.comment("Reference throughput, in items per tick, at which C_target reaches C_max.",
                "This is the throughput axis' scale: feed below it and contact is partial.",
                "TEST VALUE (64/t = 1280 items/s). Real numbers are still undecided.");
        CONTACT_Q_REFERENCE = BUILDER.defineInRange("qReference", 64.0D, 1.0E-6D, 1.0E9D);
        BUILDER.comment("How sharply the logarithmic curve bends. Larger = closer to a hard",
                "threshold. TEST VALUE. Real balance is still undecided.");
        CONTACT_LOG_BEND = BUILDER.defineInRange("logBend", 10.0D, 1.0E-6D, 1.0E6D);
        BUILDER.comment("Upper bound of contact from the input mapping alone.",
                "The era cap (C_cap) is applied on top of this elsewhere.");
        CONTACT_MAX = BUILDER.defineInRange("contactMax", 1.0D, 0.0D, 1.0D);
        BUILDER.comment("MINIMUM contact rise per tick. NOT a constant rate: the actual step is",
                "max(this, gap / riseTicksMax) -- it accelerates for large gaps and is never",
                "slower than this floor.");
        CONTACT_RISE_MIN_PER_TICK = BUILDER.defineInRange("riseMinPerTick", 0.005D, 1.0E-6D, 1.0D);
        BUILDER.comment("Upper bound on how long any rise may take, in ticks (200 = 10s at 20 TPS).",
                "Any gap is closed within this many ticks, no matter how large.");
        CONTACT_RISE_TICKS_MAX = BUILDER.defineInRange("riseTicksMax", 200, 1, 20000);
        BUILDER.comment("How long a full-range contact DROP takes, in ticks (20000 = 1000s).",
                "Deliberately 100x slower than the rise: brief supply gaps must not crash it.");
        CONTACT_DECAY_TICKS = BUILDER.defineInRange("decayTicks", 20000, 200, 200000);
        BUILDER.pop();

        BUILDER.comment("Void weaving ring (second ring).").push("weaving");
        BUILDER.comment("Void crystals that must be invested to complete the weaving ring's progress.",
                "Default: 1000");
        WEAVING_FULL_PROGRESS_COST = BUILDER.defineInRange("fullProgressCost", 1000, 1, 1000000);
        BUILDER.comment("output.contact_bonus granted at full progress (+25% by default).",
                "Default: 0.25");
        WEAVING_CONTACT_BONUS = BUILDER.defineInRange("contactBonus", 0.25D, 0.0D, 10.0D);
        BUILDER.pop();

        BUILDER.comment("Energy economy.").push("economy");
        BUILDER.comment("FE produced per AE when the compatibility card is installed.",
                "Default: 2.0");
        FE_PER_AE = BUILDER.defineInRange("fePerAe", 2.0D, 0.01D, 100.0D);
        BUILDER.comment("Internal FE buffer capacity in compatibility-card mode.",
                "Default: 100000");
        FE_BUFFER_CAPACITY = BUILDER.defineInRange("feBufferCapacity", 100000, 0, Integer.MAX_VALUE);
        BUILDER.pop();

        BUILDER.comment("Panel <-> core binding.").push("link");
        BUILDER.comment("Max distance between panel and core; 0 disables the check.",
                "Default: 32.0");
        LINK_MAX_DISTANCE = BUILDER.defineInRange("maxDistance", 32.0D, 0.0D, 512.0D);
        BUILDER.comment("Whether a panel may bind to a core in another dimension.");
        LINK_CROSS_DIMENSION = BUILDER.define("crossDimension", true);
        BUILDER.pop();

        BUILDER.comment("Diagnostics only; leave disabled in normal play.").push("debug");
        BUILDER.comment("Log the produced AE per second of every core (spammy).");
        DEBUG_LOG_ENERGY_PER_SECOND = BUILDER.define("logEnergyPerSecond", false);
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    // =====================================================================================
    // Params：不可变 + 具名字段 + derive
    // =====================================================================================

    /**
     * {@code CoreMath} 的入参快照。
     *
     * <p><b>加参数</b>：在上面声明一个配置项 + 在 {@link Mutable} 加字段 + 在这里加字段。
     * 不要为它加构造器，也不要写逐字段复制的代码——{@link #derive} 会处理。</p>
     */
    public static final class Params {

        // ---- generation ------------------------------------------------------------------
        public final double baseAePerTick;
        public final double maxAePerTick;
        public final double contactCurveExp;
        public final double outputBonusPerLevel;

        // ---- feeding ---------------------------------------------------------------------
        public final double bandwidthBase;
        public final double bandwidthPerLevel;
        public final double contactGainPerUnit;
        public final double contactDecayPerTick;
        public final int emaWindowTicks;

        // ---- contact ---------------------------------------------------------------------
        public final double contactQReference;
        public final double contactLogBend;
        public final double contactMax;
        public final double contactRiseMinPerTick;
        public final int contactRiseTicksMax;
        public final int contactDecayTicks;

        // ---- economy ---------------------------------------------------------------------
        public final double fePerAe;
        public final int feBufferCapacity;

        // ---- link ------------------------------------------------------------------------
        public final double linkMaxDistance;

        // ---- weaving ---------------------------------------------------------------------
        /**
         * {@code weaving.fullProgressCost}：编织环满进度需要投入的虚空结晶数量。
         *
         * <p>正整数。它同时是 {@code CrystalReturn.weavingBonusRatio} 的 {@code target}
         * 与界面「已投入 / 目标」的分母 —— 填 0 会让进度永远不满、进度条除零，
         * 所以配置下界就是 1。</p>
         */
        public final int weavingFullProgressCost;

        /**
         * {@code weaving.contactBonus}：满进度时 {@code output.contact_bonus} 的加成量。
         *
         * <p>默认 0.25 表示 +25%。{@code output.contact_bonus} 是 ADD 因子，
         * 合并后乘数是 {@code 1 + B_C}。取值非负：负数等于奖励「不投入」。</p>
         */
        public final double weavingContactBonus;

        /** 全部取默认值（纯 JUnit 用，不依赖配置加载）。 */
        public Params() {
            Mutable d = new Mutable();
            baseAePerTick = d.baseAePerTick;
            maxAePerTick = d.maxAePerTick;
            contactCurveExp = d.contactCurveExp;
            outputBonusPerLevel = d.outputBonusPerLevel;
            bandwidthBase = d.bandwidthBase;
            bandwidthPerLevel = d.bandwidthPerLevel;
            contactGainPerUnit = d.contactGainPerUnit;
            contactDecayPerTick = d.contactDecayPerTick;
            emaWindowTicks = d.emaWindowTicks;
            contactQReference = d.contactQReference;
            contactLogBend = d.contactLogBend;
            contactMax = d.contactMax;
            contactRiseMinPerTick = d.contactRiseMinPerTick;
            contactRiseTicksMax = d.contactRiseTicksMax;
            contactDecayTicks = d.contactDecayTicks;
            fePerAe = d.fePerAe;
            feBufferCapacity = d.feBufferCapacity;
            linkMaxDistance = d.linkMaxDistance;
            weavingFullProgressCost = d.weavingFullProgressCost;
            weavingContactBonus = d.weavingContactBonus;
        }

        private Params(Mutable m) {
            baseAePerTick = m.baseAePerTick;
            maxAePerTick = m.maxAePerTick;
            contactCurveExp = m.contactCurveExp;
            outputBonusPerLevel = m.outputBonusPerLevel;
            bandwidthBase = m.bandwidthBase;
            bandwidthPerLevel = m.bandwidthPerLevel;
            contactGainPerUnit = m.contactGainPerUnit;
            contactDecayPerTick = m.contactDecayPerTick;
            emaWindowTicks = m.emaWindowTicks;
            contactQReference = m.contactQReference;
            contactLogBend = m.contactLogBend;
            contactMax = m.contactMax;
            contactRiseMinPerTick = m.contactRiseMinPerTick;
            contactRiseTicksMax = m.contactRiseTicksMax;
            contactDecayTicks = m.contactDecayTicks;
            fePerAe = m.fePerAe;
            feBufferCapacity = m.feBufferCapacity;
            linkMaxDistance = m.linkMaxDistance;
            weavingFullProgressCost = m.weavingFullProgressCost;
            weavingContactBonus = m.weavingContactBonus;
        }

        /**
         * 派生一个新快照：从<b>传入的 base</b> 起步，只改调用方赋值的字段。
         *
         * <p>用法：{@code Params.derive(base, p -> p.contactGainPerUnit = 0.01)}。</p>
         *
         * <p><b>为什么必须显式传 base、不能自己读配置</b>：{@code test} 源集没有
         * Minecraft / NeoForge classpath（{@code build.gradle} 的硬约束），
         * 任何触达 {@code ModConfigSpec} 的代码在纯 JUnit 里都会
         * {@code NoClassDefFoundError}。而且派生本来就该是「在给定快照上改一点」，
         * 不该偷偷重读配置——那会让 {@code applyEffects} 的顺序依赖配置加载状态。</p>
         *
         * <p>这是取代「9 参兼容构造器」的东西。那个构造器让
         * {@code UpgradeTree#applyEffects} 静默丢掉了 6 个新参数；现在它只写一行，
         * 其余字段从 {@code base} 自动带过去，<b>漏传在结构上不可能发生</b>。</p>
         */
        public static Params derive(Params base, Consumer<Mutable> mutator) {
            Mutable m = Mutable.from(base);
            mutator.accept(m);
            return new Params(m);
        }

        /** 从当前配置读取（只能在配置加载之后调用）。 */
        public static Params fromConfig() {
            return new Params(Mutable.fromConfig());
        }

        @Override
        public String toString() {
            return "Params{bw=" + bandwidthBase + "+" + bandwidthPerLevel + "xlvl"
                    + ", qRef=" + contactQReference + ", logBend=" + contactLogBend
                    + ", riseMin=" + contactRiseMinPerTick + ", riseTicks=" + contactRiseTicksMax
                    + ", decayTicks=" + contactDecayTicks + "}";
        }

        /**
         * 可写副本 —— <b>加新参数时在这里加一个字段</b>，其余什么都不用改。
         *
         * <p>所有字段都有内联初值，{@link #fromConfig} 再按配置覆盖。初值必须与
         * {@code BUILDER.defineInRange} 的默认值一致（有测试守护）。</p>
         */
        public static final class Mutable {
            // ---- generation --------------------------------------------------------------
            public double baseAePerTick = 1.0D;
            public double maxAePerTick = 256.0D;
            public double contactCurveExp = 2.0D;
            public double outputBonusPerLevel = 0.5D;

            // ---- feeding -----------------------------------------------------------------
            public double bandwidthBase = 1.0D;
            public double bandwidthPerLevel = 1.0D;
            public double contactGainPerUnit = 0.0025D;
            public double contactDecayPerTick = 0.0002D;
            public int emaWindowTicks = 100;

            // ---- contact -----------------------------------------------------------------
            public double contactQReference = 64.0D;
            public double contactLogBend = 10.0D;
            public double contactMax = 1.0D;
            public double contactRiseMinPerTick = 0.005D;
            public int contactRiseTicksMax = 200;
            public int contactDecayTicks = 20000;

            // ---- economy -----------------------------------------------------------------
            public double fePerAe = 2.0D;
            public int feBufferCapacity = 100000;

            // ---- link --------------------------------------------------------------------
            public double linkMaxDistance = 32.0D;

            // ---- weaving -----------------------------------------------------------------
            public int weavingFullProgressCost = 1000;
            public double weavingContactBonus = 0.25D;

            private Mutable() {
            }

            /** 从既有快照复制（{@link Params#derive} 用；不触达配置系统）。 */
            static Mutable from(Params src) {
                Mutable m = new Mutable();
                m.baseAePerTick = src.baseAePerTick;
                m.maxAePerTick = src.maxAePerTick;
                m.contactCurveExp = src.contactCurveExp;
                m.outputBonusPerLevel = src.outputBonusPerLevel;
                m.bandwidthBase = src.bandwidthBase;
                m.bandwidthPerLevel = src.bandwidthPerLevel;
                m.contactGainPerUnit = src.contactGainPerUnit;
                m.contactDecayPerTick = src.contactDecayPerTick;
                m.emaWindowTicks = src.emaWindowTicks;
                m.contactQReference = src.contactQReference;
                m.contactLogBend = src.contactLogBend;
                m.contactMax = src.contactMax;
                m.contactRiseMinPerTick = src.contactRiseMinPerTick;
                m.contactRiseTicksMax = src.contactRiseTicksMax;
                m.contactDecayTicks = src.contactDecayTicks;
                m.fePerAe = src.fePerAe;
                m.feBufferCapacity = src.feBufferCapacity;
                m.linkMaxDistance = src.linkMaxDistance;
                m.weavingFullProgressCost = src.weavingFullProgressCost;
                m.weavingContactBonus = src.weavingContactBonus;
                return m;
            }

            static Mutable fromConfig() {
                Mutable m = new Mutable();
                m.baseAePerTick = BASE_AE_PER_TICK.get();
                m.maxAePerTick = MAX_AE_PER_TICK.get();
                m.contactCurveExp = CONTACT_CURVE_EXP.get();
                m.outputBonusPerLevel = OUTPUT_BONUS_PER_LEVEL.get();
                m.bandwidthBase = BANDWIDTH_BASE.get();
                m.bandwidthPerLevel = BANDWIDTH_PER_LEVEL.get();
                m.contactGainPerUnit = CONTACT_GAIN_PER_UNIT.get();
                m.contactDecayPerTick = CONTACT_DECAY_PER_TICK.get();
                m.emaWindowTicks = EMA_WINDOW_TICKS.get();
                m.contactQReference = CONTACT_Q_REFERENCE.get();
                m.contactLogBend = CONTACT_LOG_BEND.get();
                m.contactMax = CONTACT_MAX.get();
                m.contactRiseMinPerTick = CONTACT_RISE_MIN_PER_TICK.get();
                m.contactRiseTicksMax = CONTACT_RISE_TICKS_MAX.get();
                m.contactDecayTicks = CONTACT_DECAY_TICKS.get();
                m.fePerAe = FE_PER_AE.get();
                m.feBufferCapacity = FE_BUFFER_CAPACITY.get();
                m.linkMaxDistance = LINK_MAX_DISTANCE.get();
                m.weavingFullProgressCost = WEAVING_FULL_PROGRESS_COST.get();
                m.weavingContactBonus = WEAVING_CONTACT_BONUS.get();
                return m;
            }
        }
    }

    /** 便捷：当前配置快照。 */
    public static Params PARAMS() {
        return Params.fromConfig();
    }

    // =====================================================================================
    // 具名 getter —— 保留给不经过 Params 的调用点
    // =====================================================================================

    /** {@code economy.fePerAe}。 */
    public static double fePerAe() {
        return FE_PER_AE.get();
    }

    /** {@code economy.feBufferCapacity}。 */
    public static int feBufferCapacity() {
        return FE_BUFFER_CAPACITY.get();
    }

    /** {@code link.maxDistance}。 */
    public static double linkMaxDistance() {
        return LINK_MAX_DISTANCE.get();
    }

    /** {@code feeding.bandwidthBase}。 */
    public static double bandwidthBase() {
        return BANDWIDTH_BASE.get();
    }

    /** {@code feeding.bandwidthPerLevel}。 */
    public static double bandwidthPerLevel() {
        return BANDWIDTH_PER_LEVEL.get();
    }

    /** {@code weaving.fullProgressCost}。 */
    public static int weavingFullProgressCost() {
        return WEAVING_FULL_PROGRESS_COST.get();
    }

    /** {@code weaving.contactBonus}。 */
    public static double weavingContactBonus() {
        return WEAVING_CONTACT_BONUS.get();
    }
}
