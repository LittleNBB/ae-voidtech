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
     * 产物缓冲区的落盘键（阶段 2B）。
     *
     * <p>与合成单分开存：缓冲区是「物品」，单是「任务」，两者的生命周期不同 ——
     * 单可以结束并被 retire，而缓冲区里的物品可能跨越多张单才转存完。</p>
     */
    private static final String NBT_BUFFER = "voidcoreIngestBuffer";
    private static final String NBT_BUFFER_ITEMS = "items";
    private static final String NBT_BUFFER_ITEM = "item";
    private static final String NBT_BUFFER_AMOUNT = "amount";
    private static final String NBT_BUFFER_CAPACITY = "capacity";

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
     * 本地持久化产物缓冲区（阶段 2B）。
     *
     * <p>它承接「ME 网络没能收下」的合成产物。存在理由与全部语义见
     * {@link CraftIngestBuffer} 的类注释 —— 一句话：AE2 不会重试部分插入，
     * 所以我们必须在那一次 {@code insertCraftedItems} 里就把物品接住。</p>
     */
    private final CraftIngestBuffer ingestBuffer;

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
                                 CraftIngestBuffer ingestBuffer,
                                 java.util.function.Supplier<@Nullable IGrid> gridSupplier,
                                 java.util.function.Supplier<IActionSource> sourceSupplier,
                                 java.util.function.Supplier<@Nullable IGridNode> nodeSupplier) {
        this.registry = java.util.Objects.requireNonNull(registry, "registry 不能为空");
        this.ingestBuffer = java.util.Objects.requireNonNull(ingestBuffer, "ingestBuffer 不能为空");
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
        //
        // 目标：**尽可能接住全部**。顺序是「先网络、后缓冲区」，
        // 合计接住量不足时记录真实缺口。
        String itemKey = keyOf(what);

        IGrid grid = gridSupplier.get();
        long inserted = 0L;
        if (grid != null) {
            try {
                inserted = grid.getStorageService().getInventory()
                        .insert(what, amount, Actionable.MODULATE, sourceSupplier.get());
            } catch (RuntimeException e) {
                // 存储层抛异常不能穿出到 AE2 的 tick（会打断整个 CPU 逻辑）。
                // 按「网络一个都没收」处理，然后走缓冲区 —— 物品仍然不丢。
                VoidCore.LOGGER.error(
                        "[voidcore] 队列合成产物插入 ME 网络时抛异常，改走本地缓冲区：{}", what, e);
                inserted = 0L;
            }
        } else {
            // 网格断开：这是**正常可恢复**状态（线缆被拆、区块卸载）。
            // 全部进缓冲区，等网络恢复后转存 —— 这正是缓冲区存在的理由之一。
            VoidCore.LOGGER.info(
                    "[voidcore] ME 网格不可用，合成产物 {} 件先存入本地缓冲区：{}", amount, what);
        }
        inserted = Math.max(0L, Math.min(inserted, amount));

        long leftover = amount - inserted;
        long buffered = 0L;
        if (leftover > 0L) {
            // 【阶段 2B 的核心】未插入部分全部进本地持久化缓冲区。
            //
            // AE2 忽略我们的返回值并照样 finishJob(true)（源码自认可能丢物），
            // 所以它不会重试。我们必须在这一次调用里就把剩下的接住，
            // 否则那部分就真的蒸发了。
            buffered = ingestBuffer.accept(itemKey, leftover);
            if (buffered < leftover) {
                // 连缓冲区也装不下：这是**真正的丢物**。此时无论做什么都救不回来，
                // 只能如实记录缺口。这种情形本应由提交前的容量预留校验挡住
                // （canReserve），走到这里说明预留判断与实际不符 —— 是数据异常。
                VoidCore.LOGGER.error(
                        "[voidcore] 队列合成产物无法完整接收：{}/{} 既未入网也超出缓冲区容量"
                                + "（缓冲区 {}）。这部分将被 AE2 丢弃。"
                                + "这说明提交前的容量预留校验失效，请报告此日志",
                        leftover - buffered, what, ingestBuffer.describe());
            } else {
                VoidCore.LOGGER.info(
                        "[voidcore] 合成产物部分入网（{}），其余 {} 件已存入本地缓冲区：{}",
                        inserted, buffered, what);
            }
        }
        // 刻意不在这里推进 registry 状态：完成判定属于 jobStateChange。
        // 见类注释第 3 条约束。
        //
        // 返回值语义：返回到手总量（入网 + 缓冲）。这不是「骗 AE2」——
        // 那些物品确实被我们接住了，只是暂时存在核心缓冲区里而不是网络里。
        return Math.max(0L, Math.min(inserted + buffered, amount));
    }

    /**
     * 把 AE2 的 {@link AEKey} 转成本项目缓冲区用的字符串键。
     *
     * <p>用 {@code AEItemKey#toStack} 拿一个 {@code ItemStack} 再取注册名，
     * 而不是 {@code toString()}：后者在带 NBT / 组件的物品上会给出不稳定格式，
     * 而缓冲区的键必须是<b>跨存档稳定</b>的（它进 NBT）。</p>
     *
     * <p>非物品 key（流体等）返回其 {@code toString()}：本队列目前只合成物品，
     * 但返回一个可读的键比返回 null 更好 —— 至少它会在诊断里显示出来，
     * 而不是变成一个空指针。</p>
     */
    private static String keyOf(AEKey what) {
        if (what instanceof AEItemKey itemKey) {
            var stack = itemKey.toStack(1);
            if (!stack.isEmpty()) {
                return net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getKey(stack.getItem()).toString();
            }
        }
        return String.valueOf(what);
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
    // 产物缓冲区的转存（阶段 2B）
    // ---------------------------------------------------------------------------------------

    /**
     * 把缓冲区里的产物转存回 ME 网络。**应当每 tick 调用一次。**
     *
     * <p>转存的顺序与「防重复插入」的机制全在 {@link CraftIngestBuffer#flush} 里：
     * 只扣「实际插入成功」的量，没进去的原样留着下次再试。本方法只负责
     * 「把字符串 id 解析回 AEKey 并真的插进网络」这一件必须碰 AE2 的事。</p>
     *
     * <p>网格不可用时<b>直接返回</b>，不消耗任何账目 —— 缓冲区内容原样等待。
     * 这是「网络离线不丢物」的实现点。</p>
     *
     * @return 本次实际转存出去的件数（{@code 0} = 没有可转存的 / 网络不可用）
     */
    public long flushIngestBuffer() {
        if (ingestBuffer.isEmpty()) {
            return 0L;
        }
        IGrid grid = gridSupplier.get();
        if (grid == null) {
            return 0L;   // 离线：留着，等恢复
        }

        long[] total = {0L};
        List<CraftIngestBuffer.Flushed> flushed = ingestBuffer.flush((itemId, want) -> {
            AEItemKey key = resolveItemKey(itemId);
            if (key == null) {
                // 解析不出来（物品被移除 / id 写错）：返回 0 让它留在账上。
                // 不主动丢弃 —— 一个装不回去的物品也应该让玩家看见，而不是悄悄消失。
                VoidCore.LOGGER.warn(
                        "[voidcore] 缓冲区里的物品 id 无法解析，保持原样：{}", itemId);
                return 0L;
            }
            try {
                long inserted = grid.getStorageService().getInventory()
                        .insert(key, want, Actionable.MODULATE, sourceSupplier.get());
                total[0] += Math.max(0L, Math.min(inserted, want));
                return inserted;
            } catch (RuntimeException e) {
                VoidCore.LOGGER.error(
                        "[voidcore] 缓冲区转存时插入 ME 网络失败（{}），下次再试", itemId, e);
                return 0L;
            }
        });

        if (!flushed.isEmpty()) {
            VoidCore.LOGGER.debug("[voidcore] 缓冲区转存 {} 条：{}", flushed.size(), flushed);
        }
        return total[0];
    }

    /**
     * 把字符串 item id 解析成 {@link AEItemKey}。
     *
     * <p>用 {@code ResourceLocation.tryParse} + {@code BuiltInRegistries.ITEM.get}：
     * 解析失败返回 {@code null} 而不是抛异常 —— 缓冲区里存着一个已经不存在的物品 id
     * 是可能的（整合包改过），那不该让整个转存循环崩掉。</p>
     */
    @Nullable
    private static AEItemKey resolveItemKey(String itemId) {
        var rl = net.minecraft.resources.ResourceLocation.tryParse(itemId);
        if (rl == null) {
            return null;
        }
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(rl);
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            return null;
        }
        return AEItemKey.of(item);
    }

    /** 供 {@code QueueContext} / 诊断命令用：缓冲区当前状态。 */
    public CraftIngestBuffer ingestBuffer() {
        return ingestBuffer;
    }

    /**
     * 提交前的容量预留校验（阶段 2B 的准入门槛之一）。
     *
     * <p>AE2 是在任务<b>跑到最后</b>才投交付物的，那时若缓冲区装不下就已经晚了
     * （AE2 会丢弃）。所以必须在 {@code submitJob} 之前确认
     * 「缓冲区剩余 + 网络当前可插入量」≥ 计划产物量。</p>
     *
     * <p><b>为什么只校验缓冲区而不是「网络 + 缓冲区」的合计</b>：网络的可插入量
     * 无法可靠预知（有存储单元但爆满、有优先级拦截等情况），而且它在合成期间会变化。
     * 缓冲区是<b>我们唯一能保证</b>的兜底容量，所以以它为准是保守且可判定的。
     * 网络能收更多当然更好，但那不是我们可以承诺的。</p>
     *
     * @param plannedAmount 计划产物的数量（{@code plan.finalOutput().amount()}）
     * @return 缓冲区能否独立兜住全部产物
     */
    public boolean canReserveFor(long plannedAmount) {
        return ingestBuffer.canReserve(plannedAmount);
    }

    // ---------------------------------------------------------------------------------------
    // 落盘 / 恢复
    // ---------------------------------------------------------------------------------------

    /**
     * 把全部在册的合成单与产物缓冲区写进 NBT。
     *
     * <p><b>本方法只做「MC 类型 ↔ TagNode」的机械适配</b>：全部字段映射、默认值、
     * fail-closed 判定都在 {@link CraftPersistCodec} 里，因此那些语义
     * 可以进 {@code test} 源集被穷举测试（{@code CompoundTag} 是 MC 类型，进不了）。</p>
     *
     * <p>结构：每条单一个 compound，内含 AE2 的不透明 link NBT（由
     * {@link ICraftingLink#writeToNBT} 生成，5 个键）+ 我方 sidecar。
     * <b>绝不往 link 里加我们自己的键</b>：那是 AE2 的内部格式，
     * 加键不会立刻出问题，但升级 AE2 后可能被忽略或覆盖。</p>
     *
     * <p>缓冲区与单分开写：缓冲区里的物品可能跨越多张单才转存完，
     * 它的生命周期比单长。所以即使没有任何单，缓冲区也必须落盘 ——
     * 否则「单结束 + 物品还在缓冲」这个状态一旦退出重进就丢物。</p>
     */
    public void saveToTag(CompoundTag parent) {
        CompoundTagNode root = new CompoundTagNode(parent);

        List<CraftTicket> tickets = registry.allTickets();
        int written = 0;
        for (CraftTicket ticket : tickets) {
            ICraftingLink link = links.get(ticket.craftId());
            if (link == null) {
                // 有账无 link：这张单无法与 AE2 重建关联，写了也只是垃圾。
                VoidCore.LOGGER.warn(
                        "[voidcore] 合成单 {} 没有对应的 link，跳过落盘（{}）",
                        ticket.craftId(), ticket.describe());
                continue;
            }
            // 先把 AE2 的 link NBT 写进一个独立 CompoundTag，
            // 再交给编解码层嵌进结构（编解码层不解析它的内容）。
            CompoundTag linkTag = new CompoundTag();
            try {
                link.writeToNBT(linkTag);
            } catch (RuntimeException e) {
                VoidCore.LOGGER.error("[voidcore] 写出合成 link NBT 失败，跳过该单："
                        + ticket.craftId(), e);
                continue;
            }
            CraftPersistCodec.encodeTicket(root, written,
                    new CompoundTagNode(linkTag), ticket);
            written++;
        }

        CraftPersistCodec.encodeBuffer(root, ingestBuffer);
    }

    /**
     * 从 NBT 恢复合成单与产物缓冲区。
     *
     * <p><b>顺序：先缓冲区，后合成单。</b>缓冲区里是<b>已经到手的物品</b>，
     * 它比「任务进行到哪」更不该丢；而且先恢复它能让紧随其后的
     * {@link #flushIngestBuffer} 在第一时间开始转存。</p>
     *
     * <p><b>本方法必须在允许提交新单之前跑完</b>：
     * {@code AUTO_UPGRADE_QUEUE_DESIGN.md} 的串行策略要求「先恢复旧 link，
     * 再允许队列提交新任务」，否则区块重载后的头几 tick 里旧任务还没重挂进 nexus，
     * 调度器却以为槽是空的，于是提交第二单 —— 两单并行、两笔账。</p>
     *
     * <p><b>fail-closed</b>：单条损坏只丢该条（记 ERROR + 原因），不让整批丢失；
     * 且<b>绝不</b>把「link 读不出来」推断为「任务已完成」——
     * 推断失败为成功会让队列跳过一次本该执行的升级，且没有任何痕迹。</p>
     */
    public void restoreFromTag(CompoundTag parent) {
        CompoundTagNode root = new CompoundTagNode(parent);

        // ---- ① 先恢复产物缓冲区 ----
        restoreBuffer(root);

        // ---- ② 再恢复合成单 ----
        //
        // 整批解码包一层 catch：解码层承诺 fail-closed（坏条目丢弃并报告），
        // 但「承诺」不该是加载路径的唯一防线 —— 一个未预料的异常若穿出去，
        // 会让整个 BE 的 loadTag 失败、核心读档崩掉。宁可丢掉这批合成单并记 ERROR。
        CraftPersistCodec.DecodeResult decoded;
        try {
            decoded = CraftPersistCodec.decodeTickets(root);
        } catch (RuntimeException e) {
            VoidCore.LOGGER.error(
                    "[voidcore] 合成单批次解码失败，本批全部丢弃（不推断为已完成）。"
                            + "队列会重新评估相关节点：", e);
            decoded = new CraftPersistCodec.DecodeResult(List.of(), List.of());
        }
        for (CraftPersistCodec.DroppedEntry dropped : decoded.dropped()) {
            VoidCore.LOGGER.error(
                    "[voidcore] 合成单第 {} 条落盘数据非法，已丢弃：{}",
                    dropped.index(), dropped.reason());
        }
        for (CraftPersistCodec.PersistedTicket persisted : decoded.tickets()) {
            restoreOne(persisted);
        }

        // ---- ③ 自检 ----
        // 出现「同时两张活动单」这种数据损坏时，宁可大声报出来，
        // 也不要静默地带着它跑。
        List<String> problems = registry.selfCheck();
        if (!problems.isEmpty()) {
            VoidCore.LOGGER.error("[voidcore] 合成单恢复后自检失败：{}", problems);
        }
    }

    /**
     * 恢复产物缓冲区。
     *
     * <p>容量以<b>当前实例</b>为准：容量是核心的属性，不是存档的属性；
     * 用旧容量可能超出当前允许值。盘上的 capacity 只用于诊断日志。</p>
     */
    private void restoreBuffer(CompoundTagNode root) {
        CraftPersistCodec.BufferResult result = CraftPersistCodec.decodeBuffer(root);
        for (CraftPersistCodec.DroppedEntry dropped : result.dropped()) {
            VoidCore.LOGGER.error(
                    "[voidcore] 产物缓冲区第 {} 条落盘数据非法，已丢弃：{}",
                    dropped.index(), dropped.reason());
        }
        if (result.savedCapacity() > 0 && result.savedCapacity() != ingestBuffer.capacity()) {
            VoidCore.LOGGER.info(
                    "[voidcore] 产物缓冲区容量与存档不同（存档 {}，当前 {}），以当前为准",
                    result.savedCapacity(), ingestBuffer.capacity());
        }
        if (result.entries().isEmpty()) {
            return;
        }
        long dropped = ingestBuffer.restore(result.entries());
        if (dropped > 0L) {
            // 数据异常：存档里的缓冲量超过当前容量。这些物品是真的没了。
            VoidCore.LOGGER.error(
                    "[voidcore] 产物缓冲区恢复时容量不足，丢弃 {} 件（当前 {}）。"
                            + "这通常意味着核心的缓冲区容量被调小过",
                    dropped, ingestBuffer.describe());
        } else {
            VoidCore.LOGGER.info("[voidcore] 已恢复产物缓冲区：{}", ingestBuffer.describe());
        }
    }

    /**
     * 恢复一条合成单（数据已由编解码层校验过）。
     *
     * <p>这里只剩「AE2 反序列化 + 登记」两件事：字段合法性、fail-closed 判定
     * 全部已经由 {@link CraftPersistCodec} 做完并测过。</p>
     */
    private void restoreOne(CraftPersistCodec.PersistedTicket persisted) {
        CraftTicket ticket = persisted.ticket();
        TagNode linkNode = persisted.linkTag();
        if (!(linkNode instanceof CompoundTagNode compoundLink)) {
            // 编解码层产出的 linkTag 一定是 CompoundTagNode（由 saveToTag/测试构造）。
            // 走到这里说明有人换了 TagNode 实现，属于编程错误。
            VoidCore.LOGGER.error(
                    "[voidcore] 合成单 {} 的 link 不是 CompoundTag 载体，无法交给 AE2，跳过",
                    ticket.craftId());
            return;
        }

        // 官方反序列化入口：现代 AE2 唯一的稳定路径（已核验 StorageHelper.java）。
        // 它会校验 "req" 键并绑定到本 requester；缺键或缺 req 会抛 IllegalStateException。
        ICraftingLink link;
        try {
            link = StorageHelper.loadCraftingLink(compoundLink.tag(), this);
        } catch (RuntimeException e) {
            // 关键：解析失败**不是**「任务已完成」。这条单被丢弃，
            // 队列会重新评估该节点（可能重新下单）。
            // 绝不在这里编一个 DONE —— 那会跳过一整个升级且无痕迹。
            VoidCore.LOGGER.error(
                    "[voidcore] 合成单 {} 的 link 无法反序列化，已丢弃该条（不推断为已完成）：{}",
                    ticket.craftId(), e.toString());
            return;
        }

        UUID craftId = link.getCraftingID();
        if (craftId == null || !craftId.equals(ticket.craftId())) {
            // craftId 对不上：link 与 sidecar 不是同一单。丢弃，不猜。
            VoidCore.LOGGER.error(
                    "[voidcore] 合成单的 craftId 与 link 不一致（sidecar={}, link={}），已丢弃",
                    ticket.craftId(), craftId);
            return;
        }

        if (registry.restore(ticket)) {
            links.put(craftId, link);
            VoidCore.LOGGER.info(
                    "[voidcore] 已恢复合成单（状态 {}）：{}", ticket.state(), ticket.describe());
        } else {
            // 同 craftId 已存在：用新恢复的 link 顶替旧的。
            // 依据：CraftingLinkNexus#add 用 setRequest 覆盖、无去重，
            // 两个实例并存时产物会全部注入后挂上的那个，旧实例收不到料。
            links.put(craftId, link);
            VoidCore.LOGGER.debug("[voidcore] 合成单 {} 已存在，用恢复出的 link 顶替旧对象", craftId);
        }
    }

    /**
     * {@link TagNode} 的 MC 侧适配器：每个方法都是一行 {@code CompoundTag} 转发。
     *
     * <p><b>刻意保持极薄</b>：本类的存在意义是让 {@link CraftPersistCodec}
     * 的可测部分尽可能大、让这层不可测的适配尽可能小。任何「判断逻辑」
     * 都不该出现在这里 —— 它一旦复杂，就又回到「存档逻辑只能实机验」的老问题。</p>
     *
     * <p>唯一的非单映射是 {@link #hasNonEmptyChild}：{@code CompoundTag} 没有
     * 「这个子 compound 是否为空」的直接判据，所以取出来看 {@code isEmpty()}。</p>
     */
    static final class CompoundTagNode implements TagNode {

        private final CompoundTag tag;

        CompoundTagNode(CompoundTag tag) {
            this.tag = java.util.Objects.requireNonNull(tag, "tag 不能为空");
        }

        /** 供 AE2 反序列化取回原始 CompoundTag。 */
        CompoundTag tag() {
            return tag;
        }

        @Override
        public void putString(String key, String value) {
            tag.putString(key, value);
        }

        @Override
        public void putLong(String key, long value) {
            tag.putLong(key, value);
        }

        @Override
        public void putInt(String key, int value) {
            tag.putInt(key, value);
        }

        @Override
        public void putBoolean(String key, boolean value) {
            tag.putBoolean(key, value);
        }

        @Override
        public void putUuid(String key, UUID value) {
            tag.putUUID(key, value);
        }

        @Override
        public TagNode child(String key) {
            CompoundTag existing = tag.getCompound(key);
            if (existing.isEmpty() && !tag.contains(key, Tag.TAG_COMPOUND)) {
                tag.put(key, existing);   // 确保键以 COMPOUND 类型存在
            }
            return new CompoundTagNode(existing);
        }

        @Override
        public TagNode listEntry(String key, int index) {
            ListTag list;
            if (tag.contains(key, Tag.TAG_LIST)) {
                list = tag.getList(key, Tag.TAG_COMPOUND);
            } else {
                list = new ListTag();
                tag.put(key, list);
            }
            while (list.size() <= index) {
                list.add(new CompoundTag());
            }
            CompoundTag entry = list.getCompound(index);
            list.set(index, entry);   // getCompound 返回的是引用，但保险起见写回
            return new CompoundTagNode(entry);
        }

        @Override
        public boolean has(String key) {
            return tag.contains(key);
        }

        @Override
        public String getString(String key, String def) {
            return tag.contains(key, Tag.TAG_STRING) ? tag.getString(key) : def;
        }

        @Override
        public long getLong(String key, long def) {
            return tag.contains(key, Tag.TAG_LONG) ? tag.getLong(key) : def;
        }

        @Override
        public int getInt(String key, int def) {
            return tag.contains(key, Tag.TAG_INT) ? tag.getInt(key) : def;
        }

        @Override
        public boolean getBoolean(String key, boolean def) {
            // NBT 的布尔值实际是 BYTE；CompoundTag 的 contains(BOOLEAN) 会查 TAG_BYTE。
            return tag.contains(key, Tag.TAG_BYTE) ? tag.getBoolean(key) : def;
        }

        @Nullable
        @Override
        public UUID getUuid(String key) {
            // 用 tryParse 语义：MC 的 getUUID 在非 UUID 类型上会返回全零 UUID
            // （不是 null），所以先判类型再取，避免把全零 UUID 当成合法身份。
            if (!tag.contains(key, Tag.TAG_INT_ARRAY)) {
                return null;
            }
            return tag.getUUID(key);
        }

        @Override
        public boolean hasNonEmptyChild(String key) {
            if (!tag.contains(key, Tag.TAG_COMPOUND)) {
                return false;
            }
            return !tag.getCompound(key).isEmpty();
        }

        @Nullable
        @Override
        public TagNode getChild(String key) {
            if (!tag.contains(key, Tag.TAG_COMPOUND)) {
                return null;
            }
            return new CompoundTagNode(tag.getCompound(key));
        }

        @Override
        public List<TagNode> getList(String key) {
            if (!tag.contains(key, Tag.TAG_LIST)) {
                return List.of();
            }
            ListTag list = tag.getList(key, Tag.TAG_COMPOUND);
            List<TagNode> out = new ArrayList<>(list.size());
            for (int i = 0; i < list.size(); i++) {
                out.add(new CompoundTagNode(list.getCompound(i)));
            }
            return List.copyOf(out);
        }

        @Override
        public int listSize(String key) {
            return tag.contains(key, Tag.TAG_LIST) ? tag.getList(key, Tag.TAG_COMPOUND).size() : 0;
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
