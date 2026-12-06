package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.client.TreeNodeState.NodeState;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/** The selected node's costs and direct prerequisites. Scroll affects this panel only. */
final class UpgradeTreeInspector {
    static final int HEADER = 18;
    static final int ACTIONS = 23;

    private static final int PAD = 8;
    private static final int ROW = 13;
    private static final int LINE = 10;

    private final List<Link> links = new ArrayList<>();
    private int scroll;
    private int maxScroll;
    private List<Component> tooltip = List.of();

    void reset() {
        this.scroll = 0;
        this.maxScroll = 0;
        this.links.clear();
        this.tooltip = List.of();
    }

    void scroll(double amount) {
        this.scroll = Mth.clamp(this.scroll - (int) Math.round(amount * 28), 0, this.maxScroll);
        this.links.clear();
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

    void render(GuiGraphics g, Font font, int left, int top, int right, int bottom, boolean compact,
                boolean showActions, @Nullable UpgradeNode node, @Nullable NodeState state,
                @Nullable UpgradeNodeDetails.Detail detail, int mouseX, int mouseY) {
        this.links.clear();
        this.tooltip = List.of();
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
            if (node == null || state == null || detail == null) {
                renderEmpty(g, font, innerLeft, bodyTop + 10, width, bodyBottom);
                return;
            }

            Component title = UpgradeNodeDetails.name(node);
            List<FormattedCharSequence> titleLines = font.split(title, width);
            var material = detail.material();
            boolean hasIcon = material != null && !material.icon().isEmpty() && width >= 45;
            Component materialText = material == null
                    ? Component.translatable("gui.voidcore.cost.free") : material.caption();
            List<FormattedCharSequence> materialLines = font.split(materialText,
                    Math.max(1, width - (hasIcon ? 26 : 8)));
            int cardHeight = Math.max(hasIcon ? 22 : 16, materialLines.size() * LINE + 6);
            int contentHeight = 8 + titleLines.size() * LINE + 3 + 13 + 8 + 11 + cardHeight + 10;
            if (!detail.requirements().isEmpty()) {
                contentHeight += 11 + detail.requirements().size() * ROW;
            }
            this.maxScroll = Math.max(0, contentHeight - (bodyBottom - bodyTop - 1));
            this.scroll = Math.min(this.scroll, this.maxScroll);
            int y = bodyTop + 9 - this.scroll;

            y = drawLines(g, font, titleLines, innerLeft, y, UpgradeTreeArtwork.TEXT) + 3;
            int signal = UpgradeTreeArtwork.signal(state);
            g.fill(innerLeft, y + 2, innerLeft + 3, y + 7, signal);
            String status = detail.status().getString();
            drawText(g, font, status, innerLeft + 7, y, width - 7, signal);
            if (font.width(status) > width - 7
                    && inside(mouseX, mouseY, innerLeft, Math.max(y, bodyTop + 1),
                    innerRight, Math.min(y + LINE, bodyBottom))) {
                this.tooltip = List.of(detail.status());
            }
            y += 21;

            drawSection(g, font, "gui.voidcore.tree.ui.materials", innerLeft, y, width);
            y += 11;
            g.fill(innerLeft, y, innerRight, y + cardHeight, UpgradeTreeArtwork.SURFACE);
            if (hasIcon && y + cardHeight > bodyTop && y < bodyBottom) {
                g.renderItem(material.icon(), innerLeft + 3, y + (cardHeight - 16) / 2);
            }
            drawLines(g, font, materialLines, innerLeft + (hasIcon ? 23 : 4),
                    y + (cardHeight - materialLines.size() * LINE) / 2, UpgradeTreeArtwork.TEXT);
            if (material != null && inside(mouseX, mouseY, innerLeft, Math.max(y, bodyTop + 1),
                    innerRight, Math.min(y + cardHeight, bodyBottom))) {
                this.tooltip = List.of(material.tooltip());
            }
            y += cardHeight + 8;

            if (!detail.requirements().isEmpty()) {
                drawSection(g, font, "gui.voidcore.tree.ui.requirements", innerLeft, y, width);
                y += 11;
                for (UpgradeNodeDetails.Row row : detail.requirements()) {
                    if (y + ROW > bodyTop + 1 && y < bodyBottom) {
                        drawRow(g, font, row, innerLeft, innerRight, y, bodyTop + 1, bodyBottom,
                                mouseX, mouseY);
                    }
                    y += ROW;
                }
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

    private void drawRow(GuiGraphics g, Font font, UpgradeNodeDetails.Row row, int left, int right,
                         int y, int top, int bottom, int mouseX, int mouseY) {
        int clipTop = Math.max(y, top);
        int clipBottom = Math.min(y + ROW, bottom);
        boolean linked = row.nodeId() != null;
        boolean hover = inside(mouseX, mouseY, left, clipTop, right, clipBottom);
        if (linked) {
            this.links.add(new Link(left, right, clipTop, clipBottom, row.nodeId()));
            if (hover) {
                g.fill(left, y, right, y + ROW, UpgradeTreeArtwork.SURFACE);
            }
            g.drawString(font, "›", right - 6, y + 2, UpgradeTreeArtwork.SECONDARY, false);
        }
        int color = switch (row.tone()) {
            case NORMAL -> UpgradeTreeArtwork.TEXT;
            case MUTED -> UpgradeTreeArtwork.SECONDARY;
            case MET -> UpgradeTreeArtwork.OWNED;
            case MISSING -> UpgradeTreeArtwork.MISSING;
        };
        int width = right - left - (linked ? 12 : 4);
        String text = row.text().getString();
        drawText(g, font, text, left + 2, y + 2, width, color);
        if (hover && linked) {
            this.tooltip = List.of(row.text(), Component.translatable("gui.voidcore.tree.ui.jump"));
        } else if (hover && font.width(text) > width) {
            this.tooltip = List.of(row.text());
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
}

