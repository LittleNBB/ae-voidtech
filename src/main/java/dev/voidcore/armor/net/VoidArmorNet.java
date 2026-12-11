package dev.voidcore.armor.net;

import dev.voidcore.VoidCore;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/**
 * 虚空装甲的<b>网络包注册入口</b>。
 *
 * <h2>必须挂在 mod 事件总线</h2>
 *
 * <p>{@link RegisterPayloadHandlersEvent} 实现 {@code IModBusEvent}，只会在
 * <b>mod 事件总线</b>上派发。由 {@code VoidCore} 的构造器这样挂：</p>
 * <pre>{@code
 * modEventBus.addListener(dev.voidcore.armor.net.VoidArmorNet::registerPayloads);
 * }</pre>
 * <p>挂到 {@code NeoForge.EVENT_BUS}（游戏总线）上<b>永远不会被触发</b>，表现是
 * 「客户端发了包但服务端从没收到」，而日志里一条错都没有 —— 本项目在
 * {@code UpgradeBuyRequestHandler} 的注释里记过这条坑（那次是漏注册，直接崩客户端）。</p>
 *
 * <h2>四个包，两个方向，各自只注册一边</h2>
 * <ul>
 *   <li>{@code playToServer}：{@link VoidPortalActionPayload}（开/固定/拆）、
 *       {@link VoidPhaseTogglePayload}（翻转相位意图）；</li>
 *   <li>{@code playToClient}：{@link VoidPhaseStatePayload}（相位是否生效）、
 *       {@link VoidPortalSyncPayload}（门对的形状）。</li>
 * </ul>
 * <p>不用 {@code playBidirectional}：那会把手势注册到<b>两个</b>方向，等于多开一个
 * 「别人能发给你」的入口。少注册一个方向就少一个可被伪造的面。</p>
 *
 * <h2>版本号只有一个来源</h2>
 *
 * <p>{@code registrar(...)} 的版本字符串取 {@link VoidPortalActionPayload#PROTOCOL_VERSION}，
 * 四个包声明的 {@code PROTOCOL_VERSION} 目前<b>都是 {@code "1"}</b>。这里刻意<b>不</b>写字面量
 * {@code "1"}：本项目曾经出现过「发送方硬编码 {@code "1"}，而 {@code PROTOCOL_VERSION}
 * 常量零引用」的死代码，结果「改协议版本」改错了那一份、完全没有任何效果
 * （见 {@code UpgradeTreeSyncSender} 的类注释）。两个源真相只能留一个。</p>
 *
 * <p>NeoForge 的 {@code NetworkComponentNegotiator} 会在握手期比较两端这个字符串，
 * 不等即 version mismatch 并断开。所以「旧客户端读到错位数据」不会发生，
 * 处理器里不需要写版本兼容分支。</p>
 *
 * <h2>为什么用 {@code optional()}</h2>
 *
 * <p>与项目其余通道一致：{@code optional()} 让本组包在「对端没有这些通道」时不参与
 * 强制匹配，从而不会因为整合包里另一个 mod 的注册顺序问题把整条连接卡在握手阶段。
 * 方向上的安全性由 {@code playToServer} / {@code playToClient} 保证，与这一项无关。</p>
 */
public final class VoidArmorNet {

    private VoidArmorNet() {
    }

    /**
     * 注册虚空装甲的全部网络包。签名固定为
     * {@code static void registerPayloads(RegisterPayloadHandlersEvent)}——
     * {@code VoidCore} 以方法引用的形式持有它，改签名会让主类编译失败。
     *
     * <p>四个包共用<b>一个</b> registrar：它们同属一次协议变更（相位 + 传送门一起上线），
     * 共享同一份版本契约是准确的；将来任何一个包改线格式，一起升号即可 ——
     * 这与 {@code QueueOpsHandler} 把四个队列包放在同一组里的理由相同。</p>
     */
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        // 唯一 registrar：版本取自 payload 常量（见类注释「版本号只有一个来源」）。
        var reg = event.registrar(VoidPortalActionPayload.PROTOCOL_VERSION).optional();

        // ---- 客户端 → 服务端 ----
        // 传送门意图：包里不带坐标，落点由服务端重算（见 VoidPortalActionPayload）。
        reg.playToServer(
                VoidPortalActionPayload.TYPE,
                VoidPortalActionPayload.STREAM_CODEC,
                VoidArmorNetHandler::handlePortalAction);

        // 相位意图：空包，只能表达「按了一下」（见 VoidPhaseTogglePayload）。
        reg.playToServer(
                VoidPhaseTogglePayload.TYPE,
                VoidPhaseTogglePayload.STREAM_CODEC,
                VoidArmorNetHandler::handlePhaseToggle);

        // 侵蚀意图：空包，球心由服务端读玩家真实位置（见 VoidErosionPayload）。
        reg.playToServer(
                VoidErosionPayload.TYPE,
                VoidErosionPayload.STREAM_CODEC,
                VoidArmorNetHandler::handleErosionPulse);

        // ---- 服务端 → 客户端 ----
        // 相位是否生效：写到两端可加载的 VoidPhaseFlags，不碰任何 client 包。
        reg.playToClient(
                VoidPhaseStatePayload.TYPE,
                VoidPhaseStatePayload.STREAM_CODEC,
                VoidArmorNetHandler::handlePhaseState);

        // 门对形状：写到两端可加载的 VoidPortalClientMirror，渲染器由它自己读。
        reg.playToClient(
                VoidPortalSyncPayload.TYPE,
                VoidPortalSyncPayload.STREAM_CODEC,
                VoidArmorNetHandler::handlePortalSync);

        // 侵蚀领域状态（雾距）：写到两端可加载的 VoidErosionClientState，
        // VoidSpaceView 由它自己读。只发给领域所有者本人。
        reg.playToClient(
                VoidErosionFieldStatePayload.TYPE,
                VoidErosionFieldStatePayload.STREAM_CODEC,
                VoidArmorNetHandler::handleErosionFieldState);

        VoidCore.LOGGER.debug("[voidcore] 已注册虚空装甲网络包（3 个 playToServer / 3 个 playToClient, version={}）",
                VoidPortalActionPayload.PROTOCOL_VERSION);
    }
}
