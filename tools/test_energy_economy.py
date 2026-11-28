"""
能源经济模拟器单元测试（2026-11-28 改版后）。

改版要点：
  · R_up 是**常数**（0.005/tick），不再随吞吐变化
  · 联系度上限 = 双曲饱和 F(E)，E = Q_actual × V_fuel
  · 下降固定 20000 tick

用法: python tools/test_energy_economy.py -v
"""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from simulate_energy_economy import (   # noqa: E402
    PARAMS_A, EPS, R_UP, E_REF_DEFAULT, DECAY_TICKS, TICKS_PER_SECOND, MILESTONES,
    a_tick, a_bandwidth, clamp01,
    b_q_actual, b_effective_input, b_target_contact, b_r_up, b_decay_value,
    b_output, b_contact_cap, milestones_crossed, simulate_b,
    verify_against_java,
)


class Base(unittest.TestCase):
    def assertNear(self, got, want, tol=1e-9, msg=""):
        self.assertLess(abs(got - want), tol, msg or f"got={got} want={want}")

    def assertMonoNonDecreasing(self, values, msg=""):
        for i in range(len(values) - 1):
            self.assertLessEqual(values[i], values[i + 1],
                                 msg or f"非单调：{values}")


# ---------------------------------------------------------------------------
# 1. 模型 A 交叉验证（不能因为改版就丢掉这个基线）
# ---------------------------------------------------------------------------

class TestModelA(Base):
    """模型 A 必须仍然与现有 CoreMath 一致——改版只动模型 B。"""

    def test_verify_against_java(self):
        self.assertTrue(verify_against_java(), "模型 A 与 CoreMath 不一致")

    def test_bandwidth(self):
        p = dict(PARAMS_A, bandwidth_base=1.0, bandwidth_per_level=1.0)
        self.assertNear(a_bandwidth(p, 3), 4.0)
        self.assertNear(a_bandwidth(p, -5), 1.0, msg="负等级等同 0 级")

    def test_clamp01_nan(self):
        self.assertEqual(clamp01(float("nan")), 0.0)
        self.assertEqual(clamp01(float("inf")), 1.0)

    def test_ema(self):
        p = dict(PARAMS_A, ema_window_ticks=5, contact_decay_per_tick=0.0)
        _c, ema, _s, _a, _w = a_tick((0.0, 5.0, 0, 0), 3, p)
        self.assertNear(ema, 4.6)


# ---------------------------------------------------------------------------
# 2. R_up 是常数（改版核心）
# ---------------------------------------------------------------------------

class TestRUpIsConstant(Base):
    """用户裁决：「联系度提升速度不是可选升级，是定好的。」"""

    def test_is_constant(self):
        self.assertEqual(b_r_up(), 0.005)

    def test_full_amplitude_within_200_ticks(self):
        """满幅度 0→1.0 必须在 200 tick（10 秒）内完成。"""
        ticks = 1.0 / b_r_up()
        self.assertLessEqual(ticks, 200, "突破 10 秒上限")
        self.assertNear(ticks, 200, msg="恰好 200 tick")

    def test_independent_of_anything(self):
        """它不接受任何参数——不存在「随吞吐变化」的可能。"""
        import inspect
        sig = inspect.signature(b_r_up)
        self.assertEqual(len(sig.parameters), 0,
                         "R_up 不应有任何参数（它不是升级项）")

    def test_asymmetry_ratio(self):
        """上升 200 tick vs 下降 20000 tick = 100:1。"""
        rise = 1.0 / b_r_up()
        self.assertEqual(int(DECAY_TICKS / rise), 100)


# ---------------------------------------------------------------------------
# 3. 有效输入 E = Q × V（改版核心）
# ---------------------------------------------------------------------------

class TestEffectiveInput(Base):
    """用户裁决：「1 秒吞 10 个普通物品和 1 秒吞 10 个高级物品能一样吗？」"""

    def test_is_product_not_min(self):
        """必须是乘积，不是取小。"""
        self.assertEqual(b_effective_input(10, 16), 160.0)

    def test_equivalence(self):
        """10 个/t × V=16  等价于  160 个/t × V=1。"""
        self.assertEqual(b_effective_input(10, 16), b_effective_input(160, 1))

    def test_zero_throughput(self):
        self.assertEqual(b_effective_input(0, 16), 0.0)

    def test_zero_quality(self):
        self.assertEqual(b_effective_input(10, 0), 0.0)

    def test_quality_matters(self):
        """同吞吐下，V=16 的有效输入是 V=1 的 16 倍。"""
        self.assertEqual(b_effective_input(10, 16), 16 * b_effective_input(10, 1))

    def test_throughput_matters(self):
        """同品质下，吞吐翻倍有效输入翻倍。"""
        self.assertEqual(b_effective_input(20, 4), 2 * b_effective_input(10, 4))


# ---------------------------------------------------------------------------
# 4. 双曲饱和
# ---------------------------------------------------------------------------

class TestHyperbolicSaturation(Base):
    def test_zero_input_zero_contact(self):
        self.assertEqual(b_target_contact(0.0), 0.0)

    def test_half_at_eref(self):
        self.assertNear(b_target_contact(E_REF_DEFAULT), 0.5)

    def test_never_exceeds_one(self):
        self.assertLess(b_target_contact(1e12), 1.0)

    def test_monotonic(self):
        vals = [b_target_contact(e) for e in [1, 10, 100, 1000, 10000]]
        self.assertMonoNonDecreasing(vals)

    def test_early_steep(self):
        """前半段收益高于后半段（双曲性质）。"""
        c1 = b_target_contact(10) - b_target_contact(0)
        c2 = b_target_contact(1000) - b_target_contact(990)
        self.assertGreater(c1, c2)

    def test_negative_safe(self):
        self.assertEqual(b_target_contact(-5), 0.0)


# ---------------------------------------------------------------------------
# 5. 时代上限
# ---------------------------------------------------------------------------

class TestEraCap(Base):
    def test_cap_values(self):
        self.assertEqual(b_contact_cap(False), 0.99)
        self.assertEqual(b_contact_cap(True), 1.0)

    def test_cap_enforced(self):
        self.assertEqual(b_target_contact(1e12, cap=0.99), 0.99)


# ---------------------------------------------------------------------------
# 6. 下降
# ---------------------------------------------------------------------------

class TestDecay(Base):
    def test_exact_at_20000(self):
        """第 20000 tick 必须【精确】等于目标（不能有浮点残差）。"""
        self.assertEqual(b_decay_value(0.8, 0.2, DECAY_TICKS), 0.2)

    def test_not_yet_at_19999(self):
        self.assertGreater(abs(b_decay_value(0.8, 0.2, 19999) - 0.2), 1e-6)

    def test_linear_midpoint(self):
        self.assertNear(b_decay_value(1.0, 0.0, 10000), 0.5)

    def test_overshoot_safe(self):
        self.assertEqual(b_decay_value(0.8, 0.2, 50000), 0.2)


# ---------------------------------------------------------------------------
# 7. 能源输出
# ---------------------------------------------------------------------------

class TestOutput(Base):
    def test_zero_contact_zero_power(self):
        """C=0 ⇒ P=0（无加法基础项）。"""
        self.assertEqual(b_output(0.0, 1e6, 0.6, 1.0, 1.0), 0.0)

    def test_fe_is_double_ae(self):
        ae = b_output(0.5, 256, 0.6, 1.0, 1.0)
        fe = b_output(0.5, 256, 0.6, 1.0, 2.0)
        self.assertNear(fe, 2 * ae)

    def test_normalized_full(self):
        self.assertNear(b_output(1.0, 256, 0.6, 1.0, 1.0), 256.0)


# ---------------------------------------------------------------------------
# 8. 里程碑
# ---------------------------------------------------------------------------

class TestMilestones(Base):
    def test_multi_threshold(self):
        newly, claimed = milestones_crossed(8, 27, set())
        self.assertEqual(newly, [10, 25])

    def test_no_repeat(self):
        _n, claimed = milestones_crossed(8, 27, set())
        newly, _ = milestones_crossed(27, 30, claimed)
        self.assertEqual(newly, [])

    def test_no_award_on_fall(self):
        newly, _ = milestones_crossed(50, 8, set())
        self.assertEqual(newly, [])

    def test_100_not_in_list(self):
        self.assertNotIn(100, MILESTONES)
        _newly, claimed = milestones_crossed(0, 100, set())
        self.assertNotIn(100, claimed)
        self.assertEqual(len(claimed), 9)


# ---------------------------------------------------------------------------
# 9. 吞吐瓶颈
# ---------------------------------------------------------------------------

class TestThroughputBottleneck(Base):
    def test_min_of_supply_and_throughput(self):
        self.assertEqual(b_q_actual(2, 64), 2)
        self.assertEqual(b_q_actual(64, 8), 8)

    def test_low_supply_makes_throughput_useless(self):
        """供料 1 时，吞吐 1→64 的 q_actual 恒为 1。"""
        vals = [b_q_actual(1, q) for q in [1, 4, 16, 64]]
        self.assertEqual(len(set(vals)), 1, f"应全部相同：{vals}")
        self.assertEqual(vals[0], 1)


# ---------------------------------------------------------------------------
# 10. 端到端
# ---------------------------------------------------------------------------

class TestSimulateEndToEnd(Base):
    def test_row_count(self):
        rows = simulate_b(alpha=0.6, v0=256, eta=1.0,
                          fuel_map={1: 1.0}, fuel_tier=1,
                          q_supply=64, q_throughput=16, ticks=2000)
        self.assertEqual(len(rows), 2000)

    def test_reaches_target_fast(self):
        """上升是常数 0.005，50% 目标应在 100 tick（5 秒）内达到。"""
        rows = simulate_b(alpha=0.6, v0=256, eta=1.0,
                          fuel_map={1: 16.0}, fuel_tier=1,
                          q_supply=64, q_throughput=10, ticks=500)
        target = rows[0]["target_contact"]
        hit = next((r["t"] for r in rows if r["contact"] >= target - 1e-9), None)
        self.assertIsNotNone(hit, "应能达到目标")
        self.assertLessEqual(hit, 200, f"应在 200 tick 内，实际 {hit}")

    def test_contact_never_above_target(self):
        rows = simulate_b(alpha=0.6, v0=256, eta=1.0,
                          fuel_map={1: 4.0}, fuel_tier=1,
                          q_supply=64, q_throughput=8, ticks=1000)
        target = rows[0]["target_contact"]
        for r in rows:
            self.assertLessEqual(r["contact"], target + 1e-9)

    def test_output_matches_formula(self):
        rows = simulate_b(alpha=0.6, v0=256, eta=1.0,
                          fuel_map={1: 4.0}, fuel_tier=1,
                          q_supply=64, q_throughput=8, ticks=300)
        for r in rows[:50]:
            expect = b_output(r["contact"], 256, 0.6, 1.0, 1.0)
            self.assertNear(r["P_AE"], expect)

    def test_transition_mode_domain(self):
        rows = simulate_b(alpha=0.6, v0=256, eta=1.0,
                          fuel_map={1: 4.0}, fuel_tier=1,
                          q_supply=64, q_throughput=8, ticks=300)
        for r in rows:
            self.assertIn(r["transition_mode"], {"up", "down", "steady"})


if __name__ == "__main__":
    unittest.main(verbosity=2)
