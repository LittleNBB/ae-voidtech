package dev.voidcore;

import java.util.List;

import dev.voidcore.logic.VoidPortalRules;

/**
 * SERVER 配置的纯 JDK 元数据。
 *
 * <p>这里只放键路径、默认值与闭区间范围 —— 不触碰 {@code ModConfigSpec}，所以
 * {@code src/test}（零 Minecraft classpath）可以直接核对 14 项有效规则/诊断设置的
 * 数值与旧配置逐项一致。{@link VoidCoreServerConfig} 用同一份常量构建 Spec，
 * {@link VoidCoreConfig.Params.Mutable} 用同一份默认值初始化纯值快照，避免出现
 * 「Spec 默认值」与「Params 默认值」两套真相。</p>
 *
 * <p>9 个无生产用途的旧 COMMON 键已退出规格；它们仍列在
 * {@link #RETIRED_COMMON_KEYS} 里，供迁移文档与回归测试确认「不再进入 SERVER 规格」。
 * 去向说明见 {@code docs/design/SERVER_CONFIG_MIGRATION_2026-12-19.md}。</p>
 */
public final class ServerConfigSchema {

    private ServerConfigSchema() {
    }

    /** 一项 SERVER 配置的公共身份。 */
    public sealed interface Setting permits IntSetting, DoubleSetting, BoolSetting {
        String section();

        String key();

        /** 对应的 {@link VoidCoreConfig.Params} 字段名。 */
        String paramField();

        /** TOML 路径（{@code section.key}）。 */
        default String path() {
            return section() + "." + key();
        }
    }

    public record IntSetting(String section, String key, String paramField,
                             int defaultValue, int min, int max) implements Setting {
    }

    public record DoubleSetting(String section, String key, String paramField,
                                double defaultValue, double min, double max) implements Setting {
    }

    public record BoolSetting(String section, String key, String paramField,
                              boolean defaultValue) implements Setting {
    }

    // ---- 14 项有效 SERVER 规则或诊断设置（默认值/范围沿用旧 COMMON 规格）----------------

    public static final IntSetting PORTAL_MAX_DISTANCE = new IntSetting(
            "portal", "maxDistance", "portalMaxDistance",
            VoidPortalRules.DEFAULT_MAX_PAIR_DISTANCE, 2, 512);

    public static final IntSetting EMA_WINDOW_TICKS = new IntSetting(
            "feeding", "emaWindowTicks", "emaWindowTicks", 100, 5, 1200);

    public static final DoubleSetting CONTACT_Q_REFERENCE = new DoubleSetting(
            "contact", "qReference", "contactQReference", 64.0D, 1.0E-6D, 1.0E9D);

    public static final DoubleSetting CONTACT_LOG_BEND = new DoubleSetting(
            "contact", "logBend", "contactLogBend", 1.0D, 1.0E-6D, 1.0E6D);

    public static final DoubleSetting CONTACT_MAX = new DoubleSetting(
            "contact", "contactMax", "contactMax", 1.0D, 0.0D, 1.0D);

    public static final DoubleSetting CONTACT_RISE_MIN_PER_TICK = new DoubleSetting(
            "contact", "riseMinPerTick", "contactRiseMinPerTick", 0.005D, 1.0E-6D, 1.0D);

    public static final IntSetting CONTACT_RISE_TICKS_MAX = new IntSetting(
            "contact", "riseTicksMax", "contactRiseTicksMax", 200, 1, 20000);

    public static final IntSetting CONTACT_DECAY_TICKS = new IntSetting(
            "contact", "decayTicks", "contactDecayTicks", 20000, 200, 200000);

    public static final IntSetting WEAVING_FULL_PROGRESS_COST = new IntSetting(
            "weaving", "fullProgressCost", "weavingFullProgressCost", 1000, 1, 1000000);

    public static final DoubleSetting WEAVING_CONTACT_BONUS = new DoubleSetting(
            "weaving", "contactBonus", "weavingContactBonus", 0.25D, 0.0D, 10.0D);

    public static final DoubleSetting FE_PER_AE = new DoubleSetting(
            "economy", "fePerAe", "fePerAe", 2.0D, 0.01D, 100.0D);

    public static final IntSetting FE_BUFFER_CAPACITY = new IntSetting(
            "economy", "feBufferCapacity", "feBufferCapacity", 100000, 0, Integer.MAX_VALUE);

    public static final DoubleSetting LINK_MAX_DISTANCE = new DoubleSetting(
            "link", "maxDistance", "linkMaxDistance", 32.0D, 0.0D, 512.0D);

    public static final BoolSetting DEBUG_LOG_ENERGY_PER_SECOND = new BoolSetting(
            "debug", "logEnergyPerSecond", "debugLogEnergyPerSecond", false);

    /** 全部 14 项有效设置，顺序与规格声明顺序一致。 */
    public static final List<Setting> ALL = List.of(
            PORTAL_MAX_DISTANCE,
            EMA_WINDOW_TICKS,
            CONTACT_Q_REFERENCE,
            CONTACT_LOG_BEND,
            CONTACT_MAX,
            CONTACT_RISE_MIN_PER_TICK,
            CONTACT_RISE_TICKS_MAX,
            CONTACT_DECAY_TICKS,
            WEAVING_FULL_PROGRESS_COST,
            WEAVING_CONTACT_BONUS,
            FE_PER_AE,
            FE_BUFFER_CAPACITY,
            LINK_MAX_DISTANCE,
            DEBUG_LOG_ENERGY_PER_SECOND);

    /**
     * 9 个已退出配置规格的旧 COMMON 键（无生产玩法读者）。
     *
     * <p>它们不再进入 SERVER Spec，也不在 {@link VoidCoreConfig.Params} 中由配置填充；
     * 旧 {@code voidcore-common.toml} 原样保留供作者核对，逐项去向见迁移文档。</p>
     */
    public static final List<String> RETIRED_COMMON_KEYS = List.of(
            "generation.baseAePerTick",
            "generation.maxAePerTick",
            "generation.contactCurveExp",
            "generation.outputBonusPerLevel",
            "feeding.bandwidthBase",
            "feeding.bandwidthPerLevel",
            "feeding.contactGainPerUnit",
            "feeding.contactDecayPerTick",
            "link.crossDimension");
}
