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

from dag_rules import Node, validate, Issue  # noqa: E402


def sample_nodes():
    """
    16 节点样例：9 启用 + 7 禁用。

    era 约定：root 的 era=None（视作 0）；时代Ⅰ = 1，时代Ⅱ = 2。
    era_entry 只标在「时代 N 的入口」上。
    """
    N = Node
    return [
        # ===== 启用节点（真实内容）=====
        N("root",        0, "root",    "root",        "milestone",
          era=None, note="虚空核心"),

        N("bandwidth",   1, "numeric", "mainline",    "numeric_progression",
          pre=[("root", 1)], max_level=3, era=1),
        N("contact",     1, "numeric", "mainline",    "numeric_progression",
          pre=[("root", 1)], max_level=3, era=1),
        N("ae_extract",  1, "system",  "mainline",    "major_mechanism",
          pre=[("root", 1)], era=1, note="改变供给方式：手动→网络自动"),

        N("output",      2, "numeric", "mainline",    "numeric_progression",
          pre=[("bandwidth", 1)], max_level=3, era=1),
        N("fluid_input", 2, "system",  "mainline",    "minor_unlock",
          pre=[("ae_extract", 1)], era=1, note="资源类型扩展"),

        N("chemical_input", 4, "system", "mainline",  "minor_unlock",
          pre=[("fluid_input", 1)], era=1, note="资源类型扩展"),

        N("nuclear_input", 5, "system", "leaf_reward", "minor_unlock",
          pre=[("chemical_input", 1)], era=1, note="时代Ⅰ末端奖励，不接入口"),

        # 时代Ⅱ入口：AND（两条主干）+ OR（两条备选）
        # layer=7：必须高于**所有**时代Ⅰ节点（最高是 ph_d 的 L6）——
        # 这正是时代边界规则 A 的要求，入口是分界线，不能与时代Ⅰ节点并列。
        N("era2_entry",  7, "system",  "junction",    "milestone",
          pre=[("bandwidth", 2), ("contact", 2)],
          pre_any=[("ae_extract", 1), ("output", 2)],
          era=2, era_entry=2, note="开启时代Ⅱ"),

        # ===== 禁用：将来会做 =====
        N("idle",        2, "numeric", "branch",      "numeric_progression",
          pre=[("contact", 1)], max_level=2, enabled=False, era=1,
          note="效果未设计，暂禁用"),
        N("module",      8, "system",  "branch",      "minor_unlock",
          pre=[("era2_entry", 1)], enabled=False, era=2,
          note="模块系统未设计，暂禁用"),

        # ===== 禁用：样例专用拓扑验证节点（永不进游戏）=====
        #
        # ⚠️ 全部 era=1，且 layer 必须 < era2_entry 的 L7。
        # 第一次写时我把 ph_b 抬到 L6 去跟 ph_c 汇合，结果越过了入口（当时入口在 L5）——
        # 校验器报 ERA_BELOW_ENTRY。这正好证明「时代入口是结构边界」这条规则在起作用：
        # 时代Ⅰ的节点无论怎么分岔、汇合，都不能越过入口继续向上。
        N("ph_a",        3, "system",  "branch",      "minor_unlock",
          pre=[("output", 1)], enabled=False, era=1,
          note="样例：主干二次分岔"),
        N("ph_c",        4, "system",  "sub_branch",  "minor_unlock",
          pre=[("ph_a", 1)], enabled=False, era=1,
          note="样例：分岔再分岔"),
        N("ph_b",        4, "system",  "branch",      "minor_unlock",
          pre=[("fluid_input", 1)], enabled=False, era=1,
          note="样例：AND 汇合左支"),
        N("ph_merge",    5, "system",  "junction",    "milestone",
          pre=[("ph_b", 1), ("ph_c", 1)], enabled=False, era=1,
          note="样例：纯 AND 汇合（两路都必须完成）"),
        N("ph_d",        6, "system",  "leaf_reward", "minor_unlock",
          pre=[("ph_merge", 1)], enabled=False, era=1,
          note="样例：汇合后末端"),
    ]


def main():
    nodes = sample_nodes()
    res = validate(nodes)

    enabled = [n for n in nodes if n.enabled]
    disabled = [n for n in nodes if not n.enabled]
    layers = max(n.layer for n in nodes)

    print("=" * 76)
    print(f"节点 {len(nodes)}（启用 {len(enabled)} / 禁用 {len(disabled)}）"
          f"   层 L0..L{layers}")
    print("=" * 76)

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

    # ---- 拓扑统计（区分口径）----
    print("\n" + "=" * 76)
    print("拓扑覆盖度")
    print("=" * 76)

    print(f"分岔点（出度≥2）：{len(res.forks)}")
    for k, v in res.forks.items():
        print(f"   {k} → {v}")

    print(f"\n纯 AND 汇合（只有 all，无 any）：{len(res.pure_and_merges)}")
    for m in res.pure_and_merges:
        print(f"   {m} ← {[p for (p, _) in next(n for n in nodes if n.id == m).pre]}")

    print(f"\n复合 AND+OR 门槛（all 且 any）：{len(res.composite_merges)}")
    for m in res.composite_merges:
        node = next(n for n in nodes if n.id == m)
        print(f"   {m} ← AND{[p for (p, _) in node.pre]} "
              f"OR{[p for (p, _) in node.pre_any]}")

    # ---- 可达性（分两个口径）----
    print(f"\n可达性：")
    print(f"   拓扑可达（含禁用样例）：{len(res.reachable_all)} / {len(nodes)}")
    print(f"   其中启用节点可达：      {len(res.reachable_enabled)} / {len(enabled)}")

    era1 = [n.id for n in enabled if n.era == 1]
    era2 = [n.id for n in enabled if n.era == 2]
    print(f"\n时代划分：")
    print(f"   时代Ⅰ启用节点 {len(era1)}：{era1}")
    print(f"   时代Ⅱ启用节点 {len(era2)}：{era2}")

    print("=" * 76)
    sys.exit(0 if res.ok else 1)


if __name__ == "__main__":
    main()
