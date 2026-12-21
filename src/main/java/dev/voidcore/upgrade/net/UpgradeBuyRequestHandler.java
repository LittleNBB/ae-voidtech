package dev.voidcore.upgrade.net;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.menu.PowerCoreMenu;
import dev.voidcore.menu.UpgradeTreeMenu;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import dev.voidcore.upgrade.server.UpgradePurchaseUseCase;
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
 * <p>⓪ 留在网络层校验输入；①～③ 与对既有用例的调用由
 * {@link UpgradePurchaseUseCase} 统一编排，④ 的菜单反查作为延迟目标在准入通过后才执行。
 * 这样业务准入可以独立验证，又不必把玩家、核心或菜单类型带进服务端用例。</p>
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

    /** 校验载荷输入并延迟授权核心，准入与购买调用委托服务端用例。 */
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

        // 版本、节点与可购买性由服务端用例对同一份快照判定；菜单反查延迟到准入通过后，
        // 以保留既有校验顺序。幂等比较仍只存在于 UpgradePurchaseGate，由核心调用一次。
        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                UpgradeTreeHolder.current(),
                payload.expectedGeneration(),
                payload.nodeId().toString(),
                payload.expectedLevel(),
                () -> {
                    PowerCoreBlockEntity core = resolveCore(player);
                    if (core == null) {
                        return null;
                    }
                    return (nodeId, expectedLevel) ->
                            core.tryUpgrade(nodeId, player, expectedLevel);
                });
        return applyOutcome(outcome, player);
    }

    /** 把服务端用例结果映射为既有网络结果，并保持原有提示文案、聊天栏/动作栏与静默分支。 */
    private static UpgradeBuyRequestPayload.Result applyOutcome(
            UpgradePurchaseUseCase.Outcome outcome, ServerPlayer player) {
        return switch (outcome) {
            case PURCHASED -> UpgradeBuyRequestPayload.Result.OK;
            case UNAVAILABLE -> {
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.unavailable"), true);
                yield UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
            }
            case STALE_GENERATION -> {
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.stale"), true);
                yield UpgradeBuyRequestPayload.Result.STALE_GENERATION;
            }
            case NODE_NOT_FOUND -> {
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.locked"), false);
                yield UpgradeBuyRequestPayload.Result.NODE_NOT_FOUND;
            }
            case NODE_DISABLED -> {
                player.displayClientMessage(
                        Component.translatable("voidcore.msg.upgrade.locked"), false);
                yield UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
            }
            case NO_AUTHORIZED_CORE -> UpgradeBuyRequestPayload.Result.INVALID;
            // 核心已按具体原因向玩家反馈，网络层不重复发提示。
            case REFUSED -> UpgradeBuyRequestPayload.Result.NOT_PURCHASABLE;
        };
    }

    /**
     * 从玩家当前打开的菜单反查核心 —— 服务端权威，<b>不接受包里的坐标</b>。
     *
     * <p>两级：升级树菜单（终端）优先，其次发电核心菜单（可升级页）。
     * {@link UpgradeTreeMenu#getCoreForPurchase()} 自己完成包括「核心仍就绪（AE 节点活跃）、
     * 终端仍在、玩家仍在终端维度且在交互距离内」在内的全部重校验 ——
     * 本方法<b>不</b>重复实现那些判定，也不在它返回 null 时退回开窗时的实例
     * （null 的每个分支都是「绑定确实失效了」的确定结论）。</p>
     *
     * <p>为什么必须两级（这条曾让功能整体失效）：升级树从 {@code VoidTerminalPart} 打开，
     * 对应 {@link UpgradeTreeMenu}；而 {@link PowerCoreMenu} 是空手右键核心开出的状态页。
     * 原实现只认后者，于是在升级树里点购买时 instanceof 恒 false → 请求一律 INVALID
     * （表现是「点了没反应，也没有任何提示」）。</p>
     */
    @Nullable
    private static PowerCoreBlockEntity resolveCore(ServerPlayer player) {
        if (player.containerMenu instanceof UpgradeTreeMenu treeMenu) {
            // 终端：菜单内部已按「维度 + 坐标」在当前网格上重新解析并做了全部闸门。
            return treeMenu.getCoreForPurchase();
        }
        if (player.containerMenu instanceof PowerCoreMenu coreMenu) {
            // 核心面板：只读状态页返回 null（状态页不是升级入口），这里不重复判定。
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
