# PROJECT_AUDIT.md — AE虚空科技 / void-core 项目现状审计

> **时效：D 历史快照** · 审计 2026-11-27 · 复核 2026-12-06
>
> 🔴 **勿作为现状依据**。这是项目第 1 天的审计，之后发生了数据驱动改造、成本数据化、
> 队列 GUI、18 个方块、三套多方块蓝图等全部工作。
> 现状看 `docs/plan/STATUS.md`。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 审计日期：2026-11-27
- 审计方式：只读代码 + 只读文档 + 只读日志/存档 + 实际执行构建
- 审计人：lead（root agent）
- **本报告不修改任何业务代码，不改变任何已确定的产品设计。**
- 标注约定：`[实测]` = 本次审计实际执行并看到输出；`[静态]` = 读代码/资源得出；`[待确认]` = 无法从现有材料判定。

---

## 〇、审计结论摘要

| 维度 | 结论 |
| --- | --- |
| 能编译吗 | **能**。[实测] `build` → BUILD SUCCESSFUL in 14s，产物 `build/libs/voidcore-0.1.0.jar`（72,820 B） |
| 能启动吗 | **能**（开发环境）。[实测/日志] `runServer` 到 `Done (5.329s)!`、`runClient` 到主菜单，均无本模组异常 |
| 核心闭环成立吗 | **代码层面成立，实机只走通一半**。存档统计证明玩家真的用过虚空核心/发电核心/面板，但**没有任何 AE2 物品的使用记录 → 接网发电从未实机验证** |
| 最大问题 | **存在两份互相冲突的设计文档**：`规划.txt`（2026-11-27，较新）与 `docs/archive/PLAN.md`（2026-11-26）+ 现有代码。冲突点在「AE 是否硬依赖」与「输入驱动 vs 吞吐驱动」，这两条直接影响架构，**必须由项目负责人裁决后才能继续开发** |

---

## 一、项目基本信息 [实测]

### 1.1 技术栈

| 项 | 值 | 来源 |
| --- | --- | --- |
| Minecraft | **1.21.1** | `gradle.properties: minecraft_version` |
| NeoForge | **21.1.249** | `gradle.properties: neo_version` |
| Java | **21**（toolchain 声明，实跑 Temurin 21.0.13.1） | `build.gradle: java.toolchain.languageVersion = 21`；`run/logs` 中 `JVM identified as Eclipse Adoptium OpenJDK 64-Bit Server VM 21.0.13.1+2-LTS` |
| AE2 | **19.2.20**，`compileOnly`，**硬依赖**（`type = "required"`） | `build.gradle`、`META-INF/neoforge.mods.toml:38` |
| GuideME | 21.1.1（AE2 运行期前置，未声明在本项目 toml） | `run/mods/guideme-21.1.1.jar`；AE2 自身 toml 声明 |
| Gradle | wrapper **9.2.1**（distributionUrl 已换腾讯镜像，`networkTimeout=120000`） | `gradle/wrapper/gradle-wrapper.properties` |
| moddev 插件 | **2.0.144** | `build.gradle` |
| mod id / 包 / 显示名 | `voidcore` / `dev.voidcore` / `Void Core` | `VoidCore.java`、`gradle.properties` |
| 许可证 | MIT | `LICENSE`、toml `license` |
| 版本号 | 0.1.0 | `gradle.properties: mod_version` |

**本机环境特殊项（已固化进 `gradle.properties`，勿删）**：JDK21 路径 `C:/Users/X3259/.jdks/jdk-21.0.13.1+2`、HTTP(S) 代理 `127.0.0.1:7890`、`-Djava.net.preferIPv4Stack=true`。

### 1.2 项目目录结构 [实测]

```
X:\AI\AI对话\我的世界模组开发\
├─ _artifacts\                     AE2 19.2.20 + GuideME 21.1.1 jar（构建/运行原料）
├─ 参考模组\
│  ├─ Flux-Networks\               参考库，git 分支 1.21，HEAD ea8b6e0，工作区干净
│  ├─ AE2-Lightning-Tech-Reborn\   参考库，git 分支 main，HEAD f1a5844b，工作区干净
│  ├─ 参考资料与实现要点\          00-索引.md / 01-FluxNetworks-通量粉尘机制.md / 02-ae2lt-架构范式.md（技术实现，余 8 篇）
│  └─ 美术与表现设计\              00-美术索引.md / 01-AE系列UI美术资源生成规范.md / 02..11（美术与反馈，12 篇 + images\）
└─ void-core\                      ← 实际项目（**不是 git 仓库**）
   ├─ 规划.txt                    850 行，2026-11-27 17:23 修改（最新）
   ├─ docs/archive/PLAN.md                    1,022 行，2026-11-26 21:36（84,044 B）
   ├─ docs/archive/NOTES.md                     6,820 B，2026-11-26
   ├─ README.md                    2,574 B
   ├─ LICENSE / build.gradle / settings.gradle / gradle.properties
   ├─ gradlew / gradlew.bat / gradle/wrapper/
   ├─ src/main/java/dev/voidcore/  24 个类，合计 2,229 行
   ├─ src/main/resources/          19 个资源文件（零 PNG）
   ├─ build/libs/voidcore-0.1.0.jar
   └─ run/                         开发运行目录（mods/ config/ logs/ saves/ world/）
```

### 1.3 源码规模 [实测]

24 个 Java 文件 / 2,229 行；最大文件 `PowerCoreBlockEntity.java`（424 行）、`Payments.java`（259 行）、`PowerCoreScreen.java`（238 行）、`GenesisHandler.java`（213 行）。

资源：19 个文件——`pack.mcmeta`、2 个 blockstate、6 个 model、2 个 lang、3 个 recipe、2 个 loot_table、2 个 tag、1 个 `neoforge.mods.toml`。**零二进制资源**，模型直接引用原版贴图。

**无测试源集**：`src/test` 不存在，`src/generated` 不存在，`build` 输出 `compileTestJava NO-SOURCE` / `test NO-SOURCE` [实测]。

---

## 二、功能实现情况

判定口径：**只有「代码存在 + 有实机证据」才算已实现且已验证**；仅代码存在一律记为「已实现但未验证」。

### 2.1 功能状态总表

| # | 功能 | 状态 | 依据 |
| --- | --- | --- | --- |
| 1 | 注册体系（方块/物品/BE/菜单/数据组件/创造页/能力） | **已实现且已验证** | [实测] 创造页 4 项经 `runClient` 加载；存档 stats 记录 `voidcore:void_core`、`voidcore:power_core`、`voidcore:void_core_panel` 被使用 |
| 2 | 「虚空核心」诞生仪式（左键三层压缩） | **已实现且已验证（几何正确性待确认）** | [实测/存档] stats：`bedrock:9`、`obsidian:8`、六种仪式材料各被 pick_up 与 dropped；`void_core` 被使用 2 次 → 仪式产出链被玩家真实触发过。**但存档不能证明触发时用的是「新三层」而非「旧右键」几何**（旧代码在 11-25/11-26 存在过）→ 标记"几何正确性"待人工复验 |
| 3 | 发电核心方块 + BlockEntity + AE 网格宿主 | 已实现但未验证 | [静态] `PowerCoreBlock extends AEBaseEntityBlock`、`PowerCoreBlockEntity extends AENetworkedBlockEntity`、`ModCapabilities` 注册 `IN_WORLD_GRID_NODE_HOST`。**存档无任何 AE2 物品使用记录 → 从未真的接过 ME 网络** |
| 4 | AE 能量直出（`injectPower`） | 已实现但未验证 | [静态] `tickServer()` 中 `grid.getEnergyService().injectPower(ae, MODULATE)`。从未实机跑到 |
| 5 | 投料（右键喂 1 个物品） | 已实现且已验证 | [实测/存档] `power_core` 被使用；材料有 pick_up/drop 记录 |
| 6 | 联系度 / EMA / 带宽九步公式 | 已实现但未验证 | [静态] `CoreMath.tick()` 与 PLAN §5.3 逐条对应；**无单测、无实机数值记录**（`debug.log` 里 `logEnergyPerSecond` 默认 false，无采样） |
| 7 | 升级树（3 生效节点 + 2 锁定节点，占位成本 flint×1） | 已实现且已验证 | [实测/存档] `void_core_panel` 被使用 2 次；`upgrade.ok` 消息路径存在。**但无日志证明等级真的 +1** → 建议复验 |
| 8 | 升级面板 GUI（176×166，联系度竖条/状态/3 行升级/按钮） | 已实现且已验证（渲染质量待确认） | [静态] `PowerCoreScreen` 全 `fill`/`drawString`；`runClient` 无 GUI 崩溃。玩家打开过面板（panel 使用 2 次） |
| 9 | 面板 ↔ 核心绑定（`voidcore:core_link` 数据组件） | 已实现且已验证 | [静态] `useOn` 写组件、`use` 校验后 `openMenu`；[实测] 无绑定相关异常 |
| 10 | 双通道支付（ME 优先 → 背包回退，先 SIMULATE 后 MODULATE） | 已实现但未验证 | [静态] `Payments.pay()` 逻辑完整、有回滚。**ME 分支从未跑过**（无 AE 网络），背包分支亦无日志证据 |
| 11 | FE 兼容卡 | **存在问题：只有壳** | [静态] `VoidCompatCardItem` 仅 tooltip；`PowerCoreBlockEntity.feStored` 字段存在但不参与计算；`ModCapabilities` 明确注释"不注册 EnergyStorage"；**没有任何放入卡槽的途径**（GUI 无槽位、无交互）。装上卡后代码只会**停止 AE 输出**（`if (!hasCompatCard() ...)`），不会产生任何 FE → 功能上是「装上就断电」 |
| 12 | AE 自动供料 / 自动投料 | 尚未开始 | [静态] 全仓无 `TickEvent`/`PlayerTickEvent` 供料逻辑；`gui.voidcore.auto_feed` 只有 lang 键，无 UI 无代码 |
| 13 | 原理文本（每级一段"为什么能升级"） | **存在问题：数据有、UI 不显示** | [静态] `Upgrade.principleKey(int)` 定义但**全仓 0 处调用**；lang 里 12 条 `voidcore.upgrade.*.N` 全是"占位文本"。原构想中"每点一个升级旁边写一段文本"**未呈现给玩家** |
| 14 | 模块化 / 多方块 | 尚未开始 | [静态] `UpgradeTree.MODULE` 仅登记为 locked；无结构方块、无多方块判定 |
| 15 | 白洞形态（后期视觉） | 尚未开始 | [静态] 无 `white_hole` 资源/代码 |
| 16 | 破坏基岩（终极科技） | 尚未开始 | [静态] 无相关代码（唯一 `BEDROCK` 出现在仪式结构判定里） |
| 17 | 物质分层计价（防无限源） | 尚未开始 | [静态] 只有空标签 `voidcore:rich_fuel`（values: []），无层级/计价逻辑 |
| 18 | 三时代演化（物质/结构/虚空） | 尚未开始 | [静态] 无时代概念 |
| 19 | 整合包作者配置面（吞吐/联系/升级树/开关可外部改） | **设计尚未确定** | 现有 config 只有 15 个全局数值键，全部硬编码在 `ModConfigSpec`；升级树成本写死在 `UpgradeTree` 的 Java 常量里 → 与 `规划.txt` 第四章"作者不改代码就能 retune"**差距极大** |
| 20 | 数据驱动内容加载（JSON 定义节点/模块/时代） | 设计尚未确定 | 无 datapack loader，无 codec，无 content registry |

### 2.2 分类小结

- **已实现且已验证**：注册体系、仪式（产出链）、投料、升级面板 GUI、面板绑定、升级按钮路径（3 项核心为 5 / 6 / 7）
- **已实现但未验证**：AE 接网、AE 能量直出、九步公式数值手感、双通道支付、升级等级实际递增
- **正在开发**：无（所有子 Agent 已结束，见第五章）
- **存在问题**：FE 兼容卡（装上即断电、无插入途径）、原理文本（数据有 UI 无）
- **尚未开始**：自动供料、模块化/多方块、白洞、破坏基岩、物质分层、三时代
- **设计尚未确定**：配置面/数据驱动范围（两份文档口径不同）

---

## 三、代码架构

### 3.1 分层与文件职责 [静态]

```
dev.voidcore
├─ VoidCore.java                 @Mod 主类：挂 6 个 DeferredRegister、注册 config、FMLCommonSetupEvent 里 setBlockEntity 绑定 ticker
├─ VoidCoreConfig.java           15 个 ModConfigSpec 键 + record Params（供 CoreMath 纯函数使用）
├─ registry/ (7)
│  ├─ ModBlocks                  void_core（普通 Block）、power_core（AEBaseEntityBlock）
│  ├─ ModItems                   + 2 个 BlockItem、面板（stacksTo 1）、兼容卡（stacksTo 1）
│  ├─ ModBlockEntities           BlockEntityType.Builder.of(PowerCoreBlockEntity::new, POWER_CORE)
│  ├─ ModMenus                   IMenuTypeExtension.create(PowerCoreMenu::new)
│  ├─ ModDataComponents          voidcore:core_link（persistent + networkSynchronized）
│  ├─ ModCreativeTabs            main 页 4 项
│  └─ ModCapabilities            仅注册 AECapabilities.IN_WORLD_GRID_NODE_HOST
├─ block/
│  ├─ VoidCoreBlock              惰性方块 + codec
│  └─ PowerCoreBlock             AEBaseEntityBlock；useItemOn=投料（面板走 super）、useWithoutItem=PASS
├─ blockentity/
│  └─ PowerCoreBlockEntity       AENetworkedBlockEntity：状态字段/tick/注入/NBT/卡槽/掉落
├─ event/GenesisHandler          左键三层压缩仪式
├─ item/
│  ├─ VoidCorePanelItem          useOn=绑定、use=开窗、tooltip
│  └─ VoidCompatCardItem         仅 tooltip
├─ menu/PowerCoreMenu            9 个 ContainerData + clickMenuButton + stillValid
├─ client/
│  ├─ ClientSetup                RegisterMenuScreensEvent → PowerCoreScreen
│  └─ PowerCoreScreen            纯 fill/drawString 绘制 + 3 个 Button
└─ logic/
   ├─ CoreMath                   九步纯函数（State/Result record）
   ├─ Upgrade / UpgradeCost      升级节点与成本 record
   ├─ UpgradeTree                静态节点表 + 占位成本 + applyEffects + isLocked
   ├─ CoreLink                   数据组件值 record（Codec + StreamCodec）
   └─ Payments                   双通道支付
```

### 3.2 各子系统说明

**方块与方块实体**
- `void_core`：普通 `Block`，硬度 50 / 抗爆 1200（照黑曜石），无 BE、无 tick、无交互。
- `power_core`：`AEBaseEntityBlock<PowerCoreBlockEntity>`。**不覆写 `newBlockEntity`**，依赖 `Fallback...setBlockEntity(...)` 在 `FMLCommonSetupEvent`（`VoidCore.java:64-70`）注入 BE 类型与服务端 ticker；不注入会 NPE。blockstate 无朝向变体（AE 基类 `OrientationStrategies.none()`）。

**核心吞吐量系统（当前实现 = 输入驱动）**
- 状态：`contact`（0..1）、`emaRate`（投料速度 EMA）、`pendingUnits`（缓冲，上限 config）、`wasteAccum`（统计）。
- 每 tick（`PowerCoreBlockEntity.tickServer` → `CoreMath.tick`）：
  1. `bandwidth = bandwidthBase + bandwidthPerLevel × bandwidthLevel`
  2. `consumed = min(pending, bandwidth)`；`pending -= consumed`
  3. `emaRate = ema×(1−k) + consumed×k`，`k = 1/emaWindowTicks`
  4. `speedRatio = clamp01(emaRate / max(bandwidth, EPS))`
  5. `gain = contactGainPerUnit × consumed × speedRatio`
  6. `decay = contactDecayPerTick × (1 − speedRatio)`
  7. `contact = clamp01(contact + gain − decay)`
  8. `maxAe = maxAePerTick × (1 + outputBonusPerLevel × outputLevel)`
  9. `aePerTick = baseAe + (maxAe − baseAe) × contact^exp`
- **关键架构事实**：`consumed` 的**来源**是玩家右键投料（`feed()` 把物品记进 `pendingUnits`）。即**吞吐上限限制的是「消化速度」，而「供给」完全由玩家手速/AE 抽取决定** → 这属于 `规划.txt` 明确否定的「输入驱动」。

**升级系统**
- `Upgrade(id, maxLevel, List<UpgradeCost>)`；`UpgradeCost(List<ItemStack>)`（只比 item+count）。
- 5 个节点：`bandwidth`/`contact`/`output`（各 maxLevel 3，生效）、`idle`/`module`（maxLevel 2/1，`isLocked` 恒 true）。
- 成本：**占位**——每级 `minecraft:flint ×1`（用户明确要求 M1 用占位）。
- 效果折算分工（易错点）：`contact` 等级只在 `UpgradeTree.applyEffects` 折一次（×1.5^lv）；`bandwidth`/`output` 等级只在 `CoreMath` 第 1/8 步出现，**不得重复折**。
- 升级入口：GUI Button → `handleInventoryButtonClick` → `PowerCoreMenu.clickMenuButton` → `PowerCoreBlockEntity.tryUpgrade` → `Payments.pay`。

**模块系统**
- 不存在。只有 `UpgradeTree.MODULE` 一个 locked 占位节点，无槽位、无结构方块、无多方块判定。

**AE2 网络集成**
- BE 继承 `AENetworkedBlockEntity`（免费得到节点生命周期、`getMainNode()`）。
- 能力：`ModCapabilities` 为 `POWER_CORE` 类型注册 `AECapabilities.IN_WORLD_GRID_NODE_HOST`（AE2 只给自己的 BE 注册，故必须自注册；重复注册会崩）。
- 输出：`grid.getEnergyService().injectPower(ae, Actionable.MODULATE)`，返回余量计入 `wasteAccum`。**不缓存 AE、不实现 `IPassiveEnergyGenerator`、不注册 `ME_STORAGE`**。
- 取物：`grid.getStorageService().getInventory().extract(AEItemKey, n, mode, IActionSource.ofPlayer(p))`。
- 节点参数：`getMainNode().setIdlePowerUsage(0)` + `setFlags()`（不耗电、不占频道）。

**FE 能量输出**
- **未实现**。仅有：`feStored` 字段（只存档不计算）、`hasCompatCard()` 判定、`onCardChanged()` 调 `invalidateCapabilities()`、`addAdditionalDrops` 掉卡。
- 缺：`Capabilities.EnergyStorage.BLOCK` 注册、`IEnergyStorage` 实现、卡槽 UI/交互、AE→FE 换算、缓冲上限逻辑。

**GUI**
- 服务端 `openMenu(SimpleMenuProvider, buf -> buf.writeBlockPos(pos))`；客户端 `IMenuTypeExtension` 工厂读回 pos。
- `ContainerData` 9 槽：`[contactPermille, emaRateMilli, aePerTickX100, mode, level0..level4]`。
- 无 Slot（`quickMoveStack` 返回 EMPTY）。按钮走 vanilla 按钮包，无自定义网络包。
- `stillValid`：用 BE 自身维度查方块；跨维度直接放行；同维度比 `link.maxDistance`。

**配置与数据加载**
- 只有 `ModConfigSpec`（`voidcore-common.toml`，15 键，`run/config/` 已生成 [实测]）。
- **无数据驱动**：升级节点、成本、文本、材料全部写死在 Java 与 lang 里。

**存档与网络同步**
- NBT 键：`contact` / `ema` / `pending` / `waste` / `upg`(IntArray) / `card` / `fe`。
- 覆写 `saveAdditional` + `loadTag`（**`loadAdditional` 是 AE 基类 final，不可覆写**）。读档有 NaN/负值夹取。
- 同步：`ContainerData` 单向服务端→客户端；`setChanged()` 仅在显著变化或每 20 tick；卡槽变化额外 `markForUpdate()` + `invalidateCapabilities()`。
- **无自定义网络包**、无 `getUpdateTag`/`getUpdatePacket` 覆写（方块外观不需要状态同步）。

### 3.3 模块依赖关系 [静态]

```
VoidCore（主类）
  ├─→ registry/* ──→ block/* ──→ blockentity/*
  │                            └→ blockentity/* ──→ logic/CoreMath ──→ VoidCoreConfig.Params
  │                                            └──→ logic/UpgradeTree ──→ logic/Upgrade, UpgradeCost
  │                                            └──→ logic/Payments ──→ AE2 MEStorage
  ├─→ menu/PowerCoreMenu ──→ blockentity/* , logic/UpgradeTree
  ├─→ client/PowerCoreScreen ──→ menu/PowerCoreMenu , logic/UpgradeTree（仅客户端）
  └─→ event/GenesisHandler ──→ registry/ModItems（产出物）
logic/CoreMath ← VoidCoreConfig.Params（纯函数，无 BE 依赖）★ 唯一可单测层
item/VoidCorePanelItem ──→ logic/CoreLink , menu/PowerCoreMenu , blockentity/*
```

依赖特征：`logic` 层除 `Payments`（依赖 AE2 MEStorage）外均无 AE2 依赖；`CoreMath` 完全纯净（`VoidCoreConfig.Params` 入参）。**这是当前架构最好的部分**。

---

## 四、构建与测试

### 4.1 编译 [实测]

命令与结果：

```
mc_gradle(projectDir="...\void-core", task="build")
→ Starting a Gradle Daemon ...
→ :createMinecraftArtifacts UP-TO-DATE
→ :compileJava UP-TO-DATE
→ :processResources UP-TO-DATE
→ :jar / :assemble / :build
→ BUILD SUCCESSFUL in 14s
→ 4 actionable tasks: 1 executed, 3 up-to-date
```

产物：`build/libs/voidcore-0.1.0.jar`，72,820 B，2026-11-26 21:36。

**结论：当前可成功编译，0 error。** 唯一编译期噪声是 `ClientSetup` 的 `EventBusSubscriber.Bus.MOD` 弃用警告（不影响运行）。

### 4.2 启动 [实测/日志]

**开发服务端**（`mc_gradle runServer`）：

```
Mod List:
  Applied Energistics 2 19.2.20 (ae2)
  GuideME 21.1.1 (guideme)
  Minecraft 1.21.1 (minecraft)
  NeoForge 21.1.249 (neoforge)
  Void Core 0.1.0 (voidcore)
[modloading-worker-0/INFO] [de.vo.VoidCore/]: Void Core loaded (modId=voidcore)
[main/INFO] [minecraft/RecipeManager]: Loaded 1784 recipes
[Server thread/INFO] [minecraft/DedicatedServer]: Done (5.329s)! For help, type "help"
```

**结论：可启动，本模组加载正常，配方 1784 条（含本模组 3 条）加载成功。**

**开发客户端**（`mc_gradle runClient`，归档日志 `2026-11-25-2.log.gz`）：到主菜单，资源包 `vanilla, mod_resources, mod/voidcore, mod/guideme, mod/neoforge, mod/ae2` 全部加载，`ERROR/Exception 行数: 0`。

**唯一日志 ERROR**：`2026-11-25-4.log.gz` 里首次 `runServer` 的 `Failed to load properties from file: server.properties`——首次启动生成配置的正常现象，非本模组问题。

### 4.3 自动化测试 [实测]

- 无 `src/test` 目录。
- `gradle test` → `compileTestJava NO-SOURCE` / `test NO-SOURCE`。
- **结论：零自动化测试。** `CoreMath` 是全仓最适合单测的纯函数，目前无任何覆盖。

### 4.4 已完成的游戏内测试 [实测/存档]

存档 `run/saves/新的世界`（2026-11-25 18:51 最后写入）的玩家统计：

```json
"minecraft:used": {
  "minecraft:bedrock": 9,
  "voidcore:void_core": 2,
  "voidcore:power_core": 1,
  "voidcore:void_core_panel": 2,
  "minecraft:obsidian": 8
},
"minecraft:picked_up": {
  "minecraft:diamond": 2, "minecraft:copper_ingot": 3, "minecraft:iron_ingot": 1,
  "ae2:fluix_crystal": 2, "minecraft:flint": 1, "ae2:charged_certus_quartz_crystal": 1
},
"minecraft:custom": { "minecraft:play_time": 5858, "minecraft:drop": 16, ... }
```

**可确认的事实**：
1. 玩家**真的摆过基岩（9 次）与黑曜石（8 次）**、**丢过六种仪式材料**（pick_up/drop 记录）→ 尝试过仪式。
2. 玩家**获得并使用过虚空核心（2 次）** → 仪式至少成功过一次（或创造取得）。
3. 玩家**放置过发电核心（1 次）**、**使用过升级面板（2 次）** → 方块与 GUI 路径被真人走过。
4. 游戏时长 5,858 tick ≈ **4.9 分钟**。

**不可确认（必须标记待确认）**：
- **没有任何 AE2 物品的使用记录**（无 ME 线缆、无终端、无能量元件）→ **AE 接网与能量直出从未实机验证**。
- 无日志采样（`debug.log` 里 `logEnergyPerSecond` 相关日志 0 条）→ **联系度/带宽/发电量数值曲线无实机证据**。
- 无法从存档判定仪式触发时是「新三层左键」还是「旧右键几何」→ 仪式几何需人工复验。

### 4.5 当前已知错误与技术风险（详见 docs/plan/RISKS.md）

- 无编译错误、无运行崩溃。
- 1 处功能性缺陷（FE 卡装上即断电）、1 处需求未落地（原理文本不显示）、1 处设计冲突（见 docs/plan/RISKS.md R1/R2）。

---

## 五、多 Agent 工作情况

### 5.1 当前活跃 Agent [实测 `list_agents`]

| Agent | 状态 | 职责 |
| --- | --- | --- |
| `lead`（root） | running | 编排、审计、文档、构建验证 |
| `plan-voidcore` | **inactive** | A 环：方案设计，产出 `docs/archive/PLAN.md` |
| `skeleton-voidcore` | **inactive** | B 环：`mc_scaffold` 骨架 + 注册 + 资源 |
| `content-voidcore-1` | **inactive** | C1 环：S2 仪式 / S3 接网+能量 / S4 投料+公式 |
| `content-voidcore-2` | **inactive** | C2 环：S5 支付+升级 / S6 面板+GUI |
| `verify-voidcore` | **inactive** | D 环：静态验收 V1–V10 + UNVERIFIED 核查 |

**结论：无 Agent 正在执行任务；全部已结束。**

### 5.2 已完成但尚未合并的工作

- **全部工作已在同一工作目录落地**，不存在独立分支等待合并——因为 `void-core` **不是 git 仓库**（`void-core/.git` 不存在 [实测]），所以「合并」这一动作在本项目里不存在。
- 参考库 `Flux-Networks`、`AE2-Lightning-Tech-Reborn` 各自是 git 仓库，工作区均干净（变更条目数 0），未被本项目的改动污染。

### 5.3 文件冲突 / 重复开发 / 职责重叠

- **无文件冲突**：五轮 Agent 严格串行（A→B→C1→C2→D），每轮交接时构建保持绿色。
- **无重复开发**：各环职责边界清晰（方案 / 骨架 / 两个内容切片 / 验收）。
- **职责重叠（轻微、已存在）**：`lead` 与 D 环都做过构建与修复；`lead` 与 C 环都改过 `GenesisHandler`（C1 写初版，lead 按用户指示整体重写为 Flux 式）。属编排层正常介入，未造成冲突。

### 5.4 交接产物

| 产物 | 作者 | 内容 |
| --- | --- | --- |
| `docs/archive/PLAN.md`（1,022 行） | A 环 | 设计权威文档：机制、注册表、AE2 签名、切片、风险 |
| `docs/archive/NOTES.md` | lead | 构建环境、代码地图、不变式、M2 清单、验证记录 |
| `README.md` | B 环 | 构建/运行/目录说明 |
| `参考资料与实现要点/`（8 篇） | 外部 AI（project-compass）+ 后续研究 | 技术实现：Flux 通量粉尘、ae2lt 架构、OmniSequence、AE2 官方源码、Mekanism FE、Applied Flux、TrashCans、索引 |
| `美术与表现设计/`（12 篇 + 3 图） | 本轮（2026-11-28） | 美术与反馈：AE 像素规范、Blockbench、缓动参数、粒子、音效、镜头、拟人化、验收清单；索引为 `00-美术索引.md` |

---

## 六、风险与问题

完整清单见 **docs/plan/RISKS.md**（10 项，按严重度排序）。此处只列前三条：

1. **【P0】两份设计文档冲突**：`规划.txt`（较新）要求「AE 不是门槛、无 ME 网络也能运行」「吞吐驱动、核心主动取」，`docs/archive/PLAN.md` + 现有代码是「AE2 硬依赖」「输入驱动」。**不裁决无法继续开发。**
2. **【P0】项目身份不一致**：用户称「AE虚空科技」，代码/元数据是 `voidcore` / `Void Core` / `dev.voidcore`。发布前必须统一，否则改名成本随时间指数上升。
3. **【P1】核心系统零实机验证**：AE 接网、能量直出、数值曲线、双通道支付全部只有静态代码，没有任何运行证据。

---

## 七、待确认事项（需项目负责人裁决）

| # | 待确认 | 影响 |
| --- | --- | --- |
| Q1 | 以 `规划.txt` 还是 `docs/archive/PLAN.md` 为设计权威？ | 决定架构方向（硬依赖 vs 软依赖、输入驱动 vs 吞吐驱动） |
| Q2 | 项目正式名：`AE虚空科技` 还是 `Void Core`？mod_id 是否改？ | 决定是否现在就改名（越晚越贵） |
| Q3 | 目标里程碑是「阶段2 最小可玩原型」还是「阶段3 框架化」？ | 决定下一步是补玩法还是补配置面 |
| Q4 | FE 兼容卡的定位：「M1 必须有」还是「P1 后置」？ | 当前装上即断电，若 1.0 必带则需重排优先级 |
| Q5 | 原理文本是否为 M1 必须？ | 原构想明确要求，当前 UI 未呈现 |
| Q6 | 是否需要给 `void-core` 建 git 仓库？ | 当前无版本控制，任何误改不可回滚 |

---

## 八、审计方法与证据索引

| 证据 | 位置 |
| --- | --- |
| 构建结果 | 本次 `mc_gradle build` → BUILD SUCCESSFUL in 14s |
| 服务端启动 | `run/logs/2026-11-25-4.log.gz`（11-26 21:37 同内容）、本次 `runServer` 输出 |
| 客户端启动 | `run/logs/2026-11-25-2.log.gz`、`2026-11-25-3.log.gz`、`debug-1/-2.log.gz` |
| 游戏内痕迹 | `run/saves/新的世界/stats/380df991-*.json` |
| 配置生成 | `run/config/voidcore-common.toml`（15 键，默认值正确） |
| git 状态 | `void-core/.git` 不存在；两个参考库 `git status --porcelain` 均为空 |
| 代码 | 24 个 Java 文件全文或按需读取 |
| 设计文档 | `规划.txt`（850 行）、`docs/archive/PLAN.md`（1,022 行）全文读取 |
