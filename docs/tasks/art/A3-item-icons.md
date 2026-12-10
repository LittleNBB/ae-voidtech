# A3 — 物品图标重做

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **依赖**：无 ｜ **建议最先做**
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。
> **为什么建议最先做**：纯贴图、不碰代码、风险最低、见效最快。

---

## 一句话目标

15 张物品图标从「程序化色块」提升到有辨识度的成品图标，并修掉 1 张尺寸异常的图。

---

## 现状（实测）

`src/main/resources/assets/voidcore/textures/item/` 下 15 张 PNG：

| 文件 | 尺寸 | 备注 |
|---|---|---|
| `void_core.png` | **16×128** | ⚠️ **尺寸异常**，正常物品图标是 16×16 |
| `power_core.png` | 16×16 | |
| `void_compat_card.png` | 16×16 | |
| `void_wand.png` | 16×16 | |
| `void_wand_plugin_range.png` | 16×16 | |
| `void_wand_plugin_freeze.png` | 16×16 | |
| `void_wand_plugin_damage.png` | 16×16 | |
| `void_armor_helmet.png` | 16×16 | |
| `void_armor_chestplate.png` | 16×16 | |
| `void_armor_leggings.png` | 16×16 | |
| `void_armor_boots.png` | 16×16 | |
| `void_portal_module.png` | 16×16 | |
| `void_phase_module.png` | 16×16 | |
| `void_erosion_module.png` | 16×16 | |
| `void_siphon_module.png` | 16×16 | |

**35 个注册物品里，15 个有自己的图标**。其余 20 个是方块物品（用方块模型渲染，不需要独立图标）。

---

## 必读文件

```
src/main/resources/assets/voidcore/textures/item/     15 张 png
src/main/resources/assets/voidcore/models/item/       全部物品模型 json
src/main/java/dev/voidcore/registry/ModItems.java     35 个物品注册（含注册名）
src/main/java/dev/voidcore/client/VoidPalette.java    七色调色板
tools/gen_textures.py                                 看现有物品图标的生成逻辑
```

---

## 改造要求

### 第一步：查清 `void_core.png` 的 16×128

这是**唯一异常尺寸**。可能的原因：
1. 曾经是动画帧序列（16×16 × 8 帧纵向拼接）
2. 生成脚本 bug

**先确认是不是 bug**。如果是，改成 16×16。如果是有意设计（比如多状态），在文件旁加注释说明。

### 第二步：重做 15 张图标的视觉质量

当前是 `gen_textures.py` 里的 `draw_bare_item()` / `draw_card_icon()` 程序化生成的「裸物品」风格。

**分组设计**，让玩家能区分：

| 组 | 物品 | 视觉要点 |
|---|---|---|
| **核心** | `void_core` | 材料物品，应是虚空质感的晶体/球体 |
| **设备** | `power_core` / `void_compat_card` | 机械感 |
| **手杖** | `void_wand` | 法杖形态，不是普通物品 |
| **手杖插件** | `range` / `freeze` / `damage` | 三者必须可区分：射程（箭头/标尺）/ 冻结（雪花/冰晶）/ 伤害（尖刺/裂痕） |
| **装甲** | 头盔/胸甲/护腿/靴子 | 四件形态要对应部位 |
| **模块** | `portal` / `phase` / `erosion` / `siphon` | 四者必须可区分：门/裂隙、半透明/穿透、腐蚀/扩散、吸收/流动 |

### 第三步：纳入生成器

每张重做的图都要在 `tools/gen_textures.py` 里有对应生成函数，保持可重建。

---

## 技术要求

1. 物品图标 16×16（`void_core.png` 修好后也是）
2. 只用 `VoidPalette` 七色 + 禁用色
3. 覆盖率规范：`check_item_icon(min_cov=0.30, max_cov=0.85)` —— 太空会看不清，太满会糊
4. 保持可重建性

---

## 验收标准

- [ ] `void_core.png` 尺寸正常（16×16）或已确认为有意设计
- [ ] 创造页里 35 个物品全部有图标，**无紫黑缺失方块**
- [ ] 3 个手杖插件彼此可区分
- [ ] 4 个模块彼此可区分
- [ ] 4 件甲能看出对应部位
- [ ] `python tools/gen_textures.py` 自检全过
- [ ] 渲染预览确认

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 图标覆盖率的两个极端 | 太空（<30%）在物品栏里看不清；太满（>85%）细节糊成一团 |
| 装甲物品图标 vs 装甲层贴图 | 这里是**物品栏图标**（16×16），不是穿在身上的层贴图（64×32）。后者见 A4 |
| 别只看脚本日志 | 必须看渲染预览图确认可读性 |
