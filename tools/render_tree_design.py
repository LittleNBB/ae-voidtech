"""
按 docs/design/UPGRADE_TREE_GRAPH_DESIGN.md 绘制时代Ⅱ节点图与队列状态图。

规格来源：天赋树设计/08-天赋树ui设计.md（形状/四态）+ AD-14/AD-15
输出：docs/tree-era2-nodes.png, docs/queue-states.png, docs/queue-schedule.png

用法: python tools/render_tree_design.py
"""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "docs")

# AE 七色（与 VoidPalette 一致）
BODY = {
    0: (0x41, 0x3F, 0x54),
    1: (0x4D, 0x4D, 0x67),
    2: (0x69, 0x6D, 0x88),
    4: (0x87, 0x8F, 0xA5),
    6: (0xAD, 0xB0, 0xC4),
    7: (0xCB, 0xCC, 0xD4),
    8: (0xDE, 0xDF, 0xE3),
    9: (0xF2, 0xF2, 0xF2),
}
BG = (0x1B, 0x1B, 0x22)
PANEL = BODY[7]
OUTLINE = BODY[0]
DIM = BODY[4]
HILIGHT = BODY[9]

# 三分支色（贴 07 明度带，不引入高饱和）
BRANCH_THROUGHPUT = (0x8F, 0x9A, 0xC4)   # 蓝紫偏冷
BRANCH_CONTACT = (0xA8, 0x92, 0xC4)      # 紫
BRANCH_CONVENIENCE = (0x92, 0xC4, 0xA8)  # 青绿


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
    import math
    pts = [(cx + r * math.cos(math.pi / 6 + i * math.pi / 3),
            cy + r * math.sin(math.pi / 6 + i * math.pi / 3)) for i in range(6)]
    d.polygon(pts, fill=fill, outline=outline, width=w)


def draw_era2():
    """时代Ⅱ（结构）节点图。"""
    W, H = 1000, 820
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    f_title = font(26, bold=True)
    f_h = font(17, bold=True)
    f_n = font(14)
    f_s = font(12)
    f_tiny = font(11)

    d.text((28, 22), "时代Ⅱ · 结构   节点布局", font=f_title, fill=HILIGHT)
    d.text((28, 56), "玩家只看到节点与连线；吞吐/联系/便利是设计侧分类，界面上不出现",
           font=f_s, fill=DIM)

    # 三条主干的位置（仅布局用，不画分支名 —— 分支是内部设计概念，玩家不可见）
    bx = [230, 500, 770]
    colors = [BODY[6], BODY[6], BODY[6]]   # 统一灰度：颜色只表达状态，不表达分支

    # 三支主干线
    top_y = 150
    for x in bx:
        d.line([(x, 640), (x, top_y)], fill=BODY[2], width=2)

    # 共同起点
    circle(d, 500, 700, 34, BODY[2], HILIGHT, 3)
    d.text((500 - 34, 734), "虚空核心", font=f_n, fill=HILIGHT)
    d.text((500 - 46, 752), "共同起点", font=f_tiny, fill=DIM)
    for x in bx:
        d.line([(500, 700), (x, 640)], fill=BODY[2], width=2)

    # 时代Ⅱ入口（中央）
    diamond(d, 500, 590, 42, BRANCH_CONVENIENCE, HILIGHT, 3)
    d.text((500 - 62, 546), "时代Ⅱ入口", font=f_n, fill=HILIGHT)
    d.text((500 - 54, 564), "解锁多方块", font=f_tiny, fill=DIM)
    d.text((500 - 30, 634), "era_entry", font=f_tiny, fill=BRANCH_CONVENIENCE)

    # 从入口向三分支分叉
    for x in bx:
        d.line([(500, 590), (x, 540)], fill=BODY[2], width=2)

    # 各分支节点（示例位置，非最终）
    rows = [
        # (y, 类型, 是否机制, 文字)
        (540, "circle", False, "数值 N1"),
        (470, "diamond", True, "机制 M1"),
        (400, "circle", False, "数值 N2"),
        (330, "circle", False, "数值 N3"),
        (255, "hexagon", True, "规则质变"),
    ]
    for x, c in zip(bx, colors):
        for y, shape, is_mech, label in rows:
            if shape == "circle":
                circle(d, x, y, 22, BODY[6], BODY[0], 2)
            elif shape == "diamond":
                diamond(d, x, y, 24, c, BODY[0], 2)
            else:
                hexagon(d, x, y, 26, BODY[1], HILIGHT, 2)
            d.text((x - 24, y + 28), label, font=f_tiny, fill=DIM)

    # 便利分支的末端奖励：自动升级（右侧岔出）
    ax, ay = 880, 400
    d.line([(770, 400), (ax - 24, ay - 30)], fill=BRANCH_CONVENIENCE, width=2)
    diamond(d, ax, ay - 40, 26, BRANCH_CONVENIENCE, HILIGHT, 3)
    d.text((ax - 34, ay - 78), "自动升级", font=f_n, fill=HILIGHT)
    d.text((ax - 52, ay - 62), "末端机制奖励", font=f_tiny, fill=BRANCH_CONVENIENCE)
    d.text((ax - 62, ay + 6), "前置：结构已成型", font=f_tiny, fill=DIM)
    d.text((ax - 62, ay + 22), "(动态条件)", font=f_tiny, fill=DIM)

    # 时代门槛
    d.line([(120, 150), (940, 150)], fill=BODY[1], width=1)
    d.text((820, 128), "时代Ⅲ 门槛", font=f_s, fill=DIM)

    # 图例
    ly = 800
    circle(d, 60, ly - 4, 8, BODY[6], BODY[0], 2)
    d.text((74, ly - 12), "数值(圆)", font=f_tiny, fill=DIM)
    diamond(d, 170, ly - 4, 9, BODY[9], BODY[0], 2)
    d.text((184, ly - 12), "机制(菱)", font=f_tiny, fill=DIM)
    hexagon(d, 280, ly - 4, 10, BODY[1], HILIGHT, 2)
    d.text((296, ly - 12), "规则(六边)", font=f_tiny, fill=DIM)
    d.text((400, ly - 12), "颜色只表达状态（亮=已解锁/中=可买/暗=未满足），不表达分支",
           font=f_tiny, fill=DIM)

    p = os.path.join(OUT, "tree-era2-nodes.png")
    img.save(p)
    print(f"saved {p}")


def draw_queue_states():
    """队列状态机。"""
    W, H = 1080, 660
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    f_title = font(24, bold=True)
    f_n = font(13)
    f_s = font(11)

    d.text((28, 22), "自动升级队列 · 状态机", font=f_title, fill=HILIGHT)
    d.text((28, 54), "每轮从头扫描，状态实时求值，不维护冻结集合", font=f_s, fill=DIM)

    states = [
        ("READY", 500, 130, (0x92, 0xC4, 0xA8), "执行"),
        ("BLOCKED_MATERIALS", 180, 240, (0xC4, 0x92, 0x92), "缺材料·可自愈"),
        ("BLOCKED_RECIPE", 180, 340, (0xC4, 0x6F, 0x6F), "缺配方·不自愈"),
        ("WAITING_PREREQUISITE", 180, 440, (0xC4, 0xB4, 0x92), "前置未满足"),
        ("WAITING_CPU", 180, 540, (0x92, 0xA8, 0xC4), "CPU 不可用"),
        ("UNREACHABLE", 900, 340, (0x69, 0x6D, 0x88), "not 条件成立"),
        ("CRAFTING", 900, 200, (0xB4, 0x92, 0xC4), "已提交 AE2"),
        ("PAUSED_GLOBAL", 500, 600, (0x87, 0x8F, 0xA5), "整队暂停"),
    ]

    for name, x, y, c, note in states:
        w, h = 200, 52
        d.rounded_rectangle([x - w // 2, y - h // 2, x + w // 2, y + h // 2],
                            radius=10, fill=BODY[1], outline=c, width=2)
        tw = d.textlength(name, font=f_n)
        d.text((x - tw / 2, y - 16), name, font=f_n, fill=HILIGHT)
        sw = d.textlength(note, font=f_s)
        d.text((x - sw / 2, y + 2), note, font=f_s, fill=c)

    # 从各状态指向 READY（可自愈）
    for name, x, y, c, note in states:
        if name in ("READY", "PAUSED_GLOBAL"):
            continue
        if name == "UNREACHABLE":
            continue
        d.line([(x + 100, y), (400, 150)], fill=BODY[2], width=1)

    d.text((300, 96), "材料到齐 / 前置完成 / CPU 空出 → 下一轮自动变 READY",
           font=f_s, fill=(0x92, 0xC4, 0xA8))

    # READY -> CRAFTING
    d.line([(600, 130), (800, 200)], fill=(0xB4, 0x92, 0xC4), width=2)
    d.text((655, 148), "预检通过", font=f_s, fill=(0xB4, 0x92, 0xC4))

    # CRAFTING -> 完成
    d.text((940, 240), "完成/失败", font=f_s, fill=DIM)
    d.text((940, 256), "→ 退款确认后出队", font=f_s, fill=DIM)

    # UNREACHABLE 说明
    d.text((790, 380), "not 条件成立：", font=f_s, fill=DIM)
    d.text((790, 396), "材料到了也不重试", font=f_s, fill=DIM)
    d.text((790, 412), "需改数据或换路线", font=f_s, fill=DIM)

    p = os.path.join(OUT, "queue-states.png")
    img.save(p)
    print(f"saved {p}")


def draw_schedule():
    """典型调度时序。"""
    W, H = 1000, 560
    img = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(img)
    f_title = font(24, bold=True)
    f_n = font(14)
    f_s = font(12)
    f_t = font(13)

    d.text((28, 22), "典型调度时序：A 阻塞 → C 先跑 → A 恢复 → B/D 补上", font=f_title, fill=HILIGHT)
    d.text((28, 54), "队列顺序永不改变；调度器只是越过不可执行的项", font=f_s, fill=DIM)

    x0 = 300
    col_w = 150
    rounds = ["轮次 1", "轮次 2", "轮次 3", "轮次 4"]
    for i, r in enumerate(rounds):
        d.text((x0 + i * col_w, 92), r, font=f_s, fill=DIM)

    # 每个节点的行
    nodes = [
        ("A", "缺材料", ["BLOCKED", "BLOCKED", "执行中", "完成"]),
        ("B (依赖A)", "等A", ["跳过", "跳过", "跳过", "执行中"]),
        ("C", "无依赖", ["执行中", "完成", "-", "-"]),
        ("D (依赖A)", "等A", ["跳过", "跳过", "跳过", "等待"]),
        ("E", "无依赖", ["跳过", "执行中", "完成", "-"]),
    ]

    y = 130
    for name, note, cells in nodes:
        d.text((40, y + 6), name, font=f_n, fill=HILIGHT)
        d.text((40, y + 26), note, font=f_s, fill=DIM)
        for i, cell in enumerate(cells):
            cx = x0 + i * col_w
            if cell == "执行中":
                c = (0x92, 0xC4, 0xA8)
            elif cell.startswith("BLOCKED"):
                c = (0xC4, 0x6F, 0x6F)
            elif cell == "跳过":
                c = BODY[2]
            elif cell == "完成":
                c = BODY[4]
            elif cell == "等待":
                c = (0xC4, 0xB4, 0x92)
            else:
                c = BODY[1]
            d.rounded_rectangle([cx, y, cx + 130, y + 40], radius=6,
                                fill=BODY[1], outline=c, width=2)
            tw = d.textlength(cell, font=f_s)
            d.text((cx + (130 - tw) / 2, y + 13), cell, font=f_s, fill=c)
        y += 74

    # 底部说明
    d.text((40, 512), "关键：A 一直在队首原位，从未移到队尾。轮次 3 材料到齐，A 立刻优先执行。",
           font=f_t, fill=(0x92, 0xC4, 0xA8))

    p = os.path.join(OUT, "queue-schedule.png")
    img.save(p)
    print(f"saved {p}")


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    draw_era2()
    draw_queue_states()
    draw_schedule()
