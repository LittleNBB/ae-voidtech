package dev.voidcore.armor;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.phase.VoidPhaseService;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 虚空装甲套装的全部玩法判定（<b>游戏总线</b>，全部服务端）。
 *
 * <p>分工沿用 AE2 闪电科技 Celestweave 的两层结构：<b>伤害侧</b>在事件里拦截，
 * <b>状态侧</b>在玩家 tick 里清理。区别是那里把两件事放在
 * {@code CelestweaveArmorDamageHandler} 与 {@code CelestweaveArmorUtilityHandler}
 * 两个类里，这里按本轮规格合并进一个 {@link VoidArmorEvents} —— 四位一体，
 * 判定入口只有 {@link VoidArmorItem#isFullSet} 一个。</p>
 *
 * <h2>为什么全部判定必须服务端</h2>
 *
 * <p>套装的「齐穿」是服务端权威事实（客户端物品栏只是同步副本）。更要紧的是：
 * {@code MobEffectEvent.Applicable} 在客户端 {@code forceAddEffect} 路径上
 * <b>也会</b>被触发，如果两端各判一次而不一致，就会造成「服务端认为有效果、客户端没有」
 * 的幽灵状态。所以每个处理器第一行都是 {@code isClientSide()} 守卫。</p>
 *
 * <h2>四件事</h2>
 * <ol>
 *   <li><b>免伤</b> —— {@link LivingIncomingDamageEvent} 取消一切伤害（含
 *       {@code OUT_OF_WORLD}），<b>只显式放行 {@code GENERIC_KILL}</b>，保留 {@code /kill}。</li>
 *   <li><b>免击退</b> —— {@link LivingKnockBackEvent} 取消。</li>
 *   <li><b>净化</b> —— {@link MobEffectEvent.Applicable} 拦截 {@link MobEffectCategory#HARMFUL}，
 *       并对<b>已存在</b>的有害效果在玩家 tick 里、早于原版 {@code tickEffects} 清除。</li>
 *   <li><b>着火 / 冻伤 / 虚空跌落</b> —— 玩家 tick 里清火、清冻结进度，
 *       跌到 {@code minBuildHeight - 64} 以下用原版安全出生点机制拉回。</li>
 * </ol>
 */
@EventBusSubscriber(modid = VoidCore.MODID)
public final class VoidArmorEvents {

    private VoidArmorEvents() {
    }

    // =========================================================================
    // 1. 免伤
    // =========================================================================

    /**
     * 取消一切伤害，<b>但放行 {@link DamageTypes#GENERIC_KILL}</b>。
     *
     * <p>优先级 {@link EventPriority#HIGHEST}：要在任何「把伤害改小 / 转成吸收 /
     * 触发护盾支付」的处理器之前直接终结这条伤害序列，否则别的模组可能已经把
     * 部分伤害扣成了别的形态（例如转成能量消耗），取消就晚了。</p>
     *
     * <p>为什么 {@code GENERIC_KILL} 必须放行：它来自 {@code /kill} 与
     * {@code MinecraftServer} 的强制清理。若一并取消，服主将<b>无法</b>用
     * {@code /kill} 处理卡住的玩家，也会让部分管理命令静默失效 —— 这是比
     * 「多一条免伤路径」严重得多的运维事故。同理，这里<b>不</b>放行
     * {@code FELL_OUT_OF_WORLD}：跌出世界由下面的安全出生点逻辑负责救回，
     * 伤害本身应当被吞掉（否则每 tick 4 点会持续掉血）。</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        if (!VoidArmorItem.isFullSet(player)) {
            return;
        }
        if (event.getSource().is(DamageTypes.GENERIC_KILL)) {
            return;
        }
        // 先归零再取消：某些下游代码会读 container 的当前伤害值做反馈（音效/粒子），
        // 只 cancel 不归零会让它们仍按原伤害播报。
        event.setAmount(0.0F);
        event.setCanceled(true);
    }

    // =========================================================================
    // 2. 免击退
    // =========================================================================

    /**
     * 取消击退。
     *
     * <p>单独处理而不是靠「伤害被取消」顺带：{@link LivingKnockBackEvent} 也会在
     * {@code blockUsingShield} / {@code Mob#doHurtTarget} / {@code Player#attack}
     * 这几条<b>不经过伤害事件</b>的路径上触发（例如纯击退的爆炸波、盾反）。
     * 只依赖伤害取消会留一个「不疼但会被弹飞」的缺口。</p>
     */
    @SubscribeEvent
    public static void onKnockBack(LivingKnockBackEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        if (!VoidArmorItem.isFullSet(player)) {
            return;
        }
        event.setCanceled(true);
    }

    // =========================================================================
    // 3. 净化有害效果（新效果拦截）
    // =========================================================================

    /**
     * 拦截新获得的有害效果。
     *
     * <p>{@link MobEffectCategory#HARMFUL} 覆盖中毒、凋零、缓慢、虚弱、失明、饥饿、
     * 反胃、飘浮、黑暗等；<b>它也覆盖瞬发伤害/治疗的对立项</b>，所以这里对
     * {@code instant_damage} 同样生效 —— 但必须清楚它<b>不是</b>唯一的入口：</p>
     *
     * <ul>
     *   <li><b>瞬发效果不走这里。</b>{@code PotionItem#finishUsingItem} 与
     *       {@code AreaEffectCloud} 对 {@code isInstantenous()} 的效果直接调
     *       {@code applyInstantenousEffect}，完全不创建 {@code MobEffectInstance}，
     *       因此 {@code MobEffectEvent.Applicable} 根本不会触发。</li>
     *   <li><b>兜底在伤害侧。</b>瞬发伤害的最终形态仍是 {@code DamageTypes.MAGIC}
     *       伤害，会经过 {@link #onIncomingDamage} 被取消 —— 这就是「伤害机制兜底」。</li>
     *   <li><b>指令与药水是同一个入口。</b>{@code /effect give} 走
     *       {@code LivingEntity#addEffect} → {@code CommonHooks#canMobEffectBeApplied}
     *       → 本事件，所以 {@code /effect give @s minecraft:poison} 会被挡下。</li>
     * </ul>
     *
     * <p>正面与中性效果<b>不碰</b>：只判 {@code HARMFUL}，不要写成「不是 BENEFICIAL 就拦」，
     * 否则会顺手把 {@code NEUTRAL} 的幸运/霉运之类也拦掉。</p>
     */
    @SubscribeEvent
    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        MobEffectInstance instance = event.getEffectInstance();
        if (instance == null || instance.getEffect().value().getCategory() != MobEffectCategory.HARMFUL) {
            return;
        }
        if (!VoidArmorItem.isFullSet(player)) {
            return;
        }
        event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
    }

    // =========================================================================
    // 4. 持续状态：清效果 / 清火 / 清冻结 / 虚空跌落救援
    // =========================================================================

    /**
     * 玩家 tick 前处理。
     *
     * <p>用 {@link PlayerTickEvent.Pre} 而不是 {@code Post}，是<b>有意的时序选择</b>：
     * 服务端玩家的 tick 链路是 {@code ServerPlayer#doTick} → {@code Player#tick}
     * → {@code EventHooks.firePlayerTickPre} → {@code super.tick()}
     * → {@code LivingEntity#tickEffects}。也就是说 Pre 发生在原版效果 tick
     * <b>之前</b>，在这里移除有害效果，它们当 tick 就不会再执行
     * {@code applyEffectTick}（中毒/凋零掉血、飘浮推飞）。放到 Post 就晚了一帧，
     * 毒性伤害已经结算。</p>
     */
    @SubscribeEvent
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Player player) || player.level().isClientSide()) {
            return;
        }
        if (!VoidArmorItem.isFullSet(player)) {
            return;
        }

        purgeHarmfulEffects(player);
        extinguish(player);
        unfreeze(player);
        rescueFromVoid(player);
    }

    /**
     * 玩家 tick 前：<b>虚空装甲的模块状态机与相位维护</b>（服务端）。
     *
     * <h2>为什么不挂在 {@link #onPlayerTickPre} 末尾</h2>
     *
     * <p>那个方法第一行就 {@code return} 掉了「没齐套」的玩家 —— 对净化/灭火是对的，
     * 但相位与传送的清理<b>恰恰最需要</b>在这种时刻运行：玩家在相位状态下摘掉头盔，
     * 齐套判定立刻变 false，若维护也被一起跳过，{@code noPhysics} 就永远停在 true，
     * 玩家会一路穿方块掉进虚空。所以这里单独一个处理器，<b>只有服务端守卫，没有齐套前置</b>，
     * 「该不该生效」全部交给两个服务按装备事实自己算。</p>
     *
     * <h2>为什么优先级是 {@link EventPriority#HIGHEST}</h2>
     *
     * <p>同一个 {@link PlayerTickEvent.Pre} 上有两个监听器，必须保证顺序：<b>模块状态机先跑、
     * 相位后跑</b>（相位读的是本 tick 由状态机刷新后的生效集）。HIGHEST 的监听器先被调用，
     * 所以这一整段一定早于下面的 {@link #onPlayerTickPre}。</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onPlayerTickPreArmorState(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer serverPlayer)
                || serverPlayer.level().isClientSide()) {
            return;
        }
        // ① 模块生效集状态机（只在变化时清门对）+ ② 门对到期/穿门。
        VoidArmorService.tickServer(serverPlayer);
        // ③ 相位：每 tick 重新施加 noPhysics，退出时先脱困再关状态。
        VoidPhaseService.tickServer(serverPlayer);
    }

    /**
     * 清除<b>已存在</b>的有害效果。
     *
     * <p>为什么要单独清一遍：{@link #onEffectApplicable} 只能拦「新获得」的效果，
     * 而玩家是<b>先中了毒、后穿上装甲</b>的 —— 那些效果还在 tick。
     * 遍历用 {@code List.copyOf} 快照，因为 {@code removeEffect} 会改内部 map
     * （直接在 {@code getActiveEffects()} 上迭代会 CME）。</p>
     */
    private static void purgeHarmfulEffects(Player player) {
        for (MobEffectInstance instance : List.copyOf(player.getActiveEffects())) {
            if (instance.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) {
                player.removeEffect(instance.getEffect());
            }
        }
    }

    /** 灭火：着火状态直接清零。{@code clearFire()} 同时把 {@code remainingFireTicks} 置 0。 */
    private static void extinguish(Player player) {
        if (!player.isOnFire()) {
            return;
        }
        player.clearFire();
        player.setRemainingFireTicks(0);
        // 只在真的灭了一次才播音效，否则站在火里会每 tick 响一次。
        player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                SoundEvents.FIRE_EXTINGUISH, SoundSource.PLAYERS, 0.4F, 1.6F);
    }

    /**
     * 清冻结进度（细雪）。
     *
     * <p>{@code getTicksFrozen} 是同步的 entityData，所以在服务端清零会立刻反映到
     * 客户端（屏幕结霜/减速随之消失）。不覆写 {@code canFreeze()} 的原因：那是
     * NeoForge 的 Override-Only 方法，改它会连带影响「细雪里走路会不会下沉」等
     * 一堆判定；清零进度只影响伤害与视觉，边界清楚得多。</p>
     */
    private static void unfreeze(Player player) {
        if (player.getTicksFrozen() <= 0) {
            return;
        }
        player.setTicksFrozen(0);
    }

    /**
     * 跌到 {@code minBuildHeight - 64} 以下时，用<b>原版安全出生点机制</b>拉回。
     *
     * <p>为什么不覆写 {@code Entity#checkBelowWorld}：它是 {@code protected}，
     * 没有 NeoForge 事件可挂；{@code LivingEntity} 里的实现是
     * {@code hurt(fellOutOfWorld, 4)}，而我们的免伤会把这 4 点吞掉 ——
     * 于是玩家会<b>永远留在虚空里往下坠</b>又死不掉，比直接摔死更糟。
     * 这个救援就是补上那个缺口。</p>
     *
     * <p>用 {@code findRespawnPositionAndUseSpawnBlock(true, DO_NOTHING)} 而不是自己算坐标：</p>
     * <ul>
     *   <li>它返回 {@link DimensionTransition}，自带 {@code newLevel} —— 玩家重生点可能在
     *       别的维度，直接交给 {@code teleportTo(ServerLevel, ...)} 就会走
     *       {@code changeDimension} 的完整跨维度流程（重建实体、同步客户端），
     *       不需要我们自己写换维度。</li>
     *   <li>第一个参数传 {@code true}，语义是「别消耗重生方块」：重生锚不会因为
     *       你掉进虚空就被扣一格充能（原版在死亡重生时也是这么传的）。</li>
     *   <li>没设重生点 / 重生方块被拆时，它自己回落世界共享出生点，
     *       落点由 {@code adjustSpawnLocation} 修正到安全高度。</li>
     * </ul>
     *
     * <p>旁观者直接跳过：创造旁观本来就不会受虚空伤害，也不需要被「救」，
     * 更不该把旁观状态当成一种装甲能力。</p>
     */
    private static void rescueFromVoid(Player player) {
        Level level = player.level();
        double floor = (double) (level.getMinBuildHeight() - 64);
        if (player.getY() >= floor) {
            return;
        }
        if (player.isSpectator()) {
            return;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }

        // 先记下落难坐标：teleportTo 之后 getY() 已经是安全点，日志会失去意义。
        double strandedY = player.getY();

        DimensionTransition transition =
                serverPlayer.findRespawnPositionAndUseSpawnBlock(true, DimensionTransition.DO_NOTHING);
        Vec3 target = transition.pos();
        serverPlayer.teleportTo(transition.newLevel(), target.x, target.y, target.z,
                transition.yRot(), transition.xRot());

        if (VoidCore.LOGGER.isDebugEnabled()) {
            VoidCore.LOGGER.debug("[voidcore] void armor rescued {} from y={} in {} to {} at {}",
                    serverPlayer.getGameProfile().getName(), strandedY,
                    level.dimension().location(),
                    transition.newLevel().dimension().location(), BlockPos.containing(target));
        }
    }
}
