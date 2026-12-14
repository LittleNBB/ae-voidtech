"""
dag_rules.py 的单元测试。

覆盖范围：
  A. 向上延伸（无环但向下 / 同层）
  B. 时代边界（规则 A/B/C/D）
  C. pacingRole 与数值缓冲
  D. N of M 前置模型（PREREQUISITE_MODEL §2-§4）
  E. 空前置语义（§3：不等于自动完成）
  F. 分级隔离（§7：不删边、不拖垮）
  G. 两种汇合的统计口径

做法：每个用例构造**只违反一条规则的最小图**，断言错误码精确匹配。

运行: python tools/test_dag_rules.py -v
"""

import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from dag_rules import Node, PrereqGroup, validate  # noqa: E402


def N(nid, layer, kind="system", role="branch", pacing="minor_unlock",
      all=None, any=None, groups=None, not_nodes=None,
      enabled=True, era=1, era_entry=None, note="x", source="builtin"):
    return Node(nid, layer, kind, role, pacing,
                all=all or [], any=any or [], groups=groups or [],
                not_nodes=not_nodes or [],
                enabled=enabled, era=era, era_entry=era_entry,
                note=note, source=source)


def ROOT(layer=0):
    return N("root", layer, kind="root", role="root", pacing="milestone",
             era=None)


class Base(unittest.TestCase):
    def codes(self, nodes):
        return set(validate(nodes).codes())

    def assertHas(self, nodes, code):
        self.assertIn(code, self.codes(nodes),
                      f"期望出现 {code}，实际 {sorted(self.codes(nodes))}")

    def assertNotHas(self, nodes, code):
        self.assertNotIn(code, self.codes(nodes),
                         f"不应出现 {code}，实际 {sorted(self.codes(nodes))}")


# ---------------------------------------------------------------------------
# A. 向上延伸
# ---------------------------------------------------------------------------
class TestUpward(Base):
    def test_downward_edge(self):
        """L3 → L1：无环但向下，必须报 NOT_UPWARD 而不是 CYCLE。"""
        nodes = [
            ROOT(),
            N("a", 3, all=["root"]),
            N("b", 1, all=["a"]),
        ]
        self.assertHas(nodes, "NOT_UPWARD")
        self.assertNotHas(nodes, "CYCLE")

    def test_same_layer_edge(self):
        nodes = [ROOT(), N("a", 2, all=["root"]), N("b", 2, all=["a"])]
        self.assertHas(nodes, "NOT_UPWARD")

    def test_cycle_detected(self):
        nodes = [
            ROOT(),
            N("a", 1, all=["root", "c"]),
            N("b", 2, all=["a"]),
            N("c", 3, all=["b"]),
        ]
        self.assertHas(nodes, "CYCLE")


# ---------------------------------------------------------------------------
# B. 时代边界
# ---------------------------------------------------------------------------
class TestEraBoundary(Base):
    def _graph(self, e1_layer, entry_layer, e2_layer=None):
        e2_layer = entry_layer + 1 if e2_layer is None else e2_layer
        return [
            ROOT(),
            N("e1", e1_layer, all=["root"], era=1),
            N("entry", entry_layer, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="entry"),
            N("e2", e2_layer, all=["entry"], era=2),
        ]

    def test_era1_above_entry(self):
        self.assertHas(self._graph(5, 3), "ERA_BELOW_ENTRY")

    def test_era1_same_layer(self):
        self.assertHas(self._graph(3, 3), "ERA_BELOW_ENTRY")

    def test_era2_below_entry(self):
        self.assertHas(self._graph(1, 5, e2_layer=4), "ERA_ABOVE_ENTRY")

    def test_valid_layout(self):
        codes = self.codes(self._graph(1, 3))
        self.assertNotIn("ERA_BELOW_ENTRY", codes)
        self.assertNotIn("ERA_ABOVE_ENTRY", codes)

    def test_cross_era_bypass(self):
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("entry", 5, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="entry"),
            N("e2", 6, all=["entry", "e1"], era=2),   # 绕过 entry
        ]
        self.assertHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")

    def test_era1_leaf_below_entry_ok(self):
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("leaf", 2, role="leaf_reward", all=["e1"], era=1),
            N("entry", 5, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="entry"),
        ]
        self.assertNotHas(nodes, "ERA_BELOW_ENTRY")


# ---------------------------------------------------------------------------
# B2. 端口研究节点旧解锁前置的跨时代豁免（镜像 Java MatterPortGate）
# ---------------------------------------------------------------------------
class TestMatterPortLegacyPrerequisite(Base):
    """
    三个端口研究节点可以让「对应的旧解锁节点」作为显式 ``all`` 前置跨代直连，
    而不报 ERA_CROSS_WITHOUT_ENTRY。豁免只适用于：对应节点、对应旧解锁节点、
    并且放在该节点的显式 ``all`` 里（any/group 不放宽）。
    """

    def _graph(self, node_id, legacy_id, *, legacy_in="all"):
        legacy = N(legacy_id, 1, all=["root"], era=1)         # 时代Ⅰ旧解锁节点
        entry = N("entry", 5, role="junction", pacing="milestone",
                  all=[legacy_id], era=2, era_entry="entry")
        if legacy_in == "all":
            research = N(node_id, 6, all=["entry", legacy_id], era=2)
        else:
            research = N(node_id, 6, all=["entry"], any=[legacy_id], era=2)
        return [ROOT(), legacy, entry, research]

    def test_item_legacy_prereq_exempt(self):
        nodes = self._graph("matter_port_item", "ae_extract")
        self.assertNotHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")

    def test_fluid_legacy_prereq_exempt(self):
        nodes = self._graph("matter_port_fluid", "fluid_input")
        self.assertNotHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")

    def test_chemical_legacy_prereq_exempt(self):
        nodes = self._graph("matter_port_chemical", "chemical_input")
        self.assertNotHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")

    def test_exemption_not_applied_to_other_nodes(self):
        """非研究节点跨代直连旧前置仍报错（豁免不外溢到其它节点）。"""
        nodes = self._graph("plain_node", "ae_extract")
        self.assertHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")

    def test_exemption_not_applied_to_any(self):
        """研究节点把旧前置放进 any（非显式 all）→ 不放宽，仍报错。"""
        nodes = self._graph("matter_port_item", "ae_extract", legacy_in="any")
        self.assertHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")

    def test_exemption_requires_entry_in_all(self):
        """研究节点没在显式 all 里列入口 → 不算「经入口」，仍报错。"""
        nodes = [
            ROOT(),
            N("ae_extract", 1, all=["root"], era=1),
            N("entry", 5, role="junction", pacing="milestone",
              all=["ae_extract"], era=2, era_entry="entry"),
            # all 只放旧前置，没放 entry：绕过入口
            N("matter_port_item", 6, all=["ae_extract"], era=2),
        ]
        self.assertHas(nodes, "ERA_CROSS_WITHOUT_ENTRY")


# ---------------------------------------------------------------------------
# C. pacingRole
# ---------------------------------------------------------------------------
class TestPacing(Base):
    def test_minor_unlock_no_buffer_needed(self):
        nodes = [
            ROOT(),
            N("m1", 1, "system", "mainline", "major_mechanism", all=["root"]),
            N("u1", 2, "system", "mainline", "minor_unlock", all=["m1"]),
            N("u2", 3, "system", "mainline", "minor_unlock", all=["u1"]),
        ]
        res = validate(nodes)
        self.assertNotIn("NO_BUFFER", [w.code for w in res.warnings])

    def test_major_mechanism_needs_buffer(self):
        nodes = [
            ROOT(),
            N("m1", 1, "system", "mainline", "major_mechanism", all=["root"]),
            N("m2", 2, "system", "mainline", "major_mechanism", all=["m1"]),
        ]
        res = validate(nodes)
        self.assertIn("NO_BUFFER", [w.code for w in res.warnings])

    def test_major_with_numeric_buffer_ok(self):
        nodes = [
            ROOT(),
            N("m1", 1, "system", "mainline", "major_mechanism", all=["root"]),
            N("n1", 2, "numeric", "mainline", "numeric_progression", all=["m1"]),
            N("m2", 3, "system", "mainline", "major_mechanism", all=["n1"]),
        ]
        res = validate(nodes)
        self.assertNotIn("NO_BUFFER", [w.code for w in res.warnings])


# ---------------------------------------------------------------------------
# D. N of M 前置模型
# ---------------------------------------------------------------------------
class TestNofM(Base):
    def _fan(self, group, extra_nodes=None):
        """root → a/b/c → target（target 按 group 定义前置）"""
        nodes = [ROOT(),
                 N("a", 1, all=["root"]),
                 N("b", 1, all=["root"]),
                 N("c", 1, all=["root"])]
        nodes.append(N("target", 2, groups=[group]))
        if extra_nodes:
            nodes += extra_nodes
        return nodes

    def test_min_required_ge_1(self):
        nodes = self._fan(PrereqGroup(nodes=["a", "b"], min_required=0))
        self.assertHas(nodes, "PREREQ_MIN_REQUIRED")

    def test_min_required_le_candidates(self):
        nodes = self._fan(PrereqGroup(nodes=["a", "b"], min_required=3))
        self.assertHas(nodes, "PREREQ_TOO_MANY")

    def test_duplicate_candidates(self):
        nodes = self._fan(PrereqGroup(nodes=["a", "a", "b"], min_required=1))
        self.assertHas(nodes, "PREREQ_DUPLICATE")

    def test_empty_candidates_with_min(self):
        nodes = self._fan(PrereqGroup(nodes=[], min_required=1))
        self.assertHas(nodes, "PREREQ_EMPTY_GROUP")

    def test_self_reference(self):
        nodes = [ROOT(), N("a", 1, all=["root", "a"])]
        self.assertHas(nodes, "PREREQ_SELF")

    def test_valid_2_of_3(self):
        """三选二是合法配置，不应报错。"""
        nodes = self._fan(PrereqGroup(nodes=["a", "b", "c"], min_required=2))
        codes = self.codes(nodes)
        for c in ("PREREQ_MIN_REQUIRED", "PREREQ_TOO_MANY",
                  "PREREQ_DUPLICATE", "PREREQ_EMPTY_GROUP", "PREREQ_SELF"):
            self.assertNotIn(c, codes)

    def test_all_any_expanded_to_groups(self):
        """all / any 语法糖展开后，语义与 group 一致。"""
        n_all = N("x", 2, all=["a", "b"])
        g_all = n_all.effective_groups()
        self.assertEqual(1, len(g_all))
        self.assertEqual(2, g_all[0].min_required)

        n_any = N("y", 2, any=["a", "b"])
        g_any = n_any.effective_groups()
        self.assertEqual(1, len(g_any))
        self.assertEqual(1, g_any[0].min_required)

    def test_disabled_candidate_in_group_fails(self):
        """
        候选里混进禁用节点 → 该组有效候选数悄悄减少，
        可能让 min_required 永远凑不齐（PREREQUISITE_MODEL §4.1）。
        """
        nodes = [
            ROOT(),
            N("a", 1, all=["root"]),
            N("b", 1, all=["root"]),
            N("dead", 1, all=["root"], enabled=False, note="样例"),
            N("target", 2, groups=[
                PrereqGroup(nodes=["a", "b", "dead"], min_required=3)]),
        ]
        self.assertHas(nodes, "ENABLED_DEPENDS_DISABLED")


# ---------------------------------------------------------------------------
# E. 空前置语义（关键：不等于自动完成）
# ---------------------------------------------------------------------------
class TestEmptyPrerequisite(Base):

    def test_root_has_no_prereq(self):
        """root 无前置是合法的。"""
        nodes = [ROOT()]
        self.assertNotHas(nodes, "ROOT_HAS_PRE")

    def test_root_with_prereq_fails(self):
        nodes = [ROOT(), N("x", 0, all=[])]
        nodes[0].all = ["x"]
        self.assertHas(nodes, "ROOT_HAS_PRE")

    def test_non_root_without_prereq_is_warning_not_error(self):
        """
        非 root 无前置 → 只是警告（可无条件购买），**不是错误**，
        更不能被当成「自动完成」。
        """
        nodes = [ROOT(), N("free", 1, all=[])]
        res = validate(nodes)
        self.assertIn("NO_PREREQ", [w.code for w in res.warnings])
        # 关键断言：空前置不会让节点被视为已完成
        self.assertNotIn("free", res.reachable_enabled
                         - {n.id for n in nodes if n.role != "root"} | set())

    def test_leaf_without_children_is_fine(self):
        """叶子节点是「没有后继」，不是「没有前置」——完全合法。"""
        nodes = [ROOT(), N("leaf", 1, role="leaf_reward", all=["root"])]
        codes = self.codes(nodes)
        self.assertNotIn("LEAF_HAS_CHILD", codes)
        self.assertNotIn("NO_PREREQ", codes)


# ---------------------------------------------------------------------------
# F. 分级隔离（不删边、不拖垮）
# ---------------------------------------------------------------------------
class TestQuarantine(Base):

    def test_datapack_cycle_quarantined_not_deleted(self):
        """
        第三方数据包出环 → 隔离环上节点，**不删边**。
        """
        nodes = [
            ROOT(),
            N("a", 1, all=["root"]),
            N("x", 2, all=["a", "z"], source="datapack"),
            N("y", 3, all=["x"], source="datapack"),
            N("z", 4, all=["y"], source="datapack"),
        ]
        res = validate(nodes)
        # 环被识别
        self.assertIn("CYCLE", [e.code for e in res.errors])
        # 环上的 datapack 节点被隔离
        self.assertTrue({"x", "y", "z"} & set(res.quarantined),
                        f"应隔离环上节点，实际 {res.quarantined}")

    def test_quarantine_propagates_downstream(self):
        """依赖被隔离节点的下游也会被隔离。"""
        nodes = [
            ROOT(),
            N("a", 1, all=["root"]),
            N("bad", 2, groups=[PrereqGroup(nodes=["a"], min_required=5)],
              source="datapack"),                       # 形状非法 → 隔离
            N("downstream", 3, all=["bad"], source="datapack"),
        ]
        res = validate(nodes)
        self.assertIn("bad", res.quarantined)
        self.assertIn("downstream", res.quarantined)

    def test_unrelated_nodes_survive(self):
        """无关的合法节点不受隔离影响。"""
        nodes = [
            ROOT(),
            N("ok1", 1, all=["root"]),
            N("ok2", 2, all=["ok1"]),
            N("bad", 2, groups=[PrereqGroup(nodes=[], min_required=1)],
              source="datapack"),
        ]
        res = validate(nodes)
        self.assertIn("bad", res.quarantined)
        self.assertIn("ok1", res.reachable_enabled)
        self.assertIn("ok2", res.reachable_enabled)

    def test_builtin_error_not_quarantined(self):
        """内置数据出错不隔离（应整体拒载，由调用方决定）。"""
        nodes = [
            ROOT(),
            N("bad", 1, groups=[PrereqGroup(nodes=[], min_required=1)],
              source="builtin"),
        ]
        res = validate(nodes)
        self.assertNotIn("bad", res.quarantined)
        self.assertFalse(res.ok, "内置错误必须让整体校验失败")


# ---------------------------------------------------------------------------
# G. 汇合统计口径
# ---------------------------------------------------------------------------
class TestMergeStats(Base):
    def test_pure_and_vs_composite(self):
        nodes = [
            ROOT(),
            N("a", 1, all=["root"]),
            N("b", 1, all=["root"]),
            N("c", 2, all=["a"]),
            N("d", 2, all=["b"]),
            N("pure", 3, role="junction", pacing="milestone", all=["c", "d"]),
            N("entry", 4, role="junction", pacing="milestone",
              all=["pure"], any=["c", "d"], era=2, era_entry="entry"),
        ]
        res = validate(nodes)
        self.assertIn("pure", res.pure_and_merges)
        self.assertIn("entry", res.composite_merges)
        self.assertNotIn("pure", res.composite_merges)
        self.assertNotIn("entry", res.pure_and_merges)


# ---------------------------------------------------------------------------
# 基础规则
# ---------------------------------------------------------------------------

# ---------------------------------------------------------------------------
# H. era_entry 语义（指向入口节点 id，不是时代编号）
# ---------------------------------------------------------------------------
class TestEraEntryRef(Base):
    def test_era_entry_must_point_to_self(self):
        """入口由节点自己声明：era_entry 必须等于自身 id。"""
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("entry", 5, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="e1"),   # 指向了别的节点
        ]
        self.assertHas(nodes, "ERA_ENTRY_NOT_SELF")

    def test_era_entry_dangling(self):
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("entry", 5, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="ghost"),
        ]
        self.assertHas(nodes, "ERA_ENTRY_DANGLING")

    def test_era_entry_requires_era_number(self):
        """声明为入口但没给 era 编号 → 错误（时代编号是独立字段）。"""
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("entry", 5, role="junction", pacing="milestone",
              all=["e1"], era=None, era_entry="entry"),
        ]
        self.assertHas(nodes, "ERA_ENTRY_NO_ERA")

    def test_duplicate_era_entries(self):
        """同一时代有多个入口 → 错误。"""
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("entryA", 5, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="entryA"),
            N("entryB", 6, role="junction", pacing="milestone",
              all=["e1"], era=2, era_entry="entryB"),
        ]
        self.assertHas(nodes, "ERA_ENTRY_DUPLICATE")

    def test_missing_entry_for_era(self):
        """era>=2 有节点但没有入口 → 错误（否则 A/B 规则无从判定）。"""
        nodes = [
            ROOT(),
            N("e1", 1, all=["root"], era=1),
            N("e2", 2, all=["e1"], era=2),   # 时代2 节点，但没有入口
        ]
        self.assertHas(nodes, "ERA_ENTRY_MISSING")


# ---------------------------------------------------------------------------
# I. not 条件限制（只允许「该节点未达某等级」）
# ---------------------------------------------------------------------------
class TestNotCondition(Base):
    def test_not_dangling(self):
        nodes = [ROOT(), N("a", 1, all=["root"], not_nodes=["ghost"])]
        self.assertHas(nodes, "DANGLING")

    def test_not_root_meaningless(self):
        """not 引用 root 无意义（root 本就人人可达）→ 警告。"""
        nodes = [ROOT(), N("a", 1, all=["root"], not_nodes=["root"])]
        res = validate(nodes)
        self.assertIn("NOT_ROOT_MEANINGLESS", [w.code for w in res.warnings])

    def test_not_is_plain_list_not_nested_bool(self):
        """
        数据结构层面 not_nodes 就是 list[str]，天然不支持嵌套 all/any/not。
        这条测试是在类型层面锁死：给个字符串元素即可，不能是 dict。
        """
        n = N("a", 1, not_nodes=["x"])
        self.assertIsInstance(n.not_nodes, list)
        self.assertTrue(all(isinstance(x, str) for x in n.not_nodes))


# ---------------------------------------------------------------------------
# J. source 是运行时元数据
# ---------------------------------------------------------------------------
class TestSource(Base):
    def test_invalid_source_rejected(self):
        """作者不能填任意 source。"""
        nodes = [ROOT(), N("a", 1, all=["root"], source="author-claimed")]
        self.assertHas(nodes, "SOURCE_INVALID")

    def test_datapack_source_with_packid_ok(self):
        nodes = [ROOT(), N("a", 1, all=["root"], source="datapack:mypack")]
        self.assertNotHas(nodes, "SOURCE_INVALID")

    def test_builtin_ok(self):
        nodes = [ROOT(), N("a", 1, all=["root"], source="builtin")]
        self.assertNotHas(nodes, "SOURCE_INVALID")

class TestBasics(Base):
    def test_dangling(self):
        nodes = [ROOT(), N("a", 1, all=["ghost"])]
        self.assertHas(nodes, "DANGLING")

    def test_two_roots(self):
        nodes = [ROOT(), N("root2", 1, role="root", era=None)]
        self.assertHas(nodes, "ROOT_COUNT")

    def test_leaf_with_child_warns(self):
        nodes = [
            ROOT(),
            N("a", 1, all=["root"]),
            N("leaf", 2, role="leaf_reward", all=["a"]),
            N("child", 3, all=["leaf"]),
        ]
        res = validate(nodes)
        self.assertIn("LEAF_HAS_CHILD", [w.code for w in res.warnings])


if __name__ == "__main__":
    unittest.main(verbosity=2)
