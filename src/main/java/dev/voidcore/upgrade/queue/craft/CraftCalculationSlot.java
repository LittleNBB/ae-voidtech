package dev.voidcore.upgrade.queue.craft;

import java.util.Objects;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 「一台核心最多一次进行中的合成计算」的槽位。
 *
 * <h2>为什么需要这个槽位（而不是只靠 {@link CraftTicketRegistry}）</h2>
 * <p>{@link CraftTicketRegistry} 管的是<b>已经提交给 AE2 的单</b>（有 link、有 craftId）。
 * 而真实提交是两段式的：</p>
 * <pre>
 * ① {@code beginCraftingCalculation(...)} → 立刻返回 Future（后台线程算）
 * ② 若干 tick 后 Future 完成 → 在服务端主线程 {@code submitJob(...)} → 得到 link
 * </pre>
 * <p>第 ② 段完成之前，AE2 那边<b>还没有任何单</b>，所以活动槽是空的；但调度器每 20 tick
 * 就会再算一轮，若没有这道槽位，它会在计算还没回来时反复
 * {@code beginCraftingCalculation} —— 一次排队排出一串同款计算，
 * 而每一个计算都在模拟同一份材料，谁先回来谁就可能被提交。</p>
 *
 * <h2>token 是「过期作废」的唯一依据</h2>
 * <p>异步计算的返回值不属于「当前这一轮」：区块卸载、方块被拆、队列项被删、
 * 玩家换人 —— 这些事件之后，那个 Future 仍可能正常完成并交回一份<b>看起来完全合法</b>的
 * {@code ICraftingPlan}。把它当成结果提交，就是替一个已经消失的意图下单。</p>
 * <p>所以每次 {@link #begin} 都会分配一个<b>单调递增</b>的 {@code token}，
 * 提交前必须用 {@link #isCurrent(long)} 复核。任何一次生命周期结束
 * （{@link #forceCancel()}）都会把槽清空，于是迟到的完成结果
 * {@code isCurrent} 永远为 {@code false} —— 过期不是靠「记得检查某个 boolean」，
 * 而是靠「那个 token 已经不是当前 token」。</p>
 *
 * <h2>零 Minecraft 依赖</h2>
 * <p>只用 {@code java.util.*} 与 {@link UUID}，因此「唯一性 / 过期 / 释放」这三条
 * 最容易写错的规则可以在零 MC 的 test 源集里被穷举测试。
 * AE2 的 {@code Future} / {@code ICraftingPlan} 一律留在
 * {@link CoreCraftingRequester} 那一层，不进本类。</p>
 *
 * <h2>线程模型</h2>
 * <p>只在服务端主线程读写。Future 在后台线程完成，但本类不被那个线程触碰 ——
 * 完成态由主线程 tick 用 {@code isDone()} 轮询，这也是 AE2 自己
 * （{@code MultiCraftingTracker}）的用法。</p>
 */
public final class CraftCalculationSlot {

    /**
     * 一次进行中的计算。
     *
     * @param token       本次计算的序号，用于判定「这个完成结果还是不是当前的」
     * @param nodeId      为哪个队列项算的
     * @param itemId      算的是什么物品
     * @param amount      请求的数量（在真正提交前会按 ME 侧缺口重新确认）
     * @param ownerId     发起时核心的所有者（{@code null} = 当时读不到所有者）
     * @param sequence    发起时队列项的序号（节点被删后重新入队会换号，因此它能识破「换了一条」）
     * @param startedTick 发起时刻的游戏 tick（超时保护用）
     * @param gridIdentity 发起时<b>那个</b>网格的身份（提交时必须还是同一个）
     */
    public record Attempt(long token, String nodeId, String itemId, long amount,
                          @Nullable UUID ownerId, long sequence, long startedTick,
                          @Nullable Object gridIdentity) {

        public Attempt {
            Objects.requireNonNull(nodeId, "nodeId 不能为空");
            Objects.requireNonNull(itemId, "itemId 不能为空");
            if (amount <= 0L) {
                throw new IllegalArgumentException("amount 必须 > 0，实际 " + amount);
            }
        }

        /** 供日志：一行描述。 */
        public String describe() {
            return "#" + token + " " + amount + "x " + itemId + "（队列项 " + nodeId + "）";
        }
    }

    /** 当前进行中的计算；没有则 {@code null}。 */
    @Nullable
    private Attempt current;

    /**
     * 已分配过的最大 token。
     *
     * <p>只增不减：即使槽被清空，下一次 {@link #begin} 也会拿到一个更大的号，
     * 于是「上一轮迟到的 Future」永远不会被误认为当前计算。</p>
     */
    private long lastToken;

    /** 是否有计算在进行中。 */
    public boolean hasPending() {
        return current != null;
    }

    /** 当前进行中的计算；没有则 {@code null}。 */
    @Nullable
    public Attempt current() {
        return current;
    }

    /** 当前计算的 token；没有则 {@code -1}（不会与任何真实 token 相等）。 */
    public long currentToken() {
        return current == null ? -1L : current.token();
    }

    /**
     * 占用槽位并分配一个新 token。
     *
     * @return 新的 {@link Attempt}；<b>槽已被占用时返回 {@code null}</b>
     *         （调用方据此「不并行」，而不是覆盖掉上一轮）
     */
    @Nullable
    public Attempt begin(String nodeId, String itemId, long amount,
                         @Nullable UUID ownerId, long sequence, long startedTick,
                         @Nullable Object gridIdentity) {
        if (current != null) {
            return null;
        }
        long token = ++lastToken;
        current = new Attempt(token, nodeId, itemId, amount, ownerId, sequence,
                startedTick, gridIdentity);
        return current;
    }

    /** 这个 token 是否<b>仍然是</b>当前计算。 */
    public boolean isCurrent(long token) {
        return current != null && current.token() == token;
    }

    /**
     * 释放槽位（计算已经得出结果、无论成功失败）。
     *
     * @return 被释放的 {@link Attempt}；token 不是当前的时返回 {@code null}
     *         （那说明这是迟到的旧结果，调用方必须丢弃它）
     */
    @Nullable
    public Attempt release(long token) {
        if (!isCurrent(token)) {
            return null;
        }
        Attempt released = current;
        current = null;
        return released;
    }

    /**
     * 强制作废当前计算（生命周期结束 / 方块被拆 / 队列项被删）。
     *
     * <p><b>它不取消 Future 本身</b> —— 那是 {@link CoreCraftingRequester} 的事，
     * 因为 {@code Future} 是 AE2/MC 侧的持有物，不在本类里。本类只保证
     * 「即使那个 Future 之后完成了，也不会被当成当前结果」。</p>
     *
     * @return 被作废的 {@link Attempt}；本来就空时返回 {@code null}
     */
    @Nullable
    public Attempt forceCancel() {
        Attempt cancelled = current;
        current = null;
        return cancelled;
    }

    /** 清空（世界卸载）。与 {@link #forceCancel()} 同义，但语义更明确。 */
    public void clear() {
        current = null;
    }

    /** 供日志 / 面板：一行状态。 */
    public String describe() {
        Attempt a = current;
        return a == null ? "无进行中的合成计算" : "合成计算中：" + a.describe();
    }
}
