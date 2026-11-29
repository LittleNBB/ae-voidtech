# MODULE_MAP · void-core 模块地图

> **生成时间**：2026-11-29T10:23:15.160Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 39 / 文件 194 / 符号 4366 / 路由 0；流程 14 条；扫描告警 2 条。

> 模块 = IR 中的目录单元（`Module.id` 为相对目录，根目录记为 `.`）。职责由符号命名、文档与依赖关系**归纳**，非人工声明。

## 1. 模块依赖总览

```mermaid
flowchart TD
  %% 模块依赖图：节点 39 个 / 边 64 条，本次绘制 39 个节点
  subgraph sg_source["源码 source"]
    direction TB
    n3["src/main/java/dev/voidcore · 569 行 · 2 文件 · 113 符号"]
    n4["src/main/java/dev/voidcore/block · 197 行 · 2 文件 · 27 符号"]
    n5["src/main/java/dev/voidcore/blockentity · 1783 行 · 4 文件 · 227 符号"]
    n6["src/main/java/dev/voidcore/client · 2217 行 · 4 文件 · 399 符号"]
    n7["src/main/java/dev/voidcore/compat/mekanism · 350 行 · 3 文件 · 48 …"]
    n8["src/main/java/dev/voidcore/event · 245 行 · 1 文件 · 47 符号"]
    n9["src/main/java/dev/voidcore/item · 93 行 · 2 文件 · 15 符号"]
    n10["src/main/java/dev/voidcore/logic · 2044 行 · 10 文件 · 266 符号"]
    n11["src/main/java/dev/voidcore/menu · 1010 行 · 2 文件 · 139 符号"]
    n12["src/main/java/dev/voidcore/modifier · 1194 行 · 8 文件 · 176 符号"]
    n13["src/main/java/dev/voidcore/parts · 385 行 · 1 文件 · 65 符号"]
    n14["src/main/java/dev/voidcore/registry · 381 行 · 7 文件 · 93 符号"]
    n15["src/main/java/dev/voidcore/upgrade · 3726 行 · 10 文件 · 649 符号"]
    n16["src/main/java/dev/voidcore/upgrade/client · 493 行 · 3 文件 · 59 符号"]
    n17["src/main/java/dev/voidcore/upgrade/net · 1115 行 · 6 文件 · 180 符号"]
    n18["src/main/java/dev/voidcore/upgrade/server · 225 行 · 1 文件 · 27 符号"]
    n37["tools · 5619 行 · 18 文件 · 283 符号"]
  end
  subgraph sg_test["测试 test"]
    direction TB
    n31["src/test/java/dev/voidcore/logic · 1245 行 · 5 文件 · 340 符号"]
    n32["src/test/java/dev/voidcore/modifier · 926 行 · 3 文件 · 272 符号"]
    n33["src/test/java/dev/voidcore/parts · 214 行 · 1 文件 · 41 符号"]
    n34["src/test/java/dev/voidcore/upgrade · 1853 行 · 6 文件 · 710 符号"]
    n35["src/test/java/dev/voidcore/upgrade/client · 302 行 · 1 文件 · 112 …"]
    n36["src/test/java/dev/voidcore/upgrade/net · 384 行 · 2 文件 · 78 符号"]
  end
  subgraph sg_config["配置 config"]
    direction TB
    n21["src/main/resources/assets/voidcore/blockstates · 14 行 · 2 文件"]
    n22["src/main/resources/assets/voidcore/lang · 200 行 · 2 文件"]
    n23["src/main/resources/assets/voidcore/models/block · 14 行 · 2 文件"]
    n24["src/main/resources/assets/voidcore/models/item · 21 行 · 4 文件"]
    n25["src/main/resources/assets/voidcore/models/part · 16 行 · 2 文件"]
    n26["src/main/resources/data/minecraft/tags/block/mineable · 7 行 · 1…"]
    n27["src/main/resources/data/voidcore/loot_table/blocks · 40 行 · 2 文件"]
    n28["src/main/resources/data/voidcore/recipe · 57 行 · 2 文件"]
    n29["src/main/resources/data/voidcore/tags/item · 4 行 · 1 文件"]
    n30["src/main/resources/data/voidcore/voidcore/upgrade_node · 202 行 …"]
  end
  subgraph sg_docs["文档 docs"]
    direction TB
    n0["void-core · 19039 行 · 58 文件"]
  end
  subgraph sg_asset["资源 asset"]
    direction TB
    n1[".run · 50 行 · 2 文件"]
    n2["gradle/wrapper · 7 行 · 1 文件"]
    n19["src/main/resources · 7 行 · 1 文件"]
    n20["src/main/resources/META-INF · 53 行 · 1 文件"]
    n38["tools/data · 101 行 · 2 文件"]
  end
  n3 -->|1| n5
  n3 -->|7| n14
  n3 -->|2| n15
  n3 -->|1| n17
  n4 -->|1| n5
  n4 -->|1| n10
  n4 -->|1| n11
  n5 -->|3| n3
  n5 -->|6| n10
  n5 -->|2| n14
  n5 -->|5| n15
  n5 -->|1| n18
  n6 -->|3| n3
  n6 -->|1| n7
  n6 -->|4| n10
  n6 -->|2| n11
  n6 -->|1| n14
  n6 -->|2| n15
  n6 -->|2| n16
  n7 -->|4| n5
  n7 -->|2| n10
  n8 -->|1| n3
  n8 -->|1| n14
  n9 -->|1| n13
  n10 -->|4| n3
  n10 -->|1| n5
  n11 -->|1| n3
  n11 -->|2| n5
  n11 -->|1| n10
  n11 -->|3| n14
  n11 -->|1| n18
  n12 -->|1| n3
  n13 -->|1| n3
  n13 -->|1| n5
  n13 -->|1| n11
  n14 -->|6| n3
  n14 -->|2| n4
  n14 -->|2| n5
  n14 -->|1| n7
  n14 -->|2| n9
  n14 -->|2| n10
  n14 -->|2| n11
  n14 -->|1| n13
  n15 -->|2| n3
  n15 -->|1| n10
  n15 -->|1| n12
  n16 -->|1| n3
  n16 -->|1| n15
  n17 -->|3| n3
  n17 -->|1| n5
  n17 -->|2| n11
  n17 -->|1| n12
  n17 -->|7| n15
  n17 -->|2| n16
  n17 -->|1| n18
  n18 -->|1| n3
  n18 -->|2| n10
  n18 -->|3| n15
  n31 -.->|2| n3
  n32 -.->|1| n3
  n32 -.->|1| n10
  n34 -.->|1| n12
  n35 -.->|1| n15
  n36 -.->|1| n15
  %% 图例：实线为同层依赖，虚线为跨层依赖，共 6 条跨层依赖
```

> 按模块 kind 分层绘制；模块 39 个、依赖边 64 条（图数据缺失时用 `Module.dependsOn` 合成）。

## 2. 模块清单

| 模块 | 语言 | 文件数 | LOC | 符号数 | 依赖数 | 环 | 风险 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `.` | text、markdown | 58 | 19039 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `.run` | text | 2 | 50 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `gradle/wrapper` | text | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore` | java | 2 | 569 | 113 | 4 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/block` | java | 2 | 197 | 27 | 3 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/blockentity` | java | 4 | 1783 | 227 | 5 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/client` | java | 4 | 2217 | 399 | 7 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/compat/mekanism` | java | 3 | 350 | 48 | 2 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/event` | java | 1 | 245 | 47 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/item` | java | 2 | 93 | 15 | 1 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/logic` | java | 10 | 2044 | 266 | 2 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/menu` | java | 2 | 1010 | 139 | 5 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/modifier` | java | 8 | 1194 | 176 | 1 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/parts` | java | 1 | 385 | 65 | 3 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/registry` | java | 7 | 381 | 93 | 8 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade` | java | 10 | 3726 | 649 | 3 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/client` | java | 3 | 493 | 59 | 2 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/net` | java | 6 | 1115 | 180 | 7 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/server` | java | 1 | 225 | 27 | 3 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources` | text | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/META-INF` | text | 1 | 53 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/blockstates` | json | 2 | 14 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/lang` | json | 2 | 200 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/block` | json | 2 | 14 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/item` | json | 4 | 21 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/part` | json | 2 | 16 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/minecraft/tags/block/mineable` | json | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/loot_table/blocks` | json | 2 | 40 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/recipe` | json | 2 | 57 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/tags/item` | json | 1 | 4 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/voidcore/upgrade_node` | json | 9 | 202 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/logic` | java | 5 | 1245 | 340 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/modifier` | java | 3 | 926 | 272 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/parts` | java | 1 | 214 | 41 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade` | java | 6 | 1853 | 710 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/client` | java | 1 | 302 | 112 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/net` | java | 2 | 384 | 78 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `tools` | java、python、text | 18 | 5619 | 283 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `tools/data` | text | 2 | 101 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |

## 3. 模块详情

### `.` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `.`，主要语言 text、markdown；证据：`.gitignore:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 58 个、LOC 19039、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `PLAN_V2.md` | markdown | 1202 | 0 | — | 0 | `PLAN_V2.md:1` |
| `PLAN.md` | markdown | 1046 | 0 | — | 0 | `PLAN.md:1` |
| `规划.txt` | text | 850 | 0 | — | 0 | `规划.txt:1` |
| `ARCH_RESEARCH.md` | markdown | 769 | 0 | — | 0 | `ARCH_RESEARCH.md:1` |
| `ARCH_DECISIONS.md` | markdown | 759 | 0 | — | 0 | `ARCH_DECISIONS.md:1` |
| `COST_DATAFORM_RESEARCH.md` | markdown | 711 | 0 | — | 0 | `COST_DATAFORM_RESEARCH.md:1` |
| `UPGRADE_TREE_GRAPH_DESIGN.md` | markdown | 701 | 0 | — | 0 | `UPGRADE_TREE_GRAPH_DESIGN.md:1` |
| `UI_AUDIT.md` | markdown | 657 | 0 | — | 0 | `UI_AUDIT.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `tools` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `tools`，主要语言 java、python、text；核心符号 `fig_alpha_curves`、`PrereqGroup`、`validate`、`Node`、`N`；证据：`tools/CheckMekanismIsolation.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 18 个、LOC 5619、符号 283 个、入口文件 14 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore；检测到未闭合的括号，缩进配平已降级

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `tools/render_energy_charts.py` | python | 796 | 15 | `fig_alpha_curves`(185)、`fig_investment_paths`(287)、`_snapshot_pae`(469)、`fig_throughput_heatmap`(486) | 0 | `tools/render_energy_charts.py:1` |
| `tools/dag_rules.py` | python | 612 | 39 | `PrereqGroup`(28)、`validate`(39)、`Node`(65)、`effective_groups`(112) | 0 | `tools/dag_rules.py:1` |
| `tools/simulate_energy_economy.py` | python | 486 | 22 | `a_tick`(67)、`simulate_b`(177)、`verify_against_java`(252)、`selfcheck`(310) | 0 | `tools/simulate_energy_economy.py:1` |
| `tools/test_dag_rules.py` | python | 477 | 62 | `N`(27)、`ROOT`(37)、`Base`(42)、`assertHas`(46) | 0 | `tools/test_dag_rules.py:1` |
| `tools/simulate_contact_log.py` | python | 470 | 15 | `simulate_current`(74)、`contact_target_hyperbolic`(134)、`simulate_target_follow`(162)、`verify_1_compare_models`(237) | 0 | `tools/simulate_contact_log.py:1` |
| `tools/gen_textures.py` | python | 393 | 14 | `draw_panel_icon`(210)、`draw_bare_item`(251)、`check_item_icon`(340)、`main`(354) | 0 | `tools/gen_textures.py:1` |
| `tools/crosscheck_validators.py` | python | 357 | 6 | `build_sample`(35)、`broken_samples`(84)、`run_python`(133)、`main`(299) | 0 | `tools/crosscheck_validators.py:1` |
| `tools/test_energy_economy.py` | python | 286 | 53 | `Base`(27)、`assertMonoNonDecreasing`(31)、`TestRUpIsConstant`(66)、`test_independent_of_anything`(78) | 0 | `tools/test_energy_economy.py:1` |

**对外接口**

- 导出符号 15 个：`CheckMekanismIsolation`（`tools/CheckMekanismIsolation.java`:25）、`IllegalStateException`（`tools/CheckMekanismIsolation.java`:105）、`add`（`tools/CheckMekanismIsolation.java`:66）、`classReferences`（`tools/CheckMekanismIsolation.java`:84）、`exit`（`tools/CheckMekanismIsolation.java`:79）、`filter`（`tools/CheckMekanismIsolation.java`:55）、`isForbiddenReference`（`tools/CheckMekanismIsolation.java`:39）、`main`（`tools/CheckMekanismIsolation.java`:48）、`println`（`tools/CheckMekanismIsolation.java`:72）、`println`（`tools/CheckMekanismIsolation.java`:74） 等 15 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade`，主要语言 java；核心符号 `UpgradeTreeValidator`、`UpgradeUnlockEvaluator`、`UpgradeNodeCodec`、`UpgradeTreeSnapshot`、`UpgradePlayerState`；证据：`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 10 个、LOC 3726、符号 649 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java` | java | 1293 | 229 | `UpgradeTreeValidator`(40)、`computeQuarantine`(1040)、`validateCostEntries`(931)、`ruleEraBoundary`(663) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java` | java | 427 | 65 | `UpgradeUnlockEvaluator`(65)、`describe`(397)、`UpgradeUnlockEvaluator`(78)、`block`(424) | 1 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeNodeCodec.java` | java | 377 | 96 | `UpgradeNodeCodec`(66)、`decode`(158)、`encode`(127)、`readStringList`(348) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeNodeCodec.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeNode.java` | java | 363 | 56 | `Kind`(236)、`Role`(275)、`Pacing`(317)、`fromId`(293) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeNode.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java` | java | 323 | 58 | `UpgradeTreeSnapshot`(33)、`entryOf`(244)、`withGeneration`(196)、`getNode`(172) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java` | java | 260 | 48 | `apply`(142)、`prepare`(71)、`idFromPath`(123)、`describeCurrent`(237) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradePlayerState.java` | java | 243 | 35 | `UpgradePlayerState`(43)、`ImmutableState`(193)、`EmptyState`(163)、`of`(142) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradePlayerState.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradePurchaseGate.java` | java | 200 | 21 | `UpgradePurchaseGate`(50)、`Reject`(78)、`Decision`(117)、`UpgradePurchaseGate`(70) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradePurchaseGate.java:1` |

**对外接口**

- 导出符号 548 个：`NodeEffectCodec`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:31）、`NodeEffectCodec`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:33）、`apply`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:55）、`fieldOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:50）、`fieldOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:54）、`listOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:60）、`optionalFieldOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:52）、`validate`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:41）、`BRANCH`（`src/main/java/dev/voidcore/upgrade/UpgradeNode.java`:278）、`CONTENT`（`src/main/java/dev/voidcore/upgrade/UpgradeNode.java`:240） 等 548 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/upgrade/client`、`src/test/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 8 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade`，主要语言 java；核心符号 `UpgradeTreeValidatorTest`、`UpgradePipelineTest`、`UpgradePurchaseGateTest`、`UpgradeNodeEffectValidationTest`、`CrosscheckParityTest`；证据：`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 6 个、LOC 1853、符号 710 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java` | java | 535 | 236 | `UpgradeTreeValidatorTest`(29)、`NofM`(271)、`EraBoundary`(105)、`EraEntryRef`(188) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java` | java | 513 | 194 | `UpgradePipelineTest`(28)、`LayerOrder`(168)、`NofMEndToEnd`(243)、`EraEntryExemption`(366) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/UpgradePurchaseGateTest.java` | java | 316 | 88 | `UpgradePurchaseGateTest`(29)、`Delegated`(170)、`MultiLevel`(258)、`IdempotencyGate`(117) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradePurchaseGateTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/UpgradeNodeEffectValidationTest.java` | java | 236 | 70 | `UpgradeNodeEffectValidationTest`(22)、`Isolation`(93)、`Valid`(64)、`WholeNodeIsolation`(171) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradeNodeEffectValidationTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java` | java | 191 | 89 | `CrosscheckParityTest`(37)、`goodSample`(63)、`nofmParity`(146)、`eraBelowParity`(160) | 0 | `src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/NodeBuilder.java` | java | 62 | 33 | `NodeBuilder`(17)、`build`(56)、`NodeBuilder`(36)、`all`(24) | 0 | `src/test/java/dev/voidcore/upgrade/NodeBuilder.java:1` |

**对外接口**

- 导出符号 696 个：`CrosscheckParityTest`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:37）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:65）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:66）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:68）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:70）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:72）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:74）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:76）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:78）、`add`（`src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java`:80） 等 696 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/client` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/client`，主要语言 java；核心符号 `UpgradeTreeScreen`、`PowerCoreScreen`、`VoidPalette`、`render`、`nodeTooltip`；证据：`src/main/java/dev/voidcore/client/ClientSetup.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 2217、符号 399 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.client；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/client/UpgradeTreeScreen.java` | java | 1259 | 189 | `UpgradeTreeScreen`(114)、`nodeTooltip`(1163)、`buildLayout`(247)、`renderBg`(773) | 0 | `src/main/java/dev/voidcore/client/UpgradeTreeScreen.java:1` |
| `src/main/java/dev/voidcore/client/PowerCoreScreen.java` | java | 768 | 164 | `PowerCoreScreen`(58)、`render`(570)、`renderBg`(494)、`init`(263) | 0 | `src/main/java/dev/voidcore/client/PowerCoreScreen.java:1` |
| `src/main/java/dev/voidcore/client/VoidPalette.java` | java | 160 | 40 | `VoidPalette`(18)、`drawCardPanel`(83)、`contactTier`(148)、`drawPanel`(128) | 0 | `src/main/java/dev/voidcore/client/VoidPalette.java:1` |
| `src/main/java/dev/voidcore/client/ClientSetup.java` | java | 30 | 6 | `ClientSetup`(19)、`onRegisterMenuScreens`(25)、`ClientSetup`(21)、`bus`(13) | 0 | `src/main/java/dev/voidcore/client/ClientSetup.java:1` |

**对外接口**

- 导出符号 276 个：`ClientSetup`（`src/main/java/dev/voidcore/client/ClientSetup.java`:19）、`ClientSetup`（`src/main/java/dev/voidcore/client/ClientSetup.java`:21）、`onRegisterMenuScreens`（`src/main/java/dev/voidcore/client/ClientSetup.java`:25）、`register`（`src/main/java/dev/voidcore/client/ClientSetup.java`:26）、`register`（`src/main/java/dev/voidcore/client/ClientSetup.java`:28）、`PowerCoreScreen`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:246）、`PowerCoreScreen`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:58）、`UpgradeButton`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:323）、`UpgradeButton`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:328）、`add`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:424） 等 276 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 7 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/logic` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/logic`，主要语言 java；核心符号 `UpgradeTree`、`Payments`、`CoreMath`、`UpgradeLevelData`、`UpgradeLevels`；证据：`src/main/java/dev/voidcore/logic/CoreLink.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 10 个、LOC 2044、符号 266 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.logic；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/logic/UpgradeTree.java` | java | 395 | 40 | `UpgradeTree`(31)、`createNodes`(105)、`applyEffects`(359)、`stack`(186) | 0 | `src/main/java/dev/voidcore/logic/UpgradeTree.java:1` |
| `src/main/java/dev/voidcore/logic/Payments.java` | java | 356 | 35 | `Payments`(31)、`payFromMe`(94)、`planInventoryPayment`(304)、`pay`(50) | 0 | `src/main/java/dev/voidcore/logic/Payments.java:1` |
| `src/main/java/dev/voidcore/logic/CoreMath.java` | java | 324 | 45 | `CoreMath`(64)、`contactTarget`(237)、`riseStep`(275)、`aePerTick`(295) | 0 | `src/main/java/dev/voidcore/logic/CoreMath.java:1` |
| `src/main/java/dev/voidcore/logic/CostEntry.java` | java | 315 | 55 | `toEntry`(154)、`expand`(108)、`decode`(289)、`encode`(303) | 0 | `src/main/java/dev/voidcore/logic/CostEntry.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeLevelData.java` | java | 177 | 21 | `UpgradeLevelData`(26)、`fromRawMap`(79)、`migrateLegacy`(108)、`setLevel`(142) | 0 | `src/main/java/dev/voidcore/logic/UpgradeLevelData.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeCost.java` | java | 163 | 19 | `UpgradeCost`(36)、`expandOne`(121)、`items`(81)、`describe`(145) | 0 | `src/main/java/dev/voidcore/logic/UpgradeCost.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeLevels.java` | java | 158 | 26 | `UpgradeLevels`(25)、`load`(124)、`asMap`(76)、`save`(106) | 0 | `src/main/java/dev/voidcore/logic/UpgradeLevels.java:1` |
| `src/main/java/dev/voidcore/logic/Upgrade.java` | java | 66 | 10 | `nextCost`(60)、`nameKey`(44)、`Upgrade`(28)、`principleKey`(51) | 0 | `src/main/java/dev/voidcore/logic/Upgrade.java:1` |

**对外接口**

- 导出符号 211 个：`CoreLink`（`src/main/java/dev/voidcore/logic/CoreLink.java`:22）、`apply`（`src/main/java/dev/voidcore/logic/CoreLink.java`:27）、`codec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:25）、`composite`（`src/main/java/dev/voidcore/logic/CoreLink.java`:20）、`fieldOf`（`src/main/java/dev/voidcore/logic/CoreLink.java`:26）、`streamCodec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:19）、`streamCodec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:30）、`CoreMath`（`src/main/java/dev/voidcore/logic/CoreMath.java`:64）、`CoreMath`（`src/main/java/dev/voidcore/logic/CoreMath.java`:69）、`Result`（`src/main/java/dev/voidcore/logic/CoreMath.java`:113） 等 211 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 9 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/logic` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/logic`，主要语言 java；核心符号 `CoreMathTest`、`UpgradeLevelDataTest`、`ContactGrowth`、`ParamsStructureTest`、`LegacyMigration`；证据：`src/test/java/dev/voidcore/logic/CoreMathTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 5 个、LOC 1245、符号 340 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.logic

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/logic/CoreMathTest.java` | java | 657 | 175 | `CoreMathTest`(24)、`ContactGrowth`(169)、`KnownBoundaries`(575)、`OutputCurve`(400) | 0 | `src/test/java/dev/voidcore/logic/CoreMathTest.java:1` |
| `src/test/java/dev/voidcore/logic/UpgradeLevelDataTest.java` | java | 314 | 104 | `UpgradeLevelDataTest`(29)、`LegacyMigration`(145)、`RawMapSanitizing`(233)、`SetAndQuery`(81) | 0 | `src/test/java/dev/voidcore/logic/UpgradeLevelDataTest.java:1` |
| `src/test/java/dev/voidcore/logic/ParamsStructureTest.java` | java | 132 | 33 | `ParamsStructureTest`(33)、`criticalFieldsHaveNonZeroDefaults`(84)、`paramsAndMutableHaveSameFields`(45)、`deriveOnlyChangesWhatYouAsk`(107) | 0 | `src/test/java/dev/voidcore/logic/ParamsStructureTest.java:1` |
| `src/test/java/dev/voidcore/logic/CostEntryCodecTest.java` | java | 79 | 6 | `CostEntryCodecTest`(48)、`maxCountIsABoundedBudget`(74)、`maxCountMatchesDesignDocument`(62)、`assertEquals`(63) | 0 | `src/test/java/dev/voidcore/logic/CostEntryCodecTest.java:1` |
| `src/test/java/dev/voidcore/logic/PowerCoreInteractionTest.java` | java | 63 | 22 | `PowerCoreInteractionTest`(22)、`itemInHandFeedsAndNeverOpensGui`(38)、`handStateIsTheOnlyDiscriminator`(57)、`spectatorDoesNothing`(48) | 0 | `src/test/java/dev/voidcore/logic/PowerCoreInteractionTest.java:1` |

**对外接口**

- 导出符号 316 个：`Bandwidth`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:86）、`Clamp01`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:128）、`ContactClamping`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:341）、`ContactGrowth`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:169）、`CoreMathTest`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:24）、`Determinism`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:513）、`KnownBoundaries`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:575）、`OutputCurve`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:400）、`OutputUpgrade`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:467）、`assertEquals`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:102） 等 316 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/blockentity` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/blockentity`，主要语言 java；核心符号 `PowerCoreBlockEntity`、`FeEnergyHandler`、`FluidInputHandler`、`tickServer`、`tryUpgrade`；证据：`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 1783、符号 227 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.blockentity；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java` | java | 1430 | 182 | `PowerCoreBlockEntity`(67)、`tickServer`(314)、`tryUpgrade`(1242)、`extractFromAe`(656) | 0 | `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java:1` |
| `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java` | java | 158 | 17 | `FeEnergyHandler`(26)、`extractEnergy`(98)、`roundTripClamp`(144)、`getEnergyStored`(72) | 0 | `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java:1` |
| `src/main/java/dev/voidcore/blockentity/FluidInputHandler.java` | java | 155 | 21 | `FluidInputHandler`(43)、`fill`(99)、`consumeInternal`(145)、`isFluidValid`(85) | 0 | `src/main/java/dev/voidcore/blockentity/FluidInputHandler.java:1` |
| `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java` | java | 40 | 7 | `ChemicalInputPort`(19)、`MB_PER_ITEM`(21)、`UNITS_PER_ITEM`(22)、`amountUnits`(25) | 0 | `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1` |

**对外接口**

- 导出符号 196 个：`ChemicalInputPort`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:19）、`amountUnits`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:25）、`capacityUnits`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:28）、`consumeInternal`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:39）、`get`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:11）、`FeEnergyHandler`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:26）、`FeEnergyHandler`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:37）、`canExtract`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:15）、`canExtract`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:60）、`canReceive`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:13） 等 196 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 8 / 5 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/modifier` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/modifier`，主要语言 java；核心符号 `FactorMergerTest`、`CalculationContextGoldenTest`、`NodeEffectTest`、`Validation`、`Rules`；证据：`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 3 个、LOC 926、符号 272 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.modifier

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/modifier/FactorMergerTest.java` | java | 396 | 126 | `FactorMergerTest`(31)、`Rules`(75)、`Invalid`(152)、`DefInvariants`(334) | 0 | `src/test/java/dev/voidcore/modifier/FactorMergerTest.java:1` |
| `src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java` | java | 278 | 70 | `CalculationContextGoldenTest`(32)、`paramVariants`(46)、`aePerTickMatchesLegacy`(150)、`fromLegacyCarriesEveryFactor`(248) | 0 | `src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java:1` |
| `src/test/java/dev/voidcore/modifier/NodeEffectTest.java` | java | 252 | 76 | `NodeEffectTest`(22)、`Validation`(34)、`Expansion`(117)、`MultipleEffects`(177) | 0 | `src/test/java/dev/voidcore/modifier/NodeEffectTest.java:1` |

**对外接口**

- 导出符号 267 个：`CalculationContextGoldenTest`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:32）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:49）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:51）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:53）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:55）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:57）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:60）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:62）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:65）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:67） 等 267 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/modifier` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/modifier`，主要语言 java；核心符号 `FactorRegistry`、`FactorMerger`、`NodeEffect`、`MergeRule`、`merge`；证据：`src/main/java/dev/voidcore/modifier/CalculationContext.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 8 个、LOC 1194、符号 176 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.modifier；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/modifier/FactorRegistry.java` | java | 243 | 61 | `FactorRegistry`(43)、`byStage`(228)、`all`(223)、`count`(235) | 0 | `src/main/java/dev/voidcore/modifier/FactorRegistry.java:1` |
| `src/main/java/dev/voidcore/modifier/FactorMerger.java` | java | 204 | 24 | `FactorMerger`(42)、`merge`(110)、`groupByStage`(194)、`get`(71) | 0 | `src/main/java/dev/voidcore/modifier/FactorMerger.java:1` |
| `src/main/java/dev/voidcore/modifier/NodeEffect.java` | java | 181 | 19 | `NodeEffect`(39)、`validate`(103)、`Issue`(61)、`def`(165) | 0 | `src/main/java/dev/voidcore/modifier/NodeEffect.java:1` |
| `src/main/java/dev/voidcore/modifier/CalculationContext.java` | java | 167 | 15 | `withTraces`(158)、`bandwidth`(106)、`contactMax`(86)、`outputMaxAe`(96) | 0 | `src/main/java/dev/voidcore/modifier/CalculationContext.java:1` |
| `src/main/java/dev/voidcore/modifier/FactorDef.java` | java | 129 | 18 | `clamp`(103)、`FactorType`(59)、`toString`(125)、`allows`(98) | 0 | `src/main/java/dev/voidcore/modifier/FactorDef.java:1` |
| `src/main/java/dev/voidcore/modifier/MergeRule.java` | java | 120 | 20 | `MergeRule`(30)、`fromId`(90)、`MULTIPLY`(41)、`ADD`(33) | 0 | `src/main/java/dev/voidcore/modifier/MergeRule.java:1` |
| `src/main/java/dev/voidcore/modifier/FactorContribution.java` | java | 79 | 8 | `describe`(76)、`FactorContribution`(23)、`base`(12)、`effective`(66) | 0 | `src/main/java/dev/voidcore/modifier/FactorContribution.java:1` |
| `src/main/java/dev/voidcore/modifier/Stage.java` | java | 71 | 11 | `Stage`(19)、`fromId`(60)、`Stage`(44)、`displayName`(55) | 0 | `src/main/java/dev/voidcore/modifier/Stage.java:1` |

**对外接口**

- 导出符号 153 个：`CalculationContext`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:32）、`bandwidth`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:106）、`contactMax`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:120）、`contactMax`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:24）、`contactMax`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:28）、`contactMax`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:86）、`fromLegacy`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:125）、`max`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:104）、`min`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:80）、`outputMaxAe`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:96） 等 153 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net`、`src/test/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 3 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/net` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/net`，主要语言 java；核心符号 `UpgradeBuyRequestHandler`、`UpgradeTreeSyncSender`、`NodeEffectWire`、`decode`、`encode`；证据：`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 6 个、LOC 1115、符号 180 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.net；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncPayload.java` | java | 268 | 49 | `decode`(91)、`encode`(134)、`decode`(203)、`encode`(222) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncPayload.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler.java` | java | 253 | 40 | `UpgradeBuyRequestHandler`(57)、`resolveCore`(213)、`handle`(113)、`registerPayloads`(87) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java` | java | 225 | 38 | `UpgradeTreeSyncSender`(94)、`buildCurrentPayload`(208)、`broadcastAfterPublish`(162)、`registerPayloads`(116) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestPayload.java` | java | 213 | 20 | `Result`(176)、`describe`(161)、`UpgradeBuyRequestPayload`(136)、`exampleIds`(205) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestPayload.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java` | java | 79 | 15 | `NodeEffectWire`(30)、`readList`(68)、`write`(39)、`writeList`(59) | 0 | `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncHandler.java` | java | 77 | 18 | `UpgradeTreeSyncHandler`(39)、`handle`(56)、`UpgradeTreeSyncHandler`(41)、`available`(49) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncHandler.java:1` |

**对外接口**

- 导出符号 151 个：`NodeEffectWire`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:30）、`NodeEffectWire`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:32）、`add`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:75）、`asFriendly`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:23）、`read`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:51）、`readList`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:68）、`write`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:39）、`write`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:63）、`writeBoolean`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:43）、`writeDouble`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:47） 等 151 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 1 / 7 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/menu` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/menu`，主要语言 java；核心符号 `PowerCoreMenu`、`UpgradeTreeMenu`、`CoreData`、`clickMenuButton`、`quickMoveStack`；证据：`src/main/java/dev/voidcore/menu/PowerCoreMenu.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 1010、符号 139 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.menu；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/menu/PowerCoreMenu.java` | java | 548 | 81 | `PowerCoreMenu`(44)、`CoreData`(491)、`clickMenuButton`(362)、`quickMoveStack`(452) | 0 | `src/main/java/dev/voidcore/menu/PowerCoreMenu.java:1` |
| `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java` | java | 462 | 58 | `UpgradeTreeMenu`(81)、`stillValid`(434)、`readSide`(199)、`get`(381) | 0 | `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java:1` |

**对外接口**

- 导出符号 83 个：`CoreData`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:491）、`CoreData`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:495）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:157）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:188）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:198）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:213）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:227）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:44）、`addDataSlot`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:284）、`addSlot`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:241） 等 83 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 5 / 5 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore`，主要语言 java；核心符号 `VoidCoreConfig`、`Params`、`VoidCore`、`VoidCore`、`Mutable`；证据：`src/main/java/dev/voidcore/VoidCore.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 569、符号 113 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/VoidCoreConfig.java` | java | 433 | 85 | `VoidCoreConfig`(33)、`Params`(205)、`Mutable`(319)、`from`(352) | 0 | `src/main/java/dev/voidcore/VoidCoreConfig.java:1` |
| `src/main/java/dev/voidcore/VoidCore.java` | java | 136 | 28 | `VoidCore`(36)、`VoidCore`(49)、`addListener`(94)、`addListener`(84) | 0 | `src/main/java/dev/voidcore/VoidCore.java:1` |

**对外接口**

- 导出符号 90 个：`VoidCore`（`src/main/java/dev/voidcore/VoidCore.java`:36）、`VoidCore`（`src/main/java/dev/voidcore/VoidCore.java`:49）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:121）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:122）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:127）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:60）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:64）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:70）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:74）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:84） 等 90 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/logic`、`src/test/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 14 / 4 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade/client` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/client`，主要语言 java；核心符号 `ClientTreeStateTest`、`VersionRule`、`ChangeNotification`、`node`、`Reset`；证据：`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 302、符号 112 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.client

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java` | java | 302 | 112 | `ClientTreeStateTest`(23)、`VersionRule`(58)、`ChangeNotification`(227)、`Reset`(158) | 0 | `src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java:1` |

**对外接口**

- 导出符号 112 个：`ChangeNotification`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:227）、`ClientTreeStateTest`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:23）、`Consistency`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:276）、`Immutability`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:198）、`Initial`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:42）、`Reset`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:158）、`Unavailable`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:121）、`VersionRule`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:58）、`accept`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:106）、`accept`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:107） 等 112 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/registry` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/registry`，主要语言 java；核心符号 `ModCapabilities`、`register`、`ModItems`、`ModMenus`、`ModBlocks`；证据：`src/main/java/dev/voidcore/registry/ModBlockEntities.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 7 个、LOC 381、符号 93 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.registry；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/registry/ModCapabilities.java` | java | 101 | 16 | `ModCapabilities`(24)、`register`(29)、`ModCapabilities`(26)、`get`(35) | 0 | `src/main/java/dev/voidcore/registry/ModCapabilities.java:1` |
| `src/main/java/dev/voidcore/registry/ModItems.java` | java | 93 | 18 | `ModItems`(31)、`ModItems`(33)、`POWER_CORE`(72)、`REGISTER`(65) | 0 | `src/main/java/dev/voidcore/registry/ModItems.java:1` |
| `src/main/java/dev/voidcore/registry/ModMenus.java` | java | 57 | 14 | `ModMenus`(13)、`createUpgradeTreeType`(53)、`ModMenus`(15)、`POWER_CORE`(26) | 0 | `src/main/java/dev/voidcore/registry/ModMenus.java:1` |
| `src/main/java/dev/voidcore/registry/ModBlocks.java` | java | 44 | 14 | `ModBlocks`(15)、`ModBlocks`(17)、`POWER_CORE`(39)、`REGISTER`(20) | 0 | `src/main/java/dev/voidcore/registry/ModBlocks.java:1` |
| `src/main/java/dev/voidcore/registry/ModCreativeTabs.java` | java | 32 | 13 | `ModCreativeTabs`(12)、`displayItems`(25)、`ModCreativeTabs`(14)、`MAIN`(21) | 0 | `src/main/java/dev/voidcore/registry/ModCreativeTabs.java:1` |
| `src/main/java/dev/voidcore/registry/ModDataComponents.java` | java | 31 | 10 | `ModDataComponents`(11)、`ModDataComponents`(13)、`CORE_LINK`(26)、`REGISTER`(16) | 0 | `src/main/java/dev/voidcore/registry/ModDataComponents.java:1` |
| `src/main/java/dev/voidcore/registry/ModBlockEntities.java` | java | 23 | 8 | `ModBlockEntities`(11)、`ModBlockEntities`(13)、`POWER_CORE`(19)、`REGISTER`(16) | 0 | `src/main/java/dev/voidcore/registry/ModBlockEntities.java:1` |

**对外接口**

- 导出符号 76 个：`ModBlockEntities`（`src/main/java/dev/voidcore/registry/ModBlockEntities.java`:11）、`ModBlockEntities`（`src/main/java/dev/voidcore/registry/ModBlockEntities.java`:13）、`build`（`src/main/java/dev/voidcore/registry/ModBlockEntities.java`:22）、`create`（`src/main/java/dev/voidcore/registry/ModBlockEntities.java`:17）、`of`（`src/main/java/dev/voidcore/registry/ModBlockEntities.java`:21）、`register`（`src/main/java/dev/voidcore/registry/ModBlockEntities.java`:20）、`ModBlocks`（`src/main/java/dev/voidcore/registry/ModBlocks.java`:15）、`ModBlocks`（`src/main/java/dev/voidcore/registry/ModBlocks.java`:17）、`TODO`（`src/main/java/dev/voidcore/registry/ModBlocks.java`:36）、`create`（`src/main/java/dev/voidcore/registry/ModBlocks.java`:21） 等 76 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/item`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/parts` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 5 / 8 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/client` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/client`，主要语言 java；核心符号 `ClientTreeState`、`ClientUpgradeTreeSnapshot`、`ClientTreeLifecycle`、`accept`、`markUnavailable`；证据：`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 3 个、LOC 493、符号 59 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.client；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java` | java | 265 | 31 | `ClientTreeState`(55)、`accept`(154)、`markUnavailable`(188)、`Status`(58) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java:1` |
| `src/main/java/dev/voidcore/upgrade/client/ClientUpgradeTreeSnapshot.java` | java | 169 | 19 | `ClientUpgradeTreeSnapshot`(42)、`ClientUpgradeTreeSnapshot`(102)、`of`(81)、`getNode`(136) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientUpgradeTreeSnapshot.java:1` |
| `src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java` | java | 59 | 9 | `ClientTreeLifecycle`(27)、`onLoggingIn`(53)、`onLoggingOut`(40)、`ClientTreeLifecycle`(29) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java:1` |

**对外接口**

- 导出符号 54 个：`ClientTreeLifecycle`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:27）、`ClientTreeLifecycle`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:29）、`debug`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:42）、`onLoggingIn`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:53）、`onLoggingOut`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:40）、`reset`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:20）、`reset`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:41）、`reset`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java`:56）、`ClientTreeState`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java`:55）、`ClientTreeState`（`src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java`:92） 等 54 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 2 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade/net` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/net`，主要语言 java；核心符号 `UpgradeBuyRequestChannelTest`、`UpgradeTreeSyncSizeBudgetTest`、`idempotencyGateIsDistinguishable`、`nodeBytes`、`realistic`；证据：`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 384、符号 78 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.net

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java` | java | 211 | 35 | `UpgradeBuyRequestChannelTest`(36)、`idempotencyGateIsDistinguishable`(150)、`handlerIsRegisteredOnModBus`(73)、`protocolVersionBumpedForNewField`(131) | 0 | `src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSizeBudgetTest.java` | java | 173 | 43 | `UpgradeTreeSyncSizeBudgetTest`(27)、`nodeBytes`(45)、`realistic`(92)、`worstCaseAtMaxNodes`(130) | 0 | `src/test/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSizeBudgetTest.java:1` |

**对外接口**

- 导出符号 75 个：`UpgradeBuyRequestChannelTest`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:36）、`addListener`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:26）、`append`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:64）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:103）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:105）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:122）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:174）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:85）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:87）、`assertTrue`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:134） 等 75 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/parts` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/parts`，主要语言 java；核心符号 `VoidTerminalPart`、`openUpgradeMenu`、`onUseWithoutItem`、`isCoreOnline`、`buildMenuData`；证据：`src/main/java/dev/voidcore/parts/VoidTerminalPart.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 385、符号 65 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.parts；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/parts/VoidTerminalPart.java` | java | 385 | 65 | `VoidTerminalPart`(42)、`openUpgradeMenu`(143)、`onUseWithoutItem`(102)、`buildMenuData`(196) | 0 | `src/main/java/dev/voidcore/parts/VoidTerminalPart.java:1` |

**对外接口**

- 导出符号 59 个：`VoidTerminalPart`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:42）、`VoidTerminalPart`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:63）、`all`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:188）、`all`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:192）、`buildMenuData`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:165）、`buildMenuData`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:196）、`displayClientMessage`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:109）、`displayClientMessage`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:116）、`findCore`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:135）、`findCore`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:141） 等 59 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/item`、`src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 2 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/compat/mekanism` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/compat/mekanism`，主要语言 java；核心符号 `MekanismChemicalHandler`、`MekanismCapabilityRegistrar`、`MekanismCompat`、`register`、`insertChemical`；证据：`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 3 个、LOC 350、符号 48 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.compat.mekanism；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHandler.java` | java | 210 | 32 | `MekanismChemicalHandler`(48)、`insertChemical`(179)、`setChemicalInTank`(116)、`consumeInternal`(80) | 0 | `src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHandler.java:1` |
| `src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java` | java | 72 | 8 | `MekanismCompat`(32)、`registerChemical`(61)、`isAvailable`(46)、`MekanismCompat`(37) | 0 | `src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java:1` |
| `src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java` | java | 68 | 8 | `MekanismCapabilityRegistrar`(24)、`register`(29)、`handlerOf`(59)、`MekanismCapabilityRegistrar`(26) | 0 | `src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java:1` |

**对外接口**

- 导出符号 44 个：`MekanismCapabilityRegistrar`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:24）、`MekanismCapabilityRegistrar`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:26）、`block`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:36）、`handlerOf`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:59）、`register`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:29）、`registerBlockEntity`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:35）、`setChemicalHandler`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:65）、`setChemicalPort`（`src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRegistrar.java`:48）、`Deprecated`（`src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHandler.java`:153）、`MekanismChemicalHandler`（`src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHandler.java`:48） 等 44 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 2 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/event` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/event`，主要语言 java；核心符号 `GenesisHandler`、`onLeftClickBlock`、`Materials`、`create`、`collectDrops`；证据：`src/main/java/dev/voidcore/event/GenesisHandler.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 245、符号 47 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.event；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/event/GenesisHandler.java` | java | 245 | 47 | `GenesisHandler`(60)、`onLeftClickBlock`(118)、`Materials`(83)、`create`(86) | 0 | `src/main/java/dev/voidcore/event/GenesisHandler.java:1` |

**对外接口**

- 导出符号 42 个：`AABB`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:207）、`GenesisHandler`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:60）、`GenesisHandler`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:73）、`Materials`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:83）、`add`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:159）、`add`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:96）、`addFreshEntity`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:186）、`below`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:208）、`below`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:44）、`below`（`src/main/java/dev/voidcore/event/GenesisHandler.java`:51） 等 42 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/parts` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/parts`，主要语言 java；核心符号 `VoidTerminalPartResourcesTest`、`blockTexturesAreReferenced`、`guiSeamMethodsExist`、`partModelLiteralsResolveToJson`、`partModelTexturesExist`；证据：`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 214、符号 41 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.parts

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java` | java | 214 | 41 | `VoidTerminalPartResourcesTest`(49)、`blockTexturesAreReferenced`(107)、`guiSeamMethodsExist`(194)、`partModelLiteralsResolveToJson`(61) | 0 | `src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java:1` |

**对外接口**

- 导出符号 37 个：`VoidTerminalPartResourcesTest`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:49）、`add`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:68）、`add`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:94）、`assertEquals`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:184）、`assertEquals`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:71）、`assertLangHasBoth`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:157）、`assertLangHasBoth`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:163）、`assertTrue`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:100）、`assertTrue`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:146）、`assertTrue`（`src/test/java/dev/voidcore/parts/VoidTerminalPartResourcesTest.java`:167） 等 37 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/server` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/server`，主要语言 java；核心符号 `ServerUpgradeAccess`、`all`、`buildCosts`、`byId`、`describe`；证据：`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 225、符号 27 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.server；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java` | java | 225 | 27 | `ServerUpgradeAccess`(40)、`all`(67)、`buildCosts`(185)、`byId`(110) | 0 | `src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java:1` |

**对外接口**

- 导出符号 23 个：`Cached`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:98）、`ServerUpgradeAccess`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:40）、`ServerUpgradeAccess`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:42）、`add`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:193）、`add`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:90）、`all`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:67）、`buildCosts`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:185）、`byId`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:110）、`byId`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:20）、`current`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:38） 等 23 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 3 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/block` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/block`，主要语言 java；核心符号 `PowerCoreBlock`、`openStatus`、`VoidCoreBlock`、`getBlockEntity`、`codec`；证据：`src/main/java/dev/voidcore/block/PowerCoreBlock.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 197、符号 27 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.block；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/block/PowerCoreBlock.java` | java | 172 | 23 | `PowerCoreBlock`(55)、`openStatus`(152)、`getBlockEntity`(99)、`PowerCoreBlock`(59) | 0 | `src/main/java/dev/voidcore/block/PowerCoreBlock.java:1` |
| `src/main/java/dev/voidcore/block/VoidCoreBlock.java` | java | 25 | 4 | `VoidCoreBlock`(13)、`VoidCoreBlock`(17)、`codec`(22)、`CODEC`(15) | 0 | `src/main/java/dev/voidcore/block/VoidCoreBlock.java:1` |

**对外接口**

- 导出符号 24 个：`PowerCoreBlock`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:55）、`PowerCoreBlock`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:59）、`PowerCoreMenu`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:147）、`codec`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:70）、`create`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:32）、`decide`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:47）、`getBlockEntity`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:99）、`getItemFromBlockEntity`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:27）、`getOrientationStrategy`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:35）、`getRenderShape`（`src/main/java/dev/voidcore/block/PowerCoreBlock.java`:76） 等 24 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 1 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/data/voidcore/voidcore/upgrade_node` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/voidcore/voidcore/upgrade_node`，主要语言 json；证据：`src/main/resources/data/voidcore/voidcore/upgrade_node/ae_extract.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 9 个、LOC 202、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/bandwidth.json` | json | 26 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/bandwidth.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/era2_entry.json` | json | 26 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/era2_entry.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/output.json` | json | 26 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/output.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/contact.json` | json | 24 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/contact.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/ae_extract.json` | json | 21 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/ae_extract.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/chemical_input.json` | json | 21 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/chemical_input.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/fluid_input.json` | json | 21 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/fluid_input.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/nuclear_input.json` | json | 21 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/nuclear_input.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/assets/voidcore/lang` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/lang`，主要语言 json；证据：`src/main/resources/assets/voidcore/lang/en_us.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 200、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/lang/en_us.json` | json | 100 | 0 | — | 0 | `src/main/resources/assets/voidcore/lang/en_us.json:1` |
| `src/main/resources/assets/voidcore/lang/zh_cn.json` | json | 100 | 0 | — | 0 | `src/main/resources/assets/voidcore/lang/zh_cn.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/item` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/item`，主要语言 java；核心符号 `VoidTerminalPartItem`、`VoidCompatCardItem`、`partClass`、`VoidCompatCardItem`、`add`；证据：`src/main/java/dev/voidcore/item/VoidCompatCardItem.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 93、符号 15 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.item；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/item/VoidTerminalPartItem.java` | java | 64 | 9 | `VoidTerminalPartItem`(33)、`VoidTerminalPartItem`(39)、`partClass`(57)、`Properties`(36) | 0 | `src/main/java/dev/voidcore/item/VoidTerminalPartItem.java:1` |
| `src/main/java/dev/voidcore/item/VoidCompatCardItem.java` | java | 29 | 6 | `VoidCompatCardItem`(16)、`VoidCompatCardItem`(18)、`add`(26)、`appendHoverText`(23) | 0 | `src/main/java/dev/voidcore/item/VoidCompatCardItem.java:1` |

**对外接口**

- 导出符号 15 个：`VoidCompatCardItem`（`src/main/java/dev/voidcore/item/VoidCompatCardItem.java`:16）、`VoidCompatCardItem`（`src/main/java/dev/voidcore/item/VoidCompatCardItem.java`:18）、`add`（`src/main/java/dev/voidcore/item/VoidCompatCardItem.java`:26）、`appendHoverText`（`src/main/java/dev/voidcore/item/VoidCompatCardItem.java`:23）、`appendHoverText`（`src/main/java/dev/voidcore/item/VoidCompatCardItem.java`:25）、`withStyle`（`src/main/java/dev/voidcore/item/VoidCompatCardItem.java`:27）、`Properties`（`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`:36）、`VoidTerminalPartItem`（`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`:33）、`VoidTerminalPartItem`（`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`:39）、`appendHoverText`（`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`:51） 等 15 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/parts` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 1 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `tools/data` — asset 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `tools/data`，主要语言 text；证据：`tools/data/energy_summary.csv:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 101、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `tools/data/energy_summary.csv` | text | 85 | 0 | — | 0 | `tools/data/energy_summary.csv:1` |
| `tools/data/stage_c_balance.csv` | text | 16 | 0 | — | 0 | `tools/data/stage_c_balance.csv:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/data/voidcore/recipe` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/voidcore/recipe`，主要语言 json；证据：`src/main/resources/data/voidcore/recipe/power_core.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 57、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/data/voidcore/recipe/power_core.json` | json | 33 | 0 | — | 0 | `src/main/resources/data/voidcore/recipe/power_core.json:1` |
| `src/main/resources/data/voidcore/recipe/void_compat_card.json` | json | 24 | 0 | — | 0 | `src/main/resources/data/voidcore/recipe/void_compat_card.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/META-INF` — asset 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/META-INF`，主要语言 text；证据：`src/main/resources/META-INF/neoforge.mods.toml:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 53、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/META-INF/neoforge.mods.toml` | text | 53 | 0 | — | 0 | `src/main/resources/META-INF/neoforge.mods.toml:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `.run` — asset 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `.run`，主要语言 text；证据：`.run/runClient.run.xml:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 50、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `.run/runClient.run.xml` | text | 25 | 0 | — | 0 | `.run/runClient.run.xml:1` |
| `.run/runServer.run.xml` | text | 25 | 0 | — | 0 | `.run/runServer.run.xml:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/data/voidcore/loot_table/blocks` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/voidcore/loot_table/blocks`，主要语言 json；证据：`src/main/resources/data/voidcore/loot_table/blocks/power_core.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 40、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/data/voidcore/loot_table/blocks/power_core.json` | json | 20 | 0 | — | 0 | `src/main/resources/data/voidcore/loot_table/blocks/power_core.json:1` |
| `src/main/resources/data/voidcore/loot_table/blocks/void_core.json` | json | 20 | 0 | — | 0 | `src/main/resources/data/voidcore/loot_table/blocks/void_core.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/assets/voidcore/models/item` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/models/item`，主要语言 json；证据：`src/main/resources/assets/voidcore/models/item/power_core.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 21、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/models/item/void_terminal.json` | json | 9 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/item/void_terminal.json:1` |
| `src/main/resources/assets/voidcore/models/item/void_compat_card.json` | json | 6 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/item/void_compat_card.json:1` |
| `src/main/resources/assets/voidcore/models/item/power_core.json` | json | 3 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/item/power_core.json:1` |
| `src/main/resources/assets/voidcore/models/item/void_core.json` | json | 3 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/item/void_core.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/assets/voidcore/models/part` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/models/part`，主要语言 json；证据：`src/main/resources/assets/voidcore/models/part/void_terminal_off.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 16、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/models/part/void_terminal_off.json` | json | 8 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/part/void_terminal_off.json:1` |
| `src/main/resources/assets/voidcore/models/part/void_terminal_on.json` | json | 8 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/part/void_terminal_on.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/assets/voidcore/blockstates` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/blockstates`，主要语言 json；证据：`src/main/resources/assets/voidcore/blockstates/power_core.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 14、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/blockstates/power_core.json` | json | 7 | 0 | — | 0 | `src/main/resources/assets/voidcore/blockstates/power_core.json:1` |
| `src/main/resources/assets/voidcore/blockstates/void_core.json` | json | 7 | 0 | — | 0 | `src/main/resources/assets/voidcore/blockstates/void_core.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/assets/voidcore/models/block` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/models/block`，主要语言 json；证据：`src/main/resources/assets/voidcore/models/block/power_core.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 14、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/models/block/power_core.json` | json | 8 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/block/power_core.json:1` |
| `src/main/resources/assets/voidcore/models/block/void_core.json` | json | 6 | 0 | — | 0 | `src/main/resources/assets/voidcore/models/block/void_core.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `gradle/wrapper` — asset 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `gradle/wrapper`，主要语言 text；证据：`gradle/wrapper/gradle-wrapper.properties:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 7、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `gradle/wrapper/gradle-wrapper.properties` | text | 7 | 0 | — | 0 | `gradle/wrapper/gradle-wrapper.properties:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources` — asset 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources`，主要语言 text；证据：`src/main/resources/pack.mcmeta:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 7、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/pack.mcmeta` | text | 7 | 0 | — | 0 | `src/main/resources/pack.mcmeta:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/data/minecraft/tags/block/mineable` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/minecraft/tags/block/mineable`，主要语言 json；证据：`src/main/resources/data/minecraft/tags/block/mineable/pickaxe.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 7、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/data/minecraft/tags/block/mineable/pickaxe.json` | json | 7 | 0 | — | 0 | `src/main/resources/data/minecraft/tags/block/mineable/pickaxe.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/resources/data/voidcore/tags/item` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/voidcore/tags/item`，主要语言 json；证据：`src/main/resources/data/voidcore/tags/item/rich_fuel.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 4、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/data/voidcore/tags/item/rich_fuel.json` | json | 4 | 0 | — | 0 | `src/main/resources/data/voidcore/tags/item/rich_fuel.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

## 4. 未归属文件清单

全部 194 个文件都归属到已知模块，没有未归属文件。
