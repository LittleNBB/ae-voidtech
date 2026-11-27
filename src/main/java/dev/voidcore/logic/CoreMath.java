package dev.voidcore.logic;

import dev.voidcore.VoidCoreConfig;

/**
 * 投料 → 联系度 → 发电量的纯函数核心（PLAN §5.3）。
 *
 * <p>为什么单独成类：公式是项目的手感中心，纯函数便于 D 环审阅、后续加 JUnit（PLAN 说明 M2 加），
 * 也避免把逻辑埋进 BE 的事件回调里。</p>
 *
 * <p>状态字段与 NBT 键对应（PLAN §7.2）：{@code contact}/{@code emaRate}/{@code pendingUnits}
 * 分别存 {@code "contact"}/{@code "ema"}/{@code "pending"}。</p>
 *
 * <p><b>设计说明（同时是玩家可见的原理文本依据，PLAN §5.3）：</b></p>
 * <ul>
 *   <li>{@code consumed} 受 {@code bandwidth} 限制 → “喂得再猛也超不过吞吐上限”，升级带宽是核心追求；</li>
 *   <li>{@code gain} 与 {@code speedRatio} 相乘 → 低速投料几乎不涨联系，必须“稳定高速”，
 *       这就是“不看输入量看输入速度”的数学表达；</li>
 *   <li>{@code decay} 与 {@code (1 - speedRatio)} 相乘 → 速度维持住就几乎不衰减；</li>
 *   <li>{@code pow(contact, exp)} 让低联系度时收益很低，后期陡增，符合“逐步建立联系”的叙事。</li>
 * </ul>
 *
 * <p>本类**不接受**等级之外的任何可变状态，也不做任何 I/O：{@code Params} 由调用方每 tick 从
 * config 快照（{@link VoidCoreConfig.Params#fromConfig()}）并经
 * {@link UpgradeTree#applyEffects(int[], VoidCoreConfig.Params)} 折算得到。</p>
 */
public final class CoreMath {

    /** 数值容差，避免除以 0（{@code speedRatio} 的分母）。 */
    public static final double EPS = 1.0E-9D;

    private CoreMath() {
    }

    /** 一个 tick 的输入状态（不可变快照）。 */
    public record State(double contact, double emaRate, double pendingUnits,
                        int bandwidthLevel, int outputLevel) {

        public static State initial() {
            return new State(0.0D, 0.0D, 0.0D, 0, 0);
        }
    }

    /** 一个 tick 的输出结果。{@code waste} 是本 tick 因超出 {@code pendingBufferUnits} 丢弃的量。 */
    public record Result(double contact, double emaRate, double pendingUnits,
                         double speedRatio, double aePerTick, double waste) {
    }

    /**
     * 每 server tick 推进一次（PLAN §5.3 第 1–9 步）。
     *
     * <pre>
     * 1. bandwidth  = bandwidthBase + bandwidthPerLevel * lvl.bandwidth
     * 2. consumed   = min(pendingUnits, bandwidth); pendingUnits -= consumed
     * 3. k          = 1.0 / emaWindowTicks; emaRate = emaRate*(1-k) + consumed*k
     * 4. speedRatio = clamp(emaRate / max(bandwidth, EPS), 0, 1)
     * 5. gain       = contactGainPerUnit * consumed * speedRatio
     * 6. decay      = contactDecayPerTick * (1 - speedRatio)
     * 7. contact    = clamp(contact + gain - decay, 0, 1)
     * 8. maxAe      = maxAePerTick * (1 + outputBonusPerLevel * lvl.output)
     * 9. aePerTick  = baseAePerTick + (maxAe - baseAePerTick) * pow(contact, contactCurveExp)
     * </pre>
     *
     * <p>第 10 步（输出：AE 直出 / FE 缓冲）不在这里做，属于 BE 的职责（PLAN §5.6 / §5.7）。</p>
     *
     * <p>注意：{@code params.contactGainPerUnit()} 已经由
     * {@link UpgradeTree#applyEffects(int[], VoidCoreConfig.Params)} 折过 {@code contact} 升级等级
     * （{@code × 1.5^level}），这里**不能**再乘第二次，否则效果翻倍。
     * 带宽与输出加成的等级项则只在第 1 / 8 步出现（同一分工，勿重复）。</p>
     *
     * <p>额外做一次缓冲上限夹取（第 2 步之后）：配置在运行期被 {@code /reload} 调小、或旧存档里
     * {@code pending} 超限时，超出部分记入 {@link Result#waste()} 而不是凭空消失。</p>
     */
    public static Result tick(State in, VoidCoreConfig.Params params) {
        // 1. 本 tick 的吞吐上限（升级等级在此折算，见 UpgradeTree 的分工注释）。
        double bandwidthPerTick = bandwidth(params, in.bandwidthLevel());

        // 2. 真正消化多少。
        double pending = Math.max(0.0D, in.pendingUnits());
        double consumed = Math.min(pending, bandwidthPerTick);
        pending -= consumed;

        // 2b. 缓冲上限（PLAN §5.2）：超限部分丢弃并计入 waste。
        double overflow = 0.0D;
        double bufferCap = Math.max(0.0D, params.pendingBufferUnits());
        if (pending > bufferCap) {
            overflow = pending - bufferCap;
            pending = bufferCap;
        }

        // 3. 投料速度的指数滑动平均（窗口来自 feeding.emaWindowTicks）。
        int window = Math.max(1, params.emaWindowTicks());
        double k = 1.0D / (double) window;
        double emaRate = Math.max(0.0D, in.emaRate()) * (1.0D - k) + consumed * k;

        // 4. 速度比：满速 = 1（“不看输入量看输入速度”的数学表达）。
        double speedRatio = clamp01(emaRate / Math.max(bandwidthPerTick, EPS));

        // 5. 联系度增益：低速投料几乎不涨。
        double gain = params.contactGainPerUnit() * consumed * speedRatio;

        // 6. 衰减：维持速度就几乎不衰减。
        double decay = params.contactDecayPerTick() * (1.0D - speedRatio);

        // 7. 联系度夹取到 [0,1]（M4 判 contact == 1.0 依赖这里不会溢出）。
        double contact = clamp01(Math.max(0.0D, in.contact()) + gain - decay);

        // 8. 输出上限：输出升级每级 +outputBonusPerLevel（默认 +50%）。
        double maxAe = params.maxAePerTick() * (1.0D + params.outputBonusPerLevel() * Math.max(0, in.outputLevel()));

        // 9. 曲线：低联系度收益低、后期陡增。
        double aePerTick = params.baseAePerTick()
                + (maxAe - params.baseAePerTick()) * Math.pow(contact, params.contactCurveExp());

        return new Result(contact, emaRate, pending, speedRatio, Math.max(0.0D, aePerTick), overflow);
    }

    /**
     * 当前带宽（PLAN §5.3 第 1 步），供 GUI 显示「带宽上限」。
     *
     * <p>等级项只在这里出现一次：{@code UpgradeTree.applyEffects} **不**折带宽（见其注释）。</p>
     */
    public static double bandwidth(VoidCoreConfig.Params params, int bandwidthLevel) {
        double level = Math.max(0, bandwidthLevel);
        return Math.max(0.0D, params.bandwidthBase() + params.bandwidthPerLevel() * level);
    }

    /** 把值夹到 [0,1]；{@code NaN} 视为 0（防止损坏存档把 NaN 带进公式）。 */
    public static double clamp01(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(value, 1.0D);
    }
}
