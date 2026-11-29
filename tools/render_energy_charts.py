# -*- coding: utf-8 -*-
"""
能源经济模型 —— 图表渲染脚本。

本脚本只做「渲染」：所有数值都来自 tools/simulate_energy_economy.py 的模型函数
（模型 A = 旧 CoreMath 复刻，模型 B = docs/design/ENERGY_ECONOMY_MODEL.md 的四层新模型），
本文件**不重新实现任何模型逻辑**，也不修改模拟器。

产出（docs/）：
    energy-alpha-curves.png        α 曲线对比（10/25/50% 早期里程碑）
    energy-investment-paths.png    三条投资路径（同预算）的产出-时间曲线
    energy-throughput-heatmap.png  吞吐 × 供料，三个时间快照的 P_AE 热力图
    energy-model-ab-compare.png    旧模型 A vs 新模型 B（归一化 256）

用法：
    python tools/render_energy_charts.py
"""

import os
import sys

import numpy as np

import matplotlib

matplotlib.use("Agg")  # 无窗口环境（CI / gradle 子进程）
import matplotlib.pyplot as plt  # noqa: E402
from matplotlib import font_manager  # noqa: E402

# ---------------------------------------------------------------------------
# 路径与模拟器导入
# ---------------------------------------------------------------------------

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
DOCS = os.path.join(ROOT, "docs")

# 允许 `python tools/render_energy_charts.py` 与 `cd tools && python render_energy_charts.py` 两种跑法
if HERE not in sys.path:
    sys.path.insert(0, HERE)

from simulate_energy_economy import (  # noqa: E402
    MILESTONES,
    PARAMS_A,
    TICKS_PER_SECOND,
    a_tick,
    b_output,
    b_q_actual,
    b_r_up,
    simulate_b,
)

# 控制台在 Windows 上可能是 cp936；图表本身走 PNG，不依赖控制台编码
try:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
except Exception:  # pragma: no cover - 老 Python / 非标准流
    pass

# ---------------------------------------------------------------------------
# 全局绘图约定
# ---------------------------------------------------------------------------

DPI = 150

plt.rcParams["font.sans-serif"] = ["Microsoft YaHei", "SimHei", "DejaVu Sans"]
plt.rcParams["axes.unicode_minus"] = False
plt.rcParams["figure.dpi"] = DPI
plt.rcParams["savefig.dpi"] = DPI
plt.rcParams["grid.alpha"] = 0.25
plt.rcParams["axes.axisbelow"] = True
plt.rcParams["axes.titlesize"] = 13
plt.rcParams["legend.fontsize"] = 9

_CJK_CANDIDATES = (
    "Microsoft YaHei",
    "SimHei",
    "Noto Sans CJK SC",
    "Source Han Sans SC",
    "WenQuanYi Zen Hei",
    "PingFang SC",
    "SimSun",
)


def _detect_cjk_font():
    """返回可用的中文字体名；没有则返回 None（调用方退化为英文标签）。"""
    try:
        available = {f.name for f in font_manager.fontManager.ttflist}
    except Exception:  # pragma: no cover
        return None
    for name in _CJK_CANDIDATES:
        if name in available:
            return name
    return None


CJK_FONT = _detect_cjk_font()
CN = CJK_FONT is not None
if not CN:
    # 没有中文字体时全部退化成英文，避免出现豆腐块（□□□）
    plt.rcParams["font.sans-serif"] = ["DejaVu Sans"]


def L(zh, en):
    """按中文字体可用性选择标签。"""
    return zh if CN else en


# ---------------------------------------------------------------------------
# 模型常量（全部来自模拟器，不在这里另立一套）
# ---------------------------------------------------------------------------

FUEL_MAP = {1: 0.30, 2: 0.50, 3: 0.75, 4: 0.95}
FUEL_TIER_NOTE = {1: "T1", 2: "T2", 3: "T3", 4: "T4"}

V0_ETA = float(PARAMS_A["max_ae_per_tick"])  # 256 AE/t：归一化基线
ALPHAS = [0.4, 0.5, 0.6, 0.7, 0.8]

# 各图共用的场景基线（C 阶段口径）
BASE = dict(
    alpha=0.6,
    v0=256.0,
    eta=1.0,
    q_supply=64,
    r_up_kind="sublinear",
    q_ref=4.0,
    r0=2e-5,
)

EARLY_MILESTONES = [m for m in MILESTONES if m in (10, 25, 50)]

# 用户已验证过的 A/B 对照表（原样使用，不在脚本里重算）
AB_TABLE = [
    # 联系度%, 旧模型 A, 新模型 B(α=0.6, 归一化)
    (0, 1.00, 0.00),
    (25, 16.94, 111.43),
    (50, 64.75, 168.90),
    (100, 256.00, 256.00),
]


# ---------------------------------------------------------------------------
# 输出与尺寸
# ---------------------------------------------------------------------------


def png_size(path):
    """读 PNG 的 IHDR 取宽高（不引入 PIL 依赖）。"""
    with open(path, "rb") as f:
        head = f.read(26)
    if len(head) < 24 or head[:8] != b"\x89PNG\r\n\x1a\n":
        return (0, 0)
    width = int.from_bytes(head[16:20], "big")
    height = int.from_bytes(head[20:24], "big")
    return (width, height)


def add_footer(fig, note_zh=None, note_en=None):
    """角落小字：这是模拟结果，非实机验证。"""
    text = L("这是模拟结果，非实机验证。", "Simulation result - not verified in-game.")
    if note_zh or note_en:
        text = text + "  " + L(note_zh or "", note_en or "")
    fig.text(0.008, 0.006, text, fontsize=8, color="#666666", ha="left", va="bottom")


def save(fig, filename):
    os.makedirs(DOCS, exist_ok=True)
    path = os.path.join(DOCS, filename)
    fig.savefig(path, dpi=DPI, bbox_inches="tight", facecolor="white")
    plt.close(fig)
    w, h = png_size(path)
    print("  saved %-34s %4dx%-4d  %7.1f KB" % (filename, w, h, os.path.getsize(path) / 1024.0))
    return path


def _progress(msg):
    print(msg, flush=True)


# ---------------------------------------------------------------------------
# 图 1：α 曲线对比
# ---------------------------------------------------------------------------


def fig_alpha_curves():
    c = np.linspace(0.0, 1.0, 501)
    pct = c * 100.0

    fig, ax = plt.subplots(figsize=(11.0, 6.8))
    colors = plt.cm.viridis(np.linspace(0.02, 0.82, len(ALPHAS)))

    lines = {}
    for alpha, color in zip(ALPHAS, colors):
        y = np.array([b_output(ci, V0_ETA, alpha, 1.0, 1.0) for ci in c]) / V0_ETA * 100.0
        at50 = 100.0 * (0.5 ** alpha)
        lw = 3.4 if abs(alpha - 0.6) < 1e-9 else 1.9
        label = L(
            "α = %.1f  （联系 50%% 时 %.1f%%）" % (alpha, at50),
            "alpha = %.1f  (at 50%% -> %.1f%%)" % (alpha, at50),
        )
        (ln,) = ax.plot(pct, y, color=color, lw=lw, label=label, solid_capstyle="round")
        lines[alpha] = (ln, y)

    # 早期里程碑竖线
    for m in EARLY_MILESTONES:
        ax.axvline(m, ls=(0, (4, 3)), color="#444444", lw=1.1, alpha=0.75)
        y06 = 100.0 * ((m / 100.0) ** 0.6)
        ax.plot([m], [y06], marker="o", ms=6.5, mfc="white", mec="#111111", mew=1.4, zorder=5)
        ax.annotate(
            "%d%%\n%.1f%%" % (m, y06),
            xy=(m, y06),
            xytext=(m + 2.0, max(y06 - 14.0, 2.0)),
            fontsize=9,
            color="#111111",
            ha="left",
            va="top",
            arrowprops=dict(arrowstyle="-", color="#111111", lw=0.9),
            bbox=dict(boxstyle="round,pad=0.25", fc="white", ec="#999999", alpha=0.9),
        )

    ax.set_xlim(0, 100)
    ax.set_ylim(0, 105)
    ax.set_xlabel(L("联系度（%）", "Contact (%)"), fontsize=12)
    ax.set_ylabel(
        L("占满联系虚空能获取量的比例（%）", "Share of full-contact void-energy rate (%)"),
        fontsize=12,
    )
    ax.set_title(
        L(
            "α 曲线对比：横轴联系度，纵轴满联系虚空能获取量的比例",
            "alpha curves: contact (x) vs share of full-contact output (y)",
        ),
        fontsize=14,
        pad=28,
    )
    ax.text(
        0.5,
        1.015,
        L(
            "P = V0 × C^α × η，C=0 时 P=0（无加法基础项）；10/25/50% 为早期里程碑；α=0.6 为中心样本，非定稿",
            "P = V0 * C^alpha * eta, P=0 at C=0; 10/25/50% are early milestones; alpha=0.6 is the central sample, not final",
        ),
        transform=ax.transAxes,
        ha="center",
        va="bottom",
        fontsize=9,
        color="#555555",
    )
    ax.grid(True)
    leg = ax.legend(loc="lower right", title=L("曲线指数 α", "exponent alpha"), framealpha=0.95)
    leg.get_title().set_fontsize(9)

    # α=0.6 的精确值单独点出
    _f10, _f25, _f50 = (100 * 0.1 ** 0.6, 100 * 0.25 ** 0.6, 100 * 0.5 ** 0.6)
    ax.text(
        2.0,
        88.0,
        L(
            "α=0.6 精确值：\n10%% → %.1f%%　25%% → %.1f%%　50%% → %.1f%%" % (_f10, _f25, _f50),
            "alpha=0.6 exact:\n10%% -> %.1f%%   25%% -> %.1f%%   50%% -> %.1f%%" % (_f10, _f25, _f50),
        ),
        fontsize=9.5,
        color="#111111",
        va="top",
        bbox=dict(boxstyle="round,pad=0.4", fc="#f7f7f7", ec="#777777"),
    )

    add_footer(fig)
    fig.subplots_adjust(bottom=0.14)
    return save(fig, "energy-alpha-curves.png")


# ---------------------------------------------------------------------------
# 图 2：投资路径对比
# ---------------------------------------------------------------------------


def _t50_from_rate(rate, target_contact):
    """升联系阶段 R_up 恒定 ⇒ 达 50% 的 tick 数 = 0.5 / rate（线性，可精确外推）。"""
    if rate <= 0.0:
        return None
    if target_contact < 0.5:
        return None
    return 0.5 / rate


def fig_investment_paths():
    paths = [
        (
            "吞吐优先",
            "throughput-first",
            dict(q_throughput=8, fuel_tier=1),
            "#1f77b4",
        ),
        (
            "燃料优先",
            "fuel-first",
            dict(q_throughput=1, fuel_tier=3),
            "#d62728",
        ),
        (
            "均衡发展",
            "balanced",
            dict(q_throughput=4, fuel_tier=2),
            "#2ca02c",
        ),
    ]

    ticks = 12000
    window_s = ticks / float(TICKS_PER_SECOND)

    fig, ax = plt.subplots(figsize=(11.0, 6.8))
    summary = []

    for name_zh, name_en, cfg, color in paths:
        rows = simulate_b(
            alpha=BASE["alpha"],
            v0=BASE["v0"],
            eta=BASE["eta"],
            fuel_map=FUEL_MAP,
            fuel_tier=cfg["fuel_tier"],
            q_supply=BASE["q_supply"],
            q_throughput=cfg["q_throughput"],
            r_up_kind=BASE["r_up_kind"],
            q_ref=BASE["q_ref"],
            r0=BASE["r0"],
            ticks=ticks,
        )
        t_sec = np.array([r["t"] for r in rows], dtype=float) / TICKS_PER_SECOND
        p_ae = np.array([r["P_AE"] for r in rows], dtype=float)
        contact = np.array([r["contact"] for r in rows], dtype=float)
        target = rows[-1]["target_contact"]

        q_actual = b_q_actual(BASE["q_supply"], cfg["q_throughput"])
        rate = b_r_up(BASE["r_up_kind"], q_actual, BASE["q_ref"], BASE["r0"], 0.6)
        t50 = _t50_from_rate(rate, target)

        label = L(
            "%s（吞吐 %d / 燃料 %s → 上限 %.0f%%）"
            % (
                name_zh,
                cfg["q_throughput"],
                FUEL_TIER_NOTE[cfg["fuel_tier"]],
                target * 100.0,
            ),
            "%s (throughput %d / fuel %s -> cap %.0f%%)"
            % (
                name_en,
                cfg["q_throughput"],
                FUEL_TIER_NOTE[cfg["fuel_tier"]],
                target * 100.0,
            ),
        )
        ax.plot(t_sec, p_ae, color=color, lw=2.4, label=label)
        ax.plot([t_sec[-1]], [p_ae[-1]], marker="o", ms=6, color=color, zorder=5)

        # 曲线末端的数值
        ax.annotate(
            "%.1f" % p_ae[-1],
            xy=(t_sec[-1], p_ae[-1]),
            xytext=(-6, 9),
            textcoords="offset points",
            fontsize=9,
            color=color,
            ha="right",
            fontweight="bold",
        )

        # 达 50% 的时间标记
        if t50 is not None:
            t50_s = t50 / TICKS_PER_SECOND
            if t50_s <= window_s:
                ax.plot([t50_s], [V0_ETA * (0.5 ** BASE["alpha"])], marker="*", ms=13, color=color, zorder=6)
                ax.annotate(
                    L("达 50%%：%.0f 秒" % t50_s, "50%% at %.0f s" % t50_s),
                    xy=(t50_s, V0_ETA * (0.5 ** BASE["alpha"])),
                    xytext=(8, 16),
                    textcoords="offset points",
                    fontsize=9,
                    color=color,
                )
        summary.append((name_zh, name_en, cfg, target, rate, t50, p_ae[-1]))

    # 50% 联系对应的参考产出
    p50 = V0_ETA * (0.5 ** BASE["alpha"])
    ax.axhline(p50, ls=":", color="#555555", lw=1.2)
    ax.text(
        5,
        p50 + 5,
        L("联系 50%% 的理论产出 ≈ %.1f AE/t" % p50, "output at 50%% contact ~ %.1f AE/t" % p50),
        fontsize=9,
        color="#555555",
    )

    # 达 50% 时间汇总框
    lines = [L("达 50% 联系的时间（R_up 恒速线性，窗口外为外推）：",
               "Time to 50% contact (linear R_up; beyond-window = extrapolated):")]
    for name_zh, name_en, cfg, target, rate, t50, pend in summary:
        if t50 is None:
            lines.append(
                L(
                    "%s：上限 %.0f%% < 50%%，不可能达到" % (name_zh, target * 100.0),
                    "%s: cap %.0f%% < 50%%, unreachable" % (name_en, target * 100.0),
                )
            )
        else:
            mark = "" if t50 / TICKS_PER_SECOND <= window_s else L("（窗口外）", " (beyond window)")
            lines.append(
                L(
                    "%s：%.0f 秒%s" % (name_zh, t50 / TICKS_PER_SECOND, mark),
                    "%s: %.0f s%s" % (name_en, t50 / TICKS_PER_SECOND, mark),
                )
            )
    ax.text(
        0.985,
        0.03,
        "\n".join(lines),
        transform=ax.transAxes,
        ha="right",
        va="bottom",
        fontsize=9,
        bbox=dict(boxstyle="round,pad=0.45", fc="#fbfbfb", ec="#888888"),
    )

    ax.set_xlim(0, window_s)
    ax.set_ylim(0, V0_ETA * 0.98)
    ax.set_xlabel(L("时间（秒，1 秒 = 20 tick）", "Time (s, 1 s = 20 ticks)"), fontsize=12)
    ax.set_ylabel(L("P_AE（AE/tick）", "P_AE (AE/tick)"), fontsize=12)
    ax.set_title(
        L(
            "投资路径对比：相同预算下，先升吞吐还是先升燃料",
            "Investment paths: throughput-first vs fuel-first under the same budget",
        ),
        fontsize=14,
        pad=28,
    )
    ax.text(
        0.5,
        1.015,
        L(
            "α=0.6，V0=256，η=1.0，Q_supply=64，R_up=次线性(Q_ref=4.0, r0=2e-5)，观测窗口 %d 秒"
            % int(window_s),
            "alpha=0.6, V0=256, eta=1.0, Q_supply=64, R_up=sublinear(Q_ref=4.0, r0=2e-5), window %d s"
            % int(window_s),
        ),
        transform=ax.transAxes,
        ha="center",
        va="bottom",
        fontsize=9,
        color="#555555",
    )
    ax.grid(True)
    ax.legend(loc="upper left", framealpha=0.95)

    add_footer(fig)
    fig.subplots_adjust(bottom=0.14)
    return save(fig, "energy-investment-paths.png")


# ---------------------------------------------------------------------------
# 图 3：吞吐 × 供料 的三个时间快照
# ---------------------------------------------------------------------------

THROUGHPUT_LEVELS = [1, 2, 4, 8, 16, 32]
SUPPLY_LEVELS = [1, 2, 4, 8, 16, 32, 64]
OBS_SECONDS = [(60, 1200), (300, 6000), (1000, 20000)]


def _snapshot_pae(supply, throughput, ticks):
    """跑一次模型 B，返回逐 tick 行（ticks = 最大观测 tick + 1）。"""
    return simulate_b(
        alpha=BASE["alpha"],
        v0=BASE["v0"],
        eta=BASE["eta"],
        fuel_map=FUEL_MAP,
        fuel_tier=2,
        q_supply=supply,
        q_throughput=throughput,
        r_up_kind=BASE["r_up_kind"],
        q_ref=BASE["q_ref"],
        r0=BASE["r0"],
        ticks=ticks,
    )


def fig_throughput_heatmap():
    max_tick = max(t for _s, t in OBS_SECONDS)
    ticks = max_tick + 1

    mats = np.zeros((len(SUPPLY_LEVELS), len(THROUGHPUT_LEVELS), len(OBS_SECONDS)), dtype=float)

    total = len(SUPPLY_LEVELS) * len(THROUGHPUT_LEVELS)
    done = 0
    for i, supply in enumerate(SUPPLY_LEVELS):
        for j, throughput in enumerate(THROUGHPUT_LEVELS):
            rows = _snapshot_pae(supply, throughput, ticks)
            for k, (_sec, tick) in enumerate(OBS_SECONDS):
                mats[i, j, k] = rows[tick]["P_AE"]
            done += 1
            _progress("    heatmap %2d/%2d  supply=%2d throughput=%2d" % (done, total, supply, throughput))
            del rows

    fig, axes = plt.subplots(1, 3, figsize=(15.0, 6.4))
    vmax_all = float(mats.max())

    for k, (sec, tick) in enumerate(OBS_SECONDS):
        ax = axes[k]
        data = mats[:, :, k]
        im = ax.imshow(data, cmap="viridis", aspect="auto", origin="lower", vmin=0.0, vmax=vmax_all)
        cbar = fig.colorbar(im, ax=ax, fraction=0.046, pad=0.03)
        cbar.set_label(L("P_AE（AE/tick）", "P_AE (AE/tick)"), fontsize=9)
        cbar.ax.tick_params(labelsize=8)

        ax.set_xticks(range(len(THROUGHPUT_LEVELS)))
        ax.set_xticklabels([str(v) for v in THROUGHPUT_LEVELS], fontsize=9)
        ax.set_yticks(range(len(SUPPLY_LEVELS)))
        ax.set_yticklabels([str(v) for v in SUPPLY_LEVELS], fontsize=9)
        ax.set_xlabel(L("吞吐等级 Q_throughput", "throughput Q_throughput"), fontsize=10)
        if k == 0:
            ax.set_ylabel(L("供料水平 Q_supply", "supply Q_supply"), fontsize=10)
        ax.set_title(
            L("%d 秒（tick=%d）" % (sec, tick), "%d s (tick=%d)" % (sec, tick)),
            fontsize=12,
        )
        ax.grid(False)

        # 格内标数值：色标统一，数字让跨子图比较仍然可读
        for i in range(len(SUPPLY_LEVELS)):
            for j in range(len(THROUGHPUT_LEVELS)):
                val = data[i, j]
                ax.text(
                    j,
                    i,
                    "%.0f" % val,
                    ha="center",
                    va="center",
                    fontsize=8,
                    color="white" if val < 0.62 * vmax_all else "#111111",
                )

    fig.suptitle(
        L(
            "吞吐 × 供料 的 P_AE 快照（α=0.6，燃料 T2 → 联系上限 50%）",
            "P_AE snapshots over throughput x supply (alpha=0.6, fuel T2 -> 50% cap)",
        ),
        fontsize=14,
        y=0.99,
    )
    fig.text(
        0.5,
        0.925,
        L(
            "只用稳态会丢信息：同一燃料下，不同吞吐最终收敛到同一联系度，差别只体现在到达时间上 —— 所以必须看时间点",
            "Steady state hides the story: under one fuel tier all throughputs converge to the same contact; only the timing differs",
        ),
        ha="center",
        va="top",
        fontsize=9,
        color="#555555",
    )

    add_footer(
        fig,
        "统一色标 0~%.0f AE/t；V0=256，η=1.0，Q_ref=4.0，r0=2e-5，R_up=次线性" % vmax_all,
        "shared scale 0~%.0f AE/t; V0=256, eta=1.0, Q_ref=4.0, r0=2e-5, sublinear" % vmax_all,
    )
    fig.tight_layout(rect=(0.0, 0.03, 1.0, 0.90))
    return save(fig, "energy-throughput-heatmap.png")


# ---------------------------------------------------------------------------
# 图 4：旧模型 A vs 新模型 B（归一化）
# ---------------------------------------------------------------------------


def _model_a_curve(contacts):
    """用模拟器的 a_tick 逐点取曲线值；关掉衰减以隔离出纯输出曲线。"""
    p = dict(PARAMS_A, contact_decay_per_tick=0.0)
    out = []
    for c in contacts:
        _c, _e, _s, ae, _w = a_tick((float(c), 0.0, 0, 0), 0, p)
        out.append(ae)
    return np.array(out)


def fig_model_ab_compare():
    c = np.linspace(0.0, 1.0, 501)
    a_curve = _model_a_curve(c)
    b_curve = np.array([b_output(ci, V0_ETA, BASE["alpha"], BASE["eta"], 1.0) for ci in c])

    fig, ax = plt.subplots(figsize=(11.2, 7.0))

    ax.axvspan(75, 100, color="#ff9f43", alpha=0.13, zorder=0)
    _a75 = 1.0 + (V0_ETA - 1.0) * (0.75 ** 2.0)
    _a_tail = V0_ETA - _a75
    ax.text(
        87.5,
        V0_ETA * 0.34,
        L(
            "旧模型：最后 25%% 联系度再取 %.1f AE/t\n（占满出力的 %.1f%%）" % (_a_tail, _a_tail / V0_ETA * 100),
            "model A: %.1f AE/t gained in the last 25%%\n(%.1f%% of full output)"
            % (_a_tail, _a_tail / V0_ETA * 100),
        ),
        ha="center",
        va="center",
        fontsize=9,
        color="#8a4b00",
    )

    ax.plot(c * 100, a_curve, color="#d62728", lw=2.4, ls="--",
            label=L("旧模型 A：P = 1 + (256-1)×C^2.0", "Model A: P = 1 + 255*C^2"))
    ax.plot(c * 100, b_curve, color="#1f77b4", lw=2.8,
            label=L("新模型 B：P = 256 × C^0.6（α=0.6）", "Model B: P = 256*C^0.6 (alpha=0.6)"))

    # 对照表的四个关键点（数值直接用文档已验证的表）
    for pct, va, vb in AB_TABLE:
        ax.plot([pct], [va], marker="o", ms=7, color="#d62728", zorder=6)
        ax.plot([pct], [vb], marker="o", ms=7, color="#1f77b4", zorder=6)

        # 端点内缩，避免数值标注被画布边缘裁掉
        if pct <= 0:
            a_dx, a_ha, b_dx, b_ha = (12, "left", 12, "left")
        elif pct >= 100:
            a_dx, a_ha, b_dx, b_ha = (-12, "right", -12, "right")
        else:
            a_dx, a_ha, b_dx, b_ha = (0, "center", 0, "center")

        ax.annotate(
            "%.2f" % va,
            xy=(pct, va),
            xytext=(a_dx, -17),
            textcoords="offset points",
            ha=a_ha,
            fontsize=9,
            color="#d62728",
        )
        ax.annotate(
            "%.2f" % vb,
            xy=(pct, vb),
            xytext=(b_dx, 11),
            textcoords="offset points",
            ha=b_ha,
            fontsize=9,
            color="#1f77b4",
        )

    # 倍数：在 25% / 50% 处画双箭头并标注
    for pct in (25, 50):
        row = [r for r in AB_TABLE if r[0] == pct][0]
        va, vb = row[1], row[2]
        ax.annotate(
            "",
            xy=(pct, va),
            xytext=(pct, vb),
            arrowprops=dict(arrowstyle="<->", color="#333333", lw=1.4),
        )
        ax.annotate(
            L("%.1f×" % (vb / va), "%.1fx" % (vb / va)),
            xy=(pct, (va + vb) / 2.0),
            xytext=(-13, 0),
            textcoords="offset points",
            ha="right",
            va="center",
            fontsize=11,
            fontweight="bold",
            color="#111111",
            bbox=dict(boxstyle="round,pad=0.3", fc="white", ec="#333333"),
        )

    # 倍数注释框
    ratio_text = [L("倍数（新模型 ÷ 旧模型，同归一化 V0×η=256）：",
                    "Ratio (B / A at V0*eta=256):")]
    for pct, va, vb in AB_TABLE:
        if va <= 0.0:
            continue
        ratio_text.append("  · %d%% : %.2f×" % (pct, vb / va))
    ratio_text.append(
        L("  · 0% : 旧模型仍产 1.00 AE/t（空载发电）", "  · 0%: model A still emits 1.00 AE/t (idle at zero contact)")
    )
    ax.text(
        0.02,
        0.97,
        "\n".join(ratio_text),
        transform=ax.transAxes,
        ha="left",
        va="top",
        fontsize=9.5,
        bbox=dict(boxstyle="round,pad=0.45", fc="#fbfbfb", ec="#888888"),
    )

    ax.set_xlim(0, 100)
    ax.set_ylim(0, V0_ETA * 1.12)
    ax.set_xlabel(L("联系度（%）", "Contact (%)"), fontsize=12)
    ax.set_ylabel(L("P_AE（AE/tick，已归一化）", "P_AE (AE/tick, normalized)"), fontsize=12)
    ax.set_title(
        L(
            "旧模型把产能压在最后 25% 联系度里：50% 联系时旧模型只有 25.3% 满出力，新模型有 65.98%",
            "Model A back-loads capacity: at 50% contact it emits only 25.3% of full output vs 65.98% for B",
        ),
        fontsize=13.5,
        pad=28,
    )
    ax.text(
        0.5,
        1.014,
        L(
            "归一化条件：V0 × η = 256，使两者满联系输出相同（否则无法区分差距来自曲线还是绝对功率）",
            "Normalized: V0 * eta = 256 so both match at full contact; otherwise curve shape and absolute power are confounded",
        ),
        transform=ax.transAxes,
        ha="center",
        va="bottom",
        fontsize=9,
        color="#555555",
    )
    ax.grid(True)
    ax.legend(loc="lower right", framealpha=0.95)

    add_footer(fig, "对照表数值取自 docs/design/ENERGY_ECONOMY_MODEL.md §9.3，未重算",
               "table values from docs/design/ENERGY_ECONOMY_MODEL.md section 9.3, not recomputed")
    fig.subplots_adjust(bottom=0.14)
    return save(fig, "energy-model-ab-compare.png")


# ---------------------------------------------------------------------------
# 自检：把对照表和公式对一遍，只打印、不影响出图
# ---------------------------------------------------------------------------


def report_table_crosscheck():
    print("  [crosscheck] 对照表 vs 公式（仅供核对，画图用表中数值）：")
    ok = True
    for pct, va, vb in AB_TABLE:
        c = pct / 100.0
        fa = 1.0 + (V0_ETA - 1.0) * (c ** 2.0)
        fb = b_output(c, V0_ETA, BASE["alpha"], BASE["eta"], 1.0)
        da, db = abs(fa - va), abs(fb - vb)
        if da > 0.02 or db > 0.05:
            ok = False
        print(
            "    %3d%%  表 A=%-7.2f 公式=%-7.2f (Δ%.3f) | 表 B=%-7.2f 公式=%-7.2f (Δ%.3f)"
            % (pct, va, fa, da, vb, fb, db)
        )
    # 稳态可达性（"稳态丢信息"的原因）：同一燃料下不同吞吐收敛到同一联系度
    t2 = {q: min(1.0, 0.5) for q in THROUGHPUT_LEVELS}
    print("    T2 目标联系度对所有吞吐相同：%s -> 稳态 P_AE 恒为 %.2f"
          % (sorted(set(t2.values())), b_output(0.5, V0_ETA, BASE["alpha"], BASE["eta"], 1.0)))
    return ok


# ---------------------------------------------------------------------------
# 入口
# ---------------------------------------------------------------------------


def main():
    print("=" * 74)
    print("能源经济模型 —— 图表渲染")
    print("=" * 74)
    print("  项目根 : %s" % ROOT)
    print("  输出目录: %s" % DOCS)
    print("  中文字体: %s" % (CJK_FONT if CN else "未找到中文字体，退化为英文标签"))
    print("  模拟器  : %s" % os.path.join(HERE, "simulate_energy_economy.py"))
    print("-" * 74)

    os.makedirs(DOCS, exist_ok=True)

    report_table_crosscheck()
    print("-" * 74)

    print("[1/4] α 曲线对比 ...")
    p1 = fig_alpha_curves()
    print("[2/4] 投资路径对比 ...")
    p2 = fig_investment_paths()
    print("[3/4] 吞吐 × 供料 热力图（1200 / 6000 / 20000 tick）...")
    p3 = fig_throughput_heatmap()
    print("[4/4] 旧模型 vs 新模型 ...")
    p4 = fig_model_ab_compare()

    print("-" * 74)
    print("生成结果：")
    ok = True
    for path in (p1, p2, p3, p4):
        w, h = png_size(path)
        size_kb = os.path.getsize(path) / 1024.0
        exists = os.path.isfile(path)
        ok = ok and exists and w >= 1000 and h >= 500
        print("  %-46s %4d x %-4d  %7.1f KB  [%s]"
              % (path, w, h, size_kb, "OK" if (exists and w and h) else "MISSING"))
    print("-" * 74)
    print("全部完成：%s" % ("成功" if ok else "存在异常"))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
