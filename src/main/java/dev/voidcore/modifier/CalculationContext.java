package dev.voidcore.modifier;

import java.util.Collections;
import java.util.Map;


import dev.voidcore.VoidCoreConfig;

/**
 * 计算上下文：{@code CoreMath} 的<b>唯一</b>入参。
 *
 * <h2>它的存在是为了什么</h2>
 * <p>改造前 {@code CoreMath} 接受 {@code VoidCoreConfig.Params} + {@code State}，
 * 而 {@code State} 里带 {@code bandwidthLevel} / {@code outputLevel} 两个等级字段。
 * 每加一个「按等级增长」的因子，都要改 {@code State}、{@code CoreMath.tick}、
 * {@code PowerCoreBlockEntity} 三处 —— 这正是 M2-057 要消灭的。</p>
 *
 * <p>现在 {@code CoreMath} 只认识本类：<b>它不知道节点、不知道等级、不知道存档</b>。
 * 加因子 = 在这里加一个字段 + 在 {@link FactorRegistry} 加一行。</p>
 *
 * <h2>M2-059 Step 3a：新发电公式已接入</h2>
 * <p>本类现在承载完整的输出链条：
 * <pre>
 *   P_AE = P_base + V_max · F(C, k) · M_C · η · M_o
 *   F(C, k) = expm1(k·C) / expm1(k)
 *   M_C = 1 + B_C      M_o = 1 + B_o
 * </pre>
 * 六个输出因子（{@code base_ae} / {@code max_void_energy} / {@code contact_bonus} /
 * {@code multiplier_bonus} / {@code efficiency} / {@code contact_curve_k}）全部在这里
 * 以<b>已合并的最终值</b>出现。</p>
 *
 * <h2>等级字段已删除（Step 3a）</h2>
 * <p>{@code legacyBandwidthLevel} / {@code legacyOutputLevel} 两个字段<b>已移除</b>。
 * 原因：它们让 {@code CoreMath} 认识「等级」这个概念，与新架构冲突。现在等级信息
 * 在 {@link ModifierCollector} 里就已经折算成因子贡献，{@code CoreMath} 看到的是数值。</p>
 *
 * <h2>派生值不存字段</h2>
 * <p>{@link #contactMax()} / {@link #contactOutputMultiplier()} / {@link #outputMultiplier()}
 * 是方法而不是 record 组件，因为存下来就有两个真相：改了一个忘了另一个，
 * 症状是「界面显示上限 1.0 但实际按 1.2 算」。方法每次重算，成本是几次浮点运算。</p>
 *
 * @see ModifierCollector 从「节点等级」构建本类的唯一入口
 */
public record CalculationContext(
        // ---- 联系度目标映射（② CONTACT_TARGET）--------------------------------------------
        double contactQReference,
        double contactLogBend,
        double contactCapBonus,
        double contactCapBase,
        double contactCapLimit,

        // ---- 联系度追随（③ CONTACT_FOLLOW）------------------------------------------------
        double contactRiseMin,
        int contactRiseTicks,
        int contactDecayTicks,

        // ---- 吞吐（① THROUGHPUT，M2-061 三段式）--------------------------------------------
        /**
         * 单次吞吐量（个/次）：
         * {@code (throughput.base + Σbatch_bonus) × (1 + Σbatch_ratio)}。
         *
         * <p><b>已由收集层算好，不是原始因子</b>。原因同下：CoreMath 不认识等级，
         * 也不该知道「基数/比例」怎么组合——那是收集层的职责。</p>
         */
        double throughputBatch,
        /**
         * 吞噬间隔（tick），默认 20（1 秒一次）。下限 1。
         *
         * <p>与 {@link #throughputBatch} 一起决定实际速率：
         * {@code 吞吐/秒 = throughputBatch × 20 / interval}。</p>
         */
        double throughputInterval,

        // ---- 输出（④ OUTPUT）--------------------------------------------------------------
        /** {@code output.base_ae} —— P_base，独立保底发电量（不是虚空能）。 */
        double outputBaseAe,
        /** {@code output.max_void_energy} —— V_max，虚空能获取基数。 */
        double outputMaxVoidEnergy,
        /** {@code output.contact_bonus} —— B_C，联系度产出加成；倍率 = 1 + B_C。 */
        double outputContactBonus,
        /** {@code output.multiplier_bonus} —— B_o，整体输出加成；倍率 = 1 + B_o。 */
        double outputMultiplierBonus,
        /** {@code output.efficiency} —— η，虚空能转化效率。 */
        double outputEfficiency,
        /** {@code output.contact_curve_k} —— k，输出曲线形状参数。 */
        double outputContactCurveK,

        // ---- 运行期状态（不是因子，但计算需要）--------------------------------------------
        /**
         * EMA 窗口（tick）。默认 100。
         *
         * <p>它是<b>观测器参数</b>而不是因子：它决定「把喂料速度平滑成多长的记忆」，
         * 不改变任何产出。因此不走 {@link FactorRegistry}，也不允许数据包调它
         * （调它等于改手感基线，属于 B 档配置项）。</p>
         */
        int emaWindowTicks,
        /** 当前联系度 [0,1]。 */
        double currentContact,
        /** 平滑后的喂料速度（个/tick）。 */
        double emaRate,
        /** 下降进度：起始 tick；{@code -1} = 不在下降。 */
        long decayStartTick,
        /** 下降起点联系度。 */
        double decayFromContact,

        // ---- 诊断 ------------------------------------------------------------------------
        Map<String, FactorMerger.FactorTrace> traces) {

    public CalculationContext {
        traces = traces == null ? Map.of() : Collections.unmodifiableMap(traces);
    }

    // =====================================================================================
    // 派生值
    // =====================================================================================

    /**
     * 联系度上限：{@code min(cap_base + cap_bonus, cap_limit)}。
     *
     * <p>用户裁决的组合式（`docs/design/FACTOR_SPEC.md` §1.1）。
     * 默认 {@code cap_base=1.0, cap_bonus=0.0, cap_limit=1.0} ⇒ 结果 1.0。</p>
     */
    public double contactMax() {
        return Math.min(this.contactCapBase + this.contactCapBonus, this.contactCapLimit);
    }

    /**
     * 联系度产出倍率：{@code M_C = 1 + B_C}（`docs/design/FACTOR_SPEC.md` §2.2）。
     *
     * <p><b>为什么存 B_C 而不是 M_C</b>：若因子直接存倍率且默认为 0，
     * 「没买升级」的玩家会得到 {@code M_C = 0} ⇒ 输出恒为 0，公式在无升级状态下直接死掉。
     * 存增量则默认 0 表示「无加成」，倍率退化为 1 —— <b>恒等元是 1，不是 0</b>。</p>
     */
    public double contactOutputMultiplier() {
        return 1.0D + this.outputContactBonus;
    }

    /** 整体输出倍率：{@code M_o = 1 + B_o}。理由同 {@link #contactOutputMultiplier()}。 */
    public double outputMultiplier() {
        return 1.0D + this.outputMultiplierBonus;
    }

    /**
     * 输出曲线：{@code F(C, k) = expm1(k·C) / expm1(k)}。
     *
     * <p><b>为什么用 {@code Math.expm1}</b>：{@code exp(x)-1} 在 x 很小时有严重相消误差。
     * k 的范围下界是 0.01，那时 {@code expm1(0.01) ≈ 0.01005}，而 {@code exp(0.01)-1}
     * 只有约 13 位有效数字（相对误差 ~5e-14）。黄金值容差 1e-12 时这会累积成假失败。</p>
     *
     * <p><b>边界</b>：{@code F(0,k)=0}、{@code F(1,k)=1}（对任意 k 恒成立，由
     * {@code expm1(0)=0} 与 {@code expm1(k)/expm1(k)=1} 直接得到）。</p>
     *
     * <p><b>k 退化防护</b>：{@code k<=0} 时分母为 0，数学上对应 {@code lim k→0 F = C}。
     * 这里直接返回 {@code C}（线性），而不是让 NaN/Infinity 流过。正常路径不会走到——
     * {@link FactorRegistry} 把 k 夹在 {@code [0.01, 20.0]}，但这是调用方不可控的兜底。</p>
     */
    public double contactCurve(double contact) {
        double c = clamp01(contact);
        double k = this.outputContactCurveK;
        if (!(k > 0.0D) || Double.isNaN(k) || Double.isInfinite(k)) {
            // k 非法（=0 会让分母为 0）：退化为线性。这不是「容错」，是 lim k→0 的正确值。
            return c;
        }
        double denominator = Math.expm1(k);
        if (!(denominator > 0.0D)) {
            // k 极小导致 expm1 下溢（实际不会：k>=0.01 时 den≈0.01005）。
            return c;
        }
        return Math.expm1(k * c) / denominator;
    }

    /**
     * 虚空能产出（不含 P_base）：{@code V_max · F(C,k) · M_C · η · M_o}。
     *
     * <p>拆出来是为了让 {@code P_base} 的独立性可被单独测试——
     * 这是 ADR-F4 的核心断言：{@code P_base} 不乘任何倍率。</p>
     */
    public double voidEnergyOutput(double contact) {
        return this.outputMaxVoidEnergy
                * contactCurve(contact)
                * contactOutputMultiplier()
                * this.outputEfficiency
                * outputMultiplier();
    }

    /**
     * 新发电公式：{@code P_AE = P_base + V_max·F(C,k)·M_C·η·M_o}。
     *
     * <p><b>P_base 是加性首项</b>，不受联系度、{@code M_C}、η、{@code M_o} 影响
     * （ADR-F4）。{@code C=0} 时 {@code F=0}，本方法返回恰好 {@code P_base}。</p>
     *
     * <p><b>C=1 且全部默认</b>：{@code 1 + 36864·1·1·1·1 = 36865}。这是公式定义直接推出的
     * 结果，不是 off-by-one（用户 2026-11-29 明确要求不改 V_max=255、不删 P_base）。</p>
     */
    public double aePerTick(double contact) {
        return this.outputBaseAe + voidEnergyOutput(contact);
    }

    /**
     * 吞吐速率（个/tick，摊销值）—— {@code 单次量 / 间隔}。
     *
     * <p><b>M2-061 语义变更</b>：旧版这里是「本 tick 能吃多少」的硬上限，
     * 现在是「长期平均每 tick 吃多少」。差异在<b>短窗口</b>：间隔 20t 时，
     * 核心不是每 tick 吃 1 个，而是每 20 tick 一口气吃 20 个。</p>
     *
     * <p><b>为什么保留这个名字</b>：它是「喂料速度」这个物理量的正确表达，
     * 且 {@code EMA} / {@code contactTarget} 都按速率工作，语义正好对上。</p>
     *
     * <p><b>为什么不直接给 CoreMath 原始因子</b>：{@code CoreMath} 不认识
     * 「基数 / 比例 / 间隔」这三个概念，只知道「速率」。拆分与组合在收集层做。</p>
     */
    public double throughputPerTick() {
        double interval = Math.max(1.0D, this.throughputInterval);
        return Math.max(0.0D, this.throughputBatch / interval);
    }

    /**
     * 兼容旧调用点的名字（{@code CoreMath} / BE 仍读 {@code bandwidth()}）。
     *
     * @deprecated 语义已从「tick 上限」变成「摊销速率」，请用
     *             {@link #throughputPerTick()}。保留此方法只是为了让调用点
     *             不必在同一提交里全部改名。
     */
    @Deprecated
    public double bandwidth() {
        return throughputPerTick();
    }

    /**
     * 单次吞噬量（个/次）。{@code CoreMath} 在「该吞的 tick」用它做一次结算。
     */
    public double throughputBatch() {
        return Math.max(0.0D, this.throughputBatch);
    }

    /** 吞噬间隔（tick），已夹到 {@code >= 1}。 */
    public double consumeInterval() {
        return Math.max(1.0D, this.throughputInterval);
    }

    /** 把值夹到 [0,1]；{@code NaN} 视为 0（防止损坏存档把 NaN 带进公式）。 */
    public static double clamp01(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(value, 1.0D);
    }

    // =====================================================================================
    // 只换轨迹的副本（诊断用）
    // =====================================================================================

    /** 只换轨迹的副本（诊断用）。 */
    public CalculationContext withTraces(Map<String, FactorMerger.FactorTrace> t) {
        return new CalculationContext(this.contactQReference, this.contactLogBend,
                this.contactCapBonus, this.contactCapBase, this.contactCapLimit,
                this.contactRiseMin, this.contactRiseTicks, this.contactDecayTicks,
                this.throughputBatch, this.throughputInterval,
                this.outputBaseAe, this.outputMaxVoidEnergy, this.outputContactBonus,
                this.outputMultiplierBonus, this.outputEfficiency, this.outputContactCurveK,
                this.emaWindowTicks,
                this.currentContact, this.emaRate, this.decayStartTick, this.decayFromContact,
                t);
    }

    /** 只换运行期状态的副本（每 tick 从存档状态推进时用）。 */
    public CalculationContext withState(double contact, double ema,
                                        long decayStart, double decayFrom) {
        return new CalculationContext(this.contactQReference, this.contactLogBend,
                this.contactCapBonus, this.contactCapBase, this.contactCapLimit,
                this.contactRiseMin, this.contactRiseTicks, this.contactDecayTicks,
                this.throughputBatch, this.throughputInterval,
                this.outputBaseAe, this.outputMaxVoidEnergy, this.outputContactBonus,
                this.outputMultiplierBonus, this.outputEfficiency, this.outputContactCurveK,
                this.emaWindowTicks,
                contact, ema, decayStart, decayFrom, this.traces);
    }

    /**
     * 只换吞吐的副本（吞吐等级在本 tick 内不变，但收集层与计算层分离时需要）。
     */
    public CalculationContext withThroughput(double newThroughputBatch) {
        return new CalculationContext(this.contactQReference, this.contactLogBend,
                this.contactCapBonus, this.contactCapBase, this.contactCapLimit,
                this.contactRiseMin, this.contactRiseTicks, this.contactDecayTicks,
                newThroughputBatch, this.throughputInterval,
                this.outputBaseAe, this.outputMaxVoidEnergy, this.outputContactBonus,
                this.outputMultiplierBonus, this.outputEfficiency, this.outputContactCurveK,
                this.emaWindowTicks,
                this.currentContact, this.emaRate, this.decayStartTick, this.decayFromContact,
                this.traces);
    }

    // =====================================================================================
    // 从旧 Params 构建（供尚未迁移的调用点 / 测试使用）
    // =====================================================================================

    /**
     * 由 {@code VoidCoreConfig.Params} 构建上下文，<b>因子取默认值</b>。
     *
     * <p><b>这是迁移期的过渡入口</b>，不参与生产路径。生产路径走
     * {@link ModifierCollector#collect}（它会把节点等级折算成因子贡献）。</p>
     *
     * <p>保留它是因为：(a) 大量既有单元测试直接构造 Params 断言联系度曲线；
     * (b) 模块/调试场景可能需要一个「无任何升级」的基线上下文。</p>
     *
     * <p><b>输出侧语义</b>：{@code outputMaxVoidEnergy} 取 {@code maxAePerTick}、
     * {@code outputBaseAe} 取 {@code baseAePerTick}、{@code outputContactCurveK} 取
     * 因子的默认值 2.0（<b>不是</b> {@code contactCurveExp}——两者含义不同，
     * 不能互相映射，见 `docs/design/FACTOR_SPEC.md` ADR-F3 与 §2.1）。</p>
     */
    public static CalculationContext fromLegacy(VoidCoreConfig.Params p,
                                                double currentContact, double emaRate,
                                                long decayStartTick, double decayFromContact,
                                                int bandwidthLevel, int outputLevel) {
        java.util.Objects.requireNonNull(p, "p");
        FactorDef baseAe = FactorRegistry.get(FactorRegistry.OUTPUT_BASE_AE);
        FactorDef maxVoid = FactorRegistry.get(FactorRegistry.OUTPUT_MAX_VOID_ENERGY);
        FactorDef curveK = FactorRegistry.get(FactorRegistry.OUTPUT_CONTACT_CURVE_K);
        return new CalculationContext(
                // ② CONTACT_TARGET
                p.contactQReference,
                p.contactLogBend,
                0.0D,                       // capBonus 默认 0（无升级提升）
                1.0D,                       // capBase 默认 1.0
                p.contactMax,               // capLimit 用旧的 contactMax
                // ③ CONTACT_FOLLOW
                p.contactRiseMinPerTick,
                p.contactRiseTicksMax,
                p.contactDecayTicks,
                // ① THROUGHPUT（Phase 2 三维结构）
                //   本方法**只服务旧调用点与测试**（生产路径走 ModifierCollector.collect）。
                //   旧配置的语义是「每 tick 吃几个」，新结构是「每次吃几个 × 多久吃一次」。
                //   要把「每 tick N 个」在**间隔恰为 20t** 的前提下等价表达，
                //   批次必须是 N×20 —— 这里的 ×20 是**自洽**的，因为本方法的
                //   间隔也被同一行钉死成 BASE_INTERVAL_TICKS(20)，两者不会各乘一次。
                //
                //   ⚠ 这与 batchOf 里的 ×20 不是一回事：那里间隔可被因子改动，
                //   批次再乘 20 就会与间隔的调整叠加，造成 20 倍偏差（Phase 2 已撤销）。
                Math.max(0.0D, p.bandwidthBase
                        + p.bandwidthPerLevel * Math.max(0, bandwidthLevel))
                        * ModifierCollector.BASE_INTERVAL_TICKS,
                ModifierCollector.BASE_INTERVAL_TICKS,
                // ④ OUTPUT —— 因子取默认值；V_max/P_base 沿用旧配置同名概念
                defaultOf(baseAe, p.baseAePerTick),
                defaultOf(maxVoid, p.maxAePerTick),
                0.0D,                       // B_C 默认 0
                0.0D,                       // B_o 默认 0（旧 outputLevel 不经此路径）
                defaultOf(FactorRegistry.get(FactorRegistry.OUTPUT_EFFICIENCY), 1.0D),
                defaultOf(curveK, 2.0D),
                // 运行期
                p.emaWindowTicks,
                currentContact,
                emaRate,
                decayStartTick,
                decayFromContact,
                null);
    }

    private static double defaultOf(@org.jetbrains.annotations.Nullable FactorDef def,
                                    double fallback) {
        return def == null ? fallback : def.defaultValue();
    }
}


