package dev.voidcore.upgrade.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 守护自动研究的<b>候选排序</b>与<b>暂停语义</b>（裁决 2026-12-04）。
 *
 * <h2>排序为什么必须被测</h2>
 * <p>{@code validNodes()} 的顺序来自资源加载（{@code Maps.newTreeMap()} → ResourceLocation
 * 字典序），也就是纯字母序。若不排序，队列顺序（= 执行顺序）就是
 * 「按节点名字首字母」—— {@code ae_extract} 会排在 {@code thr_2} 前面，
 * 与「先打基础再往上」完全相反。</p>
 *
 * <p>而排序规则本身是纯算术，可以在这里穷举。</p>
 *
 * <h2>暂停为什么必须被测</h2>
 * <p>它是「清空后 1 秒被重新填满」这个真实问题的修复。而修复的关键不在
 * 暂停标志本身，而在<b>它不被别的概念吞掉</b>：
 * {@code playerRejected}（拒绝单个节点）与「队列为空」都不能表达它。</p>
 */
class AutoResearchOrderTest {

    // =====================================================================================
    // A. 排序：时代 → 层级 → id
    // =====================================================================================

    @Nested
    @DisplayName("A. 候选排序：时代 → 层级 → id 字典序兜底")
    class Ordering {

        @Test
        @DisplayName("★ 时代升序优先于一切：era=1 的必须排在 era=2 之前")
        void eraFirst() {
            // 故意让 era=2 的 id 字典序更小 —— 若实现按 id 排，这条会失败
            List<AutoResearch.Candidate> input = List.of(
                    new AutoResearch.Candidate("aaa_late", 2, 1),
                    new AutoResearch.Candidate("zzz_early", 1, 9));

            List<String> order = ids(AutoResearch.order(input));

            assertEquals(List.of("zzz_early", "aaa_late"), order,
                    "era 必须优先于 id 字典序");
        }

        @Test
        @DisplayName("★ 同代内层级升序：layer 小的先")
        void layerSecond() {
            List<AutoResearch.Candidate> input = List.of(
                    new AutoResearch.Candidate("zzz_layer9", 1, 9),
                    new AutoResearch.Candidate("aaa_layer1", 1, 1));

            List<String> order = ids(AutoResearch.order(input));

            assertEquals(List.of("aaa_layer1", "zzz_layer9"), order,
                    "同代内 layer 必须优先于 id 字典序");
        }

        @Test
        @DisplayName("★ 同代同层才用 id 兜底（只为确定性，不是游戏规则）")
        void idIsLastResort() {
            List<AutoResearch.Candidate> input = List.of(
                    new AutoResearch.Candidate("zzz", 1, 2),
                    new AutoResearch.Candidate("aaa", 1, 2),
                    new AutoResearch.Candidate("mmm", 1, 2));

            List<String> order = ids(AutoResearch.order(input));

            assertEquals(List.of("aaa", "mmm", "zzz"), order);
        }

        @Test
        @DisplayName("★ 最坏情况：完全乱序的输入被整理成 era → layer → id")
        void fullyMixed() {
            List<AutoResearch.Candidate> input = List.of(
                    new AutoResearch.Candidate("e2l1_b", 2, 1),
                    new AutoResearch.Candidate("e1l3_a", 1, 3),
                    new AutoResearch.Candidate("e1l1_b", 1, 1),
                    new AutoResearch.Candidate("e1l1_a", 1, 1),
                    new AutoResearch.Candidate("e2l1_a", 2, 1),
                    new AutoResearch.Candidate("e1l3_c", 1, 3));

            List<String> order = ids(AutoResearch.order(input));

            assertEquals(List.of(
                    "e1l1_a", "e1l1_b",     // era1 layer1，按 id
                    "e1l3_a", "e1l3_c",     // era1 layer3，按 id
                    "e2l1_a", "e2l1_b"),    // era2 layer1，按 id
                    order);
        }

        @Test
        @DisplayName("★ 排序必须确定：同一输入两次得到完全相同的结果")
        void deterministic() {
            List<AutoResearch.Candidate> input = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                input.add(new AutoResearch.Candidate("n" + (i % 4), i % 3, i % 5));
            }

            assertEquals(ids(AutoResearch.order(input)), ids(AutoResearch.order(input)),
                    "排序不确定会让队列每轮心跳都变序，玩家看到的是「队列在自己跳动」");
        }

        @Test
        @DisplayName("★ 排序不丢失也不新增元素")
        void noLossNoDuplication() {
            List<AutoResearch.Candidate> input = List.of(
                    new AutoResearch.Candidate("c", 1, 1),
                    new AutoResearch.Candidate("a", 2, 2),
                    new AutoResearch.Candidate("b", 1, 3));

            List<AutoResearch.Candidate> sorted = AutoResearch.order(input);

            assertEquals(input.size(), sorted.size());
            assertTrue(sorted.containsAll(input), "排序不该改变元素集合");
        }

        @Test
        @DisplayName("era 为 0（root）排在最前")
        void eraZeroFirst() {
            List<AutoResearch.Candidate> input = List.of(
                    new AutoResearch.Candidate("aaa_era1", 1, 0),
                    new AutoResearch.Candidate("zzz_root", 0, 0));

            assertEquals(List.of("zzz_root", "aaa_era1"), ids(AutoResearch.order(input)));
        }

        @Test
        @DisplayName("空输入 / null 返回空列表（不抛异常）")
        void emptyAndNull() {
            assertTrue(AutoResearch.order(List.of()).isEmpty());
            assertTrue(AutoResearch.order(null).isEmpty());
        }
    }

    // =====================================================================================
    // B. 暂停语义
    // =====================================================================================

    @Nested
    @DisplayName("B. 自动研究暂停：与拒绝名单、队列为空是三个独立概念")
    class PauseSemantics {

        @Test
        @DisplayName("新建队列默认不暂停")
        void defaultNotPaused() {
            assertFalse(new UpgradeQueue().isAutoResearchPaused());
        }

        @Test
        @DisplayName("★ clearByPlayer 清空并暂停")
        void clearByPlayerPauses() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);

            int removed = queue.clearByPlayer();

            assertEquals(2, removed);
            assertTrue(queue.isEmpty());
            assertTrue(queue.isAutoResearchPaused(),
                    "不暂停的话 20 tick 后队列会被原样填满，玩家的清空操作等于没做");
        }

        @Test
        @DisplayName("★ clear()（非玩家路径）不暂停")
        void plainClearDoesNotPause() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);

            queue.clear();

            assertTrue(queue.isEmpty());
            assertFalse(queue.isAutoResearchPaused(),
                    "核心被拆等非玩家路径不该替玩家表达「我不想自动了」");
        }

        @Test
        @DisplayName("★ 清空<b>不</b>写拒绝名单（两者语义不同）")
        void clearDoesNotWriteRejected() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);

            queue.clearByPlayer();

            assertTrue(queue.playerRejected().isEmpty(),
                    "清空是「这一批不要了」，不是「这两个节点永久拒绝」");
        }

        @Test
        @DisplayName("★ 暂停不影响手动入队")
        void pauseDoesNotBlockManualAdd() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.setAutoResearchPaused(true);

            assertTrue(queue.addByPlayer("manual", null, null),
                    "暂停只挡自动填充；玩家自己排项必须仍然有效");
            assertEquals(1, queue.size());
        }

        @Test
        @DisplayName("★ 暂停状态与「队列为空」可同时/分别成立（互不替代）")
        void pauseIndependentOfEmpty() {
            UpgradeQueue queue = new UpgradeQueue();

            // 空但未暂停
            assertTrue(queue.isEmpty());
            assertFalse(queue.isAutoResearchPaused());

            // 非空但暂停
            queue.add("a", null, null);
            queue.setAutoResearchPaused(true);
            assertFalse(queue.isEmpty());
            assertTrue(queue.isAutoResearchPaused());
        }

        @Test
        @DisplayName("setAutoResearchPaused 幂等：重复设置同一值返回 false")
        void setIdempotent() {
            UpgradeQueue queue = new UpgradeQueue();

            assertTrue(queue.setAutoResearchPaused(true), "首次设置应报告改变了");
            assertFalse(queue.setAutoResearchPaused(true), "重复设置同一值应返回 false");
            assertTrue(queue.isAutoResearchPaused());

            assertTrue(queue.setAutoResearchPaused(false));
            assertFalse(queue.isAutoResearchPaused());
        }
    }

    // =====================================================================================
    // C. 暂停状态的存档往返
    // =====================================================================================

    @Nested
    @DisplayName("C. 暂停状态必须持久化（重启后继续暂停）")
    class Persistence {

        @Test
        @DisplayName("★ 暂停状态存盘往返")
        void pausedSurvivesRoundTrip() {
            UpgradeQueue source = new UpgradeQueue();
            source.add("a", null, null);
            source.setAutoResearchPaused(true);

            UpgradeQueue restored = roundTrip(source);

            assertTrue(restored.isAutoResearchPaused(),
                    "重启后自动恢复填队列 = 「你的操作只管一次开服」");
        }

        @Test
        @DisplayName("★ 空队列 + 已暂停也能往返（这是 clear 之后的正常形状）")
        void emptyPausedRoundTrip() {
            UpgradeQueue source = new UpgradeQueue();
            source.clearByPlayer();

            assertTrue(source.isEmpty());
            UpgradeQueue restored = roundTrip(source);

            assertTrue(restored.isAutoResearchPaused(),
                    "队列空但暂停 —— 若存不下，重启后系统立刻又会填满");
            assertTrue(restored.isEmpty());
        }

        @Test
        @DisplayName("未暂停时不写键，恢复后仍是未暂停")
        void notPausedRoundTrip() {
            UpgradeQueue source = new UpgradeQueue();
            source.add("a", null, null);

            UpgradeQueue restored = roundTrip(source);

            assertFalse(restored.isAutoResearchPaused());
        }

        @Test
        @DisplayName("★ 旧存档（没有暂停键）恢复为「未暂停」")
        void oldSaveDefaultsToRunning() {
            // 用空 MapTagNode 模拟「旧存档里完全没有这个键」
            var root = new dev.voidcore.upgrade.queue.craft.MapTagNode();
            UpgradeQueue queue = new UpgradeQueue();

            UpgradeQueueCodec.decodeInto(root, queue, null);

            assertFalse(queue.isAutoResearchPaused(),
                    "旧存档原本就是自动运行的，不该因为新增字段而变成暂停");
        }
    }

    // =====================================================================================
    // D. 暂停状态必须能被玩家看见（否则操作像是没生效）
    // =====================================================================================

    @Nested
    @DisplayName("D. 暂停状态必须传给客户端（否则面板看不出差别）")
    class VisibleToClient {

        @Test
        @DisplayName("★ clearByPlayer 之后指纹变化 —— 面板会因此重画")
        void clearByPlayerChangesFingerprint() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);

            // 清空前：未暂停
            String before = QueueFingerprint.of(
                    List.of(new QueueFingerprint.Item("a", "READY", "", 0, 0, false, 0, List.of())),
                    "购买 a", "", 8, queue.isAutoResearchPaused());
            // 清空并暂停后：队列为空 + 已暂停
            queue.clearByPlayer();
            String after = QueueFingerprint.of(
                    List.of(), "", "", 8, queue.isAutoResearchPaused());

            assertNotEquals(before, after,
                    "若指纹不变，客户端不会收到新包，面板永远看不到「已暂停」");
        }

        @Test
        @DisplayName("★ 暂停 / 恢复两次操作各自都会改变指纹")
        void pauseAndResumeBothChange() {
            UpgradeQueue queue = new UpgradeQueue();
            String running = QueueFingerprint.of(List.of(), "", "", 8, queue.isAutoResearchPaused());

            queue.setAutoResearchPaused(true);
            String paused = QueueFingerprint.of(List.of(), "", "", 8, queue.isAutoResearchPaused());

            queue.setAutoResearchPaused(false);
            String resumed = QueueFingerprint.of(List.of(), "", "", 8, queue.isAutoResearchPaused());

            assertNotEquals(running, paused, "暂停必须被同步");
            assertNotEquals(paused, resumed, "恢复也必须被同步");
            assertEquals(running, resumed, "恢复后应回到与最初相同的指纹");
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    private static List<String> ids(List<AutoResearch.Candidate> candidates) {
        List<String> out = new ArrayList<>(candidates.size());
        for (AutoResearch.Candidate c : candidates) {
            out.add(c.nodeId());
        }
        return out;
    }

    /** 存一次、读一次。 */
    private static UpgradeQueue roundTrip(UpgradeQueue source) {
        var root = new dev.voidcore.upgrade.queue.craft.MapTagNode();
        UpgradeQueueCodec.encode(root, source);

        UpgradeQueue restored = new UpgradeQueue();
        UpgradeQueueCodec.decodeInto(root, restored, null);
        return restored;
    }
}
