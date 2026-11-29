package dev.voidcore.upgrade.queue;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link UpgradeQueue} 的容器契约测试：守住「<b>顺序唯一权威</b>」与
 * 「<b>取消未确认就不许真删</b>」这两条不变式。
 *
 * <h2>本类守护的契约</h2>
 * <ol>
 *   <li><b>{@code sequence} 单调递增</b>，且失败的去重入队<b>不消耗</b>序号（不留空洞）；</li>
 *   <li><b>去重</b>：同 {@code nodeId} 第二次入队返回 {@code false}，且<b>不改动</b>已有项
 *       （顺序与两个 UUID 都保持原值 —— 重复点击不该把项挪到队尾）；</li>
 *   <li><b>顺序</b>：{@link UpgradeQueue#entries()} 按 {@code sequence} 升序，
 *       删除中间项不影响其余项的序号；</li>
 *   <li><b>取消两段式</b>：{@code pendingRemoval} 期间 {@code remove} 返回 {@code false} 且项仍在，
 *       只有 {@code confirmRemoval} 才真删并清标记；</li>
 *   <li><b>{@code clear()} 是逐项删而不是 wipe</b>：正在取消的项（及其标记）被保留；</li>
 *   <li><b>对外集合一律不可变副本</b>：拿到之后 {@code add} 必须抛
 *       {@link UnsupportedOperationException}，否则 UI 跨 tick 持有的结论会被改花。</li>
 * </ol>
 */
class UpgradeQueueTest {

    private UpgradeQueue queue;

    @BeforeEach
    void setUp() {
        queue = new UpgradeQueue();
    }

    // =====================================================================================
    // 1. sequence
    // =====================================================================================

    @Nested
    @DisplayName("1. sequence：唯一权威的排序键")
    class SequenceOrdering {

        @Test
        @DisplayName("三次入队后 sequence 严格递增")
        void sequenceIsStrictlyIncreasing() {
            queue.add("A", null, null);
            queue.add("B", null, null);
            queue.add("C", null, null);

            List<QueueEntry> entries = queue.entries();
            assertEquals(3, entries.size());
            for (int i = 1; i < entries.size(); i++) {
                assertTrue(entries.get(i - 1).sequence() < entries.get(i).sequence(),
                        "第 " + i + " 项的 sequence 必须大于前一项（实测："
                                + entries.get(i - 1).sequence() + " → " + entries.get(i).sequence() + "）");
            }
            assertEquals(List.of("A", "B", "C"),
                    entries.stream().map(QueueEntry::nodeId).toList(),
                    "插入顺序与序号顺序一致 —— planner 依赖这一点，它绝不排序");
        }

        @Test
        @DisplayName("去重失败的那次入队不消耗序号（序号不留空洞）")
        void rejectedDuplicateDoesNotConsumeSequence() {
            queue.add("A", null, null);
            assertFalse(queue.add("A", null, null), "重复入队返回 false");
            queue.add("B", null, null);

            List<QueueEntry> entries = queue.entries();
            assertEquals(0L, entries.get(0).sequence(), "A 是第一个入队的项");
            assertEquals(1L, entries.get(1).sequence(),
                    "B 拿到 1 而不是 2：一次失败的入队不该吃掉序号，"
                            + "否则「序号差 1 就是相邻入队」这条排查直觉失效");
        }
    }

    // =====================================================================================
    // 2. 去重与删除
    // =====================================================================================

    @Nested
    @DisplayName("2. 去重与删除：顺序不被操作顺序覆盖")
    class AddAndRemove {

        @Test
        @DisplayName("重复入队去重：第二次返回 false，size 仍为 1，且原有项未被改动")
        void duplicateAddIsRejected() {
            UUID firstAdder = UUID.randomUUID();
            UUID secondAdder = UUID.randomUUID();
            assertTrue(queue.add("A", firstAdder, null));
            assertFalse(queue.add("A", secondAdder, null), "同一节点不能重复入队");

            assertEquals(1, queue.size());
            QueueEntry kept = queue.entries().get(0);
            assertEquals(firstAdder, kept.addedBy(),
                    "重复点击不得改写 addedBy —— 否则审计记录会被最后一次点击覆盖");
            assertEquals(0L, kept.sequence(), "也不得改变它的序号（不挪到队尾）");
        }

        @Test
        @DisplayName("remove 不改变其他项顺序：A,B,C → 删 B → [A,C] 且 sequence 保持原值")
        void removeKeepsRemainingOrder() {
            queue.add("A", null, null);
            queue.add("B", null, null);
            queue.add("C", null, null);
            // 取成 long 基本类型再比：Long 与 long 混用会让 assertEquals 的重载选择产生歧义。
            long seqA = queue.entries().get(0).sequence();
            long seqC = queue.entries().get(2).sequence();

            assertTrue(queue.remove("B"), "未标记取消的项可以被真删");

            List<QueueEntry> entries = queue.entries();
            assertEquals(List.of("A", "C"), entries.stream().map(QueueEntry::nodeId).toList());
            assertEquals(seqA, entries.get(0).sequence(), "A 的序号不动");
            assertEquals(seqC, entries.get(1).sequence(),
                    "C 保留它原来的序号（不是重新编号）");
            assertFalse(queue.contains("B"));
            assertEquals(2, queue.size());
        }

        @Test
        @DisplayName("remove 不存在的 id 返回 false（不抛异常）")
        void removeMissingReturnsFalse() {
            assertFalse(queue.remove("nope"));
            assertFalse(queue.remove(null), "null 也走「没删」而不是 NPE");
        }
    }

    // =====================================================================================
    // 3. 取消两段式
    // =====================================================================================

    @Nested
    @DisplayName("3. 取消两段式：pendingRemoval 挡住真删")
    class PendingRemoval {

        @Test
        @DisplayName("markPendingRemoval 之后 remove 返回 false，项仍在 entries 里")
        void pendingRemovalBlocksRemove() {
            queue.add("A", null, null);
            queue.markPendingRemoval("A");

            assertFalse(queue.remove("A"),
                    "取消还没被 AE2 确认，此刻删掉会让回调无处落地（退款无人认领）");
            assertTrue(queue.isPendingRemoval("A"), "标记必须保留，UI 靠它显示「取消中…」");
            assertEquals(List.of("A"),
                    queue.entries().stream().map(QueueEntry::nodeId).toList(),
                    "队列项必须留在原处 —— 否则回调回来时找不到它能报「完成了」");
            assertEquals(1, queue.size(), "正在取消的项仍然占着队列里的位置");
            assertEquals(Set.of("A"), queue.pendingRemoval());
        }

        @Test
        @DisplayName("confirmRemoval 才真删，并同时清掉 pendingRemoval 标记")
        void confirmRemovalActuallyDeletes() {
            queue.add("A", null, null);
            queue.markPendingRemoval("A");

            queue.confirmRemoval("A");

            assertFalse(queue.contains("A"), "确认之后项才消失");
            assertTrue(queue.isEmpty());
            assertFalse(queue.isPendingRemoval("A"),
                    "标记必须一起清掉，否则同 id 的下一次入队立刻变成「取消中」——"
                            + "玩家点入队没反应，且没有任何错误提示");
            assertTrue(queue.pendingRemoval().isEmpty());
        }

        @Test
        @DisplayName("没有被标记的 id，confirmRemoval 不得删它（回调没有后门）")
        void confirmRemovalWithoutMarkDoesNothing() {
            queue.add("A", null, null);

            queue.confirmRemoval("A");

            assertTrue(queue.contains("A"),
                    "让未标记的 id 也能被删，等于给回调一条绕过 pendingRemoval 的后门");
            assertEquals(1, queue.size());
        }

        @Test
        @DisplayName("标记幂等：重复标记没有副作用")
        void markingTwiceIsIdempotent() {
            queue.add("A", null, null);
            queue.markPendingRemoval("A");
            queue.markPendingRemoval("A");

            assertEquals(Set.of("A"), queue.pendingRemoval());
            assertEquals(1, queue.size());
        }

        @Test
        @DisplayName("clear 是逐项语义：正常项消失，正在取消的项仍在")
        void clearKeepsPendingRemovalItems() {
            queue.add("A", null, null);
            queue.add("B", null, null);
            queue.markPendingRemoval("A");

            queue.clear();

            assertEquals(List.of("A"),
                    queue.entries().stream().map(QueueEntry::nodeId).toList(),
                    "B 被清掉，A 因为它有未确认的取消而保留");
            assertTrue(queue.contains("A"));
            assertFalse(queue.contains("B"));
            assertTrue(queue.isPendingRemoval("A"), "标记也要保留，否则 A 变成永远删不掉的僵尸项");
            assertEquals(1, queue.size());
        }
    }

    // =====================================================================================
    // 4. 对外视图不可变
    // =====================================================================================

    @Nested
    @DisplayName("4. 对外视图：一律不可变副本")
    class ImmutableViews {

        @Test
        @DisplayName("entries() 返回的 list 不可 add")
        void entriesIsImmutable() {
            queue.add("A", null, null);

            List<QueueEntry> snapshot = queue.entries();
            assertThrows(UnsupportedOperationException.class,
                    () -> snapshot.add(new QueueEntry("B", 99L, null, null)),
                    "UI 会跨 tick 持有它；可变列表会让同一份结论显示出两个内容");
        }

        @Test
        @DisplayName("entries() 是副本：改动队列不影响已取出的快照")
        void entriesIsASnapshot() {
            queue.add("A", null, null);
            List<QueueEntry> snapshot = queue.entries();

            queue.add("B", null, null);

            assertEquals(1, snapshot.size(), "已取出的快照不随后续入队变化");
            assertEquals(2, queue.entries().size());
        }

        @Test
        @DisplayName("pendingRemoval() 返回的 set 不可 add")
        void pendingRemovalIsImmutable() {
            queue.markPendingRemoval("A");

            Set<String> snapshot = queue.pendingRemoval();
            assertThrows(UnsupportedOperationException.class, () -> snapshot.add("B"));
        }
    }

    // =====================================================================================
    // 5. 字段保留与基本查询一致
    // =====================================================================================

    @Nested
    @DisplayName("5. 字段保留与 contains / isEmpty / size 互证")
    class Bookkeeping {

        @Test
        @DisplayName("addedBy / ownerAtEnqueue 原样读回（两个都可以为 null）")
        void uuidsArePreserved() {
            UUID addedBy = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            queue.add("A", addedBy, owner);
            queue.add("anonymous", null, null);

            QueueEntry a = queue.entries().get(0);
            assertEquals(addedBy, a.addedBy(), "addedBy 仅用于审计与文案，必须原样保留");
            assertEquals(owner, a.ownerAtEnqueue(),
                    "ownerAtEnqueue 是执行时比较的对象，丢了就只能永远判「换主人了」");
            assertEquals("A", a.nodeId());

            QueueEntry anonymous = queue.entries().get(1);
            assertNull(anonymous.addedBy(), "null = 不记名入队（系统/旧存档）");
            assertNull(anonymous.ownerAtEnqueue(), "null = 入队时核心无主");
        }

        @Test
        @DisplayName("contains / isEmpty / size 在增删后互相印证")
        void queriesStayConsistent() {
            assertTrue(queue.isEmpty(), "新队列为空");
            assertEquals(0, queue.size());
            assertFalse(queue.contains("A"));

            queue.add("A", null, null);
            queue.add("B", null, null);
            assertFalse(queue.isEmpty());
            assertEquals(2, queue.size());
            assertTrue(queue.contains("A"));
            assertTrue(queue.contains("B"));

            queue.remove("A");
            assertEquals(1, queue.size());
            assertFalse(queue.contains("A"));
            assertTrue(queue.contains("B"));

            queue.confirmRemoval("does-not-exist");
            assertEquals(1, queue.size(), "确认一个不存在的 id 不改动任何东西");

            queue.remove("B");
            assertTrue(queue.isEmpty());
            assertEquals(0, queue.size());
        }

        @Test
        @DisplayName("nodeId 为 null 抛 NPE，为空白串抛 IllegalArgumentException")
        void addValidatesNodeId() {
            assertThrows(NullPointerException.class, () -> queue.add(null, null, null));
            assertThrows(IllegalArgumentException.class, () -> queue.add("   ", null, null),
                    "空 id 的队列项没有任何可执行语义，只会在日志里留一行无名错误");
            assertTrue(queue.isEmpty(), "失败的入队不改动队列");
        }
    }
}
