package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link VoidErosionExposure} 的暴露性契约（纯 JDK）。
 *
 * <p>需求 ① 的全部语义就压在这个 6 布尔函数上，所以这里<b>穷举 2⁶ = 64 种组合</b>，
 * 不留任何死角。</p>
 */
class VoidErosionExposureTest {

    @Test
    @DisplayName("六邻域全实心 → 被包裹 → 可以掏空")
    void allSolidIsEnclosed() {
        assertTrue(VoidErosionExposure.isEnclosed(true, true, true, true, true, true));
        assertFalse(VoidErosionExposure.isSurface(true, true, true, true, true, true));
    }

    @Test
    @DisplayName("球心（全实心）可挖；地表（上方是空气）保留")
    void groundVsSurface() {
        // 地底球心：六面都是石头
        assertTrue(VoidErosionExposure.isEnclosed(true, true, true, true, true, true));
        // 地表草方块：上方（posY）是空气 → 暴露 → 保留，玩家站得住
        assertFalse(VoidErosionExposure.isEnclosed(true, true, true, false, true, true));
        assertTrue(VoidErosionExposure.isSurface(true, true, true, false, true, true));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4, 5})
    @DisplayName("★ 任意单一方向暴露，都不算被包裹（穷举六个方向）")
    void anySingleExposedFaceBlocksConversion(int exposedFace) {
        boolean[] faces = {true, true, true, true, true, true};
        faces[exposedFace] = false;
        assertFalse(VoidErosionExposure.isEnclosed(
                        faces[0], faces[1], faces[2], faces[3], faces[4], faces[5]),
                "方向 " + exposedFace + " 暴露时不应转化");
        assertTrue(VoidErosionExposure.isSurface(
                        faces[0], faces[1], faces[2], faces[3], faces[4], faces[5]),
                "方向 " + exposedFace + " 暴露时应判为表面");
    }

    @Test
    @DisplayName("★ 穷举全部 64 种组合：只有当且仅当全 true 时被包裹")
    void exhaustiveAllSixtyFourCombinations() {
        int enclosedCount = 0;
        for (int mask = 0; mask < 64; mask++) {
            boolean nx = (mask & 1) != 0;
            boolean px = (mask & 2) != 0;
            boolean ny = (mask & 4) != 0;
            boolean py = (mask & 8) != 0;
            boolean nz = (mask & 16) != 0;
            boolean pz = (mask & 32) != 0;
            boolean enclosed = VoidErosionExposure.isEnclosed(nx, px, ny, py, nz, pz);
            boolean surface = VoidErosionExposure.isSurface(nx, px, ny, py, nz, pz);

            // 被包裹 ⟺ 六个方向全实心；且 surface 恒为其取反。
            assertEquals(mask == 63, enclosed, "mask=" + mask + " 的判定不符");
            assertEquals(!enclosed, surface, "surface 必须是 isEnclosed 的取反");
            if (enclosed) {
                enclosedCount++;
            }
        }
        assertEquals(1, enclosedCount, "64 种组合里只有 1 种（全实心）才允许掏空");
    }

    @Test
    @DisplayName("全暴露（空气）保留；全实心才挖")
    void extremes() {
        assertFalse(VoidErosionExposure.isEnclosed(false, false, false, false, false, false),
                "周围全是空气 → 保留");
        assertTrue(VoidErosionExposure.isEnclosed(true, true, true, true, true, true));
    }

    @Test
    @DisplayName("isSurface 与 isEnclosed 严格互补（无第三种状态）")
    void surfaceIsExactComplement() {
        for (int mask = 0; mask < 64; mask++) {
            boolean nx = (mask & 1) != 0;
            boolean px = (mask & 2) != 0;
            boolean ny = (mask & 4) != 0;
            boolean py = (mask & 8) != 0;
            boolean nz = (mask & 16) != 0;
            boolean pz = (mask & 32) != 0;
            assertEquals(!VoidErosionExposure.isEnclosed(nx, px, ny, py, nz, pz),
                    VoidErosionExposure.isSurface(nx, px, ny, py, nz, pz),
                    "mask=" + mask);
        }
    }
}
