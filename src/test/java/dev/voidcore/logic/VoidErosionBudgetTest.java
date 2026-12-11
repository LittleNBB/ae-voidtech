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
 * <p>需求 ④（收回必须逐层可见地收敛）与 ⑥（内层快、外层慢）都落在这个类上。
 * 这里逐 tick 干跑，把「每 tick 至多做一层、且不超预算」这条不变式穷举验证。</p>
 */
class VoidErosionBudgetTest {

    @ParameterizedTest
    @CsvSource({
        "1, 21",
        "2, 32",
        "3, 47",
        "4, 67",
    })
    @DisplayName("★ 预算 2000 下四档总 tick：21/32/47/67")
    void totalTicksMatchData(int level, int expectedTicks) {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
        assertEquals(expectedTicks, VoidErosionBudget.totalTicks(
                g, VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK));
        assertEquals(expectedTicks, VoidErosionBudget.expanding(g).dryRunTicks(),
                "干跑结果必须与理论值一致");
    }

    @ParameterizedTest
    @CsvSource({"1", "2", "3", "4"})
    @DisplayName("★ 每 tick 至多推进一层：层号每次 advance 最多 +1")
    void atMostOneLayerPerTick(int level) {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        int previousLayer = cursor.layer();
        int guard = 0;
        while (!cursor.finished() && guard++ < 10_000) {
            int before = cursor.layer();
            int budget = cursor.budgetThisTick();
            assertTrue(budget > 0, "未完成时每 tick 预算应大于 0");
            assertTrue(budget <= VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK,
                    "预算不得超过 2000");
            cursor.advance(budget);
            int after = cursor.finished() ? -1 : cursor.layer();
            if (after >= 0 && before >= 0) {
                // 方案 §7.3.2 的不变式 I1 是「**至多**推进一层」：本层做完就收工，
                // 绝不跨层合并。注意「至多」不等于「恰好」—— 格数 > 预算的层
                // （层 13 起是 2366 格）必须跨 tick 续做，此时层号**不变**。
                assertTrue(after >= before,
                        "第 " + level + " 档：层号不能回退（" + before + "→" + after + "）");
                assertTrue(after - before <= 1,
                        "第 " + level + " 档：一次 advance 至多推进一层（" + before + "→" + after + "）");
            }
            previousLayer = after;
        }
        assertTrue(cursor.finished());
        assertTrue(previousLayer == -1 || previousLayer >= 0);
    }

    @ParameterizedTest
    @CsvSource({"1", "2", "3", "4"})
    @DisplayName("★ 内层永远 1 tick 做完（格数 ≤ 预算时该 tick 预算 = 整层格数）")
    void innerLayersFinishInOneTick(int level) {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        int guard = 0;
        while (!cursor.finished() && guard++ < 10_000) {
            int layer = cursor.layer();
            int size = g.layerSize(layer);
            if (size <= VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK) {
                assertEquals(size, cursor.budgetThisTick(),
                        "层 " + layer + "（" + size + " 格）应在一个 tick 内做完");
                cursor.advance(cursor.budgetThisTick());
                assertTrue(cursor.finished() || cursor.layer() > layer,
                        "层 " + layer + " 做完后应前进");
            } else {
                // 超预算的层：本 tick 只授予**剩余量与预算的较小值**（首 tick 通常是 2000，
                // 末 tick 是余数，例如 2366 格的层首 tick 2000、次 tick 366）。
                int remaining = cursor.remainingInLayer();
                int expected = Math.min(VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK, remaining);
                assertEquals(expected, cursor.budgetThisTick(),
                        "层 " + layer + "（" + size + " 格 > 预算）本 tick 授予应 = min(2000, 剩余 "
                                + remaining + ")");
                assertTrue(cursor.budgetThisTick() <= VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK);
                cursor.advance(cursor.budgetThisTick());
                if (expected < remaining) {
                    // 本层还没做完 → 必须跨 tick 续做，层号不变。
                    assertTrue(cursor.finished() || cursor.layer() == layer,
                            "超预算层还剩 " + (remaining - expected) + " 格时层号应保持不变");
                } else {
                    // 本 tick 正好把本层做完（预算 ≥ 剩余）→ 层号前进或整个阶段完成。
                    assertTrue(cursor.finished() || cursor.layer() != layer,
                            "末 tick 做完整层后层号应前进（层 " + layer + " 已完成）");
                }
            }
        }
    }

    @Test
    @DisplayName("扩张层序 0→最外层；收回层序最外层→0")
    void directions() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(2);
        VoidErosionBudget up = VoidErosionBudget.expanding(g);
        assertEquals(0, up.layer(), "扩张从球心开始");
        VoidErosionBudget down = VoidErosionBudget.retracting(g);
        assertEquals(g.layerCount() - 1, down.layer(), "收回从最外层开始");
    }

    @Test
    @DisplayName("收回的层内下标反向：从 size-1 递减（自上而下还原，避免砂砾崩塌）")
    void retractIndexStartsFromTop() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        VoidErosionBudget down = VoidErosionBudget.retracting(g);
        int size = down.currentLayerSize();
        assertEquals(size - 1, down.startIndex(),
                "收回必须从层内最后一个下标开始（反向遍历）");

        VoidErosionBudget up = VoidErosionBudget.expanding(g);
        assertEquals(0, up.startIndex(), "扩张从层内第 0 个开始");
    }

    @Test
    @DisplayName("★ 收回也必须逐层可见地收敛：不会一个 tick 吞掉所有层")
    void retractAlsoProgressesGradually() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(4);
        VoidErosionBudget down = VoidErosionBudget.retracting(g);
        // 第一 tick 之后，绝不能已经做完 —— 这正是需求④那个 bug 的反面。
        int firstBudget = down.budgetThisTick();
        down.advance(firstBudget);
        assertFalse(down.finished(), "收回第一 tick 之后不能已经全部完成");
        // 收回走完也要花与扩张相当的一批 tick（外层同样要摊平）。
        int ticks = down.dryRunTicks();
        assertTrue(ticks > g.layerCount(),
                "收回至少要走 " + g.layerCount() + " 个 tick（每 tick 至多一层），实际 " + ticks);
    }

    @Test
    @DisplayName("层内游标与剩余量随推进正确变化")
    void cursorBookkeeping() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        VoidErosionBudget cursor = VoidErosionBudget.expanding(g);
        // 层 0 只有 1 格
        assertEquals(1, cursor.currentLayerSize());
        assertEquals(1, cursor.remainingInLayer());
        cursor.advance(1);
        assertEquals(1, cursor.doneSteps());
        assertEquals(1, cursor.layer(), "做完层 0 后进入层 1");
        assertEquals(0, cursor.cursor(), "新层下标归零");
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
        cursor.dryRunTicks(); // 不影响自身
        int guard = 0;
        while (!cursor.finished() && guard++ < 10_000) {
            cursor.advance(cursor.budgetThisTick());
        }
        assertTrue(cursor.finished());
        assertEquals(-1, cursor.layer());
        assertEquals(0, cursor.budgetThisTick());
        assertEquals(-1, cursor.startIndex());
        // 已完成后继续推进是幂等的
        int done = cursor.doneSteps();
        cursor.advance(100);
        assertEquals(done, cursor.doneSteps());
    }

    @Test
    @DisplayName("预算小于层格数时必须跨 tick，且总 tick 与理论一致")
    void smallBudgetSpreads() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        int tinyBudget = 10;
        int expected = VoidErosionBudget.totalTicks(g, tinyBudget);
        VoidErosionBudget cursor = new VoidErosionBudget(g, tinyBudget, true);
        assertEquals(expected, cursor.dryRunTicks(),
                "预算 " + tinyBudget + " 下的总 tick 应与理论值一致");
        assertTrue(expected > g.layerCount(),
                "小预算下每层都要跨多 tick");
    }

    @Test
    @DisplayName("预算 0 或负数被夹到 1（每 tick 至少推进一格，不会死循环）")
    void budgetClampedToOne() {
        VoidSphereGeometry g = VoidSphereGeometry.ofLevel(1);
        for (int bad : new int[] {0, -1, -1000}) {
            VoidErosionBudget cursor = new VoidErosionBudget(g, bad, true);
            assertEquals(1, cursor.blocksPerTick());
        }
    }

    @Test
    @DisplayName("理论值与干跑值在多个预算下都一致")
    void theoryMatchesDryRun() {
        for (int level = 1; level <= 4; level++) {
            VoidSphereGeometry g = VoidSphereGeometry.ofLevel(level);
            for (int budget : new int[] {1, 50, 500, 2000, 5000, 100000}) {
                assertEquals(VoidErosionBudget.totalTicks(g, budget),
                        new VoidErosionBudget(g, budget, true).dryRunTicks(),
                        "第 " + level + " 档预算 " + budget + " 的理论/干跑不一致");
                assertEquals(VoidErosionBudget.totalTicks(g, budget),
                        new VoidErosionBudget(g, budget, false).dryRunTicks(),
                        "第 " + level + " 档预算 " + budget + " 收回方向不一致");
            }
        }
    }
}
