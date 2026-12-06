# 技术架构研究报告（M1.5-001 任务 C）

> **时效：D 历史快照（主体已过期）** · 写于 2026-11-25 · 复核 2026-12-06
>
> 写于项目第 1 天，描述的是「尚未开工」时的技术选型设想。
> 其中 AE2 集成实测结论仍有参考价值；架构方案部分**已被后续实现取代**（数据驱动、Codec、校验器、队列、多方块全部是它之后才有的）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> 作者：架构 Agent（arch-research）
> 日期：2026-11-25
> 判据来源：`plan` = `void-core\规划.txt`（产品最高权威）；`PLAN` = `void-core\PLAN.md`；`NOTES` = `void-core\NOTES.md`

> ## ⚠️ 部分内容已过期（2026-11-28）
>
> 本文提到的**分面 I/O 配置**（SideMode、面按钮、DATA_SIDE_0、六个面的输入/输出切换）
> **已从代码中删除**。现行设计是固定的「顶面输入、其余五面输出 FE」，
> 见 `docs/design/ARCH_DECISIONS.md` 的 **AD-13**。
>
> 另外**升级入口**已从核心 GUI 迁往独立的「虚空升级终端」（AD-12）。
>
> 本文其余内容（AE2 源码取证、能量核算、槽位配方等）仍然有效。
> 证据标注约定：`[已核实·来源]` = 本次由源码/javap/字节码/实测文件直接确认；`[推测·需验证]` = 推理或未经本机验证。
> **本报告只出方案，不实施。全程未修改 `src/`、`build.gradle`、`gradle.properties` 任何字节。**

---

## ✅ ROOT 复核声明（2026-11-27 晚更新：已由项目负责人裁决）

**本报告的 §0.0「前提修正声明」与 §3「AE2 可选化：撤销」曾被我标记为「架构 Agent 单方作出的产品解释」。项目负责人已于 2026-11-27 裁决，结论为：**

> **AE2 必须安装。**

**因此**：
- ✅ 架构 Agent 的 §0.0 / §3 结论**被裁决确认**：`type="required"` 正确，不做类加载隔离、不做 `ModList` 判空体系。
- ❌ 产品分析 Agent 主张的「改为软依赖」方案**已被否决**。
- ✅ 原任务书题目 3（AE2 可选化）题目 4（无 AE2 独立运行）**作废**，改为「无 **ME 网格**时的运行边界」（§4，仍然有效且必要）。

**负责人同时裁决了**：
- **无 ME 网格时，核心可独立工作，输出到其他储能的地方**（对应 AD-2）。
- **FE 兼容卡 = 输出类型解锁卡**（对应 AD-4，负责人 2026-11-27 修正）：不插卡→AE 输出；插卡→切换为 FE 输出。不增产能、不依赖 Mekanism。能量核算必须做往返取整防造电（AD-4c，参考 Mekanism `convertToAndBack`）。

详见 `docs/design/ARCH_DECISIONS.md` 的 AD-1 / AD-2 / AD-4。

---

## ⚠️ ROOT 追加：冷启动悖论（2026-11-27 实测确认，严重度 P0）

> 本条由 ROOT 独立用 `javap -c` 反编译 AE2 19.2.20 字节码核实，**是本次架构研究最重要的发现**，高于原报告 §5 的各项风险。

### 现象

**接上 ME 网络后，核心可能永远不发电。** 测试员会误判成「接网失败」，实际是逻辑死锁。

### 证据链（全部为字节码实测）

**1. `isActive()` 的构成** —— `appeng.api.networking.IGridNode:`

```
isActive() = isPowered() && hasGridBooted() && meetsChannelRequirements()
isOnline() = isPowered() && meetsChannelRequirements()
```

**2. `isPowered()` 的来源** —— `appeng.me.GridNode:`

```
isPowered() → myGrid == null ? false : myGrid.getEnergyService().isNetworkPowered()
```

**3. `isNetworkPowered()` 的来源** —— `appeng.me.service.EnergyService:`

```
isNetworkPowered() → return publicHasPower;      // 纯读缓存字段
```

**4. `publicHasPower` 何时被置 true** —— 唯一调用点在 `onServerEndTick()`：

```
if (drainPerTick > 1e-4) {
    hasPower = extractAEPower(idlePowerUsage, MODULATE, CONFIG) >= drainPerTick - 0.001;
} else {
    hasPower = extractAEPower(0.1, SIMULATE, CONFIG) > 0;      // ← 我们走这条
}
if (hasPower && ticksSinceHasPowerChange > 30)  publicPowerState(true,  grid);
if (!hasPower)                                  publicPowerState(false, grid);
```

**5. 我们核心的参数** —— `PowerCoreBlockEntity:112`：

```
getMainNode().setIdlePowerUsage(0.0D)     // drainPerTick = 0 → 走 else 分支
```

### 死锁闭环

```
核心想发电
  → 必须 injectPower()
  → 但代码要求 isActive() 为真才注入        ← 门禁（PowerCoreBlockEntity:156）
  → isActive() 要求 isPowered()
  → isPowered() 要求 publicHasPower
  → publicHasPower 要求能从网络抽出 0.1 AE
  → 空网络里没有电 → 抽不出 → false
  → isActive() = false
  → 永不注入 → 网络永远没电 → 永远 false
```

**换言之：核心无法给自己的网络"点火"。**

### 决定性对照：AE2 自家振动室怎么做的

`appeng.blockentity.misc.VibrationChamberBlockEntity.tickingRequest()` 字节码（行 126–220）：

```
IGrid grid = node.getGrid();                              // 只判 grid 是否为空
if (grid == null) { ... }
IEnergyService energy = grid.getEnergyService();
...
energy.injectPower(power, Actionable.MODULATE);            // 直接注入，全程无 isActive()
```

**振动室在注入前只判 `grid != null`，从不检查 `isActive()`。** 这正是它能给空网络点火的原因 —— 这是 AE2 官方发电设备的既定模式。

### 修复方案（1 行，无需决策）

```java
// 现状（死锁）
if (!hasCompatCard() && getMainNode().isActive()) {

// 修复（对齐 AE2 振动室）
if (!hasCompatCard() && getMainNode().getGrid() != null) {
```

`isActive()` 的正确用途是**对外声明的运行状态**（GUI 显示"在线/离线"、节流判断），**不是注入的前置条件**。

### 附带影响

- `isOnline()`（`PowerCoreBlockEntity:351`）同样依赖 `isPowered()` → 未点火时 GUI 会显示"离线"，即使线缆已物理连上。**这是用户看到"接网失败"假象的直接原因。**
- `Payments.payFromMe()` 首行 `if (!core.isOnline()) return false;` → 空网络时 ME 支付也会静默回退背包（行为可接受，但需知悉）。
- 修复后仍需验证 `hasGridBooted()` 与 `meetsChannelRequirements()`（核心 `setFlags()` 无参 → 不占频道，`meetsChannelRequirements` 应为 true，但 `hasGridBooted` 有 tick 延迟）。

### 对测试清单的影响

`docs/reports/VERIFICATION.md` 的 T-NET-01 / T-AE-01 必须补充前置条件：**先用创造模式能量元件给网络预充电**，否则即使代码正确也可能因 30 tick 判定延迟 + 空网络而短暂"离线"。修复后此约束可去掉。

---

### 0.0 前提修正声明（优先级最高，覆盖任务书的原题 3 / 4）

任务书原题 3「AE2 从必需依赖改为可选增强」与原题 4「没有 AE2 时核心独立运行」**前提错误，本报告撤销这两题**，理由如下：

- `规划.txt` 第 243 行「**AE 是增强，不是门槛**」的真实含义是：**AE2 是本模组的必装前置模组**；「增强」指的是 **核心能主动从 ME 网络里抽取物品**（即 AE 联动负责"自动化与抽取升级"），而不是"没有 AE2 也能加载"。
- 「不是门槛」中的「门槛」指 **ME 网络连接（网格）**，不是 AE2 模组本身。`规划.txt` 第 243 行的「**无 ME 网络时核心必须可运行**」= 核心可以在**没有接入任何 ME 网格**的情况下开机与产出，与「AE2 装不装」是两个不同的问题。
- 因此：**`neoforge.mods.toml` 里 `ae2` 保持 `type="required"`**（现状正确，见 §3.2）；本报告 §3 改为撤销说明，§4 改为「**无 ME 网格（非无 AE2）时的运行边界**」——这一题仍然必要，因为按现状代码，核心在无网格时"可运行但零产出"，与第 243 行的要求不符（证据见 §4.2）。

> 若我对方针理解仍有偏差，请在 §8 的 D0 项裁决后再进入实施。

### 0.1 六问结论（修正后）

| # | 问题 | 一句话结论 |
|---|---|---|
| 1 | 通量网络供给机制 | Flux 用「**每 tick 一轮中心化结算 + 需求通告（request）+ 缓冲夹取（bufferLimiter）**」的 tick 驱动模型；`IFluxPlug` / `IFluxPoint` 只是 4 行空标记接口，全部机制在 `*Handler` 与 `ServerFluxNetwork` 里 `[已核实·Flux-Networks@1.21 ea8b6e0]` |
| 2 | 核心主动取供给 | 推荐「**需求驱动抽采（demand-driven pull）**」：核心每 tick 只按自身吞吐上限算出「还差几件」，差 0 就完全不查任何供给源；供给侧只被允许"提供"，永远不推送结算 `[推测·需验证]`（机制素材来自 Flux 的 request/bufferLimiter 模式） |
| 3 | AE2 可选化 | **撤销**——AE2 是必装前置。现 toml 的 `required` 正确，无需任何类加载隔离/`ModList` 判空体系 `[已核实·neoforge.mods.toml + AE2 jar META-INF]` |
| 4 | 无网格运行边界 | 现状**不达标**：无 ME 网格时 `injectPower` 分支被跳过，核心产出归零、无处可去。需补一个 **非 ME 输出汇（sink）**；输入侧与面板支付侧**无需改动**（`Payments.pay` 已有背包回退，见 §4.5）`[已核实·源码]` |
| 5 | 现有 AE2 耦合风险 | 最大风险不是"AE2 缺席"，而是**语义/文档级**：① `UpgradeTree`/`CoreMath`/`Upgrade`/`UpgradeCost`/`CoreLink` **零 AE2 依赖**（好消息，`grep` 实测只有 4 个文件 import `appeng`）；② `PLAN §6.1A` 记录的 `IGridConnectedBlockEntity` 包名**错误**（真实在 `appeng.me.helpers`，`appeng.blockentity.grid.` 下不存在）；③ 当前 `pendingUnits` 上限 256 会让旧供给形成 ~4.3 分钟尾流，**违反"供给耗尽输出平滑下降"** `[已核实·javap + 源码推算]` |
| 6 | FE 卡安全实现 | 最大风险点：**`hasCompatCard()` 直接切断 AE 输出，而卡既无槽位可插、FE 输出又未实装 → 一旦有卡（NBT/创造/未来 UI），核心静默停产且 GUI 谎报"FE 缓冲"**。推荐**故障保护选 A：把 `hasCompatCard()` 从输出分支里摘出**（1 处改动、零新状态），完整实现路径见 §6.2 `[已核实·源码]` |

### 0.2 推荐路线（分阶段，本报告不实施）

1. **P0（修正确性，动 2 处小改）**：§6.3-A 摘掉 `hasCompatCard()` 输出闸门 + 卡 tooltip/`feed()` 明示"FE 输出未实装"。
2. **P0（吞吐驱动落地）**：§2.2 需求驱动抽采骨架 + §2.4 `pendingUnits` 上限改为"1 个消化周期批量"。
3. **P1（无网格可运行）**：§4.4 输出汇选项裁决后接 FE 能力（比 §6 卡更早，因为它是第 243 行硬约束）。
4. **P1（AE 抽取升级）**：§2.5 窄范围 `SIMULATE` 轮询取物（**绝不注册 `IStorageWatcherNode`**）。
5. **P2**：§6.2 FE 卡完整实现 + 卡槽 UI。

### 0.3 需用户决策项：**8 项**（D0–D7，详见 §8）

---

## 1. 通量网络供给机制研究

### 1.1 研究范围与版本

| 项 | 值 | 证据 |
|---|---|---|
| 仓库 | `参考模组\Flux-Networks`，分支 `1.21`，HEAD `ea8b6e0`，工作区干净 | `[已核实·git rev-parse / git status]` |
| 阅读范围 | 仅 `src/main/java`，且只读 `api/`、`common/device/`、`common/connection/`、`common/util/`、`register/EventHandler.java` —— 跳过 `client/**`（GUI/MUI/渲染噪声） | `[已核实·本次实际读取的文件清单]` |
| 与本题无关 | `参考资料与实现要点\01-FluxNetworks-通量粉尘机制.md` 讲的是**仪式伪合成**（红石→通量粉尘），不是能源网络，未作为本节依据 | `[已核实·文件标题与内容]` |

### 1.2 角色划分：API 层只是"身份标签"，机制全在 Handler

```
api/device/
  FluxDeviceType.java     ← 枚举：POINT / PLUG / STORAGE / CONTROLLER（带显示色 0x882828 等、ordinal 即 id）
  IFluxDevice.java        ← 公共接口：类型、优先级、限额、buffer、GlobalPos…（约 90 行，含大量注释掉的旧方法）
  IFluxPlug.java          ← 4 行：interface IFluxPlug extends IFluxDevice {}
  IFluxPoint.java         ← 4 行：interface IFluxPoint extends IFluxDevice {}
  IFluxStorage.java / IFluxController.java（同类薄接口）
common/device/
  TileFluxPlug  implements IFluxPlug   + FluxPlugHandler
  TileFluxPoint implements IFluxPoint  + FluxPointHandler
  FluxConnectorHandler（抽象，持 SideTransfer[6]）
  SideTransfer（单面适配器：target BE + IBlockEnergyConnector）
common/connection/
  ServerFluxNetwork（每 tick 一轮结算）/ TransferHandler（buffer/limit/priority）/ TransferIterator
```

`[已核实·源码]` 关键结论：**`IFluxPlug` / `IFluxPoint` 是纯标记接口（各 4 行，无一个方法）**。职责划分发生在三层：

1. **身份**（`FluxDeviceType`）：只用于网络内分类排序与显示色，`isPlug()/isPoint()` 是便捷判定。
2. **行为**（`TileFlux*` + `*Handler`）：Plug 实现"从外部收电进 buffer"，Point 实现"从 buffer 把电送到外部"。
3. **结算**（`ServerFluxNetwork`）：不认识具体设备行为，只调 `TransferHandler#onCycleStart/onEndCycle/getRequest/removeFromBuffer/addToBuffer`。

> **可移植点 1**：把"设备种类"降级成纯 UI/分类枚举，把"能做什么"放进独立的 `*Handler`。这与 `规划.txt` §3「效果词汇表（封闭）」天然契合：种类是数据，效果是词汇。

### 1.3 能量单位：`EnergyType` 是**显示层**，不是换算层

`api/energy/EnergyType.java` 只有 `FE("Forge Energy","FE","FE/t")` 与 `EU(...)` 两个枚举值，方法全是 `getName/getStorageSuffix/getUsageSuffix/getUsage(long)/getStorage(long)/compact(...)`——**纯格式化**。`[已核实·源码]`

真正的单位换算在**适配器**里：`common/integration/energy/ForgeEnergyConnector`、`GTCEUEnergyConnector`、`IC2EnergyConnector`（已禁用）、`FNEnergyConnector`（自家 long 扩展 `IFNEnergyStorage`）。`[已核实·源码]`

`IFNEnergyStorage` 的存在说明一个坑：NeoForge 的 `IEnergyStorage` 是 `int` 域，Flux 内部是 `long`。它用两个并列接口（`IEnergyStorage` + 自家 `IFNEnergyStorage`）做"截断兼容"，实现里处处 `Math.min(getEnergyStoredL(), Integer.MAX_VALUE)`。`[已核实·TileFluxPlug / TileFluxPoint 源码]`

> **可移植点 2**：单位显示枚举与单位换算适配器**必须分开**。本项目 `fePerAe` 换算属于适配器；`"FE/t"` 之类文案属于 lang。`规划.txt` §2 的「输出：FE 开关与映射」也是这个分工。

### 1.4 跨网络结算：每 tick 一轮、中心化、带优先级

`register/EventHandler#onServerTick(ServerTickEvent.Post)` → `FluxNetworkData.getAllNetworks().forEach(FluxNetwork::onEndServerTick)`。`[已核实·源码 EventHandler L47–L50]`

`ServerFluxNetwork#onEndServerTick`（L124–L177）的真实结构：

```java
1. handleConnectionQueue();           // 上下线队列，必要时按优先级重排（PLUG/POINT 降序）
2. mBufferLimiter = 0;
3. 所有设备 onCycleStart();            // ← 此刻做"只模拟不改"的外部预演
4. 双层循环：pointIterator 外层 / plugIterator 内层
     plug → point 转账：actual = plug.removeFromBuffer(point.getRequest());
     成功则 point.addToBuffer(actual) 并 continue CYCLE；失败（plug 触顶）则换下一个 plug
     "if (plug.getDeviceType() == point.getDeviceType()) break CYCLE;" ← Storage 优先级最低，到此截断
5. 所有设备 onCycleEnd();              // ← 此刻才真正改外部世界
     limiter += h.getRequest();
6. mBufferLimiter = limiter;            // 下一 tick 的"全网可接受上限"
```

`[已核实·源码 L124–L177]`

两个非平凡设计：

- **`onCycleStart` 只模拟、`onCycleEnd` 才落地**。`FluxPointHandler.onCycleStart` 里 `mDesired = sendToConsumers(getLimit(), true)`（simulate=true），`onCycleEnd` 里 `sendToConsumers(Math.min(mBuffer, getLimit()), false)`。`[已核实·FluxPointHandler 源码]`
- **`mBufferLimiter` 是"全网还愿意收多少"的单一数字**，`FluxPlugHandler.receive(...)` 用它夹取：`op = min(min(getLimit(), bufferLimiter - mBuffer) - mBuffer, maxReceive)`。`[已核实·FluxPlugHandler 源码 L34–L48]`

### 1.5 它是"推送"还是"抽取"？——**两者都有，但结算权在接收方**

| 侧 | 方向 | 机制 |
|---|---|---|
| Plug（收） | 外部机器**推**进 Plug 的 `IEnergyStorage.receiveEnergy` | 但 `receive` 被 `bufferLimiter` 与 `getLimit()` 双重夹取 → **推不爆** |
| 网络内部 | **拉**：`point.getRequest()` 是需求，plug 被动被扣 | 需求方（point）决定拿多少，供给方（plug）无权决定给多少 |
| Point（放） | 主动**推**给邻居（`SideTransfer.send`） | 但由 `getRequest()` 提前声明本次能推多少，推不出去就不请求 |

`[已核实·源码]`

> **可移植点 3（本题最核心）**：`规划.txt` §250「核心主动向外取：外部只能提供供给，不能推送结算」在 Flux 里的等价实现是——**接收方先发布 request，供给方只能被扣，且被 `bufferLimiter` 夹取**。核心要做的不是"从容器里抢东西"，而是"**先算出我这 tick 要几件，再按需去拿，拿不到就少拿**"。

### 1.6 tick 驱动 vs 事件驱动

- **主循环是 tick 驱动的全局循环**（每服务器 tick 一次，`ServerTickEvent.Post`），不是"每个设备自己按需 tick"。`[已核实·EventHandler]`
- **每设备仍有 server ticker**，但只做三件事：首 tick 初始化（`onFirstTick` → 连网）、配置变更时发 block update、给正在看 GUI 的玩家发缓冲同步包。**不做能量结算**。`[已核实·TileFluxDevice#onServerTick L137–L150]`
- **ticker 是"服务端专用"的静态单例**：`TileFluxDevice.getTicker(level)` → `level.isClientSide ? null : sTickerServer`，且 `getTicker` 由各 `FluxXxxBlock` 覆写返回。**与本案 `AEBaseEntityBlock#setBlockEntity(..., null, serverTick)` 的做法完全同构。** `[已核实·TileFluxDevice L44–L45 / L107–L109 与 FluxPlugBlock L63–L66]`
- **连接关系是邻居事件驱动的**（`updateSideTransfer` 在 `onFirstTick` 与邻居变化时调用），不是每 tick 重扫六面。`[已核实·TileFluxConnector L29–L46]`

> **可移植点 4**：结算走 tick（可预测、可审计），**拓扑发现走事件/邻居通知**。本项目对应：网格/能力连接变化时才重新解析供给源，不要每 tick 六面 `getCapability`。

### 1.7 能力缓存的失效模式（与 §6 FE 卡直接相关）

`TileFluxPlug` / `TileFluxPoint` 都覆写了 `invalidateCapabilities()`：

```java
@Override public void invalidateCapabilities() {
    mEnergyStorage.clear();     // Plug：清掉按面缓存的 IEnergyStorage 实例
    super.invalidateCapabilities();
}
```

`[已核实·TileFluxPlug L48–L53 / TileFluxPoint L49–L54]`

且 provider 用**返回 `null`** 表示"此刻不提供能力"（`TileFluxPoint.getEnergyCapability` 里 `if (!isRemoved()) {...} return null;`，Plug 里还有 `canReceive() = getNetwork().isValid()`）。`[已核实·源码]`

> **可移植点 5**：本项目 FE 卡切换必须完全照抄这个三段式——① provider 按状态返回 `null`；② 状态变化时清掉自缓存的 capability 对象；③ 调 `super.invalidateCapabilities()`（NeoForge 侧的最终实现是 `level.invalidateCapabilities(pos)`，见 §6.2 已验证源码）。

### 1.8 可移植设计模式清单（六条，均不含照抄代码）

| # | 模式 | 在本项目的映射 | 证据等级 |
|---|---|---|---|
| M1 | 身份枚举与行为 Handler 分离 | `SupplySourceType` 枚举（显示/分类）+ `SupplyHandler` 实现 | `[已核实·Flux 结构]` |
| M2 | 接收方发布 request，供给方只能被扣 | 核心每 tick 发布 `request = 吞吐上限 - 在途` | `[已核实·FluxPointHandler]` |
| M3 | 单一 `bufferLimiter` 夹取全网受理量 | 核心的"愿意接受量"= 自身吞吐上限（**不是** 256 自由缓冲） | `[已核实·FluxPlugHandler]` |
| M4 | 先全域模拟、后统一落地 | 抽采先 `SIMULATE` 汇总可用量、再 `MODULATE` 按份额取 | `[已核实·FluxPointHandler]` + `[推测·需验证 本项目实现]` |
| M5 | 结算 tick 驱动、拓扑事件驱动 | 结算 `serverTick`；供给源解析挂邻居/能力失效通知 | `[已核实·EventHandler / TileFluxConnector]` |
| M6 | 单位显示与换算适配器分离 | lang 放 `FE/t` 文案；`fePerAe` 换算只在 FE 适配器 | `[已核实·EnergyType vs *Connector]` |

---

## 2. 核心主动获取外部供给的实现方案

### 2.1 从定律到实现：三个量必须先分开

`规划.txt` §256–§260 给出的量：

```
输出 = 实际吞吐 × 虚空联系 × 升级倍率 × 模块倍率
实际吞吐 = min(核心吞吐上限, 可用供给)
核心吞吐上限 = 每次抽取量 × 抽取频率 × 并行能力
```

三个量在代码里的落点（本报告建议，未实施）：

| 概念 | 建议字段/来源 | 说明 |
|---|---|---|
| 核心吞吐上限 `B`（单位/tick） | 复用现成 `CoreMath.bandwidth(params, level)` | **已有**，无需新概念 `[已核实·CoreMath L123–L126]` |
| 每次抽取量 `batch` | 新 config `throughput.batchUnits`（默认 = 1 件） | 与 `B` 解耦：`B` 是"每秒能吃多少"，`batch` 是"一次伸手拿几件" |
| 抽取频率 `interval` | 新 config `throughput.pullIntervalTicks`（默认 1） | 由核心决定，不由供给方决定 |
| 并行能力 `parallelism` | 新 config `throughput.parallelism`（默认 1，= 每轮最多询问几个供给源） | 对齐 `规划.txt` §364「便利类：自动抽取 / 范围 / 过滤」的解锁项 |

`[推测·需验证]`：以上四个键名与默认值需与 `规划.txt` §2「吞吐：批量、频率、并行能力，按时代 / 层级」对齐后再定稿。

### 2.2 需求驱动的抽采调度（推荐核心架构）

**问题**：`B` 可以是 0.05 单位/tick（默认 `bandwidthBase`，即 1 件/秒），而物品是整件。若每 tick 都去"取 1 件"，就会 20 倍超额抽取。

**方案：需求债累加器（demand debt）** `[推测·需验证]`

```
每 tick:
  debt += B                                  // 本 tick 新增的"胃口"，可为小数
  want  = floor(debt) - pendingUnits          // 还差几件才够此刻的胃口
  if (want <= 0) return;                      // ★ 差 0 件 → 一次供给源查询都不做
  want  = min(want, batchUnits)               // 单次伸手上限
  pulled = pullFromSources(want)              // 见 2.3 / 2.5
  pendingUnits += pulled
  debt -= pulled                              // 只对"真拿到"的部分销账

  // 消化（沿用现有 CoreMath.tick 的第 2 步）
  consumed = min(pendingUnits, B)
```

关键性质（这三条正是 `规划.txt` §250 要的）：

1. **节奏由核心决定**：`want == 0` 时零查询、零 I/O —— 供给侧再快也推不进来（因为没有入口）。
2. **超额供给不产生收益**：`want` 被 `batchUnits` 与 `debt` 双重夹取，供给源里堆 64 组圆石，核心每 tick 也只拿 `want` 件，多出来的留在源里**不参与任何结算**。
3. **供给耗尽平滑下降**：`pendingUnits` 恒小于一个消化周期（见 §2.4），供给一断，最多 `pendingUnits / B` tick 就归零。

> 与 Flux 的对应：`debt` ≈ `FluxPointHandler.mDesired`，`want` ≈ `getRequest()`，`batchUnits` ≈ `getLimit()`，`pendingUnits` ≈ `mBuffer`。`[已核实·FluxPointHandler]`

### 2.3 四种供给源的建模（抽取量 × 频率 × 并行）

| 源 | 抽取手段（签名已核实） | 抽取量建模 | 频率建议 | 并行 | 备注 |
|---|---|---|---|---|---|
| **相邻容器** | `level.getCapability(Capabilities.EnergyStorage…)` 同类：`Capabilities.ItemHandler.BLOCK`（`BlockCapability<IItemHandler, Direction>`）→ `IItemHandler#extractItem(int slot, int amount, boolean simulate)` `[已核实·javap NeoForge 21.1.249]` | `min(want, Σ槽可用)` | 默认每 tick 一次，但只在 `want>0` 时发生（§2.2） | `parallelism` = 每轮最多扫几个面 | 面集合应可配（`供给源…容器开关与范围`，`规划.txt` §349）；能力解析结果应缓存，邻居变化时失效（M5） |
| **玩家背包** | `player.getInventory()` + `ItemStack#shrink`（`Payments#payFromInventory` 已有同款写法）`[已核实·Payments L200–L229]` | `min(want, 背包匹配数)` | 建议**不每 tick**：`pullIntervalTicks` 的倍数（如每 10 tick） | 默认 1（仅绑定玩家） | **建议做成可选解锁供给源**，理由：自动抽背包会让"供给是约束"失效，且玩家随身带材料就能无限供给，与 `规划.txt` §377「前置条件可表达：…已拥有节点」冲突 |
| **AE 网络（ME 库存）** | `grid.getStorageService().getInventory().extract(AEItemKey.of(stack), amount, Actionable.SIMULATE|MODULATE, IActionSource.ofMachine(core))` `[已核实·javap AE2 19.2.20]` | `min(want, 该 key 可提取量)` | **每 tick 最多 1 次 SIMULATE**，硬件上不必更快 | `parallelism` = 每轮检查几个 key | 见 §2.5 的三条硬约束 |
| **掉落物实体** | `level.getEntitiesOfClass(ItemEntity.class, AABB)` → `entity.getItem()` / `setItem(copy)` / `discard()`（`GenesisHandler` 已有同款写法）`[已核实·GenesisHandler L204–L238]` | 每轮最多 1 件（避免一次吞一堆） | **不要每 tick**：默认每 5–10 tick 一次 | 默认 1 | 实体查询是本表最贵的一项；范围可配（`规划.txt` §349「缓存 / 容器 / AE 开关与范围」） |

`[推测·需验证]`：容器/掉落物的默认频率与并行度属于数值调优，`规划.txt` §306 明确"框架不冻结，不铺内容"，故本报告只给结构不给数值。

### 2.4 「超额供给不产生收益」的形式化 + **现状缺陷**

**规则形式化**（建议写进 `docs/archive/NOTES.md` 的不变式）：

```
consumed      = min(pendingUnits, B)                 // 只有 consumed 参与联系/成长/发电
contactGain   = f(consumed)                          // 不得由 pulled 或供给方推送量驱动
waste         = 仅统计"已拿到但最终未被消化"的量，且必须单调可观测
超额供给       = 停留在供给源内、对本核心零影响
```

**现状缺陷（重要，必须裁决）**：当前 `feed()`（玩家右键）会把物品塞进 `pendingUnits` 直到 `pendingBufferUnits = 256`（`VoidCoreConfig` 默认值 `[已核实·VoidCoreConfig L81–L83]`），而默认 `bandwidthBase = 0.05` 单位/tick `[已核实·L66–L68]`：

```
256 单位 ÷ 0.05 单位/tick = 5120 tick ≈ 256 秒 ≈ 4.3 分钟
```

即：玩家右键塞满缓冲后，**即使完全停止供给，核心仍会以满速消化 4 分多钟、联系度继续上涨**。这直接冲突 `规划.txt` §294「供给耗尽：输出平滑下降」与 §268「超额输入不产生任何收益」，也是"灌不爆"验收（§300）的隐患。

**建议**：`pendingUnits` 的语义从"玩家可填的自由缓冲"改为"**在途批量上限**"——上限取 `max(batchUnits, ceil(B × pullIntervalTicks))`，`pendingBufferUnits` 这个配置键降级为"**调试上限**（仅防止病态存档/超频模组把内存撑爆）"，默认从 256 降到个位数。`[推测·需验证]`

> 这条改动会**改变玩家手感**（右键连点的收益会明显下降），属于规则级变更，必须由用户裁决（§8 D4）。

### 2.5 AE 抽取的正确姿势（三条硬约束，全部来自已核实素材）

1. **绝不注册 `IStorageWatcherNode`**。该接口在 19.2.20 确实存在：`appeng.api.networking.storage.IStorageWatcherNode`，方法 `updateWatcher(IStackWatcher)` / `onStackChange(AEKey, long)` `[已核实·javap]`。参考库明确记录其代价："注册哪怕一个两键 watcher，也会让 AE2 **每 tick 重建整个网络库存**" `[已核实·参考资料与实现要点\02-ae2lt-架构范式.md §3.6]`。
   → 本项目改用**窄范围 `SIMULATE` 轮询**，且**只在 `want>0` 时轮询**（§2.2），轮询成本再降一个量级。
2. **`getCachedInventory()` 只读，不得用于扣减**，且它每 tick 至多刷新一次（`StorageService#onServerEndTick`）`[已核实·javap IStorageService + StorageService 方法表]`。它适合做"够不够"的快速预判；真扣必须 `extract(..., MODULATE, ...)`（`PLAN §6.3` 已记录，与 javap 一致）。
3. **`MEStorage#extract` 忽略堆叠上限**，必须自己按需求量传参，绝不能传 `Integer.MAX_VALUE`。`[已核实·PLAN §6.3 实测记录 + javap 签名 long amount]`

**额外建议**：核心从自己的 ME 网络取料时，`IActionSource` 用 **`ofMachine(IActionHost)`** 而不是 `ofPlayer`——语义是"这台机器在取料"，`PowerCoreBlockEntity` 经 `AENetworkedBlockEntity` 已实现 `IActionHost`（`IGridConnectedBlockEntity extends IActionHost`）`[已核实·javap appeng.me.helpers.IGridConnectedBlockEntity]`。这与 `Payments`（玩家终端代扣，必须 `ofPlayer` 触发安全终端校验，`PLAN §6.3`）是两个不同语义，**不要混用**。

### 2.6 tick 频率建议汇总

| 事项 | 建议频率 | 依据 |
|---|---|---|
| 核心公式 + 消化 | 每 tick（现状已如此） | `[已核实·PowerCoreBlockEntity#tickServer]` |
| `Params.fromConfig()` | **不要每 tick 每核心读**；缓存 + `ModConfigEvent` 失效 | `[已核实·ModConfigEvent 存在（FluxConfig L58–L73 用法）]`，`[推测·需验证 本项目收益]`；现状 `PowerCoreBlockEntity L132–L133` 每 tick 调一次 |
| 相邻容器抽采 | 每 tick（但 `want==0` 时零调用） | §2.2 |
| AE `SIMULATE` 轮询 | 每 tick（`want==0` 时零调用）；**始终不挂 watcher** | §2.5-1 |
| 玩家背包抽采 | 每 10 tick 量级 | `[推测·需验证]` |
| 掉落物实体扫描 | 每 5–10 tick 量级 | `[推测·需验证]` |
| 拓扑（邻居/能力）重解析 | 事件驱动，非 tick | M5 `[已核实·Flux 做法]` |

### 2.7 验收映射（把方案对回 `规划.txt` §291–§296）

| 规划验收条 | 本方案如何满足 |
|---|---|
| 高速灌入：输出 ≤ 吞吐上限，联系增长不超实际吞噬 | `consumed = min(pending, B)`，`contactGain` 只吃 `consumed`；供给侧无推送入口 |
| 供给耗尽：输出平滑下降，不报错不崩溃 | `pendingUnits` 收紧到单周期批量（§2.4） |
| 升级吞吐：供给充足时输出立即按上限提升 | `B` 是 `CoreMath.bandwidth` 的返回值，升级即时生效（现状已如此） |
| 手动/容器/AE 三种供给下同吞吐同联系输出一致 | 四条供给源**只产出 `pulled` 一个数字**，全部注入同一条 `pendingUnits → CoreMath` 管道 |

> **这是我建议写进 `docs/archive/NOTES.md` §5 的一条新不变式：任何供给源不得绕过 `pendingUnits` 直接改 `contact`/`aePerTick`。**

---

## 3. §3 撤销：AE2 可选化（前提不成立）

### 3.1 撤销理由

见 §0.0。AE2 是必装前置；「AE 是增强」指 **ME 网格连接与自动抽取是增强**，不是"模组可缺席"。因此下列原方案**全部作废**，不应进入任何实施清单：

| 原方案条目 | 状态 | 原因 |
|---|---|---|
| `neoforge.mods.toml` 的 `type="required"` → `"optional"` | ❌ 作废 | 会破坏"AE2 必装"这一产品前提 |
| 建 `compat/ae2/` 隔离层 + `Ae2Compat` 门面 | ❌ 作废 | 无缺席场景，隔离层只增加调用层级 |
| 「哪些类必须延迟到确认 AE2 存在后才加载」清单 | ❌ 作废 | 同上 |
| `ModList.get().isLoaded("ae2")` 的正确使用位置 | ❌ 作废 | 无需判空（`ModList#isLoaded` 签名确实存在 `[已核实·javap loader-4.0.44]`，但本项目不该用它来判 AE2） |
| `DeferredRegister`/能力注册在 AE2 缺席时安全跳过 | ❌ 作废 | 同上 |

### 3.2 撤销后仍然成立的**技术事实**（这些要保留，因为它们同时纠正/确认了现状）

| 事实 | 证据 | 对现状的意义 |
|---|---|---|
| AE2 19.2.20 自身声明 `neoforge [21.1.169,)`、`minecraft [1.21.1]`、`guideme [21.1.1,)` 为 `REQUIRED` | `[已核实·AE2 jar META-INF/neoforge.mods.toml]` | 我们的 `versionRange = "[19.2.0,20.0.0)"` **合理**；但要注意 guideME 是 AE2 的传递硬依赖，运行环境（`run/mods`）必须备齐，`NOTES §3` 已记录 |
| `IModInfo$DependencyType` 含 `REQUIRED / OPTIONAL / INCOMPATIBLE / DISCOURAGED`，`IModInfo$Ordering` 含 `BEFORE / AFTER / NONE`，`DependencySide` 含 `CLIENT / SERVER / BOTH` | `[已核实·javap loader-4.0.44]` | 依赖段可用字段确认齐备 |
| 建议把 `ae2` 依赖从 `ordering="NONE"` 改为 **`ordering="AFTER"`** | `[推测·需验证]` | 让我们的 BE 类型与能力注册确定性地排在 AE2 之后，避免注册期顺序抖动；这是**低风险高收益**的一行改动，但仍需实机验证不产生排序环 |
| 现状 `type = "required"` 用小写，AE2 自己用大写 `"REQUIRED"` | `[已核实·两文件对比]` | 解析是否大小写不敏感**本次未能从字节码确证**（`ModInfo`/`ModFileParser` 的 `javap -c` 在中文 locale 下输出不可靠）`[推测·需验证]`。因现状可加载、且 required 在"已装"场景下与 optional 行为一致，**建议不动**，只在实机做一次"删掉 AE2 后应报 missing dependency"的反向验证 |

### 3.3 唯一保留的"缺席"相关要求：**缺席时行为必须是"响亮失败"**

AE2 缺席时 FML 会在加载期直接报 missing dependency（`type="required"` 语义），这是**期望行为**，不是缺陷。需要保证的是：

- 存档层面不被破坏：AE2 被卸载后世界仍可加载，本模组的方块/物品按"未知内容安全降级"处理（`规划.txt` §386「数据增删不得坏档」）。这一点与"AE2 可选化"无关，属于存档迁移边界的通用要求。`[推测·需验证]`

---

## 4. §4 修正：无 ME 网格（非无 AE2）时的运行边界

### 4.1 判据

`规划.txt` 第 243 行：**「无 ME 网络时核心必须可运行，AE 联动负责"自动化与抽取升级"，不负责"能不能开机"」**。

拆成两句可测要求：

- **R-4a（输入侧）**：没接 ME 网格时，核心仍能被供给（玩家右键 / 相邻容器 / 掉落物）。
- **R-4b（输出侧）**：没接 ME 网格时，核心的产出**必须有去处**，而不是直接蒸发。

### 4.2 现状差距（只读审计结论）

`PowerCoreBlockEntity#tickServer` 的输出分支：

```java
double ae = out.aePerTick();
if (!hasCompatCard() && getMainNode().isActive()) {
    IGrid grid = getMainNode().getGrid();
    if (grid != null) { ...injectPower... }
}
// 未接网：不发、不存（核心不缓存 AE）。
```

`[已核实·PowerCoreBlockEntity L155–L166]`

| 要求 | 现状 | 判定 |
|---|---|---|
| R-4a 输入侧 | `feed()` 走玩家右键，完全不经 AE2 `[已核实·PowerCoreBlock.useItemOn + feed]` | ✅ 已满足 |
| R-4b 输出侧 | 未接网时 `aePerTick` 照算但**零输出、零缓存**、只体现在 GUI 的 `MODE_OFFLINE` `[已核实·PowerCoreMenu.CoreData#modeOf]` | ❌ **不满足**（"可运行"退化成"空转"） |
| R-4b 补充 | 装卡时反而连 AE 都不输出（§6.1） | ❌ 双重缺口 |

> **结论**：§4 真正要解决的是"**非 ME 输出汇（sink）**"。这在产品上等价于 `规划.txt` §218「**FE 兼容建议从"可选插件"提升为 1.0 必带**」——FE 不是少数派兼容，而是"无 ME 网格时核心仍能对外做功"的**唯一通用出口**。

### 4.3 输入侧退化：**不需要改代码**

`规划.txt` §296 要求"手动 / 容器 / AE 三种供给方式下，同吞吐同联系输出一致"。按 §2.2 的架构，三种方式只是"`pulled` 的来源不同"，注入同一条 `pendingUnits` 管道，因此：

- 玩家右键：现有 `feed()` 保留，但**语义要改为"把一个外部供给塞进抽采队列"**（或直接保留为独立供给源），不能再把 `pendingBufferUnits` 当自由缓冲（§2.4）。
- 相邻容器 / 掉落物：新增，见 §2.3。
- 无 ME 网格 → AE 供给源这一条自动跳过（`getMainNode().isActive() == false`），**其它三条照旧**。

### 4.4 输出侧选项（**列出取舍，不替用户拍板**，与 §8 D1 对应）

| 选项 | 做法 | 优点 | 代价 / 风险 | 与规划的关系 |
|---|---|---|---|---|
| **A. FE 缓冲 + `IEnergyStorage` 能力（不装卡也提供）** | 注册 `Capabilities.EnergyStorage.BLOCK`，provider 恒返回内部 `EnergyStorage`；`canExtract()=true`，`canReceive()=false` | 无网格时核心仍对外做功；与所有 FE 机器/管道天然兼容；`规划.txt` §218 已要求 1.0 必带 | 需要 FE 缓冲上限、`maxExtract` 速率、换算比三项配置；需 `invalidateCapabilities` 正确性 | ✅ 最贴合 §243 + §218 |
| **B. 装卡才提供 FE（现状 PLAN §5.7 设计）** | 卡 = FE 模式开关 | 保持"卡片=模式切换"的叙事，AE 直出与 FE 互斥，语义干净 | **无网格 + 无卡 = 零产出**，违反 §243；且卡片成为第二个"开机门槛" | ⚠️ 与 §243 冲突，除非默认发卡或开局可得 |
| **C. 内部缓冲 + GUI 显示（不对外导出）** | 仅累计 `feStored`，等玩家将来接 | 改动最小 | 毫无产出，玩家观感=bug；不满足"可运行" | ❌ 不建议 |
| **D. 掉落物 / 方块形式产出** | 产生物品实体或"能量结晶" | 完全无外部依赖 | 与"替代发电"定位冲突；性能与实体管理风险 | ❌ 不建议 |
| **E. A + B 组合**：FE 恒可用，卡改为"**强制 FE / 关闭 AE 直出**"的**互斥开关** | FE 是保底出口；卡是"我不想让 ME 网络吃这口电"的选择 | 同时满足 §243 与卡片叙事；无卡时 AE 直出优先（更符合"AE 增强"） | 需要明确的优先级规则：`有网格且无卡 → AE 直出`；`有网格且有卡 → FE`；`无网格 → 恒 FE` | ✅ **结构上最自洽，但属规则级变更** |

> 我的**倾向**是 E（结构最自洽），但按任务要求**不拍板**，请见 §8 D1。

### 4.5 面板「从 ME 调取材料」在无网格时的退化：**复用点已就位，零改动**

`Payments.pay(...)` 的通道顺序已经是「ME 优先、失败回退背包」：

```java
if (core != null && payFromMe(player, core, cost)) return true;   // 通道 1
return payFromInventory(player, cost);                            // 通道 2
```

`[已核实·Payments L50–L67]`

而 `payFromMe` 的第一道门就是离线判定：`if (!core.isOnline()) return false;` `[已核实·Payments L97–L99]`

**结论**：无 ME 网格时，`isOnline()==false` → 通道 1 立刻放弃 → 自动走通道 2 背包支付。**`Payments` 一行都不用改**。需要在文档/UI 上补的只是"提示语要分清楚是'网络里不够'还是'根本没接网'"（现有 `voidcore.msg.upgrade.insufficient` 文案已涵盖两者，`[已核实·lang zh_cn]`）。

---

## 5. 现有 AE2 耦合点风险审计（逐文件，只读）

### 5.1 耦合面总览（`grep appeng` 全量结果）

```
blockentity/PowerCoreBlockEntity.java : appeng.api.config.Actionable / appeng.api.networking.IGrid / appeng.blockentity.grid.AENetworkedBlockEntity
block/PowerCoreBlock.java             : appeng.block.AEBaseEntityBlock
registry/ModCapabilities.java         : appeng.api.AECapabilities
logic/Payments.java                   : appeng.api.config.Actionable / IGrid / security.IActionSource / stacks.AEItemKey / storage.MEStorage
```

`[已核实·grep 结果，共 11 处命中，含注释]`

**好消息（要明确肯定）**：以下类**零 AE2 依赖**，可在无 AE2 环境下编译与单测（`[已核实·grep 无命中]`）：

- `logic/CoreMath.java`（九步公式，纯函数）
- `logic/Upgrade.java` / `logic/UpgradeCost.java` / `logic/UpgradeTree.java`
- `logic/CoreLink.java`（DataComponent 值）
- `VoidCoreConfig.java`、`event/GenesisHandler.java`、`item/*`、`registry/ModBlocks|ModItems|ModMenus|ModDataComponents|ModCreativeTabs`
- `menu/PowerCoreMenu.java`、`client/PowerCoreScreen.java`

这一点很重要：**公式与升级树已经与 AE2 解耦**，未来若真需要"无 AE2 编译"（例如做独立测试工程），只需动 4 个文件。

### 5.2 逐条风险与处置建议（**只建议，不改代码**）

| # | 风险点 | 事实（已核实） | 风险等级 | 处置建议 |
|---|---|---|---|---|
| A1 | `PowerCoreBlockEntity extends AENetworkedBlockEntity` | `javap`：`AENetworkedBlockEntity extends AEBaseBlockEntity implements appeng.me.helpers.IGridConnectedBlockEntity`；`getMainNode()` 是 `final`；`loadAdditional` 是 `final`（可覆写的是 `loadTag`）`[已核实·javap]` | 低（硬依赖已确认） | 保留继承。**不要**尝试改为 `BlockEntity implements IGridConnectedBlockEntity`：需要自己管节点 create/destroy/首 tick/`scheduleInit`，且 `PLAN §6.1A` 的 NPE 教训说明收益为负 |
| A2 | `power_core` 方块 `extends AEBaseEntityBlock` | `javap`：`AEBaseEntityBlock<T extends AEBaseBlockEntity>` 提供 `setBlockEntity(...)`、`newBlockEntity`（内部 `blockEntityType.create` → 不调用 `setBlockEntity` 必 NPE）、`onRemove`/`getDrops`/`addAdditionalDrops` 链路 `[已核实·javap]` | 低 | 保留。注意 `setBlockEntity` 必须在 `FMLCommonSetupEvent` 里调（现状正确，`VoidCore L64–L70`）`[已核实]` |
| A3 | `ModCapabilities` 直接 import `AECapabilities` | `javap`：`AECapabilities.IN_WORLD_GRID_NODE_HOST` 类型为 `BlockCapability<IInWorldGridNodeHost, Void>` `[已核实]` | 中 → **已可降级** | **`PLAN §6.1D` 的 `[UNVERIFIED]`（AE2 是否已替我们注册）本轮获得证据**：`appeng/init/InitCapabilityProviders` 字节码里对 `IN_WORLD_GRID_NODE_HOST` 的 `registerBlockEntity` 调用只针对 AE2 自己的 BE 类型常量，**不存在通配注册** → 我们必须自己注册，且不会撞 "already registered" `[已核实·javap -c 字节码 L182/L191]`。建议在 `NOTES §5` 把这条 `[UNVERIFIED]` 结案 |
| A4 | `Payments` 直接 import `MEStorage` / `AEItemKey` | `MEStorage.extract/insert` 是 **default 方法**（非 abstract），`AEItemKey.of(ItemStack)` 静态可返回 `null` `[已核实·javap]` | 中 | 短期：不动。中期（若做 M2 供给端口）：把"取物"抽成 `ItemSource` 端口接口（`boolean canTake(ItemStack, int)` / `int take(...)`），`Payments` 只依赖端口。**列入 §8 D5** |
| A5 | `PLAN §6.1A` 记录的包名 **`appeng.blockentity.grid.IGridConnectedBlockEntity` 不存在** | `javap` 实测：该包下无此类；真实位置 `appeng.me.helpers.IGridConnectedBlockEntity` `[已核实·javap 两次]` | **中（文档级，会传染给后续 agent）** | 立即在 `PLAN §6.1A` 与 `NOTES §5` 更正包名。当前代码未 import 它（靠继承白拿），所以**编译不受影响**，但任何按 PLAN 抄写 `instanceof IGridConnectedBlockEntity` 的人都会编译失败 |
| A6 | `getMainNode().setFlags()` 空参调用 | `javap`：`setFlags(GridFlags...)` 是可变参数 → 空参合法 `[已核实]` | 无 | 无需处理。`PowerCoreBlockEntity L112` 的注释可以去掉"若编译失败则删除"的免责声明 |
| A7 | NBT 键空间 | 基类用 `"proxy"` 存节点；本项目用 `contact/ema/pending/waste/upg/card/fe`，无冲突 `[已核实·基类 setTagName("proxy") 见 PLAN + 本项目 NBT 键]` | 无 | 保留。§6 新增 FE 字段时应复用 `"fe"` 键做迁移 |
| A8 | `Params.fromConfig()` 每 tick 每核心调用 | `PowerCoreBlockEntity L132–L133` 每 tick `UpgradeTree.applyEffects(levels, VoidCoreConfig.Params.fromConfig())`，内含 10 次 `ModConfigSpec.getValue().get()` `[已核实·VoidCoreConfig L131–L143]` | 中（多核心场景线性的配置读放大） | 缓存 `Params`，在 `ModConfigEvent.Reloading/Loading` 时置脏；`ModConfigEvent` 存在且可用 `[已核实·FluxConfig L58–L73 用法]`。收益需实测 `[推测·需验证]` |
| A9 | **`pendingUnits` 语义与吞吐驱动冲突** | 见 §2.4（256 单位 ≈ 4.3 分钟尾流） | **高（规则级）** | 见 §8 D4。这不是 AE2 问题，但它是"吞吐驱动"落地的第一拦路虎 |
| A10 | `feed()` 返回 false 但方块层仍返回 `SUCCESS` | `PowerCoreBlock.useItemOn`：`if (!level.isClientSide() && core.feed(stack, player))` → 不论真假都 `return ItemInteractionResult.SUCCESS;` `[已核实·L77–L86]` | 低（UX） | 手持面板/兼容卡时会有"挥手但没反应"。建议 `feed` 返回 false 时改回 `PASS`/`TRY_WITH_EMPTY_HAND`，但注意别破坏 AE 基类的记忆卡交互（`PowerCoreBlock` 已对面板单独走 `super`）`[推测·需验证]` |
| A11 | `UpgradeTree` 占位成本用 `minecraft:flint` | `[已核实·L33]`，`NOTES §5` 明确"M1 内容占位" | 无 | M2 换真实材料，结构不变 |
| A12 | `ModBlockEntities` 用 `BlockEntityType.Builder.of(...).build(null)` | `[已核实]`；`null` 表示无 datafixer 类型 | 无 | 保留 |

### 5.3 一句话总评

**AE2 硬依赖下的真正风险不在"类加载"，而在三处语义债**：A9（缓冲语义违反吞吐驱动）、A5（PLAN 包名错误会传染）、A3 的结案收益（省掉后续反复排查）。**没有任何一处需要"架构重构"**。

---

## 6. FE 兼容卡安全实现 + 故障保护

### 6.1 现状复核（4 条既有事实，逐条复核 + 1 条补充发现）

| # | 既有审计事实 | 复核结论 | 证据 |
|---|---|---|---|
| F1 | `tickServer()` 里 `if (!hasCompatCard() && getMainNode().isActive())` → 装卡直接停止 AE 输出 | ✅ **属实** | `[已核实·PowerCoreBlockEntity L155–L166]` |
| F2 | `feStored` 只进 NBT、不参与计算 | ✅ **属实**（写入 `NBT_FE`、`loadTag` 读回、仅 `getFeStored()` 暴露；无任何 tick 写入点） | `[已核实·L79–L80, L288, L299, L330–L332]` |
| F3 | `ModCapabilities` 明确不注册 `Capabilities.EnergyStorage` | ✅ **属实**（只有 `IN_WORLD_GRID_NODE_HOST`，注释明说 FE 是 M2 的活） | `[已核实·ModCapabilities L24–L34]` |
| F4 | GUI 无卡槽、`quickMoveStack` 返回 `EMPTY` → 玩家无法装卡 | ✅ **属实**（`PowerCoreMenu` 无 `addSlot` 调用、`quickMoveStack` 直接 `return ItemStack.EMPTY`） | `[已核实·PowerCoreMenu L152–L156]` |
| **F5（补充）** | 装卡**唯一**可能路径 | `feed()` 显式拒收兼容卡；`useItemOn` 对面板走 `super`、对卡走 `feed`（返回 false，不消耗）；无 `ItemHandler` capability；无 `Slot` → **玩家路径全部封死**。现实可达路径只剩：`/data merge` 改 NBT、其它模组的 NBT 工具、或未来补 UI | `[已核实·feed L211–L215 / PowerCoreBlock L74–L88 / ModCapabilities]` |
| **F6（补充）** | `getModeName()` 与 `PowerCoreMenu.CoreData#modeOf` 在装卡时都返回 FE | 若 F5 被绕过，GUI 会显示"FE 缓冲"而实际零产出——**谎报状态比停产更糟** | `[已核实·PowerCoreBlockEntity L355–L360 / PowerCoreMenu L197–L202]` |

> **F5 的推论**：这个 bug 目前是**潜伏的**（legit play 打不到），但只要 M1.5/M2 加了卡槽（哪怕只加 `Slot` 不加 FE 实现），立刻变成"玩家装卡 = 核心报废"。所以**故障保护必须在加卡槽之前落地**，或与卡槽同批落地。

### 6.2 ① 完整实现路径（分 6 步，签名全部已核实）

**Step 1｜内部能量容器替换 `feStored` 字段**

```java
// 建议：单一真相源，用 NeoForge 现成实现，不再自己维护 int 字段
private final EnergyStorage feBuffer = new EnergyStorage(capacity, maxReceive /*=0*/, maxExtract);

// 签名 [已核实·javap NeoForge 21.1.249]
// new EnergyStorage(int capacity), (int,int), (int,int,int), (int,int,int,int)
//   → (capacity, maxReceive, maxExtract) 是 3 参构造
// IEnergyStorage 六个方法：receiveEnergy(int,boolean) / extractEnergy(int,boolean) /
//   getEnergyStored() / getMaxEnergyStored() / canExtract() / canReceive()
```

- `feBuffer` 与 `feStored` 同时存在会造成**双状态漂移**（NBT 存一份、容器存一份）。建议：**废弃 `feStored` 字段，NBT 键 `"fe"` 保留但改从 `feBuffer` 读写**（`EnergyStorage` 自身实现 `INBTSerializable<Tag>`，可直接 `serializeNBT(registries)` 落到 `"fe"`），从而存档向后兼容 `[已核实·EnergyStorage implements INBTSerializable<Tag>]`。

**Step 2｜每个 tick 的换算与注入（AE → FE）**

```
if (hasGrid && !hasCard)  → 走 AE 直出（现状）
else                      → fePerTick = round(aePerTick * fePerAe)
                            accepted = feBuffer.receiveEnergy(fePerTick, false)   // maxReceive 必须 > 0
                            wasteAccum += fePerTick - accepted                     // 缓冲满即浪费（与 §5.6 的 AE 余量同语义）
```

- ⚠️ 构造 `EnergyStorage(capacity, 0, maxExtract)` 会让 `receiveEnergy` 恒返回 0 → `maxReceive` **必须**给非 0（建议 = `maxExtract`，或单独配置）`[已核实·IEnergyStorage 语义 + EnergyStorage 三参构造]`。
- 换算默认值现状：`fePerAe = 2.0`、`feBufferCapacity = 100000` `[已核实·VoidCoreConfig L87–L92]`；**缺 `maxExtract`（FE/t 导出速率）配置**，§6.4 补。

**Step 3｜能力注册（provider 按状态返回 null）**

```java
// ModCapabilities.register(...) 内追加
event.registerBlockEntity(
    Capabilities.EnergyStorage.BLOCK,
    ModBlockEntities.POWER_CORE.get(),
    (be, side) -> be.isFeModeActive() ? be.getFeBuffer() : null);   // 现成签名 [已核实·javap]
```

- `isFeModeActive()` 建议 = `hasCompatCard()` **或** §8 D1 裁决后的"无网格恒 FE"。
- 返回 `null` 表示"此刻不提供"，与 Flux 的 `TileFluxPoint.getEnergyCapability` 同构 `[已核实·Flux 源码]`。

**Step 4｜卡槽 UI（含客户端对称构造）**

现状 `PowerCoreMenu` 的客户端构造 `(int, Inventory, FriendlyByteBuf)` 里 `core == null` `[已核实·L65–L67]`，因此**不能**在客户端直接 `new SlotItemHandler(be.getCardHandler(), ...)`。建议：

- 抽一个极薄的 `CardSlotContainer implements Container`（1 槽）包住 `ItemStackHandler`；
- 服务端用真实 `ItemStackHandler` 支撑，客户端用 `SimpleContainer(1)` 占位（vanilla `AbstractContainerMenu#broadcastChanges` 按槽位索引同步内容，不关心后备容器实现）`[推测·需验证]`；
- `menu.addSlot(new Slot(cardContainer, 0, x, y))`，`Slot#mayPlace` 限定 `voidcore:void_compat_card`；
- `quickMoveStack` 实现双向 shift-click（玩家背包 ⇄ 卡槽），当前返回 `EMPTY` 需替换 `[已核实·现状]`；
- 破坏时掉落已由 `addAdditionalDrops` 处理 `[已核实·PowerCoreBlockEntity L261–L269]`，行为是否真的生效依赖 `AEBaseEntityBlock#onRemove` 调用链，**实机未验收过** `[推测·需验证]`。

**Step 5｜`invalidateCapabilities` 时机矩阵（这是 F1 类 bug 的解药）**

| 触发 | 必须先做 | 依据 |
|---|---|---|
| 卡插入 / 拔出 | `setChanged()` → `invalidateCapabilities()` → `markForUpdate()`；若模式变化影响 FE 可见性还需 `setChanged()` 落盘 | 现状 `onCardChanged()` 已有这三步 `[已核实·L236–L242]` |
| 网格上线 / 下线（`isActive()` 翻转） | 同样要 `invalidateCapabilities()`（因为 provider 的返回值依赖网格状态） | **现状缺失**：`tickServer` 里没有对 `isActive()` 翻转的检测，`attached` 状态变化时邻居缓存不会失效 `[已核实·L155–L166 无相关处理]` |
| 配置热重载改变 `feBufferCapacity` | 重建/扩容容器 + `invalidateCapabilities()` | `[推测·需验证]` |
| 方块被移除 | 基类 `setRemoved` 负责节点销毁；能力缓存由 chunk 卸载自然失效 | `[已核实·AENetworkedBlockEntity#setRemoved 存在]` |

`invalidateCapabilities()` 的最终实现已被我读到源码：`IBlockEntityExtension#invalidateCapabilities()` → `level.invalidateCapabilities(be.getBlockPos())`，且 `Level implements ILevelExtension` `[已核实·NeoForge 21.1.249 sources jar 全文 + javap Level 类声明]`。→ **`PLAN §6.5` 里 "`[UNVERIFIED 具体重载]`" 可以结案：无参 `be.invalidateCapabilities()` 可用，无需自己拼 `level.invalidateCapabilities(pos)`。**

**Step 6｜验收点（写进实施单）**

- 装卡 → 邻居 FE 机器能在下一 tick 看到能力（验证 invalidate 生效）。
- 卸卡 → 邻居拿到的能力变 `null`，且**不再**泵入。
- 缓冲满 → `wasteAccum` 增长、`aePerTick` 不虚高。
- 无网格 + 装卡 → 仍能产出 FE（这是 `规划.txt` §243 的最硬验收）。

### 6.3 ② 完整实现之前的故障保护（三选一，**推荐 A**）

| 选项 | 做法 | 改动面 | 优点 | 缺点 |
|---|---|---|---|---|
| **A（推荐）** | 把 `hasCompatCard()` 从**输出分支**里摘掉：`if (getMainNode().isActive()) { ...injectPower... }`；FE 缓冲注入在容器未实现前直接不写（卡存在也不改变任何结算）。同时 `getModeName()`/`CoreData#modeOf` 凡 `hasCompatCard()` 为真且 FE 未实装时返回 `MODE_AE`/`MODE_OFFLINE`，不再报 FE。 | **1 个条件 + 2 个显示映射**（约 5 行） | 卡**永远不会**导致停产；行为退化为"卡暂时无效果"，与"未实装"事实一致；无新状态、无新字段、无迁移 | 玩家装了卡却看不到任何变化（需 tooltip 说明，见下） |
| B | 让卡**装不进**核心：`feed()` 已拒收 + 不加槽位 + 不给 `ItemHandler` capability | 0 行（现状即 B） | 零风险 | **F4 已是现状**；一旦将来加 UI 就会失效；且无法阻止 `/data merge` / 其它模组塞 NBT |
| C | 显式提示"FE 输出尚未实装"（tooltip + 装卡时聊天提示 + GUI 文案） | tooltip 1 行 lang + 装卡回调 1 条消息 | 玩家知情 | **单独用不安全**：卡仍会切断 AE 输出，玩家看到"FE 未实装"但核心已经停产，观感更差 |

**推荐：A 为主 + C 的文案为辅（组合 A+C）**。理由（三条）：

1. **A 直接消除"核心静默停产"这一最严重故障**，而这是唯一会让玩家认为"模组坏了"的后果。
2. **A 是唯一能覆盖 F5 全部绕过路径的方案**（NBT 注入、未来 UI、其它模组能力注入）；B 只靠"路径不存在"，是**安全假象**。
3. **A 的改动量与 C 相当（都是几行），但收益从"提示"升级为"消除"**。C 单独使用时甚至让故障更显性。

配套文案（建议）：
- `item.voidcore.void_compat_card.tooltip` 改为「装入发电核心后，输出由 AE 转为 FE（**该功能尚未实装，暂不影响输出**）」；
- 或干脆在 `规划.txt §218`「FE 是 1.0 必带」兑现之前，把卡从创造标签页/配方中暂时移除 `[推测·需验证 是否影响 M1 验收]`。

### 6.4 ③ 换算比 / 缓冲上限 / 导出速率 的配置项设计

现状已有两项 `[已核实·VoidCoreConfig L86–L93]`，**缺两项**：

| 键 | 现状 | 建议 | 理由 |
|---|---|---|---|
| `economy.fePerAe` | `2.0`，范围 `[0.01, 100]` | 保留 | 换算比必须是作者可调（`规划.txt` §350「输出：FE 开关与映射」） |
| `economy.feBufferCapacity` | `100000`，范围 `[0, MAX_INT]` | 保留；`0` 语义明确定义为"**禁用 FE 输出**" | 与 `规划.txt` §406「关闭 FE → 主流程仍完整」对应：`0` 必须是合法关闭值，不能崩 |
| `economy.feMaxExtractPerTick` | **缺失** | 新增，默认建议 `1024`（≈ 51200 FE/s），范围 `[0, MAX_INT]` | `EnergyStorage(capacity, maxReceive, maxExtract)` 必须显式给速率，否则导出速率等于容量（一次性倾泻），FE 管道会瞬间被灌满 `[已核实·三参构造]` |
| `economy.feMaxReceivePerTick` | **缺失** | 新增，默认 = `feMaxExtractPerTick`（或独立 `0` = 恒不收外部电） | `EnergyStorage` 的 `receiveEnergy` 是"**内部注入**"通道，被 `maxReceive` 夹取；给 `0` 会导致核心永远攒不到电（§6.2 Step 2 的坑）。**建议显式配成非 0** |
| `economy.feEnabled`（可选） | — | 布尔开关，默认 `true` | `规划.txt` §406 要求"关闭 FE"可验收；`容量=0` 能表达但不够显式 `[推测·需验证 是否重复]` |

> 数值一律标 `[推测·需验证]`：按 `规划.txt` §306「框架不冻结，不铺内容」，本报告只给键位与语义，不给最终数值。

### 6.5 一个必须先说清的语义问题（供 D1 参考）

`PLAN §5.7` 写的是"装卡 = 输出模式**切换**为 FE，`injectPower` 不再调用"——这是"**互斥双模**"。而 `规划.txt` §243 + §218 要求"无 ME 网格时核心必须可运行 + FE 是 1.0 必带"。二者叠加会产生一个歧义：

- 若 FE **只在装卡时**可用 → 无网格且无卡 = 零产出（违反 §243）。
- 若 FE **恒可用** → 卡的意义退化为"拒绝 AE 直出"的开关（仍自洽，但 `PLAN §5.7` 的描述要改写）。

**这个歧义不是实现细节，是产品规则**，必须由用户裁决（§8 D1）。

---

## 7. 改造工作量估算与风险（分阶段，不实施）

### 7.1 分阶段工作量

| 阶段 | 内容 | 触及文件（估算） | 估算工时 | 风险 | 门禁 |
|---|---|---|---|---|---|
| **P0-a 故障保护** | §6.3 组合 A+C：摘输出闸门 + 显示映射 + tooltip | `PowerCoreBlockEntity`、`PowerCoreMenu`、`zh_cn/en_us` | 0.5 人日 | 低（行为退化为"卡无效果"） | 不改变任何数值，可直接验 |
| **P0-b 缓冲语义** | §2.4 `pendingUnits` 上限收缩 + `feed()` 语义对齐 | `PowerCoreBlockEntity`、`VoidCoreConfig`、`NOTES` 不变式 | 1 人日 | **中（改变手感，规则级）** | 需用户先裁 D4 |
| **P1-a 需求驱动抽采骨架** | §2.2 `debt` 累加器 + `want` 计算 + 供给源端口接口（无任何具体源） | 新增 `logic/supply/`、`VoidCoreConfig` | 2 人日 | 中（与现有 `pendingUnits` 字段语义交叠，需成对改） | 通关"灌不爆"静态推演 |
| **P1-b 容器 + 掉落物供给源** | §2.3 前两行 | `logic/supply/*`、`PowerCoreBlockEntity` | 2 人日 | 中（能力缓存/邻居失效） | 需实机 |
| **P1-c 无网格输出（FE 保底）** | §4.4 选项落地 + §6.2 Step 1/2/3/5 | `PowerCoreBlockEntity`、`ModCapabilities`、`VoidCoreConfig` | 2–3 人日 | 中（`invalidateCapabilities` 全时机） | 需用户裁 D1；需实机双人测试 |
| **P2-a AE 抽取供给源** | §2.5 窄范围 SIMULATE 轮询 | `logic/supply/AeSupply`（唯一新增 AE2 耦合点） | 1–2 人日 | 中（易误挂 watcher） | 代码评审必查"无 `IStorageWatcherNode`" |
| **P2-b FE 卡完整化** | §6.2 Step 4 卡槽 UI + `quickMoveStack` | `PowerCoreMenu`、`PowerCoreScreen`、`PowerCoreBlockEntity` | 2 人日 | 中（客户端对称构造） | 需 D5 裁决 |
| **P3 杂项** | A8 配置缓存、A10 `SUCCESS` → `PASS`、A5 文档更正 | `VoidCoreConfig`、`PowerCoreBlock`、`PLAN`/`NOTES` | 1 人日 | 低 | 可随时插入 |

合计（不含 P3）：**约 11–13 人日**。`[推测·需验证]`

### 7.2 风险清单（按"会不会毁档 / 会不会静默错误"排序）

| 等级 | 风险 | 触发条件 | 缓解 |
|---|---|---|---|
| **高** | FE 卡切断 AE 输出且 GUI 谎报（F1+F6） | 任何人塞进一张卡 | §6.3-A（P0-a） |
| **高** | `pendingUnits` 256 造成 4.3 分钟尾流，违反"供给耗尽平滑下降" | 玩家右键/漏斗塞满 | §2.4（P0-b，需裁 D4） |
| **高** | 给 `EnergyStorage` 传 `maxReceive=0` → 核心永远攒不到 FE | 实现时照抄 `(capacity, 0, rate)` | §6.2 Step 2 显式警示；配 `feMaxReceivePerTick` |
| 中 | 误注册 `IStorageWatcherNode` | "想感知网络变化"的直觉 | §2.5-1；评审红线 |
| 中 | `invalidateCapabilities` 漏时机（网格上线/下线） | 只在 `onCardChanged` 里调 | §6.2 Step 5 矩阵 |
| 中 | 每 tick 每核心读 10 次配置 | 多核心 + 大整合包 | A8 缓存 + `ModConfigEvent` |
| 中 | 掉落物/容器每 tick 扫描 | 默认值照抄"每 tick" | §2.3 频率列 |
| 低 | 按 `PLAN §6.1A` 抄写错误包名 | 后续 agent 照文档写 `instanceof` | A5 文档更正 |
| 低 | `feed()` false 仍返回 `SUCCESS` | 手持面板/卡的交互手感 | A10 |

### 7.3 明确**不建议**做的事（防跑偏）

1. ❌ 不要为了"无 AE2"做类加载隔离 / `ModList` 判空体系（§3.1）。
2. ❌ 不要把 `PowerCoreBlockEntity` 改成"普通 BlockEntity + 手写 grid node"（A1）。
3. ❌ 不要引入 `IGridTickable` + `TickingRequest` 替换现有 `BlockEntityTicker`（`PLAN §6.2` 已论证过，M1.5 无新增理由）。
4. ❌ 不要为 FE 输出主动"推送"到相邻方块（`PLAN §5.7` 决策仍成立：让玩家自己抽）。
5. ❌ 不要在 `MEStorage.extract` 里传 `Integer.MAX_VALUE`（`MEStorage` 忽略堆叠上限）。

---

## 8. 待用户决策的技术选项

> 每项已标注我的倾向与理由，但**全部未实施**，等待裁决。

| ID | 议题 | 选项 | 我的倾向 | 影响面 |
|---|---|---|---|---|
| **D0** | §0.0 的前提修正（AE2 必装、"AE 是增强"= 可从网络抽物、"无门槛"指无 ME 网格）是否确认？ | 确认 / 我理解仍有偏差（请说明） | **确认**（依据 2026-11-25 用户口头裁决 + `规划.txt` L243 文本） | 决定 §3/§4 是否作废 |
| **D1** | 无 ME 网格时的输出汇 | A 纯 FE 保底 / B 装卡才有 FE（`PLAN §5.7` 原设计）/ C 仅内部缓冲 / D 掉落物 / **E = A+B 组合（FE 恒可用，卡改为"拒绝 AE 直出"开关）** | **E**：同时满足 `规划.txt` §243（无网格可运行）与 §218（FE 1.0 必带） | 很广：决定 §4.4、§6 全部、`PLAN §5.7` 是否改写 |
| **D2** | 抽取调度节奏的默认形态 | 每 tick 固定取 1 件 / **debt 累加器 + 批量（§2.2）** / 固定间隔批量 | **debt 累加器**：唯一能同时表达 `B=0.05/tick` 与 `B=50/tick` 的模型 | §2.2、`CoreMath` 入参语义 |
| **D3** | 供给源白名单与解锁顺序 | 容器默认开 / **容器默认开，AE 为"抽取升级"解锁项** / 玩家背包是否允许自动抽 | **容器默认开 + AE 作为升级项**（对应 `规划.txt` §283 中期"接 AE/容器供料"）；**玩家背包不自动抽** | §2.3、`UpgradeTree` 是否需要新节点 |
| **D4** | `pendingUnits` 上限语义 | 保留 256（现状）/ **收紧到单周期批量，`pendingBufferUnits` 降级为调试上限** | **收紧**：否则"供给耗尽平滑下降"（§294）无法通过 | **规则级，改变手感**；`VoidCoreConfig` 键语义 |
| **D5** | FE 卡故障保护选型 | **A（摘输出闸门）+ C（文案）** / B（现状"装不进"）/ C 单独 | **A+C**，理由见 §6.3 三条 | `PowerCoreBlockEntity` 5 行 + lang |
| **D6** | FE 经济配置是否新增 `feMaxExtractPerTick` / `feMaxReceivePerTick` / `feEnabled` | 只加 extract / 加 extract+receive / 三个都加 | **加 extract + receive**（同一坑的两面），`feEnabled` 用 `feBufferCapacity=0` 表达即可 | `VoidCoreConfig`、作者文档 |
| **D7** | 是否现在把 `Payments` 的 AE2 依赖抽成端口接口 | 现在抽 / 等 M2 / 永不抽 | **等 M2**：当前 `Payments` 逻辑已验证、无缺席场景，抽接口是纯增熵 | `logic/Payments` 是否改动 |
| **D8**（附加） | 是否把 `ae2` 依赖加 `ordering="AFTER"` 并做一次"删 AE2 应报 missing dependency"的反向验证 | 是 / 否 | **是**（低风险、消掉一个 `[推测]`） | `neoforge.mods.toml` 一行 |

---

## 附录 A：本报告的证据清单（可复核命令）

| 证据 | 获取方式 |
|---|---|
| AE2 19.2.20 API 签名 | `javap -classpath X:\AI\AI对话\我的世界模组开发\_artifacts\appliedenergistics2-19.2.20.jar <类名>`（JDK21：`C:\Users\X3259\.jdks\jdk-21.0.13.1+2\bin\javap.exe`） |
| AE2 能力注册字节码（A3 结案） | `javap -c -p -classpath <ae2 jar> appeng.init.InitCapabilityProviders` |
| AE2 自身 mods.toml | 解压 `<ae2 jar>!META-INF/neoforge.mods.toml` |
| NeoForge 21.1.249 API | `javap` 于 `...\caches\modules-2\files-2.1\net.neoforged\neoforge\21.1.249\...-universal.jar`；源码于同目录 `-sources.jar`（`IBlockEntityExtension.java` 全文已读） |
| MC 1.21.1 类声明（`Level implements ILevelExtension`） | `javap` 于 `...\caches\neoformruntime\intermediate_results\compiledWithNeoForge_*.jar` |
| FML 依赖枚举 | `javap` 于 `...\net.neoforged.fancymodloader\loader\4.0.44\loader-4.0.44.jar` |
| Flux-Networks 机制 | 直接读 `参考模组\Flux-Networks\src\main\java` 下 `api/device|energy`、`common/device`、`common/connection`、`common/util/EnergyUtils.java`、`register/EventHandler.java`（分支 `1.21` @ `ea8b6e0`） |
| 本项目现状 | `grep`/`read` 于 `void-core\src\main\java`（未修改） |

## 附录 B：本报告**未**做的事（防误读）

- ❌ 未修改任何 `src/` 文件、`build.gradle`、`gradle.properties`、资源文件。
- ❌ 未执行 `mc_gradle` 构建（本任务是研究，不产出可编译改动）。
- ❌ 未进游戏验证（所有"实机行为"一律标 `[推测·需验证]`）。
- ❌ 未替用户裁决 §8 的任何一项。
