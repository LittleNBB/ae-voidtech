package dev.voidcore.command;

import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.upgrade.queue.craft.CoreAccessService;
import dev.voidcore.upgrade.queue.craft.CoreBinding;
import dev.voidcore.upgrade.queue.craft.CraftTicket;
import dev.voidcore.upgrade.queue.craft.CraftTicketState;
import dev.voidcore.upgrade.queue.craft.RetryResult;
import org.jetbrains.annotations.Nullable;

/**
 * 自动升级队列的管理命令。
 *
 * <h2>三个命令，三种性质</h2>
 * <table border="1">
 *   <caption>命令 × 性质</caption>
 *   <tr><th>命令</th><th>性质</th><th>能否改变状态</th></tr>
 *   <tr><td>{@code queue inspect}</td><td>只读诊断</td><td>否</td></tr>
 *   <tr><td>{@code queue retry-recovery}</td><td>重新探测已有 link</td><td>仅把已终局的单推进到底</td></tr>
 *   <tr><td>{@code queue acknowledge-orphan}</td><td><b>高风险人工放弃</b></td><td>是（移除孤儿单）</td></tr>
 * </table>
 *
 * <h2>权限：三个命令统一 OP-only（{@code hasPermission(2)}）</h2>
 * <p><b>这是管理命令的权限，不是未来普通玩家使用自动升级队列的最终权限设计。</b>
 * 门禁开启前必须重新评估生产环境的权限模型 —— 那条注释写在
 * {@link #requireOperator} 上，别让后来人以为这就是最终答案。</p>
 *
 * <p>控制台（非玩家）一律拒绝：核心定位依赖玩家的会话绑定，
 * 控制台没有绑定记录。而不是「允许传坐标」——那等于让任意坐标可被操作。</p>
 *
 * <h2>为什么核心解析不复用购买处理器的逻辑</h2>
 * <p>按裁决：{@code UpgradeBuyRequestHandler.resolveCore} 依赖
 * {@code player.containerMenu}，命令执行时菜单通常是关着的。
 * 本类走 {@link CoreAccessService}（独立的服务端会话绑定），
 * 且<b>不</b>为此重构购买路径。</p>
 */
public final class VoidCoreCommands {

    private VoidCoreCommands() {
    }

    /**
     * 注册入口。由 {@code VoidCore} 挂在 {@code NeoForge.EVENT_BUS} 上：
     * {@code addListener(VoidCoreCommands::register)}。
     *
     * <p>事件是 {@code net.neoforged.neoforge.event.RegisterCommandsEvent}，
     * 在 {@code ReloadableServerResources} 重建时触发（已核验其 javadoc）。</p>
     */
    public static void register(
            net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

        dispatcher.register(Commands.literal("voidcore")
                .then(Commands.literal("queue")
                        .then(Commands.literal("inspect")
                                .requires(VoidCoreCommands::requireOperator)
                                .executes(VoidCoreCommands::inspect))
                        // ---- 玩家修改队列（2026-12-02 裁决：系统自己执行，但玩家可以改）----
                        //
                        // 为什么要这三条命令：自动研究会把可买的节点自动排进队列，
                        // 若玩家不能干预，就变成了「系统替我决定买什么顺序」。
                        // 三条命令对应三种干预：
                        //   add    —— 抢先做某个节点（插到队首）
                        //   remove —— 不想要这一项
                        //   clear  —— 全部重来
                        .then(Commands.literal("add")
                                .requires(VoidCoreCommands::requireOperator)
                                .then(Commands.argument("nodeId",
                                                StringArgumentType.word())
                                        .executes(VoidCoreCommands::addToQueue)))
                        .then(Commands.literal("remove")
                                .requires(VoidCoreCommands::requireOperator)
                                .then(Commands.argument("nodeId",
                                                StringArgumentType.word())
                                        .executes(VoidCoreCommands::removeFromQueue)
                                        .then(Commands.literal("cascade")
                                                .executes(VoidCoreCommands::removeFromQueueCascade))))
                        .then(Commands.literal("clear")
                                .requires(VoidCoreCommands::requireOperator)
                                .executes(VoidCoreCommands::clearQueue))
                        // ---- 自动研究开关（裁决 2026-12-04）----
                        //
                        // 与 clear 配对：clear 会暂停，autoresume 才会恢复。
                        // 恢复必须是**显式操作**，而不是「等一段时间自动恢复」——
                        // 后者不可预测：玩家不知道要等多久，也不知道为什么队列又满了。
                        .then(Commands.literal("autoresume")
                                .requires(VoidCoreCommands::requireOperator)
                                .executes(VoidCoreCommands::autoResume))
                        .then(Commands.literal("autopause")
                                .requires(VoidCoreCommands::requireOperator)
                                .executes(VoidCoreCommands::autoPause))
                        .then(Commands.literal("retry-recovery")
                                .requires(VoidCoreCommands::requireOperator)
                                .executes(VoidCoreCommands::retryRecovery))
                        .then(Commands.literal("acknowledge-orphan")
                                .requires(VoidCoreCommands::requireOperator)
                                // craftId 是必填参数；confirm 是**独立的第二段字面量**，
                                // 而不是一个可选开关 —— 少打一个词就执行不了，
                                // 这是「一次误触不能永久解除隔离」的实现。
                                .then(Commands.argument("craftId",
                                                StringArgumentType.word())
                                        .then(Commands.literal("confirm")
                                                .executes(VoidCoreCommands::acknowledgeOrphan))))));
    }

    // ---------------------------------------------------------------------------------------
    // 权限
    // ---------------------------------------------------------------------------------------

    /**
     * 三命令统一的权限闸门：必须是玩家且 OP 等级 ≥ 2。
     *
     * <p><b>⚠ 边界声明</b>：OP-only 是<b>管理命令</b>的阶段性权限，<b>不是</b>
     * 未来普通玩家使用自动升级队列的最终权限设计。打开合成提交门禁之前，
     * 必须重新评估生产环境的权限模型（届时可能引入核心所有权或团队权限）。
     * 看到这段注释的人请不要把它当成最终答案。</p>
     *
     * <p>用 {@code requires} 而不是在 {@code executes} 里判：前者会让无权限的玩家
     * 在 Brigadier 层就看不到这个子命令（连补全都不出现），后者会先展示再拒绝 ——
     * 对管理命令来说前者更合适。</p>
     */
    private static boolean requireOperator(CommandSourceStack source) {
        return source.hasPermission(Commands.LEVEL_GAMEMASTERS);
    }

    /**
     * 解析玩家 + 核心。失败时已经把原因发给玩家，返回 {@code null}。
     *
     * <p>把所有拒绝路径收敛到一处：三个命令都需要它，各写一遍会让
     * 「某个命令忘了校验所有权」这种漏洞只在一条路径上出现。</p>
     */
    private static PowerCoreBlockEntity resolveCoreOrComplain(CommandSourceStack source,
                                                              ServerPlayer player) {
        CoreAccessService.Resolved resolved = CoreAccessService.get().resolve(player);
        if (resolved instanceof CoreAccessService.Failed failed) {
            source.sendFailure(Component.literal(failed.reason()));
            return null;
        }
        return ((CoreAccessService.Ok) resolved).core();
    }

    // ---------------------------------------------------------------------------------------
    // /voidcore queue add|remove|clear —— 玩家修改队列
    // ---------------------------------------------------------------------------------------

    /**
     * 把某个节点加到队列**末尾**。
     *
     * <h2>为什么是末尾而不是队首</h2>
     * <p>队列顺序就是玩家意图顺序（AD-15 §2.2）。自动研究会不断往末尾追加，
     * 玩家手动 add 时如果插到最前面，会让他下一次自动补入的项全都往后挤 ——
     * 那看起来像「系统在跟我抢顺序」。追加到末尾的语义是：
     * <b>「这一项我排在最后」</b>，与自动补入完全一致，不会互相干扰。</p>
     *
     * <h2>为什么不做「能不能买」的校验</h2>
     * <p>队列的设计是「阻塞项保留在原位并通知玩家」（您第三节的裁决）。
     * 若在入队时就拒绝「前置没满足」的节点，玩家就没法预排一个远期目标 ——
     * 而那正是自动升级队列存在的意义。所以这里<b>只校验节点存在</b>，
     * 前置/材料的问题留给 {@code QueuePlanner} 在每轮求值时说明。</p>
     */
    private static int addToQueue(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }

        String nodeId = StringArgumentType.getString(ctx, "nodeId");
        // 只校验「这个节点在树里存在」：拼错的 id 加进去会永远阻塞队列顶部，
        // 而玩家从 inspect 里看到的是一个他不认识的字符串 —— 那比直接拒绝更难排查。
        var snapshot = dev.voidcore.upgrade.UpgradeTreeHolder.current();
        if (snapshot == null || snapshot.getNode(nodeId).isEmpty()) {
            source.sendFailure(Component.literal("升级树里没有这个节点：" + nodeId));
            return 0;
        }

        boolean added = core.upgradeQueueForDiagnostics().addByPlayer(
                nodeId, player.getUUID(), player.getUUID());
        if (!added) {
            line(source, "该节点已在队列里，未重复添加：" + nodeId, ChatFormatting.YELLOW);
            return 1;
        }
        core.markQueueChanged();
        line(source, "已加入队列（排在第 "
                + core.upgradeQueueForDiagnostics().size() + " 位）：" + nodeId,
                ChatFormatting.GREEN);
        return 1;
    }

    /**
     * 从队列里移除某个节点。
     *
     * <h2>为什么这里不调 {@code markPendingRemoval}</h2>
     * <p>{@code UpgradeQueue} 提供了两阶段移除（标记 → 确认），那是给
     * 「正在执行中的项」用的：它要等当前动作收尾才能真删。
     * 而这个命令是玩家的**直接意图**，且队列执行器尚未接通 ——
     * 此时没有「正在执行」可言，直接删是准确的。</p>
     *
     * <p><b>⚠ 等队列执行器接通后，这里要改成「若该项正在执行则转标记」</b>，
     * 否则玩家能在合成进行到一半时把项删掉，让在途的材料失去归属。</p>
     */
    private static int removeFromQueueCascade(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)
                || !(source.getEntity() instanceof ServerPlayer player)) {
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }
        if (!dev.voidcore.upgrade.server.ServerUpgradeAccess.isAvailable()) {
            source.sendFailure(Component.translatable("voidcore.msg.upgrade.unavailable"));
            return 0;
        }
        var result = core.removeFromQueueCascadeByPlayer(
                StringArgumentType.getString(ctx, "nodeId"), player.getUUID());
        if (result.selectedNodeIds().isEmpty()) {
            source.sendFailure(Component.translatable("voidcore.msg.upgrade.unavailable"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("voidcore.msg.queue.cascade_removed",
                result.removed(), result.pending()), false);
        core.markQueueChanged();
        core.syncQueueToPlayer(player);
        return 1;
    }

    private static int removeFromQueue(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }

        String nodeId = StringArgumentType.getString(ctx, "nodeId");

        // ---- 共用业务逻辑（裁决：命令和 GUI 不得实现分叉）----
        //
        // 活动任务保护、拒绝名单、两段式待移除，全部在
        // PowerCoreBlockEntity#removeFromQueueByPlayer 里，网络包调的是同一个方法。
        // 这里只负责把三种结果翻成玩家能看懂的话。
        var result = core.removeFromQueueByPlayer(nodeId, player.getUUID());
        core.markQueueChanged();
        switch (result) {
            case MARKED_PENDING -> {
                var active = core.craftTicketsForDiagnostics().activeTicketFor(nodeId);
                line(source, "该节点正在合成中（状态="
                        + (active == null ? "?" : active.state())
                        + (active != null && active.cancelRequested() ? "，已请求取消" : "")
                        + "），已标记为「待移除」。", ChatFormatting.YELLOW);
                line(source, "队列项会保留到 AE2 给出权威结论；在此之前请勿重复提交。"
                        + "查看进度：/voidcore queue inspect", ChatFormatting.GRAY);
            }
            case REMOVED -> line(source, "已从队列移除，且自动研究不会再加回来：" + nodeId,
                    ChatFormatting.GREEN);
            case NOT_PRESENT -> line(source, "队列里本没有这一项，但已记为「不要」——"
                    + "自动研究不会再把它加回来：" + nodeId, ChatFormatting.YELLOW);
        }
        return 1;
    }

    /**
     * 清空队列，<b>同时暂停自动研究</b>（裁决 2026-12-04）。
     *
     * <h2>为什么必须暂停</h2>
     * <p>不暂停的话：玩家清空 → 20 tick 后自动研究重新扫描 → 队列被原样填满。
     * 玩家的操作在 1 秒后被完全撤销，而他没有任何办法阻止。
     * 那让「清空」这个命令变成了纯粹的心理安慰。</p>
     *
     * <h2>为什么<b>不</b>把节点写进拒绝名单</h2>
     * <p>那是「拒绝某个具体节点」的语义（粒度=单项）。清空是「这一批都不要了，别再自动加」
     * （粒度=整队）。混用会让恢复变成不可能：玩家得逐个知道哪些节点被写进去了，
     * 而那是他从未见过的内部数据。</p>
     *
     * <p><b>不碰合成单</b>：队列项与合成单是两回事 —— 前者是「玩家想要什么」，
     * 后者是「已经向 AE2 发出去的任务」。清队列不该顺手取消在途合成，
     * 那会让材料凭空消失（AE2 那边的任务还在跑）。</p>
     */
    private static int clearQueue(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }

        // clearByPlayer 而不是 clear：前者才表达「玩家主动清空」这个意图。
        // clear() 会被「核心被拆/队列重置」这类非玩家路径调用，那时顺手暂停是错的。
        int before = core.upgradeQueueForDiagnostics().clearByPlayer();
        core.markQueueChanged();
        line(source, "已清空队列（移除 " + before + " 项）。注意：不会取消已发出的合成任务。",
                ChatFormatting.GREEN);
        line(source, "自动研究已暂停 —— 队列不会在 1 秒后被重新填满。"
                + "恢复：/voidcore queue autoresume", ChatFormatting.YELLOW);
        return 1;
    }

    /** 恢复自动研究（与 {@link #clearQueue} 配对）。 */
    private static int autoResume(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }
        // 复用与 GUI 完全相同的业务方法（裁决：不复制暂停状态修改代码）。
        // 它内部已经做了标脏与即时同步，这里不重复。
        boolean changed = core.resumeAutoResearch(player);
        if (!changed) {
            line(source, "自动研究本来就是运行的。", ChatFormatting.GRAY);
            return 1;
        }
        line(source, "自动研究已恢复。下一轮心跳（约 1 秒内）会重新扫描候选。",
                ChatFormatting.GREEN);
        return 1;
    }

    /** 暂停自动研究（不要求先清空 —— 玩家可能只想让它安静一会儿）。 */
    private static int autoPause(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }
        boolean changed = core.upgradeQueueForDiagnostics().setAutoResearchPaused(true);
        if (!changed) {
            line(source, "自动研究本来就是暂停的。", ChatFormatting.GRAY);
            return 1;
        }
        core.markQueueChanged();
        line(source, "自动研究已暂停。队列不会自动填充；手动 /voidcore queue add 仍然有效。",
                ChatFormatting.YELLOW);
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // /voidcore queue inspect  —— 只读
    // ---------------------------------------------------------------------------------------
    /**
     * 输出队列、活动任务、link 状态、暂停原因、孤儿诊断条件与恢复状态。
     *
     * <p><b>只读</b>：不调 {@code retryRecovery}、不调 {@code diagnoseOrphans}、
     * 不做任何 set。它连「顺手修一下」都不做 —— 诊断命令一旦有副作用，
     * 玩家就无法用它安全地观察现场。</p>
     */
    private static int inspect(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        // requires 已经挡过非 OP，这里兜一层：brigadier 的 requires 只在解析期生效，
        // 若有别的入口直接调用 executes 就不会经过它。
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行：核心定位依赖玩家的会话绑定，控制台没有绑定记录。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }

        CoreBinding view = viewBinding(player);
        line(source, "==== 自动升级队列诊断 ====", ChatFormatting.GOLD);
        line(source, "核心：" + (view == null ? "?" : view.corePosText())
                + "（维度 " + (view == null ? "?" : view.coreDim()) + "）", ChatFormatting.GRAY);
        line(source, "网格：" + (core.isOnline() ? "在线" : "离线"), ChatFormatting.GRAY);

        // ---- 队列项（含每项的当前判定）----
        //
        // 【为什么要显示判定，而不是只列 nodeId】
        // 在队列能真正执行之前，这一栏只列名字就够了（系统本来也不动）。
        // 现在会自动购买，于是「为什么这一项没被买」变成玩家最关心的问题 ——
        // 而答案只存在于 QueuePlanner 每轮的求值结果里。只显示名字等于让玩家
        // 面对一列不动的条目去猜：是缺材料？缺前置？还是所有者变了？
        //
        // 求值本身是只读的（QueueContext 的实现契约明令无副作用），
        // 所以在这里跑一轮 plan 不违反「inspect 必须只读」这条纪律。
        // 唯一的代价是它要查一次库存 —— 对一条手动命令完全可以接受。
        var entries = core.upgradeQueueForDiagnostics().entries();
        var plan = planForDiagnostics(core, entries);
        // 暂停状态必须显示：否则玩家看到「队列不加东西」却不知道原因 ——
        // 而那是他自己执行 clear 造成的，命令输出里已经提过一次，
        // 但几天后再看 inspect 时那条提示早被刷走了。
        boolean autoPaused = core.upgradeQueueForDiagnostics().isAutoResearchPaused();
        line(source, "队列（" + entries.size() + " 项）"
                + (autoPaused ? "  ⏸ 自动研究已暂停" : ""),
                autoPaused ? ChatFormatting.YELLOW : ChatFormatting.YELLOW);
        if (entries.isEmpty()) {
            line(source, "  （空）", ChatFormatting.DARK_GRAY);
        } else {
            for (var entry : entries) {
                line(source, "  #" + entry.sequence() + " " + entry.nodeId(),
                        ChatFormatting.WHITE);
                // 判定：状态 + 结构化原因。plan 拿不到时（快照缺失等）如实说明，
                // 而不是假装「没有原因」—— 那会让玩家以为这一项其实没问题。
                line(source, "      " + describeOutcome(plan, entry.nodeId()), ChatFormatting.GRAY);
            }
            // 本轮动作：这是「系统下一步要做什么」的直接答案。
            // 没有它，玩家只能从每项状态倒推，而倒推经常推出错误结论
            //（例如所有项都 BLOCKED_MATERIALS，但动作其实是 Remove）。
            line(source, "本轮动作：" + describeAction(plan), ChatFormatting.AQUA);
        }

        // ---- 活动任务 + link 状态 ----
        CraftTicket active = core.craftTicketsForDiagnostics().activeTicket();
        line(source, "活动合成单：", ChatFormatting.YELLOW);
        if (active == null) {
            line(source, "  （无）", ChatFormatting.DARK_GRAY);
        } else {
            line(source, "  craftId=" + active.craftId(), ChatFormatting.WHITE);
            line(source, "  nodeId=" + active.nodeId() + "  物品=" + active.amount()
                    + "x " + active.itemId(), ChatFormatting.WHITE);
            line(source, "  状态=" + active.state()
                    + (active.cancelRequested() ? "（已请求取消）" : ""), ChatFormatting.WHITE);

            // 【D18】UNKNOWN 单现在要「连续观测满 N 次」才转孤儿（默认 20 次，约 20 秒）。
            // 不显示进度的话，玩家在这 20 秒里只能看到「状态=UNKNOWN」，
            // 会以为系统卡住了 —— 而他手上正好有一条「acknowledge-orphan」命令，
            // 很容易在还没等够的时候乱用。所以必须把「等了多久」明确打出来。
            if (active.state() == dev.voidcore.upgrade.queue.craft.CraftTicketState.UNKNOWN) {
                int probes = core.craftTicketsForDiagnostics().probesOf(active.craftId());
                int required = core.craftTicketsForDiagnostics().requiredProbes();
                line(source, "  判定进度=" + probes + " / " + required + " 次"
                                + "（每次约 1 秒；满后自动标为待处理）",
                        probes >= required ? ChatFormatting.RED : ChatFormatting.DARK_AQUA);
            }
            // link 的只读探测：只调 getter，不触发任何 AE2 状态变更。
            core.describeEmptyLinkState(active.craftId(), (k, v) ->
                    line(source, "  link." + k + "=" + v, ChatFormatting.DARK_AQUA));
        }

        // ---- 提交门禁（必须让人看见它为什么关着） ----
        //
        // 阶段 3 起这不是一个常量，而是三条真实条件（无活动单 / 缓冲区为空 / 恢复已完成）。
        // 只显示「关闭」会让玩家去猜，所以把具体原因一并打出来 ——
        // 三者的修复动作完全不同（等回调 / 等缓冲区转存 / 等网格恢复）。
        boolean gateOpen = core.isSubmitGateOpen();
        line(source, "合成提交门禁：" + core.submitGateStatus(),
                gateOpen ? ChatFormatting.GREEN : ChatFormatting.YELLOW);

        // ---- 进行中的合成计算（阶段 3） ----
        //
        // 与「活动合成单」并列显示：两者的区别是「AE2 那边有没有单」。
        // 玩家最常问的「为什么面板没动静」有两半原因（计算中 / 提交被拒），
        // 只显示一半就会让人去查另一件不存在的事。
        var pendingCalc = core.craftingRequesterForQueue().pendingCalculationInfo();
        line(source, "进行中的合成计算："
                        + (pendingCalc == null ? "（无）" : pendingCalc.describe()),
                pendingCalc == null ? ChatFormatting.DARK_GRAY : ChatFormatting.AQUA);
        var throttle = core.craftingRequesterForQueue().retryThrottle();
        if (throttle.size() > 0) {
            long nowTick = core.getLevel() == null ? 0L : core.getLevel().getGameTime();
            line(source, "重试退避：" + throttle.describe(nowTick), ChatFormatting.GRAY);
        }

        // ---- 恢复与孤儿诊断条件 ----
        boolean recoveryDone = core.craftTicketsForDiagnostics().isRecoveryCompleted();
        line(source, "本轮生命周期恢复已完成：" + (recoveryDone ? "是" : "否"),
                recoveryDone ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        line(source, "孤儿诊断三前提：网格" + (core.isOnline() ? "✓" : "✗")
                        + " / 服务注册" + (core.isCraftingServiceRegistered() ? "✓" : "✗")
                        + " / 恢复完成" + (recoveryDone ? "✓" : "✗"),
                ChatFormatting.GRAY);
        line(source, "缓冲区：" + core.ingestBufferForDiagnostics().describe(), ChatFormatting.GRAY);
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // /voidcore queue inspect 的辅助：把一轮结论翻译成一句人能读的话
    // ---------------------------------------------------------------------------------------

    /**
     * 为诊断跑一轮 {@link dev.voidcore.upgrade.queue.QueuePlanner#plan}。
     *
     * <p><b>为什么用与 tick 完全相同的构造方式</b>：诊断的价值在于「我看到的就是系统正在看的」。
     * 若这里另拼一个简化上下文（例如只查库存、不看所有者），显示出来的原因就会与
     * 实际执行时不同 —— 那比不显示更糟：玩家会照着错误的提示去修东西。</p>
     *
     * <p>因此本方法复用核心上的公开入口（{@code CoreQueueContext} + 相同的等级表转换），
     * 只有一处简化：<b>支付主体取所有者在线玩家</b>，与 tick 一致。</p>
     *
     * @return 本轮结论；跑不起来（核心读不到）时返回 {@code null}
     */
    @Nullable
    private static dev.voidcore.upgrade.queue.QueuePlanner.Plan planForDiagnostics(
            PowerCoreBlockEntity core, java.util.List<dev.voidcore.upgrade.queue.QueueEntry> entries) {
        if (entries.isEmpty()) {
            return null;
        }
        try {
            return core.planQueueForDiagnostics();
        } catch (RuntimeException e) {
            // 诊断命令绝不该因为一次求值异常而整个失败 —— 它恰恰是排查异常用的。
            VoidCore.LOGGER.warn("[voidcore] 队列诊断求值失败", e);
            return null;
        }
    }

    /** 某项的判定：状态 + 结构化原因。 */
    private static String describeOutcome(@Nullable dev.voidcore.upgrade.queue.QueuePlanner.Plan plan,
                                          String nodeId) {
        if (plan == null) {
            return "判定：<不可求值>";
        }
        for (var outcome : plan.outcomes()) {
            if (outcome.nodeId().equals(nodeId)) {
                String status = outcome.status().name();
                String reason = outcome.reason() == null
                        ? "（无阻塞原因）" : describeReason(outcome.reason());
                return "判定：" + status + " —— " + reason;
            }
        }
        // outcomes 与 entries 同序同长，走到这里说明两者不一致（理论上不可达）。
        return "判定：<缺失>";
    }

    /**
     * 把结构化阻塞原因翻成一句可操作的话。
     *
     * <p><b>每条都要说「玩家该做什么」</b>，而不只是描述症状。这与
     * {@code rejectUpgrade} 的分档原则一致：不同的原因对应不同的下一步，
     * 合成一句话等于把「该怎么办」藏起来。</p>
     */
    private static String describeReason(dev.voidcore.upgrade.queue.QueueBlockReason reason) {
        return switch (reason) {
            case dev.voidcore.upgrade.queue.QueueBlockReason.MissingMaterials m ->
                    "缺材料 " + describeGaps(m.gaps());
            case dev.voidcore.upgrade.queue.QueueBlockReason.StructureNotFormed s ->
                    dev.voidcore.upgrade.net.QueueWireMapper.describeReason(s) + "，缺材料 " + describeGaps(s.gaps());
            case dev.voidcore.upgrade.queue.QueueBlockReason.MissingRecipe r ->
                    "缺 " + r.itemId() + " 且造不出来（去装样板 / 改路线）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.InvalidNode n ->
                    "节点 " + n.nodeId() + " 在数据包里不存在（数据包换了版本？）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.QuarantinedNode n ->
                    "节点 " + n.nodeId() + " 被隔离（去修它的错误前置）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.DisabledNode n ->
                    "节点 " + n.nodeId() + " 被禁用（数据包里 enabled=false）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.WaitingPrerequisite p ->
                    "等前置 " + p.nodeId() + "（买下它就能推进）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.ActualContactTooLow c ->
                    "节点 " + c.nodeId() + " 需要实际联系度达到 100% 才能进入时代三";
            case dev.voidcore.upgrade.queue.QueueBlockReason.MissingMatterPort m ->
                    "节点 " + m.nodeId() + " 缺物质转化端口"
                            + "（在物质转化环的衬板位安装端口后再研究）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.UnreachableNotCondition n ->
                    "被排除条件挡住（永久，不能靠等待解决）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.OwnerChanged o ->
                    "核心所有者已变更（入队时的所有者不是现在的）";
            case dev.voidcore.upgrade.queue.QueueBlockReason.GlobalPause p ->
                    "整队暂停：" + describePause(p.cause());
        };
    }

    /** 缺口清单：最多列 3 项，剩下的用「等 N 项」收尾。 */
    private static String describeGaps(java.util.List<dev.voidcore.upgrade.queue.ItemRequirement> gaps) {
        if (gaps == null || gaps.isEmpty()) {
            // 状态说「材料不足」却拿不到缺口，是上下文实现与 canAffordNow 自相矛盾。
            return "（缺口清单为空 —— 上下文实现可能有问题）";
        }
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        for (var gap : gaps) {
            if (shown >= 3) {
                sb.append(" 等 ").append(gaps.size()).append(" 项");
                break;
            }
            if (shown > 0) {
                sb.append("，");
            }
            sb.append(gap.describe());
            shown++;
        }
        return sb.toString();
    }

    /** 暂停原因：三种的含义与「玩家该做什么」完全不同，不能合成一句。 */
    private static String describePause(dev.voidcore.upgrade.queue.PauseCause cause) {
        return switch (cause) {
            case NONE -> "无";
            case NETWORK_DOWN -> "ME 网络断开或所有者不在线（去接线 / 把所有者叫上线）";
            case SNAPSHOT_NOT_READY -> "升级树快照还没就绪（等一两秒或检查数据包）";
            case STRUCTURE_NOT_FORMED -> "多方块结构未成形（兼容暂停原因，当前缺料路径逐项等待中央球体）";
        };
    }

    /** 本轮动作：系统下一步要做什么。 */
    private static String describeAction(@Nullable dev.voidcore.upgrade.queue.QueuePlanner.Plan plan) {
        if (plan == null) {
            return "<不可求值>";
        }
        return switch (plan.action()) {
            case dev.voidcore.upgrade.queue.QueueAction.Execute e -> "购买 " + e.nodeId();
            case dev.voidcore.upgrade.queue.QueueAction.Craft c ->
                    // 阶段 3：Craft 是真发起（异步计算 → 复核 → 提交）。
                    // 说「发起」而不是「已提交」：两者之间隔着一次后台计算与十几条复核，
                    // 说成已提交会让玩家在计算被作废时以为系统吞了他的材料。
                    "为 " + c.nodeId() + " 发起合成 " + c.gap().describe()
                            + "（后台计算中，完成后复核再提交）";
            case dev.voidcore.upgrade.queue.QueueAction.Remove r -> "出队（已购买）" + r.nodeIds();
            case dev.voidcore.upgrade.queue.QueueAction.Wait w -> "等待（没有可执行的动作）";
            case dev.voidcore.upgrade.queue.QueueAction.Paused p ->
                    "整队暂停：" + describePause(p.cause());
        };
    }

    // ---------------------------------------------------------------------------------------
    // /voidcore queue retry-recovery  —— 探测
    // ---------------------------------------------------------------------------------------

    /**
     * 重新探测内存中已有 link 的状态。
     *
     * <p><b>它不是「把任务救回来」。</b>help 文案与输出都必须如实说明这一点
     * （见 {@code CoreCraftingRequester#retryRecovery} 的能力边界）。</p>
     */
    private static int retryRecovery(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行：核心定位依赖玩家的会话绑定，控制台没有绑定记录。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }

        RetryResult result = core.retryCraftRecovery();
        switch (result) {
            case RetryResult.NotReady n -> {
                source.sendFailure(Component.literal("无法探测：" + n.reason()));
                return 0;
            }
            case RetryResult.NothingToDo ignored -> {
                line(source, "没有可探测的合成单。", ChatFormatting.GRAY);
                return 1;
            }
            case RetryResult.Probed p -> {
                // 措辞刻意区分「观察」与「推进」：本命令只读，
                // 看到终局也不会改状态、不会释放活动槽（见 RetryResult.Probed 的说明）。
                line(source, "观测完成：共 " + p.total() + " 条", ChatFormatting.GOLD);
                line(source, "  观察到终局 " + p.observedTerminal()
                        + "（仅报告，状态仍等 AE2 权威回调落实）", ChatFormatting.GREEN);
                line(source, "  仍无结论 " + p.stillUnknown(), ChatFormatting.YELLOW);
                // 「没有恢复数据」必须与「探测后仍未知」分开显示（裁决明确要求）。
                if (p.noLinkData() > 0) {
                    line(source, "  无 link 数据（无法探测，只能等重启后从存档恢复）："
                            + p.noLinkData(), ChatFormatting.RED);
                }
                if (p.noLinkData() == p.total()) {
                    line(source, "提示：本次没有可探测的对象。"
                            + "retry-recovery 只检查内存中已有的 CraftingLink，"
                            + "不会重建或重挂缺失的 link。", ChatFormatting.DARK_GRAY);
                }
                if (p.observedAnyTerminal()) {
                    line(source, "说明：观察到终局不等于已释放活动槽。"
                            + "本命令不会 retire、不会摘 link —— "
                            + "若 AE2 后续仍要投料或收尾，那些 link 必须保持可接收。",
                            ChatFormatting.DARK_GRAY);
                }
                return 1;
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // /voidcore queue acknowledge-orphan <craftId> confirm  —— 高风险
    // ---------------------------------------------------------------------------------------

    /**
     * 人工放弃一张孤儿单。
     *
     * <h2>它不是「取消」，是「我方不再跟踪」</h2>
     * <p>{@code acknowledgeOrphan} 把单从登记表<b>移除</b>，返回的原始单状态仍是 ORPHANED ——
     * 刻意不改写成 CANCELED，因为那会让日志看起来像 AE2 确认取消了，是伪造事实。</p>
     *
     * <h2>九条约束（按裁决，逐条在此落实）</h2>
     * <ol>
     *   <li>只作用于 ORPHANED —— 服务端重新读，不信客户端；</li>
     *   <li>不看客户端传入的状态 —— 命令只传 craftId；</li>
     *   <li>OP 权限 + 核心绑定校验 —— 由 {@code requireOperator} 与 resolve 完成；</li>
     *   <li>要求 {@code confirm} 字面量 —— brigadier 层保证；</li>
     *   <li>审计日志 —— 见下方的 LOGGER.error；</li>
     *   <li>不绕过三前提 —— 本命令<b>不调用</b> diagnoseOrphans；</li>
     *   <li>不作用于其它状态 —— 逐条判；</li>
     *   <li>不伪装成 AE2 取消 —— 复用 acknowledgeOrphan 的原语义；</li>
     *   <li>不走普通队列删除 —— 不动 UpgradeQueue。</li>
     * </ol>
     */
    private static int acknowledgeOrphan(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!source.hasPermission(Commands.LEVEL_GAMEMASTERS)) {
            source.sendFailure(Component.literal("该命令只能由 OP 玩家执行。"));
            return 0;
        }
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("该命令必须由玩家执行：核心定位依赖玩家的会话绑定，控制台没有绑定记录。"));
            return 0;
        }
        PowerCoreBlockEntity core = resolveCoreOrComplain(source, player);
        if (core == null) {
            return 0;
        }

        String raw = StringArgumentType.getString(ctx, "craftId");
        UUID craftId;
        try {
            craftId = UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal("craftId 不是合法的 UUID：" + raw));
            return 0;
        }

        // 服务端重新读取当前状态 —— 绝不使用客户端传入的任何状态信息。
        CraftTicket current = core.craftTicketsForDiagnostics().allTickets().stream()
                .filter(t -> t.craftId().equals(craftId))
                .findFirst().orElse(null);
        if (current == null) {
            source.sendFailure(Component.literal("没有这个合成单：" + craftId));
            audit(player, core, craftId, "拒绝：任务不存在");
            return 0;
        }
        if (current.state() != CraftTicketState.ORPHANED) {
            source.sendFailure(Component.literal(
                    "拒绝：该任务当前状态是 " + current.state() + "，只有 ORPHANED 可以人工放弃。"
                            + "（UNKNOWN 请等待诊断或重启恢复；CRAFTING / CANCEL_REQUESTED 请先取消。）"));
            audit(player, core, craftId, "拒绝：状态为 " + current.state());
            return 0;
        }

        CraftTicket removed = core.acknowledgeCraftOrphan(craftId);
        if (removed == null) {
            // 理论上不该发生（上面刚校验过），但状态可能在两次调用之间变了。
            source.sendFailure(Component.literal("拒绝：状态已变化，请重新执行 inspect 查看。"));
            audit(player, core, craftId, "拒绝：二次校验失败");
            return 0;
        }

        line(source, "已解除孤儿隔离：" + craftId, ChatFormatting.YELLOW);
        line(source, "该任务已不再被本核心跟踪。注意：这不代表 AE2 已确认取消 —— "
                + "请自行确认 ME 网络中的实际合成状态。", ChatFormatting.RED);
        audit(player, core, craftId, "成功：节点 " + removed.nodeId());
        return 1;
    }

    // ---------------------------------------------------------------------------------------
    // 辅助
    // ---------------------------------------------------------------------------------------

    private static CoreBinding viewBinding(ServerPlayer player) {
        return CoreAccessService.get().rawBinding(player.getUUID());
    }

    /**
     * 审计日志：操作者、核心、任务、结果。
     *
     * <p>用 {@code error} 级别而不是 info：人工放弃孤儿是罕见且有风险的操作，
     * 它应该出现在默认日志里让人看见，而不是被埋在 debug 里。</p>
     */
    private static void audit(ServerPlayer player, PowerCoreBlockEntity core,
                              UUID craftId, String result) {
        VoidCore.LOGGER.error(
                "[voidcore][AUDIT] queue acknowledge-orphan：执行者={}（{}） 核心={}@{} 任务={} 结果={}",
                player.getGameProfile().getName(), player.getUUID(), core.getBlockPos(),
                player.level().dimension().location(), craftId, result);
    }

    /**
     * 输出一行。
     *
     * <p>用 {@code Component.literal} 而不是 {@code translatable}：这是诊断命令，
     * 面向的是 OP / 开发者，不是玩家叙事文案。项目里「消息走 translatable」
     * 那条红线针对的是玩家可见的游戏内提示（见 {@code PLAN §9}），
     * 管理命令的诊断输出不属于那一类。</p>
     *
     * <p>{@code sendSuccess(..., false)} 的 false = 不只发给 OP，
     * 让一起在看服务器控制台的人也能看到 —— 但实际只有执行者会收到
     * （{@code sendSuccess} 默认发给命令执行者）。</p>
     */
    private static void line(CommandSourceStack source, String text, ChatFormatting color) {
        source.sendSuccess(() -> Component.literal(text).withStyle(color), false);
    }
}
