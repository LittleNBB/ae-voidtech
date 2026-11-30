package dev.voidcore.upgrade.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 缩放下限的<b>不变量</b>：自动适配写进去的缩放，必须落在滚轮能到达的区间内。
 *
 * <h2>这条不变量修的是什么</h2>
 * <p>现场故障：打开升级树看到右上角 {@code 0.34x}，一滚鼠标滚轮变成 {@code 0.50x}，
 * 而且再也缩不回 0.34。原因是两条写缩放的路径用了两个不同的下限 ——
 * 自动适配允许到 0.12，滚轮却夹在 0.5。</p>
 *
 * <p>于是「0.34」是一个<b>滚轮无法复现、也无法回归</b>的状态：
 * 玩家一旦滚动就永久失去初次看到的概览视角。这不是手感问题，是状态机漏洞。</p>
 *
 * <p>这些测试把不变量钉在 {@link TreeLayout#fitZoom} 的返回值上：
 * 只要 {@code fitZoom} 的下限参数与滚轮的夹取下限是同一个常量，不变量就恒成立。
 * 真实 GUI 里那两条路径现在共用一个 {@code MIN_ZOOM}（见
 * {@code UpgradeTreeScreen#MIN_ZOOM} 的注释），这里的测试覆盖它的数学部分。</p>
 */
class FitZoomInvariantTest {

    /** 真实 GUI 的下限（与 {@code UpgradeTreeScreen.MIN_ZOOM} 同值；两边一起改才有意义）。 */
    private static final float MIN_ZOOM = 0.12F;
    private static final float MAX_ZOOM = 2.0F;

    private static TreeLayout.Result box(double w, double h) {
        // 以 0 为左下角造一个 w×h 的包围盒（半径已含在内）
        return new TreeLayout.Result(java.util.Map.of(), java.util.List.of(),
                0.0D, w, 0.0D, h);
    }

    @Test
    @DisplayName("144 节点的真实树：拟合结果低于旧下限 0.5（这正是它以前被拉回 0.5 的原因）")
    void realisticTreeFitsBelowOldLimit() {
        // 真实树包围盒量级：约 3400 × 1400（世界单位）
        TreeLayout.Result real = box(3400.0D, 1400.0D);
        float fit = TreeLayout.fitZoom(real, 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM);
        assertTrue(fit < 0.5F,
                "拟合值是 " + fit + "，若 >= 0.5 则这个测试失去意义（说明真实树能装进旧下限）");
        assertTrue(fit >= MIN_ZOOM, "不得低于滚轮下限，否则一滚就跳");
    }

    @Test
    @DisplayName("不变量：任何包围盒下，拟合结果都落在滚轮可达区间内")
    void alwaysWithinWheelRange() {
        double[] widths = {1.0D, 50.0D, 400.0D, 3400.0D, 100000.0D};
        double[] heights = {1.0D, 50.0D, 400.0D, 1400.0D, 100000.0D};
        for (double w : widths) {
            for (double h : heights) {
                float fit = TreeLayout.fitZoom(
                        box(w, h), 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM);
                assertTrue(fit >= MIN_ZOOM && fit <= MAX_ZOOM,
                        "包围盒 " + w + "x" + h + " 拟合出 " + fit
                                + "，超出滚轮可达的 [" + MIN_ZOOM + ", " + MAX_ZOOM + "]");
            }
        }
    }

    @Test
    @DisplayName("树极小则放大到上限为止，不会无限放大")
    void tinyTreeClampsToMax() {
        assertEquals(MAX_ZOOM, TreeLayout.fitZoom(
                box(10.0D, 10.0D), 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM), 1.0E-6F);
    }

    @Test
    @DisplayName("树极大则停在下限（一屏看全优先，超出的靠平移）")
    void hugeTreeClampsToMin() {
        assertEquals(MIN_ZOOM, TreeLayout.fitZoom(
                box(1.0E6D, 1.0E6D), 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM), 1.0E-6F);
    }

    @Test
    @DisplayName("退化包围盒（零宽或零高）返回 1.0，不产生 Infinity/NaN")
    void degenerateBoxes() {
        assertEquals(1.0F, TreeLayout.fitZoom(
                box(0.0D, 0.0D), 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM), 1.0E-6F);
        float onlyWidth = TreeLayout.fitZoom(
                box(3400.0D, 0.0D), 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM);
        assertTrue(Float.isFinite(onlyWidth));
        assertTrue(onlyWidth >= MIN_ZOOM && onlyWidth <= MAX_ZOOM);
        float onlyHeight = TreeLayout.fitZoom(
                box(0.0D, 1400.0D), 412.0D, 272.0D, 12.0D, MIN_ZOOM, MAX_ZOOM);
        assertTrue(Float.isFinite(onlyHeight));
        assertTrue(onlyHeight >= MIN_ZOOM && onlyHeight <= MAX_ZOOM);
    }

    /**
     * 反证：若两条路径用不同下限，不变量必然被破坏。
     *
     * <p>这条测试<b>故意</b>传入旧的「自动适配下限 0.12、滚轮下限 0.5」组合，
     * 断言拟合结果落在滚轮区间之外 —— 它就是当年那个 bug 的数学形式。
     * 留着它是为了防止有人「顺手」把 fitZoom 的 minZoom 参数改成另一个常量。</p>
     */
    @Test
    @DisplayName("反证：拟合下限低于滚轮下限时，不变量被破坏（旧 bug 的数学形式）")
    void mismatchedLimitsBreakInvariant() {
        float wheelMin = 0.5F;      // 旧 MIN_ZOOM
        float fitMin = 0.12F;       // 旧 FIT_MIN_ZOOM
        float fit = TreeLayout.fitZoom(
                box(3400.0D, 1400.0D), 412.0D, 272.0D, 12.0D, fitMin, MAX_ZOOM);
        assertTrue(fit < wheelMin,
                "拟合值 " + fit + " 若 >= " + wheelMin + " 则两套下限不会冲突，这个反证不成立");
        assertNotEquals(wheelMin, fit, 1.0E-6F,
                "两个值不同正是 bug 的来源：一滚就会被夹到 wheelMin");
    }
}
