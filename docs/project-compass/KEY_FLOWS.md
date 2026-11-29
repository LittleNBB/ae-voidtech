# KEY_FLOWS · void-core 关键流程

> **生成时间**：2026-11-29T10:23:15.160Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 39 / 文件 194 / 符号 4366 / 路由 0；流程 14 条；扫描告警 2 条。

> 流程由入口（路由/CLI/事件）出发，沿调用与导入关系展开；每一步都标注位置与证据，未能解析的步骤显式说明。

## 流程概览

| # | 流程 | 类型 | 入口 | 步骤数 | 未绑定符号步骤 | 置信度 | 数据来源 / 入口证据 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | 程序入口：tools/CheckMekanismIsolation.java | cli | `tools/CheckMekanismIsolation.java:48` | 5 | 0 | high | 来自流程分析（project-compass.json:flows）；入口文件 `tools/CheckMekanismIsolation.java:48` |
| 2 | CLI 入口：tools/crosscheck_validators.py | cli | `tools/crosscheck_validators.py:299` | 5 | 0 | high | 来自流程分析（project-compass.json:flows）；入口文件 `tools/crosscheck_validators.py:299` |
| 3 | CLI 入口：tools/gen_textures.py | cli | `tools/gen_textures.py:354` | 10 | 0 | high | 来自流程分析（project-compass.json:flows）；入口文件 `tools/gen_textures.py:354` |
| 4 | CLI 入口：tools/render_dag_sample.py | cli | `tools/render_dag_sample.py:74` | 2 | 0 | medium | 来自流程分析（project-compass.json:flows）；入口文件 `tools/render_dag_sample.py:74` |
| 5 | CLI 入口：tools/render_energy_charts.py | cli | `tools/render_energy_charts.py:756` | 2 | 0 | medium | 来自流程分析（project-compass.json:flows）；入口文件 `tools/render_energy_charts.py:756` |
| 6 | CLI 入口：tools/render_gui_preview.py | cli | `tools/render_gui_preview.py:206` | 2 | 0 | medium | 来自流程分析（project-compass.json:flows）；入口文件 `tools/render_gui_preview.py:206` |
| 7 | 公开 API：values | library | `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251` | 1 | 0 | low | 来自流程分析（project-compass.json:flows）；入口文件 `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251` |
| 8 | 公开 API：UpgradeUnlockEvaluator | library | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:65` | 17 | 0 | high | 来自流程分析（project-compass.json:flows）；入口文件 `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:65` |
| 9 | 公开 API：merge | library | `src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323` | 1 | 0 | low | 来自流程分析（project-compass.json:flows）；入口文件 `src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323` |
| 10 | 公开 API：evaluate | library | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493` | 1 | 0 | low | 来自流程分析（project-compass.json:flows）；入口文件 `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493` |
| 11 | 公开 API：snapshotOf | library | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55` | 1 | 0 | low | 来自流程分析（project-compass.json:flows）；入口文件 `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55` |
| 12 | 公开 API：assertTrue | library | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:75` | 7 | 0 | high | 来自流程分析（project-compass.json:flows）；入口文件 `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:75` |
| 13 | 公开 API：codes | library | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:54` | 2 | 0 | medium | 来自流程分析（project-compass.json:flows）；入口文件 `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:54` |
| 14 | 公开 API：node | library | `src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java:25` | 1 | 0 | low | 来自流程分析（project-compass.json:flows）；入口文件 `src/test/java/dev/voidcore/upgrade/client/ClientTreeStateTest.java:25` |

## 流程 1：程序入口：tools/CheckMekanismIsolation.java

- **类型**：cli ｜ **置信度**：high
- **入口**：`tools/CheckMekanismIsolation.java:48`（符号 `main`）
- **流程证据**：`tools/CheckMekanismIsolation.java:48`、`tools/CheckMekanismIsolation.java:84`、`tools/CheckMekanismIsolation.java:39`、`tools/CheckMekanismIsolation.java:66`、`tools/CheckMekanismIsolation.java:102`、`public static void main (行 48)`

```mermaid
sequenceDiagram
  participant n0 as tools/CheckMekanismIsolation.java
  autonumber
  n0->>n0: main · tools/CheckMekanismIsolation.java:48 · entry
  n0->>n0: classReferences · tools/CheckMekanismIsolation.java:84 · call
  n0->>n0: isForbiddenReference · tools/CheckMekanismIsolation.java:39 · call
  n0->>n0: add · tools/CheckMekanismIsolation.java:66 · call
  n0->>n0: skipBytes · tools/CheckMekanismIsolation.java:102 · call
  Note over n0: 置信度 high；步骤 5/5
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `tools/CheckMekanismIsolation.java:48` | `main` | 进入流程（经 入口符号） | `tools/CheckMekanismIsolation.java:48` |
| 1 | `tools/CheckMekanismIsolation.java:84` | `classReferences` | 调用下游（经 由 main 调用（调用点 tools/CheckMekanismIsolation.java:64）） | `tools/CheckMekanismIsolation.java:84` |
| 2 | `tools/CheckMekanismIsolation.java:39` | `isForbiddenReference` | 调用下游（经 由 main 调用（调用点 tools/CheckMekanismIsolation.java:65）） | `tools/CheckMekanismIsolation.java:39` |
| 3 | `tools/CheckMekanismIsolation.java:66` | `add` | 调用下游（经 由 classReferences 调用（调用点 tools/CheckMekanismIsolation.java:97）） | `tools/CheckMekanismIsolation.java:66` |
| 4 | `tools/CheckMekanismIsolation.java:102` | `skipBytes` | 调用下游（经 由 classReferences 调用（调用点 tools/CheckMekanismIsolation.java:98）） | `tools/CheckMekanismIsolation.java:102` |

### 置信度与未解析说明

- 置信度：high（来自流程分析（project-compass.json:flows））
- 步骤：共 5 步，其中 5 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 2：CLI 入口：tools/crosscheck_validators.py

- **类型**：cli ｜ **置信度**：high
- **入口**：`tools/crosscheck_validators.py:299`（符号 `main`）
- **流程证据**：`tools/crosscheck_validators.py:299`、`tools/crosscheck_validators.py:35`、`tools/crosscheck_validators.py:84`、`tools/crosscheck_validators.py:38`、`tools/dag_rules.py:28`、`if __name__ == '__main__' (行 356)`

```mermaid
sequenceDiagram
  participant n0 as tools/crosscheck_validators.py
  participant n1 as tools/dag_rules.py
  autonumber
  n0->>n0: main · tools/crosscheck_validators.py:299 · entry
  n0->>n0: build_sample · tools/crosscheck_validators.py:35 · call
  n0->>n0: broken_samples · tools/crosscheck_validators.py:84 · call
  n0->>n0: root_dep · tools/crosscheck_validators.py:38 · call
  n0->>n1: PrereqGroup · tools/dag_rules.py:28 · call
  Note over n0,n1: 置信度 high；步骤 5/5
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `tools/crosscheck_validators.py:299` | `main` | 进入流程（经 入口符号） | `tools/crosscheck_validators.py:299` |
| 1 | `tools/crosscheck_validators.py:35` | `build_sample` | 调用下游（经 由 main 调用（调用点 tools/crosscheck_validators.py:314）） | `tools/crosscheck_validators.py:35` |
| 2 | `tools/crosscheck_validators.py:84` | `broken_samples` | 调用下游（经 由 main 调用（调用点 tools/crosscheck_validators.py:322）） | `tools/crosscheck_validators.py:84` |
| 3 | `tools/crosscheck_validators.py:38` | `root_dep` | 调用下游（经 由 build_sample 调用（调用点 tools/crosscheck_validators.py:45）） | `tools/crosscheck_validators.py:38` |
| 4 | `tools/dag_rules.py:28` | `PrereqGroup` | 调用下游（经 由 broken_samples 调用（调用点 tools/crosscheck_validators.py:109）） | `tools/dag_rules.py:28` |

### 置信度与未解析说明

- 置信度：high（来自流程分析（project-compass.json:flows））
- 步骤：共 5 步，其中 5 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 3：CLI 入口：tools/gen_textures.py

- **类型**：cli ｜ **置信度**：high
- **入口**：`tools/gen_textures.py:354`（符号 `main`）
- **流程证据**：`tools/gen_textures.py:354`、`tools/gen_textures.py:126`、`tools/gen_textures.py:149`、`tools/gen_textures.py:167`、`tools/gen_textures.py:175`、`tools/gen_textures.py:251`、`tools/gen_textures.py:61`、`tools/gen_textures.py:77`、`tools/gen_textures.py:110`、`tools/gen_textures.py:69`、`if __name__ == '__main__' (行 392)`

```mermaid
sequenceDiagram
  participant n0 as tools/gen_textures.py
  autonumber
  n0->>n0: main · tools/gen_textures.py:354 · entry
  n0->>n0: draw_machine_face · tools/gen_textures.py:126 · call
  n0->>n0: draw_machine_side · tools/gen_textures.py:149 · call
  n0->>n0: draw_void_core_block · tools/gen_textures.py:167 · call
  n0->>n0: draw_card_icon · tools/gen_textures.py:175 · call
  n0->>n0: draw_bare_item · tools/gen_textures.py:251 · call
  n0->>n0: rect · tools/gen_textures.py:61 · call
  n0->>n0: motif_ring · tools/gen_textures.py:77 · call
  n0->>n0: motif_symbol · tools/gen_textures.py:110 · call
  n0->>n0: pset · tools/gen_textures.py:69 · call
  Note over n0: 置信度 high；步骤 10/10
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `tools/gen_textures.py:354` | `main` | 进入流程（经 入口符号） | `tools/gen_textures.py:354` |
| 1 | `tools/gen_textures.py:126` | `draw_machine_face` | 调用下游（经 由 main 调用（调用点 tools/gen_textures.py:362）） | `tools/gen_textures.py:126` |
| 2 | `tools/gen_textures.py:149` | `draw_machine_side` | 调用下游（经 由 main 调用（调用点 tools/gen_textures.py:363）） | `tools/gen_textures.py:149` |
| 3 | `tools/gen_textures.py:167` | `draw_void_core_block` | 调用下游（经 由 main 调用（调用点 tools/gen_textures.py:364）） | `tools/gen_textures.py:167` |
| 4 | `tools/gen_textures.py:175` | `draw_card_icon` | 调用下游（经 由 main 调用（调用点 tools/gen_textures.py:367）） | `tools/gen_textures.py:175` |
| 5 | `tools/gen_textures.py:251` | `draw_bare_item` | 调用下游（经 由 main 调用（调用点 tools/gen_textures.py:370）） | `tools/gen_textures.py:251` |
| 6 | `tools/gen_textures.py:61` | `rect` | 调用下游（经 由 draw_machine_face 调用（调用点 tools/gen_textures.py:131）） | `tools/gen_textures.py:61` |
| 7 | `tools/gen_textures.py:77` | `motif_ring` | 调用下游（经 由 draw_machine_face 调用（调用点 tools/gen_textures.py:139）） | `tools/gen_textures.py:77` |
| 8 | `tools/gen_textures.py:110` | `motif_symbol` | 调用下游（经 由 draw_machine_face 调用（调用点 tools/gen_textures.py:141）） | `tools/gen_textures.py:110` |
| 9 | `tools/gen_textures.py:69` | `pset` | 调用下游（经 由 draw_machine_face 调用（调用点 tools/gen_textures.py:145）） | `tools/gen_textures.py:69` |

### 置信度与未解析说明

- 置信度：high（来自流程分析（project-compass.json:flows））
- 步骤：共 10 步，其中 10 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 4：CLI 入口：tools/render_dag_sample.py

- **类型**：cli ｜ **置信度**：medium
- **入口**：`tools/render_dag_sample.py:74`（符号 `draw`）
- **流程证据**：`tools/render_dag_sample.py:74`、`tools/render_dag_sample.py:71`、`if __name__ == '__main__' (行 146)`

```mermaid
sequenceDiagram
  participant n0 as tools/render_dag_sample.py
  autonumber
  n0->>n0: draw · tools/render_dag_sample.py:74 · entry
  n0->>n0: ypos · tools/render_dag_sample.py:71 · call
  Note over n0: 置信度 medium；步骤 2/2
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `tools/render_dag_sample.py:74` | `draw` | 进入流程（经 入口符号） | `tools/render_dag_sample.py:74` |
| 1 | `tools/render_dag_sample.py:71` | `ypos` | 调用下游（经 由 draw 调用（调用点 tools/render_dag_sample.py:88）） | `tools/render_dag_sample.py:71` |

### 置信度与未解析说明

- 置信度：medium（来自流程分析（project-compass.json:flows））
- 步骤：共 2 步，其中 2 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 5：CLI 入口：tools/render_energy_charts.py

- **类型**：cli ｜ **置信度**：medium
- **入口**：`tools/render_energy_charts.py:756`（符号 `main`）
- **流程证据**：`tools/render_energy_charts.py:756`、`tools/render_energy_charts.py:730`、`if __name__ == '__main__' (行 795)`

```mermaid
sequenceDiagram
  participant n0 as tools/render_energy_charts.py
  autonumber
  n0->>n0: main · tools/render_energy_charts.py:756 · entry
  n0->>n0: report_table_crosscheck · tools/render_energy_charts.py:730 · call
  Note over n0: 置信度 medium；步骤 2/2
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `tools/render_energy_charts.py:756` | `main` | 进入流程（经 入口符号） | `tools/render_energy_charts.py:756` |
| 1 | `tools/render_energy_charts.py:730` | `report_table_crosscheck` | 调用下游（经 由 main 调用（调用点 tools/render_energy_charts.py:768）） | `tools/render_energy_charts.py:730` |

### 置信度与未解析说明

- 置信度：medium（来自流程分析（project-compass.json:flows））
- 步骤：共 2 步，其中 2 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 6：CLI 入口：tools/render_gui_preview.py

- **类型**：cli ｜ **置信度**：medium
- **入口**：`tools/render_gui_preview.py:206`（符号 `main`）
- **流程证据**：`tools/render_gui_preview.py:206`、`tools/render_gui_preview.py:108`、`if __name__ == '__main__' (行 275)`

```mermaid
sequenceDiagram
  participant n0 as tools/render_gui_preview.py
  autonumber
  n0->>n0: main · tools/render_gui_preview.py:206 · entry
  n0->>n0: text · tools/render_gui_preview.py:108 · call
  Note over n0: 置信度 medium；步骤 2/2
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `tools/render_gui_preview.py:206` | `main` | 进入流程（经 入口符号） | `tools/render_gui_preview.py:206` |
| 1 | `tools/render_gui_preview.py:108` | `text` | 调用下游（经 由 main 调用（调用点 tools/render_gui_preview.py:233）） | `tools/render_gui_preview.py:108` |

### 置信度与未解析说明

- 置信度：medium（来自流程分析（project-compass.json:flows））
- 步骤：共 2 步，其中 2 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 7：公开 API：values

- **类型**：library ｜ **置信度**：low
- **入口**：`src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251`（符号 `values`）
- **流程证据**：`src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251`

```mermaid
sequenceDiagram
  participant n0 as "src/main/java/dev/voidcore/upgrade/UpgradeTreeV…"
  autonumber
  n0->>n0: values · src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251 · en…
  Note over n0: 置信度 low；步骤 1/1；该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251` | `values` | 进入流程（经 入口符号） | `src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java:1251` |

### 置信度与未解析说明

- 置信度：low（来自流程分析（project-compass.json:flows））；调用链存在较多未解析跳转，请人工确认
- 步骤：共 1 步，其中 1 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。
- 生成器备注：该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。

## 流程 8：公开 API：UpgradeUnlockEvaluator

- **类型**：library ｜ **置信度**：high
- **入口**：`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:65`（符号 `UpgradeUnlockEvaluator`）
- **流程证据**：`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:65`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:315`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:163`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:424`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:234`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:231`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:172`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:44`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:184`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:190`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:194`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:198`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:70`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:207`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:116`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:91`、`src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:219`

```mermaid
sequenceDiagram
  participant n0 as "src/main/java/dev/voidcore/upgrade/UpgradeUnloc…"
  autonumber
  n0->>n0: UpgradeUnlockEvaluator · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvalua…
  n0->>n0: of · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:315 · call
  n0->>n0: NodeNotFound · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:1…
  n0->>n0: block · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:424 · ca…
  n0->>n0: Quarantined · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:23…
  n0->>n0: getNode · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:231 · …
  n0->>n0: NodeDisabled · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:1…
  n0->>n0: levelOf · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:44 · c…
  n0->>n0: LevelMaxed · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:184…
  n0->>n0: eraRank · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:190 · …
  n0->>n0: isEraEntry · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:194…
  n0->>n0: EraLocked · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:198 …
  n0->>n0: notNodes · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:70 · …
  n0->>n0: NotConditionActive · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.…
  n0->>n0: effectiveGroups · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.jav…
  n0->>n0: UnlockResult · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:9…
  n0->>n0: GroupNotSatisfied · src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.j…
  Note over n0: 置信度 high；步骤 17/17
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:65` | `UpgradeUnlockEvaluator` | 进入流程（经 入口符号） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:65` |
| 1 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:315` | `of` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:104）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:315` |
| 2 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:163` | `NodeNotFound` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:262）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:163` |
| 3 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:424` | `block` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:262）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:424` |
| 4 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:234` | `Quarantined` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:269）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:234` |
| 5 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:231` | `getNode` | 读写数据（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:272）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:231` |
| 6 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:172` | `NodeDisabled` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:280）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:172` |
| 7 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:44` | `levelOf` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:283）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:44` |
| 8 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:184` | `LevelMaxed` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:285）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:184` |
| 9 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:190` | `eraRank` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:298）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:190` |
| 10 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:194` | `isEraEntry` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:298）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:194` |
| 11 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:198` | `EraLocked` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:303）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:198` |
| 12 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:70` | `notNodes` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:311）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:70` |
| 13 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:207` | `NotConditionActive` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:314）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:207` |
| 14 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:116` | `effectiveGroups` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:322）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:116` |
| 15 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:91` | `UnlockResult` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:324）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:91` |
| 16 | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:219` | `GroupNotSatisfied` | 调用下游（经 由 UpgradeUnlockEvaluator 调用（调用点 src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:364）） | `src/main/java/dev/voidcore/upgrade/UpgradeUnlockEvaluator.java:219` |

### 置信度与未解析说明

- 置信度：high（来自流程分析（project-compass.json:flows））
- 步骤：共 17 步，其中 17 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

## 流程 9：公开 API：merge

- **类型**：library ｜ **置信度**：low
- **入口**：`src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323`（符号 `merge`）
- **流程证据**：`src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323`

```mermaid
sequenceDiagram
  participant n0 as "src/test/java/dev/voidcore/modifier/FactorMerge…"
  autonumber
  n0->>n0: merge · src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323 · entry
  Note over n0: 置信度 low；步骤 1/1；该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323` | `merge` | 进入流程（经 入口符号） | `src/test/java/dev/voidcore/modifier/FactorMergerTest.java:323` |

### 置信度与未解析说明

- 置信度：low（来自流程分析（project-compass.json:flows））；调用链存在较多未解析跳转，请人工确认
- 步骤：共 1 步，其中 1 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。
- 生成器备注：该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。

## 流程 10：公开 API：evaluate

- **类型**：library ｜ **置信度**：low
- **入口**：`src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493`（符号 `evaluate`）
- **流程证据**：`src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493`

```mermaid
sequenceDiagram
  participant n0 as "src/test/java/dev/voidcore/upgrade/UpgradePipel…"
  autonumber
  n0->>n0: evaluate · src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493 · en…
  Note over n0: 置信度 low；步骤 1/1；该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493` | `evaluate` | 进入流程（经 入口符号） | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:493` |

### 置信度与未解析说明

- 置信度：low（来自流程分析（project-compass.json:flows））；调用链存在较多未解析跳转，请人工确认
- 步骤：共 1 步，其中 1 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。
- 生成器备注：该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。

## 流程 11：公开 API：snapshotOf

- **类型**：library ｜ **置信度**：low
- **入口**：`src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55`（符号 `snapshotOf`）
- **流程证据**：`src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55`

```mermaid
sequenceDiagram
  participant n0 as "src/test/java/dev/voidcore/upgrade/UpgradePipel…"
  autonumber
  n0->>n0: snapshotOf · src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55 · e…
  Note over n0: 置信度 low；步骤 1/1；该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55` | `snapshotOf` | 进入流程（经 入口符号） | `src/test/java/dev/voidcore/upgrade/UpgradePipelineTest.java:55` |

### 置信度与未解析说明

- 置信度：low（来自流程分析（project-compass.json:flows））；调用链存在较多未解析跳转，请人工确认
- 步骤：共 1 步，其中 1 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。
- 生成器备注：该入口没有解析到向下的调用边（可能是薄封装、或调用目标未被静态解析）。

## 流程 12：公开 API：assertTrue

- **类型**：library ｜ **置信度**：high
- **入口**：`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:75`（符号 `assertTrue`）
- **流程证据**：`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:75`、`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:54`、`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:107`、`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:273`、`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:57`、`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:497`、`src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:530`

```mermaid
sequenceDiagram
  participant n0 as "src/test/java/dev/voidcore/upgrade/UpgradeTreeV…"
  autonumber
  n0->>n0: assertTrue · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:7…
  n0->>n0: codes · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:54 · c…
  n0->>n0: graph · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:107 · …
  n0->>n0: fan · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:273 · ca…
  n0->>n0: errors · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:57 · …
  n0->>n0: forks · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:497 · …
  n0->>n0: validate · src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:530…
  Note over n0: 置信度 high；步骤 7/7
```

### 步骤表

| 序号 | 位置 | 符号 | 作用 | 证据 |
| --- | --- | --- | --- | --- |
| 0 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:75` | `assertTrue` | 进入流程（经 入口符号） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:75` |
| 1 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:54` | `codes` | 调用下游（经 由 assertTrue 调用（调用点 src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:126）） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:54` |
| 2 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:107` | `graph` | 调用下游（经 由 assertTrue 调用（调用点 src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:126）） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:107` |
| 3 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:273` | `fan` | 调用下游（经 由 assertTrue 调用（调用点 src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:285）） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:273` |
| 4 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:57` | `errors` | 调用下游（经 由 assertTrue 调用（调用点 src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:391）） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:57` |
| 5 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:497` | `forks` | 调用下游（经 由 assertTrue 调用（调用点 src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:504）） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:497` |
| 6 | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:530` | `validate` | 调用下游（经 由 codes 调用（调用点 src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:55）） | `src/test/java/dev/voidcore/upgrade/UpgradeTreeValidatorTest.java:530` |

### 置信度与未解析说明

- 置信度：high（来自流程分析（project-compass.json:flows））
- 步骤：共 7 步，其中 7 步绑定到 IR 符号，0 步未绑定符号（跨文件解析失败或为外部调用）；来自流程分析（project-compass.json:flows）。

> 只展开前 12 条流程，其余 2 条见 `project-compass.json`。

## 如何自行定位入口

当自动识别的流程不足时，按下面的顺序手工定位入口（每一步都给出可直接执行的依据）：

1. 从 `profile.entrypoints` 开始：本项目记录了 14 个入口，优先看 `tools/CheckMekanismIsolation.java`（main，证据 public static void main (行 48)）、`tools/crosscheck_validators.py`（cli，证据 if __name__ == '__main__' (行 356)）、`tools/gen_textures.py`（cli，证据 if __name__ == '__main__' (行 392)）。
2. IR 中没有路由记录：若项目是 CLI/库，入口在 `main` 导出或命令注册处；若是服务，搜索 `listen` / `createServer` / `app.run` 之类调用。
3. 从枢纽节点反推：`src/main/java/dev/voidcore/VoidCore.java`、`src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java`、`src/main/java/dev/voidcore/upgrade/UpgradeNode.java` 被依赖最多，通常是流程汇聚点（来自 `graph.metrics.hubs`）。
4. 用检索兜底：`compass ask <项目> "请求进来之后经过哪些模块？"`，回答会带 `path:line` 引用。
5. 用文本搜索确认：`grep -rn "listen\|createServer\|def main\|func main" --include=*.js --include=*.py --include=*.go .`（注意排除依赖目录）。
