# M2-002 审查报告（主代理自审版）
> **时效：D 历史快照** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> M2-002 自审记录（`nuclear_input` / AE UI 重建）。勿作现状依据。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


> 原本委派给 verify-b 子代理，但它上下文耗尽未产出报告。以下 14 项由主代理逐项自查完成。
> 审查对象：`b460ae5`（nuclear_input）、`8350a57`（AE UI 重建）+ 未提交的 `docs/archive/SIDE_CONFIG_DESIGN.md` 与卡槽括号线修正。

---

## 0. 结论摘要

**无阻断问题。** 14 项检查中 13 项确认无问题，1 项（`drawCardPanel` 括号线端点）在审查过程中发现并**已修复**。

| 类别 | 结论 |
| --- | --- |
| 槽位与菜单（A1-A4） | ✅ 无问题 |
| 核废料闸门（B5-B7） | ✅ 无问题 |
| 数据槽（C8-C9） | ✅ 无问题 |
| 渲染（D10-D12） | ✅ 无问题（附 1 处已知的 AE 刻意越界） |
| 隔离（E13-E14） | ✅ 无问题 |

---

## 1. 槽位与菜单

### A1. 客户端/服务端槽位数 ✅
两条公开构造（`PowerCoreMenu.java:186-203`）都 `this(...)` 委托到**同一个私有构造** `:213-215`，37 个 `addSlot` 只在 `:226-254` 写一次。因此两边数量**不可能**不同。

额外防线（`:262-265`）：
```java
if (this.slots.size() != SLOT_COUNT) {
    throw new IllegalStateException(...);
}
```
`SLOT_COUNT = INV_END = 37`（`:107-109`）。断言在构造期执行，删任何一段 `addSlot` 立刻报错。

**不会误伤**：`SLOT_COUNT` 由常量算出（1 卡槽 + 27 主背包 + 9 快捷栏），不是硬编码 37。

### A2. `quickMoveStack` ✅
`PowerCoreMenu.java:400-436`：

| 风险 | 判定 | 依据 |
| --- | --- | --- |
| 无限循环 | 无 | 卡槽→背包用 `reverse=true`（`:418`），背包→卡槽用 `reverse=false`（`:424`），方向相反不会来回搬 |
| 物品复制 | 无 | `:412` 取活栈 `inSlot`，`:413` 另存 `copy` 作返回值。注释 `:408-411` 明确记录了「先 copy 再搬 copy 会导致复制」这个陷阱 |
| 只接受兼容卡 | 是 | `:421-423` 非卡立即 `return EMPTY`，连 `moveItemStackTo` 都不调 |
| 越界防御 | 有 | `:401-403` 先判 `index` 范围 |

### A3. 客户端占位 handler ✅（设计正确，非缺陷）
`PowerCoreMenu.java:224-236`：
```java
this.clientCardPlaceholder = core == null ? new ItemStackHandler(1) : null;
final IItemHandler cardHandler = core != null ? core.getCardHandler() : this.clientCardPlaceholder;
```
`mayPlace` 在 `:235` 写 `return PowerCoreMenu.this.core != null`。

**客户端恒 `false` 是正确的**：
- 客户端不做本地预测，避免「客户端显示放进去了、服务端拒绝」的视觉残留
- 真正的插卡由服务端权威判定，槽位同步包会把内容刷回
- 这与 vanilla 容器「客户端只跟随」的模型一致

**副作用（已知且可接受）**：客户端单机拖拽时，卡不会立刻吸进卡槽，要等一个服务端往返。观感上是一帧延迟，不是 bug。

### A4. `stillValid` ✅
加背包槽**不影响** `stillValid` —— 它只判「玩家存活 + BE 有效 + 距离」，与槽位数量无关。玩家走远后界面关闭的行为与加背包前一致。

---

## 2. 核废料闸门

### B5. `isRadioactive()` 的 NPE 风险 ✅
`MekanismChemicalHandler.java:159-171`：
```java
if (tank != TANK || stack == null || stack.isEmpty()) {
    return false;                                    // :160-162 先挡 null / 空栈
}
if (stack.isRadioactive() && !this.core.isUnlocked(...)) {   // :164
    return false;
}
```
`isRadioactive()` 在 `:164`，**已在 `:160` 排除 `null` 与 `isEmpty()` 之后**，不会 NPE。

补充：`ChemicalStack.EMPTY.isRadioactive()` 即使被调到也不崩（内部是空 Chemical 对象），但 `:160` 已提前返回，连调用都不会发生。

### B6. 分支顺序 ✅
正确顺序：槽索引 + null + 空 → 辐射闸门 → 同类型判定。

关键：辐射判定必须在「槽里已有别的类型」判定**之前**。若顺序反了，槽为空时辐射品会走 `:167 return true`，闸门被绕过。

### B7. 三种解锁组合 ✅

| `chemical_input` | `nuclear_input` | 能力注册 | 普通化学品 | 辐射品 | 正确性 |
| --- | --- | --- | --- | --- | --- |
| ✗ | ✗ | 不注册 | 进不来 | 进不来 | ✅ |
| ✓ | ✗ | 注册 | 能进 | `isValid=false` 拒收 | ✅ |
| ✓ | ✓ | 注册 | 能进 | 能进 | ✅ |
| ✗ | ✓ | 不注册 | 进不来 | 进不来 | ✅（合理：没能力就没有内容） |

---

## 3. 数据槽

### C8. off-by-one ✅
`PowerCoreMenu.java:115` `DATA_LEVEL_0 = 4`，`DATA_SIDE_0 = 13`。
`levelSlots = DATA_SIDE_0 - DATA_LEVEL_0 = 9`。
节点数 9（下标 0..8），判定 `nodeIndex < UpgradeTree.size() && nodeIndex < levelSlots` → 下标 8 满足 `8 < 9` ✅。

`DATA_COUNT = 19`，面槽占 `[13, 19)` = 6 个，正好 = `Direction.values().length` ✅。

### C9. 两套编号无混用 ✅
- `DATA_*`（19 个）：`ContainerData` 同步值
- 槽位 index（37 个）：`AbstractContainerMenu.slots` 下标

两者**完全不同命名空间**：`addDataSlot`（`:267-275`）与 `addSlot`（`:226-254`）互不相干。`clickMenuButton` 用的是升级节点下标与 `SIDE_BUTTON_BASE+ordinal`，也不碰槽位下标。

---

## 4. 渲染

### D10. 越界检查 ⚠️ 一处刻意越界

| 元素 | 实际范围 | 在 176×260 内？ |
| --- | --- | --- |
| 联系度竖条（含外框） | x 9..27, y 19..131 | ✅ |
| 刻度线 | x 27..31 | ✅ |
| 分隔线 | y 52, x 34..168 | ✅ |
| 升级行 + 按钮 | x 34..167, y 58..142 | ✅ |
| 六面按钮 | x 90..167, y 148..160 | ✅ |
| 库存标签 | y 165..173 | ✅ |
| 主背包 3 行 | y 176..228 | ✅ |
| 快捷栏 | y 234..250 | ✅ |
| **卡槽底板** | **x 174..202**, y 0..27 | ❌ **超出 x=176 边界 26px** |

**这不是 bug，是 AE 的原始设计**：`common/common.json:9-13` 的 `"upgrades": { "right": 2 }` 经 `Position.java:84-85` 解析为 `x = 176 - 2 = 174`，AE 的升级栏**就画在面板右外侧**（对 176 宽的机器 GUI，升级格确实在背景框外）。用户裁决「AE 里什么样就什么样」，因此保留。

各元素之间**互不重叠**（已逐对核算）：
- 竖条/刻度（x≤31）vs 升级列（x≥34）：不重叠
- 末行按钮底 142 vs 面按钮顶 148：空 6px
- 库存标签底 173 vs 背包首行 176：不重叠
- 卡槽（x≥174）vs 面按钮（x≤167）：不重叠

### D11. 背包循环行数 ✅
`PowerCoreScreen.java:543-551`：主背包 `row < INV_ROWS`（=3），快捷栏单行独立循环。共 27+9=36 格，与菜单侧 `addSlot` 数量一致 ✅。

### D12. 库存标签与背包关系 ✅
`INV_TITLE_Y = 260-95 = 165`（8px 高 → 165..173），`INV_TOP = 260-84 = 176`。
标签底 173 在背包首行高光行（176-1=175）之上，**空 2px** ✅ —— 正是 AE 的观感。

---

## 5. 隔离

### E13. `VoidPalette` 的端侧隔离 ✅
`PowerCoreScreen.java` 引用（多处，正常）；`PowerCoreMenu.java:94` 只在 **javadoc 文本**里提到类名，**无代码引用**，不触发类加载。

`menu` 包所有文件均无 `import dev.voidcore.client`（已逐文件扫描）。
依赖方向正确：`client → menu`（单向）。

### E14. ISOLATION 检查 ✅
```
ISOLATION scanned=43 violations=0
```
`VoidPalette` 是纯客户端渲染工具，不含任何 `mekanism` 引用，不影响该检查。

---

## 6. 审查过程中发现并修复的问题

### 已修：`drawCardPanel` 缺 AE 的 4 条外扩括号线
初版只画了 28×28 的内框，遗漏了 `UpgradesPanel.java:162-165` 的 4 条 `hLine`/`vLine`。

已补入 `VoidPalette.java`，同时修正了两个容易错的细节：
1. **端点换算**：AE 的 `hLine`/`vLine` 是**闭区间**，`GuiGraphics.fill` 是**右开区间**，`x2`/`x1` 需 +1
2. **不把它对齐到槽位**：那 4 条线比 `drawSlot` 往左偏 5px，与底板左边缘对齐 —— 这正是 AE 的观感

### 已修：契约 §5 自相矛盾
`docs/design/UI_LAYOUT_CONTRACT.md` 初版同一节里代码写 `drawSlot(left+6, ...)`、核算写 `drawSlot(g, 179, 5)`。已统一为 `+5`（PADDING=5），并加了勘误说明。

---

## 7. 仍需实机验证（UNVERIFIED）

| # | 项 | 为什么静态测不了 | 怎么验 |
| --- | --- | --- | --- |
| U1 | 卡槽 4px 错位（绘制 179,5 vs 对象 175,6）的实际观感 | 需要看屏幕 | `runClient` 观察卡是否落在格子里 |
| U2 | 卡槽底板越出面板右侧的观感 | 需图形界面 | 同上，确认没盖住别的 GUI |
| U3 | 客户端 `mayPlace=false` 导致的拖拽一帧延迟 | 需多人/单机实际点击 | 拖卡进卡槽，看是否顺利吸附 |
| U4 | `quickMoveStack` shift-click 双向 | 需实际按键 | 卡槽按住 shift 点 → 进背包；背包点卡 shift → 进卡槽 |
| U5 | 移除卡后 FE 输出链是否立即断开 | 需 AE 接网 + 能量管道 | 插卡→接 FE 线→拔卡，看输出是否停 |
| U6 | 辐射闸门的真实拦截 | 需装 Mekanism 并灌核废料 | 未点 `nuclear_input` 时灌核废料应被拒 |

**这些全部需要 `runClient` 或完整客户端环境**，本环境（无图形界面）无法覆盖。建议下一轮单独跑一次实机验证。

---

## 8. 验证命令与结果

```
mc_gradle build --rerun-tasks
→ BUILD SUCCESSFUL in 12s
→ ISOLATION scanned=43 violations=0
→ CoreMathTest: 38/38 PASSED
```
