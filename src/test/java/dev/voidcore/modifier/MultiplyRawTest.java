package dev.voidcore.modifier;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 1：{@link MergeRule#MULTIPLY_RAW} 的验收测试。
 *
 * <h2>为什么这个规则必须存在</h2>
 * <p>{@link MergeRule#MULTIPLY} 的实现是 {@code current × (1 + v)}。对于「增强类」因子
 * 这是对的（写 0.5 = +50%），但对「绝对倍率」类因子（间隔剩几成、概率是原来的几成）
 * 会让作者无法从数字上判断结果：</p>
 * <pre>
 * 想让间隔「每级 −10%」：
 *   用 MULTIPLY + v=-0.10  → 0.9 × 0.9 = 0.81  ✓ 但作者写的是负数，反直觉
 *   用 MULTIPLY + v= 0.90  → 1.9 × 1.9 = 3.61  ✗ 间隔变 3.6 倍，且无任何报错
 *   用 MULTIPLY_RAW + v=0.90 → 0.9 × 0.9 = 0.81 ✓ 数值直接可读
 * </pre>
 *
 * <h2>本类的核心断言</h2>
 * <p><b>「两个 0.9，MULTIPLY 给 3.61，MULTIPLY_RAW 给 0.81」</b>。
 * 这条测试的作用不是「验证乘法」，而是把两者的<b>语义鸿沟</b>钉死 ——
 * 将来有人觉得「这俩差不多，删一个吧」时，这里会红并解释为什么不能删。</p>
 */
class MultiplyRawTest {

    private static final String FACTOR = FactorRegistry.THROUGHPUT_INTERVAL_REMAINING;

    // =====================================================================================
    // 1. apply 的语义差异（规则本身）
    // =====================================================================================

    @Nested
    @DisplayName("1. MULTIPLY(1+v) vs MULTIPLY_RAW(v)")
    class ApplySemantics {

        @Test
        @DisplayName("两个 0.9：MULTIPLY 得 3.61，MULTIPLY_RAW 得 0.81（语义鸿沟）")
        void twoNinetiesDifferByMagnitude() {
            // MULTIPLY：base=1.0，两次 ×(1+0.9)=×1.9 → 1.9 × 1.9 = 3.61
            double multiply = 1.0D;
            multiply = MergeRule.MULTIPLY.apply(multiply, 0.9D);
            multiply = MergeRule.MULTIPLY.apply(multiply, 0.9D);
            assertEquals(3.61D, multiply, 1.0E-12D,
                    "MULTIPLY 乘 (1+v)：两个 0.9 会得到 3.61 —— 这就是必须引入 RAW 的原因");

            // MULTIPLY_RAW：base=1.0，两次 ×0.9 → 0.81
            double raw = 1.0D;
            raw = MergeRule.MULTIPLY_RAW.apply(raw, 0.9D);
            raw = MergeRule.MULTIPLY_RAW.apply(raw, 0.9D);
            assertEquals(0.81D, raw, 1.0E-12D,
                    "MULTIPLY_RAW 乘 v：两个 0.9 得到 0.81，是「每级 −10%」的正确结果");
        }

        @Test
        @DisplayName("MULTIPLY + 负值 与 MULTIPLY_RAW + 正值 等价（但后者可读）")
        void negativeMultiplyEqualsRawPercent() {
            // 这两条路径在数学上等价，RAW 的优势只在于「作者写的数就是结果」。
            double viaNegative = 1.0D;
            viaNegative = MergeRule.MULTIPLY.apply(viaNegative, -0.10D);
            viaNegative = MergeRule.MULTIPLY.apply(viaNegative, -0.10D);

            double viaRaw = 1.0D;
            viaRaw = MergeRule.MULTIPLY_RAW.apply(viaRaw, 0.90D);
            viaRaw = MergeRule.MULTIPLY_RAW.apply(viaRaw, 0.90D);

            assertEquals(viaNegative, viaRaw, 1.0E-12D,
                    "0.9 × 0.9 与 (1-0.1) × (1-0.1) 必然相等；"
                            + "RAW 的价值是让数据包里写的 0.9 直接就是倍率");
        }

        @Test
        @DisplayName("单次施加：MULTIPLY(1.0, 0.9)=1.9，RAW(1.0, 0.9)=0.9")
        void singleApplication() {
            assertEquals(1.9D, MergeRule.MULTIPLY.apply(1.0D, 0.9D), 1.0E-12D);
            assertEquals(0.9D, MergeRule.MULTIPLY_RAW.apply(1.0D, 0.9D), 1.0E-12D);
        }
    }

    // =====================================================================================
    // 2. 执行顺序
    // =====================================================================================

    @Nested
    @DisplayName("2. 执行顺序：ADD → MULTIPLY → MULTIPLY_RAW → MIN → MAX → OVERRIDE")
    class Ordering {

        @Test
        @DisplayName("executionOrder 恰为六项且顺序固定（用户 2026-11-29 裁决）")
        void orderIsFixed() {
            assertEquals(
                    List.of(MergeRule.ADD, MergeRule.MULTIPLY, MergeRule.MULTIPLY_RAW,
                            MergeRule.MIN, MergeRule.MAX, MergeRule.OVERRIDE),
                    MergeRule.executionOrder(),
                    "顺序由用户裁决固定：MULTIPLY_RAW 必须紧跟 MULTIPLY、且在 MIN 之前");
        }

        @Test
        @DisplayName("MULTIPLY_RAW 早于 MIN/MAX：否则限制会被乘法放大")
        void rawComesBeforeClampRules() {
            List<MergeRule> order = MergeRule.executionOrder();
            assertTrue(order.indexOf(MergeRule.MULTIPLY_RAW) < order.indexOf(MergeRule.MIN),
                    "MULTIPLY_RAW 必须先于 MIN —— 否则「上限 0.8」会被后续乘法放大成 1.6，限制失效");
            assertTrue(order.indexOf(MergeRule.MULTIPLY_RAW) < order.indexOf(MergeRule.MAX),
                    "同 MIN，对偶");
            assertTrue(order.indexOf(MergeRule.MULTIPLY_RAW) > order.indexOf(MergeRule.ADD),
                    "先加后乘是收益计算的常规语义");
            assertTrue(order.indexOf(MergeRule.MULTIPLY_RAW) < order.indexOf(MergeRule.OVERRIDE),
                    "OVERRIDE 必须最后，它要压过一切");
        }

        @Test
        @DisplayName("executionOrder 覆盖全部枚举值（加新规则忘加顺序会被这条抓住）")
        void orderCoversAllValues() {
            List<MergeRule> order = MergeRule.executionOrder();
            assertEquals(MergeRule.values().length, order.size(),
                    "executionOrder 必须恰好包含全部规则。漏掉某个规则会让它的贡献被静默忽略"
                            + "（FactorMerger 只遍历 executionOrder，不在列表里的规则永远不生效）");
            for (MergeRule rule : MergeRule.values()) {
                assertTrue(order.contains(rule), "规则 " + rule.id() + " 不在执行顺序里");
            }
        }
    }

    // =====================================================================================
    // 3. JSON 解析
    // =====================================================================================

    @Nested
    @DisplayName("3. 数据包 JSON 解析")
    class Parsing {

        @Test
        @DisplayName("id 是 multiply_raw，能被 fromId 解析（区分大小写不敏感）")
        void idParses() {
            assertEquals("multiply_raw", MergeRule.MULTIPLY_RAW.id());
            assertEquals(MergeRule.MULTIPLY_RAW, MergeRule.fromId("multiply_raw"));
            assertEquals(MergeRule.MULTIPLY_RAW, MergeRule.fromId("MULTIPLY_RAW"));
            assertEquals(MergeRule.MULTIPLY_RAW, MergeRule.fromId("Multiply_Raw"));
        }

        @Test
        @DisplayName("multiply 不会被误解析成 multiply_raw，反之亦然")
        void doesNotConfuseWithPlainMultiply() {
            assertEquals(MergeRule.MULTIPLY, MergeRule.fromId("multiply"),
                    "写 multiply 必须得到 MULTIPLY，不能因为前缀相同就串到 RAW");
            assertEquals(MergeRule.MULTIPLY_RAW, MergeRule.fromId("multiply_raw"));
            assertNull(MergeRule.fromId("multiplyraw"),
                    "没有下划线的写法不认识 —— 必须报 INVALID_OP 而不是猜");
        }

        @Test
        @DisplayName("allIds 含六个，诊断信息不会漏掉新规则")
        void allIdsIncludesRaw() {
            List<String> ids = MergeRule.allIds();
            assertEquals(6, ids.size(), "诊断提示里的可用 op 列表应包含全部六种，实际 " + ids);
            assertTrue(ids.contains("multiply_raw"),
                    "漏掉它会让作者看到「可用: add, multiply, min, max, override」"
                            + "却不知道自己该用的规则存在");
        }
    }

    // =====================================================================================
    // 4. 等级展开
    // =====================================================================================

    @Nested
    @DisplayName("4. 等级展开：Phase 3 一次性购买后不再按等级放大")
    class LevelExpansion {

        @Test
        @DisplayName("已购买（level>=1）× 0.9 → 0.9，不论残留等级是几")
        void purchasedContributesOnce() {
            FactorContribution c = FactorContribution.forLevel(
                    FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, 2, "upgrade:test");
            assertNotNull(c);
            assertEquals(0.9D, c.value(), 1.0E-12D,
                    "一次性购买只贡献一份 0.9。旧语义是 0.9^2 = 0.81，已退役");

            assertEquals(0.9D, FactorContribution.forLevel(
                    FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, 3, "s").value(), 1.0E-12D,
                    "残留的 3 级同样只贡献一次 —— 否则旧存档玩家凭空多拿折扣");
        }

        @Test
        @DisplayName("1 级 → 0.9；0 级 → null（未购买）")
        void levelsProgression() {
            assertEquals(0.9D, FactorContribution.forLevel(
                    FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, 1, "s").value(), 1.0E-12D);
            assertNull(FactorContribution.forLevel(
                    FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, 0, "s"),
                    "未购买必须返回 null（不产生贡献）");
        }

        @Test
        @DisplayName("MULTIPLY_RAW 与 MULTIPLY 的展开完全相同（差异只在 apply）")
        void sameAsMultiplyForLevel() {
            for (int level = 1; level <= 4; level++) {
                double raw = FactorContribution.forLevel(
                        FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, level, "s").value();
                double mul = FactorContribution.forLevel(
                        FACTOR, MergeRule.MULTIPLY, 0.9D, level, "s").value();
                assertEquals(mul, raw, 1.0E-12D,
                        "两者在 Phase 3 都退化成「用原值」；"
                                + "差异仍只在 MergeRule.apply（乘 v 还是 1+v）");
            }
        }
    }

    // =====================================================================================
    // 5. 端到端：经 FactorMerger 合并
    // =====================================================================================

    @Nested
    @DisplayName("5. 端到端：interval_remaining 真的用上了 MULTIPLY_RAW")
    class EndToEnd {

        @Test
        @DisplayName("恰好一个因子允许 MULTIPLY_RAW：throughput.interval_remaining")
        void onlyIntervalRemainingAllowsRaw() {
            // Phase 2 放开了这一个因子。它是 MULTIPLY_RAW 存在的**唯一**理由：
            // 「间隔剩几成」是绝对倍率语义，用 MULTIPLY 会得到 ×1.9。
            List<String> allowing = FactorRegistry.all().values().stream()
                    .filter(def -> def.allows(MergeRule.MULTIPLY_RAW))
                    .map(FactorDef::id)
                    .toList();
            assertEquals(List.of(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING), allowing,
                    "应当只有 interval_remaining 允许 MULTIPLY_RAW。"
                            + "若多出别的因子，请确认它确实是「绝对倍率」语义，"
                            + "而不是「增量」被错写成倍率");
        }

        @Test
        @DisplayName("两个节点各 0.9 → 因子值 0.81（不是 3.61）")
        void twoSourcesMultiplyRaw() {
            List<FactorContribution> cs = List.of(
                    new FactorContribution(FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, "a"),
                    new FactorContribution(FACTOR, MergeRule.MULTIPLY_RAW, 0.9D, "b"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertTrue(merged.errors().isEmpty(), "不该有合并错误，实际 " + merged.errors());

            // 起点是因子默认值 1.0（「间隔不变」），不是 20。
            assertEquals(0.81D, merged.get(FACTOR), 1.0E-12D,
                    "1.0 × 0.9 × 0.9 = 0.81。若得到 3.61 说明串成了 MULTIPLY");
        }

        @Test
        @DisplayName("对照：同样两个 0.9 用 MULTIPLY 得 3.61（间隔会变 3.6 倍）")
        void multiplyWouldExplode() {
            // 这条在 Phase 2 之后仍然有意义：它证明「为什么这个因子必须用 RAW」。
            double v = 1.0D;
            v = MergeRule.MULTIPLY.apply(v, 0.9D);
            v = MergeRule.MULTIPLY.apply(v, 0.9D);
            assertEquals(3.61D, v, 1.0E-12D,
                    "1.0 × 1.9 × 1.9 = 3.61 —— 间隔会变成 3.6 倍，荒谬且无报错");
        }

        @Test
        @DisplayName("合并层的乘法语义本身正确（1.0 → 0.81）")
        void rawMergeMathIsCorrect() {
            double v = 1.0D;
            for (int i = 0; i < 2; i++) {
                v = MergeRule.MULTIPLY_RAW.apply(v, 0.9D);
            }
            assertEquals(0.81D, v, 1.0E-12D);
        }
    }
}
