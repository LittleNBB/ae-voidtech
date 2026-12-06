# AE2 升级槽 UI 取证与 void-core UI 重审

> **时效：B 局部过期（取证部分有效）** · 取证 2026-11-28 · 复核 2026-12-06
>
> **仍然有效**：对 AE2 源码 `67d2a9b08` 的槽位取证 —— 这是从外部源码读出来的，不随本项目变动。
> **已过期**：对 void-core 现状的重审结论 —— 之后 IR 重建了 GUI、迁出升级入口、新增终端三页签。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> 目标环境：**MC 1.21.1 / NeoForge 21.1.249 / Java 21**（`build.gradle:62` `neoForge.version = neo_version`，`build.gradle:50` toolchain 21）
> AE2 取证基线：`参考模组/Applied-Energistics-2/`，分支 `1.21.1`，commit `67d2a9b08`（已由宿主验证）

> ## ⚠️ 部分内容已过期（2026-11-28）
>
> 本文提到的**分面 I/O 配置**（SideMode、面按钮、DATA_SIDE_0、六个面的输入/输出切换）
> **已从代码中删除**。现行设计是固定的「顶面输入、其余五面输出 FE」，
> 见 `docs/design/ARCH_DECISIONS.md` 的 **AD-13**。
>
> 另外**升级入口**已从核心 GUI 迁往独立的「虚空升级终端」（AD-12）。
>
> 本文其余内容（AE2 源码取证、能量核算、槽位配方等）仍然有效。
> 判据文档：`参考模组/美术与表现设计/01-AE系列UI美术资源生成规范.md`（614 行）
> **编号说明**：该文档原名 `参考资料与实现要点/07-AE系列UI美术资源生成规范.md`，2026-11-28 迁入美术分册并改号为 **01**（内容一字未改）。**下文所有 `07:行号` 形式的引用指的都是这份文档**，简称沿用 **07** 以免打乱既有锚点。
> 取证日期：2026-11-27。方法顺序严格遵守：**官方源码 → API 文档 → 调用链 → 最后才考虑反编译**。本文全部结论来自逐行阅读官方源码，**未使用反编译**（无一项需要兜底）。
>
> ⚠️ **文件变动提示**：审读期间 `void-core/PowerCoreScreen.java` 被原作者并行改动（514 → 540 行）。本文行号**已按 540 行版校准**；定位时请优先用**常量名**（`PANEL_BG`、`ROW_STEP` 等，均未改名），行号仅作参考。

---

## 0. 一句话结论

**用户的前提有一处需要纠正、一处完全成立。**

- **成立**：FE 兼容卡（`VoidCompatCardItem`）在语义上确实等同 AE 加速卡 —— AE2 判「这是不是升级卡」的唯一判据就是 `instanceof UpgradeCardItem`（`appeng/api/upgrades/Upgrades.java:141-152`），任何走 `Upgrades.createUpgradeCardItem()` 创建的物品都自动获得槽位准入，**不存在按卡种类区分的分支**。
- **需纠正**：AE2 的那个「升级槽 UI」**不是**自己拿 `fill` 画的纯色格 —— 它是 `extra_panels.png` 的九宫格 blit（`UpgradesPanel.java:53,219-246`）**再叠一层** `states.png` 的 16×16 图标（`Icon.java:190` + `AEBaseScreen.java:834-838`）。**照抄 AE2 的绘制路径 = 必须出 2 张 PNG**。
- **出路**：07 号文档已经逐像素给出该图标的**纯色等价配方**（07:236-241，与 `drive.png` 对比 274/274 像素零差异），所以「零 PNG」目标是可达的 —— 但**依据是 07 的配方，不是 UpgradesPanel 的代码**。这两者不能混为一谈。
- **最关键的现状**：`PowerCoreMenu` 当前**一个 `Slot` 都没有**（`PowerCoreMenu.java:222-225` `quickMoveStack` 直接返回 EMPTY），`PowerCoreScreen` 也**不绘制任何槽位**。所谓「已完工 UI」是「按钮驱动、无物品槽位」的 M1 形态；**加卡槽不是改样式，是引入一整套此前不存在的机制**（Slot 注册 + 玩家背包槽位 + 拾取/放回路径）。

---

## 1. AE2 升级槽的实际实现（源码取证，含 path:line）

所有路径省略公共前缀 `参考模组/Applied-Energistics-2/`。

### 1.1 槽位几何：具体算式与源码行号

`src/main/java/appeng/client/gui/widgets/UpgradesPanel.java`

| 常量 | 值 | 行号 |
|---|---|---|
| `SLOT_SIZE` | **18** | 49 |
| `PADDING` | **5** | 50 |
| `MAX_ROWS` | **8** | 51 |

**① 面板整体尺寸**（`getBounds()`，L98-104）：

```
height = 2 * PADDING + min(MAX_ROWS, slotCount) * SLOT_SIZE
       = 10 + min(8, count) * 18
width  = 2 * PADDING + ceil(slotCount / MAX_ROWS) * SLOT_SIZE
       = 10 + ceil(count / 8) * 18
```

即：**单槽面板 = 28 宽 × 28 高**（10+18）。**每 8 个槽换一列**，列宽步进 18（L102 的 `(slotCount + MAX_ROWS - 1) / MAX_ROWS` 是整数向上取整）。

**② 单槽相对坐标**（`drawBackgroundLayer()`，L135-144）：

```
slotOriginX = screenOrigin.X + this.x + PADDING          // L135
slotOriginY = screenOrigin.Y + this.y + PADDING          // L136
row = i % MAX_ROWS    // L140
col = i / MAX_ROWS    // L141
x   = slotOriginX + col * SLOT_SIZE                       // L143
y   = slotOriginY + row * SLOT_SIZE                       // L144
```

**关键方向**：L139 注释原文 `Unlike other UIs, this is drawn top-to-bottom,left-to-right` —— **先竖排 8 个，再开第二列**，不是常见的先行后列。

**③ 槽位对象本身的 x/y（决定物品与命中框）**（`updateBeforeRender()`，L112-125）：

```
slotOriginX = this.x                 // L113（注意：不含 PADDING）
slotOriginY = this.y + PADDING       // L114
slot.x = slotOriginX + 1             // L121
slot.y = slotOriginY + 1             // L122
slotOriginY += SLOT_SIZE             // L123
```

**这是全部几何里最反直觉的一处**：`drawBackgroundLayer` 用 `x + PADDING`（即 +5），而 `updateBeforeRender` 用 `x`（+0）再加 1。两者**故意错开 4 px** —— 因为绘制侧画的是「含边框的整块面板底」，而 slot.x/y 只对准内部那 16×16 的格子。**照抄时必须两个值都抄**，只抄一个就会出现「格子和物品差 4 px」的经典错位。

**④ 面板锚定方式**（决定它在屏幕上落在哪）：

- `src/main/resources/assets/ae2/screens/common/common.json:9-13`：`"upgrades": { "right": 2, "top": 0 }`
- `src/main/java/appeng/client/gui/style/Position.java:79-98`：
  ```java
  if (left != null)      x = left;
  else if (right != null) x = bounds.getWidth() - right;   // L84-85
  if (top != null)        y = top;                          // L89-90
  return new Point(x, y).move(bounds.getX(), bounds.getY()); // L97
  ```
- `src/main/java/appeng/client/gui/WidgetContainer.java:183-187`：组合控件用 `relativeBounds = new Rect2i(0, 0, bounds.getWidth(), bounds.getHeight())` 解析，**所以 right 是相对「对话框宽」而非屏幕**。

**结论算式**：`panelX = imageWidth - 2`，`panelY = 0`。对 176 宽面板即 **x = 174**，面板体宽 28 → 占 `174..201`，**横向越出 176 的背景之外约 26 px**。这不是 bug，而是 AE2 的刻意设计：升级栏是**贴在主面板右边缘外侧的独立竖条**（07:336 也记了这点：「`upgrades` 面板用 `right: 2` 锚定 —— 升级栏粘右边」）。对 176 宽的机器 GUI（如 `inscriber.json:8-11` 声明 `srcRect [0,0,176,178]`），升级格确实画在背景框**外面**。

> ⚠️ 这一段是从代码推导的精确算式，未做截图比对（见 §5）。

**⑤ 一个真实的不一致（照抄别抄进去）**：
- 布局/放置走 `slot.isActive()`（L117 `if (!slot.isActive()) continue;`）
- 绘制与计数走 `AppEngSlot.isSlotEnabled()`（L252-259 `getUpgradeSlotCount()`）

`AppEngSlot.isActive()` 是 `isSlotEnabled() && active`（`appeng/menu/slot/AppEngSlot.java:195-198`）。两个开关不同源，理论上可以出现「算了这一格但没放这一格」。AE2 自己没踩到只是因为没人同时动这两个标志。**自研时用一个计数来源即可。**

### 1.2 绘制方式：贴图，不是 `fill`

**槽位底图 = 贴图九宫格**（`UpgradesPanel.java`）：

```java
private static final Blitter BACKGROUND = Blitter.texture("guis/extra_panels.png", 128, 128);   // L53
private static final Blitter INNER_CORNER = BACKGROUND.copy().src(12, 33, SLOT_SIZE, SLOT_SIZE); // L54
```

`drawSlot()` L219-246 的核心：源点从 `PADDING,PADDING`（=5,5）起，按四边布尔值往外扩源矩形：

```
srcX=5, srcY=5, srcWidth=18, srcHeight=18                    // L221-224
borderLeft  → x -= 5; srcX = 0;    srcWidth  += 5            // L226-230
borderRight →                     srcWidth  += 5            // L231-233
borderTop   → y -= 5; srcY = 0;    srcHeight += 5            // L234-238
borderBottom→                     srcHeight += 5 + 2        // L239-241   ← 注意 +2
BACKGROUND.src(...).dest(x, y).blit(guiGraphics);            // L243-245
```

底部多给 **2 px**（L240 `PADDING + 2`）—— 与 07:145-154 实测的「底部 2px `#878FA5` 阴影、右侧没有」完全对应。**AE2 的九宫格在此处确认了 07 的不对称结论。**

贴图实体存在：`src/main/resources/assets/ae2/textures/guis/extra_panels.png`（**实测 128×128，877 字节**，与 L53 声明的纹理尺寸一致）。槽位本体像素位于该图 `(5,5)` 起。

**另有一层纯色框线**（`UpgradesPanel.java:161-165`）：

```java
guiGraphics.hLine(slotOriginX - 4, slotOriginX + 11, slotOriginY,     0XFFf2f2f2); // L162
guiGraphics.hLine(slotOriginX - 4, slotOriginX + 11, slotOriginY + (SLOT_SIZE * slotCount) - 1, 0XFFf2f2f2); // L163
guiGraphics.vLine(slotOriginX - 5, slotOriginY - 1, slotOriginY + (SLOT_SIZE * slotCount), 0XFFf2f2f2);      // L164
guiGraphics.vLine(slotOriginX + 12, slotOriginY - 1, slotOriginY + (SLOT_SIZE * slotCount), 0XFFf2f2f2);     // L165
```

**`0xFFF2F2F2` 硬编码**（L162 字面量写作 `0XFFf2f2f2`）—— 这是源码级别的铁证：AE2 自己在代码里也会用 `fill` 画 AE 风格边框，且用的正是 07 表里的高光色 `#F2F2F2`（07:29）。**这直接支持「void-core 用 fill 完全合法」，不是自创。**

**槽位图标第 2 层 = `states.png` 的 16×16 图标**：

- `src/main/java/appeng/client/gui/Icon.java:190`：`BACKGROUND_UPGRADE(240, 208),`
- `Icon.java:224-226`：`TEXTURE = AppEng.makeId("textures/guis/states.png")`，`TEXTURE_WIDTH/HEIGHT = 256`
- `Icon.java:228-241`：默认构造宽高 **16×16**，`getBlitter()` 即 `src(240,208,16,16)`
- 贴图实体存在：`src/main/resources/assets/ae2/textures/guis/states.png`
- 绘制点：`src/main/java/appeng/client/gui/AEBaseScreen.java:829-839`
  ```java
  if ((s.renderIconWithItem() || is.isEmpty()) && s.isSlotEnabled() && s.getIcon() != null) { // L834
      s.getIcon().getBlitter().dest(s.x, s.y).opacity(s.getOpacityOfIcon()).blit(guiGraphics); // L835-838
  }
  ```
  **图标只在槽为空时画**（`is.isEmpty()`），画在 `slot.x, slot.y`（16×16 对齐），所以它**不越界、不参与 18px 步进**。

**小结：AE2 一个升级槽 = 九宫格底（extra_panels.png）+ 空槽图标（states.png）+ 面板级 4 条 fill 边框。三层。**（`renderIconWithItem()` 默认 `false`，见 `AppEngSlot.java:234-236`。）

### 1.3 交互：什么能放进槽里

判定链完整如下，**四道门，全部在 `mayPlace` 内串联**：

`src/main/java/appeng/menu/slot/RestrictedInputSlot.java`

```java
@Override
public boolean mayPlace(ItemStack stack) {            // L82
    if (!this.getMenu().isValidForSlot(this, stack)) return false;   // L83-85  门①：菜单级白名单
    if (stack.isEmpty())                             return false;   // L87-89
    if (stack.getItem() == Items.AIR)                return false;   // L91-93
    if (!super.mayPlace(stack))                      return false;   // L95-97  门②：AppEngSlot
    if (!this.isAllowEdit())                         return false;   // L99-101 门③：可编辑开关
    switch (this.which) {
        ...
        case UPGRADES:                                            // L168
            return Upgrades.isUpgradeCardItem(stack);             // L169  门④：类型判据
        default:
            break;
    }
    return false;                                                 // L174
}
```

- 构造时绑定「槽位品类」：`RestrictedInputSlot(PlacableItemType valid, InternalInventory inv, int invSlot)`，`this.which = valid; this.setIcon(valid.icon);`（L58-62）
- 品类枚举：`UPGRADES(Icon.BACKGROUND_UPGRADE)`（L241）—— 面板底色图标与准入判据在**同一个 enum 项**上绑定，这是 AE2 保证「看起来能放什么 = 实际能放什么」的机制。
- **不是 `instanceof IUpgradeModule`**，见 §1.7。

**额外一道服务端过滤**（数量上限，不在 `mayPlace` 里）：
`src/main/java/appeng/api/upgrades/UpgradeInventory.java:112-124`

```java
private class UpgradeInvFilter implements IAEItemFilter {
    public boolean allowExtract(InternalInventory inv, int slot, int amount) { return true; }  // L115-117
    public boolean allowInsert(InternalInventory inv, int slot, ItemStack itemstack) {        // L120
        var cardItem = itemstack.getItem();                                                   // L121
        return getInstalledUpgrades(cardItem) < getMaxInstalled(cardItem);                     // L122
    }
}
```

即：**「类型对」≠「能塞」**。已经装了 N 张、机器上限也是 N 时，第 N+1 张照样会被拒。`getMaxInstalled` 见 `UpgradeInventory.java:61-64` → `Upgrades.getMaxInstallable(...)`（`Upgrades.java:94-105`，查不到关联直接返回 0）。

### 1.4 面板展开/收起：**不存在折叠机制**

明确证伪的四处：

1. `setSize(int, int)` 是**空实现**，L89-92，注释原文 `Size of upgrades panel cannot be set via JSON`。
2. `getBounds()` 完全由 `getUpgradeSlotCount()` 决定（L98-104），没有任何 `expanded/collapsed` 字段或 `isVisible()` 开关。
3. 槽数变化靠外部触发：`getUpgradeSlotCount()` 的 javadoc（L248-251）说「cell workbench 会根据格子里放的存储元件动态改变启用槽数」—— 变的是**槽数**，不是**折叠状态**。
4. 布局重算的唯一入口是每帧 `updateBeforeRender()`（L112-125）重写 `slot.x/y`；没有动画、没有插值、没有缓动。

`UpgradesPanel` 整个类（262 行）无 `tick()`、无 `animation`、无 `progress` 相关字段。

**旁证**：`ToolboxPanel` 是另一个独立组合控件（`src/main/java/appeng/client/gui/widgets/ToolboxPanel.java`，85 行），同样是固定 `bounds`（L46/L55/L60），也无折叠。

> 结论：**「面板展开/收起」在 AE2 的升级栏里根本不存在。** 若 void-core 想要折叠，那是新设计，没有 AE2 依据可抄 —— 不要写成「参考 AE 源码」。

### 1.5 tooltip：有，且是**面板级**不是槽级

`UpgradesPanel.java:204-217`：

```java
@Nullable
@Override
public Tooltip getTooltip(int mouseX, int mouseY) {      // L206
    if (getUpgradeSlotCount() == 0) return null;          // L207-209
    List<Component> tooltip = this.tooltipSupplier.get(); // L211
    if (tooltip.isEmpty()) return null;                   // L212-214
    return new Tooltip(tooltip);                          // L216
}
```

**注意 `mouseX/mouseY` 两个参数在方法体里一次都没用到** —— 只要鼠标在面板 bounds 内（由 `WidgetContainer` 按 `getBounds()` 区域判定），就整体返回同一条提示。**没有 per-slot hover tooltip。**

文案来源 `src/main/java/appeng/client/gui/implementations/UpgradeableScreen.java:54-63`：

```java
private List<Component> getCompatibleUpgrades() {                       // L58
    var list = new ArrayList<Component>();
    list.add(GuiText.CompatibleUpgrades.text());                        // L60
    list.addAll(Upgrades.getTooltipLinesForMachine(menu.getUpgrades().getUpgradableItem())); // L61
    return list;
}
```

**文案 key 已落地核实**：
- `src/main/java/appeng/core/localization/GuiText.java:50`：`CompatibleUpgrades("Compatible Upgrades:")`
- `GuiText.java:284`：`this.root = "gui.ae2";`，`GuiText.java:300-303`：`getTranslationKey() => root + '.' + name()`
- →**key = `gui.ae2.CompatibleUpgrades`**
- 实际语言值：`src/generated/resources/assets/ae2/lang/en_us.json:310`：`"gui.ae2.CompatibleUpgrades": "Compatible Upgrades:",` ✅
- 单卡条目 key：`GuiText.java:49` `CompatibleUpgrade("%s (%s)")` → `gui.ae2.CompatibleUpgrade`（en_us.json:309），由 `Upgrades.java:170-179` 按「卡片名 + 最大数量」生成。

无参数版构造（L67-69）走 `Collections::emptyList`，即**不传 supplier 就没有任何 tooltip**；只有传 `IUpgradeableObject`（L71-73）或显式 supplier（L75-78）才有。

### 1.6 `UpgradeableMenu` 的槽位注册

**注册点（唯一的实现）**：`src/main/java/appeng/menu/AEBaseMenu.java:1017-1023`

```java
protected final void setupUpgrades(IUpgradeInventory upgrades) {                       // L1017
    for (int i = 0; i < upgrades.size(); i++) {                                        // L1018
        var slot = new RestrictedInputSlot(RestrictedInputSlot.PlacableItemType.UPGRADES, upgrades, i); // L1019
        slot.setNotDraggable();                                                          // L1020
        this.addSlot(slot, SlotSemantics.UPGRADE);                                       // L1021
    }
}
```

- `Slot` 子类 = **`RestrictedInputSlot`**（不是 `SlotItemHandler`，不是匿名内部类），品类固定 `UPGRADES`。
- `setNotDraggable()`：禁止拖拽批量放入（一条一条放）。
- 语义 = `SlotSemantics.UPGRADE`（`appeng/menu/SlotSemantics.java:85`：`register("UPGRADE", false)`）。

**调用链**（`src/main/java/appeng/menu/implementations/UpgradeableMenu.java`）：

```
构造 UpgradeableMenu(...)                                    L60
 ├─ this.setupInventorySlots();                              L69
 ├─ this.setupUpgrades();                                    L74   ← 注释 L71-73：必须在 config 槽之前
 │    └─ setupUpgrades(this.getHost().getUpgrades());        L93-95
 └─ this.setupConfig();                                      L75
```

**顺序是有语义的**，L66-73 注释原文：真实库存必须先发给客户端，「因为有些方块（如 cell workbench）的升级数量取决于插入的元件」；且 `Upgrade slots MUST be added before the config slots that depend on them`。

**客户端侧**（`UpgradeableScreen.java:46-48`）：

```java
this.widgets.add("upgrades", new UpgradesPanel(
        menu.getSlots(SlotSemantics.UPGRADE),        // L47
        this::getCompatibleUpgrades));               // L48
```

—— **把菜单里所有 `UPGRADE` 语义的槽整体交给面板**，面板自行排版。客户端**不单独计算**每个槽的 x/y，全靠 1.1 的算式。

**`quickMoveStack` 的归位逻辑**：`AEBaseMenu.java:396-504`

```java
public ItemStack quickMoveStack(Player player, int idx) {                   // L397
    if (isClientSide()) return ItemStack.EMPTY;                             // L398-400
    var clickSlot = this.slots.get(idx);                                    // L402
    if (!clickSlot.mayPickup(player)) return ItemStack.EMPTY;               // L405-407
    ...
    boolean fromPlayerSide = isPlayerSideSlot(clickSlot);                   // L414
    ...
    stackToMove = quickMoveToOtherSlots(stackToMove, isPlayerSideSlot(clickSlot)); // L433
```

目的地筛选 `AEBaseMenu.java:481-504`：

```java
destinationSlots.sort(Comparator.comparingInt(this::getQuickMovePriority).reversed()); // L491
...
protected boolean isValidQuickMoveDestination(Slot candidateSlot, ItemStack stackToMove, boolean fromPlayerSide) { // L498
    return isPlayerSideSlot(candidateSlot) != fromPlayerSide     // L500  跨侧
            && !(candidateSlot instanceof FakeSlot)              // L501
            && !(candidateSlot instanceof CraftingMatrixSlot)    // L502
            && candidateSlot.mayPlace(stackToMove);              // L503  ← 复用 mayPlace，不另写判据
}
```

**关键点**：**shift-click 归位复用的是 `Slot#mayPlace`，没有第二套「是不是升级卡」的判断**。所以只要 `mayPlace` 写对，快速移动自动正确。

优先级来源：`AEBaseMenu.java:346-352` → `semantic.quickMovePriority()`；`SlotSemantics.java:85` 的 `UPGRADE` 用两参重载（L40-42）→ **priority = 0**。对比 `PLAYER_INVENTORY = 2000`（L75）、`PLAYER_HOTBAR = 1000`（L76），排序是 `reversed()` → 数值大的先试。所以从背包 shift-click 时，**升级槽是唯一候选且优先级最低，正常落入**。

### 1.7 卡通用的识别方式（纠正任务前提）

**1.21.1 中不存在 `IUpgradeModule`。** 全量检索 `appeng` 包下 `IUpgradeModule` → **0 命中**（`grep -r "IUpgradeModule" src/main/java/appeng` 无结果）。它是 1.12 时代 `appeng.api.implementations.items.IUpgradeModule` 的旧 API，1.21.1 已移除。**任何按 `instanceof IUpgradeModule` 写的代码在本版本无法编译** —— 这是任务书里必须纠正的一条。

**真实判据**（`src/main/java/appeng/api/upgrades/Upgrades.java`）：

```java
public static Item createUpgradeCardItem(Item.Properties p) {   // L134
    return new UpgradeCardItem(p);                              // L135
}

public static boolean isUpgradeCardItem(ItemLike card) {        // L141
    return card.asItem() instanceof UpgradeCardItem;            // L142
}

public static boolean isUpgradeCardItem(ItemStack stack) {      // L150
    return stack.getItem() instanceof UpgradeCardItem;          // L151
}
```

- 判据 = **`instanceof UpgradeCardItem`**（`appeng/items/materials/UpgradeCardItem.java:44`：`public class UpgradeCardItem extends AEBaseItem`）。
- 第三方接入方式 = **不实现接口，而是「用工厂造物品」**：`Upgrades.createUpgradeCardItem(props)`（L134-136，javadoc L130-133 明确说是给附属模组用的）。
- 该物品自动获得：deck 提示（`UpgradeCardItem.java:50-61` 的 `appendHoverText` → `Upgrades.getTooltipLinesForCard`）+ 可插网络工具工具栏。
- **兼容性声明是独立的一张表**：`Upgrades.add(upgradeCard, upgradableObject, maxSupported[, tooltipGroup])`（L46-89），写入 `ASSOCIATIONS`（L34）。`getMaxInstallable(card, machine)`（L94-105）反查。

**⚠️ 这是 void-core 最容易搞错的概念区分**（04 号文档：722 行已警告过同一坑）：
- `Upgrades.add(...)` = 声明「这张卡**能**插进哪台机器」，**不是**「机器认这张卡」的运行时判定。
- 运行时要读数量，得走 `IUpgradeInventory.getInstalledUpgrades(...)`（`IUpgradeInventory.java:51-52`）/ `isInstalled(...)`（L45-47）。

void-core 现在的判定是 `cardHandler.getStackInSlot(0).is(ModItems.VOID_COMPAT_CARD.get())`（`PowerCoreBlockEntity.java:644-646`）—— **直查物品，与 AE2 的 `Upgrades` 体系完全无关**，这本身就是一种背离（见 §3.4）。

### 1.8 特别核实：升级槽 vs「物品输入槽」的视觉区分

**答案：两个独立区域，但共用同一套 slot 绘制管线；区分靠「位置 + 每槽背景图标」，不靠不同的绘制代码。**

证据三条：

1. **共用渲染管线**：`AEBaseScreen.renderSlot` 是**所有**槽的入口，只对 `AppEngSlot` 特判：
   `AEBaseScreen.java:816-847`
   ```java
   public void renderSlot(GuiGraphics g, Slot s) {              // L817
       if (s instanceof AppEngSlot appEngSlot) renderAppEngSlot(g, appEngSlot); // L818-820
       else super.renderSlot(g, s);                            // L825
   }
   private void renderAppEngSlot(GuiGraphics g, AppEngSlot s) { // L829
       var is = s.getItem();                                    // L830
       if ((s.renderIconWithItem() || is.isEmpty()) && s.isSlotEnabled() && s.getIcon() != null) { // L834
           s.getIcon().getBlitter().dest(s.x, s.y).opacity(...).blit(g);  // L835-838
       }
       if (!s.isValid()) g.fill(s.x, s.y, 16+s.x, 16+s.y, 0x66ff6666);    // L842-844 红底=非法态
       super.renderSlot(g, s);                                  // L846
   }
   ```
   —— 升级槽与输入槽的**唯一差别是 `s.getIcon()` 返回什么**（`Icon.BACKGROUND_UPGRADE` vs 别的），绘制路径一字不差。

2. **图标绑定在品类枚举上**：`RestrictedInputSlot.java:61` `this.setIcon(valid.icon);`，枚举值随品类而变（L211-241+：`STORAGE_CELLS(Icon.BACKGROUND_STORAGE_CELL)`、`ORE(Icon.BACKGROUND_ORE)`、`UPGRADES(Icon.BACKGROUND_UPGRADE)` …）。

3. **区域独立是因为面板独立**：升级槽不在 `screens/*.json` 的 `slots` 段里声明坐标，而是被 `UpgradesPanel` 整体接管、按 §1.1 算式排在 `right:2/top:0` 的右侧竖条里。**同一个 GUI 里，输入槽由 JSON 定位、升级槽由代码定位，两套坐标系。**

> 一个反例值得记：`CellWorkbenchMenu` 会**重写** `setupUpgrades()`（`appeng/menu/implementations/CellWorkbenchMenu.java:123-131`），手写 `addSlot(slot, SlotSemantics.UPGRADE)` 而不是调 `AEBaseMenu.setupUpgrades`。说明「槽数动态」时允许绕过标准流程，但仍必须用 `UPGRADE` 语义，否则 `UpgradesPanel` 找不到它们（它只认 `menu.getSlots(SlotSemantics.UPGRADE)`）。

**是否有「输入槽」对照物**：`inscriber.json:12-29` 声明 4 个机器槽（`INSCRIBER_PLATE_TOP` 39/23、`MACHINE_INPUT` 63/39、`INSCRIBER_PLATE_BOTTOM` 39/55、`MACHINE_OUTPUT` 113/40）—— 全在 176×178 背景**内部**；升级槽在背景**外部右侧**。视觉区分因此极其明确：**框内 = 物品出入口，框外右侧竖条 = 升级卡**。

---

## 2. void-core 现有 UI 对照 07 规范的偏差清单

审读对象：`src/main/java/dev/voidcore/client/PowerCoreScreen.java`（**当前 540 行**）、`src/main/java/dev/voidcore/menu/PowerCoreMenu.java`（287 行）、`docs/design/UI_SPEC.md`（134 行，项目自己抄的 07 摘要）。

> ⚠️ **行号时效声明**：审读期间 `PowerCoreScreen.java` 由 **514 → 540 行**（`ROW_STEP` 14→12、可见行数 6→7、`SIDE_BTN_Y` 151→149、`CONTACT_LABEL_Y` 155→150）。本文所有 `PowerCoreScreen` 行号**已按 540 行版本重新校准**；若该文件继续变动，请按**常量名**（而不是行号）定位 —— 常量名未变。

**先给一个总量对照**：`PowerCoreScreen` 定义了 **13 个颜色常量**（L46-174：`PANEL_BG` L46、`PANEL_BORDER` L47、`BAR_BG` L53、`ROW_BG` L95、`SIDE_COLOR_DISABLED/INPUT/FE_OUTPUT` L159-161、`SIDE_TEXT_ON_LIGHT/ON_SATURATED` L163-164、`SIDE_HOVER_BORDER` L166、`TEXT_COLOR` L172、`TEXT_DIM` L173、`COLOR_DARK` L174），另加 `contactColor()` 动态算色（L535-539，`g = 0x80 + 0x70*permille/1000`）。07 的铁律是 **7 色**（07:19 `因为只有 7 种颜色`、07:25-33 表、07:343 `只有纯色区块。7 色就是全部`）。**13+ 色 vs 7 色**是这份 GUI 与 AE 风格之间最大的结构性偏离。

| # | 规范要求（07 行号） | 当前实现（PowerCoreScreen 行号） | 偏差 | 严重度 |
|---|---|---|---|---|
| 1 | 面板填充 `#CBCCD4`（07:27、07:467「面板填充」、07:446-452 明度梯度） | `PANEL_BG = 0xFFC6C6C6`（L46），`renderBg` 用作整块填充（L393） | 色相偏中性灰、缺紫调；明度也偏低（C6C6 vs CBCC） | **明显** |
| 2 | 外描边 `#413F54`（07:31、07:465、07:451「最暗」） | `PANEL_BORDER = 0xFF8B8B8B`（L47） | **完全错色**：规范要「最暗」的深紫灰，实现用了中灰。导致整个面板没有轮廓、像「灰方块」 | **阻断** |
| 3 | 边框四段结构：顶/左/右 1px 高光 `#F2F2F2` + 底部 1px 高光 + 底部 **2px** 阴影 `#878FA5` + 底部描边（07:120-154，伪代码 07:156-180） | 只有四边各 1px 同色实心框（L394-397），**完全没有高光行、没有 2px 阴影** | 07:154 原话：`这里是整份规范最容易做错的地方`。缺高光+阴影 = 失去「光源左上」的立体感，AE 风格的辨识核心丢失 | **阻断** |
| 4 | 底部阴影必须 2px 且**只**在底部；右侧**没有**阴影（07:136-154、07:468「右侧没有！」） | 四边等宽等色（L394-397），无任何不对称 | 把 07 明确指出「刻意不对称」的结构做成了对称 | **阻断**（与 #3 同源，合并计数时按一条处理） |
| 5 | 面板宽固定 176（07:227、07:463、铁律 07:352）；**最小高 168**（07:84「me_chest 168 最小」、07:402-411） | `imageWidth = 176`（L200）✅ 合规；`imageHeight = 166`（L201） | 宽对了；高 166 **小于 AE2 最小面板 168**。且 166 是**未给背包区留位**的高度（无 84px 背包带） | **明显** |
| 6 | 槽位步进 **18**（横纵都是；07:210-211、07:469、铁律 07:350「槽位必守 18 步进」） | 升级行步进 `ROW_STEP = 12`（L94，注释 L73-91 自述「从 14 压到 12」）；`SIDE_BTN` 步进 `12+1=13`（L154-157） | 全 GUI 无一处 18 步进。**但注意**：当前列表是「文字+按钮」不是「物品格」，18 只在真正放物品时才是硬约束 —— 一旦加卡槽就必须切到 18 | **阻断**（针对新增卡槽）；现状无槽位时属「不适用」 |
| 7 | 只用 7 色（07:19、07:25-33、铁律 07:345「禁止渐变 7 色就是全部」）；第 8 色仅允许 `#696D88`/`#373B72` 做禁用态（07:46） | `ROW_BG = 0xFFB8B8B8`（L95）—— 不在 7 色内，且与 `PANEL_BG` 只差 14 个色阶，属「随便调的灰」 | 引入调色板外色；07:443-454 要求明度梯度等距递减（每级 15~20），此色破坏梯度 | **明显** |
| 8 | 分隔线用 `#878FA5` 或 `#696D88`（07:363「实色装饰条 … 用 878FA5 或 696D88 画分隔线」） | 分隔线复用 `PANEL_BORDER`（L415-416：`y + STATUS_Y + STATUS_STEP*3 - 2` 那条），即 `#8B8B8B` | 色值不对；且 07 建议用阴影色而非描边色，视觉层级不同 | **轻微** |
| 9 | 主文字 `#413f54`（07:53 palette `DEFAULT_TEXT_COLOR`、07:475） | `TEXT_COLOR = 0x404040`（L172） | 这是**原版 MC 默认深灰**，不是 AE 的深紫灰。极接近但不同源 | **轻微** |
| 10 | 次文字 `#878fa5`（07:54 `MUTED_TEXT_COLOR`、07:476 表内 `878FA5`） | `TEXT_DIM = 0x707070`（L173） | 中性灰 vs 紫灰，偏暗且无色相 | **轻微** |
| 11 | 07:65 `SELECTION_COLOR #ace9ff 是唯一的高饱和色，只用于选中态，不要拿去当装饰色`；07:436 允许换主色调但必须保持明度关系 | `contactColor()`（L535-539）动态算绿色；`SIDE_COLOR_INPUT = 0xFF3FA34D`（L160）、`SIDE_COLOR_FE_OUTPUT = 0xFFD98B29`（L161） | 引入 3 组高饱和装饰色（绿/橙），违反「只有选中态可高饱和」。FE 橙/输入绿在语义上合理，但**不是 AE 风格**，是另一套设计语言 | **明显** |
| 12 | 07:446-452 明度梯度（高光 F2F2F2 → 面板 CBCCD4 → 槽 ADB0C4 → 内凹 9A9FB4 → 阴影 878FA5 → 描边 413F54） | 联系度条底 `BAR_BG = 0xFF2B2B2B`（L53）、`COLOR_DARK = 0xFF373737`（L174，L400-401 用作竖条外框、L411 用作刻度、L274 区用作按钮边框） | 两个比「最暗描边」更暗的中性色，直接跳出梯度表底部 | **明显** |
| 13 | 面板内所有控件应为 7 色硬边矩形（07:342-353） | 升级按钮用原版 `Button.builder(...)`（L227-232）→ 渲染 **vanilla 按钮贴图**（`widgets.png`），带原版灰渐变 | 面板里混入原版贴图风格，与 AE 硬边纯色体系冲突。对比：作者已给 `SideButton` 覆写 `renderWidget` 改纯 `fill`（L268+），**升级按钮没做同样处理** —— 同一屏内两套按钮风格 | **明显** |
| 14 | tooltip 应提示「兼容升级」`gui.ae2.CompatibleUpgrades` 模式（07 未直述；AE2 依据 `UpgradeableScreen.java:54-63` + `GuiText.java:50`） | 全屏**无任何 tooltip**；`upgradeLabel()`（L369 区）只做按钮文案 | 玩家看不到「这个槽能放什么」 | **轻微**（需先有槽） |
| 15 | 背包区 `left: 8`、`bottom: 84`，9 列 18 步进（07:255-264、07:473） | **无背包槽位**；且 `renderLabels` 主动跳过「库存」标签（L424-428 覆写，只画 title） | 当前自洽（无槽则无标签）；但**一旦加卡槽，玩家无法把卡收回背包**（见 §3.5 阻断项） | **阻断**（加槽时） |
| 16 | 标题位置 `left:8, top:6`（07:295 `drive.json` `dialog_title`；07:36-38 `inscriber.json` 同值） | `titleLabelX/Y` 未覆写，用 vanilla 默认 `(8, 6)`（L427 直接 `drawString`） | ✅ **合规**。这是全文件唯一严格对上 07 的几何 | — 合规 |
| 17 | 07:352 面板宽 176 由 `9×18-2+2×8` 推导（07:220-227） | 176 对上了，但**推导不成立**：面板内没有 9 列 18 步进的东西 | 数值巧合而非遵守 | **轻微** |
| 18 | 代码整洁（非 07 条目，审读发现） | L526 注释与 `modeName` 方法签名挤在同一行：`/** ... */    private static Component modeName(int mode)` | 明显是补丁式编辑残留；不影响行为，但说明该文件缺乏格式化把关 | **轻微** |
| 19 | 07:207-211 槽位竖向结构（高光 top-1 / 内凹 top / 填充 16×15，总高 17，步进 18） | 升级行底是 `fill(COL_X, rowY-2, COL_RIGHT, rowY+BTN_H-1)`（L420）= **134 宽 × 17 高**的整条色带 | 行底是「整条通栏色带」而非「独立格子」；且 17 高与 18 步进不匹配（行距 12，反让按钮纵向重叠 4px，L88-91 注释已自认）。**加卡槽时不能沿用这套行几何** | **明显** |

### 2.1 必须点名的三条

1. **#2 + #3 + #4 是同一次返工** —— 边框是 AE 风格 90% 的识别度所在。当前「1px 中灰均匀框 + 无高光 + 无底部阴影」在本质上仍是原版灰箱，**不是 AE 面板**。`docs/design/UI_SPEC.md:110-120` 其实已经写好了正确伪代码（作者自己抄了 07:156-180），但 `PowerCoreScreen` **没有采用**。这是「文档已对、实现未跟」的典型脱节。
2. **#5 高度 166** 不只是「差 2px」—— 它是「这个面板从未打算装物品」的证据。168 = 84（背包）+ 84（内容）的 AE2 最小配比；166 装不下 84px 背包带。
3. **#7/#12 的颜色条数**（13+ vs 7）说明当前配色是**逐功能随手加的**，没有统一色板。建议把 7 色提成一个 `Palette` 常量类，再逐个把手写色值替换掉。

---

## 3. FE 兼容卡槽位实现规格（坐标/绘制/交互/校验）

### 3.1 先说结论：抄什么、不抄什么

| AE2 的做法 | void-core 是否照抄 | 理由 |
|---|---|---|
| 18px 步进、`slot.x = panelX+1`、`slot.y = panelY+1+5`（`UpgradesPanel.java:121-122`） | ✅ **照抄数值** | 硬性几何，`Slot` 命中框与图标对齐都依赖它 |
| 面板「右边缘外侧独立竖条」（`common.json:9-13` + `Position.java:84-85`） | ❌ **不抄** | void-core 右侧被升级按钮占满（`BTN_X=110, BTN_W=56` → 110..165），没有外挂空间；改为「左栏空位内嵌」 |
| 九宫格 blit（`UpgradesPanel.java:53,219-246`） | ❌ **不抄** | 需要 `extra_panels.png`，与零 PNG 冲突；用 07 §4.3 的纯色配方替代 |
| `states.png` 空槽图标（`Icon.java:190`） | ❌ **不抄** | 同上；纯色配方已逐像素等价 |
| 面板级 4 条 `fill` 白线框（`UpgradesPanel.java:162-165`，色 `0xFFF2F2F2`） | ✅ **照抄做法** | **这是 AE2 官方自己用 fill 画 AE 风格的先例**，直接授权了零 PNG 路线 |
| `RestrictedInputSlot` 四道门 + `isUpgradeCardItem` 判据 | ⚠️ **抄判据，不抄类** | `RestrictedInputSlot` 是 AE2 内部类且依赖 `IUpgradeInventory`；void-core 的卡存在 `ItemStackHandler` 里，用 `SlotItemHandler` + 覆写 `mayPlace` 更贴合（见 3.4） |
| 面板级 tooltip（`UpgradesPanel.java:204-217`） | ✅ **照抄交互**（改文案） | 鼠标在槽区内即提示，实现成本极低 |
| 折叠/展开 | ❌ **无 AE 依据** | AE2 无此机制（§1.4）；要做就是新设计 |

### 3.2 槽位几何：具体坐标

**推荐方案 A（不改面板尺寸，零碰撞）** —— 单槽放「联系度竖条正下方、升级列左侧」的死区。

现有元素边界（逐条核算自 **540 行版** `PowerCoreScreen`）：

| 元素 | 占用矩形（相对 leftPos/topPos） | 来源 |
|---|---|---|
| 联系度竖条外框 | `x 9..26`，`y 19..120` | L400-401：`BAR_X-1=9` → `BAR_X+BAR_W+1=27`（右开），`BAR_Y-1=19` → `BAR_Y+BAR_H+1=121` |
| 刻度线 | `x 27..30`，y 取 4 档 | L411：`BAR_X+BAR_W+1=27` 到 `+5=31` |
| 状态文字列 | `x 34..`，`y 22/34/46`（8px 高） | L55-58、L456-463 |
| 分隔线 | `x 34..167`，`y 56..57` | L415-416（`STATUS_Y+STATUS_STEP*3-2 = 56`） |
| 升级行底 | `x 34..167`，`y rowY-2 .. rowY+15`；**7 行** rowY=60/72/84/96/108/120/132 | L93-94、L417-421 |
| 升级按钮 | `x 110..165`（宽 56），`y rowY-1 .. rowY+15` | L169-171、L229 |
| 六级面按钮 | `x 90..166`，`y 149..160` | L144、L152-157、L252-253 |
| 联系度文字 | `x 8..`，`y 150..158`（8px 高） | L121、L451-453 |

**空位（540 行版重算）**：`x 8..25`、`y 121..147` —— 竖条底（120）以下、联系度文字（150）以上、升级列（x≥34）以左。**高 27px × 宽 18px 完全空闲。**

> ⚠️ 相比 514 行版（空位 `y 121..150`，高 30px），**空位缩了 3px**（`CONTACT_LABEL_Y` 155→150）。下面坐标按新版给，并已留足余量。

**方案 A 具体坐标（单个卡槽）**：

```
CARDSLOT_LEFT = 8
CARDSLOT_TOP  = 124          // 07 语义：top 指向「内凹行」
```

按 07:236-241 展开后的实际像素占用：

| 层 | 色 | 矩形 | 校验 |
|---|---|---|---|
| ① 高光行 | `#F2F2F2` | `x 8..25`（18 宽），`y 123` | 上距竖条底 120 → 空 121、122 共 2px ✅ |
| ② 内凹行 | `#9A9FB4` | `x 8..23`（16 宽），`y 124` | — |
| ③ 填充区 | `#ADB0C4` | `x 8..23`（16 宽），`y 125..139`（15 高） | 下距联系度文字 150 → **空 10px** ✅ |
| 物品图标 | — | `x 8..23`，`y 124..139`（16×16，vanilla 画在 slot.x/slot.y） | 与 ③ 重叠 1px（内凹行）属正常，vanilla 物品从 slot.y 起画 |

**碰撞结论（逐项判定，基于 540 行版）**：
- vs 联系度竖条外框（`x 9..26`, `y 19..120`）：y 不重叠（123 > 120）✅
- vs 刻度线（`x 27..30`）：x 不重叠 ✅
- vs 升级行底 / 升级按钮（`x 34..167`）：x 不重叠（8..23 < 34）✅
- vs 面按钮（`x 90..166`, `y 149..160`）：x、y 均不重叠 ✅
- vs 联系度文字（`x 8..84`, `y 150..158`）：y 不重叠（139 < 150），留 10px 余量 ✅
- vs 面板内边框（`x ≤ 1`、`y ≤ 1`、`x ≥ 175`、`y ≥ 165`）：不重叠 ✅

**全部无碰撞。** 最紧的两处：上距竖条 2px、下距联系度文字 10px。

**方案 A 约束**：**只能放 1 个槽**。第二个槽若纵向 `top=142`：高光 141、填充 143..157 → **压到联系度文字（150..158）**；若横向并排 `left=26, top=124` → 撞刻度线（x 27..30）。**要 2 槽必须走方案 B。**

**方案 B（要 2 槽 / 要「独立卡槽区」的观感）**：加高面板。
- 新高度 `imageHeight = 190`（166 → 190，+24）
- 槽 1 `top=168`（高光 167、填充 169..183）；槽 2 `left=26, top=168`（横向 18 步进 → 26..43，避开刻度线原位置是指面板加高后竖条不变、刻度仍在 y≤120，故 x=26 处 y=168 无冲突）
- 底部边框需 `H-4=186` 高光、`H-3..H-2=187..188` 阴影、`H-1=189` 描边 → 填充底 183 与 186 之间留 2px ✅ 不碰撞
- **7 行升级列表（末行按钮底边 147）与 `SIDE_BTN_Y=149..160` 都不受影响**（它们都在 y<166 区域），加高只是在下方**追加**一条卡槽带 —— 这是方案 B 比方案 A 更稳的地方：**不改任何现有 y 常量**
- 代价：07:92 要求「高度由内容格数决定」；190 是「内容 + 一个卡槽带」，逻辑上自洽，但**必须同步更新 `docs/design/UI_SPEC.md:90` 与 07 的面板高度表**，否则文档与实现对不上（`docs/design/UI_SPEC.md:90` 现在写的还是「176×166」）。

**不推荐方案 C（AE2 原样右侧外挂）**：`BTN_X+BTN_W = 110+56 = 166`，右侧只剩 166..175 共 10px，塞不下 28px 面板；若外挂到 x=175 之外，会压在升级按钮上并盖住「已满级」文案。

### 3.3 纯 `fill` 绘制代码（可照抄，零 PNG）

`left=8, top=124`，`x = this.leftPos`、`y = this.topPos`：

```java
// ---- 卡片槽：07 §4.3 配方（18 步进 / 高光 top-1 / 内凹 top / 填充 16×15）----
private static final int CARD_SLOT_LEFT = 8;
private static final int CARD_SLOT_TOP  = 124;

private static final int SLOT_FILL    = 0xFFADB0C4;  // 07:28 / 07:470
private static final int SLOT_INNER   = 0xFF9A9FB4;  // 07:33 / 07:471
private static final int SLOT_HIGHLIGHT = 0xFFF2F2F2; // 07:29 / 07:472

private void renderCardSlot(GuiGraphics g) {
    int l = this.leftPos + CARD_SLOT_LEFT;
    int t = this.topPos  + CARD_SLOT_TOP;
    g.fill(l,     t - 1, l + 18, t,      SLOT_HIGHLIGHT); // ① 高光 18×1 @ top-1
    g.fill(l,     t,     l + 16, t + 1,  SLOT_INNER);     // ② 内凹 16×1 @ top
    g.fill(l,     t + 1, l + 16, t + 16, SLOT_FILL);      // ③ 填充 16×15 @ top+1
}
```

> 注意 07 的 `fill_rect(x, y, w, h, c)` 是**宽高**，`GuiGraphics.fill` 是**右下开区间**，故第 ③ 行写成 `t+1 → t+16`（= 15 行）。这三行与 07:238-240 一一对应，不是重写。

**面板边框同步修正**（把 §2 的 #2/#3/#4 一起改掉，对应 07:156-180 六步）：

```java
g.fill(x,     y,     x + W, y + H, PANEL_OUTLINE);   // 1) 全铺 0xFF413F54
g.fill(x + 1, y + 1, x + W - 1, y + H - 1, PANEL_FILL);          // 2) 内部 0xFFCBCCD4
g.fill(x + 1, y + 1, x + W - 1, y + 2, PANEL_HIGHLIGHT);         // 3) 顶 0xFFF2F2F2
g.fill(x + 1, y + 1, x + 2, y + H - 1, PANEL_HIGHLIGHT);         // 4) 左
g.fill(x + W - 2, y + 1, x + W - 1, y + H - 1, PANEL_HIGHLIGHT); // 5) 右（无阴影）
g.fill(x + 1, y + H - 4, x + W - 1, y + H - 3, PANEL_HIGHLIGHT); // 6) 底部高光
g.fill(x + 1, y + H - 3, x + W - 1, y + H - 1, PANEL_SHADOW);    // 7) 底部 2px 0xFF878FA5
g.fill(x,     y + H - 1, x + W, y + H, PANEL_OUTLINE);           // 8) 底部描边
```

### 3.4 交互与校验（菜单侧，可照抄）

void-core 的卡存在 `ItemStackHandler cardHandler`（`PowerCoreBlockEntity.java:190-200`，`isItemValid` 已限定只收 `VOID_COMPAT_CARD`，L192-194）。**不要**照搬 AE2 的 `RestrictedInputSlot`（它要 `IUpgradeInventory`），用 NeoForge 的 `SlotItemHandler`，构造签名已核实：

> `SlotItemHandler(IItemHandler itemHandler, int index, int xPosition, int yPosition)` —— [NeoForge 1.21.x javadoc](https://nekoyue.github.io/ForgeJavaDocs-NG/javadoc/1.21.x-neoforge/net/neoforged/neoforge/items/SlotItemHandler.html)；本仓库内同版本用法实证：`参考模组/OmniSequence-Transfinite/src/main/java/com/atir/molecularmanipulator/menu/MatterFabricationPortMenu.java:62`。

```java
// PowerCoreMenu 构造里（仅服务端 core != null 时加；客户端槽位由 vanilla 同步）
if (this.core != null) {
    this.addSlot(new SlotItemHandler(this.core.getCardHandler(), 0,
            PowerCoreScreen.CARD_SLOT_LEFT, PowerCoreScreen.CARD_SLOT_TOP) {
        @Override
        public boolean mayPlace(ItemStack stack) {
            return stack.is(ModItems.VOID_COMPAT_CARD.get());   // 与 BE#isItemValid 同一判据
        }
        @Override
        public int getMaxStackSize() { return 1; }              // 卡不可堆叠（ModItems:34 stacksTo(1)）
    });
}
```

**三条必须注意的契约**：

1. **`mayPlace` 必须与 BE 的 `isItemValid` 同源**，否则出现「GUI 让放 / 漏斗不让放」或反向（AE2 用同一个 `Upgrades.isUpgradeCardItem` 保证这一点，见 §1.7）。
2. **shift-click 归位复用 `mayPlace`**（AE2 `AEBaseMenu.java:503`），无需另写判定；但 void-core 必须**自己实现** `quickMoveStack`（当前是 `return ItemStack.EMPTY`，`PowerCoreMenu.java:222-225`）。
3. **`cardHandler` 的 `onContentsChanged` 已经会触发 `onCardChanged()`**（`PowerCoreBlockEntity.java:196-199`），所以插拔卡后模式切换（`hasCompatCard()`，L644-646）自动生效，**不需要额外同步代码**。

### 3.5 ⚠️ 阻断项：加槽之前必须先补玩家背包槽位

`PowerCoreMenu` 目前**没有为玩家背包添加任何 `Slot`**。vanilla 的 `AbstractContainerScreen` 允许点击一个没有背包槽位的容器槽，但**取出的物品无处安放**：光标态物品在点击窗口外时由 `AbstractContainerMenu` 处理，其行为是丢弃/结算而非「放进背包」。**这意味着玩家能把卡放进去，却拿不回来（或卡掉在地上）。**

> 该行为的具体分支（`AbstractContainerMenu#clicked` 中 `slot == null` 时的处理）本次**未在本仓库内读到 vanilla 源码**，标记 **UNVERIFIED**（见 §5），但「无背包槽 = 取出路径不完整」是确定性结论，与具体分支无关。

**因此：加卡槽的真实工作量 = 卡槽 + 36 个玩家背包槽 + `quickMoveStack` + 面板加高到能容纳 84px 背包带。** 这与「加 1 个格子」不是同一量级，必须由用户拍板（见 §3.6）。

### 3.6 需要决策的问题（交给用户）

**要不要为了让卡可插拔，把面板从 176×166 改成带玩家背包的 AE2 标准布局？**

- **选「要」**：高度至少 `84（背包）+ 内容`。现有内容（竖条 100 高，**7 行 ×12 行距**，末行按钮底边 147）约需 150px，合计约 **176×236**。改动面：`imageHeight`、全部 y 常量重排、背包 9 列 18 步进（`left:8, bottom:84`，07:258-262）、`renderLabels` 恢复库存标签。工作量大但一步到位。
- **选「不要」**：卡槽只能在「编译期/创造性模式」下试，或改用**手里拿卡右键方块**插入（BE 已是服务端权威，`hasCompatCard` 读 `cardHandler`），GUI 里只做**只读展示**（画一个假槽 + 图标，不给 `Slot`）。这条最省，也最贴合当前「按钮驱动、无槽位」的架构。
- **第三条中间路线**：加卡槽 + 只给快捷栏 9 格（`bottom:26` 一带），牺牲「完整背包」但恢复可插拔。高度约 **176×190**（与方案 B 一致）。

**我的建议**：先确认「插卡」是否是玩家常规操作。若卡是「装上就长期不动」的一次性改装件，**第三条**性价比最高；若卡要被频繁换（例如不同整合包切换 AE/FE 策略），选第一条，别做半成品。

> **顺带提醒**：现有 7 行升级列表已把 `ROW_STEP` 压到 12，而 `BTN_H=16` —— `PowerCoreScreen.java:88-91` 注释已自认「相邻行按钮纵向重叠 4 px」。这是**加卡槽之前就该还的技术债**：一旦面板为背包加高，行距应回到 ≥16（按钮不重叠），否则卡槽带加上了、升级列表仍是拥挤的。**加高面板与修行距应当同批做。**

---

## 4. 需要出贴图吗？（零 PNG 可行性判定）

**判定：不需要出贴图。零 PNG 可行，且依据充分 —— 但依据是 07 的配方，不是 AE2 的代码。**

| 判据 | 结论 | 证据 |
|---|---|---|
| AE2 自己会不会用纯色 `fill` 画 AE 风格边框？ | **会** | `UpgradesPanel.java:161-165` 四条 `hLine/vLine`，色 `0XFFf2f2f2`（字面量即 07 的 `#F2F2F2`）。源码级先例 |
| 07 的纯色槽位配方是否逐像素验证过？ | **是** | 07:243-251 表格：面板边框 1408 像素 0 差异、槽位 274 像素 0 差异，合计 **1682 像素零差异** |
| 7 色是否够用？ | **够** | 07:19 「只有 7 种颜色且全是整数坐标矩形，可被程序 100% 精确复现」；07:446-452 给全梯度 |
| 缺的 `extra_panels.png` / `states.png` 内容能否被 3 行 `fill` 等价替代？ | **能** | 07:236-241 的 `draw_slot` 正是该 16×16 图标的等价分解（高光 18×1 @top-1、内凹 16×1 @top、填充 16×15 @top+1） |
| 项目约束是否禁止 PNG？ | **是** | `docs/archive/PLAN.md:271` 小节标题「纹理/模型占位策略（**零二进制文件**）」；`PowerCoreScreen.java:22-24` 类注释「不新增贴图（PLAN §4.2 零 PNG）」 |

**唯一的能力损失**（必须承认，不能糊过去）：
- AE2 槽位底图有九宫格自适应（`drawSlot` 按四边布尔扩源矩形，L219-246），纯色配方是**定长 18 步进**写法，不支持任意宽高的拉伸。**单个 16×16 槽完全够用，做「可变宽槽」时要另写。**
- `INNER_CORNER`（`UpgradesPanel.java:54`，修「锯齿状边缘」的补角块，L156-159）在纯色配方里**没有对应物**。该逻辑只在「槽数不能整除 8」时触发；void-core 单槽永不触发，**不需要**。

**结论：走零 PNG。用 07 §4.3 的三行 `fill`（本文 §3.3 已给出可直接粘贴的 Java），不要照抄 `UpgradesPanel` 的 blit 路径。**

---

## 5. 未核实项

严格列出我没能读到原文、或只从代码推导而**未做实机/像素验证**的条目。**任何下游环节不要把它们当既成事实。**

| # | 项 | 状态 | 说明 / 建议的验证方式 |
|---|---|---|---|
| U1 | AE2 升级栏「贴在主面板右边缘外侧」的实际观感 | **源码推导，未截图验证** | 算式来自 `common.json:9-13` + `Position.java:84-85` + `WidgetContainer.java:183-187`，确定为 `panelX = imageWidth - 2`。但对 176 宽 GUI 而言意味着画在框外，**未实际启动游戏确认**。若要引用「AE2 也确实这么干」，需截图。 |
| U2 | `extra_panels.png` 内槽位 9 区格的具体像素布局 | **部分核实** | 已确认文件存在（128×128，877 字节）、`src` 起点为 `(5,5)`（`UpgradesPanel.java:221-222`）、`INNER_CORNER` 取 `(12,33,18,18)`（L54）。**未逐像素采样**该图确认边框/内凹/填充的确切行列分布。 |
| U3 | `states.png` 中 `BACKGROUND_UPGRADE(240,208)` 区域的像素内容 | **未采样** | 坐标已由源码确定（`Icon.java:190`，纹理 256×256，L225-226），但该 16×16 块内部的色值分布未验证。**不过这不影响结论** —— 无 PNG 方案不引用该图。 |
| U4 | vanilla `AbstractContainerScreen` 的槽位高光/命中框精确偏移 | **UNVERIFIED** | 未在本仓库内找到 vanilla 源码；`AbstractContainerScreen.java` 全盘检索无结果。AE2 用 `slot.x - 1` 作为「整槽装饰」原点（`MEStorageScreen.java:499` `.dest(slot.x - 1, slot.y - 1, 18, 18)`）是**旁证**，非直接证据。**本文 §3.2 的碰撞核算按 07:205-211 的口径（`left` = slot.x）进行**，与 AE2 一致；若要 100% 确认 hover 框偏移，需读反编译的 vanilla 类（本项目尚未做）。 |
| U5 | 「无玩家背包槽位时，取出的物品会被丢弃而非存回背包」的确切行为 | **UNVERIFIED（结论仍成立）** | `AbstractContainerMenu#clicked` 的 `slot == null` 分支未读到源码。但「菜单里没有背包槽 → 无合法收纳目标」是结构事实，不依赖该分支细节。**建议 D 环在实机上点一次验证**。 |
| U6 | `PowerCoreMenu` 当前的 `ContainerData` 同步在**客户端构造**时 `core == null`（`PowerCoreMenu.java:100`），若加 `SlotItemHandler` 会 NPE | **推导，未实测** | 客户端构造走 `this(containerId, playerInventory, buf.readBlockPos(), new SimpleContainerData(DATA_COUNT), null)`（L100），第 5 参 `core` 为 `null`。因此 §3.4 的 `addSlot` **必须包在 `if (this.core != null)` 内**（vanilla 会在客户端自行从同步数据重建槽位）。此为设计推断，未运行验证。 |
| U7 | 07 号文档的 1682 像素零差异结论 | **采信，未复验** | 07:243-251 + 附录 C 给了完整 PowerShell 复验脚本。本次未执行（不属本环职责，且需读 PNG 二进制）。 |
| U8 | NeoForge `SlotItemHandler` 在 1.21.1 的确切行为细节（`mayPickup`、`getMaxStackSize` 覆写语义） | **签名已核实，行为未逐行读** | 构造签名经 javadoc + 本仓库 OmniSequence 实证（见 §3.4 链接与路径）；类内部实现未读。 | 
| U9 | 07:336 提到的 `right: 2` 「升级栏粘右边」是否等价于本文 U1 的外挂结论 | **一致，但表述不同** | 07 只说「粘右边」，没说是「框外」。两者不矛盾，本文的「框外」是更精确的推论。 |

---

## 附：本次取证的文件与行数核对（全部已完整读过）

| 文件（相对 `参考模组/Applied-Energistics-2/`） | 行数 | 本文引用 |
|---|---|---|
| `src/main/java/appeng/client/gui/widgets/UpgradesPanel.java` | 262 | §1.1–1.5、§3.1 |
| `src/main/java/appeng/client/gui/implementations/UpgradeableScreen.java` | 65 | §1.5、§1.6 |
| `src/main/java/appeng/menu/implementations/UpgradeableMenu.java` | 201 | §1.6 |
| `src/main/java/appeng/menu/AEBaseMenu.java` | 1032 | §1.6（L346-352、396-504、1017-1023） |
| `src/main/java/appeng/api/upgrades/Upgrades.java` | 237 | §1.7 |
| `src/main/java/appeng/api/upgrades/UpgradeInventory.java` | 125 | §1.3 |
| `src/main/java/appeng/api/upgrades/IUpgradeInventory.java` | 68 | §1.7 |
| `src/main/java/appeng/menu/slot/RestrictedInputSlot.java` | 254 | §1.3、§1.8 |
| `src/main/java/appeng/menu/slot/AppEngSlot.java` | 311 | §1.1⑤、§1.2、§1.8 |
| `src/main/java/appeng/client/gui/AEBaseScreen.java` | 1090 | §1.2、§1.8 |
| `src/main/java/appeng/client/gui/Icon.java` | 244 | §1.2 |
| `src/main/java/appeng/client/gui/style/Position.java` | 120 | §1.1④ |
| `src/main/java/appeng/client/gui/WidgetContainer.java` | 416 | §1.1④ |
| `src/main/java/appeng/client/gui/style/WidgetStyle.java` | 58 | 交叉核对 |
| `src/main/java/appeng/client/gui/widgets/ToolboxPanel.java` | 85 | §1.4 旁证 |
| `src/main/java/appeng/menu/SlotSemantics.java` | 123 | §1.6 |
| `src/main/java/appeng/core/localization/GuiText.java` | 308 | §1.5 |
| `src/main/java/appeng/core/localization/LocalizationEnum.java` | 28 | §1.5 |
| `src/main/java/appeng/items/materials/UpgradeCardItem.java` | 116 | §1.7 |
| `src/main/resources/assets/ae2/screens/common/common.json` | 15 | §1.1④ |
| `src/main/resources/assets/ae2/screens/common/toolbox.json` | 28 | §1.4 旁证 |
| `src/main/resources/assets/ae2/screens/common/palette.json` | 13 | §2（文字色） |
| `src/main/resources/assets/ae2/screens/inscriber.json` | 53 | §1.8 |
| `src/main/resources/assets/ae2/screens/vibration_chamber.json` | 41 | 交叉核对 |
| `src/generated/resources/assets/ae2/lang/en_us.json` | — | §1.5（L309-310） |
| `src/main/resources/assets/ae2/textures/guis/extra_panels.png` | 128×128 | §1.2（实读图像） |
| `src/main/resources/assets/ae2/textures/guis/inscriber.png` | 256×256 | §1.8（实读图像） |

void-core 侧已完整读取：`PowerCoreScreen.java`（**540 行全读**，审读期间由 514→540 变动，已按新版校准全部行号）、`PowerCoreMenu.java`（287 行全读）、`docs/design/UI_SPEC.md`（134 行全读）、`ModCapabilities.java`（105 行全读）、`PowerCoreBlockEntity.java` 相关段（L185-230、L635-664）、`VoidCompatCardItem.java`（29 行全读）、`ModItems.java` 相关行、`build.gradle`（L35-104）、`docs/archive/PLAN.md`（L271、L855-909）、`lang/zh_cn.json` 与 `en_us.json` 的 `gui.voidcore.*` 段。

**变更记录**：审读过程中 `PowerCoreScreen.java` 被原作者并行修改（`ROW_STEP` 14→12、可见行数 6→7、`SIDE_BTN_Y` 151→149、`CONTACT_LABEL_Y` 155→150、新增 `nuclear_input` 节点）。本文 §2 与 §3.2 的**行号与几何已全部按 540 行版重算**；`ROW_STEP` 变更不改变任何偏差结论（那 4 条色值/边框阻断项与行距无关），但使 §3.2 的空位高度从 30px 变为 27px，卡槽坐标 `top=124` 仍成立。
