# -*- coding: utf-8 -*-
"""一次性：按 2026-12-06 时效审计结论修正 docs/INDEX.md §3 表格中的过期列。
用法：python tools/update_index_status.py [--dry-run]
"""
import os, sys, io

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PATH = os.path.join(ROOT, "docs", "INDEX.md")

# (旧行, 新行) —— 只替换"状态/用途/可据以实施"三列的过期内容，文件名列不动
REPL = [
("| `STATUS.md` | 2026-12-02 | 当前状态；**A 档验证已被用户主动暂停；下一步是方块创建 + 多方块** | ✅ |",
 "| `STATUS.md` | **B 局部过期**（12-02，12-06 复核） | 当前状态。**头部有旧值/实测对照表**；A 档验证用户已暂停；多方块已落地；新增 §6.2 `cap_bonus` 断链 | ⚠ |"),

("| `SYSTEM_VERIFICATION.md` | **未完成** | 系统可行验证清单，多数项未勾 | ✅ |",
 "| `SYSTEM_VERIFICATION.md` | **A 现行**（12-06） | **唯一与代码同步的验收清单**。顶部「多方块阶段验收」8 条是当前主线 | ✅ |"),

("| `PENDING_VERIFICATION.md` | 未完成 | 遗留事项与客户端验收批次 | ✅ |",
 "| `PENDING_VERIFICATION.md` | **D 历史快照，整份失真** | 11-28 的遗留清单。7 条已逐条证伪，**不要当待办** | ❌ |"),

("| `HANDOFF_PARALLEL_MULTIBLOCK.md` | **进行中** | 多方块工作线的并行交接 | ✅ |",
 "| `HANDOFF_PARALLEL_MULTIBLOCK.md` | **D 历史快照（任务已完成）** | 多方块开工交接。**接收方已干完**；`module:` 通道已实现，`structure_formed` 仍未实现 | ❌ |"),

("| `ROADMAP.md` | 滚动更新 | 做什么、按什么顺序、什么不能碰 | ✅ |",
 "| `ROADMAP.md` | **B 局部过期**（11-29，12-06 复核） | **第一/二/七章有效**（硬约束、D1–D18、文档规矩）；三～六章「做了没有」以代码为准 | ⚠ |"),

("| `PLAN_V2.md` | 现行 v2.0 | 产品规则转述 + 技术实施参考 | ✅ |",
 "| `PLAN_V2.md` | **B 分半**（11-27） | 第一部分产品规则 A 有效；**第二部分技术实施严重过期，勿用** | ⚠ |"),

("| `CONFLICTS.md` | 滚动更新 | 产品设计冲突清单（规划.txt ↔ PLAN.md ↔ 代码） | ✅ |",
 "| `CONFLICTS.md` | **B 局部过期**（11-27，12-06 复核） | 冲突登记册，C1–C22 仍作引用锚点；**C8/C12/C20/C21 的「代码立场」已变** | ⚠ |"),

("| `RISKS.md` | 滚动更新 | 风险清单（按严重度） | ✅ |",
 "| `RISKS.md` | **B 局部过期**（11-28，12-06 复核） | 头部有重排后状态表；新增 **R12（`cap_bonus` 断链）**；R11 已修 | ⚠ |"),

("| `PHASE_2B_C_PLAN.md` | 已批准 | **阶段 2B-C 管理命令**的设计与约束 | ✅ |",
 "| `PHASE_2B_C_PLAN.md` | **B 局部过期** | 三项源码核验仍有效；**基线 `bc656b0` 已落后 16 提交** | ⚠ |"),

("| `PHASE_2B_VM_VERIFICATION.md` | 部分被取代 | 实机验证准备。§一/§五 的技术核验仍有效；**验收定位已被上面的策略文档取代** | ⚠ |",
 "| `PHASE_2B_VM_VERIFICATION.md` | **C 已被取代**（验收定位） | §一/§五 技术核验仍有效；**验收定位被 D18 策略文档取代** | ⚠ |"),

("| `RULE_COMPONENTS_DESIGN.md` | 接口冻结 | 规则组件接口设计 | ✅ |",
 "| `RULE_COMPONENTS_DESIGN.md` | **B 局部过期** | 职责边界仍冻结；**「实现待定」已过期，四组件全部已实现** | ⚠ |"),

("| `UPGRADE_TREE_GRAPH_DESIGN.md` | 拓扑冻结 | 升级树拓扑模型（内容未定） | ✅ |",
 "| `UPGRADE_TREE_GRAPH_DESIGN.md` | **B 局部过期** | 拓扑已落地（143 节点）；**`structure_formed` 确认未实现** | ⚠ |"),

("| `UPGRADE_COST_DESIGN.md` | 设计阶段 | 升级成本设计（范围已修正） | ✅ |",
 "| `UPGRADE_COST_DESIGN.md` | **B 局部过期** | 成本结构设计有效；**「未实现」已过期，已数据化** | ⚠ |"),

("| `UPGRADE_CONTENT_API.md` | 已实现 | 升级节点内容 API（作者手册） | ✅ |",
 "| `UPGRADE_CONTENT_API.md` | **B 局部过期** | 作者手册有效；**「一次性购买未落地」已过期**（`max_level` 出现 0 次） | ⚠ |"),

("| `TERMINAL_ARCHITECTURE.md` | 已裁决实施中 | 虚空升级终端架构 | ✅ |",
 "| `TERMINAL_ARCHITECTURE.md` | **A 现行** | 三页签已落地；WTLib 无线终端仍未做 | ✅ |"),

("| `UI_LAYOUT_CONTRACT.md` | 现行 | UI 契约（按 AE2 源码对齐） | ⚠ 头部标「部分过期」 |",
 "| `UI_LAYOUT_CONTRACT.md` | **B 局部过期** | AE2 取证有效；**描述的是旧核心 GUI**，分面配置已删、升级入口已迁走 | ⚠ |"),

("| `DEV_SCRIPTS.md` | 现行 | `tools/` 下开发脚本的操作手册 | ✅ |",
 "| `DEV_SCRIPTS.md` | **A 现行** | `tools/` 开发脚本手册。`file.encoding=GBK` 不可改 | ✅ |"),

("| `FACTOR_SPEC.md` | **部分过期** | 因子结构规格；当前数量、默认值与消费位置以新模型文档和代码为准 | ⚠ |",
 "| `FACTOR_SPEC.md` | **B 局部过期** | 因子表有效；**「实现未启动」已过期**；`cap_bonus` 存在断链 | ⚠ |"),

("| `MODIFIER_ARCHITECTURE.md` | 架构有效，进度说明部分过期 | 可扩展数值升级因子系统审计与设计；Step 3a 已接入 | ⚠ |",
 "| `MODIFIER_ARCHITECTURE.md` | **B 局部过期** | 分层架构有效；**「Step 3 暂缓」已过期，已全部完成**；`ContactGrowthModel` 仍未做 | ⚠ |"),

("| `CONTACT_MODEL.md` | **部分被取代** | 两阶段联系度设计背景；旧输出公式与 Step 3 状态已过期 | ⚠ |",
 "| `CONTACT_MODEL.md` | **B 局部过期** | 对数映射模型有效；旧输出公式过期；**超限只由编织环控制** | ⚠ |"),

("| `PREREQUISITE_MODEL.md` | 数据模型冻结 | N of M 统一前置模型，**36 处代码引用** | ✅ |",
 "| `PREREQUISITE_MODEL.md` | **A 现行** | N-of-M 前置模型已实现冻结；`structure_formed` 不在其中 | ✅ |"),

("| `ARCH_DECISIONS.md` | 滚动更新 | 架构决策清单（AD-1…），**16 处被引用** | ✅ |",
 "| `ARCH_DECISIONS.md` | **A 现行** | AD-0…AD-16 **全部未被推翻**，是「为什么这么定」的权威出处 | ✅ |"),

("| `AUTO_UPGRADE_QUEUE_DESIGN.md` | 2026-12-02 | 自动升级队列；**已实现，但提交门禁仍关闭** | ✅ |",
 "| `AUTO_UPGRADE_QUEUE_DESIGN.md` | **A 现行** | 已实现；复核确认 `SUBMIT_GATE_OPEN` 仍为 false | ✅ |"),

("| `QUEUE_GUI_DESIGN.md` | 2026-12-02 | 队列 GUI；**已实施，§11 是实施记录（实现是底部抽屉，不是原设计的右侧栏）** | ✅ |",
 "| `QUEUE_GUI_DESIGN.md` | **A 现行** | 已实施；实际是**底部抽屉**而非右侧栏 | ✅ |"),

("| `SAVE_MIGRATION_CONTRACT.md` | M2-006 冻结 | 存档迁移契约 | ✅ |",
 "| `SAVE_MIGRATION_CONTRACT.md` | **A 现行** | 契约语义未变（`Map<ResourceLocation,Integer>`） | ✅ |"),

("| `ENERGY_ECONOMY_MODEL.md` | **计算部分整体被取代** | 历史能源经济方案；现行公式见 `POWER_CALCULATION_MODEL.md` | ❌ |",
 "| `ENERGY_ECONOMY_MODEL.md` | **C 已被取代** | 计算部分失效；现行公式见 `POWER_CALCULATION_MODEL.md` | ❌ |"),

("| `UI_SPEC.md` | 现行 | GUI 视觉规范（摘要） | ✅ |",
 "| `UI_SPEC.md` | **A 现行** | 视觉规范来自外部逐像素实测，不随本项目代码变动 | ✅ |"),
]


def main():
    dry = "--dry-run" in sys.argv
    with io.open(PATH, encoding="utf-8") as fh:
        text = fh.read()
    hit, miss = 0, []
    for old, new in REPL:
        if old in text:
            text = text.replace(old, new)
            hit += 1
        else:
            miss.append(old.split("|")[1].strip())
    print("替换成功 %d / %d" % (hit, len(REPL)))
    if miss:
        print("未命中（可能已手动改过）:")
        for m in miss:
            print("  " + m)
    if dry:
        print("[dry-run] 未写入")
        return
    with io.open(PATH, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(text)
    print("已写入 docs/INDEX.md")


if __name__ == "__main__":
    main()
