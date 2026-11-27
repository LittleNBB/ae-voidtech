package dev.voidcore.menu;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.SideMode;
import dev.voidcore.logic.UpgradeTree;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * 发电核心 GUI 容器（PLAN §7.3 / §7.5）。
 *
 * <p>M1 没有实际 {@code Slot}：只靠 {@link ContainerData} 的同步值显示
 * （联系度、投料速度、AE/t、输出模式、全部升级等级、六面模式），升级按钮走
 * {@link #clickMenuButton}（vanilla 自带 {@code ServerboundContainerButtonClickPacket}，
 * **不需要**自定义网络包）。</p>
 *
 * <p>数据槽布局（下标 = {@link #DATA_*} 常量，M2-001-C2 起共 {@value #DATA_COUNT} 个）：
 * {@code [contactPermille, emaRateMilli, aePerTickX100, aeMode,
 * level0..level8, side0..side5]}。</p>
 */
public class PowerCoreMenu extends AbstractContainerMenu {

    public static final int DATA_CONTACT = 0;
    public static final int DATA_EMA_RATE = 1;
    public static final int DATA_AE_PER_TICK = 2;
    public static final int DATA_MODE = 3;
    public static final int DATA_LEVEL_0 = 4;
    /**
     * 0..3 + 升级等级槽 + 6 个面模式槽。
     *
     * <p><b>M2-001-C2 重新排布</b>：节点表从 6 个涨到 8 个（追加 {@code fluid_input} /
     * {@code chemical_input}），等级槽占 4..11 共 8 个。原来 {@code DATA_SIDE_0 = 10} 会让
     * 第 7、8 个节点的等级**撞进面槽**（玩家的 {@code chemical_input} 等级会被当成某个面的模式
     * 画出来，且等级本身读不到）。所以面槽整体后移到 12，总数 16 → 18。</p>
     *
     * <p><b>M2-001-C2 第 4 层（核废料闸门）：18 → 19</b>。节点表再涨 1 个（追加
     * {@code nuclear_input}，下标 8），等级槽变成 4..12 共 9 个，面槽起点让到 13。
     * 若不改这里，第 9 个节点的等级会落进面槽：{@link CoreData#get} 的
     * {@code levelSlots = DATA_SIDE_0 - DATA_LEVEL_0} 夹取会让它<b>恒读 0</b>，
     * 表现是 GUI 永远显示 {@code Lv 0/1}、玩家点了也看不到变化（升级其实已经成功）。</p>
     *
     * <p>排布：{@code [0..3 状态][4..12 节点等级 ×9][13..18 面模式 ×6]}。</p>
     */
    public static final int DATA_COUNT = 19;

    /**
     * 六面模式的首个数据下标（M2-001-C1 / SIDE_CONFIG_DESIGN §4.2）。
     *
     * <p>下标排布：{@code DATA_SIDE_0 + Direction.ordinal()}，值 = {@link SideMode#ordinal()}。
     * <b>不是</b> N/S/E/W/U/D 的书写顺序 —— {@code Direction.values()} 的实际顺序是
     * {@code DOWN, UP, NORTH, SOUTH, WEST, EAST}（0..5），屏幕按钮必须按同一顺序发 id。</p>
     *
     * <p><b>M2-001-C2：10 → 12</b>。{@code DATA_LEVEL_0 = 4} 起要放 8 个节点等级（4..11），
     * 面槽必须让到 12 之后。改动是纯下标位移：{@code Direction.ordinal()} 的顺序、
     * NBT 的 {@code "sides"} 数组、{@code cycleSideMode} 三者都不受影响。</p>
     *
     * <p><b>M2-001-C2 第 4 层：12 → 13</b>。追加 {@code nuclear_input}（下标 8）后等级槽是
     * 4..12 共 9 个，面槽起点必须到 13；{@code DATA_COUNT} 同步 18 → 19。
     * 面槽的排列语义（{@code DATA_SIDE_0 + Direction.ordinal()}）完全不变，只是整体后移一位。</p>
     */
    public static final int DATA_SIDE_0 = 13;

    /**
     * 面配置按钮的 id 基址（M2-001-C1 / §4.1）。
     *
     * <p>按钮 id = {@code SIDE_BUTTON_BASE + Direction.ordinal()}，与升级按钮（id = 节点下标 0..5）
     * 完全不重叠；判定一律用 {@code id >= SIDE_BUTTON_BASE}，不写死上限 —— 越界的面下标
     * 在下面按 {@code Direction.values()} 长度再拦一次（防伪造包）。</p>
     */
    public static final int SIDE_BUTTON_BASE = 100;

    /** 输出模式（{@link #DATA_MODE} 的取值）。 */
    public static final int MODE_AE = 0;
    public static final int MODE_FE = 1;
    public static final int MODE_OFFLINE = 2;

    /** 服务端用：核心位置（客户端也用它去 client level 里找位置做距离校验）。 */
    private final BlockPos corePos;
    /** 仅服务端非 null：升级按钮的处理需要真正的 BE。 */
    @Nullable
    private final PowerCoreBlockEntity core;
    private final ContainerData data;

    /** 服务端构造（{@code SimpleMenuProvider} 用）。 */
    public PowerCoreMenu(int containerId, Inventory playerInventory, PowerCoreBlockEntity core) {
        this(containerId, playerInventory, core.getBlockPos(), new CoreData(core), core);
    }

    /**
     * 客户端构造，由 {@code IMenuTypeExtension.create(PowerCoreMenu::new)} 调用：
     * 从 buffer 里读回核心坐标，再用 {@code SimpleContainerData} 接收同步值。
     *
     * <p>注意：入参类型写成 {@link FriendlyByteBuf}（而不是 {@code RegistryFriendlyByteBuf}），
     * 这样方法引用对两种 SAM 签名都兼容。</p>
     */
    public PowerCoreMenu(int containerId, Inventory playerInventory, FriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.readBlockPos(), new SimpleContainerData(DATA_COUNT), null);
    }

    private PowerCoreMenu(int containerId, Inventory playerInventory, BlockPos corePos,
                          ContainerData data, @Nullable PowerCoreBlockEntity core) {
        super(ModMenus.POWER_CORE.get(), containerId);
        this.corePos = corePos;
        this.core = core;
        this.data = data;
        for (int i = 0; i < DATA_COUNT; i++) {
            final int index = i;
            this.addDataSlot(new net.minecraft.world.inventory.DataSlot() {
                @Override
                public int get() {
                    return data.get(index);
                }

                @Override
                public void set(int value) {
                    data.set(index, value);
                }
            });
        }
    }

    public BlockPos getCorePos() {
        return corePos;
    }

    public int getData(int index) {
        return data.get(index);
    }

    /**
     * 某一面的当前模式（客户端读同步值）。
     *
     * <p>越界/异常值一律夹回 {@link SideMode#DISABLED}：客户端 SynchedData 在开窗瞬间可能还是 0，
     * 而 {@code SideMode.values()[x]} 一旦越界就是崩溃（GUI 崩掉比显示灰色严重得多）。</p>
     *
     * @param side 物理面
     */
    public SideMode getSideMode(Direction side) {
        if (side == null) {
            return SideMode.DISABLED;
        }
        return SideMode.byOrdinal(getData(DATA_SIDE_0 + side.ordinal()));
    }

    /**
     * 升级按钮：{@code id} = 节点下标（{@link UpgradeTree#indexOf(String)}）。
     *
     * <p>这是 M1 的升级入口（PLAN §7.5）：客户端按钮只调
     * {@code minecraft.gameMode.handleInventoryButtonClick(containerId, id)}，
     * vanilla 的 {@code ServerboundContainerButtonClickPacket} 会把它送到这里，
     * **不需要**自定义网络包。</p>
     *
     * <p>判定与扣料全部委托给 {@code PowerCoreBlockEntity#tryUpgrade}（服务端权威，PLAN §7.1）；
     * 本方法只做「越界 / 未绑定核心 / BE 已被移除」的防御检查。</p>
     *
     * @return {@code true} = 升级成功（vanilla 用它决定是否需要额外同步）
     */
    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (player == null || this.core == null) {
            return false; // 客户端实例：永远不该走到这里（clickMenuButton 只在服务端被调）
        }
        if (id < 0) {
            return false; // 负数不是任何按钮
        }
        // M2-001-C1（SIDE_CONFIG_DESIGN §4.1）：面配置按钮 id = SIDE_BUTTON_BASE + Direction.ordinal()。
        // 必须放在升级分支**之前**：100+ 的 id 会先被下面的升级越界检查挡掉（永远返回 false），
        // 表现就是「点了面按钮没反应」。
        if (id >= SIDE_BUTTON_BASE) {
            int dirIndex = id - SIDE_BUTTON_BASE;
            Direction[] sides = Direction.values();
            if (dirIndex < 0 || dirIndex >= sides.length) {
                return false; // 伪造/越界包
            }
            if (this.core.isRemoved() || !this.core.getBlockPos().equals(this.corePos)) {
                return false; // 绑定失效：与升级分支同一套防御
            }
            // 循环切换由 BE 负责（服务端权威，PLAN §7.1），并在这里完成 setChanged +
            // level.invalidateCapabilities(pos)，让邻居丢弃旧的 capability 缓存。
            this.core.cycleSideMode(sides[dirIndex]);
            return true;
        }
        if (id >= UpgradeTree.all().size()) {
            return false; // 越界按钮 id（防伪造包）
        }
        if (this.core.isRemoved() || !this.core.getBlockPos().equals(this.corePos)) {
            return false; // BE 已被移除/移动：绑定已经失效
        }
        return this.core.tryUpgrade(UpgradeTree.all().get(id).id(), player);
    }

    /**
     * 容器有效性（PLAN §7.3）：玩家存活 + 核心 BE 有效 + 距离 ≤ {@code link.maxDistance}
     * （0 = 只判 BE 有效）。
     */
    @Override
    public boolean stillValid(Player player) {
        if (!player.isAlive()) {
            return false;
        }
        // 服务端用 BE 自己的维度（跨维度开窗时 player.level() 里没有核心方块）；
        // 客户端实例 core == null，退回玩家所在维度（客户端不做关闭判定）。
        Level level = this.core != null ? this.core.getLevel() : player.level();
        if (level == null || !level.getBlockState(corePos).is(ModBlocks.POWER_CORE.get())) {
            return false;
        }
        if (level != player.level()) {
            // 跨维度：开窗时 VoidCorePanelItem 已按 link.crossDimension 校验过，这里不再用距离判定。
            return true;
        }
        double maxDistance = VoidCoreConfig.LINK_MAX_DISTANCE.get();
        if (maxDistance <= 0.0D) {
            return true;
        }
        return player.distanceToSqr(Vec3.atCenterOf(corePos)) <= maxDistance * maxDistance;
    }

    /** M1 无 Slot，快速移动永远是空操作。 */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        return ItemStack.EMPTY;
    }

    /** 服务端数据源：从 BE 读值；{@code set} 是客户端回传方向，服务端忽略（状态只由服务端改）。 */
    private static final class CoreData implements ContainerData {

        private final PowerCoreBlockEntity core;

        CoreData(PowerCoreBlockEntity core) {
            this.core = core;
        }

        @Override
        public int get(int index) {
            if (index >= DATA_SIDE_0) {
                // M2-001-C1：面模式槽。index - DATA_SIDE_0 就是 Direction.ordinal()
                // （DOWN, UP, NORTH, SOUTH, WEST, EAST）。越界一律回 DISABLED。
                int dirIndex = index - DATA_SIDE_0;
                Direction[] sides = Direction.values();
                if (dirIndex < 0 || dirIndex >= sides.length) {
                    return SideMode.DISABLED.ordinal();
                }
                return core.getSideMode(sides[dirIndex]).ordinal();
            }
            return switch (index) {
                case DATA_CONTACT -> core.getContactPermille();
                case DATA_EMA_RATE -> (int) Math.round(core.getEmaRate() * 1000.0D);
                case DATA_AE_PER_TICK -> (int) Math.round(core.getAePerTick() * 100.0D);
                case DATA_MODE -> modeOf(core);
                default -> {
                    int nodeIndex = index - DATA_LEVEL_0;
                    // 等级槽只占 [DATA_LEVEL_0, DATA_SIDE_0)。上面已拦掉 index >= DATA_SIDE_0，
                    // 这里再按「面槽之前的槽数」夹一次：将来若节点数涨过 9 个，等级槽会撞进面槽，
                    // 与其静默把等级当模式发出去，不如让越界等级读 0（GUI 顶多显示错等级，不会错模式）。
                    // 当前节点数 = 9（0..8），levelSlots = 13 - 4 = 9，正好装得下 —— 再追加节点时
                    // 必须同时把 DATA_SIDE_0 / DATA_COUNT 各 +1，否则新节点会恒读 0。
                    int levelSlots = DATA_SIDE_0 - DATA_LEVEL_0;
                    yield nodeIndex >= 0 && nodeIndex < UpgradeTree.size() && nodeIndex < levelSlots
                            ? core.getLevels()[nodeIndex] : 0;
                }
            };
        }

        @Override
        public void set(int index, int value) {
            // 客户端回包方向，服务端不做写回。
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }

        /**
         * 输出模式（PLAN §5.7 / §6.5）：装兼容卡 → FE（AE 直出停用）；已接网 → AE；否则 OFFLINE。
         *
         * <p>只在服务端被调用（{@code ContainerData} 的服务端实例），客户端拿到的是同步值。</p>
         */
        private static int modeOf(PowerCoreBlockEntity core) {
            if (core.hasCompatCard()) {
                return MODE_FE;
            }
            return core.isOnline() ? MODE_AE : MODE_OFFLINE;
        }
    }
}
