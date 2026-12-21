package dev.voidcore.modifier;

import java.util.List;
import java.util.Objects;

/**
 * 节点声明的一条升级效果。
 *
 * <h2>数据格式（节点 JSON）</h2>
 * <pre>
 * "effects": [
 *   { "factor": "voidcore:throughput.base", "op": "add", "value": 1.0 }
 * ]
 * </pre>
 * <ul>
 *   <li>{@code factor}：<b>必须</b>是 {@link FactorRegistry} 里已注册的 id。
 *       未知 id → 加载期隔离该节点（不是静默忽略）；</li>
 *   <li>{@code op}：{@code add} / {@code multiply} / {@code multiply_raw} / {@code min}
 *       / {@code max} / {@code override}。
 *       <b>可省略</b>，省略时用该因子的默认规则；</li>
 *   <li>{@code value}：数值。多级节点按 {@link FactorContribution#forLevel} 的
 *       按操作语义展开（ADD 线性 / MULTIPLY·MULTIPLY_RAW 幂次 / MIN·MAX·OVERRIDE 不乘）。</li>
 * </ul>
 *
 * <p><b>{@code multiply} 与 {@code multiply_raw} 的区别</b>：前者乘 {@code (1+v)}
 * （写 0.5 = +50%），后者乘 {@code v} 本身（写 0.9 = 变成 0.9 倍）。
 * 选错不会有任何报错，只会得到差量级的结果 —— 详见 {@link MergeRule#MULTIPLY_RAW}。</p>
 *
 * <h2>不允许的东西（用户硬要求）</h2>
 * <p>「不允许通过 JSON 指定任意 Java 类名、脚本或代码执行入口。」
 * 所以本 record <b>没有</b> {@code class} / {@code script} / {@code expression} 字段，
 * Codec 也不会去读它们。数据包写了这些字段会被 MC 的 Codec 忽略。</p>
 *
 * <h2>为什么 {@code op} 存字符串而不是 {@link MergeRule}</h2>
 * <p>加载期要能区分「没写 op」与「op 写错了」：前者用默认规则，后者必须报诊断。
 * 若直接反序列化成 {@link MergeRule}，未知值会变成 {@code null} 或解析失败，
 * 两种情况的错误信息都会变得含糊。存原始字符串由 {@link #resolveRule} 显式判断，
 * 诊断能准确说出「你写的是什么、允许的是什么」。</p>
 *
 * @param factorId 因子 id（如 {@code voidcore:throughput.base}）
 * @param op       原始 op 字符串；{@code null} 或空白 = 未指定
 * @param value    数值
 */
public record NodeEffect(String factorId, String op, double value) {

    /** 单个节点允许声明的效果数量上限，校验与网络解码共用。 */
    public static final int MAX_EFFECTS = 32;

    public NodeEffect {
        Objects.requireNonNull(factorId, "factorId");
        // op 允许为 null（省略 = 用默认规则）
    }

    /** 用默认 op 构造（省略 op 时的语义）。 */
    public static NodeEffect of(String factorId, double value) {
        return new NodeEffect(factorId, null, value);
    }

    /** 显式指定 op 构造。 */
    public static NodeEffect of(String factorId, MergeRule op, double value) {
        return new NodeEffect(factorId, op == null ? null : op.id(), value);
    }

    // =====================================================================================
    // 解析与校验（加载期用）
    // =====================================================================================

    /** 校验失败的原因。 */
    public enum Issue {
        /** 因子 id 未在 {@link FactorRegistry} 注册。 */
        UNKNOWN_FACTOR,
        /** op 字符串无法解析成 {@link MergeRule}。 */
        INVALID_OP,
        /** 该因子不允许这个操作。 */
        OP_NOT_ALLOWED,
        /** 数值是 NaN 或 Infinity。 */
        NON_FINITE_VALUE,
        /** 数值超出因子声明的最终值范围（<b>警告级</b>：最终合并时夹取后继续）。 */
        OUT_OF_RANGE
    }

    /**
     * 校验结果。
     *
     * @param def      解析出的因子定义；{@code null} = 未知因子
     * @param rule     解析出的合并规则；{@code null} = 无法解析
     * @param issue    问题类型；{@code null} = 无问题
     * @param message  人类可读诊断
     * @param fatal    {@code true} = 必须隔离该节点；{@code false} = 警告（夹取后继续）
     */
    public record Validation(FactorDef def, MergeRule rule, Issue issue,
                             String message, boolean fatal) {

        public boolean ok() {
            return this.issue == null;
        }
    }

    /**
     * 校验本效果。
     *
     * <p><b>fatal 与 warning 的分界</b>（用户裁决）：</p>
     * <ul>
     *   <li>未知因子 / 非法 op / 不允许的 op / NaN·Infinity → <b>fatal</b>，隔离节点；</li>
     *   <li>超出范围（仅 MIN / MAX / OVERRIDE —— 它们的贡献值直接落在因子的最终值空间）
     *       → <b>warning</b>，最终按 {@link FactorDef#clamp} 夹取继续。</li>
     * </ul>
     *
     * <p>为什么越界只警告：作者的数值可能只是略微超出（如给 1.05 而范围是 [0,1]），
     * 夹到 1.0 是合理的近似；而一个未知因子没有「合理的近似」，只能隔离。</p>
     *
     * <p><b>ADD / MULTIPLY / MULTIPLY_RAW 不做范围校验</b>：它们的 {@code value}
     * 是增量或倍率，不是因子的最终值。{@link FactorDef#min()} / {@link FactorDef#max()}
     * 描述的是<b>合并完成后</b>的值的闭区间；拿它约束单条贡献会把合法的小倍率
     * （例如最终下限 0.01、贡献 0.005 的 MULTIPLY）误判为越界。最终值仍由
     * {@link FactorMerger} 在合并完成后统一夹取。</p>
     */
    public Validation validate() {
        FactorDef def = FactorRegistry.get(this.factorId);
        if (def == null) {
            return new Validation(null, null, Issue.UNKNOWN_FACTOR,
                    "未知因子 '" + this.factorId + "'（可用: "
                            + String.join(", ", FactorRegistry.ids()) + "）", true);
        }

        MergeRule rule;
        if (this.op == null || this.op.isBlank()) {
            rule = def.defaultRule();
        } else {
            rule = MergeRule.fromId(this.op);
            if (rule == null) {
                return new Validation(def, null, Issue.INVALID_OP,
                        "因子 '" + this.factorId + "' 的 op '" + this.op
                                + "' 无法识别（可用: " + String.join(", ", MergeRule.allIds()) + "）",
                        true);
            }
        }

        if (!def.allows(rule)) {
            List<String> allowed = def.allowedOps().stream().map(MergeRule::id).sorted().toList();
            return new Validation(def, rule, Issue.OP_NOT_ALLOWED,
                    "因子 '" + this.factorId + "' 不允许操作 '" + rule.id()
                            + "'（允许: " + allowed + "）", true);
        }

        if (Double.isNaN(this.value) || Double.isInfinite(this.value)) {
            return new Validation(def, rule, Issue.NON_FINITE_VALUE,
                    "因子 '" + this.factorId + "' 的值不是有限数（" + this.value + "）", true);
        }

        if (contributesFinalValue(rule)
                && (this.value < def.min() || this.value > def.max())) {
            return new Validation(def, rule, Issue.OUT_OF_RANGE,
                    "因子 '" + this.factorId + "' 的值 " + this.value
                            + " 超出范围 [" + def.min() + ", " + def.max()
                            + "]，将被夹取为 " + def.clamp(this.value),
                    false);
        }

        return new Validation(def, rule, null, null, false);
    }

    /** 该操作的贡献值是否直接落在因子的最终值空间（而不是增量 / 倍率）。 */
    private static boolean contributesFinalValue(MergeRule rule) {
        return rule == MergeRule.MIN || rule == MergeRule.MAX || rule == MergeRule.OVERRIDE;
    }

    // =====================================================================================
    // 转成贡献
    // =====================================================================================

    /**
     * 按节点等级展开成 {@link FactorContribution}。
     *
     * <p>等级语义由 {@link FactorContribution#forLevel} 处理（ADD 线性 /
     * MULTIPLY 幂次 / MIN·MAX·OVERRIDE 不乘）。</p>
     *
     * @param level      节点当前等级（{@code <= 0} 返回 {@code null}）
     * @param nodeId     节点 id（诊断用，会成为 sourceId 的一部分）
     * @param validated  {@link #validate()} 的结果（这里不再重复校验）
     * @return 贡献；未购买或校验为 fatal 时为 {@code null}（warning 级越界仍会贡献）
     */
    public FactorContribution toContribution(int level, String nodeId,
                                             Validation validated) {
        if (level <= 0 || validated == null || validated.fatal()
                || validated.def() == null || validated.rule() == null) {
            return null;
        }
        // 只有 MIN / MAX / OVERRIDE 的贡献值本身是候选最终值，才需要（也才可以）
        // 先按因子范围夹取。ADD / MULTIPLY / MULTIPLY_RAW 的 value 是增量或倍率，
        // 夹取会改变运算语义；它们的最终值统一由 FactorMerger 在合并完成后夹取。
        double baseValue = contributesFinalValue(validated.rule())
                ? validated.def().clamp(this.value)
                : this.value;
        return FactorContribution.forLevel(
                this.factorId, validated.rule(), baseValue, level,
                "upgrade:" + nodeId);
    }

    /** 便于诊断：{@code voidcore:throughput.base add 1.0}。 */
    public String describe() {
        return this.factorId + " " + (this.op == null ? "<default>" : this.op) + " " + this.value;
    }
}
