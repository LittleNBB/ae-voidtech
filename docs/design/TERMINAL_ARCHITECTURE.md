# 虚空升级终端：架构裁决

> **时效：A 现行（架构裁决部分）** · 裁决 2026-11-28 · 复核 2026-12-06
>
> **已落地的部分**：终端三页签（升级树 / 核心状态 / 建造）、队列抽屉、材料预览。
> **未落地的部分**：AE2WTLib 无线终端接入（`compat/` 无 wtlib）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 日期：2026-11-28（**2026-12-06 复核：三页签已落地，WTLib 未做**）
- 状态：**已裁决，主体已实施**
- 触发：用户实机试玩反馈

---

## 0. 用户的原始反馈

> 这个面板和我预期相差甚远，升级节点树在哪？右键虚空发电核心无反应，
> 这个面板应该是像 ME 合成终端一样，是实体方块，且需要接入网络才能用，
> 而不是拿在手上就能用。

三条问题，全是**架构层面的设计缺失**，不是 bug：

| 用户观察 | 代码事实 | 性质 |
|---|---|---|
| 右键核心无反应 | `PowerCoreBlock.useWithoutItem` 直接 `PASS` | 未实现 |
| 拿在手上就能开 | `VoidCorePanelItem extends Item`，右键即开 | 载体错了 |
| 升级节点树在哪 | **不存在**，只有 7 行平铺列表 | 未实现 |

`docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` 已把拓扑、正交维度、时代边界、UI 接口全部设计好
（701 行），**但没有一行代码实现它**。

---

## 1. 裁决表

| # | 项 | 裁决 |
|---|---|---|
| 1 | 载体 | **AE2 Part，挂线缆上，与 ME 合成终端同形态** |
| 2 | 视觉风格 | 与原版 ME 终端相同 |
| 3 | 核心面板 | **只能查看状态** |
| 4 | 升级入口 | **只在虚空升级终端里** |
| 5 | 网络要求 | 终端像 ME 合成终端一样**必须接入 ME 网络** |
| 6 | 核心离线 | 终端显示「核心未连接网络」 |
| 7 | `void_core_panel` 物品 | **废弃** |
| 8 | 树 UI 形态 | **可滚动、缩放、扩大、拖动，参考 FTB** |

---

## 1.5 载体纠正（重要）

我最初把「实体方块」理解成「独立 Block」，并向子代理派了这个任务 —— **理解错了**。

用户澄清「终端类型和 ME 合成终端一致」，而 AE2 源码事实：

```
appeng/parts/reporting/CraftingTerminalPart.java
  public class CraftingTerminalPart extends AbstractTerminalPart

AEPartIds.java:253
  public static final ResourceLocation CRAFTING_TERMINAL = id("crafting_terminal");
```

**AE2 的所有终端都是 `Part`，没有一个独立 Block**：

| 终端 | 类型 |
|---|---|
| `CraftingTerminalPart` | Part |
| `ItemTerminalPart` | Part |
| `PatternEncodingTerminalPart` | Part |
| `PatternAccessTerminalPart` | Part |

Part 挂在**线缆**上（`IPartItem` + `PartModels`），不是放在地上。
所以「虚空升级终端」也必须是 Part —— 这是「和 ME 合成终端一致」的唯一正确解读。

我已中断基于错误前提的方块版子代理，改派 Part 版。

---

## 2. 三方职责划分

```
┌─────────────────────┐        ┌──────────────────────┐
│  PowerCoreBlock     │        │ VoidUpgradeTerminal  │
│  （发电核心）        │        │ （虚空升级终端）      │
├─────────────────────┤        ├──────────────────────┤
│ 右键 = 投料         │        │ 右键 = 打开升级树     │
│ 空手右键 = 状态页   │        │ 必须接 ME 网络        │
│ ❌ 不能升级         │        │ 核心不在网络 → 提示   │
└─────────────────────┘        └──────────────────────┘
         │                              │
         │  同一个 ME 网络               │
         └──────────┬───────────────────┘
                    ▼
         ┌────────────────────┐
         │  IGrid.getMachines │
         │  (PowerCoreBlock[] │
         └────────────────────┘
```

### 2.1 核心方块

| 交互 | 行为 |
|---|---|
| 空手右键 | 打开**只读**状态面板（AE/t、模式、投料速度、联系度） |
| 手持物品右键 | **投料**（M1 主通道，不能破坏） |

**状态面板复用** `PowerCoreScreen` / `PowerCoreMenu`，加 `readOnly` 标志，
不创建 `UpgradeButton`。

### 2.2 虚空升级终端

| 交互 | 行为 |
|---|---|
| 右键 | 打开升级树 GUI |
| 已接网 + 核心在线 | 正常显示树，可购买 |
| 已接网 + 核心离线 | 显示「核心未连接网络」 |
| 未接网 | 显示「终端未接入网络」 |

**找核心的实现**（已核实 AE2 1.21.1 API）：

```java
// appeng/api/networking/IGrid.java:90
<T> Set<T> getMachines(Class<T> machineClass);
// appeng/api/networking/IGrid.java:100
<T> Set<T> getActiveMachines(Class<T> machineClass);
```

```java
public PowerCoreBlockEntity findCore() {
    var grid = getMainNode().getGrid();
    if (grid == null) return null;
    return grid.getMachines(PowerCoreBlockEntity.class)
               .stream().findFirst().orElse(null);
}
```

**多核心策略**：一个网络可能有多个核心，`findFirst()` 取第一个。
在 javadoc 里写明这个策略是**暂时的**，将来可能需要"选中的核心"概念。

---

## 3. 升级树 UI 规格

### 3.1 三条硬约束（来自 `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` §8）

| 规则 | 后果 |
|---|---|
| 连线**只**从 `prerequisites` 来 | 按布局邻近自动连线 → 玩家以为 A 能买 B |
| 颜色**只**表达状态 | 按 `category` 上色 → 把内部设计暴露成视觉分类 |
| 布局支持任意 DAG | 假设「三列」→ 无法表达分岔/汇合 |

### 3.2 节点状态色

| 状态 | 表现 |
|---|---|
| 已满级 | 最亮填充 |
| 已解锁未满级 | 中亮填充 |
| 可购买 | 边框高亮 |
| 前置未满足 | 暗淡 + 锁 |
| 不可达成（`not`） | 最暗 |
| 重要突破（`rule`） | **尺寸更大**，不用颜色 |

### 3.3 视图操作

| 操作 | 绑定 |
|---|---|
| 拖动 | 左键按住空白处 |
| 缩放 | 滚轮，**以鼠标位置为中心** |
| 滚动 | 平移 |
| 裁剪 | 视图区外不绘制 |

### 3.4 已知的临时方案

**节点坐标**：`UpgradeNode` 只有 `layer`，**没有 lane/order**。

临时方案：按 `layer` 分层（纵向），同层按 `id` 排序（横向）。

> ⚠️ 这不是最终方案。`docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` §5.0 提到
> `layout.layer` / `lane` / `order` 三字段，但数据包尚未提供。
> 加字段后要替换。

---

## 4. 实施拆分（三路并行）

| 任务 | 范围 | 不碰 |
|---|---|---|
| **A. 终端方块** | 方块 + BE + 注册 + 找核心 + 纹理占位 | GUI 渲染 |
| **B. 核心只读** | `useWithoutItem` + 只读标志 + 废弃面板物品 | 升级逻辑 |
| **C. 树 UI** | Screen + Menu + 视图变换 + 连线 | 终端方块本身 |

**三者的接缝**：
- A 提供 `isCoreOnline()` / `isConnected()` / `findCore()` 给 C 用
- B 与 C 都复用 `ServerUpgradeAccess`（升级逻辑不变）
- C 的 `UpgradeTreeMenu` 需要 A 的 BE 作为容器

---

## 5. 废弃清单

| 项 | 处理 |
|---|---|
| `VoidCorePanelItem.java` | 删除 |
| `ModItems.VOID_CORE_PANEL` | 移除注册 |
| `void_core_panel` 配方 JSON | 删除 |
| 相关 lang 条目 | 删除 |
| `PowerCoreBlock.useItemOn` 里对它的引用 | 清理 |

**存档影响**：玩家背包里的该物品变空气。模组开发期可接受（用户明确裁决"废弃"）。

---

## 6. 不做的事

| 不做的 | 原因 |
|---|---|
| 改能源模型 | 用户裁决：两件事不同时改 |
| 改网络协议 | 刚修完 `notNodes` 顺序 bug，不再动 |
| 改 `UpgradeNode` 加 layout 字段 | 数据包格式变更，独立任务 |
| 精细美术 | 用户明确：前期只做毛胚 |
