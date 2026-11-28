"""
9 节点 DAG 样例的数据定义 + 命令行校验入口。

数据与 DAG_SAMPLE_9NODES.md §1 的表格一一对应。
规则实现在 dag_rules.py，本文件只负责组装数据与打印报告。

用法: python tools/validate_dag_sample.py
退出码非 0 = 有硬错误
"""

import sys
import os

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from dag_rules import Node, PrereqGroup, validate  # noqa: E402


def sample_nodes():
    """
    16 节点样例：9 启用 + 7 禁用。

    era：root 用 None（视作 0）；时代Ⅰ = 1，时代Ⅱ = 2。
    era_entry 只标在「时代 N 的入口」上。
    """
    N = Node

    def root_dep():
        """root 无前置，但用 all=[root] 让它从 root 可达。"""
        return dict(all=["root"])

    return [
        # ===== 启用节点（真实内容）=====
        N("root", 0, "root", "root", "milestone", era=None, source="builtin"),

        N("bandwidth", 1, "numeric", "mainline", "numeric_progression",
          **root_dep(), max_level=3, era=1, source="builtin"),
        N("contact", 1, "numeric", "mainline", "numeric_progression",
          **root_dep(), max_level=3, era=1, source="builtin"),
        N("ae_extract", 1, "system", "mainline", "major_mechanism",
          **root_dep(), era=1, source="builtin",
          note="改变供给方式：手动→网络自动"),

        N("output", 2, "numeric", "mainline", "numeric_progression",
          all=["bandwidth"], max_level=3, era=1, source="builtin"),
        N("fluid_input", 2, "system", "mainline", "minor_unlock",
          all=["ae_extract"], era=1, source="builtin", note="资源类型扩展"),

        N("chemical_input", 4, "system", "mainline", "minor_unlock",
          all=["fluid_input"], era=1, source="builtin", note="资源类型扩展"),

        N("nuclear_input", 5, "system", "leaf_reward", "minor_unlock",
          all=["chemical_input"], era=1, source="builtin",
          note="时代Ⅰ末端奖励，不接入口"),

        # 时代Ⅱ入口：AND（两条主干）+ OR（两条备选）
        # 用统一模型可表达为：
        #   all = [bandwidth, contact]（两条主干都要）
        #   any = [ae_extract, output]（备选其一）
        # layer=7：高于所有时代Ⅰ节点（最高 ph_d 在 L6）
        N("era2_entry", 7, "system", "junction", "milestone",
          all=["bandwidth", "contact"],
          any=["ae_extract", "output"],
          era=2, era_entry=2, source="builtin", note="开启时代Ⅱ"),

        # ===== 禁用：将来会做 =====
        N("idle", 2, "numeric", "branch", "numeric_progression",
          all=["contact"], max_level=2, enabled=False, era=1,
          source="builtin", note="效果未设计，暂禁用"),
        N("module", 8, "system", "branch", "minor_unlock",
          all=["era2_entry"], enabled=False, era=2,
          source="builtin", note="模块系统未设计，暂禁用"),

        # ===== 禁用：样例专用拓扑验证节点（永不进游戏）=====
        N("ph_a", 3, "system", "branch", "minor_unlock",
          all=["output"], enabled=False, era=1,
          source="builtin", note="样例：主干二次分岔"),
        N("ph_c", 4, "system", "sub_branch", "minor_unlock",
          all=["ph_a"], enabled=False, era=1,
          source="builtin", note="样例：分岔再分岔"),
        N("ph_b", 4, "system", "branch", "minor_unlock",
          all=["fluid_input"], enabled=False, era=1,
          source="builtin", note="样例：AND 汇合左支"),
        # 纯 AND 汇合：all 三个都要（用 groups 演示 N of M 的另一形态也可）
        N("ph_merge", 5, "system", "junction", "milestone",
          all=["ph_b", "ph_c"], enabled=False, era=1,
          source="builtin", note="样例：纯 AND 汇合"),
        N("ph_d", 6, "system", "leaf_reward", "minor_unlock",
          all=["ph_merge"], enabled=False, era=1,
          source="builtin", note="样例：汇合后末端"),
    ]


def main():
    nodes = sample_nodes()
    res = validate(nodes)

    enabled = [n for n in nodes if n.enabled]
    disabled = [n for n in nodes if not n.enabled]
    layers = max(n.layer for n in nodes)

    print("=" * 78)
    print(f"节点 {len(nodes)}（启用 {len(enabled)} / 禁用 {len(disabled)}）"
          f"   层 L0..L{layers}")
    print("=" * 78)

    if res.errors:
        print(f"\n❌ 硬错误 {len(res.errors)} 条：")
        for e in res.errors:
            print(f"   [{e.code}] {e.message}")
    else:
        print("\n✅ 无硬错误")

    if res.warnings:
        print(f"\n⚠️  警告 {len(res.warnings)} 条：")
        for w in res.warnings:
            print(f"   [{w.code}] {w.message}")
    else:
        print("✅ 无警告")

    if res.quarantined:
        print(f"\n🔒 隔离节点 {len(res.quarantined)} 个：")
        for k, v in res.quarantined.items():
            print(f"   {k}: {v}")
    else:
        print("✅ 无隔离节点")

    # ---- 拓扑统计 ----
    print("\n" + "=" * 78)
    print("拓扑覆盖度")
    print("=" * 78)

    print(f"分岔点（出度≥2）：{len(res.forks)}")
    for k, v in res.forks.items():
        print(f"   {k} → {v}")

    print(f"\n纯 AND 汇合（只有 all，无 any/groups）：{len(res.pure_and_merges)}")
    for m in res.pure_and_merges:
        node = next(n for n in nodes if n.id == m)
        print(f"   {m} ← {node.all}")

    print(f"\n复合汇合（含 any 或 N-of-M）：{len(res.composite_merges)}")
    for m in res.composite_merges:
        node = next(n for n in nodes if n.id == m)
        parts = []
        if node.all:
            parts.append(f"AND{node.all}")
        if node.any:
            parts.append(f"OR{node.any}")
        for g in node.groups:
            parts.append(f"{g.min_required}-of-{len(g.nodes)}")
        print(f"   {m} ← {' ∧ '.join(parts)}")

    # ---- 可达性（双口径）----
    print(f"\n可达性：")
    print(f"   拓扑可达（含禁用样例）：{len(res.reachable_all)} / {len(nodes)}")
    print(f"   其中启用节点可达：      {len(res.reachable_enabled)} / {len(enabled)}")

    era1 = [n.id for n in enabled if n.era == 1]
    era2 = [n.id for n in enabled if n.era == 2]
    print(f"\n时代划分：")
    print(f"   时代Ⅰ启用节点 {len(era1)}：{era1}")
    print(f"   时代Ⅱ启用节点 {len(era2)}：{era2}")

    print("=" * 78)
    sys.exit(0 if res.ok else 1)


if __name__ == "__main__":
    main()
