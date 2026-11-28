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
| AD-5 | 供给源与输出面配置 | ⛔ **已废弃**（2026-11-28） | 原「分面配置」被 AD-13 取代：面语义固定为「顶面进、五面出」 |
| **AD-6** | 输入资源类型 | ✅ **已裁决（已扩为四层）** | **四层解锁**：物品（前期）→ 流体 → 普通化学品 → 核废料。**硬禁电力输入**（防永动机） |
| **AD-7** | Mekanism 依赖 | ✅ **已裁决** | **软依赖**（`type="optional"` + 运行时探测）。「没有 mek 哪还有化学品产出？」 |
| AD-8~11 | 次要项 | ❓ 待确认 | 不阻塞（mod_id / 吞吐可配 / JUnit / 原理文本） |
| **AD-12** | 升级入口位置 | ✅ **已裁决** | **独立「虚空升级终端」**，可并入 AE2WTLib 无线通用终端。核心 GUI 不再有升级项 |
| **AD-13** | 面语义 | ✅ **已裁决（已实装）** | **固定**：顶面输入物质，其余五面输出 FE。删除全部面配置 |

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
## AD-5 【已废弃 2026-11-28】供给源与输出面的配置方式 ⛔

> 用户原话（当时）：「可配置哪个面输入、哪个面输出电量，闪电科技和 mek 里应该有现成的机器配置代码可以参考」
>
> **原结论**：每个面可独立设为「输入物质」/「输出 FE」/「禁用」。用**绝对 `Direction`**。
> 完整设计见 `SIDE_CONFIG_DESIGN.md`（**该文件亦已废弃**）。

### 废弃原因

> 用户原话（2026-11-28）：「算了，不用配置了，默认从顶部输入，四周输出电量，**原来的配置界面太突兀了**。」

可配置面在 GUI 里占了 6 个按钮 + 6 个同步槽 + 一个 NBT 键，玩家还得逐面点一轮才能用。
固定成「顶面进、五面出」后**一步都不用配**。由 **AD-13** 取代。

**代码已按 AD-13 改造完毕**（commit `d8d1c08`）：`SideMode` 枚举、`sideModes[6]`、`"sides"` NBT 键、
6 个 GUI 按钮、`DATA_SIDE_0` 同步槽、`cycleSideMode()` 全部删除。

---

## AD-6 【已裁决 · 2026-11-28 扩为四层】输入资源类型 + 硬禁电力 ⛔

> 用户原话：「什么都抽，玩家肯定会搭建 ae 子网进行供给的。前期只能输入物品，流体、化学品、mek 的核废料这些，在天赋树点出对应节点才能输入，**不支持输入电力，避免产生永动机**。」
> 核废料单独成层的补充裁决：「核废料前期无法处理，依旧是点了相应升级可以处理。」

### 四层输入解锁

| 层 | 资源 | 前期可用 | 需要的节点 |
| --- | --- | --- | --- |
| 1 | **物品**（`IItemHandler`） | ✅ | 不需要 |
| 2 | **流体**（`IFluidHandler`） | ❌ | `fluid_input` |
| 3 | **普通化学品**（Mekanism `IChemicalHandler`） | ❌ | `chemical_input` |
| 4 | **辐射化学品 / 核废料** | ❌ | `nuclear_input`（**且** `chemical_input`） |

> **为什么核废料单独一层**：第 3 层和第 4 层用的是**同一个 capability**，所以第 4 层
> 不能用「不注册能力」表达（那会连普通化学品一起挡掉），只能落在
> `IChemicalHandler#isValid` 里按栈内容拦。
> 辐射判定用 `ChemicalStack.isRadioactive()`，**不要**用已 `forRemoval` 的 `ChemicalAttributes.Radiation`。
> 过滤放 `isValid` 而不是 `insertChemical` —— 前者是给自动化预检的那一半，管道不会白跑。

### ⛔ 硬性禁止：电力输入

理由（用户原话）：「避免产生永动机」。核心同时发电又吃电 = 永动机闭环。

**技术落实（用户选择「完全不提供接口」）**：

| 检查项 | 要求 |
| --- | --- |
| `IEnergyStorage.receiveEnergy` | **恒返回 0**，`canReceive()` 返回 `false` |
| AE 能量接收侧 | **不实现** `IAEPowerStorage` 接收 |
| 能量输入 capability | **不注册**任何输入能力 |

技术上根本不给输入途径，比代码里判断拒绝更可靠。

### 关于「AE 子网供给」

用户指出玩家会自建 AE 子网供料。**这回答了「从网络取什么物品」的疑问**：什么都抽，玩家用子网自己组织供给，核心不需要白名单或优先级规则。

### 技术前提：化学品 capability 由 Mekanism 提供

核实（`参考模组/Mekanism/src/main/java/mekanism/common/capabilities/Capabilities.java:59`）：

```java
public static final MultiTypeCapability<IChemicalHandler> CHEMICAL =
        new MultiTypeCapability<>(Mekanism.rl("chemical_handler"), IChemicalHandler.class);
```

物品与流体用 NeoForge 内置 capability；化学品是 Mekanism 自定义的。详见 AD-7。

---

## AD-7 【已裁决】Mekanism = 软依赖

> 用户原话：「没有 mek 哪还有化学品产出？这是为整合包设计的模组，其他模组肯定会有」

**这个反驳是对的**。我原本把「支持化学品」当成「新增依赖负担」，但化学品只可能来自 Mekanism 或含 Mekanism 的整合包——没有 Mekanism 的环境里化学品概念本身不存在。所以在本来就有的语境下自然生效，不是给用户加负担。

**裁决**：`type = "optional"` + 运行时 `ModList.get().isLoaded("mekanism")` 探测。

| 场景 | 行为 |
| --- | --- |
| 没装 Mekanism | 化学品输入节点不出现，其余功能正常 |
| 装了 Mekanism | 化学品/核废料输入可用 |

**必须做类隔离**（因为可能不装）：

- `compileOnly` Mekanism（`mekanism:Mekanism:1.21.1-10.7.19.85`）
- 所有 `import mekanism.*` 放 `compat/mekanism/` 包
- 主代码**零** `import mekanism.*`
- 注册分支用 `if (ModList.get().isLoaded("mekanism"))` 包裹

**与 AD-1 的区别**：AE2 是硬依赖（必须装，不需要隔离）；Mekanism 是软依赖（可能不装，**必须隔离**）。

---

## AD-12 【已裁决 2026-11-28】升级入口 = 独立虚空升级终端

> 用户原话：「我希望升级树是像 ae 合成终端一样，只能在虚空升级终端里对虚空核心升级，
> 而不是在虚空核心处出现突兀的升级项。」
> 「虚空升级终端需要能合成相应的无线终端，并能并入无线通用终端。」

### 结论

1. **升级只能在「虚空升级终端」里做**。核心 GUI 不再出现任何升级项。
2. 终端是**独立物品**，可合成、可右键打开（**不依赖 AE2WTLib**）。
3. 装 AE2WTLib 时，终端可**并入无线通用终端（WUT）**：一次注册、两处生效
   （独立物品 + WUT 内可切换）。
4. AE2WTLib 是**软依赖**：没装就没有无线终端形态，终端本体照常可用。

### 实现要点（源码已核实）

`参考模组/AE2WirelessTerminalLibrary`，分支 `1.21.1` / commit `7fb91f1`：

| 要写 | 基类/入口 | 说明 |
|---|---|---|
| 物品 | `ItemWT`（抽象，只强制 `getMenuType`） | `ae2wtlib_api/terminal/ItemWT.java:48` |
| 菜单宿主 | `WTMenuHost` | 构造器 4 参：`(ItemWT, Player, ItemMenuHostLocator, BiConsumer)` |
| 菜单 | `AEBaseMenu` | 无自定义逻辑可复用 |
| 图标 | `new Icon(x, y, w, h)` | WUT 内切换按钮用 |
| 注册 | `AddTerminalEvent.register(...)` | **必须在模组构造期**，晚于此会抛异常 |

**关键事实**：`ae2wtlib_api` 是独立发布的 Maven 构件（`de.mari_023:ae2wtlib_api`），
依赖列表里**只有 AE2**，可脱离主 jar 单独编译 —— 真正的解耦 API 层。

### 未解决

- `ae2wtlib_api` 的**实际发布版本号未知**（资料 §10.5 自述「没联网核对 modmaven」）。
  接入前必须查证，不可硬编码。
- 终端界面里除升级外还放什么（状态镜像？卡槽？）**未定**，见 `ROADMAP.md` 第四章。
- 升级树的具体 UI 形态**未定**，等另一份设计整理的结果。

### 隔离要求

主代码禁止 `import de.mari_023.*`（与 `mekanism.*` 同一套纪律），
`check-isolation.gradle` 需扩展规则覆盖该包。

---

## AD-13 【已裁决并已实装 2026-11-28】面语义固定

> 用户原话：「算了，不用配置了，默认从顶部输入，四周输出电量，原来的配置界面太突兀了。」
> 「输入流体或其他种类时，玩家已经解锁从 ae 抽料的升级了，前期输入物品完全够用。」

### 结论

| 面 | 作用 |
| --- | --- |
| **顶面**（`Direction.UP`） | 输入物质：物品 / 流体 / 化学品 |
| **其余五面** | 输出 FE |

- 不存任何面状态，代码里是两个**纯静态谓词**：
  `PowerCoreBlockEntity.isInputFace(Direction)` / `isFeOutputFace(Direction)`
- 因为面是常量，**`invalidateCapabilities` 那套失效机制整个不需要了**（原来面配置可改才需要）

### 为什么只留顶面输入

流体与化学品要等到解锁 `ae_extract` 之后才会用到，那时供给已经转到 ME 网络上，
不需要多个物理输入面。前期管道喂物品，一个顶面完全够用。

### 存档兼容

旧存档的 `"sides"` 键**不再读取**，但**不删除**：万一玩家降级回旧版本，
旧代码仍能读到它（虽然值已无意义），不会崩。

---
## AD-8~AD-11 其他次要决策

| # | 决策项 | 选项 | 说明 |
| --- | --- | --- | --- |
| AD-8 | `mod_id` 是否从 `voidcore` 改 | 改 / 不改 | 不可逆，越早越便宜。`规划.txt:148` 中文名「AE虚空科技」 |
| AD-9 | 吞吐参数是否可配置 | 是 / 否 | 关系 `规划.txt` 阶段3「作者不改代码就能 retune」 |
| AD-10 | `CoreMath` 补 JUnit | 是 / 否 | 纯函数、零 MC 依赖，单测成本极低 |
| AD-11 | 原理文本（`principleKey`）位置 | GUI / tooltip / 暂不做 | 原构想要求，当前零调用 |

---

## 附录：历史与作废内容

### A-1 FE 卡「加速卡」旧理解（已被 AD-4 修正）

> ⚠️ 负责人自我修正前的旧理解，以 AD-4（输出类型解锁卡）为准。

旧推理已废弃：~~FE 卡是加速卡~~、~~用 `IUpgradeableObject` 套 AE2 升级系统~~。

保留有用信息：AE2 `Upgrades` 系统签名见 `04-AppliedEnergistics-2-官方源码-AE2附属开发参考.md` §5，但本卡不必套用——普通卡槽 + `hasCompatCard()` 判定即可。

### A-2 供给源优先级方案（已被 AD-5 分面配置取代）

~~原方案：相邻容器 > AE 网络 > 玩家背包 > 掉落物实体 按优先级取~~

**取代原因**：改为玩家自己配置哪个面输入，不做优先级排序。

### A-3 已作废的决策项

| 原决策项 | 作废原因 |
| --- | --- |
| 构建期 `import appeng.*` 校验 | AD-1 裁决 AE2 必须安装 → 无需类加载隔离 |


## 决策依赖图（2026-11-27 更新：M2-001 已开工）

```
✅ AD-1（AE2 必须安装）—— 已裁决；类加载隔离/软依赖工作全部作废
        ↓
✅ AD-2 / AD-2b（无 ME 网格时输出；暴露 IEnergyStorage 等外部抽取）
        ↓
✅ AD-4 / AD-4c（FE 卡 = 输出类型解锁卡；往返取整防造电）
        ↓
✅ AD-3（删除 pendingUnits；核心 = 容量等于吞吐上限的箱子）
        ↓
✅ AD-6 / AD-7（三层输入解锁；硬禁电力输入；Mekanism 软依赖）
        ↓
✅ AD-5（分面配置 输入面/输出面）
        ↓
🔧 AD-0（冷启动）—— 实装中：M2-001-B 已改 `getGrid() != null`
```

**全部核心裁决已完成并进入实装阶段**（AD-1/2/2b/3/4/4c/5/6/7 + Q-a/b/c）。

**实装进度**：

| 阶段 | 状态 |
| --- | --- |
| M2-001-A 物品输入与 AE 供料 | 🔧 进行中（输入槽 + 吞噬已完成；`ae_extract` 节点 + AE 抽取进行中） |
| M2-001-B AE/FE 能量输出 | ⬜ 未开始（AD-0 修复已随 A 阶段完成） |
| M2-001-C 分面配置与流体/化学品 | ⬜ 未开始 |
| M2-001-D 测试与整合 | ⬜ 未开始 |

**未阻塞项**：AD-8（mod_id）、AD-9（吞吐可配）、AD-10（JUnit）、AD-11（原理文本位置）—— 均不影响核心机制实装。

---

## 可以立即做的事

| 事项 | 理由 | 状态 |
| --- | --- | --- |
| Git 基线（`e9b78f7`） | 可回滚 | ✅ 已完成 |
| `.gitignore`（排除 `run/`、`build/`） | 保护用户数据 | ✅ 已完成 |
| AD-1/AD-2/AD-4 裁决入档 | 决策落地 | ✅ 已完成 |
| AD-0 冷启动修复 | bug fix，官方源码已确认 | ✅ 已修（M2-001-A） |
| 输入槽 + 容量模型 | AD-3 落地 | ✅ 已完成（M2-001-A） |
| `ae_extract` 节点 + AE 抽取 | AD-3/AD-6 落地 | 🔧 进行中 |
| FE 输出实装 | AD-2b/AD-4/AD-4c | ⬜ M2-001-B |
| 分面配置 | AD-5 | ⬜ M2-001-C |
| `CoreMath` JUnit + 整合测试 | M2-001-D | ⬜ 未开始 |
