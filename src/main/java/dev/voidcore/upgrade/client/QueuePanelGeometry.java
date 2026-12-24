package dev.voidcore.upgrade.client;

/**
 * 队列抽屉的<b>几何算术</b>：高度、可见行数、按钮位置。
 *
 * <h2>为什么从 {@code QueuePanel} 里抽出来</h2>
 * <p>{@code QueuePanel} 需要 {@code GuiGraphics} / {@code Font} / {@code Component},
 * 全是 MC 类型 —— 它在零 MC 的 test 源集里<b>连加载都会失败</b>
 * （{@code NoClassDefFoundError: net/minecraft/network/chat/Component}）。
 * 而那里面最容易出、最难靠肉眼发现的恰恰是几何：</p>
 * <ul>
 *   <li>高度算少了 → 页脚画到面板外面；</li>
 *   <li>行数算多了 → 最后一行画到面板外；</li>
 *   <li>高度被夹取但行数没跟着变 → <b>玩家点到一条不存在的行</b>。</li>
 * </ul>
 * <p>第三种最恶劣：它表现为「点了没反应」或「删掉了另一个项」，
 * 看起来完全像业务 bug，不会有人想到是布局算术。</p>
 *
 * <p>所以本类只碰 {@code int}，可被穷举测试。{@code QueuePanel} 只负责「画」，
 * 所有位置都向本类要 —— 两处各算一遍必然在某次改动后错位。</p>
 *
 * <h2>常量口径</h2>
 * <p>{@link #TITLE_H} / {@link #ROW_H} / {@link #FOOTER_LINE_H} 与
 * {@code UpgradeTreeScreen} 的 {@code HEADER_H=16} / {@code FOOTER_H=12}
 * 同一量级。改动它们不需要同步别处，因为所有调用点都走本类的方法。</p>
 */
public final class QueuePanelGeometry {

    /** 抽屉标题栏高度。折叠时整块只有这么高。 */
    public static final int TITLE_H = 12;

    /** 单个队列行的最小高度（一行状态 + 可选缺口行 + 可选进度行）。 */
    public static final int ROW_H = 22;

    /**
     * 页脚行高度（本轮动作 / 暂停原因 / 上限提示）。
     *
     * <p><b>必须计入 {@link #height(int, int)}</b>：页脚画在行列表下方，
     * 而 {@code GuiGraphics.drawString} 的 8px 字高会向下延伸。
     * 早期版本漏了它，结果页脚文字画到面板之外、压到底部提示行上。</p>
     */
    public static final int FOOTER_LINE_H = 10;

    /** 行内左右内缩。 */
    public static final int ROW_PAD = 3;

    /** 操作按钮边长（正方形，与 16 内容宽一致）。 */
    public static final int BTN = 10;

    /** 展开后最多显示几行（第一版不做滚动）。 */
    public static final int MAX_VISIBLE_ROWS = 4;

    private QueuePanelGeometry() {
    }

    /**
     * 本帧需要的高度（含标题栏与页脚）。
     *
     * @param itemCount 队列项数
     * @param expanded  是否展开
     */
    public static int height(int itemCount, boolean expanded) {
        return height(itemCount, expanded, Integer.MAX_VALUE);
    }

    /**
     * 带可用空间上限的高度。
     *
     * <p><b>为什么需要 {@code maxHeight}</b>：面板高度最低是 160px。
     * 若队列有 4 项，抽屉要 12 + 4×22 + 10 = 110px，视口只剩 50px ——
     * 树实际上看不见了。而玩家的直觉是「我展开了队列，树被压扁」，
     * 不是「树消失了」。</p>
     *
     * <p>所以调用方传「面板高度的一半」，保证树始终保有一半空间。
     * 代价是可能少显示几行 —— 这由 {@link #visibleRows} 一致处理。</p>
     */
    public static int height(int itemCount, boolean expanded, int maxHeight) {
        if (!expanded) {
            return TITLE_H;
        }
        int rows = Math.min(Math.max(0, itemCount), MAX_VISIBLE_ROWS);
        // 空队列也给一行高度：否则玩家展开后看到一片空白，不知道是空的还是坏的。
        int body = Math.max(1, rows) * ROW_H;
        // 「还有 N 项未显示」提示行：只在<b>确实有行被藏起来</b>时出现。
        //
        // ⚠ 行了数量算的是「会被画出来的行」，而不是「有几个项」：
        // 项数恰好等于 MAX_VISIBLE_ROWS 时一行都没藏，不该长出这一行；
        // 否则抽屉会在「4 项 → 5 项」的那一刻突然高 22px，看起来像闪了一下。
        int overflowLine = itemCount > rows ? ROW_H : 0;
        int full = TITLE_H + body + overflowLine + FOOTER_LINE_H;
        if (maxHeight <= 0) {
            return full;
        }
        // 下限是标题栏 + 一行 + 页脚：低于这个高度面板本身就没有意义了。
        int floor = TITLE_H + ROW_H + FOOTER_LINE_H;
        return Math.max(Math.min(full, maxHeight), Math.min(floor, full));
    }

    /**
     * 在给定高度下实际能显示几行。
     *
     * <p><b>必须由高度反推，而不是各自算一遍</b>：{@link #height} 会因空间不足
     * 被夹取，若渲染时仍按「最多 4 行」去画，最后一行就会画到面板外面。
     * 命中测试同理 —— 它会命中一个不存在的按钮。</p>
     */
    public static int visibleRows(int itemCount, int drawerHeight, boolean expanded) {
        if (!expanded) {
            return 0;
        }
        int usable = drawerHeight - TITLE_H - FOOTER_LINE_H;
        int fit = usable / ROW_H;
        return Math.max(0, Math.min(Math.min(itemCount, MAX_VISIBLE_ROWS), fit));
    }

    /** 第 {@code rowIndex} 行（0 起）的顶边 y。 */
    public static int rowTop(int drawerLeft, int drawerTop, int rowIndex) {
        return drawerTop + TITLE_H + rowIndex * ROW_H;
    }

    /** 某一行的「取消」按钮 X。 */
    public static int removeButtonX(int drawerLeft, int drawerWidth) {
        return drawerLeft + drawerWidth - ROW_PAD - BTN - 1;
    }

    /** 某一行的「上移」按钮 X。 */
    public static int upButtonX(int drawerLeft, int drawerWidth) {
        return removeButtonX(drawerLeft, drawerWidth) - BTN - 1;
    }

    /** 某一行的「下移」按钮 X。 */
    public static int downButtonX(int drawerLeft, int drawerWidth) {
        return upButtonX(drawerLeft, drawerWidth) - BTN - 1;
    }

    /** 级联按钮左缘同时作为行内文字和徽章的右边界。 */
    public static int cascadeButtonX(int drawerLeft, int drawerWidth) {
        return downButtonX(drawerLeft, drawerWidth) - BTN - 1;
    }

    /** 某一行的按钮 Y。 */
    public static int buttonY(int drawerTop, int rowIndex) {
        return rowTop(0, drawerTop, rowIndex) + 4;
    }

    /** 点是否落在某个按钮方块内。 */
    public static boolean inButton(double mouseX, double mouseY, int buttonX, int buttonY) {
        return mouseX >= buttonX && mouseX < buttonX + BTN
                && mouseY >= buttonY && mouseY < buttonY + BTN;
    }

    /** 点是否落在标题栏内（整条可点，用于展开/收起）。 */
    public static boolean inTitle(double mouseX, double mouseY,
                                  int drawerLeft, int drawerTop, int drawerWidth) {
        return mouseX >= drawerLeft && mouseX < drawerLeft + drawerWidth
                && mouseY >= drawerTop && mouseY < drawerTop + TITLE_H;
    }
}
