package dev.voidcore.upgrade.queue;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * 调度内核与游戏世界之间的<b>唯一</b>边界接口。
 *
 * <h2>为什么要有这个接口（而不是让 planner 直接去问 BlockEntity）</h2>
 * <p>{@link QueuePlanner} 需要知道很多东西：核心连没连网、节点定义在不在、玩家买过没有、
 * ME 库存够不够、合成 CPU 忙不忙。这些答案<b>全部</b>来自 AE2 与 Minecraft ——
 * 也就是全部都没法在纯 JUnit 里构造出来。</p>
 *
 * <p>项目的 test 源集是<b>零 MC 依赖</b>的（{@code build.gradle} 里记着两条失败的 {@code unitTest}
 * 尝试：FML 的测试类加载器与 Gradle 的 worker classloader 不共享，连原本能跑的纯函数测试都挂了）。
 * 于是只有两条路：要么调度逻辑永远靠「进游戏试」，要么把它与 MC 之间隔一层。
 * 本接口就是那一层 —— <b>内核只依赖它</b>，实现方随便碰 AE2/MC，测试里给它一个假实现即可。</p>
 *
 * <h2>边界划在哪里（这是设计的核心判断）</h2>
 * <p>接口方法<b>全部是「问一个已经算好的问题」</b>，没有一个是「给我一个 MC 对象让我自己算」。
 * 这条规则必须严格遵守，否则边界会漏：</p>
 * <ul>
 *   <li>✅ {@code canAffordNow(nodeId)} —— 实现方内部去查 ME 库存与背包，回答布尔；</li>
 *   <li>❌ {@code getStorageService()} 或 {@code getPlayer()} —— 一旦内核手里有 MC 对象，
 *       它就必然要 import MC 类型来调用，零 MC 依赖当场破功，测试也就再也跑不了。</li>
 * </ul>
 * <p>同理，物品用 {@link ItemRequirement}（字符串 id + 数量）表达，而不是 {@code ItemStack}。</p>
 *
 * <h2>只读：实现方<b>不得</b>在本接口的任何方法里产生副作用</h2>
 * <p>{@link QueuePlanner#plan} 可能在一次求值里对同一个节点问好几次（例如先问
 * {@code nodeStateOf} 再问 {@code missingFor}），并且<b>同一个上下文会被复用于整轮扫描</b>。
 * 若某个方法偷偷扣了料或提交了合成单，整轮结论就会自相矛盾（前半轮说够、后半轮说不够）。</p>
 * <p><b>支付、下单、写状态全部发生在调用方执行 {@link QueueAction} 的时候</b>，
 * 不在这里。这条分工与 {@code UpgradeUnlockEvaluator} 的「不检查资源」正好互补：
 * evaluator 不判资源（那是买不买得起的另一条路径），而上下文<b>只回答</b>资源问题、不动手。</p>
 *
 * <h2>调用顺序与成本</h2>
 * <p>planner 的求值顺序是固定的（见 {@link QueuePlanner} 类注释），且<b>命中即停</b>：
 * 一个被禁用/缺失/换主人的项，会<b>只</b>被问到前几个方法。所以实现方不必让每个方法都极快，
 * 但要知道：正常路径（{@code VALID} 节点）上会被问到的顺序是
 * {@code nodeStateOf → ownerChanged → permanentlyBlocked → firstUnmetPrerequisite
 * → canAffordNow → missingFor}。</p>
 * <p>{@code missingFor} 排在最后是刻意的：它是最贵的一次查询（要展开成本表、逐项模拟抽取），
 * 而只有「其它检查全过、但库存不够」这一种情况才真的需要它。</p>
 *
 * <h2>{@code @Nullable} 的约定</h2>
 * <p>两个方法可能返回 {@code null}（{@link #firstUnmetPrerequisite}、{@link #activeCraft}）
 * 或接受 {@code null}（{@link QueueBlockReason.OwnerChanged} 的字段）。凡是可能为 {@code null}
 * 的返回值都标了 {@link Nullable}；其余方法返回值非 {@code null}，实现方<b>不得</b>返回 {@code null}
 * —— 一个 {@code null} 的 {@code List} 会让 {@code stream()} 在 tick 里抛 NPE，
 * 而那个 NPE 的堆栈指不到任何有用的地方。</p>
 */
public interface QueueContext {

    /**
     * 此刻是否全局暂停，以及为什么。
     *
     * <p>它是整轮求值的<b>第一个问题</b>：返回非 {@link PauseCause#NONE} 时，
     * {@link QueuePlanner} 立刻整队返回 {@link QueueAction.Paused}，<b>不再问其它任何方法</b>。
     * 所以实现方可以在这里做相对重的检测（结构扫描等），不必担心每 tick 被问几十次。</p>
     *
     * <p><b>绝不要返回 {@code null}</b>：用 {@link PauseCause#NONE} 表示「没暂停」。</p>
     *
     * @return 暂停原因；{@link PauseCause#NONE} 表示可以正常推进
     */
    PauseCause globalPause();

    /**
     * 这个节点在<b>当前快照</b>里处于哪种存活形态。
     *
     * <p>四种返回值对应三种不同的修复动作（见 {@link NodeState}）。实现方应当如实回答，
     * <b>不要</b>在这里做任何「便利性修正」（例如把被禁用的当成 {@link NodeState#ABSENT}
     * 以便它走「节点不存在」的文案）—— 那会把 {@link NodeState} 这个枚举的意义抹平。</p>
     *
     * <p>唯一允许的宽容：快照还没加载完（数据包重载期间）时返回 {@link NodeState#ABSENT}，
     * <b>但前提是</b>{@link #globalPause()} 那一刻已经返回了 {@link PauseCause#SNAPSHOT_NOT_READY} ——
     * 因为暂停会让整轮提前返回，这个方法根本不会被问到。若两者不一致（暂停说没就绪、
     * 这里却返回 ABSENT），玩家会看到满屏「节点不存在」，而那只是重载的中间态。</p>
     *
     * @param nodeId 队列项里的节点 id，非 {@code null}
     * @return 节点形态，<b>不得</b>为 {@code null}
     */
    NodeState nodeStateOf(String nodeId);

    /**
     * 这个节点是否<b>已经买过</b>。
     *
     * <p>买过的项会被移出队列（{@link QueueAction.Remove}）—— 队列是待办清单，
     * 已购项在 {@link QueuePlanner} 那一轮就会进 {@link QueuePlanner.Plan#toRemove()}
     * （{@link QueueStatus} 没有 {@code COMPLETED} 的原因）。</p>
     *
     * <p><b>例外</b>：如果这个节点正是当前活动任务（{@link #activeCraft()} 的 nodeId 与它相同），
     * 那么「已购买」不会导致它被移除 —— 那说明这一单刚好已经结算完毕，
     * 而回调还没清掉活动槽。此时保留它、并按 {@link QueueStatus#CRAFTING} 求值，
     * 比立刻删掉更安全（删了之后回调到达时会找不到对应的队列项）。</p>
     *
     * <p>实现方：<b>不要</b>在这里顺手把「买了」记成「队列已清理」——
     * 清理是 planner 的产出，由调用方执行。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 已购买为 {@code true}
     */
    boolean isPurchased(String nodeId);

    /**
     * 核心的所有者是否<b>已经不是</b>入队时的那个了。
     *
     * <p>比较对象是 {@link QueueEntry#ownerAtEnqueue()}，<b>绝不是</b> {@link QueueEntry#addedBy()}
     * —— 有权限的玩家不等于所有者，用入队者去比会把合法任务误判成「换主人了」。
     * 完整例子见 {@link QueueEntry} 类注释的分工表。</p>
     *
     * <p>{@code ownerAtEnqueue} 为 {@code null}（入队时无主）时，实现方应当返回
     * {@code true}（视为已变更）：不为一个不知道是谁的人花料，是保守且正确的方向。</p>
     *
     * <p>本方法<b>只回答布尔</b>，不暴露所有者名 —— 内核不需要名字就能做决策，
     * 而暴露名字会诱使内核去拼文案（那是 UI 的事），也会让本接口在测试里更难造假实现。
     * 代价是 {@link QueueBlockReason.OwnerChanged} 的两个字段只能填 {@code null}，
     * 详见该 record 的注释。</p>
     *
     * @param entry 队列项（含两个 UUID 与 nodeId），非 {@code null}
     * @return 所有者已变更（或入队时无主）为 {@code true}
     */
    boolean ownerChanged(QueueEntry entry);

    /**
     * 这个节点是否因为 {@code not} 排除条件而<b>永久</b>不可满足。
     *
     * <p>「永久」是关键词：{@code not} 条件（如「拥有 A 则不能买 B」）不会因为材料到齐而自愈
     * （{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §3.4）。一旦成立，调度器就<b>不再重试</b>，
     * 该项转 {@link QueueStatus#UNREACHABLE}。</p>
     *
     * <p><b>不要</b>把「暂时不可满足」的情况塞进来（例如前置没满足、材料不够）：
     * 那些是可自愈的，混进来会让玩家对一堆本来会自己好的任务失去信心。
     * 判据很简单：<b>什么都不改变的情况下，等下去它会不会变好？</b>会 → 不是永久。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 永久不可满足为 {@code true}
     */
    boolean permanentlyBlocked(String nodeId);

    /**
     * 第一个未满足的前置节点 id；全部满足时返回 {@code null}。
     *
     * <p><b>语义边界（必须严格遵守）</b>：只看<b>该节点自身</b>的前置组
     * （{@code all} 里的每一项、{@code any} 里「是否至少有一个满足」、以及 {@code not}）。
     * <b>绝不</b>把「某个前置自己也被阻塞（缺材料/超时/换主人）」当成未满足。</p>
     *
     * <p>这不是宽松，而是 {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §3.3 的全部要点：</p>
     * <pre>
     * B 的前置 any = [ A, C ]
     * C 已满足            → B 的 any 已满足 → B 照常 READY
     * A 此时被阻塞        → 完全不影响 B（A 只是未满足的可选项之一）
     * </pre>
     * <p>若实现方在这里做成「沿图递归判断可达性」，那么「A 缺材料」会让 B 变成
     * {@link QueueStatus#WAITING_PREREQUISITE} —— 而 B 明明可以走 C 这条路。
     * 这就是被否决的「把阻塞传播给图后裔」，它会让整棵树在任意一个叶子缺料时全部停摆。</p>
     *
     * <p>返回<b>第一个</b>而不是全部：本接口的用途是「告诉玩家下一个缺谁」，
     * 列一长串既不影响调度决策（都是等），又会让 UI 塞满红字。
     * 需要完整清单的调试场景请另开接口，不要往这里加。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 第一个未满足的前置 id，或 {@code null} 表示前置全部满足
     */
    @Nullable
    String firstUnmetPrerequisite(String nodeId);

    /**
     * <b>此刻</b>能否付得起这个节点的全部成本（背包 + ME 库存的模拟抽取结果）。
     *
     * <p>这是「能不能立刻执行」的判据：返回 {@code true} 就是 {@link QueueStatus#READY}。
     * 模拟抽取必须是 {@code SIMULATE} 语义 —— 本方法<b>不得</b>真的扣料
     * （见类注释「只读」）。</p>
     *
     * <p><b>与 {@code UpgradeUnlockEvaluator} 的分工</b>：evaluator 明确<b>不检查资源</b>
     * （那是「买不买得起」之外的判定，写在 {@code docs/design/PREREQUISITE_MODEL.md} §5.2 的「核心独占」项里）。
     * 所以「前置齐不齐」与「材料够不够」是两次独立的询问，本方法只回答后者。</p>
     *
     * <p>实现方注意：不要用一次性缓存的库存快照来回答 —— 自动升级的核心价值就是
     * 「材料到了就自动跑」，用一个每 tick 至多刷新一次的缓存来判断足够性，
     * 会让材料到齐之后还要多等一轮，而那个延迟在 UI 上表现为「明明够了却不动」。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 此刻付得起为 {@code true}
     */
    boolean canAffordNow(String nodeId);

    /**
     * 这个节点<b>还差哪些材料</b>，各差多少。
     *
     * <p>只在 {@link #canAffordNow} 返回 {@code false} 之后才被问到（见类注释「调用顺序与成本」），
     * 所以实现方可以把它写成相对重的实现（展开成本表、逐项模拟抽取），不必担心热路径。</p>
     *
     * <p><b>返回的每一项都必须是「具体物品」而不是标签</b>：标签展开由
     * {@code UpgradeCost#items()} 完成，每个 tag 成员各占一项。队列不自己重新解释 tag ——
     * 理由见 {@link ItemRequirement} 类注释（tag 的绑定时机是个坑，且 AE2 的合成单
     * 必须落到具体物品上）。</p>
     *
     * <p><b>不要返回 {@code null}</b>：没有缺口就返回空列表。返回 {@code null} 会让
     * {@link QueuePlanner} 的决策阶段在 {@code stream()} 上抛 NPE，而那个 NPE 的堆栈
     * 指不到任何有用的地方。至于「有缺口却返回空列表」—— 那是实现方与
     * {@link #canAffordNow} 自相矛盾，会让该项显示成「材料不足」但没有细节，
     * 属于可以用断言在开发期抓到的错误（见 {@link QueueBlockReason.MissingMaterials}）。</p>
     *
     * <p>数量口径是 {@code long}（AE2 的 {@code MEStorage} 口径），见 {@link ItemRequirement}。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 缺口清单（可为空，但非 {@code null}）
     */
    List<ItemRequirement> missingFor(String nodeId);

    /**
     * 单个缺口物品能否通过 AE2 合成得到（即 ME 网络里存在可用的样板/配方）。
     *
     * <p>它把「缺材料」进一步分成两条出路（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §4.1）：</p>
     * <ul>
     *   <li>{@code true} → 值得为它下合成单（{@link QueueAction.Craft}），玩家等一等就有；</li>
     *   <li>{@code false} → 造也造不出来（{@link QueueStatus#BLOCKED_RECIPE}），
     *       重试只是浪费，必须人工去装样板/改路线。</li>
     * </ul>
     *
     * <p><b>注意参数是「一个缺口」而不是「一个节点」</b>：一个节点可能同时缺铁锭和某种
     * 不可合成的锭，此时仍然应该先造铁锭 —— 所以判据必须细到每一项。
     * 这也是 {@link QueueStatus#BLOCKED_RECIPE} 不因单个缺口判死整项的原因
     * （见 {@link QueuePlanner} 类注释）。</p>
     *
     * <p>实现方：本方法会被逐项调用（一趟 {@code stream}），所以不要在里面做
     * 全网络遍历；样板索引的查询本身是便宜的，只有「真的去试算一遍」才贵，
     * 而那属于提交之前的最后一步，不属于这里。</p>
     *
     * @param gap 待判断的缺口，非 {@code null}
     * @return 可以合成得到为 {@code true}
     */
    boolean canCraft(ItemRequirement gap);

    /**
     * 当前活动任务；没有在跑的单时返回 {@code null}。
     *
     * <p>全局至多一个（{@link ActiveCraft} 类注释）。返回值里
     * {@link ActiveCraft#cancelRequested()} 为 {@code true} 时，活动槽<b>仍然被占用</b> ——
     * 那是「取消中」，不是「已取消」。{@link QueuePlanner} 对两种情况的处理完全相同
     * （都是 {@link QueueAction.Wait}），只在状态标签上区分。</p>
     *
     * <p><b>实现方不要在这里清空已完成的单</b>：判定「这单算不算完」需要 AE2 的权威回调，
     * 而且清理活动槽属于副作用，不属于只读上下文。返回你看到的真实状态即可，
     * 哪怕它看起来「已经过期」—— planner 会按 {@link QueueStatus#CRAFTING} 保守处理。</p>
     *
     * @return 活动任务，或 {@code null}
     */
    @Nullable
    ActiveCraft activeCraft();

    /**
     * 合成 CPU 是否处于冷却/不可用状态（全局闸门）。
     *
     * <p>它是<b>全局</b>的，不是针对某个节点的：返回 {@code true} 时，
     * {@link QueuePlanner} 在「没有任何 READY」的分支里直接产出 {@link QueueAction.Wait}，
     * 连合成单都不下。</p>
     *
     * <p><b>为什么它不产生 {@link QueueStatus#WAITING_CPU}</b>：那个状态按
     * {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §4 是「某项在等 CPU」，而第一版并发策略是
     * 「一台核心最多一单」，CPU 忙不忙对调度器是一个全局闸门。把它写成每项的状态，
     * 会让 UI 出现「所有项都在等 CPU」这种明显错误（它们的等待原因各不相同）。</p>
     *
     * @return 冷却中为 {@code true}
     */
    boolean cpuCoolingDown();
}
