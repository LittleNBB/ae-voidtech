"""
能源经济模拟器。

两套模型并存：
  模型 A —— 逐行复刻现有 CoreMath.tick()（Java 实现），用于【交叉验证】与展示旧模型问题。
  模型 B —— docs/design/ENERGY_ECONOMY_MODEL.md 的四层新模型，用于回答 D→C→B→A 四个研究问题。

关键纪律（用户裁决）：
  不为「让模拟器跑出结果」而给 R_up / G 填一套看似合理的固定数字，
  再拿它的输出当结论。先扫描候选，再区分【敏感结论】与【稳健结论】。

用法:
  python tools/simulate_energy_economy.py verify     # 模型 A 交叉验证
  python tools/simulate_energy_economy.py selfcheck  # 模型 B 内部一致性
  python tools/simulate_energy_economy.py d          # D 阶段
  python tools/simulate_energy_economy.py c          # C 阶段
  python tools/simulate_energy_economy.py b          # B 阶段
  python tools/simulate_energy_economy.py a          # A 阶段
  python tools/simulate_energy_economy.py all        # 全部
"""

import csv
import math
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DATA_DIR = os.path.join(ROOT, "tools", "data")
IMG_DIR = os.path.join(ROOT, "docs")

TICKS_PER_SECOND = 20

DECAY_TICKS = 20000            # 下降固定 1000 秒 × 20 tick
R_UP = 0.005                   # 上升常数：任意幅度 ≤ 200 tick（10 秒）
E_REF_DEFAULT = 160.0          # 联系度上限的参考有效输入量

# ---------------------------------------------------------------------------
# 模型 A：现有 CoreMath.tick() 的逐行复刻（保持不变，用于交叉验证）
# ---------------------------------------------------------------------------

PARAMS_A = dict(
    base_ae_per_tick=1.0,
    max_ae_per_tick=256.0,
    contact_curve_exp=2.0,
    output_bonus_per_level=0.5,
    bandwidth_base=1.0,
    bandwidth_per_level=1.0,
    contact_gain_per_unit=1e-4,
    contact_decay_per_tick=2e-6,
    ema_window_ticks=20,
)

EPS = 1.0e-9


def clamp01(v):
    if math.isnan(v) or v <= 0.0:
        return 0.0
    return min(v, 1.0)


def a_bandwidth(params, bandwidth_level):
    level = max(0, bandwidth_level)
    return max(0.0, params["bandwidth_base"] + params["bandwidth_per_level"] * level)


def a_tick(state, consumed_this_tick, params=None):
    """对应 CoreMath.tick()，逐行复刻（CoreMath.java:78-110）。"""
    p = params or PARAMS_A
    contact_in, ema_in, bw_lvl, out_lvl = state

    bandwidth = a_bandwidth(p, bw_lvl)
    consumed = max(0.0, float(consumed_this_tick))

    window = max(1, p["ema_window_ticks"])
    k = 1.0 / float(window)
    ema = max(0.0, ema_in) * (1.0 - k) + consumed * k

    speed_ratio = clamp01(ema / max(bandwidth, EPS))

    gain = p["contact_gain_per_unit"] * consumed * speed_ratio
    decay = p["contact_decay_per_tick"] * (1.0 - speed_ratio)
    contact = clamp01(max(0.0, contact_in) + gain - decay)

    max_ae = p["max_ae_per_tick"] * (1.0 + p["output_bonus_per_level"] * max(0, out_lvl))
    ae = p["base_ae_per_tick"] + (max_ae - p["base_ae_per_tick"]) * math.pow(
        contact, p["contact_curve_exp"])

    return (contact, ema, speed_ratio, max(0.0, ae), 0.0)


# ---------------------------------------------------------------------------
# 模型 B：四层新模型（2026-11-28 修正）
# ---------------------------------------------------------------------------

def b_q_actual(q_supply, q_throughput):
    """① 实际吞吐 = min(供给, 吞吐)。库存不参与。"""
    return min(max(0.0, q_supply), max(0.0, q_throughput))


def b_effective_input(q_actual, v_fuel):
    """
    ② 有效输入量 E = Q_actual × V_fuel。

    ★ 2026-11-28 修正：此前把燃料单独当作联系上限来源是错的。
      用户原话：「1 秒吞 10 个普通物品和 1 秒吞 10 个高级物品能一样吗？」
      两者相乘，不是取小。
    """
    return max(0.0, q_actual) * max(0.0, v_fuel)


def b_target_contact(e, e_ref=E_REF_DEFAULT, cap=1.0):
    """
    ③ 联系度上限：双曲饱和 C = E / (E + E_ref)。

    性质：E→0 ⇒ C→0；E→∞ ⇒ C→1（渐近不超出）；早期陡、后期平。
    用户裁决：采用双曲形式（不是指数饱和）。
    """
    if e <= 0.0 or e_ref <= 0.0:
        return 0.0
    return min(e / (e + e_ref), cap)


def b_r_up():
    """
    ④ 联系度上升速率：**定值常数，不是升级项**。

    用户原话：「联系度提升速度不是可选升级，是定好的。」

    依据：任意幅度 ΔC ≤ 1.0 都必须在 200 tick（10 秒）内完成
          ΔC / R_UP ≤ 200  ⇒  R_UP ≥ 1/200 = 0.005
    """
    return R_UP


def b_decay_value(start, target, elapsed):
    """下降过程的精确取值：第 DECAY_TICKS tick 精确等于 target。"""
    if elapsed >= DECAY_TICKS:
        return target
    return start + (target - start) * (elapsed / float(DECAY_TICKS))


def b_output(contact, v0, alpha, eta, k_x):
    """⑤ 能源输出 P_X = V0 × C^alpha × eta × K_X。无加法项。"""
    if contact <= 0.0:
        return 0.0
    return v0 * math.pow(contact, alpha) * eta * k_x


def b_contact_cap(era2_finale_unlocked):
    """时代上限：未解锁终局节点时最高 99%。"""
    return 1.0 if era2_finale_unlocked else 0.99


# ---------------------------------------------------------------------------
# 里程碑
# ---------------------------------------------------------------------------

MILESTONES = [10, 25, 50, 60, 70, 80, 90, 95, 99]


def milestones_crossed(old_pct, new_pct, already_claimed):
    """返回 (新达成列表, 更新后的 claimed)。100% 不在 MILESTONES 里。"""
    claimed = set(already_claimed)
    newly = []
    for m in MILESTONES:
        if old_pct < m <= new_pct and m not in claimed:
            newly.append(m)
            claimed.add(m)
    return newly, claimed


# ---------------------------------------------------------------------------
# 仿真
# ---------------------------------------------------------------------------

def simulate_b(alpha, v0, eta, fuel_map, fuel_tier, q_supply, q_throughput,
               ticks=12000, e_ref=E_REF_DEFAULT, era2_open=False):
    """
    跑一次模型 B，返回逐 tick 记录。

    注意：R_up 是常数，不再接受 r_up_kind / q_ref / r0 参数。
    """
    cap = b_contact_cap(era2_open)
    v_fuel = fuel_map.get(fuel_tier, 0.0)
    q = b_q_actual(q_supply, q_throughput)
    e = b_effective_input(q, v_fuel)
    target = b_target_contact(e, e_ref, cap)

    contact = 0.0
    claimed = set()
    decay_start = None
    decay_elapsed = 0
    rows = []

    for t in range(ticks):
        if abs(target - contact) <= 1e-9:
            mode = "steady"
            decay_start, decay_elapsed = None, 0
        elif target > contact:
            mode = "up"
            decay_start, decay_elapsed = None, 0
            new_c = contact + R_UP
            contact = target if new_c >= target - 1e-12 else new_c
        else:
            mode = "down"
            if decay_start is None:
                decay_start = contact
                decay_elapsed = 0
            decay_elapsed += 1
            contact = b_decay_value(decay_start, target, decay_elapsed)

        old_pct = (rows[-1]["contact"] * 100.0) if rows else 0.0
        new_pct = contact * 100.0
        newly, claimed = milestones_crossed(old_pct, new_pct, claimed)

        p_ae = b_output(contact, v0, alpha, eta, 1.0)
        p_fe = b_output(contact, v0, alpha, eta, 2.0)

        rows.append(dict(
            model="B", alpha=alpha, V0=v0, eta=eta,
            fuel_tier=fuel_tier, v_fuel=v_fuel,
            target_contact=target, e_input=e,
            supply=q_supply, throughput=q_throughput, q_actual=q,
            t=t, contact=contact, transition_mode=mode,
            P_AE=p_ae, P_FE=p_fe,
            claimed_milestones=";".join(str(m) for m in sorted(claimed)),
            newly=newly,
        ))

    return rows


def write_csv(name, rows, fields=None):
    os.makedirs(DATA_DIR, exist_ok=True)
    path = os.path.join(DATA_DIR, name)
    if not rows:
        return path
    fields = fields or [k for k in rows[0].keys() if k != "newly"]
    with open(path, "w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fields, extrasaction="ignore")
        w.writeheader()
        for r in rows:
            w.writerow(r)
    print(f"  saved {path}  ({len(rows)} 行)")
    return path

# ---------------------------------------------------------------------------
# 交叉验证：模型 A vs CoreMathTest
# ---------------------------------------------------------------------------

def verify_against_java():
    """对照现有 CoreMathTest 已通过的精确向量。"""
    cases = []

    p = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=1.0)
    cases.append(("bandwidth 0级", a_bandwidth(p, 0), 1.0))
    cases.append(("bandwidth 1级", a_bandwidth(p, 1), 2.0))
    cases.append(("bandwidth 3级", a_bandwidth(p, 3), 4.0))

    p2 = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=2.5)
    cases.append(("bandwidth perLevel=2.5 3级", a_bandwidth(p2, 3), 8.5))

    cases.append(("clamp01(-1)", clamp01(-1), 0.0))
    cases.append(("clamp01(0.5)", clamp01(0.5), 0.5))
    cases.append(("clamp01(2)", clamp01(2), 1.0))
    cases.append(("clamp01(NaN)", clamp01(float("nan")), 0.0))
    cases.append(("clamp01(inf)", clamp01(float("inf")), 1.0))

    # 关键：tick() 内部先算 contact（含衰减）再算 aePerTick，故 decay 置 0
    p3 = dict(PARAMS_A, base_ae_per_tick=1.0, max_ae_per_tick=256.0,
              contact_curve_exp=2.0, output_bonus_per_level=0.5,
              contact_decay_per_tick=0.0)
    _c, _e, _s, ae, _w = a_tick((0.5, 0.0, 0, 0), 0, p3)
    cases.append(("aePerTick contact=0.5 exp=2", ae, 64.75))

    _c, _e, _s, ae0, _w = a_tick((1.0, 0.0, 0, 0), 0, p3)
    cases.append(("aePerTick contact=1 out=0", ae0, 256.0))
    _c, _e, _s, ae1, _w = a_tick((1.0, 0.0, 0, 1), 0, p3)
    cases.append(("aePerTick contact=1 out=1", ae1, 384.0))
    _c, _e, _s, ae2, _w = a_tick((1.0, 0.0, 0, 2), 0, p3)
    cases.append(("aePerTick contact=1 out=2", ae2, 512.0))

    p4 = dict(PARAMS_A, ema_window_ticks=5)
    _c, ema, _s, _a, _w = a_tick((0.0, 5.0, 0, 0), 3, p4)
    cases.append(("ema window=5 (5*0.8+3*0.2)", ema, 4.6))

    p5 = dict(PARAMS_A, bandwidth_base=10.0, bandwidth_per_level=0.0,
              ema_window_ticks=1)
    _c, _e, sr, _a, _w = a_tick((0.0, 0.0, 0, 0), 1, p5)
    cases.append(("speedRatio bw=10 投1", sr, 0.1))

    print("=" * 70)
    print("模型 A 交叉验证（对照 CoreMathTest 已通过的精确向量）")
    print("=" * 70)
    ok = True
    for name, got, want in cases:
        match = abs(got - want) < 1e-9
        ok = ok and match
        print(f"  [{'OK  ' if match else 'FAIL'}] {name:<38} got={got:<14.6f} want={want}")
    print("=" * 70)
    print(f"结果：{len(cases)} 条，" + ("全部通过" if ok else "存在不一致"))
    return ok


# ---------------------------------------------------------------------------
# 模型 B 自检
# ---------------------------------------------------------------------------

def selfcheck():
    print("=" * 70)
    print("模型 B 内部一致性自检（2026-11-28 修正版）")
    print("=" * 70)
    ok = True

    def check(name, cond, detail=""):
        nonlocal ok
        ok = ok and cond
        print(f"  [{'OK  ' if cond else 'FAIL'}] {name}" + (f"  ({detail})" if detail else ""))

    # 1. C=0 ⇒ P=0
    check("C=0 ⇒ P=0", b_output(0.0, 1e6, 0.6, 1.0, 1.0) == 0.0)

    # 2. R_up 是常数
    check("R_up 是常数 0.005", b_r_up() == 0.005)
    check("满幅度 ≤ 200 tick", 1.0 / b_r_up() <= 200)
    check("满幅度恰好 200 tick", abs(1.0 / b_r_up() - 200) < 1e-9)

    # 3. 有效输入 = 吞吐 × 品质（相乘）
    check("E = Q × V", b_effective_input(10, 16) == 160.0)
    check("10个/t×V16 == 160个/t×V1", b_effective_input(10, 16) == b_effective_input(160, 1))
    check("E=0 当 Q=0", b_effective_input(0, 16) == 0.0)
    check("E=0 当 V=0", b_effective_input(10, 0) == 0.0)

    # 4. 双曲饱和性质
    check("E=0 ⇒ C=0", b_target_contact(0.0) == 0.0)
    check("E=E_ref ⇒ C=0.5", abs(b_target_contact(160.0, 160.0) - 0.5) < 1e-12)
    prev = 0.0
    mono = True
    for e in [1, 10, 100, 1000, 10000]:
        c = b_target_contact(e, 160.0)
        if c < prev:
            mono = False
        prev = c
    check("C 对 E 单调递增", mono)
    check("E→∞ 渐近于 1 但不超", b_target_contact(1e9, 160.0) < 1.0)

    # 5. 时代上限
    check("未解锁终局 ⇒ cap=0.99", b_contact_cap(False) == 0.99)
    check("已解锁终局 ⇒ cap=1.00", b_contact_cap(True) == 1.0)
    check("cap 压制生效", b_target_contact(1e9, 160.0, cap=0.99) == 0.99)

    # 6. 衰减精确到达
    check("第 19999 tick 未到目标", abs(b_decay_value(0.8, 0.2, 19999) - 0.2) > 1e-6)
    check("第 20000 tick 精确等于目标", b_decay_value(0.8, 0.2, DECAY_TICKS) == 0.2)

    # 7. 里程碑
    newly, claimed = milestones_crossed(8, 27, set())
    check("8%->27% 发 10 与 25", newly == [10, 25], str(newly))
    check("8%->27% 不发 50", 50 not in claimed)
    check("100% 不在 MILESTONES", 100 not in MILESTONES)
    newly2, _ = milestones_crossed(27, 30, claimed)
    check("已领取不重复发", newly2 == [])

    # 8. 归一化
    check("归一化后 B 满联系 = A 满联系",
          abs(b_output(1.0, 256.0, 0.6, 1.0, 1.0) - 256.0) < 1e-9)

    print("=" * 70)
    print("结果：" + ("全部通过" if ok else "存在不一致"))
    return ok


# ---------------------------------------------------------------------------
# 阶段扫描
# ---------------------------------------------------------------------------

def load_samples():
    sustained = [20, 60, 140, 180, 1800, 18000]
    single_shot = [("压印器", 2320, "AE/次"), ("冶金灌注机", 4000, "FE/次")]
    anchors = [2048, 50000, 52428800]
    return sustained, single_shot, anchors


def stage_d():
    """D 阶段：不同 Q×V 组合给出什么联系度上限。"""
    print("\n" + "=" * 78)
    print("D 阶段：Q × V 如何决定联系度上限（E_ref = %.0f）" % E_REF_DEFAULT)
    print("=" * 78)

    v0_eta = 256.0
    print(f"\n归一化基线：V0×η = {v0_eta}（满联系输出 256 AE/t）")
    print("\n%-30s %-10s %-12s %-14s" % ("场景", "E", "C_target", "P_AE"))
    cases = [
        ("1 个/t × 普通(V=1)",       1, 1),
        ("10 个/t × 普通(V=1)",      10, 1),
        ("10 个/t × 中级(V=4)",      10, 4),
        ("10 个/t × 高级(V=16)",     10, 16),
        ("40 个/t × 中级(V=4)",      40, 4),
        ("160 个/t × 普通(V=1)",     160, 1),
        ("1000 个/t × 普通(V=1)",    1000, 1),
    ]
    for name, q, v in cases:
        e = b_effective_input(q, v)
        c = b_target_contact(e, E_REF_DEFAULT)
        p = b_output(c, v0_eta, 0.6, 1.0, 1.0)
        print("%-30s %-10.0f %-12.2f%% %-14.1f" % (name, e, c * 100, p))

    print("\n关键：10 个/t × V=16 与 160 个/t × V=1 给出【相同】的 C_target")
    print("      => 高吞吐低品质 与 低吞吐高品质 可以等价")
    return True


def stage_c():
    """C 阶段：相同 E 的不同达成方式，上升时间是否相同。"""
    print("\n" + "=" * 78)
    print("C 阶段：R_up 是常数 ⇒ 上升时间只取决于跳变幅度，与吞吐/品质无关")
    print("=" * 78)

    print("\n%-30s %-12s %-12s" % ("场景", "C_target", "0→目标 用时"))
    for name, q, v in [("10 个/t × V=16", 10, 16), ("160 个/t × V=1", 160, 1),
                       ("1 个/t × V=1", 1, 1)]:
        e = b_effective_input(q, v)
        c = b_target_contact(e, E_REF_DEFAULT)
        ticks = c / R_UP
        print("%-30s %-12.2f%% %-12.1f 秒" % (name, c * 100, ticks / TICKS_PER_SECOND))

    print("\n结论：升级后玩家【立刻】看到联系度爬升（全部 ≤10 秒）")
    print("      「成长感」来自【上限提高】与【里程碑】，不来自【爬升速度】")
    return True


def stage_b():
    """B 阶段：扫 E_ref 与 α。"""
    print("\n" + "=" * 78)
    print("B 阶段：E_ref 与 α 的取值")
    print("=" * 78)

    print("\nα 扫描：50% 联系时的输出比例（F(0.5) = 0.5^α）")
    print("  %-5s %-10s %-10s %-10s" % ("α", "F(50%)", "F(25%)", "F(10%)"))
    for a in [0.4, 0.5, 0.6, 0.7, 0.8]:
        print("  %-5.1f %-10.1f%% %-10.1f%% %-10.1f%%" % (
            a, 0.5 ** a * 100, 0.25 ** a * 100, 0.1 ** a * 100))
    print("\n  用户目标：50% 联系 → 60~70% 输出。满足的是 α ∈ {0.6, 0.7}")

    print("\nE_ref 扫描：多少有效输入对应 50% 联系")
    print("  这是【内容设计选择】，不是模拟能决定的")
    print("  %-10s %-14s %-14s" % ("E_ref", "50%所需E", "对应吞吐(V=1)"))
    for er in [40, 80, 160, 320, 640]:
        print("  %-10d %-14d %-14d" % (er, er, er))
    return True


def stage_a():
    """A 阶段：联系度成长的时间结构。"""
    print("\n" + "=" * 78)
    print("A 阶段：联系度的时间结构")
    print("=" * 78)
    print("\n上升：常数 %.3f /tick ⇒ %d tick = %.0f 秒（任意幅度）" % (
        R_UP, int(1 / R_UP), 1 / R_UP / TICKS_PER_SECOND))
    print("下降：固定 %d tick = %.0f 秒" % (DECAY_TICKS, DECAY_TICKS / TICKS_PER_SECOND))
    print("\n不对称比 = %d : 1" % (DECAY_TICKS / int(1 / R_UP)))
    print("\n含义：")
    print("  · 升级后【立刻】看到收益（≤10 秒）")
    print("  · 断料后有【%.0f 分钟】的补救窗口" % (DECAY_TICKS / TICKS_PER_SECOND / 60))
    print("\n吞吐节点规划：不再由「上升速度」决定（那是常数），")
    print("  而由「支撑多高的 C_target」决定 —— 见 D 阶段。")
    return True


def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else "all"
    if cmd == "verify":
        sys.exit(0 if verify_against_java() else 1)
    if cmd == "selfcheck":
        sys.exit(0 if selfcheck() else 1)

    ok = True
    for name, fn in [("d", stage_d), ("c", stage_c), ("b", stage_b), ("a", stage_a)]:
        if cmd in (name, "all"):
            ok = fn() and ok
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()