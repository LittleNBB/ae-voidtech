# SIDE_CONFIG_DESIGN.md — 分面 I/O 配置设计 ⛔ 已废弃
> **时效：E 已废止** · 复核 2026-12-06 · 见 `docs/DOC_STATUS_POLICY.md` §二。
> 保留理由与取代者见 `docs/INDEX.md` §3.5。


> ## ⛔ 本文件整体已废弃（2026-11-28）
>
> **分面 I/O 配置功能已从代码中删除。**
>
> 用户裁决：「算了，不用配置了，默认从顶部输入，四周输出电量，
> **原来的配置界面太突兀了**。」
>
> **现行设计见 `docs/design/ARCH_DECISIONS.md` 的 AD-13「面语义固定」**：
>
> | 面 | 作用 |
> | --- | --- |
> | 顶面（`Direction.UP`） | 输入物质：物品 / 流体 / 化学品 |
> | 其余五面 | 输出 FE |
>
> 代码变更（commit `d8d1c08`）：`SideMode` 枚举、`sideModes[6]` 字段、`"sides"` NBT 键、
> 6 个 GUI 按钮、`DATA_SIDE_0` 同步槽、`cycleSideMode()` 全部删除。
>
> **本文件保留仅作历史记录**，不要照它实现任何东西。下文描述的 `SideMode`、
> 面按钮、`DATA_SIDE_0` 等**在代码里都已不存在**。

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

## 2. 输入面：暴露 `IItemHandler` 接收推送（不是核心去拉）

> ⚠️ 本节曾写成「核心每 tick 主动读邻居容器并 `extractItem`」，**已被用户裁决推翻**。
> 正确模型：**管道/漏斗负责推送，核心只暴露接口 + 容量限制**。完整模型见 §2.3。

### 2.1 核心暴露的 `IItemHandler`

```java
// 只有配置为 INPUT 的面才暴露
event.registerBlockEntity(
    Capabilities.ItemHandler.BLOCK,
    ModBlockEntities.POWER_CORE.get(),
    (be, side) -> {
        if (side == null) return null;                          // 无面查询：不暴露
        if (be.getSideMode(side) != SideMode.INPUT) return null; // 非输入面：不暴露
        return be.getInputHandler();                            // 见 §2.3 的容量实现
    });
```

**为什么必须暴露接口而不是主动去拉**（用户原话：「东西从箱子输入到核心。抽取行为由管道、漏斗这些完成」）：

| | 核心主动拉 | 核心暴露接口 ✅ |
| --- | --- | --- |
| 管道能对接吗 | ❌ 推不进来（核心没接口） | ✅ 标准对接 |
| 漏斗能对接吗 | ❌ 同上 | ✅ 同上 |
| 视角 | 核心是"小偷" | 核心是"容器" |
| 玩家认知 | 反直觉 | 符合 MC 惯例（所有机器都这样） |

### 2.2 AE 网络作为供给源：升级解锁的独立能力

**用户裁决**（2026-11-27）：

> 「两个都要啊，前期通过管道输入，前中期在升级树中点出升级后，解锁了从 ae 中直接抽取物品的能力，从而替代用管道」

**两条供给路径并存，由升级树门禁控制：**

| 阶段 | 供给方式 | 玩家行为 |
| --- | --- | --- |
| **前期** | 箱子 + 管道/漏斗（`IItemHandler`） | 摆箱子、接管道、核心设输入面 |
| **前中期**（点出 AE 抽取节点后） | **ME 网络直接抽取** | 接网，核心自动从网络取物品，**管道可拆掉** |

**这是「系统级解锁」机制节点**，与 `规划.txt:671` 完全对齐：

> | 系统级解锁 | 开放一个新系统 | **解锁 AE 吞吐**、解锁多模块配置、解锁新输出接口 |

也符合 `:687`「系统级解锁后，玩家立即能做一件**以前做不到的事**」——从「必须有管道供料」变成「接网即可」。

#### 新增升级节点：`ae_extract`

```java
public static final String AE_EXTRACT = "ae_extract";

// 升级树新增（maxLevel = 1，一次性解锁）
new Upgrade(AE_EXTRACT, 1, /* 成本待定，占位 */)
```

| 属性 | 值 |
| --- | --- |
| id | `ae_extract` |
| 名称 | 「虚空汲取」/ Void Siphoning（**待定**） |
| maxLevel | **1**（一次性解锁，非数值升级） |
| 层级 | **系统级解锁**（`规划.txt:671`） |
| 前置 | 待定（建议：`contact` 达到某等级 / 或另一个机制节点） |
| 效果 | 解锁「核心主动从 ME 网络 `extract` 物品」的能力 |
| 未解锁时 | ME 网络**不**被抽取（即使接了网，物品也不会来自网络） |

**关键**：解锁前即使核心接了网，也只能通过管道获得物品；解锁后网络才成为供给源。

#### AE 抽取逻辑（解锁后）

```java
// 每 tick，若 ae_extract 已解锁 且 已接网
if (isAeExtractUnlocked() && grid != null) {
    MEStorage storage = grid.getStorageService().getInventory();
    int want = (int) throughputPerTick;          // 初始 1
    
    // 从网络抽取，按优先级遍历可用物品
    // 注意：MEStorage.extract 忽略堆叠上限，必须自己按 want 夹取
    long extracted = storage.extract(AEItemKey.of(someItem), want, MODULATE, source);
    
    // 注意：ME 抽取不受输入槽容量限制（网络不是容器，无法被"推"）
    // 抽出来的物品直接进入吞噬流程，不经过输入槽
}
```

**与管道路径的关系**：

| | 管道（前期） | AE 网络（解锁后） |
| --- | --- | --- |
| 谁发起 | 管道推送 | **核心主动** |
| 入口 | `IItemHandler.insertItem` | 直接 `MEStorage.extract` |
| 受容量限制 | ✅ 是（`slotLimit`） | ❌ 否（网络无法被推） |
| 需要面配置 | ✅ 输入面 | ❌ 不需要（走网格） |
| 玩家拆管道 | 拆了就没料 | 拆了仍能供料 ✅ |

**两条路径可以同时存在**：如果玩家既接了管道又解锁了 AE，两者都会供料，但**总吞噬量仍受 `throughputPerTick` 限制**（超出的不会被吞，符合「灌不爆」）。

#### 结算口径统一（关键）

无论物品来自管道还是 AE，都必须在同一处结算：

```
consumedThisTick = min(throughputPerTick, 管道推入量 + AE抽取量)
// 联系度/发电全部基于 consumedThisTick
```

这满足 `规划.txt:296`「**手动/容器/AE 三种供给方式下，同吞吐同联系输出一致**」。

---

## 2.4 输入资源类型也是解锁项（多层解锁模型）

### 用户裁决（2026-11-27）

> 用户原话：「什么都抽，玩家肯定会搭建 ae 子网进行供给的。前期只能输入物品，流体、化学品、mek 的核废料这些，在天赋树点出对应节点才能输入，**不支持输入电力，避免产生永动机**。」

### 四层输入解锁

| 层 | 解锁内容 | 前期可用 | 需要节点 |
| --- | --- | --- | --- |
| **第 1 层** | **物品**（`IItemHandler`） | ✅ 可用 | 不需要 |
| **第 2 层** | **流体**（`IFluidHandler`） | ❌ | ✅ 需要 `fluid_input` 节点 |
| **第 3 层** | **普通化学品**（Mekanism `IChemicalHandler`） | ❌ | ✅ 需要 `chemical_input` 节点 |
| **第 4 层** | **辐射化学品 / 核废料** | ❌ | ✅ 需要 `nuclear_input` 节点（**且** `chemical_input`） |

#### 第 4 层的用户裁决与实现口径

> 用户原话（2026-11-27）：「**核废料前期无法处理，依旧是点了相应升级可以处理**」。

裁决要点：
- 核废料**不是永久禁止**，而是**进度门禁**。前期处理不了，点了节点就能处理。
- 这与 TrashCans 那种「辐射品默认拒收 + 配置项开关」的做法**不同**：后者没有进度系统，只能靠配置兜底；void-core 有升级树，门禁应在进度上。
- **不采用**配置开关（`allowVoidingNuclearWaste` 式的 `boolean`），否则 `nuclear_input` 节点失去意义。

**两级闸门的分工（实现上必须分清）**：

| 闸门 | 位置 | 未解锁时的效果 |
| --- | --- | --- |
| `chemical_input` | **能力注册**（`MekanismCapabilityRegistrar`） | 化学品 capability **根本不注册**，管道查不到，从源头进不来 |
| `nuclear_input` | **栈内容校验**（`MekanismChemicalHandler#isValid`） | capability 已注册，普通化学品能进，**辐射品被拒** |

**为什么第 4 层不能也用「不注册能力」表达**：`chemical_input` 一旦点开，普通化学品就必须能进；辐射品是**同一个 capability 内的更严一档**，只能在 `isValid` 里按栈内容拦。

**辐射判断的正确 API**（源码实证，`ChemicalStack.java:514-516`）：
```java
public boolean isRadioactive() {
    return getChemical().isRadioactive();
}
```
**禁止**使用 `ChemicalAttributes.Radiation` —— 它在 Mekanism 10.7.11 起已 `@Deprecated(forRemoval = true)`（`ChemicalAttributes.java:26-28`），本项目本地版本是 10.7.19.85。

**过滤必须放在 `isValid` 而不是 `insertChemical`**：`isValid` 是能力契约中给自动化预检的那一半（Mekanism 管道插入前会先调），放在那里管道不会白跑一趟；`insertChemical` 只负责收。这是 Item / Fluid / Chemical 三个能力族的通用语义。

**绝对不支持：电力（FE/AE）作为输入**——原因（用户原话）：「避免产生永动机」。

这条硬性禁止很重要：如果核心能吃电又发电，就形成 `输出 > 输入` 的闭环永动机。**必须在代码层面拒绝任何能量类输入接口的注册**。

### 关于「AE 子网供给」

用户指出：「什么都抽，玩家肯定会搭建 ae 子网进行供给的」。

**含义**：解锁 `ae_extract` 后，核心从 ME 网络抽物品时不区分来源——玩家的主网、子网、专用供给网都可以。玩家会自建「子网」来隔离供料，这是 AE2 的常规玩法，**核心不需要为此做特殊处理**。

**这回答了我上一轮的疑问**（「从网络取什么物品」）：**什么都抽**，玩家用子网自己组织供给。不需要白名单、不需要优先级规则。

### 技术前提核实：化学品 capability 由 Mekanism 提供（软依赖，非新增负担）

**核实结果**（源码实证）：

| 资源类型 | capability | 来源 |
| --- | --- | --- |
| 物品 | `Capabilities.ItemHandler.BLOCK` | **NeoForge 内置** |
| 流体 | `Capabilities.FluidHandler.BLOCK` | **NeoForge 内置** |
| **化学品** | `mekanism.common.capabilities.Capabilities.CHEMICAL` | **Mekanism 提供**（`Mekanism.rl("chemical_handler")`） |

证据：`参考模组/Mekanism/src/main/java/mekanism/common/capabilities/Capabilities.java:59`

```java
public static final MultiTypeCapability<IChemicalHandler> CHEMICAL =
        new MultiTypeCapability<>(Mekanism.rl("chemical_handler"), IChemicalHandler.class);
```

### 用户裁决：软依赖，运行时探测

> 用户原话：「没有 mek 哪还有化学品产出？这是为整合包设计的模组，其他模组肯定会有」

**这个判断是对的**——化学品只可能来自 Mekanism 或含 Mekanism 的整合包。没有 Mekanism 的环境里，化学品这个概念本身不存在，所以「支持化学品输入」不是给用户增加依赖负担，而是**在本来就有的语境下自然生效**。

**裁决：Mekanism 为软依赖**：

| 场景 | 行为 |
| --- | --- |
| 没装 Mekanism | 化学品输入节点**不出现**（或置灰），其余功能完全正常 |
| 装了 Mekanism | 化学品/核废料输入节点可用 |

**技术实现要求**：

```toml
# neoforge.mods.toml
[[dependencies.${mod_id}]]
modId = "mekanism"
type = "optional"        # 软依赖
ordering = "AFTER"
side = "BOTH"
```

```java
// 运行时探测，绝不直接 import Mekanism 类到主代码
boolean hasMekanism = ModList.get().isLoaded("mekanism");
```

**类隔离要求**（因为 `compileOnly` 的 Mekanism 类在运行期可能不存在）：

- `build.gradle` 加 `compileOnly 'mekanism:Mekanism:1.21.1-10.7.19.85:api'`（或完整 artifact）
- 所有 `import mekanism.*` 的类必须放在 `compat/mekanism/` 包内
- 主代码**零** `import mekanism.*`
- 化学品 capability 的注册必须包在 `if (ModList.get().isLoaded("mekanism"))` 里，且该分支首次执行时才加载 Mekanism 类

**注意**：这与 AD-1（AE2 硬依赖）的隔离要求不同——AE2 不需要隔离（因为必须装），Mekanism 需要隔离（因为可能不装）。

### ⛔ 硬性禁止：不支持能量输入

**用户裁决**：

> 「不支持输入电力，避免产生永动机。」

**技术落实**（用户选择「完全不提供能量输入接口」）：

| 检查项 | 要求 |
| --- | --- |
| `Capabilities.EnergyStorage.BLOCK` 的 `receiveEnergy` | **返回 0**，`canReceive()` 返回 `false` |
| 不注册任何 AE 能量接收能力 | 核心只有 `IN_WORLD_GRID_NODE_HOST`（网格节点），**不**实现 `IAEPowerStorage` 接收侧 |
| 不注册 `IEnergyStorage` 作为输入 | 只暴露**输出**（`extractEnergy` 有值，`receiveEnergy` 恒 0） |

**为什么这是硬红线**：核心同时发电和吃电 = `输出 > 输入` 的永动机闭环。**技术上不给输入途径**比「代码里判断一下拒绝」可靠得多——后者容易被后续改动破坏。

---

## 2.5 核心 = 一个容量等于吞吐上限的箱子（管道路径的最终模型）

**用户裁决**（2026-11-27）：

> 1. 「核心表现是抽取，但玩家在使用管道、漏斗时，核心对准的是输入面，也就是东西从箱子输入到核心。抽取行为由管道、漏斗这些完成，核心的抽取只是一种表现」
> 2. 「把核心当成只有对应容量的箱子，多了的进不来，管道也就不会抽那么多」
> 3. 「吞吐初始是 1 不就好了吗？1s 20 tick，1 秒消耗 20 个物品」

**最终模型：核心不主动抽取，而是暴露 `IItemHandler` 接收推送；容量 = 吞吐上限。**

```
箱子 ──(管道/漏斗主动抽)──> 核心的输入面 ──(核心按吞吐吞噬)──> 虚空
         ↑ 管道自己干活              ↑ 核心只是接口            ↑ 瞬时，无剩余
```

#### 关键机制

| 环节 | 谁负责 | 说明 |
| --- | --- | --- |
| 从箱子取物品 | **管道/漏斗** | 标准 `IItemHandler` 行为，核心不参与 |
| 推入核心 | **管道/漏斗** 调核心的 `insertItem` | 核心暴露 `IItemHandler` capability |
| 容量限制 | **核心** | `getSlotLimit()` = 当前吞吐上限；满了 `insertItem` 返回剩余量，管道自然停止抽取 |
| 吞噬物品 | **核心** | 每 tick 从输入槽取走 `min(吞吐, 槽内数量)`，物品**立即消失**（进虚空） |

**「抽取只是一种表现」**：核心内部**没有任何存储**——推进来的物品在同一 tick 就被吞掉。玩家看到的「东西被抽走了」实际是管道在推 + 核心在吞，不是核心去偷邻居的东西。

#### 容量计算（无小数，整数模型）

**吞吐单位改为「个/tick」，初始值 = 1**（即每秒 20 个）。

```
slotLimit = max(1, throughputPerTick)        // 整数，初始 1
```

| 吞吐等级 | `bandwidth` 值 | 容量 | 每秒吞噬 |
| --- | --- | --- | --- |
| 初始 | **1.0 个/tick** | 1 个 | 20 个/秒 |
| +1 级 | 2.0 个/tick | 2 个 | 40 个/秒 |
| +2 级 | 3.0 个/tick | 3 个 | 60 个/秒 |

**为什么这样最优**：
- **无小数累积**——不需要 `extractAccumulator` 之类的取整 hack
- **管道行为天然一致**——管道每 tick 推满容量，核心每 tick 吞空容量，两边速率自动匹配
- **「灌不爆」自动成立**——容量只有 1，物理上塞不进更多
- **初期手感可接受**——用户明确认为「1 秒 20 个」初期没问题

#### 消化逻辑（每 tick）

```java
// 无小数、无缓冲、无 pendingUnits
int inSlot = inputSlot.getStackInSlot(0).getCount();
int consumed = Math.min(inSlot, (int) throughputPerTick);
if (consumed > 0) {
    inputSlot.extractItem(0, consumed, false);   // 立即消失（进虚空）
    // 结算：这份 consumed 就是本 tick 的实际吞噬量
    // 联系度/发电全部基于它计算
}
```

**注意**：`consumed` 直接进 `CoreMath`，**没有 `pendingUnits` 这个中间态**。AD-3 的「删除缓冲」在此彻底落地。

#### 管道满了会怎样（行为验证）

1. 核心容量 1，槽空 → 管道推入 1 个 → 槽满
2. 同 tick 核心吞掉这 1 个 → 槽空
3. 下 tick 管道又推入 1 个 → 循环

**净效果**：每秒 20 个，箱子每秒减少 20 个。管道不会「一次抽 64 个堆在核心门口」，因为 `insertItem` 每次只能塞进 1 个（容量限制），管道的行为是「推不动就不再抽」。

#### 与 AE 网络的对照

| 供给源 | 机制 | 是否受容量限制 |
| --- | --- | --- |
| 管道/漏斗 + 箱子 | 推入 `IItemHandler` | ✅ 受容量限制 |
| ME 网络 | 核心主动 `extract`（网络不是容器，无法被"推"） | ❌ 按吞吐上限直接取，无需容量 |

**注意**：AE 网络没法「推」——它是核心作为网格节点主动 `extract`。所以两条路径实现不同，但**结算口径一致**（都按 `consumed` 真实吞噬量算），满足 `规划.txt:296`「三种供给方式下同吞吐同联系输出一致」。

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

`roundTripClamp` 的实现见 `docs/research/FE_OUTPUT_DESIGN.md` §5.1 与 Mekanism `convertToAndBack` 范式。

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
| `logic/UpgradeTree.java` | **新增 `ae_extract` 节点**（系统级解锁，maxLevel=1） | 小 |
| `blockentity/PowerCoreBlockEntity.java` | 加 `sideModes[]`、`cycleSideMode`、**暴露 `IItemHandler`（输入面）**、AE 抽取（解锁后）、FE 缓冲、`extractEnergy` | **大** |
| `logic/CoreMath.java` | 删 `pendingUnits` 相关，`consumed` 改由「管道推入 + AE 抽取」共同决定 | **大** |
| `registry/ModCapabilities.java` | 注册 `Capabilities.EnergyStorage.BLOCK`（FE 输出面）+ `Capabilities.ItemHandler.BLOCK`（物质输入面） | 中 |
| `menu/PowerCoreMenu.java` | `clickMenuButton` 处理面按钮；`DATA_COUNT` 扩展 | 中 |
| `client/PowerCoreScreen.java` | 画 6 个面按钮 + 模式色；显示 `ae_extract` 是否解锁 | 中 |
| `VoidCoreConfig.java` | **`bandwidthBase` 0.05 → 1.0；`bandwidthPerLevel` 0.05 → 1.0**（见下方注） | 小 |
| `lang/*.json` | 面模式文案 | 小 |

### ⚠️ 配置默认值必须同步修改

用户裁决「吞吐初始是 1」（个/tick）。当前 `VoidCoreConfig.java` 的实际值是：

| 键 | 现值 | 应改为 | 含义 |
| --- | --- | --- | --- |
| `feeding.bandwidthBase` | `0.05` | **`1.0`** | 初始每 tick 吞 1 个 = 每秒 20 个 |
| `feeding.bandwidthPerLevel` | `0.05` | **`1.0`** | 每级 +1 个/tick = +20 个/秒 |

**其他相关数值也需要重新审视**（因为吞吐量级从 `0.05` 提到 `1.0`，是 20 倍变化）：

| 键 | 现值 | 影响 | 建议 |
| --- | --- | --- | --- |
| `feeding.contactGainPerUnit` | `0.0025` | 满速下每单位涨 0.25%。现在每秒吞 20 个 → 每秒涨 5% → **20 秒到 100%** | 太快。建议降到 `0.000125` 左右（恢复约 400 秒满） |
| `feeding.pendingBufferUnits` | `256` | **该键废弃**（pendingUnits 已删除） | 删除或改名为 `inputSlotCapacity` |
| `generation.maxAePerTick` | `256` | 联系度上限未变，输出不变 | 保持 |

**注**：数值调优不是本阶段任务（M1.5 明确不做平衡）。上述建议仅记录，实际数值待专门调参阶段决定。但 `bandwidthBase` 从 0.05 改 1.0 是**机制性改动**（整数模型的前提），必须随本次实装一起改。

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
