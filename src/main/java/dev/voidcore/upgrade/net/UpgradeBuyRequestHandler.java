package dev.voidcore.upgrade.net;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.menu.PowerCoreMenu;
import dev.voidcore.menu.UpgradeTreeMenu;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.jetbrains.annotations.Nullable;

/**
 * 服务端处理购买请求。
 *
 * <h2>校验顺序（用户审查 §1）</h2>
 * <pre>
 * ⓪ 带了 expectedLevel？   没带 → 拒绝（INVALID）。网络路径不允许「自愿放弃幂等」
 * ① generation 匹配？      不匹配 → 拒绝 + 提示刷新（界面已过期，节点含义可能已变）
 * ② 当前快照里有这节点？    没有   → 拒绝（被删 / 被隔离）
 * ③ 节点可购买？           否     → 拒绝（数据包 enabled=false）
 * ④ 找到玩家打开的那个核心（菜单反查）
 * ⑤ 交给 BE：{@code tryUpgrade(nodeId, player, expectedLevel)} —— 由 BE 在扣料前调用
 *    {@code UpgradePurchaseGate} 做<b>唯一一次</b>幂等判定 + 条件判定 + 计价 + 扣材料
 * </pre>
 *
 * <p><b>为什么幂等比较不在本类里</b>：升级有两条入口（终端的升级树走本包，核心菜单走
 * vanilla 按钮包）。把「请求以为的等级 == 核心此刻的等级」写在网络层，等于让菜单入口
 * 天然绕过它；两处各写一份则是本项目禁止的「两处真相」。所以判定下沉到
 * {@code UpgradePurchaseGate}，本类只负责<b>如实转发</b>客户端带上的等级。</p>
 *
 * <p><b>为什么先比 generation</b>：如果先按 nodeId 查节点，一个「旧界面 + 恰好仍存在的节点」
 * 会通过前两步 —— 玩家点的是槽位 2（他以为是 node_c），而 node_c 在新快照里也还在，
 * 只是位置变了。这时服务端会以为他想买 node_c 并「验证通过」。
 * 先比版本能直接识别「这个界面用的是旧数据」，语义上更准确，也更安全。</p>
 *
 * <h2>为什么不复用 clickMenuButton</h2>
 * 那个通道只有 1 个 int，装不下「身份 + 版本」。既然要做对，就单独一个包，
 * 顺便把身份从「位置」改成「稳定 id」。
 *
 * <h2>线程语义（重要：不要再包一层）</h2>
 * <p>{@link #registerPayloads} 用的 {@code PayloadRegistrar} 在构造时
 * {@code thread = HandlerThread.MAIN}，而 {@code PayloadRegistrar#register}
 * （源码 {@code PayloadRegistrar.java:166-168}）在 MAIN 时会自动把我们的 handler
 * 包进 {@code MainThreadPayloadHandler}；后者的 {@code handle} 就是
 * {@code context.enqueueWork(() -> handler.handle(payload, context))}
 * （{@code MainThreadPayloadHandler.java:15-17}）。</p>
 *
 * <p>所以本类的 {@link #handle} <b>已经在服务端主线程上执行</b>，方法体里<b>不需要</b>
 * 再写 {@code context.enqueueWork(...)}。原来那层包裹是纯重复：多一次排队、多一层闭包，
 * 还让「这段代码到底在哪个线程跑」需要读两层才能确认。</p>
 */
public final class UpgradeBuyRequestHandler {

    private UpgradeBuyRequestHandler() {
    }

    // -----------------------------------------------------------------------
    // 注册
    // -----------------------------------------------------------------------

    /**
     * 注册 {@code voidcore:upgrade_buy_request} 的<b>服务端方向</b>处理。
     *
     * <p><b>本方法本身就是那次崩溃的修复</b>：包类型 {@code TYPE} 早就定义好、客户端也早就在发，
     * 但这个 payload 从来没有被注册过。NeoForge 的 {@code NetworkRegistry.checkPacket}
     * （{@code NetworkRegistry.java:457-469}）是客户端<b>发送前的硬校验</b>：目标 id 不在
     * 「当前连接已协商的通道」里就抛
     * {@code UnsupportedOperationException: Payload %s may not be sent to the server!}。
     * 那条异常在客户端主线程抛出，直接崩游戏（崩溃报告即
     * {@code crash-2026-11-29_15.05.16-client.txt}）。</p>
     *
     * <p><b>只用 {@code playToServer}、不用 {@code playBidirectional}</b>：这个包的方向是
     * 「客户端请求 → 服务端执行」，服务端永远不会把购买请求发给客户端。
     * {@code playBidirectional} 会把这个 handler 同时注册到 CLIENTBOUND 方向，
     * 等于多开一个「别人能发给你」的入口 —— 少注册一个方向就少一个可被伪造的面。</p>
     *
     * <p>由 {@link VoidCore} 在 <b>mod 事件总线</b>上调用：
     * {@code modEventBus.addListener(UpgradeBuyRequestHandler::registerPayloads)}。
     * 必须是 mod 总线而不是 {@code NeoForge.EVENT_BUS}：{@code RegisterPayloadHandlersEvent}
     * 实现 {@code IModBusEvent}，挂错总线收不到事件，于是又回到「从未注册」的状态。</p>
     */
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(UpgradeBuyRequestPayload.PROTOCOL_VERSION);
        registrar.playToServer(
                UpgradeBuyRequestPayload.TYPE,
                UpgradeBuyRequestPayload.STREAM_CODEC,
                UpgradeBuyRequestHandler::handle);
        VoidCore.LOGGER.debug("[voidcore] 已注册购买请求载荷（playToServer, version={}）",
                UpgradeBuyRequestPayload.PROTOCOL_VERSION);
    }

    // -----------------------------------------------------------------------
    // 处理
    // -----------------------------------------------------------------------

    /**
     * 处理一条购买请求。
     *
     * <p><b>调用线程</b>：服务端主线程（由 {@code MainThreadPayloadHandler} 保证，见类注释）。
     * 因此这里可以直接读世界、读 BE、扣物品、给玩家发消息，<b>不需要</b>再包
     * {@code context.enqueueWork} —— 包了只是把同一段代码晚一个 tick 执行，行为完全一样，
     * 却让读者以为「这段代码可能不在主线程」。</p>
     *
     * <p>若将来有人把注册改成 {@code .executesOn(HandlerThread.NETWORK)}，
     * 那就<b>必须</b>在这里包一层 {@code context.enqueueWork}，否则 {@code tryUpgrade}
     * 会在网络线程上改世界状态（并发写 BE、乱序扣料）。</p>
     */
    public static void handle(UpgradeBuyRequestPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) {
            // 服务端方向理论上只有 ServerPlayer；断线竞态下仍用 instanceof 兜底，
            // 不值得为省一次判断去赌类型边界。
            return;
        }
        UpgradeBuyRequestPayload.Result result = process(payload, player);
        logResult(payload, player, result);
    }

    /** 真正校验逻辑，抽出来便于阅读与未来单测。 */
    private static UpgradeBuyRequestPayload.Result process(UpgradeBuyRequestPayload payload,
                                                          ServerPlayer player) {
        // ⓪ 「必须带等级」—— 排在 generation 检查之前。
        //
        // 为什么这是一条硬性前置而不是可有可无的礼貌检查：LEVEL_UNSPECIFIED 的语义是
        // 「本条请求放弃幂等保护」。若网络路径允许它，就等于给客户端留了一条合法绕过幂等闸门的
        // 通道 —— 双击/连点被拦下只需要把 expectedLevel 填成 -1。闸门只有在「每条请求都
        // 必须声明自己基于哪个等级」时才成立，所以这里先拒绝，不进入任何后续判定。
        //
        // 判 INVALID 而不是新造一个 Result：这条包在协议层面就是畸形的（三参构造是唯一
        // 合法来源），与「玩家点了个买不到的节点」是不同性质的事，日志里用 INVALID 足够区分。
        if (!payload.hasExpectedLevel()) {
            VoidCore.LOGGER.warn("[voidcore] 购买请求缺少 expectedLevel，已拒绝（{} by {}）",
                    payload.describe(), player.getGameProfile().getName());
            return UpgradeBuyRequestPayload.Result.INVALID;
        }

        // ① 版本一致性：界面是否基于当前快照。
        // 这里直接取值 —— 原来开头还有一行裸的 UpgradeTreeHolder.current(); 是空调用
        // （返回值被丢弃，下一行才真正取值），纯噪音，已删除。
        var snapshot = UpgradeTreeHolder.current();
        if (snapshot == null) {
            // 服务端自己没有可用树：请求无从校验
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.unavailable"), true);
            return UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
        }
        int currentGeneration = snapshot.generation();
        if (payload.expectedGeneration() != currentGeneration) {
            // 不静默丢弃：明确告诉玩家数据已更新，让他重新打开界面
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.stale"),
                    true);
            return UpgradeBuyRequestPayload.Result.STALE_GENERATION;
        }

        // ② 当前快照里有没有这个节点（用 id，不用位置）
        String rawId = payload.nodeId().toString();
        UpgradeNode node = ServerUpgradeAccess.node(rawId).orElse(null);
        if (node == null) {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.locked"), false);
            return UpgradeBuyRequestPayload.Result.NODE_NOT_FOUND;
        }

        // ③ 数据包说它不可购买
        if (!node.enabled()) {
            player.displayClientMessage(
                    Component.translatable("voidcore.msg.upgrade.locked"), false);
            return UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
        }

        // ④ 找到玩家刚打开的那个核心，交给它重新验证 + 计价 + 扣材料
        PowerCoreBlockEntity core = resolveCore(player);
        if (core == null) {
            return UpgradeBuyRequestPayload.Result.INVALID;
        }

        // ⑤ 幂等闸门已下沉到 UpgradePurchaseGate（由核心在扣料前调用一次）。
        // 这里只把「客户端以为的等级」如实交下去 —— 绝不在这里再比一遍，
        // 否则「网络入口」与「菜单入口」就有了两套判定，迟早不一致。
        int expectedLevel = payload.hasExpectedLevel()
                ? payload.expectedLevel()
                : UpgradeBuyRequestPayload.LEVEL_UNSPECIFIED;
        boolean ok = core.tryUpgrade(node.id(), player, expectedLevel);
        return ok ? UpgradeBuyRequestPayload.Result.OK : UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
    }

    /**
     * 从玩家当前打开的菜单反查核心 —— <b>两级</b>：先升级树菜单，再发电核心菜单。
     *
     * <p><b>为什么不从包里的坐标取</b>：那等于让客户端指定「给哪个核心升级」。
     * 一个精心构造的包就能指向世界任意坐标，服务端照着升级 —— 这是远程伪造。
     * 这里只认「玩家此刻真的开着这个菜单」，而菜单实例是服务端自己在开窗时创建的，
     * 客户端碰不到它的内部字段，伪造不了。</p>
     *
     * <p><b>为什么必须两级</b>（这条曾让功能整体失效）：升级树是从
     * {@code VoidTerminalPart} 打开的，对应 {@link UpgradeTreeMenu}；而
     * {@link PowerCoreMenu} 是空手右键核心开出的<b>状态页</b>。
     * 原实现只认 {@code PowerCoreMenu}，于是在升级树界面点购买时 instanceof 恒为 false
     * → 恒返回 {@code null} → 请求一律以 {@code INVALID} 被丢弃
     * （表现是「点了没反应，也没有任何提示」）。两条入口都要认。</p>
     *
     * <p>两个 {@code getCoreForPurchase()} 的语义差异由它们各自负责：
     * {@code PowerCoreMenu} 在只读时返回 {@code null}（状态页不是升级入口）；
     * {@code UpgradeTreeMenu} 校验「核心非 null 且未被移除」。这里不重复判定，
     * 避免出现两套略有出入的规则。</p>
     */
    @Nullable
    private static PowerCoreBlockEntity resolveCore(ServerPlayer player) {
        if (player.containerMenu instanceof UpgradeTreeMenu treeMenu) {
            PowerCoreBlockEntity bound = treeMenu.getCoreForPurchase();
            if (bound == null) {
                return null;
            }
            if (treeMenu.getSide() == null) {
                // 开窗时就没拿到朝向（旧构造 / 中心 Part）：没有重新推导的输入，
                // 只能用开窗时那个实例。它已经过 getCoreForPurchase 的 isRemoved 校验。
                return bound;
            }
            // 有朝向：用「终端宿主坐标 + 朝向」把核心重新推导一遍，而不是直接信开窗时那个实例。
            //
            // 为什么需要：开窗到点击之间可能发生区块卸载重载（BE 实例被重建 —— 旧实例的
            // isRemoved() 未必为 true，但它已经不属于这个世界）、玩家换了核心、核心被拆、
            // 终端所在的线缆被换成别的 Part。rebind 每次都从网格重新问一遍，
            // 并用 cached 做一次坐标比对：网格上的核心若已换人，返回 null。
            //
            // rebind 返回 null 时【拒绝】而不是退回 bound：这里的 null 每一分支都是
            // 「绑定确实失效了」的确定结论（线缆没了 / 那一面换了 Part / 网格上没有核心 /
            // 核心正在被移除 / 核心换人）。退回旧实例会让一次失效的绑定继续可用。
            return dev.voidcore.parts.VoidTerminalPart.rebind(
                    player.level(), treeMenu.getTerminalPos(), treeMenu.getSide(), bound);
        }
        if (player.containerMenu instanceof PowerCoreMenu coreMenu) {
            return coreMenu.getCoreForPurchase();
        }
        return null;
    }

    private static void logResult(UpgradeBuyRequestPayload payload, ServerPlayer player,
                                  UpgradeBuyRequestPayload.Result result) {
        if (result == UpgradeBuyRequestPayload.Result.OK) {
            VoidCore.LOGGER.debug("[voidcore] 购买成功：{} by {}",
                    payload.describe(), player.getGameProfile().getName());
        } else {
            VoidCore.LOGGER.info("[voidcore] 购买被拒（{}）：{} by {}",
                    result, payload.describe(), player.getGameProfile().getName());
        }
    }
}
