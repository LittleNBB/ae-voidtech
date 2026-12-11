package dev.voidcore.armor.net;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionClientState;
import dev.voidcore.armor.erosion.VoidErosionPulse;
import dev.voidcore.armor.erosion.VoidErosionService;
import dev.voidcore.armor.phase.VoidPhaseFlags;
import dev.voidcore.armor.phase.VoidPhaseService;
import dev.voidcore.armor.portal.VoidPortalPair;
import dev.voidcore.armor.portal.VoidPortalService;
import dev.voidcore.armor.state.VoidArmorRuntime;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 虚空装甲网络包的全部处理器（<b>纯服务端可加载</b>）。
 *
 * <h2>硬约束：本类不得 import 任何 {@code net.minecraft.client.*}</h2>
 *
 * <p>本类被 {@link VoidArmorNet#registerPayloads} 以<b>方法引用</b>的形式引用，
 * 而载荷注册在 mod 构造期执行 —— <b>专用服务器上也会执行</b>。只要本类直接碰到
 * 一个客户端类型，专用服务器就会在网络注册那一刻抛
 * {@code NoClassDefFoundError}，而报错位置指向「注册载荷」这种与客户端毫无关系的代码，
 * 排查成本极高。两个 {@code playToClient} 处理器因此都只写
 * 「两端可加载的纯数据类」：相位写 {@link VoidPhaseFlags}，
 * 传送门写 {@link VoidPortalClientMirror}。</p>
 *
 * <h2>线程：不需要 {@code enqueueWork}</h2>
 *
 * <p>NeoForge 1.21 的 {@code PayloadRegistrar} 构造时 {@code thread = HandlerThread.MAIN}，
 * {@code PayloadRegistrar#register} 会自动把 handler 包进 {@code MainThreadPayloadHandler}，
 * 后者的 {@code handle} 就是 {@code context.enqueueWork(() -> handler.handle(...))}。
 * 所以本类的每个 {@code handle*} 都<b>已经在主线程上执行</b>，方法体里再包一层
 * {@code enqueueWork} 只是把同一段代码晚一个 tick 执行，却让读者以为
 * 「这段代码可能不在主线程」。这与 {@code QueueOpsHandler}、{@code UpgradeBuyRequestHandler}
 * 的既有纪律一致。</p>
 *
 * <h2>统一的服务端守卫</h2>
 *
 * <p>两个 {@code playToServer} 处理器的第一句都是
 * {@code if (!(context.player() instanceof ServerPlayer sp))}，不通过就记一条 warn 并返回。
 * {@code playToServer} 方向上 {@code context.player()} 理论上总是 {@code ServerPlayer}，
 * 但断线竞态下仍可能拿到别的实现 —— 用 {@code instanceof} 兜底比省一次判断去赌类型边界划算得多。</p>
 */
public final class VoidArmorNetHandler {

    private VoidArmorNetHandler() {
    }

    // =========================================================================
    // 客户端 → 服务端：传送门意图
    // =========================================================================

    /**
     * 处理传送门意图（开 / 固定 / 拆）。
     *
     * <p><b>包里没有坐标</b>，落点全部由 {@link VoidPortalService} 按玩家此刻的真实位置、
     * 真实视线、真实世界方块重算 —— 详见 {@link VoidPortalActionPayload} 的类注释。</p>
     *
     * <p>成功与失败都走同一条收尾：<b>都重发一次同步</b>。理由是客户端不应该靠
     * 「我自己刚发过一个 CREATE，所以现在应该有门了」来推断画面 —— 那在失败时
     * 会画出一对不存在的门（见 {@link VoidPortalSyncPayload} 类注释末段）。
     * 让客户端唯一的信息来源是服务端的同步包，就永远不会有「画着但不生效」的门。</p>
     */
    public static void handlePortalAction(VoidPortalActionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer sp)) {
            VoidCore.LOGGER.warn("[voidcore] 传送门意图包在非服务端玩家上被处理：{}", payload.describe());
            return;
        }
        // 三种意图各自返回是否真的改变了什么。返回值只用于日志 ——
        // 面向玩家的提示由 VoidPortalService 自己逐条发出（它知道具体是哪个条件不满足：
        // 模块没生效 / 视线退化 / 没瞄准方块 / 没有空间 / 太远 / 太近），
        // 在这里再补一句就成了同一件事的两套说法。
        boolean changed = switch (payload.action()) {
            case CREATE -> VoidPortalService.requestCreate(sp);
            case FIX -> VoidPortalService.requestFix(sp);
            case CLEAR -> VoidPortalService.requestClear(sp);
            // 蹲下按 V：第一次记录端点、第二次架门，由服务端按「已有几个点」自行判断，
            // 客户端始终只发意图、不发坐标。
            case ANCHOR -> VoidPortalService.requestAnchor(sp);
        };
        // 无论成败都重发同步：失败时这对门（可能仍然存在、也可能已被拆掉）的真实形状
        // 要立刻覆盖客户端手里的旧值。CLEAR 成功时 pairOf 返回 null → 发 cleared()。
        sendPortalSync(sp);
        VoidCore.LOGGER.debug("[voidcore] 传送门意图 {} by {}：{}",
                payload.action(), sp.getGameProfile().getName(), changed ? "成功" : "未生效");
    }

    // =========================================================================
    // 客户端 → 服务端：相位意图翻转
    // =========================================================================

    /**
     * 处理相位意图翻转。
     *
     * <h2>{@code VoidPhaseService#toggle} 的返回值<b>不能</b>直接当成新状态</h2>
     *
     * <p>实际签名是 {@code public static boolean toggle(ServerPlayer)}，并且：</p>
     * <ul>
     *   <li><b>能力不足</b>（没齐套 / 没装相位模块 / 旁观 / 已死）→ 返回 {@code false}，
     *       <b>不翻转</b>；</li>
     *   <li><b>能力满足</b> → 翻 {@code phaseWanted} 并返回<b>翻转后的新值</b>。
     *       所以「翻成关闭」也返回 {@code false}。</li>
     * </ul>
     * <p>两个 {@code false} 语义完全不同（一个是「不让翻」，一个是「翻成了关」），
     * 光看返回值分不出来。所以这里<b>在调用前后各读一次意图</b>来判断到底发生了什么：
     * 意图变了 = 真的翻转了（新值就是当前意图）；意图没变 = 被拒（能力不足）。
     * 这比「把 {@code false} 一律当失败」正确，也比在这边重写一遍能力判定安全 ——
     * 后者迟早与 {@code VoidPhaseRules.shouldEngage} 漂移成两套真相。</p>
     */
    public static void handlePhaseToggle(VoidPhaseTogglePayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer sp)) {
            VoidCore.LOGGER.warn("[voidcore] 相位翻转包在非服务端玩家上被处理：{}", payload.describe());
            return;
        }
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(sp);
        boolean before = state.phaseWanted();
        // 返回值语义有歧义（见上方注释），所以只作日志佐证，真正的判定看意图有没有变。
        boolean reported = VoidPhaseService.toggle(sp);
        boolean after = state.phaseWanted();
        boolean flipped = before != after;

        // 三个 lang 键：两个正常结果 + 一个「能力不满足」。
        // 不带参数（Component.translatable 的第二参数缺省），因为这三句话里没有要填的占位符。
        Component message;
        if (!flipped) {
            message = Component.translatable("voidcore.msg.armor.phase.unavailable");
        } else if (after) {
            message = Component.translatable("voidcore.msg.armor.phase.on");
        } else {
            message = Component.translatable("voidcore.msg.armor.phase.off");
        }
        // 聊天栏（不是 actionbar）：相位开关会影响玩家接下来的操作方式，
        // 一句 2 秒就消失的提示对「我刚才关掉了什么」帮助不大。
        sp.displayClientMessage(message, false);

        // 回给客户端的必须是<b>下一 tick 的真实生效值</b>，不能直接发 {@code after}。
        //
        // 为什么不能只发 after：能力不满足时 {@code toggle} 不翻转，{@code after} 就是
        // 旧的 {@code phaseWanted}（默认值恰好是 {@code true}）。此时若把 true 发给客户端，
        // VoidPhaseFlags 会让 PlayerPhaseMixin 在客户端每 tick 把 noPhysics 置 true ——
        // 而服务端这一侧 shouldEngage 为 false、根本没进相位。结果是客户端穿墙、
        // 服务端拦人，每 tick 被位置纠正拉一次，表现为贴墙抖动（正是
        // VoidPhaseFlags 类注释里描述的那个 bug，只是方向反了）。
        //
        // 为什么也不能发此刻的 {@code phaseEngaged()}：关掉相位的那一次按键，
        // 服务端要等下一 tick 的 VoidPhaseService#tickServer 才 release，此刻读到的仍是 true，
        // 而<b>之后没有任何代码会补发一次包</b>，客户端会一直以为自己能穿墙。
        //
        // 下一 tick 的生效值就是 {@code shouldEngage && phaseWanted}：
        // 能力满足（flipped == true）时它就是翻转后的 after；能力不满足时 shouldEngage
        // 必然为 false（VoidPhaseRules 的四条件里那一条不成立），于是为 false。
        // 所以 {@code flipped && after} 正好是这两条的合并 —— 既不需要在这边重判能力，
        // 也就不会与 VoidPhaseRules#shouldEngage 漂移成第二套真相。
        sendPhaseState(sp, flipped && after);
        VoidCore.LOGGER.debug("[voidcore] 相位意图 {} by {}：{} → {}（toggle 返回 {}）",
                payload.describe(), sp.getGameProfile().getName(), before, after, reported);
    }

    // =========================================================================
    // 客户端 → 服务端：球形虚空侵蚀脉冲
    // =========================================================================

    /**
     * 处理侵蚀意图（按了一下侵蚀键）。
     *
     * <p><b>包里没有坐标</b>：球心由 {@link VoidErosionService#requestPulse} 在服务端读
     * {@code player.blockPosition()} 得到。所有前置校验（活着 / 非旁观 / 齐套 /
     * 头盔带侵蚀模块 / 没有已在跑的脉冲）也都在服务端那一侧，
     * 这里不做任何二次判定 —— 两份判定迟早会漂移成两套真相。</p>
     */
    public static void handleErosionPulse(VoidErosionPayload payload, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer sp)) {
            VoidCore.LOGGER.warn("[voidcore] 侵蚀意图包在非服务端玩家上被处理：{}", payload.describe());
            return;
        }
        boolean started = VoidErosionService.requestPulse(sp);
        VoidCore.LOGGER.debug("[voidcore] 侵蚀意图 {} by {}：{}",
                payload.describe(), sp.getGameProfile().getName(), started ? "已启动" : "未生效");
    }

    // =========================================================================
    // 服务端 → 客户端：落地处理
    // =========================================================================

    /**
     * 落地相位状态到客户端标志位。
     *
     * <p>只写 {@link VoidPhaseFlags#setClientActive}。<b>这是有意的</b>：
     * {@code VoidPhaseFlags} 是两端都可加载的类（它只 import 了
     * {@code net.minecraft.world.entity.player.Player}），所以本方法可以在专用服务器上
     * 被安全地当作方法引用持有；而它写到客户端后，由 {@code PlayerPhaseMixin}
     * 每 tick 重新施加 {@code noPhysics} —— 客户端本地预测因此与服务端一致。</p>
     */
    public static void handlePhaseState(VoidPhaseStatePayload payload, IPayloadContext context) {
        VoidPhaseFlags.setClientActive(payload.active());
    }

    /**
     * 落地传送门同步到<b>两端可加载的中转站</b>。
     *
     * <p>本方法放在这里（而不是直接写渲染器）的原因见
     * {@link VoidPortalClientMirror} 的类注释：方法引用会被专用服务器加载，
     * 所以这具身体里<b>不能</b>出现任何 {@code dev.voidcore.client.*} 或
     * {@code net.minecraft.client.*} 类型。渲染器稍后由主代理接到 mirror 上读数据。</p>
     */
    public static void handlePortalSync(VoidPortalSyncPayload payload, IPayloadContext context) {
        if (!payload.present()) {
            // 「现在没有门」是一条正式消息：必须清掉，否则客户端会一直画旧门。
            VoidPortalClientMirror.clear();
            return;
        }
        VoidPortalClientMirror.set(new VoidPortalClientMirror.View(
                payload.owner(),
                payload.ax(), payload.ay(), payload.az(), payload.aYaw(),
                payload.bx(), payload.by(), payload.bz(), payload.bYaw(),
                payload.fixed(), payload.dimension()));
    }

    /**
     * 落地侵蚀领域雾状态到<b>两端可加载的中转站</b>。
     *
     * <p>与 {@link #handlePortalSync} 完全同构：这里<b>只</b>出现
     * {@link VoidErosionClientState}（零 client import、零 MC 客户端类型），
     * 不出现 {@code VoidSpaceView} / {@code net.minecraft.client.*}。
     * 这样专用服务器加载本类时不会顺带解析客户端类型。</p>
     *
     * <p>客户端类第一次被加载的位置因此变成「渲染器自己被加载时」，
     * 而不是「网络注册时」—— 那个位置本来就在 {@code Dist.CLIENT} 里，
     * 专用服务器永远不会走到。</p>
     *
     * <p>{@code active=false} 是<b>正式消息</b>（领域结束/登录清残留），
     * 必须清掉中转站，否则客户端会一直加着上一次会话的雾。</p>
     */
    public static void handleErosionFieldState(VoidErosionFieldStatePayload payload,
                                               IPayloadContext context) {
        if (!payload.active()) {
            VoidErosionClientState.clear();
            return;
        }
        VoidErosionClientState.set(new VoidErosionClientState.View(
                payload.dimension(),
                payload.centerX(), payload.centerY(), payload.centerZ(),
                payload.effectiveRadius(), payload.parameterRadius()));
    }

    // =========================================================================
    // 服务端 → 客户端：发送
    // =========================================================================

    /**
     * 把该玩家此刻的门对形状发给他本人；没有门时发 {@link VoidPortalSyncPayload#cleared()}。
     *
     * <p><b>只发给所有者本人</b>：门对是玩家私人设施（别人穿过没用，别人的客户端也没有
     * 权限知道它在哪里）。{@code PacketDistributor.sendToPlayer} 天然限定单人。</p>
     *
     * <p>玩家已断开时 {@code PacketDistributor} 会安静丢弃，因此不需要在这里额外判连接状态。</p>
     */
    public static void sendPortalSync(ServerPlayer player) {
        if (player == null) {
            return;
        }
        VoidPortalPair pair = VoidPortalService.pairOf(player.getUUID());
        if (pair != null && !pair.matches(player.serverLevel())) {
            pair = null;
        }
        PacketDistributor.sendToPlayer(player, VoidPortalSyncPayload.of(pair));
    }

    /** 把相位状态发给该玩家（{@code active} 是服务端权威值）。 */
    public static void sendPhaseState(ServerPlayer player, boolean active) {
        if (player == null) {
            return;
        }
        PacketDistributor.sendToPlayer(player, new VoidPhaseStatePayload(active));
    }

    /**
     * 把该玩家此刻的侵蚀领域状态发给他本人；没有领域时发
     * {@link VoidErosionFieldStatePayload#cleared()}。
     *
     * <p><b>只发给所有者本人</b>：雾是私人视觉，别人不需要知道你的领域在哪。
     * {@code PacketDistributor.sendToPlayer} 天然限定单人。</p>
     *
     * <p>玩家已断开时 {@code PacketDistributor} 会安静丢弃，因此不需要额外判连接状态。</p>
     */
    public static void sendErosionFieldState(ServerPlayer player, VoidErosionPulse pulse) {
        if (player == null) {
            return;
        }
        PacketDistributor.sendToPlayer(player, VoidErosionFieldStatePayload.of(pulse));
    }
}
