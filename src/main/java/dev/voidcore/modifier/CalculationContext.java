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
 * {@code PowerCoreBlockEntity} 三处 —— 这正是用户要消灭的。</p>
 *
 * <p>现在 {@code CoreMath} 只认识本类：<b>它不知道节点、不知道等级、不知道存档</b>。
 * 加因子 = 在这里加一个字段 + 在 {@link FactorRegistry} 加一行。</p>
 *
 * <h2>Step 1 的约束：行为必须逐位不变</h2>
 * <p>Step 1 只做基础设施。{@link #fromLegacy} 把现有的
 * {@code VoidCoreConfig.Params} 原样搬进来，<b>不做任何数值变换</b>。
 * 所有派生方法（{@link #contactMax()} / {@link #outputMaxAe()}）的公式
 * 与改造前的 {@code CoreMath} 完全一致，包括浮点运算顺序。</p>
 *
 * <h2>派生值不存字段</h2>
 * <p>{@link #contactMax()} 与 {@link #outputMaxAe()} 是方法与不是 record 组件，
 * 因为存下来就有两个真相：改了一个忘了另一个，症状是「界面显示上限 1.0 但实际按 1.2 算」。
 * 方法每次重算，成本是两次浮点运算，可以忽略。</p>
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

        // ---- 吞吐（① THROUGHPUT）---------------------------------------------------------
        double throughputBase,
        double throughputPerLevel,

        // ---- 输出（④ OUTPUT）--------------------------------------------------------------
        double outputBase,
        double outputMultiplierBonus,
        double outputContactExp,

        // ---- 运行期状态（不是因子，但计算需要）--------------------------------------------
        /** 当前联系度 [0,1]。 */
        double currentContact,
        /** 平滑后的喂料速度（个/tick）。 */
        double emaRate,
        /** 下降进度：起始 tick；{@code -1} = 不在下降。 */
        long decayStartTick,
        /** 下降起点联系度。 */
        double decayFromContact,
        /** 输出等级 —— <b>Step 1 暂时保留</b>，Step 3 由 {@code outputMultiplierBonus} 取代。 */
        int legacyOutputLevel,
        /** 带宽等级 —— <b>Step 1 暂时保留</b>，Step 3 由 {@code throughputPerLevel} 取代。 */
        int legacyBandwidthLevel,

        // ---- 诊断 ------------------------------------------------------------------------
        Map<String, FactorMerger.FactorTrace> traces) {

    public CalculationContext {
        traces = traces == null ? Map.of() : Collections.unmodifiableMap(traces);
    }

    // =====================================================================================
    // 派生值（公式与改造前逐位一致）
    // =====================================================================================

    /**
     * 联系度上限：{@code min(cap_base + cap_bonus, cap_limit)}。
     *
     * <p>用户裁决的组合式。Step 1 的默认值是
     * {@code cap_base = 1.0, cap_bonus = 0.0, cap_limit = 1.0}，
     * 结果正好是改造前的 {@code contactMax = 1.0}。</p>
     */
    public double contactMax() {
        return Math.min(this.contactCapBase + this.contactCapBonus, this.contactCapLimit);
    }

    /**
     * 输出上限（不含等级项）：{@code output_base × (1 + multiplier_bonus)}。
     *
     * <p>Step 1 的默认值 {@code 256 × (1 + 0) = 256}，与改造前
     * {@code maxAePerTick = 256} 一致。</p>
     */
    public double outputMaxAe() {
        return this.outputBase * (1.0D + this.outputMultiplierBonus);
    }

    /**
     * 带宽（个/tick）：{@code throughput_base + throughput_per_level × 等级}。
     *
     * <p><b>Step 1 直接复用改造前的写法</b>（{@code bandwidthBase + bandwidthPerLevel × level}），
     * 连 {@code Math.max(0, level)} 的防御都保留，确保逐位一致。</p>
     */
    public double bandwidth() {
        double level = Math.max(0, this.legacyBandwidthLevel);
        return Math.max(0.0D, this.throughputBase + this.throughputPerLevel * level);
    }

    // =====================================================================================
    // 从旧 Params 构建（Step 1 的唯一入口）
    // =====================================================================================

    /**
     * 由现有的 {@code VoidCoreConfig.Params} + 状态构建上下文。
     *
     * <p><b>不做任何数值变换</b>：每个字段都是旧字段的直接搬运，
     * 只是把 {@code contactMax} 拆成 {@code capBase=1, capBonus=0, capLimit=params.contactMax}
     * —— 这样 {@link #contactMax()} 算出来正好是 {@code params.contactMax}。</p>
     *
     * <p>声明为 {@code static} 而不是放在 {@code CoreMath} 里，
     * 是为了让「旧 → 新」的适配只存在一处；Step 3 迁移完成后本方法可以删除。</p>
     */
    public static CalculationContext fromLegacy(VoidCoreConfig.Params p,
                                                double currentContact, double emaRate,
                                                long decayStartTick, double decayFromContact,
                                                int bandwidthLevel, int outputLevel) {
        return new CalculationContext(
                // ② CONTACT_TARGET
                p.contactQReference,
                p.contactLogBend,
                0.0D,                       // capBonus 默认 0（无升级提升）
                1.0D,                       // capBase 默认 1.0
                p.contactMax,               // capLimit 用旧的 contactMax，保证等价
                // ③ CONTACT_FOLLOW
                p.contactRiseMinPerTick,
                p.contactRiseTicksMax,
                p.contactDecayTicks,
                // ① THROUGHPUT
                p.bandwidthBase,
                p.bandwidthPerLevel,
                // ④ OUTPUT
                p.maxAePerTick,
                0.0D,                       // multiplierBonus 默认 0
                p.contactCurveExp,
                // 运行期
                currentContact,
                emaRate,
                decayStartTick,
                decayFromContact,
                outputLevel,
                bandwidthLevel,
                null);
    }

    /** 只换轨迹的副本（诊断用）。 */
    public CalculationContext withTraces(Map<String, FactorMerger.FactorTrace> t) {
        return new CalculationContext(this.contactQReference, this.contactLogBend,
                this.contactCapBonus, this.contactCapBase, this.contactCapLimit,
                this.contactRiseMin, this.contactRiseTicks, this.contactDecayTicks,
                this.throughputBase, this.throughputPerLevel,
                this.outputBase, this.outputMultiplierBonus, this.outputContactExp,
                this.currentContact, this.emaRate, this.decayStartTick, this.decayFromContact,
                this.legacyOutputLevel, this.legacyBandwidthLevel, t);
    }
}
