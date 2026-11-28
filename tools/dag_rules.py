"""
升级树 DAG 的规则引擎（纯函数，无 I/O，可单元测试）。

规则来源：
  - UPGRADE_TREE_GRAPH_DESIGN.md（拓扑、三维正交、向上延伸）
  - PREREQUISITE_MODEL.md（N of M 统一模型、空前置语义、分级隔离）
  - ARCH_DECISIONS.md AD-16（含 2026-11-28 全部补充裁决）

设计原则：
  1. **每条规则一个函数**，便于构造「只违反一条规则」的最小图做单测。
  2. **错误码稳定**，测试按码断言，不依赖文案。
  3. **无副作用**：不读文件、不碰注册表、不改全局状态。
     （这条是 PREREQUISITE_MODEL.md §6 的架构约束：规则层不得依赖数据加载层与 GUI。）

隔离（quarantine）模型见 PREREQUISITE_MODEL.md §7：
  内置数据出错 → 整体拒载；第三方数据出错 → 隔离该节点及其下游，不删边。
"""

from dataclasses import dataclass, field
from typing import Optional


# ---------------------------------------------------------------------------
# 数据模型
# ---------------------------------------------------------------------------

@dataclass
class PrereqGroup:
    """
    N of M 条件组（PREREQUISITE_MODEL.md §2）。

    `all` / `any` 是语法糖，解析后统一成 group：
      all  → min_required = len(nodes)
      any  → min_required = 1
    """
    nodes: list = field(default_factory=list)   # [node_id, ...]
    min_required: int = 1

    def validate(self, owner: str, res) -> bool:
        """返回该组是否合法（不合法则已写入 res.errors）。"""
        ok = True
        if self.min_required < 1:
            err(res, "PREREQ_MIN_REQUIRED",
                f"{owner}: min_required={self.min_required} 必须 >= 1")
            ok = False
        if not self.nodes:
            err(res, "PREREQ_EMPTY_GROUP",
                f"{owner}: 空 nodes 却设置了 min_required={self.min_required}")
            ok = False
        elif self.min_required > len(self.nodes):
            err(res, "PREREQ_TOO_MANY",
                f"{owner}: min_required={self.min_required} 超过候选数 {len(self.nodes)}")
            ok = False
        if len(set(self.nodes)) != len(self.nodes):
            dup = [x for x in set(self.nodes) if self.nodes.count(x) > 1]
            err(res, "PREREQ_DUPLICATE", f"{owner}: 候选重复 {dup}")
            ok = False
        if owner in self.nodes:
            err(res, "PREREQ_SELF", f"{owner}: 不能把自己作为前置")
            ok = False
        return ok


@dataclass
class Node:
    """一个升级节点。字段与 UPGRADE_TREE_GRAPH_DESIGN.md §2.1 一一对应。"""
    id: str
    layer: int
    kind: str                       # root / numeric / system / content / rule
    role: str                       # root / mainline / branch / sub_branch / junction / leaf_reward
    pacing: str                     # major_mechanism / minor_unlock / numeric_progression / milestone
    all: list = field(default_factory=list)      # 全部满足（语法糖）
    any: list = field(default_factory=list)      # 至少一个（语法糖）
    groups: list = field(default_factory=list)   # [PrereqGroup, ...]  N of M
    not_nodes: list = field(default_factory=list)
    max_level: int = 1
    enabled: bool = True
    era: Optional[int] = None
    era_entry: Optional[int] = None
    note: str = ""
    source: str = "builtin"          # builtin / datapack——决定隔离策略

    @property
    def era_rank(self) -> int:
        return self.era if self.era is not None else 0

    def all_prereq_ids(self) -> list:
        """所有前置 id（去重、保序），用于统一处理依赖关系。"""
        out = []
        for x in self.all + self.any:
            if x not in out:
                out.append(x)
        for g in self.groups:
            for x in g.nodes:
                if x not in out:
                    out.append(x)
        return out

    def effective_groups(self) -> list:
        """
        把 all / any 语法糖展开成统一 group 列表。

        **判定实现只走 groups 一套逻辑**（PREREQUISITE_MODEL.md §2.4）——
        否则 all 与 groups 两套路径迟早不一致。
        """
        groups = list(self.groups)
        if self.all:
            groups.append(PrereqGroup(nodes=list(self.all),
                                      min_required=len(self.all)))
        if self.any:
            groups.append(PrereqGroup(nodes=list(self.any), min_required=1))
        return groups

    def has_any_prereq(self) -> bool:
        return bool(self.all or self.any or self.groups)


class Issue:
    ERROR = "error"
    WARN = "warn"
    INFO = "info"

    def __init__(self, level: str, code: str, message: str):
        self.level = level
        self.code = code
        self.message = message

    def __repr__(self):
        return f"{self.level.upper()}[{self.code}] {self.message}"


@dataclass
class Result:
    errors: list = field(default_factory=list)
    warnings: list = field(default_factory=list)
    quarantined: dict = field(default_factory=dict)   # node_id -> reason
    reachable_all: set = field(default_factory=set)
    reachable_enabled: set = field(default_factory=set)
    forks: dict = field(default_factory=dict)
    pure_and_merges: list = field(default_factory=list)
    composite_merges: list = field(default_factory=list)

    @property
    def ok(self) -> bool:
        return not self.errors

    def codes(self, level=None) -> list:
        src = (self.errors if level == Issue.ERROR else
               self.warnings if level == Issue.WARN else
               self.errors + self.warnings)
        return [i.code for i in src]

    def has(self, code: str) -> bool:
        return code in self.codes()


def err(res, code, msg):
    res.errors.append(Issue(Issue.ERROR, code, msg))


def warn(res, code, msg):
    res.warnings.append(Issue(Issue.WARN, code, msg))


# ---------------------------------------------------------------------------
# 前置条件专项（PREREQUISITE_MODEL.md §4）
# ---------------------------------------------------------------------------

def rule_prereq_shape(res, nodes: dict):
    """每组 N of M 自身的形状校验。"""
    for n in nodes.values():
        for g in n.effective_groups():
            g.validate(n.id, res)


def rule_prereq_refs(res, nodes: dict):
    """前置引用必须存在、不得引用禁用节点、不得引用自己。"""
    for n in nodes.values():
        for p in n.all_prereq_ids():
            src = nodes.get(p)
            if src is None:
                err(res, "DANGLING", f"{n.id} 的前置 {p} 不存在")
                continue
            # 禁用节点不能作为启用节点的解锁条件（PREREQUISITE_MODEL §4.1）
            if n.enabled and not src.enabled:
                err(res, "ENABLED_DEPENDS_DISABLED",
                    f"启用节点 {n.id} 的前置 {p} 是禁用节点"
                    f"（会让该组有效候选数悄悄减少，可能导致永久不可解锁）")


def rule_prereq_not(res, nodes: dict):
    """not 条件引用必须存在。"""
    for n in nodes.values():
        for p in n.not_nodes:
            if p not in nodes:
                err(res, "DANGLING", f"{n.id} 的 not 条件引用 {p} 不存在")


# ---------------------------------------------------------------------------
# 拓扑规则
# ---------------------------------------------------------------------------

def rule_root(res, nodes: dict):
    roots = [n for n in nodes.values() if n.role == "root"]
    if len(roots) != 1:
        err(res, "ROOT_COUNT", f"应恰好 1 个 root，实际 {len(roots)}")
    for n in nodes.values():
        if n.role == "root" and n.has_any_prereq():
            err(res, "ROOT_HAS_PRE", f"{n.id} 是 root 却有前置")
        # 注意：非 root 无前置是**合法的**（PREREQUISITE_MODEL §3.1：
        # 空前置 = 无门槛可购买，不等于自动完成）。这里不再报错。
        if n.role != "root" and not n.has_any_prereq():
            warn(res, "NO_PREREQ", f"{n.id} 无前置条件（可无条件购买，确认是否有意）")


def rule_upward(res, nodes: dict):
    """所有连接只能向上：layer(目标) > layer(前置)。同层也禁止。"""
    for n in nodes.values():
        for p in n.all_prereq_ids():
            src = nodes.get(p)
            if src is None:
                continue
            if n.layer <= src.layer:
                kind = "同层" if n.layer == src.layer else "向下"
                err(res, "NOT_UPWARD",
                    f"{kind}连接：{p}(L{src.layer}) → {n.id}(L{n.layer})，"
                    f"要求 layer(目标) > layer(前置)")


def rule_cycle(res, nodes: dict):
    """
    循环依赖。**不删边**，只把环上的节点标记为隔离候选
    （PREREQUISITE_MODEL §7：删边可能让多前置要求变成免费解锁）。
    """
    color = {}
    in_cycle = set()

    def dfs(u, stack):
        color[u] = 1
        stack.append(u)
        for v in nodes[u].all_prereq_ids():
            if v not in nodes:
                continue
            if color.get(v, 0) == 1:
                # 截取栈中从 v 开始的部分 = 环
                if v in stack:
                    in_cycle.update(stack[stack.index(v):])
                else:
                    in_cycle.update({u, v})
            elif color.get(v, 0) == 0:
                dfs(v, stack)
        stack.pop()
        color[u] = 2

    for nid in nodes:
        if color.get(nid, 0) == 0:
            dfs(nid, [])

    for nid in sorted(in_cycle):
        err(res, "CYCLE", f"循环依赖涉及节点 {nid}（将按来源隔离，不删边）")


def rule_era_boundary(res, nodes: dict):
    """时代边界规则 A/B/C。"""
    entries = {n.era_entry: n for n in nodes.values() if n.era_entry}

    for k, entry in sorted(entries.items()):
        # A：前一时代严格低于入口（同层也禁止）
        for n in nodes.values():
            if n.era_entry == k:
                continue
            if n.era_rank < k and n.layer >= entry.layer:
                rel = "同层" if n.layer == entry.layer else "更高"
                err(res, "ERA_BELOW_ENTRY",
                    f"时代{k-1} 节点 {n.id}(L{n.layer}) {rel}于"
                    f"时代{k} 入口 {entry.id}(L{entry.layer})")
        # B：本时代严格高于入口
        for n in nodes.values():
            if n.era_entry == k or n.era_rank != k:
                continue
            if n.layer <= entry.layer:
                err(res, "ERA_ABOVE_ENTRY",
                    f"时代{k} 节点 {n.id}(L{n.layer}) 不高于入口 L{entry.layer}")
        # C：不得绕过入口
        for n in nodes.values():
            if n.era_entry == k or n.era_rank != k:
                continue
            for p in n.all_prereq_ids():
                src = nodes.get(p)
                if src is None or src.era_entry == k:
                    continue
                if src.era_rank < k:
                    err(res, "ERA_CROSS_WITHOUT_ENTRY",
                        f"时代{k} 节点 {n.id} 直接依赖时代{src.era_rank} 节点 {p}，"
                        f"绕过入口 {entry.id}")


def rule_pacing_buffer(res, nodes: dict):
    """major_mechanism 之间必须有 numeric_progression 缓冲（按 pacingRole）。"""
    def walk(nid, upstream, saw_num, seen):
        node = nodes.get(nid)
        if node is None or nid in seen:
            return
        seen = seen | {nid}
        if node.pacing == "major_mechanism":
            if upstream and not saw_num:
                warn(res, "NO_BUFFER",
                     f"{upstream} 与 {node.id} 之间没有 numeric_progression 缓冲")
            return
        now_num = saw_num or node.pacing == "numeric_progression"
        for p in node.all_prereq_ids():
            walk(p, upstream, now_num, seen)

    for n in nodes.values():
        if n.pacing != "major_mechanism":
            continue
        for p in n.all_prereq_ids():
            walk(p, n.id, False, set())


def rule_leaf(res, nodes: dict):
    for n in nodes.values():
        if n.role != "leaf_reward":
            continue
        dep = [m.id for m in nodes.values() if n.id in m.all_prereq_ids()]
        if dep:
            warn(res, "LEAF_HAS_CHILD", f"{n.id} 是 leaf_reward 却有后继 {dep}")


def rule_orphan(res, nodes: dict):
    for n in nodes.values():
        if n.role == "root":
            continue
        has_next = any(n.id in m.all_prereq_ids() for m in nodes.values())
        if not n.has_any_prereq() and not has_next:
            warn(res, "ORPHAN", f"{n.id} 无前置也无后继")


def rule_disabled_note(res, nodes: dict):
    for n in nodes.values():
        if not n.enabled and not n.note:
            warn(res, "DISABLED_NO_NOTE", f"{n.id} 被禁用但没有说明原因")


# ---------------------------------------------------------------------------
# 分级隔离（PREREQUISITE_MODEL.md §7）
# ---------------------------------------------------------------------------

def compute_quarantine(res, nodes: dict):
    """
    基于已报告的硬错误，构造「应被隔离的节点集合」。

    规则：
      - builtin 节点出错 → 不隔离（内置数据应当直接拒载，由调用方决定）
      - datapack 节点出错 → 隔离该节点
      - 隔离传播：任何以被隔离节点为前置的节点也隔离
    """
    seeds = set()

    # 环涉及的点（从错误信息里取，或重新算一遍更可靠）
    color = {}
    in_cycle = set()

    def dfs(u, stack):
        color[u] = 1
        stack.append(u)
        for v in nodes[u].all_prereq_ids():
            if v not in nodes:
                continue
            if color.get(v, 0) == 1:
                if v in stack:
                    in_cycle.update(stack[stack.index(v):])
            elif color.get(v, 0) == 0:
                dfs(v, stack)
        stack.pop()
        color[u] = 2

    for nid in nodes:
        if color.get(nid, 0) == 0:
            dfs(nid, [])

    for nid in in_cycle:
        if nodes[nid].source != "builtin":
            seeds.add(nid)

    # 悬空引用 / 形状非法的 datapack 节点
    for n in nodes.values():
        if n.source == "builtin":
            continue
        bad = False
        for g in n.effective_groups():
            if g.min_required < 1 or not g.nodes or g.min_required > len(g.nodes):
                bad = True
        for p in n.all_prereq_ids() + n.not_nodes:
            if p not in nodes:
                bad = True
        if bad:
            seeds.add(n.id)

    # 传播
    changed = True
    while changed:
        changed = False
        for n in nodes.values():
            if n.id in seeds:
                continue
            if any(p in seeds for p in n.all_prereq_ids()):
                if n.source != "builtin":
                    seeds.add(n.id)
                    changed = True

    for nid in sorted(seeds):
        res.quarantined[nid] = "依赖链含错误节点，已隔离"


# ---------------------------------------------------------------------------
# 可达性与统计
# ---------------------------------------------------------------------------

def compute_reachability(res, nodes: dict):
    root = next((n for n in nodes.values() if n.role == "root"), None)
    if root is None:
        return
    seen = set()

    def mark(nid):
        if nid in seen:
            return
        seen.add(nid)
        for m in nodes.values():
            if nid in m.all_prereq_ids():
                mark(m.id)

    mark(root.id)
    res.reachable_all = seen
    res.reachable_enabled = {i for i in seen if nodes[i].enabled}

    for nid, n in nodes.items():
        if nid in seen or nid in res.quarantined:
            continue
        if n.enabled:
            err(res, "UNREACHABLE_ENABLED", f"启用节点不可达：{nid}")
        else:
            warn(res, "UNREACHABLE_SAMPLE", f"禁用/样例节点不可达：{nid}")


def compute_topology_stats(res, nodes: dict):
    forks = {}
    for n in nodes.values():
        for p in n.all_prereq_ids():
            forks.setdefault(p, set()).add(n.id)
    res.forks = {k: sorted(v) for k, v in forks.items() if len(v) >= 2}

    for n in nodes.values():
        total = len(n.all_prereq_ids())
        if total < 2:
            continue
        # 纯 AND：所有组都是全满足，且只有一组
        groups = n.effective_groups()
        is_pure_all = (not n.any and not n.groups and len(n.all) >= 2)
        if is_pure_all:
            res.pure_and_merges.append(n.id)
        else:
            res.composite_merges.append(n.id)


def rule_era_entry_or_branch(res, nodes: dict):
    """时代入口的 any 分支必须至少有一个可用。"""
    for n in nodes.values():
        if not n.era_entry or not n.any:
            continue
        live = [p for p in n.any if p in nodes and nodes[p].enabled]
        if not live:
            err(res, "ERA_OR_DEAD", f"{n.id} 的 OR 分支没有可用节点")


# ---------------------------------------------------------------------------
# 总入口
# ---------------------------------------------------------------------------

def validate(node_list, strict_sources=("builtin",)) -> Result:
    """
    跑全部规则。

    strict_sources：哪些来源的错误算「拒载级」（默认只有 builtin）。
    其余来源的错误会被转换成隔离（见 compute_quarantine）。
    """
    res = Result()
    nodes = {n.id: n for n in node_list}

    rule_prereq_shape(res, nodes)
    rule_prereq_refs(res, nodes)
    rule_prereq_not(res, nodes)
    rule_root(res, nodes)
    rule_upward(res, nodes)
    rule_cycle(res, nodes)
    rule_era_boundary(res, nodes)
    rule_era_entry_or_branch(res, nodes)
    rule_pacing_buffer(res, nodes)
    rule_leaf(res, nodes)
    rule_orphan(res, nodes)
    rule_disabled_note(res, nodes)

    compute_quarantine(res, nodes)
    compute_reachability(res, nodes)
    compute_topology_stats(res, nodes)

    return res
