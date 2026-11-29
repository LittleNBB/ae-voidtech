# ONBOARDING · void-core 上手报告

> **生成时间**：2026-11-29T10:23:15.160Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 39 / 文件 194 / 符号 4366 / 路由 0；流程 14 条；扫描告警 2 条。

> 目标：让新成员在 10 分钟内建立对项目的正确心智模型，并把每一条结论追溯到静态证据。

## 1. 项目一句话定位

这是一个以 **java** 为主的 **cli** 项目，生态：java(build.gradle)。

规模：模块 39 个 / 文件 194 个 / 源码文件 81 个 / 代码 46402 行 / 符号 4366 个 / 路由 0 条 / 流程 14 条。

证据：入口 `tools/CheckMekanismIsolation.java:1`、清单 `build.gradle:1`、文件样本 `.gitignore:1`、模块样本 `.gitignore:1`。

## 2. 技术栈与规模

| 维度 | 值 | 数据来源 |
| --- | --- | --- |
| 主要语言 | java(85 文件/21062 行)、markdown(46 文件/17052 行)、python(16 文件/5448 行)、text(20 文件/2265 行)、json(27 文件/575 行) | 来自扫描画像（.project-compass/scan.json） |
| 项目类型（kinds） | cli | 来自扫描画像（.project-compass/scan.json） |
| 生态与清单 | java@版本未标注（build.gradle） | 来自扫描画像（.project-compass/scan.json）；清单文件 `build.gradle:1` |
| 文件规模 | 文件 194 个，其中源码 81 个，总字节 4.4 MB | 来自扫描画像（.project-compass/scan.json） |
| 代码规模 | 46402 行，符号 4366 个 | 来自 IR 统计（project-compass.json:stats） |
| 模块与依赖 | 模块 39 个，模块依赖边 64 条，循环依赖 1 处 | 来自依赖图谱（project-compass.json:graph.stats） |
| 路由与入口 | 路由 0 条，入口 14 个 | 来自 IR 统计（project-compass.json:stats） |
| 测试 | 框架 JUnit、unittest，测试文件 20 个 | 来自扫描画像（.project-compass/scan.json） |
| 依赖 | 数据不足（未发现依赖清单） | 来自扫描画像（.project-compass/scan.json） |

## 3. 10 分钟上手路径

- **第 1 步：读 `README.md:1`**（项目说明） —— 为什么读：先建立业务语境：这个项目是做什么的
- **第 2 步：读 `build.gradle:1`**（依赖与脚本清单） —— 为什么读：搞清技术栈与可执行命令
- **第 3 步：读 `tools/CheckMekanismIsolation.java:84`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 4 步：读 `tools/crosscheck_validators.py:35`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 5 步：读 `tools/gen_textures.py:175`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 6 步：读 `src/main/java/dev/voidcore/VoidCore.java:1`**（核心模块 src/main/java/dev/voidcore） —— 为什么读：被 14 个模块依赖，是理解数据流的关键
- **第 7 步：读 `src/main/java/dev/voidcore/logic/CoreLink.java:1`**（核心模块 src/main/java/dev/voidcore/logic） —— 为什么读：被 9 个模块依赖，是理解数据流的关键
- **第 8 步：读 `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1`**（核心模块 src/main/java/dev/voidcore/blockentity） —— 为什么读：被 8 个模块依赖，是理解数据流的关键
- **第 9 步：读 `src/test/java/dev/voidcore/logic/CoreMathTest.java:1`**（测试用例） —— 为什么读：测试即行为说明，比注释可靠
- **第 10 步：读 `tools/CheckMekanismIsolation.java:48`**（关键流程：程序入口：tools/CheckMekanismIsolation.java） —— 为什么读：把静态结构串成一条真实调用链

## 4. 架构总览

```mermaid
flowchart TD
  %% 模块依赖图：节点 39 个 / 边 64 条，本次绘制 39 个节点
  n0["void-core · 19039 行 · 58 文件"]
  n1[".run · 50 行 · 2 文件"]
  n2["gradle/wrapper · 7 行 · 1 文件"]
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
  n19["src/main/resources · 7 行 · 1 文件"]
  n20["src/main/resources/META-INF · 53 行 · 1 文件"]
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
  n31["src/test/java/dev/voidcore/logic · 1245 行 · 5 文件 · 340 符号"]
  n32["src/test/java/dev/voidcore/modifier · 926 行 · 3 文件 · 272 符号"]
  n33["src/test/java/dev/voidcore/parts · 214 行 · 1 文件 · 41 符号"]
  n34["src/test/java/dev/voidcore/upgrade · 1853 行 · 6 文件 · 710 符号"]
  n35["src/test/java/dev/voidcore/upgrade/client · 302 行 · 1 文件 · 112 …"]
  n36["src/test/java/dev/voidcore/upgrade/net · 384 行 · 2 文件 · 78 符号"]
  n37["tools · 5619 行 · 18 文件 · 283 符号"]
  n38["tools/data · 101 行 · 2 文件"]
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
  n31 -->|2| n3
  n32 -->|1| n3
  n32 -->|1| n10
  n34 -->|1| n12
  n35 -->|1| n15
  n36 -->|1| n15
```

> 节点是模块（目录），边是模块依赖，`|weight|` 表示依赖条数；本次共 39 个模块、64 条模块依赖边。分层视图见 `ARCHITECTURE.md`。

## 5. 核心模块 Top 10

| # | 模块 | 类型 | LOC | 文件 | 符号 | 入度 | 出度 | 在环上 | 风险 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `src/main/java/dev/voidcore` | source | 569 | 2 | 113 | 14 | 4 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 2 | `src/main/java/dev/voidcore/blockentity` | source | 1783 | 4 | 227 | 8 | 5 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 3 | `src/main/java/dev/voidcore/registry` | source | 381 | 7 | 93 | 5 | 8 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 4 | `src/main/java/dev/voidcore/upgrade` | source | 3726 | 10 | 649 | 8 | 3 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 5 | `src/main/java/dev/voidcore/logic` | source | 2044 | 10 | 266 | 9 | 2 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 6 | `src/main/java/dev/voidcore/menu` | source | 1010 | 2 | 139 | 5 | 5 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 7 | `src/main/java/dev/voidcore/upgrade/net` | source | 1115 | 6 | 180 | 1 | 7 | 是（在环上） | low | 来自 IR 模块记录（project-compass.json:modules） |
| 8 | `src/main/java/dev/voidcore/client` | source | 2217 | 4 | 399 | 0 | 7 | 否 | low | 来自 IR 模块记录（project-compass.json:modules） |
| 9 | `src/main/java/dev/voidcore/upgrade/server` | source | 225 | 1 | 27 | 3 | 3 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 10 | `src/main/java/dev/voidcore/parts` | source | 385 | 1 | 65 | 2 | 3 | 是（在环上） | low | 来自 IR 模块记录（project-compass.json:modules） |

## 6. 按角色阅读路线

| 角色 | 关注点 | 推荐阅读路线 | 检查清单 |
| --- | --- | --- | --- |
| 后端 | HTTP/CLI 入口、路由与处理函数、服务与数据访问层 | 1. 阅读入口（main）（`tools/CheckMekanismIsolation.java:1`）<br>2. 阅读入口（cli）（`tools/crosscheck_validators.py:1`）<br>3. 阅读入口（cli）（`tools/gen_textures.py:1`）<br>4. 服务/处理层符号 handlerDoesNotDoubleEnqueue（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:113`） | - 确认全部 HTTP 路由与中间件（IR 记录 0 条）<br>- 核对入口启动方式与配置读取（`tools/CheckMekanismIsolation.java:1`）<br>- 检查服务层与数据访问层的边界是否清晰<br>- 排查 1 处循环依赖（见 ARCHITECTURE.md）<br>- 补充关键路径的集成测试 |
| 前端 | 页面与组件、样式与构建配置、前端入口 | 1. 该项目无明显前端证据 | - 确认项目是否真的没有前端代码<br>- 未发现构建配置：确认前端是否由后端模板直接渲染<br>- 未发现组件符号：确认是否有模板/静态页面<br>- 检查静态资源与样式是否被忽略规则排除 |
| 测试 | 测试框架、用例与夹具、覆盖率与端到端配置 | 1. 测试框架 JUnit（`src/test/java/dev/voidcore/logic/CoreMathTest.java:4`）<br>2. 测试框架 unittest（`tools/test_dag_rules.py:20`）<br>3. 测试用例 src/test/java/dev/voidcore/logic/CoreMathTest.java（`src/test/java/dev/voidcore/logic/CoreMathTest.java:1`）<br>4. 测试用例 src/test/java/dev/voidcore/logic/CostEntryCodecTest.java（`src/test/java/dev/voidcore/logic/CostEntryCodecTest.java:1`） | - 确认测试框架与运行器版本（JUnit、unittest）<br>- 统计测试用例规模（profile.tests.testFileCount=20，IR 命中 18 个文件）<br>- 未发现覆盖率配置：确认是否有隐形门槛<br>- 在本地复跑测试命令并记录耗时<br>- 为关键流程补端到端用例（见 KEY_FLOWS.md） |
| 运维/部署 | 容器镜像、CI/CD、基础设施即代码与运行命令 | 1. 运行 build：gradle build（`build.gradle:1`） | - 未发现容器定义：确认部署方式（裸机 / 平台托管）<br>- 未发现 CI 配置：确认是否依赖人工发布<br>- 核对镜像/运行时所需环境变量（见 GETTING_STARTED.md，报告不输出疑似密钥值）<br>- 确认生产启动命令与健康检查端点<br>- 未发现 IaC：确认基础设施变更是否有评审流程 |
| 数据 | 数据模型、迁移脚本、SQL 与持久化依赖 | 1. 迁移/模型文件 CONTACT_MODEL.md（`CONTACT_MODEL.md:1`）<br>2. 迁移/模型文件 COST_DATAFORM_RESEARCH.md（`COST_DATAFORM_RESEARCH.md:1`）<br>3. 迁移/模型文件 ENERGY_ECONOMY_MODEL.md（`ENERGY_ECONOMY_MODEL.md:1`）<br>4. 数据访问模块 src/main/resources/assets/voidcore/models/block（`src/main/resources/assets/voidcore/models/block/power_core.json:1`） | - 梳理数据模型与迁移顺序（SQL 0 个 / 模型迁移 20 个）<br>- 未发现持久化依赖：确认数据访问方式<br>- 确认迁移在部署流程中的执行时机与回滚方案<br>- 检查敏感配置是否只走环境变量（报告不输出值） |

## 7. 风险与 TODO 摘要

- **[P1] 缺少依赖锁定文件**：未发现 package-lock.json / pnpm-lock.yaml / poetry.lock / Cargo.lock 等锁定文件，构建不可复现。 证据：`build.gradle`
- **[P2] 缺少持续集成配置**：未发现 CI 工作流（GitHub Actions / GitLab CI 等），提交缺少自动化校验。 证据：`build.gradle`
- **[P2] 缺少 lint / format 配置**：未发现 ESLint / Prettier / Ruff 等静态风格配置与命令。 证据：`build.gradle`
- **[P2] 缺少类型检查**：未发现 TypeScript / mypy / pyright 等类型检查配置或命令。 证据：`build.gradle`
- **[P3] TODO 堆积**：共 24 条 TODO/FIXME 等待处理。 证据：`AUTO_UPGRADE_QUEUE_DESIGN.md:133`、`CONFLICTS.md:200`、`M2_001_REPORT.md:201`
- **[P3] 存在调试语句残留**：共 256 处 console.log / debugger / print 等调试语句。 证据：`check-ide.ps1:143`、`dev-reload.ps1:14`、`dev-reload.ps1:42`
- [high] **缺少依赖锁定文件**：未发现 package-lock.json / pnpm-lock.yaml / poetry.lock / Cargo.lock 等锁定文件，构建不可复现。 证据：`build.gradle`
- [high] **模块 src/main/java/dev/voidcore 风险分 9/10**：被 14 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（141/154）；该模块没有测试文件 证据：`src/main/java/dev/voidcore`
- [high] **模块 src/main/java/dev/voidcore/blockentity 风险分 6/10**：被 8 个模块依赖；位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/blockentity`
- [high] **模块 src/main/java/dev/voidcore/item 风险分 6/10**：位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/item`
- [high] **模块 src/main/java/dev/voidcore/logic 风险分 7/10**：被 9 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（2044 行） 证据：`src/main/java/dev/voidcore/logic`
- [high] **模块 src/main/java/dev/voidcore/menu 风险分 8/10**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（94/141）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/menu`
- [high] **模块 src/main/java/dev/voidcore/parts 风险分 6/10**：位于依赖环上；未解析调用占比高（35/58）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/parts`
- [high] **模块 src/main/java/dev/voidcore/registry 风险分 8/10**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/registry`
- [high] **模块 src/main/java/dev/voidcore/upgrade 风险分 7/10**：被 8 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（3726 行） 证据：`src/main/java/dev/voidcore/upgrade`
- [high] **模块 src/main/java/dev/voidcore/upgrade/net 风险分 6/10**：位于依赖环上；未解析调用占比高（165/247）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/net`
- [medium] **文件级循环依赖（21 个文件）**：src/main/java/dev/voidcore/VoidCore.java → src/main/java/dev/voidcore/block/PowerCoreBlock.java → src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java → src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java → src/main/java/dev/voidcore/item/VoidTerminalPartItem.java → src/main/java/dev/voidcore/logic/Payments.java → src/main/java/dev/voidcore/logic/UpgradeTree.java → src/main/java/dev/voidcore/menu/PowerCoreMenu.java → src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java → src/main/java/dev/voidcore/parts/VoidTerminalPart.java → src/main/java/dev/voidcore/registry/ModBlockEntities.java → src/main/java/dev/voidcore/registry/ModBlocks.java → src/main/java/dev/voidcore/registry/ModCapabilities.java → src/main/java/dev/voidcore/registry/ModCreativeTabs.java → src/main/java/dev/voidcore/registry/ModDataComponents.java → src/main/java/dev/voidcore/registry/ModItems.java → src/main/java/dev/voidcore/registry/ModMenus.java → src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java → src/main/java/dev/voidcore/upgrade/UpgradeTreeHolder.java → src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java → src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java 证据：`src/main/java/dev/voidcore/VoidCore.java`、`src/main/java/dev/voidcore/block/PowerCoreBlock.java`、`src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java`、`src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java`、`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`、`src/main/java/dev/voidcore/logic/Payments.java`
- [medium] **缺少持续集成配置**：未发现 CI 工作流（GitHub Actions / GitLab CI 等），提交缺少自动化校验。 证据：`build.gradle`
- [medium] **缺少 lint / format 配置**：未发现 ESLint / Prettier / Ruff 等静态风格配置与命令。 证据：`build.gradle`
- [medium] **缺少类型检查**：未发现 TypeScript / mypy / pyright 等类型检查配置或命令。 证据：`build.gradle`
- [medium] **模块 src/main/java/dev/voidcore/block 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/block`
- [medium] **模块 src/main/java/dev/voidcore/compat/mekanism 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/compat/mekanism`
- [medium] **模块 src/main/java/dev/voidcore/event 风险分 3/10**：未解析调用占比高（55/79）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/event`
- [medium] **模块 src/main/java/dev/voidcore/modifier 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/modifier`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/client 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/client`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/server 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/server`
- [low] **存在调试语句残留**：共 256 处 console.log / debugger / print 等调试语句。 证据：`check-ide.ps1:143`、`dev-reload.ps1:14`、`dev-reload.ps1:42`
- [low] **TODO 堆积**：共 24 条 TODO/FIXME 等待处理。 证据：`AUTO_UPGRADE_QUEUE_DESIGN.md:133`、`CONFLICTS.md:200`、`M2_001_REPORT.md:201`
- [low] **模块 src/main/java/dev/voidcore/client 风险分 2/10**：该模块没有测试文件；模块规模偏大（2217 行） 证据：`src/main/java/dev/voidcore/client`
- [low] **模块 src/test/java/dev/voidcore/logic 风险分 2/10**：未解析调用占比高（550/695） 证据：`src/test/java/dev/voidcore/logic`
- [low] **模块 src/test/java/dev/voidcore/modifier 风险分 2/10**：未解析调用占比高（440/574） 证据：`src/test/java/dev/voidcore/modifier`
- [low] **模块 src/test/java/dev/voidcore/parts 风险分 2/10**：未解析调用占比高（74/89） 证据：`src/test/java/dev/voidcore/parts`
- [low] **模块 src/test/java/dev/voidcore/upgrade 风险分 2/10**：未解析调用占比高（915/1265） 证据：`src/test/java/dev/voidcore/upgrade`
- [low] **代码中留有 24 条待办标记**：xxx: 9，todo: 8，hack: 1，note: 6 证据：`AUTO_UPGRADE_QUEUE_DESIGN.md:133`、`CONFLICTS.md:200`、`M2_001_REPORT.md:201`、`PLAN.md:867`、`SAVE_MIGRATION_CONTRACT.md:131`、`SIDE_CONFIG_DESIGN.md:373`、`UPGRADE_TREE_MIGRATION_ANALYSIS.md:109`、`UPGRADE_TREE_MIGRATION_ANALYSIS.md:110`
- **高风险模块 `src/main/java/dev/voidcore`（score 9）**：被 14 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（141/154）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/menu`（score 8）**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（94/141）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/registry`（score 8）**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/logic`（score 7）**：被 9 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（2044 行）（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/upgrade`（score 7）**：被 8 个模块依赖；位于依赖环上；该模块没有测试文件；模块规模偏大（3726 行）（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/blockentity`（score 6）**：被 8 个模块依赖；位于依赖环上；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/item`（score 6）**：位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/parts`（score 6）**：位于依赖环上；未解析调用占比高（35/58）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **TODO/FIXME 共 24 处**（来自扫描画像（.project-compass/scan.json））：示例 `AUTO_UPGRADE_QUEUE_DESIGN.md:133` 」 |（xxx）；`CONFLICTS.md:200` AE/t（AE/FE/离线）`、`投料速度: x.xxx /s`、**`带宽上限: x.x /s`**」——只有两组数，没有三态判定。<br>`PowerCoreScreen.java:183-190` [实测]：只画 `gui.voidcore.ae_per_tick` / `gui.voidcore.mode` …（xxx）；`M2_001_REPORT.md:201` / 占位 / 兼容风险（todo）；`PLAN.md:867` AE/t（AE/FE/离线）`、`投料速度: x.xxx /s`、`带宽上限: x.xx /s` |（xxx）；`SAVE_MIGRATION_CONTRACT.md:131` `），供存档与数据驱动层使用。 */（xxx）
- **分析告警**：文件超过单文件读取上限 262144 字节，只计 bytes 未统计 LOC 与信号：tools/data/energy_scenarios.csv
- **分析告警**：1 个文件超过单文件上限（262144 字节）被跳过。
- **循环依赖 1 处**（来自依赖图谱（project-compass.json:graph.stats））：首个环包含 `src/main/java/dev/voidcore` → `src/main/java/dev/voidcore/block` → `src/main/java/dev/voidcore/blockentity` → `src/main/java/dev/voidcore/compat/mekanism` → `src/main/java/dev/voidcore/item` → `src/main/java/dev/voidcore/logic` → `src/main/java/dev/voidcore/menu` → `src/main/java/dev/voidcore/modifier` → `src/main/java/dev/voidcore/parts` → `src/main/java/dev/voidcore/registry` → `src/main/java/dev/voidcore/upgrade` → `src/main/java/dev/voidcore/upgrade/client` → `src/main/java/dev/voidcore/upgrade/net` → `src/main/java/dev/voidcore/upgrade/server`
- **孤立文件 22 个**（来自依赖图谱（project-compass.json:graph.stats））：`src/main/java/dev/voidcore/blockentity/FluidInputHandler.java`、`src/main/java/dev/voidcore/client/VoidPalette.java`、`src/main/java/dev/voidcore/logic/UpgradeLevelData.java`、`src/main/java/dev/voidcore/modifier/FactorContribution.java`、`src/main/java/dev/voidcore/modifier/FactorDef.java`、`src/main/java/dev/voidcore/modifier/FactorMerger.java`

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
