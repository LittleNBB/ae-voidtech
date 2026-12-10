# VOIDCORE_STRUCTURE_BASELINE · 代码结构优化基线

> **生成时间**：2026-12-02（数据快照 = `git HEAD ec5d504`，工作区无未提交改动）
> **数据来源**：`.project-compass/ir.json`（project-compass 0.1.2 全量增量刷新）+ 对 `src/main/java` 110 个文件的独立静态测量。**所有包级依赖数字由 `tools/analyze_package_graph.py` 产出**，图表由 `tools/render_structure_charts.py` 生成，均可复算。
> **LLM 参与**：否 —— 所有数字与 `path:line` 来自静态证据；凡属推断处显式标注「未验证」
> **配套产物**：`ONBOARDING.md` / `ARCHITECTURE.md` / `MODULE_MAP.md` / `KEY_FLOWS.md` / `GETTING_STARTED.md`（同批次生成，工具产物，勿手改）

---

## 0. 结论摘要（五条）

1. **主源码树是 1 个强连通分量，含 17 个包。** 20 个包里的 17 个互相可达；只有 `client`、`event`、`upgrade.layout` 三个包在环外，且 `client` 与 `event` 是纯出口（入度 0）。

2. **`import` 语句不是依赖的完整来源。** 项目有 **408 行**（79 个文件）用全限定名（`dev.voidcore.upgrade.queue.UpgradeQueue`）直接引用、不写 `import`。**任何只解析 `import` 的分析都会低估环的规模** —— 本项目 `ARCHITECTURE.md` 与 `VOIDCORE_ANALYSIS.md` 报的「16 个模块」正是这样少算了 `command` 包。**同时**，注释里还有 29 行全限定名，把它们算进来又会造出假边——两头都不能省。

3. **环的根因高度集中。** 17 个包里有 **16 组直接 2-环**（A↔B 互指）。但依赖图是**稠密的**：总边权 139，最优分层顺序下仍有 18 权重无法消除 —— 说明这不是「几条边放错方向」的问题，而是**包边界与职责不匹配**。

4. **单次改动收益最大的不是「常量下沉」，而是「`registry` 解耦」。** 我最初以为把 `MODID`/`LOGGER` 抽到常量包就能砍掉大半个环——**这个判断是错的**。实测：常量下沉只把 17 降到 15；而 `registry` 改成惰性注册能把它降到 **11**（一次砍 4 个包）。

5. **向上依赖 17 条（总权重 18）**，其中 6 条是组合根（`VoidCore.java` 一个文件）的正常出口。**真正需要动手的是 9 条**，清单在 §5.2，每条都带 `文件:行`。

![结构基线](<images/structure/structure-baseline.png>)

> 左：循环依赖包数随干预步骤收敛。中：各包规模与测试覆盖。右：向上依赖按来源包分布。
> 由 `python tools/render_structure_charts.py` 生成。

---

## 1. 项目身份校准（工具的三处固定误判）

project-compass 是通用多语言分析器，对本项目有 **3 处误判**，读它的输出前先应用本文校准：

| # | 工具的说法 | 真实情况 | 证据 |
|---|---|---|---|
| 1 | 项目 `kind = cli`（把 `tools/` 下 18 个 Python 脚本当入口） | **NeoForge 模组**，MC 1.21.1 / NF 21.1.249 / JDK 21 | `build.gradle:4`、`gradle.properties:19-20` |
| 2 | 「直接依赖：数据不足」 | 3 个：AE2（硬 `compileOnly`）、Mekanism（软 `compileOnly`）、JUnit | `build.gradle:19` / `:25` / `:29-30` |
| 3 | 「孤立文件 22 个」含 `modifier/FactorDef` 等 | 它们是**活跃代码**，被 test 源集和同包大量引用 | `src/test/java/dev/voidcore/modifier/FactorRegistrySpecTest.java:1` |

### 1.1 「模块没有测试文件」这条要打折看

`ARCHITECTURE.md` §4 给 15 个 source 模块标了「该模块没有测试文件」。这在**包粒度**上成立，在**结论**上误导：本项目测试是**跨包**指向被测类的。

实测（`src/test/java` 里 `import dev.voidcore.*` 的全部目标，共 14 个类）：

| 被测类 | 所在包 | 对应测试规模 |
|---|---|---|
| `CoreMath` | `logic` | `CoreMathTest` 827 行 |
| `UpgradeLevelData` | `logic` | `UpgradeLevelDataTest` 314 行 |
| `VoidCoreConfig` | 根包 | `ParamsStructureTest` 136 行 |
| `CalculationContext`、`FactorContribution`、`FactorMerger`、`FactorRegistry`、`MergeRule`、`NodeEffect` | `modifier` | 9 文件 3098 行 |
| `UpgradeNode`、`UpgradeTreeSnapshot`、`UpgradeTreeValidator` | `upgrade` | 多文件 |
| `UpgradeQueue`、`MapTagNode` | `upgrade.queue` / `.queue.craft` | 多文件 |

**真正零测试的包是 9 个**：`client`(2996) / `blockentity`(2733) / `command`(732) / 根包(521) / `registry`(336) / `compat`(321) / `event`(219) / `block`(183) / `item`(83)。合计 **8124 行零覆盖**，占主代码 27746 行的 **29.3%**。

---

## 2. 规模基线

| 维度 | 值 | 来源 |
|---|---|---|
| 主代码 Java 文件 / 非空行 | **110 / 27 746** | `src/main/java` 递归计数 |
| 测试 Java 文件 / 非空行 | **58 / 16 313** | `src/test/java` |
| 测试/主代码比 | **0.59** | 16313 / 27746 |
| JUnit 用例 | **897**（234 套件 / 0 失败 / 1 跳过 / 3.2 s） | `mc_gradle test` 实测，`build/test-results/test/*.xml` |
| 包数（`dev.voidcore` 下） | **20** | 见 §2.2 |
| 包级依赖边（去重） | **91**，总边权（依赖点）**139** | `tools/analyze_package_graph.py` |
| 升级树节点 JSON | **142** | `data/voidcore/voidcore/upgrade_node/` |

### 2.1 巨型类（>500 行，含注释占比）

| 文件 | 总行 | 非空 | 注释 | 注释率 | **净代码** | 测试 |
|---|---:|---:|---:|---:|---:|---|
| `blockentity/PowerCoreBlockEntity.java` | 2596 | 2417 | 1363 | 56% | **1054** | ❌ |
| `client/UpgradeTreeScreen.java` | 1665 | 1539 | 689 | 45% | **850** | ❌ |
| `upgrade/UpgradeTreeValidator.java` | 1364 | 1260 | 473 | 38% | 787 | ✅ 535 |
| `upgrade/queue/craft/CoreCraftingRequester.java` | 1203 | 1113 | 594 | 53% | 519 | ✅ |
| `upgrade/layout/TreeLayout.java` | 798 | 735 | 236 | 32% | 499 | ✅ |
| `command/VoidCoreCommands.java` | 781 | 732 | 257 | 35% | 475 | ❌ |
| `client/PowerCoreScreen.java` | 780 | 723 | 388 | 54% | 335 | ❌ |
| `upgrade/queue/craft/CraftTicketRegistry.java` | 652 | 615 | 369 | 60% | 246 | ✅ |
| `menu/PowerCoreMenu.java` | 593 | 547 | 277 | 51% | 270 | ⚠ 仅 ContainerData |

> ⚠ **本项目注释率极高（中位数约 50%）**。`PowerCoreBlockEntity` 56%、`CraftTicketRegistry` 60%、`QueuePlanner` 67%。这是优点（大量决策靠注释自述「为什么 / 改法」），但**按总行数排重构优先级会失真**——本文所有优先级按**净代码 + 测试缺口 + 扇出**三轴综合。

### 2.2 包规模与测试覆盖

| 包 | 主 LOC | 测试 LOC | 测试比 |
|---|---:|---:|---:|
| `upgrade`（含 net/queue/craft/layout/server/client） | **14 634** | 11 591 | 0.79 |
| `client` | 2 996 | 0 | **零测试** |
| `blockentity` | 2 733 | 0 | **零测试** |
| `modifier` | 1 761 | 3 098 | 1.76 |
| `logic` | 1 750 | 1 267 | 0.72 |
| `menu` | 1 107 | 173 | 0.16 |
| `command` | 732 | 0 | **零测试** |
| 根包 | 521 | 0 | **零测试** |
| `parts` | 370 | 184 | 0.50 |
| `registry` | 336 | 0 | **零测试** |
| `compat/mekanism` | 321 | 0 | **零测试** |
| `event` | 219 | 0 | **零测试** |
| `block` | 183 | 0 | **零测试** |
| `item` | 83 | 0 | **零测试** |

`upgrade` 吃掉 **52.7%** 主代码，同时是测试最厚的包。**治理问题不在 `upgrade`，在 `client` + `blockentity`（5729 行零测试，占全部零测试代码的 70.5%）。**

零测试包内部分布（便于挑切入点）：

| 包 | 文件数 | 行数 | 里面最大的文件 |
|---|---:|---:|---|
| `client` | 5 | 2 996 | `UpgradeTreeScreen.java` 1 539 / `PowerCoreScreen.java` 723 / `QueuePanel.java` 514 |
| `blockentity` | 4 | 2 733 | `PowerCoreBlockEntity.java` **2 417** |
| `command` | 1 | 732 | `VoidCoreCommands.java` 732 |
| 根包 | 2 | 521 | `VoidCore.java` 139 / `VoidCoreConfig.java` 382 |
| `registry` | 7 | 336 | 最大的 `ModCapabilities.java` 只有 93 行 |
| `compat/mekanism` | 3 | 321 | `MekanismChemicalHandler.java` 192 |
| `event` | 1 | 219 | `GenesisHandler.java` 219 |
| `block` | 2 | 183 | `PowerCoreBlock.java` 163 |
| `item` | 2 | 83 | `VoidTerminalPartItem.java` 58 |

> **`registry`（7 文件 / 336 行）虽然零测试，但它是「声明式」代码**——全是 `DeferredRegister` 声明，
> 逻辑密度极低。**真正的零测试风险集中在 `client` + `blockentity` + `command` 三个包（6461 行）。**
> 给 `registry` 写单测的收益远低于给那三个包抽接缝。

---

## 3. 依赖事实（这是本文最重要的一节）

### 3.1 分析方法与两个关键陷阱

```
只解析 import 语句               → 16 个包在环上
+ 全限定名（排除注释行）          → 17 个包在环上   ← 正确
+ 全限定名（不排除注释行）        → 17 包 + 2 条假边（假阳性）
```

**陷阱 1：全限定名引用**。差的那一个包是 **`command`**：`VoidCore.java:138` 用
`NeoForge.EVENT_BUS.addListener(dev.voidcore.command.VoidCoreCommands::register)`
**全限定名**引用，没有 `import`。

全项目共 **408 行**（79 个文件）含全限定名跨包引用：

| 文件 | 行数 | 典型原因 |
|---|---:|---|
| `blockentity/PowerCoreBlockEntity.java` | 76 | import 区已满，新代码用全限定名避免冲突 |
| `client/QueuePanel.java` | 34 | 指向 `QueuePanelGeometry` 的常量 |
| `command/VoidCoreCommands.java` | 29 | 一次性调 `PowerCoreBlockEntity` 的诊断访问器 |
| `client/UpgradeTreeScreen.java` | 27 | `TreeLayout` / `ClientQueueState` |
| `VoidCore.java` | 16 | 避免与同名 `@Mod` 类冲突 |
| `client/PowerCoreScreen.java` | 15 | 同上 |

**陷阱 2：注释里的全限定名**。本项目注释率约 50%，作者在 Javadoc 里大量写
`{@code dev.voidcore.upgrade.queue.ActiveCraft}`。**共 29 行注释命中**，把这些算成
依赖会产生假阳性——实测污染了 2 条边（`CraftTicket.java:126`、
`blockentity → compat.mekanism` 的一条注释）。

> **给后续所有分析工具的教训**：本项目的 `import` 不是依赖的完整来源。
> `project-compass` 的 IR 与 `ARCHITECTURE.md` 都只看 `import`，因此它们的模组依赖表
> **系统性地少算了一个包**（漏掉 `command`）。本文的 **91 条边 / 139 边权** 是
> `import` ∪ `全限定名` − `注释行` 的结果。
>
> 复用时**这两件事都不能省**：加全限定名正则、跳过注释行。少做前者低估，少做后者高估。

### 3.1.1 一个正面样本：作者自己规避环的写法

`CraftTicket.java:126-131` 的注释值得记下来，它说明本项目**已经有人在做环治理**：

> 「与 `{@code dev.voidcore.upgrade.queue.ActiveCraft}` 同形的最小值对象。
> **为什么不直接返回 `ActiveCraft`**：那会让本包（`...queue.craft`）反向依赖 `...queue`，
> 形成包间环；而这两个包同属可测试内核，环依赖在测试里会表现成
> 『改一处要连带改两处 import』。转换由 `PowerCoreBlockEntity` 那一层做
> （它是 MC 层，反正两边都要认识）。」

这是**正确的权衡**：用 6 行 `record` 副本换掉一条包间环。§5 的重构建议应当沿用这个范式
——**用最小副本 / 接口下沉换掉边，而不是硬拆业务逻辑。**

### 3.2 环的实际形状

```
SCC(>1) = 1，含 17 个包：
  根包, block, blockentity, command, compat.mekanism, item, logic, menu,
  modifier, parts, registry, upgrade, upgrade.client, upgrade.net,
  upgrade.queue, upgrade.queue.craft, upgrade.server

环外包：client（出度 9 / 入度 0）、event（出度 2 / 入度 0）、upgrade.layout（出度 0 / 入度 1）
```

`client` 和 `event` 是**纯出口**：它们依赖别人，没人依赖它们。`upgrade.layout` 是**纯叶子**：零出边，只被 `client` 用（`UpgradeTreeScreen.java` 全限定名引用 `TreeLayout`）。

### 3.3 16 组直接 2-环

环不是一条长链，而是**一堆互指的包对**。以下 16 组是过滤注释后实测的完整清单：

| A | B | A→B 权 | B→A 权 |
|---|---|---:|---:|
| 根包 | `registry` | 1 | **6** |
| 根包 | `upgrade.net` | 1 | 4 |
| 根包 | `blockentity` | 1 | 2 |
| 根包 | `upgrade` | 1 | 2 |
| 根包 | `upgrade.queue.craft` | 1 | 2 |
| 根包 | `command` | 1 | 1 |
| `upgrade` | `upgrade.net` | 2 | **5** |
| `upgrade` ↔ `modifier` | | 1 | **4** |
| `blockentity` | `upgrade.net` | 1 | **3** |
| `blockentity` | `registry` | 1 | 2 |
| `blockentity` | `upgrade.queue` | 1 | 2 |
| `blockentity` | `logic` | 1 | 1 |
| `blockentity` | `upgrade.queue.craft` | 1 | 1 |
| `logic` ↔ `modifier` | | 1 | 1 |
| `menu` | `registry` | 1 | 1 |
| `upgrade.client` | `upgrade.net` | 1 | 1 |

**`blockentity` 出现在 5 组、根包出现在 6 组**，是环密度最高的两个包。这一事实直接决定了 §5 的优先级。

> ⚠ 我早先写这张表时列了 18 组，多出的 2 组（`blockentity ↔ compat.mekanism`、`upgrade.queue ↔ upgrade.queue.craft`）**在过滤注释后不成立**——它们的反向边只由 Javadoc 里的 `{@code}` 造成。这正是 §3.1「陷阱 2」的实例。

### 3.4 「最优分层」下仍有 18 权重无法消除

用模拟退火找一个「从上到下」的包顺序，使被违反的边权之和最小（Kemeny 排序）：

```
总边权 139 → 最优顺序下被违反 18 权重（12.9%）
```

这意味着：**即使把包重新排一次序，也有 14% 的依赖天然反向。** 这些不是「放错了」，而是包边界本身切得不对（同一个职责的两半被分进两个包，于是两边互相需要）。

---

## 4. 分层的真实状况：设计意图 vs import 事实

qoder wiki（`模块地图与分层.md:390-408`）声明了「允许方向」与 5 条反向依赖禁令。**逐条核对**：

| qoder 声明的禁令 | 实际 | 证据 |
|---|---|---|
| `logic` 不引用 `BlockEntity`/`Block`/`Level` | ❌ **违反** | `logic/Payments.java:9`（`PowerCoreBlockEntity`）、`:12-14`（`Player`/`Inventory`/`ItemStack`）、`UpgradeLevels.java:6-8`、`CostEntry.java:12-18`、`UpgradeCost.java:8-13`、`CoreLink.java:5-10`。**10 个文件里 6 个含 MC/AE2 import** |
| `client` 不持 `Level`/服务端 `BlockEntity` | ✅ 遵守 | `client/` 5 个文件，`PowerCoreBlockEntity`/`ServerLevel`/`ServerPlayer` 命中 **0** |
| `compat.mekanism` 不被 `logic`/`modifier` 引用 | ✅ 遵守 | 两包对 `compat.mekanism` 的 import 数 = 0 |
| `registry` 不持运行时世界状态 | ✅ 遵守 | 7 个文件全部只有 `DeferredRegister` 声明 |
| `client` 不直调服务端写操作 | ✅ 遵守 | 无 `ServerLevel`/`ServerPlayer`；写路径全走 `UpgradeTreeMenu` + payload |

qoder 的一条断言**已过时**：

> 原文：「`menu`：目前为空测试包，留给未来 UI 菜单或网络协议的非游戏测试点。」（`测试与质量保证/测试架构与组织.md:43`）

**实际**：`src/test/java/dev/voidcore/menu/ContainerDataPackingTest.java` 存在（198 行 / 173 非空）。

### 4.1 qoder wiki 的结论与实测的冲突点（共 4 处）

qoder 的 `zh/content/架构概览/` 下有 **6 份**文档（架构概览 / 核心概念 / 模块地图与分层 / 关键数据流与调用链 / 主要架构决策 / 性能约束与安全边界），合计约 **2500 行**，含真实 `file://` 引用与取舍分析。**它质量高于一般自动生成文档，但有 4 处与实测冲突**：

| # | qoder 的原话 | 位置 | 实测 | 判定 |
|---|---|---|---|---|
| 1 | 「当前主要依赖方向是自上而下，**没有明显的硬代码层环**」 | `架构概览.md:329` | **1 个 SCC / 17 包**（含 `dev.voidcore` 本体） | ❌ **完全错误**。qoder 自己同一份文档的 §`环依赖定位` 只列了 4 条「潜在方向」，没有做 SCC 计算 |
| 2 | 「`ModifierCollector` / `FactorRegistry` **不反向引用** `PowerCoreBlockEntity`」 | `架构概览.md:332` | ✅ 成立。`modifier` 包对 `blockentity` 的代码引用 = **0**；唯一出现是在 `CalculationContext.java:16` 的 **Javadoc 注释**里 | ✅ 正确（且这是本项目少见的、注释也会骗过分析工具的地方） |
| 3 | 「`logic` 不引用 `BlockEntity` / `Block` / `Level`」 | `模块地图与分层.md:404` | ❌ **违反**：`Payments.java:9` 直接 `import PowerCoreBlockEntity` | ❌ 违反。但 qoder 在同一份文档 `架构概览.md:335` 给了**正确处方**：「若要让 `CoreMath` 反过来读 BE 字段，就应**新建接口并在 BE 中适配**，而不是让 `logic` 包直接 import `blockentity`」——`Payments` 正是没照这句话做 |
| 4 | 「`menu`：目前为空测试包」 | `测试与质量保证/测试架构与组织.md:43` | `ContainerDataPackingTest.java`（198 行） | ⚠ 快照过时 |

**最有价值的一条是第 3 条的处方。** §5.1 步骤 ③ 的 `PayChannel` 接口方案，本质上就是 qoder 自己写下的那句话——只是代码没执行它。

### 4.2 qoder 文档的价值分级

| 文档 | 行数 | 价值 | 本次如何用 |
|---|---:|---|---|
| `架构概览/性能约束与安全边界.md` | 556 | ⭐⭐⭐ **最高** | R-1 ~ R-15 共 15 条可验收硬约束。**这是行为契约，重构必须保持** |
| `架构概览/关键数据流与调用链.md` | 529 | ⭐⭐⭐ | 三条主链路的逐边语义表（发电 / 购买 / 资源加载），带失败分支。§5 的重构不能破坏这些边 |
| `架构概览/核心概念.md` | 384 | ⭐⭐ | 术语表（联系度 / EMA / 带宽 / 批量 / 间隔）解释得比代码注释更平实 |
| `架构概览/模块地图与分层.md` | 474 | ⭐⭐ | 唯一成文列出「允许方向 / 禁止反向依赖」；但**它的 5 条禁令有 1 条已被代码违反** |
| `架构概览/主要架构决策.md` | 651 | ⭐⭐ | 7 条 ADR 式的取舍记录（为什么不用 enum、为什么放弃 `ItemStack.CODEC`） |
| `架构概览/架构概览.md` | 379 | ⭐ | 分层模型清楚，但 §`环依赖定位` 的结论**错误** |
| `knowledge/zh/**`（13 个子模块 × 3–6 文件） | 最长 31 行 | — | **价值很低**：每份 `架构设计.md`/`编码规范.md` 只有几行骨架（根项目 `编码规范.md` 仅 2 行），无具体签名或契约。**不要指望从这里拿到实现细节** |

> ⚠ **重构红线**：`性能约束与安全边界.md` 的 R-9 / R-10 / R-11（购买闸门顺序与幂等）依赖 `UpgradePurchaseGate` 的**单一收敛点**。任何结构调整之后都必须重新对照这 15 条。**尤其是 `upgrade.net` handler 的改动** —— 那里正是 R-11（`expectedLevel` 幂等）的实现位置，也正是 §5.2 第 14/15 条要动的地方。

---

## 5. 改造路径

### 5.1 五步干预的实测效果

| 步骤 | 动作 | 环内包数 | 净减 | 工作量 | 风险 |
|---|---|---:|---:|---|---|
| 0 | 现状 | **17** | — | — | — |
| ① | 根包变纯组合根（`MODID`/`LOGGER`/`VoidCoreConfig` 下沉，消除全部 **15 条** `X→根包` 边） | **15** | −2 | 35 个文件改 import | **低**（纯常量/配置搬家） |
| ② | ①+ `registry` 改惰性注册（`Supplier`） | **11** | **−4** | `registry` 7 文件重写 | **中**（注册顺序敏感） |
| ③ | ②+ `logic.Payments` 抽 `PayChannel` 接口 | 11 | 0 | `Payments` 6 方法签名 + 调用点 | 中（但换来 `Payments` 可单测） |
| ④ | ③+ `upgrade.net` 的客户端 handler 移回 `upgrade.client` | **10** | −1 | 2 个文件搬家 | 低 |
| ⑤ | ④+ 贪心切边（**另需 9 条**边） | **0** | −10 | 分散，多为业务重构 | 高 |

**⚠ 我最初的判断是错的，记录在此以免后来者重犯：**
第一版分析只解析 `import`，得到「16 包环 + 4 步归零」的结论，并据此把「常量下沉」列为 P0 首选。**引入全限定名后，真相是 17 包环，且常量下沉只减 2 个包。** 真正收益最大的是 ②（`registry` 解耦，一次减 4 个包）。

**⚠ 第二个修正**：步骤 ⑤ 的切边数在「从零开始破环」时是 24 条，做完 ①–④ 之后**只需 9 条**——依次是 `.logic→.modifier`、`.modifier→.upgrade`、`.upgrade.server→.upgrade`、`.blockentity→{.upgrade.queue.craft, .upgrade, .upgrade.net, .upgrade.queue}`、`.menu→.upgrade.queue.craft`、`.upgrade→.upgrade.net`。上表用后者，它才是实际工作量。

### 5.1.1 步骤 ① 要消除的 15 条 `X→根包` 边

| 来源包 | 权重 | 来源包 | 权重 |
|---|---:|---|---:|
| `registry` | **6** | `blockentity` | 2 |
| `upgrade.net` | 4 | `logic` | 2 |
| `client` | 3 | `modifier` | 2 |
| `upgrade` | 2 | `upgrade.queue.craft` | 2 |
| 其余 7 包各 1：`command`、`event`、`menu`、`parts`、`upgrade.client`、`upgrade.queue`、`upgrade.server` | 7 | | |

> 合计 **15 个包 / 权重 30**。`client` 与 `event` 虽在环外，也同样 import 根包，这一步顺带清掉。

按「用的什么」拆开（`import dev.voidcore.VoidCore` 的共 **26 个文件**）：

| 用到的符号 | 文件数 | 处理方式 |
|---|---:|---|
| `MODID` / `MOD_ID` / `MOD_NAME`（仅用这三个） | 10 | 下沉到 `dev.voidcore.constants.VoidCoreConstants` |
| `LOGGER`（仅用它） | 10 | 同上 |
| 两者混用 | 5（`PowerCoreBlockEntity`、`PowerCoreScreen`、`GenesisHandler`、`UpgradeNodeLoader`、`ClientTreeLifecycle`） | 同上 |
| `VoidCore.id(String)` | 2（`PowerCoreBlockEntity`、`VoidTerminalPart`） | 下沉为常量类的静态工厂 |
| `VoidCoreConfig` / `.Params` | 5（`FeEnergyHandler`、`PowerCoreBlockEntity`、`PowerCoreMenu`、`CalculationContext`、`ModifierCollector`） | 下沉到 `dev.voidcore.config` |

> ⚠ 另有 **7 个文件**用全限定名引用 `VoidCore`（不写 `import`），逐文件改 import 时容易漏。
> 用 `tools/analyze_package_graph.py` 同款正则全量扫一遍再动手。

### 5.2 向上依赖 17 条 —— 重构待办全集

在模拟退火求出的最优分层顺序下，**全部**反向依赖共 **17 条 / 总权重 18**。
下表是完整清单，每条标出「该不该动手」。

#### ① 根包 6 条 —— 全部在 `VoidCore.java` 一个文件里

| # | 目标包 | `文件:行` | 用途 |
|---|---|---|---|
| 1 | `blockentity` | `VoidCore.java:4`、`:89-95` | `FMLCommonSetupEvent` 里绑 ticker |
| 2 | `command` | `VoidCore.java:138` | `EVENT_BUS.addListener(...VoidCoreCommands::register)` |
| 3 | `registry` | `VoidCore.java:5-11`、`:52-57` | 挂 7 个 `DeferredRegister` |
| 4 | `upgrade` | `VoidCore.java:16`、`:18` | `UpgradeNodeLoader` / `UpgradeTreeHolder` |
| 5 | `upgrade.net` | `VoidCore.java:17`、`:64`、`:70`、`:75` | 注册 3 个 payload handler |
| 6 | `upgrade.queue.craft` | `VoidCore.java:144`、`:150` | `CoreAccessService.get().clear(...)` |

> **这 6 条是组合根的正常形态**，不动它。排序把它们判为「向上」只是因为根包被排在了 L1。
> 真正要治的是**它的入口数**：26 个文件 `import` 它，其中 10 个只为 `MODID`、10 个只为 `LOGGER`、
> 5 个混用；另有 7 个文件用全限定名引用它。见 §5.1 步骤 ①。

#### ② `blockentity` 3 条 —— 全部在 `PowerCoreBlockEntity.java` 一个文件里

| # | 目标包 | 引用处数 | `文件:行` |
|---|---|---:|---|
| 7 | `registry` | 2 | `PowerCoreBlockEntity.java:25-26`（`ModBlockEntities`、`ModItems`） |
| 8 | `upgrade.net` | 10 | 含 `:1066`、`:1090-1113`、`:1186`、`:1198` |
| 9 | `upgrade.queue` | **16** | 含 `:227-228`、`:275`、`:913-916`、`:926`、`:1128-1133`、`:1900`、`:1984`、`:2555` |

> `PowerCoreBlockEntity.java` 单文件出度 **10 个目标包**，全项目最高；其中 `upgrade.queue` 一处就有
> **16 处**引用。它把「tick 编排 / 队列驱动 / 网络同步 / 存档 / 诊断接口 / 面语义」全装在一个类里。
> **这是环的核心引擎。**

#### ③ `upgrade.queue.craft` 2 条

| # | 目标包 | `文件:行` |
|---|---|---|
| 10 | `blockentity` | `CoreAccessService.java:17` |
| 11 | `parts` | `CoreAccessService.java:18`（`VoidTerminalPart`） |

#### ④ `modifier` 2 条 —— 排序副作用，不是真问题

| # | 目标包 | `文件:行` |
|---|---|---|
| 12 | `logic` | `ModifierCollector.java` 6 处（`:65`、`:90`、`:95`、`:207`、`:310`、`:326`） |
| 13 | `upgrade` | `ModifierCollector.java` 6 处（`:66`、`:130`、`:142`、`:208`、`:311`、`:327`） |

> 退火把 `modifier` 排到了 `logic`、`upgrade` **之上**（L2），但它实际依赖这两个包。
> `modifier → logic` 与 `modifier → upgrade` 都是项目本来就要的关系，**不动**。

#### ⑤ `upgrade` 2 条 —— 真方向错误

| # | 目标包 | `文件:行` | 问题 |
|---|---|---|---|
| 14 | `upgrade.net` | `UpgradeNodeCodec.java:163`、`:207`（`NodeEffectWire`）；`UpgradeTreeHolder.java:130`（`broadcastAfterPublish`） | **编解码依赖了网络层**。`NodeEffectWire` 应下沉到共享 wire 包 |
| 15 | `upgrade.net` | 同上（权 2，两条独立引用） | — |

#### ⑥ 其余 2 条

| # | 来源 → 目标 | `文件:行` | 问题 |
|---|---|---|---|
| 16 | `logic` → `blockentity` | `Payments.java:9` | **纯逻辑包持有方块实体类型**（`pay(Player, PowerCoreBlockEntity, ...)` 等 6 个方法） |
| 17 | `menu` → `registry` | `PowerCoreMenu.java:7-9` | 要 `ModBlocks` / `ModItems` / `ModMenus` 的静态实例 |
| 18 | `upgrade.client` → `upgrade.net` | `ClientQueueState.java:6`（`QueueItemWire`） | 与 14/15 同源，wire 类型应下沉 |

> 注：`upgrade` 与 `upgrade.client` 各占一条但都指向 `upgrade.net`，**共 3 条同源**——一次「wire 类型下沉」可全解。

### 5.2.1 该不该动手：17 条的分类

| 分组 | 条数 | 判定 |
|---|---:|---|
| ① 根包出口 | 6 | ❌ 组合根正常形态；治的是入口不是出口 |
| ② `PowerCoreBlockEntity` | 3 | ✅ **首要目标**（唯一「环引擎」，26 处引用） |
| ③ `CoreAccessService` | 2 | ✅ 可随 ② 一起处理 |
| ④ `modifier` | 2 | ❌ 排序副作用 |
| ⑤⑥ 真方向错误 | 4 | ✅ `wire` 下沉（3 条同源）+ `PayChannel`（1 条） |
| **合计** | **17** | — |
| **需要动手的** | **9** | ② 3 + ③ 2 + ⑤⑥ 4 |

**这 9 条 + §5.1 步骤 ①② = 完整的重构路线。**

### 5.3 为什么 ② 排在 ① 之后

①虽是低风险，但只减 2 个包；②风险中等，但减 4 个包且**直接攻击 `blockentity` 与 `registry` 这对核心互指**。

**②的难点**：`registry` 的 7 个文件全用 `DeferredRegister.create(Registries.X, MODID)` 静态初始化。要切断 `registry → 实现包` 的边，需要改成实现包自己注册。而 `VoidCore.java:52-57` 明确写着「物品要引用方块，所以这里先挂 ModBlocks」——**注册顺序是已确定的基线**（`docs/plan/STATUS.md` §2）。

**所以 ② 必须满足两个前提**：
1. 先写一份「注册顺序回归验证」（现有 `mc_gradle test` 覆盖不到注册阶段，因为它零 MC 依赖）；
2. 不在方块/多方块工作线并行期内做（`docs/plan/HANDOFF_PARALLEL_MULTIBLOCK.md` 进行中）。

### 5.4 ③ 的隐藏收益

`Payments` 现有 445 非空行 / **8 个公开方法、零单测**（`logic` 包的测试是 `CoreMathTest`/`CostEntryCodecTest`/`ParamsStructureTest`/`PowerCoreInteractionTest`/`UpgradeLevelDataTest`，**不含 Payments**）。这是全项目最大的「高风险 + 零覆盖」单体。

`Payments` 收 `PowerCoreBlockEntity` 只为了三件事：`getLevel(String)`、网格/ME 存储访问、`IActionSource` 提供。抽 `PayChannel` 接口后，**可以用一个假实现给它写单测**，把这条零覆盖的支付路径拉进 `gradle test`。这是 ③ 除了「切断一条边」之外的实际收益。

---

## 6. 优先级清单

| P | 问题 | 证据 | 净代码 | 建议动作 | 为什么这个顺序 |
|---|---|---|---|---|---|
| **P0** | `PowerCoreBlockEntity` 净 1054 行 / 出度 **10 个包** / 零测试 | `blockentity/PowerCoreBlockEntity.java`；§5.2 第 7-9 条 | 1054 | 按文件内已有的 **11 个 `// ----` 分区**切分（tick 编排 / 队列驱动 / 网络同步 / 面语义 各成一块） | 唯一「环引擎」：**3 条向上依赖（26 处引用）+ 参与 5 组 2-环**，单文件出度之最 |
| **P0** | 根包常量扇入（26 个 import 里 20 个只为 `MODID` 或 `LOGGER`） | `VoidCore.java:39-47` | 80 | 步骤 ①：`MODID`/`MOD_NAME`/`LOGGER`/`id()` 下沉到 `dev.voidcore.constants`，`VoidCoreConfig` 下沉到 `dev.voidcore.config` | 一步减 2 包，且是 ② 的前置（否则 ② 之后根包仍把所有人拽回环里） |
| **P1** | `registry` ↔ 实现包（`registry` 反向 import 7 个实现包） | `ModBlocks.java:4-5`、`ModItems.java:6-8`、`ModMenus.java:4-5`、`ModBlockEntities.java:4` | 336 | 步骤 ②：`Supplier` 惰性注册 | **单次减 4 包（17→11），收益最大**，但有注册顺序风险 |
| **P1** | `client` 2996 行零测试 | `UpgradeTreeScreen.java` 850、`PowerCoreScreen.java` 335、`QueuePanel.java` 320 | 1680 | **抽取已验证可行的一块**：`UpgradeTreeScreen` 里的 `NodeState` 枚举（`:865-885`）+ `stateOf(UpgradeNode)`（`:940`）+ 7 个纯 static 视觉/几何函数（见下）——**它们零 `GuiGraphics`、零 `net.minecraft`** | 零 MC 依赖即可测，是**唯一能在 `gradle test` 里覆盖 UI 逻辑**的路径 |

**P1「client 抽测」的可行性已逐条核验**（不是估计）：

| 待抽项 | 位置 | MC 依赖 |
|---|---|---|
| `private enum NodeState` | `UpgradeTreeScreen.java:865-885` | 无（纯枚举 + Javadoc） |
| `stateOf(UpgradeNode)` | `:940` | 无——只调 `node.enabled()` / `levelOf` / `notActive` / `approximateEra` / `prereqsSatisfied` |
| `fillOf(NodeState)` / `borderOf(NodeState,boolean)` / `textOf(NodeState)` | `:1019` / `:1037` / `:1046` | 无（返回 `int` 颜色） |
| `isAdjacent(NodeView, NodeView)` | `:1268` | 无（只比坐标） |
| `hexagon` / `diamond` / `square(int,int,int)` | `:1481` / `:1492` / `:1501` | 无（返回 `int[][]` 顶点） |

`UpgradeNode.java` 与 `UpgradePlayerState.java` 的 **MC import 数都是 0**，因此 `NodeState` 与 `stateOf` 搬进 `upgrade.client` 后**可直接单测，不需要任何 MC 桩**。这条路径的性价比远高于「给整个 screen 写测试」。
| **P2** | `logic` 不是纯逻辑 | §4 第 1 行 | — | 步骤 ③：`Payments` 抽 `PayChannel` | 顺手给零覆盖的支付路径加测试 |
| **P2** | `upgrade` → `upgrade.net`（编解码依赖网络） | `UpgradeNodeCodec.java:163, 207` | — | 把 `NodeEffectWire` 下沉到共享包（如 `upgrade.wire`），`net` 与 `upgrade` 都依赖它 | 这是**方向错误**，不只是排序问题 |
| **P2** | `client` ↔ `upgrade.client` 反过来 | `ClientQueueState.java:6` | — | 步骤 ④：`QueueItemWire` 下沉到共享 wire 包 | 与上一条同源，可一次做完 |
| **P3** | `menu/PowerCoreMenu` 写通道无幂等 | `docs/plan/ROADMAP.md` §6.7 第 3 条 | — | 已记录为**已知设计债**，当前无害 | 不动 |
| **P3** | 12 处 `@Deprecated` | `UpgradeNode.java`(6)、`CalculationContext.java`(2)、`CraftTicketRegistry.java`(2)、`FactorRegistry.java`(1)、`MekanismChemicalHandler.java`(1) | — | 按 `ROADMAP.md` §6.2 节奏清理 | 与结构优化正交 |

---

## 7. 现状诚实清单：本文**没有**做的事

| 没做 | 原因 |
|---|---|
| 没有实际执行任何重构 | 本次任务是「打好基础」。§5 每步都给了验收口径 |
| 没验证 §5.1 的 ① 在真实构建中通过 | `VoidCore.java:35` 的 `@Mod(VoidCore.MODID)` 是注解参数，需编译期常量；委托写法在语义上满足，但**未跑 `mc_gradle build` 验证**。改前必须先 build |
| 没有接 ArchUnit / Checkstyle / PMD | 项目**零静态分析工具**。建议第一条规则就是「`logic` 不得 import `net.minecraft`」，把 §4 的违约变成构建期失败 |
| 没有 CI | 无 `.github/`。`check-isolation.gradle` 已挂 `check`，是最小门禁雏形 |
| 没有测 `client` / `blockentity` 行为 | 需真实客户端（`docs/plan/PENDING_VERIFICATION.md` §二）。本文只主张「把纯几何/纯状态判定抽出来」这类不需要客户端的部分 |
| 没做最小反馈边集的**最优解** | 最小反馈弧集是 NP-hard。§5.1 步骤⑤的 9 条边（做完 ①–④ 后剩余）是**贪心上界**，不是最优 |
| 没做 `blockentity` / `client` 的接缝设计 | §6 只说「先抽什么」（如 `PayChannel`、7 个纯 static 方法），**没有**给出具体的接口签名。那是实际重构时的第一步工作 |
| 没核对 `UpgradeTreeValidator` 787 行净代码的内部结构 | 它有 1260 行、535 行测试，是**测试最完备的大类**，暂时不是瓶颈。但它有 3 个嵌套 record（`Issue`/`Result`/`TopologyStats`），拆分价值待评估 |

---

## 8. 复算命令

```bash
# 1. 包级依赖图 + SCC + 贪心破环（本文 §3、§5.1 的全部数字）
python tools/analyze_package_graph.py

# 2. 图表
python tools/render_structure_charts.py

# 3. 测试基线（897 tests / 0 failed / 1 skipped，3.2s）=> 兼含 checkMekanismIsolation 的完整构建
mc_gradle build
```

`tools/analyze_package_graph.py` 的关键实现点（**复用时别省**）：

```python
IMPORT_RE = re.compile(r"(?m)^\s*import\s+(?:static\s+)?(dev\.voidcore[\w.]*);")
FQ_RE     = re.compile(r"dev\.voidcore\.[a-z][\w.]*\.[A-Z]\w*")

for line in text.splitlines():
    if line.strip().startswith(("*", "//", "/*")):
        continue                       # ← 跳过注释行，否则 29 行 Javadoc 会造出假边
    for fqn in FQ_RE.findall(line):
        targets.add(fqn.rsplit(".", 1)[0])
# import ∪ 全限定名（去注释）才得到真实的包级依赖
```

---

## 9. 给下一个 agent 的接手顺序

1. **先读 §0 + §5.2** —— §5.2.1 的 9 条真问题是待办全集，每条带 `文件:行`。
2. 再读 `docs/plan/STATUS.md` §2（已确定的基线）与 `docs/plan/ROADMAP.md` §6.7（已知设计债）——**这两节列的东西不要顺手改**。
3. 动结构之前读 `.qoder/repowiki/zh/content/架构概览/性能约束与安全边界.md` 的 R-1 ~ R-15，**改完重新对照**。
4. 改完任意一步：`mc_gradle build` + `mc_gradle test` + `project_compass_update`，然后跑 `python tools/analyze_package_graph.py` 确认环内包数按预期下降。
5. **不要**依据 `ARCHITECTURE.md` 的「模块没有测试文件」或「孤立文件」删除任何代码——先按 §1.1 核实引用。
6. **不要**再犯本文 §5.1 记录的那个错误：**只看 `import` 会少算依赖**。

---

## 附：本次刷新的数据变化（2026-11-29 → 2026-12-02）

`project_compass_update` 增量结果：**新增 131 / 变更 49 / 删除 53 / 未变 255**。

| 指标 | 11-29 | 12-02 | 变化 |
|---|---:|---:|---|
| IR 模块 | 39 | **53** | +14 |
| IR 文件 | 194 | **435** | +241 |
| IR 符号 | 4 366 | **10 010** | +5 644 |
| Java 文件 | 85 | **169** | +84 |
| Java LOC | 21 062 | **49 114** | +28 052 |
| 未解析调用 | 5 202 / 8 319（62.5%） | **12 883 / 18 937（68.0%）** | +5.5pt |

> 未解析占比升高属**正常**：新增的 `upgrade/queue/craft`（12 文件 3679 行）与 `client` 大量调 MC/AE2 API，静态分析无法跨 jar 归因。**68% 不代表没有依赖，只代表无法静态确定。**

---

*本文档原在 `docs/project-compass/`，2026-12-10 移入 `docs/research/`，是**手工维护**的文件，`project_compass_report` 重新生成时不会覆盖它。改动请直接编辑本文并更新页首时间戳。*
