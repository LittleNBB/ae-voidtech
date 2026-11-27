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
 * 发电核心 GUI 的绘制（PLAN §7.5）。
 *
 * <p>约束：只用原版 {@link GuiGraphics}（{@code fill}/{@code drawString}），不引入任何 GUI 库，
 * 也不新增贴图（PLAN §4.2 零 PNG）。布局全部是常量 + 相对 {@code leftPos/topPos} 的偏移，
 * 换分辨率/窗口尺寸也不会错位。</p>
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

    // ---- 布局常量（PLAN §7.5 布局表）----
    /** 面板底色 / 边框色。 */
    private static final int PANEL_BG = 0xFFC6C6C6;
    private static final int PANEL_BORDER = 0xFF8B8B8B;
    /** 联系度竖条：外框 (10,20)–(26,120)，纯原版填充，不需要贴图。 */
    private static final int BAR_X = 10;
    private static final int BAR_Y = 20;
    private static final int BAR_W = 16;
    private static final int BAR_H = 100;
    private static final int BAR_BG = 0xFF2B2B2B;
    /** 状态行 / 升级列表的左边距（竖条右侧）。 */
    private static final int COL_X = 34;
    private static final int COL_RIGHT = 168;
    private static final int STATUS_Y = 22;
    private static final int STATUS_STEP = 12;
    /**
     * 升级行几何（**M2-001-C2 重新排版**）。
     *
     * <p>节点表涨到 <b>9</b> 个（追加 {@code nuclear_input}），其中可升级 <b>7</b> 个
     * （{@code bandwidth} / {@code contact} / {@code output} / {@code ae_extract} /
     * {@code fluid_input} / {@code chemical_input} / {@code nuclear_input}；
     * {@code idle} / {@code module} 被 {@link UpgradeTree#isLocked} 过滤掉）；未装 Mekanism 时
     * 化学品节点被过滤掉 → 5 行。原布局（{@code ROW_Y=60}、{@code ROW_STEP=22}、
     * {@code MAX_ROWS=4}）只放得下 4 行，第 5~7 行会被 {@link #MAX_ROWS} 静默截断 —— 那正是
     * 之前修过的「节点不可达」bug，绝不能复现。</p>
     *
     * <p><b>单行只占 8 px</b>：节点名与 Lv <b>同一行并排</b>（名称在 {@code COL_X=34} 起，
     * Lv 右对齐到 {@code LV_RIGHT=104}，都在按钮左侧的空白里），所以行距不需要让出 18 px。</p>
     *
     * <p><b>为什么行距从 14 压到 12（7 行的硬约束核算）</b>：面板 176×166，下边框在 y=165；
     * 底部要先让出「面按钮带」{@code [SIDE_BTN_Y, SIDE_BTN_Y+12)} = {@code [149,161)}，
     * 所以升级按钮的底边必须 {@code <= 148}。单行按钮占 {@code [rowY-1, rowY-1+BTN_H)}，
     * 即底边 {@code rowY+15}（{@code BTN_H=16}）。末行 {@code rowY = ROW_Y + 6*ROW_STEP}：</p>
     * <ul>
     *   <li>{@code ROW_STEP=14}（旧值，6 行时够用）→ 末行 144、按钮底边 <b>159</b>，压进面按钮带；</li>
     *   <li>{@code ROW_STEP=13} → 末行 138、按钮底边 <b>153</b>，仍然越过 148；</li>
     *   <li>{@code ROW_STEP=12} → 末行 132、按钮底边 <b>147</b> ≤ 148 ✓（唯一可行值）。</li>
     * </ul>
     * <p>行首：60 / 72 / 84 / 96 / 108 / 120 / 132，共 {@code 6*12+8 = 80} px（文字），
     * 末行文字底边 {@code 132+8 = 140}，末行按钮 / 行底底边 <b>147</b>；
     * 面按钮带起点 {@code SIDE_BTN_Y=149}，两者**不重叠**（中间留 2 px）；
     * 面按钮占 {@code 149..160}，面板下边框在 {@code 165}，仍有 4 px 余量。分隔线仍在 {@code 56}，
     * 首行底色从 {@code rowY-2=58} 起，也不会盖住它。</p>
     *
     * <p><b>已知取舍</b>：{@code BTN_H=16 > ROW_STEP=12}，相邻行按钮纵向重叠 4 px
     * （旧的 14 行距也重叠 2 px，属既有行为）。重叠区最上层（后添加的控件）接收点击，
     * 所以点击仍落在<b>正确那一行</b>的按钮上；想彻底消除需要把 {@code BTN_H} 压到 12
     * 或把面板加高，两者都超出本次改动的范围。</p>
     */
    private static final int ROW_Y = 60;
    private static final int ROW_STEP = 12;
    private static final int ROW_BG = 0xFFB8B8B8;
    /** 行内 Lv 文字的右对齐基线：让「名称 ……… Lv 1/3」在同一行内读得顺，且不压按钮（按钮在 110）。 */
    private static final int LV_RIGHT = 104;
    /** 名称与 Lv 之间的最小间隔（px）：至少留 2 px，否则两个词会视觉上粘在一起。 */
    private static final int NAME_LV_GAP = 2;
    /** 截断省略号（原版字体里 "..." 宽 6 px，用它算可用宽度）。 */
    private static final String ELLIPSIS = "...";
    private static final int ELLIPSIS_WIDTH = 6;
    /**
     * 联系度百分比文字的 y 偏移。
     *
     * <p>原值是 {@code BAR_Y + BAR_H + 6 = 126}（竖条正下方），在 3 行布局时没问题。
     * 但升级列表把 y=60..147 的 x≥34 区域占满（7 行），而该文字从 x=8 起、宽约 56 px，
     * 会横向伸进升级列 —— 正好和第 N 行的节点名撞在一起。
     * 所以下移到全部升级行之下（末行 Lv 文字底边 140 / 按钮底边 147），作为面板左下角的状态行。</p>
     *
     * <p><b>M2-001-C1 再次调整</b>：面配置按钮行（见 {@link #SIDE_BTN_Y}）也落在同一条底部带里。
     * 底部只有 y=149..164 这 16 px，所以两列并排：左侧联系度（x=8，英文最坏约 76 px），
     * 右侧 6 个面按钮（x=90 起 77 px）。</p>
     *
     * <p><b>M2-001-C2 第 4 层（7 行）</b>：升级区涨到 7 行、末行按钮底边 147，按钮带起点下移到
     * {@code SIDE_BTN_Y=149}（12 px 高 → 占 149..160，距下边框 165 还有 4 px 余量）。
     * 于是本常量也跟着重算（{@code 155 → 150}）：8 px 高的文字要与 12 px 高的按钮纵向居中，
     * 偏移 = {@code 149 + (12-8)/2 = 151}，取 <b>150</b> 让文字上沿与按钮上沿对齐、底部留 1 px
     * （原值 155 是旧按钮带 y=151 的居中值，直接用会让文字底边 163 贴住下边框）。</p>
     */
    private static final int CONTACT_LABEL_Y = 150;
    /**
     * 几何上最多容纳的可见行数：{@code ROW_Y + (MAX_ROWS-1)*ROW_STEP + BTN_H - 1 <= SIDE_BTN_Y-1}
     * → {@code 60 + 6*12 + 15 = 147 <= 148} → <b>7</b>（8 行会是 {@code 144+15=159}，压进面按钮带）。
     *
     * <p>M2-001-C2 从 4 提到 6，第 4 层（{@code nuclear_input}）再提到 <b>7</b>：
     * 可升级节点数是 7（装 Mekanism）/ 5（未装，两个化学品节点都被过滤）。
     * 行数由「非锁定节点数」动态决定，此值只是防未来节点继续增加时画到面板外的上限；
     * 真被截断时 {@code init()} 里的 {@code LOGGER.warn} 会留痕，不会静默丢节点。</p>
     */
    private static final int MAX_ROWS = 7;

    // ---- 面配置按钮行（M2-001-C1 / SIDE_CONFIG_DESIGN §4.1 / §4.2）----------------------------
    //
    // 几何：面板 176×166，边框在 x=175 / y=165。升级列表吃掉 y=60..147（7 行、行距 12，
    // 末行按钮底边 147），底部剩 y=148..164。所以两列并排：
    //   左：联系度文字 x=8 起。原版字体最坏情况 "Contact: 100.0%" ≈ 76 px → 止于 x≈84。
    //   右：6 个面按钮 x=90 起，每格 12 宽 + 1 间隙 = 77 px → 90..167，右侧留 8 px 边距。
    // 高度 12（y=149..160，距下边框 165 共 4 px 余量）；文字 y=150，与按钮纵向居中。
    //
    // 为什么不放中间那条「状态区与升级区之间」的空档：那条带子被分隔线（y=56..57）
    // 与首行升级行底（y=58）夹住，实际只剩 8 px，塞不下可点击高度的按钮。
    /** 按钮行左边界（第一格）。90 起是为了让开左侧联系度文字（英文最坏约 76 px，止于 84）。 */
    private static final int SIDE_BTN_X = 90;
    /**
     * 按钮行上边界。
     *
     * <p><b>M2-001-C2 第 4 层：151 → 149</b>。7 行升级列表的末行按钮底边是
     * {@code ROW_Y + 6*ROW_STEP - 1 + BTN_H = 60+72-1+16 = 147}，所以按钮带必须从 148 之后起；
     * 取 149 留 1 px 间隙，同时 {@code 149+12=161} 仍在下边框 165 之内（4 px 余量）。</p>
     */
    private static final int SIDE_BTN_Y = 149;
    /** 单格宽：12 px 容下单字母（约 6 px）并留 3 px 左右内边距，6 格共 77 px。 */
    private static final int SIDE_BTN_W = 12;
    private static final int SIDE_BTN_H = 12;
    /** 格间距（相邻两格之间露出的面板底色宽度）。 */
    private static final int SIDE_BTN_GAP = 1;
    /** 三态配色（§4.2：DISABLED 灰 / INPUT 绿 / FE_OUTPUT 橙）。 */
    private static final int SIDE_COLOR_DISABLED = 0xFF9A9A9A;
    private static final int SIDE_COLOR_INPUT = 0xFF3FA34D;
    private static final int SIDE_COLOR_FE_OUTPUT = 0xFFD98B29;
    /** 格内文字：深色写在灰底上，白色写在绿/橙饱和底上（后者黑字可读性差）。 */
    private static final int SIDE_TEXT_ON_LIGHT = 0xFF2A2A2A;
    private static final int SIDE_TEXT_ON_SATURATED = 0xFFFFFFFF;
    /** 悬停高亮边框。 */
    private static final int SIDE_HOVER_BORDER = 0xFFFFFFFF;

    /** 升级按钮：右侧固定宽度，高度 16（原版按钮标准高度）。 */
    private static final int BTN_X = 110;
    private static final int BTN_W = 56;
    private static final int BTN_H = 16;
    private static final int TEXT_COLOR = 0x404040;
    private static final int TEXT_DIM = 0x707070;
    private static final int COLOR_DARK = 0xFF373737;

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
        // PLAN §7.5 取标准窗口尺寸。
        this.imageWidth = 176;
        this.imageHeight = 166;
    }

    // ---- 控件 -----------------------------------------------------------------------------

    /**
     * 建升级按钮：{@code id} = **真实节点下标**，点击只发 vanilla 按钮包
     * （{@link net.minecraft.client.multiplayer.MultiPlayerGameMode#handleInventoryButtonClick}）。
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
            Button button = Button.builder(upgradeLabel(node),
                            b -> this.onUpgradeClick(nodeIndex))
                    .bounds(this.leftPos + BTN_X, y - 1, BTN_W, BTN_H)
                    .build();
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
            Button button = new SideButton(bx, this.topPos + SIDE_BTN_Y, SIDE_BTN_W, SIDE_BTN_H,
                    sideShortName(side), side);
            this.sideButtons[i] = button;
            this.addRenderableWidget(button);
        }
    }

    /**
     * 单个面配置按钮：只覆盖绘制（三态配色），命中检测/点击/焦点仍走原版
     * {@link AbstractWidget}，所以不需要自己判 hitbox、不会出现「画的格和点不中的格错位」。
     *
     * <p>继承而不是用 {@code Button.builder}：{@code Button} 的默认背景是一张灰色贴图，
     * 而 §4.2 要求按钮本体就承担「灰 / 绿 / 橙」的状态显示。自绘 {@code fill} 就能满足，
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
                case INPUT -> SIDE_COLOR_INPUT;
                case FE_OUTPUT -> SIDE_COLOR_FE_OUTPUT;
                case DISABLED -> SIDE_COLOR_DISABLED;
            };
            int fg = this.mode == SideMode.DISABLED ? SIDE_TEXT_ON_LIGHT : SIDE_TEXT_ON_SATURATED;

            guiGraphics.fill(x, y, x + w, y + h, bg);
            // 1 px 边框：悬停变白，让玩家看得出哪格会被点中（这几格只有 12×12，光靠手感不够）。
            int border = isHoveredOrFocused() ? SIDE_HOVER_BORDER : COLOR_DARK;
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
     * 背景层（PLAN §7.5 布局表）：灰底 + 边框 + 联系度竖条（含刻度）+ 升级行底。
     *
     * <p>竖条高度按 {@code DATA_CONTACT}（千分比）自底向上填充，颜色随联系度由暗绿到亮绿；
     * 右侧每 25% 一根刻度线，肉眼即可读出当前百分比。</p>
     *
     * <p>升级行底的行数与按钮共用 {@link #visibleNodes}，保证背景条与按钮永远对齐。</p>
     */
    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // 面板底 + 四边细框（原版 GUI 风格，不依赖贴图）。
        guiGraphics.fill(x, y, x + this.imageWidth, y + this.imageHeight, PANEL_BG);
        guiGraphics.fill(x, y, x + this.imageWidth, y + 1, PANEL_BORDER);
        guiGraphics.fill(x, y + this.imageHeight - 1, x + this.imageWidth, y + this.imageHeight, PANEL_BORDER);
        guiGraphics.fill(x, y, x + 1, y + this.imageHeight, PANEL_BORDER);
        guiGraphics.fill(x + this.imageWidth - 1, y, x + this.imageWidth, y + this.imageHeight, PANEL_BORDER);

        // 联系度竖条：外框 → 槽 → 填充 → 刻度。
        guiGraphics.fill(x + BAR_X - 1, y + BAR_Y - 1,
                x + BAR_X + BAR_W + 1, y + BAR_Y + BAR_H + 1, COLOR_DARK);
        guiGraphics.fill(x + BAR_X, y + BAR_Y, x + BAR_X + BAR_W, y + BAR_Y + BAR_H, BAR_BG);
        int permille = Mth.clamp(this.menu.getData(PowerCoreMenu.DATA_CONTACT), 0, 1000);
        int filled = Math.round(BAR_H * (permille / 1000.0F));
        if (filled > 0) {
            guiGraphics.fill(x + BAR_X, y + BAR_Y + BAR_H - filled,
                    x + BAR_X + BAR_W, y + BAR_Y + BAR_H, contactColor(permille));
        }
        for (int i = 0; i <= 4; i++) {
            int tickY = y + BAR_Y + BAR_H - BAR_H * i / 4;
            guiGraphics.fill(x + BAR_X + BAR_W + 1, tickY, x + BAR_X + BAR_W + 5, tickY + 1, COLOR_DARK);
        }

        // 状态区与升级区的分隔线 + 升级行底（让文字/按钮有落点）。
        guiGraphics.fill(x + COL_X, y + STATUS_Y + STATUS_STEP * 3 - 2,
                x + COL_RIGHT, y + STATUS_Y + STATUS_STEP * 3 - 1, PANEL_BORDER);
        int rows = Math.min(MAX_ROWS, this.visibleNodes.size());
        for (int i = 0; i < rows; i++) {
            int rowY = y + ROW_Y + i * ROW_STEP;
            guiGraphics.fill(x + COL_X, rowY - 2, x + COL_RIGHT, rowY + BTN_H - 1, ROW_BG);
        }
    }

    /** 只画标题，跳过父类的「库存」标签（本菜单没有槽位，默认 y=72 会压到升级列表）。 */
    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        guiGraphics.drawString(this.font, this.title, this.titleLabelX, this.titleLabelY, TEXT_COLOR, false);
    }

    /**
     * 前景层：先刷新按钮文案（等级来自 ContainerData），再让父类画背景/控件，
     * 最后叠状态文字与升级列表文字。
     *
     * <p>文字放在 {@code super.render} 之后：{@code renderBg} 会整块填充底色，
     * 先画的话会被盖掉。</p>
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

        // 联系度百分比：4 行升级列表把竖条正下方（原 y=126）占掉了，见 CONTACT_LABEL_Y 注释。
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.contact",
                        String.format(Locale.ROOT, "%.1f", contact / 10.0)),
                x + 8, y + CONTACT_LABEL_Y, TEXT_COLOR, false);

        // 状态 3 行：AE/t、模式、投料速率。
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.ae_per_tick",
                        String.format(Locale.ROOT, "%.2f", aePerTickX100 / 100.0)),
                x + COL_X, y + STATUS_Y, TEXT_COLOR, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.mode", modeName(mode)),
                x + COL_X, y + STATUS_Y + STATUS_STEP, TEXT_COLOR, false);
        guiGraphics.drawString(this.font, Component.translatable("gui.voidcore.rate",
                        String.format(Locale.ROOT, "%.3f", emaMilli / 1000.0)),
                x + COL_X, y + STATUS_Y + STATUS_STEP * 2, TEXT_COLOR, false);

        // 升级列表：节点名 + Lv x/max **并排**在同一行（M2-001-C2 第 4 层的 7 行布局、行距 12）。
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
            guiGraphics.drawString(this.font, nameText, x + COL_X, rowY, TEXT_COLOR, false);
            guiGraphics.drawString(this.font, lv, x + lvX, rowY, TEXT_DIM, false);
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
            button.active = level < node.maxLevel();
            button.setMessage(upgradeLabel(node));
        }
    }

    /**
     * 每帧从服务端同步值刷新 6 个面按钮的配色（§4.2）。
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

    /** 模式 → 本地化名（ContainerData 里的 0/1/2 与 {@code PowerCoreMenu.MODE_*} 对应）。 */    private static Component modeName(int mode) {
        return switch (mode) {
            case PowerCoreMenu.MODE_AE -> Component.translatable("gui.voidcore.mode.ae");
            case PowerCoreMenu.MODE_FE -> Component.translatable("gui.voidcore.mode.fe");
            default -> Component.translatable("gui.voidcore.mode.offline");
        };
    }

    /** 联系度颜色：0‰ 暗绿 → 1000‰ 亮绿（纯 RGB 计算，不用贴图）。 */
    private static int contactColor(int permille) {
        int r = 0x40 + 0x80 * permille / 1000;
        int g = 0x80 + 0x70 * permille / 1000;
        return 0xFF000000 | (r << 16) | (g << 8) | 0x50;
    }
}
