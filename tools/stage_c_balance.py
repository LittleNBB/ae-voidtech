"""
C 阶段重跑：投资路径平衡（修正版）。

用户审查指出上一轮 C 阶段的三处问题：
  1. 实验设置不当（r0 太小、观察窗口太短），1.68× 不构成证据
  2. 只比最终发电量，没比「多快达到」和「累计产出」
  3. 只测了一种供料条件

本脚本固定统一参数，测三种供料场景，并加入累计能源与投资效率。

参数契约（与 docs/research/ENERGY_ECONOMY_RESULTS.md §8.5 一致）：
  R_up(Q) = r0 × (Q / Q_ref)^β
  Q_ref = 4 物品/tick   ← 固定，否则 r0 无意义
  β = 0.6
  α = 0.6
  V0×η = 303（50% 联系覆盖 200 AE/t 的候选假设）

用法: python tools/stage_c_balance.py
"""

import csv
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from simulate_energy_economy import (   # noqa: E402
    simulate_b, DECAY_TICKS, TICKS_PER_SECOND, MILESTONES,
)

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.path.join(ROOT, "tools", "data")

# --- 统一参数（本阶段全部场景共用）-------------------------------------------
ALPHA = 0.6
BETA = 0.6
Q_REF = 4.0
V0_TIMES_ETA = 303.0          # 候选假设，非定论
FUEL_MAP = {1: 0.30, 2: 0.50, 3: 0.75, 4: 0.95}

# --- 三种供料场景 -------------------------------------------------------------
# 档位选择依据：必须让不同路径的 q_actual 真的不同，否则场景没有区分度。
# 各路径的吞吐上限为 {1, 2, 4, 6, 8}，所以：
#   supply=2  低于/等于低吞吐路径 → 瓶颈在外部
#   supply=4  与中位路径相当 → 部分瓶颈在核心
#   supply=16 高于所有路径 → 瓶颈全在核心
# 早期版本用 {2, 8, 64}，但 8 与 64 对所有路径给出相同 q_actual（max 吞吐=8），
# 两组结果完全相同，属于无效场景，已修正。
SUPPLY_SCENARIOS = {
    "充足": 16,     # 高于所有路径的吞吐上限
    "适中": 4,      # 与中位路径相当
    "受限": 2,      # 低于多数路径
}

# --- 观察时间点（用户要求至少 30/60/90 分钟）--------------------------------
OBSERVE_MIN = [30, 60, 90]
MAX_TICKS = 90 * 60 * TICKS_PER_SECOND      # 108000

# --- 三条路径：相同总升级次数（6 次），不同分配 ------------------------------
# 吞吐每次 +? 级；这里用「吞吐等级 / 燃料档位」近似表达投资分配。
PATHS = {
    "吞吐优先 6/0": dict(q_throughput=8,  fuel_tier=1),
    "燃料优先 0/6": dict(q_throughput=1,  fuel_tier=3),
    "均衡 3/3":     dict(q_throughput=4,  fuel_tier=2),
    "均衡 4/2":     dict(q_throughput=6,  fuel_tier=2),
    "均衡 2/4":     dict(q_throughput=2,  fuel_tier=3),
}


def run_one(q_throughput, fuel_tier, q_supply):
    """跑一条路径，返回轨迹与汇总指标。"""
    rows = simulate_b(
        alpha=ALPHA, v0=V0_TIMES_ETA, eta=1.0, fuel_map=FUEL_MAP,
        fuel_tier=fuel_tier, q_supply=q_supply, q_throughput=q_throughput,
        r_up_kind="sublinear", q_ref=Q_REF, r0=1e-5,
        ticks=MAX_TICKS)

    # 累计能源（梯形近似足够：接触度变化远慢于 tick 频率）
    cumulative = 0.0
    for r in rows:
        cumulative += r["P_AE"]

    # 里程碑到达时间（秒）
    t_reach = {}
    for m in MILESTONES:
        thr = m / 100.0
        t = next((r["t"] for r in rows if r["contact"] >= thr), None)
        t_reach[m] = (t / TICKS_PER_SECOND) if t else None

    # 各观察点的快照
    snapshots = {}
    for mins in OBSERVE_MIN:
        idx = min(mins * 60 * TICKS_PER_SECOND, len(rows) - 1)
        snapshots[mins] = rows[idx]

    return dict(
        rows=rows,
        cumulative=cumulative,
        t_reach=t_reach,
        snapshots=snapshots,
        final=rows[-1],
        target=rows[0]["target_contact"],
    )


def main():
    print("=" * 96)
    print("C 阶段重跑：投资路径平衡")
    print("=" * 96)
    print(f"统一参数: α={ALPHA}  β={BETA}  Q_ref={Q_REF}物品/tick  "
          f"V0×η={V0_TIMES_ETA}  r0=1e-5")
    print(f"观察点: {OBSERVE_MIN} 分钟   最长模拟: 90 分钟")
    print("注: V0×η=303 依赖「50% 覆盖 200 AE/t」这个【候选假设】，非实测")
    print()

    all_records = []

    for scen_name, q_supply in SUPPLY_SCENARIOS.items():
        print("-" * 96)
        print(f"供料场景：{scen_name}（Q_supply = {q_supply} 物品/tick）")
        print("-" * 96)
        print(f"  {'路径':<14} {'目标':>6} {'30min':>9} {'60min':>9} {'90min':>9}"
              f" {'累计AE':>11} {'达50%':>10}")
        print(f"  {'':14} {'':6} {'(AE/t)':>9} {'(AE/t)':>9} {'(AE/t)':>9}"
              f" {'(kAE)':>11} {'(分钟)':>10}")

        scen_results = {}
        for name, cfg in PATHS.items():
            res = run_one(cfg["q_throughput"], cfg["fuel_tier"], q_supply)
            scen_results[name] = res

            p30 = res["snapshots"][30]["P_AE"]
            p60 = res["snapshots"][60]["P_AE"]
            p90 = res["snapshots"][90]["P_AE"]
            cum_k = res["cumulative"] / 1000.0
            t50 = res["t_reach"][50]
            t50m = f"{t50/60:.1f}" if t50 else "未达"

            print(f"  {name:<14} {res['target']*100:>5.0f}% {p30:>9.1f} {p60:>9.1f}"
                  f" {p90:>9.1f} {cum_k:>11.1f} {t50m:>10}")

            # 记录：以 90 分钟累计能源为分母算「投资效率」的分子部分
            all_records.append(dict(
                scenario=scen_name, q_supply=q_supply, path=name,
                q_throughput=cfg["q_throughput"], fuel_tier=cfg["fuel_tier"],
                target_contact=res["target"],
                P_30min=p30, P_60min=p60, P_90min=p90,
                cumulative_AE=res["cumulative"],
                t_reach_50min=(t50 / 60.0) if t50 else None,
                t_reach_25min=((res["t_reach"][25] / 60.0)
                               if res["t_reach"][25] else None),
                final_contact=res["final"]["contact"],
                final_P_AE=res["final"]["P_AE"],
            ))

        # 场景内对比
        cums = {k: v["cumulative"] for k, v in scen_results.items()}
        best, worst = max(cums, key=cums.get), min(cums, key=cums.get)
        ratio = cums[best] / max(cums[worst], 1e-9)
        print(f"\n  累计能源最优: {best} ({cums[best]/1000:.1f} kAE)")
        print(f"  累计能源最差: {worst} ({cums[worst]/1000:.1f} kAE)")
        print(f"  倍差: {ratio:.2f}×  " +
              ("⚠️ >3×，存在明显最优" if ratio > 3 else "✅ ≤3×，无压倒性最优"))
        print()

    # ---- 跨场景汇总：同一路径在三种供料下的表现 ------------------------------
    print("=" * 96)
    print("跨场景对比：同一路径在不同供料下的 90 分钟累计能源（kAE）")
    print("=" * 96)
    print(f"  {'路径':<14} " + " ".join(f"{s:>12}" for s in SUPPLY_SCENARIOS))
    for name in PATHS:
        vals = []
        for scen in SUPPLY_SCENARIOS:
            rec = next(r for r in all_records
                       if r["scenario"] == scen and r["path"] == name)
            vals.append(rec["cumulative_AE"] / 1000.0)
        print(f"  {name:<14} " + " ".join(f"{v:>12.1f}" for v in vals))

    print()
    print("解读要点：")
    print("  · 供料【受限】时，吞吐优先几乎无效（q_actual 被 supply 钉死）")
    print("  · 供料【充足】时，吞吐优先能更快到达燃料允许的上限")
    print("  · 均衡路径在三种供料下都应保持在前列，否则说明「均衡」是伪命题")

    # 保存
    os.makedirs(DATA_DIR, exist_ok=True)
    path = os.path.join(DATA_DIR, "stage_c_balance.csv")
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=list(all_records[0].keys()))
        w.writeheader()
        w.writerows(all_records)
    print(f"\n  saved {path}  ({len(all_records)} 行)")

    return True


if __name__ == "__main__":
    sys.exit(0 if main() else 1)
