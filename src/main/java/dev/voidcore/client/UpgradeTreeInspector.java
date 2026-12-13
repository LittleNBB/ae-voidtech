package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.client.UpgradeEffectPreview;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/** The selected node's details. Scroll affects this panel only. */
final class UpgradeTreeInspector {
    static final int HEADER = 18;
    static final int ACTIONS = 23;

    private static final int PAD = 8;
    private static final int ROW = 13;
    private static final int LINE = 10;
    private static final int SECTION = 18;
    private static final int GAP = 4;

    private final List<Link> links = new ArrayList<>();
    private int scroll;
    private int maxScroll;
    private List<Component> tooltip = List.of();
    @Nullable private SectionHit materialsHit;
    @Nullable private SectionHit requirementsHit;
    private boolean materialsExpanded;
    private boolean requirementsExpanded;

    void reset() {
        this.scroll = 0;
        this.maxScroll = 0;
        this.materialsExpanded = false;
        this.requirementsExpanded = false;
        clearHits();
    }

    private void clearHits() {
        this.links.clear();
        this.tooltip = List.of();
        this.materialsHit = null;
        this.requirementsHit = null;
    }

    void scroll(double amount) {
        this.scroll = Mth.clamp(this.scroll - (int) Math.round(amount * 28), 0, this.maxScroll);
        clearHits();
    }

    @Nullable
    String linkAt(double x, double y) {
        for (Link link : this.links) {
            if (x >= link.left() && x < link.right() && y >= link.top() && y < link.bottom()) {
                return link.nodeId();
            }
        }
        return null;
    }

    List<Component> tooltip() {
        return this.tooltip;
    }

    boolean toggleAt(double x, double y) {
        if (this.materialsHit != null && this.materialsHit.contains(x, y)) {
            this.materialsExpanded = !this.materialsExpanded;
        } else if (this.requirementsHit != null && this.requirementsHit.contains(x, y)) {
            this.requirementsExpanded = !this.requirementsExpanded;
        } else {
            return false;
        }
        clearHits();
        return true;
    }

    void render(GuiGraphics g, Font font, int left, int top, int right, int bottom, boolean compact,
                boolean showActions, @Nullable UpgradeNode node,
                @Nullable UpgradeNodeDetails.Detail detail, int mouseX, int mouseY,
                BiFunction<UpgradeNode, String, UpgradeEffectPreview> preview) {
        clearHits();
        if (right <= left + 2 || bottom <= top + 2) {
            return;
        }

        UpgradeTreeArtwork.frame(g, left, top, right, bottom, UpgradeTreeArtwork.SURFACE);
        int bodyTop = Math.min(bottom, top + HEADER);
        int bodyBottom = bottom - (showActions ? ACTIONS : 1);
        int innerLeft = left + PAD;
        int innerRight = right - PAD;
        int width = innerRight - innerLeft;
        if (width <= 0) {
            return;
        }
        if (!compact && top + 13 < bottom) {
            Component label = Component.translatable("gui.voidcore.tree.ui.details");
            drawText(g, font, label.getString(), innerLeft, top + 5, width, UpgradeTreeArtwork.TEXT);
        }
        if (showActions && bodyBottom > top) {
            g.fill(left + 1, bodyBottom, right - 1, bodyBottom + 1, UpgradeTreeArtwork.SEAM);
        }
        if (bodyBottom <= bodyTop) {
            return;
        }
        g.fill(left + 1, bodyTop, right - 1, bodyTop + 1, UpgradeTreeArtwork.SEAM);
        g.fill(left + 1, bodyTop + 1, right - 1, bodyBottom, UpgradeTreeArtwork.RECESS);

        g.enableScissor(left + 1, bodyTop + 1, right - 1, bodyBottom);
        try {
            if (node == null || detail == null) {
                renderEmpty(g, font, innerLeft, bodyTop + 10, width, bodyBottom);
                return;
            }

            var titleLines = font.split(UpgradeNodeDetails.name(node), width);
            var effectLines = detail.effects().stream()
                    .map(effect -> font.split(effect.text(), Math.max(1, width - 9))).toList();
            var cards = materialCards(font, detail.materials(), width);
            var requirements = this.requirementsExpanded ? detail.requirements() : List.<UpgradeNodeDetails.Row>of();
            var rowLines = requirements.stream().map(row -> font.split(row.text(),
                    Math.max(1, width - (row.nodeId() != null ? 12 : 4)))).toList();
            var description = detail.description() == null ? List.<FormattedCharSequence>of()
                    : font.split(detail.description(), width);
            int contentHeight = 2 * PAD + titleLines.size() * LINE + 2 * GAP + SECTION;
            for (var lines : effectLines) {
                contentHeight += lines.size() * LINE + GAP;
            }
            for (var card : cards) {
                contentHeight += card.height() + GAP;
            }
            if (!detail.requirements().isEmpty()) {
                contentHeight += SECTION;
            }
            for (var lines : rowLines) {
                contentHeight += lines.size() * LINE + GAP;
            }
            if (!description.isEmpty()) {
                contentHeight += SECTION + description.size() * LINE;
            }
            this.maxScroll = Math.max(0, contentHeight - (bodyBottom - bodyTop - 1));
            this.scroll = Math.min(this.scroll, this.maxScroll);
            int cursor = bodyTop + 1 + PAD - this.scroll;
            cursor = drawLines(g, font, titleLines, innerLeft, cursor, UpgradeTreeArtwork.TEXT) + GAP;
            for (int index = 0; index < effectLines.size(); index++) {
                var effect = detail.effects().get(index);
                var lines = effectLines.get(index);
                int height = lines.size() * LINE + GAP;
                if (effect.factor() != null && inside(mouseX, mouseY, innerLeft, Math.max(cursor, bodyTop + 1),
                        innerRight, Math.min(cursor + height, bodyBottom))) {
                    g.fill(innerLeft, cursor, innerRight, cursor + height, UpgradeTreeArtwork.SURFACE);
                    var values = preview.apply(node, effect.factor());
                    this.tooltip = List.of(effect.text(),
                            Component.translatable(detail.researched() ? "gui.voidcore.tree.ui.preview.without"
                                    : "gui.voidcore.tree.ui.preview.current", values.without()).withStyle(ChatFormatting.GRAY),
                            Component.translatable(detail.researched() ? "gui.voidcore.tree.ui.preview.current"
                                    : "gui.voidcore.tree.ui.preview.with", values.with()).withStyle(ChatFormatting.AQUA));
                }
                g.fill(innerLeft + 1, cursor + 4, innerLeft + 4, cursor + 9, UpgradeTreeArtwork.OWNED);
                drawLines(g, font, lines, innerLeft + 8, cursor + 2, UpgradeTreeArtwork.OWNED);
                cursor += height;
            }
            cursor += GAP;
            this.materialsHit = drawToggle(g, font, "gui.voidcore.tree.ui.materials",
                    Component.translatable("gui.voidcore.tree.ui.material_count", detail.materials().size()).getString(),
                    this.materialsExpanded, innerLeft, cursor, innerRight, bodyTop + 1, bodyBottom, mouseX, mouseY);
            cursor += SECTION;
            for (var card : cards) {
                if (cursor + card.height() > bodyTop + 1 && cursor < bodyBottom) {
                    g.fill(innerLeft, cursor, innerRight, cursor + card.height(), UpgradeTreeArtwork.SURFACE);
                    if (card.showIcon()) {
                        g.renderItem(card.material().icon(), innerLeft + 3, cursor + (card.height() - 16) / 2);
                    }
                    drawLines(g, font, card.lines(), innerLeft + (card.showIcon() ? 23 : 4),
                            cursor + (card.height() - card.lines().size() * LINE) / 2, UpgradeTreeArtwork.TEXT);
                    if (card.material() != null && inside(mouseX, mouseY, innerLeft, Math.max(cursor, bodyTop + 1),
                            innerRight, Math.min(cursor + card.height(), bodyBottom))) {
                        this.tooltip = List.of(card.material().tooltip());
                    }
                }
                cursor += card.height() + GAP;
            }
            if (!detail.requirements().isEmpty()) {
                String progress = detail.required() > 0 ? detail.completed() + "/" + detail.required() : "";
                this.requirementsHit = drawToggle(g, font, "gui.voidcore.tree.ui.requirements", progress,
                        this.requirementsExpanded, innerLeft, cursor, innerRight, bodyTop + 1, bodyBottom, mouseX, mouseY);
                cursor += SECTION;
            }
            for (int index = 0; index < rowLines.size(); index++) {
                var lines = rowLines.get(index);
                int height = lines.size() * LINE + GAP;
                if (cursor + height > bodyTop + 1 && cursor < bodyBottom) {
                    drawRow(g, font, requirements.get(index), lines, innerLeft, innerRight, cursor,
                            bodyTop + 1, bodyBottom, mouseX, mouseY);
                }
                cursor += height;
            }
            if (!description.isEmpty()) {
                drawSection(g, font, "gui.voidcore.tree.ui.description", innerLeft, cursor + 5, width);
                drawLines(g, font, description, innerLeft, cursor + SECTION, UpgradeTreeArtwork.TEXT);
            }
        } finally {
            g.disableScissor();
        }
        if (this.maxScroll > 0) {
            int rail = bodyBottom - bodyTop - 4;
            if (rail >= 6) {
                int thumb = Math.max(6, rail * rail / (rail + this.maxScroll));
                int y = bodyTop + 2 + (rail - thumb) * this.scroll / this.maxScroll;
                g.fill(right - 4, bodyTop + 2, right - 3, bodyBottom - 2, UpgradeTreeArtwork.SEAM);
                g.fill(right - 4, y, right - 3, y + thumb, UpgradeTreeArtwork.SECONDARY);
            }
        }
    }

    private List<MaterialCard> materialCards(Font font, List<UpgradeNodeDetails.Material> materials, int width) {
        if (!this.materialsExpanded) {
            return List.of();
        }
        if (materials.isEmpty()) {
            return List.of(new MaterialCard(null, false, font.split(
                    Component.translatable("gui.voidcore.cost.free"), Math.max(1, width - 8))));
        }
        return materials.stream().map(material -> {
            boolean showIcon = !material.icon().isEmpty() && width >= 45;
            return new MaterialCard(material, showIcon,
                    font.split(material.caption(), Math.max(1, width - (showIcon ? 26 : 8))));
        }).toList();
    }

    private static SectionHit drawToggle(GuiGraphics graphics, Font font, String key, String summary,
                                          boolean expanded, int left, int cursor, int right, int top, int bottom,
                                          int mouseX, int mouseY) {
        var hit = new SectionHit(left, Math.max(cursor, top), right, Math.min(cursor + SECTION, bottom));
        boolean hover = hit.contains(mouseX, mouseY);
        int color = hover ? UpgradeTreeArtwork.FOCUS : UpgradeTreeArtwork.SECONDARY;
        if (hover) {
            graphics.fill(left, cursor + 1, right, cursor + SECTION - 1, UpgradeTreeArtwork.SURFACE);
        }
        for (int step = 0; step < 3; step++) {
            if (expanded) {
                graphics.fill(left + 2 + step, cursor + 7 + step, left + 7 - step, cursor + 8 + step, color);
            } else {
                graphics.fill(left + 3 + step, cursor + 6 + step, left + 4 + step, cursor + 11 - step, color);
            }
        }
        int labelLeft = left + 11;
        int summaryLeft = right - font.width(summary) - 2;
        String label = Component.translatable(key).getString();
        drawText(graphics, font, label, labelLeft, cursor + 5, Math.max(0, summaryLeft - labelLeft - 4), color);
        int divider = labelLeft + font.width(label) + 5;
        if (divider < summaryLeft - 4) {
            graphics.fill(divider, cursor + 9, summaryLeft - 4, cursor + 10, UpgradeTreeArtwork.SEAM);
        }
        if (summaryLeft >= labelLeft) {
            graphics.drawString(font, summary, summaryLeft, cursor + 5, UpgradeTreeArtwork.TEXT, false);
        }
        return hit;
    }

    private void drawRow(GuiGraphics g, Font font, UpgradeNodeDetails.Row row, List<FormattedCharSequence> lines,
                         int left, int right,
                         int y, int top, int bottom, int mouseX, int mouseY) {
        int height = lines.size() * LINE + GAP;
        int clipTop = Math.max(y, top);
        int clipBottom = Math.min(y + height, bottom);
        boolean linked = row.nodeId() != null;
        boolean hover = inside(mouseX, mouseY, left, clipTop, right, clipBottom);
        if (linked) {
            this.links.add(new Link(left, right, clipTop, clipBottom, row.nodeId()));
            if (hover) {
                g.fill(left, y, right, y + height, UpgradeTreeArtwork.SURFACE);
            }
            g.drawString(font, "›", right - 6, y + 2, UpgradeTreeArtwork.SECONDARY, false);
        }
        int color = switch (row.tone()) {
            case NORMAL -> UpgradeTreeArtwork.TEXT;
            case MUTED -> UpgradeTreeArtwork.SECONDARY;
            case MET -> UpgradeTreeArtwork.OWNED;
            case MISSING -> UpgradeTreeArtwork.MISSING;
        };
        drawLines(g, font, lines, left + 2, y + 2, color);
        if (hover && linked) {
            this.tooltip = List.of(row.text(), Component.translatable("gui.voidcore.tree.ui.jump"));
        }
    }

    private static void renderEmpty(GuiGraphics g, Font font, int left, int y, int width, int bottom) {
        Component prompt = Component.translatable("gui.voidcore.tree.ui.select");
        y = drawLines(g, font, font.split(prompt, width), left, y, UpgradeTreeArtwork.SECONDARY) + 12;
        if (y + 3 * ROW <= bottom) {
            legend(g, font, "gui.voidcore.tree.ui.status.ready", left, y, width, UpgradeTreeArtwork.READY);
            legend(g, font, "gui.voidcore.upgrade.max", left, y + ROW, width, UpgradeTreeArtwork.OWNED);
            legend(g, font, "gui.voidcore.tree.ui.status.locked", left, y + 2 * ROW, width, UpgradeTreeArtwork.LOCKED);
        }
    }

    private static void legend(GuiGraphics g, Font font, String key, int x, int y, int width, int color) {
        g.fill(x, y + 2, x + 5, y + 7, color);
        if (color == UpgradeTreeArtwork.LOCKED) {
            g.fill(x + 1, y + 3, x + 4, y + 6, UpgradeTreeArtwork.RECESS);
        }
        drawText(g, font, Component.translatable(key).getString(), x + 10, y, width - 10, color);
    }

    private static void drawSection(GuiGraphics g, Font font, String key, int x, int y, int width) {
        String title = Component.translatable(key).getString();
        drawText(g, font, title, x, y, width, UpgradeTreeArtwork.SECONDARY);
        int divider = x + font.width(title) + 5;
        if (divider < x + width) {
            g.fill(divider, y + 4, x + width, y + 5, UpgradeTreeArtwork.SEAM);
        }
    }

    private static int drawLines(GuiGraphics g, Font font, List<FormattedCharSequence> lines,
                                 int x, int y, int color) {
        for (FormattedCharSequence line : lines) {
            g.drawString(font, line, x, y, color, false);
            y += LINE;
        }
        return y;
    }

    private static void drawText(GuiGraphics g, Font font, String text, int x, int y, int width, int color) {
        String visible = CoreStatusPanel.clip(font, text, width);
        if (!visible.isEmpty()) {
            g.drawString(font, visible, x, y, color, false);
        }
    }

    private static boolean inside(double x, double y, int left, int top, int right, int bottom) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    private record Link(int left, int right, int top, int bottom, String nodeId) {
    }

    private record SectionHit(int left, int top, int right, int bottom) {
        boolean contains(double mouseX, double mouseY) {
            return inside(mouseX, mouseY, left, top, right, bottom);
        }
    }

    private record MaterialCard(@Nullable UpgradeNodeDetails.Material material, boolean showIcon,
                                List<FormattedCharSequence> lines) {
        int height() {
            return Math.max(showIcon ? 22 : 16, lines.size() * LINE + 6);
        }
    }
}

