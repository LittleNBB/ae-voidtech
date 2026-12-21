package dev.voidcore.upgrade.net;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

import dev.voidcore.VoidCore;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/**
 * 升级树快照的<b>服务端 → 客户端</b>同步发送器 —— 只回答两件事：
 * <b>什么时候发</b>、<b>发给谁</b>。包本身的形状与编解码在
 * {@link UpgradeTreeSyncPayload}，落地到的客户端状态机在 {@link UpgradeTreeSyncHandler}，
 * 本类不重复其中的任何逻辑。
 *
 * <h2>数据来源：只发「当前已发布的快照」</h2>
 * 本类<b>从不</b>重新扫描数据包、<b>从不</b>自己构造节点列表。唯一读入口是
 * {@link UpgradeTreeHolder#current()}，且是在<b>真正构造载荷那一刻</b>才读 ——
 * 不是方法开头读一次再缓存。这是用户裁决 §1 的核心：
 * 客户端必须看到「服务端此刻生效的那一份」，而不是「发送者以为生效的那一份」。
 *
 * <h2>没有可用快照时：显式说「不可用」，不发空树</h2>
 * 服务器可能因为三种原因没有可用快照：首次启动加载失败、{@code /reload} 失败且从未成功过、
 * 或有效节点被全部隔离。这三种情况本类发 {@code available = false} 的包，
 * <b>绝不</b>发 {@code available = true} + 空节点表 —— 后者在客户端看起来像
 * 「一棵合法的空树」，GUI 会显示空白页而不是明确拒绝（同一裁决：功能不可用必须拒绝，
 * 不能显示空白）。判定复用 {@link UpgradeTreeHolder#isAvailable()}，
 * 与 GUI / 客户端状态机是同一个口径，不存在两套真相。
 *
 * <h2>四种发送时机</h2>
 * <ol>
 *   <li><b>玩家登录</b>（{@link #onPlayerJoin} / {@link #sendTo}）：只发给该玩家。
 *       覆盖「后进服的玩家」—— 他们错过了之前所有广播。</li>
 *   <li><b>快照发布成功后</b>（{@link #broadcastAfterPublish}）：发给所有在线玩家。
 *       读的是发布<b>之后</b>的 {@code current()}。</li>
 *   <li><b>切换维度 / 重生</b>：由 {@link UpgradeTreeSyncEvents} 调 {@link #sendTo} 重发一次
 *       （客户端过维度时可能重建状态，重发是低成本的兜底；代数是幂等的）。</li>
 *   <li><b>手动重发</b>（{@link #sendTo} 的公开性）：供以后的重发命令
 *       （如 {@code /voidcore resync}）或客户端主动请求使用。</li>
 * </ol>
 *
 * <h2>时序：玩家加入时恰逢 {@code /reload}（用户裁决 §1 末）</h2>
 * <pre>
 * t0  玩家 A 登录              → 发 gen=3（旧的，但当时确实生效的那份）
 * t1  /reload 开始（prepare）  → 候选只写不进 current，A 手上仍是 gen=3
 * t2  apply 成功 → publish     → current() 变 gen=4；broadcastAfterPublish() 广播 gen=4
 * t3  A 收到 gen=4             → 客户端规则 incoming &gt; current，3 → 4 被接受
 * </pre>
 * 两个关键点，缺一不可：
 * <ul>
 *   <li><b>t0 发的是 t0 那一刻的 {@code current()}</b>，所以 A 拿到的是当时真正有效的数椐，
 *       而不是「即将成为有效」的候选（prepare 阶段绝不对外可见）。</li>
 *   <li><b>t2 的重发不是可选的</b>：若只「加入时发一次」，A 会永远停在 gen=3。
 *       代数单调递增正是为了让「晚到的旧包」不能覆盖「已应用的新包」——
 *       反过来说，只要 new &gt; old，对同一玩家反复发都是安全的。</li>
 * </ul>
 * 若 {@code /reload} 在 t1 失败：{@code publish} 被拒、{@code current()} 仍是 gen=3，
 * 于是 t2 不会发生（发布未成功就不会广播），A 手上的 gen=3 继续正确 ——
 * 这正是「重载失败保留旧快照」在网络层的自然结果，本类不需要为此写特例。
 *
 * <h2>线程模型（重要）</h2>
 * <ul>
 *   <li>{@link PlayerEvent.PlayerLoggedInEvent} 由服务端<b>主线程</b>派发，
 *       所以 {@link #onPlayerJoin} 天然在安全线程上。</li>
 *   <li>{@link PacketDistributor#sendToPlayer} / {@link #sendToAllPlayers} 本身是线程安全的
 *       （内部排队到网络层），从任何线程调用都不会崩。</li>
 *   <li><b>但语义上广播应在主线程或线程安全位置调用</b>：本类会读
 *       {@link UpgradeTreeHolder#current()} 与玩家列表，在别的线程上取到的是
 *       「某个时刻的快照」而非「本次 tick 的确定状态」。若你从异步线程
 *       （自己的 {@code CompletableFuture}、IO 线程、reload 的 prepare 阶段）触发，
 *       请先切回主线程：
 *       <pre>{@code
 *       server.execute(UpgradeTreeSyncSender::broadcastAfterPublish);
 *       }</pre>
 *       而不是直接调用。</li>
 *   <li>接收侧由 {@link UpgradeTreeSyncHandler} 落地；{@code PayloadRegistrar} 默认已把
 *       handler 切到主线程执行，本类不需要再包一层。</li>
 * </ul>
 *
 * <h2>与发布路径的关系</h2>
 * {@code UpgradeTreeHolder.publish} 是唯一「成功」的定义点：它在
 * {@code current()} 已被原子替换之后调用 {@link #broadcastAfterPublish()}。
 * 本类因此<b>不需要</b>判断发布是否成功 —— 失败时它压根不会被调用。
 * 首次资源加载可能早于 {@code MinecraftServer} 创建，那种情况下玩家列表不存在，
 * 本类安全跳过（登录时还会再发一次）。
 */
public final class UpgradeTreeSyncSender {

    // 载荷版本号**不再**在本类定义（原先这里是 private static final PAYLOAD_VERSION = "1"）。
    // 项目曾出现两份版本真相：本常量的 "1" 真的传给了 registrar，而
    // UpgradeTreeSyncPayload.PROTOCOL_VERSION 的 "1" 全项目零引用，是死代码 ——
    // 于是「改协议版本」时改错了那一份完全不会有任何效果。
    // 现在统一以 UpgradeTreeSyncPayload.PROTOCOL_VERSION 为准（与
    // UpgradeBuyRequestHandler 的写法一致），升号只有一个地方要改。
    private UpgradeTreeSyncSender() {
    }

    /**
     * 某个玩家当前授权核心的队列填充入口。
     *
     * <p>生产路径由 {@code PowerCoreBlockEntity#buildSyncPayloadWithQueue} 提供；
     * 它是本类与「核心」之间的唯一抽象。单玩家路径与发布广播共用这一入口，
     * 测试也能用真实载荷构建替身直接验证逐玩家发送，而不必启动 Minecraft 服务器。</p>
     */
    @FunctionalInterface
    interface QueuePayloadBuilder {
        UpgradeTreeSyncPayload build(UpgradeTreeSyncPayload base);
    }

    // -----------------------------------------------------------------------
    // 注册
    // -----------------------------------------------------------------------

    /**
     * 注册客户端方向的 payload 处理。由 {@link VoidCore} 在 <b>mod 事件总线</b>上调用：
     * {@code modEventBus.addListener(UpgradeTreeSyncSender::registerPayloads)}。
     *
     * <p>只注册 {@code playToClient}：这个包<b>没有</b>服务端方向 —— 客户端不会把树发上来，
     * 服务端的树只由数据包决定。少注册一个方向就少一个可被伪造的入口。</p>
     *
     * <p>handler 直接指向 {@link UpgradeTreeSyncHandler#handle}，把「解码后写哪个状态机」
     * 留在它自己的类里；本类只管发。</p>
     */
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        // 版本号来自 UpgradeTreeSyncPayload（唯一真相）。NeoForge 的
        // NetworkComponentNegotiator 会在握手期比较两端这个字符串，不等即
        // version.mismatch → 断开并下发 ModdedNetworkSetupFailedPayload。
        // 所以「旧客户端读到错位数据」不会发生，本类不需要写版本兼容分支。
        PayloadRegistrar registrar = event.registrar(UpgradeTreeSyncPayload.PROTOCOL_VERSION);
        registrar.playToClient(
                UpgradeTreeSyncPayload.TYPE,
                UpgradeTreeSyncPayload.STREAM_CODEC,
                UpgradeTreeSyncHandler::handle);
        // 材料预演报告：与升级树同一条共享协议通道（同一份版本契约、同一个 registrar），
        // 所以「两端协议版本一致」这一条对它同样成立。
        // 仍然只注册 playToClient：这个包只有「服务端算完发给请求者」一个方向，
        // 客户端不会把预览发上来 —— 少一个方向就少一个可被伪造的入口。
        registrar.playToClient(
                dev.voidcore.structure.MaterialPreviewPayload.TYPE,
                dev.voidcore.structure.MaterialPreviewPayload.STREAM_CODEC,
                dev.voidcore.structure.MaterialPreviewPayload::handle);
        VoidCore.LOGGER.debug("[voidcore] 已注册升级树同步载荷（playToClient, version={}）",
                UpgradeTreeSyncPayload.PROTOCOL_VERSION);
    }

    // -----------------------------------------------------------------------
    // 发送时机
    // -----------------------------------------------------------------------

    /**
     * 玩家登录：把<b>当前</b>有效快照发给该玩家（用户裁决 §1）。
     *
     * <p>挂在游戏总线的 {@link PlayerEvent.PlayerLoggedInEvent} 上。此时玩家已通过登录阶段、
     * 可以接收 play 阶段的包，是「越早越好」的唯一安全点。若此刻服务器还没有可用快照，
     * 玩家收到 {@code available = false}，客户端据此禁用升级树页面；之后 {@code /reload}
     * 成功时由 {@link #broadcastAfterPublish()} 补发真正可用的那一份。</p>
     */
    public static void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            // 理论上登录事件只有服务端玩家会触发；用 instanceof 而不是强转，
            // 是因为集成服务器的类型边界不值得赌。
            return;
        }
        sendTo(player);
    }

    /**
     * 快照发布成功后：广播给所有在线玩家（用户裁决 §2）。
     *
     * <p><b>只广播，不做别的</b>：发布是否成功由 {@code UpgradeTreeHolder.publish} 决定，
     * 本方法不检查、不重试、不改任何状态。调用点在 publish 内部、{@code current()}
     * 已替换之后，所以发出去的一定是新快照。</p>
     *
     * <p><b>服务器还不存在时安全跳过</b>：首次资源加载早于 {@code MinecraftServer} 创建，
     * 那时 {@link ServerLifecycleHooks#getCurrentServer()} 为 {@code null}，
     * 直接交给 {@code PacketDistributor} 会 NPE。没有服务器 = 没有在线玩家 = 无需广播，
     * 玩家登录时自会补发。</p>
     *
     * <p><b>线程</b>：请在主线程调用；异步线程请先
     * {@code server.execute(UpgradeTreeSyncSender::broadcastAfterPublish)}（见类注释）。</p>
     */
    public static void broadcastAfterPublish() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getPlayerList() == null
                || server.getPlayerList().getPlayers().isEmpty()) {
            // 无服务器 / 无人在线：不发，也不记 warn —— 首次加载时这是正常路径
            VoidCore.LOGGER.debug("[voidcore] 升级树快照广播跳过：当前没有在线玩家");
            return;
        }

        // 发布后的树快照只构建一次：所有在线玩家拿到同一 generation 的树。
        // 不能再用 sendToAllPlayers(base)：base 的队列段是默认空队列，而客户端
        // UpgradeTreeSyncHandler 无条件接受队列段，会把在线玩家的队列视图清空。
        // 这里逐玩家复用 buildPayloadFor，把各自授权核心的真实队列随同一份树发给本人。
        UpgradeTreeSyncPayload base = buildCurrentPayload();
        broadcastPayloads(
                server.getPlayerList().getPlayers(),
                base,
                UpgradeTreeSyncSender::buildPayloadFor,
                (player, payload) -> PacketDistributor.sendToPlayer(player, payload));
        VoidCore.LOGGER.debug("[voidcore] 升级树快照已广播：gen={} available={} nodes={}",
                base.generation(), base.available(), base.nodes().size());
    }

    /**
     * 逐玩家广播的最小可测单元：对每个在线玩家构造本人载荷并发送。
     *
     * <p>生产路径传入已发布一次的 {@code base}、{@link #buildPayloadFor} 与
     * {@link PacketDistributor#sendToPlayer}。没有在线玩家时不调用构造器或发送器。
     * 该接缝只承载「发给谁、发什么」这一条发包职责，不复制核心解析或队列求值。</p>
     */
    static <P> int broadcastPayloads(
            List<P> players,
            UpgradeTreeSyncPayload base,
            BiFunction<P, UpgradeTreeSyncPayload, UpgradeTreeSyncPayload> payloadForPlayer,
            BiConsumer<P, UpgradeTreeSyncPayload> sender) {
        if (players == null || players.isEmpty()) {
            return 0;
        }
        int sent = 0;
        for (P player : players) {
            sender.accept(player, payloadForPlayer.apply(player, base));
            sent++;
        }
        return sent;
    }

    /**
     * 给单个玩家发<b>当前</b>快照。
     *
     * <p>每次调用都重新读 {@link UpgradeTreeHolder#current()}：本方法<b>不缓存</b>任何东西，
     * 所以「先 join 后 reload」的玩家不会卡在旧代数上（见类注释的时序图）。</p>
     *
     * <p>玩家已断开时 {@code PacketDistributor} 会安静丢弃，因此不需要在这里额外判连接状态。</p>
     */
    public static void sendTo(ServerPlayer player) {
        if (player == null) {
            return;
        }
        // 走带队列的版本（PROTOCOL_VERSION 5 起）：单发是「玩家刚开界面」或
        // 「队列刚被改动」这两条路径，两者都需要队列数据。
        PacketDistributor.sendToPlayer(player, buildPayloadFor(player));
    }

    /**
     * 构造「此刻」的载荷 —— 全类唯一的载荷构造点，保证四条发送路径口径完全一致。
     *
     * <p>三条不变量：</p>
     * <ol>
     *   <li>快照为 {@code null}（从未成功发布）→ {@code generation = 0} 的哨兵值 +
     *       {@code available = false} + 空节点表。真实快照的代数从 1 起，所以 0 不会与任何
     *       真实代数撞车，客户端状态机的「只接受更大代数」也不会被它污染。</li>
     *   <li>快照存在但 {@link UpgradeTreeHolder#isAvailable()} 为 {@code false}
     *       （例如有效节点为空）→ 发<b>真实代数</b>以便客户端识别进度，但
     *       {@code available = false} 且<b>清空节点表</b> ——
     *       半棵可用的树比明确的「不可用」更容易让 GUI 出错。</li>
     *   <li>可用 → 发 {@code validNodes()}（已剔除被隔离节点）。隔离节点<b>绝不</b>下发：
     *       客户端树里出现一个前置已失效的节点，等于把永远点不亮的按钮画给玩家。</li>
     * </ol>
     */
    private static UpgradeTreeSyncPayload buildCurrentPayload() {
        return buildCurrentPayloadPublic();
    }

    /**
     * 构造「此刻」的升级树载荷（不含队列）。
     *
     * <p>暴露给 {@code PowerCoreBlockEntity} 是为了让「队列指纹」与「真正的发送」
     * 用<b>同一份</b>基础载荷 —— 若指纹基于另一份构造，两处对 generation 或
     * available 的理解可能不同，而去重就会基于错误的前提。</p>
     */
    public static UpgradeTreeSyncPayload buildCurrentPayloadPublic() {
        // 读当前快照：在这里读、不在调用方读，返回后不再持有旧引用
        UpgradeTreeSnapshot snapshot = UpgradeTreeHolder.current();

        if (snapshot == null) {
            // 从未成功发布过：没有代数可用，用哨兵 0
            return UpgradeTreeSyncPayload.unavailable(0);
        }

        int generation = snapshot.generation();
        if (!UpgradeTreeHolder.isAvailable()) {
            return UpgradeTreeSyncPayload.unavailable(generation);
        }

        List<UpgradeNode> nodes = snapshot.validNodes();
        return UpgradeTreeSyncPayload.of(generation, nodes);
    }

    /**
     * 为<b>某个玩家所在的核心</b>构造载荷 —— 含该核心的队列视图。
     *
     * <h2>为什么队列必须按核心取，而不是全局</h2>
     * <p>队列属于核心，不属于玩家也不属于终端（{@code AUTO_UPGRADE_QUEUE_DESIGN} §8.1）。
     * 同一个玩家可能在不同维度有多个核心，所以「他看到哪一条队列」取决于
     * 他此刻绑定的是哪个核心 —— 那正是 {@code CoreAccessService} 记录的东西。</p>
     *
     * <h2>哪些情况会退化成「没有队列数据」</h2>
     * <ul>
     *   <li>玩家没有绑定记录（还没开过界面）→ 空队列 + {@code queueLimit = 0}；</li>
     *   <li>绑定失效（核心被拆 / 终端不再指向它）→ 同上；</li>
     *   <li>核心读不到队列求值（快照缺失）→ 空队列，但 {@code pauseReason} 会说明原因。</li>
     * </ul>
     * <p>三种情况都不报错：升级树本身仍然要发（那是玩家开界面的前提），
     * 只是队列面板显示为空。把整个包拒发会让玩家连树都看不到。</p>
     *
     * @param player 目标玩家；{@code null} 时退化成不带队列的版本
     * @return 完整载荷（永不为 {@code null}）
     */
    public static UpgradeTreeSyncPayload buildPayloadFor(@org.jetbrains.annotations.Nullable
                                                         net.minecraft.server.level.ServerPlayer player) {
        return buildPayloadFor(player, buildCurrentPayload());
    }

    /**
     * 用指定的已发布基础载荷为某个玩家构造载荷。
     *
     * <p>广播路径对同一代已发布快照只构建一次基础载荷，再为每个在线玩家各自补队列；
     * 单玩家路径与测试复用同一套降级语义：无授权核心或树不可用时原样返回基础载荷，
     * 队列构造异常时退回基础载荷。</p>
     */
    static UpgradeTreeSyncPayload buildPayloadFor(
            @org.jetbrains.annotations.Nullable net.minecraft.server.level.ServerPlayer player,
            UpgradeTreeSyncPayload base) {
        return fillQueue(base, resolveQueueBuilder(player));
    }

    /**
     * 把授权核心的队列视图填入基础载荷。
     *
     * <p>没有授权核心、树不可用或队列构造异常时都退回基础载荷（保持原单玩家路径语义）。</p>
     */
    static UpgradeTreeSyncPayload fillQueue(
            UpgradeTreeSyncPayload base,
            @org.jetbrains.annotations.Nullable QueuePayloadBuilder queuePayload) {
        if (queuePayload == null || !base.available()) {
            return base;
        }
        try {
            return queuePayload.build(base);
        } catch (RuntimeException e) {
            // 队列数据出问题（求值异常等）不该让玩家连升级树都收不到。
            // 降级成「树正常、队列为空」，并留一条日志。
            VoidCore.LOGGER.warn("[voidcore] 构造队列同步数据失败，本次只发升级树", e);
            return base;
        }
    }

    /**
     * 解析玩家授权核心对应的队列填充入口；没有授权核心时返回 {@code null}。
     * 核心解析沿用 {@link #resolveCoreOf}（菜单优先、无效菜单失败关闭）。
     */
    @org.jetbrains.annotations.Nullable
    private static QueuePayloadBuilder resolveQueueBuilder(
            @org.jetbrains.annotations.Nullable net.minecraft.server.level.ServerPlayer player) {
        dev.voidcore.blockentity.PowerCoreBlockEntity core = resolveCoreOf(player);
        return core == null ? null : core::buildSyncPayloadWithQueue;
    }

    /**
     * 解析玩家的绑定核心 —— <b>优先用当前打开的终端菜单</b>，其次退回
     * {@link CoreAccessService} 的会话绑定。
     *
     * <p><b>为什么菜单优先</b>：菜单绑定的是「这次开窗的那个终端 + 那台核心」，
     * 它是此刻最权威的上下文。而 {@code CoreAccessService} 记录的是<b>最近一次</b>开过的界面，
     * 可能在另一个维度、另一台核心上 —— 用它发队列就会把 A 的队列发到 B 的界面上。</p>
     *
     * <p><b>菜单返回 null 时也结束</b>（不退回会话绑定）：终端菜单明确表示「我这边现在没有
     * 可用核心」时，退回一条旧的会话绑定就是把已断开的核心的数据继续喂给客户端 ——
     * 队列面板会显示一台已经不在网络上的机器。这也是「核心掉线后队列要清空」的实现点。</p>
     *
     * <p>{@link CoreAccessService} 仍然保留，用于<b>终端之外的队列命令</b>
     * （{@code QueueOpsHandler} 在玩家没开界面时走它）。</p>
     */
    @org.jetbrains.annotations.Nullable
    private static dev.voidcore.blockentity.PowerCoreBlockEntity resolveCoreOf(
            @org.jetbrains.annotations.Nullable net.minecraft.server.level.ServerPlayer player) {
        if (player == null) {
            return null;
        }
        if (player.containerMenu instanceof
                dev.voidcore.menu.UpgradeTreeMenu treeMenu) {
            // 注意：null 是结论，不是「没找到」—— 直接返回，不 fallback（见方法注释）。
            return treeMenu.getCoreForPurchase();
        }
        var resolved = dev.voidcore.upgrade.queue.craft.CoreAccessService.get().resolve(player);
        return resolved instanceof dev.voidcore.upgrade.queue.craft.CoreAccessService.Ok ok
                ? ok.core() : null;
    }
}
