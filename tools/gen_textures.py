"""
按 12 号规范程序化生成 void-core 的 AE 风格毛胚贴图。

规范来源：参考模组/参考资料与实现要点/美术与表现设计/12-AE机器与物品贴图生成规范.md
基线：MC 1.21.1 / NeoForge 21.1.249

为什么程序化而不是扩散模型（12 号 §9.1）：
  扩散模型给不出精确的 1px 整数边界与精确色值，必然产生副像素模糊。
  本脚本用 20 行矩形绘制得到与 AE2 同构的结果。

用法:
  python tools/gen_textures.py
  # 生成 6 张 16x16 到 src/main/resources/assets/voidcore/textures/
  # 内置 §10.1 验收断言，失败即非零退出
"""
import os
import sys
from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TEX = os.path.join(ROOT, "src", "main", "resources", "assets", "voidcore", "textures")

# ---- 12 号 §3.1 紫灰机身阶（10 级，AI 用这套）----
BODY = {
    0: (0x41, 0x3F, 0x54),   # 最暗：槽线/描边
    1: (0x4D, 0x4D, 0x67),   # 次暗
    2: (0x69, 0x6D, 0x88),
    3: (0x78, 0x7E, 0x97),
    4: (0x87, 0x8F, 0xA5),
    5: (0x9A, 0x9F, 0xB4),
    6: (0xAD, 0xB0, 0xC4),   # 槽位填充
    7: (0xCB, 0xCC, 0xD4),   # 面板底色
    8: (0xDE, 0xDF, 0xE3),
    9: (0xF2, 0xF2, 0xF2),   # 白边
}
WHITE = BODY[9]
WHITE2 = (0xE8, 0xE8, 0xEA)   # §2.2 的暗 1 阶点缀

# ---- 12 号 §5.3 中性灰阶（卡片/工具/便携设备用）----
NEUTRAL = {
    0: (0x35, 0x39, 0x40),
    1: (0x4E, 0x53, 0x5A),
    2: (0x61, 0x66, 0x6D),
    3: (0x79, 0x7E, 0x84),
    4: (0xA5, 0xA7, 0xAC),
    5: (0xC1, 0xC3, 0xC7),
    6: (0xDE, 0xDF, 0xE2),
}

# ---- 12 号 §3.3 强调色（按语义）----
SPACE = ((0x5A, 0x47, 0x9E), (0x91, 0x5D, 0xCD), (0xB0, 0x6F, 0xDD))   # 空间紫：虚空
WARN = ((0xAA, 0x21, 0x2B), (0xD8, 0x3C, 0x3A), (0xF0, 0x76, 0x65))    # 警告红：危险/基岩

ALPHA_ZERO = (0, 0, 0, 0)


def new_canvas():
    return Image.new("RGBA", (16, 16), ALPHA_ZERO)


def rect(img, x, y, w, h, color):
    """12 号 §2.4 的 rect 语义：(x, y, width, height)，与 PIL 的右下开区间不同。"""
    for yy in range(y, y + h):
        for xx in range(x, x + w):
            if 0 <= xx < 16 and 0 <= yy < 16:
                img.putpixel((xx, yy), color + (255,) if len(color) == 3 else color)


def pset(img, x, y, color):
    if 0 <= x < 16 and 0 <= y < 16:
        img.putpixel((x, y), color + (255,) if len(color) == 3 else color)


# ---------------------------------------------------------------------------
# 12 号 §4.2 母题 A：同心回字（pattern_provider 实测结构）
# ---------------------------------------------------------------------------
def motif_ring(img, x0, y0, trio):
    """在 10x10 内容区画 2 层嵌套回字。x0,y0 = 内容区左上角。"""
    G, g, B = trio   # 主 / 亮 / 深

    # 外边框（x,y ∈ {0,9} 与 {1,8} 相对）
    for i in range(10):
        pset(img, x0 + i, y0 + 0, G)
        pset(img, x0 + i, y0 + 9, G)
        pset(img, x0 + 0, y0 + i, G)
        pset(img, x0 + 9, y0 + i, G)
    # 外框内圈点缀（亮色）
    for i in range(1, 9):
        pset(img, x0 + i, y0 + 1, g)
        pset(img, x0 + i, y0 + 8, g)
        pset(img, x0 + 1, y0 + i, g)
        pset(img, x0 + 8, y0 + i, g)
    # 内回字（相对 2..7）：上下两行是满的亮环
    for i in range(2, 8):
        pset(img, x0 + i, y0 + 2, g)
        pset(img, x0 + i, y0 + 7, g)
    # 中芯框：左右两条竖边用深色
    for i in range(2, 8):
        pset(img, x0 + 2, y0 + i, B)
        pset(img, x0 + 7, y0 + i, B)
    # 中心 2x2 深色块
    for dy in range(2):
        for dx in range(2):
            pset(img, x0 + 4 + dx, y0 + 4 + dy, B)


# ---------------------------------------------------------------------------
# 12 号 §4.1 母题 B：单一高亮符号（io_port_top 风格）
# ---------------------------------------------------------------------------
def motif_symbol(img, x0, y0, trio):
    """内容区铺暗底 + 中心一个亮符号。"""
    G, g, B = trio
    rect(img, x0, y0, 10, 10, B)                      # 暗底
    # 中心十字 / 菱形核心
    for i in range(3, 7):
        pset(img, x0 + i, y0 + 4, g)
        pset(img, x0 + i, y0 + 5, g)
    for i in range(3, 7):
        pset(img, x0 + 4, y0 + i, G)
        pset(img, x0 + 5, y0 + i, G)


# ---------------------------------------------------------------------------
# 12 号 §2.1 机器面四圈结构
# ---------------------------------------------------------------------------
def draw_machine_face(trio, motif="A"):
    """画一个 AE 风格机器面（16x16）。结构 1+1+1+10+1+1+1 = 16。"""
    img = new_canvas()

    # ① 圈0：最外 1px 白边
    rect(img, 0, 0, 16, 16, WHITE)
    # ② 圈1：向内 1px 紫黑槽线
    rect(img, 1, 1, 14, 14, BODY[0])
    # ③ 圈2：再向内 1px 白边
    rect(img, 2, 2, 12, 12, WHITE)
    # ④ 圈3：10x10 内容区
    rect(img, 3, 3, 10, 10, trio[2])
    if motif == "A":
        motif_ring(img, 3, 3, trio)
    else:
        motif_symbol(img, 3, 3, trio)

    # ⑤ 可选：圈0 / 圈2 洒少量 WHITE2 做倒角高光（§2.2 说占位可省略，这里加一点点对称感）
    for (x, y) in [(7, 0), (8, 0), (6, 15), (15, 6), (0, 9)]:
        pset(img, x, y, WHITE2)
    return img


def draw_machine_side(trio):
    """
    12 号 §2.3：_side / _front 面走「无浮雕」中亮版，避免与邻块出现双线。
    整片中亮 + 只做几何分区。
    """
    img = new_canvas()
    rect(img, 0, 0, 16, 16, BODY[5])        # 中亮底
    rect(img, 0, 0, 16, 1, BODY[6])         # 顶部一条稍亮
    rect(img, 0, 15, 16, 1, BODY[3])        # 底部一条稍暗
    rect(img, 1, 2, 14, 12, BODY[4])        # 内面板
    # 中心一个低调的虚空裂纹（强调色只出现在内容区，§0 铁律 3）
    for i in range(4, 12):
        pset(img, i, 8, trio[2])
    for i in range(6, 10):
        pset(img, 8, i, trio[1])
    return img


def draw_void_core_block(trio):
    """仪式方块：四圈结构 + 母题 B，基岩/危险语义。"""
    return draw_machine_face(trio, motif="B")


# ---------------------------------------------------------------------------
# 物品图标（12 号 §7）
# ---------------------------------------------------------------------------
def draw_card_icon(trio):
    """
    FE 兼容卡：§5.3 卡片底板用中性灰阶，中间 6x7 图标区放强调色。
    §7.1 卡片覆盖率可达 80%（它就是矩形）。
    """
    img = new_canvas()
    N = NEUTRAL
    # 卡片底板矩形：x 2..13, y 3..12（12x10）
    rect(img, 2, 3, 12, 10, N[1])            # 暗底
    rect(img, 2, 3, 12, 1, N[4])             # 顶高光
    rect(img, 2, 3, 1, 10, N[4])             # 左高光
    rect(img, 2, 12, 12, 1, N[0])            # 底阴影
    rect(img, 13, 3, 1, 10, N[0])            # 右阴影
    # 描边（1px 深色，非纯黑）
    for i in range(12):
        pset(img, 2 + i, 2, N[0])
        pset(img, 2 + i, 13, N[0])
    for i in range(2, 14):
        pset(img, 1, i, N[0])
        pset(img, 14, i, N[0])
    # 中间 6x7 图标区：强调色（虚空紫）+ 一个箭头符号表示「切换」
    G, g, B = trio
    for y in range(5, 11):
        for x in range(5, 11):
            pset(img, x, y, B)
    for i in range(3):
        pset(img, 6 + i, 7, g)
        pset(img, 6 + i, 8, g)
    pset(img, 9, 7, G)
    pset(img, 9, 8, G)
    pset(img, 8, 6, G)
    pset(img, 8, 9, G)
    return img


def draw_panel_icon(trio):
    """
    升级面板：§7.2 对角构图、左上留白、40-60% 覆盖率。
    画一块斜置的「板」，上面有虚空裂痕。
    """
    img = new_canvas()
    G, g, B = trio
    N = NEUTRAL
    # 斜置板：从左上到右下展开
    board = [
        (5, 3), (6, 3), (7, 3), (8, 3),
        (4, 4), (5, 4), (6, 4), (7, 4), (8, 4), (9, 4),
        (4, 5), (5, 5), (6, 5), (7, 5), (8, 5), (9, 5), (10, 5),
        (4, 6), (5, 6), (6, 6), (7, 6), (8, 6), (9, 6), (10, 6), (11, 6),
        (5, 7), (6, 7), (7, 7), (8, 7), (9, 7), (10, 7), (11, 7),
        (5, 8), (6, 8), (7, 8), (8, 8), (9, 8), (10, 8), (11, 8),
        (6, 9), (7, 9), (8, 9), (9, 9), (10, 9), (11, 9),
        (6, 10), (7, 10), (8, 10), (9, 10), (10, 10),
        (7, 11), (8, 11), (9, 11), (10, 11),
        (8, 12), (9, 12),
    ]
    for (x, y) in board:
        pset(img, x, y, N[3])
    # 描边（外围一圈深色）
    for (x, y) in board:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if (nx, ny) not in board and 0 <= nx < 16 and 0 <= ny < 16:
                if img.getpixel((nx, ny))[3] == 0:
                    pset(img, nx, ny, N[0])
    # 板面高光（左上）
    for (x, y) in [(5, 4), (6, 4), (5, 5), (4, 5), (7, 5)]:
        pset(img, x, y, N[5])
    # 虚空裂痕（强调色，只出现在板面内）
    for i in range(4):
        pset(img, 7 + i, 7 + (i % 2), g)
    pset(img, 6, 8, G)
    pset(img, 9, 6, G)
    return img


def draw_bare_item(trio):
    """
    简化版物品图标：一个等轴小方块 + 强调点（§7.5 元件的三面明度差）。
    注意：这是**方块物品**的备用图标，正常情况下方块物品直接复用方块模型，
    不需要独立贴图。留一份是为了「万一需要 item model」时有个能用的底。
    §7.1 要求覆盖率 40-60%，所以方块要占到 10x10。
    """
    img = new_canvas()
    G, g, B = trio
    N = NEUTRAL
    # 等轴立方体：顶面亮、左侧中、右侧略亮（§7.5 三面明度必须不同）
    body = [
        (5, 2), (6, 2), (7, 2), (8, 2), (9, 2),
        (3, 4), (4, 4), (5, 4), (6, 4), (7, 4), (8, 4), (9, 4), (10, 4), (11, 4),
        (2, 5), (3, 5), (4, 5), (5, 5), (6, 5), (7, 5), (8, 5), (9, 5), (10, 5), (11, 5), (12, 5),
        (2, 6), (3, 6), (4, 6), (5, 6), (6, 6), (7, 6), (8, 6), (9, 6), (10, 6), (11, 6), (12, 6),
        (2, 7), (3, 7), (4, 7), (5, 7), (6, 7), (7, 7), (8, 7), (9, 7), (10, 7), (11, 7), (12, 7),
        (2, 8), (3, 8), (4, 8), (5, 8), (6, 8), (7, 8), (8, 8), (9, 8), (10, 8), (11, 8), (12, 8),
        (3, 9), (4, 9), (5, 9), (6, 9), (7, 9), (8, 9), (9, 9), (10, 9), (11, 9),
        (4, 10), (5, 10), (6, 10), (7, 10), (8, 10), (9, 10), (10, 10),
        (5, 11), (6, 11), (7, 11), (8, 11), (9, 11),
        (6, 12), (7, 12), (8, 12),
    ]
    for (x, y) in body:
        pset(img, x, y, N[3])
    # 顶面（y<=4）提亮
    for (x, y) in body:
        if y <= 4:
            pset(img, x, y, N[5])
    # 左半提亮一点，右半压暗（制造体积）
    for (x, y) in body:
        cx = 7
        if x < cx and 5 <= y <= 9:
            pset(img, x, y, N[4])
        elif x > cx and 5 <= y <= 9:
            pset(img, x, y, N[2])
    # 描边
    for (x, y) in body:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if (nx, ny) not in body and 0 <= nx < 16 and 0 <= ny < 16:
                if img.getpixel((nx, ny))[3] == 0:
                    pset(img, nx, ny, N[0])
    # 中心虚空核（强调色只在内容区）
    for y in range(6, 9):
        for x in range(6, 9):
            pset(img, x, y, B)
    pset(img, 7, 7, G)
    pset(img, 6, 7, g)
    pset(img, 7, 6, g)
    return img


# ---------------------------------------------------------------------------
# 12 号 §10 验收断言
# ---------------------------------------------------------------------------
def check_machine_face(img, name):
    errs = []
    # 圈0：最外 1px 必须是白系（WHITE 或 WHITE2）
    for i in range(16):
        for (x, y) in ((i, 0), (i, 15), (0, i), (15, i)):
            p = img.getpixel((x, y))
            if p[:3] not in (WHITE, WHITE2):
                errs.append(f"圈0 ({x},{y}) = {p[:3]} 非白系")
    # 圈1：第 2 圈必须是紫黑
    for i in range(1, 15):
        for (x, y) in ((i, 1), (i, 14), (1, i), (14, i)):
            p = img.getpixel((x, y))
            if p[:3] not in (BODY[0], BODY[1]):
                errs.append(f"圈1 ({x},{y}) = {p[:3]} 非紫黑")
    # 圈2：第 3 圈回到白系
    for i in range(2, 14):
        for (x, y) in ((i, 2), (i, 13), (2, i), (13, i)):
            p = img.getpixel((x, y))
            if p[:3] not in (WHITE, WHITE2):
                errs.append(f"圈2 ({x},{y}) = {p[:3]} 非白系")
    # alpha 二值
    for y in range(16):
        for x in range(16):
            a = img.getpixel((x, y))[3]
            if a not in (0, 255):
                errs.append(f"({x},{y}) alpha={a} 非二值")
    if errs:
        print(f"  [FAIL] {name}: {len(errs)} 处不符，例 {errs[:3]}")
        return False
    print(f"  [OK]   {name}: 四圈结构 + alpha 二值 全通过")
    return True


def check_item_icon(img, name, min_cov=0.30, max_cov=0.85):
    opaque = sum(1 for y in range(16) for x in range(16) if img.getpixel((x, y))[3] > 0)
    cov = opaque / 256.0
    ok = min_cov <= cov <= max_cov
    # alpha 二值
    bad_a = [1 for y in range(16) for x in range(16) if img.getpixel((x, y))[3] not in (0, 255)]
    # 左上角至少 1px 留白
    tl_blank = img.getpixel((0, 0))[3] == 0
    print(f"  [{'OK' if ok and not bad_a and tl_blank else 'FAIL'}]   {name}: 覆盖率 {cov*100:.0f}%"
          f"（目标 {min_cov*100:.0f}-{max_cov*100:.0f}%）"
          f"{', alpha 非二值' if bad_a else ''}{', 左上未留白' if not tl_blank else ''}")
    return ok and not bad_a and tl_blank


def main():
    print("=== 生成贴图（12 号规范 §2/§4/§5/§7）===")
    os.makedirs(os.path.join(TEX, "block"), exist_ok=True)
    os.makedirs(os.path.join(TEX, "item"), exist_ok=True)

    outputs = {}

    # 方块面
    outputs["block/power_core_top.png"] = (draw_machine_face(SPACE, "A"), "face")
    outputs["block/power_core_side.png"] = (draw_machine_side(SPACE), "side")
    outputs["block/void_core.png"] = (draw_void_core_block(WARN), "face")

    # 物品图标
    outputs["item/void_compat_card.png"] = (draw_card_icon(SPACE), "item")
    # item/void_core_panel.png 已删除：void_core_panel 物品按用户裁决废弃，
    # 不再生成它的贴图（否则每次跑本脚本都会把删掉的文件又写回来）。
    outputs["item/power_core.png"] = (draw_bare_item(SPACE), "item")

    print("\n=== 写入 + 自检 ===")
    all_ok = True
    for rel, (img, kind) in outputs.items():
        path = os.path.join(TEX, rel.replace("/", os.sep))
        img.save(path)
        if kind == "face":
            all_ok &= check_machine_face(img, rel)
        elif kind == "side":
            # 侧面无浮雕，只查 alpha 二值与尺寸
            bad = [1 for y in range(16) for x in range(16) if img.getpixel((x, y))[3] not in (0, 255)]
            print(f"  [{'OK' if not bad else 'FAIL'}]   {rel}: 无浮雕侧面，alpha 二值")
            all_ok &= not bad
        else:
            all_ok &= check_item_icon(img, rel)

    print(f"\n=== 结果：{'全部通过' if all_ok else '有失败项'} ===")
    if not all_ok:
        sys.exit(1)


if __name__ == "__main__":
    main()
