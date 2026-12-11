package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link VoidSphereGeometry} 的几何契约（纯 JDK）。
 *
 * <p>所有期望数字来自程序化枚举（见 docs/design/VOID_EROSION_GEOMETRY.md），
 * 并用 OEIS A000605（整数格球数列）交叉校验过。任何一条被改动，这里先红。</p>
 *
 * <p><b>2026-12 变更</b>：档位从 4 档扩到 5 档（半径 16/20/24/28/32）。</p>
 */
class VoidSphereGeometryTest {

    /** 五档有效半径。 */
    private static final int[] RADII = {16, 20, 24, 28, 32};

    /** 五档裁后球内总格数。 */
    private static final int[] TOTALS = {20377, 38641, 65117, 101769, 150165};

    /** 五档单层最大格数。 */
    private static final int[] MAX_LAYER = {3306, 5270, 7370, 9858, 13106};

    /** 五档包围盒边长（2×参数半径+1）。 */
    private static final int[] BOX_SIDES = {35, 43, 51, 59, 67};

    /** 五档包围盒格数。 */
    private static final int[] BOX_CELLS = {42875, 79507, 132651, 205379, 300763};

    @Test
    @DisplayName("五档半径：16/20/24/28/32，层数 = 有效半径+1")
    void fiveLevels() {
        assertEquals(5, VoidSphereGeometry.MAX_LEVEL, "上限 5 个侵蚀模块");
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            assertEquals(RADII[level - 1], g.radius(), "第 " + level + " 档的有效半径");
            assertEquals(g.radius() + 1, g.layerCount(), "层 0..R 共 R+1 层");
            assertEquals(g.radius() + 1, g.parameterRadius(),
                    "参数半径 = 有效半径 + 1（多算一层好让凸起判据看得到它）");
        }
    }

    @ParameterizedTest
    @CsvSource({"1, 20377", "2, 38641", "3, 65117", "4, 101769", "5, 150165"})
    @DisplayName("★ 裁后球内总格与实测数据一致（凸起层已丢弃）")
    void trimmedTotals(int level, int expected) {
        assertEquals(expected, VoidSphereGeometry.ofLevel(level).totalBlocks());
    }

    @Test
    @DisplayName("★ 需求⑤：最外层是完整壳，不再出现零散单格凸起")
    void outerShellIsCoherent() {
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int last = g.layerCount() - 1;
            int outer = g.layerSize(last);
            int inner = g.layerSize(last - 1);
            assertTrue(outer > inner,
                    "第 " + level + " 档最外层 " + outer + " 应多于次外层 " + inner
                            + "（否则仍是凸起）");
            assertTrue(outer > 1000,
                    "第 " + level + " 档最外层 " + outer + " 格应当是一整圈，不是零散尖刺");
        }
    }

    @ParameterizedTest
    @CsvSource({"1, 3306", "2, 5270", "3, 7370", "4, 9858", "5, 13106"})
    @DisplayName("单层最大格数与实测一致")
    void maxLayerSize(int level, int expected) {
        assertEquals(expected, VoidSphereGeometry.ofLevel(level).maxLayerSize());
    }

    @Test
    @DisplayName("逐层格数与实测表一致（首 5 层对五档都相同）")
    void headLayers() {
        int[] head = {1, 26, 66, 158, 234};
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            for (int i = 0; i < head.length; i++) {
                assertEquals(head[i], g.layerSize(i), "第 " + level + " 档第 " + i + " 层");
            }
        }
    }

    @Test
    @DisplayName("★ 半径 32 的尾 5 层与总格数（本次新增的最高档）")
    void radius32Tail() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(5);
        int last = g.layerCount() - 1;
        int[] tail = {11358, 12770, 13106};
        // 尾 3 层：层 30、31、32
        assertEquals(tail[0], g.layerSize(30));
        assertEquals(tail[1], g.layerSize(31));
        assertEquals(tail[2], g.layerSize(32));
        assertEquals(33, g.layerCount(), "半径 32 → 33 层");
        assertEquals(150165, g.totalBlocks());
        // 参数半径 33 → 包围盒 67³
        assertEquals(67, g.boxSide());
        assertEquals(300763, g.boxCells());
    }

    @Test
    @DisplayName("每层格数之和 = 球内总格数")
    void layerSizesSumToTotal() {
        for (int level = 1; level <= 5; level++) {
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
    @DisplayName("包围盒按参数半径算，能装下球内全部格")
    void boxSides() {
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            assertEquals(BOX_SIDES[level - 1], g.boxSide());
            assertEquals(BOX_CELLS[level - 1], g.boxCells());
            assertTrue(g.boxCells() > g.totalBlocks(), "包围盒必须大于球内格数");
        }
    }

    @Test
    @DisplayName("★ 半径 32 时打包位宽自动扩到 7 位（参数半径 33 需要）")
    void packingBitsAutoGrow() {
        // 位宽是动态算的（ceil(log2(2P+1))），档位变高必须自动跟上，
        // 否则解包会静默错位 —— 这是加半径时最容易漏掉的一处。
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(5);
        assertEquals(33, g.parameterRadius());
        // 2*33 = 66 → 7 位（0..127）足够。
        assertTrue(g.boxCells() > 0);
        // 逐层偏移必须都能正确解包回球内坐标（位宽不够时这一步就会失败）。
        for (int layer = 0; layer < g.layerCount(); layer++) {
            for (int index = 0; index < g.layerSize(layer); index++) {
                int dx = g.offsetX(layer, index);
                int dy = g.offsetY(layer, index);
                int dz = g.offsetZ(layer, index);
                assertTrue(g.inside(dx, dy, dz),
                        "层 " + layer + " index " + index + " 解包出球外坐标 " + dx + "," + dy + "," + dz);
                assertEquals(layer,
                        (int) Math.floor(Math.sqrt(dx * dx + dy * dy + dz * dz)),
                        "解包点不在本层（位宽可能不足）");
            }
        }
    }

    @Test
    @DisplayName("偏移解包正确且都在球内、都在本层")
    void offsetsUnpack() {
        for (int level = 1; level <= 5; level++) {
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
        for (int level = 1; level <= 5; level++) {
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
        for (int level = 1; level <= 5; level++) {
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
        for (int level = 1; level <= 5; level++) {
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
    @DisplayName("同一半径返回同一实例（五档共享缓存）")
    void instancesAreCached() {
        for (int level = 1; level <= 5; level++) {
            assertSame(VoidSphereGeometry.ofLevel(level), VoidSphereGeometry.ofLevel(level));
            assertSame(VoidSphereGeometry.ofLevel(level),
                    VoidSphereGeometry.ofEffectiveRadius(RADII[level - 1]));
        }
    }

    @Test
    @DisplayName("非法半径响亮失败，不静默取整")
    void illegalRadiusThrows() {
        int[] bad = {0, 8, 17, 19, 30, 36, -4};
        for (int r : bad) {
            boolean thrown = false;
            try {
                VoidSphereGeometry.ofEffectiveRadius(r);
            } catch (IllegalArgumentException e) {
                thrown = true;
            }
            assertTrue(thrown, "半径 " + r + " 应抛异常");
        }
    }

    @Test
    @DisplayName("模块数量夹到 [1, 5]：0 颗按 1 颗算，超 5 按 5 算")
    void levelClamping() {
        assertEquals(16, VoidSphereGeometry.ofLevel(0).radius());
        assertEquals(16, VoidSphereGeometry.ofLevel(-3).radius());
        assertEquals(32, VoidSphereGeometry.ofLevel(5).radius());
        assertEquals(32, VoidSphereGeometry.ofLevel(99).radius());
        for (int level = 1; level <= 5; level++) {
            assertEquals(
                    VoidSphereGeometry.BASE_EFFECTIVE_RADIUS
                            + (level - 1) * VoidSphereGeometry.RADIUS_PER_LEVEL,
                    VoidSphereGeometry.ofLevel(level).radius());
        }
    }

    @Test
    @DisplayName("收回层序：从最外层递减到球心，覆盖所有层")
    void retractOrder() {
        for (int level = 1; level <= 5; level++) {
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
        for (int level = 1; level <= 5; level++) {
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
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            int p = g.parameterRadius();
            assertTrue(g.inBox(p, 0, 0));
            assertTrue(g.inBox(-p, 0, 0));
            assertFalse(g.inBox(p + 1, 0, 0));
        }
    }
}
