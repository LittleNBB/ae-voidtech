package dev.voidcore.upgrade.net;

import dev.voidcore.structure.FormationState;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.upgrade.queue.AutoResearch;
import dev.voidcore.upgrade.queue.ItemRequirement;
import dev.voidcore.upgrade.queue.PauseCause;
import dev.voidcore.upgrade.queue.QueueAction;
import dev.voidcore.upgrade.queue.QueueBlockReason;
import dev.voidcore.upgrade.queue.QueueEntry;
import dev.voidcore.upgrade.queue.QueuePlanner;
import dev.voidcore.upgrade.queue.craft.CraftCalculationSlot;
import dev.voidcore.upgrade.queue.craft.CraftTicket;

/**
 * 把服务端内核的队列结论<b>翻译</b>成线格式。
 *
 * <h2>为什么翻译放在服务端</h2>
 * <p>用户裁决：客户端<b>不推导</b>权威状态。所以这里把
 * {@link QueuePlanner.EntryOutcome}（含嵌套的 {@code sealed} 阻塞原因）
 * 压平成 {@link QueueItemWire} —— 而「压平」包含了<b>文案生成</b>：
 * {@code reasonText} 是一句服务端算好的人类可读句子，客户端不再拿原因类型去查表。</p>
 *
 * <p>这样做的好处不只是省客户端代码：玩家报障时引用的是<b>他看到的那句话</b>，
 * 而那句话就是服务端日志里的同一句 —— 排查时不需要在两套文案之间翻译。</p>
 *
 * <h2>它不碰任何 MC / AE2 类型</h2>
 * <p>只用内核的纯 JDK 类型 + {@link QueueItemWire}（也是纯 record）。
 * 所以本类能进零 MC 的 test 源集 —— 而「状态与缺口的翻译对不对」正是最该被穷举测试的部分。</p>
 */
public final class QueueWireMapper {

    private QueueWireMapper() {
    }

    /**
     * 把一轮结论翻成线格式队列。
     *
     * @param entries        队列项（按 sequence 升序）
     * @param plan           本轮结论（可为 {@code null}：核心不可求值时）
     * @param activeTicket   当前活动合成单（决定 {@code inFlight} 与探测进度）
     * @param pendingRemoval 待移除的节点 id 集合
     * @return 线格式队列（不可变）
     */
    public static List<QueueItemWire> toWire(List<QueueEntry> entries,
                                             @Nullable QueuePlanner.Plan plan,
                                             @Nullable CraftTicket activeTicket,
                                             java.util.Set<String> pendingRemoval) {
        return toWire(entries, plan, activeTicket, pendingRemoval, 0, 0);
    }

    /**
     * 带探测进度的重载（生产路径用）。
     *
     * <p>探测进度来自 {@code CraftTicketRegistry#probesOf} 与 {@code requiredProbes()}，
     * 两者都要 registry —— 而本类是纯翻译层，刻意不持有它。
     * 所以由调用方把两个数字传进来，而不是让本类去摸 BE。</p>
     *
     * <p><b>为什么进度必须同步到客户端</b>：{@code UNKNOWN} 单要连续观测
     * {@code requiredProbes} 次才转孤儿（默认 20 次 ≈ 20 秒）。不显示进度的话，
     * 玩家在这 20 秒里只看到「状态=UNKNOWN」，会以为系统卡死了 ——
     * 而他手上正好有一条 {@code acknowledge-orphan} 命令，很容易在还没等够时乱用。</p>
     */
    public static List<QueueItemWire> toWire(List<QueueEntry> entries,
                                             @Nullable QueuePlanner.Plan plan,
                                             @Nullable CraftTicket activeTicket,
                                             java.util.Set<String> pendingRemoval,
                                             int probesDone,
                                             int probesRequired) {
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<QueueItemWire> out = new ArrayList<>(entries.size());
        for (QueueEntry entry : entries) {
            out.add(toWireOne(entry, plan, activeTicket, pendingRemoval,
                    probesDone, probesRequired));
        }
        return List.copyOf(out);
    }

    private static QueueItemWire toWireOne(QueueEntry entry,
                                           @Nullable QueuePlanner.Plan plan,
                                           @Nullable CraftTicket activeTicket,
                                           java.util.Set<String> pendingRemoval,
                                           int probesDone,
                                           int probesRequired) {
        QueuePlanner.EntryOutcome outcome = outcomeOf(plan, entry.nodeId());

        String status = outcome == null ? "UNKNOWN" : outcome.status().name();
        List<QueueItemWire.GapWire> gaps = List.of();
        int overflow = 0;
        String reasonText = "";

        if (outcome != null && outcome.reason() != null) {
            QueueBlockReason reason = outcome.reason();
            reasonText = describeReason(reason);
            List<ItemRequirement> all = switch (reason) {
                case QueueBlockReason.MissingMaterials missing -> missing.gaps();
                case QueueBlockReason.StructureNotFormed structure -> structure.gaps();
                default -> List.of();
            };
            if (!all.isEmpty()) {
                int kept = 0;
                List<QueueItemWire.GapWire> picked = new ArrayList<>();
                for (ItemRequirement gap : all) {
                    if (kept < QueueItemWire.MAX_GAPS) {
                        picked.add(new QueueItemWire.GapWire(gap.itemId(), gap.amount()));
                        kept++;
                    } else {
                        overflow++;
                    }
                }
                gaps = List.copyOf(picked);
            }
        }

        // 探测进度只对「确实占着活动槽的那一项」有意义：其它项没有在等的合成单，
        // 显示「0/20」会让玩家以为它们也在等判定。
        boolean isActive = activeTicket != null
                && activeTicket.nodeId().equals(entry.nodeId());

        // inFlight 的口径是「这一项占着活动槽」，与删除保护用的是同一条依据 ——
        // 而不是「status == CRAFTING」。后者会漏掉 CANCEL_REQUESTED / UNKNOWN / ORPHANED。
        boolean inFlight = isActive || pendingRemoval.contains(entry.nodeId());

        return new QueueItemWire(entry.nodeId(), entry.sequence(), status,
                gaps, overflow, reasonText,
                isActive ? probesDone : 0,
                isActive ? probesRequired : 0,
                inFlight);
    }

    @Nullable
    private static QueuePlanner.EntryOutcome outcomeOf(@Nullable QueuePlanner.Plan plan,
                                                       String nodeId) {
        if (plan == null) {
            return null;
        }
        for (QueuePlanner.EntryOutcome outcome : plan.outcomes()) {
            if (outcome.nodeId().equals(nodeId)) {
                return outcome;
            }
        }
        return null;
    }

    /**
     * 把结构化阻塞原因翻成一句可操作的话。
     *
     * <p>每条都要说「玩家该做什么」，而不只是描述症状。这与
     * {@code VoidCoreCommands#describeReason} 的口径一致 —— 两处会长期并存
     * （一个给聊天栏、一个给面板），所以措辞必须同源，否则玩家会以为它们说的是两件事。</p>
     */
    public static String describeReason(QueueBlockReason reason) {
        if (reason == null) {
            return "";
        }
        return switch (reason) {
            case QueueBlockReason.MissingMaterials m -> "缺材料";
            case QueueBlockReason.StructureNotFormed s -> "中央球体：" + describeStructure(s.state());
            case QueueBlockReason.MissingRecipe r -> "缺 " + r.itemId() + " 且造不出来";
            case QueueBlockReason.InvalidNode n -> "节点不存在（数据包换版本了？）";
            case QueueBlockReason.QuarantinedNode n -> "节点被隔离";
            case QueueBlockReason.DisabledNode n -> "节点被禁用";
            case QueueBlockReason.WaitingPrerequisite p -> "等前置 " + p.nodeId();
            case QueueBlockReason.ActualContactTooLow c ->
                    "实际联系度未达 100%（时代三入口 " + c.nodeId() + " 需达到 100% 联系度）";
            case QueueBlockReason.MissingMatterPort m ->
                    "缺物质转化端口（在物质转化环的衬板位安装端口后再研究 " + m.nodeId() + "）";
            case QueueBlockReason.UnreachableNotCondition n -> "被排除条件挡死";
            case QueueBlockReason.OwnerChanged o -> "核心所有者已变更";
            case QueueBlockReason.GlobalPause p -> "整队暂停：" + describePause(p.cause());
        };
    }

    /** 中央球体的具体等待事实，与现有结构状态名称一致。 */
    private static String describeStructure(FormationState state) {
        return switch (state) {
            case CHECKING -> "检测中";
            case CHUNKS_UNLOADED -> "所需区块未加载";
            case LOCKED -> "尚未开放中央球体";
            case MISSING_BLOCK -> "缺少方块";
            case WRONG_STATE -> "方块状态不符";
            case FORMED -> "已成型";
            case NEEDS_SPHERE -> "需要先建成球体";
            case NO_CONTROLLER -> "缺少控制器";
            case BLUEPRINT_UNAVAILABLE -> "蓝图不可用";
        };
    }

    /** 暂停原因（三种含义与「玩家该做什么」完全不同，不能合成一句）。 */
    public static String describePause(PauseCause cause) {
        if (cause == null) {
            return "";
        }
        return switch (cause) {
            case NONE -> "";
            case NETWORK_DOWN -> "ME 网络断开或所有者不在线";
            case SNAPSHOT_NOT_READY -> "升级树数据还没就绪";
            case STRUCTURE_NOT_FORMED -> "多方块结构未成形";
        };
    }

    /** 本轮动作的一行描述。 */
    public static String describeAction(@Nullable QueuePlanner.Plan plan) {
        return describeAction(plan, null);
    }

    /**
     * 本轮动作的一行描述（带「实际算单状态」）。
     *
     * <h2>为什么必须把 {@code pendingCalculation} 带进来</h2>
     * <p>{@link QueuePlanner} 看不到「后台正在算一棵配方树」这件事：它只问
     * {@code activeCraft()}，而那个活动槽只在 {@code submitJob} 成功之后才有内容。
     * 于是<b>计算期间</b>每一轮 planner 都会照常产出 {@code Craft(同一个缺口)}，
     * 而实际上这一轮什么都没发起（{@code requestCraft} 因为 {@code calculationSlot}
     * 已占用而返回 {@code Deferred}）。</p>
     * <p>若面板照那个 plan 显示「本轮：发起合成 16x 铁锭」，玩家看到的就是一句
     * <b>反复出现的、指向一个并没有发生的动作</b>的话 —— 而它最坏的理解是
     * 「已经下单了」。这正是必须避免的：计划的动作 ≠ 已发出的 AE2 单。</p>
     *
     * <h2>为什么优先于 plan.action()</h2>
     * <p>有计算在进行时，「系统此刻在做什么」的正确答案就是那一句计算状态；
     * plan 的 Craft 只是「如果算完了还要再发起」的意图，此刻说出来只会误导。
     * 而没有计算时保持原样（含 {@code Wait} 的「等待」）。</p>
     *
     * @param plan               本轮结论（可为 {@code null}）
     * @param pendingCalculation 进行中的后台计算（可为 {@code null} = 没有）
     * @return 一句可直接显示的文案
     */
    public static String describeAction(@Nullable QueuePlanner.Plan plan,
                                        @Nullable CraftCalculationSlot.Attempt pendingCalculation) {
        if (pendingCalculation != null) {
            // 用「后台计算中」而不是「合成中」：后者是 CRAFTING（AE2 已收下这一单）的文案，
            // 两者之间隔着一次异步计算与十几条复核（见 QueueExecutor#craft 的解释）。
            return "后台计算中：" + pendingCalculation.amount() + "x "
                    + shortItem(pendingCalculation.itemId())
                    + "（队列项 " + pendingCalculation.nodeId() + "）";
        }
        if (plan == null) {
            return "";
        }
        return switch (plan.action()) {
            case QueueAction.Execute e -> "购买 " + e.nodeId();
            // 阶段 3：Craft 是真的发起。文案必须说「发起合成」而不是「已提交」——
            // 两者之间隔着一次异步计算与十几条复核，说成已提交会让玩家
            // 在计算被作废时以为系统吞了他的材料。
            case QueueAction.Craft c -> "发起合成 " + c.gap().describe();
            case QueueAction.Remove r -> "出队 " + r.nodeIds().size() + " 项";
            case QueueAction.Wait w -> "等待";
            case QueueAction.Paused p -> "暂停：" + describePause(p.cause());
        };
    }

    /**
     * 去掉命名空间前缀（面板空间紧张）。
     *
     * <p>与 {@code QueuePanel#shortName} 同口径：两处若不一致，同一件材料会在
     * 「本轮动作」那行与行内缺口那行显示成两个名字。这里刻意不引 {@code ResourceLocation} ——
     * 本类是零 MC 的，字符串切分就够了。</p>
     */
    private static String shortItem(@Nullable String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return "";
        }
        int colon = itemId.indexOf(':');
        return colon >= 0 ? itemId.substring(colon + 1) : itemId;
    }

    /**
     * 队列上限（供面板显示 {@code 3/8}）。
     *
     * <p>这是 {@code AutoResearch} 的默认上限。面板显示它是为了回答
     * 「为什么自动研究不往里加了」—— 否则玩家只会看到队列停在某个数字上不动，
     * 而那看起来像系统坏了。</p>
     */
    public static int queueLimit() {
        return AutoResearch.DEFAULT_MAX_QUEUE_SIZE;
    }
}
