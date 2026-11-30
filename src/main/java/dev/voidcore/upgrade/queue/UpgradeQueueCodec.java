package dev.voidcore.upgrade.queue;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.upgrade.queue.craft.TagNode;

/**
 * 自动升级队列的<b>持久化编解码</b>：{@link UpgradeQueue} ↔ {@link TagNode}。
 *
 * <h2>为什么单独抽一层（而不是直接写 CompoundTag）</h2>
 * <p>与 {@code CraftPersistCodec} 完全同源的理由：{@code test} 源集零 Minecraft 依赖，
 * 而 {@code CompoundTag} 是 MC 类型。把字段映射、默认值、坏数据判定搬到本类之后，
 * 存档往返能在纯 JUnit 里用 {@code MapTagNode} 被穷举测试，MC 侧只剩一行机械适配。</p>
 * <p>这不只是洁癖：存档相关的 bug（键名打错、类型不符、缺键默认值）在实机上
 * 表现为「队列莫名少了几项」，而那种症状极难复现。让它可测是唯一可靠的解法。</p>
 *
 * <h2>存什么、不存什么（这是本类最重要的设计判断）</h2>
 * <table border="1">
 *   <caption>队列项字段的存盘决策</caption>
 *   <tr><th>字段</th><th>存</th><th>理由</th></tr>
 *   <tr><td>{@code nodeId}</td><td>✅</td><td>「玩家想要什么」的核心，没有它这条记录无意义</td></tr>
 *   <tr><td>{@code sequence}</td><td>✅</td><td>「谁先排的」是玩家意图顺序，丢了顺序等于丢了计划</td></tr>
 *   <tr><td>{@code addedBy}</td><td>✅</td><td>审计信息；重启后仍应知道当初是谁提交的</td></tr>
 *   <tr><td>{@code ownerAtEnqueue}</td><td>✅</td><td><b>跨重启的所有权保护靠它</b>（见下）</td></tr>
 * </table>
 *
 * <h2>为什么 {@code ownerAtEnqueue} 必须存</h2>
 * <p>它是「入队那一刻核心是谁的」。重启后 {@code QueueContext#ownerChanged} 仍要拿它
 * 与当前所有者比较 —— 若不存，恢复出来的项全是 {@code null} 所有者，
 * 按既有语义一律判「已变更」，于是<b>玩家重启后队列里的每一项都变成不可达</b>。
 * 那看起来像「存档坏了」，实际是少存了一个字段。</p>
 *
 * <h2>损坏数据：跳过该条，绝不整批失败</h2>
 * <p>一条被手改坏的记录只丢它自己，其余照收。整批失败会让玩家的整个计划表消失 ——
 * 这个代价远大于少恢复一项。</p>
 * <p><b>但 {@code nodeId} 缺失必须丢弃</b>：没有 id 的队列项无法求值、无法删除、
 * 无法显示，留着它只会在 UI 上变成一行空白，且玩家没有任何办法清掉它。</p>
 *
 * <h2>键名契约</h2>
 * <p>键名是<b>存档契约</b>，改动等于破坏兼容。集中在这里，与
 * {@code SAVE_MIGRATION_CONTRACT} 的纪律一致。</p>
 */
public final class UpgradeQueueCodec {

    /** 队列列表（BE 顶层键）。 */
    public static final String K_QUEUE = "voidcoreUpgradeQueue";

    public static final String K_NODE_ID = "nodeId";
    public static final String K_SEQUENCE = "seq";
    public static final String K_ADDED_BY = "addedBy";
    public static final String K_OWNER = "owner";

    /**
     * 自动研究暂停标志（持久化）。
     *
     * <p><b>为什么它必须存</b>：玩家的意图是「我不想让它自动填了」。重启后
     * 自动恢复填队列，等于「你的操作只管一次开服」—— 那和没有这个功能一样。</p>
     *
     * <p><b>为什么它与 {@code playerRejected} 的待遇相反</b>：拒绝名单是
     * 「本次会话的意图」（重进世界后系统重新评估是合理的）；而暂停是
     * 「我现在不想管这块」这种更明确的关闭意图。两者服务的目的不同，
     * 取舍也就不同（裁决 2026-12-04）。</p>
     */
    public static final String K_AUTO_PAUSED = "autoResearchPaused";

    private UpgradeQueueCodec() {
    }

    /** 一条被丢弃的记录及原因（供调用方记日志）。 */
    public record DroppedEntry(int index, String reason) {
    }

    /** 解码结果。 */
    public record DecodeResult(List<QueueEntry> entries, List<DroppedEntry> dropped) {
        public DecodeResult {
            entries = entries == null ? List.of() : List.copyOf(entries);
            dropped = dropped == null ? List.of() : List.copyOf(dropped);
        }
    }

    /**
     * 写整个队列。
     *
     * <p><b>空队列不产生任何键</b>：与 {@code CraftPersistCodec} 的缓冲区同一条纪律 ——
     * 新档 / 从没排过队的核心不写零字节垃圾。旧存档读不到这个键时走
     * {@link #decode} 的「缺键」分支，返回空结果而不报错。</p>
     */
    public static void encode(TagNode parent, UpgradeQueue queue) {
        if (parent == null || queue == null) {
            return;
        }
        // 暂停标志先写：它独立于条目数。即使队列是空的，暂停状态也必须存下来 ——
        // 否则「清空 + 暂停」之后重启，队列为空且未暂停，系统立刻又会填满。
        if (queue.isAutoResearchPaused()) {
            parent.putBoolean(K_AUTO_PAUSED, true);
        }
        List<QueueEntry> items = queue.toPersistList();
        if (items.isEmpty()) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            QueueEntry entry = items.get(i);
            TagNode node = parent.listEntry(K_QUEUE, i);
            node.putString(K_NODE_ID, entry.nodeId());
            node.putLong(K_SEQUENCE, entry.sequence());
            // 两个 UUID 都只在非空时写：缺失与「写了空」在读取侧含义相同，
            // 但少写一个键能让「这条记录本来就没记」在存档里可分辨。
            if (entry.addedBy() != null) {
                node.putUuid(K_ADDED_BY, entry.addedBy());
            }
            if (entry.ownerAtEnqueue() != null) {
                node.putUuid(K_OWNER, entry.ownerAtEnqueue());
            }
        }
    }

    /**
     * 读整个队列。
     *
     * <p><b>缺键 = 正常路径</b>（旧存档 / 从没排过队），返回空结果且不报告任何丢弃。
     * 把「缺」当「坏」会让所有旧存档在启动时刷一堆告警。</p>
     */
    public static DecodeResult decode(TagNode parent) {
        if (parent == null) {
            return new DecodeResult(List.of(), List.of());
        }
        // 暂停标志与条目分开读：缺 K_QUEUE 但 K_AUTO_PAUSED 为真，是「清空+暂停」之后
        // 的正常存档形状（队列空、但玩家要求别再自动填）。
        if (!parent.has(K_QUEUE)) {
            return new DecodeResult(List.of(), List.of());
        }
        List<TagNode> raw = parent.getList(K_QUEUE);
        List<QueueEntry> entries = new ArrayList<>(raw.size());
        List<DroppedEntry> dropped = new ArrayList<>();
        for (int i = 0; i < raw.size(); i++) {
            TagNode node = raw.get(i);
            if (node == null) {
                dropped.add(new DroppedEntry(i, "列表项不是 compound"));
                continue;
            }
            String nodeId = node.getString(K_NODE_ID, "");
            if (nodeId.isBlank()) {
                // 没有 id 的项无法求值、无法删除、无法显示 —— 留着只会变成清不掉的空白行。
                dropped.add(new DroppedEntry(i, "nodeId 缺失或空白（该记录无法求值也无法删除）"));
                continue;
            }
            long sequence = node.getLong(K_SEQUENCE, i);
            UUID addedBy = node.getUuid(K_ADDED_BY);
            UUID owner = node.getUuid(K_OWNER);
            try {
                entries.add(new QueueEntry(nodeId, sequence, addedBy, owner));
            } catch (RuntimeException e) {
                // QueueEntry 的构造器会拒绝空白 id（这里已提前判过），但保留这层兜底：
                // 将来它若加了别的不变式，一条坏记录不该让整张表消失。
                dropped.add(new DroppedEntry(i, "构造队列项失败：" + e.getMessage()));
            }
        }
        return new DecodeResult(entries, dropped);
    }

    /**
     * 直接解码进一个队列对象（便利方法，供 MC 侧一行调用）。
     *
     * @return 实际恢复的条数
     */
    public static int decodeInto(TagNode parent, UpgradeQueue queue, List<String> droppedOut) {
        if (queue == null) {
            return 0;
        }
        // 暂停标志与条目分开恢复：它不属于 DecodeResult（那条路径是「条目解码」），
        // 而暂停是队列级的独立状态。读不到键时视为「未暂停」——
        // 旧存档没有这个键，默认不暂停是它们原本的行为。
        queue.setAutoResearchPaused(parent != null && parent.getBoolean(K_AUTO_PAUSED, false));
        DecodeResult result = decode(parent);
        for (DroppedEntry d : result.dropped()) {
            if (droppedOut != null) {
                droppedOut.add("队列第 " + d.index() + " 项被丢弃：" + d.reason());
            }
        }
        return queue.restore(result.entries());
    }

    /** 供日志：一行摘要。 */
    public static String describe(@Nullable DecodeResult result) {
        if (result == null) {
            return "队列解码：<null>";
        }
        return "队列解码：恢复 " + result.entries().size()
                + " 项，丢弃 " + result.dropped().size() + " 项";
    }
}
