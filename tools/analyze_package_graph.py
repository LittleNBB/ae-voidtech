#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""包级依赖分析：真 SCC + 最小反馈边集（近似）。

关键教训（2026-12-02）：
    只认 `import` 语句会**严重低估**耦合。本项目有 112 处用全限定名
    （`dev.voidcore.upgrade.queue.UpgradeQueue`）直接引用、不写 import。
    第一版分析漏掉这些，把 17 包巨环算成 16 包、把"需 4 步拆环"算成可行。
    本脚本同时解析 import 与全限定名。

用法：
    python tools/analyze_package_graph.py
"""

from __future__ import annotations

import itertools
import pathlib
import re
import sys
from collections import defaultdict

SRC_ROOT = pathlib.Path(__file__).resolve().parent.parent / "src" / "main" / "java"

PKG_RE = re.compile(r"(?m)^\s*package\s+([\w.]+);")
IMPORT_RE = re.compile(r"(?m)^\s*import\s+(?:static\s+)?(dev\.voidcore[\w.]*);")
FQ_RE = re.compile(r"dev\.voidcore\.[a-z][\w.]*\.[A-Z]\w*")


def build_graph() -> tuple[set[str], dict[tuple[str, str], int]]:
    files = {}
    for f in SRC_ROOT.rglob("*.java"):
        text = f.read_text(encoding="utf-8", errors="replace")
        m = PKG_RE.search(text)
        if m:
            files[f] = (m.group(1), text)

    packages = sorted({pkg for pkg, _ in files.values()})

    def pkg_of_fqn(name: str) -> str:
        return name.rsplit(".", 1)[0]

    edges: dict[tuple[str, str], int] = defaultdict(int)
    for (src_pkg, text) in files.values():
        targets = set()
        # (a) import 语句
        for imp in IMPORT_RE.findall(text):
            targets.add(pkg_of_fqn(imp))
        # (b) 全限定名引用 —— 但**必须跳过注释行**。
        #     本项目注释率约 50%，作者在 Javadoc 里大量写 {@code dev.voidcore.X}，
        #     把这些算成依赖会产生假阳性（实测 29 行注释命中，其中 2 条曾污染边集）。
        for line in text.splitlines():
            stripped = line.strip()
            if stripped.startswith(("*", "//", "/*")):
                continue
            for fqn in FQ_RE.findall(line):
                targets.add(pkg_of_fqn(fqn))
        for tgt in targets:
            if tgt in packages and tgt != src_pkg:
                edges[(src_pkg, tgt)] += 1
    return set(packages), dict(edges)


def tarjan(nodes: set[str], edges: dict[tuple[str, str], int]) -> list[list[str]]:
    adj = defaultdict(set)
    for (a, b) in edges:
        adj[a].add(b)

    index = {}
    low = {}
    on_stack = set()
    stack: list[str] = []
    counter = [0]
    out: list[list[str]] = []

    def strong_connect(v: str) -> None:
        index[v] = low[v] = counter[0]
        counter[0] += 1
        stack.append(v)
        on_stack.add(v)
        for w in adj[v]:
            if w not in index:
                strong_connect(w)
                low[v] = min(low[v], low[w])
            elif w in on_stack:
                low[v] = min(low[v], index[w])
        if low[v] == index[v]:
            comp = []
            while True:
                w = stack.pop()
                on_stack.discard(w)
                comp.append(w)
                if w == v:
                    break
            if len(comp) > 1:
                out.append(comp)

    for n in nodes:
        if n not in index:
            strong_connect(n)
    return out


def find_cycle(nodes: set[str], edges: dict[tuple[str, str], int]) -> list[tuple[str, str]] | None:
    """返回任意一条有向环（边列表），无环返回 None。"""
    adj = defaultdict(list)
    for (a, b) in edges:
        adj[a].append(b)

    WHITE, GRAY, BLACK = 0, 1, 2
    color = {n: WHITE for n in nodes}
    path_edges: list[tuple[str, str]] = []
    found: list[list[tuple[str, str]]] = []

    def dfs(v: str) -> bool:
        color[v] = GRAY
        for w in adj[v]:
            if color[w] == GRAY:
                # 回边 → 截出环
                idx = next(i for i, (a, _) in enumerate(path_edges) if a == w)
                found.append(path_edges[idx:] + [(v, w)])
                return True
            if color[w] == WHITE:
                path_edges.append((v, w))
                if dfs(w):
                    return True
                path_edges.pop()
        color[v] = BLACK
        return False

    for n in nodes:
        if color[n] == WHITE:
            path_edges.clear()
            if dfs(n):
                return found[0]
    return None


def greedy_fas(nodes: set[str], edges: dict[tuple[str, str], int]):
    """贪心破环：反复找一条环，切掉环上「权重最小」的边。

    权小的边往往是「只为一两个符号而存在」的偶然依赖，切它代价最低。
    这不是最优解（最小反馈弧集是 NP-hard），但给出的是**可执行的上界**。
    """
    remaining = dict(edges)
    cut: list[tuple[str, str]] = []
    while True:
        cyc = find_cycle(nodes, remaining)
        if not cyc:
            break
        # 环上挑权重最小者；同权重时挑「反向边在不在」这类靠字母序稳定选择
        victim = min(cyc, key=lambda e: (remaining.get(e, 0), e))
        cut.append(victim)
        remaining.pop(victim, None)
    return cut, remaining


def main() -> int:
    nodes, edges = build_graph()
    print(f"包数：{len(nodes)}    包级边数（去重）：{len(edges)}")

    sccs = tarjan(nodes, edges)
    print(f"\nSCC(>1)：{len(sccs)}")
    for comp in sorted(sccs, key=len, reverse=True):
        short = sorted(c.replace("dev.voidcore.", ".") for c in comp)
        print(f"  大小 {len(comp):2d}：{', '.join(short)}")
    in_cycle = {n for c in sccs for n in c}
    outside = sorted(nodes - in_cycle)
    if outside:
        print("\n环外包：" + ", ".join(p.replace("dev.voidcore.", ".") for p in outside))

    print("\n" + "=" * 70)
    print("贪心破环（切掉「权重最小」的边，直到无环）")
    print("=" * 70)
    cut, rest = greedy_fas(nodes, edges)
    for i, (a, b) in enumerate(cut, 1):
        w = edges[(a, b)]
        print(f"  {i:2d}. {a.replace('dev.voidcore.', '.'):<30} -> "
              f"{b.replace('dev.voidcore.', '.'):<30} (权重 {w})")
    print(f"\n需切 {len(cut)} 条边；切后 SCC(>1) = {len(tarjan(nodes, rest))}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
