package dev.voidcore.modifier;

import java.util.Objects;
import java.util.Set;


/**
 * 一个数值因子的不可变声明。
 *
 * <h2>为什么是「代码里注册的静态表」，不是数据包内容</h2>
 * <p>用户明确要求：「升级节点只声明效果 ID、运算类型和数值，<b>不允许</b>通过 JSON
 * 指定任意 Java 类名、脚本或代码执行入口。」</p>
 *
 * <p>所以因子本身（默认值、范围、允许的操作、所属阶段）只能由 Java 代码注册；
 * 数据包能做的只是<b>引用</b>这些 id 并提供数值。未知 id 在加载期就会被拒，
 * 不存在「数据包凭空定义一个因子」的路径。</p>
 *
 * <h2>七项必填（用户要求）</h2>
 * <ol>
 *   <li>稳定的 {@link String} id；</li>
 *   <li>数据类型（{@link FactorType}）；</li>
 *   <li>默认值；</li>
 *   <li>合并规则（默认规则 + <b>允许的操作集合</b>）；</li>
 *   <li>合法取值范围；</li>
 *   <li>生效计算阶段；</li>
 *   <li>单位与文档说明。</li>
 * </ol>
 *
 * <h2>{@link #allowedOps} 是做什么的（用户裁决）</h2>
 * <p>「不能允许每个因子无条件使用全部五种操作。」例如 {@code cap_limit} 只允许
 * {@link MergeRule#MIN}，{@code multiplier_bonus} 只允许 {@link MergeRule#ADD}。
 * 数据包若写了不在集合里的操作，<b>加载期就隔离该节点</b>，
 * 而不是运行时默默忽略 —— 后者会让作者以为配置生效了。</p>
 *
 * @param id           稳定 id（{@code voidcore:contact.q_reference}）
 * @param type         数据类型
 * @param defaultValue 无任何来源时的值
 * @param defaultRule  {@link #allowedOps} 里的默认规则（数据包省略 op 时用它）
 * @param allowedOps   允许被数据包使用的操作集合（非空，且必须含 {@code defaultRule}）
 * @param min          合并后的下界（夹取用）
 * @param max          合并后的上界（夹取用）
 * @param stage        生效阶段（非 null）
 * @param unit         单位说明（{@code "items/tick"} / {@code "ratio"} / …）
 * @param doc          一句话说明（诊断输出用）
 */
public record FactorDef(
        String id,
        FactorType type,
        double defaultValue,
        MergeRule defaultRule,
        Set<MergeRule> allowedOps,
        double min,
        double max,
        Stage stage,
        String unit,
        String doc) {

    /** 因子数据类型。 */
    public enum FactorType {
        /** 浮点因子（大多数）。 */
        DOUBLE,
        /** 整数因子（tick 数一类，合并后四舍五入再夹取）。 */
        INT
    }

    public FactorDef {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(defaultRule, "defaultRule");
        Objects.requireNonNull(allowedOps, "allowedOps");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(doc, "doc");

        if (allowedOps.isEmpty()) {
            throw new IllegalArgumentException(
                    "因子 " + id + " 的 allowedOps 不能为空");
        }
        if (!allowedOps.contains(defaultRule)) {
            // 默认规则必须是自己允许的，否则「省略 op」会产出一个非法效果。
            throw new IllegalArgumentException(
                    "因子 " + id + " 的 defaultRule(" + defaultRule.id()
                            + ") 不在 allowedOps " + idsOf(allowedOps) + " 里");
        }
        if (!(min <= max)) {
            throw new IllegalArgumentException(
                    "因子 " + id + " 的 min(" + min + ") 大于 max(" + max + ")");
        }
        if (defaultValue < min || defaultValue > max) {
            throw new IllegalArgumentException(
                    "因子 " + id + " 的默认值 " + defaultValue
                            + " 不在范围 [" + min + ", " + max + "] 内");
        }
        allowedOps = Set.copyOf(allowedOps);
    }

    /** 该因子是否允许某个操作。 */
    public boolean allows(MergeRule rule) {
        return rule != null && this.allowedOps.contains(rule);
    }

    /** 把合并后的值夹到 {@code [min, max]}（INT 型四舍五入）。 */
    public double clamp(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            // 损坏数据不得污染下游：退回默认值而不是 0（0 往往会让公式除零）。
            return this.defaultValue;
        }
        double clamped = Math.max(this.min, Math.min(this.max, value));
        if (this.type == FactorType.INT) {
            clamped = Math.rint(clamped);
        }
        return clamped;
    }

    /** 便于日志：{@code voidcore:output.max_void_energy [DOUBLE, OUTPUT, MULTIPLY]}。 */
    public String shortName() {
        return this.id;
    }

    private static String idsOf(Set<MergeRule> rules) {
        return rules.stream().map(MergeRule::id).sorted().toList().toString();
    }

    @Override
    public String toString() {
        return this.id + " [" + this.type + ", " + this.stage.id() + ", "
                + this.defaultRule.id() + ", ops=" + idsOf(this.allowedOps) + "]";
    }
}
