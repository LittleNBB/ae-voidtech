# UI 契约（M2-002-B，按 AE2 源码对齐）

> **时效：B 局部过期** · 写于 2026-11-28 · 复核 2026-12-06 · 基准 `cc8eae2`
>
> **仍然有效**：AE2 源码取证方法与引用（`67d2a9b08`）、面板宽度 176 的来源、
> 槽位绘制配方、七色调色板 —— 这些是**逐像素对齐 AE2** 的结论，不随本项目代码变动。
>
> **已过期（三层，见下方原声明）**：
> ① 分面 I/O 配置已删（AD-13 → 固定「顶进/五面出」）；
> ② 升级入口已迁至独立终端（AD-12）；
> ③ **本文描述的是「旧的核心 GUI」。终端与队列抽屉是新东西，没有对应契约** ——
> 终端实际布局见 `docs/design/TERMINAL_ARCHITECTURE.md` 与 `QUEUE_GUI_DESIGN.md`。
>
> ⚠ **不要**用本文的数值去改终端布局 —— 那是另一套界面。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> **权威依据**：AE2 官方源码 `参考模组/Applied-Energistics-2/`（分支 `1.21.1`，commit `67d2a9b08`）+ `参考模组/美术与表现设计/01-AE系列UI美术资源生成规范.md`（原 `07-...`，2026-11-28 迁入美术分册）。
> **用户裁决**：「ae里是什么样的就什么样」。

> ## ⚠️ 部分内容已过期（2026-11-28）
>
> 本文提到的**分面 I/O 配置**（SideMode、面按钮、DATA_SIDE_0、六个面的输入/输出切换）
> **已从代码中删除**。现行设计是固定的「顶面输入、其余五面输出 FE」，
> 见 `docs/design/ARCH_DECISIONS.md` 的 **AD-13**。
>
> 另外**升级入口**已从核心 GUI 迁往独立的「虚空升级终端」（AD-12）。
>
> 本文其余内容（AE2 源码取证、能量核算、槽位配方等）仍然有效。
> 所有数值都必须能从 AE2 源码或 07 号文档定位到行，**禁止自创布局**。

---

## 1. AE2 的真实结构（先理解，再实现）

### 1.1 面板宽度 176 的来源

`07:220-227`：`9 列 × 18 步进 - 2 + 2×8 边距 = 160 + 16 = 176`。
**176 不可改**。

### 1.2 玩家背包是「底部锚定」，不是顶部落位

`common/player_inventory.json:3-25`：

```json
"PLAYER_INVENTORY": { "left": 8, "bottom": 84, "grid": "BREAK_AFTER_9COLS" },
"PLAYER_HOTBAR":    { "left": 8, "bottom": 26, "grid": "HORIZONTAL" }
```

`Position.java:89-95`：
```java
if (top != null)      y = top;
else if (bottom != null) y = bounds.getHeight() - bottom;   // ← 从底边向上量
```

所以 **`bottom` 是「距面板底边的距离」**，面板高度一变，背包自动贴着走。
`bottom: 84` → 3 行背包首行 y = H - 84；`bottom: 26` → 快捷栏 y = H - 26。
标题 `bottom: 95` → y = H - 95。

**换算校验**：H=168 时 → 背包 84 / 102 / 120、快捷栏 142、标题 73。
这正是**原版箱子 GUI**的坐标（`player_inventory.json` 就是照原版抄的）。✅

### 1.3 卡槽（升级槽）挂在面板**右外侧**

`common/common.json:9-13`：
```json
"upgrades": { "right": 2, "top": 0 }
```
`Position.java:84-85`：`x = bounds.getWidth() - right` → **x = 176 - 2 = 174**。
`top: 0` → y = 0。

`UpgradesPanel.java`（`appeng/client/gui/widgets/`）：

| 常量 | 值 | 行号 |
| --- | --- | --- |
| `SLOT_SIZE` | 18 | :49 |
| `PADDING` | 5 | :50 |
| `MAX_ROWS` | 8 | :51 |

面板整体尺寸（`:98-104`，1 个槽时）：
```
width  = 2*PADDING + ceil(1/8)*SLOT_SIZE = 10 + 18 = 28
height = 2*PADDING + min(8,1)*SLOT_SIZE  = 10 + 18 = 28
```
→ **卡槽底板 28×28，左上角在 (174, 0)**，占 `x 174..201`、`y 0..27`。

槽位对象坐标（`:112-125`，**注意与绘制差 4px**）：
```java
slotOriginX = this.x;              // :113  不含 PADDING
slotOriginY = this.y + PADDING;    // :114
slot.x = slotOriginX + 1;          // :121  → 174 + 1 = 175
slot.y = slotOriginY + 1;          // :122  → 0 + 5 + 1 = 6
```
→ **槽位对象在 (175, 6)**。

**这个 4px 错位是 AE 的刻意设计**（绘制用 `x+PADDING`，slot 用 `x`），必须两个值都照抄，只抄一个会错位。

AE 自己还用 `fill` 画 AE 风格的白线框（`:161-165`，色 `0XFFf2f2f2`）—— 这是 AE 官方对零 PNG 的授权先例。

### 1.4 AE2 的面板高度不是固定的

从 `screens/*.json` 实测（`srcRect` 第三个值）：
`168`（me_chest / vibration_chamber / io_port / qnb / network_tool / wireless_access_point）、
`178`（inscriber）、`186`~`190`、`199`、`201`（drive）、`207`（interface）、`215`（pattern_provider）、
`253`（cell_workbench / io_bus / storage_bus / formation_plane）。

**结论：AE 的面板高度由内容决定，而背包永远底部锚定。**所以我们可以按自己的内容取高，只要背包用 `bottom` 锚定即可 —— 这不是偏离 AE，这正是 AE 的做法。

---

## 2. 本项目的几何（top 区按我们的内容，底部按 AE 规则）

我们比 AE 机器多出「7 行升级列表 + 六面按钮」，AE 没有对应物，所以内容区高度按需取，**底部三段严格照 AE**。

```java
// ---- 面板 ----
imageWidth  = 176          // AE 硬规则，不可改
imageHeight = 260          // 由内容决定（AE 自身跨度 168~253，260 同量级）

// ---- 底部三段：严格 AE 规则（距底边量）----
INV_TOP     = imageHeight - 84   // = 176  主背包 3 行：176 / 194 / 212
HOTBAR_TOP  = imageHeight - 26   // = 234  快捷栏 1 行
INV_TITLE_Y = imageHeight - 95   // = 165  "物品栏" 标签
INV_LEFT    = 8
SLOT_STEP   = 18

// ---- 卡槽：严格 AE 规则（right:2 / top:0）----
CARD_PANEL_LEFT = imageWidth - 2   // = 174   28×28 底板左上角
CARD_PANEL_TOP  = 0
CARD_SLOT_LEFT  = 175              // = 174 + 0 + 1
CARD_SLOT_TOP   = 6                // = 0 + 5 + 1

// ---- 内容区（我们自己的，y 0..160）----
STATUS_Y    = 20           // 3 行状态，行距 12 → 20 / 32 / 44
STATUS_STEP = 12
SEPARATOR_Y = 52
COL_X       = 34

ROW_Y    = 58              // 7 行升级列表
ROW_STEP = 12
BTN_H    = 12
MAX_ROWS = 7
// 行首：58 / 70 / 82 / 94 / 106 / 118 / 130；末行按钮 [129,141)

SIDE_BTN_X = 90            // 六面按钮
SIDE_BTN_Y = 148
SIDE_BTN_W = 12
SIDE_BTN_H = 12
// 占 148..160

CONTACT_LABEL_Y = 150      // 联系度文字（8px → 150..158）

BAR_X = 10                 // 联系度竖条
BAR_Y = 20
BAR_W = 16
BAR_H = 110                // 占 20..130
```

**纵向核算**：
- 末行升级按钮底 141 → 面按钮 148，**空 7px** ✅
- 面按钮底 160 → 背包标题 165，**空 5px** ✅
- 背包末行(212)填充底 227 → 快捷栏 234 ✅（同原版间距）
- 快捷栏填充底 249 → 面板底边框 259 ✅（同原版 10px 间距）

---

## 3. 调色板（07:25-33 原件，全项目唯一色源）

新建 `src/main/java/dev/voidcore/client/VoidPalette.java`：

```java
public final class VoidPalette {
    // 07:27 面板填充
    public static final int PANEL      = 0xFFCBCCD4;
    // 07:28 槽位填充
    public static final int SLOT       = 0xFFADB0C4;
    // 07:29 高光/描边（顶部与左侧 1px、槽位上沿）
    public static final int HIGHLIGHT  = 0xFFF2F2F2;
    // 07:30 纯白（仅图标）
    public static final int WHITE      = 0xFFFFFFFF;
    // 07:31 外描边/主文字
    public static final int OUTLINE    = 0xFF413F54;
    // 07:32 底部 2px 阴影/次文字
    public static final int SHADOW     = 0xFF878FA5;
    // 07:33 内凹线
    public static final int INNER      = 0xFF9A9FB4;
    // 07:46 第 8 色，仅用于禁用态/深度凹陷（允许）
    public static final int DISABLED   = 0xFF696D88;

    private VoidPalette() {}
}
```

**硬要求**：`PowerCoreScreen` 里原有的 13 个颜色常量与 `contactColor()` 全部删除，一律改用 `VoidPalette.*`。禁止任何颜色字面量残留。

### 3.1 状态色怎么办（用户裁决：7 色为主，状态色降饱和保留）

六面按钮的三态**不再引入新色相**，改为「同一调色板内的明度/饱和度区分 + 文字」：

| 态 | 填充 | 说明 |
| --- | --- | --- |
| `DISABLED` | `DISABLED` (#696D88) | 第 8 色，07:46 明确允许用于禁用态 |
| `INPUT` | `SLOT` (#ADB0C4) | 常规可用态 |
| `FE_OUTPUT` | `WHITE` (#FFFFFF) | 07:30 纯白，作「已激活」高亮 |

文字色：底色为 `WHITE` 时用 `OUTLINE`，否则用 `PANEL`。
**理由**：这既满足「7 色为主」，又让三态在视觉上可分辨，符合 07「高饱和色只用于选中态」的精神（`07:65`）。

### 3.2 联系度竖条（禁止渐变，四档硬切）

```java
static int contactTier(int permille) {
    if (permille >= 750) return VoidPalette.HIGHLIGHT;
    if (permille >= 500) return VoidPalette.SLOT;
    if (permille >= 250) return VoidPalette.SHADOW;
    return VoidPalette.DISABLED;
}
```
轨道底用 `DISABLED`。**不要平滑插值**（07 铁律：禁止渐变）。

---

## 4. 槽位绘制（07:236-241 逐像素验证配方）

```java
/** left/top 直接取自布局；高光画在 top-1。所有槽位（卡槽 + 36 背包格）必须共用此方法。 */
public static void drawSlot(GuiGraphics g, int left, int top) {
    g.fill(left, top - 1, left + 18, top,      VoidPalette.HIGHLIGHT); // ① 高光 18×1 @ top-1
    g.fill(left, top,     left + 16, top + 1,  VoidPalette.INNER);     // ② 内凹 16×1 @ top
    g.fill(left, top + 1, left + 16, top + 16, VoidPalette.SLOT);      // ③ 填充 16×15
}
```
细节（07:213-218）：高光跨 **18**、内凹跨 **16**、填充 **16×15**、步进 **18**。

---

## 5. 卡槽底板绘制（复刻 AE 的 28×28 面板）

AE 原版是 `extra_panels.png` 九宫格 blit + `states.png` 图标。零 PNG 复刻：

```java
static void drawCardPanel(GuiGraphics g, int left, int top) {
    // 28×28：2*PADDING(5) + 18
    int w = 28, h = 28;
    g.fill(left,     top,     left + w, top + h, VoidPalette.PANEL);
    // AE UpgradesPanel.java:162-165 的官方 fill 描边先例（色 #F2F2F2）
    g.fill(left,     top,     left + w, top + 1, VoidPalette.HIGHLIGHT);         // 顶
    g.fill(left,     top + h - 1, left + w, top + h, VoidPalette.HIGHLIGHT);     // 底
    g.fill(left,     top,     left + 1, top + h, VoidPalette.HIGHLIGHT);         // 左
    g.fill(left + w - 1, top, left + w, top + h, VoidPalette.HIGHLIGHT);         // 右
    // 里面一个标准 18 步进槽位
    drawSlot(g, left + 5, top + 5);   // ← PADDING=5（曾误写 +6，见下方勘误）
}
```

> **勘误（v3）**：本节初版代码行写的是 `drawSlot(left + 6, top + 6)`，与紧随其后的核算
> `drawSlot(g, 179, 5)` 自相矛盾。**以核算为准：`+5`**，因为 AE `UpgradesPanel.java:135`
> 的绘制原点是 `x + PADDING`（5），`+6` 会得到 5px 错位，那已经不是 AE 的行为。

**AE 额外画的 4 条外扩白线**（`UpgradesPanel.java:162-165` 原文）：
```java
guiGraphics.hLine(slotOriginX - 4, slotOriginX + 11, slotOriginY, 0XFFf2f2f2);
guiGraphics.hLine(slotOriginX - 4, slotOriginX + 11, slotOriginY + (SLOT_SIZE * slotCount) - 1, 0XFFf2f2f2);
guiGraphics.vLine(slotOriginX - 5, slotOriginY - 1, slotOriginY + (SLOT_SIZE * slotCount), 0XFFf2f2f2);
guiGraphics.vLine(slotOriginX + 12, slotOriginY - 1, slotOriginY + (SLOT_SIZE * slotCount), 0XFFf2f2f2);
```
这**不是**围着 28×28 底板的矩形，而是比底板更宽的一圈「括号」（水平跨 16px、竖直在 `x=174` 与 `x=191`）。
必须照抄：AE 里就是这样。
注意 `hLine`/`vLine` 是**闭区间**，`GuiGraphics.fill` 是**右开区间**，换算时端点要 +1。

---

## 6. 面板边框（07:156-180 六步）

```java
static void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
    g.fill(x,     y,     x + w,     y + h,     VoidPalette.OUTLINE);   // 1) 全铺描边
    g.fill(x + 1, y + 1, x + w - 1, y + h - 1, VoidPalette.PANEL);     // 2) 填充
    g.fill(x + 1, y + 1, x + w - 1, y + 2,     VoidPalette.HIGHLIGHT); // 3) 顶高光
    g.fill(x + 1, y + 1, x + 2,     y + h - 1, VoidPalette.HIGHLIGHT); // 4) 左高光
    g.fill(x + w - 2, y + 1, x + w - 1, y + h - 1, VoidPalette.HIGHLIGHT); // 5) 右高光（无阴影）
    g.fill(x + 1, y + h - 4, x + w - 1, y + h - 3, VoidPalette.HIGHLIGHT); // 6) 底部高光
    g.fill(x + 1, y + h - 3, x + w - 1, y + h - 1, VoidPalette.SHADOW);    // 7) 底部 2px 阴影
    g.fill(x,     y + h - 1, x + w,     y + h,     VoidPalette.OUTLINE);   // 8) 底部描边
}
```
**右侧没有阴影**（07:468 明确要求的不对称，不要「修正」成对称）。

---

## 7. 菜单侧（PowerCoreMenu）

### 7.1 槽位顺序契约（极重要）

```
index 0      : 卡槽（SlotItemHandler → BE 的 cardHandler）
index 1..27  : 玩家主背包 27 格
index 28..36 : 玩家快捷栏 9 格
共 37 个
```

服务端与客户端**槽位数量与顺序必须完全一致**，否则点击会越界。

### 7.2 客户端槽位问题（必须正确处理，这是最容易崩的地方）

`PowerCoreMenu` 有两个构造路径：服务端（`core != null`）、客户端（`core == null`，从 buffer 重建）。

**两边都必须加满 37 个槽位。** 客户端没有真实 BE，所以：
- 客户端构造时创建一个占位的 `ItemStackHandler(1)` 给卡槽用
- 该占位 handler **不参与任何业务逻辑**（真正的卡状态由 BE 通过 NBT/数据同步决定）

```java
// 字段
@Nullable private final PowerCoreBlockEntity core;   // 已有
private final IItemHandler clientCardPlaceholder;    // 仅客户端非 null

// 服务端构造
this.addSlot(new SlotItemHandler(core.getCardHandler(), 0, CARD_SLOT_LEFT, CARD_SLOT_TOP) {
    @Override public boolean mayPlace(ItemStack s) { return s.is(ModItems.VOID_COMPAT_CARD.get()); }
    @Override public int getMaxStackSize() { return 1; }
});

// 客户端构造：同样的坐标，换成占位 handler
this.addSlot(new SlotItemHandler(placeholder, 0, CARD_SLOT_LEFT, CARD_SLOT_TOP) {
    @Override public boolean mayPlace(ItemStack s) { return false; } // 客户端不做本地预测
    @Override public int getMaxStackSize() { return 1; }
});
```

**`mayPlace` 必须与 `PowerCoreBlockEntity.cardHandler.isItemValid`（`PowerCoreBlockEntity.java:192-194`）同源判据**（都判 `VOID_COMPAT_CARD`），否则出现「GUI 让放 / 漏斗不让放」。

### 7.3 玩家背包 36 格（AE 规则）

```java
for (int row = 0; row < 3; row++)
    for (int col = 0; col < 9; col++)
        this.addSlot(new Slot(playerInventory, col + row * 9 + 9,
                INV_LEFT + col * SLOT_STEP, INV_TOP + row * SLOT_STEP));

for (int col = 0; col < 9; col++)
    this.addSlot(new Slot(playerInventory, col,
            INV_LEFT + col * SLOT_STEP, HOTBAR_TOP));
```

### 7.4 `quickMoveStack`

```java
CARD_SLOT_INDEX = 0
INV_START       = 1
INV_END         = 37
```

- 从卡槽移出 → 找背包空位
- 从背包移入 → 仅当物品是 `VOID_COMPAT_CARD` 才进卡槽
- 其他物品 → 返回 `EMPTY`（本菜单没有别的容器槽）

### 7.5 `renderLabels` 恢复库存标签

```java
g.drawString(this.font, this.playerInventoryTitle, INV_LEFT, INV_TITLE_Y, VoidPalette.OUTLINE, false);
```
（标题 key `container.inventory`，AE 用 `bottom:95` 定位，见 `player_inventory.json:16-23`）

---

## 7.5 吞吐瓶颈诊断（正式 GUI 需求，2026-11-28 裁决）

> **来源**：`docs/research/ENERGY_ECONOMY_RESULTS.md` §7 的模拟发现 ——
> 当 `Q_supply < Q_throughput` 时，`q_actual = min(...)` 被供料钉死，
> **升吞吐的收益恰好为零**。玩家会花钱买一个什么都不做的升级。

这与旧模型「升带宽反而掉联系」是同一类问题，必须由 GUI 主动告知。

### 7.5.1 必须显示的三个数

| 项 | 来源 | 说明 |
|---|---|---|
| 外部供料 `Q_supply` | 实际观测（EMA 或瞬时） | 物品/tick |
| 核心吞吐 `Q_throughput` | `CoreMath.bandwidth()` | 物品/tick |
| **实际吞吐 `Q_actual`** | `min(前两者)` | 物品/tick |

### 7.5.2 必须给出的判定

| 条件 | 判定文案 | 建议提示 |
|---|---|---|
| `Q_supply < Q_throughput` | **外部供料不足** | 提高核心吞吐不会增加联系增长速度，请先改善物质供应 |
| `Q_supply > Q_throughput` | **核心吞吐受限** | 提高核心吞吐可以直接加快增长 |
| 两值接近（差值 < 5%） | **均衡** | 两者都还可以继续提升 |
| `Q_actual == 0` | **无输入** | 联系度正在下降（1000 秒后到达新目标） |

### 7.5.3 为什么这是硬需求而不是优化

模拟给出的事实：供料 1 时，吞吐从 1 升到 64，`q_actual` **恒为 1**。
玩家看到的是「买了升级，什么都没变」。

不给诊断，这就是一个**隐性陷阱**。它比任何数值不平衡都更伤体验，
因为玩家无法从任何界面信息推断出自己买错了方向。

### 7.5.4 验收

| 场景 | 通过标准 |
|---|---|
| 供料 8 / 吞吐 32 | 显示「外部供料不足」，且明说升吞吐无效 |
| 供料 64 / 吞吐 8 | 显示「核心吞吐受限」 |
| 供料 32 / 吞吐 32 | 显示「均衡」 |
| 无供料 | 显示「无输入」+ 衰减倒计时 |

---

## 8. 自检清单

- [ ] `PowerCoreScreen` 内零颜色字面量，全部 `VoidPalette.*`
- [ ] `imageWidth==176`、`imageHeight==260`
- [ ] 背包用 `imageHeight - 84` / `- 26` / `- 95` 计算（**不是写死 top**）
- [ ] 卡槽底板在 `x=174`、槽位对象在 `(175, 6)`
- [ ] 37 个槽位，顺序：卡槽 0、背包 1..36
- [ ] 客户端与服务端槽位数均为 37
- [ ] `drawSlot` 被 37 个槽位共用
- [ ] 面板右侧无阴影、底部 2px 阴影
- [ ] `quickMoveStack` 双向可用
- [ ] 库存标签已绘制
- [ ] `build` 绿、`ISOLATION violations=0`

---

## 9. 变更记录

| 日期 | 变更 |
| --- | --- |
| 2026-11-27 v1 | 自创 176×236/256/288 内嵌布局 —— **作废**，方向错误 |
| 2026-11-27 v2 | 按 AE2 源码重写：面板 176×260、背包 bottom 锚定、卡槽挂右侧 `right:2`、调色板对齐 07 原件 |
