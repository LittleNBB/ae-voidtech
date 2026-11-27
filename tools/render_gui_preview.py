"""
按 PowerCoreScreen.java 的真实常量为 void-core GUI 生成像素级预览图。

这个 GUI 完全由整数坐标的 GuiGraphics.fill() 绘制，所以可以 100% 复现。
每个数值都从源码抄来，注释里标注来源行，便于核对。

用法: python tools/render_gui_preview.py
输出: docs/gui-preview-<scenario>.png (4x 放大，最近邻)
"""
from PIL import Image, ImageDraw, ImageFont
import os

# ---- 调色板（VoidPalette.java 原件）----
PANEL = (0xCB, 0xCC, 0xD4)
SLOT = (0xAD, 0xB0, 0xC4)
HIGHLIGHT = (0xF2, 0xF2, 0xF2)
WHITE = (0xFF, 0xFF, 0xFF)
OUTLINE = (0x41, 0x3F, 0x54)
SHADOW = (0x87, 0x8F, 0xA5)
INNER = (0x9A, 0x9F, 0xB4)
DISABLED = (0x69, 0x6D, 0x88)

# ---- 面板几何（PowerCoreMenu.java:49-51）----
W, H = 176, 260

# ---- 布局常量（PowerCoreScreen.java）----
INV_LEFT = 8
SLOT_STEP = 18
INV_TOP = H - 84          # 176
HOTBAR_TOP = H - 26       # 234
INV_TITLE_Y = H - 95      # 165
INV_ROWS, INV_COLS = 3, 9

CARD_PANEL_LEFT = W - 2   # 174
CARD_PANEL_TOP = 0

BAR_X, BAR_Y, BAR_W, BAR_H = 10, 20, 16, 110
TICK_LEN, TICK_COUNT = 4, 4
COL_X = 34
CONTENT_RIGHT = W - 8
STATUS_Y, STATUS_STEP = 20, 12
SEPARATOR_Y = 52
ROW_Y, ROW_STEP, BTN_H = 58, 12, 12
LV_RIGHT = 104
MAX_ROWS = 7
BTN_X, BTN_W = 110, 56
SIDE_BTN_X, SIDE_BTN_Y = 90, 148
SIDE_BTN_W, SIDE_BTN_H, SIDE_BTN_GAP = 12, 12, 1
CONTACT_LABEL_Y, CONTACT_LABEL_X = 150, 8

UPGRADE_NAMES = [
    "虚空吞吐", "联系深度", "输出倍增",
    "虚空汲取", "流体灌注", "化学品灌注", "核废料侵蚀",
]
SIDE_LABELS = ["D", "U", "N", "S", "W", "E"]   # Direction.values() 顺序

SCALE = 4


def px(img, x0, y0, x1, y1, c):
    """GuiGraphics.fill 语义：右下开区间。"""
    d = ImageDraw.Draw(img)
    d.rectangle([x0, y0, x1 - 1, y1 - 1], fill=c)


def draw_panel(img, x, y, w, h):
    """VoidPalette.drawPanel：07:156-180 六步。右侧无阴影。"""
    px(img, x, y, x + w, y + h, OUTLINE)                        # 1)
    px(img, x + 1, y + 1, x + w - 1, y + h - 1, PANEL)          # 2)
    px(img, x + 1, y + 1, x + w - 1, y + 2, HIGHLIGHT)          # 3) 顶
    px(img, x + 1, y + 1, x + 2, y + h - 1, HIGHLIGHT)          # 4) 左
    px(img, x + w - 2, y + 1, x + w - 1, y + h - 1, HIGHLIGHT)  # 5) 右（无阴影）
    px(img, x + 1, y + h - 4, x + w - 1, y + h - 3, HIGHLIGHT)  # 6) 底部高光
    px(img, x + 1, y + h - 3, x + w - 1, y + h - 1, SHADOW)     # 7) 底部 2px 阴影
    px(img, x, y + h - 1, x + w, y + h, OUTLINE)                # 8) 底部描边


def draw_slot(img, left, top):
    """VoidPalette.drawSlot：07:236-241 逐像素验证配方。"""
    px(img, left, top - 1, left + 18, top, HIGHLIGHT)       # 高光 18x1
    px(img, left, top, left + 16, top + 1, INNER)           # 内凹 16x1
    px(img, left, top + 1, left + 16, top + 16, SLOT)       # 填充 16x15


def draw_card_panel(img, left, top):
    """VoidPalette.drawCardPanel：28x28 底板 + 槽位 + AE 的 4 条括号线。"""
    w = h = 28
    px(img, left, top, left + w, top + h, PANEL)
    draw_slot(img, left + 5, top + 5)
    ox, oy = left + 5, top + 5
    br = ox + 11
    by = oy + 18 * 1 - 1
    px(img, ox - 4, oy, br + 1, oy + 1, HIGHLIGHT)
    px(img, ox - 4, by, br + 1, by + 1, HIGHLIGHT)
    px(img, ox - 5, oy - 1, ox - 4, oy + 18 + 1, HIGHLIGHT)
    px(img, ox + 12, oy - 1, ox + 13, oy + 18 + 1, HIGHLIGHT)


def contact_tier(permille):
    if permille >= 750:
        return HIGHLIGHT
    if permille >= 500:
        return SLOT
    if permille >= 250:
        return SHADOW
    return DISABLED


def text(img, draw, s, x, y, c, small_font):
    draw.text((x, y - 1), s, font=small_font, fill=c)


def render(scenario):
    # 画布要宽于面板：AE 的升级栏挂在面板**右外侧**（x=174..202），
    # 如果只按 176 宽画，卡槽会被裁掉，看不出它其实突出在面板外面。
    CW = W + 34
    img = Image.new("RGB", (CW, H), (0, 0, 0))
    # 背景：深色（模拟游戏世界透出）
    px(img, 0, 0, CW, H, (40, 40, 46))

    draw_panel(img, 0, 0, W, H)

    # 联系度竖条
    permille = scenario["permille"]
    px(img, BAR_X - 1, BAR_Y - 1, BAR_X + BAR_W + 1, BAR_Y + BAR_H + 1, OUTLINE)
    px(img, BAR_X, BAR_Y, BAR_X + BAR_W, BAR_Y + BAR_H, DISABLED)
    filled = round(BAR_H * (permille / 1000.0))
    if filled > 0:
        px(img, BAR_X, BAR_Y + BAR_H - filled, BAR_X + BAR_W, BAR_Y + BAR_H,
           contact_tier(permille))
    for i in range(TICK_COUNT + 1):
        ty = BAR_Y + BAR_H - BAR_H * i // TICK_COUNT
        px(img, BAR_X + BAR_W + 1, ty, BAR_X + BAR_W + 1 + TICK_LEN, ty + 1, OUTLINE)

    # 分隔线
    px(img, COL_X, SEPARATOR_Y, CONTENT_RIGHT, SEPARATOR_Y + 1, INNER)

    # 卡槽底板
    draw_card_panel(img, CARD_PANEL_LEFT, CARD_PANEL_TOP)

    # 背包 36 格
    for r in range(INV_ROWS):
        for c in range(INV_COLS):
            draw_slot(img, INV_LEFT + c * SLOT_STEP, INV_TOP + r * SLOT_STEP)
    for c in range(INV_COLS):
        draw_slot(img, INV_LEFT + c * SLOT_STEP, HOTBAR_TOP)

    # 升级按钮（7 行）
    levels = scenario["levels"]
    for i, name in enumerate(UPGRADE_NAMES):
        rowY = ROW_Y + i * ROW_STEP
        by = rowY - 1
        maxed = levels[i] >= scenario["maxLevels"][i]
        bg = DISABLED if maxed else SLOT
        border = OUTLINE
        px(img, BTN_X, by, BTN_X + BTN_W, by + BTN_H, bg)
        px(img, BTN_X, by, BTN_X + BTN_W, by + 1, border)
        px(img, BTN_X, by + BTN_H - 1, BTN_X + BTN_W, by + BTN_H, border)
        px(img, BTN_X, by, BTN_X + 1, by + BTN_H, border)
        px(img, BTN_X + BTN_W - 1, by, BTN_X + BTN_W, by + BTN_H, border)

    # 面按钮（6 个三态）
    modes = scenario["sideModes"]
    for i, mode in enumerate(modes):
        bx = SIDE_BTN_X + i * (SIDE_BTN_W + SIDE_BTN_GAP)
        bg = {"DISABLED": DISABLED, "INPUT": SLOT, "FE_OUTPUT": WHITE}[mode]
        px(img, bx, SIDE_BTN_Y, bx + SIDE_BTN_W, SIDE_BTN_Y + SIDE_BTN_H, bg)
        px(img, bx, SIDE_BTN_Y, bx + SIDE_BTN_W, SIDE_BTN_Y + 1, OUTLINE)
        px(img, bx, SIDE_BTN_Y + SIDE_BTN_H - 1, bx + SIDE_BTN_W, SIDE_BTN_Y + SIDE_BTN_H, OUTLINE)
        px(img, bx, SIDE_BTN_Y, bx + 1, SIDE_BTN_Y + SIDE_BTN_H, OUTLINE)
        px(img, bx + SIDE_BTN_W - 1, SIDE_BTN_Y, bx + SIDE_BTN_W, SIDE_BTN_Y + SIDE_BTN_H, OUTLINE)

    return img


def find_font(size):
    for p in [
        r"C:\Windows\Fonts\msyh.ttc",
        r"C:\Windows\Fonts\simhei.ttf",
        r"C:\Windows\Fonts\simsun.ttc",
    ]:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


SCENARIOS = {
    "early": {
        "label": "前期：刚做完仪式，几乎什么都没解锁",
        "permille": 120,
        "levels": [0, 0, 0, 0, 0, 0, 0],
        "maxLevels": [3, 3, 3, 1, 1, 1, 1],
        "sideModes": ["DISABLED"] * 6,
    },
    "mid": {
        "label": "中期：接了 ME 网络，点开了 AE 汲取与流体",
        "permille": 610,
        "levels": [2, 1, 1, 1, 1, 0, 0],
        "maxLevels": [3, 3, 3, 1, 1, 1, 1],
        "sideModes": ["INPUT", "DISABLED", "INPUT", "FE_OUTPUT", "DISABLED", "DISABLED"],
    },
    "late": {
        "label": "后期：全节点解锁，插了兼容卡走 FE 输出",
        "permille": 940,
        "levels": [3, 3, 3, 1, 1, 1, 1],
        "maxLevels": [3, 3, 3, 1, 1, 1, 1],
        "sideModes": ["FE_OUTPUT", "FE_OUTPUT", "INPUT", "INPUT", "DISABLED", "DISABLED"],
    },
}


def main():
    out_dir = os.path.join(os.path.dirname(__file__), "..", "docs")
    os.makedirs(out_dir, exist_ok=True)
    f9 = find_font(9 * 1)   # 原始分辨率下用 9px，放大后再绘制以保证清晰
    for key, sc in SCENARIOS.items():
        img = render(sc)
        big = img.resize((img.width * SCALE, img.height * SCALE), Image.NEAREST)
        d = ImageDraw.Draw(big)
        font = find_font(9 * SCALE)
        font_btn = find_font(8 * SCALE)

        # 文字（放大后绘制，保证可读）
        levels = sc["levels"]
        for i, name in enumerate(UPGRADE_NAMES):
            rowY = ROW_Y + i * ROW_STEP
            lv = f"Lv {levels[i]}/{sc['maxLevels'][i]}"
            lvw = d.textlength(lv, font=font)
            lvX = LV_RIGHT - lvw / SCALE
            # 名称可用宽度 = lvX - GAP - COL_X；超宽截断加省略号（与 Java 的
            # plainSubstrByWidth 行为一致，否则中文名会钻到 Lv 下面）
            nameMax = lvX - 2 - COL_X
            disp = name
            while d.textlength(disp, font=font) / SCALE > nameMax and len(disp) > 1:
                disp = disp[:-1]
            if disp != name:
                disp = disp[:-1] + "…"
            d.text((COL_X * SCALE, rowY * SCALE), disp, font=font, fill=OUTLINE)
            d.text((lvX * SCALE, rowY * SCALE), lv, font=font, fill=SHADOW)

            by = (rowY - 1) * SCALE
            maxed = levels[i] >= sc["maxLevels"][i]
            label = "已满级" if maxed else f"升级 {levels[i]}/{sc['maxLevels'][i]}"
            fg = PANEL if maxed else OUTLINE
            lw = d.textlength(label, font=font_btn)
            d.text((BTN_X * SCALE + (BTN_W * SCALE - lw) / 2, by + 2 * SCALE),
                   label, font=font_btn, fill=fg)

        # 面按钮字母
        for i, mode in enumerate(sc["sideModes"]):
            bx = SIDE_BTN_X + i * (SIDE_BTN_W + SIDE_BTN_GAP)
            fg = OUTLINE if mode == "FE_OUTPUT" else PANEL
            lw = d.textlength(SIDE_LABELS[i], font=font_btn)
            d.text((bx * SCALE + (SIDE_BTN_W * SCALE - lw) / 2, SIDE_BTN_Y * SCALE + 2 * SCALE),
                   SIDE_LABELS[i], font=font_btn, fill=fg)

        # 状态 3 行
        p = sc["permille"]
        lines = [
            f"AE/t：{2.5 * p / 100:.2f}",
            f"当前模式：{'FE 缓冲' if 'FE_OUTPUT' in sc['sideModes'] else ('AE 直出' if p > 0 else '离线')}",
            f"投料速度：{p / 100:.1f} /s",
        ]
        for i, s in enumerate(lines):
            d.text((COL_X * SCALE, (STATUS_Y + i * STATUS_STEP) * SCALE), s, font=font, fill=OUTLINE)

        # 联系度
        d.text((CONTACT_LABEL_X * SCALE, CONTACT_LABEL_Y * SCALE),
               f"联系度：{p / 10:.1f}%", font=font, fill=OUTLINE)

        # 标题
        d.text((8 * SCALE, 6 * SCALE), "虚空核心 · 升级面板", font=font, fill=OUTLINE)

        # 库存标签
        d.text((INV_LEFT * SCALE, INV_TITLE_Y * SCALE), "物品栏", font=font, fill=OUTLINE)

        path = os.path.join(out_dir, f"gui-preview-{key}.png")
        big.save(path)
        print(f"saved {path}  ({big.width}x{big.height})")


if __name__ == "__main__":
    main()
