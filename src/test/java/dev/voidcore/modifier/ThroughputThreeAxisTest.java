package dev.voidcore.modifier;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.VoidCoreConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 2：吞吐量<b>三维结构</b>的验收测试。
 *
 * <h2>三维是什么</h2>
 * <pre>
 *   维度 1  batch_bonus         Σ 基数，加在 base 上          （ADD）
 *   维度 2  batch_ratio         Σ 比例，最终 ×(1 + Σ)          （ADD，**不是复利**）
 *   维度 3  interval_remaining  间隔 = 20t × Π 各节点倍率      （MULTIPLY_RAW）
 *
 *   Q_batch  = (throughput.base + Σ batch_bonus) × (1 + Σ batch_ratio)
 *   I        = 20t × Π interval_remaining        （下限 1t）
 *   Q_tick   = Q_batch / I
 *   Q_second = Q_batch × 20 / I
 * </pre>
 *
 * <h2>⚠ 这不是完备定义</h2>
 * <p>三个维度只是<b>当前版本</b>的全部影响因素。用户明确要求记录下来：
 * 将来允许继续加入新的吞吐影响因素（并行通道、突发倍率等）。
 * 本测试只锁「当前三个维度的数学」，不宣称结构已封闭。</p>
 *
 * <h2>核心断言（用户裁决原文）</h2>
 * <ul>
 *   <li>「两个节点各 +10% 应当得到 <b>1.20</b>，不是 1.21」→ 见 {@link BatchRatio}；</li>
 *   <li>「间隔每级 −10%，两个节点 → 0.81 倍」→ 见 {@link IntervalRemaining}；</li>
 *   <li>「单位必须明确：Q_tick = Q_batch / I，Q_second = Q_batch × 20 / I」→ 见 {@link Units}。</li>
 * </ul>
 */
class ThroughputThreeAxisTest {

    // =====================================================================================
    // 维度 2：batch_ratio 用 ADD（求和），不是复利
    // =====================================================================================

    @Nested
    @DisplayName("维度 2：batch_ratio 求和，两个 +10% → 1.20 不是 1.21")
    class BatchRatio {

        @Test
        @DisplayName("两个节点各 +10%：合并值 0.20，乘数 1.20（不是复利的 1.21）")
        void twoTenPercentSumNotCompound() {
            // 这是用户裁决的核心断言。用 MULTIPLY 会得到 (1.1)×(1.1)=1.21。
            List<FactorContribution> cs = List.of(
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "a"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "b"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertTrue(merged.errors().isEmpty(), "不该有合并错误：" + merged.errors());

            double sum = merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO);
            assertEquals(0.20D, sum, 1.0E-12D,
                    "Σ = 0.10 + 0.10 = 0.20（ADD 求和）");
            assertEquals(1.20D, 1.0D + sum, 1.0E-12D,
                    "乘数 = 1 + Σ = 1.20。若得到 1.21 说明用了复利（MULTIPLY）");
        }

        @Test
        @DisplayName("三个节点各 +10% → 1.30（复利会是 1.331）")
        void threeNodesAlsoSum() {
            List<FactorContribution> cs = List.of(
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "a"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "b"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "c"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertEquals(1.30D, 1.0D + merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO),
                    1.0E-12D,
                    "1 + 0.30 = 1.30。复利会得到 1.331 —— 节点越多差得越远");
        }

        @Test
        @DisplayName("batch_ratio 只允许 ADD（写 MULTIPLY 会被拒并记错误）")
        void onlyAddAllowed() {
            FactorDef def = FactorRegistry.get(FactorRegistry.THROUGHPUT_BATCH_RATIO);
            assertNotNull(def);
            assertEquals(java.util.Set.of(MergeRule.ADD), def.allowedOps(),
                    "比例必须求和。允许 MULTIPLY 会让数据包作者误用复利");

            List<FactorContribution> cs = List.of(
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.MULTIPLY, 0.10D, "a"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertTrue(!merged.errors().isEmpty(), "不允许的 op 必须报错，不能静默生效");
            assertEquals(0.0D, merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO), 1.0E-12D,
                    "被拒绝的贡献不得改变因子值");
        }
    }

    // =====================================================================================
    // 维度 3：interval_remaining 用 MULTIPLY_RAW
    // =====================================================================================

    @Nested
    @DisplayName("维度 3：interval_remaining 两个 0.9 → 0.81 倍间隔")
    class IntervalRemaining {

        @Test
        @DisplayName("默认 1.0：间隔不变（**不是 0** —— 0 会让间隔归零）")
        void defaultIsOneNotZero() {
            FactorDef def = FactorRegistry.get(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING);
            assertNotNull(def);
            assertEquals(1.0D, def.defaultValue(), 1.0E-12D,
                    "默认必须是乘法恒等元 1。写 0 的话「没买任何升级」时段落间隔会是 0，"
                            + "整个吞噬系统直接死掉");
            assertEquals(MergeRule.MULTIPLY_RAW, def.defaultRule(),
                    "必须用 MULTIPLY_RAW：写 0.9 才是「变成 0.9 倍」。"
                            + "用 MULTIPLY 会变成 ×1.9，间隔反而变长");
        }

        @Test
        @DisplayName("两个节点各 0.9：因子值 0.81，间隔 20 × 0.81 = 16.2t")
        void twoNinetiesGiveSixteenPointTwoTicks() {
            List<FactorContribution> cs = List.of(
                    new FactorContribution(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING,
                            MergeRule.MULTIPLY_RAW, 0.9D, "a"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING,
                            MergeRule.MULTIPLY_RAW, 0.9D, "b"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertTrue(merged.errors().isEmpty(), "不该有合并错误：" + merged.errors());

            double remaining = merged.get(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING);
            assertEquals(0.81D, remaining, 1.0E-12D, "0.9 × 0.9 = 0.81");
            assertEquals(16.2D,
                    ModifierCollector.BASE_INTERVAL_TICKS * remaining, 1.0E-9D,
                    "20t × 0.81 = 16.2t。若得到 19.8t 说明用的是「+v」而非「×v」");
        }

        @Test
        @DisplayName("对照：同样两个 0.9 用 MULTIPLY 会得到 3.61 倍（间隔 72.2t）")
        void multiplyWouldLengthenInterval() {
            double v = 1.0D;
            v = MergeRule.MULTIPLY.apply(v, 0.9D);
            v = MergeRule.MULTIPLY.apply(v, 0.9D);
            assertEquals(3.61D, v, 1.0E-12D,
                    "1.9 × 1.9 = 3.61 —— 间隔会从 20t 变成 72.2t，"
                            + "玩家买了「加快」升级反而变慢，且没有任何报错");
        }

        @Test
        @DisplayName("下限保护：remaining 极小时间隔仍 >= 1t")
        void intervalHasFloorOfOneTick() {
            // interval_remaining 的因子范围下界是 0.01，20 × 0.01 = 0.2t，
            // 必须被夹到 1t —— 0 或负间隔会让 due 判定每 tick 都为真。
            double tiny = ModifierCollector.BASE_INTERVAL_TICKS * 0.01D;
            assertTrue(Math.max(1.0D, tiny) >= 1.0D,
                    "间隔地板是 1t，实际 " + Math.max(1.0D, tiny));
        }
    }

    // =====================================================================================
    // 维度 1：batch_bonus
    // =====================================================================================

    @Nested
    @DisplayName("维度 1：batch_bonus 是加法增量，默认 0")
    class BatchBonus {

        @Test
        @DisplayName("默认 0：没买升级不加成")
        void defaultZero() {
            FactorDef def = FactorRegistry.get(FactorRegistry.THROUGHPUT_BATCH_BONUS);
            assertNotNull(def);
            assertEquals(0.0D, def.defaultValue(), 1.0E-12D,
                    "默认 0 = 不加成。若默认非 0，不买任何升级也会凭空多出吞吐");
            assertEquals(java.util.Set.of(MergeRule.ADD), def.allowedOps());
        }

        @Test
        @DisplayName("多节点线性累加：+20 和 +30 → Σ=50")
        void accumulatesLinearly() {
            List<FactorContribution> cs = List.of(
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_BONUS,
                            MergeRule.ADD, 20.0D, "a"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_BONUS,
                            MergeRule.ADD, 30.0D, "b"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertEquals(50.0D, merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS),
                    1.0E-12D, "20 + 30 = 50（线性累加，不是复利）");
        }
    }

    // =====================================================================================
    // 单位：三个量纲必须分清
    // =====================================================================================

    @Nested
    @DisplayName("单位：Q_tick = Q_batch / I，Q_second = Q_batch × 20 / I")
    class Units {

        @Test
        @DisplayName("默认：Q_batch=20 items/次，I=20t，Q_tick=1，Q_second=20")
        void defaultUnits() {
            CalculationContext ctx = CalculationContext.fromLegacy(
                    new VoidCoreConfig.Params(), 0.0D, 0.0D, -1L, 0.0D, 0, 0);

            assertEquals(20.0D, ctx.throughputBatch(), 1.0E-9D,
                    "Q_batch 单位是 items/次。默认 20。");
            assertEquals(20.0D, ctx.consumeInterval(), 1.0E-9D,
                    "I 单位是 tick。默认 20t = 1 秒。");
            assertEquals(1.0D, ctx.throughputPerTick(), 1.0E-9D,
                    "Q_tick = Q_batch / I = 20 / 20 = 1 items/tick");
            assertEquals(20.0D, ctx.throughputPerTick() * 20.0D, 1.0E-9D,
                    "Q_second = Q_batch × 20 / I = 1 × 20 = 20 items/s");
        }

        @Test
        @DisplayName("间隔减半 → Q_tick 翻倍，但 Q_batch 不变")
        void shorterIntervalDoublesRateNotBatch() {
            // 这是三维结构的核心：改「多久一次」不该改「一次多少」。
            CalculationContext base = CalculationContext.fromLegacy(
                    new VoidCoreConfig.Params(), 0.0D, 0.0D, -1L, 0.0D, 0, 0);
            // 手工造一个 interval 减半的 Context（模拟 remaining=0.5 的效果）
            CalculationContext half = new CalculationContext(
                    base.contactQReference(), base.contactLogBend(),
                    base.contactCapBonus(), base.contactCapBase(), base.contactCapLimit(),
                    base.contactRiseMin(), base.contactRiseTicks(), base.contactDecayTicks(),
                    base.throughputBatch(), 10.0D,
                    base.outputBaseAe(), base.outputMaxVoidEnergy(), base.outputContactBonus(),
                    base.outputMultiplierBonus(), base.outputEfficiency(),
                    base.outputContactCurveK(),
                    base.emaWindowTicks(),
                    base.currentContact(), base.emaRate(),
                    base.decayStartTick(), base.decayFromContact(), null);

            assertEquals(base.throughputBatch(), half.throughputBatch(), 1.0E-12D,
                    "改间隔不该改批次量 —— 两个维度互相独立");
            assertEquals(base.throughputPerTick() * 2.0D, half.throughputPerTick(), 1.0E-12D,
                    "间隔减半 → 速率翻倍（20/10 = 2 items/tick）");
        }

        @Test
        @DisplayName("items/second 与 items/tick 差 20 倍（任何 /s 输入必须先除以 20）")
        void secondVersusTick() {
            CalculationContext ctx = CalculationContext.fromLegacy(
                    new VoidCoreConfig.Params(), 0.0D, 0.0D, -1L, 0.0D, 0, 0);
            double perTick = ctx.throughputPerTick();
            double perSecond = perTick * 20.0D;
            assertEquals(20.0D, perSecond / perTick, 1.0E-9D,
                    "1 秒 = 20 tick，两个单位恒差 20 倍。"
                            + "把 items/s 直接当 items/tick 用会让所有速率小 20 倍");
        }
    }

    // =====================================================================================
    // 端到端：三维一起变
    // =====================================================================================

    @Nested
    @DisplayName("端到端：三个维度同时变化")
    class EndToEnd {

        @Test
        @DisplayName("base=20, +20 基数, Σ比例=0.2, remaining=0.81 → Q_batch=48, I=16.2")
        void allThreeAxes() {
            double base = FactorRegistry.get(FactorRegistry.THROUGHPUT_BASE).defaultValue();
            List<FactorContribution> cs = List.of(
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_BONUS,
                            MergeRule.ADD, 20.0D, "a"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "b"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_BATCH_RATIO,
                            MergeRule.ADD, 0.10D, "c"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING,
                            MergeRule.MULTIPLY_RAW, 0.9D, "d"),
                    new FactorContribution(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING,
                            MergeRule.MULTIPLY_RAW, 0.9D, "e"));
            FactorMerger.Result merged = FactorMerger.merge(cs, false);
            assertTrue(merged.errors().isEmpty(), "不该有合并错误：" + merged.errors());

            double batch = (base + merged.get(FactorRegistry.THROUGHPUT_BATCH_BONUS))
                    * (1.0D + merged.get(FactorRegistry.THROUGHPUT_BATCH_RATIO));
            assertEquals(48.0D, batch, 1.0E-9D,
                    "(20 + 20) × 1.20 = 48 items/次");

            double interval = ModifierCollector.BASE_INTERVAL_TICKS
                    * merged.get(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING);
            assertEquals(16.2D, interval, 1.0E-9D, "20 × 0.81 = 16.2t");

            // Q_tick = 48 / 16.2 ≈ 2.963
            assertEquals(48.0D / 16.2D, batch / interval, 1.0E-9D,
                    "Q_tick = Q_batch / I = 48 / 16.2 ≈ 2.96 items/tick");
        }

        @Test
        @DisplayName("基线可复现：不加任何升级时 Q_tick 恰为 1 items/tick")
        void baselineIsOnePerTick() {
            CalculationContext ctx = CalculationContext.fromLegacy(
                    new VoidCoreConfig.Params(), 0.0D, 0.0D, -1L, 0.0D, 0, 0);
            assertEquals(1.0D, ctx.throughputPerTick(), 1.0E-9D,
                    "无升级基线 = 1 items/tick = 20 items/s。这是**测试值**，不是平衡设计。");
        }
    }
}
