package dev.voidcore.upgrade.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.queue.craft.MapTagNode;

/**
 * 守护「恢复自动研究」这条路径的<b>副作用边界</b>（裁决 2026-12-04）。
 *
 * <h2>为什么这组测试重要</h2>
 * <p>「恢复」看起来只有一行 {@code setAutoResearchPaused(false)}，但它很容易
 * 被顺手写成「顺便也清一下拒绝名单」「顺便重排一下队列」——
 * 而那会让一个<b>只读式的恢复操作</b>变成隐式的数据修改。</p>
 *
 * <p>用户裁决把边界划得很清楚：<b>恢复按钮只负责恢复自动研究，不应顺带清空
 * 拒绝名单、修改队列或重新排列项目。</b>本类把这个边界钉死。</p>
 *
 * <h2>零 Minecraft 依赖</h2>
 * <p>{@code PowerCoreBlockEntity#resumeAutoResearch} 本身需要 MC 类型（不可测），
 * 但它调用的三件事（{@code setAutoResearchPaused} / 落盘 / 同步）里，
 * 前两件都由 {@link UpgradeQueue} 承担，可在这里穷举。</p>
 */
class AutoResearchResumeTest {

    // =====================================================================================
    // A. 恢复本身
    // =====================================================================================

    @Nested
    @DisplayName("A. 恢复：把暂停标志清掉")
    class Resume {

        @Test
        @DisplayName("★ 从暂停到运行：标志被清、返回值 true（表示状态真的变了）")
        void resumeClearsFlag() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.setAutoResearchPaused(true);

            boolean changed = queue.setAutoResearchPaused(false);

            assertTrue(changed, "状态真的变了，应当返回 true");
            assertFalse(queue.isAutoResearchPaused());
        }

        @Test
        @DisplayName("★ 本来就在运行：返回 false（幂等，不是错误）")
        void alreadyRunningIsIdempotent() {
            UpgradeQueue queue = new UpgradeQueue();

            assertFalse(queue.setAutoResearchPaused(false),
                    "本来就在跑时不该报告「改变了」——调用方据此提示「本来就运行中」");
            assertFalse(queue.isAutoResearchPaused());
        }
    }

    // =====================================================================================
    // B. 副作用边界（用户裁决的核心）
    // =====================================================================================

    @Nested
    @DisplayName("B. ★ 恢复只做恢复：不碰队列、不碰拒绝名单、不重排")
    class SideEffectBoundary {

        @Test
        @DisplayName("★ 恢复不清空队列项")
        void resumeKeepsEntries() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, UUID.randomUUID());
            queue.add("b", null, UUID.randomUUID());
            queue.setAutoResearchPaused(true);

            queue.setAutoResearchPaused(false);

            assertEquals(2, queue.size(), "恢复自动研究不是「清空队列」");
            assertTrue(queue.contains("a"));
            assertTrue(queue.contains("b"));
        }

        @Test
        @DisplayName("★ 恢复不清空拒绝名单")
        void resumeKeepsRejected() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("hated", null, null);
            queue.removeByPlayer("hated");          // 记入拒绝名单
            queue.setAutoResearchPaused(true);

            queue.setAutoResearchPaused(false);

            assertTrue(queue.playerRejected().contains("hated"),
                    "「恢复自动研究」不是「我重新接受那些节点」——两件事的意图不同");
        }

        @Test
        @DisplayName("★ 恢复不重排队列（sequence 与顺序完全不变）")
        void resumeDoesNotReorder() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);
            queue.add("c", null, null);
            queue.move("c", -1);                    // 变成 a c b
            List<String> orderBefore = ids(queue);
            List<Long> seqBefore = seqs(queue);

            queue.setAutoResearchPaused(true);
            queue.setAutoResearchPaused(false);

            assertEquals(orderBefore, ids(queue), "顺序不该被恢复操作改动");
            assertEquals(seqBefore, seqs(queue), "sequence 也不该被改动");
        }

        @Test
        @DisplayName("★ 恢复不解除待移除标记")
        void resumeKeepsPendingRemoval() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("x", null, null);
            queue.markPendingRemoval("x");
            queue.setAutoResearchPaused(true);

            queue.setAutoResearchPaused(false);

            assertTrue(queue.isPendingRemoval("x"),
                    "待移除是取消两段式的一部分，恢复自动研究不该碰它");
        }
    }

    // =====================================================================================
    // C. 恢复后的行为
    // =====================================================================================

    @Nested
    @DisplayName("C. 恢复之后自动研究重新可用")
    class AfterResume {

        @Test
        @DisplayName("★ 恢复后手动入队仍然有效（与暂停期间一致）")
        void manualAddStillWorks() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.setAutoResearchPaused(true);
            queue.setAutoResearchPaused(false);

            assertTrue(queue.addByPlayer("node", null, null));
        }

        @Test
        @DisplayName("★ 恢复后指纹回到「与最初相同」——面板会因此重画")
        void fingerprintReturnsToRunning() {
            UpgradeQueue queue = new UpgradeQueue();
            String running = QueueFingerprint.of(List.of(), "", "", 8,
                    queue.isAutoResearchPaused());

            queue.setAutoResearchPaused(true);
            String paused = QueueFingerprint.of(List.of(), "", "", 8,
                    queue.isAutoResearchPaused());
            queue.setAutoResearchPaused(false);
            String resumed = QueueFingerprint.of(List.of(), "", "", 8,
                    queue.isAutoResearchPaused());

            assertEquals(running, resumed, "恢复后指纹应回到运行态");
            assertTrue(!paused.equals(resumed), "暂停态与运行态的指纹必须不同");
        }
    }

    // =====================================================================================
    // D. 持久化
    // =====================================================================================

    @Nested
    @DisplayName("D. 恢复必须落盘（否则重启后又变回暂停）")
    class Persistence {

        @Test
        @DisplayName("★ 暂停 → 恢复 → 存盘往返：重启后仍是运行态")
        void resumedStateSurvivesRoundTrip() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.clearByPlayer();               // 暂停
            queue.setAutoResearchPaused(false);  // 恢复

            UpgradeQueue restored = roundTrip(queue);

            assertFalse(restored.isAutoResearchPaused(),
                    "恢复后不落盘的话，重启会退回暂停，玩家的操作等于没做");
        }

        @Test
        @DisplayName("★ 恢复后不写暂停键（存档里不该留 true）")
        void resumedWritesNoPauseKey() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.setAutoResearchPaused(true);
            queue.setAutoResearchPaused(false);

            var root = new MapTagNode();
            UpgradeQueueCodec.encode(root, queue);

            assertFalse(root.has(UpgradeQueueCodec.K_AUTO_PAUSED),
                    "未暂停时不该写这个键（与「从没暂停过」同形）");
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    private static List<String> ids(UpgradeQueue queue) {
        return queue.entries().stream().map(QueueEntry::nodeId).toList();
    }

    private static List<Long> seqs(UpgradeQueue queue) {
        return queue.entries().stream().map(QueueEntry::sequence).toList();
    }

    private static UpgradeQueue roundTrip(UpgradeQueue source) {
        var root = new MapTagNode();
        UpgradeQueueCodec.encode(root, source);
        UpgradeQueue restored = new UpgradeQueue();
        UpgradeQueueCodec.decodeInto(root, restored, null);
        return restored;
    }
}
