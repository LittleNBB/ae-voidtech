package dev.voidcore.upgrade.queue;

import java.util.Objects;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 队列项：玩家「想要买下某个节点」这条<b>意图</b>的最小记录。
 *
 * <h2>为什么这里存的是「意图」而不是「状态」</h2>
 * <p>{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2.1 否决了「冻结集合」方案，连带否决了「把状态存在队列项上」。
 * 本 record 因此<b>刻意不包含</b> {@link QueueStatus} / {@link QueueBlockReason}：
 * 状态每轮重新推导（{@link QueuePlanner#plan} 的产物），存档里只留「玩家想要什么」。
 * 把状态一起存下来，就会立刻遇到「存档里的状态与真实库存不一致该信谁」这个问题，
 * 而正确答案是「谁都不信、重算」—— 既然要重算，就不该存。</p>
 *
 * <p>同理，原本设计稿里的 {@code targetLevel} 已经不需要了：Phase 3 起节点是<b>一次可买</b>
 * （买过就不能再买），所以「想要什么」退化成「想要这个节点」一件事。
 * {@code definitionVersion} 也不再需要 —— 数据包重载后每轮都会用新定义重新求值，
 * 不需要靠版本号去判断「我记录的那个定义过期了没有」。</p>
 *
 * <h2>两个 UUID 的分工（这是被评审专门纠正过的点）</h2>
 * <p>两个字段都长得像「人」，但它们回答的是<b>完全不同</b>的问题，绝不能互换使用：</p>
 *
 * <table border="1">
 *   <caption>分工表</caption>
 *   <tr><th>字段</th><th>回答的问题</th><th>什么时候读</th><th>读了能做什么</th></tr>
 *   <tr>
 *     <td>{@link #addedBy}</td>
 *     <td>「谁点了这个按钮？」</td>
 *     <td>审计、通知文案、聊天栏提示</td>
 *     <td><b>仅用于展示</b>。执行时<b>绝不</b>拿它和当前所有者比较</td>
 *   </tr>
 *   <tr>
 *     <td>{@link #ownerAtEnqueue}</td>
 *     <td>「入队那一刻核心是谁的？」</td>
 *     <td>执行前（{@link QueueContext#ownerChanged(QueueEntry)}）</td>
 *     <td>与当前所有者比较，决定这一项能不能花料</td>
 *   </tr>
 * </table>
 *
 * <h3>为什么不能只看 {@code addedBy}</h3>
 * <p>因为<b>有权限的玩家不等于所有者</b>。举个具体例子（这正是评审时纠正的那条）：</p>
 * <ol>
 *   <li>核心属于玩家 <b>A</b>；</li>
 *   <li>玩家 <b>B</b> 对这块核心有访问权限（AE2 的安全终端 / 团队 / OP），打开面板，把节点排进队列；</li>
 *   <li>于是 {@code addedBy = B}、{@code ownerAtEnqueue = A}；</li>
 *   <li>A 仍是所有者 → 这一项<b>正常执行</b>。若代码拿 {@code addedBy}（B）与所有者（A）比，
 *       会立刻误判成「换主人了」而永久阻塞 —— 一个明明合法、由有权限玩家提交的任务被无故拦住；</li>
 *   <li>只有所有者变成 <b>C</b> 时才阻塞：那时 {@code ownerAtEnqueue = A} 与当前 C 不符，
 *       {@link QueueContext#ownerChanged} 返回 {@code true}，该项转
 *       {@link QueueStatus#UNREACHABLE} + {@link QueueBlockReason.OwnerChanged}；</li>
 *   <li>若 C 又把所有权交回 A，下一轮自动恢复 —— 这就是 {@code OwnerChanged} 可自愈的原因。</li>
 * </ol>
 *
 * <p><b>两个字段都允许 {@code null}</b>，且 {@code null} 有真实含义（不是偷懒）：</p>
 * <ul>
 *   <li>{@link #addedBy} 为 {@code null}：不记名入队（例如系统/自动化/命令路径，或旧存档迁移而来）。
 *       审计上表现为「匿名」，不影响任何执行逻辑 —— 因为它本来就不参与执行判定；</li>
 *   <li>{@link #ownerAtEnqueue} 为 {@code null}：入队时核心<b>没有所有者</b>（未认领），
 *       或者数据来自旧存档。此时 {@code ownerChanged} 的语义是「入队无主、现在有主」——
 *       实现方应当把它当作<b>已变更</b>（保守：不替一个不知道是谁的人花料），
 *       而不是当成「和谁都不冲突」。</li>
 * </ul>
 *
 * <h2>{@link #sequence} 是什么、不是什么</h2>
 * <p>它是<b>全局单调递增的入队序号</b>，由 {@link UpgradeQueue#add} 分配，用来回答「谁先排的」。
 * 它<b>不是</b>优先级：{@link QueuePlanner} 永远按 {@code sequence} 升序（即玩家添加顺序）扫描，
 * 从不重排、从不把某项提到队首（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2.2「顺延」）。
 * 换句话说，它是「排序键」而不是「权重」—— 玩家设的顺序就是最终顺序。</p>
 *
 * <h2>不变式</h2>
 * <ul>
 *   <li>{@code nodeId} 非 {@code null} 且非空白 —— 空 id 的队列项没有任何可执行语义，
 *       只会在日志里留下一行无名错误；</li>
 *   <li>{@code sequence} 不校验正负：它由队列分配，负数只会说明调用方自己造了项，
 *       而这个事实在排序上依然自洽（负数排最前），没必要为此崩在 tick 里。</li>
 * </ul>
 *
 * <p><b>零 Minecraft 依赖</b>：只用 {@link String} / {@code long} / {@link UUID}。
 * {@code UUID} 是 {@code java.util} 的（不是 MC 的），所以这个类型能自由进出 test 源集。</p>
 *
 * @param nodeId         目标节点 id（快照口径的裸名，由 {@link QueueContext} 实现方去解析命名空间）
 * @param sequence       入队序号，单调递增，决定扫描顺序（不是优先级）
 * @param addedBy        提交入队请求的玩家；{@code null} 表示不记名。<b>仅用于审计与文案</b>
 * @param ownerAtEnqueue 入队那一刻核心的所有者；{@code null} 表示当时无主。
 *                       <b>执行时比较的是它</b>，不是 {@code addedBy}
 */
public record QueueEntry(String nodeId, long sequence,
                         @Nullable UUID addedBy,
                         @Nullable UUID ownerAtEnqueue) {

    /**
     * 紧凑构造器：只钉 {@code nodeId} 一条不变式。
     *
     * <p>不校验三个「弱」字段（见类注释末段的不变式）：它们的不合法只影响文案或排序，
     * 而在这里抛异常会让整个调度循环崩在 tick 里 —— 一个匿名入队的项不该导致
     * 整个核心的自动升级停摆。</p>
     */
    public QueueEntry {
        Objects.requireNonNull(nodeId, "nodeId 不能为空");
        if (nodeId.isBlank()) {
            throw new IllegalArgumentException("nodeId 不能是空白串");
        }
    }
}
