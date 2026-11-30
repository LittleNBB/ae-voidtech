#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""注册表挂载审计（register-and-order audit）。

## 为什么需要它

`build.gradle:34-49` 记录了两次失败：test 源集**不可能**加载 MC 注册表
（FML 类加载器与 Gradle worker 不共享，见
`docs/research/TEST_CLASSPATH_PROBE_RESULT.md`）。所以「注册是否完整 / 顺序是否
正确」在 `gradle test` 里永远是盲区。

但其中一类错误是**纯结构性的**，不需要运行时就能查出来：

  1. 新加了一个 `DeferredRegister` 类，忘了在 `VoidCore` 里 `REGISTER.register(...)`
     → 编译通过、启动不报错、条目永远不存在。这是最贵的错误。
  2. 挂载顺序违反了跨类引用所隐含的依赖（`ModItems` 用 `ModBlocks.X`
     ⇒ `ModBlocks` 必须先挂）。
     `VoidCore.java:50-51` 的原话是「物品要引用方块，所以这里先挂 ModBlocks」——
     这条基线**只靠一行注释守着**，重构 registry 时最容易被重排掉。
  3. 注册 id 含非法字符（MC `ResourcePath` 只允许 [a-z0-9_./-]）。
  4. 同一注册表内 id 重复。

check 2 的依赖是**自动推导**的，不是硬编码表：扫 `Mod*` 类之间的字段引用
（`ModBlocks.VOID_CORE` 这种），得出「A 引用 B ⇒ A 必须在 B 之后挂」，
再去校验 `VoidCore` 里的实际挂载序。这样将来出现新的跨类引用会自动纳入。

## 它**不能**证明什么（不要误读退出码 0）

  - 不证明 `DeferredHolder` 真的绑定了（那是运行时事实）
  - 不证明 `FMLCommonSetupEvent` 里那次 `setBlockEntity` 跑对了
    （`VoidCore.java:89-95`；漏了会在玩家放方块时 NPE）
  - 不证明 `ModItems.java:61-63` 的 `PartModels` 静态块在 freeze 之前执行
  - 不证明能力注册不撞车

这些只能靠 `runServer` / `runClient`。见
`docs/research/REGISTRY_LIFECYCLE_VERIFICATION_PLAN.md` §5。

## 用法

    python tools/registry_order_audit.py
    python tools/registry_order_audit.py --quiet     # CI：只输出违规
    python tools/registry_order_audit.py --root .    # 指定仓库根

退出码：0 = 全部通过；1 = 有违规，或扫描失败（目录/文件不存在 —— 用 `--root` 修正）。
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

# ---------------------------------------------------------------------------
# 定位
# ---------------------------------------------------------------------------

DEFAULT_ROOT = Path(__file__).resolve().parent.parent
SRC = Path("src/main/java/dev/voidcore")
REGISTRY_DIR = SRC / "registry"
MAIN_CLASS = SRC / "VoidCore.java"

# MC ResourcePath 允许的字符集（net.minecraft.resources.ResourceLocation 的 PATTERN）。
# 注意大小写：ResourcePath 拒绝大写，写错了只会在注册事件期炸。
VALID_ID = re.compile(r"^[a-z0-9_./-]+$")

# `DeferredRegister.create(Registries.X, MODID)`
#
# ⚠ 泛型参数里可以**再嵌一层**泛型，所以不能用 `[^>]+` 那种写法：
#   ModBlockEntities: `DeferredRegister<BlockEntityType<?>>`
#   ModMenus:         `DeferredRegister<MenuType<?>>`
#   ModDataComponents:`DeferredRegister<DataComponentType<?>>`
# 用 `[^>]+?` 会在内层的 `<?>` 那个 `>` 上提前收尾，导致这三个类
# **匹配不到字段**，进而被当成「VoidCore 挂了一个不存在的类」误报。
# 下面用「一层嵌套」的表达式：非尖括号字符，或一个完整的 <...>。
RE_REGISTER_FIELD = re.compile(
    r"DeferredRegister\s*<((?:[^<>]|<[^<>]*>)+)>\s+(\w+)\s*=\s*DeferredRegister\.create\s*\(\s*Registries\.(\w+)"
)
# `REGISTER.register("some_id", ...)` —— 只取字面量 id，非字面量的记一条 warning
RE_ENTRY = re.compile(r"\.register\s*\(\s*\"([^\"]*)\"")
RE_ENTRY_NONLITERAL = re.compile(r"\.register\s*\(\s*(?!\")")
# `ModBlocks.VOID_CORE` 这类跨类字段引用
RE_XREF = re.compile(r"\b(Mod[A-Z]\w*)\s*\.\s*([A-Z][A-Z0-9_]*)")
# `VoidCore` 里的挂载：`ModBlocks.REGISTER.register(modEventBus)`
RE_MOUNT = re.compile(r"\b(Mod[A-Z]\w*)\s*\.\s*REGISTER\s*\.\s*register\s*\(")


def strip_comments(text: str) -> str:
    """去掉 // 与 /* */ 注释，保留字符串字面量内的内容。

    现有测试（NodeEffectPipelineContractTest#readCode）用的是同一套做法：
    注释里也会提到 `ModBlocks.POWER_CORE`，不剥掉会造出假依赖。
    """
    out = []
    i = 0
    n = len(text)
    state = None  # None | 'line' | 'block' | 'str' | 'char'
    while i < n:
        c = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if state is None:
            if c == "/" and nxt == "/":
                state = "line"
                i += 2
                out.append(" ")
                continue
            if c == "/" and nxt == "*":
                state = "block"
                i += 2
                out.append(" ")   # 用空格代替注释，防止 `ModBlocks` + `/*x*/` + `.POWER_CORE` 被拼成一个 token
                continue
            if c == '"':
                state = "str"
            elif c == "'":
                state = "char"
            out.append(c)
        elif state == "line":
            if c == "\n":
                state = None
                out.append(c)
        elif state == "block":
            if c == "*" and nxt == "/":
                state = None
                i += 2
                continue
        elif state in ("str", "char"):
            out.append(c)
            if c == "\\":
                if i + 1 < n:
                    out.append(text[i + 1])
                i += 2
                continue
            if (state == "str" and c == '"') or (state == "char" and c == "'"):
                state = None
        i += 1
    return "".join(out)


class Audit:
    def __init__(self) -> None:
        self.violations: list[str] = []
        self.warnings: list[str] = []
        self.notes: list[str] = []

    def violate(self, code: str, msg: str) -> None:
        self.violations.append(f"[{code}] {msg}")

    def warn(self, msg: str) -> None:
        self.warnings.append(msg)

    def note(self, msg: str) -> None:
        self.notes.append(msg)


def collect_classes(root: Path) -> dict[str, str]:
    """{类名: 去注释源码}，只收 registry/ 下的 Mod* 类。"""
    d = root / REGISTRY_DIR
    if not d.is_dir():
        raise SystemExit(f"找不到 {d}（用 --root 指定仓库根）")
    out: dict[str, str] = {}
    for p in sorted(d.glob("*.java")):
        out[p.stem] = strip_comments(p.read_text(encoding="utf-8"))
    return out


def main() -> int:
    ap = argparse.ArgumentParser(description="VoidCore 注册表挂载审计")
    ap.add_argument("--root", default=str(DEFAULT_ROOT), help="仓库根目录")
    ap.add_argument("--quiet", action="store_true", help="只在有违规时输出")
    args = ap.parse_args()
    root = Path(args.root).resolve()

    audit = Audit()
    classes = collect_classes(root)
    if not classes:
        raise SystemExit("registry/ 下没有 Mod* 类 —— 结构已变，请更新本脚本")

    # ---- 1. 每个类里的 DeferredRegister 与条目 ----------------------------
    registers: dict[str, list[tuple[str, str]]] = {}   # 类 -> [(字段名, 注册表名)]
    entries: dict[str, list[str]] = {}                 # 类 -> [id]
    for name, code in classes.items():
        regs = RE_REGISTER_FIELD.findall(code)
        # 只要「字段式」的 DeferredRegister（ModCapabilities 没有，它只有方法）
        if not regs:
            continue
        # groups: 1 = 泛型实参, 2 = 字段名, 3 = 注册表名
        registers[name] = [(m[1], m[2]) for m in regs]
        ids = RE_ENTRY.findall(code)
        entries[name] = ids
        if RE_ENTRY_NONLITERAL.search(code):
            audit.note(f"{name}: 存在非字面量 id 的 .register(...)，本脚本读不到它的 id")

    for name, ids in sorted(entries.items()):
        # 注意：这里的去重是**按类**做的，成立的前提是「一个 Mod* 类恰有一个
        # DeferredRegister」。本仓库当前七个文件都满足。若将来某个类声明两个
        # DeferredRegister，本条会把两个注册表里同名的 id 误报成重复 ——
        # 那时要把 entries 的键改成「类名 + 注册表名」。
        for rid in ids:
            if not VALID_ID.match(rid):
                audit.violate(
                    "BAD-ID",
                    f"{name}.java 的注册 id \"{rid}\" 含非法字符"
                    f"（MC ResourcePath 只允许 [a-z0-9_./-]；大写/空格会在注册事件期才炸）",
                )
        seen: dict[str, int] = {}
        for rid in ids:
            seen[rid] = seen.get(rid, 0) + 1
        for rid, cnt in seen.items():
            if cnt > 1:
                audit.violate("DUP-ID", f"{name}.java 里 id \"{rid}\" 注册了 {cnt} 次")

    # ---- 2. 挂载完整性 ----------------------------------------------------
    main_src = root / MAIN_CLASS
    if not main_src.is_file():
        raise SystemExit(f"找不到 {main_src}")
    main_code = strip_comments(main_src.read_text(encoding="utf-8"))

    mounted_order: list[str] = []
    for m in RE_MOUNT.finditer(main_code):
        cls = m.group(1)
        if cls not in mounted_order:
            mounted_order.append(cls)

    for name in registers:
        if name not in mounted_order:
            audit.violate(
                "NOT-MOUNTED",
                f"{name} 定义了 DeferredRegister 但 VoidCore 里没有 "
                f"`{name}.REGISTER.register(modEventBus)`"
                f"（编译通过、启动不报错、条目永远不存在 —— 最贵的一类错误）",
            )

    for name in mounted_order:
        if name not in registers:
            audit.violate(
                "PHANTOM-MOUNT",
                f"VoidCore 挂载了 {name}.REGISTER，但 {name} 里没有字段式的 "
                f"DeferredRegister（可能改名了，或挂载写错）",
            )

    # ---- 3. 由跨类引用推导顺序约束 ----------------------------------------
    # A 引用 B.X  ⇒  B 必须先挂（否则 A 的 lambda 在注册事件期 deref 到未绑定 holder）
    deps: dict[str, set[str]] = {name: set() for name in registers}
    for name, code in classes.items():
        if name not in registers:
            continue
        for ref_cls, _ in RE_XREF.findall(code):
            if ref_cls != name and ref_cls in registers:
                deps[name].add(ref_cls)

    # ModCapabilities 没有字段式 DeferredRegister（它经 addListener 挂到总线），
    # 所以不在 registers 里，上面那段会跳过它。但它的五处 registerBlockEntity
    # 都 deref ModBlockEntities.POWER_CORE —— 这条依赖**不是顺序约束**
    # （RegisterCapabilitiesEvent 在全部 RegisterEvent 之后才触发），
    # 所以只记录，不校验顺序。写明以免有人以为「脚本没报 = 没有依赖」。
    caps = classes.get("ModCapabilities")
    if caps is not None and "ModCapabilities" not in registers:
        caps_deps = sorted({c for c, _ in RE_XREF.findall(caps)
                            if c in registers and c != "ModCapabilities"})
        if caps_deps:
            audit.note(
                "ModCapabilities 依赖 "
                + ", ".join(caps_deps)
                + "（经 RegisterCapabilitiesEvent，晚于全部 RegisterEvent，故无顺序约束）"
            )

    if mounted_order:
        pos = {n: i for i, n in enumerate(mounted_order)}
        for name, need in sorted(deps.items()):
            if name not in pos:
                continue
            for dep in sorted(need):
                if dep not in pos:
                    continue
                if pos[dep] > pos[name]:
                    audit.violate(
                        "ORDER",
                        f"{name} 引用 {dep} 的字段，但 {dep} 挂在 {name} 之后"
                        f"（挂载序：{', '.join(mounted_order)}）",
                    )

    # ---- 4. ABBA 互引（真环）---------------------------------------------
    for a in sorted(deps):
        for b in sorted(deps[a]):
            if a in deps.get(b, set()):
                if a < b:
                    audit.violate(
                        "MUTUAL",
                        f"{a} ↔ {b} 互相引用字段 —— 无论谁先挂，后挂的那一方"
                        f"在 lambda 里都会 deref 未绑定的 holder。必须拆掉一侧的静态引用",
                    )

    # ---- 输出 -------------------------------------------------------------
    if not args.quiet:
        print("=== VoidCore 注册表挂载审计 ===")
        print(f"仓库根: {root}")
        print()
        print("-- 注册表类 --")
        for name in sorted(registers):
            regs = ", ".join(f"{f}:{t}" for f, t in registers[name])
            n = len(entries.get(name, []))
            mark = "已挂载" if name in mounted_order else "!! 未挂载"
            print(f"  {name:<20} {regs:<45} 条目 {n:>2}  {mark}")
        if "ModCapabilities" in classes and "ModCapabilities" not in registers:
            print("  ModCapabilities        （无 DeferredRegister，只注册能力）     —")
        print()
        print("-- 实际挂载序 --")
        for i, name in enumerate(mounted_order):
            need = sorted(deps.get(name, set()))
            print(f"  {i}. {name:<20} 依赖: {', '.join(need) if need else '（无）'}")
        print()

    if audit.notes and not args.quiet:
        print("-- 备注 --")
        for n in audit.notes:
            print(f"  · {n}")
        print()

    if audit.warnings and not args.quiet:
        print("-- 警告 --")
        for w in audit.warnings:
            print(f"  ! {w}")
        print()

    if audit.violations:
        print("-- 违规 --")
        for v in audit.violations:
            print(f"  ✗ {v}")
        print()
        print(f"结果: 失败（{len(audit.violations)} 条违规）")
        return 1

    if not args.quiet:
        print("结果: 通过")
        print()
        print("⚠ 本审计只覆盖「结构性」问题。以下运行时事实必须靠 runServer / runClient：")
        print("   - DeferredHolder 是否真绑定")
        print("   - FMLCommonSetupEvent 里 setBlockEntity 是否跑对（VoidCore.java:89-95）")
        print("   - ModItems.java:61-63 的 PartModels 是否在 freeze 前执行")
        print("   - 五处能力注册是否撞车（ModCapabilities.java）")
        print("   见 docs/research/REGISTRY_LIFECYCLE_VERIFICATION_PLAN.md §5")
    return 0


if __name__ == "__main__":
    sys.exit(main())
