package dev.voidcore.upgrade.queue.craft;

import dev.voidcore.structure.FormationState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.google.common.collect.ImmutableSet;

import org.jetbrains.annotations.Nullable;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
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
 * <h2>阶段 3：真实提交已开放</h2>
 * <p>阶段 2A 时本类<b>不提供任何发起合成的方法</b>，提交路径被一道写死的常量挡住。
 * 阶段 3 补齐了真实提交，形状刻意照抄 AE2 自己的用法
 * （{@code MultiCraftingTracker#handleCrafting}，已源码核验）：</p>
 * <pre>
 * ① {@code ICraftingService#beginCraftingCalculation(...)}   → 后台线程算，立刻返回 Future
 * ② 后续 tick 轮询 {@code Future#isDone()} → {@code get()}      → 拿到 ICraftingPlan
 * ③ 服务端主线程复核（{@link CraftSubmitGate}）+ 容量预留
 * ④ {@code ICraftingService#submitJob(plan, this, null, true, src)} → link
 * </pre>
 * <p>第 ① 步必须在主线程之外，否则一棵大配方树的模拟会直接卡住整个服务器 tick；
 * 第 ③④ 步必须在主线程，因为 {@code submitJob} 会改 CPU 状态。这个「异步算、同步交」
 * 的分界与 AE2 自己的 {@code CraftConfirmMenu} 完全一致。</p>
 *
 * <h2>一条不变式：一次只有一个计算或一次只有一个活动单</h2>
 * <p>「计算中」与「已提交」由两个不同的载体表达，但它们<b>合起来</b>构成
 * 「这台核心当前有一件事在推进」：</p>
 * <ul>
 *   <li>计算中 → {@link CraftCalculationSlot}（AE2 那边还没有任何单）；</li>
 *   <li>已提交 → {@link CraftTicketRegistry} 的活动槽（AE2 那边有 link）。</li>
 * </ul>
 * <p>两者任一非空就拒绝发起新的计算（{@link #hasPendingWork()}）。
 * 少了任何一半都会产生「同时两个」：只看 registry 时，计算期间槽是空的，
 * 调度器每 20 tick 就会再排一个计算；只看 slot 时，已提交的单不会被看到。</p>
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
     * 全部外部事实的提供者（网格 / 节点 / 所有者 / 队列 / 缺口 / 游戏时钟）。
     *
     * <p>把六个 {@code Supplier} 收成一个接口（阶段 3）：复核需要的每个事实
     * 都对应 {@link CraftEnvironment} 的一个方法，于是「判什么」与「从哪取」
     * 一一对应，不需要在构造函数里堆一串 lambda。</p>
     */
    private final CraftEnvironment env;

    /**
     * 本轮生命周期里，{@link #restoreFromTag} 是否<b>正常跑完</b>（没有中途抛异常）。
     *
     * <h2>它守的是什么（不要把它理解成「有没有存过单」）</h2>
     * <p>{@code loadTag} 对<b>每一个</b>区块加载的 BE 都会调用，包括全新放置、
     * 从没存过任何合成单的核心（那时 tag 是空的，{@code saveToTag} 一个键都没写）。
     * 所以本字段<b>不能</b>用来区分「老核有单」与「新核无单」—— 两者都会把它置真。</p>
     *
     * <p>它真正守的是 <b>fail-closed</b>：{@code restoreFromTag} 内部有多处可能抛异常
     * （缓冲区解码、批次解码兜底之外的意外、自检等）。若恢复中途炸了，
     * 我们<b>不该</b>在 {@code create()} 之后宣称「恢复已完成」——
     * 那会让孤儿诊断在一个数据其实没读全的核上通过前提。
     * 把赋值放在方法<b>末尾</b>，就是让「中途抛异常 → 不置真」这条性质由控制流保证，
     * 而不是靠调用方记得检查。</p>
     *
     * <p><b>不落盘、不跨生命周期</b>：{@link #invalidateRecovery()} 会复位它。</p>
     */
    private boolean restoredThisLifecycle;

    /**
     * 本实例的 {@link #restoreFromTag} 是否<b>被调用过</b>（无论成功失败）。
     *
     * <h2>为什么需要它与 {@link #restoredThisLifecycle} 分开</h2>
     * <p>这两个字段回答不同的问题：</p>
     * <table border="1">
     *   <caption>两个字段的分工</caption>
     *   <tr><th>场景</th><th>{@code restoreAttempted}</th><th>{@code restoredThisLifecycle}</th></tr>
     *   <tr><td>新放置的核心（从没读过档）</td><td>false</td><td>false</td></tr>
     *   <tr><td>读档正常跑完</td><td>true</td><td>true</td></tr>
     *   <tr><td>读档中途抛异常</td><td>true</td><td><b>false</b></td></tr>
     * </table>
     *
     * <p><b>关键区别是最上面那一行</b>：新放置的核心从来没有 NBT 可读
     * （AE2 在方块被放置时不会调 {@code loadAdditional}），于是
     * {@code restoreFromTag} 压根不会被调用。若只用 {@code restoredThisLifecycle}
     * 判断，那颗核会<b>永远不会</b>宣称「恢复已完成」—— 而恢复完成是
     * {@link CraftSubmitGate} 的第 ⑥ 条前置，结果就是「新放的核永远不下单」。
     * 那是最容易在实机里踩到、也最难归因的一类 bug。</p>
     *
     * <p>而「读过档但中途抛异常」（第三行）仍然必须<b>保守</b>：
     * 我们连自己读到了什么都没把握，不该宣称 AE2 已认领。
     * 于是判据是「没读过档（没什么可恢复）」<b>或</b>「读档正常跑完」。</p>
     */
    private boolean restoreAttempted;

    /**
     * 合成单到终局时的通知回调（参数是该单归属的队列项 nodeId）。
     *
     * <p><b>它解决什么问题</b>：玩家删掉一个正在合成的队列项时，我们只能标记
     * 「待移除」—— 因为那时产物可能还在 CPU 里、退款可能还在路上。
     * 真正能删的时刻是「AE2 给出权威终局」的那一刻，而那个时刻只在这里发生
     * （{@link #jobStateChange}）。没有这个回调，被标记的队列项会<b>永远</b>停在
     * 待移除状态 —— 玩家看到一项删不掉，且没有任何提示。</p>
     *
     * <p><b>为什么是 {@code Consumer<String>} 而不是直接持有 UpgradeQueue</b>：
     * 本包（{@code ...queue.craft}）不能反向依赖 {@code ...queue} 包（包间环），
     * 而且 requester 也不该知道「队列」这个概念存在。它只负责说一句
     * 「这一单（属于某节点）结束了」，怎么处理由 BE 决定。</p>
     *
     * <p><b>可以为 {@code null}</b>：测试与纯逻辑场景不需要队列。调用点已做判空。</p>
     *
     * <p><b>调用时机是"终局"而不是"每次状态变化"</b>：中间态（SUBMITTED →
     * CANCEL_REQUESTED）不该触发它 —— 取消还没确认，那时删队列项正是要避免的事。</p>
     */
    @Nullable
    private final java.util.function.Consumer<String> onTerminal;

    /**
     * 「一次只有一个计算」的槽位（阶段 3）。
     *
     * <p>它与 {@link #registry} 的活动槽合起来构成「这台核心当前有一件事在推进」。
     * 分开的理由见类注释：计算期间 AE2 那边<b>还没有单</b>，所以活动槽是空的 ——
     * 只看活动槽会让调度器每 20 tick 再排一个同款计算。</p>
     */
    private final CraftCalculationSlot calculationSlot = new CraftCalculationSlot();

    /**
     * 进行中计算的 {@link java.util.concurrent.Future}（{@code null} = 没有）。
     *
     * <p>由 AE2 的 {@code CRAFTING_POOL} 在后台线程完成，本类<b>只从主线程轮询</b>
     * （{@code isDone()} / {@code get()}）—— 这正是 AE2 自己在
     * {@code MultiCraftingTracker} 与 {@code CraftConfirmMenu#broadcastChanges} 里的用法。
     * 绝不在后台线程里碰 {@link #registry} 或任何 MC 状态。</p>
     */
    @Nullable
    private java.util.concurrent.Future<ICraftingPlan> pendingCalculation;

    /**
     * 暂时性失败的退避表（阶段 3）。
     *
     * <p>键是「队列项 + 物品」：算不出 / CPU 没空 / 缺料这些<b>注定会自愈</b>的失败
     * 若不留痕迹，调度器会每 20 tick 重算一次完整配方树 —— 那是常态化的后台负载，
     * 而玩家完全看不到原因。退避曲线的选择见 {@link CraftRetryThrottle}。</p>
     */
    private final CraftRetryThrottle retryThrottle = new CraftRetryThrottle();

    /**
     * {@code IActionHost} 常量：没有任何节点时的空实现会违背 AE2 的死亡判定，
     * 所以 {@link #getActionableNode()} 直接转发 {@link CraftEnvironment#actionableNode()}。
     */

    /**
     * 构造一个「只有环境、没有终局回调」的 requester。
     *
     * <p>保留这个重载是因为诊断/测试场景不需要回调；生产路径用带回调的那个。</p>
     */
    public CoreCraftingRequester(CraftTicketRegistry registry,
                                 CraftIngestBuffer ingestBuffer,
                                 CraftEnvironment env) {
        this(registry, ingestBuffer, env, null);
    }

    /**
     * 带终局回调的构造器。
     *
     * @param onTerminal 合成单到终局时收到它的 nodeId；{@code null} = 不通知
     */
    public CoreCraftingRequester(CraftTicketRegistry registry,
                                 CraftIngestBuffer ingestBuffer,
                                 CraftEnvironment env,
                                 @Nullable java.util.function.Consumer<String> onTerminal) {
        this.registry = java.util.Objects.requireNonNull(registry, "registry 不能为空");
        this.ingestBuffer = java.util.Objects.requireNonNull(ingestBuffer, "ingestBuffer 不能为空");
        this.env = java.util.Objects.requireNonNull(env, "env 不能为空");
        this.onTerminal = onTerminal;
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
     * 表现为「合成莫名其妙被取消」。真实的离线情况由 {@link CraftEnvironment#grid()}
     * 表达，这里如实返回节点即可。</p>
     */
    @Override
    public IGridNode getActionableNode() {
        return env.actionableNode();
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

        IGrid grid = env.grid();
        long inserted = 0L;
        if (grid != null) {
            try {
                inserted = grid.getStorageService().getInventory()
                        .insert(what, amount, Actionable.MODULATE, env.source());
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

        // nodeId 必须在 retire 之前取：retire 会把这张单从登记表移除，
        // 之后就再也查不到它属于哪个队列项了。
        String currentNodeId = nodeIdOf(craftId);

        VoidCore.LOGGER.info("[voidcore] 合成单结束：craftId={} → {}", craftId, newState);

        // ---- 队列侧收尾：把「待移除」的队列项真正删掉 ----
        //
        // 【为什么在这里，而不是在 registry 里】
        // 这一层是 MC/AE2 适配层，它同时认识「合成单」与「队列」（通过 onTerminal 回调），
        // 而 registry 是纯 JDK 层，它不认识 UpgradeQueue，也不该认识。
        //
        // 【为什么必须在 retire 之前】
        // 紧接着的 retire 会把这张单从登记表移除，之后就再也查不到它的 nodeId 了。
        // 顺序反了 = 找不到该删哪一项 = 队列项永远停在「待移除」。
        //
        // 【为什么传节点 id 而不是 craftId】
        // 队列项的身份是 nodeId（队列按 nodeId 去重），craftId 只是这次合成任务的编号。
        if (onTerminal != null) {
            try {
                onTerminal.accept(currentNodeId);
            } catch (RuntimeException e) {
                // 队列收尾失败不该影响 AE2 那边的状态推进（那张单已经结束了）。
                // 记下来，让「队列项卡在待移除」变成一条可查的日志，而不是静默失败。
                VoidCore.LOGGER.error(
                        "[voidcore] 合成单结束时通知队列失败（nodeId={}），该队列项可能停在「待移除」",
                        currentNodeId, e);
            }
        }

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

    /**
     * 按 craftId 查它归属的队列项 nodeId；查不到（已被移除 / 未知）返回 {@code null}。
     *
     * <p>「查不到」是正常路径而不是错误：回调可能重复送达，而第一次已经把它 retire 了。</p>
     */
    @Nullable
    private String nodeIdOf(UUID craftId) {
        for (CraftTicket t : registry.allTickets()) {
            if (t.craftId().equals(craftId)) {
                return t.nodeId();
            }
        }
        return null;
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
        IGrid grid = env.grid();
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
                        .insert(key, want, Actionable.MODULATE, env.source());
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
     * 重新探测当前内存中已有 link 的真实状态。
     *
     * <h2>⚠ 它不是「恢复」，是「探测」—— 这一点决定了它的全部能力边界</h2>
     * <p>两条已核验的硬事实把它压到了这个范围：</p>
     * <ol>
     *   <li><b>运行时没有 link 的数据来源</b>。{@link CraftTicket} 只存身份与状态，
     *       <b>不含 link NBT</b>；link 对象只在 {@link #restoreFromTag} 时从 NBT 反序列化
     *       并放进 {@link #links}。所以对「内存里 UNKNOWN 且 {@code links} 里没有对象」的单，
     *       {@code StorageHelper.loadCraftingLink} <b>没有参数可喂</b> —— 无从恢复，
     *       只能等下次重启后从落盘数据再试一次。</li>
     *   <li><b>运行时没有重挂 API</b>。{@code addLink} 只存在于内部类
     *       {@code appeng.me.service.CraftingService}（不在 {@code ICraftingService} 接口上）。
     *       而 AE2 本来就会在节点加入网格时（{@code CraftingService#addNode}）
     *       遍历 {@code getRequestedJobs()} 自动重挂 —— 所以我们不需要、也不应该自己调它。</li>
     * </ol>
     *
     * <h2>它做什么</h2>
     * <p>遍历参与观测的单，对每个 link 读 {@code isDone()} / {@code isCanceled()}，
     * <b>只把它们报出来</b>。仅此而已 —— 一个字节都不写。</p>
     *
     * <h2>它绝不做什么（按 2026-12-02 裁决逐条）</h2>
     * <ul>
     *   <li><b>不改任何状态</b>：不调 {@code registry.onStateChanged}。观察到终局不等于
     *       这是一个可以据以行动的证据 —— 裁决要求「不得伪造终局回调」。</li>
     *   <li><b>不 retire、不摘 link</b>：原实现仅凭一次 {@code isDone()} 采样就执行
     *       {@code retire + links.remove}，这被明确否决。理由是无法证明 {@code isDone()}
     *       的时机已晚于所有必须保留的交付与收尾操作；而一旦摘掉，若 AE2 后续还要投料或
     *       收尾，那张 link 就再也接不到回调了 —— <b>产物会真的丢失</b>。
     *       现在终局清理只由权威路径 {@link #jobStateChange} 负责。</li>
     *   <li><b>不释放活动槽</b>：活动槽的释放只发生在 {@code retire} 里，而 retire 只有
     *       权威回调与人工确认两条路。观测命令不是第三条。</li>
     *   <li>不调用 {@code diagnoseOrphans}：<b>探测与诊断是两件事</b>。
     *       玩家跑一次 retry 不会顺带把 UNKNOWN 转成 ORPHANED。</li>
     *   <li>不重注册 link、不调 {@code addLink}。</li>
     *   <li>不降级 {@link CraftTicketState#ORPHANED}。</li>
     *   <li>不清除 {@code CANCEL_REQUESTED} 的取消意图。</li>
     * </ul>
     *
     * <h2>观测范围为什么排除 ORPHANED</h2>
     * <p>ORPHANED 已经是一个「等人工裁决」的终态，它没有可被观测改变的未来。
     * 把它放进参与观测的集合还有第二个害处：原实现用 {@code continue} 跳过它、
     * 却不计入任何计数器，于是「三类之和 == 总数」这条不变式立刻被破坏。
     * 现在从集合构建处就排除，每个进入循环的单<b>必然</b>恰好落进一个计数桶。</p>
     *
     * @return 结果之一（见 {@link RetryResult}），禁止把「无数据」与「探测后未知」混为一谈
     */
    public RetryResult retryRecovery() {
        // ---- 前提：网格可用 + 节点就绪 ----
        //
        // 失败时什么都不做 —— 不探测、不改状态、不释放活动槽。
        // 这是 fail-closed：证不了能安全探测，就一个字节都不碰。
        IGrid grid = env.grid();
        if (grid == null) {
            return new RetryResult.NotReady("ME 网格不可用（离线或未接通）");
        }
        if (env.actionableNode() == null) {
            return new RetryResult.NotReady("网格节点尚未就绪");
        }

        // 判定全部交给纯 JDK 的 RetryObservation：本方法在这里只做
        // 「AE2 link → 两个布尔」的机械采样，不参与任何分类决策。
        //
        // 这样安排的价值不只是好测：RetryObservation **拿不到 registry**，
        // 所以「观测不推进状态」在结构上就不可能被违反 ——
        // 而不是靠这段代码的作者记得不要写 onStateChanged。
        RetryResult result = RetryObservation.observe(
                registry.allTickets(),
                craftId -> {
                    ICraftingLink link = links.get(craftId);
                    if (link == null) {
                        return new RetryObservation.LinkProbe.Absent();
                    }
                    // 只读采样。注意 tie == null 时 isDone/isCanceled 都返回 false
                    // （已核验 CraftingLink:90-99），那是「我们这边没有 nexus 关联」，
                    // 不是「任务还在跑」—— 所以采样结果原样上报，绝不据此推断结论。
                    return new RetryObservation.LinkProbe.Present(
                            link.isDone(), link.isCanceled());
                });

        if (result instanceof RetryResult.Probed p) {
            VoidCore.LOGGER.info(
                    "[voidcore] retry-recovery 观测完成（只读，未改任何状态）："
                            + "共 {} 条，观察到终局 {}，仍未知 {}，无 link 数据 {}",
                    p.total(), p.observedTerminal(), p.stillUnknown(), p.noLinkData());
        }
        return result;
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

    /**
     * 把整个 {@link TagNode} 适配器工厂暴露给 BE。
     *
     * <p><b>为什么需要这个公开入口</b>：队列（{@code VoidCoreUpgradeQueue}）的持久化
     * 也要走同一套 {@link TagNode} 抽象与同一个 {@link CompoundTagNode} 实现。
     * 若各自写一份适配器，两份的「缺键返回什么」「类型不符怎么办」迟早漂移 ——
     * 而漂移的表现是「合成单能存、队列存不了」这类极难归因的现象。</p>
     *
     * <p>返回的是工厂而不是类本身：调用方只需要「给我一个包着这个 CompoundTag 的 TagNode」，
     * 不需要知道实现细节。</p>
     */
    public static TagNode wrap(net.minecraft.nbt.CompoundTag tag) {
        return new CompoundTagNode(tag);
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
    // 真实提交（阶段 3）
    // ---------------------------------------------------------------------------------------

    /**
     * 一次提交请求的全部外部信息 —— 由 MC 侧（BE）提供，本类<b>不自己去摸</b>队列。
     *
     * <p><b>为什么用一个 record 而不是多参数</b>：这些字段来自三处（队列、所有者、
     * 游戏时钟），而它们必须在<b>同一时刻</b>取值 —— 分三次传进来时，中间可能插进
     * 一张队列修改包。打包成一个值对象让「这一份世界快照」在类型上就是一体的。</p>
     *
     * @param nodeId     队列项 id
     * @param sequence   该队列项当前的 sequence（用来识破「删了重新入队」）
     * @param itemId     要造的物品 id
     * @param gapAmount  <b>只算 ME 网络那一侧</b>的缺口数量（{@code > 0}）
     * @param ownerId    核心当前所有者（{@code null} = 读不到）
     * @param nowTick    当前游戏 tick
     */
    public record CraftRequest(String nodeId, long sequence, String itemId,
                               long gapAmount, @Nullable UUID ownerId, long nowTick) {
        public CraftRequest {
            java.util.Objects.requireNonNull(nodeId, "nodeId 不能为空");
            java.util.Objects.requireNonNull(itemId, "itemId 不能为空");
            if (gapAmount <= 0L) {
                throw new IllegalArgumentException("gapAmount 必须 > 0（没有缺口就不该下单），实际 " + gapAmount);
            }
        }
    }

    /** 一次提交尝试的结果（供调用方决定要不要标脏 / 记日志 / 退避）。 */
    public sealed interface SubmitOutcome permits
            SubmitOutcome.Started, SubmitOutcome.Deferred, SubmitOutcome.Rejected, SubmitOutcome.Failed {

        /**
         * 已经发起了一次后台计算，等它完成。
         *
         * <p><b>此时 AE2 那边还没有任何单</b> —— 调用方不得把它当成「已提交」，
         * 不得改队列项状态。</p>
         */
        record Started(CraftCalculationSlot.Attempt attempt) implements SubmitOutcome {
        }

        /**
         * 这一轮什么都没做，且<b>不是错误</b>：正在退避、已有计算在跑、已有活动单。
         *
         * @param why 人类可读原因（日志用）
         */
        record Deferred(String why) implements SubmitOutcome {
            public Deferred {
                java.util.Objects.requireNonNull(why, "why 不能为空");
            }
        }

        /**
         * 递归/前置检查拒绝（不可自愈的那一类：队列项已删、换主人、缓冲区非空…）。
         *
         * <p>与 {@link Failed} 的区别：这一支<b>不是</b> AE2 说的「造不出来」，
         * 而是「此刻根本不该下单」。下一轮重新求值时会自然得到新的结论。</p>
         */
        record Rejected(CraftSubmitGate.Reject reason, String detail) implements SubmitOutcome {
            public Rejected {
                java.util.Objects.requireNonNull(reason, "reason 不能为空");
                detail = detail == null ? "" : detail;
            }
        }

        /**
         * AE2 明确拒绝了这次提交（无 CPU / CPU 太小 / 缺料 / 计划不完整）。
         *
         * <p>这些大多<b>会自愈</b>，所以调用方应当记一次退避而不是把它当成永久失败。</p>
         *
         * @param code  AE2 的 {@code CraftingSubmitErrorCode} 名字（{@code null} = 未提供）
         * @param detail AE2 的 {@code errorDetail()}（通常是缺失的物品栈）
         */
        record Failed(@Nullable String code, String detail) implements SubmitOutcome {
            public Failed {
                detail = detail == null ? "" : detail;
            }
        }
    }

    /** 是否已有一件事在推进（计算中或已提交）。 */
    public boolean hasPendingWork() {
        return calculationSlot.hasPending() || registry.hasActiveTicket();
    }

    /** 当前进行中的计算（诊断用）；没有则 {@code null}。 */
    @Nullable
    public CraftCalculationSlot.Attempt pendingCalculationInfo() {
        return calculationSlot.current();
    }

    /** 退避表（诊断用）。 */
    public CraftRetryThrottle retryThrottle() {
        return retryThrottle;
    }

    /**
     * 发起一次真实合成（<b>只发起后台计算，不提交</b>）。
     *
     * <h2>它能做什么、不能做什么</h2>
     * <p>本方法只做「有没有资格开始算」这一层判定，然后调
     * {@code beginCraftingCalculation} 拿到一个 Future 就返回。真正的
     * {@code submitJob} 在 {@link #tickCrafting} 里，等 Future 完成<b>之后</b>、
     * 复核通过才发生。</p>
     *
     * <p><b>为什么必须拆成两步</b>：{@code beginCraftingCalculation} 是在
     * AE2 的后台线程池里跑一棵完整配方树模拟，大整合包里单次几十毫秒。若同步等它，
     * 玩家会看到服务器顿一下；而 AE2 自己（{@code CraftConfirmMenu}）也是
     * 「先拿 Future、后续 tick 再看」。</p>
     *
     * <h2>这里判的条件（提交前还要再判一遍）</h2>
     * <p>这里只判「现在开始算有没有意义」：网格在、服务在、没有别的事在跑、
     * 不在退避、缓冲区够放产物。而<b>队列项还在不在、所有者还是不是同一个、
     * 缺口变了没有</b>这些会随时间变化的条件，必须等计算完成的<b>那一刻</b>
     * 用 {@link CraftSubmitGate} 再判 —— 现在判完就不管，等于用一个过期的结论下单。</p>
     *
     * @param request 本次请求的世界快照
     * @return 四种结果之一，见 {@link SubmitOutcome}
     */
    public SubmitOutcome requestCraft(CraftRequest request) {
        java.util.Objects.requireNonNull(request, "request 不能为空");

        // ---- ① 串行：一次只有一件事在推进 ----
        if (registry.hasActiveTicket()) {
            return new SubmitOutcome.Deferred("已有活动合成单：" + registry.describe());
        }
        if (calculationSlot.hasPending()) {
            return new SubmitOutcome.Deferred("已有进行中的合成计算：" + calculationSlot.describe());
        }

        // ---- ② 退避：暂时性失败后不要每轮重算 ----
        if (retryThrottle.isCoolingDown(request.nodeId(), request.itemId(), request.nowTick())) {
            return new SubmitOutcome.Deferred("退避中（剩 "
                    + retryThrottle.remainingCooldown(request.nodeId(), request.itemId(), request.nowTick())
                    + " tick）：" + retryThrottle.describe(request.nowTick()));
        }

        // 中央球体等待保持计算槽空闲，并保留既有退避记录。
        if (env.autoCraftStructureState() != FormationState.FORMED) {
            return new SubmitOutcome.Deferred("中央球体等待成型");
        }

        // ---- ③ 网格与服务 ----
        IGrid grid = env.grid();
        if (grid == null) {
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.GRID_UNAVAILABLE, "ME 网格不可用");
        }
        ICraftingService service;
        try {
            service = grid.getCraftingService();
        } catch (RuntimeException e) {
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.GRID_UNAVAILABLE,
                    "取 CraftingService 抛异常：" + e);
        }
        if (service == null) {
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.GRID_UNAVAILABLE,
                    "网格上还没有 CraftingService");
        }

        // ---- ④ 目标物品 ----
        AEItemKey key = resolveItemKey(request.itemId());
        if (key == null) {
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.PLAN_OUTPUT_MISMATCH,
                    "物品 id 解析不出来：" + request.itemId());
        }

        // ---- ⑤ 缓冲区必须为空 ----
        //
        // 【为什么判两次（这里一次、提交前一次）】提交前那次是权威判定；这里这次
        // 的作用是省掉一棵注定白算的配方树。缓冲区非空时算完也不能提交，
        // 那不如根本不算。
        if (!ingestBuffer.isEmpty()) {
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.INGEST_BUFFER_NOT_EMPTY,
                    "产物缓冲区非空：" + ingestBuffer.describe());
        }

        // ---- ⑥ 容量预留 ----
        //
        // 按「缺口数量」预估最终产物量：AE2 的计划会告诉我们精确值，
        // 但这里必须先在<b>开始算之前</b>挡住明显装不下的情况。
        // 提交前那次复核会用计划里的真实数量再判一次。
        if (!ingestBuffer.canReserve(request.gapAmount())) {
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.NO_CAPACITY_FOR_OUTPUT,
                    "缓冲区放不下 " + request.gapAmount() + " 件产物：" + ingestBuffer.describe());
        }

        // ---- ⑦ 占用槽位并分配 token（在发起之前，这样迟到的完成结果必然过期）----
        //
        // 同时记下<b>发起时那个网格的身份</b>：提交前要比对它还是不是同一个。
        // 线缆拆装 / 控制器更换 / 网络合并分裂都会换一个新的 Grid 实例，
        // 而旧计划是按另一个网络的库存算出来的（详见 CraftEnvironment#gridIdentity）。
        var attempt = calculationSlot.begin(request.nodeId(), request.itemId(),
                request.gapAmount(), request.ownerId(), request.sequence(), request.nowTick(),
                env.gridIdentity());
        if (attempt == null) {
            // 理论上不可达（① 已经判过），但绝不假设上游正确。
            return new SubmitOutcome.Deferred("占用计算槽失败（已有进行中的计算）");
        }

        // ---- ⑧ 发起后台计算 ----
        //
        // strategy = REPORT_MISSING_ITEMS：
        //   · CRAFT_LESS 会「能造多少造多少」，于是「缺 16 个却只造了 3 个」也会成功提交 ——
        //     而我们的缺口是按<b>整笔</b>算的，少造只会让下一轮再来一次，
        //     却白白占掉一次 CPU 与一次缓冲区预留；
        //   · REPORT_MISSING_ITEMS 在缺料时把缺的东西放进 plan.missingItems()
        //     并把 simulation 置真 —— 这正是我们要拒绝的形态，且信息完整。
        final ICraftingService svc = service;
        final AEItemKey what = key;
        final long amount = request.gapAmount();
        final var simRequester = simulationRequester();
        final var level = env.level();
        if (level == null) {
            calculationSlot.release(attempt.token());
            return new SubmitOutcome.Rejected(CraftSubmitGate.Reject.CORE_GONE,
                    "核心不在任何世界里，无法计算合成计划");
        }
        java.util.concurrent.Future<ICraftingPlan> future;
        try {
            future = svc.beginCraftingCalculation(
                    level, simRequester, what, amount,
                    CalculationStrategy.REPORT_MISSING_ITEMS);
        } catch (RuntimeException e) {
            // 发起就炸：槽必须立刻释放，否则这台核心会永久「以为自己在算」。
            calculationSlot.release(attempt.token());
            // 记录退避：发起失败几乎总是环境问题（网格重建中 / CPU 刚被拆 / 存储层竞态），
            // 而「每 20 tick 重试一次完整的发起」既浪费也会刷屏。
            // SubmitOutcome.Failed 的 javadoc 承诺调用方会记退避 —— 这里直接记掉，
            // 因为调用方只有一个开关分支，没有重试循环可供计数。
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            VoidCore.LOGGER.error("[voidcore] 发起合成计算失败（{}）：{}", attempt.describe(), e.toString());
            return new SubmitOutcome.Failed(null, "发起计算抛异常：" + e);
        }
        if (future == null) {
            calculationSlot.release(attempt.token());
            // 同上：返回 null 也是环境问题，记退避以免每轮重来。
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return new SubmitOutcome.Failed(null, "beginCraftingCalculation 返回 null");
        }
        this.pendingCalculation = future;
        VoidCore.LOGGER.debug("[voidcore] 已发起合成计算：{}", attempt.describe());
        return new SubmitOutcome.Started(attempt);
    }

    /**
     * 推进进行中的计算：轮询 Future，完成则复核并提交。<b>应每 tick 调用一次。</b>
     *
     * <h2>为什么是轮询而不是回调</h2>
     * <p>{@code Future} 在 AE2 的后台线程完成，而 {@code submitJob} 必须回到服务端主线程
     * （它会改 CPU 状态、会触发 {@code jobStateChange}）。用一个「完成即回调」的
     * 包装会引入一次跨线程派发，而派发的目标 tick 与「这张单还该不该交」之间
     * 又隔了一次竞态。轮询把整件事压在主线程的一个确定时点上：
     * 要么这一 tick 交，要么下一 tick 交，中间没有并发。</p>
     *
     * <p>这也是 AE2 自己的做法（{@code MultiCraftingTracker#handleCrafting} 与
     * {@code CraftConfirmMenu#broadcastChanges} 都在 tick / 菜单广播里
     * {@code if (job.isDone()) { result = job.get(); }}）。</p>
     *
     * <h2>四种结局</h2>
     * <ol>
     *   <li>还没算完 → 什么都不做（下 tick 再看）；</li>
     *   <li>轮询期间网格换了 / 节点不再活动 → 作废这次计算（释放槽 + 记退避），
     *       结果<b>不再采用</b>。理由见方法体里那两段注释：一份按旧网络算出来的计划
     *       交到新网络上，只会得到一次注定失败的提交（或者在一张没电的网上扣料）；</li>
     *   <li>算完了但复核不过 → 释放槽、记一次退避（仅对可重试理由），<b>不提交</b>；</li>
     *   <li>算完了且复核通过 → {@code submitJob}，成功后登记 ticket + link。</li>
     * </ol>
     *
     * @return 本轮是否真的做了一件有意义的事（供调用方标脏）
     */
    public boolean tickCrafting() {
        if (pendingCalculation == null) {
            return false;
        }
        var attempt = calculationSlot.current();
        if (attempt == null) {
            // 槽已被作废（区块卸载等），但 Future 引用还在：一起丢掉。
            // 不 cancel —— 取消一个已经在跑的计算只会让它白跑，而它的结果反正不会被采用。
            pendingCalculation = null;
            return false;
        }

        // ---- 轮询期间的世界漂移：网格换了 / 节点不再活动 → 这一次计算的结果已经没有意义 ----
        //
        // 【为什么必须在 isDone() 之前判】
        // 一份按旧网络库存算出来的计划，交给已经换掉的网络（线缆拆装、控制器更换、
        // 网络合并分裂）或用不上电（没电 / 频道不足）的节点，只会得到一次注定失败的提交：
        // 要么 MISSING_INGREDIENT，要么在一张所有 I/O 都返回 0 的网络上扣料。
        // 提前作废既省掉那一次提交，也让「为什么这次没成」在日志里可读。
        //
        // 【为什么这里就释放槽（failCalculation）】
        // 否则 hasPendingWork() 会一直为 true，调度器再也不发起新计算 —— 那是永久卡死。
        // 记一次退避是刻意的：网格重建后立刻重算没有意义。
        if (!sameGridAs(attempt.gridIdentity())) {
            failCalculation(attempt, "计算期间网格已变更（计划是基于另一个网络的库存算的）");
            return true;
        }
        if (!networkActive()) {
            failCalculation(attempt, "计算期间网格节点不再活动（没电 / 频道不足 / 已拆除）");
            return true;
        }

        if (!pendingCalculation.isDone()) {
            return false;
        }

        // ---- 取结果 ----
        ICraftingPlan plan;
        try {
            plan = pendingCalculation.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();   // 保留中断状态，绝不吞掉
            failCalculation(attempt, "计算被中断");
            return true;
        } catch (java.util.concurrent.ExecutionException e) {
            failCalculation(attempt, "计算抛异常：" + rootCauseOf(e));
            return true;
        } catch (java.util.concurrent.CancellationException e) {
            // ---- 被外部取消 ----
            //
            // 【为什么必须在这里释放槽】这是唯一一条「Future 死了但循环还在等」的路径。
            // 若只清 pendingCalculation 而不动槽，那么：
            //   · hasPendingWork() 永远为 true → 调度器再也不发起新计算（永久卡死）；
            //   · hasPendingCalculation 面板显示「计算中」而实际什么都没有。
            // 取消不是我们发起的（未使用 Future#cancel），但它同样意味着这次计算
            // 不会有结果 —— 结果不会来，槽就必须让出来。
            //
            // 记一次退避：取消往往来自网格重建，而那种情况下立刻重算没有意义。
            failCalculation(attempt, "计算被外部取消");
            return true;
        } catch (RuntimeException e) {
            failCalculation(attempt, "取计算结果时抛异常：" + e);
            return true;
        } finally {
            pendingCalculation = null;
        }

        if (plan == null) {
            failCalculation(attempt, "计算结果为 null");
            return true;
        }

        return submitCalculatedPlan(attempt, plan);
    }

    /**
     * 复核并提交一份已算好的计划。
     *
     * <p>拆成独立方法不只是为了可读性：它让「复核 → 提交 → 登记」这条链
     * 有一个明确的边界，而 {@link #tickCrafting} 只负责「什么时候调用它」。</p>
     */
    private boolean submitCalculatedPlan(CraftCalculationSlot.Attempt attempt, ICraftingPlan plan) {
        // 完成计划遇到结构等待即作废，只释放本次 token，失败与成功记录保持原值。
        if (env.autoCraftStructureState() != FormationState.FORMED) {
            calculationSlot.release(attempt.token());
            VoidCore.LOGGER.debug("[voidcore] 中央球体等待成型，丢弃本次完成计划：{}", attempt.describe());
            return true;
        }

        // ---- 采集复核所需的全部事实 ----
        IGrid grid = env.grid();
        GenericStack output = safeFinalOutput(plan);
        long planAmount = output == null ? 0L : output.amount();

        // ---- 产物身份校验：用 AE2 的 key 对象直接比，而不是比字符串 ----
        //
        // 【为什么不用字符串比】keyOf() 会经过「AEItemKey → ItemStack → 注册名」一次往返，
        // 对带组件 / NBT 的物品，那个往返可能丢掉区分度（同名不同组件的两件东西会被
        // 拼成同一个字符串），于是「计划造的是别的东西」会被误判成「就是它」。
        // AEItemKey#equals 就是 AE2 自己的同一性判定，用它才是「同一件东西」的权威口径。
        //
        // 不匹配时把 planItemId 填成计划自己的那个 id（而不是 attempt.itemId()），
        // 于是 CraftSubmitGate 的 PLAN_OUTPUT_MISMATCH 会照常命中 —— 判定仍然只有一处，
        // 这里不新增平行的否决分支。
        AEItemKey requestedKey = resolveItemKey(attempt.itemId());
        boolean outputMatches = requestedKey != null && output != null
                && requestedKey.equals(output.what());
        String planItemId = outputMatches
                ? attempt.itemId()
                : (output == null ? null : keyOf(output.what()));

        // ME 侧缺口<b>重新问一次</b>：这是唯一「必须现在问」的条件 ——
        // 计算期间材料可能被喂进来，也可能被别处抽走。
        //
        // 【口径】与下单时<b>完全同一个方法</b>（env.meGapOf → CoreQueueContext.meGapFor
        // → Payments.planForMe），因此不会出现「下单说缺 16、复核说缺 12」。
        // 注意传的是 attempt.itemId()（我们要造的那件东西），不是 plan 的最终产物：
        // 若两者不同，那是 PLAN_OUTPUT_MISMATCH，不该用「计划说缺多少」去凑。
        long currentGap = meGapOf(attempt.nodeId(), attempt.itemId());

        // 网格身份：提交时必须还是发起计算时那一个（线缆拆装 / 网络合并分裂会换实例）。
        boolean sameGrid = sameGridAs(attempt.gridIdentity());

        // 前置组：数据包可能在计算期间被 /reload 改掉。
        boolean prereqOk = prerequisitesStillSatisfied(attempt.nodeId());

        var decision = CraftSubmitGate.check(
                attempt.token(),
                calculationSlot.currentToken(),
                corePresent(),
                grid != null,
                networkActive(),
                sameGrid,
                queueEntryPresent(attempt.nodeId()),
                queueSequenceOf(attempt.nodeId()),
                attempt.sequence(),
                ownerMatches(attempt.ownerId()),
                registry.isRecoveryCompleted(),
                prereqOk,
                ingestBuffer.isEmpty(),
                ingestBuffer.canReserve(planAmount),
                plan.simulation(),
                planItemId,
                planAmount,
                attempt.itemId(),
                // plannedAmount 必须是<b>当初请求的量</b>（attempt.amount()），不是 planAmount。
                //
                // 第 ⑪ 条复核的是「此刻 ME 侧还缺多少」与「当初为它算的量」是否一致 ——
                // 那是一条关于<b>意图</b>的比对，锚点只能是原请求量。若拿 planAmount 当锚点，
                // 这条判定就退化成「计划说多少就是多少」，什么也校验不到。
                //
                // 【与「计划可以多造」不冲突】第 ⑨ 条现在只拒绝「少造」，多造是 AE2 的
                // 批量产出行为（1 原木 → 4 木板）。多出来的部分由产物缓冲区与容量预留
                // （按 planAmount 算）承接，活动单登记的也是 planAmount —— 账目一致。
                attempt.amount(),
                currentGap);

        if (decision instanceof CraftSubmitGate.Decision.Denied denied) {
            // 先释放槽：无论哪种拒绝，这次计算都已结束。
            calculationSlot.release(attempt.token());
            CraftSubmitGate.Reject reason = denied.reason();
            if (reason.retryable()) {
                int cooldown = retryThrottle.recordFailure(
                        attempt.nodeId(), attempt.itemId(), nowTickOf());
                VoidCore.LOGGER.debug(
                        "[voidcore] 合成计算完成但未提交（{}），{} tick 内不再重试：{}",
                        reason, cooldown, attempt.describe());
            } else {
                // 不可自愈：不是「等一等就好」，而是这一条意图已经不成立了。
                VoidCore.LOGGER.info(
                        "[voidcore] 合成计算作废（{}）：{}", reason, attempt.describe());
            }
            return true;
        }

        // ---- 提交前的最后两道复检（都在主线程、都在 submitJob 之前）----
        //
        // 【① 仍无另一张活跃单】
        // CraftSubmitGate 判的是「本轮恢复已完成、活动槽应该可信」，但那是一份
        // 十几 tick 前的判断；计算完成的这一刻，另一张单完全可能刚被提交（例如
        // 玩家手动在终端里下了一单）。两张单并行会同时改同一份 ME 库存，
        // 而本项目的第一版并发策略是「一台核心最多一单」。
        if (registry.hasActiveTicket()) {
            calculationSlot.release(attempt.token());
            VoidCore.LOGGER.debug(
                    "[voidcore] 合成计算完成但已有另一张活动单，本次不提交：{}（{}）",
                    registry.describe(), attempt.describe());
            return true;
        }

        // 【② 这一项已经被满足了（点亮 / 背包凑齐）】
        //
        // 计算跨几十 tick，期间玩家完全可能自己把这一级买了、或者把材料补进背包。
        // 那时这一单「已经不必存在」：提交它等于为一个已经达成的目标扣一批材料，
        // 而且产物还要占用缓冲区。
        //
        // 复用 CoreQueueContext 的 isPurchased / canAffordNow（经 CraftEnvironment），
        // 也就是 QueuePlanner 求值时用的<b>同一对</b>判定 —— 不在这里写第二套。
        if (env.alreadySatisfied(attempt.nodeId())) {
            calculationSlot.release(attempt.token());
            // 刻意<b>不</b>记退避：这不是失败，是这条意图已经兑现了。
            // 记退避会让「刚补上材料」的项白白等 2~30 秒。
            VoidCore.LOGGER.info(
                    "[voidcore] 合成计算完成但这一项已被满足（已购买 / 材料够了），放弃提交：{}",
                    attempt.describe());
            return true;
        }

        // ---- 提交 ----
        IGrid liveGrid = env.grid();
        if (liveGrid == null) {
            // 复核刚过、提交前网格断了：按可重试失败处理（同 ③ 的判定）。
            calculationSlot.release(attempt.token());
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return true;
        }
        var service = liveGrid.getCraftingService();
        if (service == null) {
            calculationSlot.release(attempt.token());
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return true;
        }

        var result = submitJobSafely(service, plan);
        calculationSlot.release(attempt.token());
        if (result == null) {
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return true;
        }
        if (!result.successful()) {
            String code = result.errorCode() == null ? null : result.errorCode().name();
            String detail = String.valueOf(result.errorDetail());
            // AE2 的失败里除了 INCOMPLETE_PLAN（我们已经在复核里挡掉）之外
            // 几乎都会自愈：CPU 忙 / CPU 太小 / 缺料 / 没有 CPU。全部记退避。
            int cooldown = retryThrottle.recordFailure(
                    attempt.nodeId(), attempt.itemId(), nowTickOf());
            VoidCore.LOGGER.info(
                    "[voidcore] AE2 拒绝合成提交（{} {}），{} tick 内不再重试：{}",
                    code, detail, cooldown, attempt.describe());
            return true;
        }

        // ---- 登记 ----
        ICraftingLink link = result.link();
        if (link == null) {
            // 拿到了 successful 却没有 link：我们的 requester 参数可能没被采纳。
            // 此时 AE2 那边确实起了一单，但我们没有句柄 —— 只能靠 tag 记录并记 ERROR。
            VoidCore.LOGGER.error(
                    "[voidcore] 合成提交成功但没有 link（requester 未被采纳？），"
                            + "这一单将无法跟踪：{}", attempt.describe());
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return true;
        }
        UUID craftId = link.getCraftingID();
        if (craftId == null) {
            VoidCore.LOGGER.error("[voidcore] 合成提交返回的 link 没有 craftId，无法跟踪：{}",
                    attempt.describe());
            link.cancel();   // 唯一安全的收尾：不留一张无人跟踪的单在跑
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return true;
        }

        CraftTicket ticket = CraftTicket.submitted(craftId, attempt.nodeId(),
                attempt.itemId(), planAmount);
        if (!registry.register(ticket)) {
            // ---- 登记失败 ⇒ 必须取消刚拿到的 link ----
            //
            // 【为什么这是硬要求】link 已经挂在 AE2 的 CPU 上并开始扣料。
            // 登记失败意味着我们不会跟踪它：没有 craftId 记录、没有 tag、没有配额。
            // 留着它就是「一笔无人对账的合成」—— 材料照扣、产物照投进缓冲区，
            // 而队列永远不会知道它结束。
            //
            // 取消是唯一的收尾：它让 CPU 把中间产物 dump 回网络，
            // 材料账最终会自己平掉。cancel() 不等于已取消（两段式），
            // 但那张单已经不在我们表里，所以后续回调会被 onStateChanged 静默忽略 ——
            // 这正是想要的：我们确实不再管它了。
            VoidCore.LOGGER.error(
                    "[voidcore] 合成单登记失败（craftId={}），已取消刚提交的 link 以免出现无人跟踪的合成：{}",
                    craftId, attempt.describe());
            try {
                link.cancel();
            } catch (RuntimeException e) {
                VoidCore.LOGGER.error("[voidcore] 取消 link 失败（craftId={}）：{}", craftId, e.toString());
            }
            retryThrottle.recordFailure(attempt.nodeId(), attempt.itemId(), nowTickOf());
            return true;
        }

        links.put(craftId, link);
        retryThrottle.recordSuccess(attempt.nodeId(), attempt.itemId());
        VoidCore.LOGGER.info("[voidcore] 已向 AE2 提交合成单：craftId={} → {}",
                craftId, ticket.describe());
        return true;
    }

    /**
     * 调 {@code submitJob}，把任何异常转成 {@code null}。
     *
     * <p>不吞异常细节：日志里要能看见 AE2 到底为什么炸。</p>
     *
     * <p><b>四个参数的取值理由</b>：</p>
     * <ul>
     *   <li>{@code requestingMachine = this} —— 只有带 requester 才有 link；
     *       没有 link 就无法精确取消、也无法接收产物（见类注释）；</li>
     *   <li>{@code target = null} —— <b>交给 AE2 自动选 CPU</b>
     *       （{@code CraftingService#findSuitableCraftingCPU}：跳过离线/忙/容量不足/
     *       未被自动选中的 CPU，再按「偏好 → 协处理器 → 存储」排序取第一个）；</li>
     *   <li>{@code prioritizePower = true} —— 与 AE2 自己的 GUI 提交
     *       （{@code CraftConfirmMenu#startJob} 传 {@code true}）保持一致：
     *       玩家的手动合成优先拿「快」的 CPU，我们作为机器请求与它同口径，
     *       而不是去抢小 CPU 把大 CPU 留给玩家；</li>
     *   <li>{@code src = IActionSource.ofMachine(this)} —— 机器来源。
     *       用 {@code ofMachine} 而不是 {@code ofPlayer}：这笔料不是某个玩家此刻付的，
     *       而且所有者可能不在线（自动升级要求所有者在线的约束在求值层，不在这里）。</li>
     * </ul>
     */
    @Nullable
    private appeng.api.networking.crafting.ICraftingSubmitResult submitJobSafely(
            ICraftingService service, ICraftingPlan plan) {
        try {
            return service.submitJob(plan, this, null, true, env.source());
        } catch (RuntimeException e) {
            VoidCore.LOGGER.error("[voidcore] submitJob 抛异常（这一单未提交）：{}", e.toString());
            return null;
        }
    }

    /**
     * 计算失败：让 Future 停下 + 释放槽 + 记退避 + 记日志。
     *
     * <p><b>为什么这里也要 cancel</b>：{@code failCalculation} 的调用点里有一部分
     * 是「结果已经不要了」而不是「结果已经取到了」—— 例如轮询期间发现网格换了、
     * 节点不再活动。那时后台线程可能还在跑一棵完整配方树，而它的产物永远不会被采用。
     * {@code Future#cancel(true)} 与 AE2 自己的 {@code CraftConfirmMenu#removed} /
     * {@code MultiCraftingTracker} 同口径，让那次计算尽早收尾。</p>
     *
     * <p>对「已经完成」的路径（InterruptedException / ExecutionException /
     * CancellationException / plan == null）cancel 只是一个返回 {@code false} 的空操作，
     * 不改变语义。异常一律吞掉：那都是正常的竞态。</p>
     */
    private void failCalculation(CraftCalculationSlot.Attempt attempt, String why) {
        var future = this.pendingCalculation;
        pendingCalculation = null;
        if (future != null) {
            try {
                future.cancel(true);
            } catch (RuntimeException e) {
                VoidCore.LOGGER.debug("[voidcore] 失败收尾时取消 Future 抛异常（忽略）：{}", e.toString());
            }
        }
        calculationSlot.release(attempt.token());
        int cooldown = retryThrottle.recordFailure(
                attempt.nodeId(), attempt.itemId(), nowTickOf());
        VoidCore.LOGGER.warn("[voidcore] 合成计算失败（{}），{} tick 内不再重试：{}",
                why, cooldown, attempt.describe());
    }

    /** 取 {@code ExecutionException} 的根因（AE2 后台线程里抛的往往是包装过的）。 */
    private static String rootCauseOf(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.toString();
    }

    /** 安全取计划的最终产物；计划异常时返回 {@code null}（绝不让它炸穿 tick）。 */
    @Nullable
    private static GenericStack safeFinalOutput(ICraftingPlan plan) {
        try {
            return plan.finalOutput();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * 作废进行中的计算（区块卸载 / 方块被拆 / 队列项被删 / 玩家取消）。
     *
     * <h2>两件事一起做：让结果过期 + 让计算真的停下来</h2>
     * <ol>
     *   <li><b>让结果过期</b>：{@link CraftCalculationSlot#forceCancel()} 清空槽，于是那个
     *       迟到的 {@code isDone()} 在 {@code tickCrafting} 里找不到 {@code current()}
     *       而直接丢弃。这是「结果不会被采用」的全部保证，与 Future 是否真的停下无关。</li>
     *   <li><b>让计算停下</b>：{@code Future#cancel(true)} 给后台线程一个中断信号。
     *       这是 AE2 自己的用法 —— {@code CraftConfirmMenu#removed} / {@code planJob}
     *       与 {@code MultiCraftingTracker} 都在放弃时调用它，而
     *       {@code CraftingCalculation#handlePausing} 会处理这个中断
     *       （把计算转入暂停 / 结束，而不是让它在共享线程池里继续跑完一棵配方树）。</li>
     * </ol>
     *
     * <h2>为什么 cancel 不能替代「让结果过期」</h2>
     * <p>中断是<b>协作式</b>的：后台线程可能恰好在一段不检查中断标志的代码里，
     * 于是 {@code get()} 仍可能正常返回一份完整计划。若只 cancel 不清槽，
     * 那个迟到结果就会沿着 {@code tickCrafting} 一路走到提交 —— 为一个已经消失的意图下单。
     * 所以顺序是「先清槽（作废 token）→ 再 cancel（省掉剩余算力）」，
     * 两者缺一不可，而<b>权威保证在清槽那一半</b>。</p>
     *
     * <p>cancel 的异常一律吞掉：那些是「已经完成 / 已经取消」之类的正常竞态，
     * 而作废本身已经由槽完成。</p>
     *
     * @param why 原因（直接进日志，便于排查「为什么这次计算被扔了」）
     */
    public void abandonPendingCalculation(String why) {
        var attempt = calculationSlot.forceCancel();
        var future = this.pendingCalculation;
        this.pendingCalculation = null;
        if (future != null) {
            try {
                // mayInterruptIfRunning = true：与 AE2 的 CraftConfirmMenu / MultiCraftingTracker 同口径。
                future.cancel(true);
            } catch (RuntimeException e) {
                // 已完成 / 已取消 / 池已关闭：都是正常竞态，作废已经由 forceCancel 完成。
                VoidCore.LOGGER.debug("[voidcore] 取消合成计算的 Future 时抛异常（忽略）：{}", e.toString());
            }
        }
        if (attempt == null) {
            return;
        }
        VoidCore.LOGGER.debug("[voidcore] 已作废进行中的合成计算（{}）：{}", why, attempt.describe());
    }

    /** 作废指定节点的计算（队列项被删 / 取消时调用）。 */
    public void abandonPendingCalculationFor(@Nullable String nodeId) {
        if (nodeId == null) {
            return;
        }
        var attempt = calculationSlot.current();
        if (attempt != null && nodeId.equals(attempt.nodeId())) {
            abandonPendingCalculation("队列项 " + nodeId + " 已变更");
        }
    }

    /**
     * 取消一张已提交的单（两段式：这里只发请求，槽要等 AE2 的权威回调才释放）。
     *
     * @return 是否真的发出了取消（单不存在 / 已是终局时为 {@code false}）
     */
    public boolean cancelActiveCraft(@Nullable UUID craftId) {
        if (!registry.requestCancel(craftId)) {
            return false;
        }
        // requestCancel 之后从 registry 里取当前那张（它已经是 CANCEL_REQUESTED）。
        CraftTicket active = registry.activeTicket();
        if (active == null) {
            return true;
        }
        ICraftingLink link = links.get(active.craftId());
        if (link == null) {
            return true;   // 没有 link 对象：只能等 nexus 自己判死
        }
        try {
            link.cancel();
        } catch (RuntimeException e) {
            VoidCore.LOGGER.error("[voidcore] 取消 link 抛异常（craftId={}）：{}",
                    active.craftId(), e.toString());
        }
        return true;
    }

    /**
     * {@code beginCraftingCalculation} 需要的模拟来源。
     *
     * <h2>为什么必须给它一个「每次都读当下」的实现</h2>
     * <p>{@link ICraftingSimulationRequester} 的契约原文（已核验）：</p>
     * <blockquote>This allows the crafting simulation to keep track of the current grid
     * <b>across multiple ticks</b> to simulate item extraction or to explore more patterns.
     * Returning null in one of the functions will just prevent extraction or exploration,
     * likely leading to an unsuccessful {@link ICraftingPlan}.</blockquote>
     *
     * <p>也就是说：后台计算<b>会跨 tick 反复回问</b>「现在哪个网格？用哪个来源抽料？」。
     * 若在这里返回一个发起时抓下来的快照（{@code grid} 对象），计算过程就会用
     * 一个可能已经被销毁的网格去模拟抽取 —— 更糟的是，它<b>不会报错</b>，
     * 只会算出一份「材料够」却基于错误网格的计划。</p>
     *
     * <p>所以两个方法都转发到 {@link CraftEnvironment} 的<b>每次调用都重新取</b>的
     * 实现上，而不是缓存结果。</p>
     *
     * <p><b>返回 null 是允许的</b>：AE2 会把「拿不到网格 / 来源」处理成
     * 「不再抽取 / 不再展开样板」，通常得到一份 simulation 计划 ——
     * 那正好会被 {@link CraftSubmitGate#check} 的 {@code PLAN_IS_SIMULATION} 挡住。</p>
     */
    private ICraftingSimulationRequester simulationRequester() {
        return new ICraftingSimulationRequester() {
            @Override
            public IActionSource getActionSource() {
                try {
                    return env.source();
                } catch (RuntimeException e) {
                    return null;
                }
            }

            @Override
            public IGridNode getGridNode() {
                // 默认实现会走 actionSource → machine → getActionableNode，
                // 但那条链在本项目里可能因为 BE 已 removed 而抛异常。
                // 显式覆写成「每次都问环境」，语义更直白，且能单独吞掉异常。
                try {
                    return env.actionableNode();
                } catch (RuntimeException e) {
                    return null;
                }
            }
        };
    }

    /** 网格节点是否活动（{@code IGridNode#isActive()}）；异常按「不活动」处理。 */
    private boolean networkActive() {
        try {
            return env.networkActive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * 提交时的网格是否还是发起计算时那一个。
     *
     * <p>任一侧取不到身份（{@code null}）都判「不一致」：那说明网格在计算期间
     * 已经变了（或者读不出来），而旧计划是按另一个网络的库存算的。</p>
     */
    private boolean sameGridAs(@Nullable Object attemptGridIdentity) {
        if (attemptGridIdentity == null) {
            return false;   // 发起时就没拿到身份：保守判不一致
        }
        Object now = env.gridIdentity();
        return attemptGridIdentity.equals(now);
    }

    /** 前置组是否仍然全满足；异常按「不满足」处理。 */
    private boolean prerequisitesStillSatisfied(String nodeId) {
        try {
            return env.prerequisitesStillSatisfied(nodeId);
        } catch (RuntimeException e) {
            return false;
        }
    }


    /** 核心是否仍然存在且未进入移除流程。 */
    private boolean corePresent() {
        return env.corePresent();
    }

    /** 队列里是否还有这个 nodeId。 */
    private boolean queueEntryPresent(String nodeId) {
        return env.queueSequenceOf(nodeId) >= 0L;
    }

    /**
     * 队列项现在的 sequence；查不到返回 {@code -1}。
     *
     * <p>{@code -1} 与任何真实 sequence（{@code >= 0}）都不相等，所以查不到时
     * 第 ④ 条复核一定失败 —— 不需要额外分支。</p>
     */
    private long queueSequenceOf(String nodeId) {
        return env.queueSequenceOf(nodeId);
    }

    /** 所有者是否仍与发起计算时一致。 */
    private boolean ownerMatches(@Nullable UUID attemptOwner) {
        if (attemptOwner == null) {
            return false;   // 发起时读不到所有者 → 保守判「不一致」
        }
        try {
            return attemptOwner.equals(env.ownerId());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 当前游戏 tick；读不到时返回 0（退避会退化成「立刻可重试」，安全方向）。 */
    private long nowTickOf() {
        try {
            return env.nowTick();
        } catch (RuntimeException e) {
            return 0L;
        }
    }

    /**
     * 此刻<b>ME 网络那一侧</b>还缺多少这件物品。
     *
     * <p>判定与取数全部在 {@link CraftEnvironment#meGapOf(String, String)} 里：
     * 那里负责「只算 ME、不算背包」这条硬口径（理由见该方法的 javadoc）。
     * 本方法只做<b>防御性包装</b> —— 实现方抛异常时按 {@code 0}（= 复核拒绝）处理。</p>
     *
     * @return {@code > 0} 表示还缺这么多；{@code <= 0} 表示已经够了
     */
    private long meGapOf(String nodeId, @Nullable String itemId) {
        if (nodeId == null || itemId == null) {
            return 0L;
        }
        try {
            return Math.max(0L, env.meGapOf(nodeId, itemId));
        } catch (RuntimeException e) {
            // 存储层 / 网格正在销毁等竞态：按「缺口未知」处理成 0，让复核拒绝这一次提交。
            VoidCore.LOGGER.debug("[voidcore] 重新确认 ME 缺口时抛异常，本次提交作废：{}", e.toString());
            return 0L;
        }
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

        // ---- ④ 恢复数据已读入内存 ----
        //
        // 【注意这里不标记「恢复完成」】
        // 原来的实现在这里调 markRecoveryCompleted()，条件是
        // "env.grid() != null && env.actionableNode() != null"。
        // 该条件在 loadTag 时刻**必然为假**，因为 AE2 的加载时序是：
        //
        //   AEBaseBlockEntity#loadAdditional(:166)   ← 同步，区块加载时立刻执行
        //     └→ loadTag → 本方法                       ← 此刻节点还没 create
        //
        //   AENetworkedBlockEntity#clearRemoved(:121)
        //     └→ scheduleInit() → GridHelper.onFirstTick
        //          └→ 首个 tick 才 onReady(:83) → create(...)
        //
        // 于是它每次都会走 else 分支、打一句「等真正连上再说」，
        // 而**没有任何代码会再补这一次** —— loadTag 只被调用一次。
        // 结果标记永远为假，孤儿诊断的第三前提恒假、永不触发。
        //
        // 现在标记由 {@link #onGridReadyAndClaimed()} 负责，时机是 create() 返回之后。
        // 本方法只负责「把数据读进内存」这一件事。
        this.restoreAttempted = true;
        this.restoredThisLifecycle = true;
    }

    /**
     * 网格节点已 {@code create()} 完毕，且 AE2 已通过 {@code getRequestedJobs()}
     * 认领过我们持有的 link —— 标记「本轮生命周期的恢复已完成」。
     *
     * <h2>为什么这个时机是对的（已从 AE2 19.2.20 源码逐步核验）</h2>
     * <p>调用链全程同步，没有任何 tick 队列或延迟派发：</p>
     * <pre>
     * AENetworkedBlockEntity#onReady:83
     *   └→ IManagedGridNode#create(level, pos)              ManagedGridNode:149
     *        ├→ this.initData = null                        （此后 addService 会抛）
     *        └→ createNode(initData)                        ManagedGridNode:161
     *             ├→ node.loadFromNBT(tagName, data)        ← 重放持久化的 link 数据
     *             └→ node.markReady()                       GridNode:396
     *                  └→ updateState()                     GridNode:262
     *                       ├→ findInWorldConnections()
     *                       └→ getInternalGrid()            GridNode:213
     *                            └→ Grid.create(this)       Grid:86
     *                                 └→ center.setGrid(grid) Grid:90
     *                                      └→ Grid.add(node)  Grid:132
     *                                           └→ service.addNode(...)  Grid:137  ← 每个服务
     *                                                └→ CraftingService#addNode  CraftingService:242
     *                                                     └→ for (link : requester.getRequestedJobs())
     *                                                          addLink(link)      :258-261
     * </pre>
     * <p>关于 {@code addService(ICraftingRequester.class, ...)} 必须先于
     * {@code create()} 注册一事：{@code CraftingService#addNode:256} 取的是
     * {@code gridNode.getService(ICraftingRequester.class)}，没注册就取到 null、
     * 整段认领逻辑被跳过。本类由 BE 在<b>构造器末尾</b>注册（那里 initData 还在），
     * 因此必然早于 onReady。</p>
     *
     * <h2>为什么不用生命周期 generation</h2>
     * <p>裁决要求评估「旧生命周期的延迟回调是否会跨生命周期设置标记」。
     * 已核验：{@code TickHandler:380} 在调用延迟的 {@code onReady} 之前会检查
     * {@code !info.blockEntity().isRemoved()} —— 已被销毁的 BE 不会收到 {@code onReady}。
     * 而同一个 BE 实例的 {@code create()} 只可能成功一次（{@code getInitData()} 在
     * {@code initData} 被置 null 后抛异常）。所以不存在「旧回调落到新生命周期」的路径，
     * 引入 generation 只会是无人验证的额外状态。销毁路径统一由
     * {@link #invalidateRecovery()} 复位。</p>
     *
     * <h2>fail-closed</h2>
     * <p>若本轮 {@code restoreFromTag} <b>被调用过但没跑完</b>，什么都不做。
     * 判据是「没读过档（没什么可恢复）<b>或</b>读档正常跑完」，见
     * {@link #restoreAttempted} 字段注释里的三行表 —— 只用
     * {@code restoredThisLifecycle} 会让<b>新放置的核心永远不下单</b>，
     * 因为 AE2 在放置方块时不会调 {@code loadAdditional}，那个字段永远不会被置真。</p>
     */
    public void onGridReadyAndClaimed() {
        if (this.restoreAttempted && !this.restoredThisLifecycle) {
            // 读过档但中途抛异常：我们连自己读到了什么都没把握，
            // 不该宣称 AE2 已完成认领。孤儿诊断与提交门禁都保持 fail-closed。
            VoidCore.LOGGER.warn(
                    "[voidcore] 本轮恢复未能正常完成，暂不宣称已认领（提交门禁与孤儿诊断保持关闭）");
            return;
        }
        registry.markRecoveryCompleted();
        VoidCore.LOGGER.debug(
                "[voidcore] 本轮恢复已完成（create 返回，AE2 已通过 getRequestedJobs 认领 link）");
    }

    /**
     * 作废「恢复已完成」标记。
     *
     * <p><b>必须在网格重建 / chunk 卸载 / 服务重新注册时调用。</b>
     * 理由见 {@link CraftTicketRegistry#isRecoveryCompleted()}：那个标记只在
     * 同一轮生命周期内有效；跨生命周期沿用会让孤儿诊断在一个其实还没恢复的核上
     * 通过前置条件。</p>
     *
     * <p><b>阶段 3 起它还负责一件事：作废进行中的计算。</b>两者必须一起做 ——
     * 区块卸载之后那个后台 Future 仍可能正常完成，而它的结果属于一轮
     * 「已经结束的生命周期」。留着它，就等于在一个已经不该下单的核上提交。</p>
     *
     * <p><b>注意它<b>不</b>取消已经提交的单</b>：那些单由 AE2 的 nexus 在
     * 区块重载后重新认领（{@code getRequestedJobs}），活动槽必须继续占着 ——
     * 这是「chunk 卸载只作废计算、不放弃已提交任务」的分界线。</p>
     */
    public void invalidateRecovery() {
        registry.invalidateRecovery();
        // 「本轮读过档」与「读过档且跑完」都要一并复位：下一轮 create 若发生在
        // 没有读档的情况下，onGridReadyAndClaimed 不该凭上一轮的印象去置真。
        this.restoreAttempted = false;
        this.restoredThisLifecycle = false;
        // 阶段 3：进行中的计算属于这一轮生命周期，一并作废。
        abandonPendingCalculation("生命周期结束（chunk 卸载 / 方块移除 / 网格重建）");
        // 退避表也清掉：它是「对这个世界状态的观察」，换了一轮就该重新看。
        retryThrottle.clear();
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

    /**
     * 把某张单对应 link 的只读状态交给回调（{@code inspect} 用）。
     *
     * <p>只调三个纯 getter：{@code isDone / isCanceled / isStandalone}。
     * <b>不触发任何 AE2 状态变更</b> —— inspect 必须只读。</p>
     *
     * <p>没有 link 对象时回调 {@code link=<none>}：那本身是重要信息，
     * 说明这条单在运行期无数据可探测（见 {@link #retryRecovery} 的边界说明）。</p>
     */
    public void describeLinkStateForDiagnostics(UUID craftId,
                                                java.util.function.BiConsumer<String, String> sink) {
        if (craftId == null || sink == null) {
            return;
        }
        ICraftingLink link = links.get(craftId);
        if (link == null) {
            sink.accept("present", "<none>（无 link 对象：运行期无法探测，只能等重启后从存档恢复）");
            return;
        }
        sink.accept("present", "true");
        sink.accept("done", String.valueOf(link.isDone()));
        sink.accept("canceled", String.valueOf(link.isCanceled()));
        sink.accept("standalone", String.valueOf(link.isStandalone()));
    }

    /**
     * 忘掉某张单的 link 对象（{@code acknowledge-orphan} 用）。
     *
     * <p><b>为什么必须摘掉</b>：{@link #getRequestedJobs()} 会把 {@link #links} 里的
     * 全部对象交回 AE2，而 AE2 在节点加入网格时会自动 {@code addLink} 重挂它们。
     * 若人工放弃一张孤儿单之后没有摘掉它的 link，下次网格重连会让那张单「复活」——
     * 玩家已经确认过「不要它了」，它却又回到 AE2 的跟踪里。</p>
     *
     * <p>本方法<b>只</b>摘对象，不改 registry 状态（那由调用方先完成）。</p>
     */
    public void forgetLink(UUID craftId) {
        if (craftId == null) {
            return;
        }
        if (links.remove(craftId) != null) {
            VoidCore.LOGGER.debug("[voidcore] 已摘除合成单 {} 的 link 对象（人工放弃孤儿）", craftId);
        }
    }
}
