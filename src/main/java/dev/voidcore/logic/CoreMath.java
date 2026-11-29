package dev.voidcore.logic;

import dev.voidcore.VoidCoreConfig;

/**
 * 投料 → 联系度 → 发电量的纯函数核心（PLAN §5.3）。
 *
 * <p>为什么单独成类：公式是项目的手感中心，纯函数便于 D 环审阅、后续加 JUnit（PLAN 说明 M2 加），
 * 也避免把逻辑埋进 BE 的事件回调里。</p>
 *
 * <p><b>核心不存物质</b>（AD 裁决）：本类没有内部缓冲，一 tick 吞多少由调用方
 * 传入（已受输入槽容量与吞吐上限约束），公式只负责把「本 tick 吞噬量」换算成联系度与发电量。</p>
 *
 * <p>状态字段与 NBT 键对应（PLAN §7.2）：{@code contact}/{@code emaRate} 分别存
 * {@code "contact"}/{@code "ema"}。</p>
 *
 * <h2>两阶段联系度模型（2026-11-29 用户裁决）</h2>
 *
 * <pre>
 * 阶段①  输入吞吐 → 目标联系度（对数映射，边际收益递减）
 *         Q          = min(本 tick 吞噬量, 带宽)
 *         emaRate    = 平滑后的 Q（EMA，抹平抖动）
 *         C_target   = C_max * ln(1 + k*emaRate) / ln(1 + k*Q_ref)
 *
 * 阶段②  当前联系度平滑追随目标
 *         上升：gap = C_target - C        （gap &gt; 0）
 *               step = max(RISE_MIN, gap / RISE_TICKS_MAX)
 *               C   += step                     ← 至少 RISE_MIN，且 10 秒必达，速率上不封顶
 *         下降：从当前值重启完整 DECAY_TICKS 的线性下降（1000 秒）
 *         相等：保持
 * </pre>
 *
 * <h2>为什么上升是「下限 + 时间上限」而不是恒定速率</h2>
 * <p>文档曾写「{@code R_up = 常数 0.005}」，<b>那是错的</b>（用户 2026-11-29 纠正：
 * 「这个恒定速率是错的，这应该是最低速率，速率上不封顶，上升时间最多为 10s」）。</p>
 *
 * <p>恒定速率在 {@code C_max = 1.0} 时碰巧能跑对（因为 {@code gap ≤ 1.0 ⇒ gap/200 ≤ 0.005}），
 * 但它是<b>错的规则</b>：一旦 {@code C_max} 调大、或接入时代上限让 {@code gap} 超过 1.0，
 * 恒定速率会让「差距 5.0 却要 1000 秒」——直接违背「10 秒内见效」的承诺。
 * 现在 {@code step = max(RISE_MIN, gap/RISE_TICKS_MAX)} 在任何 gap 下都保证 ≤ 200 tick 到位。</p>
 *
 * <h2>与旧实现的区别（本次改造的核心）</h2>
 * <table border="1">
 *   <caption>旧 vs 新</caption>
 *   <tr><th></th><th>旧（已删除）</th><th>新</th></tr>
 *   <tr><td>联系度增长</td>
 *       <td>{@code gain = gainPerUnit * consumed * speedRatio}，直接累加</td>
 *       <td>先算 {@code C_target}，再追随</td></tr>
 *   <tr><td>衰减</td>
 *       <td>{@code decay = decayPerTick * (1-speedRatio)}，每 tick 扣</td>
 *       <td>只在 {@code C > C_target} 时按 1000 秒线性降</td></tr>
 *   <tr><td>低速供料</td>
 *       <td>净增益为负，联系度恒 0（<b>死区</b>）</td>
 *       <td>任何 Q&gt;0 都给出正 target，无死区</td></tr>
 *   <tr><td>速度惩罚</td>
 *       <td>{@code consumed} 与 {@code speedRatio} 相乘 → 平方关系</td>
 *       <td>只乘一次（在 target 的对数里），无平方</td></tr>
 * </table>
 *
 * <p><b>本类**不接受**等级之外的任何可变状态</b>，也不做任何 I/O：{@code Params} 由调用方每 tick
 * 从 config 快照（{@link VoidCoreConfig.Params#fromConfig()}）并经
 * {@link UpgradeTree#applyEffects(UpgradeLevels, VoidCoreConfig.Params)} 折算得到。</p>
 */
public final class CoreMath {

    /** 数值容差，避免除以 0（{@code speedRatio} 的分母）。 */
    public static final double EPS = 1.0E-9D;

    private CoreMath() {
    }

    /**
     * 一个 tick 的输入状态（不可变快照）。
     *
     * <p>{@code decayStartTick} / {@code decayFromContact} 是下降的进度记忆：
     * 下降要「从当前值重启完整 1000 秒」，所以必须记住<b>什么时候开始的</b>和<b>从多少开始的</b>。
     * 这两个字段在上升/稳定时为 {@code -1} / {@code 0}（无下降进行中）。</p>
     *
     * @param contact            当前联系度 [0,1]
     * @param emaRate            平滑后的吞吐（个/tick）
     * @param bandwidthLevel     带宽等级（仅用于算带宽上限）
     * @param outputLevel        输出等级（仅用于算 AE 上限）
     * @param decayStartTick     本次下降的起始 tick；{@code -1} = 不在下降
     * @param decayFromContact   本次下降的起始联系度
     */
    public record State(double contact, double emaRate,
                        int bandwidthLevel, int outputLevel,
                        long decayStartTick, double decayFromContact) {

        /** 全新核心。 */
        public static State initial() {
            return new State(0.0D, 0.0D, 0, 0, -1L, 0.0D);
        }

        /** 兼容旧 4 参调用点（无下降进度）。 */
        public State(double contact, double emaRate, int bandwidthLevel, int outputLevel) {
            this(contact, emaRate, bandwidthLevel, outputLevel, -1L, 0.0D);
        }
    }

    /**
     * 一个 tick 的输出结果。
     *
     * @param contact          本 tick 之后的联系度
     * @param emaRate          本 tick 之后的平滑吞吐
     * @param speedRatio       {@code emaRate / bandwidth}，仅供 GUI 显示（不再参与联系度计算）
     * @param aePerTick        本 tick 产电量
     * @param waste            本 tick 浪费量（恒 0：浪费统计属于 BE 的职责）
     * @param targetContact    本 tick 的目标联系度（GUI 诊断用）
     * @param decayStartTick   下降进度：仍在下降时是起始 tick，否则 {@code -1}
     * @param decayFromContact 下降起点联系度
     */
    public record Result(double contact, double emaRate,
                         double speedRatio, double aePerTick, double waste,
                         double targetContact, long decayStartTick, double decayFromContact) {

        /** 兼容旧 5 参调用点。 */
        public Result(double contact, double emaRate, double speedRatio,
                      double aePerTick, double waste) {
            this(contact, emaRate, speedRatio, aePerTick, waste, contact, -1L, 0.0D);
        }
    }

    /**
     * 每 server tick 推进一次。
     *
     * @param in               上一 tick 的状态快照
     * @param consumedThisTick 本 tick 真正吞噬的物品数（调用方已按吞吐上限与槽内数量夹取）
     * @param params           本 tick 的配置快照
     * @param currentTick      当前世界 tick（用于下降进度计时）
     */
    public static Result tick(State in, double consumedThisTick,
                              VoidCoreConfig.Params params, long currentTick) {
        // ---- 1. 吞吐上限与本 tick 有效输入 -------------------------------------------------
        double bandwidthPerTick = bandwidth(params, in.bandwidthLevel());
        // 用 double 而不是 int：后期吞吐可到百万级，int 会溢出（用户已说明实际游玩量级）。
        double consumed = Math.max(0.0D, consumedThisTick);

        // ---- 2. 平滑吞吐（EMA）-------------------------------------------------------------
        //
        // ⚠ 顺序：**先 EMA，后夹带宽**。不是先夹再 EMA。
        // 旧实现先算 `min(consumed, bandwidth)` 再喂 EMA，会让 ema 被带宽「拖低」——
        // 例如 emaWindow=5、ema=5、consumed=3、bandwidth=1 时：
        //   先夹后 EMA：ema = 5×0.8 + min(3,1)×0.2 = 4.2   ← 错：把自己压到了带宽以下
        //   先 EMA 后夹：ema = 5×0.8 + 3×0.2      = 4.6   ← 对：ema 描述的是**实际喂料速度**
        // ema 的职责是「平滑观测到的供料速度」，供料速度与带宽上限是两件事；
        // 带宽只在后面把「有效输入」封顶。
        int window = Math.max(1, params.emaWindowTicks());
        double k = 1.0D / (double) window;
        double emaRate = Math.max(0.0D, in.emaRate()) * (1.0D - k) + consumed * k;

        // ---- 3. 有效输入 = min(平滑后的供料速度, 带宽上限) -----------------------------------
        // 带宽在这里封顶，之后才进联系度映射。这样「带宽是处理能力」这条语义是干净的：
        // 它限制能吃多少，不影响「玩家喂得多快」这个观测值。
        double effectiveQ = Math.min(emaRate, bandwidthPerTick);

        // ---- 4. 阶段①：输入吞吐 → 目标联系度（对数映射）------------------------------------
        double targetContact = contactTarget(effectiveQ, params);

        // ---- 5. 阶段②：当前联系度追随目标 --------------------------------------------------
        double contact;
        long decayStart = in.decayStartTick();
        double decayFrom = in.decayFromContact();

        if (targetContact > in.contact()) {
            // 上升：至少 RISE_MIN，且保证 RISE_TICKS_MAX 内到位，速率上不封顶。
            double gap = targetContact - in.contact();
            double step = riseStep(gap, params);
            contact = Math.min(targetContact, in.contact() + step);
            decayStart = -1L;          // 上升会打断进行中的下降
            decayFrom = 0.0D;
        } else if (targetContact < in.contact()) {
            // 下降：从当前值重启完整 DECAY_TICKS 的线性下降。
            if (decayStart < 0L) {
                decayStart = currentTick;
                decayFrom = in.contact();
            }
            long elapsed = currentTick - decayStart;
            int decayTicks = Math.max(1, params.contactDecayTicks());
            if (elapsed >= decayTicks) {
                // 精确到达：不允许浮点误差留下永远消不掉的残留。
                contact = targetContact;
                decayStart = -1L;
                decayFrom = 0.0D;
            } else {
                double progress = (double) elapsed / (double) decayTicks;
                contact = decayFrom - (decayFrom - targetContact) * progress;
            }
        } else {
            // 相等：保持（并清掉过期的下降进度）。
            contact = in.contact();
            decayStart = -1L;
            decayFrom = 0.0D;
        }

        contact = clamp01(contact);

        // ---- 5. 输出公式（本次裁决明确不修改）----------------------------------------------
        double aePerTick = aePerTick(contact, in.outputLevel(), params);

        // speedRatio 只留给 GUI 显示，不参与联系度计算（消除旧的平方关系）。
        // 用 effectiveQ（已封顶）算，这样 GUI 上的「速度比」与「吃满没有」一致。
        double speedRatio = clamp01(effectiveQ / Math.max(bandwidthPerTick, EPS));

        return new Result(contact, emaRate, speedRatio, Math.max(0.0D, aePerTick), 0.0D,
                targetContact, decayStart, decayFrom);
    }

    /**
     * 兼容旧 3 参签名（无当前 tick）：用 {@code 0} 作为 tick 基准。
     *
     * <p><b>只供不该出现的旧调用点</b>：下降进度需要真实 tick 才能计时，
     * 传 0 会让每次调用的 elapsed 都从 0 算起。生产路径必须用 4 参版本。</p>
     */
    public static Result tick(State in, int consumedThisTick, VoidCoreConfig.Params params) {
        return tick(in, consumedThisTick, params, 0L);
    }

    // -------------------------------------------------------------------------------------
    // 阶段①：输入吞吐 → 目标联系度
    // -------------------------------------------------------------------------------------

    /**
     * 对数型映射：{@code C_target = C_max * ln(1 + k*Q) / ln(1 + k*Q_ref)}。
     *
     * <p>性质（均由 {@code CoreMathTest} 锁定）：</p>
     * <ul>
     *   <li>{@code Q = 0 ⇒ C_target = 0}（无输入无联系，{@code C=0 ⇒ P=0} 的要求）；</li>
     *   <li>{@code Q ≥ Q_ref ⇒ C_target = C_max}（对数曲线必然在 Q_ref 处饱和到上限）；</li>
     *   <li>单调递增且边际收益递减（对数函数的天然性质）；</li>
     *   <li>{@code Q} 极小但大于 0 时仍给出正 target —— <b>没有低速死区</b>。</li>
     * </ul>
     *
     * <p>旧模型的双曲饱和 {@code E/(E+E_ref)} 是渐近线，永远到不了 1.0；对数型能在有限
     * {@code Q_ref} 处真正达到上限，这是本次改用对数的原因之一（用户裁决）。</p>
     */
    public static double contactTarget(double qPerTick, VoidCoreConfig.Params params) {
        if (!(qPerTick > 0.0D)) {
            return 0.0D;    // NaN 与 ≤0 都归 0
        }
        double k = Math.max(params.contactLogBend(), EPS);
        double qRef = Math.max(params.contactQReference(), EPS);
        double numerator = Math.log(1.0D + k * qPerTick);
        double denominator = Math.log(1.0D + k * qRef);
        if (!(denominator > 0.0D)) {
            // qRef 或 k 被配成 0/负数：映射无意义，退回「有输入就满联系」。
            return params.contactMax();
        }
        double ratio = numerator / denominator;
        if (Double.isNaN(ratio)) {
            return 0.0D;
        }
        // 夹到 [0, C_max]：对数比值在 Q > Q_ref 时会 > 1。
        return Math.min(params.contactMax(), Math.max(0.0D, params.contactMax() * ratio));
    }

    // -------------------------------------------------------------------------------------
    // 阶段②：上升步长
    // -------------------------------------------------------------------------------------

    /**
     * 上升一步的步长：{@code max(RISE_MIN, gap / RISE_TICKS_MAX)}。
     *
     * <p><b>{@code RISE_MIN} 是下限，不是定值</b>（用户 2026-11-29 明确纠正）。
     * 这个写法同时满足两条要求：</p>
     * <ol>
     *   <li><b>最低速率</b>：任何差距下每 tick 至少走 {@code RISE_MIN}，小差距也能很快到位；</li>
     *   <li><b>时间上限</b>：{@code gap / RISE_TICKS_MAX} 保证任意差距都在 {@code RISE_TICKS_MAX}
     *       tick 内走完（默认 200 tick = 10 秒）。</li>
     * </ol>
     *
     * <p>速率上不封顶：{@code gap} 越大，第二项越大，步长随之变大。
     * 例：{@code RISE_TICKS_MAX = 200} 时，{@code gap = 5.0} 的步长是 0.025（不是 0.005）。</p>
     */
    public static double riseStep(double gap, VoidCoreConfig.Params params) {
        if (!(gap > 0.0D)) {
            return 0.0D;
        }
        double floor = Math.max(params.contactRiseMinPerTick(), 0.0D);
        int riseTicks = Math.max(1, params.contactRiseTicksMax());
        return Math.max(floor, gap / (double) riseTicks);
    }

    // -------------------------------------------------------------------------------------
    // 输出公式（本次裁决：不修改）
    // -------------------------------------------------------------------------------------

    /**
     * 输出曲线（PLAN §5.3 第 8–9 步）：{@code base + (maxAe - base) * contact^exp}。
     *
     * <p>本次裁决明确「AE 输出公式和基础常量不改」，所以这里保持原样。
     * {@code contact = 0} 时给出 {@code baseAePerTick} 的保底输出 —— 这就是实机看到
     * {@code ae/t = 1.00} 的来源：它证明公式正确，而不是输出坏了。</p>
     */
    public static double aePerTick(double contact, int outputLevel, VoidCoreConfig.Params params) {
        double maxAe = params.maxAePerTick() * (1.0D + params.outputBonusPerLevel()
                * Math.max(0, outputLevel));
        double c = clamp01(contact);
        return params.baseAePerTick()
                + (maxAe - params.baseAePerTick()) * Math.pow(c, params.contactCurveExp());
    }

    /**
     * 当前带宽（个/tick）。
     *
     * <p>等级项只在这里出现一次：{@code UpgradeTree.applyEffects} <b>不</b>折带宽（见其注释）。</p>
     *
     * <p><b>注意 {@code floor} 不在本方法里</b>：旧的 {@code PowerCoreBlockEntity} 用
     * {@code (int) Math.floor(bandwidth)} 把吞吐取整，导致 {@code bandwidthBase < 1} 时核心
     * 一粒料都不吃。本方法返回 double，取整策略由调用方决定（改造后不再取整）。</p>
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
