package dev.voidcore.upgrade.queue.craft;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护阶段 2A 的<b>硬门禁</b>：{@code SUBMIT_GATE_OPEN = false} 时，
 * 「绝不向 AE2 提交真实合成单」这条承诺必须有可执行的证据。
 *
 * <h2>为什么 {@code register()} 必须抛异常而不是返回 false</h2>
 * <p>返回 {@code false} 会被调用方当成「这一单没登记上，稍后重试」，
 * 而真相是「整条提交路径根本不该被走到」。用 {@code IllegalStateException}
 * 把编程错误炸在开发期，比在玩家存档里悄悄产生一单真实合成要便宜得多。</p>
 *
 * <h2>为什么 {@code restore()} 不受门禁限制</h2>
 * <p>它不发起任何 AE2 操作，只是把「上次已经提交过的单」重新登记进内存。
 * 若它也拒收，重启后就无法重建活动槽，这颗核心会永久卡在「我以为有一单在跑」。</p>
 *
 * <h2>本类同时记录一条<b>待人工确认</b>的行为矛盾</h2>
 * <p>{@code restore()} 强制把状态改成 {@link CraftTicketState#UNKNOWN}，
 * 而 {@link CraftTicket#occupiesSlot()} 的判据是
 * {@code state.isActive() || cancelRequested}。两者相交的结果是：
 * 恢复一张<b>未请求取消</b>的单（{@code cancelRequested=false}）后
 * {@code hasActiveTicket()} 为 <b>{@code false}</b> —— 这与 {@code restore()}
 * 自身 javadoc 里「恢复后 {@code hasActive} 为真，调度器就不会再提交」的说法相反。
 * 本类按<b>代码实际行为</b>断言（测试必须能跑通），并在报告里单列为待决项。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.UUID}、JUnit 与三个待测类。</p>
 */
class CraftTicketRegistryGateTest {

    /** 造一张「上次已提交、玩家已点过取消」的落盘单 —— 它是唯一能占槽的恢复形态。 */
    private static CraftTicket persistedWithCancel(UUID craftId) {
        return new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                CraftTicketState.CANCEL_REQUESTED, true);
    }

    /** 造一张最普通的落盘单：已提交、未请求取消。 */
    private static CraftTicket persistedRunning(UUID craftId) {
        return CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L);
    }

    // =====================================================================================
    // register：门禁关闭时抛
    // =====================================================================================

    @Nested
    @DisplayName("register()：门禁关闭时抛 IllegalStateException")
    class RegisterIsBlocked {

        @Test
        @DisplayName("门禁关闭时 register() 抛 IllegalStateException（2A 的核心承诺）")
        void registerThrowsWhenGateClosed() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            IllegalStateException ex = assertThrows(IllegalStateException.class,
                    () -> registry.register(persistedRunning(UUID.randomUUID())),
                    "静默接受会让「阶段 2A 绝不产生真实合成」这条承诺失效；"
                            + "宁可炸在开发期，也不要在玩家存档里悄悄跑一单真合成");
            assertTrue(ex.getMessage() != null && ex.getMessage().contains("SUBMIT_GATE_OPEN"),
                    "异常信息必须点名门禁常量，让排查的人一步找到那行 boolean");
            assertFalse(registry.hasActiveTicket(),
                    "抛异常后不能留下任何副作用 —— 半登记状态会让自检从此永久失败");
            assertTrue(registry.allTickets().isEmpty(), "一张都不该被写进去");
        }

        @Test
        @DisplayName("register(null) 抛 NPE（先校验参数，再判断门禁）")
        void registerNullTicketThrowsNpe() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertThrows(NullPointerException.class,
                    () -> registry.register(null),
                    "null ticket 是调用方的编程错误，与「门禁关闭」是两回事，应各自报对");
        }

        @Test
        @DisplayName("canAcceptSubmission() 恒为 false：空表也一样")
        void canAcceptSubmissionAlwaysFalse() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertFalse(registry.canAcceptSubmission(),
                    "空表 + 门禁关 → 仍为 false：门禁是独立于「有没有活动单」的第二道闸");
        }

        @Test
        @DisplayName("canAcceptSubmission() 在已有活动单时更是 false（两道闸门独立）")
        void canAcceptSubmissionFalseWithActiveTicket() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            registry.restore(persistedWithCancel(UUID.randomUUID()));

            assertTrue(registry.hasActiveTicket(), "前提：确实已有一张占槽的单");
            assertFalse(registry.canAcceptSubmission(),
                    "两道闸门任一关闭即拒绝；此处两条同时为假，调用方不得自己复制这套判断");
        }
    }

    // =====================================================================================
    // restore：不受门禁限制
    // =====================================================================================

    @Nested
    @DisplayName("restore()：不受门禁限制，且状态被强制成 UNKNOWN")
    class RestoreIsNotGated {

        @Test
        @DisplayName("restore() 不抛异常（与 register 的关键区别）")
        void restoreDoesNotThrow() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            boolean registered = registry.restore(persistedRunning(UUID.randomUUID()));

            assertTrue(registered, "恢复路径必须可用：它不发起任何 AE2 操作，"
                    + "只是把上次的单一句话重新记进内存");
            assertEquals(1, registry.allTickets().size(), "单确实进了表");
        }

        @Test
        @DisplayName("restore() 把状态强制改成 UNKNOWN —— 即使传入的是 SUBMITTED")
        void restoreForcesUnknown() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedRunning(craftId));

            assertEquals(CraftTicketState.UNKNOWN,
                    registry.allTickets().get(0).state(),
                    "盘上的 done/canceled 是保存瞬间的快照，且 nexus 不持久化 —— "
                            + "恢复时绝不能沿用，否则会把「区块卸载期间完成」误判成未完成");
            assertEquals(craftId, registry.allTickets().get(0).craftId(),
                    "身份必须原样保留：craftId 是跨重启唯一稳定的键");
        }

        @Test
        @DisplayName("restore() 保留 cancelRequested —— 玩家点过的取消不能因恢复而丢失")
        void restoreKeepsCancelRequested() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            registry.restore(persistedWithCancel(UUID.randomUUID()));

            CraftTicket restored = registry.allTickets().get(0);
            assertEquals(CraftTicketState.UNKNOWN, restored.state(), "状态被重置");
            assertTrue(restored.cancelRequested(),
                    "状态可以重算，但「玩家点过取消」是事实，丢了就等于让那个按钮从来没生效");
            assertTrue(restored.occupiesSlot(),
                    "UNKNOWN + cancelRequested → 仍占槽（CraftTicket#occupiesSlot 的关键分支）");
        }

        @Test
        @DisplayName("restore() 幂等：同 craftId 第二次返回 false，且不覆盖已有记录")
        void restoreIsIdempotent() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();

            assertTrue(registry.restore(persistedRunning(craftId)), "第一次登记成功");
            assertFalse(registry.restore(persistedWithCancel(craftId)),
                    "同 craftId 的第二次恢复必须被拒绝：并存的同 id 单会互相顶替产物归属");
            assertEquals(1, registry.allTickets().size(), "不许追加第二条");
            assertEquals(CraftTicketState.UNKNOWN, registry.allTickets().get(0).state(),
                    "第一条记录不被第二次恢复覆盖（状态仍是首次恢复时的 UNKNOWN，"
                            + "而不是第二次那份的 cancelRequested=true）");
            assertFalse(registry.allTickets().get(0).cancelRequested(),
                    "同上：首次记录的 cancelRequested=false 必须保住");
        }

        @Test
        @DisplayName("恢复后活动槽 —— 已请求取消的单占槽（hasActiveTicket=true）")
        void restoredCancelRequestedTicketOccupiesSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(persistedWithCancel(craftId));

            assertTrue(registry.hasActiveTicket(),
                    "这是「恢复后不会重复提交」的证据：槽被占着，调度器就不会再提下一单");
            CraftTicket active = registry.activeTicket();
            assertNotNull(active, "有活动单时 activeTicket() 不该返回 null");
            assertEquals(craftId, active.craftId());
        }

        @Test
        @DisplayName("恢复一张未请求取消的单后 hasActiveTicket() 必须为 true（否则会重复提交）")
        void restoredPlainTicketOccupiesSlot() {
            // 【2026-12-02 修正】这条用例原先钉的是「恢复后 hasActiveTicket() 仍为 false」，
            // 那是代码的真实行为，但**与 restore() 的设计意图相反**，而且危害极大：
            //
            //   restore() 把状态一律强制成 UNKNOWN（盘上的 done/canceled 不可信）；
            //   UNKNOWN.isActive() 当时返回 false；occupiesSlot() 因此为 false；
            //   于是「活动槽看起来是空的」→ 调度器下一轮就提交第二张单 →
            //   与仍在 AE2 里跑的那一单并行，两条账改同一份 ME 库存。
            //
            // 这正是恢复机制本来要防的重复提交。修正方式：把 UNKNOWN 归入活跃侧
            // （CraftTicketState.isActive() 现在对 UNKNOWN 返回 true）。
            // 代价是可能多等一会儿，换的是绝不重复下单。
            CraftTicketRegistry registry = new CraftTicketRegistry();
            registry.restore(persistedRunning(UUID.randomUUID()));

            assertTrue(registry.hasActiveTicket(),
                    "恢复的普通单必须占槽 —— 否则调度器会重复提交，与在飞的那单并行");
            assertNotNull(registry.activeTicket(),
                    "activeTicket() 也要能返回它，否则 QueueContext#activeCraft() 会是 null");
            assertEquals(1, registry.allTickets().size(), "单本身在表里");
        }
    }
}
