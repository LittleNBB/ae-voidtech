# AGENT_ROLES.md — Agent 职责清单

> **时效：E 已废止** · 记录 2026-11-27 · 复核 2026-12-06
>
> 当时的 Agent 编排记录，当前无 Agent 在跑。纯历史。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：2026-11-27
- 数据来源：`list_agents` 实测 + 各 Agent 的交接报告
- **当前状态：0 个 Agent 正在执行任务，全部已结束（inactive）。**

---

## 一、Agent 编制

本项目的 Agent 体系是「四环委派链 + ROOT 编排」：ROOT（lead）不写业务代码，而是把工作切成四个阶段依次委派，每阶段结束由 ROOT 审阅产物、修通构建、再进入下一环。

| Agent | 环 | 现状 | 职责 | 关键产物 |
| --- | --- | --- | --- | --- |
| `lead` | ROOT | 常驻 | 需求澄清、编排委派、环境打通、构建验证、文档、跨环修复 | `docs/archive/NOTES.md`、本次审计三件套、环境配置（JDK/镜像/代理） |
| `plan-voidcore` | A（方案） | 已结束 | 探索 + 联网核实 AE2 源码签名，产出设计权威文档 | `docs/archive/PLAN.md`（1,022 行，11 章 + 假设清单） |
| `skeleton-voidcore` | B（骨架） | 已结束 | 校正脚手架、建注册体系、全部资源 JSON | 24 个 Java 类骨架 + 19 个资源文件 |
| `content-voidcore-1` | C1（内容） | 已结束 | S2 仪式 / S3 接网+AE 能量直出 / S4 投料+九步公式 | `GenesisHandler`、`CoreMath`、`PowerCoreBlockEntity` 主体、`ModCapabilities` |
| `content-voidcore-2` | C2（内容） | 已结束 | S5 双通道支付+升级树落地 / S6 面板绑定+GUI | `Payments`、`tryUpgrade`、`VoidCorePanelItem`、`PowerCoreScreen`、`PowerCoreMenu.clickMenuButton` |
| `verify-voidcore` | D（验证） | 已结束 | 静态验收 V1–V10、核查 6 项 UNVERIFIED、风险清单 | 验收报告（V1–V10 结论表 + P1/P2 风险） |

---

## 二、四环职责边界（防止重叠）

| 环 | 应该做 | **不应该做** |
| --- | --- | --- |
| A 方案 | 读文档/源码核实、定契约、写 PLAN、列风险 | 写代码、跑脚手架、改已有代码 |
| B 骨架 | 用 `mc_scaffold` 生成、校正 build/toml、建注册与资源、给可编译空壳 | 跑 Gradle、实现玩法逻辑、改 PLAN |
| C 内容 | 按 PLAN 的切片实现功能、维护构建绿、留 UNVERIFIED 清单 | 改注册 id、改资源命名空间、跑 runClient 验收 |
| D 验证 | 跑构建、静态核对验收项、修小错误、出风险报告 | 重写功能、改设计、开新功能 |
| ROOT | 需求澄清、编排、打通环境、跨环修复、文档、对外汇报 | 把业务逻辑写进自己的回复里而不落盘 |

---

## 三、已完成的工作与交接

### 3.1 已合并？

- **全部工作已在同一工作目录落地，不存在独立分支。**
- 原因：`void-core` **不是 git 仓库**（`.git` 不存在），所以本项目内「合并」这个动作不存在。
- 五轮 Agent 严格串行，每轮交接时构建保持绿色（B → C1 → C2 → D 均有 `BUILD SUCCESSFUL` 记录）。

### 3.2 ROOT 的跨环介入记录（说明为何 ROOT 也写了代码）

| 时间 | 介入 | 原因 |
| --- | --- | --- |
| 2026-11-25 | 修 3 处编译错误 | C1 交付后首次全量构建暴露：`addAdditionalDrops` 挂在 BE 而非 Block、`use` 返回类型应为 `InteractionResultHolder<ItemStack>`、DataSlot 闭包需 final 变量 |
| 2026-11-25 | 修 `stillValid` 跨维度秒关 | D 环标注的 U5 风险，属小改动 |
| 2026-11-26 | `DATA_COUNT` 8→9、`feed()` 拒收面板/卡 | D 环 P1 风险 |
| 2026-11-26 | **整体重写 `GenesisHandler`** | 用户裁决「以通量网络为准」，仪式从「右键 + 1.5 格扫描」改为「左键三层压缩」；这是设计变更，不属于任何 C 环职责 |

---

## 四、文件冲突 / 重复开发 / 职责重叠核查

| 检查项 | 结论 | 证据 |
| --- | --- | --- |
| 文件冲突 | **无** | 五轮串行，每轮构建绿；无两方同时写同一文件 |
| 重复开发 | **无** | 各环产物互不重叠（A 文档 / B 骨架 / C1 S2-S4 / C2 S5-S6 / D 报告） |
| 职责重叠 | **轻微，已记录** | ① ROOT 与 D 环都做构建与修错（编排层正常介入）；② ROOT 与 C1 都改过 `GenesisHandler`（用户设计变更导致，非并行冲突） |
| 参考库污染 | **无** | `Flux-Networks`、`AE2-Lightning-Tech-Reborn` 的 `git status --porcelain` 均为空 |

---

## 五、外部工具与协作事实

| 项 | 状态 |
| --- | --- |
| project-compass 插件 | 用户已安装；对两个参考库产出 `.project-compass/{scan.json, ir.json}` |
| 参考分析文档 | 技术实现 `参考资料与实现要点/`（8 篇，索引在 `00-索引.md`）；美术与反馈 `美术与表现设计/`（12 篇，索引在 `00-美术索引.md`） |
| 参考库版本 | Flux-Networks 分支 `1.21` / `ea8b6e0`；AE2-Lightning-Tech-Reborn 分支 `main` / `f1a5844b` |
| 环境固化 | Gradle 腾讯镜像、JDK21 路径、7890 代理已写进 `gradle.properties`（见 docs/archive/NOTES.md） |

---

## 六、若要重新启动开发，建议的 Agent 编排

| 场景 | 建议 |
| --- | --- |
| 裁决后大改架构（吞吐驱动 / 去 AE 硬依赖） | 重新走 A 环产出 PLAN v2，再 B→C→D；**不要**在现有代码上直接改 |
| 只补验证与测试 | 直接 ROOT 执行 + 一个 D 环查漏；不必开 A/B |
| 补 FE 卡与原理文本 | 一个 C 环做两块，一个 D 环验收 |
| 改名（mod_id 变更） | ROOT 单独执行（涉及全仓字符串替换，不宜并行） |

**当前不宜开新 Agent**：docs/plan/RISKS.md 的 Q1/Q2 未裁决，此时派发任何编码任务都可能在错误前提下返工。
