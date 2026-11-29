package dev.voidcore.modifier;

/**
 * 计算阶段：因子在哪个阶段被合并与消费。
 *
 * <h2>为什么要分阶段（用户裁决：5 个够用）</h2>
 * <p>同一个因子在不同阶段被消费时，合并时机不同。若不固定阶段，
 * 因子叠加顺序会变得不确定 —— 而「同样输入两次结果不同」是最难查的一类 bug。</p>
 *
 * <h2>两条硬约束（用户裁决）</h2>
 * <ol>
 *   <li><b>每个因子必须明确属于哪个阶段</b>。{@link FactorDef} 构造时断言非 null。</li>
 *   <li><b>{@link #MISC} 不能成为垃圾桶</b>。新因子如果实际属于某个已有阶段，
 *       必须放回对应阶段。MISC 只在确实无法归类时使用。</li>
 * </ol>
 *
 * <p>顺序即 {@link #values()} 的声明顺序，<b>不可调换</b>。</p>
 */
public enum Stage {

    /** ① 输入吞吐量（{@code throughput.base} / {@code throughput.per_level}）。 */
    THROUGHPUT("throughput", "输入吞吐量"),

    /** ② 目标联系度映射（{@code contact.q_reference} / {@code log_bend} / {@code cap_*}）。 */
    CONTACT_TARGET("contact_target", "目标联系度"),

    /** ③ 当前联系度追随（{@code contact.rise_min} / {@code rise_ticks} / {@code decay_ticks}）。 */
    CONTACT_FOLLOW("contact_follow", "联系度追随"),

    /** ④ AE / FE 输出（{@code output.max_void_energy} / {@code contact_curve_k} / {@code contact_bonus} / {@code efficiency} / {@code multiplier_bonus} / {@code base_ae}）。 */
    OUTPUT("output", "能量输出"),

    /**
     * ⑤ 其他。
     *
     * <p><b>不要往这里塞东西</b>。它只接收确实无法归入前四类的东西；
     * 「懒得想放哪」不是理由 —— 那正是设计文档说的「垃圾桶」。</p>
     */
    MISC("misc", "其他");

    private final String id;
    private final String displayName;

    Stage(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    /** 数据包 / 诊断输出里的字符串 id。 */
    public String id() {
        return this.id;
    }

    /** 人类可读名（诊断输出用）。 */
    public String displayName() {
        return this.displayName;
    }

    /** 从 id 解析；未知返回 {@code null}。 */
    public static Stage fromId(String id) {
        if (id == null) {
            return null;
        }
        for (Stage stage : values()) {
            if (stage.id.equalsIgnoreCase(id)) {
                return stage;
            }
        }
        return null;
    }
}
