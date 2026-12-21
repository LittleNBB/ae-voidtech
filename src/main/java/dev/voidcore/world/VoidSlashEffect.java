package dev.voidcore.world;

import dev.voidcore.armor.VoidArmorItem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * 斩击波与 {@link dev.voidcore.block.VoidSlashBlock} 碰撞共用的伤害/冻结副作用。
 *
 * <p>两条真实生产路径都调用 {@link #affect(ServerLevel, Entity, int, boolean)}：
 * 斩击波每 tick 扫过的实体，以及站在斩击方块里的实体。这样冻结、免疫判断、
 * 同实体每 tick 去重与伤害执行顺序只有一份实现。</p>
 *
 * <p><b>顺序契约</b>（与原 {@code VoidSlashBlock.affect} 完全一致）：</p>
 * <ol>
 *   <li>先按 {@code freeze} 清零速度并标记 hurtMarked；</li>
 *   <li>创造/旁观玩家直接返回（仍已被冻结）；</li>
 *   <li>旁观实体返回；</li>
 *   <li>穿齐虚空装甲的玩家返回（仍已被冻结）；</li>
 *   <li>非生物或已死亡返回；</li>
 *   <li>同一实体同一 gameTime 已结算过则返回（按实体持久数据键去重）；</li>
 *   <li>{@code isInvulnerableTo(void_erosion)} 返回；</li>
 *   <li>记录 gameTime 后调用 {@code hurt}，伤害为 {@code 4 + 4 × 档位}。</li>
 * </ol>
 *
 * <p>{@link Policy} 是同一套顺序的纯 JDK 决策核心，供零 Minecraft 依赖的
 * test 源集直接验证；{@link EntityTarget} 只是把真实实体适配到该核心。</p>
 */
public final class VoidSlashEffect {

    /** 与 {@code void_space} 分开的实体数据键；保留原键名以兼容已有存档/实体状态。 */
    private static final String LAST_HURT_TICK_KEY = "voidcore.void_slash_last_hurt_tick";

    private static final float BASE_DAMAGE = 4.0F;
    private static final float DAMAGE_PER_LEVEL = 4.0F;

    private VoidSlashEffect() {
    }

    /** 单次伤害值：4 + 4 × 档位，档位夹在 0..4。 */
    public static float damageOf(int damageLevel) {
        return BASE_DAMAGE + DAMAGE_PER_LEVEL * Math.clamp(damageLevel, 0, 4);
    }

    /** 对真实实体执行一次共享伤害/冻结。 */
    public static void affect(ServerLevel level, Entity entity, int damageLevel, boolean freeze) {
        Policy.apply(new EntityTarget(level, entity), damageLevel, freeze);
    }

    /**
     * 纯 JDK 的共享效果决策核心。
     *
     * <p>所有状态读取与副作用通过 {@link Target} 完成；顺序与生产路径一致。</p>
     */
    public static final class Policy {

        /** 真实实体在决策过程中需要暴露的最小行为。 */
        public interface Target {
            void freeze();

            boolean isCreativeOrSpectatorPlayer();

            boolean isSpectator();

            boolean hasFullVoidArmor();

            boolean isLiving();

            boolean isDeadOrDying();

            long gameTime();

            boolean isHurtAt(long gameTime);

            boolean isInvulnerableToVoid();

            void markHurt(long gameTime);

            void hurt(float damage);
        }

        private Policy() {
        }

        /** 按固定顺序执行冻结、免疫判断、同 tick 去重与伤害。 */
        public static void apply(Target target, int damageLevel, boolean freeze) {
            if (freeze) {
                target.freeze();
            }
            if (target.isCreativeOrSpectatorPlayer()) {
                return;
            }
            if (target.isSpectator()) {
                return;
            }
            if (target.hasFullVoidArmor()) {
                return;
            }
            if (!target.isLiving() || target.isDeadOrDying()) {
                return;
            }

            long now = target.gameTime();
            if (target.isHurtAt(now)) {
                return;
            }
            if (target.isInvulnerableToVoid()) {
                return;
            }
            target.markHurt(now);
            target.hurt(damageOf(damageLevel));
        }
    }

    /** 真实 {@link Entity} 到 {@link Policy.Target} 的适配器。 */
    private static final class EntityTarget implements Policy.Target {
        private final ServerLevel level;
        private final Entity entity;
        private DamageSource voidSource;

        private EntityTarget(ServerLevel level, Entity entity) {
            this.level = level;
            this.entity = entity;
        }

        @Override
        public void freeze() {
            this.entity.setDeltaMovement(Vec3.ZERO);
            this.entity.hurtMarked = true;
        }

        @Override
        public boolean isCreativeOrSpectatorPlayer() {
            return this.entity instanceof Player player && (player.isCreative() || player.isSpectator());
        }

        @Override
        public boolean isSpectator() {
            return this.entity.isSpectator();
        }

        @Override
        public boolean hasFullVoidArmor() {
            return this.entity instanceof Player player && VoidArmorItem.isFullSet(player);
        }

        @Override
        public boolean isLiving() {
            return this.entity instanceof LivingEntity;
        }

        @Override
        public boolean isDeadOrDying() {
            return this.entity instanceof LivingEntity living && living.isDeadOrDying();
        }

        @Override
        public long gameTime() {
            return this.level.getGameTime();
        }

        @Override
        public boolean isHurtAt(long gameTime) {
            var data = this.entity.getPersistentData();
            return data.contains(LAST_HURT_TICK_KEY) && data.getLong(LAST_HURT_TICK_KEY) == gameTime;
        }

        @Override
        public boolean isInvulnerableToVoid() {
            this.voidSource = VoidDamageSources.voidErosion(this.level);
            return this.entity instanceof LivingEntity living && living.isInvulnerableTo(this.voidSource);
        }

        @Override
        public void markHurt(long gameTime) {
            this.entity.getPersistentData().putLong(LAST_HURT_TICK_KEY, gameTime);
        }

        @Override
        public void hurt(float damage) {
            if (this.voidSource == null) {
                this.voidSource = VoidDamageSources.voidErosion(this.level);
            }
            if (this.entity instanceof LivingEntity living) {
                living.hurt(this.voidSource, damage);
            }
        }
    }
}
