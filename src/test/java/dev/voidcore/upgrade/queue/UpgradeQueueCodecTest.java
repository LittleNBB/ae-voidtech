package dev.voidcore.upgrade.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.queue.craft.MapTagNode;

/**
 * 守护 {@link UpgradeQueueCodec} + {@link UpgradeQueue#restore} 组成的<b>存档往返</b>契约。
 *
 * <h2>为什么这些测试重要</h2>
 * <p>队列在这个提交之前<b>从未进过 NBT</b> —— 重启即丢。补上落盘之后，
 * 「存了什么、读回什么、坏数据怎么办」就必须有自动化证据，因为这些问题
 * 在实机上的表现是「队列莫名少了几项」，极难复现、极难归因。</p>
 *
 * <h2>这里验证的边界</h2>
 * <p>用 {@link MapTagNode} 在内存里跑真实编解码。它<b>不能</b>证明 MC 侧
 * {@code CompoundTag} 适配正确（那是 {@code CoreCraftingRequester.CompoundTagNode} 的事），
 * 但它能穷举全部字段映射与容错分支。</p>
 */
class UpgradeQueueCodecTest {

    // =====================================================================================
    // A. 往返
    // =====================================================================================

    @Nested
    @DisplayName("A. 存盘往返：字段、顺序、UUID 全部还原")
    class RoundTrip {

        @Test
        @DisplayName("三项往返：nodeId / sequence / addedBy / ownerAtEnqueue 全部相等")
        void restoresAllFields() {
            UUID alice = UUID.randomUUID();
            UUID owner = UUID.randomUUID();
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", alice, owner);
            queue.add("b", null, owner);
            queue.add("c", alice, null);

            UpgradeQueue restored = roundTrip(queue);

            List<QueueEntry> before = queue.entries();
            List<QueueEntry> after = restored.entries();
            assertEquals(before.size(), after.size());
            for (int i = 0; i < before.size(); i++) {
                assertEquals(before.get(i), after.get(i),
                        "第 " + i + " 项必须逐字段相等（含 sequence 与两个 UUID）");
            }
        }

        @Test
        @DisplayName("★ 顺序按 sequence 保留：存盘不重排玩家的计划表")
        void preservesOrder() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("x", null, UUID.randomUUID());
            queue.add("y", null, UUID.randomUUID());
            queue.add("z", null, UUID.randomUUID());
            // 删中间一项再补一项：sequence 会留下空洞，但相对顺序必须还在
            queue.remove("y");
            queue.add("w", null, UUID.randomUUID());

            UpgradeQueue restored = roundTrip(queue);

            assertEquals(List.of("x", "z", "w"),
                    restored.entries().stream().map(QueueEntry::nodeId).toList(),
                    "sequence 有空洞也必须按原顺序读回（排序键不是下标）");
        }

        @Test
        @DisplayName("★ ownerAtEnqueue 必须往返：丢了它，重启后每一项都会变成 OwnerChanged")
        void ownerAtEnqueueSurvives() {
            UUID owner = UUID.randomUUID();
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("needs_owner", null, owner);

            UpgradeQueue restored = roundTrip(queue);

            assertEquals(owner, restored.entries().get(0).ownerAtEnqueue(),
                    "这是跨重启的所有权保护，丢了它等于重启后队列全部不可达");
        }

        @Test
        @DisplayName("null 的两个 UUID 往返后仍是 null（不变成随机值）")
        void nullUuidsStayNull() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("anon", null, null);

            UpgradeQueue restored = roundTrip(queue);

            assertNull(restored.entries().get(0).addedBy());
            assertNull(restored.entries().get(0).ownerAtEnqueue());
        }
    }

    // =====================================================================================
    // B. 空 / 缺键
    // =====================================================================================

    @Nested
    @DisplayName("B. 空队列与缺键：都是正常路径，不是错误")
    class EmptyAndAbsent {

        @Test
        @DisplayName("空队列不产生任何键（零字节，与「从没排过队」同义）")
        void emptyQueueWritesNothing() {
            MapTagNode root = new MapTagNode();
            UpgradeQueueCodec.encode(root, new UpgradeQueue());
            assertFalse(root.has(UpgradeQueueCodec.K_QUEUE),
                    "空队列不该写键 —— 新档不该有存盘垃圾");
        }

        @Test
        @DisplayName("★ 父节点完全没有该键（旧存档）→ 空结果、零丢弃、不抛异常")
        void missingKeyIsNormal() {
            MapTagNode root = new MapTagNode();
            UpgradeQueueCodec.DecodeResult result = UpgradeQueueCodec.decode(root);

            assertTrue(result.entries().isEmpty());
            assertTrue(result.dropped().isEmpty(), "缺键不得被当成损坏 —— 否则所有旧存档启动时刷告警");
        }

        @Test
        @DisplayName("恢复空列表：清空现有内容并返回 0")
        void restoreEmptyClears() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("old", null, null);

            assertEquals(0, queue.restore(List.of()));
            assertTrue(queue.isEmpty(), "restore 是整表替换，不是追加");
        }

        @Test
        @DisplayName("restore(null) 等价于空（不抛 NPE）")
        void restoreNullIsEmpty() {
            UpgradeQueue queue = new UpgradeQueue();
            assertEquals(0, queue.restore(null));
            assertTrue(queue.isEmpty());
        }
    }

    // =====================================================================================
    // C. 序号连续性
    // =====================================================================================

    @Nested
    @DisplayName("C. nextSequence：恢复后新入队不得与历史项撞号")
    class SequenceContinuity {

        @Test
        @DisplayName("★ 恢复后入队的新项，其 sequence 严格大于所有已恢复项")
        void nextSequenceContinuesAfterRestore() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);
            UpgradeQueue restored = roundTrip(queue);

            long maxRestored = restored.entries().stream()
                    .mapToLong(QueueEntry::sequence).max().orElse(-1L);
            restored.add("c", null, null);
            long newSeq = restored.entries().stream()
                    .filter(e -> e.nodeId().equals("c"))
                    .findFirst().orElseThrow().sequence();

            assertTrue(newSeq > maxRestored,
                    "新项序号必须越过历史最大值（序号是「谁先排的」唯一证据）");
        }

        @Test
        @DisplayName("恢复出来的序号不是从 0 重排：原值原样保留")
        void sequencesAreNotRenumbered() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("a", null, null);
            queue.add("b", null, null);
            queue.remove("a");   // 留下空洞：只剩 sequence=1
            UpgradeQueue restored = roundTrip(queue);

            assertEquals(1L, restored.entries().get(0).sequence(),
                    "重排序号会让「序号差 1 就是相邻入队」这条排查直觉失效");
        }
    }

    // =====================================================================================
    // D. 坏数据
    // =====================================================================================

    @Nested
    @DisplayName("D. 坏数据：逐条丢弃，绝不整批失败")
    class BadData {

        @Test
        @DisplayName("★ nodeId 空白 → 该条丢弃（无法求值/删除/显示的项必须丢）")
        void blankNodeIdIsDropped() {
            MapTagNode root = new MapTagNode();
            MapTagNode good = (MapTagNode) root.listEntry(UpgradeQueueCodec.K_QUEUE, 0);
            good.putString(UpgradeQueueCodec.K_NODE_ID, "ok");
            good.putLong(UpgradeQueueCodec.K_SEQUENCE, 0L);
            MapTagNode bad = (MapTagNode) root.listEntry(UpgradeQueueCodec.K_QUEUE, 1);
            bad.putString(UpgradeQueueCodec.K_NODE_ID, "   ");
            bad.putLong(UpgradeQueueCodec.K_SEQUENCE, 1L);

            UpgradeQueueCodec.DecodeResult result = UpgradeQueueCodec.decode(root);

            assertEquals(1, result.entries().size(), "好的那条必须保留");
            assertEquals(1, result.dropped().size());
            assertEquals(1, result.dropped().get(0).index());
        }

        @Test
        @DisplayName("缺 nodeId 键 → 该条丢弃")
        void missingNodeIdIsDropped() {
            MapTagNode root = new MapTagNode();
            MapTagNode entry = (MapTagNode) root.listEntry(UpgradeQueueCodec.K_QUEUE, 0);
            entry.putLong(UpgradeQueueCodec.K_SEQUENCE, 0L);

            UpgradeQueueCodec.DecodeResult result = UpgradeQueueCodec.decode(root);
            assertTrue(result.entries().isEmpty());
            assertEquals(1, result.dropped().size());
        }

        @Test
        @DisplayName("★ 坏的一条不连累好的：两条记录里只丢坏的那条")
        void oneBadOneGood() {
            MapTagNode root = new MapTagNode();
            ((MapTagNode) root.listEntry(UpgradeQueueCodec.K_QUEUE, 0))
                    .putString(UpgradeQueueCodec.K_NODE_ID, "good1");
            // index 1 缺 nodeId
            ((MapTagNode) root.listEntry(UpgradeQueueCodec.K_QUEUE, 2))
                    .putString(UpgradeQueueCodec.K_NODE_ID, "good2");

            UpgradeQueueCodec.DecodeResult result = UpgradeQueueCodec.decode(root);

            assertEquals(List.of("good1", "good2"),
                    result.entries().stream().map(QueueEntry::nodeId).toList());
            assertEquals(1, result.dropped().size(), "只该丢中间那条");
        }

        @Test
        @DisplayName("重复 nodeId 的存档：只保留第一条（与 add 的去重语义一致）")
        void duplicateNodeIdKeepsFirst() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.restore(List.of(
                    new QueueEntry("dup", 0L, null, null),
                    new QueueEntry("dup", 1L, null, null)));

            assertEquals(1, queue.size());
            assertEquals(0L, queue.entries().get(0).sequence(),
                    "保留先出现的那个（构造顺序即先出现）");
        }

        @Test
        @DisplayName("列表里混入 null 项：跳过该条，解码不抛异常")
        void nullListEntryIsSkipped() {
            MapTagNode root = new MapTagNode();
            // 直接写 index 1 —— MapTagNode 会给 index 0 补一个空 compound
            ((MapTagNode) root.listEntry(UpgradeQueueCodec.K_QUEUE, 1))
                    .putString(UpgradeQueueCodec.K_NODE_ID, "real");

            UpgradeQueueCodec.DecodeResult result = UpgradeQueueCodec.decode(root);

            assertEquals(1, result.entries().size());
            assertFalse(result.dropped().isEmpty(),
                    "index 0 的空 compound 缺 nodeId，必须被记为丢弃");
        }
    }

    // =====================================================================================
    // E. 不存什么
    // =====================================================================================

    @Nested
    @DisplayName("E. 刻意不落盘的两项（存了会造出僵尸状态）")
    class NotPersisted {

        @Test
        @DisplayName("★ pendingRemoval 不往返：重启后不该有等不到确认的僵尸标记")
        void pendingRemovalIsNotPersisted() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("canceling", null, null);
            queue.markPendingRemoval("canceling");

            UpgradeQueue restored = roundTrip(queue);

            assertTrue(restored.isPendingRemoval("canceling") == false,
                    "取消中的标记是运行期事实，重启后由活动槽重新推出");
            assertTrue(restored.contains("canceling"),
                    "但队列项本身要回来 —— 玩家没说要取消这一项的存在");
        }

        @Test
        @DisplayName("★ playerRejected 不往返：它是「本次会话的意图」")
        void playerRejectedIsNotPersisted() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("hated", null, null);
            queue.removeByPlayer("hated");

            UpgradeQueue restored = roundTrip(queue);

            assertFalse(restored.playerRejected().contains("hated"),
                    "重进世界后自动研究应重新评估，而不是带着上次的怨气");
        }

        @Test
        @DisplayName("恢复时清掉旧的 pendingRemoval（整表替换）")
        void restoreClearsPendingRemoval() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("x", null, null);
            queue.markPendingRemoval("x");

            queue.restore(List.of(new QueueEntry("y", 0L, null, null)));

            assertFalse(queue.isPendingRemoval("x"), "整表替换必须连标记一起清");
            assertEquals(List.of("y"),
                    queue.entries().stream().map(QueueEntry::nodeId).toList());
        }
    }

    // =====================================================================================
    // F. 所有权（本轮裁决的直接守护）
    // =====================================================================================

    @Nested
    @DisplayName("F. 所有权：存盘往返是「跨重启所有权保护」的前提")
    class OwnershipAcrossRestart {

        @Test
        @DisplayName("★ 自动研究型的无 addedBy 项，ownerAtEnqueue 必须活着到重启之后")
        void autoResearchEntryKeepsOwner() {
            // 这正是本轮裁决的形状：addedBy=null（自动研究没有入队者），
            // ownerAtEnqueue=核心当前所有者（必须记，否则重启后判 OwnerChanged）。
            UUID owner = UUID.randomUUID();
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("auto", null, owner);

            UpgradeQueue restored = roundTrip(queue);
            QueueEntry entry = restored.entries().get(0);

            assertNull(entry.addedBy(), "自动研究确实没有点按钮的玩家");
            assertEquals(owner, entry.ownerAtEnqueue(),
                    "这个字段丢了，重启后这一项就会被 ownerChanged 判成已变更");
        }

        @Test
        @DisplayName("所有者真的变了：往返后仍能分辨（存的是入队时的值，不是当前值）")
        void ownerAtEnqueueIsSnapshotNotLive() {
            UUID atEnqueue = UUID.randomUUID();
            UpgradeQueue queue = new UpgradeQueue();
            queue.add("x", null, atEnqueue);
            UpgradeQueue restored = roundTrip(queue);

            // 恢复出来的必须是「入队那一刻」的那个 UUID，而不是别的东西。
            assertEquals(atEnqueue, restored.entries().get(0).ownerAtEnqueue());
        }
    }

    // =====================================================================================
    // G. describe
    // =====================================================================================

    @Nested
    @DisplayName("G. describe()：一行说清恢复了几项、丢了几项")
    class Describe {

        @Test
        @DisplayName("描述串同时含恢复数与丢弃数")
        void describesCounts() {
            String text = UpgradeQueueCodec.describe(
                    new UpgradeQueueCodec.DecodeResult(
                            List.of(new QueueEntry("a", 0L, null, null)),
                            List.of(new UpgradeQueueCodec.DroppedEntry(1, "x"))));
            assertTrue(text.contains("1"), "应含恢复数");
            assertTrue(text.contains("丢弃"), "应含丢弃提示：" + text);
        }

        @Test
        @DisplayName("null 结果不抛 NPE")
        void handlesNull() {
            assertTrue(UpgradeQueueCodec.describe(null).contains("null"));
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    /** 存一次、读一次，返回恢复出来的新队列。 */
    private static UpgradeQueue roundTrip(UpgradeQueue source) {
        MapTagNode root = new MapTagNode();
        UpgradeQueueCodec.encode(root, source);

        UpgradeQueue restored = new UpgradeQueue();
        List<String> dropped = new ArrayList<>();
        UpgradeQueueCodec.decodeInto(root, restored, dropped);
        assertTrue(dropped.isEmpty(), "往返不该丢任何项：" + dropped);
        return restored;
    }
}
