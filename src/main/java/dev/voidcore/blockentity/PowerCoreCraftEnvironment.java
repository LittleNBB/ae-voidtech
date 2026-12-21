package dev.voidcore.blockentity;

import dev.voidcore.structure.FormationState;

import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import net.minecraft.world.level.Level;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;

import dev.voidcore.VoidCore;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;
import dev.voidcore.upgrade.queue.craft.CraftEnvironment;

/**
 * {@link CraftEnvironment} 的<b>生产实现</b>：把合成复核要的事实翻译成对
 * {@link PowerCoreBlockEntity} 的查询。
 *
 * <h2>为什么单独一个类，而不是让 BE 直接实现接口</h2>
 * <p>两条理由：</p>
 * <ul>
 *   <li><b>BE 已经有 3200 行</b>。它实现接口意味着 9 个方法挤进一个已经很难读的类，
 *       而它们的共同点只有「读 BE 的字段」—— 那正好是「应该搬出去」的形状；</li>
 *   <li><b>这个类是纯查询</b>。它不持有任何可变状态，也不缓存任何东西，
 *       所以每一次方法调用都必须读到<b>当下</b>的值。把它做成独立类之后，
 *       「不许缓存」这条纪律在结构上就能被审：类里没有任何字段可存东西。</li>
 * </ul>
 *
 * <h2>每个方法都吞异常</h2>
 * <p>这些查询发生在 tick 里（{@code tickCrafting}）与 AE2 的回调链上。
 * 网格销毁、BE 已 removed、维度已卸载 —— 每一处都可能在正确的时序下抛异常，
 * 而一次异常会炸穿整个 tick，让「合成失败」变成「服务器崩」。
 * 所以每一处都降级到一个<b>安全方向</b>的返回值（见各方法注释），并记 debug 日志。</p>
 *
 * <h2>线程模型</h2>
 * <p>只在服务端主线程使用。无状态，因此不需要任何同步。</p>
 */
final class PowerCoreCraftEnvironment implements CraftEnvironment {

    private final PowerCoreBlockEntity core;

    PowerCoreCraftEnvironment(PowerCoreBlockEntity core) {
        this.core = core;
    }

    @Override
    public FormationState autoCraftStructureState() {
        return this.core.autoCraftStructureState();
    }

    @Override
    @Nullable
    public IGrid grid() {
        try {
            return this.core.getMainNode().getGrid();
        } catch (RuntimeException e) {
            return null;   // 网格正在销毁：按离线处理
        }
    }

    /**
     * 网格身份：用网格对象本身当身份。
     *
     * <p>{@code Grid} 没有公开的 id，而它的<b>对象同一性</b>正好就是我们要的语义：
     * 网格合并/分裂/重建都会换一个新的 {@code Grid} 实例（{@code Grid.create} 构造），
     * 线缆拆装的中间态也一样。所以比对身份用 {@code ==} 或 {@code equals}
     * （{@code Object} 的默认实现即同一性）都得到同一答案。</p>
     *
     * <p>取不到时返回 {@code null}，由调用方按「不一致」处理。</p>
     */
    @Override
    @Nullable
    public Object gridIdentity() {
        return grid();
    }

    /**
     * 网格节点是否处于活动状态（能真正干活）。
     *
     * <p>{@code IGridNode#isActive()} 是 AE2 自己的「能不能 I/O」判据
     * （default 实现 = {@code isOnline() && meetsChannelRequirements()}）。
     * 用它而不是只看 {@code getGrid() != null}：后者在「没电 / 频道不足」时
     * 仍返回非 null，而那种网格上一切存储 I/O 都返回 0 ——
     * 于是我们会把「网络没电」误判成「材料全缺」。</p>
     */
    @Override
    public boolean networkActive() {
        try {
            var node = this.core.getActionableNode();
            return node != null && node.isActive();
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public IActionSource source() {
        // ofMachine(this) 每次都新建一个轻量对象（MachineSource 只有一个字段），
        // 所以不必缓存 —— 而缓存会带来「指着一个已经被换掉的 BE」的风险。
        return IActionSource.ofMachine(this.core);
    }

    @Override
    @Nullable
    public IGridNode actionableNode() {
        try {
            return this.core.getActionableNode();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    @Nullable
    public Level level() {
        return this.core.getLevel();
    }

    @Override
    public boolean corePresent() {
        // 两个条件都要：isRemoved() 覆盖「方块被拆 / 世界卸载」，
        // level != null 覆盖「还没被放进世界」。
        try {
            return !this.core.isRemoved() && this.core.getLevel() != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public long queueSequenceOf(String nodeId) {
        if (nodeId == null) {
            return -1L;
        }
        try {
            for (var entry : this.core.upgradeQueueForDiagnostics().entries()) {
                if (entry.nodeId().equals(nodeId)) {
                    return entry.sequence();
                }
            }
            return -1L;
        } catch (RuntimeException e) {
            return -1L;
        }
    }

    @Override
    @Nullable
    public UUID ownerId() {
        try {
            return this.core.currentOwnerIdOrNullPublic();
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public long nowTick() {
        Level level = this.core.getLevel();
        return level == null ? 0L : level.getGameTime();
    }

    /**
     * 此刻 ME 网络那一侧还缺多少这件物品 —— <b>复用真正的支付计划</b>。
     *
     * <h2>为什么不再自己算</h2>
     * <p>早先这一层是手工实现的：遍历该节点成本里的 {@code PaymentPlan.Need}，
     * 把 {@code candidates().contains(itemId)} 的需求数量<b>累加</b>，再用
     * {@code SIMULATE} 单独问那一个 key 的库存。那有两处错误：</p>
     * <ol>
     *   <li><b>标签被重复计数</b>。标签的正确语义是「候选<b>合计</b>凑够一个总数」
     *       （{@code #c:ingots/copper ×10} 可以由 A 4 个 + B 6 个支付），
     *       而累加会把「A 和 B 都是成员」读成「A 要 10 <b>并且</b> B 要 10」，
     *       于是为一件事造两份料。</li>
     *   <li><b>绕过了在线/权限判定</b>。{@code Payments#planForMe} 内部走
     *       {@code meStorageOf} → {@code core.isOnline()} + 网格存在 +
     *       {@code canAccessGrid(player)}（非旁观、存活）。手工实现直接对存储层
     *       发 {@code extract}，于是「所有者离线」「无权访问」这两种情况都被当成
     *       「材料还缺」→ 照样下单 → 提交成功但扣款时失败。</li>
     * </ol>
     *
     * <h2>现在的实现</h2>
     * <p>委托给 {@link CoreQueueContext#meGapFor(String, String)}，而它又委托给
     * {@link Payments#planForMe} —— 也就是 {@code Payments#pay} 扣款时用的<b>同一份</b>
     * {@link dev.voidcore.logic.PaymentPlan}。于是：</p>
     * <ul>
     *   <li>下单量、提交复核量、实际扣款量三者同源，不可能漂移；</li>
     *   <li>所有者离线 / 无网格 / 无权访问时 {@code planForMe} 返回 {@code null}，
     *       本方法如实返回 {@code 0}（= 不下单）—— 方向安全；</li>
     *   <li>背包<b>不</b>参与：那属于支付通道，它不会为合成单提供材料
     *       （见 {@link CraftEnvironment#meGapOf} 的 javadoc）。</li>
     * </ul>
     *
     * <p><b>为什么每次都新建一个 context</b>：{@code CoreQueueContext} 缓存了等级表与快照，
     * 而它的设计就是<b>短生命周期</b>（构造一次只是几次 map 查找）。
     * 复用一个长命对象会拿着过期快照答问题 —— 那正是它刻意不做的事。</p>
     *
     * @return {@code > 0} 的缺口；任何一步判定不出返回 {@code 0}（不下单）
     */
    @Override
    public long meGapOf(String nodeId, String itemId) {
        if (nodeId == null || itemId == null) {
            return 0L;
        }
        try {
            var ctx = new dev.voidcore.upgrade.queue.CoreQueueContext(
                    this.core,
                    this.core.resolveOwnerPlayerForCraft(),
                    dev.voidcore.upgrade.UpgradeTreeHolder.current(),
                    this.core.bareLevelsForQueue());
            return Math.max(0L, ctx.meGapFor(nodeId, itemId));
        } catch (RuntimeException e) {
            VoidCore.LOGGER.debug("[voidcore] 重新确认 ME 缺口时抛异常，本次不下单：{}", e.toString());
            return 0L;
        }
    }

    /**
     * 此刻这一项的前置组是否仍然全满足、且没有被永久排除。
     *
     * <p>同样复用 {@link CoreQueueContext}（即 {@link QueuePlanner} 求值时用的
     * 同一对判定），避免「planner 认为可以、复核认为不行」这种两份真相。</p>
     */
    @Override
    public boolean prerequisitesStillSatisfied(String nodeId) {
        if (nodeId == null) {
            return false;
        }
        try {
            var ctx = new dev.voidcore.upgrade.queue.CoreQueueContext(
                    this.core,
                    this.core.resolveOwnerPlayerForCraft(),
                    dev.voidcore.upgrade.UpgradeTreeHolder.current(),
                    this.core.bareLevelsForQueue());
            return ctx.prerequisitesStillSatisfied(nodeId);
        } catch (RuntimeException e) {
            return false;   // 判不出 → 不提交（方向安全）
        }
    }

    /**
     * 这一项是否已经被满足（已购买，或此刻背包 + ME 已经付得起）。
     *
     * <p><b>为什么需要它</b>：异步计算跨几十 tick，期间玩家可能自己把这一级买了、
     * 或者把缺的材料补进了背包。那时这一单已经不必存在 —— 提交它等于为一个
     * 已达成的目标扣料，产物还要占缓冲区。</p>
     *
     * <p><b>为什么 {@code CraftSubmitGate} 拦不住</b>：它的第 ⑪ 条只比 ME 侧缺口数量。
     * 「已经买了」和「背包凑齐」都不动 ME 库存，因此在缺口比对里完全隐形。</p>
     *
     * <p><b>复用同一对判定</b>：{@code CoreQueueContext#isPurchased} 与
     * {@code CoreQueueContext#canAffordNow}，也就是 {@code QueuePlanner} 求值
     * 与面板显示用的那两条 —— 不另写一套。</p>
     *
     * <p><b>判不出时返回 {@code false}（= 继续正常流程）</b>：抛异常时若返回 true，
     * 一次竞态就会静默吞掉本来该提交的单；而返回 false 最多是多提交一次，
     * 那条路径后面还有完整的复核挡着。</p>
     */
    @Override
    public boolean alreadySatisfied(String nodeId) {
        if (nodeId == null) {
            return false;
        }
        try {
            var ctx = new dev.voidcore.upgrade.queue.CoreQueueContext(
                    this.core,
                    this.core.resolveOwnerPlayerForCraft(),
                    dev.voidcore.upgrade.UpgradeTreeHolder.current(),
                    this.core.bareLevelsForQueue());
            return ctx.isPurchased(nodeId) || ctx.canAffordNow(nodeId);
        } catch (RuntimeException e) {
            return false;   // 判不出 → 走正常流程，由后续复核决定
        }
    }
}
