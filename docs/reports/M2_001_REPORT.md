# M2_001_REPORT.md — M2-001 实装交付报告

> **时效：D 历史快照** · 交付 2026-11-27 · 复核 2026-12-06
>
> 🔴 **勿作为现状依据**。M2-001 交付至今代码已全面重构（该类已删除或改写）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> 2026-11-27 · 对应负责人授权书 M2-001
> 本文按授权书第八节「最终交付报告」的九项要求逐条作答。

> ## ⚠️ 部分内容已过期（2026-11-28）
>
> 本文提到的**分面 I/O 配置**（SideMode、面按钮、DATA_SIDE_0、六个面的输入/输出切换）
> **已从代码中删除**。现行设计是固定的「顶面输入、其余五面输出 FE」，
> 见 `docs/design/ARCH_DECISIONS.md` 的 **AD-13**。
>
> 另外**升级入口**已从核心 GUI 迁往独立的「虚空升级终端」（AD-12）。
>
> 本文其余内容（AE2 源码取证、能量核算、槽位配方等）仍然有效。

---

## 一、Git 提交

| 阶段 | Commit | 内容 |
| --- | --- | --- |
| A（前半） | `68d8fe7` | 删 `pendingUnits`、输入槽容量模型、AD-0 修复、配置整数化 |
| A（后半） | `f60557b` | `ae_extract` 节点、AE 抽取、统一额度阶梯、GUI 可达性 |
| B | `5db3bb2` | FE 输出、单一能量源核算、往返取整 |
| C1 | `414146e` | 六面配置、按面 capability、只进门面 |
| C2 | `041dbd7` | 流体/化学品输入、Mekanism 类隔离 + 构建期校验 |
| D | `089c0c5` | 38 条单元测试、NaN 存档修复、配置自检 |

工作区干净（0 未提交）。无远程推送。

---

## 二、实际修改的文件

**主代码 31 文件 / 4,030 行**（M1 结束时 24 文件 / 2,229 行）。
**测试 1 文件 / 507 行**（此前为零）。

新增文件：

| 文件 | 作用 |
| --- | --- |
| `logic/SideMode.java` | 六面 I/O 模式枚举 |
| `blockentity/FeEnergyHandler.java` | `IEnergyStorage` 输出实现（硬禁输入） |
| `blockentity/FluidInputHandler.java` | `IFluidHandler` 只进不出 |
| `blockentity/ChemicalInputPort.java` | 化学品中立端口（零 Mekanism 类型） |
| `compat/mekanism/MekanismCompat.java` | 唯一门面，签名零 Mekanism 类型 |
| `compat/mekanism/MekanismCapabilityRegistrar.java` | 真正的 capability 注册 |
| `compat/mekanism/MekanismChemicalHandler.java` | `IChemicalHandler` 实现 |
| `src/test/.../CoreMathTest.java` | 38 条 JUnit 5 测试 |

`build.gradle`：加 `modmaven.dev` 仓库、`compileOnly mekanism`、JUnit 5、隔离校验挂载。

---

## 三、实现的行为

### 3.1 物品输入与吞噬（AD-3）

- 核心暴露 `IItemHandler`，**槽容量 = 吞吐上限**（`getSlotLimit` 返回 `max(1, floor(throughput))`）。
- 管道/漏斗主动推入；塞满即拒收（`insertItem` 返回剩余量）。
- 每 tick 吞掉 `min(吞吐, 槽内)`，**物品永久消失**。
- **`pendingUnits` 完全删除**，全仓 grep 命中 0。
- 初始吞吐 **1 个/tick = 20 个/秒**；`bandwidthBase`/`bandwidthPerLevel` 均为 1.0。

### 3.2 两条供给路径 + 统一额度

```
throughput = floor(bandwidth(params, bandwidthLevel))

fromItems    = consumeFromInputSlot(throughput)          // ≤ throughput
afterItems   = throughput - fromItems
fromFluid    = consumeFromFluid(afterItems)              // ≤ afterItems
afterFluid   = afterItems - fromFluid
fromChemical = consumeFromChemical(afterFluid)           // ≤ afterFluid
afterChem    = afterFluid - fromChemical
fromAe       = extractFromAe(afterChem)                  // ≤ afterChem
consumed     = fromItems + fromFluid + fromChemical + fromAe
```

**归纳保证**：`consumed ≤ throughput` 恒成立。四条供给路径共享同一份额度，不会各自占满。

**`ae_extract` 未解锁时**：`extractFromAe` 首行即返回 0，即使接了网也不抽取。
**解锁后**：`MEStorage.extract` 走 SIMULATE 探测 → MODULATE 真扣，用 `IActionSource.ofMachine(this)`。

### 3.3 能量输出（AD-0 / AD-2 / AD-2b / AD-4）

| 插卡 | 有网格 | 行为 |
| --- | --- | --- |
| 否 | 是 | `injectPower(ae, MODULATE)`，余量计 `waste` |
| **是** | 任意 | **FE 入缓冲**（`ae × fePerAe`），AE 输出归零 |
| 否 | 否 | 不输出（Q-c） |

- **AD-0 已修**：门禁从 `isActive()` 改为 `getGrid() != null`。空网络现在能被点火。
- FE capability **恒返回 handler**（不按插卡返回 null），卡状态在 `canExtract()` 内部判断 —— 避免邻居缓存 `null` 导致「插卡后要等一会儿」。
- `feStored` 用 `double` 内部精度，只在 `int` 接口处 `floor`。

### 3.4 能量核算（AD-4c）

- **单一能量源**：`aePerTick` 每 tick 只流向一个分支，`if/else` 互斥且穷尽。
- `injectPower` 全文件仅一处调用，受 `!hasCompatCard()` 保护。
- **往返取整** `roundTripClamp` 带 `+1e-9` 容差（防 `2.9999999999999996` 被 floor 白扣 1 FE）。
- `simulate=true` 时唯一写点被 `if (!simulate)` 挡住。
- **硬禁输入**：`receiveEnergy` 恒 0、`canReceive` 恒 false、不注册任何能量输入 capability。

### 3.5 分面配置（AD-5）

- `SideMode[]` 按 `Direction.ordinal()` 索引（`DOWN, UP, NORTH, SOUTH, WEST, EAST`）。
- capability 按面过滤；`side == null` 返回 null。
- 切换后 `level.invalidateCapabilities(pos)` 刷新邻居缓存。
- **输入面只进不出**：capability 返回的是 `extractItem` 恒空的转发包装，防止管道把燃料抽回去。

### 3.6 资源解锁（AD-6 / AD-7）

- 三层：物品（默认）→ 流体（`fluid_input`）→ 化学品（`chemical_input`）。
- **Mekanism 缺失时**：化学品节点在 GUI 中隐藏，capability 不注册，其余功能正常。
- **零电力输入**（硬红线，见 3.4）。

---

## 四、官方源码依据

| 结论 | 来源 | 性质 |
| --- | --- | --- |
| 振动室注入前只判 `grid != null` | `VibrationChamberBlockEntity.java:247-261` | 官方源码直接证实 |
| `publicHasPower` 需 `extractAEPower(0.1, SIMULATE) > 0` | `EnergyService.java:243-263` | 官方源码直接证实 |
| `MEStorage.extract` 忽略堆叠上限 | `MEStorage.java:86` | 官方源码直接证实 |
| `getCachedInventory()` 性能优于 `getAvailableStacks()` | `IStorageService.java` javadoc | 官方源码直接证实 |
| `IActionSource.ofMachine` 成立（BE 实现 `IActionHost`） | `IGridConnectedBlockEntity.java:99-101` | 官方源码 + 编译验证 |
| `Capabilities.CHEMICAL` 是 Mekanism 自定义 | `mekanism/common/capabilities/Capabilities.java:59` | 官方源码直接证实 |
| `IChemicalHandler` 7 个方法签名 | `mekanism/api/chemical/IChemicalHandler.java` | 官方源码直接证实 |
| `IEnergyStorage` 6 个方法 | NeoForge 21.1.249 jar | 编译通过 |
| `Math.max(0.0, NaN) == NaN` | JDK 实测（写了探针程序） | 实测 |
| `ForwardingItemHandler` 存在 | NeoForge jar | 编译通过 |

**未使用反编译作为首要手段**；javap 仅用于最后的签名核验。

---

## 五、测试

### 5.1 单元测试（38 条，全部通过）

```
CoreMathTest > 1. bandwidth() 带宽计算               4 条 PASSED
CoreMathTest > 2. clamp01() 边界                     4 条 PASSED
CoreMathTest > 3. tick() 联系度增长                  8 条 PASSED
CoreMathTest > 4. tick() 联系度夹取                  5 条 PASSED
CoreMathTest > 5. tick() AE 输出曲线                 6 条 PASSED
CoreMathTest > 6. tick() 输出升级倍率                4 条 PASSED
CoreMathTest > 7. tick() 确定性                      4 条 PASSED
CoreMathTest > 8. NaN 边界                           2 条 PASSED
```
`BUILD SUCCESSFUL in 4s`，`failures=0 errors=0 skipped=0`。

### 5.2 构建期校验

```
ISOLATION scanned=40 violations=0
ISOLATION OK: no mekanism reference outside compat/mekanism
```
已挂到 `check`，每次 `build` 自动跑。

### 5.3 服务端冒烟

```
Mod List: Applied Energistics 2 19.2.20 / GuideME 21.1.1 / Void Core 0.1.0
Loaded 1784 recipes
Done (4.572s)! For help, type "help"
```
无本模组异常。

---

## 六、游戏内实测步骤

**尚未执行**（本轮只到 runServer）。建议按 `docs/reports/VERIFICATION.md` 的快速冒烟路径走，重点：

1. 摆基岩+6材料+黑曜石，左键 → 得虚空核心
2. 放发电核心，配置一个 INPUT 面接漏斗+箱子
3. 观察箱子每 tick 匀速减少、核心 GUI 联系度上升
4. 接 AE 线缆 + 能量元件 → **验证 AD-0（空网络能否点火）**
5. 升级 `ae_extract` → 拆掉漏斗，确认仍能从网络抽取
6. 插 FE 卡（当前无卡槽 UI）→ 验证 AE 停、FE 可被邻接设备抽取
7. 退出重进 → 验证 NBT（含 `sides`、`input`、`fe`、`upg`）

---

## 七、尚未验证的行为

| # | 项 | 风险 | 建议 |
| --- | --- | --- | --- |
| 1 | **AE 接网实际发电** | 高 | AD-0 修复需要实机确认；`injectPower` 在空网络的返回值行为已读源码但未跑 |
| 2 | **Mekanism 化学品全链路** | 中 | 无 Mekanism 运行环境；签名来自源码，但 `setChemicalInTank` 夹取语义未验证 |
| 3 | **GUI 6 行布局视觉** | 中 | 纯几何推算，`ROW_STEP=14` 需实机看 |
| 4 | **`fromInput + fromAe <= throughput` 的 tick 级实测** | 中 | 目前是代码级归纳证明，非运行时观测 |
| 5 | **Fluid/Chemical 吞吐结算** | 中 | 同上，阶梯逻辑未跑过 |
| 6 | **卡槽 UI 不存在** | 高 | 玩家目前无法插 FE 卡 → FE 输出实际不可达 |

---

## 八、未完成的 TODO / 占位 / 兼容风险

### 8.1 已知功能缺口

| # | 缺口 | 影响 |
| --- | --- | --- |
| 1 | **FE 卡无插入 UI** | FE 输出整条链不可达（代码完备，玩家用不到） |
| 2 | **原理文本未显示** | `principleKey()` 仍零调用；原构想要求「每点一级旁边一段文本」 |
| 3 | `rich_fuel` 标签加成未接入 | 三个常量保留未用（数值阶段处理） |
| 4 | 流体/化学品槽不落盘 | 破坏方块最多丢 1 tick 的量 |
| 5 | `ae_extract` 等节点成本是占位 `flint×1` | 数值阶段替换 |

### 8.2 兼容风险

| # | 风险 | 说明 |
| --- | --- | --- |
| 1 | `Capabilities.CHEMICAL` 静态初始化时序 | 已加 `ordering="AFTER"`，但若 Mekanism 初始化晚于我们的 `RegisterCapabilitiesEvent`，可能 NPE |
| 2 | **`gradle.properties` 的 `file.encoding=GBK`** | 环境适配，不是降低标准（源码仍 UTF-8）；换到非中文 Windows 时可能需要改回 |
| 3 | 旧配置文件不会自动升级默认值 | NeoForge 只补缺失键；已加启动自检警告 |

### 8.3 AD-0 的正确性边界

修复后 `isActive()` 不再门禁注入，但 **`isOnline()` 仍基于 `getGrid() != null`**。
这意味着 GUI 显示「在线」只代表**接上了网格**，不代表**网络有电** —— 符合负责人要求（4.5 节「不要误将 Grid 存在等同于网络已供电」）。

---

## 九、结论

**从「可启动的框架骨架」到「核心机制可工作的版本」：**

| 维度 | M1 结束 | M2-001 结束 |
| --- | --- | --- |
| 物品输入 | 右键喂 1 个（内部缓冲可挂机） | 管道推送 + 容量限制，**灌不爆** |
| AE 联动 | 硬依赖但不抽取物品 | `ae_extract` 节点解锁后主动抽取 |
| 能量输出 | 只在有网时注入 | **AD-0 修复**，FE/AE 互斥切换，单一能量源 |
| 分面配置 | 无 | 六面独立 I/O |
| 资源类型 | 仅物品 | 物品/流体/化学品三层 |
| 测试 | 0 | **38 条** + 隔离校验 |

**核心机制已全部落地，但有 6 项未经实机验证。** 最关键的两个遗留：**FE 卡无插入 UI**（功能不可达）、**AE 接网发电未实测**（AD-0 修复的有效性待确认）。
