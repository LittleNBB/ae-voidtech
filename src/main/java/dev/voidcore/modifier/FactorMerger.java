package dev.voidcore.modifier;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


/**
 * 把一堆 {@link FactorContribution} 按因子定义合并成最终值。
 *
 * <h2>执行顺序（全局固定，不可调换）</h2>
 * <pre>
 * 默认值 → ADD 全部 → MULTIPLY 全部 → MIN 全部 → MAX 全部 → OVERRIDE 全部 → 夹到 [min,max]
 * </pre>
 *
 * <p>为什么是这个顺序：</p>
 * <ul>
 *   <li>先 ADD 后 MULTIPLY —— 收益计算的常规语义（先加基数再乘倍率）；</li>
 *   <li>MIN/MAX 在数值定型后 —— 否则限制会被后续乘法放大，
 *       例如「上限 0.8」被 ×1.5 变成 1.2，限制失效；</li>
 *   <li>OVERRIDE 最后 —— 它要压过一切。</li>
 * </ul>
 *
 * <h2>为什么不按阶段分批</h2>
 * <p>阶段（{@link Stage}）决定的是「谁消费这个因子」，不是「怎么合并」。
 * 一个因子只属于一个阶段，所以按阶段分批合并与一次性合并结果相同，
 * 但一次性合并更简单且不会有「漏掉某个阶段」的风险。
 * 阶段信息在 {@link FactorDef} 里，供诊断输出与未来的分阶段构建使用。</p>
 *
 * <h2>非法操作的处理</h2>
 * <p>若某条贡献用了该因子不允许的操作（{@link FactorDef#allows}），
 * <b>整条贡献被丢弃并记录</b>，不静默滑过。
 * 加载期（{@code UpgradeTreeValidator}）应当在更早的地方就隔离掉这种节点；
 * 这里的检查是运行时兜底，防止有人绕过校验器直接构造贡献。</p>
 *
 * <h2>纯函数</h2>
 * <p>无状态、无 I/O、不读配置。同样的输入永远得到同样的输出 ——
 * 这是「计算结果确定性」的测试要求所依赖的前提。</p>
 */
public final class FactorMerger {

    private FactorMerger() {
    }

    /**
     * 合并结果。
     *
     * @param values 因子 id → 最终值（已夹取）
     * @param traces 因子 id → 合并轨迹（诊断用；调用方不需要时可传空列表避免开销）
     * @param errors 被丢弃的贡献说明（非空 = 数据有问题，调用方应记日志）
     */
    public record Result(Map<String, Double> values,
                         Map<String, FactorTrace> traces,
                         List<String> errors) {

        public Result {
            values = Map.copyOf(values);
            traces = Map.copyOf(traces);
            errors = List.copyOf(errors);
        }

        /** 取某因子的最终值；未注册 / 无值时返回 {@code defaultValue}。 */
        public double get(FactorDef def) {
            Double v = this.values.get(def.id());
            return v == null ? def.defaultValue() : v;
        }

        /** 取某因子的最终值（按 id，未注册抛异常——调用方应先用 FactorRegistry.get）。 */
        public double get(String id) {
            FactorDef def = FactorRegistry.get(id);
            if (def == null) {
                throw new IllegalArgumentException("未注册的因子: " + id);
            }
            return get(def);
        }
    }

    /**
     * 一个因子的合并轨迹：基础值 + 每条贡献的中间结果。
     *
     * @param def    因子定义
     * @param base   默认值（合并起点）
     * @param steps  按执行顺序的每一步：(rule, 来源, 贡献值, 合并后的值)
     * @param finalValue 夹取后的最终值
     * @param clamped 是否发生了夹取
     */
    public record FactorTrace(FactorDef def,
                              double base,
                              List<Step> steps,
                              double finalValue,
                              boolean clamped) {

        public FactorTrace {
            steps = List.copyOf(steps);
        }

        /** 一步贡献。 */
        public record Step(MergeRule rule, String sourceId, double value, double after) {
        }
    }

    /**
     * 合并全部贡献。
     *
     * @param contributions 全部来源的贡献（顺序不影响结果，见下方说明）
     * @param collectTraces 是否构建诊断轨迹（正常 tick 传 {@code false} 省分配）
     */
    public static Result merge(List<FactorContribution> contributions, boolean collectTraces) {
        // 先按因子分组。用 LinkedHashMap 保持注册顺序无关的稳定性。
        Map<String, List<FactorContribution>> grouped = new LinkedHashMap<>();
        List<String> errors = new ArrayList<>();

        for (FactorContribution c : contributions) {
            if (c == null) {
                continue;
            }
            FactorDef def = FactorRegistry.get(c.factor());
            if (def == null) {
                // 未知因子：运行期兜底。加载期 validator 应当已经隔离掉这种节点。
                errors.add("未知因子: " + c.factor() + " (来源 " + c.sourceId() + ")");
                continue;
            }
            if (!def.allows(c.rule())) {
                errors.add("因子 " + c.factor() + " 不允许操作 " + c.rule().id()
                        + "（允许: " + def.allowedOps().stream().map(MergeRule::id)
                        .sorted().toList() + "），来源 " + c.sourceId());
                continue;
            }
            grouped.computeIfAbsent(c.factor(), k -> new ArrayList<>()).add(c);
        }

        Map<String, Double> values = new LinkedHashMap<>();
        Map<String, FactorTrace> traces = new LinkedHashMap<>();

        // 遍历<b>全部已注册因子</b>而不是只遍历有贡献的 ——
        // 这样「没有任何来源」的因子也能拿到默认值，Context 不会缺字段。
        for (FactorDef def : FactorRegistry.all().values()) {
            List<FactorContribution> mine = grouped.getOrDefault(def.id(), List.of());

            double current = def.defaultValue();
            List<FactorTrace.Step> steps = collectTraces ? new ArrayList<>() : null;

            if (collectTraces) {
                steps.add(new FactorTrace.Step(null, "<default>", def.defaultValue(), current));
            }

            // 按固定执行顺序，逐规则施加
            for (MergeRule rule : MergeRule.executionOrder()) {
                for (FactorContribution c : mine) {
                    if (c.rule() != rule) {
                        continue;
                    }
                    double before = current;
                    current = rule.apply(current, c.value());
                    if (collectTraces) {
                        steps.add(new FactorTrace.Step(rule, c.sourceId(), c.value(), current));
                    }
                    // 防 NaN 扩散：某一步产出 NaN 时立刻退回「这一步之前」的值，
                    // 而不是让 NaN 沿后续步骤一路污染到输出公式。
                    if (Double.isNaN(current) || Double.isInfinite(current)) {
                        errors.add("因子 " + def.id() + " 合并时产生 "
                                + (Double.isNaN(current) ? "NaN" : "Infinity")
                                + "（" + rule.id() + " 来自 " + c.sourceId() + "），已退回前值");
                        current = before;
                    }
                }
            }

            double clamped = def.clamp(current);
            boolean wasClamped = clamped != current;

            values.put(def.id(), clamped);
            if (collectTraces) {
                traces.put(def.id(), new FactorTrace(def, def.defaultValue(),
                        steps, clamped, wasClamped));
            }
        }

        return new Result(values, traces, errors);
    }

    /** 便捷：只取数值，不要轨迹（正常 tick 路径）。 */
    public static Result merge(List<FactorContribution> contributions) {
        return merge(contributions, false);
    }

    /**
     * 按阶段分组的诊断视图（{@code /voidcore factors} 用）。
     *
     * <p>返回 {@code 阶段 → 该阶段的轨迹列表}，顺序与 {@link Stage#values()} 一致。</p>
     */
    public static Map<Stage, List<FactorTrace>> groupByStage(Result result) {
        Map<Stage, List<FactorTrace>> out = new EnumMap<>(Stage.class);
        for (Stage stage : Stage.values()) {
            out.put(stage, new ArrayList<>());
        }
        for (FactorTrace trace : result.traces().values()) {
            out.get(trace.def().stage()).add(trace);
        }
        return out;
    }
}
