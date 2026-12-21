package dev.voidcore.upgrade.queue;

/**
 * 自动升级队列中<b>单个队列项</b>的求值状态。
 *
 * <h2>为什么需要这个枚举（而不是一个 boolean「能不能跑」）</h2>
 * <p>队列的价值不在「跑不跑」，而在「<b>为什么</b>没跑」。{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §4 的核心结论是：
 * 「缺材料」与「缺配方」对玩家意味着完全不同的下一步动作 —— 前者等一等、补点货就行，后者再补一百个也没用，
 * 必须去查样板/数据包。若两者都压成一个 {@code blocked = true}，UI 只能显示「A 卡住了」，
 * 玩家既不知道能不能等，也不知道该改什么。</p>
 *
 * <p>所以状态是<b>分类</b>，不是布尔。每一个枚举值对应一种「玩家该怎么做」，
 * 而具体到「缺哪几样、差多少个」由 {@link QueueBlockReason} 承载 —— 状态管粗分类、原因管细节，
 * 两者分工与 {@code UpgradePurchaseGate.Reject} / {@code UpgradeUnlockEvaluator.BlockReason} 的关系一致。</p>
 *
 * <h2>没有 {@code COMPLETED}（刻意的缺席）</h2>
 * <p>队列是<b>待办清单</b>，不是历史记录：一个节点买成之后，它在这一轮的下一次求值里就会被
 * {@link QueuePlanner} 移出队列（见 {@code plan} 的第②步 a 分支），并且<b>永远不会再以 {@code COMPLETED}
 * 的身份留在队列里</b>。既然「已完成」这个状态在队列的生命周期里不存在，给它留一个枚举值就只是
 * 诱导后来者去写一个永远不会被执行到的 switch 分支 —— 更糟的是，一旦有人真去写它，
 * 就会顺手给队列加上「保留已完成项」的行为，而这直接违背「队列 = 待办清单」的定位：
 * 队列会长成一串历史日志，玩家每次打开面板都要从一堆绿勾里找自己还没做的那几个。</p>
 *
 * <p>因此「买成」的唯一可见证据是<b>该项从队列里消失</b>，以及上游那颗升级树的进度变化。
 * 若将来确实需要「最近完成了什么」的提示，正确位置是独立的通知/日志，而不是本枚举。</p>
 *
 * <h2>{@link #CRAFTING} 与 {@link #CANCEL_REQUESTED} 的全局唯一性</h2>
 * <p>这两个状态<b>只可能出现在那唯一一个</b> {@link ActiveCraft} 上。依据是
 * {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §5.4 的第一版并发策略：「一台核心最多一个本队列发起的活动合成」。
 * 这不是实现偷懒，而是为了让存档状态机可证明：</p>
 * <ul>
 *   <li>活动槽最多一个非空 → 「谁占着 CPU」不需要额外的仲裁表；</li>
 *   <li>扣料/退款/取消的账目天然串行 → 不会出现「两单同时退款、材料记账互相覆盖」；</li>
 *   <li>因此 {@code CRAFTING} 这一状态的实例数上限是 1，UI 可以直接用「有没有活动项」决定
 *       要不要显示进度条，而不用去数。</li>
 * </ul>
 * <p>推论（实现时必须遵守）：{@link QueuePlanner} 在活动槽非空时<b>绝不允许</b>再产出任何
 * {@link QueueAction.Craft} / {@link QueueAction.Execute}；活动槽里哪怕已经是
 * {@code CANCEL_REQUESTED}（已发取消、未收回调），也仍然占着槽位 —— 见 {@link ActiveCraft}。</p>
 *
 * <h2>本枚举不落盘</h2>
 * <p>状态是<b>每轮重新推导</b>的派生值（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2.1「不维护冻结集合」），
 * 不写进 NBT、不做版本迁移。存档里只存「玩家想要什么」（{@link QueueEntry}）与
 * 「已经提交给 AE2 的那一单」（{@link ActiveCraft}）；「此刻为什么没跑」随时可以重算，
 * 存下来反而会与真实情况脱节 —— 这正是被否决的「冻结集合」方案的病根。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：本包（{@code dev.voidcore.upgrade.queue}）刻意只用 {@code java.*} 与
 * {@code org.jetbrains.annotations.*}，因为项目的 test 源集是<b>零 MC 依赖</b>的（见 {@code build.gradle}
 * 里关于 {@code unitTest} 的两条失败记录）。调度内核要能被 JUnit 直接跑到，就不能在任何一行上
 * 碰 {@code net.minecraft.*} / {@code appeng.*} —— 那些东西全部压在 {@link QueueContext} 的实现侧。</p>
 */
public enum QueueStatus {

    /**
     * 全部检查通过，<b>此刻</b>可以执行。
     *
     * <p>{@link QueuePlanner} 挑选「下一个动作」时只看这个状态，且只看<b>第一个</b>命中的项
     * （队列顺序即玩家意图顺序，见 {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2.2「顺延」）。</p>
     *
     * <p><b>注意</b>：本状态在 {@link QueuePlanner.Plan#outcomes()} 里有一种特殊情况 ——
     * 已购买、正在等待出队的项也会被填成 {@code READY}（因为「它没有阻塞原因」这句话本身是成立的）。
     * 这种「占位 READY」<b>不参与</b>动作决策，靠 {@link QueuePlanner.Plan#toRemove()} 排除。
     * 调用方若要渲染，请以 {@code toRemove} 为准，不要见 READY 就当可执行。</p>
     */
    READY,

    /**
     * 材料不足（AE 网络 + 玩家可支配库存的模拟抽取结果不够）。
     *
     * <p>会自愈：库存一变（补料、别的机器吐出材料）下一轮就可能是 {@link #READY}，
     * 所以它值得每轮重查。{@link QueueBlockReason.MissingMaterials} 带着完整缺口清单，
     * 而调度器会尝试<b>为缺口下 AE 合成单</b>（{@link QueueAction.Craft}）——
     * 「等材料」与「造材料」是同一件事的两条出路。</p>
     */
    BLOCKED_MATERIALS,

    /**
     * 缺配方/样板：材料不到位，而且<b>造也造不出来</b>。
     *
     * <p>与 {@link #BLOCKED_MATERIALS} 的本质区别（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §4.1）：
     * 本状态<b>不会因为材料到齐而自愈</b>，重试只是浪费；玩家必须去装数据包/改样板/换路线。
     * 因此它属于「需要人工干预」，而不是「等一等就好」。</p>
     *
     * <p><b>谁产生它</b>：求值阶段（{@link QueuePlanner} 第②步）永远不产生本状态 ——
     * 那时只问「库存够不够」。本状态是<b>决策阶段</b>（第③步）的产物：当调度器准备为某项的缺口
     * 下合成单时，发现缺口里连一个可合成的都没有，才把该项的结论改写成本状态。
     * 这是刻意的「先问库存、再问产能」两段式 —— 只问一次的话，就必须在求值阶段同时知道
     * 「配方库长什么样」，那会把 AE 的样板细节泄漏进一个本该纯函数的判定里。</p>
     *
     * <p><b>只影响该项，不牵连整单</b>：一个缺口不可合成不等于整项无解（{@code MissingMaterials}
     * 里可能还有别的可合成缺口），所以本状态只在「<b>全部</b>缺口都不可合成」时才改写；
     * 详见 {@link QueuePlanner} 类注释。</p>
     */
    BLOCKED_RECIPE,

    /**
     * 前置升级条件未满足（{@code all} 组差项、或 {@code any} 组一个都没满足）。
     *
     * <p>会自愈：前置被买下的下一轮自然变成可执行。这也是「不维护冻结集合」最直接的收益 ——
     * 不需要谁去「解冻 B」，B 每轮自己会看。</p>
     *
     * <p><b>本状态不会传染</b>：只看该节点自身的前置组，绝不因为「上游 A 被阻塞」就把下游 B 也标成
     * 等待。若 B 的 {@code any} 组里有别的已满足分支，B 就该是 {@link #READY}。
     * 这条规则是 {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §3.3 的全部要点。</p>
     */
    WAITING_PREREQUISITE,

    /**
     * 没有空闲的合成 CPU —— 这一项<b>有可合成的缺口</b>，但此刻没有 CPU 能接单。
     *
     * <h2>它为什么在阶段 3 才真正被产生</h2>
     * <p>阶段 1/2A 时 {@link QueueAction.Craft} 不会真的发起合成，所以「CPU 忙不忙」
     * 对调度器没有决策价值，{@link QueueContext#cpuCoolingDown()} 的判定在
     * {@link QueuePlanner} 里直接产出 {@link QueueAction.Wait}，本状态从不出现。
     * 阶段 3 开放真实提交之后，「有没有一台能被自动选中的空闲 CPU」变成一个
     * 必须回答的问题（{@code CoreQueueContext#cpuCoolingDown} 已实现真实的 CPU 扫描），
     * 于是它可以如实标在<b>具体那一项</b>上。</p>
     *
     * <h2>为什么标在项上不再是「明显错误」</h2>
     * <p>{@link QueueContext#cpuCoolingDown()} 本身是全局的，把它直接写成「每一项都 WAITING_CPU」
     * 才是错的。这里只在<b>确有可合成缺口</b>的那些项上写：它们正在等的<b>确实就是 CPU</b> ——
     * 缺口找得到、样板也在，唯一缺的是一台空闲 CPU。而「缺口造不出来」的项仍然会被
     * 改写成 {@link #BLOCKED_RECIPE}、「前置没满足」的项仍然是
     * {@link #WAITING_PREREQUISITE}，各自保留自己的真实处境。</p>
     *
     * <h2>它不携带新的原因类型</h2>
     * <p>reason 仍然是 {@link QueueBlockReason.MissingMaterials}（<b>展示口径</b>的缺口），
     * 因为「缺哪些材料」这件事没有因为等 CPU 而改变。UI 因此能同时显示
     * 「在等 CPU」和玩家真正缺什么。刻意不新增 {@code QueueBlockReason} 子类型：
     * 那会让 {@code sealed} 接口的每个穷尽 {@code switch}（命令、线格式映射）都要改一遍，
     * 而它承载的信息与 MissingMaterials 完全相同。</p>
     */
    WAITING_CPU,

    /**
     * 已提交给 AE2，正在合成，占用那唯一的活动槽。
     *
     * <p><b>唯一性</b>：全局至多一个队列项处于本状态（见类注释）。它由 {@link ActiveCraft#cancelRequested()}
     * 为 {@code false} 表示。</p>
     *
     * <p><b>优先级</b>：本状态由<b>外部事实</b>决定（AE2 那边确实有一单在跑），
     * 因此在 {@link QueuePlanner} 的求值顺序里排在所有普通推导<b>之前</b>：
     * 不能因为「前置条件刚被数据包改掉了」就把一个正在跑的任务重算成
     * {@link #WAITING_PREREQUISITE}，那会让调度器以为活动槽是空的。见 {@link ActiveCraft}。</p>
     */
    CRAFTING,

    /**
     * 已发出取消请求，但<b>尚未收到权威回调</b>（AE2 那边的取消/退款还没结算完）。
     *
     * <p>它仍然占用活动槽。{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §5.3 的退款闸门是一条硬规则：
     * 退款未确认前，材料不得重新计入可用库存、不允许别的任务消费同一份材料、<b>不允许发起新的合成</b>。
     * 因此本状态等价于 {@link #CRAFTING} 的「不可再下单」变体，只在 UI 文案上区分为「取消中…」。</p>
     *
     * <p><b>为什么不能提前把材料算回来</b>：点取消的那一瞬间物品可能还在 CPU 里、也可能正在退回的路上，
     * 甚至可能取消失败（任务已经完成）。任何一种情况下去动账目，都会出现「玩家白得材料」或「材料凭空消失」。
     * 唯一安全的做法是等回调把 {@link ActiveCraft} 清掉，然后下一轮重新求值。</p>
     */
    CANCEL_REQUESTED,

    /**
     * 永久不可满足，或节点本身在地图上/数据上已经站不住了（需人工干预）。
     *
     * <p>它覆盖四种<b>必须分开报告</b>的细节（见 {@link QueueBlockReason} 的类注释）：
     * 节点定义缺失（{@link QueueBlockReason.InvalidNode}）、被隔离
     * （{@link QueueBlockReason.QuarantinedNode}）、被禁用（{@link QueueBlockReason.DisabledNode}）、
     * {@code not} 排除条件成立（{@link QueueBlockReason.UnreachableNotCondition}），
     * 以及核心换主人的情形（{@link QueueBlockReason.OwnerChanged}）。</p>
     *
     * <p>「永久」是就<b>本轮调度逻辑</b>而言的：本状态不再尝试下合成单、不再每 tick 重试。
     * 但这不等于要把它从队列里删掉 —— 队列是玩家的计划表，擅自删除等于替玩家做决定
     * （{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §6.3）。正确的落点是：留着、标红、说清原因，
     * 让玩家自己决定是改配置还是取消。</p>
     */
    UNREACHABLE,

    /**
     * 整队暂停：ME 网络或付款主体不可用 / 数据包快照还没加载。
     *
     * <p>本状态<b>只可能因为全局暂停</b>而产生，且一定作用于<b>全部</b>队列项（不是某些项）。
     * 它是 {@link QueuePlanner} 第①步的唯一产物。</p>
     *
     * <p>暂停时队列<b>不清空、不重排、不做任何支付</b> —— 恢复之后玩家看到的还是原来那张表。
     * 具体是哪种原因由 {@link QueueBlockReason.GlobalPause#cause()} 给出，
     * 而「网络断开」与「快照没加载完」必须分开显示（见 {@link PauseCause}）。</p>
     */
    PAUSED_GLOBAL,

    /** 缺料且中央球体尚未成型，保留缺口并等待下一轮重新求值。 */
    WAITING_STRUCTURE
}
