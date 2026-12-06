package dev.voidcore.client;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.client.TreeNodeState.NodeState;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Pixel artwork shared by the tree canvas and its details panel. */
final class UpgradeTreeArtwork {
    static final int CANVAS = 0xff1d2131;
    static final int GRID = 0xff30384d;
    static final int SURFACE = 0xff282d41;
    static final int RECESS = 0xff222637;
    static final int SEAM = 0xff3d465e;
    static final int TEXT = 0xffdce6f3;
    static final int SECONDARY = 0xff9caac3;
    static final int OWNED = 0xff93cad0;
    static final int READY = 0xffd3ecfb;
    static final int LOCKED = 0xff8a97b6;
    static final int INACTIVE = 0xff68738b;
    static final int EDGE = 0xff4a5673;
    static final int EDGE_COMPLETED = 0xff859ebe;
    static final int EDGE_PENDING = 0xffa4b2d8;
    static final int FOCUS = 0xffeffaff;
    static final int MISSING = 0xffd5b9b1;

    private static final String[] CORE = {
            "   #   ",
            "  # #  ",
            " #   # ",
            "#     #",
            " #   # ",
            "  # #  ",
            "   #   "
    };
    private static final String[] GATE = {
            "  #####  ",
            " #     # ",
            " # ### # ",
            " # # # # ",
            " # # # # ",
            " #     # ",
            "###   ###"
    };
    private static final String[] SYSTEM = {
            " #   # ",
            " #   # ",
            " ##### ",
            "   #   ",
            " ##### ",
            "   #   ",
            "   #   "
    };
    private static final String[] CHECK = {
            "      #",
            "     # ",
            "#   #  ",
            " # #   ",
            "  #    "
    };
    private static final String[] LOCK = {
            " ### ",
            "#   #",
            "#   #",
            "#####",
            "## ##",
            "#####"
    };
    private static final String[] CROSS = {
            "#   #",
            " # # ",
            "  #  ",
            " # # ",
            "#   #"
    };

    private UpgradeTreeArtwork() {
    }

    static int signal(NodeState state) {
        return switch (state) {
            case MAXED -> OWNED;
            case UNLOCKED, PURCHASABLE -> READY;
            case LOCKED -> LOCKED;
            case UNREACHABLE -> INACTIVE;
        };
    }

    static int trim(int radius, boolean major) {
        return Math.max(major ? 3 : 2, radius);
    }

    static boolean major(UpgradeNode node) {
        return node.kind() != UpgradeNode.Kind.NUMERIC;
    }

    static void frame(GuiGraphics g, int x, int y, int right, int bottom, int fill) {
        if (right <= x || bottom <= y) {
            return;
        }
        g.fill(x, y, right, bottom, fill);
        g.fill(x, y, right, y + 1, SEAM);
        g.fill(x, y, x + 1, bottom, SEAM);
        g.fill(right - 1, y + 1, right, bottom, CANVAS);
        g.fill(x, bottom - 1, right, bottom, CANVAS);
    }

    static void field(GuiGraphics g, int left, int top, int right, int bottom, int dx, int dy) {
        g.fill(left, top, right, bottom, CANVAS);
        for (int x = left + Math.floorMod(dx - left, 16); x < right; x += 16) {
            for (int y = top + Math.floorMod(dy - top, 16); y < bottom; y += 16) {
                g.fill(x, y, x + 1, y + 1, GRID);
            }
        }
    }

    static void node(GuiGraphics g, int x, int y, int radius, UpgradeNode node, NodeState state,
                     boolean selected, boolean hovered, boolean queued) {
        int border = signal(state);
        if (selected || hovered) {
            int r = radius + 3;
            brackets(g, x - r, y - r, x + r, y + r, selected ? FOCUS : SECONDARY);
        }
        boolean owned = state == NodeState.MAXED;
        if (radius <= 4) {
            shape(g, x, y, radius, node.kind(), border);
            if (!owned && !state.isBuyable()) {
                shape(g, x, y, radius - 1, node.kind(), CANVAS);
            }
        } else {
            shape(g, x, y, radius, node.kind(), border);
            shape(g, x, y, radius - 1, node.kind(), owned ? SEAM : RECESS);
            if (node.isEraEntry()) {
                glyph(g, GATE, x, y, border);
            } else if (node.kind() == UpgradeNode.Kind.ROOT) {
                glyph(g, CORE, x, y, border);
            } else if (owned) {
                glyph(g, CHECK, x, y, border);
            } else if (state == NodeState.LOCKED) {
                glyph(g, LOCK, x, y, border);
            } else if (state == NodeState.UNREACHABLE) {
                glyph(g, CROSS, x, y, border);
            } else if (node.kind() == UpgradeNode.Kind.SYSTEM) {
                glyph(g, SYSTEM, x, y, border);
            } else {
                g.fill(x - 1, y - 1, x + 2, y + 2, border);
            }
        }
        if (queued) {
            g.fill(x + radius - 1, y - radius - 2, x + radius + 3, y - radius + 2, CANVAS);
            g.fill(x + radius, y - radius - 1, x + radius + 2, y - radius + 1, READY);
        }
    }

    private static void shape(GuiGraphics g, int x, int y, int radius, UpgradeNode.Kind kind, int color) {
        for (int row = -radius; row <= radius; row++) {
            int half = switch (kind) {
                case ROOT, CONTENT -> radius - Math.abs(row);
                case SYSTEM -> radius - Math.max(0, Math.abs(row) - radius / 2);
                case RULE -> radius;
                case NUMERIC -> (int) Math.sqrt(radius * radius - row * row);
            };
            g.fill(x - half, y + row, x + half + 1, y + row + 1, color);
        }
    }

    private static void brackets(GuiGraphics g, int left, int top, int right, int bottom, int color) {
        g.fill(left, top, left + 3, top + 1, color);
        g.fill(left, top + 1, left + 1, top + 3, color);
        g.fill(right - 2, top, right + 1, top + 1, color);
        g.fill(right, top + 1, right + 1, top + 3, color);
        g.fill(left, bottom, left + 3, bottom + 1, color);
        g.fill(left, bottom - 2, left + 1, bottom, color);
        g.fill(right - 2, bottom, right + 1, bottom + 1, color);
        g.fill(right, bottom - 2, right + 1, bottom, color);
    }

    static void glyph(GuiGraphics g, String[] rows, int x, int y, int color) {
        for (int row = 0; row < rows.length; row++) {
            String pixels = rows[row];
            int drawY = y + row - rows.length / 2;
            for (int column = 0; column < pixels.length(); column++) {
                if (pixels.charAt(column) == '#') {
                    int drawX = x + column - pixels.length() / 2;
                    g.fill(drawX, drawY, drawX + 1, drawY + 1, color);
                }
            }
        }
    }

    static final class Control extends Button {
        private final Font font;
        private final boolean primary;
        private Component reason;

        Control(Font font, Component message, boolean primary, OnPress action) {
            super(0, 0, 1, 14, message, action, DEFAULT_NARRATION);
            this.font = font;
            this.primary = primary;
            this.visible = false;
        }

        void place(int x, int y, int width, boolean enabled, Component reason) {
            setX(x);
            setY(y);
            setWidth(width);
            this.visible = width > 0;
            this.active = enabled;
            this.reason = reason;
        }

        Component hoverText(double mouseX, double mouseY) {
            if (!visible || mouseX < getX() || mouseX >= getX() + getWidth()
                    || mouseY < getY() || mouseY >= getY() + getHeight()) {
                return null;
            }
            if (reason != null) {
                return reason;
            }
            return font.width(getMessage()) > getWidth() - 8 ? getMessage() : null;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int width = getWidth();
            boolean hot = isHoveredOrFocused() && active;
            int edge = !active ? SEAM : hot ? FOCUS : primary ? OWNED : LOCKED;
            int fill = !active ? RECESS : hot ? SEAM : SURFACE;
            frame(g, x, y, x + width, y + getHeight(), fill);
            g.fill(x + 1, y, x + width - 1, y + 1, edge);
            g.fill(x, y + 1, x + 1, y + getHeight() - 1, edge);
            String label = CoreStatusPanel.clip(font, getMessage().getString(), width - 8);
            if (!label.isEmpty()) {
                int textX = x + (width - font.width(label)) / 2;
                g.drawString(font, label, textX, y + 3, active ? TEXT : LOCKED, false);
            }
        }
    }
}

