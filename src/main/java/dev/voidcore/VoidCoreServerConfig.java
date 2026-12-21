package dev.voidcore;

import java.util.concurrent.atomic.AtomicLong;

import dev.voidcore.ServerConfigSchema.BoolSetting;
import dev.voidcore.ServerConfigSchema.DoubleSetting;
import dev.voidcore.ServerConfigSchema.IntSetting;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * 服务端权威配置（{@link ModConfig.Type#SERVER}）。
 *
 * <p>14 项有效规则或诊断设置从旧 COMMON 规格迁入本类；键路径、默认值、闭区间范围、
 * TOML 注释与计算公式保持原样。9 个无生产用途的旧 COMMON 键已退出规格，去向见
 * {@code docs/design/SERVER_CONFIG_MIGRATION_2026-12-19.md}。</p>
 *
 * <h2>快照发布生命周期</h2>
 * <ul>
 *   <li>{@link ModConfigEvent.Loading} / {@link ModConfigEvent.Reloading}：在事件线程一次读取
 *       全部 14 个值，构建完整 {@link VoidCoreConfig.Params} 快照；若当前就在服务器线程则立即发布，
 *       否则交给 {@code MinecraftServer.execute} 在服务器线程发布。</li>
 *   <li>{@link ModConfigEvent.Unloading}：清除已发布快照，后续读者回退默认值，不保留上一世界的值。</li>
 *   <li>远程客户端因 {@code ConfigSync} 收到同步配置时也会触发 Reloading，但此时
 *       {@link ServerLifecycleHooks#getCurrentServer()} 为 {@code null}：不发布服务端快照，
 *       客户端预览走 {@code CoreStatus} 的服务器同步值。</li>
 * </ul>
 *
 * <p>生产读者只调用 {@link VoidCoreConfig#currentParams()}，不再逐个直接读取
 * {@code ModConfigSpec} 值。</p>
 */
public final class VoidCoreServerConfig {

    private VoidCoreServerConfig() {
    }

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    // ---- portal --------------------------------------------------------------------------
    private static final ModConfigSpec.IntValue PORTAL_MAX_DISTANCE;

    // ---- feeding -------------------------------------------------------------------------
    private static final ModConfigSpec.IntValue EMA_WINDOW_TICKS;

    // ---- contact -------------------------------------------------------------------------
    private static final ModConfigSpec.DoubleValue CONTACT_Q_REFERENCE;
    private static final ModConfigSpec.DoubleValue CONTACT_LOG_BEND;
    private static final ModConfigSpec.DoubleValue CONTACT_MAX;
    private static final ModConfigSpec.DoubleValue CONTACT_RISE_MIN_PER_TICK;
    private static final ModConfigSpec.IntValue CONTACT_RISE_TICKS_MAX;
    private static final ModConfigSpec.IntValue CONTACT_DECAY_TICKS;

    // ---- weaving -------------------------------------------------------------------------
    private static final ModConfigSpec.IntValue WEAVING_FULL_PROGRESS_COST;
    private static final ModConfigSpec.DoubleValue WEAVING_CONTACT_BONUS;

    // ---- economy -------------------------------------------------------------------------
    private static final ModConfigSpec.DoubleValue FE_PER_AE;
    private static final ModConfigSpec.IntValue FE_BUFFER_CAPACITY;

    // ---- link ----------------------------------------------------------------------------
    private static final ModConfigSpec.DoubleValue LINK_MAX_DISTANCE;

    // ---- debug ---------------------------------------------------------------------------
    private static final ModConfigSpec.BooleanValue DEBUG_LOG_ENERGY_PER_SECOND;

    public static final ModConfigSpec SPEC;

    static {
        IntSetting portal = ServerConfigSchema.PORTAL_MAX_DISTANCE;
        BUILDER.comment("Void portals.").push(portal.section());
        PORTAL_MAX_DISTANCE = BUILDER.comment("Maximum distance in blocks between the two ends of a portal opened with the crosshair.")
                .translation("voidcore.configuration.portal.maxDistance")
                .defineInRange(portal.key(), portal.defaultValue(), portal.min(), portal.max());
        BUILDER.pop();

        IntSetting ema = ServerConfigSchema.EMA_WINDOW_TICKS;
        BUILDER.comment("Feeding speed model.").push(ema.section());
        BUILDER.comment("Window of the feeding-speed moving average, in ticks (100 = 5 seconds).",
                "Default: 100");
        EMA_WINDOW_TICKS = BUILDER.defineInRange(ema.key(), ema.defaultValue(), ema.min(), ema.max());
        BUILDER.pop();

        DoubleSetting qRef = ServerConfigSchema.CONTACT_Q_REFERENCE;
        DoubleSetting logBend = ServerConfigSchema.CONTACT_LOG_BEND;
        DoubleSetting contactMax = ServerConfigSchema.CONTACT_MAX;
        DoubleSetting riseMin = ServerConfigSchema.CONTACT_RISE_MIN_PER_TICK;
        IntSetting riseTicksMax = ServerConfigSchema.CONTACT_RISE_TICKS_MAX;
        IntSetting decayTicks = ServerConfigSchema.CONTACT_DECAY_TICKS;
        BUILDER.comment("Contact target curve (logarithmic input mapping).").push(qRef.section());
        BUILDER.comment("Reference throughput, in items per tick. At 64/t the target contact is 25%.",
                "The target follows ln(1 + kQ) / (4 ln(1 + kQ_reference)).");
        CONTACT_Q_REFERENCE = BUILDER.defineInRange(qRef.key(), qRef.defaultValue(), qRef.min(), qRef.max());
        BUILDER.comment("Logarithmic curve scale. The default 1.0 gives 4.15% target contact at 1/t.");
        CONTACT_LOG_BEND = BUILDER.defineInRange(logBend.key(), logBend.defaultValue(), logBend.min(), logBend.max());
        BUILDER.comment("Upper bound of contact from the input mapping alone.",
                "The era cap (C_cap) is applied on top of this elsewhere.");
        CONTACT_MAX = BUILDER.defineInRange(contactMax.key(), contactMax.defaultValue(), contactMax.min(), contactMax.max());
        BUILDER.comment("MINIMUM contact rise per tick. NOT a constant rate: the actual step is",
                "max(this, gap / riseTicksMax) -- it accelerates for large gaps and is never",
                "slower than this floor.");
        CONTACT_RISE_MIN_PER_TICK = BUILDER.defineInRange(riseMin.key(), riseMin.defaultValue(), riseMin.min(), riseMin.max());
        BUILDER.comment("Upper bound on how long any rise may take, in ticks (200 = 10s at 20 TPS).",
                "Any gap is closed within this many ticks, no matter how large.");
        CONTACT_RISE_TICKS_MAX = BUILDER.defineInRange(riseTicksMax.key(), riseTicksMax.defaultValue(), riseTicksMax.min(), riseTicksMax.max());
        BUILDER.comment("How long a full-range contact DROP takes, in ticks (20000 = 1000s).",
                "Deliberately 100x slower than the rise: brief supply gaps must not crash it.");
        CONTACT_DECAY_TICKS = BUILDER.defineInRange(decayTicks.key(), decayTicks.defaultValue(), decayTicks.min(), decayTicks.max());
        BUILDER.pop();

        IntSetting weavingCost = ServerConfigSchema.WEAVING_FULL_PROGRESS_COST;
        DoubleSetting weavingBonus = ServerConfigSchema.WEAVING_CONTACT_BONUS;
        BUILDER.comment("Void weaving ring (second ring).").push(weavingCost.section());
        BUILDER.comment("Void crystals that must be invested to complete the weaving ring's progress.",
                "Default: 1000");
        WEAVING_FULL_PROGRESS_COST = BUILDER.defineInRange(weavingCost.key(), weavingCost.defaultValue(), weavingCost.min(), weavingCost.max());
        BUILDER.comment("output.contact_bonus granted at full progress (+25% by default).",
                "Default: 0.25");
        WEAVING_CONTACT_BONUS = BUILDER.defineInRange(weavingBonus.key(), weavingBonus.defaultValue(), weavingBonus.min(), weavingBonus.max());
        BUILDER.pop();

        DoubleSetting fePerAe = ServerConfigSchema.FE_PER_AE;
        IntSetting feCapacity = ServerConfigSchema.FE_BUFFER_CAPACITY;
        BUILDER.comment("Energy economy.").push(fePerAe.section());
        BUILDER.comment("FE produced per AE when the compatibility card is installed.",
                "Default: 2.0");
        FE_PER_AE = BUILDER.defineInRange(fePerAe.key(), fePerAe.defaultValue(), fePerAe.min(), fePerAe.max());
        BUILDER.comment("Internal FE buffer capacity in compatibility-card mode.",
                "Default: 100000");
        FE_BUFFER_CAPACITY = BUILDER.defineInRange(feCapacity.key(), feCapacity.defaultValue(), feCapacity.min(), feCapacity.max());
        BUILDER.pop();

        DoubleSetting linkDistance = ServerConfigSchema.LINK_MAX_DISTANCE;
        BUILDER.comment("Panel <-> core binding.").push(linkDistance.section());
        BUILDER.comment("Max distance between panel and core; 0 disables the check.",
                "Default: 32.0");
        LINK_MAX_DISTANCE = BUILDER.defineInRange(linkDistance.key(), linkDistance.defaultValue(), linkDistance.min(), linkDistance.max());
        BUILDER.pop();

        BoolSetting debug = ServerConfigSchema.DEBUG_LOG_ENERGY_PER_SECOND;
        BUILDER.comment("Diagnostics only; leave disabled in normal play.").push(debug.section());
        BUILDER.comment("Log the produced AE per second of every core (spammy).");
        DEBUG_LOG_ENERGY_PER_SECOND = BUILDER.define(debug.key(), debug.defaultValue());
        BUILDER.pop();

        SPEC = BUILDER.build();
    }

    private static final AtomicLong SEQUENCE = new AtomicLong();

    // -------------------------------------------------------------------------------------
    // FML 配置事件适配
    // -------------------------------------------------------------------------------------

    public static void onLoading(ModConfigEvent.Loading event) {
        handleLoaded(event.getConfig());
    }

    public static void onReloading(ModConfigEvent.Reloading event) {
        handleLoaded(event.getConfig());
    }

    public static void onUnloading(ModConfigEvent.Unloading event) {
        handleUnloaded(event.getConfig());
    }

    private static boolean isOurServerSpec(ModConfig config) {
        return config != null
                && config.getType() == ModConfig.Type.SERVER
                && VoidCore.MODID.equals(config.getModId())
                && config.getSpec() == SPEC;
    }

    private static void handleLoaded(ModConfig config) {
        if (!isOurServerSpec(config)) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            // 远程客户端收到 ConfigSync 的 SERVER 配置也会触发 Reloading；客户端没有
            // 服务器权威，不发布服务端快照（预览走 CoreStatus 的同步值）。
            return;
        }
        long sequence = SEQUENCE.incrementAndGet();
        VoidCoreConfig.Params snapshot;
        try {
            snapshot = captureSnapshot();
        } catch (RuntimeException e) {
            // 读取失败时保留上一份已发布快照（重载拒发语义与升级树一致）。
            VoidCore.LOGGER.error("[voidcore] 读取 SERVER 配置快照失败，保留上一份快照", e);
            return;
        }
        if (server.isSameThread()) {
            publish(sequence, snapshot);
        } else {
            // 后台 watcher / 客户端设置页线程：排队到服务器线程再发布。
            server.execute(() -> publish(sequence, snapshot));
        }
    }

    private static void handleUnloaded(ModConfig config) {
        if (!isOurServerSpec(config)) {
            return;
        }
        long sequence = SEQUENCE.incrementAndGet();
        VoidCoreConfig.publication().clear(sequence);
        VoidCore.LOGGER.debug("[voidcore] SERVER 配置已卸载，配置快照已清除");
    }

    private static void publish(long sequence, VoidCoreConfig.Params snapshot) {
        VoidCoreConfig.publication().publish(sequence, snapshot);
        VoidCore.LOGGER.debug("[voidcore] SERVER 配置快照已发布（sequence {}）", sequence);
    }

    /** 一次读取全部 14 项 SERVER 值；必须在配置事件锁内/配置加载后调用。 */
    private static VoidCoreConfig.Params captureSnapshot() {
        return new ServerConfigValues(
                PORTAL_MAX_DISTANCE.get(),
                EMA_WINDOW_TICKS.get(),
                CONTACT_Q_REFERENCE.get(),
                CONTACT_LOG_BEND.get(),
                CONTACT_MAX.get(),
                CONTACT_RISE_MIN_PER_TICK.get(),
                CONTACT_RISE_TICKS_MAX.get(),
                CONTACT_DECAY_TICKS.get(),
                WEAVING_FULL_PROGRESS_COST.get(),
                WEAVING_CONTACT_BONUS.get(),
                FE_PER_AE.get(),
                FE_BUFFER_CAPACITY.get(),
                LINK_MAX_DISTANCE.get(),
                DEBUG_LOG_ENERGY_PER_SECOND.get()).toParams();
    }
}
