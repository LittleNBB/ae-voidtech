package dev.voidcore.upgrade.net;

import org.jetbrains.annotations.Nullable;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.upgrade.queue.craft.CoreAccessService;

/**
 * 三个队列操作请求的<b>统一服务端处理</b>：加入 / 移除 / 移动。
 *
 * <h2>为什么三个包共用一个处理器（而包本身是分开的）</h2>
 * <p>包分开是为了让「字段是否与操作匹配」由类型系统保证
 * （详见设计文档 §4.1）。但服务端这边的<b>前置校验完全一样</b>：</p>
 * <ol>
 *   <li>必须是服务端（{@code IPayloadContext#player()} 是 {@code ServerPlayer}）；</li>
 *   <li>必须能解析到一个有权访问的核心（{@link CoreAccessService} 五重校验）；</li>
 *   <li>升级树必须可用（快照非空）；</li>
 *   <li>{@code expectedGeneration} 必须与当前快照一致。</li>
 * </ol>
 * <p>把这三段抄三遍，就是三份会各自漂移的校验 —— 而漂移的表现是
 * 「加入队列有权限检查、移动队列没有」这类安静的安全缺口。所以校验写一次。</p>
 *
 * <h2>绝不接受客户端坐标</h2>
 * <p>核心只能通过 {@link CoreAccessService} 的服务端会话绑定解析。
 * 接受客户端传坐标等于开放远程伪造：任何人都能操作任意位置的核心。</p>
 *
 * <h2>线程</h2>
 * <p>NeoForge 在 1.21 已把 {@code IPayloadContext#handle} 的默认执行器放到主线程，
 * 所以不需要再包 {@code context.enqueueWork(...)}（与 {@code UpgradeBuyRequestHandler}
 * 的既有纪律一致，那里也有同样一段说明）。</p>
 */
public final class QueueOpsHandler {

    private QueueOpsHandler() {
    }

    /**
     * 注册三个队列操作包。
     *
     * <p>由 {@code VoidCore} 在 {@code modEventBus} 上 {@code addListener}。
     * 项目里<b>没有</b>集中的 payload 注册表 —— 每个包族自己暴露本方法，
     * 不要另造一个注册中心。</p>
     */
    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        // 三个包各自的协议版本族。用同一个版本字符串是安全的：三者都是本次新增，
        // 任何一方变更都会独立升号（它们不共享线格式）。
        var add = event.registrar(QueueAddRequestPayload.PROTOCOL_VERSION)
                .optional();
        add.playToServer(QueueAddRequestPayload.TYPE,
                QueueAddRequestPayload.STREAM_CODEC, QueueOpsHandler::handleAdd);

        var remove = event.registrar(QueueRemoveRequestPayload.PROTOCOL_VERSION)
                .optional();
        remove.playToServer(QueueRemoveRequestPayload.TYPE,
                QueueRemoveRequestPayload.STREAM_CODEC, QueueOpsHandler::handleRemove);

        var cascade = event.registrar(QueueCascadeRemoveRequestPayload.PROTOCOL_VERSION).optional();
        cascade.playToServer(QueueCascadeRemoveRequestPayload.TYPE,
                QueueCascadeRemoveRequestPayload.STREAM_CODEC, QueueOpsHandler::handleCascadeRemove);

        var move = event.registrar(QueueMoveRequestPayload.PROTOCOL_VERSION)
                .optional();
        move.playToServer(QueueMoveRequestPayload.TYPE,
                QueueMoveRequestPayload.STREAM_CODEC, QueueOpsHandler::handleMove);

        var resume = event.registrar(QueueAutoResumeRequestPayload.PROTOCOL_VERSION)
                .optional();
        resume.playToServer(QueueAutoResumeRequestPayload.TYPE,
                QueueAutoResumeRequestPayload.STREAM_CODEC, QueueOpsHandler::handleAutoResume);
    }

    // =====================================================================================
    // 恢复自动研究
    // =====================================================================================

    /**
     * 处理「恢复自动研究」。
     *
     * <p><b>为什么这个入口必须存在</b>：命令 {@code /voidcore queue autoresume}
     * 需要 OP。若只提供命令，普通玩家在 GUI 里清空队列（→ 暂停）之后就<b>再也
     * 无法从 GUI 恢复</b> —— 那让「暂停」对非 OP 玩家变成单向门。</p>
     *
     * <p><b>安全约束</b>：能操作这个核心的人只有通过 {@link CoreAccessService}
     * 五重校验的玩家（他得真的开过那个终端、维度对得上、终端仍连着这个核心）。
     * 所以「恢复自动研究」的权限边界与「加一项进队列」相同 —— 不是新的攻击面。</p>
     *
     * <p><b>只恢复，不清任何东西</b>：不碰拒绝名单、不改队列、不重排
     * （用户裁决）。</p>
     */
    public static void handleAutoResume(QueueAutoResumeRequestPayload payload,
                                        IPayloadContext context) {
        Resolved resolved = resolve(context, payload.expectedGeneration(), payload.describe());
        if (resolved == null) {
            return;
        }
        boolean changed = resolved.core().resumeAutoResearch(resolved.player());
        if (changed) {
            sendMessage(resolved.player(), "voidcore.msg.queue.auto_resumed", "");
        } else {
            // 幂等：本来就在跑。要说清「本来就是运行中」，
            // 否则玩家会以为自己刚点的操作生效了。
            sendMessage(resolved.player(), "voidcore.msg.queue.auto_already_running", "");
        }
        // resumeAutoResearch 内部已经对当前玩家做过即时同步；
        // 这里不再重复调用 —— 重复发两次包只是浪费，且会让指纹记录出现两次写。
    }

    // =====================================================================================
    // 加入队列
    // =====================================================================================

    /**
     * 处理「加入队列」。
     *
     * <p><b>只入队，不扣材料</b>（用户裁决）：不调 {@code Payments}、不调 {@code tryUpgrade}。
     * 这是本方法与「立即购买」的本质区别。</p>
     */
    public static void handleAdd(QueueAddRequestPayload payload, IPayloadContext context) {
        Resolved resolved = resolve(context, payload.expectedGeneration(), payload.describe());
        if (resolved == null) {
            return;
        }
        String nodeId = payload.nodeId().getPath();

        // 节点必须在当前快照里 —— 拼错的 id 加进去会永远阻塞队列顶部，
        // 而玩家从面板看到的是一个他不认识的字符串。直接拒绝比让它留在队列里好。
        var node = resolved.snapshot().getNode(nodeId);
        if (node.isEmpty()) {
            sendMessage(resolved.player(), "voidcore.msg.queue.no_node", nodeId);
            return;
        }

        // 已购买的不入队：它本来就会被 planner 判成「出队」，
        // 加进去只会让它出现一帧又消失。
        if (resolved.core().isPurchasedForQueue(nodeId)) {
            sendMessage(resolved.player(), "voidcore.msg.queue.already_bought", nodeId);
            return;
        }

        // ownerAtEnqueue 必须记当前所有者（裁决）：
        // 传 null 会让 ownerChanged 立刻判「已变更」，这一项永远跑不起来。
        java.util.UUID owner = resolved.core().currentOwnerIdOrNullPublic();
        boolean added = resolved.core().upgradeQueueForDiagnostics()
                .addByPlayer(nodeId, resolved.player().getUUID(), owner);
        if (!added) {
            // 已在队列 / 正在取消 → 不重复加，但不是错误。
            sendMessage(resolved.player(), "voidcore.msg.queue.already_queued", nodeId);
            return;
        }
        resolved.core().markQueueChanged();
        // 队列变化必须立刻同步（否则玩家的操作看起来没生效）。
        resolved.core().syncQueueToPlayer(resolved.player());
        VoidCore.LOGGER.debug("[voidcore] 队列：{} 加入 {}",
                resolved.player().getGameProfile().getName(), nodeId);
    }

    // =====================================================================================
    // 移除
    // =====================================================================================

    /**
     * 处理「移出队列」。
     *
     * <p><b>复用共享业务逻辑</b>（用户裁决：命令和 GUI 共用，避免实现分叉）：
     * 真正的删除判定在 {@code PowerCoreBlockEntity#removeFromQueueByPlayer}，
     * 命令层调的也是它。两处各写一遍必然出现「命令会保护活动任务、GUI 不会」这种缺口。</p>
     */
    public static void handleCascadeRemove(QueueCascadeRemoveRequestPayload payload, IPayloadContext context) {
        Resolved resolved = resolve(context, payload.expectedGeneration(), payload.describe());
        if (resolved == null) {
            return;
        }
        var result = resolved.core().removeFromQueueCascadeByPlayer(
                payload.nodeId().toString(), resolved.player().getUUID());
        if (result.selectedNodeIds().isEmpty()) {
            sendMessage(resolved.player(), "voidcore.msg.upgrade.unavailable", "");
            return;
        }
        resolved.player().displayClientMessage(net.minecraft.network.chat.Component.translatable(
                "voidcore.msg.queue.cascade_removed", result.removed(), result.pending()), false);
        resolved.core().markQueueChanged();
        resolved.core().syncQueueToPlayer(resolved.player());
    }

    public static void handleRemove(QueueRemoveRequestPayload payload, IPayloadContext context) {
        Resolved resolved = resolve(context, payload.expectedGeneration(), payload.describe());
        if (resolved == null) {
            return;
        }
        String nodeId = payload.nodeId().getPath();

        var result = resolved.core().removeFromQueueByPlayer(nodeId, resolved.player().getUUID());
        switch (result) {
            case REMOVED -> sendMessage(resolved.player(), "voidcore.msg.queue.removed", nodeId);
            case MARKED_PENDING -> sendMessage(resolved.player(),
                    "voidcore.msg.queue.marked_pending", nodeId);
            case NOT_PRESENT -> sendMessage(resolved.player(),
                    "voidcore.msg.queue.not_present", nodeId);
        }
        resolved.core().markQueueChanged();
        resolved.core().syncQueueToPlayer(resolved.player());
    }

    // =====================================================================================
    // 移动
    // =====================================================================================

    /**
     * 处理「上移 / 下移」。
     *
     * <p><b>活动合成项允许移动、待移除项不允许</b>（用户裁决）：
     * 这两条判定都在 {@code UpgradeQueue#move} 里，本方法不重复判断。
     * 重复判断会让两处的规则迟早不一致。</p>
     */
    public static void handleMove(QueueMoveRequestPayload payload, IPayloadContext context) {
        Resolved resolved = resolve(context, payload.expectedGeneration(), payload.describe());
        if (resolved == null) {
            return;
        }
        String nodeId = payload.nodeId().getPath();

        boolean moved = resolved.core().upgradeQueueForDiagnostics()
                .move(nodeId, payload.delta());
        if (!moved) {
            // 三种原因：不存在 / 待移除 / 已到边界。对玩家而言都是「没动」，
            // 但提示要说清是哪种 —— 「没反应」是最让人困惑的反馈。
            sendMessage(resolved.player(), "voidcore.msg.queue.move_rejected", nodeId);
            return;
        }
        resolved.core().markQueueChanged();
        resolved.core().syncQueueToPlayer(resolved.player());
    }

    // =====================================================================================
    // 统一前置校验
    // =====================================================================================

    /** 校验通过后的上下文。 */
    private record Resolved(ServerPlayer player, PowerCoreBlockEntity core,
                            dev.voidcore.upgrade.UpgradeTreeSnapshot snapshot) {
    }

    /**
     * 四道前置校验。任何一道不过就回一条提示并返回 {@code null}。
     *
     * @param expectedGeneration 客户端声称看到的快照版本
     * @param what               日志里用的请求描述
     */
    @Nullable
    private static Resolved resolve(IPayloadContext context, int expectedGeneration, String what) {
        // ① 必须是服务端玩家。
        if (!(context.player() instanceof ServerPlayer player)) {
            VoidCore.LOGGER.warn("[voidcore] 队列操作包在非服务端被处理：{}", what);
            return null;
        }
        // ② 必须能解析到一个有权访问的核心。
        //
        // 终端菜单优先（玩家正开着界面时，它绑定的是**这次开窗**的那个终端 + 那台核心），
        // 其次退回 CoreAccessService 的会话绑定（命令路径：菜单通常已经关了）。
        // 菜单返回 null 时**不** fallback —— 那是「我这边现在没有可用核心」的结论，
        // 退回旧绑定就是把已断开的核心的数据继续操作。
        PowerCoreBlockEntity core;
        if (player.containerMenu instanceof dev.voidcore.menu.UpgradeTreeMenu treeMenu) {
            core = treeMenu.getCoreForPurchase();
            if (core == null) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("gui.voidcore.tree.no_core"),
                        false);
                return null;
            }
        } else {
            // ②' 非终端界面：走 CoreAccessService 五重校验（含维度与终端绑定）。
            CoreAccessService.Resolved target = CoreAccessService.get().resolve(player);
            if (target instanceof CoreAccessService.Failed failed) {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.literal(failed.reason()), false);
                return null;
            }
            core = ((CoreAccessService.Ok) target).core();
        }

        // ③ 升级树必须可用。fail-closed：没有权威数据就什么都不做。
        var snapshot = dev.voidcore.upgrade.server.ServerUpgradeAccess.snapshot();
        if (snapshot == null || !dev.voidcore.upgrade.server.ServerUpgradeAccess.isAvailable()) {
            VoidCore.LOGGER.warn("[voidcore] 队列操作被拒：服务端没有可用的升级树快照（{}）", what);
            sendMessage(player, "voidcore.msg.upgrade.unavailable", "");
            return null;
        }

        // ④ 版本必须一致。客户端拿过期数据发的请求应当被明确拒绝，
        //    而不是按新数据执行 —— 后者可能把一个已经不存在的节点加进队列。
        if (expectedGeneration != snapshot.generation()) {
            VoidCore.LOGGER.info("[voidcore] 队列操作被拒：快照版本不符（客户端 {}，服务端 {}，{}）",
                    expectedGeneration, snapshot.generation(), what);
            sendMessage(player, "voidcore.msg.upgrade.stale", "");
            return null;
        }
        return new Resolved(player, core, snapshot);
    }

    /** 发一条可翻译的提示（PLAN §9 红线：不发裸字符串）。 */
    private static void sendMessage(ServerPlayer player, String key, String arg) {
        if (player == null) {
            return;
        }
        var component = arg == null || arg.isEmpty()
                ? net.minecraft.network.chat.Component.translatable(key)
                : net.minecraft.network.chat.Component.translatable(key, arg);
        player.displayClientMessage(component, false);
    }
}
