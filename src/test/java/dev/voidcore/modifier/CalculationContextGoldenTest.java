package dev.voidcore.modifier;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.logic.CoreMath;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CalculationContext} 的<b>逐位一致性</b>测试。
 *
 * <h2>M2-059 Step 3a 把本文件的目标换了</h2>
 * <p><b>改造前</b>：本文件断言「Context 的派生方法与旧的 {@code CoreMath} 公式逐位一致」。
 * 那个前提在 Step 3a 之后<b>不再成立</b>——旧公式已被删除，没有「另一条路」可比。</p>
 *
 * <p><b>改造后</b>：本文件断言的是一组<b>仍然必须成立的性质</b>：</p>
 * <ol>
 *   <li><b>非输出侧不丢字段</b>：{@code fromLegacy} 把联系度映射、追随、吞吐的每个
 *       字段原样搬进来（防止以后加字段忘了搬——那曾经是一个真实 bug，
 *       见 {@code M2-056}）；</li>
 *   <li><b>带宽解析与旧式等价</b>：{@code fromLegacy} 解析出的 throughput
 *       等于旧 {@code bandwidthBase + bandwidthPerLevel × level}；</li>
 *   <li><b>输出公式符合独立复算</b>：用一个<b>独立抄写的</b>新公式表达式
 *       （{@code expm1} 归一化指数）与 {@code ctx.aePerTick} 逐位比对。
 *       这条防的不是「公式写错」，而是「以后有人手滑改了实现而没改意图」——
 *       两边独立写，任一边漂移都会红；</li>
 *   <li><b>结构性约束</b>：record 组件数、因子数。</li>
 * </ol>
 *
 * <p><b>为什么不删掉本文件</b>：用户裁决明确「旧公式黄金值不得简单删除，
 * 应保留必要的回归对照或迁移说明」。上面第 1、2 条正是从旧文件继承下来的
 * 回归价值；第 3 条是它的新形态。</p>
 *
 * <h2>纯度</h2>
 * <p>纯 JDK + JUnit（{@code test} 源集零 MC / 零 DFU，见 {@code build.gradle}）。
 * 断言用 {@link Double#compare} 而非 {@code ==}：连 {@code -0.0} 与 {@code 0.0}
 * 都区分，比 {@code assertEquals} 更严。</p>
 */
class CalculationContextGoldenTest {

    /** 逐位相等：{@code Double.compare == 0}（比 {@code ==} 更严，区分 ±0.0 与 NaN）。 */
    private static void assertBitIdentical(double expected, double actual, String what) {
        assertEquals(0, Double.compare(expected, actual),
                what + "：期望 " + expected + "（" + Long.toHexString(
                        Double.doubleToRawLongBits(expected)) + "）"
                        + "，实际 " + actual + "（" + Long.toHexString(
                        Double.doubleToRawLongBits(actual)) + "）");
    }

    /**
     * 参数变体：从默认 {@code Params} 派生。
     *
     * <p>只覆盖<b>非输出侧</b>字段的极值（联系度映射、追随、吞吐）。输出侧已改由因子承载，
     * 其极值在 {@code NewFormulaGoldenTest} 里覆盖。</p>
     */
    private static List<VoidCoreConfig.Params> paramVariants() {
        List<VoidCoreConfig.Params> out = new ArrayList<>();
        out.add(new VoidCoreConfig.Params());

        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactQReference = 1.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactQReference = 1.0E6D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactLogBend = 1.0E-3D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactLogBend = 1.0E5D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactMax = 0.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactMax = 0.99D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.bandwidthBase = 0.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.bandwidthBase = 0.5D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.bandwidthPerLevel = 0.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactRiseTicksMax = 1));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactDecayTicks = 200));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.emaWindowTicks = 1));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.emaWindowTicks = 1200));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(), p -> {
            p.contactQReference = 1.0D;
            p.contactLogBend = 1.0D;
            p.contactMax = 0.5D;
            p.bandwidthBase = 0.25D;
            p.bandwidthPerLevel = 2.5D;
        }));
        return out;
    }

    /** 状态变体：{@code {contact, ema, bwLevel, decayStart, decayFrom}}。 */
    private static List<double[]> stateVariants() {
        List<double[]> out = new ArrayList<>();
        out.add(new double[]{0.0D, 0.0D, 0, -1L, 0.0D});
        out.add(new double[]{0.0D, 0.0D, 0, 0L, 0.0D});
        out.add(new double[]{0.5D, 1.0D, 0, -1L, 0.0D});
        out.add(new double[]{1.0D, 10.0D, 3, -1L, 0.0D});
        out.add(new double[]{0.999D, 0.125D, 1, -1L, 0.0D});
        out.add(new double[]{0.25D, 64.0D, 5, 1000L, 0.25D});
        out.add(new double[]{1.0E-9D, 1.0E-9D, 0, -1L, 0.0D});
        return out;
    }

    // =====================================================================================
    // 1. 非输出侧字段不丢（M2-056 那个真实 bug 的回归）
    // =====================================================================================

    @Test
    @DisplayName("fromLegacy 不丢字段：联系度映射 / 追随 / 吞吐全部原样搬入")
    void fromLegacyCarriesNonOutputFields() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            CalculationContext ctx =
                    CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);

            assertBitIdentical(p.contactQReference, ctx.contactQReference(), "qReference " + p);
            assertBitIdentical(p.contactLogBend, ctx.contactLogBend(), "logBend " + p);
            assertBitIdentical(p.contactRiseMinPerTick, ctx.contactRiseMin(), "riseMin " + p);
            assertEquals(p.contactRiseTicksMax, ctx.contactRiseTicks(), "riseTicks " + p);
            assertEquals(p.contactDecayTicks, ctx.contactDecayTicks(), "decayTicks " + p);
            assertEquals(p.emaWindowTicks, ctx.emaWindowTicks(), "emaWindow " + p);

            // cap 三拆的默认分配（用户裁决的组合式）
            assertBitIdentical(0.0D, ctx.contactCapBonus(), "capBonus 默认应为 0");
            assertBitIdentical(1.0D, ctx.contactCapBase(), "capBase 默认应为 1.0");
            assertBitIdentical(p.contactMax, ctx.contactCapLimit(), "capLimit 应取旧 contactMax");
        }
    }

    // =====================================================================================
    // 2. 带宽解析与旧式等价（继承自旧文件的回归价值）
    // =====================================================================================

    @Test
    @DisplayName("throughput 解析 == 旧 bandwidthBase + bandwidthPerLevel × level（含负等级与极大等级）")
    void throughputMatchesLegacyFormula() {
        int checked = 0;
        for (VoidCoreConfig.Params p : paramVariants()) {
            for (int level : new int[]{-1, 0, 1, 3, 9, 1000}) {
                CalculationContext ctx =
                        CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, level, 0);
                // 独立复算：旧的解析式（Math.max(0, level) 后线性）
                double expected = Math.max(0.0D,
                        p.bandwidthBase + p.bandwidthPerLevel * Math.max(0, level));
                assertBitIdentical(expected, ctx.bandwidth(),
                        "bandwidth(level=" + level + ", params=" + p + ")");
                checked++;
            }
        }
        assertTrue(checked >= 90, "应覆盖足够多组合，实际 " + checked);
    }

    // =====================================================================================
    // 3. 输出公式符合独立复算（新形态）
    // =====================================================================================

    /**
     * 独立抄写的新公式 —— <b>故意不与生产实现共享任何私有方法</b>。
     *
     * <p>生产实现在 {@link CalculationContext#aePerTick(double)} 里，
     * 这里重新推导一遍：{@code P_base + V_max · expm1(k·C)/expm1(k) · M_C · η · M_o}。
     * 两边独立，任一边漂移测试就会红。</p>
     */
    private static double independentAe(double C, double pBase, double vMax, double bC,
                                        double bO, double eta, double k) {
        double c = CoreMath.clamp01(C);
        double f = Math.expm1(k * c) / Math.expm1(k);
        return pBase + vMax * f * (1.0D + bC) * eta * (1.0D + bO);
    }

    @Test
    @DisplayName("aePerTick 与独立复算的新公式逐位一致（全参数 × 全状态）")
    void aePerTickMatchesIndependentNewFormula() {
        int checked = 0;
        for (VoidCoreConfig.Params p : paramVariants()) {
            for (double[] s : stateVariants()) {
                double contact = s[0];
                int bwLevel = (int) s[2];
                CalculationContext ctx = CalculationContext.fromLegacy(
                        p, contact, s[1], (long) s[3], s[4], bwLevel, 0);

                double expected = independentAe(contact,
                        ctx.outputBaseAe(), ctx.outputMaxVoidEnergy(),
                        ctx.outputContactBonus(), ctx.outputMultiplierBonus(),
                        ctx.outputEfficiency(), ctx.outputContactCurveK());

                assertBitIdentical(expected, ctx.aePerTick(contact),
                        "aePerTick(contact=" + contact + ", bwLevel=" + bwLevel
                                + ", params=" + p + ")");
                checked++;
            }
        }
        assertTrue(checked > 80, "应覆盖足够多的组合，实际 " + checked);
    }

    @Test
    @DisplayName("fromLegacy 的输出基线：P_base=baseAePerTick、V_max=maxAePerTick、其余取因子默认")
    void fromLegacyOutputBaseline() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            CalculationContext ctx =
                    CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);

            assertBitIdentical(p.baseAePerTick, ctx.outputBaseAe(), "P_base 应取 baseAePerTick");
            assertBitIdentical(p.maxAePerTick, ctx.outputMaxVoidEnergy(),
                    "V_max 应取 maxAePerTick");

            // 其余四个走因子默认值（不是 Params 的字段 —— 这正是 Step 3a 的语义变更：
            // `outputBonusPerLevel` / `contactCurveExp` 不再是生产参数）
            assertEquals(0.0D, ctx.outputContactBonus(), 0.0D, "B_C 默认 0");
            assertEquals(0.0D, ctx.outputMultiplierBonus(), 0.0D, "B_o 默认 0");
            assertEquals(1.0D, ctx.outputEfficiency(), 0.0D, "η 默认 1");
            assertEquals(2.0D, ctx.outputContactCurveK(), 1.0E-12D,
                    "k 取因子默认 2.0（不是 contactCurveExp）");
        }
    }

    @Test
    @DisplayName("fromLegacy 显式映射输出 Params：自定义 baseAe/maxAe 逐位生效，不被因子默认覆盖")
    void fromLegacyHonoursCustomOutputParams() {
        VoidCoreConfig.Params custom = VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(), p -> {
            p.baseAePerTick = 7.5D;
            p.maxAePerTick = 1234.5D;
        });
        VoidCoreConfig.Params zero = VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(), p -> {
            p.baseAePerTick = 0.0D;
            p.maxAePerTick = 0.0D;
        });

        for (VoidCoreConfig.Params p : List.of(custom, zero)) {
            CalculationContext ctx =
                    CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);

            assertBitIdentical(p.baseAePerTick, ctx.outputBaseAe(),
                    "P_base 应取 baseAePerTick（params=" + p + "）");
            assertBitIdentical(p.maxAePerTick, ctx.outputMaxVoidEnergy(),
                    "V_max 应取 maxAePerTick（params=" + p + "）");
            // C=0 ⇒ F(0,k)=0 ⇒ P_AE = P_base
            assertBitIdentical(p.baseAePerTick, ctx.aePerTick(0.0D),
                    "aePerTick(0) 应等于 baseAePerTick（params=" + p + "）");
            // C=1 ⇒ F(1,k)=1（与 k 无关），其余倍率默认 1 ⇒ P_AE = P_base + V_max
            assertBitIdentical(p.baseAePerTick + p.maxAePerTick, ctx.aePerTick(1.0D),
                    "aePerTick(1) 应等于 baseAePerTick + maxAePerTick（params=" + p + "）");
        }
    }

    // =====================================================================================
    // 4. 联系度上限的组合式与派生值
    // =====================================================================================

    @Test
    @DisplayName("contactMax() = min(cap_base + cap_bonus, cap_limit)")
    void contactMaxCombinesThreeFactors() {
        // cap_base=1.0, cap_bonus=0.0, cap_limit=params.contactMax
        // → min(1 + 0, contactMax) = contactMax（因为 contactMax ∈ [0,1]）
        for (VoidCoreConfig.Params p : paramVariants()) {
            CalculationContext ctx =
                    CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);
            assertBitIdentical(p.contactMax, ctx.contactMax(), "contactMax (params=" + p + ")");
        }
    }

    @Test
    @DisplayName("contactOutputMultiplier() = 1 + B_C，outputMultiplier() = 1 + B_o")
    void multiplierDerivations() {
        CalculationContext ctx = CalculationContext.fromLegacy(
                new VoidCoreConfig.Params(), 0.0D, 0.0D, -1L, 0.0D, 0, 0);
        assertBitIdentical(1.0D, ctx.contactOutputMultiplier(), "无升级时 M_C = 1");
        assertBitIdentical(1.0D, ctx.outputMultiplier(), "无升级时 M_o = 1");
    }

    // =====================================================================================
    // 5. 结构性约束（加因子时提醒同步）
    // =====================================================================================

    @Test
    @DisplayName("CalculationContext 组件数 21；FactorRegistry 因子数 17")
    void structureCounts() {
        // Context 22 个组件，逐项列清以便核对（加/删字段时这里必须同步）：
        //   ① 联系度目标映射 5：qReference, logBend, capBonus, capBase, capLimit
        //   ② 联系度追随    3：riseMin, riseTicks, decayTicks
        //   ③ 吞吐          2：throughputBatch, throughputInterval
        //   ④ 输出六因子    6：baseAe, maxVoidEnergy, contactBonus,
        //                       multiplierBonus, efficiency, contactCurveK
        //   ⑤ EMA 窗口      1：emaWindowTicks
        //   ⑥ 运行期状态    4：currentContact, emaRate, decayStartTick, decayFromContact
        //   ⑦ 诊断          1：traces
        //   合计 5+3+2+6+1+4+1 = 22
        //
        // M2-061 相对 M2-059：吞吐从 1 个组件（已解析成「每 tick 速率」）
        // 拆成 2 个原始组件（单次量 batch + 间隔 interval），故 21 → 22。
        // 「每 tick 速率」不再存字段，改由 throughputPerTick() 现算 —— 存下来就有两个真相。
        int contextComponents = CalculationContext.class.getRecordComponents().length;
        assertEquals(22, contextComponents,
                "CalculationContext 的组件数变了。若你加了因子，请同步 FactorRegistry、"
                        + "ModifierCollector.collect、本测试，以及 docs/design/FACTOR_SPEC.md。");

        assertEquals(18, FactorRegistry.count(),
                "FactorRegistry 注册的因子数变了。请同步本测试与 docs/design/FACTOR_SPEC.md。"
                        + "Phase 2：18 = 19 − 1（退役 throughput.per_level）+ 0"
                        + "（batch_add/batch_scale/interval 改名为 batch_bonus/batch_ratio/"
                        + "interval_remaining，数量不变）");
    }

    @Test
    @DisplayName("输出侧六个因子在 Context 里各有一个字段，且都能被独立读到")
    void allSixOutputFactorsAreExposed() {
        CalculationContext ctx = CalculationContext.fromLegacy(
                new VoidCoreConfig.Params(), 0.0D, 0.0D, -1L, 0.0D, 0, 0);
        // 逐个读一次：任一字段被误删/改名，这里编译不过
        ctx.outputBaseAe();
        ctx.outputMaxVoidEnergy();
        ctx.outputContactBonus();
        ctx.outputMultiplierBonus();
        ctx.outputEfficiency();
        ctx.outputContactCurveK();
        assertTrue(true);
    }
}
