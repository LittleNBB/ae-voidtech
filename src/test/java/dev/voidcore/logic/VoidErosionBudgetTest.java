package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link VoidErosionBudget} 的游标契约（纯 JDK）。
 *
 * <p>需求 ④（收回必须逐层可见地收敛）与 ⑥（按范围分档：1~12格=1tick、
 * 13~20格=2tick、21格+=3tick）都落在这个类上。这里逐 tick 干跑，
 * 把「每 tick 至多做一层、且按层号定档」这条不变式钉死。</p>
 */
class VoidErosionBudgetTest {

    @ParameterizedTest
    @CsvSource({
        "0, 1",     // 层 0（球心 1 格）→ 1 tick
        "12, 1",    // 上界
        "13, 2",    // 刚跨过
        "20, 2",    // 上界
        "21, 3",    // 刚跨过
        "32, 3",    // 最高层
    })
    @DisplayName("★ 按层号分档：1~12 → 1 tick，13~20 → 2 tick，21+ → 3 tick")
    void layerTicksByLayerIndex(int layer, int expectedTicks) {
        assertEquals(expectedTicks, VoidErosionBudget.layerTicksFor(layer),
                "层 " + layer + " 应分 " + expectedTicks + " tick");
    }

    @Test
    @DisplayName("★ 五档半径的总 tick：21/29/41/53/65（每 tick 预算 4500）")
    void totalTicksPerLevel() {
        int[] expected = {21, 29, 41, 53, 65};
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            assertEquals(expected[level - 1], VoidErosionBudget.expanding(g).dryRunTicks(),
                    "第 " + level + " 档（半径 " + g.radius() + "）的总 tick");
        }
    }

    @Test
    @DisplayName("★ 半径 32：内层 1 tick、中层 2 tick、外层 3 tick，总 65 tick = 3.25 秒")
    void radius32Timing() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(5);
        assertEquals(32, g.radius());
        assertEquals(33, g.layerCount());
        int ticks = VoidErosionBudget.expanding(g).dryRunTicks();
        assertEquals(65, ticks, "13 + 16 + 36 = 65");
        // 换算成秒（20 tps）
        assertEquals(3.25F, ticks / 20.0F, 0.01F, "约 3.25 秒");
    }

    @ParameterizedTest
    @CsvSource({"1", "2", "3", "4", "5"})
    @DisplayName("★ 每 tick 至多推进一层：层号一次 advance 最多 +1")
    void atMostOneLayerPerTick(int level) {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        int guard = 0;
        while (!cursor.finished() && guard++ < 100_000) {
            int before = cursor.layer();
            int budget = cursor.budgetThisTick();
            assertTrue(budget > 0, "未完成时每 tick 预算应大于 0");
            cursor.advance(budget);
            int after = cursor.finished() ? -1 : cursor.layer();
            if (after >= 0 && before >= 0) {
                // 一层做完才前进一步；超预算的层会跨 tick，层号不变。
                assertTrue(after == before || after == before + 1,
                        "第 " + level + " 档：层号一次只能前进一层（" + before + "→" + after + "）");
            }
        }
        assertTrue(cursor.finished());
    }

    @ParameterizedTest
    @CsvSource({"1", "2", "3", "4", "5"})
    @DisplayName("★ 内层（层 0~12）每层恰好 1 tick 做完")
    void fastLayersFinishInOneTick(int level) {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        int guard = 0;
        while (!cursor.finished() && guard++ < 100_000) {
            int layer = cursor.layer();
            if (layer > VoidErosionBudget.FAST_LAYER_LIMIT) {
                break;
            }
            int size = g.layerSize(layer);
            assertEquals(size, cursor.budgetThisTick(),
                    "层 " + layer + "（" + size + " 格）应在一个 tick 内做完");
            cursor.advance(cursor.budgetThisTick());
        }
    }

    @Test
    @DisplayName("扩层方向：扩张从球心开始，收回从最外层开始")
    void directions() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(2);
        assertEquals(0, VoidErosionBudget.expanding(g).layer(), "扩张从球心开始");
        assertEquals(g.layerCount() - 1, VoidErosionBudget.retracting(g).layer(),
                "收回从最外层开始");
    }

    @Test
    @DisplayName("收回的层内下标反向：从末尾递减（自上而下还原，避免砂砾崩塌）")
    void retractIndexStartsFromTop() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        VoidErosionBudget down = VoidErosionBudget.retracting(g);
        assertEquals(down.currentLayerSize() - 1, down.startIndex(),
                "收回必须从层内最后一个下标开始（反向遍历）");
        assertEquals(0, VoidErosionBudget.expanding(g).startIndex(),
                "扩张从层内第 0 个开始");
    }

    @Test
    @DisplayName("★ 收回也逐层可见地收敛：不会一个 tick 吞掉所有层")
    void retractAlsoProgressesGradually() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(5);
        VoidErosionBudget down = VoidErosionBudget.retracting(g);
        down.advance(down.budgetThisTick());
        assertFalse(down.finished(), "收回第一 tick 之后不能已经全部完成");
        int ticks = VoidErosionBudget.retracting(g).dryRunTicks();
        assertTrue(ticks >= g.layerCount(),
                "收回至少要走 " + g.layerCount() + " 个 tick（每 tick 至多一层），实际 " + ticks);
    }

    @Test
    @DisplayName("层内游标与剩余量随推进正确变化")
    void cursorBookkeeping() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        assertEquals(1, cursor.currentLayerSize(), "层 0 只有 1 格");
        assertEquals(1, cursor.remainingInLayer());
        cursor.advance(1);
        assertEquals(1, cursor.doneSteps());
        assertEquals(1, cursor.layer(), "做完层 0 后进入层 1");
        assertEquals(g.layerSize(1), cursor.currentLayerSize());
    }

    @Test
    @DisplayName("advance 传入超出剩余量会被夹住（不会跳过整层）")
    void advanceClampsOvershoot() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        cursor.advance(999_999);
        assertEquals(1, cursor.doneSteps(), "越界推进只能做完当前这一层，不能一路到底");
        assertFalse(cursor.finished());
    }

    @Test
    @DisplayName("全部做完后 finished 为真、layer 为 -1、预算为 0")
    void finishedState() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        int guard = 0;
        while (!cursor.finished() && guard++ < 100_000) {
            cursor.advance(cursor.budgetThisTick());
        }
        assertTrue(cursor.finished());
        assertEquals(-1, cursor.layer());
        assertEquals(0, cursor.budgetThisTick());
        assertEquals(-1, cursor.startIndex());
        int done = cursor.doneSteps();
        cursor.advance(100);
        assertEquals(done, cursor.doneSteps(), "已完成后推进是幂等的");
    }

    @Test
    @DisplayName("预算 0 或负数被夹到 1（每 tick 至少推进一格，不会死循环）")
    void budgetClampedToOne() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        for (int bad : new int[] {0, -1, -1000}) {
            assertEquals(1, new VoidErosionBudget(g, bad, true).blocksPerTick());
        }
    }

    @Test
    @DisplayName("★ 预算不足以支撑 3 tick 时，层会自动变慢（性能保护优先）")
    void tinyBudgetSlowsLayers() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(5);
        // 预算 100：半径 32 最外层 13106 格，3 tick 根本装不下，必须自动变慢。
        VoidErosionBudget slow = new VoidErosionBudget(g, 100, true);
        int ticks = slow.dryRunTicks();
        int minPossible = (int) Math.ceil((double) g.totalBlocks() / 100);
        assertTrue(ticks >= minPossible,
                "总 tick " + ticks + " 不应少于物理下限 " + minPossible);
        // 且必须远比默认预算慢
        assertTrue(ticks > VoidErosionBudget.expanding(g).dryRunTicks(),
                "小预算必须比默认预算慢");
    }

    @Test
    @DisplayName("默认预算 4500 足以让半径 32 的 3 tick 规则严格成立")
    void defaultBudgetSupportsThreeTicks() {
        assertEquals(4500, VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK);
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(5);
        // 最外层 13106 格 ÷ 3 tick ≈ 4369 格/tick，必须 ≤ 4500。
        int outerLayer = g.layerCount() - 1;
        int perTick = (g.layerSize(outerLayer) + 2) / 3;
        assertTrue(perTick <= VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK,
                "最外层每 tick 需 " + perTick + " 格，不能超过预算 "
                        + VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK);
    }
}
