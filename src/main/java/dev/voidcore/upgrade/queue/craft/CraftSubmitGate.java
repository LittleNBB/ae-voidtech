package dev.voidcore.upgrade.queue.craft;

import java.util.Objects;

import org.jetbrains.annotations.Nullable;

/**
 * 提交前复核：把「异步计算的结果还能不能提交」这件事变成可穷举的纯逻辑。
 *
 * <h2>为什么必须有一道复核（异步计算带来的全部风险都集中在这里）</h2>
 * <p>{@code beginCraftingCalculation} 返回的是一个在<b>后台线程</b>跑的 Future，
 * 它算完之后交回的 {@code ICraftingPlan} 看起来永远「完全合法」：
 * 非模拟、有 finalOutput、数量也说得过去。但那份计划是在<b>过去的某一刻</b>
 * 基于<b>当时的世界</b>算出来的。从发起到算完之间，下面每一件事都可能已经变了：</p>
 * <ul>
 *   <li>核心被拆掉 / 区块卸载 / 世界卸载 —— 这个核心已经不该再下单；</li>
 *   <li>ME 网格断了（线缆被拆）—— 材料在哪里都说不清；</li>
 *   <li>队列项被玩家删了、或者删掉后重新入队（换了一个 sequence）——
 *       这是<b>另一条意图</b>，不是当初发起的那一条；</li>
 *   <li>核心换了主人 —— 不替已经无关的人花料；</li>
 *   <li>缓冲区里还有没转存的产物 —— 新产物会与旧产物混账，再也说不清归属；</li>
 *   <li>缓冲区放不下这一单的最终产物 —— AE2 会丢弃装不下的部分；</li>
 *   <li>ME 侧缺口变了（材料被别处抽走一部分，或者被喂进来一部分）——
 *       实际要造的数量已经不是当初那个；</li>
 *   <li>计算结果是<b>模拟</b>（缺料时段最真实的情况）—— AE2 的
 *       {@code submitJob} 会直接返回 {@code INCOMPLETE_PLAN}，但更糟的是
 *       我们若自己不看这个标志，就会把「缺料」误当成「已下单」。</li>
 * </ul>
 * <p>每一条单独看都「不太可能」，但它们的共同后果是同一个：
 * <b>为一条已经不成立的意图，在别人的网络上扣一批料</b>。所以复核不做抽样、
 * 不做「大部分情况没问题就放行」—— 全部条件都必须当场成立。</p>
 *
 * <h2>为什么复核在纯 JDK 层</h2>
 * <p>这些条件全都是「一个数字 / 一个布尔 / 一段字符串」，而它们的组合分支是
 * 最容易写错、也最难在游戏里复现的部分（要制造「计算期间队列项被删」这种时序）。
 * 把它们抽成本类之后，14 种拒绝理由可以被逐一测到，
 * {@link CoreCraftingRequester} 那一层只剩「问 AE2 要几个布尔」。
 *
 * <h2>零 Minecraft 依赖</h2>
 * <p>不 import 任何 {@code appeng.*} / {@code net.minecraft.*}。
 * {@link Decision} 的 {@link Reject} 也全是纯枚举，供日志直接使用。</p>
 */
public final class CraftSubmitGate {

    private CraftSubmitGate() {
    }

    /**
     * 拒绝理由。每一条都对应上面类注释里的一种「世界变了」。
     *
     * <p><b>为什么不做成 boolean</b>：日志里写「提交被拒」毫无价值，
     * 而写「队列项 B 在计算期间被删了」能立刻让人知道该看什么。
     * 这些理由同时是<span style="text-decoration:underline">测试用例的名字</span>。</p>
     */
    public enum Reject {
        /** 没有任何计算在进行（不该发生，说明调用顺序错了）。 */
        NO_PENDING_CALCULATION,
        /** 这个完成结果属于一次已经被作废的计算（区块卸载 / 方块被拆 / 队列项被删）。 */
        STALE_TOKEN,
        /** 核心已不存在 / 已进入移除流程。 */
        CORE_GONE,
        /** ME 网格不可用（离线 / 未接通 / 未 booted）。 */
        GRID_UNAVAILABLE,
        /**
         * 网格<b>节点</b>不处于活动状态（没电 / 频道不足）。
         *
         * <p>与 {@link #GRID_UNAVAILABLE} 分开报告：{@code getGrid() != null} 在
         * 「有网但没电」时仍成立，而那种网格上所有存储 I/O 都返回 0 ——
         * 若不单独判，就会把「网络没电」误读成「材料全缺」。
         * 两者对玩家的修复动作也不同（接线 vs 供电/腾频道）。</p>
         */
        NETWORK_INACTIVE,
        /**
         * 提交时的网格已经<b>不是</b>发起计算时那个网格。
         *
         * <p>线缆拆装、控制器更换、网络合并/分裂都会换一个新的 {@code Grid}。
         * 旧计划是按<b>另一个网络的库存</b>算出来的，交到新网络上会按新库存扣料。</p>
         */
        GRID_CHANGED,
        /**
         * 前置组已不满足，或 {@code not} 排除条件在计算期间成立了。
         *
         * <p>异步计算跨几十 tick，期间 {@code /reload} 可能改掉数据包。
         * 这一单的存在前提已经不成立，算完了也不该提交。</p>
         */
        PREREQUISITE_LOST,
        /** 队列里已经没有这一项了（玩家删了它）。 */
        QUEUE_ENTRY_GONE,
        /** 队列项还在，但已经不是当初那一条（删掉后重新入队 → sequence 变了）。 */
        QUEUE_ENTRY_REPLACED,
        /** 核心所有者已变更（或当初读不到所有者）。 */
        OWNER_CHANGED,
        /** 本轮生命周期的恢复流程尚未完成 —— 连「旧单是否还在跑」都不知道，不能提交新单。 */
        RECOVERY_INCOMPLETE,
        /** 产物缓冲区非空：新产物会与旧产物混账，永远说不清哪件属于哪一单。 */
        INGEST_BUFFER_NOT_EMPTY,
        /** 缓冲区放不下这一单的<b>最终产物</b>（AE2 会丢弃装不下的部分）。 */
        NO_CAPACITY_FOR_OUTPUT,
        /** 计算结果是模拟（有缺料），不是可执行的计划。 */
        PLAN_IS_SIMULATION,
        /** 计划的最终产物不是我们要造的那件东西。 */
        PLAN_OUTPUT_MISMATCH,
        /** 计划产出的数量<b>少于</b>我们要造的数量（少造 = 材料还是不够）。 */
        PLAN_AMOUNT_MISMATCH,
        /** ME 侧的缺口已经消失（材料在计算期间被喂进来了）—— 这一单不必下了。 */
        GAP_GONE,
        /** ME 侧的缺口变了（数量不同）—— 以计算时的数量下单会多扣或少造。 */
        GAP_CHANGED;

        /** 这个拒绝是否属于「世界确实变了」，因而值得重试（而不是配置/实现错误）。 */
        public boolean retryable() {
            return this == GRID_UNAVAILABLE
                    || this == NETWORK_INACTIVE
                    || this == GRID_CHANGED
                    || this == RECOVERY_INCOMPLETE
                    || this == INGEST_BUFFER_NOT_EMPTY
                    || this == NO_CAPACITY_FOR_OUTPUT
                    || this == GAP_GONE
                    || this == GAP_CHANGED
                    || this == PLAN_IS_SIMULATION;
        }
    }

    /** 复核结论。 */
    public sealed interface Decision permits Decision.Submit, Decision.Denied {

        /** 可以提交。 */
        record Submit() implements Decision {
        }

        /**
         * 不许提交。
         *
         * @param reason 具体理由（直接进日志）
         */
        record Denied(Reject reason) implements Decision {
            public Denied {
                Objects.requireNonNull(reason, "reason 不能为空");
            }
        }
    }

    /** 预置的「可以提交」。 */
    public static final Decision SUBMIT = new Decision.Submit();

    /**
     * 复核一份计算结果能不能提交。
     *
     * <p><b>参数顺序即检查顺序</b>，从「最根本、最便宜」到「最细」：
     * 计算还在不在 → 核心还在不在 → 网格 → 队列项 → 所有者 → 恢复 → 缓冲区
     * → 计划本身 → 缺口。命中即停，所以日志里报出的永远是<b>最根本</b>的那条原因，
     * 而不是一堆互相掩盖的次要原因。</p>
     *
     * <p><b>为什么「缺口」排在最后</b>：它是唯一需要重新问一次 ME 库存的条件
     * （有真实代价），而前置条件都没过时问它毫无意义。</p>
     *
     * @param attemptToken          这次完成结果所属的 token
     * @param currentToken          槽位当前的 token（{@code -1} = 槽已空）
     * @param corePresent           核心仍然存在且未进入移除流程
     * @param gridAvailable         ME 网格可用（非 {@code null}）
     * @param networkActive         网格节点处于活动状态（{@code IGridNode#isActive()}）
     * @param sameGrid              提交时的网格与发起计算时是同一个
     * @param queueEntryPresent     队列里还有这个 nodeId
     * @param queueEntrySequence    队列项现在的 sequence（{@code -1} = 查不到）
     * @param attemptSequence       发起计算时那个队列项的 sequence
     * @param ownerMatches          当前所有者与发起时一致（且两者都非空）
     * @param recoveryCompleted     本轮生命周期的恢复流程已完成
     * @param prerequisitesOk       前置组仍全满足且未被永久排除
     * @param ingestBufferEmpty     产物缓冲区为空
     * @param canReserveForOutput   缓冲区能独立兜住 {@code planOutputAmount} 件产物
     * @param planSimulation        计划是模拟（缺料）
     * @param planOutputItemId      计划的最终产物 id（{@code null} = 取不到）
     * @param planOutputAmount      计划的最终产物数量（<b>可以大于</b> {@code plannedAmount}：
     *                              配方的一次产出常是若干件，见 ⑨ 的说明）
     * @param plannedItemId         我们要造的东西 id
     * @param plannedAmount         我们要造的数量（<b>发起计算时提出的原请求量</b>，
     *                              不是计划的产物量）
     * @param currentGapAmount      此刻 ME 侧还缺多少（{@code <= 0} = 已经够了）
     * @return {@link Decision.Submit} 或带理由的 {@link Decision.Denied}
     */
    public static Decision check(long attemptToken,
                                 long currentToken,
                                 boolean corePresent,
                                 boolean gridAvailable,
                                 boolean networkActive,
                                 boolean sameGrid,
                                 boolean queueEntryPresent,
                                 long queueEntrySequence,
                                 long attemptSequence,
                                 boolean ownerMatches,
                                 boolean recoveryCompleted,
                                 boolean prerequisitesOk,
                                 boolean ingestBufferEmpty,
                                 boolean canReserveForOutput,
                                 boolean planSimulation,
                                 @Nullable String planOutputItemId,
                                 long planOutputAmount,
                                 String plannedItemId,
                                 long plannedAmount,
                                 long currentGapAmount) {
        Objects.requireNonNull(plannedItemId, "plannedItemId 不能为空");

        // ---- ① 计算还是不是当前那一次 ----
        //
        // 顺序第一，因为它能一次性挡住「区块卸载 / 方块被拆 / 队列项被删」
        // 这些之后迟到的全部结果。currentToken == -1（槽已空）同样落在这里。
        if (attemptToken < 0L || currentToken != attemptToken) {
            return denied(attemptToken < 0L ? Reject.NO_PENDING_CALCULATION : Reject.STALE_TOKEN);
        }

        // ---- ② 核心还在 ----
        if (!corePresent) {
            return denied(Reject.CORE_GONE);
        }

        // ---- ③ 网格可用且是同一个、且节点活动 ----
        //
        // 三条分开判，因为对玩家的含义完全不同：
        //   · 没有网格      → 去接线；
        //   · 有网但没电    → 去供电 / 腾频道（这一条最容易被漏，因为 getGrid() 非 null）；
        //   · 网格换了      → 什么都不用做，我们等下一轮在新网络上重新算。
        // 没有网格/不活动都无法「重新确认缺口」（存储 I/O 会返回 0）。
        if (!gridAvailable) {
            return denied(Reject.GRID_UNAVAILABLE);
        }
        if (!networkActive) {
            return denied(Reject.NETWORK_INACTIVE);
        }
        if (!sameGrid) {
            return denied(Reject.GRID_CHANGED);
        }

        // ---- ④ 队列项还是原来那一条 ----
        //
        // 先判「在不在」，再判「是不是同一条」：两者对玩家的含义不同 ——
        // 前者是「你删了它」，后者是「你删了又加回来，那是一条新的意图」。
        if (!queueEntryPresent || queueEntrySequence < 0L) {
            return denied(Reject.QUEUE_ENTRY_GONE);
        }
        if (queueEntrySequence != attemptSequence) {
            return denied(Reject.QUEUE_ENTRY_REPLACED);
        }

        // ---- ⑤ 所有者没换人 ----
        if (!ownerMatches) {
            return denied(Reject.OWNER_CHANGED);
        }

        // ---- ⑥ 前置仍满足（数据包可能在计算期间被 reload）----
        if (!prerequisitesOk) {
            return denied(Reject.PREREQUISITE_LOST);
        }

        // ---- ⑦ 恢复已完成 ----
        //
        // 「本轮恢复已完成」是「旧单确实已经被 AE2 认领过」的证据。
        // 不满足时，活动槽可能是空的<b>但我们不知道</b>—— 此时提交就可能与一张
        // 还在 AE2 那边跑的旧单并行。这与 CraftTicketRegistry 的串行策略是同一条红线。
        if (!recoveryCompleted) {
            return denied(Reject.RECOVERY_INCOMPLETE);
        }

        // ---- ⑧ 缓冲区必须为空 ----
        if (!ingestBufferEmpty) {
            return denied(Reject.INGEST_BUFFER_NOT_EMPTY);
        }

        // ---- ⑨ 计划本身必须可执行 ----
        if (planSimulation) {
            return denied(Reject.PLAN_IS_SIMULATION);
        }
        if (planOutputItemId == null || !planOutputItemId.equals(plannedItemId)) {
            return denied(Reject.PLAN_OUTPUT_MISMATCH);
        }
        // 【少造不行，多造允许（2026-12 修正）】
        //
        // 少造必须拒绝：那意味着「这一轮的材料还是不够」，提交上去只是把一次失败
        // 变成一个看起来成功的单 —— 而产物不够，下一轮还要再来一次。
        //
        // 但<b>多造是 AE2 的正常行为，不是错误</b>：配方的一次产出可能是若干件
        // （1 原木 → 4 木板），于是「请求 1 件」的计划会给出 4 件。旧实现要求
        // 「恰好相等」，把这种计划一律判成 PLAN_AMOUNT_MISMATCH —— 结果是
        // <b>批量产出的材料永远造不出来</b>，队列卡在「缺材料」上再也不动。
        // 现在放宽成 `planOutputAmount &lt; plannedAmount` 才拒绝：真正必须守住的是
        // 「不能少造」，而多出来的那部分由产物缓冲区与容量预留（按 planOutputAmount
        // 计算）如实承接。活动单登记的也是 planOutputAmount，所以账目一致。
        if (planOutputAmount < plannedAmount) {
            return denied(Reject.PLAN_AMOUNT_MISMATCH);
        }

        // ---- ⑩ 缓冲区容量（按<b>实际的</b>最终产物数量）----
        //
        // 放在计划校验之后：容量是按 planOutputAmount 算的，先确认这个数字可信。
        if (!canReserveForOutput) {
            return denied(Reject.NO_CAPACITY_FOR_OUTPUT);
        }

        // ---- ⑪ ME 侧缺口仍然存在且数量未变 ----
        //
        // 缺口是「只算 ME 网络那一侧」的：背包里的材料不会被合成单用掉，
        // 拿它去抵消缺口只会让 AE2 少造，而实际扣款时背包那条通道又可能失败。
        if (currentGapAmount <= 0L) {
            return denied(Reject.GAP_GONE);
        }
        if (currentGapAmount != plannedAmount) {
            return denied(Reject.GAP_CHANGED);
        }

        return SUBMIT;
    }

    private static Decision denied(Reject reason) {
        return new Decision.Denied(reason);
    }
}
