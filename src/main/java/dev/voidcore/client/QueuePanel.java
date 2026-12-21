package dev.voidcore.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import dev.voidcore.upgrade.net.QueueItemWire;

/**
 * 升级树界面底部的<b>自动升级队列抽屉</b>。
 *
 * <h2>为什么是底部抽屉，不是右侧一栏</h2>
 * <p>设计文档原本画的是「左树右队列」两栏布局。实机约束推翻了它：
 * {@code UpgradeTreeScreen} 的面板宽度是 {@code clamp(width - 12, 200, 420)} ——
 * <b>最多 420 像素</b>。在 420 里切两栏，树画布只剩不到 200px，
 * 而树有 142 个节点、需要横向展开（分层 DAG 布局）。
 * 那样做等于用「看不见树」换「看得见队列」。</p>
 *
 * <p>底部抽屉是同一个意图在真实空间里的可行形态：树保持全宽，
 * 队列在下方展开，玩家点一下标题栏即可收起 —— 看树时收起、管队列时展开。</p>
 *
 * <h2>客户端<b>只渲染</b>，不推导（用户裁决）</h2>
 * <p>本类的每一个字段都直接取自 {@link QueueItemWire}：状态、缺口、原因文案、
 * 探测进度、是否在飞。它<b>不做</b>以下任何一件事：</p>
 * <ul>
 *   <li>不自己判断「材料够不够」—— 那需要一份必然过时的库存快照；</li>
 *   <li>不自己拼阻塞原因 —— {@code reasonText} 是服务端生成的同一句话，
 *       玩家报障时引用的就是它，排查时不需要在两套文案之间翻译；</li>
 *   <li>不做乐观更新 —— 点击后只发包，界面等服务端回包再变。
 *       否则服务端拒绝时客户端会显示一个从未发生的状态。</li>
 * </ul>
 *
 * <h2>AE 风格</h2>
 * <p>全部走 {@link VoidPalette}：面板用 {@code drawPanel}、每一行用
 * {@code drawSlotTall}、状态徽章用它那 7 个离散档位色。<b>零新增美术资源</b>，
 * 无渐变，不发明第 9 色。</p>
 */
public final class QueuePanel {

    // ---- 几何全部委托 QueuePanelGeometry ----
    //
    // 本类只负责「画」，所有位置与尺寸都向那个纯 JDK 类要。
    // 两处各算一遍必然在某次改动后错位，而错位的表现是「点到了不对的行」。

    /** 抽屉标题栏高度（转发，供 Screen 与测试引用同一常量）。 */
    public static final int TITLE_H = dev.voidcore.upgrade.client.QueuePanelGeometry.TITLE_H;

    /** 展开后最多显示几行（第一版不做滚动）。 */
    public static final int MAX_VISIBLE_ROWS =
            dev.voidcore.upgrade.client.QueuePanelGeometry.MAX_VISIBLE_ROWS;

    /**
     * 一个可点击区域。
     *
     * @param kind   动作类型
     * @param nodeId 归属节点（{@link Kind#TOGGLE} 时为 {@code null}）
     * @param delta  仅 MOVE_* 有意义（-1 / +1）
     */
    public record Hit(Hit.Kind kind, String nodeId, int delta) {
        /** 动作类型。 */
        public enum Kind {
            /** 展开 / 收起抽屉。 */
            TOGGLE,
            /** 取消这一项。 */
            REMOVE,
            /** 显式级联取消。 */
            CASCADE_REMOVE,
            /** 上移。 */
            MOVE_UP,
            /** 下移。 */
            MOVE_DOWN,
            /** 恢复自动研究（仅暂停时出现）。 */
            RESUME
        }
    }

    private final List<Hit> hits = new ArrayList<>();

    /**
     * 「恢复自动研究」按钮的矩形（仅暂停时有效）。
     *
     * <p><b>为什么存成字段而不是每次重算</b>：按钮的位置取决于页脚文案宽度，
     * 而文案随语言变化。渲染时算一次、命中时用同一份结果，
     * 是唯一能保证「画在哪就点在哪」的做法 —— 两处各算一遍必然在某次改动后错位。</p>
     *
     * <p>{@code w <= 0} 表示当前没有该按钮（未暂停）。</p>
     */
    private int resumeHitX;
    private int resumeHitY;
    private int resumeHitW;
    private int resumeHitH;
    /**
     * 抽屉当前是否展开。
     *
     * <p>放在本类而不是 Screen 里：它是面板自己的显示状态，且 Screen 已经有
     * 平移/缩放/悬停等一堆字段，再加一个会和它们混在一起。</p>
     */
    private boolean expanded;

    public boolean expanded() {
        return expanded;
    }

    public void setExpanded(boolean expanded) {
        this.expanded = expanded;
    }

    /**
     * 本帧需要的高度（含标题栏与页脚）。全部转给 {@link dev.voidcore.upgrade.client.QueuePanelGeometry}。
     *
     * @param itemCount 队列项数（决定展开时的高度）
     */
    public int height(int itemCount) {
        return dev.voidcore.upgrade.client.QueuePanelGeometry.height(itemCount, expanded);
    }

    /**
     * 带可用空间上限的高度。
     *
     * <p>夹取的理由与下限见 {@link dev.voidcore.upgrade.client.QueuePanelGeometry#height(int, boolean, int)}。</p>
     *
     * @param itemCount 队列项数
     * @param maxHeight 可用高度上限（调用方传「面板高度的一半」）
     */
    public int height(int itemCount, int maxHeight) {
        return dev.voidcore.upgrade.client.QueuePanelGeometry.height(itemCount, expanded, maxHeight);
    }

    /**
     * 在给定高度下实际能显示几行。
     *
     * <p>必须由高度反推，而不是各自算一遍 —— 见几何类注释。</p>
     */
    public int visibleRows(int itemCount, int drawerHeight) {
        return dev.voidcore.upgrade.client.QueuePanelGeometry.visibleRows(
                itemCount, drawerHeight, expanded);
    }

    /**
     * 渲染抽屉。
     *
     * @param g        绘制上下文
     * @param font     字体（由 Screen 传入）
     * @param left     面板左边缘（绝对坐标）
     * @param top      抽屉顶边（绝对坐标）
     * @param width    面板宽度
     * @param items    队列项（服务端下发，按顺序）
     * @param action   本轮动作描述
     * @param pause    暂停原因（空串 = 没暂停）
     * @param limit    队列上限（显示 {@code 3/8}）
     * @param mouseX   鼠标（悬停高亮）
     * @param mouseY   鼠标
     */
    public void render(GuiGraphics g, net.minecraft.client.gui.Font font,
                       int left, int top, int width,
                       List<QueueItemWire> items, String action, String pause, int limit,
                       int mouseX, int mouseY) {
        render(g, font, left, top, width, height(items == null ? 0 : items.size()),
                items, action, pause, limit, false, mouseX, mouseY);
    }

    /**
     * 渲染抽屉（带实际高度）。
     *
     * <p><b>为什么必须传 {@code drawerHeight}</b>：{@link #height} 在空间不足时会被夹取，
     * 若渲染仍按「最多 4 行」去画，最后一行就会画到面板外面。两者必须用同一份高度。</p>
     */
    public void render(GuiGraphics g, net.minecraft.client.gui.Font font,
                       int left, int top, int width, int drawerHeight,
                       List<QueueItemWire> items, String action, String pause, int limit,
                       int mouseX, int mouseY) {
        render(g, font, left, top, width, drawerHeight, items, action, pause, limit,
                false, mouseX, mouseY);
    }

    /**
     * 渲染抽屉（全参数版本）。
     *
     * @param autoPaused 自动研究是否被玩家暂停 —— 面板必须显示它，
     *                   否则玩家清空队列后只看到「队列为空」，会以为系统马上又会填满
     */
    public void render(GuiGraphics g, net.minecraft.client.gui.Font font,
                       int left, int top, int width, int drawerHeight,
                       List<QueueItemWire> items, String action, String pause, int limit,
                       boolean autoPaused, int mouseX, int mouseY) {
        this.hits.clear();
        // 每帧重置：未暂停时这个按钮不该留下上一帧的矩形。
        this.resumeHitW = 0;
        this.resumeHitH = 0;

        // ---- 标题栏（永远可见）----
        VoidPalette.drawPanel(g, left, top, width, TITLE_H);
        String arrow = expanded ? "▼" : "▶";
        int count = items == null ? 0 : items.size();
        // 数量用「3/8」而不是只显示 3：上限是自动研究停止加入的原因，
        // 不显示它玩家只会看到队列停在某个数字上不动（裁决 3）。
        String title = arrow + " 自动升级队列  " + count + "/" + limit
                + (autoPaused ? "  ⏸" : "");
        g.drawString(font, title, left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD, top + 2, VoidPalette.OUTLINE, false);
        hits.add(new Hit(Hit.Kind.TOGGLE, null, 0));

        if (!expanded) {
            return;
        }

        // 实际能画几行：由高度反推，保证「高度」与「内容」永远对得上。
        int rows = visibleRows(count, drawerHeight);
        int y = top + TITLE_H;

        // ---- 空队列 ----
        if (items == null || items.isEmpty() || rows == 0) {
            if (rows > 0) {
                g.drawString(font, "（队列为空）", left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD + 2, y + 5,
                        VoidPalette.SHADOW, false);
            }
            renderFooter(g, font, left, top + drawerHeight - dev.voidcore.upgrade.client.QueuePanelGeometry.FOOTER_LINE_H, width,
                    action, pause, count, limit, autoPaused);
            return;
        }

        // ---- 每一行 ----
        for (int i = 0; i < rows; i++) {
            drawRow(g, font, left, y, width, i + 1, items.get(i), mouseX, mouseY);
            y += dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_H;
        }
        // 有未显示的行时补一句，而不是静默截断
        //（静默截断会让玩家以为队列就这么长）。
        int hidden = count - rows;
        if (hidden > 0) {
            String more = "还有 " + hidden + " 项未显示";
            g.drawString(font, clip(font, more, width - dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD * 2), left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD + 2,
                    y + 2, VoidPalette.SHADOW, false);
        }

        renderFooter(g, font, left, top + drawerHeight - dev.voidcore.upgrade.client.QueuePanelGeometry.FOOTER_LINE_H, width,
                action, pause, count, limit, autoPaused);
    }

    /**
     * 画一行。
     *
     * <p>布局（从左到右）：<b>行号</b> → 节点名 → 状态徽章 → 操作按钮（× ↑ ↓）。</p>
     *
     * @param lineNo <b>连续行号</b>（从 1 起），不是内部的 {@code sequence}。
     *               裁决 2 明确「GUI 显示连续列表位置，不直接显示内部 sequence 数值」——
     *               因为交换之后 sequence 已经不再对应任何玩家可理解的东西
     *               （它只是排序键，可能是 7 和 3 这样不连续的数字）。
     */
    private void drawRow(GuiGraphics g, net.minecraft.client.gui.Font font,
                         int left, int y, int width, int lineNo, QueueItemWire item,
                         int mouseX, int mouseY) {
        // 行底：用加高物品格，保住「高光在 top-1」这条 AE 不变量。
        VoidPalette.drawSlotTall(g, left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD, y + 2, dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_H - 3);

        // 行号：玩家需要它来指认「第几项」，而内部 sequence 交换后是乱的。
        String no = lineNo + ".";
        int noX = left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD + 2;
        g.drawString(font, no, noX, y + 4, VoidPalette.SHADOW, false);

        // 节点名从行号右侧开始，为状态徽章和四个按钮保留宽度。
        // 否则长节点名会画到徽章与按钮上面（那是最刺眼的一类重叠）。
        String name = shortName(item.nodeId());
        String badge = statusText(item.status());
        int buttonLeft = dev.voidcore.upgrade.client.QueuePanelGeometry.cascadeButtonX(left, width);
        int reservedRight = left + width - buttonLeft + font.width(badge) + 4;
        int nameX = noX + font.width(no) + 2;
        int nameSpace = Math.max(0, (left + width - reservedRight) - nameX);
        if (nameSpace > 0) {
            g.drawString(font, clip(font, name, nameSpace), nameX, y + 4,
                    VoidPalette.OUTLINE, false);
        }

        // 状态徽章：右上角。颜色取自 VoidPalette 的离散档位（无渐变）。
        int badgeW = font.width(badge);
        int badgeX = buttonLeft - badgeW - 2;
        g.drawString(font, badge, badgeX, y + 4, statusColor(item.status()), false);

        // 第二行：缺口（有就显示，最多 3 项）+ 溢出。
        // 可用宽度要让出按钮区（第二行不与按钮重叠，但右侧留白更整齐）。
        int textY = y + 12;
        int detailSpace = Math.max(0, buttonLeft - noX - 2);
        String detail = gapText(item);
        if (!detail.isEmpty() && detailSpace > 0) {
            g.drawString(font, clip(font, detail, detailSpace), noX, textY,
                    VoidPalette.SHADOW, false);
        }

        // 探测进度：只在 inFlight 且 required > 0 时显示（服务端决定是否给这个数）
        if (item.inFlight() && item.probesRequired() > 0) {
            String progress = item.probesDone() + "/" + item.probesRequired() + " 次";
            // 进度行挤在缺口行下方；若缺口行已占用，则用更暗的色叠在同一位置右侧，
            // 避免与缺口文字重叠（两者都是「关于这一项的补充信息」）。
            int progressX = noX;
            if (!detail.isEmpty()) {
                progressX = noX + Math.min(font.width(clip(font, detail, detailSpace)),
                        Math.max(0, detailSpace - font.width(progress) - 2));
            }
            g.drawString(font, progress, progressX, textY,
                    VoidPalette.DISABLED, false);
        }

        // ---- 操作按钮：× ↑ ↓ ----
        int btnY = y + 4;
        int removeX = dev.voidcore.upgrade.client.QueuePanelGeometry.removeButtonX(left, width);
        int upX = dev.voidcore.upgrade.client.QueuePanelGeometry.upButtonX(left, width);
        int downX = dev.voidcore.upgrade.client.QueuePanelGeometry.downButtonX(left, width);
        int cascadeX = dev.voidcore.upgrade.client.QueuePanelGeometry.cascadeButtonX(left, width);

        drawButton(g, font, cascadeX, btnY, "!", isHovered(mouseX, mouseY, cascadeX, btnY));
        drawButton(g, font, removeX, btnY, "x", isHovered(mouseX, mouseY, removeX, btnY));
        drawButton(g, font, upX, btnY, "^", isHovered(mouseX, mouseY, upX, btnY));
        drawButton(g, font, downX, btnY, "v", isHovered(mouseX, mouseY, downX, btnY));

        hits.add(new Hit(Hit.Kind.CASCADE_REMOVE, item.nodeId(), 0));
        hits.add(new Hit(Hit.Kind.REMOVE, item.nodeId(), 0));
        hits.add(new Hit(Hit.Kind.MOVE_UP, item.nodeId(), -1));
        hits.add(new Hit(Hit.Kind.MOVE_DOWN, item.nodeId(), 1));
    }

    /** 页脚：本轮动作 + 暂停原因 + 上限提示。 */
    private void renderFooter(GuiGraphics g, net.minecraft.client.gui.Font font,
                              int left, int y, int width,
                              String action, String pause,
                              int count, int limit, boolean autoPaused) {
        String footer;
        int color = VoidPalette.SHADOW;
        if (autoPaused) {
            // 自动研究被玩家暂停 —— 这是「为什么队列不再增长」的直接答案，
            // 优先级高于本轮动作与暂停原因：那两者说的是「系统在做什么」，
            // 而这一条说的是「系统被关掉了」。
            footer = "已暂停 · 点此恢复";
            color = VoidPalette.DISABLED;
            // 暂停时这条页脚本身就是一个按钮：玩家能看见状态，就必须能从同一个
            // 地方改回来 —— 否则「暂停」对非 OP 玩家是单向门。
            resumeHitX = left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD;
            resumeHitY = y;
            resumeHitW = Math.min(font.width(footer) + 4, width - dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD * 2);
            resumeHitH = dev.voidcore.upgrade.client.QueuePanelGeometry.FOOTER_LINE_H;
        } else if (pause != null && !pause.isEmpty()) {
            // 暂停优先：它是「为什么什么都不动」的直接答案。
            footer = "暂停：" + pause;
            color = VoidPalette.DISABLED;
        } else if (limit > 0 && count >= limit) {
            // 裁决 3：达到上限时明确提示自动研究暂时无法加入新项目。
            footer = "已达上限，自动研究暂停加入";
            color = VoidPalette.DISABLED;
        } else if (action != null && !action.isEmpty()) {
            footer = "本轮：" + action;
        } else {
            footer = "";
        }
        if (!footer.isEmpty()) {
            g.drawString(font, clip(font, footer, width - dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD * 2),
                    left + dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_PAD, y, color, false);
        }
    }

    /** 画一个按钮（正方形 + 居中单字符）。 */
    private static void drawButton(GuiGraphics g, net.minecraft.client.gui.Font font,
                                   int x, int y, String label, boolean hovered) {
        // 底用 SLOT、悬停换 HIGHLIGHT —— 与物品格的 hover 语言一致（AE 自己也是提亮）。
        g.fill(x, y, x + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN, y + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN, hovered ? VoidPalette.HIGHLIGHT : VoidPalette.SLOT);
        g.fill(x, y + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN - 1, x + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN, y + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN, VoidPalette.SHADOW);
        g.drawString(font, label, x + (dev.voidcore.upgrade.client.QueuePanelGeometry.BTN - font.width(label)) / 2,
                y + (dev.voidcore.upgrade.client.QueuePanelGeometry.BTN - 8) / 2, VoidPalette.OUTLINE, false);
    }

    /**
     * 命中测试：返回被点中的动作，没有则 {@code null}。
     *
     * <p>调用方（Screen）应当在把事件交给 super 之前调它 —— 本面板的按钮
     * 不能被父类的槽位逻辑吃掉。</p>
     *
     * @param mouseX 鼠标
     * @param mouseY 鼠标
     * @param items  队列项（用于计算每一行的按钮位置）
     */
    public Hit hitAt(double mouseX, double mouseY, int left, int top, int width,
                     List<QueueItemWire> items) {
        int count = items == null ? 0 : items.size();
        return hitAt(mouseX, mouseY, left, top, width,
                height(count), items);
    }

    /**
     * 命中测试（带实际高度）。
     *
     * <p><b>为什么也要传高度</b>：命中测试必须只认「真正画出来的那些行」。
     * 若它按「最多 4 行」去算，而渲染因空间不足只画了 2 行，
     * 玩家点第 3 行的位置会命中一个不存在的按钮 —— 那是最难查的一类交互 bug
     * （点了没反应，或删掉了另一个项）。</p>
     */
    public Hit hitAt(double mouseX, double mouseY, int left, int top, int width,
                     int drawerHeight, List<QueueItemWire> items) {
        // 标题栏：整条都可点（展开/收起）。
        if (mouseX >= left && mouseX < left + width
                && mouseY >= top && mouseY < top + TITLE_H) {
            return new Hit(Hit.Kind.TOGGLE, null, 0);
        }
        if (!expanded) {
            return null;
        }
        // 恢复按钮优先于行内按钮：它画在页脚、与行不重叠，但先判它更安全
        //（将来页脚上移时不会误命中）。
        if (this.resumeHitW > 0
                && mouseX >= resumeHitX && mouseX < resumeHitX + resumeHitW
                && mouseY >= resumeHitY && mouseY < resumeHitY + resumeHitH) {
            return new Hit(Hit.Kind.RESUME, null, 0);
        }
        int count = items == null ? 0 : items.size();
        int rows = visibleRows(count, drawerHeight);
        for (int i = 0; i < rows; i++) {
            QueueItemWire item = items.get(i);
            int rowY = top + TITLE_H + i * dev.voidcore.upgrade.client.QueuePanelGeometry.ROW_H;
            int btnY = rowY + 4;
            int removeX = dev.voidcore.upgrade.client.QueuePanelGeometry.removeButtonX(left, width);
            int upX = dev.voidcore.upgrade.client.QueuePanelGeometry.upButtonX(left, width);
            int downX = dev.voidcore.upgrade.client.QueuePanelGeometry.downButtonX(left, width);
            int cascadeX = dev.voidcore.upgrade.client.QueuePanelGeometry.cascadeButtonX(left, width);

            if (inRect(mouseX, mouseY, cascadeX, btnY)) {
                return new Hit(Hit.Kind.CASCADE_REMOVE, item.nodeId(), 0);
            }
            if (inRect(mouseX, mouseY, removeX, btnY)) {
                return new Hit(Hit.Kind.REMOVE, item.nodeId(), 0);
            }
            if (inRect(mouseX, mouseY, upX, btnY)) {
                return new Hit(Hit.Kind.MOVE_UP, item.nodeId(), -1);
            }
            if (inRect(mouseX, mouseY, downX, btnY)) {
                return new Hit(Hit.Kind.MOVE_DOWN, item.nodeId(), 1);
            }
        }
        return null;
    }

    // ---- 文案与配色 ----------------------------------------------------------------

    /**
     * 状态 → 面板上显示的短文案。
     *
     * <p>服务端给的是 {@code QueueStatus.name()}，这里只做本地化，不做语义判断。
     * 遇到不认识的状态返回原串而不是「未知」—— 原串至少能让人去 grep 服务端代码。</p>
     */
    private static String statusText(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "READY" -> "可购买";
            case "BLOCKED_MATERIALS" -> "缺材料";
            case "BLOCKED_RECIPE" -> "缺配方";
            case "WAITING_PREREQUISITE" -> "等前置";
            // 「在等 CPU」而不是「合成中」：这一项还没有被 AE2 收下，
            // 缺口找得到、样板也在，唯一缺的是一台空闲 CPU（见 QueueStatus#WAITING_CPU）。
            // 说成「合成中」会让玩家以为已经下单了 —— 那是两句完全不同的事实。
            case "WAITING_CPU" -> "等 CPU";
            case "WAITING_STRUCTURE" -> "等结构";
            case "CRAFTING" -> "合成中";
            case "CANCEL_REQUESTED" -> "取消中";
            case "UNREACHABLE" -> "不可达";
            case "PAUSED_GLOBAL" -> "暂停";
            case "UNKNOWN" -> "待判定";
            default -> status;
        };
    }

    /**
     * 状态 → 颜色。
     *
     * <p><b>只用 {@link VoidPalette} 的既有色</b>（07 规范：7 色 + DISABLED）。
     * 用明度台阶而不是色相来表达好坏：AE 的视觉语言里没有绿/红，
     * 引入它们会让面板与整个模组的观感断裂。</p>
     */
    private static int statusColor(String status) {
        if (status == null) {
            return VoidPalette.SHADOW;
        }
        return switch (status) {
            case "READY" -> VoidPalette.WHITE;          // 最亮 = 可执行
            case "CRAFTING" -> VoidPalette.HIGHLIGHT;   // 在跑
            case "WAITING_CPU" -> VoidPalette.HIGHLIGHT; // 已排到，只差一台空闲 CPU
            case "BLOCKED_MATERIALS" -> VoidPalette.SLOT;
            case "WAITING_STRUCTURE" -> VoidPalette.SHADOW;
            case "WAITING_PREREQUISITE" -> VoidPalette.SHADOW;
            case "CANCEL_REQUESTED" -> VoidPalette.SHADOW;
            case "BLOCKED_RECIPE" -> VoidPalette.DISABLED;
            case "UNREACHABLE" -> VoidPalette.DISABLED;
            case "PAUSED_GLOBAL" -> VoidPalette.DISABLED;
            default -> VoidPalette.SHADOW;
        };
    }

    /** 缺口 → 一行文案（最多 3 项 + 「等 N 项」）。 */
    private static String gapText(QueueItemWire item) {
        if (item.gaps().isEmpty() && item.gapOverflow() <= 0) {
            // 没有缺口时显示原因文案（可能为空）。这一行是「为什么不动」的位置，
            // 有原因就显示原因，否则留白。
            return item.reasonText() == null ? "" : item.reasonText();
        }
        StringBuilder sb = new StringBuilder();
        if ("WAITING_STRUCTURE".equals(item.status()) && item.reasonText() != null) {
            sb.append(item.reasonText()).append("，缺材料 ");
        }
        for (int i = 0; i < item.gaps().size(); i++) {
            if (i > 0) {
                sb.append("，");
            }
            QueueItemWire.GapWire gap = item.gaps().get(i);
            sb.append(gap.amount()).append("x ").append(shortName(gap.itemId()));
        }
        if (item.gapOverflow() > 0) {
            sb.append(" 等 ").append(item.gapOverflow()).append(" 项");
        }
        return sb.toString();
    }

    /** 去掉命名空间前缀（面板空间紧张，且本模组内物品名不易混淆）。 */
    private static String shortName(String id) {
        if (id == null) {
            return "";
        }
        int colon = id.indexOf(':');
        return colon >= 0 ? id.substring(colon + 1) : id;
    }

    /** 按像素宽度截断并加省略号。 */
    private static String clip(net.minecraft.client.gui.Font font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 0) {
            return "";
        }
        if (font.width(text) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        int limit = maxWidth - font.width(ellipsis);
        if (limit <= 0) {
            return ellipsis;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            if (font.width(sb.toString() + text.charAt(i)) > limit) {
                break;
            }
            sb.append(text.charAt(i));
        }
        return sb + ellipsis;
    }

    private static boolean isHovered(double mouseX, double mouseY, int x, int y) {
        return inRect(mouseX, mouseY, x, y);
    }

    private static boolean inRect(double mouseX, double mouseY, int x, int y) {
        return mouseX >= x && mouseX < x + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN && mouseY >= y && mouseY < y + dev.voidcore.upgrade.client.QueuePanelGeometry.BTN;
    }

    /**
     * 供 Screen 画的悬浮提示。
     *
     * @param hit      命中的动作
     * @param expanded 当前是否展开（决定「展开」还是「收起」的文案）
     */
    public static Component hintFor(Hit hit, boolean expanded) {
        if (hit == null) {
            return Component.empty();
        }
        return switch (hit.kind()) {
            case TOGGLE -> Component.literal(expanded ? "收起队列" : "展开队列")
                    .withStyle(ChatFormatting.GRAY);
            case REMOVE -> Component.translatable("gui.voidcore.queue.remove_hint")
                    .withStyle(ChatFormatting.GRAY);
            case CASCADE_REMOVE -> Component.translatable("gui.voidcore.queue.cascade_remove_hint")
                    .withStyle(ChatFormatting.GRAY);
            case MOVE_UP -> Component.literal("上移").withStyle(ChatFormatting.GRAY);
            case MOVE_DOWN -> Component.literal("下移").withStyle(ChatFormatting.GRAY);
            case RESUME -> Component.literal("恢复自动研究").withStyle(ChatFormatting.GRAY);
        };
    }
}
