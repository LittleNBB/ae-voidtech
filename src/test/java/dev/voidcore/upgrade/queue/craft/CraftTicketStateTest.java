package dev.voidcore.upgrade.queue.craft;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护 {@link CraftTicketState} 的<b>三分法</b>契约：活动 / 终局 / 刻意的「第三种」未知。
 *
 * <h2>为什么这三条判定值得单独钉死</h2>
 * <p>{@code isActive()} 决定「活动槽是否被占」（进而决定会不会重复提一单），
 * {@code isTerminal()} 决定「能不能从登记表里移除」（进而决定会不会出现
 * 「AE2 还跑着、我方槽位已空」）。两者只要有一处判错，代价都是两条账改同一份 ME 库存。</p>
 *
 * <p>最容易写错的地方正是 {@link CraftTicketState#UNKNOWN}：它<b>既不是</b>
 * 「在跑」<b>也不是</b>「已结束」，而是「我方不知道」。若历史上某次重构把它并入
 * 其中任何一边，都会有一个方向的错误：并进 active 会让一张不知道结局的单永久占槽，
 * 并进 terminal 会让 {@code retire()} 把还活着的单移除、下一轮再提交一张。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：本类只碰 {@code org.junit.jupiter.api} 与本枚举。</p>
 */
class CraftTicketStateTest {

    // =====================================================================================
    // isActive
    // =====================================================================================

    @Nested
    @DisplayName("isActive：只有 SUBMITTED 与 CANCEL_REQUESTED 算「还在跑」")
    class IsActive {

        @Test
        @DisplayName("SUBMITTED 与 CANCEL_REQUESTED 都占着活动槽")
        void activeStates() {
            assertTrue(CraftTicketState.SUBMITTED.isActive(),
                    "已提交的单当然占槽 —— 这是「串行策略」的锚点");
            assertTrue(CraftTicketState.CANCEL_REQUESTED.isActive(),
                    "取消中仍占槽：发出 cancel() 不等于取消已完成，"
                            + "材料还没退回网络，此时放行新单会让两条账改同一份库存");
        }

        @Test
        @DisplayName("DONE / CANCELED 不算「还在跑」，UNKNOWN 算")
        void inactiveStates() {
            assertFalse(CraftTicketState.DONE.isActive(), "已完成当然不再占槽");
            assertFalse(CraftTicketState.CANCELED.isActive(), "已取消同理");
            // 【2026-12-02 修正】原断言是「UNKNOWN 不占槽」，理由是「否则孤儿单会永久占槽」。
            // 但那个理由的代价被低估了：CraftTicketRegistry#restore 会把**所有**恢复的单
            // 强制成 UNKNOWN，于是「恢复一张还在跑的普通单」之后槽位看起来是空的，
            // 调度器下一轮就提交第二单 —— 与仍在 AE2 里跑的那单并行。
            // 那是恢复机制本来要防的重复提交，比「孤儿单多占一会儿」严重得多。
            //
            // 现在的取舍：UNKNOWN 占槽（保守等待），孤儿单的清理留给阶段 2B 的
            // 超时/放弃路径（2A 不产生真实单，因此不存在孤儿）。
            assertTrue(CraftTicketState.UNKNOWN.isActive(),
                    "UNKNOWN 必须占槽：恢复后若让槽，调度器会立刻重复提交");
            // 【2026-12-02 阶段 2B】ORPHANED 同理必须占槽，而且更强：
            // 它是「隔离」，不是「放弃」。系统永不自动离开它，
            // 唯一出口是玩家 /voidcore queue acknowledge-orphan 明确确认。
            assertTrue(CraftTicketState.ORPHANED.isActive(),
                    "ORPHANED 必须占槽：它是隔离态，不是放弃态。"
                            + "若它不占槽，队列就会在玩家毫不知情时继续提交下一单 —— "
                            + "而 AE2 那边可能仍在跑同一单");
        }
    }

    // =====================================================================================
    // isTerminal
    // =====================================================================================

    @Nested
    @DisplayName("isTerminal：只有 DONE 与 CANCELED 有 AE2 的权威结论")
    class IsTerminal {

        @Test
        @DisplayName("DONE 与 CANCELED 是终局")
        void terminalStates() {
            assertTrue(CraftTicketState.DONE.isTerminal(),
                    "终局才能 retire()：否则出现「AE2 还跑着、我方槽位已空」→ 下一轮双单并行");
            assertTrue(CraftTicketState.CANCELED.isTerminal(),
                    "取消也是终局（但材料退回是稍后 tick 的事，与「能不能移除」无关）");
        }

        @Test
        @DisplayName("SUBMITTED / CANCEL_REQUESTED / UNKNOWN 都不是终局")
        void nonTerminalStates() {
            assertFalse(CraftTicketState.SUBMITTED.isTerminal());
            assertFalse(CraftTicketState.CANCEL_REQUESTED.isTerminal(),
                    "「已请求取消」只是意向，AE2 还没确认 —— 此时移除等于假设取消一定成功");
            assertFalse(CraftTicketState.UNKNOWN.isTerminal(),
                    "UNKNOWN 更不能是终局：它表示结论还没到达，移除就是纯猜");
        }
    }

    // =====================================================================================
    // UNKNOWN：刻意的第三态
    // =====================================================================================

    @Nested
    @DisplayName("UNKNOWN：非终局，但按活跃侧处理（保守等待优于误判放行）")
    class UnknownIsNotTerminalButActive {

        @Test
        @DisplayName("UNKNOWN 是 active 但绝不是 terminal")
        void unknownIsActiveButNotTerminal() {
            // 【2026-12-02 修正】原设计把 UNKNOWN 定义成「既非 active 也非 terminal」的第三态，
            // 理由是「并进 active 会让孤儿单永久占槽」。
            //
            // 实际代价算错了：restore() 把所有恢复的单强制成 UNKNOWN，
            // 若 UNKNOWN 不占槽，恢复后槽位就看起来是空的 → 重复提交。
            // 而「孤儿单永久占槽」在阶段 2A 根本不会发生（2A 不产生真实单）。
            //
            // 所以现在的定义是：UNKNOWN 占槽（安全侧），终局清理交给 retire()。
            assertTrue(CraftTicketState.UNKNOWN.isActive(),
                    "必须占槽：恢复后若让槽，调度器会立刻提交第二单，与在飞的那单并行");
            assertFalse(CraftTicketState.UNKNOWN.isTerminal(),
                    "但不能是终局：并进 terminal → retire() 会移除还活着的单，下一轮重复提交");
        }

        @Test
        @DisplayName("枚举恰好 6 个值，且没有任何一个同时既是 active 又是 terminal")
        void statesAreExactlySixAndMutuallyExclusive() {
            // 【2026-12-02 阶段 2B】阶段 2A 时是 5 个值；2B 为「孤儿单隔离」新增了 ORPHANED。
            //
            // 这个哨兵的职责就是**在枚举变多时把人叫醒**——它这次确实叫醒了：
            // 加 ORPHANED 时本用例立即变红，逼我复核了 onStateChanged 与新状态的交互
            // （结论：ORPHANED 必须拒绝自动改写，见 CraftOrphanPolicyTest）。
            // 所以不要为了「让它变绿」而随手改数字：改之前先确认新值的
            // isActive/isTerminal/acceptsAutoTransition 三条语义都被测过。
            assertEquals(6, CraftTicketState.values().length,
                    "枚举值个数被下游的穷尽 switch 依赖；加值必须同时审 onStateChanged 的处理");
            for (CraftTicketState state : CraftTicketState.values()) {
                assertFalse(state.isActive() && state.isTerminal(),
                        state + " 同时被判定为 active 与 terminal —— 两条判定必须互斥，"
                                + "否则「占槽」与「可移除」会同时为真");
            }
        }
    }
}
