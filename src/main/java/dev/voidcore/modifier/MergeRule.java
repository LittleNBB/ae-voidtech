package dev.voidcore.modifier;

import java.util.List;

/**
 * 合并规则：多个来源对同一因子做贡献时怎么合成。
 *
 * <h2>为什么需要六种，而不是只有加法和乘法</h2>
 * <p>四件事必须分开表达，混用任何一种都会静默出错：</p>
 * <ul>
 *   <li><b>{@link #ADD}</b>：升级带来的<b>增量</b>（「每级 +0.5 输出倍率」）。
 *       多个来源应当相加，因为它们是各自独立的贡献。</li>
 *   <li><b>{@link #MULTIPLY}</b>：整体<b>放大</b>（「输出上限 ×1.5」）。
 *       多个来源连乘，因为每个都是在前一个基础上再放大。
 *       注意它乘的是 {@code (1 + v)}，所以写 {@code 0.5} 表示 +50%。</li>
 *   <li><b>{@link #MULTIPLY_RAW}</b>：<b>裸连乘</b>，乘的是 {@code v} 本身。
 *       用于「绝对倍率」语义（间隔剩几成、概率是原来的几成）。
 *       与 MULTIPLY 的区别见该常量的注释 —— 混用会产生量级差异且无报错。</li>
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

    /**
     * <b>裸连乘</b>：{@code base × Πv}（乘的是值本身，不是 {@code 1+v}）。
     *
     * <h2>为什么必须与 {@link #MULTIPLY} 并存（2026-11-29 用户裁决）</h2>
     * <p>两者表达的现实语义完全不同，用错会得到量级差异，且<b>没有任何报错</b>：</p>
     * <pre>
     * 场景：「每个节点让间隔 −10%」
     *   写 v = -0.10，用 MULTIPLY      → 0.9 × 0.9 = 0.81   （第 2 个节点只降了 19%，对）
     *   写 v =  0.90，用 MULTIPLY      → 1.9 × 1.9 = 3.61   （间隔变 3.6 倍，荒谬）
     *   写 v =  0.90，用 MULTIPLY_RAW  → 0.9 × 0.9 = 0.81   （对，且数值直接可读）
     * </pre>
     * <p>即：当因子语义是「一个<b>绝对倍率</b>」（间隔剩多少、概率是原来的几成），
     * 作者应当写 0.9 而不是 -0.1。{@code MULTIPLY} 的 {@code 1+v} 在这种语义下
     * 会让「两个 −10%」变成 +261%，而作者无法从数字上看出来。</p>
     *
     * <h2>默认值必须是 1，不是 0</h2>
     * <p>本规则是<b>乘法恒等元</b>语义：默认 1 表示「无变化」。
     * 若默认值写 0，任何用它的因子在「没买任何升级」时都会变成 0
     * （间隔 0 tick、概率 0），整个系统直接死掉。这与 {@code OUTPUT_CONTACT_BONUS}
     * 存增量而非倍率是同一类理由 —— <b>恒等元是 1，不是 0</b>。</p>
     *
     * <h2>与 MULTIPLY 的区别只在 apply，不在顺序</h2>
     * <p>两者在 {@link #executionOrder()} 里相邻（MULTIPLY 之后、MIN 之前），
     * 因为语义上它们都是「放大/缩小」这一档，必须都在 MIN/MAX 定型之前施加。</p>
     */
    MULTIPLY_RAW("multiply_raw") {
        @Override
        double apply(double current, double value) {
            return current * value;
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
     * <p><b>{@code MULTIPLY_RAW} 的位置（2026-11-29 用户裁决）</b>：
     * 紧跟在 {@code MULTIPLY} 之后、{@code MIN} 之前。理由：
     * 它与 {@code MULTIPLY} 同属「放大/缩小」这一档，语义上不分先后；
     * 但两者都必须早于 MIN/MAX —— 否则「上限 0.8」会被后续乘法放大成 1.2，限制失效。</p>
     *
     * <p>顺序：{@code 默认值 → ADD → MULTIPLY → MULTIPLY_RAW → MIN → MAX → OVERRIDE → clamp}</p>
     *
     * <p>返回的列表同时定义了 {@link FactorMerger} 的遍历顺序，
     * 任何改动都会改变既有数值，因此由「黄金值测试」守护。
     * 加新规则时<b>不会</b>改变既有因子的结果 —— 因为既有因子都不允许新规则，
     * 它们的 {@code mine} 列表里没有该规则的贡献，那一轮循环是空转。</p>
     */
    public static List<MergeRule> executionOrder() {
        return List.of(ADD, MULTIPLY, MULTIPLY_RAW, MIN, MAX, OVERRIDE);
    }
}
