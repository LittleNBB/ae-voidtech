# -*- coding: utf-8 -*-
"""
文档归档一次性工具：把根目录散落的 md 归入 docs/ 子目录，并批量修引用。

用法：
    python tools/reclassify_docs.py --dry-run    # 只打印将要做的改动，不动磁盘
    python tools/reclassify_docs.py --apply      # 实际执行（git mv）

为什么不写死成「跑一次就扔」的脚本：下次再加文档时，只要在 MAP 里加一行，
再跑 --dry-run 就能看出该放哪、引用会被改成什么。分类标准见 docs/INDEX.md。

⚠ 本脚本**只做文件移动**。引用替换是另一步（见 docs/INDEX.md §6），
   因为那一步要改文件内容，和「保留 git 历史」要分开提交。
"""
import os, sys, subprocess

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# ═══════════════════════════════════════════════════════════════════════════
# 映射表：根目录文件名 → docs/ 下目标位置
#
# 分类判据（优先级，命中即停），详见 docs/INDEX.md §1：
#   1. 自述已废弃/已取消/已并入/被取代        → archive/
#   2. 描述的工作已完成（交付报告/阶段收尾）   → archive/
#   3. 回答「现在什么状态/接下来做什么」       → plan/
#   4. 当前有效的规则/契约/接口/规格（照它实现）→ design/
#   5. 取证结论/源码追踪/实测数据（据此决策）  → research/ 或 reports/
# ═══════════════════════════════════════════════════════════════════════════
MAP = {
    # ---- docs/plan/ 现行规划与状态 -------------------------------------
    "PLAN_V2.md":                    "docs/plan/PLAN_V2.md",
    "ROADMAP.md":                    "docs/plan/ROADMAP.md",
    "STATUS.md":                     "docs/plan/STATUS.md",
    "RISKS.md":                      "docs/plan/RISKS.md",
    "CONFLICTS.md":                  "docs/plan/CONFLICTS.md",
    "SYSTEM_VERIFICATION.md":        "docs/plan/SYSTEM_VERIFICATION.md",
    "PENDING_VERIFICATION.md":       "docs/plan/PENDING_VERIFICATION.md",
    "HANDOFF_PARALLEL_MULTIBLOCK.md": "docs/plan/HANDOFF_PARALLEL_MULTIBLOCK.md",
    "DEV_SCRIPTS.md":                "docs/plan/DEV_SCRIPTS.md",

    # ---- docs/design/ 当前有效的设计规格 -------------------------------
    "ARCH_DECISIONS.md":             "docs/design/ARCH_DECISIONS.md",
    "FACTOR_SPEC.md":                "docs/design/FACTOR_SPEC.md",
    "MODIFIER_ARCHITECTURE.md":      "docs/design/MODIFIER_ARCHITECTURE.md",
    "CONTACT_MODEL.md":              "docs/design/CONTACT_MODEL.md",
    "PREREQUISITE_MODEL.md":         "docs/design/PREREQUISITE_MODEL.md",
    "RULE_COMPONENTS_DESIGN.md":     "docs/design/RULE_COMPONENTS_DESIGN.md",
    "UPGRADE_TREE_GRAPH_DESIGN.md":  "docs/design/UPGRADE_TREE_GRAPH_DESIGN.md",
    "AUTO_UPGRADE_QUEUE_DESIGN.md":  "docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md",
    "SAVE_MIGRATION_CONTRACT.md":    "docs/design/SAVE_MIGRATION_CONTRACT.md",
    "TERMINAL_ARCHITECTURE.md":      "docs/design/TERMINAL_ARCHITECTURE.md",
    "UI_LAYOUT_CONTRACT.md":         "docs/design/UI_LAYOUT_CONTRACT.md",
    "UI_SPEC.md":                    "docs/design/UI_SPEC.md",
    "UPGRADE_CONTENT_API.md":        "docs/design/UPGRADE_CONTENT_API.md",
    "UPGRADE_COST_DESIGN.md":        "docs/design/UPGRADE_COST_DESIGN.md",
    "ENERGY_ECONOMY_MODEL.md":       "docs/design/ENERGY_ECONOMY_MODEL.md",

    # ---- docs/research/ 取证与实测 -------------------------------------
    "ARCH_RESEARCH.md":              "docs/research/ARCH_RESEARCH.md",
    "COST_DATAFORM_RESEARCH.md":     "docs/research/COST_DATAFORM_RESEARCH.md",
    "ENERGY_ECONOMY_RESULTS.md":     "docs/research/ENERGY_ECONOMY_RESULTS.md",
    "REGISTRY_LIFECYCLE_TRACE.md":   "docs/research/REGISTRY_LIFECYCLE_TRACE.md",
    "REGISTRY_RELOAD_EXPERIMENT.md": "docs/research/REGISTRY_RELOAD_EXPERIMENT.md",
    "UI_AUDIT.md":                   "docs/research/UI_AUDIT.md",
    "FE_OUTPUT_DESIGN.md":           "docs/research/FE_OUTPUT_DESIGN.md",

    # ---- docs/reports/ 里程碑交付/审计 ---------------------------------
    "PROJECT_AUDIT.md":              "docs/reports/PROJECT_AUDIT.md",
    "VERIFICATION.md":               "docs/reports/VERIFICATION.md",
    "M2_001_REPORT.md":              "docs/reports/M2_001_REPORT.md",
    "REVIEW_M2_002.md":              "docs/reports/REVIEW_M2_002.md",
    "CLIENT_SYNC_REPORT.md":         "docs/reports/CLIENT_SYNC_REPORT.md",
    "COST_DATAFICATION_REPORT.md":   "docs/reports/COST_DATAFICATION_REPORT.md",
    "UPGRADE_COST_AUDIT.md":         "docs/reports/UPGRADE_COST_AUDIT.md",
    "UPGRADE_TREE_MIGRATION_ANALYSIS.md": "docs/reports/UPGRADE_TREE_MIGRATION_ANALYSIS.md",

    # ---- docs/archive/ 已废弃/被取代/已完成 ----------------------------
    "PLAN.md":                       "docs/archive/PLAN.md",
    "SIDE_CONFIG_DESIGN.md":         "docs/archive/SIDE_CONFIG_DESIGN.md",
    "MATERIAL_ECONOMY_PROFILE.md":   "docs/archive/MATERIAL_ECONOMY_PROFILE.md",
    "CONTACT_RATE_REVISION.md":      "docs/archive/CONTACT_RATE_REVISION.md",
    "PHASE1_LAYOUT_OPTIMIZATION.md": "docs/archive/PHASE1_LAYOUT_OPTIMIZATION.md",
    "PHASE3_MIGRATION_DESIGN.md":    "docs/archive/PHASE3_MIGRATION_DESIGN.md",
    "DAG_SAMPLE_9NODES.md":          "docs/archive/DAG_SAMPLE_9NODES.md",
    "IMPL_BRIEF.md":                 "docs/archive/IMPL_BRIEF.md",
    "NOTES.md":                      "docs/archive/NOTES.md",
    "AGENT_ROLES.md":                "docs/archive/AGENT_ROLES.md",
}

# 图片：docs/*.png → docs/images/<主题>/
IMAGE_MAP = {
    "tree-topology.png":                "docs/images/tree/tree-topology.png",
    "tree-sample-16.png":               "docs/images/tree/tree-sample-16.png",
    "tree-sample-9.png":                "docs/images/tree/tree-sample-9.png",
    "tree-era2-nodes.png":              "docs/images/tree/tree-era2-nodes.png",
    "gui-preview-early.png":            "docs/images/gui/gui-preview-early.png",
    "gui-preview-mid.png":              "docs/images/gui/gui-preview-mid.png",
    "gui-preview-late.png":             "docs/images/gui/gui-preview-late.png",
    "gui-cost-mockup.png":              "docs/images/gui/gui-cost-mockup.png",
    "textures-preview.png":             "docs/images/gui/textures-preview.png",
    "energy-alpha-curves.png":          "docs/images/energy/energy-alpha-curves.png",
    "energy-model-ab-compare.png":      "docs/images/energy/energy-model-ab-compare.png",
    "energy-investment-paths.png":      "docs/images/energy/energy-investment-paths.png",
    "energy-throughput-heatmap.png":    "docs/images/energy/energy-throughput-heatmap.png",
    "queue-states.png":                 "docs/images/queue/queue-states.png",
    "queue-schedule.png":               "docs/images/queue/queue-schedule.png",
}

# 根目录保留：不移动（README 是唯一入口）
KEEP = {"README.md"}

# 中间产物：直接删（.gitignore 已挡，跑脚本可再生）
DELETE = [
    "layout_dump.json", "layout_dump_new.json", "layout_dump_old.json",
    "layout_dump_era1.json", "_lang_zh.json", "_lang_en.json",
    "baseline_metrics.json", "tree_layout_preview.png", "tree_preview.png",
    "tree_era1.png", "tree_full.png", "tree_old.png",
]
# 择优保留
PROMOTE = {"tree_new.png": "docs/images/tree/tree-layout-optimized.png"}


def git(*args):
    return subprocess.run(["git"] + list(args), cwd=ROOT,
                          capture_output=True, text=True, encoding="utf-8")


def main():
    apply = "--apply" in sys.argv
    dry = not apply

    print("=" * 74)
    print("文档归档" + ("（DRY RUN，不改磁盘）" if dry else "（实际执行）"))
    print("=" * 74)

    # ---- 校验：映射是否覆盖全部根目录 md ----
    root_mds = {f for f in os.listdir(ROOT)
                if f.endswith(".md") and os.path.isfile(os.path.join(ROOT, f))}
    mapped = set(MAP) | KEEP
    missing = root_mds - mapped
    stale = mapped - root_mds

    print("\n根目录 md：%d 份｜映射表覆盖 %d｜保留 %d" %
          (len(root_mds), len(MAP), len(KEEP)))
    if stale:
        print("  ⚠ 映射表里这些文件已不存在（忽略）：%s" % sorted(stale))
    if missing:
        print("  ✗ 这些根目录 md 没被分类，请先补进 MAP：")
        for m in sorted(missing):
            print("      -", m)
        if not dry:
            print("\n中止：先补全映射表")
            return 1
    else:
        print("  ✓ 全部分类完毕，无遗漏")

    # ---- 分目录统计 ----
    print("\n--- 目标分布 ---")
    by_dir = {}
    for src, dst in MAP.items():
        d = os.path.dirname(dst)
        by_dir.setdefault(d, []).append(src)
    for d in sorted(by_dir):
        print("  %-18s %2d 份" % (d + "/", len(by_dir[d])))

    # ---- 执行移动 ----
    print("\n--- 移动 ---")
    moved = 0
    for src, dst in sorted(MAP.items()):
        sp, dp = os.path.join(ROOT, src), os.path.join(ROOT, dst)
        if not os.path.exists(sp):
            continue
        if dry:
            print("  git mv %-40s -> %s" % (src, dst))
            moved += 1
            continue
        os.makedirs(os.path.dirname(dp), exist_ok=True)
        r = git("mv", src, dst)
        if r.returncode == 0:
            moved += 1
        else:
            print("  ✗ %s：%s" % (src, r.stderr.strip()))

    for src, dst in sorted(IMAGE_MAP.items()):
        sp = os.path.join(ROOT, "docs", src)
        dp = os.path.join(ROOT, dst)
        if not os.path.exists(sp):
            continue
        if dry:
            print("  git mv docs/%-35s -> %s" % (src, dst))
            moved += 1
            continue
        os.makedirs(os.path.dirname(dp), exist_ok=True)
        r = git("mv", os.path.join("docs", src), dst)
        if r.returncode == 0:
            moved += 1
        else:
            print("  ✗ docs/%s：%s" % (src, r.stderr.strip()))

    for src, dst in PROMOTE.items():
        sp, dp = os.path.join(ROOT, src), os.path.join(ROOT, dst)
        if not os.path.exists(sp):
            continue
        if dry:
            print("  mv %-40s -> %s （择优保留）" % (src, dst))
            continue
        os.makedirs(os.path.dirname(dp), exist_ok=True)
        os.rename(sp, dp)
        print("  保留 %s -> %s" % (src, dst))

    for f in DELETE:
        sp = os.path.join(ROOT, f)
        if not os.path.exists(sp):
            continue
        if dry:
            print("  rm %s （中间产物）" % f)
        else:
            os.remove(sp)
            print("  删除 %s（中间产物）" % f)

    print("\n%s共处理 %d 项" % ("" if not dry else "（DRY RUN）", moved))
    if dry:
        print("\n确认无误后加 --apply 实际执行")
    return 0


if __name__ == "__main__":
    sys.exit(main())
