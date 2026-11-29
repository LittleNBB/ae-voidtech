package dev.voidcore.upgrade.queue;

/**
 * 一个升级节点在<b>当前快照</b>里的四种存活形态。
 *
 * <h2>为什么这不是 boolean</h2>
 * <p>「节点能不能用」不是一个二元问题。项目里已经有三个互不相同、且被刻意分开的概念：</p>
 * <ul>
 *   <li><b>定义缺失</b>（快照里查不到）—— 数据包换了一版、id 拼错、旧存档带来的残留引用；</li>
 *   <li><b>被隔离</b>（依赖链含错误，加载器把它踢出可用集合）—— 定义在，但不可信；</li>
 *   <li><b>被禁用</b>（{@code enabled = false}）—— 定义完全合法，只是被人为关掉。</li>
 * </ul>
 * <p>三者的<b>修复动作不同</b>（补定义 / 修依赖链 / 打开开关），所以不能压成一个
 * {@code available = false}。{@code UpgradeUnlockEvaluator.BlockReason} 已经因为同样的理由
 * 把 {@code NodeNotFound} / {@code Quarantined} / {@code NodeDisabled} 分成了三个值 ——
 * 本枚举只是把那个结论搬成队列内核自己的语言（内核不能 import
 * {@code dev.voidcore.upgrade.*}，那层不保证零 MC 依赖）。</p>
 *
 * <h2>为什么是独立枚举而不是直接复用 {@link QueueBlockReason}</h2>
 * <p>两者的<b>职责</b>不同，虽然值有对应关系：</p>
 * <ul>
 *   <li>{@code NodeState} 是 {@link QueueContext#nodeStateOf(String)} 的<b>返回值</b> ——
 *       一个纯粹的「事实查询」，实现方只需照快照如实回答，不需要知道队列的存在；</li>
 *   <li>{@link QueueBlockReason.InvalidNode} 等是 {@link QueuePlanner} 的<b>产出</b> ——
 *       「我拿这个事实做了什么结论」，还带着 nodeId 之类的文案素材。</li>
 * </ul>
 * <p>合并会让上下文接口的方法签名变成 {@code QueueBlockReason nodeStateOf(String)}
 * —— 查询返回一个「阻塞原因」，语义上倒过来了：查询阶段还没有结论，只有事实。</p>
 *
 * <h2>只有 VALID 会继续往下走</h2>
 * <p>{@link QueuePlanner} 的求值顺序是「先看节点形态，命中即停」：
 * 非 {@code VALID} 的节点<b>不会</b>再去问所有者、{@code not} 条件、前置、材料。这不只是为了快：
 * 一个被隔离的节点连「它有哪些前置」都不可信，拿它的定义去算材料缺口，
 * 会得到一个看起来合理、实际上毫无意义的结果，然后被展示给玩家。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：本枚举只是四个名字，检测逻辑（查快照、查隔离表、查 enabled）
 * 全在 {@link QueueContext} 的实现侧（那里可以碰 MC / AE2）。见 {@link QueueStatus} 类注释末段。</p>
 */
public enum NodeState {

    /**
     * 定义存在、未被隔离、未被禁用：可以继续做后续求值。
     *
     * <p>注意 {@code VALID} <b>只表示「这个节点本身站得住」</b>，
     * 不表示它能买 —— 前置、材料、所有者、{@code not} 条件都还没问。</p>
     */
    VALID,

    /**
     * 快照里根本没有这个 id（{@link QueueBlockReason.InvalidNode}）。
     *
     * <p>最容易被误当成「节点还没解锁」：其实它连定义都不存在，永远不可能满足。
     * 典型成因是队列项跨了数据包版本。</p>
     */
    ABSENT,

    /**
     * 定义在，但依赖链含错误，被加载器隔离（{@link QueueBlockReason.QuarantinedNode}）。
     *
     * <p>与 {@link #ABSENT} 分开：这里的修复动作在<b>别处</b>（那条被引用的错误前置），
     * 而不是在这个节点自己的定义上。合并显示成「节点不存在」会让玩家对着一个
     * 明明写在 JSON 里的 id 反复核对。</p>
     */
    QUARANTINED,

    /**
     * 定义合法且未隔离，但 {@code enabled = false}（{@link QueueBlockReason.DisabledNode}）。
     *
     * <p><b>禁用 ≠ 已完成</b>（{@code UpgradeNode} 类注释）：它参与拓扑、不参与购买与效果。
     * 所以队列不能把它当成「已经买过」而静默出队 —— 那样玩家永远看不到自己被什么挡住了。</p>
     */
    DISABLED
}
