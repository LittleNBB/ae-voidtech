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
     * 右键入口。三种结果与 {@code TERMINAL_ARCHITECTURE.md} §2.2 的表一致：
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
     * 打开升级树 GUI 的接缝 —— <b>由 GUI 代理实现本方法本体</b>。
     *
     * <p>TODO(GUI)：把方法体换成</p>
     * <pre>{@code
     * MenuOpener.open(VoidTerminalMenu.TYPE, player, MenuLocators.forPart(this));
     * }</pre>
     * <p>其中 {@code VoidTerminalMenu.TYPE} 需在 {@code ModMenus} 注册、并在
     * {@code ClientSetup} 里 {@code event.register(...)} 绑 Screen。
     * 本方法的两个入参已经做过校验：{@code player} 非空、{@code core} 必定非 null
     * 且 {@link #isCoreOnline()} 为 true。</p>
     *
     * <p>方法保持 {@code protected} 而非直接内联调用：这样 GUI 代理只需改这一处，
     * 不用动 {@link #onUseWithoutItem} 的分支逻辑，两边的改动面不重叠。</p>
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
        serverPlayer.openMenu(
                new net.minecraft.world.SimpleMenuProvider(
                        (containerId, inventory, ignored) -> new UpgradeTreeMenu(
                                dev.voidcore.registry.ModMenus.UPGRADE_TREE.get(),
                                containerId,
                                inventory,
                                terminalPos,
                                buildMenuData()),
                        Component.translatable("gui.voidcore.tree.title")),
                buf -> buf.writeBlockPos(terminalPos));
    }

    /**
     * 构造升级树的数据槽（服务端侧实时求值）。
     *
     * <p>{@link UpgradeTreeMenu#liveData} 要三样东西：终端在线、核心在线、按槽位取等级。
     * 前两个直接绑到本 Part 的方法引用；等级从<b>核心</b>取 ——
     * {@code ServerUpgradeAccess} 只提供「有哪些节点」（{@code all()}，已按 id 排序），
     * <b>不提供等级</b>：等级是每个核心自己的存档（{@code PowerCoreBlockEntity#getLevel(String)}），
     * 同一个网络里两个核心的等级可以不同。</p>
     *
     * <p>排序口径必须与客户端一致：{@code ServerUpgradeAccess.all()} 已按 id 排序
     * （{@code ServerUpgradeAccess.java:86}），而 {@code UpgradeTreeMenu} 的
     * {@code DATA_LEVEL_0 + i} 就是「id 排序后的第 i 个」。这里直接吃它的顺序，不要再排一次。</p>
     */
    private net.minecraft.world.inventory.ContainerData buildMenuData() {
        return UpgradeTreeMenu.liveData(
                this::isConnected,
                this::isCoreOnline,
                slot -> {
                    var nodes = dev.voidcore.upgrade.server.ServerUpgradeAccess.all();
                    if (slot < 0 || slot >= nodes.size()) {
                        return 0;
                    }
                    // 每个 slot 重新取一次核心：核心可能在这一 tick 内被拆掉/换上另一个，
                    // 缓存会导致把 A 核心的等级显示在 B 核心的界面上。
                    PowerCoreBlockEntity core = findCore();
                    return core == null ? 0 : core.getLevel(nodes.get(slot).id());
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
}
