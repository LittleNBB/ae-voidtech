# Void Core / 虚空核心 —— 实施方案（PLAN）

> **时效：E 已废止（产品规则部分）／D 历史（AE2 实测部分）** · v1.0 2026-11-25 · 复核 2026-12-06
>
> 🔴 **产品规则已作废**：产品权威是 `规划.txt`；技术实施现见 `docs/design/POWER_CALCULATION_MODEL.md`。
> **保留理由**：其中的 **AE2 集成实测**（API 行为、注册细节）仍属真实取证，未被推翻，仍可查阅。
> ⚠ 文中的「仪式」是**错误命名**，实指虚空核心的合成方式（见 `ROADMAP.md` §4.4）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 文档版本：v1.0（2026-11-25）
- 项目目录：`X:\AI\AI对话\我的世界模组开发\void-core`
- 目标平台：**Minecraft 1.21.1 + NeoForge 21.1.249**，硬依赖 **AE2 19.2.20**
- 本文档的读者：B 环（骨架）、C 环（内容）、D 环（构建与验证）。**只凭本文档即可实施，不需要重新调研。**
- 核实基准：AE2 源码分支 `neoforge/v19.2.20`（与 Maven `appliedenergistics2-19.2.20-sources.jar` 同源），核实日期 2026-11-25。凡标 **[实测]** 者均已读到源码原文；标 **[UNVERIFIED]** 者必须由 D 环在构建/运行期验证（见第 10 章）。

---

## 1. 模组定位与玩法闭环

### 1.1 一句话定位

Void Core 是一个 **AE2 生态的“虚空发电”附属模组**：玩家用一次“基岩上的挤压仪式”造出与虚空建立联系的「虚空核心」，再把它装配成「发电核心」接入 ME 网络；核心通过**玩家投料的速度**（而非总量）扩大与虚空的联系度，联系度线性决定 AE 能量输出；升级面板可随身打开、直接调用 ME 网络库存支付升级，越升级越能“喂得更快、发电更多”，直至完全接触虚空，出现白洞并解锁破坏基岩。

### 1.2 核心体验三层

| 层 | 玩家在做什么 | 情绪目标 |
| --- | --- | --- |
| 仪式层 | 基岩—6 种材料—黑曜石三层压缩，左键黑曜石 | “我触发了某种禁忌机关” |
| 经营层 | 把材料变成“投料速度”，用升级提高吞吐与联系深度 | “我在养一个会饿的发电机” |
| 揭示层 | 每点一级读一段“为什么这样能发电”的原理文本，后期看到白洞 | “原来虚空的规则是这样” |

### 1.3 玩法闭环（循环图）

```
        ┌───────────────────────────────────────────────────────────────┐
        │                                                               │
   [基岩 + 黑曜石挤压仪式]                                              │
        │  6 材料 ×1（充能赛特斯石英/福鲁伊克斯水晶/铜/铁/燧石/钻石）    │
        ▼                                                               │
   ● 虚空核心（方块+物品，惰性）                                         │
        │  3×3 合成（通量粉尘式环绕）                                   │
        ▼                                                               │
   ● 发电核心（BlockEntity，接 ME 网格）── 升级面板（可合成，随身 GUI）  │
        │                                        ▲                      │
        │  玩家/AE 网络持续投料（物质）           │  面板调用 ME 库存支付 │
        ▼                                        │                      │
   投料速度 EMA ──► 联系度 contact ∈ [0,1] ──────┤                      │
        │                     │                  │                      │
        │                     ▼                  │                      │
        │            AE 输出 = f(contact, 升级) ─┘                      │
        │                     │  （默认直出 ME 网络；装兼容卡 → FE）     │
        ▼                     ▼                                         │
   升级树升级（带宽/联系深度/输出/…）──► 投料更快 ────────────────────────┘
        │
        ▼  (M3) 结构方块 → 多方块；(M4) contact=1.0 → 白洞 + 破基岩
```

### 1.4 与“不允许使用专门发电设备”的关系

AE2 原版里发电要靠“振动室 + 可燃物”或“太阳能板”。本模组的意图是**绕开“燃烧—发电”链条**：发电不烧燃料，而是“把物质献祭给虚空换取联系”。因此：

- 发电核心本身**不接收**任何 AE 弹药/燃料；
- 投料不是“烧掉”，而是**被虚空吞掉**（材料消失，`void` 语义），玩家支付的实际上是“吞吐速度”；
- 输出端默认直接向 ME 网格注入 AE（`IEnergyService#injectPower`），不产生任何中间能量物品。

---

## 2. 版本与构建矩阵

### 2.1 钉选版本（不得擅自变更）

| 项 | 值 | 出处 / 说明 |
| --- | --- | --- |
| Minecraft | **1.21.1** | 用户已拍板 |
| Mod 加载器 | **NeoForge 21.1.249** | 已核实钉选（1.21.1 线） |
| Gradle 插件 | **`net.neoforged.moddev` 2.0.144** | 已核实钉选 [实测] |
| Gradle wrapper | **9.2.1** | 已核实钉选（`gradle/wrapper/gradle-wrapper.properties` 由 mc_scaffold 生成） |
| JDK | **21**（`java.toolchain.languageVersion = 21`，由 foojay 自动下载；本机 `JAVA_HOME` 为 17 也可） | 现代线：JDK 17 是 1.20.x，**1.21.x 必须 21** |
| AE2 编译依赖 | `compileOnly "org.appliedenergistics:appliedenergistics2:19.2.20"`（**无 classifier，完整 8.24 MB 包**） | [实测] Maven Central 2026-11-18 02:10 上传；API-only 的 `:api` 663 KB 不含我们需要的 `appeng.block.*` / `appeng.blockentity.*` / `appeng.me.helpers.*` |
| AE2 运行时 | `appliedenergistics2-19.2.20.jar` + `guideme-21.1.1.jar` 放进 `run/mods/` | AE2 硬依赖 GuideME（AE2 分支 gradle.properties `guideme_version=21.1.1`，坐标 `org.appliedenergistics:guideme:21.1.1`）[实测配置项，jar 存在性 UNVERIFIED] |
| 映射 | 官方 mojmap（moddev 默认，无需 Parchment） | AE2 自己用 Parchment 1.21/2024.07.07，我们不需要；若 C/D 想更好读签名可加，但不是必需 |
| 仓库 | `mavenCentral()` + `maven.neoforged.net/releases`（moddev 插件需后者） | [实测] AE2 README 明确 Maven Central 可用 |

### 2.2 `build.gradle` 关键内容（B 环按此校正 mc_scaffold 产物）

```groovy
plugins {
    id 'java-library'
    id 'net.neoforged.moddev' version '2.0.144'
}
version = '0.1.0'
group = 'dev.voidcore'
base { archivesName = 'voidcore' }

java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

repositories { mavenCentral() }

neoForge {
    version = '21.1.249'
    runs {
        client { client() }
        server { server() }
    }
    mods {
        voidcore { sourceSet sourceSets.main }
    }
}

dependencies {
    // AE2：完整 mod 产物，仅编译期（运行期由 run/mods 提供）
    compileOnly 'org.appliedenergistics:appliedenergistics2:19.2.20'
}

tasks.withType(JavaCompile).configureEach { options.encoding = 'UTF-8' }
```

`gradle.properties`（**必须纯 ASCII，不得写中文注释**，原因见 10.1）：

```properties
org.gradle.jvmargs=-Xmx3G -Dfile.encoding=UTF-8
org.gradle.parallel=true
```

### 2.3 硬依赖声明（“没有 AE2 就不启动”的实现方式）

`src/main/resources/META-INF/neoforge.mods.toml`：

```toml
modLoader = "javafml"
loaderVersion = "[1,)"
license = "MIT"
issueTrackerURL = "https://example.invalid/voidcore"

[[mods]]
modId = "voidcore"
version = "${file.jarVersion}"
displayName = "Void Core"
authors = "Void Core Team"
description = "基于 AE2 的虚空发电：以物质吞吐速度换取虚空联系度，直接为 ME 网络供能。"

[[dependencies.voidcore]]
modId = "neoforge"
type = "required"
versionRange = "[21.1.0,)"
ordering = "NONE"
side = "BOTH"

[[dependencies.voidcore]]
modId = "minecraft"
type = "required"
versionRange = "[1.21.1,1.22)"
ordering = "NONE"
side = "BOTH"

[[dependencies.voidcore]]
modId = "ae2"
type = "required"
versionRange = "[19.2.0,20.0.0)"
ordering = "NONE"
side = "BOTH"
```

> **1.21.1 元数据坑（必须遵守）**：`modLoader="javafml"` 与 `loaderVersion` 必须显式写，缺了客户端会拒载。
> `type = "required"`（1.21.x 写法，旧 Forge 是 `mandatory = true`）即为“无 AE2 不启动”的实现——FML 会在加载期直接报 missing dependency。
> `${file.jarVersion}` 由 NeoForge 在构建时替换成 manifest 里的 Implementation-Version；若 mc_scaffold 模板用了别的方式（如 `version = "0.1.0"` 硬写），**保留模板写法即可**，不要为了这一项引入 `processResources` 展开。
> **不要**在 toml 里声明 `guideme`：AE2 自己的 toml 已经声明它，重复声明只增加维护面。

### 2.4 许可证

| 组件 | 许可证 | 对本项目的含义 |
| --- | --- | --- |
| 本项目 | MIT（假设 A2） | `LICENSE` 文件 B 环可生成；`neoforge.mods.toml` 的 `license = "MIT"` |
| AE2 API（`appeng/api/**`） | **MIT**（如 `appeng/api/storage/MEStorage.java` 文件头：MIT License / Copyright (c) 2013 AlgorithmX2）[实测] | 可自由编译引用 |
| AE2 实现（`appeng/blockentity/**` 等） | **LGPL-3.0-or-later**（如 `VibrationChamberBlockEntity.java` 文件头）[实测] | 我们 **compileOnly 引用、不打包、不修改、不复制源码**，只做编译期符号引用，不构成衍生作品；发布物中**不得**内含 AE2 的类 |
| GuideME | LGPL-3.0（AE2 依赖） | 不打包，仅 `run/mods` 放 jar |

> 结论：**发布 jar 只含 `dev.voidcore` 包 + 资源**；`build.gradle` 里 AE2 必须是 `compileOnly`，绝不能写成 `implementation`/`jarJar`。

---

## 3. 里程碑

### 3.1 M1（本 PLAN 的 C 环交付范围 = slice 1–6）

**目标**：一个能进游戏、能走完“仪式 → 合成 → 接入 ME → 发电 → 面板升级（背包支付）”最小闭环的模组，数值可调，机制骨架完整。

**M1 文件清单（必须全部存在且编译通过）**：

```
src/main/java/dev/voidcore/VoidCore.java
src/main/java/dev/voidcore/VoidCoreConfig.java
src/main/java/dev/voidcore/registry/ModBlocks.java
src/main/java/dev/voidcore/registry/ModItems.java
src/main/java/dev/voidcore/registry/ModBlockEntities.java
src/main/java/dev/voidcore/registry/ModMenus.java
src/main/java/dev/voidcore/registry/ModDataComponents.java
src/main/java/dev/voidcore/registry/ModCreativeTabs.java
src/main/java/dev/voidcore/registry/ModCapabilities.java
src/main/java/dev/voidcore/block/VoidCoreBlock.java
src/main/java/dev/voidcore/block/PowerCoreBlock.java
src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java
src/main/java/dev/voidcore/item/VoidCorePanelItem.java
src/main/java/dev/voidcore/item/VoidCompatCardItem.java
src/main/java/dev/voidcore/menu/PowerCoreMenu.java
src/main/java/dev/voidcore/client/ClientSetup.java
src/main/java/dev/voidcore/client/PowerCoreScreen.java
src/main/java/dev/voidcore/logic/CoreMath.java
src/main/java/dev/voidcore/logic/Upgrade.java
src/main/java/dev/voidcore/logic/UpgradeTree.java
src/main/java/dev/voidcore/logic/CoreLink.java
src/main/java/dev/voidcore/logic/Payments.java
src/main/java/dev/voidcore/event/GenesisHandler.java
src/main/resources/META-INF/neoforge.mods.toml
src/main/resources/pack.mcmeta
src/main/resources/assets/voidcore/lang/zh_cn.json
src/main/resources/assets/voidcore/lang/en_us.json
src/main/resources/assets/voidcore/blockstates/{void_core,power_core}.json
src/main/resources/assets/voidcore/models/block/{void_core,power_core}.json
src/main/resources/assets/voidcore/models/item/{void_core,power_core,void_core_panel,void_compat_card}.json
src/main/resources/data/voidcore/recipe/{power_core,void_core_panel,void_compat_card}.json
src/main/resources/data/voidcore/loot_table/blocks/{void_core,power_core}.json
src/main/resources/data/minecraft/tags/block/mineable/pickaxe.json
```

**M1 验收标准（D 环逐条执行）**：

| # | 验收项 | 通过判据 |
| --- | --- | --- |
| V1 | 编译 | `gradlew.bat build` 退出码 0，产出 `build/libs/voidcore-0.1.0.jar`，**无 `error:`**（warning 允许，但不得有 "uses unchecked or unsafe" 以外的可疑警告） |
| V2 | 启动 | `gradlew.bat runClient` 进入主菜单不崩溃；`run/logs/latest.log` 没有 `Missing or unsupported mandatory dependencies` / `mixin` 崩溃 |
| V3 | 注册可见 | 创造模式物品栏出现 4 个条目：虚空核心、发电核心、虚空核心升级面板、虚空兼容卡 |
| V4 | 放置/破坏 | 两个方块可放置；破坏后掉落自身（loot table 生效）；无“掉虚空”或“NPE 在 hasAnalogOutputSignal” |
| V5 | 合成 | 面板与兼容卡可在工作台按 §5.4 配方合成；发电核心可在工作台由虚空核心合成 |
| V6 | 仪式 | 基岩在 `pos.below(2)`、中间格丢 6 种材料、`pos` 放黑曜石，左键黑曜石 → 六个物品各消 1、在位置弹出`虚空核心`掉落物、提示成功；条件不全时只提示不消耗、不取消挖掘（§5.1） |
| V7 | 接网 | 发电核心紧贴 ME 线缆（或 ME 线缆接到它任意面）→ 线缆连上（视觉），且 ME 网络里的能量存储（能量元件/能量接受器）开始增长 |
| V8 | 发电 | 面板绑定后投料，GUI 中的联系度从 0% 上升，输出 AE/t 随之上升；停止投料后缓慢回落；退出重进世界后联系度与升级等级保留（NBT roundtrip） |
| V9 | 面板 | 右键核心可绑定（物品 tooltip 显示坐标）；`use` 打开 GUI；用背包材料点升级 → 等级 +1、材料被扣、联系度上限/带宽按 §5.5 变化 |
| V10 | 保存 | 崩服/重启后不会因 BE 数据缺失而报错；`run/config/voidcore-common.toml` 生成且含 §5.3 全部键 |

> M1 **不要求**：AE 自动支付（slice 7）、FE 兼容卡实机行为（slice 8）、多方块/白洞/破基岩（M3/M4）。但这三者的**接口与数据字段在 M1 就要预留**（见 §5.6 / §5.7 / §5.8），以便 M2 只加代码不改契约。

### 3.2 后续里程碑（只列目标，不展开）

| 里程碑 | 目标 |
| --- | --- |
| **M2** | 完整数值手感：投料速度模型调优、升级树全部节点、AE 自动支付、FE 兼容卡可用（含能力缓存失效）、GUI 美术占位升级 |
| **M3** | 多方块模块化：升级树解锁“结构方块”节点后，核心周围按规则摆放的结构方块提供加成/容量；多方块整体作为单一网格节点 |
| **M4** | 终局：contact 达 1.0 且解锁终局天赋后，多方块中心变为“玻璃碎裂边缘的蒙蒙白洞”，解锁 `破坏基岩`（玩家手持核心产物/工具右键基岩，消耗联系度） |

---

## 4. 内容注册清单

### 4.1 注册表总表

命名空间 **`voidcore`**；包名 **`dev.voidcore`**；显示名 **Void Core**（中文 **虚空核心**）。假设 A1。

| # | 注册类型 | 命名空间 id | Java 类 | 职责 | lang key（zh_cn / en_us） | 模型/纹理占位 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `Block` | `voidcore:void_core` | `block/VoidCoreBlock` | 惰性方块：仪式产物、合成材料；无 BlockEntity | `block.voidcore.void_core` = 虚空核心 / Void Core | `minecraft:block/cube_all`，`all = minecraft:block/obsidian` |
| 2 | `BlockItem` | `voidcore:void_core` | （由 `ModItems` 注册） | 虚空核心的可放置/可合成形态 | 同上 | `{"parent":"voidcore:block/void_core"}` |
| 3 | `Block` | `voidcore:power_core` | `block/PowerCoreBlock` | 发电核心方块（`AEBaseEntityBlock`），承载 BlockEntity 与交互 | `block.voidcore.power_core` = 发电核心 / Power Core | `minecraft:block/cube_all`，`all = minecraft:block/crying_obsidian` |
| 4 | `BlockItem` | `voidcore:power_core` | — | 发电核心物品形态 | 同上 | `{"parent":"voidcore:block/power_core"}` |
| 5 | `BlockEntityType` | `voidcore:power_core` | `blockentity/PowerCoreBlockEntity` | 网格节点、投料、联系度、能量输出、卡槽 | — | — |
| 6 | `Item` | `voidcore:void_core_panel` | `item/VoidCorePanelItem` | 可合成、随身打开 GUI、存 `CoreLink` 组件 | `item.voidcore.void_core_panel` = 虚空核心升级面板 / Void Core Upgrade Terminal | `minecraft:item/generated`，`layer0 = minecraft:item/ender_eye` |
| 7 | `Item` | `voidcore:void_compat_card` | `item/VoidCompatCardItem` | 兼容卡：装入核心后输出改 FE | `item.voidcore.void_compat_card` = 虚空兼容卡 / Void FE Compatibility Card | `minecraft:item/generated`，`layer0 = minecraft:item/paper` |
| 8 | `MenuType` | `voidcore:power_core` | `menu/PowerCoreMenu` | 面板 GUI 容器（无实际槽位，只有 `ContainerData`） | — | — |
| 9 | `DataComponentType` | `voidcore:core_link` | `logic/CoreLink` | 面板 ↔ 核心 绑定数据（维度 + 坐标） | — | — |
| 10 | `CreativeModeTab` | `voidcore:main` | `registry/ModCreativeTabs` | 创造标签页 | `itemGroup.voidcore` = 虚空核心 / Void Core | 图标 = `power_core` 物品 |
| 11 | 配方（有序） | `voidcore:power_core` | `data/voidcore/recipe/power_core.json` | 虚空核心 + 六种仪式材料 → 发电核心（§5.4 R1） | — | — |
| 12 | 配方（有序） | `voidcore:void_core_panel` | `data/voidcore/recipe/void_core_panel.json` | 福鲁伊克斯 ×4 + 充能赛特斯 ×4 + 计算处理器 → 升级面板（§5.4 R2） | — | — |
| 13 | 配方（有序） | `voidcore:void_compat_card` | `data/voidcore/recipe/void_compat_card.json` | 铁 ×4 + 铜 ×4 + AE 能量卡 → 兼容卡（§5.4 R3） | — | — |
| 14 | 战利品表 | `voidcore:blocks/{void_core,power_core}` | JSON | 掉自身 | — | — |
| 15 | 方块标签 | `minecraft:mineable/pickaxe` 追加两项 | JSON | 镐子可挖 | — | — |
| 16 | 物品标签 | `voidcore:rich_fuel`（空集，可选） | JSON | 高能量投料白名单（§5.2） | — | — |

### 4.2 纹理/模型占位策略（**零二进制文件**）

**选定方案：模型 JSON 直接引用原版贴图，不生成任何 `.png`。** 理由：

1. 纹理是二进制，C 环通过文本写入无法生成合法 PNG（易产生损坏文件，D 环难以诊断）；
2. 原版贴图路径在 1.21.1 稳定（`minecraft:block/obsidian` 等），模型解析器只把 `textures` 当资源路径，跨 block/item 命名空间引用完全合法；
3. 后续换美术只需改 1 行 JSON，不动代码。

具体写法（B/C 照抄）：

`assets/voidcore/blockstates/void_core.json`
```json
{ "variants": { "": { "model": "voidcore:block/void_core" } } }
```
`assets/voidcore/models/block/void_core.json`
```json
{ "parent": "minecraft:block/cube_all", "textures": { "all": "minecraft:block/obsidian" } }
```
`assets/voidcore/models/block/power_core.json`
```json
{ "parent": "minecraft:block/cube_all", "textures": { "all": "minecraft:block/crying_obsidian" } }
```
`assets/voidcore/models/item/void_core_panel.json`
```json
{ "parent": "minecraft:item/generated", "textures": { "layer0": "minecraft:item/ender_eye" } }
```
`assets/voidcore/models/item/void_compat_card.json`
```json
{ "parent": "minecraft:item/generated", "textures": { "layer0": "minecraft:item/paper" } }
```
两个 BlockItem 的模型：`{ "parent": "voidcore:block/void_core" }` / `{ "parent": "voidcore:block/power_core" }`。

### 4.3 其它资源文件注意点（1.21.1 目录为单数）

- `pack.mcmeta`：`{"pack": {"description": "Void Core", "pack_format": 34, "supported_formats": [34, 34]}}`（1.21.1 资源包格式 34；`supported_formats` 可省；mc_scaffold 模板若已给，保留模板值）
- 数据包目录：`data/voidcore/recipe/`（**单数**，不是 `recipes/`）、`data/voidcore/loot_table/`、`data/voidcore/tags/item/`、`data/minecraft/tags/block/`
- 方块标签 `data/minecraft/tags/block/mineable/pickaxe.json`：`{"values": ["voidcore:void_core", "voidcore:power_core"]}`（若模板已存在该文件，**合并** values，不要覆盖原版内容——本项目不写原版标签，只写自己的）
- 战利品表示例（两个方块同构，改 id 即可）：
```json
{ "type": "minecraft:block",
  "pools": [{ "rolls": 1,
    "entries": [{ "type": "minecraft:item", "name": "voidcore:void_core" }],
    "conditions": [{ "condition": "minecraft:survives_explosion" }] }] }
```

---

## 5. 玩法机制规格

### 5.1 「虚空核心」诞生交互（仪式）——可实现规则

原设计原话：“丢在基岩上、右键上方黑曜石挤压”。**2026-11-26 按用户指示“以通量网络为准”**改成 Flux Networks 的「通量粉尘」三层压缩伪合成（参考实现：`参考模组/Flux-Networks/src/main/java/sonar/fluxnetworks/register/EventHandler.java` 的 `onPlayerInteract(LeftClickBlock)` L73–L121）；触发方式也从右键改为**左键**。

**结构（自下而上）**：

| 层 | 位置 | 要求 |
| --- | --- | --- |
| 基岩 | `pos.below(2)` | `minecraft:bedrock` |
| 材料层 | `pos.below()`（1×1×1 方块空间） | 6 种掉落物各 ≥1，`ItemEntity` 必须落在这一格内 |
| 黑曜石 | `pos`（被左键的方块） | `minecraft:obsidian` |

**判定顺序**（服务端，逐条失败即返回）：

1. 监听 `PlayerInteractEvent.LeftClickBlock`（`receiveCanceled = true`），只在 `ServerLevel` 处理；观察者不触发；
2. 左键方块必须是 obsidian（否则静默放行，让原版挖掘继续）；
3. `pos.below(2)` 必须是 bedrock（否则静默放行）；
4. `pos.below()` 一格内必须存在 6 种掉落物各 ≥1：`ae2:charged_certus_quartz_crystal`、`ae2:fluix_crystal`、`minecraft:copper_ingot`、`minecraft:iron_ingot`、`minecraft:flint`、`minecraft:diamond`；
5. 不要求手空/潜行；同玩家 5 tick 冷却防连点。

**成功判定与结算**：

| 情形 | 服务端行为 |
| --- | --- |
| 结构 + 材料全满足 | ① 先 `level.removeBlock(pos, false)` 移除黑曜石（返回 false 即中止，材料一个都不扣）；② 每种材料各消耗 **1 个**（只消耗“最早生成”的那个，`setItem(copy.shrink(1))` / 为 0 时 `discard()`）；③ 在黑曜石原位置生成 `voidcore:void_core` 掉落物，`setNoPickUpDelay()` + `setDeltaMovement(0, 0.2, 0)`（Flux 式“压碎后弹出产物”）；④ 播放 `SoundEvents.BEACON_ACTIVATE`（音量 0.6）+ `ParticleTypes.REVERSE_PORTAL` 20 个；⑤ 3 格内玩家收 `voidcore.msg.genesis.ok`；⑥ `event.setCanceled(true)` 取消原版挖掘 |
| 结构成立但材料不全 | 提示 `voidcore.msg.genesis.missing`，**不消耗、不取消**——玩家仍可正常挖掉黑曜石 |
| 结构不成立 | **静默放行**（避免玩家乱试时刷屏） |

**与 Flux Networks 的刻意差异**：

- 不设 512 上限、不设「概率变圆石」的失败率——那是给廉价红石设计的平衡；本仪式固定消耗 6 种贵重材料，成功应当确定；
- 产出固定为 1 个虚空核心（不是按材料数量 1:1）；
- 音效/粒子沿用本模组的虚空主题（`BEACON_ACTIVATE` + `REVERSE_PORTAL`），未照搬 `GENERIC_EXPLODE` + `LAVA`。

**失败保护**：

- 只在服务端执行任何修改；客户端不改状态。
- 结构不成立/方块不是 obsidian 时完全不取消事件，不干扰正常挖掘与放置。
- 先移除方块、后扣材料：`removeBlock` 返回 false（被保护插件拦截）则整单中止，不消耗材料。
- 材料扫描限定在 `pos.below()` 单格（`new AABB(pos.below())`），按 entity id 升序取最早，避免多格误吃与不确定顺序。
- 同玩家 5 tick 冷却；冷却表超过 512 人整体清空，防内存膨胀。

### 5.2 投料（物质 → 虚空）

**定义**：投料 = 把物品“喂”给核心，物品被虚空吞噬（**无掉落、无返还**），每单位物品提供 `fuelUnits` 单位“喂食量”。

| 概念 | 定义 | 默认 |
| --- | --- | --- |
| `fuelUnit` | 1 个物品 = 多少喂食单位 | 1.0 |
| 富矿加成 | 物品属于 `#voidcore:rich_fuel` 标签（配置文件里可加 id） | ×5（默认标签为空集，纯占位） |
| `pendingUnits` | 已投但尚未被“消化”的单位缓冲 | 上限 `feeding.pendingBufferUnits` = 256 |
| 消化速率 | 每 tick 最多消化多少单位 | `bandwidth`（见 5.3） |
| 投入途径 | ① **M1 主通道**：手持物品右键发电核心 → 立即投 1 个（最简单、最好验证）；② **M1**：面板 GUI 的“AE 自动投料”开关（每 tick 从 ME 网络抽 1 个物品，抽不到自动关，走 §6.3 同一套 `extract`）；③ **M2**：面板 GUI 内的“投料槽”（`ItemStackHandler` 第 2 槽，每 tick 自动消耗） | — |

**关键**：**不看输入量，看输入速度** —— 见 5.3 的 `speedRatio`：同样多的材料，一次性倒进去收益远低于持续推进。

### 5.3 输入速度 → 联系度 → 发电量（公式框架 + 常量表）

**状态变量**（全在服务端 BlockEntity 上，`double`/`int`）：

| 变量 | 类型 | 含义 |
| --- | --- | --- |
| `contact` | double ∈ [0,1] | 联系度，GUI 百分比条就是这个 |
| `emaRate` | double ≥0 | 投料速度的指数滑动平均（单位/tick） |
| `pendingUnits` | double ≥0 | 待消化喂食量 |
| `wasteAccum` | double | 因超带宽而丢弃的喂食量（仅统计，GUI 可选显示） |

**每 server tick 顺序执行**（`CoreMath.tick(...)` 纯函数 + BE 赋值，便于 D 环审阅与后续单元测试）：

```
1. bandwidth   = BANDWIDTH_BASE + BANDWIDTH_PER_LEVEL * lvl.bandwidth
2. consumed    = min(pendingUnits, bandwidth)            // 本 tick 真正消化
   pendingUnits -= consumed
3. k           = 1.0 / EMA_WINDOW_TICKS
   emaRate     = emaRate * (1 - k) + consumed * k
4. speedRatio  = clamp(emaRate / max(bandwidth, EPS), 0, 1)
5. gain        = CONTACT_GAIN_PER_UNIT * consumed * speedRatio
6. decay       = CONTACT_DECAY_PER_TICK * (1 - speedRatio)
7. contact     = clamp(contact + gain - decay, 0, 1)
8. maxAe       = MAX_AE_PER_TICK * (1 + OUTPUT_BONUS_PER_LEVEL * lvl.output)
9. aePerTick   = BASE_AE_PER_TICK + (maxAe - BASE_AE_PER_TICK) * pow(contact, CONTACT_CURVE_EXP)
10. 输出：见 §5.6 / §5.7
```

**设计说明（写进代码注释，也写进用户可见的原理文本）**：

- `consumed` 受 `bandwidth` 限制 → “喂得再猛也超不过吞吐上限”，所以升级带宽是核心追求；
- `gain` 与 `speedRatio` 相乘 → **低速投料几乎不涨联系**，必须“稳定高速”，这就是“不看输入量看输入速度”的数学表达；
- `decay` 与 `(1 - speedRatio)` 相乘 → 速度维持住就几乎不衰减（后期可专门加“静默维持”升级）；
- `pow(contact, exp)` 让低联系度时收益很低（前期“感觉没反应”），后期陡增，符合“逐步建立联系”的叙事。

**常量表（全部进 config，默认值标「待调」，C 环不得硬编码）**：

| config key（`voidcore-common.toml`） | 默认 | 范围 | 说明 / 待调点 |
| --- | --- | --- | --- |
| `generation.baseAePerTick` | `1.0` | 0–10000 | contact=0 时的兜底输出（待调：也可以设 0） |
| `generation.maxAePerTick` | `256.0` | 0–100000 | contact=1 时的基准输出（待调） |
| `generation.contactCurveExp` | `2.0` | 1.0–6.0 | 曲线陡度（待调） |
| `generation.outputBonusPerLevel` | `0.5` | 0–10 | 输出升级每级乘 +50% |
| `feeding.bandwidthBase` | `0.05` | 0.001–100 | 初始 0.05 单位/tick = 1 个/秒 |
| `feeding.bandwidthPerLevel` | `0.05` | 0–100 | 每级带宽 +1 个/秒 |
| `feeding.contactGainPerUnit` | `0.0025` | 0–1 | 满速下每单位涨 0.25% → 约 400 单位满速到 100% |
| `feeding.contactDecayPerTick` | `0.0002` | 0–1 | 停料时每秒衰减 0.4% |
| `feeding.emaWindowTicks` | `100` | 5–1200 | 速度平均窗口（5 秒） |
| `feeding.pendingBufferUnits` | `256` | 0–10000 | 缓冲上限，超出的投料直接丢弃并计入 `wasteAccum` |
| `economy.fePerAe` | `2.0` | 0.01–100 | FE 折算比（AE2 能量接受器惯例 ≈2 FE/AE，[UNVERIFIED] 仅作默认值） |
| `economy.feBufferCapacity` | `100000` | 0–2147483647 | 兼容卡模式下的内部 FE 缓冲 |
| `link.maxDistance` | `32.0` | 0–512 | 面板到核心的最大距离，0 = 不限 |
| `link.crossDimension` | `true` | — | 是否允许跨维度绑定 |
| `debug.logEnergyPerSecond` | `false` | — | 每 20 tick 打一行日志，D 环验证时开 |

> 所有 config 用 `ModConfig.Type.COMMON` + `ModConfigSpec`，在 `VoidCore` 构造函数里 `modContainer.registerConfig(ModConfig.Type.COMMON, VoidCoreConfig.SPEC)`。C 环读值必须走 `VoidCoreConfig.X.get()`，**禁止在 `CoreMath` 里写死数字**；`CoreMath` 接受一个 `Params` record 入参，便于用 `/reload` 之后的新值。

### 5.4 合成配方

**R1 发电核心（`voidcore:power_core`）**——参考通量网络“通量粉尘”的环绕结构（虚空核心居中，仪式用过的六种材料环绕；共 9 格、材料与仪式同源）：

```
[铁锭 I]  [福鲁伊克斯 F]  [铁锭 I]
[福鲁伊克斯 F]  [虚空核心 V]  [福鲁伊克斯 F]
[燧石 S]  [钻石 D]       [铜锭 C]
```
= 有序配方，pattern `["IFI", "FVF", "SDC"]`：
```json
{
  "type": "minecraft:crafting_shaped",
  "category": "misc",
  "pattern": ["IFI", "FVF", "SDC"],
  "key": {
    "I": { "item": "minecraft:iron_ingot" },
    "F": { "item": "ae2:fluix_crystal" },
    "V": { "item": "voidcore:void_core" },
    "C": { "item": "minecraft:copper_ingot" },
    "S": { "item": "minecraft:flint" },
    "D": { "item": "minecraft:diamond" }
  },
  "result": { "id": "voidcore:power_core", "count": 1 }
}
```
（`1.21.1` 配方 result 用 `{"id": ..., "count": ...}`；若模板/报错提示需要 `"item"`，以编译/加载日志为准——**这是 1.21 的数据格式坑，D 环若报 “Failed to parse recipe” 先查这里**。）

**R2 升级面板（`voidcore:void_core_panel`）**：
```json
{
  "type": "minecraft:crafting_shaped",
  "category": "misc",
  "pattern": ["FCF", "CPC", "FCF"],
  "key": {
    "F": { "item": "ae2:fluix_crystal" },
    "C": { "item": "ae2:charged_certus_quartz_crystal" },
    "P": { "item": "ae2:calculation_processor" }
  },
  "result": { "id": "voidcore:void_core_panel", "count": 1 }
}
```

**R3 兼容卡（`voidcore:void_compat_card`）**：
```json
{
  "type": "minecraft:crafting_shaped",
  "category": "misc",
  "pattern": ["ICI", "CEC", "ICI"],
  "key": {
    "I": { "item": "minecraft:iron_ingot" },
    "C": { "item": "minecraft:copper_ingot" },
    "E": { "item": "ae2:energy_card" }
  },
  "result": { "id": "voidcore:void_compat_card", "count": 1 }
}
```

**R4（可选，建议 M2）**：虚空核心 → AE2 的 `ae2:item_cell_housing`? 不做。**不加其它配方**：虚空核心只能靠仪式获得（这是本模组的门槛）。

> 所有 AE2 物品 id 均已实测：`ae2:fluix_crystal`、`ae2:charged_certus_quartz_crystal`、`ae2:calculation_processor`、`ae2:energy_card`（来源 `appeng/api/ids/AEItemIds.java`）。

### 5.5 升级树

**数据结构定稿契约**（`logic/Upgrade.java`，C 环照此实现，字段名不得改）：

```java
public record Upgrade(
    String id,                                // "bandwidth" | "contact" | "output" | "idle" | "module"
    int maxLevel,
    java.util.List<UpgradeCost> costs         // costs.get(level) = 从 level 升到 level+1 所需材料；size == maxLevel
) {}

public record UpgradeCost(java.util.List<ItemStack> items) {}   // items 里 count = 需求量；只用 item+count，禁止依赖 NBT/组件
```

材料来源（§6.3 支付）要么扣背包、要么扣 ME 网络，二者都用 `ItemStack` 描述。`UpgradeTree` 提供 `List<Upgrade> all()`、`Upgrade byId(String)`、`int costLevel(Upgrade u, int currentLevel)`、以及 `applyEffects(UpgradeLevels, Params)`（把等级折算进 §5.3 的参数：`bandwidth += bandwidthPerLevel * lvl.bandwidth`、`contactGainPerUnit *= pow(1.5, lvl.contact)`、`outputBonus = outputBonusPerLevel * lvl.output`）。

**M1 节点表（3 个）**：

> **用户调整（2026-11-25，优先级高于本表细节）**：M1 只搭框架——下表的成本、原理文本、数值**一律用占位**：所有节点每级成本统一 `minecraft:flint` ×1，`voidcore.upgrade.<id>.<level>` 统一写“占位文本”；节点 id、`maxLevel`、`Upgrade`/`UpgradeCost` 契约与 `applyEffects` 结构保持不变，真实数值/文案留到 M2 再补。

| id | 名称（zh / en） | 每级效果 | 1 级成本 | 2 级成本 | 3 级成本 | 原理文本 lang key |
| --- | --- | --- | --- | --- | --- | --- |
| `bandwidth` | 虚空吞吐 / Void Throughput | `bandwidth += 0.05`（即每级 +1 物品/秒） | 福鲁伊克斯水晶 ×8 | 福鲁伊克斯水晶 ×16 + 计算处理器 ×1 | 福鲁伊克斯水晶 ×32 + 计算处理器 ×2 + 充能赛特斯 ×4 | `voidcore.upgrade.bandwidth.1..3` |
| `contact` | 联系深度 / Contact Depth | `contactGainPerUnit *= 1.5`（可累乘） | 充能赛特斯石英 ×8 | 充能赛特斯 ×16 + 福鲁伊克斯 ×8 | 量子缠绕? 用 `ae2:singularity` ×1 | `voidcore.upgrade.contact.1..3` |
| `output` | 输出倍增 / Output Multiplier | `maxAePerTick *= (1 + 0.5 * lvl)` | 计算处理器 ×2 + 铁锭 ×8 | 工程处理器 ×1 + 计算处理器 ×4 | 工程处理器 ×2 + 钻石 ×4 | `voidcore.upgrade.output.1..3` |

**M2+ 预留**（M1 只在 `UpgradeTree` 里登记 id 与 `maxLevel`，节点标记 `locked`）：`idle`（静默维持：衰减 -50%，maxLevel 2）、`module`（模块化：解锁多方块，maxLevel 1，前置 `contact >= 0.9`）。**`module` 的存在使 M3 只加代码不改数据模型。**

**“每级附一段原理文本”**：lang 里每个升级每级一个独立 key，内容举例（C 环直接用）：

| key | zh_cn 文本 |
| --- | --- |
| `voidcore.upgrade.bandwidth.1` | “虚空并不缺东西，缺的是‘口子’。多留一道缝隙，它就能同时吞下更多——所以吞吐变快了。” |
| `voidcore.upgrade.bandwidth.2` | “缝隙变宽之后，物质通过的瞬间会拖拽出更长的虚空尾迹，联系随尾迹延长。” |
| `voidcore.upgrade.contact.1` | “你不再只是投喂，而是在呼唤。同样的材料，它更愿意回应。” |
| `voidcore.upgrade.output.1` | “联系越深，回流越急。虚空回敬给你的能量，按你与它之间的距离分配。” |
| `voidcore.upgrade.output.2` | “它开始主动索取。这不是它在奖励你，是它在利用你。” |

**容器与同步**：等级存在 BE 的 `int[] levels`（长度 = `UpgradeTree.size()`），NBT 存 `IntArrayTag("upg")`。

### 5.6 AE 能量直出（默认模式）

- 核心**不缓存** AE 能量（M1 决策）：每 tick 直接 `grid.getEnergyService().injectPower(aePerTick, Actionable.MODULATE)`，返回值即“网络没吃下的量”，丢弃并累到 `wasteAccum`（可选在 GUI 显示“浪费 xx AE/t”）。
- `injectPower` 语义已实测（§6.2）：返回**未被接受的多余量**。
- 只有 `getMainNode().isActive()`（即网格已就绪、有电可启动）时才输出；未接网时 `aePerTick` 照算（GUI 显示“离线”）。
- 若不装兼容卡时玩家希望“先攒着”，靠 ME 网络的能量元件吸收即可，核心不做缓冲。

### 5.7 FE 兼容卡（可选模式）

- 核心有 **1 个卡槽**（`ItemStackHandler(1)`，仅接受 `voidcore:void_compat_card`），只能通过 GUI 放入/取出（**不**注册 `ItemHandler` capability，避免其它模组/漏斗乱塞）。
- 装了兼容卡 → **输出模式切换为 FE**：`injectPower` 不再调用，改为
  `fePerTick = min(round(aePerTick * fePerAe), feBufferCapacity - feStored)`，累进内部缓冲；
  对外通过 `Capabilities.EnergyStorage.BLOCK` 暴露 `IEnergyStorage`，`canExtract() = hasCard`，`extractEnergy(n, simulate)` 从缓冲扣，`canReceive() = false`。
- **不主动推送**到相邻方块（M1）：让玩家自行接管道/机器抽取。理由：主动推送需要考虑 6 面缓存与递归查询，M1 收益低、风险高。
- 装/卸卡瞬间必须 `level.invalidateCapabilities(pos)`（NeoForge javadoc 明确警告，见 §6.5），否则邻接机器缓存里仍是旧 provider（装上卡却抽不到电）。
- 卡槽内容变化 → `setChanged()` + `invalidateCapabilities` + `markForUpdate()`（GUI 有“当前模式：AE / FE”文本）。

### 5.8 后期目标（M3 / M4，只描述不实现）

| 里程碑 | 机制要点 | 需要在 M1 预留的接口 |
| --- | --- | --- |
| M3 多方块 | 升级树 `module` 节点解锁“结构方块”（`voidcore:structure_frame`）；核心 + N 个结构方块组成多方块，多方块整体共享一个网格节点；结构方块提供带宽/上限加成；外观随结构完整度变化（`BlockState` 属性或 BE 驱动 `updateBlockStateFromBlockEntity`） | `PowerCoreBlock.updateBlockStateFromBlockEntity(...)` 覆写点（AE 基类已提供，§6.1）、`UpgradeTree` 里 `module` 节点、`contact` 上限由 config 而非常量 |
| M4 白洞 + 破基岩 | `contact == 1.0` 且 `module` 已解锁 → 多方块中心方块替换为 `voidcore:white_hole`（半透明白色，玻璃碎裂边缘）+ 客户端粒子/状态；解锁手持 `voidcore:void_shard`（M4 新增）右键基岩破坏（消耗 contact，回落到 0.5） | `contact` 已可精确判定 1.0；`PowerCoreBlockEntity` 已能替换中心方块（M3 起有 `setBlock` 能力）；破坏基岩逻辑独立类 `logic/BedrockBreaker`（M4 新增，M1 不建文件） |

---

## 6. AE2 集成设计（19.2.20 实测签名）

> 所有路径为 sources jar 内路径（等价于仓库 `src/main/java/...`）。核实手段：Maven Central `appliedenergistics2-19.2.20-sources.jar` 同源的 GitHub 分支 `neoforge/v19.2.20`，2026-11-25 读取原文。

### 6.1 集成点 1：方块实体接入 ME 网格

**结论**：`PowerCoreBlockEntity extends appeng.blockentity.grid.AENetworkedBlockEntity`，方块 `extends appeng.block.AEBaseEntityBlock<PowerCoreBlockEntity>`。这是 AE2 自家设备（如振动室）的形态，最省事且不与内部实现打架。

**A. `appeng/blockentity/grid/AENetworkedBlockEntity.java`** [实测]：

```java
public class AENetworkedBlockEntity extends AEBaseBlockEntity implements IGridConnectedBlockEntity {
    private final IManagedGridNode mainNode = createMainNode()
            .setVisualRepresentation(getItemFromBlockEntity())
            .setInWorldNode(true)
            .setTagName("proxy");

    protected IManagedGridNode createMainNode() {
        return GridHelper.createManagedNode(this, BlockEntityNodeListener.INSTANCE);
    }

    public final IManagedGridNode getMainNode();

    public AENetworkedBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state);  // 内部 onGridConnectableSidesChanged()
    // loadTag(...)/saveAdditional(...) 里已调 getMainNode().loadFromNBT(data) / saveToNBT(data)
    // onReady() -> getMainNode().create(level, pos)
    // setRemoved()/onChunkUnloaded() -> destroy()
    // clearRemoved() -> scheduleInit()   ← 保证 onReady 会被调到
    // 默认 getCableConnectionType(Direction) = AECableType.SMART
}
```

**子类必须做的三件事**：

1. 覆写 `createMainNode()`（在 `super(...)` 之后、节点被第一次使用之前设置参数）——最稳的写法是在子类构造器里对 `getMainNode()` 调链式 setter：
   ```java
   public PowerCoreBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
       super(type, pos, state);
       this.getMainNode()
           .setIdlePowerUsage(0)          // 不自耗电
           .setFlags();                   // 不要求频道（发电设备像能量接受器，无需占用频道）
       // 注意：setFlags() 空参是否可调用 → 若编译失败，改为不调用 setFlags（默认无 flag）
   }
   ```
   `IManagedGridNode` 链式方法与 `getMainNode()` 的来源：`appeng/api/networking/IManagedGridNode.java`、`appeng/api/networking/GridHelper.java` [实测]（`setIdlePowerUsage(double)`、`setFlags(GridFlags...)`、`setVisualRepresentation(...)`、`setOwningPlayer(Player)`、`isActive()/isOnline()/isReady()/getGrid()/getNode()`）。
2. **不要**自己管节点的 `create/destroy/load/save`——基类已做。**不要**在构造器里调 `getMainNode().create(...)`。
3. **返回方块物品用于节点可视化**：基类 `getItemFromBlockEntity()` 依赖方块是 `AEBaseEntityBlock` 子类 → 这就是为什么方块必须继承 AE 基类（**不要**用普通 `Block implements EntityBlock`，`AEBaseBlockEntity` 的朝向/属性/naming 逻辑假定方块是 AE 方块，M1 期间避免踩这类 NPE）。

**B. `appeng/block/AEBaseEntityBlock.java`** [实测，全文已读]：

```java
public abstract class AEBaseEntityBlock<P extends AEBaseBlockEntity> extends AEBaseBlock implements EntityBlock {
    private Class<P> blockEntityClass;
    private BlockEntityType<P> blockEntityType;
    public AEBaseEntityBlock(Properties props);
    public void setBlockEntity(Class<P> beClass, BlockEntityType<P> beType,
                               BlockEntityTicker<P> clientTicker, BlockEntityTicker<P> serverTicker);
    public BlockEntityType<?> getBlockEntityType();
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return blockEntityType.create(pos, state); }
    @Override public BlockEntityTicker<...> getTicker(Level level, BlockState state, BlockEntityType<?> type) {
        return level.isClientSide() ? clientTicker : serverTicker;
    }
    // 还有 useItemOn(记忆卡)、setPlacedBy(导入设置/命名)、getDrops(导出设置)、onRemove(addAdditionalDrops)
}
```

**关键约束（务必照做，否则运行期 NPE）**：

- `blockEntityClass` / `blockEntityType` **必须**通过 `setBlockEntity(...)` 设置：`newBlockEntity` 直接 `blockEntityType.create(...)`（null → NPE）、`hasAnalogOutputSignal` 与 `getBlockEntityBlockState` 也用 `blockEntityClass`。
- **调用时机**：不能在方块注册的 lambda 里 `.get()` BlockEntityType（注册顺序未定）。选定做法：在 `FMLCommonSetupEvent`（mod 总线）里
  `((PowerCoreBlock) ModBlocks.POWER_CORE.get()).setBlockEntity(PowerCoreBlockEntity.class, ModBlockEntities.POWER_CORE.get(), null, PowerCoreBlockEntity::serverTick);`
  （`commonSetup` 在世界加载前执行，`RegistryObject#get()` 此时必已解析。）
- ticker 用**服务端专用**（`clientTicker = null`），签名 `(Level, BlockPos, BlockState, PowerCoreBlockEntity) -> void`。
- 由于 1.20.5+ 每个 `Block` 子类都要 `codec()`：`AEBaseBlock` 是否已提供 **[UNVERIFIED]** → 编译报 “PowerCoreBlock is not abstract and does not override abstract method codec()” 时，在 `PowerCoreBlock` 加
  `public static final MapCodec<PowerCoreBlock> CODEC = simpleCodec(PowerCoreBlock::new);` 与 `@Override public MapCodec<? extends Block> codec() { return CODEC; }`。
- `onRemove` 会自动掉 `addAdditionalDrops` 里的东西 → **卡槽里的兼容卡**通过覆写 `addAdditionalDrops(Level, BlockPos, List<ItemStack>)` 掉出（AE 基类会生成掉落物）。

**C. 网格连接可视化**：`getCableConnectionType(Direction)` 默认 `AECableType.SMART`（即“智能线缆”外观）。M1 保持默认即可；若想让它看起来是“设备面”，覆写返回 `AECableType.COVERED`（AE2 自家振动室做法）——**M1 用默认 SMART，不加分支**。

**D. 能力注册（让线缆能找到我们的节点）**：

```java
// registry/ModCapabilities.java，mod 总线 RegisterCapabilitiesEvent
event.registerBlockEntity(
    AECapabilities.IN_WORLD_GRID_NODE_HOST,          // BlockCapability<IInWorldGridNodeHost, Void>（createVoid）
    ModBlockEntities.POWER_CORE.get(),
    (be, side) -> be);                               // be 实现 IInWorldGridNodeHost（AENetworkedBlockEntity 已实现）
```

- 来源：`appeng/api/AECapabilities.java` [实测]：`IN_WORLD_GRID_NODE_HOST = BlockCapability.createVoid(AppEng.makeId("inworld_gridnode_host"), IInWorldGridNodeHost.class)`；读取方法见 `GridHelper.getNodeHost(Level, BlockPos)`：`level.getCapability(AECapabilities.IN_WORLD_GRID_NODE_HOST, pos, null)`（第三参 `null` 即 Void 上下文）。
- **[UNVERIFIED]**：AE2 是否为自己的 BE 类型自动注册该 capability —— 若 D 环 runClient 启动时报 “capability provider already registered for …” 或线缆**确实能**连上而我们这行报冲突，则**删掉这行注册**（AE2 内部注册的优先级更高）。这是 M1 第 3 个要确认的运行期点（见 §10.3）。

### 6.2 集成点 2：向 ME 网格注入能量

**结论**：`IEnergyService#injectPower(double, Actionable)`，经 `IGrid#getEnergyService()` 获取。**不要**实现 `IPassiveEnergyGenerator`（那是给“恒定被动供能”的节点服务，语义不同且需注册为 grid service），也**不要**照抄 `IAEPowerStorage`（那是“能量存储方块”的对外接口，我们不做存储）。

| 项 | 值 | 出处 |
| --- | --- | --- |
| `double injectPower(double amt, Actionable mode)` | 注入能量，**返回网络无法接收的多余量**（0 = 全部被吸收） | `appeng/api/networking/energy/IEnergyService.java` [实测] |
| `IEnergyService getEnergyService()` | `IGrid` 的 default 便捷方法 | `appeng/api/networking/IGrid.java` [实测] |
| `boolean isNetworkPowered()` / `double getStoredPower()` / `getMaxStoredPower()` | 网络是否已供电 / 现存电量 / 容量（可用于 GUI 判定“网络是否在吃电”） | 同上 |
| 试探网络能否吃下 1 AE | `energy.injectPower(1, Actionable.SIMULATE) == 0` | `appeng/blockentity/misc/VibrationChamberBlockEntity.java` 的同款写法 [实测] |
| 参考实现 | `VibrationChamberBlockEntity`（继承 `AENetworkedInvBlockEntity`，`implements IGridTickable, IUpgradeableObject`），在 `tickingRequest` 里 `var energy = grid.getEnergyService(); energy.injectPower(newPower, Actionable.MODULATE);`，按余量返回 `TickRateModulation.*` | `appeng/blockentity/misc/VibrationChamberBlockEntity.java` [实测] |

**我们与振动室的差异**：振动室用 `IGridTickable`+`TickingRequest(TickRates.VibrationChamber, ...)`（`appeng.core.settings.TickRates` 是**非 API** 类，且需要 `addService(IGridTickable.class, this)` 与唤醒管理）。**M1 决策：不用 `IGridTickable`，改用普通 `BlockEntityTicker`（由 `AEBaseEntityBlock#setBlockEntity` 注入 serverTicker）**，理由是：① 只需每 tick 一次计算，频率固定；② 少碰两个非 API 类（`TickRates`、`TickRateModulation` 的休眠机制）；③ 出现 bug 时日志/断点更直观。代价：核心在无玩家时也每 tick 跑一次（`injectPower` 很轻，可接受；M2 若需要可加“无投料+contact 无变化时降频”）。

**代码形态（伪代码，C 环据此实现）**：

```java
public static void serverTick(Level level, BlockPos pos, BlockState state, PowerCoreBlockEntity be) {
    be.tickEnergy();   // 里面做 §5.3 的 1..10
}

void tickEnergy() {
    var node = getMainNode();
    if (!node.isActive()) { /* 未接网：仍推进 contact，但不输出 */ }
    var grid = node.getGrid();                 // @Nullable
    if (grid == null) return;
    double ae = CoreMath.computeAe(this);       // 纯函数
    if (hasCompatCard()) { bufferFe(ae); }      // FE 模式（§5.7）
    else { double leftover = grid.getEnergyService().injectPower(ae, Actionable.MODULATE); accumulateWaste(leftover); }
}
```

### 6.3 集成点 3：面板读取 AE 库存并抽取材料支付

**结论**：`grid.getStorageService().getInventory().extract(AEItemKey.of(stack), amount, Actionable.SIMULATE|MODULATE, IActionSource.ofPlayer(player))`，先 SIMULATE 全量校验、再 MODULATE 实际扣。**不用** `StorageHelper.poweredExtraction`（它会按 `PowerMultiplier.CONFIG` 从 `IEnergySource` 扣 AE 费用，语义是“机器用电搬运物品”，而我们是玩家终端代扣材料）。

| API | 签名 | 出处 |
| --- | --- | --- |
| `IStorageService#getInventory()` | `MEStorage getInventory()` | `appeng/api/networking/storage/IStorageService.java` [实测] |
| 取服务 | `grid.getStorageService()`（`IGrid` default） | `appeng/api/networking/IGrid.java` [实测] |
| 读/写 | `long extract(AEKey what, long amount, Actionable mode, IActionSource source)`；`long insert(...)`；`KeyCounter getAvailableStacks()` | `appeng/api/storage/MEStorage.java` [实测] |
| 键 | `static AEItemKey of(ItemStack)`（空栈→null）、`static AEItemKey of(ItemLike)`、`ItemStack getReadOnlyStack()`、`ItemStack toStack(int)`、`int getMaxStackSize()` | `appeng/api/stacks/AEItemKey.java` [实测] |
| 来源 | `static IActionSource ofPlayer(Player)`、`empty()`、`ofMachine(IActionHost)` | `appeng/api/networking/security/IActionSource.java` [实测] |
| 能量计费的替代实现（不用，仅供对照） | `static long poweredExtraction(IEnergySource energy, MEStorage inv, AEKey request, long amount, IActionSource src, Actionable mode)` | `appeng/api/storage/StorageHelper.java` [实测] |
| 允许/拒绝 | `Actionable.SIMULATE`（只模拟）/`Actionable.MODULATE`（真改） | 1.21.1 vanilla `net.neoforged.neoforge.common.util.Actionable`? → **注意**：AE2 的 `Actionable` 是 `appeng.api.config.Actionable` [UNVERIFIED 包名，但 import 必为 `appeng.api.config.*`；若编译失败先试 `appeng.api.config.Actionable`] |

**两个大坑（写进代码注释）**：

1. **`MEStorage#extract` 完全忽略堆叠上限**（javadoc 原文：实现必须完全忽略堆叠上限；要“最多一组”须自己按 `getMaxStackSize()` 限）。→ 我们按“需求量”抽取，绝不能传 `Integer.MAX_VALUE`。
2. **缓存库存只读**：`IStorageService#getCachedInventory()` 每 tick 至多更新一次且**不可修改**，只可用于“够不够”的快速预判；真正扣料必须走 `extract(..., MODULATE, ...)`。

**M1 支付流程（`logic/Payments.java`）**：

```
pay(player, coreLink, List<ItemStack> cost, boolean preferNetwork):
  1. 若 preferNetwork 且核心已接网（node.isActive() 且 grid != null）:
       对每个 cost 项：
         模拟量 = inv.extract(AEItemKey.of(stack), stack.count, SIMULATE, src)
         if (模拟量 < stack.count) → 网络不足，整体走背包分支（不部分扣！）
       全量 SIMULATE 通过后，逐项 MODULATE 扣（失败项回滚：把已扣的 insert 回去）
  2. 背包分支：遍历 player.getInventory()，逐项扣（用 ItemStack#shrink），缺口返回 false
  3. 返回 true 表示全部支付成功
```

- **不做“部分支付”**：任一材料不足就不升级，避免玩家钱花了没升级。
- AE 分支的 `src` 用 `IActionSource.ofPlayer(player)` → 触发 AE2 的**安全终端/权限**校验（别的玩家的网络不给扣）。**这是必须的**，不能用 `IActionSource.empty()`（会被当成机器，可能绕过权限）。
- 面板**不做 `getCachedInventory` 的 GUI 渲染材料数**（M1）：GUI 只显示需求数量，是否满足在点按钮时判定并回一条消息（`voidcore.msg.pay.fail`）。M2 可加实时“现有/需要”。

### 6.4 集成点 4：面板 ↔ 核心绑定方案

**选定方案：自定义 `DataComponentType` + `record CoreLink(ResourceKey<Level> dimension, BlockPos pos)`。**（写在 `logic/CoreLink.java`，注册在 `registry/ModDataComponents.java`）

**为什么选 DataComponents，而不是 GridLinkables / 坐标写 NBT / 方块实体伴侣**：

| 备选 | 否决理由 |
| --- | --- |
| **DataComponents（采用）** | 1.20.5+ 官方物品数据机制；随物品走、可 `ItemStack#get/set`、CODEC 存档、可跨维度（存 `ResourceKey<Level>`）；组件值若实现 equals/hashCode 还能让 `ItemStack.isSameItemSameComponents` 正确工作；服务端定位只是一次 `server.getLevel(dim).getBlockEntity(pos)` |
| AE2 `GridLinkables` | 面向“把元件/方块链接到一个网格格子”的内部 UI 挂接机制，API 形态未核实，且语义是“网格内链接”，不是“物品持有远程指针”；跟 1.21 的 component 机制重复 |
| 写进 `custom_data`（`minecraft:custom_data`） | 能用但**没有类型约束与 Codec 校验**，坏数据（坐标失效/维度 id 拼错）会在 GUI 打开时才炸；组件可以做到 `Optional` 化 + 失败即视为未绑定 |
| 面板 + 核心共用 BE | 面板是物品、要跨维度/随身，无 BE 可言 |

**组件定义（签名级契约）**：

```java
// logic/CoreLink.java
public record CoreLink(ResourceKey<Level> dimension, BlockPos pos) {
    public static final Codec<CoreLink> CODEC = RecordCodecBuilder.create(i -> i.group(
        ResourceKey.codec(Registries.DIMENSION).fieldOf("dim").forGetter(CoreLink::dimension),
        BlockPos.CODEC.fieldOf("pos").forGetter(CoreLink::pos)
    ).apply(i, CoreLink::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, CoreLink> STREAM_CODEC =
        StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), CoreLink::dimension,
            BlockPos.STREAM_CODEC, CoreLink::pos,
            CoreLink::new);
}
```

```java
// registry/ModDataComponents.java
public static final DeferredRegister<DataComponentType<?>> DR =
        DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, VoidCore.MOD_ID);

public static final Supplier<DataComponentType<CoreLink>> CORE_LINK = DR.register("core_link",
        () -> DataComponentType.<CoreLink>builder()
                .persistent(CoreLink.CODEC)
                .networkSynchronized(CoreLink.STREAM_CODEC)
                .build());
```

- `DataComponentType.Builder` 必须至少给 `persistent` 或 `networkSynchronized` 之一，否则 NPE（NeoForge 文档原文）[实测文档]。
- 若 `DeferredRegister.createDataComponents(...)`（NeoForge 便捷工厂）在 21.1 存在可用之（**[UNVERIFIED]**），可替换上面的 `DeferredRegister.create(...)` 写法，二者等价；**默认用上面这个最保守写法**。
- 物品默认值：`new Item.Properties().component(ModDataComponents.CORE_LINK.get(), null)` 不行（record 不可 null）→ **不设默认值**；`ItemStack#get(CORE_LINK)` 返回 `null` 即“未绑定”。渲染 tooltip 时判 null 显示“未绑定：右键发电核心绑定”。
- `BlockPos.CODEC` / `BlockPos.STREAM_CODEC` / `ResourceKey.codec(...)` / `ResourceKey.streamCodec(...)` 均为 vanilla 1.21 API（**`BlockPos.STREAM_CODEC` 的具体字段名 [UNVERIFIED]**；若不存在，用 `StreamCodec.composite(ByteBufCodecs.VAR_INT×3, ...)` 手写，逻辑不变）。

**绑定/打开流程**：

| 触发 | 行为 |
| --- | --- |
| 面板 `useOn`（右键方块）且目标方块是 `voidcore:power_core` | 服务端写组件 = 该方块 `GlobalPos`（用 `level.dimension()` + `pos`），发 `voidcore.msg.linked`，`InteractionResult.SUCCESS` |
| 面板 `use`（右键空气） | 读组件：null → `voidcore.msg.unbound` 提示；有 → 服务端校验 `server.getLevel(dim)`、`getBlockEntity(pos) instanceof PowerCoreBlockEntity`、距离（`link.maxDistance`，0=不限）、`link.crossDimension`；全通过才 `player.openMenu(...)`，否则发对应失败消息并**清除失效组件**（方块没了就自动解绑，避免死指针） |
| 核心被破坏 | 无回调（面板是弱引用）；下次打开时自动清理（同上） |
| 核心被移动（活塞/结构方块） | 同上（坐标失效即解绑）；M2 可在 `onRemove` 里广播，但 M1 不做 |

### 6.5 集成点 5：兼容卡 → NeoForge Energy（FE）能力

| 项 | 值 / 签名 | 出处 |
| --- | --- | --- |
| 接口 | `net.neoforged.neoforge.energy.IEnergyStorage`：`int receiveEnergy(int, boolean simulate)`、`int extractEnergy(int, boolean simulate)`、`int getEnergyStored()`、`int getMaxEnergyStored()`、`boolean canExtract()`、`boolean canReceive()` | NeoForge 21.1 javadoc [实测] |
| 现成实现 | `net.neoforged.neoforge.energy.EnergyStorage`（可子类化覆写 `canExtract/canReceive`）、`ComponentEnergyStorage`、`EmptyEnergyStorage` | 同上 |
| 能力类型 | `net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK`（`BlockCapability<IEnergyStorage, @Nullable Direction>`） | 同上 |
| 注册 | mod 总线 `RegisterCapabilitiesEvent`：`event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ModBlockEntities.POWER_CORE.get(), (be, side) -> be.hasCompatCard() ? be.getFeHandler() : null)` | 同上 |
| 动态开关 | 装/卸卡后必须 `level.invalidateCapabilities(pos)`（NeoForge javadoc 原文：若先前返回的能力不再有效或新增能力，**必须**调用 `ILevelExtension.invalidateCapabilities(BlockPos)` 通知缓存） | 同上；`Level` 实现 `ILevelExtension`，调用形态 `level.invalidateCapabilities(pos)` **[UNVERIFIED 具体重载]** |

实现要点：

- BE 内部持一个 `EnergyStorage` 子类实例（`canExtract` 恒 true，`canReceive` 恒 false，容量 `economy.feBufferCapacity`），**是否可见完全由 provider 的 null 判断决定** → 卸卡后 capability 立刻变 null（配 `invalidateCapabilities`）。
- 装卡时 `injectPower` 停用：能量走 FE 缓冲（§5.7），**不再**有 AE 输出（这是“转成 FE”的语义，不是“双输出”）。
- FE 模式下如果缓冲满了：多余能量丢弃并累 `wasteAccum`（GUI 可选显示）。
- 卡槽用 `net.neoforged.neoforge.items.ItemStackHandler(1)` + `isItemValid` 只收兼容卡；**不注册** `Capabilities.ItemHandler` → 外部无法自动化塞卡。
- 兼容卡物品本身（`VoidCompatCardItem`）可以是纯 `Item` 子类，加一行 tooltip 说明“装入发电核心后输出转为 FE”。

### 6.6 AE2 集成“禁用清单”（rv6 老机制，编译必炸）

| 已移除 / 不存在 | 替代 |
| --- | --- |
| `@AEPlugin`、`AEApi.instance()`、`AEApi#grid()` | 无插件注册表概念；节点用 `GridHelper.createManagedNode` / `IManagedGridNode` |
| `MENetworkEvent` / `MENetworkPowerStorageEvent` 等 | `IGrid#postEvent(GridEvent)` / `GridServices.register` / `GridHelper.addEventHandler` |
| `IGridCache`、`IGridHost`、`IGridTileEntity` | `IGridNode`、`IManagedGridNode`、`IGridService`、`IGridNodeService` |
| `IAEStack`、`IMEMonitor`、`IAEItemStack`、`ItemStack`-based 存储 | `AEKey` / `AEItemKey` / `MEStorage` / `KeyCounter` |
| `IStorageGrid`、`IEnergyGrid`（老名字） | `IStorageService`、`IEnergyService`（经 `grid.getStorageService()/getEnergyService()`） |
| `TileEntity`/`ITickableTileEntity` 命名 | 1.21 是 `BlockEntity`；tick 用 `EntityBlock#getTicker` 或 `IGridTickable` |

---

## 7. 线程 / 生命周期 / 存档 / 同步

### 7.1 服务端权威

- **所有**状态修改只在服务端（`if (level.isClientSide()) return;` / ticker 已按 `clientTicker == null` 只在服务端跑）。
- 客户端只做显示：`PowerCoreScreen` 从 `menu.getContactPermille()` 等 `ContainerData` 读值，**不**直接读 BE 字段（跨线程 + 未同步）。

### 7.2 BlockEntity 数据与 NBT

| 字段 | 类型 | NBT key | 说明 |
| --- | --- | --- | --- |
| `contact` | double | `"contact"` | 联系度 0..1 |
| `emaRate` | double | `"ema"` | 投料速度 EMA |
| `pendingUnits` | double | `"pending"` | 待消化 |
| `wasteAccum` | double | `"waste"` | 统计 |
| `levels` | int[] | `"upg"`（`IntArrayTag`） | 各升级等级 |
| 卡槽 | — | 基类/自管 | `ItemStackHandler` 用 `ItemStackHandler#serializeNBT(HolderLookup.Provider)` 存 `"card"` |
| FE 缓冲 | int | `"fe"` | 仅兼容卡模式有意义 |

- 覆写 **`saveAdditional(CompoundTag tag, HolderLookup.Provider registries)`** 与 **`loadTag(CompoundTag tag, HolderLookup.Provider registries)`**（**AE2 把 vanilla 的 `load` 改名成 `loadTag`** [实测，见 `VibrationChamberBlockEntity`]；覆写错方法会“存得住但读不回”，是本项目最容易踩的坑之一）。
- 改值后调 `setChanged()`（或 AE 基类提供的 `saveChanges()`）；**不要**每 tick 调 `setChanged()`（区块脏标记刷爆）。只在 `contact` 变化超过 `1e-6`、升级、投料等事件后调。
- 基类已处理 `getMainNode().saveToNBT/loadFromNBT`（节点 id 与颜色）→ 子类**不要**再存节点。

### 7.3 客户端同步（两种，按需）

| 需求 | 机制 | 备注 |
| --- | --- | --- |
| GUI 内的联系度/输出/等级 | `AbstractContainerMenu` + `ContainerData`（int 数组） | M1 唯一通道，简单可靠：`contact`→`(int)(contact*10000)`，`emaRate`→`(int)(emaRate*1000)`，`aePerTick`→`(int)(ae*100)`，`upgradeMask`→2 个 int（或 `levels` 每 4 个 int 打包） |
| 方块外观（M3 白洞、M4 结构完整度） | `BlockEntity#getUpdateTag()` + `getUpdatePacket()` + `level.sendBlockUpdated(...)`，或在 `updateBlockStateFromBlockEntity` 里换 BlockState | M1 不做，但 `PowerCoreBlock` 保留覆写点 |
| 客户端 tick | `AEBaseEntityBlock#setBlockEntity(..., clientTicker = null, ...)` | M1 无客户端 tick |

- `ContainerData` 实现：`get(int index)`/`set(int index, int value)`/`getCount()` → 建议 8 个 int 槽：`[contactPermille, emaRateMilli, aePerTickX100, aeMode(0=AE,1=FE,2=offline), level0..level3]`。升级数超过 4 时用 `IntArrayTag` + 自定义 `CustomPacketPayload`（M2 再升级，M1 恰好 3–5 个节点，够用）。
- Menu 校验：`stillValid(Player)` 需 ① 玩家与核心距离 ≤ 8 格；② 核心 BE 仍是 `PowerCoreBlockEntity`；否则关闭。**注意**：面板是随身物品，玩家可能跑远 → 距离判 8 格会让玩家一走动就关窗口。**M1 决策：`stillValid` 判 `player.isAlive()` + 核心位置在 32 格内 + BE 有效**（用 `link.maxDistance` 的值，0 时只判 BE 有效）。

### 7.4 生命周期清单（BE）

| 时机 | 做什么 | 谁做 |
| --- | --- | --- |
| 构造 | `super(...)`；`getMainNode().setIdlePowerUsage(0)` | 我们 |
| `onReady()`（基类在首 tick/`clearRemoved` 后调） | 基类 `getMainNode().create(level,pos)` | 基类 |
| `setRemoved()` / `onChunkUnloaded()` | 基类 `destroy()` | 基类 |
| 每 tick（服务端） | `CoreMath` 推进 + 输出（§5.3） | 我们 |
| 被破坏 | 基类掉 `addAdditionalDrops`（卡槽里的卡） | 覆写 `addAdditionalDrops` |
| 存档/读档 | `saveAdditional` / `loadTag` | 我们 + 基类（节点） |
| 卡槽变化 | `setChanged()` + `level.invalidateCapabilities(pos)` + `markForUpdate()` | 我们 |

### 7.5 客户端/服务端边界（GUI）

- 面板 `use` 在**服务端**打开 menu（客户端只返回 `InteractionResult.SUCCESS`）。
- `PowerCoreMenu(ContainerId, Inventory, PowerCoreBlockEntity)`：无实际 `Slot`（M1，投料槽也用按钮式“手持右键投料”代替 → 简化；若 C 想加投料槽，用 1 个 `Slot` 绑定 BE 的 `ItemStackHandler` 第二槽），只加 `addDataSlots(...)`。
- `PowerCoreScreen`：`AbstractContainerScreen`，只用原版 `GuiGraphics`（`fill`/`blit`/`drawString`），**不引入任何 GUI 库**。布局见 §5.6/§8。

**GUI 布局（500×260 逻辑像素，M1 用 256×166 也能放下，下表按 176×166 标准窗口设计 → 取 `imageWidth=176, imageHeight=166`）**：

| 区域 | 坐标（相对 GUI 左上） | 内容 |
| --- | --- | --- |
| 标题 | (8, 6) | `gui.voidcore.title` = “虚空核心 · 升级面板” |
| 联系度竖条 | (10, 20)–(26, 120) | 背景灰、填充白（`contact`），右侧每 25% 一条刻度线；末端文字 `%` |
| 状态行 | (34, 22) 起 3 行 | `输出: xxx AE/t（AE/FE/离线）`、`投料速度: x.xxx /s`、`带宽上限: x.xx /s` |
| 升级列表 | (34, 52)–(168, 150)，可滚动 | 每节点 3 行：名称+等级 `1/3`、需求材料（图标+数量，缺料标红）、原理文本（`font.split` 换行，2 行截断） |
| 升级按钮 | 每节点右侧 (150, y) 18×18 | 点击 → `Serverbound...` 用 `Button`/`ImageButton` 自带 `onPress` 发自定义 payload 或在 menu 里 set 一个 `clickMenuButton(id)`（**M1 用 `AbstractContainerMenu#clickMenuButton(Player, int id)`，id = 节点序号，无需自定义包**） |
| 底部按钮 | (8, 152) 起 | `自动投料: 关/开`（M2）、`模式: AE / FE`（只读显示） |

> 用 `clickMenuButton` 是 M1 的关键简化：vanilla 已带 `ServerboundContainerButtonClickPacket`，不需要注册 `CustomPacketPayload`。C 环**不要**为此写网络包。

---

## 8. 文件树与类职责

```
void-core/
├─ docs/archive/PLAN.md                      ← 本文档（A 环）
├─ README.md                    ← B 环：简述 + 运行说明（run/mods 放 AE2+GuideME）
├─ LICENSE                      ← MIT（可选，B 环可生成）
├─ build.gradle                 ← B 环：按 §2.2
├─ settings.gradle              ← B 环：pluginManagement { repositories { gradlePluginPortal(); maven.neoforged.net/releases } }
├─ gradle.properties            ← B 环：纯 ASCII（§2.2）
├─ gradlew / gradlew.bat / gradle/wrapper/{gradle-wrapper.jar,gradle-wrapper.properties}
└─ src/main/
   ├─ java/dev/voidcore/
   │  ├─ VoidCore.java                  主类：@Mod("voidcore")，持有 DeferredRegisters 的静态实例、注册 config、注册事件总线、FMLCommonSetupEvent 里 setBlockEntity(...)
   │  ├─ VoidCoreConfig.java            ModConfigSpec（§5.3 全部键）+ 内部 record Params
   │  ├─ registry/
   │  │  ├─ ModBlocks.java              DeferredRegister<Block>：VOID_CORE、POWER_CORE
   │  │  ├─ ModItems.java               DeferredRegister<Item>：两个 BlockItem + 面板 + 兼容卡
   │  │  ├─ ModBlockEntities.java       DeferredRegister<BlockEntityType<?>>：POWER_CORE
   │  │  ├─ ModMenus.java               DeferredRegister<MenuType<?>>：POWER_CORE
   │  │  ├─ ModDataComponents.java      DeferredRegister<DataComponentType<?>>：CORE_LINK
   │  │  ├─ ModCreativeTabs.java        DeferredRegister<CreativeModeTab>：MAIN
   │  │  └─ ModCapabilities.java        RegisterCapabilitiesEvent：AE2 网格宿主 + FE（§6.1D / §6.5）
   │  ├─ block/
   │  │  ├─ VoidCoreBlock.java          普通 Block（惰性方块）；`codec()`
   │  │  └─ PowerCoreBlock.java         extends AEBaseEntityBlock<PowerCoreBlockEntity>；codec()；覆写 useWithoutItem(右键投料)、addAdditionalDrops
   │  ├─ blockentity/
   │  │  └─ PowerCoreBlockEntity.java   extends AENetworkedBlockEntity；状态字段、卡槽、serverTick、NBT、FE 缓冲、可见 getter
   │  ├─ item/
   │  │  ├─ VoidCorePanelItem.java      useOn=绑定、use=打开 GUI、appendHoverText=显示绑定坐标
   │  │  └─ VoidCompatCardItem.java     tooltip 说明
   │  ├─ menu/
   │  │  └─ PowerCoreMenu.java          ContainerData(8 int) + clickMenuButton(id) + stillValid
   │  ├─ client/
   │  │  ├─ ClientSetup.java            RegisterMenuScreensEvent（@EventBusSubscriber(Dist.CLIENT) 或 mod 构造里 modBus.addListener）
   │  │  └─ PowerCoreScreen.java        绘制 §7.5 布局
   │  ├─ logic/
   │  │  ├─ CoreMath.java               纯函数：tick 公式（§5.3），入参 record Params，可单测（M2 加 JUnit）
   │  │  ├─ Upgrade.java                record Upgrade + record UpgradeCost
   │  │  ├─ UpgradeTree.java            静态节点表 + 查询（byId / 成本 / 效果应用）
   │  │  ├─ CoreLink.java               record + Codec + StreamCodec（§6.4）
   │  │  └─ Payments.java               背包/AE 双通道支付（§6.3）
   │  └─ event/
   │     └─ GenesisHandler.java         PlayerInteractEvent.LeftClickBlock → 三层压缩仪式（§5.1）
   └─ resources/
      ├─ META-INF/neoforge.mods.toml    §2.3
      ├─ pack.mcmeta                    §4.3
      ├─ assets/voidcore/lang/{zh_cn,en_us}.json
      ├─ assets/voidcore/blockstates/{void_core,power_core}.json
      ├─ assets/voidcore/models/block/{void_core,power_core}.json
      ├─ assets/voidcore/models/item/{void_core,power_core,void_core_panel,void_compat_card}.json
      ├─ data/voidcore/recipe/{power_core,void_core_panel,void_compat_card}.json
      ├─ data/voidcore/loot_table/blocks/{void_core,power_core}.json
      ├─ data/voidcore/tags/item/rich_fuel.json      （空集占位）
      └─ data/minecraft/tags/block/mineable/pickaxe.json
```

**B 环注意**：`mc_scaffold` 会生成 `build.gradle`/`settings.gradle`/`gradle.properties`/`neoforge.mods.toml`/`VoidCore.java` 与 wrapper。B 的职责是：① 用 `platform=neoforge, minecraftVersion=1.21.1, name=void-core, packageName=dev.voidcore` 生成；② 按 §2.2/§2.3 校正 `build.gradle`（插件版本、NeoForge 版本、AE2 compileOnly）与 toml；③ **不要**覆写 mc_scaffold 的 wrapper/gradlew；④ 生成空包目录骨架（`registry/`、`block/`… 只需目录存在，**空目录不必提交**，C 环写文件时自会创建）。

**命名说明**：用户已给 mod_id `voidcore`、包名 `dev.voidcore`、项目名 `void-core`、显示名 Void Core / 虚空核心 → 全部照用，无调整需求（`voidcore` 全小写，符合 NeoForge 的 modid 规则）。

---

## 9. 实施切片（供 C 环）

每片都要求“**本片结束时 `gradlew build` 通过**”。片间依赖列在“依赖”列，可并行度为 0（严格串行，避免冲突）。

| 片 | 目标 | 依赖文件 | 验收点 |
| --- | --- | --- | --- |
| **S1** | 注册与可见性（M1 主体） | `VoidCore.java`、`registry/*`（7 个）、`block/VoidCoreBlock`、`block/PowerCoreBlock`、`blockentity/PowerCoreBlockEntity`（**空壳**：只有构造 + `getMainNode().setIdlePowerUsage(0)` + 空 `serverTick`）、`item/*`（面板先只有 tooltip）、`menu/PowerCoreMenu`（只构造 + 空 `ContainerData`）、`client/*`、全部资源 JSON（§4） | `gradlew build` 通过；creativetab 4 项可见；两方块可放置/破坏掉自身；3 张配方能在工作台合成（V1–V5） |
| **S2** | 仪式 | `event/GenesisHandler`（`@EventBusSubscriber(modid = VoidCore.MODID)` 自动注册） | 按 §5.1 可造出虚空核心；缺料/结构不成立的行为符合表（V6） |
| **S3** | 接网 + 能量注入 | `PowerCoreBlockEntity`（节点参数、`serverTick` 注入 `baseAePerTick` 常量）、`ModCapabilities`（AE2 宿主能力）、`VoidCore`（`FMLCommonSetupEvent` 里 `setBlockEntity`） | 接 AE 线缆后线缆连上；ME 网络能量增长（V7）；`runClient` 无 “capability already registered” 崩溃 |
| **S4** | 投料 + 联系度 + config | `CoreMath`、`VoidCoreConfig`、`PowerCoreBlockEntity`（字段/NBT/每 tick 推进、右键投料）、`lang` 补 2 条消息 | 投料时 contact 上升、输出变化、停料衰减、重进世界保留（V8、V10） |
| **S5** | 升级树数据 + 服务端升级 | `Upgrade`、`UpgradeTree`、`Payments`（仅背包分支）、`PowerCoreBlockEntity`（`levels`、`tryUpgrade(id, player)`）、`lang` 原理文本 | 逻辑可被 S6 调用；背包支付正确扣料、等级 +1、效果生效（可用 `/give` + 直接调 menu 按钮测） |
| **S6** | 面板 GUI（M1 收尾） | `CoreLink`、`ModDataComponents`、`VoidCorePanelItem`（完整）、`PowerCoreMenu`（ContainerData + `clickMenuButton`）、`PowerCoreScreen`（§7.5 布局） | 右键绑定、`use` 开 GUI、联系度条动、点升级按钮生效（V9）；**M1 完成** |
| **S7** | AE 自动支付（M2） | `Payments`（AE 分支）、`PowerCoreMenu`/`Screen`（按钮切换：优先 ME） | 网络有料时优先扣 ME，没有时回退背包；不足时不扣、弹提示 |
| **S8** | 兼容卡 + FE（M2） | `VoidCompatCardItem`、`PowerCoreBlockEntity`（卡槽 + FE 缓冲 + `getFeHandler`）、`ModCapabilities`（FE provider + `invalidateCapabilities`）、`PowerCoreScreen` 模式文本 | 装卡后 AE 输出停止、FE 可被相邻机器抽出；卸卡立刻失效；`invalidateCapabilities` 无异常 |
| **S9** | 打磨（M2） | `lang` 全量（每条升级 1..N 级文本 + tooltip + 消息）、`README`、清理 warning | `gradlew build` 零 error；文本无 `missing translation`（`runClient` 里看 tooltip 不出现 key 原文） |
| **S10** | M3/M4 预留（不实现） | 只在 `UpgradeTree` 里登记 `module`（locked）、在 `PowerCoreBlock` 覆写 `updateBlockStateFromBlockEntity` 的空实现、`docs/archive/PLAN.md` 里 M3/M4 章节已写 | `gradlew build` 通过；不新增文件、不影响 M1/M2 行为 |

**每片通用红线（C 环必守）**：

1. 不引入除 AE2 之外的任何 mod 依赖；不写 mixin；不加网络包（用 `clickMenuButton`）。
2. 不硬编码 §5.3 的常量；不硬编码 lang 文本（一律走 `Component.translatable`）。
3. 所有 `@SubscribeEvent`/`addListener` 的服务端逻辑必须判 `isClientSide`。
4. 每次改完自己跑 `gradlew build`（若 D 环还没接手，C 可只查编译错误；**实机验证一律归 D**）。

---

## 10. 风险与未决问题

### 10.1 环境风险（按严重度排序）

| # | 风险 | 影响 | 缓解 |
| --- | --- | --- | --- |
| R1 | **非 ASCII 路径** `X:\AI\AI对话\我的世界模组开发\void-core` | Gradle 9 + NeoForm 解压/反编译（Vineflower/Zombie）在含中文路径下偶发 `MalformedInputException` / “路径不存在”；`gradle.properties` 里写中文注释会被 `Properties.load`(ISO-8859-1) 读成乱码导致解析失败 | ① `gradle.properties` / `build.gradle` **纯 ASCII、不写中文注释**；② 源码 UTF-8（`options.encoding = 'UTF-8'` + `-Dfile.encoding=UTF-8`）；③ **首个失败信号就切镜像目录**：`robocopy` 项目到 `%TEMP%\voidcore-build`（ASCII）后在那里 build，成功即回拷 `build/libs`。**不要**为了绕路径去改代码。 |
| R2 | 首次构建下载 NeoForm/NeoForge 依赖很慢（10–30 分钟，须 decompile） | `mc_gradle` 超时被杀 → 误判失败 | D 环首次 `build` 用 `timeoutMs = 1800000`（30 min），且 **先 `build` 再 `runClient`**；若被中断，直接重跑（Gradle 缓存会续）。不要在超时后立刻判定“构建失败”，先看 `build/` 里是否已有 `neoForm` 产物。 |
| R3 | 本机 `JAVA_HOME` = JDK 17（非 21） | 直接用 17 编译会 `invalid release 21` 或 moddev 报 “requires Java 21” | 靠 `java.toolchain.languageVersion = 21` + foojay 自动下载（网络可用）。**不要**手动改 `JAVA_HOME`，**不要**加 `sourceCompatibility=17` 之类降级。 |
| R4 | `runClient` 缺 AE2/GuideME → FML 直接拒载（我们的 toml 要求 ae2 required） | 开发期无法启动，容易误判“代码错” | 把 `appliedenergistics2-19.2.20.jar`（8.24 MB）与 `guideme-21.1.1.jar` 放进 `run/mods/`：<br>`https://repo1.maven.org/maven2/org/appliedenergistics/appliedenergistics2/19.2.20/appliedenergistics2-19.2.20.jar`<br>`https://repo1.maven.org/maven2/org/appliedenergistics/guideme/21.1.1/guideme-21.1.1.jar`（**后者的 group/artifact 路径 [UNVERIFIED]**，404 则到 Modrinth/CurseForge 下 GuideME 21.1.x） |
| R5 | Gradle wrapper 9.2.1 与 moddev 2.0.144 兼容性 | `UnknownPluginException` / `NoSuchMethodError` 在配置阶段 | 钉选值来自已核实的 1.21.1 线，正常应可用。若配置阶段炸：**唯一允许的调整**是把 wrapper 降到 8.14.3（`gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl`），并在 PLAN/README 记一行；不要改插件版本。 |
| R6 | AE2 `:api` classifier 只含 `appeng.api` | 若误用 `:api`，`AEBaseEntityBlock`/`AENetworkedBlockEntity`/`AppEngInternalInventory` 全部 “cannot find symbol” | 已定：**用完整 artifact**（无 classifier）。B 环检查 `build.gradle` 里**没有** `:api` 后缀。 |
| R7 | 未解析的 AE2 符号（`Actionable` 包名、`BlockPos.STREAM_CODEC`、`AEBaseEntityBlock.setBlockEntity` 泛型、`AEBaseBlock.codec()`） | 编译错误，需要试错 | 见 §10.3 的逐个 fallback；**禁止**为了编译通过去猜新 API（猜错会在运行期炸）。 |

### 10.2 玩法/数值风险

| # | 风险 | 缓解 |
| --- | --- | --- |
| R8 | 数值全“待调”，可能手感极差（升满要几千个物品） | 全部进 config（§5.3），D 环实机后用 `/reload` 调参；`contactGainPerUnit` 与 `bandwidth` 是主调节口径 |
| R9 | “不看输入量看速度”玩家可能理解不了 | ① GUI 明确显示“投料速度 / 带宽上限”两组数；② 每级升级文本解释；③ 满速时用粒子（`ParticleTypes.PORTAL`）做正反馈（M2） |
| R10 | 面板 `stillValid` 距离过严 → 走两步就关窗 | 已定：判 32 格（可配），不判 8 格（§7.3） |

### 10.3 必须在运行期确认的 UNVERIFIED 项（D 环清单）

| # | 待确认 | 若不符合的处理 |
| --- | --- | --- |
| U1 | AE2 是否已自动为 BE 注册 `IN_WORLD_GRID_NODE_HOST` capability | 报 “provider already registered” → 删除我们 `ModCapabilities` 里那一行；线缆仍连不上 → 保留我们的注册并检查 `be` 是否实现 `IInWorldGridNodeHost` |
| U2 | `AEBaseBlock`/`AEBaseEntityBlock` 是否已提供 `codec()` | 编译报抽象方法未实现 → 加 `simpleCodec(...)`（§6.1B） |
| U3 | `AEBaseEntityBlock#setBlockEntity` 泛型形态是否可直接传 `PowerCoreBlockEntity.class` | 若泛型推断失败 → 显式 `setBlockEntity((Class<PowerCoreBlockEntity>) ...)` 或改在 `PowerCoreBlock` 构造器里调用（注意注册顺序） |
| U4 | `appeng.api.config.Actionable` 的准确包名 | 编译错误时按 IDE 提示（大概率是 `appeng.api.config.Actionable`） |
| U5 | `BlockPos.STREAM_CODEC` / `ResourceKey.streamCodec(Registries.DIMENSION)` 是否存在 | 改用 `StreamCodec.composite(ByteBufCodecs.VAR_INT ×3 / ResourceLocation.STREAM_CODEC + fromNamespaceAndPath …)` 手写（逻辑不变） |
| U6 | `DeferredRegister.createDataComponents(...)` 是否存在于 21.1 | 用 §6.4 的保守写法 `DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MODID)` |
| U7 | `Level#invalidateCapabilities(BlockPos)` 的准确重载 | 若不存在，试 `level.invalidateCapabilities(pos)`（`ILevelExtension` 实现）或 `((ILevelExtension) level).invalidateCapabilities(pos)` |
| U8 | 1.21.1 配方 result 格式（`{"id":…}` vs `{"item":…}`） | 看 `run/logs/latest.log` 的 “Failed to parse recipe” 具体报错，二者只能留一个 |
| U9 | `guideme-21.1.1.jar` 在 Maven Central 的确切路径 | 404 → Modrinth/CurseForge 下载同名 jar |
| U10 | 极端情况下 `AEBaseEntityBlock` 的 `getDrops` 与我们的 loot table 叠加是否掉两份 | 若掉 2 份 → 删除 `data/voidcore/loot_table/blocks/power_core.json`，改由 `addAdditionalDrops` 只掉卡（AE 设备的通行做法） |

### 10.4 未决（用户可后置拍板，不阻塞 M1）

1. 仪式是否要求玩家手空、是否有成功率/失败惩罚（当前：无成功率、无惩罚）。
2. 投料是否“吃”所有物品（当前：所有物品 = 1 单位，富矿标签 ×5，默认空集）。
3. FE 换算比（当前 2 FE/AE，仅作默认）。
4. 是否要 Patchouli/GuideME 手册（当前不做；AE2 自带 GuideME，未来可挂）。
5. 显示名“Void Core / 虚空核心”是否保留。

---

## 11. 参考来源（URL + 核实日期）

| # | 主题 | 来源 | 核实日期 | 结论 / 更正 |
| --- | --- | --- | --- | --- |
| S1 | AE2 1.21.1 版本线与分支 | `https://github.com/AppliedEnergistics/Applied-Energistics-2`（分支 `neoforge/v19.2.20` 的 `gradle.properties`） | 2026-11-25 | `minecraft_version=1.21.1`、`neoforge_version=21.1.169`、`java_version=21`、`guideme_version=21.1.1`、`neoforge_version_range=[21.1.169,)` |
| S2 | AE2 Maven 产物 | `https://repo1.maven.org/maven2/org/appliedenergistics/appliedenergistics2/19.2.20/` | 2026-11-25 | `api.jar` 663 342 B、`sources.jar` 3 822 591 B、完整 jar 8 242 323 B、`javadoc.jar` 1 142 606 B，均 2026-11-18 02:10 |
| S3 | AE2 依赖写法（`:api` 语义） | AE2 仓库 `README.md` | 2026-11-25 | “`:api` classifier gives the API only; dropping it gives the whole mod”；Maven Central 可直接用 |
| S4 | 许可证 | `appeng/api/api/LICENSE`、`appeng/api/storage/MEStorage.java`（MIT 头）、`appeng/blockentity/misc/VibrationChamberBlockEntity.java`（LGPL-3.0-or-later 头） | 2026-11-25 | **API = MIT，实现 = LGPL** |
| S5 | 方块实体接入网格 | `appeng/blockentity/grid/AENetworkedBlockEntity.java`、`appeng/api/networking/IManagedGridNode.java`、`appeng/api/networking/GridHelper.java` | 2026-11-25 | 签名见 §6.1 |
| S6 | AE 方块基类 | `appeng/block/AEBaseEntityBlock.java`（全文） | 2026-11-25 | `setBlockEntity(...)` 必须调用；`newBlockEntity` 依赖 `blockEntityType`；`getTicker` 由注册时传入 |
| S7 | 能量注入 | `appeng/api/networking/energy/IEnergyService.java`、`IEnergySource.java`、`IPassiveEnergyGenerator.java`、`appeng/blockentity/misc/VibrationChamberBlockEntity.java` | 2026-11-25 | `injectPower(double, Actionable)` 返回余量；振动室走 `IGridTickable` + `injectPower`，**不**实现 `IPassiveEnergyGenerator` |
| S8 | 库存读写 | `appeng/api/networking/storage/IStorageService.java`、`appeng/api/storage/MEStorage.java`、`appeng/api/stacks/AEItemKey.java`、`appeng/api/storage/StorageHelper.java`、`appeng/api/networking/security/IActionSource.java` | 2026-11-25 | `MEStorage#extract` 忽略堆叠上限；`poweredExtraction` 会扣 AE 电（我们不用） |
| S9 | 能力定义 | `appeng/api/AECapabilities.java` | 2026-11-25 | `IN_WORLD_GRID_NODE_HOST = BlockCapability.createVoid(...)`、`ME_STORAGE = createSided(...)` |
| S10 | AE2 物品 id | `appeng/api/ids/AEItemIds.java` | 2026-11-25 | `ae2:fluix_crystal`、`ae2:charged_certus_quartz_crystal`、`ae2:calculation_processor`、`ae2:energy_card` 等 |
| S11 | NeoForge 能量 | NeoForge 21.1 javadoc：`IEnergyStorage` / `EnergyStorage` / `Capabilities.EnergyStorage.BLOCK` / `RegisterCapabilitiesEvent` | 2026-11-25 | 签名见 §6.5 |
| S12 | 能力缓存失效 | NeoForge javadoc（`ILevelExtension.invalidateCapabilities` 警告原文） | 2026-11-25 | 动态开关能力必须调用，否则相邻机器拿到旧缓存 |
| S13 | 数据组件 | `https://docs.neoforged.net/docs/items/datacomponents` | 2026-11-25 | `persistent`/`networkSynchronized` 至少其一，否则 NPE；组件值需实现 equals/hashCode |
| S14 | **技能参考文件的过时条目（更正）** | `C:\Users\X3259\.dsh\profiles\web\node_modules\minecraft-dev\assets\skills\minecraft-major-mods\references\api\mods-modern.md` | 2026-11-25 | 该文件写作 “**AE2 1.21.1 = 16.x**”——**已过时/错误**。实测 1.21.1 线为 **19.2.x**（最新 19.2.20，2026-11-18）。本文档与实现**一律以 19.2.x 为准**；若后续子代理再次读到该文件，以本节为准。 |

---

## 附：假设清单（模糊处由 A 环定稿，用户可后改）

| # | 假设 | 影响面 |
| --- | --- | --- |
| A1 | 显示名 Void Core / 虚空核心；mod_id `voidcore`、包 `dev.voidcore`、项目名 `void-core` | 全部注册 id |
| A2 | 本项目许可证 MIT | `LICENSE` / toml |
| A3 | 「虚空核心」为**方块 + BlockItem 双形态**（可放置展示、也是合成材料） | §4 注册表 |
| A4 | 仪式判定：左键黑曜石（`pos`）+ `pos.below(2)` 基岩 + `pos.below()` 单格内 6 种掉落物各 1；成功则黑曜石消失并弹出虚空核心掉落物，材料各消耗 1（2026-11-26 按用户指示改为 Flux Networks 三层压缩式） | §5.1 |
| A5 | 面板支付优先 ME 网络、失败回退背包；任一项不足则整体不升级 | §6.3 |
| A6 | 升级不可退款、不可降级；等级只增 | §5.5 |
| A7 | FE 换算 `2 FE = 1 AE`（AE2 能量接受器惯例，仅默认值） | §5.7 |
| A8 | M3/M4（多方块/白洞/破基岩）不在 C 环交付范围，仅预留接口 | §5.8、§9 S10 |
| A9 | 不引入第三方库（无 GeckoLib/Jade/Curios/Patchouli）；GUI 用原版绘制 | 全局 |
| A10 | 兼容卡只有 1 个卡槽，且不通过 `ItemHandler` capability 暴露 | §5.7 |
