# -*- coding: utf-8 -*-
"""
拓扑敏感性分析：区分「布局算法问题」与「拓扑结构问题」。

依赖 diag_crossings.py（已校验与 Java TreeLayout 逐坐标一致，偏差 0.0）。

实验设计：
  A. 单边消融      —— 删一条前置边，交叉减少多少
  B. 汇合位置扫描  —— 冻结顺序，只滑汇合节点的 x（隔离布局算法的影响）
  C. 全局 x 优化   —— 冻结顺序，自由调 x（看 PAVA 给的 x 是否最优）
  D. 全局重排      —— 允许改顺序，模拟退火（看能否突破 33）
  E. 假想拓扑      —— 改前置关系，看交叉会变成多少
"""
import json, collections, random, math, copy, sys, time
import diag_crossings as D

spec = D.load()
xof, by_layer, layers, children = D.layout(spec)
BASE_CROSS = D.cross_count(xof, spec)


# ---------------------------------------------------------------- 快速路径
def pava_layout(order_map, s):
    """固定顺序，只算 PAVA 坐标。返回 (交叉数, x)。"""
    bl = collections.defaultdict(list)
    for nid, n in s.items():
        bl[n["layer"]].append(nid)
    for L in bl:
        bl[L] = list(order_map.get(L, sorted(bl[L])))
    ls = sorted(bl)
    x = D.compute_x(ls, bl, s)
    return D.cross_count(x, s), x


CUR_ORDER = {L: list(by_layer[L]) for L in by_layer}
print("基准交叉 =", BASE_CROSS, "｜ 层数 =", len(layers),
      "｜ 节点 =", len(spec))
print()

WHICH = sys.argv[1] if len(sys.argv) > 1 else "all"

# ═══════════════════════════════════════════════════════════════
if WHICH in ("all", "A"):
    print("=" * 74)
    print("A. 单边消融：删掉这条前置边后，总交叉减少多少（完整重跑布局）")
    print("=" * 74)
    t0 = time.time()
    results = []
    for nid in list(spec):
        for p in list(spec[nid]["prereqs"]):
            if p not in spec:
                continue
            s2 = copy.deepcopy(spec)
            s2[nid]["prereqs"] = [q for q in s2[nid]["prereqs"] if q != p]
            if not s2[nid]["prereqs"]:
                continue
            x2, _, _, _ = D.layout(s2)
            c = D.cross_count(x2, s2)
            results.append((BASE_CROSS - c, p, nid, len(s2[nid]["prereqs"])))
    results.sort(reverse=True)
    print("  Δ交叉  边                                    删后前置数")
    for delta, p, nid, left in results[:22]:
        mark = "  ★" if delta >= 3 else ("  ·" if delta > 0 else "")
        print("  %+4d   %-18s → %-18s %d%s" % (delta, p, nid, left, mark))
    print()
    pos = [r for r in results if r[0] > 0]
    print("  有帮助的边（删了交叉减少）: %d / %d" % (len(pos), len(results)))
    print("  无影响的边               : %d" % sum(1 for r in results if r[0] == 0))
    print("  删了反而变多的边         : %d" % sum(1 for r in results if r[0] < 0))
    print("  耗时 %.1f 秒" % (time.time() - t0))
    print()

# ═══════════════════════════════════════════════════════════════
if WHICH in ("all", "B"):
    print("=" * 74)
    print("B. 汇合位置扫描：冻结顺序，只把单个汇合节点滑到不同 x")
    print("=" * 74)
    multi = [n for n in spec if len(D.parents_of(n, spec)) >= 2]

    def with_override(over):
        x2 = dict(xof)
        x2.update(over)
        return D.cross_count(x2, spec)

    print("  节点             当前x    当前交叉  最佳x    最佳交叉  Δ    位置")
    for nid in sorted(multi, key=lambda n: -abs(xof[n])):
        par = D.parents_of(nid, spec)
        xs = [xof[p] for p in par]
        lo, hi = min(xs), max(xs)
        cur = xof[nid]
        curc = BASE_CROSS
        best = (curc, cur, "当前")
        t = lo - 300.0
        while t <= hi + 300.0:
            c = with_override({nid: t})
            if c < best[0]:
                best = (c, t, "区间内" if lo <= t <= hi else "区间外")
            t += 10.0
        if best[0] < curc:
            print("  %-16s %7.1f  %6d   %7.1f  %6d  %+3d  %s"
                  % (nid, cur, curc, best[1], best[0], best[0] - curc, best[2]))
    print("  （只列出滑动能改善的节点；其余节点当前 x 已是该方向上的最优）")
    print()

# ═══════════════════════════════════════════════════════════════
if WHICH in ("all", "C"):
    print("=" * 74)
    print("C. 全局 x 优化：冻结层内顺序，但允许 x 在最小间距约束下自由调整")
    print("=" * 74)
    # 每个节点独立地在其「允许区间」内滑动（相邻节点之间保持 >= LANE_STEP）
    x2 = dict(xof)
    improved_rounds = 0
    for rnd in range(30):
        changed = False
        for L in layers:
            order = CUR_ORDER[L]
            for i, nid in enumerate(order):
                lo = -1e9 if i == 0 else x2[order[i - 1]] + D.LANE_STEP
                hi = 1e9 if i == len(order) - 1 else x2[order[i + 1]] - D.LANE_STEP
                if lo > hi:
                    continue
                cur = x2[nid]
                best = (D.cross_count(x2, spec), cur)
                steps = 24
                for k in range(steps + 1):
                    t = lo + (hi - lo) * k / steps
                    if abs(t - cur) < 1e-9:
                        continue
                    trial = dict(x2)
                    trial[nid] = t
                    c = D.cross_count(trial, spec)
                    if c < best[0]:
                        best = (c, t)
                if best[1] != cur:
                    x2[nid] = best[1]
                    changed = True
        if not changed:
            break
        improved_rounds += 1
        # 重新归一化（保持包围盒中心不漂）
    final = D.cross_count(x2, spec)
    print("  冻结顺序、自由调 x 后：交叉 %d → %d （Δ%+d），迭代 %d 轮"
          % (BASE_CROSS, final, final - BASE_CROSS, improved_rounds))
    print("  结论：%s" % ("PAVA 的 x 不是最优，交叉有 %d 条可通过纯位置调整消除"
                      % (BASE_CROSS - final) if final < BASE_CROSS
                      else "PAVA 的 x 在「给定顺序」下已达局部最优，交叉不由位置造成"))
    print()

# ═══════════════════════════════════════════════════════════════
if WHICH in ("all", "D"):
    print("=" * 74)
    print("D. 全局重排：允许改变层内顺序，模拟退火（快速路径，不回跑换位）")
    print("=" * 74)
    start, _ = pava_layout(CUR_ORDER, spec)
    print("  起点（真实流水线顺序的 PAVA）交叉 =", start)
    random.seed(999)
    best_overall, best_order = start, {L: list(v) for L, v in CUR_ORDER.items()}
    T0, T1, ITER = 5.0, 0.02, 8000
    for restart in range(8):
        order = {L: list(v) for L, v in CUR_ORDER.items()}
        if restart:
            for L in order:
                n = len(order[L])
                for _ in range(min(n, restart)):
                    i, j = random.randrange(n), random.randrange(n)
                    order[L][i], order[L][j] = order[L][j], order[L][i]
        cur, _ = pava_layout(order, spec)
        T = T0
        for it in range(ITER):
            cand = [l for l in layers if len(order[l]) > 1]
            L = random.choice(cand)
            n = len(order[L])
            i, j = random.randrange(n), random.randrange(n)
            if i == j:
                continue
            order[L][i], order[L][j] = order[L][j], order[L][i]
            new, _ = pava_layout(order, spec)
            if new <= cur or random.random() < math.exp((cur - new) / max(T, 1e-9)):
                cur = new
                if new < best_overall:
                    best_overall, best_order = new, {k: list(v) for k, v in order.items()}
            else:
                order[L][i], order[L][j] = order[L][j], order[L][i]
            T = T0 * (T1 / T0) ** (it / ITER)
        print("    restart %d：局部最优 %d ｜ 全局最优 %d" % (restart, cur, best_overall))
    print()
    print("  退火最优 = %d（起点 %d，改善 %+d）" % (best_overall, start, best_overall - start))
    print("  结论：%s" % ("顺序空间里还有 %d 条可消除，当前换位启发式不够"
                      % (start - best_overall) if best_overall < start
                      else "顺序空间已到局部最优，交叉不是排序造成的"))
    print()

# ═══════════════════════════════════════════════════════════════
if WHICH in ("all", "E"):
    print("=" * 74)
    print("E. 假想拓扑实验（不落盘，只测交叉会变成多少）")
    print("=" * 74)

    def trial(name, mutate):
        s2 = copy.deepcopy(spec)
        mutate(s2)
        try:
            x2, _, _, _ = D.layout(s2)
            c = D.cross_count(x2, s2)
            print("  %-48s 交叉 %2d  (Δ%+d)" % (name, c, c - BASE_CROSS))
        except Exception as e:
            print("  %-48s 失败: %s" % (name, e))

    def near_only(s, nid):
        if nid not in s:
            return
        par = D.parents_of(nid, s)
        if len(par) < 2:
            return
        near = min(par, key=lambda p: abs(xof[p] - xof[nid]))
        s[nid]["prereqs"] = [near]

    trial("E0 现状", lambda s: None)
    trial("E1 仅 j_thr_con 改最近前置", lambda s: near_only(s, "j_thr_con"))
    trial("E2 仅 j_out_void 改最近前置", lambda s: near_only(s, "j_out_void"))
    trial("E3 仅 j_void_b2 改最近前置", lambda s: near_only(s, "j_void_b2"))
    trial("E4 仅 j_top 改最近前置", lambda s: near_only(s, "j_top"))
    trial("E5 L5 两个汇合都改最近前置",
          lambda s: (near_only(s, "j_thr_con"), near_only(s, "j_out_void")))
    trial("E6 L7 四个汇合都改最近前置",
          lambda s: [near_only(s, n) for n in
                     ["j_void_b2", "j_top", "j_ratio_fast", "j_cap_eff"]])

    def d4(s):
        if "e2_parallel" not in s:
            return
        cands = [n for n in s if s[n]["layer"] == 10]
        if cands:
            near = min(cands, key=lambda n: abs(xof[n] - xof["e2_parallel"]))
            s["e2_parallel"]["prereqs"] = [near]

    trial("E7 e2_parallel 改挂同层 x 最近的 L10 节点", d4)
    trial("E8 E5 + E7", lambda s: (near_only(s, "j_thr_con"),
                                  near_only(s, "j_out_void"), d4(s)))
    print()
