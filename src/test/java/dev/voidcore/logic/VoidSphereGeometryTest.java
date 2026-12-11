package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link VoidSphereGeometry} 的几何契约（纯 JDK）。
 *
 * <p>所有期望数字来自 {@code GEOMETRY_DATA.md} 的程序化枚举结果，
 * 并用 OEIS A000605（整数格球数列）交叉校验过。任何一条被改动，这里先红。</p>
 */
class VoidSphereGeometryTest {

    @Test
    @DisplayName("四档半径：16/20/24/28，层数 = 有效半径+1")
    void fourLevels() {
        int[] expected = {16, 20, 24, 28};
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            assertEquals(expected[level - 1], g.radius(), "第 " + level + " 档的有效半径");
            assertEquals(g.radius() + 1, g.layerCount(), "层 0..R 共 R+1 层");
            assertEquals(g.radius() + 1, g.parameterRadius(),
                    "参数半径 = 有效半径 + 1（多算一层好让凸起判据看得到它）");
        }
    }

    @Test
    @DisplayName("★ 裁后球内总格与实测数据一致（凸起层已丢弃）")
    void trimmedTotals() {
        // 这四个数同时满足「裁前总格(A000605) − 凸起层格数」。
        assertEquals(20377, VoidSphereGeometry.ofLevel(1).totalBlocks());
        assertEquals(38641, VoidSphereGeometry.ofLevel(2).totalBlocks());
        assertEquals(65117, VoidSphereGeometry.ofLevel(3).totalBlocks());
        assertEquals(101769, VoidSphereGeometry.ofLevel(4).totalBlocks());
    }

    @Test
    @DisplayName("★ 需求⑤：最外层是完整壳，不再出现零散单格凸起")
    void outerShellIsCoherent() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int last = g.layerCount() - 1;
            int outer = g.layerSize(last);
            int inner = g.layerSize(last - 1);
            // 凸起时最外层只有几个格（半径 8 时是 6 格，占次外层 0.8%）。
            // 裁掉后最外层应比次外层更多 —— 这是一层完整球壳，不是散点。
            assertTrue(outer > inner,
                    "第 " + level + " 档最外层 " + outer + " 应多于次外层 " + inner
                            + "（否则仍是凸起）");
            assertTrue(outer > 1000,
                    "第 " + level + " 档最外层 " + outer + " 格应当是一整圈，不是零散尖刺");
        }
    }

    @Test
    @DisplayName("逐层格数与实测表一致（抽查首尾各 5 层）")
    void layerSizesMatchData() {
        int[][] head5 = {
            {1, 26, 66, 158, 234},
            {1, 26, 66, 158, 234},
            {1, 26, 66, 158, 234},
            {1, 26, 66, 158, 234},
        };
        // 每档尾 5 层（保留层的最外 5 层，数据来自 GEOMETRY_DATA §6 逐层明细）：
        // 档 1 保留 0..16 → 12..16；档 2 保留 0..20 → 16..20；
        // 档 3 保留 0..24 → 20..24；档 4 保留 0..28 → 24..28。
        int[][] tail5 = {
            {1970, 2366, 2538, 3074, 3306},
            {3306, 3926, 4242, 4826, 5270},
            {5270, 5754, 6338, 7014, 7370},
            {7370, 8330, 8754, 9710, 9858},
        };
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            for (int i = 0; i < 5; i++) {
                assertEquals(head5[level - 1][i], g.layerSize(i),
                        "第 " + level + " 档第 " + i + " 层");
            }
            // 尾 5 层
            int last = g.layerCount() - 1;
            int[] tail = tail5[level - 1];
            for (int i = 0; i < 5; i++) {
                int layer = last - 4 + i;
                if (tail[i] == 0) {
                    continue;
                }
                assertEquals(tail[i], g.layerSize(layer),
                        "第 " + level + " 档倒数第 " + (5 - i) + " 层");
            }
        }
    }

    @Test
    @DisplayName("每层格数之和 = 球内总格数")
    void layerSizesSumToTotal() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int sum = 0;
            for (int layer = 0; layer < g.layerCount(); layer++) {
                int size = g.layerSize(layer);
                assertTrue(size > 0, "第 " + level + " 档层 " + layer + " 不应为空");
                sum += size;
            }
            assertEquals(g.totalBlocks(), sum, "第 " + level + " 档逐层之和");
        }
    }

    @Test
    @DisplayName("单层最大格数与实测一致")
    void maxLayerSize() {
        assertEquals(3306, VoidSphereGeometry.ofLevel(1).maxLayerSize());
        assertEquals(5270, VoidSphereGeometry.ofLevel(2).maxLayerSize());
        assertEquals(7370, VoidSphereGeometry.ofLevel(3).maxLayerSize());
        assertEquals(9858, VoidSphereGeometry.ofLevel(4).maxLayerSize());
    }

    @Test
    @DisplayName("★ 需求⑥：预算 2000 下总 tick 为 21/32/47/67")
    void budgetTickTotals() {
        assertEquals(21, VoidSphereGeometry.ofLevel(1).totalTickCost());
        assertEquals(32, VoidSphereGeometry.ofLevel(2).totalTickCost());
        assertEquals(47, VoidSphereGeometry.ofLevel(3).totalTickCost());
        assertEquals(67, VoidSphereGeometry.ofLevel(4).totalTickCost());
    }

    @Test
    @DisplayName("★ 需求⑥：内层永远 1 tick 做完（格数 ≤ 预算的层成本恒为 1）")
    void innerLayersCostOneTick() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            for (int layer = 0; layer < g.layerCount(); layer++) {
                int size = g.layerSize(layer);
                int cost = g.layerTickCost(layer);
                if (size <= VoidSphereGeometry.DEFAULT_BLOCKS_PER_TICK) {
                    assertEquals(1, cost, "第 " + level + " 档层 " + layer
                            + "（" + size + " 格 ≤ 预算）应当 1 tick 做完");
                } else {
                    assertTrue(cost > 1, "第 " + level + " 档层 " + layer
                            + "（" + size + " 格 > 预算）应当分摊到多个 tick");
                }
            }
            // 层 0..12 的格数都 ≤ 2000（最大 1970），必须全部 1 tick。
            for (int layer = 0; layer <= Math.min(12, g.layerCount() - 1); layer++) {
                assertEquals(1, g.layerTickCost(layer),
                        "内层 " + layer + " 必须 1 tick 做完（内层快）");
            }
        }
    }

    @Test
    @DisplayName("偏移解包正确且都在球内、都在本层")
    void offsetsUnpack() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            for (int layer = 0; layer < g.layerCount(); layer++) {
                for (int index = 0; index < g.layerSize(layer); index++) {
                    int dx = g.offsetX(layer, index);
                    int dy = g.offsetY(layer, index);
                    int dz = g.offsetZ(layer, index);
                    assertTrue(g.inside(dx, dy, dz), "解包点在球外：" + dx + "," + dy + "," + dz);
                    assertEquals(layer,
                            (int) Math.floor(Math.sqrt(dx * dx + dy * dy + dz * dz)),
                            "解包点不在本层");
                }
            }
        }
    }

    @Test
    @DisplayName("同一层偏移互不重复；不同层不共用格")
    void offsetsUnique() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            Set<Long> all = new HashSet<>();
            for (int layer = 0; layer < g.layerCount(); layer++) {
                for (int index = 0; index < g.layerSize(layer); index++) {
                    long key = (((long) g.offsetX(layer, index)) & 0xFFFFL) << 32
                            | (((long) g.offsetY(layer, index)) & 0xFFFFL) << 16
                            | (((long) g.offsetZ(layer, index)) & 0xFFFFL);
                    assertTrue(all.add(key), "重复格：层 " + layer + " index " + index);
                }
            }
            assertEquals(g.totalBlocks(), all.size());
        }
    }

    @Test
    @DisplayName("扁平视图与逐层偏移一一对应，层号单调不减")
    void flatView() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int flat = 0;
            int previous = 0;
            for (int layer = 0; layer < g.layerCount(); layer++) {
                for (int index = 0; index < g.layerSize(layer); index++) {
                    assertEquals(layer, g.cellLayer(flat));
                    assertEquals(g.offsetX(layer, index), g.cellX(flat));
                    assertEquals(g.offsetY(layer, index), g.cellY(flat));
                    assertEquals(g.offsetZ(layer, index), g.cellZ(flat));
                    assertTrue(g.cellLayer(flat) >= previous, "层号回退");
                    previous = g.cellLayer(flat);
                    flat++;
                }
            }
            assertEquals(g.totalBlocks(), flat);
            assertEquals(g.layerCount() - 1, previous, "扁平视图应终止于最外层");
        }
    }

    @Test
    @DisplayName("归属下标在球内唯一，且落在 [0, boxCells)")
    void ownershipIndexInjective() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            Set<Integer> seen = new HashSet<>();
            for (int layer = 0; layer < g.layerCount(); layer++) {
                for (int index = 0; index < g.layerSize(layer); index++) {
                    int idx = g.ownershipIndex(
                            g.offsetX(layer, index), g.offsetY(layer, index), g.offsetZ(layer, index));
                    assertTrue(idx >= 0 && idx < g.boxCells(), "归属下标越界：" + idx);
                    assertTrue(seen.add(idx), "球内两格共用同一个归属下标");
                }
            }
            assertEquals(g.totalBlocks(), seen.size());
        }
    }

    @Test
    @DisplayName("包围盒按参数半径算，能装下球内全部格")
    void boxSides() {
        int[] expectedSide = {35, 43, 51, 59};
        int[] expectedCells = {42875, 79507, 132651, 205379};
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            assertEquals(expectedSide[level - 1], g.boxSide());
            assertEquals(expectedCells[level - 1], g.boxCells());
            assertTrue(g.boxCells() > g.totalBlocks(), "包围盒必须大于球内格数");
        }
    }

    @Test
    @DisplayName("同一半径返回同一实例（四个半径共享缓存）")
    void instancesAreCached() {
        for (int level = 1; level <= 4; level++) {
            assertSame(VoidSphereGeometry.ofLevel(level), VoidSphereGeometry.ofLevel(level));
        }
        assertSame(VoidSphereGeometry.ofLevel(1), VoidSphereGeometry.ofEffectiveRadius(16));
        assertSame(VoidSphereGeometry.ofLevel(4), VoidSphereGeometry.ofEffectiveRadius(28));
    }

    @Test
    @DisplayName("非法半径响亮失败，不静默取整")
    void illegalRadiusThrows() {
        int[][] bad = {{0}, {8}, {17}, {19}, {32}, {-4}};
        for (int[] r : bad) {
            boolean thrown = false;
            try {
                VoidSphereGeometry.ofEffectiveRadius(r[0]);
            } catch (IllegalArgumentException e) {
                thrown = true;
            }
            assertTrue(thrown, "半径 " + r[0] + " 应抛异常");
        }
    }

    @Test
    @DisplayName("模块数量夹到 [1, 4]：0 颗按 1 颗算，超 4 按 4 算")
    void levelClamping() {
        assertEquals(16, VoidSphereGeometry.ofLevel(0).radius());
        assertEquals(16, VoidSphereGeometry.ofLevel(-3).radius());
        assertEquals(28, VoidSphereGeometry.ofLevel(4).radius());
        assertEquals(28, VoidSphereGeometry.ofLevel(99).radius());
        for (int level = 1; level <= 4; level++) {
            assertEquals(
                    VoidSphereGeometry.BASE_EFFECTIVE_RADIUS
                            + (level - 1) * VoidSphereGeometry.RADIUS_PER_LEVEL,
                    VoidSphereGeometry.ofLevel(level).radius());
        }
    }

    @Test
    @DisplayName("收回层序：从最外层递减到球心，覆盖所有层")
    void retractOrder() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            assertEquals(g.layerCount(), g.retractSteps());
            assertEquals(g.layerCount() - 1, g.retractLayerAt(0), "第一步是最外层");
            assertEquals(0, g.retractLayerAt(g.retractSteps() - 1), "最后一步是球心");
            Set<Integer> seen = new HashSet<>();
            for (int step = 0; step < g.retractSteps(); step++) {
                assertTrue(seen.add(g.retractLayerAt(step)), "层重复");
            }
            assertEquals(g.layerCount(), seen.size());
        }
    }

    @Test
    @DisplayName("inside 与几何一致：轴向到半径为止")
    void insideBoundary() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int r = g.radius();
            assertTrue(g.inside(0, 0, 0));
            assertTrue(g.inside(r, 0, 0), "球面上的点属于球内");
            assertTrue(g.inside(0, -r, 0));
            assertFalse(g.inside(r + 1, 0, 0), "半径外一点不属于球内");
            assertFalse(g.inside(0, 0, -r - 1));
        }
    }

    @Test
    @DisplayName("inBox 按参数半径判定")
    void inBoxUsesParameterRadius() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int p = g.parameterRadius();
            assertTrue(g.inBox(p, 0, 0));
            assertTrue(g.inBox(-p, 0, 0));
            assertFalse(g.inBox(p + 1, 0, 0));
        }
    }
}
