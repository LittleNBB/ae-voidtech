#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""生成《代码结构优化基线》所需的图表。

产物（都是可再生的，别手工编辑）：
  docs/images/structure/structure-baseline.png

数据来源写死在脚本里，每一格都能在
docs/project-compass/VOIDCORE_STRUCTURE_BASELINE.md 的表格里找到对应证据行。
重跑本脚本不会改变结论，只重画。

⚠ 图表里的包级依赖数字由 tools/analyze_package_graph.py 产出，
   两者必须一致。改数字请先跑那个脚本，再同步到这里。

用法：
  python tools/analyze_package_graph.py   # 先拿真数据
  python tools/render_structure_charts.py # 再出图
"""

from __future__ import annotations

import pathlib

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt
from matplotlib import font_manager

# ---------------------------------------------------------------- 中文字体
_CJK_CANDIDATES = [
    "Microsoft YaHei", "SimHei", "Noto Sans CJK SC", "Source Han Sans SC",
    "WenQuanYi Zen Hei", "PingFang SC",
]
_available = {f.name for f in font_manager.fontManager.ttflist}
for _cand in _CJK_CANDIDATES:
    if _cand in _available:
        plt.rcParams["font.sans-serif"] = [_cand, "DejaVu Sans"]
        break
else:
    print("[warn] 没找到中文字体，图中中文可能显示为方块")
plt.rcParams["axes.unicode_minus"] = False

OUT_DIR = pathlib.Path(__file__).resolve().parent.parent / "docs" / "images" / "structure"

# ---------------------------------------------------------------- 数据
# 逐步干预后仍处于循环依赖中的包数（tools/analyze_package_graph.py 实测）
INTERVENTIONS = [
    ("现状", 17),
    ("①根包变\n纯组合根", 15),
    ("②+registry\n惰性注册", 11),
    ("③+Payments\n抽接口", 11),
    ("④+net/client\n反边消除", 10),
    ("⑤+贪心切边\n(9 条)", 0),
]

# 各主包：LOC / 测试 LOC
PACKAGES = [
    ("upgrade",      14634, 11591),
    ("client",        2996,     0),
    ("blockentity",   2733,     0),
    ("modifier",      1761,  3098),
    ("logic",         1750,  1267),
    ("menu",          1107,   198),
    ("command",        732,     0),
    ("(root)",         521,     0),
    ("parts",          370,   184),
    ("registry",       336,     0),
    ("compat",         321,     0),
    ("event",          219,     0),
    ("block",          183,     0),
    ("item",            83,     0),
]

# 17 条「向上依赖」按**来源包**归类（数字来自 tools/analyze_package_graph.py
# + 模拟退火最优排序的实测结果；注释行已排除）
UPWARD_BY_SOURCE = {
    "root (VoidCore)": 6,
    "blockentity": 3,
    "modifier": 2,
    "upgrade.queue.craft": 2,
    "upgrade": 2,
    "logic": 1,
    "menu": 1,
    "upgrade.client": 1,
}


def draw_scc_panel(ax: plt.Axes) -> None:
    labels = [s[0] for s in INTERVENTIONS]
    counts = [s[1] for s in INTERVENTIONS]
    xs = range(len(INTERVENTIONS))

    colors = []
    for c in counts:
        if c == 0:
            colors.append("#27ae60")
        elif c >= 12:
            colors.append("#c0392b")
        elif c >= 5:
            colors.append("#e67e22")
        else:
            colors.append("#f1c40f")

    bars = ax.bar(xs, counts, width=0.6, color=colors, edgecolor="white", linewidth=1.4)
    for i, c in enumerate(counts):
        ax.text(i, c + 0.35, str(c), ha="center", va="bottom",
                fontsize=11, fontweight="bold")
    ax.set_xticks(list(xs))
    ax.set_xticklabels(labels, fontsize=8)
    ax.set_ylabel("仍处于循环依赖中的包数")
    ax.set_ylim(0, 19)
    ax.set_title("包级循环依赖随干预步骤收敛\n"
                 "共 20 个包；统计 import + 全限定名（已排除注释行）", fontsize=10.5)
    ax.grid(axis="y", alpha=0.25, linestyle=":")
    ax.set_axisbelow(True)
    ax.axhline(0, color="#555", linewidth=0.8)


def draw_package_panel(ax: plt.Axes) -> None:
    names = [p[0] for p in PACKAGES]
    main = [p[1] for p in PACKAGES]
    test = [p[2] for p in PACKAGES]

    ys = range(len(names))
    ax.barh(ys, main, color="#5b8def", label="主代码 LOC")
    ax.barh(ys, test, left=main, color="#a8d08d", label="测试 LOC")

    for y, (m, t) in enumerate(zip(main, test)):
        label = "零测试" if t == 0 else f"测试比 {t / m:.2f}"
        ax.text(m + t + 220, y, label, va="center", fontsize=8,
                color="#c0392b" if t == 0 else "#333333")

    ax.set_yticks(list(ys))
    ax.set_yticklabels(names, fontsize=9)
    ax.invert_yaxis()
    ax.set_xlabel("行数（非空行）")
    ax.set_title("各主包规模与测试覆盖\n"
                 "红色「零测试」= 该包主代码完全没有 JUnit 覆盖", fontsize=10.5)
    ax.grid(axis="x", alpha=0.25, linestyle=":")
    ax.set_axisbelow(True)
    ax.legend(fontsize=8, loc="lower right")


def draw_upward_panel(ax: plt.Axes) -> None:
    sources = list(UPWARD_BY_SOURCE)
    vals = [UPWARD_BY_SOURCE[t] for t in sources]
    order = sorted(range(len(sources)), key=lambda i: -vals[i])
    sources = [sources[i] for i in order]
    vals = [vals[i] for i in order]

    ys = range(len(sources))
    ax.barh(ys, vals, color="#8e44ad", height=0.62)
    for y, v in enumerate(vals):
        ax.text(v + 0.12, y, str(v), va="center", fontsize=9, fontweight="bold")
    ax.set_yticks(list(ys))
    ax.set_yticklabels(sources, fontsize=9)
    ax.invert_yaxis()
    ax.set_xlabel("该包造成的向上依赖边数")
    ax.set_xlim(0, max(vals) + 1.2)
    ax.set_title("17 条向上依赖按「来源包」分布\n"
                 "根包这 6 条是组合根正常形态，其余 11 条里 9 条要拆", fontsize=10.5)
    ax.grid(axis="x", alpha=0.25, linestyle=":")
    ax.set_axisbelow(True)


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)

    fig, axes = plt.subplots(1, 3, figsize=(19, 6.4),
                             gridspec_kw={"width_ratios": [1.15, 1.5, 0.95]})
    draw_scc_panel(axes[0])
    draw_package_panel(axes[1])
    draw_upward_panel(axes[2])
    fig.suptitle("void-core 代码结构优化基线（2026-12-02，git HEAD ec5d504）",
                 fontsize=14, fontweight="bold")
    fig.tight_layout(rect=(0, 0, 1, 0.94))

    target = OUT_DIR / "structure-baseline.png"
    fig.savefig(target, dpi=140, bbox_inches="tight")
    plt.close(fig)
    print(f"wrote {target}")


if __name__ == "__main__":
    main()
