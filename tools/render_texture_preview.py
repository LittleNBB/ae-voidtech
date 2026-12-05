"""
把生成的 16x16 贴图放大并排输出，附色板图例。给玩家看的画面。

用法: python tools/render_texture_preview.py
输出: docs/textures-preview.png
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = os.path.join(ROOT, "src", "main", "resources", "assets", "voidcore", "textures")
OUT = os.path.join(ROOT, "docs", "textures-preview.png")

SCALE = 12
PAD = 18
LABEL_H = 26
HEADER_H = 54
LEGEND_H = 120

ITEMS = [
    ("block/power_core_top.png", "发电核心 · 顶面", "四圈浮雕 + 回字母题"),
    ("block/power_core_side.png", "发电核心 · 侧面", "无浮雕（AE io_port 做法）"),
    ("item/void_compat_card.png", "FE 兼容卡", "中性灰底 + 图标区"),
    # item/void_core_panel.png 已随 void_core_panel 物品一并废弃删除。
    ("item/power_core.png", "发电核心 · 物品", "等轴立方体"),
]

# 中央球体五种结构方块（Round 1 占位美术）。单独一张图，见 OUT_BLOCKS。
STRUCTURE_ITEMS = [
    ("block/void_dome_panel.png", "虚空穹片", "冷灰片框 · 雾白分缝（占位）"),
    ("block/void_membrane.png", "虚空界膜", "冷蓝半透明 alpha 渐变（占位）"),
    ("block/void_lattice.png", "虚空晶格", "琥珀金非对称缠绕线（占位）"),
    ("block/void_stabilizer.png", "虚空稳定器", "中性灰金属锚定环（占位）"),
    ("block/void_convergence_node.png", "虚空汇流节点", "偏蓝冷色汇聚（占位）"),
]

BODY = ["#413F54", "#4D4D67", "#696D88", "#787E97", "#878FA5",
        "#9A9FB4", "#ADB0C4", "#CBCCD4", "#DEDFE3", "#F2F2F2"]
SPACE = ["#5A479E", "#915DCD", "#B06FDD"]
WARN = ["#AA212B", "#D83C3A", "#F07665"]
NEUTRAL = ["#353940", "#4E535A", "#61666D", "#797E84", "#A5A7AC", "#C1C3C7", "#DEDFE2"]
# 12 号 §3.3 补充：界膜（输入/正面 冷蓝）、晶格（合成/图案 琥珀金）、汇流节点（能量/电力 偏蓝）
FRONT = ["#9CD3FF", "#DAFFFF", "#5E8FC4"]
GOLD_MOTIF = ["#CE9835", "#E8C64B", "#B76E22"]
ENERGY = ["#2D69E1", "#3894FF", "#40C1FF"]

OUT = os.path.join(ROOT, "docs", "textures-preview.png")
# 五种结构方块的占位预览单独出一张，标题里明确写「占位」。
OUT_BLOCKS = os.path.join(ROOT, "docs", "images", "blocks", "placeholder-blocks.png")


def hex2rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def find_font(size, bold=False):
    cands = [r"C:\Windows\Fonts\msyhbd.ttc" if bold else r"C:\Windows\Fonts\msyh.ttc",
             r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]
    for p in cands:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


def main():
    cell = 16 * SCALE
    cols = 3
    rows = 2
    grid_w = cols * (cell + PAD) + PAD
    grid_h = rows * (cell + LABEL_H + PAD) + PAD

    W = max(grid_w, 900)
    H = HEADER_H + grid_h + LEGEND_H

    img = Image.new("RGB", (W, H), (0x1B, 0x1B, 0x22))
    d = ImageDraw.Draw(img)

    f_title = find_font(22, bold=True)
    f_sub = find_font(13)
    f_label = find_font(14, bold=True)
    f_small = find_font(11)

    # 标题
    d.text((PAD, 12), "void-core 毛胚贴图", font=f_title, fill=(0xF2, 0xF2, 0xF2))
    d.text((PAD, 38), "16×16 · AE 风格四圈结构 · 程序化生成（非 AI 扩散模型）",
           font=f_sub, fill=(0x87, 0x8F, 0xA5))

    # 贴图网格
    for i, (rel, title, note) in enumerate(ITEMS):
        path = os.path.join(TEX, rel.replace("/", os.sep))
        if not os.path.exists(path):
            continue
        tx = Image.open(path).convert("RGBA")
        big = tx.resize((cell, cell), Image.NEAREST)

        c = i % cols
        r = i // cols
        x = PAD + c * (cell + PAD)
        y = HEADER_H + PAD + r * (cell + LABEL_H + PAD)

        # 棋盘格底（显示透明区）
        for by in range(0, cell, 8):
            for bx in range(0, cell, 8):
                cchk = (0x2A, 0x2A, 0x33) if ((bx // 8 + by // 8) % 2 == 0) else (0x22, 0x22, 0x2A)
                d.rectangle([x + bx, y + by, x + bx + 7, y + by + 7], fill=cchk)
        img.paste(big, (x, y), big)

        # 边框
        d.rectangle([x - 1, y - 1, x + cell, y + cell], outline=(0x41, 0x3F, 0x54))

        d.text((x, y + cell + 4), title, font=f_label, fill=(0xDE, 0xDF, 0xE3))
        d.text((x, y + cell + 20), note, font=f_small, fill=(0x87, 0x8F, 0xA5))

    # 色板图例
    ly = HEADER_H + grid_h + 6
    d.text((PAD, ly), "调色板（12 号规范实测值）", font=f_label, fill=(0xDE, 0xDF, 0xE3))
    ly += 22

    def draw_pal(name, colors, y, x0):
        d.text((x0, y), name, font=f_small, fill=(0x87, 0x8F, 0xA5))
        sw = 26
        for j, h in enumerate(colors):
            bx = x0 + 88 + j * (sw + 3)
            d.rectangle([bx, y - 2, bx + sw, y + 12], fill=hex2rgb(h))

    draw_pal("机身紫灰", BODY, ly, PAD)
    ly += 20
    draw_pal("空间紫", SPACE, ly, PAD)
    draw_pal("警告红", WARN, ly + 0, PAD + 420)
    ly += 20
    draw_pal("中性灰", NEUTRAL, ly, PAD)

    ly += 26
    d.text((PAD, ly), "毛胚说明：仅搭骨架，后续返工只需替换 PNG，不改代码。",
           font=f_small, fill=(0xF0, 0x76, 0x65))

    img.save(OUT)
    print(f"saved {OUT}  ({img.width}x{img.height})")
    render_structure_blocks()


def render_structure_blocks():
    """中央球体五种结构方块的占位贴图预览（Round 1，标题明确标注占位）。"""
    cell = 16 * SCALE
    cols = 3
    rows = 2
    grid_w = cols * (cell + PAD) + PAD
    grid_h = rows * (cell + LABEL_H + PAD) + PAD

    W = max(grid_w, 900)
    LEGEND = 96
    H = HEADER_H + grid_h + LEGEND

    img = Image.new("RGB", (W, H), (0x1B, 0x1B, 0x22))
    d = ImageDraw.Draw(img)

    f_title = find_font(22, bold=True)
    f_sub = find_font(13)
    f_label = find_font(14, bold=True)
    f_small = find_font(11)

    d.text((PAD, 12), "中央球体结构方块 · 占位贴图（Round 1）",
           font=f_title, fill=(0xF2, 0xF2, 0xF2))
    d.text((PAD, 38),
           "16×16 · 全部为占位美术，不是最终资源 · 模型是整块 cube，无弧面/无真曲线/无折射",
           font=f_sub, fill=(0x87, 0x8F, 0xA5))

    for i, (rel, title, note) in enumerate(STRUCTURE_ITEMS):
        path = os.path.join(TEX, rel.replace("/", os.sep))
        if not os.path.exists(path):
            print(f"  [WARN] 缺贴图：{path}")
            continue
        tx = Image.open(path).convert("RGBA")
        big = tx.resize((cell, cell), Image.NEAREST)

        c = i % cols
        r = i // cols
        x = PAD + c * (cell + PAD)
        y = HEADER_H + PAD + r * (cell + LABEL_H + PAD)

        # 棋盘格底（界膜的半透明必须靠棋盘格才看得出来）
        for by in range(0, cell, 8):
            for bx in range(0, cell, 8):
                cchk = (0x2A, 0x2A, 0x33) if ((bx // 8 + by // 8) % 2 == 0) else (0x22, 0x22, 0x2A)
                d.rectangle([x + bx, y + by, x + bx + 7, y + by + 7], fill=cchk)
        img.paste(big, (x, y), big)

        d.rectangle([x - 1, y - 1, x + cell, y + cell], outline=(0x41, 0x3F, 0x54))
        d.text((x, y + cell + 4), title, font=f_label, fill=(0xDE, 0xDF, 0xE3))
        d.text((x, y + cell + 20), note, font=f_small, fill=(0x87, 0x8F, 0xA5))

    ly = HEADER_H + grid_h + 6
    d.text((PAD, ly), "调色板（全部取自 12 号规范已登记色板，未新造颜色）",
           font=f_label, fill=(0xDE, 0xDF, 0xE3))
    ly += 22

    def draw_pal(name, colors, y, x0):
        d.text((x0, y), name, font=f_small, fill=(0x87, 0x8F, 0xA5))
        sw = 26
        # 色块起点按标签实测宽度排，避免中文标签被色块压掉或越界裁切
        tx = x0 + 8 + int(d.textlength(name, font=f_small))
        for j, h in enumerate(colors):
            bx = tx + j * (sw + 3)
            d.rectangle([bx, y - 2, bx + sw, y + 12], fill=hex2rgb(h))

    draw_pal("机身紫灰（穹片/晶格底）", BODY, ly, PAD)
    ly += 20
    draw_pal("冷蓝（界膜）", FRONT, ly, PAD)
    draw_pal("琥珀金（晶格）", GOLD_MOTIF, ly, PAD + 340)
    ly += 20
    draw_pal("中性灰（稳定器）", NEUTRAL, ly, PAD)
    draw_pal("偏蓝冷色（汇流节点）", ENERGY, ly, PAD + 340)

    ly += 26
    d.text((PAD, ly),
           "占位说明：弧面、分段、不规则缠绕曲线与折射属于阶段 2 的 Blockbench 建模；"
           "替换美术只需换 PNG / 换模型，不改代码。",
           font=f_small, fill=(0xF0, 0x76, 0x65))

    os.makedirs(os.path.dirname(OUT_BLOCKS), exist_ok=True)
    img.save(OUT_BLOCKS)
    print(f"saved {OUT_BLOCKS}  ({img.width}x{img.height})")


if __name__ == "__main__":
    main()
