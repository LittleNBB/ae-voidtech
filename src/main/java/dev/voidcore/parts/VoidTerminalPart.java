package dev.voidcore.parts;

import appeng.api.networking.IGrid;
import appeng.api.parts.IPartItem;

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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空升级终端（Part 形态，挂在 ME 线缆上，与 AE2 的 ME 合成终端同构）。
 *
 * <h2>继承链（源码基线：AE2 分支 {@code 1.21.1} / commit {@code 67d2a9b08}）</h2>
 * <pre>
 * VoidTerminalPart
 *  └─ AbstractTerminalPart        parts/reporting/AbstractTerminalPart.java
 *      └─ AbstractDisplayPart     parts/reporting/AbstractDisplayPart.java   ← MODEL_BASE / MODEL_STATUS_* 在这里
 *          └─ AbstractReportingPart  parts/reporting/AbstractReportingPart.java ← selectModel(...) / spin / 碰撞箱
 *              └─ AEBasePart
 * </pre>
 *
 * <p><b>为什么直接继承 {@code AbstractTerminalPart}</b>：它的构造器是
 * {@code super(partItem, true)} —— {@code true} 即 {@code requireChannel}，会把
 * {@code GridFlags.REQUIRE_CHANNEL} 与 {@code setIdlePowerUsage(0.5)} 塞进主节点
 * （{@code AbstractReportingPart} L61–L70，实测）。这正是“和 ME 合成终端一模一样”的
 * 网络语义：终端占一个频道、没电不亮。所以本类<b>不要</b>再自己调 {@code setFlags}。</p>
 *
 * <p><b>本类只做三件事</b>：① 静态模型选择；② 右键入口；③ 找核心 + 网络判定（给 GUI 用）。
 * <b>不做 GUI</b>（Screen / Menu 由另一个代理实现，见 {@link #openUpgradeMenu}）。</p>
 */
public class VoidTerminalPart extends AbstractTerminalPart {

    // ---- 模型 -------------------------------------------------------------------------------
    // 注意：MODEL_BASE / MODEL_STATUS_OFF / MODEL_STATUS_ON / MODEL_STATUS_HAS_CHANNEL 全部
    // 继承自 AbstractDisplayPart（L41–L53，protected static）。跨包访问 protected static 成员
    // 在子类体内是合法的（JLS 6.6.2），且这是 AE2 生态里既成事实的写法 —— 参考模组
    // AE2-Lightning-Tech-Reborn 的 TianshuCraftingTerminalPart 就是这么用 ae2:part/display_base 的。
    // 所以这里**不需要**在 voidcore 命名空间下再造一份 chassis / 状态灯模型。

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

    /**
     * 三态模型选择：完全复用 {@code AbstractReportingPart#selectModel}（L155–L163，实测）的语义。
     *
     * <ul>
     *   <li>{@code isActive()}（通电 <b>且</b> 频道充足）→ {@link #MODELS_HAS_CHANNEL}（状态灯亮）；</li>
     *   <li>{@code isPowered()}（有电但缺频道）→ {@link #MODELS_ON}（灯半亮）；</li>
     *   <li>其它（无电 / 未接网）→ {@link #MODELS_OFF}。</li>
     * </ul>
     *
     * <p>不自己写 if 链：{@code selectModel} 已是 {@code protected}，且 {@code isActive()} 在
     * {@code AEBasePart} 里是 {@code isPowered() && !isMissingChannel()}（L443–L445），
     * 客户端侧另有 {@code clientSidePowered} / 缺频道缓存镜像（L424–L482），自己重算必然与它不一致。</p>
     */
    @Override
    public IPartModel getStaticModels() {
        return selectModel(MODELS_OFF, MODELS_ON, MODELS_HAS_CHANNEL);
    }

    // ---- 交互 -------------------------------------------------------------------------------

    /**
     * 右键入口。三种结果与 {@code docs/design/TERMINAL_ARCHITECTURE.md} §2.2 的表一致：
     * 未接网 → “终端未接入网络”；接了网但找不到核心 → “核心未连接网络”；否则开升级树。
     *
     * <p><b>为什么不调 super</b>：{@code AbstractTerminalPart#onUseWithoutItem}（L134–L139）会
     * 无条件 {@code MenuOpener.open(getMenuType(player), ...)}，而继承来的 {@code getMenuType}
     * 返回的是 {@link appeng.menu.me.common.MEStorageMenu#TYPE} —— 那会把一个 ME 存储终端打开，
     * 与本终端语义完全无关。所以这里整体接管。</p>
     *
     * <p><b>副作用（已知、可接受）</b>：{@code AbstractReportingPart#onUseWithoutItem}
     * 里的“扳手旋转”分支被跳过，本 Part 暂时不能用扳手转朝向。若后续需要，判断用的
     * {@code InteractionUtil.canWrenchRotate} / {@code ConventionTags.WRENCH} 都在
     * {@code appeng.util} / {@code appeng.datagen} 下（非 API 包），需要单独决策。</p>
     */
    @Override
    public boolean onUseWithoutItem(Player player, Vec3 pos) {
        // 客户端只负责抬手，任何状态判定与提示都交给服务端（Avoid 双侧各弹一次消息）。
        if (isClientSide()) {
            return true;
        }

        if (!isConnected()) {
            player.displayClientMessage(
                    Component.translatable("gui.voidcore.terminal.no_network"), true);
            return true;
        }

        PowerCoreBlockEntity core = findCore();
        if (!isCoreOnline()) {
            player.displayClientMessage(
                    Component.translatable("gui.voidcore.terminal.no_core"), true);
            return true;
        }

        openUpgradeMenu(player, core);
        return true;
    }

    /**
     * 打开升级树 GUI 的接缝 —— 由 GUI 侧实现本方法本体。
     *
     * <p>两件事必须一起做，否则购买一定失败：</p>
     * <ol>
     *   <li><b>把朝向写进 buffer</b>：客户端的菜单实例要能知道「玩家点的是哪一个 Part」。
     *       写法照抄 AE2 自己的 {@code appeng/menu/locator/PartLocator.java:30-36}：
     *       {@code writeBoolean(side != null)} 然后（非 null 时）{@code writeByte(side.ordinal())}。
     *       不直接写 {@code Direction} 的枚举名或 {@code writeEnum}：定长 byte + ordinal 是
     *       AE 生态里既定的线格式，客户端按 {@code Direction.values()[readByte()]} 还原。</li>
     *   <li><b>把 {@code findCore()} 的结果交给菜单</b>：这是服务端唯一可信的「核心实例」。
     *       客户端构造拿不到它（buffer 里只传坐标与朝向），所以客户端菜单的 core 恒为 null，
     *       购买请求天然被服务端拒绝 —— 这是设计，不是遗漏，见 {@code UpgradeTreeMenu} 的注释。</li>
     * </ol>
     *
     * @param player 右键的玩家
     * @param core   本网格上找到的核心（{@code findCore()} 的结果，已保证非 null）
     */
    protected void openUpgradeMenu(Player player, PowerCoreBlockEntity core) {
        if (!(player instanceof net.minecraft.server.level.ServerPlayer serverPlayer)) {
            // 客户端已在 onUseWithoutItem 里提前 return，走到这里说明代码路径错了。
            return;
        }
        final net.minecraft.core.BlockPos terminalPos = getBlockEntity().getBlockPos();
        // Part 附着在宿主线缆的哪一面；null = 线缆中心（本 Part 不会出现在中心，
        // 但保留 null 分支是为了与 PartLocator 的线格式完全一致）。
        final net.minecraft.core.Direction side = getSide();
        // 捕获**开窗这一刻**的维度，而不是在闭包里现取 player.level()。
        // 原因：stillValid 会在之后被反复调用，那时玩家可能已经换维度；
        // 现取就会拿「新维度」去查「旧维度的坐标」，必然查不到 → 返回 false。
        // 虽然结果碰巧也是关窗（跨维度本该关窗），但那是**巧合的正确**：
        // 一旦将来允许跨维度保留终端界面，这个写法就会静默挡掉合法操作。
        final net.minecraft.world.level.Level terminalLevel = serverPlayer.level();
        serverPlayer.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (containerId, inventory, ignored) -> new UpgradeTreeMenu(
                                dev.voidcore.registry.ModMenus.UPGRADE_TREE.get(),
                                containerId,
                                inventory,
                                terminalPos,
                                buildMenuData(),
                                core,
                                side,
                                // stillValid 的 Part 存活判定：闭包每次重新查世界，
                                // 不抓 Part 实例（实例会随线缆拆除/区块卸载失效）。
                                () -> isAttached(terminalLevel, terminalPos, side)),
                        Component.translatable("gui.voidcore.tree.title")),
                buf -> {
                    // 顺序 = 坐标 → 有无朝向 → 朝向。客户端构造必须按同一顺序读回，
                    // 一个字段错位就会让「拿到的 side」变成坐标的低位字节。
                    buf.writeBlockPos(terminalPos);
                    buf.writeBoolean(side != null);
                    if (side != null) {
                        buf.writeByte(side.ordinal());
                    }
                });
    }

    /**
     * 构造升级树的数据槽（服务端侧实时求值）。
     *
     * <p>{@link UpgradeTreeMenu#liveData} 要三样东西：终端在线、核心在线、按节点下标取购买状态。
     * 前两个直接绑到本 Part 的方法引用；状态从<b>核心</b>取 ——
     * {@code ServerUpgradeAccess} 只提供「有哪些节点」（{@code all()}，已按 id 排序），
     * <b>不提供状态</b>：购买状态是每个核心自己的存档
     * （{@code PowerCoreBlockEntity#getLevel(String)}，Phase 3 起语义收窄为「是否已购买」），
     * 同一个网络里两个核心的状态可以不同。</p>
     *
     * <p>排序口径必须与客户端一致：{@code ServerUpgradeAccess.all()} 已按 id 排序
     * （{@code ServerUpgradeAccess.java:86}），而 {@code UpgradeTreeMenu} 的
     * 「第 i 个节点」就是「id 排序后的第 i 个」。这里直接吃它的顺序，不要再排一次。</p>
     *
     * <p><b>Phase 4：回调收的是「节点下标」，不是「槽号」</b>。
     * 一个 int 槽现在打包 32 个节点（{@code UpgradeTreeMenu.NODES_PER_SLOT}），
     * 打包/解包都在菜单内部完成，本方法不需要知道位运算细节 ——
     * 它只是回答「第 i 个节点买过没有」。</p>
     */
    private net.minecraft.world.inventory.ContainerData buildMenuData() {
        return UpgradeTreeMenu.liveData(
                this::isConnected,
                this::isCoreOnline,
                nodeIndex -> {
                    var nodes = dev.voidcore.upgrade.server.ServerUpgradeAccess.all();
                    if (nodeIndex < 0 || nodeIndex >= nodes.size()) {
                        return 0;
                    }
                    // 每个节点重新取一次核心：核心可能在这一 tick 内被拆掉/换上另一个，
                    // 缓存会导致把 A 核心的状态显示在 B 核心的界面上。
                    PowerCoreBlockEntity core = findCore();
                    return core == null ? 0 : core.getLevel(nodes.get(nodeIndex).id());
                });
    }

    // ---- 网络 / 找核心 ------------------------------------------------------------------------

    /**
     * Part 是否已接上 ME 网络。
     *
     * <p>判定用 {@code getMainNode().getGrid() != null}：<b>不</b>用 {@code isActive()}。
     * 理由：本 Part 因为 {@code REQUIRE_CHANNEL}，「没电」与「没频道」在 {@code isActive()}
     * 上无法区分，会让 GUI 把「已接网但网络没电」显示成「终端未接入网络」这种错话。
     * 「有没有接上网络」和「网络通不通电」是两件事，这里只回答前者。</p>
     *
     * <p><b>只能在服务端调用</b>：{@code IManagedGridNode#isReady()} 的 javadoc 明确写了
     * “This will never be the case on the client-side”，客户端 {@code getGrid()} 恒为 null。</p>
     */
    public boolean isConnected() {
        return getMainNode().getGrid() != null;
    }

    /**
     * 该网络里是否找得到虚空核心。{@code null} = 没有。
     *
     * <p>用 {@code IGrid#getMachines(Class)}（{@code appeng/api/networking/IGrid.java:90}，实测）；
     * 另有一个 {@code getActiveMachines(Class)}（同文件 {@code :100}）只返回“有电且有频道”的机器，
     * 这里<b>故意不用</b> —— 见 {@link #isConnected()} 的同一个理由。</p>
     *
     * <p><b>⚠ 两个实现细节（读源码 {@code appeng/me/Grid.java:134 / :174–:184} 得知）</b>：</p>
     * <ol>
     *   <li>网格内部是 {@code SetMultimap<Class<?>, IGridNode>}，键是
     *       {@code gridNode.getOwner().getClass()} —— <b>运行时精确类</b>，不是父类。
     *       所以传 {@code PowerCoreBlockEntity.class} 只有在核心 BE 就是该精确类时才命中；
     *       一旦将来有人给核心加子类（例如多方块版本），这里会静默返回空集。改法：改用
     *       {@code getMachineNodes(...)} 或让子类也注册同一个键。</li>
     *   <li><b>多核心策略是暂时的</b>：{@code Set} 的迭代顺序由 {@code ImmutableSet} 决定，
     *       不是“最近放置”也不是“坐标最小”。取 {@code findFirst()} 只是让功能先跑起来；
     *       将来若玩家在同一个网络里放多个核心，需要一个“选中的核心”概念
     *       （例如把核心坐标存进 Part 的 NBT / 用内存卡指定）。<b>这是已知的设计债，不是 bug。</b></li>
     * </ol>
     */
    @Nullable
    public PowerCoreBlockEntity findCore() {
        IGrid grid = getMainNode().getGrid();
        if (grid == null) {
            return null;
        }
        Set<PowerCoreBlockEntity> cores = grid.getMachines(PowerCoreBlockEntity.class);
        return cores.stream().findFirst().orElse(null);
    }

    /**
     * 核心是否**在线**（用户语义：接上了网络且真的在工作）。核心不存在时 {@code false}。
     *
     * <p><b>M2-050 语义修正</b>：最初这里委托给 {@code core.isOnline()}，但它的实现是
     * {@code getMainNode().getGrid() != null} —— 而 {@code core} 本身就是
     * {@link #findCore()} 从<b>本终端同一个 grid</b> 上找出来的，两者恒等。
     * 那个写法等于没检查：核心没电时终端照样说「在线」。</p>
     *
     * <p>现在改用 {@code core.getMainNode().isActive()}（AE 语义：通电<b>且</b>获得频道）。
     * 这样「核心没电」会如实落到 {@code gui.voidcore.terminal.no_core} 分支，
     * 而不是默默显示一个在线的壳。</p>
     *
     * <p>注意本方法检查的是<b>核心</b>的活跃态，与 {@link #isConnected()} 检查
     * <b>终端自己</b>的网络存在性是两回事，两者不能共用一个判定。</p>
     */
    public boolean isCoreOnline() {
        PowerCoreBlockEntity core = findCore();
        if (core == null) {
            return false;
        }
        // M2-050：不能用 core.isOnline() —— 它的实现是 getGrid() != null，
        // 而 core 正是**从本终端同一个 grid** 里找出来的，两者恒等。
        // 那样写等于没检查，而且「核心没电」会被显示成「核心不存在」。
        //
        // 这里改用 isActive()：AE 的语义是「通电 **且** 获得频道」。
        // 核心没电/没频道时，终端会如实说「核心未连接网络」。
        return core.getMainNode().isActive();
    }

    /**
     * 该位置/该朝向上现在挂的是不是<b>本类</b>的实例 —— 供 {@code UpgradeTreeMenu#stillValid}
     * 注入使用（菜单本身不能引用 AE2 类型，所以判定留在这里）。
     *
     * <p><b>为什么每次都重新从世界里查，而不是判断「我当时抓到的那个 Part 还在不在」</b>：
     * Part 实例没有可靠的「已卸载」标志，而且玩家拆掉线缆后旧实例仍可能被别处持有。
     * 从 {@code level.getBlockEntity(pos)} 一路查到 {@code host.getPart(side)}，
     * 得到的是<b>此刻</b>世界的真相：线缆没了、那一面换了别的 Part、甚至整块区块卸载了，
     * 都会如实返回 {@code false}。</p>
     *
     * <p>参数用 {@code BlockPos} + {@code Direction} 而不是 Part 实例，正是为了让调用方
     * （菜单）能在需要时<b>重新求值</b>，而不用在开窗那一刻就把关系「钉死」。</p>
     *
     * @param level 终端所在维度
     * @param pos   终端宿主坐标
     * @param side  终端附着朝向；{@code null} = 只校验宿主存在（中心 Part 的退化情形）
     * @return 宿主存在且（side 为 null 或该 side 上仍是 {@code VoidTerminalPart}）时为 true
     */
    public static boolean isAttached(net.minecraft.world.level.Level level, BlockPos pos,
                                     @Nullable net.minecraft.core.Direction side) {
        if (level == null || pos == null) {
            return false;
        }
        if (!(level.getBlockEntity(pos) instanceof appeng.api.parts.IPartHost host)) {
            // 宿主线缆被拆掉/被替换：界面依附的东西没了。
            return false;
        }
        if (side == null) {
            // 当初开窗时就没拿到朝向：只有「宿主还在」这一条可查，严格判会因为
            // 一个本就不存在的信息把界面关掉。
            return true;
        }
        // 那一面必须仍然是虚空终端（可能被换成别的 Part，或线缆被旋转过）。
        return host.getPart(side) instanceof VoidTerminalPart;
    }

    /**
     * 从「终端位置 + 朝向」<b>重新推导</b>当前绑定的核心 —— 由服务端在处理购买请求时调用。
     *
     * <h2>为什么必须重新推导，而不是存一个坐标</h2>
     * <p>终端与核心的绑定关系<b>从来没有被显式记录</b>。它只是「核心是本终端所在 ME 网格上的
     * 一台机器」这个运行时事实 —— 玩家可以随时换核心、拆核心、新放一个核心，
     * 网格会自己重算。所以正确做法是每次都问网格一遍，而不是缓存一个
     * {@code BlockPos}（缓存了就要处理失效、跨维度、被替换的所有情况，且必然有一处漏掉）。</p>
     *
     * <h2>为什么不能比较「核心坐标 == 终端坐标」</h2>
     * <p>{@code AEBasePart#getBlockEntity()} 是 {@code final}（{@code AEBasePart.java:144}），
     * 它返回的是 Part 的<b>线缆宿主</b>（{@code IPartHost}），<b>不是</b>核心方块实体。
     * 终端挂在某根线缆上，核心在别的坐标 —— 两者坐标本来就不同。
     * 任何「拿核心 pos 去比终端 pos」的校验都会恒假，表现为「终端能开界面、但买什么都失败」。</p>
     *
     * <h2>四道拦截，缺一不可</h2>
     * <ol>
     *   <li>{@code level.getBlockEntity(pos)} 不是 {@code IPartHost} → 线缆被拆了；</li>
     *   <li>{@code host.getPart(side)} 不是本类 → 那个位置换成了别的 Part（或 side 已失效）；</li>
     *   <li>{@code findCore()} 返回 null → 网格上已经没有核心；</li>
     *   <li>{@code live.isRemoved()} → 核心正在被移除（拆卸的中间态），它的数据不可信。</li>
     * </ol>
     *
     * <p>还有第五道 {@code cached} 比对：如果调用方手里有一个「开窗时记下的核心」，
     * 而网格现在找到的是<b>另一个</b>核心（玩家换了一个），则拒绝 —— 否则玩家会对着
     * A 的界面买到 B 上的升级。这里只比坐标，不比对象同一性：区块卸载后 BE 实例会被重建，
     * 同一坐标的新实例在语义上仍是「同一个核心」。</p>
     *
     * @param level  终端所在维度（服务端 level）
     * @param pos    终端宿主的坐标（{@code getBlockEntity().getBlockPos()}）
     * @param side   终端附着在宿主的哪一面（{@code getSide()}）
     * @param cached 调用方记录的核心；{@code null} 表示不比对（接受当前网格上的那个）
     * @return 仍然有效且与 {@code cached} 一致的核心；任何一项不满足返回 {@code null}
     */
    @Nullable
    public static PowerCoreBlockEntity rebind(net.minecraft.world.level.Level level,
                                             BlockPos pos, net.minecraft.core.Direction side,
                                             @Nullable PowerCoreBlockEntity cached) {
        if (level == null || pos == null || side == null) {
            return null;
        }
        if (!(level.getBlockEntity(pos) instanceof appeng.api.parts.IPartHost host)) {
            // 宿主不再是线缆（被拆掉/被替换）：终端本身已经不存在于世界里。
            return null;
        }
        if (!(host.getPart(side) instanceof VoidTerminalPart part)) {
            // 那个朝向上已经不是我们的终端（被换成别的 Part，或线缆被旋转过）。
            return null;
        }
        PowerCoreBlockEntity live = part.findCore();
        if (live == null || live.isRemoved()) {
            // 网格上没有核心，或核心正处于移除过程中 —— 两种都不该拿来做升级。
            return null;
        }
        if (cached != null && !live.getBlockPos().equals(cached.getBlockPos())) {
            // 网格上的核心换人了：外层菜单绑定的是旧核心，必须失效，
            // 否则玩家会对着 A 的界面买到 B 的升级（跨核心越权）。
            return null;
        }
        return live;
    }
}
