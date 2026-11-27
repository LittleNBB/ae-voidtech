package dev.voidcore.menu;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.SideMode;
import dev.voidcore.logic.UpgradeTree;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModItems;
import dev.voidcore.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import org.jetbrains.annotations.Nullable;

/**
 * 发电核心 GUI 容器（PLAN §7.3 / §7.5；槽位布局按 {@code UI_LAYOUT_CONTRACT.md} §7）。
 *
 * <p>M1 时本菜单<b>没有</b>任何 {@link Slot}，只靠 {@link ContainerData} 的同步值显示
 * （联系度、投料速度、AE/t、输出模式、全部升级等级、六面模式），升级按钮走
 * {@link #clickMenuButton}（vanilla 自带 {@code ServerboundContainerButtonClickPacket}，
 * **不需要**自定义网络包）。</p>
 *
 * <p><b>M2-002-B 起有 37 个槽位</b>：兼容卡槽 1 个 + 玩家背包 36 个。这是一处结构性变化，
 * 不是"多画几个格子"—— 它把 FE 输出链从<b>代码完备但玩家不可达</b>变成可操作
 * （{@code VoidCompatCardItem} 的 FE 链路早就写完了，缺的就是插卡的入口）。</p>
 *
 * <p>数据槽布局（下标 = {@link #DATA_*} 常量，共 {@value #DATA_COUNT} 个）：
 * {@code [contactPermille, emaRateMilli, aePerTickX100, aeMode,
 * level0..level8, side0..side5]}。<b>槽位的加入没有动这套下标</b> ——
 * {@link ContainerData} 与 {@link Slot} 是两套独立编号，混在一起是 bug 温床。</p>
 */
public class PowerCoreMenu extends AbstractContainerMenu {

    // ---- 几何（契约 §2 冻结值；屏幕绘制与槽位落位共用这一份，避免两边各存一套）----------

    /** 面板宽 176（{@code 9*18-2+2*8}，AE 硬规则）。 */
    public static final int PANEL_WIDTH = 176;
    /** 面板高 260（AE 自身跨度 168~253，高度由内容决定）。 */
    public static final int PANEL_HEIGHT = 260;

    /**
     * 玩家背包与快捷栏：<b>底部锚定</b>（AE {@code player_inventory.json:3-25}）。
     *
     * <p>{@code Position.java:89-95}：没给 {@code top} 时 {@code y = bounds.getHeight() - bottom}
     * —— 所以 {@code bottom} 是<b>距面板底边的距离</b>，面板高度一变背包自动贴底。
     * 这正是原版箱子 GUI 的坐标（{@code H=168} 时 84 / 102 / 120 / 142 / 73），
     * 也是 07:264 强调的「用 bottom 而不是 top 定位」。</p>
     *
     * <p><b>必须用算式，不能写死 176/234/165</b>：写死之后一旦面板高度变化，
     * 背包就与面板脱钩（三类经典症状：快捷栏掉到面板外、标题压在背包高光上、
     * 底部多出一条面板底色）。</p>
     */
    public static final int INV_LEFT = 8;
    public static final int SLOT_STEP = 18;
    /** {@code bottom: 84} → 主背包 3 行首行 176 / 194 / 212。 */
    public static final int INV_TOP = PANEL_HEIGHT - 84;
    /** {@code bottom: 26} → 快捷栏 234。 */
    public static final int HOTBAR_TOP = PANEL_HEIGHT - 26;
    /** 标题 {@code bottom: 95} → 165（{@code player_inventory.json:16-23}）。 */
    public static final int INV_TITLE_Y = PANEL_HEIGHT - 95;

    /**
     * 卡槽：AE {@code "upgrades": { "right": 2, "top": 0 }}（{@code common/common.json:9-13}）。
     *
     * <p>{@code Position.java:84-85}：{@code x = bounds.getWidth() - right = 176 - 2 = 174}；
     * {@code top: 0} → y = 0。所以 28×28 的底板左上角在 (174, 0)，占 {@code x 174..201}、
     * {@code y 0..27} —— 面板右外侧，故意压在面板右边框上。</p>
     */
    public static final int CARD_PANEL_LEFT = PANEL_WIDTH - 2;

    /**
     * 卡槽<b>槽位对象</b>坐标 = (175, 6)。
     *
     * <p>{@code UpgradesPanel.java:112-122}：
     * {@code slotOriginX = this.x}（<b>不含 PADDING</b>）、
     * {@code slotOriginY = this.y + PADDING}（= 0 + 5）、
     * 再各 +1 → {@code 175} / {@code 6}。</p>
     *
     * <p><b>与绘制差 4px，这是 AE 的刻意设计，不要"修正"</b>：绘制侧
     * （{@code drawBackgroundLayer:135-136}）用 {@code this.x + PADDING = 179}、
     * {@code this.y + PADDING = 5}，而槽位对象不含 PADDING。两个值都要照抄，
     * 只抄一个会整体错位。屏幕侧的绘制入口是 {@code VoidPalette.drawCardPanel}。</p>
     */
    public static final int CARD_SLOT_LEFT = CARD_PANEL_LEFT + 1;   // 174 + 1 = 175
    public static final int CARD_SLOT_TOP = 5 + 1;                 // 0 + PADDING(5) + 1 = 6

    /**
     * 槽位顺序契约（契约 §7.1，极重要）：{@code index 0} = 卡槽、{@code 1..36} = 玩家背包。
     *
     * <p>为什么顺序不能反：{@link #quickMoveStack} 按「卡槽 → 背包」单向搬运，
     * 而点击包按<b>槽位下标</b>寻址。顺序一变，「把卡塞进卡槽」会变成「把卡塞回背包」。</p>
     */
    public static final int CARD_SLOT_INDEX = 0;
    public static final int INV_START = 1;
    public static final int INV_END = 37;
    /** 槽位总数 = 1 卡槽 + 27 主背包 + 9 快捷栏。<b>客户端与服务端必须相等</b>。 */
    public static final int SLOT_COUNT = INV_END;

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
     *
     * <p><b>M2-002-B</b>：加槽位<b>不动</b>本常量。{@code ContainerData} 的编号与
     * {@link Slot} 的编号是两个独立命名空间，没有任何理由让它们互相牵制。</p>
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
     * <p>按钮 id = {@code SIDE_BUTTON_BASE + Direction.ordinal()}，与升级按钮（id = 节点下标 0..8）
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

    /**
     * 客户端卡槽的占位 handler（仅客户端非 null，契约 §7.2）。
     *
     * <p>客户端没有真实 BE，但<b>槽位数量必须与服务端一致</b>：vanilla 的点击包按
     * {@code slots} 下标寻址，服务端 37、客户端 36 会让客户端发出下标 36 的包，
     * 服务端 {@code slots.get(36)} 直接 {@code IndexOutOfBoundsException}。</p>
     *
     * <p>这个占位对象<b>不参与任何业务逻辑</b>：真正的卡状态由 BE 通过 NBT 存档 +
     * 服务端的槽位同步包决定（{@code ClientboundContainerSetSlotPacket} 会把它替换成真实内容），
     * 我们从不读取它的值去做判断。</p>
     */
    @Nullable
    private final IItemHandler clientCardPlaceholder;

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

    /**
     * 两条构造路径的<b>共同</b>实现（契约 §7.2 的关键保证）。
     *
     * <p>槽位在这里统一添加，而不是在两个公开构造里各写一遍 —— 后者正是
     * 「客户端漏加几个槽位」这类只在开窗时才崩、且本地跑不出来（无图形界面）的 bug 的温床。
     * 只要 {@code core == null} 判定正确，37 个槽位就是<b>同一个代码路径</b>产出的，
     * 客户端与服务端不可能出现数量差。</p>
     */
    private PowerCoreMenu(int containerId, Inventory playerInventory, BlockPos corePos,
                          ContainerData data, @Nullable PowerCoreBlockEntity core) {
        super(ModMenus.POWER_CORE.get(), containerId);
        this.corePos = corePos;
        this.core = core;
        this.data = data;

        // ---- 槽位（index 0..36，契约 §7.1）---------------------------------------------------
        // 卡槽：服务端接 BE 的真实 handler；客户端接占位 handler（同上文 clientCardPlaceholder）。
        // mayPlace 与 PowerCoreBlockEntity 的 cardHandler.isItemValid 同源判据（都判 VOID_COMPAT_CARD），
        // 否则会出现「GUI 让放 / 漏斗不让放」或者反过来的分裂行为。
        this.clientCardPlaceholder = core == null ? new ItemStackHandler(1) : null;
        final IItemHandler cardHandler = core != null ? core.getCardHandler() : this.clientCardPlaceholder;
        this.addSlot(new SlotItemHandler(cardHandler, 0, CARD_SLOT_LEFT, CARD_SLOT_TOP) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                // 与 PowerCoreBlockEntity.cardHandler.isItemValid 同一判据（契约 §7.2）。
                if (!stack.is(ModItems.VOID_COMPAT_CARD.get())) {
                    return false;
                }
                // 客户端不做本地预测：真正放不放得下由服务端 authoritative 判定，
                // 服务端拒绝时槽位同步包会把内容改回来，界面不会骗人。
                return PowerCoreMenu.this.core != null;
            }

            @Override
            public int getMaxStackSize() {
                return 1;   // 兼容卡不可堆叠，槽位也按 1 限
            }
        });

        // 玩家主背包 27 格（契约 §7.3，AE 规则）：行为 3、列 9。
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(playerInventory, col + row * 9 + 9,
                        INV_LEFT + col * SLOT_STEP, INV_TOP + row * SLOT_STEP));
            }
        }
        // 玩家快捷栏 9 格（hotbar 在 Inventory 里是 0..8）。
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, INV_LEFT + col * SLOT_STEP, HOTBAR_TOP));
        }

        // ---- 客户端/服务端槽位数量一致性闸门（契约 §7.2 的第一道防线）-----------------------
        // 这是本次改动最容易崩的地方：vanilla 的点击包按 slots 下标寻址，两边数量不等
        // 就是 IndexOutOfBoundsException（而且只在开窗/点击时炸，静态检查看不出来）。
        // 上面的槽位是**同一个代码路径**产出的（两条构造都汇到这个私有构造），所以这里
        // 断言的是「代码写错了」而不是「分支漏加」：一旦有人删掉某段 addSlot，加载期立刻报错，
        // 而不是等到玩家点第 37 个格子。
        if (this.slots.size() != SLOT_COUNT) {
            throw new IllegalStateException("PowerCoreMenu slot count " + this.slots.size()
                    + " != " + SLOT_COUNT + " (client and server must agree, see UI_LAYOUT_CONTRACT §7.2)");
        }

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
     * 升级 / 面配置按钮：{@code id} = 节点下标（{@link UpgradeTree#indexOf(String)}）或
     * {@link #SIDE_BUTTON_BASE} + {@code Direction.ordinal()}。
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

    /**
     * Shift+点击搬运（契约 §7.4）。
     *
     * <p>本菜单只有一个容器槽（卡槽），所以规则很短：</p>
     * <ul>
     *   <li><b>从卡槽移出</b> → 找背包空位（{@code reverseDirection=true}，先填快捷栏，与 vanilla 一致）</li>
     *   <li><b>从背包移入</b> → <b>仅当</b>物品是 {@code VOID_COMPAT_CARD} 才进卡槽；否则原样退回
     *       {@link ItemStack#EMPTY}（返回值代表"一个都没搬动"）</li>
     * </ul>
     *
     * <p><b>为什么非卡物品必须返回 EMPTY 而不是把它丢进某个槽</b>：本菜单没有别的容器槽，
     * 「搬不动」的语义就是返回空栈。返回原栈会让 vanilla 认为搬运成功，玩家的物品可能被
     * 静默复制或丢失。</p>
     *
     * <p>卡槽 {@code mayPlace} 已经做了 {@code VOID_COMPAT_CARD} 判定，这里的类型检查是第二道闸门：
     * {@link #moveItemStackTo} 内部会不会落到卡槽取决于 {@code mayPlace}，但提前判定可以
     * 避免「背包→背包」这种本菜单不该发生的行为（{@code moveItemStackTo} 在
     * {@code reverseDirection=true} 时可能把物品挪到另一个背包槽，对玩家是"物品跳位移"）。</p>
     */
    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= this.slots.size()) {
            return ItemStack.EMPTY;     // 伪造/越界包
        }
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        // 与 vanilla 完全一致的做法：拿到的是容器里的**活栈**，moveItemStackTo 就地搬运它，
        // 再单独留一份 copy 作返回值（vanilla 用 copy 表示"玩家拿到的那个栈"）。
        // 若改成「先 copy 再搬 copy」，部分搬运时活栈不会被更新 —— 表现为物品在槽里
        // 视觉不变、实际总量翻倍（复制 bug）。
        ItemStack inSlot = slot.getItem();
        ItemStack result = inSlot.copy();

        boolean changed;
        if (index == CARD_SLOT_INDEX) {
            // 卡槽 → 玩家背包（含快捷栏）
            changed = this.moveItemStackTo(inSlot, INV_START, INV_END, true);
        } else {
            // 玩家背包 → 卡槽：只有兼容卡才进；别的物品在这里就返回 EMPTY。
            if (!inSlot.is(ModItems.VOID_COMPAT_CARD.get())) {
                return ItemStack.EMPTY;
            }
            changed = this.moveItemStackTo(inSlot, CARD_SLOT_INDEX, CARD_SLOT_INDEX + 1, false);
        }
        if (!changed) {
            return ItemStack.EMPTY;
        }
        if (inSlot.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        slot.onTake(player, inSlot);
        return result;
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
