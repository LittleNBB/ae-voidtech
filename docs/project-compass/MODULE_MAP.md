# MODULE_MAP · void-core 模块地图

> **生成时间**：2026-11-29T15:32:44.859Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 42 / 文件 357 / 符号 5832 / 路由 0；流程 14 条；扫描告警 2 条。

> 模块 = IR 中的目录单元（`Module.id` 为相对目录，根目录记为 `.`）。职责由符号命名、文档与依赖关系**归纳**，非人工声明。

## 1. 模块依赖总览

```mermaid
flowchart TD
  %% 模块依赖图：节点 42 个 / 边 68 条，本次绘制 40 个节点
  subgraph sg_source["源码 source"]
    direction TB
    n3["src/main/java/dev/voidcore · 569 行 · 2 文件 · 113 符号"]
    n4["src/main/java/dev/voidcore/block · 197 行 · 2 文件 · 27 符号"]
    n5["src/main/java/dev/voidcore/blockentity · 1914 行 · 4 文件 · 242 符号"]
    n6["src/main/java/dev/voidcore/client · 2361 行 · 4 文件 · 421 符号"]
    n7["src/main/java/dev/voidcore/compat/mekanism · 350 行 · 3 文件 · 48 …"]
    n8["src/main/java/dev/voidcore/event · 245 行 · 1 文件 · 47 符号"]
    n9["src/main/java/dev/voidcore/item · 93 行 · 2 文件 · 15 符号"]
    n10["src/main/java/dev/voidcore/logic · 1750 行 · 10 文件 · 235 符号"]
    n11["src/main/java/dev/voidcore/menu · 1187 行 · 3 文件 · 158 符号"]
    n12["src/main/java/dev/voidcore/modifier · 1940 行 · 9 文件 · 285 符号"]
    n13["src/main/java/dev/voidcore/parts · 391 行 · 1 文件 · 65 符号"]
    n14["src/main/java/dev/voidcore/registry · 381 行 · 7 文件 · 93 符号"]
    n15["src/main/java/dev/voidcore/upgrade · 4204 行 · 11 文件 · 702 符号"]
    n16["src/main/java/dev/voidcore/upgrade/client · 493 行 · 3 文件 · 59 符号"]
    n17["src/main/java/dev/voidcore/upgrade/layout · 550 行 · 1 文件 · 97 符号"]
    n18["src/main/java/dev/voidcore/upgrade/net · 1222 行 · 6 文件 · 185 符号"]
    n19["src/main/java/dev/voidcore/upgrade/server · 240 行 · 1 文件 · 29 符号"]
  end
  subgraph sg_test["测试 test"]
    direction TB
    n32["src/test/java/dev/voidcore/logic · 1419 行 · 5 文件 · 384 符号"]
    n33["src/test/java/dev/voidcore/menu · 198 行 · 1 文件 · 36 符号"]
    n34["src/test/java/dev/voidcore/modifier · 3465 行 · 9 文件 · 934 符号"]
    n35["src/test/java/dev/voidcore/parts · 214 行 · 1 文件 · 41 符号"]
    n36["src/test/java/dev/voidcore/upgrade · 2821 行 · 9 文件 · 929 符号"]
    n37["src/test/java/dev/voidcore/upgrade/client · 302 行 · 1 文件 · 112 …"]
    n38["src/test/java/dev/voidcore/upgrade/layout · 633 行 · 2 文件 · 159 …"]
    n39["src/test/java/dev/voidcore/upgrade/net · 507 行 · 2 文件 · 98 符号"]
  end
  subgraph sg_config["配置 config"]
    direction TB
    n22["src/main/resources/assets/voidcore/blockstates · 14 行 · 2 文件"]
    n23["src/main/resources/assets/voidcore/lang · 460 行 · 2 文件"]
    n24["src/main/resources/assets/voidcore/models/block · 14 行 · 2 文件"]
    n25["src/main/resources/assets/voidcore/models/item · 21 行 · 4 文件"]
    n26["src/main/resources/assets/voidcore/models/part · 16 行 · 2 文件"]
    n27["src/main/resources/data/minecraft/tags/block/mineable · 7 行 · 1…"]
    n28["src/main/resources/data/voidcore/loot_table/blocks · 40 行 · 2 文件"]
    n29["src/main/resources/data/voidcore/recipe · 57 行 · 2 文件"]
    n30["src/main/resources/data/voidcore/tags/item · 4 行 · 1 文件"]
    n31["src/main/resources/data/voidcore/voidcore/upgrade_node · 4472 行…"]
  end
  subgraph sg_docs["文档 docs"]
    direction TB
    n0["void-core · 22507 行 · 72 文件 · 35 符号"]
  end
  subgraph sg_asset["资源 asset"]
    direction TB
    n1[".run · 50 行 · 2 文件"]
    n2["gradle/wrapper · 7 行 · 1 文件"]
    n20["src/main/resources · 7 行 · 1 文件"]
    n21["src/main/resources/META-INF · 53 行 · 1 文件"]
  end
  n3 -->|1| n5
  n3 -->|7| n14
  n3 -->|2| n15
  n3 -->|1| n18
  n4 -->|1| n5
  n4 -->|1| n10
  n4 -->|1| n11
  n5 -->|3| n3
  n5 -->|6| n10
  n5 -->|2| n14
  n5 -->|5| n15
  n5 -->|1| n19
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
  n10 -->|2| n3
  n10 -->|1| n5
  n10 -->|1| n12
  n11 -->|1| n3
  n11 -->|2| n5
  n11 -->|1| n10
  n11 -->|3| n14
  n11 -->|1| n19
  n12 -->|2| n3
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
  n18 -->|3| n3
  n18 -->|1| n5
  n18 -->|2| n11
  n18 -->|1| n12
  n18 -->|7| n15
  n18 -->|2| n16
  n18 -->|1| n19
  n19 -->|1| n3
  n19 -->|2| n10
  n19 -->|3| n15
  n32 -.->|2| n3
  n32 -.->|1| n12
  n34 -.->|2| n3
  n34 -.->|3| n10
  n34 -.->|4| n15
  n36 -.->|1| n10
  n36 -.->|7| n12
  n37 -.->|1| n15
  n39 -.->|1| n15
  %% 图例：实线为同层依赖，虚线为跨层依赖，共 9 条跨层依赖
  %% （已省略 2 个节点）按 fanIn+fanOut 排序仅保留连接度最高的 40 个节点，被省略节点相关的边未绘制
```

> 按模块 kind 分层绘制；模块 42 个、依赖边 68 条（图数据缺失时用 `Module.dependsOn` 合成）。

## 2. 模块清单

| 模块 | 语言 | 文件数 | LOC | 符号数 | 依赖数 | 环 | 风险 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `.` | text、markdown、json、python | 72 | 22507 | 35 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `.run` | text | 2 | 50 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `gradle/wrapper` | text | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore` | java | 2 | 569 | 113 | 4 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/block` | java | 2 | 197 | 27 | 3 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/blockentity` | java | 4 | 1914 | 242 | 5 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/client` | java | 4 | 2361 | 421 | 7 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/compat/mekanism` | java | 3 | 350 | 48 | 2 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/event` | java | 1 | 245 | 47 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/item` | java | 2 | 93 | 15 | 1 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/logic` | java | 10 | 1750 | 235 | 3 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/menu` | java | 3 | 1187 | 158 | 5 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/modifier` | java | 9 | 1940 | 285 | 1 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/parts` | java | 1 | 391 | 65 | 3 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/registry` | java | 7 | 381 | 93 | 8 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade` | java | 11 | 4204 | 702 | 3 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/client` | java | 3 | 493 | 59 | 2 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/layout` | java | 1 | 550 | 97 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/net` | java | 6 | 1222 | 185 | 7 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/server` | java | 1 | 240 | 29 | 3 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources` | text | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/META-INF` | text | 1 | 53 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/blockstates` | json | 2 | 14 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/lang` | json | 2 | 460 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/block` | json | 2 | 14 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/item` | json | 4 | 21 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/part` | json | 2 | 16 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/minecraft/tags/block/mineable` | json | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/loot_table/blocks` | json | 2 | 40 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/recipe` | json | 2 | 57 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/tags/item` | json | 1 | 4 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/voidcore/upgrade_node` | json | 142 | 4472 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/logic` | java | 5 | 1419 | 384 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/menu` | java | 1 | 198 | 36 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/modifier` | java | 9 | 3465 | 934 | 3 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/parts` | java | 1 | 214 | 41 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade` | java | 9 | 2821 | 929 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/client` | java | 1 | 302 | 112 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/layout` | java | 2 | 633 | 159 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/net` | java | 2 | 507 | 98 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `tools` | java、python、text | 18 | 5619 | 283 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `tools/data` | text | 2 | 101 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |

## 3. 模块详情

### `.` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `.`，主要语言 text、markdown、json、python；核心符号 `cost`、`load`、`add`、`parents_of`、`layout`；证据：`.gitignore:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 72 个、LOC 22507、符号 35 个、入口文件 2 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `PLAN_V2.md` | markdown | 1202 | 0 | — | 0 | `PLAN_V2.md:1` |
| `PLAN.md` | markdown | 1046 | 0 | — | 0 | `PLAN.md:1` |
| `规划.txt` | text | 850 | 0 | — | 0 | `规划.txt:1` |
| `MODIFIER_ARCHITECTURE.md` | markdown | 817 | 0 | — | 0 | `MODIFIER_ARCHITECTURE.md:1` |
| `ARCH_RESEARCH.md` | markdown | 769 | 0 | — | 0 | `ARCH_RESEARCH.md:1` |
| `ARCH_DECISIONS.md` | markdown | 759 | 0 | — | 0 | `ARCH_DECISIONS.md:1` |
| `COST_DATAFORM_RESEARCH.md` | markdown | 711 | 0 | — | 0 | `COST_DATAFORM_RESEARCH.md:1` |
| `UPGRADE_TREE_GRAPH_DESIGN.md` | markdown | 701 | 0 | — | 0 | `UPGRADE_TREE_GRAPH_DESIGN.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/modifier` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/modifier`，主要语言 java；核心符号 `NewFormulaGoldenTest`、`Phase0RegressionTest`、`FactorMergerTest`、`FactorRegistrySpecTest`、`ModifierCollectorTest`；证据：`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 9 个、LOC 3465、符号 934 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.modifier

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/modifier/NewFormulaGoldenTest.java` | java | 637 | 190 | `NewFormulaGoldenTest`(64)、`Properties`(432)、`Matrix2UpgradeCombos`(194)、`Matrix1CurveAndK`(111) | 0 | `src/test/java/dev/voidcore/modifier/NewFormulaGoldenTest.java:1` |
| `src/test/java/dev/voidcore/modifier/Phase0RegressionTest.java` | java | 528 | 102 | `Phase0RegressionTest`(44)、`R1BuiltinBandwidthFactor`(52)、`R2EmaDimension`(311)、`fullChainFromJsonToThroughputEffect`(211) | 0 | `src/test/java/dev/voidcore/modifier/Phase0RegressionTest.java:1` |
| `src/test/java/dev/voidcore/modifier/FactorMergerTest.java` | java | 416 | 130 | `FactorMergerTest`(31)、`Rules`(75)、`LevelSemantics`(229)、`Invalid`(158) | 0 | `src/test/java/dev/voidcore/modifier/FactorMergerTest.java:1` |
| `src/test/java/dev/voidcore/modifier/FactorRegistrySpecTest.java` | java | 377 | 114 | `FactorRegistrySpecTest`(36)、`AllowedOps`(133)、`OutputFactorsExist`(58)、`Uniqueness`(301) | 0 | `src/test/java/dev/voidcore/modifier/FactorRegistrySpecTest.java:1` |
| `src/test/java/dev/voidcore/modifier/ModifierCollectorTest.java` | java | 363 | 107 | `ModifierCollectorTest`(37)、`EndToEnd`(226)、`Collect`(69)、`Merging`(167) | 0 | `src/test/java/dev/voidcore/modifier/ModifierCollectorTest.java:1` |
| `src/test/java/dev/voidcore/modifier/ThroughputThreeAxisTest.java` | java | 309 | 64 | `ThroughputThreeAxisTest`(42)、`Units`(204)、`BatchRatio`(50)、`IntervalRemaining`(111) | 0 | `src/test/java/dev/voidcore/modifier/ThroughputThreeAxisTest.java:1` |
| `src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java` | java | 299 | 87 | `CalculationContextGoldenTest`(45)、`paramVariants`(62)、`structureCounts`(258)、`aePerTickMatchesIndependentNewFormula`(183) | 0 | `src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java:1` |
| `src/test/java/dev/voidcore/modifier/MultiplyRawTest.java` | java | 277 | 64 | `MultiplyRawTest`(34)、`EndToEnd`(225)、`ApplySemantics`(44)、`LevelExpansion`(178) | 0 | `src/test/java/dev/voidcore/modifier/MultiplyRawTest.java:1` |

**对外接口**

- 导出符号 911 个：`CalculationContextGoldenTest`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:45）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:105）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:106）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:107）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:108）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:109）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:110）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:111）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:64）、`add`（`src/test/java/dev/voidcore/modifier/CalculationContextGoldenTest.java`:66） 等 911 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade`，主要语言 java；核心符号 `UpgradeTreeValidator`、`UpgradeUnlockEvaluator`、`UpgradeNodeCodec`、`UpgradeTreeSnapshot`、`UpgradePlayerState`；证据：`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 11 个、LOC 4204、符号 702 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java` | java | 1364 | 249 | `UpgradeTreeValidator`(40)、`computeQuarantine`(1105)、`validateCostEntries`(1003)、`ruleEraBoundary`(738) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeNode.java` | java | 530 | 74 | `Category`(436)、`Kind`(340)、`Role`(379)、`Pacing`(484) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeNode.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java` | java | 430 | 65 | `UpgradeUnlockEvaluator`(65)、`describe`(400)、`UpgradeUnlockEvaluator`(78)、`block`(427) | 1 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeNodeCodec.java` | java | 413 | 99 | `UpgradeNodeCodec`(64)、`decode`(172)、`encode`(134)、`withId`(282) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeNodeCodec.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java` | java | 327 | 53 | `apply`(202)、`prepare`(73)、`checkSchemaVersion`(150)、`withSource`(285) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java` | java | 323 | 58 | `UpgradeTreeSnapshot`(33)、`entryOf`(244)、`withGeneration`(196)、`getNode`(172) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradePlayerState.java` | java | 243 | 35 | `UpgradePlayerState`(43)、`ImmutableState`(193)、`EmptyState`(163)、`of`(142) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradePlayerState.java:1` |
| `src/main/java/dev/voidcore/upgrade/UpgradePurchaseGate.java` | java | 206 | 21 | `UpgradePurchaseGate`(50)、`Reject`(78)、`Decision`(122)、`UpgradePurchaseGate`(70) | 0 | `src/main/java/dev/voidcore/upgrade/UpgradePurchaseGate.java:1` |

**对外接口**

- 导出符号 593 个：`NodeEffectCodec`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:31）、`NodeEffectCodec`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:33）、`apply`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:55）、`fieldOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:50）、`fieldOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:54）、`listOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:60）、`optionalFieldOf`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:52）、`validate`（`src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java`:41）、`SchemaVersionCheck`（`src/main/java/dev/voidcore/upgrade/SchemaVersionCheck.java`:43）、`SchemaVersionCheck`（`src/main/java/dev/voidcore/upgrade/SchemaVersionCheck.java`:45） 等 593 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/modifier`、`src/test/java/dev/voidcore/upgrade/client`、`src/test/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 9 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade`，主要语言 java；核心符号 `UpgradeTreeValidatorTest`、`UpgradePipelineTest`、`CategoryAndSchemaVersionTest`、`UpgradePurchaseGateTest`、`NodeEffectPipelineContractTest`；证据：`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 9 个、LOC 2821、符号 929 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java` | java | 535 | 236 | `UpgradeTreeValidatorTest`(29)、`NofM`(271)、`EraBoundary`(105)、`EraEntryRef`(188) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java` | java | 513 | 194 | `UpgradePipelineTest`(28)、`LayerOrder`(168)、`NofMEndToEnd`(243)、`EraEntryExemption`(366) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java` | java | 463 | 129 | `CategoryAndSchemaVersionTest`(39)、`SchemaVersion`(311)、`InvalidCategory`(183)、`Independence`(251) | 0 | `src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/UpgradePurchaseGateTest.java` | java | 318 | 85 | `UpgradePurchaseGateTest`(29)、`Delegated`(180)、`IdempotencyGate`(117)、`SinglePurchase`(265) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradePurchaseGateTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/NodeEffectPipelineContractTest.java` | java | 268 | 35 | `NodeEffectPipelineContractTest`(45)、`methodBody`(88)、`matchDelimiter`(131)、`registrarUsesSingleSourceOfTruth`(237) | 0 | `src/test/java/dev/voidcore/upgrade/NodeEffectPipelineContractTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/UpgradeNodeEffectValidationTest.java` | java | 236 | 70 | `UpgradeNodeEffectValidationTest`(22)、`Isolation`(93)、`Valid`(64)、`WholeNodeIsolation`(171) | 0 | `src/test/java/dev/voidcore/upgrade/UpgradeNodeEffectValidationTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/SinglePurchaseTest.java` | java | 217 | 50 | `SinglePurchaseTest`(41)、`LevelSemanticsRetired`(98)、`SaveMigration`(49)、`GateStates`(185) | 0 | `src/test/java/dev/voidcore/upgrade/SinglePurchaseTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java` | java | 204 | 92 | `CrosscheckParityTest`(37)、`goodSample`(63)、`goodSampleParity`(112)、`nofmParity`(159) | 0 | `src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java:1` |

**对外接口**

- 导出符号 910 个：`BuiltinNodesHaveCategory`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:443）、`CategoryAndSchemaVersionTest`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:39）、`Independence`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:251）、`InvalidCategory`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:183）、`MissingCategory`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:131）、`SchemaVersion`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:311）、`ValidCategories`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:90）、`allThreeParse`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:94）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:107）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/CategoryAndSchemaVersionTest.java`:190） 等 910 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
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

### `src/main/resources/data/voidcore/voidcore/upgrade_node` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/voidcore/voidcore/upgrade_node`，主要语言 json；证据：`src/main/resources/data/voidcore/voidcore/upgrade_node/ae_extract.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 142 个、LOC 4472、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_top.json` | json | 44 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_top.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_con.json` | json | 38 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_con.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_out.json` | json | 38 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_out.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_thr.json` | json | 38 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_thr.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_void.json` | json | 38 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_void.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_cap.json` | json | 37 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_cap.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_eff.json` | json | 37 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_eff.json:1` |
| `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_fast.json` | json | 37 | 0 | — | 0 | `src/main/resources/data/voidcore/voidcore/upgrade_node/e2j_fast.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/client` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/client`，主要语言 java；核心符号 `UpgradeTreeScreen`、`PowerCoreScreen`、`VoidPalette`、`render`、`nodeTooltip`；证据：`src/main/java/dev/voidcore/client/ClientSetup.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 2361、符号 421 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.client；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/client/UpgradeTreeScreen.java` | java | 1391 | 211 | `UpgradeTreeScreen`(114)、`nodeTooltip`(1289)、`renderBg`(823)、`buildLayout`(276) | 0 | `src/main/java/dev/voidcore/client/UpgradeTreeScreen.java:1` |
| `src/main/java/dev/voidcore/client/PowerCoreScreen.java` | java | 780 | 164 | `PowerCoreScreen`(58)、`render`(578)、`renderBg`(502)、`init`(263) | 0 | `src/main/java/dev/voidcore/client/PowerCoreScreen.java:1` |
| `src/main/java/dev/voidcore/client/VoidPalette.java` | java | 160 | 40 | `VoidPalette`(18)、`drawCardPanel`(83)、`contactTier`(148)、`drawPanel`(128) | 0 | `src/main/java/dev/voidcore/client/VoidPalette.java:1` |
| `src/main/java/dev/voidcore/client/ClientSetup.java` | java | 30 | 6 | `ClientSetup`(19)、`onRegisterMenuScreens`(25)、`ClientSetup`(21)、`bus`(13) | 0 | `src/main/java/dev/voidcore/client/ClientSetup.java:1` |

**对外接口**

- 导出符号 289 个：`ClientSetup`（`src/main/java/dev/voidcore/client/ClientSetup.java`:19）、`ClientSetup`（`src/main/java/dev/voidcore/client/ClientSetup.java`:21）、`onRegisterMenuScreens`（`src/main/java/dev/voidcore/client/ClientSetup.java`:25）、`register`（`src/main/java/dev/voidcore/client/ClientSetup.java`:26）、`register`（`src/main/java/dev/voidcore/client/ClientSetup.java`:28）、`PowerCoreScreen`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:246）、`PowerCoreScreen`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:58）、`UpgradeButton`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:323）、`UpgradeButton`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:328）、`add`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:427） 等 289 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 7 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/modifier` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/modifier`，主要语言 java；核心符号 `FactorRegistry`、`ModifierCollector`、`FactorMerger`、`NodeEffect`、`MergeRule`；证据：`src/main/java/dev/voidcore/modifier/CalculationContext.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 9 个、LOC 1940、符号 285 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.modifier；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/modifier/FactorRegistry.java` | java | 395 | 89 | `FactorRegistry`(66)、`byStage`(380)、`all`(375)、`count`(387) | 0 | `src/main/java/dev/voidcore/modifier/FactorRegistry.java:1` |
| `src/main/java/dev/voidcore/modifier/CalculationContext.java` | java | 366 | 45 | `contactCurve`(157)、`withThroughput`(282)、`withTraces`(254)、`voidEnergyOutput`(178) | 0 | `src/main/java/dev/voidcore/modifier/CalculationContext.java:1` |
| `src/main/java/dev/voidcore/modifier/ModifierCollector.java` | java | 335 | 47 | `ModifierCollector`(43)、`levelOf`(90)、`intervalOf`(292)、`LevelSource`(117) | 0 | `src/main/java/dev/voidcore/modifier/ModifierCollector.java:1` |
| `src/main/java/dev/voidcore/modifier/FactorMerger.java` | java | 204 | 24 | `FactorMerger`(42)、`merge`(110)、`groupByStage`(194)、`get`(71) | 0 | `src/main/java/dev/voidcore/modifier/FactorMerger.java:1` |
| `src/main/java/dev/voidcore/modifier/NodeEffect.java` | java | 186 | 20 | `NodeEffect`(44)、`validate`(108)、`Issue`(66)、`def`(170) | 0 | `src/main/java/dev/voidcore/modifier/NodeEffect.java:1` |
| `src/main/java/dev/voidcore/modifier/MergeRule.java` | java | 164 | 23 | `MergeRule`(34)、`fromId`(126)、`MULTIPLY`(45)、`ADD`(37) | 0 | `src/main/java/dev/voidcore/modifier/MergeRule.java:1` |
| `src/main/java/dev/voidcore/modifier/FactorDef.java` | java | 129 | 18 | `clamp`(103)、`FactorType`(59)、`toString`(125)、`allows`(98) | 0 | `src/main/java/dev/voidcore/modifier/FactorDef.java:1` |
| `src/main/java/dev/voidcore/modifier/FactorContribution.java` | java | 90 | 8 | `describe`(87)、`FactorContribution`(23)、`base`(12)、`effective`(78) | 0 | `src/main/java/dev/voidcore/modifier/FactorContribution.java:1` |

**对外接口**

- 导出符号 227 个：`CalculationContext`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:44）、`F`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:144）、`F`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:150）、`F`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:173）、`aePerTick`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:195）、`bandwidth`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:218）、`bandwidth`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:225）、`clamp01`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:242）、`consumeInterval`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:237）、`contactCurve`（`src/main/java/dev/voidcore/modifier/CalculationContext.java`:157） 等 227 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net`、`src/test/java/dev/voidcore/logic`、`src/test/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 5 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/logic` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/logic`，主要语言 java；核心符号 `CoreMathTest`、`UpgradeLevelDataTest`、`ContactGrowth`、`ParamsStructureTest`、`LegacyMigration`；证据：`src/test/java/dev/voidcore/logic/CoreMathTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 5 个、LOC 1419、符号 384 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.logic

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/logic/CoreMathTest.java` | java | 827 | 219 | `CoreMathTest`(36)、`ContactGrowth`(286)、`KnownBoundaries`(745)、`OutputCurve`(522) | 0 | `src/test/java/dev/voidcore/logic/CoreMathTest.java:1` |
| `src/test/java/dev/voidcore/logic/UpgradeLevelDataTest.java` | java | 314 | 104 | `UpgradeLevelDataTest`(29)、`LegacyMigration`(145)、`RawMapSanitizing`(233)、`SetAndQuery`(81) | 0 | `src/test/java/dev/voidcore/logic/UpgradeLevelDataTest.java:1` |
| `src/test/java/dev/voidcore/logic/ParamsStructureTest.java` | java | 136 | 33 | `ParamsStructureTest`(37)、`criticalFieldsHaveNonZeroDefaults`(88)、`paramsAndMutableHaveSameFields`(49)、`deriveOnlyChangesWhatYouAsk`(111) | 0 | `src/test/java/dev/voidcore/logic/ParamsStructureTest.java:1` |
| `src/test/java/dev/voidcore/logic/CostEntryCodecTest.java` | java | 79 | 6 | `CostEntryCodecTest`(48)、`maxCountIsABoundedBudget`(74)、`maxCountMatchesDesignDocument`(62)、`assertEquals`(63) | 0 | `src/test/java/dev/voidcore/logic/CostEntryCodecTest.java:1` |
| `src/test/java/dev/voidcore/logic/PowerCoreInteractionTest.java` | java | 63 | 22 | `PowerCoreInteractionTest`(22)、`itemInHandFeedsAndNeverOpensGui`(38)、`handStateIsTheOnlyDiscriminator`(57)、`spectatorDoesNothing`(48) | 0 | `src/test/java/dev/voidcore/logic/PowerCoreInteractionTest.java:1` |

**对外接口**

- 导出符号 351 个：`Bandwidth`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:203）、`Clamp01`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:245）、`ContactClamping`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:457）、`ContactGrowth`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:286）、`CoreMathTest`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:36）、`Determinism`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:680）、`F`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:157）、`F`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:26）、`KnownBoundaries`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:745）、`OutputCurve`（`src/test/java/dev/voidcore/logic/CoreMathTest.java`:522） 等 351 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 2 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/blockentity` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/blockentity`，主要语言 java；核心符号 `PowerCoreBlockEntity`、`FeEnergyHandler`、`tickServer`、`FluidInputHandler`、`tryUpgrade`；证据：`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 1914、符号 242 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.blockentity；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java` | java | 1561 | 197 | `PowerCoreBlockEntity`(67)、`tickServer`(336)、`tryUpgrade`(1373)、`PowerCoreBlockEntity`(258) | 0 | `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java:1` |
| `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java` | java | 158 | 17 | `FeEnergyHandler`(26)、`extractEnergy`(98)、`roundTripClamp`(144)、`getEnergyStored`(72) | 0 | `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java:1` |
| `src/main/java/dev/voidcore/blockentity/FluidInputHandler.java` | java | 155 | 21 | `FluidInputHandler`(43)、`fill`(99)、`consumeInternal`(145)、`isFluidValid`(85) | 0 | `src/main/java/dev/voidcore/blockentity/FluidInputHandler.java:1` |
| `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java` | java | 40 | 7 | `ChemicalInputPort`(19)、`MB_PER_ITEM`(21)、`UNITS_PER_ITEM`(22)、`amountUnits`(25) | 0 | `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1` |

**对外接口**

- 导出符号 209 个：`ChemicalInputPort`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:19）、`amountUnits`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:25）、`capacityUnits`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:28）、`consumeInternal`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:39）、`get`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:11）、`FeEnergyHandler`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:26）、`FeEnergyHandler`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:37）、`canExtract`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:15）、`canExtract`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:60）、`canReceive`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:13） 等 209 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 8 / 5 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/logic` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/logic`，主要语言 java；核心符号 `Payments`、`CoreMath`、`UpgradeLevelData`、`UpgradeLevels`、`UpgradeCost`；证据：`src/main/java/dev/voidcore/logic/CoreLink.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 10 个、LOC 1750、符号 235 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.logic；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/logic/Payments.java` | java | 356 | 35 | `Payments`(31)、`payFromMe`(94)、`planInventoryPayment`(304)、`pay`(50) | 0 | `src/main/java/dev/voidcore/logic/Payments.java:1` |
| `src/main/java/dev/voidcore/logic/CoreMath.java` | java | 340 | 43 | `CoreMath`(65)、`contactTarget`(268)、`riseStep`(307)、`clamp01`(334) | 0 | `src/main/java/dev/voidcore/logic/CoreMath.java:1` |
| `src/main/java/dev/voidcore/logic/CostEntry.java` | java | 315 | 55 | `toEntry`(154)、`expand`(108)、`decode`(289)、`encode`(303) | 0 | `src/main/java/dev/voidcore/logic/CostEntry.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeLevelData.java` | java | 177 | 21 | `UpgradeLevelData`(26)、`fromRawMap`(79)、`migrateLegacy`(108)、`setLevel`(142) | 0 | `src/main/java/dev/voidcore/logic/UpgradeLevelData.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeCost.java` | java | 163 | 19 | `UpgradeCost`(36)、`expandOne`(121)、`items`(81)、`describe`(145) | 0 | `src/main/java/dev/voidcore/logic/UpgradeCost.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeLevels.java` | java | 158 | 26 | `UpgradeLevels`(25)、`load`(124)、`asMap`(76)、`save`(106) | 0 | `src/main/java/dev/voidcore/logic/UpgradeLevels.java:1` |
| `src/main/java/dev/voidcore/logic/NodeIds.java` | java | 85 | 11 | `NodeIds`(30)、`idOf`(53)、`levelOf`(68)、`isUnlocked`(82) | 0 | `src/main/java/dev/voidcore/logic/NodeIds.java:1` |
| `src/main/java/dev/voidcore/logic/Upgrade.java` | java | 66 | 10 | `nextCost`(60)、`nameKey`(44)、`Upgrade`(28)、`principleKey`(51) | 0 | `src/main/java/dev/voidcore/logic/Upgrade.java:1` |

**对外接口**

- 导出符号 189 个：`CoreLink`（`src/main/java/dev/voidcore/logic/CoreLink.java`:22）、`apply`（`src/main/java/dev/voidcore/logic/CoreLink.java`:27）、`codec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:25）、`composite`（`src/main/java/dev/voidcore/logic/CoreLink.java`:20）、`fieldOf`（`src/main/java/dev/voidcore/logic/CoreLink.java`:26）、`streamCodec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:19）、`streamCodec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:30）、`CoreMath`（`src/main/java/dev/voidcore/logic/CoreMath.java`:65）、`CoreMath`（`src/main/java/dev/voidcore/logic/CoreMath.java`:70）、`Result`（`src/main/java/dev/voidcore/logic/CoreMath.java`:117） 等 189 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/modifier`、`src/test/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 10 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/net` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/net`，主要语言 java；核心符号 `UpgradeBuyRequestHandler`、`UpgradeTreeSyncSender`、`NodeEffectWire`、`encode`、`decode`；证据：`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 6 个、LOC 1222、符号 185 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.net；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncPayload.java` | java | 345 | 52 | `encode`(201)、`decode`(154)、`decode`(279)、`encode`(298) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncPayload.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler.java` | java | 253 | 40 | `UpgradeBuyRequestHandler`(57)、`resolveCore`(213)、`handle`(113)、`registerPayloads`(87) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java` | java | 232 | 37 | `UpgradeTreeSyncSender`(94)、`buildCurrentPayload`(215)、`broadcastAfterPublish`(169)、`registerPayloads`(119) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestPayload.java` | java | 213 | 20 | `Result`(176)、`describe`(161)、`UpgradeBuyRequestPayload`(136)、`exampleIds`(205) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestPayload.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java` | java | 102 | 18 | `NodeEffectWire`(30)、`readList`(91)、`write`(62)、`writeList`(82) | 0 | `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncHandler.java` | java | 77 | 18 | `UpgradeTreeSyncHandler`(39)、`handle`(56)、`UpgradeTreeSyncHandler`(41)、`available`(49) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncHandler.java:1` |

**对外接口**

- 导出符号 155 个：`NodeEffectWire`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:30）、`NodeEffectWire`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:32）、`add`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:98）、`asFriendly`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:23）、`read`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:74）、`readList`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:91）、`write`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:62）、`write`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:86）、`writeBoolean`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:66）、`writeDouble`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:70） 等 155 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 1 / 7 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/menu` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/menu`，主要语言 java；核心符号 `PowerCoreMenu`、`UpgradeTreeMenu`、`CoreData`、`BitPacking`、`clickMenuButton`；证据：`src/main/java/dev/voidcore/menu/BitPacking.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 3 个、LOC 1187、符号 158 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.menu；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/menu/PowerCoreMenu.java` | java | 593 | 88 | `PowerCoreMenu`(44)、`CoreData`(530)、`clickMenuButton`(382)、`quickMoveStack`(472) | 0 | `src/main/java/dev/voidcore/menu/PowerCoreMenu.java:1` |
| `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java` | java | 515 | 62 | `UpgradeTreeMenu`(81)、`get`(418)、`stillValid`(487)、`readSide`(229) | 0 | `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java:1` |
| `src/main/java/dev/voidcore/menu/BitPacking.java` | java | 79 | 8 | `BitPacking`(26)、`checkBit`(63)、`pack`(42)、`bitOf`(76) | 0 | `src/main/java/dev/voidcore/menu/BitPacking.java:1` |

**对外接口**

- 导出符号 92 个：`BitPacking`（`src/main/java/dev/voidcore/menu/BitPacking.java`:26）、`BitPacking`（`src/main/java/dev/voidcore/menu/BitPacking.java`:31）、`bitOf`（`src/main/java/dev/voidcore/menu/BitPacking.java`:76）、`checkBit`（`src/main/java/dev/voidcore/menu/BitPacking.java`:63）、`pack`（`src/main/java/dev/voidcore/menu/BitPacking.java`:42）、`slotOf`（`src/main/java/dev/voidcore/menu/BitPacking.java`:71）、`unpack`（`src/main/java/dev/voidcore/menu/BitPacking.java`:58）、`CoreData`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:530）、`CoreData`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:534）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:177） 等 92 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 5 / 5 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade/layout` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/layout`，主要语言 java；核心符号 `TreeLayoutTest`、`LayoutDumpTest`、`dump`、`NoOverlap`、`Basics`；证据：`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 633、符号 159 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.layout

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/layout/TreeLayoutTest.java` | java | 412 | 115 | `TreeLayoutTest`(30)、`NoOverlap`(115)、`Basics`(46)、`Dag`(226) | 0 | `src/test/java/dev/voidcore/upgrade/layout/TreeLayoutTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java` | java | 221 | 44 | `LayoutDumpTest`(28)、`dump`(41)、`intField`(159)、`stringArray`(198) | 0 | `src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java:1` |

**对外接口**

- 导出符号 155 个：`LayoutDumpTest`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:28）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:216）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:78）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:82）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:83）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:84）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:85）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:92）、`add`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:99）、`addAll`（`src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java`:66） 等 155 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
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

### `src/main/java/dev/voidcore/upgrade/layout` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/layout`，主要语言 java；核心符号 `TreeLayout`、`compute`、`isotonicShift`、`segmentsCross`、`NodeSpec`；证据：`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 550、符号 97 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.layout；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java` | java | 550 | 97 | `TreeLayout`(43)、`compute`(119)、`isotonicShift`(484)、`segmentsCross`(347) | 0 | `src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java:1` |

**对外接口**

- 导出符号 43 个：`NodeSpec`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:57）、`Pos`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:65）、`Result`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:75）、`TreeLayout`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:109）、`TreeLayout`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:43）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:245）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:330）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:398）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:399）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:430） 等 43 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade/net` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/net`，主要语言 java；核心符号 `UpgradeTreeSyncSizeBudgetTest`、`UpgradeBuyRequestChannelTest`、`nodeBytes`、`worstCaseAtMaxNodes`、`idempotencyGateIsDistinguishable`；证据：`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 507、符号 98 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.net

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSizeBudgetTest.java` | java | 296 | 63 | `UpgradeTreeSyncSizeBudgetTest`(27)、`nodeBytes`(53)、`worstCaseAtMaxNodes`(234)、`realistic`(187) | 0 | `src/test/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSizeBudgetTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java` | java | 211 | 35 | `UpgradeBuyRequestChannelTest`(36)、`idempotencyGateIsDistinguishable`(150)、`handlerIsRegisteredOnModBus`(73)、`protocolVersionBumpedForNewField`(131) | 0 | `src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:1` |

**对外接口**

- 导出符号 94 个：`UpgradeBuyRequestChannelTest`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:36）、`addListener`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:26）、`append`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:64）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:103）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:105）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:122）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:174）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:85）、`assertFalse`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:87）、`assertTrue`（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java`:134） 等 94 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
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

### `src/main/java/dev/voidcore/parts` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/parts`，主要语言 java；核心符号 `VoidTerminalPart`、`openUpgradeMenu`、`onUseWithoutItem`、`isCoreOnline`、`buildMenuData`；证据：`src/main/java/dev/voidcore/parts/VoidTerminalPart.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 391、符号 65 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.parts；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/parts/VoidTerminalPart.java` | java | 391 | 65 | `VoidTerminalPart`(42)、`openUpgradeMenu`(143)、`onUseWithoutItem`(102)、`buildMenuData`(202) | 0 | `src/main/java/dev/voidcore/parts/VoidTerminalPart.java:1` |

**对外接口**

- 导出符号 59 个：`VoidTerminalPart`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:42）、`VoidTerminalPart`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:63）、`all`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:188）、`all`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:193）、`buildMenuData`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:165）、`buildMenuData`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:202）、`displayClientMessage`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:109）、`displayClientMessage`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:116）、`findCore`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:135）、`findCore`（`src/main/java/dev/voidcore/parts/VoidTerminalPart.java`:141） 等 59 个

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

### `src/main/resources/assets/voidcore/lang` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/lang`，主要语言 json；证据：`src/main/resources/assets/voidcore/lang/en_us.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 460、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/lang/en_us.json` | json | 230 | 0 | — | 0 | `src/main/resources/assets/voidcore/lang/en_us.json:1` |
| `src/main/resources/assets/voidcore/lang/zh_cn.json` | json | 230 | 0 | — | 0 | `src/main/resources/assets/voidcore/lang/zh_cn.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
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

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/server`，主要语言 java；核心符号 `ServerUpgradeAccess`、`all`、`buildCosts`、`placeholderCosts`、`toUpgrade`；证据：`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 240、符号 29 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.server；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java` | java | 240 | 29 | `ServerUpgradeAccess`(40)、`all`(67)、`buildCosts`(188)、`byId`(110) | 0 | `src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java:1` |

**对外接口**

- 导出符号 25 个：`Cached`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:98）、`ServerUpgradeAccess`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:40）、`ServerUpgradeAccess`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:42）、`add`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:196）、`add`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:90）、`all`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:67）、`buildCosts`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:188）、`byId`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:110）、`byId`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:20）、`current`（`src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java`:38） 等 25 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 3 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/menu` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/menu`，主要语言 java；核心符号 `ContainerDataPackingTest`、`Packing`、`SlotMapping`、`Capacity`、`simulateManyNodes`；证据：`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 198、符号 36 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.menu

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java` | java | 198 | 36 | `ContainerDataPackingTest`(30)、`Packing`(77)、`SlotMapping`(145)、`Capacity`(38) | 0 | `src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java:1` |

**对外接口**

- 导出符号 36 个：`Capacity`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:38）、`ContainerDataPackingTest`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:30）、`Packing`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:77）、`SlotMapping`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:145）、`allPurchasedIsAllOnes`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:94）、`assertEquals`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:102）、`assertEquals`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:110）、`assertEquals`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:113）、`assertEquals`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:114）、`assertEquals`（`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java`:117） 等 36 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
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

> 只展开前 40 个模块，其余 2 个模块的清单见第 2 节与 `project-compass.json`。

## 4. 未归属文件清单

全部 357 个文件都归属到已知模块，没有未归属文件。
