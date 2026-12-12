# A4 — 装甲贴图

> **状态**：✅ 已完成（2026-12-12）｜ **工作量**：中 ｜ **依赖**：无
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。
>
> **⚠️ 本卡下方的技术约束已作废**：实际实现没有沿用原版 64×32 装甲层 UV 布局，
> 改为**自定义装备模型 + 512×512 流动图集**（`VoidArmorShell` / `VoidArmorModel` /
> `VoidArmorHelmet` / `VoidArmorClientExtensions`）。设计说明见
> `docs/design/void-armor/void-armor-technical-design.md`。
> 下文「必须 64×32」「必须保持 MC 装甲层标准 UV 布局」两条**不再适用**，勿照做。

---

## 一句话目标

重绘穿在身上的装甲层贴图，让四件甲有「虚空」质感。

---

## 现状（实测）

`src/main/resources/assets/voidcore/textures/models/armor/` 下**只有 2 张**：

| 文件 | 尺寸 | 覆盖部位 |
|---|---|---|
| `void_armor_layer_1.png` | 64×32 | 上身（头盔 + 胸甲 + 手臂） |
| `void_armor_layer_2.png` | 64×32 | 下身（护腿 + 靴子） |

这是 MC 装甲层的**标准做法**（layer_1 = 上身，layer_2 = 下身），2 张够用，**不是缺文件**。

当前内容是程序化色块，没有虚空质感。

**注意区分两类贴图**：
- **本任务**：`textures/models/armor/` 的 64×32 **层贴图**（穿在身上显示）
- **A3 任务**：`textures/item/` 的 16×16 **物品图标**（在物品栏显示）
- 两者独立，不要混淆

---

## 必读文件

```
src/main/resources/assets/voidcore/textures/models/armor/    2 张 png
src/main/java/dev/voidcore/registry/ModArmorMaterials.java  材质定义
src/main/java/dev/voidcore/armor/VoidArmorItem.java         装甲物品
src/main/java/dev/voidcore/armor/VoidArmorModule.java       4 个模块枚举
src/main/java/dev/voidcore/client/VoidPalette.java          七色调色板
```

---

## 改造要求

### 1. 重绘两张层贴图

体现「虚空」主题。当前是程序化色块。

**技术约束**：
- `layer_1` 必须是 64×32，覆盖头部/躯干/手臂
- `layer_2` 必须是 64×32，覆盖腿部
- **必须保持 MC 装甲层的标准 UV 布局**，否则会错位

**参考 UV 布局**（MC 标准）：

```
layer_1 (64×32)：
  [0,0]   - [32,16]  头部
  [0,16]  - [24,32]  右腿（实际是手臂，layer_1 用不到腿部）
  [24,16] - [40,32]  躯干
  [40,16] - [56,32]  右臂
  [16,16] - [24,32]  左臂（镜像）

layer_2 (64×32)：
  [0,16]  - [16,32]  右腿
  [16,16] - [32,32]  左腿
```

### 2. 检查 4 个模块的物品图标

4 个模块各有 `item/` 图标（16×16），归 A3 任务重做。**本任务只确认它们存在**，不重做。

### 3. ⚠️ 不要动材质数值

`ModArmorMaterials.java:61-69` 的防御值全 0（防御/韧性/击退抗性）。

**这是数值问题，不是美术问题**，属于内容优化任务 C2。本任务不动它，但要在交付报告里提一句「装甲防御值仍为 0」。

---

## 技术要求

1. 层贴图 64×32，严格遵循 MC 装甲 UV 布局
2. 只用 `VoidPalette` 七色
3. 透明区域用 alpha=0（不是黑色）
4. 保持可重建性（若纳入 `gen_textures.py`）

---

## 验收标准

- [ ] 穿上四件甲后，人物外观有虚空质感
- [ ] 装甲层贴图**无错位**（layer_1 覆盖上身，layer_2 覆盖腿部）
- [ ] 中英文环境下外观一致（装甲层不依赖语言）
- [ ] `mc_gradle build` 通过

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| UV 布局错位 | 64×32 的 UV 布局是固定的，画错位置会导致贴图跑到别的部位 |
| 混淆两种贴图 | 层贴图（64×32，穿身上）vs 物品图标（16×16，物品栏）是两回事 |
| 装甲防御值是 0 | 这是 C2 任务的事，别在本任务里改 |
