package dev.voidcore.menu;

import dev.voidcore.VoidCoreConfig;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.CrystalReturn;
import dev.voidcore.logic.NodeIds;
import dev.voidcore.upgrade.server.ServerUpgradeAccess;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModItems;
import dev.voidcore.registry.ModMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;
import org.jetbrains.annotations.Nullable;

/**
 * 发电核心 GUI 容器（PLAN §7.3 / §7.5）。
 *
 * <p>本菜单有<b>两种几何</b>，由 {@link #isReadOnly()} 决定：</p>
 * <ul>
 *   <li><b>只读状态页</b>（空手右键核心，{@code readOnly = true}）：176×236 的窄面板 ——
 *       只有状态读数 + 兼容卡槽 + 量子纠缠奇点槽，没有升级区。卡槽在 (152, 5)，
 *       奇点槽在 (152, 121)，背包贴 236 的底边。</li>
 *   <li><b>可升级页</b>（{@code readOnly = false}）：176×260 的旧几何 ——
 *       卡槽在 (175, 6)，背包贴 260 的底边。这是 M2 起的既有布局，<b>一个像素都不动</b>。</li>
 * </ul>
 * <p>为什么几何跟着 readOnly 走而不是"再开一个菜单类型"：两者是同一个
 * {@code MenuType}（{@code voidcore:power_core}），readOnly 是服务端写进 buffer 的
 * 第二个字段，客户端按同样顺序读回 —— 所以两边对几何的判断必然一致，
 * 不会出现「客户端按 192 画、服务端按 260 放槽」的错位。</p>
 *
 * <h2>槽位数量与几何是两件事</h2>
 * <p>两种几何下的槽位<b>数量可以不同</b>，但<b>同一几何下客户端与服务端必须相等</b>：
 * vanilla 的点击包按槽位<b>下标</b>寻址，数量不等就是 {@code IndexOutOfBoundsException}。
 * 所以几何分支只改 {@code x}/{@code y} 参数与「要不要加第 4 个槽」，不走两套 {@code addSlot} 逻辑。</p>
 *
 * <h2>量子纠缠奇点槽（本轮新增，只读页专属）</h2>
 * <p>只读状态页在 <b>index 37</b> 追加一个 1×16×16 的槽，专门放 AE2 的量子纠缠奇点。
 * 它<b>必须排在全部 36 个背包槽之后</b>：兼容卡是 index 0、玩家背包是 1..36，
 * 这两个下标是既有契约（{@link #quickMoveStack} 与老按键包都按它寻址），
 * 插在中间会让「把卡塞进卡槽」变成「把卡塞回背包」。所以是<b>追加</b>，不是重排。</p>
 * <p>可升级页<b>没有</b>这个槽（{@link #SLOT_COUNT} = 37 保持原样）：那是 M2 冻结的
 * 176×260 布局，量子链接只在状态页呈现。于是只读页 38 槽、可升级页 37 槽，
 * 各自的 {@link #getSlotCount()} 与客户端一致。</p>
 *
 * <h2>数据槽布局</h2>
 * <p><b>旧字段一个没动</b>（{@code DATA_CONTACT..} 与位打包槽保持原下标），
 * 新的读数块追加在末尾：</p>
 * <pre>
 * index 0             : 联系度千分比（旧，int 直存）
 * index 1             : EMA 速率 ×1000（旧）
 * index 2             : AE/t ×100（旧）
 * index 3             : 输出模式（旧编码，{@code MODE_AE/MODE_FE/MODE_OFFLINE}）
 * index 4, 5          : 节点购买位打包（旧，2 槽 × 32 位 = 64 节点）
 * index 6 .. 37       : 核心读数块（{@link CoreStatus}，32 个定长槽：8 读数 + 15 结构
 *                       + 1 量子链接 + 4 编织/结晶 + 2 编织联系度加成 + 1 准入确认 + 连接）
 * 共 38 个（DATA_COUNT）
 * </pre>
 * <p>为什么新的块<b>追加</b>而不是替换旧字段：老屏幕（{@code PowerCoreScreen}）
 * 还在按旧下标读值，而本次任务不允许动视觉代码。追加让两套读者共存，
 * 等屏幕切到 {@link #getCoreStatus()} 之后再删旧下标即可。</p>
 *
 * <h2>FE 读数是完整 32 位</h2>
 * <p>读数块走 NeoForge 的 {@code AdvancedContainerSetDataPayload}
 * （{@code VAR_INT}，已在 {@code build/moddev/artifacts} 的 NeoForge 源码中核实），
 * 不再受原版 {@code short} 截断影响。所以 100000 乃至 {@code Integer.MAX_VALUE}
 * 的 FE 存量能原样往返 —— 旧的 {@code ×100} 定点编码在读数块里<b>不</b>继续使用。</p>
 */
public class PowerCoreMenu extends AbstractContainerMenu {

    // ---- 几何（契约 §2 冻结值；屏幕绘制与槽位落位共用这一份，避免两边各存一套）----------

    /** 面板宽 176（{@code 9*18-2+2*8}，AE 硬规则）。两种几何共用。 */
    public static final int PANEL_WIDTH = 176;

    /**
     * 可升级页（{@code readOnly = false}）的面板高 260 —— <b>既有冻结值，不要改</b>。
     *
     * <p>它是 M2 起的布局：升级区 + 背包 + 快捷栏。只读状态页用自己的
     * {@link #READ_ONLY_PANEL_HEIGHT}（236），由 {@link #getPanelHeight()} 按分支返回。</p>
     */
    public static final int PANEL_HEIGHT = 260;

    /**
     * 只读状态页（{@code readOnly = true}）的面板高 236。
     *
     * <p><b>本轮 216 → 236</b>（+20）：状态页要在 QES 行下方留出「领取结晶」按钮的位置，
     * 而按钮与读数区不能挤在一起，所以面板 216 → 236，同时 {@link #READ_ONLY_QES_ROW_TOP}
     * 整体下移 20（97 → 117）——按钮落在 QES 行与背包之间，与读数区不打架。</p>
     *
     * <p>216 的来历（保留成背景）：状态页在读数面板与「物品栏」之间插了一行独立的
     * 「量子纠缠奇点」槽位（QES 行，旧值 y 97..118），需要 24px 纵向空间，
     * 于是新高度 = 192 + 24 = 216。</p>
     *
     * <p>192 的来历：状态页没有升级区，只留「读数区 + 兼容卡槽 + 玩家背包」。
     * 192 = 3 行背包（{@code 108..161}）+ 快捷栏（{@code 166..183}）+ 上下留白，
     * 刚好让「背包标签 97」落在读数区下方。历次改动都只动面板高度，
     * 背包三件套始终用 {@code bottom} 锚定（见 {@link #READ_ONLY_INV_TOP} 等）——
     * 所以「背包贴底」这条规则一次都没变过。</p>
     */
    public static final int READ_ONLY_PANEL_HEIGHT = 236;

    /**
     * 只读页 QES 行所吃掉的纵向高度。
     *
     * <p>背包/快捷栏/标签三者全部由 {@code READ_ONLY_PANEL_HEIGHT - 常量} 算出，
     * 所以面板高度 +24 时它们自动 +24、自动仍然贴底 —— 这个常量只是把那个 24 写成
     * 一处可以引用的名字，避免屏幕侧再硬编码一遍（见 {@code PowerCoreScreen} 的 QES 行几何）。</p>
     */
    public static final int READ_ONLY_QES_ROW_HEIGHT = 24;

    public static final int INV_LEFT = 8;
    public static final int SLOT_STEP = 18;

    /**
     * 可升级页的背包/快捷栏/标签纵坐标（{@code bottom} 锚定，见下）。
     *
     * <p>{@code Position.java:89-95}：没给 {@code top} 时 {@code y = height - bottom}
     * —— 所以 {@code bottom} 是<b>距面板底边的距离</b>，面板高度一变背包自动贴底。
     * 这正是原版箱子 GUI 的坐标（{@code H=168} 时 84 / 102 / 120 / 142 / 73）。
     * <b>必须用算式，不能写死</b>：写死之后一旦面板高度变化，背包就与面板脱钩。</p>
     */
    public static final int INV_TOP = PANEL_HEIGHT - 84;
    public static final int HOTBAR_TOP = PANEL_HEIGHT - 26;
    public static final int INV_TITLE_Y = PANEL_HEIGHT - 95;

    /**
     * 只读状态页的背包/快捷栏/标签纵坐标（同样 {@code bottom} 锚定，只是底边是 236）。
     *
     * <p>本轮面板 216 → 236 后，这三条算式<b>一个字符都没改</b>，取值自动变成
     * 152 / 210 / 141 —— 这正是 {@code bottom} 锚定的价值：新加的 20px 由面板高度承担，
     * 背包依旧贴底，不需要在这里再减一遍 20（减了就是下移 40，背包会掉出面板）。</p>
     */
    public static final int READ_ONLY_INV_TOP = READ_ONLY_PANEL_HEIGHT - 84;
    public static final int READ_ONLY_HOTBAR_TOP = READ_ONLY_PANEL_HEIGHT - 26;
    public static final int READ_ONLY_INV_TITLE_Y = READ_ONLY_PANEL_HEIGHT - 95;

    /**
     * 可升级页的卡槽底板左边界：AE {@code "upgrades": { "right": 2, "top": 0 }}。
     *
     * <p>{@code Position.java:84-85}：{@code x = width - right = 176 - 2 = 174}。
     * 28×28 的底板左上角在 (174, 0)，占 {@code x 174..201} —— 面板右外侧，
     * 故意压在面板右边框上。</p>
     */
    public static final int CARD_PANEL_LEFT = PANEL_WIDTH - 2;

    /**
     * 可升级页的卡槽<b>槽位对象</b>坐标 = (175, 6)。
     *
     * <p>{@code UpgradesPanel.java:112-122}：{@code slotOriginX = this.x}（<b>不含
     * PADDING</b>）、{@code slotOriginY = this.y + PADDING}（= 0 + 5），再各 +1 →
     * {@code 175} / {@code 6}。</p>
     *
     * <p><b>与绘制差 4px，这是 AE 的刻意设计，不要"修正"</b>：绘制侧用
     * {@code x + PADDING = 179}、{@code y + PADDING = 5}，而槽位对象不含 PADDING。</p>
     */
    public static final int CARD_SLOT_LEFT = CARD_PANEL_LEFT + 1;   // 174 + 1 = 175
    public static final int CARD_SLOT_TOP = 5 + 1;                 // 0 + PADDING(5) + 1 = 6

    /**
     * 只读状态页的卡槽槽位坐标 = (152, 5)。
     *
     * <p>状态页窄而短，卡槽跟着收进面板内（不再悬在外面）：{@code 152 + 16 = 168}，
     * 距右边框 8 —— 与背包左边界 8 对称。<b>y = 5</b> 与读数区的首行基线同高，
     * 让「插卡」这件事在视觉上属于状态区而不是背包区。</p>
     */
    public static final int READ_ONLY_CARD_SLOT_LEFT = 152;
    public static final int READ_ONLY_CARD_SLOT_TOP = 5;

    // ---- 只读状态页的「量子纠缠奇点」行（本轮新增）----------------------------------------

    /**
     * QES 行的纵向范围：{@code y 117..138}（相对面板左上角）。
     *
     * <p>为什么是 117：读数面板从 23 起、FE 行止于约 95（{@code RO_PANEL_Y + 62 + 10}），
     * 隔 2px 落在 97 —— 那是旧值，本轮整体再下移 20，因为 QES 行下方要留出
     * 「领取结晶」按钮的位置（面板 216 → 236，见 {@link #READ_ONLY_PANEL_HEIGHT}）。
     * 「物品栏」标签仍在背包上方（见 {@link #READ_ONLY_INV_TITLE_Y}，236−95 = 141）。</p>
     */
    public static final int READ_ONLY_QES_ROW_TOP = 117;

    /** QES 行底部（不含）：117 + 21。分隔线画在 {@link #READ_ONLY_QES_ROW_TOP} 那一行。 */
    public static final int READ_ONLY_QES_ROW_BOTTOM = READ_ONLY_QES_ROW_TOP + 21;

    /**
     * QES 行的「量子纠缠奇点」槽位坐标 = (152, 121)。
     *
     * <p>{@code 152} 与兼容卡槽同列（{@code 152 + 16 = 168}，距右边框 8，与背包左边界 8 对称）；
     * {@code 121} 让槽位在行内居中：行 {@code 117..138} 的有效内容带是 {@code 118..137}，
     * 槽位高 16 → {@code 121} 上下各余 3px。</p>
     */
    public static final int READ_ONLY_QES_SLOT_LEFT = 152;
    public static final int READ_ONLY_QES_SLOT_TOP = 121;

    /**
     * 槽位顺序契约（契约 §7.1，极重要）：{@code index 0} = 卡槽、{@code 1..36} = 玩家背包。
     *
     * <p>为什么顺序不能反：{@link #quickMoveStack} 按「卡槽 → 背包」单向搬运，
     * 而点击包按<b>槽位下标</b>寻址。顺序一变，「把卡塞进卡槽」会变成「把卡塞回背包」。</p>
     */
    public static final int CARD_SLOT_INDEX = 0;
    public static final int INV_START = 1;
    public static final int INV_END = 37;
    /** 可升级页槽位总数 = 1 卡槽 + 27 主背包 + 9 快捷栏。 */
    public static final int SLOT_COUNT = INV_END;

    /**
     * QES 槽位下标 = <b>37</b>（只读页专属，排在全部 36 个背包槽之后）。
     *
     * <p>为什么是追加而不是插在卡槽旁边：index 0（卡）与 1..36（背包）是既有契约，
     * 插在中间会把玩家背包整体后移一位 —— 老按键包与 {@link #quickMoveStack} 都会错位。
     * 追加则让两者都保持不变，代价只是新槽的下标是 37 而不是 1。</p>
     */
    public static final int QES_SLOT_INDEX = INV_END;

    /** 只读页槽位总数 = 37 + 1（QES）。与 {@link #SLOT_COUNT}（可升级页 37）是<b>两个</b>数。 */
    public static final int READ_ONLY_SLOT_COUNT = SLOT_COUNT + 1;

    // ---- 旧数据槽（下标冻结：老屏幕还在按它们读值）----------------------------------------

    public static final int DATA_CONTACT = 0;
    public static final int DATA_EMA_RATE = 1;
    public static final int DATA_AE_PER_TICK = 2;
    public static final int DATA_MODE = 3;
    public static final int DATA_LEVEL_0 = 4;

    /**
     * 节点状态占用的槽数（2 槽 × 32 位 = 64 个节点）。
     *
     * <p><b>Phase 4：从 9 个槽（每槽 1 个节点）改成 2 个槽（位打包，每槽 32 个节点）</b>。
     * 对核心面板（只显示主干节点）足够；完整升级树走 {@code UpgradeTreeMenu}（2048 个）。</p>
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

    /** 旧数据槽总数（联系度 + EMA + AE/t + 模式 + 2 个位打包槽 = 6）。 */
    public static final int LEGACY_DATA_COUNT = DATA_LEVEL_0 + NODE_SLOTS;

    /** 读数块起始下标 = {@value #LEGACY_DATA_COUNT}（紧跟旧字段，中间不留洞）。 */
    public static final int DATA_STATUS = LEGACY_DATA_COUNT;

    /**
     * 数据槽总数 = 6 旧字段 + 29 读数 = <b>35</b>。
     *
     * <p><b>M2-005：19 → 13</b>（删面配置）。<b>Phase 4：13 → 6</b>（位打包）。
     * <b>读数块那一轮：6 → 14</b>（追加 {@link CoreStatus} 的 8 槽读数）。
     * <b>编织环那一轮：14 → 25</b>（同一块里再追加 10 个结构报告槽 + 1 个量子链接槽）。
     * <b>本轮：25 → 35</b>（再追加编织已投入/满进度目标/结晶返还百分比/待入库结晶高与低，
     * 旧下标全部不变）。</p>
     */
    public static final int DATA_COUNT = DATA_STATUS + CoreStatus.DATA_COUNT;

    /**
     * 面配置按钮的 id 基址 —— <b>M2-005 起已废弃，保留常量只为不破坏旧的按钮包 id 空间</b>。
     *
     * <p>{@link #clickMenuButton} 仍会用 {@code id >= SIDE_BUTTON_BASE} 做一次
     * 「明显越界」的兜底拦截 —— 老版本客户端若发来 100+ 的 id，直接拒绝即可。</p>
     */
    public static final int SIDE_BUTTON_BASE = 100;

    /**
     * 「领取结晶」按钮 id = <b>200</b>。
     *
     * <p><b>200 是显式挑的</b>：它既避开 {@code 0..节点数} 的升级槽位号（那一段是本菜单
     * {@link #clickMenuButton} 按「槽位号 → 节点」解析的区间，混进去会被当成买升级），
     * 也避开 {@code 100+} 的废弃面配置区间（{@link #SIDE_BUTTON_BASE} 起那一整段
     * 在 {@code id >= SIDE_BUTTON_BASE} 的兜底里被一律拒绝 —— 老客户端发来的
     * 100..199 仍然按「伪造包」处理）。</p>
     *
     * <p>所以本按钮的处理必须排在 {@code id >= SIDE_BUTTON_BASE} 那道拦截<b>之前</b>，
     * 详见 {@link #clickMenuButton}。把它做成常量而不是散落的字面量：屏幕侧
     * （{@code PowerCoreScreen}）发的是同一个 id，两处不同步的表现是「点了没反应」。</p>
     */
    public static final int CLAIM_CRYSTALS_BUTTON = 200;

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

    /** 共享读数块（服务端采样、客户端接收）。 */
    private final CoreStatusData status;

    /**
     * 只读标志（用户裁决 2026-11：「发电核心点开只能查看状态，在虚空升级终端里才能查看升级」）。
     *
     * <p><b>为什么由服务端写进 buffer 而不是客户端自己猜</b>：客户端没有 BE，无法区分
     * 「空手右键核心」得到的<b>状态页</b>和「虚空升级终端」开出的<b>可升级页</b> ——
     * 两者是同一个 {@code MenuType}。所以 readOnly 是服务端在开窗时写进附加数据的
     * 第二个字段，客户端按<b>同样顺序</b>读回（{@link #PowerCoreMenu(int, Inventory, FriendlyByteBuf)}）。</p>
     *
     * <p>它<b>不只是</b>界面开关：{@link #getCoreForPurchase()} 与 {@link #clickMenuButton(int)}
     * 在只读时一律拒绝，所以即使有人伪造购买包，状态页也不是升级入口。
     * 这一层是服务端权威（PLAN §7.1），不能只靠客户端不画按钮。</p>
     *
     * <p><b>本轮它同时决定几何</b>：只读 → 176×236 窄面板（含 QES 行与领取按钮位），可升级 → 176×260。
     * 见 {@link #getPanelHeight()}。</p>
     */
    private final boolean readOnly;

    /**
     * 客户端卡槽的占位 handler（仅客户端非 null，契约 §7.2）。
     *
     * <p>客户端没有真实 BE，但<b>槽位数量必须与服务端一致</b>：vanilla 的点击包按
     * {@code slots} 下标寻址，服务端 38、客户端 37 会让客户端发出下标 37 的包，
     * 服务端 {@code slots.get(37)} 直接 {@code IndexOutOfBoundsException}。</p>
     *
     * <p>这个占位对象<b>不参与任何业务逻辑</b>：真正的卡状态由 BE 通过 NBT 存档 +
     * 服务端的槽位同步包决定（{@code ClientboundContainerSetSlotPacket} 会把它替换成真实内容），
     * 我们从不读取它的值去做判断。</p>
     */
    @Nullable
    private final IItemHandler clientCardPlaceholder;

    /**
     * 客户端 QES 槽的占位 handler（仅「客户端 + 只读页」非 null）。
     *
     * <p>与 {@link #clientCardPlaceholder} 完全同构、同样只为了「槽位数量对齐」而存在。
     * 单独一个字段而不是复用卡槽占位：两者的 {@code mayPlace} 判据不同
     * （卡 vs 量子纠缠奇点），共用一个 handler 会让占位对象的 {@code isItemValid}
     * 说一句和 {@code mayPlace} 不一致的话 —— 而在客户端，那个返回值本来就不会被任何人读。</p>
     */
    @Nullable
    private final IItemHandler clientQesPlaceholder;

    // ---- 构造（readOnly 的传法见各构造的注释）-------------------------------------------

    /**
     * 服务端构造（{@code SimpleMenuProvider} 用）。
     *
     * <p><b>保留 3 参重载并默认 {@code readOnly = true}</b>：不传 flag 的调用方只可能是
     * 「开窗看状态」这条路径，给 {@code false} 会让所有忘记传参的地方悄悄变成可升级。
     * 虚空升级终端必须显式传 {@code false}，那是一次有意的、看得见的选择。</p>
     */
    public PowerCoreMenu(int containerId, Inventory playerInventory, PowerCoreBlockEntity core) {
        this(containerId, playerInventory, core.getBlockPos(), new CoreData(core), core, true);
    }

    /**
     * 服务端构造（显式 readOnly）。
     *
     * @param readOnly {@code true} = 只读状态页（空手右键发电核心，176×236）；
     *                 {@code false} = 可升级页（176×260 旧几何）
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
     * <h2>为什么这里传的是 {@link #LEGACY_DATA_COUNT} 而不是 {@link #DATA_COUNT}（开窗崩溃修复）</h2>
     * <p>公共构造对 {@code data} 的长度有一道闸门：{@code data.getCount() == LEGACY_DATA_COUNT}，
     * 因为<b>读数块是单独登记的</b>（{@code addDataSlots(this.status)}），注入的
     * {@code ContainerData} 只承担 6 个旧字段。</p>
     * <p>旧代码传的是 {@code DATA_COUNT}（当时 14），于是客户端一开窗就在构造里抛出
     * {@code IllegalStateException: PowerCoreMenu 旧数据槽数量 14 != 6} ——
     * 而且因为 {@code client == null} 只在客户端成立，<b>专属服务端/单测都发现不了</b>，
     * 表现是「右键核心直接崩客户端」。这里按闸门的实际含义传长度，
     * 读数块的 32 个槽由 {@code addDataSlots(this.status)} 另外登记（总长仍是
     * {@link #DATA_COUNT} = 38）。</p>
     */
    public PowerCoreMenu(int containerId, Inventory playerInventory, FriendlyByteBuf buf) {
        this(containerId, playerInventory, buf.readBlockPos(),
                new SimpleContainerData(LEGACY_DATA_COUNT),
                null,
                // 只读标志先读出来再交给私有构造：它必须和 writeBlockPos 顺序对齐（见上）。
                buf.readBoolean());
    }

    /**
     * 两条构造路径的<b>共同</b>实现（契约 §7.2 的关键保证）。
     *
     * <p>槽位在这里统一添加，而不是在两个公开构造里各写一遍 —— 后者正是
     * 「客户端漏加几个槽位」这类只在开窗时才崩、且本地跑不出来（无图形界面）的 bug 的温床。
     * 只要 {@code core == null} 判定正确，38 个槽位就是<b>同一个代码路径</b>产出的。</p>
     *
     * <p><b>几何按 readOnly 分支，但槽位数量不分叉</b>：只改 {@code x}/{@code y} 实参。</p>
     */
    private PowerCoreMenu(int containerId, Inventory playerInventory, BlockPos corePos,
                          ContainerData data, @Nullable PowerCoreBlockEntity core, boolean readOnly) {
        super(ModMenus.POWER_CORE.get(), containerId);
        this.corePos = corePos;
        this.core = core;
        this.data = data;
        this.readOnly = readOnly;
        this.status = new CoreStatusData();
        if (core != null) {
            // 服务端：本地核心面板的读数恒为 READY —— 能打开这个菜单就说明玩家右键到了
            // 一台真实存在的核心。输出模式（AE/FE/OFFLINE）由 CoreStatusData 独立判定，
            // 所以「插了兼容卡的独立核心」（不接 ME 网络）也能正确显示 FE 读数。
            this.status.bind(() -> CoreStatusData.sample(
                    this.core.isRemoved() ? null : this.core,
                    this.core.isRemoved()
                            ? CoreStatus.Connection.CORE_NOT_FOUND
                            : CoreStatus.Connection.READY));
        }

        // 几何取值：只读状态页一套、可升级页一套（数量不变，只是坐标不同）。
        final int cardX = readOnly ? READ_ONLY_CARD_SLOT_LEFT : CARD_SLOT_LEFT;
        final int cardY = readOnly ? READ_ONLY_CARD_SLOT_TOP : CARD_SLOT_TOP;
        final int invTop = readOnly ? READ_ONLY_INV_TOP : INV_TOP;
        final int hotbarTop = readOnly ? READ_ONLY_HOTBAR_TOP : HOTBAR_TOP;

        // ---- 槽位（index 0..36，契约 §7.1）---------------------------------------------------
        // 卡槽：服务端接 BE 的真实 handler；客户端接占位 handler（同上文 clientCardPlaceholder）。
        // mayPlace 与 PowerCoreBlockEntity 的 cardHandler.isItemValid 同源判据（都判 VOID_COMPAT_CARD），
        // 否则会出现「GUI 让放 / 漏斗不让放」或者反过来的分裂行为。
        this.clientCardPlaceholder = core == null ? new ItemStackHandler(1) : null;
        final IItemHandler cardHandler = core != null ? core.getCardHandler() : this.clientCardPlaceholder;
        this.addSlot(new SlotItemHandler(cardHandler, 0, cardX, cardY) {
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
                        INV_LEFT + col * SLOT_STEP, invTop + row * SLOT_STEP));
            }
        }
        // 玩家快捷栏 9 格（hotbar 在 Inventory 里是 0..8）。
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(playerInventory, col, INV_LEFT + col * SLOT_STEP, hotbarTop));
        }

        // ---- QES 槽（index 37，只读页专属，**追加在全部背包槽之后**）-------------------------
        // 为什么在最后：index 0（卡）与 1..36（背包）是既有契约，插在中间会让背包整体后移。
        // 为什么只读页才有：176×260 的可升级页是 M2 冻结布局，量子链接只在状态页呈现。
        if (readOnly) {
            this.clientQesPlaceholder = core == null ? new ItemStackHandler(1) : null;
            final IItemHandler qesHandler =
                    core != null ? core.getQuantumSingularityHandler() : this.clientQesPlaceholder;
            this.addSlot(new SlotItemHandler(qesHandler, 0,
                    READ_ONLY_QES_SLOT_LEFT, READ_ONLY_QES_SLOT_TOP) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    // 与 BE 的 isQuantumSingularity(ItemStack) 同源判据：只认 AE2 量子纠缠奇点。
                    //
                    // ⚠ 客户端也要给出<有效预测>：卡槽那边返回的是 `core != null`（客户端恒为 false），
                    // 那是因为「放不放得下」由服务端定；但 QES 槽的**身份判据**是纯 item 判断，
                    // 客户端能算、也必须算对 —— 恒 false 会让客户端把玩家的奇点拖拽判定成非法，
                    // 松手瞬间物品弹回、看起来像「这个槽不吃奇点」。所以这里两侧同一条判据。
                    return PowerCoreBlockEntity.isQuantumSingularity(stack);
                }

                @Override
                public int getMaxStackSize() {
                    return 1;   // 最多 1 个：这条链接只对应一对奇点
                }
            });
        } else {
            this.clientQesPlaceholder = null;
        }

        // ---- 客户端/服务端槽位数量一致性闸门（契约 §7.2 的第一道防线）-----------------------
        // 这是本次改动最容易崩的地方：vanilla 的点击包按 slots 下标寻址，两边数量不等
        // 就是 IndexOutOfBoundsException（而且只在开窗/点击时炸，静态检查看不出来）。
        // 上面的槽位是**同一个代码路径**产出的（两条构造都汇到这个私有构造），所以这里
        // 断言的是「代码写错了」而不是「分支漏加」：一旦有人删掉某段 addSlot，加载期立刻报错，
        // 而不是等到玩家点第 37 个格子。
        //
        // 两种几何的数量**不同**（只读 38 / 可升级 37），但每一种都必须与对端相等 ——
        // 对端走的是同一个私有构造 + 同一个 readOnly（服务端写进 buffer、客户端读回），
        // 所以「期望数量」由 readOnly 唯一决定。
        final int expectedSlots = readOnly ? READ_ONLY_SLOT_COUNT : SLOT_COUNT;
        if (this.slots.size() != expectedSlots) {
            throw new IllegalStateException("PowerCoreMenu slot count " + this.slots.size()
                    + " != " + expectedSlots + " (readOnly=" + readOnly
                    + "; client and server must agree, see UI_LAYOUT_CONTRACT §7.2)");
        }

        // ---- 数据槽：旧字段（长度 LEGACY_DATA_COUNT）+ 读数块 ---------------------------------
        if (data.getCount() != LEGACY_DATA_COUNT) {
            throw new IllegalStateException("PowerCoreMenu 旧数据槽数量 " + data.getCount()
                    + " != " + LEGACY_DATA_COUNT + "（客户端与服务端必须同长）");
        }
        for (int i = 0; i < LEGACY_DATA_COUNT; i++) {
            final int index = i;
            this.addDataSlot(new DataSlot() {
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
        // 读数块追加在末尾：NeoForge 的 32 位数据槽包按 VAR_INT 下发，
        // FE 存量/容量不再被 short 截断（见 CoreStatus 类注释）。
        this.addDataSlots(this.status);
    }

    // ---- 广播钩子（读数采样）--------------------------------------------------------------

    /** 初始全量下发前先采样一次，避免客户端先看到一帧全 0（SYNCING）。 */
    @Override
    public void sendAllDataToRemote() {
        this.status.refresh();
        super.sendAllDataToRemote();
    }

    /**
     * 每 tick 增量同步前采样一次。
     *
     * <p>只采样一次而不是在 {@code ContainerData#get} 里现算：原版
     * {@code broadcastChanges} 会为每个数据槽各自调一次 {@code get()}，
     * 在 {@code get()} 里读 BE 等于每 tick 读 14 次。采样一次、读 14 次数组，
     * 是同一份数据的两种代价。</p>
     */
    @Override
    public void broadcastChanges() {
        this.status.refresh();
        super.broadcastChanges();
    }

    public BlockPos getCorePos() {
        return corePos;
    }

    /**
     * 本菜单是否为<b>只读状态页</b>（用户裁决：「发电核心点开只能查看状态」）。
     *
     * <p>屏幕层据此跳过全部升级控件的创建与点击处理，并选用 176×236 的几何；
     * 服务端的 {@link #getCoreForPurchase()} / {@link #clickMenuButton} 也据此拒绝购买请求。</p>
     */
    public boolean isReadOnly() {
        return readOnly;
    }

    // ---- 几何 getter（屏幕按实例取值，不要再用静态常量猜分支）-----------------------------

    /**
     * 本菜单实例的面板高度：只读状态页 {@value #READ_ONLY_PANEL_HEIGHT}（236），
     * 可升级页 {@value #PANEL_HEIGHT}（260）。
     *
     * <p><b>屏幕应当用它做 {@code imageHeight}</b>，而不要再用静态常量 {@code PANEL_HEIGHT}
     * （那个是「可升级页」的冻结值）。背包/快捷栏/标签的纵坐标已经由
     * {@link #getInventoryTop()} 等方法给出，屏幕不需要自己减 84/26/95。</p>
     */
    public int getPanelHeight() {
        return readOnly ? READ_ONLY_PANEL_HEIGHT : PANEL_HEIGHT;
    }

    /** 本菜单实例的面板宽度（两种几何都是 176；保留方法是为了屏幕侧对称取值）。 */
    public int getPanelWidth() {
        return PANEL_WIDTH;
    }

    /**
     * 本菜单实例的槽位总数：只读 {@value #READ_ONLY_SLOT_COUNT}（38），
     * 可升级 {@value #SLOT_COUNT}（37）。
     *
     * <p>给屏幕与测试一个<b>按实例</b>取的数：直接读静态 {@link #SLOT_COUNT} 会以为只读页
     * 也是 37，于是「背包之后还有一个格子」这件事在绘制与点击判定里都会被漏掉。</p>
     */
    public int getSlotCount() {
        return this.slots.size();
    }

    /** 卡槽<b>槽位对象</b>的 x：只读 152，可升级 175。 */
    public int getCardSlotX() {
        return this.slots.get(CARD_SLOT_INDEX).x;
    }

    /** 卡槽<b>槽位对象</b>的 y：只读 5，可升级 6。 */
    public int getCardSlotY() {
        return this.slots.get(CARD_SLOT_INDEX).y;
    }

    /**
     * QES 槽<b>槽位对象</b>的 x（只读 152）；可升级页没有这个槽，返回 {@code -1}。
     *
     * <p>返回 -1 而不是 0：0 是一个合法坐标（面板左边缘），调用方无法区分
     * 「这个槽在 x=0」与「没有这个槽」。屏幕据此决定画不画那一行。</p>
     */
    public int getQuantumSlotX() {
        return readOnly ? this.slots.get(QES_SLOT_INDEX).x : -1;
    }

    /** QES 槽<b>槽位对象</b>的 y（只读 121）；可升级页返回 {@code -1}。 */
    public int getQuantumSlotY() {
        return readOnly ? this.slots.get(QES_SLOT_INDEX).y : -1;
    }

    /** 主背包首行纵坐标：{@code height - 84}（只读 152，可升级 176）。 */
    public int getInventoryTop() {
        return readOnly ? READ_ONLY_INV_TOP : INV_TOP;
    }

    /** 快捷栏纵坐标：{@code height - 26}（只读 210，可升级 234）。 */
    public int getHotbarTop() {
        return readOnly ? READ_ONLY_HOTBAR_TOP : HOTBAR_TOP;
    }

    /** 「Inventory」标签纵坐标：{@code height - 95}（只读 141，可升级 165）。 */
    public int getInventoryLabelY() {
        return readOnly ? READ_ONLY_INV_TITLE_Y : INV_TITLE_Y;
    }

    /** 背包左边界（两种几何都是 8）。 */
    public int getInventoryLeft() {
        return INV_LEFT;
    }

    /** 槽位横向步长（两种几何都是 18）。 */
    public int getSlotStep() {
        return SLOT_STEP;
    }

    public int getData(int index) {
        if (index < 0 || index >= DATA_COUNT) {
            return 0;
        }
        // 读数块走自己的数组（与服务端采样/客户端网络包共用同一块），旧字段走注入的 ContainerData。
        return index >= DATA_STATUS ? this.status.get(index - DATA_STATUS) : data.get(index);
    }

    /**
     * 共享读数块（终端的「核心状态」页与核心面板的状态页都用它渲染）。
     *
     * <p>与旧字段的关系：旧字段（联系度/AE/t/模式/节点位）<b>仍然有效且继续同步</b>，
     * 本方法是给新屏幕用的、语义更完整的版本 —— 它把「连接状态、FE 存量与容量、
     * 每秒换算」都带上了。两套读者并存是刻意的过渡形态（见类注释「数据槽布局」）。</p>
     */
    public CoreStatus getCoreStatus() {
        return this.status.snapshot();
    }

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
        // ---- 前置判定顺序（本段最易写错的地方，顺序是语义的一部分）------------------------
        //
        // 1) 客户端实例 / 没有核心：直接拒。clickMenuButton 只在服务端被调，
        //    走到这里的客户端实例一定是伪造路径，且 this.core 为 null 时下面全都读不了。
        if (player == null || this.core == null) {
            return false;
        }
        // 2) 客户端实例一律拒：本方法的权威面只在服务端。
        if (player.level().isClientSide()) {
            return false;
        }
        // 3) 只读状态页：**只有**「领取结晶」一个按钮，其余 id 全是伪造包。
        //    领取按钮就画在只读状态页上（用户裁决：状态页只能看，但能把已产出的结晶取走），
        //    所以它必须在这里处理，而不能落到下面「只读页一律拒」那条里（那样按钮永远没反应）。
        //
        //    反过来，可升级页（readOnly=false）**不**接受领取包：
        //    领取入口只存在于状态页，可升级页收到 200 只可能是客户端伪造或版本错配。
        if (readOnly) {
            return id == CLAIM_CRYSTALS_BUTTON && claimCrystals(player);
        }
        // 4) 以下保持既有逻辑完全不变（顺序也不动）：负数无效 → 100+ 废弃区间 →
        //    越界 → 绑定失效 → 按槽位号买升级。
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
        if (id >= serverNodes.size()) {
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
     * 「领取结晶」：把核心攒下的待入库结晶按实际能装下的量搬进玩家背包。
     *
     * <p><b>为什么按「实际入包量」扣，而不是按「打算领的量」扣</b>：反过来的话，
     * 部分入包会把余量吞掉 —— 例如 pending 100、背包只塞得下 30，先扣 100 再塞 30，
     * 那 70 个既不在核心里也不在背包里，玩家凭空损失。按 {@code inserted} 扣则无论
     * 背包多满，账都平：没塞进去的部分留在 pending，玩家清一格再点一次即可。</p>
     *
     * <p><b>只放背包，绝不掉落</b>：掉落物是不受 {@link #stillValid} 保护的实体，
     * 核心被拆 / 玩家退出时它们会留在世界里被任何人捡走。塞不进就什么都不发生，
     * 让玩家自己腾出空间 —— 这是「宁可少发，不可多发/错发」的那一侧。</p>
     *
     * @return {@code true} = 至少有一个结晶真的进了背包且已从 pending 扣掉
     */
    private boolean claimCrystals(Player player) {
        if (this.core == null) {
            return false; // 客户端实例（上层已挡过一次，这里再挡是防将来有人直接调它）
        }
        // 真实服务端玩家：client 判定已在上层挡过，这里补上「确实是 ServerPlayer」
        // （有些测试/工具会塞进假实现），观战者与死者不许领（他们的背包语义与活玩家不同）。
        if (!(player instanceof ServerPlayer)) {
            return false;
        }
        if (player.isSpectator() || !player.isAlive()) {
            return false;
        }
        // 当前容器就是这个菜单：防「开着别的界面却发这个按钮包」——
        // 按钮包只带 containerId，服务端若不对账，玩家可以边开箱子边发核心的按钮。
        if (player.containerMenu != this) {
            return false;
        }
        if (!stillValid(player)) {
            return false; // 距离/维度/方块已失效
        }
        if (this.core.isRemoved() || !this.core.getBlockPos().equals(this.corePos)) {
            return false; // BE 已被移除/移动：绑定已经失效
        }
        int want = CrystalReturn.claimAmount(this.core.pendingCrystals(),
                new ItemStack(ModItems.VOID_CORE.get()).getMaxStackSize());
        if (want <= 0) {
            return false; // 没得领（pending 为 0 或坏值）：不扣也不报错，按钮本来就该是灰的
        }
        // 用 ItemHandlerHelper.insertItemStacked 而不是 Inventory#add：
        // 创造模式玩家的背包是「特殊」的 —— Inventory#add 在塞不下时会走创造分支，
        // 把余量直接丢掉并返回 true，于是 attempt 被清空、inserted 被算成「全进去了」，
        // 而玩家背包里其实一个都没有 → pending 被扣掉、结晶凭空消失。
        // insertItemStacked 只做「合并到已有同类栈 + 填空格」这两件老实事，
        // 返回值是**没塞进去的余量**，所以「想给的 - 余量 = 真进包的」才是可信的数。
        // （两个类都按 javap 核对过签名：insertItemStacked(IItemHandler, ItemStack, boolean) 返回 ItemStack）
        ItemStack attempt = new ItemStack(ModItems.VOID_CORE.get(), want);
        ItemStack leftover = ItemHandlerHelper.insertItemStacked(
                new PlayerMainInvWrapper(player.getInventory()),
                attempt,
                false);
        int inserted = want - leftover.getCount();
        if (inserted <= 0) {
            return false; // 满背包不扣：结晶仍在核心，玩家清出格子再点一次
        }
        this.core.consumePendingCrystals(inserted);
        return true;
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
            // 跨维度：沿用既有行为（不按距离判定）；旧 link.crossDimension 已退役，
            // 跨维度门禁未接线，见 docs/design/SERVER_CONFIG_MIGRATION_2026-12-19.md。
            return true;
        }
        double maxDistance = VoidCoreConfig.currentParams().linkMaxDistance;
        if (maxDistance <= 0.0D) {
            return true;
        }
        return player.distanceToSqr(Vec3.atCenterOf(corePos)) <= maxDistance * maxDistance;
    }

    /**
     * Shift+点击搬运（契约 §7.4）。
     *
     * <p>本菜单最多有两个容器槽（卡槽 + 只读页的 QES 槽），规则很短：</p>
     * <ul>
     *   <li><b>从卡槽 / QES 槽移出</b> → 找背包空位（{@code reverseDirection=true}，先填快捷栏，与 vanilla 一致）</li>
     *   <li><b>从背包移入</b> → 量子纠缠奇点进 QES 槽、{@code VOID_COMPAT_CARD} 进卡槽；
     *       两者都不是则原样退回 {@link ItemStack#EMPTY}（返回值代表"一个都没搬动"）</li>
     * </ul>
     *
     * <p><b>为什么非卡非奇点物品必须返回 EMPTY 而不是把它丢进某个槽</b>：本菜单没有别的容器槽，
     * 「搬不动」的语义就是返回空栈。返回原栈会让 vanilla 认为搬运成功，玩家的物品可能被
     * 静默复制或丢失。</p>
     *
     * <p><b>QES 只读页才有</b>：可升级页没有 index 37，所以 {@code readOnly} 守卫同时挡住
     * 「奇点被搬进一个不存在的槽」和「从不存在槽位取下标」。卡槽的行为<b>一个字都没改</b> ——
     * 已装好的奇点在 allowQuickMove 之外也不会被搬去卡槽（{@code is} 判据互斥）。</p>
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
        } else if (index == QES_SLOT_INDEX) {
            // QES 槽 → 玩家背包。同卡槽：反向找空位（先填快捷栏，与 vanilla 一致）。
            changed = this.moveItemStackTo(inSlot, INV_START, INV_END, true);
        } else {
            // 玩家背包 → 两个容器槽之一。判据顺序很重要：先判奇点，再判兼容卡。
            //
            // 为什么要区分而不是「先试卡槽再试奇点槽」：两个槽都只收一种物品，
            // 而 moveItemStackTo 的成功与否依赖 mayPlace。先试卡槽会让奇点被卡槽
            // 拒掉（返回未搬运），再试奇点槽才成功 —— 行为对，但多一次无意义扫描；
            // 更重要的是「两个槽都不收 → 返回 EMPTY」这条语义只能靠显式判据表达，
            // 靠两次试探会让代码读起来像「碰巧搬进去了」。
            if (readOnly && PowerCoreBlockEntity.isQuantumSingularity(inSlot)) {
                changed = this.moveItemStackTo(inSlot, QES_SLOT_INDEX, QES_SLOT_INDEX + 1, false);
            } else if (inSlot.is(ModItems.VOID_COMPAT_CARD.get())) {
                changed = this.moveItemStackTo(inSlot, CARD_SLOT_INDEX, CARD_SLOT_INDEX + 1, false);
            } else {
                // 既不是奇点也不是兼容卡：本菜单没有别的容器槽，搬不动就返回空栈。
                // 返回原栈会让 vanilla 认为搬运成功，玩家的物品可能被静默复制或丢失。
                return ItemStack.EMPTY;
            }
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
        int packed = this.data.get(DATA_LEVEL_0 + BitPacking.slotOf(nodeIndex));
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
            return LEGACY_DATA_COUNT;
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
