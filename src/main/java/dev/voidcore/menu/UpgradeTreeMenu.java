package dev.voidcore.menu;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntUnaryOperator;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空升级终端的<b>升级树</b>容器（TERMINAL_ARCHITECTURE.md §4「C. 树 UI」）。
 *
 * <p>职责只有两件：① 把「终端是否接网 / 核心是否在线 / 每个节点的等级」同步给客户端；
 * ② 持有终端坐标用于 {@link #stillValid}。树的绘制、视图变换、连线全部在
 * {@code client/UpgradeTreeScreen}，本类不含任何渲染代码。</p>
 *
 * <h2>为什么没有 Slot，也没有玩家背包</h2>
 * <p>升级树是一块整幅画布（可拖动 / 缩放），放 36 格背包会把视口高度吃掉一半，
 * 而终端本身不收纳任何物品 —— 成本由核心从 ME 网络 / 背包扣除（{@code Payments}），
 * 不经过本菜单。所以 {@link #SLOT_COUNT} = 0。
 *
 * <p>零槽位的直接好处：{@code UI_LAYOUT_CONTRACT.md} §7.2 里最危险的那类 bug
 * （客户端与服务端槽位数量不等 → 点击包 {@code IndexOutOfBoundsException}）
 * 在本菜单里<b>不存在</b>，因为两边都确定是 0。{@link #quickMoveStack} 因此只有一个返回值。
 *
 * <h2>数据槽布局（客户端/服务端<b>必须</b>一致，因此是固定长度）</h2>
 * <pre>
 * index 0        : DATA_TERMINAL_ONLINE  终端是否接入 ME 网络（1/0）
 * index 1        : DATA_CORE_ONLINE      核心是否在线（1/0）
 * index 2 .. 65  : DATA_LEVEL_0 + i      第 i 个节点的等级（按 id 排序后的下标）
 * 共 66 个（DATA_COUNT）
 * </pre>
 *
 * <p><b>为什么等级槽是固定 64 个而不是「节点数」个</b>：长度随数据包变化会让
 * 客户端 {@link SimpleContainerData} 与服务端的长度不同，而 vanilla 的
 * {@code ClientboundContainerSetDataPacket} 按<b>下标</b>写入，越界就是
 * {@code IndexOutOfBoundsException}（与槽位数量不等是同一类事故）。
 * 固定长度后，「节点比槽多」只会表现为末尾节点读 0 级，而不是崩客户端。
 * 64 远大于任何现实中的节点数（当前数据包 8 个）。</p>
 *
 * <h2>等级的排序口径（关键）</h2>
 * <p>第 i 个节点 = 快照 {@code validNodes()} 按 {@code id} 字典序排序后的第 i 个。
 * 服务端 {@code ServerUpgradeAccess.all()} 与客户端 {@code ClientTreeState.snapshot().nodes()}
 * 用的是同一份 {@code validNodes()}，只要两边都按 id 排序，下标就一致
 * （与 {@code PowerCoreMenu} / {@code PowerCoreScreen} 的「槽位号」口径同款）。</p>
 *
 * <p><b>不一致时不会崩，只会显示旧等级</b>：这是刻意的取舍 —— 节点身份不是下标，
 * 真正的购买走 {@code UpgradeBuyRequestPayload}（带 {@code ResourceLocation} 身份 +
 * {@code generation}），服务端按身份重新校验。所以「等级显示错一格」不是安全问题，
 * 而是「界面过期」的可见症状。</p>
 *
 * <h2>⚠ 与终端方块（A 的任务）的接缝</h2>
 * <p>本类<b>不引用</b> {@code VoidUpgradeTerminalBlockEntity}（截至本文件写成时该类
 * 尚不存在，见 {@code TERMINAL_ARCHITECTURE.md} §4 的 A 任务）。它需要的东西
 * —— {@code isConnected()} / {@code isCoreOnline()} —— 由调用方通过
 * {@link #liveData(BooleanSupplier, BooleanSupplier, IntUnaryOperator)} 注入：</p>
 * <pre>{@code
 * // 终端 BE 构造菜单时（服务端）：
 * ContainerData data = UpgradeTreeMenu.liveData(
 *         be::isConnected,        // 终端是否接入 ME 网络
 *         be::isCoreOnline,       // 核心是否在线（A 提供；就是任务要求的那个方法）
 *         slot -> be.getCoreLevel(sortedNodeIds.get(slot)));
 * player.openMenu(new SimpleMenuProvider(
 *         (id, inv, p) -> new UpgradeTreeMenu(ModMenus.UPGRADE_TREE.get(), id, inv, be.getBlockPos(), data),
 *         Component.translatable("gui.voidcore.tree.title")), be.getBlockPos());
 * }</pre>
 *
 * <p>TODO(A 落地 {@code VoidUpgradeTerminalBlockEntity} 之后)：可以把上面这段
 * {@code liveData(...)} 的适配收进终端的 BE 里（本类保持不知道 BE 类型不变），
 * 本类唯一需要跟着改的是「菜单类型的来源」—— 现在通过构造参数传入，注册后传
 * {@code ModMenus.UPGRADE_TREE.get()} 即可（本类刻意不写死注册表条目：
 * 终端注册归 A，避免两路同时改 {@code ModMenus}）。</p>
 *
 * <p>注册方式（A 侧，一行）：</p>
 * <pre>{@code
 * public static final DeferredHolder<MenuType<?>, MenuType<UpgradeTreeMenu>> UPGRADE_TREE =
 *         REGISTER.register("upgrade_tree", () -> IMenuTypeExtension.create(
 *                 (id, inv, buf) -> new UpgradeTreeMenu(ModMenus.UPGRADE_TREE.get(), id, inv, buf)));
 * }</pre>
 */
public class UpgradeTreeMenu extends AbstractContainerMenu {

    // ---- 数据槽（客户端/服务端必须一致：全部是固定下标）------------------------------------

    /** 终端是否接入 ME 网络。1 = 已接入；0 = 未接入（此时整棵树不绘制）。 */
    public static final int DATA_TERMINAL_ONLINE = 0;

    /** 核心是否在线（来自 A 的 {@code VoidUpgradeTerminalBlockEntity#isCoreOnline()}）。 */
    public static final int DATA_CORE_ONLINE = 1;

    /** 第一个等级槽；第 i 个节点用 {@code DATA_LEVEL_0 + i}。 */
    public static final int DATA_LEVEL_0 = 2;

    /**
     * 等级槽容量（固定 64）。
     *
     * <p>不随节点数变化，理由见类注释：长度可变会让「客户端与服务端数据槽数量不等」
     * 变成一次下标越界。超出容量的节点读到的是 0 级，界面表现为「看得到、点不动」，
     * 而不是崩溃。</p>
     */
    public static final int LEVEL_CAPACITY = 64;

    /** 数据槽总数 = 2 + 64 = 66。 */
    public static final int DATA_COUNT = DATA_LEVEL_0 + LEVEL_CAPACITY;

    /** 槽位数量 = 0（树是画布，终端不收纳物品）。 */
    public static final int SLOT_COUNT = 0;

    /**
     * 交互距离平方 = 8 格。
     *
     * <p>与核心的 {@code link.maxDistance} 不是同一个概念：那个是「面板 ↔ 核心」的绑定距离，
     * 这个是「玩家离终端多远还能操作」。取 8 格与原版容器（箱子/熔炉）同期量级；
     * 若将来要配置化，加进 {@code VoidCoreConfig} 即可（当前先不新增配置键，
     * 避免与 A 的配置改动冲突）。</p>
     */
    public static final double MAX_DISTANCE_SQ = 64.0D;

    private final BlockPos terminalPos;
    private final ContainerData data;

    // ---- 构造 -----------------------------------------------------------------------------

    /**
     * 客户端构造：由 {@code IMenuTypeExtension.create(...)} 的工厂调用。
     *
     * <p>只从 buffer 读终端坐标；数据槽用空实现占位，随后由
     * {@code ClientboundContainerSetDataPacket} 逐个灌入。</p>
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, FriendlyByteBuf buf) {
        this(menuType, containerId, playerInventory, buf.readBlockPos(),
                new SimpleContainerData(DATA_COUNT));
    }

    /**
     * 服务端构造（也可客户端构造，见上）。
     *
     * @param menuType  菜单类型；注册完成后应传 {@code ModMenus.UPGRADE_TREE.get()}。
     *                  允许 {@code null} 只为「注册尚未落地时也能构造」——
     *                  一旦通过 {@code openMenu} 打开，类型必须非 null
     *                  （open 包要写它的注册表 id）。
     * @param data      数据源；长度必须恰好 {@value #DATA_COUNT}
     */
    public UpgradeTreeMenu(@Nullable MenuType<?> menuType, int containerId,
                           Inventory playerInventory, BlockPos terminalPos, ContainerData data) {
        super(menuType, containerId);
        this.terminalPos = Objects.requireNonNull(terminalPos, "terminalPos");
        Objects.requireNonNull(data, "data");
        if (data.getCount() != DATA_COUNT) {
            // 数据槽数量与下标是硬契约：长度不足会让「等级」错位到状态位上，
            // 表现为核心明明在线、界面却显示「核心未连接」。宁可开菜单时立刻报错。
            throw new IllegalStateException("UpgradeTreeMenu 数据槽数量 " + data.getCount()
                    + " != " + DATA_COUNT + "（客户端的 SimpleContainerData 与服务端必须同长，"
                    + "见 UpgradeTreeMenu 类注释）");
        }
        this.data = data;
        if (this.slots.size() != SLOT_COUNT) {
            throw new IllegalStateException("UpgradeTreeMenu 槽位数 " + this.slots.size()
                    + " != " + SLOT_COUNT + "（本菜单零槽位，见类注释）");
        }
        // 数据槽一次性全部登记：vanilla 按 data.getCount() 建 DataSlot，
        // 我们已断言它等于 DATA_COUNT，所以客户端的下标与服务端逐一对应。
        this.addDataSlots(data);
    }

    // ---- 数据访问（GUI 用）----------------------------------------------------------------

    /** 读原始数据槽（只读，越界返回 0，不抛）。 */
    public int getData(int index) {
        return index < 0 || index >= DATA_COUNT ? 0 : this.data.get(index);
    }

    /** 终端是否接入 ME 网络。未同步时是 {@code false}（界面显示「终端未接入网络」）。 */
    public boolean isTerminalOnline() {
        return getData(DATA_TERMINAL_ONLINE) != 0;
    }

    /** 核心是否在线。未同步时是 {@code false}（界面显示「核心未连接网络」）。 */
    public boolean isCoreOnline() {
        return getData(DATA_CORE_ONLINE) != 0;
    }

    /**
     * 第 {@code slot} 个节点（按 id 排序后的下标）的等级；越界或未同步返回 0。
     *
     * <p>0 级与「查不到」等价，与 {@code UpgradePlayerState#levelOf} 的口径一致。</p>
     */
    public int levelOfSlot(int slot) {
        if (slot < 0 || slot >= LEVEL_CAPACITY) {
            return 0;
        }
        return Math.max(0, this.data.get(DATA_LEVEL_0 + slot));
    }

    /** 终端方块坐标（客户端也用它做渲染无关的诊断）。 */
    public BlockPos getTerminalPos() {
        return this.terminalPos;
    }

    // ---- 数据源适配器（A 的 BE 只需要提供三个取值）----------------------------------------

    /**
     * 构造一个「实时读 BE」的数据源：每次 {@code get(index)} 都现读，不缓存。
     *
     * <p>为什么必须实时：{@code ContainerData} 由服务端每 tick 轮询后下发，
     * 若在这里缓存一份，玩家接上网络 / 核心被拆掉之后界面会停在旧状态
     * （「核心未连接」永远不消失，或反过来永远显示在线）。</p>
     *
     * <p>三个参数都是函数式接口，所以本类<b>零</b>对终端 BE 类型的依赖 ——
     * A 的两方法（{@code isConnected()} / {@code isCoreOnline()}）通过
     * {@code be::isCoreOnline} 这样的方法引用传进来即可，本类不需要认识它。</p>
     *
     * @param terminalOnline 终端是否接入 ME 网络
     * @param coreOnline     核心是否在线（就是 A 的 {@code isCoreOnline()}）
     * @param levelBySlot    第 i 个节点（id 排序后）的等级；越界调用方自行返回 0
     */
    public static ContainerData liveData(BooleanSupplier terminalOnline,
                                         BooleanSupplier coreOnline,
                                         IntUnaryOperator levelBySlot) {
        Objects.requireNonNull(terminalOnline, "terminalOnline");
        Objects.requireNonNull(coreOnline, "coreOnline");
        Objects.requireNonNull(levelBySlot, "levelBySlot");
        return new ContainerData() {

            @Override
            public int get(int index) {
                if (index == DATA_TERMINAL_ONLINE) {
                    return terminalOnline.getAsBoolean() ? 1 : 0;
                }
                if (index == DATA_CORE_ONLINE) {
                    return coreOnline.getAsBoolean() ? 1 : 0;
                }
                int slot = index - DATA_LEVEL_0;
                if (slot < 0 || slot >= LEVEL_CAPACITY) {
                    return 0;
                }
                return Math.max(0, levelBySlot.applyAsInt(slot));
            }

            @Override
            public void set(int index, int value) {
                // 客户端回包方向：状态只由服务端写，这里刻意什么都不做。
            }

            @Override
            public int getCount() {
                return DATA_COUNT;
            }
        };
    }

    // ---- AbstractContainerMenu ------------------------------------------------------------

    /**
     * 容器有效性：玩家存活 + 距终端 ≤ 8 格。
     *
     * <p>刻意<b>不</b>查方块状态：本菜单不认识终端方块类型（那是 A 的注册项），
     * 查到「方块还在不在」是 BE/方块侧的职责（BE 被移除时服务端会在
     * {@code removed(...)} 或 {@code stillValid} 里关窗）。这里只做距离闸门，
     * 保证「跑远了自动关窗」这条原版手感。</p>
     */
    @Override
    public boolean stillValid(Player player) {
        if (player == null || !player.isAlive()) {
            return false;
        }
        Level level = player.level();
        if (level == null) {
            return false;
        }
        return player.distanceToSqr(Vec3.atCenterOf(this.terminalPos)) <= MAX_DISTANCE_SQ;
    }

    /**
     * Shift+点击搬运：本菜单零槽位，所以永远「搬不动」。
     *
     * <p>返回 {@link ItemStack#EMPTY} 而不是原栈：原栈会让 vanilla 认为搬运成功，
     * 玩家手里的物品可能被静默复制或丢失（与 {@code PowerCoreMenu} 的同类判定同款）。</p>
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }
}
