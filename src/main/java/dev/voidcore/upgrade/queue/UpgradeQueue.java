package dev.voidcore.upgrade.queue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 自动升级队列的<b>容器</b>：只管「玩家排了哪些项」与「哪几项正在取消」，不做任何求值。
 *
 * <h2>为什么容器与判定要分成两个类</h2>
 * <p>本类回答的问题是「队列里有什么」，{@link QueuePlanner} 回答的是「此刻该怎么办」。
 * 两者分开的三个理由：</p>
 * <ul>
 *   <li><b>持久化与判定无关</b>。队列要写进核心 BE 的 NBT（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md}
 *       §8.1：队列属于核心，不属于终端物品）。落盘的形状是最小化的「玩家意图」，
 *       而判定结论是每轮重算的派生值 —— 把两者塞进一个类，就会有人顺手把状态也存进去
 *       （然后遇到「存档里的状态与真实库存不一致该信谁」这个问题，正确答案是「谁都不信」）；</li>
 *   <li><b>恢复顺序不依赖每种状态</b>。存档只需要 {@code sequence} 就能完全还原玩家排的顺序；</li>
 *   <li><b>取消有一个不得不存在的中间态</b>（{@code pendingRemoval}，见下），
 *       它属于容器而不属于判定 —— 它是「用户已经点了取消、但系统还没确认」的记账。</li>
 * </ul>
 *
 * <h2>{@code pendingRemoval}：为什么取消不能立即生效</h2>
 * <p>玩家点「取消」的那一刻，队列项<b>不是</b>立刻消失，而是先进入「待移除」状态。
 * 这是 {@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §6.2 与 §5.3 的直接结论：</p>
 * <ul>
 *   <li>如果这一项已提交给 AE2（{@link ActiveCraft} 存在），取消要走两段式：
 *       先请求取消 → 等权威回调 → 等退款结算 → 才能更新队列。在回调到达之前，
 *       <b>不能假设物品已经退回</b>（可能还在 CPU 里、可能正在路上、也可能取消失败）；</li>
 *   <li>所以 UI 要显示「取消中…」，而队列项必须留在原处 —— 否则回调到达时找不到它，
 *       会出现「一单合成完成了，但队列里已经没有任何东西能接收这个完成事件」。</li>
 * </ul>
 * <p>因此本类的 {@link #remove(String)} 有一条硬规则：<b>该 id 在待移除集合里时不真删，
 * 返回 {@code false}</b>。返回值 {@code false} 不是「失败」，而是「此刻不能删，
 * 因为取消还没确认」—— 调用方据此保持 UI 的「取消中」并等下一轮。</p>
 *
 * <h2>{@link #clear()} 也是逐项删，不是 wipe</h2>
 * <p>{@code clear()} 走的是<b>逐项 {@link #remove(String)} 语义</b>：有 {@code pendingRemoval}
 * 标记的项会<b>保留</b>，标记也保留。理由与上面同源，但更严重：{@code clear()} 的调用场景是
 * 「核心被拆/队列被重置/玩家点了清空」，而这时恰恰可能有正在取消的单子。
 * 若 wipe 掉它，AE2 的回调回来时既无人接收、退款也可能无人认领 —— 材料就真的丢了。
 * 代价是「清空」有时看起来没清干净（还剩几个「取消中」的行），但这比丢材料好得多。</p>
 *
 * <h2>顺序：{@code sequence} 是唯一权威</h2>
 * <p>{@link #entries()} 返回<b>按 {@code sequence} 升序</b>的副本，{@link QueuePlanner} 依赖这一点
 * （它绝不排序）。{@link #add} 分配的序号单调递增，因此正常情况下插入顺序与序号顺序一致；
 * 本类仍然显式排序，是为了让「从 NBT 读回一个顺序混乱的列表」也不会污染调度决策 ——
 * 存档解析代码出 bug 时，队列不该跟着错乱。</p>
 *
 * <h2>为什么内部用 {@link LinkedHashMap} 而不是 {@link ArrayList}</h2>
 * <ul>
 *   <li>{@link #contains} 与 {@link #add} 的去重是每次入队都要做的，{@code ArrayList} 下是 O(n)；</li>
 *   <li>去重的键是 {@code nodeId}（同一节点不能重复入队 —— 一个节点只能买一次，
 *       Phase 3 起「一次可买」，重复入队只会产生两条永远同步的僵尸项）。
 *       用 {@code Map<String, QueueEntry>} 让「不许重复」成为结构上的事实，
 *       而不是一个每次都要记得检查的约定。</li>
 * </ul>
 *
 * <h2>线程模型</h2>
 * <p>与核心 BE 一致：只在服务端主线程访问，<b>不加锁</b>。队列不是并发容器 ——
 * 加锁会让人以为可以跨线程持有它，而它持有的 {@link QueueEntry} 一旦被 UI 线程遍历就是竞态。
 * UI 的正确做法是拿 {@link #entries()} 的不可变副本。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：见 {@link QueueStatus} 类注释末段。本类只碰 {@code java.util}。</p>
 */
public final class UpgradeQueue {

    /**
     * 节点 id → 队列项。用 {@link LinkedHashMap} 让「迭代顺序 ≈ 插入顺序」，
     * 但这只是便于调试，权威顺序仍是 {@link #entries()} 里的按 {@code sequence} 排序。
     */
    private final Map<String, QueueEntry> entries = new LinkedHashMap<>();

    /**
     * 已请求取消、但尚未确认的节点 id。
     *
     * <p>它<b>不属于</b>存档内容（{@code docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md} §6.2）：
     * 「谁正在取消」是运行期事实，重启后由「活动任务槽是否为空」重新推出。
     * 把它存进 NBT 只会造出一个可能永远也等不到确认的僵尸标记 ——
     * 那个标记会让玩家在重启后再也删不掉这一项。</p>
     */
    private final Set<String> pendingRemoval = new LinkedHashSet<>();

    /**
     * 下一个可用的入队序号。
     *
     * <p>只增不减，且<b>不因 {@link #clear()} 归零</b>：归零会让「清空后再入队」的项
     * 拿到与历史项相同的序号，而 UI/日志里序号是「谁先排的」的唯一证据。
     * 长时间运行下 {@code long} 溢出在物理上不可能（每秒入队一项也要上万年）。</p>
     */
    private long nextSequence;

    /** 创建一个空队列。 */
    public UpgradeQueue() {
        // 无需初始化：字段已就地初始化。保留显式构造器是为了让 javadoc 有一个挂载点，
        // 也让「这是可变对象」这件事在 API 表面可见（与 QueuePlanner 的无状态形成对比）。
    }

    /**
     * 入队。
     *
     * <p><b>去重语义</b>：同 {@code nodeId} 已存在 → 返回 {@code false}，<b>不改动</b>已有项
     * （包括它的 {@code sequence} 与两个 UUID）。理由：队列顺序是玩家意图的表达，
     * 重复点同一个按钮不该把这一项挪到队尾 —— 那等于玩家的操作顺序被点击顺序覆盖了。</p>
     *
     * <p><b>「正在取消」的项也算「已存在」</b>：一个正在取消的项不能因为玩家又点了一次入队
     * 就复活成新项 —— 那会造出「取消回调说删了，但又有一条新的同 id 项」的混乱。
     * 正确的恢复路径是等取消确认完成后再入队。</p>
     *
     * <p>实现上只判 {@code entries}（不额外判 {@code pendingRemoval}）是够的：
     * {@link #remove(String)} 在标记存在时拒绝真删，所以「正在取消」的项<b>一定</b>还在
     * {@code entries} 里，这条判断自然命中。反过来，若某个 id 只剩标记、项已不存在
     * （取消请求晚于别处的正常删除），那就该允许重新入队 —— 否则一个孤立的标记会
     * <b>永久</b>挡住这个节点，而玩家完全看不到原因。</p>
     *
     * @param nodeId         目标节点 id（非 {@code null}、非空白）
     * @param addedBy        提交入队请求的玩家；{@code null} 表示不记名（仅审计用，见 {@link QueueEntry}）
     * @param ownerAtEnqueue 入队时核心的所有者；{@code null} 表示当时无主（执行时比较的是它）
     * @return {@code true} 表示新入队；{@code false} 表示已存在（未改动）
     * @throws NullPointerException      {@code nodeId} 为 {@code null}
     * @throws IllegalArgumentException  {@code nodeId} 为空白串
     */
    public boolean add(String nodeId, @Nullable UUID addedBy, @Nullable UUID ownerAtEnqueue) {
        Objects.requireNonNull(nodeId, "nodeId 不能为空");
        // 先构造再占号：QueueEntry 的紧凑构造器会拒绝空白 id（抛 IllegalArgumentException）。
        // 若先自增再构造，一次失败的入队也会吃掉一个序号 —— 序号是「谁先排的」的唯一证据，
        // 让它出现空洞没有任何好处，反而会让「序号差 1 就是相邻入队」这条排查直觉失效。
        if (entries.containsKey(nodeId)) {
            return false;
        }
        long sequence = nextSequence;
        QueueEntry entry = new QueueEntry(nodeId, sequence, addedBy, ownerAtEnqueue);
        nextSequence++;
        entries.put(nodeId, entry);
        return true;
    }

    /**
     * 队列里是否有这个节点（含正在取消的项）。
     *
     * @param nodeId 节点 id
     * @return 存在为 {@code true}
     */
    public boolean contains(String nodeId) {
        return entries.containsKey(nodeId);
    }

    /**
     * 移除一项。
     *
     * <p><b>硬规则</b>：若 {@code nodeId} 在 {@link #pendingRemoval()} 里，本方法
     * <b>不真删、返回 {@code false}</b>。理由见类注释：取消还在等 AE2 的权威回调，
     * 此刻删掉会让回调无处落地（退款无人认领）。
     * 正确的收尾是等回调到达后调用 {@link #confirmRemoval(String)}。</p>
     *
     * @param nodeId 节点 id
     * @return {@code true} 表示真的删掉了；{@code false} 表示没删（不存在、或正在取消）
     */
    public boolean remove(String nodeId) {
        if (nodeId == null) {
            return false;
        }
        if (pendingRemoval.contains(nodeId)) {
            // 取消中：保持标记，保持队列项。调用方据此继续显示「取消中…」。
            return false;
        }
        return entries.remove(nodeId) != null;
    }

    /**
     * 标记一项「正在取消」。
     *
     * <p>进入这个状态后，{@link #remove(String)} 与 {@link #clear()} 都<b>不会</b>删掉它，
     * 直到 {@link #confirmRemoval(String)}。这是取消两段式的第一段。</p>
     *
     * <p>幂等：重复标记没有副作用。对<b>不存在</b>的 id 标记也是允许的（不抛异常）——
     * 取消请求可能在队列项已被别处删除之后才到达，那时标记一个不存在的 id
     * 比在 tick 里抛异常安全；随后的 {@code confirmRemoval} 会把它清掉。</p>
     *
     * @param nodeId 节点 id（{@code null} 忽略）
     */
    public void markPendingRemoval(String nodeId) {
        if (nodeId != null) {
            pendingRemoval.add(nodeId);
        }
    }

    /**
     * 确认移除：取消的权威回调到了，可以真正删掉。
     *
     * <p><b>只有</b>在 {@link #pendingRemoval()} 里有这个 id 时才真删 —— 否则什么都不做。
     * 这条保护是必要的：本方法会被 AE2 的回调路径调用，而回调可能迟到（甚至重启后由
     * 活动槽重建推出），那时队列项可能已经被 {@link #remove(String)} 正常删除过了。
     * 让「没被标记的 id 也能被删」等于给回调一条绕过 {@code pendingRemoval} 的后门，
     * 那条后门会让「取消中的项不会被误删」这条保证失效。</p>
     *
     * <p>删除时同时清掉 {@code pendingRemoval} 标记：留着标记会让同 id 的<b>下一次</b>入队
     * 立刻变成「取消中」，玩家点入队没反应，且没有任何错误提示 —— 典型的僵尸标记。</p>
     *
     * @param nodeId 节点 id（{@code null} 忽略）
     */
    public void confirmRemoval(String nodeId) {
        if (nodeId == null) {
            return;
        }
        if (pendingRemoval.remove(nodeId)) {
            entries.remove(nodeId);
        }
    }

    /**
     * 这一项是否正在取消中。
     *
     * @param nodeId 节点 id
     * @return 在待移除集合里为 {@code true}
     */
    public boolean isPendingRemoval(String nodeId) {
        return nodeId != null && pendingRemoval.contains(nodeId);
    }

    /**
     * 全部正在取消中的节点 id（不可变副本）。
     *
     * <p>副本是必须的：UI 会跨 tick 持有它渲染「取消中…」的行，若暴露内部集合，
     * 一次 {@code add} 就会让渲染途中集合结构变化（{@code ConcurrentModificationException}
     * 或一帧内行数跳动）。</p>
     *
     * @return 不可变副本
     */
    public Set<String> pendingRemoval() {
        return Set.copyOf(pendingRemoval);
    }

    /**
     * 清空队列：<b>逐项</b>按 {@link #remove(String)} 语义删除。
     *
     * <p>因此<b>正在取消的项会被保留</b>（连同它们的标记）。这不是「清不干净」的缺陷，
     * 而是 §5.3 退款闸门的直接要求：删掉一个还没确认取消的项，回调回来时退款无人认领，
     * 材料就真的消失了。玩家看到的是「清空后有 2 项显示取消中」——
     * 等它们确认完成后会自然消失。</p>
     *
     * <p>实现上刻意<b>不</b>写 {@code entries.clear()}：那种写法在性能上没差别，
     * 但它会让这条语义变成一个「读代码才知道」的隐含约定，而后人一次「简化重构」
     * 就会把它悄悄改成 wipe。逐项调用让语义留在代码形状里。</p>
     */
    public void clear() {
        // 先复制键集再逐项删：直接遍历 entries.keySet() 并 remove 会抛 CME。
        for (String nodeId : new ArrayList<>(entries.keySet())) {
            remove(nodeId);
        }
    }

    /**
     * 全部队列项（不可变副本，按 {@code sequence} 升序）。
     *
     * <p>这是 {@link QueuePlanner#plan} 的唯一合法输入形状。排序在这里做而不是在 planner 里：
     * planner 必须<b>绝不排序</b>（排序会把玩家意图顺序换成字段顺序），
     * 而本类承载「从存档还原后仍然有序」这个保证。</p>
     *
     * @return 不可变副本
     */
    public List<QueueEntry> entries() {
        List<QueueEntry> snapshot = new ArrayList<>(entries.values());
        snapshot.sort(Comparator.comparingLong(QueueEntry::sequence));
        return List.copyOf(snapshot);
    }

    /**
     * 队列项数量（含正在取消的项 —— 它们仍然占着队列里的位置）。
     *
     * @return 项数
     */
    public int size() {
        return entries.size();
    }

    /**
     * 队列是否为空。
     *
     * <p>注意：{@link QueueAction.Wait} <b>不</b>表示队列为空（可能满着但谁也动不了）。
     * 要判空只能用本方法。</p>
     *
     * @return 空为 {@code true}
     */
    public boolean isEmpty() {
        return entries.isEmpty();
    }
}
