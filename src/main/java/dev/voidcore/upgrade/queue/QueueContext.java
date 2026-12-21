package dev.voidcore.upgrade.queue;

import dev.voidcore.structure.FormationState;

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
 * → actualContactTooLow → missingMatterPort → canAffordNow → missingFor → autoCraftStructureState}。</p>
 * <p>只有资格检查通过且库存不足时才查询缺口与结构缓存。缺口查询需要展开成本表并逐项模拟抽取，
 * 结构缓存随后决定该缺料项是否进入合成规则。</p>
 *
 * <h2>{@code @Nullable} 的约定</h2>
 * <p>三个方法可能返回 {@code null}（{@link #firstUnmetPrerequisite}、{@link #activeCraft}、
 * {@link #autoCraftStructureState}）
 * 或接受 {@code null}（{@link QueueBlockReason.OwnerChanged} 的字段）。凡是可能为 {@code null}
 * 的返回值都标了 {@link Nullable}；其余方法返回值非 {@code null}，实现方<b>不得</b>返回 {@code null}
 * —— 一个 {@code null} 的 {@code List} 会让 {@code stream()} 在 tick 里抛 NPE，
 * 而那个 NPE 的堆栈指不到任何有用的地方。</p>
 */
public interface QueueContext {

    /** 中央球体的当前缓存事实，只有 FORMED 允许缺料合成，缺失事实同样等待。 */
    @Nullable
    FormationState autoCraftStructureState();

    /**
     * 此刻是否全局暂停，以及为什么。
     *
     * <p>它是整轮求值的<b>第一个问题</b>：返回非 {@link PauseCause#NONE} 时，
     * {@link QueuePlanner} 立刻整队返回 {@link QueueAction.Paused}，<b>不再问其它任何方法</b>。
     * 当前生产实现检查快照、网络与付款主体；中央球体事实由逐项缺料路径读取。</p>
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
     * 这个节点是否仅因<b>实际联系度</b>未达到时代三入口门槛而暂不可购买。
     *
     * <p>只描述 evaluator 的 {@code UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow}：
     * 节点为时代三入口且核心实际联系度不是有限值 {@code >= 1.0D}，而其它既有门禁
     * （存在/隔离/enabled/已购/时代/not/前置）都已通过。它是可自愈的等待条件
     * （联系度回升即恢复），不是永久阻塞；实现方应直接识别 evaluator 的原因，
     * 不要自己另写一套阈值比较，以免与规则层漂移。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 仅因时代三入口实际联系度门槛阻挡时为 {@code true}
     */
    boolean actualContactTooLow(String nodeId);

    /**
     * 这个节点是否<b>仅因缺物质转化端口</b>而无法研究。
     *
     * <p><b>为什么它不能复用 {@link #firstUnmetPrerequisite(String)}</b>：端口是<b>方块</b>，
     * 不是升级节点。把它伪装成「第一个未满足的前置」会让 {@link QueuePlanner} 产出
     * {@link QueueBlockReason.WaitingPrerequisite}，UI 于是显示「等前置 matter_conversion_port
     * （买下它就能推进）」—— 而那个「前置」在升级树里根本不存在、也永远买不到。
     * 缺端口必须由独立的 {@link QueueBlockReason.MissingMatterPort} 表达。</p>
     *
     * <p><b>语义边界（实现方必须遵守）</b>：只有当<b>升级 evaluator 本身允许购买</b>该节点
     * （即不存在 {@code EraLocked} / {@code NodeDisabled} / {@code GroupNotSatisfied} /
     * {@code not} 条件 / 已购 / 隔离 等真实阻塞），而端口研究门槛<b>单独</b>阻挡时才返回 {@code true}。
     * 若 evaluator 已因其它原因拒绝，必须返回 {@code false}，让那些原因各自走原有流程 ——
     * 绝不可把 {@code EraLocked} 等真实阻塞改报成「缺端口」。</p>
     *
     * <p><b>默认实现恒 {@code false}</b>：普通节点、以及零 MC 测试里的假上下文都不需要关心端口；
     * 只有生产实现（{@code CoreQueueContext}）覆写成查真实核心的端口门槛。</p>
     *
     * @param nodeId 节点 id，非 {@code null}
     * @return 仅当「本可购买、只因缺端口」时为 {@code true}
     */
    default boolean missingMatterPort(String nodeId) {
        return false;
    }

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
     * <p>返回具体物品的缺口。标签成本由支付计划汇总匹配物品的数量，
     * 并用一个有效成员表示剩余缺口。</p>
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
     * <b>下单口径</b>的缺口清单：决定「为哪一件材料向 AE2 下单、下多少」时用的那份数据。
     *
     * <h2>为什么它与 {@link #missingFor(String)} 是两份数据</h2>
     * <p>两者的口径本来就不同，混用会出现两种相反的错误（都已实测）：</p>
     * <ul>
     *   <li>{@code missingFor} 回答的是「这一项<b>买得起吗</b>」，它是
     *       「背包通道 / ME 通道各算一份，取总缺口更小的那条」——
     *       也就是<b>展示</b>用的数字（玩家看到「还差 4 个」时确实是差 4 个）；</li>
     *   <li>而合成单只能消耗 ME 网络里的材料，<b>背包里的东西不会被合成单用掉</b>。
     *       所以「需要 AE2 帮我造多少」必须<b>只算 ME 那一侧</b>。</li>
     * </ul>
     * <p>若拿展示口径去下单：按背包口径算出的数量会<b>多造</b>（背包里已有的那份也造一遍），
     * 而按展示口径算出的「缺口较小」又可能<b>漏掉 ME 侧真正缺的那件</b> ——
     * 表现就是「队列说缺材料，但永远不下合成单」。</p>
     *
     * <h2>默认实现：返回入参（兼容旧实现与测试）</h2>
     * <p>接口默认实现必须能让「只实现了老方法的上下文」继续编译并保持旧行为，
     * 所以它原样返回 {@code displayGaps}。生产实现（{@code CoreQueueContext}）
     * 覆写成「只算 ME 侧」的那份清单，见 {@code meShortfallsFor}。</p>
     *
     * <h2>为什么把「已有的显示缺口」传进来</h2>
     * <p>决策阶段的注释（{@link QueuePlanner} ③-5）坚持「决策必须基于求值时的同一份数据」。
     * 把求值阶段已经拿到的清单传进来，实现方就能在<b>不重新查询库存</b>的前提下
     * 决定要不要换口径 —— 需要重算的那一侧（ME）才去重算。这既保住了
     * 「同一次调用里只有一份输入」这条性质，也让默认实现可以零成本返回入参。</p>
     *
     * @param nodeId      节点 id
     * @param displayGaps 求值阶段得到的缺口（展示口径，非 {@code null}）
     * @return 下单口径的缺口；<b>不得</b>返回 {@code null}（没有缺口返回空列表）
     */
    default List<ItemRequirement> craftGapsFor(String nodeId, List<ItemRequirement> displayGaps) {
        return displayGaps;
    }

    /**
     * 这个缺口<b>此刻</b>是否值得再为它发一次合成计算（即不在失败退避中）。
     *
     * <h2>为什么它是「逐缺口」的</h2>
     * <p>退避是按「队列项 + 物品」记账的（{@code CraftRetryThrottle}）：某项缺铁锭失败
     * 进入退避，不该连带让同一项的另一件材料也等着。若把它做成整项一个布尔，
     * 「退避中的缺口」就会和「造不出来的缺口」混在一起，于是这一项被误判成
     * {@link QueueStatus#BLOCKED_RECIPE}（「缺配方」）—— 而玩家去样板终端里会找到样板，
     * 那句提示就成了纯粹的误导。</p>
     *
     * <h2>默认实现：恒 {@code true}</h2>
     * <p>没有退避概念的实现（测试里的假上下文、纯逻辑场景）不需要知道返回失败历史，
     * 默认「可以再试」正是它们想要的行为；生产实现覆写成查真实的退避表。</p>
     *
     * @param nodeId 节点 id
     * @param gap    待判断的缺口
     * @return {@code true} = 可以现在为它下单；{@code false} = 退避中，跳过它去看后面的缺口
     */
    default boolean craftRetryReady(String nodeId, ItemRequirement gap) {
        return true;
    }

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
     * {@link QueuePlanner} 在「没有任何 READY」的分支里不再产出 {@link QueueAction.Craft}。
     * 注意它<b>不会</b>让 planner 直接返回 {@link QueueAction.Wait} ——
     * 那会让「在等 CPU」与「缺口造不出来」在 UI 上变成同一件事。planner 仍会扫一遍缺口，
     * 把<b>确有可合成缺口</b>的那些项标成 {@link QueueStatus#WAITING_CPU}
     * （并把展示缺口原样保留），其余项保持各自的 BLOCKED_RECIPE / WAITING_PREREQUISITE。</p>
     *
     * <p><b>它排在 Execute 之后</b>：{@link QueueAction.Execute} 会扣 ME 材料，
     * 但它<b>不占</b> AE2 的合成 CPU，所以「没有空闲 CPU」不该拖住一次本来就能完成的购买。</p>
     *
     * <p><b>为什么它本身不是「每项的阻塞原因」</b>：它是全局闸门，对每一项都同样成立。
     * 把全局闸门无条件写成每项的状态，会让「所有项都 WAITING_CPU」这种明显错误的结论
     * 出现在 UI 上（例如一个前置都没满足的项，它等的是前置，不是 CPU）。
     * 所以只有「缺口可造、且只差一台 CPU」的项才带着这个状态。</p>
     *
     * @return 没有可用空闲 CPU 为 {@code true}
     */
    boolean cpuCoolingDown();
}
