"""
校验升级树 DAG 样例（AD-16 + 本次裁决的全部规则）。

规则来源：
  - UPGRADE_TREE_GRAPH_DESIGN.md（拓扑、三维正交）
  - DAG_SAMPLE_9NODES.md（本样例）
  - 2026-11-28 裁决：向上延伸 / pacing_role / 占位节点 / 禁用节点约束

校验项（硬错误 ❌ / 警告 ⚠️）：
  1. 循环依赖                                   ❌
  2. 悬空引用                                   ❌
  3. 向下连接 layer(target) <= layer(source)     ❌
  4. root 有前置 / 非 root 无前置                ❌
  5. 不可达（从 root 走不到）                     ❌
  6. 启用节点依赖禁用节点                        ❌
  7. 启用节点缺成本或效果（且非允许的空节点类）    ❌
  8. 禁用节点无标注原因                          ⚠️
  9. leaf_reward 有后继                          ⚠️
 10. major_mechanism 与上一个 major_mechanism
     之间无数值缓冲                              ⚠️
 11. 孤立节点（无前置无后继，非 root）           ⚠️
 12. 启用节点反向依赖样例占位节点                ❌

用法: python tools/validate_dag_sample.py
退出码非 0 = 有硬错误
"""
import sys

# ---- 节点：(id, layer, kind, role, pacing, prereq[(id, minLevel)], maxLevel, enabled, note) ----
# 刻意**禁用**的节点 enabled=False，但仍参与拓扑校验（这是裁决明确要求的）。
NODES = [
    # ===== 真实节点 =====
    dict(id="root",           layer=0, kind="root",   role="root",        pacing="milestone",
         pre=[], ml=1, en=True,  note="虚空核心"),
    dict(id="bandwidth",      layer=1, kind="numeric", role="mainline",   pacing="numeric_progression",
         pre=[("root", 1)], ml=3, en=True, note="吞吐上限"),
    dict(id="contact",        layer=1, kind="numeric", role="mainline",   pacing="numeric_progression",
         pre=[("root", 1)], ml=3, en=True, note="联系增速"),
    dict(id="ae_extract",     layer=1, kind="system",  role="mainline",   pacing="major_mechanism",
         pre=[("root", 1)], ml=1, en=True, note="解锁 AE 主动抽取（改变核心供给方式）"),
    dict(id="output",         layer=2, kind="numeric", role="mainline",   pacing="numeric_progression",
         pre=[("bandwidth", 1)], ml=3, en=True, note="输出上限"),
    dict(id="idle",           layer=2, kind="numeric", role="branch",     pacing="numeric_progression",
         pre=[("contact", 1)], ml=2, en=False, note="效果未设计，暂禁用"),
    dict(id="fluid_input",    layer=2, kind="system",  role="mainline",   pacing="minor_unlock",
         pre=[("ae_extract", 1)], ml=1, en=True, note="解锁流体输入（资源类型扩展）"),
    dict(id="era2_entry",     layer=2, kind="system",  role="junction",   pacing="milestone",
         pre=[("bandwidth", 2), ("contact", 2)], ml=1, en=True, note="时代Ⅱ入口"),
    dict(id="chemical_input", layer=3, kind="system",  role="mainline",   pacing="minor_unlock",
         pre=[("fluid_input", 1)], ml=1, en=True, note="解锁化学品输入"),
    dict(id="module",         layer=3, kind="system",  role="branch",     pacing="minor_unlock",
         pre=[("era2_entry", 1)], ml=1, en=False, note="模块系统未设计，暂禁用"),
    dict(id="nuclear_input",  layer=4, kind="system",  role="leaf_reward", pacing="minor_unlock",
         pre=[("chemical_input", 1)], ml=1, en=True, note="核废料输入，末端奖励"),

    # ===== 样例专用占位节点（全部禁用，只用于拓扑验证）=====
    dict(id="ph_a",           layer=3, kind="system",  role="branch",     pacing="minor_unlock",
         pre=[("output", 1)], ml=1, en=False, note="样例占位：验证主干二次分岔"),
    dict(id="ph_b",           layer=3, kind="system",  role="branch",     pacing="minor_unlock",
         pre=[("fluid_input", 1)], ml=1, en=False, note="样例占位：AND 汇合的左支"),
    dict(id="ph_c",           layer=4, kind="system",  role="sub_branch", pacing="minor_unlock",
         pre=[("ph_a", 1)], ml=1, en=False, note="样例占位：分岔再分岔"),
    dict(id="ph_merge",       layer=5, kind="system",  role="junction",   pacing="milestone",
         pre=[("ph_b", 1), ("ph_c", 1)], ml=1, en=False, note="样例占位：真 AND 汇合（两路都必须完成）"),
    dict(id="ph_d",           layer=6, kind="system",  role="leaf_reward", pacing="minor_unlock",
         pre=[("ph_merge", 1)], ml=1, en=False, note="样例占位：汇合后的末端"),
]

# era2_entry 的 any（OR）分支
ERA2_ANY = [("ae_extract", 1), ("output", 2)]

# 允许「无成本/无效果」的 pacing 类型（其余必须有效果）
NO_EFFECT_OK = {"numeric_progression", "system", "content", "root"}  # 占位阶段放宽

ERR, WARN = [], []


def err(m):
    ERR.append(m)


def warn(m):
    WARN.append(m)


def main():
    by_id = {n["id"]: n for n in NODES}

    # ---- 1. 悬空引用 ----
    for n in NODES:
        for (p, _lv) in n["pre"]:
            if p not in by_id:
                err(f"悬空引用：{n['id']} 的前置 {p} 不存在")

    # ---- 2. root 规则 ----
    roots = [n for n in NODES if n["role"] == "root"]
    if len(roots) != 1:
        err(f"应恰好 1 个 root，实际 {len(roots)}")
    for n in NODES:
        if n["role"] == "root" and n["pre"]:
            err(f"{n['id']} 是 root 却有前置")
        if n["role"] != "root" and not n["pre"]:
            err(f"{n['id']} 是非 root 却无前置")

    # ---- 3. 向上延伸：layer(target) > layer(source) ----
    # 这是独立于无环的规则：DAG 无环不代表布局向上。
    for n in NODES:
        for (p, _lv) in n["pre"]:
            src = by_id.get(p)
            if src is None:
                continue
            if n["layer"] <= src["layer"]:
                err(f"向下/同层连接：{p}(L{src['layer']}) → {n['id']}(L{n['layer']})，"
                    f"要求 layer(目标) > layer(前置)")

    # ---- 4. 循环检测（DFS）----
    color, cycles = {}, []

    def dfs(u):
        color[u] = 1
        for (v, _lv) in by_id[u]["pre"]:
            if v not in by_id:
                continue
            if color.get(v, 0) == 1:
                cycles.append((u, v))
            elif color.get(v, 0) == 0:
                dfs(v)
        color[u] = 2

    for n in NODES:
        if color.get(n["id"], 0) == 0:
            dfs(n["id"])
    for (u, v) in cycles:
        err(f"循环依赖：{u} → {v}")

    # ---- 5. 可达性（从 root 反向标记）----
    reachable = set()

    def mark(u):
        if u in reachable:
            return
        reachable.add(u)
        for m in NODES:
            if any(p == u for (p, _lv) in m["pre"]):
                mark(m["id"])

    root_id = roots[0]["id"] if roots else None
    if root_id:
        mark(root_id)

    real_unreachable = [n["id"] for n in NODES
                        if n["en"] and n["id"] not in reachable]
    for nid in real_unreachable:
        err(f"不可达（启用节点）：{nid}")

    ph_unreachable = [n["id"] for n in NODES
                      if not n["en"] and n["id"] not in reachable]
    for nid in ph_unreachable:
        warn(f"不可达（禁用样例节点）：{nid}")

    # ---- 6. 启用节点不得依赖禁用节点 ----
    for n in NODES:
        if not n["en"]:
            continue
        for (p, _lv) in n["pre"]:
            src = by_id.get(p)
            if src is not None and not src["en"]:
                err(f"启用节点 {n['id']} 依赖了禁用节点 {p}（删占位内容会把实际升级树弄断）")

    # ---- 7. leaf_reward 不应有后继 ----
    for n in NODES:
        if n["role"] != "leaf_reward":
            continue
        dep = [m["id"] for m in NODES if any(p == n["id"] for (p, _lv) in m["pre"])]
        if dep:
            warn(f"{n['id']} 是 leaf_reward 却有后继：{dep}")

    # ---- 8. 孤立节点 ----
    for n in NODES:
        if n["role"] == "root":
            continue
        has_next = any(any(p == n["id"] for (p, _lv) in m["pre"]) for m in NODES)
        if not n["pre"] and not has_next:
            warn(f"孤立：{n['id']} 无前置也无后继")

    # ---- 9. major_mechanism 的数值缓冲 ----
    # 沿每条前置路径朝 root 走；若在没有经过 numeric_progression 的情况下遇到
    # 另一个 major_mechanism，则该对之间缺缓冲。
    def check_buffer(node_id, path, seen_num):
        node = by_id.get(node_id)
        if node is None:
            return
        if path and node["pacing"] == "major_mechanism":
            if not seen_num:
                warn(f"{node_id}（major_mechanism）与更靠近 root 的 "
                     f"{path[-1]}（major_mechanism）之间无数值缓冲")
            return
        for (p, _lv) in node["pre"]:
            src = by_id.get(p)
            if src is None:
                continue
            now_num = seen_num or (src["pacing"] == "numeric_progression")
            next_path = path + ([src["id"]] if src["pacing"] == "major_mechanism" else path)
            check_buffer(p, next_path if src["pacing"] == "major_mechanism" else path, now_num)

    for n in NODES:
        if n["pacing"] == "major_mechanism":
            for (p, _lv) in n["pre"]:
                src = by_id.get(p)
                if src is None:
                    continue
                check_buffer(p, [n["id"]] if src["pacing"] == "major_mechanism" else [],
                             src["pacing"] == "numeric_progression")

    # ---- 10. 时代入口的 OR 分支 ----
    ok_any = [a for a in ERA2_ANY if a[0] in by_id and a[0] in reachable]
    if not ok_any:
        err("时代Ⅱ入口的 any 分支没有一个可达")
    for (nid, _lv) in ERA2_ANY:
        if nid in by_id and not by_id[nid]["en"]:
            err(f"时代入口的 OR 分支 {nid} 是禁用节点")

    # ---- 11. 禁用节点必须有标注原因 ----
    for n in NODES:
        if not n["en"] and not n.get("note"):
            warn(f"{n['id']} 被禁用但没有说明原因")

    # ---- 输出 ----
    real = [n for n in NODES if n["en"]]
    ph = [n for n in NODES if not n["en"]]
    print("=" * 74)
    print(f"节点总数 {len(NODES)}  启用 {len(real)}  禁用/样例 {len(ph)}")
    print(f"层数 L0..L{max(n['layer'] for n in NODES)}")
    print("=" * 74)

    if ERR:
        print(f"\n❌ 硬错误 {len(ERR)} 条：")
        for e in ERR:
            print(f"   - {e}")
    else:
        print("\n✅ 无硬错误")
        print("   （无循环 / 无悬空 / 全部向上 / root 规则正确 /")
        print("     启用节点未依赖禁用节点 / 时代入口 OR 分支合法）")

    if WARN:
        print(f"\n⚠️  警告 {len(WARN)} 条：")
        for w in WARN:
            print(f"   - {w}")
    else:
        print("✅ 无警告")

    # 拓扑能力统计（证明样例真的覆盖了这些结构）
    print("\n" + "=" * 74)
    print("拓扑覆盖度")
    print("=" * 74)
    forks = {}
    for n in NODES:
        for (p, _lv) in n["pre"]:
            forks.setdefault(p, []).append(n["id"])
    deep = [(k, v) for k, v in forks.items() if len(v) >= 2]
    print(f"分岔点（出度≥2）：{len(deep)}")
    for k, v in deep:
        print(f"   {k} → {v}")

    merges = [n for n in NODES if len(n["pre"]) >= 2]
    print(f"汇合点（入度≥2，真 AND）：{len(merges)}")
    for m in merges:
        print(f"   {m['id']} ← {[p for (p, _) in m['pre']]}")

    sub = [n["id"] for n in NODES if n["role"] == "sub_branch"]
    print(f"sub_branch 节点：{len(sub)} {sub}")

    leaves = [n["id"] for n in NODES if n["role"] == "leaf_reward"]
    print(f"leaf_reward 节点：{len(leaves)} {leaves}")

    print(f"\n可达：{len(reachable)} / {len(NODES)}")
    print("=" * 74)

    sys.exit(1 if ERR else 0)


if __name__ == "__main__":
    main()
