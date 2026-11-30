package dev.voidcore.upgrade.queue;

import java.util.List;

/**
 * 队列视图的<b>指纹</b>：把「客户端此刻应该看到什么」压成一串可比较的字符串。
 *
 * <h2>为什么它必须是一个独立的纯 JDK 类</h2>
 * <p>这个逻辑原本写在 {@code UpgradeTreeSyncPayload#queueFingerprint()} 里，
 * 但那个 record 实现了 {@code CustomPacketPayload} —— 一个 MC 类型。
 * 测试源集是零 MC 依赖的，于是<b>指纹规则完全无法被自动化测试</b>。</p>
 *
 * <p>而指纹恰恰是最需要测的东西：漏掉某一类内容，那一类变化就<b>永远不会推送到客户端</b>
 * （裁决要求「变了才同步」），玩家看到的是停住的过时面板，且没有任何报错。
 * 那种 bug 只能靠穷举测试提前抓住。</p>
 *
 * <h2>覆盖范围（用户裁决逐条对应）</h2>
 * <ol>
 *   <li>状态</li>
 *   <li>缺口及<b>数量</b>（只比物品 id 会漏掉「缺 1 个」vs「缺 40 个」）</li>
 *   <li>阻塞原因</li>
 *   <li>探测进度</li>
 *   <li>活动 / 待删除状态</li>
 *   <li>本轮动作</li>
 *   <li>暂停原因</li>
 * </ol>
 * <p>此外还<b>隐式</b>覆盖：项数（拼接长度变化）、顺序（拼接内容顺序变化）。</p>
 *
 * <h2>刻意不覆盖</h2>
 * <p>{@code generation}：它是升级树的版本，变化时有专门的广播路径。
 * 把它混进来会让「只是树重载了、队列毫无变化」也触发一次队列同步。</p>
 *
 * <h2>分隔符的选择</h2>
 * <p>用 {@code \u0001}~{@code \u0004} 这些控制字符：它们不可能出现在
 * 节点 id、物品 id 或中文文案里，所以不会出现「A|=|B 与 A|B 拼出同一串」的歧义。
 * 用普通的 {@code |} 或 {@code ,} 就有那个风险，而那种 bug 表现为
 * 「内容变了却不重发」—— 极难复现。</p>
 */
public final class QueueFingerprint {

    private QueueFingerprint() {
    }

    /**
     * 计算指纹。
     *
     * @param items       队列项（按顺序；顺序变化会改变拼接结果）
     * @param action      本轮动作的描述
     * @param pauseReason 整队暂停原因的描述（无暂停传空串）
     * @param queueLimit  队列上限（面板显示 {@code 3/8}，上限变了要重画）
     * @return 可直接用 {@code equals} 比对的字符串（非 {@code null}）
     */
    public static String of(List<Item> items, String action, String pauseReason, int queueLimit) {
        return of(items, action, pauseReason, queueLimit, false);
    }

    /**
     * 计算指纹（含自动研究暂停状态）。
     *
     * <p><b>为什么暂停状态必须在指纹里</b>：它是玩家刚执行 {@code queue clear}
     * 的直接结果，而面板要显示「自动研究已暂停」。若指纹不含它，
     * 玩家清空队列后界面不会有任何变化 —— 而「命令说暂停了、界面看不出」
     * 是最让人困惑的一类不一致。</p>
     *
     * @param autoPaused 自动研究是否被玩家暂停
     */
    public static String of(List<Item> items, String action, String pauseReason, int queueLimit,
                            boolean autoPaused) {
        StringBuilder sb = new StringBuilder(128);
        sb.append(action == null ? "" : action).append('\u0001')
                .append(pauseReason == null ? "" : pauseReason).append('\u0001')
                .append(queueLimit).append('\u0001')
                .append(autoPaused);
        if (items != null) {
            for (Item item : items) {
                if (item == null) {
                    continue;
                }
                sb.append('\u0002')
                        .append(item.nodeId()).append('\u0003')
                        .append(item.status()).append('\u0003')
                        .append(item.reasonText()).append('\u0003')
                        .append(item.probesDone()).append('/').append(item.probesRequired())
                        .append('\u0003')
                        .append(item.inFlight()).append('\u0003')
                        .append(item.gapOverflow());
                for (Gap gap : item.gaps()) {
                    if (gap == null) {
                        continue;
                    }
                    sb.append('\u0004').append(gap.itemId()).append('=').append(gap.amount());
                }
            }
        }
        return sb.toString();
    }

    /** 单个缺口（指纹只需要 id 与数量）。 */
    public record Gap(String itemId, long amount) {
    }

    /** 单个队列项（指纹只需要这几项）。 */
    public record Item(String nodeId, String status, String reasonText,
                       int probesDone, int probesRequired, boolean inFlight,
                       int gapOverflow, List<Gap> gaps) {
        public Item {
            nodeId = nodeId == null ? "" : nodeId;
            status = status == null ? "" : status;
            reasonText = reasonText == null ? "" : reasonText;
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
        }
    }
}
