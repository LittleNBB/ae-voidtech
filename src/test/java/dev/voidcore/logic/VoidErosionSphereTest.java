package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link VoidErosionSphere} 的几何与节奏契约（纯 JDK，不碰 Minecraft）。
 *
 * <p>把规格里的硬数字钉死：直径 16 → 半径 8、每个整数半径一层、
 * <b>半径每 2 tick 加 1 格</b>、<b>半径 8 共 16 tick 完成</b>。
 * 任何一条被改动，这里先红，不必上机试。</p>
 */
class VoidErosionSphereTest {

    @Test
    @DisplayName("形状常量：半径 8、9 层、每 2 tick 一层、总计 16 tick")
    void shapeConstants() {
        assertEquals(8, VoidErosionSphere.RADIUS, "直径 16 格 → 半径 8 格");
        assertEquals(9, VoidErosionSphere.LAYER_COUNT, "半径 0..8 共 9 层");
        assertEquals(2, VoidErosionSphere.TICKS_PER_LAYER, "半径每 2 tick 增加 1 格");
        assertEquals(16, VoidErosionSphere.TOTAL_TICKS, "半径 8 → 8 × 2 = 16 tick 完成");
    }

    @Test
    @DisplayName("球心是第 0 层，球面（距离 8）仍是第 8 层")
    void shellIndexBoundaries() {
        assertEquals(0, VoidErosionSphere.shellIndex(0, 0, 0));

        for (int d = 1; d <= 7; d++) {
            assertEquals(d, VoidErosionSphere.shellIndex(d, 0, 0), "轴向距离 " + d);
            assertEquals(d, VoidErosionSphere.shellIndex(0, d, 0), "轴向距离 " + d);
            assertEquals(d, VoidErosionSphere.shellIndex(0, 0, d), "轴向距离 " + d);
        }

        assertEquals(8, VoidErosionSphere.shellIndex(8, 0, 0));
        assertEquals(8, VoidErosionSphere.shellIndex(0, -8, 0));
        assertTrue(VoidErosionSphere.inside(8, 0, 0), "球面上的点属于球内");
    }

    @Test
    @DisplayName("对角线：距离 4√2 ≈ 5.66 落在第 5 层；5,5,5 在球外")
    void shellIndexDiagonal() {
        assertEquals(5, VoidErosionSphere.shellIndex(4, 4, 0));
        assertEquals(8, VoidErosionSphere.shellIndex(5, 5, 5), "floor(8.66)=8，但已在球外");
        assertFalse(VoidErosionSphere.inside(5, 5, 5), "平方和 75 > 64，不在球内");
    }

    @Test
    @DisplayName("超出半径的点不属于球内")
    void outsideSphere() {
        assertFalse(VoidErosionSphere.inside(9, 0, 0));
        assertFalse(VoidErosionSphere.inside(0, 9, 0));
        assertFalse(VoidErosionSphere.inside(0, 0, -9));
        assertTrue(VoidErosionSphere.inside(0, 0, 0));
    }

    @Test
    @DisplayName("节奏：层 r 在 tick 2r 处理，半径 8 在 tick 16 完成")
    void layerSchedule() {
        // 每层的起始 tick 就是 2 * layer
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            assertEquals(2 * layer, VoidErosionSphere.layerStart(layer),
                    "第 " + layer + " 层应在 tick " + (2 * layer) + " 处理");
        }

        // 逐 tick 核对层号：偶数 tick 进入新层，奇数 tick 停留在同一层。
        assertEquals(0, VoidErosionSphere.layerAt(0));
        assertEquals(0, VoidErosionSphere.layerAt(1), "tick 1 仍停在第 0 层（半径还没加）");
        assertEquals(1, VoidErosionSphere.layerAt(2));
        assertEquals(1, VoidErosionSphere.layerAt(3));
        assertEquals(2, VoidErosionSphere.layerAt(4));
        assertEquals(8, VoidErosionSphere.layerAt(16), "tick 16 轮到第 8 层");

        // 16 tick 完成：15 tick 还没完成，16 tick 完成
        assertFalse(VoidErosionSphere.finishedAt(15), "15 tick 时最后一层还没做");
        assertTrue(VoidErosionSphere.finishedAt(16), "16 tick 完成");
        assertTrue(VoidErosionSphere.finishedAt(17));
        assertTrue(VoidErosionSphere.finishedAt(100));

        // 负 tick 不应崩溃或回绕
        assertEquals(0, VoidErosionSphere.layerAt(-5));
    }

    @Test
    @DisplayName("从内到外：层号随 tick 单调不减，且每一层都被经过")
    void layerProgressionIsMonotonic() {
        int previous = -1;
        boolean[] seen = new boolean[VoidErosionSphere.LAYER_COUNT];
        for (int tick = 0; tick <= VoidErosionSphere.TOTAL_TICKS; tick++) {
            int layer = VoidErosionSphere.layerAt(tick);
            assertTrue(layer >= previous, "tick " + tick + " 层号回退：" + previous + " → " + layer);
            seen[layer] = true;
            previous = layer;
        }
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            assertTrue(seen[layer], "第 " + layer + " 层从未被经过");
        }
    }

    @Test
    @DisplayName("半径 8 球的整数格数是 2109，逐层分布可核对")
    void blockCounts() {
        assertEquals(2109, VoidErosionSphere.TOTAL_BLOCKS);

        int sum = 0;
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            int size = VoidErosionSphere.layerSize(layer);
            assertTrue(size > 0, "第 " + layer + " 层不应为空");
            sum += size;
        }
        assertEquals(VoidErosionSphere.TOTAL_BLOCKS, sum, "逐层格数之和 = 球的总格数");

        // 逐层实测值（半径 8）：球心 1 格；第 1 层 = 6 轴向 + 12 棱 + 8 角 = 26。
        int[] expected = {1, 26, 66, 158, 234, 410, 470, 738, 6};
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            assertEquals(expected[layer], VoidErosionSphere.layerSize(layer),
                    "第 " + layer + " 层格数不符");
        }
        // 最大单 tick 处理量就是最大那一层（738）—— 这是规格选择的结果，记录在案。
        assertEquals(738, VoidErosionSphere.MAX_BLOCKS_PER_TICK);
    }

    @Test
    @DisplayName("sliceFor：整层只在它自己的那一 tick 处理，其余 tick 为 0")
    void sliceOnlyOnItsOwnTick() {
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            int start = VoidErosionSphere.layerStart(layer);
            assertEquals(VoidErosionSphere.layerSize(layer),
                    VoidErosionSphere.sliceFor(layer, start),
                    "第 " + layer + " 层应在 tick " + start + " 一次处理完");
            // 同层的下一个 tick（空转）不再处理
            assertEquals(0, VoidErosionSphere.sliceFor(layer, start + 1),
                    "第 " + layer + " 层在 tick " + (start + 1) + " 不应再处理");
            // 之前也不处理
            if (start > 0) {
                assertEquals(0, VoidErosionSphere.sliceFor(layer, start - 1));
            }
        }
    }

    @Test
    @DisplayName("sliceFor 越界参数返回 0")
    void sliceOutsideRangeIsZero() {
        assertEquals(0, VoidErosionSphere.sliceFor(-1, 0));
        assertEquals(0, VoidErosionSphere.sliceFor(VoidErosionSphere.LAYER_COUNT, 0));
        assertEquals(0, VoidErosionSphere.sliceFor(0, -1));
    }

    @Test
    @DisplayName("tick 0..16 内所有层的切片之和 = 球的总格数（每格恰好一次）")
    void allSlicesCoverWholeSphereExactly() {
        int processed = 0;
        // 注意边界是 <=：第 8 层在 tick 16 处理，那正是「16 tick 完成」的那一 tick。
        for (int tick = 0; tick <= VoidErosionSphere.TOTAL_TICKS; tick++) {
            int layer = VoidErosionSphere.layerAt(tick);
            processed += VoidErosionSphere.sliceFor(layer, tick);
        }
        assertEquals(VoidErosionSphere.TOTAL_BLOCKS, processed,
                "tick 0..16 内处理的格数必须等于球的总格数（不多不少）");
    }

    @Test
    @DisplayName("实心球格数：半径 0 是 1 格，半径 8 是 2109 格")
    void solidCount() {
        assertEquals(1, VoidErosionSphere.solidCount(0));
        assertEquals(7, VoidErosionSphere.solidCount(1), "球心 + 6 个轴向邻格 = 7");
        assertEquals(2109, VoidErosionSphere.solidCount(8));
        assertEquals(VoidErosionSphere.solidCount(8), VoidErosionSphere.solidCount(99), "超半径按半径算");
    }

    @Test
    @DisplayName("球壳偏移可正确解包回相对球心的坐标")
    void offsetsUnpackCorrectly() {
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            for (int index = 0; index < VoidErosionSphere.layerSize(layer); index++) {
                int dx = VoidErosionSphere.offsetX(layer, index);
                int dy = VoidErosionSphere.offsetY(layer, index);
                int dz = VoidErosionSphere.offsetZ(layer, index);

                assertTrue(dx >= -VoidErosionSphere.RADIUS && dx <= VoidErosionSphere.RADIUS,
                        "dx 越界：" + dx);
                assertTrue(VoidErosionSphere.inside(dx, dy, dz),
                        "解包出的点不在球内：" + dx + "," + dy + "," + dz);
                assertEquals(layer, VoidErosionSphere.shellIndex(dx, dy, dz),
                        "解包出的点不在本层：" + dx + "," + dy + "," + dz);
            }
        }
    }

    @Test
    @DisplayName("同一层的偏移互不重复（不会重复 convert 同一格）")
    void offsetsAreUniqueWithinLayer() {
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            Set<Long> seen = new HashSet<>();
            for (int index = 0; index < VoidErosionSphere.layerSize(layer); index++) {
                long key = (((long) VoidErosionSphere.offsetX(layer, index)) << 32)
                        ^ (((long) VoidErosionSphere.offsetY(layer, index)) << 16)
                        ^ VoidErosionSphere.offsetZ(layer, index);
                assertTrue(seen.add(key), "第 " + layer + " 层有重复偏移（index " + index + "）");
            }
        }
    }

    @Test
    @DisplayName("收回时间表：第 k 步处理层 8-k，每 2 tick 一步，共 9 步")
    void retractSchedule() {
        assertEquals(VoidErosionSphere.LAYER_COUNT, VoidErosionSphere.retractSteps());
        for (int step = 0; step < VoidErosionSphere.retractSteps(); step++) {
            assertEquals(VoidErosionSphere.RADIUS - step, VoidErosionSphere.retractLayerAt(step),
                    "收回第 " + step + " 步应是层 " + (VoidErosionSphere.RADIUS - step));
            assertEquals(2 * step, VoidErosionSphere.retractLayerStart(step),
                    "收回第 " + step + " 步应在第 " + (2 * step) + " tick 执行");
        }
        assertEquals(0, VoidErosionSphere.retractLayerAt(VoidErosionSphere.retractSteps() - 1),
                "最后一步必须收到球心");
        assertEquals(VoidErosionSphere.RADIUS, VoidErosionSphere.retractLayerAt(0),
                "第一步必须从最外层开始");
    }

    @Test
    @DisplayName("收回节奏与扩张节奏同频：都是每 2 tick 一层")
    void retractUsesSameCadence() {
        assertEquals(VoidErosionSphere.TICKS_PER_LAYER, 2, "节奏常量就是 2");
        for (int step = 0; step < VoidErosionSphere.retractSteps(); step++) {
            assertEquals(VoidErosionSphere.retractLayerStart(step),
                    step * VoidErosionSphere.TICKS_PER_LAYER);
        }
    }

    @Test
    @DisplayName("收回层序严格递减，且外→内覆盖全部 9 层")
    void retractOrderCoversAllLayers() {
        int previous = VoidErosionSphere.RADIUS + 1;
        Set<Integer> seen = new HashSet<>();
        for (int step = 0; step < VoidErosionSphere.retractSteps(); step++) {
            int layer = VoidErosionSphere.retractLayerAt(step);
            assertTrue(layer < previous, "层号必须严格递减");
            previous = layer;
            assertTrue(seen.add(layer), "层 " + layer + " 重复");
        }
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            assertTrue(seen.contains(layer), "层 " + layer + " 从未被收回");
        }
    }

    @Test
    @DisplayName("包围盒：边长 17、总格 4913，能容纳球内全部 2109 格")
    void boundingBox() {
        assertEquals(17, VoidErosionSphere.BOX_SIDE);
        assertEquals(4913, VoidErosionSphere.BOX_CELLS);
        assertTrue(VoidErosionSphere.BOX_CELLS > VoidErosionSphere.TOTAL_BLOCKS,
                "归属位图按包围盒分配，必须大于球内格数");
        assertEquals(VoidErosionSphere.TOTAL_BLOCKS, VoidErosionSphere.cellCount());
    }

    @Test
    @DisplayName("归属下标：球内格的下标都在 [0, BOX_CELLS)，边界格取到极值")
    void ownershipIndexRange() {
        assertEquals(0, VoidErosionSphere.ownershipIndex(-8, -8, -8), "最小角对应下标 0");
        assertEquals(VoidErosionSphere.BOX_CELLS - 1,
                VoidErosionSphere.ownershipIndex(8, 8, 8), "最大角对应最后一个下标");
        assertEquals(VoidErosionSphere.ownershipIndex(0, 0, 0),
                ((8 * VoidErosionSphere.BOX_SIDE) + 8) * VoidErosionSphere.BOX_SIDE + 8);
    }

    @Test
    @DisplayName("扁平视图：层号单调不减、首格是球心、总长等于球内格数")
    void flatViewOrdering() {
        int total = VoidErosionSphere.cellCount();
        assertEquals(0, VoidErosionSphere.cellLayer(0), "扁平顺序从层 0 开始");
        assertEquals(0, VoidErosionSphere.cellX(0));
        assertEquals(0, VoidErosionSphere.cellY(0));
        assertEquals(0, VoidErosionSphere.cellZ(0));

        int previous = 0;
        Set<Integer> distinct = new HashSet<>();
        for (int flat = 0; flat < total; flat++) {
            int layer = VoidErosionSphere.cellLayer(flat);
            assertTrue(layer >= previous, "层号回退于 flat=" + flat);
            previous = layer;
            assertTrue(distinct.add(VoidErosionSphere.ownershipIndex(
                    VoidErosionSphere.cellX(flat),
                    VoidErosionSphere.cellY(flat),
                    VoidErosionSphere.cellZ(flat))), "扁平视图里出现重复格：" + flat);
        }
        assertEquals(VoidErosionSphere.TOTAL_BLOCKS, distinct.size());
    }

    @Test
    @DisplayName("扁平视图与逐层偏移一一对应（同一批格、同样顺序）")
    void flatViewMatchesShellOffsets() {
        int flat = 0;
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            for (int index = 0; index < VoidErosionSphere.layerSize(layer); index++) {
                assertEquals(layer, VoidErosionSphere.cellLayer(flat));
                assertEquals(VoidErosionSphere.offsetX(layer, index), VoidErosionSphere.cellX(flat));
                assertEquals(VoidErosionSphere.offsetY(layer, index), VoidErosionSphere.cellY(flat));
                assertEquals(VoidErosionSphere.offsetZ(layer, index), VoidErosionSphere.cellZ(flat));
                flat++;
            }
        }
        assertEquals(VoidErosionSphere.TOTAL_BLOCKS, flat);
    }
}
