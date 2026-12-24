package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.menu.CoreStatus;
import dev.voidcore.blockentity.MatterInputConfiguration;
import dev.voidcore.logic.ChannelQuotaAllocator;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.StructureCheck;
import dev.voidcore.structure.StructureConstruction;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** 终端建造页。结构状态、进度及按需查询的材料清单使用服务端快照。 */
final class ConstructionPanel {

    /** 屏幕侧的动作入口（发包是屏幕的职责：本类不认识网络，也不认识菜单容器）。 */
    interface Actions {

        void build(StructureConstruction.Target target);

        void preview(StructureConstruction.Target target, boolean refresh);

        void stop();

        void configure(MatterInputConfiguration configuration);

        void configurationModeChanged();
    }

    // ---- 几何（相对面板左上角；父级核定的版式，改这里等于改约定）--------------------------

    /** 内容带左右内缩。 */
    private static final int PAD_X = 8;
    /** 第一张卡片上沿。 */
    private static final int START_DY = 58;
    /** 单张卡片高度。 */
    private static final int CARD_H = 28;
    /** 两张卡片之间的间隔（其间画 1px 分隔线）。 */
    private static final int CARD_GAP = 3;
    /** 结构卡的数量（球体 / 物质转换环 / 虚境编织环）—— 一页里始终只有这三张。 */
    private static final int CARD_COUNT = 3;
    /** 状态 / 进度行上沿（最后一张卡之下留 5px）。 */
    private static final int STATUS_DY = START_DY + cardsTotalH() + 5;
    /** 状态 / 进度行高度（与「暂停」按钮同高）。 */
    private static final int STATUS_H = 16;
    /** 内容底部留白。 */
    private static final int BOTTOM_MARGIN = 9;

    /** 空闲态外框高度：三张卡 + 底部留白（≈140px）。 */
    private static final int IDLE_FRAME_DY = START_DY + CARD_H * CARD_COUNT
            + CARD_GAP * (CARD_COUNT - 1) + BOTTOM_MARGIN;
    /** 有状态行时的外框高度（多约 20px）。 */
    private static final int FRAME_DY = STATUS_DY + STATUS_H + BOTTOM_MARGIN;

    /** 按钮宽度（父级核定的 54px；窄面板下按可用带宽收窄，见 {@link #buttonWidth()}）。 */
    private static final int BUTTON_W = 54;
    /** 按钮高度。 */
    private static final int BUTTON_H = 14;
    /** 卡片文字与右侧按钮之间的最小间隔。 */
    private static final int BUTTON_GAP = 4;
    /** 文字与卡片左沿的内缩。 */
    private static final int TEXT_PAD = 4;
    /** 卡片内两行字的纵向偏移（名称 / 状态）。 */
    private static final int LABEL_DY = 5;
    private static final int STATUS_TEXT_DY = 16;

    /** 内容带窄到这个程度就什么都不画（再画也只剩色块）。 */
    private static final int MIN_BAND_W = 40;
    /** 卡片文字至少要有这么宽才画（否则整条交给悬停）。 */
    private static final int MIN_TEXT_W = 12;

    /**
     * 卡片列表每次滚动的步长 = 一张卡 + 一个间隔。
     *
     * <p>不能用单张卡高：可视区恰好 28..30px（只能装一张卡 + 半个间隔）时，
     * 步长 28 会让「第一张 → 第二张 → 第三张」跳过一个 ——
     * 移动量必须覆盖「一整格 + 间隙」才能保证每一张都能被滚到。</p>
     */
    private static final int CARD_SCROLL_STEP = CARD_H + CARD_GAP;

    /** 状态行距外框底的最小留白（外框被夹短时，页脚最多贴到这个位置）。 */
    private static final int FOOTER_BOTTOM_GAP = 2;

    private static final int PREVIEW_CORE_DY = START_DY + 19;
    private static final int PREVIEW_SUMMARY_DY = PREVIEW_CORE_DY + 12;
    private static final int PREVIEW_COLUMNS_DY = PREVIEW_SUMMARY_DY + 14;
    private static final int PREVIEW_ROWS_DY = PREVIEW_COLUMNS_DY + 13;
    private static final int MATERIAL_ROW_H = 20;

    /**
     * 本页外框高度。
     *
     * @param withStatusRow 是否要画底部状态 / 进度行
     */
    int frameHeight() {
        if (this.configurationOpen) {
            return 210;
        }
        if (this.previewTarget != null) {
            int rows = this.preview == null ? 0 : this.preview.materials().size();
            return rows == 0 ? PREVIEW_ROWS_DY
                    : PREVIEW_ROWS_DY + rows * MATERIAL_ROW_H + BOTTOM_MARGIN;
        }
        return this.statusRowWanted ? FRAME_DY : IDLE_FRAME_DY;
    }

    // ---- 卡片列表的滚动 -------------------------------------------------------------------

    /**
     * 卡片区的纵向可滚动偏移（像素，{@code 0} = 从第一张卡开始）。
     *
     * <p><b>为什么要滚</b>：三张卡 + 状态行在常规窗口里放得下（{@value #FRAME_DY}px），
     * 但窗口被压到很矮时 {@code activeFrameHeight()} 会把外框夹短 —— 那时若照旧画三张卡，
     * 第三张（虚境编织环）会被外框底切掉，玩家既看不到也点不到它。
     * 所以卡片列表在这里独立滚动，<b>底部状态行不参与滚动</b>（它是页脚语义，
     * 跟着卡片跑会让「暂停」按钮无处安放）。</p>
     */
    private int cardScroll;
    /** 本帧卡片区可视高度（{@link #layout} 写入）。 */
    private int cardViewH;
    /** 本帧卡片区上沿（相对面板左上角）。 */
    private int cardViewTop;
    /** 本帧页脚（状态行 / 暂停按钮）的绝对 y；外框被夹短时会被上提。 */
    private int footerTop;
    /** 本帧页脚是否真的出现（要同时满足「需要」与「没有把卡片区挤没」）。 */
    private boolean footerVisible;

    /** 三张卡 + 间隔的总高。 */
    private static int cardsTotalH() {
        return CARD_H * CARD_COUNT + CARD_GAP * (CARD_COUNT - 1);
    }

    /** 卡片区可滚动的最大偏移（{@code 0} = 三张卡全放得下，不滚）。 */
    private int maxCardScroll() {
        return Math.max(0, cardsTotalH() - this.cardViewH);
    }

    private int cardDy(int index) {
        return START_DY + index * (CARD_H + CARD_GAP) - this.cardScroll;
    }

    /**
     * 卡片区的滚动入口（与材料清单共用屏幕那一个 {@code mouseScrolled} 回调）。
     *
     * @return 是否吃掉了这次滚动
     */
    boolean scrollCards(double x, double y, double amount) {
        if (this.configurationOpen) {
            List<ResourceLocation> ids = selectedSettings().whitelist();
            int max = Math.max(0, ids.size() - this.visibleWhitelistRows);
            if (amount == 0 || max == 0 || x < this.bandLeft || x >= this.bandRight
                    || y < this.top + 120 || y >= this.frameBottom) {
                return false;
            }
            this.firstWhitelistRow = Math.clamp(this.firstWhitelistRow - (int) Math.signum(amount), 0, max);
            return true;
        }
        if (this.previewTarget != null || amount == 0 || maxCardScroll() == 0) {
            return false;
        }
        // 只在卡片视口内滚：页脚与标题行都不吃滚轮。
        int top = this.top + this.cardViewTop;
        int bottom = top + this.cardViewH;
        if (x < this.bandLeft || x >= this.bandRight || y < top || y >= bottom) {
            return false;
        }
        this.cardScroll = Math.clamp(this.cardScroll - (int) Math.signum(amount) * CARD_SCROLL_STEP,
                0, maxCardScroll());
        return true;
    }

    // ---- 悬停区 ---------------------------------------------------------------------------

    /** 一处可悬停的矩形 + 完整文案（屏幕在全部绘制之后统一画，避免被卡片盖掉）。 */
    private record Hover(int x, int y, int w, int h, List<Component> lines) {

        boolean contains(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseX < this.x + this.w
                    && mouseY >= this.y && mouseY < this.y + this.h;
        }
    }

    /** 本帧记录的悬停区（{@link #render} 每次清空重建）。用列表而不是单个字段：两张卡 + 状态行
     * 是三个独立热区，只留最后一个会让前两张卡永远不弹 tooltip。 */
    private final List<Hover> hovers = new ArrayList<>();

    // ---- 控件 -----------------------------------------------------------------------------

    @Nullable
    private Button sphereButton;
    @Nullable
    private Button ringButton;
    @Nullable
    private Button weavingButton;
    private Button sphereMaterials;
    private Button ringMaterials;
    private Button weavingMaterials;
    private Button refreshButton;
    private Button backButton;
    private Button configurationButton;
    private Button configurationBackButton;
    private Button channelButton;
    private Button whitelistButton;
    private Button addIdButton;
    private Button applyLimitButton;
    private Button limitStateButton;
    private EditBox idInput;
    private EditBox limitInput;
    private List<Button> removeIdButtons = List.of();
    private List<AbstractWidget> widgets = List.of();
    @Nullable
    private Button stopButton;

    /** 本帧「暂停」按钮是否该出现（只有 RUNNING 才有可停的东西）。 */
    private boolean stopWanted;
    /** 本帧是否要状态行（决定外框高度与「暂停」按钮的纵向位置）。 */
    private boolean statusRowWanted;
    /** 本帧控件是否允许可见（离开本页 / 链路不可用时整组撤掉）。 */
    private boolean widgetsAllowed;
    @Nullable
    private StructureConstruction.Target previewTarget;
    @Nullable
    private StructureConstruction.MaterialPreview preview;
    private int firstMaterialRow;
    private int visibleMaterialRows;
    private boolean configurationOpen;
    private MatterInputConfiguration configuration = MatterInputConfiguration.defaults();
    private ChannelQuotaAllocator.Channel selectedChannel = ChannelQuotaAllocator.Channel.ITEM;
    private int firstWhitelistRow;
    private int visibleWhitelistRows;
    private Actions actions;

    // ---- 本帧几何（{@link #layout} 写入，其余方法只读）------------------------------------

    private int top;
    /** 内容带（左闭右开，绝对坐标）。 */
    private int bandLeft;
    private int bandRight;
    /** 本帧可用内容下边界（外框底）：按钮越过它就藏起来，免得点一块被裁掉的东西。 */
    private int frameBottom;
    private final Font font;

    ConstructionPanel(Font font) {
        this.font = font;
    }

    /**
     * 创建原生按钮并交给屏幕登记。
     *
     * <p><b>每次 {@code init} 都要调</b>：原版 {@code rebuildWidgets} 会清空子控件再走一遍 init，
     * 而旧实例已经脱离控件表 —— 留着旧引用去改 {@code visible} 是在改一个没人绘制的对象，
     * 表现为「窗口一改大小，建造按钮就再也不出现」。</p>
     *
     * <p>全部走原版 {@link Button}：Tab/Shift+Tab 聚焦、Enter/Space 触发、叙述，以及
     * {@code AbstractWidget} 里「不可见就不吃事件」那道判断全部白拿 —— 自己画命中区就得把这些
     * 规则重写一遍，而且必然漏一两条。</p>
     */
    void mount(Consumer<AbstractWidget> adder, Actions actions) {
        this.actions = actions;
        this.sphereButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.build"),
                b -> actions.build(StructureConstruction.Target.SPHERE));
        this.ringButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.build"),
                b -> actions.build(StructureConstruction.Target.RING));
        // 第三张卡（虚境编织环）：与另两张同一颗按钮、同一套文案。
        this.weavingButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.build"),
                b -> actions.build(StructureConstruction.Target.WEAVING_RING));
        this.sphereMaterials = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.materials"),
                b -> openPreview(StructureConstruction.Target.SPHERE, actions));
        this.ringMaterials = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.materials"),
                b -> openPreview(StructureConstruction.Target.RING, actions));
        this.weavingMaterials = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.materials"),
                b -> openPreview(StructureConstruction.Target.WEAVING_RING, actions));
        this.backButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.materials.back"),
                b -> closePreview());
        this.refreshButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.materials.refresh"),
                b -> {
                    if (this.previewTarget != null) {
                        actions.preview(this.previewTarget, true);
                    }
                });
        this.stopButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.stop"),
                b -> actions.stop());
        this.configurationButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.settings"), b -> openConfiguration());
        this.configurationBackButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.settings.back"), b -> closeConfiguration());
        this.channelButton = new PixelButton(0, 0, 58, BUTTON_H, this.font, Component.literal("ITEM"),
                b -> cycleChannel());
        this.whitelistButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font, Component.literal("On"),
                b -> toggleWhitelist());
        this.addIdButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.settings.add"), b -> addWhitelistId());
        this.applyLimitButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.settings.apply"), b -> applyManualLimit());
        this.limitStateButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.empty(), b -> cycleLimitState());
        this.idInput = new EditBox(this.font, 0, 0, 120, 14,
                Component.translatable("gui.voidcore.construction.settings.id"));
        this.idInput.setMaxLength(MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH);
        this.idInput.setHint(Component.translatable("gui.voidcore.construction.settings.id_hint"));
        this.idInput.setResponder(value -> updateAddEnabled());
        this.limitInput = new EditBox(this.font, 0, 0, 48, 14,
                Component.translatable("gui.voidcore.construction.settings.limit"));
        this.limitInput.setMaxLength(11);
        this.limitInput.setHint(Component.translatable("gui.voidcore.construction.settings.limit_hint"));
        this.removeIdButtons = java.util.stream.IntStream.range(0, 8)
                .<Button>mapToObj(index -> new PixelButton(0, 0, 42, BUTTON_H, this.font,
                        Component.translatable("gui.voidcore.construction.settings.remove"),
                        button -> removeWhitelistId(index)))
                .toList();
        List<AbstractWidget> allWidgets = new ArrayList<>(List.of(this.sphereMaterials, this.sphereButton,
                this.ringMaterials, this.ringButton, this.weavingMaterials, this.weavingButton,
                this.refreshButton, this.backButton, this.stopButton, this.configurationButton,
                this.configurationBackButton, this.channelButton, this.whitelistButton, this.addIdButton,
                this.applyLimitButton, this.limitStateButton, this.idInput, this.limitInput));
        allWidgets.addAll(this.removeIdButtons);
        this.widgets = List.copyOf(allWidgets);
        for (AbstractWidget button : this.widgets) {
            hide(button);
            adder.accept(button);
        }
    }

    void openConfiguration() {
        this.configurationOpen = true;
        if (this.actions != null) {
            this.actions.configurationModeChanged();
        }
        closePreview();
        if (this.limitInput != null) {
            this.limitInput.setValue(Integer.toString(selectedSettings().manualLimit()));
        }
    }

    private void closeConfiguration() {
        this.configurationOpen = false;
        if (this.actions != null) {
            this.actions.configurationModeChanged();
        }
        hideConfigurationWidgets();
    }

    private void hideConfigurationWidgets() {
        hide(this.configurationBackButton);
        hide(this.channelButton);
        hide(this.whitelistButton);
        hide(this.addIdButton);
        hide(this.applyLimitButton);
        hide(this.limitStateButton);
        hide(this.idInput);
        hide(this.limitInput);
        this.removeIdButtons.forEach(ConstructionPanel::hide);
    }

    private void cycleChannel() {
        ChannelQuotaAllocator.Channel[] channels = ChannelQuotaAllocator.Channel.values();
        this.selectedChannel = channels[(this.selectedChannel.ordinal() + 1) % channels.length];
        this.limitInput.setValue(Integer.toString(selectedSettings().manualLimit()));
        updateAddEnabled();
    }

    private void toggleWhitelist() {
        MatterInputConfiguration.ChannelSettings current = selectedSettings();
        updateSelected(new MatterInputConfiguration.ChannelSettings(!current.whitelistEnabled(),
                current.whitelist(), current.limitState(), current.fixedLimit()));
    }

    private void addWhitelistId() {
        ResourceLocation id = ResourceLocation.tryParse(this.idInput.getValue().trim());
        MatterInputConfiguration.ChannelSettings current = selectedSettings();
        if (id == null || id.toString().length() > MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH
                || current.whitelist().contains(id)
                || current.whitelist().size() >= MatterInputConfiguration.MAX_WHITELIST_ENTRIES) {
            return;
        }
        List<ResourceLocation> updated = new ArrayList<>(current.whitelist());
        updated.add(id);
        updateSelected(new MatterInputConfiguration.ChannelSettings(current.whitelistEnabled(),
                updated, current.limitState(), current.fixedLimit()));
        this.idInput.setValue("");
    }

    private void removeWhitelistId(int visibleIndex) {
        int index = this.firstWhitelistRow + visibleIndex;
        MatterInputConfiguration.ChannelSettings current = selectedSettings();
        if (index < 0 || index >= current.whitelist().size()) {
            return;
        }
        List<ResourceLocation> updated = new ArrayList<>(current.whitelist());
        updated.remove(index);
        updateSelected(new MatterInputConfiguration.ChannelSettings(current.whitelistEnabled(),
                updated, current.limitState(), current.fixedLimit()));
    }

    private void applyManualLimit() {
        try {
            int limit = Integer.parseInt(this.limitInput.getValue().trim());
            if (limit < -1) {
                return;
            }
            MatterInputConfiguration.ChannelSettings current = selectedSettings();
            updateSelected(new MatterInputConfiguration.ChannelSettings(current.whitelistEnabled(),
                    current.whitelist(), limit));
        } catch (NumberFormatException ignored) {
            // The stored setting remains authoritative until the input is a valid integer.
        }
    }

    private void cycleLimitState() {
        MatterInputConfiguration.ChannelSettings current = selectedSettings();
        MatterInputConfiguration.LimitState[] states = MatterInputConfiguration.LimitState.values();
        MatterInputConfiguration.LimitState next = states[(current.limitState().ordinal() + 1) % states.length];
        updateSelected(new MatterInputConfiguration.ChannelSettings(current.whitelistEnabled(),
                current.whitelist(), next, current.fixedLimit()));
        this.limitInput.setValue(Integer.toString(selectedSettings().manualLimit()));
    }

    private MatterInputConfiguration.ChannelSettings selectedSettings() {
        return this.configuration.forChannel(this.selectedChannel);
    }

    private void updateSelected(MatterInputConfiguration.ChannelSettings settings) {
        this.configuration = switch (this.selectedChannel) {
            case ITEM -> new MatterInputConfiguration(settings, this.configuration.fluid(), this.configuration.chemical());
            case FLUID -> new MatterInputConfiguration(this.configuration.item(), settings, this.configuration.chemical());
            case CHEMICAL -> new MatterInputConfiguration(this.configuration.item(), this.configuration.fluid(), settings);
        };
        updateAddEnabled();
        if (this.actions != null) {
            this.actions.configure(this.configuration);
        }
    }

    private void updateAddEnabled() {
        if (this.addIdButton != null) {
            ResourceLocation id = ResourceLocation.tryParse(this.idInput.getValue().trim());
            MatterInputConfiguration.ChannelSettings settings = selectedSettings();
            this.addIdButton.active = this.addIdButton.visible && id != null
                    && id.toString().length() <= MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH
                    && !settings.whitelist().contains(id)
                    && settings.whitelist().size() < MatterInputConfiguration.MAX_WHITELIST_ENTRIES;
        }
    }

    void setConfiguration(MatterInputConfiguration configuration) {
        this.configuration = configuration;
        this.firstWhitelistRow = Math.min(this.firstWhitelistRow,
                Math.max(0, selectedSettings().whitelist().size() - this.visibleWhitelistRows));
        if (this.configurationOpen && this.limitInput != null && !this.limitInput.isFocused()) {
            this.limitInput.setValue(Integer.toString(selectedSettings().manualLimit()));
        }
        updateAddEnabled();
    }

    private void openPreview(StructureConstruction.Target target, Actions actions) {
        this.previewTarget = target;
        this.preview = null;
        this.firstMaterialRow = 0;
        actions.preview(target, false);
    }

    void closePreview() {
        this.previewTarget = null;
        this.preview = null;
        this.firstMaterialRow = 0;
    }

    /**
     * 每帧刷新可用性与可见性（<b>只改标志位</b>；绘制与命中都在原版那边）。
     *
     * <p>禁用判据（父级核定）：链路 / 核心不可用 → 整组隐藏（那页只剩一句连接提示）；
     * 该结构<b>已成型</b> → 该颗禁用；服务端报告<b>正在建造</b> → 两颗建造都禁用（同一核心只有一个
     * 建造槽）；<b>结构报告本身</b>是 {@code LOCKED}（= 当前时代还没解锁这条结构）→ 该颗禁用；
     * 环在球体未成型时禁用。其余「补齐条件就能再试」的错误（缺材料 / 位置被占用 / 等待区块 /
     * 已暂停 / 权限）<b>不禁用</b> —— 玩家补完条件应该能直接重按，服务端会重新检查。</p>
     *
     * <p><b>为什么不再看 {@code Progress.phase() == LOCKED}</b>：那条读数描述的是「上一次请求
     * 被时代门禁挡下」这一历史事件，而按钮该看的是<b>此刻</b>的时代是否解锁 —— 权威结论就在
     * 结构报告（{@code FormationState.LOCKED}）里。拿历史相位当门禁会造成一个回不去的死锁：
     * 玩家在时代Ⅰ 点过一次建造，之后升到时代Ⅱ，那条陈旧的 {@code LOCKED} 读数会一直留在快照里，
     * 按钮于是永远点不动。</p>
     */
    void update(boolean linkUsable, CoreStatus status, @Nullable StructureConstruction.Progress progress,
                @Nullable StructureConstruction.MaterialPreview report,
                MatterInputConfiguration configuration) {
        FormationState sphere = stateOf(status.sphere());
        FormationState ring = stateOf(status.ring());
        FormationState weaving = stateOf(status.weavingRing());
        boolean sphereFormed = sphere == FormationState.FORMED;
        boolean ringFormed = ring == FormationState.FORMED;
        boolean weavingFormed = weaving == FormationState.FORMED;
        StructureConstruction.Phase phase = progress == null
                ? StructureConstruction.Phase.IDLE : progress.phase();
        boolean running = phase == StructureConstruction.Phase.RUNNING;
        this.widgetsAllowed = linkUsable;
        setConfiguration(configuration);
        if (!linkUsable || running) {
            closePreview();
        }
        this.preview = report != null && report.target() == this.previewTarget ? report : null;
        boolean previewOpen = this.previewTarget != null;
        this.stopWanted = linkUsable && running;
        this.statusRowWanted = linkUsable && phase != StructureConstruction.Phase.IDLE;
        boolean canStart = linkUsable && !previewOpen && !running;
        boolean sphereAvailable = canStart && !sphereFormed && sphere != FormationState.LOCKED;
        // 环的两颗按钮在**已成型**时仍然可用：环的「物质填充」是可选项，
        // 建好的环完全可能缺一部分填方块，玩家需要一个入口去补 —— 那时按钮文案变成
        // 「补装」（{@code gui.voidcore.construction.patch}），语义从「从零建」变成「补齐」。
        // 所以门禁只要求：球体已成型 + 时代已解锁 + 当前没有别的建造在跑。
        boolean ringAvailable = canStart && ring != FormationState.LOCKED && sphereFormed;
        // 编织环与物质转换环走**同一套**前置（球体成型 + 时代已解锁 + 未在建），
        // 但编织环**没有**装饰性填充格位：它建完就是建完了，再点一次什么也不会补，
        // 所以成型后必须禁用（不像物质转换环可以「补装」可选的物质填充）。
        boolean weavingAvailable = canStart && !weavingFormed
                && weaving != FormationState.LOCKED && sphereFormed;
        setEnabled(this.sphereButton, sphereAvailable);
        setEnabled(this.sphereMaterials, sphereAvailable);
        setEnabled(this.ringButton, ringAvailable);
        setEnabled(this.ringMaterials, ringAvailable);
        setEnabled(this.weavingButton, weavingAvailable);
        setEnabled(this.weavingMaterials, weavingAvailable);
        setEnabled(this.backButton, previewOpen);
        setEnabled(this.refreshButton, previewOpen);
        setEnabled(this.stopButton, this.stopWanted);
        // 只有物质转换环有装饰性填充格位：它建好之后仍可能缺一部分「物质填充」，
        // 玩家需要一个入口去补，所以按钮保持可用、文案从「建造」换成「补装」。
        setMessage(this.ringButton, ringFormed
                ? "gui.voidcore.construction.patch" : "gui.voidcore.construction.build");
        if (!linkUsable) {
            hideWidgets();
        }
    }

    /** 改一颗按钮的文案；{@code null} / 未挂载时静默跳过。 */
    private static void setMessage(@Nullable Button button, String key) {
        if (button != null) {
            button.setMessage(Component.translatable(key));
        }
    }

    private static void setEnabled(@Nullable Button button, boolean enabled) {
        if (button == null) {
            return;
        }
        button.active = enabled;
        if (!enabled) {
            // 禁用同时撤掉焦点：原版靠 isHoveredOrFocused 画高光，留着会让「不能按」看着能按，
            // 而且键盘 Tab 会停在一颗按不动的按钮上。
            button.setFocused(false);
        }
    }

    /** 离开本页（含键盘切页）时把控件全藏掉：可见性一撤，命中与焦点一起消失。 */
    void hideWidgets() {
        this.widgets.forEach(ConstructionPanel::hide);
        this.hovers.clear();
        this.widgetsAllowed = false;
        this.stopWanted = false;
        this.statusRowWanted = false;
    }

    /**
     * 这个控件是不是本页的按钮。
     *
     * <p>屏幕切页时用它判断「手上的焦点要不要放掉」：只有焦点正停在本页的（即将被藏起来的）
     * 按钮上时才清，否则会把页签按钮的焦点也一起清掉，Tab 导航立刻断。</p>
     */
    boolean owns(@Nullable Object widget) {
        return widget != null && this.widgets.contains(widget);
    }

    private static void hide(@Nullable AbstractWidget widget) {
        if (widget != null) {
            widget.visible = false;
            widget.active = false;
            widget.setFocused(false);
        }
    }

    /**
     * 算本帧几何并摆好三颗按钮（屏幕 {@code init} 与每帧绘制前各调一次；纯计算，不建控件）。
     *
     * @param frameHeight 本页当前外框高度（{@link #frameHeight(boolean)} 的结果，已被屏幕夹进面板）
     */
    void layout(int left, int top, int width, int frameHeight) {
        this.top = top;
        this.bandLeft = left + PAD_X;
        this.bandRight = left + Math.max(PAD_X, width - PAD_X);
        this.frameBottom = top + frameHeight;

        boolean usable = this.widgetsAllowed && this.bandRight - this.bandLeft >= MIN_BAND_W;
        if (this.configurationOpen) {
            layoutConfiguration(frameHeight, usable);
            return;
        }
        hideConfigurationWidgets();
        boolean canConfigure = usable && this.previewTarget == null;
        this.configurationButton.active = canConfigure;
        place(this.configurationButton, canConfigure,
                this.bandRight - BUTTON_W, top + 39, BUTTON_W);

        // 页脚位置：常规窗口就是 STATUS_DY；外框被窗口夹短时上提到「还能塞下一行 + 2px」，
        // 这样矮窗口下「暂停」按钮与进度行照旧可用（旧行为），代价是卡片视口变矮 —— 由卡片列表滚动兜住。
        int footerLimit = frameHeight - STATUS_H - FOOTER_BOTTOM_GAP;
        int footerDy = Math.min(STATUS_DY, Math.max(START_DY, footerLimit));
        // 只有还留得下一整张卡（再加页脚自身的 2px 留白）才画页脚：
        // 再挤下去页脚会把卡片区吃掉，那时玩家更需要看到卡片（可滚），而不是一行进度字。
        this.footerVisible = this.statusRowWanted
                && footerDy - START_DY >= CARD_H + FOOTER_BOTTOM_GAP;
        this.footerTop = top + (this.statusRowWanted ? footerDy : STATUS_DY);

        // 卡片区 = 第一张卡上沿 → 页脚上沿（页脚不滚，所以它是卡片区的硬底）。
        this.cardViewTop = START_DY;
        int viewBottom = this.footerVisible ? footerDy - FOOTER_BOTTOM_GAP
                : frameHeight - BOTTOM_MARGIN;
        this.cardViewH = Math.max(0, viewBottom - START_DY);
        this.cardScroll = Math.clamp(this.cardScroll, 0, maxCardScroll());

        int btnW = buttonWidth();
        usable = usable && btnW > 0;
        int btnX = this.bandRight - btnW;
        int altX = btnX - BUTTON_GAP - btnW;
        boolean previewOpen = this.previewTarget != null;
        for (int i = 0; i < CARD_COUNT; i++) {
            int dy = cardDy(i);
            int btnY = top + dy + (CARD_H - BUTTON_H) / 2;
            boolean fits = usable && !previewOpen && cardFits(dy);
            place(buttonOf(i), fits, btnX, btnY, btnW);
            place(materialsOf(i), fits, altX, btnY, btnW);
        }
        place(this.backButton, usable && previewOpen, btnX, top + START_DY, btnW);
        place(this.refreshButton, usable && previewOpen, altX, top + START_DY, btnW);
        place(this.stopButton, usable && !previewOpen && this.stopWanted && this.footerVisible,
                btnX, this.footerTop + 1, btnW);
        this.visibleMaterialRows = Math.max(0, (frameHeight - PREVIEW_ROWS_DY - BOTTOM_MARGIN) / MATERIAL_ROW_H);
        this.firstMaterialRow = Math.min(this.firstMaterialRow, lastMaterialPageStart());
    }

    private void layoutConfiguration(int frameHeight, boolean usable) {
        this.widgets.forEach(widget -> {
            if (widget != this.configurationBackButton && widget != this.channelButton
                    && widget != this.whitelistButton && widget != this.idInput && widget != this.addIdButton
                    && widget != this.limitInput && widget != this.applyLimitButton
                    && widget != this.limitStateButton
                    && !this.removeIdButtons.contains(widget)) {
                hide(widget);
            }
        });
        int buttonW = Math.max(34, Math.min(BUTTON_W, (this.bandRight - this.bandLeft - 5) / 3));
        int y = this.top + 39;
        place(this.configurationBackButton, usable, this.bandRight - buttonW, y, buttonW);
        this.configurationBackButton.active = usable;
        this.channelButton.setMessage(Component.translatable(channelKey(this.selectedChannel)));
        place(this.channelButton, usable, this.bandLeft, y, buttonW);
        this.channelButton.active = usable;
        this.whitelistButton.setMessage(Component.translatable(selectedSettings().whitelistEnabled()
                ? "gui.voidcore.construction.settings.enabled"
                : "gui.voidcore.construction.settings.disabled"));
        place(this.whitelistButton, usable, this.bandRight - buttonW, y + 18, buttonW);
        this.whitelistButton.active = usable;
        place(this.idInput, usable, this.bandLeft, y + 38, Math.max(32, this.bandRight - this.bandLeft - buttonW - 4));
        this.idInput.active = usable;
        place(this.addIdButton, usable, this.bandRight - buttonW, y + 38, buttonW);
        MatterInputConfiguration.ChannelSettings quota = selectedSettings();
        String stateKey = quota.limitState().name().toLowerCase(java.util.Locale.ROOT);
        this.limitStateButton.setMessage(Component.translatable(
                "gui.voidcore.construction.settings.limit_state." + stateKey));
        this.limitStateButton.setTooltip(Tooltip.create(Component.translatable(
                "gui.voidcore.construction.settings.limit_help." + stateKey)));
        place(this.limitStateButton, usable, this.bandLeft, y + 57, buttonW);
        this.limitStateButton.active = usable;
        place(this.limitInput, usable, this.bandRight - buttonW * 2 - 4, y + 57, buttonW);
        this.limitInput.active = usable;
        place(this.applyLimitButton, usable, this.bandRight - buttonW, y + 57, buttonW);
        this.applyLimitButton.active = usable;

        List<ResourceLocation> ids = selectedSettings().whitelist();
        int rowsTop = y + 101;
        this.visibleWhitelistRows = Math.max(0, Math.min(this.removeIdButtons.size(),
                (frameHeight - (rowsTop - this.top) - BOTTOM_MARGIN) / 14));
        this.firstWhitelistRow = Math.clamp(this.firstWhitelistRow, 0,
                Math.max(0, ids.size() - this.visibleWhitelistRows));
        for (int row = 0; row < this.removeIdButtons.size(); row++) {
            int index = this.firstWhitelistRow + row;
            boolean visible = usable && row < this.visibleWhitelistRows && index < ids.size();
            place(this.removeIdButtons.get(row), visible,
                    this.bandRight - buttonW, rowsTop + row * 14, buttonW);
            this.removeIdButtons.get(row).active = visible;
        }
        updateAddEnabled();
    }

    private static String channelKey(ChannelQuotaAllocator.Channel channel) {
        return switch (channel) {
            case ITEM -> "gui.voidcore.construction.settings.item";
            case FLUID -> "gui.voidcore.construction.settings.fluid";
            case CHEMICAL -> "gui.voidcore.construction.settings.chemical";
        };
    }

    /** 第 {@code index} 张卡的「建造」按钮（顺序与卡片顺序一致）。 */
    @Nullable
    private Button buttonOf(int index) {
        return switch (index) {
            case 0 -> this.sphereButton;
            case 1 -> this.ringButton;
            case 2 -> this.weavingButton;
            default -> null;
        };
    }

    /** 第 {@code index} 张卡的「材料」按钮（顺序与卡片顺序一致）。 */
    @Nullable
    private Button materialsOf(int index) {
        return switch (index) {
            case 0 -> this.sphereMaterials;
            case 1 -> this.ringMaterials;
            case 2 -> this.weavingMaterials;
            default -> null;
        };
    }

    /** 第 {@code index} 张卡的标题键。 */
    private static String labelOf(int index) {
        return switch (index) {
            case 0 -> "gui.voidcore.structure.label.sphere";
            case 1 -> "gui.voidcore.structure.label.ring";
            default -> "gui.voidcore.structure.label.weaving_ring";
        };
    }

    /** 该档卡片是否完整落在卡片区之内（与 {@link #card} 同一条判据）。 */
    private boolean cardFits(int dy) {
        int top = this.top + dy;
        return dy >= START_DY - this.cardScroll
                && top + CARD_H <= this.frameBottom
                && top >= this.top + this.cardViewTop
                && top + CARD_H <= this.top + this.cardViewTop + this.cardViewH;
    }

    /**
     * 留出结构名和右侧两颗按钮的空间。
     */    private int buttonWidth() {
        int bandW = this.bandRight - this.bandLeft;
        return Math.max(0, Math.min(BUTTON_W, (bandW - MIN_TEXT_W - BUTTON_GAP * 2) / 3));
    }

    private void place(@Nullable AbstractWidget button, boolean visible, int x, int y, int w) {
        if (button == null) {
            return;
        }
        button.setX(x);
        button.setY(y);
        button.setWidth(w);
        button.setHeight(BUTTON_H);
        // 纵向越界也藏起来：外框被夹到很短时，宁可没有按钮，也不给一块画在框外/被裁一半的热区。
        button.visible = visible && y + BUTTON_H <= this.frameBottom;
    }

    // ---- 绘制 -----------------------------------------------------------------------------

    /**
     * 画本页主体：三张结构卡 + （有内容时）底部状态行。
     *
     * <p>裁剪到内容带与内容底：极窄 / 极短窗口下多出来的字被切断，而不是画到外框外面去。
     * 卡片区另有一层裁剪（{@link #cardViewTop} 到状态行上沿）：窗口矮到三张卡放不下时，
     * 卡片在那一层里滚动，<b>底部状态行与页脚不受影响</b>。</p>
     */
    void render(GuiGraphics g, CoreStatus status,
                @Nullable StructureConstruction.Progress progress) {
        this.hovers.clear();
        if (this.bandRight - this.bandLeft < MIN_BAND_W || this.frameBottom <= this.top + START_DY) {
            return;
        }
        if (this.configurationOpen) {
            renderConfiguration(g);
            return;
        }
        g.enableScissor(this.bandLeft, this.top + START_DY, this.bandRight, this.frameBottom);
        try {
            if (this.previewTarget != null) {
                renderMaterials(g);
                return;
            }
            int viewBottom = this.top + this.cardViewTop + this.cardViewH;
            g.enableScissor(this.bandLeft, this.top + this.cardViewTop, this.bandRight, viewBottom);
            try {
                for (int i = 0; i < CARD_COUNT; i++) {
                    int dy = cardDy(i);
                    if (cardFits(dy)) {
                        card(g, dy, i, status);
                    }
                }
            } finally {
                g.disableScissor();
            }
            if (maxCardScroll() > 0) {
                drawCardScrollRail(g);
            }
            if (this.statusRowWanted) {
                statusRow(g, progress);
            }        } finally {
            // 必须配对关闭：异常路径下没关会让后面整屏都被裁剪。
            g.disableScissor();
        }
    }

    private void renderConfiguration(GuiGraphics graphics) {
        int y = this.top + 39;
        drawConfigurationLabel(graphics,
                Component.translatable("gui.voidcore.construction.settings.whitelist"),
                this.bandLeft, y + 21, this.whitelistButton.getX() - 4);
        String stateKey = selectedSettings().limitState().name().toLowerCase(java.util.Locale.ROOT);
        String limitHelp = Component.translatable("gui.voidcore.construction.settings.limit_help." + stateKey).getString();
        graphics.drawString(this.font, CoreStatusPanel.clip(this.font, limitHelp,
                        this.bandRight - this.bandLeft),
                this.bandLeft, y + 77, VoidPalette.OUTLINE, false);
        graphics.drawString(this.font,
                Component.translatable("gui.voidcore.construction.settings.entries"),
                this.bandLeft, y + 92, VoidPalette.OUTLINE, false);

        List<ResourceLocation> ids = selectedSettings().whitelist();
        int rowsTop = y + 101;
        for (int row = 0; row < this.visibleWhitelistRows; row++) {
            int index = this.firstWhitelistRow + row;
            if (index >= ids.size()) {
                break;
            }
            int rowY = rowsTop + row * 14;
            String value = CoreStatusPanel.clip(this.font, ids.get(index).toString(),
                    Math.max(0, this.bandRight - this.bandLeft - 52));
            graphics.drawString(this.font, value, this.bandLeft, rowY + 3, VoidPalette.OUTLINE, false);
            this.removeIdButtons.get(row).setY(rowY);
        }
        if (ids.size() > this.visibleWhitelistRows && this.visibleWhitelistRows > 0) {
            graphics.drawString(this.font, "↕", this.bandRight - 8, rowsTop + 3, VoidPalette.OUTLINE, false);
        }
    }

    private void drawConfigurationLabel(GuiGraphics graphics, Component label, int x, int y, int right) {
        String text = CoreStatusPanel.clip(this.font, label.getString(), Math.max(0, right - x));
        graphics.drawString(this.font, text, x, y, VoidPalette.OUTLINE, false);
    }

    /**
     * 卡片区可滚动时在内容带右沿画一条极细的滚动条。
     *
     * <p>不画的话玩家完全看不出「下面还有一张卡」—— 三张卡里的第三张正好是最新加的
     * 虚境编织环，它被藏在框外而不给任何提示，等于这个功能在矮窗口下不存在。</p>
     */
    private void drawCardScrollRail(GuiGraphics g) {
        int railTop = this.top + this.cardViewTop;
        int railH = this.cardViewH;
        if (railH <= 4) {
            return;
        }
        int total = cardsTotalH();
        int thumbH = Math.max(6, Math.min(railH, railH * this.cardViewH / total));
        int travel = Math.max(0, railH - thumbH);
        int max = maxCardScroll();
        // 先乘后除：max 通常远大于 railH（几十 px 对上百 px），
        // 先除会把比例截断成 0 —— 滚动时拇指不动，看起来像滚轮失效。
        int thumbY = railTop + (max <= 0 ? 0 : travel * this.cardScroll / max);
        g.fill(this.bandRight - 2, railTop, this.bandRight, railTop + railH, VoidPalette.INNER);
        g.fill(this.bandRight - 2, thumbY, this.bandRight, thumbY + thumbH, VoidPalette.OUTLINE);
    }

    /**
     * 链路不可用时的整页提示（与树页、读数页同一个组件、同一句文案）。
     *
     * <p>此时<b>不画卡片</b>：两条结构报告都是 {@code CHECKING} 的占位值，把「检测中」画成两张卡
     * 是在描述一个不存在的对象。</p>
     */
    void renderNotice(GuiGraphics g, CoreStatus.Connection connection) {
        this.hovers.clear();
        int centerX = (this.bandLeft + this.bandRight) / 2;
        int centerY = this.top + IDLE_FRAME_DY / 2;
        // 用 OUTLINE（深字）而不是树页那边的 HIGHLIGHT：树页的提示画在 DISABLED 深色视口上，
        // 而这里的底是浅色 PANEL —— 近白字压在浅灰面板上几乎看不见。
        g.drawCenteredString(this.font, CoreStatusPanel.noticeComponent(connection), centerX,
                centerY - 4, VoidPalette.OUTLINE);
    }

    private void renderMaterials(GuiGraphics g) {
        // 显式三分支：新增目标时编译报错，而不是静默显示球体的标题。
        String targetKey = switch (this.previewTarget == null
                ? StructureConstruction.Target.SPHERE : this.previewTarget) {
            case SPHERE -> "gui.voidcore.structure.label.sphere";
            case RING -> "gui.voidcore.structure.label.ring";
            case WEAVING_RING -> "gui.voidcore.structure.label.weaving_ring";
        };
        int right = this.bandRight - (buttonWidth() + BUTTON_GAP) * 2;
        previewLine(g, Component.translatable(targetKey), START_DY + 3, right);

        StructureConstruction.MaterialPreview report = this.preview;
        if (report == null) {
            previewLine(g, Component.translatable("gui.voidcore.construction.materials.wait"),
                    PREVIEW_CORE_DY, this.bandRight);
            return;
        }
        BlockPos core = report.corePos();
        previewLine(g, Component.translatable("gui.voidcore.construction.materials.core",
                core.getX(), core.getY(), core.getZ(), report.dimension().toString()),
                PREVIEW_CORE_DY, this.bandRight);

        if (report.phase() == StructureConstruction.Phase.COMPLETE) {
            previewLine(g, Component.translatable("gui.voidcore.construction.materials.complete"),
                    PREVIEW_SUMMARY_DY, this.bandRight);
            return;
        }
        if (report.phase() != StructureConstruction.Phase.IDLE) {
            StructureConstruction.Progress progress = new StructureConstruction.Progress(report.target(),
                    report.phase(), report.completed(), report.total(), report.position(), report.expected());
            Component status = statusLine(progress);
            if (status != null) {
                previewLine(g, status, PREVIEW_SUMMARY_DY, this.bandRight);
            }
            if (report.position() != null && report.expected() != null) {
                Component detail = StructureCheck.mismatch(FormationState.WRONG_STATE,
                        report.position(), report.expected(), report.completed()).detailMessage();
                if (detail != null) {
                    previewLine(g, detail, PREVIEW_COLUMNS_DY, this.bandRight);
                }
            }
            return;
        }

        int required = report.total() - report.completed();
        int missing = report.materials().stream().mapToInt(StructureConstruction.Material::missing).sum();
        Component summary = Component.translatable("gui.voidcore.construction.materials.summary", required, missing);
        previewLine(g, summary, PREVIEW_SUMMARY_DY, this.bandRight);
        if (this.visibleMaterialRows == 0 && !report.materials().isEmpty()) {
            List<Component> details = new ArrayList<>();
            details.add(summary);
            for (StructureConstruction.Material material : report.materials()) {
                details.add(Component.translatable("gui.voidcore.construction.materials.line",
                        material.item().getDescription(), material.required(), material.missing()));
            }
            int y = this.top + PREVIEW_SUMMARY_DY;
            if (y + this.font.lineHeight <= this.frameBottom) {
                this.hovers.addFirst(new Hover(this.bandLeft, y - 1, this.bandRight - this.bandLeft,
                        this.font.lineHeight + 1, details));
            }
            return;
        }
        drawMaterialRows(g, report.materials());
    }

    private void previewLine(GuiGraphics g, Component line, int dy, int right) {
        int y = this.top + dy;
        if (y + this.font.lineHeight > this.frameBottom) {
            return;
        }
        int width = Math.max(0, right - this.bandLeft);
        String text = CoreStatusPanel.clip(this.font, line.getString(), width);
        g.drawString(this.font, text, this.bandLeft, y, VoidPalette.OUTLINE, false);
        if (!text.equals(line.getString())) {
            this.hovers.add(new Hover(this.bandLeft, y - 1, width, this.font.lineHeight + 1, List.of(line)));
        }
    }

    private void drawMaterialRows(GuiGraphics g, List<StructureConstruction.Material> materials) {
        int count = Math.min(this.visibleMaterialRows, materials.size());
        if (count == 0) {
            return;
        }
        int right = this.bandRight - 6;
        int columnWidth = Math.min(60, (right - this.bandLeft - 20) / 3);
        int requiredRight = right - columnWidth - 4;
        int nameRight = requiredRight - columnWidth - 4;
        int headerY = this.top + PREVIEW_COLUMNS_DY;
        previewLine(g, Component.translatable("gui.voidcore.construction.materials"),
                PREVIEW_COLUMNS_DY, nameRight);
        drawQuantity(g, Component.translatable("gui.voidcore.construction.materials.required").getString(),
                requiredRight, headerY, columnWidth);
        drawQuantity(g, Component.translatable("gui.voidcore.construction.materials.missing").getString(),
                right, headerY, columnWidth);
        int rowsTop = this.top + PREVIEW_ROWS_DY;
        g.fill(this.bandLeft, rowsTop - 3, this.bandRight, rowsTop - 2, VoidPalette.INNER);
        for (int i = 0; i < count; i++) {
            StructureConstruction.Material material = materials.get(this.firstMaterialRow + i);
            ItemStack icon = new ItemStack(material.item());
            int y = rowsTop + i * MATERIAL_ROW_H;
            if (i % 2 == 0) {
                g.fill(this.bandLeft, y, this.bandRight - 4, y + MATERIAL_ROW_H - 1, VoidPalette.SLOT);
            }
            g.renderItem(icon, this.bandLeft + 2, y + 1);
            Component name = icon.getHoverName();
            int nameX = this.bandLeft + 21;
            String clipped = CoreStatusPanel.clip(this.font, name.getString(), Math.max(0, nameRight - nameX));
            g.drawString(this.font, clipped, nameX, y + 5, VoidPalette.OUTLINE, false);
            if (material.missing() > 0) {
                g.fill(right - columnWidth, y + 2, right + 2, y + MATERIAL_ROW_H - 3, VoidPalette.INNER);
            }
            drawQuantity(g, Integer.toString(material.required()), requiredRight, y + 5, columnWidth);
            drawQuantity(g, Integer.toString(material.missing()), right, y + 5, columnWidth);
            this.hovers.add(new Hover(this.bandLeft, y, this.bandRight - this.bandLeft, MATERIAL_ROW_H,
                    List.of(name, Component.translatable("gui.voidcore.construction.materials.summary",
                            material.required(), material.missing()))));
        }
        if (count < materials.size()) {
            int railH = count * MATERIAL_ROW_H;
            int thumbH = Math.max(5, railH * count / materials.size());
            int thumbY = rowsTop + (railH - thumbH) * this.firstMaterialRow / lastMaterialPageStart();
            g.fill(this.bandRight - 2, rowsTop, this.bandRight, rowsTop + railH, VoidPalette.INNER);
            g.fill(this.bandRight - 2, thumbY, this.bandRight, thumbY + thumbH, VoidPalette.OUTLINE);
        }
    }

    private void drawQuantity(GuiGraphics g, String value, int right, int y, int width) {
        String text = CoreStatusPanel.clip(this.font, value, Math.max(0, width));
        g.drawString(this.font, text, right - this.font.width(text), y, VoidPalette.OUTLINE, false);
    }

    private int lastMaterialPageStart() {
        return this.preview == null ? 0 : Math.max(0, this.preview.materials().size() - this.visibleMaterialRows);
    }

    boolean scrollMaterials(double x, double y, double amount) {
        int last = lastMaterialPageStart();
        if (last == 0 || this.visibleMaterialRows == 0 || amount == 0
                || x < this.bandLeft || x >= this.bandRight
                || y < this.top + PREVIEW_COLUMNS_DY || y >= this.frameBottom) {
            return false;
        }
        this.firstMaterialRow = Math.clamp(this.firstMaterialRow - (int) Math.signum(amount), 0, last);
        return true;
    }

    /**
     * 一张结构卡：浅底（{@link VoidPalette#SLOT}）+ 名称 + 紧贴其下的状态字 + 下沿 1px 分隔线。
     *
     * <p>除名称与服务端状态外不加任何字；状态字用 {@link VoidPalette#OUTLINE}（卡片底是浅色，
     * {@code SHADOW} 在像素字体上对比度不够 —— 与读数面板同一结论）。</p>
     */
    private void card(GuiGraphics g, int dy, int index, CoreStatus status) {
        int y0 = this.top + dy;
        if (y0 < this.top + this.cardViewTop || y0 + CARD_H >
                this.top + this.cardViewTop + this.cardViewH) {
            return;   // 滚出可视区 / 窗口太矮：整张卡不画（比画半张好）
        }
        g.fill(this.bandLeft, y0, this.bandRight, y0 + CARD_H, VoidPalette.SLOT);
        g.fill(this.bandLeft, y0 + CARD_H, this.bandRight, y0 + CARD_H + 1, VoidPalette.INNER);

        CoreStatus.FormationReport report = switch (index) {
            case 0 -> status.sphere();
            case 1 -> status.ring();
            case 2 -> status.weavingRing();
            default -> throw new IllegalArgumentException("Invalid structure index: " + index);
        };
        StructureCheck check = toCheck(report);
        Component label = Component.translatable(labelOf(index));
        boolean weavingFormed = index == 2 && check.formed();
        Component statusText = weavingFormed
                ? Component.translatable("gui.voidcore.weaving.status.progress", CoreStatusPanel.weavingPercent(status))
                : CoreStatusPanel.statusComponent(check.state(), kindOf(index));

        int textLeft = this.bandLeft + TEXT_PAD;
        int textRight = this.bandRight - (buttonWidth() + BUTTON_GAP) * 2;
        int textW = Math.max(0, textRight - textLeft);
        if (textW >= MIN_TEXT_W) {
            String labelText = CoreStatusPanel.clip(this.font, label.getString(), textW);
            if (!labelText.isEmpty()) {
                g.drawString(this.font, labelText, textLeft, y0 + LABEL_DY, VoidPalette.OUTLINE, false);
            }
            String statusLine = CoreStatusPanel.clip(this.font, statusText.getString(), textW);
            if (!statusLine.isEmpty()) {
                g.drawString(this.font, statusLine, textLeft, y0 + STATUS_TEXT_DY,
                        VoidPalette.OUTLINE, false);
            }
        }

        // 悬停覆盖卡片里「有字的那一段」（玩家不会为一句 tooltip 去对准 8px 的字）；
        // 右侧按钮区不算：那里有自己的含义（点它就建造），tooltip 糊在按钮上只是挡视线。
        List<Component> lines = new ArrayList<>(2);
        lines.add(Component.translatable("gui.voidcore.structure.tip.header", label, statusText));
        // 细节文案只有一个来源（StructureCheck#detailMessage()）：这里不再自己拼一遍
        // 「期望方块 + 坐标 + 朝向」，否则同一句话会在悬停里出现两遍。
        Component detail = check.detailMessage();
        if (detail != null) {
            lines.add(detail);
        }
        if (index == 1 && check.formed()) {
            lines.add(CoreStatusPanel.ringBonusLine());
        }
        if (weavingFormed) {
            lines.add(CoreStatusPanel.weavingMaterials(status));
            if (!status.weavingComplete()) {
                lines.add(Component.translatable("gui.voidcore.weaving.tip.invest"));
            }
        }
        this.hovers.add(new Hover(this.bandLeft, y0, Math.max(1, textW + TEXT_PAD), CARD_H, lines));
    }

    /** 卡片 {@code index} 的结构种类（决定成型时的专属文案）。 */
    private static CoreStatusPanel.StructureKind kindOf(int index) {
        return switch (index) {
            case 0 -> CoreStatusPanel.StructureKind.SPHERE;
            case 1 -> CoreStatusPanel.StructureKind.RING;
            default -> CoreStatusPanel.StructureKind.WEAVING_RING;
        };
    }

    /**
     * 底部状态 / 进度行。
     *
     * <p>{@code IDLE} 不画任何字（父级明确不要填料）。{@code RUNNING} 一律显示服务端报的
     * <b>真实</b> {@code n/total}：客户端不推进、也不补零，所以「0/7672」只会在服务端真这样报时出现。</p>
     */
    private void statusRow(GuiGraphics g, @Nullable StructureConstruction.Progress progress) {
        Component line = statusLine(progress);
        if (line == null || !this.footerVisible) {
            return;
        }
        int y = this.footerTop;
        if (y + STATUS_H > this.frameBottom) {
            return;
        }
        int textRight = this.bandRight - (this.stopWanted ? buttonWidth() + BUTTON_GAP : 0);
        int textW = Math.max(0, textRight - this.bandLeft);
        String text = CoreStatusPanel.clip(this.font, line.getString(), textW);
        if (!text.isEmpty()) {
            g.drawString(this.font, text, this.bandLeft, y + 4, VoidPalette.OUTLINE, false);
        }
        this.hovers.add(new Hover(this.bandLeft, y, Math.max(1, textW), STATUS_H,
                hoverLines(progress, line)));
    }

    /** 状态行的完整文案（悬停用）：相位一句话 + 有坐标 / 期望方块时补「应在 (x,y,z) 放什么」。 */
    private static List<Component> hoverLines(@Nullable StructureConstruction.Progress progress,
                                              Component phaseLine) {
        List<Component> lines = new ArrayList<>(2);
        lines.add(phaseLine);
        if (progress == null) {
            return lines;
        }
        BlockPos pos = progress.position();
        BlockState expected = progress.expected();
        if (pos != null && expected != null) {
            // 参数顺序与读数页一致（%1$s 方块名、%2$s..%4$s x/y/z），语序由 lang 文件重排。
            lines.add(Component.translatable("gui.voidcore.structure.expected",
                    expected.getBlock().getName(), pos.getX(), pos.getY(), pos.getZ()));
        }
        return lines;
    }

    /**
     * 相位 → 本地化文案（{@code null} = 这一相位不需要一行字）。
     *
     * <p>显式穷举而不是 {@code name().toLowerCase()}：枚举改名时要编译报错，而不是静默丢一句翻译。</p>
     */
    @Nullable
    private static Component statusLine(@Nullable StructureConstruction.Progress progress) {
        if (progress == null) {
            return null;
        }
        StructureConstruction.Phase phase = progress.phase();
        String key = switch (phase) {
            case IDLE -> null;
            case RUNNING -> "gui.voidcore.construction.phase.running";
            case COMPLETE -> "gui.voidcore.construction.phase.complete";
            case LOCKED -> "gui.voidcore.construction.phase.locked";
            case NEEDS_SPHERE -> "gui.voidcore.construction.phase.needs_sphere";
            case PLAYERS_INSIDE -> "gui.voidcore.construction.phase.players_inside";
            case CHUNKS_UNLOADED -> "gui.voidcore.construction.phase.chunks_unloaded";
            case OBSTRUCTED -> "gui.voidcore.construction.phase.obstructed";
            case NO_MATERIAL -> "gui.voidcore.construction.phase.no_material";
            case DENIED -> "gui.voidcore.construction.phase.denied";
            case BLUEPRINT_UNAVAILABLE -> "gui.voidcore.construction.phase.blueprint_unavailable";
            case PAUSED -> "gui.voidcore.construction.phase.paused";
        };
        if (key == null) {
            return null;   // IDLE 不填料
        }
        if (phase == StructureConstruction.Phase.RUNNING) {
            return Component.translatable(key, progress.completed(), progress.total());
        }
        return Component.translatable(key);
    }

    /** 画悬停文案（屏幕在所有绘制之后调用）。返回 {@code true} 表示已经画过一块。 */
    boolean renderTooltips(GuiGraphics g, int mouseX, int mouseY) {
        for (Hover h : this.hovers) {
            if (h.contains(mouseX, mouseY)) {
                g.renderComponentTooltip(this.font, h.lines(), mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    /** 结构报告 → {@link StructureCheck}（客户端重建；{@code matched} 不走线，传 0）。 */
    private static StructureCheck toCheck(CoreStatus.FormationReport report) {
        FormationState state = FormationState.fromId(report.stateId());
        BlockPos pos = report.hasDetail() ? new BlockPos(report.x(), report.y(), report.z()) : null;
        BlockState expected = report.hasDetail() ? Block.stateById(report.blockStateId()) : null;
        return new StructureCheck(state, pos, expected, 0);
    }

    private static FormationState stateOf(CoreStatus.FormationReport report) {
        return FormationState.fromId(report.stateId());
    }

    /**
     * 像素按钮：纯 fill 绘制（零 PNG），浅底深字、禁用压成灰底、倒角左上高光。
     *
     * <p>继承 {@link Button} 是为了拿原生聚焦 / 键盘触发 / 叙述（与页签按钮同一个理由）。
     * 文字按宽度裁剪：英文 "Build" 短，中文「建造」两字，都不会溢出 54px。</p>
     */
    private static final class PixelButton extends Button {

        private final Font font;

        PixelButton(int x, int y, int w, int h, Font font, Component message, OnPress onPress) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
            this.font = font;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            if (w <= 2 || h <= 2) {
                return;
            }
            boolean disabled = !this.active;
            // 倒角：左上高光、右下描边（AE 按钮就是这个方向，与面板的凹陷相反）。
            g.fill(x, y, x + w, y + h, disabled ? VoidPalette.DISABLED : VoidPalette.SLOT);
            g.fill(x, y, x + w, y + 1, disabled ? VoidPalette.INNER : VoidPalette.WHITE);
            g.fill(x, y, x + 1, y + h, disabled ? VoidPalette.INNER : VoidPalette.WHITE);
            g.fill(x, y + h - 1, x + w, y + h, VoidPalette.OUTLINE);
            g.fill(x + w - 1, y, x + w, y + h, VoidPalette.OUTLINE);
            if (isHoveredOrFocused()) {
                // 键盘焦点必须能看出来：内圈一整条高光。
                g.fill(x + 1, y + 1, x + w - 1, y + 2, VoidPalette.OUTLINE);
                g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, VoidPalette.WHITE);
            }
            String text = CoreStatusPanel.clip(this.font, getMessage().getString(), Math.max(0, w - 6));
            if (text.isEmpty()) {
                return;
            }
            int textW = this.font.width(text);
            g.drawString(this.font, text, x + (w - textW) / 2, y + (h - 8) / 2,
                    disabled ? VoidPalette.PANEL : VoidPalette.OUTLINE, false);
        }
    }
}
