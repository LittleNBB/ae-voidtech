# 美术任务卡索引（2026-12-10）

> **给新会话的 agent**：这是一组**自包含**的美术任务卡。每张卡写清了「读什么、现状是什么、改成什么、怎么验收」。
> **不需要重新全盘调查项目**，只读卡片指定的文件即可开工。
>
> **任务粒度**：一张卡 = 一次会话能完成并验收的单元。

---

## 使用方式

1. 选一张卡（建议按下方「执行顺序」）
2. 只读该卡「必读文件」列出的路径
3. 按「改造要求」做
4. 按「验收标准」检查
5. 完成后更新本索引的状态表

---

## 全局约束（所有美术任务共用，必读一次）

| 约束 | 内容 |
|---|---|
| 项目根 | `X:\AI\AI对话\我的世界模组开发\void-core` |
| MC 版本 | 1.21.1 / NeoForge 21.1.249 |
| 贴图规格 | 方块 16×16（`power_core` 系列例外，是 32×32 高清）；物品 16×16；装甲层 64×32 |
| 色彩规范 | AE2 七色调色板，见 `client/VoidPalette.java`。**不要引入新色** |
| 渲染层 | 半透明方块必须在模型里声明 `"render_type": "minecraft:translucent"` |
| 构建 | 用 `mc_gradle` 工具（`task=build`），**不要** shell 里直接跑 gradlew |
| 隔离 | 在 worktree 分支开发，不直接改 main（用户明确要求） |
| 提交语言 | 中文 |

---

## 任务卡清单

| # | 任务 | 状态 | 工作量 | 依赖 |
|---|---|---|---|---|
| A1 | 方块模型几何重做（23 个占位） | ⬜ 未开始 | 大 | 无 |
| A2 | 方块贴图精修 | ⬜ 未开始 | 中 | A1 后更好 |
| A3 | 物品图标重做（15 张） | ⬜ 未开始 | 中 | 无 |
| A4 | 装甲贴图（4 件甲 + 4 模块） | ⬜ 未开始 | 中 | 无 |
| A5 | 手杖与插件图标（4 张） | ⬜ 未开始 | 小 | 无 |
| A6 | GUI 面板视觉统一 | ⬜ 未开始 | 中 | 无 |
| A7 | 粒子与动画特效 | ⬜ 未开始 | 中 | 无 |
| A8 | 音效接入 | ⬜ 未开始 | 小 | 无 |

**建议执行顺序**：A3 → A5 → A4 → A1 → A2 → A6 → A8 → A7

理由：A3/A5/A4 是纯贴图，风险低、见效快、不改代码；A1 要改模型 JSON 和可能改方块注册，风险高；A6/A7 要碰渲染代码。

---

# A1 — 方块模型几何重做

## 现状

**23 个方块模型全部是原版通用立方体占位**，只是换了贴图：

- 20 个用 `"parent": "minecraft:block/block"`（六面同贴图的 cube）
- 3 个用 `"parent": "minecraft:block/cube_all"`
- 只有 2 个是自定义几何：`void_space_rims`、`void_tnt_armed`

这意味着：发电核心、三套多方块结构、虚空 TNT、手杖斩击特效**长得都像普通方块**，玩家无法从外观区分它们。

## 必读文件

```
src/main/resources/assets/voidcore/models/block/    （全部 26 个 json）
src/main/resources/assets/voidcore/blockstates/     （全部 22 个 json）
src/main/java/dev/voidcore/registry/ModBlocks.java  （方块注册与属性）
src/main/java/dev/voidcore/structure/StructureBlueprint.java  （哪些方块参与结构判定）
```

## 改造要求

按「视觉重要性」分批，不要一次全做：

**第一批（玩家最先看到，优先）**
1. `power_core` — 发电核心，已有 5 张专属贴图（`power_core_top/side/bottom/vents/vortex`），但模型还是 cube。应做成带凹陷、通风口、中心漩涡的多层模型
2. `void_component_workbench` — 元件工作台，玩家高频交互，应有工作台形态（台面 + 支腿）
3. `void_terminal` — 终端，是 Part 不是方块，但外观要像 AE 设备

**第二批（多方块结构件，成组设计）**

三套结构共 18 个方块，应按「同一套视觉语言」设计，让玩家一眼看出它们属于同一个结构：

| 结构 | 方块 | 设计要点 |
|---|---|---|
| 中央球体 | 5 个（`void_dome_panel` / `void_membrane` / `void_lattice` / `void_stabilizer` / `void_convergence_node`） | 球面件，需要曲面感；`membrane` 已声明 translucent |
| 物质转换环 | 7 个（`matter_conversion_*`） | 环状轨道件，`rail`/`coil`/`lens` 应有方向性 |
| 虚空编织环 | 6 个（`void_weaving_*`） | 编织机械，`filament`/`coupler`/`frame` 应体现「编织」感 |

**第三批（特效与特殊）**

- `void_slash_0/1/2` — 手杖斩击的三帧特效，应做成半透明刀光
- `void_tnt` / `void_tnt_armed` — 已有 armed 变体，检查一致性
- `void_space` / `void_space_rims` — 虚空空间，已有自定义几何，检查是否达标

## 技术要求

- 多面不同贴图用 `"textures"` 分别指定 `up`/`down`/`north`/`south`/`east`/`west`
- 方向性方块（如 `matter_conversion_rail`）必须在 blockstate 里声明 `facing` 变体
- 半透明方块加 `"render_type": "minecraft:translucent"`
- **不要引入新的贴图文件名**，除非同时在 `gen_textures.py` 里加生成逻辑（保持可重建）

## 验收标准

- [ ] 进游戏放置每个方块，能从外观区分它是什么
- [ ] 同一套多方块的方块放在一起时，视觉上属于同一组
- [ ] `mc_gradle build` 通过
- [ ] 无缺失贴图警告（看启动日志）

---

# A2 — 方块贴图精修

## 现状

43 张 `block/` 贴图，其中 **9 张由 `tools/gen_textures.py` 程序化生成**（几何图形 + 七色调色板，规范自检覆盖率），其余 34 张来源不明（可能是手绘或更早的生成脚本）。

**问题**：程序化生成的贴图是「几何色块」风格，和手绘贴图风格不统一。

## 必读文件

```
tools/gen_textures.py                              （生成器，含规范自检）
src/main/resources/assets/voidcore/textures/block/ （43 张 png）
src/main/java/dev/voidcore/client/VoidPalette.java （七色调色板定义）
docs/design/UI_SPEC.md                             （视觉规范，若仍有效）
```

## 改造要求

1. 先跑 `python tools/gen_textures.py` 看当前生成结果与自检报告
2. 统计哪些贴图**不在**生成器清单里（这 34 张是「孤儿」，需要决定：纳入生成器 or 保留手绘）
3. 统一风格：要么全部程序化，要么全部手绘。**混用是当前最大的视觉问题**

## 验收标准

- [ ] 所有 `block/` 贴图风格统一
- [ ] 生成器能重建的贴图比例 ≥ 80%
- [ ] `python tools/gen_textures.py` 自检全过
- [ ] 渲染预览图确认（`python tools/render_texture_preview.py`）

---

# A3 — 物品图标重做

## 现状

15 张 `item/` 贴图。**这是风险最低、见效最快的任务。**

其中：
- `void_core.png` 是 **16×128**（异常尺寸，可能是多帧或错误）
- 其余 14 张是 16×16

**关键问题**：35 个注册物品里，只有 15 个有自己的图标。其余 20 个物品（主要是方块物品，用方块模型渲染）没问题，但要确认没有物品回退到「紫黑缺失贴图」。

## 必读文件

```
src/main/resources/assets/voidcore/textures/item/   （15 张 png）
src/main/resources/assets/voidcore/models/item/     （全部物品模型 json）
src/main/java/dev/voidcore/registry/ModItems.java   （35 个物品注册）
```

## 改造要求

1. **先查 `void_core.png` 的 16×128 是不是 bug** —— 正常物品图标是 16×16
2. 检查每个 `models/item/*.json` 是否引用了存在的贴图
3. 重做 15 张图标的视觉质量（当前是程序化生成的「裸物品」风格）
4. 装甲 4 件 + 模块 4 个 + 手杖插件 3 个的图标应体现功能差异（现在可能长得差不多）

## 验收标准

- [ ] 创造页里 35 个物品全部有图标，无紫黑方块
- [ ] 4 件甲、4 个模块、3 个插件彼此可区分
- [ ] `void_core.png` 尺寸正常（16×16）或确认为有意设计

---

# A4 — 装甲贴图

## 现状

- **只有 2 张装甲层贴图**：`models/armor/void_armor_layer_1.png`、`layer_2.png`（64×32）
- 要覆盖 **4 件甲**（头盔/胸甲/护腿/靴子）—— 这是 MC 装甲层的标准做法（layer_1 = 上身，layer_2 = 下身），所以 2 张够用
- **但 4 个模块物品**（`void_portal_module` / `void_phase_module` / `void_erosion_module` / `void_siphon_module`）各有 `item/` 图标，需检查质量

## 必读文件

```
src/main/resources/assets/voidcore/textures/models/armor/   （2 张 png）
src/main/resources/assets/voidcore/textures/item/           （4 张模块图标）
src/main/java/dev/voidcore/registry/ModArmorMaterials.java  （材质定义，当前数值全 0）
src/main/java/dev/voidcore/armor/VoidArmorModule.java       （4 个模块的枚举定义）
```

## 改造要求

1. 重绘装甲层贴图，体现「虚空」主题（当前是程序化色块）
2. 4 个模块图标要能一眼区分：
   - `portal` 传送门 — 门/裂隙意象
   - `phase` 相位 — 半透明/穿透意象
   - `erosion` 侵蚀 — 腐蚀/扩散意象
   - `siphon` 汲取 — 吸收/流动意象
3. **注意**：`ModArmorMaterials.java:61-64` 的防御值全 0。这是**数值问题不是美术问题**，本任务不动它，但要在报告里提一句

## 验收标准

- [ ] 穿上四件甲后，人物外观有虚空质感
- [ ] 4 个模块图标在物品栏里可区分
- [ ] 装甲层贴图无错位（layer_1 覆盖上身，layer_2 覆盖腿部）

---

# A5 — 手杖与插件图标

## 现状

- `void_wand.png` — 手杖本体
- `void_wand_plugin_range.png` / `_freeze.png` / `_damage.png` — 3 个插件

共 4 张，工作量最小。

## 必读文件

```
src/main/resources/assets/voidcore/textures/item/void_wand*.png  （4 张）
src/main/java/dev/voidcore/wand/VoidWandPlugins.java             （3 个插件定义）
src/main/java/dev/voidcore/wand/VoidSlashService.java            （斩波效果）
```

## 改造要求

1. 手杖本体要像「法杖」而不是普通物品
2. 3 个插件图标体现差异：`range`（射程）/ `freeze`（冻结）/ `damage`（伤害）

## 验收标准

- [ ] 手杖拿在手里有辨识度
- [ ] 3 个插件图标可区分

---

# A6 — GUI 面板视觉统一

## 现状

GUI 类分布在 `client/`（19 文件）和 `menu/`（7 文件）。已知：
- 核心面板 `PowerCoreScreen` — 176×260，按 AE2 真实布局重做过
- 升级终端 `VoidTerminal` — Part 形态
- 升级树 `UpgradeTreeScreen` — 143 节点，缩放范围 0.12~某值
- 队列抽屉 `QueuePanel` + `QueuePanelGeometry`

**已知问题**：项目里没有 GUI 贴图（`textures/gui/` 不存在），所有界面都是代码 `fill()` 绘制。

## 必读文件

```
src/main/java/dev/voidcore/client/PowerCoreScreen.java
src/main/java/dev/voidcore/client/UpgradeTreeScreen.java
src/main/java/dev/voidcore/upgrade/client/QueuePanel.java
src/main/java/dev/voidcore/upgrade/client/QueuePanelGeometry.java
src/main/java/dev/voidcore/client/VoidPalette.java
docs/design/UI_LAYOUT_CONTRACT.md   （布局契约，数值来自 AE2 源码）
```

## 改造要求

1. 先确认「代码绘制」是有意设计还是待改 —— 如果是前者，任务是**统一视觉语言**而非换贴图
2. 检查三套界面（核心/终端/队列）的边框、圆角、间距是否一致
3. 升级树 143 节点在缩放 0.12 时是否还能看清 —— 可能需要 LOD

## 验收标准

- [ ] 三个界面风格统一
- [ ] 升级树在最小缩放下仍可用
- [ ] 中英文案切换不溢出

---

# A7 — 粒子与动画特效

## 现状

- 侵蚀领域有粒子（`VoidErosionPulse`）
- 手杖斩波有特效（`void_slash_0/1/2` 三帧）
- **其余行为完全没有粒子**：吞噬、发电、升级、传送

## 必读文件

```
src/main/java/dev/voidcore/armor/VoidErosionPulse.java   （现有粒子实现，参考）
src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java  （吞噬/发电逻辑）
src/main/java/dev/voidcore/wand/VoidSlashService.java    （斩波特效）
src/main/resources/assets/voidcore/textures/block/void_slash.png
```

## 改造要求

按「四类反馈触发器」补齐：

| 触发器 | 现状 | 应有表现 |
|---|---|---|
| 吞噬物品 | 无 | 物品被吸入的粒子流 |
| 里程碑达成 | 无 | 核心脉冲/光环 |
| 升级完成 | 无 | 终端节点闪光 |
| 传送门使用 | 有雾但无粒子 | 传送瞬间的粒子爆发 |

## 验收标准

- [ ] 四类触发都有可见反馈
- [ ] 粒子不影响帧率（大量粒子时测试）

---

# A8 — 音效接入

## 现状

- **`assets/voidcore/sounds.json` 不存在** —— 没有注册任何自定义音效
- `playSound` 调用 8 处，全部用原版音效（`SoundEvents.ARMOR_EQUIP_GENERIC` 等）

## 必读文件

```
src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java  （发电/吞噬，找 playSound）
src/main/java/dev/voidcore/GenesisHandler.java                    （核心合成音效）
src/main/java/dev/voidcore/armor/VoidArmorEvents.java
src/main/resources/assets/voidcore/                        （确认无 sounds.json）
```

## 改造要求

1. 建 `sounds.json`，注册自定义音效
2. 至少覆盖：吞噬、发电启动、升级完成、传送门开启、侵蚀展开
3. 音效文件放 `assets/voidcore/sounds/`

## 验收标准

- [ ] `sounds.json` 存在且格式正确
- [ ] 5 类行为有自定义音效
- [ ] 音量平衡（不刺耳、不盖过原版）

---

## 状态更新记录

| 日期 | 变更 |
|---|---|
| 2026-12-10 | 建立任务卡索引，8 张卡 |
