package dev.voidcore.upgrade.queue;

import dev.voidcore.structure.FormationState;

import java.util.List;

import org.jetbrains.annotations.Nullable;

/**
 * 队列项<b>为什么</b>没跑的<b>结构化</b>原因。
 *
 * <h2>为什么是 sealed interface 而不是一个 {@code String reason}</h2>
 * <p>调用方（面板、通知、日志）需要按原因<b>分类处理</b>：「材料不足」要显示缺口清单并允许一键下合成单，
 * 「节点被隔离」只该在调试里出现，而「核心换主人了」要在所有者切回来时自动消失。
 * 若原因是一个字符串，这些分支就退化成对文案做 {@code contains} 的脆弱判断 ——
 * 改一个字就静默失效，且永远不会有人发现。</p>
 *
 * <p>{@code sealed} 额外买到一件事：新增一种原因时，所有对它做穷尽 {@code switch} 的地方会
 * <b>编译失败</b>，而不是悄悄落进 {@code default} 分支里显示成「未知原因」。
 * 这与 {@code UpgradeUnlockEvaluator.BlockReason} 的取向完全一致 —— 两个类型解决的是同一个问题：
 * 「拒绝要能分类，因为每类对应不同的下一步」。</p>
 *
 * <h2>必须分开的六组（混用会让玩家查错地方）</h2>
 * <table border="1">
 *   <caption>看起来像、实际上是两件事的几组</caption>
 *   <tr><th>左</th><th>右</th><th>混用的后果</th></tr>
 *   <tr>
 *     <td>{@link InvalidNode} / {@link QuarantinedNode} / {@link DisabledNode}</td>
 *     <td>{@link MissingRecipe}</td>
 *     <td>玩家被误导去查 AE 样板</td>
 *   </tr>
 *   <tr>
 *     <td>{@link OwnerChanged}</td>
 *     <td>{@link UnreachableNotCondition}</td>
 *     <td>把「可自愈」显示成「永久不可能」</td>
 *   </tr>
 * </table>
 *
 * <h3>①「节点定义有问题」不是「AE 没有配方」</h3>
 * <p>前三者说的是<b>升级树这一侧</b>的事：id 在快照里查不到（拼错、数据包换了一版）、
 * 依赖链含错误所以被隔离、或者被人手写 {@code enabled = false} 关掉了。这三件事的正确修复动作是
 * <b>改数据包 / 改配置 / 重新加载</b>。</p>
 * <p>而 {@link MissingRecipe} 说的是<b>AE2 那一侧</b>的事：节点定义完全正常，材料也确实缺了，
 * 但 ME 网络里没有任何样板能造出这个缺口。正确修复动作是<b>往样板供应器里塞一个样板</b>。</p>
 * <p>把这两类合成一个「节点不可用」，玩家会打开 AE2 的样板终端找一个根本不存在的样板
 * —— 而问题其实在他的数据包 JSON 里。反过来更糟：明明只是没样板，却报「节点不存在」，
 * 玩家会去删数据、重装模组。</p>
 *
 * <h3>②「核心换主人了」不是「not 条件成立」</h3>
 * <p>{@link OwnerChanged} 是<b>暂时性</b>的：核心的所有者变成了别人，队列项不敢替你花料。
 * 一旦所有者切回入队时的那个玩家（换回来、或管理员改回去），它在下一轮就<b>自愈</b>成正常求值。
 * 它是「现在不行」，不是「永远不行」。</p>
 * <p>{@link UnreachableNotCondition} 是<b>永久性</b>的：{@code not} 排除条件已经成立
 * （{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §3.4）。它<b>不会因为材料到齐而自愈</b>，
 * 唯一出路是改数据包的节点定义。两者共用一个枚举值，等于把「等一会儿」和「永远别等」
 * 显示成同一句话 —— 玩家会对一个永远不可能的任务反复重试。</p>
 *
 * <h2>容器一律不可变</h2>
 * <p>本接口带容器的两个 record（{@link MissingMaterials}、{@link QueueAction.Remove}）
 * 都在紧凑构造器里做了 {@code List.copyOf}。原因不是洁癖：{@code Plan} 会被 UI 跨 tick 持有，
 * 调用方传进来的可变列表一旦被外部 {@code add}，同一份判定结果就会显示出两个不一致的内容。
 * 这与 {@code UpgradeUnlockEvaluator.UnlockResult} 的规范化理由相同。</p>
 *
 * <h2>零 Minecraft 依赖</h2>
 * <p>本接口及其全部嵌套 record 只碰 {@code String} / {@code long} / {@link List} / {@link PauseCause}。
 * 物品用 {@link ItemRequirement}（字符串 id）而不是 {@code ItemStack}，
 * 这样调度内核才能在零 MC 的 test 源集里被 JUnit 直接跑到（见 {@link QueueStatus} 类注释末段）。</p>
 */
public sealed interface QueueBlockReason permits
        QueueBlockReason.MissingMaterials, QueueBlockReason.StructureNotFormed, QueueBlockReason.MissingRecipe,
        QueueBlockReason.InvalidNode, QueueBlockReason.QuarantinedNode,
        QueueBlockReason.DisabledNode, QueueBlockReason.WaitingPrerequisite,
        QueueBlockReason.ActualContactTooLow,
        QueueBlockReason.MissingMatterPort,
        QueueBlockReason.UnreachableNotCondition, QueueBlockReason.OwnerChanged,
        QueueBlockReason.GlobalPause {

    /**
     * 材料不足：差哪些、各差多少个。
     *
     * <p>这是<b>唯一</b>会推动调度器下合成单的原因（{@link QueueAction.Craft}）——
     * 因为只有它带着可执行的缺口清单。别的「阻塞」是等（前置、CPU）或者放弃（不可达）。</p>
     *
     * <p>清单保留支付计划给出的展示顺序。</p>
     *
     * @param gaps 缺口清单（不可变副本）；空列表在语义上表示「没有缺口」，
     *             也就是不该出现本原因（调用方应视为编程错误，但不必抛异常）
     */
    record MissingMaterials(List<ItemRequirement> gaps) implements QueueBlockReason {

        /**
         * 规范化：{@code null} 视作无缺口、非 {@code null} 一律拷贝成不可变列表。
         *
         * <p>{@code null} 走「空」而不是抛 NPE：本 record 会被上下文实现方（{@link QueueContext#missingFor}）
         * 产出，而那里「查不到缺口」返回 {@code null} 是很自然的手滑；把它规范化成空列表
         * 只让该项显示成「材料不足但没细节」，而抛异常会让整个调度循环崩在 tick 里。</p>
         */
        public MissingMaterials {
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
        }
    }

    /** 中央球体等待期间保留展示缺口，缺失结构事实规范为检测中。 */
    record StructureNotFormed(List<ItemRequirement> gaps, FormationState state) implements QueueBlockReason {
        public StructureNotFormed {
            gaps = gaps == null ? List.of() : List.copyOf(gaps);
            state = state == null ? FormationState.CHECKING : state;
        }
    }

    /**
     * 缺配方：材料缺了，而且 ME 网络里<b>没有任何样板能造出</b>这个缺口。
     *
     * <p>与 {@link MissingMaterials} 的本质区别是<b>能否自愈</b>（见类注释 §①）。
     * 携带 {@code itemId} 而不是「第几个缺口」：玩家要拿这个 id 去样板终端里搜，
     * 下标对他毫无意义。</p>
     *
     * <p><b>为什么只带一个 id 而不是整个不可合成的子集</b>：本原因由 {@link QueuePlanner}
     * 的决策阶段产出，而决策阶段的目的只是「告诉玩家下一个该造什么」。列一长串
     * 「这些都造不出来」既不会改变调度动作（都是等），又会让 UI 出现一屏红字。
     * 需要完整清单的场景是调试，那时可以从 {@link MissingMaterials} 与
     * {@link QueueContext#canCraft(ItemRequirement)} 自己重算。</p>
     *
     * @param itemId 第一个「不可合成」的缺口物品 id
     */
    record MissingRecipe(String itemId) implements QueueBlockReason {
    }

    /**
     * 节点定义<b>缺失</b>：快照里根本没有这个 id。
     *
     * <p>典型成因：玩家手改了数据包、节点被重命名、或者队列项是旧存档带过来而新数据包删掉了它。
     * 修复动作在数据包侧，<b>不是</b>在 AE2 侧（见类注释 §①）。</p>
     *
     * @param nodeId 查不到的那个节点 id
     */
    record InvalidNode(String nodeId) implements QueueBlockReason {
    }

    /**
     * 节点被<b>隔离</b>：定义存在，但它的依赖链里含有错误，加载器把它踢出了可用集合。
     *
     * <p>与 {@link InvalidNode} 分开的理由与 {@code UpgradeUnlockEvaluator.BlockReason.Quarantined}
     * 完全一样：不存在是「你查错了」，被隔离是「这条定义有问题，而且原因在别处」。
     * 合并成一个原因，等于把数据加载层的隔离结论抹掉，玩家会去反复核对 id 却怎么都对。</p>
     *
     * @param nodeId 被隔离的节点 id
     * @param why    隔离原因（来自加载器/校验器的人类可读说明）；
     *               {@link QueueContext} 没有专门暴露它时可以是空串 —— 但<b>不要</b>填
     *               「未知原因」这类假文案，空串在 UI 上会自然退化成只显示「已被隔离」
     */
    record QuarantinedNode(String nodeId, String why) implements QueueBlockReason {
    }

    /**
     * 节点被<b>禁用</b>（{@code enabled = false}）：定义合法、参与拓扑，但不参与购买与效果计算。
     *
     * <p>三者（{@link InvalidNode} / {@link QuarantinedNode} / 本项）都与 AE2 配方无关，
     * 但修复动作不同：这里是「去配置/数据包里把 enabled 打开」，隔离是「去修依赖链」，
     * 缺失是「把定义补回来」。</p>
     *
     * <p><b>不要把禁用当成「已完成」</b>：{@code UpgradeNode} 的类注释已明确两者无关。
     * 若这里给了「已拥有」的语义，队列会静默把这一项删掉，玩家永远看不到自己被禁用挡了什么。</p>
     *
     * @param nodeId 被禁用的节点 id
     */
    record DisabledNode(String nodeId) implements QueueBlockReason {
    }

    /**
     * 前置升级条件未满足。
     *
     * <p>携带的是<b>第一个未满足的前置节点 id</b>（{@link QueueContext#firstUnmetPrerequisite(String)}），
     * 而不是「第几个组、差几个」。理由与 {@code UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied}
     * 相反：那里能精确到组，是因为判定器自己持有条件组结构；队列这边通过上下文接口只拿到
     * 「下一个缺谁」。</p>
     *
     * <p><b>这不是「上游被阻塞」</b>。本原因只说「这个前置还没满足」，</p>
     * <ul>
     *   <li>它可能<b>不在队列里</b>（玩家得自己去买）；</li>
     *   <li>它可能<b>在队列里但排在后面</b>（队列顺序是玩家排的，调度器不重排 ——
     *       所以「等一个排在后面的前置」是完全正常的，不是死锁）；</li>
     *   <li>{@code any} 组里只要有<b>别的</b>分支满足，本原因就<b>不该出现</b>
     *       （{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §3.3：绝不把阻塞传播给图后裔）。</li>
     * </ul>
     *
     * @param nodeId 第一个未满足的前置节点 id —— <b>注意</b>：它是「缺谁」，不是「谁被我卡着」
     */
    record WaitingPrerequisite(String nodeId) implements QueueBlockReason {
    }

    /**
     * 时代三入口的实际联系度未达到门槛。
     *
     * <p>与 {@link WaitingPrerequisite} 同属「等一个可恢复条件」，状态为
     * {@link QueueStatus#WAITING_PREREQUISITE}，但原因必须独立：它等的是核心实际联系度
     * 达到 100%，不是某个可购买的升级节点。只携带 {@code nodeId}，<b>不携带</b>变化的
     * 实际 double —— 文案稳定，队列指纹不会因联系度小数抖动而变化。</p>
     *
     * @param nodeId 受时代三入口实际联系度门槛约束的入口节点 id
     */
    record ActualContactTooLow(String nodeId) implements QueueBlockReason {
    }

    /**
     * 缺<b>物质转化端口</b>：三个时代Ⅱ端口研究节点（{@code matter_port_item} /
     * {@code matter_port_fluid} / {@code matter_port_chemical}）本身已满足全部升级前置、
     * 时代也已到达，唯独物质转化环上还没有安装有效端口，导致端口研究门槛单独阻挡。
     *
     * <h2>为什么必须是独立原因，而不是塞进 {@link WaitingPrerequisite}</h2>
     * <p>{@code matter_conversion_port} 是<b>方块</b>的注册路径，<b>不是</b>升级节点 ——
     * 它没有定义在升级树快照里，玩家也永远无法「买下它」。若把它当成前置 id 交给
     * {@link WaitingPrerequisite}，队列就会对玩家说「等前置 matter_conversion_port（买下它就能推进）」，
     * 而那是一条根本不存在的购买路径。这正是本原因存在的理由：
     * <b>缺端口不是「升级前置未满足」，而是「缺一个世界里的方块」</b>。</p>
     *
     * <h2>只在「本可购买」时才成立</h2>
     * <p>只有当升级 evaluator 本身判定可购买（不存在 {@code EraLocked} / {@code NodeDisabled} /
     * {@code GroupNotSatisfied} / {@code not} 条件 / 已购 / 隔离 等真实阻塞），而端口研究门槛
     * 单独阻挡时，才会产出本原因。那些既有阻塞各自沿用原流程，<b>绝不会</b>被改报成缺端口。</p>
     *
     * @param nodeId 因缺端口而无法研究的那个<b>研究节点</b> id（如 {@code matter_port_item}）；
     *               <b>不是</b> {@code matter_conversion_port}
     */
    record MissingMatterPort(String nodeId) implements QueueBlockReason {
    }

    /**
     * {@code not} 排除条件已成立：该节点在当前配置下<b>永久</b>不可满足。
     *
     * <p>它的关键性质是<b>不自愈</b>（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §3.4）：
     * 材料永远凑不齐不是因为缺货，而是因为「拥有 A」与「购买 B」在设计上互斥。
     * 所以调度器看到它就<b>不再重试</b>，UI 也该给出「当前配置下做不了」而不是「等待中」。</p>
     *
     * <p><b>与 {@link OwnerChanged} 必须分开</b>——见类注释 §②：那个是可自愈的「现在不行」。</p>
     *
     * @param nodeId 命中了排除条件的那个节点 id（即「被 not 引用、且已经拥有」的那个）
     */
    record UnreachableNotCondition(String nodeId) implements QueueBlockReason {
    }

    /**
     * 核心<b>换主人了</b>：入队时记录的所有者与此刻的所有者不一致。
     *
     * <p>本原因<b>可自愈</b>：所有者切回去的下一轮，它就消失了。所以它必须与
     * {@link UnreachableNotCondition} 分开显示——把「等主人切回来」写成「永久不可达成」，
     * 会让玩家去取消一个本来会自己好的任务。</p>
     *
     * <h3>两个字段为什么都可以是 {@code null}</h3>
     * <p>{@link QueueContext#ownerChanged(QueueEntry)} 只回答「变了没有」这个布尔，
     * <b>不暴露所有者是谁</b>（接口刻意保持最小：内核不需要知道名字就能做决策）。
     * 于是 {@link QueuePlanner} 在构造本原因时没有真实的所有者名可填。
     * 三种落法：</p>
     * <ul>
     *   <li>填 {@code null}（推荐）：UI 显示成「核心所有者已变更」，不撒谎；</li>
     *   <li>填 {@link QueueEntry#addedBy()} / {@link QueueEntry#ownerAtEnqueue()} 的
     *       {@code toString()}：<b>可以，但这是误导</b> —— 两个 UUID 都不是「当前所有者」；</li>
     *   <li>填 {@code ""}：与 {@code null} 等价但更啰嗦。</li>
     * </ul>
     * <p>类型上允许 {@code null}（{@link Nullable}），就是这个接口表达力的直接后果；
     * 要填真名，得先把 {@code QueueContext} 扩出「当前所有者」查询，那是另一件事。</p>
     *
     * @param queuedBy     入队者（来自 {@link QueueEntry#addedBy()}，审计口径）；
     *                     {@code null} 表示未记录或调用方选择不暴露。<b>它不是</b>「当前所有者」
     * @param currentOwner 入队时的所有者（来自 {@link QueueEntry#ownerAtEnqueue()}，
     *                     即「本项是按谁的名义排的」）；{@code null} 同理。
     *                     真正的「当前所有者」内核拿不到，见上
     */
    record OwnerChanged(@Nullable String queuedBy, @Nullable String currentOwner)
            implements QueueBlockReason {
    }

    /**
     * 全局暂停：整队停下来，原因见 {@link PauseCause}。
     *
     * <p>本原因会出现在<b>每一项</b>的 outcome 上（{@link QueuePlanner} 第①步），
     * 而那一步同时把 {@code action} 定成 {@link QueueAction.Paused}、把 {@code toRemove} 置空 ——
     * 暂停期间<b>不做任何支付、也不清空队列</b>（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §7：
     * 恢复后订单还在）。</p>
     *
     * @param cause 具体暂停原因（{@link PauseCause#NONE} 不应该出现在这里 ——
     *              「因为没暂停而暂停」是调用方的逻辑错误）
     */
    record GlobalPause(PauseCause cause) implements QueueBlockReason {
    }
}
