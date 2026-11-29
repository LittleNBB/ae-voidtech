package dev.voidcore.modifier;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>新发电公式的独立黄金值测试</b>（M2-059 Step 3a 落地后的公式锁定）。
 *
 * <h2>这个类为什么必须存在（用户裁决）</h2>
 * <p>{@code CalculationContextGoldenTest} 证明的是「重构前后<b>逐位一致</b>」——
 * 它能保证「没改行为」，但<b>不能</b>保证「公式是对的」。若两版实现共享同一个
 * 符号错误（例如把 {@code M_C} 乘进 {@code P_base}，或把 {@code expm1} 写成
 * {@code exp-1}），那个测试会全绿。</p>
 *
 * <p>所以本类的期望值来自<b>另一条独立的核算路径</b>，而不是被测代码：</p>
 * <ul>
 *   <li>每个黄金值都由<b>公式的闭式</b>独立推导：{@code expm1(kC)/expm1(k)} 的分子分母
 *       分别单独求值后相除，再乘 {@code V_max}、加 {@code P_base}，全程手工/纸笔可复核；</li>
 *   <li>并用<b>代数恒等式做交叉校验</b>，不依赖任何一次浮点运行：
 *       {@code F(1,k)=1 ⇒ P_AE(1)=1+V_max=257}；
 *       三个倍率同乘 1.5 必得同一列值；
 *       {@code 641=1+256×2.5}、{@code 1601=1+256×2.5²}、
 *       {@code 10445825=1+256×101×4×101}；</li>
 *   <li><b>没有</b>任何一个期望值是这样得到的：先跑 Java 生产实现、再把结果抄成断言。
 *       那会把 bug 一起固化成「正确」，让「错的算对」—— 正是本类要防的事。</li>
 * </ul>
 * <p>因此每个数值旁都跟一行可从公式手推的演算注释；任何人拿纸笔或
 * {@code python -c} 都能独立复核，不需要相信这份代码，也不需要相信它的作者。</p>
 *
 * <h2>关于注释里的中间量</h2>
 * <p>注释中的乘数/中间项按 10 位小数展示，用它回乘可能差最后一位（约 1e-10）——
 * 因为黄金值是用<b>未舍入</b>的中间量连续算出的。断言值以黄金值为准，
 * 这类 1e-10 的末位差一律落在容差内，不做「凑数」修改。</p>
 *
 * <h2>被测公式</h2>
 * <pre>
 *   P_AE(C) = P_base + V_max · F(C, k) · M_C · η · M_o
 *   F(C, k) = expm1(k·C) / expm1(k)
 *   M_C     = 1 + B_C        M_o = 1 + B_o
 * </pre>
 * <p>三条结构性质被单独锁住，因为它们最容易在「优化」时被无意识破坏：</p>
 * <ol>
 *   <li>{@code P_base} 是<b>加性首项</b>，不乘任何倍率（ADR-F4）；</li>
 *   <li>{@code F} 的端点与 k 无关：{@code F(0,k)=0}、{@code F(1,k)=1}；</li>
 *   <li>{@code k} 只改变<b>中间段形状</b>，不改变端点。</li>
 * </ol>
 *
 * <h2>纯度约束（{@code build.gradle} 的硬约束）</h2>
 * <p>{@code test} 源集<b>零 Minecraft / 零 DFU 依赖</b>，所以本类只 import JDK 与 JUnit，
 * 外加被测包 {@code dev.voidcore.modifier} 自身。这是刻意的：发电公式是纯函数，
 * 它不该需要一个游戏才能被测。</p>
 *
 * <h2>关于容差 1.0E-9</h2>
 * <p>黄金值给到 10 位小数，1e-9 的绝对容差既不宽松到能掩盖符号/系数错误
 * （最小的真实错误量级是 1e-3 以上），也不严苛到因 {@code Math.expm1} 的末位
 * 平台差异误报。不用逐位相等断言：这些是<b>手算的十进制字面量</b>，
 * 不是从同一次浮点运算里复制的位模式。</p>
 */
class NewFormulaGoldenTest {

    /** 绝对容差：黄金值为 10 位小数，1e-9 只容忍末位舍入。 */
    private static final double TOL = 1.0E-9D;

    /** 端点/夹取断言用的更严容差：这些在实现里是恒等式或比较，不该有误差。 */
    private static final double TIGHT = 1.0E-12D;

    /**
     * 只关心输出六因子的最小构造；其余字段取中性值。
     *
     * <p>实参顺序与 {@link CalculationContext} 的 record 组件顺序严格对齐：
     * 5 个联系度映射 + 3 个追随 + 1 个吞吐 + 6 个输出 + 1 个 EMA 窗口
     * + 4 个运行期状态 + traces = 21 个实参。</p>
     *
     * @param pBase {@code P_base}（保底输出，加性首项）
     * @param vMax  {@code V_max}（虚空能获取基数）
     * @param bC    {@code B_C}（联系度产出加成，倍率 = 1 + B_C）
     * @param bO    {@code B_o}（整体输出加成，倍率 = 1 + B_o）
     * @param eta   {@code η}（虚空能转化效率）
     * @param k     {@code k}（曲线形状参数）
     */
    private static CalculationContext out(double pBase, double vMax, double bC, double bO,
                                          double eta, double k) {
        return new CalculationContext(
                64.0, 10.0, 0.0, 1.0, 1.0,   // contact 映射（中性：上限 1.0、无加成）
                0.005, 200, 20000,           // 追随（与输出无关，取配置默认）
                1.0, 20.0,                   // throughput batch / interval（与输出无关）
                pBase, vMax, bC, bO, eta, k, // 输出六因子
                100,                         // emaWindow（与输出无关）
                0.0, 0.0, -1L, 0.0,          // 运行期（与输出无关）
                null);                       // traces：null → 紧凑构造器归一成 Map.of()
    }

    // =====================================================================================
    // 矩阵 1：F 曲线与 k（无升级：P_base=1, V_max=256, B_C=B_o=0, η=1）
    // =====================================================================================

    /**
     * 矩阵 1：{@code P_AE = 1 + 256·expm1(kC)/expm1(k)}。
     *
     * <p>三个 k 覆盖注册表 {@code [0.01, 20.0]} 的两端与默认值 2.0。
     * 端点行（C=0 / C=1）在三个 k 下必须完全相同，中间段必须显著分开 ——
     * 这就是「k 只改形状、不改端点」的可视化证据。</p>
     */
    @Nested
    @DisplayName("矩阵 1：F 曲线与 k（无升级，P_base=1，V_max=256）")
    class Matrix1CurveAndK {

        @Test
        @DisplayName("k=0.01：几乎线性（弱曲率，C=0.5 已过半分位）")
        void curveK001() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 0.01);
            // 1 + 256*expm1(0)/expm1(0.01) = 1 + 0 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // expm1(0.01)=0.0100501671；1 + 256*(0.0010005002/0.0100501671) = 26.4849536861
            assertEquals(26.4849536861, ctx.aePerTick(0.10), TOL);
            // 1 + 256*(0.0025031276/0.0100501671) = 64.7602003745
            assertEquals(64.7602003745, ctx.aePerTick(0.25), TOL);
            // 1 + 256*(0.0050125210/0.0100501671) = 128.6800006667
            assertEquals(128.6800006667, ctx.aePerTick(0.50), TOL);
            // 1 + 256*(0.0060180723/0.0100501671) = 154.2926982147
            assertEquals(154.2926982147, ctx.aePerTick(0.60), TOL);
            // 1 + 256*(0.0075281766/0.0100501671) = 192.7598003755
            assertEquals(192.7598003755, ctx.aePerTick(0.75), TOL);
            // 1 + 256*(0.0090408108/0.0100501671) = 231.2846464867
            assertEquals(231.2846464867, ctx.aePerTick(0.90), TOL);
            // 1 + 256*1 = 257（分子分母同为 expm1(0.01)）
            assertEquals(257.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("k=2.0：默认值（中等曲率）")
        void curveK2() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0);
            // 1 + 256*expm1(0)/expm1(2) = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // expm1(2)=6.3890560989；1 + 256*expm1(0.2)/expm1(2) = 1 + 256*0.0346534378 = 9.8712800782
            assertEquals(9.8712800782, ctx.aePerTick(0.10), TOL);
            // 1 + 256*expm1(0.5)/expm1(2) = 1 + 256*0.1015363241 = 26.9932989674
            assertEquals(26.9932989674, ctx.aePerTick(0.25), TOL);
            // 1 + 256*expm1(1)/expm1(2) = 1 + 256*0.2689414214 = 69.8490038707
            assertEquals(69.8490038707, ctx.aePerTick(0.50), TOL);
            // 1 + 256*expm1(1.2)/expm1(2) = 1 + 256*0.3631392310 = 93.9636433025
            assertEquals(93.9636433025, ctx.aePerTick(0.60), TOL);
            // 1 + 256*expm1(1.5)/expm1(2) = 1 + 256*0.5449457661 = 140.5061161156
            assertEquals(140.5061161156, ctx.aePerTick(0.75), TOL);
            // 1 + 256*expm1(1.8)/expm1(2) = 1 + 256*0.7903593089 = 203.3318829688
            assertEquals(203.3318829688, ctx.aePerTick(0.90), TOL);
            // 1 + 256*expm1(2)/expm1(2) = 1 + 256 = 257
            assertEquals(257.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("k=20.0：极强曲率（低联系度几乎零产出）")
        void curveK20() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 20.0);
            // 1 + 256*expm1(0)/expm1(20) = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // expm1(20)≈4.8516519e8；1 + 256*expm1(2)/expm1(20) = 1 + 256*1.3168805e-8 = 1.0000033712
            assertEquals(1.0000033712, ctx.aePerTick(0.10), TOL);
            // 1 + 256*expm1(5)/expm1(20) = 1 + 256*3.0384010e-7 = 1.0000777833
            assertEquals(1.0000777833, ctx.aePerTick(0.25), TOL);
            // expm1(10)=22025.4657948；1 + 256*expm1(10)/expm1(20) = 1 + 256*4.5397873e-5 = 1.0116218544
            assertEquals(1.0116218544, ctx.aePerTick(0.50), TOL);
            // 1 + 256*expm1(12)/expm1(20) = 1 + 256*3.3546056e-4 = 1.0858779053
            assertEquals(1.0858779053, ctx.aePerTick(0.60), TOL);
            // 1 + 256*expm1(15)/expm1(20) = 1 + 256*0.0067379450 = 2.7249139077
            assertEquals(2.7249139077, ctx.aePerTick(0.75), TOL);
            // 1 + 256*expm1(18)/expm1(20) = 1 + 256*0.1353352816 = 35.6458320523
            assertEquals(35.6458320523, ctx.aePerTick(0.90), TOL);
            // 1 + 256*expm1(20)/expm1(20) = 1 + 256 = 257
            assertEquals(257.0000000000, ctx.aePerTick(1.00), TOL);
        }
    }

    // =====================================================================================
    // 矩阵 2：升级组合（k=2.0 固定）
    // =====================================================================================

    /**
     * 矩阵 2：{@code P_AE = 1 + 256·F(C,2)·(1+B_C)·η·(1+B_o)}。
     *
     * <p>{@code B_C=0.5}、{@code B_o=0.5}、{@code η=1.5} 三列数值<b>完全相同</b>——
     * 这不是巧合也不是抄错：三者都只是「乘一个 1.5」，乘法交换律保证结果一致。
     * 若某天这三列分叉，说明有人给某个倍率加了额外的作用位置
     * （例如把 η 也乘进 {@code P_base}），那正是要抓的 bug。</p>
     */
    @Nested
    @DisplayName("矩阵 2：升级组合（k=2.0 固定）")
    class Matrix2UpgradeCombos {

        @Test
        @DisplayName("无升级：与矩阵 1 的 k=2 列一致（基线）")
        void none() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0);
            // 1 + 256*F(C,2)*1*1*1，与矩阵 1 的 k=2 列逐值相同
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            assertEquals(9.8712800782, ctx.aePerTick(0.10), TOL);
            assertEquals(26.9932989674, ctx.aePerTick(0.25), TOL);
            assertEquals(69.8490038707, ctx.aePerTick(0.50), TOL);
            assertEquals(93.9636433025, ctx.aePerTick(0.60), TOL);
            assertEquals(140.5061161156, ctx.aePerTick(0.75), TOL);
            assertEquals(203.3318829688, ctx.aePerTick(0.90), TOL);
            assertEquals(257.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("仅 B_C=0.5：M_C=1.5（放大虚空能项，不放大 P_base）")
        void contactBonusOnly() {
            CalculationContext ctx = out(1.0, 256.0, 0.5, 0.0, 1.0, 2.0);
            // 1 + 256*0*1.5 = 1（F(0)=0 让整项归零，倍率够不到 P_base）
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // 1 + 8.8712800782*1.5 = 14.3069201173
            assertEquals(14.3069201173, ctx.aePerTick(0.10), TOL);
            // 1 + 25.9932989674*1.5 = 39.9899484511（黄金值取未舍入中间量 → …512，差 1e-10）
            assertEquals(39.9899484512, ctx.aePerTick(0.25), TOL);
            // 1 + 68.8490038707*1.5 = 104.2735058061
            assertEquals(104.2735058061, ctx.aePerTick(0.50), TOL);
            // 1 + 92.9636433025*1.5 = 140.4454649537
            assertEquals(140.4454649537, ctx.aePerTick(0.60), TOL);
            // 1 + 139.5061161156*1.5 = 210.2591741734
            assertEquals(210.2591741734, ctx.aePerTick(0.75), TOL);
            // 1 + 202.3318829688*1.5 = 304.4978244531
            assertEquals(304.4978244531, ctx.aePerTick(0.90), TOL);
            // 1 + 256*1*1.5 = 1 + 384 = 385
            assertEquals(385.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("仅 B_o=0.5：M_o=1.5（与 B_C 列逐值相同）")
        void outputBonusOnly() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.5, 1.0, 2.0);
            // 1 + 256*0*1*1*1.5 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // 1 + 8.8712800782*1.5 = 14.3069201173（交换律：与 B_C 列同值）
            assertEquals(14.3069201173, ctx.aePerTick(0.10), TOL);
            // 1 + 25.9932989674*1.5 = 39.9899484511（黄金值取未舍入中间量 → …512，差 1e-10）
            assertEquals(39.9899484512, ctx.aePerTick(0.25), TOL);
            // 1 + 68.8490038707*1.5 = 104.2735058061
            assertEquals(104.2735058061, ctx.aePerTick(0.50), TOL);
            // 1 + 92.9636433025*1.5 = 140.4454649537
            assertEquals(140.4454649537, ctx.aePerTick(0.60), TOL);
            // 1 + 139.5061161156*1.5 = 210.2591741734
            assertEquals(210.2591741734, ctx.aePerTick(0.75), TOL);
            // 1 + 202.3318829688*1.5 = 304.4978244531
            assertEquals(304.4978244531, ctx.aePerTick(0.90), TOL);
            // 1 + 256*1*1*1.5 = 1 + 384 = 385
            assertEquals(385.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("仅 η=1.5：与两个倍率列逐值相同（三者都是乘 1.5）")
        void efficiencyOnly() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.5, 2.0);
            // 1 + 256*0*1.5 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // 1 + 8.8712800782*1.5 = 14.3069201173
            assertEquals(14.3069201173, ctx.aePerTick(0.10), TOL);
            // 1 + 25.9932989674*1.5 = 39.9899484511（黄金值取未舍入中间量 → …512，差 1e-10）
            assertEquals(39.9899484512, ctx.aePerTick(0.25), TOL);
            // 1 + 68.8490038707*1.5 = 104.2735058061
            assertEquals(104.2735058061, ctx.aePerTick(0.50), TOL);
            // 1 + 92.9636433025*1.5 = 140.4454649537
            assertEquals(140.4454649537, ctx.aePerTick(0.60), TOL);
            // 1 + 139.5061161156*1.5 = 210.2591741734
            assertEquals(210.2591741734, ctx.aePerTick(0.75), TOL);
            // 1 + 202.3318829688*1.5 = 304.4978244531
            assertEquals(304.4978244531, ctx.aePerTick(0.90), TOL);
            // 1 + 256*1*1.5 = 1 + 384 = 385
            assertEquals(385.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("B_C+B_o 同时 +50%：倍率 1.5×1.5 = 2.25")
        void bothBonuses() {
            CalculationContext ctx = out(1.0, 256.0, 0.5, 0.5, 1.0, 2.0);
            // 1 + 256*0*2.25 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // 1 + 8.8712800782*2.25 = 20.9603801760
            assertEquals(20.9603801760, ctx.aePerTick(0.10), TOL);
            // 1 + 25.9932989674*2.25 = 59.4849226767
            assertEquals(59.4849226767, ctx.aePerTick(0.25), TOL);
            // 1 + 68.8490038707*2.25 = 155.9102587091
            assertEquals(155.9102587091, ctx.aePerTick(0.50), TOL);
            // 1 + 92.9636433025*2.25 = 210.1681974306
            assertEquals(210.1681974306, ctx.aePerTick(0.60), TOL);
            // 1 + 139.5061161156*2.25 = 314.8887612601
            assertEquals(314.8887612601, ctx.aePerTick(0.75), TOL);
            // 1 + 202.3318829688*2.25 = 456.2467366797
            assertEquals(456.2467366797, ctx.aePerTick(0.90), TOL);
            // 1 + 256*1*2.25 = 1 + 576 = 577
            assertEquals(577.0000000000, ctx.aePerTick(1.00), TOL);
        }

        @Test
        @DisplayName("三者全变（B_C=0.5, B_o=0.5, η=1.5）→ 倍率 1.5³ = 3.375")
        void allThree() {
            CalculationContext ctx = out(1.0, 256.0, 0.5, 0.5, 1.5, 2.0);
            // 1 + 256*0*3.375 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.00), TOL);
            // 1 + 8.8712800782*3.375 = 30.9405702640
            assertEquals(30.9405702640, ctx.aePerTick(0.10), TOL);
            // 1 + 25.9932989674*3.375 = 88.7273840151
            assertEquals(88.7273840151, ctx.aePerTick(0.25), TOL);
            // 1 + 68.8490038707*3.375 = 233.3653880637
            assertEquals(233.3653880637, ctx.aePerTick(0.50), TOL);
            // 1 + 92.9636433025*3.375 = 314.7522961459
            assertEquals(314.7522961459, ctx.aePerTick(0.60), TOL);
            // 1 + 139.5061161156*3.375 = 471.8331418902
            assertEquals(471.8331418902, ctx.aePerTick(0.75), TOL);
            // 1 + 202.3318829688*3.375 = 683.8701050196
            assertEquals(683.8701050196, ctx.aePerTick(0.90), TOL);
            // 1 + 256*1*3.375 = 1 + 864 = 865
            assertEquals(865.0000000000, ctx.aePerTick(1.00), TOL);
        }
    }

    // =====================================================================================
    // 矩阵 3：η 边界
    // =====================================================================================

    /**
     * 矩阵 3：{@code η} 从 0.01 到 4.0。{@code P_AE = 1 + 256·F(C,2)·η}。
     *
     * <p>三列在 C=0 时必须汇合到 1（{@code F=0} 吞掉 η）；
     * 在 C=1 时必须严格按 η 成比例（3.56 / 257 / 1025）。</p>
     */
    @Nested
    @DisplayName("矩阵 3：η 边界（0.01 / 1.0 / 4.0）")
    class Matrix3EfficiencyBounds {

        @Test
        @DisplayName("η=0.01：几乎关闭虚空能，只剩 P_base")
        void etaTiny() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 0.01, 2.0);
            // 1 + 256*0*0.01 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.0), TOL);
            // 1 + 68.8490038707*0.01 = 1.6884900387
            assertEquals(1.6884900387, ctx.aePerTick(0.5), TOL);
            // 1 + 256*1*0.01 = 1 + 2.56 = 3.56
            assertEquals(3.5600000000, ctx.aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("η=1.0：默认（虚空能全额转化）")
        void etaUnity() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0);
            // 1 + 256*0*1 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.0), TOL);
            // 1 + 68.8490038707*1 = 69.8490038707
            assertEquals(69.8490038707, ctx.aePerTick(0.5), TOL);
            // 1 + 256*1*1 = 257
            assertEquals(257.0000000000, ctx.aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("η=4.0：超频转化")
        void etaQuad() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 4.0, 2.0);
            // 1 + 256*0*4 = 1
            assertEquals(1.0000000000, ctx.aePerTick(0.0), TOL);
            // 68.84900387072*4 = 275.39601548288；1 + 275.39601548288 = 276.3960154829
            assertEquals(276.3960154829, ctx.aePerTick(0.5), TOL);
            // 1 + 256*1*4 = 1 + 1024 = 1025
            assertEquals(1025.0000000000, ctx.aePerTick(1.0), TOL);
        }
    }

    // =====================================================================================
    // 矩阵 4：用户裁决的关键组合（每条单独断言，带裁决说明）
    // =====================================================================================

    /**
     * 矩阵 4：<b>用户裁决的数值</b>（2026-11-29，C=1.0，k=2，η=1）。
     *
     * <p>这四条是「公式定稿」的正式记录。它们不是从代码里跑出来的，而是当天按公式
     * 手算、双方确认过的数字；其中 1601 曾被当成 bug 汇报过一遍，
     * 所以 {@code @DisplayName} 里把「它是预期、不是异常」写死。</p>
     */
    @Nested
    @DisplayName("矩阵 4：用户裁决的关键组合（C=1.0，k=2，η=1）")
    class Matrix4UserVerdict {

        @Test
        @DisplayName("无升级 → 257.0（1 + 256，不是 off-by-one）")
        void noUpgradeIs257() {
            // 1 + 256*1*1*1*1 = 1 + 256 = 257
            assertEquals(257.0, out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("contact 满 3 级（B_C=1.5 ⇒ M_C=2.5）→ 641.0")
        void contactMaxIs641() {
            // B_C = 3 级 × 0.5/级 = 1.5 ⇒ M_C = 1 + 1.5 = 2.5
            // 1 + 256*1*2.5 = 1 + 640 = 641
            assertEquals(641.0, out(1.0, 256.0, 1.5, 0.0, 1.0, 2.0).aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("output 满 3 级（B_o=1.5 ⇒ M_o=2.5）→ 641.0（与 contact 满级同值）")
        void outputMaxIs641() {
            // B_o = 3 级 × 0.5/级 = 1.5 ⇒ M_o = 1 + 1.5 = 2.5
            // 1 + 256*1*1*1*2.5 = 1 + 640 = 641
            assertEquals(641.0, out(1.0, 256.0, 0.0, 1.5, 1.0, 2.0).aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("两者全满 → 1601.0：两个 2.5 相乘的结果，不是异常")
        void bothMaxIs1601() {
            // M_C × M_o = 2.5 × 2.5 = 6.25（不是 2.5 + 2.5 = 5）
            // 1 + 256*1*6.25 = 1 + 1600 = 1601
            //
            // 用户曾把 1601 当 bug 报过一次：「两条满级线不该是 1281 吗？」
            // —— 1281 来自按「加法」叠加（1 + 256*5 = 1281）。
            // 但公式里两个倍率是**连乘**（M_C 与 M_o 各是一个独立乘数），
            // 6.25 倍因此是定义使然。裁决：保留 1601，不改公式、不改 V_max。
            assertEquals(1601.0, out(1.0, 256.0, 1.5, 1.5, 1.0, 2.0).aePerTick(1.0), TOL);
        }
    }

    // =====================================================================================
    // 性质：结构不变量（每条一个 @Test）
    // =====================================================================================

    /** 十条结构性质。它们比具体数值更抗重构 —— 数值可以合法调整，性质不能。 */
    @Nested
    @DisplayName("性质：结构不变量")
    class Properties {

        @Test
        @DisplayName("性质 1：F(0, k) = 0 对 k ∈ {0.01, 2, 20} 全成立")
        void curveAtZeroIsZero() {
            // expm1(k*0)/expm1(k) = expm1(0)/expm1(k) = 0/expm1(k) = 0
            for (double k : new double[]{0.01, 2.0, 20.0}) {
                assertEquals(0.0, out(1.0, 256.0, 0.0, 0.0, 1.0, k).contactCurve(0.0),
                        TIGHT, "F(0," + k + ") 必须为 0");
            }
        }

        @Test
        @DisplayName("性质 2：F(1, k) = 1 对 k ∈ {0.01, 2, 20} 全成立（容差 1e-12）")
        void curveAtOneIsOne() {
            // expm1(k*1)/expm1(k) = expm1(k)/expm1(k) = 1（同一个 double 相除，精确为 1）
            for (double k : new double[]{0.01, 2.0, 20.0}) {
                assertEquals(1.0, out(1.0, 256.0, 0.0, 0.0, 1.0, k).contactCurve(1.0),
                        TIGHT, "F(1," + k + ") 必须为 1");
            }
        }

        @Test
        @DisplayName("性质 3：P_base 不受 B_C/B_o/η 影响（C=0 恒等于 P_base，含极端 100/100/4）")
        void baseIsAdditiveAnchor() {
            // C=0 ⇒ F=0 ⇒ 虚空能项整体为 0，与倍率无关：P_AE = P_base + 0
            double[][] combos = {
                    // {B_C, B_o, η}
                    {0.0, 0.0, 1.0},
                    {0.5, 0.0, 1.0},
                    {0.0, 1.5, 1.0},
                    {100.0, 100.0, 4.0},   // 极端：P_base 若被乘了任一倍率，这里立刻爆炸
            };
            for (double[] c : combos) {
                CalculationContext ctx = out(1.0, 256.0, c[0], c[1], c[2], 20.0);
                // 1 + 256*0*M_C*η*M_o = 1，任何倍率都乘不到那 1 点
                assertEquals(1.0, ctx.aePerTick(0.0), TOL,
                        "C=0 时 P_AE 必须等于 P_base，实际偏离于 B_C=" + c[0]
                                + ", B_o=" + c[1] + ", η=" + c[2]);
            }
        }

        @Test
        @DisplayName("性质 4：B_C 确实改变最终产出（C=0.5 时比值 = 104.2735058061/69.8490038707）")
        void contactBonusChangesOutput() {
            double plain = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(0.5);
            double boosted = out(1.0, 256.0, 0.5, 0.0, 1.0, 2.0).aePerTick(0.5);
            // 1 + 68.8490038707*1 = 69.8490038707
            assertEquals(69.8490038707, plain, TOL);
            // 1 + 68.8490038707*1.5 = 104.2735058061
            assertEquals(104.2735058061, boosted, TOL);
            assertTrue(boosted > plain, "B_C=0.5 必须提高产出");
            // 比值不是 1.5 而是 1.49286…：P_base 没被放大，所以总输出增幅永远小于倍率本身
            assertEquals(104.2735058061 / 69.8490038707, boosted / plain, TOL);
        }

        @Test
        @DisplayName("性质 5：B_o 确实改变最终产出（C=0.5 时比值同上）")
        void outputBonusChangesOutput() {
            double plain = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(0.5);
            double boosted = out(1.0, 256.0, 0.0, 0.5, 1.0, 2.0).aePerTick(0.5);
            // 1 + 68.8490038707*1*1.5 = 104.2735058061（与 B_C 列同值：乘法交换律）
            assertEquals(104.2735058061, boosted, TOL);
            assertTrue(boosted > plain, "B_o=0.5 必须提高产出");
            // 104.2735058061 / 69.8490038707 = 1.49286…
            assertEquals(104.2735058061 / 69.8490038707, boosted / plain, TOL);
        }

        @Test
        @DisplayName("性质 6：η 精确作用于虚空能部分，但 P_AE 不会整体减半")
        void efficiencyScalesVoidEnergyOnly() {
            CalculationContext half = out(1.0, 256.0, 0.0, 0.0, 0.5, 2.0);
            CalculationContext full = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0);
            // 虚空能部分（不含 P_base）严格减半：256 → 128
            assertEquals(256.0, full.voidEnergyOutput(1.0), TOL);
            assertEquals(128.0, half.voidEnergyOutput(1.0), TOL);
            assertEquals(full.voidEnergyOutput(1.0) * 0.5, half.voidEnergyOutput(1.0), TOL);
            // 但 P_AE 从 257 变 129 —— 不是 257/2 = 128.5，因为那 1 点 P_base 没被减
            assertEquals(257.0, full.aePerTick(1.0), TOL);
            assertEquals(129.0, half.aePerTick(1.0), TOL);
            assertFalse(Double.compare(full.aePerTick(1.0) * 0.5, half.aePerTick(1.0)) == 0,
                    "若 P_AE 整体减半，说明 P_base 也被乘了 η —— 违反 ADR-F4");
        }

        @Test
        @DisplayName("性质 7：C=0 时三个乘数均不改变 P_base（升级后 P_AE 仍 == P_base）")
        void upgradesNeverTouchBaseAtZeroContact() {
            // P_base 取 25（非常量），确保断言不是「1 == 1」的巧合：25 + 0 = 25
            assertEquals(25.0, out(25.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(0.0), TOL);
            assertEquals(25.0, out(25.0, 256.0, 1.5, 0.0, 1.0, 2.0).aePerTick(0.0), TOL);
            assertEquals(25.0, out(25.0, 256.0, 0.0, 1.5, 1.0, 2.0).aePerTick(0.0), TOL);
            assertEquals(25.0, out(25.0, 256.0, 0.0, 0.0, 4.0, 2.0).aePerTick(0.0), TOL);
            assertEquals(25.0, out(25.0, 256.0, 1.5, 1.5, 4.0, 2.0).aePerTick(0.0), TOL);
        }

        @Test
        @DisplayName("性质 8：C=1 时三个乘数均有收益（各自 +50% 都把 257 变成 385）")
        void everyMultiplierPaysAtFullContact() {
            // 1 + 256*1*1*1*1 = 257
            assertEquals(257.0, out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(1.0), TOL);
            // 1 + 256*1*1.5*1*1 = 1 + 384 = 385
            assertEquals(385.0, out(1.0, 256.0, 0.5, 0.0, 1.0, 2.0).aePerTick(1.0), TOL);
            // 1 + 256*1*1*1*1.5 = 1 + 384 = 385
            assertEquals(385.0, out(1.0, 256.0, 0.0, 0.5, 1.0, 2.0).aePerTick(1.0), TOL);
            // 1 + 256*1*1*1.5*1 = 1 + 384 = 385
            assertEquals(385.0, out(1.0, 256.0, 0.0, 0.0, 1.5, 2.0).aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("性质 9：contact 满 3 级 + output 满 3 级 = 1601（与矩阵 4 一致）")
        void stackedMaxLevelsIs1601() {
            // M_C = 1 + 1.5 = 2.5；M_o = 1 + 1.5 = 2.5
            // 1 + 256*1*2.5*1*2.5 = 1 + 256*6.25 = 1 + 1600 = 1601
            assertEquals(1601.0, out(1.0, 256.0, 1.5, 1.5, 1.0, 2.0).aePerTick(1.0), TOL);
        }

        @Test
        @DisplayName("性质 10：k 不改变满联系度输出（C=1 恒 257），但改变中间段")
        void kOnlyReshapesTheMiddle() {
            // C=1：expm1(k)/expm1(k) = 1 ⇒ 1 + 256 = 257，与 k 无关
            assertEquals(257.0, out(1.0, 256.0, 0.0, 0.0, 1.0, 0.01).aePerTick(1.0), TOL);
            assertEquals(257.0, out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(1.0), TOL);
            assertEquals(257.0, out(1.0, 256.0, 0.0, 0.0, 1.0, 20.0).aePerTick(1.0), TOL);
            // C=0.5：128.68（近线性）→ 69.85（默认）→ 1.0116（极陡），三者互不相同
            double flat = out(1.0, 256.0, 0.0, 0.0, 1.0, 0.01).aePerTick(0.5);
            double normal = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0).aePerTick(0.5);
            double steep = out(1.0, 256.0, 0.0, 0.0, 1.0, 20.0).aePerTick(0.5);
            assertEquals(128.6800006667, flat, TOL);
            assertEquals(69.8490038707, normal, TOL);
            assertEquals(1.0116218544, steep, TOL);
            assertTrue(flat > normal && normal > steep,
                    "k 越大中间段越低（曲线越晚起势）：实际 " + flat + " / " + normal + " / " + steep);
        }
    }

    // =====================================================================================
    // 边界与异常
    // =====================================================================================

    /** 非法输入不得让 NaN/Infinity 流进产出公式。 */
    @Nested
    @DisplayName("边界与异常输入")
    class Boundaries {

        @Test
        @DisplayName("k=0 时退化为线性：F(C,0) = C（不是 NaN/Infinity）")
        void kZeroDegeneratesToLinear() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 0.0);
            // lim k→0 expm1(kC)/expm1(k) = C：F(0.25,0) = 0.25
            assertEquals(0.25, ctx.contactCurve(0.25), TOL);
            // F(0.5,0) = 0.5
            assertEquals(0.5, ctx.contactCurve(0.5), TOL);
            // 线性时的产出：1 + 256*0.25 = 65；1 + 256*0.5 = 129
            assertEquals(65.0, ctx.aePerTick(0.25), TOL);
            assertEquals(129.0, ctx.aePerTick(0.5), TOL);
            assertFalse(Double.isNaN(ctx.contactCurve(0.6)), "k=0 不得产出 NaN");
            assertFalse(Double.isInfinite(ctx.contactCurve(0.6)), "k=0 不得产出 Infinity");
        }

        @Test
        @DisplayName("k 为 NaN / ±Infinity / 负数时退化为线性，不抛异常")
        void illegalKDegeneratesToLinear() {
            for (double badK : new double[]{Double.NaN, Double.POSITIVE_INFINITY,
                    Double.NEGATIVE_INFINITY, -2.0}) {
                CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, badK);
                double f = ctx.contactCurve(0.5);
                // 非法 k 一律走 lim k→0 分支：F(0.5,k) = 0.5
                assertEquals(0.5, f, TOL, "k=" + badK + " 必须退化为线性");
                assertFalse(Double.isNaN(f), "k=" + badK + " 不得产出 NaN");
                assertFalse(Double.isInfinite(f), "k=" + badK + " 不得产出 Infinity");
                // 线性路径下的完整产出：1 + 256*0.5 = 129
                assertEquals(129.0, ctx.aePerTick(0.5), TOL, "k=" + badK + " 的 P_AE");
            }
        }

        @Test
        @DisplayName("contact 传入 NaN / 负数 / >1 时被 clamp01 处理（NaN→0, -0.5→0, 1.5→1）")
        void contactIsClamped() {
            CalculationContext ctx = out(1.0, 256.0, 0.0, 0.0, 1.0, 2.0);
            // NaN → clamp01 → 0 ⇒ F=0 ⇒ P_AE = P_base = 1
            assertEquals(0.0, CalculationContext.clamp01(Double.NaN), TIGHT);
            assertEquals(1.0, ctx.aePerTick(Double.NaN), TOL);
            // -0.5 → 0 ⇒ F=0 ⇒ 1 + 0 = 1
            assertEquals(0.0, CalculationContext.clamp01(-0.5), TIGHT);
            assertEquals(1.0, ctx.aePerTick(-0.5), TOL);
            // 1.5 → 1 ⇒ F=1 ⇒ 1 + 256 = 257（不会超出满联系度产出）
            assertEquals(1.0, CalculationContext.clamp01(1.5), TIGHT);
            assertEquals(257.0, ctx.aePerTick(1.5), TOL);
        }

        @Test
        @DisplayName("极端倍率 B_C=B_o=100、η=4、C=1：1 + 256*101*4*101 = 10445825")
        void extremeMultipliersDoNotBreak() {
            // F(1,2) = 1 ⇒ 虚空能项 = 256 * 1 * 101 * 4 * 101
            //                      = 256 * 40804 = 10445824
            // P_AE = 1 + 10445824 = 10445825
            CalculationContext ctx = out(1.0, 256.0, 100.0, 100.0, 4.0, 2.0);
            assertEquals(10445825.0, ctx.aePerTick(1.0), TOL);
            // 拆分复核：虚空能部分恰好 10445824，多出来的 1 就是 P_base
            assertEquals(10445824.0, ctx.voidEnergyOutput(1.0), TOL);
            // 且此处无溢出、无 NaN
            assertFalse(Double.isNaN(ctx.aePerTick(1.0)), "极端倍率不得产出 NaN");
            assertFalse(Double.isInfinite(ctx.aePerTick(1.0)), "极端倍率不得产出 Infinity");
        }
    }
}
