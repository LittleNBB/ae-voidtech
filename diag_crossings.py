# -*- coding: utf-8 -*-
"""
交叉与拓扑诊断。

⚠ 关键前提：本文件里的布局复刻必须与 Java TreeLayout **逐坐标一致**，
   否则后面的全局重排实验全是假的。第一步就是校验这一点。

对应 Java 的流水线顺序（TreeLayout.compute）：
    重心扫描 8 轮 → 1b 序号换位 → computeX(重心+PAVA) → 2b 几何换位
"""
import json, os, collections, random, math

BASE = "src/main/resources/data/voidcore/voidcore/upgrade_node"
LAYER_STEP = 44.0
LANE_STEP = 40.0
SWEEPS = 8
TRANSPOSE_PASSES = 4


def load():
    nodes = {}
    for f in sorted(os.listdir(BASE)):
        if not f.endswith(".json"):
            continue
        d = json.load(open(os.path.join(BASE, f), encoding="utf-8"))
        pr = d.get("prerequisites") or {}
        ids = list(pr.get("all") or [])
        for g in pr.get("groups") or []:
            ids += list(g.get("nodes") or [])
        ids += list(pr.get("any") or [])
        nodes[f[:-5]] = {
            "id": f[:-5], "layer": d["layer"], "prereqs": ids,
            "note": d.get("note", ""), "effects": d.get("effects") or [],
            "role": d.get("role"), "kind": d.get("kind"),
        }
    return nodes


def parents_of(nid, spec):
    n = spec[nid]
    return [p for p in n["prereqs"]
            if p in spec and p != nid and spec[p]["layer"] < n["layer"]]


def pava(desired, gap):
    n = len(desired)
    if n == 0:
        return []
    y = [desired[i] - i * gap for i in range(n)]
    bv, bc, top = [0.0] * n, [0] * n, -1
    for i in range(n):
        top += 1
        bv[top], bc[top] = y[i], 1
        while top > 0 and bv[top - 1] > bv[top]:
            s = bv[top - 1] * bc[top - 1] + bv[top] * bc[top]
            c = bc[top - 1] + bc[top]
            top -= 1
            bv[top], bc[top] = s / c, c
    out, k = [0.0] * n, 0
    for b in range(top + 1):
        for _ in range(bc[b]):
            out[k] = bv[b] + k * gap
            k += 1
    return out


def compute_x(layers, by_layer, spec):
    xof = {}
    for L in layers:
        order = by_layer[L]
        n = len(order)
        desired = []
        for i, nid in enumerate(order):
            par = parents_of(nid, spec)
            vals = [xof[p] for p in par if p in xof]
            if not vals:
                desired.append((i - (n - 1) / 2.0) * LANE_STEP)
            else:
                desired.append(sum(vals) / len(vals))
        xs = pava(desired, LANE_STEP)
        for i, nid in enumerate(order):
            xof[nid] = xs[i]
    return xof


def reorder_by_neighbors(by_layer, layer, neighbors, ):
    order = by_layer[layer]
    if len(order) <= 1:
        return
    norm = {}
    for L, ids in by_layer.items():
        sz = len(ids)
        for i, nid in enumerate(ids):
            norm[nid] = 0.5 if sz <= 1 else i / (sz - 1)
    key = {}
    for nid in order:
        nb = neighbors(nid)
        vals = [norm[x] for x in nb if x in norm]
        key[nid] = sum(vals) / len(vals) if vals else norm.get(nid, 0.5)
    order.sort(key=lambda nid: (key[nid], nid))


def ordinal_crossings(by_layer, spec, children):
    """
    Java crossingsAround 的等价实现（按层内序号判序）。

    ⚠ 同样按层带分桶：只有同起点层、同终点层的两条边才可能产生顺序冲突。
    """
    rank = {}
    for ids in by_layer.values():
        for i, nid in enumerate(ids):
            rank[nid] = i
    bands = collections.defaultdict(list)
    for src, kids in children.items():
        for dst in kids:
            if spec[dst]["layer"] <= spec[src]["layer"]:
                continue
            if src not in rank or dst not in rank:
                continue
            bands[(spec[src]["layer"], spec[dst]["layer"])].append((rank[src], rank[dst]))
    c = 0
    for edges in bands.values():
        for i in range(len(edges)):
            a = edges[i]
            for j in range(i + 1, len(edges)):
                b = edges[j]
                if (a[0] - b[0]) * (a[1] - b[1]) < 0:
                    c += 1
    return c


def adjacent_edges(spec, xof):
    out = []
    for nid, n in spec.items():
        for p in n["prereqs"]:
            if p in spec and n["layer"] - spec[p]["layer"] == 1 and p in xof:
                out.append((p, nid))
    return out


def _orient(a, b, c):
    return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])


def _cross(a, b, c, e, spec, xof):
    if len({a, b, c, e}) < 4:
        return False
    A = (xof[a], -spec[a]["layer"])
    B = (xof[b], -spec[b]["layer"])
    C = (xof[c], -spec[c]["layer"])
    D = (xof[e], -spec[e]["layer"])
    d1, d2 = _orient(A, B, C), _orient(A, B, D)
    d3, d4 = _orient(C, D, A), _orient(C, D, B)
    return d1 * d2 < -1e-9 and d3 * d4 < -1e-9


def crossings(xof, spec):
    """
    相邻层边之间的真实线段交叉数。

    ⚠ 性能：只有「起点同层、终点同层」的两条边才可能相交
    （相邻层边 ⇒ 边只存在于 L→L+1 这一带）。
    所以按层带分桶，桶内两两比较 —— 把 O(E²) 降到 Σ(band_edges²)，
    在 142 节点上快约两个数量级（退火要调用几十万次，不优化跑不完）。
    """
    bands = collections.defaultdict(list)
    for nid, n in spec.items():
        for p in n["prereqs"]:
            if p in spec and n["layer"] - spec[p]["layer"] == 1 and p in xof and nid in xof:
                bands[n["layer"]].append((p, nid))
    pairs = []
    for L, edges in bands.items():
        for i in range(len(edges)):
            a, b = edges[i]
            for j in range(i + 1, len(edges)):
                c, e = edges[j]
                if _cross(a, b, c, e, spec, xof):
                    pairs.append(((a, b), (c, e)))
    return pairs


def cross_count(xof, spec):
    """只要数量时用这个：跳过收集 pairs，少一次列表构造。"""
    bands = collections.defaultdict(list)
    for nid, n in spec.items():
        for p in n["prereqs"]:
            if p in spec and n["layer"] - spec[p]["layer"] == 1 and p in xof and nid in xof:
                bands[n["layer"]].append((xof[p], xof[nid]))
    total = 0
    for edges in bands.values():
        for i in range(len(edges)):
            xa, xb = edges[i]
            for j in range(i + 1, len(edges)):
                xc, xd = edges[j]
                if (xa - xc) * (xb - xd) < 0:
                    total += 1
    return total


def layout(spec, do_transpose=True):
    by_layer = collections.defaultdict(list)
    for nid, n in spec.items():
        by_layer[n["layer"]].append(nid)
    for L in by_layer:
        by_layer[L].sort()
    children = collections.defaultdict(list)
    for nid, n in spec.items():
        for p in n["prereqs"]:
            if p in spec and p != nid:
                children[p].append(nid)
    layers = sorted(by_layer)

    for sweep in range(SWEEPS):
        if sweep % 2 == 0:
            for li in range(1, len(layers)):
                reorder_by_neighbors(by_layer, layers[li],
                                     lambda i: parents_of(i, spec))
        else:
            for li in range(len(layers) - 2, -1, -1):
                reorder_by_neighbors(by_layer, layers[li],
                                     lambda i: children.get(i, []))

    if do_transpose:
        for _ in range(TRANSPOSE_PASSES):
            improved = False
            for L in layers:
                order = by_layer[L]
                for i in range(len(order) - 1):
                    before = ordinal_crossings(by_layer, spec, children)
                    order[i], order[i + 1] = order[i + 1], order[i]
                    after = ordinal_crossings(by_layer, spec, children)
                    if after < before:
                        improved = True
                    else:
                        order[i], order[i + 1] = order[i + 1], order[i]
            if not improved:
                break

    xof = compute_x(layers, by_layer, spec)

    if do_transpose:
        for _ in range(TRANSPOSE_PASSES):
            improved = False
            for L in layers:
                order = by_layer[L]
                for i in range(len(order) - 1):
                    before = cross_count(xof, spec)
                    order[i], order[i + 1] = order[i + 1], order[i]
                    trial = compute_x(layers, by_layer, spec)
                    if cross_count(trial, spec) < before:
                        xof = trial
                        improved = True
                    else:
                        order[i], order[i + 1] = order[i + 1], order[i]
            if not improved:
                break

    return xof, by_layer, layers, children


# ═══════════════════════════════════════════════════════════════════════
# 步骤 0：验证复刻与 Java 输出一致
# ═══════════════════════════════════════════════════════════════════════
def verify(spec):
    dump = json.load(open("layout_dump.json", encoding="utf-8"))
    ref = {n["id"]: n for n in dump["nodes"]}
    xof, by_layer, layers, children = layout(spec)
    maxdx = 0.0
    diff = []
    for nid, p in ref.items():
        if nid not in xof:
            continue
        d = abs(xof[nid] - p["x"])
        if d > 1e-6:
            diff.append((nid, xof[nid], p["x"]))
        maxdx = max(maxdx, d)
    print("=== 步骤 0：复刻校验 ===")
    print("  Java 实际交叉数 =", len(crossings({i: p["x"] for i, p in ref.items()}, spec)))
    print("  复刻交叉数     =", len(crossings(xof, spec)))
    print("  x 坐标最大偏差 = %.9f" % maxdx)
    print("  不一致节点数   =", len(diff))
    if diff:
        for d in diff[:8]:
            print("    ", d)
    return xof, by_layer, layers, children, (maxdx < 1e-6)


# ═══════════════════════════════════════════════════════════════════════
def main():
    spec = load()
    xof, by_layer, layers, children, ok = verify(spec)
    print("  复刻可信:", ok)
    print()

    E = adjacent_edges(spec, xof)
    pairs = crossings(xof, spec)

    # ---- Q1/Q2：逐条列出交叉，并标注是否涉及多前置汇合 ----
    multi = {nid for nid in spec if len(parents_of(nid, spec)) >= 2}
    print("=== Q1/Q2：%d 条交叉明细 ===" % len(pairs))
    print("  （J=多前置汇合节点  S=单前置普通节点）")
    by_band = collections.defaultdict(list)
    for a, b in pairs:
        by_band[(spec[a[1]]["layer"])].append((a, b))
    for L in sorted(by_band):
        print("  --- 目标层 L%d：%d 条 ---" % (L, len(by_band[L])))
        for a, b in by_band[L]:
            ta, tb = a[1], b[1]
            fa = "J" if ta in multi else "S"
            fb = "J" if tb in multi else "S"
            print("    (%s %s→%s) × (%s %s→%s)" %
                  (fa, a[0], ta, fb, b[0], tb))

    # 汇总：多少条交叉至少一端是汇合
    with_join = sum(1 for a, b in pairs if a[1] in multi or b[1] in multi)
    with_join_multi = sum(1 for a, b in pairs if a[1] in multi and b[1] in multi)
    print()
    print("  含汇合节点的交叉 : %d / %d" % (with_join, len(pairs)))
    print("  两端都是汇合     : %d / %d" % (with_join_multi, len(pairs)))
    print("  两端都不是汇合   : %d / %d" % (len(pairs) - with_join, len(pairs)))

    # ---- S(v)：拓扑跨度 ----
    print()
    print("=== S(v) 拓扑跨度（多前置节点）===")
    print("  S(v) = max x(前置) - min x(前置)；越大汇合区域越宽")
    span = []
    for nid in multi:
        par = parents_of(nid, spec)
        xs = [xof[p] for p in par]
        span.append((max(xs) - min(xs), nid, spec[nid]["layer"], par))
    for s, nid, L, par in sorted(span, reverse=True):
        print("  S=%6.1f  %-16s L%-2d  前置=%s" % (s, nid, L, par))

    # ---- Q5：e2_parallel ----
    print()
    print("=== Q5：e2_parallel（单前置却参与 5 条交叉）===")
    if "e2_parallel" in spec:
        n = spec["e2_parallel"]
        par = parents_of("e2_parallel", spec)
        px = xof[par[0]] if par else 0
        cx = xof["e2_parallel"]
        order = by_layer[n["layer"]]
        idx = order.index("e2_parallel")
        print("  自身 L%d x=%.1f  前置 %s L%d x=%.1f" %
              (n["layer"], cx, par[0], spec[par[0]]["layer"], px))
        print("  水平偏移 = %.1f 世界单位（= %.1f 个 lane）" % (abs(cx - px), abs(cx - px) / LANE_STEP))
        print("  在 L%d 的序号 = %d / %d" % (n["layer"], idx, len(order) - 1))
        # 该层从左到右
        print("  同层左右邻居: %s" % order[max(0, idx - 2):idx + 3])

    # ---- Q6：era2_entry 的 8 个子节点 ----
    print()
    print("=== Q6：era2_entry 的子节点 ===")
    kids = children.get("era2_entry", [])
    print("  出度 =", len(kids))
    for k in kids:
        n = spec[k]
        eff = n["effects"][0] if n["effects"] else {}
        print("    %-18s L%-2d  %-28s %s" %
              (k, n["layer"], (n["note"] or "")[:28],
               (eff.get("factor", "").split(".")[-1] + " " + str(eff.get("value", ""))) if eff else ""))


if __name__ == "__main__":
    main()
