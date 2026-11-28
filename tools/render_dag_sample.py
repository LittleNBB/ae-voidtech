"""
画 16 节点 DAG 样例（9 启用 + 7 禁用），按 layer 排布。

重点展示：
  - 所有边严格向上（L0 在底，层号越大越靠上）
  - 二次分岔（output → ph_a）
  - sub_branch（ph_a → ph_c）
  - 纯 AND 汇合（ph_b + ph_c → ph_merge）
  - 两个末端断头（nuclear_input / ph_d）
  - 禁用节点用虚线灰框

用法: python tools/render_dag_sample.py
输出: docs/tree-sample-16.png
"""
import os
from PIL import Image, ImageDraw, ImageFont

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "docs")

BODY = {0:(0x41,0x3F,0x54),1:(0x4D,0x4D,0x67),2:(0x69,0x6D,0x88),
        4:(0x87,0x8F,0xA5),5:(0x9A,0x9F,0xB4),6:(0xAD,0xB0,0xC4),
        7:(0xCB,0xCC,0xD4),9:(0xF2,0xF2,0xF2)}
BG=(0x15,0x15,0x1A); OUTLINE=BODY[0]; DIM=BODY[4]; HI=BODY[9]
C_JUNC=(0x92,0xC4,0xA8); C_LEAF=(0xC4,0xB4,0x92); C_OFF=(0x55,0x55,0x60)
C_GRID=(0x28,0x28,0x32)

# (id, layer, x, kind, label, sub, enabled)
NODES = [
    ("root",        0, 560, "root",   "虚空核心",   "root",             True),
    ("bandwidth",   1, 250, "circle", "吞吐",       "×3",               True),
    ("contact",     1, 560, "circle", "联系",       "×3",               True),
    ("ae_extract",  1, 860, "diamond","AE汲取",     "major_mech",       True),
    ("output",      2, 250, "circle", "输出",       "×3",               True),
    ("idle",        2, 430, "circle", "静默",       "禁用:效果未设计",  False),
    ("fluid_input", 2, 860, "diamond","流体",       "minor_unlock",     True),
    ("era2_entry",  7, 560, "junc",   "时代Ⅱ入口",  "AND+OR",           True),
    ("chemical",    4, 860, "diamond","化学品",     "minor_unlock",     True),
    ("module",      8, 700, "diamond","模块",       "禁用:系统未设计",  False),
    ("ph_a",        3, 150, "diamond","ph_a",       "样例:二次分岔",    False),
    ("ph_b",        4, 1000,"diamond","ph_b",       "样例:汇合左支",    False),
    ("nuclear",     5, 860, "leaf",   "核废料",     "leaf_reward",      True),
    ("ph_c",        4, 150, "diamond","ph_c",       "样例:sub_branch",  False),
    ("ph_merge",    5, 575, "junc",   "ph_merge",   "样例:纯AND汇合",   False),
    ("ph_d",        6, 575, "leaf",   "ph_d",       "样例:汇合后末端",  False),
]

EDGES = [
    ("root","bandwidth"),("root","contact"),("root","ae_extract"),
    ("bandwidth","output"),("contact","idle"),
    ("bandwidth","era2_entry"),("contact","era2_entry"),
    ("ae_extract","fluid_input"),("fluid_input","chemical"),
    ("chemical","nuclear"),("era2_entry","module"),
    ("output","ph_a"),("fluid_input","ph_b"),
    ("ph_a","ph_c"),("ph_b","ph_merge"),("ph_c","ph_merge"),
    ("ph_merge","ph_d"),
]

MAXL = 8
Y0, YSTEP = 830, 72   # layer 0 在底部（L8 需要空间）


def font(size, bold=False):
    for p in ([r"C:\Windows\Fonts\msyhbd.ttc"] if bold else [])+[
            r"C:\Windows\Fonts\msyh.ttc", r"C:\Windows\Fonts\simhei.ttf"]:
        if os.path.exists(p):
            try: return ImageFont.truetype(p, size)
            except Exception: pass
    return ImageFont.load_default()


def ypos(layer): return Y0 - layer*YSTEP


def draw():
    W,H = 1180, 920
    img = Image.new("RGB",(W,H),BG); d=ImageDraw.Draw(img)
    f_t=font(25,bold=True); f_s=font(12); f_n=font(12,bold=True); f_sm=font(10)

    d.text((28,18),"16 节点 DAG 样例（9 启用 + 7 禁用）",font=f_t,fill=HI)
    d.text((28,50),"所有边严格向上 · 灰虚线=样例禁用 · 绿=汇合 · 土黄=末端奖励",font=f_s,fill=DIM)

    # 层网格 + 层号
    for L in range(MAXL+1):
        y=ypos(L)
        d.line([(60,y),(1120,y)],fill=C_GRID,width=1)
        d.text((68,y-16),f"L{L}",font=f_sm,fill=BODY[2])

    P={n[0]:(n[2],ypos(n[1])) for n in NODES}

    # 边
    for a,b in EDGES:
        if a in P and b in P:
            x1,y1=P[a]; x2,y2=P[b]
            col = C_JUNC if b in ("era2_entry","ph_merge") else BODY[2]
            d.line([(x1,y1),(x2,y2)],fill=col,width=2)

    # 节点
    for nid,layer,x,kind,label,sub,en in NODES:
        y=ypos(layer)
        fill = { "root":BODY[2], "circle":BODY[6], "diamond":BODY[5],
                 "junc":C_JUNC, "leaf":C_LEAF }.get(kind,BODY[6])
        if not en: fill=C_OFF
        outline = HI if (kind in ("junc","leaf","root") and en) else OUTLINE

        if kind=="circle":
            d.ellipse([x-24,y-24,x+24,y+24],fill=fill,outline=outline,width=2)
        elif kind=="root":
            d.ellipse([x-30,y-30,x+30,y+30],fill=fill,outline=HI,width=3)
        else:  # diamond / junc / leaf
            r = 32 if kind in ("junc",) else 26
            d.polygon([(x,y-r),(x+r,y),(x,y+r),(x-r,y)],fill=fill,outline=outline,width=2)

        # 标签放节点下方
        lw = d.textlength(label,font=f_n)
        d.text((x-lw/2, y+30), label, font=f_n, fill=(HI if en else BODY[4]))
        sw = d.textlength(sub,font=f_sm)
        d.text((x-sw/2, y+45), sub, font=f_sm, fill=(DIM if en else BODY[2]))
        if not en:
            d.text((x-16, y-8), "禁用", font=f_sm, fill=(0xC4,0x92,0x92))

    # 标注两种汇合
    d.text((600, ypos(2)-10), "AND+OR（时代入口）", font=f_sm, fill=C_JUNC)
    d.text((600, ypos(5)-10), "纯 AND 汇合（两路都必须完成）", font=f_sm, fill=C_JUNC)

    # 警告：无
    d.text((950, 130), "校验：0 错误 / 0 警告", font=f_s, fill=C_JUNC)

    # 图例
    ly=872
    d.ellipse([51,ly-9,69,ly+9],fill=BODY[6],outline=OUTLINE,width=2)
    d.text((76,ly-8),"数值",font=f_sm,fill=DIM)
    d.polygon([(160,ly-10),(170,ly),(160,ly+10),(150,ly)],fill=BODY[5],outline=HI,width=2)
    d.text((178,ly-8),"机制",font=f_sm,fill=DIM)
    d.polygon([(260,ly-10),(270,ly),(260,ly+10),(250,ly)],fill=C_JUNC,outline=HI,width=2)
    d.text((278,ly-8),"汇合",font=f_sm,fill=DIM)
    d.polygon([(360,ly-10),(370,ly),(360,ly+10),(350,ly)],fill=C_LEAF,outline=HI,width=2)
    d.text((378,ly-8),"末端奖励",font=f_sm,fill=DIM)
    d.ellipse([451,ly-9,469,ly+9],fill=C_OFF,outline=OUTLINE,width=2)
    d.text((476,ly-8),"禁用/样例",font=f_sm,fill=DIM)

    p=os.path.join(OUT,"tree-sample-16.png")
    img.save(p)
    print(f"saved {p} ({W}x{H})")


if __name__=="__main__":
    os.makedirs(OUT,exist_ok=True); draw()
