package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link PortalPerspective} 的几何约定测试。
 *
 * <p>这些断言的存在理由是「错误不会自己报警」：对端透视里符号写反时画面<b>仍然是通的</b>
 * （玩家看到一块会动的世界），只是朝向或横向偏移反了，靠肉眼很难分辨是代码错还是门搭得歪。
 * 所以每条几何性质都钉成一条断言，改坏了当场红。</p>
 */
class PortalPerspectiveTest {

    private static final double EPS = 1.0E-6D;
    private static final double YAW_EPS = 1.0E-4D;

    /** 常见的正对门对：A 朝 +Z（yaw 0），B 朝 -Z（yaw 180）。 */
    private static final PortalPerspective.Door A_YAW0 = new PortalPerspective.Door(0.0D, 64.0D, 0.0D, 0.0F);
    private static final PortalPerspective.Door B_YAW180 = new PortalPerspective.Door(10.0D, 64.0D, 0.0D, 180.0F);

    @Test
    @DisplayName("yaw 差归一化到 (-180, 180]，跨 ±180 的正确表示")
    void yawDeltaNormalized() {
        assertEquals(0.0D, PortalPerspective.yawDelta(0.0F, 0.0F), EPS);
        assertEquals(180.0D, PortalPerspective.yawDelta(0.0F, 180.0F), EPS);
        // 170 → -170 的真实差是 20°，不是 -340°。
        assertEquals(20.0D, PortalPerspective.yawDelta(170.0F, -170.0F), EPS);
        assertEquals(-20.0D, PortalPerspective.yawDelta(-170.0F, 170.0F), EPS);
        // 同向但绕了一整圈，差值必须是 0。
        assertEquals(0.0D, PortalPerspective.yawDelta(10.0F, 370.0F), EPS);
    }

    @Test
    @DisplayName("normalizeYaw 把 ±180 收敛到 +180，把超出范围折回")
    void normalizeYawContract() {
        assertEquals(180.0F, PortalPerspective.normalizeYaw(-180.0F), (float) YAW_EPS);
        assertEquals(180.0F, PortalPerspective.normalizeYaw(180.0F), (float) YAW_EPS);
        assertEquals(-90.0F, PortalPerspective.normalizeYaw(270.0F), (float) YAW_EPS);
        assertEquals(90.0F, PortalPerspective.normalizeYaw(-270.0F), (float) YAW_EPS);
    }

    @Test
    @DisplayName("正对门对：玩家站在 A 门口正视，对端相机在 B 门口并朝向门外")
    void facingEachOtherMapsToOppositeDoor() {
        // 玩家站在 A 底点正上方（眼睛高度 1.62），视线正对门内（+Z），不俯仰。
        PortalPerspective.Pose viewer = new PortalPerspective.Pose(0.0D, 64.0D + 1.62D, 0.5D, 0.0F, 0.0F);

        PortalPerspective.Pose mirrored = PortalPerspective.throughDoor(viewer, A_YAW0, B_YAW180);

        // 位置：绕 Y 轴旋转 -Δ（Δ=180 即转 180°）后，X/Z 相对门底翻号，再平移到 B 底点。
        // 玩家相对 A 底点是 (0, +1.62, +0.5) → 旋转后 (0, +1.62, -0.5) → 加 B 底点 (10,64,0) = (10, 65.62, -0.5)。
        assertEquals(10.0D, mirrored.x(), EPS);
        assertEquals(64.0D + 1.62D, mirrored.y(), EPS);
        assertEquals(-0.5D, mirrored.z(), EPS);
        // 玩家穿过目标门后应朝门外，视线比「只按门差」多翻转 180°。
        assertEquals(0.0F, mirrored.yaw(), (float) YAW_EPS);
        assertEquals(0.0F, mirrored.pitch(), (float) YAW_EPS);
    }

    @Test
    @DisplayName("核心性质：变换后视线朝向必须落在对端门的朝向轴上（符号写反会当场失败）")
    void transformedLookDirectionFollowsTargetDoor() {
        // 玩家在 A 门口，沿 A 门法线往里看（朝向 = A.yaw）。
        PortalPerspective.Pose viewer = new PortalPerspective.Pose(0.0D, 64.0D + 1.62D, 0.0D, 0.0F, 0.0F);
        PortalPerspective.Pose mirrored = PortalPerspective.throughDoor(viewer, A_YAW0, B_YAW180);

        // 对端相机应朝目标门的外侧，不能继续盯着门内的 B 侧。
        double[] look = VoidPortalRules.forward(mirrored.yaw());
        double[] target = B_YAW180.forward();
        assertEquals(-target[0], look[0], 1.0E-3D, "对端视线 X 分量应背离 B 门法线");
        assertEquals(-target[1], look[1], 1.0E-3D, "对端视线 Z 分量应背离 B 门法线");
    }

    @Test
    @DisplayName("两端成 90° 时也成立：不能写死 180° 翻转")
    void ninetyDegreePairIsNotHardcodedFlip() {
        PortalPerspective.Door a = new PortalPerspective.Door(0.0D, 64.0D, 0.0D, 0.0F);
        PortalPerspective.Door b = new PortalPerspective.Door(8.0D, 64.0D, 8.0D, 90.0F);

        PortalPerspective.Pose viewer = new PortalPerspective.Pose(0.0D, 65.62D, 0.0D, 0.0F, 0.0F);
        PortalPerspective.Pose mirrored = PortalPerspective.throughDoor(viewer, a, b);

        // 视线应落在 B 的朝向的反向（-90°）上。
        assertEquals(-90.0F, mirrored.yaw(), (float) YAW_EPS);
        double[] look = VoidPortalRules.forward(mirrored.yaw());
        double[] target = b.forward();
        assertEquals(-target[0], look[0], 1.0E-3D);
        assertEquals(-target[1], look[1], 1.0E-3D);
    }

    @Test
    @DisplayName("横向偏移随视角一起映射：玩家横移，对端画面必须跟着动")
    void lateralOffsetIsMapped() {
        PortalPerspective.Pose centered = new PortalPerspective.Pose(0.0D, 65.62D, 0.0D, 0.0F, 0.0F);
        PortalPerspective.Pose shifted = new PortalPerspective.Pose(0.6D, 65.62D, 0.0D, 0.0F, 0.0F);

        PortalPerspective.Pose mCentered = PortalPerspective.throughDoor(centered, A_YAW0, B_YAW180);
        PortalPerspective.Pose mShifted = PortalPerspective.throughDoor(shifted, A_YAW0, B_YAW180);

        // 只给固定视点的实现会在这里返回同一个位置。
        double shiftedDistance = Math.abs(mShifted.x() - mCentered.x())
                + Math.abs(mShifted.z() - mCentered.z());
        assertTrue(shiftedDistance > 0.5D, "横移 0.6 格后对端视点也应移动约 0.6 格");
    }

    @Test
    @DisplayName("两门底点高差按竖直平移带过去，不改变俯仰")
    void verticalOffsetCarries() {
        PortalPerspective.Door low = new PortalPerspective.Door(0.0D, 64.0D, 0.0D, 0.0F);
        PortalPerspective.Door high = new PortalPerspective.Door(0.0D, 70.0D, 20.0D, 180.0F);

        PortalPerspective.Pose viewer = new PortalPerspective.Pose(0.0D, 65.62D, 0.0D, 0.0F, -15.0F);
        PortalPerspective.Pose mirrored = PortalPerspective.throughDoor(viewer, low, high);

        // 玩家比 A 底高 1.62，对端就应比 B 底高 1.62。
        assertEquals(70.0D + 1.62D, mirrored.y(), EPS);
        // 绕竖直轴旋转不改俯仰。
        assertEquals(-15.0F, mirrored.pitch(), (float) YAW_EPS);
    }

    @Test
    @DisplayName("A→B→A 往返回到原位（双向显示互为逆变换）")
    void roundTripIsIdentity() {
        PortalPerspective.Pose viewer = new PortalPerspective.Pose(1.3D, 65.62D, -0.8D, 37.0F, 12.0F);
        PortalPerspective.Pose back = PortalPerspective.roundTrip(viewer, A_YAW0, B_YAW180);

        assertEquals(viewer.x(), back.x(), EPS);
        assertEquals(viewer.y(), back.y(), EPS);
        assertEquals(viewer.z(), back.z(), EPS);
        assertEquals(viewer.pitch(), back.pitch(), (float) YAW_EPS);
        // yaw 归一化后 ±180 与 -180 等价，比较用最短角差。
        assertEquals(0.0D, PortalPerspective.yawDelta(viewer.yaw(), back.yaw()), YAW_EPS);
    }

    @Test
    @DisplayName("非正对门对往返也回到原位（球面性质，不是 180° 特例）")
    void roundTripIsIdentityForArbitraryPair() {
        PortalPerspective.Door a = new PortalPerspective.Door(3.5D, 71.0D, -12.25D, 47.0F);
        PortalPerspective.Door b = new PortalPerspective.Door(-8.0D, 63.5D, 21.0D, -118.0F);

        PortalPerspective.Pose viewer = new PortalPerspective.Pose(4.1D, 72.62D, -13.0D, 33.0F, -7.5F);
        PortalPerspective.Pose back = PortalPerspective.roundTrip(viewer, a, b);

        assertEquals(viewer.x(), back.x(), EPS);
        assertEquals(viewer.y(), back.y(), EPS);
        assertEquals(viewer.z(), back.z(), EPS);
        assertEquals(0.0D, PortalPerspective.yawDelta(viewer.yaw(), back.yaw()), YAW_EPS);
    }

    @Test
    @DisplayName("重合门对不可渲染（否则变换退化为恒等 = 渲染自身 = 递归入口）")
    void coincidentPairIsNotRenderable() {
        PortalPerspective.Door a = new PortalPerspective.Door(5.0D, 64.0D, 5.0D, 0.0F);
        PortalPerspective.Door same = new PortalPerspective.Door(5.0D, 64.0D, 5.0D, 0.0F);
        assertFalse(PortalPerspective.isRenderablePair(a, same));

        // 只差 1 格：短于服务端最小间距 1.5，同样拒绝，保证两端规则一致。
        PortalPerspective.Door tooClose = new PortalPerspective.Door(5.0D, 64.0D, 6.0D, 0.0F);
        assertFalse(PortalPerspective.isRenderablePair(a, tooClose));

        // 超过最小间距即可渲染。
        PortalPerspective.Door ok = new PortalPerspective.Door(5.0D, 64.0D, 6.6D, 0.0F);
        assertTrue(PortalPerspective.isRenderablePair(a, ok));
    }

    @Test
    @DisplayName("null 与 NaN 输入被显式拒绝，不留 NPE / NaN 画面")
    void invalidInputsRejected() {
        PortalPerspective.Pose viewer = new PortalPerspective.Pose(0.0D, 65.62D, 0.0D, 0.0F, 0.0F);
        assertThrows(IllegalArgumentException.class,
                () -> PortalPerspective.throughDoor(null, A_YAW0, B_YAW180));
        assertThrows(IllegalArgumentException.class,
                () -> PortalPerspective.throughDoor(viewer, null, B_YAW180));
        assertThrows(IllegalArgumentException.class,
                () -> PortalPerspective.throughDoor(viewer, A_YAW0, null));
        assertThrows(IllegalArgumentException.class,
                () -> new PortalPerspective.Door(Double.NaN, 64.0D, 0.0D, 0.0F));
        assertThrows(IllegalArgumentException.class,
                () -> new PortalPerspective.Pose(0.0D, 0.0D, 0.0D, Float.NaN, 0.0F));
        assertFalse(PortalPerspective.isRenderablePair(null, B_YAW180));
    }

    @Test
    @DisplayName("门面四角：宽度等于 2×半宽、高度等于设定值，且与渲染器左右角公式一致")
    void frameCornersGeometry() {
        double halfWidth = 0.7D;
        double height = 2.2D;
        double[][] corners = PortalPerspective.frameCorners(A_YAW0, halfWidth, height);

        assertEquals(4, corners.length);

        // 同一水平边上的两角间距 = 门宽。
        double width = Math.hypot(corners[1][0] - corners[0][0], corners[1][2] - corners[0][2]);
        assertEquals(2.0D * halfWidth, width, 1.0E-9D);

        // 竖直边高度 = 门高。
        assertEquals(height, corners[3][1] - corners[0][1], 1.0E-9D);
        assertEquals(height, corners[2][1] - corners[1][1], 1.0E-9D);

        // yaw 0 面向 +Z，法线 = {-1, 0}，左方向 = -法线 = (+1, 0)：左角在 +X 侧。
        // 这与 VoidPortalRenderer.leftBase 的 "x + forward[1]*halfWidth" 在 yaw=0 时一致
        // （forward(0) = {0, 1} → x + 1*halfWidth）。
        assertEquals(0.0D + halfWidth, corners[PortalPerspective.CORNER_LEFT_BOTTOM][0], 1.0E-9D);
        assertEquals(-halfWidth, corners[PortalPerspective.CORNER_RIGHT_BOTTOM][0], 1.0E-9D);
    }

    @Test
    @DisplayName("门面四角在任意 yaw 下都保持正交（法线与横向轴点积为零）")
    void frameCornersStayOrthogonal() {
        for (float yaw = -180.0F; yaw <= 180.0F; yaw += 17.0F) {
            PortalPerspective.Door door = new PortalPerspective.Door(3.0D, 70.0D, -4.0D, yaw);
            double[][] c = PortalPerspective.frameCorners(door, 0.7D, 2.2D);

            // 下边向量与竖直边的点积必须为 0（矩形在空间中是真矩形，不是平行四边形）。
            double[] alongBottom = {c[1][0] - c[0][0], c[1][1] - c[0][1], c[1][2] - c[0][2]};
            double[] alongSide = {c[3][0] - c[0][0], c[3][1] - c[0][1], c[3][2] - c[0][2]};
            double dot = alongBottom[0] * alongSide[0]
                    + alongBottom[1] * alongSide[1]
                    + alongBottom[2] * alongSide[2];
            assertEquals(0.0D, dot, 1.0E-9D, "yaw=" + yaw + " 时门面不是矩形");
        }
    }

    @Test
    @DisplayName("sideOf：法线正侧为正、背面为负，过门面时变号")
    void sideOfSigns() {
        // 法线 = {-1, 0}（yaw 0），所以 +X 方向是负侧、-X 方向是正侧。
        PortalPerspective.Pose onPositive = new PortalPerspective.Pose(-3.0D, 65.0D, 0.0D, 0.0F, 0.0F);
        PortalPerspective.Pose onNegative = new PortalPerspective.Pose(3.0D, 65.0D, 0.0D, 0.0F, 0.0F);

        assertTrue(PortalPerspective.sideOf(A_YAW0, onPositive) > 0.0D);
        assertTrue(PortalPerspective.sideOf(A_YAW0, onNegative) < 0.0D);
        assertEquals(0.0D, PortalPerspective.sideOf(A_YAW0,
                new PortalPerspective.Pose(0.0D, 65.0D, 0.0D, 0.0F, 0.0F)), 1.0E-9D);
    }

    @Test
    @DisplayName("looksThroughDoor：正视门洞为真，背对 / 门侧 / 门边擦过为假")
    void looksThroughDoorCases() {
        double halfWidth = 0.7D;
        double height = 2.2D;

        // 从正侧（-X）朝 +X 看，命中门洞中心。
        PortalPerspective.Pose facing = new PortalPerspective.Pose(-4.0D, 65.0D, 0.0D, -90.0F, 0.0F);
        assertTrue(PortalPerspective.looksThroughDoor(A_YAW0, facing, halfWidth, height));

        // 背对门（朝 -X）：t 为负，不成立。
        PortalPerspective.Pose away = new PortalPerspective.Pose(-4.0D, 65.0D, 0.0D, 90.0F, 0.0F);
        assertFalse(PortalPerspective.looksThroughDoor(A_YAW0, away, halfWidth, height));

        // 与门面平行：分母为零，必须安全返回 false 而不是产生 Infinity。
        PortalPerspective.Pose parallel = new PortalPerspective.Pose(-4.0D, 65.0D, 0.0D, 0.0F, 0.0F);
        assertFalse(PortalPerspective.looksThroughDoor(A_YAW0, parallel, halfWidth, height));

        // 横向超出半宽：从门侧面看过去，交点落在门洞外。
        PortalPerspective.Pose offside = new PortalPerspective.Pose(-4.0D, 65.0D, 3.0D, -90.0F, 0.0F);
        assertFalse(PortalPerspective.looksThroughDoor(A_YAW0, offside, halfWidth, height));

        // 高度超出：站在 6 格高往下平视，交点在地面以上但高于门顶。
        PortalPerspective.Pose high = new PortalPerspective.Pose(-4.0D, 80.0D, 0.0D, -90.0F, 0.0F);
        assertFalse(PortalPerspective.looksThroughDoor(A_YAW0, high, halfWidth, height));
    }

    @Test
    @DisplayName("isSeenThrough：视线穿过门洞才算「隔着门看到」，擦门框边或同侧都不算")
    void isSeenThroughRequiresActualPassThrough() {
        double halfWidth = 0.7D;
        double height = 2.2D;

        // 两扇平行反向的门：A 在 x=0 朝 +X，B 在 x=10 朝 -X。
        // 门面宽轴沿 Z，所以站位沿 Z 偏移会改变「是否从门洞里看过去」。
        PortalPerspective.Door doorA = new PortalPerspective.Door(0.0D, 64.0D, 0.0D, -90.0F);
        PortalPerspective.Door doorB = new PortalPerspective.Door(10.0D, 64.0D, 0.0D, 90.0F);

        // ① 正对着门洞看 B：眼睛在 A 的背面（x<0），B 在 A 的另一侧 → 穿过。
        PortalPerspective.Pose inFront = new PortalPerspective.Pose(-3.0D, 65.0D, 0.0D, -90.0F, 0.0F);
        assertTrue(PortalPerspective.isSeenThrough(inFront, doorA, doorB, halfWidth, height),
                "站在 A 门正前方看向 B，视线应穿过 A 的门洞");

        // ② 横向偏到门洞外（Z 偏 3 格，远超半宽 0.7）→ 不穿过，门框该照常画。
        PortalPerspective.Pose offside = new PortalPerspective.Pose(-3.0D, 65.0D, 3.0D, -90.0F, 0.0F);
        assertFalse(PortalPerspective.isSeenThrough(offside, doorA, doorB, halfWidth, height),
                "从门侧面看过去时不该判定为隔着门看，否则 B 门会凭空消失");

        // ③ 玩家在 A 与 B 之间（x=5）：眼睛与 B 同在 A 的同一侧 → 不穿过。
        PortalPerspective.Pose between = new PortalPerspective.Pose(5.0D, 65.0D, 0.0D, -90.0F, 0.0F);
        assertFalse(PortalPerspective.isSeenThrough(between, doorA, doorB, halfWidth, height),
                "站在两门之间时没有穿过门面");

        // ④ 眼睛在 A 的更外侧（x=20，B 之后）→ 与 B 同侧 → 不穿过。
        PortalPerspective.Pose beyond = new PortalPerspective.Pose(20.0D, 65.0D, 0.0D, -90.0F, 0.0F);
        assertFalse(PortalPerspective.isSeenThrough(beyond, doorA, doorB, halfWidth, height),
                "站在 B 之外看时，连线不穿 A");

        // ⑤ 竖直方向偏高：眼睛在门顶之上，连线从门上方掠过 → 不穿过。
        PortalPerspective.Pose above = new PortalPerspective.Pose(-3.0D, 68.0D, 0.0D, -90.0F, 0.0F);
        assertFalse(PortalPerspective.isSeenThrough(above, doorA, doorB, halfWidth, height),
                "从门顶上方向下看时，交点高于门顶，不算穿过门洞");

        // ⑥ null 与退化输入一律安全返回 false，不抛异常。
        assertFalse(PortalPerspective.isSeenThrough(null, doorA, doorB, halfWidth, height));
        assertFalse(PortalPerspective.isSeenThrough(inFront, null, doorB, halfWidth, height));
        assertFalse(PortalPerspective.isSeenThrough(inFront, doorA, null, halfWidth, height));
    }

    @Test
    @DisplayName("isSeenThrough 双向对称：A 看 B 与 B 看 A 各自独立成立")
    void isSeenThroughIsSymmetricForBothSides() {
        double halfWidth = 0.7D;
        double height = 2.2D;
        PortalPerspective.Door doorA = new PortalPerspective.Door(0.0D, 64.0D, 0.0D, -90.0F);
        PortalPerspective.Door doorB = new PortalPerspective.Door(10.0D, 64.0D, 0.0D, 90.0F);

        // 站在 A 前：B 被 A 遮挡（也即隔着 A 看 B），而 A 不被 B 遮挡。
        PortalPerspective.Pose atA = new PortalPerspective.Pose(-3.0D, 65.0D, 0.0D, -90.0F, 0.0F);
        assertTrue(PortalPerspective.isSeenThrough(atA, doorA, doorB, halfWidth, height));
        assertFalse(PortalPerspective.isSeenThrough(atA, doorB, doorA, halfWidth, height));

        // 换到 B 前：关系必须反过来，证明判定不是单向写死的。
        PortalPerspective.Pose atB = new PortalPerspective.Pose(13.0D, 65.0D, 0.0D, 90.0F, 0.0F);
        assertTrue(PortalPerspective.isSeenThrough(atB, doorB, doorA, halfWidth, height));
        assertFalse(PortalPerspective.isSeenThrough(atB, doorA, doorB, halfWidth, height));
    }
}
