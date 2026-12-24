package dev.voidcore;

import java.util.function.Consumer;

/**
 * 纯值配置快照 {@link Params} 与当前发布快照入口。
 *
 * <h2>职责边界</h2>
 * <ul>
 *   <li>{@link VoidCoreServerConfig} 定义 14 项 {@code ModConfig.Type.SERVER} 规格，并在
 *       Loading/Reloading/Unloading 生命周期中通过 {@link ServerConfigPublication} 发布完整快照；</li>
 *   <li>本类不再持有或读取 {@code ModConfigSpec}。{@link Params} 是不可变纯值对象，
 *       生产读者在服务端计算边界调用 {@link #currentParams()} 取得最新完整快照；</li>
 *   <li>未加载或已卸载时 {@link #currentParams()} 返回 {@link Params#defaults()}，
 *       不会保留上一个世界的值。</li>
 * </ul>
 *
 * <h2>加一个数值参数：改三处，不碰任何调用点</h2>
 * <ol>
 *   <li>在 {@link ServerConfigSchema} 里声明键、默认值与范围，并在
 *       {@link VoidCoreServerConfig} 的 {@code static{}} 里用同一份常量定义 Spec 项；</li>
 *   <li>在 {@link Params} 与 {@link Params.Mutable} 里加同名字段（默认值引用 schema）；</li>
 *   <li>在 {@link ServerConfigValues} 里加同名字段并在 {@code toParams()} 里赋值。</li>
 * </ol>
 *
 * <p><b>不需要</b>改任何构造器或调用点。</p>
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

    private static final ServerConfigPublication PUBLICATION = new ServerConfigPublication();

    /**
     * 当前已发布的 SERVER 配置快照（服务器线程发布后的后续读者使用）。
     *
     * <p>未加载/已卸载时返回默认值快照。每次调用读取当前完整快照引用，不在调用方缓存单个字段。</p>
     */
    public static Params currentParams() {
        return PUBLICATION.current();
    }

    /** 是否有服务器配置快照已发布（未加载或卸载后为 {@code false}）。 */
    public static boolean hasPublishedParams() {
        return PUBLICATION.isPublished();
    }

    /** 供 {@link VoidCoreServerConfig} 与同包测试使用；生产读者只走 {@link #currentParams()}。 */
    static ServerConfigPublication publication() {
        return PUBLICATION;
    }

    // =====================================================================================
    // Params：不可变 + 具名字段 + derive
    // =====================================================================================

    /**
     * {@code CoreMath} 与各生产读者的入参快照。
     *
     * <p><b>纯值</b>：所有字段都是 final 基本类型，不持有 {@code ConfigValue} 或任何 MC 类型。
     * 14 个 SERVER 字段由 {@link ServerConfigValues#toParams()} 从服务器线程发布的配置值构建；
     * 8 个旧字段（{@code generation.*} 与四个旧 {@code feeding.bandwidth/contact} 键）已随旧
     * COMMON 键退役，不再由配置填充，仅保留给 {@code CalculationContext.fromLegacy} 与既有纯
     * JUnit 回归使用，默认值保持不变。</p>
     */
    public static final class Params {

        // ---- legacy (retired COMMON keys; pure-test / fromLegacy only) -------------------
        public final double baseAePerTick;
        public final double maxAePerTick;
        public final double contactCurveExp;
        public final double outputBonusPerLevel;
        public final double bandwidthBase;
        public final double bandwidthPerLevel;
        public final double contactGainPerUnit;
        public final double contactDecayPerTick;

        // ---- feeding ---------------------------------------------------------------------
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

        // ---- portal ----------------------------------------------------------------------
        /** {@code portal.maxDistance}：准星开门请求的射线与距离上限（锚点开门另用 256）。 */
        public final int portalMaxDistance;

        // ---- debug -----------------------------------------------------------------------
        /** {@code debug.logEnergyPerSecond}：每 20 tick 输出核心能源日志的诊断开关。 */
        public final boolean debugLogEnergyPerSecond;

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
            portalMaxDistance = d.portalMaxDistance;
            debugLogEnergyPerSecond = d.debugLogEnergyPerSecond;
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
            portalMaxDistance = m.portalMaxDistance;
            debugLogEnergyPerSecond = m.debugLogEnergyPerSecond;
        }

        private static final Params DEFAULTS = new Params();

        /** 不可变默认快照（未加载/已卸载时的安全回退，也是纯测试的基准）。 */
        public static Params defaults() {
            return DEFAULTS;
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

        @Override
        public String toString() {
            return "Params{bw=" + bandwidthBase + "+" + bandwidthPerLevel + "xlvl"
                    + ", qRef=" + contactQReference + ", logBend=" + contactLogBend
                    + ", riseMin=" + contactRiseMinPerTick + ", riseTicks=" + contactRiseTicksMax
                    + ", decayTicks=" + contactDecayTicks
                    + ", portalMax=" + portalMaxDistance + "}";
        }

        /**
         * 可写副本 —— <b>加新参数时在这里加一个字段</b>，其余什么都不用改。
         *
         * <p>SERVER 字段的初值引用 {@link ServerConfigSchema}，与 Spec 默认值共享同一份
         * 常量；旧遗留字段保留原有纯测试默认值（不再由配置填充）。</p>
         */
        public static final class Mutable {
            // ---- legacy (retired COMMON keys; pure-test / fromLegacy only) ---------------
            public double baseAePerTick = 1.0D;
            public double maxAePerTick = 256.0D;
            public double contactCurveExp = 2.0D;
            public double outputBonusPerLevel = 0.5D;
            public double bandwidthBase = 1.0D;
            public double bandwidthPerLevel = 1.0D;
            public double contactGainPerUnit = 0.0025D;
            public double contactDecayPerTick = 0.0002D;

            // ---- feeding -----------------------------------------------------------------
            public int emaWindowTicks = ServerConfigSchema.EMA_WINDOW_TICKS.defaultValue();

            // ---- contact -----------------------------------------------------------------
            public double contactQReference = ServerConfigSchema.CONTACT_Q_REFERENCE.defaultValue();
            public double contactLogBend = ServerConfigSchema.CONTACT_LOG_BEND.defaultValue();
            public double contactMax = ServerConfigSchema.CONTACT_MAX.defaultValue();
            public double contactRiseMinPerTick = ServerConfigSchema.CONTACT_RISE_MIN_PER_TICK.defaultValue();
            public int contactRiseTicksMax = ServerConfigSchema.CONTACT_RISE_TICKS_MAX.defaultValue();
            public int contactDecayTicks = ServerConfigSchema.CONTACT_DECAY_TICKS.defaultValue();

            // ---- economy -----------------------------------------------------------------
            public double fePerAe = ServerConfigSchema.FE_PER_AE.defaultValue();
            public int feBufferCapacity = ServerConfigSchema.FE_BUFFER_CAPACITY.defaultValue();

            // ---- link --------------------------------------------------------------------
            public double linkMaxDistance = ServerConfigSchema.LINK_MAX_DISTANCE.defaultValue();

            // ---- weaving -----------------------------------------------------------------
            public int weavingFullProgressCost = ServerConfigSchema.WEAVING_FULL_PROGRESS_COST.defaultValue();
            public double weavingContactBonus = ServerConfigSchema.WEAVING_CONTACT_BONUS.defaultValue();

            // ---- portal ------------------------------------------------------------------
            public int portalMaxDistance = ServerConfigSchema.PORTAL_MAX_DISTANCE.defaultValue();

            // ---- debug -------------------------------------------------------------------
            public boolean debugLogEnergyPerSecond = ServerConfigSchema.DEBUG_LOG_ENERGY_PER_SECOND.defaultValue();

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
                m.portalMaxDistance = src.portalMaxDistance;
                m.debugLogEnergyPerSecond = src.debugLogEnergyPerSecond;
                return m;
            }
        }
    }
}
