package dev.voidcore.client;

import dev.voidcore.VoidCore;
import dev.voidcore.compat.mekanism.MekanismCompat;
import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeCost;
import dev.voidcore.logic.NodeIds;
import dev.voidcore.upgrade.client.ClientTreeState;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.voidcore.menu.CoreStatus;
import dev.voidcore.menu.PowerCoreMenu;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;

/**
 * 发电核心 GUI 的绘制（PLAN §7.5；几何与配色按 {@code docs/design/UI_LAYOUT_CONTRACT.md} 对齐 AE2 源码）。
 *
 * <p>约束：只用原版 {@link GuiGraphics}（{@code fill}/{@code drawString}），不引入任何 GUI 库，
 * 也不新增贴图（PLAN §4.2 零 PNG）。布局全部是常量 + 相对 {@code leftPos/topPos} 的偏移，
 * 换分辨率/窗口尺寸也不会错位。</p>
 *
 * <p><b>M2-002-B 面板重制</b>：契约 §2 把几何全部冻结成 AE 的规则 —— 面板 176×260、
 * 玩家背包用 {@code bottom} 锚定（距底边量，面板高度一变背包自动贴底）、卡槽挂在面板
 * <b>右外侧</b>（AE {@code common.json} 的 {@code "upgrades": { "right": 2, "top": 0 }}）。</p>
 *
 * <p><b>配色唯一来源</b>：本类**零颜色字面量**，所有染色走 {@link VoidPalette}。旧版自己攒了
 * 13 个颜色常量（{@code PANEL_BG}/{@code PANEL_BORDER}/{@code BAR_BG}/{@code ROW_BG}/
 * 三态绿橙/文字色/{@code COLOR_DARK}…），其中 {@code PANEL_BORDER=0xFF8B8B8B} 与 07 规范的
 * {@code #413F54} 不符、并且完全没有「高光 + 底部 2px 阴影」，所以整块换掉而不是逐个调色。</p>
 *
 * <p><b>槽位共用同一套绘制</b>：卡槽 + 36 个玩家背包格共 37 个槽位，底板一律
 * {@link VoidPalette#drawSlot}（07:236-241 逐像素验证过的配方）。各画各的 fill 会立刻出现
 * 「列与列之间高光断一像素」这类只能靠肉眼比对的偏差。</p>
 *
 * <p>升级按钮**只发 vanilla 的按钮包**：{@code minecraft.gameMode.handleInventoryButtonClick(
 * menu.containerId, nodeIndex)} → 服务端 {@link PowerCoreMenu#clickMenuButton}。这样不需要
 * 自定义网络包，也不需要服务端注册任何额外 handler（PLAN §7.5 / §9 红线 1）。</p>
 *
 * <p><b>渲染的节点列表不是 {@code UpgradeTree.all()} 的前 N 个</b>：只列「当前可升级」的节点
 * （{@link UpgradeTree#isLocked} 为 {@code false} 的那些）。原因：M2 的 {@code ae_extract} 是
 * 追加在节点表**末尾**的可升级节点（下标 5），早先写死的「前 3 行」会让它永远点不到 ——
 * 功能不可达。锁定节点（{@code idle} / {@code module}）反过来必须**过滤掉**，否则玩家点了
 * 只会收到 {@code voidcore.msg.upgrade.locked}。</p>
 *
 * <p>关键约束：按钮 id 与等级数据下标**仍然是真实节点下标**
 * （{@link UpgradeTree#indexOf(String)}），因为服务端
 * {@link PowerCoreMenu#clickMenuButton} 按该下标委托 {@code tryUpgrade}，
 * 而 {@code ContainerData} 的等级槽也按真实下标排布（{@code DATA_LEVEL_0 + index}）。
 * 渲染行号 i 与真实下标 index 是两套编号，不能混用。</p>
 */
public class PowerCoreScreen extends AbstractContainerScreen<PowerCoreMenu> {

    /**
     * 面板宽度 = 176。
     *
     * <p>{@code 07:220-227}：{@code 9 列 × 18 步进 - 2 + 2×8 边距 = 160 + 16 = 176}。
     * 这个数不是"看着差不多"，它是原版容器宽度的推导结果（9 个 16px 图标 + 8 条 2px 间隙
     * = 160，两端各留 8px 边距）。<b>不可改</b>。</p>
     */
    private static final int IMAGE_W = PowerCoreMenu.PANEL_WIDTH;

    /**
     * 面板高度 = 260。
     *
     * <p>契约 §1.4：AE 自己的面板高度<b>不是固定的</b> —— {@code screens/*.json} 的 {@code srcRect}
     * 实测跨度 168（me_chest）/ 178（inscriber）/ 199 / 201（drive）/ 207（interface）/
     * 215（pattern_provider）/ 253（cell_workbench 等）。<b>面板高度由内容决定，背包永远
     * bottom 锚定</b>，所以按自己的内容取高不是偏离 AE，正是 AE 的做法。</p>
     *
     * <p>本项目的 top 区比 AE 机器多出「7 行升级列表 + 六面按钮」，AE 没有对应物；
     * 底部三段则严格照 AE 的 {@code bottom} 规则（见 {@link PowerCoreMenu#INV_TOP} 等）。</p>
     */
    private static final int IMAGE_H = PowerCoreMenu.PANEL_HEIGHT;

    // ---- 底部三段（AE 规则：距底边量，见 PowerCoreMenu 的 bottom 锚定注释）------------------
    //
    // 这里**不重复定义**数值，直接从 PowerCoreMenu 取：槽位落位在菜单里，绘制必须在屏幕上
    // 与它逐像素对齐 —— 两个类各存一份 176/234/165 是最容易"改了一边忘了另一边"的地方。
    // PowerCoreMenu.INV_TOP/HOTBAR_TOP/INV_TITLE_Y 三者都是 imageHeight - 84/-26/-95 算出来的。
    private static final int INV_LEFT = PowerCoreMenu.INV_LEFT;
    private static final int SLOT_STEP = PowerCoreMenu.SLOT_STEP;
    private static final int INV_TOP = PowerCoreMenu.INV_TOP;
    private static final int HOTBAR_TOP = PowerCoreMenu.HOTBAR_TOP;
    private static final int INV_TITLE_Y = PowerCoreMenu.INV_TITLE_Y;
    /** 玩家背包 3 行 × 9 列。 */
    private static final int INV_ROWS = 3;
    private static final int INV_COLS = 9;

    /** 卡槽底板左上角 = 面板宽 - 2 = 174（AE 的 {@code right:2}）。 */
    private static final int CARD_PANEL_LEFT = PowerCoreMenu.PANEL_WIDTH - 2;
    private static final int CARD_PANEL_TOP = 0;

    // ---- 核心状态页的几何 ------------------------------------------------------------------
    //
    // 这一组**只**给 menu.isReadOnly() 的分支用。上面那一整套 176×260 的常量（BAR_*/ROW_*/
    // INV_TOP/HOTBAR_TOP/INV_TITLE_Y/CARD_PANEL_*）都是按 260 的底边算出来的，状态页照抄
    // 任何一个都会画到面板外或画到背包上。状态页的槽位坐标不在这里重复定义，一律问
    // PowerCoreMenu 实例要（getCardSlotX/getInventoryTop/getHotbarTop/getInventoryLabelY），
    // 这样"画的格"与"点得中的格"永远同源。
    /** 标题基线 (8, 9)：与卡槽槽位对象（152, 5..21）同一条带。 */
    private static final int RO_TITLE_X = 8;
    private static final int RO_TITLE_Y = 9;
    /** 标题与卡槽之间至少留 4px，否则截断后的文字会贴上卡槽高光行。 */
    private static final int RO_TITLE_GAP = 4;
    /** 读数面板对齐标题和背包的左边距。 */
    private static final int RO_PANEL_X = 8;
    private static final int RO_PANEL_Y = 22;
    /** 读数面板宽度 = 176 - 2×8 = 160（左右各 8px 边距，与背包同源）。 */
    private static final int RO_PANEL_W = IMAGE_W - 16;

    // ---- 量子纠缠奇点行 -------------------------------------------------------------------

    private static final int RO_QES_ROW_TOP = PowerCoreMenu.READ_ONLY_QES_ROW_TOP;
    private static final int RO_QES_LABEL_X = 8;
    private static final int RO_QES_LABEL_Y = RO_QES_ROW_TOP + 3;
    private static final int RO_QES_STATE_Y = RO_QES_LABEL_Y + 10;
    private static final int CLAIM_GAP = 4;
    /**
     * 状态文字右边界 = 148。
     *
     * <p>槽位左沿是 152，留 4px 间隙 —— 与「标题只画到卡槽左沿 - 4」同一条规则
     * （{@link #RO_TITLE_GAP}）。所以可用宽度 = 148 - 8 = 140，中文状态最长
     * 「已在同一 ME 网络」约 88px，英文 "Same ME network" 约 90px，都放得下；
     * 真放不下时按像素截断，整行悬停可看全文。</p>
     */
    private static final int RO_QES_STATE_RIGHT = 148;

    /**
     * QES 行的标签本地化键 = <b>AE2 的物品名字键</b>。
     *
     * <p>不自己起一个 {@code gui.voidcore.quantum.label}：那个键的文案只能是
     * 「量子纠缠奇点」的另一种写法，而 AE2 已经把八个语言都翻好了。用它的键让
     * 「槽位标签」与「手里那个物品的名字」<b>永远同一个字符串</b>，
     * 连 AE2 更新译名时也跟着更新。见 {@link #renderQuantumRowLabels}。</p>
     */
    private static final String QUANTUM_LABEL_KEY = "item.ae2.quantum_entangled_singularity";

    // ---- 内容区（我们自己的，y 0..160，契约 §2）--------------------------------------------
    /**
     * 联系度竖条：外框 (10,20)–(26,130)。纯 fill，不需要贴图。
     *
     * <p>M2-002-B：{@code BAR_H} 由 100 提到 <b>110</b>（契约 §2），底边 130 与升级列表
     * 最后一行的文字底边 138 只差 8px，但两者 x 不重叠（条在 10..26、文字从 34 起），
     * 所以不需要为它让路。旧的 100 是 M1 没有背包时的取值，没有对照 AE 的任何数字。</p>
     */
    private static final int BAR_X = 10;
    private static final int BAR_Y = 20;
    private static final int BAR_W = 16;
    private static final int BAR_H = 110;
    /** 竖条右侧的刻度线（每 25% 一根），从条右沿 +1 起画 4px。 */
    private static final int TICK_LEN = 4;
    private static final int TICK_COUNT = 4;

    /** 状态行 / 升级列表的左边距（竖条右侧）。 */
    private static final int COL_X = 34;
    /**
     * 内容区右边界 = 面板宽 - 8 = 168。
     *
     * <p>契约 §2 没有冻结这个值（它只在旧实现里出现过），但分隔线需要一个右端点，
     * 而 8px 正是 07 的左右边距（{@code 176 = 160 + 2×8}），所以沿用「面板内缩 8」。
     * 升级按钮右沿 166 也在它之内。</p>
     */
    private static final int CONTENT_RIGHT = IMAGE_W - 8;

    /**
     * 状态 3 行：y 20 / 32 / 44（行距 12，8px 字高 → 每行底边 28 / 40 / 52）。
     *
     * <p>M2-002-B：{@code STATUS_Y} 由 22 提到 <b>20</b>（契约 §2）。旧值 22 是为了给上边框
     * (y=0..1) 留 20px 呼吸，但那让第三行底边变成 54、把分隔线也推下去；契约冻结成 20/12/12，
     * 第三行底边正好 52，与 {@link #SEPARATOR_Y} 相接。</p>
     */
    private static final int STATUS_Y = 20;
    private static final int STATUS_STEP = 12;

    /**
     * 一秒钟多少 tick —— 把「个/tick」换算成「个/s」。
     *
     * <p><b>为什么需要这个常量</b>（2026-11-29 实机发现的显示 bug）：
     * {@code PowerCoreMenu.DATA_EMA_RATE} 与带宽在服务端一律是<b>个/tick</b>，
     * 而 lang 文案 {@code gui.voidcore.rate} / {@code gui.voidcore.bandwidth} 写的是 {@code /s}。
     * 原实现把个/tick 直接塞进 {@code /s} 的占位符，显示值比真实值<b>小 20 倍</b>：
     * 实测漏斗 2.5 个/s，界面显示 "0.100 /s"，看起来像投料完全卡死，
     * 玩家（和排查的我）都会误判成「漏斗没把东西送进去」。</p>
     *
     * <p>不要用 {@code Level#TICK_RATE} 之类的常量替换成 20 的硬编码判断 ——
     * Minecraft 的 tick 速率固定 20/s，没有可配置的变体；写成常量是为了让上面那段
     * 「为什么乘 20」的解释有个落脚点，而不是埋一个裸字面量在格式化表达式里。</p>
     */
    private static final double TICKS_PER_SECOND = 20.0D;

    /**
     * 状态区与升级区之间的分隔线 y = 52。
     *
     * <p>旧实现是推算值 {@code STATUS_Y + STATUS_STEP*3 - 2}：{@code 22+36-2 = 56}。
     * 契约 §2 把它<b>冻结成常量 52</b>，理由是第三行文字底边 = {@code 44+8 = 52}，
     * 分隔线应当正好压在文字下沿，而不是再空 2px。这里照契约用常量，
     * 顺手把旧推算式记在上面，避免以后有人"修正"回 56。</p>
     */
    private static final int SEPARATOR_Y = 52;

    /**
     * 升级行几何（契约 §2 冻结值）。
     *
     * <p><b>纵向核算（7 行）</b>：行首 {@code ROW_Y=58}，行距 {@code ROW_STEP=12}，
     * 行首依次 58 / 70 / 82 / 94 / 106 / 118 / <b>130</b>。
     * 按钮y = {@code rowY - 1}、高 {@code BTN_H=12} → 末行按钮占 {@code [129,141)}，
     * 与契约 §2 的「末行按钮 [129,141)」逐像素一致。</p>
     *
     * <p><b>为什么行距能从 12 沿用而不再压</b>：M2-001-C2 时 {@code BTN_H=16 > ROW_STEP=12}，
     * 相邻行按钮纵向重叠 4px（旧注释里的「已知取舍」）。契约 §2 把 {@code BTN_H} 定成
     * <b>12</b>，正好等于行距 —— 第 i 行按钮 {@code [rowY-1, rowY+11)}、第 i+1 行
     * {@code [rowY+11, rowY+23)}，只是<b>首尾相接、不再重叠</b>。所以那个取舍已经消失，
     * 这里记下来防止有人按旧注释去找那个"重叠 bug"。</p>
     *
     * <p><b>M2-005</b>：面配置按钮带已删除（面语义固定），升级列表下方直接接联系度文字。</p>
     */
    private static final int ROW_Y = 58;
    private static final int ROW_STEP = 12;
    private static final int BTN_H = 12;
    /** 行内 Lv 文字的右对齐基线（升级按钮在 110 起，Lv 止于 104 不会压到按钮）。 */
    private static final int LV_RIGHT = 104;
    /** 名称与 Lv 之间的最小间隔（px）：至少留 2 px，否则两个词会视觉上粘在一起。 */
    private static final int NAME_LV_GAP = 2;
    /** 截断省略号（原版字体里 "..." 宽 6 px，用它算可用宽度）。 */
    private static final String ELLIPSIS = "...";
    private static final int ELLIPSIS_WIDTH = 6;

    /**
     * 几何上最多容纳的可见行数：{@code ROW_Y + (MAX_ROWS-1)*ROW_STEP + BTN_H - 2 <= CONTACT_LABEL_Y - 1}
     * → {@code 58 + 72 + 12 - 2 = 140 <= 147} → 7 行放得下；第 8 行会到 {@code 58+84+10 = 152}，
     * 压进面按钮带 148..160。
     *
     * <p>可升级节点数是 7（装 Mekanism）/ 5（未装，两个化学品节点都被过滤）。
     * 行数由「非锁定节点数」动态决定，此值只是防未来节点继续增加时画到面板外的上限；
     * 真被截断时 {@code init()} 里的 {@code LOGGER.warn} 会留痕，不会静默丢节点。</p>
     */
    private static final int MAX_ROWS = 7;

    /** 成本摘要的起始 X（相对 leftPos）。留在 Lv 右侧、卡槽底板左侧。 */
    private static final int COST_X = LV_RIGHT + 6;

    /** 成本摘要最多画几个「物品 × 数量」组，超出显示 +N。 */
    private static final int COST_MAX_SHOWN = 2;

    /** 升级按钮：右侧固定几何（契约 §2 未冻结，沿用旧值：110 起、56 宽、右沿 166）。 */
    private static final int BTN_X = 110;
    private static final int BTN_W = 56;

    /**
     * 联系度百分比文字的 y = 150。
     *
     * <p>勾稽：8px 高的文字压在与面按钮（148..160）同一条带上，{@code 150..158} 上下各留 2px；
     * 左侧文字最坏 76px（止于 84），面按钮从 90 起，横向不撞。</p>
     *
     * <p>历史（不要删）：M1 时它是 {@code BAR_Y + BAR_H + 6 = 126}（竖条正下方）；
     * M2-001-C2 升级区涨到 7 行后，x≥34 的区域被占满，而这段文字从 x=8 起、宽约 56px，
     * 会横向伸进升级列撞上节点名，所以下移到全部升级行之下；M2-001-C2 第 4 层先落到 150，
     * 契约 §2 确认 150 为冻结值。</p>
     */
    private static final int CONTACT_LABEL_Y = 150;
    /** 联系度文字的左边距（竖条左侧对齐面板 8px 边距）。 */
    private static final int CONTACT_LABEL_X = 8;

    /**
     * 当前渲染的节点（{@code init()} 里按 {@link UpgradeTree#isLocked} 过滤后重建）。
     *
     * <p>这个列表的下标是**行号**，不是节点下标：取等级/发按钮包时必须再走
     * {@link UpgradeTree#indexOf(String)}。</p>
     */
    private List<Upgrade> visibleNodes = List.of();

    /**
     * 上次构建 {@link #visibleNodes} 时观察到的 {@link ClientTreeState#changeVersion()}。
     *
     * <p><b>为什么需要它</b>（用户裁决 §5）：{@code /reload} 后服务端发布新快照，
     * 客户端会收到更大的 generation。若界面不做检测，它会继续渲染手里那份旧 
     * {@code Upgrade} 列表 —— 玩家看到的是已经不存在的节点。
     * 每帧比一次 {@code int} 即可发现变化并重建，成本可忽略。</p>
     */
    private int observedChangeVersion = -1;
    /** {@code init()} 里按 {@link #visibleNodes} 的行数重建；每帧刷新标签与可用状态。 */
    private Button[] upgradeButtons = new Button[0];

    /**
     * 共享读数面板（只读状态页用；可升级页不走它）。
     *
     * <p><b>必须是字段而不是 renderBg 里的局部变量</b>：{@link CoreStatusPanel#draw} 只在绘制时
     * <b>记录</b>命中矩形，而 tooltip 要等到 {@code render} 的最后才画（浮层）。命中区存在
     * 这个实例里，所以 draw 与 renderTooltips <b>必须</b>调在同一个对象上，且
     * {@code renderBg} 先于 {@code renderTooltips} —— 前者是后者的前提。</p>
     *
     * <p>可升级页不构造它（{@code null}）：那边有升级列表与按钮，读数走旧的
     * {@code DATA_*} 三行显示，不叠加第二套读数。</p>
     */
    private CoreStatusPanel statusPanel;
    private Button claimButton;

    public PowerCoreScreen(PowerCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        // 两种几何由菜单实例决定，直接用于 leftPos 和 topPos 的居中计算。
        // 必须在构造里取值 —— leftPos/topPos 是拿 imageWidth/imageHeight 居中的，
        // 晚一步（比如等 init 或每帧现算）就会先画出一帧高度 260 错位的背景。
        // 可升级页仍走 IMAGE_W/IMAGE_H 两个冻结常量，保证旧布局一个像素都不动。
        this.imageWidth = menu.isReadOnly() ? menu.getPanelWidth() : IMAGE_W;
        this.imageHeight = menu.isReadOnly() ? menu.getPanelHeight() : IMAGE_H;
    }

    // ---- 控件 -----------------------------------------------------------------------------

    /**
     * 建升级按钮：{@code id} = **真实节点下标**，点击只发 vanilla 按钮包
     * （{@link net.minecraft.client.multiplayer.MultiPlayerGameMode#handleInventoryButtonClick}）。
     *
     * <p>按钮 y 取 {@code rowY - 1}（与契约 §2 的「末行按钮 [129,141)」对账：
     * 末行 rowY=130 → 按钮 129..141）。</p>
     */
    @Override
    protected void init() {
        super.init();
        if (this.menu.isReadOnly()) {
            this.upgradeButtons = new Button[0];
            this.statusPanel = new CoreStatusPanel();
            Component claim = Component.translatable("gui.voidcore.crystal_recovery.claim");
            int buttonWidth = this.font.width(claim) + 10;
            this.claimButton = addRenderableWidget(new UpgradeButton(
                    this.leftPos + RO_PANEL_X + RO_PANEL_W - CoreStatusPanel.PAD - buttonWidth, 0,
                    buttonWidth, CoreStatusPanel.CRYSTAL_ROW_H, claim, button -> {
                        if (this.minecraft != null && this.minecraft.gameMode != null) {
                            this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId,
                                    PowerCoreMenu.CLAIM_CRYSTALS_BUTTON);
                        }
                    }));
            updateClaimButton(this.menu.getCoreStatus());
            return;
        }
        // 可升级页没有读数面板：显式置空，防止「先开状态页、再开可升级页」时旧面板的
        // 命中矩形留在字段里被 renderTooltips 读到（那样会画出幽灵 tooltip）。
        this.statusPanel = null;
        this.claimButton = null;
        this.visibleNodes = collectVisibleNodes();
        // 记录本次构建所依据的快照版本；render() 每帧比对它来发现 /reload（用户裁决 §5）
        this.observedChangeVersion = ClientTreeState.changeVersion();
        int rows = Math.min(MAX_ROWS, this.visibleNodes.size());
        if (this.visibleNodes.size() > rows) {
            // 本次修复的原始 bug 就是「节点超出可见行数 → 功能静默不可达」。
            // 行数被 MAX_ROWS 截断时必须留下痕迹，不能再悄悄藏掉一个可升级节点。
            VoidCore.LOGGER.warn("PowerCoreScreen: {} upgradable nodes but only {} rows fit; "
                            + "the rest are unreachable in the GUI. Raise MAX_ROWS and re-check the layout.",
                    this.visibleNodes.size(), rows);
        }
        this.upgradeButtons = new Button[rows];
        for (int i = 0; i < rows; i++) {
            Upgrade node = this.visibleNodes.get(i);
            int y = this.topPos + ROW_Y + i * ROW_STEP;
            // M2-020：按钮 id 用**槽位号**（在 visibleNodes 内的位置），不是全表下标。
            // 服务端拿自己当前快照的 all() 按同一规则解析（都按 id 排序）；
            // 快照不一致时服务端会解析到别的节点或越界 —— 那正是需要重新同步的信号，
            // 而不是「按旧下标购买」（用户裁决 §3）。
            final int slot = i;
            UpgradeButton button = new UpgradeButton(this.leftPos + BTN_X, y - 1, BTN_W, BTN_H,
                    upgradeLabel(node, slot), b -> this.onUpgradeClick(node, slot));
            this.upgradeButtons[i] = button;
            this.addRenderableWidget(button);
        }
        // M2-005：面配置按钮已删除（面语义固定成「顶面进、四周出电量」，玩家不再配置）。
    }

    private void updateClaimButton(CoreStatus status) {
        this.claimButton.visible = status.hasReadings() && status.pendingCrystals() > 0;
        this.claimButton.active = this.claimButton.visible && this.menu.getCarried().isEmpty();
        this.claimButton.setY(this.topPos + RO_PANEL_Y
                + CoreStatusPanel.crystalRowTop(status, CoreStatusPanel.Density.COMPACT));
        if (!this.claimButton.active && getFocused() == this.claimButton) {
            setFocused(null);
        }
    }

    /**
     * 升级按钮：**纯 fill 绘制**，不用 vanilla 按钮贴图（契约要求与面按钮风格统一、零 PNG）。
     *
     * <p>三态只用调色板内的色（不引入新色相）：</p>
     * <ul>
     *   <li>可升级：底 {@code SLOT}、描边 {@code OUTLINE}、字 {@code OUTLINE}（深字压浅底，可读）</li>
     *   <li>已满级：底 {@code DISABLED}（07:46 允许的第 8 色，禁用态专用）、描边 {@code OUTLINE}、
     *       字 {@code PANEL}（浅字压深底）</li>
     * </ul>
     *
     * <p>悬停时描边换 {@code WHITE}：这几行按钮只有 12px 高，光靠手感看不出哪一行会被点中。</p>
     *
     * <p>继承 {@link Button} 而不是自绘 hitbox：焦点遍历/点击音效/无障碍叙述全部沿用原版，
     * 且点击判定与绘制矩形由同一组 {@code getX/getY/getWidth/getHeight} 决定，
     * 不会出现「画的格和点得中的格差 1px」。</p>
     */
    private final class UpgradeButton extends Button {

        /** 满级（= 不可再点）时换禁用配色。每帧由 {@link #refreshButtons()} 刷新。 */
        private boolean maxed;

        UpgradeButton(int x, int y, int width, int height, Component message, OnPress onPress) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
        }

        void setMaxed(boolean maxed) {
            this.maxed = maxed;
        }

        @Override
        protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            int bg = this.maxed ? VoidPalette.DISABLED : VoidPalette.SLOT;
            int fg = this.maxed ? VoidPalette.PANEL : VoidPalette.OUTLINE;
            int border = !this.maxed && isHoveredOrFocused() ? VoidPalette.WHITE : VoidPalette.OUTLINE;

            guiGraphics.fill(x, y, x + w, y + h, bg);
            guiGraphics.fill(x, y, x + w, y + 1, border);
            guiGraphics.fill(x, y + h - 1, x + w, y + h, border);
            guiGraphics.fill(x, y, x + 1, y + h, border);
            guiGraphics.fill(x + w - 1, y, x + w, y + h, border);

            // 8 px 字高在 12 px 按钮里居中：偏移 (h-8)/2 = 2。
            guiGraphics.drawCenteredString(PowerCoreScreen.this.font, getMessage(),
                    x + w / 2, y + (h - 8) / 2, fg);
        }
    }
    /**
     * 收集「当前可升级」的节点：过滤掉 {@link UpgradeTree#isLocked} 的 M2+ 预留节点。
     *
     * <p><b>M2-001-C2</b>：结果最多 7 行 —— {@code [bandwidth, contact, output, ae_extract,
     * fluid_input, chemical_input, nuclear_input]}，{@code idle} / {@code module} 被排除。</p>
     *
     * <p><b>未装 Mekanism 时额外过滤 {@code chemical_input} 与 {@code nuclear_input}</b>
     * （SIDE_CONFIG_DESIGN §2.4 裁决表：「没装 Mekanism → 化学品输入节点不出现（或置灰）」）。
     * 这里选「不出现」而不是「置灰」：点了也永远不会有化学品（这个概念本身不存在于该环境），
     * 置灰只会给玩家一个无法完成的目标。{@code nuclear_input} 是化学品这一族的子闸门，
     * 没有化学品时它更没有意义，所以一并过滤（否则会出现「点了核废料节点、却一个化学品都进不来」）。
     * 判定走 {@link MekanismCompat#isAvailable()}（只查 {@code ModList}，不加载任何 Mekanism 类）。</p>
     */
    private static List<Upgrade> collectVisibleNodes() {
        boolean hasMekanism = MekanismCompat.isAvailable();
        // M2-020：数据来源从「硬编码 UpgradeTree.all()」换成「服务端同步来的客户端快照」。
        // 用户裁决 §2：客户端不自己造树，它展示的是服务端那份的副本。
        //
        // LOADING / UNAVAILABLE 时 snapshot().nodes() 是空表 —— 这正是期望行为：
        // 不显示任何节点，而不是回退到硬编码的 9 个（用户裁决 §4）。
        return ClientTreeState.snapshot().nodes().stream()
                // 数据包里 enabled=false 的节点不参与购买（等价于旧 isLocked 的 idle/module）
                .filter(dev.voidcore.upgrade.UpgradeNode::enabled)
                .filter(node -> hasMekanism
                        || !NodeIds.CHEMICAL_INPUT.equals(node.id()))
                .filter(node -> hasMekanism
                        || !NodeIds.NUCLEAR_INPUT.equals(node.id()))
                // 转成 GUI 使用的 Upgrade：等级上限与成本**都来自数据包**（M2-044）。
                //
                // 旧写法用 placeholderCostsForMigration 造占位成本，导致 GUI 与服务端
                // 支付的完全是两份数据 —— 界面显示 flint x 1，实际扣 iron_ingot x 8。
                //
                // 现在直接取 node.costs()：一条 CostSpec 对应一级，与
                // ServerUpgradeAccess.buildCosts() 是同一个数据来源。
                // 注意 UpgradeCost.ofEntries 是惰性的（标签要等服务端启动后才绑完），
                // 客户端只拿它显示「要求什么」，绝不调 items() 做展开 ——
                // 客户端没有标签绑定上下文，展开必然为空。
                // Phase 3：数据包节点是一次性购买，等级上限恒为 1。
                // 这里仍构造旧的 Upgrade 类型（它被本屏的既有绘制逻辑复用），
                // 但 maxLevel 传 1 —— 于是「升级 1/3」的文案自动退化成「已购买」。
                .map(node -> Upgrade.of(node.id(), 1,
                        buildDisplayCosts(node),
                        node.enabled(), node.nameKey()))
                .sorted(java.util.Comparator.comparing(Upgrade::id))
                .toList();
    }

    /**
     * 把节点的 {@link dev.voidcore.logic.CostSpec} 列表转成 GUI 用的
     * {@link UpgradeCost} 列表。
     *
     * <p><b>一条 CostSpec = 一级</b>，与 {@code ServerUpgradeAccess.buildCosts()}
     * 完全同构 —— GUI 展示的成本与服务端扣的成本来自同一份数据包定义。</p>
     *
     * <p><b>不展开、不合并</b>：
     * <ul>
     *   <li>不调 {@code items()}：标签在客户端没有绑定上下文，展开必然为空；
     *       而且 {@code items()} 会丢失「这是标签」这个信息。</li>
     *   <li>不合并语义不同的项：{@code iron_ingot x8} 与 {@code #c:ingots/iron x8}
     *       可能匹配同一批物品，但它们是<b>两条独立要求</b>，合并会骗玩家。</li>
     * </ul></p>
     */
    private static List<UpgradeCost> buildDisplayCosts(
            dev.voidcore.upgrade.UpgradeNode node) {
        java.util.List<dev.voidcore.logic.CostSpec> entries = node.costs();
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        List<UpgradeCost> out = new java.util.ArrayList<>(entries.size());
        for (dev.voidcore.logic.CostSpec entry : entries) {
            out.add(UpgradeCost.ofEntries(List.of(entry)));
        }
        return List.copyOf(out);
    }


    /**
     * 按钮点击：发**购买请求包**（不是 clickMenuButton）。
     *
     * <p>包里的节点身份用 {@code ResourceLocation}（稳定），并带上当前 generation
     * 与<b>本地看到的该节点等级</b>。服务端先比 generation，不等就拒绝并提示刷新 ——
     * 这样「/reload 后旧界面点了旧槽位」不会被解析成另一个节点（用户审查 §1）。</p>
     *
     * <p><b>为什么必须带等级（三参构造）</b>：服务端把它们当作幂等闸门的输入 ——
     * 「我以为现在是 N 级」。双击 / 连点 / 网络重发会让两条内容完全相同的合法包上线，
     * 而核心的升级语义没有「请求唯一性」，两条都过校验就是<b>连升两级、扣两份料</b>。
     * 带上等级后，第二条包与服务端现值不符，被闸门拦下。</p>
     *
     * <p><b>为什么网络路径不允许二参构造</b>：二参 = expectedLevel 未指定 = 放弃幂等。
     * 那在网络边界上等于一条合法绕过通道（拦截了只需改填 -1）。所以服务端
     * {@code UpgradeBuyRequestHandler} 第⓪步就拒掉不带等级的包；这里也必须带。</p>
     *
     * <p><b>等级来源必须是菜单同步值</b>（{@code DATA_LEVEL_0 + slot}，与
     * {@link #upgradeLabel} 同源）：本地没有权威等级，猜一个会让闸门误拒合法请求。
     * slot 是调用方闭包里捕获的「本次构建按钮时的槽位号」（见 {@code init}）。</p>
     *
     * @param node 本次点击的节点（来自 {@code visibleNodes}，只用于取 id）
     * @param slot 该节点在 {@code visibleNodes} 里的位置（不是全表下标，见 M2-020）
     */
    private void onUpgradeClick(Upgrade node, int slot) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        // generation 取自客户端快照：它代表「我看到的是第几版」。
        // 如果这期间服务端 /reload 过，服务端的 generation 会更大，请求会被拒。
        int generation = ClientTreeState.snapshot().generation();
        ResourceLocation nodeId = ResourceLocation.fromNamespaceAndPath(
                VoidCore.MODID, node.id());
        // 与服务端同口径的「我以为现在几级」：取菜单同步的等级槽，不做本地推算。
        int expectedLevel = this.menu.purchasedOf(slot);
        PacketDistributor.sendToServer(
                new dev.voidcore.upgrade.net.UpgradeBuyRequestPayload(
                        generation, nodeId, expectedLevel));
    }

    /**
     * 按钮文案：未买 =「购买」，已买 =「已购买」（状态来自 ContainerData，不本地猜）。
     *
     * <p>Phase 3：节点一次可买，所以只有两态。{@code max} 恒为 1，
     * 旧实现里的「升级 1/3」这类进度文案不再出现。</p>
     */
    private Component upgradeLabel(Upgrade node, int slot) {
        // 按**节点下标**读状态：服务端 CoreData 与客户端 visibleNodes 用同一个排序规则，
        // 同一个 slot 指向同一个节点。旧写法 indexOf 用的是已废弃的全表下标。
        // Phase 4：purchasedOf 内部做位解包，不要改回 getData(DATA_LEVEL_0 + slot)。
        int purchased = this.menu.purchasedOf(slot);
        return purchased >= 1
                ? Component.translatable("gui.voidcore.upgrade.max")
                : Component.translatable("gui.voidcore.upgrade.button");
    }

    // ---- 绘制 -----------------------------------------------------------------------------

    /**
     * 背景层（契约 §2 的冻结几何）：AE 六步面板 → 联系度竖条 → 分隔线 → 卡槽底板 → 37 个槽位。
     *
     * <p>绘制顺序有讲究：面板必须先铺（它会整块填充底色），否则会把先画的东西盖掉；
     * 卡槽底板在面板<b>之后</b>画，让它的白线描边压在面板右边框上 —— AE 的
     * {@code UpgradesPanel} 也是挂在面板之外、覆盖右沿的。</p>
     *
     * <p>竖条按 {@code DATA_CONTACT}（千分比）自底向上填充，颜色走
     * {@link VoidPalette#contactTier} 的<b>四档硬切</b>（07 铁律禁止渐变，旧的 RGB 插值已删）；
     * 右侧每 25% 一根刻度线，肉眼即可读出当前百分比。</p>
     */
    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // ---- 只读状态页（176×192）：面板 + 读数 + 卡槽 + 背包，**没有**升级区 ---------------
        //
        // 整段与下面的可升级页互斥，且在本方法**开头**就返回：状态页不该碰
        // BAR_*/SEPARATOR_Y/升级列表那套按 260 算出来的纵坐标（它们会画到面板外或被
        // 读数面板盖住）。
        if (this.menu.isReadOnly()) {
            renderReadOnlyBackground(guiGraphics, x, y);
            return;
        }

        // 1) 面板：07:156-180 六步（顶部/左侧/右侧 1px 高光 + 底部 1px 高光 + 2px 阴影 + 描边）。
        //    右侧刻意**没有**阴影（07:468 的不对称要求），别"修正"成对称。
        VoidPalette.drawPanel(guiGraphics, x, y, this.imageWidth, this.imageHeight);

        // 2) 联系度竖条：外框 → 轨道 → 填充 → 刻度。轨道底用 DISABLED（= 未达任何档位的深色）。
        guiGraphics.fill(x + BAR_X - 1, y + BAR_Y - 1,
                x + BAR_X + BAR_W + 1, y + BAR_Y + BAR_H + 1, VoidPalette.OUTLINE);
        guiGraphics.fill(x + BAR_X, y + BAR_Y,
                x + BAR_X + BAR_W, y + BAR_Y + BAR_H, VoidPalette.DISABLED);
        int permille = Mth.clamp(this.menu.getData(PowerCoreMenu.DATA_CONTACT), 0, 1000);
        int filled = Math.round(BAR_H * (permille / 1000.0F));
        if (filled > 0) {
            guiGraphics.fill(x + BAR_X, y + BAR_Y + BAR_H - filled,
                    x + BAR_X + BAR_W, y + BAR_Y + BAR_H, VoidPalette.contactTier(permille));
        }
        for (int i = 0; i <= TICK_COUNT; i++) {
            int tickY = y + BAR_Y + BAR_H - BAR_H * i / TICK_COUNT;
            guiGraphics.fill(x + BAR_X + BAR_W + 1, tickY,
                    x + BAR_X + BAR_W + 1 + TICK_LEN, tickY + 1, VoidPalette.OUTLINE);
        }

        // 3) 状态区与升级区的分隔线（契约 §2 冻结 y=52，压在第 3 行文字下沿）。用内凹线色，
        //    与 07:33「内凹线」的角色一致；旧的 #8B8B8B 不在调色板里。
        guiGraphics.fill(x + COL_X, y + SEPARATOR_Y, x + CONTENT_RIGHT, y + SEPARATOR_Y + 1,
                VoidPalette.INNER);

        // 4) 卡槽底板：左上角 (174, 0)、28×28，内含一个 18 步进槽位。
        //    drawCardPanel 内部调 drawSlot(left+5, top+5) = drawSlot(179, 5)，
        //    而槽位**对象**在 (175, 6) —— 4px 错位是 AE 的刻意设计（见 PowerCoreMenu.CARD_SLOT_*）。
        VoidPalette.drawCardPanel(guiGraphics, x + CARD_PANEL_LEFT, y + CARD_PANEL_TOP);

        // 5) 玩家背包 36 格：bottom 锚定算出来的三行 + 快捷栏。全部走同一个 drawSlot，
        //    保证高光/内凹/填充与卡槽完全同款（07:213-218 的 18 步进、16 内容宽）。
        for (int row = 0; row < INV_ROWS; row++) {
            for (int col = 0; col < INV_COLS; col++) {
                VoidPalette.drawSlot(guiGraphics,
                        x + INV_LEFT + col * SLOT_STEP, y + INV_TOP + row * SLOT_STEP);
            }
        }
        for (int col = 0; col < INV_COLS; col++) {
            VoidPalette.drawSlot(guiGraphics, x + INV_LEFT + col * SLOT_STEP, y + HOTBAR_TOP);
        }
    }

    /**
     * 只读状态页（176×192）的背景：面板 → 卡槽 → 36 个背包格 → 共用读数面板。
     *
     * <p><b>为什么另开一个方法而不是在 {@link #renderBg} 里 if/else 穿插</b>：
     * 状态页与可升级页是两套完全不同高度的几何，两者的绘制步骤没有一个能复用
     * （联系度竖条 110px 高、分隔线 y=52、升级行 58..130 这些纵坐标全都按 260 的底边算）。
     * 分开写之后，可升级页那一段保持逐行原样，状态页也不被迫继承一堆与它无关的坐标。</p>
     *
     * <p><b>所有槽位坐标都问菜单实例要</b>（{@code getCardSlotX/…/getHotbarTop}）：
     * 状态页的卡槽在 (152,5)、背包在 108/166，与可升级页的 (175,6)/176/234 全部不同。
     * 屏幕这边再存一份 192 的减法是「改了一边忘了另一边」的标准入口 ——
     * 而只要读的是菜单里那些 {@code Slot} 的同一个来源，画的格与点得中的格就不可能错位。</p>
     */
    private void renderReadOnlyBackground(GuiGraphics guiGraphics, int x, int y) {
        // 1) 面板：高度与菜单相同。
        VoidPalette.drawPanel(guiGraphics, x, y, this.imageWidth, this.imageHeight);

        // 2) 卡槽：直接画在**槽位对象**的 (152,5)，不铺 28×28 的加宽底板 ——
        //    状态页的卡槽是收进面板内的（152+16=168，距右边框 8），
        //    再套一圈 AE 那种外用底板会顶穿右边框画到面板外。
        VoidPalette.drawSlot(guiGraphics, x + this.menu.getCardSlotX(),
                y + this.menu.getCardSlotY());

        // 3) 玩家背包和快捷栏直接沿用菜单坐标。
        int invLeft = this.menu.getInventoryLeft();
        int invTop = this.menu.getInventoryTop();
        int step = this.menu.getSlotStep();
        for (int row = 0; row < INV_ROWS; row++) {
            for (int col = 0; col < INV_COLS; col++) {
                VoidPalette.drawSlot(guiGraphics, x + invLeft + col * step,
                        y + invTop + row * step);
            }
        }
        for (int col = 0; col < INV_COLS; col++) {
            VoidPalette.drawSlot(guiGraphics, x + invLeft + col * step, y + this.menu.getHotbarTop());
        }

        // 4) 共用读数面板（Compatibility 状态块的唯一实现，见 CoreStatusPanel 类注释）。
        //    放在 renderBg 里画：它是背景的一部分，而 tooltip 由 render 末尾补 ——
        //    draw 在此时**记录**命中矩形，renderTooltips 之后才按鼠标位置取用。
        //
        if (this.statusPanel != null) {
            int claimWidth = this.claimButton != null && this.claimButton.visible
                    ? this.claimButton.getWidth() + CLAIM_GAP : 0;
            this.statusPanel.draw(guiGraphics, this.font, this.menu.getCoreStatus(),
                    x + RO_PANEL_X, y + RO_PANEL_Y, RO_PANEL_W,
                    CoreStatusPanel.Density.COMPACT, null, false, claimWidth);
        }

        // 5) QES 行的 1px 分隔线 + 槽位底板。
        //
        //    顺序有讲究：先线、后槽位。槽位的高光行画在 top-1 = 100，而分隔线在 97 ——
        //    两者相差 3px 不重叠；反过来写也不会错，但「线在槽位上沿之上」这个视觉关系
        //    更适合用绘制顺序表达（后画的压在上面）。
        guiGraphics.fill(x + RO_QES_LABEL_X, y + RO_QES_ROW_TOP,
                x + RO_PANEL_X + RO_PANEL_W, y + RO_QES_ROW_TOP + 1, VoidPalette.INNER);
        // 复用 VoidPalette.drawSlot **直接**落在槽位对象坐标上（与卡槽、背包 36 格同款）：
        // 另写一遍 fill 迟早会让某一格的高光断开一像素。
        VoidPalette.drawSlot(guiGraphics, x + this.menu.getQuantumSlotX(),
                y + this.menu.getQuantumSlotY());
    }

    /**
     * 标题 + 「物品栏」标签（契约 §7.5）。
     *
     * <p>旧实现只画标题、**刻意跳过**库存标签，注释理由是「本菜单没有槽位，默认 y=72
     * 会压到升级列表」。M2-002-B 有了 36 个背包槽，这个理由不再成立，
     * 而且 AE 的 {@code player_inventory.json:16-23} 用 {@code bottom:95} 定位这个标签。
     * 所以恢复绘制，并且**不用原版的默认值**：{@code AbstractContainerScreen.init()} 把
     * {@code inventoryLabelY} 设成 {@code imageHeight - 94}，而 AE 是
     * {@code bottom:95} → {@code imageHeight - 95}。差 1px 就是「标签贴着背包高光行」，
     * 所以这里显式用 {@link PowerCoreMenu#INV_TITLE_Y}，不走那个字段。</p>
     */
    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        if (this.menu.isReadOnly()) {
            // 状态页：标题固定在 (8,9)，并且**按像素裁剪**到卡槽之前的可用宽度 ——
            // 中文长名（"发电核心（只读状态）"这类）原样画会直接钻进卡槽的高光行下面，
            // 属于「字被槽位压住还看得见一半」的静默显示错误。
            // 可用宽度 = 卡槽槽位对象左沿 - 4 - 标题左沿；卡槽位置问菜单要（只读是 152）。
            int titleMax = this.menu.getCardSlotX() - RO_TITLE_GAP - RO_TITLE_X;
            String titleText = CoreStatusPanel.clip(this.font, this.title.getString(), titleMax);
            if (!titleText.isEmpty()) {
                // 注意坐标：renderLabels 的坐标系原点已经是 (leftPos, topPos)，
                // 所以这里写的是面板内相对坐标，不要再加 leftPos/topPos。
                guiGraphics.drawString(this.font, titleText, RO_TITLE_X, RO_TITLE_Y,
                        VoidPalette.OUTLINE, false);
            }
            // 「Inventory」标签的纵坐标同样问菜单（只读 121 = 216 - 95），
            // 不用原版默认的 imageHeight - 94（那会贴着背包高光行）。
            guiGraphics.drawString(this.font, this.playerInventoryTitle,
                    this.menu.getInventoryLeft(), this.menu.getInventoryLabelY(),
                    VoidPalette.OUTLINE, false);
            // QES 行文字：标签 + 实时链接状态。
            renderQuantumRowLabels(guiGraphics);
            return;
        }
        guiGraphics.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY,
                VoidPalette.OUTLINE, false);
        guiGraphics.drawString(this.font, this.playerInventoryTitle, INV_LEFT, INV_TITLE_Y,
                VoidPalette.OUTLINE, false);
    }

    /**
     * 前景层：先刷新按钮文案/配色（等级与面模式都来自 ContainerData），再让父类画背景/槽位/控件，
     * 最后叠状态文字与升级列表文字。
     *
     * <p>文字放在 {@code super.render} 之后：{@code renderBg} 会整块填充底色，
     * 先画的话会被盖掉。文字的落点全部在 y≤158，而槽位最高的是卡槽（y 6..24、x≥175），
     * 横向不重叠，所以不会被槽位物品图标盖住。</p>
     */
    @Override
    public void render(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
        if (this.menu.isReadOnly()) {
            updateClaimButton(this.menu.getCoreStatus());
            super.render(guiGraphics, mouseX, mouseY, partialTick);
            renderReadOnlyTooltips(guiGraphics, mouseX, mouseY);
            return;
        }
        // M2-020（用户裁决 §5）：每帧比一次变更版本号。快照或状态变化就重建列表，
        // 这样 /reload 后已打开的界面会自动刷新，不需要玩家关掉再开。
        //
        // 用 rebuildWidgets() 而不是只换 visibleNodes：按钮的绑定槽位也要跟着重排，
        // 否则新旧列表错位，点第 2 行买到的是第 3 个节点。
        if (ClientTreeState.changeVersion() != this.observedChangeVersion) {
            this.rebuildWidgets();
        }
        super.render(guiGraphics, mouseX, mouseY, partialTick);

        int x = this.leftPos;
        int y = this.topPos;
        int contact = Mth.clamp(this.menu.getData(PowerCoreMenu.DATA_CONTACT), 0, 1000);
        int emaMilli = this.menu.getData(PowerCoreMenu.DATA_EMA_RATE);
        int aePerTickX100 = this.menu.getData(PowerCoreMenu.DATA_AE_PER_TICK);
        int mode = this.menu.getData(PowerCoreMenu.DATA_MODE);

        // 联系度百分比：与面按钮同一条底部带，见 CONTACT_LABEL_Y 的核算。
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.contact",
                        String.format(Locale.ROOT, "%.1f", contact / 10.0)),
                x + CONTACT_LABEL_X, y + CONTACT_LABEL_Y, VoidPalette.OUTLINE, false);

        // 状态 3 行：AE/t、模式、投料速率。
        //
        // ⚠ 单位换算（2026-11-29 实机发现的显示 bug）：
        // DATA_EMA_RATE 的原始单位是「个/tick」（`core.getEmaRate() * 1000.0` 存的是千分位），
        // 而 lang 文案写的是「投料速度：%s /s」。原实现直接把个/tick 的数塞给「/s」，
        // 显示值比真实值小 20 倍 —— 实测漏斗 2.5 个/s，界面显示 "0.100 /s"，
        // 看上去像投料卡死了。这里乘 TICKS_PER_SECOND 换成真正的每秒值，与文案单位对齐。
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.ae_per_tick",
                        String.format(Locale.ROOT, "%.2f", aePerTickX100 / 100.0)),
                x + COL_X, y + STATUS_Y, VoidPalette.OUTLINE, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.mode", modeName(mode)),
                x + COL_X, y + STATUS_Y + STATUS_STEP, VoidPalette.OUTLINE, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.rate",
                        String.format(Locale.ROOT, "%.2f", emaMilli / 1000.0 * TICKS_PER_SECOND)),
                x + COL_X, y + STATUS_Y + STATUS_STEP * 2, VoidPalette.OUTLINE, false);

        // 升级列表：节点名 + Lv x/max **并排**在同一行（7 行布局、行距 12）。
        // 行号 i 只用于排版；等级必须按**真实节点下标**取 ContainerData。
        //
        // 只读状态页（用户裁决「发电核心点开只能查看状态，在虚空升级终端里才能查看升级」）：
        // 整段升级列表**不画**。不是画成灰色不可点，而是根本不出现 —— 否则玩家会以为
        // 「这里本该能升级，只是坏了」。状态页只留联系度条 + 3 行状态。
        if (this.menu.isReadOnly()) {
            return;
        }
        //
        // 防重叠：Lv 右对齐到 LV_RIGHT，名称可用宽度 = (LV_RIGHT - lvWidth - GAP) - COL_X。
        // 中文名最长到 5 字（"化学品灌注" ≈ 50 px），若原样画会钻到 Lv 下面，
        // 所以超宽时用 plainSubstrByWidth 截断并补 "…"。不这么做的话，
        // 加了节点之后某些语言（含中文）就会文字叠字 —— 属于「静默显示错误」，必须挡住。
        int rows = Math.min(MAX_ROWS, this.visibleNodes.size());
        for (int i = 0; i < rows; i++) {
            Upgrade node = this.visibleNodes.get(i);
            // 等级数据槽按**槽位号**索引：服务端 CoreData 也按同一个排序后的 all() 解析，
            // 所以两边用同一个 i 就是对上的。不能再走 indexOf（那是旧硬编码表的下标）。
            int level = this.menu.purchasedOf(i);
            int rowY = y + ROW_Y + i * ROW_STEP;

            // Phase 3：状态是「买/没买」两态，不是等级。
            // `lv` 的文案已改成「已购买」，所以这里传什么参数都不会显示出来 ——
            // 但**不要**因此把它简化成一个常量 Component：将来若恢复多级显示，
            // 这里仍是唯一要改的地方（keeps the seam）。
            Component lv = Component.translatable("gui.voidcore.upgrade.lv");
            int lvWidth = this.font.width(lv);
            int lvX = LV_RIGHT - lvWidth;

            Component name = Component.translatable(node.nameKey() + ".name");
            int nameMaxWidth = lvX - NAME_LV_GAP - COL_X;
            String nameText = name.getString();
            if (nameMaxWidth > 0 && this.font.width(nameText) > nameMaxWidth) {
                nameText = this.font.plainSubstrByWidth(nameText, Math.max(0, nameMaxWidth - ELLIPSIS_WIDTH))
                        + ELLIPSIS;
            }
            guiGraphics.drawString(this.font, nameText, x + COL_X, rowY, VoidPalette.OUTLINE, false);
            // 次文字用 SHADOW（07:32「底部 2px 阴影/次文字」），不用自创的 #707070。
            guiGraphics.drawString(this.font, lv, x + lvX, rowY, VoidPalette.SHADOW, false);

            // M2-044：在每行右侧画本级的成本摘要（悬停显示详情）。
            drawRowCost(guiGraphics, node, level, x + COST_X, rowY, mouseX, mouseY,
                    x + COL_X, x + LV_RIGHT);
        }
    }

    /**
     * 只读状态页的浮层：读数面板 tooltip 与「兼容卡」提示。
     *
     * <p><b>为什么必须在 {@code super.render} 之后调</b>：tooltip 是浮层，面板与槽位都会盖掉它。
     * 同时 {@link CoreStatusPanel#draw}（在 {@code renderBg} 里）本帧已经<b>记录</b>好命中矩形，
     * 这里的 {@code renderTooltips} 才能按鼠标位置取用 —— 两者用同一个 {@code statusPanel} 实例，
     * 顺序不可颠倒（先 tooltip 后 draw 会读到上一帧的矩形）。</p>
     *
     * <p><b>坐标口径</b>：{@code CoreStatusPanel} 记录的命中区是折算到<b>屏幕绝对坐标</b>的
     * （它的 draw 收的是绝对 {@code x/y}），所以这里也传绝对 {@code mouseX/mouseY}，
     * 不做 {@code - leftPos} 之类的换算。</p>
     *
     * <p><b>物品 tooltip 优先</b>：只要鼠标停在<b>真的有物品</b>的槽位上，就整段跳过自定义浮层 ——
     * 两套浮层叠在同一个位置会互相压住，而玩家此刻关心的一定是他指着的那个物品。
     * 判定直接读父类每帧算好的 {@code hoveredSlot} 字段，不再自己按 {@code Slot.x/.y} 重算坐标：
     * 重复实现两套口径迟早对不上。反过来，读数 tooltip 的命中区全在 y≤97、背包从 y=108 起，
     * 本来就不会与背包格重叠。</p>
     *
     * <p>在自定义浮层前绘制容器的物品提示。</p>
     */
    private void renderReadOnlyTooltips(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        // 绘制悬停物品的容器提示。
        if (this.hoveredSlot != null && this.hoveredSlot.hasItem()) {
            this.renderTooltip(guiGraphics, mouseX, mouseY);
            return;
        }

        // 2) 手上有堆叠（拖拽中）时一律不画自定义浮层：读数 tooltip 与卡槽提示都会和跟随
        //    光标的 carried 堆叠叠在一起，纯干扰拖放。
        if (!this.menu.getCarried().isEmpty()) {
            return;
        }
        // 3) 空卡槽 → 提示这里插什么。命中判定直接用父类每帧算好的 hoveredSlot，
        //    不再自己按 Slot.x/.y 重算一套坐标：重复实现两套口径迟早对不上。
        if (this.hoveredSlot == this.menu.getSlot(PowerCoreMenu.CARD_SLOT_INDEX)) {
            // 用 renderComponentTooltip（不是 renderTooltip 的 Component 重载）：
            // 本文件的成本摘要 tooltip（{@code drawRowCost}）已在用这个签名，
            // 是这一版 MC 上验证过的路径。
            guiGraphics.renderComponentTooltip(this.font,
                    List.of(Component.translatable("item.voidcore.void_compat_card")),
                    mouseX, mouseY);
            return;   // 卡槽提示与读数 tooltip 互斥：同一处只留一条
        }
        // 4) 空 QES 槽 → 说清楚它要什么、以及另一端在哪。
        //
        //    与卡槽提示同一条规则：槽里有物品时走父类的物品 tooltip（上面第 1 步已返回），
        //    所以这段只在**空槽**时出现，不会盖住玩家指着的那颗奇点自己的说明。
        if (this.menu.isReadOnly()
                && this.hoveredSlot == this.menu.getSlot(PowerCoreMenu.QES_SLOT_INDEX)) {
            guiGraphics.renderComponentTooltip(this.font, quantumSlotTooltip(), mouseX, mouseY);
            return;
        }

        if (this.statusPanel != null) {
            this.statusPanel.renderTooltips(guiGraphics, this.font, mouseX, mouseY);
        }
    }

    /**
     * QES 行的两段文字（标签 + 实时链接状态）。
     *
     * <p><b>标签用 {@code item.ae2.quantum_entangled_singularity}</b>（AE2 自己的物品名键）：
     * 装了 AE2 的客户端会直接渲染成「量子纠缠奇点 / Quantum Entangled Singularity」，
     * 与本模组对那个槽的全部说明完全一致 —— 我们自己再写一份 "QES" 之类的名字，
     * 只会让玩家在两个界面里看到同一个物品的两个称呼。
     * 未装 AE2 时那个键不存在，原版会退回显示键名本身，这也是比"一个自造缩写"更有信息量的失败态。</p>
     *
     * <p><b>状态文字按像素裁剪到 x148</b>：槽位左沿 152，留 4px 呼吸。
     * 裁剪后若与原文不等，整行悬停给出完整文案（见 {@link #renderReadOnlyTooltips}）。</p>
     */
    private void renderQuantumRowLabels(GuiGraphics guiGraphics) {
        Component label = Component.translatable(QUANTUM_LABEL_KEY);
        int stateMax = Math.max(0, RO_QES_STATE_RIGHT - RO_QES_LABEL_X);
        String labelText = CoreStatusPanel.clip(this.font, label.getString(), stateMax);
        if (!labelText.isEmpty()) {
            guiGraphics.drawString(this.font, labelText, RO_QES_LABEL_X, RO_QES_LABEL_Y,
                    VoidPalette.OUTLINE, false);
        }
        Component state = CoreStatusPanel.quantumComponent(this.menu.getCoreStatus().quantumLinkState());
        String stateText = CoreStatusPanel.clip(this.font, state.getString(), stateMax);
        if (!stateText.isEmpty()) {
            guiGraphics.drawString(this.font, stateText, RO_QES_LABEL_X, RO_QES_STATE_Y,
                    VoidPalette.SHADOW, false);
        }
    }

    /**
     * 空 QES 槽的悬停文案。
     *
     * <p><b>为什么值得单独写一段</b>：这颗奇点的用法在 AE2 里本身就绕 ——
     * 它必须<b>成对</b>使用，一端插在这台核心、另一端插在量子网络桥里，
     * 而且两端要在同一个频段。只说「放量子纠缠奇点」等于什么都没说，
     * 玩家会插一颗然后等一个永远不来的链接。</p>
     *
     * <p>状态相关的几句（{@code INVALID} / {@code WAITING} / {@code BUSY} / {@code SAME_GRID}）
     * 不是在重复左侧那行状态文字：那行只有 4~6 个字，说不清"该怎么办"。
     * 这里按当前状态给出下一步动作，两处一道构成「现在什么情况 + 我该做什么」。</p>
     *
     * <p>槽里<b>有</b>物品时不走这里（父类的物品 tooltip 优先）——
     * 两套浮层叠在同一处会互相压住，而玩家此刻关心的是他指着的那颗奇点。</p>
     */
    private List<Component> quantumSlotTooltip() {
        List<Component> lines = new java.util.ArrayList<>(4);
        lines.add(Component.translatable(QUANTUM_LABEL_KEY));
        lines.add(Component.translatable("gui.voidcore.quantum.tip.slot"));
        dev.voidcore.logic.QuantumLinkState state =
                dev.voidcore.logic.QuantumLinkState.fromId(this.menu.getCoreStatus().quantumLinkState());
        switch (state) {
            case EMPTY -> lines.add(Component.translatable("gui.voidcore.quantum.tip.empty"));
            case INVALID -> lines.add(Component.translatable("gui.voidcore.quantum.tip.invalid"));
            case WAITING -> lines.add(Component.translatable("gui.voidcore.quantum.tip.waiting"));
            case BUSY -> lines.add(Component.translatable("gui.voidcore.quantum.tip.busy"));
            case LINKED -> lines.add(Component.translatable("gui.voidcore.quantum.tip.linked"));
            case SAME_GRID -> lines.add(Component.translatable("gui.voidcore.quantum.tip.same_grid"));
        }
        return lines;
    }

    /**
     * 画一行的成本摘要，并在悬停时把完整清单塞进 tooltip。
     *
     * <p><b>为什么摘要 + tooltip 两层</b>：行宽只有 ~70px，一个
     * {@code iron_ingot x8} 就占满了。摘要画前 2 项，完整清单放 tooltip。</p>
     *
     * <p><b>数量不经过 ItemStack</b>：{@code ItemStack.CODEC} 的 count 上限是 99
     * （{@code ExtraCodecs.intRange(1,99)}），但成本数量设计上允许到
     * {@code CostSpec.MAX_COUNT=2304}。所以这里<b>只把数量当文字画</b>，
     * 不复用任何 ItemStack 的序列化路径。</p>
     */
    private void drawRowCost(GuiGraphics g, Upgrade node, int level,
                             int costX, int rowY, int mouseX, int mouseY,
                             int rowLeft, int rowRight) {
        UpgradeCost cost = node.nextCost(level);
        if (cost == null) {
            return;   // 已满级：不画成本
        }
        java.util.List<dev.voidcore.logic.CostSpec> entries = cost.entries();
        if (entries.isEmpty()) {
            // 空成本 = 免费解锁。明确画出来，不能留白让玩家以为是「没显示」。
            g.drawString(this.font,
                    Component.translatable("gui.voidcore.cost.free"),
                    costX, rowY, VoidPalette.SHADOW, false);
            return;
        }

        // 摘要：前 COST_MAX_SHOWN 项，超出补 +N
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(COST_MAX_SHOWN, entries.size());
        for (int k = 0; k < shown; k++) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(shortName(entries.get(k)));
        }
        if (entries.size() > shown) {
            sb.append(" +").append(entries.size() - shown);
        }
        String text = sb.toString();

        // 裁剪到可用宽度，防止压到卡槽底板上
        int maxWidth = Math.max(0, rowRight - costX);
        if (maxWidth > 0 && this.font.width(text) > maxWidth) {
            text = this.font.plainSubstrByWidth(
                    text, Math.max(0, maxWidth - ELLIPSIS_WIDTH)) + ELLIPSIS;
        }
        g.drawString(this.font, text, costX, rowY, VoidPalette.SHADOW, false);

        // 悬停：完整清单
        boolean hovered = mouseX >= costX && mouseX < costX + this.font.width(text)
                && mouseY >= rowY - 1 && mouseY < rowY + 9;
        if (hovered) {
            g.renderComponentTooltip(this.font, buildCostTooltip(entries), mouseX, mouseY);
        }
    }

    /** 摘要用的短名：物品用 path，标签用 #path（不擅自展开成具体物品）。 */
    private static String shortName(dev.voidcore.logic.CostSpec entry) {
        String id = entry.id();
        int separator = id.indexOf(':');
        String path = separator < 0 ? id : id.substring(separator + 1);
        String head = entry.isTag() ? "#" + path : path;
        return head + " x" + entry.count();
    }

    /**
     * 完整成本清单（tooltip）。
     *
     * <p><b>标签保留为标签</b>：{@code #c:ingots/iron} 可能包含多种物品，
     * 展开成其中任意一个都是在骗玩家。tooltip 里额外说明
     * 「任意匹配物品均可」。</p>
     */
    private static List<Component> buildCostTooltip(
            java.util.List<dev.voidcore.logic.CostSpec> entries) {
        List<Component> lines = new java.util.ArrayList<>();
        lines.add(Component.translatable("gui.voidcore.cost.title"));
        for (dev.voidcore.logic.CostSpec entry : entries) {
            if (entry.isTag()) {
                lines.add(Component.translatable("gui.voidcore.cost.tag",
                        "#" + entry.tag(), entry.count()));
            } else {
                lines.add(Component.translatable("gui.voidcore.cost.item",
                        entry.item().toString(), entry.count()));
            }
        }
        lines.add(Component.translatable("gui.voidcore.cost.hint"));
        return lines;
    }

    /** 每帧按服务端同步过来的等级刷新按钮可用性（满级置灰，不本地猜等级）。 */
    private void refreshButtons() {
        int rows = Math.min(MAX_ROWS, Math.min(this.upgradeButtons.length, this.visibleNodes.size()));
        for (int i = 0; i < rows; i++) {
            Button button = this.upgradeButtons[i];
            if (button == null) {
                continue;
            }
            Upgrade node = this.visibleNodes.get(i);
            int level = this.menu.purchasedOf(i);
            boolean maxed = level >= node.maxLevel();
            button.active = !maxed;
            if (button instanceof UpgradeButton upgradeButton) {
                upgradeButton.setMaxed(maxed);
            }
            button.setMessage(upgradeLabel(node, i));
        }
    }

    /** 模式 → 本地化名（ContainerData 里的 0/1/2 与 {@code PowerCoreMenu.MODE_*} 对应）。 */
    private static Component modeName(int mode) {
        return switch (mode) {
            case PowerCoreMenu.MODE_AE -> Component.translatable("gui.voidcore.mode.ae");
            case PowerCoreMenu.MODE_FE -> Component.translatable("gui.voidcore.mode.fe");
            default -> Component.translatable("gui.voidcore.mode.offline");
        };
    }
}
