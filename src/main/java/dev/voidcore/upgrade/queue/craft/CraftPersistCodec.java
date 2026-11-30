package dev.voidcore.upgrade.queue.craft;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 合成单与产物缓冲区的<b>持久化编解码</b>：{@link TagNode} ↔ 纯数据。
 *
 * <h2>为什么把编解码单独抽出来（而不是留在 CoreCraftingRequester 里）</h2>
 * <p>存档往返最容易出错，而它长期只能靠实机验证 —— 因为直接写的是
 * {@code CompoundTag}（MC 类型，进不了 {@code test} 源集）。
 * 把字段映射、默认值、校验、fail-closed 判定搬到本类之后：</p>
 * <ul>
 *   <li><b>全部这些语义都进了自动化测试</b>；</li>
 *   <li>MC 侧只剩一层机械适配（每个方法一行 {@code putXxx/getXxx}）；</li>
 *   <li>「哪些默认值是安全的」变成一个集中可审的问题，而不是散落在
 *       {@code getString(NBT_X, "")} 这种调用点上。</li>
 * </ul>
 *
 * <h2>核心原则：fail-closed，但区分「缺」与「坏」</h2>
 * <ul>
 *   <li><b>整个键缺失</b> → 正常路径（旧存档 / 从没合成过），返回空结果，不报错。</li>
 *   <li><b>键在但内容非法</b>（缺 craftId、amount ≤ 0、sidecar 空白）→ 丢弃该条并
 *       报告原因，<b>绝不猜</b>。</li>
 * </ul>
 * <p>这条区分很重要：把「缺」当「坏」会让所有旧存档都产生告警；
 * 把「坏」当「缺」则会让一条损坏记录被静默吞掉，而玩家以为它还在。</p>
 *
 * <h2>损坏的 link 绝不能被解释成 DONE</h2>
 * <p>这是本类最硬的一条约束。恢复出来的状态一律是
 * {@link CraftTicketState#UNKNOWN}（{@link CraftTicketState#ORPHANED} 除外，原因见
 * {@link #decodeTickets}），<b>绝不</b>因为「link 读不出来」就推断任务已结束。
 * 推断失败为成功是最坏的一类错误：它会让队列跳过一次本该执行的升级，
 * 而且没有任何痕迹。</p>
 *
 * <h2>键名契约</h2>
 * <p>键名是<b>存档契约</b>，改动等于破坏兼容。它们集中在这里，
 * 与 {@code SAVE_MIGRATION_CONTRACT} 的纪律一致：改键名必须同步迁移。</p>
 */
public final class CraftPersistCodec {

    // ---- 合成单列表 ----
    /** 合成单列表（BE 顶层键）。 */
    public static final String K_TICKETS = "voidcoreCraftTickets";
    public static final String K_LINK = "link";
    public static final String K_CRAFT_ID = "craftId";
    public static final String K_NODE_ID = "nodeId";
    public static final String K_ITEM_ID = "itemId";
    public static final String K_AMOUNT = "amount";
    public static final String K_CANCEL_REQUESTED = "cancelRequested";
    /**
     * 合成单的状态（阶段 2B 新增，用于保住 ORPHANED）。
     *
     * <p><b>只写「必须跨重启保留」的那一个状态</b>，其余状态一律不落盘：
     * 盘上的 SUBMITTED / DONE / CANCELED 都是保存瞬间的快照，
     * 而 nexus 关联不持久化，所以它们恢复后全部要重判。写它们只会制造
     * 「看起来可信用则不可信」的数据。</p>
     */
    public static final String K_STATE_ORPHANED = "orphaned";

    // ---- 产物缓冲区 ----
    public static final String K_BUFFER = "voidcoreIngestBuffer";
    public static final String K_BUFFER_ITEMS = "items";
    public static final String K_BUFFER_ITEM = "item";
    public static final String K_BUFFER_AMOUNT = "amount";
    public static final String K_BUFFER_CAPACITY = "capacity";

    private CraftPersistCodec() {
    }

    // =====================================================================================
    // 合成单
    // =====================================================================================

    /**
     * 一条合成单在「落盘」视角下的全部内容。
     *
     * @param linkTag  AE2 的不透明 link NBT 载体（由 MC 侧负责真正解析）
     * @param ticket   我方 sidecar：身份、归属、数量、取消意图、是否孤儿
     */
    public record PersistedTicket(TagNode linkTag, CraftTicket ticket) {
    }

    /**
     * 一条被丢弃的落盘记录及原因（供调用方记日志）。
     *
     * @param index  在列表里的下标
     * @param reason 人类可读原因（中文，直接进日志）
     */
    public record DroppedEntry(int index, String reason) {
    }

    /** 解码结果。 */
    public record DecodeResult(List<PersistedTicket> tickets, List<DroppedEntry> dropped) {
        public DecodeResult {
            tickets = tickets == null ? List.of() : List.copyOf(tickets);
            dropped = dropped == null ? List.of() : List.copyOf(dropped);
        }
    }

    /**
     * 写一条合成单到列表的第 {@code index} 项。
     *
     * @param parent  存放 {@link #K_TICKETS} 列表的父节点
     * @param index   列表下标（必须从 0 连续）
     * @param linkTag AE2 的 link NBT（已由 MC 侧 {@code writeToNBT} 写好）
     * @param ticket  我方 sidecar
     */
    public static void encodeTicket(TagNode parent, int index, TagNode linkTag, CraftTicket ticket) {
        TagNode entry = parent.listEntry(K_TICKETS, index);
        entry.child(K_LINK);   // 只是确保子节点存在；实际内容由 MC 侧直接写进 linkTag

        // link 的真实内容由调用方（MC 侧）写进同一个子节点 —— 本层不解析它。
        // 为了让纯数据测试能验证「结构正确」，这里把 linkTag 的内容整体拷一份。
        copyInto(linkTag, entry.child(K_LINK));

        entry.putUuid(K_CRAFT_ID, ticket.craftId());
        entry.putString(K_NODE_ID, ticket.nodeId());
        entry.putString(K_ITEM_ID, ticket.itemId());
        entry.putLong(K_AMOUNT, ticket.amount());
        entry.putBoolean(K_CANCEL_REQUESTED, ticket.cancelRequested());
        // 只写「孤儿」这一个必须保命的状态位；其余状态不落盘（见 K_STATE_ORPHANED）。
        if (ticket.state() == CraftTicketState.ORPHANED) {
            entry.putBoolean(K_STATE_ORPHANED, true);
        }
    }

    /**
     * 解码全部合成单。
     *
     * <p>逐条校验，<b>坏的丢该条、好的照收</b>：一条损坏记录不该让整批丢失。</p>
     *
     * <p><b>状态恢复规则</b>：</p>
     * <ul>
     *   <li>落盘标记为孤儿的 → {@link CraftTicketState#ORPHANED}（保留，等玩家处理）；</li>
     *   <li>其余 → {@link CraftTicketState#UNKNOWN}（盘上的 done/canceled 是旧快照，
     *       而 nexus 不持久化，必须由 AE2 重新给结论）。</li>
     * </ul>
     * <p>这条保证了「损坏的 link 绝不解释成 DONE」：本方法压根不读盘上的终局标记。</p>
     */
    public static DecodeResult decodeTickets(TagNode parent) {
        if (parent == null || !parent.has(K_TICKETS)) {
            return new DecodeResult(List.of(), List.of());   // 旧存档：正常路径
        }
        List<TagNode> entries = parent.getList(K_TICKETS);
        List<PersistedTicket> tickets = new ArrayList<>(entries.size());
        List<DroppedEntry> dropped = new ArrayList<>();

        for (int i = 0; i < entries.size(); i++) {
            TagNode entry = entries.get(i);
            if (entry == null) {
                dropped.add(new DroppedEntry(i, "列表项不是 compound"));
                continue;
            }

            // ---- link 必须存在且非空 ----
            //
            // 空/缺失的 link 无法交给 StorageHelper.loadCraftingLink 重建关联。
            // 关键：这里**只**判「在不在」，绝不据此推断任务已结束 ——
            // 推断失败为成功会让队列跳过一次本该执行的升级且无痕迹。
            if (!entry.hasNonEmptyChild(K_LINK)) {
                dropped.add(new DroppedEntry(i,
                        "缺少 link 子节点或内容为空（无法与 AE2 重建关联，按丢弃处理，"
                                + "不推断为已完成）"));
                continue;
            }

            // ---- craftId ----
            UUID craftId = entry.getUuid(K_CRAFT_ID);
            if (craftId == null) {
                dropped.add(new DroppedEntry(i, "缺少 craftId（或被改写为非 UUID）"));
                continue;
            }

            // ---- sidecar ----
            String nodeId = entry.getString(K_NODE_ID, "");
            String itemId = entry.getString(K_ITEM_ID, "");
            long amount = entry.getLong(K_AMOUNT, -1L);
            if (nodeId.isBlank()) {
                dropped.add(new DroppedEntry(i, "nodeId 缺失或空白（无法知道这一单属于哪个队列项）"));
                continue;
            }
            if (itemId.isBlank()) {
                dropped.add(new DroppedEntry(i, "itemId 缺失或空白"));
                continue;
            }
            if (amount <= 0L) {
                dropped.add(new DroppedEntry(i, "amount ≤ 0（" + amount + "）"));
                continue;
            }

            boolean cancelRequested = entry.getBoolean(K_CANCEL_REQUESTED, false);
            boolean orphaned = entry.getBoolean(K_STATE_ORPHANED, false);
            CraftTicketState state = orphaned
                    ? CraftTicketState.ORPHANED
                    : CraftTicketState.UNKNOWN;

            CraftTicket ticket = new CraftTicket(craftId, nodeId, itemId, amount,
                    state, cancelRequested);
            tickets.add(new PersistedTicket(entry.getChild(K_LINK), ticket));
        }
        return new DecodeResult(tickets, dropped);
    }

    // =====================================================================================
    // 产物缓冲区
    // =====================================================================================

    /** 缓冲区解码结果。 */
    public record BufferResult(List<CraftIngestBuffer.Entry> entries, int savedCapacity,
                               List<DroppedEntry> dropped) {
        public BufferResult {
            entries = entries == null ? List.of() : List.copyOf(entries);
            dropped = dropped == null ? List.of() : List.copyOf(dropped);
        }
    }

    /** 写产物缓冲区。空缓冲区不产生任何键（零字节，与「从没缓冲过」同义）。 */
    public static void encodeBuffer(TagNode parent, CraftIngestBuffer buffer) {
        if (parent == null || buffer == null || buffer.isEmpty()) {
            return;
        }
        TagNode node = parent.child(K_BUFFER);
        node.putInt(K_BUFFER_CAPACITY, buffer.capacity());
        List<CraftIngestBuffer.Entry> snapshot = buffer.snapshot();
        for (int i = 0; i < snapshot.size(); i++) {
            CraftIngestBuffer.Entry e = snapshot.get(i);
            TagNode one = node.listEntry(K_BUFFER_ITEMS, i);
            one.putString(K_BUFFER_ITEM, e.itemId());
            one.putLong(K_BUFFER_AMOUNT, e.amount());
        }
    }

    /**
     * 解码产物缓冲区。
     *
     * <p>非法条目丢弃并报告；<b>不</b>因为一条坏记录就整体拒绝 ——
     * 那会让一个被改过的存档把所有缓冲物品一并清掉（更糟）。</p>
     *
     * <p>{@code savedCapacity} 只用于诊断：实际容量以当前实例为准，
     * 因为容量是<b>核心的属性</b>而不是存档的属性。</p>
     */
    public static BufferResult decodeBuffer(TagNode parent) {
        if (parent == null || !parent.hasNonEmptyChild(K_BUFFER)) {
            return new BufferResult(List.of(), 0, List.of());
        }
        TagNode node = parent.getChild(K_BUFFER);
        if (node == null) {
            return new BufferResult(List.of(), 0, List.of());
        }
        int savedCapacity = node.getInt(K_BUFFER_CAPACITY, 0);
        if (!node.has(K_BUFFER_ITEMS)) {
            return new BufferResult(List.of(), savedCapacity, List.of());
        }
        List<TagNode> items = node.getList(K_BUFFER_ITEMS);
        List<CraftIngestBuffer.Entry> entries = new ArrayList<>(items.size());
        List<DroppedEntry> dropped = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            TagNode one = items.get(i);
            if (one == null) {
                dropped.add(new DroppedEntry(i, "列表项不是 compound"));
                continue;
            }
            String itemId = one.getString(K_BUFFER_ITEM, "");
            long amount = one.getLong(K_BUFFER_AMOUNT, -1L);
            if (itemId.isBlank()) {
                dropped.add(new DroppedEntry(i, "item 缺失或空白"));
                continue;
            }
            if (amount <= 0L) {
                dropped.add(new DroppedEntry(i, "amount ≤ 0（" + amount + "）"));
                continue;
            }
            entries.add(new CraftIngestBuffer.Entry(itemId, amount));
        }
        return new BufferResult(entries, savedCapacity, dropped);
    }

    // =====================================================================================
    // 内部
    // =====================================================================================

    /**
     * 把 {@code linkTag} 里已知的几个键拷进目标节点。
     *
     * <p><b>为什么是「已知的几个键」而不是遍历源节点的全部键</b>：本层不该假装
     * 能无损搬运一个不透明子节点 —— 真实路径上 link 的 NBT 是
     * {@code ICraftingLink#writeToNBT} 直接写进 MC 节点的，根本不经过本方法。
     *
     * <p>这个方法存在的唯一理由是<b>让纯数据测试能构造一个「非空的不透明 link 子节点」</b>，
     * 从而验证「结构正确 + 空/in 非空能被正确判定」。它刻意只覆盖
     * AE2 link NBT 实际使用的 5 个键（craftId/canceled/done/standalone/req），
     * 这样测试与真实格式对得上，又不需要本层理解它们的语义。</p>
     */
    private static void copyInto(@Nullable TagNode from, @Nullable TagNode to) {
        if (from == null || to == null) {
            return;
        }
        // AE2 的 CraftingLink#writeToNBT 只写这 5 个键（已源码核验）。
        UUID craftId = from.getUuid("craftId");
        if (craftId != null) {
            to.putUuid("craftId", craftId);
        }
        to.putBoolean("canceled", from.getBoolean("canceled", false));
        to.putBoolean("done", from.getBoolean("done", false));
        to.putBoolean("standalone", from.getBoolean("standalone", false));
        to.putBoolean("req", from.getBoolean("req", false));
    }
}
