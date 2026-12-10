# ARCHITECTURE · void-core 架构说明

> **生成时间**：2026-11-30T12:39:51.724Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 53 / 文件 435 / 符号 10010 / 路由 0；流程 14 条；扫描告警 2 条。

## 1. 分层架构总览

```mermaid
flowchart TD
  %% 分层架构图：节点 53 个 / 边 86 条，本次绘制 40 个节点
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

| 层（kind） | 模块数 | 文件数 | LOC | 符号数 | 数据来源 |
| --- | --- | --- | --- | --- | --- |
| source | 21 | 130 | 36164 | 4714 | 来自 IR 模块记录（project-compass.json:modules） |
| test | 10 | 58 | 18861 | 5265 | 来自 IR 模块记录（project-compass.json:modules） |
| config | 10 | 161 | 5407 | 0 | 来自 IR 模块记录（project-compass.json:modules） |
| docs | 6 | 59 | 22611 | 0 | 来自 IR 模块记录（project-compass.json:modules） |
| asset | 6 | 27 | 3842 | 31 | 来自 IR 模块记录（project-compass.json:modules） |

## 2. 模块依赖表

| 模块 | kind | 入度 | 出度 | 在环上 | 风险 | 依赖 | 被依赖 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore` | source | 17 | 4 | 是 | high | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net` | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/command`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/logic` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/blockentity` | source | 11 | 5 | 是 | high | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/command`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/logic` | source | 11 | 3 | 是 | high | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/modifier` | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/registry` | source | 5 | 8 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/item` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade` | source | 10 | 3 | 是 | high | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/net` | source | 3 | 9 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/upgrade` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu` | source | 5 | 5 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/server` | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/client` | source | 0 | 8 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/queue` | source | 2 | 6 | 是 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/queue/craft` | `src/main/java/dev/voidcore/upgrade/net`、`src/test/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/queue/craft` | source | 4 | 3 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/parts` | `src/main/java/dev/voidcore/command`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue`、`src/test/java/dev/voidcore/upgrade/queue` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/server` | source | 4 | 3 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/upgrade/net`、`src/main/java/dev/voidcore/upgrade/queue` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/modifier` | source | 5 | 1 | 是 | medium | `src/main/java/dev/voidcore` | `src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net`、`src/test/java/dev/voidcore/logic`、`src/test/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/parts` | source | 3 | 3 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu` | `src/main/java/dev/voidcore/item`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/queue/craft` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/client` | source | 2 | 3 | 是 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net` | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/block` | source | 1 | 3 | 是 | low | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu` | `src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/compat/mekanism` | source | 2 | 2 | 是 | low | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic` | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/command` | source | 0 | 3 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/upgrade/queue/craft` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/modifier` | test | 0 | 3 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/event` | source | 0 | 2 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/registry` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/item` | source | 1 | 1 | 是 | low | `src/main/java/dev/voidcore/parts` | `src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/logic` | test | 0 | 2 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/modifier` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade` | test | 0 | 2 | 否 | low | `src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/client` | test | 0 | 1 | 否 | low | `src/main/java/dev/voidcore/upgrade` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/net` | test | 0 | 1 | 否 | low | `src/main/java/dev/voidcore/upgrade` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/queue` | test | 0 | 1 | 否 | low | `src/main/java/dev/voidcore/upgrade/queue/craft` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/queue/craft` | test | 0 | 1 | 否 | low | `src/main/java/dev/voidcore/upgrade/queue` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `.` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `.run` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `docs` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `docs/archive` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `docs/design` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `docs/plan` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `docs/reports` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `docs/research` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `gradle/wrapper` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/layout` | source | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/META-INF` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/assets/voidcore/blockstates` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/assets/voidcore/lang` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/assets/voidcore/models/block` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/assets/voidcore/models/item` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/assets/voidcore/models/part` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/data/minecraft/tags/block/mineable` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/data/voidcore/loot_table/blocks` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/data/voidcore/recipe` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/data/voidcore/tags/item` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/resources/data/voidcore/voidcore/upgrade_node` | config | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/menu` | test | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/parts` | test | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/layout` | test | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `tools` | source | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `tools/data` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |

## 3. 关键设计决策与约束

- **代码按模块 kind 分层**：asset 6 个、docs 6 个、source 21 个、config 10 个、test 10 个。来自 IR 模块记录（project-compass.json:modules）（由 Module.kind 统计得出，非人工声明）
- **入口形态**：diag_crossings.py（cli）、measure_tree.py（cli）、tools/CheckMekanismIsolation.java（main）、tools/crosscheck_validators.py（cli）、tools/fix_doc_refs.py（cli）。入口文件证据：`diag_crossings.py:1`
- **依赖管理**：由清单 `build.gradle:1` 声明（直接依赖 0 个、开发依赖 0 个，来自扫描画像（.project-compass/scan.json））
- **测试策略**：框架 JUnit、unittest，测试文件 60 个（来自扫描画像（.project-compass/scan.json））。框架证据：`src/test/java/dev/voidcore/logic/CoreMathTest.java:5`

## 4. 循环依赖与高风险模块

检出 1 处循环依赖（按模块 id 列出，最多展示 10 处；来自依赖图谱（project-compass.json:graph.stats））：

| # | 环路径 | 涉及模块数 | 数据来源 |
| --- | --- | --- | --- |
| 1 | `src/main/java/dev/voidcore` → `src/main/java/dev/voidcore/block` → `src/main/java/dev/voidcore/blockentity` → `src/main/java/dev/voidcore/compat/mekanism` → `src/main/java/dev/voidcore/item` → `src/main/java/dev/voidcore/logic` → `src/main/java/dev/voidcore/menu` → `src/main/java/dev/voidcore/modifier` → `src/main/java/dev/voidcore/parts` → `src/main/java/dev/voidcore/registry` → `src/main/java/dev/voidcore/upgrade` → `src/main/java/dev/voidcore/upgrade/client` → `src/main/java/dev/voidcore/upgrade/net` → `src/main/java/dev/voidcore/upgrade/queue` → `src/main/java/dev/voidcore/upgrade/queue/craft` → `src/main/java/dev/voidcore/upgrade/server` | 16 | 来自依赖图谱（project-compass.json:graph.stats） |

高风险模块（来自依赖图谱（project-compass.json:graph.stats））：

| 模块 | score | 原因 | 数据来源 |
| --- | --- | --- | --- |
| `src/main/java/dev/voidcore/blockentity` | 10 | 被 11 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（375/601）；该模块没有测试文件；模块规模偏大（2949 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore` | 9 | 被 17 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（149/162）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu` | 8 | 被 5 个模块依赖；位于依赖环上；未解析调用占比高（111/162）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/registry` | 8 | 被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade` | 8 | 被 10 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件；模块规模偏大（4204 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/logic` | 7 | 被 11 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/net` | 7 | 位于依赖环上；未解析调用占比高（355/523）；该模块没有测试文件；模块规模偏大（2357 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/queue` | 7 | 位于依赖环上；未解析调用占比高（278/444）；该模块没有测试文件；模块规模偏大（3652 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/queue/craft` | 7 | 位于依赖环上；未解析调用占比高（473/769）；该模块没有测试文件；模块规模偏大（3679 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/item` | 6 | 位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/modifier` | 6 | 被 5 个模块依赖；位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/parts` | 6 | 位于依赖环上；未解析调用占比高（35/58）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/block` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/compat/mekanism` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/client` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/server` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/command` | 3 | 未解析调用占比高（207/278）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/event` | 3 | 未解析调用占比高（55/79）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/layout` | 3 | 未解析调用占比高（146/236）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/modifier` | 3 | 未解析调用占比高（1419/1874）；模块规模偏大（3465 行） | 来自依赖图谱（project-compass.json:graph.stats） |

枢纽节点（被依赖最多，改动影响面最大；来自依赖图谱（project-compass.json:graph.stats））：

| 节点（文件/模块 id） | 入度 | 出度 | 数据来源 |
| --- | --- | --- | --- |
| `src/main/java/dev/voidcore/VoidCore.java` | 26 | 11 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java` | 17 | 16 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/UpgradeNode.java` | 13 | 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/VoidCoreConfig.java` | 9 | 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/logic/NodeIds.java` | 7 | 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java` | 5 | 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu/PowerCoreMenu.java` | 4 | 7 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java` | 4 | 6 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/registry/ModItems.java` | 4 | 4 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java` | 4 | 1 | 来自依赖图谱（project-compass.json:graph.stats） |

## 5. 外部依赖与运行时形态

### 重点外部依赖

**数据不足**：profile.deps.notable 为空（原因：未读取到依赖清单，或项目没有第三方依赖）。

替代做法：
1. 确认清单文件是否存在且被扫描
2. 查看 profile.ecosystems 是否为空

### 依赖与运行时形态

**依赖与配置规模（聚合）**

| 维度 | 值 | 数据来源 |
| --- | --- | --- |
| 直接依赖 | 数据不足 | 来自扫描画像（.project-compass/scan.json）；清单文件 `build.gradle:1` |
| 开发依赖 | 0 个 | 来自扫描画像（.project-compass/scan.json）；清单文件 `build.gradle:1` |
| 配置与文档 | configs 1 个 / docs 60 篇 | 来自扫描画像（.project-compass/scan.json） |

**运行时与交付清单（文件级）**

| 维度 | 值 | 文件证据 |
| --- | --- | --- |
| 容器 | 未发现容器定义 | （数据不足） |
| CI | 未发现 CI 配置 | （数据不足） |
| IaC | 未发现 IaC | （数据不足） |
| 入口 | `diag_crossings.py`(cli)、`measure_tree.py`(cli)、`tools/CheckMekanismIsolation.java`(main)、`tools/crosscheck_validators.py`(cli)、`tools/fix_doc_refs.py`(cli)、`tools/gen_textures.py`(cli)、`tools/reclassify_docs.py`(cli)、`tools/render_dag_sample.py`(cli)、`tools/render_energy_charts.py`(cli)、`tools/render_gui_preview.py`(cli)、`tools/render_texture_preview.py`(cli)、`tools/render_topology.py`(cli)、`tools/render_tree_design.py`(cli)、`tools/simulate_contact_log.py`(cli)、`tools/simulate_energy_economy.py`(cli)、`tools/stage_c_balance.py`(cli)、`tools/validate_dag_sample.py`(cli)、`tools/verify_slot_recipe.py`(cli) | `diag_crossings.py:1` |

## 6. 文件级依赖（前 40 个连接度最高的文件）

```mermaid
flowchart TD
  %% 文件依赖图：节点 435 个 / 边 191 条，本次绘制 40 个节点
  n0["src/main/java/dev/voidcore/VoidCore.java · 163 行 · 34 符号"]
  n1["src/main/java/dev/voidcore/VoidCoreConfig.java · 433 行 · 85 符号"]
  n2["src/main/java/dev/voidcore/block/PowerCoreBlock.java · 172 行 · …"]
  n3["src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.jav…"]
  n4["src/main/java/dev/voidcore/client/PowerCoreScreen.java · 780 行 …"]
  n5["src/main/java/dev/voidcore/client/UpgradeTreeScreen.java · 1665…"]
  n6["src/main/java/dev/voidcore/command/VoidCoreCommands.java · 781 …"]
  n7["src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHand…"]
  n8["src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java …"]
  n9["src/main/java/dev/voidcore/logic/CoreMath.java · 340 行 · 43 符号"]
  n10["src/main/java/dev/voidcore/logic/NodeIds.java · 85 行 · 11 符号"]
  n11["src/main/java/dev/voidcore/logic/Payments.java · 468 行 · 40 符号"]
  n12["src/main/java/dev/voidcore/logic/Upgrade.java · 66 行 · 10 符号"]
  n13["src/main/java/dev/voidcore/logic/UpgradeCost.java · 203 行 · 25 …"]
  n14["src/main/java/dev/voidcore/menu/PowerCoreMenu.java · 593 行 · 88…"]
  n15["src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java · 531 行 · …"]
  n16["src/main/java/dev/voidcore/modifier/CalculationContext.java · 3…"]
  n17["src/main/java/dev/voidcore/modifier/NodeEffect.java · 186 行 · 2…"]
  n18["src/main/java/dev/voidcore/parts/VoidTerminalPart.java · 391 行 …"]
  n19["src/main/java/dev/voidcore/registry/ModBlockEntities.java · 23 …"]
  n20["src/main/java/dev/voidcore/registry/ModBlocks.java · 44 行 · 14 …"]
  n21["src/main/java/dev/voidcore/registry/ModCapabilities.java · 101 …"]
  n22["src/main/java/dev/voidcore/registry/ModDataComponents.java · 31…"]
  n23["src/main/java/dev/voidcore/registry/ModItems.java · 93 行 · 18 符号"]
  n24["src/main/java/dev/voidcore/registry/ModMenus.java · 57 行 · 14 符号"]
  n25["src/main/java/dev/voidcore/upgrade/UpgradeNode.java · 530 行 · 7…"]
  n26["src/main/java/dev/voidcore/upgrade/UpgradePlayerState.java · 24…"]
  n27["src/main/java/dev/voidcore/upgrade/UpgradeTreeHolder.java · 179…"]
  n28["src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java · 3…"]
  n29["src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java …"]
  n30["src/main/java/dev/voidcore/upgrade/net/QueueOpsHandler.java · 2…"]
  n31["src/main/java/dev/voidcore/upgrade/net/QueueWireMapper.java · 2…"]
  n32["src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler…"]
  n33["src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncHandler.j…"]
  n34["src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.ja…"]
  n35["src/main/java/dev/voidcore/upgrade/queue/CoreQueueContext.java …"]
  n36["src/main/java/dev/voidcore/upgrade/queue/craft/CoreAccessServic…"]
  n37["src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.j…"]
  n38["src/test/java/dev/voidcore/modifier/Phase0RegressionTest.java ·…"]
  n39["src/test/java/dev/voidcore/upgrade/SinglePurchaseTest.java · 21…"]
  n0 -->|1| n3
  n0 -->|1| n19
  n0 -->|1| n20
  n0 -->|1| n21
  n0 -->|1| n22
  n0 -->|1| n23
  n0 -->|1| n24
  n0 -->|1| n27
  n0 -->|1| n34
  n2 -->|1| n3
  n2 -->|1| n14
  n3 -->|1| n0
  n3 -->|1| n1
  n3 -->|1| n9
  n3 -->|1| n10
  n3 -->|1| n11
  n3 -->|1| n12
  n3 -->|1| n13
  n3 -->|1| n19
  n3 -->|1| n23
  n3 -->|1| n25
  n3 -->|1| n26
  n3 -->|1| n28
  n3 -->|1| n37
  n4 -->|1| n0
  n4 -->|1| n8
  n4 -->|1| n10
  n4 -->|1| n12
  n4 -->|1| n13
  n4 -->|1| n14
  n4 -->|1| n29
  n5 -->|1| n0
  n5 -->|1| n15
  n5 -->|1| n25
  n5 -->|1| n26
  n5 -->|1| n29
  n6 -->|1| n0
  n6 -->|1| n3
  n6 -->|1| n36
  n7 -->|1| n3
  n7 -->|1| n10
  n8 -->|1| n3
  n9 -->|1| n16
  n10 -->|1| n0
  n11 -->|1| n0
  n11 -->|1| n3
  n14 -->|1| n1
  n14 -->|1| n3
  n14 -->|1| n10
  n14 -->|1| n20
  n14 -->|1| n23
  n14 -->|1| n24
  n14 -->|1| n37
  n15 -->|1| n3
  n16 -->|1| n1
  n18 -->|1| n0
  n18 -->|1| n3
  n18 -->|1| n15
  n19 -->|1| n0
  n19 -->|1| n3
  n20 -->|1| n0
  n20 -->|1| n2
  n21 -->|1| n3
  n21 -->|1| n8
  n21 -->|1| n10
  n22 -->|1| n0
  n23 -->|1| n0
  n23 -->|1| n18
  n24 -->|1| n0
  n24 -->|1| n14
  n24 -->|1| n15
  n27 -->|1| n0
  n30 -->|1| n0
  n30 -->|1| n3
  n30 -->|1| n36
  n32 -->|1| n0
  n32 -->|1| n3
  n32 -->|1| n14
  n32 -->|1| n15
  n32 -->|1| n25
  n32 -->|1| n27
  n32 -->|1| n37
  n33 -->|1| n0
  n33 -->|1| n29
  n34 -->|1| n0
  n34 -->|1| n25
  n34 -->|1| n27
  n34 -->|1| n28
  n35 -->|1| n3
  n35 -->|1| n10
  n35 -->|1| n11
  n35 -->|1| n12
  n35 -->|1| n13
  n35 -->|1| n25
  n35 -->|1| n26
  n35 -->|1| n28
  n35 -->|1| n37
  n36 -->|1| n0
  n36 -->|1| n3
  n36 -->|1| n18
  n37 -->|1| n0
  n37 -->|1| n12
  n37 -->|1| n13
  n37 -->|1| n25
  n37 -->|1| n27
  n37 -->|1| n28
  n38 -->|1| n9
  n38 -->|1| n25
  n38 -->|1| n28
  %% （已省略 395 个节点）按 fanIn+fanOut 排序仅保留连接度最高的 40 个节点，被省略节点相关的边未绘制
```
