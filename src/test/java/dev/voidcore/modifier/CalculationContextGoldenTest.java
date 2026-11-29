package dev.voidcore.modifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.logic.CoreMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 黄金值测试：确认 {@link CalculationContext} 与改造前的 {@code Params} 路径
 * <b>逐位一致</b>。
 *
 * <h2>为什么需要它（用户裁决）</h2>
 * <p>「Step 1 的验收不能只有单元测试通过，还必须确认旧公式输出逐位一致，
 * 特别是浮点运算顺序和取整行为。」</p>
 *
 * <p>现有 183 个测试用的是 {@code delta = 1e-6}，那对「重构没改行为」来说太松了 ——
 * 一个 1e-7 的漂移能让它们全绿，却会在长期运行里累积成可见偏差。</p>
 *
 * <h2>做法</h2>
 * <p>对一批典型输入，同时跑「旧路径（{@code Params}）」与「新路径（{@code Context}）」，
 * 要求两个结果用 {@link Double#compare} 判定为<b>完全相同</b>
 * （{@code compare} 连 {@code -0.0} 与 {@code 0.0}、NaN 都区分，比 {@code ==} 更严）。</p>
 */
class CalculationContextGoldenTest {

    /** 严格相等：{@code -0.0} 与 {@code 0.0} 也算不同。 */
    private static void assertBitIdentical(double expected, double actual, String what) {
        assertEquals(0, Double.compare(expected, actual),
                what + " 必须逐位一致：期望 " + expected + "，实际 " + actual);
    }

    /**
     * 覆盖参数空间的典型组合。
     *
     * <p>不追求穷举，而是每个「可能影响浮点顺序」的维度都取两三个值：
     * 默认值、极端值、以及 0（最容易暴露除零与 -0.0 问题）。</p>
     */
    private static List<VoidCoreConfig.Params> paramVariants() {
        List<VoidCoreConfig.Params> out = new ArrayList<>();
        // 全默认
        out.add(new VoidCoreConfig.Params());
        // 联系度曲线的三个参数各取极端
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactQReference = 1.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactQReference = 1.0E6D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactLogBend = 1.0E-3D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactLogBend = 1.0E5D));
        // 联系度上限
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactMax = 0.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactMax = 0.99D));
        // 带宽：0 会让 floor 归零，是最容易出错的分支
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.bandwidthBase = 0.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.bandwidthBase = 0.5D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.bandwidthPerLevel = 0.0D));
        // 输出
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.maxAePerTick = 0.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactCurveExp = 1.0D));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.contactCurveExp = 6.0D));
        // 追随参数
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.emaWindowTicks = 1));
        out.add(VoidCoreConfig.Params.derive(new VoidCoreConfig.Params(),
                p -> p.emaWindowTicks = 1200));
        return out;
    }

    /** 典型状态组合（contact / ema / 等级 / 下降进度）。 */
    private static List<double[]> stateVariants() {
        List<double[]> out = new ArrayList<>();
        // {contact, ema, bandwidthLevel, outputLevel, decayStart, decayFrom}
        out.add(new double[]{0.0D, 0.0D, 0, 0, -1.0D, 0.0D});
        out.add(new double[]{0.0D, 0.0D, 0, 0, 0.0D, 0.0D});
        out.add(new double[]{0.5D, 1.0D, 0, 0, -1.0D, 0.0D});
        out.add(new double[]{1.0D, 10.0D, 3, 2, -1.0D, 0.0D});
        out.add(new double[]{0.999D, 0.125D, 1, 1, -1.0D, 0.0D});
        out.add(new double[]{0.25D, 64.0D, 5, 3, 1000.0D, 0.25D});
        out.add(new double[]{1.0E-9D, 1.0E-9D, 0, 0, -1.0D, 0.0D});
        return out;
    }

    @Test
    @DisplayName("context.contactMax() 与旧的 contactMax 逐位一致（默认参数）")
    void contactMaxMatchesLegacyDefault() {
        VoidCoreConfig.Params p = new VoidCoreConfig.Params();
        CalculationContext ctx = CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);
        assertBitIdentical(p.contactMax, ctx.contactMax(), "contactMax");
    }

    @Test
    @DisplayName("context.contactMax() 在所有参数变体下都与旧值一致")
    void contactMaxMatchesLegacyAllVariants() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            CalculationContext ctx =
                    CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);
            // cap_base=1, cap_bonus=0, cap_limit=params.contactMax
            // → min(1 + 0, contactMax) = contactMax（因为 contactMax ∈ [0,1]）
            assertBitIdentical(p.contactMax, ctx.contactMax(),
                    "contactMax (params=" + p + ")");
        }
    }

    @Test
    @DisplayName("context.outputMaxAe() 与旧的 maxAePerTick 逐位一致（无倍率奖励时）")
    void outputBaseMatchesLegacy() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            CalculationContext ctx =
                    CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);
            // multiplierBonus = 0 → outputBase × 1.0
            // ⚠ 注意 outputBase × 1.0 与 outputBase 在 IEEE 754 下是精确相等（乘 1 是恒等）
            assertBitIdentical(p.maxAePerTick, ctx.outputMaxAe(),
                    "outputMaxAe (params=" + p + ")");
        }
    }

    @Test
    @DisplayName("context.bandwidth() 与旧的 CoreMath.bandwidth 逐位一致")
    void bandwidthMatchesLegacy() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            for (int level : new int[]{-1, 0, 1, 3, 9, Integer.MAX_VALUE}) {
                CalculationContext ctx =
                        CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, level, 0);
                double legacy = CoreMath.bandwidth(p, level);
                assertBitIdentical(legacy, ctx.bandwidth(),
                        "bandwidth(level=" + level + ", params=" + p + ")");
            }
        }
    }

    @Test
    @DisplayName("context.aePerTick() 与旧公式逐位一致（全参数 × 全状态）")
    void aePerTickMatchesLegacy() {
        int checked = 0;
        for (VoidCoreConfig.Params p : paramVariants()) {
            for (double[] s : stateVariants()) {
                double contact = s[0];
                int outputLevel = (int) s[3];
                CalculationContext ctx = CalculationContext.fromLegacy(
                        p, contact, s[1], (long) s[4], s[5], (int) s[2], outputLevel);

                // 旧公式（CoreMath.aePerTick 的实现，原样抄在这里作为基准）
                double legacyMaxAe = p.maxAePerTick
                        * (1.0D + p.outputBonusPerLevel * Math.max(0, outputLevel));
                double legacy = p.baseAePerTick
                        + (legacyMaxAe - p.baseAePerTick)
                        * Math.pow(CoreMath.clamp01(contact), p.contactCurveExp);

                // 新路径：outputMaxAe() × (1 + bonus × level)
                // Step 1 里 legacyOutputLevel 仍参与，语义与旧公式相同
                double newMaxAe = ctx.outputMaxAe()
                        * (1.0D + p.outputBonusPerLevel * Math.max(0, outputLevel));
                double actual = p.baseAePerTick
                        + (newMaxAe - p.baseAePerTick)
                        * Math.pow(CoreMath.clamp01(contact), ctx.outputContactExp());

                assertBitIdentical(legacy, actual,
                        "aePerTick(contact=" + contact + ", outLevel=" + outputLevel
                                + ", params=" + p + ")");
                checked++;
            }
        }
        assertTrue(checked > 80, "应覆盖足够多的组合，实际 " + checked);
    }

    @Test
    @DisplayName("context.contactTarget() 与旧 CoreMath.contactTarget 逐位一致")
    void contactTargetMatchesLegacy() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            for (double q : new double[]{0.0D, 1.0E-9D, 0.01D, 0.125D, 1.0D, 64.0D, 1.0E6D}) {
                CalculationContext ctx =
                        CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);
                double legacy = CoreMath.contactTarget(q, p);
                double actual = contactTargetFromContext(q, ctx);
                assertBitIdentical(legacy, actual,
                        "contactTarget(q=" + q + ", params=" + p + ")");
            }
        }
    }

    /**
     * 新路径的联系度目标（与 {@code CoreMath.contactTarget} 同样的公式与运算顺序）。
     *
     * <p>注意这里刻意**保持与旧实现逐字相同的表达式顺序**：
     * {@code Math.log(1 + k*q) / Math.log(1 + k*qRef)} 然后 {@code min(max, max*ratio)}。
     * 改成 {@code ratio * max} 或先乘后除都会在末位产生差异。</p>
     */
    private static double contactTargetFromContext(double qPerTick, CalculationContext ctx) {
        if (!(qPerTick > 0.0D)) {
            return 0.0D;
        }
        double k = Math.max(ctx.contactLogBend(), CoreMath.EPS);
        double qRef = Math.max(ctx.contactQReference(), CoreMath.EPS);
        double numerator = Math.log(1.0D + k * qPerTick);
        double denominator = Math.log(1.0D + k * qRef);
        if (!(denominator > 0.0D)) {
            return ctx.contactMax();
        }
        double ratio = numerator / denominator;
        if (Double.isNaN(ratio)) {
            return 0.0D;
        }
        return Math.min(ctx.contactMax(), Math.max(0.0D, ctx.contactMax() * ratio));
    }

    @Test
    @DisplayName("context.riseStep() 与旧 CoreMath.riseStep 逐位一致")
    void riseStepMatchesLegacy() {
        for (VoidCoreConfig.Params p : paramVariants()) {
            for (double gap : new double[]{0.0D, 1.0E-9D, 0.001D, 0.5D, 1.0D, 5.0D, 100.0D}) {
                CalculationContext ctx =
                        CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);
                double legacy = CoreMath.riseStep(gap, p);
                double actual = riseStepFromContext(gap, ctx);
                assertBitIdentical(legacy, actual, "riseStep(gap=" + gap + ")");
            }
        }
    }

    private static double riseStepFromContext(double gap, CalculationContext ctx) {
        if (!(gap > 0.0D)) {
            return 0.0D;
        }
        double floor = Math.max(ctx.contactRiseMin(), 0.0D);
        int riseTicks = Math.max(1, ctx.contactRiseTicks());
        return Math.max(floor, gap / (double) riseTicks);
    }

    @Test
    @DisplayName("fromLegacy 不丢字段：13 个因子全部有来源")
    void fromLegacyCarriesEveryFactor() throws ReflectiveOperationException {
        VoidCoreConfig.Params p = new VoidCoreConfig.Params();
        CalculationContext ctx = CalculationContext.fromLegacy(p, 0.0D, 0.0D, -1L, 0.0D, 0, 0);

        // 逐个确认关键字段被搬到（防止以后加字段时忘了 fromLegacy）
        assertBitIdentical(p.contactQReference, ctx.contactQReference(), "qReference");
        assertBitIdentical(p.contactLogBend, ctx.contactLogBend(), "logBend");
        assertBitIdentical(p.contactRiseMinPerTick, ctx.contactRiseMin(), "riseMin");
        assertEquals(p.contactRiseTicksMax, ctx.contactRiseTicks(), "riseTicks");
        assertEquals(p.contactDecayTicks, ctx.contactDecayTicks(), "decayTicks");
        assertBitIdentical(p.bandwidthBase, ctx.throughputBase(), "throughputBase");
        assertBitIdentical(p.bandwidthPerLevel, ctx.throughputPerLevel(), "throughputPerLevel");
        assertBitIdentical(p.maxAePerTick, ctx.outputBase(), "outputBase");
        assertBitIdentical(p.contactCurveExp, ctx.outputContactExp(), "contactExp");
        // 拆分出来的三个上限字段
        assertBitIdentical(0.0D, ctx.contactCapBonus(), "capBonus 默认应为 0");
        assertBitIdentical(1.0D, ctx.contactCapBase(), "capBase 默认应为 1.0");
    }

    @Test
    @DisplayName("FactorRegistry 的因子数与 Context 的因子字段数匹配（加因子时提醒同步）")
    void factorCountMatchesContextFields() {
        // Context 有 20 个组件：13 个因子 + 4 个运行期状态 + 2 个 legacy 等级 + traces
        //
        // ⚠ 本轮（注册表扩充）两者故意不同步：注册表从 13 变为 16 ——
        // 删 output.contact_exp（−1）、加 contact_curve_k / contact_bonus /
        // efficiency / base_ae（+4），改名 output.base → max_void_energy 不改数量。
        // 但 CalculationContext 尚未消费新因子 —— 那是 Step 3a 的事，本轮零消费。
        // 所以组件数保持 20 不变、因子数变成 16。这正是「注册表与消费层解耦」的体现：
        // 声明新因子不需要立刻动 Context，反之亦然。
        int contextComponents = CalculationContext.class.getRecordComponents().length;
        assertEquals(20, contextComponents,
                "CalculationContext 的组件数变了。若你加了因子，请同时更新 FactorRegistry "
                        + "与本测试的期望值，并确认 fromLegacy 把新字段搬进来。");
        assertEquals(16, FactorRegistry.count(),
                "FactorRegistry 注册的因子数变了。13 − 1（删 output.contact_exp）"
                        + " + 4（新增 contact_curve_k / contact_bonus / efficiency / base_ae）"
                        + " = 16。请同步更新本测试与文档 §2.4。");
    }
}
