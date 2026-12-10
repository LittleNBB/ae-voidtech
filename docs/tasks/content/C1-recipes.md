# C1 — 14 个物品补配方（P0）

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **优先级**：P0（功能缺陷）
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

让装备线在生存模式可达——现在 14 个物品只能从创造页拿。

---

## 现状（实测）

**19 个配方全部是方块，35 个物品里 14 个纯物品没有配方。**

| 类别 | 物品 | 注册名 | 配方 |
|---|---|---|---|
| 装甲 | 头盔 | `void_armor_helmet` | ❌ |
| | 胸甲 | `void_armor_chestplate` | ❌ |
| | 护腿 | `void_armor_leggings` | ❌ |
| | 靴子 | `void_armor_boots` | ❌ |
| 模块 | 传送门 | `void_portal_module` | ❌ |
| | 相位 | `void_phase_module` | ❌ |
| | 侵蚀 | `void_erosion_module` | ❌ |
| | 汲取 | `void_siphon_module` | ❌ |
| 手杖插件 | 射程 | `void_wand_plugin_range` | ❌ |
| | 冻结 | `void_wand_plugin_freeze` | ❌ |
| | 伤害 | `void_wand_plugin_damage` | ❌ |
| 其它 | 虚空手杖 | `void_wand` | ❌ |
| | 虚空核心 | `void_core` | ❌（**特殊**，见下） |
| | 兼容卡 | `void_compat_card` | ❌ |
| | 终端 | `void_terminal` | ❌ |

**后果**：整条装备线（头盔、侵蚀、斩波、工作台）在正常生存存档里一件都做不出来。

---

## ⚠️ 特殊情况：`void_core`（虚空核心）

它不是普通合成配方。项目里它走的是**特殊合成方式**：

> 基岩在下、六种材料在中间格、黑曜石在上，左键黑曜石触发三层压缩。

代码在 `GenesisHandler.java`。

**所以 `void_core` 不要加 crafting 配方**，先确认现有机制是否可用。如果可用，它不算「缺配方」。

**注意**：早期文档把它叫「仪式」，那是错误命名，实际就是「虚空核心的合成方式」。代码里 `GenesisHandler` 类名和 `voidcore.msg.genesis.*` 文案键保持不变。

---

## 必读文件

```
src/main/resources/data/voidcore/recipe/                  19 个现有配方，参考格式
src/main/java/dev/voidcore/registry/ModItems.java         35 个物品注册（含注册名）
src/main/java/dev/voidcore/registry/ModCreativeTabs.java  :32,60 明示「创造页是唯一获取入口」
src/main/java/dev/voidcore/event/GenesisHandler.java            虚空核心的特殊合成
```

---

## 改造要求

### 1. 先读现有 19 个配方，确认格式

看它们用的是：
- `minecraft:crafting_shaped`（有序合成）
- `minecraft:crafting_shapeless`（无序合成）
- `minecraft:stonecutting`（切石机）

### 2. 为 13 个物品各写一个配方

（`void_core` 走特殊合成，不算在内）

材料选择：**当前阶段可用占位材料**（用户原话「我目前选的材料都是随便的」），但必须能实际合成。

**建议的材料层次**（体现升级关系）：

| 物品 | 建议材料方向 |
|---|---|
| 4 件装甲 | 虚空结晶 + 铁/金/下界合金 |
| 4 个模块 | 装甲材料 + 各自特色材料 |
| 3 个手杖插件 | 虚空结晶 + 红石/青金石/紫水晶 |
| 虚空手杖 | 虚空结晶 + 木棍/末影珍珠 |
| 兼容卡 | 虚空结晶 + AE2 材料 |
| 终端 | 兼容卡 + AE2 材料 |

### 3. 检查配方可达性

每个配方用到的材料，玩家在正常游玩里能否获得？
（注意：`void_core` 是材料物品，它自己要先能做出来）

---

## 验收标准

- [ ] 13 个物品在生存模式全部可合成
- [ ] `void_core` 的特殊合成机制已确认可用（或记录为独立问题）
- [ ] 每个配方在 JEI/REI 里能查到
- [ ] `mc_gradle build` 通过
- [ ] 配方链无循环依赖（A 需要 B，B 又需要 A）

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 材料是占位 | 用户明确「材料随便选的」，所以本任务不追求平衡，只追求**可达** |
| 配方循环 | 写完检查一遍有没有 A→B→A |
| AE2 材料 | 若配方用了 AE2 材料，注意 AE2 是硬依赖（已确认） |
| 数值平衡 | 留给 C3 任务，本任务不管 |
