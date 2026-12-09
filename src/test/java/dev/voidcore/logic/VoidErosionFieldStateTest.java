package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link VoidErosionFieldState} 的<b>状态机契约</b>（纯 JDK，不碰 Minecraft）。
 *
 * <p>钉死四件事：</p>
 * <ol>
 *   <li>扩张节奏：半径每 2 tick 一层、16 tick 全部展开、<b>展开完成后不出队</b>；</li>
 *   <li>维持：每 tick 都要求付费（{@code needsPayment}），同一 gameTime 只要一次；</li>
 *   <li>收回：<b>外→内</b>逐层、每 2 tick 一步、最后一层收完才 FINISHED；</li>
 *   <li>归属：只标记自己转化的格，收回时能逐格核销。</li>
 * </ol>
 */
class VoidErosionFieldStateTest {

    private static final long START = 1_000L;

    /** 一个「每 tick 都能付」的假钱包。 */
    private static VoidErosionRules.Purse infinitePurse() {
        return new SimplePurse(true, 64);
    }

    @Test
    @DisplayName("初始状态是 EXPANDING，且已付过启动那一 tick")
    void initialState() {
        VoidErosionFieldState state = new VoidErosionFieldState(START);
        assertEquals(VoidErosionFieldState.Stage.EXPANDING, state.stage());
        assertEquals(START, state.startedAt());
        assertEquals(-1, state.reachedLayer(), "还没处理任何一层");
        assertFalse(state.finished());
        assertTrue(state.paying(), "扩张期就要付费");
    }

    @Test
    @DisplayName("扩张节奏：第 r 层在启动后第 2r tick，早一 tick 不算轮到")
    void expandSchedule() {
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            VoidErosionFieldState state = new VoidErosionFieldState(START);
            // 直接把游标推到该层（模拟前面各层已做完）
            for (int done = 0; done < layer; done++) {
                state.completeExpandLayer();
            }
            int start = VoidErosionSphere.layerStart(layer);
            if (start > 0) {
                // 早一 tick（含「启动之前」的负 elapsed）都不算轮到；负 elapsed 夹到 0。
                assertEquals(-1, state.pendingExpandLayer(START + start - 1),
                        "第 " + layer + " 层在 tick " + (start - 1) + " 还不到时候");
            }
            assertEquals(layer, state.pendingExpandLayer(START + start),
                    "第 " + layer + " 层应在 tick " + start + " 处理");
        }
    }

    @Test
    @DisplayName("启动之前的 gameTime 被夹到 0：不会因为时钟倒退就提前扩张")
    void negativeElapsedClampedToZero() {
        VoidErosionFieldState state = new VoidErosionFieldState(START);
        // 第 0 层在 elapsed 0 就该做，所以 START 当刻轮到它；
        // 传一个比 startedAt 更早的 gameTime 也只当 elapsed 0（而不是负数或崩溃）。
        assertEquals(0, state.pendingExpandLayer(START));
        assertEquals(0, state.pendingExpandLayer(START - 50), "负 elapsed 夹到 0，仍是第 0 层");

        state.completeExpandLayer();
        assertEquals(-1, state.pendingExpandLayer(START - 50), "第 1 层要等到 elapsed 2");
        assertEquals(1, state.pendingExpandLayer(START + 2));
    }

    @Test
    @DisplayName("16 tick 走完 9 层，最后一层完成后进入 MAINTAINING（不出队）")
    void expandEndsInMaintaining() {
        VoidErosionFieldState state = new VoidErosionFieldState(START);
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            long tick = START + VoidErosionSphere.layerStart(layer);
            assertEquals(layer, state.pendingExpandLayer(tick), "tick " + tick + " 该处理第 " + layer + " 层");
            boolean entered = state.completeExpandLayer();
            assertEquals(layer == VoidErosionSphere.LAYER_COUNT - 1, entered,
                    "只有最后一层完成才进入维持期");
        }
        assertEquals(VoidErosionFieldState.Stage.MAINTAINING, state.stage());
        assertFalse(state.finished(), "展开完成后不能从 ACTIVE 移除");
        assertEquals(VoidErosionSphere.RADIUS, state.reachedLayer(), "维持期半径保持 8");
        assertEquals(VoidErosionSphere.LAYER_COUNT, state.nextExpandLayer());
    }

    @Test
    @DisplayName("维持期不再扩张：pendingExpandLayer 恒为 -1")
    void noFurtherExpansionWhileMaintaining() {
        VoidErosionFieldState state = maintainingState();
        for (long tick = START; tick < START + 200; tick++) {
            assertEquals(-1, state.pendingExpandLayer(tick), "维持期不应再有扩张层");
        }
    }

    @Test
    @DisplayName("付费：扩张与维持的每个 gameTime 都要一次，同一 gameTime 只要一次")
    void paymentOncePerTick() {
        VoidErosionFieldState expanding = new VoidErosionFieldState(START);
        assertTrue(expanding.needsPayment(START), "启动 tick 之后的第一 tick 需要付费");
        expanding.markPaid(START);
        assertFalse(expanding.needsPayment(START), "同一 gameTime 不重复扣");
        assertTrue(expanding.needsPayment(START + 1), "下一 tick 必然再扣一颗");

        VoidErosionFieldState maintaining = maintainingState();
        assertTrue(maintaining.paying(), "维持期同样要付费");
        for (long tick = START; tick < START + 20; tick++) {
            assertTrue(maintaining.needsPayment(tick), "维持期 tick " + tick + " 应扣费");
            maintaining.markPaid(tick);
            assertFalse(maintaining.needsPayment(tick));
        }
    }

    @Test
    @DisplayName("收回不再付费：一进入 RETRACTING 就停止扣晶")
    void retractingDoesNotPay() {
        VoidErosionFieldState state = maintainingState();
        state.beginRetract(START + 100);
        assertFalse(state.paying(), "收回期不扣费");
        assertFalse(state.needsPayment(START + 101));
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, state.stage());
    }

    @Test
    @DisplayName("收回从最外层开始：第 0 步是层 8，第 8 步是球心")
    void retractStartsAtOutermost() {
        VoidErosionFieldState state = maintainingState();
        long retractAt = START + 100;
        state.beginRetract(retractAt);

        for (int step = 0; step < VoidErosionSphere.LAYER_COUNT; step++) {
            int expectedLayer = VoidErosionSphere.RADIUS - step;
            long tick = retractAt + VoidErosionSphere.retractLayerStart(step);
            if (step > 0) {
                // step 0 的窗口就是收回起始那一 tick，所以只有 step>0 才有「早一 tick」可测。
                assertEquals(-1, state.pendingRetractLayer(tick - 1),
                        "第 " + step + " 步在 tick " + (tick - 1) + " 还不到时候");
            }
            assertEquals(expectedLayer, state.pendingRetractLayer(tick),
                    "第 " + step + " 步应收回层 " + expectedLayer);
            state.completeRetractStep();
        }
        assertTrue(state.allRetractStepsDone(), "9 个 shell 都已处理过");
        // 九步走完时没有待还格（本例没转化任何格）→ 才允许收尾
        assertTrue(state.tryFinishRetract());
        assertEquals(VoidErosionFieldState.Stage.FINISHED, state.stage());
        assertTrue(state.finished(), "全部收回完成才出队");
    }

    @Test
    @DisplayName("★ 每个 shell 处理完就前进：失败格不阻塞内层（否则火把依赖内层支撑会死锁）")
    void retractStepsAlwaysAdvance() {
        VoidErosionFieldState state = maintainingState();
        state.beginRetract(START + 100);
        // 模拟「外层格还原失败、仍归自己」：归属位图里留一格不核销。
        state.markOwned(0, 0, 0);

        for (int step = 0; step < VoidErosionSphere.LAYER_COUNT; step++) {
            long tick = START + 100 + VoidErosionSphere.retractLayerStart(step);
            assertEquals(VoidErosionSphere.RADIUS - step, state.pendingRetractLayer(tick),
                    "第 " + step + " 步必须照常轮到层 " + (VoidErosionSphere.RADIUS - step)
                            + "（不能因为别的格还不了而卡住）");
            state.completeRetractStep();
        }
        assertTrue(state.allRetractStepsDone(), "九个 shell 全部处理过");
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, state.stage(),
                "还有待还格 → 必须留在 RETRACTING 重试，不能出队");
        assertFalse(state.tryFinishRetract(), "ownedCount > 0 时不允许收尾");

        // 那一格终于还上了 → 才收尾
        state.markRestored(0, 0, 0);
        assertTrue(state.tryFinishRetract());
        assertEquals(VoidErosionFieldState.Stage.FINISHED, state.stage());
    }

    @Test
    @DisplayName("九步走完后 pendingRetractLayer 恒为 -1，但领域仍是 RETRACTING")
    void noMoreStepsButStillRetracting() {
        VoidErosionFieldState state = maintainingState();
        state.beginRetract(START + 100);
        state.markOwned(1, 0, 0);
        for (int step = 0; step < VoidErosionSphere.LAYER_COUNT; step++) {
            state.completeRetractStep();
        }
        for (long tick = START + 100; tick < START + 200; tick++) {
            assertEquals(-1, state.pendingRetractLayer(tick), "没有更多 shell 可处理");
        }
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, state.stage());
        assertTrue(state.retracting(), "仍在收回期 → 抑制冻结依然生效，实体才能走出去");
        assertEquals(1, state.ownedCount());
    }

    @Test
    @DisplayName("tryFinishRetract 只在「九步走完 且 ownedCount==0」时为真")
    void tryFinishRequiresBothConditions() {
        // 条件一不满足：还有待还格
        VoidErosionFieldState busy = maintainingState();
        busy.beginRetract(START);
        for (int step = 0; step < VoidErosionSphere.LAYER_COUNT; step++) {
            busy.completeRetractStep();
        }
        busy.markOwned(2, 0, 0);
        assertFalse(busy.tryFinishRetract());

        // 条件二不满足：还有 shell 没处理
        VoidErosionFieldState early = maintainingState();
        early.beginRetract(START);
        early.completeRetractStep();
        assertFalse(early.tryFinishRetract(), "只走了一步，不能收尾");
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, early.stage());

        // 两者满足
        VoidErosionFieldState ready = maintainingState();
        ready.beginRetract(START);
        for (int step = 0; step < VoidErosionSphere.LAYER_COUNT; step++) {
            ready.completeRetractStep();
        }
        assertTrue(ready.tryFinishRetract());

        // 幂等：已完成后再调不报错、不改变状态
        assertFalse(ready.tryFinishRetract());
        assertEquals(VoidErosionFieldState.Stage.FINISHED, ready.stage());
    }

    @Test
    @DisplayName("收回层序严格递减且覆盖 8..0（外→内一层不漏）")
    void retractOrderIsOuterToInner() {
        VoidErosionFieldState state = maintainingState();
        state.beginRetract(START + 100);
        Set<Integer> seen = new HashSet<>();
        int previous = VoidErosionSphere.RADIUS + 1;
        for (int step = 0; step < VoidErosionSphere.retractSteps(); step++) {
            int layer = state.pendingRetractLayer(START + 100 + VoidErosionSphere.retractLayerStart(step));
            assertTrue(layer < previous, "层号必须严格递减：" + previous + " → " + layer);
            previous = layer;
            assertTrue(seen.add(layer), "层 " + layer + " 被收回两次");
            state.completeRetractStep();
        }
        for (int layer = 0; layer <= VoidErosionSphere.RADIUS; layer++) {
            assertTrue(seen.contains(layer), "层 " + layer + " 从未被收回");
        }
        assertEquals(VoidErosionSphere.LAYER_COUNT, seen.size());
    }

    @Test
    @DisplayName("收回不可重启：再按 R 保持原阶段、原起始 tick")
    void retractIsIdempotent() {
        VoidErosionFieldState state = maintainingState();
        assertTrue(state.beginRetract(START + 100));
        assertFalse(state.beginRetract(START + 150), "已在收回中，再按 R 不生效");
        assertEquals(START + 100, state.retractStartedAt(), "收回起始 tick 不被覆盖");
        assertEquals(0, state.nextRetractStep(), "收回进度不被重置");
    }

    @Test
    @DisplayName("扩张中也能收回（不必等展开完），且从最外层开始")
    void retractFromExpanding() {
        VoidErosionFieldState state = new VoidErosionFieldState(START);
        // 假设只做到了第 3 层（半径 3），收回仍然从层 8 起 —— 外层的格从未被转化，
        // 归属位图里没有它们，收回遍历到时会自然跳过（见 Pulse 侧 shouldSkipRestore）。
        state.completeExpandLayer();
        state.completeExpandLayer();
        state.completeExpandLayer();
        state.completeExpandLayer();
        assertEquals(4, state.nextExpandLayer(), "已做完 0..3 共 4 层");
        assertEquals(3, state.reachedLayer(), "最后做完的是层 3");

        assertTrue(state.beginRetract(START + 10));
        assertEquals(VoidErosionSphere.RADIUS,
                state.pendingRetractLayer(START + 10), "收回游标固定从层 8 起");
    }

    @Test
    @DisplayName("归属位图：只记自己转化的格，收回时逐格核销")
    void ownershipTracking() {
        VoidErosionFieldState state = new VoidErosionFieldState(START);
        assertFalse(state.owns(0, 0, 0));

        state.markOwned(0, 0, 0);
        state.markOwned(3, -2, 5);
        assertTrue(state.owns(0, 0, 0));
        assertTrue(state.owns(3, -2, 5));
        assertFalse(state.owns(1, 0, 0), "没转化的格不属于自己");
        assertEquals(2, state.ownedCount());
        assertEquals(2, state.converted());

        state.markRestored(0, 0, 0);
        assertFalse(state.owns(0, 0, 0), "还原后不再属于自己");
        assertEquals(1, state.ownedCount());
        assertEquals(1, state.restored());
        assertEquals(2, state.converted(), "converted 是累计值，不因还原减少");
    }

    @Test
    @DisplayName("归属下标在球内互不冲突（不会把两格记成同一格）")
    void ownershipIndexIsInjectiveInsideSphere() {
        Set<Integer> seen = new HashSet<>();
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            for (int index = 0; index < VoidErosionSphere.layerSize(layer); index++) {
                int idx = VoidErosionSphere.ownershipIndex(
                        VoidErosionSphere.offsetX(layer, index),
                        VoidErosionSphere.offsetY(layer, index),
                        VoidErosionSphere.offsetZ(layer, index));
                assertTrue(idx >= 0 && idx < VoidErosionSphere.BOX_CELLS, "归属下标越界：" + idx);
                assertTrue(seen.add(idx), "球内两格共用同一个归属下标");
            }
        }
        assertEquals(VoidErosionSphere.TOTAL_BLOCKS, seen.size());
    }

    @Test
    @DisplayName("presence 巡检游标：按扁平区间推进，末尾回到 0 重新一轮")
    void reconcileCursorWraps() {
        VoidErosionFieldState state = maintainingState();
        int budget = 200;
        int total = VoidErosionSphere.cellCount();

        int covered = 0;
        int previousTo = 0;
        while (covered < total) {
            VoidErosionFieldState.Slice slice = state.nextReconcileSlice(budget);
            assertEquals(previousTo, slice.from(), "切片必须首尾相接");
            assertTrue(slice.size() > 0 && slice.size() <= budget, "切片长度应在 1..budget");
            covered += slice.size();
            previousTo = slice.to();
            state.advanceReconcile(slice.to());
        }
        assertEquals(total, covered, "一轮巡检正好覆盖球内全部格");

        VoidErosionFieldState.Slice wrapped = state.nextReconcileSlice(budget);
        assertEquals(0, wrapped.from(), "一轮走完回到 0");
    }

    @Test
    @DisplayName("巡检切片下标都能解出球内坐标")
    void reconcileCoordinatesAreInsideSphere() {
        VoidErosionFieldState state = maintainingState();
        int total = VoidErosionSphere.cellCount();
        for (int flat = 0; flat < total; flat++) {
            int dx = VoidErosionSphere.cellX(flat);
            int dy = VoidErosionSphere.cellY(flat);
            int dz = VoidErosionSphere.cellZ(flat);
            assertTrue(VoidErosionSphere.inside(dx, dy, dz), "扁平下标 " + flat + " 解出球外坐标");
            assertEquals(VoidErosionSphere.shellIndex(dx, dy, dz), VoidErosionSphere.cellLayer(flat),
                    "扁平下标的层号与几何不符：" + flat);
        }
        // 扁平顺序必须是「层 0 → 层 8」，巡检才能按层次推进。
        int previous = 0;
        for (int flat = 0; flat < total; flat++) {
            int layer = VoidErosionSphere.cellLayer(flat);
            assertTrue(layer >= previous, "扁平顺序层号回退");
            previous = layer;
        }
        assertEquals(VoidErosionSphere.RADIUS, previous);
        assertNotNull(state);
    }

    /** 造一个已经完整展开、处于维持期的状态。 */
    private static VoidErosionFieldState maintainingState() {
        VoidErosionFieldState state = new VoidErosionFieldState(START);
        for (int layer = 0; layer < VoidErosionSphere.LAYER_COUNT; layer++) {
            state.completeExpandLayer();
        }
        assertEquals(VoidErosionFieldState.Stage.MAINTAINING, state.stage());
        return state;
    }

    /** 测试用最小钱包：与 Minecraft 无关，只关心「有几颗、够不够扣」。 */
    private static final class SimplePurse implements VoidErosionRules.Purse {

        private final boolean creative;
        private int crystals;

        private SimplePurse(boolean creative, int crystals) {
            this.creative = creative;
            this.crystals = crystals;
        }

        @Override
        public boolean creative() {
            return this.creative;
        }

        @Override
        public int slotCount() {
            return 1;
        }

        @Override
        public boolean isCrystal(int slot) {
            return true;
        }

        @Override
        public int count(int slot) {
            return this.crystals;
        }

        @Override
        public void consume(int slot, int amount) {
            this.crystals -= amount;
        }
    }
}
