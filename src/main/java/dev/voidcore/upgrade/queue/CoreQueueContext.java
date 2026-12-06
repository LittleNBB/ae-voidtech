package dev.voidcore.upgrade.queue;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.entity.player.Player;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.NodeIds;
import dev.voidcore.logic.PaymentPlan;
import dev.voidcore.logic.Payments;
import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeCost;
import dev.voidcore.logic.UpgradeLevels;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;
import dev.voidcore.upgrade.queue.craft.CraftTicket;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;

/**
 * {@link QueueContext} 的<b>生产实现</b>：把队列内核的问题翻译成 AE2 / Minecraft 的查询。
 *
 * <h2>为什么这个类拖了这么久才存在</h2>
 * <p>{@link QueueContext} 自阶段 1 起就只有 {@code FakeQueueContext}（测试用）一个实现，
 * 也就是说 {@link QueuePlanner} 从未在真实世界里跑过一次 —— 不是「执行器没写」，
 * 而是<b>连喂给它的上下文都没有</b>。本类补的就是这一层。</p>
 *
 * <h2>只读：这是本类最硬的一条约束</h2>
 * <p>{@link QueueContext} 的契约明令「实现方不得在本接口的任何方法里产生副作用」。
 * 本类严格守住它：</p>
 * <ul>
 *   <li>库存判断一律走 {@code SIMULATE}（{@link Payments#canPayFromMe} 等），
 *       <b>绝不</b>调 {@code MODULATE}；</li>
 *   <li>不改队列、不改等级、不清活动槽、不提交合成单。</li>
 * </ul>
 * <p>违反它的后果不是「不优雅」，而是同一轮求值自相矛盾：{@link QueuePlanner} 会对同一个节点
 * 先问 {@code canAffordNow} 再问 {@code missingFor}，若前者偷偷扣了料，后者就会报出一个
 * 刚刚被自己制造出来的缺口。</p>
 *
 * <h2>「背包 + 网络」为什么不能简单相加</h2>
 * <p>{@link Payments#pay} 的两条通道（ME / 背包）都是<b>整单</b>成功的，不存在
 * 「ME 出一半、背包出一半」。所以「5 个在 ME、5 个在背包、需要 10 个」的答案是
 * <b>付不起</b>。按总量相加会算成够，而那种错误只在真正扣料时才暴露。</p>
 * <p>因此 {@link #canAffordNow} 的口径是「任一通道能独立付清」，
 * {@link #missingFor} 的口径是「按最好的那条通道算还差多少」。</p>
 *
 * <h2>所有者为什么从核心问，而不是从队列项记</h2>
 * <p>AE2 的所有者链条在核心自己身上（已核验）：
 * {@code AEBaseEntityBlock#setPlacedBy} → {@code setOwner(player)} →
 * {@code getMainNode().setOwningPlayer(...)} → {@code IGridNode#getOwningPlayerProfileId()}。
 * 所以「当前所有者」有唯一权威来源，不需要队列另外记一份。</p>
 * <p>队列项上的 {@link QueueEntry#ownerAtEnqueue()} 仍然照旧参与判定 ——
 * 它回答的是「入队那一刻是谁」，与这里问的「现在是谁」是两个问题。</p>
 *
 * <h2>线程模型</h2>
 * <p>只在服务端主线程构造与使用。本类<b>刻意做成短生命周期</b>（每次求值新建一个）：
 * 它缓存了等级表与快照，而这些都可能在两次 tick 之间被 {@code /reload} 或购买改掉，
 * 长命的对象会拿着过期快照去答问题。构造一次的成本是几次 map 查找，可以忽略。</p>
 *
 * <p><b>注意</b>：本类碰 MC / AE2 类型，因此<b>不在</b>零 MC 的 test 源集里，
 * 也不能被内核反向依赖。它只实现接口，内核看不到它。</p>
 */
public final class CoreQueueContext implements QueueContext {

    /** 核心（提供网格、所有者、等级表、活动单、提交门禁）。 */
    private final PowerCoreBlockEntity core;

    /**
     * 支付主体；{@code null} 表示<b>所有者不在线</b>。
     *
     * <p>为 {@code null} 时 {@link #canAffordNow} 一律返回 {@code false}
     * （见 {@link #canAffordNow} 的注释：不能让「没人付钱」变成「材料免费」）。</p>
     */
    @Nullable
    private final Player payer;

    /** 本次求值使用的升级树快照；{@code null} 表示服务端还没有可用数据。 */
    @Nullable
    private final UpgradeTreeSnapshot snapshot;

    /**
     * 本次求值的「节点 id → 等级」视图（裸名键）。
     *
     * <p>键必须是<b>裸名</b>：{@link UpgradeUnlockEvaluator} 与 {@link UpgradePlayerState}
     * 都按裸名查等级（它们要留在零 MC 依赖的测试源集里），而我们在 MC 侧的等级表
     * 用的是 {@code ResourceLocation}。转换见 {@link #stringKeyedLevels}。</p>
     */
    private final java.util.Map<String, Integer> levels;

    /**
     * 构造一次求值上下文。
     *
     * @param core     核心（非 {@code null}）
     * @param payer    支付主体，{@code null} = 所有者不在线
     * @param snapshot 升级树快照，{@code null} = 服务端无可用数据
     * @param levels   裸名键的等级表（构造时复制一份，防止求值途中被购买改掉）
     */
    public CoreQueueContext(PowerCoreBlockEntity core,
                            @Nullable Player payer,
                            @Nullable UpgradeTreeSnapshot snapshot,
                            java.util.Map<String, Integer> levels) {
        this.core = java.util.Objects.requireNonNull(core, "core 不能为空");
        this.payer = payer;
        this.snapshot = snapshot;
        // 防御性拷贝：本对象的生命周期跨越一整轮 plan 调用，而那一轮里可能会有人
        // 通过命令买下某个节点（主线程虽然串行，但 plan 是长循环）。
        // 拷贝一份让「这一轮的结论基于同一份输入」成立。
        this.levels = levels == null ? java.util.Map.of() : java.util.Map.copyOf(levels);
    }

    // =====================================================================================
    // ① 全局暂停
    // =====================================================================================

    /**
     * 此刻是否整队暂停。
     *
     * <p>判定顺序是刻意的，每条对应一种<b>不同的玩家动作</b>（见 {@link PauseCause}）：</p>
     * <ol>
     *   <li><b>快照未就绪</b> → 等一两秒，什么都不用做（数据包重载 / 刚进世界）；</li>
     *   <li><b>网络断开</b> → 去接线 / 检查能量；</li>
     *   <li><b>所有者不在线</b> → 去上线（这是本模组的新裁决：自动升级必须所有者在线上）；</li>
     *   <li><b>无主</b> → 去认领核心。</li>
     * </ol>
     * <p><b>快照排在网络之前</b>：快照缺失时连「这个节点存不存在」都答不了，
     * 此时报「网络断开」会把玩家引去拆线缆（{@link PauseCause} 类注释里那个已踩过的坑）。</p>
     */
    @Override
    public PauseCause globalPause() {
        // ① 快照缺失：如何判定需要看 snapshot 是否为 null。
        if (this.snapshot == null) {
            return PauseCause.SNAPSHOT_NOT_READY;
        }
        // ② 网格不可用。
        //
        // 注意这里问的是 getGrid() 而非 IManagedGridNode#isOnline()：
        // 后者还包含「有没有频道 / 能量」，而本模组的核心在离线时仍应如实
        // 报告「网络断开」而不是「暂停」—— 两者的修复动作一致（去接电/接线），
        // 但语义上「网络断开」才是准确的那句话。
        if (this.core.getMainNode().getGrid() == null) {
            return PauseCause.NETWORK_DOWN;
        }
        // ③④ 所有者不在线 / 无主。
        //
        // 归入 NETWORK_DOWN 而不是新增枚举值：对调度器而言这两者都是
        // 「此刻不能花钱」，而对玩家而言「去把人叫上线」与「去把网修好」
        // 都是「让环境恢复」。新增一个 PauseCause 值会扩散到所有穷尽 switch，
        // 而收益只是文案更细 —— 文案由执行器在日志里说清楚就够了。
        if (this.payer == null) {
            return PauseCause.NETWORK_DOWN;
        }
        return PauseCause.NONE;
    }

    // =====================================================================================
    // ② 节点形态
    // =====================================================================================

    @Override
    public NodeState nodeStateOf(String nodeId) {
        if (this.snapshot == null || nodeId == null) {
            // 快照缺失时 globalPause 已经整队返回，本方法不会被问到；
            // 走到这里只可能是调用方绕过 planner 直接问，保守回答 ABSENT。
            return NodeState.ABSENT;
        }
        // 隔离必须在存在性之前查：快照的 getNode 不返回被隔离节点，
        // 先判存在性就永远走不到隔离分支（与 UpgradeUnlockEvaluator 同一条理由）。
        if (this.snapshot.quarantined().containsKey(nodeId)) {
            return NodeState.QUARANTINED;
        }
        var found = this.snapshot.getNode(nodeId);
        if (found.isEmpty()) {
            return NodeState.ABSENT;
        }
        if (!found.get().enabled()) {
            return NodeState.DISABLED;
        }
        return NodeState.VALID;
    }

    @Override
    public boolean isPurchased(String nodeId) {
        if (nodeId == null) {
            return false;
        }
        return levelOf(nodeId) >= 1;
    }

    // =====================================================================================
    // ③ 所有者
    // =====================================================================================

    /**
     * 核心所有者是否已经不是入队那一刻的那个了。
     *
     * <p><b>语义完全遵循既有裁决</b>（{@link QueueEntry} 类注释）：
     * {@code ownerAtEnqueue == null} 视为「已变更」，因为「入队时无主」意味着
     * 我们不知道当时是谁 —— 不替一个不知道是谁的人花料。</p>
     *
     * <p>本方法<b>没有</b>因为自动研究会传 {@code null} 而放宽这条规则。
     * 正确的解法是让自动研究在入队时记下核心当前所有者
     * （见 {@code PowerCoreBlockEntity#tickAutoResearch}），而不是改这里的语义。</p>
     */
    @Override
    public boolean ownerChanged(QueueEntry entry) {
        if (entry == null) {
            return true;
        }
        java.util.UUID atEnqueue = entry.ownerAtEnqueue();
        if (atEnqueue == null) {
            // 入队时无主 / 旧存档带来的 null：保守判「已变更」。
            return true;
        }
        java.util.UUID current = currentOwnerId();
        // 当前所有者读不出来（节点还没 create 完）时保守判「已变更」：
        // 宁可这一轮不执行，也不要在不知道归属的情况下动材料。
        if (current == null) {
            return true;
        }
        return !atEnqueue.equals(current);
    }

    /**
     * 核心此刻所有者的 UUID；读不出来时返回 {@code null}。
     *
     * <p>来源是 AE2 的网格节点（{@code getOwningPlayerProfileId}），它由
     * {@code AEBaseEntityBlock#setPlacedBy} → {@code setOwner} 写入。
     * 节点还没 create 完时为 {@code null}，调用方按保守方向处理。</p>
     */
    @Nullable
    public java.util.UUID currentOwnerId() {
        var node = this.core.getMainNode().getNode();
        if (node == null) {
            return null;
        }
        try {
            return node.getOwningPlayerProfileId();
        } catch (RuntimeException e) {
            // 网格正在销毁等竞态：如实回答「读不到」。
            return null;
        }
    }

    // =====================================================================================
    // ④ 永久阻塞 / 前置
    // =====================================================================================

    /**
     * 节点是否因 {@code not} 排除条件而<b>永久</b>不可满足。
     *
     * <p>直接复用 {@link UpgradeUnlockEvaluator}：它是「能不能买」的唯一权威
     * （含隔离 / enabled / 已购买 / 时代 / not / N-of-M）。自己拼一套条件必然与它漂移，
     * 而漂移的后果是「队列认为能买、点下去被闸门拒」。</p>
     *
     * <p><b>只把 NotConditionActive 认成永久</b>：其他结论（前置未满足、时代未到）
     * 都是<b>可自愈</b>的 —— 买下别的东西就会变好。把可自愈的判成永久，
     * 会让玩家对一堆本来会自己好的任务失去信心（{@link QueueContext#permanentlyBlocked} 的判据）。</p>
     */
    @Override
    public boolean permanentlyBlocked(String nodeId) {
        if (this.snapshot == null || nodeId == null) {
            return false;   // 快照缺失不是「永久」：等下一轮就好了
        }
        UpgradeUnlockEvaluator.UnlockResult result =
                UpgradeUnlockEvaluator.evaluate(this.snapshot, stateForEvaluator(), nodeId);
        return result.blockedBy() instanceof UpgradeUnlockEvaluator.BlockReason.NotConditionActive;
    }

    /**
     * 第一个未满足的前置节点 id；全部满足时 {@code null}。
     *
     * <p><b>严格遵循接口语义</b>：只看该节点<b>自身</b>的前置组，
     * 绝不把「某个前置自己也被阻塞」当成未满足 —— 那是被否决的「沿图传播阻塞」，
     * 它会让 any 组里明明有别的出路时整项被误判成等待前置。</p>
     *
     * <p>实现方式是「问判定器要结论，只挑出前置那一类」：
     * {@link UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied} 带着
     * {@code missingNodes}，取第一个即可。隔离 / 禁用 / 已购 / 时代 全部返回
     * {@code null}（它们不是「前置」问题，由 {@link #nodeStateOf} 与
     * {@link #isPurchased} 各自报告）。</p>
     */
    @Nullable
    @Override
    public String firstUnmetPrerequisite(String nodeId) {
        if (this.snapshot == null || nodeId == null) {
            return null;
        }
        UpgradeUnlockEvaluator.UnlockResult result =
                UpgradeUnlockEvaluator.evaluate(this.snapshot, stateForEvaluator(), nodeId);
        if (result.blockedBy() instanceof UpgradeUnlockEvaluator.BlockReason.GroupNotSatisfied group) {
            return group.missingNodes().isEmpty() ? null : group.missingNodes().get(0);
        }
        return null;
    }

    // =====================================================================================
    // ⑤ 支付能力
    // =====================================================================================

    /**
     * 此刻能否付清整笔成本。
     *
     * <p>口径是「<b>任一通道能独立付清</b>」，因为 {@link Payments#pay} 的两条通道
     * 都是整单成功的（类注释）。顺序与 {@code pay} 一致：ME 优先，失败再看背包。</p>
     *
     * <p><b>{@code payer == null} 时一律 {@code false}</b>：
     * 「没人付钱」绝不等于「免费」。这条同时兜住了 {@code guy} 全为空的异常数据 ——
     * 那种数据若被当成够付，执行时 {@code pay} 会失败，而队列会陷入
     * 「每轮都尝试执行、每轮都失败」的空转。</p>
     *
     * <p><b>创造模式的旁路必须在这里也成立</b>：{@link Payments#pay} 对
     * {@code abilities.instabuild} 直接返回成功、不扣任何东西，所以「材料够不够」这个问题
     * 对创造模式玩家没有意义。少了这条旁路，创造模式玩家在队列面板上会看到
     * 「材料不足」并永远卡在那里 —— 而手动点击购买却能成功，两个入口给出相反答案。
     * 判定与 {@link Payments#canPayFromMe} / {@link Payments#canPayFromInventory}
     * 里的 {@code instabuild} 检查完全一致。</p>
     */
    @Override
    public boolean canAffordNow(String nodeId) {
        if (this.payer == null) {
            return false;
        }
        UpgradeCost cost = costOf(nodeId);
        if (cost == null) {
            return false;   // 成本表缺失 / 已满级 / 节点不存在
        }
        if (cost.isEmpty()) {
            return true;    // 真正的免费节点（纯前置 / 解锁类）
        }
        // 创造模式：与 pay 一致，材料视为无限（绝不因为没有库存而报「材料不足」）。
        if (this.payer.getAbilities().instabuild) {
            return true;
        }
        PaymentPlan.Result fromMe = Payments.planForMe(this.payer, this.core, cost);
        if (fromMe != null && fromMe.complete()) {
            return true;    // ME 通道能独立付清
        }
        PaymentPlan.Result fromInv = Payments.planForInventory(this.payer, cost);
        return fromInv != null && fromInv.complete();
    }

    /**
     * 还差哪些材料、各差多少。
     *
     * <p>只在 {@link #canAffordNow} 返回 {@code false} 之后才被问到，所以可以写得重一点。</p>
     *
     * <p><b>为什么按「最好的那条通道」算缺口而不是相加</b>：见类注释。
     * {@link Payments#pay} 的两条通道都是整单成功的，所以这里先各算一份
     * {@link PaymentPlan.Result}，<b>只取总缺口更小的那一条</b>来报告 ——
     * 绝不把两条通道的「各自最大值」拼在一起，那会报出一份两条通道都没法交付的清单。</p>
     *
     * <p><b>标签口径</b>：缺口由 {@link UpgradeCost#needs()} 决定 ——
     * 一个标签的多个成员是<b>候选</b>，合计凑够总数即无缺口；
     * 余额缺口的代表物品取该需求的第一个候选（{@code items()} 的展开顺序）。</p>
     */
    @Override
    public List<ItemRequirement> missingFor(String nodeId) {
        if (this.payer == null) {
            return List.of();   // 没人在线：没有可报告的「材料缺口」，由 globalPause 说明原因
        }
        UpgradeCost cost = costOf(nodeId);
        if (cost == null) {
            return List.of();
        }
        PaymentPlan.Result fromMe = Payments.planForMe(this.payer, this.core, cost);
        PaymentPlan.Result fromInv = Payments.planForInventory(this.payer, cost);
        PaymentPlan.Result chosen = pickChannel(fromMe, fromInv);
        if (chosen == null) {
            return List.of();   // 两条通道都不可用（未接网且成本不可解析）
        }
        List<ItemRequirement> gaps = new ArrayList<>(chosen.shortfalls().size());
        for (PaymentPlan.Shortfall gap : chosen.shortfalls()) {
            gaps.add(new ItemRequirement(gap.itemId(), gap.amount()));
        }
        return List.copyOf(gaps);
    }

    /**
     * 选报告缺口的通道：总缺口最小者，<b>平手时 ME 优先</b>（与 {@code pay} 的通道顺序一致）。
     *
     * <p>某个通道不可用（{@code null}）时用另一条；两条都不可用返回 {@code null}。</p>
     */
    @Nullable
    private static PaymentPlan.Result pickChannel(@Nullable PaymentPlan.Result fromMe,
                                                  @Nullable PaymentPlan.Result fromInv) {
        if (fromMe == null) {
            return fromInv;
        }
        if (fromInv == null) {
            return fromMe;
        }
        return fromInv.deficitTotal() < fromMe.deficitTotal() ? fromInv : fromMe;
    }

    /**
     * 这个缺口能否通过 AE2 合成得到。
     *
     * <p>问的是 {@code ICraftingService#isCraftable}（已核验签名：
     * {@code default boolean isCraftable(AEKey whatToCraft)}），内部等价于
     * {@code !getCraftingFor(what).isEmpty()} —— 即「网络里有可用样板」。</p>
     *
     * <p>网格不可用 / 物品 id 非法时返回 {@code false}：
     * 那意味着「现在造不出来」，与「没样板」对调度器是同一个结论（都不该下单）。</p>
     */
    @Override
    public boolean canCraft(ItemRequirement gap) {
        if (gap == null) {
            return false;
        }
        var grid = this.core.getMainNode().getGrid();
        if (grid == null) {
            return false;
        }
        var service = grid.getCraftingService();
        if (service == null) {
            return false;
        }
        var key = itemKeyOf(gap.itemId());
        if (key == null) {
            return false;
        }
        try {
            return service.isCraftable(key);
        } catch (RuntimeException e) {
            // 网格正在销毁等竞态：如实回答「造不出来」，让调度器这一轮不下单。
            return false;
        }
    }

    // =====================================================================================
    // ⑥ 活动单 / CPU
    // =====================================================================================

    /**
     * 当前活动合成单；没有则 {@code null}。
     *
     * <p><b>实现方不要在这里清空已完成的单</b>（接口注释）：判定「这单算不算完」
     * 需要 AE2 的权威回调，而清理活动槽是副作用。这里只做翻译：
     * {@link CraftTicket#toActiveCraft()} 返回的视图 → {@link ActiveCraft}。</p>
     *
     * <p>那个视图与 {@link ActiveCraft} 同形但不同类型，因为 {@code ...queue.craft}
     * 包不能反向依赖 {@code ...queue} 包（会形成包间环）。转换留在这一层做 ——
     * 它是 MC 层，两边都认识。</p>
     */
    @Nullable
    @Override
    public ActiveCraft activeCraft() {
        CraftTicket ticket = this.core.craftTicketsForDiagnostics().activeTicket();
        if (ticket == null) {
            return null;
        }
        var view = ticket.toActiveCraft();
        return new ActiveCraft(view.nodeId(), view.itemId(), view.amount(), view.cancelRequested());
    }

    /**
     * 合成 CPU 是否处于冷却 / 不可用状态。
     *
     * <p><b>当前恒返回 {@code false}（刻意）</b>：本阶段真实提交是锁死的
     * （{@code CraftTicketRegistry.SUBMIT_GATE_OPEN == false}），所以「CPU 忙不忙」
     * 对调度器没有任何决策价值 —— 它从来没有机会下单。</p>
     *
     * <p>之所以不索性返回 {@code true}：那会让 {@link QueuePlanner} 在
     * 「没有 READY」的分支里一律 Wait，<b>连那份「有哪些缺口可以合成」的诊断都不再产出</b>。
     * 返回 {@code false} 让 planner 正常走到 ③-5，把每个缺口可否合成的结论算出来 ——
     * 那些结论现在只用于显示与日志，但它们是打开门禁之后立刻就起作用的同一份代码路径。</p>
     *
     * <p>⚠ 打开 {@code SUBMIT_GATE_OPEN} 时必须回来实现它（问 AE2 的 CPU 列表），
     * 否则会在 CPU 全忙时反复尝试提交。</p>
     */
    @Override
    public boolean cpuCoolingDown() {
        return false;
    }

    // =====================================================================================
    // 内部
    // =====================================================================================

    /**
     * 该节点<b>下一次</b>购买的成本；不存在 / 已购 / 满级时 {@code null}。
     *
     * <p>走 {@link ServerUpgradeAccess#byId} → {@link Upgrade#nextCost(int)}，
     * 与 {@code PowerCoreBlockEntity#tryUpgrade} 用的是同一条路径 ——
     * 两处若各算一份成本，「判定时够、扣料时不够」就会出现。</p>
     */
    @Nullable
    private UpgradeCost costOf(String nodeId) {
        if (nodeId == null) {
            return null;
        }
        Upgrade upgrade = ServerUpgradeAccess.byId(nodeId);
        if (upgrade == null) {
            return null;
        }
        return upgrade.nextCost(levelOf(nodeId));
    }

    /** 该节点的当前等级（裸名口径，未购买 = 0）。 */
    private int levelOf(String nodeId) {
        if (nodeId == null) {
            return 0;
        }
        return this.levels.getOrDefault(nodeId, 0);
    }

    /**
     * 包一份供判定器使用的状态视图。
     *
     * <p>时代参数必须与 {@code PowerCoreBlockEntity} 用同一套推算，
     * 否则「自动研究认为可买」与「队列认为前置未满足」会给出两个答案。
     * 这里直接复用核心的公开推算结果（它已经是唯一实现）。</p>
     */
    private UpgradePlayerState stateForEvaluator() {
        return UpgradePlayerState.of(this.levels, this.core.currentEraRank());
    }

    /**
     * 物品 id → AE2 的 key；非法 id 返回 {@code null}。
     *
     * <p>与 {@code CoreCraftingRequester} 里同名逻辑保持一致：
     * 空 key 或 {@code Items.AIR} 都不该被当成可合成的目标。</p>
     */
    @Nullable
    private static appeng.api.stacks.AEItemKey itemKeyOf(String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        var rl = net.minecraft.resources.ResourceLocation.tryParse(itemId);
        if (rl == null) {
            return null;
        }
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return null;
        }
        return appeng.api.stacks.AEItemKey.of(item);
    }

    /**
     * 把等级表转成「裸名 → 等级」。
     *
     * <p><b>必须用 {@code path()} 而不是 {@code toString()}</b>：
     * {@link NodeIds#idOf} 给裸 id 加的是 {@code voidcore:} 命名空间，
     * 而 {@link UpgradeNode#id()} 是裸 id（如 {@code capbr_1}）。
     * 用 {@code toString()} 会得到 {@code voidcore:capbr_1}，判定器会认为
     * 「一个节点都没拥有」—— 于是已买的节点被重复入队、满级拦不住。</p>
     *
     * <p>这个转换原本散在 {@code PowerCoreBlockEntity#stringKeyedLevels} 里，
     * 现在两处都要用，所以抽到这里由调用方传入结果 —— 保持「一份实现」。</p>
     */
    public static java.util.Map<String, Integer> toBareKeys(UpgradeLevels levels) {
        java.util.Map<String, Integer> out = new java.util.LinkedHashMap<>();
        if (levels == null) {
            return out;
        }
        levels.asMap().forEach((id, level) -> {
            if (id != null && level != null && level > 0) {
                out.put(id.getPath(), level);
            }
        });
        return out;
    }
}
