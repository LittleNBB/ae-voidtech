package dev.voidcore.menu;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.NodeIds;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;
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
 * 发电核心 GUI 容器（PLAN §7.3 / §7.5；槽位布局按 {@code docs/design/UI_LAYOUT_CONTRACT.md} §7）。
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
     * 节点状态占用的槽数。
     *
     * <p><b>Phase 4：从 9 个槽（每槽 1 个节点）改成 2 个槽（位打包，每槽 32 个节点）</b>。
     * 2 个槽 × 32 位 = <b>64 个节点</b>，对核心面板（只显示主干节点）足够；
     * 完整升级树走 {@code UpgradeTreeMenu}（2048 个）。</p>
     *
     * <p>旧注释说得很准：「再加节点时必须把 DATA_COUNT 一起 +1，否则新节点会恒读 0
     * —— 表现是 GUI 永远显示 Lv 0/x、玩家点了看不到变化」。
     * 位打包把这个「改数据就静默失效」的陷阱彻底移除了。</p>
     */
    public static final int NODE_SLOTS = 2;

    /** 每个槽打包多少位。 */
    public static final int BITS_PER_NODE = 1;

    /** 每槽容纳节点数 = 32。 */
    public static final int NODES_PER_SLOT = Integer.SIZE / BITS_PER_NODE;

    /** 位打包后可显示的节点数 = 2 × 32 = 64。 */
    public static final int MAX_SYNCED_NODES = NODE_SLOTS * NODES_PER_SLOT;

    /**
     * 数据槽总数 = 4 个状态 + 2 个位打包槽 = <b>6</b>。
     *
     * <p><b>M2-005：19 → 13</b>（删面配置）。<b>Phase 4：13 → 6</b>（位打包）。</p>
     *
     * <p><b>为什么状态槽必须连着打包槽</b>：{@link CoreData#get} 用
     * {@code index - DATA_LEVEL_0} 定位打包槽，中间不能留洞。</p>
     */
    public static final int DATA_COUNT = DATA_LEVEL_0 + NODE_SLOTS;

    /**
     * 面配置按钮的 id 基址 —— <b>M2-005 起已废弃，保留常量只为不破坏旧的按钮包 id 空间</b>。
     *
     * <p>面配置功能已整体删除（用户裁决：固定「顶面进、四周出电量」）。本常量不再被任何
     * 屏幕代码引用；留着是因为 {@link #clickMenuButton} 仍会用 {@code id >= SIDE_BUTTON_BASE}
     * 做一次「明显越界」的兜底拦截 —— 老版本的客户端若发来 100+ 的 id，直接拒绝即可。</p>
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
     * 只读标志（用户裁决 2026-11：「发电核心点开只能查看状态，在虚空升级终端里才能查看升级」）。
     *
     * <p><b>为什么由服务端写进 buffer 而不是客户端自己猜</b>：客户端没有 BE，无法区分
     * 「空手右键核心」得到的<b>状态页</b>和「未来虚空升级终端」开出的<b>可升级页</b> ——
     * 两者是同一个 {@code MenuType}（{@code voidcore:power_core}）。所以 readOnly 是
     * 服务端在开窗时写进附加数据的第二个字段，客户端按<b>同样顺序</b>读回
     * （{@link #PowerCoreMenu(int, Inventory, FriendlyByteBuf)}）。</p>
     *
     * <p>它<b>不只是</b>界面开关：{@link #getCoreForPurchase()} 与 {@link #clickMenuButton(int)}
     * 在只读时一律拒绝，所以即使有人伪造购买包，状态页也不是升级入口。这一层是服务端权威
     * （PLAN §7.1），不能只靠客户端不画按钮。</p>
     */
    private final boolean readOnly;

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

    // ---- 构造（readOnly 的传法见各构造的注释）-------------------------------------------

    /**
     * 服务端构造（{@code SimpleMenuProvider} 用）。
     *
     * <p><b>保留 3 参重载并默认 {@code readOnly = true}</b>：不传 flag 的调用方只可能是
     * 「开窗看状态」这条路径，给 {@code false} 会让所有忘记传参的地方悄悄变成可升级。
     * 未来虚空升级终端必须显式传 {@code false}，那是一次有意的、看得见的选择。</p>
     */
    public PowerCoreMenu(int containerId, Inventory playerInventory, PowerCoreBlockEntity core) {
        this(containerId, playerInventory, core.getBlockPos(), new CoreData(core), core, true);
    }

    /**
     * 服务端构造（显式 readOnly）。
     *
     * @param readOnly {@code true} = 只读状态页（空手右键发电核心）；
     *                 {@code false} = 可升级页（未来的虚空升级终端）
     */
    public PowerCoreMenu(int containerId, Inventory playerInventory, PowerCoreBlockEntity core,
                         boolean readOnly) {
        this(containerId, playerInventory, core.getBlockPos(), new CoreData(core), core, readOnly);
    }

    /**
     * 客户端构造，由 {@code IMenuTypeExtension.create(PowerCoreMenu::new)} 调用：
     * 从 buffer 里读回核心坐标<b>与 readOnly 标志</b>，再用 {@code SimpleContainerData} 接收同步值。
     *
     * <p>读取顺序必须与服务端写手顺序逐字节一致（{@code writeBlockPos} → {@code writeBoolean}），
     * 否则会读到垃圾数据，表现为「客户端菜单参数全是乱的」。</p>
     *
     * <p>入参类型写成 {@link FriendlyByteBuf}（而不是 {@code RegistryFriendlyByteBuf}），
     * 这样方法引用对两种 SAM 签名都兼容。</p>
     */
    public PowerCoreMenu(int containerId, Inventory playerInventory, FriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.readBlockPos(), new SimpleContainerData(DATA_COUNT), null,
                // 只读标志先读出来再交给私有构造：它必须和 writeBlockPos 顺序对齐（见上）。
                buf.readBoolean());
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
                          ContainerData data, @Nullable PowerCoreBlockEntity core, boolean readOnly) {
        super(ModMenus.POWER_CORE.get(), containerId);
        this.corePos = corePos;
        this.core = core;
        this.data = data;
        this.readOnly = readOnly;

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

    /**
     * 本菜单是否为<b>只读状态页</b>（用户裁决：「发电核心点开只能查看状态」）。
     *
     * <p>屏幕层据此跳过全部升级控件的创建与点击处理；服务端的
     * {@link #getCoreForPurchase()} / {@link #clickMenuButton} 也据此拒绝购买请求。
     * 客户端与服务端拿到的是<b>同一个值</b>（服务端开窗时写进 buffer 的第二个字段），
     * 所以界面形态与服务端策略不会分叉。</p>
     */
    public boolean isReadOnly() {
        return readOnly;
    }

    public int getData(int index) {
        return data.get(index);
    }

    /**
     * 升级按钮：{@code id} = 节点下标（{@link UpgradeTree#indexOf(String)}）。
     *
     * <p>这是 M1 的升级入口（PLAN §7.5）：客户端按钮只调
     * {@code minecraft.gameMode.handleInventoryButtonClick(containerId, id)}，vanilla 的
     * {@code ServerboundContainerButtonClickPacket} 会把它送到这里，**不需要**自定义网络包。</p>
     *
     * <p>判定与扣料全部委托给 {@code PowerCoreBlockEntity#tryUpgrade}（服务端权威，PLAN §7.1）；
     * 本方法只做「越界 / 未绑定核心 / BE 已被移除」的防御检查。</p>
     *
     * <p><b>M2-005</b>：面配置按钮分支已删除（面语义固定）。仍保留
     * {@code id >= SIDE_BUTTON_BASE} 的兜底拦截，让旧客户端发来的 100+ id 直接被拒，
     * 而不是落进下面的升级越界判断后表现为「点了没反应却也不报错」。</p>
     *
     * @return {@code true} = 升级成功（vanilla 用它决定是否需要额外同步）
     */
    /**
     * 供购买请求处理器取「玩家当前真正打开的核心」。
     *
     * <p><b>为什么从菜单反查而不是从包里传坐标</b>：包里的坐标是客户端可控的，
     * 那等于允许远程升级任意方块实体。这里返回的 {@code core} 只在这个菜单
     * 服务端注册时被赋过值，客户端无法伪造。</p>
     *
     * <p><b>只读菜单一律返回 {@code null}</b>：空手右键核心得到的是状态页，
     * 它<b>不是</b>升级入口（用户裁决：升级只能在虚空升级终端里做）。这道闸门放在服务端，
     * 所以客户端不管怎么伪造购买包都买不到 —— 光靠「屏幕上不画按钮」是客户端自慰。</p>
     *
     * @return 服务端菜单对应的核心；客户端菜单、只读菜单或已失效时返回 {@code null}
     */
    @Nullable
    public PowerCoreBlockEntity getCoreForPurchase() {
        if (readOnly) {
            return null;   // 状态页不是升级终端：服务端直接拒绝（见方法与类注释）
        }
        if (this.core == null || this.core.isRemoved()) {
            return null;
        }
        if (!this.core.getBlockPos().equals(this.corePos)) {
            return null;   // 核心被移动过：绑定已失效
        }
        return this.core;
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (readOnly) {
            return false; // 只读状态页没有任何按钮；任何按钮包都是伪造的，直接拒
        }
        if (player == null || this.core == null) {
            return false; // 客户端实例：永远不该走到这里（clickMenuButton 只在服务端被调）
        }
        if (id < 0) {
            return false; // 负数不是任何按钮
        }
        if (id >= SIDE_BUTTON_BASE) {
            return false; // M2-005：面配置已删除；100+ 一律视为无效包
        }
        // M2-020：按钮 id 是**槽位号**，不是节点身份。
        // 服务端用自己当前快照解析，绝不信任客户端传来的下标含义
        // （用户裁决：节点列表顺序不是稳定身份，数据包改动后位置会变）。
        java.util.List<dev.voidcore.logic.Upgrade> serverNodes = ServerUpgradeAccess.all();
        if (id < 0 || id >= serverNodes.size()) {
            return false; // 越界按钮 id（防伪造包）
        }
        if (this.core.isRemoved() || !this.core.getBlockPos().equals(this.corePos)) {
            return false; // BE 已被移除/移动：绑定已经失效
        }
        // 由服务端快照把槽位号解析成节点 id，再交给 BE 用**当下**的快照重新验证并计价。
        //
        // M2-052：显式用二参重载（= expectedLevel 未指定）。
        //
        // 为什么这条通道<b>不能</b>带等级：本通道没有任何「客户端等级快照」 ——
        // 按钮 id 只是槽位号（见上），并级不进按钮包，vanilla 的
        // ServerboundContainerButtonClickPacket 只有一个 int（id）。
        // 若在这里硬填一个等级，只能是两种谎言之<b>一</b>：
        //   - 填 {@code 0}：核心其实已是 1 级时，幂等闸门会判 STALE_LEVEL，
        //     合法购买被误拒，表现为「界面显示可买、点了没反应」；
        //   - 填「服务端现值」：闸门恒通过，等于没有闸门。
        //
        // 后一种正是当前选法（{@code tryUpgrade(id, player)}），它是<b>过渡形态</b>：
        // 这条通道没有幂等保护，重复包理论上还能多买一级。之所以暂不修，是因为
        // {@code PowerCoreBlock} 开窗时恒传 {@code readOnly = true}（空手右键只能看状态），
        // 本方法的 {@code readOnly} 守卫在前，所以该分支目前<b>不可达</b>。
        // 将来真把可写页接上时，正确做法是让客户端改发带等级的
        // {@code UpgradeBuyRequestPayload}（与升级树同一条路径），而不是给按钮包硬塞等级。
        return this.core.tryUpgrade(serverNodes.get(id).id(), player);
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
            // 跨维度：开窗时 VoidCoreConfig.LINK_CROSS_DIMENSION 已在开窗路径上校验过，这里不再用距离判定。
            return true;
        }
        double maxDistance = VoidCoreConfig.linkMaxDistance();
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

    /**
     * 第 {@code nodeIndex} 个节点（按 {@code ServerUpgradeAccess.all()} 排序）是否已购买。
     *
     * <h2>Phase 4：GUI 必须用这个方法，不能直接 {@code getData(DATA_LEVEL_0 + i)}</h2>
     * <p>打包后一个槽里装了 32 个节点，直接读槽会拿到**整包值**（例如 4 个节点已购买 →
     * 读到 15），把它当等级用会得出「Lv 15/1」这种荒谬显示。
     * 位解包收在这里，GUI 不需要知道位运算细节。</p>
     *
     * @param nodeIndex 节点在 id 排序表中的下标
     * @return 1 = 已购买，0 = 未购买（越界也返回 0，不抛）
     */
    public int purchasedOf(int nodeIndex) {
        if (nodeIndex < 0 || nodeIndex >= MAX_SYNCED_NODES) {
            return 0;
        }
        int packed = this.getData(DATA_LEVEL_0 + BitPacking.slotOf(nodeIndex));
        return BitPacking.unpack(packed, BitPacking.bitOf(nodeIndex));
    }

    /** 服务端数据源：从 BE 读值；{@code set} 是客户端回传方向，服务端忽略（状态只由服务端改）。 */
    private static final class CoreData implements ContainerData {

        private final PowerCoreBlockEntity core;

        CoreData(PowerCoreBlockEntity core) {
            this.core = core;
        }

        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_CONTACT -> core.getContactPermille();
                case DATA_EMA_RATE -> (int) Math.round(core.getEmaRate() * 1000.0D);
                case DATA_AE_PER_TICK -> (int) Math.round(core.getAePerTick() * 100.0D);
                case DATA_MODE -> modeOf(core);
                default -> {
                    int slotIndex = index - DATA_LEVEL_0;
                    if (slotIndex < 0 || slotIndex >= NODE_SLOTS) {
                        yield 0;
                    }
                    // Phase 4：把这个槽负责的 32 个节点打包成一个 int。
                    // 逐个现读（不缓存）—— 核心状态每 tick 都会变。
                    var serverNodes = ServerUpgradeAccess.all();
                    int base = slotIndex * NODES_PER_SLOT;
                    int packed = 0;
                    for (int bit = 0; bit < NODES_PER_SLOT; bit++) {
                        int nodeIndex = base + bit;
                        if (nodeIndex >= MAX_SYNCED_NODES || nodeIndex >= serverNodes.size()) {
                            break;
                        }
                        // M2-006：节点表按下标取 id，状态一律按 id 查（表里没有 = 未购买）。
                        String nodeId = serverNodes.get(nodeIndex).id();
                        if (NodeIds.levelOf(core.getLevels(), nodeId) > 0) {
                            packed |= (1 << bit);
                        }
                    }
                    yield packed;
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
