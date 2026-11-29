package dev.voidcore.upgrade.queue.craft;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@link CraftTicket} 的不变式：<b>入口数据合法</b>、<b>状态推进是造新值而非改字段</b>、
 * <b>「占槽」的口径允许 {@code cancelRequested} 单独成立</b>。
 *
 * <h2>为什么 {@code occupiesSlot()} 是这里最重要的一条</h2>
 * <p>它的判据是 {@code state.isActive() || cancelRequested}，两个分支各自独立。
 * 少了 {@code cancelRequested} 那一支就会出现：恢复时状态被强制置成
 * {@link CraftTicketState#UNKNOWN}，玩家明明点过取消、材料还没退回来，
 * 而调度器认为槽空 → 立刻再提一单 → 两单并行改同一份 ME 库存。
 * 这正是 {@code AUTO_UPGRADE_QUEUE_DESIGN.md} §6.2 要防的那个入口。</p>
 *
 * <h2>为什么 {@code withState} / {@code requestCancel} 要断言 {@code assertSame}</h2>
 * <p>两个方法在「没有变化」时返回 {@code this}。这不只是性能问题：
 * 返回新对象会让调用方在「状态其实没变」时也走一遍写路径，日志里出现
 * 一条莫须有的状态变迁。{@code assertSame} 钉住的就是「没变就别造新对象」。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.UUID}、JUnit 与两个待测类。</p>
 */
class CraftTicketTest {

    /** 一张合法的基准单，避免每个用例重复四个字段。 */
    private static CraftTicket sample() {
        return CraftTicket.submitted(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L);
    }

    // =====================================================================================
    // 工厂
    // =====================================================================================

    @Nested
    @DisplayName("submitted()：新单的固定起点")
    class SubmittedFactory {

        @Test
        @DisplayName("状态是 SUBMITTED，且未请求取消")
        void submittedHasRunningState() {
            UUID craftId = UUID.randomUUID();
            CraftTicket ticket = CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L);

            assertEquals(CraftTicketState.SUBMITTED, ticket.state(),
                    "新提交的单必须是 SUBMITTED —— 有任何其它起点就说明状态是从别处继承来的");
            assertFalse(ticket.cancelRequested(), "刚提交就带着「已请求取消」是荒谬的");
            assertEquals(craftId, ticket.craftId(), "craftId 是这张单唯一的稳定身份");
            assertEquals("A", ticket.nodeId());
            assertEquals("minecraft:iron_ingot", ticket.itemId());
            assertEquals(16L, ticket.amount());
        }
    }

    // =====================================================================================
    // 构造器校验
    // =====================================================================================

    @Nested
    @DisplayName("构造器：非法数据在入口就被挡住")
    class ConstructorGuards {

        @Test
        @DisplayName("拒绝 null craftId（NPE）")
        void rejectsNullCraftId() {
            assertThrows(NullPointerException.class,
                    () -> new CraftTicket(null, "A", "minecraft:iron_ingot", 1L,
                            CraftTicketState.SUBMITTED, false),
                    "craftId 是唯一稳定身份，null 会让所有按 id 的查找 silently 失配");
        }

        @Test
        @DisplayName("拒绝 null 与空白 nodeId（两者都是 IAE，不是 NPE）")
        void rejectsNullOrBlankNodeId() {
            // 注意实现用的是 `nodeId == null || nodeId.isBlank()` 组合判断，
            // 所以 null 也走 IAE —— 与 craftId 的 requireNonNull 刻意不同。
            IllegalArgumentException nullNode = assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), null, "minecraft:iron_ingot", 1L,
                            CraftTicketState.SUBMITTED, false),
                    "null nodeId 意味着这单完成时不知道该推进队列的哪一项");
            assertTrue(nullNode.getMessage() != null && nullNode.getMessage().contains("nodeId"),
                    "异常信息要能直接指出是 nodeId 的问题");
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "   ", "minecraft:iron_ingot", 1L,
                            CraftTicketState.SUBMITTED, false),
                    "纯空白同样没有任何可执行语义");
        }

        @Test
        @DisplayName("拒绝 null 与空白 itemId（两者都是 IAE）")
        void rejectsNullOrBlankItemId() {
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "A", null, 1L,
                            CraftTicketState.SUBMITTED, false),
                    "null itemId 不能悄悄通过 —— 否则诊断输出里只剩「16x null」");
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "A", "", 1L,
                            CraftTicketState.SUBMITTED, false),
                    "空 itemId 在面板上是一行无名条目、在日志里没法 grep");
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "A", "   ", 1L,
                            CraftTicketState.SUBMITTED, false),
                    "纯空白同样没有任何可执行语义");
        }

        @Test
        @DisplayName("拒绝 amount <= 0（0 与负数都是上游算错了）")
        void rejectsNonPositiveAmount() {
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 0L,
                            CraftTicketState.SUBMITTED, false),
                    "「合成 0 个」不是需求，放行会让 AE2 收到一张莫名的空单");
            assertThrows(IllegalArgumentException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", -1L,
                            CraftTicketState.SUBMITTED, false),
                    "负数是溢出/算错的信号，必须挡在入口");
        }

        @Test
        @DisplayName("拒绝 null state（NPE）")
        void rejectsNullState() {
            assertThrows(NullPointerException.class,
                    () -> new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 1L,
                            null, false),
                    "null state 会让 occupiesSlot() 在 tick 里 NPE，"
                            + "而「不确定」本来就有专门的 UNKNOWN 可用");
        }

        @Test
        @DisplayName("边界：amount = 1 合法，且 amount 是 long 口径")
        void acceptsMinimumAmount() {
            CraftTicket one = new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 1L,
                    CraftTicketState.SUBMITTED, false);
            assertEquals(1L, one.amount(), "1 个是合法下界，不能被「必须 > 0」写成 >= 2");
        }
    }

    // =====================================================================================
    // withState
    // =====================================================================================

    @Nested
    @DisplayName("withState：换状态、其余字段原样带过去")
    class WithState {

        @Test
        @DisplayName("换状态后 craftId / nodeId / itemId / amount / cancelRequested 都不变")
        void preservesOtherFields() {
            CraftTicket before = sample();
            CraftTicket after = before.withState(CraftTicketState.DONE);

            assertEquals(CraftTicketState.DONE, after.state(), "只有 state 应该改变");
            assertEquals(before.craftId(), after.craftId(), "身份不能因状态推进而变 —— "
                    + "变了就等于换了一张单，落盘恢复会找不到它");
            assertEquals(before.nodeId(), after.nodeId());
            assertEquals(before.itemId(), after.itemId());
            assertEquals(before.amount(), after.amount(), "账目字段不能因状态推进而丢");
            assertEquals(before.cancelRequested(), after.cancelRequested(),
                    "cancelRequested 与 state 是两份独立信息，withState 不得顺手改它");
        }

        @Test
        @DisplayName("传入相同状态时返回 this（assertSame，不造新对象）")
        void sameStateReturnsThis() {
            CraftTicket ticket = sample();
            assertSame(ticket, ticket.withState(ticket.state()),
                    "无变化时返回 this：否则调用方会在「状态其实没变」时也写一次日志与落盘");
        }

        @Test
        @DisplayName("状态确实改变时返回的是新对象（值语义不可变）")
        void differentStateReturnsNew() {
            CraftTicket ticket = sample();
            assertNotSame(ticket, ticket.withState(CraftTicketState.UNKNOWN),
                    "真正的状态推进必须造新值 —— record 不可变，原地改会让跨 tick 持有的快照被篡改");
        }
    }

    // =====================================================================================
    // requestCancel
    // =====================================================================================

    @Nested
    @DisplayName("requestCancel：只标记意向，不结束这一单")
    class RequestCancel {

        @Test
        @DisplayName("调用后 cancelRequested=true 且 state=CANCEL_REQUESTED")
        void marksBothFlags() {
            CraftTicket cancelling = sample().requestCancel();
            assertTrue(cancelling.cancelRequested(),
                    "玩家点过取消这件事必须留在单上 —— 它不能因为一次状态重算就丢掉");
            assertEquals(CraftTicketState.CANCEL_REQUESTED, cancelling.state(),
                    "状态同步推进，界面才能显示「取消中」");
        }

        @Test
        @DisplayName("幂等：连续调用两次，第二次返回 this（assertSame）")
        void isIdempotent() {
            CraftTicket once = sample().requestCancel();
            CraftTicket twice = once.requestCancel();
            assertSame(once, twice,
                    "重复请求取消必须无副作用：AE2 取消路径可能把同一意向送达两次");
        }
    }

    // =====================================================================================
    // occupiesSlot
    // =====================================================================================

    @Nested
    @DisplayName("occupiesSlot：state.isActive() 或 cancelRequested 任一为真即占槽")
    class OccupiesSlot {

        @Test
        @DisplayName("SUBMITTED / CANCEL_REQUESTED 都占槽（两段式取消的核心）")
        void activeStatesOccupy() {
            assertTrue(sample().occupiesSlot(), "在跑的单当然占槽");
            assertTrue(sample().requestCancel().occupiesSlot(),
                    "已请求取消但仍占槽：材料还没退回网络，此刻放行新单就是两条账并行");
        }

        @Test
        @DisplayName("UNKNOWN 占槽（无论是否点过取消）—— 恢复后绝不能让槽看起来是空的")
        void unknownAlwaysOccupies() {
            CraftTicket cancelled = new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.UNKNOWN, true);
            assertTrue(cancelled.occupiesSlot(),
                    "玩家点过取消 → 必须占槽：恢复路径会把状态强制成 UNKNOWN，"
                            + "若这一支缺失，玩家点了一次完全没生效的按钮");

            // 【2026-12-02 修正】原先这里断言「UNKNOWN 且未请求取消 → 不占槽」。
            // 那个断言与 restore() 的实际用法冲突：restore 把**所有**单强制成 UNKNOWN，
            // 于是恢复一张普通在跑的单之后槽位就是空的 → 调度器立刻重复提交。
            // 现在 UNKNOWN 一律占槽，理由见 CraftTicketState 的注释。
            CraftTicket plain = new CraftTicket(UUID.randomUUID(), "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.UNKNOWN, false);
            assertTrue(plain.occupiesSlot(),
                    "UNKNOWN 即使没点取消也占槽：它是「结论还没到」，保守等待优于误判放行");
        }

        @Test
        @DisplayName("DONE / CANCELED 一律不占槽（终局即让出）")
        void terminalDoesNotOccupy() {
            assertFalse(sample().withState(CraftTicketState.DONE).occupiesSlot(),
                    "终局必须立刻让出槽位，否则队列永远卡在「等一张已结束的单」");
            assertFalse(sample().withState(CraftTicketState.CANCELED).occupiesSlot(),
                    "取消后中间产物由 CPU 稍后 dump 回网，槽位不该被它长期占住");
            // 即使是「点过取消 + 已终局」也必须让槽：否则 activeTicket() 会返回一张已 DONE 的单，
            // 而调用方极易假设「activeTicket() 非 null 就等于还在跑」。
            assertFalse(sample().requestCancel().withState(CraftTicketState.CANCELED).occupiesSlot(),
                    "已请求取消 + 终局 → 仍要让槽，终局优先");
        }
    }

    // =====================================================================================
    // 翻译与诊断
    // =====================================================================================

    @Nested
    @DisplayName("toActiveCraft() / describe()")
    class Rendering {

        @Test
        @DisplayName("toActiveCraft() 字段映射正确，且不含 craftId（那是内部身份）")
        void toActiveCraftMapsFields() {
            UUID craftId = UUID.randomUUID();
            CraftTicket ticket = new CraftTicket(craftId, "A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.CANCEL_REQUESTED, true);

            CraftTicket.ActiveCraftView view = ticket.toActiveCraft();
            assertEquals("A", view.nodeId(), "nodeId 让调度器知道推进队列的哪一项");
            assertEquals("minecraft:iron_ingot", view.itemId());
            assertEquals(16L, view.amount());
            assertTrue(view.cancelRequested(),
                    "cancelRequested 必须原样透传：界面据此显示「取消中」，planner 据此拒绝 Execute");
        }

        @Test
        @DisplayName("describe() 同时含 craftId 与 nodeId，且取消态带明确后缀")
        void describeContainsIdentity() {
            UUID craftId = UUID.randomUUID();
            CraftTicket ticket = new CraftTicket(craftId, "node-A", "minecraft:iron_ingot", 16L,
                    CraftTicketState.SUBMITTED, false);
            String text = ticket.describe();

            assertTrue(text.contains(craftId.toString()),
                    "日志里没有 craftId 就无法与 AE2 侧的 getCraftingID 对上账");
            assertTrue(text.contains("node-A"), "没有 nodeId 就不知道这一单是为哪一项下的");
            assertFalse(text.contains("已请求取消"), "未请求取消时不该出现取消后缀");

            String cancelling = ticket.requestCancel().describe();
            assertTrue(cancelling.contains("已请求取消"),
                    "取消中的单在日志里必须一眼可辨，否则排查「点了没反应」时看不出状态");
        }
    }
}
