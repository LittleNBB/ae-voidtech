# ARCHITECTURE · void-core 架构说明

> **生成时间**：2026-11-29T15:32:44.859Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 42 / 文件 357 / 符号 5832 / 路由 0；流程 14 条；扫描告警 2 条。

## 1. 分层架构总览

```mermaid
flowchart TD
  %% 分层架构图：节点 42 个 / 边 68 条，本次绘制 40 个节点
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

| 层（kind） | 模块数 | 文件数 | LOC | 符号数 | 数据来源 |
| --- | --- | --- | --- | --- | --- |
| source | 18 | 88 | 23706 | 3104 | 来自 IR 模块记录（project-compass.json:modules） |
| test | 8 | 30 | 9559 | 2693 | 来自 IR 模块记录（project-compass.json:modules） |
| config | 10 | 160 | 5105 | 0 | 来自 IR 模块记录（project-compass.json:modules） |
| docs | 1 | 72 | 22507 | 35 | 来自 IR 模块记录（project-compass.json:modules） |
| asset | 5 | 7 | 218 | 0 | 来自 IR 模块记录（project-compass.json:modules） |

## 2. 模块依赖表

| 模块 | kind | 入度 | 出度 | 在环上 | 风险 | 依赖 | 被依赖 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `src/main/java/dev/voidcore` | source | 14 | 4 | 是 | high | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net` | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/blockentity` | source | 8 | 5 | 是 | high | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/server` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/logic` | source | 10 | 3 | 是 | high | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/modifier` | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/registry` | source | 5 | 8 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/item` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/event`、`src/main/java/dev/voidcore/menu` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade` | source | 9 | 3 | 是 | high | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu` | source | 5 | 5 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/server` | `src/main/java/dev/voidcore/block`、`src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/parts`、`src/main/java/dev/voidcore/registry`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/net` | source | 1 | 7 | 是 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/modifier`、`src/main/java/dev/voidcore/upgrade` | `src/main/java/dev/voidcore` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/client` | source | 0 | 7 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/compat/mekanism`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/registry` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/modifier` | source | 5 | 1 | 是 | medium | `src/main/java/dev/voidcore` | `src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade`、`src/main/java/dev/voidcore/upgrade/net`、`src/test/java/dev/voidcore/logic`、`src/test/java/dev/voidcore/upgrade` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/server` | source | 3 | 3 | 是 | medium | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/parts` | source | 2 | 3 | 是 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/menu` | `src/main/java/dev/voidcore/item`、`src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/block` | source | 1 | 3 | 是 | low | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/menu` | `src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/compat/mekanism` | source | 2 | 2 | 是 | low | `src/main/java/dev/voidcore/blockentity`、`src/main/java/dev/voidcore/logic` | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/client` | source | 2 | 2 | 是 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/upgrade` | `src/main/java/dev/voidcore/client`、`src/main/java/dev/voidcore/upgrade/net` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/modifier` | test | 0 | 3 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/upgrade` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/event` | source | 0 | 2 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/registry` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/item` | source | 1 | 1 | 是 | low | `src/main/java/dev/voidcore/parts` | `src/main/java/dev/voidcore/registry` | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/logic` | test | 0 | 2 | 否 | low | `src/main/java/dev/voidcore`、`src/main/java/dev/voidcore/modifier` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade` | test | 0 | 2 | 否 | low | `src/main/java/dev/voidcore/logic`、`src/main/java/dev/voidcore/modifier` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/client` | test | 0 | 1 | 否 | low | `src/main/java/dev/voidcore/upgrade` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade/net` | test | 0 | 1 | 否 | low | `src/main/java/dev/voidcore/upgrade` | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `.` | docs | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
| `.run` | asset | 0 | 0 | 否 | low | — | — | 来自 IR 模块记录（project-compass.json:modules）；入度/出度 来自依赖图谱（project-compass.json:graph.stats） |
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

- **代码按模块 kind 分层**：docs 1 个、asset 5 个、source 18 个、config 10 个、test 8 个。来自 IR 模块记录（project-compass.json:modules）（由 Module.kind 统计得出，非人工声明）
- **入口形态**：diag_crossings.py（cli）、measure_tree.py（cli）、tools/CheckMekanismIsolation.java（main）、tools/crosscheck_validators.py（cli）、tools/gen_textures.py（cli）。入口文件证据：`diag_crossings.py:1`
- **依赖管理**：由清单 `build.gradle:1` 声明（直接依赖 0 个、开发依赖 0 个，来自扫描画像（.project-compass/scan.json））
- **测试策略**：框架 JUnit、unittest，测试文件 32 个（来自扫描画像（.project-compass/scan.json））。框架证据：`src/test/java/dev/voidcore/logic/CoreMathTest.java:5`

## 4. 循环依赖与高风险模块

检出 1 处循环依赖（按模块 id 列出，最多展示 10 处；来自依赖图谱（project-compass.json:graph.stats））：

| # | 环路径 | 涉及模块数 | 数据来源 |
| --- | --- | --- | --- |
| 1 | `src/main/java/dev/voidcore` → `src/main/java/dev/voidcore/block` → `src/main/java/dev/voidcore/blockentity` → `src/main/java/dev/voidcore/compat/mekanism` → `src/main/java/dev/voidcore/item` → `src/main/java/dev/voidcore/logic` → `src/main/java/dev/voidcore/menu` → `src/main/java/dev/voidcore/modifier` → `src/main/java/dev/voidcore/parts` → `src/main/java/dev/voidcore/registry` → `src/main/java/dev/voidcore/upgrade` → `src/main/java/dev/voidcore/upgrade/client` → `src/main/java/dev/voidcore/upgrade/net` → `src/main/java/dev/voidcore/upgrade/server` | 14 | 来自依赖图谱（project-compass.json:graph.stats） |

高风险模块（来自依赖图谱（project-compass.json:graph.stats））：

| 模块 | score | 原因 | 数据来源 |
| --- | --- | --- | --- |
| `src/main/java/dev/voidcore` | 9 | 被 14 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（141/154）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/blockentity` | 8 | 被 8 个模块依赖；位于依赖环上；未解析调用占比高（251/402）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu` | 8 | 被 5 个模块依赖；位于依赖环上；未解析调用占比高（108/159）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/registry` | 8 | 被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/logic` | 7 | 被 10 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade` | 7 | 被 9 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（4204 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/item` | 6 | 位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/modifier` | 6 | 被 5 个模块依赖；位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/parts` | 6 | 位于依赖环上；未解析调用占比高（35/58）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/net` | 6 | 位于依赖环上；未解析调用占比高（174/251）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/block` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/compat/mekanism` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/client` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/server` | 4 | 位于依赖环上；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/event` | 3 | 未解析调用占比高（55/79）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/layout` | 3 | 未解析调用占比高（112/159）；该模块没有测试文件 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/modifier` | 3 | 未解析调用占比高（1419/1874）；模块规模偏大（3465 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/upgrade` | 3 | 未解析调用占比高（1229/1674）；模块规模偏大（2821 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/client` | 2 | 该模块没有测试文件；模块规模偏大（2361 行） | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/test/java/dev/voidcore/logic` | 2 | 未解析调用占比高（553/740） | 来自依赖图谱（project-compass.json:graph.stats） |

枢纽节点（被依赖最多，改动影响面最大；来自依赖图谱（project-compass.json:graph.stats））：

| 节点（文件/模块 id） | 入度 | 出度 | 数据来源 |
| --- | --- | --- | --- |
| `src/main/java/dev/voidcore/VoidCore.java` | 21 | 11 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java` | 12 | 16 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/UpgradeNode.java` | 12 | 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/VoidCoreConfig.java` | 9 | 0 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/logic/NodeIds.java` | 6 | 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu/PowerCoreMenu.java` | 4 | 7 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/registry/ModItems.java` | 4 | 4 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java` | 4 | 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/upgrade/UpgradeTreeHolder.java` | 4 | 1 | 来自依赖图谱（project-compass.json:graph.stats） |
| `src/main/java/dev/voidcore/modifier/NodeEffect.java` | 4 | 0 | 来自依赖图谱（project-compass.json:graph.stats） |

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
| 配置与文档 | configs 1 个 / docs 48 篇 | 来自扫描画像（.project-compass/scan.json） |

**运行时与交付清单（文件级）**

| 维度 | 值 | 文件证据 |
| --- | --- | --- |
| 容器 | 未发现容器定义 | （数据不足） |
| CI | 未发现 CI 配置 | （数据不足） |
| IaC | 未发现 IaC | （数据不足） |
| 入口 | `diag_crossings.py`(cli)、`measure_tree.py`(cli)、`tools/CheckMekanismIsolation.java`(main)、`tools/crosscheck_validators.py`(cli)、`tools/gen_textures.py`(cli)、`tools/render_dag_sample.py`(cli)、`tools/render_energy_charts.py`(cli)、`tools/render_gui_preview.py`(cli)、`tools/render_texture_preview.py`(cli)、`tools/render_topology.py`(cli)、`tools/render_tree_design.py`(cli)、`tools/simulate_contact_log.py`(cli)、`tools/simulate_energy_economy.py`(cli)、`tools/stage_c_balance.py`(cli)、`tools/validate_dag_sample.py`(cli)、`tools/verify_slot_recipe.py`(cli) | `diag_crossings.py:1` |

## 6. 文件级依赖（前 40 个连接度最高的文件）

```mermaid
flowchart TD
  %% 文件依赖图：节点 357 个 / 边 148 条，本次绘制 40 个节点
  n0["src/main/java/dev/voidcore/VoidCore.java · 136 行 · 28 符号"]
  n1["src/main/java/dev/voidcore/VoidCoreConfig.java · 433 行 · 85 符号"]
  n2["src/main/java/dev/voidcore/block/PowerCoreBlock.java · 172 行 · …"]
  n3["src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.jav…"]
  n4["src/main/java/dev/voidcore/client/ClientSetup.java · 30 行 · 6 符号"]
  n5["src/main/java/dev/voidcore/client/PowerCoreScreen.java · 780 行 …"]
  n6["src/main/java/dev/voidcore/client/UpgradeTreeScreen.java · 1391…"]
  n7["src/main/java/dev/voidcore/compat/mekanism/MekanismCapabilityRe…"]
  n8["src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHand…"]
  n9["src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java …"]
  n10["src/main/java/dev/voidcore/event/GenesisHandler.java · 245 行 · …"]
  n11["src/main/java/dev/voidcore/item/VoidTerminalPartItem.java · 64 …"]
  n12["src/main/java/dev/voidcore/logic/CoreMath.java · 340 行 · 43 符号"]
  n13["src/main/java/dev/voidcore/logic/NodeIds.java · 85 行 · 11 符号"]
  n14["src/main/java/dev/voidcore/logic/Payments.java · 356 行 · 35 符号"]
  n15["src/main/java/dev/voidcore/logic/Upgrade.java · 66 行 · 10 符号"]
  n16["src/main/java/dev/voidcore/logic/UpgradeCost.java · 163 行 · 19 …"]
  n17["src/main/java/dev/voidcore/menu/PowerCoreMenu.java · 593 行 · 88…"]
  n18["src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java · 515 行 · …"]
  n19["src/main/java/dev/voidcore/modifier/CalculationContext.java · 3…"]
  n20["src/main/java/dev/voidcore/modifier/NodeEffect.java · 186 行 · 2…"]
  n21["src/main/java/dev/voidcore/parts/VoidTerminalPart.java · 391 行 …"]
  n22["src/main/java/dev/voidcore/registry/ModBlockEntities.java · 23 …"]
  n23["src/main/java/dev/voidcore/registry/ModBlocks.java · 44 行 · 14 …"]
  n24["src/main/java/dev/voidcore/registry/ModCapabilities.java · 101 …"]
  n25["src/main/java/dev/voidcore/registry/ModDataComponents.java · 31…"]
  n26["src/main/java/dev/voidcore/registry/ModItems.java · 93 行 · 18 符号"]
  n27["src/main/java/dev/voidcore/registry/ModMenus.java · 57 行 · 14 符号"]
  n28["src/main/java/dev/voidcore/upgrade/UpgradeNode.java · 530 行 · 7…"]
  n29["src/main/java/dev/voidcore/upgrade/UpgradeTreeHolder.java · 179…"]
  n30["src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java · 3…"]
  n31["src/main/java/dev/voidcore/upgrade/client/ClientTreeState.java …"]
  n32["src/main/java/dev/voidcore/upgrade/net/UpgradeBuyRequestHandler…"]
  n33["src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncHandler.j…"]
  n34["src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.ja…"]
  n35["src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.j…"]
  n36["src/test/java/dev/voidcore/modifier/Phase0RegressionTest.java ·…"]
  n37["src/test/java/dev/voidcore/upgrade/SinglePurchaseTest.java · 21…"]
  n38["tools/dag_rules.py · 612 行 · 39 符号"]
  n39["tools/simulate_energy_economy.py · 486 行 · 22 符号"]
  n0 -->|1| n3
  n0 -->|1| n22
  n0 -->|1| n23
  n0 -->|1| n24
  n0 -->|1| n25
  n0 -->|1| n26
  n0 -->|1| n27
  n0 -->|1| n29
  n0 -->|1| n34
  n2 -->|1| n3
  n2 -->|1| n17
  n3 -->|1| n0
  n3 -->|1| n1
  n3 -->|1| n12
  n3 -->|1| n13
  n3 -->|1| n14
  n3 -->|1| n15
  n3 -->|1| n16
  n3 -->|1| n22
  n3 -->|1| n26
  n3 -->|1| n28
  n3 -->|1| n30
  n3 -->|1| n35
  n4 -->|1| n0
  n4 -->|1| n27
  n5 -->|1| n0
  n5 -->|1| n9
  n5 -->|1| n13
  n5 -->|1| n15
  n5 -->|1| n16
  n5 -->|1| n17
  n5 -->|1| n31
  n6 -->|1| n0
  n6 -->|1| n18
  n6 -->|1| n28
  n6 -->|1| n31
  n7 -->|1| n3
  n7 -->|1| n13
  n8 -->|1| n3
  n8 -->|1| n13
  n9 -->|1| n3
  n10 -->|1| n0
  n10 -->|1| n26
  n11 -->|1| n21
  n12 -->|1| n19
  n13 -->|1| n0
  n14 -->|1| n0
  n14 -->|1| n3
  n17 -->|1| n1
  n17 -->|1| n3
  n17 -->|1| n13
  n17 -->|1| n23
  n17 -->|1| n26
  n17 -->|1| n27
  n17 -->|1| n35
  n18 -->|1| n3
  n19 -->|1| n1
  n21 -->|1| n0
  n21 -->|1| n3
  n21 -->|1| n18
  n22 -->|1| n0
  n22 -->|1| n3
  n23 -->|1| n0
  n23 -->|1| n2
  n24 -->|1| n3
  n24 -->|1| n9
  n24 -->|1| n13
  n25 -->|1| n0
  n26 -->|1| n0
  n26 -->|1| n11
  n26 -->|1| n21
  n27 -->|1| n0
  n27 -->|1| n17
  n27 -->|1| n18
  n29 -->|1| n0
  n32 -->|1| n0
  n32 -->|1| n3
  n32 -->|1| n17
  n32 -->|1| n18
  n32 -->|1| n28
  n32 -->|1| n29
  n32 -->|1| n35
  n33 -->|1| n0
  n33 -->|1| n31
  n34 -->|1| n0
  n34 -->|1| n28
  n34 -->|1| n29
  n34 -->|1| n30
  n35 -->|1| n0
  n35 -->|1| n15
  n35 -->|1| n16
  n35 -->|1| n28
  n35 -->|1| n29
  n35 -->|1| n30
  n36 -->|1| n12
  n36 -->|1| n28
  n36 -->|1| n30
  %% （已省略 317 个节点）按 fanIn+fanOut 排序仅保留连接度最高的 40 个节点，被省略节点相关的边未绘制
```
