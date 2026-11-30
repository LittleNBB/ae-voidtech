package dev.voidcore.upgrade.queue.craft;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

/**
 * 活动合成单的登记表：全局至多一张，且它是 AE2 那边「到底有没有一单在跑」的唯一真相来源。
 *
 * <h2>为什么需要它（而不是让 QueuePlanner 直接问 AE2）</h2>
 * <p>三条硬约束逼出了这个中间层，每一条都有源码证据：</p>
 * <ol>
 *   <li><b>{@code jobStateChange} 可能送达两次</b>。取消路径上
 *       {@code CraftingLinkNexus#cancel} 把 {@code canceled} 置真并回调，
 *       而 {@code req} 字段<b>没有被清空</b>；当 {@code CraftingCpuLogic} 在
 *       下一个 tick 的 {@code tickCraftingLogic} 里再次看到
 *       {@code job.link.isCanceled()} 而调用 {@code finishJob(false)} 时，
 *       {@code link.cancel()} → {@code tie.cancel()} 会<b>第二次</b>进入同一个回调。
 *       所以本类对「已完成 / 已取消」的单只处理一次，重复通知必须幂等。</li>
 *   <li><b>{@code jobStateChange} 可能完全不送达</b>。区块卸载或网格拆除时，
 *       {@code CraftingService#removeNode} 对 requester 的 nexus 只做
 *       {@code setRequest(null)} / {@code setNexus(null)}，<b>不回调</b>。
 *       所以「等回调」不能是唯一出路 —— 重载后必须能从落盘数据重建活动槽，
 *       否则这颗核心会永久卡在「我以为有一单在跑」。</li>
 *   <li><b>同 craftId 的两个 link 会互相顶替</b>。
 *       {@code CraftingLinkNexus#add} 用 {@code setRequest} 直接覆盖、无去重，
 *       于是「重载后新恢复的 link」与「旧的残留对象」并存时，
 *       产物会全部注进后挂上的那个。本类因此<b>只保留一份</b>，
 *       并以 {@code craftId} 为键做替换而不是追加。</li>
 * </ol>
 *
 * <h2>为什么这份登记表不是可有可无的缓存</h2>
 * <p>它是「{@code executing}（是否已在 AE2 提交）」这条不变式的载体。
 * 一旦丢失，调度器就会以为没有活动任务，然后在下一轮再提交一张 ——
 * 而 AE2 那边同时跑着两单，两条账改同一份 ME 库存。
 * 这与阶段 1 在 {@code QueuePlanner} 里修过的
 * 「取消中不得 Execute」是同一类错误的两个入口，所以两边都必须守住。</p>
 *
 * <h2>{@link #submitGateOpen()} —— 阶段 2A 的硬门禁</h2>
 * <p>阶段 2A <b>不开放真实合成提交</b>：还没有持久化产物缓冲区，
 * 而 AE2 的 {@code CraftingCpuLogic#pushItems} 会忽略 {@code insertCraftedItems}
 * 返回的未插入量并照样 {@code finishJob(true)}（源码注释自认可能丢物）。
 * 所以本类提供一个<b>永久的、不可由玩家或配置文件打开的</b>门禁：
 * {@link #SUBMIT_GATE_OPEN} 是 {@code static final boolean} 写死 {@code false}。
 * 它<b>不是</b>配置项，也不读 {@code VoidCoreConfig} —— 只有阶段 2B 的
 * 持久化产物接收方案通过验收后，才会由人改这一行常量并补充测试。</p>
 *
 * <h2>线程模型</h2>
 * <p>非线程安全，只在服务端主线程使用（与 BE 的 tick、AE2 的网格回调同线程）。
 * 所有对外返回的集合都是不可变副本，防止调用方在 tick 中途改动内部 map。</p>
 */
public final class CraftTicketRegistry {

    /**
     * 阶段 2A 的硬门禁：{@code false} = 永不向 AE2 提交真实合成单。
     *
     * <p><b>这是编译期常量，故意不读配置、不可由玩家或整合包打开。</b>
     * 打开它需要先满足阶段 2B 的前置条件（持久化产物缓冲区 + 容量校验 +
     * 部分插入 / 网络离线 / 区块卸载 / 服务器重启四类测试通过）。
     * 把它做成常量而不是开关，是为了让「谁在什么时候放开了真实提交」
     * 在版本历史里留下一条明确的 diff，而不是悄悄被某个配置文件翻转。</p>
     *
     * <p>即使有人把它改成 {@code true}，{@link #canAcceptSubmission()} 仍然会
     * 在「已有活动单」时返回 {@code false} —— 两道闸门是独立的两条规则。</p>
     */
    private static final boolean SUBMIT_GATE_OPEN = false;

    /** craftId → 单。按插入顺序迭代（诊断输出要稳定，避免同一状态打印出两种顺序）。 */
    private final Map<UUID, CraftTicket> tickets = new LinkedHashMap<>();

    /** 是否已有活动单的快速判据，避免每次线性扫描；与 {@link #tickets} 保持一致。 */
    private boolean hasActive;

    /**
     * 「当前 Grid / 服务生命周期内，恢复流程已完成」。
     *
     * <p><b>⚠ 它不是一个永久事实。</b>它回答的是「<b>这一轮</b>生命周期里，
     * 我们从落盘数据恢复过合成单」，而不是「这个核心曾经恢复过」。
     * 所以网格重建、chunk 卸载、服务重新注册之后必须 {@link #invalidateRecovery()}
     * 复位 —— 那些时刻之后 AE2 侧会重新走一遍 {@code addNode → getRequestedJobs}，
     * 旧的「已完成」结论不再有意义。</p>
     *
     * <p>它是 {@code diagnoseOrphans} 第三条前置条件的可观测载体
     * （另外两条是「网格可用」与「服务已注册」，由 MC 侧判断）。
     * 没有它，「恢复流程已执行」就只能靠人肉约定，而约定会在某次重构里悄悄消失。</p>
     *
     * <p><b>为什么必须在真实恢复之后才置真</b>：它的唯一用途是让孤儿诊断成立。
     * 若在 {@code create()} 刚跑完就置真，那诊断的前置条件就变成恒真 ——
     * 等于把「三条安全门」削成两条，而这正是它要防的事。</p>
     */
    private boolean recoveryCompleted;

    /**
     * 判定孤儿前，一个 {@code UNKNOWN} 单需要被连续观测多少次。
     *
     * <p><b>D18（2026-12-02 裁决）的核心参数</b>：恢复策略改为「可用性优先」后，
     * 不再要求原单必须无损恢复，而改成「有限等待 + 重试探测」。这个数字就是「有限」的量化。</p>
     *
     * <p>为什么需要它：旧实现只要三前提成立就<b>立刻</b>把 UNKNOWN 判成孤儿。
     * 但三前提成立 ≠ 任务真的没了 —— 它只说明「我们这边准备好了」。
     * AE2 的 CPU 侧恢复时机不受我们控制（{@code ExecutingCraftingJob} 由多方块计算触发），
     * 可能比我们晚若干 tick。立刻判孤儿等于不给它机会。</p>
     *
     * <p>为什么是 20：诊断本身每 20 tick 跑一次，20 次 ≈ 400 tick ≈ 20 秒。
     * 这是一个「玩家能接受地等一下」的量级，同时比任何合理的 CPU 恢复延迟都长得多。</p>
     *
     * <p><b>它不改变三条底线</b>：超限后仍只是转 ORPHANED（隔离，不是放弃），
     * 活动槽继续占着，绝不自动重提新单。</p>
     */
    public static final int DEFAULT_REQUIRED_PROBES = 20;

    /**
     * 每个 {@code UNKNOWN} 单已被连续观测的次数（craftId → 次数）。
     *
     * <p>只对 {@code UNKNOWN} 有意义：其他状态要么还在正常跑（不该计数），
     * 要么已经终局（计数该清掉）。</p>
     *
     * <p><b>何时清除</b>：单被 retire / 被人工确认 / 变成非 UNKNOWN 状态时。
     * 不清会有一个隐蔽后果 —— 同一个 craftId 若因某种原因重新回到 UNKNOWN，
     * 会带着上次的计数立刻被判孤儿，等于跳过了等待。</p>
     */
    private final Map<UUID, Integer> unknownProbes = new LinkedHashMap<>();

    /** 判定孤儿所需的观测次数（见 {@link #DEFAULT_REQUIRED_PROBES}）。 */
    private final int requiredProbes;

    public CraftTicketRegistry() {
        this(DEFAULT_REQUIRED_PROBES);
    }

    /**
     * 指定判定孤儿所需的观测次数。
     *
     * <p><b>只给测试用</b>：生产路径一律走无参构造（20 次）。
     * 测试需要「立刻判定」时传 1，避免为了测一个状态转移而循环 20 次。</p>
     */
    public CraftTicketRegistry(int requiredProbes) {
        if (requiredProbes < 1) {
            throw new IllegalArgumentException(
                    "requiredProbes 必须 >= 1（0 会让 UNKNOWN 永远无法升级，"
                            + "那正是 D18 要避免的「永久卡死」）: " + requiredProbes);
        }
        this.requiredProbes = requiredProbes;
    }

    /**
     * 当前是否已有活动单占用着槽位。
     *
     * <p>「活动」的口径是 {@link CraftTicket#occupiesSlot()}：状态为
     * {@code SUBMITTED} / {@code CANCEL_REQUESTED}，<b>或者</b>玩家已点过取消。
     * 后者单独列出来是因为状态可能在恢复时被置为 {@code UNKNOWN}，
     * 但「玩家点了取消还没等到结果」这件事不能让调度器以为槽空了。</p>
     */
    public boolean hasActiveTicket() {
        return hasActive;
    }

    /**
     * 当前的唯一活动单；没有则 {@code null}。
     *
     * <p>全局至多一张（{@code AUTO_UPGRADE_QUEUE_DESIGN.md} §5.4 的串行策略）。
     * 若内部因异常数据出现了多张，返回插入顺序最早的那张 —— 保守（更早的更可能是真的）。</p>
     */
    @Nullable
    public CraftTicket activeTicket() {
        if (!hasActive) {
            return null;
        }
        for (CraftTicket t : tickets.values()) {
            if (t.occupiesSlot()) {
                return t;
            }
        }
        // hasActive 与 tickets 不一致说明有人漏了重算。降级成「没有活动单」是危险的
        // （会导致重复提交），所以这里反而要如实报告「不一致」——返回 null 但不动 hasActive，
        // 让调用方下一次 contains 仍然为 true 从而不提交。重算由 recomputeActive 修正。
        return null;
    }

    /**
     * 是否允许向 AE2 提交**新的**合成单。
     *
     * <p>三道独立闸门，任一关闭即拒绝：</p>
     * <ol>
     *   <li>{@link #SUBMIT_GATE_OPEN}（阶段 2A 恒 {@code false}）；</li>
     *   <li>没有活动单（串行策略）；</li>
     *   <li><b>产物缓冲区为空</b>（D18 新增）。</li>
     * </ol>
     *
     * <p><b>第 3 条为什么必要</b>：缓冲区里是「已经到手但还没转存进网」的产物。
     * 若此刻提交新单，新单的产物会和旧产物混在一起，而缓冲区按 itemId 聚合、
     * <b>不记录归属</b>——一旦混了，就再也说不清哪件属于哪一单。</p>
     *
     * <p>这也直接服务于 D18 底线 3（「产物交付必须尽量避免重复，无法保证时明确提示」）：
     * 与其在混账之后提示玩家，不如在混账之前拒绝提交。</p>
     *
     * <p><b>调用方必须检查本方法，并且不得自己复制这三条判断</b> ——
     * 复制出去就会有两个真相，而「以为可以提交」的代价是同时跑两单、两条账改同一份库存。</p>
     *
     * @param ingestBufferEmpty 产物缓冲区是否为空（由 MC 侧传入 —— 本类是纯 JDK 层，
     *                          拿不到 {@code CraftIngestBuffer} 实例）
     */
    public boolean canAcceptSubmission(boolean ingestBufferEmpty) {
        return SUBMIT_GATE_OPEN && !hasActive && ingestBufferEmpty;
    }

    /**
     * 旧签名：<b>不带缓冲区检查</b>，仅用于不需要关心产物的场景（如纯状态查询）。
     *
     * <p><b>真实提交路径不得使用本方法</b> —— 它会放过「缓冲区还有未转存产物」的情况。
     * 保留它只是为了让既有的诊断/测试代码不必全部改动；
     * 生产路径请用 {@link #canAcceptSubmission(boolean)}。</p>
     *
     * @deprecated 用 {@link #canAcceptSubmission(boolean)}，显式传入缓冲区状态
     */
    @Deprecated
    public boolean canAcceptSubmission() {
        return SUBMIT_GATE_OPEN && !hasActive;
    }

    /**
     * 登记一张新提交的单。**只应在 {@link #canAcceptSubmission()} 为真时调用。**
     *
     * @return 同一 craftId 已存在时返回 {@code false} 且不覆盖（幂等：重放的回调不能改写身份）
     * @throws IllegalStateException 在门禁关闭时被调用 —— 这是编程错误，不是可恢复情况。
     *                               静默接受会让「阶段 2A 绝不产生真实合成」这条承诺失效，
     *                               所以宁可炸在开发期。
     */
    public boolean register(CraftTicket ticket) {
        Objects.requireNonNull(ticket, "ticket 不能为空");
        if (!SUBMIT_GATE_OPEN) {
            throw new IllegalStateException(
                    "阶段 2A 的合成提交门禁是关闭的（SUBMIT_GATE_OPEN=false）。"
                            + "真实提交需要先完成阶段 2B 的持久化产物接收方案。");
        }
        if (tickets.containsKey(ticket.craftId())) {
            return false;
        }
        tickets.put(ticket.craftId(), ticket);
        recomputeActive();
        return true;
    }

    /**
     * 从落盘数据恢复一张单。
     *
     * <p>与 {@link #register} 的区别：<b>不受门禁限制</b>。理由是它不发起任何 AE2
     * 操作，只是把「上次已经提交过的那一单」重新登记进内存 ——
     * 而这恰恰是防止重复提交的关键（恢复后 {@code hasActive} 为真，调度器就不会再提交）。</p>
     *
     * <p>恢复时状态一律先置 {@link CraftTicketState#UNKNOWN}：盘上的
     * {@code done}/{@code canceled} 是保存瞬间的快照，不可信（见 {@link CraftTicket} 注释）。
     * 真正的结论由 {@code CoreCraftingRequester} 在网格重连后通过 nexus 确认。</p>
     *
     * @return 同 craftId 已存在时返回 {@code false}（重复恢复是幂等的）
     */
    /**
     * 从落盘数据恢复一张单。
     *
     * <p>与 {@link #register} 的区别：<b>不受门禁限制</b>。理由是它不发起任何 AE2
     * 操作，只是把「上次已经提交过的那一单」重新登记进内存 ——
     * 而这恰恰是防止重复提交的关键（恢复后 {@code hasActive} 为真，调度器就不会再提交）。</p>
     *
     * <p>恢复时状态一律置 {@link CraftTicketState#UNKNOWN}：盘上的
     * {@code done}/{@code canceled} 是保存瞬间的快照，不可信（见 {@link CraftTicket} 注释）。
     * 真正的结论由 {@code CoreCraftingRequester} 在网格重连后通过 nexus 确认。</p>
     *
     * <p><b>唯一例外：{@link CraftTicketState#ORPHANED} 保留。</b>
     * 它曾经也被强制成 UNKNOWN，理由是「重启后应重新判定」——
     * 但那个理由只对「结论还没到」的单成立。ORPHANED 是<b>已经诊断过、
     * 且等玩家处理</b>的状态，把它降级成 UNKNOWN 会让玩家的待处理提示
     * 在每次重启后消失一次（要等到下次诊断才回来），而队列仍然卡着 ——
     * 玩家看到一个「没有提示但不动」的队列，比看到「需要你处理」更糟。
     *
     * <p>保留它也不构成安全风险：它同样占槽，同样需要人工解除；
     * 若 AE2 其实还活着，{@code jobStateChange} 到达时会被
     * {@code current.state() == ORPHANED} 那一支挡下（不自动改写），
     * 玩家仍可用 {@code retry-recovery} 重新走一遍诊断。</p>
     *
     * @return 同 craftId 已存在时返回 {@code false}（重复恢复是幂等的）
     */
    public boolean restore(CraftTicket persisted) {
        Objects.requireNonNull(persisted, "persisted 不能为空");
        if (tickets.containsKey(persisted.craftId())) {
            return false;
        }
        CraftTicketState restored = persisted.state() == CraftTicketState.ORPHANED
                ? CraftTicketState.ORPHANED      // 已诊断的孤儿：保留提示，仍需人工处理
                : CraftTicketState.UNKNOWN;      // 其余一律不可信，重判
        tickets.put(persisted.craftId(), persisted.withState(restored));
        recomputeActive();
        return true;
    }

    /**
     * AE2 权威回调：任务状态变了。
     *
     * <p><b>必须幂等</b>：取消路径上 AE2 可能把同一条通知送达两次（见类注释第 1 条）。
     * 重复到达时返回 {@code false}，且不改变任何状态。</p>
     *
     * <p>未知 craftId 也返回 {@code false}：那说明这是一条与本核心无关的通知
     * （例如玩家手动合成的单，或另一个核心的队列），静默忽略是正确的 ——
     * 绝不能因为收到一条陌生通知就凭空造出一张单。</p>
     *
     * <p><b>ORPHANED 不接受自动改写</b>：它只能由玩家人工解除。若这里允许
     * 「AE2 后来发了回调 → 自动离开孤儿态」，那人工裁决就形同虚设，
     * 而玩家可能已经按「这单丢了」做过处理。自动诊断与人工放弃必须分离。</p>
     *
     * @param craftId AE2 的 {@code getCraftingID()}
     * @param newState 由 AE2 的 {@code isDone()} / {@code isCanceled()} 翻译而来
     * @return 状态是否真的发生了推进
     */
    public boolean onStateChanged(UUID craftId, CraftTicketState newState) {
        Objects.requireNonNull(craftId, "craftId 不能为空");
        Objects.requireNonNull(newState, "newState 不能为空");

        CraftTicket current = tickets.get(craftId);
        if (current == null) {
            return false;   // 不是我们的单
        }
        // 【2026-12-02 修正】ORPHANED 是**诊断结论**，不是 AE2 能给出的状态。
        //
        // 曾漏了这一条：diagnoseOrphans 认真做了前提检查（网格可用 + 服务已注册 +
        // 恢复已执行），但 onStateChanged 只校验「当前状态可否被自动改写」、
        // 不校验「目标状态是否合法」。于是任何持有 craftId 的调用方都能
        // 直接把一张单推进到 ORPHANED —— 前提检查被完全绕开。
        //
        // 那样做的后果不只是「多一个入口」：ORPHANED 的唯一出口是玩家人工确认，
        // 一条错误来源的 ORPHANED 会让队列永久阻塞在一张其实没事的单上，
        // 而玩家看到的诊断信息（「查过了，查不到结论」）是假的。
        // 所以这里硬性拒绝，并明确指向唯一合法路径。
        if (newState == CraftTicketState.ORPHANED) {
            throw new IllegalArgumentException(
                    "ORPHANED 只能由 CraftTicketRegistry#diagnoseOrphans(preconditionsMet=true) 产生，"
                            + "不能作为 AE2 回调的译名传入。craftId=" + craftId);
        }
        // 幂等：终局状态不回头，重复通知不改任何东西。
        // 特别是「已 DONE 又收到 CANCELED」这种乱序（理论上不该有，但回调可能重复），
        // 不能让已经完成的一单被改写成取消 —— 否则它的材料账会被又算一遍。
        if (current.state().isTerminal()) {
            return false;
        }
        // 孤儿态只由玩家人工解除；AE2 迟到（或重复）的回调不得替它做决定。
        if (current.state() == CraftTicketState.ORPHANED) {
            return false;
        }
        if (current.state() == newState) {
            return false;
        }
        tickets.put(craftId, current.withState(newState));
        // 状态一变，连续观测就断了。不清会让计数跨状态累积 ——
        // 详见 diagnoseOrphans 的「为什么必须连续」。
        unknownProbes.remove(craftId);
        recomputeActive();
        return true;
    }

    /**
     * 自动诊断：在<b>诊断前提满足</b>的前提下，把仍无结论的单标记为孤儿。
     *
     * <p>这是「自动诊断」与「人工放弃」分离的落点：本方法<b>只做隔离</b>，
     * 不释放活动槽、不提交下一单、不改变队列中的任何一项 —— 它只是把状态
     * 从 {@link CraftTicketState#UNKNOWN} 推进到 {@link CraftTicketState#ORPHANED}，
     * 让界面能说清「这单需要你处理」。</p>
     *
     * <p><b>前提检查是本方法的全部价值所在</b>。{@code preconditionsMet} 为
     * {@code false} 时，本方法<b>什么都不做</b>：那时「恢复不了」的原因
     * 可能是网格还没连上 / 区块还没加载 / 服务还没注册，而不是任务真的没了。
     * 把「还没轮到」判成孤儿，等于给玩家一个假的告警，还可能诱发他去做
     * 一次并不必要的「确认孤儿」高风险操作。</p>
     *
     * <p><b>D18 改动（2026-12-02）</b>：不再「三前提成立就立刻判孤儿」，
     * 改为「连续观测满 {@link #requiredProbes} 次才判」。理由与参数选择见
     * {@link #DEFAULT_REQUIRED_PROBES}。超限前只是<b>累积计数</b>，不改任何状态。</p>
     *
     * <p><b>为什么必须「连续」</b>：若中途某次该单不再是 UNKNOWN（例如 AE2 迟到的回调
     * 把它推进成 DONE），计数必须清零。否则「曾经等过 19 次」会跨状态累积，
     * 下次再回到 UNKNOWN 时第 20 次立刻判死 —— 那不是等待，那是一次性的倒计时。</p>
     *
     * @param preconditionsMet 诊断前提是否全部满足（网格可用 + 服务已注册 + 恢复已执行）
     * @return 本次被新标记为孤儿的单（空 = 什么都没做）
     */
    public List<CraftTicket> diagnoseOrphans(boolean preconditionsMet) {
        if (!preconditionsMet) {
            return List.of();   // 前提不足：保持 UNKNOWN，绝不据此判孤儿
        }

        // 先清掉「已不再是 UNKNOWN」的单的计数：连续观测的前提是状态一直没变。
        unknownProbes.keySet().removeIf(craftId -> {
            CraftTicket t = tickets.get(craftId);
            return t == null || t.state() != CraftTicketState.UNKNOWN;
        });

        List<CraftTicket> newlyOrphaned = new ArrayList<>();
        for (Map.Entry<UUID, CraftTicket> e : List.copyOf(tickets.entrySet())) {
            CraftTicket t = e.getValue();
            if (t.state() != CraftTicketState.UNKNOWN) {
                continue;   // 只在 UNKNOWN 上升级：SUBMITTED/CANCEL_REQUESTED 还在等回调
            }
            int probes = unknownProbes.merge(e.getKey(), 1, Integer::sum);
            if (probes < requiredProbes) {
                // 还没等够：累积计数，不动状态。这是「有限等待」的核心 ——
                // 不是不给它机会，也不是无限等下去。
                continue;
            }
            CraftTicket orphaned = t.withState(CraftTicketState.ORPHANED);
            tickets.put(e.getKey(), orphaned);
            newlyOrphaned.add(orphaned);
            unknownProbes.remove(e.getKey());   // 已转孤儿：计数使命结束
        }
        if (!newlyOrphaned.isEmpty()) {
            recomputeActive();
        }
        return List.copyOf(newlyOrphaned);
    }

    /**
     * 某个 UNKNOWN 单当前的连续观测次数（诊断命令显示进度用）。
     *
     * @return 尚未计入时返回 0
     */
    public int probesOf(UUID craftId) {
        return unknownProbes.getOrDefault(craftId, 0);
    }

    /** 判定孤儿所需的观测次数（诊断命令显示「x / N」用）。 */
    public int requiredProbes() {
        return requiredProbes;
    }

    /**
     * 人工解除孤儿状态（{@code /voidcore queue acknowledge-orphan}）。
     *
     * <p><b>⚠ 高风险操作。</b>它<b>不</b>代表 AE2 已确认取消，也<b>不</b>保证
     * 那一单在 AE2 里真的没了 —— 它只表示「玩家已经检查过 AE2 网络中的实际情况，
     * 并接受可能存在重复任务的风险」。</p>
     *
     * <p>本方法把张单从登记表里<b>移除</b>（从而释放活动槽），返回被移除的单供
     * 调用方写审计日志。为什么不改成 {@link CraftTicketState#CANCELED}：
     * 那会让未来的日志看起来像「AE2 确认取消了」，是伪造事实。
     * 移除 = 「我方不再跟踪它」，这才是诚实的表述。</p>
     *
     * @return 被解除的单；craftId 不在表里或不是孤儿态时返回 {@code null}
     */
    @Nullable
    public CraftTicket acknowledgeOrphan(UUID craftId) {
        if (craftId == null) {
            return null;
        }
        CraftTicket current = tickets.get(craftId);
        if (current == null || current.state() != CraftTicketState.ORPHANED) {
            // 只允许解除真正的孤儿。对 SUBMITTED/UNKNOWN 用这个命令
            // 等于给了一条绕过两段式取消的后门，必须拒绝。
            return null;
        }
        tickets.remove(craftId);
        unknownProbes.remove(craftId);   // 单已不在表里，计数必须一起清
        recomputeActive();
        return current;
    }

    /**
     * 标记「玩家已请求取消」。
     *
     * <p>状态推进到 {@link CraftTicketState#CANCEL_REQUESTED}，但<b>不</b>移除这张单 ——
     * 它仍然占用活动槽，直到 AE2 权威回调给出终局结论
     * （{@code AUTO_UPGRADE_QUEUE_DESIGN.md} §6.2 的铁律）。
     * 真正调用 {@code link.cancel()} 的是 AE2 适配层，不是本类。</p>
     *
     * @return 是否真的改变了状态（没有活动单 / 已请求过 / 已终局 时为 {@code false}）
     */
    public boolean requestCancel(@Nullable UUID craftId) {
        if (craftId == null) {
            // 没指定就取消当前活动单：这是 `queue remove` 的语义。
            CraftTicket active = activeTicket();
            if (active == null) {
                return false;
            }
            craftId = active.craftId();
        }
        CraftTicket current = tickets.get(craftId);
        if (current == null || current.state().isTerminal() || current.cancelRequested()) {
            return false;
        }
        tickets.put(craftId, current.requestCancel());
        recomputeActive();
        return true;
    }

    /**
     * 这个节点是否<b>正是</b>当前活动单的归属项。
     *
     * <p><b>为什么按 nodeId 查而不是让调用方拿 activeTicket() 自己比</b>：
     * 「哪个队列项在被合成」这件事只能有一个答案。若调用点各自写
     * {@code activeTicket().nodeId().equals(...)}，某处忘了判 null 就会 NPE，
     * 而 NPE 会发生在 tick 或命令处理里，堆栈指不到任何有用的地方。</p>
     *
     * <p><b>判定依据是 {@link CraftTicket#occupiesSlot()} 而不是状态枚举</b>：
     * 只判「正在合成」会漏掉 {@code CANCEL_REQUESTED}（已请求取消、等权威回调）、
     * {@code UNKNOWN}（重启恢复后等结论）与 {@code ORPHANED}（等人工处理）。
     * 这几种都占着活动槽，都意味着「这一项的账还没结」，因此都不能直接删队列项。</p>
     *
     * <p>活动槽全局至多一个（串行策略），所以最多命中一张单。</p>
     *
     * @param nodeId 队列项节点 id（{@code null} 返回 {@code null}）
     * @return 占槽且归属该节点的单；没有则 {@code null}
     */
    @Nullable
    public CraftTicket activeTicketFor(@Nullable String nodeId) {
        if (nodeId == null) {
            return null;
        }
        CraftTicket active = activeTicket();
        if (active == null) {
            return null;   // activeTicket() 已保证 occupiesSlot()
        }
        return nodeId.equals(active.nodeId()) ? active : null;
    }

    /**
     * AE2 侧已确认终局后，把这张单从登记表里移除。
     *
     * <p>只在 {@link CraftTicketState#isTerminal()} 时允许移除：否则会出现
     * 「AE2 那边还跑着，我这边已经把活动槽清空了」——
     * 下一轮调度就会再提交一张，两单并行。
     *
     * @return 是否移除成功
     */
    public boolean retire(UUID craftId) {
        if (craftId == null) {
            return false;
        }
        CraftTicket current = tickets.get(craftId);
        if (current == null) {
            return false;
        }
        if (!current.state().isTerminal()) {
            return false;   // 还活着 / 状态未知：不许移除
        }
        tickets.remove(craftId);
        unknownProbes.remove(craftId);   // 单已终局移除，计数使命结束
        recomputeActive();
        return true;
    }

    /** 全部单（不可变副本，按登记顺序）。诊断与落盘用。 */
    public List<CraftTicket> allTickets() {
        return List.copyOf(tickets.values());
    }

    /**
     * 标记「本轮生命周期的恢复流程已完成」。
     *
     * <p><b>调用入口只有一个：{@code CoreCraftingRequester#onGridReadyAndClaimed()}。</b>
     * 该方法在 {@code create()} 返回后调用，那一刻 AE2 已通过
     * {@code CraftingService#addNode → getRequestedJobs()} 认领过我们的 link
     * （调用链已逐步核验，见那边的 javadoc）。</p>
     *
     * <p><b>刻意不暴露给 BE 或命令层</b>：这个标记只是一个 boolean，
     * 任何持有注册表的人都能把它置真 —— 而置真的后果是「孤儿诊断的三条前提被削成两条」。
     * 把生命周期判断留在 requester 里、这里只留一个受控写入口，
     * 是为了让「谁在什么证据下认为 AE2 已认领」这件事只有一个答案。
     * 裁决原文：「收敛调用入口不等于把生命周期判断也藏进一个无法审计的 boolean setter。
     * 调用点必须清楚表达它为什么知道 AE2 已完成认领。」</p>
     *
     * <p>幂等：重复调用没有副作用。</p>
     */
    public void markRecoveryCompleted() {
        recoveryCompleted = true;
    }

    /**
     * 作废「恢复已完成」标记。**必须**在网格重建 / chunk 卸载 / 服务重新注册时调用。
     *
     * <p>理由见 {@link #recoveryCompleted}：那个标记只在同一轮生命周期内有效。
     * 忘一次复位，孤儿诊断就会在一个其实还没恢复的核上通过前置条件。</p>
     */
    public void invalidateRecovery() {
        recoveryCompleted = false;
    }

    /** 本轮生命周期内恢复是否已完成（{@code diagnoseOrphans} 的第三条前提）。 */
    public boolean isRecoveryCompleted() {
        return recoveryCompleted;
    }

    /** 清空（服务器停止 / 世界卸载时用；正常路径靠 {@link #retire}）。 */
    public void clear() {
        tickets.clear();
        unknownProbes.clear();
        hasActive = false;
        // 连同生命周期标记一起清：世界卸载之后这一轮就结束了。
        recoveryCompleted = false;
    }

    /** 供日志：一行描述当前活动单，或「无」。 */
    public String describe() {
        CraftTicket active = activeTicket();
        if (active == null) {
            return tickets.isEmpty() ? "无合成单" : "无活动单（残留 " + tickets.size() + " 张终局单）";
        }
        return active.describe();
    }

    /**
     * 重算 {@link #hasActive}。
     *
     * <p>抽成独立方法而不是在每个变更点内联，是为了让「新增一个改变 tickets 的方法时
     * 忘记重算」变成一次显式的遗漏（只可能漏一次，不会就此长期错下去）。</p>
     */
    private void recomputeActive() {
        hasActive = false;
        for (CraftTicket t : tickets.values()) {
            if (t.occupiesSlot()) {
                hasActive = true;
                return;
            }
        }
    }

    /**
     * 诊断：内部一致性自检。
     *
     * <p>返回不一致的描述列表（空 = 一致）。只给测试与调试命令用 ——
     * 生产路径不该依赖它，因为一个自检失败的注册表已经不可信了，
     * 正确做法是按 {@link #describe()} 打日志并保守地不提交。</p>
     */
    public List<String> selfCheck() {
        List<String> problems = new ArrayList<>();
        int expectedActive = 0;
        Map<String, Integer> byNode = new LinkedHashMap<>();
        for (CraftTicket t : tickets.values()) {
            if (t.occupiesSlot()) {
                expectedActive++;
                byNode.merge(t.nodeId(), 1, Integer::sum);
            }
        }
        if (expectedActive > 1) {
            problems.add("同时存在 " + expectedActive + " 张活动单，" + byNode
                    + "：违反「一台核心最多一单」的串行策略");
        }
        if (hasActive != (expectedActive > 0)) {
            problems.add("hasActive=" + hasActive + " 但实际活动单数=" + expectedActive);
        }
        return List.copyOf(problems);
    }
}
