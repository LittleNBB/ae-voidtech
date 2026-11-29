# ONBOARDING · void-core 上手报告

> **生成时间**：2026-11-29T15:32:44.859Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 42 / 文件 357 / 符号 5832 / 路由 0；流程 14 条；扫描告警 2 条。

> 目标：让新成员在 10 分钟内建立对项目的正确心智模型，并把每一条结论追溯到静态证据。

## 1. 项目一句话定位

这是一个以 **java** 为主的 **cli** 项目，生态：java(build.gradle)。

规模：模块 42 个 / 文件 357 个 / 源码文件 92 个 / 代码 61095 行 / 符号 5832 个 / 路由 0 条 / 流程 14 条。

证据：入口 `diag_crossings.py:1`、清单 `build.gradle:1`、文件样本 `.gitignore:1`、模块样本 `.gitignore:1`。

## 2. 技术栈与规模

| 维度 | 值 | 数据来源 |
| --- | --- | --- |
| 主要语言 | java(101 文件/27757 行)、markdown(48 文件/18310 行)、python(23 文件/6961 行)、json(165 文件/5788 行)、text(20 文件/2279 行) | 来自扫描画像（.project-compass/scan.json） |
| 项目类型（kinds） | cli | 来自扫描画像（.project-compass/scan.json） |
| 生态与清单 | java@版本未标注（build.gradle） | 来自扫描画像（.project-compass/scan.json）；清单文件 `build.gradle:1` |
| 文件规模 | 文件 357 个，其中源码 92 个，总字节 5.2 MB | 来自扫描画像（.project-compass/scan.json） |
| 代码规模 | 61095 行，符号 5832 个 | 来自 IR 统计（project-compass.json:stats） |
| 模块与依赖 | 模块 42 个，模块依赖边 68 条，循环依赖 1 处 | 来自依赖图谱（project-compass.json:graph.stats） |
| 路由与入口 | 路由 0 条，入口 16 个 | 来自 IR 统计（project-compass.json:stats） |
| 测试 | 框架 JUnit、unittest，测试文件 32 个 | 来自扫描画像（.project-compass/scan.json） |
| 依赖 | 数据不足（未发现依赖清单） | 来自扫描画像（.project-compass/scan.json） |

## 3. 10 分钟上手路径

- **第 1 步：读 `README.md:1`**（项目说明） —— 为什么读：先建立业务语境：这个项目是做什么的
- **第 2 步：读 `build.gradle:1`**（依赖与脚本清单） —— 为什么读：搞清技术栈与可执行命令
- **第 3 步：读 `diag_crossings.py:200`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 4 步：读 `measure_tree.py:22`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 5 步：读 `tools/CheckMekanismIsolation.java:84`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 6 步：读 `src/main/java/dev/voidcore/VoidCore.java:1`**（核心模块 src/main/java/dev/voidcore） —— 为什么读：被 14 个模块依赖，是理解数据流的关键
- **第 7 步：读 `src/main/java/dev/voidcore/logic/CoreLink.java:1`**（核心模块 src/main/java/dev/voidcore/logic） —— 为什么读：被 10 个模块依赖，是理解数据流的关键
- **第 8 步：读 `src/main/java/dev/voidcore/upgrade/NodeEffectCodec.java:1`**（核心模块 src/main/java/dev/voidcore/upgrade） —— 为什么读：被 9 个模块依赖，是理解数据流的关键
- **第 9 步：读 `src/test/java/dev/voidcore/logic/CoreMathTest.java:1`**（测试用例） —— 为什么读：测试即行为说明，比注释可靠
- **第 10 步：读 `diag_crossings.py:289`**（关键流程：CLI 入口：diag_crossings.py） —— 为什么读：把静态结构串成一条真实调用链

## 4. 架构总览

```mermaid
flowchart TD
  %% 模块依赖图：节点 42 个 / 边 68 条，本次绘制 40 个节点
  n0["void-core · 22507 行 · 72 文件 · 35 符号"]
  n1[".run · 50 行 · 2 文件"]
  n2["gradle/wrapper · 7 行 · 1 文件"]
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
  n20["src/main/resources · 7 行 · 1 文件"]
  n21["src/main/resources/META-INF · 53 行 · 1 文件"]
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
  n32["src/test/java/dev/voidcore/logic · 1419 行 · 5 文件 · 384 符号"]
  n33["src/test/java/dev/voidcore/menu · 198 行 · 1 文件 · 36 符号"]
  n34["src/test/java/dev/voidcore/modifier · 3465 行 · 9 文件 · 934 符号"]
  n35["src/test/java/dev/voidcore/parts · 214 行 · 1 文件 · 41 符号"]
  n36["src/test/java/dev/voidcore/upgrade · 2821 行 · 9 文件 · 929 符号"]
  n37["src/test/java/dev/voidcore/upgrade/client · 302 行 · 1 文件 · 112 …"]
  n38["src/test/java/dev/voidcore/upgrade/layout · 633 行 · 2 文件 · 159 …"]
  n39["src/test/java/dev/voidcore/upgrade/net · 507 行 · 2 文件 · 98 符号"]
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
  n32 -->|2| n3
  n32 -->|1| n12
  n34 -->|2| n3
  n34 -->|3| n10
  n34 -->|4| n15
  n36 -->|1| n10
  n36 -->|7| n12
  n37 -->|1| n15
  n39 -->|1| n15
  %% （已省略 2 个节点）按 fanIn+fanOut 排序仅保留连接度最高的 40 个节点，被省略节点相关的边未绘制
```

> 节点是模块（目录），边是模块依赖，`|weight|` 表示依赖条数；本次共 42 个模块、68 条模块依赖边。分层视图见 `ARCHITECTURE.md`。

## 5. 核心模块 Top 10

| # | 模块 | 类型 | LOC | 文件 | 符号 | 入度 | 出度 | 在环上 | 风险 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `src/main/java/dev/voidcore` | source | 569 | 2 | 113 | 14 | 4 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 2 | `src/main/java/dev/voidcore/blockentity` | source | 1914 | 4 | 242 | 8 | 5 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 3 | `src/main/java/dev/voidcore/logic` | source | 1750 | 10 | 235 | 10 | 3 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 4 | `src/main/java/dev/voidcore/registry` | source | 381 | 7 | 93 | 5 | 8 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 5 | `src/main/java/dev/voidcore/upgrade` | source | 4204 | 11 | 702 | 9 | 3 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 6 | `src/main/java/dev/voidcore/menu` | source | 1187 | 3 | 158 | 5 | 5 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 7 | `src/main/java/dev/voidcore/upgrade/net` | source | 1222 | 6 | 185 | 1 | 7 | 是（在环上） | low | 来自 IR 模块记录（project-compass.json:modules） |
| 8 | `src/main/java/dev/voidcore/client` | source | 2361 | 4 | 421 | 0 | 7 | 否 | low | 来自 IR 模块记录（project-compass.json:modules） |
| 9 | `src/main/java/dev/voidcore/modifier` | source | 1940 | 9 | 285 | 5 | 1 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 10 | `src/main/java/dev/voidcore/upgrade/server` | source | 240 | 1 | 29 | 3 | 3 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |

## 6. 按角色阅读路线

| 角色 | 关注点 | 推荐阅读路线 | 检查清单 |
| --- | --- | --- | --- |
| 后端 | HTTP/CLI 入口、路由与处理函数、服务与数据访问层 | 1. 阅读入口（cli）（`diag_crossings.py:1`）<br>2. 阅读入口（cli）（`measure_tree.py:1`）<br>3. 阅读入口（main）（`tools/CheckMekanismIsolation.java:1`）<br>4. 服务/处理层符号 handlerDoesNotDoubleEnqueue（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:113`） | - 确认全部 HTTP 路由与中间件（IR 记录 0 条）<br>- 核对入口启动方式与配置读取（`diag_crossings.py:1`）<br>- 检查服务层与数据访问层的边界是否清晰<br>- 排查 1 处循环依赖（见 ARCHITECTURE.md）<br>- 补充关键路径的集成测试 |
| 前端 | 页面与组件、样式与构建配置、前端入口 | 1. 该项目无明显前端证据 | - 确认项目是否真的没有前端代码<br>- 未发现构建配置：确认前端是否由后端模板直接渲染<br>- 未发现组件符号：确认是否有模板/静态页面<br>- 检查静态资源与样式是否被忽略规则排除 |
| 测试 | 测试框架、用例与夹具、覆盖率与端到端配置 | 1. 测试框架 JUnit（`src/test/java/dev/voidcore/logic/CoreMathTest.java:5`）<br>2. 测试框架 unittest（`tools/test_dag_rules.py:20`）<br>3. 测试用例 src/test/java/dev/voidcore/logic/CoreMathTest.java（`src/test/java/dev/voidcore/logic/CoreMathTest.java:1`）<br>4. 测试用例 src/test/java/dev/voidcore/logic/CostEntryCodecTest.java（`src/test/java/dev/voidcore/logic/CostEntryCodecTest.java:1`） | - 确认测试框架与运行器版本（JUnit、unittest）<br>- 统计测试用例规模（profile.tests.testFileCount=32，IR 命中 30 个文件）<br>- 未发现覆盖率配置：确认是否有隐形门槛<br>- 在本地复跑测试命令并记录耗时<br>- 为关键流程补端到端用例（见 KEY_FLOWS.md） |
| 运维/部署 | 容器镜像、CI/CD、基础设施即代码与运行命令 | 1. 运行 build：gradle build（`build.gradle:1`） | - 未发现容器定义：确认部署方式（裸机 / 平台托管）<br>- 未发现 CI 配置：确认是否依赖人工发布<br>- 核对镜像/运行时所需环境变量（见 GETTING_STARTED.md，报告不输出疑似密钥值）<br>- 确认生产启动命令与健康检查端点<br>- 未发现 IaC：确认基础设施变更是否有评审流程 |
| 数据 | 数据模型、迁移脚本、SQL 与持久化依赖 | 1. 迁移/模型文件 CONTACT_MODEL.md（`CONTACT_MODEL.md:1`）<br>2. 迁移/模型文件 COST_DATAFORM_RESEARCH.md（`COST_DATAFORM_RESEARCH.md:1`）<br>3. 迁移/模型文件 ENERGY_ECONOMY_MODEL.md（`ENERGY_ECONOMY_MODEL.md:1`）<br>4. 数据访问模块 src/main/resources/assets/voidcore/models/block（`src/main/resources/assets/voidcore/models/block/power_core.json:1`） | - 梳理数据模型与迁移顺序（SQL 0 个 / 模型迁移 24 个）<br>- 未发现持久化依赖：确认数据访问方式<br>- 确认迁移在部署流程中的执行时机与回滚方案<br>- 检查敏感配置是否只走环境变量（报告不输出值） |

## 7. 风险与 TODO 摘要

- **[P1] 缺少依赖锁定文件**：未发现 package-lock.json / pnpm-lock.yaml / poetry.lock / Cargo.lock 等锁定文件，构建不可复现。 证据：`build.gradle`
- **[P2] 缺少持续集成配置**：未发现 CI 工作流（GitHub Actions / GitLab CI 等），提交缺少自动化校验。 证据：`build.gradle`
- **[P2] 缺少 lint / format 配置**：未发现 ESLint / Prettier / Ruff 等静态风格配置与命令。 证据：`build.gradle`
- **[P2] 缺少类型检查**：未发现 TypeScript / mypy / pyright 等类型检查配置或命令。 证据：`build.gradle`
- **[P3] TODO 堆积**：共 24 条 TODO/FIXME 等待处理。 证据：`AUTO_UPGRADE_QUEUE_DESIGN.md:133`、`CONFLICTS.md:200`、`M2_001_REPORT.md:201`
- **[P3] 存在调试语句残留**：共 358 处 console.log / debugger / print 等调试语句。 证据：`check-ide.ps1:143`、`check_tree.py:70`、`check_tree.py:71`
- [high] **缺少依赖锁定文件**：未发现 package-lock.json / pnpm-lock.yaml / poetry.lock / Cargo.lock 等锁定文件，构建不可复现。 证据：`build.gradle`
- [high] **模块 src/main/java/dev/voidcore 风险分 9/10**：被 14 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（141/154）；该模块没有测试文件 证据：`src/main/java/dev/voidcore`
- [high] **模块 src/main/java/dev/voidcore/blockentity 风险分 8/10**：被 8 个模块依赖；位于依赖环上；未解析调用占比高（251/402）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/blockentity`
- [high] **模块 src/main/java/dev/voidcore/item 风险分 6/10**：位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/item`
- [high] **模块 src/main/java/dev/voidcore/logic 风险分 7/10**：被 10 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/logic`
- [high] **模块 src/main/java/dev/voidcore/menu 风险分 8/10**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（108/159）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/menu`
- [high] **模块 src/main/java/dev/voidcore/modifier 风险分 6/10**：被 5 个模块依赖；位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/modifier`
- [high] **模块 src/main/java/dev/voidcore/parts 风险分 6/10**：位于依赖环上；未解析调用占比高（35/58）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/parts`
- [high] **模块 src/main/java/dev/voidcore/registry 风险分 8/10**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/registry`
- [high] **模块 src/main/java/dev/voidcore/upgrade 风险分 7/10**：被 9 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（4204 行） 证据：`src/main/java/dev/voidcore/upgrade`
- [high] **模块 src/main/java/dev/voidcore/upgrade/net 风险分 6/10**：位于依赖环上；未解析调用占比高（174/251）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/net`
- [medium] **文件级循环依赖（21 个文件）**：src/main/java/dev/voidcore/VoidCore.java → src/main/java/dev/voidcore/block/PowerCoreBlock.java → src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java → src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java → src/main/java/dev/voidcore/item/VoidTerminalPartItem.java → src/main/java/dev/voidcore/logic/NodeIds.java → src/main/java/dev/voidcore/logic/Payments.java → src/main/java/dev/voidcore/menu/PowerCoreMenu.java → src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java → src/main/java/dev/voidcore/parts/VoidTerminalPart.java → src/main/java/dev/voidcore/registry/ModBlockEntities.java → src/main/java/dev/voidcore/registry/ModBlocks.java → src/main/java/dev/voidcore/registry/ModCapabilities.java → src/main/java/dev/voidcore/registry/ModCreativeTabs.java → src/main/java/dev/voidcore/registry/ModDataComponents.java → src/main/java/dev/voidcore/registry/ModItems.java → src/main/java/dev/voidcore/registry/ModMenus.java → src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java → src/main/java/dev/voidcore/upgrade/UpgradeTreeHolder.java → src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java → src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java 证据：`src/main/java/dev/voidcore/VoidCore.java`、`src/main/java/dev/voidcore/block/PowerCoreBlock.java`、`src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java`、`src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java`、`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`、`src/main/java/dev/voidcore/logic/NodeIds.java`
- [medium] **缺少持续集成配置**：未发现 CI 工作流（GitHub Actions / GitLab CI 等），提交缺少自动化校验。 证据：`build.gradle`
- [medium] **缺少 lint / format 配置**：未发现 ESLint / Prettier / Ruff 等静态风格配置与命令。 证据：`build.gradle`
- [medium] **缺少类型检查**：未发现 TypeScript / mypy / pyright 等类型检查配置或命令。 证据：`build.gradle`
- [medium] **模块 src/main/java/dev/voidcore/block 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/block`
- [medium] **模块 src/main/java/dev/voidcore/compat/mekanism 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/compat/mekanism`
- [medium] **模块 src/main/java/dev/voidcore/event 风险分 3/10**：未解析调用占比高（55/79）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/event`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/client 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/client`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/layout 风险分 3/10**：未解析调用占比高（112/159）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/layout`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/server 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/server`
- [medium] **模块 src/test/java/dev/voidcore/modifier 风险分 3/10**：未解析调用占比高（1419/1874）；模块规模偏大（3465 行） 证据：`src/test/java/dev/voidcore/modifier`
- [medium] **模块 src/test/java/dev/voidcore/upgrade 风险分 3/10**：未解析调用占比高（1229/1674）；模块规模偏大（2821 行） 证据：`src/test/java/dev/voidcore/upgrade`
- [low] **存在调试语句残留**：共 358 处 console.log / debugger / print 等调试语句。 证据：`check-ide.ps1:143`、`check_tree.py:70`、`check_tree.py:71`
- [low] **TODO 堆积**：共 24 条 TODO/FIXME 等待处理。 证据：`AUTO_UPGRADE_QUEUE_DESIGN.md:133`、`CONFLICTS.md:200`、`M2_001_REPORT.md:201`
- [low] **模块 src/main/java/dev/voidcore/client 风险分 2/10**：该模块没有测试文件；模块规模偏大（2361 行） 证据：`src/main/java/dev/voidcore/client`
- [low] **模块 src/test/java/dev/voidcore/logic 风险分 2/10**：未解析调用占比高（553/740） 证据：`src/test/java/dev/voidcore/logic`
- [low] **代码中留有 24 条待办标记**：xxx: 9，todo: 8，hack: 1，note: 6 证据：`AUTO_UPGRADE_QUEUE_DESIGN.md:133`、`CONFLICTS.md:200`、`M2_001_REPORT.md:201`、`PLAN.md:867`、`SAVE_MIGRATION_CONTRACT.md:131`、`SIDE_CONFIG_DESIGN.md:373`、`UPGRADE_CONTENT_API.md:516`、`UPGRADE_TREE_MIGRATION_ANALYSIS.md:109`
- **高风险模块 `src/main/java/dev/voidcore`（score 9）**：被 14 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（141/154）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/blockentity`（score 8）**：被 8 个模块依赖；位于依赖环上；未解析调用占比高（251/402）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/menu`（score 8）**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（108/159）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/registry`（score 8）**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/logic`（score 7）**：被 10 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/upgrade`（score 7）**：被 9 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（4204 行）（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/item`（score 6）**：位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/modifier`（score 6）**：被 5 个模块依赖；位于依赖环上；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **TODO/FIXME 共 24 处**（来自扫描画像（.project-compass/scan.json））：示例 `AUTO_UPGRADE_QUEUE_DESIGN.md:133` 」 |（xxx）；`CONFLICTS.md:200` AE/t（AE/FE/离线）`、`投料速度: x.xxx /s`、**`带宽上限: x.x /s`**」——只有两组数，没有三态判定。<br>`PowerCoreScreen.java:183-190` [实测]：只画 `gui.voidcore.ae_per_tick` / `gui.voidcore.mode` …（xxx）；`M2_001_REPORT.md:201` / 占位 / 兼容风险（todo）；`PLAN.md:867` AE/t（AE/FE/离线）`、`投料速度: x.xxx /s`、`带宽上限: x.xx /s` |（xxx）；`SAVE_MIGRATION_CONTRACT.md:131` `），供存档与数据驱动层使用。 */（xxx）
- **分析告警**：文件超过单文件读取上限 262144 字节，只计 bytes 未统计 LOC 与信号：tools/data/energy_scenarios.csv
- **分析告警**：1 个文件超过单文件上限（262144 字节）被跳过。
- **循环依赖 1 处**（来自依赖图谱（project-compass.json:graph.stats））：首个环包含 `src/main/java/dev/voidcore` → `src/main/java/dev/voidcore/block` → `src/main/java/dev/voidcore/blockentity` → `src/main/java/dev/voidcore/compat/mekanism` → `src/main/java/dev/voidcore/item` → `src/main/java/dev/voidcore/logic` → `src/main/java/dev/voidcore/menu` → `src/main/java/dev/voidcore/modifier` → `src/main/java/dev/voidcore/parts` → `src/main/java/dev/voidcore/registry` → `src/main/java/dev/voidcore/upgrade` → `src/main/java/dev/voidcore/upgrade/client` → `src/main/java/dev/voidcore/upgrade/net` → `src/main/java/dev/voidcore/upgrade/server`
- **孤立文件 31 个**（来自依赖图谱（project-compass.json:graph.stats））：`check_tree.py`、`gen_tree.py`、`render_layout.py`、`render_tree.py`、`src/main/java/dev/voidcore/blockentity/FluidInputHandler.java`、`src/main/java/dev/voidcore/client/VoidPalette.java`

## 8. 下一步命令

本报告只做静态分析；下面命令按"先复现、再深入"的顺序排列：

| 预设 | 命令 | 来源 |
| --- | --- | --- |
| build | `gradle build` | `build.gradle` |
| test | `gradle test` | `build.gradle` |

按需继续：
- 查看分层架构与循环依赖：`ARCHITECTURE.md`
- 查看模块职责与关键符号：`MODULE_MAP.md`
- 查看关键流程时序：`KEY_FLOWS.md`
- 环境与配置准备：`GETTING_STARTED.md`
