package dev.voidcore.compat.ae2;

import appeng.api.features.Locatables;
import appeng.api.ids.AEComponents;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridConnection;
import appeng.api.networking.IGridNode;
import appeng.api.networking.security.IActionHost;
import appeng.me.cluster.implementations.QuantumCluster;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.QuantumLinkState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 核心与外部 ME 网络之间的「量子纠缠奇异点」连接 —— 本模组与 AE2 原生量子网络
 * 协议的唯一接触点。
 *
 * <h2>它做什么</h2>
 * <p>槽里的纠缠奇点带一个长整型频率（{@link AEComponents#ENTANGLED_SINGULARITY_ID}）。
 * 用 {@code +freq} 与 {@code -freq} 两个签名键去 {@link Locatables#quantumNetworkBridges()}
 * 查对端（原生桥只在<b>一个</b>符号位上注册，所以两个都得查），命中一个成型且健康的
 * 原生 {@link QuantumCluster} 之后，用 {@link GridHelper#createConnection} 把核心节点与
 * 对端中心节点连起来 —— 这正是 AE2 自己建立量子桥连接用的同一个 API，
 * 因此两边网格会真正合并，能量与库存立刻互通。</p>
 *
 * <h2>为什么不走原生成对协议</h2>
 * <p>反编译确认：{@code QuantumCluster#updateStatus} 会把自己注册进 locatables，
 * 并且<b>同时</b>改写 {@code sideA} 与 {@code sideB} 的私有 {@code connection} 字段。
 * 我们不是集群，不能碰那套字段，也绝不能注册进去 —— 否则原生桥会把我们当成
 * 一个可被它 {@code destroy()} 的对端。所以本类只持有一条
 * <b>自己创建、自己销毁</b>的连接。</p>
 *
 * <h2>什么时候连、什么时候断</h2>
 * <ul>
 *   <li>连：槽内容变化后立刻尝试；此外每 {@value #RETRY_INTERVAL_TICKS} tick 重试一次。</li>
 *   <li>断：槽被清空/换掉、对端消失在注册表里（被拆/未成型/区块卸载/换频率）、
 *       该频率上出现了原生成对桥、或对端又长出了别人的非世界连接。</li>
 * </ul>
 * <p>刻意<b>不</b>每 tick 建连：{@code createConnection} 内部会 {@code mergeGrids} 并重算路径，
 * 每 tick 调一次等于把整个网络拓扑每秒搅一遍。</p>
 */
public final class CoreQuantumLink {

    /** 重试周期（tick）。与 BE 里「每秒一次」的节奏一致，玩家感知不到延迟。 */
    private static final int RETRY_INTERVAL_TICKS = 20;

    private final PowerCoreBlockEntity core;

    /**
     * 我们自己创建、且<b>只由我们销毁</b>的那条连接（{@code null} = 没有）。
     *
     * <p>这是本类唯一的「所有权」字段。原生量子桥的连接从不经过这里，
     * 所以我们永远不会误杀它。</p>
     */
    @Nullable
    private IGridConnection ownConnection;

    /** 连接对端的原生集群（{@code null} = 没有连接）。用来复读对端频率、判断对端存亡。 */
    @Nullable
    private QuantumCluster partnerCluster;

    /** 连接对端的网格节点（{@code null} = 没有连接）。用来校验「两端都还列着这条连接」。 */
    @Nullable
    private IGridNode partnerNode;

    private QuantumLinkState state = QuantumLinkState.EMPTY;

    /** 上一次尝试的 tick。{@code Long.MIN_VALUE} = 从没试过（首次立刻试，不等节流）。 */
    private long lastAttemptTick = Long.MIN_VALUE;

    /**
     * 上一次尝试所依据的频率。
     *
     * <p>不能只按 tick 节流：玩家在两次重试之间换了一张频率不同的奇点，必须马上重连。
     * 换成同频率的另一张则结果相同，无需重连。</p>
     */
    private long lastFrequency = Long.MIN_VALUE;

    public CoreQuantumLink(PowerCoreBlockEntity core) {
        this.core = core;
    }

    // ---- 对外 ---------------------------------------------------------------------------

    public QuantumLinkState getState() {
        return this.state;
    }

    /** 槽内容变化：解除节流并立刻重算。 */
    public void onSlotChanged(Level level) {
        this.lastAttemptTick = Long.MIN_VALUE;
        this.lastFrequency = Long.MIN_VALUE;
        tick(level);
    }

    /**
     * 丢掉我们自己那条连接（不碰任何原生连接）。幂等。
     *
     * <p>只在<b>两端都还列着</b>这条连接时才 {@code destroy}：AE2 销毁节点时会把它从
     * 两端各自摘掉，之后再 destroy 一次就是对着一条已经脱网的连接做 repath / validateGrid，
     * 那是在别人的残骸上继续操作。已经不在了，我们要的结果（不再持有它）已经达成。</p>
     */
    public void disconnect() {
        IGridConnection connection = this.ownConnection;
        this.ownConnection = null;
        this.partnerNode = null;
        this.partnerCluster = null;

        if (connection != null
                && lists(connection.a(), connection)
                && lists(connection.b(), connection)) {
            connection.destroy();
        }
        if (this.state == QuantumLinkState.LINKED) {
            this.state = QuantumLinkState.WAITING;
        }
    }

    /** 方块实体被移除 / 区块卸载：彻底放弃连接与状态。 */
    public void clear() {
        disconnect();
        this.state = QuantumLinkState.EMPTY;
        this.lastAttemptTick = Long.MIN_VALUE;
        this.lastFrequency = Long.MIN_VALUE;
    }

    /**
     * 服务端心跳：校验已有连接，必要时重建。
     *
     * <p>只在服务端真正做事；客户端调用直接返回（状态由菜单同步）。</p>
     */
    public void tick(@Nullable Level level) {
        if (level == null || level.isClientSide() || this.core.getLevel() == null) {
            return;
        }

        ItemStack singularity = this.core.getQuantumSingularityHandler().getStackInSlot(0);
        long frequency = readFrequency(singularity);

        // ① 没有可用频率 → 断开并退出。
        //    EMPTY = 槽空；INVALID = 有物品但没配对（含创造模式刷出的未配对奇点，
        //    它永远不会有频率，重试多少次都一样，所以与「等对端」严格区分）。
        if (frequency <= 0L) {
            if (this.ownConnection != null) {
                disconnect();
            }
            this.state = singularity.isEmpty() ? QuantumLinkState.EMPTY : QuantumLinkState.INVALID;
            this.lastFrequency = frequency;
            return;
        }

        // ② 已有一条连接：每次都重新判定，而不是只看它还在不在。
        //    要重新判的是「这条连接现在是否仍然合法」—— 对端可能已经被拆、
        //    该频率上可能被补建了原生成对桥、对端也可能又挂上了别人的逻辑连接。
        boolean justDropped = false;
        if (this.ownConnection != null) {
            if (isOwnConnectionStillValid(level, frequency)) {
                this.state = QuantumLinkState.LINKED;
                this.lastFrequency = frequency;
                return;
            }
            disconnect();
            justDropped = true;
        }

        // ③ 节流：频率没变且未到下次重试 → 保持现状（例如继续 WAITING）。
        //    「刚掉线」的这一次必须绕过节流：否则对端被拆后核心要空等满一个周期
        //    才尝试重连，玩家看到的是「桥重新放好了却还要等一秒」。
        long now = level.getGameTime();
        if (!justDropped
                && frequency == this.lastFrequency
                && this.lastAttemptTick != Long.MIN_VALUE
                && now - this.lastAttemptTick < RETRY_INTERVAL_TICKS) {
            return;
        }
        this.lastAttemptTick = now;
        this.lastFrequency = frequency;

        tryConnect(level, frequency);
    }

    // ---- 连接建立 -----------------------------------------------------------------------

    private void tryConnect(Level level, long frequency) {
        Resolution resolved = resolvePartner(level, frequency);
        if (resolved.cluster() == null) {
            this.state = resolved.failure();
            return;   // WAITING / BUSY：下次重试或等玩家处理
        }

        IGridNode ourNode = this.core.getActionableNode();
        IGridNode partnerSide = resolved.cluster().getActionableNode();
        if (ourNode == null || partnerSide == null) {
            // 任一侧节点还没建好（刚放置 / AE2 尚未 create）。不是错误。
            this.state = QuantumLinkState.WAITING;
            return;
        }

        // 已经在同一个网格里 → 不该再连（连了也会被 GridConnection.create 的预检拒绝）。
        // 必须先于「对端有别的连接」判断，否则 SAME_GRID 会被误报成 BUSY。
        IGrid ourGrid = ourNode.getGrid();
        if (ourGrid != null && ourGrid == partnerSide.getGrid()) {
            this.state = QuantumLinkState.SAME_GRID;
            return;
        }

        // 对端已有别的非世界连接 = 它已经被另一个逻辑端点占住（原生成对桥的另一半、
        // 或者别的核心）。不并第三个端点：那会把两个不相干的网络粘死。
        if (hasForeignNonInWorldConnection(partnerSide)) {
            this.state = QuantumLinkState.BUSY;
            return;
        }

        try {
            this.ownConnection = GridHelper.createConnection(ourNode, partnerSide);
            this.partnerNode = partnerSide;
            this.partnerCluster = resolved.cluster();
            this.state = isOwnConnectionStillValid(level, frequency)
                    ? QuantumLinkState.LINKED
                    : QuantumLinkState.WAITING;
        } catch (IllegalStateException duplicate) {
            // 唯一预期内的异常：两端之间刚被别人建立了连接
            // （GridConnection.create 的 "Connection ... already exists." 预检）。
            // 不是致命错误，下一轮重新判定即可。
            this.ownConnection = null;
            this.partnerNode = null;
            this.partnerCluster = null;
            this.state = QuantumLinkState.WAITING;
        }
    }

    /**
     * 校验我们自己那条连接是否仍然合法。
     *
     * <p>不只看「它还在不在」，而是把建立时的全部前提重查一遍 —— 这些前提都在
     * 世界运行期间会变：对端被拆、玩家补上第二座桥让该频率成为原生成对桥、
     * 对端又挂上了别人的逻辑连接。任一前提失效就立刻断开，交回 tick 重建。</p>
     */
    private boolean isOwnConnectionStillValid(Level level, long frequency) {
        IGridConnection connection = this.ownConnection;
        IGridNode partner = this.partnerNode;
        QuantumCluster cluster = this.partnerCluster;
        if (connection == null || partner == null || cluster == null) {
            return false;
        }

        // 重查 ± 注册表：对端必须仍解析成同一个集群。
        // 「解析成 BUSY」= 该频率上现在有两个不同集群（原生成对桥被补建了），
        // 「解析成 null」= 对端已从注册表消失 —— 两种都必须让我们断开。
        Resolution resolved = resolvePartner(level, frequency);
        if (resolved.cluster() != cluster) {
            return false;
        }

        // 重查对端是否被别的逻辑端点占住：我们连上之后，对端又长出别人的非世界连接
        // （例如玩家给同一座桥又配了第二对），同样必须断开，绝不合并第三个端点。
        if (hasForeignNonInWorldConnection(partner)) {
            return false;
        }

        IGridNode ourNode = this.core.getActionableNode();
        if (ourNode == null || ourNode.getGrid() == null || partner.getGrid() == null) {
            return false;
        }
        // 两端都还列着它才算真活着：只看一端会在「对端先崩」的窗口里把半死连接当 LINKED。
        return lists(ourNode, connection) && lists(partner, connection);
    }

    private static boolean lists(@Nullable IGridNode node, IGridConnection connection) {
        if (node == null) {
            return false;
        }
        for (IGridConnection existing : node.getConnections()) {
            if (existing == connection) {
                return true;
            }
        }
        return false;
    }

    /**
     * 对端节点上是否已有<b>别的</b>非世界连接。
     *
     * <p>判据是「非世界连接」（{@code !isInWorld()}）：世界里的线缆连接成千上万，与我们无关；
     * 而逻辑端点之间的内部连接恰恰是 {@code isInWorld() == false}
     * （{@code GridHelper.createConnection} 把方向传成 {@code null}）。</p>
     *
     * <p><b>不为原生桥开例外</b>：成对量子桥之间的那条连接也是非世界连接，
     * 它<b>正是</b>「这个频率已经被一对桥占用」的证据。放行它等于允许第三个端点
     * 悄悄并进别人的配对，那才是真正会破坏原生协议的情况。</p>
     */
    private boolean hasForeignNonInWorldConnection(IGridNode partner) {
        for (IGridConnection existing : partner.getConnections()) {
            if (!existing.isInWorld() && existing != this.ownConnection) {
                return true;
            }
        }
        return false;
    }

    // ---- 对端解析 -----------------------------------------------------------------------

    /**
     * 解析结果：成功时 {@code cluster != null}，失败时 {@code failure} 是给玩家看的状态。
     *
     * <p>用一条记录而不是直接写 {@code this.state}，是为了让「解析失败」与
     * 「解析成功但连接失败」两条路径不会互相覆盖状态。</p>
     */
    private record Resolution(@Nullable QuantumCluster cluster, QuantumLinkState failure) {
        static Resolution ok(QuantumCluster cluster) {
            return new Resolution(cluster, QuantumLinkState.WAITING);
        }

        static Resolution fail(QuantumLinkState failure) {
            return new Resolution(null, failure);
        }
    }

    /**
     * 按 {@code ±freq} 找对端。
     *
     * <p>两个键命中<b>不同的</b>原生集群时不再挑选：说明该频段已经被一对原生桥占用，
     * 我们介入只会让那对桥失效 —— 报 BUSY 并保持现状。</p>
     */
    private Resolution resolvePartner(Level level, long frequency) {
        QuantumCluster positive = lookup(level, frequency);
        QuantumCluster negative = lookup(level, -frequency);

        // 同一个集群被两个键同时命中是正常的（原生桥两侧都可能注册），不算冲突。
        if (positive != null && negative != null && positive != negative) {
            return Resolution.fail(QuantumLinkState.BUSY);
        }
        QuantumCluster cluster = positive != null ? positive : negative;
        if (cluster == null) {
            return Resolution.fail(QuantumLinkState.WAITING);
        }
        if (!isHealthy(level, cluster, frequency)) {
            return Resolution.fail(QuantumLinkState.WAITING);
        }
        return Resolution.ok(cluster);
    }

    @Nullable
    private static QuantumCluster lookup(Level level, long key) {
        if (key == 0L) {
            return null;   // ±0 会命中同一个槽；频率 0 已在调用方挡掉，这里只是防御。
        }
        IActionHost host = Locatables.quantumNetworkBridges().get(level, key);
        // 只认原生集群。别的实现（含未来可能出现的假桥）一律不接。
        return host instanceof QuantumCluster cluster ? cluster : null;
    }

    /**
     * 对端是否「健康，且确实是这一频率」。
     *
     * <h2>为什么不能直接比 {@code center.getLevel() == level}</h2>
     * <p>那会<b>错误地拒绝跨维度</b>的量子桥 —— 量子桥的整个存在意义就是跨维度连接，
     * 玩家的反应堆在主世界、仓库在末地是完全正常的用法。正确的判据是
     * 「同一个服务端进程」：跨维度可以，跨服务端（联机存档被别的实例接管、
     * 或客户端侧的残留注册）不行。</p>
     *
     * <h2>每个条件对应的事故</h2>
     * <ul>
     *   <li>{@code isDestroyed} —— 集群已拆但还留在 locatables 里（销毁竞态）；</li>
     *   <li>{@code getCenter() == null} —— 中心已失效；</li>
     *   <li>{@code isFormed()} —— 桥没成型（缺环/缺中心），此时它没有可用节点；</li>
     *   <li>{@code isRemoved()} —— 方块实体已被移除；</li>
     *   <li>{@code center.getCluster() != cluster} —— 中心已经属于另一个集群
     *       （旧集群对象是残骸，注册表还没被清）；</li>
     *   <li>中心维度是否为 {@link ServerLevel} —— 客户端侧的对象永远不算数；</li>
     *   <li>两侧 {@code getServer()} 相同 —— 跨维度放行，跨服务端拒绝；</li>
     *   <li>{@code hasChunkAt} —— 只查不加载：<b>不</b>强制加载别人的区块；</li>
     *   <li>{@code getBlockEntity(pos) == center} —— 该位置现在确实是这台方块实体，
     *       而不是一个被替换掉的旧对象。</li>
     * </ul>
     */
    private static boolean isHealthy(Level level, QuantumCluster cluster, long frequency) {
        if (cluster.isDestroyed()) {
            return false;
        }
        var center = cluster.getCenter();
        if (center == null || center.isRemoved() || !center.isFormed()) {
            return false;
        }
        if (center.getCluster() != cluster) {
            return false;
        }
        if (!(center.getLevel() instanceof ServerLevel peerLevel)) {
            return false;
        }
        // 跨维度放行，跨服务端拒绝：联机存档被另一个实例接管时，
        // 旧实例留下的注册表记录不能拿来建连接。
        if (peerLevel.getServer() == null || peerLevel.getServer() != level.getServer()) {
            return false;
        }
        if (!peerLevel.hasChunkAt(center.getBlockPos())) {
            return false;
        }
        if (peerLevel.getBlockEntity(center.getBlockPos()) != center) {
            return false;
        }
        long remote = center.getQEFrequency();
        // 原生桥注册的是 ±qe，所以对端频率与我们的可能同号或反号。
        return remote != 0L && (remote == frequency || remote == -frequency);
    }

    // ---- 频率读取 -----------------------------------------------------------------------

    /**
     * 读槽里奇点的频率；空槽/未配对/无组件一律 0。
     *
     * <p>与 {@code QuantumBridgeBlockEntity#getQEFrequency} 同一口径：
     * {@code getOrDefault(..., 0L)} 让「没有组件」自然落到 0。</p>
     */
    private static long readFrequency(ItemStack stack) {
        if (stack.isEmpty() || !PowerCoreBlockEntity.isQuantumSingularity(stack)) {
            return 0L;
        }
        long frequency = stack.getOrDefault(AEComponents.ENTANGLED_SINGULARITY_ID, 0L);
        return frequency < 0L ? 0L : frequency;
    }
}
