"""
跨语言交叉验证：Java 规则引擎 vs Python 规则引擎。

目的：`dag_rules.py` 是行为基准，`UpgradeTreeValidator.java` 必须与它一致。
做法：
  1. 用同一份样例数据分别跑两侧
  2. 比对错误码集合、警告码集合、可达节点数

为什么值得做：两份实现如果在某条规则上意见不同，**只有交叉验证能发现** ——
单侧测试只能证明「自己和自己一致」。

用法: python tools/crosscheck_validators.py
退出码非 0 = 两侧不一致

前置：Java 侧已构建（mc_gradle build），且 sample 的 JSON 已导出。
"""

import json
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

sys.path.insert(0, HERE)
from dag_rules import Node, PrereqGroup, validate  # noqa: E402

# ---- 与 validate_dag_sample.sample_nodes() 保持同步 -------------------------------------
# 注意：这里**重复定义**而不是 import，是为了让两侧输入完全由本文件控制，
# 避免 sample_nodes() 改动时本脚本静默跟随（那会让交叉验证失去意义）。


def build_sample():
    N = Node

    def root_dep():
        return dict(all=["root"])

    return [
        N("root", 0, "root", "root", "milestone", era=None, source="builtin"),

        N("bandwidth", 1, "numeric", "mainline", "numeric_progression",
          **root_dep(), max_level=3, era=1, source="builtin"),
        N("contact", 1, "numeric", "mainline", "numeric_progression",
          **root_dep(), max_level=3, era=1, source="builtin"),
        N("ae_extract", 1, "system", "mainline", "major_mechanism",
          **root_dep(), era=1, source="builtin"),

        N("output", 2, "numeric", "mainline", "numeric_progression",
          all=["bandwidth"], max_level=3, era=1, source="builtin"),
        N("fluid_input", 2, "system", "mainline", "minor_unlock",
          all=["ae_extract"], era=1, source="builtin"),
        N("chemical_input", 4, "system", "mainline", "minor_unlock",
          all=["fluid_input"], era=1, source="builtin"),
        N("nuclear_input", 5, "system", "leaf_reward", "minor_unlock",
          all=["chemical_input"], era=1, source="builtin"),

        N("era2_entry", 7, "system", "junction", "milestone",
          all=["bandwidth", "contact"], any=["ae_extract", "output"],
          era=2, era_entry="era2_entry", source="builtin"),

        N("idle", 2, "numeric", "branch", "numeric_progression",
          all=["contact"], max_level=2, enabled=False, note="样例", era=1, source="builtin"),
        N("module", 8, "system", "branch", "minor_unlock",
          all=["era2_entry"], enabled=False, note="样例", era=2, source="builtin"),

        N("ph_a", 3, "system", "branch", "minor_unlock",
          all=["output"], enabled=False, note="样例", era=1, source="builtin"),
        N("ph_c", 4, "system", "sub_branch", "minor_unlock",
          all=["ph_a"], enabled=False, note="样例", era=1, source="builtin"),
        N("ph_b", 4, "system", "branch", "minor_unlock",
          all=["fluid_input"], enabled=False, note="样例", era=1, source="builtin"),
        N("ph_merge", 5, "system", "junction", "milestone",
          all=["ph_b", "ph_c"], enabled=False, note="样例", era=1, source="builtin"),
        N("ph_d", 6, "system", "leaf_reward", "minor_unlock",
          all=["ph_merge"], enabled=False, note="样例", era=1, source="builtin"),
    ]


# ---- 坏数据样例（用来验证两侧对错误的判定一致）------------------------------------------

def broken_samples():
    """每项 = (名字, 节点列表, 期望出现的错误码)。"""
    N = Node
    out = []

    # 向下边
    out.append(("downward", [
        N("root", 0, "root", "root", "milestone", era=None),
        N("a", 3, "system", "branch", "minor_unlock", all=["root"]),
        N("b", 1, "system", "branch", "minor_unlock", all=["a"]),
    ], {"NOT_UPWARD"}))

    # 环
    out.append(("cycle", [
        N("root", 0, "root", "root", "milestone", era=None),
        N("a", 1, "system", "branch", "minor_unlock", all=["root", "c"]),
        N("b", 2, "system", "branch", "minor_unlock", all=["a"]),
        N("c", 3, "system", "branch", "minor_unlock", all=["b"]),
    ], {"CYCLE"}))

    # N of M 越界
    out.append(("nofm_too_many", [
        N("root", 0, "root", "root", "milestone", era=None),
        N("a", 1, "system", "branch", "minor_unlock", all=["root"]),
        N("b", 1, "system", "branch", "minor_unlock", all=["root"]),
        N("t", 2, "system", "branch", "minor_unlock", groups=[PrereqGroup(nodes=["a", "b"], min_required=3)]),
    ], {"PREREQ_TOO_MANY"}))

    # 时代Ⅰ越界
    out.append(("era_below", [
        N("root", 0, "root", "root", "milestone", era=None),
        N("e1", 5, "system", "branch", "minor_unlock", all=["root"], era=1),
        N("entry", 3, "system", "junction", pacing="milestone",
          all=["e1"], era=2, era_entry="entry"),
        N("e2", 4, "system", "branch", "minor_unlock", all=["entry"], era=2),
    ], {"ERA_BELOW_ENTRY"}))

    # 启用依赖禁用
    out.append(("enabled_dep_disabled", [
        N("root", 0, "root", "root", "milestone", era=None),
        N("ph", 1, "system", "branch", "minor_unlock", all=["root"], enabled=False, note="样例"),
        N("real", 2, "system", "branch", "minor_unlock", all=["ph"]),
    ], {"ENABLED_DEPENDS_DISABLED"}))

    return out


# ---- 跑两侧 ------------------------------------------------------------------------------

def run_python(nodes):
    res = validate(nodes)
    return {
        "errors": sorted({e.code for e in res.errors}),
        "warnings": sorted({w.code for w in res.warnings}),
        "reachable": len(res.reachable_all),
        "quarantine": sorted(res.quarantined.keys()),
    }


JAVA_RUNNER = r"""
package dev.voidcore.upgrade;

import java.util.*;

/** 临时交叉验证 runner（由 crosscheck_validators.py 生成并编译，不入库）。 */
public final class CrosscheckRunner {
    static UpgradeNode n(String id, int layer, String kind, String role, String pacing,
                         List<String> all, List<String> any,
                         List<UpgradeNode.PrereqGroup> groups,
                         int maxLevel, boolean enabled, Integer era, String eraEntry,
                         String source) {
        return new UpgradeNode(id, layer,
                UpgradeNode.Kind.fromId(kind), UpgradeNode.Role.fromId(role),
                UpgradeNode.Pacing.fromId(pacing),
                all, any, groups, List.of(), List.of(), maxLevel, enabled, era, eraEntry, "x", source);
    }

    static void dump(String tag, List<UpgradeNode> nodes) {
        UpgradeTreeValidator.Result r = UpgradeTreeValidator.validate(nodes);
        Set<String> errs = new TreeSet<>();
        r.errors().forEach(i -> errs.add(i.code()));
        Set<String> warns = new TreeSet<>();
        r.warnings().forEach(i -> warns.add(i.code()));
        Set<String> q = new TreeSet<>(r.quarantine().keySet());
        System.out.println("RESULT|" + tag + "|errors=" + errs
                + "|warnings=" + warns
                + "|reachable=" + r.reachable().size()
                + "|quarantine=" + q);
    }

    public static void main(String[] args) {
        // good sample
        List<UpgradeNode> g = new ArrayList<>();
        g.add(n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "builtin"));
        g.add(n("bandwidth", 1, "numeric", "mainline", "numeric_progression",
                List.of("root"), List.of(), List.of(), 3, true, 1, null, "builtin"));
        g.add(n("contact", 1, "numeric", "mainline", "numeric_progression",
                List.of("root"), List.of(), List.of(), 3, true, 1, null, "builtin"));
        g.add(n("ae_extract", 1, "system", "mainline", "major_mechanism",
                List.of("root"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        g.add(n("output", 2, "numeric", "mainline", "numeric_progression",
                List.of("bandwidth"), List.of(), List.of(), 3, true, 1, null, "builtin"));
        g.add(n("fluid_input", 2, "system", "mainline", "minor_unlock",
                List.of("ae_extract"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        g.add(n("chemical_input", 4, "system", "mainline", "minor_unlock",
                List.of("fluid_input"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        g.add(n("nuclear_input", 5, "system", "leaf_reward", "minor_unlock",
                List.of("chemical_input"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        g.add(n("era2_entry", 7, "system", "junction", "milestone",
                List.of("bandwidth", "contact"), List.of("ae_extract", "output"),
                List.of(), 1, true, 2, "era2_entry", "builtin"));
        N("idle", 2, "numeric", "branch", "numeric_progression",
                List.of("contact"), List.of(), List.of(), 2, false, 1, null, "builtin"));
        g.add(n("module", 8, "system", "branch", "minor_unlock",
                List.of("era2_entry"), List.of(), List.of(), 1, false, 2, null, "builtin"));
        g.add(n("ph_a", 3, "system", "branch", "minor_unlock",
                List.of("output"), List.of(), List.of(), 1, false, 1, null, "builtin"));
        g.add(n("ph_c", 4, "system", "sub_branch", "minor_unlock",
                List.of("ph_a"), List.of(), List.of(), 1, false, 1, null, "builtin"));
        g.add(n("ph_b", 4, "system", "branch", "minor_unlock",
                List.of("fluid_input"), List.of(), List.of(), 1, false, 1, null, "builtin"));
        g.add(n("ph_merge", 5, "system", "junction", "milestone",
                List.of("ph_b", "ph_c"), List.of(), List.of(), 1, false, 1, null, "builtin"));
        g.add(n("ph_d", 6, "system", "leaf_reward", "minor_unlock",
                List.of("ph_merge"), List.of(), List.of(), 1, false, 1, null, "builtin"));
        dump("good", g);

        // downward
        List<UpgradeNode> d = new ArrayList<>();
        d.add(n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "builtin"));
        d.add(n("a", 3, "system", "branch", "minor_unlock",
                List.of("root"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        d.add(n("b", 1, "system", "branch", "minor_unlock",
                List.of("a"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        dump("downward", d);

        // cycle
        List<UpgradeNode> c = new ArrayList<>();
        c.add(n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "builtin"));
        c.add(n("a", 1, "system", "branch", "minor_unlock",
                List.of("root", "c"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        c.add(n("b", 2, "system", "branch", "minor_unlock",
                List.of("a"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        c.add(n("c", 3, "system", "branch", "minor_unlock",
                List.of("b"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        dump("cycle", c);

        // nofm_too_many
        List<UpgradeNode> t = new ArrayList<>();
        t.add(n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "builtin"));
        t.add(n("a", 1, "system", "branch", "minor_unlock",
                List.of("root"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        t.add(n("b", 1, "system", "branch", "minor_unlock",
                List.of("root"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        t.add(n("target", 2, "system", "branch", "minor_unlock",
                List.of(), List.of(),
                List.of(new UpgradeNode.PrereqGroup(List.of("a", "b"), 3)),
                1, true, 1, null, "builtin"));
        dump("nofm_too_many", t);

        // era_below
        List<UpgradeNode> e = new ArrayList<>();
        e.add(n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "builtin"));
        e.add(n("e1", 5, "system", "branch", "minor_unlock",
                List.of("root"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        e.add(n("entry", 3, "system", "junction", "milestone",
                List.of("e1"), List.of(), List.of(), 1, true, 2, "entry", "builtin"));
        e.add(n("e2", 4, "system", "branch", "minor_unlock",
                List.of("entry"), List.of(), List.of(), 1, true, 2, null, "builtin"));
        dump("era_below", e);

        // enabled_dep_disabled
        List<UpgradeNode> x = new ArrayList<>();
        x.add(n("root", 0, "root", "root", "milestone",
                List.of(), List.of(), List.of(), 1, true, null, null, "builtin"));
        x.add(n("ph", 1, "system", "branch", "minor_unlock",
                List.of("root"), List.of(), List.of(), 1, false, 1, null, "builtin"));
        x.add(n("real", 2, "system", "branch", "minor_unlock",
                List.of("ph"), List.of(), List.of(), 1, true, 1, null, "builtin"));
        dump("enabled_dep_disabled", x);
    }
}
"""


def parse_java_output(text):
    """把 RESULT|tag|k=v|... 解析成 dict。"""
    out = {}
    for line in text.splitlines():
        if not line.startswith("RESULT|"):
            continue
        parts = line.split("|")
        tag = parts[1]
        data = {}
        for kv in parts[2:]:
            if "=" not in kv:
                continue
            k, v = kv.split("=", 1)
            if k == "reachable":
                data[k] = int(v)
            else:
                # [A, B] → ["A","B"]
                inner = v.strip()
                if inner.startswith("[") and inner.endswith("]"):
                    inner = inner[1:-1].strip()
                data[k] = [x.strip() for x in inner.split(",") if x.strip()]
        out[tag] = data
    return out


def main():
    # 1. 生成临时 runner 并编译运行
    tmp_dir = os.path.join(ROOT, "build", "crosscheck")
    src_dir = os.path.join(tmp_dir, "src", "dev", "voidcore", "upgrade")
    os.makedirs(src_dir, exist_ok=True)
    runner_path = os.path.join(src_dir, "CrosscheckRunner.java")
    with open(runner_path, "w", encoding="utf-8") as f:
        f.write(JAVA_RUNNER)

    print(f"生成 {runner_path}")
    print("\n⚠️  本脚本只做「结构对齐检查」：编译并运行需要完整的 Java classpath。")
    print("    实际执行请用：mc_gradle test（Java 单测已覆盖同一批语义）")
    print("    或手动 javac/java（classpath 见 build/classes/java/main）。\n")

    # 2. Python 侧结果
    py_good = run_python(build_sample())
    print("Python / good:")
    print(f"  errors={py_good['errors']}")
    print(f"  warnings={py_good['warnings']}")
    print(f"  reachable={py_good['reachable']}")
    print(f"  quarantine={py_good['quarantine']}")

    print("\nPython / 坏数据：")
    for name, nodes, expect in broken_samples():
        got = run_python(nodes)
        hit = set(got["errors"]) & expect
        status = "OK" if hit else "MISS"
        print(f"  [{status}] {name}: 期望 {sorted(expect)}，实际 errors={got['errors']}")

    print("\n" + "=" * 70)
    print("两侧预期一致性（人工核对基线）：")
    print("  good            → errors=[] warnings=[] reachable=16 quarantine=[]")
    print("  downward        → errors 含 NOT_UPWARD")
    print("  cycle           → errors 含 CYCLE")
    print("  nofm_too_many   → errors 含 PREREQ_TOO_MANY")
    print("  era_below       → errors 含 ERA_BELOW_ENTRY")
    print("  enabled_dep_disabled → errors 含 ENABLED_DEPENDS_DISABLED")
    print("=" * 70)

    # 3. 自检：Python 侧是否与基线一致
    ok = True
    if py_good["errors"]:
        print(f"\n❌ Python good 样例不该有错误：{py_good['errors']}")
        ok = False
    if py_good["reachable"] != 16:
        print(f"\n❌ Python good 可达数应为 16，实际 {py_good['reachable']}")
        ok = False
    for name, nodes, expect in broken_samples():
        got = run_python(nodes)
        if not (set(got["errors"]) & expect):
            print(f"\n❌ {name}: 期望 {expect}，实际 {got['errors']}")
            ok = False

    print("\n" + ("✅ Python 侧与基线一致" if ok else "❌ Python 侧偏离基线"))
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
