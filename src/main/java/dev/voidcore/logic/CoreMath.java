package dev.voidcore.logic;

import dev.voidcore.modifier.CalculationContext;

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
 *         C_target   = C_max * ln(1 + k*emaRate) / (4 * ln(1 + k*Q_ref))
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
 * <p><b>本类不接受任何可变状态</b>（含等级），也不做任何 I/O：唯一入参是
 * {@link dev.voidcore.modifier.CalculationContext}，它由
 * {@code dev.voidcore.modifier.ModifierCollector#collect} 从「节点等级 + 配置快照」
 * 折算而成（M2-059 Step 3a）。本类因此<b>不认识节点、不认识等级、不认识存档</b>。</p>
 */
public final class CoreMath {

    /** 数值容差，避免除以 0（{@code speedRatio} 的分母）。 */
    public static final double EPS = 1.0E-9D;

    /**
     * 联系度的表示上限：菜单用 int 千分比编码联系度，{@code 2147483.647 × 1000}
     * 恰好不超过 {@link Integer#MAX_VALUE}。
     *
     * <p><b>这是表示边界，不是玩法上限</b>：过载能到多少由输入量与对数曲线决定，
     * 本常量只保证「存得下、转得出千分比」。</p>
     */
    public static final double CONTACT_LIMIT = Integer.MAX_VALUE / 1000.0D;

    private CoreMath() {
    }

    /**
     * 一个 tick 的输入状态（不可变快照）。
     *
     * <p>{@code decayStartTick} / {@code decayFromContact} 是下降的进度记忆：
     * 下降要「从当前值重启完整 1000 秒」，所以必须记住<b>什么时候开始的</b>和<b>从多少开始的</b>。
     * 这两个字段在上升/稳定时为 {@code -1} / {@code 0}（无下降进行中）。</p>
     *
     * <h2>M2-059 Step 3a：等级字段已删除</h2>
     * <p>{@code bandwidthLevel} / {@code outputLevel} <b>不再存在</b>。它们曾让本类
     * 认识「等级」这个概念，每加一个按等级增长的因子就要改本 record、{@code tick}、
     * 和 BE 三处。现在等级信息由 {@code ModifierCollector} 折算成因子值，
     * 填进 {@link dev.voidcore.modifier.CalculationContext}。</p>
     *
     * @param contact            当前联系度 [0,1]
     * @param emaRate            平滑后的吞吐（个/tick）
     * @param decayStartTick     本次下降的起始 tick；{@code -1} = 不在下降
     * @param decayFromContact   本次下降的起始联系度
     */
    public record State(double contact, double emaRate,
                        long decayStartTick, double decayFromContact) {

        /** 全新核心。 */
        public static State initial() {
            return new State(0.0D, 0.0D, -1L, 0.0D);
        }

        /** 兼容 2 参调用点（无下降进度）。 */
        public State(double contact, double emaRate) {
            this(contact, emaRate, -1L, 0.0D);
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
     * <h2>M2-059 Step 3a：入参改为 {@link CalculationContext}</h2>
     * <p>本方法<b>不再接受</b> {@code VoidCoreConfig.Params}，也<b>不再看等级</b>。
     * 它是纯数学：给定一份已合并的因子值 + 运行期状态，算出下一 tick 的状态。
     * 「等级 → 因子值」的折算发生在 {@code ModifierCollector} 里。</p>
     *
     * @param ctx              本 tick 的计算上下文（含因子值、吞吐上限、运行期状态）
     * @param consumedThisTick 本 tick 真正吞噬的物品数（调用方已按吞吐上限与槽内数量夹取）
     * @param currentTick      当前世界 tick（用于下降进度计时）
     */
    public static Result tick(CalculationContext ctx, double consumedThisTick,
                              long currentTick) {
        return tick(ctx, consumedThisTick, currentTick, false);
    }

    /**
     * 每 server tick 推进一次（含过载开关）。
     *
     * <p>{@code allowOvercap=false} 与旧行为逐位一致：联系度恒在 [0,1]，且把上一台
     * 允许过载的核心留下的 {@code >1} 衰减起点夹回 1，避免拆除后仍被旧插值压在 1。</p>
     *
     * <p>{@code allowOvercap=true} 时联系度可越过当前饱和点继续按 {@code C_max·ratio}
     * 增长，上限只受 {@link #CONTACT_LIMIT}（千分比表示边界）约束；发电曲线仍按 100% 饱和。</p>
     *
     * @param allowOvercap 是否允许联系度超过当前饱和点
     */
    public static Result tick(CalculationContext ctx, double consumedThisTick,
                              long currentTick, boolean allowOvercap) {
        return tickInternal(ctx, consumedThisTick, currentTick, allowOvercap, ctx.bandwidth());
    }

    /**
     * 每 server tick 推进一次，并允许调用方显式提供有效吞吐上限。
     *
     * <p>额度模式使用此入口把多个物态的合计供料上限传入公式；旧入口仍完全使用
     * {@link CalculationContext#bandwidth()}，其数值行为不变。</p>
     */
    public static Result tickWithBandwidthCap(CalculationContext ctx, double consumedThisTick,
                                              long currentTick, boolean allowOvercap,
                                              double effectiveBandwidthPerTick) {
        double bandwidthPerTick = Double.isFinite(effectiveBandwidthPerTick)
                ? Math.max(0.0D, effectiveBandwidthPerTick) : 0.0D;
        return tickInternal(ctx, consumedThisTick, currentTick, allowOvercap, bandwidthPerTick);
    }

    private static Result tickInternal(CalculationContext ctx, double consumedThisTick,
                                       long currentTick, boolean allowOvercap,
                                       double bandwidthPerTick) {
        // ---- 1. 吞吐上限与本 tick 有效输入 -------------------------------------------------
        // 用 double 而不是 int：后期吞吐可到百万级，int 会溢出（用户已说明实际游玩量级）。
        double consumed = Math.max(0.0D, consumedThisTick);

        // ---- 2. 平滑吞吐（EMA）-------------------------------------------------------------
        //
        // M2-061：吞噬改成「每次吞 batch 个、每 interval tick 一次」。
        // consumedThisTick 是**本 tick 实际吞到的**（没到间隔就是 0）。
        //
        // 【Phase 0 / R2 修复】这里**不能**再除 interval。
        //
        // 曾经写成 `amortized = consumed / interval`，意图是「把一次 batch 摊成每 tick 速率」。
        // 但那是对既定事实的**重复摊销**：调用方（PowerCoreBlockEntity.tickServer）
        // 本来就在「没到间隔的 tick 传 0」，EMA 自己已经把这串 0 平均进去了 ——
        // 长期平均天然就是 batch/interval。再除一次 interval，EMA 看到的是
        // batch/interval² = 20/400 = 0.05，比真值 1 小 20 倍。
        //
        // 症状：玩家明明在稳定喂料，联系度目标却算成 Q=0.05 而不是 1，
        // 表现为「喂料但联系度几乎不涨」。没有异常日志，只有玩家能感知。
        //
        // 正确口径：consumed 已经是「本 tick 实际吞吐」（items/tick），直接进 EMA。
        //   每 20 tick 吞 20 个 → 序列 20,0,0,...,0 → 窗口内均值 = 20/20 = 1 items/tick ✓
        //   每 tick 吞 1 个       → 序列 1,1,1,...       → 均值 = 1 items/tick ✓
        // 两种频率、相同的长期速率，收敛到同一个观测值 —— 这正是摊销 EMA 的目标。
        //
        // ⚠ 顺序：**先 EMA，后夹带宽**。不是先夹再 EMA。
        // 旧实现先算 `min(consumed, bandwidth)` 再喂 EMA，会让 ema 被带宽「拖低」——
        // 例如 emaWindow=5、ema=5、consumed=3、bandwidth=1 时：
        //   先夹后 EMA：ema = 5×0.8 + min(3,1)×0.2 = 4.2   ← 错：把自己压到了带宽以下
        //   先 EMA 后夹：ema = 5×0.8 + 3×0.2      = 4.6   ← 对：ema 描述的是**实际喂料速度**
        // ema 的职责是「平滑观测到的供料速度」，供料速度与带宽上限是两件事；
        // 带宽只在后面把「有效输入」封顶。（R2 修复只改了摊销口径，没动这个顺序。）
        double amortized = consumed;

        int window = Math.max(1, ctx.emaWindowTicks());
        double k = 1.0D / (double) window;
        double emaRate = Math.max(0.0D, ctx.emaRate()) * (1.0D - k) + amortized * k;

        // ---- 3. 有效输入 = min(平滑后的供料速度, 吞吐速率) -----------------------------------
        // 这里用「摊销速率」（batch/interval）而不是 batch 本身：
        // 带宽的语义是「长期处理能力」，不是「一次能吃多少」。
        // 过载不改带宽语义：过载说的是「超过联系度饱和点」，不是「无限吃料」。
        double effectiveQ = Math.min(emaRate, bandwidthPerTick);

        // ---- 4. 阶段①：输入吞吐 → 目标联系度（对数映射）------------------------------------
        double targetContact = contactTarget(effectiveQ, ctx, allowOvercap);

        // ---- 5. 阶段②：当前联系度追随目标 --------------------------------------------------
        double contact;
        long decayStart = ctx.decayStartTick();
        double decayFrom = ctx.decayFromContact();
        double currentContact = ctx.currentContact();
        if (!allowOvercap && (currentContact > 1.0D || decayFrom > 1.0D)) {
            // 旧行为路径：过载遗留的 >1 状态必须夹回 1，并重置衰减原点，
            // 否则拆除虚境编织环后整段旧插值会把 contact 钉在 1。
            // 衰减起点**单独**也要判：实际 contact 已经掉回 1 以下、但起点仍是过载时的
            // >1 值，插值会从那个虚高的起点往回算，于是「本该平滑下降」变成「先跳再降」。
            // 因此只要任一侧 >1 就整个 rebase：contact 夹回 1、起点清成「不在下降」。
            // 负数/NaN 的既有语义（落到 else 分支再 clamp01）原样保留。
            currentContact = clamp01(currentContact);
            decayStart = -1L;
            decayFrom = 0.0D;
        }

        if (targetContact > currentContact) {
            // 上升：至少 RISE_MIN，且保证 RISE_TICKS_MAX 内到位，速率上不封顶。
            double gap = targetContact - currentContact;
            double step = riseStep(gap, ctx);
            contact = Math.min(targetContact, currentContact + step);
            decayStart = -1L;          // 上升会打断进行中的下降
            decayFrom = 0.0D;
        } else if (targetContact < currentContact) {
            // 下降：从当前值重启完整 DECAY_TICKS 的线性下降。
            if (decayStart < 0L) {
                decayStart = currentTick;
                decayFrom = currentContact;
            }
            long elapsed = currentTick - decayStart;
            int decayTicks = Math.max(1, ctx.contactDecayTicks());
            if (elapsed >= decayTicks) {
                // 精确到达：不允许浮点误差留下永远消不掉的残则。
                contact = targetContact;
                decayStart = -1L;
                decayFrom = 0.0D;
            } else {
                double progress = (double) elapsed / (double) decayTicks;
                contact = decayFrom - (decayFrom - targetContact) * progress;
            }
        } else {
            // 相等：保持（并清掉过期的下降进度）。
            contact = currentContact;
            decayStart = -1L;
            decayFrom = 0.0D;
        }

        contact = allowOvercap ? clampContact(contact) : clamp01(contact);

        // ---- 6. 输出公式（M2-059 Step 3a：新公式）------------------------------------------
        // P_AE = P_base + V_max · F(C,k) · M_C · η · M_o
        // 全部因子值已在 Context 里合并好；本方法只做纯算术，不认识等级与节点。
        double aePerTick = ctx.aePerTick(contact);

        // speedRatio 只留给 GUI 显示，不参与联系度计算（消除旧的平方关系）。
        // 用 effectiveQ（已封顶）算，这样 GUI 上的「速度比」与「吃满没有」一致。
        double speedRatio = clamp01(effectiveQ / Math.max(bandwidthPerTick, EPS));

        return new Result(contact, emaRate, speedRatio, Math.max(0.0D, aePerTick), 0.0D,
                targetContact, decayStart, decayFrom);
    }

    /**
     * 兼容 2 参签名（无当前 tick）：用 {@code 0} 作为 tick 基准。
     *
     * <p><b>只供不该出现的旧调用点</b>：下降进度需要真实 tick 才能计时，
     * 传 0 会让每次调用的 elapsed 都从 0 算起。生产路径必须用 3 参版本。</p>
     */
    public static Result tick(CalculationContext ctx, double consumedThisTick) {
        return tick(ctx, consumedThisTick, 0L);
    }

    // -------------------------------------------------------------------------------------
    // 阶段①：输入吞吐 → 目标联系度
    // -------------------------------------------------------------------------------------

    /**
     * 对数型映射：{@code C_target = C_max * ln(1 + k*Q) / (4 * ln(1 + k*Q_ref))}。
     *
     * <p>性质（均由 {@code CoreMathTest} 锁定）：</p>
     * <ul>
     *   <li>{@code Q = 0 ⇒ C_target = 0}（无输入无联系，{@code C=0 ⇒ P=0} 的要求）；</li>
     *   <li>默认参数下 {@code Q = 64 ⇒ C_target = 25%}；联系度需更高吞吐才继续增长；</li>
     *   <li>单调递增且边际收益递减（对数函数的天然性质）；</li>
     *   <li>{@code Q} 极小但大于 0 时仍给出正 target —— <b>没有低速死区</b>。</li>
     * </ul>
     *
     * <p>除以 4 让 {@code Q_ref = 64} 对应 25% 联系度，并保留对数曲线的边际递减；
     * 在更高吞吐下仍可逐步接近 100%。</p>
     */
    public static double contactTarget(double qPerTick, CalculationContext ctx) {
        return contactTarget(qPerTick, ctx, false);
    }

    /**
     * 对数型映射（含过载开关）。
     *
     * <p>{@code allowOvercap=false} 时把比值夹回 {@code [0, C_max]}（旧行为）。
     * {@code true} 时沿用同一表达式 {@code C_max × ratio} 越过饱和点继续增长，
     * 只在 {@link #CONTACT_LIMIT} 处停下 —— 这不是玩法上限，而是千分比表示边界。</p>
     */
    public static double contactTarget(double qPerTick, CalculationContext ctx,
                                       boolean allowOvercap) {
        if (!(qPerTick > 0.0D)) {
            return 0.0D;    // NaN 与 ≤0 都归 0
        }
        double k = Math.max(ctx.contactLogBend(), EPS);
        double qRef = Math.max(ctx.contactQReference(), EPS);
        double numerator = Math.log(1.0D + k * qPerTick);
        double denominator = 4.0D * Math.log(1.0D + k * qRef);
        double cMax = ctx.contactMax();
        if (!(denominator > 0.0D)) {
            // qRef 或 k 被配成 0/负数：映射无意义，退回「有输入就满联系」。
            return allowOvercap ? clampContact(cMax) : cMax;
        }
        double ratio = numerator / denominator;
        if (Double.isNaN(ratio)) {
            return 0.0D;
        }
        double target = Math.max(0.0D, cMax * ratio);
        // 夹到 [0, C_max]：除以 4 后需要显著高于 Q_ref 才能达到 C_max。
        return allowOvercap ? clampContact(target) : Math.min(cMax, target);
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
    public static double riseStep(double gap, CalculationContext ctx) {
        if (!(gap > 0.0D)) {
            return 0.0D;
        }
        double floor = Math.max(ctx.contactRiseMin(), 0.0D);
        int riseTicks = Math.max(1, ctx.contactRiseTicks());
        return Math.max(floor, gap / (double) riseTicks);
    }

    // -------------------------------------------------------------------------------------
    // 输出公式（M2-059 Step 3a：已搬到 CalculationContext）
    // -------------------------------------------------------------------------------------

    /**
     * 输出公式的便捷入口：{@code P_AE = P_base + V_max·F(C,k)·M_C·η·M_o}。
     *
     * <p><b>实现已搬到 {@link CalculationContext#aePerTick(double)}</b>——公式属于
     * 「怎么读因子值」，而因子值在 Context 里；留在这里会让同一个公式有两个家。</p>
     *
     * <p>本方法只是转发，供 {@code CoreMathTest} 与调试命令在只有一个 contact 值时
     * 不必先构造完整 tick 流程。</p>
     */
    public static double aePerTick(double contact, CalculationContext ctx) {
        return ctx.aePerTick(contact);
    }

    /** 把值夹到 [0,1]；{@code NaN} 视为 0（防止损坏存档把 NaN 带进公式）。 */
    public static double clamp01(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(value, 1.0D);
    }

    /**
     * 把联系度夹到 {@code [0, CONTACT_LIMIT]}：过载路径的收敛上限。
     *
     * <p>与 {@link #clamp01(double)} 的区别只是天花板：{@code NaN} 仍视为 0。</p>
     */
    public static double clampContact(double value) {
        if (Double.isNaN(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(value, CONTACT_LIMIT);
    }

    /**
     * 存档/插值用的联系度清洗：非有限或负数归 0，有限值夹到 {@link #CONTACT_LIMIT}。
     *
     * <p>{@code decayFrom} 与持久化的 {@code contact} 都走这里——两者都可能被
     * 允许过载的核心写到 1 以上，也都可能被旧存档写成 NaN/Infinity。</p>
     */
    public static double sanitizeContact(double value) {
        if (!Double.isFinite(value) || value <= 0.0D) {
            return 0.0D;
        }
        return Math.min(value, CONTACT_LIMIT);
    }

    /**
     * 联系度 → 千分比整数（菜单/同步包用），四舍五入且不溢出。
     *
     * <p>先清洗再乘 1000：{@code CONTACT_LIMIT × 1000} 恰好等于 {@code Integer.MAX_VALUE}，
     * 所以 {@code Math.round} 的返回值不会越过 int 上界。</p>
     */
    public static int toContactPermille(double value) {
        double safe = sanitizeContact(value);
        return (int) Math.min((long) Math.round(safe * 1000.0D), (long) Integer.MAX_VALUE);
    }
}
