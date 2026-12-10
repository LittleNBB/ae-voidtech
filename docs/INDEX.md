# 文档总索引

> 本文件是 void-core 所有文档的**唯一导航入口**，同时定义**归类标准**。
> 新增文档时请按 §1 判定性质、放入对应目录、在 §3 表格加一行。
>
> ## ⚠️ 先读这一节（2026-12-06 时效审计结论）
>
> **用户要求**：把文档从新到旧查看，越旧的可能越失真，对旧文档做废除/归档/修正，
> 并在文档最前面给出理由。**已全部执行，理由写在各文件头部。**
>
> **统一判据见 `docs/DOC_STATUS_POLICY.md`**（A 现行 / B 局部过期 / C 已被取代 /
> D 历史快照 / E 已废止）。**只读本文表格而不读那份策略，会漏掉「为什么」。**
>
> **三条你必须知道的结论**：
>
> 1. **文档失效的根因是 12-03～12-06 的三次大跳跃**（18 个方块、三套多方块蓝图、
>    `PaymentPlan` 支付层），而文档体系最后一次成规模更新停在 **12-02**。
>    于是 `STATUS` / `ROADMAP` / `PENDING_VERIFICATION` 三份主状态文档**同时失真**，
>    其中 `ROADMAP` 把已完成的活列为「未开始」。
> 2. **「状态描述」失效快，「不变量」失效慢** —— 所以一份 11-28 写的文档可能
>    仍然有效（如 `SAVE_MIGRATION_CONTRACT`），而一份 12-02 写的文档可能部分过期。
>    **按章节判，不按整份文件判。**
> 3. **本轮新发现的代码缺陷**：13 个 `contact.cap_bonus` 节点因 `ModifierCollector.java:330`
>    硬编码 `0.0D` 而**效果为空**。详见 `docs/plan/STATUS.md` §6.2。
>
> **移动了 0 份文件** —— 本轮只加头注与就地修正，因为 500+ 处裸文件名引用会因改名失效
> （见 §1.3）。归档关系已在 §3.5 表格中维持。

- 最后整理：**2026-12-06 22:40（时效审计）**
- 文档总数：**72 份**（2026-12-10 重算；不含 `generated/` 下的工具产物）
- 归档前状态：根目录平铺 50 份 md + 1.03 MB，无分类，多份内容已被取代

---

## 0. 先读什么（接手顺序）

面向新接手的模型或人，按此顺序读可避免踩到过期文档：

| 序 | 文件 | 为什么 |
|---|---|---|
| 1 | `../README.md` | 这个模组是什么、怎么构建运行 |
| 2 | `DOC_STATUS_POLICY.md` | **哪些文档还能信、为什么**（时效五档 + 本轮实测依据） |
| 3 | `INDEX.md`（本文） | 文档分布与分类标准 |
| 4 | `plan/STATUS.md` | **现在什么状态**、哪些工作被暂停（**头部有旧值对照表**） |
| 5 | `plan/SYSTEM_VERIFICATION.md` | **唯一与代码同步的验收清单**（顶部多方块 8 条） |
| 6 | `design/POWER_CALCULATION_MODEL.md` | **当前生产实现的集中说明**（发电/联系度/输出） |
| 7 | `plan/ROADMAP.md` | 接下来做什么、什么不能碰（**读第一、二、七章；第三～六章以代码为准**） |
| 8 | `../规划.txt` | **产品唯一权威**（用户原始需求，850 行） |
| 9 | `design/ARCH_DECISIONS.md` | 已裁决的架构决策（AD-0…AD-16，**全部仍有效**） |
| 10 | 按任务查 `design/` | 具体实现前必读对应规格 |

⚠ **不要**从 `archive/PLAN.md` 开始读 —— 它的产品规则已作废。
⚠ **不要**把 `plan/PLAN_V2.md` 的**第二部分（技术实施）**当依据 —— 它写于 11-27，已严重过期。
⚠ `plan/PENDING_VERIFICATION.md` 已整份失真（D 历史快照），**不要当待办清单**。

---

## 1. 分类标准

### 1.1 五个目录的含义

| 目录 | 只放什么 | 判据（一句话） |
|---|---|---|
| `plan/` | 规划、状态、风险、冲突、验证清单、交接 | 回答「**现在/接下来**做什么」 |
| `design/` | 当前有效的规则、契约、接口、规格、因子表 | 回答「**该怎么做**」，读了要照着实现 |
| `research/` | 源码取证、实测数据、模拟结果、审计取证 | 回答「**依据是什么**」，读了据此做决策 |
| `reports/` | 里程碑交付报告、审查报告、验证报告 | 是**某个时间点的历史记录** |
| `archive/` | 已废弃、已被取代、阶段已完成 | **不要照着做**，保留仅作溯源 |
| `generated/` | 工具自动产出（`project-compass` 等） | **不是手写文档**，每次重跑会覆盖，不登记索引 |

### 1.2 判定顺序（命中即停）

给新文档归类时，从上往下问，第一个「是」就是答案：

1. 文档自己声明了 ⛔已废弃 / 已取消 / 已并入 / 被取代？ → `archive/`
2. 它描述的工作**已经完成**（交付报告、迁移完成、阶段收尾）？ → `archive/`
3. 它回答「现在什么状态 / 接下来做什么 / 什么不能碰」？ → `plan/`
4. 它的内容是**当前有效**的规则、契约、接口、规格？ → `design/`
5. 它是**取证/实测结论**（源码追踪、模拟数据、UI 审计）？ → `research/`
6. 它是**某个里程碑的交付或审查记录**？ → `reports/`
7. 以上都不是（一次性清单、样例、角色说明）？ → `archive/`

### 1.3 补充规则

- **文件名保持 `大写下划线.md`** 不变。全文有 500+ 处裸文件名引用，改名会全部失效。
- **图片**一律放 `docs/images/<主题>/`，主题 ∈ {`tree`, `gui`, `energy`, `queue`}。
- **机器可再生产物不进库**：`layout_dump*.json`、`_lang_*.json`、中间 png 等，已在 `.gitignore`。
- **`design/` 里的文档若被推翻**：不要删，移到 `archive/` 并在本表标注被谁取代。
- **文档头部写了「部分过期」但仍被引用的**：留在原目录，在本表 §3 的「备注」列写明过期范围，不假装它完全有效。

---

## 2. 快速查找

| 我想知道… | 去看 |
|---|---|
| 现在做到哪了 | `plan/STATUS.md` |
| 接下来做什么 | `plan/ROADMAP.md` |
| 有哪些已知风险 | `plan/RISKS.md` |
| 有哪些设计冲突未解决 | `plan/CONFLICTS.md` |
| 产品到底要什么（原始需求） | `../规划.txt` |
| 某个架构决策为什么这么定 | `design/ARCH_DECISIONS.md` |
| 数值因子的默认值/范围/允许操作 | `design/POWER_CALCULATION_MODEL.md` §8（当前消费矩阵）；`design/FACTOR_SPEC.md`（历史规格，部分过期） |
| 发电计算模型（当前实现） | `design/POWER_CALCULATION_MODEL.md` |
| 升级树长什么样、前置怎么算 | `design/UPGRADE_TREE_GRAPH_DESIGN.md` |
| 前置条件的 N of M 模型 | `design/PREREQUISITE_MODEL.md` |
| 联系度怎么算 | `design/POWER_CALCULATION_MODEL.md` §5 |
| 能源经济公式 | `design/POWER_CALCULATION_MODEL.md` |
| 怎么给升级树加节点（作者手册） | `design/UPGRADE_CONTENT_API.md` |
| 终端 UI 契约 | `design/UI_LAYOUT_CONTRACT.md` |
| 存档迁移契约 | `design/SAVE_MIGRATION_CONTRACT.md` |
| AE2 注册表重载行为 | `research/REGISTRY_RELOAD_EXPERIMENT.md` |
| 能源模型模拟结果 | `research/ENERGY_ECONOMY_RESULTS.md` |
| 开发脚本怎么用 | `plan/DEV_SCRIPTS.md` |
| 多方块工作线交接 | `plan/HANDOFF_PARALLEL_MULTIBLOCK.md` |

---

## 3. 全量文件表

「可据以实施」列：✅ = 可以照它写代码；⚠ = 主体有效但有局部过期；❌ = 不要照着做。

> **2026-12-06 时效审计**：下表「时效」列是本轮新增的判定（A 现行 / B 局部过期 /
> C 已被取代 / D 历史快照 / E 已废止）。**每份文件的头部都写了具体理由**，
> 本表只给结论。判据见 `DOC_STATUS_POLICY.md` §二。

### 3.1 `plan/` — 现行规划与状态（14）

| 文件 | 状态 | 用途 | 可据以实施 |
|---|---|---|---|
| `PLAN_V2.md` | **B 分半**（11-27） | 第一部分产品规则 A 有效；**第二部分技术实施严重过期，勿用** | ⚠ |
| `ROADMAP.md` | **B 局部过期**（11-29，12-06 复核） | **第一/二/七章有效**（硬约束、D1–D18、文档规矩）；三～六章「做了没有」以代码为准 | ⚠ |
| `STATUS.md` | **B 局部过期**（12-02，12-06 复核） | 当前状态。**头部有旧值/实测对照表**；A 档验证用户已暂停；多方块已落地；新增 §6.2 `cap_bonus` 断链 | ⚠ |
| `RISKS.md` | **B 局部过期**（11-28，12-06 复核） | 头部有重排后状态表；新增 **R12（`cap_bonus` 断链）**；R11 已修 | ⚠ |
| `CONFLICTS.md` | **B 局部过期**（11-27，12-06 复核） | 冲突登记册，C1–C22 仍作引用锚点；**C8/C12/C20/C21 的「代码立场」已变** | ⚠ |
| `SYSTEM_VERIFICATION.md` | **A 现行**（12-06） | **唯一与代码同步的验收清单**。顶部「多方块阶段验收」8 条是当前主线 | ✅ |
| `PENDING_VERIFICATION.md` | **D 历史快照，整份失真** | 11-28 的遗留清单。7 条已逐条证伪，**不要当待办** | ❌ |
| `HANDOFF_PARALLEL_MULTIBLOCK.md` | **D 历史快照（任务已完成）** | 多方块开工交接。**接收方已干完**；`module:` 通道已实现，`structure_formed` 仍未实现 | ❌ |
| `DEV_SCRIPTS.md` | **A 现行** | `tools/` 开发脚本手册。`file.encoding=GBK` 不可改 | ✅ |
| `PHASE_2B_C_PLAN.md` | **B 局部过期** | 三项源码核验仍有效；**基线 `bc656b0` 已落后 16 提交** | ⚠ |
| `PHASE_2B_RECOVERY_STRATEGY.md` | **现行（D18）** | **合成任务恢复策略：可用性优先**。三条底线 + R1–R6 验收标准。**改恢复行为前先读这个** | ✅ |
| `PHASE_2B_VM_VERIFICATION.md` | **C 已被取代**（验收定位） | §一/§五 技术核验仍有效；**验收定位被 D18 策略文档取代** | ⚠ |
| `V2_TEST_DATA_INJECTION_PLAN.md` | 降级为可选 | 方案乙（真实 NBT 来源）研究。**D18 后不再阻塞** | ⚠ |

### 3.2 `design/` — 当前有效的设计规格（18）

| 文件 | 状态 | 用途 | 可据以实施 |
|---|---|---|---|
| `ARCH_DECISIONS.md` | **A 现行** | AD-0…AD-16 **全部未被推翻**，是「为什么这么定」的权威出处 | ✅ |
| `FACTOR_SPEC.md` | **B 局部过期** | 因子表有效；**「实现未启动」已过期**；`cap_bonus` 存在断链 | ⚠ |
| `MODIFIER_ARCHITECTURE.md` | **B 局部过期** | 分层架构有效；**「Step 3 暂缓」已过期，已全部完成**；`ContactGrowthModel` 仍未做 | ⚠ |
| `POWER_CALCULATION_MODEL.md` | **当前实现** | 发电计算模型集中说明：输入、吞吐、EMA、联系度、输出、AE/FE 与模块接入边界 | ✅ |
| `CONTACT_MODEL.md` | **B 局部过期** | 对数映射模型有效；旧输出公式过期；**超限只由编织环控制** | ⚠ |
| `ENERGY_ECONOMY_MODEL.md` | **C 已被取代** | 计算部分失效；现行公式见 `POWER_CALCULATION_MODEL.md` | ❌ |
| `PREREQUISITE_MODEL.md` | **A 现行** | N-of-M 前置模型已实现冻结；`structure_formed` 不在其中 | ✅ |
| `RULE_COMPONENTS_DESIGN.md` | **B 局部过期** | 职责边界仍冻结；**「实现待定」已过期，四组件全部已实现** | ⚠ |
| `UPGRADE_TREE_GRAPH_DESIGN.md` | **B 局部过期** | 拓扑已落地（143 节点）；**`structure_formed` 确认未实现** | ⚠ |
| `AUTO_UPGRADE_QUEUE_DESIGN.md` | **A 现行** | 已实现；复核确认 `SUBMIT_GATE_OPEN` 仍为 false | ✅ |
| `QUEUE_GUI_DESIGN.md` | **A 现行** | 已实施；实际是**底部抽屉**而非右侧栏 | ✅ |
| `SAVE_MIGRATION_CONTRACT.md` | **A 现行** | 契约语义未变（`Map<ResourceLocation,Integer>`） | ✅ |
| `TERMINAL_ARCHITECTURE.md` | **A 现行** | 三页签已落地；WTLib 无线终端仍未做 | ✅ |
| `UI_LAYOUT_CONTRACT.md` | **B 局部过期** | AE2 取证有效；**描述的是旧核心 GUI**，分面配置已删、升级入口已迁走 | ⚠ |
| `UI_SPEC.md` | **A 现行** | 视觉规范来自外部逐像素实测，不随本项目代码变动 | ✅ |
| `UPGRADE_CONTENT_API.md` | **B 局部过期** | 作者手册有效；**「一次性购买未落地」已过期**（`max_level` 出现 0 次） | ⚠ |
| `UPGRADE_COST_DESIGN.md` | **B 局部过期** | 成本结构设计有效；**「未实现」已过期，已数据化** | ⚠ |

### 3.3 `research/` — 取证与实测（18）

| 文件 | 状态 | 用途 | 可据以实施 |
|---|---|---|---|
| `ARCH_RESEARCH.md` | 2026-11-28 | 技术架构研究 | ⚠ 头部标「部分过期」 |
| `COST_DATAFORM_RESEARCH.md` | — | 物品成本数据化调研 | ✅ |
| `ENERGY_ECONOMY_RESULTS.md` | 已修正 | 能源模型模拟结果（含 4 张图） | ✅ |
| `REGISTRY_LIFECYCLE_TRACE.md` | — | RegistryAccess 生命周期源码追踪 | ✅ |
| `REGISTRY_RELOAD_EXPERIMENT.md` | — | Datapack Registry 重载：源码+实测双验 | ✅ |
| `UI_AUDIT.md` | 2026-11-28 | AE2 升级槽 UI 取证与重审 | ⚠ 头部标「部分过期」 |
| `FE_OUTPUT_DESIGN.md` | 裁决后 | FE 输出设计（AD-2b） | ⚠ 头部标「部分过期」 |
| `REQUESTER_COMPARISON_REPORT.md` | 2026-12-02 | **`ResearchMaterialOrderService` × `CoreCraftingRequester` 逐方法对照**。含 `addLink` 幂等边界、CPU 侧缺失、产物处置对比 | ✅ |
| `V2_PREREQ_SOURCE_VERIFICATION.md` | 2026-12-02 | **`getActionableNode()` 契约三项源码核验**。`isDead` 调用频率、`removeNode` 时机、`links` 暴露窗口 | ✅ |
| `TEST_CLASSPATH_PROBE_RESULT.md` | 2026-12-02 | **test 源集能否碰 MC/AE2 类**的三层探测结论（含回退记录） | ✅ |
| `REGISTRY_LIFECYCLE_VERIFICATION_PLAN.md` | 2026-11-30 | **注册生命周期怎么自动化验证**：四条路径（runServer 自检 / 自检命令 / gametest / 静态审计）的可行性、覆盖与盲区对比，含推荐方案与骨架 | ✅ |
| `UPWARD_DEP_AUDIT.md` | 2026-11-30 | **剩余向上依赖逐条核实**：校正基线 3 处，9 条待办的「今天能做 / 必须等 / 不做」判定与具体改法 | ✅ |
| `TEST_COVERAGE_GAP.md` | 2026-11-30 | **测试缺口**：897 用例的包级分布、9 个零测试包、三条「疑似零测试」的核实（2 条与简报不符） | ✅ |

### 3.4 `reports/` — 里程碑交付/审计（9）

| 文件 | 时间点 | 用途 |
|---|---|---|
| `PROJECT_AUDIT.md` | 2026-11-28 | 项目现状审计 |
| `VERIFICATION.md` | 2026-11-27 | 功能验证清单（历史快照） |
| `M2_001_REPORT.md` | 2026-11-28 | M2-001 实装交付报告 |
| `REVIEW_M2_002.md` | 2026-11-28 | M2-002 审查报告 |
| `CLIENT_SYNC_REPORT.md` | 2026-11-28 | 客户端同步实机验证 |
| `COST_DATAFICATION_REPORT.md` | 2026-11-28 | 成本数据化交付 |
| `UPGRADE_COST_AUDIT.md` | 2026-11-28 | 升级成本/支付流程审计 |
| `UPGRADE_TREE_MIGRATION_ANALYSIS.md` | 2026-11-28 | UpgradeTree 数据化改造影响分析（已实施） |

### 3.5 `archive/` — 已废弃/被取代/已完成（10）

⚠ **以下文档不要照着做**，保留仅为溯源。

| 文件 | 归档理由 | 被谁取代 |
|---|---|---|
| `PLAN.md` | **正式降级为历史技术参考**（v1.0, 2026-11-25） | 产品规则 → `../规划.txt`；技术 → `plan/PLAN_V2.md`。AE2 实测部分仍有效 |
| `SIDE_CONFIG_DESIGN.md` | ⛔ 整体废弃，功能已从代码删除 | `design/ARCH_DECISIONS.md` 的 AD-13「面语义固定」 |
| `MATERIAL_ECONOMY_PROFILE.md` | 🔴 整体取消（用户：成本我自己设计） | 无；机制数据部分见 §2 |
| `CONTACT_RATE_REVISION.md` | 🔴 已并入 | `design/ENERGY_ECONOMY_MODEL.md` §2.3/§2.4 |
| `PHASE1_LAYOUT_OPTIMIZATION.md` | 阶段已完成 | 后续拓扑工作见 `plan/ROADMAP.md` |
| `PHASE3_MIGRATION_DESIGN.md` | 迁移已完成 | 现行语义见 `design/UPGRADE_CONTENT_API.md` |
| `DAG_SAMPLE_9NODES.md` | 样例，非最终升级树 | `design/UPGRADE_TREE_GRAPH_DESIGN.md` |
| `IMPL_BRIEF.md` | 编码简报，已执行完毕 | — |
| `NOTES.md` | M1 时期开发笔记（2026-11-25） | `plan/STATUS.md` |
| `AGENT_ROLES.md` | 0 个 Agent 在跑，纯历史 | — |

---

## 4. 图片

图片按主题分在 `images/` 下，供文档以相对路径引用。

| 目录 | 内容 | 被谁引用 |
|---|---|---|
| `images/tree/` | 升级树拓扑示意、9/16 节点样例、时代Ⅱ节点、布局优化对比 | `design/ARCH_DECISIONS.md`、`archive/PHASE1_LAYOUT_OPTIMIZATION.md` |
| `images/gui/` | GUI 预览早/中/晚期、成本 mockup、材质预览 | `design/TERMINAL_ARCHITECTURE.md` |
| `images/energy/` | α 曲线、新旧模型对比、投资路径、吞吐×供料热力图 | `research/ENERGY_ECONOMY_RESULTS.md` |
| `images/queue/` | 队列状态机、调度时序 | `design/AUTO_UPGRADE_QUEUE_DESIGN.md` |

⚠ **Markdown 里引用图片的路径基准是「文件所在目录」**，不是仓库根：
- `docs/research/X.md` 里写 `../images/energy/y.png`
- `docs/design/X.md` 里写 `../images/tree/y.png`

`tools/*.py` 里的渲染脚本输出路径写的是 `docs/images/...`（相对仓库根，因为脚本在仓库根运行）。

---

## 5. `generated/project-compass/`（纯工具产物）

`docs/generated/project-compass/` 由 `project_compass_report` 生成，**每次重跑会覆盖**，因此：
- 不在本索引里逐份登记，不计入手写文档总数
- **不手工编辑**（改了会被覆盖）
- `project-compass.json` 已在 `.gitignore`（830 KB 机器产物）

> **2026-12-10 迁移**：原在 `docs/project-compass/`，因与手写文档混放、且体积占全库 16%，
> 移入 `generated/` 隔离。两份人工维护的权威文档同时移出到 `research/`（见下）。

**工具生成五份**：`ONBOARDING` / `ARCHITECTURE` / `MODULE_MAP` / `KEY_FLOWS` / `GETTING_STARTED`

**人工维护两份（不会被重跑覆盖，是这里的权威，2026-12-10 移入 `research/`）**：

| 文件 | 维护于 | 内容 | 什么时候读 |
|---|---|---|---|
| `research/VOIDCORE_ANALYSIS.md` | 2026-11-29 | 校准工具的三处误判（`kind=cli`、依赖「数据不足」、孤立文件不可信） | **读上面五份之前先读它** |
| `research/VOIDCORE_STRUCTURE_BASELINE.md` | 2026-12-02 | **代码结构优化基线**：包级 SCC 实测、19 条向上依赖逐条 `文件:行`、五步改造路径、优先级清单 | **准备重构任何结构之前必读** |

> ⚠ 这两份的共同作用：`ARCHITECTURE.md` 的「模块没有测试文件」「孤立文件 22 个」
> 「检出 1 处循环依赖（16 模块）」等结论都**有系统性偏差**（分别因为跨包测试、
> 只看 import、漏算全限定名）。
> **不要**据它们删除代码；判定依据见 `VOIDCORE_STRUCTURE_BASELINE.md` §1.1 / §3.1。

配套脚本（可再生，跑一次即可复算全部数字）：

```bash
python tools/analyze_package_graph.py    # 包级依赖图 + SCC + 贪心破环
python tools/render_structure_charts.py  # docs/images/structure/structure-baseline.png
```

---

## 6. 新增文档时的操作

```bash
# 1. 判定性质（按 §1.2 七步）
# 2. 放入对应目录，并在 §3 表格加一行
# 3. 若有图片，放 docs/images/<主题>/

# 4. 如果文件名是新的，把它加进 tools/reclassify_docs.py 的 MAP，
#    然后跑一次检查有没有遗漏：
python tools/reclassify_docs.py --dry-run

# 5. 如果正文里引用了其他文档，批量修路径（先 dry-run 审）：
python tools/fix_doc_refs.py --dry-run
python tools/fix_doc_refs.py --apply
```

⚠ `fix_doc_refs.py` 会跳过两类误伤：
- 文档自己的 H1 标题（`# AGENT_ROLES.md — xxx` 是文档标识，不是引用）
- `tools/reclassify_docs.py` 自身（映射表的键是文件名数据）

---

## 7. 本次整理的历史

2026-11-30：根目录 50 份 md（1.03 MB）平铺无分类，出现「内容过时」问题。
根因不是文档质量，而是**按时间堆叠、没有时效标注**：

- `PLAN.md` 被 `PLAN_V2.md` 正式降级，但 `README.md` 仍写着它是「唯一权威」
- 6 份文档头部自带「部分内容已过期」，但和平行文档混在一起，读者无法区分
- 3 份文档已整体废弃（`SIDE_CONFIG_DESIGN` / `MATERIAL_ECONOMY_PROFILE` / `CONTACT_RATE_REVISION`）

处理方式：按**文档性质**（而非主题）分五个目录，用 `git mv` 保留历史，
一次性修掉 519 处引用路径 + 4 处图片相对路径，并建立本索引作为分类标准的唯一出处。

**为什么不按主题分**：同一主题（如「升级成本」）会同时存在「现行设计」「研究取证」
「交付报告」「已废弃」四份文档。按主题分会把不同时效的东西塞进一个目录，
下次依然无法判断哪份有效 —— 那是把问题从「目录太浅」变成「目录太深」。

**代价**：`PLAN.md` 移入 `archive/` 后，全文 161 处引用变成 `docs/archive/PLAN.md`，
正文变长；换来的是读者一眼能看出它已降级。
