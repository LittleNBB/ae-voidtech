package dev.voidcore;

import java.util.Objects;

/**
 * 一次从 SERVER Spec 读取出的 14 项纯值。
 *
 * <p>{@link VoidCoreServerConfig} 在配置 Loading/Reloading 事件中把 14 个值先全部读进本记录，
 * 再一次性转成不可变 {@link VoidCoreConfig.Params}。这样「多个字段」永远作为一次完整快照
 * 发布，不会出现读到一半新值、一半旧值的混合态。</p>
 *
 * <p>本记录是纯 JDK 类型，测试源集可直接构造它并核对每个字段的映射。</p>
 */
public record ServerConfigValues(
        int portalMaxDistance,
        int emaWindowTicks,
        double contactQReference,
        double contactLogBend,
        double contactMax,
        double contactRiseMinPerTick,
        int contactRiseTicksMax,
        int contactDecayTicks,
        int weavingFullProgressCost,
        double weavingContactBonus,
        double fePerAe,
        int feBufferCapacity,
        double linkMaxDistance,
        boolean debugLogEnergyPerSecond) {

    /** 与 SERVER Spec 默认值一致的一组值（默认值来自 {@link ServerConfigSchema}）。 */
    public static ServerConfigValues defaults() {
        return new ServerConfigValues(
                ServerConfigSchema.PORTAL_MAX_DISTANCE.defaultValue(),
                ServerConfigSchema.EMA_WINDOW_TICKS.defaultValue(),
                ServerConfigSchema.CONTACT_Q_REFERENCE.defaultValue(),
                ServerConfigSchema.CONTACT_LOG_BEND.defaultValue(),
                ServerConfigSchema.CONTACT_MAX.defaultValue(),
                ServerConfigSchema.CONTACT_RISE_MIN_PER_TICK.defaultValue(),
                ServerConfigSchema.CONTACT_RISE_TICKS_MAX.defaultValue(),
                ServerConfigSchema.CONTACT_DECAY_TICKS.defaultValue(),
                ServerConfigSchema.WEAVING_FULL_PROGRESS_COST.defaultValue(),
                ServerConfigSchema.WEAVING_CONTACT_BONUS.defaultValue(),
                ServerConfigSchema.FE_PER_AE.defaultValue(),
                ServerConfigSchema.FE_BUFFER_CAPACITY.defaultValue(),
                ServerConfigSchema.LINK_MAX_DISTANCE.defaultValue(),
                ServerConfigSchema.DEBUG_LOG_ENERGY_PER_SECOND.defaultValue());
    }

    /**
     * 把 14 项纯值一次性写进新的 {@link VoidCoreConfig.Params} 快照。
     *
     * <p>从 {@link VoidCoreConfig.Params#defaults()} 起步（旧遗留字段保持其纯测试默认值），
     * 这里覆盖全部 14 个 SERVER 字段 —— 不漏字段由 {@code ServerConfigSchemaTest} 守护。</p>
     */
    public VoidCoreConfig.Params toParams() {
        Objects.requireNonNull(this);
        return VoidCoreConfig.Params.derive(VoidCoreConfig.Params.defaults(), m -> {
            m.portalMaxDistance = this.portalMaxDistance;
            m.emaWindowTicks = this.emaWindowTicks;
            m.contactQReference = this.contactQReference;
            m.contactLogBend = this.contactLogBend;
            m.contactMax = this.contactMax;
            m.contactRiseMinPerTick = this.contactRiseMinPerTick;
            m.contactRiseTicksMax = this.contactRiseTicksMax;
            m.contactDecayTicks = this.contactDecayTicks;
            m.weavingFullProgressCost = this.weavingFullProgressCost;
            m.weavingContactBonus = this.weavingContactBonus;
            m.fePerAe = this.fePerAe;
            m.feBufferCapacity = this.feBufferCapacity;
            m.linkMaxDistance = this.linkMaxDistance;
            m.debugLogEnergyPerSecond = this.debugLogEnergyPerSecond;
        });
    }
}
