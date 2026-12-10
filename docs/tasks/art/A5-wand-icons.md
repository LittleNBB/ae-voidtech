# A5 — 手杖与插件图标

> **状态**：⬜ 未开始 ｜ **工作量**：小 ｜ **依赖**：无 ｜ **最容易的一张**
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

4 张图标：手杖本体要像法杖，3 个插件要能一眼区分。

---

## 现状（实测）

`src/main/resources/assets/voidcore/textures/item/` 下 4 张：

| 文件 | 尺寸 | 现状 |
|---|---|---|
| `void_wand.png` | 16×16 | 程序化色块 |
| `void_wand_plugin_range.png` | 16×16 | 程序化色块 |
| `void_wand_plugin_freeze.png` | 16×16 | 程序化色块 |
| `void_wand_plugin_damage.png` | 16×16 | 程序化色块 |

**这是全部工作量，4 张图，不碰代码。**

---

## 必读文件

```
src/main/resources/assets/voidcore/textures/item/void_wand*.png   4 张
src/main/java/dev/voidcore/wand/VoidWandPlugins.java              3 个插件定义
src/main/java/dev/voidcore/wand/VoidWandPluginItem.java           插件物品基类
src/main/java/dev/voidcore/wand/VoidSlashService.java             斩波效果（理解手杖能力）
src/main/java/dev/voidcore/client/VoidPalette.java                七色调色板
```

---

## 改造要求

### 1. `void_wand.png` — 手杖本体

要像「法杖」而不是普通物品：
- 有握柄（下部）
- 有杖头/水晶（上部）
- 整体纵向构图，占满 16×16 高度

参考：MC 原版的 `stick`（太朴素）、`blaze_rod`（太粗）、`trident`（形态参考）。

### 2. 3 个插件图标

**必须能一眼区分**：

| 插件 | 功能 | 视觉方向 |
|---|---|---|
| `range`（射程） | 增加斩波距离 | 箭头 / 标尺 / 延伸线 |
| `freeze`（冻结） | 冻结目标 | 雪花 / 冰晶 / 六角对称 |
| `damage`（伤害） | 增加伤害 | 尖刺 / 裂痕 / 刀刃 |

**关键**：三个插件形状要不同，不能只是换颜色。玩家在物品栏里快速扫视时靠轮廓区分，不靠颜色。

---

## 技术要求

1. 16×16
2. 只用 `VoidPalette` 七色 + 禁用色
3. 覆盖率规范：`check_item_icon(min_cov=0.30, max_cov=0.85)`
4. 纳入 `tools/gen_textures.py` 保持可重建

---

## 验收标准

- [ ] 手杖拿在手里/物品栏里有辨识度
- [ ] 3 个插件**轮廓**可区分（不只是颜色不同）
- [ ] `python tools/gen_textures.py` 自检全过
- [ ] 渲染预览确认

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 只靠换颜色区分 | 物品栏里快速扫视时，玩家靠轮廓识别。三个插件形状必须不同 |
| 纵向构图被裁 | 16×16 里画长条状物品（如法杖），注意不要超出边界 |
