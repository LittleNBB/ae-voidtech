package dev.voidcore.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.MatterInputConfiguration;
import dev.voidcore.logic.CrystalReturn;
import dev.voidcore.menu.CoreStatus;
import dev.voidcore.menu.UpgradeTreeMenu;
import dev.voidcore.modifier.ModifierCollector;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.StructureConstruction;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.client.ClientQueueState;
import dev.voidcore.upgrade.client.ClientTreeState;
import dev.voidcore.upgrade.client.TreeNodeState;
import dev.voidcore.upgrade.client.TreeNodeState.NodeState;
import dev.voidcore.upgrade.client.UpgradeEffectPreview;
import dev.voidcore.upgrade.layout.BuiltInTreeLayout;
import dev.voidcore.upgrade.layout.TreeLayout;
import dev.voidcore.upgrade.layout.TreeLayoutCache;
import dev.voidcore.upgrade.net.QueueAddRequestPayload;
import dev.voidcore.upgrade.net.QueueAutoResumeRequestPayload;
import dev.voidcore.upgrade.net.QueueMoveRequestPayload;
import dev.voidcore.upgrade.net.QueueRemoveRequestPayload;
import dev.voidcore.upgrade.net.UpgradeBuyRequestPayload;
import dev.voidcore.upgrade.net.MatterInputConfigurationRequestPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/** The three-page Void Upgrade Terminal. */
public class UpgradeTreeScreen extends AbstractContainerScreen<UpgradeTreeMenu> {

    // ---- 面板几何（由窗口决定；AE 的 176 是「物品容器」的硬规格，树画布不是容器）------------

    /** 面板最小 / 最大宽高（超出就夹取，避免小窗口画到屏幕外）。 */
    private static final int MIN_W = 200;
    private static final int MIN_H = 160;
    private static final int MAX_W = 420;
    private static final int MAX_H = 300;
    /** 面板与窗口边缘的留白。 */
    private static final int WINDOW_MARGIN = 12;
    /** 极小窗口下的硬下限（再小就连一行字都排不下）。 */
    private static final int HARD_MIN_W = 72;
    private static final int HARD_MIN_H = 64;

    /** 标题行高度（y 0..15）：标题 + 右侧缩放倍数。 */
    private static final int HEADER_H = 16;

    /** 底部提示行占用的高度。 */
    private static final int FOOTER_H = 15;

    // ---- 页签条（y 16..34）----------------------------------------------------------------

    /** 页签顶边（相对面板）：紧接标题行。 */
    private static final int TAB_Y = HEADER_H;
    /** 页签高度。可点范围始终是 {@code y 16..34}，视觉上的「未选中下移 2px」不改变命中。 */
    private static final int TAB_H = 18;
    /** 页签行左右内缩。 */
    private static final int TAB_PAD = 8;
    /** 两个页签之间的间距。 */
    private static final int TAB_GAP = 2;
    /** 「升级树」期望的最小宽度。 */
    private static final int TAB_MIN_TREE = 70;
    /** 「虚空核心的状态」期望的最小宽度。 */
    private static final int TAB_MIN_STATUS = 104;
    /** 「多方块建造」期望的最小宽度（比状态页窄一点：三个页签要一起装进同一行）。 */
    private static final int TAB_MIN_CONSTRUCTION = 84;
    /** 极窄窗口下每个页签的硬下限（低于它就只剩一个色块）。 */
    private static final int TAB_MIN_ABS = 20;
    /** 页签文字左右内缩（也是省略号的可用宽度来源）。 */
    private static final int TAB_TEXT_PAD = 4;

    /** 内容区起点（页签条下方留 1px）：树视口与状态体都从这里往下。 */
    private static final int CONTENT_TOP = 35;
    /** 状态页读数体的起点与底部留白。 */
    private static final int STATUS_BODY_TOP = 40;
    private static final int STATUS_BOTTOM_MARGIN = 8;
    /** 状态页的外框下限：至少装下标题行 + 页签条（{@code CONTENT_TOP}）+ 一点点读数。 */
    private static final int STRIP_BOTTOM = CONTENT_TOP + 5;
    /** 状态页读数体的左右内缩。 */
    private static final int STATUS_BODY_PAD = 8;


    private static final int VIEW_PAD = 4;
    private static final int TOOLBAR_H = 20;
    private static final int SIDE_WIDTH = 132;
    private static final int SIDE_THRESHOLD = 334;
    private static final double LAYER_STEP = 60.0D;
    private static final double LANE_STEP = 38.0D;
    private static final float MIN_ZOOM = 0.07F;
    private static final float MAX_ZOOM = 2.0F;
    private static final int FIT_MARGIN = 14;
    private static final float ZOOM_STEP = 1.12F;
    private static final double SCROLL_STEP = 24.0D;
    private static final int MOUSE_LEFT = 0;
    private static final int MOUSE_RIGHT = 1;

    private final QueuePanel queuePanel = new QueuePanel();
    private final UpgradeTreeInspector inspector = new UpgradeTreeInspector();
    private List<UpgradeTreeArtwork.Control> treeControls = List.of();
    private UpgradeTreeArtwork.Control progressButton;
    private UpgradeTreeArtwork.Control overviewButton;
    private UpgradeTreeArtwork.Control backButton;
    private UpgradeTreeArtwork.Control purchaseButton;
    private UpgradeTreeArtwork.Control enqueueButton;

    private float zoom = 1.0F;
    private double panX;
    private double panY;
    private boolean centered;
    private boolean pointerDown;
    private boolean panning;
    private double lastDragX;
    private double lastDragY;
    @Nullable
    private String pressedNode;
    @Nullable
    private String selectedId;
    private boolean compactDetails;
    @Nullable
    private NodeView hovered;

    private int observedChangeVersion = -1;
    private int frameEra = -1;
    private String layoutKey;
    private List<TreeLayout.NodeSpec> layoutSpecs = List.of();
    private List<UpgradeNode> layoutNodes = List.of();
    private List<UpgradeNode> appliedNodes = List.of();
    @Nullable
    private BuiltInTreeLayout.Match builtInLayout;
    @Nullable
    private TreeLayout.Result appliedResult;
    private Map<String, NodeView> layout = Map.of();
    private List<NodeView> drawOrder = List.of();
    private List<NodeView> eraMarkers = List.of();
    private List<TreeEdge> treeEdges = List.of();
    @Nullable
    private ClientQueueState.Snapshot queueSnapshot;
    private Set<String> queuedIds = Set.of();

    private record NodeView(UpgradeNode node, double worldX, double worldY, double radius, int slot) {
    }

    private record TreeEdge(NodeView parent, NodeView child, List<BuiltInTreeLayout.Point> bends,
                            boolean longEdge) {
    }

    /**
     * 当前页签。<b>切换页签绝不重建控件</b>（不调 {@code init} / {@code rebuildWidgets}）：
     * 重建会让两个页签的 {@code x/y} 重新算一遍，而玩家正按下的那个按钮对象会在手指底下消失，
     * 于是「点一下页签、界面闪一下、页签位置跳了 1px」这类问题必然出现。页签的矩形只在
     * {@link #ensureTabs} 里算一次，切页只改两个标志位。
     */
    private Tab activeTab = Tab.TREE;

    /** 页签枚举（视觉顺序 = 枚举顺序：升级树 → 核心状态 → 多方块建造）。 */
    private enum Tab {
        TREE,
        CORE_STATUS,
        CONSTRUCTION
    }

    /** 三个页签按钮（只为持有引用以便切换选中态，命中/键盘/叙述全走原版 Button）。 */
    @Nullable
    private TabButton tabTreeButton;
    @Nullable
    private TabButton tabStatusButton;
    @Nullable
    private TabButton tabConstructionButton;

    /** 状态页共用读数面板（终端与发电核心状态页用同一份实现）。 */
    private final CoreStatusPanel statusPanel = new CoreStatusPanel();

    /**
     * 第三页「多方块建造」的绘制与控件（终端专属）。
     *
     * <p>这里负责切页、传入结构读数，并通过现有菜单按钮协议发送操作。</p>
     */
    @Nullable
    private ConstructionPanel constructionPanel;

    private int footerX;
    private int footerY;
    private int footerW;

    public UpgradeTreeScreen(UpgradeTreeMenu menu, Inventory playerInventory, Component title) {
        super(menu, playerInventory, title);
        this.imageWidth = MIN_W;
        this.imageHeight = MIN_H;
        // 只在「新开一块终端」时清一次队列视图：服务端在开窗数据之后立刻跟一条队列包，
        // 所以清空是安全的（紧接着就会被填上）。绝不在切页 / 改窗口大小时清 ——
        // 那时不会再有包补发，清空等于把玩家的队列显示抹掉。
        ClientQueueState.clear();
    }

    // ---- 生命周期 -------------------------------------------------------------------------

    /**
     * 面板尺寸按窗口计算：树要尽量大的画布，但绝不超出窗口。
     *
     * <p><b>不再强制最小宽度溢出到屏幕外</b>：旧写法是 {@code clamp(width - 12, 200, 420)} ——
     * 窗口只有 320×240 时 200 宽、160 高还算得下，但更小的窗口（或大 GUI 缩放）下
     * 强制到 200 就会画到屏幕外，玩家看到的是「面板被切掉一块」。
     * 现在按「窗口能装多少就多少」，只有窗口本身大于首选最小值时才再夹到
     * {@link #MAX_W} / {@link #MAX_H}。</p>
     *
     * <p>必须在 {@code super.init()} <b>之前</b>写 {@code imageWidth/imageHeight}：
     * {@code AbstractContainerScreen.init()} 用它们算 {@code leftPos/topPos}，
     * 赋晚了就会出现「面板按新尺寸画、但整体位置还是按旧尺寸居中」的错位。</p>
     */
    @Override
    protected void init() {
        this.imageWidth = fitToWindow(this.width, MIN_W, MAX_W, HARD_MIN_W);
        this.imageHeight = fitToWindow(this.height, MIN_H, MAX_H, HARD_MIN_H);
        super.init();
        this.ensureTabs();
        this.finishPointer();
        this.mountTreeControls();
        // 调整窗口时重建按钮，保留已经打开的材料清单和滚动位置。
        if (this.constructionPanel == null) {
            this.constructionPanel = new ConstructionPanel(this.font);
        }
        this.constructionPanel.mount(this::addRenderableWidget, new ConstructionPanel.Actions() {
            @Override
            public void build(StructureConstruction.Target target) {
                UpgradeTreeScreen.this.sendBuildButton(buildButtonOf(target));
            }

            @Override
            public void preview(StructureConstruction.Target target, boolean refresh) {
                if (!refresh) {
                    UpgradeTreeScreen.this.menu.clearConstructionPreview();
                }
                UpgradeTreeScreen.this.sendBuildButton(previewButtonOf(target));
            }

            @Override
            public void stop() {
                UpgradeTreeScreen.this.sendBuildButton(UpgradeTreeMenu.STOP_CONSTRUCTION_BUTTON);
            }

            @Override
            public void configure(MatterInputConfiguration configuration) {
                UpgradeTreeScreen.this.menu.acceptMatterInputConfiguration(
                        UpgradeTreeScreen.this.menu.containerId, configuration);
                PacketDistributor.sendToServer(new MatterInputConfigurationRequestPayload(
                        UpgradeTreeScreen.this.menu.containerId, configuration));
            }

            @Override
            public void configurationModeChanged() {
                if (UpgradeTreeScreen.this.constructionPanel.owns(UpgradeTreeScreen.this.getFocused())) {
                    UpgradeTreeScreen.this.setFocused(null);
                }
            }
        });
        this.syncLayout();
        this.applyLayoutIfReady();
    }

    /**
     * 把首选尺寸夹进窗口：窗口装得下首选最小值时才用最小值，否则退到窗口内。
     *
     * <p>返回值<b>永不大于</b> {@code windowSize - WINDOW_MARGIN}：面板一旦比窗口还大，
     * 玩家看到的就是「面板被屏幕切掉一块」，而且 {@code leftPos/topPos} 会是负数 ——
     * 那会让点选判定与绘制一起错位。宁可面板小到只剩一条，也不让它越界。</p>
     *
     * @param windowSize 窗口边长（GUI 单位）
     * @param min        首选最小值
     * @param max        首选最大值
     * @param hardMin    硬下限（仍会被可用空间再夹一次）
     */
    private static int fitToWindow(int windowSize, int min, int max, int hardMin) {
        int avail = Math.max(1, windowSize - WINDOW_MARGIN);
        int upper = Math.min(avail, max);
        if (upper >= min) {
            return upper;
        }
        // 装不下首选最小值：退到可用空间，但不少于硬下限与可用空间中较小的那个。
        return Math.max(Math.min(hardMin, avail), upper);
    }

    /**
     * 建页签按钮（幂等：{@link #init} 每次窗口变化都会重新建，不能累积）。
     *
     * <p>三个页签的宽度只在这里算一次，切页不重算 —— 于是「切页时页签位置不动」是结构保证，
     * 而不是靠调用顺序凑出来的。</p>
     *
     * <p><b>三分页签的分配规则</b>：先各自要「最小宽度 + 字宽」，装得下就各取所需；
     * 装不下就按<b>期望宽度等比压缩</b>，再保证每块都不低于硬下限 {@link #TAB_MIN_ABS}。
     * 剩余像素全部给最后一块，所以三段永远首尾相接、不留缝（留缝在两段时无所谓，
     * 三段时那些缝会把可用宽度吃掉一两成）。</p>
     */
    private void ensureTabs() {
        Component treeLabel = Component.translatable("gui.voidcore.terminal.tab.tree");
        Component statusLabel = Component.translatable("gui.voidcore.terminal.tab.status");
        Component buildLabel = Component.translatable("gui.voidcore.terminal.tab.construction");

        int gaps = TAB_GAP * 2;
        int avail = Math.max(0, this.imageWidth - TAB_PAD * 2 - gaps);
        int[] desired = {
                Math.max(TAB_MIN_TREE, this.font.width(treeLabel) + 16),
                Math.max(TAB_MIN_STATUS, this.font.width(statusLabel) + 16),
                Math.max(TAB_MIN_CONSTRUCTION, this.font.width(buildLabel) + 16)
        };
        int[] widths = splitTabWidths(desired, avail);

        int y = this.topPos + TAB_Y;
        int treeX = this.leftPos + TAB_PAD;
        int statusX = treeX + widths[0] + TAB_GAP;
        int buildX = statusX + widths[1] + TAB_GAP;

        TabButton tree = new TabButton(treeX, y, widths[0], TAB_H, treeLabel, Tab.TREE);
        TabButton status = new TabButton(statusX, y, widths[1], TAB_H, statusLabel, Tab.CORE_STATUS);
        TabButton build = new TabButton(buildX, y, widths[2], TAB_H, buildLabel, Tab.CONSTRUCTION);
        this.tabTreeButton = tree;
        this.tabStatusButton = status;
        this.tabConstructionButton = build;
        this.addRenderableWidget(tree);
        this.addRenderableWidget(status);
        this.addRenderableWidget(build);
        this.applyTabSelection();
    }

    /**
     * 把 {@code avail} 像素分给三块页签（纯函数，便于看懂与复用）。
     *
     * <p>算法：总和装得下就各取所需；装不下按期望宽度等比压缩，再逐块抬到硬下限
     * {@link #TAB_MIN_ABS}（抬升用「从大块身上扣」的办法，保证总和不变），最后一块吃掉剩余像素。
     * 可用宽度小于 3×硬下限时退化成等分 —— 那种窗口下每块只剩几个像素，怎么分都只是色块，
     * 但不能出现负宽度（{@code fill/Button} 收到负宽会画出反向矩形）。</p>
     */
    private static int[] splitTabWidths(int[] desired, int avail) {
        int n = desired.length;
        int[] out = new int[n];
        int total = 0;
        for (int d : desired) {
            total += d;
        }
        if (total <= avail) {
            System.arraycopy(desired, 0, out, 0, n);
            out[n - 1] = desired[n - 1] + (avail - total);   // 余量给最后一块，不留缝
            return out;
        }
        if (avail < TAB_MIN_ABS * n) {
            for (int i = 0; i < n; i++) {
                out[i] = Math.max(0, avail / n);
            }
            out[n - 1] = Math.max(0, avail - out[0] - out[1]);
            return out;
        }
        int assigned = 0;
        for (int i = 0; i < n; i++) {
            out[i] = (int) Math.round((double) desired[i] * avail / total);
            assigned += out[i];
        }
        // 抬到硬下限：从最大的那块身上扣，直到能抬的都抬了（循环次数上限 = 块数²，n=3）。
        for (int i = 0; i < n; i++) {
            while (out[i] < TAB_MIN_ABS) {
                int donor = -1;
                for (int j = 0; j < n; j++) {
                    if (out[j] > TAB_MIN_ABS && (donor < 0 || out[j] > out[donor])) {
                        donor = j;
                    }
                }
                if (donor < 0) {
                    break;   // 已经没有可扣的：极窄窗口，就这样
                }
                out[donor]--;
                out[i]++;
            }
        }
        int sum = 0;
        for (int v : out) {
            sum += v;
        }
        out[n - 1] = Math.max(0, out[n - 1] + (avail - sum));   // 取整误差 + 余量都给最后一块
        return out;
    }

    /** 把「当前页签」同步到三个按钮的视觉选中态（只改标志位，不动矩形）。 */
    private void applyTabSelection() {
        if (this.tabTreeButton != null) {
            this.tabTreeButton.setSelected(this.activeTab == Tab.TREE);
        }
        if (this.tabStatusButton != null) {
            this.tabStatusButton.setSelected(this.activeTab == Tab.CORE_STATUS);
        }
        if (this.tabConstructionButton != null) {
            this.tabConstructionButton.setSelected(this.activeTab == Tab.CONSTRUCTION);
        }
    }

    /**
     * 切换页签：<b>只改状态</b>，不重建控件。
     *
     * <p>切换时主动收掉三样东西，否则会留下「上一页的残留」：</p>
     * <ul>
     *   <li>{@code panning} —— 拖树拖到一半去点页签，松手事件落到状态页上永远等不到；</li>
     *   <li>{@code hovered} —— 悬停节点属于树页，留在状态页会让 tooltip 鬼影出现在读数上；</li>
     *   <li>读数面板的命中区 —— 同理，避免上一帧的矩形继续吃鼠标。</li>
     * </ul>
     */
    private void setActiveTab(Tab tab) {
        if (this.activeTab == tab) {
            return;
        }
        this.activeTab = tab;
        this.finishPointer();
        this.hovered = null;
        if (tab != Tab.TREE) {
            this.treeControls.forEach(this::hideControl);
        }
        this.footerW = 0;
        if (this.statusPanel != null) {
            this.statusPanel.clearHovers();
        }
        // 建造页离开时释放控件焦点和本次材料快照。
        if (this.constructionPanel != null && tab != Tab.CONSTRUCTION) {
            // 屏幕级焦点也要放掉：{@code widget.setFocused(false)} 只动控件自己的标志位，
            // 屏幕的 {@code getFocused()} 仍然指着它 —— 键盘切页后按 Enter 会把事件送回
            // 那颗已经藏起来的按钮（原版分派第一步就查 getFocused）。只在这个前提下清，
            // 否则会把页签按钮的焦点一起清掉，Tab 导航就断了。
            if (this.constructionPanel.owns(this.getFocused())) {
                this.setFocused(null);
            }
            this.constructionPanel.hideWidgets();
            this.constructionPanel.closePreview();
            this.menu.clearConstructionPreview();
        }
        // 树的平移 / 缩放 / 队列一律不动：切页是「看另一块内容」，不是「重开终端」。
        this.applyTabSelection();
    }

    /**
     * 页签按钮：纯 fill 绘制（零 PNG），选中态压深底浅字、未选中态浅底深字。
     *
     * <p>继承 {@link Button} 而不是自绘命中区，是为了让<b>Tab / Shift+Tab 聚焦、
     * Enter / Space 触发、以及无障碍叙述</b>全部走原版 —— 那些行为都在
     * {@code AbstractButton#keyPressed} 与 {@code updateWidgetNarration} 里，
     * 自己重写一遍只会漏掉其中一半。切换页签本身不代表任何「动作」，
     * 所以只有可见的焦点框需要在这里补（见 {@code highlight}）。</p>
     */
    private final class TabButton extends Button {

        private boolean selected;

        TabButton(int x, int y, int width, int height, Component message, Tab tab) {
            super(x, y, width, height, message, b -> UpgradeTreeScreen.this.setActiveTab(tab),
                    DEFAULT_NARRATION);
            // 长标签（英文 "Void Core Status"）在窄窗口下会被截断：完整文案进 tooltip，
            // 玩家永远能看到它到底叫什么。
            int inner = width - TAB_TEXT_PAD * 2;
            if (UpgradeTreeScreen.this.font.width(message) > inner) {
                setTooltip(Tooltip.create(message));
            }
        }

        void setSelected(boolean selected) {
            this.selected = selected;
        }

        @Override
        protected void renderWidget(GuiGraphics guiGraphics, int mouseX, int mouseY,
                                    float partialTick) {
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 2) {
                return;
            }
            // 未选中：视觉面下移 2px（底边仍对齐），但**命中区不变** ——
            // 可点范围恒为 y..y+TAB_H，避免「看起来矮一截、点上方 2px 没反应」。
            int vy = this.selected ? y : y + 2;
            int vh = h - (this.selected ? 0 : 2);

            boolean highlight = isHoveredOrFocused();
            if (this.selected) {
                guiGraphics.fill(x, vy, x + w, vy + vh, VoidPalette.OUTLINE);
                guiGraphics.fill(x, vy, x + w, vy + 1, VoidPalette.HIGHLIGHT);
                if (highlight) {
                    // 选中态再加一圈高光描边：键盘焦点必须能看出来（否则 Tab 切页毫无反馈）。
                    guiGraphics.fill(x, vy + vh - 1, x + w, vy + vh, VoidPalette.HIGHLIGHT);
                    guiGraphics.fill(x, vy, x + 1, vy + vh, VoidPalette.HIGHLIGHT);
                    guiGraphics.fill(x + w - 1, vy, x + w, vy + vh, VoidPalette.HIGHLIGHT);
                }
            } else {
                guiGraphics.fill(x, vy, x + w, vy + vh, VoidPalette.SLOT);
                guiGraphics.fill(x, vy, x + w, vy + 1,
                        highlight ? VoidPalette.WHITE : VoidPalette.PANEL);
                if (highlight) {
                    guiGraphics.fill(x, vy, x + 1, vy + vh, VoidPalette.WHITE);
                    guiGraphics.fill(x + w - 1, vy, x + w, vy + vh, VoidPalette.WHITE);
                }
            }

            int fg = this.selected ? VoidPalette.HIGHLIGHT : VoidPalette.OUTLINE;
            String text = CoreStatusPanel.clip(UpgradeTreeScreen.this.font,
                    getMessage().getString(), Math.max(0, w - TAB_TEXT_PAD * 2));
            guiGraphics.drawCenteredString(UpgradeTreeScreen.this.font, Component.literal(text),
                    x + w / 2, vy + (vh - 8) / 2, fg);
        }
    }


    private void syncLayout() {
        int version = ClientTreeState.changeVersion();
        if (version == this.observedChangeVersion) {
            return;
        }
        this.observedChangeVersion = version;
        finishPointer();

        List<UpgradeNode> nodes = new ArrayList<>(ClientTreeState.snapshot().nodes());
        nodes.sort(Comparator.comparing(UpgradeNode::id));
        this.layoutNodes = List.copyOf(nodes);
        this.layoutSpecs = nodes.stream().map(node -> new TreeLayout.NodeSpec(
                node.id(), node.layer(), node.allPrereqIds(), radiusOf(node))).toList();
        this.layoutKey = TreeLayoutCache.key(this.layoutSpecs, LAYER_STEP, LANE_STEP);
        this.builtInLayout = BuiltInTreeLayout.match(this.layoutSpecs);
    }

    private static double radiusOf(UpgradeNode node) {
        if (node.isEraEntry() || node.kind() == UpgradeNode.Kind.ROOT) {
            return 15;
        }
        return switch (node.kind()) {
            case RULE -> 13;
            case SYSTEM, CONTENT -> 11;
            default -> 9;
        };
    }

    private void applyLayoutIfReady() {
        if (this.layoutKey == null || this.appliedNodes == this.layoutNodes) {
            return;
        }
        if (this.layoutSpecs.isEmpty()) {
            // Keep the camera and selection through temporary loss of the server snapshot.
            return;
        }
        TreeLayout.Result result = this.builtInLayout == null
                ? TreeLayoutCache.peek(this.layoutKey) : this.builtInLayout.layout();
        if (result == null) {
            TreeLayoutCache.request(this.layoutKey, this.layoutSpecs, LAYER_STEP, LANE_STEP);
            return;
        }

        Map<String, NodeView> views = new HashMap<>();
        for (int slot = 0; slot < this.layoutNodes.size(); slot++) {
            UpgradeNode node = this.layoutNodes.get(slot);
            TreeLayout.Pos position = result.byId().get(node.id());
            views.put(node.id(), new NodeView(node, position.x(), position.y(), position.radius(), slot));
        }
        this.layout = views;
        this.drawOrder = result.drawOrder().stream().map(pos -> views.get(pos.id())).toList();
        List<TreeEdge> edges = new ArrayList<>();
        for (NodeView child : this.drawOrder) {
            for (String id : child.node().allPrereqIds()) {
                NodeView parent = views.get(id);
                if (parent == null) {
                    continue;
                }
                List<BuiltInTreeLayout.Point> bends = this.builtInLayout == null
                        ? List.of() : this.builtInLayout.bends(id, child.node().id());
                boolean longEdge = child.node().layer() - parent.node().layer() > 1;
                edges.add(new TreeEdge(parent, child, bends, longEdge));
            }
        }
        this.treeEdges = List.copyOf(edges);
        this.eraMarkers = this.drawOrder.stream()
                .filter(view -> view.node().isEraEntry() || view.node().kind() == UpgradeNode.Kind.ROOT)
                .toList();
        this.queuedIds = Set.of();
        this.queueSnapshot = null;
        this.appliedNodes = this.layoutNodes;
        if (this.appliedResult != null && !this.appliedResult.byId().equals(result.byId())) {
            this.centered = false;
        }
        this.appliedResult = result;
        if (this.selectedId != null && !views.containsKey(this.selectedId)) {
            this.selectedId = null;
            this.compactDetails = false;
        }
        this.inspector.reset();
        this.pressedNode = null;
    }

    private void openProgressView() {
        if (!treeVisible()) {
            return;
        }
        this.frameEra = -1;
        int era = approximateEra();
        List<NodeView> candidates = this.drawOrder.stream()
                .filter(v -> stateOf(v.node()).isBuyable())
                .filter(v -> v.node().eraRank() == era || (era == 1 && v.node().eraRank() == 0)
                        || (v.node().isEraEntry() && v.node().eraRank() == era + 1))
                .toList();
        int layer;
        if (candidates.isEmpty()) {
            candidates = this.drawOrder.stream().filter(v -> v.node().eraRank() == era).toList();
            layer = candidates.isEmpty() ? this.drawOrder.getLast().node().layer()
                    : candidates.getLast().node().layer();
        } else {
            // Keep the focus near the furthest reachable row in the active era.
            layer = candidates.getLast().node().layer();
        }
        List<NodeView> row = candidates.isEmpty() ? List.of(this.drawOrder.getLast())
                : candidates.stream().filter(v -> v.node().layer() == layer).toList();
        double left = row.stream().mapToDouble(NodeView::worldX).min().orElse(0);
        double right = row.stream().mapToDouble(NodeView::worldX).max().orElse(0);
        float readableZoom = (float) ((viewRight() - viewLeft() - 54) / Math.max(50, right - left));
        this.compactDetails = false;
        this.zoom = Mth.clamp(readableZoom, 0.50F, 0.92F);
        double targetY = row.getFirst().worldY() - (viewBottom() - viewTop()) * 0.17D / this.zoom;
        focusAt((left + right) / 2.0D, targetY);
    }

    private void openOverview() {
        if (!treeVisible() || this.appliedResult == null) {
            return;
        }
        this.compactDetails = false;
        this.zoom = TreeLayout.fitZoom(this.appliedResult, viewRight() - viewLeft(),
                viewBottom() - viewTop(), FIT_MARGIN, MIN_ZOOM, MAX_ZOOM);
        focusAt((this.appliedResult.minX() + this.appliedResult.maxX()) / 2.0D,
                (this.appliedResult.minY() + this.appliedResult.maxY()) / 2.0D);
    }

    private void focusAt(double worldX, double worldY) {
        this.panX = -worldX * this.zoom;
        this.panY = -worldY * this.zoom;
        this.centered = true;
        clampCamera();
    }

    private void clampCamera() {
        if (this.appliedResult == null) {
            return;
        }
        // The camera can inspect the perimeter, but it cannot lose the graph off-screen.
        double marginX = Math.max(0, viewRight() - viewLeft()) * 0.32;
        double marginY = Math.max(0, viewBottom() - viewTop()) * 0.32;
        this.panX = Mth.clamp(this.panX, -this.appliedResult.maxX() * this.zoom - marginX,
                -this.appliedResult.minX() * this.zoom + marginX);
        this.panY = Mth.clamp(this.panY, -this.appliedResult.maxY() * this.zoom - marginY,
                -this.appliedResult.minY() * this.zoom + marginY);
    }

    private int viewLeft() {
        return this.leftPos + VIEW_PAD;
    }

    private int bodyTop() {
        return this.topPos + CONTENT_TOP + 2;
    }

    private int bodyRight() {
        return this.leftPos + this.imageWidth - VIEW_PAD;
    }

    private int viewTop() {
        return Math.min(viewBottom(), bodyTop() + TOOLBAR_H);
    }

    private int viewRight() {
        return sideInspector() && this.treeVisible() ? bodyRight() - SIDE_WIDTH - VIEW_PAD : bodyRight();
    }

    private int viewBottom() {
        return Math.max(bodyTop(), queueTop() - VIEW_PAD);
    }

    private int queueTop() {
        return this.topPos + this.imageHeight - FOOTER_H - queueDrawerHeight();
    }

    private boolean sideInspector() {
        return this.imageWidth >= SIDE_THRESHOLD;
    }

    private boolean compactInspector() {
        return !sideInspector() && this.compactDetails && selectedNode() != null && this.treeVisible();
    }

    private boolean inInspector(double mouseX, double mouseY) {
        if (!this.treeVisible() || (!sideInspector() && !compactInspector())) {
            return false;
        }
        int left = sideInspector() ? viewRight() + VIEW_PAD : viewLeft();
        return mouseX >= left && mouseX < bodyRight() && mouseY >= bodyTop() && mouseY < viewBottom();
    }

    private int queueDrawerHeight() {
        int available = this.imageHeight - CONTENT_TOP - FOOTER_H;
        if (!this.linkUsable() || compactInspector() || available < QueuePanel.TITLE_H + 4) {
            return 0;
        }
        int height = this.queuePanel.height(ClientQueueState.snapshot().items().size(),
                Math.max(QueuePanel.TITLE_H, available / 2));
        return height <= available ? height : 0;
    }

    private double viewCenterX() {
        return (viewLeft() + viewRight()) / 2.0D;
    }

    private double viewCenterY() {
        return (viewTop() + viewBottom()) / 2.0D;
    }

    private double toScreenX(double worldX) {
        return viewCenterX() + this.panX + worldX * this.zoom;
    }

    private double toScreenY(double worldY) {
        return viewCenterY() + this.panY + worldY * this.zoom;
    }

    private int screenX(NodeView view) {
        return (int) Math.round(toScreenX(view.worldX()));
    }

    private int screenY(NodeView view) {
        return (int) Math.round(toScreenY(view.worldY()));
    }

    private int pixelRadius(NodeView view) {
        return UpgradeTreeArtwork.trim((int) Math.round(view.radius() * this.zoom),
                UpgradeTreeArtwork.major(view.node()));
    }

    private boolean inViewport(double mouseX, double mouseY) {
        return !compactInspector() && mouseX >= viewLeft() && mouseX < viewRight()
                && mouseY >= viewTop() && mouseY < viewBottom();
    }

    private void zoomAt(double mouseX, double mouseY, float factor) {
        float next = Mth.clamp(this.zoom * factor, MIN_ZOOM, MAX_ZOOM);
        if (next != this.zoom) {
            double ratio = next / (double) this.zoom;
            this.panX = mouseX - viewCenterX() - (mouseX - viewCenterX() - this.panX) * ratio;
            this.panY = mouseY - viewCenterY() - (mouseY - viewCenterY() - this.panY) * ratio;
            this.zoom = next;
            clampCamera();
        }
    }

    @Nullable
    private NodeView selectedNode() {
        return this.selectedId == null ? null : this.layout.get(this.selectedId);
    }

    private void selectNode(NodeView view, boolean openInspector) {
        if (!view.node().id().equals(this.selectedId)) {
            this.inspector.reset();
        }
        this.selectedId = view.node().id();
        this.compactDetails = openInspector && !sideInspector();
        layoutTreeControls();
    }

    private void locateNode(String id) {
        NodeView view = this.layout.get(id);
        if (view == null) {
            return;
        }
        selectNode(view, false);
        this.zoom = Math.max(this.zoom, 0.78F);
        focusAt(view.worldX(), view.worldY());
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (this.activeTab != Tab.TREE) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        layoutTreeControls();
        if (button == MOUSE_LEFT && drawerInteractive() && queueDrawerHeight() > 0) {
            var hit = this.queuePanel.hitAt(mouseX, mouseY, this.leftPos, queueTop(),
                    this.imageWidth, queueDrawerHeight(), ClientQueueState.snapshot().items());
            if (hit != null) {
                handleQueueHit(hit);
                return true;
            }
        }
        if (this.treeVisible() && inInspector(mouseX, mouseY) && button == MOUSE_LEFT) {
            if (this.inspector.toggleAt(mouseX, mouseY)) {
                return true;
            }
            String prerequisite = this.inspector.linkAt(mouseX, mouseY);
            if (prerequisite != null) {
                locateNode(prerequisite);
                return true;
            }
        }
        if (this.treeVisible() && inViewport(mouseX, mouseY)) {
            if (button == MOUSE_LEFT) {
                this.setFocused(null);
                NodeView view = nodeAt(mouseX, mouseY);
                this.pressedNode = view == null ? null : view.node().id();
                this.pointerDown = true;
                this.panning = false;
                this.lastDragX = mouseX;
                this.lastDragY = mouseY;
                return true;
            }
            if (button == MOUSE_RIGHT) {
                NodeView view = nodeAt(mouseX, mouseY);
                if (view != null) {
                    tryQueue(view.node());
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == MOUSE_LEFT && this.pointerDown) {
            if (!treeVisible() || compactInspector()) {
                finishPointer();
                return true;
            }
            double dx = mouseX - this.lastDragX;
            double dy = mouseY - this.lastDragY;
            if (this.panning || dx * dx + dy * dy >= 9) {
                this.panning = true;
                this.panX += dx;
                this.panY += dy;
                this.lastDragX = mouseX;
                this.lastDragY = mouseY;
                clampCamera();
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == MOUSE_LEFT && this.pointerDown) {
            if (!this.panning && this.pressedNode != null && treeVisible()) {
                NodeView view = nodeAt(mouseX, mouseY);
                if (view != null && view.node().id().equals(this.pressedNode)) {
                    selectNode(view, true);
                }
            }
            finishPointer();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void finishPointer() {
        this.pointerDown = false;
        this.panning = false;
        this.pressedNode = null;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (this.activeTab == Tab.CONSTRUCTION && this.constructionPanel != null) {
            // 材料清单开着时滚材料行；否则滚结构卡列表（矮窗口下第三张卡靠它才能到达）。
            // 两个分支共用这一个入口，且都在树页的缩放/拖动之前返回 —— 不干扰那些手势。
            if (this.constructionPanel.scrollMaterials(mouseX, mouseY, scrollY)
                    || this.constructionPanel.scrollCards(mouseX, mouseY, scrollY)) {
                return true;
            }
        }
        if (inInspector(mouseX, mouseY)) {
            this.inspector.scroll(scrollY);
            return true;
        }
        if (!treeVisible() || !inViewport(mouseX, mouseY)) {
            return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
        }
        if (scrollY == 0) {
            return true;
        }
        if (hasControlDown()) {
            this.panY += scrollY * SCROLL_STEP;
            clampCamera();
        } else if (hasShiftDown()) {
            this.panX += scrollY * SCROLL_STEP;
            clampCamera();
        } else {
            zoomAt(mouseX, mouseY, scrollY > 0 ? ZOOM_STEP : 1.0F / ZOOM_STEP);
        }
        return true;
    }

    @Nullable
    private NodeView nodeAt(double mouseX, double mouseY) {
        if (!inViewport(mouseX, mouseY)) {
            return null;
        }
        NodeView best = null;
        double bestDist = Double.POSITIVE_INFINITY;
        for (NodeView view : this.drawOrder) {
            double dx = mouseX - screenX(view);
            double dy = mouseY - screenY(view);
            int radius = pixelRadius(view) + 1;
            double distance = dx * dx + dy * dy;
            if (distance <= radius * radius && distance < bestDist) {
                best = view;
                bestDist = distance;
            }
        }
        return best;
    }


    /**
     * 建造页的按钮动作：<b>只发一个原版菜单按钮包</b>。
     *
     * <p>用 {@code minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id)}
     * 而不是自建网络包：这是原版给「GUI 里的按钮」准备的那条路（{@code ServerboundContainerButtonClickPacket}），
     * 服务端在 {@code AbstractContainerMenu#clickMenuButton} 里按 id 分派。好处是<b>空连接安全</b>
     * —— {@code gameMode} 为 null 时这里直接返回，不会像自建包那样在单人/断线时抛。</p>
     *
     * <p>客户端<b>不做任何乐观更新</b>：按钮状态只反映 {@code getConstructionProgress()} 与结构报告，
     * 服务端拒绝时界面停在原状，不会出现「显示在建、其实没建」。</p>
     *
     * @param buttonId {@link UpgradeTreeMenu#BUILD_SPHERE_BUTTON}（0）/
     *                 {@link UpgradeTreeMenu#BUILD_RING_BUTTON}（1）/
     *                 {@link UpgradeTreeMenu#STOP_CONSTRUCTION_BUTTON}（2）/
     *                 {@link UpgradeTreeMenu#PREVIEW_SPHERE_BUTTON}（3）/
     *                 {@link UpgradeTreeMenu#PREVIEW_RING_BUTTON}（4）/
     *                 {@link UpgradeTreeMenu#BUILD_WEAVING_RING_BUTTON}（5）/
     *                 {@link UpgradeTreeMenu#PREVIEW_WEAVING_RING_BUTTON}（6）
     */
    private void sendBuildButton(int buttonId) {
        if (this.minecraft == null || this.minecraft.gameMode == null) {
            return;
        }
        this.minecraft.gameMode.handleInventoryButtonClick(this.menu.containerId, buttonId);
    }


    /**
     * 建造目标 → 菜单按钮 id（<b>显式三分支</b>）。
     *
     * <p>旧写法是 {@code target == RING ? RING : SPHERE}：加第三个目标后，
     * 编织环会静默发成「建造球体」的按钮 —— 服务端照做，玩家在世界里看到的是球体在动，
     * 而界面什么错也没报。穷举 switch 让「新增目标」变成编译错误。</p>
     */
    private static int buildButtonOf(StructureConstruction.Target target) {
        return switch (target) {
            case SPHERE -> UpgradeTreeMenu.BUILD_SPHERE_BUTTON;
            case RING -> UpgradeTreeMenu.BUILD_RING_BUTTON;
            case WEAVING_RING -> UpgradeTreeMenu.BUILD_WEAVING_RING_BUTTON;
        };
    }

    /** 材料预演目标 → 菜单按钮 id（同上，显式三分支）。 */
    private static int previewButtonOf(StructureConstruction.Target target) {
        return switch (target) {
            case SPHERE -> UpgradeTreeMenu.PREVIEW_SPHERE_BUTTON;
            case RING -> UpgradeTreeMenu.PREVIEW_RING_BUTTON;
            case WEAVING_RING -> UpgradeTreeMenu.PREVIEW_WEAVING_RING_BUTTON;
        };
    }


    private void handleQueueHit(QueuePanel.Hit hit) {
        int generation = ClientTreeState.snapshot().generation();
        switch (hit.kind()) {
            case TOGGLE -> this.queuePanel.setExpanded(!this.queuePanel.expanded());
            case CASCADE_REMOVE -> PacketDistributor.sendToServer(
                    new dev.voidcore.upgrade.net.QueueCascadeRemoveRequestPayload(
                            generation, toResourceLocation(hit.nodeId())));
            case REMOVE -> PacketDistributor.sendToServer(
                    new QueueRemoveRequestPayload(generation, toResourceLocation(hit.nodeId())));
            case RESUME -> PacketDistributor.sendToServer(new QueueAutoResumeRequestPayload(generation));
            case MOVE_UP, MOVE_DOWN -> PacketDistributor.sendToServer(
                    new QueueMoveRequestPayload(generation, toResourceLocation(hit.nodeId()), hit.delta()));
        }
    }

    private void tryBuy(UpgradeNode node) {
        if (this.minecraft == null || this.minecraft.gameMode == null || !treeVisible()
                || !stateOf(node).isBuyable()) {
            return;
        }
        PacketDistributor.sendToServer(new UpgradeBuyRequestPayload(ClientTreeState.snapshot().generation(),
                toResourceLocation(node.id()), levelOf(node)));
    }

    private void tryQueue(UpgradeNode node) {
        if (this.minecraft == null || this.minecraft.gameMode == null || !treeVisible()
                || !queueAllowed(stateOf(node)) || isQueued(node)) {
            return;
        }
        PacketDistributor.sendToServer(new QueueAddRequestPayload(ClientTreeState.snapshot().generation(),
                toResourceLocation(node.id())));
    }

    private static boolean queueAllowed(NodeState state) {
        return state != NodeState.MAXED && state != NodeState.UNREACHABLE;
    }

    private static ResourceLocation toResourceLocation(String id) {
        return id.indexOf(':') >= 0 ? ResourceLocation.parse(id)
                : ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, id);
    }

    private boolean isQueued(UpgradeNode node) {
        var current = ClientQueueState.snapshot();
        if (this.queueSnapshot != current) {
            Set<String> ids = new HashSet<>();
            for (var item : current.items()) {
                ids.add(item.nodeId());
            }
            this.queueSnapshot = current;
            this.queuedIds = ids;
        }
        return this.queuedIds.contains(node.id());
    }

    private int levelOf(UpgradeNode node) {
        return levelOfSlotOf(node.id());
    }

    private int levelOfSlotOf(String nodeId) {
        NodeView view = this.layout.get(nodeId);
        return view == null ? 0 : this.menu.levelOfSlot(view.slot());
    }

    private int approximateEra() {
        if (this.frameEra < 0) {
            this.frameEra = TreeNodeState.approximateEra(this.appliedNodes, this::levelOfSlotOf);
        }
        return this.frameEra;
    }

    private NodeState stateOf(UpgradeNode node) {
        return TreeNodeState.stateOf(node, this::levelOfSlotOf, approximateEra(),
                this.menu.getCoreStatus().eraThreeContactAdmitted());
    }

    /**
     * 背景层：AE 六步面板 → 标题 → （树页：视口 + 连线 + 节点 + 抽屉 + 提示）
     * （状态页：共享读数面板）。
     *
     * <p><b>外框只有一层，高度跟着当前页签走</b>：树页要完整画布，所以外框 = {@code imageHeight}；
     * 状态页的读数读完就结束，外框收缩到「标题 + 页签 + 读数 + 底部留白」为止
     * （{@link #activeFrameHeight()}）。旧写法先用满高画一层框、再在内部画第二层带描边的小面板，
     * 结果是状态页下半截留一大块空白 + 一圈多余的边框，看起来像「面板没画完」。</p>
     *
     * <p>页签按钮不在这里画 —— 它们是 {@code addRenderableWidget} 的子控件，由
     * {@code AbstractContainerScreen.render} 在 {@code renderBg} 之后统一绘制。
     * 所以这里只负责「面板 + 标题 + 内容」，页签永远压在内容之上。</p>
     */
    @Override
    protected void renderBg(GuiGraphics guiGraphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        // 建造页：先把本帧状态灌进面板（据此决定按钮能不能按、要不要状态行），再取外框高度、
        // 再摆几何 —— 顺序不能反：状态行要不要出现会改变外框高度，而外框高度决定按钮的纵向位置
        // 与「越界就藏起来」这条判断。
        if (this.activeTab == Tab.CONSTRUCTION && this.constructionPanel != null) {
            boolean live = this.linkUsable();
            if (!live) {
                this.menu.clearConstructionPreview();
            }
            this.constructionPanel.update(live, this.menu.getCoreStatus(),
                    this.menu.getConstructionProgress(), this.menu.getConstructionPreview(),
                    this.menu.matterInputConfiguration());
        }
        int frameH = this.activeFrameHeight();
        if (this.activeTab == Tab.CONSTRUCTION && this.constructionPanel != null) {
            this.constructionPanel.layout(x, y, this.imageWidth, frameH);
        }

        // 1) 面板：07:156-180 六步（右侧无阴影，别"修正"成对称）。高度 = 当前页签的实际高度。
        VoidPalette.drawPanel(guiGraphics, x, y, this.imageWidth, frameH);

        // 2) 标题行（y 0..15）：标题 + 树页专属的缩放倍数。
        //
        //    标题与菜单标题同源（gui.voidcore.terminal.title），所以玩家在窗框标题里
        //    看到的字与本行完全一致，不会出现「两个不同的名字」。
        Component title = Component.translatable("gui.voidcore.terminal.title");
        int titleMax = this.imageWidth - 16;
        if (this.treeVisible()) {
            // 缩放倍数只在树页有意义；状态页与建造页画它是纯噪音。
            String zoomText = String.format(Locale.ROOT, "%.2fx", this.zoom);
            titleMax = this.imageWidth - 16 - this.font.width(zoomText) - 4;
            guiGraphics.drawString(this.font, zoomText,
                    x + this.imageWidth - 6 - this.font.width(zoomText), y + 5,
                    VoidPalette.OUTLINE, false);
        }
        String titleText = CoreStatusPanel.clip(this.font, title.getString(), Math.max(0, titleMax));
        if (!titleText.isEmpty()) {
            guiGraphics.drawString(this.font, titleText, x + 8, y + 5, VoidPalette.OUTLINE, false);
        }

        switch (this.activeTab) {
            case TREE -> {
                renderTreeBody(guiGraphics, mouseX, mouseY);
                renderFooter(guiGraphics);
            }
            case CORE_STATUS -> renderStatusBody(guiGraphics);
            case CONSTRUCTION -> renderConstructionBody(guiGraphics);
        }
    }

    /**
     * 建造页主体。
     *
     * <p><b>链路不可用就只画连接提示</b>（与树页、读数页同一句文案，走
     * {@link CoreStatusPanel#noticeComponent}）：此时两条结构报告都是占位值，
     * 画出两张「检测中」的卡等于描述一个不存在的对象；三颗按钮也已经由
     * {@link ConstructionPanel#update} 全部禁用。</p>
     */
    private void renderConstructionBody(GuiGraphics guiGraphics) {
        ConstructionPanel panel = this.constructionPanel;
        if (panel == null) {
            return;
        }
        CoreStatus status = this.menu.getCoreStatus();
        if (!this.linkUsable()) {
            panel.renderNotice(guiGraphics, status.connection());
            return;
        }
        panel.render(guiGraphics, status, this.menu.getConstructionProgress());
    }

    /**
     * 当前页签的外框高度。
     *
     * <p>树页恒为 {@code imageHeight}（画布越大越好）。状态页 = 标题/页签区（{@value #STATUS_BODY_TOP}）
     * + 读数内容高 + 底部留白（{@value #STATUS_BOTTOM_MARGIN}），并封顶在 {@code imageHeight} ——
     * 窗口小到读数放不下时框仍是整块，内容自己按宽度/高度截断，绝不让框超出屏幕上留给它的区域。</p>
     */
    private int activeFrameHeight() {
        if (this.activeTab == Tab.TREE) {
            return this.imageHeight;
        }
        if (this.activeTab == Tab.CONSTRUCTION && this.constructionPanel != null) {
            int wanted = this.constructionPanel.frameHeight();
            int min = Math.min(this.imageHeight, STRIP_BOTTOM);
            return Math.clamp(wanted, min, this.imageHeight);
        }
        CoreStatus status = this.menu.getCoreStatus();
        boolean notReady = status.connection() == CoreStatus.Connection.CORE_NOT_READY;
        CoreStatusPanel.Density density = statusDensity(status, notReady);
        int content = this.statusPanel.height(status, density, notReady, status.hasReadings());
        int wanted = STATUS_BODY_TOP + content + STATUS_BOTTOM_MARGIN;
        // 下限保证「标题 + 页签 + 至少一行读数」都能装下（且不超出面板本身），
        // 上限是树页的完整高度。
        int min = Math.min(this.imageHeight, STRIP_BOTTOM);
        return Math.clamp(wanted, min, this.imageHeight);
    }

    /** 优先使用宽版读数，在核心状态页高度不足时收紧排版。 */
    private CoreStatusPanel.Density statusDensity(CoreStatus status, boolean notReady) {
        int w = Math.max(0, this.imageWidth - STATUS_BODY_PAD * 2);
        int available = this.imageHeight - STATUS_BODY_TOP - STATUS_BOTTOM_MARGIN;
        return w >= CoreStatusPanel.WIDE_MIN_WIDTH
                && this.statusPanel.height(status, CoreStatusPanel.Density.WIDE, notReady, status.hasReadings())
                        <= available
                ? CoreStatusPanel.Density.WIDE
                : CoreStatusPanel.Density.COMPACT;
    }

    /** 树页主体：链路提示 + 视口底 + 树本体 + 队列抽屉。 */

    private void mountTreeControls() {
        this.progressButton = addRenderableWidget(new UpgradeTreeArtwork.Control(this.font,
                text("progress"), false, button -> openProgressView()));
        this.overviewButton = addRenderableWidget(new UpgradeTreeArtwork.Control(this.font,
                text("overview"), false, button -> openOverview()));
        this.backButton = addRenderableWidget(new UpgradeTreeArtwork.Control(this.font,
                text("back"), false, button -> {
                    this.compactDetails = false;
                    this.inspector.reset();
                    layoutTreeControls();
                }));
        this.purchaseButton = addRenderableWidget(new UpgradeTreeArtwork.Control(this.font,
                text("purchase"), true, button -> {
                    NodeView view = selectedNode();
                    if (view != null && treeVisible()) {
                        tryBuy(view.node());
                    }
                }));
        this.enqueueButton = addRenderableWidget(new UpgradeTreeArtwork.Control(this.font,
                text("enqueue"), false, button -> {
                    NodeView view = selectedNode();
                    if (view != null && treeVisible()) {
                        tryQueue(view.node());
                    }
                }));
        this.treeControls = List.of(this.progressButton, this.overviewButton, this.backButton,
                this.purchaseButton, this.enqueueButton);
    }

    private static Component text(String key, Object... args) {
        return Component.translatable("gui.voidcore.tree.ui." + key, args);
    }

    private void hideControl(UpgradeTreeArtwork.Control control) {
        control.visible = false;
        control.active = false;
        if (getFocused() == control) {
            setFocused(null);
        }
    }

    private void layoutTreeControls() {
        if (!treeVisible() || viewBottom() - bodyTop() < 19) {
            this.treeControls.forEach(this::hideControl);
            return;
        }
        boolean compact = compactInspector();
        int toolbarY = bodyTop() + 3;
        if (compact) {
            this.backButton.place(viewLeft() + 5, toolbarY,
                    Math.min(bodyRight() - viewLeft() - 10, this.font.width(this.backButton.getMessage()) + 14),
                    true, null);
            hideControl(this.progressButton);
            hideControl(this.overviewButton);
        } else {
            hideControl(this.backButton);
            int budget = viewRight() - viewLeft() - 12;
            int progressWidth = Math.min(this.font.width(this.progressButton.getMessage()) + 14, budget / 2);
            int overviewWidth = Math.min(this.font.width(this.overviewButton.getMessage()) + 14,
                    budget - progressWidth);
            this.progressButton.place(viewLeft() + 5, toolbarY, progressWidth, true, null);
            this.overviewButton.place(viewLeft() + 9 + progressWidth, toolbarY, overviewWidth, true, null);
        }

        NodeView view = selectedNode();
        if (view == null || (!compact && !sideInspector()) || !roomForActions()) {
            hideControl(this.purchaseButton);
            hideControl(this.enqueueButton);
            return;
        }

        UpgradeNode node = view.node();
        NodeState state = stateOf(node);
        boolean queued = isQueued(node);
        int x = (compact ? viewLeft() : viewRight() + VIEW_PAD) + 6;
        int y = viewBottom() - UpgradeTreeInspector.ACTIONS + 4;
        int width = bodyRight() - x - 6;
        int half = (width - 4) / 2;
        Component status = UpgradeNodeDetails.statusOf(state, false);
        this.purchaseButton.place(x, y, half, state.isBuyable(), state.isBuyable() ? null : status);
        this.enqueueButton.setMessage(text(queued ? "queued" : "enqueue"));
        this.enqueueButton.place(x + half + 4, y, width - half - 4,
                queueAllowed(state) && !queued, queueAllowed(state) ? null : status);
        if (getFocused() == this.purchaseButton && !this.purchaseButton.active
                || getFocused() == this.enqueueButton && !this.enqueueButton.active) {
            setFocused(null);
        }
    }

    private boolean roomForActions() {
        return viewBottom() - bodyTop() >= UpgradeTreeInspector.HEADER + UpgradeTreeInspector.ACTIONS + 12;
    }

    private void renderTreeBody(GuiGraphics g, int mouseX, int mouseY) {
        int left = viewLeft();
        int top = bodyTop();
        int bottom = viewBottom();
        boolean visible = treeVisible();
        if (bottom > top) {
            if (!visible) {
                UpgradeTreeArtwork.frame(g, left, top, bodyRight(), bottom, UpgradeTreeArtwork.CANVAS);
                drawCenteredNotice(g, blockedMessage());
            } else {
                if (!compactInspector()) {
                    renderCanvas(g);
                }
                if (compactInspector() || sideInspector()) {
                    NodeView view = selectedNode();
                    UpgradeNode node = view == null ? null : view.node();
                    UpgradeNodeDetails.Detail details = node == null ? null
                            : UpgradeNodeDetails.describe(node, approximateEra(), this::levelOfSlotOf, this::nodeById,
                                    this.menu.getCoreStatus().eraThreeContactAdmitted());
                    int inspectorLeft = sideInspector() ? viewRight() + VIEW_PAD : left;
                    this.inspector.render(g, this.font, inspectorLeft, top, bodyRight(), bottom,
                            compactInspector(), node != null && roomForActions(),
                            node, details, mouseX, mouseY, this::previewEffect);
                }
            }
        }
        int height = queueDrawerHeight();
        if (drawerInteractive() && height > 0) {
            var queue = ClientQueueState.snapshot();
            this.queuePanel.render(g, this.font, this.leftPos, queueTop(), this.imageWidth, height,
                    queue.items(), queue.action(), queue.pauseReason(), queue.limit(),
                    queue.autoResearchPaused(), mouseX, mouseY);
        }
    }

    private UpgradeEffectPreview previewEffect(UpgradeNode node, String factor) {
        CoreStatus status = this.menu.getCoreStatus();
        var modules = ModifierCollector.moduleContributions(
                FormationState.fromId(status.sphere().stateId()) == FormationState.FORMED,
                FormationState.fromId(status.ring().stateId()) == FormationState.FORMED,
                CoreStatusPanel.weavingRingActive(status),
                CrystalReturn.weavingBonusRatio(status.weavingInvested(), status.weavingTarget(),
                        status.weavingContactBonus()));
        return UpgradeEffectPreview.compare(node, factor, this.appliedNodes, this::levelOfSlotOf, modules);
    }

    @Nullable
    private UpgradeNode nodeById(String id) {
        NodeView result = this.layout.get(id);
        return result == null ? null : result.node();
    }

    private void renderCanvas(GuiGraphics g) {
        int left = viewLeft();
        int right = viewRight();
        int top = viewTop();
        int bottom = viewBottom();
        UpgradeTreeArtwork.frame(g, left, bodyTop(), right, bottom, UpgradeTreeArtwork.SURFACE);
        if (this.overviewButton.visible) {
            Component era = eraLabel(approximateEra());
            int space = right - this.overviewButton.getX() - this.overviewButton.getWidth() - 14;
            if (this.font.width(era) <= space) {
                g.drawString(this.font, era, right - 7 - this.font.width(era),
                        bodyTop() + 6, UpgradeTreeArtwork.SECONDARY, false);
            }
        }
        if (right <= left || bottom <= top) {
            return;
        }
        g.enableScissor(left, top, right, bottom);
        try {
            UpgradeTreeArtwork.field(g, left, top, right, bottom,
                    (int) Math.round(toScreenX(0)), (int) Math.round(toScreenY(0)));
            drawEraGuides(g, left, top, right, bottom);
            drawEdges(g);
            drawNodes(g, left, top, right, bottom);
        } finally {
            g.disableScissor();
        }
    }

    private static Component eraLabel(int era) {
        String ordinal = switch (era) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            default -> Integer.toString(era);
        };
        return text("era", ordinal);
    }

    private void drawEraGuides(GuiGraphics g, int left, int top, int right, int bottom) {
        for (NodeView marker : this.eraMarkers) {
            int y = screenY(marker) + pixelRadius(marker) + 6;
            if (y < top + 5 || y > bottom - 6) {
                continue;
            }
            int era = Math.max(1, marker.node().eraRank());
            Component label = eraLabel(era);
            int x = left + 6;
            int width = this.font.width(label) + 10;
            if (x + width >= right - 6) {
                continue;
            }
            g.fill(left + 1, y + 4, right - 1, y + 5, UpgradeTreeArtwork.SEAM);
            g.fill(x, y - 2, x + width, y + 11, UpgradeTreeArtwork.SURFACE);
            g.fill(x, y - 2, x + 1, y + 11, era <= approximateEra()
                    ? UpgradeTreeArtwork.OWNED : UpgradeTreeArtwork.LOCKED);
            g.drawString(this.font, label, x + 5, y, UpgradeTreeArtwork.SECONDARY, false);
        }
    }

    private void drawEdges(GuiGraphics g) {
        NodeView focus = this.hovered != null ? this.hovered : selectedNode();
        for (TreeEdge edge : this.treeEdges) {
            boolean lit = levelOf(edge.parent().node()) >= 1;
            int color = lit ? UpgradeTreeArtwork.EDGE_COMPLETED : UpgradeTreeArtwork.EDGE;
            drawEdge(g, edge, color, edge.longEdge());
        }
        if (focus != null) {
            for (TreeEdge edge : this.treeEdges) {
                if (edge.child() == focus) {
                    boolean met = levelOf(edge.parent().node()) >= 1;
                    drawEdge(g, edge, met ? UpgradeTreeArtwork.FOCUS : UpgradeTreeArtwork.EDGE_PENDING, !met);
                } else if (edge.parent() == focus) {
                    drawEdge(g, edge, UpgradeTreeArtwork.EDGE_COMPLETED, false);
                }
            }
        }
    }

    private void drawEdge(GuiGraphics g, TreeEdge edge, int color, boolean dashed) {
        int x = screenX(edge.parent());
        int y = screenY(edge.parent());
        for (BuiltInTreeLayout.Point bend : edge.bends()) {
            int nextX = (int) Math.round(toScreenX(bend.x()));
            int nextY = (int) Math.round(toScreenY(bend.y()));
            drawSegment(g, x, y, nextX, nextY, color, dashed);
            x = nextX;
            y = nextY;
        }
        drawSegment(g, x, y, screenX(edge.child()), screenY(edge.child()), color, dashed);
    }

    private void drawSegment(GuiGraphics g, int x1, int y1, int x2, int y2, int color, boolean dashed) {
        int left = viewLeft();
        int right = viewRight() - 1;
        int top = viewTop();
        int bottom = viewBottom() - 1;
        if (Math.max(x1, x2) < left || Math.min(x1, x2) > right
                || Math.max(y1, y2) < top || Math.min(y1, y2) > bottom) {
            return;
        }
        int dx = x2 - x1;
        int dy = y2 - y1;
        if (dx == 0 && !dashed) {
            g.fill(x1, Math.max(top, Math.min(y1, y2)), x1 + 1, Math.min(bottom, Math.max(y1, y2)) + 1, color);
            return;
        }
        int steps = Math.max(Math.abs(dx), Math.abs(dy));
        if (steps == 0) {
            return;
        }
        // Clip the dominant axis before stepping. Long edges cost at most one viewport span.
        boolean horizontal = Math.abs(dx) >= Math.abs(dy);
        int start = horizontal ? x1 : y1;
        boolean positive = (horizontal ? dx : dy) >= 0;
        int min = horizontal ? left : top;
        int max = horizontal ? right : bottom;
        int first = Math.max(0, positive ? min - start : start - max);
        int last = Math.min(steps, positive ? max - start : start - min);
        for (int step = first; step <= last; step++) {
            if (!dashed || step % 7 < 4) {
                int x = x1 + (int) Math.round((double) dx * step / steps);
                int y = y1 + (int) Math.round((double) dy * step / steps);
                if (x >= left && x <= right && y >= top && y <= bottom) {
                    g.fill(x, y, x + 1, y + 1, color);
                }
            }
        }
    }

    private void drawNodes(GuiGraphics g, int left, int top, int right, int bottom) {
        for (NodeView view : this.drawOrder) {
            int x = screenX(view);
            int y = screenY(view);
            int radius = pixelRadius(view);
            if (x + radius + 3 < left || x - radius - 3 >= right
                    || y + radius + 13 < top || y - radius - 3 >= bottom) {
                continue;
            }
            UpgradeNode node = view.node();
            NodeState state = stateOf(node);
            boolean selected = node.id().equals(this.selectedId);
            UpgradeTreeArtwork.node(g, x, y, radius, node, state, selected, view == this.hovered, isQueued(node));
            if (this.zoom >= 0.47F && (state.isBuyable() || UpgradeTreeArtwork.major(node) || this.zoom >= 0.82F)) {
                drawNodeLabel(g, view, state, x, y + radius + 4, left, right, selected);
            }
        }
    }

    private void drawNodeLabel(GuiGraphics g, NodeView view, NodeState state, int x, int y,
                               int left, int right, boolean selected) {
        if (x < left || x >= right) {
            return;
        }
        int width = Math.min(104, 2 * Math.min(x - left, right - x) - 4);
        for (NodeView neighbor : this.drawOrder) {
            if (neighbor == view) {
                continue;
            }
            int distance = Math.abs(screenX(neighbor) - x);
            if (distance < width + 4 && Math.abs(screenY(neighbor) + pixelRadius(neighbor) + 4 - y) < 11) {
                width = distance - 4;
            }
        }
        if (width < 17) {
            return;
        }
        String label = CoreStatusPanel.clip(this.font, UpgradeNodeDetails.name(view.node()).getString(), width);
        int textWidth = this.font.width(label);
        if (!label.isEmpty()) {
            int lx = x - textWidth / 2;
            g.fill(lx - 2, y - 1, lx + textWidth + 2, y + 9, UpgradeTreeArtwork.CANVAS);
            g.drawString(this.font, label, lx, y, selected ? UpgradeTreeArtwork.FOCUS
                    : UpgradeTreeArtwork.signal(state), false);
        }
    }


    /**
     * 状态页主体：直接把共享读数面板画在 {@code x+8, y+40}。
     *
     * <p><b>不套第二层边框</b>：外框已经由 {@link #activeFrameHeight()} 收缩到刚好装下读数，
     * 再套一层带描边的小面板就是「框里再框」，视觉上显得脏、还白占 8px 左右内缩 ——
     * 而那 8px 在窄窗口下正好是「标签会不会被截断」的差别。</p>
     *
     * <p>不画底部提示行：状态页没有任何手势可讲（没有拖动、缩放、购买），
     * 一行「没有操作」的提示只是噪音；怎么回去由页签本身表达。</p>
     */
    private void renderStatusBody(GuiGraphics guiGraphics) {
        int x = this.leftPos + STATUS_BODY_PAD;
        int y = this.topPos + STATUS_BODY_TOP;
        int w = Math.max(0, this.imageWidth - STATUS_BODY_PAD * 2);
        int availH = Math.max(0, this.activeFrameHeight() - STATUS_BODY_TOP - STATUS_BOTTOM_MARGIN);
        if (w < 16 || availH < 8) {
            this.statusPanel.clearHovers();
            return;
        }

        CoreStatus status = this.menu.getCoreStatus();
        // CORE_NOT_READY = 有真实读数但核心没就绪：读照常画，末尾补一行说明。
        boolean notReady = status.connection() == CoreStatus.Connection.CORE_NOT_READY;
        Component note = notReady
                ? Component.translatable("gui.voidcore.core_status.msg.core_not_ready")
                : null;

        // 裁剪到面板内容区：极窄窗口下长文案会被这里切断，而不是画到外框外面。
        guiGraphics.enableScissor(x, y, x + w, y + availH);
        try {
            this.statusPanel.draw(guiGraphics, this.font, status, x, y, w,
                    statusDensity(status, notReady), note, status.hasReadings());
        } finally {
            guiGraphics.disableScissor();
        }
    }


    private void renderFooter(GuiGraphics g) {
        this.footerW = 0;
        if (!treeVisible() || compactInspector()) {
            return;
        }
        Component hint = text("hint");
        String label = CoreStatusPanel.clip(this.font, hint.getString(), this.imageWidth - 12);
        if (!label.isEmpty()) {
            this.footerX = this.leftPos + 6;
            this.footerY = this.topPos + this.imageHeight - 12;
            this.footerW = this.font.width(label);
            g.drawString(this.font, label, this.footerX, this.footerY, VoidPalette.OUTLINE, false);
        }
    }

    private void drawCenteredNotice(GuiGraphics g, Component message) {
        int left = viewLeft();
        int right = bodyRight();
        int top = bodyTop();
        int bottom = viewBottom();
        int width = right - left - 12;
        if (width <= 0) {
            return;
        }
        var lines = this.font.split(message, width);
        int y = Math.max(top + 3, (top + bottom - lines.size() * 10) / 2);
        g.enableScissor(left, top, right, bottom);
        try {
            for (var line : lines) {
                int x = (left + right - this.font.width(line)) / 2;
                g.drawString(this.font, line, x, y, UpgradeTreeArtwork.TEXT, false);
                y += 10;
            }
        } finally {
            g.disableScissor();
        }
    }

    private boolean treeVisible() {
        return this.activeTab == Tab.TREE && this.linkUsable() && !this.layout.isEmpty()
                && this.appliedNodes == this.layoutNodes
                && this.observedChangeVersion == ClientTreeState.changeVersion();
    }

    private boolean linkUsable() {
        return this.menu.isTerminalOnline() && this.menu.isCoreOnline();
    }

    private boolean drawerInteractive() {
        return this.activeTab == Tab.TREE && this.linkUsable();
    }

    private Component blockedMessage() {
        CoreStatus status = this.menu.getCoreStatus();
        if (status.connection() != CoreStatus.Connection.READY) {
            return CoreStatusPanel.noticeComponent(status.connection());
        }
        return switch (ClientTreeState.status()) {
            case UNAVAILABLE -> Component.translatable("voidcore.msg.upgrade.unavailable");
            case LOADING -> Component.translatable("gui.voidcore.tree.loading");
            case READY -> Component.translatable(ClientTreeState.snapshot().nodes().isEmpty()
                    ? "gui.voidcore.tree.empty" : "gui.voidcore.tree.layouting");
        };
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        syncLayout();
        applyLayoutIfReady();
        this.frameEra = -1;
        if (treeVisible() && !this.centered) {
            openProgressView();
        }
        if (!treeVisible()) {
            finishPointer();
        }
        this.hovered = treeVisible() && !this.panning ? nodeAt(mouseX, mouseY) : null;
        layoutTreeControls();
        if (this.activeTab != Tab.CONSTRUCTION && this.constructionPanel != null) {
            this.constructionPanel.hideWidgets();
        }
        super.render(g, mouseX, mouseY, partialTick);

        switch (this.activeTab) {
            case TREE -> renderTreeTooltip(g, mouseX, mouseY);
            case CORE_STATUS -> {
                if (mouseY >= this.topPos + STATUS_BODY_TOP
                        && mouseY < this.topPos + activeFrameHeight() - STATUS_BOTTOM_MARGIN) {
                    this.statusPanel.renderTooltips(g, this.font, mouseX, mouseY);
                }
            }
            case CONSTRUCTION -> {
                if (this.constructionPanel != null) {
                    this.constructionPanel.renderTooltips(g, mouseX, mouseY);
                }
            }
        }
    }

    private void renderTreeTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if (drawerInteractive() && queueDrawerHeight() > 0) {
            var hit = this.queuePanel.hitAt(mouseX, mouseY, this.leftPos, queueTop(),
                    this.imageWidth, queueDrawerHeight(), ClientQueueState.snapshot().items());
            if (hit != null && (hit.kind() == QueuePanel.Hit.Kind.REMOVE
                    || hit.kind() == QueuePanel.Hit.Kind.CASCADE_REMOVE)) {
                String key = hit.kind() == QueuePanel.Hit.Kind.REMOVE
                        ? "gui.voidcore.queue.remove_hint" : "gui.voidcore.queue.cascade_remove_hint";
                g.renderComponentTooltip(this.font, List.of(Component.translatable(key)), mouseX, mouseY);
                return;
            }
        }
        if (!treeVisible()) {
            return;
        }
        for (UpgradeTreeArtwork.Control button : this.treeControls) {
            Component label = button.hoverText(mouseX, mouseY);
            if (label != null) {
                g.renderComponentTooltip(this.font, List.of(label), mouseX, mouseY);
                return;
            }
        }
        if (inInspector(mouseX, mouseY) && !this.inspector.tooltip().isEmpty()) {
            g.renderComponentTooltip(this.font, this.inspector.tooltip(), mouseX, mouseY);
        } else if (this.hovered != null) {
            UpgradeNode node = this.hovered.node();
            NodeState state = stateOf(node);
            boolean queued = isQueued(node);
            List<Component> lines = new ArrayList<>();
            lines.add(UpgradeNodeDetails.name(node).copy().withStyle(ChatFormatting.BOLD));
            lines.add(UpgradeNodeDetails.statusOf(state, queued));
            lines.add(text("inspect"));
            if (queueAllowed(state) && !queued) {
                lines.add(text("queue_hint"));
            }
            g.renderComponentTooltip(this.font, lines, mouseX, mouseY);
        } else if (this.footerW > 0 && mouseX >= this.footerX && mouseX < this.footerX + this.footerW
                && mouseY >= this.footerY && mouseY < this.footerY + 9) {
            g.renderComponentTooltip(this.font, List.of(text("hint_full")), mouseX, mouseY);
        }
    }


    /**
     * 「点在框外」判定：用<b>当前页签的实际外框高度</b>，而不是满高的 {@code imageHeight}。
     *
     * <p>状态页的外框会收缩到读数读完为止，那块之外就是纯背景。若仍按 {@code imageHeight}
     * 判，玩家在收缩后留白处点击会被当作「点在 GUI 内」—— 于是「点外面关闭界面」
     * 在状态页下半部分突然失灵。原版 {@code hasClickedOutside} 只看
     * {@code leftPos/topPos/imageWidth/imageHeight}，所以必须覆写。</p>
     */
    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int guiLeft, int guiTop,
                                        int mouseButton) {
        return mouseX < guiLeft || mouseY < guiTop
                || mouseX >= guiLeft + this.imageWidth
                || mouseY >= guiTop + this.activeFrameHeight();
    }

    /**
     * 标题。
     *
     * <p><b>这里什么都不画</b>：标题已经在 {@link #renderBg} 里画在 {@code x+8, y+5}
     * —— 那是面板的绝对坐标，与页签条共享同一行节奏。若在 {@code renderLabels} 里再画一次
     * （它用相对坐标且默认 {@code titleLabelX=8/titleLabelY=6}），两行字会错开 1px 叠在一起，
     * 看起来像「字重得很脏」。{@code renderLabels} 还会在<b>槽位之后</b>才调用，
     * 于是标题会压在物品图标上。本菜单零槽位、没有背包段，没有任何标签需要在这里补。</p>
     */
    @Override
    protected void renderLabels(GuiGraphics guiGraphics, int mouseX, int mouseY) {
        // 刻意留空，见方法注释。
    }
}
