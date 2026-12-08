package dev.voidcore.upgrade.queue.craft;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 守护「一次只有一个计算」的槽位：{@link CraftCalculationSlot}。
 *
 * <h2>它守的是什么</h2>
 * <p>真实提交是两段式的：{@code beginCraftingCalculation} 立刻返回 Future，
 * 真正的 {@code submitJob} 在若干 tick 之后。这段窗口里 AE2 那边<b>还没有单</b>，
 * 所以 {@link CraftTicketRegistry} 的活动槽是空的 —— 若没有本槽位，
 * 调度器每 20 tick 就会再排一个同款计算。</p>
 *
 * <p>更危险的是<b>过期结果</b>：区块卸载、方块被拆、队列项被删之后，那个 Future
 * 仍可能正常完成并交回一份「看起来完全合法」的 ICraftingPlan。
 * 把 token 设计成单调递增、并在每次 {@code begin} 时分配新的，
 * 就是为了让「迟到」变成可判定的：{@code isCurrent(oldToken)} 必然为 false。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只碰 {@code java.util.UUID} 与 JUnit。</p>
 */
class CraftCalculationSlotTest {

    private static final String NODE = "capbr_1";
    private static final String ITEM = "minecraft:iron_ingot";

    private static CraftCalculationSlot.Attempt begin(CraftCalculationSlot slot,
                                                      long amount, long sequence) {
        return slot.begin(NODE, ITEM, amount, UUID.randomUUID(), sequence, 100L, "grid-a");
    }

    @Nested
    @DisplayName("占用与释放")
    class Occupancy {

        @Test
        @DisplayName("空槽 → begin 成功，槽被占用且 token 为正")
        void beginOccupies() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            assertFalse(slot.hasPending(), "初始必须是空槽");
            assertNull(slot.current(), "空槽的 current 为 null");
            assertEquals(-1L, slot.currentToken(), "空槽的 token 用 -1（不会与任何真实 token 相等）");

            var attempt = begin(slot, 16L, 7L);

            assertNotNull(attempt, "空槽上 begin 必须成功");
            assertTrue(slot.hasPending(), "begin 之后槽被占用");
            assertSame(attempt, slot.current(), "current() 返回刚分配的 attempt");
            assertTrue(attempt.token() > 0L, "token 必须为正（0 留给「未分配」语义）");
            assertTrue(slot.isCurrent(attempt.token()), "新分配的 token 就是当前 token");
        }

        @Test
        @DisplayName("已占用时 begin 返回 null，<b>不覆盖</b>已有计算")
        void secondBeginRejected() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            var first = begin(slot, 16L, 7L);
            assertNotNull(first);

            // 这一步是「一次只有一个计算」的全部保证：绝不允许并行两个。
            assertNull(begin(slot, 8L, 9L),
                    "槽被占用时必须返回 null —— 覆盖会让第一个计算的 token 失效，"
                            + "而它已经在后台跑了");
            assertSame(first, slot.current(), "第一个计算原样保留");
        }

        @Test
        @DisplayName("release 释放槽；之后可以开始新的计算")
        void releaseAllowsNext() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            var first = begin(slot, 16L, 7L);
            assertNotNull(first);

            assertSame(first, slot.release(first.token()), "release 返回被释放的 attempt");
            assertFalse(slot.hasPending(), "释放后槽为空");
            assertFalse(slot.isCurrent(first.token()), "旧 token 不再是当前");

            var second = begin(slot, 8L, 9L);
            assertNotNull(second, "槽空之后必须能开始新的计算");
            assertTrue(second.token() > first.token(), "新 token 必须更大（单调递增）");
        }

        @Test
        @DisplayName("release 一个过期的 token → null，且不动当前计算")
        void releaseStaleTokenIsNoOp() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            var first = begin(slot, 16L, 7L);
            assertNotNull(first);
            slot.release(first.token());

            var second = begin(slot, 8L, 9L);
            assertNotNull(second);

            assertNull(slot.release(first.token()),
                    "迟到的旧结果不能释放当前计算 —— 否则第二个计算会在后台继续跑，"
                            + "而调度器以为槽空了并再排第三个");
            assertSame(second, slot.current(), "当前计算不受影响");
        }
    }

    @Nested
    @DisplayName("过期判定（异步计算的核心风险）")
    class Staleness {

        @Test
        @DisplayName("forceCancel 之后，那个 token 的完成结果必须被判为过期")
        void forceCancelMakesTokenStale() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            var attempt = begin(slot, 16L, 7L);
            assertNotNull(attempt);
            assertTrue(slot.isCurrent(attempt.token()), "前提：刚发起时是当前计算");

            var cancelled = slot.forceCancel();

            assertSame(attempt, cancelled, "forceCancel 返回被作废的 attempt（供日志）");
            assertFalse(slot.hasPending(), "槽已空");
            assertFalse(slot.isCurrent(attempt.token()),
                    "★ 这就是「区块卸载后迟到的 Future 必须被丢弃」的全部机制："
                            + "它的 token 已经不是当前 token 了");
            assertNull(slot.release(attempt.token()),
                    "迟到结果连释放都释放不了（返回 null）—— 调用方据此丢弃它");
        }

        @Test
        @DisplayName("forceCancel 在空槽上是幂等的（返回 null，不改变 total token 序列）")
        void forceCancelOnEmptyIsNoOp() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            assertNull(slot.forceCancel(), "空槽上 forceCancel 返回 null");

            var attempt = begin(slot, 16L, 7L);
            assertNotNull(attempt);
            assertTrue(attempt.token() > 0L, "空槽上的 forceCancel 不该消耗或重置 token 序列");
        }

        @Test
        @DisplayName("★ 槽被清空后重新开始：旧 token 依然过期（token 单调递增，不回收）")
        void tokensAreNeverReused() {
            CraftCalculationSlot slot = new CraftCalculationSlot();

            var first = begin(slot, 16L, 7L);
            assertNotNull(first);
            slot.forceCancel();

            var second = begin(slot, 8L, 9L);
            assertNotNull(second);

            assertFalse(slot.isCurrent(first.token()),
                    "★ 关键：不能用「token == 1 就是当前」这种复用语义 —— "
                            + "否则第一个计算的迟到结果会被误认为第二个计算的结果");
            assertTrue(slot.isCurrent(second.token()));
            assertTrue(second.token() > first.token(), "序号必须单调递增");
        }

        @Test
        @DisplayName("clear() 与 forceCancel() 同为「槽为空」")
        void clearEmptiesSlot() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            var attempt = begin(slot, 16L, 7L);
            assertNotNull(attempt);

            slot.clear();

            assertFalse(slot.hasPending());
            assertFalse(slot.isCurrent(attempt.token()));
        }
    }

    @Nested
    @DisplayName("Attempt 携带的复核事实")
    class AttemptFields {

        @Test
        @DisplayName("attempt 原样保留 nodeId / itemId / amount / sequence / owner / grid")
        void attemptCarriesFacts() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            UUID owner = UUID.randomUUID();

            var attempt = slot.begin(NODE, ITEM, 16L, owner, 7L, 1234L, "grid-a");

            assertNotNull(attempt);
            assertEquals(NODE, attempt.nodeId());
            assertEquals(ITEM, attempt.itemId());
            assertEquals(16L, attempt.amount());
            assertEquals(7L, attempt.sequence(),
                    "sequence 必须记下来：队列项被删后重新入队会换号，"
                            + "复核靠它识破「这已经是另一条意图」");
            assertEquals(owner, attempt.ownerId());
            assertEquals(1234L, attempt.startedTick());
            assertEquals("grid-a", attempt.gridIdentity(),
                    "★ 网格身份必须记下来：线缆拆装 / 网络合并分裂会换 Grid 实例，"
                            + "而旧计划是按另一个网络的库存算的");
        }

        @Test
        @DisplayName("amount <= 0 构造失败（没有缺口就不该有计算）")
        void amountMustBePositive() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                    () -> slot.begin(NODE, ITEM, 0L, null, 0L, 0L, null),
                    "amount <= 0 的计算没有意义：缺口为 0 时根本不该发起");
        }

        @Test
        @DisplayName("describe() 含 token / 数量 / 物品 / 队列项（日志可排查）")
        void describeIsInformative() {
            CraftCalculationSlot slot = new CraftCalculationSlot();
            var attempt = begin(slot, 16L, 7L);
            assertNotNull(attempt);

            String text = attempt.describe();
            assertTrue(text.contains("16"), "必须含数量：" + text);
            assertTrue(text.contains(ITEM), "必须含物品 id：" + text);
            assertTrue(text.contains(NODE), "必须含队列项 id：" + text);
        }
    }
}
