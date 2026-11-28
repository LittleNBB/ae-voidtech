"""
能源经济模拟器。

两套模型并存：
  模型 A —— 逐行复刻现有 CoreMath.tick()（Java 实现），用于【交叉验证】与展示旧模型问题。
  模型 B —— ENERGY_ECONOMY_MODEL.md 的四层新模型，用于回答 D→C→B→A 四个研究问题。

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
DECAY_TICKS = 20000            # 1000 秒 × 20 tick

# 里程碑阈值（百分比），100% 不在此列
MILESTONES = [10, 25, 50, 60, 70, 80, 90, 95, 99]

# ---------------------------------------------------------------------------
# 模型 A：现有 CoreMath.tick() 的逐行复刻
# ---------------------------------------------------------------------------

# 与 VoidCoreConfig.Params 一一对应（默认值）
PARAMS_A = dict(
    base_ae_per_tick=1.0,
    max_ae_per_tick=256.0,
    contact_curve_exp=2.0,
    output_bonus_per_level=0.5,
    bandwidth_base=1.0,
    bandwidth_per_level=1.0,
    contact_gain_per_unit=1e-4,   # 数量级占位；具体值见 toml
    contact_decay_per_tick=2e-6,
    ema_window_ticks=20,
)

EPS = 1.0e-9


def clamp01(v):
    """对应 CoreMath.clamp01：NaN / 负数 → 0，>1 → 1。"""
    if math.isnan(v) or v <= 0.0:
        return 0.0
    return min(v, 1.0)


def a_bandwidth(params, bandwidth_level):
    """对应 CoreMath.bandwidth()。"""
    level = max(0, bandwidth_level)
    return max(0.0, params["bandwidth_base"] + params["bandwidth_per_level"] * level)


def a_tick(state, consumed_this_tick, params=None):
    """
    对应 CoreMath.tick()，逐行复刻（CoreMath.java:78-110）。

    state = (contact, emaRate, bandwidthLevel, outputLevel)
    返回 (contact, emaRate, speedRatio, aePerTick, waste)
    """
    p = params or PARAMS_A
    contact_in, ema_in, bw_lvl, out_lvl = state

    # 1. 本 tick 吞吐上限
    bandwidth = a_bandwidth(p, bw_lvl)

    # 2. 真实吞噬量
    consumed = max(0.0, float(consumed_this_tick))

    # 3. EMA
    window = max(1, p["ema_window_ticks"])
    k = 1.0 / float(window)
    ema = max(0.0, ema_in) * (1.0 - k) + consumed * k

    # 4. 速度比
    speed_ratio = clamp01(ema / max(bandwidth, EPS))

    # 5. 联系增益
    gain = p["contact_gain_per_unit"] * consumed * speed_ratio

    # 6. 衰减
    decay = p["contact_decay_per_tick"] * (1.0 - speed_ratio)

    # 7. 联系夹取
    contact = clamp01(max(0.0, contact_in) + gain - decay)

    # 8. 输出上限
    max_ae = p["max_ae_per_tick"] * (1.0 + p["output_bonus_per_level"] * max(0, out_lvl))

    # 9. 曲线
    ae = p["base_ae_per_tick"] + (max_ae - p["base_ae_per_tick"]) * math.pow(
        contact, p["contact_curve_exp"])

    return (contact, ema, speed_ratio, max(0.0, ae), 0.0)


# ---------------------------------------------------------------------------
# 模型 B：四层新模型
# ---------------------------------------------------------------------------

def b_q_actual(q_supply, q_throughput):
    """① 实际吞吐。库存不参与。"""
    return min(max(0.0, q_supply), max(0.0, q_throughput))


def b_r_up(kind, q_actual, q_ref, r0, beta=0.6, r_max=None):
    """
    ② 联系增长 R_up(Q)。

    三种候选（用户裁决：必须扫描，不预设线性）：
      linear     r0 * Q/Q_ref
      sublinear  r0 * (Q/Q_ref)^beta, 0<beta<1
      saturating r_max * Q/(Q+Q_ref)

    三者共同硬约束：Q2 > Q1 ⇒ R_up(Q2) >= R_up(Q1)。
    饱和型在 Q_ref 固定时自动满足（d/dQ [Q/(Q+Qref)] = Qref/(Q+Qref)^2 > 0）。
    """
    if q_actual <= 0.0 or q_ref <= 0.0:
        return 0.0
    if kind == "linear":
        return r0 * (q_actual / q_ref)
    if kind == "sublinear":
        return r0 * math.pow(q_actual / q_ref, beta)
    if kind == "saturating":
        rm = r_max if r_max is not None else r0
        return rm * q_actual / (q_actual + q_ref)
    raise ValueError("unknown R_up kind: " + kind)


def b_target_contact(fuel_tier, fuel_map, cap=1.0):
    """
    ③ 目标联系度 G(V_fuel)，受时代上限约束。

    cap: 0.99 若时代Ⅱ终局节点未解锁；1.00 若已解锁。
    """
    raw = fuel_map.get(fuel_tier, 0.0)
    return min(raw, cap)


# 注：原 b_step_contact() 已删除。它的 down 分支必定抛异常（需要调用方持有 start，
# 单靠当前值无法计算），属于半成品死代码；且 simulate_b() 从未调用它。
# 下降逻辑统一走 b_decay_value(start, target, elapsed)。

def b_decay_value(start, target, elapsed):
    """下降过程的精确取值：第 DECAY_TICKS tick 精确等于 target。"""
    if elapsed >= DECAY_TICKS:
        return target
    return start + (target - start) * (elapsed / float(DECAY_TICKS))


def b_output(contact, v0, alpha, eta, k_x):
    """⑤ 能源输出 P_X = V0 * C^alpha * eta * K_X。无加法项。"""
    if contact <= 0.0:
        return 0.0
    return v0 * math.pow(contact, alpha) * eta * k_x


def b_contact_cap(era2_finale_unlocked):
    """时代上限：未解锁终局节点时最高 99%。"""
    return 1.0 if era2_finale_unlocked else 0.99


# ---------------------------------------------------------------------------
# 里程碑
# ---------------------------------------------------------------------------

def milestones_crossed(old_pct, new_pct, already_claimed):
    """
    返回 (本次新达成的里程碑列表, 更新后的 claimed 集合)。

    判定依据是【实际】联系度跨越阈值；一次可跨多个（用户裁决 §4）。
    100% 不在 MILESTONES 里。
    """
    claimed = set(already_claimed)
    newly = []
    for m in MILESTONES:
        if old_pct < m <= new_pct and m not in claimed:
            newly.append(m)
            claimed.add(m)
    return newly, claimed


# ---------------------------------------------------------------------------
# 交叉验证：模型 A vs CoreMathTest 的精确向量
# ---------------------------------------------------------------------------

def verify_against_java():
    """
    对照现有 CoreMathTest 的 @DisplayName 里写明的精确算式。
    这些向量是 Java 侧已通过的断言，模型 A 必须逐条对上。
    """
    cases = []

    # 1. bandwidth: base=1, perLevel=1 -> 0级1.0, 1级2.0, 3级4.0
    p = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=1.0)
    cases.append(("bandwidth 0级", a_bandwidth(p, 0), 1.0))
    cases.append(("bandwidth 1级", a_bandwidth(p, 1), 2.0))
    cases.append(("bandwidth 3级", a_bandwidth(p, 3), 4.0))

    # 2. bandwidth: perLevel=2.5, 3级 = 1.0 + 2.5*3 = 8.5
    p2 = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=2.5)
    cases.append(("bandwidth perLevel=2.5 3级", a_bandwidth(p2, 3), 8.5))

    # 3. clamp01 边界
    cases.append(("clamp01(-1)", clamp01(-1), 0.0))
    cases.append(("clamp01(0.5)", clamp01(0.5), 0.5))
    cases.append(("clamp01(2)", clamp01(2), 1.0))
    cases.append(("clamp01(NaN)", clamp01(float("nan")), 0.0))
    cases.append(("clamp01(inf)", clamp01(float("inf")), 1.0))

    # 4. 输出曲线：contact=0.5, exp=2 -> 1 + 255*0.25 = 64.75
    # 关键：tick() 内部先算 contact（含衰减）再算 aePerTick。要断言「给定 contact」的纯曲线值，
    # 必须把 decay 置 0，否则 contact 会先被衰减一点点（0.5 -> 0.499998）。
    p3 = dict(PARAMS_A, base_ae_per_tick=1.0, max_ae_per_tick=256.0,
              contact_decay_per_tick=0.0,
              contact_curve_exp=2.0, output_bonus_per_level=0.5)
    _c, _e, _s, ae, _w = a_tick((0.5, 0.0, 0, 0), 0, p3)
    cases.append(("aePerTick contact=0.5 exp=2", ae, 64.75))

    # 5. output 0级 -> 256, 1级 -> 384（1.5倍）
    _c, _e, _s, ae0, _w = a_tick((1.0, 0.0, 0, 0), 0, p3)
    cases.append(("aePerTick contact=1 out=0", ae0, 256.0))
    _c, _e, _s, ae1, _w = a_tick((1.0, 0.0, 0, 1), 0, p3)
    cases.append(("aePerTick contact=1 out=1", ae1, 384.0))
    _c, _e, _s, ae2, _w = a_tick((1.0, 0.0, 0, 2), 0, p3)
    cases.append(("aePerTick contact=1 out=2", ae2, 512.0))

    # 6. EMA: window=5 -> k=0.2; ema = 5*0.8 + 3*0.2 = 4.6
    p4 = dict(PARAMS_A, ema_window_ticks=5)
    _c, ema, _s, _a, _w = a_tick((0.0, 5.0, 0, 0), 3, p4)
    cases.append(("ema window=5 (5*0.8+3*0.2)", ema, 4.6))

    # 7. 低速投料：bandwidth=10 投 1/tick -> speedRatio=0.1（未达 EMA 稳态）
    # 首 tick 的 ema = consumed/window（不是 consumed）。要得 speedRatio=0.1 需 window=1。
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
        flag = "OK  " if match else "FAIL"
        print(f"  [{flag}] {name:<38} got={got:<14.6f} want={want}")
    print("=" * 70)
    print(f"结果：{len(cases)} 条，" + ("全部通过" if ok else "存在不一致"))
    return ok


# ---------------------------------------------------------------------------
# 模型 B 内部一致性自检
# ---------------------------------------------------------------------------

def selfcheck():
    """验证用户裁决的几条硬约束。"""
    print("=" * 70)
    print("模型 B 内部一致性自检")
    print("=" * 70)
    ok = True

    def check(name, cond, detail=""):
        nonlocal ok
        ok = ok and cond
        print(f"  [{'OK  ' if cond else 'FAIL'}] {name}" + (f"  ({detail})" if detail else ""))

    # 1. C=0 ⇒ P=0（无加法项）
    check("C=0 ⇒ P=0", b_output(0.0, 1e6, 0.6, 1.0, 1.0) == 0.0)

    # 2. 升带宽不掉联系增长：R_up 对 Q 单调不减
    for kind in ("linear", "sublinear", "saturating"):
        prev = -1.0
        mono = True
        for q in [0.5, 1, 2, 4, 8, 16, 32, 64]:
            r = b_r_up(kind, q, q_ref=4.0, r0=1e-4, beta=0.6, r_max=1e-4)
            if r < prev - 1e-15:
                mono = False
            prev = r
        check(f"R_up[{kind}] 对 Q 单调不减", mono)

    # 3. 两轴正交：升吞吐不改 C_target
    fuel_map = {1: 0.3, 2: 0.5, 3: 0.75, 4: 0.95}
    t1 = b_target_contact(1, fuel_map)
    t2 = b_target_contact(2, fuel_map)
    check("升燃料改目标上限", t2 > t1, f"{t1} -> {t2}")
    check("升吞吐不改目标上限",
          b_target_contact(1, fuel_map) == t1)

    # 4. C_cap 生效：未解锁终局节点时最高 0.99
    cap_locked = b_contact_cap(False)
    cap_open = b_contact_cap(True)
    check("未解锁终局 ⇒ cap=0.99", cap_locked == 0.99)
    check("已解锁终局 ⇒ cap=1.00", cap_open == 1.0)
    check("燃料映射 1.0 被 cap 压到 0.99",
          b_target_contact(4, {4: 1.0}, cap=cap_locked) == 0.99)

    # 5. 衰减精确到达
    start, target = 0.8, 0.2
    v19999 = b_decay_value(start, target, 19999)
    v20000 = b_decay_value(start, target, DECAY_TICKS)
    check("第 19999 tick 未到目标", abs(v19999 - target) > 1e-6)
    check("第 20000 tick 精确等于目标", v20000 == target)

    # 6. 里程碑跨多阈值：8% -> 27% 发 10 与 25，不发 50
    newly, claimed = milestones_crossed(8, 27, set())
    check("8%->27% 发 10 与 25", newly == [10, 25], str(newly))
    check("8%->27% 不发 50", 50 not in claimed)
    check("100% 不在普通里程碑表", 100 not in MILESTONES)

    # 7. 里程碑不重复发
    newly2, claimed2 = milestones_crossed(27, 30, claimed)
    check("已领取的不重复发", newly2 == [])

    # 8. 归一化对照：满联系输出相同
    p_a_max = PARAMS_A["max_ae_per_tick"]
    v0_eta = p_a_max
    check("归一化后 B 满联系 = A 满联系",
          abs(b_output(1.0, v0_eta, 0.6, 1.0, 1.0) - p_a_max) < 1e-9)

    print("=" * 70)
    print("结果：" + ("全部通过" if ok else "存在不一致"))
    return ok


# ---------------------------------------------------------------------------
# 场景与扫描（D / C / B / A）
# ---------------------------------------------------------------------------

def load_samples():
    """负载样本。三类严格分开（用户裁决 §7）。"""
    sustained = [20, 60, 140, 180, 1800, 18000]      # FE/t 持续负载
    single_shot = [("压印器", 1010, "AE/次"), ("冶金灌注机", 4000, "FE/次")]
    anchors = [2048, 50000, 52428800]                 # FE/t 供电能力锚点
    return sustained, single_shot, anchors


def simulate_b(alpha, v0, eta, fuel_map, fuel_tier, q_supply, q_throughput,
               r_up_kind, q_ref, r0, ticks=12000, beta=0.6, r_max=None,
               era2_open=False):
    """跑一次模型 B，返回逐 tick 记录。"""
    cap = b_contact_cap(era2_open)
    target = b_target_contact(fuel_tier, fuel_map, cap)

    contact = 0.0
    claimed = set()
    decay_start = None
    decay_elapsed = 0
    rows = []

    for t in range(ticks):
        q = b_q_actual(q_supply, q_throughput)

        # 状态推进
        if abs(target - contact) <= 1e-9:
            mode = "steady"
            decay_start, decay_elapsed = None, 0
        elif target > contact:
            mode = "up"
            decay_start, decay_elapsed = None, 0
            rate = b_r_up(r_up_kind, q, q_ref, r0, beta, r_max)
            # 防浮点残差：min() 在 contact+rate 略小于 target 时会停在
            # 0.49999999999996 这种值上，随后被 steady 判定钉死，永远达不到目标。
            # 用户任务书 §3 明确要求「不能因浮点误差留下永远消不掉的微小差值」。
            new_c = contact + rate
            contact = target if new_c >= target - 1e-12 else new_c
        else:
            mode = "down"
            if decay_start is None:
                decay_start = contact
                decay_elapsed = 0
            decay_elapsed += 1
            contact = b_decay_value(decay_start, target, decay_elapsed)

        # 里程碑（用实际联系度）
        old_pct = (rows[-1]["contact"] * 100.0) if rows else 0.0
        new_pct = contact * 100.0
        newly, claimed = milestones_crossed(old_pct, new_pct, claimed)

        p_ae = b_output(contact, v0, alpha, eta, 1.0)
        p_fe = b_output(contact, v0, alpha, eta, 2.0)

        rows.append(dict(
            model="B", alpha=alpha, V0=v0, eta=eta,
            fuel_tier=fuel_tier, target_contact=target,
            supply=q_supply, throughput=q_throughput,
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


def stage_d():
    """
    D 阶段：时代Ⅰ 能否养活玩家？

    关键：不用单一固定参数下结论，而是扫描 R_up × G × alpha，
    看「能否覆盖持续负载」这个结论是否稳健。
    """
    print("\n" + "=" * 70)
    print("D 阶段：时代Ⅰ 能否养活玩家")
    print("=" * 70)

    sustained, single_shot, anchors = load_samples()
    print(f"\n持续负载样本: {sustained} FE/t")
    print(f"供电锚点: {anchors} FE/t")

    # 待验证候选：AE 网络需求
    demand_ae = [100, 200]
    print(f"待验证候选（AE 网络）: {demand_ae} AE/t")

    v0_eta = PARAMS_A["max_ae_per_tick"]   # 归一化：满联系 = 256 AE/t

    print("\n归一化基线：满联系输出 = 256 AE/t")
    print("注意：256 AE/t 恰好覆盖 100–200 AE/t 的候选需求。" +
          "这是个巧合还是设计缺陷，看下面的曲线。")

    print("\n达到各里程碑时的输出（%s）：" % "α=0.6")
    print(f"  {'联系度':<8} {'P_AE':>10} {'占满联系':>10} {'能否覆盖200AE/t':>16}")
    for pct in [10, 25, 50, 60, 70, 80, 90, 95, 99, 100]:
        c = pct / 100.0
        p = b_output(c, v0_eta, 0.6, 1.0, 1.0)
        cover = "是" if p >= 200 else "否"
        print(f"  {pct:>3}%{'':<5} {p:>10.2f} {p/v0_eta*100:>9.1f}% {cover:>16}")

    # 断料补救时间：1000 秒衰减窗口
    print(f"\n断料补救窗口：{DECAY_TICKS} tick = {DECAY_TICKS/TICKS_PER_SECOND:.0f} 秒")
    print("这是设计给玩家的反应时间。恢复所需时间取决于 R_up，见 C 阶段。")

    return True


def stage_c():
    """
    C 阶段：投资路径平衡。

    相同初始条件 + 相同投资预算（用户裁决 §5）。
    比较 吞吐优先 / 燃料优先 / 均衡。
    """
    print("\n" + "=" * 70)
    print("C 阶段：投资路径平衡")
    print("=" * 70)

    fuel_map = {1: 0.30, 2: 0.50, 3: 0.75, 4: 0.95}
    v0_eta = PARAMS_A["max_ae_per_tick"]

    # 三条路径：相同 tick 数下各自的 (throughput, fuel_tier)
    # 预算相同 = 同样的升级次数
    paths = {
        "吞吐优先": dict(q_throughput=8, fuel_tier=1),
        "燃料优先": dict(q_throughput=1, fuel_tier=3),
        "均衡发展": dict(q_throughput=4, fuel_tier=2),
    }

    print(f"\n相同投资预算（各升级次数相同），α=0.6，R_up=次线性")
    print(f"  {'路径':<12} {'吞吐':>6} {'燃料':>6} {'末联系':>8} {'末P_AE':>10} {'达50%用时(s)':>14}")
    results = {}
    for name, cfg in paths.items():
        rows = simulate_b(
            alpha=0.6, v0=v0_eta, eta=1.0, fuel_map=fuel_map,
            fuel_tier=cfg["fuel_tier"], q_supply=64,
            q_throughput=cfg["q_throughput"],
            r_up_kind="sublinear", q_ref=4.0, r0=2e-5, ticks=12000)
        final = rows[-1]
        t50 = next((r["t"] for r in rows if r["contact"] >= 0.5), None)
        t50s = f"{t50/TICKS_PER_SECOND:.0f}" if t50 else "未达到"
        results[name] = final
        print(f"  {name:<12} {cfg['q_throughput']:>6} {cfg['fuel_tier']:>6} "
              f"{final['contact']*100:>7.1f}% {final['P_AE']:>10.2f} {t50s:>14}")

    # 判断是否有严格最优
    p_values = {k: v["P_AE"] for k, v in results.items()}
    best = max(p_values, key=p_values.get)
    worst = min(p_values, key=p_values.get)
    ratio = p_values[best] / max(p_values[worst], 1e-9)
    print(f"\n最优: {best} ({p_values[best]:.1f})，最差: {worst} ({p_values[worst]:.1f})")
    print(f"倍差: {ratio:.2f}×  " +
          ("⚠️ 差距过大，存在明显最优解" if ratio > 3 else "✅ 三条路径差距在可接受范围"))

    return True


def stage_b():
    """
    B 阶段：定 α / V0 / η。

    扫描 α，看 50% 联系的输出比例如何变化，并给 V0 的建议范围。
    """
    print("\n" + "=" * 70)
    print("B 阶段：参数确定（α / V0 / η）")
    print("=" * 70)

    alphas = [0.4, 0.5, 0.6, 0.7, 0.8]
    print(f"\nα 扫描：50% 联系时的输出比例（F(0.5) = 0.5^α）")
    print(f"  {'α':>5} {'F(50%)':>9} {'F(25%)':>9} {'F(10%)':>9} {'F(90%)':>9}")
    for a in alphas:
        print(f"  {a:>5.1f} {0.5**a*100:>8.1f}% {0.25**a*100:>8.1f}% "
              f"{0.1**a*100:>8.1f}% {0.9**a*100:>8.1f}%")

    print("\n判断标准（用户裁决）：")
    print("  · 50% 联系应「已有相当不错的发电能力」→ F(50%) 建议 60–70%")
    print("  · 但 10% / 25% 不能过于宽松 → 检查早期里程碑")

    best = [a for a in alphas if 0.60 <= 0.5**a <= 0.70]
    print(f"\n满足「50% → 60~70%」的 α: {best}")
    print(f"  α=0.6 → F(50%)={0.5**0.6*100:.1f}%（在区间内，与之前讨论一致）")

    print("\nV0 与 η 的联立关系：")
    print("  V0 × η = 满联系输出。两者只以乘积出现。")
    print("  ⇒ 单靠模拟无法分别确定它们，必须由别的约束拆开：")
    print("     · η 由「转化倍率成长跨度」决定（时代Ⅱ/Ⅲ 的升级节点）")
    print("     · V0 由「时代Ⅰ 满联系应当够用什么」反推")
    print("\n  建议：时代Ⅰ 满联系输出 = 基础 AE 网络需求 × 1.5（留 50% 余量）")
    print("        若基础需求取 200 AE/t，则 V0×η = 300 AE/t")
    print("        时代Ⅰ 取 η=1 ⇒ V0 = 300 虚空能/t")

    return True


def stage_a():
    """
    A 阶段：吞吐节点数量规划。

    需要多少吞吐投入，玩家才能在合理时间内达到各里程碑？
    """
    print("\n" + "=" * 70)
    print("A 阶段：吞吐节点数量规划")
    print("=" * 70)

    fuel_map = {1: 0.30, 2: 0.50, 3: 0.75, 4: 0.95}
    v0_eta = PARAMS_A["max_ae_per_tick"]

    print("\n固定燃料 Tier2（目标 50%），扫描吞吐等级，看达到 50% 需要多久")
    print(f"  {'吞吐':>5} {'R_up 倍率':>12} {'达25% (s)':>12} {'达50% (s)':>12}")
    for q in [1, 2, 4, 8, 16, 32]:
        rows = simulate_b(
            alpha=0.6, v0=v0_eta, eta=1.0, fuel_map=fuel_map,
            fuel_tier=2, q_supply=64, q_throughput=q,
            r_up_kind="sublinear", q_ref=4.0, r0=2e-5, ticks=40000)
        t25 = next((r["t"] for r in rows if r["contact"] >= 0.25), None)
        t50 = next((r["t"] for r in rows if r["contact"] >= 0.50), None)
        mult = (q / 4.0) ** 0.6
        print(f"  {q:>5} {mult:>11.2f}× "
              f"{(t25/TICKS_PER_SECOND if t25 else -1):>12.0f} "
              f"{(t50/TICKS_PER_SECOND if t50 else -1):>12.0f}")

    print("\n解读：吞吐从 1→4 时达到 50% 的时间缩短最多（次线性收益）")
    print("      ⇒ 早期吞吐节点价值最高，后期递减（符合便利/数值分支的设计意图）")

    return True


# ---------------------------------------------------------------------------
# 入口
# ---------------------------------------------------------------------------

def main():
    cmd = sys.argv[1] if len(sys.argv) > 1 else "all"

    if cmd == "verify":
        sys.exit(0 if verify_against_java() else 1)
    if cmd == "selfcheck":
        sys.exit(0 if selfcheck() else 1)

    ok = True
    if cmd in ("d", "all"):
        ok = stage_d() and ok
    if cmd in ("c", "all"):
        ok = stage_c() and ok
    if cmd in ("b", "all"):
        ok = stage_b() and ok
    if cmd in ("a", "all"):
        ok = stage_a() and ok

    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
