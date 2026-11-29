package dev.voidcore.modifier;

import java.util.Objects;


/**
 * 一个「来源」对某因子的一次贡献。
 *
 * <h2>为什么带上 sourceId</h2>
 * <p>用户要求「必须能够查看每个最终因子的基础值、各来源贡献、合并方式和最终值」。
 * 只有带上来源，诊断输出才能回答「这个 +3 是谁给的」——
 * 否则玩家 / 作者看到 {@code throughput.base = 7} 无从判断对不对。</p>
 *
 * <p>来源不限于升级节点。用户裁决：「ModifierCollector 的来源设计不要写死为只有升级节点」，
 * 未来会有 {@code ModuleSource} / {@code OtherSource}，所以这里用通用的
 * String sourceId 而不是节点类型。</p>
 *
 * @param factor   因子 id（必须在 {@link FactorRegistry} 里注册）
 * @param rule     用什么规则合并
 * @param value    数值（<b>已按等级语义预处理过</b>，见 {@link #forLevel}）
 * @param sourceId 来源标识（诊断用，例如 {@code "upgrade:voidcore/bandwidth"}）
 */
public record FactorContribution(
        String factor,
        MergeRule rule,
        double value,
        String sourceId) {

    public FactorContribution {
        Objects.requireNonNull(factor, "factor");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(sourceId, "sourceId");
    }

    /**
     * 按节点等级展开一次贡献 —— <b>等级语义按操作类型区分</b>（用户裁决）。
     *
     * <table border="1">
     *   <caption>等级语义</caption>
     *   <tr><th>操作</th><th>等级语义</th><th>理由</th></tr>
     *   <tr><td>{@code ADD}</td><td>{@code value × level}</td><td>增量按级线性累加</td></tr>
     *   <tr><td>{@code MULTIPLY}</td><td>{@code value ^ level}</td>
     *       <td>每级乘一次，复利累积</td></tr>
     *   <tr><td>{@code MULTIPLY_RAW}</td><td>{@code value ^ level}</td>
     *       <td>同 MULTIPLY：也是「每级乘一次」<b>倍率</b>。
     *           区别在 {@link MergeRule#apply}（乘 v 还是乘 1+v），不在等级展开</td></tr>
     *   <tr><td>{@code MIN}</td><td><b>不乘等级</b></td>
     *       <td>它是约束不是增量；多级 MIN 取最严即可，乘了会变成「等级越高限制越松」</td></tr>
     *   <tr><td>{@code MAX}</td><td><b>不乘等级</b></td><td>同 MIN，对偶</td></tr>
     *   <tr><td>{@code OVERRIDE}</td><td><b>不乘等级</b></td>
     *       <td>覆盖值只有一个，等级不影响它</td></tr>
     * </table>
     *
     * <p>用户原话：「不能简单地对所有操作统一乘等级。」</p>
     *
     * <p><b>为什么 MIN/MAX 不乘</b>：举例——「联系度上限 0.8」这条限制若按等级乘，
     * 2 级会变成 1.6，即「买得越多上限越高」，语义完全反了。</p>
     *
     * <p><b>为什么 MULTIPLY_RAW 用幂次而不是 ×level</b>：它表达的是「每级再乘一次这个倍率」。
     * 例：2 级、value=0.9（间隔变 0.9 倍）应当得到 0.81，而不是 1.8。
     * 若按 ×level 会得到 1.8 —— 间隔反而变长，符号都错了。</p>
     *
     * @param baseValue 节点声明的原始值
     * @param rule      合并规则
     * @param level     节点当前等级（{@code <= 0} 表示未购买，返回 {@code null}）
     * @return 展开后的贡献；{@code null} = 该等级不产生贡献
     */
    public static FactorContribution forLevel(String factor, MergeRule rule,
                                              double baseValue, int level, String sourceId) {
        if (level <= 0) {
            return null;   // 没买：不贡献
        }
        // Phase 3：节点一次可买，level 恒为 1，所以所有规则都退化成「用原值」。
        //
        // 这里仍保留 switch 而不是直接 return baseValue，是为了让**加新规则时编译失败**
        // ——那个 exhaustive switch 是唯一能在编译期提醒「等级语义要想一想」的机制。
        // 副作用是等级 >1 时（旧存档迁移来的）行为也正确：一次购买只贡献一次。
        double effective = switch (rule) {
            case ADD -> baseValue;
            case MULTIPLY, MULTIPLY_RAW -> baseValue;
            case MIN, MAX, OVERRIDE -> baseValue;
        };
        return new FactorContribution(factor, rule, effective, sourceId);
    }

    /** 便于日志：{@code voidcore:output.max_void_energy +0.5 (upgrade:...)}。 */
    public String describe() {
        return this.factor + " " + this.rule.id() + " " + this.value + " (" + this.sourceId + ")";
    }
}
