package dev.voidcore.menu;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.blockentity.MatterInputConfiguration;
import dev.voidcore.structure.StructureConstruction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空升级终端（两页共用）的容器：升级树 + 核心状态。
 *
 * <p>职责三件：同步「终端是否接网 / 核心状态 / 节点购买位」；持有终端坐标与朝向；
 * 服务端权威地回答「这个终端的核心是哪一个」（{@link #getCoreForPurchase()}）。
 * 渲染全在 {@code client/UpgradeTreeScreen}，本类不含任何渲染代码，也<b>不 import 任何 AE2 类型</b>
 * （查网格的能力由 {@link CoreResolver} 注入）。</p>
 *
 * <h2>零槽位</h2>
 * <p>树是整幅画布，终端不收纳物品，成本由核心从 ME / 背包扣除。{@link #SLOT_COUNT} = 0，
 * 所以「客户端与服务端槽位数不等」这类事故在本菜单不可能发生。</p>
 *
 * <h2>数据槽（固定长度）</h2>
 * <pre>
 * 0            : 终端是否接网
 * 1            : 核心是否就绪（旧口径，供老屏幕）
 * 2 .. 65      : 节点购买位打包（每槽 32 个节点，共 2048）
 * 66 .. 97     : CoreStatus 读数块（32 槽）
 * 98 .. 105    : 多方块建造读数块（8 槽）
 * </pre>
 * <p>三个下标都是<b>推导值</b>：{@link #DATA_LEVEL_0} + {@link #LEVEL_CAPACITY} 得状态块起点，
 * 再加 {@link CoreStatus#DATA_COUNT} 得建造块起点。所以状态块长度变化时建造块自动平移，
 * 本类不需要改 —— 但客户端与服务端必须同时更新，否则读到的就是别人的字段。</p>
 *
 * <h2>核心绑定：开窗时锁定，之后只失效、不替换</h2>
 * <p>网格上可能有多台核心。开窗时取第一台可用核心，记下 <b>维度 + 坐标</b>（不是 BE 实例：
 * 区块卸载重载会重建实例，同坐标仍是同一台）。之后每次刷新按身份找回：找回 → 继续用；
 * 找不回 → {@code CORE_DISCONNECTED}，<b>绝不</b>换另一台。开窗时没有核心 →
 * 之后第一台成为绑定（latch）。这样玩家不会对着 A 的界面买到 B 的升级。</p>
 */
public class UpgradeTreeMenu extends AbstractContainerMenu {

    /** 终端是否接入 ME 网络。 */
    public static final int DATA_TERMINAL_ONLINE = 0;

    /** 核心是否就绪（旧口径；六态判定见 {@link CoreStatus}）。 */
    public static final int DATA_CORE_ONLINE = 1;

    /** 第一个购买状态槽；第 i 个节点用 {@code DATA_LEVEL_0 + i / 32}。 */
    public static final int DATA_LEVEL_0 = 2;

    /** 购买状态槽容量（固定 64 槽，不随节点数变化 —— 长度可变会让两端不等长）。 */
    public static final int LEVEL_CAPACITY = 64;

    /** 每槽打包的位数（布尔状态，1 位刚好够）。 */
    public static final int BITS_PER_NODE = 1;

    /** 每槽容纳节点数 = 32。 */
    public static final int NODES_PER_SLOT = Integer.SIZE / BITS_PER_NODE;

    /** 位打包后可同步的节点数 = 64 × 32 = 2048（网络层上限 760，永远够用）。 */
    public static final int MAX_SYNCED_NODES = LEVEL_CAPACITY * NODES_PER_SLOT;

    /** 读数块起始下标（紧跟位打包槽，中间不留洞）。 */
    public static final int DATA_STATUS = DATA_LEVEL_0 + LEVEL_CAPACITY;

    /** 多方块建造读数块起始下标（紧跟在核心读数块之后）。 */
    public static final int DATA_CONSTRUCTION = DATA_STATUS + CoreStatus.DATA_COUNT;

    /** 建造读数块的槽数（固定 8：目标/状态/已完成/总数/期望状态 id/x/y/z）。 */
    public static final int CONSTRUCTION_DATA_COUNT = 8;

    /** 数据槽总数 = 2 + 64 + 32 + 8 = 106。 */
    public static final int DATA_COUNT = DATA_CONSTRUCTION + CONSTRUCTION_DATA_COUNT;

    // ---- 建造按钮 id（`clickMenuButton` 的 id 就是这三个）-----------------------------------

    /** 一键搭建中央球体。 */
    public static final int BUILD_SPHERE_BUTTON = 0;

    /** 一键搭建物质转换环（需要球体已成型）。 */
    public static final int BUILD_RING_BUTTON = 1;

    /** 停止当前建造（只保留已放下的方块）。 */
    public static final int STOP_CONSTRUCTION_BUTTON = 2;

    /**
     * 预览中央球体的材料需求（<b>只读</b>，不建作业、不动世界）。
     *
     * <p>id 取 3 / 4：{@code clickMenuButton} 的 id 是 vanilla {@code ServerboundContainerButtonClickPacket}
     * 里的一个 byte，0..127 都是自由区间，现有只有 0/1/2。</p>
     */
    public static final int PREVIEW_SPHERE_BUTTON = 3;

    /** 预览物质转换环的材料需求（同样只读；环仍要求球体已成型）。 */
    public static final int PREVIEW_RING_BUTTON = 4;

    /**
     * 一键搭建虚境编织环（第二个环；同样以球体成型为前提，共用球心与配向）。
     *
     * <p>id 取 5 / 6：紧接 0..4，不动任何既有编号 —— 老客户端的按钮 id 编码保持不变。</p>
     */
    public static final int BUILD_WEAVING_RING_BUTTON = 5;

    /** 预览虚境编织环的材料需求（同样只读；只读约束与另两个目标完全一致）。 */
    public static final int PREVIEW_WEAVING_RING_BUTTON = 6;

    /**
     * 连续两次预览之间的最小间隔（tick）。
     *
     * <p>一次预览要遍历几千个格位（球体 7,672 / 环 2,684）并按物品问一次 ME 网络 ——
     * 连点按钮等于把这份成本乘上点击频率。0.5 秒足以覆盖正常操作节奏，又不会让玩家
     * 觉得「点了没反应」。被节流的请求<b>不会</b>被静默丢弃：见
     * {@link #previewConstruction}。</p>
     */
    public static final int PREVIEW_THROTTLE_TICKS = 10;

    /** 槽位数量 = 0（树是画布）。 */
    public static final int SLOT_COUNT = 0;

    /** 交互距离平方 = 8 格（「玩家离终端多远还能操作」，与核心的 link 距离无关）。 */
    public static final double MAX_DISTANCE_SQ = 64.0D;

    /** 开窗标题本地化键（两页共用）。 */
    public static final String TITLE_KEY = "gui.voidcore.terminal.title";

    private final BlockPos terminalPos;
    private final ContainerData data;
    /** 读数块（服务端采样、客户端接收，两向共用同一块 int[]）。 */
    private final CoreStatusData status;

    /**
     * 建造读数块。与服务端采样器不同，它背后没有活的对象：
     * 服务端每次广播前由 {@link #sampleConstruction()} 写入，客户端由网络包写入。
     */
    private final SimpleContainerData construction;

    /** Latest server-authoritative matter input settings mirrored to the client screen. */
    private MatterInputConfiguration matterInputConfiguration = MatterInputConfiguration.defaults();

    /** 开窗时绑定的核心；客户端恒 {@code null}（客户端拿不到可信 BE）。 */
    @Nullable
    private final PowerCoreBlockEntity core;

    /** 绑定的核心身份：维度 + 坐标。{@code null} = 本次开窗还没有绑定。 */
    @Nullable
    private BlockPos boundCorePos;
    @Nullable
    private ResourceKey<Level> boundCoreDim;

    /** 终端附着在宿主线缆的哪一面；与坐标一起构成「哪一个 Part」的身份。 */
    @Nullable
    private final Direction side;

    /** 终端存活判定（注入，因为需要 {@code IPartHost}）；{@code null} = 不具备该信息。 */
    @Nullable
    private final BooleanSupplier bindingValid;

    /** 核心求值接缝（注入，因为需要 {@code IGrid}）；{@code null} = 无法重新解析。 */
    @Nullable
    private final CoreResolver resolver;

    /** 开窗时的服务端玩家；客户端恒 {@code null}。 */
    @Nullable
    private final ServerPlayer owner;

    /**
     * 开窗那一刻的维度（{@code owner.level()}）。客户端恒 {@code null}。
     *
     * <p>绑定有效性里判「玩家还在终端所在维度」用它，<b>不</b>用核心的维度：
     * 一张 AE 网格可以跨维度连机器（ME 网络本身不限制维度），拿核心维度去比玩家维度
     * 会把合法的跨维度核心误判成失效。</p>
     */
    @Nullable
    private final Level terminalLevel;

    /** 本次更新解析出的活核心（每次广播重算一次，供读数与位打包共用）。 */
    @Nullable
    private PowerCoreBlockEntity liveCore;

    /** 本次更新的节点表（id 排序），每个 tick 取一次 —— 位打包每 tick 要问 2048 次节点状态。 */
    private java.util.List<dev.voidcore.logic.Upgrade> nodes = java.util.List.of();

    /** 上次更新时绑定核心是否可用；{@code null} = 还没更过（首次不算变化）。 */
    @Nullable
    private Boolean lastCoreUsable;

    /** 本次终端会话中已提示过的未知存档升级。 */
    private final java.util.Set<String> reportedUnknownUpgrades = new java.util.HashSet<>();

    /**
     * 最近一次收到的材料预演报告（<b>仅客户端</b>有值）。
     *
     * <p>服务端这个字段恒 {@code null}：报告由本类算完直接发出去，不需要自己再存一份
     * （回到本类的服务端实例只会是「上一台核心的旧结论」）。</p>
     */
    @Nullable
    private StructureConstruction.MaterialPreview constructionPreview;

    /**
     * 每个目标各自的<b>缓存报告</b>（仅服务端用来做节流重发）。
     *
     * <p><b>必须按目标分开存</b>：球体与环是两个不同的按钮、两份不同的数字。若共用一格，
     * 10 tick 内先点球体再点环，环请求会被节流而重发出一份 <b>SPHERE</b> 的报告 ——
     * 界面上的目标对不上，只能一直等一个永远不会来的结果。用
     * {@link java.util.EnumMap} 让「一台核心 × 一个目标」各自独立计时。</p>
     */
    private final java.util.Map<StructureConstruction.Target, CachedPreview> previewCache =
            new java.util.EnumMap<>(StructureConstruction.Target.class);

    /**
     * 一条节流缓存：算它的那一刻（gameTime）+ 那份报告 + 为哪台核心算的。
     *
     * <p>{@code core} 参与判定：同一个界面可能先后绑定不同核心（核心被拆后重放、
     * 区块重载重建实例），拿旧核心的数字冒充新核心的同样是「卡住等不到结果」。</p>
     */
    private record CachedPreview(long gameTime, StructureConstruction.MaterialPreview preview,
                                 PowerCoreBlockEntity core) {
    }

    // ---- 构造 -----------------------------------------------------------------------------

    /** 客户端构造（{@code IMenuTypeExtension.create} 调用）：只读坐标与朝向，数据槽靠网络包灌入。 */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, FriendlyByteBuf buf) {
        this(menuType, containerId, playerInventory, buf.readBlockPos(),
                // 读数块是**另外**登记的（见公共构造），这里只分配位打包块的长度。
                new SimpleContainerData(DATA_STATUS),
                null, readSide(buf), null, null);
    }

    /** 从 buffer 读朝向，写法与 {@code PartLocator#readFromPacket} 对称。 */
    @Nullable
    private static Direction readSide(FriendlyByteBuf buf) {
        if (!buf.readBoolean()) {
            return null;
        }
        int ordinal = buf.readByte();
        Direction[] values = Direction.values();
        // 越界退化 null（= 中心）而不是 Direction.values()[200] 崩客户端。
        return ordinal < 0 || ordinal >= values.length ? null : values[ordinal];
    }

    /** 旧服务端构造（无核心、无朝向）：兼容重载，{@link #getCoreForPurchase()} 恒 null。 */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data) {
        this(menuType, containerId, playerInventory, terminalPos, data, null, null, null, null);
    }

    /** 服务端构造（带核心与朝向，无存活判定）。 */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data,
                           @Nullable PowerCoreBlockEntity core, @Nullable Direction side) {
        this(menuType, containerId, playerInventory, terminalPos, data, core, side, null, null);
    }

    /** 服务端构造（带终端存活判定）。 */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data,
                           @Nullable PowerCoreBlockEntity core, @Nullable Direction side,
                           @Nullable BooleanSupplier bindingValid) {
        this(menuType, containerId, playerInventory, terminalPos, data, core, side, bindingValid, null);
    }

    /**
     * 服务端构造（完整）：{@code data} 只负责位打包块，长度必须是 {@link #DATA_STATUS}；
     * 读数块由本类自己登记在它之后。
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data,
                           @Nullable PowerCoreBlockEntity core, @Nullable Direction side,
                           @Nullable BooleanSupplier bindingValid, @Nullable CoreResolver resolver) {
        super(menuType, containerId);
        this.terminalPos = Objects.requireNonNull(terminalPos, "terminalPos");
        Objects.requireNonNull(data, "data");
        if (data.getCount() != DATA_STATUS) {
            // 长度错位会让「等级」读到状态位上，表现为核心在线却显示「核心未连接」。
            throw new IllegalStateException("UpgradeTreeMenu 数据槽数量 " + data.getCount()
                    + " != " + DATA_STATUS + "（不含读数块）");
        }
        this.core = core;
        this.side = side;
        this.bindingValid = bindingValid;
        this.resolver = resolver;
        this.owner = playerInventory != null
                && playerInventory.player instanceof ServerPlayer sp ? sp : null;
        this.terminalLevel = this.owner == null ? null : this.owner.level();
        this.status = new CoreStatusData();
        this.construction = new SimpleContainerData(CONSTRUCTION_DATA_COUNT);
        if (resolver != null) {
            bindIdentity(core);
            this.status.bind(this::sampleStatus);
            // 服务端：节点状态必须与读数读**同一台**核心（本次更新 latch 的那一台），
            // 否则「A 核心的读数 + B 核心的购买状态」会同时出现在一个界面里。
            // 客户端仍用传进来的容器（网络包写入）。
            this.data = liveData(resolver::terminalConnected, this::latchedCore, this::purchasedAt);
        } else {
            this.data = data;
        }
        if (this.slots.size() != SLOT_COUNT) {
            throw new IllegalStateException("UpgradeTreeMenu 槽位数 " + this.slots.size()
                    + " != " + SLOT_COUNT + "（本菜单零槽位）");
        }
        this.addDataSlots(this.data);
        this.addDataSlots(this.status);
        this.addDataSlots(this.construction);

        // 记录「玩家最近一次有效操作的核心」给管理命令（关窗不清，靠执行时重新校验）。
        // 只在 core 与 side 都非 null 时记：缺任一项说明本次开窗没建立完整绑定。
        recordBinding(core);
    }

    /** 记下核心身份（维度 + 坐标）。维度未知的核心不算可绑定（{@code null} 时不动作）。 */
    private void bindIdentity(@Nullable PowerCoreBlockEntity core) {
        if (core == null || core.getLevel() == null) {
            return;
        }
        this.boundCorePos = core.getBlockPos();
        this.boundCoreDim = core.getLevel().dimension();
    }

    // ---- 广播钩子 -------------------------------------------------------------------------

    /** 初始全量下发前先采样，避免客户端先看到一帧全 0（SYNCING）。 */
    @Override
    public void sendAllDataToRemote() {
        beginUpdate();
        super.sendAllDataToRemote();
        if (this.owner != null) {
            dev.voidcore.upgrade.net.MatterInputConfigurationHandler.sendInitial(this, this.owner);
        }
        // 用初始同步作为「基线态」：开窗时若不是 READY（最典型是还没放核心），
        // 之后变成 READY 必须算一次翻转，否则队列要等到下一帧变化或重开界面才出现。
        this.lastCoreUsable = this.status.snapshot().isReady();
    }

    /**
     * 每 tick 增量同步前采样一次。<b>每次更新只解析一次网格</b>：原版会为每个数据槽各调一次
     * {@code DataSlot.get()}，在 {@code get()} 里查网格等于每 tick 查 74 次。
     */
    @Override
    public void broadcastChanges() {
        beginUpdate();
        super.broadcastChanges();
        // 先让客户端拿到本 tick 的数据槽，再补一次队列同步（见方法注释）。
        notifyCoreTransition();
        reportUnknownUpgrades();
    }

    private void reportUnknownUpgrades() {
        var snapshot = dev.voidcore.upgrade.UpgradeTreeHolder.current();
        PowerCoreBlockEntity live = this.resolver == null ? this.core : this.liveCore;
        if (this.owner == null || live == null || snapshot == null
                || !dev.voidcore.upgrade.UpgradeTreeHolder.isAvailable()) {
            return;
        }
        java.util.List<String> unknown = new java.util.ArrayList<>();
        for (var id : live.getLevels().asMap().keySet()) {
            String nodeId = dev.voidcore.VoidCore.MODID.equals(id.getNamespace())
                    ? id.getPath() : id.toString();
            if (snapshot.getNode(nodeId).isEmpty()
                    && this.reportedUnknownUpgrades.add(id.toString())) {
                unknown.add(id.toString());
            }
        }
        if (!unknown.isEmpty()) {
            this.owner.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                    "voidcore.msg.upgrade.unknown_saved", String.join(", ", unknown)), false);
        }
    }

    /** 解析一次活核心，再让读数块采样 —— 位打包回调与读数都读同一个 {@link #liveCore}。 */
    private void beginUpdate() {
        if (this.resolver != null) {
            boolean wasBound = this.boundCorePos != null;
            // resolveLive 同时负责「开窗时没有核心」的迟到绑定（latch 一次，之后只失效不替换）。
            this.liveCore = resolveLive();
            this.nodes = dev.voidcore.upgrade.server.ServerUpgradeAccess.all();
            if (!wasBound && this.liveCore != null) {
                // 开窗时没有核心、之后第一台出现了：这次绑定同样要记进 CoreAccessService，
                // 否则「界面上明明显示着核心」而队列命令却说「没有绑定记录」。
                recordBinding(this.liveCore);
            }
        }
        this.status.refresh();
        // 建造读数必须与读数块用**同一台**核心采样（liveCore 刚在上一行解析出来）。
        // 放在这里而不是 DataSlot.get()：get 每 tick 会被问 82 次，而进度只需采样一次。
        sampleConstruction();
    }

    /**
     * 把 {@link StructureConstruction#progress()} 写进建造读数块。
     *
     * <p>没有核心（或核心已不在）时写全 0 = 「目标无 / IDLE / 0 / 0」：读数必须是<b>此刻</b>的，
     * 不能把上一台核心的进度留在一个已经不指向它的界面上。</p>
     */
    private void sampleConstruction() {
        // 只在服务端采样：客户端没有可信 BE，读数只能来自网络包（覆盖它会把界面清零）。
        if (this.owner == null) {
            return;
        }
        applyProgress(progressOf(this.liveCore));
    }

    /** 把一份进度写进 8 个槽；{@code null} = 没有核心 / 没有引擎 → 全 0（IDLE + 零进度）。 */
    private void applyProgress(@Nullable StructureConstruction.Progress progress) {
        for (int i = 0; i < CONSTRUCTION_DATA_COUNT; i++) {
            this.construction.set(i, progress == null ? 0 : encode(progress, i));
        }
    }

    /** 服务端读核心的建造进度；核心为 {@code null}（或没有引擎）时返回 {@code null}。 */
    @Nullable
    private static StructureConstruction.Progress progressOf(@Nullable PowerCoreBlockEntity core) {
        if (core == null) {
            return null;
        }
        StructureConstruction engine = core.getStructureConstruction();
        return engine == null ? null : engine.progress();
    }

    /**
     * 建造读数槽内的目标编码（与 {@link StructureConstruction.Target} 的序数<b>无关</b>）。
     *
     * <p>单独定义成常量是因为它们同时被 {@code switch} 的分支标签与文档引用；
     * 散落的字面量 1/2/3 一旦有人改动，编译不会报错，只有界面会显示错的结构。</p>
     */
    private static final int TARGET_CODE_SPHERE = 1;
    private static final int TARGET_CODE_RING = 2;
    private static final int TARGET_CODE_WEAVING_RING = 3;

    /**
     * 线格式（8 槽，两端必须一致）：
     * <pre>
     * 0 目标(0 无 / 1 球体 / 2 环 / 3 编织环)  1 阶段序数  2 已完成  3 总数  4 期望方块状态 id(0=无)  5 x  6 y  7 z
     * </pre>
     */
    private static int encode(StructureConstruction.Progress progress, int index) {
        return switch (index) {
            case 0 -> targetCode(progress.target());
            case 1 -> progress.phase() == null ? 0 : progress.phase().ordinal();
            case 2 -> progress.completed();
            case 3 -> progress.total();
            // 0 是「无具体格位」的哨兵值，和 BlockState 的真实 id 不重叠（id 0 是空气，
            // 而空气永远不会是期望状态）。
            case 4 -> progress.expected() == null ? 0 : Block.getId(progress.expected());
            case 5 -> progress.position() == null ? 0 : progress.position().getX();
            case 6 -> progress.position() == null ? 0 : progress.position().getY();
            case 7 -> progress.position() == null ? 0 : progress.position().getZ();
            default -> 0;
        };
    }

    /**
     * 目标编码：{@code 0} = 无，{@code 1} = 球体，{@code 2} = 物质转换环，
     * {@code 3} = 虚境编织环（与 {@link #decodeTarget(int)} 成对）。
     *
     * <p><b>3 是显式新增的一位，不是「非 1 即 2」的兜底</b>：旧写法是
     * {@code target == SPHERE ? 1 : 2}，那会把第三个目标静默编码成环 —— 界面会拿
     * 物质转换环的报告去画编织环的卡片与进度行。所以这里改成穷举 switch。</p>
     */
    private static int targetCode(@Nullable StructureConstruction.Target target) {
        if (target == null) {
            return 0;
        }
        return switch (target) {
            case SPHERE -> TARGET_CODE_SPHERE;
            case RING -> TARGET_CODE_RING;
            case WEAVING_RING -> TARGET_CODE_WEAVING_RING;
        };
    }

    /** 反解目标；未知编码（坏包 / 新版本多发）退化成 {@code null} 而不是抛。 */
    @Nullable
    private static StructureConstruction.Target decodeTarget(int code) {
        return switch (code) {
            case TARGET_CODE_SPHERE -> StructureConstruction.Target.SPHERE;
            case TARGET_CODE_RING -> StructureConstruction.Target.RING;
            case TARGET_CODE_WEAVING_RING -> StructureConstruction.Target.WEAVING_RING;
            default -> null;
        };
    }

    /** 记录「玩家最近一次有效操作的核心」（只在对命令有意义时调用：核心 + 朝向都在）。 */
    private void recordBinding(PowerCoreBlockEntity core) {
        if (core == null || this.side == null || this.owner == null || this.owner.level() == null) {
            return;
        }
        dev.voidcore.upgrade.queue.craft.CoreAccessService.get().record(
                this.owner, core, this.terminalPos, this.side, this.owner.level().getGameTime());
    }

    /**
     * 核心 {@code READY ↔ 非 READY} 翻转时给开窗玩家重发一次同步 —— <b>在广播之后</b>发，
     * 客户端先拿到本 tick 的读数，再拿到队列视图。
     *
     * <p><b>为什么比的是 {@code isReady()} 而不是 {@code hasReadings()}</b>：
     * 队列的发送目标是「就绪的核心」（读取侧只会为 READY 的核心解析队列）。
     * 若拿 {@code hasReadings()} 比，{@code CORE_NOT_READY → READY} 这种最关键的
     * 「核心通电了，队列该出现了」的转换会被判成「没变化」而漏发。</p>
     *
     * <p>队列是<b>某个核心</b>的数据，包里的队列段按「玩家当前菜单绑定」求出。核心被拆后
     * 若不再发一次，客户端会一直显示上一台机器的队列；反向（核心恢复就绪）则要立刻把队列补上。
     * 只在翻转那一刻发，不是每 tick。</p>
     */
    private void notifyCoreTransition() {
        boolean ready = this.status.snapshot().isReady();
        Boolean previous = this.lastCoreUsable;
        this.lastCoreUsable = ready;
        if (previous == null || previous == ready) {
            return;
        }
        if (this.owner == null || this.owner.containerMenu != this) {
            return;   // 已经换成别的界面：再发一次只会搅乱客户端状态
        }
        dev.voidcore.upgrade.net.UpgradeTreeSyncSender.sendTo(this.owner);
        if (ready) {
            dev.voidcore.upgrade.net.MatterInputConfigurationHandler.sendInitial(this, this.owner);
        }
    }

    /** 本次更新解析出的核心（{@code null} = 没有），供位打包回调与读数共用。 */
    @Nullable
    private PowerCoreBlockEntity latchedCore() {
        return this.liveCore;
    }

    /**
     * 第 {@code nodeIndex} 个节点的购买状态，读<b>本次更新 latch 的那一台</b>核心。
     *
     * <p>节点表在 {@link #beginUpdate()} 里每 tick 取一次（{@code ServerUpgradeAccess.all()}
     * 本身按 generation 缓存，但位打包每 tick 要问 2048 次，逐次调用是 2048 次方法调用 +
     * 缓存查找）。这里只做「下标 → id → 查等级」。</p>
     */
    private int purchasedAt(int nodeIndex) {
        PowerCoreBlockEntity live = this.liveCore;
        if (live == null || nodeIndex < 0 || nodeIndex >= this.nodes.size()) {
            return 0;
        }
        return live.getLevel(this.nodes.get(nodeIndex).id()) > 0 ? 1 : 0;
    }

    // ---- 数据访问 -------------------------------------------------------------------------

    /** 读原始数据槽（越界返回 0，不抛）。读数块走自己的数组，位打包块走注入的 ContainerData。 */
    public int getData(int index) {
        if (index < 0 || index >= DATA_COUNT) {
            return 0;
        }
        if (index >= DATA_CONSTRUCTION) {
            return this.construction.get(index - DATA_CONSTRUCTION);
        }
        return index >= DATA_STATUS ? this.status.get(index - DATA_STATUS) : this.data.get(index);
    }

    /** 终端是否接入 ME 网络。 */
    public boolean isTerminalOnline() {
        return getData(DATA_TERMINAL_ONLINE) != 0;
    }

    /**
     * 核心是否<b>就绪</b>（连接状态恰为 READY）。
     *
     * <p>回答的是「能不能买」：核心没通电时读数是真实的但升级会失败，
     * 界面该显示「核心未就绪」。要区分「在不在」请读 {@link #getCoreStatus()} 的 connection。</p>
     */
    public boolean isCoreOnline() {
        return this.status.snapshot().isReady();
    }

    /** 共享读数块（「核心状态」页用它渲染）。 */
    public CoreStatus getCoreStatus() {
        return this.status.snapshot();
    }

    public MatterInputConfiguration matterInputConfiguration() {
        return this.matterInputConfiguration;
    }

    public boolean acceptMatterInputConfiguration(int payloadContainerId,
                                                  MatterInputConfiguration configuration) {
        if (configuration == null || payloadContainerId != this.containerId) {
            return false;
        }
        this.matterInputConfiguration = configuration;
        return true;
    }

    /**
     * 建造进度（「多方块建造」页用它渲染）。
     *
     * <p>两向共用：服务端读到的是自己刚采样出去的那份，客户端读到的是网络包写进来的那份。
     * 没有核心时读出 {@code (null, IDLE, 0, 0, null, null)} —— 界面据此显示「未开始」，
     * 而不是上一台核心残留的进度。</p>
     *
     * <p><b>解码是宽容的</b>：阶段序数与方块状态 id 越界（坏包、或客户端版本落后）都退化成
     * {@code IDLE} / {@code null} 的细节，绝不抛异常 —— 一个坏包不该让界面崩掉。</p>
     */
    public StructureConstruction.Progress getConstructionProgress() {
        StructureConstruction.Target target = decodeTarget(getData(DATA_CONSTRUCTION));
        StructureConstruction.Phase[] phases = StructureConstruction.Phase.values();
        int phaseOrdinal = getData(DATA_CONSTRUCTION + 1);
        StructureConstruction.Phase phase = phaseOrdinal < 0 || phaseOrdinal >= phases.length
                ? StructureConstruction.Phase.IDLE
                : phases[phaseOrdinal];
        int completed = Math.max(0, getData(DATA_CONSTRUCTION + 2));
        int total = Math.max(0, getData(DATA_CONSTRUCTION + 3));
        int stateId = getData(DATA_CONSTRUCTION + 4);
        BlockState expected = null;
        BlockPos position = null;
        // stateById 对未知 id 返回空气（不抛），所以「是不是有效细节」只能靠 isAir 判断：
        // 空气永远不可能是期望状态。
        if (stateId != 0) {
            BlockState decoded = Block.stateById(stateId);
            if (!decoded.isAir()) {
                expected = decoded;
                position = new BlockPos(getData(DATA_CONSTRUCTION + 5),
                        getData(DATA_CONSTRUCTION + 6), getData(DATA_CONSTRUCTION + 7));
            }
        }
        return new StructureConstruction.Progress(target, phase, completed, total, position, expected);
    }

    /** 第 {@code slot} 个节点是否已购买（1/0；越界与未同步都是 0）。 */
    public int levelOfSlot(int slot) {
        if (slot < 0 || slot >= MAX_SYNCED_NODES) {
            return 0;
        }
        return BitPacking.unpack(this.data.get(DATA_LEVEL_0 + BitPacking.slotOf(slot)),
                BitPacking.bitOf(slot));
    }

    public BlockPos getTerminalPos() {
        return this.terminalPos;
    }

    /** 终端附着在宿主线缆的哪一面；{@code null} = 中心 / 客户端未知。 */
    @Nullable
    public Direction getSide() {
        return this.side;
    }

    // ---- 材料预演（按需、只读）-----------------------------------------------------------

    /**
     * 最近一次收到的材料预演报告；<b>客户端</b>为网络包写入的那份，服务端为 {@code null}。
     *
     * <p><b>它是「点过一次按钮的结果」，不是「此刻的实时状态」</b>：不做自动 tick 重算、
     * 也没有重试循环。界面想刷新就再点一次按钮。</p>
     *
     * <p><b>永远不做跨菜单 / 跨目标推断</b>：报告里带着核心坐标与目标，界面应当据此判断
     * 「这份报告还属于我现在看的东西吗」，不要让菜单去猜。</p>
     */
    @Nullable
    public StructureConstruction.MaterialPreview getConstructionPreview() {
        return this.constructionPreview;
    }

    /**
     * 清掉手上的预演报告（客户端在<b>动作前 / 退出页签 / 连接变化</b>时调用）。
     *
     * <p>不清会怎样：玩家点了「预览球体」→ 关界面 → 对另一台核心再开 → 界面上还挂着
     * 上一台的数字。清空是廉价的，留着误导读数是昂贵的。</p>
     *
     * <p>服务端调用它是无害的空操作（那份状态本来就恒为 {@code null}）。</p>
     */
    public void clearConstructionPreview() {
        this.constructionPreview = null;
    }

    /**
     * 客户端接收一份报告：<b>只接受属于本菜单</b>的那一份。
     *
     * <p>两道过滤：{@code containerId} 必须等于本菜单的 id（挡住「旧界面的报告写进新界面」），
     * 且报告不能为 {@code null}。</p>
     *
     * <p><b>这里不判「报告属于哪台核心 / 哪个目标」</b>：客户端本来就没有可信的核心绑定
     * （{@code boundCorePos} 只在服务端由 resolver 建立）。所以归属的另一半交给界面：
     * 它把 {@link StructureConstruction.MaterialPreview#target()} 与
     * {@link StructureConstruction.MaterialPreview#corePos()} 和自己正在显示的东西比对，
     * 不一致就不画。菜单不猜界面在看哪一页。</p>
     *
     * @return 是否接收
     */
    public boolean acceptConstructionPreview(int payloadContainerId,
                                             @Nullable StructureConstruction.MaterialPreview preview) {
        if (preview == null || payloadContainerId != this.containerId) {
            return false;
        }
        this.constructionPreview = preview;
        return true;
    }

    // ---- 权威核心解析 ---------------------------------------------------------------------

    /**
     * 服务端权威：这个终端<b>此刻</b>可操作的核心。购买与队列请求都用它。
     *
     * <p>每次调用都重新校验，不缓存实例：开窗到点击之间可能发生区块卸载重载
     * （BE 被重建，旧实例 {@code isRemoved()} 未必为 true）、核心被拆、终端被换。
     * 解析不到就返回 {@code null}，<b>不退回</b>开窗时那个实例 ——
     * 那正是「A 的界面买到 B 的升级」的成因。</p>
     *
     * <p><b>不做隐式选择</b>：只有开窗时就绑定了核心的菜单才可能返回非 null。
     * 没绑定的菜单不会在点击时才去网格上抓一台 —— 那等于让一次点击决定「给谁升级」。</p>
     *
     * <p>五道闸门：终端存活、终端仍在玩家当前维度且在交互距离内、核心身份仍绑定、
     * 核心未被移除、核心 AE 节点活跃（{@code isActive()}）。</p>
     */
    @Nullable
    public PowerCoreBlockEntity getCoreForPurchase() {
        if (this.resolver == null && this.core == null) {
            return null;   // 客户端实例
        }
        if (this.boundCorePos == null || this.boundCoreDim == null) {
            return null;   // 本次开窗从未绑定核心：拒绝，而不是现场挑一台
        }
        if (!isTerminalOperable()) {
            return null;   // 终端被拆 / 玩家换了维度 / 走远了
        }
        PowerCoreBlockEntity live = this.resolver == null
                ? this.core
                : this.resolver.resolve(this.boundCorePos, this.boundCoreDim);
        if (live == null || live.isRemoved()) {
            return null;   // 绑定的那台不在了（不换人）
        }
        if (!live.getBlockPos().equals(this.boundCorePos)) {
            return null;   // 防御 resolver 实现出错时静默换核心
        }
        // 就绪闸门：终端要求 AE 节点活跃（通电且拿到频道）。
        // FE 直出的独立核心不走这条路径 —— 那是 PowerCoreMenu 的 READY 语义，
        // 终端这里仍然如实报「未就绪」（读数照常显示真实 FE）。
        return live.getMainNode().isActive() ? live : null;
    }

    /** 终端本身是否还能操作：Part 还在、玩家仍在终端维度（开窗时那个）、且在 8 格内。 */
    private boolean isTerminalOperable() {
        ServerPlayer player = this.owner;
        if (player == null) {
            return false;   // 没有玩家上下文：无法校验维度与距离
        }
        // 复用 stillValid：它与服务端每 tick 的关窗判定同一条规则，不另写一套。
        return stillValid(player);
    }

    /**
     * 当前网格上绑定的核心；<b>未绑定时会 latch 第一台可用核心</b>（仅用于显示读数）。
     *
     * <p>与 {@link #getCoreForPurchase()} 的区别：这里允许「开窗时没有核心、之后出现了」
     * 的显示跟随，因为界面必须能在玩家放核心之前打开，并在放好之后立刻显示真实读数。
     * 但<b>购买路径不走这里</b>（见上一条）。</p>
     */
    @Nullable
    private PowerCoreBlockEntity resolveLive() {
        CoreResolver r = this.resolver;
        if (r == null) {
            return this.core;
        }
        if (this.boundCorePos != null && this.boundCoreDim != null) {
            PowerCoreBlockEntity rebound = r.resolve(this.boundCorePos, this.boundCoreDim);
            // 找回失败【不】回退到 firstCore()：那是「换个核心继续显示」，本类禁止。
            return rebound == null || rebound.isRemoved() ? null : rebound;
        }
        PowerCoreBlockEntity first = r.firstCore();
        if (first == null || first.isRemoved()) {
            return null;
        }
        bindIdentity(first);
        return first;
    }

    /**
     * 采样读数。判定优先级：<b>终端断开 &gt; 从未找到 &gt; 曾绑定但现在不在 &gt;
     * 节点未就绪 &gt; 就绪</b>。先判终端 —— 终端自己不在网络上时说「核心未连接」是把原因说错一层。
     */
    private CoreStatus sampleStatus() {
        CoreResolver r = this.resolver;
        if (r == null) {
            PowerCoreBlockEntity only = this.core;
            if (only == null || only.isRemoved()) {
                return CoreStatusData.sample(null, CoreStatus.Connection.CORE_NOT_FOUND);
            }
            return CoreStatusData.sample(only, readyConnection(only));
        }
        if (!r.terminalConnected()) {
            return CoreStatusData.sample(null, CoreStatus.Connection.TERMINAL_DISCONNECTED);
        }
        PowerCoreBlockEntity live = this.liveCore;
        if (live == null) {
            // 区分「从来没有过」（装配问题）与「有过但现在没了」（断连）：给玩家的建议不同。
            return CoreStatusData.sample(null, this.boundCorePos == null
                    ? CoreStatus.Connection.CORE_NOT_FOUND
                    : CoreStatus.Connection.CORE_DISCONNECTED);
        }
        return CoreStatusData.sample(live, readyConnection(live));
    }

    /**
     * 核心存在时的连接状态：AE 节点活跃即 READY，否则 CORE_NOT_READY（读数照常保留）。
     *
     * <p><b>装兼容卡也不例外</b>：FE 直出可以在 ME 网络之外工作，那是<b>独立核心</b>
     * （{@code PowerCoreMenu}）的 READY 语义。终端是 ME 网络的一部分，
     * 它的核心没通电时升级一定失败，所以这里如实报未就绪。</p>
     */
    private static CoreStatus.Connection readyConnection(PowerCoreBlockEntity core) {
        return core.getMainNode().isActive()
                ? CoreStatus.Connection.READY
                : CoreStatus.Connection.CORE_NOT_READY;
    }

    // ---- 位打包数据源 ---------------------------------------------------------------------

    /**
     * 位打包块的数据源。回调每 tick 被调用 32 次（每槽一次），所以<b>不许在这里查网格</b>：
     * 核心由 {@code coreOnline} / {@code coreForNodes} 两个供给器提供，菜单把
     * 「本次更新解析出的那一台」传进来（见 {@link #beginUpdate()}）。
     *
     * @param terminalOnline 终端是否接入 ME 网络
     * @param coreForNodes   本次更新要读节点状态的<b>唯一</b>核心；{@code null} = 无核心（全 0）
     */
    public static ContainerData liveData(BooleanSupplier terminalOnline,
                                         java.util.function.Supplier<PowerCoreBlockEntity> coreForNodes,
                                         IntUnaryOperator purchasedByNode) {
        Objects.requireNonNull(terminalOnline, "terminalOnline");
        Objects.requireNonNull(coreForNodes, "coreForNodes");
        Objects.requireNonNull(purchasedByNode, "purchasedByNode");
        return new ContainerData() {

            @Override
            public int get(int index) {
                if (index == DATA_TERMINAL_ONLINE) {
                    return terminalOnline.getAsBoolean() ? 1 : 0;
                }
                if (index == DATA_CORE_ONLINE) {
                    PowerCoreBlockEntity live = coreForNodes.get();
                    return live != null && live.getMainNode().isActive() ? 1 : 0;
                }
                int slotIndex = index - DATA_LEVEL_0;
                if (slotIndex < 0 || slotIndex >= LEVEL_CAPACITY) {
                    return 0;
                }
                // 32 个节点打包成一个 int；同一槽内所有位读同一个核心（单次 latch）。
                int base = slotIndex * NODES_PER_SLOT;
                int packed = 0;
                for (int bit = 0; bit < NODES_PER_SLOT; bit++) {
                    int nodeIndex = base + bit;
                    if (nodeIndex >= MAX_SYNCED_NODES) {
                        break;
                    }
                    if (purchasedByNode.applyAsInt(nodeIndex) > 0) {
                        packed = BitPacking.pack(packed, bit, true);
                    }
                }
                return packed;
            }

            @Override
            public void set(int index, int value) {
                // 客户端回包方向：状态只由服务端写。
            }

            @Override
            public int getCount() {
                return DATA_STATUS;
            }
        };
    }

    // ---- AbstractContainerMenu ------------------------------------------------------------

    /** 玩家存活 + 距终端 ≤ 8 格 + 仍在与开窗时相同的维度 + 终端 Part 仍在原位。 */
    @Override
    public boolean stillValid(Player player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        Level level = player.level();
        if (level == null) {
            return false;
        }
        // 维度必须还是开窗时那个：终端方块在旧维度的坐标上，玩家换了维度就不该继续操作
        // （距离是按终端坐标算的，跨维度比较毫无意义）。
        if (this.terminalLevel != null && level != this.terminalLevel) {
            return false;
        }
        if (player.distanceToSqr(Vec3.atCenterOf(this.terminalPos)) > MAX_DISTANCE_SQ) {
            return false;
        }
        // bindingValid 为 null 只出现在客户端与旧五参构造：它们本来没有终端身份可言。
        return this.bindingValid == null || this.bindingValid.getAsBoolean();
    }

    /** Shift+点击搬运：零槽位，永远搬不动（返回 EMPTY 而不是原栈，否则 vanilla 会以为成功）。 */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    /**
     * 建造按钮与<b>材料预演</b>按钮。id 是 {@link #BUILD_SPHERE_BUTTON} /
     * {@link #BUILD_RING_BUTTON} / {@link #STOP_CONSTRUCTION_BUTTON} /
     * {@link #PREVIEW_SPHERE_BUTTON} / {@link #PREVIEW_RING_BUTTON} /
     * {@link #BUILD_WEAVING_RING_BUTTON} / {@link #PREVIEW_WEAVING_RING_BUTTON}，
     * 其余 id 一律忽略（本菜单没有其它按钮）。
     *
     * <h2>三道闸</h2>
     * <ol>
     *   <li><b>点击者是真正的开窗玩家</b>：客户端可以伪造按钮 id，但不能伪造自己是谁；</li>
     *   <li><b>核心取的是这一次实时解析的结果</b>（{@link #getCoreForPurchase()}），不用开窗时那个实例
     *       —— 期间核心可能被拆、区块可能重载；</li>
     *   <li><b>绑定谓词交给引擎每 tick 复查</b>：关窗/断线/换维度时它自己转 {@code PAUSED}。</li>
     * </ol>
     *
     * <p><b>为什么 stop 只认作业发起者</b>：一个终端可能被多个玩家打开，谁都能点停止就等于
     * 谁都能中断别人的建造。引擎的 {@code cancel(ServerPlayer)} 内部做这个判断。</p>
     *
     * <p><b>预览走完全相同的闸 1 / 闸 2</b>：预览会读世界并读到「这台核心缺什么」，
     * 虽然不改任何东西，但一个无效绑定下的预览等于把别的核心的数据喂给这个界面。</p>
     */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        // 闸 1：真正的开窗玩家（不是别人，也不是客户端自报的身份）。
        if (this.owner == null || this.owner != serverPlayer || serverPlayer.containerMenu != this) {
            return false;
        }
        if (id != BUILD_SPHERE_BUTTON && id != BUILD_RING_BUTTON && id != STOP_CONSTRUCTION_BUTTON
                && id != PREVIEW_SPHERE_BUTTON && id != PREVIEW_RING_BUTTON
                && id != BUILD_WEAVING_RING_BUTTON && id != PREVIEW_WEAVING_RING_BUTTON) {
            return false;
        }
        // 闸 2：这一次实时解析出来的核心。
        PowerCoreBlockEntity core = getCoreForPurchase();
        if (core == null) {
            return false;
        }
        return switch (id) {
            case BUILD_SPHERE_BUTTON -> beginConstruction(core, serverPlayer,
                    StructureConstruction.Target.SPHERE);
            case BUILD_RING_BUTTON -> beginConstruction(core, serverPlayer,
                    StructureConstruction.Target.RING);
            case BUILD_WEAVING_RING_BUTTON -> beginConstruction(core, serverPlayer,
                    StructureConstruction.Target.WEAVING_RING);
            case STOP_CONSTRUCTION_BUTTON -> stopConstruction(core, serverPlayer);
            case PREVIEW_SPHERE_BUTTON -> previewConstruction(core, serverPlayer,
                    StructureConstruction.Target.SPHERE);
            case PREVIEW_RING_BUTTON -> previewConstruction(core, serverPlayer,
                    StructureConstruction.Target.RING);
            case PREVIEW_WEAVING_RING_BUTTON -> previewConstruction(core, serverPlayer,
                    StructureConstruction.Target.WEAVING_RING);
            default -> false;
        };
    }

    /** 启动一次建造；闸 3 的谓词在这里交给引擎，之后每 tick 由它复查。 */
    private boolean beginConstruction(PowerCoreBlockEntity core, ServerPlayer player,
                                      StructureConstruction.Target target) {
        StructureConstruction engine = core.getStructureConstruction();
        if (engine == null) {
            return false;
        }
        // 立即回读一次读数，让界面在同一个 tick 就看到 RUNNING 或失败原因，
        // 不必等下一次 broadcastChanges。用刚操作的那台核心读，不依赖 liveCore。
        engine.start(player, target, () -> player.containerMenu == this && getCoreForPurchase() == core);
        applyProgress(progressOf(core));
        // 世界已经开始变了：缓存的预演数字不再描述「此刻开工要花多少」，直接丢掉。
        this.previewCache.clear();
        return true;
    }

    /** 停止建造：引擎内部再判一次「是不是你发起的作业」。 */
    private boolean stopConstruction(PowerCoreBlockEntity core, ServerPlayer player) {
        StructureConstruction engine = core.getStructureConstruction();
        if (engine == null) {
            return false;
        }
        engine.cancel(player);
        applyProgress(progressOf(core));
        // 停止后世界状态与「上次预览时」不同（已经放下去的那些方块不会回滚），缓存作废。
        this.previewCache.clear();
        return true;
    }

    /**
     * 材料预演：算一次只读报告并发回给<b>请求者本人</b>。
     *
     * <h2>它不改任何状态</h2>
     * <p>不建作业、不取消作业、不动 {@link #construction} 数据槽、不动背包与世界、
     * 不加载区块 —— 那些事全在 {@link StructureConstruction#preview} 的「只读」约束里。</p>
     *
     * <h2>节流：<b>按目标分开</b>，且必须给客户端一个回应</h2>
     * <p>一次扫描要遍历几千个格位，连点按钮等于把成本乘上点击频率，所以有一个很短的窗口
     * （{@link #PREVIEW_THROTTLE_TICKS}）。窗口内的点击<b>不</b>重算，但会重发<b>同一个目标、
     * 同一台核心</b>的那份缓存报告（{@link #previewCache}）。</p>
     *
     * <p>三件事一个都不能少，否则界面会卡在「等待结果」：</p>
     * <ol>
     *   <li><b>按目标缓存</b>（{@code EnumMap}）：球体与环各自计时。共用一格的话，
     *       先点球体再点环会把 SPHERE 的报告当成环的回应 —— 界面按目标过滤后什么都不显示；</li>
     *   <li><b>按核心缓存</b>（{@link CachedPreview#core()}）：换核心后旧数字不再有效；</li>
     *   <li><b>先判有无再算间隔</b>：没有缓存就不节流（首击永远真算），
     *       也避免 {@code Long.MIN_VALUE} 参与减法。</li>
     * </ol>
     *
     * <h2>什么时候清缓存</h2>
     * <p>开工（{@link #beginConstruction}）与停止（{@link #stopConstruction}）之后，
     * 世界已经变了：旧报告的数字不再描述「此刻开工要花多少」，直接丢弃比留着更安全。</p>
     *
     * @return 是否处理了这次点击（{@code false} 只在引擎缺失时）
     */
    private boolean previewConstruction(PowerCoreBlockEntity core, ServerPlayer player,
                                        StructureConstruction.Target target) {
        StructureConstruction engine = core.getStructureConstruction();
        if (engine == null) {
            return false;
        }
        long now = player.level() == null ? 0L : player.level().getGameTime();
        CachedPreview cached = this.previewCache.get(target);
        // 先判「有没有缓存、是不是同一台核心」，再判间隔：没有缓存就必须真算，
        // 而不是拿一个不存在的旧值去比时间。
        boolean throttled = cached != null
                && cached.core() == core
                && cached.preview().target() == target
                // 时钟回退（换维度 / 越过 Long 边界）时间隔为负 —— 那也当成「该重算了」。
                && now >= cached.gameTime()
                && now - cached.gameTime() < PREVIEW_THROTTLE_TICKS;
        StructureConstruction.MaterialPreview preview;
        if (throttled) {
            preview = cached.preview();
        } else {
            preview = engine.preview(player, target);
            this.previewCache.put(target, new CachedPreview(now, preview, core));
        }
        // 只发请求者：预演是他点的，别人手上有别人的界面。
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new dev.voidcore.structure.MaterialPreviewPayload(this.containerId, preview));
        return true;
    }
}
