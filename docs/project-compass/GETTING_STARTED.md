# GETTING_STARTED · void-core 环境与运行

> **生成时间**：2026-11-29T10:23:15.160Z ｜ **项目**：`void-core` ｜ **工具版本**：dsh-project-compass@0.1.2
> **证据口径**：文件级事实标注真实静态证据（`path:line` / `path#symbol`，整文件级引用统一记为 `path:1`）；**聚合类数字**（规模、计数、环数、语言分布等）只标注数据来源（`project-compass.json` / `.project-compass/scan.json`），不借用源文件当证据。无证据的推断显式标注"未验证"。
> **LLM 参与**：否 —— 本报告全部结论来自静态证据，未调用 LLM
> **验证器**：丢弃 0 条无静态证据支撑的声明。
> **数据来源**：IR：模块 39 / 文件 194 / 符号 4366 / 路由 0；流程 14 条；扫描告警 2 条。

> 命令全部来自静态扫描到的清单脚本（标注来源）；报告不会输出任何疑似密钥的值，只列出位置。

## 1. 环境要求

| 维度 | 要求 | 备注 | 证据 |
| --- | --- | --- | --- |
| java | java 运行时（版本以 build.gradle 为准） | 清单版本 未标注 | `build.gradle:1` |
| 运行形态 | 入口 `tools/CheckMekanismIsolation.java`（main） | public static void main (行 48) | `tools/CheckMekanismIsolation.java:1` |
| 测试运行时 | JUnit、unittest | — | `src/test/java/dev/voidcore/logic/CoreMathTest.java:4` |

## 2. 上手流程

```mermaid
flowchart LR
  n0["准备环境：java"]
  n1["安装依赖：未发现命令"]
  n2["配置环境变量：1 个配置文件"]
  n3["构建：gradle build"]
  n4["运行测试：gradle test"]
  n5["启动服务：未发现命令"]
  n0 --> n1
  n1 --> n2
  n2 --> n3
  n3 --> n4
  n4 --> n5
```

> 流程由扫描到的清单脚本推导（缺失的步骤标注"未发现命令"，需要人工补齐）。

## 3. 安装 / 构建 / 运行 / 测试

| 用途 | 命令 | 来源 | 证据 |
| --- | --- | --- | --- |
| 构建 | `gradle build` | `build.gradle` | `build.gradle:1` |
| 单元测试 | `gradle test` | `build.gradle` | `build.gradle:1` |

> 未发现这些预设命令：`install`、`dev`、`start`；如需补充，请先在清单文件的 scripts 中定义，再重新运行分析。

## 4. 配置项与必需环境变量

配置来源文件（只列位置，报告不读取内容）：

| 文件 | 类型 | 证据 |
| --- | --- | --- |
| `settings.gradle` | app | `settings.gradle:1` |

环境变量准备建议（**未验证**，需人工核对配置样例文件）：

- 复制配置样例（如存在 `.env.example`）为本地配置，再按需填写；样例文件位置见上表。
- 必填项以配置样例中的键名为准；本报告不输出任何键值，避免密钥泄漏。
- 生产环境的密钥通过部署平台的密钥管理注入，不要提交到版本库。
- 如需确认某个变量被哪些代码读取，使用 `compass ask <项目> "DATABASE_URL 在哪些文件被读取？"`。

## 5. 常见任务速查表

| 任务 | 命令 | 来源 | 证据 |
| --- | --- | --- | --- |
| 安装依赖 | 未发现对应脚本 | — | （数据不足） |
| 启动开发 | 未发现对应脚本 | — | （数据不足） |
| 构建产物 | `gradle build` | `build.gradle` | `build.gradle:1` |
| 跑测试 | `gradle test` | `build.gradle` | `build.gradle:1` |
| 类型检查 | 未发现对应脚本 | — | （数据不足） |
| 静态检查 | 未发现对应脚本 | — | （数据不足） |
| 定位入口 | `compass analyze <项目> 后查看 KEY_FLOWS.md` | project-compass | `tools/CheckMekanismIsolation.java:48` |

## 6. 排障指南

- **循环依赖 1 处**（来自依赖图谱（project-compass.json:graph.stats））：优先打破涉及枢纽模块的环（见 ARCHITECTURE.md），否则加载顺序问题会间歇性出现。
- **高风险模块 20 个**（来自依赖图谱（project-compass.json:graph.stats））：改动前先看 MODULE_MAP.md 的入度/出度，评估影响面。
- **分析告警 2 条**（来自扫描画像（.project-compass/scan.json））：`文件超过单文件读取上限 262144 字节，只计 bytes 未统计 LOC 与信号：tools/data/energy_scenarios.csv`、`1 个文件超过单文件上限（262144 字节）被跳过。`；这些位置的分析结果可能不完整。
- **孤立文件 22 个**（来自依赖图谱（project-compass.json:graph.stats））：可能是死代码或未接入的模块，确认后再删除。
- **没有 CI 配置**：把测试与构建命令写进流水线，避免依赖本地手工验证。

## 7. 首次贡献清单

- [ ] 阅读现有文档并补齐过时内容：`AGENT_ROLES.md`、`ARCH_DECISIONS.md`、`ARCH_RESEARCH.md`（证据：`AGENT_ROLES.md:1`）
- [ ] 跑通测试并确认失败项：`src/test/java/dev/voidcore/logic/CoreMathTest.java:4`
- [ ] 认领一个 TODO：`AUTO_UPGRADE_QUEUE_DESIGN.md:133` 」 |
- [ ] 处理最高优先级缺口 [P1] 缺少依赖锁定文件（证据：`build.gradle`）
- [ ] 从入口通读一遍主流程：`tools/CheckMekanismIsolation.java:1`，并用 `compass ask` 验证理解。
- [ ] 在本地复跑 build / test，记录与 CI 的差异。
