# 升级树数据质量指标：跨层边比例、每节点跨层前置集中度、层分布。
#
# 只读 data/voidcore/voidcore/upgrade_node/*.json，不修改任何文件。
# 用法：python measure_tree.py [--json out.json]
import json, os, sys, collections

BASE = os.path.join("src", "main", "resources", "data", "voidcore", "voidcore", "upgrade_node")


def load():
    nodes = {}
    for f in sorted(os.listdir(BASE)):
        if not f.endswith(".json"):
            continue
        with open(os.path.join(BASE, f), encoding="utf-8") as fh:
            doc = json.load(fh)
        nid = doc.get("id") or f[:-5]
        nodes[nid] = doc
    return nodes


def measure(nodes):
    edges = []          # (src, dst, layer_src, layer_dst, delta)
    for nid, n in nodes.items():
        layer = n["layer"]
        prereqs = (n.get("prerequisites") or {})
        sources = list(prereqs.get("all") or [])
        for g in prereqs.get("groups") or []:
            sources.extend(g.get("any") or g.get("all") or [])
        sources.extend(prereqs.get("any") or [])
        for s in sources:
            if s not in nodes:
                edges.append((s, nid, None, layer, None))
                continue
            edges.append((s, nid, nodes[s]["layer"], layer, layer - nodes[s]["layer"]))

    total = len(edges)
    missing = [e for e in edges if e[4] is None]
    adjacent = [e for e in edges if e[4] == 1]
    cross = [e for e in edges if e[4] is not None and e[4] != 1]

    # 每节点跨层前置数
    per_dst = collections.Counter()
    for s, d, ls, ld, delta in cross:
        per_dst[d] += 1
    per_src = collections.Counter()
    for s, d, ls, ld, delta in cross:
        per_src[s] += 1

    # 跨层跨度分布
    span_hist = collections.Counter(e[4] for e in cross)

    layers = collections.Counter(n["layer"] for n in nodes.values())
    n_layers = len(layers)

    era = collections.Counter(n.get("era") for n in nodes.values())
    kind = collections.Counter(n.get("kind") for n in nodes.values())

    return {
        "nodes": len(nodes),
        "edges": total,
        "adjacent": len(adjacent),
        "cross": len(cross),
        "cross_ratio": (len(cross) / total) if total else 0.0,
        "missing_prereq": missing,
        "layers": n_layers,
        "layer_hist": dict(sorted(layers.items())),
        "max_layer": max(layers) if layers else 0,
        "era": {str(k): v for k, v in sorted(era.items(), key=lambda kv: (kv[0] is None, kv[0]))},
        "kind": dict(kind),
        "cross_span_hist": dict(sorted(span_hist.items())),
        "cross_by_dst_top": per_dst.most_common(10),
        "cross_by_src_top": per_src.most_common(10),
        "nodes_with_cross": len(per_dst),
        "max_cross_per_node": max(per_dst.values()) if per_dst else 0,
        "max_edges_out": max(collections.Counter(e[0] for e in edges).values()) if edges else 0,
    }


def report(m):
    print(f"节点 {m['nodes']} ｜ 层数 {m['layers']} ｜ 最高层 {m['max_layer']}")
    print(f"时代分布 {m['era']} ｜ 类型 {m['kind']}")
    print()
    print(f"依赖边总数      {m['edges']}")
    print(f"  相邻层边(Δ=1) {m['adjacent']}  ({m['adjacent']/m['edges']*100:.1f}%)")
    print(f"  跨层边(Δ≠1)   {m['cross']}  ({m['cross_ratio']*100:.1f}%)")
    if m["missing_prereq"]:
        print(f"  ⚠ 前置缺失    {len(m['missing_prereq'])}: {m['missing_prereq'][:5]}")
    print()
    print(f"含跨层前置的节点 {m['nodes_with_cross']} / {m['nodes']}")
    print(f"单节点最多跨层前置 {m['max_cross_per_node']}")
    print(f"跨度分布 {m['cross_span_hist']}")
    print(f"跨层前置最多的节点 {m['cross_by_dst_top'][:5]}")
    print()
    print("层分布:")
    for L, c in m["layer_hist"].items():
        bar = "#" * c
        print(f"  L{L:>3}  {c:>3}  {bar}")


if __name__ == "__main__":
    nodes = load()
    m = measure(nodes)
    report(m)
    if "--json" in sys.argv:
        out = sys.argv[sys.argv.index("--json") + 1]
        with open(out, "w", encoding="utf-8") as fh:
            json.dump(m, fh, ensure_ascii=False, indent=2)
        print(f"\n写入 {out}")
