# MODULE_MAP · void-core 模块地图

> **生成时间**：2026-11-30T12:39:51.724Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 53 / 文件 435 / 符号 10010 / 路由 0；流程 14 条；扫描告警 2 条。

> 模块 = IR 中的目录单元（`Module.id` 为相对目录，根目录记为 `.`）。职责由符号命名、文档与依赖关系**归纳**，非人工声明。

## 1. 模块依赖总览

```mermaid
flowchart TD
  %% 模块依赖图：节点 53 个 / 边 86 条，本次绘制 40 个节点
  subgraph sg_source["源码 source"]
    direction TB
    n9["src/main/java/dev/voidcore · 596 行 · 2 文件 · 119 符号"]
    n10["src/main/java/dev/voidcore/block · 197 行 · 2 文件 · 27 符号"]
    n11["src/main/java/dev/voidcore/blockentity · 2949 行 · 4 文件 · 379 符号"]
    n12["src/main/java/dev/voidcore/client · 3243 行 · 5 文件 · 563 符号"]
    n13["src/main/java/dev/voidcore/command · 781 行 · 1 文件 · 158 符号"]
    n14["src/main/java/dev/voidcore/compat/mekanism · 350 行 · 3 文件 · 48 …"]
    n15["src/main/java/dev/voidcore/event · 245 行 · 1 文件 · 47 符号"]
    n16["src/main/java/dev/voidcore/item · 93 行 · 2 文件 · 15 符号"]
    n17["src/main/java/dev/voidcore/logic · 1902 行 · 10 文件 · 246 符号"]
    n18["src/main/java/dev/voidcore/menu · 1203 行 · 3 文件 · 161 符号"]
    n19["src/main/java/dev/voidcore/modifier · 1940 行 · 9 文件 · 285 符号"]
    n20["src/main/java/dev/voidcore/parts · 391 行 · 1 文件 · 65 符号"]
    n21["src/main/java/dev/voidcore/registry · 381 行 · 7 文件 · 93 符号"]
    n22["src/main/java/dev/voidcore/upgrade · 4204 行 · 11 文件 · 702 符号"]
    n23["src/main/java/dev/voidcore/upgrade/client · 726 行 · 5 文件 · 90 符号"]
    n24["src/main/java/dev/voidcore/upgrade/layout · 1013 行 · 2 文件 · 202…"]
    n25["src/main/java/dev/voidcore/upgrade/net · 2357 行 · 13 文件 · 353 符号"]
    n26["src/main/java/dev/voidcore/upgrade/queue · 3652 行 · 16 文件 · 316…"]
    n27["src/main/java/dev/voidcore/upgrade/queue/craft · 3679 行 · 12 文件…"]
    n28["src/main/java/dev/voidcore/upgrade/server · 240 行 · 1 文件 · 29 符号"]
  end
  subgraph sg_test["测试 test"]
    direction TB
    n33["src/test/java/dev/voidcore/logic · 1419 行 · 5 文件 · 384 符号"]
    n34["src/test/java/dev/voidcore/modifier · 3465 行 · 9 文件 · 934 符号"]
    n35["src/test/java/dev/voidcore/upgrade · 2821 行 · 9 文件 · 929 符号"]
    n36["src/test/java/dev/voidcore/upgrade/client · 602 行 · 2 文件 · 182 …"]
    n37["src/test/java/dev/voidcore/upgrade/net · 507 行 · 2 文件 · 98 符号"]
    n38["src/test/java/dev/voidcore/upgrade/queue · 3718 行 · 12 文件 · 104…"]
    n39["src/test/java/dev/voidcore/upgrade/queue/craft · 4771 行 · 13 文件…"]
  end
  subgraph sg_config["配置 config"]
    direction TB
    n31["src/main/resources/assets/voidcore/blockstates · 14 行 · 2 文件"]
    n32["src/main/resources/assets/voidcore/lang · 738 行 · 2 文件"]
  end
  subgraph sg_docs["文档 docs"]
    direction TB
    n2["docs · 252 行 · 1 文件"]
    n3["docs/archive · 3069 行 · 10 文件"]
    n4["docs/design · 7071 行 · 17 文件"]
    n5["docs/plan · 4700 行 · 13 文件"]
    n6["docs/reports · 2643 行 · 8 文件"]
    n7["docs/research · 4876 行 · 10 文件"]
  end
  subgraph sg_asset["资源 asset"]
    direction TB
    n0["void-core · 3624 行 · 20 文件 · 31 符号"]
    n1[".run · 50 行 · 2 文件"]
    n8["gradle/wrapper · 7 行 · 1 文件"]
    n29["src/main/resources · 7 行 · 1 文件"]
    n30["src/main/resources/META-INF · 53 行 · 1 文件"]
  end
  n9 -->|1| n11
  n9 -->|7| n21
  n9 -->|2| n22
  n9 -->|1| n25
  n10 -->|1| n11
  n10 -->|1| n17
  n10 -->|1| n18
  n11 -->|3| n9
  n11 -->|6| n17
  n11 -->|2| n21
  n11 -->|5| n22
  n11 -->|1| n28
  n12 -->|3| n9
  n12 -->|1| n14
  n12 -->|4| n17
  n12 -->|2| n18
  n12 -->|1| n21
  n12 -->|2| n22
  n12 -->|2| n23
  n12 -->|1| n25
  n13 -->|1| n9
  n13 -->|1| n11
  n13 -->|5| n27
  n14 -->|4| n11
  n14 -->|2| n17
  n15 -->|1| n9
  n15 -->|1| n21
  n16 -->|1| n20
  n17 -->|2| n9
  n17 -->|1| n11
  n17 -->|1| n19
  n18 -->|1| n9
  n18 -->|2| n11
  n18 -->|1| n17
  n18 -->|3| n21
  n18 -->|1| n28
  n19 -->|2| n9
  n20 -->|1| n9
  n20 -->|1| n11
  n20 -->|1| n18
  n21 -->|6| n9
  n21 -->|2| n10
  n21 -->|2| n11
  n21 -->|1| n14
  n21 -->|2| n16
  n21 -->|2| n17
  n21 -->|2| n18
  n21 -->|1| n20
  n22 -->|2| n9
  n22 -->|1| n17
  n22 -->|1| n19
  n23 -->|1| n9
  n23 -->|1| n22
  n23 -->|1| n25
  n25 -->|4| n9
  n25 -->|2| n11
  n25 -->|2| n18
  n25 -->|1| n19
  n25 -->|7| n22
  n25 -->|2| n23
  n25 -->|7| n26
  n25 -->|2| n27
  n25 -->|1| n28
  n26 -->|1| n9
  n26 -->|2| n11
  n26 -->|5| n17
  n26 -->|4| n22
  n26 -->|2| n27
  n26 -->|1| n28
  n27 -->|2| n9
  n27 -->|1| n11
  n27 -->|1| n20
  n28 -->|1| n9
  n28 -->|2| n17
  n28 -->|3| n22
  n33 -.->|2| n9
  n33 -.->|1| n19
  n34 -.->|2| n9
  n34 -.->|3| n17
  n34 -.->|4| n22
  n35 -.->|1| n17
  n35 -.->|7| n19
  n36 -.->|1| n22
  n37 -.->|1| n22
  n38 -.->|2| n27
  n39 -.->|1| n26
  %% 图例：实线为同层依赖，虚线为跨层依赖，共 11 条跨层依赖
  %% （已省略 13 个节点）按 fanIn+fanOut 排序仅保留连接度最高的 40 个节点，被省略节点相关的边未绘制
```

> 按模块 kind 分层绘制；模块 53 个、依赖边 86 条（图数据缺失时用 `Module.dependsOn` 合成）。

## 2. 模块清单

| 模块 | 语言 | 文件数 | LOC | 符号数 | 依赖数 | 环 | 风险 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `.` | text、markdown、python、json | 20 | 3624 | 31 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `.run` | text | 2 | 50 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `docs` | markdown | 1 | 252 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `docs/archive` | markdown | 10 | 3069 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `docs/design` | markdown | 17 | 7071 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `docs/plan` | markdown | 13 | 4700 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `docs/reports` | markdown | 8 | 2643 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `docs/research` | markdown | 10 | 4876 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `gradle/wrapper` | text | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore` | java | 2 | 596 | 119 | 4 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/block` | java | 2 | 197 | 27 | 3 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/blockentity` | java | 4 | 2949 | 379 | 5 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/client` | java | 5 | 3243 | 563 | 8 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/command` | java | 1 | 781 | 158 | 3 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/compat/mekanism` | java | 3 | 350 | 48 | 2 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/event` | java | 1 | 245 | 47 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/item` | java | 2 | 93 | 15 | 1 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/logic` | java | 10 | 1902 | 246 | 3 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/menu` | java | 3 | 1203 | 161 | 5 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/modifier` | java | 9 | 1940 | 285 | 1 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/parts` | java | 1 | 391 | 65 | 3 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/registry` | java | 7 | 381 | 93 | 8 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade` | java | 11 | 4204 | 702 | 3 | 在环上 | high | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/client` | java | 5 | 726 | 90 | 3 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/layout` | java | 2 | 1013 | 202 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/net` | java | 13 | 2357 | 353 | 9 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/queue` | java | 16 | 3652 | 316 | 6 | 在环上 | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/queue/craft` | java | 12 | 3679 | 527 | 3 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/java/dev/voidcore/upgrade/server` | java | 1 | 240 | 29 | 3 | 在环上 | medium | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources` | text | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/META-INF` | text | 1 | 53 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/blockstates` | json | 2 | 14 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/lang` | json | 2 | 738 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/block` | json | 2 | 14 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/item` | json | 4 | 21 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/assets/voidcore/models/part` | json | 2 | 16 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/minecraft/tags/block/mineable` | json | 1 | 7 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/loot_table/blocks` | json | 2 | 40 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/recipe` | json | 2 | 57 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/tags/item` | json | 1 | 4 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/main/resources/data/voidcore/voidcore/upgrade_node` | json | 143 | 4496 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/logic` | java | 5 | 1419 | 384 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/menu` | java | 1 | 198 | 36 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/modifier` | java | 9 | 3465 | 934 | 3 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/parts` | java | 1 | 214 | 41 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade` | java | 9 | 2821 | 929 | 2 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/client` | java | 2 | 602 | 182 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/layout` | java | 4 | 1146 | 289 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/net` | java | 2 | 507 | 98 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/queue` | java | 12 | 3718 | 1041 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `src/test/java/dev/voidcore/upgrade/queue/craft` | java | 13 | 4771 | 1331 | 1 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `tools` | java、python、text | 20 | 6022 | 289 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |
| `tools/data` | text | 2 | 101 | 0 | 0 | — | low | 来自 IR 模块记录（project-compass.json:modules） |

## 3. 模块详情

### `src/test/java/dev/voidcore/upgrade/queue/craft` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/queue/craft`，主要语言 java；核心符号 `CraftPersistCodecTest`、`CraftOrphanPolicyTest`、`CraftTicketRegistryLifecycleTest`、`CraftIngestBufferTest`、`QueueActiveCraftRemovalTest`；证据：`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 13 个、LOC 4771、符号 1331 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.queue.craft

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/queue/craft/CraftPersistCodecTest.java` | java | 968 | 330 | `CraftPersistCodecTest`(54)、`BufferRoundTrip`(550)、`StateRoundTrip`(67)、`TagNodeContract`(678) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/CraftPersistCodecTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/CraftOrphanPolicyTest.java` | java | 468 | 121 | `CraftOrphanPolicyTest`(47)、`OrphanDiagnosis`(175)、`ManualRelease`(316)、`SlotHolding`(94) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/CraftOrphanPolicyTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/CraftTicketRegistryLifecycleTest.java` | java | 410 | 125 | `CraftTicketRegistryLifecycleTest`(40)、`CancelRequests`(174)、`StateChanges`(101)、`Diagnostics`(292) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/CraftTicketRegistryLifecycleTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/CraftIngestBufferTest.java` | java | 389 | 141 | `CraftIngestBufferTest`(40)、`Flushing`(181)、`Accepting`(102)、`Persistence`(296) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/CraftIngestBufferTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/QueueActiveCraftRemovalTest.java` | java | 355 | 90 | `QueueActiveCraftRemovalTest`(36)、`AllOccupyingStatesAreRecognized`(93)、`TerminalNotification`(217)、`TwoPhaseRemoval`(164) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/QueueActiveCraftRemovalTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/RecoveryLifecycleTest.java` | java | 350 | 90 | `RecoveryLifecycleTest`(48)、`OrphanInteractions`(259)、`MarkAndInvalidate`(107)、`IndependentOfTickets`(216) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/RecoveryLifecycleTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/OrphanProbeThresholdTest.java` | java | 343 | 91 | `OrphanProbeThresholdTest`(31)、`Continuity`(164)、`ThresholdEnforced`(91)、`OnlyUnknown`(299) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/OrphanProbeThresholdTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/craft/RetryObservationTest.java` | java | 327 | 87 | `RetryObservationTest`(46)、`ObservationIsNotCleanup`(65)、`ObservableSet`(173)、`Boundaries`(287) | 0 | `src/test/java/dev/voidcore/upgrade/queue/craft/RetryObservationTest.java:1` |

**对外接口**

- 导出符号 1319 个：`ConstructorGuards`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:54）、`CoreBindingTest`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:40）、`Describe`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:211）、`KeyOf`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:236）、`PositionText`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:113）、`SameCore`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:138）、`acceptsBoundarySides`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:94）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:101）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:118）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/queue/craft/CoreBindingTest.java`:126） 等 1319 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/upgrade/queue` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade/queue` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/queue`，主要语言 java；核心符号 `QueuePlannerTest`、`UpgradeQueueCodecTest`、`AutoResearchOrderTest`、`UpgradeQueueMoveTest`、`UpgradeQueueTest`；证据：`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 12 个、LOC 3718、符号 1041 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.queue

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/queue/QueuePlannerTest.java` | java | 658 | 201 | `QueuePlannerTest`(39)、`DecisionOrder`(438)、`PerEntryEvaluation`(235)、`GlobalPause`(80) | 0 | `src/test/java/dev/voidcore/upgrade/queue/QueuePlannerTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/UpgradeQueueCodecTest.java` | java | 407 | 115 | `UpgradeQueueCodecTest`(31)、`BadData`(199)、`RoundTrip`(39)、`NotPersisted`(283) | 0 | `src/test/java/dev/voidcore/upgrade/queue/UpgradeQueueCodecTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java` | java | 367 | 93 | `AutoResearchOrderTest`(31)、`Ordering`(39)、`PauseSemantics`(151)、`Persistence`(247) | 0 | `src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/UpgradeQueueMoveTest.java` | java | 340 | 92 | `UpgradeQueueMoveTest`(32)、`Boundaries`(106)、`UniquenessInvariant`(174)、`BasicMove`(40) | 0 | `src/test/java/dev/voidcore/upgrade/queue/UpgradeQueueMoveTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/UpgradeQueueTest.java` | java | 325 | 124 | `UpgradeQueueTest`(36)、`PendingRemoval`(145)、`Bookkeeping`(268)、`AddAndRemove`(93) | 0 | `src/test/java/dev/voidcore/upgrade/queue/UpgradeQueueTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/QueueFingerprintTest.java` | java | 290 | 77 | `QueueFingerprintTest`(30)、`SevenCoveredClasses`(62)、`ImplicitCoverage`(158)、`Stability`(38) | 0 | `src/test/java/dev/voidcore/upgrade/queue/QueueFingerprintTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/QueueOwnershipTest.java` | java | 290 | 51 | `QueueOwnershipTest`(32)、`OwnerContext`(216)、`AutoResearchEnqueueShape`(124)、`NullOwnerIsAlwaysChanged`(40) | 0 | `src/test/java/dev/voidcore/upgrade/queue/QueueOwnershipTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/queue/QueueTypesTest.java` | java | 264 | 66 | `QueueTypesTest`(36)、`ImmutableContainers`(138)、`PlanContract`(198)、`ItemRequirementContract`(44) | 0 | `src/test/java/dev/voidcore/upgrade/queue/QueueTypesTest.java:1` |

**对外接口**

- 导出符号 1029 个：`AutoResearchOrderTest`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:31）、`Ordering`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:39）、`PauseSemantics`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:151）、`Persistence`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:247）、`VisibleToClient`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:307）、`add`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:106）、`add`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:163）、`add`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:164）、`add`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:178）、`add`（`src/test/java/dev/voidcore/upgrade/queue/AutoResearchOrderTest.java`:191） 等 1029 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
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
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/modifier`、`src/test/java/dev/voidcore/upgrade/client`、`src/test/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 10 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `tools` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `tools`，主要语言 java、python、text；核心符号 `fig_alpha_curves`、`PrereqGroup`、`validate`、`Node`、`N`；证据：`tools/CheckMekanismIsolation.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 20 个、LOC 6022、符号 289 个、入口文件 16 个。来自 IR 模块记录（project-compass.json:modules）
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

### `docs/design` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `docs/design`，主要语言 markdown；证据：`docs/design/ARCH_DECISIONS.md:1`；文档：`docs/design/ARCH_DECISIONS.md`。
- **规模**：文件 17 个、LOC 7071、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `docs/design/MODIFIER_ARCHITECTURE.md` | markdown | 819 | 0 | — | 0 | `docs/design/MODIFIER_ARCHITECTURE.md:1` |
| `docs/design/ARCH_DECISIONS.md` | markdown | 759 | 0 | — | 0 | `docs/design/ARCH_DECISIONS.md:1` |
| `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` | markdown | 701 | 0 | — | 0 | `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md:1` |
| `docs/design/UPGRADE_CONTENT_API.md` | markdown | 538 | 0 | — | 0 | `docs/design/UPGRADE_CONTENT_API.md:1` |
| `docs/design/FACTOR_SPEC.md` | markdown | 488 | 0 | — | 0 | `docs/design/FACTOR_SPEC.md:1` |
| `docs/design/POWER_CALCULATION_MODEL.md` | markdown | 473 | 0 | — | 0 | `docs/design/POWER_CALCULATION_MODEL.md:1` |
| `docs/design/QUEUE_GUI_DESIGN.md` | markdown | 466 | 0 | — | 0 | `docs/design/QUEUE_GUI_DESIGN.md:1` |
| `docs/design/ENERGY_ECONOMY_MODEL.md` | markdown | 448 | 0 | — | 0 | `docs/design/ENERGY_ECONOMY_MODEL.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | `docs/design/ARCH_DECISIONS.md`、`docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md`、`docs/design/CONTACT_MODEL.md`、`docs/design/ENERGY_ECONOMY_MODEL.md`、`docs/design/FACTOR_SPEC.md`、`docs/design/MODIFIER_ARCHITECTURE.md`、`docs/design/POWER_CALCULATION_MODEL.md`、`docs/design/PREREQUISITE_MODEL.md`、`docs/design/QUEUE_GUI_DESIGN.md`、`docs/design/RULE_COMPONENTS_DESIGN.md`、`docs/design/SAVE_MIGRATION_CONTRACT.md`、`docs/design/TERMINAL_ARCHITECTURE.md`、`docs/design/UI_LAYOUT_CONTRACT.md`、`docs/design/UI_SPEC.md`、`docs/design/UPGRADE_CONTENT_API.md`、`docs/design/UPGRADE_COST_DESIGN.md`、`docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` | `docs/design/ARCH_DECISIONS.md:1` |

### `src/main/java/dev/voidcore/upgrade/queue/craft` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/queue/craft`，主要语言 java；核心符号 `CoreCraftingRequester`、`CraftTicketRegistry`、`CraftPersistCodec`、`CraftIngestBuffer`、`MapTagNode`；证据：`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 12 个、LOC 3679、符号 527 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.queue.craft；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CoreCraftingRequester.java` | java | 1203 | 182 | `CoreCraftingRequester`(81)、`CompoundTagNode`(1003)、`jobStateChange`(415)、`insertCraftedItems`(303) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CoreCraftingRequester.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CraftTicketRegistry.java` | java | 652 | 82 | `CraftTicketRegistry`(57)、`onStateChanged`(318)、`diagnoseOrphans`(388)、`selfCheck`(633) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CraftTicketRegistry.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CraftIngestBuffer.java` | java | 318 | 39 | `CraftIngestBuffer`(58)、`flush`(164)、`selfCheck`(300)、`accept`(133) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CraftIngestBuffer.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CraftPersistCodec.java` | java | 312 | 52 | `CraftPersistCodec`(43)、`decodeTickets`(144)、`decodeBuffer`(246)、`encodeTicket`(112) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CraftPersistCodec.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java` | java | 223 | 30 | `CoreAccessService`(50)、`resolve`(162)、`clear`(97)、`Failed`(140) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/MapTagNode.java` | java | 223 | 37 | `MapTagNode`(30)、`getList`(162)、`listEntry`(81)、`toDebugMap`(200) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/MapTagNode.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CraftTicketState.java` | java | 156 | 18 | `CraftTicketState`(51)、`isActive`(136)、`acceptsAutoTransition`(153)、`isTerminal`(142) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CraftTicketState.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/craft/CraftTicket.java` | java | 141 | 21 | `requestCancel`(87)、`occupiesSlot`(113)、`withState`(79)、`describe`(137) | 0 | `src/main/java/dev/voidcore/upgrade/queue/craft/CraftTicket.java:1` |

**对外接口**

- 导出符号 465 个：`CoreAccessService`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:50）、`CoreAccessService`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:57）、`Failed`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:140）、`Ok`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:136）、`Resolved`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:132）、`clear`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:108）、`clear`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:97）、`clearAll`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:107）、`coreDim`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:187）、`debug`（`src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessService.java`:102） 等 465 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/parts` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/command`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue`、`src/test/java/dev/voidcore/upgrade/queue` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 4 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/client` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/client`，主要语言 java；核心符号 `UpgradeTreeScreen`、`PowerCoreScreen`、`QueuePanel`、`VoidPalette`、`render`；证据：`src/main/java/dev/voidcore/client/ClientSetup.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 5 个、LOC 3243、符号 563 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.client；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/client/UpgradeTreeScreen.java` | java | 1665 | 245 | `UpgradeTreeScreen`(114)、`nodeTooltip`(1563)、`mouseClicked`(571)、`renderBg`(1062) | 0 | `src/main/java/dev/voidcore/client/UpgradeTreeScreen.java:1` |
| `src/main/java/dev/voidcore/client/PowerCoreScreen.java` | java | 780 | 164 | `PowerCoreScreen`(58)、`render`(578)、`renderBg`(502)、`init`(263) | 0 | `src/main/java/dev/voidcore/client/PowerCoreScreen.java:1` |
| `src/main/java/dev/voidcore/client/QueuePanel.java` | java | 561 | 102 | `QueuePanel`(41)、`clip`(511)、`gapText`(481)、`statusText`(438) | 0 | `src/main/java/dev/voidcore/client/QueuePanel.java:1` |
| `src/main/java/dev/voidcore/client/VoidPalette.java` | java | 187 | 44 | `VoidPalette`(18)、`drawCardPanel`(110)、`contactTier`(175)、`drawPanel`(155) | 0 | `src/main/java/dev/voidcore/client/VoidPalette.java:1` |
| `src/main/java/dev/voidcore/client/ClientSetup.java` | java | 50 | 8 | `ClientSetup`(19)、`onRegisterMenuScreens`(25)、`ClientSetup`(21)、`bus`(13) | 0 | `src/main/java/dev/voidcore/client/ClientSetup.java:1` |

**对外接口**

- 导出符号 388 个：`ClientSetup`（`src/main/java/dev/voidcore/client/ClientSetup.java`:19）、`ClientSetup`（`src/main/java/dev/voidcore/client/ClientSetup.java`:21）、`clear`（`src/main/java/dev/voidcore/client/ClientSetup.java`:48）、`onLoggingOut`（`src/main/java/dev/voidcore/client/ClientSetup.java`:46）、`onRegisterMenuScreens`（`src/main/java/dev/voidcore/client/ClientSetup.java`:25）、`register`（`src/main/java/dev/voidcore/client/ClientSetup.java`:26）、`register`（`src/main/java/dev/voidcore/client/ClientSetup.java`:28）、`PowerCoreScreen`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:246）、`PowerCoreScreen`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:58）、`UpgradeButton`（`src/main/java/dev/voidcore/client/PowerCoreScreen.java`:323） 等 388 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 8 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/queue` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/queue`，主要语言 java；核心符号 `UpgradeQueue`、`CoreQueueContext`、`QueuePlanner`、`QueueContext`、`plan`；证据：`src/main/java/dev/voidcore/upgrade/queue/ActiveCraft.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 16 个、LOC 3652、符号 316 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.queue；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/queue/UpgradeQueue.java` | java | 598 | 69 | `UpgradeQueue`(74)、`move`(514)、`restore`(450)、`add`(142) | 0 | `src/main/java/dev/voidcore/upgrade/queue/UpgradeQueue.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/CoreQueueContext.java` | java | 545 | 44 | `CoreQueueContext`(67)、`missingFor`(347)、`globalPause`(133)、`canCraft`(387) | 0 | `src/main/java/dev/voidcore/upgrade/queue/CoreQueueContext.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/QueuePlanner.java` | java | 526 | 26 | `QueuePlanner`(124)、`plan`(200)、`evaluateOne`(419)、`Plan`(160) | 0 | `src/main/java/dev/voidcore/upgrade/queue/QueuePlanner.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/QueueContext.java` | java | 269 | 22 | `QueueContext`(54)、`activeCraft`(252)、`activeCraft`(93)、`canAffordNow`(187) | 0 | `src/main/java/dev/voidcore/upgrade/queue/QueueContext.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/QueueBlockReason.java` | java | 241 | 20 | `MissingMaterials`(88)、`DisabledNode`(158)、`GlobalPause`(239)、`InvalidNode`(128) | 0 | `src/main/java/dev/voidcore/upgrade/queue/QueueBlockReason.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/QueueExecutor.java` | java | 214 | 21 | `QueueExecutor`(57)、`remove`(195)、`apply`(87)、`Result`(60) | 0 | `src/main/java/dev/voidcore/upgrade/queue/QueueExecutor.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/UpgradeQueueCodec.java` | java | 195 | 26 | `UpgradeQueueCodec`(47)、`decode`(127)、`encode`(92)、`decodeInto`(170) | 0 | `src/main/java/dev/voidcore/upgrade/queue/UpgradeQueueCodec.java:1` |
| `src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java` | java | 194 | 22 | `AutoResearch`(35)、`order`(95)、`Candidate`(56)、`AutoResearch`(37) | 0 | `src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java:1` |

**对外接口**

- 导出符号 279 个：`ActiveCraft`（`src/main/java/dev/voidcore/upgrade/queue/ActiveCraft.java`:69）、`amount`（`src/main/java/dev/voidcore/upgrade/queue/ActiveCraft.java`:55）、`AutoResearch`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:35）、`AutoResearch`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:37）、`Candidate`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:56）、`add`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:158）、`comparingInt`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:101）、`eraRank`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:53）、`isUnlocked`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:191）、`layer`（`src/main/java/dev/voidcore/upgrade/queue/AutoResearch.java`:54） 等 279 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/queue/craft`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/upgrade/net`、`src/test/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 2 / 6 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `docs/research` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `docs/research`，主要语言 markdown；证据：`docs/research/ARCH_RESEARCH.md:1`；文档：`docs/research/ARCH_RESEARCH.md`。
- **规模**：文件 10 个、LOC 4876、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `docs/research/ARCH_RESEARCH.md` | markdown | 769 | 0 | — | 0 | `docs/research/ARCH_RESEARCH.md:1` |
| `docs/research/COST_DATAFORM_RESEARCH.md` | markdown | 711 | 0 | — | 0 | `docs/research/COST_DATAFORM_RESEARCH.md:1` |
| `docs/research/UI_AUDIT.md` | markdown | 657 | 0 | — | 0 | `docs/research/UI_AUDIT.md:1` |
| `docs/research/REQUESTER_COMPARISON_REPORT.md` | markdown | 565 | 0 | — | 0 | `docs/research/REQUESTER_COMPARISON_REPORT.md:1` |
| `docs/research/ENERGY_ECONOMY_RESULTS.md` | markdown | 527 | 0 | — | 0 | `docs/research/ENERGY_ECONOMY_RESULTS.md:1` |
| `docs/research/FE_OUTPUT_DESIGN.md` | markdown | 481 | 0 | — | 0 | `docs/research/FE_OUTPUT_DESIGN.md:1` |
| `docs/research/V2_PREREQ_SOURCE_VERIFICATION.md` | markdown | 407 | 0 | — | 0 | `docs/research/V2_PREREQ_SOURCE_VERIFICATION.md:1` |
| `docs/research/REGISTRY_LIFECYCLE_TRACE.md` | markdown | 292 | 0 | — | 0 | `docs/research/REGISTRY_LIFECYCLE_TRACE.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | `docs/research/ARCH_RESEARCH.md`、`docs/research/COST_DATAFORM_RESEARCH.md`、`docs/research/ENERGY_ECONOMY_RESULTS.md`、`docs/research/FE_OUTPUT_DESIGN.md`、`docs/research/REGISTRY_LIFECYCLE_TRACE.md`、`docs/research/REGISTRY_RELOAD_EXPERIMENT.md`、`docs/research/REQUESTER_COMPARISON_REPORT.md`、`docs/research/TEST_CLASSPATH_PROBE_RESULT.md`、`docs/research/UI_AUDIT.md`、`docs/research/V2_PREREQ_SOURCE_VERIFICATION.md` | `docs/research/ARCH_RESEARCH.md:1` |

### `src/main/java/dev/voidcore/blockentity` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/blockentity`，主要语言 java；核心符号 `PowerCoreBlockEntity`、`tickServer`、`FeEnergyHandler`、`tickAutoResearch`、`FluidInputHandler`；证据：`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 2949、符号 379 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.blockentity；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java` | java | 2596 | 334 | `PowerCoreBlockEntity`(67)、`tickServer`(1207)、`tickAutoResearch`(724)、`loadTag`(1906) | 0 | `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java:1` |
| `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java` | java | 158 | 17 | `FeEnergyHandler`(26)、`extractEnergy`(98)、`roundTripClamp`(144)、`getEnergyStored`(72) | 0 | `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java:1` |
| `src/main/java/dev/voidcore/blockentity/FluidInputHandler.java` | java | 155 | 21 | `FluidInputHandler`(43)、`fill`(99)、`consumeInternal`(145)、`isFluidValid`(85) | 0 | `src/main/java/dev/voidcore/blockentity/FluidInputHandler.java:1` |
| `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java` | java | 40 | 7 | `ChemicalInputPort`(19)、`MB_PER_ITEM`(21)、`UNITS_PER_ITEM`(22)、`amountUnits`(25) | 0 | `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1` |

**对外接口**

- 导出符号 333 个：`ChemicalInputPort`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:19）、`amountUnits`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:25）、`capacityUnits`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:28）、`consumeInternal`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:39）、`get`（`src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java`:11）、`FeEnergyHandler`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:26）、`FeEnergyHandler`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:37）、`canExtract`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:15）、`canExtract`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:60）、`canReceive`（`src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java`:13） 等 333 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/command`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue`、`src/main/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 11 / 5 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `docs/plan` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `docs/plan`，主要语言 markdown；证据：`docs/plan/CONFLICTS.md:1`；文档：`docs/plan/CONFLICTS.md`。
- **规模**：文件 13 个、LOC 4700、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `docs/plan/PLAN_V2.md` | markdown | 1202 | 0 | — | 0 | `docs/plan/PLAN_V2.md:1` |
| `docs/plan/ROADMAP.md` | markdown | 445 | 0 | — | 0 | `docs/plan/ROADMAP.md:1` |
| `docs/plan/PHASE_2B_VM_VERIFICATION.md` | markdown | 429 | 0 | — | 0 | `docs/plan/PHASE_2B_VM_VERIFICATION.md:1` |
| `docs/plan/SYSTEM_VERIFICATION.md` | markdown | 360 | 0 | — | 0 | `docs/plan/SYSTEM_VERIFICATION.md:1` |
| `docs/plan/V2_TEST_DATA_INJECTION_PLAN.md` | markdown | 357 | 0 | — | 0 | `docs/plan/V2_TEST_DATA_INJECTION_PLAN.md:1` |
| `docs/plan/STATUS.md` | markdown | 354 | 0 | — | 0 | `docs/plan/STATUS.md:1` |
| `docs/plan/PHASE_2B_C_PLAN.md` | markdown | 313 | 0 | — | 0 | `docs/plan/PHASE_2B_C_PLAN.md:1` |
| `docs/plan/CONFLICTS.md` | markdown | 303 | 0 | — | 0 | `docs/plan/CONFLICTS.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | `docs/plan/CONFLICTS.md`、`docs/plan/DEV_SCRIPTS.md`、`docs/plan/HANDOFF_PARALLEL_MULTIBLOCK.md`、`docs/plan/PENDING_VERIFICATION.md`、`docs/plan/PHASE_2B_C_PLAN.md`、`docs/plan/PHASE_2B_RECOVERY_STRATEGY.md`、`docs/plan/PHASE_2B_VM_VERIFICATION.md`、`docs/plan/PLAN_V2.md`、`docs/plan/RISKS.md`、`docs/plan/ROADMAP.md`、`docs/plan/STATUS.md`、`docs/plan/SYSTEM_VERIFICATION.md`、`docs/plan/V2_TEST_DATA_INJECTION_PLAN.md` | `docs/plan/CONFLICTS.md:1` |

### `src/main/resources/data/voidcore/voidcore/upgrade_node` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/data/voidcore/voidcore/upgrade_node`，主要语言 json；证据：`src/main/resources/data/voidcore/voidcore/upgrade_node/ae_extract.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 143 个、LOC 4496、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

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

### `src/main/java/dev/voidcore/upgrade/net` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/net`，主要语言 java；核心符号 `QueueOpsHandler`、`UpgradeTreeSyncSender`、`UpgradeBuyRequestHandler`、`QueueWireMapper`、`NodeEffectWire`；证据：`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 13 个、LOC 2357、符号 353 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.net；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncPayload.java` | java | 469 | 73 | `encode`(235)、`decode`(188)、`decode`(313)、`encode`(349) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncPayload.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java` | java | 294 | 46 | `UpgradeTreeSyncSender`(94)、`buildCurrentPayloadPublic`(228)、`broadcastAfterPublish`(169)、`registerPayloads`(119) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/QueueOpsHandler.java` | java | 278 | 49 | `QueueOpsHandler`(37)、`handleAdd`(119)、`resolve`(234)、`registerPayloads`(49) | 0 | `src/main/java/dev/voidcore/upgrade/net/QueueOpsHandler.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler.java` | java | 253 | 40 | `UpgradeBuyRequestHandler`(57)、`resolveCore`(213)、`handle`(113)、`registerPayloads`(87) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestPayload.java` | java | 213 | 20 | `Result`(176)、`describe`(161)、`UpgradeBuyRequestPayload`(136)、`exampleIds`(205) | 0 | `src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestPayload.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/QueueWireMapper.java` | java | 207 | 26 | `QueueWireMapper`(33)、`describeReason`(152)、`describeAction`(183)、`describePause`(170) | 0 | `src/main/java/dev/voidcore/upgrade/net/QueueWireMapper.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/QueueItemWire.java` | java | 157 | 24 | `decode`(84)、`encode`(108)、`GapWire`(58)、`0`(40) | 0 | `src/main/java/dev/voidcore/upgrade/net/QueueItemWire.java:1` |
| `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java` | java | 102 | 18 | `NodeEffectWire`(30)、`readList`(91)、`write`(62)、`writeList`(82) | 0 | `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java:1` |

**对外接口**

- 导出符号 282 个：`NodeEffectWire`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:30）、`NodeEffectWire`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:32）、`add`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:98）、`asFriendly`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:23）、`read`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:74）、`readList`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:91）、`write`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:62）、`write`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:86）、`writeBoolean`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:66）、`writeDouble`（`src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java`:70） 等 282 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/queue`、`src/main/java/dev/voidcore/upgrade/queue/craft`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 3 / 9 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `.` — asset 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `.`，主要语言 text、markdown、python、json；核心符号 `cost`、`add`、`load`、`parents_of`、`layout`；证据：`.gitignore:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 20 个、LOC 3624、符号 31 个、入口文件 2 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `规划.txt` | text | 850 | 0 | — | 0 | `规划.txt:1` |
| `gen_tree.py` | python | 417 | 3 | `add`(69)、`cost`(93)、`eff`(80) | 0 | `gen_tree.py:1` |
| `diag_crossings.py` | python | 365 | 14 | `load`(20)、`parents_of`(39)、`layout`(200)、`main`(289) | 0 | `diag_crossings.py:1` |
| `gradlew` | text | 251 | 0 | — | 0 | `gradlew:1` |
| `diag_sensitivity.py` | python | 240 | 5 | `pava_layout`(23)、`trial`(199)、`near_only`(209)、`d4`(229) | 0 | `diag_sensitivity.py:1` |
| `build.gradle` | text | 192 | 0 | — | 0 | `build.gradle:1` |
| `render_layout.py` | python | 161 | 6 | `font`(52)、`seg_cross`(91)、`color_of`(76)、`o`(94) | 0 | `render_layout.py:1` |
| `dev-run.ps1` | text | 156 | 0 | — | 0 | `dev-run.ps1:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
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

### `src/main/java/dev/voidcore/logic` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/logic`，主要语言 java；核心符号 `Payments`、`CoreMath`、`UpgradeCost`、`UpgradeLevelData`、`UpgradeLevels`；证据：`src/main/java/dev/voidcore/logic/CoreLink.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 10 个、LOC 1902、符号 246 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.logic；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/logic/Payments.java` | java | 468 | 40 | `Payments`(32)、`payFromMe`(95)、`planInventoryPayment`(416)、`canPayFromMe`(188) | 0 | `src/main/java/dev/voidcore/logic/Payments.java:1` |
| `src/main/java/dev/voidcore/logic/CoreMath.java` | java | 340 | 43 | `CoreMath`(65)、`contactTarget`(268)、`riseStep`(307)、`clamp01`(334) | 0 | `src/main/java/dev/voidcore/logic/CoreMath.java:1` |
| `src/main/java/dev/voidcore/logic/CostEntry.java` | java | 315 | 55 | `toEntry`(154)、`expand`(108)、`decode`(289)、`encode`(303) | 0 | `src/main/java/dev/voidcore/logic/CostEntry.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeCost.java` | java | 203 | 25 | `UpgradeCost`(36)、`expandOne`(161)、`items`(121)、`describe`(185) | 0 | `src/main/java/dev/voidcore/logic/UpgradeCost.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeLevelData.java` | java | 177 | 21 | `UpgradeLevelData`(26)、`fromRawMap`(79)、`migrateLegacy`(108)、`setLevel`(142) | 0 | `src/main/java/dev/voidcore/logic/UpgradeLevelData.java:1` |
| `src/main/java/dev/voidcore/logic/UpgradeLevels.java` | java | 158 | 26 | `UpgradeLevels`(25)、`load`(124)、`asMap`(76)、`save`(106) | 0 | `src/main/java/dev/voidcore/logic/UpgradeLevels.java:1` |
| `src/main/java/dev/voidcore/logic/NodeIds.java` | java | 85 | 11 | `NodeIds`(30)、`idOf`(53)、`levelOf`(68)、`isUnlocked`(82) | 0 | `src/main/java/dev/voidcore/logic/NodeIds.java:1` |
| `src/main/java/dev/voidcore/logic/Upgrade.java` | java | 66 | 10 | `nextCost`(60)、`nameKey`(44)、`Upgrade`(28)、`principleKey`(51) | 0 | `src/main/java/dev/voidcore/logic/Upgrade.java:1` |

**对外接口**

- 导出符号 200 个：`CoreLink`（`src/main/java/dev/voidcore/logic/CoreLink.java`:22）、`apply`（`src/main/java/dev/voidcore/logic/CoreLink.java`:27）、`codec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:25）、`composite`（`src/main/java/dev/voidcore/logic/CoreLink.java`:20）、`fieldOf`（`src/main/java/dev/voidcore/logic/CoreLink.java`:26）、`streamCodec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:19）、`streamCodec`（`src/main/java/dev/voidcore/logic/CoreLink.java`:30）、`CoreMath`（`src/main/java/dev/voidcore/logic/CoreMath.java`:65）、`CoreMath`（`src/main/java/dev/voidcore/logic/CoreMath.java`:70）、`Result`（`src/main/java/dev/voidcore/logic/CoreMath.java`:117） 等 200 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/queue`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/modifier`、`src/test/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 11 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `docs/archive` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `docs/archive`，主要语言 markdown；证据：`docs/archive/AGENT_ROLES.md:1`；文档：`docs/archive/AGENT_ROLES.md`。
- **规模**：文件 10 个、LOC 3069、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `docs/archive/PLAN.md` | markdown | 1046 | 0 | — | 0 | `docs/archive/PLAN.md:1` |
| `docs/archive/SIDE_CONFIG_DESIGN.md` | markdown | 561 | 0 | — | 0 | `docs/archive/SIDE_CONFIG_DESIGN.md:1` |
| `docs/archive/IMPL_BRIEF.md` | markdown | 449 | 0 | — | 0 | `docs/archive/IMPL_BRIEF.md:1` |
| `docs/archive/PHASE1_LAYOUT_OPTIMIZATION.md` | markdown | 255 | 0 | — | 0 | `docs/archive/PHASE1_LAYOUT_OPTIMIZATION.md:1` |
| `docs/archive/DAG_SAMPLE_9NODES.md` | markdown | 237 | 0 | — | 0 | `docs/archive/DAG_SAMPLE_9NODES.md:1` |
| `docs/archive/PHASE3_MIGRATION_DESIGN.md` | markdown | 144 | 0 | — | 0 | `docs/archive/PHASE3_MIGRATION_DESIGN.md:1` |
| `docs/archive/MATERIAL_ECONOMY_PROFILE.md` | markdown | 122 | 0 | — | 0 | `docs/archive/MATERIAL_ECONOMY_PROFILE.md:1` |
| `docs/archive/NOTES.md` | markdown | 91 | 0 | — | 0 | `docs/archive/NOTES.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | `docs/archive/AGENT_ROLES.md`、`docs/archive/CONTACT_RATE_REVISION.md`、`docs/archive/DAG_SAMPLE_9NODES.md`、`docs/archive/IMPL_BRIEF.md`、`docs/archive/MATERIAL_ECONOMY_PROFILE.md`、`docs/archive/NOTES.md`、`docs/archive/PHASE1_LAYOUT_OPTIMIZATION.md`、`docs/archive/PHASE3_MIGRATION_DESIGN.md`、`docs/archive/PLAN.md`、`docs/archive/SIDE_CONFIG_DESIGN.md` | `docs/archive/AGENT_ROLES.md:1` |

### `docs/reports` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `docs/reports`，主要语言 markdown；证据：`docs/reports/CLIENT_SYNC_REPORT.md:1`；文档：`docs/reports/CLIENT_SYNC_REPORT.md`。
- **规模**：文件 8 个、LOC 2643、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `docs/reports/VERIFICATION.md` | markdown | 579 | 0 | — | 0 | `docs/reports/VERIFICATION.md:1` |
| `docs/reports/UPGRADE_COST_AUDIT.md` | markdown | 437 | 0 | — | 0 | `docs/reports/UPGRADE_COST_AUDIT.md:1` |
| `docs/reports/PROJECT_AUDIT.md` | markdown | 385 | 0 | — | 0 | `docs/reports/PROJECT_AUDIT.md:1` |
| `docs/reports/UPGRADE_TREE_MIGRATION_ANALYSIS.md` | markdown | 344 | 0 | — | 0 | `docs/reports/UPGRADE_TREE_MIGRATION_ANALYSIS.md:1` |
| `docs/reports/COST_DATAFICATION_REPORT.md` | markdown | 261 | 0 | — | 0 | `docs/reports/COST_DATAFICATION_REPORT.md:1` |
| `docs/reports/M2_001_REPORT.md` | markdown | 241 | 0 | — | 0 | `docs/reports/M2_001_REPORT.md:1` |
| `docs/reports/REVIEW_M2_002.md` | markdown | 201 | 0 | — | 0 | `docs/reports/REVIEW_M2_002.md:1` |
| `docs/reports/CLIENT_SYNC_REPORT.md` | markdown | 195 | 0 | — | 0 | `docs/reports/CLIENT_SYNC_REPORT.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | `docs/reports/CLIENT_SYNC_REPORT.md`、`docs/reports/COST_DATAFICATION_REPORT.md`、`docs/reports/M2_001_REPORT.md`、`docs/reports/PROJECT_AUDIT.md`、`docs/reports/REVIEW_M2_002.md`、`docs/reports/UPGRADE_COST_AUDIT.md`、`docs/reports/UPGRADE_TREE_MIGRATION_ANALYSIS.md`、`docs/reports/VERIFICATION.md` | `docs/reports/CLIENT_SYNC_REPORT.md:1` |

### `src/test/java/dev/voidcore/upgrade/layout` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/layout`，主要语言 java；核心符号 `TreeLayoutTest`、`TreeLayoutCacheTest`、`LayoutDumpTest`、`dump`、`OrderOptimization`；证据：`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 4 个、LOC 1146、符号 289 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.layout

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/layout/TreeLayoutTest.java` | java | 559 | 145 | `TreeLayoutTest`(30)、`OrderOptimization`(447)、`NoOverlap`(115)、`Basics`(46) | 0 | `src/test/java/dev/voidcore/upgrade/layout/TreeLayoutTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/layout/TreeLayoutCacheTest.java` | java | 253 | 71 | `TreeLayoutCacheTest`(26)、`AsyncRequest`(156)、`Keying`(39)、`PeekAndInvalidate`(107) | 0 | `src/test/java/dev/voidcore/upgrade/layout/TreeLayoutCacheTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java` | java | 221 | 44 | `LayoutDumpTest`(28)、`dump`(41)、`intField`(159)、`stringArray`(198) | 0 | `src/test/java/dev/voidcore/upgrade/layout/LayoutDumpTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java` | java | 113 | 29 | `FitZoomInvariantTest`(26)、`alwaysWithinWheelRange`(51)、`degenerateBoxes`(81)、`mismatchedLimitsBreakInvariant`(103) | 0 | `src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java:1` |

**对外接口**

- 导出符号 281 个：`FitZoomInvariantTest`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:26）、`alwaysWithinWheelRange`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:51）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:68）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:75）、`assertEquals`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:82）、`assertNotEquals`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:110）、`assertTrue`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:108）、`assertTrue`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:44）、`assertTrue`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:46）、`assertTrue`（`src/test/java/dev/voidcore/upgrade/layout/FitZoomInvariantTest.java`:58） 等 281 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/layout` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/layout`，主要语言 java；核心符号 `TreeLayout`、`TreeLayoutCache`、`compute`、`isotonicShift`、`key`；证据：`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 1013、符号 202 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.layout；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java` | java | 798 | 166 | `TreeLayout`(43)、`compute`(151)、`isotonicShift`(732)、`nextDouble`(520) | 0 | `src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java:1` |
| `src/main/java/dev/voidcore/upgrade/layout/TreeLayoutCache.java` | java | 215 | 36 | `TreeLayoutCache`(49)、`key`(104)、`Entry`(52)、`peek`(129) | 0 | `src/main/java/dev/voidcore/upgrade/layout/TreeLayoutCache.java:1` |

**对外接口**

- 导出符号 75 个：`NodeSpec`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:57）、`Pos`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:65）、`Result`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:75）、`TreeLayout`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:141）、`TreeLayout`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:43）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:234）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:359）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:385）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:396）、`add`（`src/main/java/dev/voidcore/upgrade/layout/TreeLayout.java`:678） 等 75 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/menu` — source 模块（风险 medium）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/menu`，主要语言 java；核心符号 `PowerCoreMenu`、`UpgradeTreeMenu`、`CoreData`、`BitPacking`、`clickMenuButton`；证据：`src/main/java/dev/voidcore/menu/BitPacking.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 3 个、LOC 1203、符号 161 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.menu；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/menu/PowerCoreMenu.java` | java | 593 | 88 | `PowerCoreMenu`(44)、`CoreData`(530)、`clickMenuButton`(382)、`quickMoveStack`(472) | 0 | `src/main/java/dev/voidcore/menu/PowerCoreMenu.java:1` |
| `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java` | java | 531 | 65 | `UpgradeTreeMenu`(81)、`get`(434)、`stillValid`(503)、`readSide`(229) | 0 | `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java:1` |
| `src/main/java/dev/voidcore/menu/BitPacking.java` | java | 79 | 8 | `BitPacking`(26)、`checkBit`(63)、`pack`(42)、`bitOf`(76) | 0 | `src/main/java/dev/voidcore/menu/BitPacking.java:1` |

**对外接口**

- 导出符号 95 个：`BitPacking`（`src/main/java/dev/voidcore/menu/BitPacking.java`:26）、`BitPacking`（`src/main/java/dev/voidcore/menu/BitPacking.java`:31）、`bitOf`（`src/main/java/dev/voidcore/menu/BitPacking.java`:76）、`checkBit`（`src/main/java/dev/voidcore/menu/BitPacking.java`:63）、`pack`（`src/main/java/dev/voidcore/menu/BitPacking.java`:42）、`slotOf`（`src/main/java/dev/voidcore/menu/BitPacking.java`:71）、`unpack`（`src/main/java/dev/voidcore/menu/BitPacking.java`:58）、`CoreData`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:530）、`CoreData`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:534）、`PowerCoreMenu`（`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`:177） 等 95 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/server` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 5 / 5 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/command` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/command`，主要语言 java；核心符号 `VoidCoreCommands`、`inspect`、`acknowledgeOrphan`、`retryRecovery`、`removeFromQueue`；证据：`src/main/java/dev/voidcore/command/VoidCoreCommands.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 1 个、LOC 781、符号 158 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.command；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/command/VoidCoreCommands.java` | java | 781 | 158 | `VoidCoreCommands`(50)、`inspect`(369)、`acknowledgeOrphan`(688)、`retryRecovery`(611) | 0 | `src/main/java/dev/voidcore/command/VoidCoreCommands.java:1` |

**对外接口**

- 导出符号 154 个：`VoidCoreCommands`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:50）、`VoidCoreCommands`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:52）、`acknowledgeOrphan`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:688）、`addListener`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:57）、`addToQueue`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:172）、`append`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:561）、`append`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:565）、`append`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:567）、`audit`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:718）、`audit`（`src/main/java/dev/voidcore/command/VoidCoreCommands.java`:725） 等 154 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/test/java/dev/voidcore/upgrade/client` — test 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/test/java/dev/voidcore/upgrade/client`，主要语言 java；核心符号 `ClientTreeStateTest`、`QueuePanelGeometryTest`、`HeightGrowth`、`HeightRowConsistency`、`ButtonPositions`；证据：`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 602、符号 182 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.client

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java` | java | 302 | 112 | `ClientTreeStateTest`(23)、`VersionRule`(58)、`ChangeNotification`(227)、`Reset`(158) | 0 | `src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java:1` |
| `src/test/java/dev/voidcore/upgrade/client/QueuePanelGeometryTest.java` | java | 300 | 70 | `QueuePanelGeometryTest`(28)、`HeightGrowth`(78)、`HeightRowConsistency`(156)、`ButtonPositions`(233) | 0 | `src/test/java/dev/voidcore/upgrade/client/QueuePanelGeometryTest.java:1` |

**对外接口**

- 导出符号 179 个：`ChangeNotification`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:227）、`ClientTreeStateTest`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:23）、`Consistency`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:276）、`Immutability`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:198）、`Initial`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:42）、`Reset`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:158）、`Unavailable`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:121）、`VersionRule`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:58）、`accept`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:106）、`accept`（`src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java`:107） 等 179 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore` — source 模块（风险 high）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore`，主要语言 java；核心符号 `VoidCoreConfig`、`Params`、`VoidCore`、`VoidCore`、`Mutable`；证据：`src/main/java/dev/voidcore/VoidCore.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 596、符号 119 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/VoidCoreConfig.java` | java | 433 | 85 | `VoidCoreConfig`(33)、`Params`(205)、`Mutable`(319)、`from`(352) | 0 | `src/main/java/dev/voidcore/VoidCoreConfig.java:1` |
| `src/main/java/dev/voidcore/VoidCore.java` | java | 163 | 34 | `VoidCore`(36)、`VoidCore`(49)、`addListener`(99)、`addListener`(89) | 0 | `src/main/java/dev/voidcore/VoidCore.java:1` |

**对外接口**

- 导出符号 96 个：`VoidCore`（`src/main/java/dev/voidcore/VoidCore.java`:36）、`VoidCore`（`src/main/java/dev/voidcore/VoidCore.java`:49）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:126）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:127）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:132）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:138）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:142）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:149）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:60）、`addListener`（`src/main/java/dev/voidcore/VoidCore.java`:64） 等 96 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/command`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue`、`src/main/java/dev/voidcore/upgrade/queue/craft`、`src/main/java/dev/voidcore/upgrade/server`、`src/test/java/dev/voidcore/logic`、`src/test/java/dev/voidcore/modifier` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 17 / 4 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/upgrade/client` — source 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/java/dev/voidcore/upgrade/client`，主要语言 java；核心符号 `ClientTreeState`、`ClientUpgradeTreeSnapshot`、`QueuePanelGeometry`、`ClientQueueState`、`ClientTreeLifecycle`；证据：`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 5 个、LOC 726、符号 90 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：package: dev.voidcore.upgrade.client；该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java` | java | 265 | 31 | `ClientTreeState`(55)、`accept`(154)、`markUnavailable`(188)、`Status`(58) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java:1` |
| `src/main/java/dev/voidcore/upgrade/client/ClientUpgradeTreeSnapshot.java` | java | 169 | 19 | `ClientUpgradeTreeSnapshot`(42)、`ClientUpgradeTreeSnapshot`(102)、`of`(81)、`getNode`(136) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientUpgradeTreeSnapshot.java:1` |
| `src/main/java/dev/voidcore/upgrade/client/QueuePanelGeometry.java` | java | 152 | 20 | `QueuePanelGeometry`(27)、`height`(77)、`visibleRows`(106)、`inButton`(141) | 0 | `src/main/java/dev/voidcore/upgrade/client/QueuePanelGeometry.java:1` |
| `src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java` | java | 81 | 11 | `ClientQueueState`(27)、`accept`(66)、`Snapshot`(49)、`clear`(78) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java:1` |
| `src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java` | java | 59 | 9 | `ClientTreeLifecycle`(27)、`onLoggingIn`(53)、`onLoggingOut`(40)、`ClientTreeLifecycle`(29) | 0 | `src/main/java/dev/voidcore/upgrade/client/ClientTreeLifecycle.java:1` |

**对外接口**

- 导出符号 77 个：`ClientQueueState`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:27）、`ClientQueueState`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:57）、`Snapshot`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:30）、`Snapshot`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:49）、`accept`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:66）、`clear`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:78）、`empty`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:39）、`set`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:68）、`set`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:79）、`snapshot`（`src/main/java/dev/voidcore/upgrade/client/ClientQueueState.java`:73） 等 77 个

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 2 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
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

### `src/main/resources/assets/voidcore/lang` — config 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `src/main/resources/assets/voidcore/lang`，主要语言 json；证据：`src/main/resources/assets/voidcore/lang/en_us.json:1`；文档：未发现（未验证是否存在隐含约定）。
- **规模**：文件 2 个、LOC 738、符号 0 个。来自 IR 模块记录（project-compass.json:modules）

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `src/main/resources/assets/voidcore/lang/en_us.json` | json | 369 | 0 | — | 0 | `src/main/resources/assets/voidcore/lang/en_us.json:1` |
| `src/main/resources/assets/voidcore/lang/zh_cn.json` | json | 369 | 0 | — | 0 | `src/main/resources/assets/voidcore/lang/zh_cn.json:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | 未发现指向该模块的文档 | （数据不足） |

### `src/main/java/dev/voidcore/parts` — source 模块（风险 medium）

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
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/item`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 3 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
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
| 被依赖（dependedOnBy） | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue` | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 4 / 3 | 来自依赖图谱（project-compass.json:graph.stats） |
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

### `docs` — docs 模块（风险 low）

- **职责（由符号与文档证据归纳）**：目录 `docs`，主要语言 markdown；证据：`docs/INDEX.md:1`；文档：`docs/INDEX.md`。
- **规模**：文件 1 个、LOC 252、符号 0 个。来自 IR 模块记录（project-compass.json:modules）
- **模块备注**：该模块没有测试文件

**关键文件与符号**

| 文件 | 语言 | LOC | 符号数 | 代表符号（行号） | TODO | 证据 |
| --- | --- | --- | --- | --- | --- | --- |
| `docs/INDEX.md` | markdown | 252 | 0 | — | 0 | `docs/INDEX.md:1` |

**对外接口**

- 未发现导出符号或路由（该模块可能只提供内部实现或静态资源）。

**依赖与被依赖**

| 关系 | 目标 | 来源（聚合）/ 证据（文件级） |
| --- | --- | --- |
| 依赖（dependsOn） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 被依赖（dependedOnBy） | 无记录 | 来自 IR 模块记录（project-compass.json:modules） |
| 入度 / 出度 | 0 / 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| 文档证据 | `docs/INDEX.md`、`docs/archive/AGENT_ROLES.md`、`docs/archive/CONTACT_RATE_REVISION.md`、`docs/archive/DAG_SAMPLE_9NODES.md`、`docs/archive/IMPL_BRIEF.md`、`docs/archive/MATERIAL_ECONOMY_PROFILE.md`、`docs/archive/NOTES.md`、`docs/archive/PHASE1_LAYOUT_OPTIMIZATION.md`、`docs/archive/PHASE3_MIGRATION_DESIGN.md`、`docs/archive/PLAN.md`、`docs/archive/SIDE_CONFIG_DESIGN.md`、`docs/design/ARCH_DECISIONS.md`、`docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md`、`docs/design/CONTACT_MODEL.md`、`docs/design/ENERGY_ECONOMY_MODEL.md`、`docs/design/FACTOR_SPEC.md`、`docs/design/MODIFIER_ARCHITECTURE.md`、`docs/design/POWER_CALCULATION_MODEL.md`、`docs/design/PREREQUISITE_MODEL.md`、`docs/design/QUEUE_GUI_DESIGN.md`、`docs/design/RULE_COMPONENTS_DESIGN.md`、`docs/design/SAVE_MIGRATION_CONTRACT.md`、`docs/design/TERMINAL_ARCHITECTURE.md`、`docs/design/UI_LAYOUT_CONTRACT.md`、`docs/design/UI_SPEC.md`、`docs/design/UPGRADE_CONTENT_API.md`、`docs/design/UPGRADE_COST_DESIGN.md`、`docs/design/UPGRADE_TREE_GRAPH_DESIGN.md`、`docs/plan/CONFLICTS.md`、`docs/plan/DEV_SCRIPTS.md`、`docs/plan/HANDOFF_PARALLEL_MULTIBLOCK.md`、`docs/plan/PENDING_VERIFICATION.md`、`docs/plan/PHASE_2B_C_PLAN.md`、`docs/plan/PHASE_2B_RECOVERY_STRATEGY.md`、`docs/plan/PHASE_2B_VM_VERIFICATION.md`、`docs/plan/PLAN_V2.md`、`docs/plan/RISKS.md`、`docs/plan/ROADMAP.md`、`docs/plan/STATUS.md`、`docs/plan/SYSTEM_VERIFICATION.md`、`docs/plan/V2_TEST_DATA_INJECTION_PLAN.md`、`docs/reports/CLIENT_SYNC_REPORT.md`、`docs/reports/COST_DATAFICATION_REPORT.md`、`docs/reports/M2_001_REPORT.md`、`docs/reports/PROJECT_AUDIT.md`、`docs/reports/REVIEW_M2_002.md`、`docs/reports/UPGRADE_COST_AUDIT.md`、`docs/reports/UPGRADE_TREE_MIGRATION_ANALYSIS.md`、`docs/reports/VERIFICATION.md`、`docs/research/ARCH_RESEARCH.md`、`docs/research/COST_DATAFORM_RESEARCH.md`、`docs/research/ENERGY_ECONOMY_RESULTS.md`、`docs/research/FE_OUTPUT_DESIGN.md`、`docs/research/REGISTRY_LIFECYCLE_TRACE.md`、`docs/research/REGISTRY_RELOAD_EXPERIMENT.md`、`docs/research/REQUESTER_COMPARISON_REPORT.md`、`docs/research/TEST_CLASSPATH_PROBE_RESULT.md`、`docs/research/UI_AUDIT.md`、`docs/research/V2_PREREQ_SOURCE_VERIFICATION.md` | `docs/INDEX.md:1` |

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

> 只展开前 40 个模块，其余 13 个模块的清单见第 2 节与 `project-compass.json`。

## 4. 未归属文件清单

全部 435 个文件都归属到已知模块，没有未归属文件。
