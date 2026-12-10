# A2 — 方块贴图精修

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **依赖**：A1 之后做效果更好
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

统一 43 张方块贴图的视觉风格，解决「程序化生成 vs 手绘混用」这个当前最大的视觉问题。

---

## 现状（实测）

`src/main/resources/assets/voidcore/textures/block/` 下 43 张 PNG：

| 来源 | 数量 | 特征 |
|---|---|---|
| `tools/gen_textures.py` 生成 | **9 张** | 几何色块风格，有规范自检（覆盖率/颜色数） |
| 来源不明 | **34 张** | 可能是手绘或更早的脚本，风格不统一 |

**9 张可重建的贴图**：
```
block/power_core_top.png          （32×32 高清）
block/power_core_side.png         （32×32）
block/void_dome_panel.png
block/void_membrane.png
block/void_lattice.png
block/void_stabilizer.png
block/void_convergence_node.png
item/void_compat_card.png
item/power_core.png
```

**关键问题**：程序化生成的是「几何色块」，手绘的可能有渐变/噪点/细节。**混用导致同一套结构里的方块看起来不属于同一组。**

---

## ⚠️ 先看清楚：哪 5 张不能动

中央球体 5 个方块的贴图**已按用户裁决做好**（2026-12-05）：

| 贴图 | 裁决 | 必须保持 |
|---|---|---|
| `void_lattice.png` | 纯色 | **颜色数 = 1** |
| `void_membrane.png` | 纯色 + 半透明 | **颜色数 = 1，alpha 140** |
| `void_dome_panel.png` | 带装饰 | 颜色数 5-6，四圈 + 铆钉 + 矿粒 |
| `void_stabilizer.png` | 带装饰 | 颜色数 7，夹持槽 + 螺栓 + 六角锚座 |
| `void_convergence_node.png` | 带装饰 | 颜色数 7，全蓝冷调，**不用紫色** |

**这 5 张的规范已经用脚本验过，不要改。** 如果觉得风格不统一，改其它 38 张去适配它们，不是反过来。

---

## 必读文件

```
tools/gen_textures.py                                 生成器 + 规范自检（含 check_* 函数）
tools/render_texture_preview.py                       预览渲染
src/main/resources/assets/voidcore/textures/block/    43 张 png
src/main/java/dev/voidcore/client/VoidPalette.java    七色调色板
docs/design/UI_SPEC.md                                视觉规范（若仍有效）
```

---

## 改造要求

### 第一步：先跑一遍生成器，看现状

```powershell
python tools/gen_textures.py
```

它会输出规范自检报告（`check_machine_face` / `check_item_icon` / `check_opaque_block` / `check_translucent_block`）。
记下哪些通过、哪些告警。

### 第二步：分类 34 张孤儿贴图

对每一张不在生成器清单里的贴图，判断：

| 判断 | 处理 |
|---|---|
| 是手绘的、质量达标 | 保留，但要在生成器里加注释说明「此文件手工维护，勿覆盖」 |
| 是早期脚本生成的、风格已过时 | 纳入 `gen_textures.py` 重做 |
| 是占位色块 | 重做 |

### 第三步：统一风格

**目标**：所有 `block/` 贴图要么全部程序化、要么全部手绘。**不要混用。**

建议方向：全部程序化（因为项目已有生成器和自检体系，可重建性最高）。

### 第四步：渲染预览确认

```powershell
python tools/render_texture_preview.py
```

看输出图，确认风格统一。

---

## 技术要求

1. 方块贴图 16×16（例外：`power_core` 系列是 32×32 高清，保持）
2. 只用 `VoidPalette` 里的七色 + 禁用色，**不引入新色**
3. 纳入生成器的贴图必须能通过 `check_*` 自检
4. 保持可重建性：`python tools/gen_textures.py` 能重建的贴图比例越高越好（目标 ≥ 80%）

---

## 验收标准

- [ ] 所有 `block/` 贴图风格统一（全部程序化或全部手绘）
- [ ] 生成器可重建比例 ≥ 80%
- [ ] `python tools/gen_textures.py` 自检全过
- [ ] 中央球体 5 张贴图**未被改动**（颜色数仍符合裁决）
- [ ] 渲染预览图确认风格一致

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 生成器会覆盖手绘文件 | 加贴图前先确认它不在 `outputs[...]` 清单里 |
| 幽灵资源 | 历史上生成器无条件重生成已删方块的贴图，跑一次就多出垃圾文件。加新条目时确认方块还存在 |
| 贴图可读性靠看图 | 不能只看脚本「写入成功」的日志，必须看渲染预览 |
