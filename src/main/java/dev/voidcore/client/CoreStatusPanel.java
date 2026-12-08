package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.menu.CoreStatus;
import dev.voidcore.modifier.ModifierCollector;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.StructureCheck;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 虚空核心读数面板 —— 终端「核心状态」页与发电核心状态页<b>共用唯一实现</b>。
 *
 * <h2>为什么必须只有一份</h2>
 * <p>两块界面显示的是同一套服务端读数（{@link CoreStatus}）：核心产能、联系度、实际吞吐、
 * 吞吐上限、FE 储量。两边各画一遍，第一次改动就会出现「终端显示 217 AE/t、核心面板显示
 * 217.00 AE/t」或「一边显示 FE 行、一边不显示」这类只靠肉眼比对的分裂。所以几何、格式化、
 * 配色、tooltip 全部收敛到本类，屏幕只负责给出「面板左上角 + 可用宽度 + 密度」。</p>
 *
 * <h2>两档密度（同一套纵向节奏，不是两套布局）</h2>
 * <pre>
 *            COMPACT（发电核心状态页，约 160 宽）    WIDE（终端主体 ≥224 宽）
 * hero 高     28                                     40
 * 标题行      +3                                     +7
 * 主数值      +11（1.5x）                            +18（2.0x）
 * 单位        +15                                    +27
 * 联系度      +32                                    +47
 * 吞吐标签    +43                                    +60
 * 吞吐数值    +53                                    +72
 * FE 行       +62 / 高 10                            +86 / 高 13
 * </pre>
 * <p>数值全部是「相对面板左上角」的偏移，调用方换位置不用改这里。</p>
 *
 * <h2>读数不可信时不显示任何数字</h2>
 * <p>{@link CoreStatus#hasReadings()} 为假（同步中 / 终端断开 / 找不到核心 / 曾经的核心消失）
 * 时只画一条居中的本地化提示，<b>不画</b> hero 与任何数值：把全 0 读数画成「核心产能 0.00」
 * 是一句谎话，而玩家无法分辨「核心真的没产出」与「还没同步」。{@code CORE_NOT_READY} 不同 ——
 * 它算有读数（核心在、数据是真的），所以照常画全部指标，另加一行「未就绪」说明。</p>
 *
 * <h2>文字颜色</h2>
 * <p>面板底是浅色 {@link VoidPalette#PANEL} / {@link VoidPalette#SLOT}，所以浅底上的标签与单位
 * 一律用 {@link VoidPalette#OUTLINE}（深字）。{@link VoidPalette#SHADOW} 在像素字体里对浅底
 * 的对比度不足，只适合做「次要」而非「可读」；<b>仅</b>深色 hero 上用 {@link VoidPalette#SLOT}
 * 压 subdued 的文字（那里是对比度更高的浅字压深底）。</p>
 *
 * <h2>数值格式</h2>
 * <p>窄面板（英文标签 + 大数字）很容易撞车，所以统一走 {@link #compactNumber(double)}：
 * 小于 1000 保留两位小数，之后按 k / M / G / T 压缩，再大退化为科学计数法。
 * 被压缩或截断的数值一律把<b>完整读数</b>放进 tooltip（{@link #renderTooltips}），
 * 玩家永远能拿到精确值。</p>
 *
 * <h2>为什么 tooltip 要延后画</h2>
 * <p>面板是在 {@code renderBg} 里画的（比物品槽与控件都早），而 tooltip 是浮层。
 * 本类在 {@link #draw} 时只<b>记录</b>命中矩形与文案，由屏幕在所有绘制结束之后调
 * {@link #renderTooltips} —— 这样 FE 行、数值 tooltip 与槽位 tooltip 不会互相覆盖。</p>
 */
public final class CoreStatusPanel {

    /** 面板密度：窄（发电核心状态页）/ 宽（终端主体）。 */
    public enum Density {
        COMPACT,
        WIDE
    }

    // ---- 几何（相对面板左上角）-----------------------------------------------------------

    /** 左右内缩：与面板 8px 边距同源，再收一点让描边有呼吸。 */
    static final int PAD = 6;

    private static final int HERO_H_COMPACT = 28;
    private static final int HERO_H_WIDE = 40;

    private static final int CAPTION_Y_COMPACT = 3;
    private static final int CAPTION_Y_WIDE = 7;

    private static final int MAIN_Y_COMPACT = 11;
    private static final int MAIN_Y_WIDE = 18;

    private static final int UNIT_Y_COMPACT = 15;
    private static final int UNIT_Y_WIDE = 27;

    private static final float MAIN_SCALE_COMPACT = 1.5F;
    private static final float MAIN_SCALE_WIDE = 2.0F;

    private static final int CONTACT_Y_COMPACT = 32;
    private static final int CONTACT_Y_WIDE = 47;

    private static final int THR_LABEL_Y_COMPACT = 43;
    private static final int THR_LABEL_Y_WIDE = 60;

    private static final int THR_VALUE_Y_COMPACT = 53;
    private static final int THR_VALUE_Y_WIDE = 72;

    private static final int FE_Y_COMPACT = 62;
    private static final int FE_Y_WIDE = 86;

    private static final int FE_H_COMPACT = 10;
    private static final int FE_H_WIDE = 13;

    private static final int WEAVING_ROW_H = 13;
    static final int CRYSTAL_ROW_H = 10;

    /** 不可信读数时的短内嵌提示高度。 */
    private static final int NOTICE_H_COMPACT = 22;
    private static final int NOTICE_H_WIDE = 26;

    /** 追加在最后一行之后的「核心未就绪」说明高度。 */
    private static final int NOTE_H_COMPACT = 12;
    private static final int NOTE_H_WIDE = 14;

    // ---- 结构状态两行（本轮新增）---------------------------------------------------------

    /**
     * 结构行与上方指标之间的 4px 间隙。
     *
     * <p>为什么是 4 而不是 2（说明行用的那个值）：结构行<b>自带一条分隔线</b>，
     * 线本身占 1px、再要 3px 呼吸，正好 4。说明行没有线，2px 就够 ——
     * 两者节奏不同是刻意的，不是笔误。</p>
     */
    private static final int STRUCTURE_GAP = 4;

    /** 单行结构状态的高度（8px 字 + 上下各 3px，比普通行略松，避免两行粘成一块）。 */
    private static final int STRUCTURE_ROW_H = 14;

    /** 结构状态的行数：中央球体 / 物质转换环 / 虚境编织环（外加可选的环加成行）。 */
    private static final int STRUCTURE_ROWS = 3;

    /** 三行结构状态的总高（含分隔间隙与 1px 分隔线）。 */
    public static final int STRUCTURE_BLOCK_H = STRUCTURE_GAP + 1 + STRUCTURE_ROW_H * STRUCTURE_ROWS;

    /** 右对齐的状态文字与左标签之间至少留的间隔。 */
    private static final int STRUCTURE_LABEL_GAP = 6;

    /** 联系度横条的填充高度（外加 1px 外描边，总高 5）。 */
    private static final int BAR_H = 3;

    /**
     * 联系度超过 100% 时数字与填充用的「深紫灰」。
     *
     * <p><b>为什么不用 {@link VoidPalette#SHADOW}</b>（{@code #878FA5}）：那一档是为
     * <b>深色底</b>上的次要文字准备的，压在浅色 {@link VoidPalette#PANEL} 上时
     * 8px 像素字体的对比度不足，142.5% 这种关键读数会「看得见但读不清」。
     * 这个色比 {@link VoidPalette#OUTLINE} 更偏紫、更沉，与四档的浅色填充形成明确区别，
     * 又仍在同一紫灰家族里（不是新色相）。</p>
     */
    private static final int CONTACT_OVER_CAP = 0xFF5B4773;

    private static final String ELLIPSIS = "...";

    /** 终端主体用宽版的宽度阈值；低于它的调用方拿到 COMPACT 节奏。 */
    public static final int WIDE_MIN_WIDTH = 224;

    // ---- 命中区 ---------------------------------------------------------------------------

    /** 一处可悬停的读数（矩形 + 完整文案）。 */
    private record Hover(int x, int y, int w, int h, List<Component> lines) {

        boolean contains(double mouseX, double mouseY) {
            return mouseX >= this.x && mouseX < this.x + this.w
                    && mouseY >= this.y && mouseY < this.y + this.h;
        }
    }

    /** 本帧记录的命中区（{@link #draw} 每次清空重建）。 */
    private final List<Hover> hovers = new ArrayList<>();

    // ---- 对外接口 -------------------------------------------------------------------------

    /**
     * 面板内容总高（供调用方决定外框高度）。
     *
     * @param status  读数块
     * @param density 密度
     * @param hasNote 是否要在最后追加「未就绪」说明（终端页传 {@code connection == CORE_NOT_READY}）
     */
    public int height(CoreStatus status, Density density, boolean hasNote) {
        return height(status, density, hasNote, false);
    }

    /**
     * 面板内容总高（含结构状态两行）。
     *
     * @param status        读数块
     * @param density       密度
     * @param hasNote       是否在最后追加「未就绪」说明
     * @param withStructure 是否追加 {@link #STRUCTURE_BLOCK_H} 的两行结构状态
     */
    public int height(CoreStatus status, Density density, boolean hasNote, boolean withStructure) {
        boolean readable = status.hasReadings();
        int bottom = readable ? crystalRowTop(status, density) + CRYSTAL_ROW_H
                : contentBottom(false, false, density);
        // 结构行的位置与说明行无关：它紧跟在指标之后。两者同时存在时
        // 结构行在前（它是读数的一部分），说明行在所有内容之后（它是对整块的注解）。
        if (withStructure && readable) {
            bottom += structureHeight(status);
        }
        if (hasNote && readable) {
            bottom += density == Density.WIDE ? NOTE_H_WIDE : NOTE_H_COMPACT;
        }
        return bottom;
    }

    /**
     * 画整块读数面板。
     *
     * @param x     面板左边缘（绝对坐标）
     * @param y     面板上边缘
     * @param width 调用方给的<b>真实可用宽度</b>（不会被强行撑到 160；过窄时按像素截断文字）
     * @param note  {@code null} = 不追加说明；非空 = 追加在最终状态行之后（终端未就绪时）
     * @return 本次实际画到的高度（与 {@link #height} 同源）
     */
    public int draw(GuiGraphics g, Font font, CoreStatus status, int x, int y, int width,
                    Density density, @Nullable Component note) {
        return draw(g, font, status, x, y, width, density, note, false);
    }

    /**
     * 画整块读数面板（可选择追加结构状态两行）。
     *
     * @param withStructure {@code true} = 在指标之后追加两行结构状态（终端状态页用）；
     *                      {@code false} = 只画指标（发电核心状态页保持原样）
     * @return 本次实际画到的高度（与 {@link #height(CoreStatus, Density, boolean, boolean)} 同源）
     */
    public int draw(GuiGraphics g, Font font, CoreStatus status, int x, int y, int width,
                    Density density, @Nullable Component note, boolean withStructure) {
        return draw(g, font, status, x, y, width, density, note, withStructure, 0);
    }

    int draw(GuiGraphics g, Font font, CoreStatus status, int x, int y, int width,
             Density density, @Nullable Component note, boolean withStructure, int claimWidth) {
        this.hovers.clear();
        final int w = Math.max(0, width);
        if (w < 16) {
            return 0;   // 连一条内嵌提示都放不下：不画，由调用方的外框负责说明
        }
        if (!status.hasReadings()) {
            // 没有可信读数时**不画**结构行：结构状态是读数的附加信息，
            // 核心都不在，画「检测中」只会让人以为球体还没建好（用户裁决：连接无读数时跳过行）。
            return drawNotice(g, font, status.connection(), x, y, w, density);
        }
        final boolean wide = density == Density.WIDE;
        final int heroH = wide ? HERO_H_WIDE : HERO_H_COMPACT;

        drawHero(g, font, status, x, y, w, wide, heroH);
        drawContactRow(g, font, status, x, y, w, wide);
        drawThroughput(g, font, status, x, y, w, wide);

        boolean showFe = feVisible(status);
        if (showFe) {
            drawFeRow(g, font, status, x, y, w, wide);
        }
        if (status.weavingTarget() > 0) {
            drawWeavingRow(g, font, status, x + PAD, y + contentBottom(true, showFe, density), w - 2 * PAD);
        }
        int bottom = crystalRowTop(status, density);
        drawCrystalRow(g, font, status, x + PAD, y + bottom, w - 2 * PAD, claimWidth);
        bottom += CRYSTAL_ROW_H;
        if (withStructure) {
            bottom += drawStructureRows(g, font, status, x, y + bottom, w);
        }
        if (note != null) {
            int noteY = bottom + 2;
            int maxW = Math.max(0, w - PAD * 2);
            String raw = note.getString();
            String text = clip(font, raw, maxW);
            g.drawCenteredString(font, text, x + w / 2, noteY, VoidPalette.OUTLINE);
            if (!text.equals(raw)) {
                addHover(x + PAD, noteY - 1, maxW, 10, List.of(note));
            }
            bottom += wide ? NOTE_H_WIDE : NOTE_H_COMPACT;
        }
        return bottom;
    }

    static int crystalRowTop(CoreStatus status, Density density) {
        int weavingHeight = status.weavingTarget() > 0 ? WEAVING_ROW_H : 0;
        return contentBottom(true, feVisible(status), density) + weavingHeight;
    }

    private void drawWeavingRow(GuiGraphics g, Font font, CoreStatus status, int x, int y, int w) {
        if (w < 8) {
            return;
        }
        boolean active = weavingRingActive(status);
        Component label = Component.translatable("gui.voidcore.weaving.progress");
        drawReading(g, font, x, y, w, label.getString(), weavingPercent(status),
                active ? VoidPalette.WEAVING_TEXT : VoidPalette.OUTLINE);

        int top = y + 9;
        g.fill(x, top, x + w, y + WEAVING_ROW_H, VoidPalette.OUTLINE);
        g.fill(x + 1, top + 1, x + w - 1, y + WEAVING_ROW_H - 1, VoidPalette.DISABLED);
        int fill = (w - 2) * weavingPermille(status) / 1000;
        if (fill > 0) {
            g.fill(x + 1, top + 1, x + 1 + fill, y + WEAVING_ROW_H - 1,
                    active ? VoidPalette.WEAVING_THREAD : VoidPalette.SHADOW);
            if (active) {
                for (int stitch = 0; stitch + 1 < fill; stitch += 4) {
                    int thread = top + 1 + (stitch / 4) % 2;
                    g.fill(x + 1 + stitch, thread, x + 3 + stitch, thread + 1, VoidPalette.WEAVING_STITCH);
                }
            }
        }

        List<Component> lines = new ArrayList<>(3);
        lines.add(weavingMaterials(status));
        if (weavingLimitLifted(status)) {
            lines.add(Component.translatable("gui.voidcore.structure.weaving_ring.contact_hint"));
        } else {
            lines.add(Component.translatable(active ? "gui.voidcore.weaving.tip.invest"
                    : "gui.voidcore.weaving.tip.form_ring"));
        }
        lines.add(Component.translatable("gui.voidcore.weaving.tip.effect"));
        addHover(x, y, w, WEAVING_ROW_H, lines);
    }

    private void drawCrystalRow(GuiGraphics g, Font font, CoreStatus status, int x, int y, int w, int claimWidth) {
        if (w < 8) {
            return;
        }
        int rate = status.crystalReturnPercent();
        Component recovery = rate == 0 ? Component.translatable("gui.voidcore.crystal_recovery.locked")
                : Component.translatable("gui.voidcore.crystal_recovery.rate", rate + "%");
        Component pending = Component.translatable("gui.voidcore.crystal_recovery.pending",
                String.format(Locale.ROOT, "%,d", status.pendingCrystals()));
        String right = claimWidth == 0 && status.pendingCrystals() > 0 ? pending.getString() : "";
        drawReading(g, font, x, y + 1, Math.max(0, w - claimWidth), recovery.getString(), right,
                VoidPalette.OUTLINE);

        List<Component> lines = new ArrayList<>(3);
        lines.add(recovery);
        lines.add(Component.translatable(rate == 0 ? "gui.voidcore.crystal_recovery.tip.unlock"
                : "gui.voidcore.crystal_recovery.tip.material"));
        if (status.pendingCrystals() > 0) {
            lines.add(pending);
        }
        addHover(x, y, w, CRYSTAL_ROW_H, lines);
    }

    private static void drawReading(GuiGraphics g, Font font, int x, int y, int w, String label,
                                    String value, int valueColor) {
        String reading = clip(font, value, w);
        int right = x + w - font.width(reading);
        int labelWidth = Math.max(0, right - x - (reading.isEmpty() ? 0 : 4));
        g.drawString(font, clip(font, label, labelWidth), x, y, VoidPalette.OUTLINE, false);
        g.drawString(font, reading, right, y, valueColor, false);
    }

    private static int weavingPermille(CoreStatus status) {
        if (status.weavingTarget() <= 0) {
            return 0;
        }
        return (int) Math.clamp(1_000L * status.weavingInvested() / status.weavingTarget(), 0, 1000);
    }

    static String weavingPercent(CoreStatus status) {
        return String.format(Locale.ROOT, "%.1f%%", weavingPermille(status) / 10.0D);
    }

    static Component weavingMaterials(CoreStatus status) {
        return Component.translatable("gui.voidcore.weaving.progress.amount",
                String.format(Locale.ROOT, "%,d", status.weavingInvested()),
                String.format(Locale.ROOT, "%,d", status.weavingTarget()));
    }

    private static boolean weavingLimitLifted(CoreStatus status) {
        return weavingRingActive(status) && status.weavingComplete();
    }

    // ---- 结构状态（终端状态页专属）----------------------------------------------------

    /**
     * 三行多方块结构状态：左「中央虚空核心」/「物质转换环」/「虚境编织环」，右本地化状态；
     * 物质转换环成型时显示「加成生效」，编织百分比在上方读数区单列。
     *
     * <p><b>只画状态，不画进度</b>：这几行回答的是「建成了吗 / 差哪一块」，
     * 而不是「建了百分之几」—— 报数（{@code matched}）没有同步下来（每个报告只有 5 个槽：
     * 饼干 state id、xyz、状态 id），画一个凭 0 推出的「0/512」是编数据。</p>
     *
     * <p><b>标签与状态都按真实字宽裁剪</b>：中文短、英文长，把「中央虚空核心 / Void core」
     * 与「蓝图不可用 / Blueprint unavailable」塞进 160px 时，窄窗口下必然撞车。
     * 这里先量状态字宽，标签只能用「状态左沿 - 6」的宽度；状态自己再按行宽裁剪 ——
     * 任一端被截断就把完整文案放进悬停矩形，玩家仍能读到全文。</p>
     *
     * <p><b>悬停矩形覆盖整行</b>（不是只有文字那一小块）：行高 14px，
     * 玩家不会为了一句 tooltip 去对准 8px 的字。</p>
     *
     * @param yTop 结构块的上沿（= 指标的最后一条基线，由 {@link #draw} 传入）
     * @return 本次实际占用的高度（含 4px 间隙 + 1px 分隔线 + 三行）
     */
    public int drawStructureRows(GuiGraphics g, Font font, CoreStatus status, int x, int yTop, int w) {
        final int innerLeft = x + PAD;
        final int innerRight = x + w - PAD;
        final int rowW = innerRight - innerLeft;
        if (rowW < 8) {
            return structureHeight(status);
        }
        final int lineY = yTop + STRUCTURE_GAP;
        // 1px 内凹分隔线：与 FE 行上沿、读数面板里的其它分隔线同色（INNER），
        // 不新造色，也不画成粗框 —— 它只是「指标到此为止，下面是结构」的呼吸。
        g.fill(innerLeft, lineY, innerRight, lineY + 1, VoidPalette.INNER);

        int rowY = lineY + 1;
        drawStructureRow(g, font, status.sphere(), innerLeft, innerRight, rowW, rowY,
                "gui.voidcore.structure.label.sphere", StructureKind.SPHERE);
        drawStructureRow(g, font, status.ring(), innerLeft, innerRight, rowW,
                rowY + STRUCTURE_ROW_H, "gui.voidcore.structure.label.ring", StructureKind.RING);
        drawStructureRow(g, font, status.weavingRing(), innerLeft, innerRight, rowW,
                rowY + 2 * STRUCTURE_ROW_H, "gui.voidcore.structure.label.weaving_ring",
                StructureKind.WEAVING_RING);
        if (ringBonusActive(status)) {
            // 批次 / 效率行始终紧跟三行结构报告之后（旧环的行为一字不改）。
            int bonusY = rowY + STRUCTURE_ROWS * STRUCTURE_ROW_H;
            Component bonus = ringBonusLine();
            g.drawString(font, clip(font, bonus.getString(), rowW), innerLeft, bonusY, VoidPalette.OUTLINE, false);
            addHover(innerLeft, bonusY - 2, rowW, STRUCTURE_ROW_H, List.of(bonus));
        }
        return structureHeight(status);
    }

    private static int structureHeight(CoreStatus status) {
        return STRUCTURE_BLOCK_H + (ringBonusActive(status) ? STRUCTURE_ROW_H : 0);
    }

    private static boolean ringBonusActive(CoreStatus status) {
        return FormationState.fromId(status.sphere().stateId()) == FormationState.FORMED
                && FormationState.fromId(status.ring().stateId()) == FormationState.FORMED;
    }

    /** 编织环成型时，已投入的结晶才能提供加成。 */
    static boolean weavingRingActive(CoreStatus status) {
        return FormationState.fromId(status.weavingRing().stateId()) == FormationState.FORMED;
    }

    static Component ringBonusLine() {
        return Component.translatable("gui.voidcore.structure.ring.benefits",
                String.format(Locale.ROOT, "%+.2f", ModifierCollector.RING_BATCH_RATIO_BONUS),
                String.format(Locale.ROOT, "%.2f", 1.0D + ModifierCollector.RING_EFFICIENCY_BONUS));
    }

    /**
     * 画一行结构状态。
     *
     * @param kind 该行描述的是哪个结构（决定「已成型」时的专属文案）
     */
    private void drawStructureRow(GuiGraphics g, Font font, CoreStatus.FormationReport report,
                                  int innerLeft, int innerRight, int rowW, int rowY,
                                  String labelKey, StructureKind kind) {
        StructureCheck check = toCheck(report);
        FormationState state = check.state();
        Component statusText = statusComponent(state, kind);
        Component label = Component.translatable(labelKey);

        // 状态右对齐：先量它，标签只能用剩下的宽度。
        String statusRaw = statusText.getString();
        String statusTextClipped = clip(font, statusRaw, rowW);
        int statusW = font.width(statusTextClipped);
        int statusX = Math.max(innerLeft, innerRight - statusW);
        int labelMax = Math.max(0, (statusX - STRUCTURE_LABEL_GAP) - innerLeft);
        String labelRaw = label.getString();
        String labelText = clip(font, labelRaw, labelMax);

        // 状态被裁到只剩省略号时把它整个让出去：半个状态字比没有更误导。
        if (statusTextClipped.equals(ELLIPSIS)) {
            statusTextClipped = "";
            // statusX 在这里不再有意义（状态不画了），但仍按「贴右沿」算，
            // 让下面的 tooltip 组装拿到一个一致的几何，而不是留一个旧值。
            statusX = innerRight;
            labelText = clip(font, labelRaw, Math.max(0, rowW));
        }

        if (!labelText.isEmpty()) {
            g.drawString(font, labelText, innerLeft, rowY, VoidPalette.OUTLINE, false);
        }
        if (!statusTextClipped.isEmpty()) {
            // 一律 OUTLINE（深字压浅底）：结构行落在浅色面板上，SHADOW 在像素字体里对比度不足。
            g.drawString(font, statusTextClipped, statusX, rowY, VoidPalette.OUTLINE, false);
        }

        List<Component> lines = structureTooltip(statusText, check, labelRaw, statusRaw, labelText,
                statusTextClipped);
        addHover(innerLeft, rowY - 2, rowW, STRUCTURE_ROW_H, lines);
    }

    /**
     * 一行的悬停文案：一句状态 + <b>唯一一份</b>细节（{@link StructureCheck#detailMessage()}）。
     *
     * <p><b>不再自己拼「期望方块 + 坐标 + 朝向」</b>：{@code detailMessage()} 给的就是
     * 「应在 (x,y,z) 放置 X 朝向 Y」，早先这里又手拼了一遍 {@code structure.expected} 与一段
     * 朝向追加逻辑，于是同一条信息在悬停里出现两遍，而且两处的朝向判定规则
     * （{@code FACING → HORIZONTAL_FACING → AXIS}）迟早会分叉。现在只调用一次共享实现。</p>
     */
    private static List<Component> structureTooltip(Component statusText, StructureCheck check,
                                                    String labelRaw, String statusRaw,
                                                    String labelText, String statusClipped) {
        List<Component> lines = new ArrayList<>(2);
        // 截断时把两端完整文案都放进来（否则玩家只能看到半截）。
        if (!labelText.equals(labelRaw) || !statusClipped.equals(statusRaw)) {
            lines.add(Component.translatable("gui.voidcore.structure.tip.header", labelRaw, statusRaw));
        } else {
            lines.add(statusText);
        }
        Component detail = check.detailMessage();
        if (detail != null) {
            lines.add(detail);
        }
        return lines;
    }

    /**
     * 线格式报告 → {@link StructureCheck}（客户端重建）。
     *
     * <p>{@code matched} 不参与线格式（每个报告只有 5 个槽），这里传 0：
     * 本类不使用它的数值 —— 报数在客户端没有可信来源，凭 0 反推会画出编造的数字。
     * 但重建本身仍然有价值：{@link StructureCheck#detailMessage()} 之类的服务端口径文案
     * 由同一个 record 提供，客户端不必自己拼一套说法。</p>
     *
     * <p>{@code stateId} 越界时 {@link FormationState#fromId} 会退化成 {@code CHECKING}
     * —— 坏包让界面停在「检测中」，而不是崩客户端或显示一个不存在的状态。</p>
     */
    private static StructureCheck toCheck(CoreStatus.FormationReport report) {
        FormationState state = FormationState.fromId(report.stateId());
        BlockPos pos = report.hasDetail()
                ? new BlockPos(report.x(), report.y(), report.z())
                : null;
        BlockState expected = report.hasDetail() ? Block.stateById(report.blockStateId()) : null;
        return new StructureCheck(state, pos, expected, 0);
    }

    /** 结构种类用于选择成型状态的文案。 */
    public enum StructureKind {
        SPHERE,
        RING,
        WEAVING_RING
    }

    /**
     * 结构状态 → 本地化文案。
     *
     * @param kind 物质转换环成型时显示「加成生效」。
     */
    public static Component statusComponent(FormationState state, StructureKind kind) {
        if (state == FormationState.FORMED) {
            return switch (kind) {
                case RING -> Component.translatable("gui.voidcore.structure.ring.active");
                case SPHERE, WEAVING_RING -> Component.translatable(stateKey(state));
            };
        }
        return Component.translatable(stateKey(state));
    }

    /**
     * 枚举 → 本地化键，<b>显式穷举</b>而不是 {@code name().toLowerCase()}。
     *
     * <p>为什么不用小写化：{@code NO_CONTROLLER} 的小写是 {@code no_controller}，
     * 这没问题；但中文/其它语言里同一个键必须能被 {@code grep} 到，而生成式的键在
     * lang 文件里根本没有对应行 —— 漏掉一个状态时，玩家会在界面上看到
     * {@code gui.voidcore.structure.state.formed} 这种原始键名。
     * 穷举 + switch 让「新增枚举成员」变成一次编译错误，而不是一次线上漏翻。</p>
     */
    static String stateKey(FormationState state) {
        return switch (state) {
            case CHECKING -> "gui.voidcore.structure.state.checking";
            case LOCKED -> "gui.voidcore.structure.state.locked";
            case MISSING_BLOCK -> "gui.voidcore.structure.state.missing_block";
            case WRONG_STATE -> "gui.voidcore.structure.state.wrong_state";
            case CHUNKS_UNLOADED -> "gui.voidcore.structure.state.chunks_unloaded";
            case FORMED -> "gui.voidcore.structure.state.formed";
            case NEEDS_SPHERE -> "gui.voidcore.structure.state.needs_sphere";
            case NO_CONTROLLER -> "gui.voidcore.structure.state.no_controller";
            case BLUEPRINT_UNAVAILABLE -> "gui.voidcore.structure.state.blueprint_unavailable";
        };
    }

    /**
     * 画本帧命中的读数 tooltip。必须在<b>所有</b>绘制之后调用（浮层）。
     *
     * @return {@code true} = 画了 tooltip（调用方可据此跳过别的 tooltip）
     */
    public boolean renderTooltips(GuiGraphics g, Font font, int mouseX, int mouseY) {
        for (Hover hover : this.hovers) {
            if (hover.contains(mouseX, mouseY)) {
                g.renderComponentTooltip(font, hover.lines(), mouseX, mouseY);
                return true;
            }
        }
        return false;
    }

    /** 清空命中区（切页 / 面板不再绘制时调用，避免上一帧的矩形残留）。 */
    public void clearHovers() {
        this.hovers.clear();
    }

    /**
     * 是否该画 FE 缓冲行：FE 模式、或缓冲里真的有东西。
     *
     * <p>本地判定而不是问 record：{@code CoreStatus} 只保留「连接状态 + 读数」这一组字段，
     * 「要不要显示 FE」是展示层的问题，把它留在展示层，服务端就不必为一个视图开关背负担。</p>
     */
    private static boolean feVisible(CoreStatus status) {
        return status.mode() == CoreStatus.OutputMode.FE || status.storedFe() > 0;
    }

    // ---- hero（深色主数值块）--------------------------------------------------------------

    /**
     * 深色 hero：整块 {@link VoidPalette#OUTLINE}，内侧 1px {@link VoidPalette#DISABLED} 倒角。
     *
     * <p>为什么标题与模式<b>右对齐 + 先算碰撞</b>：英文 "Core generation" 与 "AE direct"
     * 在 160 宽里足够，但终端窄窗口下两者会叠在一起（中文不会，英文会）。
     * 所以模式先右对齐定位，标题只画到「模式左沿 - 4px」，超出就按像素宽度打省略号。</p>
     *
     * <p>这里的文字是<b>浅压深</b>（{@link VoidPalette#HIGHLIGHT} / {@link VoidPalette#SLOT}），
     * 与浅底面板的深字规则相反 —— 见类注释「文字颜色」。</p>
     */
    private void drawHero(GuiGraphics g, Font font, CoreStatus status, int x, int y, int w,
                          boolean wide, int heroH) {
        g.fill(x, y, x + w, y + heroH, VoidPalette.OUTLINE);
        // 1px DISABLED 倒角：上 + 左各一条，模拟 AE 面板「左上来光」的内凹边。
        if (w > 2) {
            g.fill(x + 1, y + 1, x + w - 1, y + 2, VoidPalette.DISABLED);
        }
        g.fill(x + 1, y + 1, x + 2, y + heroH - 1, VoidPalette.DISABLED);

        final int innerLeft = x + PAD;
        final int innerRight = x + w - PAD;
        if (innerRight - innerLeft < 8) {
            return;   // 太窄：只留色块，不写半截字
        }
        final int captionY = y + (wide ? CAPTION_Y_WIDE : CAPTION_Y_COMPACT);

        Component mode = modeComponent(status.mode());
        String modeText = clip(font, mode.getString(), Math.max(0, innerRight - innerLeft));
        int modeW = font.width(modeText);
        int modeX = Math.max(innerLeft, innerRight - modeW);
        // 标题可用宽度 = 模式左沿 - 4；<=0 时整条省略（不硬挤成两个字符）。
        int capMax = modeX - 4 - innerLeft;
        Component caption = Component.translatable("gui.voidcore.core_status.generation");
        String capText = clip(font, caption.getString(), Math.max(0, capMax));
        if (!capText.isEmpty()) {
            g.drawString(font, capText, innerLeft, captionY, VoidPalette.SLOT, false);
        }
        if (!modeText.isEmpty()) {
            g.drawString(font, modeText, modeX, captionY, VoidPalette.SLOT, false);
        }

        // ---- 主数值：AE/t（服务端给的「注入网格前」的标称产能）----
        float scale = wide ? MAIN_SCALE_WIDE : MAIN_SCALE_COMPACT;
        int mainY = y + (wide ? MAIN_Y_WIDE : MAIN_Y_COMPACT);
        int unitY = y + (wide ? UNIT_Y_WIDE : UNIT_Y_COMPACT);

        Component unit = Component.translatable("gui.voidcore.core_status.unit.ae");
        int unitSpace = Math.max(0, innerRight - innerLeft);
        String unitText = clip(font, unit.getString(), unitSpace);
        int unitW = font.width(unitText);
        double perTick = status.aePerTick();
        String value = compactNumber(perTick);

        // 主数值 + 单位必须落在 hero 内：先算未被缩放的最大字宽，再按需截断。
        int valueMaxScaled = Math.max(8, innerRight - innerLeft - 3 - unitW);
        int valueMaxRaw = Math.max(4, (int) Math.floor(valueMaxScaled / scale));
        value = clip(font, value, valueMaxRaw);

        g.pose().pushPose();
        g.pose().translate((float) innerLeft, (float) mainY, 0.0F);
        g.pose().scale(scale, scale, 1.0F);
        g.drawString(font, value, 0, 0, VoidPalette.HIGHLIGHT, false);
        g.pose().popPose();

        int valueW = (int) Math.ceil(font.width(value) * scale);
        int unitX = innerLeft + valueW + 3;
        if (unitX + unitW <= innerRight) {
            g.drawString(font, unitText, unitX, unitY, VoidPalette.SLOT, false);
        }

        addHover(innerLeft, mainY, Math.max(1, innerRight - innerLeft),
                Math.max(1, (int) Math.ceil(8 * scale)),
                List.of(Component.translatable("gui.voidcore.core_status.tip.generation",
                        fullNumber(perTick))));
    }

    // ---- 联系度 ---------------------------------------------------------------------------

    /**
     * 联系度行：左标签、右数字、中间 slim 深色横条（含 25/50/75% 刻度）。
     *
     * <p><b>低档位对比度</b>：档位色在 250‰ 以下是 {@link VoidPalette#DISABLED}，与横条轨道同色 ——
     * 那样「有一点联系」和「一点都没有」看起来一样。这里把最低档提到
     * {@link VoidPalette#SHADOW}（下一档的色阶），不新增色相：这是可读性下限，不是新档位。</p>
     *
     * <h2>超过 100%（虚境编织环成型后）</h2>
     * <p>服务端会报出 &gt;1000‰ 的真实值，这里是<b>唯一</b>负责「读起来是什么样」的地方：</p>
     * <ul>
     *   <li><b>数字画真实值</b>（142.5%），不再夹到 100.0% —— 夹掉它等于把玩家刚建好的
     *       那个环的效果藏起来；</li>
     *   <li><b>横条填充恒在 0..1</b>：条是「相对 100% 的进度尺」，超出的部分没有像素可以画，
     *       按比例放大就会画到轨道外面去（那是像素溢出，不是超限显示）；</li>
     *   <li><b>超限时数字与填充换成深紫灰</b>（{@link #CONTACT_OVER_CAP}）：
     *       与四档硬切的浅色形成对比，玩家一眼看出「这条已经超出刻度尺」，
     *       同时不引入新色相（07 铁律：只用调色板里的颜色）。</li>
     * </ul>
     *
     * <p><b>窄面板 / 大数字</b>：数字照旧按像素宽度裁剪，裁掉时完整读数进 tooltip
     * （{@link #renderTooltips}）—— 142.5% 比 99.9% 宽一点点，英文标签下正好会撞。</p>
     */
    private void drawContactRow(GuiGraphics g, Font font, CoreStatus status, int x, int y, int w,
                                boolean wide) {
        final int rowY = y + (wide ? CONTACT_Y_WIDE : CONTACT_Y_COMPACT);
        final int innerLeft = x + PAD;
        final int innerRight = x + w - PAD;
        final int rowW = innerRight - innerLeft;
        if (rowW < 8) {
            return;
        }

        // 真实值（可能 >1000）：负数仍是坏包，夹到 0；上限只用来防止溢出格式化。
        final int permille = Math.max(0, status.contactPermille());
        // 条只认 0..1000 —— 与像素宽度无关，纯粹是「尺子有多长」。
        final int barPermille = Math.min(permille, 1000);
        final boolean overCap = permille > 1000;
        final String number = String.format(Locale.ROOT, "%.1f%%", permille / 10.0D);
        // 数字按像素宽裁剪（窄面板 / 142.5% 这种更宽的值都会撞），裁掉时整串进 tooltip。
        String numberText = clip(font, number, rowW);
        int numberW = font.width(numberText);
        int numberX = innerRight - numberW;

        // 标签可用宽度 = 数字左沿 - 间距；窄到放不下就先把数字让出去（数字是信息主体）。
        int labelMax = Math.max(0, (numberX - 4) - innerLeft);
        Component label = Component.translatable("gui.voidcore.core_status.contact");
        String labelRaw = label.getString();
        String labelText = clip(font, labelRaw, labelMax);
        int labelW = font.width(labelText);
        // 超限时数字与填充都用「深紫灰」：浅色 PANEL 上 SHADOW（#878FA5）对比度不足，
        // 8px 像素字体下几乎读不出来；这个色比 OUTLINE 更紫更沉，既区别于四档的浅色，
        // 又不引入新的色相家族（仍是同一紫灰系）。
        final int numberColor = overCap ? CONTACT_OVER_CAP : VoidPalette.OUTLINE;
        if (!labelText.isEmpty()) {
            g.drawString(font, labelText, innerLeft, rowY, VoidPalette.OUTLINE, false);
        }
        if (!numberText.isEmpty()) {
            g.drawString(font, numberText, innerRight - numberW, rowY, numberColor, false);
        }

        int barX = innerLeft + labelW + 4;
        int barRight = numberX - 4;
        if (barRight - barX >= 12) {
            int barTop = rowY + 2;
            // 轨道：外描边 + 深色内槽（「slim dark bar」）
            g.fill(barX, barTop, barRight, barTop + BAR_H + 2, VoidPalette.OUTLINE);
            g.fill(barX + 1, barTop + 1, barRight - 1, barTop + BAR_H + 1, VoidPalette.DISABLED);
            int barW = barRight - barX - 2;
            // 填充比例恒在 [0,1]：>100% 不会把色块画到轨道外（见方法注释）。
            int filled = Math.round(barW * (barPermille / 1000.0F));
            filled = Math.clamp(filled, 0, barW);
            if (filled > 0) {
                int color = overCap ? CONTACT_OVER_CAP : VoidPalette.contactTier(barPermille);
                if (color == VoidPalette.DISABLED) {
                    color = VoidPalette.SHADOW;   // 见方法注释：与轨道同色会「看不见」
                }
                g.fill(barX + 1, barTop + 1, barX + 1 + filled, barTop + BAR_H + 1, color);
            }
            // 25 / 50 / 75% 刻度：压在整个条上，任何填充比例下都能读出分档。
            for (int i = 1; i <= 3; i++) {
                int tickX = barX + 1 + Math.round(barW * i / 4.0F);
                g.fill(tickX, barTop + 1, tickX + 1, barTop + BAR_H + 1, VoidPalette.OUTLINE);
            }
        }

        List<Component> tip = new ArrayList<>(2);
        tip.add(Component.translatable("gui.voidcore.core_status.tip.contact", number));
        if (status.weavingTarget() > 0) {
            tip.add(Component.translatable(weavingLimitLifted(status)
                    ? "gui.voidcore.structure.weaving_ring.contact_hint"
                    : "gui.voidcore.weaving.tip.limit"));
        }
        addHover(innerLeft, rowY - 1, rowW, 10, tip);
    }

    // ---- 吞吐两列 -------------------------------------------------------------------------

    /**
     * 吞吐两列：左「实际吞吐」/ 右「吞吐上限」，中间 1px 分隔，数值统一「单位/秒」。
     *
     * <p>数值来自 {@link CoreStatus#actualPerSecond()} / {@link CoreStatus#limitPerSecond()} ——
     * <b>服务端已经换算好的每秒值</b>，客户端不再乘 20、也不从配置推算。
     * 这正是旧实现那个「显示值小 20 倍」bug 的根因（把 /tick 塞进 /s 的占位符）。</p>
     */
    private void drawThroughput(GuiGraphics g, Font font, CoreStatus status, int x, int y, int w,
                                boolean wide) {
        final int labelY = y + (wide ? THR_LABEL_Y_WIDE : THR_LABEL_Y_COMPACT);
        final int valueY = y + (wide ? THR_VALUE_Y_WIDE : THR_VALUE_Y_COMPACT);
        final int innerLeft = x + PAD;
        final int innerRight = x + w - PAD;
        final int mid = x + w / 2;

        int leftColW = Math.max(0, mid - 2 - innerLeft);
        int rightColW = Math.max(0, innerRight - (mid + 4));
        if (leftColW < 8 && rightColW < 8) {
            return;
        }

        Component leftLabel = Component.translatable("gui.voidcore.core_status.actual");
        Component rightLabel = Component.translatable("gui.voidcore.core_status.limit");
        String leftText = clip(font, leftLabel.getString(), leftColW);
        String rightText = clip(font, rightLabel.getString(), rightColW);
        if (!leftText.isEmpty()) {
            g.drawString(font, leftText, innerLeft, labelY, VoidPalette.OUTLINE, false);
        }
        if (!rightText.isEmpty()) {
            g.drawString(font, rightText, mid + 4, labelY, VoidPalette.OUTLINE, false);
        }

        // 列间 1px 分隔（只跨两行文字，不画成整块边框）
        g.fill(mid + 1, labelY - 1, mid + 2, valueY + 8, VoidPalette.SLOT);

        drawRate(g, font, status.actualPerSecond(), innerLeft, valueY, leftColW,
                "gui.voidcore.core_status.tip.actual");
        drawRate(g, font, status.limitPerSecond(), mid + 4, valueY, rightColW,
                "gui.voidcore.core_status.tip.limit");
    }

    /** 一列速率：数字 + 「单位/秒」；列宽不够时截数字、实在放不下连单位一起省。 */
    private void drawRate(GuiGraphics g, Font font, double perSecond, int x, int y, int colW,
                          String tipKey) {
        if (colW <= 0) {
            return;
        }
        Component unit = Component.translatable("gui.voidcore.core_status.unit.per_second");
        String unitText = clip(font, unit.getString(), colW);
        int unitW = font.width(unitText);
        int numberMax = Math.max(0, colW - 3 - unitW);
        String number = clip(font, compactNumber(perSecond), numberMax);
        int numberW = font.width(number);
        if (!number.isEmpty()) {
            g.drawString(font, number, x, y, VoidPalette.OUTLINE, false);
        }
        if (numberW + 3 + unitW <= colW) {
            g.drawString(font, unitText, x + numberW + 3, y, VoidPalette.OUTLINE, false);
        }
        addHover(x, y - 1, colW, 10,
                List.of(Component.translatable(tipKey, fullNumber(perSecond))));
    }

    // ---- FE 缓冲行 ------------------------------------------------------------------------

    /**
     * FE 储量行：SLOT 底 + 深字，左标签、右「存量 / 容量 FE」。
     *
     * <p><b>容量为 0 不做除法</b>：{@code capacityFe == 0} 是合法配置（等于关掉这个缓冲），
     * 此时只呈现「0 / 0 FE」，不画任何比例 —— 比例计算会得到 NaN，而 NaN 喂进宽度计算
     * 就是一次「这一行画不出来」。</p>
     */
    private void drawFeRow(GuiGraphics g, Font font, CoreStatus status, int x, int y, int w,
                           boolean wide) {
        final int rowY = y + (wide ? FE_Y_WIDE : FE_Y_COMPACT);
        final int rowH = wide ? FE_H_WIDE : FE_H_COMPACT;
        final int innerLeft = x + PAD;
        final int innerRight = x + w - PAD;
        final int rowW = innerRight - innerLeft;
        if (rowW < 8) {
            return;
        }

        g.fill(innerLeft - 2, rowY, innerRight + 2, rowY + rowH, VoidPalette.SLOT);
        g.fill(innerLeft - 2, rowY, innerRight + 2, rowY + 1, VoidPalette.INNER);

        int textY = rowY + (rowH - 8) / 2;
        Component label = Component.translatable("gui.voidcore.core_status.fe_stored");

        int stored = Math.max(0, status.storedFe());
        int capacity = Math.max(0, status.capacityFe());
        String full = String.format(Locale.ROOT, "%,d / %,d FE", stored, capacity);
        // 右对齐的值先量宽度，标签只能用到「值左沿 - 4」。值本身过长时先压缩再截断。
        int labelMax = Math.max(0, rowW - 4 - font.width(full));
        String labelText = clip(font, label.getString(), labelMax);
        if (labelText.equals(ELLIPSIS)) {
            labelMax = 0;   // 只剩省略号没有信息量：干脆不画，把整行宽度让给数值
            labelText = "";
        }
        int labelW = font.width(labelText);

        int valueMax = Math.max(0, rowW - labelW - 4);
        String value = full;
        if (font.width(value) > valueMax) {
            value = compactNumber(stored) + " / " + compactNumber(capacity) + " FE";
        }
        value = clip(font, value, valueMax);

        if (!labelText.isEmpty()) {
            g.drawString(font, labelText, innerLeft, textY, VoidPalette.OUTLINE, false);
        }
        if (!value.isEmpty()) {
            g.drawString(font, value, innerRight - font.width(value), textY,
                    VoidPalette.OUTLINE, false);
        }
        addHover(innerLeft, rowY, rowW, rowH,
                List.of(Component.translatable("gui.voidcore.core_status.tip.fe", full)));
    }

    // ---- 不可信读数 -----------------------------------------------------------------------

    /** 短内嵌提示（同步中 / 终端断开 / 找不到核心 / 核心消失）。 */
    private int drawNotice(GuiGraphics g, Font font, CoreStatus.Connection connection, int x, int y,
                           int w, Density density) {
        boolean wide = density == Density.WIDE;
        int h = wide ? NOTICE_H_WIDE : NOTICE_H_COMPACT;
        g.fill(x, y, x + w, y + h, VoidPalette.SLOT);
        g.fill(x, y, x + w, y + 1, VoidPalette.INNER);
        g.fill(x, y + h - 1, x + w, y + h, VoidPalette.INNER);

        Component message = noticeComponent(connection);
        String raw = message.getString();
        String text = clip(font, raw, Math.max(0, w - PAD * 2));
        g.drawCenteredString(font, text, x + w / 2, y + (h - 8) / 2, VoidPalette.OUTLINE);
        if (!text.equals(raw)) {
            addHover(x, y, w, h, List.of(message));
        }
        return h;
    }

    /**
     * 连接状态 → 本地化提示（终端页与核心页共用同一批文案）。
     *
     * <p>{@code CORE_NOT_READY} 有<b>自己的</b>文案：它是有读数的状态，正常路径下由调用方
     * 追加在面板末尾而不是走这里 —— 但两个入口共用一个枚举，漏掉它就会让「核心找到但没通电」
     * 落到 {@code default} 分支说出「正在读取」这种明显错误的话。</p>
     */
    public static Component noticeComponent(CoreStatus.Connection connection) {
        return switch (connection) {
            case TERMINAL_DISCONNECTED ->
                    Component.translatable("gui.voidcore.core_status.msg.terminal_disconnected");
            case CORE_NOT_FOUND ->
                    Component.translatable("gui.voidcore.core_status.msg.core_not_found");
            case CORE_DISCONNECTED ->
                    Component.translatable("gui.voidcore.core_status.msg.core_disconnected");
            case CORE_NOT_READY ->
                    Component.translatable("gui.voidcore.core_status.msg.core_not_ready");
            // SYNCING（以及未来新增的未知态）都停在「正在读取」：不确定的时候不下结论。
            case SYNCING -> Component.translatable("gui.voidcore.core_status.msg.syncing");
            // READY 永远不走这里（它必然 hasReadings，调用方会去画读数而不是提示）。
            // 列出来是为了让 switch 穷尽 —— 将来加连接态时编译器会立刻报错提醒。
            case READY -> Component.empty();
        };
    }

    /** 输出模式 → 本地化短名。 */
    public static Component modeComponent(CoreStatus.OutputMode mode) {
        return switch (mode) {
            case AE -> Component.translatable("gui.voidcore.core_status.mode.ae");
            case FE -> Component.translatable("gui.voidcore.core_status.mode.fe");
            case OFFLINE -> Component.translatable("gui.voidcore.core_status.mode.none");
        };
    }

    /**
     * 量子链接状态 id → 本地化短名（核心面板 QES 行用）。
     *
     * <p>入参是线格式的 {@code int} 而不是枚举：{@link CoreStatus#quantumLinkState()} 本身就是
     * int（纯 JDK 的读数块不引用 {@code QuantumLinkState}），而 {@code fromId} 会把越界值
     * 退化成 {@code EMPTY}。在这里做「id → 枚举 → 文案」这一跳，调用方就只需要喂一个 int。</p>
     *
     * <p><b>穷举而不是拼接键名</b>：理由同 {@link #stateKey} —— 让漏翻变成编译错误。</p>
     */
    public static Component quantumComponent(int stateId) {
        return switch (dev.voidcore.logic.QuantumLinkState.fromId(stateId)) {
            case EMPTY -> Component.translatable("gui.voidcore.quantum.state.empty");
            case INVALID -> Component.translatable("gui.voidcore.quantum.state.invalid");
            case WAITING -> Component.translatable("gui.voidcore.quantum.state.waiting");
            case BUSY -> Component.translatable("gui.voidcore.quantum.state.busy");
            case LINKED -> Component.translatable("gui.voidcore.quantum.state.linked");
            case SAME_GRID -> Component.translatable("gui.voidcore.quantum.state.same_grid");
            default -> Component.translatable("gui.voidcore.quantum.state.empty");
        };
    }

    // ---- 数值格式化 -----------------------------------------------------------------------

    /**
     * 紧凑数字：< 1000 保留两位小数；之后 k / M / G / T；再大退化为科学计数法。
     *
     * <p>为什么按数量级换小数位：{@code 1234.00k} 与 {@code 1.23k} 占的像素差三倍，
     * 而窄面板里那三倍就是「会不会撞到单位」的分界。</p>
     */
    public static String compactNumber(double value) {
        if (!Double.isFinite(value)) {
            return "0.00";
        }
        double abs = Math.abs(value);
        if (abs < 1000.0D) {
            return String.format(Locale.ROOT, "%.2f", value);
        }
        if (abs < 1.0E6D) {
            return scaled(value / 1.0E3D) + "k";
        }
        if (abs < 1.0E9D) {
            return scaled(value / 1.0E6D) + "M";
        }
        if (abs < 1.0E12D) {
            return scaled(value / 1.0E9D) + "G";
        }
        if (abs < 1.0E15D) {
            return scaled(value / 1.0E12D) + "T";
        }
        return String.format(Locale.ROOT, "%.2e", value);
    }

    /** 压缩后的尾数：<10 两位、<100 一位、否则整数（避免「1234.00k」这种长串）。 */
    private static String scaled(double v) {
        double abs = Math.abs(v);
        if (abs < 10.0D) {
            return String.format(Locale.ROOT, "%.2f", v);
        }
        if (abs < 100.0D) {
            return String.format(Locale.ROOT, "%.1f", v);
        }
        return String.format(Locale.ROOT, "%.0f", v);
    }

    /** tooltip 用的完整读数（千分位、两位小数）。 */
    public static String fullNumber(double value) {
        if (!Double.isFinite(value)) {
            return "0.00";
        }
        return String.format(Locale.ROOT, "%,.2f", value);
    }

    // ---- 小工具 ---------------------------------------------------------------------------

    /** 按像素宽度截断并补 "..." ；{@code maxWidth <= 0} 返回空串（调用方据此跳过绘制）。 */
    public static String clip(Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        int ellipsisW = font.width(ELLIPSIS);
        if (maxWidth <= ellipsisW) {
            return font.plainSubstrByWidth(text, maxWidth);
        }
        return font.plainSubstrByWidth(text, maxWidth - ellipsisW) + ELLIPSIS;
    }

    private void addHover(int x, int y, int w, int h, List<Component> lines) {
        if (w <= 0 || h <= 0) {
            return;
        }
        this.hovers.add(new Hover(x, y, w, h, lines));
    }

    /** 读数区的最后一条基线：FE 行存在时取 FE 行底，否则取吞吐数值行底。 */
    private static int contentBottom(boolean readable, boolean feVisible, Density density) {
        if (!readable) {
            return density == Density.WIDE ? NOTICE_H_WIDE : NOTICE_H_COMPACT;
        }
        boolean wide = density == Density.WIDE;
        if (feVisible) {
            return wide ? FE_Y_WIDE + FE_H_WIDE : FE_Y_COMPACT + FE_H_COMPACT;
        }
        return (wide ? THR_VALUE_Y_WIDE : THR_VALUE_Y_COMPACT) + 8;
    }
}
