# 用与 UpgradeTreeValidator 相同的规则自查生成的树。
import json, os

BASE = "src/main/resources/data/voidcore/voidcore/upgrade_node"
L = {}
for f in os.listdir(BASE):
    if f.endswith(".json"):
        L[f[:-5]] = json.load(open(os.path.join(BASE, f), encoding="utf-8"))

errs = []
warns = []

# 规则：所有连接只能向上
for nid, d in L.items():
    for p in list(d["prerequisites"]["all"]) + list(d["prerequisites"]["any"]):
        if p not in L:
            errs.append("DANGLING %s -> %s" % (nid, p))
        elif d["layer"] <= L[p]["layer"]:
            errs.append("NOT_UPWARD %s(L%s) -> %s(L%s)"
                        % (p, L[p]["layer"], nid, d["layer"]))
    for g in d["prerequisites"].get("groups", []):
        for p in g["nodes"]:
            if p not in L:
                errs.append("DANGLING %s -> %s" % (nid, p))
            elif d["layer"] <= L[p]["layer"]:
                errs.append("NOT_UPWARD %s -> %s" % (p, nid))

# era 边界：入口、跨代
entries = {}
for nid, d in L.items():
    if d.get("era_entry"):
        entries[d["era_entry"]] = (nid, d)

for nid, d in L.items():
    e = d.get("era")
    if e is None or e < 2:
        continue
    key = "era%d_entry" % e
    if key not in entries:
        errs.append("ERA_ENTRY_MISSING era%d" % e)
        continue
    eid, ed = entries[key]
    if nid != eid and d["layer"] <= ed["layer"]:
        errs.append("ERA_ABOVE_ENTRY %s(L%s) <= %s(L%s)"
                    % (nid, d["layer"], eid, ed["layer"]))
    for p in list(d["prerequisites"]["all"]) + list(d["prerequisites"]["any"]):
        if p in L and L[p].get("era") is not None and L[p]["era"] < e and nid != eid:
            errs.append("ERA_CROSS_WITHOUT_ENTRY %s -> %s" % (nid, p))

# 时代 k-1 节点不得高于时代 k 入口
for k in (2,):
    if "era%d_entry" % k in entries:
        eid, ed = entries["era%d_entry" % k]
        for nid, d in L.items():
            if d.get("era") == k - 1 and d["layer"] >= ed["layer"]:
                errs.append("ERA_BELOW_ENTRY %s(L%s) >= %s(L%s)"
                            % (nid, d["layer"], eid, ed["layer"]))

# costs 数量（Phase 3：只能 0 或 1 条）
for nid, d in L.items():
    c = d.get("costs", [])
    if len(c) > 1:
        warns.append("COST_COUNT_INVALID %s 有 %d 条" % (nid, len(c)))

num = sum(1 for d in L.values() if d["kind"] == "numeric")
mech = sum(1 for d in L.values() if d["kind"] == "system")
e2 = sum(1 for d in L.values() if d.get("era") == 2)
maxlayer = max(d["layer"] for d in L.values())

print("节点总数 = %d" % len(L))
print("  数值节点 = %d" % num)
print("  机制节点 = %d" % mech)
print("  root     = 1")
print("  时代Ⅱ    = %d" % e2)
print("最大 layer = %d" % maxlayer)
print("错误 = %d，警告 = %d" % (len(errs), len(warns)))
for e in errs[:20]:
    print("  [ERR]", e)
for w in warns[:10]:
    print("  [WARN]", w)
