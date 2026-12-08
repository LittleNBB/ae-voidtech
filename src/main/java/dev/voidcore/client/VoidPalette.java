package dev.voidcore.client;

import net.minecraft.client.gui.GuiGraphics;

/**
 * 全项目唯一的 UI 色源 + 几何绘制配方（UI_LAYOUT_CONTRACT §3 / §4 / §5 / §6）。
 *
 * <p><b>为什么单独抽一个类</b>：07 规范（{@code 07-AE系列UI美术资源生成规范.md:25-33}）
 * 把 AE2 的 7 色写成了一张表，并明确「只有 7 种颜色且全是整数坐标矩形 → 可 100% 程序复现」。
 * 之前的 {@code PowerCoreScreen} 自己攒了 13 个颜色常量（含 3 个自创的绿/橙状态色、
 * 一个 {@code #8B8B8B} 的边框色），既和 07 对不上，也没法保证「同一份色被所有绘制点复用」。
 * 现在颜色只在这里出现一次，屏幕上任何一处染色都必须走本类。</p>
 *
 * <p><b>红线</b>：本类之外（尤其是 {@link PowerCoreScreen}）不允许出现任何颜色字面量；
 * 不允许渐变（07 铁律），不允许自己发明第 9 色。{@link #DISABLED} 是 07:46 明确允许的第 8 色，
 * 只用于禁用态/深度凹陷。</p>
 */
public final class VoidPalette {

    /** 07:27 面板填充（{@code #CBCCD4}）——背景主体。 */
    public static final int PANEL = 0xFFCBCCD4;
    /** 07:28 槽位填充（{@code #ADB0C4}）——物品格内部，也用作「常规可用态」按钮底。 */
    public static final int SLOT = 0xFFADB0C4;
    /** 07:29 高光/描边（{@code #F2F2F2}）——顶部与左侧 1px 亮线、槽位上沿。 */
    public static final int HIGHLIGHT = 0xFFF2F2F2;
    /** 07:30 纯白（{@code #FFFFFF}）——仅图标/「已激活」高亮。 */
    public static final int WHITE = 0xFFFFFFFF;
    /** 07:31 外描边/主文字（{@code #413F54}）。 */
    public static final int OUTLINE = 0xFF413F54;
    /** 07:32 底部 2px 阴影/次文字（{@code #878FA5}）。 */
    public static final int SHADOW = 0xFF878FA5;
    /** 07:33 内凹线（{@code #9A9FB4}）——槽位内部上沿凹陷。 */
    public static final int INNER = 0xFF9A9FB4;
    /** 07:46 第 8 色（{@code #696D88}）——仅禁用态/深度凹陷。 */
    public static final int DISABLED = 0xFF696D88;

    static final int WEAVING_TEXT = 0xFF68465F;
    static final int WEAVING_THREAD = 0xFF9A6984;
    static final int WEAVING_STITCH = 0xFFDAB2C5;

    /** 槽位步进（07:210 / UpgradesPanel.java:49）：物品格 16 + 间隙 2。 */
    public static final int SLOT_SIZE = 18;

    /** 槽位步进（18：16 内容 + 2 间隙）。九列 = {@code 9*18-2 = 160}，加 2×8 边距 = 176。 */
    public static final int SLOT_STEP = 18;

    private VoidPalette() {
    }

    /**
     * 单个物品格（07:236-241 逐像素验证过的配方，契约 §4）。
     *
     * <p>{@code left/top} <b>直接取自布局</b>（也就是 JSON 里的 {@code left/top}），
     * 高光画在 {@code top-1} —— 这是实测才发现的关键点：JSON 的 {@code top} 指向<b>内凹行</b>，
     * 不是高光行。所以竖向总高是 17（1 高光 + 1 内凹 + 15 填充），步进仍是 18，
     * 于是每格之间有 1px 行间隙 + 2px 列间隙（<b>刻意不对称</b>）。</p>
     *
     * <p>高光跨 <b>18</b>（含间隙，所以列与列的高光连成一条），内凹/填充只跨 <b>16</b>（内容宽）。
     * 卡槽 + 36 个背包格共 37 个槽位全部共用本方法，不允许各自手写 fill —— 那正是
     * 「格与格之间高光断了一像素」这类问题的来源。</p>
     */
    public static void drawSlot(GuiGraphics g, int left, int top) {
        g.fill(left, top - 1, left + 18, top, VoidPalette.HIGHLIGHT);      // ① 高光 18×1 @ top-1
        g.fill(left, top, left + 16, top + 1, VoidPalette.INNER);          // ② 内凹 16×1 @ top
        g.fill(left, top + 1, left + 16, top + 16, VoidPalette.SLOT);      // ③ 填充 16×15
    }

    /**
     * 加高的物品格：同一套 AE 配方，只把填充区纵向拉伸（队列面板用）。
     *
     * <p><b>为什么不给 {@link #drawSlot} 加一个高度参数</b>：它现在被 37 个槽位
     * （卡槽 + 36 个背包格）共用，而那些槽位的 16×15 填充是逐像素对过 AE 源码的规格。
     * 加参数会让调用方有可能传错高度，而「某一格比别的格高 1px」这种偏差
     * 肉眼几乎看不出、却会让整个面板显得不齐。独立方法保住原配方的不可变性。</p>
     *
     * <p><b>沿用哪三条比值</b>（与 {@link #drawSlot} 逐项对应）：</p>
     * <ul>
     *   <li>高光跨 <b>18</b>、画在 {@code top-1}；</li>
     *   <li>内凹跨 <b>16</b>、画在 {@code top}；</li>
     *   <li>填充跨 <b>16</b>，高度 = 总高 - 2（扣掉高光与内凹各 1px）。</li>
     * </ul>
     * <p>所以「18 宽 / 16 内容宽 / top-1 起高光」这三条不变量在任何高度下都成立，
     * 队列行与物品格并排时上沿仍然对齐。</p>
     *
     * @param height 整格总高（含高光与内凹）。小于 3 时按 3 处理 ——
     *               低于这个高度就没有可填充区，画出来是一条线。
     */
    public static void drawSlotTall(GuiGraphics g, int left, int top, int height) {
        final int h = Math.max(3, height);
        g.fill(left, top - 1, left + 18, top, VoidPalette.HIGHLIGHT);        // ① 高光 18×1
        g.fill(left, top, left + 16, top + 1, VoidPalette.INNER);            // ② 内凹 16×1
        g.fill(left, top + 1, left + 16, top + h - 1, VoidPalette.SLOT);     // ③ 填充 16×(h-2)
    }

    /**
     * 卡槽底板：复刻 AE 的 {@code UpgradesPanel} 28×28 面板（契约 §5）。
     *
     * <p>尺寸来源（{@code UpgradesPanel.java:98-104}，1 个槽时）：
     * {@code width = 2*PADDING + ceil(1/8)*SLOT_SIZE = 10 + 18 = 28}，
     * 高度同理 28。底板左上角在 {@code x = 176-2 = 174}、{@code y = 0}。</p>
     *
     * <p>AE 原版是 {@code extra_panels.png} 九宫格 blit；这里零 PNG 复刻，
     * 描边用 AE 自己在 {@code UpgradesPanel.java:162-165} 用过的官方 {@code fill} 白线先例
     * （色 {@code 0XFFf2f2f2} = 本类的 {@link #HIGHLIGHT}）。</p>
     *
     * <p><b>槽位绘制的 4px 错位是 AE 的既有行为，不是笔误</b>：
     * {@code UpgradesPanel.drawBackgroundLayer:135-136} 的绘制原点是
     * {@code screenOrigin + this.x + PADDING = 174 + 5 = 179}（x）、{@code 0 + 5 = 5}（y）；
     * 而 {@code updateBeforeRender:112-122} 把<b>槽位对象</b>放在 {@code this.x + 1 = 175}、
     * {@code this.y + PADDING + 1 = 6}。两者相差 4px。
     * 契约 §5 明确：<b>两个值都照抄，不要「修正」</b>。所以这里绘制用 {@code left+5/top+5}，
     * 而菜单里的 {@code SlotItemHandler} 用 {@code (CARD_SLOT_LEFT=175, CARD_SLOT_TOP=6)}。</p>
     */
    public static void drawCardPanel(GuiGraphics g, int left, int top) {
        final int w = 28;
        final int h = 28;
        g.fill(left, top, left + w, top + h, VoidPalette.PANEL);
        // 底板的 PADDING = 5（不是 6）：绘制原点 = left + 5、内凹行 = top + 5，
        // 见上面的 4px 错位说明与契约 §5 的核算。
        drawSlot(g, left + 5, top + 5);

        // ---- AE 的 4 条外扩白线（UpgradesPanel.java:162-165 原文照抄）--------------------
        // 这四条**不是**围着 28×28 底板的矩形边框，而是比底板更宽的一圈「括号」：
        //   hLine(slotOriginX-4, slotOriginX+11, ...)  → 水平方向跨 16px
        //   vLine(slotOriginX-5, ...) / (slotOriginX+12, ...) → 竖直方向跨 x=174 与 x=191
        // 换算到本项目：slotOriginX = left + 5（绘制原点，见 drawBackgroundLayer:135），
        // 所以水平线 x ∈ [left+1, left+17)，竖线在 x = left 与 x = left+17。
        // 也就是说它比 drawSlot 的高光行（left+5 .. left+23）**往左偏 5px**，
        // 与底板左边缘对齐 —— 这正是 AE 那圈括号的观感，别把它「对齐」到槽位上。
        //
        // 纵向：AE 用 slotOriginY 与 slotOriginY + SLOT_SIZE*slotCount - 1，
        // 单槽即 top+5 与 top+5+18-1 = top+22；竖线再各外扩 1px（-1 / +1）。
        //
        // 端点换算：AE 的 hLine/vLine 是**闭区间**，GuiGraphics.fill 是**右开区间**，
        // 所以 x2/x1 都要 +1 才是同一个像素集合（差 1px 肉眼几乎看不出，但既然要
        // 「AE 里什么样就什么样」，就按闭区间精确还原）：
        //   hLine(ox-4, ox+11)      → fill(ox-4, ..., ox+12, ...)
        //   vLine(x, oy-1, oy+18)   → fill(x, oy-1, x+1, oy+19)
        final int ox = left + 5;          // AE 的 slotOriginX
        final int oy = top + 5;           // AE 的 slotOriginY
        final int bracketRight = ox + 11; // AE 的 slotOriginX + 11（含）
        final int bottomY = oy + SLOT_SIZE * 1 - 1;   // AE 的 slotOriginY + SLOT_SIZE*1 - 1
        g.fill(ox - 4, oy, bracketRight + 1, oy + 1, VoidPalette.HIGHLIGHT);         // 上括号
        g.fill(ox - 4, bottomY, bracketRight + 1, bottomY + 1, VoidPalette.HIGHLIGHT); // 下括号
        g.fill(ox - 5, oy - 1, ox - 4, oy + SLOT_SIZE + 1, VoidPalette.HIGHLIGHT);    // 左竖线
        g.fill(ox + 12, oy - 1, ox + 13, oy + SLOT_SIZE + 1, VoidPalette.HIGHLIGHT);  // 右竖线
    }

    /**
     * 面板边框（07:156-180 六步，契约 §6）。
     *
     * <p><b>右侧没有阴影</b>：07:468 明确要求「底部有 2px 阴影、右侧没有」的不对称，
     * 这是 Minecraft 经典 GUI「光源从左上来」的立体感。<b>不要「修正」成对称</b>。</p>
     *
     * <p>纵向拆解（{@code H = h}）：{@code H-4} 高光 1px、{@code H-3..H-2} 阴影 2px、
     * {@code H-1} 外描边 1px。注意步骤 7 的阴影会覆盖步骤 6 高光的一部分，
     * 最终可见的正是「高光 1 + 阴影 2 + 描边 1」。</p>
     */
    public static void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, VoidPalette.OUTLINE);                       // 1) 全铺描边
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, VoidPalette.PANEL);         // 2) 填充
        g.fill(x + 1, y + 1, x + w - 1, y + 2, VoidPalette.HIGHLIGHT);         // 3) 顶高光
        g.fill(x + 1, y + 1, x + 2, y + h - 1, VoidPalette.HIGHLIGHT);         // 4) 左高光
        g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, VoidPalette.HIGHLIGHT); // 5) 右高光（无阴影）
        g.fill(x + 1, y + h - 4, x + w - 1, y + h - 3, VoidPalette.HIGHLIGHT); // 6) 底部高光
        g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, VoidPalette.SHADOW);    // 7) 底部 2px 阴影
        g.fill(x, y + h - 1, x + w, y + h, VoidPalette.OUTLINE);               // 8) 底部描边
    }

    /**
     * 联系度档位色（契约 §3.2）：四档<b>硬切</b>，禁止平滑插值。
     *
     * <p>旧实现用 RGB 线性插值做了「暗绿 → 亮绿」的渐变，07 铁律明确禁止渐变
     * （色带只允许离散档位，否则像素化风格被破坏）。这里用调色板内 4 个明度台阶表达强弱：
     * 深紫灰 → 中灰紫 → 槽位色 → 高光白。</p>
     *
     * @param permille 联系度千分比（调用方负责夹到 0..1000）
     */
    public static int contactTier(int permille) {
        if (permille >= 750) {
            return VoidPalette.HIGHLIGHT;
        }
        if (permille >= 500) {
            return VoidPalette.SLOT;
        }
        if (permille >= 250) {
            return VoidPalette.SHADOW;
        }
        return VoidPalette.DISABLED;
    }
}
