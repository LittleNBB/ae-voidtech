# -*- coding: utf-8 -*-
"""
文档归档第二步：批量修正引用路径。

分三类处理，每类基准不同，不能一把正则全替：

  A. Markdown 之间的裸文件名引用（`` `FACTOR_SPEC.md` ``）
     → 改成相对仓库根的路径（docs/design/FACTOR_SPEC.md）
     基准：读者从仓库根找文件，写全路径最稳妥。

  B. 源码注释里的裸文件名引用
     → 同上，改成 docs/design/xxx.md

  C. Markdown 里的图片相对路径（![](docs/xxx.png)）
     → 基准不同！Markdown 相对图片按**文件所在目录**解析，
       所以 docs/research/ENERGY_ECONOMY_RESULTS.md 里的图片要写 ../images/...
       这一类逐条手写，不用批量正则。

用法：
    python tools/fix_doc_refs.py --dry-run
    python tools/fix_doc_refs.py --apply
"""
import os, re, sys, json

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# 从 reclassify_docs.py 拿同一份映射表，避免两处不同步
sys.path.insert(0, os.path.join(ROOT, "tools"))
from reclassify_docs import MAP  # noqa: E402

# 文件名 → 现在的位置（相对仓库根）
NEWPATH = {os.path.basename(dst): dst.replace("\\", "/") for dst in MAP.values()}

# 所有已知文档名（用于正则精确匹配，避免误伤）
NAMES = sorted(NEWPATH.keys(), key=len, reverse=True)

# ═══════════════════════════════════════════════════════════════════════
# C 类：图片相对路径，逐条手写（基准随文件位置变）
# 键 = 文档现在的位置；值 = [(旧串, 新串), ...]
# ═══════════════════════════════════════════════════════════════════════
IMAGE_FIXES = {
    # docs/research/ → 图片在 docs/images/，所以是 ../images/
    "docs/research/ENERGY_ECONOMY_RESULTS.md": [
        ("docs/energy-alpha-curves.png",       "../images/energy/energy-alpha-curves.png"),
        ("docs/energy-model-ab-compare.png",   "../images/energy/energy-model-ab-compare.png"),
        ("docs/energy-investment-paths.png",   "../images/energy/energy-investment-paths.png"),
        ("docs/energy-throughput-heatmap.png", "../images/energy/energy-throughput-heatmap.png"),
    ],
    # docs/design/ → 同样 ../images/
    "docs/design/ARCH_DECISIONS.md": [
        ("docs/tree-topology.png",   "docs/images/tree/tree-topology.png"),
        ("docs/tree-sample-16.png",  "docs/images/tree/tree-sample-16.png"),
    ],
    # docs/design/UI_LAYOUT_CONTRACT.md 若引用了 gui 图，用 /images/ 全路径
}

TEXT_EXT = {".md", ".java", ".py", ".gradle", ".txt", ".json"}
SKIP_DIRS = {".git", "build", ".gradle", ".idea", "run", "logs",
             ".project-compass", "__pycache__", "node_modules", "docs/project-compass"}

# 这些文件**不能**被改：
#   reclassify_docs.py —— 映射表的键就是文件名，改了脚本就失效
SKIP_FILES = {"tools/reclassify_docs.py", "tools/fix_doc_refs.py"}


def iter_files():
    for dirpath, dirnames, filenames in os.walk(ROOT):
        rel = os.path.relpath(dirpath, ROOT).replace("\\", "/")
        dirnames[:] = [d for d in dirnames
                       if d not in SKIP_DIRS and rel + "/" + d not in SKIP_DIRS]
        for fn in filenames:
            ext = os.path.splitext(fn)[1].lower()
            if ext not in TEXT_EXT:
                continue
            key = (rel + "/" + fn) if rel != "." else fn
            if key in SKIP_FILES:
                continue
            yield os.path.join(dirpath, fn), rel, fn


def build_pattern():
    """
    只匹配「裸文件名引用」，排除三种误伤：

    1. 已经是路径的一部分（前面有 / 或 \\）
    2. H1 标题里的文件名 —— `# AGENT_ROLES.md — xxx`
       标题写自己的文件名是**文档标识**，不是引用，改成路径会变成
       `# docs/archive/AGENT_ROLES.md — xxx`，明显是坏的
    3. 行首 `文件名.md — 标题` 这种自述格式

    实现：先按行处理，整行以 `#` 开头且就是「文件名.md + 分隔符」的行原样跳过。
    """
    alt = "|".join(re.escape(n) for n in NAMES)
    return re.compile(r"(?<![\w/\\-])(" + alt + r")(?![\w])")


# 判断「这行是文档自述标题」：以 # 开头，紧跟文件名，后面是空白/破折号
SELF_TITLE = re.compile(r"^\s*#\s+([A-Za-z0-9_]+\.md)\s*[—\-–:]")


def main():
    apply = "--apply" in sys.argv
    dry = not apply
    pat = build_pattern()

    print("=" * 74)
    print("引用路径修正" + ("（DRY RUN）" if dry else "（实际执行）"))
    print("=" * 74)

    total_hits = 0
    touched_files = 0
    report = []

    for path, rel, fn in iter_files():
        if fn == "README.md" and rel == ".":
            continue  # README 单独手改（见 §五）
        try:
            with open(path, encoding="utf-8") as fh:
                text = fh.read()
        except (UnicodeDecodeError, OSError):
            continue

        new = text
        hits = []

        # ---- A/B 类：裸文件名 → 全路径（逐行，跳过自述标题行）----
        out_lines = []
        for line in text.split("\n"):
            m_title = SELF_TITLE.match(line)
            if m_title and m_title.group(1) in NEWPATH:
                # 文档标题写的是自己的名字，不是引用 —— 原样保留
                out_lines.append(line)
                continue

            def repl(m):
                name = m.group(1)
                hits.append(name)
                return NEWPATH[name]

            out_lines.append(pat.sub(repl, line))
        new = "\n".join(out_lines)

        # ---- C 类：图片相对路径 ----
        for old, newimg in IMAGE_FIXES.get(rel.replace("\\", "/") + "/" + fn, []):
            if old in new:
                new = new.replace(old, newimg)
                hits.append(old + " → " + newimg)

        if new != text:
            touched_files += 1
            total_hits += len(hits)
            report.append((os.path.join(rel, fn) if rel != "." else fn, len(hits), hits))
            if not dry:
                with open(path, "w", encoding="utf-8", newline="\n") as fh:
                    fh.write(new)

    # 汇总
    report.sort(key=lambda r: -r[1])
    print("\n受影响文件 %d 个，替换 %d 处\n" % (touched_files, total_hits))
    for path, n, hits in report[:25]:
        print("  %-58s %3d 处" % (path, n))
        uniq = sorted(set(hits))
        for h in uniq[:3]:
            print("        · %s" % h)
        if len(uniq) > 3:
            print("        · ... 另 %d 种" % (len(uniq) - 3))
    if len(report) > 25:
        print("  ... 另 %d 个文件" % (len(report) - 25))

    print("\n" + ("确认无误后加 --apply 实际执行" if dry else "已写入磁盘"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
