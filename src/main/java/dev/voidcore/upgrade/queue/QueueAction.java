package dev.voidcore.upgrade.queue;

import java.util.List;

/**
 * 调度器这一轮<b>要求调用方去做的事</b>：可执行的动作集合。
 *
 * <h2>为什么是「返回动作」而不是「直接执行」</h2>
 * <p>{@link QueuePlanner} 是<b>纯函数</b>：给一份队列快照 + 一个上下文，算出一轮结论。
 * 它不扣料、不下单、不写 NBT。这条边界的价值在于<b>可测与可审</b>：</p>
 * <ul>
 *   <li>扣料和下合成单都要碰 AE2（{@code MEStorage#extract} / 合成 CPU 提交），
 *       那些东西没法在零 MC 的 test 源集里构造出来；一旦把执行混进判定，
 *       整个调度逻辑就永远只能靠「进游戏试」来验证（这正是 {@code build.gradle} 里
 *       两条 {@code unitTest} 失败记录留下的教训）；</li>
 *   <li>每轮只产出一个动作（见下），调用方执行完再问下一轮 —— 于是「这一轮发生了什么」在日志里
 *       是一行确定的事实，而不是一堆交错的副作用。</li>
 * </ul>
 *
 * <h2>每轮恰好一个动作</h2>
 * <p>{@link QueuePlanner.Plan#action()} 是非空单值，不是列表。这是刻意的：</p>
 * <ul>
 *   <li>「同一轮里先删两个、再执行一个」这种组合动作会让调用方必须在一次 tick 内做多件事，
 *       而任何一件事失败（网络半死不活）都会留下「删了但没执行」的中间态；</li>
 *   <li>每轮一个动作 + 20 tick 心跳（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §2），
 *       吞吐量完全够用（一次升级操作远慢于 1 秒），却把状态机压到最简；</li>
 *   <li>优先级也因此变得可穷尽：见 {@link QueuePlanner} 类注释的决策顺序。</li>
 * </ul>
 *
 * <h2>为什么 sealed</h2>
 * <p>调用方（服务端调度循环）必须对五种动作做<b>穷尽</b>处理：{@code Execute} 要正经扣料，
 * {@code Remove} 只动队列，{@code Wait}/{@code Paused} 什么都不做。用 sealed + 穷尽 {@code switch}
 * 可以让「将来新增一种动作」时<b>所有</b>调用点编译失败，而不是在某个 {@code default} 分支里
 * 被静默当成 {@code Wait} —— 一个「本来该扣料的新动作被执行成等待」的 bug 会悄无声息地
 * 卡住整个队列，且没有任何错误日志。</p>
 *
 * <h2>五种动作的语义边界</h2>
 * <table border="1">
 *   <caption>动作与副作用</caption>
 *   <tr><th>动作</th><th>调用方该做什么</th><th>不该做什么</th></tr>
 *   <tr><td>{@link Execute}</td><td>走既有购买路径（支付 + 应用效果），成功后该项出队</td>
 *       <td>不要在这里再判一遍前置/材料 —— 判定已在 planner 里做完</td></tr>
 *   <tr><td>{@link Craft}</td><td>为这个缺口向 AE2 提交一张合成单</td>
 *       <td>不要扣料、不要改变该项的队列位置</td></tr>
 *   <tr><td>{@link Remove}</td><td>把这些节点确认出队（已购买的那些）</td>
 *       <td>不要顺手清掉别的项</td></tr>
 *   <tr><td>{@link Wait}</td><td>什么都不做，等下一轮</td>
 *       <td>不要把它当成「队列已空」</td></tr>
 *   <tr><td>{@link Paused}</td><td>整队挂起，等恢复</td>
 *       <td>不要清空队列、不要重排（恢复后顺序与内容必须原样）</td></tr>
 * </table>
 *
 * <p><b>零 Minecraft 依赖</b>：见 {@link QueueStatus} 类注释末段。</p>
 */
public sealed interface QueueAction permits
        QueueAction.Execute, QueueAction.Craft, QueueAction.Remove,
        QueueAction.Wait, QueueAction.Paused {

    /**
     * 执行这一项的购买。
     *
     * <p>只在 {@link QueueStatus#READY} 时才可能被产出，且只针对<b>第一个</b> READY 项
     * （队列顺序即玩家意图顺序，调度器不重排）。</p>
     *
     * <p><b>为什么这里不复述成本</b>：成本是上下文（{@link QueueContext#canAffordNow(String)}）
     * 已经确认过的事实，而真正扣料要走既有的支付路径（{@code Payments} 那一套，
     * 它同时支持背包与 ME 网络、并且做了「不全额就不扣」的全量模拟）。
     * 在本 record 里再带一份成本清单，就会造出「planner 认为的成本」与
     * 「支付路径认为的成本」两份有可能不一致的真相 —— 而升级成本会因为标签展开而动态变化
     * （见 {@code UpgradeCost} 类注释），两份真相迟早不一致。</p>
     *
     * @param nodeId 要执行购买的节点 id
     */
    record Execute(String nodeId) implements QueueAction {
    }

    /**
     * 为某个缺口下 AE 合成单。
     *
     * <p><b>为什么带 {@link ItemRequirement} 而不是只带 itemId</b>：合成单必须知道数量，
     * 而数量正是「缺多少」，只有 planner 手里有（它刚拿过
     * {@link QueueContext#missingFor(String)} 的清单）。让调用方自己去查一遍，
     * 就多了一次可能与判定时不同的读取 —— 而两次读取之间库存可能已经变了。</p>
     *
     * <p><b>只有第一个可合成的缺口会被下单</b>：一张合成单已经占了活动槽
     * （{@link ActiveCraft} 唯一），同一轮里再下第二张就违反了「一台核心最多一单」。
     * 剩下的缺口等这张单结算完之后，下一轮自然会被再次选中（队列不缓存结论）。</p>
     *
     * <p><b>本动作不改变该项的状态</b>：它仍然是 {@link QueueStatus#BLOCKED_MATERIALS} ——
     * 因为缺口还在（材料还没到手，只是正在造）。把它标成 {@code CRAFTING} 是错的：
     * {@code CRAFTING} 属于那唯一一个 {@link ActiveCraft}，而本动作只是「请求下单」，
     * 单子成没成、CPU 收没收，是调用方执行完之后才知道的事。</p>
     *
     * @param nodeId 这个缺口属于哪个队列项（用来在 UI 上把「正在造什么」挂回那一行）
     * @param gap    要造的物品与数量
     */
    record Craft(String nodeId, ItemRequirement gap) implements QueueAction {
    }

    /**
     * 把若干已购买的项移出队列。
     *
     * <p><b>为什么是批量而不是单个</b>：一次求值可能扫出好几个「已购买」的项
     * （上一轮下了单、这一轮材料到齐，中间玩家又用面板手动买了一个），
     * 让调用方对每一项各删一次会把「一次清理」拆成 N 次状态变更，中间任一次失败就留下半清理状态。
     * 批量给出、一次执行，是这里唯一原子性可控的形状。</p>
     *
     * <p><b>顺序有意义</b>：列表保持 {@code sequence} 升序（即队列原序），
     * 这样调用方的删除日志与玩家看到的面板顺序一致，排查时不需要在脑内重排。</p>
     *
     * @param nodeIds 要移出的节点 id（不可变副本，保持队列原序）
     */
    record Remove(List<String> nodeIds) implements QueueAction {

        /**
         * 不可变拷贝。
         *
         * <p>{@code null} 视作空列表：一个「删 0 个」的 {@code Remove} 语义上等于 {@code Wait}，
         * 但它在类型上不应存在（{@link QueuePlanner} 只在 {@code toRemove} 非空时才产出它）。
         * 与其抛异常崩在 tick 里，不如规范化成空 —— 调用方对空列表的处理是「什么都不做」，
         * 结果与 {@code Wait} 等价，安全。</p>
         */
        public Remove {
            nodeIds = nodeIds == null ? List.of() : List.copyOf(nodeIds);
        }
    }

    /**
     * 什么都不做，等下一轮。
     *
     * <p>它的出现有三种含义，但对调用方是同一件事：</p>
     * <ul>
     *   <li><b>有活动任务</b>（{@link ActiveCraft} 非空，含 {@code CANCEL_REQUESTED}）：
     *       占着槽，不能下单；</li>
     *   <li><b>CPU 冷却中</b>（{@link QueueContext#cpuCoolingDown()}）：全局闸门关着；</li>
     *   <li><b>没有任何 READY、也没有任何一个可合成的缺口</b>：全在等材料/前置/人工干预。</li>
     * </ul>
     *
     * <p><b>不要把它读成「队列已空」</b>：队列可能满着，只是暂时谁也动不了。
     * 要判空请用 {@link UpgradeQueue#isEmpty()}。</p>
     */
    record Wait() implements QueueAction {
    }

    /**
     * 整队暂停。
     *
     * <p>只在 {@link QueueContext#globalPause()} 返回非 {@link PauseCause#NONE} 时产出，
     * 且此时 {@link QueuePlanner.Plan#toRemove()} 一定是空列表 —— 暂停期间<b>不做任何清理</b>：
     * 「已购买但还没出队」的项也留在原地，等恢复后的第一轮再统一处理。</p>
     *
     * <p>这条「暂停不清理」的规则看似可以放宽（清理是本地操作、与网络无关），
     * 但它会让「暂停 - 恢复」前后的队列内容发生变化，而 {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §7
     * 明确要求「恢复后订单不清空」。更实际的理由：暂停常常正是因为<b>读不到权威数据</b>
     * （快照未就绪），此时的「已购买」结论本身不可信 —— 拿一个不可信的结论去删队列，
     * 会让玩家恢复之后发现自己的任务不见了。</p>
     *
     * @param cause 具体暂停原因（用于 UI 文案，必须与上下文的返回值一致）
     */
    record Paused(PauseCause cause) implements QueueAction {
    }
}
