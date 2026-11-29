package dev.voidcore.modifier;

import java.util.List;

/**
 * 合并规则：多个来源对同一因子做贡献时怎么合成。
 *
 * <h2>为什么需要五种，而不是只有加法和乘法</h2>
 * <p>三件事必须分开表达，混用任何一种都会静默出错：</p>
 * <ul>
 *   <li><b>{@link #ADD}</b>：升级带来的<b>增量</b>（「每级 +0.5 输出倍率」）。
 *       多个来源应当相加，因为它们是各自独立的贡献。</li>
 *   <li><b>{@link #MULTIPLY}</b>：整体<b>放大</b>（「输出上限 ×1.5」）。
 *       多个来源连乘，因为每个都是在前一个基础上再放大。</li>
 *   <li><b>{@link #MIN}</b>：<b>外部限制</b>（时代边界、环境、状态）。
 *       多个限制取<b>最严</b>的那个，绝不能相加 —— 相加会变成「限制叠加」，
 *       而事实上「上限 0.8」再叠加「上限 0.6」仍然是 0.6，不是 1.4。</li>
 *   <li><b>{@link #MAX}</b>：<b>保底</b>（最低吞吐、最低输出）。与 MIN 对偶。</li>
 *   <li><b>{@link #OVERRIDE}</b>：<b>唯一替换</b>（输出目标 AE/FE 切换）。
 *       这种语义下「两个来源同时生效」本身就是数据错误，所以最后写入者胜，
 *       并且 {@link FactorDef} 会限制只有明确需要的因子才允许用它。</li>
 * </ul>
 *
 * <h2>与「升级提升」的陷阱（2026-11-29 用户裁决）</h2>
 * <p>如果把「升级让上限从 1.0 提到 1.2」也塞进 {@code MIN}，
 * 就会得到 {@code min(1.0, 1.2) = 1.0} —— 升级<b>完全失效且没有任何报错</b>。
 * 所以上限必须拆成两个因子：{@code cap_bonus}（升级提升，ADD）
 * 与 {@code cap_limit}（外部限制，MIN）。见 {@link FactorRegistry}。</p>
 */
public enum MergeRule {

    /** 累加：{@code base + Σv}。用于「升级带来的增量」。 */
    ADD("add") {
        @Override
        double apply(double current, double value) {
            return current + value;
        }
    },

    /** 连乘：{@code base × Π(1 + v)}。用于「整体放大」。 */
    MULTIPLY("multiply") {
        @Override
        double apply(double current, double value) {
            // 用 (1 + v) 而不是 ×v：这样数据包写 0.5 表示「+50%」，
            // 与 add 的直觉一致；写 1.5 则表达「×1.5」的另一种意图会差一截，
            // 所以因子定义里必须写清 doc（见 FactorDef.unit/doc）。
            return current * (1.0D + value);
        }
    },

    /** 取最小：{@code min(current, v)}。用于「外部限制」。 */
    MIN("min") {
        @Override
        double apply(double current, double value) {
            return Math.min(current, value);
        }
    },

    /** 取最大：{@code max(current, v)}。用于「保底」。 */
    MAX("max") {
        @Override
        double apply(double current, double value) {
            return Math.max(current, value);
        }
    },

    /** 覆盖：最后一个来源胜出。用于「唯一语义」的开关。 */
    OVERRIDE("override") {
        @Override
        double apply(double current, double value) {
            return value;
        }
    };

    private final String id;

    MergeRule(String id) {
        this.id = id;
    }

    /** 数据包 JSON 里写的字符串（{@code "add"} / {@code "multiply"} / …）。 */
    public String id() {
        return this.id;
    }

    /** 把一次贡献合进当前值。 */
    abstract double apply(double current, double value);

    /** 从 JSON 的 op 字符串解析；未知返回 {@code null}（由调用方报诊断，不静默）。 */
    public static MergeRule fromId(String id) {
        if (id == null) {
            return null;
        }
        for (MergeRule rule : values()) {
            if (rule.id.equalsIgnoreCase(id)) {
                return rule;
            }
        }
        return null;
    }

    /** 全部合法 id（诊断信息用）。 */
    public static List<String> allIds() {
        return java.util.Arrays.stream(values()).map(MergeRule::id).toList();
    }

    /**
     * 全局执行顺序 —— <b>不可调换</b>。
     *
     * <p>先加后乘是收益计算的常规语义；MIN/MAX 必须在数值定型后施加，
     * 否则会被后续的乘法放大；OVERRIDE 最后因为它要压过一切。</p>
     *
     * <p>返回的列表同时定义了 {@link FactorMerger} 的遍历顺序，
     * 任何改动都会改变既有数值，因此由 ParamsStructureTest 之类的
     * 「黄金值测试」守护。</p>
     */
    public static List<MergeRule> executionOrder() {
        return List.of(ADD, MULTIPLY, MIN, MAX, OVERRIDE);
    }
}
