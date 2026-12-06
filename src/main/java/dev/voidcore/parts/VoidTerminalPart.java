package dev.voidcore.parts;

import appeng.api.networking.IGrid;
import appeng.api.parts.IPartItem;

import dev.voidcore.menu.CoreResolver;
import dev.voidcore.menu.UpgradeTreeMenu;
import appeng.api.parts.IPartModel;
import appeng.items.parts.PartModels;
import appeng.parts.PartModel;
import appeng.parts.reporting.AbstractTerminalPart;
import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空升级终端（Part 形态，挂在 ME 线缆上，与 AE2 的 ME 合成终端同构）。
 *
 * <h2>继承链（源码基线：AE2 分支 {@code 1.21.1} / commit {@code 67d2a9b08}）</h2>
 * <pre>
 * VoidTerminalPart └─ AbstractTerminalPart └─ AbstractDisplayPart └─ AbstractReportingPart └─ AEBasePart
 * </pre>
 *
 * <p>{@code AbstractTerminalPart} 的构造器是 {@code super(partItem, true)}（{@code requireChannel}），
 * 会把 {@code GridFlags.REQUIRE_CHANNEL} 与 {@code setIdlePowerUsage(0.5)} 塞进主节点 ——
 * 这正是「和 ME 合成终端一模一样」的网络语义，所以本类<b>不要</b>再自己调 {@code setFlags}。</p>
 *
 * <p>本类做三件事：① 静态模型选择；② 右键入口；③ 把「怎么查网格」以 {@link CoreResolver}
 * 的形式注入给菜单。**本类是唯一允许出现 {@code appeng.*} 的地方** —— 菜单的硬约束是零 AE2 import。</p>
 */
public class VoidTerminalPart extends AbstractTerminalPart implements CoreResolver {

    // ---- 模型 -------------------------------------------------------------------------------
    // MODEL_BASE / MODEL_STATUS_* 全部继承自 AbstractDisplayPart（protected static）。
    // 跨包访问 protected static 成员在子类体内合法（JLS 6.6.2），且这是 AE2 生态既成写法。

    /** 离线态前端（无电）。 */
    @PartModels
    public static final ResourceLocation MODEL_OFF = VoidCore.id("part/void_terminal_off");
    /** 通电但缺频道（或已通电）态前端。 */
    @PartModels
    public static final ResourceLocation MODEL_ON = VoidCore.id("part/void_terminal_on");

    public static final IPartModel MODELS_OFF = new PartModel(MODEL_BASE, MODEL_OFF, MODEL_STATUS_OFF);
    public static final IPartModel MODELS_ON = new PartModel(MODEL_BASE, MODEL_ON, MODEL_STATUS_ON);
    public static final IPartModel MODELS_HAS_CHANNEL = new PartModel(MODEL_BASE, MODEL_ON,
            MODEL_STATUS_HAS_CHANNEL);

    public VoidTerminalPart(IPartItem<?> partItem) {
        super(partItem);
    }

    /** 三态模型：完全复用 {@code AbstractReportingPart#selectModel}（通电且频道 / 有电 / 其它）。 */
    @Override
    public IPartModel getStaticModels() {
        return selectModel(MODELS_OFF, MODELS_ON, MODELS_HAS_CHANNEL);
    }

    // ---- 交互 -------------------------------------------------------------------------------

    /**
     * 右键入口。<b>唯一的硬门禁是「终端网格是否存在」</b>。
     *
     * <ul>
     *   <li>没有网格 → 提示 {@code gui.voidcore.terminal.no_network}，不开界面
     *       （没有网格连终端身份都无从谈起）；</li>
     *   <li>有网格，无论有没有核心 → <b>都开界面</b>，标题 {@value UpgradeTreeMenu#TITLE_KEY}。
     *       没有核心时界面显示 {@code CORE_NOT_FOUND} / {@code CORE_DISCONNECTED}。</li>
     * </ul>
     *
     * <p><b>为什么不再拦「找不到核心」</b>（旧行为是弹一条 actionbar 就返回）：那时玩家
     * 既不知道终端是否在线、也不知道该怎么办。界面本身就是核心状态页，必须能在核心还不存在
     * 时打开，否则玩家在放置核心之前永远打不开这个终端。</p>
     *
     * <p><b>为什么不调 super</b>：{@code AbstractTerminalPart#onUseWithoutItem}（L134–L139）会
     * 无条件 {@code MenuOpener.open(getMenuType(player), ...)}，而继承来的 {@code getMenuType}
     * 返回 {@code MEStorageMenu#TYPE} —— 那会打开一个 ME 存储终端，与本终端语义无关。</p>
     */
    @Override
    public boolean onUseWithoutItem(Player player, Vec3 pos) {
        // 客户端只负责抬手，状态判定与提示都交给服务端（避免双侧各弹一次消息）。
        if (isClientSide()) {
            return true;
        }
        if (getMainNode().getGrid() == null) {
            player.displayClientMessage(
                    Component.translatable("gui.voidcore.terminal.no_network"), true);
            return true;
        }
        // 不判 findCore()：没有核心也开界面。
        openUpgradeMenu(player);
        return true;
    }

    /**
     * 打开升级树 / 核心状态界面。
     *
     * <p>要点：</p>
     * <ol>
     *   <li>朝向照抄 {@code PartLocator}（{@code writeBoolean} + {@code writeByte(ordinal)}），
     *       客户端按同一顺序读回，错一个字段就会让 side 变成坐标的低位字节；</li>
     *   <li>{@code core} 只是开窗那一刻的快照（可为 {@code null}），<b>权威判定在菜单</b>：
     *       菜单靠注入的 {@link #resolver} 每次重新解析；</li>
     *   <li>捕获开窗这一刻的维度，不在闭包里现取 {@code player.level()}：{@code stillValid}
     *       之后会被反复调用，那时玩家可能已经换维度；</li>
     *   <li>初始队列同步放在 {@code openMenu} <b>之后</b>：同步发送器按「玩家当前打开的菜单
     *       绑定」解析核心，早一步发会拿到上一台核心的队列。</li>
     * </ol>
     */
    protected void openUpgradeMenu(Player player) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;   // 客户端已在 onUseWithoutItem 提前 return，走到这里说明路径错了
        }
        final BlockPos terminalPos = getBlockEntity().getBlockPos();
        // null = 线缆中心（本 Part 不会在中心，保留 null 分支是为了与 PartLocator 线格式一致）。
        final net.minecraft.core.Direction side = getSide();
        final Level terminalLevel = serverPlayer.level();

        boolean opened = serverPlayer.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (containerId, inventory, ignored) -> new UpgradeTreeMenu(
                                dev.voidcore.registry.ModMenus.UPGRADE_TREE.get(),
                                containerId,
                                inventory,
                                terminalPos,
                                // 节点位打包块的长度；读数块由菜单自己登记在它之后。
                                new SimpleContainerData(UpgradeTreeMenu.DATA_STATUS),
                                findCore(),
                                side,
                                // 存活判定：闭包每次重新查世界，不抓 Part 实例
                                // （实例会随线缆拆除 / 区块卸载失效）。
                                () -> isAttached(terminalLevel, terminalPos, side),
                                // 核心解析接缝：`this` 就是本 Part。菜单不允许引用 AE2 类型，
                                // 所以只能这样注入。
                                this),
                        Component.translatable(UpgradeTreeMenu.TITLE_KEY)),
                buf -> {
                    buf.writeBlockPos(terminalPos);
                    buf.writeBoolean(side != null);
                    if (side != null) {
                        buf.writeByte(side.ordinal());
                    }
                }).isPresent();

        // 初始同步：只在这块菜单确实装上之后发（containerMenu 已在 initMenu 里装好，
        // 发送器才能按菜单绑定解析到正确的核心）。
        if (opened) {
            dev.voidcore.upgrade.net.UpgradeTreeSyncSender.sendTo(serverPlayer);
        }
    }

    // ---- 网络 / 找核心 ------------------------------------------------------------------------

    /**
     * Part 是否已接上 ME 网络。
     *
     * <p>判 {@code getGrid() != null} 而<b>不是</b> {@code isActive()}：本 Part 有
     * {@code REQUIRE_CHANNEL}，「没电」与「没频道」在 {@code isActive()} 上无法区分，
     * 会让界面把「已接网但网络没电」说成「终端未接入网络」。</p>
     *
     * <p><b>只能在服务端调用</b>：客户端 {@code getGrid()} 恒为 null
     * （{@code IManagedGridNode#isReady()} 的 javadoc 明说 never on client-side）。</p>
     */
    public boolean isConnected() {
        return getMainNode().getGrid() != null;
    }

    /** {@link CoreResolver#terminalConnected()}：与 {@link #isConnected()} 同源。 */
    @Override
    public boolean terminalConnected() {
        return isConnected();
    }

    /**
     * 该网络里是否找得到虚空核心。{@code null} = 没有。
     *
     * <p>用 {@code IGrid#getMachines(Class)}（{@code IGrid.java:90}），<b>不</b>用
     * {@code getActiveMachines}（同文件 {@code :100}，只返回有电有频道的机器）——
     * 理由同 {@link #isConnected()}。</p>
     *
     * <p><b>⚠ 实现细节（{@code appeng/me/Grid.java:134 / :174–:184}）</b>：网格内部是
     * {@code SetMultimap<Class<?>, IGridNode>}，键是 {@code gridNode.getOwner().getClass()} ——
     * <b>运行时精确类</b>。所以传 {@code PowerCoreBlockEntity.class} 只在核心 BE 就是该精确类时
     * 命中；将来给核心加子类（如多方块版本）这里会静默返回空集。</p>
     */
    @Nullable
    public PowerCoreBlockEntity findCore() {
        return firstCore();
    }

    /**
     * 本网格上的「第一台」核心 —— 只用于建立<b>初始</b>绑定。
     *
     * <p>{@code Set} 的迭代顺序由 {@code ImmutableSet} 决定，不是「最近放置」也不是
     * 「坐标最小」。所以绑定一旦建立，之后一律按「维度 + 坐标」找回同一台
     * （见 {@link #resolve(BlockPos, ResourceKey)}），不再依赖这个顺序。</p>
     */
    @Override
    @Nullable
    public PowerCoreBlockEntity firstCore() {
        IGrid grid = getMainNode().getGrid();
        if (grid == null) {
            return null;
        }
        Set<PowerCoreBlockEntity> cores = grid.getMachines(PowerCoreBlockEntity.class);
        for (PowerCoreBlockEntity core : cores) {
            // 跳过正在移除、以及拿不到维度的核心：后者无法构成「维度 + 坐标」身份，
            // 绑定它等于绑定一个之后永远解析不回来的坐标。
            if (core != null && !core.isRemoved() && core.getLevel() != null) {
                return core;
            }
        }
        return null;
    }

    /**
     * 在<b>当前网格</b>上按「维度 + 坐标」找回指定核心 —— {@link CoreResolver#resolve} 的实现。
     *
     * <p><b>为什么不能退回「第一台」</b>：网格里可能不止一台核心。绑定失效时换成第一台，
     * 玩家就会对着 A 的界面买到 B 的升级，而且从界面上完全看不出来（两台读数都正常）。</p>
     *
     * <p><b>为什么还要比维度</b>：同一网格不跨维度，但调用方传的坐标可能来自别的维度
     * （玩家换维度后菜单还没关）；那个维度里恰好同坐标的核心会被误认成绑定的那台。</p>
     *
     * <p><b>不强制加载区块</b>：{@code getMachines(...)} 只列出已挂在网格上的机器节点 ——
     * 卸载区块里的核心不在其中，于是返回 {@code null}，界面显示 {@code CORE_DISCONNECTED}。
     * 这是正确行为：区块没加载时服务端本来就不该动那台机器的存档数据。</p>
     */
    @Override
    @Nullable
    public PowerCoreBlockEntity resolve(BlockPos corePos, ResourceKey<Level> dimension) {
        if (corePos == null || dimension == null) {
            // 维度是身份的一半，null 不能当通配：那会让「同坐标的另一台核心」被误认。
            return null;
        }
        IGrid grid = getMainNode().getGrid();
        if (grid == null) {
            return null;
        }
        for (PowerCoreBlockEntity core : grid.getMachines(PowerCoreBlockEntity.class)) {
            if (core == null || core.isRemoved() || !core.getBlockPos().equals(corePos)) {
                continue;
            }
            Level coreLevel = core.getLevel();
            if (coreLevel == null) {
                continue;   // 不在任何世界里：数据不可信
            }
            if (!coreLevel.dimension().equals(dimension)) {
                continue;   // 同坐标但不同维度：不是它
            }
            return core;
        }
        return null;
    }

    /**
     * 核心是否<b>在线</b>（接上网络且真的在工作）。核心不存在时 {@code false}。
     *
     * <p><b>M2-050 语义修正</b>：旧实现委托 {@code core.isOnline()}，而它的实现就是
     * {@code getGrid() != null} —— 核心正是从<b>本终端同一个 grid</b> 找出来的，两者恒等，
     * 等于没检查（核心没电也显示在线）。现在用 {@code isActive()}（通电<b>且</b>有频道）。</p>
     *
     * <p><b>它不参与界面状态判定</b>：六态由 {@code CoreStatusData} 给出。保留它是给诊断 /
     * 旧调用方用的。</p>
     */
    public boolean isCoreOnline() {
        PowerCoreBlockEntity core = firstCore();
        return core != null && core.getMainNode().isActive();
    }

    /**
     * 该位置/该朝向上现在挂的是不是<b>本类</b>的实例 —— 供 {@code UpgradeTreeMenu#stillValid}
     * 注入使用（菜单不能引用 AE2 类型，判定留在这里）。
     *
     * <p><b>为什么每次重新从世界查</b>：Part 实例没有可靠的「已卸载」标志，玩家拆掉线缆后
     * 旧实例仍可能被别处持有。往前再补一步 {@code level.hasChunkAt(pos)}：区块未加载时
     * {@code getBlockEntity} 会去加载 / 返回 null，而「区块没加载」不等于「终端被拆了」——
     * 但也不能据此放行。这里选择判「未加载 → 不可用」，避免为了校验一次界面而加载区块。</p>
     *
     * @param level 终端<b>开窗时</b>所在的维度
     * @param pos   终端宿主坐标
     * @param side  终端附着朝向；{@code null} = 只校验宿主存在（中心 Part 的退化情形）
     */
    public static boolean isAttached(Level level, BlockPos pos, @Nullable net.minecraft.core.Direction side) {
        if (level == null || pos == null) {
            return false;
        }
        if (!level.hasChunkAt(pos)) {
            return false;   // 区块未加载：不为了校验界面去强制加载区块
        }
        if (!(level.getBlockEntity(pos) instanceof appeng.api.parts.IPartHost host)) {
            return false;   // 宿主线缆被拆掉/被替换
        }
        if (side == null) {
            // 开窗时就没拿到朝向：只有「宿主还在」可查，严格判会因为一个本就不存在的信息关掉界面。
            return true;
        }
        // 那一面必须仍然是虚空终端（可能被换成别的 Part，或线缆被旋转过）。
        return host.getPart(side) instanceof VoidTerminalPart;
    }

    /**
     * 从「终端位置 + 朝向」重新推导当前绑定的核心 —— 由 {@code CoreAccessService} 在队列命令里调用。
     *
     * <h2>为什么必须重新推导</h2>
     * <p>绑定关系从未被显式记录，它只是「核心是本终端所在网格上的一台机器」这个运行时事实。
     * 玩家可以随时换核心、拆核心，网格会自己重算，所以每次都要问网格一遍。</p>
     *
     * <h2>为什么不能比较「核心坐标 == 终端坐标」</h2>
     * <p>{@code AEBasePart#getBlockEntity()} 是 {@code final}（{@code AEBasePart.java:144}），
     * 返回的是 Part 的<b>线缆宿主</b>（{@code IPartHost}），不是核心 BE。核心在别的坐标 ——
     * 任何「核心 pos == 终端 pos」的校验都恒假，表现为「能开界面但什么都买不了」。</p>
     *
     * <h2>本轮修正</h2>
     * <p>旧实现取 {@code findCore()}（网格第一台）再与 {@code cached} 比坐标 —— 多核心网络里
     * 会误判（第一台的顺序由 {@code ImmutableSet} 决定，与绑定无关）。现在改为
     * {@code resolve(cached 的坐标, cached 的维度)}：<b>按坐标在同一网格上找回指定的那台</b>，
     * 找不回就拒绝，绝不换另一台；同时让「同坐标不同维度」的误认不可能发生。</p>
     *
     * @param level  终端所在维度
     * @param pos    终端宿主坐标
     * @param side   终端附着在宿主的哪一面
     * @param cached 调用方记录的<b>期望核心</b>；{@code null} = 不比对（接受当前网格上的第一台）
     * @return 仍然有效且与 {@code cached} 一致的核心；任何一项不满足返回 {@code null}
     */
    @Nullable
    public static PowerCoreBlockEntity rebind(Level level, BlockPos pos,
                                             net.minecraft.core.Direction side,
                                             @Nullable PowerCoreBlockEntity cached) {
        if (level == null || pos == null || side == null) {
            return null;
        }
        // 与 isAttached 同款的区块前置检查：未加载就不做判定（也不为了它去加载区块）。
        if (!level.hasChunkAt(pos)) {
            return null;
        }
        if (!(level.getBlockEntity(pos) instanceof appeng.api.parts.IPartHost host)) {
            return null;   // 宿主不再是线缆（被拆掉/被替换）：终端本身不在了
        }
        if (!(host.getPart(side) instanceof VoidTerminalPart part)) {
            return null;   // 那个朝向上已经不是我们的终端
        }
        if (cached == null) {
            PowerCoreBlockEntity live = part.firstCore();
            return live == null || live.isRemoved() ? null : live;
        }
        // 按「维度 + 坐标」在那张网格上找回**指定的**那台。找不回 → null，调用方判绑定失效。
        Level cachedLevel = cached.getLevel();
        if (cachedLevel == null) {
            return null;   // 期望核心不在任何世界里：没有身份可比
        }
        PowerCoreBlockEntity live = part.resolve(cached.getBlockPos(), cachedLevel.dimension());
        if (live == null || live.isRemoved()) {
            return null;   // 网格上没有这台，或核心正处于移除过程中
        }
        return live;
    }
}
