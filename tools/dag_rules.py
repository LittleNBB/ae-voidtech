"""
升级树 DAG 的规则引擎（纯函数，无 I/O，可单元测试）。

规则来源：
  - UPGRADE_TREE_GRAPH_DESIGN.md（拓扑、三维正交、向上延伸）
  - ARCH_DECISIONS.md AD-16（含 2026-11-28 六项补充裁决）
  - 时代边界规则 A/B/C/D（2026-11-28 补充裁决）

设计原则：**每个规则独立成一个函数**，这样单元测试可以单独构造
一个只违反该规则的最小图，断言「只有它会报错」，避免规则互相掩盖。
"""

from dataclasses import dataclass, field
from typing import Optional


# ---------------------------------------------------------------------------
# 数据模型
# ---------------------------------------------------------------------------

@dataclass
class Node:
    """一个升级节点。字段与 UPGRADE_TREE_GRAPH_DESIGN.md §2.1 一一对应。"""
    id: str
    layer: int
    kind: str                       # root / numeric / system / content / rule
    role: str                       # root / mainline / branch / sub_branch / junction / leaf_reward
    pacing: str                     # major_mechanism / minor_unlock / numeric_progression / milestone
    pre: list = field(default_factory=list)      # [(id, min_level)] —— AND 组
    pre_any: list = field(default_factory=list)  # [(id, min_level)] —— OR 组（可空）
    max_level: int = 1
    enabled: bool = True
    era: Optional[int] = None        # 1/2/3…；root 用 None（视为 0）
    era_entry: Optional[int] = None  # 若本节点是「时代 N 的入口」，值为 N
    note: str = ""

    @property
    def era_rank(self) -> int:
        """None（root）视为 0，这样比较时不用到处判空。"""
        return self.era if self.era is not None else 0


class Issue:
    """一条校验结果。code 用于测试精确断言，message 给人看。"""

    ERROR = "error"
    WARN = "warn"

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
    reachable_all: set = field(default_factory=set)      # 拓扑可达（含禁用）
    reachable_enabled: set = field(default_factory=set)  # 其中启用的
    forks: dict = field(default_factory=dict)
    pure_and_merges: list = field(default_factory=list)      # 只有 all，无 any
    composite_merges: list = field(default_factory=list)     # 有 all 且有 any

    @property
    def ok(self) -> bool:
        return not self.errors

    def codes(self, level=None) -> list:
        src = self.errors if level == Issue.ERROR else (
            self.warnings if level == Issue.WARN else self.errors + self.warnings)
        return [i.code for i in src]

    def has(self, code: str) -> bool:
        return code in self.codes()


def err(res: Result, code: str, msg: str):
    res.errors.append(Issue(Issue.ERROR, code, msg))


def warn(res: Result, code: str, msg: str):
    res.warnings.append(Issue(Issue.WARN, code, msg))


# ---------------------------------------------------------------------------
# 规则实现（每个函数只管一条规则）
# ---------------------------------------------------------------------------

def rule_dangling(res: Result, nodes: dict):
    """悬空引用：前置指向不存在的节点。"""
    for n in nodes.values():
        for (p, _lv) in n.pre + n.pre_any:
            if p not in nodes:
                err(res, "DANGLING", f"{n.id} 的前置 {p} 不存在")


def rule_cycle(res: Result, nodes: dict):
    """循环依赖。独立于层序：无环不代表向上，向上也不代表无环。"""
    color = {}

    def dfs(u):
        color[u] = 1
        for (v, _lv) in nodes[u].pre + nodes[u].pre_any:
            if v not in nodes:
                continue
            if color.get(v, 0) == 1:
                err(res, "CYCLE", f"循环依赖：{u} → {v}")
            elif color.get(v, 0) == 0:
                dfs(v)
        color[u] = 2

    for nid in nodes:
        if color.get(nid, 0) == 0:
            dfs(nid)


def rule_upward(res: Result, nodes: dict):
    """
    所有连接只能向上：layer(目标) > layer(前置)。
    同层也禁止 —— 时代入口是边界，不能与任何节点并列。
    """
    for n in nodes.values():
        for (p, _lv) in n.pre + n.pre_any:
            src = nodes.get(p)
            if src is None:
                continue
            if n.layer <= src.layer:
                kind = "同层" if n.layer == src.layer else "向下"
                err(res, "NOT_UPWARD",
                    f"{kind}连接：{p}(L{src.layer}) → {n.id}(L{n.layer})，"
                    f"要求 layer(目标) > layer(前置)")


def rule_root(res: Result, nodes: dict):
    """root 必须恰好一个、无前置；非 root 必须有前置。"""
    roots = [n for n in nodes.values() if n.role == "root"]
    if len(roots) != 1:
        err(res, "ROOT_COUNT", f"应恰好 1 个 root，实际 {len(roots)}")
    for n in nodes.values():
        if n.role == "root" and n.pre:
            err(res, "ROOT_HAS_PRE", f"{n.id} 是 root 却有前置")
        if n.role != "root" and not n.pre:
            err(res, "NO_PRE", f"{n.id} 是非 root 却无前置")


def rule_enabled_not_depend_disabled(res: Result, nodes: dict):
    """启用节点不得依赖禁用节点（删占位会把实际升级树弄断）。"""
    for n in nodes.values():
        if not n.enabled:
            continue
        for (p, _lv) in n.pre + n.pre_any:
            src = nodes.get(p)
            if src is not None and not src.enabled:
                err(res, "ENABLED_DEPENDS_DISABLED",
                    f"启用节点 {n.id} 依赖禁用节点 {p}")


def rule_era_boundary(res: Result, nodes: dict):
    """
    时代边界规则 A/B/C（2026-11-28 裁决）。

    A：前一时代所有节点严格低于下一时代的入口（同层也禁止）
    B：本时代普通节点严格高于本时代入口
    C：前一时代节点不能绕过入口，直接成为后一时代普通节点的前置
    """
    entries = {n.era_entry: n for n in nodes.values() if n.era_entry}

    for k, entry in sorted(entries.items()):
        # ---- 规则 A ----
        for n in nodes.values():
            if n.era_entry == k:
                continue  # 入口本身不参与
            if n.era_rank < k and n.layer >= entry.layer:
                relation = "同层" if n.layer == entry.layer else "更高"
                err(res, "ERA_BELOW_ENTRY",
                    f"时代{k - 1} 节点 {n.id}(L{n.layer}) {relation}于"
                    f"时代{k} 入口 {entry.id}(L{entry.layer})，"
                    f"要求前一时代全部严格低于入口")

        # ---- 规则 B ----
        for n in nodes.values():
            if n.era_entry == k or n.era_rank != k:
                continue
            if n.layer <= entry.layer:
                err(res, "ERA_ABOVE_ENTRY",
                    f"时代{k} 节点 {n.id}(L{n.layer}) 不高于入口 "
                    f"{entry.id}(L{entry.layer})，要求严格高于")

        # ---- 规则 C ----
        for n in nodes.values():
            if n.era_entry == k or n.era_rank != k:
                continue
            for (p, _lv) in n.pre + n.pre_any:
                src = nodes.get(p)
                if src is None:
                    continue
                if src.era_entry == k:
                    continue  # 直接依赖入口是允许的
                if src.era_rank < k:
                    err(res, "ERA_CROSS_WITHOUT_ENTRY",
                        f"时代{k} 节点 {n.id} 直接依赖时代{src.era_rank} 节点 {p}，"
                        f"绕过了入口 {entry.id}")


def rule_pacing_buffer(res: Result, nodes: dict):
    """
    重大机制之间必须有数值缓冲（按 pacingRole，不按 nodeType）。

    只对 major_mechanism 生效：从它往上追溯，若在没有经过
    numeric_progression 的情况下又遇到另一个 major_mechanism，则报警。
    """
    def walk(nid, upstream_major, saw_numeric, visiting):
        node = nodes.get(nid)
        if node is None or nid in visiting:
            return
        visiting = visiting | {nid}

        if node.pacing == "major_mechanism":
            if upstream_major and not saw_numeric:
                warn(res, "NO_BUFFER",
                     f"{upstream_major} 与 {node.id} 两个 major_mechanism 之间"
                     f"没有 numeric_progression 缓冲")
            return

        now_num = saw_numeric or node.pacing == "numeric_progression"
        for (p, _lv) in node.pre + node.pre_any:
            walk(p, upstream_major, now_num, visiting)

    for n in nodes.values():
        if n.pacing != "major_mechanism":
            continue
        for (p, _lv) in n.pre + n.pre_any:
            walk(p, n.id, False, set())


def rule_leaf(res: Result, nodes: dict):
    """leaf_reward 不应有后继（它是终点）。"""
    for n in nodes.values():
        if n.role != "leaf_reward":
            continue
        dep = [m.id for m in nodes.values()
               if n.id in [p for (p, _lv) in m.pre + m.pre_any]]
        if dep:
            warn(res, "LEAF_HAS_CHILD", f"{n.id} 是 leaf_reward 却有后继：{dep}")


def rule_orphan(res: Result, nodes: dict):
    """孤立节点：无前置也无后继（root 除外）。"""
    for n in nodes.values():
        if n.role == "root":
            continue
        has_next = any(n.id in [p for (p, _lv) in m.pre + m.pre_any]
                       for m in nodes.values())
        if not n.pre and not n.pre_any and not has_next:
            warn(res, "ORPHAN", f"{n.id} 无前置也无后继")


def rule_disabled_note(res: Result, nodes: dict):
    """禁用节点必须写明原因。"""
    for n in nodes.values():
        if not n.enabled and not n.note:
            warn(res, "DISABLED_NO_NOTE", f"{n.id} 被禁用但没有说明原因")


def compute_reachability(res: Result, nodes: dict):
    """从 root 反向标记可达节点，并区分「启用的」与「仅拓扑的」。"""
    root = next((n for n in nodes.values() if n.role == "root"), None)
    if root is None:
        return

    seen = set()

    def mark(nid):
        if nid in seen:
            return
        seen.add(nid)
        for m in nodes.values():
            if nid in [p for (p, _lv) in m.pre + m.pre_any]:
                mark(m.id)

    mark(root.id)

    res.reachable_all = seen
    res.reachable_enabled = {i for i in seen if nodes[i].enabled}

    for nid, n in nodes.items():
        if nid in seen:
            continue
        if n.enabled:
            err(res, "UNREACHABLE_ENABLED", f"启用节点不可达：{nid}")
        else:
            warn(res, "UNREACHABLE_SAMPLE", f"样例/禁用节点不可达：{nid}")


def compute_topology_stats(res: Result, nodes: dict):
    """统计分岔 / 汇合，并分开计「纯 AND」与「复合 AND+OR」。"""
    forks = {}
    for n in nodes.values():
        for (p, _lv) in n.pre + n.pre_any:
            forks.setdefault(p, set()).add(n.id)
    res.forks = {k: sorted(v) for k, v in forks.items() if len(v) >= 2}

    for n in nodes.values():
        if len(n.pre) + len(n.pre_any) < 2:
            continue
        if n.pre_any:
            res.composite_merges.append(n.id)   # AND + OR
        else:
            res.pure_and_merges.append(n.id)    # 纯 AND


def rule_era_entry_or_branch(res: Result, nodes: dict):
    """时代入口的 OR 分支必须是存在且启用的节点。"""
    for n in nodes.values():
        if not n.era_entry:
            continue
        if not n.pre_any:
            continue
        live = [p for (p, _lv) in n.pre_any if p in nodes and nodes[p].enabled]
        if not live:
            err(res, "ERA_OR_DEAD", f"{n.id} 的 OR 分支没有一个是可用的启用节点")


# ---------------------------------------------------------------------------
# 总入口
# ---------------------------------------------------------------------------

def validate(node_list) -> Result:
    """跑全部规则。顺序固定，便于测试断言。"""
    res = Result()
    nodes = {n.id: n for n in node_list}

    rule_dangling(res, nodes)
    rule_root(res, nodes)
    rule_upward(res, nodes)
    rule_cycle(res, nodes)
    rule_era_boundary(res, nodes)
    rule_enabled_not_depend_disabled(res, nodes)
    rule_era_entry_or_branch(res, nodes)
    rule_pacing_buffer(res, nodes)
    rule_leaf(res, nodes)
    rule_orphan(res, nodes)
    rule_disabled_note(res, nodes)

    compute_reachability(res, nodes)
    compute_topology_stats(res, nodes)

    return res
