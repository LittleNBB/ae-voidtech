# 中央球体结构方块注册审计报告（阶段 1）
> **时效：D 历史快照（部分已被超越）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 记录 2026-12-04 阶段 1 的 5 个方块。**实际已注册 18 个**（后续加了转换环 6 + 衬板 1 + 编织环 5）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


- 日期：2026-12-04
- 范围：**阶段 1 —— 五种结构方块的注册、资源与占位贴图**
- 基线提交：`d1c3a79` 之后的「变更(物种)：void_core 由方块改为材料物品」
- 结论：**完成**。`mc_gradle build` 通过，1020 个测试全绿，注册审计通过。**未做实机验证**（见 §8）。

---

## 0. 先读这一节：与任务书假设相反的一处事实

任务书第 2.1 节写「虚空核心（已有方块）……检查项目现有 `void_core` 注册和 BlockEntity 实现」。
**代码事实与此不同**，必须先纠正，否则第 1 项会做错：

| 名字 | 实际现状 | 证据 |
|---|---|---|
| `voidcore:void_core` | **材料物品**，显示名「虚空结晶」，无方块形态、无 BlockEntity | `ModItems.java:93-94`；`ModBlocks.java:16-24` 记录了方块形态的删除 |
| `voidcore:power_core` | **核心方块**，显示名「虚空核心」，`AEBaseEntityBlock<PowerCoreBlockEntity>`，承载 BE / ME 网格 / GUI | `ModBlocks.java:43-47`、`ModBlockEntities.java:19-22` |

因此本轮**没有新建核心**，`power_core` 的注册 id、BlockEntity、能力、菜单、战利品表、配方**一行未改**。
任务书「不得重复注册一个新的虚空核心」「保持现有 void_core 注册 ID 和存档兼容」两条自动满足 ——
而且比预期更强：真正的核心根本没被触碰。

---

## 1. 新增与修改的文件清单

### 新增（29 个文件）

| 类别 | 文件 | 行数/大小 |
|---|---|---|
| Java 方块类 | `src/main/java/dev/voidcore/block/VoidMembraneBlock.java` | 56 行 |
| Java 测试 | `src/test/java/dev/voidcore/block/StructureBlockResourceContractTest.java` | 267 行 |
| BlockState × 5 | `assets/voidcore/blockstates/void_{dome_panel,membrane,lattice,stabilizer,convergence_node}.json` | 各 85-94 B |
| Block 模型 × 5 | `assets/voidcore/models/block/void_*.json` | 各 105-148 B |
| Item 模型 × 5 | `assets/voidcore/models/item/void_*.json` | 各 46-55 B |
| 战利品表 × 5 | `data/voidcore/loot_table/blocks/void_*.json` | 各 334-343 B |
| 占位贴图 × 5 | `assets/voidcore/textures/block/void_*.png` | 各 16×16 |
| 预览图 | `docs/images/blocks/placeholder-blocks.png` | 900×640 |

### 修改（8 个文件）

| 文件 | 改动 |
|---|---|
| `registry/ModBlocks.java` | + 5 个方块注册、2 个私有属性工厂、2 个数值常量 |
| `registry/ModItems.java` | + 5 个 `BlockItem` 注册 |
| `registry/ModCreativeTabs.java` | + 5 个 `output.accept`，类注释 4 项 → 9 项 |
| `assets/voidcore/lang/zh_cn.json` | + 5 个 `block.voidcore.*` |
| `assets/voidcore/lang/en_us.json` | + 5 个 `block.voidcore.*` |
| `data/minecraft/tags/block/mineable/pickaxe.json` | `values` + 5 个 id（保留 `replace: false` 与 `power_core`） |
| `tools/gen_textures.py` | + 5 个贴图生成函数、2 个断言函数；**移除**会回写已删 `block/void_core.png` 的一行 |
| `tools/render_texture_preview.py` | + 结构方块预览图；移除已删 `block/void_core.png` 的条目 |

### 附带修复（不属于本任务范围，但必须改）

`tools/gen_textures.py` 原本每次都重新生成 `block/void_core.png` ——
那是上一轮物种变更删掉的**方块贴图**。只要跑一次脚本，git 工作区就凭空多出一个已删除文件。
本轮已删除该行并加注释说明原因，否则每次生成贴图都会把这次删除撤销掉。

---

## 2. 六种方块的注册 ID

| 方块 | 注册 ID | 类型 | 本轮 |
|---|---|---|---|
| 虚空核心 | `voidcore:power_core` | `PowerCoreBlock`（功能方块，带 BE） | **未改动** |
| 虚空穹片 | `voidcore:void_dome_panel` | `Block` | 新增 |
| 虚空界膜 | `voidcore:void_membrane` | `VoidMembraneBlock extends TransparentBlock` | 新增 |
| 虚空晶格 | `voidcore:void_lattice` | `Block` | 新增 |
| 虚空稳定器 | `voidcore:void_stabilizer` | `Block` | 新增 |
| 虚空汇流节点 | `voidcore:void_convergence_node` | `Block` | 新增 |

任务书的建议 id 全部采纳，一字未改。命名空间固定 `voidcore:`（与模组 modId 一致）。

---

## 3. Block 与 BlockItem 注册状态

| 方块 | Block | BlockItem | 创造页 |
|---|---|---|---|
| `void_dome_panel` | ✅ | ✅ `VOID_DOME_PANEL` | ✅ |
| `void_membrane` | ✅ | ✅ `VOID_MEMBRANE` | ✅ |
| `void_lattice` | ✅ | ✅ `VOID_LATTICE` | ✅ |
| `void_stabilizer` | ✅ | ✅ `VOID_STABILIZER` | ✅ |
| `void_convergence_node` | ✅ | ✅ `VOID_CONVERGENCE_NODE` | ✅ |

**5/5 Block 与 5/5 BlockItem 全部注册**，且全部进入 `voidcore:main` 创造页
（位置：`power_core` 之后、兼容卡与终端之前，方块聚在一起）。

注册审计实测条目数（`tools/registry_order_audit.py`）：

```
ModBlocks          REGISTER:BLOCK                条目  6  已挂载   （power_core + 5）
ModItems           REGISTER:ITEM                 条目  9  已挂载   （原 4 + 5）
ModBlockEntities   REGISTER:BLOCK_ENTITY_TYPE    条目  1  已挂载   （未变）
结果: 通过
```

---

## 4. 语言键完整性

中英各 5 个 `block.voidcore.<id>`，**10/10 齐全**：

| key | 中文 | 英文 |
|---|---|---|
| `block.voidcore.void_dome_panel` | 虚空穹片 | Void Dome Panel |
| `block.voidcore.void_membrane` | 虚空界膜 | Void Membrane |
| `block.voidcore.void_lattice` | 虚空晶格 | Void Lattice |
| `block.voidcore.void_stabilizer` | 虚空稳定器 | Void Stabilizer |
| `block.voidcore.void_convergence_node` | 虚空汇流节点 | Void Convergence Node |

**为什么不写 `item.voidcore.<id>`**：`BlockItem#getDescriptionId()` 直接委托方块的
descriptionId（`BlockItem.java:186-187`），所以方块物品的显示名只认 `block.*` 这一份。
多写一份 `item.*` 不但没用，还会在方块的 `block.*` 改动后变成两个不一致的显示名。

中英两份 lang 的 key 集合仍完全一致（各 367 + 5 = 372 条），未有单边遗漏。

---

## 5. BlockState / 模型 / 战利品表的完整性

| 方块 | BlockState | Block 模型 | Item 模型 | 战利品表 | pickaxe 标签 |
|---|---|---|---|---|---|
| `void_dome_panel` | ✅ | ✅ `cube_all` | ✅ parent 方块模型 | ✅ | ✅ |
| `void_membrane` | ✅ | ✅ `cube_all` + `render_type: translucent` | ✅ | ✅ | ✅ |
| `void_lattice` | ✅ | ✅ `cube_all` | ✅ | ✅ | ✅ |
| `void_stabilizer` | ✅ | ✅ `cube_all` | ✅ | ✅ | ✅ |
| `void_convergence_node` | ✅ | ✅ `cube_all` | ✅ | ✅ | ✅ |

**25/25 资源文件齐全**，26 个 JSON（含 pickaxe 标签与两份 lang）全部通过 `json.load` 解析。

### 5.1 界膜的透明实现

两层分工，缺一不可：

1. **遮挡语义**在 Java：`VoidMembraneBlock extends TransparentBlock`，继承
   `HalfTransparentBlock#skipRendering`，相邻同种方块不叠面；
   属性再加 `noOcclusion()` + `isSuffocating(false)` + `isViewBlocking(false)`，与 `Blocks.GLASS` 一致。
2. **渲染层**在模型 JSON：`"render_type": "minecraft:translucent"`。
   NeoForge 在 `ExtendedBlockModelDeserializer.java:66` 读这个字段，
   `minecraft:translucent` 是 `NamedRenderTypeManager` 预注册的内置名之一。

只做第 1 步会渲染成不透明实心块；只做第 2 步会出现相邻膜块叠色。
契约测试里的 `membraneDeclaresTranslucentRenderType` 同时锁住两条。

### 5.2 挖掘链必须两处都对

用户裁决「必须镐才掉落」。这条由**两处配合**实现：

- `.requiresCorrectToolForDrops()` —— 声明「需要正确工具」（`BlockBehaviour.Properties:1210`）；
- `mineable/pickaxe` 标签 —— 定义「哪种工具算正确」。镐的掉落判定走
  `Tool.Rule.minesAndDrops(BlockTags.MINEABLE_WITH_PICKAXE, speed)`
  （`PickaxeItem.java:9`、`Tool.java:50-63`）。

**缺任一处，方块挖得动但永远不掉落，且游戏里不会有任何报错。**
契约测试 `allInPickaxeTag` 专门锁这一条。

---

## 6. 是否创建了不必要的 BlockEntity

**没有。新增 BlockEntity 数量 = 0。**

`ModBlockEntities.java` 未改动，仍只有 `power_core` 一个条目。
契约测试 `noBlockEntityCreated` 断言该文件里不出现这五个 id，
防止将来有人「顺手」给结构方块加 BE（任务书第四节明令禁止）。

五个方块都是 `Block` / `TransparentBlock` 子类，没有每 tick 状态、不参与保存。

---

## 7. 对原有虚空核心功能与存档兼容性的影响

### 7.1 零影响项

| 项目 | 状态 |
|---|---|
| `power_core` 注册 id | 未改 |
| `PowerCoreBlock` 类 | 未改 |
| `PowerCoreBlockEntity` | 未改（仍有独立单测 30+ 项在跑） |
| `ModBlockEntities.POWER_CORE` | 未改 |
| `ModMenus.POWER_CORE` / `PowerCoreMenu` | 未改 |
| `ModCapabilities` 五处能力注册 | 未改 |
| `data/voidcore/loot_table/blocks/power_core.json` | 未改 |
| `data/voidcore/recipe/power_core.json` | 未改 |
| `ModDataComponents.CORE_LINK` | 未改 |
| `mineable/pickaxe` 中的 `power_core` | 保留（只追加，未替换） |

### 7.2 存档兼容性论证

1. **无注册 id 变更** —— 旧存档里所有方块与物品的 id 仍能解析到同一类型。
2. **无 BlockEntity 类型变更** —— `power_core` 的 BE 类型 key 未变，已有机器读出后状态完整。
3. **无数据组件变更** —— `CORE_LINK` 结构未动，背包里已绑定的终端继续可用。
4. **纯增量** —— 本轮只往注册表**追加** 5 个新 id，不重命名、不删除任何既有 id。
5. **唯一的删除发生在上一轮**（`void_core` 方块形态），已随基线提交入库并记录破坏性说明；
   本轮不再引入新的破坏性变更。

### 7.3 一个已发现并修复的隐患

`tools/gen_textures.py` 原本无条件重生成 `block/void_core.png`。
如果不管，任何人跑一次贴图脚本就会让上一轮的删除「复活」成一个未跟踪文件，
下次 `git add -A` 就会把删掉的方块贴图又加回去，形成幽灵资源。
已修（见 §1「附带修复」）。

---

## 8. 构建与测试结果，以及验证分级

### 8.1 构建（级别 A：**已做**）

```
mc_gradle task=build
BUILD SUCCESSFUL in 19s
7 actionable tasks: 6 executed, 1 up-to-date
ISOLATION scanned=231 violations=0
```

产物：`build/libs/voidcore-0.1.0.jar`

### 8.2 测试（级别 B：**已做**）

| 指标 | 数值 |
|---|---|
| 测试类文件 | 259 |
| 总用例 | **1020** |
| 失败 | **0** |
| 跳过 | 1（既有，与本轮无关） |

新增的 8 个契约测试全部通过：

```
中央球体结构方块资源契约 > 五个结构方块在 ModBlocks 各注册一次；核心仍只有一个，未重复注册  PASSED
中央球体结构方块资源契约 > 每个方块的四类资源文件都在                                    PASSED
中央球体结构方块资源契约 > 五个方块都在 mineable/pickaxe 里                              PASSED
中央球体结构方块资源契约 > 五个方块的中英语言键都齐全                                    PASSED
中央球体结构方块资源契约 > 五个 BlockItem 各注册一次，且都在创造模式物品栏里              PASSED
中央球体结构方块资源契约 > 没给结构方块建 BlockEntity                                    PASSED
中央球体结构方块资源契约 > 界膜模型声明 translucent 渲染层，其余四个走默认                PASSED
中央球体结构方块资源契约 > 五个 block 模型引用的贴图都存在                               PASSED
```

### 8.3 注册结构审计（级别 C：**已做**）

`python tools/registry_order_audit.py` → `结果: 通过`，六个注册类全部挂载、无顺序违规、无重复 id、无非法字符。

### 8.4 JSON 数据校验（级别 C：**已做**）

26 个 JSON 全部 `json.load` 成功。**这只证明 JSON 语法合法，不证明游戏认这些文件。**

### 8.5 实机验证（级别 D：**没做**）

**没有在真实 Minecraft 1.21.1 NeoForge 环境里运行过。**

未验证的具体事项（都是本报告无法覆盖的）：

| 未验证 | 风险 | 怎么验 |
|---|---|---|
| 五个方块真的出现在创造页 | 低（注册审计已过） | `runClient` 看创造页 |
| 模型真的烘培出来，不是紫黑方块 | **中** | `runClient` 摆出来看 |
| 界膜的 `translucent` 真的生效 | **中** | 透过膜看内部方块，看是否半透明 |
| 用镐挖真的掉落物品 | 中（高硬度下容易误判为“挖不动”） | `runClient` 用钻石镐 |
| 徒手挖只掉空气 | 低 | 同上 |
| `/reload` 后资源仍正常 | 低 | 改 lang 后 `/reload` |

按 `docs/plan/STATUS.md` §7.4，**实机验证是用户已批准的押后债**，
且用户 2026-12-02 明确「测试延后，毕竟还有方块创建和多方块结构等内容还没做」。
本报告不把「编译通过」当成「实机通过」。

---

## 9. 当前仍在使用的占位资源

### 9.1 全部 5 张方块贴图都是占位

| 贴图 | 占位做法 | 真实设计需要 |
|---|---|---|
| `void_dome_panel.png` | 冷灰砖面 + 银白片框 + 斜向分段线 | 真正的弧面、分段角度、拼接方式 |
| `void_membrane.png` | 冷蓝 alpha 渐变（中心 230 → 边缘 120）+ 两道淡光带 | 折射、朦胧感、与内部结构的透视关系 |
| `void_lattice.png` | 暗底 + 三条方向/曲率不同的琥珀线 + 两个非对称交点 | 真正的不规则缠绕曲线与方向变体 |
| `void_stabilizer.png` | 中性灰斜纹底 + 锚定环 + 四向短锚爪 | 具体的机械结构造型 |
| `void_convergence_node.png` | 深底 + 四角向中心汇聚 + 中心亮点 | 真实的多曲线交汇形态 |

生成脚本 `tools/gen_textures.py` 里每个函数的 docstring 首行都标了
`PLACEHOLDER（Round 1，非最终美术）`，段落标题也有 `⚠ 占位美术` 警告。

### 9.2 全部 5 个方块模型都是占位

模型一律是 `minecraft:block/cube_all`（**整块立方体**），这是本阶段最大的占位：

- 穹片没有弧面 —— 球面在 MC 里靠多块拼 + 自定义模型近似，本轮完全没做；
- 晶格没有真实曲线 —— 只有一张带线的贴图贴在立方体上；
- 界膜没有厚度与折射层。

这些属于**阶段 2（球形结构布局与模型设计）**，需要 Blockbench 定制模型，
不是在 JSON 里能解决的。

### 9.3 明确声明

**本轮所有美术资源均为占位，不是最终美术。** 替换它们只需替换 PNG 与模型 JSON，
不需要改动任何 Java 代码 —— 这也是把 Java 与资源分开的原因。

---

## 10. 已知偏差与待确认项

| # | 项 | 说明 |
|---|---|---|
| 1 | **高硬度手感未验证** | 50 硬度（黑曜石级）在钻石镐下约 20 秒/块。球体表面由大量块拼成，实机搭建/拆除可能过于耗时。用户已裁决 50，本轮照做；若实机觉得慢，改 `STRUCT_DESTROY` 一个常量即可 |
| 2 | **无任何配方** | 用户裁决「暂时仅通过创造模式物品栏获取」。生存模式**完全拿不到**这五个方块。这是刻意的，不是遗漏 |
| 3 | **未做多方块** | 球体成型判定、激活、界面、一键搭建/拆卸全部未做（阶段 3） |
| 4 | **§2 的补充裁决已登记、未实施** | 「玩家可在多方块界面一键搭建/一键拆卸」—— 本轮不写一行实现，参考资料位置见 §11 |
| 5 | 晶格配色为琥珀金 | 为对齐用户提供的晨昏罗盘球体参考图上的交织金线。若与构想不符，改 `GOLD_MOTIF` 一个常量 |
| 6 | 英文名未做「真翻译」 | 用户明确「升级树的不用改」。`en_us` 的 `Void Core` / `Void Crystal` 上一轮已同步；268 个升级节点英文名保持机械转换（项目自身 STATUS §7.5 已记为待办） |
| 7 | 穹片/稳定器/节点的 mapColor 为估计值 | `COLOR_LIGHT_GRAY` / `METAL` / `COLOR_LIGHT_BLUE` 是依据视觉定位选的，未经用户确认。只影响地图上的方块配色，不影响功能 |

---

## 11. 设计裁决记录（原样入档，避免下次重新裁决）

| 项目 | 裁决 | 出处 |
|---|---|---|
| 硬度 | 50 | 用户 2026-12 明确 |
| 抗爆 | 1200 | 同上 |
| 挖掘要求 | 必须使用正确工具（镐）才能掉落 | 同上 |
| 虚空汇流节点配色 | **不使用紫色，采用偏蓝冷色调** | 同上 |
| 五种结构方块获取方式 | 暂时仅通过创造模式物品栏获取 | 同上 |
| 合成配方 | 以后再设计和调整 | 同上 |
| 阶段划分 | 1 注册+资源+占位贴图 / 2 球形布局与模型 / 3 多方块识别+界面+一键搭建拆卸 / 4 配方与材料 | 同上 |

### 11.1 阶段 3 参考资料位置（本轮只登记，未实施）

用户要求「优先复用参考资料，不要重新发明，且不要误解为机器自动生成结构」。已定位：

| 资料 | 可复用什么 |
|---|---|
| `参考模组/参考资料与实现要点/03-OmniSequence-一键搭建与AE自动取料.md` | 分阶段 tick 建造状态机（预演 / 地基 / 墙体 / 断点续跑 / 回滚）；`MaterialSource` 事务抽象（SIMULATE 预检 → MODULATE 扣料 → 逆序 refund）；12 条坑位清单。**它是玩家触发、消费玩家材料的施工流程**，与「不是机器自动生成」一致 |
| `参考模组/参考资料与实现要点/13-万象构序-功能方块与建筑方块代码分析.md` | `PartType → 方块` switch 表登记部件；结构校验四元组（总/正确/缺失/冲突）；`StructureLayout` 版本迁移；控制器拆除回收协议 |
| `void-core/docs/plan/HANDOFF_PARALLEL_MULTIBLOCK.md` | §2.4：多核心共网时终端绑错核心 —— 必须在多方块接入前先定 |
| `ModifierCollector.java:32` | `module:<id>` 约定（目前只有注释、零实现） |

---

## 12. 验收清单对照

| # | 任务书要求 | 结果 |
|---|---|---|
| 1 | 新增和修改的文件清单 | ✅ §1（29 新增 / 8 修改） |
| 2 | 六种方块各自的注册 ID | ✅ §2 |
| 3 | 五种新方块的 Block 和 BlockItem 是否全部注册 | ✅ §3（5/5 与 5/5） |
| 4 | 中文及英文语言键是否完整 | ✅ §4（10/10，两份 key 集合一致） |
| 5 | BlockState、模型、Loot Table 是否完整 | ✅ §5（25/25） |
| 6 | 是否创建了不必要的 BlockEntity | ✅ §6（**0 个**） |
| 7 | 是否影响原有虚空核心功能或存档兼容性 | ✅ §7（零影响，纯增量） |
| 8 | Gradle build 和测试结果 | ✅ §8.1-8.2（BUILD SUCCESSFUL，1020 测试 0 失败） |
| 9 | 是否进行了真实 Minecraft 1.21.1 NeoForge 环境验证 | ❌ **没有** §8.5，并列出全部未验证项 |
| 10 | 当前仍使用哪些占位模型或占位贴图 | ✅ §9（5 贴图 + 5 个整块 cube 模型全部占位） |

**构建验证、自动测试、游戏内验证是三种不同的东西，本报告严格区分。**
本轮的结论是：**代码与资源接线正确（构建 + 1020 测试 + 注册审计 + JSON 校验都过），
但游戏内的实际表现完全未观察过。**

---

## 13. 下一步

按用户阶段表，本阶段已完成。等用户确认后进入：

- **阶段 2**：球形结构布局与模型设计（15×15×15 的几何、Blockbench 定制模型、弧面与晶格曲线）—— 待讨论
- **阶段 3**：多方块识别、界面、一键搭建/拆卸（参考资料见 §11.1）
- **阶段 4**：合成配方与材料体系
