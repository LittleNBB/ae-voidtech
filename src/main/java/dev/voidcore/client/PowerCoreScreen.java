package dev.voidcore.client;

import dev.voidcore.VoidCore;
import dev.voidcore.compat.mekanism.MekanismCompat;
import dev.voidcore.logic.SideMode;
import dev.voidcore.logic.Upgrade;
import dev.voidcore.logic.UpgradeTree;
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
 * 发电核心 GUI 的绘制（PLAN §7.5；几何与配色按 {@code UI_LAYOUT_CONTRACT.md} 对齐 AE2 源码）。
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
     * <p><b>与面按钮带的关系</b>：末行按钮底 141 → {@link #SIDE_BTN_Y}=148，空 7px ✅（契约 §2）。</p>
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
     * 几何上最多容纳的可见行数：{@code ROW_Y + (MAX_ROWS-1)*ROW_STEP + BTN_H - 2 <= SIDE_BTN_Y - 1}
     * → {@code 58 + 72 + 12 - 2 = 140 <= 147} → 7 行放得下；第 8 行会到 {@code 58+84+10 = 152}，
     * 压进面按钮带 148..160。
     *
     * <p>可升级节点数是 7（装 Mekanism）/ 5（未装，两个化学品节点都被过滤）。
     * 行数由「非锁定节点数」动态决定，此值只是防未来节点继续增加时画到面板外的上限；
     * 真被截断时 {@code init()} 里的 {@code LOGGER.warn} 会留痕，不会静默丢节点。</p>
     */
    private static final int MAX_ROWS = 7;

    /** 升级按钮：右侧固定几何（契约 §2 未冻结，沿用旧值：110 起、56 宽、右沿 166）。 */
    private static final int BTN_X = 110;
    private static final int BTN_W = 56;

    // ---- 面配置按钮行（M2-001-C1 / SIDE_CONFIG_DESIGN §4.1；几何按契约 §2）------------------
    //
    // 几何：面板 176×260，边框在 x=175 / y=259。升级列表吃掉 y=58..141（7 行、行距 12），
    // 底部内容带剩 y=148..160（契约 §2 的 SIDE_BTN_Y=148、高 12）。
    //   左：联系度文字 x=8 起。原版字体最坏情况 "Contact: 100.0%" ≈ 76 px → 止于 x≈84。
    //   右：6 个面按钮 x=90 起，每格 12 宽 + 1 间隙 = 77 px → 90..167，右侧留 8 px 边距。
    //
    // 为什么不放中间那条「状态区与升级区之间」的空档：那条带子被分隔线（y=52）
    // 与首行升级行底（y=57）夹住，实际只剩 4 px，塞不下可点击高度的按钮。
    /** 按钮行左边界（第一格）。90 起是为了让开左侧联系度文字（英文最坏约 76 px，止于 84）。 */
    private static final int SIDE_BTN_X = 90;
    /**
     * 按钮行上边界 = 148（契约 §2 冻结值）。
     *
     * <p>旧值 149。契约把升级行的 {@code BTN_H} 压到 12 后末行按钮底边是 141，
     * 面按钮带从 148 起仍有 7px 间隙，且 {@code 148+12=160} 距下边框 259 余量充足；
     * 同时它给上面的「物品栏」标题（y=165）留出 5px（契约 §2 核算）。</p>
     */
    private static final int SIDE_BTN_Y = 148;
    /** 单格宽：12 px 容下单字母（约 6 px）并留 3 px 左右内边距，6 格共 77 px。 */
    private static final int SIDE_BTN_W = 12;
    private static final int SIDE_BTN_H = 12;
    /** 格间距（相邻两格之间露出的面板底色宽度）。 */
    private static final int SIDE_BTN_GAP = 1;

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
    /** {@code init()} 里按 {@link #visibleNodes} 的行数重建；每帧刷新标签与可用状态。 */
    private Button[] upgradeButtons = new Button[0];

    /**
     * 六面配置按钮（M2-001-C1）。
     *
     * <p>用 {@link Button} 而不是手绘 {@code fill} + 自己判 hitbox：原版按钮自带
     * 点击回调、焦点遍历、tooltip 挂点与「点击音效」，而且和升级按钮同一套渲染管线，
     * 不会出现「手绘格的 hitbox 与绘制区域差 1 px」这类经典错位。</p>
     *
     * <p>下标 = {@code Direction.ordinal()}，<b>不是</b> N/S/E/W/U/D 的书写顺序。</p>
     */
    private Button[] sideButtons = new Button[0];

    public PowerCoreScreen(PowerCoreMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        // 契约 §2 冻结的窗口尺寸（顶部内容区按我们的内容取高，底部三段照 AE 的 bottom 锚定）。
        this.imageWidth = IMAGE_W;
        this.imageHeight = IMAGE_H;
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
        this.visibleNodes = collectVisibleNodes();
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
            final int nodeIndex = UpgradeTree.indexOf(node.id()); // 真实下标，交给服务端委托
            int y = this.topPos + ROW_Y + i * ROW_STEP;
            UpgradeButton button = new UpgradeButton(this.leftPos + BTN_X, y - 1, BTN_W, BTN_H,
                    upgradeLabel(node), b -> this.onUpgradeClick(nodeIndex));
            this.upgradeButtons[i] = button;
            this.addRenderableWidget(button);
        }
        initSideButtons();
    }

    /**
     * 建 6 个面配置按钮（M2-001-C1 / SIDE_CONFIG_DESIGN §4.1）。
     *
     * <p>按钮 id = {@link PowerCoreMenu#SIDE_BUTTON_BASE} + {@code Direction.ordinal()}，
     * 点击只发 vanilla 按钮包（与服务端 {@code clickMenuButton} 的判定一一对应）。</p>
     *
     * <p>顺序严格用 {@link Direction#values()}：{@code DOWN, UP, NORTH, SOUTH, WEST, EAST}。
     * 屏幕上从左到右就是这个顺序，格的单字母简写（D/U/N/S/W/E）直接画在按钮里，
     * 让玩家一眼看出「这是方向，不是地理方位排布」。</p>
     */
    private void initSideButtons() {
        Direction[] sides = Direction.values();
        this.sideButtons = new Button[sides.length];
        for (int i = 0; i < sides.length; i++) {
            Direction side = sides[i];
            int bx = this.leftPos + SIDE_BTN_X + i * (SIDE_BTN_W + SIDE_BTN_GAP);
            SideButton button = new SideButton(bx, this.topPos + SIDE_BTN_Y, SIDE_BTN_W, SIDE_BTN_H,
                    sideShortName(side), side);
            this.sideButtons[i] = button;
            this.addRenderableWidget(button);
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
     * 单个面配置按钮：只覆盖绘制（三态配色），命中检测/点击/焦点仍走原版
     * {@link net.minecraft.client.gui.components.AbstractWidget}，所以不需要自己判 hitbox、
     * 不会出现「画的格和点不中的格错位」。
     *
     * <p><b>M2-002-B 三态换色（契约 §3.1，用户裁决「7 色为主」）</b>：旧实现用
     * {@code 灰 #9A9A9A / 绿 #3FA34D / 橙 #D98B29} 三个**自创色相**，直接违反 07 的七色铁律。
     * 现在改成同一调色板内的明度/饱和度区分 + 格内文字：</p>
     * <ul>
     *   <li>{@code DISABLED} → 底 {@code DISABLED}（07:46 的第 8 色，禁用态允许）</li>
     *   <li>{@code INPUT} → 底 {@code SLOT}（常规可用态）</li>
     *   <li>{@code FE_OUTPUT} → 底 {@code WHITE}（07:30 纯白，作"已激活"高亮）</li>
     * </ul>
     * <p>文字色按契约 §3.1 的字面规则：底色为 {@code WHITE} 时用 {@code OUTLINE}，
     * 否则用 {@code PANEL}。</p>
     *
     * <p><b>为什么仍继承 Button 而不是自绘</b>：{@code Button} 的默认背景是一张灰色贴图，
     * 而这里需要按钮本体承担状态显示。自绘 {@code fill} 就能满足，
     * **不引入任何 GUI 库、不新增 PNG**（PLAN §4.2 零贴图约束）。</p>
     */
    private final class SideButton extends Button {

        /** 当前显示的模式；每帧由 {@link #refreshSideButtons()} 从 ContainerData 刷新。 */
        private SideMode mode = SideMode.DISABLED;

        SideButton(int x, int y, int width, int height, Component message, Direction side) {
            super(x, y, width, height, message,
                    b -> PowerCoreScreen.this.onSideClick(side), DEFAULT_NARRATION);
        }

        void setMode(SideMode mode) {
            this.mode = mode != null ? mode : SideMode.DISABLED;
        }

        @Override
        protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            int bg = switch (this.mode) {
                case INPUT -> VoidPalette.SLOT;
                case FE_OUTPUT -> VoidPalette.WHITE;
                case DISABLED -> VoidPalette.DISABLED;
            };
            // 契约 §3.1：底色 WHITE → OUTLINE 字；其余 → PANEL 字。
            int fg = this.mode == SideMode.FE_OUTPUT ? VoidPalette.OUTLINE : VoidPalette.PANEL;

            guiGraphics.fill(x, y, x + w, y + h, bg);
            // 1 px 边框：悬停变白，让玩家看得出哪格会被点中（这几格只有 12×12，光靠手感不够）。
            int border = isHoveredOrFocused() ? VoidPalette.WHITE : VoidPalette.OUTLINE;
            guiGraphics.fill(x, y, x + w, y + 1, border);
            guiGraphics.fill(x, y + h - 1, x + w, y + h, border);
            guiGraphics.fill(x, y, x + 1, y + h, border);
            guiGraphics.fill(x + w - 1, y, x + w, y + h, border);

            // 单字母在 12 px 格里居中：8 px 字高 → y 偏移 (h-8)/2 = 2。
            guiGraphics.drawCenteredString(PowerCoreScreen.this.font, getMessage(),
                    x + w / 2, y + (h - 8) / 2, fg);
        }
    }

    /**
     * 面按钮点击：只发 vanilla 的 {@code ServerboundContainerButtonClickPacket}，
     * 服务端 {@link PowerCoreMenu#clickMenuButton} 收到 {@code 100 + ordinal} 后调
     * {@code cycleSideMode}（服务端权威，无本地预测、无自定义网络包）。
     */
    private void onSideClick(Direction side) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        this.minecraft.gameMode.handleInventoryButtonClick(
                this.menu.containerId, PowerCoreMenu.SIDE_BUTTON_BASE + side.ordinal());
    }

    /**
     * 面简写（N/S/E/W/U/D）。{@code Direction#getName()} 返回的是小写全名（"north"），
     * 这里的单字母简写是 GUI 专用，所以自带一张表，不去碰语言文件（PLAN §9 红线 2：
     * 玩家可见文案走 lang，但**面板内 ≤2 字符的几何简写**属于布局标号，与 "Lv"/"%s/t" 同级）。
     */
    private static Component sideShortName(Direction side) {
        return Component.literal(switch (side) {
            case DOWN -> "D";
            case UP -> "U";
            case NORTH -> "N";
            case SOUTH -> "S";
            case WEST -> "W";
            case EAST -> "E";
        });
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
        return UpgradeTree.all().stream()
                .filter(node -> !UpgradeTree.isLocked(node))
                .filter(node -> hasMekanism || !UpgradeTree.CHEMICAL_INPUT.equals(node.id()))
                .filter(node -> hasMekanism || !UpgradeTree.NUCLEAR_INPUT.equals(node.id()))
                .toList();
    }

    /** 按钮点击：交给服务端的 {@link PowerCoreMenu#clickMenuButton} 处理，不做任何本地预测。 */
    private void onUpgradeClick(int nodeIndex) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, nodeIndex);
    }

    /** 按钮文案：{@code 升级 1/3}，满级显示「已满级」（等级来自 ContainerData，不本地猜）。 */
    private Component upgradeLabel(Upgrade node) {
        int level = this.menu.getData(PowerCoreMenu.DATA_LEVEL_0 + UpgradeTree.indexOf(node.id()));
        int max = node.maxLevel();
        return level >= max
                ? Component.translatable("gui.voidcore.upgrade.max")
                : Component.translatable("gui.voidcore.upgrade.button", level, max);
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
        this.refreshButtons();
        this.refreshSideButtons();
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
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.ae_per_tick",
                        String.format(Locale.ROOT, "%.2f", aePerTickX100 / 100.0)),
                x + COL_X, y + STATUS_Y, VoidPalette.OUTLINE, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.mode", modeName(mode)),
                x + COL_X, y + STATUS_Y + STATUS_STEP, VoidPalette.OUTLINE, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.rate",
                        String.format(Locale.ROOT, "%.3f", emaMilli / 1000.0)),
                x + COL_X, y + STATUS_Y + STATUS_STEP * 2, VoidPalette.OUTLINE, false);

        // 升级列表：节点名 + Lv x/max **并排**在同一行（7 行布局、行距 12）。
        // 行号 i 只用于排版；等级必须按**真实节点下标**取 ContainerData。
        //
        // 防重叠：Lv 右对齐到 LV_RIGHT，名称可用宽度 = (LV_RIGHT - lvWidth - GAP) - COL_X。
        // 中文名最长到 5 字（"化学品灌注" ≈ 50 px），若原样画会钻到 Lv 下面，
        // 所以超宽时用 plainSubstrByWidth 截断并补 "…"。不这么做的话，
        // 加了节点之后某些语言（含中文）就会文字叠字 —— 属于「静默显示错误」，必须挡住。
        int rows = Math.min(MAX_ROWS, this.visibleNodes.size());
        for (int i = 0; i < rows; i++) {
            Upgrade node = this.visibleNodes.get(i);
            int level = this.menu.getData(PowerCoreMenu.DATA_LEVEL_0 + UpgradeTree.indexOf(node.id()));
            int rowY = y + ROW_Y + i * ROW_STEP;

            Component lv = Component.translatable("gui.voidcore.upgrade.lv", level, node.maxLevel());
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
        }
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
            int level = this.menu.getData(PowerCoreMenu.DATA_LEVEL_0 + UpgradeTree.indexOf(node.id()));
            boolean maxed = level >= node.maxLevel();
            button.active = !maxed;
            if (button instanceof UpgradeButton upgradeButton) {
                upgradeButton.setMaxed(maxed);
            }
            button.setMessage(upgradeLabel(node));
        }
    }

    /**
     * 每帧从服务端同步值刷新 6 个面按钮的配色（契约 §3.1）。
     *
     * <p>不本地预测模式：点击后等 {@code ContainerData} 回来再变色，
     * 这样「服务端拒绝（BE 已移除 / 绑定失效）」时不会出现界面骗人的情况。</p>
     */
    private void refreshSideButtons() {
        Direction[] sides = Direction.values();
        int count = Math.min(this.sideButtons.length, sides.length);
        for (int i = 0; i < count; i++) {
            Button button = this.sideButtons[i];
            if (button instanceof SideButton sideButton) {
                sideButton.setMode(this.menu.getSideMode(sides[i]));
            }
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
