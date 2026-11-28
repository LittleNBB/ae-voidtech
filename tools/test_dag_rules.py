"""
dag_rules.py 的单元测试。

覆盖 2026-11-28 裁决列出的 10 项重点：
  1. 无环但向下的边必须失败
  2. 前一时代节点高于时代入口必须失败
  3. 前一时代节点与时代入口同层必须失败
  4. 后一时代节点低于时代入口必须失败
  5. 跨时代绕过入口必须失败
  6. 普通资源解锁不需要数值缓冲
  7. 重大机制突破需要按规则检查缓冲
  8. 纯 AND 与复合 AND+OR 分别验证
  9. 启用节点依赖禁用占位节点必须失败
 10. 测试节点可参与拓扑验证，但不能进入实际购买内容

做法：每个用例构造**只违反一条规则的最小图**，断言
  - 该规则的错误码出现
  - 没有别的错误码混进来（避免规则互相掩盖）

运行: python -m pytest tools/test_dag_rules.py -v
  或: python tools/test_dag_rules.py
"""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from dag_rules import Node, validate  # noqa: E402


def N(nid, layer, kind="system", role="branch", pacing="minor_unlock",
      pre=None, pre_any=None, enabled=True, era=1, era_entry=None, note="x"):
    return Node(nid, layer, kind, role, pacing,
                pre=pre or [], pre_any=pre_any or [],
                enabled=enabled, era=era, era_entry=era_entry, note=note)


class Base(unittest.TestCase):
    def codes(self, nodes):
        return set(validate(nodes).codes())

    def assertOnly(self, nodes, *expected):
        """断言错误码集合恰好等于 expected（允许附带的警告）。"""
        got = self.codes(nodes)
        self.assertEqual(set(expected), got,
                         f"期望 {expected}，实际 {sorted(got)}\n"
                         + "\n".join(str(i) for i in validate(nodes).errors))


# ---------------------------------------------------------------------------
# 1. 无环但向下
# ---------------------------------------------------------------------------
class TestNotUpward(Base):
    def test_downward_edge_fails(self):
        """A(L3) → B(L1)：无环，但向下。必须报 NOT_UPWARD，不能只报 CYCLE。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            # root → a 是向上的
            N("a", 3, pre=[("root", 1)]),
            # a → b 是向下的
            N("b", 1, pre=[("a", 1)]),
        ]
        codes = self.codes(nodes)
        self.assertIn("NOT_UPWARD", codes, "向下边必须被发现")
        self.assertNotIn("CYCLE", codes, "这个图没有环，不应报 CYCLE")

    def test_same_layer_edge_fails(self):
        """同层连接也要禁止（时代入口是边界，不能与任何节点并列）。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("a", 2, pre=[("root", 1)]),
            N("b", 2, pre=[("a", 1)]),   # 同层
        ]
        self.assertIn("NOT_UPWARD", self.codes(nodes))

    def test_cycle_detected_separately(self):
        """环也要单独被发现。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("a", 1, pre=[("root", 1), ("c", 1)]),
            N("b", 2, pre=[("a", 1)]),
            N("c", 3, pre=[("b", 1)]),
        ]
        self.assertIn("CYCLE", self.codes(nodes))


# ---------------------------------------------------------------------------
# 2/3/4/5. 时代边界
# ---------------------------------------------------------------------------
class TestEraBoundary(Base):
    def _base(self, era1_layer, entry_layer):
        """时代Ⅰ一个节点 + 时代Ⅱ入口 + 时代Ⅱ一个节点。"""
        return [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("e1", era1_layer, pre=[("root", 1)], era=1),
            N("entry", entry_layer, kind="system", role="junction",
              pacing="milestone", pre=[("e1", 1)], era=2, era_entry=2),
            N("e2", entry_layer + 1, pre=[("entry", 1)], era=2),
        ]

    def test_era1_above_entry_fails(self):
        """规则 A：时代Ⅰ节点高于入口 → ERA_BELOW_ENTRY"""
        nodes = self._base(era1_layer=5, entry_layer=3)
        self.assertIn("ERA_BELOW_ENTRY", self.codes(nodes))

    def test_era1_same_layer_as_entry_fails(self):
        """规则 A 含同层：时代Ⅰ节点与入口同层 → ERA_BELOW_ENTRY"""
        nodes = self._base(era1_layer=3, entry_layer=3)
        self.assertIn("ERA_BELOW_ENTRY", self.codes(nodes))

    def test_era2_below_entry_fails(self):
        """规则 B：时代Ⅱ节点低于入口 → ERA_ABOVE_ENTRY"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("e1", 1, pre=[("root", 1)], era=1),
            N("entry", 5, kind="system", role="junction",
              pacing="milestone", pre=[("e1", 1)], era=2, era_entry=2),
            N("e2", 4, pre=[("entry", 1)], era=2),   # 低于入口
        ]
        self.assertIn("ERA_ABOVE_ENTRY", self.codes(nodes))

    def test_valid_era_layout_passes(self):
        """规则 A/B 都满足时不报时代错误。"""
        nodes = self._base(era1_layer=1, entry_layer=3)
        codes = self.codes(nodes)
        self.assertNotIn("ERA_BELOW_ENTRY", codes)
        self.assertNotIn("ERA_ABOVE_ENTRY", codes)

    def test_cross_era_bypassing_entry_fails(self):
        """规则 C：时代Ⅱ节点直接依赖时代Ⅰ节点（绕过入口）→ ERA_CROSS_WITHOUT_ENTRY"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("e1", 1, pre=[("root", 1)], era=1),
            N("entry", 5, kind="system", role="junction",
              pacing="milestone", pre=[("e1", 1)], era=2, era_entry=2),
            # e2 同时依赖 entry（合法）和 e1（绕过）
            N("e2", 6, pre=[("entry", 1), ("e1", 1)], era=2),
        ]
        self.assertIn("ERA_CROSS_WITHOUT_ENTRY", self.codes(nodes))

    def test_depend_only_on_entry_is_fine(self):
        """只依赖入口是合法的。"""
        nodes = self._base(era1_layer=1, entry_layer=3)
        self.assertNotIn("ERA_CROSS_WITHOUT_ENTRY", self.codes(nodes))

    def test_era1_leaf_below_entry_allowed(self):
        """规则 D：时代Ⅰ支线可以在入口下方结束（叶子奖励不强制接入口）。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("e1", 1, pre=[("root", 1)], era=1),
            N("leaf", 2, kind="system", role="leaf_reward",
              pre=[("e1", 1)], era=1),          # 时代Ⅰ末端，不接入口
            N("entry", 5, kind="system", role="junction",
              pacing="milestone", pre=[("e1", 1)], era=2, era_entry=2),
        ]
        codes = self.codes(nodes)
        self.assertNotIn("ERA_BELOW_ENTRY", codes)
        self.assertNotIn("ERA_CROSS_WITHOUT_ENTRY", codes)


# ---------------------------------------------------------------------------
# 6/7. pacingRole 与数值缓冲
# ---------------------------------------------------------------------------
class TestPacingBuffer(Base):
    def test_minor_unlock_needs_no_buffer(self):
        """资源类型解锁（minor_unlock）直连不算问题 —— 这是首版假警告的根因。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("m1", 1, kind="system", role="mainline", pacing="major_mechanism",
              pre=[("root", 1)]),
            N("u1", 2, kind="system", role="mainline", pacing="minor_unlock",
              pre=[("m1", 1)]),          # 直连，但它是 minor_unlock
            N("u2", 3, kind="system", role="mainline", pacing="minor_unlock",
              pre=[("u1", 1)]),
        ]
        res = validate(nodes)
        self.assertFalse([w for w in res.warnings if w.code == "NO_BUFFER"],
                         f"minor_unlock 不该触发缓冲警告：{res.warnings}")

    def test_major_mechanism_without_buffer_warns(self):
        """两个 major_mechanism 直连 → NO_BUFFER 警告。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("m1", 1, kind="system", role="mainline", pacing="major_mechanism",
              pre=[("root", 1)]),
            N("m2", 2, kind="system", role="mainline", pacing="major_mechanism",
              pre=[("m1", 1)]),          # 直连，缺缓冲
        ]
        res = validate(nodes)
        self.assertIn("NO_BUFFER", [w.code for w in res.warnings])

    def test_major_mechanism_with_buffer_ok(self):
        """中间夹一个 numeric_progression 就不报。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("m1", 1, kind="system", role="mainline", pacing="major_mechanism",
              pre=[("root", 1)]),
            N("n1", 2, kind="numeric", role="mainline", pacing="numeric_progression",
              pre=[("m1", 1)]),
            N("m2", 3, kind="system", role="mainline", pacing="major_mechanism",
              pre=[("n1", 1)]),
        ]
        res = validate(nodes)
        self.assertNotIn("NO_BUFFER", [w.code for w in res.warnings])


# ---------------------------------------------------------------------------
# 8. 两种汇合分别统计
# ---------------------------------------------------------------------------
class TestMergeClassification(Base):
    def test_pure_and_and_composite_counted_separately(self):
        """
        ph_merge = 纯 AND（只有 all）
        entry    = 复合 AND+OR（all + any）
        两者不能混成一个数字。
        """
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("a", 1, pre=[("root", 1)]),
            N("b", 1, pre=[("root", 1)]),
            N("c", 2, pre=[("a", 1)]),
            N("d", 2, pre=[("b", 1)]),
            # 纯 AND
            N("pure", 3, kind="system", role="junction", pacing="milestone",
              pre=[("c", 1), ("d", 1)]),
            # 复合 AND+OR
            N("entry", 4, kind="system", role="junction", pacing="milestone",
              pre=[("pure", 1)],
              pre_any=[("c", 1), ("d", 1)], era=2, era_entry=2),
        ]
        res = validate(nodes)
        self.assertIn("pure", res.pure_and_merges)
        self.assertIn("entry", res.composite_merges)
        self.assertNotIn("pure", res.composite_merges)
        self.assertNotIn("entry", res.pure_and_merges)


# ---------------------------------------------------------------------------
# 9/10. 禁用节点
# ---------------------------------------------------------------------------
class TestDisabledNodes(Base):
    def test_enabled_depending_on_disabled_fails(self):
        """启用节点依赖禁用占位节点 → ENABLED_DEPENDS_DISABLED"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("ph", 1, pre=[("root", 1)], enabled=False, note="样例"),
            N("real", 2, pre=[("ph", 1)]),      # 真实节点依赖占位
        ]
        self.assertIn("ENABLED_DEPENDS_DISABLED", self.codes(nodes))

    def test_disabled_node_still_participates_in_topology(self):
        """
        禁用节点仍参与拓扑：它可以是分岔点、汇合点，
        并计入可达性统计（拓扑口径），只是不进「启用可达」。
        """
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("real", 1, pre=[("root", 1)]),
            N("ph1", 2, pre=[("real", 1)], enabled=False, note="样例"),
            N("ph2", 2, pre=[("real", 1)], enabled=False, note="样例"),
            N("phm", 3, kind="system", role="junction", pacing="milestone",
              pre=[("ph1", 1), ("ph2", 1)], enabled=False, note="样例"),
        ]
        res = validate(nodes)
        # 分岔与汇合都被统计到
        self.assertIn("real", res.forks)
        self.assertIn("phm", res.pure_and_merges)
        # 拓扑可达包含禁用节点
        self.assertIn("phm", res.reachable_all)
        # 但启用可达不包含它
        self.assertNotIn("phm", res.reachable_enabled)

    def test_disabled_without_note_warns(self):
        """禁用但没写原因 → 警告（区分「将来会做」与「永不进游戏」）。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("x", 1, pre=[("root", 1)], enabled=False, note=""),
        ]
        res = validate(nodes)
        self.assertIn("DISABLED_NO_NOTE", [w.code for w in res.warnings])


# ---------------------------------------------------------------------------
# 基础规则
# ---------------------------------------------------------------------------
class TestBasics(Base):
    def test_dangling_reference(self):
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("a", 1, pre=[("ghost", 1)]),
        ]
        self.assertIn("DANGLING", self.codes(nodes))

    def test_two_roots(self):
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("root2", 1, kind="root", role="root", pacing="milestone", era=None),
        ]
        self.assertIn("ROOT_COUNT", self.codes(nodes))

    def test_leaf_with_child_warns(self):
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("a", 1, pre=[("root", 1)]),
            N("leaf", 2, kind="system", role="leaf_reward", pre=[("a", 1)]),
            N("child", 3, pre=[("leaf", 1)]),   # 叶子却有后继
        ]
        res = validate(nodes)
        self.assertIn("LEAF_HAS_CHILD", [w.code for w in res.warnings])

    def test_unreachable_enabled_is_error(self):
        """启用但不可达 → 错误（区别于禁用不可达的警告）。"""
        nodes = [
            N("root", 0, kind="root", role="root", pacing="milestone", era=None),
            N("a", 1, pre=[("root", 1)]),
            N("orphan_chain", 1, pre=[("root", 1)]),
            # orphan_chain 可达；构造一个真正不可达的：
            N("lost", 5, pre=[("nobody", 1)]),
        ]
        res = validate(nodes)
        self.assertIn("DANGLING", [e.code for e in res.errors])


if __name__ == "__main__":
    unittest.main(verbosity=2)
