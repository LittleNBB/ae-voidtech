# UI_SPEC.md — void-core GUI 视觉规范（摘要）
> **时效：A 现行** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 视觉规范来自对美术文档的摘录（逐像素实测），不随本项目代码变动。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


> 来源：`参考模组/美术与表现设计/01-AE系列UI美术资源生成规范.md`（2026-11-27，逐像素实测）
> **编号说明**：该文档原名 `参考资料与实现要点/07-...`，2026-11-28 迁入美术分册改号为 **01**（内容未改）。本文件内 `07:行号` 形式的引用指的都是它。
> 本文件只摘录 **void-core 会用到** 的部分，完整规范请读原文。美术/动画/粒子/音效类的其它规格见 `参考模组/美术与表现设计/00-美术索引.md`。

---

## 0. 一句话

**AE2 的 UI 是 7 色、硬边、纯色填充、无渐变、无圆角、整数坐标矩形堆叠。**
因为只有 7 色且全是整数像素，**可被程序 100% 精确复现**，不需要任何抖动/噪声/手绘感。

---

## 1. 精确调色板（7 色，逐像素实测）

| 色值 | 角色 | 用途 |
| --- | --- | --- |
| `#CBCCD4` | **面板填充** Panel Fill | 背景主体（最高频） |
| `#ADB0C4` | **槽位填充** Slot Fill | 物品格内部 |
| `#F2F2F2` | **高光/描边** Highlight | 顶/左/右 1px 亮线、槽位上沿 |
| `#FFFFFF` | 纯白 | 图标、箭头、进度条图形 |
| `#413F54` | **外描边/文字** Outline | 面板最外 1px、主文字 |
| `#878FA5` | **阴影/次文字** Shadow | 底部 2px 阴影、次要文字 |
| `#9A9FB4` | 内凹线 Inner Bevel | 槽位内部凹陷行 |

辅助色（可选，用于禁用态）：`#696D88`、`#373B72`。

### 文字色（官方 `screens/common/palette.json`）

```json
DEFAULT_TEXT_COLOR    "#413f54"
MUTED_TEXT_COLOR      "#878fa5"
SELECTION_COLOR       "#ace9ff"   ← 唯一高饱和，只用于选中态
TEXTFIELD_TEXT        "#f2f2f2"
ERROR                 "#CE2401"
```

---

## 2. 面板边框绘制（像素级，可直接照抄）

以 176×N 为例（`OUTLINE=#413F54, HIGHLIGHT=#F2F2F2, PANEL=#CBCCD4, SHADOW=#878FA5`）：

```
1) 全区域铺 OUTLINE                      fillRect(0, 0, W, H, OUTLINE)
2) 内部铺 PANEL（留四边 1px）             fillRect(1, 1, W-2, H-2, PANEL)
3) 高光：上、左、右各 1px                 fillRect(1, 1, W-2, 1, HIGHLIGHT)
                                          fillRect(1, 1, 1, H-2, HIGHLIGHT)
                                          fillRect(W-2, 1, 1, H-2, HIGHLIGHT)
4) 底部高光 1px                           fillRect(1, H-4, W-2, 1, HIGHLIGHT)
5) 底部阴影 2px（**只有底部**）            fillRect(1, H-3, W-2, 2, SHADOW)
6) 底部外描边                             fillRect(0, H-1, W, 1, OUTLINE)
```

**关键**：右侧**没有阴影**（只有描边+高光）；阴影只在底部且是 2px。

---

## 3. 槽位几何（最容易写错的数字）

单个 18×18 槽位的真实像素结构：

| 项 | 色值 | 尺寸 | 相对 JSON `top` |
| --- | --- | --- | --- |
| **高光行** | `#F2F2F2` | **18px 宽 × 1px** | **`top - 1`** ← 不是 top！ |
| **内凹行** | `#9A9FB4` | **16px 宽 × 1px** | **`top`**（JSON 值本身） |
| **填充区** | `#ADB0C4` | **16 × 15** | `top + 1` ~ `top + 15` |
| 下一个槽位 `top` | — | — | `top + 18` |
| 相邻横向 | — | — | `left + 18` |

**四个实测才对的细节**：

1. 高光行在 **`top - 1`**，JSON 的 `top` 指的是内凹行
2. 高光跨 **18px**（含间隙），内凹只跨 **16px**
3. 填充是 **16×15**（不是 16×16），竖向总高 **17px**
4. 步进仍是 **18** → 每格之间有 1px 行间隙 + 2px 列间隙（**不对称**）

**18 的由来**：MC 原版物品格就是 18 步进（16 图标 + 2 间隙）。
`9 列 = 9×18 - 2 = 160px`，加左右各 8px 边距 = **176px**（面板总宽）。

---

## 4. 面板尺寸

- **宽度恒定 176**
- **高度随内容变化**：168（最小）~ 207（最大）
- 图集文件固定 **256×256**，面板占左上 `176×N`，右侧 80px 留给按钮/图标，其余透明

void-core 当前 GUI 是 **176×166**（比 AE2 最小的 168 还小 2px）——若要贴 AE 风格，**建议改为 176×168 或更高**。

---

## 5. 风格铁律

| 必须 | 禁止 |
| --- | --- |
| 整数像素坐标 | 抗锯齿、半透明混合 |
| 纯色填充 | 渐变 |
| 硬边（无过渡） | 圆角 |
| 只用上述 7 色 | 第 8 色（除非禁用态用 `#696D88`） |
| 1px 描边 | 粗描边、发光 |

---

## 6. void-core 的落地建议

当前 `PowerCoreScreen` 用的是**纯 `fill()` 绘制**（无贴图），符合「零 PNG」设计。按本规范可以用 `GuiGraphics.fill()` 精确复现 AE 风格，**不需要生成贴图**：

```java
// 面板边框（照抄 §2 的 6 步）
gui.fill(x, y, x+W, y+H, 0xFF413F54);              // OUTLINE
gui.fill(x+1, y+1, x+W-1, y+H-1, 0xFFCBCCD4);      // PANEL
gui.fill(x+1, y+1, x+W-1, y+2, 0xFFF2F2F2);        // top highlight
gui.fill(x+1, y+1, x+2, y+H-1, 0xFFF2F2F2);        // left highlight
gui.fill(x+W-2, y+1, x+W-1, y+H-1, 0xFFF2F2F2);    // right highlight
gui.fill(x+1, y+H-4, x+W-1, y+H-3, 0xFFF2F2F2);    // bottom highlight
gui.fill(x+1, y+H-3, x+W-1, y+H-1, 0xFF878FA5);    // bottom shadow 2px
gui.fill(x, y+H-1, x+W, y+H, 0xFF413F54);          // bottom outline
```

**注意 ARGB 前缀**：`0xFF` + RGB（不透明）。

**当前 GUI 的配色与 AE 规范的差异**（待改）：
- 现在用 `0xFFC6C6C6` 灰底 → 应改 `0xFFCBCCD4`
- 现在边框 `0xFF8B8B8B` → 应改 `0xFF413F54`
- 联系度竖条 `0xFF2B2B2B` 底色 → 可按规范调整

---

## 7. 参考

- 完整规范：`参考模组/美术与表现设计/01-AE系列UI美术资源生成规范.md`（614 行，含绘制伪代码验证、JSON schema、35 个屏幕定义清单）
- 原始素材：`参考模组/Applied-Energistics-2/src/main/resources/assets/ae2/textures/guis/`
