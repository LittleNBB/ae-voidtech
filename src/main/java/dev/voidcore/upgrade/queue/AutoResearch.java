package dev.voidcore.upgrade.queue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 自动研究：把「玩家点一下」变成「系统自动跑完」。
 *
 * <h2>它是什么，不是什么</h2>
 * <p><b>不是自动决策路线</b>。它不替玩家选先买哪个节点 —— 那是升级树本身（前置关系）决定的。
 * 它只做一件事：<b>把「当前可买且尚未拥有」的节点自动加进队列</b>，
 * 然后复用已有的 {@link QueuePlanner} 去执行。</p>
 *
 * <p>这与参考实现 OmniSequence 的定位一致（文档 10 §9.1）：
 * 「决定研究什么 = 玩家；排队 / 抽料 / 补料 / 判定完成 = 系统」。
 * 区别在于 void-core 的升级树本身就是 DAG，玩家买什么由前置关系约束，
 * 所以「自动入队」不会导致乱买 —— 不可买的东西队列也不会执行它。</p>
 *
 * <h2>为什么需要上限</h2>
 * <p>一次把 142 个节点全塞进队列会让界面无法阅读，也会让玩家失去控制感。
 * 所以每次只补到 {@code maxQueueSize} 为止（默认 8）。
 * 更重要的理由是：<b>队列顺序就是玩家意图顺序</b>（AD-15 §2.2），
 * 自动堆满等于抹掉这个语义。</p>
 *
 * <h2>为什么它必须是纯函数</h2>
 * <p>本类不 import 任何 MC 类型，只接收「哪些节点可买」这个事实，返回「该加哪些」。
 * 于是「自动入队会不会加错」可以被穷举测试，而不是靠实机观察。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：可进 {@code test} 源集。</p>
 */
public final class AutoResearch {

    private AutoResearch() {
        // 纯静态工具类
    }

    /** 默认队列上限。 */
    public static final int DEFAULT_MAX_QUEUE_SIZE = 8;

    /**
     * 一个候选节点的<b>排序依据</b>（只有决定顺序的三个字段）。
     *
     * <p><b>为什么不直接传 {@code UpgradeNode}</b>：那会让本包依赖
     * {@code dev.voidcore.upgrade} 包的 record，而那个 record 有 17 个字段、
     * 且随时可能加字段。排序只需要三个数，传三个数就够了 ——
     * 也让「顺序规则」这件事在测试里可以被穷举，而不必构造完整节点。</p>
     *
     * @param nodeId  节点 id（<b>仅用于消除不确定性</b>，不赋予游戏含义）
     * @param eraRank 时代等级（{@code UpgradeNode#eraRank()}，root 为 0）
     * @param layer   层级（{@code UpgradeNode#layer()}，越大越靠后）
     */
    public record Candidate(String nodeId, int eraRank, int layer) {
        public Candidate {
            nodeId = nodeId == null ? "" : nodeId;
        }
    }

    /**
     * 按「时代 → 层级 → id」排序候选集（用户裁决 2026-12-04）。
     *
     * <h2>为什么是这个顺序</h2>
     * <ol>
     *   <li><b>时代升序</b>：时代是硬门禁，未到时代根本买不了 —— 先买当代是唯一合理的推进；</li>
     *   <li><b>层级升序</b>：同一时代内，低层是基础、高层是上层建筑；
     *       {@code layer} 字段本来就在表达这件事；</li>
     *   <li><b>id 字典序兜底</b>：同代同层没有「谁更该先买」的客观依据，
     *       而<b>不确定性</b>是不可接受的 —— 每轮心跳若给出不同的顺序，
     *       玩家会看到队列莫名其妙地变序。</li>
     * </ol>
     *
     * <h2>为什么 id 只当兜底（这是刻意的边界）</h2>
     * <p>id 是英文小写串，<b>玩家完全看不到</b>（界面上显示的是翻译名）。
     * 拿它当产品规则会让「为什么先买这个」无法向玩家解释。
     * 但它作为「最后一层 tie-break」是安全的：它唯一的职责是让排序<b>确定</b>，
     * 而不是让排序<b>有意义</b>。</p>
     *
     * <h2>为什么不复用 {@code TreeLayout} 的顺序</h2>
     * <p>那是<b>绘制</b>用的分层 DAG 重心法 + 保序回归，目标是「连线不交叉」。
     * 让购买顺序依赖它，等于让「好不好看」决定「先买什么」——
     * 而且每次调整布局算法都会悄悄改变购买行为。</p>
     *
     * <h2>排序只影响首次填充</h2>
     * <p>本方法只决定 {@link #plan} 的入参顺序，也就是「新加进队列的那些项按什么顺序追加」。
     * 它<b>绝不重排队列里已有的项</b> —— 玩家手动调过的顺序不能被系统推翻
     * （见 {@code PowerCoreBlockEntity#tickAutoResearch} 的入队逻辑：
     * 已有的项在 {@code alreadyQueued} 里，根本不会进入 {@link #plan} 的输出）。</p>
     *
     * @param candidates 候选（可为 {@code null}，返回空列表）
     * @return 排好序的新列表（保持全部元素，只改顺序）
     */
    public static List<Candidate> order(List<Candidate> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return List.of();
        }
        List<Candidate> sorted = new ArrayList<>(candidates);
        sorted.sort(Comparator
                .comparingInt(Candidate::eraRank)
                .thenComparingInt(Candidate::layer)
                .thenComparing(Candidate::nodeId, Comparator.naturalOrder()));
        return List.copyOf(sorted);
    }

    /**
     * 规划本轮该自动加进队列的节点。
     *
     * <h2>五道门（逐条对应「为什么不能加」）</h2>
     * <ol>
     *   <li><b>已拥有</b> → 不加。买了还加是重复消费。</li>
     *   <li><b>已在队列里</b> → 不加。重复入队会让玩家看到两个一样的条目。</li>
     *   <li><b>不在候选集里</b> → 不加。候选集由调用方算出（未解锁 / 前置未满足的都排除）。</li>
     *   <li><b>已达上限</b> → 不加。见类注释。</li>
     *   <li><b>被永久阻塞</b> → 不加。{@code permanentlyBlocked} 为真的节点
     *       （缺配方、被隔离、已禁用）加进去只会让队列永远卡着顶部的项。</li>
     * </ol>
     *
     * @param candidates        当前**可买且未拥有**的节点 id（按玩家想要的优先级排序）
     * @param alreadyQueued     已在队列里的节点 id
     * @param permanentlyBlocked 永久阻塞的节点 id（缺配方 / 隔离 / 禁用）
     * @param currentQueueSize  当前队列条目数
     * @param maxQueueSize      队列上限（≤0 时用 {@link #DEFAULT_MAX_QUEUE_SIZE}）
     * @return 本轮应加入的节点 id（保持 candidates 的顺序）；没有则空列表
     */
    public static List<String> plan(
            List<String> candidates,
            Set<String> alreadyQueued,
            Set<String> permanentlyBlocked,
            int currentQueueSize,
            int maxQueueSize) {
        Objects.requireNonNull(candidates, "candidates 不能为空");
        Objects.requireNonNull(alreadyQueued, "alreadyQueued 不能为空");
        Objects.requireNonNull(permanentlyBlocked, "permanentlyBlocked 不能为空");

        int limit = maxQueueSize <= 0 ? DEFAULT_MAX_QUEUE_SIZE : maxQueueSize;
        if (currentQueueSize >= limit) {
            return List.of();
        }

        int room = limit - currentQueueSize;
        // LinkedHashSet 去重但保序：candidates 里若意外重复，只取第一次出现的位置。
        Set<String> picked = new LinkedHashSet<>();
        for (String nodeId : candidates) {
            if (picked.size() >= room) {
                break;
            }
            if (nodeId == null || nodeId.isBlank()) {
                continue;
            }
            if (alreadyQueued.contains(nodeId)) {
                continue;
            }
            if (permanentlyBlocked.contains(nodeId)) {
                continue;
            }
            picked.add(nodeId);
        }
        return List.copyOf(new ArrayList<>(picked));
    }

    /**
     * 便利重载：不带阻塞集合。
     *
     * <p>保留它是为了让调用方在不关心阻塞时少写一个参数 —— 但
     * <b>生产路径应该用带 {@code permanentlyBlocked} 的版本</b>：不加那道门会让
     * 「缺配方的节点」被反复入队，玩家看到队列顶部永远是同一个买不了的东西。</p>
     */
    public static List<String> plan(
            List<String> candidates,
            Set<String> alreadyQueued,
            int currentQueueSize,
            int maxQueueSize) {
        return plan(candidates, alreadyQueued, Set.of(), currentQueueSize, maxQueueSize);
    }

    /**
     * 自动研究是否已经解锁。
     *
     * <h2>为什么这是一个独立能力位，而不是「队列有内容」的副作用</h2>
     * <p>「自动研究」必须是玩家<b>主动买下</b>的一项能力（升级树上的一个节点）。
     * 若把它做成「只要有队列就自动补」，玩家会在还没理解系统的时候
     * 发现队列自己长出了内容 —— 那不是便利，那是失控。</p>
     *
     * <p>用法：{@code UpgradeLevelData} 里查某个能力节点的等级 &gt; 0。
     * 本方法只做判定，不碰存储。</p>
     *
     * @param abilityLevel 该能力节点的当前等级（0 = 未解锁）
     */
    public static boolean isUnlocked(int abilityLevel) {
        return abilityLevel > 0;
    }
}
