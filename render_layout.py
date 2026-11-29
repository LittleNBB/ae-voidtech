# 用真实 Java 布局算法（TreeLayout）的输出渲染预览图。
#
# 输入必须由 LayoutDumpTest 生成：
#   gradlew test --tests "*LayoutDump*" -Dvoidcore.dumpLayout=true [-Dvoidcore.dumpEra=1]
#
# 本脚本**只负责画**：所有坐标、包围盒、适配缩放全部读 layout_dump.json，
# 不在这里做任何几何推算 —— 否则预览图会和游戏里漂移。
#
# ⚠ 画布比例必须贴合真实 GUI 视口 412x272（1.51:1）。
#   之前用 1600x1100（1.45:1）看着接近，但那是巧合；
#   真实视口小得多，缩放后的实际可读面积完全不同。
import json, math, sys
from PIL import Image, ImageDraw, ImageFont

PATH = sys.argv[1] if len(sys.argv) > 1 else "layout_dump.json"
OUT = sys.argv[2] if len(sys.argv) > 2 else "tree_preview.png"

D = json.load(open(PATH, encoding="utf-8"))
NODES = D["nodes"]
BY = {n["id"]: n for n in NODES}
B = D["bounds"]
VW = D.get("viewport", {}).get("w", 412)
VH = D.get("viewport", {}).get("h", 272)

# 按真实视口比例放大绘制（像素级放大，不改变任何布局语义）
SCALE = 3
W, H = VW * SCALE, VH * SCALE
MARGIN = 12 * SCALE

treeW = B["maxX"] - B["minX"]
treeH = B["maxY"] - B["minY"]
# 与 TreeLayout.fitZoom 完全同构
availW, availH = max(1, VW - 24), max(1, VH - 24)
z = min(availW / treeW if treeW > 0 else 2.0, availH / treeH if treeH > 0 else 2.0)
z = max(0.12, min(2.0, z))
Z = z * SCALE   # 画布像素 / 世界单位

cx = (B["minX"] + B["maxX"]) / 2.0
cy = (B["minY"] + B["maxY"]) / 2.0
def sx(wx): return W / 2.0 + (wx - cx) * Z
# ⚠ 必须与 UpgradeTreeScreen.toScreenY 完全一致：
#   screenY = viewCenterY + panY + worldY*zoom，panY = -worldCenterY*zoom
#           = viewCenterY + (worldY - worldCenterY)*zoom
# 其中 worldY = -layer*44（层号越大越靠上），所以**没有**取负号。
# 之前写成 H/2 - (...)，把画面上下颠倒了 —— 预览图必须按真实变换画，
# 否则我看着「对」而游戏里是倒的。
def sy(wy): return H / 2.0 + (wy - cy) * Z

img = Image.new("RGB", (W, H), (22, 24, 31))
d = ImageDraw.Draw(img)

def font(sz, bold=False):
    for p in [r"C:\Windows\Fonts\msyhbd.ttc" if bold else r"C:\Windows\Fonts\msyh.ttc",
              r"C:\Windows\Fonts\simhei.ttf"]:
        try: return ImageFont.truetype(p, sz)
        except Exception: pass
    return ImageFont.load_default()

F_T = font(13 * SCALE, True)
F_S = font(6 * SCALE)
F_XS = font(5 * SCALE)

COL = {
    "voidcore:throughput.batch_bonus":        (255, 138, 76),
    "voidcore:throughput.batch_ratio":        (255, 196, 90),
    "voidcore:throughput.interval_remaining": (120, 220, 200),
    "voidcore:contact.cap_bonus":             (120, 210, 140),
    "voidcore:output.contact_bonus":          (140, 190, 255),
    "voidcore:output.multiplier_bonus":       (200, 150, 255),
    "voidcore:output.max_void_energy":        (255, 120, 170),
    "voidcore:output.efficiency":             (150, 240, 130),
    "voidcore:output.base_ae":                (200, 200, 120),
}
MECH = (240, 240, 250)

def color_of(n):
    if not n["factor"]:
        return MECH if n["system"] else (200, 200, 200)
    return COL.get(n["factor"], (170, 170, 170))

# ---- 边 + 交叉统计 ---------------------------------------------------------
edges, hidden_long = [], 0
for n in NODES:
    for p in n["prereqs"]:
        if p not in BY: continue
        if n["layer"] - BY[p]["layer"] != 1:
            hidden_long += 1
            continue
        edges.append((p, n["id"]))

def seg_cross(a, b, c, e):
    """两条线段是否真相交（共享端点不算）。"""
    if len({a, b, c, e}) < 4: return False
    def o(p, q, r):
        v = (q[0]-p[0])*(r[1]-p[1]) - (q[1]-p[1])*(r[0]-p[0])
        return 0 if abs(v) < 1e-9 else (1 if v > 0 else -1)
    p1, p2 = (BY[a]["x"], BY[a]["y"]), (BY[b]["x"], BY[b]["y"])
    p3, p4 = (BY[c]["x"], BY[c]["y"]), (BY[e]["x"], BY[e]["y"])
    o1, o2, o3, o4 = o(p1,p2,p3), o(p1,p2,p4), o(p3,p4,p1), o(p3,p4,p2)
    return o1 != o2 and o3 != o4 and o1 != 0 and o2 != 0 and o3 != 0 and o4 != 0

crossings = 0
for i in range(len(edges)):
    for j in range(i + 1, len(edges)):
        if seg_cross(*edges[i], *edges[j]): crossings += 1

for a, b in edges:
    d.line([(sx(BY[a]["x"]), sy(BY[a]["y"])), (sx(BY[b]["x"]), sy(BY[b]["y"]))],
           fill=(66, 74, 92), width=max(1, SCALE // 2))

# ---- 节点 ------------------------------------------------------------------
for n in NODES:
    x, y = sx(n["x"]), sy(n["y"])
    r = max(2.0, 9 * Z)
    if n["system"]:
        r = max(3.0, 13 * Z)     # RULE/SYSTEM 半径更大（§8.1：重要突破用尺寸区分）
    c = color_of(n)
    d.ellipse([x - r, y - r, x + r, y + r], fill=c, outline=(16, 18, 24), width=max(1, SCALE // 3))
    if n["system"]:
        d.ellipse([x - r * 0.45, y - r * 0.45, x + r * 0.45, y + r * 0.45],
                  fill=(22, 24, 31), outline=None)

# ---- 层分隔线（奇数层淡色，便于数层）---------------------------------------
layers = sorted({n["layer"] for n in NODES})
for L in layers:
    yy = sy(-L * 44.0)
    if 0 <= yy < H:
        d.line([(4, yy), (W - 4, yy)], fill=(38, 41, 52), width=1)
        d.text((6, yy - 5 * SCALE), "L%d" % L, font=F_XS, fill=(96, 104, 124))

# ---- 时代分界 --------------------------------------------------------------
e2 = [n for n in NODES if n["era"] == 2]
if e2:
    minl = min(n["layer"] for n in e2)
    yy = sy(-minl * 44.0)
    if 0 <= yy < H:
        d.line([(4, yy), (W - 4, yy)], fill=(96, 118, 160), width=SCALE // 2 + 1)
        d.text((8, yy - 6 * SCALE), "—— 时代Ⅱ 入口 ——", font=F_XS, fill=(150, 180, 230))

# ---- 标题 / 数据 -----------------------------------------------------------
num = sum(1 for n in NODES if n["factor"])
mech = sum(1 for n in NODES if n["system"])
fac_per_layer = []
for L in layers:
    ns = [n for n in NODES if n["layer"] == L]
    facs = {e["factor"].split(".")[-1] for n in ns for e in (n.get("factors") or [])}
    fac_per_layer.append(len(facs))
d.text((8, 4), "升级树布局预览（真实 TreeLayout 输出）", font=F_T, fill=(240, 242, 250))
d.text((8, 4 + 15 * SCALE),
       "节点 %d ｜ 数值 %d ｜ 机制 %d ｜ 层数 %d ｜ 包围盒 %.0f×%.0f (%.2f:1) ｜ 适配缩放 %.2fx ｜ "
       "视口占用 %.0f%%×%.0f%% ｜ 相邻层边 %d ｜ 隐藏长边 %d ｜ 交叉 %d"
       % (len(NODES), num, mech, len(layers), treeW, treeH, treeW / treeH, z,
          100 * treeW * z / VW, 100 * treeH * z / VH, len(edges), hidden_long, crossings),
       font=F_S, fill=(178, 184, 200))

img.save(OUT)
print("saved %s  %dx%d" % (OUT, W, H))
print("nodes=%d layers=%d bbox=%.0fx%.0f ratio=%.2f:1 zoom=%.3f fill=%.0f%%x%.0f%% "
      "adjEdges=%d hiddenLong=%d crossings=%d"
      % (len(NODES), len(layers), treeW, treeH, treeW / treeH, z,
         100 * treeW * z / VW, 100 * treeH * z / VH, len(edges), hidden_long, crossings))
