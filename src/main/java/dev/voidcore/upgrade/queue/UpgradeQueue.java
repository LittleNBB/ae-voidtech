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
     * 下一个可用的排序序号。
     *
     * <p>只增不减，且<b>不因 {@link #clear()} 归零</b>：归零会让「清空后再入队」的项
     * 拿到与现存项相同的序号，破坏「序号唯一」这条不变量。
     * 长时间运行下 {@code long} 溢出在物理上不可能（每秒入队一项也要上万年）。</p>
     *
     * <p><b>语义变更（2026-12-03 裁决）</b>：{@code sequence} 从「入队时刻的严格证据」
     * 改成<b>「当前的排序键」</b>。原因是客户端支持上移/下移（{@link #move(String, int)}），
     * 而调整顺序的唯一干净实现是<b>交换相邻项的 {@code sequence}</b>。
     * 交换之后，某个值不再对应「它是什么时候进来的」。</p>
     *
     * <p>保住的是一条更强的不变量：<b>任何时刻，所有项的 sequence 互不相同</b>。
     * 排序、去重、日志定位都依赖这一条，而不是「值等于入队时间」。</p>
     *
     * <p>新项仍然取「大于当前最大值」的值（{@link #add} 用 {@code nextSequence}，
     * {@link #restore} 用 {@code max+1}），所以「新入队的排在最后」这条直觉仍然成立。</p>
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
     * 玩家主动拒绝过的节点（自动研究不得再加回来）。
     *
     * <h2>为什么必须有这个集合</h2>
     * <p>自动研究每 20 tick 会重新扫描「可买且未拥有」的节点并补进队列。
     * 若玩家用 {@code queue remove} 删掉某一项，而系统不知道「这是他拒绝的」，
     * 下一轮就会原样加回来 —— 玩家会看到<b>删不掉的队列项</b>，
     * 那比没有删除功能更让人困惑。</p>
     *
     * <h2>什么时候解除</h2>
     * <ul>
     *   <li>玩家重新 {@code queue add} 同一个节点 → 解除（他的意图变了）；</li>
     *   <li>{@code queue clear} → <b>不</b>解除。清空是「这些我都不要」，
     *       不是「全部重新来过」；如果连拒绝也清掉，清空后下一秒又会长满。</li>
     *   <li>该节点被买下（{@code isUnlocked} 为真）→ 自动研究本来就跳过它，
     *       无需显式清除。</li>
     * </ul>
     *
     * <p><b>不持久化</b>：它表达的是「本次会话的意图」。重进世界后自动研究会
     * 重新评估 —— 那时玩家看到的是系统按当前状态重新排的队列，
     * 而不是带着上次的怨气。若以后觉得需要持久化，这里加 NBT 即可。</p>
     */
    private final Set<String> playerRejected = new LinkedHashSet<>();

    /**
     * 自动研究是否被玩家<b>主动暂停</b>（持久化）。
     *
     * <h2>它回答的问题与其他两个状态完全不同（裁决 2026-12-04）</h2>
     * <table border="1">
     *   <caption>三个状态的分工</caption>
     *   <tr><th>状态</th><th>含义</th><th>恢复方式</th></tr>
     *   <tr><td>{@link #playerRejected}</td><td>玩家<b>拒绝某个节点</b></td>
     *       <td>对该节点 {@code addByPlayer}</td></tr>
     *   <tr><td>{@code autoResearchPaused}</td>
     *       <td>玩家<b>暂时不希望系统自动填充队列</b></td>
     *       <td>显式恢复命令</td></tr>
     *   <tr><td>{@link #isEmpty()}</td><td>当前<b>没有待处理任务</b></td>
     *       <td>随时可能被填满（除非暂停）</td></tr>
     * </table>
     *
     * <p><b>为什么不能合并成一个状态</b>：三者的粒度与恢复成本天差地别。
     * 把「暂停」实现成「把所有节点写进拒绝名单」，玩家要恢复就得一个个加回来 ——
     * 而且他根本不知道该加哪些（拒绝名单是他从未见过的内部数据）。
     * 反过来把「拒绝」实现成「暂停」，则一个节点的拒绝会让整棵树停止自动填充。</p>
     *
     * <h2>为什么必须持久化</h2>
     * <p>玩家的意图是「我不想让它自动填了」。重启后自动恢复填队列，等于
     * 「你的操作只管一次开服」—— 那和没有这个功能一样。
     * 而 {@link #playerRejected} 刻意**不**持久化（它是「本次会话的意图」），
     * 两者在这里的取舍相反，正因为它们服务的意图强度不同。</p>
     *
     * <h2>{@code queue clear} 为什么设置它</h2>
     * <p>清空是一个明确的用户意图。若 20 tick 后自动填满，
     * 玩家会觉得自己的操作毫无效果（这是被裁决确认的真实问题）。</p>
     */
    private boolean autoResearchPaused;

    /** 自动研究是否被暂停。 */
    public boolean isAutoResearchPaused() {
        return this.autoResearchPaused;
    }

    /**
     * 暂停 / 恢复自动研究。
     *
     * <p>幂等：重复设置同一个值没有副作用。</p>
     *
     * @return 状态是否真的改变了（调用方可据此决定要不要提示玩家）
     */
    public boolean setAutoResearchPaused(boolean paused) {
        if (this.autoResearchPaused == paused) {
            return false;
        }
        this.autoResearchPaused = paused;
        return true;
    }

    /** 玩家拒绝过的节点（只读视图，供自动研究过滤）。 */
    public Set<String> playerRejected() {
        return Set.copyOf(playerRejected);
    }

    /**
     * 玩家主动移除一项：删队列项**并**记入拒绝名单，防止自动研究加回来。
     *
     * <p>与 {@link #remove(String)} 的区别：后者是纯数据结构操作
     * （自动清理、重排时用），不表达玩家意图；本方法表达意图。</p>
     *
     * @return {@code true} 表示确实删掉了队列项
     */
    /** 先记录显式拒绝，供批量取消在同步回调前冻结全部玩家意图。 */
    public void rejectByPlayer(String nodeId) {
        if (nodeId != null && !nodeId.isBlank()) {
            playerRejected.add(nodeId);
        }
    }

    public boolean removeByPlayer(String nodeId) {
        if (nodeId == null) {
            return false;
        }
        if (pendingRemoval.contains(nodeId)) {
            return false;   // 取消中：等 confirmRemoval
        }
        boolean removed = entries.remove(nodeId) != null;
        // 即使队列里本来就没有它，也要记拒绝：玩家打出 remove 就是表达「我不要」，
        // 而自动研究可能正打算在下一轮加它进来。
        rejectByPlayer(nodeId);
        return removed;
    }

    /**
     * 玩家主动加入一项：从拒绝名单里解除，然后入队。
     *
     * @return 同 {@link #add(String, UUID, UUID)}
     */
    public boolean addByPlayer(String nodeId, @Nullable UUID addedBy, @Nullable UUID ownerAtEnqueue) {
        if (nodeId == null) {
            return false;
        }
        // 玩家既然主动加，就说明之前的拒绝作废。
        playerRejected.remove(nodeId);
        return add(nodeId, addedBy, ownerAtEnqueue);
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
     * 存档快照：全部队列项（按 {@code sequence} 升序）。
     *
     * <p>与 {@link #entries()} 等价，但语义不同：本方法的用途是<b>落盘</b>，
     * 所以它明确要求「顺序必须保留」—— 存档里丢了顺序，玩家的计划表就变成了
     * 一堆无序条目，而「队列顺序即玩家意图顺序」是本设计的地基（AD-15 §2.2）。</p>
     *
     * @return 不可变副本，有序
     */
    public List<QueueEntry> toPersistList() {
        return entries();
    }

    /**
     * 玩家主动清空队列：<b>清空 + 暂停自动研究</b>（裁决 2026-12-04）。
     *
     * <h2>为什么它不是 {@link #clear()} 的默认行为</h2>
     * <p>{@code clear()} 也会被非玩家意图的路径调用（核心被拆、队列被重置）。
     * 那时顺手暂停自动研究是错误的：玩家盖了个新核心，系统从此不再自动填充，
     * 而他没有做任何「我不想自动了」的表达。</p>
     *
     * <p>所以拆分：{@link #clear()} 保持纯数据结构语义，
     * 本方法才表达玩家的「全部不要了，别再自动加」。</p>
     *
     * <h2>为什么<b>不</b>把节点写进 {@link #playerRejected}</h2>
     * <p>那是「拒绝某个具体节点」的语义，粒度是单个节点。
     * 清空是「这一批我不要了」，粒度是整队。混用会让恢复变成一个不可能的任务：
     * 玩家得逐个知道哪些节点曾被写进拒绝名单（那是他从未见过的内部数据）。</p>
     *
     * @return 被移除的项数
     */
    public int clearByPlayer() {
        int before = this.entries.size();
        clear();
        this.autoResearchPaused = true;
        return before;
    }

    /**
     * 从存档恢复。
     *
     * <h2>三件事必须做对</h2>
     * <ol>
     *   <li><b>整表替换，不是追加</b>：本方法先清空现有内容。读档发生在新对象上，
     *       但若将来有人在「运行中重载」时调它，追加会造出重复项 —— 而
     *       {@link #add} 的去重会让后一半静默消失，症状是「一半任务不见了」。</li>
     *   <li><b>恢复 {@code nextSequence}</b>：不恢复会让新入队的项拿到与历史项相同的序号，
     *       而序号是「谁先排的」的唯一证据。取「最大序号 + 1」。</li>
     *   <li><b>跳过坏项、不整批失败</b>：一条被手改坏的记录不该让玩家的整个队列消失。</li>
     * </ol>
     *
     * <p><b>不恢复 {@code pendingRemoval}</b>：那是运行期事实（{@code AUTO_UPGRADE_QUEUE_DESIGN} §6.2），
     * 重启后由「活动任务槽是否为空」重新推出。把它存进盘里只会造出一个
     * 永远等不到确认的僵尸标记 —— 玩家重启后再也删不掉那一项。</p>
     *
     * <p><b>不恢复 {@code playerRejected}</b>：它表达「本次会话的意图」，理由见该字段的注释。</p>
     *
     * @param restored 恢复出来的条目（可为 {@code null} / 空，等价于「存档里没有队列」）
     * @return 实际恢复的条数
     */
    public int restore(List<QueueEntry> restored) {
        this.entries.clear();
        this.pendingRemoval.clear();
        if (restored == null || restored.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (QueueEntry entry : restored) {
            if (entry == null || entry.nodeId() == null || entry.nodeId().isBlank()) {
                continue;   // 坏项：跳过。一条手工改坏的记录不该让整张表消失。
            }
            if (this.entries.containsKey(entry.nodeId())) {
                continue;   // 重复 id：保留先出现的那个（与 add 的去重语义一致）
            }
            this.entries.put(entry.nodeId(), entry);
            count++;
        }
        // 序号必须越过所有已恢复项，否则新入队的项会与历史项撞号。
        long max = -1L;
        for (QueueEntry entry : this.entries.values()) {
            max = Math.max(max, entry.sequence());
        }
        this.nextSequence = max + 1L;
        return count;
    }

    /**
     * 把一个队列项沿当前顺序移动一格（{@code -1} 上移 / {@code +1} 下移）。
     *
     * <h2>实现方式：交换相邻两项的 {@code sequence}</h2>
     * <p>{@link QueueEntry} 是不可变 record，所以「交换」只能重建两个项并替换回 map。
     * 其余字段（{@code nodeId} / {@code addedBy} / {@code ownerAtEnqueue}）原样带过去 ——
     * 移动只表达「顺序变了」，绝不改变「这是谁的项」「入队时谁是所有者」。</p>
     *
     * <h2>为什么交换 sequence 而不是新增一个 order 字段（裁决）</h2>
     * <p>新增字段会让「哪个才是排序权威」变成两份真相，而两份真相迟早不一致
     * （典型症状：面板按 A 排序、调度器按 B 排序，于是玩家拖到的位置与实际执行顺序不同）。
     * 交换 sequence 保住了「排序键唯一」这条不变量。</p>
     * <p>代价是 {@code sequence} 不再是入队时刻的严格证据 —— 这一点已在
     * {@link #nextSequence} 的注释里写明，并由裁决接受。</p>
     *
     * <h2>三条拒绝规则</h2>
     * <ol>
     *   <li><b>不存在</b> → {@code false}。队列里没有这个 id 时移动没有意义。</li>
     *   <li><b>正在取消（{@code pendingRemoval}）</b> → {@code false}。
     *       这一项即将被删除，移动它会让玩家误以为还能操作它；
     *       更实际的理由是它可能正等着 AE2 回调，任何额外状态变更都只是噪音。</li>
     *   <li><b>已到边界</b>（第一项上移 / 最后一项下移）→ {@code false}。
     *       返回 {@code false} 而不是静默成功，让调用方能给出「已经在最前/最后」的提示。</li>
     * </ol>
     *
     * <h2>为什么活动合成项<b>允许</b>移动</h2>
     * <p>合成单是通过 {@code nodeId} 与队列项关联的（{@code CraftTicket.nodeId()}），
     * 而移动只改 {@code sequence}、不改 {@code nodeId}，所以关联不变。
     * 更要紧的是：调度器在活动槽被占用时<b>一律产出 {@code Wait}</b>
     * （{@code QueuePlanner} ③-2），所以顺序变化不会让它在合成中途提交第二单。
     * 因此「可移动」是安全的，而「可删除」不是 —— 后者会切断产物的归属。</p>
     *
     * @param nodeId 要移动的节点 id（{@code null} 返回 {@code false}）
     * @param delta  负数表示上移，正数表示下移；{@code 0} 或绝对值 &gt; 1 时按
     *               「任意方向只移动一格」处理（GUI 只有上下两个按钮，不做任意跳转 ——
     *               那需要额外定义「插入位置」的语义，而第一版没有拖拽）
     * @return 顺序真的变了为 {@code true}；不存在 / 待移除 / 到边界均为 {@code false}
     */
    public boolean move(@Nullable String nodeId, int delta) {
        if (nodeId == null || delta == 0) {
            return false;
        }
        if (this.pendingRemoval.contains(nodeId)) {
            return false;   // 待移除的项不允许移动（裁决）
        }
        QueueEntry moving = this.entries.get(nodeId);
        if (moving == null) {
            return false;
        }
        // 用与 entries() 相同的排序规则取当前顺序，找到相邻项。
        // 不直接用 entries() 的返回值去找下标 —— 它是副本，而下标要对应到
        // 「当前顺序里的邻居」，两者必须来自同一份数据。
        List<QueueEntry> ordered = new ArrayList<>(this.entries.values());
        ordered.sort(Comparator.comparingLong(QueueEntry::sequence));

        int index = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).nodeId().equals(nodeId)) {
                index = i;
                break;
            }
        }
        if (index < 0) {
            return false;   // 理论不可达：entries 里有它，ordered 是它的拷贝
        }
        // 方向归一化：只移动一格。上移 = 与 index-1 交换，下移 = 与 index+1 交换。
        int target = delta < 0 ? index - 1 : index + 1;
        if (target < 0 || target >= ordered.size()) {
            return false;   // 已在边界
        }

        QueueEntry neighbour = ordered.get(target);
        long movingSeq = moving.sequence();
        long neighbourSeq = neighbour.sequence();

        // 交换 sequence，其余字段原样保留（见类注释：移动不改变归属）。
        this.entries.put(moving.nodeId(), new QueueEntry(
                moving.nodeId(), neighbourSeq, moving.addedBy(), moving.ownerAtEnqueue()));
        this.entries.put(neighbour.nodeId(), new QueueEntry(
                neighbour.nodeId(), movingSeq, neighbour.addedBy(), neighbour.ownerAtEnqueue()));

        // 交换后可能出现「新换来的序号 >= nextSequence」吗？不会：
        // 两个序号都来自既有项，而 nextSequence 恒大于所有已分配过的值。
        // 所以这里不需要调整 nextSequence。
        return true;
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
