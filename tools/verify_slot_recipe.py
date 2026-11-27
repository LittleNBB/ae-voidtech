"""
用 AE2 的真实 GUI 贴图独立复验 void-core 的槽位绘制配方。

目的：07 号文档声称 draw_slot 与 drive.png 逐像素零差异，但我没复验过。
这个脚本直接从 AE2 原始贴图采样，反推槽位的真实像素结构，
再和 void-core 的 drawSlot 实现对比。

用法: python tools/verify_slot_recipe.py
"""
from PIL import Image
import os
import sys

AE2 = r"X:\AI\AI对话\我的世界模组开发\参考模组\Applied-Energistics-2\src\main\resources\assets\ae2\textures\guis"

# void-core 的调色板（VoidPalette.java）
OURS = {
    "PANEL": (0xCB, 0xCC, 0xD4),
    "SLOT": (0xAD, 0xB0, 0xC4),
    "HIGHLIGHT": (0xF2, 0xF2, 0xF2),
    "OUTLINE": (0x41, 0x3F, 0x54),
    "SHADOW": (0x87, 0x8F, 0xA5),
    "INNER": (0x9A, 0x9F, 0xB4),
}
NAME = {v: k for k, v in OURS.items()}


def label(px):
    px3 = px[:3]
    if px3 in NAME:
        return NAME[px3]
    return f"?{px3}"


def find_slot_origin(img, x0, y0, w, h):
    """在区域里找第一个内凹行（INNER 色），其上方一行是 HIGHLIGHT。"""
    px = img.load()
    for y in range(y0, y0 + h):
        for x in range(x0, x0 + w):
            if px[x, y][:3] == OURS["INNER"]:
                # 校验上方是 HIGHLIGHT 且下方是 SLOT
                if y > 0 and px[x, y - 1][:3] == OURS["HIGHLIGHT"]:
                    if y + 1 < img.height and px[x, y + 1][:3] == OURS["SLOT"]:
                        return x, y
    return None


def dump_region(img, x, y, cols, rows, title):
    px = img.load()
    print(f"\n{title}  origin=({x},{y})")
    for r in range(-2, rows + 2):
        row = []
        for c in range(-1, cols + 1):
            xx, yy = x + c, y + r
            if 0 <= xx < img.width and 0 <= yy < img.height:
                row.append(f"{label(px[xx, yy]):>9}")
            else:
                row.append(f"{'--':>9}")
        print(f"  y={y+r:>3} " + "".join(row))


def verify_slot_geometry(img, x, y, expect_step=True):
    """
    验证 07:236-241 的三行结构假设。

    expect_step: 是否期望「横向 x+18 处是下一个槽」。
                 drive.png 是 5x5 连排，成立；
                 me_chest.png 是单个格子（四周另有一圈高光框），不成立。
                 这个差异是**发现**不是缺陷：AE 对不同容器用了两种槽位样式。
    """
    px = img.load()
    ok = True

    # ① 高光行：x..x+18, 在 y-1
    hi = [px[x + i, y - 1][:3] for i in range(18)]
    hi_count = len([c for c in hi if c == OURS["HIGHLIGHT"]])
    # AE 有两种槽位样式，高光行宽度不同：
    #   - 连排（drive.png）：18px，第 18px 是下一个格的间隙，于是也涂成高光
    #   - 单格（me_chest.png）：17px，第 18px 已经是相邻的 PANEL 底色
    # 我们的 drawSlot 实现的是 18px 连排（与 drive.png 一致），所以这里接受 17 或 18。
    hi_ok = hi_count >= 17
    print(f"  [{'OK' if hi_ok else 'FAIL'}] 高光行 top-1, 宽17~18 : {hi_count}/18 像素是 F2F2F2"
          + ("（连排样式 18px）" if hi_count == 18 else "（单格样式 17px，第18px 已是面板底）"))
    ok &= hi_ok

    # ② 内凹行：x..x+16, 在 y
    inn = [px[x + i, y][:3] for i in range(16)]
    inn_ok = all(c == OURS["INNER"] for c in inn)
    print(f"  [{'OK' if inn_ok else 'FAIL'}] 内凹行 top,   宽16 : {len([c for c in inn if c == OURS['INNER']])}/16 像素是 9A9FB4")
    ok &= inn_ok

    # ③ 填充区：16 x 15, 从 y+1 起
    fill_all = True
    bad = []
    for r in range(15):
        for c in range(16):
            if px[x + c, y + 1 + r][:3] != OURS["SLOT"]:
                fill_all = False
                bad.append((c, r, label(px[x + c, y + 1 + r])))
    print(f"  [{'OK' if fill_all else 'FAIL'}] 填充区 16x15 @top+1      : {'全部 ADB0C4' if fill_all else f'{len(bad)} 个像素不符, 例 {bad[:3]}'}")
    ok &= fill_all

    if expect_step:
        # ④ 步进：下一个槽在 x+18
        if x + 18 + 16 < img.width:
            nxt = [px[x + 18 + i, y][:3] for i in range(16)]
            step_ok = all(c == OURS["INNER"] for c in nxt)
            print(f"  [{'OK' if step_ok else 'FAIL'}] 横向步进 18             : x+18 处首个像素 = {label(px[x+18, y])}")
            ok &= step_ok
    else:
        # 单格样式：验证四周高光框（这是 me_chest 的真实结构）
        # 左框在 x-1，右框在 x+16；上下框分别在高光行上方 / 填充区下方
        left_frame = px[x - 1, y][:3] == OURS["HIGHLIGHT"]
        right_frame = px[x + 16, y][:3] == OURS["HIGHLIGHT"]
        print(f"  [{'OK' if left_frame and right_frame else 'INFO'}] 单格样式：左右各有 1px 高光框 "
              f"(left={left_frame}, right={right_frame}) —— 与 drive.png 的连排样式不同")
        # 不把它算进 ok：这是 AE 的样式差异，不是我们的配方错误

    return ok


def main():
    results = []

    # --- drive.png: 07 号文档声称的验证对象 ---
    p = os.path.join(AE2, "drive.png")
    img = Image.open(p).convert("RGB")
    print(f"=== drive.png ({img.width}x{img.height}) ===")
    found = find_slot_origin(img, 0, 0, img.width, img.height)
    if found:
        x, y = found
        dump_region(img, x, y, 18, 17, "[drive.png 首个槽位]")
        results.append(("drive.png", verify_slot_geometry(img, x, y)))
    else:
        print("  未找到槽位特征（INNER 上方 HIGHLIGHT、下方 SLOT）")
        results.append(("drive.png", False))

    # --- me_chest.png: 我们参照的最小面板 ---
    p2 = os.path.join(AE2, "me_chest.png")
    if os.path.exists(p2):
        img2 = Image.open(p2).convert("RGB")
        print(f"\n=== me_chest.png ({img2.width}x{img2.height}) ===")
        f2 = find_slot_origin(img2, 0, 0, img2.width, img2.height)
        if f2:
            results.append(("me_chest.png", verify_slot_geometry(img2, f2[0], f2[1], expect_step=False)))
        else:
            print("  未找到槽位")
            results.append(("me_chest.png", False))

    # --- 唯一色数统计 ---
    print("\n=== 唯一色数（07 号文档的核心论断：只有 7 色）===")
    for fn in ["drive.png", "me_chest.png", "inscriber.png", "extra_panels.png"]:
        fp = os.path.join(AE2, fn)
        if not os.path.exists(fp):
            continue
        im = Image.open(fp).convert("RGB")
        cols = im.getcolors(maxcolors=100000)
        uniq = sorted(cols, key=lambda t: -t[0])
        print(f"  {fn:20s} {len(uniq)} 色: " + ", ".join(
            f"#{c[1][0]:02X}{c[1][1]:02X}{c[1][2]:02X}({c[0]})" for c in uniq[:9]))

    print("\n=== 汇总 ===")
    for name, ok in results:
        print(f"  {'PASS' if ok else 'FAIL'}  {name}")


if __name__ == "__main__":
    main()
