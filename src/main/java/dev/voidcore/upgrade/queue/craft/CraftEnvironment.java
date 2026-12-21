package dev.voidcore.upgrade.queue.craft;

import dev.voidcore.structure.FormationState;

import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.level.Level;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionSource;

/**
 * {@link CoreCraftingRequester} 需要的<b>全部外部事实</b>，一次取齐。
 *
 * <h2>为什么把这些查询抽成接口而不是让 requester 直接摸 BE</h2>
 * <p>{@code CoreCraftingRequester} 已经认识 {@link CraftTicketRegistry} 与
 * {@link CraftIngestBuffer}（纯 JDK），但它<b>不该</b>认识
 * {@code PowerCoreBlockEntity} —— 那会形成 BE ←→ requester 的双向依赖，
 * 而且会让「复核需要用哪几个事实」藏在 BE 的公有 API 里，改一处要读两个文件。</p>
 *
 * <p>把事实收成一个接口之后，{@link CraftSubmitGate} 的每一条前置都能对上本接口的
 * 一个方法（见各自 javadoc），于是「复核需要什么」与「谁能提供」一一对应，
 * 而 {@code CoreCraftingRequester} 只剩下「问 → 判 → 交」。</p>
 *
 * <h2>为什么它是<b>拉取</b>而不是<b>推送</b></h2>
 * <p>复核发生在<b>计算完成的那一刻</b>，而那一刻距发起可能隔了几十 tick。
 * 若在发起时把「所有者是谁、队列项 sequence 多少、缺口多少」打包成快照推开，
 * 复核就只能比对一个<b>可能已经过期</b>的副本 —— 而复核的全部意义正是
 * 「拿现在的世界否决过去的结论」。所以这里全是<b>方法</b>：每次调用都读当下的值。</p>
 *
 * <h2>线程模型</h2>
 * <p>只在服务端主线程调用（{@code tickCrafting} 与 {@code requestCraft} 都在 tick 里）。
 * 因此实现方不需要任何同步 —— 但它<b>必须</b>吞掉并降级处理异常
 * （网格正在销毁等竞态），否则一次竞态就会炸穿整个 tick。</p>
 *
 * <p><b>本接口碰 MC / AE2 类型</b>，所以它不在零 MC 的 test 源集里；
 * 真正需要被测的判定（{@link CraftSubmitGate}）刻意不依赖本接口。</p>
 */
public interface CraftEnvironment {

    /** 中央球体的当前缓存事实，只有 FORMED 允许缺料合成，缺失事实同样等待。 */
    @Nullable
    FormationState autoCraftStructureState();

    /** ME 网格；离线 / 未接通时为 {@code null}。 */
    @Nullable
    IGrid grid();

    /**
     * 网格的<b>身份</b>（用于「发起计算时的网格」与「提交时的网格」是不是同一个）。
     *
     * <h2>为什么需要比对网格身份，而不是只判非空</h2>
     * <p>{@code grid != null} 只说明「现在有网」。而计算花了若干 tick，这期间
     * 网格可能已经<b>换了一个</b>：线缆被拆又重接、控制器被换、两个网络合并或分裂。
     * 那时旧计划是基于<b>另一个网络的库存</b>算出来的 —— 它缺的料、
     * 它能扣的量，都属于一个已经不存在的网络。</p>
     *
     * <p>把这种计划提交到新网络上，AE2 会按新网络的库存去扣，于是</p>
     * <ul>
     *   <li>要么 {@code MISSING_INGREDIENT}（计划里的料在新网络没有）—— 浪费一次 CPU 与一次模拟；</li>
     *   <li>要么扣的是一批<b>计划从没算过</b>的材料 —— 而我们的缺口校验也是按旧网络算的。</li>
     * </ul>
     *
     * <p>返回 {@code null} 表示「取不到身份」（离线 / 竞态），调用方应按「不一致」处理。</p>
     */
    @Nullable
    Object gridIdentity();

    /**
     * 网格节点是否<b>处于活动状态</b>（{@code IGridNode#isActive()}）。
     *
     * <h2>为什么 {@code grid != null} 不够</h2>
     * <p>{@code getGrid()} 只要节点还在某个网格上就返回非 {@code null}，
     * 即使该节点<b>没电 / 频道不足 / 未 booted</b> —— 那时 AE2 的存储与合成服务
     * <b>拒绝一切 I/O</b>（{@code isActive()} 是「能不能干活」的权威判定，
     * 见 {@code IGridNode} 的 default 实现：{@code isOnline() && meetsChannelRequirements()}）。
     * 一个未 active 的网格上做 {@code extract} 只会得到 0，
     * 于是我们会把「网络没电」误判成「材料全缺」并为一整笔成本下单。</p>
     *
     * <p>返回 {@code false} 时调用方必须按「网格不可用」拒绝提交。</p>
     */
    boolean networkActive();

    /** 机器动作来源（真实实现是 {@code IActionSource.ofMachine(core)}）。 */
    IActionSource source();

    /** 本机的可执行节点（{@code ICraftingRequester} 的父接口要用它）。 */
    @Nullable
    IGridNode actionableNode();

    /** 方块实体所在的 {@code Level}（{@code beginCraftingCalculation} 需要它）。 */
    Level level();

    /**
     * 核心是否仍存在且未进入移除流程。
     *
     * <p>对应 {@link CraftSubmitGate.Reject#CORE_GONE}：方块被拆、区块卸载、
     * 世界卸载之后，那次计算的结果必须作废。</p>
     */
    boolean corePresent();

    /**
     * 队列项当前的 sequence；<b>不存在时返回 {@code -1}</b>。
     *
     * <p>{@code -1} 与任何真实 sequence（{@code >= 0}）都不相等，所以
     * {@link CraftSubmitGate} 里「不在队列」与「换了一条」两条判断可以用同一个返回值
     * 表达而不需要额外分支 —— 但两者对玩家的含义不同，那边仍分开报告。</p>
     */
    long queueSequenceOf(String nodeId);

    /** 核心当前所有者的 UUID；读不到时为 {@code null}。 */
    @Nullable
    UUID ownerId();

    /** 当前游戏 tick（退避节流用）。 */
    long nowTick();

    /**
     * 此刻<b>ME 网络那一侧</b>还缺多少这件物品；{@code <= 0} = 已经够了。
     *
     * <h2>为什么「只算 ME」是硬要求</h2>
     * <p>缺口表达的是「<b>需要 AE2 帮忙造多少</b>」。背包里的材料<b>不会</b>被合成单用掉
     * —— 它属于支付通道（{@code Payments} 的两条通道都是整单成功）。把背包算进缺口，
     * AE2 就会少造，而真正支付时背包那条通道又可能失败，结果是
     * 「造了，但仍然付不起」—— 比不造更糟，因为材料已经变成半成品堆在 CPU 里。</p>
     *
     * <h2>为什么按 {@code itemId} 而不是按 nodeId 整体算</h2>
     * <p>调度器一轮只为<b>一个</b>缺口下单（{@link ItemRequirement}）。
     * 若这里返回「整项的总缺口」，AE2 就会为第一件材料算出一棵包含其它材料的树 ——
     * 而调度器下一轮还会为那些材料各自再下一次单。</p>
     *
     * @param nodeId 队列项 id（实现方据此查该节点的成本表）
     * @param itemId 具体物品 id
     * @return 还需要多少；无法判定时返回 {@code 0}（让复核拒绝，方向安全）
     */
    long meGapOf(String nodeId, String itemId);

    /**
     * 此刻这一项的前置组是否仍然全满足、且没有被永久排除（{@code not} 条件）。
     *
     * <p>异步计算可能跨几十 tick，期间 {@code /reload} 可能让某个前置消失、
     * 或让 {@code not} 条件成立。那时这一单即使算完了也不该提交 ——
     * 它的存在前提已经不成立。</p>
     *
     * <p>实现必须复用 {@link QueuePlanner} 求值时用的<b>同一对</b>判定
     * （{@code firstUnmetPrerequisite} 与 {@code permanentlyBlocked}），
     * 否则会出现「planner 认为可以、复核认为不行」这种两份真相。</p>
     */
    boolean prerequisitesStillSatisfied(String nodeId);

    /**
     * 这一项是否<b>已经不需要合成了</b>（已购买，或此刻背包 + ME 已经付得起）。
     *
     * <h2>为什么提交前必须再问一次</h2>
     * <p>异步计算跨几十 tick。在这段时间里，玩家完全可能自己把这一级买了
     * （他在终端里手动点了一下），或者把缺的材料补进了背包。那时这一单
     * 「已经不必存在」—— 提交它等于为一个已经达成的目标扣一批材料，
     * 产物还要占用产物缓冲区，甚至可能把材料账搞乱。</p>
     *
     * <h2>为什么它与 {@code CraftSubmitGate} 的缺口复核不重复</h2>
     * <p>第 ⑪ 条只比「ME 侧缺口数量是否与当初一致」。而「玩家已经买下这一级」
     * 与「背包凑齐了材料」都<b>不改变 ME 侧缺口</b>（两者都不动 ME 库存），
     * 于是它们在任何缺口比对里都是隐形的。这条判定覆盖的正是那个盲区。</p>
     *
     * <h2>实现必须复用求值时的同一对判定</h2>
     * <p>即 {@code QueueContext#isPurchased} 与 {@code QueueContext#canAffordNow}
     * （生产实现是 {@code CoreQueueContext}）。自己另写一套「买了没有 / 材料够不够」
     * 必然与队列面板的结论漂移。</p>
     *
     * @param nodeId 队列项 id
     * @return 已经被满足为 {@code true}（此时不该提交这一单）
     */
    boolean alreadySatisfied(String nodeId);
}
