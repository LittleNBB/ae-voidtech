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
 * 守护合成提交门禁：阶段 3 起它<b>不再是一道写死的常量</b>，而是三条真实条件。
 *
 * <h2>阶段 2A → 阶段 3 的语义变化（这个文件因此被重写）</h2>
 * <p>阶段 2A 时 {@code SUBMIT_GATE_OPEN} 是 {@code static final false}，于是
 * {@code register()} 在门禁关着时<b>抛 IllegalStateException</b>，
 * 而 {@code canAcceptSubmission()} 恒为 {@code false}。那时的承诺是
 * 「绝不向 AE2 提交真实合成单」—— 一个编译期事实。</p>
 *
 * <p>阶段 2B 的持久化产物缓冲区（{@code CraftIngestBuffer}）与提交前复核
 * （{@link CraftSubmitGate}）就位后，那道常量<b>被删除</b>了。现在守住安全的是
 * 三条会真的返回 {@code false} 的条件：</p>
 * <ol>
 *   <li>没有活动单（串行策略）；</li>
 *   <li>产物缓冲区为空（否则新旧产物混账，永远说不清归属）；</li>
 *   <li>（由 {@link CraftSubmitGate} 另行确认的）恢复已完成、网格可用等。</li>
 * </ol>
 *
 * <p><b>这个文件的价值反而变高了</b>：常量 {@code false} 时「恒 false」是白送的，
 * 而现在每一条都有真实的输入维度，可以逐条钉住。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.UUID}、JUnit 与待测类。</p>
 */
class CraftTicketRegistryGateTest {

    /** 造一张落盘单：已提交、未请求取消。 */
    private static CraftTicket persistedRunning(UUID craftId) {
        return CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L);
    }

    // =====================================================================================
    // register：不再抛异常，但仍守住串行策略
    // =====================================================================================

    @Nested
    @DisplayName("register()：门禁常量已删除，串行策略仍生效")
    class RegisterIsGatedByActiveTicket {

        @Test
        @DisplayName("空表 + 无活动单 → register() 成功（阶段 3：真实提交已开放）")
        void registerSucceedsWhenIdle() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();

            assertTrue(registry.register(persistedRunning(craftId)),
                    "阶段 3 起真实提交已开放：空表且无活动单时 register 必须成功 —— "
                            + "否则 QueueExecutor 发起的第一单永远登记不上");
            assertTrue(registry.hasActiveTicket(), "登记后活动槽被占（串行策略的载体）");
            assertEquals(1, registry.allTickets().size());
            assertEquals(CraftTicketState.SUBMITTED,
                    registry.activeTicket().state(),
                    "register 不重置状态：SUBMITTED 是「AE2 那边确实有一单在跑」的表达");
        }

        @Test
        @DisplayName("register(null) 抛 NPE（参数校验先于任何状态判断）")
        void registerNullTicketThrowsNpe() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertThrows(NullPointerException.class,
                    () -> registry.register(null),
                    "null ticket 是调用方的编程错误，必须与业务拒绝区分开");
        }

        @Test
        @DisplayName("同 craftId 第二次 register → false，且不覆盖第一条")
        void registerIsIdempotent() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();

            assertTrue(registry.register(persistedRunning(craftId)));
            // 第二张用同 craftId 但不同 nodeId：若被接受，产物的归属就说不清了。
            assertFalse(registry.register(
                            CraftTicket.submitted(craftId, "B", "minecraft:gold_ingot", 8L)),
                    "同 craftId 的第二次登记必须拒绝：并存的同 id 单会互相顶替产物归属");
            assertEquals("A", registry.allTickets().get(0).nodeId(),
                    "第一条不被覆盖");
        }

        @Test
        @DisplayName("已有活动单时 register 第二张 → false（串行策略在登记表这一侧）")
        void secondActiveTicketRejected() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertTrue(registry.register(persistedRunning(UUID.randomUUID())));

            // 已有活动单 → 另一张（不同 craftId）也必须被拒。
            assertFalse(registry.register(
                            CraftTicket.submitted(UUID.randomUUID(), "B", "minecraft:gold_ingot", 8L)),
                    "一台核心最多一单：这是 CraftTicketRegistry 的最后一道串行闸门，"
                            + "它必须在提交路径的复核之后仍然独立成立");
            assertEquals(1, registry.allTickets().size(), "第二张不许进表");
        }
    }

    // =====================================================================================
    // canAcceptSubmission：三条真实条件
    // =====================================================================================

    @Nested
    @DisplayName("canAcceptSubmission()：三条条件都是真的判定，不再是常量")
    class SubmissionGate {

        @Test
        @DisplayName("空表 + 缓冲区空 → true（阶段 3 的「可以提交」状态）")
        void idleAndEmptyBufferAllows() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            assertTrue(registry.canAcceptSubmission(true),
                    "没有任何阻塞条件时必须允许提交 —— 否则真实合成永远不会发生");
        }

        @Test
        @DisplayName("缓冲区非空 → false（新产物会与旧产物混账）")
        void bufferNonEmptyAlwaysRejects() {
            CraftTicketRegistry empty = new CraftTicketRegistry();
            assertFalse(empty.canAcceptSubmission(false),
                    "缓冲区按 itemId 聚合、不记录归属：此刻提交新单会让新旧产物的账"
                            + "永久混在一起，再也说不清哪件属于哪一单");

            CraftTicketRegistry occupied = new CraftTicketRegistry();
            occupied.restore(persistedRunning(UUID.randomUUID()));
            assertFalse(occupied.canAcceptSubmission(false),
                    "有活动单 + 缓冲区非空同样是 false（两条条件同时不成立）");
        }

        @Test
        @DisplayName("已有活动单 → false（串行策略）")
        void activeTicketRejects() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            registry.restore(persistedRunning(UUID.randomUUID()));

            assertTrue(registry.hasActiveTicket(), "前提：确实已有一张占槽的单");
            assertFalse(registry.canAcceptSubmission(true),
                    "缓冲区为空也不行：串行策略与缓冲区是两条独立的规则");
        }

        @Test
        @DisplayName("第三条条件严格更强：canAcceptSubmission(false) ⊑ canAcceptSubmission()")
        void thirdGateIsStrictlyStronger() {
            CraftTicketRegistry idle = new CraftTicketRegistry();
            assertTrue(!idle.canAcceptSubmission(false) || idle.canAcceptSubmission(),
                    "带缓冲区检查的版本必须蕴含不带检查的版本（否则说明两者判据不同源）");

            CraftTicketRegistry occupied = new CraftTicketRegistry();
            occupied.restore(persistedRunning(UUID.randomUUID()));
            assertTrue(!occupied.canAcceptSubmission(false) || occupied.canAcceptSubmission());
        }

        @Test
        @DisplayName("两条判据只在缓冲区这一维上不同")
        void gatesDifferOnlyOnBufferState() {
            CraftTicketRegistry registry = new CraftTicketRegistry();

            assertEquals(registry.canAcceptSubmission(),
                    registry.canAcceptSubmission(true),
                    "缓冲区为空时，带/不带缓冲区检查的结果必须一致 —— "
                            + "否则说明两条方法里还有第三条隐藏判据");

            assertTrue(!registry.canAcceptSubmission(false) || registry.canAcceptSubmission(),
                    "缓冲区非空只可能让结果更严，绝不可能更宽松");
        }
    }

    // =====================================================================================
    // restore：不受提交门禁影响
    // =====================================================================================

    @Nested
    @DisplayName("restore()：与提交门禁无关，且状态被强制成 UNKNOWN")
    class RestoreIsNotGated {

        @Test
        @DisplayName("restore() 不抛异常（恢复路径不能被任何门禁挡住）")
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
            registry.restore(new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.CANCEL_REQUESTED, true));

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
            assertFalse(registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                            CraftTicketState.CANCEL_REQUESTED, true)),
                    "同 craftId 的第二次恢复必须被拒绝：并存的同 id 单会互相顶替产物归属");
            assertEquals(1, registry.allTickets().size(), "不许追加第二条");
            assertEquals(CraftTicketState.UNKNOWN, registry.allTickets().get(0).state(),
                    "第一条记录不被第二次恢复覆盖");
            assertFalse(registry.allTickets().get(0).cancelRequested(),
                    "同上：首次记录的 cancelRequested=false 必须保住");
        }

        @Test
        @DisplayName("恢复后活动槽 —— 已请求取消的单占槽（hasActiveTicket=true）")
        void restoredCancelRequestedTicketOccupiesSlot() {
            CraftTicketRegistry registry = new CraftTicketRegistry();
            UUID craftId = UUID.randomUUID();
            registry.restore(new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.CANCEL_REQUESTED, true));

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
