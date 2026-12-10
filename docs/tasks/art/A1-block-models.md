# A1 — 方块模型几何重做

> **状态**：⬜ 未开始 ｜ **工作量**：大 ｜ **依赖**：无
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径，不需要全盘调查项目。

---

## 一句话目标

17 个方块从「原版通用立方体」改成有辨识度的自定义几何模型，让玩家能一眼看出这是什么。

---

## 现状（实测）

22 个方块**全部**使用原版通用立方体模型：

- 20 个用 `"parent": "minecraft:block/block"`
- 2 个用 `"parent": "minecraft:block/cube_all"`

后果：发电核心、三套多方块结构、虚空 TNT 长得都像普通方块，玩家无法从外观区分。

---

## ⚠️ 先看清楚：哪 5 个不能动

**中央球体的 5 个方块是用户明确裁决过的设计，不是占位。不要重做它们。**

| 中文名 | id | 用户裁决（2026-12-05 原话） |
|---|---|---|
| 虚空晶格 | `void_lattice` | 「球体的线就是简单用方块拼出来的，懂吗？**纯色方块**！」贴图颜色数必须 = 1 |
| 虚空界膜 | `void_membrane` | 「界膜**半透明**就行」纯色 + alpha 140 |
| 虚空穹片 | `void_dome_panel` | 「其它可以**带装饰**啊，你乱想什么？」四圈结构 + 铆钉 + 矿粒，颜色数 5-6 |
| 虚空稳定器 | `void_stabilizer` | 带装饰：夹持槽 + 螺栓 + 六角锚定座，颜色数 7 |
| 虚空汇流节点 | `void_convergence_node` | 带装饰：偏心晶体核，7 色全蓝冷调，**不用紫色** |

**核心判据（用户原话）**：「球体的线就是简单用方块拼出来的」——金线由**方块位置**排出（913 个方块的布局），不是靠单个方块做方向造型。

**另外两条禁止**：
- **不要引入自动连接**（multipart + 邻接属性那种自动长边框的做法，与阶段 1 要求冲突，已明确不采用）
- **纠正要局部化**：用户说晶格纯色，就只改晶格；把稳定器/节点/穹片一并改纯色会被驳回

---

## 要重做的 17 个

### 第一批：核心设备（玩家最常接触，优先）

| 中文名 | id | 现状 | 改造方向 |
|---|---|---|---|
| **虚空核心** | `power_core` | 有 **5 张专属贴图**（top/side/bottom/vents/vortex）却塞在普通 cube 里 | 带凹陷、通风口、中心漩涡的多层模型。**好料别浪费** |
| **虚空元件工作台** | `void_component_workbench` | 2 张贴图（top/side），cube | 工作台形态：台面 + 支腿 |
| 虚空 TNT | `void_tnt` | 4 张贴图（top/side + armed 变体） | 检查与 `void_tnt_armed` 的一致性 |

### 第二批：物质转换环（7 个，成组设计）

| 中文名 | id | 设计要点 |
|---|---|---|
| 物质转换环控制器 | `matter_conversion_controller` | 有 `_case` / `_front` 两张贴图，应体现控制面板 |
| 物质转换环轨 | `matter_conversion_rail` | **方向性**，需在 blockstate 声明 `facing` 变体 |
| 物质转换线圈 | `matter_conversion_coil` | 有 `_end` 贴图，应体现绕线 |
| 物质转换透镜 | `matter_conversion_lens` | 有 `_frame` / `_glass` 两张，玻璃部分应半透明 |
| 转换汇流节点 | `matter_conversion_junction` | 汇流处，应有连接感 |
| 轨道锚座 | `matter_conversion_anchor` | 锚定件，应比其它件更「实」 |
| 物质转换环衬板 | `matter_conversion_infill` | 衬板，应最扁平 |

### 第三批：虚境编织环（6 个，成组设计）

| 中文名 | id | 设计要点 |
|---|---|---|
| 虚境编织环控制器 | `void_weaving_controller` | 有 `_hardware_case` / `_hardware_trim` 贴图 |
| 虚境编织框架 | `void_weaving_frame` | 框架，应最轻 |
| 虚境编织线束 | `void_weaving_filament` | 有 `_end` 贴图，当前是 `cube_column`，应体现线束走向 |
| 虚境编织耦合器 | `void_weaving_coupler` | 耦合件 |
| 虚境相位校准器 | `void_weaving_phase_aligner` | 有 `_ceramic` 贴图，应体现校准刻度 |

### 第四批：特效方块（2 个，玩家不放置）

| 中文名 | id | 说明 |
|---|---|---|
| 虚空斩波 | `void_slash` | 3 帧模型 `void_slash_0/1/2`，应是半透明刀光 |
| 虚空 | `void_space` | 已有自定义 `void_space_rims`，检查是否达标 |

---

## 必读文件

```
src/main/resources/assets/voidcore/models/block/        全部 26 个 json
src/main/resources/assets/voidcore/blockstates/         全部 22 个 json
src/main/java/dev/voidcore/registry/ModBlocks.java      方块注册与属性
src/main/java/dev/voidcore/structure/StructureBlueprint.java   哪些方块参与结构判定
src/main/java/dev/voidcore/client/VoidPalette.java      七色调色板
```

---

## 技术要求

1. 多面不同贴图用 `"textures"` 分别指定 `up`/`down`/`north`/`south`/`east`/`west`
2. 方向性方块（如 `matter_conversion_rail`）必须在 blockstate 里声明 `facing` 变体
3. 半透明方块必须**两处都写**：
   - Java 侧继承 `TransparentBlock`（管遮挡剔除）
   - 模型 json 里 `"render_type": "minecraft:translucent"`（管渲染层）
   - **只做前者 → 渲染成不透明实心块**
4. **不要引入新的贴图文件名**，除非同时在 `tools/gen_textures.py` 里加生成逻辑
5. **不要改那 5 个中央球体方块的模型**

---

## 验收标准

- [ ] 进游戏放置每个方块，能从外观区分它是什么
- [ ] 同一套多方块（转换环 7 个 / 编织环 6 个）放在一起时，视觉上属于同一组
- [ ] `power_core` 的 5 张专属贴图全部用上，不再是六面同图
- [ ] 中央球体那 5 个方块**外观未变**
- [ ] `mc_gradle build` 通过
- [ ] 启动日志无缺失贴图警告

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| blockstate 不能凭空造变体 | 写不存在的属性会抛 `Unknown blockstate property`，整条变体被跳过 |
| 半透明只写一处 | 只继承 `TransparentBlock` 不写 `render_type` → 渲染成不透明 |
| 界膜 translucent 无逐面深度排序 | 实机可能自穿插，只能开客户端看（这是已知限制，不是本次要解决的） |
