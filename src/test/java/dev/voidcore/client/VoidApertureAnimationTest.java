package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 孔径动画本地开关的定向回归（纯 JDK + JUnit，不碰 Minecraft / NeoForge）。
 *
 * <p>对照产品验收 A2–A4：关闭动画时使用完全展开的静态帧，两个不同游戏时间采样得到
 * 逐顶点一致的壳与边缘（几何与 ARGB 透明度固定），内落束关闭；再次开启时仍按服务端
 * 同步的实际形成时间恢复阶段。</p>
 *
 * <p>渲染器本身无法进入 test 源集（{@code VoidApertureRenderer} 依赖 MC 类型），
 * 所以这里直接守护它委托的纯几何入口 {@code frameFor} 与 {@code rim}。配置注册、
 * 真实读者与双语说明由 {@link VoidApertureConfigContractTest} 做源码契约检查。</p>
 */
@DisplayName("虚空孔径动画开关：静态帧与内落束")
class VoidApertureAnimationTest {

    private static final float PHASE = 0.37F;
    private static final double VIEW_DISTANCE = 40.0D;

    private record Vertex(float x, float y, float z, int argb) {
    }

    /** 用真实 rim 路径收集顶点，模拟相机在孔径中心 +Z 方向 40 格处。 */
    private static List<Vertex> rim(VoidApertureGeometry.Frame frame, boolean near, boolean animation) {
        List<Vertex> vertices = new ArrayList<>();
        VoidApertureGeometry.rim(
                (x, y, z, argb) -> vertices.add(new Vertex(x, y, z, argb)),
                frame, 0.0D, 0.0D, VIEW_DISTANCE, VIEW_DISTANCE, near, animation);
        return vertices;
    }

    private static List<Vertex> shadow(VoidApertureGeometry.Frame frame, boolean near) {
        List<Vertex> vertices = new ArrayList<>();
        VoidApertureGeometry.shadow((x, y, z, argb) -> vertices.add(new Vertex(x, y, z, argb)),
                frame, near);
        return vertices;
    }

    @Test
    @DisplayName("关闭动画时取完全展开的静态帧，且不再随形成时间推进")
    void staticFrameIsFullyOpenAndFrozen() {
        var early = VoidApertureGeometry.frameFor(false, 0.0D, PHASE);
        var late = VoidApertureGeometry.frameFor(false, 10_000.0D, PHASE);

        assertEquals(1.0F, early.opened(), 0.0F, "静态帧必须是完全展开阶段");
        assertEquals(1.0F, early.ignition(), 0.0F, "静态帧必须保持完全点亮");
        assertEquals(0.0D, early.seconds(), 0.0D, "静态帧不得携带会推进的时间");
        assertTrue(early.radius() > 4.0F, "静态壳应保持完全展开的半径，实际 " + early.radius());
        assertEquals(early, late, "两次游戏时间采样必须得到同一个静态帧");

        // 对照：动态模式仍按实际形成时间推进。
        var animatedEarly = VoidApertureGeometry.frameFor(true, 0.0D, PHASE);
        var animatedLate = VoidApertureGeometry.frameFor(true, 10_000.0D, PHASE);
        assertTrue(animatedEarly.opened() < animatedLate.opened(),
                "动态模式应先展开后稳定，实际 " + animatedEarly.opened() + " / " + animatedLate.opened());
        assertNotEquals(animatedEarly, animatedLate, "动态帧必须随时间变化");
    }

    @Test
    @DisplayName("静态壳与边缘在两个游戏时间采样中逐顶点一致（形状与透明度固定）")
    void staticRimIsIdenticalAtDifferentGameTimes() {
        var early = VoidApertureGeometry.frameFor(false, 0.0D, PHASE);
        var late = VoidApertureGeometry.frameFor(false, 10_000.0D, PHASE);

        for (boolean near : new boolean[] {true, false}) {
            List<Vertex> earlyVertices = rim(early, near, false);
            List<Vertex> lateVertices = rim(late, near, false);
            assertFalse(earlyVertices.isEmpty(), "静态模式仍必须绘制边缘（near=" + near + "）");
            assertEquals(earlyVertices, lateVertices,
                    "静态模式在不同游戏时间的顶点（几何与 ARGB 透明度）必须完全一致（near=" + near + "）");
        }
    }

    @Test
    @DisplayName("静态壳体固定：阴影壳顶点在两个游戏时间采样中逐顶点一致")
    void staticShadowIsIdenticalAtDifferentGameTimes() {
        var early = VoidApertureGeometry.frameFor(false, 0.0D, PHASE);
        var late = VoidApertureGeometry.frameFor(false, 10_000.0D, PHASE);

        for (boolean near : new boolean[] {true, false}) {
            List<Vertex> earlyVertices = shadow(early, near);
            List<Vertex> lateVertices = shadow(late, near);
            assertFalse(earlyVertices.isEmpty(), "静态模式仍必须绘制壳体（near=" + near + "）");
            assertEquals(earlyVertices, lateVertices,
                    "静态壳体的几何与 ARGB 透明度必须与游戏时间无关（near=" + near + "）");
        }
    }

    @Test
    @DisplayName("静态模式禁用内落束，即使球体已完全展开")
    void staticModeSkipsInfallBeam() {
        var frame = VoidApertureGeometry.frameFor(false, 0.0D, PHASE);
        assertTrue(frame.opened() > 0.95F, "前提：静态帧处于内落束的触发阶段");

        List<Vertex> withoutInfall = rim(frame, true, false);
        List<Vertex> withInfall = rim(frame, true, true);

        // drawInfall 每个活跃粒子输出 2 个侧边 × 3 个顶点；活跃条件与实现一致。
        int activeParticles = 0;
        for (int i = 0; i < 3; i++) {
            double age = (frame.seconds() + i * 2.53 + 0.19) % 7.9;
            if (age < 0.88) {
                activeParticles++;
            }
        }
        assertTrue(activeParticles > 0, "前提：同一帧在动画模式下确实会触发内落束");
        assertEquals(withoutInfall.size() + activeParticles * 6, withInfall.size(),
                "静态模式必须跳过 drawInfall；差值应恰好是内落束顶点数");
    }

    @Test
    @DisplayName("再次开启按实际形成时间恢复阶段，关闭期间不积累动画进度")
    void reenabledAnimationResumesFromFormationTime() {
        // 10 tick：仍在展开阶段；200 tick：已完全展开。
        var justFormed = VoidApertureGeometry.frameFor(true, 10.0D, PHASE);
        var longFormed = VoidApertureGeometry.frameFor(true, 200.0D, PHASE);

        assertTrue(justFormed.opened() < 1.0F, "刚形成的球体不应直接跳到完全展开");
        assertEquals(1.0F, longFormed.opened(), 0.0F, "形成较久的球体按实际时间应处于稳定开启阶段");

        // 关闭状态不推进：无论形成多久，都返回同一个完全展开的静态帧。
        assertEquals(VoidApertureGeometry.frameFor(false, 10.0D, PHASE),
                VoidApertureGeometry.frameFor(false, 200.0D, PHASE));

        // 选择器与动态帧函数逐值一致：渲染器只需把真实游戏时间传进来。
        assertEquals(VoidApertureGeometry.frame(10.0D, PHASE), justFormed);
    }
}
