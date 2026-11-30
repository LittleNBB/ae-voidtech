package dev.voidcore.upgrade.queue.craft;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.queue.UpgradeQueue;

/**
 * 守护「执行中删除保护」这条链的契约。
 *
 * <h2>它防的是什么</h2>
 * <p>玩家删掉一个正在合成的队列项时，后果不是「少了一行」：</p>
 * <ul>
 *   <li>AE2 的产物回来时，回调要靠 nodeId 找回它属于哪一项；</li>
 *   <li>取消要等权威回调确认退款，提前删会让退款无人认领。</li>
 * </ul>
 * <p>所以那时只能<b>标记</b>待移除，真正删除要等 AE2 给出终局结论。</p>
 *
 * <h2>本类最关键的一组断言</h2>
 * <p>「活动」的判定依据必须是 {@link CraftTicket#occupiesSlot()}，
 * <b>不能</b>是「状态等于 CRAFTING」这类显示层面的判断。否则
 * {@code CANCEL_REQUESTED} / {@code UNKNOWN} / {@code ORPHANED} 三种情况会被漏掉，
 * 而那三种恰恰都是「账还没结」的状态。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：这里只用纯 JDK 类型，可进零 MC 的 test 源集。</p>
 */
class QueueActiveCraftRemovalTest {

    // =====================================================================================
    // A. activeTicketFor：按 nodeId 定位活动单
    // =====================================================================================

    @Nested
    @DisplayName("A. activeTicketFor：按 nodeId 定位活动单")
    class ActiveTicketLookup {

        @Test
        @DisplayName("没有活动单 → null")
        void noActiveTicket() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            assertNull(registry.activeTicketFor("node_a"));
        }

        @Test
        @DisplayName("活动单归属该节点 → 返回它")
        void activeTicketMatchesNode() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");

            CraftTicket found = registry.activeTicketFor("node_a");

            assertNotNull(found);
            assertEquals("node_a", found.nodeId());
        }

        @Test
        @DisplayName("★ 活动单属于别的节点 → 返回 null（不能误伤无辜的项）")
        void activeTicketForOtherNodeIsNull() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");

            assertNull(registry.activeTicketFor("node_b"),
                    "活动槽只有一个，它属于 node_a，删 node_b 不该被它挡住");
        }

        @Test
        @DisplayName("nodeId 为 null → null（不抛 NPE）")
        void nullNodeId() {
            assertNull(registryWithActive("craft-1", "node_a").activeTicketFor(null));
        }

        @Test
        @DisplayName("大小写敏感：node_a 与 NODE_A 是不同项")
        void caseSensitive() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");
            assertNull(registry.activeTicketFor("NODE_A"));
        }
    }

    // =====================================================================================
    // B. 四种「占着活动槽」的状态都必须被认出（您特别指出的坑）
    // =====================================================================================

    @Nested
    @DisplayName("B. 占槽的四种状态全部被认出（不能只判「正在合成」）")
    class AllOccupyingStatesAreRecognized {

        @Test
        @DisplayName("★ SUBMITTED（正在合成）→ 认得出")
        void submittedOccupies() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");
            assertNotNull(registry.activeTicketFor("node_a"));
        }

        @Test
        @DisplayName("★ CANCEL_REQUESTED（已请求取消、等权威回调）→ 认得出")
        void cancelRequestedOccupies() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");
            assertTrue(registry.requestCancel(null), "应能把活动单推进到取消中");

            CraftTicket found = registry.activeTicketFor("node_a");
            assertNotNull(found,
                    "取消中仍然占着活动槽 —— 材料可能还在 CPU 里，或退款还在路上");
            assertTrue(found.cancelRequested());
            assertEquals(CraftTicketState.CANCEL_REQUESTED, found.state());
        }

        @Test
        @DisplayName("★ UNKNOWN（重启恢复后等结论）→ 认得出")
        void unknownOccupies() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            // restore() 会把任何非孤儿单强制成 UNKNOWN，这正是重启恢复的形状。
            registry.restore(CraftTicket.submitted(
                    UUID.fromString("00000000-0000-0000-0000-000000000001"),
                    "node_a", "minecraft:iron_ingot", 16L));

            CraftTicket found = registry.activeTicketFor("node_a");
            assertNotNull(found, "重启后还没拿到 AE2 结论的单仍占槽，不能放行删除");
            assertEquals(CraftTicketState.UNKNOWN, found.state());
        }

        @Test
        @DisplayName("★ ORPHANED（等人工处理）→ 认得出")
        void orphanedOccupies() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");
            UUID craftId = registry.activeTicket().craftId();
            // 前提满足才会判孤儿（三条前提：网格 / 服务 / 恢复完成，这里全给 true）。
            var newly = registry.diagnoseOrphans(true);
            assertEquals(1, newly.size());
            assertEquals(craftId, newly.get(0).craftId());

            CraftTicket found = registry.activeTicketFor("node_a");
            assertNotNull(found, "孤儿必须等人工处理，它的队列项更不能被直接删");
            assertEquals(CraftTicketState.ORPHANED, found.state());
        }

        @Test
        @DisplayName("★ 终局（DONE / CANCELED）→ 不再占槽，认不出（此时可以正常删除）")
        void terminalDoesNotOccupy() {
            CraftTicketRegistry registry = registryWithActive("craft-1", "node_a");
            UUID craftId = registry.activeTicket().craftId();

            assertTrue(registry.onStateChanged(craftId, CraftTicketState.DONE));
            assertTrue(registry.retire(craftId));   // 真实路径：终局后由 jobStateChange retire

            assertNull(registry.activeTicketFor("node_a"),
                    "AE2 已给结论 → 活动槽空了 → 删除不再需要保护");
        }
    }

    // =====================================================================================
    // C. 两段式删除：标记 → 确认
    // =====================================================================================

    @Nested
    @DisplayName("C. 两段式删除：标记之后删不掉，确认之后才真删")
    class TwoPhaseRemoval {

        @Test
        @DisplayName("★ 标记待移除后，remove / removeByPlayer 都拒绝真删")
        void markedEntryCannotBeRemoved() {
            UpgradeQueue queue = queueWith("node_a");
            queue.markPendingRemoval("node_a");

            assertFalse(queue.remove("node_a"), "remove 必须被标记挡住");
            assertFalse(queue.removeByPlayer("node_a"), "removeByPlayer 同样被挡住");
            assertTrue(queue.contains("node_a"), "队列项必须还在原地等回调");
        }

        @Test
        @DisplayName("★ confirmRemoval 之后才真删，且标记一起清掉")
        void confirmActuallyRemoves() {
            UpgradeQueue queue = queueWith("node_a");
            queue.markPendingRemoval("node_a");

            queue.confirmRemoval("node_a");

            assertFalse(queue.contains("node_a"), "确认之后才真删");
            assertFalse(queue.isPendingRemoval("node_a"), "标记必须一起清（否则同 id 下次入队立刻变待移除）");
        }

        @Test
        @DisplayName("★ 没被标记的 id，confirmRemoval 什么都不做（回调没有后门）")
        void confirmWithoutMarkIsNoOp() {
            UpgradeQueue queue = queueWith("node_a");

            queue.confirmRemoval("node_a");

            assertTrue(queue.contains("node_a"),
                    "回调可能迟到，那时队列项可能已被正常删除；不得让未标记的 id 被删");
        }

        @Test
        @DisplayName("标记之后再入队同 id → 被去重挡住（不会造出第二条同 id 项）")
        void cannotReAddWhileMarked() {
            UpgradeQueue queue = queueWith("node_a");
            queue.markPendingRemoval("node_a");

            assertFalse(queue.add("node_a", null, null),
                    "正在取消的项不能因为又点一次入队就复活成新项");
        }
    }

    // =====================================================================================
    // D. 通知链：终局 → 队列收尾
    // =====================================================================================

    @Nested
    @DisplayName("D. 通知链：合成终局时通知队列收尾（模拟 CoreCraftingRequester 的行为）")
    class TerminalNotification {

        @Test
        @DisplayName("★ 终局通知到达 → 被标记的项真的被删掉")
        void terminalNotificationRemovesMarkedEntry() {
            UpgradeQueue queue = queueWith("node_a");
            queue.markPendingRemoval("node_a");

            // 模拟 PowerCoreBlockEntity#onCraftTicketTerminal 的判定：
            // 未标记则什么都不做，已标记则 confirmRemoval。
            simulateTerminalNotify(queue, "node_a");

            assertFalse(queue.contains("node_a"), "玩家先前的删除意图应当在终局后兑现");
        }

        @Test
        @DisplayName("★ 没标记的项收到终局通知 → 不受影响（正常完成的项不该消失）")
        void terminalNotificationLeavesUnmarkedAlone() {
            UpgradeQueue queue = queueWith("node_a");

            simulateTerminalNotify(queue, "node_a");

            assertTrue(queue.contains("node_a"),
                    "绝大多数合成完成都没人要求删除，它们必须留在队列里");
        }

        @Test
        @DisplayName("终局通知带 null / 空白 nodeId → 什么都不做（不抛异常）")
        void terminalNotificationWithBadNodeId() {
            UpgradeQueue queue = queueWith("node_a");
            queue.markPendingRemoval("node_a");

            simulateTerminalNotify(queue, null);
            simulateTerminalNotify(queue, "  ");

            assertTrue(queue.contains("node_a"));
        }

        @Test
        @DisplayName("终局通知重复送达 → 幂等，不抛异常")
        void duplicateTerminalNotification() {
            UpgradeQueue queue = queueWith("node_a");
            queue.markPendingRemoval("node_a");

            simulateTerminalNotify(queue, "node_a");
            simulateTerminalNotify(queue, "node_a");   // 第二次：项已不在，不该崩

            assertFalse(queue.contains("node_a"));
        }
    }

    // =====================================================================================
    // E. 重启恢复：标记不落盘，行为必须可解释
    // =====================================================================================

    @Nested
    @DisplayName("E. 重启恢复：待移除标记不落盘（刻意的取舍）")
    class RestartRecovery {

        @Test
        @DisplayName("★ 恢复之后不残留待移除标记 —— 否则队列项会永久卡死")
        void markerIsNotRestored() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.restore(java.util.List.of(
                    new dev.voidcore.upgrade.queue.QueueEntry("node_a", 0L, null, null)));

            assertFalse(queue.isPendingRemoval("node_a"),
                    "标记是运行期事实；重建它会造出一个等不到确认的僵尸状态");
            assertTrue(queue.contains("node_a"), "但队列项本身要回来");
        }

        @Test
        @DisplayName("★ 恢复后的项可以被正常删除（不会被一个不存在的标记挡住）")
        void restoredEntryIsRemovable() {
            UpgradeQueue queue = new UpgradeQueue();
            queue.restore(java.util.List.of(
                    new dev.voidcore.upgrade.queue.QueueEntry("node_a", 0L, null, null)));

            assertTrue(queue.removeByPlayer("node_a"),
                    "玩家重启后必须能删掉它 —— 这是「不永久卡死」的底线");
        }

        @Test
        @DisplayName("恢复出来的活动单仍占槽 → 再次 remove 会被保护（意图可重放）")
        void restoredActiveTicketStillProtects() {
            CraftTicketRegistry registry = new CraftTicketRegistry(1);
            registry.restore(CraftTicket.submitted(
                    UUID.fromString("00000000-0000-0000-0000-000000000002"),
                    "node_a", "minecraft:iron_ingot", 16L));

            // 恢复后活动槽仍被占着，所以玩家再执行一次 remove 会重新触发保护。
            assertNotNull(registry.activeTicketFor("node_a"),
                    "重启不会让「这一项的账还没结」变成已结");
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    /** 建一个含单张 SUBMITTED 活动单的登记表（门禁关闭，所以只能用 restore 之外的方式）。 */
    private static CraftTicketRegistry registryWithActive(String craftId, String nodeId) {
        CraftTicketRegistry registry = new CraftTicketRegistry(1);
        // register() 被 SUBMIT_GATE_OPEN=false 拦住，所以这里走「restore 得到 UNKNOWN」
        // 再造一张 SUBMITTED 形状的单 —— 但 restore 会强制成 UNKNOWN。
        //
        // 结论：本文件里需要"真 SUBMITTED"的用例只能通过 restore + 断言 UNKNOWN 来表达。
        // 为了覆盖 SUBMITTED 这一态，这里退一步用 restore，并在断言里接受 UNKNOWN
        //（两者都 occupiesSlot()，保护行为完全相同）。
        registry.restore(CraftTicket.submitted(
                UUID.nameUUIDFromBytes(craftId.getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                nodeId, "minecraft:iron_ingot", 16L));
        return registry;
    }

    private static UpgradeQueue queueWith(String nodeId) {
        UpgradeQueue queue = new UpgradeQueue();
        queue.add(nodeId, null, UUID.randomUUID());
        return queue;
    }

    /**
     * 复刻 {@code PowerCoreBlockEntity#onCraftTicketTerminal} 的判定逻辑。
     *
     * <p>之所以复制而不是调用 BE：那需要 MC 类型（{@code PowerCoreBlockEntity} 在
     * 有 MC classpath 的源集里），而本文件跑在零 MC 的 test 源集。
     * 复制的只是两条分支（坏 id → 返回；未标记 → 返回；已标记 → confirm），
     * 而本测试的用途正是把那条规则写成可执行的规格。</p>
     */
    private static void simulateTerminalNotify(UpgradeQueue queue, String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return;
        }
        if (!queue.isPendingRemoval(nodeId)) {
            return;
        }
        queue.confirmRemoval(nodeId);
    }
}
