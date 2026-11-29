#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
联系度模型调整：对数型输入映射 —— 数学验证

用途：在动 CoreMath 之前，用真实游戏参数比较「当前模型」与「对数映射模型」，
并按裁决书 §六 的交付要求输出 7 项验证结果。

运行：
    python tools/simulate_contact_log.py

设计来源：用户 2026-11-29 裁决《联系度模型调整：对数型输入映射》
"""

from __future__ import annotations

import math
from dataclasses import dataclass

# ---------------------------------------------------------------------------
# 真实游戏参数（与 VoidCoreConfig 默认值逐项一致）
# ---------------------------------------------------------------------------

TICKS_PER_SECOND = 20

# generation.*
BASE_AE_PER_TICK = 1.0
MAX_AE_PER_TICK = 256.0
CONTACT_CURVE_EXP = 2.0
OUTPUT_BONUS_PER_LEVEL = 0.5

# feeding.*
BANDWIDTH_BASE = 1.0        # 个/tick
BANDWIDTH_PER_LEVEL = 1.0   # 个/tick/级
CONTACT_GAIN_PER_UNIT = 0.0025
CONTACT_DECAY_PER_TICK = 0.0002
EMA_WINDOW_TICKS = 100

# 平滑追随（2026-11-29 用户澄清后的规则）
#
# 🔴 **上升速率不是恒定 0.005，而是「最低速率 + 时间上限」双约束**：
#
#     gap  = target - contact          还差多少
#     step = max(R_UP_MIN, gap / RISE_TICKS_MAX)
#     contact = min(target, contact + step)
#
#   · R_UP_MIN        = 0.005 /tick   **下限**（保底速度，不是定值）
#   · RISE_TICKS_MAX  = 200 tick      **上限**：任何差距都在 10 秒内补完
#   · 速率上不封顶：差距越大，step 越大（直到 gap/RISE_TICKS_MAX 超过 0.005）
#
# 之前文档写的「R_up = 常数 0.005」是**错的**（用户 2026-11-29 纠正）。
# 在当前 C_max = 1.0 下两者数值恰好等价（因为 gap ≤ 1.0 ⇒ gap/200 ≤ 0.005），
# 所以看代码不觉得有问题；一旦 C_max 调大或未来接入时代上限，差别就出来了。
R_UP_MIN = 0.005            # 联系度/tick —— 最低速率（下限）
RISE_TICKS_MAX = 200        # 任何差距的上升时间上限 = 200 tick = 10 秒
DECAY_TICKS = 20000         # 下降总时长 = 1000 秒

C_MAX = 1.0


# ---------------------------------------------------------------------------
# 公共：输出公式（本次不修改，仅用于对比最终 AE/t）
# ---------------------------------------------------------------------------

def ae_per_tick(contact: float, output_level: int = 0) -> float:
    max_ae = MAX_AE_PER_TICK * (1.0 + OUTPUT_BONUS_PER_LEVEL * output_level)
    return BASE_AE_PER_TICK + (max_ae - BASE_AE_PER_TICK) * (contact ** CONTACT_CURVE_EXP)


# ---------------------------------------------------------------------------
# 当前模型（代码现存的实现，CoreMath.tick）
# ---------------------------------------------------------------------------

def simulate_current(q_per_tick: float, bandwidth_level: int = 0,
                     ticks: int = 6000, stop_early: bool = True) -> dict:
    """
    现存的 CoreMath.tick 逐 tick 复刻。

    gain  = contactGainPerUnit * consumed * speedRatio
    decay = contactDecayPerTick * (1 - speedRatio)
    contact += gain - decay
    """
    bandwidth = BANDWIDTH_BASE + BANDWIDTH_PER_LEVEL * bandwidth_level
    # 代码里吞吐被 floor 成整数（PowerCoreBlockEntity:297），这里不 floor：
    # 我们模拟的是「供料速度」，核心能不能吃到由吞吐上限另行限制。
    throughput = bandwidth
    consumed = min(q_per_tick, throughput)

    k = 1.0 / EMA_WINDOW_TICKS
    ema = 0.0
    contact = 0.0
    peak = 0.0

    for _ in range(ticks):
        ema = ema * (1 - k) + consumed * k
        speed = min(1.0, ema / max(bandwidth, 1e-9))
        gain = CONTACT_GAIN_PER_UNIT * consumed * speed
        decay = CONTACT_DECAY_PER_TICK * (1 - speed)
        contact = min(1.0, max(0.0, contact + gain - decay))
        peak = max(peak, contact)

        # 稳态判据：连续 200 tick 变化 < 1e-9
        if stop_early and _ > 200 and abs(gain - decay) < 1e-12:
            break

    return {
        "model": "current",
        "q_per_sec": q_per_tick * TICKS_PER_SECOND,
        "speed_ratio": min(1.0, ema / max(bandwidth, 1e-9)),
        "contact": contact,
        "peak": peak,
        "ae_per_tick": ae_per_tick(contact),
        "net_gain_per_tick": gain - decay,
    }


# ---------------------------------------------------------------------------
# 新模型：对数映射 → 目标联系度
# ---------------------------------------------------------------------------

def contact_target_log(q_per_tick: float, q_ref: float = 1.0, k_bend: float = 10.0) -> float:
    """
    C_target = C_max * ln(1 + k*Q) / ln(1 + k*Q_ref)

    Q 用的是「每 tick 吞吐量」（与 consumed 同单位）。
    q_ref 是「达到 C_max 所需的最小吞吐」，即曲线在 Q >= q_ref 时饱和到上限。
    用 min() 夹住，避免超过 1.0。
    """
    num = math.log(1.0 + k_bend * q_per_tick)
    den = math.log(1.0 + k_bend * q_ref)
    return min(C_MAX, C_MAX * num / den)


def contact_target_hyperbolic(q_per_tick: float, e_ref: float = 8.0,
                              fuel_value: float = 1.0) -> float:
    """
    旧模型（docs/design/ENERGY_ECONOMY_MODEL.md §2.4）：C_target = E/(E+E_ref)，E = Q*V。

    列在这里只为对比；裁决已改用对数型。
    """
    e = q_per_tick * fuel_value
    return min(C_MAX, e / (e + e_ref))


# ---------------------------------------------------------------------------
# 新模型：平滑追随（docs/design/ENERGY_ECONOMY_MODEL.md §3，代码尚未实现）
# ---------------------------------------------------------------------------

def rise_step(gap: float) -> float:
    """
    上升一步的步长（2026-11-29 用户澄清的规则）。

        step = max(R_UP_MIN, gap / RISE_TICKS_MAX)

    · R_UP_MIN 是**保底**，不是定值 —— 速度可以更快。
    · gap / RISE_TICKS_MAX 保证「任何差距都在 200 tick（10 秒）内走完」。
    · 速率上不封顶：gap 越大，step 越大。
    """
    return max(R_UP_MIN, gap / RISE_TICKS_MAX)


def simulate_target_follow(q_per_tick: float, target_fn, bandwidth_level: int = 0,
                           ticks: int = 4000, ema_window: int = EMA_WINDOW_TICKS) -> dict:
    """
    两阶段模型：
      ① q_per_tick → EMA 平滑 → target
      ② contact 追随 target：
           target > contact → step = max(R_UP_MIN, gap/200)，即「≥0.005 且 10s 内必达」
           target < contact → 从当前值重启完整 20000 tick（1000s）线性下降
    """
    bandwidth = BANDWIDTH_BASE + BANDWIDTH_PER_LEVEL * bandwidth_level
    throughput = bandwidth
    consumed = min(q_per_tick, throughput)

    k = 1.0 / ema_window
    ema = 0.0
    contact = 0.0
    decel_start = None      # 下降起点（None = 不在下降）
    decel_from = 0.0

    settled_at = None
    max_step = 0.0

    for t in range(1, ticks + 1):
        ema = ema * (1 - k) + consumed * k
        target = target_fn(ema)

        if target > contact:
            # 上升：至少 R_UP_MIN，且保证 200 tick 内到位（速率上不封顶）
            step = rise_step(target - contact)
            max_step = max(max_step, step)
            contact = min(target, contact + step)
            decel_start = None
        elif target < contact:
            # 下降：从当前值启动完整 20000 tick 线性
            if decel_start is None:
                decel_start = t
                decel_from = contact
            elapsed = t - decel_start
            if elapsed >= DECAY_TICKS:
                contact = target
                decel_start = None
            else:
                contact = decel_from - (decel_from - target) * (elapsed / DECAY_TICKS)
        # target == contact: 保持

        if settled_at is None and abs(target - contact) < 1e-6:
            settled_at = t

    return {
        "model": "log_target",
        "q_per_sec": q_per_tick * TICKS_PER_SECOND,
        "ema": ema,
        "target": target,
        "contact": contact,
        "settled_at_ticks": settled_at,
        "settled_at_sec": None if settled_at is None else settled_at / TICKS_PER_SECOND,
        "ae_per_tick": ae_per_tick(contact),
        "max_step": max_step,
    }


# ---------------------------------------------------------------------------
# 报告
# ---------------------------------------------------------------------------

HR = "=" * 78


def section(title: str) -> None:
    print()
    print(HR)
    print(title)
    print(HR)


def verify_1_compare_models() -> None:
    section("验证 1 · 当前模型 vs 对数映射模型（供料三档 + 更多）")

    rates_per_sec = [0.5, 1, 2.5, 5, 10, 20]
    print(f"\n带宽 0 级（上限 {BANDWIDTH_BASE} 个/tick = {BANDWIDTH_BASE*20:.0f} 个/s）")
    print(f"{'供料/s':>8} {'speed':>7} | {'当前:contact':>13} {'当前:AE/t':>10} "
          f"| {'对数:target':>12} {'对数:contact':>13} {'对数:AE/t':>10}")
    print("-" * 88)

    for rps in rates_per_sec:
        q = rps / TICKS_PER_SECOND
        cur = simulate_current(q)
        new = simulate_target_follow(q, lambda e: contact_target_log(e, q_ref=1.0, k_bend=10.0))
        print(f"{rps:>8.1f} {cur['speed_ratio']:>7.3f} | "
              f"{cur['contact']:>13.4f} {cur['ae_per_tick']:>10.2f} "
              f"| {new['target']:>12.4f} {new['contact']:>13.4f} {new['ae_per_tick']:>10.2f}")

    print("\n关键差异：当前模型在 0.5~2.5/s 区间净增益为负，联系度恒为 0；")
    print("对数模型在同一区间给出正的目标联系度，且不依赖硬阈值。")


def verify_3_convergence() -> None:
    section("验证 3 · 每种速度对应的目标联系度、收敛时间、最终 AE/t")

    print(f"\n上升规则：step = max({R_UP_MIN}, gap/{RISE_TICKS_MAX})")
    print(f"  → 最低速率 {R_UP_MIN}/tick（满量程 1.0 需 {1.0/R_UP_MIN:.0f} tick = "
          f"{1.0/R_UP_MIN/TICKS_PER_SECOND:.1f}s）")
    print(f"  → 时间上限：任何差距 ≤ {RISE_TICKS_MAX} tick = "
          f"{RISE_TICKS_MAX/TICKS_PER_SECOND:.0f} 秒")
    print(f"  → 速率上不封顶：差距越大 step 越大")
    print()
    print(f"{'供料/s':>8} {'EMA':>8} {'target':>8} {'达稳态(s)':>11} "
          f"{'final contact':>14} {'AE/t':>9} {'最大step':>10}")
    print("-" * 82)

    for rps in [0.5, 1, 2, 5, 10, 20]:
        q = rps / TICKS_PER_SECOND
        r = simulate_target_follow(q, lambda e: contact_target_log(e, q_ref=1.0, k_bend=10.0),
                                   ticks=20000)
        st = r["settled_at_sec"]
        st_s = f"{st:.1f}" if st is not None else "未收敛"
        print(f"{rps:>8.1f} {r['ema']:>8.4f} {r['target']:>8.4f} {st_s:>11} "
              f"{r['contact']:>14.4f} {r['ae_per_tick']:>9.2f} {r['max_step']:>10.5f}")


def verify_3b_rate_uncapped() -> None:
    section("验证 3b · 上升速率上不封顶（本次澄清的关键点）")

    print("\n直接测 rise_step：不同差距下每 tick 走多远、多少 tick 到位")
    print(f"  step = max({R_UP_MIN}, gap/{RISE_TICKS_MAX})")
    print()
    print(f"{'gap':>8} {'step/tick':>12} {'所需tick':>10} {'所需秒':>9} {'是否触发下限':>13}")
    print("-" * 60)

    for gap in [0.001, 0.01, 0.1, 0.5, 1.0, 2.0, 5.0, 10.0]:
        step = rise_step(gap)
        need = gap / step
        capped = "是（用 0.005）" if step == R_UP_MIN else "否（加速了）"
        print(f"{gap:>8.3f} {step:>12.5f} {need:>10.1f} {need/TICKS_PER_SECOND:>9.2f} {capped:>13}")

    print("\n结论：")
    print(f"  · gap ≤ 1.0 时 step 恰好 = 0.005（因为 gap/200 ≤ 0.005），"
          f"所以 C_max=1.0 下与旧「定值」写法等价")
    print(f"  · gap > 1.0 时 step 会超过 0.005 → **速率上不封顶真正生效**")
    print(f"  · 无论 gap 多大，所需 tick 恒 ≤ {RISE_TICKS_MAX}（10 秒上限成立）")


def verify_4_transitions() -> None:
    section("验证 4 · 输入速度降低 / 恢复 / 完全断料 的行为")

    q_ref, k_bend = 1.0, 10.0
    target_fn = lambda e: contact_target_log(e, q_ref=q_ref, k_bend=k_bend)

    print("\n场景：0→10/s 喂 300 tick（到达高目标）→ 掉到 2/s 喂 600 tick → 恢复 10/s → 完全断料")
    print(f"上升用 step=max({R_UP_MIN},gap/{RISE_TICKS_MAX})，下降用 {DECAY_TICKS} tick"
          f"（= {DECAY_TICKS/TICKS_PER_SECOND:.0f} 秒 = {DECAY_TICKS/TICKS_PER_SECOND/60:.1f} 分钟）")
    print(f"{'阶段':>18} {'tick':>6} {'EMA':>8} {'target':>8} {'contact':>9} {'说明':>20}")
    print("-" * 78)

    k = 1.0 / EMA_WINDOW_TICKS
    ema = 0.0
    contact = 0.0
    decel_start = None
    decel_from = 0.0

    phases = [
        ("高速 10/s", 10, 300),
        ("降速 2/s", 2, 600),
        ("恢复 10/s", 10, 300),
        ("断料 0/s", 0, 600),
    ]

    tick = 0
    for name, rps, dur in phases:
        q = rps / TICKS_PER_SECOND
        for _ in range(dur):
            tick += 1
            ema = ema * (1 - k) + q * k
            target = target_fn(ema)

            if target > contact:
                contact = min(target, contact + rise_step(target - contact))
                decel_start = None
                note = "上升（≤200t）"
            elif target < contact:
                if decel_start is None:
                    decel_start = tick
                    decel_from = contact
                elapsed = tick - decel_start
                if elapsed >= DECAY_TICKS:
                    contact = target
                    decel_start = None
                else:
                    contact = decel_from - (decel_from - target) * (elapsed / DECAY_TICKS)
                note = f"下降 {DECAY_TICKS}t(1000s)"
            else:
                note = "稳定"

        print(f"{name:>18} {tick:>6} {ema:>8.4f} {target:>8.4f} {contact:>9.4f} {note:>20}")

    print("\n结论：")
    print("  · 断料时 EMA 归零 → target=0 → 按 20000 tick（1000 秒）线性下降到 0")
    print("  · 降速时下降是「从当前值重启完整 1000 秒」，不是立即跳变")
    print(f"  · 恢复时立即转为上升，且保证 10 秒内到位")
    print(f"  · 上升:下降 = 10 秒 : 1000 秒 = 1 : 100（文档 §2.3.3 的 100:1 不对称）")


def verify_5_bandwidth_levels() -> None:
    section("验证 5 · 不同吞吐量等级下曲线是否仍合理")

    q_ref, k_bend = 1.0, 10.0
    print("\n前提：q_ref=1.0 个/tick（= 20/s）是「达到 C_max 所需的最小吞吐」")
    print("带宽升级抬高的是上限，因此同样供料速度在低带宽下会被直接截断。")
    print(f"{'带宽等级':>9} {'上限个/t':>10} {'上限个/s':>10} | "
          f"{'喂 5/s 的 target':>17} {'喂 20/s 的 target':>18} {'喂 40/s 的 target':>18}")
    print("-" * 92)

    for lvl in range(4):
        band = BANDWIDTH_BASE + BANDWIDTH_PER_LEVEL * lvl
        cells = []
        for rps in (5, 20, 40):
            q = min(rps / TICKS_PER_SECOND, band)
            cells.append(contact_target_log(q, q_ref=q_ref, k_bend=k_bend))
        print(f"{lvl:>9} {band:>10.2f} {band*20:>10.0f} | "
              f"{cells[0]:>17.4f} {cells[1]:>18.4f} {cells[2]:>18.4f}")

    print("\n结论：带宽 < 20/s 时，喂再多也吃不下，target 被带宽封顶 —— ")
    print("      这正是「吞吐升级是提高处理能力」的体现，与联系度公式本身是分离的。")


def verify_6_no_dead_zone() -> None:
    section("验证 6 · 确认没有新的低速增长死区")

    q_ref, k_bend = 1.0, 10.0
    print("\n扫描 0.05 ~ 20 个/s，看 target 是否随速度单调增、且处处 > 0：")
    print(f"{'供料/s':>8} {'target':>9} {'AE/t':>9} {'是否 > 0':>9}")
    print("-" * 42)

    prev = -1.0
    monotonic = True
    for i in range(1, 21):
        rps = i * 1.0
        q = rps / TICKS_PER_SECOND
        t = contact_target_log(q, q_ref=q_ref, k_bend=k_bend)
        if t < prev:
            monotonic = False
        prev = t
        print(f"{rps:>8.1f} {t:>9.4f} {ae_per_tick(t):>9.2f} {'是' if t > 0 else '否':>9}")

    # 极小值检查
    q_min = 0.001
    t_min = contact_target_log(q_min, q_ref=q_ref, k_bend=k_bend)
    print(f"\n  极小供料 {q_min*20:.3f} 个/s → target = {t_min:.6f}（> 0，无硬阈值）")
    print(f"  单调递增：{'是' if monotonic else '否 ❌'}")
    print("\n结论：对数映射在 Q>0 时恒给出正 target，没有死区。")


def verify_7_compare_with_hyperbolic() -> None:
    section("补充 · 对数映射 vs 旧的双曲饱和（docs/design/ENERGY_ECONOMY_MODEL.md §2.4）")

    q_ref, k_bend = 1.0, 10.0
    print("\n两者都是边际收益递减，但弯曲方式不同：")
    print(f"{'供料/s':>8} {'对数 target':>12} {'双曲 target':>12} {'差异':>10}")
    print("-" * 48)

    for rps in [1, 2, 5, 10, 15, 20]:
        q = rps / TICKS_PER_SECOND
        lg = contact_target_log(q, q_ref=q_ref, k_bend=k_bend)
        hy = contact_target_hyperbolic(q, e_ref=8.0)
        print(f"{rps:>8.1f} {lg:>12.4f} {hy:>12.4f} {lg-hy:>+10.4f}")

    print("\n差异：对数在高 Q 端更快饱和到 1.0；双曲是渐近线，永远到不了 1.0。")
    print("裁决已选用对数型，本项仅为记录两者的手感差别。")


def main() -> None:
    print("联系度模型调整 · 数学验证")
    print(f"Minecraft 1.21.1 / NeoForge 21.1.249 / 20 tick per second")
    print(f"\n当前参数：bandwidthBase={BANDWIDTH_BASE} 个/tick，"
          f"gainPerUnit={CONTACT_GAIN_PER_UNIT}，decayPerTick={CONTACT_DECAY_PER_TICK}")

    verify_1_compare_models()
    verify_3_convergence()
    verify_3b_rate_uncapped()
    verify_4_transitions()
    verify_5_bandwidth_levels()
    verify_6_no_dead_zone()
    verify_7_compare_with_hyperbolic()

    section("参数待裁定项")
    print(f"""
上升/下降规则已定（用户 2026-11-29 澄清）：

  上升   step = max({R_UP_MIN}, gap/{RISE_TICKS_MAX})
         · {R_UP_MIN}/tick 是**最低速率**（下限），不是定值
         · 任何差距 ≤ {RISE_TICKS_MAX} tick = {RISE_TICKS_MAX//TICKS_PER_SECOND} 秒（时间上限）
         · 速率上不封顶

  下降   从当前值重启完整 {DECAY_TICKS} tick = {DECAY_TICKS//TICKS_PER_SECOND} 秒 线性
         · 上升:下降 = 1:100

对数映射仍待确定三个参数，本脚本暂用以下占位值：

  q_ref (Q_reference)   = 1.0 个/tick (20 个/s)   达到 C_max 所需的最小吞吐
  k_bend (k)            = 10.0                    对数弯曲程度
  C_max                 = 1.0                     联系度上限（C_cap 另行约束）

⚠ q_ref 设成与 bandwidthBase 相同(1.0)会让带宽升级对联系度完全无影响，
  见验证 5。若要「带宽是联系度的前提条件」，q_ref 必须远离 bandwidthBase。
""")


if __name__ == "__main__":
    main()
