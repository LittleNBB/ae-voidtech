package dev.voidcore.logic;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PaymentPlan} 的纯 JDK 单测（零 Minecraft 依赖，可在 test 源集直接跑）。
 *
 * <p>钉住的是<b>标签语义</b>这条回归：一个标签的多个成员是<b>候选</b>，
 * 合计凑够一个总数即算支付 —— 而不是「每个成员各要这么多」。
 * 三条回归场景直接对应修复报告里的验收项。</p>
 */
class PaymentPlanTest {

    /** 按固定库存回答可用量（截断到 {@code atMost}，模拟真实实现的「够问的量就停」）。 */
    private static PaymentPlan.Availability stock(Map<String, Long> amounts) {
        return (itemId, atMost) -> Math.min(amounts.getOrDefault(itemId, 0L), atMost);
    }

    @Nested
    @DisplayName("标签：成员合计")
    class TagMembers {

        /** 标签 {@code #c:ingots/copper ×10}，成员 A、B：4 个 A + 6 个 B = 10 可以支付。 */
        @Test
        @DisplayName("4 个 A + 6 个 B 凑满一个标签的 10 个需求")
        void fourPlusSixFillsTen() {
            PaymentPlan.Need need = PaymentPlan.anyOf(List.of("test:a", "test:b"), 10L);
            PaymentPlan.Result plan = PaymentPlan.plan(
                    List.of(need), stock(Map.of("test:a", 4L, "test:b", 6L)));

            assertTrue(plan.complete(), "合计 10 个必须算付清");
            assertEquals(2, plan.takes().size(), "两个成员各取一笔");
            assertEquals(new PaymentPlan.Take("test:a", 4L), plan.takes().get(0));
            assertEquals(new PaymentPlan.Take("test:b", 6L), plan.takes().get(1));
            assertEquals(10L, plan.takenTotal());
        }

        /** 只有 9 个：缺口恰好 1，不是「两个成员各缺一份」。 */
        @Test
        @DisplayName("合计只有 9 个时缺口恰好为 1")
        void nineLeavesOne() {
            PaymentPlan.Need need = PaymentPlan.anyOf(List.of("test:a", "test:b"), 10L);
            // 候选顺序固定：A 先取满 4，再从 B 取 5
            PaymentPlan.Result plan = PaymentPlan.plan(
                    List.of(need), stock(Map.of("test:a", 4L, "test:b", 5L)));

            assertFalse(plan.complete());
            assertEquals(1, plan.shortfalls().size(), "一条需求只报一条缺口");
            assertEquals(9L, plan.takenTotal(), "A 4 + B 5 = 9");
            assertEquals(1L, plan.deficitTotal(), "总缺口 = 10 - 9 = 1");
            assertEquals(new PaymentPlan.Shortfall("test:a", 1L), plan.shortfalls().get(0),
                    "代表物品取第一个候选");
        }

        /** 一个成员都没有（空标签）不可支付：构造 {@link PaymentPlan.Need} 就必须失败。 */
        @Test
        @DisplayName("没有任何成员 → 构造失败（不可支付，绝不是免费）")
        void emptyTagIsUnpayable() {
            assertThrows(IllegalArgumentException.class,
                    () -> PaymentPlan.anyOf(List.of(), 10L));
            assertThrows(IllegalArgumentException.class,
                    () -> PaymentPlan.anyOf(List.of("  "), 10L));
        }

        /** 同一成员重复出现只算一份（去重），否则总数会被虚高。 */
        @Test
        @DisplayName("重复候选去重")
        void duplicateCandidatesDeduped() {
            PaymentPlan.Need need = PaymentPlan.anyOf(List.of("test:a", "test:a"), 10L);
            assertEquals(List.of("test:a"), need.candidates());
        }
    }

    @Nested
    @DisplayName("具体物品：精确数量")
    class ExactItems {

        /** 预展开路径的精确需求：每个物品各自成一条，数量就是声明的数量。 */
        @Test
        @DisplayName("两个精确物品各自独立结算")
        void exactItemsAggregateIndependently() {
            PaymentPlan.Result plan = PaymentPlan.plan(
                    List.of(PaymentPlan.item("test:a", 4L), PaymentPlan.item("test:b", 6L)),
                    stock(Map.of("test:a", 4L, "test:b", 6L)));

            assertTrue(plan.complete());
            assertEquals(10L, plan.takenTotal());
        }

        /** 缺一个就是缺一个。 */
        @Test
        @DisplayName("精确物品少 1 个 → 缺口 1")
        void exactItemShortByOne() {
            PaymentPlan.Result plan = PaymentPlan.plan(
                    List.of(PaymentPlan.item("test:a", 4L)),
                    stock(Map.of("test:a", 3L)));

            assertFalse(plan.complete());
            assertEquals(new PaymentPlan.Shortfall("test:a", 1L), plan.shortfalls().get(0));
        }
    }

    @Nested
    @DisplayName("边界")
    class Edges {

        /** 零需求仍是零需求：免费节点不能被算成「缺东西」，也不能被算成「付不起」。 */
        @Test
        @DisplayName("空需求 = 免费")
        void emptyNeedsIsFree() {
            PaymentPlan.Result plan = PaymentPlan.plan(List.of(), stock(Map.of()));
            assertTrue(plan.complete());
            assertTrue(plan.takes().isEmpty());
            assertEquals(0L, plan.deficitTotal());
        }

        /** 可用量实现返回负数/超量时不许溢出成「够付」。 */
        @Test
        @DisplayName("异常的可用量被夹到 [0, atMost]")
        void clampsReportedAmount() {
            PaymentPlan.Result negative = PaymentPlan.plan(
                    List.of(PaymentPlan.item("test:a", 2L)), (id, atMost) -> -5L);
            assertFalse(negative.complete());

            PaymentPlan.Result over = PaymentPlan.plan(
                    List.of(PaymentPlan.item("test:a", 2L)), (id, atMost) -> 999L);
            assertEquals(2L, over.takenTotal(), "最多只取需求量");
        }
    }
}
