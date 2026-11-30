package dev.voidcore.upgrade.net;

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
            if (reason instanceof QueueBlockReason.MissingMaterials missing) {
                List<ItemRequirement> all = missing.gaps();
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
            case QueueBlockReason.MissingRecipe r -> "缺 " + r.itemId() + " 且造不出来";
            case QueueBlockReason.InvalidNode n -> "节点不存在（数据包换版本了？）";
            case QueueBlockReason.QuarantinedNode n -> "节点被隔离";
            case QueueBlockReason.DisabledNode n -> "节点被禁用";
            case QueueBlockReason.WaitingPrerequisite p -> "等前置 " + p.nodeId();
            case QueueBlockReason.UnreachableNotCondition n -> "被排除条件挡死";
            case QueueBlockReason.OwnerChanged o -> "核心所有者已变更";
            case QueueBlockReason.GlobalPause p -> "整队暂停：" + describePause(p.cause());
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
        if (plan == null) {
            return "";
        }
        return switch (plan.action()) {
            case QueueAction.Execute e -> "购买 " + e.nodeId();
            case QueueAction.Craft c -> "合成 " + c.gap().describe()
                    + "（提交门禁关闭，只记日志）";
            case QueueAction.Remove r -> "出队 " + r.nodeIds().size() + " 项";
            case QueueAction.Wait w -> "等待";
            case QueueAction.Paused p -> "暂停：" + describePause(p.cause());
        };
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
