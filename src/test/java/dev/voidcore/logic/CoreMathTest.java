package dev.voidcore.logic;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.modifier.CalculationContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CoreMath} 的单元测试（M2-001-D，M2-059 Step 3a 迁移后）。
 *
 * <p><b>这是全模组唯一的手感公式，所以断言写的是"具体数值"而不是"大概对"</b>：
 * 每条断言的期望值都由 {@code CoreMath} / {@code CalculationContext} 类注释里的公式手算得出，
 * 而不是把当前实现的实际输出抄回来——抄输出等于让测试给 bug 背书。</p>
 *
 * <h2>M2-059 Step 3a 的 API 变化（本类随之迁移）</h2>
 * <ul>
 *   <li>{@code CoreMath.State} 不再有 {@code bandwidthLevel} / {@code outputLevel}；</li>
 *   <li>{@code CoreMath.tick} 的唯一入参是 {@link CalculationContext}（本类通过
 *       {@link CalculationContext#fromLegacy} 或直接构造获得）；</li>
 *   <li>{@code CoreMath.bandwidth(params, level)} 已删除 → {@code ctx.bandwidth()}；</li>
 *   <li>输出侧改为 {@code P_AE = P_base + V_max·F(C,k)·M_C·η·M_o}，
 *       {@code F(C,k) = expm1(k·C)/expm1(k)}，{@code M_C = 1+B_C}，{@code M_o = 1+B_o}。
 *       旧公式 {@code base + (max-base)·C^exp} 与 {@code (1 + bonus×outputLevel)} 均已删除。</li>
 * </ul>
 *
 * <p>测试<b>不碰</b>任何 Minecraft / NeoForge 类：{@code Params} 直接用 record 构造器拼装，
 * 不走 {@code Params.fromConfig()}（那条路需要配置加载完成，且会把测试绑到 ModConfigSpec 上）。
 * 因此本测试可在纯 JDK + JUnit 环境下运行。</p>
 *
 * <p>浮点比较统一用 {@code delta = 1e-6}（{@link #D}）。</p>
 */
class CoreMathTest {

    /** 浮点断言容差。 */
    private static final double D = 1.0E-6D;

    // ---- 参数集 ---------------------------------------------------------------------

    /**
     * 与 {@code VoidCoreConfig} 的默认值完全一致的参数集。
     * 用它断言"默认手感"，改动默认值会让这些测试失败——这是有意为之。
     */
    private static VoidCoreConfig.Params defaults() {
        return params(1.0D, 256.0D, 2.0D, 0.5D,
                1.0D, 1.0D, 0.0025D, 0.0002D, 100);
    }

    /**
     * 输出侧用例的参数集：{@code contactDecayPerTick=0}。
     *
     * <p><b>新模型下这个字段已不参与计算</b>（衰减只由 {@code contact.decay_ticks} 因子驱动），
     * 所以本 helper 在数值上与 {@link #defaults()} 等价；保留它是为了守住调用点语义：
     * "输出侧用例不该依赖任何衰减行为"。</p>
     *
     * <p><b>"contact 原样透传"的实现机制</b>：输出用例一律传 {@code consumed=0} 且用
     * {@code tick(ctx, 0)}（{@code currentTick=0}）。此时 {@code target=0 < contact}，
     * 走下降分支，但 {@code decayStart} 首次被设为 {@code 0} ⇒
     * {@code elapsed = 0 - 0 = 0} ⇒ {@code progress = 0} ⇒
     * {@code contact = decayFrom - (decayFrom-target)×0 = decayFrom}，即原值。
     * 等价地，直接用 {@code ctx.aePerTick(contact)} 也能得到同值（见第 5 组）。</p>
     */
    private static VoidCoreConfig.Params noDecay() {
        return params(1.0D, 256.0D, 2.0D, 0.5D,
                1.0D, 1.0D, 0.0025D, 0.0D, 100);
    }

    /**
     * 按需覆写若干参数，其余取默认值。
     *
     * <p><b>为什么用 derive 而不是位置参数</b>：{@code Params} 原先有 15 个位置参数，
     * 每加一个参数所有测试都要跟着改，而且极易错位。现在只需写要改的名字。
     * 加新参数时本方法不用动。</p>
     *
     * <p><b>必须从一个「纯默认快照」起步</b>（{@code DEFAULT_PARAMS}），
     * 不能走 {@code Params.fromConfig()} —— test 源集没有 MC classpath。</p>
     */
    private static VoidCoreConfig.Params tuned(java.util.function.Consumer<VoidCoreConfig.Params.Mutable> m) {
        return VoidCoreConfig.Params.derive(DEFAULT_PARAMS, m);
    }

    /** 纯默认参数（不触达配置系统）。 */
    private static final VoidCoreConfig.Params DEFAULT_PARAMS = new VoidCoreConfig.Params();

    /**
     * 旧式 9 参构造的等价物（只为让既有用例少改）。
     *
     * <p><b>注意</b>：其中 {@code contactCurveExp} 与 {@code outputBonusPerLevel} 仍是
     * {@code VoidCoreConfig} 里存在的配置项（因此这里继续写），但<b>已不参与任何计算</b>：
     * 前者被因子 {@code output.contact_curve_k}（k）取代，后者被 {@code output.multiplier_bonus}（B_o）
     * 取代。保留它们是为了不重写全部调用点的参数列表。</p>
     */
    private static VoidCoreConfig.Params params(double baseAePerTick, double maxAePerTick,
                                                double contactCurveExp, double outputBonusPerLevel,
                                                double bandwidthBase, double bandwidthPerLevel,
                                                double contactGainPerUnit, double contactDecayPerTick,
                                                int emaWindowTicks) {
        return tuned(p -> {
            p.baseAePerTick = baseAePerTick;
            p.maxAePerTick = maxAePerTick;
            p.contactCurveExp = contactCurveExp;
            p.outputBonusPerLevel = outputBonusPerLevel;
            p.bandwidthBase = bandwidthBase;
            p.bandwidthPerLevel = bandwidthPerLevel;
            p.contactGainPerUnit = contactGainPerUnit;
            p.contactDecayPerTick = contactDecayPerTick;
            p.emaWindowTicks = emaWindowTicks;
        });
    }

    // ---- Context 构造 helper（M2-059 Step 3a 新增）------------------------------------

    /**
     * 由参数集 + 运行期状态构造 {@link CalculationContext}。
     *
     * <p>走 {@link CalculationContext#fromLegacy}：{@code P_base}/{@code V_max} 直接取
     * {@code p.baseAePerTick}/{@code p.maxAePerTick}（默认 1.0/256.0）；
     * 其余输出项为 {@code B_C=B_o=0}、{@code η=1.0}（因子默认）、{@code k=2.0}（因子默认），
     * 因此它等价于"无任何输出升级"的基线。联系度映射 / 追随 / 吞吐都按 {@code p} 原样搬入，
     * 吞吐 = {@code bandwidthBase + bandwidthPerLevel × bwLevel}。</p>
     *
     * <p>{@code fromLegacy} 的最后一个参数 {@code outputLevel} 现在<b>被忽略</b>
     * （输出侧走因子，不走路等级），所以这里统一传 0。</p>
     */
    private static CalculationContext ctx(VoidCoreConfig.Params p, double contact, double ema,
                                         long decayStart, double decayFrom, int bwLevel) {
        return CalculationContext.fromLegacy(p, contact, ema, decayStart, decayFrom, bwLevel, 0);
    }

    /** 无下降进度的快捷版本：{@code decayStart=-1, decayFrom=0}。 */
    private static CalculationContext ctx(VoidCoreConfig.Params p, double contact, int bwLevel) {
        return ctx(p, contact, 0.0D, -1L, 0.0D, bwLevel);
    }

    /** 由 {@link CoreMath.State} 构造 Context（把 State 的四个字段原样搬进 Context）。 */
    private static CalculationContext ctxOf(VoidCoreConfig.Params p, CoreMath.State s, int bwLevel) {
        return ctx(p, s.contact(), s.emaRate(), s.decayStartTick(), s.decayFromContact(), bwLevel);
    }

    /**
     * 显式构造全部六个输出因子的 Context（不走 {@code fromLegacy}，以便逐项控制输出六因子）。
     *
     * <p>{@link CalculationContext} 的组件顺序见其构造器；这里用较短的形参名
     * （{@code P_base / V_max / B_C / B_o / η / k}）对应公式里的符号，避免位置错读。</p>
     *
     * <p>联系度映射与追随取局部夹具参数（qReference=64、logBend=10、cap=1.0、riseMin=0.005、
     * riseTicks=200、decayTicks=20000），吞吐取 1.0，emaWindow 取 100 ——
     * 其中 logBend=10 是本夹具的显式取值（非生产默认 1.0）；这些用例只关心输出公式，
     * 与联系度曲线无关。</p>
     *
     * @param pBase    {@code P_base}，独立保底发电量（不乘任何倍率，ADR-F4）
     * @param vMax     {@code V_max}，虚空能获取基数
     * @param bC       {@code B_C}，{@code M_C = 1 + B_C}
     * @param bO       {@code B_o}，{@code M_o = 1 + B_o}
     * @param eta      {@code η}，虚空能 → AE 转化效率
     * @param k        {@code k}，{@code F(C,k)} 的形状参数
     * @param contact  当前联系度
     */
    private static CalculationContext outCtx(double pBase, double vMax, double bC, double bO,
                                            double eta, double k, double contact) {
        return new CalculationContext(
                /* contactQReference   */ 64.0D,
                /* contactLogBend      */ 10.0D,
                /* contactCapBonus     */ 0.0D,
                /* contactCapBase      */ 1.0D,
                /* contactCapLimit     */ 1.0D,
                /* contactRiseMin      */ 0.005D,
                /* contactRiseTicks    */ 200,
                /* contactDecayTicks   */ 20_000,
                /* throughputBatch     */ 1.0D,
                /* throughputInterval  */ 20.0D,
                /* outputBaseAe        */ pBase,
                /* outputMaxVoidEnergy */ vMax,
                /* outputContactBonus  */ bC,
                /* outputMultiplierBonus */ bO,
                /* outputEfficiency    */ eta,
                /* outputContactCurveK */ k,
                /* emaWindowTicks      */ 100,
                /* currentContact      */ contact,
                /* emaRate             */ 0.0D,
                /* decayStartTick      */ -1L,
                /* decayFromContact    */ 0.0D,
                /* traces              */ null);
    }

    /**
     * 带宽（个/tick）。
     *
     * <p>{@code CoreMath.bandwidth(params, level)} 已删除：解析后的吞吐在
     * {@link CalculationContext#bandwidth()} 里，而解析发生在收集层
     * （{@code ModifierCollector}）。测试用 {@code fromLegacy} 复现同一公式：
     * {@code base + perLevel × max(0, level)}，再夹到 ≥0。</p>
     */
    private static double bandwidth(VoidCoreConfig.Params p, int level) {
        return ctx(p, 0.0D, 0.0D, -1L, 0.0D, level).bandwidth();
    }

    // ---- 1. bandwidth() -------------------------------------------------------------

    @Nested
    @DisplayName("1. CalculationContext.bandwidth() 带宽计算")
    class Bandwidth {

        @Test
        @DisplayName("base=1, perLevel=1：等级 0 → 1.0，等级 1 → 2.0，等级 3 → 4.0")
        void bandwidthIsLinearInLevel() {
            VoidCoreConfig.Params p = defaults();
            assertEquals(1.0D, bandwidth(p, 0), D, "0 级带宽应为 base=1.0");
            assertEquals(2.0D, bandwidth(p, 1), D, "1 级带宽应为 1.0 + 1.0×1");
            assertEquals(3.0D, bandwidth(p, 2), D, "2 级带宽应为 1.0 + 1.0×2");
            assertEquals(4.0D, bandwidth(p, 3), D, "3 级带宽应为 1.0 + 1.0×3");
        }

        @Test
        @DisplayName("负等级等同 0 级（防御：升级数组被写坏时不产生负带宽）")
        void negativeLevelClampsToZero() {
            VoidCoreConfig.Params p = defaults();
            assertEquals(1.0D, bandwidth(p, -1), D, "-1 级应等同 0 级");
            assertEquals(1.0D, bandwidth(p, Integer.MIN_VALUE), D,
                    "Integer.MIN_VALUE 级也不得下溢成负数");
        }

        @Test
        @DisplayName("每级增益随 bandwidthPerLevel 变化：perLevel=2.5 时 3 级 = 1.0 + 2.5×3")
        void perLevelGainIsHonoured() {
            VoidCoreConfig.Params p = params(1.0D, 256.0D, 2.0D, 0.5D,
                    1.0D, 2.5D, 0.0025D, 0.0002D, 100);
            assertEquals(8.5D, bandwidth(p, 3), D, "1.0 + 2.5×3 = 8.5");
        }

        @Test
        @DisplayName("带宽下限为 0：base 与 perLevel 都是 0 时返回 0 而不是负数")
        void bandwidthNeverNegative() {
            VoidCoreConfig.Params p = params(1.0D, 256.0D, 2.0D, 0.5D,
                    0.0D, 0.0D, 0.0025D, 0.0002D, 100);
            assertEquals(0.0D, bandwidth(p, 5), D, "0 + 0×5 应被夹到 0");
        }
    }

    // ---- 2. clamp01() ---------------------------------------------------------------

    @Nested
    @DisplayName("2. clamp01() 边界")
    class Clamp01 {

        @Test
        @DisplayName("常规夹取：-1→0、0→0、0.5→0.5、1→1、2→1")
        void clampsToUnitRange() {
            assertEquals(0.0D, CoreMath.clamp01(-1.0D), D);
            assertEquals(0.0D, CoreMath.clamp01(0.0D), D);
            assertEquals(0.5D, CoreMath.clamp01(0.5D), D);
            assertEquals(1.0D, CoreMath.clamp01(1.0D), D);
            assertEquals(1.0D, CoreMath.clamp01(2.0D), D);
        }

        @Test
        @DisplayName("NaN → 0（关键：损坏存档把 NaN 带进公式时不得传染整条曲线）")
        void nanBecomesZero() {
            assertEquals(0.0D, CoreMath.clamp01(Double.NaN), D,
                    "NaN 必须收敛成 0，否则 contact 与 aePerTick 会一起变 NaN");
            assertEquals(0.0D, CoreMath.clamp01(Double.NaN * 0.0D), D,
                    "NaN 的任意来源都必须被兜住");
        }

        @Test
        @DisplayName("负零与极小值：-0.0 → 0，1e-300 → 1e-300")
        void handlesTinyAndSignedZero() {
            assertEquals(0.0D, CoreMath.clamp01(-0.0D), D, "-0.0 归一到 0");
            assertEquals(1.0E-300D, CoreMath.clamp01(1.0E-300D), 1.0E-306D,
                    "区间内的极小正数必须原样保留，不能被抹成 0");
        }

        @Test
        @DisplayName("正无穷 → 1，负无穷 → 0")
        void handlesInfinity() {
            assertEquals(1.0D, CoreMath.clamp01(Double.POSITIVE_INFINITY), D);
            assertEquals(0.0D, CoreMath.clamp01(Double.NEGATIVE_INFINITY), D);
        }
    }

    // ---- 3. tick() 联系度增长 -------------------------------------------------------

    @Nested
    @DisplayName("3. tick() 联系度追随目标（2026-11-29 对数模型）")
    class ContactGrowth {

        /**
         * 现行模型的默认参数：qReference=64、logBend=1、riseMin=0.005、riseTicks=200、
         * decayTicks=20000。与 {@code VoidCoreConfig} 的默认值一致。
         */
        private VoidCoreConfig.Params logParams(double bandwidthBase, double bandwidthPerLevel,
                                               int emaWindow) {
            return tuned(p -> {
                p.bandwidthBase = bandwidthBase;
                p.bandwidthPerLevel = bandwidthPerLevel;
                p.emaWindowTicks = emaWindow;
            });
        }

        @Test
        @DisplayName("低速投料也能建立联系度（旧模型的死区已消除）")
        void lowSpeedStillGrows() {
            // 旧模型在「喂 1/tick、带宽 10」下净增益为负、contact 恒 0（死区）。
            // 新模型给出正 target，从 0 开始会往上走。
            //
            // ⚠ 起点必须是 0：若从 0.5 开始而 target 只有 0.347（qReference=100 时喂 1/tick），
            // 那就变成「下降」而不是「上升」，测的东西完全不同。
            VoidCoreConfig.Params p = logParams(100.0D, 0.0D, 100);
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 0), 1, 1L);
            assertTrue(r.targetContact() > 0.0D,
                    "任何 Q>0 都应给出正的目标联系度，实际=" + r.targetContact());
            assertTrue(r.contact() > 0.0D,
                    "新模型下低速投料应能把联系度从 0 推上去，实际=" + r.contact());
            assertEquals(r.targetContact(), Math.max(r.contact(), r.targetContact()), D,
                    "上升应朝 target 走，不得越过它");
        }

        @Test
        @DisplayName("无输入 → target=0（C=0 ⇒ P=0 的要求）")
        void zeroInputGivesZeroTarget() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 0), 0, 1L);
            assertEquals(0.0D, r.targetContact(), D, "无输入时目标联系度必须是 0");
        }

        @Test
        @DisplayName("喂到 qReference 时 target 映射到四分之一锚点 C_max/4")
        void referenceMapsToQuarterContact() {
            // 现行公式分母为 4·ln(1+k·Q_ref)：k=1、qReference=64、喂 64/tick 时
            // ratio = ln(65)/(4·ln(65)) = 0.25，并非饱和到 C_max。
            VoidCoreConfig.Params p = logParams(64.0D, 0.0D, 1);
            // emaWindow=1 → ema 立即等于本 tick 输入；喂 64/tick 正好是 qReference
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 0), 64, 1L);
            assertEquals(0.25D, r.targetContact(), D,
                    "Q=Q_ref 时对数曲线只到 C_max/4 = 0.25");
        }

        @Test
        @DisplayName("超过饱和阈值后 target 被夹到 C_max")
        void clampsAboveSaturationThreshold() {
            // 带宽必须足够大，否则 effectiveQ 被压到带宽，测不到「超过饱和阈值」。
            // 默认 k=1、Q_ref=64 的饱和阈值为 65^4−1 = 17_850_624：
            // 独立式 ratio = ln(20_000_001)/(4·ln65) ≈ 1.0068 > 1，确已越过阈值。
            VoidCoreConfig.Params p = logParams(1.0E9D, 0.0D, 1);
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 0), 20_000_000, 1L);
            assertEquals(1.0D, r.targetContact(), D, "超过饱和阈值的输入被夹到 C_max");
            assertTrue(r.contact() <= 1.0D, "contact 不得越过上界");
        }

        @Test
        @DisplayName("上升速率有下限：小差距时按 riseMin 走")
        void riseUsesFloorForSmallGaps() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            // gap 很小 ⇒ gap/200 < 0.005 ⇒ 用下限 0.005
            double step = CoreMath.riseStep(0.001D, ctx(p, 0.0D, 0));
            assertEquals(0.005D, step, D, "小差距时必须用最低速率 0.005");
        }

        @Test
        @DisplayName("上升速率上不封顶：大差距时加速，且总在 200 tick 内到位")
        void riseAcceleratesForLargeGaps() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            // gap = 5.0 ⇒ step = max(0.005, 5/200) = 0.025（是下限的 5 倍）
            double step = CoreMath.riseStep(5.0D, ctx(p, 0.0D, 0));
            assertEquals(0.025D, step, D,
                    "大差距必须加速：gap=5 时步长应为 0.025 而不是 0.005");
            // 无论 gap 多大，所需 tick 恒 ≤ 200
            for (double gap : new double[]{0.01D, 1.0D, 5.0D, 100.0D}) {
                double s = CoreMath.riseStep(gap, ctx(p, 0.0D, 0));
                assertTrue(gap / s <= 200.0D + 1.0E-9D,
                        "gap=" + gap + " 的上升时间必须 ≤ 200 tick，实际=" + (gap / s));
            }
        }

        @Test
        @DisplayName("断料后按 decayTicks 线性下降，不是瞬间归零")
        void zeroInputDecaysLinearly() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 1);
            // 从 0.5 开始断料，走 half of decayTicks → 应降到约一半
            CoreMath.Result half = CoreMath.tick(
                    ctx(p, 0.5D, 0.0D, 0L, 0.5D, 0), 0, 10_000L);
            assertEquals(0.25D, half.contact(), 1.0E-4D,
                    "走了 10000/20000 = 一半，应从 0.5 降到 0.25");
            // 走满 decayTicks → 精确到达 0
            CoreMath.Result done = CoreMath.tick(
                    ctx(p, 0.5D, 0.0D, 0L, 0.5D, 0), 0, 20_000L);
            assertEquals(0.0D, done.contact(), D, "走满 decayTicks 必须精确到达目标");
        }

        @Test
        @DisplayName("下降中恢复供料 → 立即转为上升（不残留衰减进度）")
        void recoversFromDecay() {
            VoidCoreConfig.Params p = logParams(5000.0D, 0.0D, 1);
            // 保留起点 0.5 及下降状态；带宽 / 初始 EMA / 本次输入统一为 5000、窗口 1：
            // 独立式 target = ln(5001)/(4·ln65) ≈ 0.5100984061088232 > 0.5。
            // gap = target − 0.5 ≈ 0.0100984；gap/riseTicks(200) ≈ 0.0000505 < riseMin(0.005)，
            // 故本 tick 步长取下限 0.005，下一步 contact = min(target, 0.5 + 0.005) = 0.505。
            CoreMath.Result r = CoreMath.tick(
                    ctx(p, 0.5D, 5000.0D, 0L, 0.5D, 0), 5000, 10_000L);
            double expectedTarget = Math.log(1.0D + 5000.0D) / (4.0D * Math.log(1.0D + 64.0D));
            assertEquals(expectedTarget, r.targetContact(), D,
                    "独立式 target = ln(5001)/(4·ln65) ≈ 0.5101，应高于起点 0.5");
            assertEquals(0.505D, r.contact(), D,
                    "步长取下限 0.005 ⇒ contact = 0.5 + 0.005 = 0.505");
            assertTrue(r.contact() > 0.5D,
                    "恢复供料后应立即上升，实际=" + r.contact());
            assertTrue(r.contact() <= r.targetContact(),
                    "上升不得越过 target，实际=" + r.contact() + " target=" + r.targetContact());
            assertEquals(-1L, r.decayStartTick(), "上升时必须清掉下降进度");
        }

        @Test
        @DisplayName("持续满速投料 2000 tick：联系度单调不减并趋近目标")
        void longRunConverges() {
            VoidCoreConfig.Params p = logParams(64.0D, 0.0D, 100);
            CoreMath.State state = CoreMath.State.initial();
            double prevContact = -1.0D;
            long t = 0L;
            for (int i = 0; i < 2000; i++) {
                CoreMath.Result r = CoreMath.tick(ctxOf(p, state, 0), 64, ++t);
                assertTrue(r.contact() >= prevContact,
                        "持续满速投料时联系度必须单调不减，tick=" + i);
                prevContact = r.contact();
                state = new CoreMath.State(r.contact(), r.emaRate(),
                        r.decayStartTick(), r.decayFromContact());
            }
            assertEquals(0.25D, prevContact, 1.0E-3D,
                    "喂满 qReference 2000 tick 后应收敛到 0.25，实际=" + prevContact);
        }

        @Test
        @DisplayName("emaWindowTicks 被夹到 ≥1：window=0 时 ema 等于本 tick 吞噬量")
        void emaWindowIsClampedToOne() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 0);
            // window = max(1, 0) = 1 → k = 1.0 → ema = 5×0 + 3×1 = 3
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 5.0D, -1L, 0.0D, 0), 3, 1L);
            assertEquals(3.0D, r.emaRate(), D,
                    "窗口为 0 时不得出现除零，应退化为「完全跟随本 tick」");
        }

        @Test
        @DisplayName("emaWindowTicks=5 时 k=0.2：ema = 5×0.8 + 3×0.2 = 4.6（EMA 先于带宽封顶）")
        void emaWindowWeightIsOneOverWindow() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 5);
            // 这里故意让 consumed(3) > bandwidth(1)：
            // EMA 描述的是「观测到的喂料速度」，不该被带宽压低；带宽只在后面封顶有效输入。
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 5.0D, -1L, 0.0D, 0), 3, 1L);
            assertEquals(4.6D, r.emaRate(), D,
                    "ema = 5×0.8 + 3×0.2 = 4.6；若先夹带宽会得到 4.2（错）");
        }

        @Test
        @DisplayName("负投料被当作 0（调用方传错也不得让 ema 变负）")
        void negativeConsumedTreatedAsZero() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            // bwLevel=9 → bandwidth=10
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.5D, 5.0D, -1L, 0.0D, 9), -5, 1L);
            assertEquals(4.95D, r.emaRate(), D, "ema = 5×0.99 + 0×0.01 = 4.95");
            assertTrue(r.emaRate() >= 0.0D, "ema 不得为负");
            // 与「投 0」逐位等价：负数是被 max(0, ·) 吃掉，不是被特殊处理
            CoreMath.Result zero = CoreMath.tick(ctx(p, 0.5D, 5.0D, -1L, 0.0D, 9), 0, 1L);
            assertEquals(zero, r, "负投料必须与零投料完全等价");
        }
    }

    // ---- 4. tick() 联系度夹取 -------------------------------------------------------

    @Nested
    @DisplayName("4. tick() 联系度夹取 [0, 1]")
    class ContactClamping {

        @Test
        @DisplayName("天文级投料也不能让 contact 超过 1")
        void hugeInputClampsToOne() {
            // 现行模型：target 被 C_max 夹住，contact 追随时也被夹住。
            // 默认 k=1、Q_ref=64 的饱和阈值为 65^4−1 = 17_850_624；20_000_000 跨过该阈值。
            // bandwidthBase 给大值，否则 effectiveQ 会被带宽压到 1，测不出饱和。
            VoidCoreConfig.Params p = tuned(m -> {
                m.bandwidthBase = 1.0E9D;
                m.bandwidthPerLevel = 0.0D;
                m.emaWindowTicks = 1;
            });
            CoreMath.Result r = CoreMath.tick(ctx(p, 0.0D, 0), 20_000_000, 1L);
            assertEquals(1.0D, r.targetContact(), D, "天文级输入的目标也只能到 C_max");
            assertTrue(r.contact() <= 1.0D, "contact 不得越过上界，实际=" + r.contact());
        }

        @Test
        @DisplayName("已满联系度继续猛投仍为 1（M4 判 contact == 1.0 依赖此不变式）")
        void saturatedContactStaysOne() {
            // ⚠ 投料量必须真的「够满」：target 由 effectiveQ 决定，
            // 默认 k=1、Q_ref=64 的饱和阈值为 65^4−1 = 17_850_624；
            // 若 Q 低于该阈值，target 会低于 1.0，contact 反而开始下降，
            // 那测的就不是「饱和保持不变」了。
            // 显式带宽 bandwidthBase=1e9 且 emaWindow=1：起点 EMA 可为 0，
            // 窗口 1 使本次 EMA 直接等于输入 20_000_000，跨过饱和阈值。
            VoidCoreConfig.Params p = tuned(m -> {
                m.bandwidthBase = 1.0E9D;
                m.bandwidthPerLevel = 0.0D;
                m.emaWindowTicks = 1;
            });
            CoreMath.Result r = CoreMath.tick(ctx(p, 1.0D, 0.0D, -1L, 0.0D, 0), 20_000_000);
            assertEquals(1.0D, r.targetContact(), D, "Q 跨过饱和阈值 ⇒ target=C_max");
            assertEquals(1.0D, r.contact(), D, "target 与当前相等 ⇒ 保持 1.0");
        }

        @Test
        @DisplayName("contact 不得下穿 0：断料且初始为 0 时仍为 0")
        void contactNeverGoesNegative() {
            CoreMath.Result r = CoreMath.tick(ctx(defaults(), 0.0D, 0), 0);
            assertEquals(0.0D, r.contact(), D, "目标为 0 且当前为 0 时必须保持 0");
        }

        @Test
        @DisplayName("损坏存档给出负 contact：按 0 处理")
        void negativeInputContactTreatedAsZero() {
            CoreMath.Result r = CoreMath.tick(ctx(defaults(), -0.5D, 0), 0);
            assertEquals(0.0D, r.contact(), D, "负的入参 contact 不得漏进公式");
        }

        @Test
        @DisplayName("持续断料能把联系度衰减到 0 并停在那里")
        void prolongedIdleDrivesContactToZero() {
            // 新模型：从 0.5 断料，按 decayTicks=20000 线性下降 → 20001 tick 后精确到 0。
            VoidCoreConfig.Params p = tuned(m -> { });
            CoreMath.State state = new CoreMath.State(0.5D, 0.0D);
            long t = 0L;
            for (int i = 0; i < 21_000; i++) {
                CoreMath.Result r = CoreMath.tick(ctxOf(p, state, 0), 0, ++t);
                state = new CoreMath.State(r.contact(), r.emaRate(),
                        r.decayStartTick(), r.decayFromContact());
            }
            assertEquals(0.0D, state.contact(), D,
                    "断料超过 decayTicks(20000) 后应精确归零，实际=" + state.contact());
        }
    }

    // ---- 5. tick() AE 输出曲线 ------------------------------------------------------

    @Nested
    @DisplayName("5. 输出曲线 P_base + V_max·F(C,k)·M_C·η·M_o（F = expm1(kC)/expm1(k)）")
    class OutputCurve {

        // 下方三项数值继续作为 CalculationContext.fromLegacy 输出映射
        // （P_base 取 p.baseAePerTick、V_max 取 p.maxAePerTick）的回归证据。

        @Test
        @DisplayName("contact=0 时 aePerTick = P_base（无联系也有保底输出）")
        void zeroContactGivesBaseOutput() {
            CoreMath.Result r = CoreMath.tick(ctx(noDecay(), 0.0D, 0), 0);
            assertEquals(0.0D, r.contact(), D, "contact 原样透传（elapsed=0 ⇒ 下降进度为 0）");
            assertEquals(1.0D, r.aePerTick(), D, "F(0,k)=0 → P = P_base = 1.0");
        }

        @Test
        @DisplayName("contact=1 时 aePerTick = P_base + V_max = 257（F(1,k)=1，与 k 无关）")
        void fullContactGivesMaxOutput() {
            CoreMath.Result r = CoreMath.tick(ctx(noDecay(), 1.0D, 0), 0);
            assertEquals(1.0D, r.contact(), D);
            assertEquals(257.0D, r.aePerTick(), D, "1 + 256·F(1,2)·1·1·1 = 1 + 256 = 257.0");
        }

        @Test
        @DisplayName("中间值符合指数曲线：contact=0.5, k=2 → 1 + 256×expm1(1)/expm1(2) = 69.849")
        void midpointFollowsExpm1Curve() {
            CoreMath.Result r = CoreMath.tick(ctx(noDecay(), 0.5D, 0), 0);
            // expm1(2×0.5)=expm1(1)=1.718281828…，expm1(2)=6.389056099…
            // F = 0.268941421…，256×F = 68.849003871，+P_base 1.0 = 69.849003871
            assertEquals(69.8490038707D, r.aePerTick(), D,
                    "1 + 256×expm1(1)/expm1(2) = 69.8490038707");
        }

        @Test
        @DisplayName("曲线形状 k 可配：k=2.5 时 contact=0.5 → 1 + 256·expm1(1.25)/expm1(2.5)")
        void curveShapeKIsHonoured() {
            // 旧参数 contactCurveExp 已不是生产参数，由因子 output.contact_curve_k（k）取代：
            // k 越大曲线越「后段陡」，k→0 退化为线性 F=C。
            CalculationContext c = outCtx(1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.5D, 0.5D);
            CoreMath.Result r = CoreMath.tick(c, 0);
            double expected = 1.0D + 256.0D * Math.expm1(2.5D * 0.5D) / Math.expm1(2.5D);
            assertEquals(expected, r.aePerTick(), D,
                    "1 + 256·expm1(1.25)/expm1(2.5) = " + expected);
            // 与 k=2 相比：k 更大 ⇒ 同样的联系度产出更低（曲线更「后段陡」）
            assertTrue(r.aePerTick() < CoreMath.tick(ctx(noDecay(), 0.5D, 0), 0).aePerTick(),
                    "k=2.5 在 C=0.5 处必须低于 k=2，否则「k 是形状参数」不成立");
        }

        @Test
        @DisplayName("曲线陡峭性：k=2 时 contact=0.2 的收益远低于 k=1（低联系度收益极低）")
        void lowContactYieldIsLow() {
            // 两支夹具必须同标尺：curved 经 fromLegacy 取 Params.maxAePerTick（夹具默认 256），
            // linear 显式构造同样的 V_max=256 与 k=1。
            CalculationContext curved = ctx(noDecay(), 0.2D, 0);       // k=2（因子默认）
            CalculationContext linear = outCtx(1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 1.0D, 0.2D);
            CoreMath.Result low = CoreMath.tick(curved, 0);
            CoreMath.Result lin = CoreMath.tick(linear, 0);
            // k=2：1 + 256×expm1(0.4)/expm1(2) = 20.7066860341
            // k=1：1 + 256×expm1(0.2)/expm1(1)
            assertEquals(20.7066860341D, low.aePerTick(), D,
                    "k=2 → 1 + 256×0.0769793… = 20.7066860341");
            assertEquals(1.0D + 256.0D * Math.expm1(0.2D) / Math.expm1(1.0D),
                    lin.aePerTick(), D,
                    "k=1 → 1 + 256×expm1(0.2)/expm1(1)");
            assertTrue(low.aePerTick() < lin.aePerTick(),
                    "指数曲线在低联系度必须低于线性，否则「逐步建立联系」的叙事不成立");
        }

        @Test
        @DisplayName("aePerTick 不为负：V_max 被改成负数时输出被 Math.max(0,·) 夹到 0")
        void outputNeverNegative() {
            // 新公式 P = P_base + V_max·F。P_base 是加性首项，不随 V_max 变号：
            //   C=1, P_base=10, V_max=-100 ⇒ 10 + (-100)×1 = -90 → 末位 max(0,·) 夹成 0。
            //   C=0（F=0）⇒ 10 + 0 = 10 → 保底输出仍保留，不会被夹。
            CalculationContext bad = outCtx(10.0D, -100.0D, 0.0D, 0.0D, 1.0D, 2.0D, 1.0D);
            CoreMath.Result r = CoreMath.tick(bad, 0);
            assertEquals(0.0D, r.aePerTick(), D,
                    "负输出必须被 Math.max(0, ·) 夹住，实际=" + r.aePerTick());
            // 同一份损坏配置在 C=0 处仍给出 P_base：夹取只作用于「负的那一段」
            assertEquals(10.0D, bad.aePerTick(0.0D), D,
                    "C=0 ⇒ F=0 ⇒ P = P_base = 10，仍然为正");
            // 便捷转发方法必须与 Context 同值（CoreMath.aePerTick(contact, ctx) 只是转发）
            assertEquals(bad.aePerTick(1.0D), CoreMath.aePerTick(1.0D, bad), D);
        }
    }

    // ---- 6. tick() 输出加成倍率 -----------------------------------------------------

    @Nested
    @DisplayName("6. 输出加成倍率 M_o = 1 + B_o（不再有 outputLevel）")
    class OutputUpgrade {

        @Test
        @DisplayName("contact=1：B_o=0 → 257，B_o=0.5 → 385（虚空能部分 ×1.5，P_base 不变）")
        void outputMultiplierBonusScalesVoidEnergy() {
            CalculationContext base = outCtx(1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D, 1.0D);
            CalculationContext boost = outCtx(1.0D, 256.0D, 0.0D, 0.5D, 1.0D, 2.0D, 1.0D);
            CoreMath.Result plain = CoreMath.tick(base, 0);
            CoreMath.Result boosted = CoreMath.tick(boost, 0);
            // P_base 不被 M_o 放大（ADR-F4）：1 + 256×1×1×1×1 = 257；1 + 256×1×1×1×1.5 = 385
            assertEquals(257.0D, plain.aePerTick(), D, "1 + 256×1 = 257");
            assertEquals(385.0D, boosted.aePerTick(), D, "1 + 256×1.5 = 385");
            // ⚠ 总比值不再是 1.5：P_base 是加性首项，不随倍率走
            assertEquals(385.0D / 257.0D, boosted.aePerTick() / plain.aePerTick(), D,
                    "(1 + 256×1.5)/(1 + 256×1) = 385/257 ≈ 1.49805，小于 1.5");
            // 只有虚空能那一段精确 ×1.5
            assertEquals(1.5D, boost.voidEnergyOutput(1.0D) / base.voidEnergyOutput(1.0D), D,
                    "V 段 = 256×F×M_C×η×M_o，B_o 只放大这一段 → 精确 1.5 倍");
        }

        @Test
        @DisplayName("contact=1：B_o=1.0 → 513（虚空能部分翻倍，P_base 仍是 1）")
        void doublingBonusDoublesVoidEnergyOnly() {
            CalculationContext base = outCtx(1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D, 1.0D);
            CalculationContext boost = outCtx(1.0D, 256.0D, 0.0D, 1.0D, 1.0D, 2.0D, 1.0D);
            CoreMath.Result plain = CoreMath.tick(base, 0);
            CoreMath.Result boosted = CoreMath.tick(boost, 0);
            assertEquals(513.0D, boosted.aePerTick(), D, "1 + 256×2 = 513");
            assertEquals(2.0D, boost.voidEnergyOutput(1.0D) / base.voidEnergyOutput(1.0D), D,
                    "虚空能段 256 → 512，精确翻倍");
            // 全额比值略小于 2：P_base 没跟着翻倍（这正是加性首项的定义）
            assertEquals(513.0D / 257.0D, boosted.aePerTick() / plain.aePerTick(), D);
        }

        @Test
        @DisplayName("contact=0：B_C / B_o / η 三者都不改变输出（P = P_base，ADR-F4 核心断言）")
        void bonusesDoNotAffectBaseOutput() {
            // C=0 ⇒ F(0,k)=0 ⇒ 整个 V_max 项乘 0 消失，P 恒等于 P_base。
            // 这条在新公式下比旧公式更重要：它是「保底发电与所有升级解耦」的唯一定式。
            assertEquals(1.0D, CoreMath.tick(outCtx(1.0D, 256.0D, 0.0D, 0.0D,
                    1.0D, 2.0D, 0.0D), 0).aePerTick(), D, "无加成基线：P = P_base = 1.0");
            assertEquals(1.0D, CoreMath.tick(outCtx(1.0D, 256.0D, 5.0D, 0.0D,
                    1.0D, 2.0D, 0.0D), 0).aePerTick(), D,
                    "B_C=+5.0（M_C=6）在 C=0 处不得改变输出");
            assertEquals(1.0D, CoreMath.tick(outCtx(1.0D, 256.0D, 0.0D, 5.0D,
                    1.0D, 2.0D, 0.0D), 0).aePerTick(), D,
                    "B_o=+5.0（M_o=6）在 C=0 处不得改变输出");
            assertEquals(1.0D, CoreMath.tick(outCtx(1.0D, 256.0D, 0.0D, 0.0D,
                    3.0D, 2.0D, 0.0D), 0).aePerTick(), D,
                    "η=3.0 在 C=0 处不得改变输出（保底输出不是虚空能）");
        }

        @Test
        @DisplayName("B_o 为负（损坏数据）时输出不高于无加成，且不会打出负值")
        void negativeBonusDoesNotInflateOutput() {
            // outputLevel 已不存在；这里用「负的 B_o」表达同一类损坏数据：
            // 旧测试担心的是「升级数组被写坏 → 输出被打成异常值」，语义保留。
            CalculationContext base = outCtx(1.0D, 256.0D, 0.0D, 0.0D, 1.0D, 2.0D, 1.0D);
            CalculationContext negative = outCtx(1.0D, 256.0D, 0.0D, -0.5D, 1.0D, 2.0D, 1.0D);
            CoreMath.Result plain = CoreMath.tick(base, 0);
            CoreMath.Result neg = CoreMath.tick(negative, 0);
            assertEquals(129.0D, neg.aePerTick(), D, "M_o = 1 + (-0.5) = 0.5 ⇒ 1 + 128 = 129");
            assertTrue(neg.aePerTick() <= plain.aePerTick(),
                    "负 B_o 只能让输出更低，绝不能放大");
            // 更坏的损坏：M_o 变负 → 整个 V 段为负 → 末位 max(0, ·) 兜住
            CalculationContext broken = outCtx(1.0D, 256.0D, 0.0D, -1.5D, 1.0D, 2.0D, 1.0D);
            assertEquals(0.0D, CoreMath.tick(broken, 0).aePerTick(), 0.0D,
                    "M_o=-0.5 ⇒ 1 + (-128) = -127 → 必须被夹到 0，不得产出负电");
        }
    }

    // ---- 7. 确定性 -------------------------------------------------------------------

    @Nested
    @DisplayName("7. tick() 确定性（纯函数防回归）")
    class Determinism {

        @Test
        @DisplayName("相同输入调用两次，5 个字段完全相同")
        void sameInputSameOutput() {
            VoidCoreConfig.Params p = defaults();
            CalculationContext in = ctx(p, 0.376D, 3.4D, -1L, 0.0D, 2);
            CoreMath.Result a = CoreMath.tick(in, 7);
            CoreMath.Result b = CoreMath.tick(in, 7);

            assertEquals(a.contact(), b.contact(), 0.0D);
            assertEquals(a.emaRate(), b.emaRate(), 0.0D);
            assertEquals(a.speedRatio(), b.speedRatio(), 0.0D);
            assertEquals(a.aePerTick(), b.aePerTick(), 0.0D);
            assertEquals(a.waste(), b.waste(), 0.0D);
            assertEquals(a, b, "Result 是 record，相等性应覆盖全部字段");
        }

        @Test
        @DisplayName("输入 State 不会被 tick 改写（不可变快照）")
        void stateIsNotMutated() {
            CoreMath.State in = new CoreMath.State(0.376D, 3.4D, 0L, 0.376D);
            CoreMath.tick(ctxOf(defaults(), in, 2), 7);
            assertEquals(0.376D, in.contact(), 0.0D);
            assertEquals(3.4D, in.emaRate(), 0.0D);
            // 等级字段已删除（M2-059 Step 3a）；改为校验下降进度字段未被改写
            assertEquals(0L, in.decayStartTick(), "decayStartTick 不得被 tick 改写");
            assertEquals(0.376D, in.decayFromContact(), 0.0D, "decayFromContact 不得被 tick 改写");
        }

        @Test
        @DisplayName("同一序列从头跑两遍，逐步结果一致（无隐藏内部状态）")
        void repeatedSequenceIsIdentical() {
            VoidCoreConfig.Params p = defaults();
            double c1 = 0.0D;
            double e1 = 0.0D;
            double c2 = 0.0D;
            double e2 = 0.0D;
            for (int i = 0; i < 200; i++) {
                CoreMath.Result r1 = CoreMath.tick(ctx(p, c1, e1, -1L, 0.0D, 3), 2);
                CoreMath.Result r2 = CoreMath.tick(ctx(p, c2, e2, -1L, 0.0D, 3), 2);
                // 两条轨迹按定义必须同步收敛，容差用 0（逐位相同）
                assertEquals(r1, r2, "第 " + i + " tick 的两条轨迹必须逐位相同");
                c1 = r1.contact();
                e1 = r1.emaRate();
                c2 = r2.contact();
                e2 = r2.emaRate();
            }
        }

        @Test
        @DisplayName("CoreMath 自身不记账 waste：waste 恒为 0（浪费统计属于 BE 的职责）")
        void wasteIsAlwaysZeroHere() {
            assertEquals(0.0D, CoreMath.tick(ctx(defaults(), 0.0D, 0), 0).waste(), 0.0D);
            assertEquals(0.0D,
                    CoreMath.tick(ctx(defaults(), 0.5D, 1.0D, -1L, 0.0D, 2), 5).waste(), 0.0D);
            assertEquals(0.0D,
                    CoreMath.tick(ctx(defaults(), 1.0D, 10.0D, -1L, 0.0D, 9), 10).waste(), 0.0D);
        }
    }

    // ---- 8. NaN 边界 ----------------------------------------------------------------

    @Nested
    @DisplayName("8. NaN 边界：Math.max 挡不住 NaN，必须在存档入口显式清洗")
    class KnownBoundaries {

        /**
         * 分两半：
         * <ol>
         *   <li><b>复现陷阱</b>：{@code Math.max(0.0D, NaN)} 返回的是 <b>NaN 而不是 0</b>
         *       （IEEE 754）—— 这正是 {@code loadTag} 早期清洗 ema 失效的原因。</li>
         *   <li><b>证明它确实有害</b>：NaN 一旦进入 {@code tick}，会沿 EMA 递推
         *       {@code ema = ema*(1-k) + consumed*k} 永久传播；500 tick 满速投料后 contact 仍是 0。
         *       玩家表现为「一直投料但联系度永远不涨」，读档原样写回，<b>不自愈</b>。</li>
         * </ol>
         *
         * <p><b>修复在存档入口</b>：{@code PowerCoreBlockEntity.sanitizeNonNegative}（M2-001-D 已修）。
         * {@code CoreMath} 保持纯函数、不替调用方清洗输入 —— 这与 {@code contact} 走
         * {@code clamp01}（内部显式判 NaN）的分工不同：那个是公式自身的收敛需要，
         * 这个是存档入口的职责。</p>
         */
        @Test
        @DisplayName("陷阱复现：Math.max(0.0, NaN) 是 NaN，且若进 tick 会永久锁死 contact")
        void nanEmaRatePoisonsTickPermanently() {
            // 用 qReference=1 让「喂 1/tick」对应 Q=Q_ref（现行公式下 target=0.25），
            // 这样对照组的差异最明显。
            VoidCoreConfig.Params p = tuned(m -> m.contactQReference = 1.0D);

            // ① 复现旧清洗的失效：Math.max(0.0, NaN) == NaN，而不是 0。
            double naive = Math.max(0.0D, Double.NaN);
            assertTrue(Double.isNaN(naive), "Math.max(0.0, NaN) 是 NaN —— 这正是旧清洗失效的原因");

            // ② 若不清洗直接进 tick，NaN 会沿 EMA 永久传播。
            CoreMath.State poisoned = new CoreMath.State(0.0D, naive);
            long t = 0L;
            for (int i = 0; i < 500; i++) {
                CoreMath.Result r = CoreMath.tick(ctxOf(p, poisoned, 0), 1, ++t);
                poisoned = new CoreMath.State(r.contact(), r.emaRate(),
                        r.decayStartTick(), r.decayFromContact());
            }
            assertTrue(Double.isNaN(poisoned.emaRate()),
                    "未清洗的 NaN ema 在 tick 中永久滞留");
            assertEquals(0.0D, poisoned.contact(), D, "被污染的 ema 让 contact 永久停在 0");

            // ③ 对照：健康状态同样投料 500 tick 会追随上升，但现行公式在 Q_ref=1、k=1 下的
            // 目标趋向 0.25（ln2/(4·ln2)），并非 1.0。
            // 默认窗口 100 ⇒ 每 tick 权重 0.01；投 1/tick 时 EMA_500 = 1−0.99^500。
            // 独立表达式（不经被测实现）：target = ln(1+EMA_500)/(4·ln2)。
            CoreMath.State healthy = new CoreMath.State(0.0D, 0.0D);
            t = 0L;
            for (int i = 0; i < 500; i++) {
                CoreMath.Result r = CoreMath.tick(ctxOf(p, healthy, 0), 1, ++t);
                healthy = new CoreMath.State(r.contact(), r.emaRate(),
                        r.decayStartTick(), r.decayFromContact());
            }
            double expectedHealthy = Math.log(1.0D + (1.0D - Math.pow(0.99D, 500)))
                    / (4.0D * Math.log(2.0D));
            assertEquals(expectedHealthy, healthy.contact(), 1.0E-9D,
                    "健康状态 500 tick 后应追随到 ln(1+(1−0.99^500))/(4·ln2)≈0.248813，实际="
                            + healthy.contact() + "（与上面 NaN 情况的 0 形成对照）");
        }

        /**
         * 正确的清洗语义（对应 {@code PowerCoreBlockEntity.sanitizeNonNegative}）。
         *
         * <p>把该契约固化成断言，防止有人把它"简化"回 {@code Math.max}。
         * 该方法在 BE 里是 private、测试类不引 MC 类型，所以在此复述其判定逻辑。</p>
         */
        @Test
        @DisplayName("清洗契约：NaN / ±Infinity / 负数一律归 0，正常值原样保留")
        void sanitiseContract() {
            assertTrue(Double.isNaN(Math.max(0.0D, Double.NaN)),
                    "前置事实：Math.max 不能清洗 NaN");

            assertEquals(0.0D, sanitise(Double.NaN), D, "NaN → 0");
            assertEquals(0.0D, sanitise(Double.POSITIVE_INFINITY), D, "+Inf → 0（不许溢出）");
            assertEquals(0.0D, sanitise(Double.NEGATIVE_INFINITY), D, "-Inf → 0");
            assertEquals(0.0D, sanitise(-1.0D), D, "负数 → 0");
            assertEquals(0.0D, sanitise(-0.0D), D, "-0.0 → 0");
            assertEquals(0.0D, sanitise(0.0D), D, "0 → 0");
            assertEquals(4.6D, sanitise(4.6D), D, "正常值原样保留");
            assertEquals(1e-300D, sanitise(1e-300D), D, "极小正数不被吃掉");
        }

        /** 与 {@code PowerCoreBlockEntity.sanitizeNonNegative} 等价的实现（供契约断言）。 */
        private static double sanitise(double v) {
            if (Double.isNaN(v) || Double.isInfinite(v) || v < 0.0D) {
                return 0.0D;
            }
            return v;
        }
    }

    // ---- 9. 过载基础（虚境编织环）-----------------------------------------------------

    @Nested
    @DisplayName("9. 过载基础：allowOvercap 走同一对数曲线，天花板只是千分比表示边界")
    class OvercapFoundation {

        /** 带宽足够大 + 窗口 1：让 effectiveQ 精确等于本 tick 投料量。 */
        private VoidCoreConfig.Params wideOpen() {
            return tuned(m -> {
                m.bandwidthBase = 1.0E9D;
                m.bandwidthPerLevel = 0.0D;
                m.emaWindowTicks = 1;
            });
        }

        @Test
        @DisplayName("allowOvercap=false 仍是 [0,1]：天文级投料也只饱和到 C_max，不越过")
        void disabledPathStaysClamped() {
            VoidCoreConfig.Params p = wideOpen();
            // 20_000_000 跨过默认饱和阈值 65^4−1 = 17_850_624，首次与循环输入一致。
            CoreMath.Result first = CoreMath.tick(ctx(p, 0.0D, 0), 20_000_000, 1L, false);
            assertEquals(1.0D, first.targetContact(), D, "关闭过载时目标必须被 C_max 夹住");

            CoreMath.State state = CoreMath.State.initial();
            long t = 0L;
            for (int i = 0; i < 2_000; i++) {
                CoreMath.Result r = CoreMath.tick(ctxOf(p, state, 0), 20_000_000, ++t, false);
                assertTrue(r.contact() <= 1.0D, "关闭过载时 contact 永不得越过 1，tick=" + i);
                state = new CoreMath.State(r.contact(), r.emaRate(),
                        r.decayStartTick(), r.decayFromContact());
            }
            assertEquals(1.0D, state.contact(), D, "持续天文级投料最终饱和到 1.0");
        }

        @Test
        @DisplayName("真实持续投料 >1：目标与联系度都按 C_max·ratio 越过 1，发电仍按 100% 饱和")
        void enabledPathSustainsAboveOne() {
            VoidCoreConfig.Params p = wideOpen();
            // 现行默认 k=1、qReference=64，喂 100_000_000/tick（窗口 1）：
            //   ratio = ln(1+100_000_000) / (4·ln(1+64))
            //         ≈ 18.42068/16.69755 ≈ 1.1031966827 > 1
            double expectedTarget = Math.log(1.0D + 100_000_000.0D)
                    / (4.0D * Math.log(1.0D + 64.0D));
            assertTrue(expectedTarget > 1.0D, "前置事实：该投料量的对数比值确实越过 1");

            CoreMath.State state = CoreMath.State.initial();
            long t = 0L;
            CoreMath.Result r = null;
            for (int i = 0; i < 5_000; i++) {
                r = CoreMath.tick(ctxOf(p, state, 0), 100_000_000, ++t, true);
                state = new CoreMath.State(r.contact(), r.emaRate(),
                        r.decayStartTick(), r.decayFromContact());
            }
            assertEquals(expectedTarget, r.targetContact(), 1.0E-6D,
                    "目标沿用原表达式 C_max·ratio，只在表示边界处才停");
            assertTrue(r.targetContact() > 1.0D,
                    "实际目标必须越过 1，实际=" + r.targetContact());
            assertEquals(expectedTarget, state.contact(), 1.0E-6D,
                    "5000 tick 内应追到 ≈1.1032，远超 1.0");
            assertTrue(state.contact() > 1.0D,
                    "最终联系度必须越过 1，实际=" + state.contact());
            // 输出侧不动：曲线仍按 clamp01 的 100% 饱和，等于 C=1 时的发电量
            assertEquals(CoreMath.tick(ctx(p, 1.0D, 0), 0).aePerTick(), r.aePerTick(), D,
                    "过载只改联系度数值，不提升发电曲线");
        }

        @Test
        @DisplayName("子上限时开关完全等价：低投料下 true 与 false 逐位相同，且不越过 1")
        void subCapIsUnchanged() {
            VoidCoreConfig.Params p = wideOpen();
            // Q=1 ⇒ ratio = ln(2)/(4·ln65) ≈ 0.0415 < 1，属于「未到饱和点」
            CalculationContext c = ctx(p, 0.0D, 0);
            CoreMath.Result off = CoreMath.tick(c, 1, 1L, false);
            CoreMath.Result on = CoreMath.tick(c, 1, 1L, true);
            assertEquals(off, on, "未越过饱和点时，两个开关必须逐位等价");
            assertTrue(Math.max(on.contact(), on.targetContact()) < 1.0D,
                    "少量投料不得凭空得到过载，实际 target=" + on.targetContact());
        }

        @Test
        @DisplayName("拆除支撑：旧的 >1 衰减起点被重置，contact 不会被钉在 1")
        void disablingClampsStaleDecay() {
            VoidCoreConfig.Params p = wideOpen();
            // 上一台允许过载的核心留下 contact=2.5 / decayFrom=2.5，衰减已进行 5000/20000
            CalculationContext stale = ctx(p, 2.5D, 0.0D, 0L, 2.5D, 0);
            CoreMath.Result r = CoreMath.tick(stale, 0, 5_000L, false);
            assertTrue(r.contact() <= 1.0D,
                    "关闭过载后 contact 不得留在 1 以上，实际=" + r.contact());
            assertEquals(1.0D, r.decayFromContact(), D,
                    "旧的 >1 衰减起点必须被重置，否则整段旧插值把 contact 压在 1");

            // 继续断料 2000 tick：必须真的下降，而不是被旧起点钉住
            CoreMath.State state = new CoreMath.State(r.contact(), r.emaRate(),
                    r.decayStartTick(), r.decayFromContact());
            long t = 5_000L;
            for (int i = 0; i < 2_000; i++) {
                CoreMath.Result next = CoreMath.tick(ctxOf(p, state, 0), 0, ++t, false);
                assertTrue(next.contact() <= 1.0D, "关闭过载后每 tick 都不得超过 1");
                state = new CoreMath.State(next.contact(), next.emaRate(),
                        next.decayStartTick(), next.decayFromContact());
            }
            assertTrue(state.contact() < 0.95D,
                    "重置后的衰减必须真的往下走，实际=" + state.contact());
        }

        @Test
        @DisplayName("持久化与千分比：损坏数据归 0，正常过载值保留，int 编码不溢出")
        void persistedContactIsSafe() {
            assertEquals(0.0D, CoreMath.sanitizeContact(Double.NaN), D, "NaN → 0");
            assertEquals(0.0D, CoreMath.sanitizeContact(Double.POSITIVE_INFINITY), D, "+Inf → 0");
            assertEquals(0.0D, CoreMath.sanitizeContact(-0.5D), D, "负数 → 0");
            assertEquals(2.5D, CoreMath.sanitizeContact(2.5D), D, "正常过载值原样保留");

            assertEquals(500, CoreMath.toContactPermille(0.5D), "0.5 → 500");
            assertEquals(2063, CoreMath.toContactPermille(2.0625D),
                    "2.0625 → 2062.5 → 四舍五入到 2063");
            assertEquals(Integer.MAX_VALUE,
                    CoreMath.toContactPermille(CoreMath.CONTACT_LIMIT),
                    "表示上限 × 1000 恰好是 Integer.MAX_VALUE，不再加一溢出");
            assertEquals(Integer.MAX_VALUE, CoreMath.toContactPermille(1.0E300D),
                    "天文值被夹在表示上限，不会溢出成负数");
            assertEquals(0, CoreMath.toContactPermille(Double.NaN), "损坏数据 → 0 千分比");
        }
    }
}
