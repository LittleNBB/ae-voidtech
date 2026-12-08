# PLAN — 让 `QueueAction.Craft` 真正走 AE2 自动合成

> ## 当前执行审计（2026-12-08）
>
> 本计划所述 AE2 自动合成路径已在当前工作树实现。`gradlew check --offline --console=plain` 通过，测试报告为 1,292 个测试、0 失败，Mekanism 隔离扫描 398 个文件、0 违规。
> AE2 CPU 的实际下单、取消、区块卸载恢复和真实产物交付仍需用户在游戏内验收；本记录不代表这些场景已实测。此计划最初的只读阶段约束已结束。用户于 2026-12-08 明确要求审计后提交，因此下方“不执行 git add/commit”和“不碰 docs”的原约束不再适用。游戏内测试仍由用户执行，本次不生成 JAR。

项目：`X:\AI\AI对话\我的世界模组开发\void-core`（mod id `voidcore`，包 `dev.voidcore`）
计划原阶段：A（PLAN），日期 **2026-12-06**。本文件记录的 B（骨架）/ C（内容）/ D（验收）是当时计划分段。AE2 源码核对依据为本地 checkout `参考模组\Applied-Energistics-2`，git tag `neoforge/v19.2.20`。

> ⚠ 本阶段（A）没有改任何代码、没有跑任何构建。所有「现状」描述都来自对仓库文件的实读，
> 行号是**改前**的行号。

---

## 1. 目标与成功判据

### 1.1 目的（不是症状）

当前 `QueueExecutor.craft(...)` 只打一句 debug 日志（`QueueExecutor.java:171-179`），
原因是 `CraftTicketRegistry.SUBMIT_GATE_OPEN = false`（`CraftTicketRegistry.java:71`）——
一道写死的编译期常量把「真实提交」锁死在代码里。玩家看到的是「队列说缺材料，但永远不动」。

要的结果状态：**队列在为缺口下单**，而不是「队列在描述缺口」。

### 1.2 成功判据（可执行）

| # | 判据 | 验证手段 |
|---|---|---|
| S1 | 没有活动单、缓冲区为空、ME 侧确有缺口、恢复已完成、网格在线时，核心会在若干 tick 内**真的**向 AE2 提交一单（`ICraftingLink` 非空且进入 `links`） | 代码审查 + D 的编译/单测（无实机，见 §7 风险 R12） |
| S2 | `CraftTicketRegistry` 里不再存在 `SUBMIT_GATE_OPEN`，`register()` 不再抛 `IllegalStateException` | `grep SUBMIT_GATE_OPEN src/` 零命中（测试注释除外，见 §6） |
| S3 | 合成目标只由 **ME 侧缺口**推导；背包侧缺口只影响显示，不会驱动下单 | 新增零 MC 契约测试 |
| S4 | 同一时刻**最多一个**未完成的计算 + **最多一张**活动单 | `CraftCalculationSlot` 单测 |
| S5 | 计算不阻塞服务端线程（永远不 `Future.get()` 在未完成时） | 代码审查 + 每 tick `pollCalculation` 的设计 |
| S6 | 真实破坏方块时取消本核心的 link 并返还已缓冲产物；**区块卸载不取消、不丢弃** | 代码审查（`PowerCoreBlock#onRemove`） |
| S7 | `src/test` 仍然**零 MC / 零 AE2 依赖** | `grep -r "net.minecraft\|appeng" src/test` 零命中 |
| S8 | `gradlew build` 通过（含全部既有测试与 `checkMekanismIsolation`） | D 执行 §7 |
| S9 | 全库不再有「真实提交未开放 / 只记日志」这类用户可见文案或 Javadoc 断言 | 全文 grep + 人工复核 |

### 1.3 初始计划阶段边界（历史记录）

以下是 2026-12-06 只读计划阶段的边界。2026-12-08 用户已明确授权工作树审计、文档校准与 Git 提交。

- 不重构 `Payments` / `CraftIngestBuffer` / `CraftPersistCodec` / `RetireObservation` 的既有语义。
- 不改 `build.gradle` 依赖，不改 wrapper，不改 `gradle.properties`。
- 不新增队列线格式字段（`QueueItemWire` / `UpgradeTreeSyncPayload` 不动）。
- 当时不碰 `docs/`，也不执行 `git add/commit/stash/checkout`；这些限制只适用于原只读计划阶段，已被用户 2026-12-08 的明确授权取代。
- 不删无关文件。
- 不跑 `runClient` / `runServer`。

---

## 2. 平台与版本判定（时代推理）

| 项 | 值 | 证据 |
|---|---|---|
| MC 线 | **1.21.1** | `gradle.properties:19` `minecraft_version=1.21.1` |
| 加载器 | **NeoForge 21.1.249** | `gradle.properties:20` `neo_version=21.1.249` |
| 构建插件 | **ModDevGradle 2.0.144** | `build.gradle:4` `id 'net.neoforged.moddev' version '2.0.144'` |
| Java | **21** | `build.gradle:76` `languageVersion = 21`；`gradle.properties:42` 指向 jdk-21 |
| 元数据 | `META-INF/neoforge.mods.toml` | `processResources` 里按该文件名做 `expand`（`build.gradle:168`） |
| AE2 | `org.appliedenergistics:appliedenergistics2:19.2.20`，`compileOnly` | `build.gradle:19` |
| test 源集 | 零 MC / 零 AE2，JUnit 5 | `build.gradle:27-49`（含两次 `unitTest` 失败记录） |

**时代结论**：这是 **Modern 1.20.5–1.21.x 线**（JDK 21、NeoForge、`neoforge.mods.toml`、官方 mojmap）。
因此：`Level`/`BlockState`/`BuiltInRegistries` 都用 mojmap 名；方块侧用 `onRemove(BlockState, Level, BlockPos, BlockState, boolean)`
（1.21.1 签名，已从 AE2 源码同版本核验，见 §3.9）；不需要任何映射迁移。

**测试源集红线**：新类 `CraftCalculationSlot` 必须只 import `java.*`。
任何 `net.minecraft.*` / `appeng.*` 出现在 `src/test` 或该类里都是硬失败（`build.gradle:44-49` 有两次踩坑记录）。

---

## 3. 已核验的 AE2 API 事实（附来源与行号）

> 全部来自本地 AE2 19.2.20 源码（tag `neoforge/v19.2.20`，2026-12-06 实读）。
> 路径前缀 `AE2 = X:\AI\AI对话\我的世界模组开发\参考模组\Applied-Energistics-2\src\main\java\appeng`。

### 3.1 计算（异步，绝不阻塞）

| API | 位置 | 事实 |
|---|---|---|
| `Future<ICraftingPlan> beginCraftingCalculation(Level, ICraftingSimulationRequester, AEKey, long, CalculationStrategy)` | `AE2/api/networking/crafting/ICraftingService.java:110-111` | javadoc 原文 **"do not wait on this, your be waiting forever"**（第 107-108 行） |
| 实现 | `AE2/me/service/CraftingService.java:346-357` | `CRAFTING_POOL.submit(job::run)` —— 真后台线程池；`level==null||simRequester==null` 抛 `IllegalArgumentException` |
| 计算的驾驶方式 | `AE2/crafting/CraftingCalculation.java:83-97`、`171-198`、`230-257` | 后台线程 `run()` → `TickHandler.registerCraftingSimulation` → 主线程 `simulateFor(micros)` 唤醒/挂起；**主线程每 tick 只借它几毫秒** |
| 注册点 | `AE2/hooks/ticking/TickHandler.java:320-326`、`331-350` | `craftingJobs` 是 `LinkedListMultimap`（同一 level 可多单）；每 tick 按任务数均分 `craftingCalculationTimePerTick` |
| 客户端 level 会炸 | `TickHandler.java:321` | `Preconditions.checkArgument(!level.isClientSide, "Trying to register a crafting job for a client-level")` —— 只有 `CraftingCalculation.run()` 真的执行时才炸（在**后台线程**里），表现是 Future 里一个 `IllegalArgumentException`，而不是调用点的异常。所以 `beginCalculation` 必须以服务端 level 入参 |
| 策略 | `AE2/api/networking/crafting/CalculationStrategy.java:3-13` | `REPORT_MISSING_ITEMS` = 凑不齐就产出「缺料」计划（`simulation()==true`）；`CRAFT_LESS` = 先二分找能造的最大量 |

**结论（写进代码注释）**：`beginCraftingCalculation` 的 Future 在后台跑、由主线程 tick 推进。
**任何 `.get()` 前必须先 `isDone()`**，否则就是把服务端主线程死锁在等一个需要主线程才能推进的任务上
（`CraftingCalculation.handlePausing` 里 `monitor.wait()` 等主线程 `simulateFor`）——这是本任务最大的死锁坑。

### 3.2 计划对象

| 成员 | 位置 | 事实 |
|---|---|---|
| `GenericStack finalOutput()` | `AE2/api/networking/crafting/ICraftingPlan.java:40` | `GenericStack` 是 `record GenericStack(AEKey what, long amount)`（`AE2/api/stacks/GenericStack.java:35`） |
| `long bytes()` | 同文件 `:45` | CPU 容量门槛（`getAvailableStorage() < plan.bytes()` → `CPU_TOO_SMALL`） |
| `boolean simulation()` | 同文件 `:50` | **true = 只是模拟**（缺料）；`submitJob` 对它直接返回 `INCOMPLETE_PLAN` |
| 计划构造 | `AE2/crafting/inv/CraftingSimulationState.java:196-207` | `finalOutput = new GenericStack(output, calculatedAmount)`；`CRAFT_LESS` 时 `calculatedAmount` 可**小于**请求量 |
| 真机计划实现 | `AE2/crafting/CraftingPlan.java:28-35` | record，`simulation` 由 `calculation.isSimulation()` 透传 |

**结论**：产物量必须取 `plan.finalOutput().amount()`（可能被取整/降级），**不能**用我们请求的缺口量。

### 3.3 提交

| 事实 | 位置 |
|---|---|
| `ICraftingSubmitResult submitJob(ICraftingPlan, @Nullable ICraftingRequester, @Nullable ICraftingCPU, boolean prioritizePower, IActionSource)` | `ICraftingService.java:130-132` |
| `simulation()` → 立即 `CraftingSubmitResult.INCOMPLETE_PLAN` | `CraftingService.java:362-364` |
| CPU 选择：`isActive()` / `isBusy()` / `getAvailableStorage() < bytes()` / `canBeAutoSelectedFor(src)`，四类被拒都记进 `UnsuitableCpus` | `CraftingService.java:387-439`（`canBeAutoSelectedFor` 在 `:408`） |
| 全被拒 → `NO_CPU_FOUND`（无 CPU）或 `noSuitableCpu(...)`（有 CPU 但都不合适） | `CraftingService.java:415-381` |
| CPU 侧再校验：`job != null → CPU_BUSY`；`!cluster.isActive() → CPU_OFFLINE`；`storage < bytes → CPU_TOO_SMALL`；抽初始料失败 → `missingIngredient` | `AE2/crafting/execution/CraftingCpuLogic.java:85-103` |
| 成功且 `requester != null` → 生成 `linkReq` 并 `successful(linkReq)` | `CraftingCpuLogic.java:106-127` |
| `requester == null` → `successful(null)`（**没有 link**，产物会被静默丢弃） | `CraftingCpuLogic.java:128-130`，另见同文件 `pushItems` 的 `TODO` 与 `CraftingLink#insert` 第 156-158 行 |
| `successful()` 等价于 `errorCode() == null`；`link()` 可能为 null | `AE2/api/networking/crafting/ICraftingSubmitResult.java:11-34` |
| 错误码全集 | `CraftingSubmitErrorCode.java:13-39` |

**结论**：`submitJob` 会在**当前线程**做真实扣料（`tryExtractInitialItems`），所以只能在服务端主线程调用；
且必须校验 `successful() && link() != null`，否则拿不到 link 就等于「无 requester 提交」——产物会丢。

### 3.4 机器来源与 CPU 自动选择（决定 PASS/PLAYER_ONLY）

| 事实 | 位置 |
|---|---|
| `canBeAutoSelectedFor(source)`：`ANY → true`；`PLAYER_ONLY → source.player().isPresent()`；`MACHINE_ONLY → source.player().isEmpty()` | `AE2/me/cluster/implementations/CraftingCPUCluster.java:320-329` |
| `IActionSource.ofMachine(IActionHost)` | `AE2/api/networking/security/IActionSource.java:66-71` |
| `player()` / `machine()` 都是 `Optional` | 同文件 `:81`、`:93` |
| `ICraftingSimulationRequester`：`getActionSource()`；`getGridNode()` 默认由 `source.machine().map(IActionHost::getActionableNode)` 推出 | `AE2/api/networking/crafting/ICraftingSimulationRequester.java:16-34` |

**结论**：`IActionSource.ofMachine(core)` → `player()` 为空 → `MACHINE_ONLY` 与 `ANY` 可被选中，
`PLAYER_ONLY` 被合法排除。这符合既定裁决（不 re-litigate）。
若网络里**只有** `PLAYER_ONLY` CPU，会得到 `NO_SUITABLE_CPU_FOUND` ——必须把它当成「玩家要去做的事」，
用退避 + 明确日志告知，而不是当成 bug 重试。

### 3.5 计算线程里的来源捕获（必须照抄的写法）

| 事实 | 位置 |
|---|---|
| AE2 自己的机器请求把来源**捕获成局部变量**再传：`cg.beginCraftingCalculation(level, () -> mySrc, ...)` | `AE2/helpers/MultiCraftingTracker.java:106-107` |
| 模拟态对 player 来源用实时库存、对机器来源用**缓存**库存 | `AE2/crafting/inv/NetworkCraftingSimulationState.java:41-60` |

**结论**：`begin(...)` 必须在**服务端线程**先 `IActionSource src = sourceSupplier.get()` 捕获一次，
再传 `() -> src`。不要在 lambda 里再次 `sourceSupplier.get()` —— 那个 lambda 会在后台线程被调用，
而 `ofMachine(core)`/`getActionableNode()` 会触碰网格状态。这条要写成注释，因为它看起来「等价」。

### 3.6 link 的取消语义（有同步重入！）

| 事实 | 位置 |
|---|---|
| `CraftingLink.cancel()`：`done` 直接 return；否则置 `canceled`，再 `tie.cancel()`，然后 `tie = null` | `AE2/crafting/CraftingLink.java:103-116` |
| `isCanceled()` = 自身 canceled ∨ (`tie != null && tie.isCanceled()`)；`tie == null` 时为 false | 同文件 `:69-84` |
| `writeToNBT` 写 5 个键（`craftId/canceled/done/standalone/req`） | 同文件 `:123-130` |
| `insert(...)`：`tie == null` 或没有 requester → 返回 0（**产物静默蒸发**） | 同文件 `:155-166` |

**结论（必须写进注释）**：`link.cancel()` 会**同步**回调 `jobStateChange`（`CraftingLinkNexus#cancel` → request）。
所以：
- 回滚路径（register 失败时 cancel）必须在 **register 之前**已经确定不登记，且不能假设回调不存在；
- `cancelActiveLink()` 里 cancel 会让 `registry` 立刻把那张单推到 `CANCELED` 并 `retire`（项目里 `jobStateChange` 就是这么做的），
  迭代必须用 `registry.allTickets()` 的**副本**（该方法本来就返回 `List.copyOf`，OK）。

### 3.7 方块的破坏钩子（区分「真破坏」与「区块卸载」的**唯一**正确位置）

| 事实 | 位置 |
|---|---|
| `AEBaseEntityBlock.onRemove(BlockState, Level, BlockPos, BlockState, boolean)`：`!level.isClientSide && !newState.is(state.getBlock())` 时掉落 BE 内部物品，然后 `super.onRemove`（super 才移除 BE） | `AE2/block/AEBaseEntityBlock.java:125-139` |
| AE2 自己在 `AbstractCraftingUnitBlock.onRemove:93-105`、`QuantumBaseBlock.onRemove:90-102` 都用同一个判据 `newState.getBlock() == state.getBlock() → return`（纯状态变化） | 同目录 |

**结论（这是设计决定，写进注释）**：
`Block#onRemove` **只在方块状态真的被替换时**被调用（挖掘/替换/爆炸），
**区块卸载、世界卸载、维度卸载、存档保存都不会调用它** —— 那些只走 `onChunkUnloaded()` / `setRemoved()`。
因此破坏路径挂在 `PowerCoreBlock#onRemove`，`setRemoved()` / `onChunkUnloaded()` 的行为**一行都不改**。

### 3.8 项目侧已核验的现状（改前）

| 文件:行 | 现状 |
|---|---|
| `QueueExecutor.java:26` | 类注释表里 `Craft` 标成「❌ 占位」 |
| `QueueExecutor.java:31-42` | 一整段「为什么只能记日志」的论证（要被替换） |
| `QueueExecutor.java:171-179` | `craft(...)` 只打 debug |
| `CraftTicketRegistry.java:44-51` | 类注释 `{@link #submitGateOpen()}`（**这个方法根本不存在**，是注释漂移） |
| `CraftTicketRegistry.java:59-71` | `SUBMIT_GATE_OPEN = false` |
| `CraftTicketRegistry.java:208-224` | 两个 `canAcceptSubmission` 都 `&& SUBMIT_GATE_OPEN` |
| `CraftTicketRegistry.java:234-247` | `register()` 里 `throw new IllegalStateException(...)` |
| `QueueContext.java:209` | `missingFor` 是缺口唯一出口 |
| `CoreQueueContext.java:361-380` | `missingFor` 用 `pickChannel(fromMe, fromInv)`（混合通道） |
| `CoreQueueContext.java:388-397` | `pickChannel`：取 `deficitTotal` 更小者，平手 ME 优先 |
| `CoreQueueContext.java:460-478` | `cpuCoolingDown()` 恒 false + 「⚠ 打开 SUBMIT_GATE_OPEN 时必须回来实现它」 |
| `QueuePlanner.java:366-401` | ③-5 用 `gapsOf(outcome)`（混合通道） |
| `QueuePlanner.java:520-525` | `gapsOf`（改造后**唯一**调用点是 371 行 → 会变成死代码） |
| `PowerCoreBlockEntity.java:340-350` | `isSubmitGateOpen()` = `canAcceptSubmission(true)`（依赖常量） |
| `PowerCoreBlockEntity.java:1712-1723` | `tickServer` 顶部 `flushIngestBuffer()` |
| `PowerCoreBlockEntity.java:1741-1760` | `% TICKS_PER_SECOND == 0` 块（诊断/自动研究/调度/同步） |
| `PowerCoreBlockEntity.java:1172-1197` | `onChunkUnloaded` / `setRemoved` 只做 `invalidateRecovery()` |
| `PowerCoreBlockEntity.java:706-722` | requester 在构造器末尾创建并 `addService(ICraftingRequester.class, ...)` |
| `CoreCraftingRequester.java:702-704` | `canReserveFor(long)` 已存在（= `ingestBuffer.canReserve`） |
| `CoreCraftingRequester.java:655-665` | `resolveItemKey(String)` 私有静态，解析 `ResourceLocation → Item → AEItemKey` |
| `CoreCraftingRequester.java:384-393` | `keyOf(AEKey)` 私有静态（`AEItemKey → 注册名字符串`） |
| `PowerCoreBlock.java:54-188` | 无 `onRemove` / `playerWillDestroy`（整文件已复核） |
| `VoidCoreCommands.java:456-458` | inspect 输出「合成提交门禁：关闭（阶段 2B）」 |
| `VoidCoreCommands.java:584-599` | 命令自己的 `describeAction`，`Craft` 分支带「⚠ 提交门禁关闭，只会记日志」 |
| `QueueWireMapper.java:183-195` | `describeAction`，`Craft` 分支带「（提交门禁关闭，只记日志）」 |

### 3.9 待 D 在编译期确认的项（UNVERIFIED）

| # | 项 | 说明 |
|---|---|---|
| U1 | `AEItemKey.of(ItemLike)` vs `AEItemKey.of(ItemStack)` 的重载解析 | 两者都存在（`AEItemKey.java:68`、`:114`）；`Items.AIR` 需先排除（`of(ItemStack)` 对空栈返回 null，`of(ItemLike)` 不判）。沿用现有私有方法的写法即可 |
| U2 | `BlockState#is(Block)` 在 1.21.1 的可见性 | AE2 同版本源码直接用 `newState.is(state.getBlock())`（`AEBaseEntityBlock.java:128`），照抄即可 |
| U3 | `submitJob` 的 `prioritizePower=false` 语义 | 只在 `target == null` 时参与排序（`CraftingService.java:431-435`）。按既定裁决传 `false`（找低端 CPU） |
| U4 | `EnergyService` 相关（CPU 是否离线） | 不做显式预检，交给 `submitJob` 的 `CPU_OFFLINE` 错误码；不引入新依赖 |

> 以上都不需要新依赖或映射变更；若 D 编译报错，按 AE2 源码同名成员就地修正，**不要**改 `build.gradle`。

---

## 4. 设计决定（已定，不再讨论）

| # | 决定 | 落点 |
|---|---|---|
| D1 | 删掉 `SUBMIT_GATE_OPEN`；真实提交的唯一门槛是**实测状态**：无活动单 ∧ 缓冲区为空 ∧ ME 计划可用且已授权 ∧ 缓冲区容量 ≥ 计划产物量 ∧ 恢复已完成 ∧ 网格在线 | `CraftTicketRegistry` + BE 的 `CraftSubmissionGate` |
| D2 | **不动线格式**。不加字段、不加新 `QueueStatus` 值。等待/失败细节进日志与 `describeAction` 文案 | `QueueWireMapper` |
| D3 | 提交来源固定 `IActionSource.ofMachine(core)`；`MACHINE_ONLY`/`ANY` 可选中，`PLAYER_ONLY` 被合法排除 | `CoreCraftingRequester.beginCalculation` |
| D4 | 合成目标**只由 ME 侧缺口**推导（修掉 `pickChannel` 的混合通道缺陷对**下单**的影响）；显示仍然混合 | `QueueContext.craftingGapsFor` + `CoreQueueContext` + `QueuePlanner` ③-5 |
| D5 | 真实破坏时取消本核心 link + 返还已缓冲产物；**区块卸载不做任何取消/丢弃** | `PowerCoreBlock#onRemove` → `PowerCoreBlockEntity#onCoreDestroyed` |
| D6 | 每核心**至多一个**未完成计算 + **至多一张**活动单 | `CraftCalculationSlot` |
| D7 | 不提前扣料。支付仍然发生在产物回网之后的正常升级购买路径上（现状不变） | 不改 `Payments` / `tryUpgrade` |

**关于 `QueueStatus.WAITING_CPU`（需要 host 知悉的一处偏离）**：
D2 说「复用既有的 `WAITING_CPU`」。实读后发现**不能**把它作为**每项**状态产出：
`QueueStatus.java:108-123` 明确论证了「把全局闸门写成每项状态会让 UI 出现『所有项都在等 CPU』这种明显错误」，
且 `QueueContext#cpuCoolingDown` 的 javadoc（`QueueContext.java:252-266`）把这条写成了契约。
因此本计划的做法是：**不加新状态、不产出 `WAITING_CPU`**，把「正在计算 / 等 CPU / 提交失败原因」写进
日志与 `describeAction` 的 `Craft` 文案（"合成 16x minecraft:iron_ingot"）。
`WAITING_CPU` 继续留作将来「按项选 CPU」的预留值（它的 javadoc 已经这么写）。
**如果 host 坚持要在面板上看到「等待 CPU」，唯一合法做法是复用 `WAITING_CPU` 并同步修改上述两处论证**——
那会扩大改动面，本计划不做。→ 见 §8 风险 R13。

---

## 5. 文件归属表（B 骨架 / C 内容 / D 验收）

> 规则：**一个文件只归一个 owner**，避免并发写冲突。C 不改动 B 的文件；B 不碰既有文件。

### 5.1 主代码

| # | 文件 | Owner | 工作内容 |
|---|---|---|---|
| M1 | `src/main/java/dev/voidcore/upgrade/queue/craft/CraftCalculationSlot.java` | **B（新建，完整）** | 纯 JDK 类：单一未完成计算 + 有界指数退避。签名见 §5.3.1。零 MC/AE2 import |
| M2 | `.../queue/craft/CraftTicketRegistry.java` | **C** | 删 `SUBMIT_GATE_OPEN` 字段与类注释里那一段；`canAcceptSubmission(boolean)` = `!hasActive && ingestBufferEmpty`；`@Deprecated canAcceptSubmission()` = `!hasActive`；`register()` 去掉 `IllegalStateException`，保留 null 检查与重复 craftId 拒绝；`restore/retire/onStateChanged/diagnoseOrphans/requestCancel/markRecoveryCompleted/clear/selfCheck` **行为一字不改**；修掉漂移的 `{@link #submitGateOpen()}` |
| M3 | `.../queue/QueueContext.java` | **C** | 新增 `default List<ItemRequirement> craftingGapsFor(String nodeId) { return missingFor(nodeId); }` + 中文 javadoc（为什么允许下发的目标必须收窄到 ME 通道） |
| M4 | `.../queue/CoreQueueContext.java` | **C** | `@Override craftingGapsFor`：payer null / cost null / `cost.isEmpty()` / `planForMe == null` → `List.of()`；否则只映射 `shortfalls()`。`canAffordNow` / `missingFor` / `pickChannel` **一个字不改**。`cpuCoolingDown()` 的 javadoc 重写（“⚠ 打开 SUBMIT_GATE_OPEN” 必须消失，改为「全局闸门保持 false，真实节流在 CraftCalculationSlot」），**返回值仍为 false** |
| M5 | `.../queue/QueuePlanner.java` | **C** | ③-5 第 371 行改 `ctx.craftingGapsFor(outcome.nodeId())`；删掉变成死代码的 `gapsOf`（先用 grep 确认唯一调用点）；注释改写（ME-only 下单 vs 混合显示）；类注释 ③ 顺序块里 ③-5 的描述同步 |
| M6 | `.../queue/craft/CoreCraftingRequester.java` | **C** | 加 `CraftCalculationSlot` 字段 + getter；`Future<ICraftingPlan> pendingPlan`；`beginCalculation(...)`；`pollCalculation(...)`；`abortCalculation()`；`cancelActiveLink()`；嵌套 `interface CraftSubmissionGate` + `record Decision` + `enum CraftPollOutcome`；`resolveItemKey` 改 `public static`；类注释「阶段 2A 的边界：只接生命周期，不开放真实提交」整段重写。**`getRequestedJobs` / `insertCraftedItems` / `jobStateChange` / save / restore / flushIngestBuffer / retryRecovery / describeLinkStateForDiagnostics / forgetLink 行为不变** |
| M7 | `.../queue/QueueExecutor.java` | **C** | `craft(...)` 改真实路径 + 结果日志 + `Result` 映射；类注释表 `Craft` → 「✅ 真实提交」；删掉 31-42 行那段「为什么只能记日志」 |
| M8 | `.../upgrade/net/QueueWireMapper.java` | **C** | `describeAction` 的 `Craft` 分支去掉「（提交门禁关闭，只记日志）」，改成 `"合成 " + c.gap().describe()`；方法签名与 `QueueItemWire` 不动 |
| M9 | `.../blockentity/PowerCoreBlockEntity.java` | **C** | ① 私有 `CraftSubmissionGate` 实现（复核 §5.4）；② `public BeginCraftResult beginQueueCraft(String nodeId, ItemRequirement gap)`；③ `tickServer()` 顶部加每 tick `pollCalculation`；④ `public void onCoreDestroyed()`；⑤ `isSubmitGateOpen()` → `isCraftSubmissionReady()`（语义改成真实可提交性）并同步命令调用点；⑥ 相关 javadoc |
| M10 | `.../block/PowerCoreBlock.java` | **C** | 覆写 `onRemove(BlockState, Level, BlockPos, BlockState, boolean)`，只在 `!newState.is(state.getBlock())` 且服务端时调 `core.onCoreDestroyed()`，**在 `super.onRemove` 之前**；中文注释写清「区块卸载不走这里」 |
| M11 | `.../command/VoidCoreCommands.java` | **C** | ① 第 590-593 行 `Craft` 文案去掉「⚠ 提交门禁关闭，只会记日志」；② 第 456-458 行 inspect 的「合成提交门禁」段改成真实可提交性 + 阻塞原因；③ 若 M9 改了方法名，同步调用点 |

> M11 不在原任务清单的显式文件列表里，但 S9（不留“提交未开放”的可见断言）要求改它；
> 改动只有两处文案 + 一处方法名调用。**不改**其它命令逻辑。

### 5.2 测试

| # | 文件 | Owner | 工作内容 |
|---|---|---|---|
| T1 | `src/test/java/dev/voidcore/upgrade/queue/craft/CraftCalculationSlotTest.java` | **B（新建，完整）** | 见 §5.3.2 |
| T2 | `src/test/java/dev/voidcore/upgrade/queue/craft/CraftTicketRegistryGateTest.java` | **C** | 按新契约重写（§6.1） |
| T3 | `src/test/java/dev/voidcore/upgrade/queue/craft/OrphanProbeThresholdTest.java` | **C** | 第 297-320 行那一支改为「register 成功 → 真 SUBMITTED」，并**加强**为「诊断不计数、不升级」（§6.2） |
| T4 | `src/test/java/dev/voidcore/upgrade/queue/craft/PersistenceCrossFieldInvariantsTest.java` | **C** | 重写 `diagnosticsPassTrueOnPurpose()`（第 372-391 行）+ 类注释 I3 项去掉常量说法（§6.3）。其余 4 个 invariant 用例**不动** |
| T5 | `src/test/java/dev/voidcore/upgrade/queue/MeOnlyCraftGapsContractTest.java` | **C（新建）** | 见 §6.4 |
| T6 | `src/test/java/dev/voidcore/upgrade/queue/FakeQueueContext.java` | **不动**（默认方法使其无需改） | 若 C 发现非改不可，只允许加 `craftingGapsFor` override 并沿用 `callLog.add("craftingGapsFor")` 约定；**默认方案是不碰** |

### 5.3 B 需要交付的确切形状

#### 5.3.1 `CraftCalculationSlot`（零 MC）

```java
package dev.voidcore.upgrade.queue.craft;

/** 只允许 java.util / java.util.UUID / org.jetbrains.annotations.Nullable 依赖。 */
public final class CraftCalculationSlot {
    public static final long BASE_BACKOFF_TICKS = 100L;   // 5 秒
    public static final long MAX_BACKOFF_TICKS = 2400L;   // 2 分钟
    public static final int  MAX_TRACKED_FAILURES = 16;   // 防 1<<n 溢出

    public record Pending(String nodeId, long sequence, @Nullable UUID ownerAtEnqueue,
                          String itemId, long amount, long startedTick) {
        // 紧凑构造器：nodeId/itemId 非空白；amount > 0
    }

    private Pending pending;            // null = 空槽
    private long nextAllowedStartTick;  // 0 = 立即可试
    private int consecutiveFailures;
    @Nullable private String lastFailureReason;

    public boolean isBusy();                          // pending != null
    public boolean shouldStart(long nowTick);         // !isBusy() && nowTick >= nextAllowedStartTick
    public void begin(Pending p);                     // Objects.requireNonNull；覆盖前若已有 pending 抛 IllegalStateException（编程错误）
    public void clear();                              // 只清 pending
    public void recordSuccess();                      // failures=0, nextAllowed=0, lastFailureReason=null
    public void recordFailure(long nowTick, @Nullable String reason);
        // failures = min(failures + 1, MAX_TRACKED_FAILURES)
        // shift = min(failures - 1, 20)
        // backoff = min(MAX_BACKOFF, BASE << shift)   // 用 long 计算，再夹一次
        // nextAllowedStartTick = nowTick + backoff
        // lastFailureReason = reason
    public Optional<Pending> pending();               // 或 @Nullable Pending pending()，二选一，C 会用 getter
    public int consecutiveFailures();
    @Nullable public String lastFailureReason();
    public long nextAllowedStartTick();               // 供诊断/测试
    public String describe();                         // "空闲（下次可试 tick=N，连续失败 k，最后原因=…）"
}
```

要求：
- 全部 Javadoc 用中文，且**必须**说明三件事：① 为什么需要「单一未完成计算」（AE2 计算占主线程 tick，
  并发多个只会互相拖慢并让失败路径无法归因）；② 为什么退避必须有界（下限 100 防刷屏，上限 2400 ≈ 2 分钟，
  保证 CPU 被别的任务占着时不会永久放弃）；③ `MAX_TRACKED_FAILURES` 是防 `1 << n` 溢出的（16 次即到上限）。
- **不得**引入 `net.minecraft.*` / `appeng.*`；`int` 与 `long` 的 tick 口径与 `Level#getGameTime()` 一致（long）。

#### 5.3.2 `CraftCalculationSlotTest`（JUnit 5，零 MC）

必须覆盖（每条一个 `@Test`，`@DisplayName` 中文）：

| 用例 | 断言 |
|---|---|
| 空槽可启动 | `shouldStart(0) == true`、`isBusy() == false` |
| 单一未完成计算 | `begin(p)` 后 `isBusy() == true`、`shouldStart(任意大 tick) == false` |
| 重复 begin 是编程错误 | 第二次 `begin` 抛 `IllegalStateException` |
| `clear()` 释放槽位 | clear 后 `isBusy() == false`，且**不**清退避（用先 recordFailure 再 clear 验证 `nextAllowedStartTick` 保留） |
| 失败后必须等到 nextAllowed | `recordFailure(1000, "x")` → `shouldStart(1000+99) == false`、`shouldStart(1000+100) == true` |
| 指数增长 | 连续失败在第 1/2/3 次后分别要求 +100/+200/+400 |
| 上限夹取 | 连续失败 20 次后 backoff == `MAX_BACKOFF_TICKS`（不得溢出成负数） |
| `recordSuccess` 复位 | 先失败多次再 `recordSuccess()` → `consecutiveFailures()==0`、`nextAllowedStartTick()==0`、`shouldStart(0)==true`、`lastFailureReason()==null` |
| `Pending` 校验 | 空 nodeId / 空 itemId / `amount<=0` 抛 `IllegalArgumentException` |
| `describe()` 不含 null 字样 | 空槽与新失败两种状态下 `describe()` 均非空且不含 `"null"` |

> 提示：断言 backoff 用 `nextAllowedStartTick() - nowTick` 算差值，不要硬编码绝对 tick。

### 5.4 BE 的 `CraftSubmissionGate` 复核清单（C 实现时逐条对照，顺序即代码顺序）

对**新读到的**世界状态逐条判断，任一不满足 → `Decision.rejected(中文原因)`：

1. `this.level != null && !this.level.isClientSide`（防御：gate 只在服务端 tick 被调用）。
2. `craftTickets.hasActiveTicket() == false`（串行策略）。
3. `craftTickets.isRecoveryCompleted()`（恢复未完成时不许下单，否则会重复提交）。
4. `getMainNode().getGrid() != null` 且 `isCraftingServiceRegistered() == true`。
5. 队列里仍存在**同一个** nodeId，且 `sequence` 与 `ownerAtEnqueue` 与 pending 完全一致
   （在 `upgradeQueue.entries()` 里按 nodeId 找；找不到或不一致 → stale）。
6. 当前所有者 == `pending.ownerAtEnqueue()` 且非 null（等价于 `ownerChanged == false`；
   直接复用 `CoreQueueContext` 的 `currentOwnerId()` 语义，**不要**复制一份 `ownerChanged` 实现）。
7. 用 `new CoreQueueContext(this, resolveOwnerPlayer(), UpgradeTreeHolder.current(), stringKeyedLevels())`
   取 `craftingGapsFor(nodeId)`，找到 `itemId` 相同的那条且 `amount >= pending.amount()`
   （**至少**请求量；计划输出量可能更大，那是 AE2 的取整，不是缺口变大了）。
8. `craftingRequester.canReserveFor(plan.finalOutput().amount())`（用**计划**产物量，不是请求量）。

通过 → `Decision.approved("ME 缺口 xN 仍成立，缓冲区可容纳计划产物 N")`。
中文原因必须具体到「哪一条不满足」，因为它会进日志并被玩家用来排查。

---

## 6. 测试改造细则

### 6.1 `CraftTicketRegistryGateTest`（重写，同包，可改名）

新契约（类 Javadoc 改成中文，讲清新语义）：

| 用例 | 断言 |
|---|---|
| 空表可登记 | `register(ticket) == true`、`allTickets().size() == 1`、`hasActiveTicket() == true` |
| 不抛异常 | 同一用例内不得出现 `assertThrows` 于 `register` |
| `register(null)` | 仍抛 `NullPointerException` |
| 重复 craftId | 第二次 `register` 返回 `false` 且不覆盖（身份不被重放的回调改写） |
| `canAcceptSubmission(true)` 空表 | `true` |
| `canAcceptSubmission(true)` 有活动单 | `false` |
| `canAcceptSubmission(false)` 空表 | `false`（缓冲区非空） |
| `canAcceptSubmission(false)` 有活动单 | `false` |
| `canAcceptSubmission()` 弃用版 | 空表 `true`、有活动单 `false`（= `!hasActive`） |
| `restore()` 不受限 | 保持原断言：不抛、`true`、状态强制 `UNKNOWN`、`cancelRequested` 保留、幂等 |

删除：`RegisterIsBlocked` 整个 `@Nested`（以及 `SUBMIT_GATE_OPEN` 字面断言、`assertTrue(ex.getMessage().contains(...))`）。

### 6.2 `OrphanProbeThresholdTest`（改一处，保住意图）

原文（第 297-320 行）在证明「SUBMITTED 的单不被诊断计数/升级」，被迫用 `assertThrows(IllegalStateException)`
表达「造不出 SUBMITTED」。改法：

- 用 `registry.register(CraftTicket.submitted(craftId, "A", "minecraft:iron_ingot", 16L))` 造**真** SUBMITTED（`assertTrue` 返回值）；
- `assertEquals(CraftTicketState.SUBMITTED, registry.allTickets().get(0).state())`；
- 连续 `diagnoseOrphans(true)` 若干次 → `newly.isEmpty()` 且 `probesOf(craftId) == 0`；
- 保留 `restore` 强制 UNKNOWN 的那半段断言（原文第 315-319 行）作为对照用例。
- 删除对 `IllegalStateException` 的 `assertThrows` 与相关静态 import（若变为未使用）。

### 6.3 `PersistenceCrossFieldInvariantsTest#diagnosticsPassTrueOnPurpose`

新语义（不再有常量）：

- 空登记表：`canAcceptSubmission(true) == true`、`canAcceptSubmission(false) == false`
  → 证明「传 true 的诊断**能看到**可提交性，而不是恒 false」；
- 有活动单：两者都 `false` → 证明「诊断不会被缓冲区状态掩盖真实占用」；
- 断言 `canAcceptSubmission(true) == !hasActiveTicket()`（三条闸门里只剩这一条与缓冲区无关）；
- 类 Javadoc 的 I3 条目改写成「第三条闸门（缓冲区）严格更强；门禁常量已删除」。
- **不要**引入对 `isCraftSubmissionReady()` 的断言（那需要 MC 类型，test 源集拿不到）。

### 6.4 新增 `MeOnlyCraftGapsContractTest`（零 MC，包 `dev.voidcore.upgrade.queue`）

用一个**匿名 `QueueContext` 桩**（不碰 `FakeQueueContext`）承载三条契约：

1. **默认委托**：不 override `craftingGapsFor` 的桩，`ctx.craftingGapsFor("A")` 必须 `equals(ctx.missingFor("A"))`
   —— 钉住「老实现不实现也能编译且行为不变」这条兼容承诺。
2. **planner 用 ME 缺口下单**：override `craftingGapsFor` 返回 `iron x16`，而 `missingFor` 返回 `gold x8`；
   `plan(...)` 的动作必须是 `Craft(nodeId="A", gap=iron x16)` —— 证明下单目标来自 ME 缺口而不是显示缺口。
3. **ME 缺口为空则不下单也不改写**：`missingFor` 返回 `iron x16`（混合显示仍缺），`craftingGapsFor` 返回空列表；
   `plan(...)` 动作是 `Wait`，且该项状态**仍是** `BLOCKED_MATERIALS`、reason 仍是 `MissingMaterials`
   （不得被改写成 `BLOCKED_RECIPE` —— 没有可下发的目标 ≠ 造不出来）。
   前提：`canCraft` 对该桩返回 false（或用可造但空列表，验证「空列表直接跳过、不问 canCraft」）。

> 桩里的其余 10 个方法给最保守答案（参考 `QueueOwnershipTest.OwnerContext:216-289` 的写法）。
> 若桩里 `canCraft` 被调用次数可观察，可顺带断言用例 3 里 `canCraft` **零调用**。

---

## 7. D 的验收步骤（禁止实机，只编译+单测）

环境：
- `projectDir = X:\AI\AI对话\我的世界模组开发\void-core`（含 `gradlew`）
- JDK 21（`gradle.properties:42` 已 pin `C:/Users/X3259/.jdks/jdk-21.0.13.1+2`）
- 代理：`gradle.properties:43-46` 已设 `127.0.0.1:7890`；**不要**改这些

### 7.1 主命令

```json
mc_gradle {
  projectDir: "X:\\AI\\AI对话\\我的世界模组开发\\void-core",
  task: "build",
  args: ["--offline", "--console=plain"],
  timeoutMs: 900000
}
```

`build` 会连带跑 `test` 与 `checkMekanismIsolation`（`build.gradle:189-192`）。

### 7.2 结果判读

| 结果 | D 的动作 |
|---|---|
| `BUILD SUCCESSFUL` | 记录测试计数（`--console=plain` 下 Gradle 不打印总数，改为读 `build/test-results/test/*.xml` 汇总 `tests/failures/errors/skipped`；或补跑 `test --console=plain` 并抓 `N tests completed`） |
| 编译错误 | 按 §3 的 API 事实就地修**调用点**；若是 `AEItemKey.of` 重载歧义按 U1 处理；**不得**改 build.gradle |
| `--offline` 报依赖解析失败（`Could not resolve org.appliedenergistics:...`） | 先用 `args: ["--console=plain"]`（联网）重试一次；仍失败则**原样报告**并注明「pre-existing，与本次改动无关」 |
| `checkMekanismIsolation` 失败 | 先看失败项是否涉及 `voidcore.upgrade.queue.*`（本次不新增任何 mekanism 引用 → 应当无关）；原样报告 |
| 测试失败 | 只允许改**本次新增/重写**的 4 个测试；既有测试若因语义变更失败，先判断是否属 §5.1 声明的行为变更，否则回退代码 |

### 7.3 D 必须另外做的静态检查（不是构建）

```
grep -rn "SUBMIT_GATE_OPEN" src/            # 期望：零命中
grep -rn "只记日志\|提交门禁" src/main/      # 期望：零命中
grep -rln "net.minecraft\|appeng" src/test/ # 期望：零命中
grep -rn "import net.minecraft\|import appeng" \
     src/main/java/dev/voidcore/upgrade/queue/craft/CraftCalculationSlot.java  # 期望：零命中
```

`git status --porcelain` 必须只含本次涉及的文件；`docs/` 下**不得**出现新改动。

---

## 8. 风险清单

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| R1 | **主线程死锁**：在 `isDone()` 之前 `get()`，而后台计算等主线程 `simulateFor` | 服务端整卡死（最严重） | 代码审查固定顺序：`!isDone() → STILL_RUNNING` 立即返回；`get()` 只在其后。注释写明死锁机理 |
| R2 | `link.cancel()` **同步重入** `jobStateChange` | 回滚路径把未登记的单当已知单、或迭代时改集合 | 回滚在 `register` **之前** `cancel` + `links.remove`；`cancelActiveLink` 用 `allTickets()` 副本；注释写清 |
| R3 | 提交时 `simulation()==true` 的计划 | AE2 直接 `INCOMPLETE_PLAN`，若被当成功会空转 | 提交前硬判 `plan.simulation()` → `DISCARDED_SIMULATION` + 退避 |
| R4 | `link() == null`（requester 为 null 的提交） | 产物被静默丢弃（AE2 忽略返回值） | `link == null` → FAILED + 退避 + ERROR 日志 |
| R5 | `register` 失败留下悬挂 link | 产物注进一个没有票的单 | 回滚：`link.cancel()` + `links.remove` + 不登记 + `recordFailure` |
| R6 | 计划产物量 ≠ 请求量（`CRAFT_LESS`/取整） | 容量预留不足 → 产物溢出 | 容量用 `plan.finalOutput().amount()`；票面也存该值 |
| R7 | 机器来源用**缓存**库存做模拟（`NetworkCraftingSimulationState:49-58`） | 计划可能过时 → `MISSING_INGREDIENT` | 退避 + 明确日志；不在 tick 里重试风暴 |
| R8 | 只有 `PLAYER_ONLY` CPU 的网络 | 永远 `NO_SUITABLE_CPU_FOUND` | 属于玩家配置问题：退避到 2400 tick，日志写清「网络上没有可被机器自动选取的合成 CPU」 |
| R9 | 所有者离线 → `payments` 不可用 → ME 缺口空 | 计算被 gate 判 stale，队列停住 | 这是既有裁决（自动升级要求所有者在线上），由 `PauseCause.NETWORK_DOWN` 已经表达；gate 日志必须说清是「所有者离线」而不是「缺口消失」 |
| R10 | `isSubmitGateOpen()` 改名/改义牵连命令编译 | 编译失败 | 同一次提交内改命令两处；`grep isSubmitGateOpen` 清零 |
| R11 | `onRemove` 误触发（同一 block 的状态变化） | 破坏性取消 link | 用 `!newState.is(state.getBlock())` 守卫（与 AE2 自身写法一致） |
| R12 | **无实机验证**：本任务禁止 `runClient`/`runServer` | 真实 AE2 交互只能在编译期+单测层面保证 | 明确写进报告：S1/S5/S6 只到「代码级可推导正确」，实机验收待用户执行；`docs/plan/PENDING_VERIFICATION.md` 由用户维护，本任务不写 |
| R13 | D2 关于 `WAITING_CPU` 的偏离（§4 末） | 面板上看不到「等待 CPU」字样 | 已记录；若 host 要求，需同时改 `QueueStatus.java:108-123` 与 `QueueContext.java:252-266` 的两处论证 |
| R14 | 中文注释/UTF-8 | 乱码或编译告警 | `build.gradle:79-81` 已强制 UTF-8；不要把 `org.gradle.jvmargs` 的 `file.encoding=GBK` 改掉（`gradle.properties:4-12` 有踩坑记录） |
| R15 | 破坏时掉落产物分栈 > 64 | 物品消失 | 掉落必须按 `stack.getMaxStackSize()` 切分循环；剩余量用 `ingestBuffer.amountOf(itemId)` 重新读，**先快照再 flush 再重读** |
| R16 | `test` 源集被污染 | 全部测试挂（历史两次） | 新增/改动测试只 import JUnit + `dev.voidcore.*` 纯 JDK 类；`CraftCalculationSlot` 零 MC |
| R17 | `level.isClientSide` 传入客户端 level | 后台线程里抛 `IllegalArgumentException`，Future 拿到异常而非调用点报错（`TickHandler.java:321`） | `beginCalculation` 只接受 `ServerLevel`/服务端 `Level`；BE 侧传 `this.level` 并已由 `tickServer` 保证服务端 |
| R18 | 每 tick `pollCalculation` 的成本 | 每核心每 tick 一次 `Future.isDone()`（近乎免费）+ 偶尔 `get()` | `isDone()` 是纯 volatile 读；`get()` 仅在这一 tick 才发生。**不要**把它挪回 20 tick 块（那样提交延迟最多 1 秒且与 D2 的「尽快提交」相悖） |

---

## 9. 实施顺序（给 B/C 的排程建议）

1. **B**：先落 M1 + T1（自成一体，不依赖任何既有文件改动；C 需要它来编译 M6）。
2. **C**：M2 → M3 → M4 → M5（这条链自洽：注册表 → 上下文 → 决策），此时 T2/T3/T4/T5 可以改并跑通。
3. **C**：M6（依赖 M1）→ M9（依赖 M6 + M4）→ M7（依赖 M9）→ M8 → M10 → M11。
4. **D**：§7 全流程 + 静态检查 + `git status` 复核。

> 注意 M5 的 `craftingGapsFor` 调用在 T5 用例 2/3 里被直接钉住，所以 M5 与 T5 必须同一 owner（C）同步交付。

---

## 10. 交付物清单

- 主代码：M1（新建）+ M2–M11（修改）
- 测试：T1（新建）、T5（新建）、T2/T3/T4（重写/改）
- 报告：D 回填「命令 + 结果 + 测试计数 + 失败原文（如有）」
