# ARCH_DECISIONS.md — 架构决策清单

> M1.5-001 · ROOT 汇总 · 2026-11-27（2026-11-27 晚更新：AD-1/AD-2/AD-4 已由项目负责人裁决）
> **性质：只列选项与影响，不替负责人裁决。**
> 来源：`CONFLICTS.md`（产品分析 Agent）、`ARCH_RESEARCH.md`（架构 Agent）、`VERIFICATION.md`、`PROJECT_AUDIT.md` + ROOT 独立核实的原文证据。

---

## 0. 裁决状态总览

| # | 决策项 | 状态 | 结论 |
| --- | --- | --- | --- |
| **AD-0** | 冷启动悖论 | ✅ **已确认，待修（1 行）** | 官方源码已核实，bug 成立 |
| **AD-1** | AE2 依赖级别 | ✅ **已裁决** | **AE2 必须安装**（保持 `required`） |
| **AD-2** | 无 ME 网络时电力去哪 | ✅ **已裁决** | **核心可独立工作，输出到其他储能** |
| **AD-2b** | 输出方式 | ✅ **已裁决** | **暴露接口**（实现 `IEnergyStorage` capability 等别人抽），**不主动推送**。详见 `FE_OUTPUT_DESIGN.md` |
| **AD-3** | `pendingUnits` 缓冲 | ✅ **已裁决** | **删除缓冲**（「缓存是外包的」）：核心每 tick 从配置的输入面主动抽取，箱/网络库存实时减少。灌不爆成立 |
| **AD-4** | FE 兼容卡形态 | ✅ **已裁决（含自我修正）** | **输出类型解锁卡**（非加速卡）：不插卡→AE 输出；插卡→切换为 FE 输出，不再走 AE。不增产能、不依赖 Mekanism |
| **Q-a** | FE 池形态 | ✅ **已裁决** | **内部缓冲**（复用 `economy.feBufferCapacity`） |
| **Q-b** | `fePerAe` 默认 | ✅ **已裁决** | **2.0**（保持现状） |
| **Q-c** | 未插卡且未接网 | ✅ **已裁决** | **不输出**（负责人：「既然元件只存在于网络，那没网络就不输出」） |
| AD-5 | 供给源范围 | ✅ **已裁决** | **分面配置**（输入面/输出面），见 `SIDE_CONFIG_DESIGN.md` |
| AD-6~10 | 次要项 | ❓ 待裁决 | 不阻塞 |

---

## AD-0 【必须修】冷启动悖论 ✅ 已用官方源码确认

**问题**：接上 ME 网络后，核心可能**永远不发电**。

**证据链（改用官方源码核实，版本 `neoforge/v19.2.20-2-g67d2a9b08` / 分支 `1.21.1`，与项目的 `19.2.20` 完全一致）**：

`参考模组/Applied-Energistics-2/src/main/java/appeng/me/service/EnergyService.java`：

```java
// L243-249
if (this.drainPerTick > 0.0001) {
    final double drained = this.extractAEPower(this.getIdlePowerUsage(), Actionable.MODULATE, PowerMultiplier.CONFIG);
    currentlyHasPower = drained >= this.drainPerTick - 0.001;
} else {
    currentlyHasPower = this.extractAEPower(0.1, Actionable.SIMULATE, PowerMultiplier.CONFIG) > 0;
}

// L262-263  必须连续 30 tick 有电才对外公布
if (this.hasPower && this.ticksSinceHasPowerChange > 30) {
    this.publicPowerState(true, this.grid);
}

// L423  isNetworkPowered() 只读缓存字段
public boolean isNetworkPowered() { return this.publicHasPower; }
```

而 `isActive()` = `isPowered() && hasGridBooted() && meetsChannelRequirements()`，`isPowered()` 最终读 `isNetworkPowered()`。

**我们的核心** `setIdlePowerUsage(0)` → `drainPerTick = 0` → 走 else 分支 → 需要能从网络抽出 0.1 AE。空网络抽不出 → `publicHasPower` 永远 false → `isActive()` 永远 false → 我们的 `injectPower` 门禁永远不通过。

**官方对照（`appeng/blockentity/misc/VibrationChamberBlockEntity.java` L247-261）**：

```java
var grid = node.getGrid();
var energy = grid.getEnergyService();
...
if (energy.injectPower(1, Actionable.SIMULATE) == 0) { ... }   // 只判能注入，不判 isActive
final double overFlow = energy.injectPower(newPower, Actionable.MODULATE);
```

**振动室全程没有 `isActive()` 门禁**，这就是它能给空网络点火的官方做法。

**修复（1 行）**：

```java
// PowerCoreBlockEntity.java:156
- if (!hasCompatCard() && getMainNode().isActive()) {
+ if (!hasCompatCard() && getMainNode().getGrid() != null) {
```

**附带**：`isOnline()`（GUI 状态显示）同样受 `isPowered()` 影响，需一并改为基于 `getGrid() != null`，否则玩家看到「离线」的假象。

---

## AD-1 【已裁决】AE2 依赖级别 ✅

### 项目负责人裁决（2026-11-27）

> **AE2 必须安装。**

**结论**：
- `neoforge.mods.toml` 保持 `type = "required"`，**当前正确，不改**。
- 产品分析 Agent 的「改为软依赖」方案**否决**。
- 架构 Agent 的解释（「无 ME 网络」指无网格，不是无 AE2）**被采纳为正确解读**。
- `规划.txt:243`「AE 是增强，不是门槛」的正确含义：**核心可以脱离 ME 网格独立工作**（这是 AD-2），不是「可以不装 AE2」。

**据此作废的工作**：
- 类加载隔离（`compat/ae2/` 包 + `GridBridge` 抽象）**不需要做**
- `ModList.get().isLoaded("ae2")` 判空体系**不需要做**
- 构建期 `import appeng.*` 校验**不需要做**
- 现有 `PowerCoreBlockEntity extends AENetworkedBlockEntity` / `PowerCoreBlock extends AEBaseEntityBlock` **保持继承，不改组合**

**保留的低风险优化**：给 `ae2` 依赖加 `ordering = "AFTER"`，确保 AE2 先初始化。

---

## AD-2 【已裁决】无 ME 网络时的输出 ✅

### 项目负责人裁决（2026-11-27）

> **没有 ME 网络时，核心还能独立工作，可以输出到其他储能的地方。**

### AD-2b 补充裁决（2026-11-27）

> **暴露接口**（用户原话），即**实现 `IEnergyStorage` capability 让别人来抽**，不主动推送。

**结论**：
- 核心**不依赖** `isActive()` 才能发电（与 AD-0 修复方向一致）。
- 未接 ME 网格时：**通过暴露 FE capability 输出到其他储能**（FE 电池、其他模组的 `IEnergyStorage` 方块）。
- FE 不是「可选的第二模式」，而是**基础输出能力之一**。

**Flux Networks 官方源码实证**（`参考模组/Flux-Networks`，分支 `1.21` @ `ea8b6e0`）：
- Flux 用的是**主动推送**模型：`ForgeEnergyConnector.java:48-58` 读取**邻居**的 capability 并调其 `receiveEnergy`。
- 本项目裁决为**暴露接口**（对方来抽），比推送简单：无需维护 6 面 `SideTransfer` 缓存、无邻居断连问题。
- 完整对比与实现方案见 **`FE_OUTPUT_DESIGN.md`**。

**注意与 AD-4 的互斥关系**：

| 插 FE 卡 | 接 ME 网格 | 行为 |
| --- | --- | --- |
| 否 | 是 | AE 输出（原有行为） |
| 否 | 否 | 无出口（丢弃或内部缓冲，待 Q-c 确认） |
| **是** | 是 | **FE 输出**（AE 停止，AD-4 切换语义） |
| **是** | 否 | **FE 输出** ✅ 这就是 AD-2 要的"独立工作" |

---

## AD-4（旧章节，已被上方修正版取代）

> ⚠️ **本节记录的是负责人自我修正前的旧理解**（「FE 卡类似 AE 加速卡」）。负责人在 2026-11-27 明确更正为「**输出类型解锁卡**」。**以此前上方 AD-4 为准**，本节仅作历史留存。

~~FE 兼容卡 = 类似 AE 加速卡，可插入机器~~

旧推理（已废弃）：
- ~~FE 卡不是「装了切换模式的开关」，而是可插拔的升级卡~~
- ~~语义对齐 AE2 的 `Upgrades` 系统~~
- ~~若 FE 卡是插进核心的升级卡 → 用 `IUpgradeableObject` + `UpgradeInventories.forMachine`~~
- ~~当前 `if (!hasCompatCard() && ...)` 把卡当作「停止 AE 输出」的开关，这个语义与"加速卡"矛盾~~

旧推测选项（已废弃）：
- ~~① 提升 FE 输出倍率~~
- ~~② 解锁/增强 FE 输出能力~~ ← 实际裁决的正是这个方向的**最简形式**
- ~~③ 提升 AE→FE 转换效率~~

**保留的有用信息**（仍然有效）：AE2 `Upgrades` 系统的注册/宿主/工厂方法签名见 `04-AppliedEnergistics2-官方源码-AE2附属开发参考.md` §5。但由于本卡是「输出类型解锁」而非 AE 升级体系的一部分，**不必强行套 `IUpgradeableObject`**——一个普通卡槽 + `hasCompatCard()` 判定即可。

---

## AD-3 【已裁决】删除 `pendingUnits` 缓冲 ✅

### 项目负责人裁决（2026-11-27）

> 用户原话：「在前期没有 ae 储物时，使用管道、漏斗等输入接口输入物质，在箱子中的物品会被抽取减少。有了 ae 存物品之后，可以从 ae 网络中抽物品，这个抽取是实时的，也就是说**缓存是外包的**。」

**结论：核心不再自己存储物质，删除 `pendingUnits` 缓冲层。**

### 补充裁决（同日，三轮澄清后的最终模型）

> 用户原话 ①：「核心表现是抽取，但玩家在使用管道、漏斗时，核心对准的是输入面，也就是东西从箱子输入到核心。**抽取行为由管道、漏斗这些完成，核心的抽取只是一种表现**」
> 用户原话 ②：「**把核心当成只有对应容量的箱子，多了的进不来**，管道也就不会抽那么多」
> 用户原话 ③：「**吞吐初始是 1** 不就好了吗？1s 20 tick，1 秒消耗 20 个物品，初期也不是接受不了」

**最终模型——核心是一个容量等于吞吐上限的箱子：**

| 环节 | 谁负责 |
| --- | --- |
| 从箱子取物品 | **管道/漏斗**（标准 `IItemHandler` 行为） |
| 推入核心 | **管道/漏斗** 调核心的 `insertItem` |
| 容量限制 | **核心**：`slotLimit = throughputPerTick`（初始 1）；满了 `insertItem` 返回剩余量，管道自然停止 |
| 吞噬 | **核心**：每 tick 吞 `min(吞吐, 槽内)`，物品立即消失 |

**「抽取只是一种表现」**：核心内部**零存储**，推进来的物品同 tick 就被吞掉。

**吞吐改为整数个/tick，初始 1（= 每秒 20 个）**，因此：
- 无小数累积、无取整陷阱
- 容量 = `ceil(吞吐)`，升级吞吐后容量自然放大
- 「灌不爆」物理成立（容量只有 1，塞不进更多）

**两条供给路径（由升级解锁门禁控制）**：

| 阶段 | 供给源 | 机制 | 谁发起 | 受容量限制 |
| --- | --- | --- | --- | --- |
| **前期** | 箱子+管道/漏斗 | `IItemHandler.insertItem` | **管道推送** | ✅ |
| **前中期**（解锁 `ae_extract` 节点后） | ME 网络 | `MEStorage.extract` | 核心主动 | ❌ 直接按吞吐取 |
| 全程 | 玩家右键 | `useItemOn` → `feed` | 玩家 | ✅ |

### AE 抽取是「系统级解锁」机制节点（用户裁决）

> 用户原话：「两个都要啊，前期通过管道输入，前中期在升级树中点出升级后，解锁了从 ae 中直接抽取物品的能力，从而替代用管道」

**新增升级节点 `ae_extract`**（`maxLevel = 1`，一次性解锁，非数值升级）：

| 属性 | 值 |
| --- | --- |
| 层级 | **系统级解锁**（对齐 `规划.txt:671`「解锁 AE 吞吐」示例） |
| 效果 | 解锁核心主动从 ME 网络 `extract` 物品的能力 |
| 未解锁时 | ME 网络**不**被抽取（即使接了网） |
| 解锁后 | 管道可拆掉，接网即可供料 |

**这符合 `规划.txt:687`**：「系统级解锁后，玩家立即能做一件**以前做不到的事**」——从「必须有管道」变成「接网即可」。

**结算口径统一**（满足 `规划.txt:296`）：
```
consumedThisTick = min(throughput, 管道推入量 + AE抽取量)
联系度/发电全部基于 consumedThisTick
```

详见 `SIDE_CONFIG_DESIGN.md` §2.2。

---

**配置必须同步**：`bandwidthBase` `0.05 → 1.0`、`bandwidthPerLevel` `0.05 → 1.0`；`pendingBufferUnits` 废弃。

---

## AD-5 【已裁决】供给源与输出面的配置方式 ✅

### 项目负责人裁决（2026-11-27）

> 用户原话：「可配置哪个面输入、哪个面输出电量，闪电科技和 mek 里应该有现成的机器配置代码可以参考」

**结论：采用分面 I/O 配置**——每个面可独立设为「输入物质」/「输出 FE」/「禁用」。

**参考实现**（均已读官方源码）：
- Mekanism `RelativeSide`（相对朝向六面枚举）
- AE2 `appeng.api.orientation.RelativeSide` + `BlockOrientation.getSide(...)`
- ae2lt `MachineOutputConfigMenu`（AE2 附属的面配置接口）

**本项目的选择**：用**绝对 `Direction`**，不用相对朝向。理由：我们的核心无朝向（`OrientationStrategies.none()`，见 `PowerCoreBlock.java:31`），相对面退化为绝对面，多一层抽象无收益。

**完整设计见 `SIDE_CONFIG_DESIGN.md`**（数据结构、抽取逻辑、capability 按面暴露、GUI 交互、改动清单）。

**关键区分**：
- **输入面**只对非 AE 容器有意义（箱子/漏斗/管道）
- **AE 抽取走网格**，不通过物理面——接网即可
- **FE 输出面**决定哪几个面暴露 `IEnergyStorage`

---

## AD-3（旧待裁决章节，已被上方裁决取代）

> ⚠️ 本节是裁决前的旧分析，**结论已被 2026-11-27 裁决取代**（选 A：彻底删除缓冲）。保留仅为记录问题是如何被发现的。

旧问题记录：`feed()` 把物品记入 `pendingUnits`（上限 256），`CoreMath.tick()` 里 `consumed = min(pending, bandwidth)`。灌满 256 后可**挂机**消化 `256 ÷ 0.05 = 5120 tick ≈ 4.3 分钟`，期间**照常涨联系度**。

旧分析认为这违反三条红线（`:268` 超额输入无收益、`:293` 联系增长不超实际吞噬、`:300` 灌不爆），并提供三个选项：

| 旧选项 | 描述 | 最终裁决 |
| --- | --- | --- |
| **A. 彻底删除缓冲** | 核心每 tick 主动取 `min(吞吐上限, 可用供给)`，取到即结算 | ✅ **采纳**（负责人：「缓存是外包的」） |
| B. 保留缓冲但"超额不涨联系" | 缓冲只存不结算 | ❌ 否决 |
| C. 保留现状 | — | ❌ 明确违背产品红线 |

旧分析还指出：「A 必须与供给适配器一起做」——**这个判断是对的**，`SIDE_CONFIG_DESIGN.md` §2 已落实输入面抽取。

---

## AD-4 【已裁决 · 修正】FE 兼容卡 = 输出类型解锁卡 ✅

### 项目负责人裁决（2026-11-27，含一次自我修正）

> **FE 卡不是加速卡，而是「输出类型解锁卡」**（负责人原话：'之前我把它理解成类似 AE 加速卡，是我理解错了'）。

| 状态 | 行为 |
| --- | --- |
| **不插 FE 卡** | 按原设计向 AE 网络输出 **AE 能量** |
| **插入 FE 卡** | **解锁 FE 输出能力**，核心可通过 NeoForge `IEnergyStorage` 与其他模组的 FE 储能交互 |
| **插卡副作用** | **不增加产能、不提高吞吐、不改变成长速度** |
| **依赖** | **不依赖 Mekanism**。FE 是 NeoForge 内置 API（`net.neoforged.neoforge.energy.IEnergyStorage` + `Capabilities.EnergyStorage`），与任何模组无关 |

**AD-4b 裁决：选项 ②——FE 卡解锁 FE 输出能力，无卡不输出 FE。**

### 输出切换语义（负责人确认）

> 插入 FE 卡后**切换输出**——改为 FE 输出，**不再向 AE 网络输出**。

即：**AE 输出与 FE 输出是互斥的**，由「是否插卡」决定当前出口。不是双出口并行。

### 对现有代码的影响

当前实现 `if (!hasCompatCard() && getMainNode().isActive())` 的**方向是对的**（插卡 → 停 AE 输出），符合「切换」语义。但它缺另一半：**插卡后没有任何 FE 产出**。所以问题是「只有一半」，不是「语义反了」。

> 修正：我此前在 VERIFICATION.md 中判定的「违反加速卡语义」**不成立**——既然卡是「输出类型解锁卡」而非加速卡，「插卡停止 AE 输出」是正确的设计。真正缺的是 FE 输出侧实装。

---

## AD-4c 【关键·必须遵守】AE ↔ FE 能量核算（防止造电/丢电）

### 用户明确指出的实现细节

> AE 和 FE 是两种不同的能量体系。核心不能因为同时支持两种输出，就凭空产生两份能量。

**统一能量核算机制**（负责人要求）：

1. 核心计算**实际产生的能量**（唯一能量源）。
2. AE 输出和 FE 输出**都从同一个受控能量池扣除**。
3. FE 与 AE 的**转换比例由配置决定**。
4. FE 的**模拟提取与实际提取必须正确处理小数、部分提取和取整**，防止造电或丢电。

### 权威参考：Mekanism 的往返取整机制

来源：`参考资料与实现要点/05-Mekanism-FE接入机制.md`（MC 1.21.1 / Mekanism 10.7.19 官方源码）。

**核心原则（原文档 L205 原话）**：

> **永远向下取整到调用方能实际收到的最小单位，宁可少给，绝不白送。**

**问题场景**（L186-190）：设换算率 2.5（1 FE = 2.5 J），调用方请求插入 1 FE：

1. `toInsert = 1 × 2.5 = 2.5` → 截断为 **2 J**
2. 容器只剩 1 J 空间，`SIMULATE` 告知只能插 1 J
3. 若不处理，返回 `1 / 2.5 = 0.4 → 0 FE`。但容器实际多了 1 J → **凭空造电**
4. 正确做法：`convertToAndBack(1)` → `1 J → 0.4 FE → 0 FE → 0 J` → **返回 0，放弃这次操作**

**Mekanism 的往返取整实现**（L194-203）：

```java
private long convertToAndBack(long joules) {
    int fe = converter.convertToAsInt(joules);       // J → FE（截断）
    long result = converter.convertFrom(fe);         // FE → J
    if (converter.getConversion() >= 1 && result % converter.getConversion() > 0) {
        return converter.convertFrom(fe - 1);        // 有余数就再降一档
    }
    return result;
}
```

**提取方向的镜像**（L211-221）：

```java
long simulatedExtracted = handler.extractEnergy(toExtract, Action.SIMULATE);
toExtract = convertToAndBack(simulatedExtracted);    // ← 关键：往返夹取
if (toExtract == 0L) return 0;
long extracted = handler.extractEnergy(toExtract, action);
return converter.convertToAsInt(extracted);
```

官方注释点明后果：不做这步，**「会减少 1.5 FE 但调用方只收到 1 FE」** → 0.5 FE 被凭空销毁。

### 对 void-core 的落地要求

| 要求 | 说明 |
| --- | --- |
| 单一能量源 | 核心每 tick 算出 `aePerTick`（唯一产能量），AE/FE 出口都从它扣除 |
| 互斥出口 | 插卡 → 走 FE；未插卡 → 走 AE。**不并行**，因此不存在「双份能量」 |
| 换算可配 | 复用现有 `economy.fePerAe`（默认 2.0） |
| **往返取整必做** | FE 的 `extractEnergy(n, simulate)` 必须先 SIMULATE，再经 `convertToAndBack` 夹取，最后 MODULATE |
| 亚单位处理 | 当 `fePerAe` 非整数比时（如 2.5），必须按 Mekanism 方式处理余数，否则造电/丢电 |
| 不引入 Mekanism | 只借用**机制**，FE 侧用 NeoForge 原生 `IEnergyStorage` |

### Mekanism 的 24 个验收用例可复用

原文档 L500-526 给出完整规格表（换算率 2.5、Joules 容量 1000 → FE 容量 400），覆盖：亚单位、部分插入、向下取整、溢出、1:1 快路径、反向换算率。**建议直接作为 void-core FE 输出的单测蓝本。**

关键边界样例：

| 场景 | 调用 | 期望 |
| --- | --- | --- |
| 空容器抽 | `extractEnergy(1000)` | **0 FE**（2.5:1 下不足 1 FE） |
| 空容器推 3 | `receiveEnergy(3)` | **2 FE**（3 FE=7.5J→7J，7J/2.5=2 FE） |
| 2 J 容器推 | `receiveEnergy(1000)` | **0 FE**（装不下 1 FE=2.5J） |

---

## AD-4（旧章节，已被上方裁决取代）

## AD-5 供给源的实现范围

按 `ARCH_RESEARCH.md` §2 与 `规划.txt:349`「供给源 | 缓存 / 容器 / AE 开关与范围」：

| 供给源 | 优先级 | 说明 |
| --- | --- | --- |
| 相邻容器（`IItemHandler`） | 高 | 最通用 |
| AE 网络（`MEStorage.extract`） | 高 | 核心卖点 |
| 玩家背包 | 中 | 便捷 |
| 掉落物实体 | 低 | 仪式感，可选 |

**需确认**：是否首批就做全 4 种，还是先做容器 + AE（满足 `:296`「手动/容器/AE 三种供给方式下输出一致」的三分之二）。

---

## AD-6 其他次要决策

| # | 决策项 | 选项 | 说明 |
| --- | --- | --- | --- |
| AD-6 | `mod_id` 是否从 `voidcore` 改 | 改 / 不改 | 不可逆，越早越便宜。`规划.txt:148` 中文名「AE虚空科技」，英文建议「AE2 Void Tech」 |
| AD-7 | 吞吐参数是否可配置 | 是 / 否 | 关系 `规划.txt` 阶段3「作者不改代码就能 retune」；`ARCH_RESEARCH.md` 与 `CONFLICTS.md` 都提到 |
| ~~AD-8~~ | ~~构建期 import 校验~~ | **已作废** | AD-1 裁决 AE2 必须安装 → 无需类加载隔离 → 无需此校验 |
| AD-9 | `CoreMath` 是否补 JUnit | 是 / 否 | 纯函数、零 MC 依赖，单测成本极低（`VERIFICATION.md` 43 条用例中 6 条是公式） |
| AD-10 | 原理文本（`principleKey`）位置 | GUI 内 / tooltip / 暂不做 | 原构想明确要求，当前零调用 |

---

## 决策依赖图（2026-11-27 晚更新，已反映裁决）

```
✅ AD-1（AE2 必须安装）—— 已裁决；类加载隔离/软依赖工作全部作废
        ↓
✅ AD-2（无 ME 网格时输出到其他储能）—— 已裁决
        ↓
✅ AD-2b（暴露接口 = 实现 IEnergyStorage capability）—— 已裁决，设计见 FE_OUTPUT_DESIGN.md
        ↓
✅ AD-4（FE 卡 = 输出类型解锁卡）—— 已裁决（含自我修正）；必须配 AD-4c 能量核算
        ↓
🔧 AD-4c（AE↔FE 往返取整防造电）—— 机制已明确，待实装（Mekanism 范式）
        ↓
🔧 AD-0（冷启动悖论）—— 必须修，1 行，与 AD-2 方向一致，不冲突

✅ AD-3（删除 pendingUnits 缓冲）—— 已裁决：「缓存是外包的」
        ↓
✅ AD-5（分面配置 输入面/输出面）—— 已裁决，设计见 SIDE_CONFIG_DESIGN.md
        ↓
🔧 AD-0（冷启动悖论）—— 必须修，1 行，与 AD-2 方向一致，不冲突

❓ AD-6 / AD-7 / AD-9 / AD-10 —— 待确认，不阻塞
```

**全部核心裁决已完成**（AD-1/2/2b/3/4/4c/5 + Q-a/b/c）。**可以开始实装了。**
**唯一遗留的技术修复**：AD-0（1 行）。

---

## 可以立即做的事

| 事项 | 理由 | 风险 |
| --- | --- | --- |
| ✅ **已做**：Git 基线（`e9b78f7`） | 已完成 | 无 |
| ✅ **已做**：`.gitignore` | 已完成（`run/`、`build/` 已排除） | 无 |
| ✅ **已做**：AD-1/AD-2/AD-4 裁决入档 | 已完成 | 无 |
| **修 AD-0 冷启动**（1 行） | bug fix；官方源码已确认；不修则接网功能完全不可用 | 极低 |
| **实装 FE 输出** | AD-2b/AD-4/AD-4c 均已裁决，设计已定（`FE_OUTPUT_DESIGN.md`） | 中（新代码，不动核心公式） |
| 补 `CoreMath` JUnit | 纯函数，与所有决策无关 | 极低 |
| 跑 `VERIFICATION.md` 快速冒烟步 1–9 | 摸清现状，不改代码 | 无 |
