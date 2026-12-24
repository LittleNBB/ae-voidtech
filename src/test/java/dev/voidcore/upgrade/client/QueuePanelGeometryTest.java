package dev.voidcore.upgrade.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 守护队列抽屉的<b>几何算术</b>：高度、可见行数、按钮位置。
 *
 * <h2>为什么这组测试值得写</h2>
 * <p>{@code QueuePanel} 的绘制需要 {@code GuiGraphics} / {@code Font}，
 * 进不了零 MC 的 test 源集（连加载都会 {@code NoClassDefFoundError}）。
 * 所以几何被抽到 {@link QueuePanelGeometry} —— 而几何恰恰是这个面板最容易出、
 * 也最难靠肉眼发现的一类 bug：</p>
 * <ul>
 *   <li>高度算少了 → 页脚画到面板外面；</li>
 *   <li>行数算多了 → 最后一行画到面板外；</li>
 *   <li>高度被夹取但行数没跟着变 → <b>玩家点到一条不存在的行</b>。</li>
 * </ul>
 * <p>最后一种最恶劣：它表现为「点了没反应」或「删掉了另一个项」，
 * 看起来完全像业务 bug，不会有人想到是布局算术。</p>
 */
class QueuePanelGeometryTest {
    @Test
    void fourButtonsFitNarrowestPanelAndShareTextBoundary() {
        int left = 100;
        int width = 200;
        int cascade = QueuePanelGeometry.cascadeButtonX(left, width);
        assertTrue(cascade >= left + QueuePanelGeometry.ROW_PAD);
        assertTrue(cascade + QueuePanelGeometry.BTN <= QueuePanelGeometry.downButtonX(left, width));
        assertTrue(QueuePanelGeometry.downButtonX(left, width) + QueuePanelGeometry.BTN
                <= QueuePanelGeometry.upButtonX(left, width));
        assertTrue(QueuePanelGeometry.upButtonX(left, width) + QueuePanelGeometry.BTN
                <= QueuePanelGeometry.removeButtonX(left, width));
        assertTrue(QueuePanelGeometry.removeButtonX(left, width) + QueuePanelGeometry.BTN <= left + width);
    }

    /** 与 {@code UpgradeTreeScreen} 的 MIN_H 一致：面板最低高度。 */
    private static final int MIN_PANEL_H = 160;

    // =====================================================================================
    // A. 折叠 / 空队列
    // =====================================================================================

    @Nested
    @DisplayName("A. 折叠与空队列")
    class CollapsedAndEmpty {

        @Test
        @DisplayName("折叠时高度恰好是标题栏，与队列长度无关")
        void collapsedIsTitleOnly() {
            assertEquals(QueuePanelGeometry.TITLE_H,
                    QueuePanelGeometry.height(0, false));
            assertEquals(QueuePanelGeometry.TITLE_H,
                    QueuePanelGeometry.height(8, false));
        }

        @Test
        @DisplayName("折叠时可见行数为 0")
        void collapsedHasNoRows() {
            assertEquals(0, QueuePanelGeometry.visibleRows(5, QueuePanelGeometry.TITLE_H, false));
        }

        @Test
        @DisplayName("展开且空队列：高度不止标题栏（留了占位行）")
        void expandedEmptyHasPlaceholder() {
            int h = QueuePanelGeometry.height(0, true);
            assertTrue(h > QueuePanelGeometry.TITLE_H + 10,
                    "空队列也要给一行高度，否则玩家展开后看到一片空白：" + h);
        }

        @Test
        @DisplayName("展开且空队列：可见行数为 0（没有项可画）")
        void expandedEmptyRows() {
            int h = QueuePanelGeometry.height(0, true);
            assertEquals(0, QueuePanelGeometry.visibleRows(0, h, true));
        }
    }

    // =====================================================================================
    // B. 高度增长与夹取
    // =====================================================================================

    @Nested
    @DisplayName("B. 高度随项数增长，但被 MAX_VISIBLE_ROWS 与可用空间双重限制")
    class HeightGrowth {

        @Test
        @DisplayName("项数增加，高度不减")
        void heightMonotonic() {
            int prev = 0;
            for (int n = 0; n <= 6; n++) {
                int h = QueuePanelGeometry.height(n, true);
                assertTrue(h >= prev, "项数 " + n + " 时高度反而变小了：" + h + " < " + prev);
                prev = h;
            }
        }

        @Test
        @DisplayName("★ 一旦需要「还有 N 项」提示，高度就不再随项数增长")
        void heightCappedBeyondVisibleRows() {
            int max = QueuePanelGeometry.MAX_VISIBLE_ROWS;
            // 恰好等于上限时一行都没藏，不需要提示行；
            // 一旦超过，就固定为「满行 + 一行提示」，再多的项也只是一条提示。
            int justOver = QueuePanelGeometry.height(max + 1, true);
            int wayOver = QueuePanelGeometry.height(max + 10, true);
            int farOver = QueuePanelGeometry.height(max + 200, true);

            assertEquals(justOver, wayOver,
                    "超过上限后只多一条「还有 N 项」提示，高度应当恒定");
            assertEquals(justOver, farOver,
                    "项数再多也只是一条提示，不是每项一行");
        }

        @Test
        @DisplayName("恰好等于 MAX_VISIBLE_ROWS 时没有提示行（比刚超限时矮一行）")
        void exactMaxHasNoOverflowLine() {
            int max = QueuePanelGeometry.MAX_VISIBLE_ROWS;
            int atMax = QueuePanelGeometry.height(max, true);
            int justOver = QueuePanelGeometry.height(max + 1, true);

            assertEquals(QueuePanelGeometry.ROW_H, justOver - atMax,
                    "差且只差一行提示 —— 若相等说明 atMax 多长了一行（4 项时会莫名留白）");
        }

        @Test
        @DisplayName("★ 可用空间不足时高度被夹取")
        void heightClampedByAvailableSpace() {
            int half = (MIN_PANEL_H - 16 - 12) / 2;   // HEADER_H=16, FOOTER_H=12
            int h = QueuePanelGeometry.height(4, true, half);

            assertTrue(h <= half, "夹取后不得超过可用空间：" + h + " > " + half);
            assertTrue(h > QueuePanelGeometry.TITLE_H,
                    "但也不能退化成一个空壳：" + h);
        }

        @Test
        @DisplayName("★ 可用空间为 1 时仍不低于「标题栏 + 一行 + 页脚」")
        void heightHasFloor() {
            int h = QueuePanelGeometry.height(4, true, 1);
            int floor = QueuePanelGeometry.TITLE_H + QueuePanelGeometry.ROW_H
                    + QueuePanelGeometry.FOOTER_LINE_H;
            assertTrue(h >= floor,
                    "无论空间多小都要能显示标题与页脚，否则面板没有意义："
                            + h + " < " + floor);
        }

        @Test
        @DisplayName("maxHeight <= 0 视为无上限")
        void nonPositiveMaxMeansUnlimited() {
            assertEquals(QueuePanelGeometry.height(3, true),
                    QueuePanelGeometry.height(3, true, 0));
            assertEquals(QueuePanelGeometry.height(3, true),
                    QueuePanelGeometry.height(3, true, -5));
        }
    }

    // =====================================================================================
    // C. 一致性（本文件最重要的一组）
    // =====================================================================================

    @Nested
    @DisplayName("C. ★ 高度与可见行数必须一致（错位的唯一来源）")
    class HeightRowConsistency {

        @Test
        @DisplayName("★ 各种项数 × 各种可用空间下，画出的行都不超出高度")
        void rowsFitWithinHeight() {
            int[] itemCounts = {0, 1, 2, 3, 4, 5, 8, 20};
            int[] available = {40, 60, 80, 100, 110, 150, 300, Integer.MAX_VALUE};

            for (int n : itemCounts) {
                for (int avail : available) {
                    int h = QueuePanelGeometry.height(n, true, avail);
                    int rows = QueuePanelGeometry.visibleRows(n, h, true);
                    int used = QueuePanelGeometry.TITLE_H + rows * QueuePanelGeometry.ROW_H
                            + QueuePanelGeometry.FOOTER_LINE_H;
                    // overflow 提示行只在「有隐藏行」时出现，它占用空间但不画项；
                    // 这里断言的是「行区 + 标题 + 页脚」不超出，给 1px 容差。
                    assertTrue(used <= h + 1,
                            "项数=" + n + " 可用=" + avail + " 高度=" + h
                                    + " 行数=" + rows + " → 用了 " + used + " 超出");
                }
            }
        }

        @Test
        @DisplayName("★ 可见行数绝不超过项数（不画不存在的行）")
        void rowsNeverExceedItemCount() {
            for (int n = 0; n <= 8; n++) {
                int h = QueuePanelGeometry.height(n, true);
                int rows = QueuePanelGeometry.visibleRows(n, h, true);
                assertTrue(rows <= n,
                        "项数 " + n + " 却算了 " + rows + " 行 —— 会画到不存在的项上");
            }
        }

        @Test
        @DisplayName("★ 可见行数绝不超过 MAX_VISIBLE_ROWS")
        void rowsNeverExceedMax() {
            int rows = QueuePanelGeometry.visibleRows(
                    50, QueuePanelGeometry.height(50, true), true);
            assertTrue(rows <= QueuePanelGeometry.MAX_VISIBLE_ROWS,
                    "第一版不做滚动，超过上限的行不该被算作可见");
        }

        @Test
        @DisplayName("★ 空间充裕时 4 项全部可见")
        void allFourVisibleWhenPlentyOfSpace() {
            int n = 4;
            int h = QueuePanelGeometry.height(n, true, 400);
            assertEquals(4, QueuePanelGeometry.visibleRows(n, h, true),
                    "空间充裕却没显示全部 4 行 —— 高度算多了或行数算少了");
        }

        @Test
        @DisplayName("★ 高度被夹取后可见行数随之减少（不是仍按 4 行画）")
        void clampedHeightReducesVisibleRows() {
            int fullH = QueuePanelGeometry.height(4, true, 400);
            int clampedH = QueuePanelGeometry.height(4, true, 60);

            assertTrue(clampedH < fullH, "前提：夹取确实发生了");
            assertTrue(QueuePanelGeometry.visibleRows(4, clampedH, true)
                            < QueuePanelGeometry.visibleRows(4, fullH, true),
                    "高度变小了可见行数必须跟着变小 —— 否则最后一行会画到面板外");
        }

        @Test
        @DisplayName("折叠时无论多高都算 0 行")
        void collapsedAlwaysZero() {
            assertEquals(0, QueuePanelGeometry.visibleRows(8, 500, false));
        }
    }

    // =====================================================================================
    // D. 按钮位置
    // =====================================================================================

    @Nested
    @DisplayName("D. 按钮位置：三个按钮不重叠且都在面板内")
    class ButtonPositions {

        private static final int LEFT = 100;
        private static final int WIDTH = 200;

        @Test
        @DisplayName("× 在最右，↑ 在它左边，↓ 再左边，彼此不重叠")
        void buttonsDoNotOverlap() {
            int removeX = QueuePanelGeometry.removeButtonX(LEFT, WIDTH);
            int upX = QueuePanelGeometry.upButtonX(LEFT, WIDTH);
            int downX = QueuePanelGeometry.downButtonX(LEFT, WIDTH);
            int btn = QueuePanelGeometry.BTN;

            assertTrue(upX + btn <= removeX, "↑ 与 × 重叠了");
            assertTrue(downX + btn <= upX, "↓ 与 ↑ 重叠了");
        }

        @Test
        @DisplayName("★ 三个按钮都在面板右边界内")
        void buttonsWithinPanel() {
            int removeX = QueuePanelGeometry.removeButtonX(LEFT, WIDTH);
            assertTrue(removeX + QueuePanelGeometry.BTN <= LEFT + WIDTH,
                    "最右的按钮超出了面板右边界");
            assertTrue(QueuePanelGeometry.downButtonX(LEFT, WIDTH) >= LEFT,
                    "最左的按钮跑到了面板外面");
        }

        @Test
        @DisplayName("★ 相邻行的按钮 Y 相差一个行高（不会命中到上一行）")
        void rowsAreVerticallySeparated() {
            int y0 = QueuePanelGeometry.buttonY(50, 0);
            int y1 = QueuePanelGeometry.buttonY(50, 1);
            assertEquals(QueuePanelGeometry.ROW_H, y1 - y0);
            assertTrue(y0 + QueuePanelGeometry.BTN <= y1,
                    "第 0 行按钮的下沿压到了第 1 行按钮的上沿");
        }

        @Test
        @DisplayName("inButton：边界内命中，边界外不命中")
        void inButtonBounds() {
            int x = 10;
            int y = 20;
            int btn = QueuePanelGeometry.BTN;

            assertTrue(QueuePanelGeometry.inButton(x, y, x, y), "左上角应命中");
            assertTrue(QueuePanelGeometry.inButton(x + btn - 1, y + btn - 1, x, y),
                    "右下角内侧应命中");
            assertFalse(QueuePanelGeometry.inButton(x + btn, y, x, y),
                    "右边界外不应命中（右开区间）");
            assertFalse(QueuePanelGeometry.inButton(x, y + btn, x, y),
                    "下边界外不应命中（右开区间）");
        }

        @Test
        @DisplayName("inTitle：整条标题栏可点，正文区不可点")
        void inTitleBounds() {
            int left = 100;
            int top = 50;
            int width = 200;

            assertTrue(QueuePanelGeometry.inTitle(left + 1, top + 1, left, top, width));
            assertTrue(QueuePanelGeometry.inTitle(left + width - 1, top, left, top, width));
            assertFalse(QueuePanelGeometry.inTitle(left, top + QueuePanelGeometry.TITLE_H,
                    left, top, width), "标题栏下方属于正文区");
            assertFalse(QueuePanelGeometry.inTitle(left - 1, top, left, top, width));
        }
    }
}
