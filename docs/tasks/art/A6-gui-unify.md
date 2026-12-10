# A6 — GUI 面板视觉统一

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **依赖**：无
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

三套界面（核心面板 / 升级终端 / 队列抽屉）视觉语言统一。

---

## 现状（实测）

**项目里没有 GUI 贴图**——`assets/voidcore/textures/gui/` 目录不存在。所有界面都是代码 `fill()` 绘制。

已知 GUI 类：

| 界面 | 类 | 位置 | 尺寸 |
|---|---|---|---|
| 核心面板 | `PowerCoreScreen` | `client/` | 176×260 |
| 升级树 | `UpgradeTreeScreen` | `client/` | 143 节点，缩放 0.12~ |
| 队列抽屉 | `QueuePanel` | `upgrade/client/` | + `QueuePanelGeometry` 算几何 |

**历史背景**：核心面板曾按 AE2 真实布局重做过（面板宽 176、背包 bottom 锚定、卡槽挂右外侧），槽位绘制配方对 AE2 的 `drive.png` 逐像素验证过。

---

## ⚠️ 先确认一件事

**「代码绘制」是有意设计还是待改？**

从历史看，项目**刻意**用代码 `fill()` 绘制而不是贴图：
- 好处：不依赖贴图资源、缩放不失真、七色调色板可编程
- 坏处：视觉精细度受限于矩形填充

**如果是有意设计** → 本任务是「统一视觉语言」（边框、圆角、间距、配色一致性），不是「换贴图」。

**建议先问用户**再动手，因为这决定了任务性质。

---

## 必读文件

```
src/main/java/dev/voidcore/client/PowerCoreScreen.java              核心面板
src/main/java/dev/voidcore/client/UpgradeTreeScreen.java            升级树（1400+ 行）
src/main/java/dev/voidcore/client/QueuePanel.java           队列抽屉
src/main/java/dev/voidcore/upgrade/client/QueuePanelGeometry.java   几何计算（纯逻辑，可测）
src/main/java/dev/voidcore/client/VoidPalette.java                  七色调色板
docs/design/UI_LAYOUT_CONTRACT.md                                   布局契约（数值来自 AE2 源码）
docs/design/UI_SPEC.md                                              视觉规范
```

---

## 改造要求

### 1. 盘点三套界面的视觉差异

逐项对比：

| 项 | 核心面板 | 升级树 | 队列抽屉 |
|---|---|---|---|
| 边框宽度 | ? | ? | ? |
| 圆角 | ? | ? | ? |
| 标题栏高度 | ? | ? | ? |
| 内边距 | ? | ? | ? |
| 分隔线颜色 | ? | ? | ? |
| 高亮色 | ? | ? | ? |

填完这张表，差异自然显现。

### 2. 统一

- 边框、圆角、内边距用同一套常量
- 分隔线、高亮、禁用色统一从 `VoidPalette` 取
- **不要改动已经验证过的部分**（如核心面板的槽位绘制配方，那是对 AE2 逐像素验证过的）

### 3. 升级树的缩放可读性

143 个节点，最小缩放 0.12。检查：
- 缩到最小时节点是否还能区分
- 是否需要 LOD（远处只画色块，近处画细节）

---

## 技术要求

1. **几何与渲染分离**：`QueuePanelGeometry` 是纯逻辑可测的，`QueuePanel` 是渲染。改的时候保持这个分离
2. 不要在渲染线程做重计算（历史上布局 3.6 秒卡顿的教训）
3. 中英文案切换不能溢出

---

## 验收标准

- [ ] 三套界面的边框/圆角/内边距一致
- [ ] 配色全部来自 `VoidPalette`
- [ ] 升级树在最小缩放下仍可用
- [ ] 中英文案切换不溢出
- [ ] `mc_gradle build` 通过
- [ ] **重要成果给画面**：渲染 GUI 预览图给用户看（`python tools/render_gui_preview.py`）

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 布局数值别凭感觉改 | `UI_LAYOUT_CONTRACT.md` 的数值来自 AE2 源码（含行号），是验证过的 |
| 缩放下限只能有一处 | 历史 bug：自动适配用 0.12、滚轮用 0.5，导致界面显示一个滚轮永远回不去的缩放值 |
| 渲染线程做重计算 | 布局 3.6 秒卡顿的根因是「每次打开都算 + 算在渲染线程」，不是算法慢 |
