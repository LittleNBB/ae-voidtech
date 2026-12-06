# IMPL_BRIEF.md — 实装简报（给编码 Agent）

> **时效：E 已废止** · 生成 2026-11-27 · 复核 2026-12-06
>
> 🔴 编码简报，**已执行完毕且其中分面配置部分已作废**。勿照它实现。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> 生成：2026-11-27 · 本文件曾定义为实装的唯一交付依据。
> **⚠️ 见下方过期声明：本文的分面配置部分已作废，不要再照它实现。**

> ## ⚠️ 部分内容已过期（2026-11-28）
>
> 本文提到的**分面 I/O 配置**（`SideMode`、面按钮、`DATA_SIDE_0`、六个面的输入/输出切换）
> **已从代码中删除**。现行设计是固定的「顶面输入、其余五面输出 FE」，
> 见 `docs/design/ARCH_DECISIONS.md` 的 **AD-13**。
>
> 另外**升级入口**已从核心 GUI 迁往独立的「虚空升级终端」（AD-12）。
>
> 本文其余内容（AE2 源码取证、能量核算、槽位配方等）仍然有效。


---

## 0. 铁律

1. **只做本文件列出的改动**，不要顺手重构其他部分。
2. **每完成一个 Slice 必须 `gradlew build` 通过**（用 `mc_gradle` 工具，不要直接 shell 跑 gradlew）。
3. **不改 `mod_id`、不改资源命名空间**（`voidcore` / `dev.voidcore`）。
4. **不改 `docs/archive/PLAN.md`**（已降级为历史参考）。
5. 所有文本 UTF-8 **无 BOM**；中文只放 lang/注释，Java 字符串用 `Component.translatable`。
6. 改完在 Slice 末尾追加一段「实装记录」到本文件末尾（做了什么、编译结果、遗留什么）。

---

## 1. 项目现状（不要重新调研）

- 根目录：`X:\AI\AI对话\我的世界模组开发\void-core`
- MC 1.21.1 / NeoForge 21.1.249 / moddev 2.0.144 / JDK 21 / AE2 19.2.20（compileOnly，**硬依赖**）
- 当前 `build` 绿，jar 可产出；`runServer`/`runClient` 冒烟通过
- 已有代码：注册体系完整、仪式（左键三层压缩）、投料、面板 GUI、升级树（占位成本 flint×1）

**关键文件**（都在 `src/main/java/dev/voidcore/`）：

| 文件 | 当前状态 |
| --- | --- |
| `logic/CoreMath.java` | 九步公式，但含 `pendingUnits` 缓冲（要删） |
| `blockentity/PowerCoreBlockEntity.java` | `AENetworkedBlockEntity`，424 行；含 `pendingUnits`/`feed()`/AE 注入 |
| `block/PowerCoreBlock.java` | `AEBaseEntityBlock`，`useItemOn` 右键投料 |
| `registry/ModCapabilities.java` | 只注册 `IN_WORLD_GRID_NODE_HOST` |
| `VoidCoreConfig.java` | 15 个配置键 |
| `menu/PowerCoreMenu.java` | 9 个 ContainerData + `clickMenuButton` |
| `client/PowerCoreScreen.java` | 176×166 纯绘制 + 3 个升级按钮 |

---

## 2. Slice 1：核心机制（**最高优先级**）

### 2.1 AD-0 冷启动死锁修复（1 行）

**问题**：核心接上 ME 网络后永远不发电，因为等 `isActive()` 才注入，而 `isActive()` 需要网络先有电。

**证据**（AE2 官方源码 `neoforge/v19.2.20-2-g67d2a9b08`）：
- `EnergyService.java:243-263`：`publicHasPower` 需要 `extractAEPower(0.1, SIMULATE) > 0`
- `VibrationChamberBlockEntity.java:247-261`：AE2 自家振动室注入前**只判 `grid != null`**，无 `isActive()`

**修复**：`PowerCoreBlockEntity.java:156`

```java
// 改前
if (!hasCompatCard() && getMainNode().isActive()) {
// 改后
if (!hasCompatCard() && getMainNode().getGrid() != null) {
```

**同时**：`isOnline()`（第 351 行）也应改为 `getMainNode().getGrid() != null`，否则 GUI 会显示"离线"假象。

### 2.2 删除 `pendingUnits` 缓冲

**裁决**：核心不存物质，供给缓存在外部（箱子/网络）。

**`CoreMath.java` 改动**：
- `State` 记录删掉 `pendingUnits` 字段 → `State(contact, emaRate, bandwidthLevel, outputLevel)`
- `Result` 记录删掉 `pendingUnits` → `Result(contact, emaRate, speedRatio, aePerTick, waste)`
- `tick()` 签名改为接收**本 tick 真实吞噬量**：

```java
public static Result tick(State in, int consumedThisTick, VoidCoreConfig.Params params) {
    // 1. bandwidth 仅用于算 speedRatio 的分母
    double bandwidthPerTick = bandwidth(params, in.bandwidthLevel());

    // 2. consumed 由调用方传入（真实吞噬量，已受容量限制）
    double consumed = Math.max(0, consumedThisTick);

    // 3. EMA
    int window = Math.max(1, params.emaWindowTicks());
    double k = 1.0D / window;
    double emaRate = in.emaRate() * (1.0D - k) + consumed * k;

    // 4. speedRatio = 本 tick 吞噬 / 吞吐上限
    double speedRatio = clamp01(emaRate / Math.max(bandwidthPerTick, EPS));

    // 5-9 保持原样：gain / decay / contact / maxAe / aePerTick
}
```

**删除**：2b 缓冲上限夹取逻辑（`pendingBufferUnits` 相关）。

### 2.3 配置整数化

`VoidCoreConfig.java`：

| 键 | 现值 | 改为 | 说明 |
| --- | --- | --- | --- |
| `feeding.bandwidthBase` | `0.05` | **`1.0`** | 初始 1 个/tick = 每秒 20 个 |
| `feeding.bandwidthPerLevel` | `0.05` | **`1.0`** | 每级 +1 个/tick |
| `feeding.pendingBufferUnits` | `256` | **删除** | 缓冲已废除 |

**`Params` record 同步**：删掉 `pendingBufferUnits` 字段。

**注意**：`contactGainPerUnit` 保持 `0.0025` 不动（数值调优不在本阶段）。

### 2.4 核心暴露 `IItemHandler`（容量 = 吞吐上限）

**模型**：核心就是一个容量等于吞吐上限的箱子。管道推入，核心同 tick 吞掉。

在 `PowerCoreBlockEntity` 加：

```java
/** 输入槽：容量 = 当前吞吐上限（整数）。管道推入，核心每 tick 吞掉。 */
private final ItemStackHandler inputHandler = new ItemStackHandler(1) {
    @Override
    public int getSlotLimit(int slot) {
        // 容量 = 吞吐上限（向下取整，至少 1）
        return Math.max(1, (int) throughputPerTick());
    }

    @Override
    public boolean isItemValid(int slot, ItemStack stack) {
        // 工具类物品不当燃料（面板、兼容卡）
        return !stack.is(ModItems.VOID_COMPAT_CARD.get())
            && !stack.is(ModItems.VOID_CORE_PANEL.get());
    }

    @Override
    protected void onContentsChanged(int slot) {
        PowerCoreBlockEntity.this.setChanged();
    }
};

private double throughputPerTick() {
    return CoreMath.bandwidth(
        VoidCoreConfig.Params.fromConfig(),
        UpgradeTree.levelOf(this.levels, UpgradeTree.BANDWIDTH));
}
```

**暴露 capability**（`ModCapabilities.java`）：

```java
event.registerBlockEntity(
    Capabilities.ItemHandler.BLOCK,
    ModBlockEntities.POWER_CORE.get(),
    (be, side) -> {
        if (side == null) return null;
        return be.getInputHandler();   // Slice 3 会按面过滤；Slice 1 先全部暴露
    });
```

**tick 里吞噬**（`tickServer()` 开头）：

```java
// 从输入槽吞噬：取 min(吞吐上限, 槽内数量)
int inSlot = this.inputHandler.getStackInSlot(0).getCount();
int wantConsume = Math.min(inSlot, (int) Math.floor(throughputPerTick()));
int consumed = 0;
if (wantConsume > 0) {
    this.inputHandler.extractItem(0, wantConsume, false);
    consumed = wantConsume;
}
// 传入 CoreMath
CoreMath.Result out = CoreMath.tick(state, consumed, params);
```

**关键**：吞噬后物品**永久消失**（进虚空），不产生掉落。

### 2.5 保留右键投料

`PowerCoreBlock.useItemOn` 的 `feed()` 路径**保留**，但改为：把物品插入 `inputHandler`（若塞得下），塞不下就返回失败。

```java
// feed() 改为：
public boolean feed(ItemStack stack, @Nullable Player player) {
    if (stack == null || stack.isEmpty()) return false;
    if (this.level == null || this.level.isClientSide()) return false;
    if (stack.is(ModItems.VOID_COMPAT_CARD.get()) || stack.is(ModItems.VOID_CORE_PANEL.get())) return false;

    ItemStack remainder = this.inputHandler.insertItem(0, stack.copyWithCount(1), false);
    return remainder.isEmpty();   // 塞进去了才算成功
}
```

### 2.6 Slice 1 验收

- `gradlew build` 通过
- `runServer` 能启动到 `Done (x.xxxs)!`
- 不再有 `pendingUnits` / `pendingBufferUnits` 相关代码（可 grep 确认）
- `PowerCoreBlockEntity` 里有 `inputHandler` 且 `getSlotLimit()` 用吞吐上限

---

## 3. Slice 2：FE 输出

### 3.1 三步走

1. **FE 池**：`feStored`（double，内部精度）→ 对外 `int`。每 tick 插卡时 `feStored += aePerTick × fePerAe`，上限 `economy.feBufferCapacity`。
2. **能力注册**：`registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ...)`，返回 `IEnergyStorage` 实现。
3. **往返取整**：`extractEnergy` 必须先夹取再返回，防造电。

### 3.2 `IEnergyStorage` 契约（照抄，不要发明）

```java
public class FeOutput implements IEnergyStorage {
    @Override public int receiveEnergy(int maxReceive, boolean simulate) {
        return 0;                                    // 硬禁能量输入（防永动机）
    }
    @Override public boolean canReceive() { return false; }
    @Override public boolean canExtract() { return core.hasCompatCard(); }
    @Override public int getEnergyStored() {
        return (int) Math.floor(Math.min(core.feStored, Integer.MAX_VALUE));
    }
    @Override public int getMaxEnergyStored() {
        return VoidCoreConfig.FE_BUFFER_CAPACITY.get();
    }
    @Override public int extractEnergy(int maxExtract, boolean simulate) {
        if (!core.hasCompatCard()) return 0;
        int available = (int) Math.floor(core.feStored);
        int toGive = Math.min(maxExtract, available);
        toGive = roundTripClamp(toGive);             // 见 3.3
        if (!simulate && toGive > 0) core.feStored -= toGive;
        return toGive;
    }
}
```

### 3.3 往返取整（防造电/丢电）

参考 Mekanism `convertToAndBack`（`参考资料与实现要点/05-Mekanism-FE接入机制.md:194-203`）：

```java
/** 把 FE 量夹取到"调用方实际能收到"的最小整数单位，宁可少给绝不白送。 */
private int roundTripClamp(int fe) {
    double fePerAe = VoidCoreConfig.FE_PER_AE.get();   // 默认 2.0
    if (fePerAe <= 0) return 0;
    // FE -> AE -> FE 往返，向下取整
    double ae = fe / fePerAe;
    double backToFe = ae * fePerAe;
    int clamped = (int) Math.floor(backToFe);
    // 有余数就再降一档，避免亚单位被"白送"
    if (clamped > 0 && (backToFe - clamped) > 1e-9) {
        return Math.max(0, clamped);
    }
    return clamped;
}
```

> 若 `fePerAe` 为 2.0（整数比）时这个函数等价于恒等，非整数比才起作用。必须保留，因为配置可改。

### 3.4 输出切换（AD-4）

```java
// tickServer 里，第 10 步：
if (hasCompatCard()) {
    // 插卡 → FE 输出（AE 停止）
    double feGain = ae * VoidCoreConfig.FE_PER_AE.get();
    this.feStored = Math.min(this.feStored + feGain, VoidCoreConfig.FE_BUFFER_CAPACITY.get());
} else if (getMainNode().getGrid() != null) {
    // 未插卡 → AE 输出
    double leftover = grid.getEnergyService().injectPower(ae, Actionable.MODULATE);
    if (leftover > 0) this.wasteAccum += leftover;
}
// 都未满足（无卡无网格）→ 不输出（Q-c 裁决）
```

### 3.5 Slice 2 验收

- `build` 通过
- `receiveEnergy` 恒 0（grep 确认）
- `extractEnergy` 有 `roundTripClamp`
- 装卡后 `feStored` 会增长（可加 `debug.logEnergyPerSecond` 日志观察）

---

## 4. Slice 3：分面配置 + GUI

### 4.1 数据结构

新建 `logic/SideMode.java`：

```java
public enum SideMode {
    DISABLED,    // 不参与 I/O（默认）
    INPUT,       // 输入物质（暴露 IItemHandler）
    FE_OUTPUT    // 输出 FE（暴露 IEnergyStorage）
}
```

`PowerCoreBlockEntity` 加 `SideMode[] sideModes = new SideMode[6]`（索引 = `Direction.ordinal()`）。

**NBT**：`tag.putIntArray("sides", ...)` / `tag.getIntArray("sides")`。

### 4.2 capability 按面过滤

`ModCapabilities.java`：

```java
// ItemHandler：只有 INPUT 面暴露
event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, POWER_CORE.get(),
    (be, side) -> side != null && be.getSideMode(side) == SideMode.INPUT ? be.getInputHandler() : null);

// EnergyStorage：只有 FE_OUTPUT 面暴露，且必须插卡
event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, POWER_CORE.get(),
    (be, side) -> side != null && be.getSideMode(side) == SideMode.FE_OUTPUT && be.hasCompatCard()
        ? be.getFeOutput() : null);
```

### 4.3 GUI 按钮

`PowerCoreMenu`：

```java
public static final int SIDE_BUTTON_BASE = 100;   // 面按钮 id 起点

@Override
public boolean clickMenuButton(Player player, int id) {
    if (id >= SIDE_BUTTON_BASE) {
        Direction d = Direction.values()[id - SIDE_BUTTON_BASE];
        if (this.core == null) return false;
        this.core.cycleSideMode(d);              // DISABLED → INPUT → FE_OUTPUT → ...
        return true;
    }
    // 原有升级逻辑
}
```

`PowerCoreScreen`：画 6 个按钮（N/S/E/W/U/D），显示当前模式（灰/绿/橙）。

**ContainerData 扩展**：`DATA_COUNT` 从 9 增加到 15（每面一个 int）。

### 4.4 Slice 3 验收

- `build` 通过
- GUI 能点击切换面的模式
- 切换后 capability 立即生效（`invalidateCapabilities`）

---

## 5. Slice 4：验证

1. `mc_gradle build` → 必须 SUCCESSFUL
2. `mc_gradle runServer` → 到 `Done (x.xxxs)!`，无本模组异常
3. grep 确认：`pendingUnits` 已消失、`receiveEnergy` 返回 0
4. 更新 `docs/archive/NOTES.md` 的「代码地图」与「已知限制」章节
5. 在下方追加实装记录

---

## 6. 不要做的事（防跑偏）

| ❌ 不要 | 原因 |
| --- | --- |
| 改 `mod_id` / 包名 | AD-8 未裁决 |
| 调整 `contactGainPerUnit` 等数值平衡 | 不在本阶段 |
| 实现流体/化学品输入 | 需先做升级节点（后续阶段） |
| 实现 `ae_extract` 解锁节点 | 同上门禁设计未开始 |
| 重写 `GenesisHandler` | 仪式已验收，不动 |
| 加自定义网络包 | 用 `clickMenuButton` 即可 |
| 引入第三方 GUI 库 | 只用原版 `GuiGraphics` |

---

## 7. 实装记录（Agent 完成后在此追加）

<!-- Agent: 每个 Slice 完成后在此追加一段 -->

### Slice 1 实装记录（2026-11-27，impl-slice1）

**完成**：
- `CoreMath`：`State`/`Result` 删 `pendingUnits`；`tick(State, int consumedThisTick, Params)`；删 2b 缓冲夹取
- `PowerCoreBlockEntity`：AD-0 修复（`getGrid() != null`）；新增 `inputHandler`（容量 = 吞吐上限）；`feed()` 改为插入槽；NBT `"input"`；破坏掉残余物
- `VoidCoreConfig`：`bandwidthBase`/`bandwidthPerLevel` → 1.0，**下限也从 0.001 提到 1.0**
- `ModCapabilities`：注册 `Capabilities.ItemHandler.BLOCK`（具名面暴露，`side == null` 返回 null）
- `UpgradeTree`：`applyEffects` 去掉 `pendingBufferUnits` 实参

**三处必要偏离**：
1. `side == null` 返回 null（简报原示例是"全部暴露"）——否则 M2-001-C 的分面过滤加不上
2. `bandwidthBase` 的 `defineInRange` **下限**从 0.001 提到 1.0 —— 否则配置可填 0.5，`(int)` 后为 0，槽满却吞不动，永久卡死
3. `rich_fuel` ×5 未接入吞噬路径（`RICH_FUEL`/`FUEL_UNITS_PER_ITEM`/`RICH_FUEL_MULTIPLIER` 三常量保留未用）—— 按"不调数值平衡"暂不接

**build**：BUILD SUCCESSFUL。`pendingUnits|pendingBufferUnits` grep 命中 0。

### M2-001-A 第二部分（AE 抽取，2026-11-27，impl-ae-extract）

**完成**：
- `UpgradeTree`：新增 `AE_EXTRACT = "ae_extract"`（maxLevel 1，追加在表末，**不** locked）
- `PowerCoreBlockEntity`：新增 `extractFromAe(int remainingBudget)`；`consumeFromInputSlot(int budget)`；`tickServer` 统一结算；`loadTag` 的 NBT 长度判断改为**前缀兼容**（旧存档 5 长数组不再丢等级）
- `PowerCoreMenu`：`DATA_COUNT` 9 → 10（6 个节点等级槽）
- lang：`voidcore.upgrade.ae_extract` / `.name` / `.1`（中英各 3 条）

**统一结算（关键，防双倍占额度）**：
```java
int throughput = (int) Math.floor(CoreMath.bandwidth(params, bandwidthLevel));
int fromInput  = consumeFromInputSlot(throughput);
int remaining  = Math.max(0, throughput - fromInput);
int fromAe     = extractFromAe(remaining);
int consumed   = fromInput + fromAe;
```
证明：`fromInput <= throughput`（内部 `want = min(slotCount, budget)`），`fromAe <= remaining`（三重夹取），故和为 `<= throughput`。

**AE 抽取用的官方 API**（均来自 `参考模组/Applied-Energistics-2` @ 1.21.1 / v19.2）：

| 用途 | 签名 | 源文件 |
| --- | --- | --- |
| 网格 | `IGrid IGridNode.getGrid()` | `appeng/api/networking/IGridNode.java` |
| 库存服务 | `MEStorage getInventory()` | `IStorageService.java:41` |
| 抽取 | `long extract(AEKey, long, Actionable, IActionSource)` | `MEStorage.java:86` |
| 枚举 | `KeyCounter getAvailableStacks()` | `MEStorage.java:108` |
| 动作源 | `IActionSource.ofMachine(IActionHost)` | `IActionSource.java:69` |

`IActionSource.ofMachine(this)` 成立的原因：`AENetworkedBlockEntity extends AEBaseBlockEntity implements IGridConnectedBlockEntity`，而 `IGridConnectedBlockEntity extends IActionHost` 并提供 `default IGridNode getActionableNode()`。

**build**：BUILD SUCCESSFUL。

### 待修问题（下一轮）

| # | 问题 | 严重度 | 处置 |
| --- | --- | --- | --- |
| 1 | `PowerCoreScreen` 的 `ROWS = 3`，`ae_extract` 是下标 5 → **玩家点不到该节点** | **P0 功能不可达** | 🔧 进行中（impl-gui-rows） |
| 2 | `extractFromAe` 用 `getAvailableStacks()` 每 tick 全量构建 | P1 性能 | 官方 javadoc 明说 **`getCachedInventory()` 优于 `getAvailableStacks()`**（`IStorageService.java`），应改用它 + `extract(MODULATE)` 扣减 |
| 3 | 抽取顺序非确定（`KeyCounter.keySet()` 是 `HashSet`） | P2 | 后续需要"优先抽某类"再加排序 |
| 4 | 无实机验证 | P1 | Slice 4 处理 |

### Slice 1 — 核心机制（完成 · 2026-11-27）

**做了什么**

1. **AD-0 冷启动修复**：`PowerCoreBlockEntity#tickServer` 的 AE 注入门禁 `getMainNode().isActive()` → `getMainNode().getGrid() != null`；`isOnline()` 同步改（GUI 不再显示“离线”假象）。
2. **删除 `pendingUnits`**：`CoreMath.State(contact, emaRate, bandwidthLevel, outputLevel)`、`CoreMath.Result(contact, emaRate, speedRatio, aePerTick, waste)`，`tick(State, int consumedThisTick, Params)` 改为吃调用方传入的真实吞噬量；2b 缓冲夹取逻辑整段删除；`PowerCoreBlockEntity` 删字段/删 NBT `"pending"` 读写/删 `getPendingUnits()`。
3. **配置整数化**：`bandwidthBase` 0.05 → **1.0**（range 下限提到 1.0）、`bandwidthPerLevel` 0.05 → **1.0**；删除 `feeding.pendingBufferUnits` 键、`PENDING_BUFFER_UNITS` 字段与 `Params.pendingBufferUnits`（`UpgradeTree#applyEffects` 的构造同步去掉该参数）。`contactGainPerUnit` 等数值未动。
4. **暴露 `IItemHandler`**：新增 `inputHandler`（`ItemStackHandler(1)`，重写 `public int getSlotLimit` = `max(1, (int) throughputPerTick())`，拒绝面板/兼容卡）；`tickServer` 开头 `consumeFromInputSlot()` 取 `min(槽内数量, floor(吞吐上限))` 并 `extractItem(0, n, false)`（物品进虚空、无掉落）；`feed()` 改为 `insertItem(0, copyWithCount(1))` + 余量为空才算成功（保持 `useItemOn` 的 `shrink(1)` 契约）；`ModCapabilities` 注册 `Capabilities.ItemHandler.BLOCK`。
5. NBT：新增 `"input"` 槽存档；旧存档的 `"pending"` 键直接忽略（缺失不崩）。

**编译结果**：`mc_gradle build` → **BUILD SUCCESSFUL**（3 次，仅 `ClientSetup` 两条既有的 `EventBusSubscriber.Bus` 过时警告）。

**遗留 / 待后续**：FE 输出（Slice 2）、分面过滤（Slice 3，现由 `side == null → null` 占位）、`RichFuel` 标签的 ×5 分层计价（当前吞噬按 1 物品 = 1 单位，标签常量保留未接入）。
