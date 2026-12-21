package dev.voidcore.upgrade.queue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护「玩家可以修改队列」这条裁决。
 *
 * <h2>要守的核心事实</h2>
 * <p>自动研究每 20 tick 会重新扫描「可买且未拥有」的节点并补进队列。
 * 于是 {@link UpgradeQueue#removeByPlayer} 必须<b>不只是删掉队列项</b>——
 * 它还要记下「玩家拒绝过」，否则下一轮就会被原样加回来，
 * 玩家会看到<b>删不掉的队列项</b>。</p>
 *
 * <p>这条用纯逻辑测不出来（它跨两次 tick），所以这里直接测
 * 「拒绝名单是否被 AutoResearch 尊重」这个契约。</p>
 *
 * <p><b>零 Minecraft 依赖</b>。</p>
 */
class QueueModificationTest {
    @Test
    void explicitRejectionCanPrecedePendingCancellation() {
        UpgradeQueue queue = new UpgradeQueue();
        queue.add("a", null, null);
        queue.markPendingRemoval("a");
        queue.rejectByPlayer("a");
        queue.rejectByPlayer("absent");
        queue.rejectByPlayer(null);
        queue.rejectByPlayer(" ");
        assertEquals(Set.of("a", "absent"), queue.playerRejected());
        assertFalse(queue.removeByPlayer("a"));
        assertTrue(queue.contains("a"));
        assertTrue(queue.isPendingRemoval("a"));
        queue.confirmRemoval("a");
        assertFalse(queue.contains("a"));
        assertTrue(queue.playerRejected().contains("a"));
    }

    private static final UUID PLAYER = UUID.randomUUID();

    @Nested
    @DisplayName("玩家拒绝：删掉的不该被自动加回")
    class PlayerRejection {

        @Test
        @DisplayName("★ removeByPlayer 之后，该节点记入拒绝名单")
        void removeRecordsRejection() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("capbr_1", PLAYER, PLAYER);

            assertTrue(queue.removeByPlayer("capbr_1"));

            assertTrue(queue.playerRejected().contains("capbr_1"),
                    "★ 必须记入拒绝名单。否则自动研究下一轮（20 tick 后）"
                            + "会把它原样加回来，玩家会以为删除功能坏了");
            assertFalse(queue.contains("capbr_1"), "队列项本身当然要删掉");
        }

        @Test
        @DisplayName("★ 拒绝名单能被 AutoResearch 当作阻塞门：不加")
        void rejectedIsRespectedByAutoResearch() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("capbr_1", PLAYER, PLAYER);
            queue.removeByPlayer("capbr_1");

            // 模拟下一轮自动研究：capbr_1 仍「可买且未拥有」，是候选
            List<String> toAdd = AutoResearch.plan(
                    List.of("capbr_1", "capbr_2"),
                    Set.of(),                    // 队列已空
                    queue.playerRejected(),      // ← 拒绝名单当作阻塞门
                    0, 8);

            assertEquals(List.of("capbr_2"), toAdd,
                    "★ capbr_1 被玩家拒绝过，不能再加；capbr_2 没被拒绝，可以加");
        }

        @Test
        @DisplayName("队列里本来就没有该项时，仍然记拒绝")
        void rejectsEvenWhenNotInQueue() {
            UpgradeQueue queue = new UpgradeQueue();

            assertFalse(queue.removeByPlayer("capbr_1"), "本来就没有，返回 false");

            assertTrue(queue.playerRejected().contains("capbr_1"),
                    "★ 玩家打出 remove 就是表达「我不要」。"
                            + "即使队列里本来没有它，也要阻止自动研究把它加进来 —— "
                            + "否则玩家会看到「我明明删过，它又出现了」");
        }

        @Test
        @DisplayName("★ 玩家重新 add → 拒绝解除（意图变了）")
        void addClearsRejection() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.removeByPlayer("capbr_1");
            assertTrue(queue.playerRejected().contains("capbr_1"), "前提：已拒绝");

            assertTrue(queue.addByPlayer("capbr_1", PLAYER, PLAYER));

            assertFalse(queue.playerRejected().contains("capbr_1"),
                    "★ 玩家主动加回来，就说明之前的拒绝作废。"
                            + "不解除的话他下次 remove/add 时会发现 add 无效");
            assertTrue(queue.contains("capbr_1"));
        }

        @Test
        @DisplayName("clear 不解除拒绝（清空 ≠ 重新来过）")
        void clearKeepsRejections() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", PLAYER, PLAYER);
            queue.add("b", PLAYER, PLAYER);
            queue.removeByPlayer("a");

            queue.clear();

            assertTrue(queue.isEmpty());
            assertTrue(queue.playerRejected().contains("a"),
                    "★ 清空是「这些我都不要」，不是「全部重新来过」。"
                            + "若连拒绝也清掉，清空后下一秒自动研究会把队列重新长满 —— "
                            + "玩家会觉得 clear 没有用");
        }

        @Test
        @DisplayName("取消中的项：removeByPlayer 不删、不记拒绝")
        void pendingRemovalBlocksPlayerRemove() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("capbr_1", PLAYER, PLAYER);
            queue.markPendingRemoval("capbr_1");

            assertFalse(queue.removeByPlayer("capbr_1"),
                    "取消中：等 AE2 权威回调，此刻不能删（否则退款无人认领）");
            assertTrue(queue.contains("capbr_1"), "队列项必须保留");
            assertFalse(queue.playerRejected().contains("capbr_1"),
                    "也不该记拒绝 —— 这单还在收尾，玩家并没有「不要这个升级」，"
                            + "只是不要当前这一次合成");
        }
    }

    @Nested
    @DisplayName("remove（内部操作）不记拒绝")
    class InternalRemove {

        @Test
        @DisplayName("★ 纯 remove 不写拒绝名单（自动清理不该改变玩家意图）")
        void plainRemoveDoesNotRecordRejection() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("capbr_1", PLAYER, PLAYER);

            assertTrue(queue.remove("capbr_1"));

            assertTrue(queue.playerRejected().isEmpty(),
                    "★ remove 是数据结构操作（自动清理、重排时用），"
                            + "不表达玩家意图。若它偷偷记拒绝，"
                            + "系统的内部清理会永久封掉一个玩家从没拒绝过的节点");
        }
    }

    @Nested
    @DisplayName("队列基本操作")
    class BasicOps {

        @Test
        @DisplayName("add 到末尾：顺序等于入队顺序")
        void addAppendsToEnd() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.addByPlayer("a", PLAYER, PLAYER);
            queue.addByPlayer("b", PLAYER, PLAYER);
            queue.addByPlayer("c", PLAYER, PLAYER);

            assertEquals(List.of("a", "b", "c"),
                    queue.entries().stream().map(QueueEntry::nodeId).toList(),
                    "队列顺序就是玩家意图顺序（AD-15 §2.2）");
        }

        @Test
        @DisplayName("重复 add 返回 false 且不产生第二项")
        void duplicateAddRejected() {
            UpgradeQueue queue = new UpgradeQueue();
            assertTrue(queue.addByPlayer("a", PLAYER, PLAYER));
            assertFalse(queue.addByPlayer("a", PLAYER, PLAYER));

            assertEquals(1, queue.size());
        }

        @Test
        @DisplayName("addByPlayer 记录玩家身份（不是匿名入队）")
        void addRecordsPlayer() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.addByPlayer("a", PLAYER, PLAYER);

            QueueEntry entry = queue.entries().get(0);
            assertEquals(PLAYER, entry.addedBy(),
                    "玩家手动加的项必须记下是谁加的 —— 自动入队才传 null，"
                            + "两者要能区分开，否则出问题时追不到人");
        }
    }
}
