package dev.voidcore.upgrade.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 守护 {@link UpgradeQueue#move(String, int)} 的契约。
 *
 * <h2>语义变更（2026-12-03 裁决）</h2>
 * <p>{@code sequence} 从「入队时刻的严格证据」改成「<b>当前的排序键</b>」。
 * 移动的实现是<b>交换相邻两项的 sequence</b>，所以某个值不再对应它何时进来。
 *
 * <p>保住的是一条更强的不变量：<b>任何时刻所有项的 sequence 互不相同</b>。
 * 本文件最重要的一组断言就是「反复移动之后唯一性仍然成立」——
 * 若实现改成「重新分配连续序号」而不是交换，那条断言会立刻抓住它。</p>
 *
 * <h2>零 Minecraft 依赖</h2>
 * <p>只用 {@code java.util}，可进零 MC 的 test 源集。</p>
 */
class UpgradeQueueMoveTest {

    // =====================================================================================
    // A. 基本移动
    // =====================================================================================

    @Nested
    @DisplayName("A. 基本移动：上下各一格")
    class BasicMove {

        @Test
        @DisplayName("下移第二项 → 与第三项交换，顺序变成 A C B")
        void moveDown() {
            UpgradeQueue queue = queueOf("a", "b", "c");

            assertTrue(queue.move("b", 1));

            assertEquals(List.of("a", "c", "b"), order(queue));
        }

        @Test
        @DisplayName("上移第三项 → 与第二项交换，顺序变成 A C B")
        void moveUp() {
            UpgradeQueue queue = queueOf("a", "b", "c");

            assertTrue(queue.move("c", -1));

            assertEquals(List.of("a", "c", "b"), order(queue));
        }

        @Test
        @DisplayName("★ 交换的是 sequence，不是内容：被移动项的其余字段原样保留")
        void onlySequenceIsSwapped() {
            UUID addedBy = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", addedBy, owner);

            assertTrue(queue.move("b", -1));

            QueueEntry moved = entryOf(queue, "b");
            assertEquals(addedBy, moved.addedBy(), "移动不该丢入队者（审计信息）");
            assertEquals(owner, moved.ownerAtEnqueue(), "移动不该丢入队时的所有者");
            assertEquals("b", moved.nodeId());
        }

        @Test
        @DisplayName("★ 只移动一格：delta = ±1 之外的值也按一格处理")
        void onlyOneStep() {
            UpgradeQueue queue = queueOf("a", "b", "c", "d");

            assertTrue(queue.move("a", 5));   // 声称下移 5 格

            assertEquals(List.of("b", "a", "c", "d"), order(queue),
                    "GUI 只有上下按钮，不做任意跳转 —— 绝对值大于 1 也只是一格");
        }

        @Test
        @DisplayName("delta = 0 → 不移动，返回 false")
        void zeroDeltaIsNoOp() {
            UpgradeQueue queue = queueOf("a", "b");

            assertFalse(queue.move("a", 0));
            assertEquals(List.of("a", "b"), order(queue));
        }
    }

    // =====================================================================================
    // B. 边界与拒绝
    // =====================================================================================

    @Nested
    @DisplayName("B. 边界与三类拒绝")
    class Boundaries {

        @Test
        @DisplayName("第一项上移 → false（已在最前），顺序不变")
        void firstCannotMoveUp() {
            UpgradeQueue queue = queueOf("a", "b");

            assertFalse(queue.move("a", -1));
            assertEquals(List.of("a", "b"), order(queue));
        }

        @Test
        @DisplayName("最后一项下移 → false（已在最后），顺序不变")
        void lastCannotMoveDown() {
            UpgradeQueue queue = queueOf("a", "b");

            assertFalse(queue.move("b", 1));
            assertEquals(List.of("a", "b"), order(queue));
        }

        @Test
        @DisplayName("不存在的 id → false（不抛异常）")
        void unknownIdIsFalse() {
            UpgradeQueue queue = queueOf("a");

            assertFalse(queue.move("nope", 1));
            assertFalse(queue.move("nope", -1));
        }

        @Test
        @DisplayName("nodeId 为 null → false（不抛 NPE）")
        void nullIdIsFalse() {
            assertFalse(queueOf("a").move(null, 1));
        }

        @Test
        @DisplayName("★ 待移除的项不可移动（裁决）")
        void pendingRemovalCannotMove() {
            UpgradeQueue queue = queueOf("a", "b", "c");
            queue.markPendingRemoval("b");

            assertFalse(queue.move("b", 1), "即将被删除的项不许移动");
            assertFalse(queue.move("b", -1));
            assertEquals(List.of("a", "b", "c"), order(queue), "顺序必须完全不变");
        }

        @Test
        @DisplayName("只有一项时：上移下移都返回 false")
        void singleEntryCannotMove() {
            UpgradeQueue queue = queueOf("only");

            assertFalse(queue.move("only", -1));
            assertFalse(queue.move("only", 1));
        }

        @Test
        @DisplayName("空队列：任何移动都返回 false")
        void emptyQueue() {
            assertFalse(new UpgradeQueue().move("a", 1));
        }
    }

    // =====================================================================================
    // C. 唯一性不变量（本文件最重要的一组）
    // =====================================================================================

    @Nested
    @DisplayName("C. 唯一性不变量：反复移动后 sequence 仍互不相同")
    class UniquenessInvariant {

        @Test
        @DisplayName("★ 交换后两个 sequence 仍然互不相同")
        void swapKeepsUniqueness() {
            UpgradeQueue queue = queueOf("a", "b", "c");

            queue.move("b", 1);

            Set<Long> seqs = new HashSet<>();
            for (QueueEntry e : queue.entries()) {
                assertTrue(seqs.add(e.sequence()),
                        "出现重复 sequence：" + e.nodeId() + " = " + e.sequence());
            }
            assertEquals(3, seqs.size());
        }

        @Test
        @DisplayName("★ 连续 20 次来回移动之后，唯一性仍然成立")
        void repeatedMovesKeepUniqueness() {
            UpgradeQueue queue = queueOf("a", "b", "c", "d", "e");

            for (int i = 0; i < 20; i++) {
                queue.move("c", i % 2 == 0 ? -1 : 1);
                queue.move("a", 1);
                queue.move("e", -1);
            }

            List<QueueEntry> all = queue.entries();
            Set<Long> seqs = new HashSet<>();
            for (QueueEntry e : all) {
                assertTrue(seqs.add(e.sequence()), "反复移动后出现重复 sequence：" + e.nodeId());
            }
            assertEquals(all.size(), seqs.size(), "项数与唯一序号数必须相等");
        }

        @Test
        @DisplayName("★ 移动不改变项数（不会因为重建 record 而丢项或多项）")
        void moveDoesNotChangeSize() {
            UpgradeQueue queue = queueOf("a", "b", "c");

            queue.move("a", 1);
            queue.move("c", -1);
            queue.move("b", -1);

            assertEquals(3, queue.size());
            assertEquals(3, queue.entries().size());
        }

        @Test
        @DisplayName("★ 移动后仍然只包含原来的那些 nodeId（不凭空造项）")
        void moveDoesNotInventIds() {
            UpgradeQueue queue = queueOf("a", "b");

            queue.move("a", 1);

            assertEquals(Set.of("a", "b"),
                    new HashSet<>(queue.entries().stream().map(QueueEntry::nodeId).toList()));
        }
    }

    // =====================================================================================
    // D. 与「新项排在最后」的一致性
    // =====================================================================================

    @Nested
    @DisplayName("D. 移动之后新入队的项仍然排在最后")
    class NewEntryStillGoesLast {

        @Test
        @DisplayName("★ 交换之后 nextSequence 仍然大于所有现存序号，新项排最后")
        void newEntryGoesLastAfterMove() {
            UpgradeQueue queue = queueOf("a", "b");

            queue.move("b", -1);          // 变成 b a
            assertEquals(List.of("b", "a"), order(queue));

            queue.add("c", null, null);   // 新项

            assertEquals(List.of("b", "a", "c"), order(queue),
                    "新项序号取 nextSequence，恒大于所有已分配值 → 必然排最后");
        }

        @Test
        @DisplayName("★ 反复移动后再入队，新项仍在最后（多个新项按入队顺序）")
        void multipleNewEntriesStillOrdered() {
            UpgradeQueue queue = queueOf("a", "b", "c");
            for (int i = 0; i < 5; i++) {
                queue.move("a", 1);
                queue.move("c", -1);
            }

            queue.add("x", null, null);
            queue.add("y", null, null);

            List<String> ids = order(queue);
            assertEquals(List.of("x", "y"), ids.subList(ids.size() - 2, ids.size()),
                    "两个新项必须按入队顺序排在最后");
        }
    }

    // =====================================================================================
    // E. 与恢复/持久化的交互
    // =====================================================================================

    @Nested
    @DisplayName("E. 与恢复的交互：交换过的顺序必须能落盘还原")
    class WithPersistence {

        @Test
        @DisplayName("★ 交换后的顺序经 restore 往返保持不变")
        void movedOrderSurvivesRestore() {
            UpgradeQueue queue = queueOf("a", "b", "c");
            queue.move("c", -1);   // a c b

            // 模拟落盘：toPersistList 取出有序副本，再恢复进新队列。
            UpgradeQueue restored = new UpgradeQueue();
            restored.restore(queue.toPersistList());

            assertEquals(List.of("a", "c", "b"), order(restored),
                    "存档里存的是交换后的 sequence，恢复后顺序必须一致");
        }

        @Test
        @DisplayName("★ 恢复后 nextSequence 仍大于所有项，新项排最后")
        void restoredNextSequenceStillGrows() {
            UpgradeQueue queue = queueOf("a", "b");
            queue.move("b", -1);

            UpgradeQueue restored = new UpgradeQueue();
            restored.restore(queue.toPersistList());
            restored.add("new", null, null);

            List<String> ids = order(restored);
            assertEquals("new", ids.get(ids.size() - 1));
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    private static UpgradeQueue queueOf(String... nodeIds) {
        UpgradeQueue queue = new UpgradeQueue();
        for (String id : nodeIds) {
            queue.add(id, null, null);
        }
        return queue;
    }

    private static List<String> order(UpgradeQueue queue) {
        List<String> ids = new ArrayList<>();
        for (QueueEntry e : queue.entries()) {
            ids.add(e.nodeId());
        }
        return ids;
    }

    private static QueueEntry entryOf(UpgradeQueue queue, String nodeId) {
        for (QueueEntry e : queue.entries()) {
            if (e.nodeId().equals(nodeId)) {
                return e;
            }
        }
        throw new AssertionError("队列里没有 " + nodeId);
    }
}
