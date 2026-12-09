package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 虚空传送门门对规则的回归（{@link VoidPortalRules}）—— 纯 JDK，不需要 MC / AE2。
 *
 * <p>覆盖的都是「错了玩家立刻能感觉到」的那些判定：门对间距的两个边界、
 * 未固定门对的过期计时、穿门冷却、触发盒的四个面、出口朝向的正负号。</p>
 */
class VoidPortalRulesTest {

    /** 小数比较容差：出口点经过三角运算，会有 1e-17 量级的尾巴。 */
    private static final double EPS = 1.0E-9D;

    /** 门底中心（测试统一用的基准点）。 */
    private static final VoidPortalRules.Point DOOR = new VoidPortalRules.Point(0.0D, 64.0D, 0.0D);

    @Nested
    @DisplayName("坐标点")
    class PointRules {

        @Test
        @DisplayName("任一分量为 NaN 都抛 IllegalArgumentException")
        void rejectsNaN() {
            assertThrows(IllegalArgumentException.class,
                    () -> new VoidPortalRules.Point(Double.NaN, 64.0D, 0.0D));
            assertThrows(IllegalArgumentException.class,
                    () -> new VoidPortalRules.Point(0.0D, Double.NaN, 0.0D));
            assertThrows(IllegalArgumentException.class,
                    () -> new VoidPortalRules.Point(0.0D, 64.0D, Double.NaN));
        }

        @Test
        @DisplayName("任一分量为 Infinity 都抛 IllegalArgumentException")
        void rejectsInfinity() {
            assertThrows(IllegalArgumentException.class,
                    () -> new VoidPortalRules.Point(Double.POSITIVE_INFINITY, 64.0D, 0.0D));
            assertThrows(IllegalArgumentException.class,
                    () -> new VoidPortalRules.Point(0.0D, Double.NEGATIVE_INFINITY, 64.0D));
            assertThrows(IllegalArgumentException.class,
                    () -> new VoidPortalRules.Point(0.0D, 0.0D, Double.POSITIVE_INFINITY));
        }

        @Test
        @DisplayName("distanceSqr 收 null 时抛 IllegalArgumentException 而不是 NPE")
        void distanceSqrRejectsNull() {
            assertThrows(IllegalArgumentException.class,
                    () -> DOOR.distanceSqr(null));
            assertThrows(IllegalArgumentException.class,
                    () -> VoidPortalRules.distanceSqr(null, DOOR));
            assertThrows(IllegalArgumentException.class,
                    () -> VoidPortalRules.distanceSqr(DOOR, null));
        }

        @Test
        @DisplayName("record 的 distanceSqr 与静态版本结果一致")
        void instanceAndStaticAgree() {
            VoidPortalRules.Point other = new VoidPortalRules.Point(3.0D, 76.0D, 4.0D);
            assertEquals(VoidPortalRules.distanceSqr(DOOR, other), DOOR.distanceSqr(other), EPS);
            // 3-12-4 三轴直角：9 + 144 + 16 = 169
            assertEquals(169.0D, DOOR.distanceSqr(other), EPS);
        }
    }

    @Nested
    @DisplayName("门对间距")
    class PairRange {

        @Test
        @DisplayName("零距离不成对（自己穿自己会死循环）")
        void zeroDistanceRejected() {
            assertFalse(VoidPortalRules.withinPairRange(0.0D));
        }

        @Test
        @DisplayName("刚好到上限仍在范围内")
        void exactlyMaxAccepted() {
            assertTrue(VoidPortalRules.withinPairRange(
                    VoidPortalRules.MAX_PAIR_DISTANCE * VoidPortalRules.MAX_PAIR_DISTANCE));
        }

        @Test
        @DisplayName("超过上限一点点就不成对")
        void slightlyOverMaxRejected() {
            double over = VoidPortalRules.MAX_PAIR_DISTANCE * VoidPortalRules.MAX_PAIR_DISTANCE + 0.01D;
            assertFalse(VoidPortalRules.withinPairRange(over));
        }

        @Test
        @DisplayName("蹲+记录路径的上限比准星路径宽，且两者互不干扰")
        void anchorRangeIsWiderThanAimRange() {
            // 记录路径的上限必须更宽，否则「视野之外布置门」这个用途不成立。
            assertTrue(VoidPortalRules.MAX_ANCHOR_PAIR_DISTANCE > VoidPortalRules.MAX_PAIR_DISTANCE,
                    "记录路径上限必须大于准星路径上限");

            // 取一个「准星路径拒绝、记录路径接受」的距离，证明两条判定确实分开。
            double between = VoidPortalRules.MAX_PAIR_DISTANCE * VoidPortalRules.MAX_PAIR_DISTANCE
                    + 100.0D;
            assertFalse(VoidPortalRules.withinPairRange(between), "准星路径应拒绝这个距离");
            assertTrue(VoidPortalRules.withinAnchorPairRange(between), "记录路径应接受这个距离");
        }

        @Test
        @DisplayName("记录路径同样拒绝零距离与超上限")
        void anchorRangeBounds() {            assertFalse(VoidPortalRules.withinAnchorPairRange(0.0D), "零距离仍是自己穿自己");
            assertTrue(VoidPortalRules.withinAnchorPairRange(
                    VoidPortalRules.MAX_ANCHOR_PAIR_DISTANCE * VoidPortalRules.MAX_ANCHOR_PAIR_DISTANCE),
                    "刚好到上限应通过");
            double over = VoidPortalRules.MAX_ANCHOR_PAIR_DISTANCE * VoidPortalRules.MAX_ANCHOR_PAIR_DISTANCE
                    + 0.01D;
            assertFalse(VoidPortalRules.withinAnchorPairRange(over), "超过上限应拒绝");
        }

        @Test
        @DisplayName("间距小于 1.5 不够远")
        void tooCloseNotSeparated() {
            assertFalse(VoidPortalRules.separatedEnough(1.0D));
            assertFalse(VoidPortalRules.separatedEnough(
                    VoidPortalRules.MIN_PAIR_SEPARATION * VoidPortalRules.MIN_PAIR_SEPARATION - 0.01D));
        }

        @Test
        @DisplayName("间距恰好 1.5 算够远（边界含等号）")
        void exactlyMinSeparated() {
            assertTrue(VoidPortalRules.separatedEnough(
                    VoidPortalRules.MIN_PAIR_SEPARATION * VoidPortalRules.MIN_PAIR_SEPARATION));
        }
    }

    @Nested
    @DisplayName("未固定门对的过期")
    class Expiry {

        @Test
        @DisplayName("未固定：满 1200 tick 过期")
        void unfixedExpiresAtLifetime() {
            assertTrue(VoidPortalRules.expired(
                    VoidPortalRules.UNFIXED_LIFETIME_TICKS, 0L, false));
        }

        @Test
        @DisplayName("未固定：1199 tick 还差一 tick，不算过期")
        void unfixedSurvivesOneTickShort() {
            assertFalse(VoidPortalRules.expired(
                    VoidPortalRules.UNFIXED_LIFETIME_TICKS - 1L, 0L, false));
        }

        @Test
        @DisplayName("已固定：无论过多久都不过期")
        void fixedNeverExpires() {
            assertFalse(VoidPortalRules.expired(Long.MAX_VALUE / 2L, 0L, true));
            assertFalse(VoidPortalRules.expired(
                    VoidPortalRules.UNFIXED_LIFETIME_TICKS * 1000L, 7L, true));
        }

        @Test
        @DisplayName("时钟回退（nowTick 小于 placedTick）按未过期处理")
        void clockRollbackKeepsAlive() {
            assertFalse(VoidPortalRules.expired(500L, 900L, false));
            assertFalse(VoidPortalRules.expired(-1L, 0L, false));
        }
    }

    @Nested
    @DisplayName("再触发冷却")
    class Cooldown {

        @Test
        @DisplayName("从未触发（-1）永远放行")
        void neverTriggeredAlwaysAllowed() {
            assertTrue(VoidPortalRules.canTriggerAgain(0L, -1L));
            assertTrue(VoidPortalRules.canTriggerAgain(999_999L, -1L));
        }

        @Test
        @DisplayName("冷却内不放行")
        void insideCooldownBlocked() {
            assertFalse(VoidPortalRules.canTriggerAgain(19L, 0L));
            assertFalse(VoidPortalRules.canTriggerAgain(0L, 0L));
        }

        @Test
        @DisplayName("刚好满 20 tick 才放行")
        void exactlyAtCooldownAllowed() {
            assertTrue(VoidPortalRules.canTriggerAgain(VoidPortalRules.REENTRY_COOLDOWN_TICKS, 0L));
            assertTrue(VoidPortalRules.canTriggerAgain(120L, 100L));
        }

        @Test
        @DisplayName("时钟回退时保守地当作仍在冷却中")
        void clockRollbackStaysBlocked() {
            assertFalse(VoidPortalRules.canTriggerAgain(10L, 100L));
        }
    }

    @Nested
    @DisplayName("触发盒")
    class TriggerBox {

        @Test
        @DisplayName("站在门底中心属于盒内")
        void standingInsideIsTriggered() {
            assertTrue(VoidPortalRules.insideTrigger(DOOR, 0.0D, 64.0D, 0.0D));
        }

        @Test
        @DisplayName("水平横向到半宽边界仍算盒内")
        void horizontalHalfWidthBoundaryInside() {
            assertFalse(VoidPortalRules.insideTrigger(DOOR, 0.76D, 64.5D, 0.0D));
            assertTrue(VoidPortalRules.insideTrigger(
                    DOOR, VoidPortalRules.TRIGGER_HALF_WIDTH, 64.5D, 0.0D));
        }

        @Test
        @DisplayName("深度方向用 HALF_DEPTH：0.7 格在盒外（虽然小于半宽）")
        void depthUsesHalfDepthNotHalfWidth() {
            assertFalse(VoidPortalRules.insideTrigger(DOOR, 0.0D, 64.5D, 0.7D));
            assertTrue(VoidPortalRules.insideTrigger(
                    DOOR, 0.0D, 64.5D, VoidPortalRules.TRIGGER_HALF_DEPTH));
            assertFalse(VoidPortalRules.insideTrigger(DOOR, 0.0D, 64.5D, -0.61D));
        }

        @Test
        @DisplayName("竖直下界：门底略下方仍在盒内，掉到门底 0.15 格以下即出界")
        void lowerVerticalBound() {
            // 下界是「门底 - 0.1」。断言取 0.05 / 0.15 两侧，避开 0.1 的浮点表示误差。
            assertTrue(VoidPortalRules.insideTrigger(DOOR, 0.0D, 64.0D - 0.05D, 0.0D));
            assertFalse(VoidPortalRules.insideTrigger(DOOR, 0.0D, 64.0D - 0.15D, 0.0D));
        }

        @Test
        @DisplayName("竖直上界：超过门底 + 1.9 格即出界")
        void upperVerticalBound() {
            assertTrue(VoidPortalRules.insideTrigger(
                    DOOR, 0.0D, 64.0D + VoidPortalRules.TRIGGER_HEIGHT, 0.0D));
            assertFalse(VoidPortalRules.insideTrigger(DOOR, 0.0D, 65.91D, 0.0D));
        }
    }

    @Nested
    @DisplayName("朝向与出口")
    class FacingAndExit {

        @Test
        @DisplayName("yaw=0 面向 +Z：x≈0、z≈1")
        void yawZeroFacesPositiveZ() {
            double[] dir = VoidPortalRules.forward(0.0D);
            assertEquals(0.0D, dir[0], EPS);
            assertEquals(1.0D, dir[1], EPS);
        }

        @Test
        @DisplayName("yaw=90 面向 -X：x≈-1、z≈0（符号写反会背对着门出来）")
        void yawNinetyFacesNegativeX() {
            double[] dir = VoidPortalRules.forward(90.0D);
            assertEquals(-1.0D, dir[0], EPS);
            assertEquals(0.0D, dir[1], EPS);
        }

        @Test
        @DisplayName("水平速度旋转与 Minecraft yaw 正方向一致")
        void horizontalVelocityRotationFollowsYaw() {
            double[] west = VoidPortalRules.rotateHorizontal(0.0D, 1.0D, 90.0D);
            assertEquals(-1.0D, west[0], EPS);
            assertEquals(0.0D, west[1], EPS);

            double[] east = VoidPortalRules.rotateHorizontal(0.0D, 1.0D, -90.0D);
            assertEquals(1.0D, east[0], EPS);
            assertEquals(0.0D, east[1], EPS);
        }

        @Test
        @DisplayName("目标门出口保留进入门的侧别，速度跨越门平面时按进入方向补判")
        void sideSignMapsBothSidesAndUsesVelocityAtPlane() {
            assertEquals(-1, VoidPortalRules.sideSign(DOOR, 0.0D, 0.0D, -0.5D, 0.0D, 1.0D));
            assertEquals(1, VoidPortalRules.sideSign(DOOR, 0.0D, 0.0D, 0.5D, 0.0D, -1.0D));
            assertEquals(-1, VoidPortalRules.sideSign(DOOR, 0.0D, 0.0D, 0.0D, 0.0D, 1.0D));
            assertEquals(1, VoidPortalRules.sideSign(DOOR, 0.0D, 0.0D, 0.0D, 0.0D, -1.0D));

            VoidPortalRules.Point outside = VoidPortalRules.exitPoint(DOOR, 180.0D, -0.55D);
            VoidPortalRules.Point inside = VoidPortalRules.exitPoint(DOOR, 180.0D, 0.55D);
            assertEquals(0.55D, outside.z(), EPS);
            assertEquals(-0.55D, inside.z(), EPS);
        }

        @Test
        @DisplayName("出口点在门底前方并按 forwardOffset 推进，同时上抬 0.1 格")
        void exitPointOffsetsForwardAndLifts() {
            VoidPortalRules.Point exit = VoidPortalRules.exitPoint(DOOR, 0.0D, 2.0D);
            assertEquals(0.0D, exit.x(), EPS);
            assertEquals(64.1D, exit.y(), EPS);
            assertEquals(2.0D, exit.z(), EPS);
        }

        @Test
        @DisplayName("yaw=180 时出口朝 -Z")
        void exitPointRespectsYaw() {
            VoidPortalRules.Point exit = VoidPortalRules.exitPoint(DOOR, 180.0D, 1.0D);
            assertEquals(0.0D, exit.x(), EPS);
            assertEquals(-1.0D, exit.z(), EPS);
            assertEquals(64.1D, exit.y(), EPS);
        }

        @Test
        @DisplayName("出口门底为 null 时抛 IllegalArgumentException")
        void exitPointRejectsNullBase() {
            assertThrows(IllegalArgumentException.class,
                    () -> VoidPortalRules.exitPoint(null, 0.0D, 1.0D));
        }

        @Test
        @DisplayName("yawToward 与 forward 互为逆运算：朝该 yaw 走一步，恰好落在目标方向上")
        void yawTowardInvertsForward() {
            // 四个基本方向：forward 是 (-sin, cos)，所以
            //   yaw 0   → +Z ;  yaw 90 → -X ;  yaw 180 → -Z ;  yaw -90 → +X
            assertEquals(0.0D, VoidPortalRules.yawToward(0.0D, 0.0D, 0.0D, 5.0D), 1.0E-9D,
                    "向 +Z 看应是 yaw 0");
            assertEquals(-90.0D, VoidPortalRules.yawToward(0.0D, 0.0D, 5.0D, 0.0D), 1.0E-9D,
                    "向 +X 看应是 yaw -90");
            assertEquals(180.0D, Math.abs(VoidPortalRules.yawToward(0.0D, 0.0D, 0.0D, -5.0D)), 1.0E-9D,
                    "向 -Z 看应是 yaw ±180");

            // 逆运算性质：对任意 yaw，沿 forward 方向取一点，再求 yaw 应回到原值。
            for (double yaw : new double[] {0.0D, 37.0D, -63.0D, 120.0D, 179.0D, -179.0D}) {
                double[] f = VoidPortalRules.forward(yaw);
                double recovered = VoidPortalRules.yawToward(0.0D, 0.0D, f[0] * 3.0D, f[1] * 3.0D);
                assertEquals(0.0D, PortalPerspective.yawDelta((float) yaw, (float) recovered), 1.0E-6D,
                        "yaw=" + yaw + " 经 forward→yawToward 往返后应回到原值");
            }
        }

        @Test
        @DisplayName("yawToward 拒绝两点重合（方向未定义）")
        void yawTowardRejectsCoincidentPoints() {
            assertThrows(IllegalArgumentException.class,
                    () -> VoidPortalRules.yawToward(1.0D, 2.0D, 1.0D, 2.0D));
        }
    }
}
