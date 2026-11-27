# SIDE_CONFIG_DESIGN.md — 分面 I/O 配置设计

> M1.5-006 · 2026-11-27
> **性质：设计文档，不含代码改动**（`src/` diff = 0）。
> 依据：项目负责人裁决 + AE2 / Mekanism / ae2lt 官方源码实证。
> 方法：先读官方源码 → 再查 API 文档 → 再追调用链 → 最后才反编译。

---

## 0. 本项目采用的分面配置方案

### 裁决

> 用户原话：「可配置哪个面输入、哪个面输出电量，闪电科技和 mek 里应该有现成的机器配置代码可以参考」

**核心要求**：
- 每个面可独立配置为「输入物质」/「输出电量」/「禁用」
- 输入面：核心从该面拉取物品（容器、AE 网络）
- 输出面：核心从该面暴露 FE capability（别人来抽）

### 关键设计决策：用 **绝对方向**，不用相对朝向

| 方案 | 说明 | 本项目选择 |
| --- | --- | --- |
| Mekanism `RelativeSide` | 相对方块朝向（FRONT/BACK/LEFT/RIGHT/TOP/BOTTOM），`getDirection(facing)` 换算 | ❌ 不采用 |
| AE2 `RelativeSide` + `BlockOrientation` | 同上，AE2 版（`appeng.api.orientation.RelativeSide`） | ❌ 不采用 |
| **绝对 `Direction`** | 直接按 NORTH/SOUTH/EAST/WEST/UP/DOWN 配置 | ✅ **采用** |

**理由（基于本项目实际代码）**：

1. **我们的核心没有朝向**。`PowerCoreBlock` 继承 `AEBaseEntityBlock`，其 `getOrientationStrategy()` 默认 `OrientationStrategies.none()`（`PowerCoreBlock.java:31` 的注释明确写了这一点）。没有「前」的概念，相对面就退化成绝对面，多一层抽象没有收益。

2. **相对面存在的意义是「旋转方块后配置跟着转」**。我们不做朝向，就没有这个需求。

3. **AE2 的 `RelativeSide.fromUnrotatedSide()` 就是为无朝向方块准备的**——它直接把绝对 `Direction` 映射到固定枚举（`DIRECTION.NORTH → FRONT` 等）。既然我们的方块永远不转，直接用 `Direction` 等价且更直观。

**若将来加朝向**（M3 多方块可能需要），再引入 `RelativeSide` 即可，届时用 `BlockOrientation.getSide(RelativeSide)` 换算。当前不做。

---

## 1. 数据结构

### 1.1 每面三种状态

```java
public enum SideMode {
    DISABLED,      // 该面不参与任何 I/O（默认）
    INPUT,         // 该面输入物质（核心从此面拉取物品）
    FE_OUTPUT      // 该面输出 FE（暴露 IEnergyStorage capability）
}
```

**为什么只有单向**：物质流是「进」、能量流是「出」，两者本质不同向。不设 `BOTH` 避免语义混乱（一个面既输入物质又输出电力会让玩家困惑）。

**AE 能量输出不走面**：AE 通过 ME 网格注入（`injectPower`），与物理面无关——线缆贴任意面都能连上（`AECableType.SMART`）。所以面配置只管「物质输入」和「FE 输出」。

### 1.2 存储

```java
// PowerCoreBlockEntity 内
private final SideMode[] sideModes = new SideMode[6];   // 索引 = Direction.ordinal()

// 默认值：全部 DISABLED（插卡后玩家自行配置，或可在 config 给默认）
```

**NBT 序列化**：`int[] sideModes` → `tag.putIntArray("sides", ...)`，与现有 `upg` 的 IntArray 模式一致。

### 1.3 为什么不用 EnumMap

`Direction` 的 ordinal 固定（6 个），`SideMode[6]` 最简单、NBT 序列化直接、无装箱开销。

---

## 2. 输入面：核心主动抽取

### 2.1 抽取逻辑（每 tick）

```
for each direction where sideModes[d] == INPUT:
    target = level.getBlockEntity(pos.relative(d))
    if (target == null) continue
    
    // ① 先问容器
    IItemHandler inv = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, d.getOpposite())
    if (inv != null):
        // 按吞吐上限抽取（AD-3 裁决：无内部缓冲）
        want = ceil(throughputPerTick)          // 见 §2.3
        for slot in inv:
            extracted = inv.extractItem(slot, want, true)   // SIMULATE
            if (extracted > 0):
                inv.extractItem(slot, extracted, false)     // MODULATE
                consumed += extracted
                break
    
    // ② 若无容器，问 AE 网络（若此面朝向 AE 线缆）
    //    —— 实际上 AE 走网格注入，不走物理面，见 §2.2
```

### 2.2 AE 网络作为供给源：走网线，不走面

**重要**：AE 的能量和物品都通过 ME 网格，不通过物理面。

- **能量输出**：`grid.getEnergyService().injectPower(...)` —— 线缆贴任意面都行
- **物品抽取**：`grid.getStorageService().getInventory().extract(...)` —— 核心作为网格节点，只要接网就能抽取网络物品

**所以「输入面」只对非 AE 容器有意义**：

| 供给源 | 走什么 | 需要面配置吗 |
| --- | --- | --- |
| 箱子/漏斗/管道（`IItemHandler`） | 物理面 | ✅ 需要 |
| ME 网络物品 | 网格（自动，接网即可） | ❌ 不需要 |
| 玩家手动投料（右键） | `useItemOn` | ❌ 不需要 |

**结论**：输入面配置 = 「从哪几个相邻容器拉物品」。AE 抽取是独立能力，接网即生效。

### 2.3 吞吐上限如何作用于抽取（AD-3 裁决的落地）

**AD-3 结论：删除 `pendingUnits` 缓冲**（用户裁决：「缓存是外包的」）。

```
CoreMath.tick():
  consumed = min(throughputPerTick, 实际从供给源取到的量)
  // 没有 pending 缓冲，取多少算多少
```

`bandwidth`（现 0.05 单位/tick = 1 个/秒）→ 改为**每 tick 最多取多少个物品**。

**取整处理**：`0.05 个/tick` 意味着 20 tick 取 1 个。实现上需要**累积小数**：

```java
private double extractAccumulator;   // 跨 tick 累积的抽取预算

每 tick:
  extractAccumulator += throughputPerTick;        // 0.05
  int wantWhole = (int) Math.floor(extractAccumulator);
  if (wantWhole > 0):
      int got = extractUpTo(wantWhole);
      extractAccumulator -= got;                  // 只扣实际取到的
```

这样 `0.05/tick` 就是每秒 1 个，不会因为取整而变成 0 或 20/秒。

---

## 3. 输出面：暴露 FE capability

### 3.1 按面暴露

```java
// registry/ModCapabilities.java
event.registerBlockEntity(
    Capabilities.EnergyStorage.BLOCK,
    ModBlockEntities.POWER_CORE.get(),
    (be, side) -> {
        // side == null 表示「任意面查询」；FE 输出必须指定面
        if (side == null) return null;
        if (be.getSideMode(side) != SideMode.FE_OUTPUT) return null;
        return be.getFeStorage();          // 同一个实例即可，内部统一记账
    });
```

**关键**：`side == null` 返回 `null`。AE2 与其他模组查询时通常会给具体面；若给 `null`（无面查询），不应暴露——避免同一块核心被一个「无面」查询同时抽两次。

### 3.2 与 AD-4 插卡的关系

| 插 FE 卡 | `getSideMode(d) == FE_OUTPUT` | capability |
| --- | --- | --- |
| 否 | 任意 | **null**（不暴露，无论面） |
| 是 | 否 | **null** |
| 是 | 是 | **返回 `IEnergyStorage`** |

即：**插卡是总开关，面配置是细分开关**，两者是 AND 关系。

### 3.3 FE 抽取（AD-4c 往返取整）

```java
@Override
public int extractEnergy(int maxExtract, boolean simulate) {
    if (!be.hasCompatCard()) return 0;
    
    int available = (int) Math.floor(be.feStored);           // 只给整数
    int toGive = Math.min(maxExtract, available);
    
    // AD-4c：往返取整，防造电/丢电
    // fePerAe = 2.0 时是整数比，简单；非整数比时必须夹取
    toGive = roundTripClamp(toGive);
    
    if (!simulate) be.feStored -= toGive;
    return toGive;
}
```

`roundTripClamp` 的实现见 `FE_OUTPUT_DESIGN.md` §5.1 与 Mekanism `convertToAndBack` 范式。

---

## 4. GUI：面配置界面

### 4.1 交互形式

参考 Mekanism 的 `GuiSideConfiguration`（面按钮网格）与 ae2lt 的 `MachineOutputConfigMenu`（接口式的面开关）：

**本项目采用**：面板 GUI 内加一个「面配置」区域，6 个按钮（N/S/E/W/U/D），点击循环切换 `DISABLED → INPUT → FE_OUTPUT → DISABLED`。

**实现路径**：复用现有 `PowerCoreMenu#clickMenuButton`（vanilla 按钮包），按钮 id 用 `100 + Direction.ordinal()` 区分升级按钮（0-4）。

```java
// PowerCoreMenu#clickMenuButton
if (id >= SIDE_BUTTON_BASE) {                    // 100+
    Direction d = Direction.values()[id - SIDE_BUTTON_BASE];
    core.cycleSideMode(d);                        // DISABLED → INPUT → FE_OUTPUT → ...
    return true;
}
// 否则按原逻辑走升级
```

**零新增网络包**——与现有升级按钮同一套机制。

### 4.2 显示

6 个按钮上显示方向简写 + 当前模式图标/颜色：
- `DISABLED` 灰
- `INPUT` 绿（进）
- `FE_OUTPUT` 橙（出）

数据同步：现有 `ContainerData` 有 9 槽（`DATA_COUNT = 9`），可扩展为 9 + 6 = 15 槽，每面一个 int（`SideMode.ordinal()`）。

---

## 5. 与现有裁决的一致性检查

| 裁决 | 本设计是否满足 |
| --- | --- |
| AD-1 AE2 必须安装 | ✅ 不涉及 |
| AD-2 无 ME 网格时独立工作 | ✅ FE 输出面不依赖网格 |
| AD-2b 暴露接口不推送 | ✅ `registerBlockEntity` 暴露，被动等抽 |
| AD-3 删除 pendingUnits | ✅ §2.3 核心主动取，无内部物质缓冲 |
| AD-4 FE 卡 = 输出类型解锁 | ✅ §3.2 插卡是总开关 |
| AD-4c 往返取整 | ✅ §3.3 |
| Q-a 内部缓冲 | ✅ FE 池有缓冲（`feBufferCapacity`） |
| Q-b fePerAe=2.0 | ✅ |
| Q-c 未插卡未接网不输出 | ✅ 面配置默认全 DISABLED，且未插卡不暴露 capability |

**全部一致。**

---

## 6. 对现有代码的改动清单（待执行，不在本次文档任务内）

| 文件 | 改动 | 规模 |
| --- | --- | --- |
| `logic/SideMode.java` | **新增**枚举 | 小 |
| `blockentity/PowerCoreBlockEntity.java` | 加 `sideModes[]`、`cycleSideMode`、输入面抽取、FE 缓冲、`extractEnergy` | **大** |
| `logic/CoreMath.java` | 删 `pendingUnits` 相关，改 `consumed` 来源 | **大** |
| `registry/ModCapabilities.java` | 注册 `Capabilities.EnergyStorage.BLOCK` | 小 |
| `menu/PowerCoreMenu.java` | `clickMenuButton` 处理面按钮；`DATA_COUNT` 扩展 | 中 |
| `client/PowerCoreScreen.java` | 画 6 个面按钮 + 模式色 | 中 |
| `VoidCoreConfig.java` | 可能新增 `sides.defaultMode`（可选） | 小 |
| `lang/*.json` | 面模式文案 | 小 |

**注**：`CoreMath` 与 `PowerCoreBlockEntity` 是核心改动，需与 AD-0 修复一起做（都在 tick 路径上）。

---

## 7. 证据来源

| # | 内容 | 来源 | 性质 |
| --- | --- | --- | --- |
| S1 | Mekanism `RelativeSide`（相对朝向六面） | `参考模组/Mekanism/src/api/java/mekanism/api/RelativeSide.java`（分支 `1.21.x` @ `4255aa7`） | 官方源码 [实测] |
| S2 | AE2 `RelativeSide`（无朝向映射） | `参考模组/Applied-Energistics-2/src/main/java/appeng/api/orientation/RelativeSide.java` | 官方源码 [实测] |
| S3 | ae2lt 面配置接口 | `参考模组/AE2-Lightning-Tech-Reborn/src/main/java/com/moakiee/ae2lt/menu/MachineOutputConfigMenu.java` | 官方源码 [实测] |
| S4 | AE2 `BlockOrientation.getSide(RelativeSide)` | 同 S2 目录 `BlockOrientation.java:217` | 官方源码 [实测] |
| S5 | 我方核心无朝向 | `PowerCoreBlock.java:31` 注释 + `OrientationStrategies.none()` | 项目代码 [实测] |
| S6 | Mekanism 面配置 GUI | `mekanism/client/gui/element/window/GuiSideConfiguration.java` | 官方源码 [实测] |
