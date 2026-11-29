package dev.voidcore.upgrade.queue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@link QueueContext} 的<b>可编程内存实现</b>——测试辅助类，不是测试类。
 *
 * <h2>它守护什么</h2>
 * <p>{@link QueuePlanner} 的全部输入都来自这一个接口。把它做成「一堆可以直接摆的字段」，
 * 才能把「前置未满足」「缺料」「换了主人」「有活动任务」这些世界状态<b>逐条</b>摆成孤立场景，
 * 从而断言 planner 在每种组合下给出哪一个动作、哪一条阻塞原因。</p>
 *
 * <p>默认值刻意选成「最平静的世界」：不暂停、节点全部 {@link NodeState#VALID}、
 * 没买过、所有者没变、{@code not} 没成立、前置全满足、<b>付不起</b>、没有缺口、
 * 什么缺口都造不出来（{@link #craftableItemIds} 默认空）、没有活动任务、CPU 不冷却。
 * 于是每个测试只需要打开它真正关心的那几个开关，其余条件不会偷偷参与决策。</p>
 *
 * <p>注意 {@code affordable} 默认空：一个没被显式声明为「付得起」的节点会被求值成
 * {@link QueueStatus#BLOCKED_MATERIALS}。这是刻意的 —— 材料够不够是关于世界的断言，
 * 让测试显式写出来。</p>
 *
 * <h2>{@link #callLog}：为什么需要一个调用日志</h2>
 * <p>「活动项不做任何普通推导」「暂停时连 isPurchased 都不问」这两条契约<b>只体现在调用序列里</b>，
 * 无法从返回值观察到（返回值看起来都合理，只是多算了一次）。日志让这些
 * 「命中即停」的保证变成可断言的：{@code assertFalse(ctx.has("nodeStateOf"))}。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只用 {@code java.util}，可以直接跑在零 MC 的 test 源集里。</p>
 */
class FakeQueueContext implements QueueContext {

    /**
     * 被调用过的方法名，按调用顺序追加。只记方法名（参数差异在这一层不影响断言），
     * 需要参数时看 {@link #lastOwnerChangedQuery}。
     */
    final List<String> callLog = new ArrayList<>();

    // =====================================================================================
    // 可编程状态：测试直接摆数据（public 字段比 builder 更短、读起来也更直）
    // =====================================================================================

    /** 全局暂停原因；默认 {@link PauseCause#NONE}（不暂停）。 */
    PauseCause globalPause = PauseCause.NONE;

    /** 节点形态；未登记的 id 一律按 {@link NodeState#VALID}。 */
    final Map<String, NodeState> nodeStates = new LinkedHashMap<>();

    /** 已购买的节点 id。 */
    final Set<String> purchased = new LinkedHashSet<>();

    /** 所有者已变更的节点 id。 */
    final Set<String> ownerChangedIds = new LinkedHashSet<>();

    /** {@code not} 排除条件成立（永久不可满足）的节点 id。 */
    final Set<String> permanentlyBlockedIds = new LinkedHashSet<>();

    /** 节点 id → 第一个未满足的前置 id（不在表里 = 前置全满足，即 OR 组已被别的分支满足）。 */
    final Map<String, String> unmetPrereq = new LinkedHashMap<>();

    /** 此刻付得起的节点 id。 */
    final Set<String> affordable = new LinkedHashSet<>();

    /** 节点 id → 缺口清单（不在表里 = 空缺口）。 */
    final Map<String, List<ItemRequirement>> gaps = new LinkedHashMap<>();

    /** 能被 AE 合成出来的物品 id（不在集合里 = 造不出来）。默认空。 */
    final Set<String> craftableItemIds = new LinkedHashSet<>();

    /** 活动任务；默认 {@code null}（没有单在跑）。 */
    ActiveCraft activeCraft;

    /** 合成 CPU 是否冷却中；默认 {@code false}。 */
    boolean cpuCoolingDown;

    /** 最近一次 {@link #ownerChanged(QueueEntry)} 收到的队列项（验证内核传的是整项而不是 nodeId）。 */
    QueueEntry lastOwnerChangedQuery;

    // =====================================================================================
    // 链式设置（返回 this，让测试写成一行「摆好世界」）
    // =====================================================================================

    FakeQueueContext pause(PauseCause cause) {
        this.globalPause = cause == null ? PauseCause.NONE : cause;
        return this;
    }

    FakeQueueContext state(String nodeId, NodeState state) {
        nodeStates.put(nodeId, state);
        return this;
    }

    FakeQueueContext purchase(String... nodeIds) {
        purchased.addAll(List.of(nodeIds));
        return this;
    }

    FakeQueueContext changeOwner(String... nodeIds) {
        ownerChangedIds.addAll(List.of(nodeIds));
        return this;
    }

    FakeQueueContext blockPermanently(String... nodeIds) {
        permanentlyBlockedIds.addAll(List.of(nodeIds));
        return this;
    }

    FakeQueueContext unmet(String nodeId, String prereqNodeId) {
        unmetPrereq.put(nodeId, prereqNodeId);
        return this;
    }

    FakeQueueContext afford(String... nodeIds) {
        affordable.addAll(List.of(nodeIds));
        return this;
    }

    FakeQueueContext gap(String nodeId, ItemRequirement... requirements) {
        gaps.put(nodeId, List.of(requirements));
        return this;
    }

    FakeQueueContext craftable(String... itemIds) {
        craftableItemIds.addAll(List.of(itemIds));
        return this;
    }

    FakeQueueContext active(ActiveCraft craft) {
        this.activeCraft = craft;
        return this;
    }

    FakeQueueContext cooling() {
        this.cpuCoolingDown = true;
        return this;
    }

    // =====================================================================================
    // 日志断言辅助
    // =====================================================================================

    /** 某个方法是否被调用过。 */
    boolean has(String methodName) {
        return callLog.contains(methodName);
    }

    // =====================================================================================
    // QueueContext 的 11 个方法（只回答、无副作用；每次调用都记账）
    // =====================================================================================

    @Override
    public PauseCause globalPause() {
        callLog.add("globalPause");
        return globalPause;
    }

    @Override
    public NodeState nodeStateOf(String nodeId) {
        callLog.add("nodeStateOf");
        return nodeStates.getOrDefault(nodeId, NodeState.VALID);
    }

    @Override
    public boolean isPurchased(String nodeId) {
        callLog.add("isPurchased");
        return purchased.contains(nodeId);
    }

    @Override
    public boolean ownerChanged(QueueEntry entry) {
        callLog.add("ownerChanged");
        lastOwnerChangedQuery = entry;
        return ownerChangedIds.contains(entry.nodeId());
    }

    @Override
    public boolean permanentlyBlocked(String nodeId) {
        callLog.add("permanentlyBlocked");
        return permanentlyBlockedIds.contains(nodeId);
    }

    @Override
    public String firstUnmetPrerequisite(String nodeId) {
        callLog.add("firstUnmetPrerequisite");
        // 返回 null = 前置全满足。这里直接复用 Map 的 null 语义，不需要额外哨兵。
        return unmetPrereq.get(nodeId);
    }

    @Override
    public boolean canAffordNow(String nodeId) {
        callLog.add("canAffordNow");
        return affordable.contains(nodeId);
    }

    @Override
    public List<ItemRequirement> missingFor(String nodeId) {
        callLog.add("missingFor");
        return gaps.getOrDefault(nodeId, List.of());
    }

    @Override
    public boolean canCraft(ItemRequirement gap) {
        callLog.add("canCraft");
        return craftableItemIds.contains(gap.itemId());
    }

    @Override
    public ActiveCraft activeCraft() {
        callLog.add("activeCraft");
        return activeCraft;
    }

    @Override
    public boolean cpuCoolingDown() {
        callLog.add("cpuCoolingDown");
        return cpuCoolingDown;
    }
}
