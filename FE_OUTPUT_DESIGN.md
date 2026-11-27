# FE_OUTPUT_DESIGN.md — FE 输出设计（AD-2b 裁决后）

> M1.5-004 · 2026-11-27
> **性质：设计文档，不含代码改动**（`src/` diff = 0，已核验）。
> 依据：项目负责人裁决（AD-1/AD-2/AD-4/AD-2b）+ Flux Networks 与 Mekanism 官方源码。
> **方法遵循**：先读准确版本官方源码 → 再查 API 文档 → 再追调用链 → 最后才反编译。

---

## 0. 裁决汇总

| # | 裁决 | 结论 |
| --- | --- | --- |
| AD-1 | AE2 依赖 | **AE2 必须安装**，保持 `type="required"` |
| AD-2 | 无 ME 网格时 | 核心**独立工作**，可输出到其他储能 |
| **AD-2b** | 输出方式 | **暴露接口**（实现 `IEnergyStorage` capability，等别人来抽），**不主动推送** |
| AD-4 | FE 卡定位 | **输出类型解锁卡**：不插卡→AE；插卡→FE（切换，非并行） |
| AD-4c | 能量核算 | 单一能量源 + 往返取整防造电 |
| **Q-a** | FE 池形态 | **有内部缓冲**（复用 `economy.feBufferCapacity`） |
| **Q-b** | `fePerAe` 默认 | **2.0**（保持现状） |
| **Q-c** | 未插卡且未接网 | **不输出**（负责人原话：「既然元件只存在于网络，那没网络就不输出」） |

---

## 1. Flux Networks 如何把电送进外部电网（官方源码实证）

### 1.1 架构：Plug 拉取 / Point 推送

`参考模组/Flux-Networks/`（分支 `1.21`，commit `ea8b6e0`，MC 1.21.1 / NeoForge 21.1.64）。

| 角色 | 类 | 方向 |
| --- | --- | --- |
| **Plug** | `FluxPlugHandler` | 外部 → 网络（拉取） |
| **Point** | `FluxPointHandler` | 网络 → 外部（推送） |

**`FluxPointHandler.java`（全文 43 行）关键逻辑**：

```java
@Override
public void onCycleStart() {
    super.onCycleStart();
    mDesired = sendToConsumers(getLimit(), true);      // ← SIMULATE
}

@Override
public void onCycleEnd() {
    mBuffer += mChange = -sendToConsumers(Math.min(mBuffer, getLimit()), false);  // ← MODULATE
}

private long sendToConsumers(long energy, boolean simulate) {
    long leftover = energy;
    for (SideTransfer transfer : mTransfers) {
        if (transfer != null) {
            leftover -= transfer.send(leftover, simulate);
            if (leftover <= 0) return energy;
        }
    }
    return energy - leftover;
}
```

**两阶段生命周期**（`TransferHandler.java:61-71` 的 javadoc 原文）：

> `onCycleStart()` — "Called before the start of the internal transfer cycle. In this time, **external energy transfer should be simulated**."
> `onCycleEnd()` — "Called after the end of the internal transfer cycle. In this time, external energy transfer should be performed."

即：**先模拟算出需求 → 网络内部结算 → 最后真正推送**。这是防止「推了但网络没给」的关键。

### 1.2 如何对接外部模组：`IEnergyStorage` capability

`ForgeEnergyConnector.java`（94 行）——**这是 Flux 与 FE 世界交互的唯一入口**：

```java
public static final BlockCapability<IEnergyStorage, Direction> BLOCK_CAP = Capabilities.EnergyStorage.BLOCK;

@Override
public boolean canSendTo(BlockEntity target, Direction side) {
    IEnergyStorage storage = FluxUtils.get(target, BLOCK_CAP, side);
    return storage != null && storage.canReceive();          // ← 判能力 + canReceive
}

@Override
public long sendTo(long amount, BlockEntity target, Direction side, boolean simulate) {
    IEnergyStorage storage = FluxUtils.get(target, BLOCK_CAP, side);
    return storage == null ? 0
         : storage.receiveEnergy((int) Math.min(amount, Integer.MAX_VALUE), simulate);  // ← 调对方 receive
}

@Override
public long receiveFrom(long amount, BlockEntity target, Direction side, boolean simulate) {
    IEnergyStorage storage = FluxUtils.get(target, BLOCK_CAP, side);
    return storage == null ? 0
         : storage.extractEnergy((int) Math.min(amount, Integer.MAX_VALUE), simulate);  // ← 调对方 extract
}
```

**关键观察**：

1. **它读取对方的 capability，不是我方暴露** —— Flux 是「主动推送方」，通过 `FluxUtils.get(target, BLOCK_CAP, side)` 拿到**邻居**的 `IEnergyStorage`，然后调邻居的 `receiveEnergy`。
2. 全程带 `simulate` 参数透传 → 与 §1.1 的两阶段生命周期配合。
3. `Math.min(amount, Integer.MAX_VALUE)` —— **注意 FE 是 `int`，Flux 内部是 `long`**，必须夹取，否则溢出。

### 1.3 `SideTransfer`：单面绑定的缓存

```java
public long send(long amount, boolean simulate) {
    if (mTarget == null || mTarget.isRemoved()) return 0;
    if (mAdapter.canSendTo(mTarget, mSide)) {
        long op = mAdapter.sendTo(amount, mTarget, mSide, simulate);
        if (!simulate) mChange -= op;
        return op;
    }
    return 0;
}
```

`mSide = direction.getOpposite()` —— **注释说明了原因**：「the tile is on our north side, we charge it from its south side」。即**访问邻居时要用从邻居看回来的那一面**，这是极易搞反的细节。

---

## 2. 本项目采用「暴露接口」，与 Flux 的差异

### 2.1 两种模型的本质区别

| | Flux Networks（主动推送） | void-core（暴露接口）✅ 已裁决 |
| --- | --- | --- |
| 谁发起 | **我方**每 tick 主动找邻居 push | **对方**主动来 pull |
| 我方实现 | 读邻居 capability，调邻居 `receiveEnergy` | **自己注册** `Capabilities.EnergyStorage.BLOCK` capability |
| 我方代码 | 需要维护 6 面 `SideTransfer` 缓存 | **不需要**任何邻居状态 |
| 断连处理 | 需 `isRemoved()` 检查、邻居变化监听 | 对方自己处理 |
| 复杂度 | 高 | **低** |

**裁决理由**：暴露接口更简单、无邻居缓存问题、断连天然安全。缺点是需要对方主动来抽（Flux 的 Plug/Point 就会来抽，所以兼容性没问题）。

### 2.2 我方需要实现的东西

```java
// registry/ModCapabilities.java 追加
event.registerBlockEntity(
    Capabilities.EnergyStorage.BLOCK,
    ModBlockEntities.POWER_CORE.get(),
    (be, side) -> be.getFeStorage());      // 返回 IEnergyStorage，或 null 表示该面不提供
```

**`IEnergyStorage` 契约**（NeoForge 内置，**不需要任何麦金 dependency**）：

| 方法 | 我方行为 |
| --- | --- |
| `int receiveEnergy(int maxReceive, boolean simulate)` | **返回 0**（核心是发电方，不接受输入） |
| `int extractEnergy(int maxExtract, boolean simulate)` | 从能量池扣除，返回**实际给出**的量 |
| `int getEnergyStored()` | 当前可用的 FE |
| `int getMaxEnergyStored()` | 缓冲上限 |
| `boolean canExtract()` | `hasCompatCard()`（插卡才输出 FE） |
| `boolean canReceive()` | `false` |

### 2.3 与 AD-4c 能量核算的结合

**核心约束**：AE 与 FE 是同一份能量的两种出口，不能造电。

```
每 tick:
  aeProduced = CoreMath.tick(...).aePerTick()      ← 唯一能量源（AE 单位）
  
  if (hasCompatCard()):
      可用FE池 += aeProduced × fePerAe              ← 转换，注意往返取整
      AE 输出 = 0
  else:
      injectPower(aeProduced, MODULATE)             ← AE 输出
      FE 池 = 0（或缓慢归零）
      
  extractEnergy(n, simulate) 从 FE 池扣，扣光为止
```

**取整要点（照抄 Mekanism 思路，不引入依赖）**：

- FE 池用 `double` 或高精度内部单位累加，**对外 `extractEnergy` 时才取整**
- 模拟提取：`simulate=true` 不改池
- 实际提取：先按 Mekanism 的 `convertToAndBack` 思路夹取——**向下取整到调用方能真正收到的整数**
- 非整数换算率（如 `fePerAe=2.5`）时尤其关键

---

## 3. 无 ME 网格时的行为（AD-2 + AD-2b + Q-c）

### 3.1 完整行为矩阵（全部裁决已落地）

| 插 FE 卡 | 接 ME 网格 | 行为 | 依据 |
| --- | --- | --- | --- |
| 否 | 是 | **AE 输出**（`injectPower`） | 原有行为（AD-0 修复后可用） |
| 否 | 否 | **不输出**（能量丢弃 / 不产生） | **Q-c 裁决** |
| **是** | 是 | **FE 输出**（AE 停止） | AD-4 切换语义 |
| **是** | 否 | **FE 输出** | AD-2「独立工作」 |

**关键**：Q-c 明确后，「未插卡且未接网」直接不输出，不需要任何缓冲或降级逻辑。

### 3.2 Q-c 的技术依据（为什么这个裁决是对的）

负责人裁定前，我先核对了 AE2 官方源码，确认场景不存在：

**AE2 能源元件（Energy Cell）不暴露 FE 接口** —— `EnergyAcceptorBlockEntity.java:54-62` 显示，AE2 侧接收 FE 的唯一桥梁是**能源接受器**（Energy Acceptor）：

```java
@Override
protected double funnelPowerIntoStorage(double power, Actionable mode) {
    var grid = getMainNode().getGrid();
    if (grid != null) {
        return grid.getEnergyService().injectPower(power, mode);   // ← 有网格才注入
    } else {
        return super.funnelPowerIntoStorage(power, mode);          // ← 无网格退内部
    }
}
```

**能源接受器本身也是网格节点**——它必须接入 ME 网络才能把电转给元件。所以「核心未接网时让能源元件存储」在物理上不成立：没有网格，能源接受器也无处可注。

**Q-c 裁决因而是技术上唯一自洽的选项。**

### 3.3 顺带确认：正确用例是「核心暴露 FE → 能源接受器来抽 → 注入网络」

`ForgeEnergyAdapter.java`（AE2 官方，72 行）就是能源接受器的 FE 门面：

```java
public class ForgeEnergyAdapter implements IEnergyStorage {
    private final IExternalPowerSink sink;

    @Override
    public final int receiveEnergy(int maxReceive, boolean simulate) {
        final double offered = maxReceive;
        final double overflow = this.sink.injectExternalPower(PowerUnit.FE, offered,
                simulate ? Actionable.SIMULATE : Actionable.MODULATE);
        return (int) (maxReceive - overflow);
    }

    @Override public int getEnergyStored()           { return (int) Math.floor(PowerUnit.AE.convertTo(PowerUnit.FE, sink.getAECurrentPower())); }
    @Override public int getMaxEnergyStored()        { return (int) Math.floor(PowerUnit.AE.convertTo(PowerUnit.FE, sink.getAEMaxPower())); }
    @Override public int extractEnergy(int, boolean) { return 0; }
    @Override public boolean canExtract()            { return false; }
    @Override public boolean canReceive()            { return true; }
}
```

**注意它的方向与我们要做的相反**：

| | AE2 `ForgeEnergyAdapter` | void-core 需要 |
| --- | --- | --- |
| 角色 | **接收** FE（外面给能源接受器充电） | **输出** FE |
| `canReceive()` | `true` | `false` |
| `canExtract()` | `false` | **`true`（插卡时）** |
| `receiveEnergy` | 真正接收 | **返回 0** |
| `extractEnergy` | 返回 0 | **真正给出** |

**所以：插卡 + 接网时，玩家把「能源接受器」贴在核心旁，接受器就会通过我们的 `extractEnergy` 抽走 FE，注入 ME 网络。** 这是一条完整可用的链路，不需要核心自己去找能源元件。

### 3.4 AE2 官方单位换算（可复用，不自己造轮子）

`appeng/api/config/PowerUnit.java`：

```java
public enum PowerUnit {
    AE("gui.ae2.units.appliedenergistics", "AE"),
    FE("gui.ae2.units.fe", "FE");

    public double conversionRatio = 1.0;   // 由 AE2 配置文件设置

    public double convertTo(PowerUnit target, double value) {
        return value * this.conversionRatio / target.conversionRatio;
    }
}
```

**本项目的换算**：不改 `PowerUnit`，用自己的 `economy.fePerAe`（默认 2.0）。即 `FE = AE × 2.0`。这是我们的产品配置，与 AE2 内部的 `PowerUnit` 比率（默认 1:1）**相互独立**——玩家若把 `fePerAe` 设为 2.0，核心发出的 1 AE 等价于 2 FE，这是本模组的定价，不影响 AE2 自身单位。

---

## 4. 现成可复用的官方 API 签名

| 项 | 签名 | 来源 |
| --- | --- | --- |
| 能力常量 | `Capabilities.EnergyStorage.BLOCK : BlockCapability<IEnergyStorage, Direction>` | NeoForge 内置 [实测·编译通过] |
| 注册 | `RegisterCapabilitiesEvent#registerBlockEntity(BlockCapability, BlockEntityType, ICapabilityProvider)` | 项目 `ModCapabilities.java` 已用同款 API 注册 `IN_WORLD_GRID_NODE_HOST` |
| 读取邻居 | `level.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side)` | Flux `FluxUtils.get(...)` 同款 |
| 接口 | `net.neoforged.neoforge.energy.IEnergyStorage` | NeoForge 内置 |
| 现成实现 | `net.neoforged.neoforge.energy.EnergyStorage`（可子类化覆写 `canExtract/canReceive`） | PLAN §6.5 已记载 |

**已有资产**：`ModCapabilities.java:33-34` 的注释写着「不要注册 `Capabilities.EnergyStorage.BLOCK`」——那是 AD-4 裁决前的设计。**现在需要按本文档反转为要注册**。

---

## 5. 全部裁决已落定（原待确认项已清空）

| # | 问题 | 裁决 |
| --- | --- | --- |
| Q-a | FE 池用内部缓冲还是即产即抽 | ✅ **内部缓冲**（复用 `economy.feBufferCapacity`，默认 100000） |
| Q-b | `fePerAe` 默认值 | ✅ **2.0**（保持现有 `VoidCoreConfig` 默认） |
| Q-c | 未插卡且未接网时能量去哪 | ✅ **不输出**（负责人：「既然元件只存在于网络，那没网络就不输出」） |

**结论：FE 输出设计已无未决项，可直接实装。**

### 5.1 缓冲的具体行为

```
每 tick（插卡时）：
  aeProduced = CoreMath.tick(...).aePerTick()
  feGain     = aeProduced × fePerAe                      // 默认 ×2.0
  feStored   = min(feStored + feGain, feBufferCapacity)  // 有上限，满则丢弃
  
  AE 输出 = 0（插卡时切换，AD-4）

extractEnergy(maxExtract, simulate):
  // 按 AD-4c 往返取整夹取
  feActuallyGiven = roundTripClamp(min(maxExtract, feStored))
  if (!simulate) feStored -= feActuallyGiven
  return feActuallyGiven
```

缓冲上限满时的多余能量：**丢弃并计入 `wasteAccum`**（与现有 AE 侧 `waste` 统计口径一致，GUI 可显示）。

---

## 6. 与 AD-0 冷启动修复的关系

**两件事互不冲突，可同时做**：

- **AD-0**：修复 AE 注入门禁（`isActive()` → `getGrid() != null`），让核心能给空网络点火
- **本文档**：增加 FE 输出通道（capability 暴露）

二者都服务于「核心能真正输出能量」。

---

## 7. 证据来源

| # | 内容 | 来源 | 性质 |
| --- | --- | --- | --- |
| S1 | Flux Point 两阶段推送 | `FluxPointHandler.java:11-19` | 官方源码 [实测] |
| S2 | 两阶段生命周期 javadoc | `TransferHandler.java:61-71` | 官方源码 [实测] |
| S3 | FE capability 对接 | `ForgeEnergyConnector.java:48-58` | 官方源码 [实测] |
| S4 | 邻居面取反 | `SideTransfer.java:23` + 注释 | 官方源码 [实测] |
| S5 | `int` 溢出夹取 | `ForgeEnergyConnector.java:51,57` | 官方源码 [实测] |
| S6 | Mekanism 往返取整 | `05-Mekanism-FE接入机制.md:186-221` | 用户提供研究文档 |
| S7 | NEoForge `IEnergyStorage` 签名 | 项目 `PLAN.md` §6.5 + `NOTES.md` §5 | 已有实测记录 |
