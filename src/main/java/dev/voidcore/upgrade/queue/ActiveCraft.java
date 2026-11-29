package dev.voidcore.upgrade.queue;

/**
 * 那<b>唯一</b>一单已经提交给 AE2、正在进行中的合成任务。
 *
 * <h2>为什么全局只能有一个</h2>
 * <p>依据是 {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §5.4 的第一版并发策略（裁决第 10 条）：
 * 「一台核心<b>最多一个</b>本队列发起的活动合成」。这不是为了少写代码，而是为了让状态机可证明：</p>
 * <ul>
 *   <li><b>活动槽最多一个非空</b> → 「谁占着 CPU」不需要额外的仲裁表，
 *       也不存在「两个任务都以为自己拿到了 CPU」这种只有在并发下才暴露的 bug；</li>
 *   <li><b>扣料 / 退款 / 取消的账目天然串行</b> → 不会出现两单同时退款、材料记账互相覆盖
 *       （那是最难查的一类：材料凭空多出/消失，且随机复现）；</li>
 *   <li><b>存档状态机简单</b> → NBT 里只需要一个「活动任务」槽，读档时不存在
 *       「多个半完成的任务如何恢复顺序」这个问题。</li>
 * </ul>
 * <p>要并行，那是后续的调度能力扩展（需要订单簿 + 每单独立的退款闸门），
 * 不是第一版该顺手打开的开关。</p>
 *
 * <h2>{@code cancelRequested}：取消的<b>两段式</b>语义（本项目最容易做错的地方）</h2>
 * <p>{@code true} 表示「<b>已发出</b>取消，但<b>尚未收到</b>权威回调」。它<b>不是</b>
 * 「已经取消完了」，两者差着整整一个回调的时序：</p>
 * <pre>
 * 玩家点取消
 *    ↓  ← 此刻起 cancelRequested = true，本项仍占活动槽
 * 向 AE2 发出取消请求（可能失败、可能任务刚好完成、可能材料正在退回）
 *    ↓
 * 收到权威回调 → 退款结算完成 → 才允许清空 ActiveCraft
 * </pre>
 *
 * <p><b>铁律</b>（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §5.3 退款闸门）：在 {@code cancelRequested} 为
 * {@code true} 期间，<b>绝不允许</b>提交下一单。理由不是保守，而是账目：</p>
 * <ul>
 *   <li>点取消的那一瞬间，物品<b>可能还在 CPU 里</b> —— 它没回到库存，所以不能算「可用」；</li>
 *   <li>也可能<b>正在退回的路上</b> —— 算可用会让下一单去消费还没落地的材料，最后一单必然失败；</li>
 *   <li>还可能<b>取消失败</b>（任务已经完成、CPU 已被拆）—— 此时材料其实已经花掉了，
 *       提前放行等于让系统凭空多算一份库存，最终表现为「玩家白得一次升级」。</li>
 * </ul>
 * <p>三种情况下唯一安全的做法都一样：等回调把本对象清掉，然后下一轮<b>重新求值</b>
 * （不是「恢复上一轮的结论」—— 队列从不缓存结论，见 {@link QueueStatus} 类注释末段）。</p>
 *
 * <p>因此对调度器而言，{@code cancelRequested} 只改变<b>状态标签</b>
 * （{@link QueueStatus#CANCEL_REQUESTED} vs {@link QueueStatus#CRAFTING}），
 * <b>不改变</b>「活动槽被占用」这个事实 —— 两者在 {@link QueuePlanner} 里都导致
 * {@link QueueAction.Wait}，不会有任何一项被放行。</p>
 *
 * <h2>为什么它不在 {@link QueueEntry} 里</h2>
 * <p>因为它的存在与否取决于 <b>AE2 那边的事实</b>，而不是玩家的计划。
 * {@link QueueEntry} 是「玩家想要什么」（持久、稀疏、可跨数据包版本），
 * {@code ActiveCraft} 是「系统此刻正在做什么」（瞬时、最多一个、必须与 AE2 的真实状态一致）。
 * 把它塞进队列项，就会出现「存档里有一项说自己在合成，但 AE2 那边什么都没有」的僵尸任务 ——
 * 而这正是本项目在别处反复踩过的「两份真相」。</p>
 *
 * <h2>为什么 {@code amount} 是 {@code long}</h2>
 * <p>与 {@link ItemRequirement#amount()} 同口径（AE2 的 {@code MEStorage} 用 {@code long}），
 * 也与「下合成单时请求多少」直接对应。用 {@code int} 会在一次补大量材料的单子上溢出成负数，
 * 而负数的合成请求在各层的表现都不同（有的当成 0、有的抛异常）。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只有两个字符串、一个 {@code long}、一个 {@code boolean}。
 * 真正的 AE2 任务句柄（{@code IAEItemStack} / CPU 引用等）留在 {@link QueueContext} 的实现侧 ——
 * 内核只需要知道「有一单在跑、跑的是哪个节点的什么物品、取消发没发出去」。</p>
 *
 * @param nodeId          这一单是为哪个队列项发起的（用来把活动槽对回队列里的那一行）
 * @param itemId          正在合成的物品 id（人类可读 + 日志用；调度决策不依赖它）
 * @param amount          合成数量（AE2 口径，{@code long}）
 * @param cancelRequested 是否已发出取消但尚未收到权威回调；为 {@code true} 时本项
 *                        仍占活动槽，且<b>绝不允许</b>提交下一单
 */
public record ActiveCraft(String nodeId, String itemId, long amount, boolean cancelRequested) {
}
