package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.world.VoidSlashEffect;
import dev.voidcore.world.VoidSlashEffect.Policy;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link Policy} 共享伤害/冻结决策的纯 JDK 回归。
 *
 * <p>生产实体由 {@code VoidSlashEffect.EntityTarget} 适配；这里验证原
 * {@code VoidSlashBlock.affect} 的执行顺序与语义：冻结先于免疫判断、
 * 创造/旁观/齐甲不受伤、同实体同 tick 去重、伤害档位 4+4×level。</p>
 */
class VoidSlashEffectTest {

    @Test
    @DisplayName("冻结发生在所有免疫判断之前，创造/旁观玩家仍被冻结但不受伤")
    void freezePrecedesImmunityChecks() {
        RecordingTarget creative = new RecordingTarget();
        creative.creative = true;
        Policy.apply(creative, 2, true);

        assertEquals("freeze", creative.events.get(0));
        assertTrue(creative.events.indexOf("freeze") < creative.events.indexOf("creative"));
        assertFalse(creative.hurt);
        assertFalse(creative.marked);
    }

    @Test
    @DisplayName("齐套虚空装甲玩家只冻结不受伤")
    void fullArmorOnlyFreezes() {
        RecordingTarget armored = new RecordingTarget();
        armored.fullArmor = true;
        Policy.apply(armored, 4, true);

        assertEquals("freeze", armored.events.get(0));
        assertFalse(armored.hurt);
        assertFalse(armored.marked);
    }

    @Test
    @DisplayName("正常生物按 gameTime 标记去重后伤害，顺序为标记再 hurt")
    void normalLivingIsMarkedThenDamaged() {
        RecordingTarget target = new RecordingTarget();
        target.now = 41;
        Policy.apply(target, 2, false);
        assertTrue(target.marked);
        assertTrue(target.hurt);
        assertEquals(12.0F, target.lastDamage);
        assertTrue(target.events.indexOf("mark:41") < target.events.indexOf("hurt:12.0"));

        // 同 tick 的第二次调用只冻结/判定，不再次伤害。
        Policy.apply(target, 2, false);
        assertEquals(1, target.hurtCount);
        assertEquals(1, target.markCount);

        target.now = 42;
        Policy.apply(target, 0, false);
        assertEquals(2, target.hurtCount);
        assertEquals(4.0F, target.lastDamage);
    }

    @Test
    @DisplayName("无敌目标不写标记也不受伤；非生物不进入伤害路径")
    void invulnerableAndNonLivingDoNotDamage() {
        RecordingTarget invulnerable = new RecordingTarget();
        invulnerable.invulnerable = true;
        Policy.apply(invulnerable, 4, false);
        assertFalse(invulnerable.marked);
        assertFalse(invulnerable.hurt);

        RecordingTarget nonLiving = new RecordingTarget();
        nonLiving.living = false;
        Policy.apply(nonLiving, 4, false);
        assertFalse(nonLiving.marked);
        assertFalse(nonLiving.hurt);
    }

    @Test
    @DisplayName("伤害档位为 4+4×level 且夹在 0..4")
    void damageFormulaStaysUnchanged() {
        assertEquals(4.0F, VoidSlashEffect.damageOf(0));
        assertEquals(8.0F, VoidSlashEffect.damageOf(1));
        assertEquals(12.0F, VoidSlashEffect.damageOf(2));
        assertEquals(16.0F, VoidSlashEffect.damageOf(3));
        assertEquals(20.0F, VoidSlashEffect.damageOf(4));
        assertEquals(4.0F, VoidSlashEffect.damageOf(-3));
        assertEquals(20.0F, VoidSlashEffect.damageOf(99));
    }

    private static final class RecordingTarget implements Policy.Target {
        private final List<String> events = new ArrayList<>();
        private boolean creative;
        private boolean spectator;
        private boolean fullArmor;
        private boolean living = true;
        private boolean dead;
        private boolean invulnerable;
        private boolean marked;
        private boolean hurt;
        private int hurtCount;
        private int markCount;
        private long now = 10;
        private long lastHurtTick = Long.MIN_VALUE;
        private float lastDamage;

        @Override
        public void freeze() {
            this.events.add("freeze");
        }

        @Override
        public boolean isCreativeOrSpectatorPlayer() {
            this.events.add("creative");
            return this.creative || this.spectator;
        }

        @Override
        public boolean isSpectator() {
            this.events.add("spectator");
            return this.spectator;
        }

        @Override
        public boolean hasFullVoidArmor() {
            this.events.add("armor");
            return this.fullArmor;
        }

        @Override
        public boolean isLiving() {
            this.events.add("living");
            return this.living;
        }

        @Override
        public boolean isDeadOrDying() {
            this.events.add("dead");
            return this.dead;
        }

        @Override
        public long gameTime() {
            this.events.add("time:" + this.now);
            return this.now;
        }

        @Override
        public boolean isHurtAt(long gameTime) {
            this.events.add("hurtAt:" + gameTime);
            return this.lastHurtTick == gameTime;
        }

        @Override
        public boolean isInvulnerableToVoid() {
            this.events.add("invulnerable");
            return this.invulnerable;
        }

        @Override
        public void markHurt(long gameTime) {
            this.events.add("mark:" + gameTime);
            this.lastHurtTick = gameTime;
            this.marked = true;
            this.markCount++;
        }

        @Override
        public void hurt(float damage) {
            this.events.add("hurt:" + damage);
            this.hurt = true;
            this.hurtCount++;
            this.lastDamage = damage;
        }
    }
}
