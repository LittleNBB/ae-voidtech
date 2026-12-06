# 注册生命周期验证方案（P2-C1）
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-11-30
- 分支：`quality/arch-env`（基于 `main` 34715c7）
- 授权边界：**只出方案，不写生产代码**。本文所有 Java 片段都是伪代码/骨架示意，不可直接编译。
- 前置阅读：`docs/project-compass/VOIDCORE_STRUCTURE_BASELINE.md` §5.3（②「registry 解耦」为什么必须等一份注册顺序回归验证）、`docs/research/TEST_CLASSPATH_PROBE_RESULT.md` §四（test 源集能与不能碰 MC 的分界线）

---

## 0. 结论摘要

| # | 结论 |
|---|---|
| 1 | 推荐「`/voidcore selfcheck` 自检（断言体）+ `runServer` 驱动（执行器）」为主线，辅以**静态注册顺序审计**（本组已交付 `tools/registry_order_audit.py`）。 |
| 2 | **不建议 gametest**：它多一项结构 `.nbt` + 一个 `gameTestServer` run 配置的成本，而它唯一独有的能力（世界内方块/实体交互）不是「注册是否完整」这个问题所需要的。 |
| 3 | **test 源集这条路永久关闭**，不是「还没调通」。`build.gradle:34-49` 记录的两次失败是**类加载器隔离**，与配置无关。 |
| 4 | 注册阶段的可验证面**不止 6 个 `DeferredRegister`**：还有 3 处「注册期之外」的时序（`PartModels` 静态块、`FMLCommonSetupEvent` 里的 `setBlockEntity`、config 自检）。其中前两处**任何纯服务端方案都验不到**。 |
| 5 | 「注册顺序」这条基线**今天就能被自动化守住**（静态审计），而它恰好是 §5.3 ② 最可能改坏的东西 —— **顺序回归应当先于 registry 重构就位**。 |

---

## 1. 现状：注册面清点

### 1.1 七个文件（`src/main/java/dev/voidcore/registry/`）

| 文件 | 注册表 | 条目 | 注册期时序约束 | 依据 |
|---|---|---|---|---|
| `ModBlocks.java` | `Registries.BLOCK` | `void_core`、`power_core` | 无（不 deref 同包其它 Mod*） | `:20-21`、`:27`、`:39` |
| `ModItems.java` | `Registries.ITEM` | `void_core`、`power_core`、`void_compat_card`、`void_terminal` | ① **static 块必须在 `REGISTER` 之前**跑 `PartModels.registerModels`（AE2 在首个 `ModelEvent.RegisterAdditional` 时 freeze，之后再登记抛 `IllegalStateException`）；② 两个 BlockItem 的 lambda 在**注册事件期**deref `ModBlocks.VOID_CORE/POWER_CORE` | `:61-63`、`:65-66`、`:69-73` |
| `ModBlockEntities.java` | `Registries.BLOCK_ENTITY_TYPE` | `power_core` | `BlockEntityType.Builder.of(..., ModBlocks.POWER_CORE.get())` 在**注册事件期**deref 方块 | `:20-22` |
| `ModMenus.java` | `Registries.MENU` | `power_core`、`upgrade_tree` | `upgrade_tree` 经 `createUpgradeTreeType()` 间接自引用（JLS §8.3.3） | `:26-27`、`:50-56` |
| `ModDataComponents.java` | `Registries.DATA_COMPONENT_TYPE` | `core_link` | `persistent` + `networkSynchronized` 至少给一个 | `:26-30` |
| `ModCreativeTabs.java` | `Registries.CREATIVE_MODE_TAB` | `main` | `icon` / `displayItems` 的 lambda 在**填充期**deref `ModItems` | `:21-31` |
| `ModCapabilities.java` | 无 `DeferredRegister` | 5 处 `registerBlockEntity`（AE2 网格宿主 / ItemHandler / EnergyStorage / FluidHandler / Mekanism 化学品） | deref `ModBlockEntities.POWER_CORE`；**Mekanism 必须零 import**（软依赖 AD-7） | `:29-100`、`:95-98` |

### 1.2 挂载顺序（`VoidCore.java:49-95`，基线，见 `docs/plan/STATUS.md` §2）

```
52  ModBlocks.REGISTER.register(modEventBus)          ← 必须先
53  ModItems.REGISTER.register(modEventBus)
54  ModBlockEntities.REGISTER.register(modEventBus)
55  ModMenus.REGISTER.register(modEventBus)
56  ModDataComponents.REGISTER.register(modEventBus)
57  ModCreativeTabs.REGISTER.register(modEventBus)   ← 最后
60  modEventBus.addListener(ModCapabilities::register)
64  modEventBus.addListener(UpgradeTreeSyncSender::registerPayloads)
70  modEventBus.addListener(UpgradeBuyRequestHandler::registerPayloads)
75  modEventBus.addListener(QueueOpsHandler::registerPayloads)
```

源码注释（`:50-51`）给的理由是「物品要引用方块，所以这里先挂 ModBlocks」。实测依赖链是**三条**，不止一条：

| 被依赖方 | 依赖方 | 触发时机 | 依据 |
|---|---|---|---|
| `ModBlocks` | `ModItems` | 注册事件，BlockItem 构造 | `ModItems.java:70`、`:73` |
| `ModBlocks` | `ModBlockEntities` | 注册事件，`Builder.of` | `ModBlockEntities.java:21` |
| `ModItems` | `ModCreativeTabs` | 创造页填充 | `ModCreativeTabs.java:24`、`:26-29` |
| `ModBlockEntities` | `ModCapabilities` | `RegisterCapabilitiesEvent` | `ModCapabilities.java:35`、`:47`、`:68`、`:83`、`:99` |

> ⚠ `ModMenus` 不在任何依赖链上 —— 它只依赖 `menu` 包的两个类。它当前排在 `ModBlockEntities` 之后是**约定**而非**约束**。重构时若有人只按「依赖」重排、把 `ModMenus` 提到 `ModBlocks` 之前，编译与注册都不会坏；但若同时把 `ModMenus` 里那次自引用改成 `null`（`ModMenus.java:46-48` 明确禁止），就会在开窗时崩。**「顺序」与「顺序的副作用」是两件事，验证方案要分开覆盖。**

### 1.3 三处「注册期之外」的时序 —— 这才是验证的真正难点

| # | 时机 | 内容 | 依据 | 谁能验到 |
|---|---|---|---|---|
| A | 注册事件之前（类初始化） | `PartModels.registerModels(createModels(VoidTerminalPart.class))` | `ModItems.java:61-63` | **仅客户端**（模型烘焙） |
| B | `FMLCommonSetupEvent` | `ModBlocks.POWER_CORE.get().setBlockEntity(cls, type, null, serverTick)` | `VoidCore.java:89-95` | 服务端 / 客户端均可 |
| C | `FMLCommonSetupEvent` | COMMON 配置数值自检（`bandwidthPerLevel < 1` 警告） | `VoidCore.java:99-113` | 服务端 / 客户端均可 |

B 处是最危险的一处：`AEBaseEntityBlock#newBlockEntity` 的实现是 `blockEntityType.create(pos, state)`，**没跑过 setBlockEntity 就是运行时 NPE**（`PowerCoreBlock.java:32-34`、`VoidCore.java:84-88` 都有警告注释）。而这个 NPE 只在「有人真的右键放了发电核心」时才出现 —— **注册全部成功、日志全绿、服务端起得来，仍然可能漏掉它**。

> **这就是「注册验证」不能只等于「注册表里有条目」的原因。** 任何方案必须显式覆盖 B。

---

## 2. 为什么 test 源集这条路永久关闭

`build.gradle:34-49` 记录两次失败，两次的失败点不同，但根因同一个：

| # | 配置 | 失败形态 | 根因 |
|---|---|---|---|
| ① | `neoForge.unitTest { enable() }` | FML 在测试启动时加载 voidcore → 撞 `neoforge.mods.toml:37-39` 的 `ae2` `type="required"` → `Currently, ae2 is not installed` | 依赖解析发生在 FML 启动期 |
| ② | ① + `run/mods` jar 挂进 `testRuntimeOnly` | 依赖过了，但 `ClassNotFoundException: dev.voidcore.logic.CoreMathTest$Bandwidth`，**连原本能跑的 CoreMathTest 都挂** | **FML 的测试类加载器与 Gradle worker classloader 不共享** |

②的形态值得单独说明：报的是**我们自己的测试内部类**找不到，不是 MC 类找不到。这说明 FML 把自己的类加载器装成了测试 JVM 的上下文加载器，Gradle 用另一个加载器加载 `build/classes/java/test`，两边互不可见。**这不是配置问题，是架构冲突** —— 调参调不出来。

`TEST_CLASSPATH_PROBE_RESULT.md` §二给出了唯一可行的那条窄路（临时把 `sourceSets.main.compileClasspath` 挂到 test，能跑 `CompoundTag`/`ListTag`），但它同时证明 **`BuiltInRegistries` / `RegistryAccess` 一律不可用**（§四表格最后三行）。而注册验证的核心恰恰是注册表。

**结论：注册阶段的任何断言都必须跑在「FML 真的启动了」的 JVM 里。** 这句话把候选方案收敛到 `runServer` / `runClient` / `gameTestServer` 三类 run 配置上 —— 也就是 §3 要评的四条。

---

## 3. 四条路径逐条评估

### 3.1 路径 A：`runServer` + 启动到就绪后自动执行检查再退出

**可行性：可行，但「自动退出」需要自己造，NeoForge 不提供。**

已核实的事实：

| 项 | 事实 | 证据 |
|---|---|---|
| 任务存在 | 本 worktree 有 `runServer` / `runClient` / `runData`，**没有** `runGameTestServer` | `mc_gradle tasks` 实测输出（Mod development tasks 段） |
| 启动参数 | `server()` + `programArgument '--nogui'` | `build.gradle:144-147` |
| EULA | 服务端首启会因缺 `eula.txt` 立即退出 | 官方文档「Server Testing」+ 本机 `..\void-core\run\eula.txt` 内容为 `eula=true` |
| AE2 硬依赖 | 需要 `run/mods/` 有 AE2 + GuideME（+ 可选 Mekanism） | `neoforge.mods.toml:37-39`；实机目录 `..\void-core\run\mods\` 有 `appliedenergistics2-19.2.20.jar`、`guideme-21.1.1.jar`、`Mekanism-1.21.1-10.7.19.85.jar` |
| **本 worktree 的 `run/` 是空的** | `run/` 被 `.gitignore:14` 排除，worktree 里没有这个目录 | `glob run/**` 无结果 |

「自动退出」的三条实现路线，按可靠性排序：

| 方案 | 做法 | 风险 |
|---|---|---|
| **A1（推荐）** | 系统属性门控：`-Dvoidcore.selfcheck=true` 时，在 `ServerStartedEvent` 上跑自检 → 打 `SELFCHECK PASS/FAIL n` 标记 → `server.halt(false)` | 需要一个**新文件**（`ServerStartedEvent` 监听器）。属生产代码，但**默认关闭时零行为**（属性不设就 return）。这不是「今天做」的项，是选定方案后的第一步。 |
| A2 | 向 stdin 写 `stop` | `--nogui` 下服务端有控制台读线程，但**该线程类名与行为本轮未在本机 MC 源码中核实**（`net/` 下只有 `net.neoforged.*`）→ **UNVERIFIED**。且启动耗时不定，`echo stop \| gradlew runServer` 会在就绪前就写进去。 |
| A3 | 外部脚本 tail `run/logs/latest.log` 等标记 → 杀进程 | 可行但退出码不可信（`mc_gradle` 只能拿到被杀的码）。**只能当兜底**。 |

**能验证什么**（这是四条里最广的）：
- 完整 FML 加载 + `neoforge.mods.toml` 依赖解析（AE2/GuideME/Mekanism 版本区间）
- 6 个 `DeferredRegister` 全部绑定（`DeferredHolder.isBound()`）
- `ModCapabilities` 的 5 处 `registerBlockEntity` 不撞「capability provider already registered」（`ModCapabilities.java:21-22` 记的风险）
- **B 处 `setBlockEntity`**（§1.3）
- `VoidCore.java:126-127` 的 `AddReloadListenerEvent` → `UpgradeNodeLoader.prepare/apply` 真的跑过一遍，143 个节点 JSON 被 Codec 解析
- `VoidCore.java:138` 的 `RegisterCommandsEvent`

**不能验证什么**：
- **A 处 `PartModels`**（客户端烘焙）
- 创造页的实际填充结果（`displayItems` 只在客户端 GUI 里跑）
- 客户端 `ClientSetup` / `ModMenus` 的菜单工厂

**成本：中**。三个 jar（约 8.2 MB + 小）要拷进 worktree 的 `run/mods/`、要造 `eula.txt`、加一个新类、加一个驱动脚本。首次 `runServer` 还要下 assets/neoform（`build.gradle` 里没缓存的话 3-10 分钟）。

---

### 3.2 路径 B：把 `/voidcore` 扩展成自检命令

**可行性：高。这是四条里唯一「几乎零新增基建」的。**

现状核实：

| 项 | 事实 | 证据 |
|---|---|---|
| 命令已存在 | `dispatcher.register(Commands.literal("voidcore"))`，子命令 `queue inspect/add/remove/clear/autoresume/autopause/retry-recovery/acknowledge-orphan` | `VoidCoreCommands.java:66-114` |
| 注册时机 | `RegisterCommandsEvent`（游戏总线，非 mod 总线） | `VoidCore.java:134-138`、`VoidCoreCommands.java:55-63` |
| 已有权限闸门 | `requires(VoidCoreCommands::requireOperator)`，统一的「玩家 + OP≥2」，控制台一律拒 | `VoidCoreCommands.java:121-131` |
| 已有诊断先例 | `inspect` 是**只读诊断**，`VoidCoreCommands.java:31` 明确标注 | 同上 |

**关键优劣**：命令在**服务端完全就绪之后**执行，此时

- `BuiltInRegistries` / `RegistryAccess` 全部可用（这正是 test 源集拿不到的东西）
- `DeferredHolder` 全部已解析
- §1.3 的 **B 处已经跑过**，可以**反向断言它跑对了**（`ModBlocks.POWER_CORE.get().getBlockEntityType() != null` 之类）

**能验证什么**：
- 每个注册项存在且 id 正确（`BuiltInRegistries.ITEM.containsKey(VoidCore.id("power_core"))`）
- `BlockEntityType` 已绑到 `POWER_CORE` 方块（**B 处的正确性断言**，不只是「没崩」）
- 能力可查：对一个已知坐标的 `Level` 调 `level.getCapability(...)`（需要放一个方块 → 见下）
- 升级树快照非空、`UpgradeTreeHolder.isAvailable()`、`quarantine` 清单为空
- Mekanism 隔离仍然成立（`ModList.isLoaded("mekanism")` 与 `MekanismCompat` 的实际行为一致）

**不能验证什么**：
- **注册顺序本身**。命令执行时一切已注册完毕，顺序错了要么早就崩了、要么根本没影响。**这一条是路径 B 的结构性盲区**，也是必须补静态审计（路径 D）的唯一理由。
- **A 处 `PartModels`**（客户端）
- 创造页填充

**成本：低**。一个 `selfcheck` 字面量 + 一个处理方法。要不要 `requires(OP)` 都能论证：建议**不加** `requires`（注册自检不改变状态，任何玩家跑都无害），或加但允许控制台（自检恰好是控制台最该能跑的东西 —— 而现有闸门拒绝控制台，`VoidCoreCommands.java:41-42` 的理由是「核心定位依赖玩家会话绑定」，对自检不成立）。

> ⚠（实现时必读）现有 `requireOperator` 拒绝控制台这条**不能直接复用**给自检。若复用，路径 A 的 stdin 驱动就只能以玩家身份跑，而 `runServer` 里没有玩家。

---

### 3.3 路径 C：Gametest 框架

**可行性：1.21.1 上有，且是真 API —— 但成本最高。**

已核实的事实（**本地 NeoForge 源码为准**，因为我手上就有反编译源）：

| 项 | 事实 | 证据 |
|---|---|---|
| 开关 | `isGametestEnabled() = !FMLLoader.isProduction() && (SharedConstants.IS_RUNNING_IN_IDE \|\| isGametestServer() \|\| Boolean.getBoolean("neoforge.enableGameTest"))` | `..\net\neoforged\neoforge\gametest\GameTestHooks.java:32-34` |
| gametestServer 判定 | `Boolean.getBoolean("neoforge.gameTestServer")` | 同上 `:36-38` |
| 注册入口 | `RegisterGameTestsEvent`，**`IModBusEvent`**（mod 总线） | `..\net\neoforged\neoforge\event\RegisterGameTestsEvent.java:24`、`:39-53` |
| 命名空间过滤 | `neoforge.enabledGameTestNamespaces`（逗号分隔；空 = 全部） | `GameTestHooks.java:65-72` |
| 非 production 前提 | `!FMLLoader.isProduction()` —— dev run 满足 | `GameTestHooks.java:33` |
| run 配置 | ModDevGradle 支持的类型含 `gameTestServer`，写法 `gameTestServer { type = "gameTestServer" }` | ModDevGradle README（**搜索摘要**，原始 raw 抓取 30s 超时 → 标记为「摘要级已核实」） |
| 退出码契约 | GameTestServer「返回失败必需测试数作为退出码」，任务名 `gradlew runGameTestServer` | 官方 Documentation `docs/misc/gametest.md`（**已抓取全文**，但为 `main` 分支 = 26.x 版；1.21.1 上以本地源码为准） |
| 默认启用范围 | 只有 `client` 与 `gameTestServer` 默认启用；其它 run 需 `neoforge.enableGameTest=true` | 同上官方文档 |

**1.21.1 与 26.x 的 API 分叉（重要，别照抄新文档）**：官方 `main` 分支文档描述的是 `test_instance` / `test_environment` 数据包驱动模型（`data/<ns>/test_instance/*.json`）。**那是 1.21.5+ 的形态**。1.21.1 用的是 `@GameTest` 注解 + `@GameTestHolder` / `RegisterGameTestsEvent` + 一个结构模板 `.nbt` —— 这与我在本地读到的 `RegisterGameTestsEvent` / `GameTestHooks` 完全一致（它们 `import net.minecraft.gametest.framework.GameTest` / `GameTestRegistry`，是老的注解注册路径）。

**成本：高。** 具体项：
1. `neoForge { runs { gameTestServer { type = "gameTestServer"; systemProperty 'neoforge.enabledGameTestNamespaces', mod_id } } }` —— 改 `build.gradle`（本组无授权）
2. gametest 代码放哪个源集？放 `main` 会**打进发布 jar**（`build.gradle:152-156` 的 `mods { voidcore { sourceSet main } }`），需要 `enabledGameTestNamespaces` 过滤 + 自觉；放新源集则要新增 sourceSet 与依赖配置
3. 需要结构模板：`data/voidcore/structure/<name>.nbt`（按官方文档，`TestData#structure` 指向 `data/<ns>/structure/*.nbt`）—— 本仓库 `src/main/resources/data/voidcore/` 下**没有** `structure/` 目录（需新建，且 `.nbt` 得用结构方块导出或手写）
4. 仍然需要 `run/mods` 的 AE2 + GuideME（它是真服务端）→ **AE2 硬依赖问题一点没绕开，只是从「类加载器」变成「正常 run 目录」**
5. 「无 gametest 时默认崩溃」：多个 MDK 衍生 `build.gradle` 注释写 `By default, the server will crash when no gametests are provided`。**官方文档未确认此句** → 标记 **UNVERIFIED**。若成立，则它是个「配错就炸」的硬失败，对 CI 反而是好事，但不是「零配置安全网」。

**能验证什么**：世界内一切 —— 放方块、右键、跑 tick、断言 NBT。理论上能覆盖 §1.3 的 B 处**行为**（而不只是「类型非空」）。

**不能验证什么**：**A 处 `PartModels`**（gametest 是 server 端，无模型烘焙）；创造页填充。**和路径 A 的盲区完全相同。**

> **为什么最终不推荐它**：注册验证要的是「枚举全部注册项并断言」，那是**反射 + 注册表查询**，不需要世界。gametest 把成本抬到「结构模板 + 新 run + 源集归属」三件，换来的独有能力（方块交互）是 §1.3-B 的**更强版本**，而 B 已经有命令路径能覆盖「类型非空 + 能力可查」。**同样的盲区，三倍的成本。**

---

### 3.4 路径 D：离线静态审计（本组补充，基线未列）

**可行性：最高 —— 今天就能跑，零环境依赖，是唯一能守「注册顺序」的手段。**

依据：测试源集虽然碰不到 MC **运行时**，但**读源码文件**是既有成熟做法：

| 先例 | 做法 | 证据 |
|---|---|---|
| `VoidTerminalPartResourcesTest` | `Files.readString(JAVA.resolve("parts/VoidTerminalPart.java"))` + 正则断言 | `:52-53`、`:62`、`:176`、`:195` |
| `NodeEffectPipelineContractTest` | `readCode(...)` 读源码、剥注释后断言线格式顺序 | `:48-51`、`:61`、`:175`、`:209-231` |
| `UpgradeBuyRequestChannelTest` | 同款 `readCode` | `:39-42`、`:57` |
| `Phase0RegressionTest` | 直接读 `data/.../upgrade_node/*.json` 文本 | `:72`、`:106`、`:133` |

也就是说：**「用文本/结构分析替代运行时断言」在本项目已是既定工程手法**，不是新鲜事。

本组交付 `tools/registry_order_audit.py`，四项检查（详见脚本头注释）：

| # | 检查 | 守的是什么 |
|---|---|---|
| 1 | 每个含 `DeferredRegister` 的 `Mod*` 类都被 `VoidCore` 挂载**恰好一次** | 「新加注册表忘了挂」——静默失效，编译不报错 |
| 2 | 由跨类字段引用**自动推导**顺序约束（`ModItems` 用 `ModBlocks.X` ⇒ `ModBlocks` 必须先挂），校验实际挂载序满足全部约束 | §1.2 那四条依赖链，**重构 registry 时最容易被打破**（正是 `VOIDCORE_STRUCTURE_BASELINE.md` §5.3 ② 的前置条件） |
| 3 | 注册 id 只含 `[a-z0-9_./-]` | MC `ResourcePath` 规则；大写/空格/中文的 id 会在**注册事件期**才炸 |
| 4 | 同一注册表内 id 不重复 | 重复注册的表现是「后者覆盖前者」或启动期 `IllegalStateException`，与「少挂一个」一样难查 |

**能验证什么**：挂载完整性、**顺序**、id 合法性、id 唯一性。
**不能验证什么**：一切运行时事实（holder 是否真绑定、B 处是否跑对、能力是否撞车）。**它与路径 A/B 是互补关系，不是替代。**
**成本：极低**。纯 Python 3 标准库，无第三方依赖，只读源码。
**状态**：`UNVERIFIED（未执行）` —— 本子代理会话**没有 shell 工具**，无法运行 Python。脚本逻辑已对照现有 7 个文件逐条人工核对正则匹配结果，但**首次运行结果未经机器验证**。

---

## 4. 对比矩阵

| 维度 | A `runServer` | B `/voidcore selfcheck` | C gametest | D 静态审计 |
|---|---|---|---|---|
| 今天可做 | ❌（需 run/ 环境 + 新类） | ❌（需写生产代码） | ❌（需 build.gradle） | ✅ |
| 依赖 AE2 在 `run/mods` | 必须 | 不需要（命令本身） | 必须 | 不需要 |
| 覆盖 6 个 DeferredRegister | ✅ | ✅ | ✅ | ⚠ 仅结构，非运行时 |
| 覆盖 **B 处 setBlockEntity** | ✅ | ✅（可反向断言） | ✅✅（可测行为） | ❌ |
| 覆盖 **注册顺序** | ❌ | ❌ | ❌ | ✅ **唯一** |
| 覆盖 A 处 PartModels | ❌ | ❌ | ❌ | ❌ |
| 覆盖能力注册撞车 | ✅ | ✅ | ✅ | ❌ |
| 覆盖 143 节点 JSON 实解析 | ✅ | ✅ | ✅ | ⚠ 可加文本/结构检查 |
| 新增基建 | run/mods + eula + 新类 + 驱动脚 | 1 个 `Commands.literal` | run 配置 + 结构 nbt + 源集决策 | 1 个 py |
| 退出码可信 | ✅（A1） | ✅（被 A 驱动时） | ✅✅（原生） | ✅ |
| 成本 | 中 | **低** | **高** | **极低** |

---

## 5. 推荐方案

### 5.1 主线：B 为断言体，A 为驱动器

```
runServer (-Dvoidcore.selfcheck=true)
    └─ ServerStartedEvent
         └─ VoidCoreSelfCheck.run(server)        ← 断言体（B 思路，但走事件而非命令）
              ├─ 逐项 holder.isBound()
              ├─ BuiltInRegistries 按 id 查得到
              ├─ POWER_CORE 方块已绑 BE 类型（§1.3 B 处）
              ├─ 能力可查（§1.2 五处）
              ├─ UpgradeTreeHolder.isAvailable() && quarantined().isEmpty()
              └─ 打印 "SELFCHECK PASS" / "SELFCHECK FAIL n: ..."
         └─ server.halt(失败数 > 0)
```

**为什么断言体走事件而不是走命令**：命令路径在 `runServer` 里**没有玩家**，而现有 `requireOperator` 拒绝控制台（`VoidCoreCommands.java:41-42`、`:121-131`）。绕开它要给自检开一个「无玩家也允许」的例外 —— 那是在**放宽权限闸门**，比加一个 `ServerStartedEvent` 监听器风险更高。**命令形态仍然保留**（同一个 `VoidCoreSelfCheck.run(...)` 被 `/voidcore selfcheck` 调用），因为交互式排查比看日志方便。**一份实现，两个入口**。

**为什么 A1 用 `server.halt(boolean)`**：这是 MC 自带的「正常关服」入口，`false` 表示不等待玩家。它让退出码可信，避免路径 A3 的「杀进程」不可信问题。`halt` 的确切签名本轮**未在 MC 源码中核实**（`net/` 只有 `net.neoforged.*`）→ **UNVERIFIED**，实现时以 `MinecraftServer` 反编译源为准；若签名不符，退化到 A3（log 标记 + 外部杀进程）并用日志内容判成败。

### 5.2 副线（今天就能用）：D 静态审计，且**必须排在 registry 重构之前**

`VOIDCORE_STRUCTURE_BASELINE.md` §5.3 写得很清楚：

> ② 必须满足两个前提：1. 先写一份「注册顺序回归验证」（现有 `mc_gradle test` 覆盖不到注册阶段，因为它零 MC 依赖）

**D 正是那个前提**，而且是它唯一能负担得起的形态 —— 因为前提 ② 的第二条（不在多方块并行期内做）意味着这个验证器可能要先落地、静置一段时间。用 gametest 做前置验证器，等于为了一个还没批准的重构先付全额基建成本。

### 5.3 明确不推荐 C 的理由（一句话版）
C 的独有能力（世界内交互）不是「注册完整性」这个问题需要的，而它与 A/B 的**盲区完全相同**（都是服务端，都验不到 `PartModels`）。**同样的盲区，三倍成本。**

---

## 6. 若选推荐方案，第一步写什么（骨架示意，**非可编译代码**）

> ⚠ 下列片段只表达形状与断言清单。**本轮不写生产代码**，实现由后续授权决定。

### 6.1 断言体骨架 `dev/voidcore/registry/VoidCoreSelfCheck.java`（新文件）

```java
// 伪代码 —— 方法体是断言清单，不是最终实现
public final class VoidCoreSelfCheck {

    public record Result(int passed, List<String> failures) {}

    /** 两个入口共用：ServerStartedEvent（自动）与 /voidcore selfcheck（交互）。 */
    public static Result run(MinecraftServer server) {
        List<String> fail = new ArrayList<>();

        // ① 六个 DeferredRegister 的每一项都已绑定
        //    DeferredHolder#isBound() 已核实：..\net\neoforged\neoforge\registries\DeferredHolder.java:197
        require(fail, ModBlocks.VOID_CORE,          "block void_core");
        require(fail, ModBlocks.POWER_CORE,         "block power_core");
        require(fail, ModItems.VOID_CORE,           "item void_core");
        // ... 4 个 item + 1 个 BE + 2 个 menu + 1 个 component + 1 个 tab

        // ② id 在注册表里查得到（跨命名空间的真相，不只信 holder）
        checkId(fail, BuiltInRegistries.ITEM,  "voidcore:void_terminal");
        checkId(fail, BuiltInRegistries.BLOCK, "voidcore:power_core");

        // ③ §1.3 B 处的反向断言：setBlockEntity 真的跑过了
        //    若为 null → newBlockEntity 会在玩家放方块时 NPE（PowerCoreBlock.java:32-34）
        if (ModBlocks.POWER_CORE.get().getBlockEntityType() == null) {
            fail.add("POWER_CORE 未绑定 BlockEntityType —— FMLCommonSetupEvent 的 setBlockEntity 没跑");
        }

        // ④ 能力注册：五处都要能查（AE2 宿主 / Item / Energy / Fluid / Chemical）
        //    Chemical 只在 ModList.isLoaded("mekanism") 时查（ModCapabilities.java:89-99 的软依赖契约）

        // ⑤ 升级树：加载器真的解析过 143 个 JSON（UpgradeNodeLoader.java:72-122）
        if (!UpgradeTreeHolder.isAvailable())                      fail.add("升级树不可用");
        if (!UpgradeTreeHolder.current().quarantined().isEmpty())   fail.add("存在被隔离节点");

        return new Result(passed, fail);
    }
}
```

### 6.2 自动入口（`VoidCore.java` 构造函数内挂载，默认关闭）

```java
// 伪代码：只有 -Dvoidcore.selfcheck=true 时才挂，默认零行为
if (Boolean.getBoolean("voidcore.selfcheck")) {
    NeoForge.EVENT_BUS.addListener((ServerStartedEvent e) -> {
        var r = VoidCoreSelfCheck.run(e.getServer());
        // 打印标记行供外部脚本识别，再关服
        LOGGER.info("[voidcore] SELFCHECK {} failures={}", r.failures().isEmpty() ? "PASS" : "FAIL", r.failures().size());
        r.failures().forEach(f -> LOGGER.error("[voidcore] SELFCHECK-ITEM {}", f));
        e.getServer().halt(!r.failures().isEmpty());
    });
}
```

### 6.3 驱动脚本（`tools/run-selfcheck.ps1`，思路）

```
1. 若 run/eula.txt 不存在 → 写 eula=true（否则 runServer 立即退出）
2. 若 run/mods/ 缺 AE2/GuideME → 从 ..\void-core\run\mods\ 拷（或直接指向那个目录）
3. mc_gradle runServer，args = ["-Dvoidcore.selfcheck=true"]（注意：run 任务的 JVM 参数走
   build.gradle 的 jvmArgument，命令行 -D 不会传给 forked JVM —— 与 build.gradle:60-62 记录的
   同一个坑。所以属性要么写进 build.gradle 的 runs.server.jvmArgument，要么用环境变量）
4. 解析 run/logs/latest.log 收 SELFCHECK 行；以进程退出码为主判据
```

> ⚠ 第 3 步是**必须写进实现说明的坑**：`build.gradle:60-62` 与 `DEV_SCRIPTS.md` 都记录了「Gradle 不会把命令行 `-D` 转发给 forked 游戏 JVM」。`test` 任务靠 `systemProperty(...)` 显式转发；run 任务没有等价物，只能用 `jvmArgument`（静态）或环境变量（动态）。

### 6.4 静态审计（已交付，可直接跑）

```bash
python tools/registry_order_audit.py            # 人类可读报告
python tools/registry_order_audit.py --quiet    # 仅输出违规，CI 用
# 退出码 0 = 通过；1 = 有违规
```

---

## 7. 风险与未验证清单

| # | 项 | 状态 | 影响 |
|---|---|---|---|
| R1 | `MinecraftServer#halt(boolean)` 的确切签名 | **UNVERIFIED**（本地无 MC 源码） | 只影响 §6.2 的退出方式，退化方案明确 |
| R1b | `ServerStartedEvent` 与 `getServer()` | ✅ **已核实**：`..\net\neoforged\neoforge\event\server\ServerStartedEvent.java`（「after `ServerStartingEvent` when the server is available and ready to play」）+ `ServerLifecycleEvent.java:18`（`public MinecraftServer getServer()`） | 无 |
| R2 | `DeferredHolder#isBound()` 存在于 NeoForge 21.1.249 | ✅ **已核实**：`..\net\neoforged\neoforge\registries\DeferredHolder.java:197`（`public boolean isBound()`，实现为 `holder != null && holder.isBound()`）。另有 `:197` 的 `get()`/`asOptional()`（`:126`）可用 | 无 |
| R3 | `--nogui` 下 stdin 是否可驱动 `stop` | **UNVERIFIED** | 已有 A1/A3 兜底，不阻塞 |
| R4 | ModDevGradle README 的 `gameTestServer` 支持 | 摘要级已核实，raw 抓取超时 | 仅影响「不推荐 C」的论据，结论不依赖它 |
| R5 | 官方文档「无 gametest 则崩溃」 | **UNVERIFIED**（仅见 MDK 衍生脚本注释） | 仅影响 C 的评价，非结论 |
| R6 | **本 worktree 的 `run/` 为空** | 已实测 | 路径 A 落地前必须先备环境（3 jar + eula），否则一切 `runServer` 尝试都会先炸在依赖/许可上，容易被误判成「代码错」 |
| R7 | `tools/registry_order_audit.py` 未执行验证 | **UNVERIFIED（无 shell）** | 首次运行需人工看输出；逻辑已逐条对照源码 |
| R8 | `PartModels` 静态块（§1.3-A）**四条路径都验不到** | 已确认 | 这是本方案的真实残余盲区，只能靠 `runClient` 实机或客户端模型加载日志。不要把它写成「已覆盖」 |

---

## 8. 对下一步的硬约束（给做 registry 重构的人）

1. **先在 `main` 上把静态审计跑绿并纳入流程，再动 `registry/`。** 否则 §1.2 那四条依赖链断在哪一条都不会有人告诉你 —— 症状分别是「BlockItem 的方块是空气」「BE 类型绑不上」「创造页空白」，三者都不在编译期。
2. **`ModItems.java:61-63` 的 static 块顺序不可动**：它必须在 `REGISTER` 字段之前执行。任何「把注册改成 Supplier 惰性」的改造如果顺手把它挪进 lambda，后果是模型在 freeze 之后才登记 → `IllegalStateException` 或静默「模型失踪」（该文件 `:57-59` 已写明这个哑弹）。
3. **`ModMenus.java:46-48` 的 `null` 禁令**：`UPGRADE_TREE.get()` 的自引用绕法只能靠 `createUpgradeTreeType()` 那个方法体。改成传 `null` 会在 `ServerPlayer#initMenu` 崩。
4. **改完必跑**：`python tools/registry_order_audit.py`（顺序/id）→ 选定方案后补 `runServer` 自检（运行时）→ `runClient` 至少一次（`PartModels` 与创造页，唯一盲区）。
