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
 * <p>所以本枚举刻意比 AE2 多一个 {@link #UNKNOWN}：把「我方不知道这单怎么了」
 * 当成一个<b>正常且必须显式处理</b>的状态，而不是猜成 done 或 canceled。
 * 有它才可能写出「宁可多等一轮，也不误判完成」的调度。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：本包（{@code upgrade.queue.craft}）与
 * {@code upgrade.queue} 一样必须能进 {@code test} 源集，所以这里不出现任何 AE2 / MC 类型。
 * AE2 侧的状态判断在 {@code CoreCraftingRequester} 里做，本包只接收<b>已翻译好</b>的结论。</p>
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
     * AE2 权威确认任务已完成（{@code isDone() == true}）。
     *
     * <p><b>注意</b>：这<b>不</b>代表产物已经安全进网。AE2 的
     * {@code CraftingCpuLogic#pushItems} 会忽略 {@code insertCraftedItems} 返回的剩余量，
     * 直接 {@code finishJob(true)}（源码注释自认「the job can be marked as finished even if
     * some items were not actually inserted」）。所以「完成」只是说 AE2 认为它完了，
     * 产物是否到手要以我们的 {@link CraftTicketRegistry} 记录的插入量为准。</p>
     */
    DONE,

    /**
     * AE2 权威确认任务已取消（{@code isCanceled() == true}）。
     *
     * <p>取消后中间产物会由 CPU 的 {@code storeItems()} 在稍后的 tick 里 dump 回网络，
     * <b>不是</b> 在 cancel() 那一刻完成。所以看到本状态也<b>不能</b>立即认为材料已退回 ——
     * 这正是「取消要两段式」的根源。</p>
     */
    CANCELED,

    /**
     * 状态不可信：link 存在，但 AE2 那边既没说完成也没说取消，
     * 而它又不在 nexus 上（可能任务已经随网格拆除而丢失）。
     *
     * <p>这是「恢复出来的 link 是孤儿」的落点。处理它的方式是<b>等</b>：
     * 既不当作完成（那会跳过一单本该做的升级），也不当作失败（那会重复下单一堆料）。
     * AE2 的 nexus 清理逻辑（{@code CraftingLinkNexus#isDead}）约 61 tick 后会强制
     * cancel 并回调一次，届时真正的结论会到达。</p>
     *
     * <p><b>⚠ 它必须算「活跃」（{@link #isActive()} 返回 {@code true}）</b> ——
     * 这一点被实现踩过：最初 {@code isActive()} 只认 SUBMITTED / CANCEL_REQUESTED，
     * 而 {@code CraftTicketRegistry#restore} 会把状态一律强制成本枚举值，
     * 于是「恢复一张还在跑的普通单」之后 {@code occupiesSlot()} 为 {@code false}、
     * 活动槽看起来是空的，调度器立刻又提交一张 —— <b>正是恢复机制本来要防的重复提交</b>。
     * 现在把「不确定」归入活跃侧：代价是可能多等一会儿，换的是绝不重复下单。
     * 这个取舍与本项目其他地方的一致原则相同：宁可保守等待，不可误判放行。</p>
     */
    UNKNOWN;

    /**
     * 这一状态是否仍然占用活动槽（即「还没结束」）。
     *
     * <p>只有两种终局状态（{@link #DONE} / {@link #CANCELED}）不算活跃；
     * {@link #UNKNOWN} 算活跃，理由见该枚举值的注释。</p>
     */
    public boolean isActive() {
        return this == SUBMITTED || this == CANCEL_REQUESTED || this == UNKNOWN;
    }

    /** 这一状态是否已有 AE2 的权威终局结论。 */
    public boolean isTerminal() {
        return this == DONE || this == CANCELED;
    }
}
