"""
按 docs/design/UPGRADE_TREE_GRAPH_DESIGN.md §1.3 绘制拓扑示意图。

必须体现：主干、多层分岔、支路末端断头、汇合、时代入口、无 category 文字。

用法: python tools/render_topology.py
输出: docs/tree-topology.png
"""
import os
import math
from PIL import Image, ImageDraw, ImageFont

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "docs")

# AE 七色
BODY = {
    0: (0x41, 0x3F, 0x54), 1: (0x4D, 0x4D, 0x67), 2: (0x69, 0x6D, 0x88),
    4: (0x87, 0x8F, 0xA5), 6: (0xAD, 0xB0, 0xC4), 7: (0xCB, 0xCC, 0xD4),
    9: (0xF2, 0xF2, 0xF2),
}
BG = (0x17, 0x17, 0x1D)
OUTLINE = BODY[0]
DIM = BODY[4]
HILIGHT = BODY[9]

# 状态色（颜色只表达状态，不表达分类）
C_UNLOCKED = BODY[7]
C_BUYABLE = BODY[9]
C_LOCKED = BODY[2]
C_JUNCTION = (0x92, 0xC4, 0xA8)   # 汇合点强调
C_LEAF = (0xC4, 0xB4, 0x92)       # 末端奖励强调


def font(size, bold=False):
    for p in ([r"C:\Windows\Fonts\msyhbd.ttc"] if bold else []) + [
            r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]:
        if os.path.exists(p):
            try:
                return ImageFont.truetype(p, size)
            except Exception:
                pass
    return ImageFont.load_default()


def circle(d, cx, cy, r, fill, outline, w=2):
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=fill, outline=outline, width=w)


def diamond(d, cx, cy, r, fill, outline, w=2):
    d.polygon([(cx, cy - r), (cx + r, cy), (cx, cy + r), (cx - r, cy)],
              fill=fill, outline=outline, width=w)


def hexagon(d, cx, cy, r, fill, outline, w=2):
    pts = [(cx + r * math.cos(math.pi / 6 + i * math.pi / 3),
            cy + r * math.sin(math.pi / 6 + i * math.pi / 3)) for i in range(6)]
    d.polygon(pts, fill=fill, outline=outline, width=w)


def link(d, p1, p2, color=None, w=2):
    d.line([p1, p2], fill=color or BODY[2], width=w)


def draw():
    W, H = 1180, 1080
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    f_title = font(27, bold=True)
    f_sub = font(13)
    f_n = font(13)
    f_t = font(11)
    f_b = font(12, bold=True)

    d.text((30, 22), "升级树拓扑：非对称分岔网络", font=f_title, fill=HILIGHT)
    d.text((30, 58), "主干多次分岔 · 支路可再分 · 可汇合 · 可末端断头 · 颜色只表达状态",
           font=f_sub, fill=DIM)

    # ---------------- 时代门槛（顶部） ----------------
    d.line([(120, 120), (1060, 120)], fill=BODY[1], width=1)
    d.text((880, 98), "时代Ⅲ 门槛（未定）", font=f_t, fill=DIM)

    # ---------------- 汇合节点 J1（两条路合并） ----------------
    jx, jy = 590, 200
    diamond(d, jx, jy, 34, C_JUNCTION, HILIGHT, 3)
    d.text((jx - 60, jy - 76), "汇合：时代Ⅱ入口", font=f_b, fill=C_JUNCTION)
    d.text((jx - 58, jy - 58), "junction · 解锁多方块", font=f_t, fill=C_JUNCTION)

    # ---------------- 主干三个节点 ----------------
    # 左支（A）：390；中支（B）：590；右支（C）：820 / 950
    yA, yB, yC = 420, 380, 420

    # A 分支：从左汇入 J1
    circle(d, 390, yA, 24, C_UNLOCKED, OUTLINE, 2)
    link(d, (390, yA - 24), (jx - 20, jy + 24), BODY[2], 2)
    d.text((390 - 26, yA + 30), "数值", font=f_t, fill=DIM)

    # B 分支：从下往上主干
    circle(d, 590, yB, 26, C_BUYABLE, HILIGHT, 3)
    link(d, (590, yB - 26), (jx, jy + 34), BODY[2], 3)   # 粗线 = 主干
    d.text((590 + 34, yB - 8), "数值（可买）", font=f_t, fill=C_BUYABLE)

    # C 分支
    circle(d, 820, yC, 24, C_UNLOCKED, OUTLINE, 2)
    link(d, (820, yC - 24), (jx + 20, jy + 24), BODY[2], 2)
    d.text((820 - 26, yC + 30), "数值", font=f_t, fill=DIM)

    # ---------------- 中间层分岔 ----------------
    # B 主干向上分岔出两条：左 B1、右 B2
    b1x, b2x, by = 500, 690, 545
    link(d, (590, yB + 26), (b1x, by - 20), BODY[2], 2)
    link(d, (590, yB + 26), (b2x, by - 20), BODY[2], 2)

    diamond(d, b1x, by, 22, C_LOCKED, OUTLINE, 2)
    d.text((b1x - 34, by + 28), "主要机制", font=f_t, fill=DIM)
    diamond(d, b2x, by, 22, C_LOCKED, OUTLINE, 2)
    d.text((b2x - 34, by + 28), "主要机制", font=f_t, fill=DIM)

    # B1 再向下分岔（sub_branch）
    s1x, s2x, sy = 445, 555, 675
    link(d, (b1x, by + 22), (s1x, sy - 18), BODY[2], 2)
    link(d, (b1x, by + 22), (s2x, sy - 18), BODY[2], 2)

    # --- 关键：s1 支路末端断头（leaf_reward）---
    circle(d, s1x, sy, 18, C_LOCKED, OUTLINE, 2)
    d.text((s1x - 20, sy + 22), "数值", font=f_t, fill=DIM)
    lx, ly = 370, 785
    link(d, (s1x, sy + 18), (lx, ly - 16), C_LEAF, 2)
    diamond(d, lx, ly, 20, C_LEAF, HILIGHT, 2)
    d.text((lx - 30, ly + 24), "末端小机制", font=f_t, fill=C_LEAF)
    d.text((lx - 34, ly + 40), "leaf_reward", font=f_t, fill=DIM)
    # 断头标记：向下画一小段虚线并打叉
    d.line([(lx, ly + 20), (lx, ly + 34)], fill=C_LEAF, width=1)
    d.line([(lx - 6, ly + 38), (lx + 6, ly + 48)], fill=C_LEAF, width=2)
    d.line([(lx + 6, ly + 38), (lx - 6, ly + 48)], fill=C_LEAF, width=2)
    d.text((lx + 12, ly + 38), "到此终止，不接回", font=f_t, fill=C_LEAF)

    # s2 数值
    circle(d, s2x, sy, 18, C_LOCKED, OUTLINE, 2)
    d.text((s2x - 20, sy + 22), "数值", font=f_t, fill=DIM)

    # B2 向下走数值
    n2x, n2y = 690, 675
    link(d, (b2x, by + 22), (n2x, n2y - 18), BODY[2], 2)
    circle(d, n2x, n2y, 18, C_LOCKED, OUTLINE, 2)
    d.text((n2x - 20, n2y + 22), "数值", font=f_t, fill=DIM)

    # ---------------- 底部汇合：s2 与 n2 合并 ----------------
    hx, hy = 600, 800
    link(d, (s2x, sy + 18), (hx - 40, hy - 16), BODY[2], 2)
    link(d, (n2x, n2y + 18), (hx + 40, hy - 16), BODY[2], 2)
    diamond(d, hx, hy, 26, C_JUNCTION, HILIGHT, 3)
    d.text((hx - 44, hy + 30), "汇合 junction", font=f_t, fill=C_JUNCTION)
    d.text((hx - 30, hy + 46), "推动时代门槛", font=f_t, fill=DIM)

    # ---------------- 右支末端断头（自动升级） ----------------
    ax, ay = 985, 600
    link(d, (820, yC + 24), (ax - 30, ay - 40), BODY[2], 2)
    circle(d, 900, 520, 18, C_LOCKED, OUTLINE, 2)
    d.text((880, 544), "数值", font=f_t, fill=DIM)
    link(d, (820, yC + 24), (900, 520 - 18), BODY[2], 2)
    link(d, (900, 520 + 18), (ax - 24, ay - 34), BODY[2], 2)

    diamond(d, ax, ay, 24, C_LEAF, HILIGHT, 2)
    d.text((ax - 30, ay - 66), "自动升级", font=f_b, fill=C_LEAF)
    d.text((ax - 40, ay - 50), "leaf_reward", font=f_t, fill=DIM)
    d.text((ax - 66, ay + 30), "前置：结构已成型", font=f_t, fill=DIM)
    # 断头标记
    d.line([(ax, ay + 24), (ax, ay + 38)], fill=C_LEAF, width=1)
    d.line([(ax - 6, ay + 42), (ax + 6, ay + 52)], fill=C_LEAF, width=2)
    d.line([(ax + 6, ay + 42), (ax - 6, ay + 52)], fill=C_LEAF, width=2)

    # ---------------- 根节点 ----------------
    rx, ry = 590, 930
    circle(d, rx, ry, 30, BODY[2], HILIGHT, 3)
    link(d, (rx, ry - 30), (hx, hy + 26), BODY[2], 3)
    d.text((rx - 34, ry + 34), "虚空核心 root", font=f_n, fill=HILIGHT)

    # ---------------- 图例 ----------------
    ly = 1044
    circle(d, 60, ly, 9, C_UNLOCKED, OUTLINE, 2)
    d.text((74, ly - 8), "已解锁", font=f_t, fill=DIM)
    circle(d, 150, ly, 9, C_BUYABLE, HILIGHT, 3)
    d.text((164, ly - 8), "可购买", font=f_t, fill=DIM)
    circle(d, 250, ly, 9, C_LOCKED, OUTLINE, 2)
    d.text((264, ly - 8), "未满足", font=f_t, fill=DIM)
    diamond(d, 350, ly, 10, C_JUNCTION, HILIGHT, 2)
    d.text((364, ly - 8), "汇合", font=f_t, fill=C_JUNCTION)
    diamond(d, 440, ly, 10, C_LEAF, HILIGHT, 2)
    d.text((454, ly - 8), "末端奖励", font=f_t, fill=C_LEAF)
    circle(d, 560, ly, 9, C_LOCKED, OUTLINE, 2)
    d.text((574, ly - 8), "圆=数值", font=f_t, fill=DIM)
    diamond(d, 680, ly, 10, C_LOCKED, OUTLINE, 2)
    d.text((694, ly - 8), "菱=机制", font=f_t, fill=DIM)
    hexagon(d, 800, ly, 11, C_LOCKED, HILIGHT, 2)
    d.text((816, ly - 8), "六边=规则", font=f_t, fill=DIM)

    p = os.path.join(OUT, "tree-topology.png")
    img.save(p)
    print(f"saved {p} ({W}x{H})")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    draw()
