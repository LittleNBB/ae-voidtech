package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link VoidErosionFieldState} 的<b>状态机契约</b>（纯 JDK，不碰 Minecraft）。
 *
 * <h2>2026-12 改造后的新契约</h2>
 *
 * <p>本类重写自旧版（旧版钉的是「每 2 tick 一层、16 tick 完成」的固定时间表）。
 * 新契约钉四件事：</p>
 * <ol>
 *   <li><b>游标语义</b>：扩张 0→外、收回 外→0，每 tick 至多一层（预算游标，不是绝对 tick）；</li>
 *   <li><b>付费</b>：扩张与维持每 tick 一颗，同一 gameTime 只要一次；</li>
 *   <li><b>★ 收回逐层（需求④回归）</b>：每次推进只让一层变化，
 *       {@code retractSweptFloor()} 随步数正确推进 —— 这是「收回瞬间消失」的反面证据；</li>
 *   <li><b>归属</b>：只标记自己转化的格，收回时能逐格核销。</li>
 * </ol>
 */
class VoidErosionFieldStateTest {

    private static final long START = 1_000L;

    /** 一个「每 tick 都能付」的假钱包。 */
    private static VoidErosionRules.Purse infinitePurse() {
        return new SimplePurse(true, 64);
    }

    /** 取第 1 档几何（有效半径 16）——测试默认用它，最小最快。 */
    private static VoidSphereGeometry level1() {
        return VoidSphereGeometry.ofLevel(1);
    }

    // =====================================================================
    // C1 初始游标
    // =====================================================================

    @Test
    @DisplayName("C1 初始状态：EXPANDING、扩张游标在层 0、层内下标 0")
    void initialState() {
        VoidSphereGeometry geometry = level1();
        VoidErosionFieldState state = new VoidErosionFieldState(geometry, START);
        assertEquals(VoidErosionFieldState.Stage.EXPANDING, state.stage());
        assertEquals(START, state.startedAt());
        assertEquals(0, state.currentExpandLayer(), "扩张从球心（层 0）开始");
        assertEquals(0, state.layerCursor(), "层内下标从 0 开始");
        assertEquals(-1, state.currentRetractLayer(), "尚未开始收回");
        assertFalse(state.finished());
        assertTrue(state.paying(), "扩张期就要付费");
        assertTrue(state.geometry() == geometry, "几何是唯一真相，必须原样持有");
    }

    // =====================================================================
    // C2 / C3 / C4 / C5：四条不变式
    // =====================================================================

    @ParameterizedTest
    @CsvSource({"1, 16", "2, 20", "3, 24", "4, 28"})
    @DisplayName("C2 I1 每 tick 至多推进一层（层号一次最多 +1，绝不跨层）")
    void atMostOneLayerPerTick(int level, int radius) {
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(level);
        assertEquals(radius, geometry.radius());
        VoidErosionFieldState state = new VoidErosionFieldState(geometry, START);
        int guard = 0;
        int previous = state.currentExpandLayer();
        while (state.stage() == VoidErosionFieldState.Stage.EXPANDING && guard++ < 1000) {
            int before = state.currentExpandLayer();
            int budget = state.expandBudget();
            assertTrue(budget > 0, "未完成时本 tick 必须授予预算");
            assertTrue(budget <= VoidErosionBudget.DEFAULT_BLOCKS_PER_TICK,
                    "预算不得超过 2000");
            // ★ I2：预算按「访问格数」计 —— 无论成功失败都按授予量推进。
            state.advanceExpand(budget);
            int after = state.stage() == VoidErosionFieldState.Stage.EXPANDING
                    ? state.currentExpandLayer() : -1;
            if (after >= 0 && before >= 0) {
                assertTrue(after >= before, "层号不能回退（" + before + "→" + after + "）");
                assertTrue(after - before <= 1,
                        "★ I1：一次推进至多一层（" + before + "→" + after + "）");
            }
            previous = after;
        }
        assertEquals(VoidErosionFieldState.Stage.MAINTAINING, state.stage(),
                "全部层展开完 → 进入维持期（不是出队）");
        assertEquals(-1, state.currentExpandLayer(), "已全部展开");
        assertTrue(previous >= 0 || geometry.layerCount() > 0);
    }

    @Test
    @DisplayName("C3 I2 预算按访问格计：层 0 只有 1 格，做完后本 tick 预算必须归零（不跨层）")
    void budgetResetsToZeroAfterLayerDone() {
        VoidErosionFieldState state = new VoidErosionFieldState(level1(), START);
        assertEquals(1, state.expandBudget(), "层 0 只有 1 格，授予 1 格");
        assertTrue(state.advanceExpand(1), "层 0 因此完成");
        // ★ I1：本 tick 到此为止 —— 即使还剩大量预算也绝不跨层。
        assertEquals(1, state.currentExpandLayer(), "下一 tick 才进层 1");
        int nextBudget = state.expandBudget();
        assertTrue(nextBudget > 1, "下一 tick 才有预算去处理层 1（" + nextBudget + " 格）");
        // 层 1 属「1~12 格」档 → 1 tick 做完，授予整层。
        assertEquals(level1().layerSize(1), nextBudget,
                "层 1（26 格）属 1 tick 档，应当整层一次授予");
    }

    @Test
    @DisplayName("C4 I3 内层快：层 0~12 一律 1 tick 做完（按层号分档，不看格数）")
    void innerLayersFinishInOneTick() {
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(level);
            int top = Math.min(VoidErosionBudget.FAST_LAYER_LIMIT, geometry.layerCount() - 1);
            for (int layer = 0; layer <= top; layer++) {
                int size = geometry.layerSize(layer);
                VoidErosionFieldState state = new VoidErosionFieldState(geometry, START);
                // 把游标推到该层（逐层全额推进）。
                for (int i = 0; i < layer; i++) {
                    state.advanceExpand(geometry.layerSize(i));
                }
                assertEquals(layer, state.currentExpandLayer(), "游标应停在第 " + layer + " 层");
                assertEquals(size, state.expandBudget(),
                        "第 " + level + " 档层 " + layer + "（" + size + " 格，属 1 tick 档）应授予整层");
                assertTrue(state.advanceExpand(size),
                        "第 " + level + " 档层 " + layer + " 必须在 1 次推进内做完");
            }
        }
    }

    @Test
    @DisplayName("C5 I4 外层摊平：层 13 起分 2~3 tick，不再一次做完")
    void outerLayerSpreadsOverTicks() {
        VoidSphereGeometry geometry = level1();
        // 层 13（2366 格）属 13~20 档 → 2 tick。
        assertEquals(2366, geometry.layerSize(13), "第 1 档层 13 是 2366 格");
        assertEquals(2, VoidErosionBudget.layerTicksFor(13), "层 13 应分 2 tick");
        VoidErosionFieldState state = new VoidErosionFieldState(geometry, START);
        for (int layer = 0; layer < 13; layer++) {
            state.advanceExpand(geometry.layerSize(layer));
        }
        assertEquals(13, state.currentExpandLayer());
        // 第 1 次：分档后的一半（ceil(2366/2) = 1183），层未完成
        int first = state.expandBudget();
        assertEquals(1183, first, "2366 格分 2 tick → 每 tick 1183 格");
        assertFalse(state.advanceExpand(first), "第一次做不完该层");
        assertEquals(13, state.currentExpandLayer(), "层号不变（跨 tick 续做）");
        // 第 2 次：剩余 1183 格，层完成
        assertEquals(1183, state.expandBudget(), "本 tick 授予剩余量");
        assertTrue(state.advanceExpand(1183), "第二次做完该层");
    }

    // =====================================================================
    // C6 estimatedTicks
    // =====================================================================

    @ParameterizedTest
    @CsvSource({"1, 21", "2, 29", "3, 41", "4, 53", "5, 65"})
    @DisplayName("C6 estimatedTicks：五档 21/29/41/53/65（每层 1~3 tick 分档）")
    void estimatedTicks(int level, int expected) {
        VoidErosionFieldState state = new VoidErosionFieldState(
                VoidSphereGeometry.ofLevel(level), START);
        assertEquals(expected, state.estimatedTicks(),
                "第 " + level + " 档完整展开的预计 tick 数");
    }

    // =====================================================================
    // C7 / C8：★ 收回逐层（需求④ 回归）
    // =====================================================================

    @Test
    @DisplayName("★ C7 收回逐层收敛：每次推进只让一层变化，绝不一步吞掉多层")
    void retractAdvancesOneLayerAtMost() {
        VoidSphereGeometry geometry = level1();
        VoidErosionFieldState state = maintaining(geometry);
        state.markOwned(0, 0, 0);
        assertTrue(state.beginRetract(START + 100));
        assertEquals(geometry.layerCount() - 1, state.currentRetractLayer(),
                "收回第一步是最外层（外→内）");

        int guard = 0;
        int previousLayer = state.currentRetractLayer();
        int previousSwept = state.retractSweptSteps();
        while (!state.allRetractStepsDone() && guard++ < 1000) {
            int before = state.currentRetractLayer();
            int budget = state.retractBudget();
            assertTrue(budget > 0, "收回期本 tick 必须授予预算");
            state.advanceRetract(budget);
            int after = state.allRetractStepsDone() ? -1 : state.currentRetractLayer();
            if (after >= 0 && before >= 0) {
                assertTrue(after <= before, "收回层号必须递减（" + before + "→" + after + "）");
                assertTrue(before - after <= 1,
                        "★ 收回一次至多一层（" + before + "→" + after + "）——"
                                + " 这正是「收回瞬间消失」的反面");
            }
            // 已扫层数只增不减，且跟着层推进。
            assertTrue(state.retractSweptSteps() >= previousSwept,
                    "已扫层数不能回退");
            previousSwept = state.retractSweptSteps();
            previousLayer = after;
        }
        assertTrue(state.allRetractStepsDone(), "所有层都扫过");
        assertTrue(previousLayer == -1 || previousLayer >= 0);
        // 还有一格 owned（我们没还）→ 不能出队
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, state.stage(),
                "还有待还格 → 必须留在 RETRACTING 重试");
        assertFalse(state.tryFinishRetract());
        state.markRestored(0, 0, 0);
        assertTrue(state.tryFinishRetract(), "核销那一格后才允许收尾");
        assertEquals(VoidErosionFieldState.Stage.FINISHED, state.stage());
    }

    @Test
    @DisplayName("★ C8 retractSweptFloor：0 步时是 layerCount（空区间）；走完 N 步后是 layerCount−N")
    void retractSweptFloorBoundaries() {
        VoidSphereGeometry geometry = level1();
        int layers = geometry.layerCount(); // 17
        assertEquals(17, layers);
        VoidErosionFieldState state = maintaining(geometry);
        state.beginRetract(START + 100);

        // 尚未推进：一层都没扫过 → 空区间。
        assertEquals(layers, state.retractSweptFloor(),
                "★ 一层都没扫过时 floor 必须是 layerCount（[17,16] 空区间，什么都不重试）");
        assertEquals(0, state.retractSweptSteps());

        // 推进层 16（3306 格，需 2 tick）
        state.advanceRetract(2000);
        assertEquals(0, state.retractSweptSteps(), "还没扫完一层");
        assertEquals(layers, state.retractSweptFloor(), "半层不算扫过");
        state.advanceRetract(1306);
        assertEquals(1, state.retractSweptSteps(), "层 16 扫完");
        assertEquals(16, state.retractSweptFloor(),
                "★ 扫过 1 层 → floor = 17−1 = 16（只覆盖最外层）");

        // 等到把层 15 也扫完（3074 格，需 2 tick：2000 + 1074）
        assertEquals(3074, geometry.layerSize(15), "层 15 是 3074 格");
        state.advanceRetract(2000);
        state.advanceRetract(1074);
        assertEquals(2, state.retractSweptSteps());
        assertEquals(15, state.retractSweptFloor(), "扫过 2 层 → floor = 15");

        // 全扫完 → floor = 0（整个区间都可重试，收尾补扫用）
        int guard = 0;
        while (!state.allRetractStepsDone() && guard++ < 1000) {
            state.advanceRetract(state.retractBudget());
        }
        assertTrue(state.allRetractStepsDone());
        assertEquals(0, state.retractSweptFloor(), "全扫完后整个区间都可重试");
    }

    @Test
    @DisplayName("★ C7b 未扫到的内层不得被重试（floor 必须随推进逐步下移）")
    void floorOnlyCoversSweptLayers() {
        VoidSphereGeometry geometry = level1();
        VoidErosionFieldState state = maintaining(geometry);
        state.beginRetract(START + 100);

        // 一开始什么都不允许重试 —— 这正是修复「瞬间消失」的关键。
        assertEquals(geometry.layerCount(), state.retractSweptFloor());
        assertTrue(state.retractSweptFloor() > geometry.layerCount() - 1,
                "起始时区间必须为空（还没扫过任何层）");

        // 每扫完一层，floor 才下移一格。
        for (int step = 0; step < 5; step++) {
            int layer = state.currentRetractLayer();
            int guard = 0;
            while (state.currentRetractLayer() == layer && guard++ < 100) {
                state.advanceRetract(state.retractBudget());
            }
            assertTrue(state.retractSweptSteps() > step,
                    "第 " + (step + 1) + " 层应被扫过");
            assertEquals(geometry.layerCount() - state.retractSweptSteps(),
                    state.retractSweptFloor(), "floor 必须等于 layerCount − 已扫层数");
        }
    }

    // =====================================================================
    // C9 失败格不阻塞
    // =====================================================================

    @Test
    @DisplayName("C9 失败格不阻塞层推进：owned 恒存，但层照常走完、tryFinish 恒 false")
    void failedCellDoesNotBlockProgress() {
        VoidSphereGeometry geometry = level1();
        VoidErosionFieldState state = maintaining(geometry);
        // 模拟「某一格还原失败、仍归自己」：归属位图里留一格不核销。
        state.markOwned(0, 0, 0);
        state.beginRetract(START + 100);

        int guard = 0;
        while (!state.allRetractStepsDone() && guard++ < 1000) {
            state.advanceRetract(state.retractBudget());
        }
        assertTrue(state.allRetractStepsDone(),
                "★ 九个（这里是 17 个）层必须全部走完 —— 不能因为某格还不了就卡住");
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, state.stage(),
                "仍有待还格 → 不得出队");
        assertFalse(state.tryFinishRetract());
        assertEquals(1, state.ownedCount());
        assertTrue(state.retracting(), "仍在收回 → 抑制冻结依然生效，实体才能走出去");
    }

    // =====================================================================
    // C10 付费 / 不可重启 / 巡检游标
    // =====================================================================

    @Test
    @DisplayName("C10a 付费：扩张与维持每 tick 一次，同一 gameTime 只要一次")
    void paymentOncePerTick() {
        VoidErosionFieldState expanding = new VoidErosionFieldState(level1(), START);
        assertTrue(expanding.needsPayment(START));
        expanding.markPaid(START);
        assertFalse(expanding.needsPayment(START), "同一 gameTime 不重复扣");
        assertTrue(expanding.needsPayment(START + 1), "下一 tick 必然再扣一颗");

        VoidErosionFieldState maintaining = maintaining(level1());
        assertTrue(maintaining.paying(), "维持期同样要付费");
        for (long tick = START; tick < START + 20; tick++) {
            assertTrue(maintaining.needsPayment(tick), "维持期 tick " + tick + " 应扣费");
            maintaining.markPaid(tick);
            assertFalse(maintaining.needsPayment(tick));
        }
    }

    @Test
    @DisplayName("C10b 收回不再付费：一进入 RETRACTING 就停止扣晶")
    void retractingDoesNotPay() {
        VoidErosionFieldState state = maintaining(level1());
        state.beginRetract(START + 100);
        assertFalse(state.paying(), "收回期不扣费");
        assertFalse(state.needsPayment(START + 101));
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, state.stage());
    }

    @Test
    @DisplayName("C10c 收回不可重启：再按 R 保持原阶段、原起始 tick、原进度")
    void retractIsIdempotent() {
        VoidErosionFieldState state = maintaining(level1());
        assertTrue(state.beginRetract(START + 100));
        state.advanceRetract(2000);
        int swept = state.retractSweptSteps();
        assertFalse(state.beginRetract(START + 150), "已在收回中，再按 R 不生效");
        assertEquals(START + 100, state.retractStartedAt(), "收回起始 tick 不被覆盖");
        assertEquals(swept, state.retractSweptSteps(), "收回进度不被重置");
    }

    @Test
    @DisplayName("C10d 扩张中也能收回（不必等展开完），且从最外层开始")
    void retractFromExpanding() {
        VoidSphereGeometry geometry = level1();
        VoidErosionFieldState state = new VoidErosionFieldState(geometry, START);
        // 只做到层 3
        for (int i = 0; i <= 3; i++) {
            state.advanceExpand(geometry.layerSize(i));
        }
        assertEquals(4, state.currentExpandLayer(), "已做完 0..3 共 4 层");
        assertTrue(state.beginRetract(START + 10));
        assertEquals(geometry.layerCount() - 1, state.currentRetractLayer(),
                "收回游标固定从最外层起（外层那些格从未转化，遍历时会自然跳过）");
    }

    @Test
    @DisplayName("C10e presence 巡检游标：按扁平区间推进，末尾回到 0 重新一轮")
    void reconcileCursorWraps() {
        VoidSphereGeometry geometry = level1();
        VoidErosionFieldState state = maintaining(geometry);
        int budget = geometry.reconcileBudget();
        int total = geometry.cellCount();

        int covered = 0;
        int previousTo = 0;
        int guard = 0;
        while (covered < total && guard++ < 10_000) {
            VoidErosionFieldState.Slice slice = state.nextReconcileSlice(budget);
            assertEquals(previousTo, slice.from(), "切片必须首尾相接");
            assertTrue(slice.size() > 0 && slice.size() <= budget, "切片长度应在 1..budget");
            covered += slice.size();
            previousTo = slice.to();
            state.advanceReconcile(slice.to());
        }
        assertEquals(total, covered, "一轮巡检正好覆盖球内全部格");
        assertEquals(0, state.nextReconcileSlice(budget).from(), "一轮走完回到 0");
    }

    @Test
    @DisplayName("巡检预算随半径缩放：一轮恒约 128 tick（与半径无关，五档全成立）")
    void reconcileBudgetScalesWithRadius() {
        // 公式 clamp(ceil(totalBlocks / 128), 192, 2048)：
        //   20377/128 = 160  → 夹到下限 192（小半径一轮略快于 128 tick）
        //   38641/128 = 302
        //   65117/128 = 509
        //  101769/128 = 796
        //  150165/128 = 1174 → 半径 32 需要超过旧的 1024 上限（已提到 2048）
        int[] expected = {192, 302, 509, 796, 1174};
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(level);
            int budget = geometry.reconcileBudget();
            assertEquals(expected[level - 1], budget, "第 " + level + " 档巡检预算");
            // 真正的契约是「一轮约 128 tick」，不需要逐个预算数字都精确。
            int ticks = (geometry.cellCount() + budget - 1) / budget;
            assertTrue(ticks >= 106 && ticks <= 130,
                    "第 " + level + " 档一轮巡检 " + ticks + " tick，应在 ~128 附近");
        }
    }

    // =====================================================================
    // 归属位图
    // =====================================================================

    @Test
    @DisplayName("归属位图：只记自己转化的格，收回时逐格核销")
    void ownershipTracking() {
        VoidErosionFieldState state = new VoidErosionFieldState(level1(), START);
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

        // 出盒坐标：不记归属、也不报错（ownershipIndex 返回 -1）。
        state.markOwned(999, 999, 999);
        assertFalse(state.owns(999, 999, 999));
    }

    @Test
    @DisplayName("归属下标在球内互不冲突（不会把两格记成同一格）")
    void ownershipIndexIsInjective() {
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(level);
            Set<Integer> seen = new HashSet<>();
            for (int layer = 0; layer < geometry.layerCount(); layer++) {
                for (int index = 0; index < geometry.layerSize(layer); index++) {
                    int idx = geometry.ownershipIndex(
                            geometry.offsetX(layer, index),
                            geometry.offsetY(layer, index),
                            geometry.offsetZ(layer, index));
                    assertTrue(idx >= 0 && idx < geometry.boxCells(), "归属下标越界：" + idx);
                    assertTrue(seen.add(idx), "球内两格共用同一个归属下标");
                }
            }
            assertEquals(geometry.totalBlocks(), seen.size());
        }
    }

    @Test
    @DisplayName("★ 归属位图容量按参数半径分配（能覆盖到外层格，不会越界）")
    void ownershipBitmapCoversFullBox() {
        for (int level = 1; level <= 5; level++) {
            VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(level);
            int p = geometry.parameterRadius();
            // 包围盒的角点必须能被寻址（实心度快照用它，邻域读取会碰到边界格）。
            assertTrue(geometry.ownershipIndex(-p, -p, -p) >= 0);
            assertTrue(geometry.ownershipIndex(p, p, p) == geometry.boxCells() - 1);
            assertEquals(-1, geometry.ownershipIndex(p + 1, 0, 0), "出盒必须返回 -1");
        }
    }

    @Test
    @DisplayName("resetBudget 在「每领域独立 2000」口径下是幂等空操作（预留接口）")
    void resetBudgetIsReserved() {
        VoidErosionFieldState state = new VoidErosionFieldState(level1(), START);
        int before = state.expandBudget();
        state.resetBudget(10);
        assertEquals(before, state.expandBudget(),
                "现口径下预算由游标自维护：resetBudget 不得改变它（否则「每领域独立」会走样）");
    }

    @Test
    @DisplayName("forceFinish 直接把状态收尾（停服/异常兜底）")
    void forceFinishMarksFinished() {
        VoidErosionFieldState state = new VoidErosionFieldState(level1(), START);
        state.markOwned(0, 0, 0);
        state.forceFinish();
        assertTrue(state.finished());
        assertFalse(state.paying(), "收尾后不再付费");
    }

    @Test
    @DisplayName("toString 可用（诊断日志路径不会 NPE）")
    void toStringIsSafe() {
        VoidErosionFieldState state = new VoidErosionFieldState(level1(), START);
        assertNotNull(state.toString());
        assertTrue(state.toString().contains("EXPANDING"));
    }

    // =====================================================================
    // 辅助
    // =====================================================================

    /** 造一个已经完整展开、处于维持期的状态。 */
    private static VoidErosionFieldState maintaining(VoidSphereGeometry geometry) {
        VoidErosionFieldState state = new VoidErosionFieldState(geometry, START);
        int guard = 0;
        while (state.stage() == VoidErosionFieldState.Stage.EXPANDING && guard++ < 1000) {
            state.advanceExpand(state.expandBudget());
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

