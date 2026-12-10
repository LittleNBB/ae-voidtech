# ONBOARDING · void-core 上手报告

> **生成时间**：2026-11-30T12:39:51.724Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 53 / 文件 435 / 符号 10010 / 路由 0；流程 14 条；扫描告警 2 条。

> 目标：让新成员在 10 分钟内建立对项目的正确心智模型，并把每一条结论追溯到静态证据。

## 1. 项目一句话定位

这是一个以 **java** 为主的 **cli** 项目，生态：java(build.gradle)。

规模：模块 53 个 / 文件 435 个 / 源码文件 133 个 / 代码 86885 行 / 符号 10010 个 / 路由 0 条 / 流程 14 条。

证据：入口 `diag_crossings.py:1`、清单 `build.gradle:1`、文件样本 `.gitignore:1`、模块样本 `.gitignore:1`。

## 2. 技术栈与规模

| 维度 | 值 | 数据来源 |
| --- | --- | --- |
| 主要语言 | java(169 文件/49114 行)、markdown(60 文件/22688 行)、python(24 文件/7223 行)、json(162 文件/5558 行)、text(21 文件/2302 行) | 来自扫描画像（.project-compass/scan.json） |
| 项目类型（kinds） | cli | 来自扫描画像（.project-compass/scan.json） |
| 生态与清单 | java@版本未标注（build.gradle） | 来自扫描画像（.project-compass/scan.json）；清单文件 `build.gradle:1` |
| 文件规模 | 文件 435 个，其中源码 133 个，总字节 6.3 MB | 来自扫描画像（.project-compass/scan.json） |
| 代码规模 | 86885 行，符号 10010 个 | 来自 IR 统计（project-compass.json:stats） |
| 模块与依赖 | 模块 53 个，模块依赖边 86 条，循环依赖 1 处 | 来自依赖图谱（project-compass.json:graph.stats） |
| 路由与入口 | 路由 0 条，入口 18 个 | 来自 IR 统计（project-compass.json:stats） |
| 测试 | 框架 JUnit、unittest，测试文件 60 个 | 来自扫描画像（.project-compass/scan.json） |
| 依赖 | 数据不足（未发现依赖清单） | 来自扫描画像（.project-compass/scan.json） |

## 3. 10 分钟上手路径

- **第 1 步：读 `README.md:1`**（项目说明） —— 为什么读：先建立业务语境：这个项目是做什么的
- **第 2 步：读 `build.gradle:1`**（依赖与脚本清单） —— 为什么读：搞清技术栈与可执行命令
- **第 3 步：读 `diag_crossings.py:200`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 4 步：读 `measure_tree.py:22`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 5 步：读 `tools/CheckMekanismIsolation.java:84`**（程序入口） —— 为什么读：程序从这里启动，读完它就知道全局装配方式
- **第 6 步：读 `src/main/java/dev/voidcore/VoidCore.java:1`**（核心模块 src/main/java/dev/voidcore） —— 为什么读：被 17 个模块依赖，是理解数据流的关键
- **第 7 步：读 `src/main/java/dev/voidcore/blockentity/ChemicalInputPort.java:1`**（核心模块 src/main/java/dev/voidcore/blockentity） —— 为什么读：被 11 个模块依赖，是理解数据流的关键
- **第 8 步：读 `src/main/java/dev/voidcore/logic/CoreLink.java:1`**（核心模块 src/main/java/dev/voidcore/logic） —— 为什么读：被 11 个模块依赖，是理解数据流的关键
- **第 9 步：读 `src/test/java/dev/voidcore/logic/CoreMathTest.java:1`**（测试用例） —— 为什么读：测试即行为说明，比注释可靠
- **第 10 步：读 `diag_crossings.py:289`**（关键流程：CLI 入口：diag_crossings.py） —— 为什么读：把静态结构串成一条真实调用链

## 4. 架构总览

```mermaid
flowchart TD
  %% 模块依赖图：节点 53 个 / 边 86 条，本次绘制 40 个节点
  n0["void-core · 3624 行 · 20 文件 · 31 符号"]
  n1[".run · 50 行 · 2 文件"]
  n2["docs · 252 行 · 1 文件"]
  n3["docs/archive · 3069 行 · 10 文件"]
  n4["docs/design · 7071 行 · 17 文件"]
  n5["docs/plan · 4700 行 · 13 文件"]
  n6["docs/reports · 2643 行 · 8 文件"]
  n7["docs/research · 4876 行 · 10 文件"]
  n8["gradle/wrapper · 7 行 · 1 文件"]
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
  n29["src/main/resources · 7 行 · 1 文件"]
  n30["src/main/resources/META-INF · 53 行 · 1 文件"]
  n31["src/main/resources/assets/voidcore/blockstates · 14 行 · 2 文件"]
  n32["src/main/resources/assets/voidcore/lang · 738 行 · 2 文件"]
  n33["src/test/java/dev/voidcore/logic · 1419 行 · 5 文件 · 384 符号"]
  n34["src/test/java/dev/voidcore/modifier · 3465 行 · 9 文件 · 934 符号"]
  n35["src/test/java/dev/voidcore/upgrade · 2821 行 · 9 文件 · 929 符号"]
  n36["src/test/java/dev/voidcore/upgrade/client · 602 行 · 2 文件 · 182 …"]
  n37["src/test/java/dev/voidcore/upgrade/net · 507 行 · 2 文件 · 98 符号"]
  n38["src/test/java/dev/voidcore/upgrade/queue · 3718 行 · 12 文件 · 104…"]
  n39["src/test/java/dev/voidcore/upgrade/queue/craft · 4771 行 · 13 文件…"]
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
  n33 -->|2| n9
  n33 -->|1| n19
  n34 -->|2| n9
  n34 -->|3| n17
  n34 -->|4| n22
  n35 -->|1| n17
  n35 -->|7| n19
  n36 -->|1| n22
  n37 -->|1| n22
  n38 -->|2| n27
  n39 -->|1| n26
  %% （已省略 13 个节点）按 fanIn+fanOut 排序仅保留连接度最高的 40 个节点，被省略节点相关的边未绘制
```

> 节点是模块（目录），边是模块依赖，`|weight|` 表示依赖条数；本次共 53 个模块、86 条模块依赖边。分层视图见 `ARCHITECTURE.md`。

## 5. 核心模块 Top 10

| # | 模块 | 类型 | LOC | 文件 | 符号 | 入度 | 出度 | 在环上 | 风险 | 数据来源 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | `src/main/java/dev/voidcore` | source | 596 | 2 | 119 | 17 | 4 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 2 | `src/main/java/dev/voidcore/blockentity` | source | 2949 | 4 | 379 | 11 | 5 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 3 | `src/main/java/dev/voidcore/logic` | source | 1902 | 10 | 246 | 11 | 3 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 4 | `src/main/java/dev/voidcore/upgrade` | source | 4204 | 11 | 702 | 10 | 3 | 是（在环上） | high | 来自 IR 模块记录（project-compass.json:modules） |
| 5 | `src/main/java/dev/voidcore/registry` | source | 381 | 7 | 93 | 5 | 8 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 6 | `src/main/java/dev/voidcore/upgrade/net` | source | 2357 | 13 | 353 | 3 | 9 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 7 | `src/main/java/dev/voidcore/menu` | source | 1203 | 3 | 161 | 5 | 5 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |
| 8 | `src/main/java/dev/voidcore/client` | source | 3243 | 5 | 563 | 0 | 8 | 否 | low | 来自 IR 模块记录（project-compass.json:modules） |
| 9 | `src/main/java/dev/voidcore/upgrade/queue` | source | 3652 | 16 | 316 | 2 | 6 | 是（在环上） | low | 来自 IR 模块记录（project-compass.json:modules） |
| 10 | `src/main/java/dev/voidcore/upgrade/queue/craft` | source | 3679 | 12 | 527 | 4 | 3 | 是（在环上） | medium | 来自 IR 模块记录（project-compass.json:modules） |

## 6. 按角色阅读路线

| 角色 | 关注点 | 推荐阅读路线 | 检查清单 |
| --- | --- | --- | --- |
| 后端 | HTTP/CLI 入口、路由与处理函数、服务与数据访问层 | 1. 阅读入口（cli）（`diag_crossings.py:1`）<br>2. 阅读入口（cli）（`measure_tree.py:1`）<br>3. 阅读入口（main）（`tools/CheckMekanismIsolation.java:1`）<br>4. 服务/处理层符号 handlerDoesNotDoubleEnqueue（`src/test/java/dev/voidcore/upgrade/net/UpgradeBuyRequestChannelTest.java:113`） | - 确认全部 HTTP 路由与中间件（IR 记录 0 条）<br>- 核对入口启动方式与配置读取（`diag_crossings.py:1`）<br>- 检查服务层与数据访问层的边界是否清晰<br>- 排查 1 处循环依赖（见 ARCHITECTURE.md）<br>- 补充关键路径的集成测试 |
| 前端 | 页面与组件、样式与构建配置、前端入口 | 1. 该项目无明显前端证据 | - 确认项目是否真的没有前端代码<br>- 未发现构建配置：确认前端是否由后端模板直接渲染<br>- 未发现组件符号：确认是否有模板/静态页面<br>- 检查静态资源与样式是否被忽略规则排除 |
| 测试 | 测试框架、用例与夹具、覆盖率与端到端配置 | 1. 测试框架 JUnit（`src/test/java/dev/voidcore/logic/CoreMathTest.java:5`）<br>2. 测试框架 unittest（`tools/test_dag_rules.py:20`）<br>3. 测试用例 src/test/java/dev/voidcore/logic/CoreMathTest.java（`src/test/java/dev/voidcore/logic/CoreMathTest.java:1`）<br>4. 测试用例 src/test/java/dev/voidcore/logic/CostEntryCodecTest.java（`src/test/java/dev/voidcore/logic/CostEntryCodecTest.java:1`） | - 确认测试框架与运行器版本（JUnit、unittest）<br>- 统计测试用例规模（profile.tests.testFileCount=60，IR 命中 58 个文件）<br>- 未发现覆盖率配置：确认是否有隐形门槛<br>- 在本地复跑测试命令并记录耗时<br>- 为关键流程补端到端用例（见 KEY_FLOWS.md） |
| 运维/部署 | 容器镜像、CI/CD、基础设施即代码与运行命令 | 1. 运行 build：gradle build（`build.gradle:1`） | - 未发现容器定义：确认部署方式（裸机 / 平台托管）<br>- 未发现 CI 配置：确认是否依赖人工发布<br>- 核对镜像/运行时所需环境变量（见 GETTING_STARTED.md，报告不输出疑似密钥值）<br>- 确认生产启动命令与健康检查端点<br>- 未发现 IaC：确认基础设施变更是否有评审流程 |
| 数据 | 数据模型、迁移脚本、SQL 与持久化依赖 | 1. 迁移/模型文件 docs/archive/PHASE3_MIGRATION_DESIGN.md（`docs/archive/PHASE3_MIGRATION_DESIGN.md:1`）<br>2. 迁移/模型文件 docs/design/CONTACT_MODEL.md（`docs/design/CONTACT_MODEL.md:1`）<br>3. 迁移/模型文件 docs/design/ENERGY_ECONOMY_MODEL.md（`docs/design/ENERGY_ECONOMY_MODEL.md:1`）<br>4. 数据访问模块 src/main/resources/assets/voidcore/models/block（`src/main/resources/assets/voidcore/models/block/power_core.json:1`） | - 梳理数据模型与迁移顺序（SQL 0 个 / 模型迁移 25 个）<br>- 未发现持久化依赖：确认数据访问方式<br>- 确认迁移在部署流程中的执行时机与回滚方案<br>- 检查敏感配置是否只走环境变量（报告不输出值） |

## 7. 风险与 TODO 摘要

- **[P1] 缺少依赖锁定文件**：未发现 package-lock.json / pnpm-lock.yaml / poetry.lock / Cargo.lock 等锁定文件，构建不可复现。 证据：`build.gradle`
- **[P2] 缺少持续集成配置**：未发现 CI 工作流（GitHub Actions / GitLab CI 等），提交缺少自动化校验。 证据：`build.gradle`
- **[P2] 缺少 lint / format 配置**：未发现 ESLint / Prettier / Ruff 等静态风格配置与命令。 证据：`build.gradle`
- **[P2] 缺少类型检查**：未发现 TypeScript / mypy / pyright 等类型检查配置或命令。 证据：`build.gradle`
- **[P3] TODO 堆积**：共 33 条 TODO/FIXME 等待处理。 证据：`check-isolation.gradle:29`、`docs/INDEX.md:230`、`docs/archive/PLAN.md:867`
- **[P3] 存在调试语句残留**：共 388 处 console.log / debugger / print 等调试语句。 证据：`check-ide.ps1:143`、`check_tree.py:70`、`check_tree.py:71`
- [high] **缺少依赖锁定文件**：未发现 package-lock.json / pnpm-lock.yaml / poetry.lock / Cargo.lock 等锁定文件，构建不可复现。 证据：`build.gradle`
- [high] **模块 src/main/java/dev/voidcore 风险分 9/10**：被 17 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（149/162）；该模块没有测试文件 证据：`src/main/java/dev/voidcore`
- [high] **模块 src/main/java/dev/voidcore/blockentity 风险分 10/10**：被 11 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（375/601）；该模块没有测试文件；模块规模偏大（2949 行） 证据：`src/main/java/dev/voidcore/blockentity`
- [high] **模块 src/main/java/dev/voidcore/item 风险分 6/10**：位于依赖环上；未解析调用占比高（9/11）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/item`
- [high] **模块 src/main/java/dev/voidcore/logic 风险分 7/10**：被 11 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/logic`
- [high] **模块 src/main/java/dev/voidcore/menu 风险分 8/10**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（111/162）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/menu`
- [high] **模块 src/main/java/dev/voidcore/modifier 风险分 6/10**：被 5 个模块依赖；位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/modifier`
- [high] **模块 src/main/java/dev/voidcore/parts 风险分 6/10**：位于依赖环上；未解析调用占比高（35/58）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/parts`
- [high] **模块 src/main/java/dev/voidcore/registry 风险分 8/10**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/registry`
- [high] **模块 src/main/java/dev/voidcore/upgrade 风险分 8/10**：被 10 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件；模块规模偏大（4204 行） 证据：`src/main/java/dev/voidcore/upgrade`
- [high] **模块 src/main/java/dev/voidcore/upgrade/net 风险分 7/10**：位于依赖环上；未解析调用占比高（355/523）；该模块没有测试文件；模块规模偏大（2357 行） 证据：`src/main/java/dev/voidcore/upgrade/net`
- [high] **模块 src/main/java/dev/voidcore/upgrade/queue 风险分 7/10**：位于依赖环上；未解析调用占比高（278/444）；该模块没有测试文件；模块规模偏大（3652 行） 证据：`src/main/java/dev/voidcore/upgrade/queue`
- [high] **模块 src/main/java/dev/voidcore/upgrade/queue/craft 风险分 7/10**：位于依赖环上；未解析调用占比高（473/769）；该模块没有测试文件；模块规模偏大（3679 行） 证据：`src/main/java/dev/voidcore/upgrade/queue/craft`
- [medium] **文件级循环依赖（21 个文件）**：src/main/java/dev/voidcore/VoidCore.java → src/main/java/dev/voidcore/block/PowerCoreBlock.java → src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java → src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java → src/main/java/dev/voidcore/item/VoidTerminalPartItem.java → src/main/java/dev/voidcore/logic/NodeIds.java → src/main/java/dev/voidcore/logic/Payments.java → src/main/java/dev/voidcore/menu/PowerCoreMenu.java → src/main/java/dev/voidcore/menu/UpgradeTreeMenu.java → src/main/java/dev/voidcore/parts/VoidTerminalPart.java → src/main/java/dev/voidcore/registry/ModBlockEntities.java → src/main/java/dev/voidcore/registry/ModBlocks.java → src/main/java/dev/voidcore/registry/ModCapabilities.java → src/main/java/dev/voidcore/registry/ModCreativeTabs.java → src/main/java/dev/voidcore/registry/ModDataComponents.java → src/main/java/dev/voidcore/registry/ModItems.java → src/main/java/dev/voidcore/registry/ModMenus.java → src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java → src/main/java/dev/voidcore/upgrade/UpgradeTreeHolder.java → src/main/java/dev/voidcore/upgrade/net/UpgradeTreeSyncSender.java → src/main/java/dev/voidcore/upgrade/server/ServerUpgradeAccess.java 证据：`src/main/java/dev/voidcore/VoidCore.java`、`src/main/java/dev/voidcore/block/PowerCoreBlock.java`、`src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java`、`src/main/java/dev/voidcore/compat/mekanism/MekanismCompat.java`、`src/main/java/dev/voidcore/item/VoidTerminalPartItem.java`、`src/main/java/dev/voidcore/logic/NodeIds.java`
- [medium] **缺少持续集成配置**：未发现 CI 工作流（GitHub Actions / GitLab CI 等），提交缺少自动化校验。 证据：`build.gradle`
- [medium] **缺少 lint / format 配置**：未发现 ESLint / Prettier / Ruff 等静态风格配置与命令。 证据：`build.gradle`
- [medium] **缺少类型检查**：未发现 TypeScript / mypy / pyright 等类型检查配置或命令。 证据：`build.gradle`
- [medium] **模块 src/main/java/dev/voidcore/block 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/block`
- [medium] **模块 src/main/java/dev/voidcore/command 风险分 3/10**：未解析调用占比高（207/278）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/command`
- [medium] **模块 src/main/java/dev/voidcore/compat/mekanism 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/compat/mekanism`
- [medium] **模块 src/main/java/dev/voidcore/event 风险分 3/10**：未解析调用占比高（55/79）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/event`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/client 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/client`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/layout 风险分 3/10**：未解析调用占比高（146/236）；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/layout`
- [medium] **模块 src/main/java/dev/voidcore/upgrade/server 风险分 4/10**：位于依赖环上；该模块没有测试文件 证据：`src/main/java/dev/voidcore/upgrade/server`
- [medium] **模块 src/test/java/dev/voidcore/modifier 风险分 3/10**：未解析调用占比高（1419/1874）；模块规模偏大（3465 行） 证据：`src/test/java/dev/voidcore/modifier`
- [low] **存在调试语句残留**：共 388 处 console.log / debugger / print 等调试语句。 证据：`check-ide.ps1:143`、`check_tree.py:70`、`check_tree.py:71`
- [low] **TODO 堆积**：共 33 条 TODO/FIXME 等待处理。 证据：`check-isolation.gradle:29`、`docs/INDEX.md:230`、`docs/archive/PLAN.md:867`
- [low] **代码中留有 33 条待办标记**：xxx: 15，hack: 1，todo: 11，note: 6 证据：`check-isolation.gradle:29`、`docs/INDEX.md:230`、`docs/archive/PLAN.md:867`、`docs/archive/SIDE_CONFIG_DESIGN.md:373`、`docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md:139`、`docs/design/QUEUE_GUI_DESIGN.md:61`、`docs/design/SAVE_MIGRATION_CONTRACT.md:131`、`docs/design/UPGRADE_CONTENT_API.md:516`
- **高风险模块 `src/main/java/dev/voidcore/blockentity`（score 10）**：被 11 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（375/601）；该模块没有测试文件；模块规模偏大（2949 行）（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore`（score 9）**：被 17 个模块依赖（高扇入）；位于依赖环上；未解析调用占比高（149/162）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/menu`（score 8）**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（111/162）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/registry`（score 8）**：被 5 个模块依赖；位于依赖环上；未解析调用占比高（58/77）；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/upgrade`（score 8）**：被 10 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件；模块规模偏大（4204 行）（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/logic`（score 7）**：被 11 个模块依赖（高扇入）；位于依赖环上；该模块没有测试文件（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/upgrade/net`（score 7）**：位于依赖环上；未解析调用占比高（355/523）；该模块没有测试文件；模块规模偏大（2357 行）（来自依赖图谱（project-compass.json:graph.stats））
- **高风险模块 `src/main/java/dev/voidcore/upgrade/queue`（score 7）**：位于依赖环上；未解析调用占比高（278/444）；该模块没有测试文件；模块规模偏大（3652 行）（来自依赖图谱（project-compass.json:graph.stats））
- **TODO/FIXME 共 33 处**（来自扫描画像（.project-compass/scan.json））：示例 `check-isolation.gradle:29` " 与 "Lmekanism/xxx;"。（xxx）；`docs/INDEX.md:230` ` 是文档标识，不是引用）（xxx）；`docs/archive/PLAN.md:867` AE/t（AE/FE/离线）`、`投料速度: x.xxx /s`、`带宽上限: x.xx /s` |（xxx）；`docs/archive/SIDE_CONFIG_DESIGN.md:373` （hack）；`docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md:139` 」 |（xxx）
- **分析告警**：文件超过单文件读取上限 262144 字节，只计 bytes 未统计 LOC 与信号：tools/data/energy_scenarios.csv
- **分析告警**：1 个文件超过单文件上限（262144 字节）被跳过。
- **循环依赖 1 处**（来自依赖图谱（project-compass.json:graph.stats））：首个环包含 `src/main/java/dev/voidcore` → `src/main/java/dev/voidcore/block` → `src/main/java/dev/voidcore/blockentity` → `src/main/java/dev/voidcore/compat/mekanism` → `src/main/java/dev/voidcore/item` → `src/main/java/dev/voidcore/logic` → `src/main/java/dev/voidcore/menu` → `src/main/java/dev/voidcore/modifier` → `src/main/java/dev/voidcore/parts` → `src/main/java/dev/voidcore/registry` → `src/main/java/dev/voidcore/upgrade` → `src/main/java/dev/voidcore/upgrade/client` → `src/main/java/dev/voidcore/upgrade/net` → `src/main/java/dev/voidcore/upgrade/queue` → `src/main/java/dev/voidcore/upgrade/queue/craft` → `src/main/java/dev/voidcore/upgrade/server`
- **孤立文件 70 个**（来自依赖图谱（project-compass.json:graph.stats））：`check_tree.py`、`gen_tree.py`、`render_layout.py`、`src/main/java/dev/voidcore/blockentity/FluidInputHandler.java`、`src/main/java/dev/voidcore/client/VoidPalette.java`、`src/main/java/dev/voidcore/menu/BitPacking.java`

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
