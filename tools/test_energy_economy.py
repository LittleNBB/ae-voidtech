"""
simulate_energy_economy.py 的单元测试。

覆盖范围（对应 ENERGY_ECONOMY_MODEL.md 的九条验收标准）：
  1. 模型 A 与 Java（CoreMathTest 向量）一致，另加独立边界断言
  2. 升带宽不掉联系增长（R_up 对 Q 单调不减，三种候选形式）
  3. C=0 ⇒ P=0（无加法基础项）
  4. 两轴正交（燃料改上限、吞吐改斜率，互不越界）
  5. 时代上限 C_cap（0.99 / 1.00）
  6. 里程碑跨多阈值、不重复发、下降不发、100% 不在普通表
  7. 衰减精确到点（第 20000 tick 精确等于目标，任意幅度同窗长）
  8. 归一化对照表（α=0.6，V0×η=256，与用户已验算数值对齐）
  9. simulate_b 端到端（行数、单调、上界、输出公式、转移态取值域）

做法：被测模块**只调用不修改**；数值断言区分「规格写明的精确值」（assertEqual）
与「用户验算的数值」（带容差的 assertNear），避免把浮点噪声当成缺陷。

运行: python tools/test_energy_economy.py -v
"""

import io
import os
import sys
import unittest
from contextlib import redirect_stdout

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from simulate_energy_economy import (  # noqa: E402
    DECAY_TICKS,
    MILESTONES,
    PARAMS_A,
    a_bandwidth,
    a_tick,
    b_contact_cap,
    b_decay_value,
    b_output,
    b_q_actual,
    b_r_up,
    b_target_contact,
    clamp01,
    milestones_crossed,
    simulate_b,
    verify_against_java,
)

# 模型 B 的燃料档位 → 目标联系度映射（与模拟器 stage_c/stage_a 使用的一致）
FUEL_MAP = {1: 0.30, 2: 0.50, 3: 0.75, 4: 0.95}

# 归一化基线：V0 × η = 模型 A 的满联系输出
V0_ETA = PARAMS_A["max_ae_per_tick"]
ALPHA = 0.6

TRANSITION_MODES = {"up", "down", "steady"}


class Base(unittest.TestCase):
    """统一断言风格（对齐 tools/test_dag_rules.py）。"""

    def assertHas(self, container, member, msg=""):
        self.assertIn(member, container,
                      msg or f"应包含 {member!r}，实际 {container!r}")

    def assertNotHas(self, container, member, msg=""):
        self.assertNotIn(member, container,
                         msg or f"不应包含 {member!r}，实际 {container!r}")

    def assertNear(self, got, want, delta=1e-9, msg=""):
        self.assertLessEqual(
            abs(got - want), delta,
            msg or f"期望 {got} ≈ {want}（容差 {delta}，实差 {abs(got - want)}）")

    def assertMonoNonDecreasing(self, values, msg=""):
        """逐项检查 x[i] <= x[i+1]，用于「提升指标不会让收益变慢」类约束。"""
        for prev, cur in zip(values, values[1:]):
            self.assertLessEqual(prev, cur,
                                 msg or f"序列应单调不减，实际 {values}")

    def assertMonoNonIncreasing(self, values, msg=""):
        for prev, cur in zip(values, values[1:]):
            self.assertGreaterEqual(prev, cur,
                                    msg or f"序列应单调不增，实际 {values}")


# ---------------------------------------------------------------------------
# 1. 模型 A 与 Java 一致（CoreMathTest 向量 + 独立边界）
# ---------------------------------------------------------------------------
class TestModelAMatchesJava(Base):
    """约束：模型 A 必须逐行复刻 CoreMath.tick()，否则「旧模型有问题」的结论不可信。"""

    def test_verify_against_java_all_vectors(self):
        """CoreMathTest 里已通过的 15 条精确向量，verify_against_java() 必须全部对上。"""
        buf = io.StringIO()
        with redirect_stdout(buf):
            ok = verify_against_java()
        self.assertTrue(ok, "模型 A 与 Java 交叉验证失败：\n" + buf.getvalue())

    def test_bandwidth_level_3(self):
        """bandwidth() = base + perLevel*level：base=1/perLevel=1 时 3 级 = 4.0。"""
        p = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=1.0)
        self.assertEqual(4.0, a_bandwidth(p, 3))

    def test_bandwidth_negative_level_counts_as_zero(self):
        """负等级必须夹到 0 级（1.0），不能给出小于基础带宽的值。"""
        p = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=1.0)
        self.assertEqual(1.0, a_bandwidth(p, -5))

    def test_bandwidth_never_negative(self):
        """base=perLevel=0 时带宽 = 0.0，且不允许变成负数。"""
        p = dict(PARAMS_A, bandwidth_base=0.0, bandwidth_per_level=0.0)
        self.assertEqual(0.0, a_bandwidth(p, 3))
        self.assertEqual(0.0, a_bandwidth(p, 0))
        self.assertEqual(0.0, a_bandwidth(p, -2))

    def test_clamp01_nan_is_zero(self):
        """NaN 必须被夹成 0（NaN 比较恒假，若漏判会污染整条联系度链）。"""
        self.assertEqual(0.0, clamp01(float("nan")))
        # 对照：正无穷走「>1 → 1.0」分支，负数走「<=0 → 0.0」分支
        self.assertEqual(1.0, clamp01(float("inf")))
        self.assertEqual(0.0, clamp01(float("-inf")))

    def test_ema_window_5(self):
        """EMA 权重 k=1/window：window=5, ema=5, consumed=3 → 5*0.8+3*0.2 = 4.6。"""
        p = dict(PARAMS_A, ema_window_ticks=5)
        _contact, ema, _ratio, _ae, _waste = a_tick((0.0, 5.0, 0, 0), 3, p)
        self.assertNear(ema, 4.6, delta=1e-12)

    def test_contact_clamped_when_consumed_astronomical(self):
        """天文级吞噬量不能让 contact 超 1.0（speedRatio=1，增益也必须被夹住）。"""
        contact, _ema, ratio, _ae, _waste = a_tick((0.0, 0.0, 0, 0), 1e30, PARAMS_A)
        self.assertLessEqual(contact, 1.0, f"contact={contact} 超过 1.0")
        self.assertEqual(1.0, contact)
        self.assertNear(ratio, 1.0, delta=1e-12)


# ---------------------------------------------------------------------------
# 2. 升带宽不掉联系增长
# ---------------------------------------------------------------------------
class TestRaiseBandwidthDoesNotSlowGrowth(Base):
    """约束：Q2 > Q1 ⇒ R_up(Q2) >= R_up(Q1)，修复旧模型「带宽翻倍收益减半」缺陷。"""

    def test_r_up_monotonic_for_all_kinds(self):
        """linear / sublinear / saturating 三种候选都必须对 Q 单调不减。"""
        qs = [0.5, 1, 2, 4, 8, 16, 32, 64]
        for kind in ("linear", "sublinear", "saturating"):
            with self.subTest(kind=kind):
                rs = [b_r_up(kind, q, q_ref=4.0, r0=1e-4, beta=0.6, r_max=1e-4)
                      for q in qs]
                self.assertMonoNonDecreasing(rs, f"R_up[{kind}] 对 Q 非单调：{rs}")

    def test_r_up_zero_supply_is_zero(self):
        """零供料零增长：Q=0 时三种候选都必须返回 0.0（不能靠 base 项发电）。"""
        for kind in ("linear", "sublinear", "saturating"):
            with self.subTest(kind=kind):
                self.assertEqual(
                    0.0, b_r_up(kind, 0, q_ref=4.0, r0=1e-4, beta=0.6, r_max=1e-4))
                self.assertEqual(
                    0.0, b_r_up(kind, -5, q_ref=4.0, r0=1e-4, beta=0.6, r_max=1e-4))

    def test_r_up_unknown_kind_rejected(self):
        """未知候选形式必须报错，不能静默返回 0（否则扫描会得到一个假结论）。"""
        with self.assertRaises(ValueError):
            b_r_up("quadratic", 4, q_ref=4.0, r0=1e-4)


# ---------------------------------------------------------------------------
# 3. C=0 ⇒ P=0（无加法项）
# ---------------------------------------------------------------------------
class TestNoOutputWithoutContact(Base):
    """约束：P_X = V0*C^α*η*K_X，没有 baseAePerTick 加法项。"""

    def test_zero_contact_zero_output(self):
        """C=0 时无论 V0 多大都必须产出 0（旧模型在此产 1 AE/t）。"""
        self.assertEqual(0.0, b_output(0.0, v0=1e6, alpha=0.6, eta=1.0, k_x=1.0))

    def test_negative_contact_zero_output(self):
        """负联系度（异常状态）也返回 0，不能因负指数算出负数或复数。"""
        self.assertEqual(0.0, b_output(-0.25, v0=1e6, alpha=0.6, eta=1.0, k_x=1.0))

    def test_full_contact_normalized(self):
        """满联系时输出 = V0×η×K = 256×1×1 = 256（归一化对照的基点）。"""
        self.assertEqual(256.0, b_output(1.0, 256, 0.6, 1.0, 1.0))

    def test_doubling_eta_doubles_output(self):
        """η 只以倍率出现：η 翻倍则输出翻倍，不加任何常数项。"""
        base = b_output(0.5, 256, 0.6, 1.0, 1.0)
        self.assertNear(b_output(0.5, 256, 0.6, 2.0, 1.0), base * 2.0, delta=1e-9)


# ---------------------------------------------------------------------------
# 4. 两轴正交
# ---------------------------------------------------------------------------
class TestTwoAxesOrthogonal(Base):
    """约束：吞吐只改增长斜率，燃料只改目标上限，两者不互相替代（§1.1）。"""

    def test_q_actual_is_min_of_supply_and_throughput(self):
        """Q_actual = min(Q_supply, Q_throughput)，库存量不参与。"""
        self.assertEqual(4.0, b_q_actual(64, 4))
        self.assertEqual(64.0, b_q_actual(64, 1000))
        self.assertEqual(0.0, b_q_actual(-1, 4))

    def test_fuel_up_raises_target(self):
        """升燃料改目标上限：Tier3 的目标联系度必须高于 Tier1。"""
        self.assertGreater(b_target_contact(3, FUEL_MAP),
                           b_target_contact(1, FUEL_MAP))

    def test_throughput_does_not_change_target(self):
        """升吞吐不改目标上限：同一 fuel_tier 下，Tier3 在任意吞吐都给出同一 target。"""
        targets = set()
        for q in (1, 2, 8, 64):
            rows = simulate_b(alpha=ALPHA, v0=V0_ETA, eta=1.0, fuel_map=FUEL_MAP,
                              fuel_tier=3, q_supply=64, q_throughput=q,
                              r_up_kind="sublinear", q_ref=4.0, r0=2e-5,
                              ticks=5)
            targets.add(rows[0]["target_contact"])
        self.assertEqual({0.75}, targets,
                         f"吞吐改变了目标上限：{sorted(targets)}")

    def test_fuel_does_not_change_growth_slope(self):
        """升燃料不改增长斜率：相同吞吐下，Tier1 与 Tier4 的 contact 轨迹逐 tick 相同。"""
        common = dict(alpha=ALPHA, v0=V0_ETA, eta=1.0, fuel_map=FUEL_MAP,
                      q_supply=64, q_throughput=8,
                      r_up_kind="sublinear", q_ref=4.0, r0=2e-5, ticks=10)
        tier1 = simulate_b(fuel_tier=1, **common)
        tier4 = simulate_b(fuel_tier=4, **common)
        # 目标分别是 0.30 / 0.95，早期远未触顶，轨迹必须完全一致
        for a, b in zip(tier1, tier4):
            self.assertEqual(a["contact"], b["contact"],
                             f"t={a['t']} 燃料档位改变了增长斜率："
                             f"{a['contact']} vs {b['contact']}")
        self.assertLess(tier1[0]["contact"], 0.30)   # 确认未触顶，比较有意义


# ---------------------------------------------------------------------------
# 5. 时代上限 C_cap
# ---------------------------------------------------------------------------
class TestEraCap(Base):
    """约束：时代Ⅱ 终局节点未解锁时，燃料映射最高只能到 99%（§2.4）。"""

    def test_cap_locked(self):
        """未解锁终局节点 ⇒ cap = 0.99。"""
        self.assertEqual(0.99, b_contact_cap(False))

    def test_cap_open(self):
        """已解锁终局节点 ⇒ cap = 1.00。"""
        self.assertEqual(1.0, b_contact_cap(True))

    def test_target_pressed_by_locked_cap(self):
        """燃料映射给 1.0 也必须被 cap 压到 0.99，绕过不了时代边界。"""
        self.assertEqual(0.99, b_target_contact(4, {4: 1.0}, cap=0.99))

    def test_target_not_pressed_when_cap_open(self):
        """终局节点解锁后，同一映射给出 1.0 不再被压制。"""
        self.assertEqual(1.0, b_target_contact(4, {4: 1.0}, cap=1.0))

    def test_unknown_tier_targets_zero(self):
        """映射里没有的档位目标为 0（不擅自用最高档兜底，§6.1）。"""
        self.assertEqual(0.0, b_target_contact(9, {4: 1.0}, cap=1.0))


# ---------------------------------------------------------------------------
# 6. 里程碑跨多阈值
# ---------------------------------------------------------------------------
class TestMilestones(Base):
    """约束：按【实际】联系度判定，一次可跨多个阈值，永久不重复，下降不发（§4）。"""

    def test_cross_two_thresholds(self):
        """8% → 27% 必须同时发出 10% 与 25%，且【不发】50%。"""
        newly, claimed = milestones_crossed(8, 27, set())
        self.assertEqual([10, 25], newly)
        self.assertNotHas(claimed, 50)

    def test_no_duplicate_award(self):
        """已经领过的 10% 不重复发：8% → 27%（10 已领）只新发 25%。"""
        newly, claimed = milestones_crossed(8, 27, {10})
        self.assertEqual([25], newly)
        self.assertHas(claimed, 10)

    def test_decrease_awards_nothing(self):
        """联系度下降不发奖，也不清空历史领取记录（永久性，§4.3）。"""
        newly, claimed = milestones_crossed(50, 8, set())
        self.assertEqual([], newly)
        self.assertEqual(set(), claimed)

    def test_decrease_keeps_claimed_history(self):
        """下降时已领取集合原样保留，回落后不用重领。"""
        newly, claimed = milestones_crossed(50, 8, {10, 25, 50})
        self.assertEqual([], newly)
        self.assertEqual({10, 25, 50}, claimed)

    def test_full_sweep_excludes_100(self):
        """0% → 100% 一次跨完全部 9 个普通阈值，且【不含 100】。"""
        newly, claimed = milestones_crossed(0, 100, set())
        self.assertEqual([10, 25, 50, 60, 70, 80, 90, 95, 99], newly)
        self.assertEqual(9, len(newly))
        self.assertNotHas(claimed, 100)

    def test_100_not_a_milestone(self):
        """100% 不属于普通里程碑表，由时代Ⅱ 终局节点单独控制。"""
        self.assertNotHas(MILESTONES, 100)
        self.assertEqual(
            [10, 25, 50, 60, 70, 80, 90, 95, 99], MILESTONES)

    def test_input_set_not_mutated(self):
        """传入的 claimed 集合不被原地改写（避免调用方状态被隐式污染）。"""
        original = {10}
        milestones_crossed(0, 100, original)
        self.assertEqual({10}, original)


# ---------------------------------------------------------------------------
# 7. 衰减精确到点
# ---------------------------------------------------------------------------
class TestDecayPrecision(Base):
    """约束：下降固定 20000 tick 线性，且第 20000 tick 精确等于目标（§3.3）。"""

    def test_not_reached_at_19999(self):
        """第 19999 tick 仍未到目标，差值必须明显大于浮点噪声。"""
        v = b_decay_value(0.8, 0.2, 19999)
        self.assertGreater(abs(v - 0.2), 1e-6)

    def test_exact_at_20000(self):
        """第 20000 tick 必须【精确等值】返回目标（assertEqual，不是近似）。"""
        self.assertEqual(0.2, b_decay_value(0.8, 0.2, DECAY_TICKS))

    def test_exact_beyond_20000(self):
        """超出 20000 tick 仍等于目标，不能继续往下穿。"""
        self.assertEqual(0.2, b_decay_value(0.8, 0.2, 25000))

    def test_span_length_independent_of_amplitude(self):
        """任意幅度都是 20000 tick：1.0 → 0.0 在 10000 tick 时正好 0.5。"""
        self.assertEqual(0.5, b_decay_value(1.0, 0.0, 10000))
        self.assertEqual(0.0, b_decay_value(1.0, 0.0, DECAY_TICKS))

    def test_partial_value_is_linear(self):
        """中间值按线性插值：每 5000 tick 走 1/4 幅度。"""
        self.assertNear(b_decay_value(1.0, 0.0, 5000), 0.75, delta=1e-12)
        self.assertNear(b_decay_value(1.0, 0.0, 15000), 0.25, delta=1e-12)


# ---------------------------------------------------------------------------
# 8. 归一化对照（用户已验算的表）
# ---------------------------------------------------------------------------
class TestNormalizedCurveTable(Base):
    """约束：V0×η=P_A,max=256 后，新模型 α=0.6 的曲线值必须与已验算表一致（§9.3）。"""

    def test_quarter_contact(self):
        """25% 联系：新模型 111.43（旧模型 16.94，6.6×）。"""
        self.assertNear(b_output(0.25, 256, 0.6, 1.0, 1.0), 111.43, delta=0.01)

    def test_half_contact(self):
        """50% 联系：新模型 168.90（旧模型 64.75，2.6×）。"""
        self.assertNear(b_output(0.50, 256, 0.6, 1.0, 1.0), 168.90, delta=0.01)

    def test_full_contact(self):
        """100% 联系：两者相同，都是 256.0（归一化保证）。"""
        self.assertEqual(256.0, b_output(1.00, 256, 0.6, 1.0, 1.0))

    def test_legacy_curve_same_point(self):
        """旧模型同点：1 + 255×0.25² ≈ 16.94（前慢后快的证据）。"""
        self.assertNear(1 + 255 * 0.25 ** 2, 16.94, delta=0.01)

    def test_new_model_ahead_of_legacy_in_middle(self):
        """中段差距来源是曲线形状：同一归一化下新模型在中低联系明显更高。"""
        for c in (0.10, 0.25, 0.50, 0.75):
            with self.subTest(contact=c):
                new = b_output(c, 256, 0.6, 1.0, 1.0)
                old = 1 + 255 * c ** 2
                self.assertGreater(new, old, f"c={c}: new={new} old={old}")
        # 0% 处旧模型有 1 AE/t 空载发电，新模型必须为 0
        self.assertEqual(0.0, b_output(0.0, 256, 0.6, 1.0, 1.0))
        self.assertNear(1 + 255 * 0.0 ** 2, 1.0, delta=1e-12)


# ---------------------------------------------------------------------------
# 9. simulate_b 端到端
# ---------------------------------------------------------------------------
class TestSimulateEndToEnd(Base):
    """约束：逐 tick 记录必须与单步公式自洽，状态机取值域封闭。"""

    TICKS = 2000
    PARAMS = dict(alpha=ALPHA, v0=V0_ETA, eta=1.0, fuel_map=FUEL_MAP,
                  fuel_tier=3, q_supply=64, q_throughput=8,
                  r_up_kind="sublinear", q_ref=4.0, r0=2e-5, ticks=TICKS)

    @classmethod
    def setUpClass(cls):
        cls.rows = simulate_b(**cls.PARAMS)

    def test_row_count(self):
        """ticks=2000 ⇒ 正好 2000 行，t 从 0 递增到 1999。"""
        self.assertEqual(self.TICKS, len(self.rows))
        self.assertEqual(0, self.rows[0]["t"])
        self.assertEqual(self.TICKS - 1, self.rows[-1]["t"])

    def test_contact_monotone_non_decreasing(self):
        """供料充足且 target > 0 时 contact 单调不减（上升段不该有回退）。"""
        self.assertGreater(self.rows[0]["target_contact"], 0.0)
        self.assertMonoNonDecreasing([r["contact"] for r in self.rows])

    def test_contact_never_above_target(self):
        """contact 不得超过 target（min(target, ...) 的上界必须生效）。"""
        for r in self.rows:
            self.assertLessEqual(r["contact"], r["target_contact"] + 1e-12,
                                 f"t={r['t']} contact={r['contact']}")

    def test_output_matches_formula(self):
        """每行 P_AE 必须等于 b_output(该行 contact, V0, α, η, 1.0)，P_FE 是其 2 倍。"""
        for r in self.rows:
            want = b_output(r["contact"], V0_ETA, ALPHA, 1.0, 1.0)
            self.assertNear(r["P_AE"], want, delta=1e-9,
                            msg=f"t={r['t']} P_AE={r['P_AE']} 期望 {want}")
            self.assertNear(r["P_FE"], want * 2.0, delta=1e-9,
                            msg=f"t={r['t']} P_FE 应为 P_AE 的 K_FE=2 倍")

    def test_transition_mode_domain(self):
        """transition_mode 只能取 up / down / steady，不允许出现未定义状态。"""
        modes = {r["transition_mode"] for r in self.rows}
        self.assertTrue(modes.issubset(TRANSITION_MODES),
                        f"出现未定义状态：{sorted(modes - TRANSITION_MODES)}")
        self.assertHas(modes, "up")   # 全程上升场景，至少要有 up

    def test_contact_strictly_grows_before_target(self):
        """远未触顶时每 tick 的增量等于 R_up(q_actual)，即上升由吞吐驱动。"""
        rate = b_r_up("sublinear", b_q_actual(64, 8), 4.0, 2e-5, 0.6)
        first, second = self.rows[0], self.rows[1]
        self.assertNear(second["contact"] - first["contact"], rate, delta=1e-12)
        self.assertLess(second["contact"], self.rows[0]["target_contact"])

    def test_no_award_when_contact_stays_low(self):
        """2000 tick 内未跨过任何阈值 ⇒ claimed 为空（不能提前发奖）。"""
        self.assertLess(self.rows[-1]["contact"], 0.10)
        self.assertEqual("", self.rows[-1]["claimed_milestones"])


if __name__ == "__main__":
    unittest.main(verbosity=2)
