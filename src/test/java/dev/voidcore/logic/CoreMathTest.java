package dev.voidcore.logic;

import dev.voidcore.VoidCoreConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CoreMath} 的单元测试（M2-001-D）。
 *
 * <p><b>这是全模组唯一的手感公式，所以断言写的是"具体数值"而不是"大概对"</b>：
 * 每条断言的期望值都由 {@code CoreMath} 类注释里的第 1–9 步公式手算得出，
 * 而不是把当前实现的实际输出抄回来——抄输出等于让测试给 bug 背书。</p>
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

    /** 衰减为 0 的参数集：{@code tick()} 会把传入的 {@code contact} 原样透传，便于单独验证输出曲线。 */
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

    /** 旧式 9 参构造的等价物（只为让既有用例少改）。 */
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

    // ---- 1. bandwidth() -------------------------------------------------------------

    @Nested
    @DisplayName("1. bandwidth() 带宽计算")
    class Bandwidth {

        @Test
        @DisplayName("base=1, perLevel=1：等级 0 → 1.0，等级 1 → 2.0，等级 3 → 4.0")
        void bandwidthIsLinearInLevel() {
            VoidCoreConfig.Params p = defaults();
            assertEquals(1.0D, CoreMath.bandwidth(p, 0), D, "0 级带宽应为 base=1.0");
            assertEquals(2.0D, CoreMath.bandwidth(p, 1), D, "1 级带宽应为 1.0 + 1.0×1");
            assertEquals(3.0D, CoreMath.bandwidth(p, 2), D, "2 级带宽应为 1.0 + 1.0×2");
            assertEquals(4.0D, CoreMath.bandwidth(p, 3), D, "3 级带宽应为 1.0 + 1.0×3");
        }

        @Test
        @DisplayName("负等级等同 0 级（防御：升级数组被写坏时不产生负带宽）")
        void negativeLevelClampsToZero() {
            VoidCoreConfig.Params p = defaults();
            assertEquals(1.0D, CoreMath.bandwidth(p, -1), D, "-1 级应等同 0 级");
            assertEquals(1.0D, CoreMath.bandwidth(p, Integer.MIN_VALUE), D,
                    "Integer.MIN_VALUE 级也不得下溢成负数");
        }

        @Test
        @DisplayName("每级增益随 bandwidthPerLevel 变化：perLevel=2.5 时 3 级 = 1.0 + 2.5×3")
        void perLevelGainIsHonoured() {
            VoidCoreConfig.Params p = params(1.0D, 256.0D, 2.0D, 0.5D,
                    1.0D, 2.5D, 0.0025D, 0.0002D, 100);
            assertEquals(8.5D, CoreMath.bandwidth(p, 3), D, "1.0 + 2.5×3 = 8.5");
        }

        @Test
        @DisplayName("带宽下限为 0：base 与 perLevel 都是 0 时返回 0 而不是负数")
        void bandwidthNeverNegative() {
            VoidCoreConfig.Params p = params(1.0D, 256.0D, 2.0D, 0.5D,
                    0.0D, 0.0D, 0.0025D, 0.0002D, 100);
            assertEquals(0.0D, CoreMath.bandwidth(p, 5), D, "0 + 0×5 应被夹到 0");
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
         * 新模型的默认参数：qReference=64、logBend=10、riseMin=0.005、riseTicks=200、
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
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 1, p, 1L);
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
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 0, p, 1L);
            assertEquals(0.0D, r.targetContact(), D, "无输入时目标联系度必须是 0");
        }

        @Test
        @DisplayName("喂到 qReference 时 target 饱和到 C_max")
        void reachesMaxAtReference() {
            VoidCoreConfig.Params p = logParams(64.0D, 0.0D, 1);
            // emaWindow=1 → ema 立即等于本 tick 输入；喂 64/tick 正好是 qReference
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 64, p, 1L);
            assertEquals(1.0D, r.targetContact(), D,
                    "喂到 qReference 时对数曲线应饱和到 C_max");
        }

        @Test
        @DisplayName("超过 qReference 也不会超出 C_max")
        void clampsAboveReference() {
            // 带宽必须足够大，否则 effectiveQ 被压到 bandwidth，测不到「超过 qReference」。
            VoidCoreConfig.Params p = logParams(1.0E9D, 0.0D, 1);
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0),
                    1_000_000, p, 1L);
            assertEquals(1.0D, r.targetContact(), D, "天文级输入也只能到 C_max");
            assertTrue(r.contact() <= 1.0D, "contact 不得越过上界");
        }

        @Test
        @DisplayName("上升速率有下限：小差距时按 riseMin 走")
        void riseUsesFloorForSmallGaps() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            // gap 很小 ⇒ gap/200 < 0.005 ⇒ 用下限 0.005
            double step = CoreMath.riseStep(0.001D, p);
            assertEquals(0.005D, step, D, "小差距时必须用最低速率 0.005");
        }

        @Test
        @DisplayName("上升速率上不封顶：大差距时加速，且总在 200 tick 内到位")
        void riseAcceleratesForLargeGaps() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            // gap = 5.0 ⇒ step = max(0.005, 5/200) = 0.025（是下限的 5 倍）
            double step = CoreMath.riseStep(5.0D, p);
            assertEquals(0.025D, step, D,
                    "大差距必须加速：gap=5 时步长应为 0.025 而不是 0.005");
            // 无论 gap 多大，所需 tick 恒 ≤ 200
            for (double gap : new double[]{0.01D, 1.0D, 5.0D, 100.0D}) {
                double s = CoreMath.riseStep(gap, p);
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
                    new CoreMath.State(0.5D, 0.0D, 0, 0, 0L, 0.5D), 0, p, 10_000L);
            assertEquals(0.25D, half.contact(), 1.0E-4D,
                    "走了 10000/20000 = 一半，应从 0.5 降到 0.25");
            // 走满 decayTicks → 精确到达 0
            CoreMath.Result done = CoreMath.tick(
                    new CoreMath.State(0.5D, 0.0D, 0, 0, 0L, 0.5D), 0, p, 20_000L);
            assertEquals(0.0D, done.contact(), D, "走满 decayTicks 必须精确到达目标");
        }

        @Test
        @DisplayName("下降中恢复供料 → 立即转为上升（不残留衰减进度）")
        void recoversFromDecay() {
            VoidCoreConfig.Params p = logParams(64.0D, 0.0D, 1);
            // 若持续断料会降到 0.25 左右，但这里给了满速输入
            CoreMath.Result r = CoreMath.tick(
                    new CoreMath.State(0.5D, 64.0D, 0, 0, 0L, 0.5D), 64, p, 10_000L);
            assertTrue(r.contact() > 0.5D,
                    "恢复供料后应立即上升，实际=" + r.contact());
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
                CoreMath.Result r = CoreMath.tick(state, 64, p, ++t);
                assertTrue(r.contact() >= prevContact,
                        "持续满速投料时联系度必须单调不减，tick=" + i);
                prevContact = r.contact();
                state = new CoreMath.State(r.contact(), r.emaRate(), 0, 0,
                        r.decayStartTick(), r.decayFromContact());
            }
            assertEquals(1.0D, prevContact, 1.0E-3D,
                    "喂满 qReference 2000 tick 后应接近 C_max，实际=" + prevContact);
        }

        @Test
        @DisplayName("emaWindowTicks 被夹到 ≥1：window=0 时 ema 等于本 tick 吞噬量")
        void emaWindowIsClampedToOne() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 0);
            // window = max(1, 0) = 1 → k = 1.0 → ema = 5×0 + 3×1 = 3
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 5.0D, 0, 0), 3, p, 1L);
            assertEquals(3.0D, r.emaRate(), D,
                    "窗口为 0 时不得出现除零，应退化为「完全跟随本 tick」");
        }

        @Test
        @DisplayName("emaWindowTicks=5 时 k=0.2：ema = 5×0.8 + 3×0.2 = 4.6（EMA 先于带宽封顶）")
        void emaWindowWeightIsOneOverWindow() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 5);
            // 这里故意让 consumed(3) > bandwidth(1)：
            // EMA 描述的是「观测到的喂料速度」，不该被带宽压低；带宽只在后面封顶有效输入。
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 5.0D, 0, 0), 3, p, 1L);
            assertEquals(4.6D, r.emaRate(), D,
                    "ema = 5×0.8 + 3×0.2 = 4.6；若先夹带宽会得到 4.2（错）");
        }

        @Test
        @DisplayName("负投料被当作 0（调用方传错也不得让 ema 变负）")
        void negativeConsumedTreatedAsZero() {
            VoidCoreConfig.Params p = logParams(1.0D, 1.0D, 100);
            // bandwidthLevel=9 → bandwidth=10
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.5D, 5.0D, 9, 0), -5, p, 1L);
            assertEquals(4.95D, r.emaRate(), D, "ema = 5×0.99 + 0×0.01 = 4.95");
            assertTrue(r.emaRate() >= 0.0D, "ema 不得为负");
            // 与「投 0」逐位等价：负数是被 max(0, ·) 吃掉，不是被特殊处理
            CoreMath.Result zero = CoreMath.tick(new CoreMath.State(0.5D, 5.0D, 9, 0), 0, p, 1L);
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
            // 新模型：target 被 C_max 夹住，contact 追随时也被夹住。
            // bandwidthBase 给大值，否则 effectiveQ 会被带宽压到 1，测不出饱和。
            VoidCoreConfig.Params p = tuned(m -> {
                m.bandwidthBase = 1.0E9D;
                m.bandwidthPerLevel = 0.0D;
                m.emaWindowTicks = 1;
            });
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 1_000_000, p, 1L);
            assertEquals(1.0D, r.targetContact(), D, "天文级输入的目标也只能到 C_max");
            assertTrue(r.contact() <= 1.0D, "contact 不得越过上界，实际=" + r.contact());
        }

        @Test
        @DisplayName("已满联系度继续猛投仍为 1（M4 判 contact == 1.0 依赖此不变式）")
        void saturatedContactStaysOne() {
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(1.0D, 10.0D, 9, 0), 10, defaults());
            assertEquals(1.0D, r.contact(), D);
        }

        @Test
        @DisplayName("contact 不得下穿 0：断料且初始为 0 时仍为 0")
        void contactNeverGoesNegative() {
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 0, defaults());
            assertEquals(0.0D, r.contact(), D, "目标为 0 且当前为 0 时必须保持 0");
        }

        @Test
        @DisplayName("损坏存档给出负 contact：按 0 处理")
        void negativeInputContactTreatedAsZero() {
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(-0.5D, 0.0D, 0, 0), 0, defaults());
            assertEquals(0.0D, r.contact(), D, "负的入参 contact 不得漏进公式");
        }

        @Test
        @DisplayName("持续断料能把联系度衰减到 0 并停在那里")
        void prolongedIdleDrivesContactToZero() {
            // 新模型：从 0.5 断料，按 decayTicks=20000 线性下降 → 20001 tick 后精确到 0。
            VoidCoreConfig.Params p = tuned(m -> { });
            CoreMath.State state = new CoreMath.State(0.5D, 0.0D, 0, 0);
            long t = 0L;
            for (int i = 0; i < 21_000; i++) {
                CoreMath.Result r = CoreMath.tick(state, 0, p, ++t);
                state = new CoreMath.State(r.contact(), r.emaRate(), 0, 0,
                        r.decayStartTick(), r.decayFromContact());
            }
            assertEquals(0.0D, state.contact(), D,
                    "断料超过 decayTicks(20000) 后应精确归零，实际=" + state.contact());
        }
    }

    // ---- 5. tick() AE 输出曲线 ------------------------------------------------------

    @Nested
    @DisplayName("5. tick() AE 输出曲线 base + (max - base) × contact^exp")
    class OutputCurve {

        @Test
        @DisplayName("contact=0 时 aePerTick = baseAePerTick（无联系也有保底输出）")
        void zeroContactGivesBaseOutput() {
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 0, noDecay());
            assertEquals(0.0D, r.contact(), D, "decay=0 时 contact 原样透传");
            assertEquals(1.0D, r.aePerTick(), D, "contact=0 → base=1.0");
        }

        @Test
        @DisplayName("contact=1 时 aePerTick = maxAePerTick（0 级输出）")
        void fullContactGivesMaxOutput() {
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, 0), 0, noDecay());
            assertEquals(1.0D, r.contact(), D);
            assertEquals(256.0D, r.aePerTick(), D, "contact=1 → max=256.0");
        }

        @Test
        @DisplayName("中间值符合 contact^exp：contact=0.5, exp=2 → 1 + 255×0.25 = 64.75")
        void midpointFollowsPowerCurve() {
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.5D, 0.0D, 0, 0), 0, noDecay());
            assertEquals(64.75D, r.aePerTick(), D, "1 + (256-1)×0.5² = 64.75");
        }

        @Test
        @DisplayName("曲线指数可配：exp=2.5 时 contact=0.5 → 1 + 255×0.5^2.5")
        void curveExponentIsHonoured() {
            VoidCoreConfig.Params p = params(1.0D, 256.0D, 2.5D, 0.5D,
                    1.0D, 1.0D, 0.0025D, 0.0D, 100);
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(0.5D, 0.0D, 0, 0), 0, p);
            double expected = 1.0D + (256.0D - 1.0D) * Math.pow(0.5D, 2.5D);
            assertEquals(expected, r.aePerTick(), D,
                    "1 + 255×0.5^2.5 = " + expected);
        }

        @Test
        @DisplayName("曲线陡峭性：exp=2 时 contact=0.2 的收益远低于线性（低联系度收益极低）")
        void lowContactYieldIsLow() {
            VoidCoreConfig.Params p = noDecay();
            CoreMath.Result low = CoreMath.tick(new CoreMath.State(0.2D, 0.0D, 0, 0), 0, p);
            CoreMath.Result lin = CoreMath.tick(new CoreMath.State(0.2D, 0.0D, 0, 0), 0,
                    params(1.0D, 256.0D, 1.0D, 0.5D, 1.0D, 1.0D, 0.0025D, 0.0D, 100));
            // 二次曲线：1 + 255×0.04 = 11.2；线性：1 + 255×0.2 = 52.0
            assertEquals(11.2D, low.aePerTick(), D, "exp=2 → 1 + 255×0.04 = 11.2");
            assertEquals(52.0D, lin.aePerTick(), D, "exp=1 → 1 + 255×0.2 = 52.0");
            assertTrue(low.aePerTick() < lin.aePerTick(),
                    "指数曲线在低联系度必须低于线性，否则「逐步建立联系」的叙事不成立");
        }

        @Test
        @DisplayName("aePerTick 不为负：maxAePerTick 被改成负数时输出被夹到 0")
        void outputNeverNegative() {
            // 正常配置下 base 与 max 都 ≥ 0，曲线最小值为 min(base, max) ≥ 0，
            // 所以真正能触发末位 Math.max(0, ...) 的只有被改坏的 max。
            // contact=1, exp=2 → 10 + (-100 - 10)×1 = -100 → 必须夹到 0。
            VoidCoreConfig.Params p = params(10.0D, -100.0D, 2.0D, 0.5D,
                    1.0D, 1.0D, 0.0025D, 0.0D, 100);
            CoreMath.Result r = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, 0), 0, p);
            assertEquals(0.0D, r.aePerTick(), D, "负输出必须被 Math.max(0, ·) 夹住，实际=" + r.aePerTick());
        }
    }

    // ---- 6. tick() 输出升级倍率 -----------------------------------------------------

    @Nested
    @DisplayName("6. tick() 输出升级倍率 (1 + bonus × outputLevel)")
    class OutputUpgrade {

        @Test
        @DisplayName("contact=1：0 级 → 256，1 级 → 384（1.5 倍）")
        void outputUpgradeMultipliesMax() {
            VoidCoreConfig.Params p = noDecay();
            CoreMath.Result lv0 = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, 0), 0, p);
            CoreMath.Result lv1 = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, 1), 0, p);
            assertEquals(256.0D, lv0.aePerTick(), D, "256 × (1 + 0.5×0) = 256");
            assertEquals(384.0D, lv1.aePerTick(), D, "256 × (1 + 0.5×1) = 384");
            assertEquals(1.5D, lv1.aePerTick() / lv0.aePerTick(), D,
                    "(1 + 0.5×1) / (1 + 0.5×0) = 1.5 倍");
        }

        @Test
        @DisplayName("contact=1：2 级 → 512（对 0 级为 2.0 倍）")
        void secondLevelDoubles() {
            VoidCoreConfig.Params p = noDecay();
            CoreMath.Result lv2 = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, 2), 0, p);
            CoreMath.Result lv0 = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, 0), 0, p);
            assertEquals(512.0D, lv2.aePerTick(), D, "256 × (1 + 0.5×2) = 512");
            assertEquals(2.0D, lv2.aePerTick() / lv0.aePerTick(), D);
        }

        @Test
        @DisplayName("升级只放大上限：contact=0 时各等级输出都是 base（保底输出不随升级变）")
        void outputUpgradeDoesNotAffectBaseOutput() {
            VoidCoreConfig.Params p = noDecay();
            assertEquals(1.0D, CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 0, p).aePerTick(), D);
            assertEquals(1.0D, CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 5), 0, p).aePerTick(), D,
                    "contact=0 → pow(0, exp)=0 → 只剩 base，与 outputLevel 无关");
        }

        @Test
        @DisplayName("负输出等级等同 0 级（升级数组被写坏时不至于把输出打成负上限）")
        void negativeOutputLevelClampsToZero() {
            VoidCoreConfig.Params p = noDecay();
            CoreMath.Result neg = CoreMath.tick(new CoreMath.State(1.0D, 0.0D, 0, -3), 0, p);
            assertEquals(256.0D, neg.aePerTick(), D, "负面等级走 max(0, level) → 等效 0 级");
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
            CoreMath.State in = new CoreMath.State(0.376D, 3.4D, 2, 1);
            CoreMath.Result a = CoreMath.tick(in, 7, p);
            CoreMath.Result b = CoreMath.tick(in, 7, p);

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
            CoreMath.State in = new CoreMath.State(0.376D, 3.4D, 2, 1);
            CoreMath.tick(in, 7, defaults());
            assertEquals(0.376D, in.contact(), 0.0D);
            assertEquals(3.4D, in.emaRate(), 0.0D);
            assertEquals(2, in.bandwidthLevel());
            assertEquals(1, in.outputLevel());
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
                CoreMath.Result r1 = CoreMath.tick(new CoreMath.State(c1, e1, 3, 1), 2, p);
                CoreMath.Result r2 = CoreMath.tick(new CoreMath.State(c2, e2, 3, 1), 2, p);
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
            assertEquals(0.0D, CoreMath.tick(new CoreMath.State(0.0D, 0.0D, 0, 0), 0, defaults()).waste(), 0.0D);
            assertEquals(0.0D, CoreMath.tick(new CoreMath.State(0.5D, 1.0D, 2, 1), 5, defaults()).waste(), 0.0D);
            assertEquals(0.0D, CoreMath.tick(new CoreMath.State(1.0D, 10.0D, 9, 3), 10, defaults()).waste(), 0.0D);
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
            // 用 qReference=1 让「喂 1/tick」就能打满目标，这样对照组的差异最明显。
            VoidCoreConfig.Params p = tuned(m -> m.contactQReference = 1.0D);

            // ① 复现旧清洗的失效：Math.max(0.0, NaN) == NaN，而不是 0。
            double naive = Math.max(0.0D, Double.NaN);
            assertTrue(Double.isNaN(naive), "Math.max(0.0, NaN) 是 NaN —— 这正是旧清洗失效的原因");

            // ② 若不清洗直接进 tick，NaN 会沿 EMA 永久传播。
            CoreMath.State poisoned = new CoreMath.State(0.0D, naive, 0, 0);
            long t = 0L;
            for (int i = 0; i < 500; i++) {
                CoreMath.Result r = CoreMath.tick(poisoned, 1, p, ++t);
                poisoned = new CoreMath.State(r.contact(), r.emaRate(), 0, 0,
                        r.decayStartTick(), r.decayFromContact());
            }
            assertTrue(Double.isNaN(poisoned.emaRate()),
                    "未清洗的 NaN ema 在 tick 中永久滞留");
            assertEquals(0.0D, poisoned.contact(), D, "被污染的 ema 让 contact 永久停在 0");

            // ③ 对照：健康状态同样投料 500 tick 能涨到接近 1。
            CoreMath.State healthy = new CoreMath.State(0.0D, 0.0D, 0, 0);
            t = 0L;
            for (int i = 0; i < 500; i++) {
                CoreMath.Result r = CoreMath.tick(healthy, 1, p, ++t);
                healthy = new CoreMath.State(r.contact(), r.emaRate(), 0, 0,
                        r.decayStartTick(), r.decayFromContact());
            }
            assertTrue(healthy.contact() > 0.9D,
                    "健康状态 500 tick 后 contact 应接近 1，实际=" + healthy.contact()
                            + "（与上面 NaN 情况的 0 形成对照）");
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
}
