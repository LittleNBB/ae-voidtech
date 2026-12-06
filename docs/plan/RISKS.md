# RISKS.md — 风险清单（按严重度排序）

> **时效：B 局部过期** · 写于 2026-11-28 · 复核 2026-12-06 · 基准 `cc8eae2`
>
> **复核修正（本表原文的 2026-11-28 状态已过期）**：
>
> | 编号 | 原文状态 | 2026-12-06 实际 |
> |---|---|---|
> | R3 | 核心系统零实机验证（最大缺口） | 🟢 **大部分已验**：V1/v2 已实测通过（2026-11-29）；剩余 V5/V7–V12 由用户主动暂停，非阻塞 |
> | R4 | FE 卡装上即断电 | ✅ **已解决**：`Capabilities.EnergyStorage.BLOCK` 已注册，六面（顶除外）暴露，卡槽 UI 已有 |
> | R5 | 原理文本玩家看不到 | 🔴 **仍未修**：`principleKey` 仍 0 调用（`logic/Upgrade.java:51` 只有定义） |
> | R6 | 配置面不足（14 键） | 🟡 **已增至 23 键**（含 `fePerAe`/`feBufferCapacity`/`maxDistance`/`crossDimension`），仍不足 |
> | R7 | 零自动化测试（原写 38 单测） | ✅ **1080 个 @Test** |
> | R8 | 无版本控制 | ✅ 已关闭，且**已有远程** `ae-voidtech.git`，最新 `cc8eae2` |
> | R10 | 无多人/异常场景验证 | 🔴 未变 |
> | ~~R11~~ | ~~Tag AND 语义，高危未修~~ | ✅ **已修**：`PaymentPlan`（详见 `STATUS.md` §6.1） |
> | **R12（新）** | — | 🔴 **13 个 `contact.cap_bonus` 节点效果为空**，见 `STATUS.md` §6.2 |
>
> ⚠ **本文件正文写于 11-28，其中的「证据」段落多数引用当时的代码行号，
> 代码已大幅变动，行号大概率对不上。** 结论以本表与 `docs/plan/STATUS.md` 为准。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：**2026-11-28**（内容日期；风险状态已于 2026-12-06 复核修正）
- 口径：P0 = 阻塞开发/必须裁决；P1 = 会返工或误导验收；P2 = 技术债/打磨项
- 每条都注明**证据**与**若不管的后果**。含推测处一律标 `[推测]`。

---

## 状态变更速览（2026-11-28）

| 编号 | 主题 | 2026-11-27 | 2026-11-28 |
| --- | --- | --- | --- |
| R1 | 设计文档冲突 | P0 阻塞 | ✅ **已关闭**（AD-0…AD-11 全部裁决） |
| R2 | 项目身份不一致 | P0 阻塞 | ✅ **已关闭**（`voidcore` / `Void Core`） |
| R3 | 核心系统零实机验证 | P1 | 🔧 **仍是最大缺口**（未变） |
| R4 | FE 卡装上即断电、无法装上 | P1 | 🟢 **大部分已修**（FE 输出 + 卡槽 UI 均已实装） |
| R5 | 原理文本玩家看不到 | P2 | 🔧 未变（`principleKey` 0 调用） |
| R6 | 配置面不足 | P2 | 🔧 未变（14 键） |
| R7 | 零自动化测试 | P1 | ✅ **已关闭**（38 单测 + 隔离检查进 `check`） |
| R8 | 无版本控制 | P1 | ✅ **已关闭**（git，24 提交） |
| R9 | 实现层小问题 | P2 | 🟢 多数已修（见下方 R9 段落） |
| R10 | 无多人/异常场景验证 | P2 | 🔧 未变 |

> 以下各条目保留 2026-11-27 的原始描述作为历史记录；**当前状态以上表为准**，
> 逐条实时状态见 `docs/plan/STATUS.md` 第六节。R1/R2/R7/R8 的正文已标注关闭原因。

---

## P0 — 阻塞级

### R1 两份设计文档互相冲突，且代码只实现了其中一份 ✅ 已关闭（2026-11-28）

> **关闭原因**：22 条冲突已逐条裁决，落在 `docs/design/ARCH_DECISIONS.md` 的 AD-0…AD-11。
> `规划.txt` 被确立为**产品最高权威**，`docs/archive/PLAN.md` 降级为技术参考。
> 以下为原始记录，保留作历史。

**证据**：
- `规划.txt`（850 行，2026-11-27 17:23 修改，最新）明确规定：
  - 「AE 是增强，不是门槛：**无 ME 网络时核心必须可运行**，AE 联动负责"自动化与抽取升级"，不负责"能不能开机"」（第 243 行）
  - 「AE虚空科技必须是**吞吐驱动**，不是输入驱动」「输出 = 实际吞吐 × 虚空联系 × 升级倍率 × 模块倍率」「**核心主动向外取**：外部只能提供供给，不能推送结算」「每次取多少、多久取一次，由核心决定，不由管道/漏斗/**玩家手速**决定」（第 250–268 行）
  - 「升级树"速度分支"改名为"**吞吐分支**"；文档中"输入速度"全部替换为"核心吞吐/实际吞吐"」（第 303 行）
- `docs/archive/PLAN.md`（1,022 行，2026-11-26）与代码：
  - AE2 是**硬依赖**：`neoforge.mods.toml:37-40` `modId = "ae2" / type = "required"` [实测]
  - 公式是**输入驱动**：`CoreMath.tick()` 的 `consumed = min(pendingUnits, bandwidth)`，而 `pendingUnits` 完全来自玩家右键 `feed()` [静态]
  - 节点名仍是 `bandwidth`（带宽），语义是"消化速度上限"，不是"核心主动取"

**冲突本质**：这是**架构级分歧**，不是措辞差异。吞吐驱动要求核心有"主动从容器/AE 抽取"的 tick 逻辑（当前零代码，全仓无 `TickEvent` 供料）；无 ME 可运行要求 AE2 从硬依赖降为软依赖（`type = "optional"` + `ModList.get().isLoaded("ae2")` 分支）。

**若不管**：继续按 `docs/archive/PLAN.md` 开发 = 明确违背用户最新文档；按 `规划.txt` 改造 = 现有 `CoreMath`/`feed()`/`Payments`/`GenesisHandler` 全部要重写核心输入层。

**建议**：由负责人明确回答 Q1（以哪份为准）。若以 `规划.txt` 为准，建议新开一版 PLAN v2 并冻结，再动手。

---

### R2 项目身份不一致（称呼 vs 代码） ✅ 已关闭（2026-11-28）

> **关闭原因**：代码标识定为 `mod_id = voidcore` / `mod_name = Void Core`；
> 「AE虚空科技」作为产品名保留，不用于技术标识。两者职责分离，不再冲突。
> 以下为原始记录，保留作历史。

**证据**：
- 用户/文档称呼：**「AE虚空科技」**（`规划.txt:148` "中文正式名：**AE虚空科技**"，英文建议 `AE2 Void Tech`）
- 代码与元数据：mod_id `voidcore`、包 `dev.voidcore`、显示名 `Void Core`、`gradle.properties: mod_name=Void Core`、`settings.gradle: rootProject.name = "void-core"`

**若不管**：mod_id 一旦发布就无法改（存档、配方 id、数据包、整合包脚本、玩家存档全部绑定）。改名成本随时间指数上升。

**建议**：发布前裁决（Q2）。改名需同步：`gradle.properties`、`@Mod`、toml、所有 `ResourceLocation` 命名空间（`assets/` `data/` 目录）、lang key 前缀、3 个配方文件、2 个 loot_table、2 个 tag。

---

## P1 — 会返工或误导验收

### R3 核心系统零实机验证

**证据**：存档 `run/saves/新的世界/stats/*.json` 显示玩家用过 `voidcore:void_core`(2)、`power_core`(1)、`void_core_panel`(2)，但**没有任何 AE2 物品使用记录**（无线缆、无终端、无能量元件）[实测]。`debug.log` 中 `logEnergyPerSecond` 采样 0 条。

**因此未验证**：AE 接网（线缆是否连上）、`injectPower` 是否真的给网络充能、联系度曲线手感、双通道支付的 ME 分支、升级等级实际递增、NBT roundtrip（退出重进世界后 contact/等级保留）。

**风险**：`PLAN §3.1` 的 V7/V8/V10 全部只是静态通过，若直接以此为基线铺内容，后续发现问题会连带返工。

**建议**：进游戏按 V6–V9 逐条走一遍，`debug.logEnergyPerSecond=true` 采样联系度曲线。

---

### R4 FE 兼容卡：装上即断电，且无法装上

**证据**：
- `PowerCoreBlockEntity.tickServer()`：`if (!hasCompatCard() && getMainNode().isActive()) { injectPower(...) }` → 装了卡**AE 输出直接停** [静态，第 156 行]
- 但 `feStored` 字段只在 NBT 读写，**不参与任何计算**；`ModCapabilities` 明确注释"不注册 `Capabilities.EnergyStorage`" [静态]
- 卡槽是 `ItemStackHandler(1)`，但 `PowerCoreMenu` **无 Slot**、`quickMoveStack` 返回 EMPTY、无任何交互把卡放进槽 → **玩家无法装卡**（除非外部工具强塞）
- `feed()` 已显式拒收兼容卡，故也不会误烧

**若不管**："装上卡 → 停止发电且不产生任何东西" = 玩家视角的断电事故。当前因无法装卡而"侥幸"未暴露。

**建议**：二选一——① 实装 FE 输出（注册 capability + `IEnergyStorage` + 换算 + 缓冲 + GUI 卡槽）；② 在 FE 未实装前，让 `hasCompatCard()` 不参与输出分支（保持 AE 直出），避免出现"断电"语义。

---

### R5 原理文本：数据齐备但玩家看不到

**证据**：
- `Upgrade.principleKey(int level)` 定义在 `logic/Upgrade.java`，**全仓 0 处调用** [实测 grep]
- lang 里 12 条 `voidcore.upgrade.{bandwidth,contact,output,idle,module}.{1,2,3}` 全部是"占位文本" [实测]
- `PowerCoreScreen` 只画节点名 + `Lv x/max`，不画原理文本

**冲突点**：用户原始构想明确要求"**每点一个升级，都会在旁边写一段文本介绍为什么能有这个升级**"。当前实现完全没有呈现入口。

**建议**：接进 GUI（升级行下方 1–2 行截断文本）或 tooltip；同时确认是否属于 M1 必须（Q5）。

---

### R6 配置面与"整合包作者不改代码"目标差距极大

**证据**：
- `规划.txt` 第四章要求框架化：作者能改「物质与计价、吞吐、联系、升级树、节点成本、时代门禁、模块、供给源、输出、功能开关、文本」（第 341–353 行），并有加载期校验、存档迁移、效果词汇表封闭
- 现状：`VoidCoreConfig` 只有 **15 个全局数值键**；升级节点、成本、材料、文本、前置全部**写死在 Java**（`UpgradeTree.createNodes()` 硬编码 5 节点 + `placeholderCosts`）
- 无 datapack loader、无 codec、无 content registry、无加载期校验

**若不管**：如果后续目标是"面向整合包作者的框架"，当前架构需要一次**内容层重构**（不是加几个配置键能解决的）。

**建议**：明确 Q3（当前目标里程碑是"阶段2 原型"还是"阶段3 框架化"）。若为阶段2，可暂不管；若为阶段3，应尽早设计 content codec，避免内容铺完后返工。

---

### R7 零自动化测试 ✅ 已关闭（2026-11-28）

> **关闭原因**：`CoreMathTest` 38 个用例（575 行，8 组）覆盖带宽、`clamp01` 边界、
> 联系度增长/衰减、输出曲线、升级倍率、纯函数确定性、NaN 存档污染。
> 另加 `checkMekanismIsolation` 字节码常量池扫描，已挂进 `check`，每次构建自动跑。
> 以下为原始记录，保留作历史。

**证据**：`src/test` 不存在；`gradle test` → `test NO-SOURCE` [实测]。

**风险**：`CoreMath` 是九步嵌套公式（EMA、speedRatio、pow 曲线），**改任一系数都可能静默破坏手感**，且无任何回归保护。所有验证都依赖"进游戏肉眼看"。

**建议**：`CoreMath` 无任何 Minecraft 类型依赖（只吃 `VoidCoreConfig.Params` record），单测成本极低、收益最高。优先级高于任何新功能。

---

## P2 — 技术债与打磨

### R8 项目无版本控制 ✅ 已关闭（2026-11-28）

> **关闭原因**：`void-core` 已 `git init`，24 个提交，分支 `master`，**无远程**。
> 以下为原始记录，保留作历史。

**证据**：`void-core/.git` 不存在 [实测]；两个参考库是 git 仓库但与本项目无关。

**风险**：任何误改不可回滚；五轮 Agent 的改动无 diff 可审计；无法回退到"仪式改造前"状态。

**建议**：立即 `git init` + 首次提交（含 `.gitignore` 排除 `build/`、`run/`）。

---

### R9 若干实现层小问题（不影响当前运行）

| 项 | 证据 | 影响 |
| --- | --- | --- |
| `getLevels()` 返回内部数组引用 | `PowerCoreBlockEntity:363-365` | 调用方可改内部状态（当前调用方只读；`PowerCoreMenu.CoreData` 与 `PowerCoreScreen` 均只读） |
| `Params.fromConfig()` 每 tick 调 10 次 `get()` | `tickServer()` 每 tick 一次 `fromConfig()` | 极小开销；若后续加机器数量需改缓存 |
| `setChanged()` 每 20 tick 无条件执行 | `tickServer():173` | 区块脏标记；影响轻微 |
| 跨维度开窗可能同步加载远区块 | `VoidCorePanelItem.use()` → `target.getBlockEntity(pos)` | 极端情况下小卡顿 |
| `ClientSetup` 用弃用的 `EventBusSubscriber.Bus.MOD` | `client/ClientSetup.java:18` | 编译警告，M2 清理 |
| `rich_fuel` 标签为空集 | `data/voidcore/tags/item/rich_fuel.json` values: [] | 富矿 ×5 加成实际不生效（预期，待填） |

---

### R10 无多人/异常场景验证

**证据**：所有验证均为单人创造模式短时游玩（存档 play_time 5,858 tick ≈ 4.9 分钟）[实测]。全仓无 `stillValid` 以外的多人保护逻辑测试。

**未验证项**：多人同时点升级、核心被活塞推动/结构方块移动后的绑定失效、区块卸载重载后的 BE 恢复、`setBlock` 被保护插件拦截时的回滚路径、玩家在 GUI 打开时死亡/传送。

**建议**：这些属于"发布前必测"（PLAN 阶段7），但要提前知道它们未验证。

---

## 附：风险与设计冲突的决策请求

以下问题**需要项目负责人回答**，直接决定第 1–6 条风险的处置方式：

| # | 问题 | 影响的风险 |
| --- | --- | --- |
| Q1 | 以 `规划.txt` 还是 `docs/archive/PLAN.md` 为设计权威？ | R1（决定架构方向） |
| Q2 | 正式名「AE虚空科技」还是「Void Core」？mod_id 改不改？何时改？ | R2 |
| Q3 | 当前目标里程碑是「阶段2 最小可玩原型」还是「阶段3 框架化」？ | R6（决定是否现在做内容层重构） |
| Q4 | FE 兼容卡是 M1 必须还是 P1 后置？ | R4 |
| Q5 | 原理文本是 M1 必须吗？ | R5 |
| Q6 | 是否立即建 git 仓库并首次提交？ | R8 |

**在这些问题有答案前，不建议开始任何新功能开发**——R1/Q1 决定架构、R2/Q2 决定命名空间，两者都会让在错误前提下写的代码返工。
