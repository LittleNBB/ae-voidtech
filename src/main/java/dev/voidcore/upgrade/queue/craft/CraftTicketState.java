package dev.voidcore.upgrade.queue.craft;

/**
 * 一张合成单（{@code ICraftingLink}）在本项目视角下的生命周期状态。
 *
 * <h2>为什么需要一个「本项目自己的」状态，而不是直接用 AE2 的 isDone/isCanceled</h2>
 * <p>AE2 的 {@code ICraftingLink} 只有两个布尔（{@code isDone()} / {@code isCanceled()}），
 * 而这两个值在恢复场景下<b>不可靠</b>：{@code CraftingLink#writeToNBT} 写的是
 * <b>保存那一瞬间</b>的快照值，且它挂接的 nexus（{@code tie}）<b>不持久化</b>。
 * 于是「区块卸载期间任务完成」这一种情况恢复回来会读到 {@code done == false}。</p>
 * <p>同时 {@code jobStateChange} 回调的送达语义也不好用：取消路径上它<b>可能被调用两次</b>
 * （{@code CraftingLinkNexus} 的 {@code req} 字段未被清空，第二次 cancel 会再次通知），
 * 而区块卸载 / 网格拆除时它<b>可能完全不送达</b>（{@code CraftingService#removeNode}
 * 只做 {@code setRequest(null)}，不回调）。</p>
 *
 * <h2>五个状态与「占不占槽」</h2>
 * <table border="1">
 *   <caption>状态 × 行为</caption>
 *   <tr><th>状态</th><th>占活动槽</th><th>队列能否继续</th><th>怎么离开</th></tr>
 *   <tr><td>{@link #SUBMITTED}</td><td>是</td><td>否</td><td>AE2 回调</td></tr>
 *   <tr><td>{@link #CANCEL_REQUESTED}</td><td>是</td><td>否</td><td>AE2 回调</td></tr>
 *   <tr><td>{@link #UNKNOWN}</td><td>是</td><td>否</td><td>诊断或 AE2 回调</td></tr>
 *   <tr><td>{@link #ORPHANED}</td><td>是</td><td>否</td><td><b>只有玩家人工确认</b></td></tr>
 *   <tr><td>{@link #DONE}</td><td>否</td><td>是</td><td>—（终局）</td></tr>
 *   <tr><td>{@link #CANCELED}</td><td>否</td><td>是</td><td>—（终局）</td></tr>
 * </table>
 *
 * <h2>核心原则：不确定时优先避免重复执行，而不是优先恢复吞吐</h2>
 * <p>整条队列串行策略的代价是「一项卡住，后面全等」。这个代价是<b>故意选的</b>：
 * 反过来（宁可放行、赌它没在跑）的失败方式是<b>重复扣料 / 重复合成</b>，
 * 那是玩家资产损失，无法事后修复。所以本枚举里除两个终局状态外，
 * <b>其余全部占槽</b>。</p>
 *
 * <h2>{@link #ORPHANED} 与 {@link #UNKNOWN} 的区别（这条是设计重点）</h2>
 * <p>{@code ORPHANED} <b>不是超时状态</b>。它只在<b>诊断前提全部满足之后</b>才可能进入：</p>
 * <ol>
 *   <li>网格可用（{@code grid != null}）；</li>
 *   <li>requester 服务已重新注册（网格回调确实跑过）；</li>
 *   <li>恢复流程确实执行完成（不是「还没轮到」）。</li>
 * </ol>
 * <p>三条有任何一条不满足，就只能停留在 {@link #UNKNOWN} —— 因为此时
 * 「恢复不了」的原因可能是网格还没连上、区块还没加载，而不是任务真的没了。
 * 在这种前提下判孤儿，等于把「还没轮到」误判成「已经丢了」。</p>
 * <p>前三条满足、且 link 仍无终局结论时，进入 {@code ORPHANED}。它是<b>隔离</b>，
 * 不是放弃：队列会停在原地并提示玩家，直到玩家用管理命令明确确认。
 * 系统<b>永不</b>自动离开这个状态。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：本包与 {@code upgrade.queue} 一样必须能进
 * {@code test} 源集，所以这里不出现任何 AE2 / MC 类型。</p>
 */
public enum CraftTicketState {

    /**
     * 已提交，AE2 那边认为它还活着（既非 done 也非 canceled）。
     *
     * <p>这是「有一单在跑」的唯一来源。调度器据此产出
     * {@code ActiveCraft(cancelRequested = false)}。</p>
     */
    SUBMITTED,

    /**
     * 已请求取消，但<b>尚未</b>收到权威的状态变更。
     *
     * <p>它与 {@link #SUBMITTED} 的差别只有一处：调度器会把它翻译成
     * {@code ActiveCraft(cancelRequested = true)}，从而让界面显示「取消中」。
     * 两者都<b>占用活动槽</b>，都阻止提交下一单 —— 这一条是
     * {@code AUTO_UPGRADE_QUEUE_DESIGN.md} §6.2 的铁律：发出 cancel() 不等于取消已完成。</p>
     */
    CANCEL_REQUESTED,

    /**
     * 状态不可信：link 存在，但 AE2 那边既没说完成也没说取消，
     * 且<b>诊断前提尚未满足</b>（网格不可用 / 服务未注册 / 恢复未执行）。
     *
     * <p>这是「恢复出来的 link 是孤儿」的落点。处理它的方式是<b>等</b>：
     * 既不当作完成（那会跳过一单本该做的升级），也不当作失败（那会重复下单一堆料）。</p>
     *
     * <p><b>⚠ 它必须算「活跃」（{@link #isActive()} 返回 {@code true}）</b> ——
     * 这一点被实现踩过：最初 {@code isActive()} 只认 SUBMITTED / CANCEL_REQUESTED，
     * 而 {@code CraftTicketRegistry#restore} 会把状态一律强制成本枚举值，
     * 于是「恢复一张还在跑的普通单」之后 {@code occupiesSlot()} 为 {@code false}、
     * 活动槽看起来是空的，调度器立刻又提交一张 —— <b>正是恢复机制本来要防的重复提交</b>。</p>
     */
    UNKNOWN,

    /**
     * 已隔离的孤儿单：诊断前提<b>全部满足</b>，但 AE2 仍无法给出终局结论。
     *
     * <p><b>它不是超时状态。</b>进入条件见类注释：网格可用 + 服务已注册 + 恢复已执行，
     * 三条缺一不可。所以它表达的是「我们确实查过了，查不到结论」，
     * 而不是「等太久了，大概没了吧」。</p>
     *
     * <p><b>系统永不自动离开本状态。</b>没有 tick 超时会解除它，也没有
     * 「重挂失败 N 次就放行」——那两条路径都会在玩家毫不知情的情况下放开活动槽，
     * 而 AE2 那边可能仍在跑同一单。唯一出口是玩家用
     * {@code /voidcore queue acknowledge-orphan} 明确确认（该操作会留下审计日志，
     * 且<b>不代表</b> AE2 已确认取消）。</p>
     *
     * <p>为什么宁可永久阻塞：留一张卡住的单，玩家看得见、能处理；
     * 而重复提交造成的重复扣料是不可逆的资产损失。</p>
     */
    ORPHANED,

    /**
     * AE2 权威确认任务已完成（{@code isDone() == true}）。
     *
     * <p><b>注意</b>：这<b>不</b>代表产物已经安全进网。AE2 的
     * {@code CraftingCpuLogic#pushItems} 会忽略 {@code insertCraftedItems} 返回的剩余量，
     * 直接 {@code finishJob(true)}（源码注释自认「the job can be marked as finished even if
     * some items were not actually inserted」）。所以「完成」只是说 AE2 认为它完了，
     * 产物是否到手要以 {@link CraftIngestBuffer} 的实际入账为准。</p>
     */
    DONE,

    /**
     * AE2 权威确认任务已取消（{@code isCanceled() == true}）。
     *
     * <p>取消后中间产物会由 CPU 的 {@code storeItems()} 在稍后的 tick 里 dump 回网络，
     * <b>不是</b> 在 cancel() 那一刻完成。所以看到本状态也<b>不能</b>立即认为材料已退回 ——
     * 这正是「取消要两段式」的根源。</p>
     */
    CANCELED;

    /**
     * 这一状态是否仍然占用活动槽（即「还没结束」）。
     *
     * <p>只有两种终局状态（{@link #DONE} / {@link #CANCELED}）不算活跃；
     * {@link #UNKNOWN} 与 {@link #ORPHANED} 都算 —— 理由分别是
     * 「恢复后不能重复提交」与「孤儿必须人工处理」，见各自注释。</p>
     *
     * <p><b>不变量：终局 &gt; cancelRequested。</b>
     * 一张点过取消的单在收到 DONE 之后，{@code cancelRequested} 仍为 {@code true}，
     * 但 {@link CraftTicket#occupiesSlot()} 会先判终局并让槽 ——
     * 历史取消请求不得覆盖已经收到的终局结果。</p>
     */
    public boolean isActive() {
        return this == SUBMITTED || this == CANCEL_REQUESTED
                || this == UNKNOWN || this == ORPHANED;
    }

    /** 这一状态是否已有 AE2 的权威终局结论。 */
    public boolean isTerminal() {
        return this == DONE || this == CANCELED;
    }

    /**
     * 这一状态是否允许被自动诊断改写。
     *
     * <p>终局不接受任何改写（乱序回调不能把已完成改成取消）；
     * {@link #ORPHANED} 也不接受自动改写 —— 它只能由玩家人工解除，
     * 否则「自动诊断」就成了绕过人工裁决的后门。</p>
     */
    public boolean acceptsAutoTransition() {
        return this == SUBMITTED || this == CANCEL_REQUESTED || this == UNKNOWN;
    }
}
