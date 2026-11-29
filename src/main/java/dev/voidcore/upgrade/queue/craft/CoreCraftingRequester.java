package dev.voidcore.upgrade.queue.craft;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.common.collect.ImmutableSet;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.storage.StorageHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import dev.voidcore.VoidCore;

/**
 * AE2 合成请求方（{@code ICraftingRequester}）的本项目实现。
 *
 * <h2>为什么必须实现这个接口（不能只用 standalone 单）</h2>
 * <p>{@code requester == null} 时 {@code CraftingCpuLogic#trySubmitJob} 返回
 * {@code CraftingSubmitResult.successful(null)} —— <b>没有 link</b>。没有 link 就意味着：</p>
 * <ul>
 *   <li>无法知道自己那一单何时结束（没有 {@code isDone()} / {@code isCanceled()}）；</li>
 *   <li>无法精确取消（{@code ICraftingLink#cancel()} 是唯一能只杀本单的办法，
 *       {@code ICraftingCPU#cancelJob()} 会误杀别人的任务）；</li>
 *   <li>产物被<b>静默丢弃</b>：{@code CraftingLink#insert} 在 requester 为 null 时
 *       直接 {@code return 0}，而 {@code CraftingCpuLogic#pushItems} 忽略这个返回值
 *       并照样 {@code finishJob(true)}（源码注释自认「could be the entire input
 *       if there is no requester」）。</li>
 * </ul>
 *
 * <h2>阶段 2A 的边界：只接生命周期，不开放真实提交</h2>
 * <p>本类实现四个方法，但<b>不提供任何发起合成的方法</b>。真实提交路径被
 * {@link CraftTicketRegistry#canAcceptSubmission()} 的门禁挡死（阶段 2A 恒 {@code false}）。
 * 本类存在的意义是：一旦阶段 2B 打通，link 的持久化、恢复、取消、状态回调
 * 已经全部就位并各自被测过，不需要再改这里的结构。</p>
 *
 * <h2>{@code insertCraftedItems} 的三条硬约束（全部来自源码核验）</h2>
 * <ol>
 *   <li><b>必须先判 {@code mode == MODULATE}</b>。AE2 会用 {@code SIMULATE}
 *       调用本方法：{@code StorageHelper#poweredInsert} 每次都先做一次
 *       {@code inv.insert(input, amount, Actionable.SIMULATE, src)} 探测，
 *       而 {@code CraftingServiceStorage} 以最高优先级挂在网络里，所以
 *       任何总线的一次插入探测都会穿透到这里。若在这里写状态/记日志/推进计数，
 *       就会被完全无关的总线操作虚增。这是本类最容易写错的一处。</li>
 *   <li><b>返回真实的插入量，并且<b>不</b>假装成功</b>。AE2 忽略剩余量，
 *       所以我们谎报「全部收到」并不能救回物品，只会让日志失真。
 *       阶段 2A 没有持久化缓冲区（那是 2B 的内容），所以这里如实返回
 *       {@code storage.insert} 的结果，并在未插满时打一条 ERROR —— <b>这条 ERROR
 *       就是阶段 2B 必须消灭的目标</b>。</li>
 *   <li><b>绝不在本方法里推进 {@link CraftTicketRegistry} 的状态</b>。
 *       完成判定必须走 {@link #jobStateChange}（AE2 的权威回调），
 *       因为产物投递可能被调用多次、可能只成功一部分，
 *       而 {@code jobStateChange} 才代表「AE2 认为这单结束了」。</li>
 * </ol>
 *
 * <h2>为什么本类不是只读的「薄翻译」，却仍可接受</h2>
 * <p>它持有 {@link CraftTicketRegistry} 的引用并驱动它，但<b>所有判定逻辑与状态机
 * 都在那个纯 JDK 类里</b>。本类只做三件机械的事：把 AE2 的布尔翻译成
 * {@link CraftTicketState}、把 NBT 与 link 互转、把 {@code jobStateChange}
 * 的重复送达原样交给注册表去幂等。这样「什么时候算完成」这类语义
 * 仍然可以在 {@code test} 源集里被穷举测试。</p>
 *
 * <h2>线程模型</h2>
 * <p>AE2 的网格回调与 BE 的 tick 都在服务端主线程；本类不做额外同步。
 * 三个接口方法都可能在 {@code create()} 的调用栈内被触发
 * （{@code CraftingService#addNode} → {@code getRequestedJobs()}），
 * 因此 {@link #getRequestedJobs()} 必须能容忍「BE 尚未完成构造后初始化」——
 * 它只读一个已经构造好的列表，不做懒初始化。</p>
 */
public final class CoreCraftingRequester implements ICraftingRequester {

    /**
     * 落盘键：我方 sidecar 与 AE2 的 link NBT 分开存。
     *
     * <p>分开的理由：link 的 NBT 由 {@link ICraftingLink#writeToNBT} 全权决定（5 个键），
     * 我们<b>绝不能</b>往里加自己的键 —— 那是 AE2 的内部格式，
     * 加键不会立刻出问题，但升级 AE2 后可能被忽略或覆盖。
     * sidecar 只存「这一单是给哪个 nodeId 的」，因为 AE2 完全没有这个概念。</p>
     */
    private static final String NBT_TICKETS = "voidcoreCraftTickets";
    /** link 本体在落盘结构里的键名（与 AE2 自己的 "link" 习惯保持一致）。 */
    private static final String NBT_LINK = "link";
    /** sidecar 字段。 */
    private static final String NBT_CRAFT_ID = "craftId";
    private static final String NBT_NODE_ID = "nodeId";
    private static final String NBT_ITEM_ID = "itemId";
    private static final String NBT_AMOUNT = "amount";
    private static final String NBT_CANCEL_REQUESTED = "cancelRequested";

    /**
     * craftId → AE2 的 link 对象。
     *
     * <p><b>为什么必须持有真实 link 对象</b>：{@link #getRequestedJobs()} 要把它交回
     * AE2 去重建 nexus 关联；{@link #jobStateChange} 收到的也是这个对象。
     * 只存 craftId 是不够的 —— {@code CraftingService#addLink} 要的是
     * {@code link instanceof CraftingLink} 的实例。</p>
     *
     * <p><b>为什么同一 craftId 只能有一份</b>：{@code CraftingLinkNexus#add}
     * 用 {@code setRequest} 直接覆盖、没有去重。若新旧两个 link 实例并存，
     * 产物会全部注入<b>后挂上</b>的那个，而旧实例的 {@code isDone()} 读的还是同一个
     * nexus，看起来「正常」但收不到投料。所以恢复时必须用新对象<b>顶替</b>旧对象，
     * 而不是追加。</p>
     */
    private final java.util.Map<UUID, ICraftingLink> links = new java.util.LinkedHashMap<>();

    /** 纯 JDK 的状态账本。判定逻辑全在它里面。 */
    private final CraftTicketRegistry registry;

    /**
     * 取网格的钩子（真实实现是 {@code core.getMainNode().getGrid()}）。
     *
     * <p>抽成函数而不是直接依赖 BE，是为了让本类不必 import
     * {@code PowerCoreBlockEntity}（那会把一条 BE ←→ requester 的双向依赖建立起来，
     * 而且让本类更难测）。返回 {@code null} = 离线。</p>
     */
    private final java.util.function.Supplier<@Nullable IGrid> gridSupplier;

    /**
     * 取动作来源的钩子（真实实现是 {@code IActionSource.ofMachine(core)}）。
     *
     * <p>产物落网时必须带一个 machine 来源，否则 AE2 的存储层不会记录追溯信息。</p>
     */
    private final java.util.function.Supplier<IActionSource> sourceSupplier;

    /**
     * 取「本机可执行节点」的钩子（真实实现是 {@code core.getActionableNode()}）。
     *
     * <p>来自 {@link ICraftingRequester} 的父接口 {@code IActionHost}：
     * AE2 用它做安全规则计算，以及判定「requester 是否还在同一个网格上」——
     * {@code CraftingLinkNexus#isDead} 里就有
     * {@code getRequester().getActionableNode().getGrid() == g} 这一判断，
     * 它决定 nexus 是「正常等待」还是「开始计死亡 tick」。所以这个钩子
     * <b>不能返回 null 除非核心真的离线</b>。</p>
     */
    private final java.util.function.Supplier<@Nullable IGridNode> nodeSupplier;

    public CoreCraftingRequester(CraftTicketRegistry registry,
                                 java.util.function.Supplier<@Nullable IGrid> gridSupplier,
                                 java.util.function.Supplier<IActionSource> sourceSupplier,
                                 java.util.function.Supplier<@Nullable IGridNode> nodeSupplier) {
        this.registry = java.util.Objects.requireNonNull(registry, "registry 不能为空");
        this.gridSupplier = java.util.Objects.requireNonNull(gridSupplier, "gridSupplier 不能为空");
        this.sourceSupplier = java.util.Objects.requireNonNull(sourceSupplier, "sourceSupplier 不能为空");
        this.nodeSupplier = java.util.Objects.requireNonNull(nodeSupplier, "nodeSupplier 不能为空");
    }

    // ---------------------------------------------------------------------------------------
    // IActionHost（ICraftingRequester 的父接口）
    // ---------------------------------------------------------------------------------------

    /**
     * 本机用于安全规则与网格归属判定的节点。
     *
     * <p>返回核心自己的主节点（{@code PowerCoreBlockEntity} 经由
     * {@code AENetworkedBlockEntity → IGridConnectedBlockEntity} 已经实现了这个方法，
     * 这里只是把它转发过来，<b>不另造一个新节点</b>）。</p>
     *
     * <p><b>为什么不能返回 null</b>：{@code CraftingLinkNexus#isDead} 会调用
     * {@code getRequester().getActionableNode().getGrid()}；返回 null 会让它判成
     * 「机器不在网格上」而开始累积死亡计数，约 61 tick 后强制 cancel 我们正在等的单 ——
     * 表现为「合成莫名其妙被取消」。真实的离线情况由 {@link #gridSupplier} 表达，
     * 这里如实返回节点即可。</p>
     */
    @Override
    public IGridNode getActionableNode() {
        return nodeSupplier.get();
    }

    // ---------------------------------------------------------------------------------------
    // ICraftingRequester 三个方法
    // ---------------------------------------------------------------------------------------

    /**
     * 把当前持有的全部 link 交回 AE2，供 {@code CraftingService#addNode} 重建关联。
     *
     * <p><b>调用时机（已核验）</b>：全库只有 {@code CraftingService#addNode} 一处调用它，
     * 而那条路径在 {@code ManagedGridNode#create} 的调用栈内同步执行
     * （{@code GridNode#markReady} → {@code Grid#add} → 遍历服务 {@code addNode}）。
     * 所以本方法必须<b>不做任何懒初始化、不依赖 tick</b> —— 那时 BE 还在
     * {@code onReady()} 里，很多东西尚未就绪。</p>
     *
     * <p><b>为什么返回全部而不是只返回「还活着的」</b>：已终局的单由
     * {@link #jobStateChange} 回调处理并 {@code retire}；这里若提前过滤，
     * 会让「回调没送达」的孤儿单永远无法被 AE2 的 nexus 清理逻辑看到
     * （{@code CraftingLinkNexus#isDead} 约 61 tick 后会强制 cancel 并回调一次）。
     * 宁可多交回去让 AE2 自己判，也不要我方私自吞掉。</p>
     */
    @Override
    public ImmutableSet<ICraftingLink> getRequestedJobs() {
        if (links.isEmpty()) {
            return ImmutableSet.of();
        }
        // 用 ImmutableSet.copyOf 而不是直接包：调用方（AE2）可能持有这个集合，
        // 而我们的 links map 在 tick 中会变。拷贝一次是廉价的保险。
        return ImmutableSet.copyOf(new ArrayList<>(links.values()));
    }

    /**
     * 接收合成产物（AE2 在最终产物产出时调用）。
     *
     * <p><b>⚠ 本方法不是安全的产物接收方案。</b>阶段 2A 没有持久化缓冲区，
     * 未插入的部分会被 AE2 丢弃（它忽略返回值）。这里如实返回插入量 +
     * ERROR 日志，让问题可见而不是隐藏。阶段 2B 会用「ME 存储 + 核心本地
     * 持久化缓冲区」的合计接收量来消灭这条 ERROR。</p>
     *
     * <p>{@code mode} 的两个值都会出现（已核验）：{@code SIMULATE} 来自
     * {@code StorageHelper#poweredInsert} 的探测，{@code MODULATE} 来自 CPU 真正
     * 交付产物。任何副作用都必须在 {@code MODULATE} 才做，否则会被无关的总线操作虚增。</p>
     *
     * @return 实际插入网络的量（{@code 0 <= 返回值 <= amount}）
     */
    @Override
    public long insertCraftedItems(ICraftingLink link, AEKey what, long amount, Actionable mode) {
        // ---- ① SIMULATE 一律直接返回「能收」，绝不做任何副作用 ----
        //
        // 为什么 SIMULATE 可以乐观返回 amount：它只是 AE2 在问「你还能收多少」，
        // 用来决定要不要往这里推。真正的接收量由 MODULATE 决定。
        // 若这里返回 0，AE2 会认为我们收不了，可能让产物走别的路径或干脆不产出 ——
        // 那比「乐观答应」更糟。
        if (mode != Actionable.MODULATE) {
            return amount;
        }

        // ---- ② MODULATE：真正落网 ----
        IGrid grid = gridSupplier.get();
        if (grid == null) {
            // 网格断开。如实返回 0：谎报会让日志失真，而且我们手上没有任何实体
            // 能暂存这些物品（2A 无缓冲区）。ERROR 是为了让 2B 的缓冲区有据可查。
            VoidCore.LOGGER.error(
                    "[voidcore] 队列合成产物无法接收：ME 网格不可用，AE2 将丢弃 {} x {}",
                    amount, what);
            return 0L;
        }

        long inserted;
        try {
            inserted = grid.getStorageService().getInventory()
                    .insert(what, amount, Actionable.MODULATE, sourceSupplier.get());
        } catch (RuntimeException e) {
            // 存储层抛异常时不能让它穿出到 AE2 的 tick 里（会打断整个 CPU 逻辑）。
            // 记录后按「一个都没收」处理 —— 这是最诚实的报告。
            VoidCore.LOGGER.error(
                    "[voidcore] 队列合成产物插入 ME 网络时抛异常，AE2 将丢弃 {} x {}",
                    amount, what, e);
            return 0L;
        }

        if (inserted < amount) {
            // 这条 ERROR 是阶段 2B 的验收目标：缓冲区完成后它应当消失。
            VoidCore.LOGGER.error(
                    "[voidcore] 队列合成产物部分插入失败：{}/{} 未入网（AE2 会丢弃这部分，"
                            + "阶段 2B 的持久化缓冲区将解决此问题）",
                    amount - inserted, what);
        }
        // 刻意不在这里推进 registry 状态：完成判定属于 jobStateChange。
        // 见类注释第 3 条约束。
        return Math.max(0L, Math.min(inserted, amount));
    }

    /**
     * AE2 的权威状态回调：任务从「进行中」变成「完成」或「取消」。
     *
     * <p><b>两个必须处理的语义陷阱（都已核验）</b>：</p>
     * <ol>
     *   <li><b>可能送达两次</b>。取消路径上，{@code CraftingCpuLogic} 在下个 tick
     *       再次看到 {@code link.isCanceled()} 而 {@code finishJob(false)}，
     *       导致 {@code tie.cancel()} 二次进入 nexus 的 {@code cancel}，
     *       而 nexus 的 {@code req} 字段未被清空，于是本方法被第二次调用。
     *       幂等由 {@link CraftTicketRegistry#onStateChanged} 保证。</li>
     *   <li><b>可能完全不送达</b>（区块卸载 / 网格拆除）。所以本方法不能是
     *       唯一的出路 —— 重载后 {@link #restoreFromTag} 会把单恢复成
     *       {@code UNKNOWN} 并占用活动槽，等 AE2 的 nexus 清理逻辑给结论。</li>
     * </ol>
     *
     * <p><b>本方法只处理「属于本核心」的通知</b>：{@code craftId} 不在我方
     * 登记表里时直接忽略。这挡住了玩家手动合成的单和别的核心的队列。</p>
     */
    @Override
    public void jobStateChange(ICraftingLink link) {
        if (link == null) {
            return;
        }
        UUID craftId = link.getCraftingID();
        if (craftId == null) {
            // craftId 为空说明这个 link 本身不合法；记一条就够，不猜。
            VoidCore.LOGGER.warn("[voidcore] 收到 craftId 为空的合成状态回调，已忽略");
            return;
        }

        // 翻译 AE2 的两个布尔成我们自己的状态。顺序很重要：
        // 两者理论上互斥，但若同时为真（不该发生），按「已取消」处理 ——
        // 因为取消意味着材料要退，把它当完成会导致材料账错。
        CraftTicketState newState;
        if (link.isCanceled()) {
            newState = CraftTicketState.CANCELED;
        } else if (link.isDone()) {
            newState = CraftTicketState.DONE;
        } else {
            // 既没完成也没取消：这不该出现在 jobStateChange 里（它只在终局被调用）。
            // 保守处理成 UNKNOWN，占用活动槽，等下一轮 —— 绝不猜。
            newState = CraftTicketState.UNKNOWN;
        }

        boolean advanced = registry.onStateChanged(craftId, newState);
        if (!advanced) {
            // 重复送达 / 未知 craftId / 已是终局 —— 都是正常情况，不刷屏。
            VoidCore.LOGGER.debug(
                    "[voidcore] 合成状态回调被忽略（craftId={}, 当前={}, 新={}）",
                    craftId, registry.describe(), newState);
            return;
        }

        VoidCore.LOGGER.info("[voidcore] 合成单结束：craftId={} → {}", craftId, newState);

        // 终局后把这张单从登记表移除（释放活动槽），并从 links 里摘掉。
        //
        // 为什么 retire 要在 links 移除之前：先摘 link 会让 getRequestedJobs()
        // 少返回一个，而 AE2 的 nexus 仍持着它；等到它被清理时可能又回调一次，
        // 那时我们已经没有这张单，日志会变成「未知 craftId」的噪音。
        // 先 retire（把状态落成终局）再摘，顺序上「状态」比「对象」更权威。
        if (newState.isTerminal() && registry.retire(craftId)) {
            links.remove(craftId);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 落盘 / 恢复
    // ---------------------------------------------------------------------------------------

    /**
     * 把全部在册的合成单写进 NBT。
     *
     * <p>结构：每条一个 compound，内含 AE2 的 link NBT（由
     * {@link ICraftingLink#writeToNBT} 生成，5 个键）+ 我方 sidecar
     * （craftId / nodeId / itemId / amount / cancelRequested）。</p>
     *
     * <p><b>为什么 link 的 NBT 原样嵌进来而不是自己重写</b>：那是 AE2 的内部格式，
     * 我们只负责保存与交回。恢复时必须用
     * {@link StorageHelper#loadCraftingLink} 反序列化，不能自己 {@code new CraftingLink(...)} ——
     * 后者会绑定到内部实现类，AE2 换实现就碎。</p>
     */
    public void saveToTag(CompoundTag parent) {
        List<CraftTicket> tickets = registry.allTickets();
        if (tickets.isEmpty() && links.isEmpty()) {
            return;
        }
        ListTag list = new ListTag();
        for (CraftTicket ticket : tickets) {
            ICraftingLink link = links.get(ticket.craftId());
            if (link == null) {
                // 有账无 link：说明这张单已终局但 retire 没走完，或恢复过但还没重挂。
                // 不写盘 —— 没有 link 的单恢复后无法与 AE2 关联，写了只是垃圾。
                VoidCore.LOGGER.warn(
                        "[voidcore] 合成单 {} 没有对应的 link，跳过落盘（{}）",
                        ticket.craftId(), ticket.describe());
                continue;
            }
            CompoundTag entry = new CompoundTag();
            CompoundTag linkTag = new CompoundTag();
            try {
                link.writeToNBT(linkTag);
            } catch (RuntimeException e) {
                VoidCore.LOGGER.error("[voidcore] 写出合成 link NBT 失败，跳过该单："
                        + ticket.craftId(), e);
                continue;
            }
            entry.put(NBT_LINK, linkTag);
            entry.putUUID(NBT_CRAFT_ID, ticket.craftId());
            entry.putString(NBT_NODE_ID, ticket.nodeId());
            entry.putString(NBT_ITEM_ID, ticket.itemId());
            entry.putLong(NBT_AMOUNT, ticket.amount());
            entry.putBoolean(NBT_CANCEL_REQUESTED, ticket.cancelRequested());
            list.add(entry);
        }
        if (!list.isEmpty()) {
            parent.put(NBT_TICKETS, list);
        }
    }

    /**
     * 从 NBT 恢复合成单。
     *
     * <p><b>本方法必须在允许提交新单之前跑完</b>：
     * {@code AUTO_UPGRADE_QUEUE_DESIGN.md} 的串行策略要求「先恢复旧 link，
     * 再允许队列提交新任务」，否则区块重载后的头几 tick 里旧任务还没重挂进 nexus，
     * 调度器却以为槽是空的，于是提交第二单 —— 两单并行、两笔账。</p>
     *
     * <p>恢复出来的单状态一律是 {@link CraftTicketState#UNKNOWN}：盘上的
     * done/canceled 是保存瞬间的快照，而 nexus 关联不持久化，
     * 所以那两个值不能当作「AE2 现在的看法」。</p>
     *
     * <p><b>恢复失败不抛异常</b>：一个坏条目不应该让整个核心的所有单都丢掉。
     * 逐条 try/catch，坏的那条记 ERROR 并跳过。</p>
     */
    public void restoreFromTag(CompoundTag parent) {
        if (!parent.contains(NBT_TICKETS, Tag.TAG_LIST)) {
            return;   // 旧存档没有这个键 = 从没有过合成单，正常路径
        }
        ListTag list = parent.getList(NBT_TICKETS, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            try {
                restoreOne(entry);
            } catch (RuntimeException e) {
                VoidCore.LOGGER.error(
                        "[voidcore] 恢复第 {} 条合成单失败，已跳过（不影响其余单）", i, e);
            }
        }
        // 恢复完自检一次：出现「同时两张活动单」这种数据损坏时，
        // 宁可大声报出来，也不要静默地带着它跑。
        List<String> problems = registry.selfCheck();
        if (!problems.isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 合成单恢复后自检失败：{}", problems);
        }
    }

    private void restoreOne(CompoundTag entry) {
        if (!entry.contains(NBT_LINK, Tag.TAG_COMPOUND)) {
            VoidCore.LOGGER.warn("[voidcore] 合成单条目缺少 link 字段，跳过");
            return;
        }
        CompoundTag linkTag = entry.getCompound(NBT_LINK);

        // 官方反序列化入口：现代 AE2 唯一的稳定路径（已核验 StorageHelper.java）。
        // 它会校验 "req" 键并绑定到本 requester；缺键或缺 req 会抛 IllegalStateException，
        // 由调用方的 try/catch 兜住。
        ICraftingLink link = StorageHelper.loadCraftingLink(linkTag, this);
        UUID craftId = link.getCraftingID();
        if (craftId == null) {
            VoidCore.LOGGER.warn("[voidcore] 恢复出的 link 没有 craftId，跳过（link NBT 缺失 craftId 键）");
            return;
        }

        String nodeId = entry.getString(NBT_NODE_ID);
        String itemId = entry.getString(NBT_ITEM_ID);
        long amount = entry.getLong(NBT_AMOUNT);
        boolean cancelRequested = entry.getBoolean(NBT_CANCEL_REQUESTED);

        // sidecar 缺失/损坏时无法重建账本：只记警告并跳过。
        // 不「猜一个 nodeId」—— 猜错会让这一单的产出被记到错误的队列项头上。
        if (nodeId.isEmpty() || itemId.isEmpty() || amount <= 0L) {
            VoidCore.LOGGER.warn(
                    "[voidcore] 合成单 {} 的 sidecar 不完整（nodeId='{}', itemId='{}', amount={}），跳过",
                    craftId, nodeId, itemId, amount);
            return;
        }

        CraftTicket persisted = new CraftTicket(craftId, nodeId, itemId, amount,
                CraftTicketState.UNKNOWN, cancelRequested);
        if (registry.restore(persisted)) {
            links.put(craftId, link);
            VoidCore.LOGGER.info(
                    "[voidcore] 已恢复合成单（状态置 UNKNOWN，等 AE2 重新挂接）：{}", persisted.describe());
        } else {
            // 同 craftId 已存在：用新恢复的 link 顶替旧的。
            // 依据：CraftingLinkNexus#add 用 setRequest 覆盖、无去重，
            // 两个实例并存时产物会全部注入后挂上的那个，旧实例收不到料。
            links.put(craftId, link);
            VoidCore.LOGGER.debug("[voidcore] 合成单 {} 已存在，用恢复出的 link 顶替旧对象", craftId);
        }
    }

    // ---------------------------------------------------------------------------------------
    // 诊断
    // ---------------------------------------------------------------------------------------

    /** 当前的活动单（供 {@code QueueContext#activeCraft()} 翻译）。 */
    @Nullable
    public CraftTicket activeTicket() {
        return registry.activeTicket();
    }

    /** 供调试命令：一行状态。 */
    public String describe() {
        return registry.describe() + "（link " + links.size() + " 个）";
    }

    /** 供测试与诊断：当前持有的 link 数。 */
    public int linkCount() {
        return links.size();
    }
}
