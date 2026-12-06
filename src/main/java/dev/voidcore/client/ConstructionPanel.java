package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.menu.CoreStatus;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.StructureCheck;
import dev.voidcore.structure.StructureConstruction;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 终端第三页「多方块建造」（{@code UpgradeTreeScreen} 只负责切页、递状态、转发动作）。
 *
 * <h2>为什么单独一个类</h2>
 * <p>{@code UpgradeTreeScreen} 已有两千行，树 / 队列 / 读数三件事都在里面。建造页是<b>终端专属</b>的
 * 一小片静态版式（两张结构卡 + 一行状态 + 三颗原生按钮），塞进屏幕类只会让那里的阅读成本再涨一截。
 * 本类只做三件事：算几何、按服务端快照决定按钮能不能按、画卡片与悬停文案。</p>
 *
 * <h2>一切都以服务端快照为准（不做乐观更新）</h2>
 * <p>卡片状态读 {@link CoreStatus} 里的两条结构报告（与本屏状态页同一份读数），建造进度读
 * {@code UpgradeTreeMenu#getConstructionProgress()}。客户端<b>不推进任何进度</b>：点按钮只是发一个
 * 原版菜单按钮包（屏幕侧 {@code handleInventoryButtonClick}），下一份快照到达之前界面不动，
 * 所以不会出现「显示建成、其实服务端拒绝了」。</p>
 *
 * <h2>版式（相对面板左上角，父级核定）</h2>
 * <pre>
 * x+8 .. x+w-8     内容带（与读数页同一条左右内缩）
 * y+40   高 28     卡片 1「中央虚空核心」
 * y+71   高 28     卡片 2「物质转换环」（间隔 3px，其间一条 1px 分隔线）
 * y+104  高 16     状态 / 进度行（RUNNING 时右侧接「暂停」按钮）
 * </pre>
 * <p>空闲态外框只到第二张卡下沿（{@link #IDLE_FRAME_DY} ≈ 108px）；真有状态 / 进度行时才长到
 * {@link #FRAME_DY}（≈ 128px）。两张卡片右侧固定留 54px 给原生按钮，文字只用剩下的宽度并做像素裁剪
 * —— 窄窗口下是接口变窄，而不是文字糊到按钮上。</p>
 */
final class ConstructionPanel {

    /** 屏幕侧的动作入口（发包是屏幕的职责：本类不认识网络，也不认识菜单容器）。 */
    interface Actions {

        void build(StructureConstruction.Target target);

        void stop();
    }

    // ---- 几何（相对面板左上角；父级核定的版式，改这里等于改约定）--------------------------

    /** 内容带左右内缩。 */
    private static final int PAD_X = 8;
    /** 第一张卡片上沿。 */
    private static final int START_DY = 40;
    /** 单张卡片高度。 */
    private static final int CARD_H = 28;
    /** 两张卡片之间的间隔（其间画 1px 分隔线）。 */
    private static final int CARD_GAP = 3;
    /** 第二张卡片上沿。 */
    private static final int CARD2_DY = START_DY + CARD_H + CARD_GAP;
    /** 状态 / 进度行上沿（第二张卡之下留 5px）。 */
    private static final int STATUS_DY = CARD2_DY + CARD_H + 5;
    /** 状态 / 进度行高度（与「暂停」按钮同高）。 */
    private static final int STATUS_H = 16;
    /** 内容底部留白。 */
    private static final int BOTTOM_MARGIN = 9;

    /** 空闲态外框高度：两张卡 + 底部留白（≈108px）。 */
    static final int IDLE_FRAME_DY = START_DY + CARD_H * 2 + CARD_GAP + BOTTOM_MARGIN;
    /** 有状态行时的外框高度（多约 20px）。 */
    static final int FRAME_DY = STATUS_DY + STATUS_H + BOTTOM_MARGIN;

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
     * 本页外框高度。
     *
     * @param withStatusRow 是否要画底部状态 / 进度行
     */
    static int frameHeight(boolean withStatusRow) {
        return withStatusRow ? FRAME_DY : IDLE_FRAME_DY;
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
    private Button stopButton;

    /** 本帧「暂停」按钮是否该出现（只有 RUNNING 才有可停的东西）。 */
    private boolean stopWanted;
    /** 本帧是否要状态行（决定外框高度与「暂停」按钮的纵向位置）。 */
    private boolean statusRowWanted;
    /** 本帧控件是否允许可见（离开本页 / 链路不可用时整组撤掉）。 */
    private boolean widgetsAllowed;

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
     * 建三颗按钮并交给屏幕登记。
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
        this.sphereButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.build"),
                b -> actions.build(StructureConstruction.Target.SPHERE));
        this.ringButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.build"),
                b -> actions.build(StructureConstruction.Target.RING));
        this.stopButton = new PixelButton(0, 0, BUTTON_W, BUTTON_H, this.font,
                Component.translatable("gui.voidcore.construction.stop"),
                b -> actions.stop());
        this.widgetsAllowed = false;
        hide(this.sphereButton);
        hide(this.ringButton);
        hide(this.stopButton);
        adder.accept(this.sphereButton);
        adder.accept(this.ringButton);
        adder.accept(this.stopButton);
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
     *
     * @return 本帧是否需要状态行（供屏幕决定外框高度；必须在 {@link #layout} 之前调用）
     */
    boolean update(boolean tabActive, boolean linkUsable, CoreStatus status,
                   @Nullable StructureConstruction.Progress progress) {
        FormationState sphere = stateOf(status.sphere());
        FormationState ring = stateOf(status.ring());
        boolean sphereFormed = sphere == FormationState.FORMED;
        boolean ringFormed = ring == FormationState.FORMED;
        StructureConstruction.Phase phase = progress == null
                ? StructureConstruction.Phase.IDLE : progress.phase();
        boolean running = phase == StructureConstruction.Phase.RUNNING;
        boolean live = tabActive && linkUsable;

        this.widgetsAllowed = live;
        this.stopWanted = live && running;
        this.statusRowWanted = live && phase != StructureConstruction.Phase.IDLE;

        setEnabled(this.sphereButton, live
                && !sphereFormed
                && sphere != FormationState.LOCKED
                && !running);
        setEnabled(this.ringButton, live
                && !ringFormed
                && ring != FormationState.LOCKED
                && !running
                && sphereFormed);
        setEnabled(this.stopButton, this.stopWanted);

        if (!live) {
            hide(this.sphereButton);
            hide(this.ringButton);
            hide(this.stopButton);
        }
        return this.statusRowWanted;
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
        hide(this.sphereButton);
        hide(this.ringButton);
        hide(this.stopButton);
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
        return widget != null
                && (widget == this.sphereButton || widget == this.ringButton || widget == this.stopButton);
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

        int btnW = buttonWidth();
        boolean usable = this.widgetsAllowed && this.bandRight - this.bandLeft >= MIN_BAND_W && btnW > 0;
        int btnX = this.bandRight - btnW;
        // 按钮只在对应卡片真的画出来时才出现：外框被夹短时卡片会整张跳过，
        // 此时留一颗「对着空白按建造」的按钮比没有按钮更糟。判据与 card() 完全一致。
        place(this.sphereButton, usable && cardFits(START_DY),
                btnX, top + START_DY + (CARD_H - BUTTON_H) / 2, btnW);
        place(this.ringButton, usable && cardFits(CARD2_DY),
                btnX, top + CARD2_DY + (CARD_H - BUTTON_H) / 2, btnW);
        place(this.stopButton, usable && this.stopWanted && statusRowFits(),
                btnX, top + STATUS_DY + 1, btnW);
    }

    /** 该档卡片是否完整落在内容底之上（与 {@link #card} 同一条判据）。 */
    private boolean cardFits(int dy) {
        return this.top + dy + CARD_H <= this.frameBottom;
    }

    /** 状态行是否完整落在内容底之上（与 {@link #statusRow} 同一条判据）。 */
    private boolean statusRowFits() {
        return this.top + STATUS_DY + STATUS_H <= this.frameBottom;
    }

    /** 按钮宽度：父级核定 54px，但不把内容带挤没（窄面板下按带宽收窄）。 */
    private int buttonWidth() {
        int bandW = this.bandRight - this.bandLeft;
        return Math.max(0, Math.min(BUTTON_W, bandW - MIN_BAND_W / 2));
    }

    private void place(@Nullable Button button, boolean visible, int x, int y, int w) {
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
     * 画本页主体：两张结构卡 + （有内容时）底部状态行。
     *
     * <p>裁剪到内容带与内容底：极窄 / 极短窗口下多出来的字被切断，而不是画到外框外面去。</p>
     */
    void render(GuiGraphics g, CoreStatus status,
                @Nullable StructureConstruction.Progress progress) {
        this.hovers.clear();
        if (this.bandRight - this.bandLeft < MIN_BAND_W) {
            return;
        }
        g.enableScissor(this.bandLeft, this.top + START_DY, this.bandRight, this.frameBottom);
        try {
            card(g, START_DY, false, "gui.voidcore.structure.label.sphere", status.sphere());
            card(g, CARD2_DY, true, "gui.voidcore.structure.label.ring", status.ring());
            if (this.statusRowWanted) {
                statusRow(g, progress);
            }
        } finally {
            // 必须配对关闭：异常路径下没关会让后面整屏都被裁剪。
            g.disableScissor();
        }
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

    /**
     * 一张结构卡：浅底（{@link VoidPalette#SLOT}）+ 名称 + 紧贴其下的状态字 + 下沿 1px 分隔线。
     *
     * <p>除名称与服务端状态外不加任何字；状态字用 {@link VoidPalette#OUTLINE}（卡片底是浅色，
     * {@code SHADOW} 在像素字体上对比度不够 —— 与读数面板同一结论）。</p>
     */
    private void card(GuiGraphics g, int dy, boolean isRing, String labelKey,
                      CoreStatus.FormationReport report) {
        int y0 = this.top + dy;
        if (y0 + CARD_H > this.frameBottom) {
            return;   // 窗口太矮：整张卡不画（比画半张好）
        }
        g.fill(this.bandLeft, y0, this.bandRight, y0 + CARD_H, VoidPalette.SLOT);
        g.fill(this.bandLeft, y0 + CARD_H, this.bandRight, y0 + CARD_H + 1, VoidPalette.INNER);

        StructureCheck check = toCheck(report);
        Component label = Component.translatable(labelKey);
        Component statusText = CoreStatusPanel.statusComponent(check.state(), isRing);

        int textLeft = this.bandLeft + TEXT_PAD;
        int textRight = this.bandRight - buttonWidth() - BUTTON_GAP;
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
        lines.add(statusText);
        // 细节文案只有一个来源（StructureCheck#detailMessage()）：这里不再自己拼一遍
        // 「期望方块 + 坐标 + 朝向」，否则同一句话会在悬停里出现两遍。
        Component detail = check.detailMessage();
        if (detail != null) {
            lines.add(detail);
        }
        this.hovers.add(new Hover(this.bandLeft, y0, Math.max(1, textW + TEXT_PAD), CARD_H, lines));
    }

    /**
     * 底部状态 / 进度行。
     *
     * <p>{@code IDLE} 不画任何字（父级明确不要填料）。{@code RUNNING} 一律显示服务端报的
     * <b>真实</b> {@code n/total}：客户端不推进、也不补零，所以「0/7672」只会在服务端真这样报时出现。</p>
     */
    private void statusRow(GuiGraphics g, @Nullable StructureConstruction.Progress progress) {
        Component line = statusLine(progress);
        if (line == null) {
            return;
        }
        int y = this.top + STATUS_DY;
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
