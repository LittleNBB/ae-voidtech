# POWER_CALCULATION_MODEL.md — 发电计算模型（当前实现）

> **时效：A 现行** · 快照 2026-12-13
>
> 当前实现采用四分之一归一化的对数联系曲线，默认 `64/t` 对应 `25%`；虚空能基数按时代一成长预算调整为 `36,864 AE/t`。
> 联系度**超限**需要虚境编织环成型且编织进度达到 100%。编织按进度增加 `output.contact_bonus`，
> 发电曲线仍在 100% 联系度饱和。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：2026-12-13（时代一曲线与基准数值调整）
- 状态：**当前生产实现的集中说明**
- 范围：输入当量、吞吐、EMA、联系度、输出公式、AE/FE 出口、状态持久化，以及模块/核辐射物品的接入边界
- 不覆盖：升级树拓扑、材料成本、GUI 布局、自动升级队列

> **文档优先级**：源码与测试是最终事实；本文记录 2026-12-13 的实现快照。若代码与本文冲突，应先确认代码意图，再同步本文与相关测试。
>
> `CONTACT_MODEL.md`、`ENERGY_ECONOMY_MODEL.md`、`MODIFIER_ARCHITECTURE.md` 中仍有历史段落，涉及当前公式、因子数量或 Step 3 进度时，以本文和代码为准。

---

## 0. 一页公式总览

```text
单次吞吐：
  B = (throughput.base + Σ batch_bonus) × (1 + Σ batch_ratio)

吞噬间隔：
  I = max(1, 20 × Π interval_remaining)

长期吞吐速率：
  Q_tick = B / I

每个 server tick：
  consumed_t = 本 tick 四条输入通道实际吞到的喂食当量之和
  EMA_t      = EMA_(t-1) × (1 - 1/W) + consumed_t / W
  Q_eff      = min(EMA_t, Q_tick)

目标联系度：
  C_max     = min(cap_base + cap_bonus, cap_limit)
  C_target  = C_max × ln(1 + k_g × Q_eff) / (4 × ln(1 + k_g × Q_ref))

联系度追随：
  上升：C += min(gap, max(rise_min, gap / rise_ticks))
  下降：C  从下降起点按 decay_ticks 线性插值到当前目标

输出：
  F(C,k) = expm1(k × C) / expm1(k)
  V      = V_max × F(C,k) × (1 + B_C) × η × (1 + B_o)
  P_AE   = P_base + V
```

默认参数 `Q_ref = 64`、`k_g = 1`、`V_max = 36,864 AE/t` 下：

- 单次吞 `20` 个当量，每 `20` tick 一次，即长期 `1` 当量/tick。
- `Q_eff = 1/t` 时，`C_target ≈ 4.15%`，默认稳态约 `500 AE/t`，按 `2 FE/AE` 约为 `1,000 FE/t`。
- `Q_eff = 64/t` 时，`C_target = 25%`；时代一目标锚点还包括 `795/t → 40%`、`1,832/t → 45%`、`4,224/t → 50%`。
- 满联系度 `C = 1` 时，默认输出 `36,865 AE/t`，即 `73,730 FE/t`。

---

## 1. 分层与职责

| 层 | 代码入口 | 职责 | 明确不做的事 |
|---|---|---|---|
| 输入边界 | `PowerCoreBlockEntity.tickServer()` | 按批次额度从物品、流体、化学品、AE 网络吞料，折算成统一当量 | 不识别升级节点，不直接改联系度公式 |
| 收集层 | `ModifierCollector.collect()` | 把节点等级/快照/配置折算成 `CalculationContext` | 不做 EMA 和联系度追随 |
| 合并层 | `FactorMerger` | 按每个因子的 `allowedOps` 合并贡献 | 不认识物品、节点或存档 |
| 上下文 | `CalculationContext` | 保存已合并的吞吐与输出参数、联系度配置、运行期状态 | 不执行 I/O |
| 数学核心 | `CoreMath.tick()` | EMA → 有效吞吐 → 目标联系度 → 追随 → 输出 | 不认识物品类型、节点、等级、模块 |
| 出口 | `PowerCoreBlockEntity` / `FeEnergyHandler` | AE 直出或 FE 缓冲，二者互斥 | 不允许外部能量灌入 |

`CoreMath` 的唯一生产入参是 `CalculationContext` 和本 tick 实际吞到的 `consumedThisTick`。物品、流体、化学品、AE 物品在进入数学核心前已经全部变成“喂食当量”。

---

## 2. 一个 server tick 的完整顺序

`PowerCoreBlockEntity.tickServer()` 每次 server tick 执行以下步骤：

1. 通过 `ModifierCollector.collect(...)` 构建本 tick 的 `CalculationContext`。
2. 读取 `interval = ctx.consumeInterval()`。
3. 判断是否到达吞噬时刻：
   ```text
   lastConsumeTick < 0
   或 now - lastConsumeTick >= interval
   ```
4. 如果到点，取 `batch = ctx.throughputBatch()`，按固定优先级分配同一份额度：
   ```text
   物品 → 流体 → 化学品 → AE
   ```
5. 每条通道只消费“前序通道剩下的额度”，因此：
   ```text
   fromInput + fromFluid + fromChemical + fromAe <= batch
   ```
6. 只有本次真的吞到至少 1 个当量，才更新 `lastConsumeTick = now`。空槽时保持旧值，下个 tick 继续重试。
7. 无论本 tick 是否到点，都调用一次：
   ```java
   CoreMath.tick(ctx, consumed, now)
   ```
   未到点时 `consumed = 0`，EMA 仍会自然衰减。
8. 保存新的 `contact`、`emaRate`、下降进度和诊断字段。
9. 把 `P_AE` 送往唯一出口：插兼容卡时转 FE 缓冲，否则注入 AE 网络。

> **关键点**：`CoreMath` 每 tick 都运行，但“吞噬”是间歇性的。EMA 平滑的正是 `20, 0, 0, ...` 这类脉冲序列，因此不能再额外除以 `interval`。

---

## 3. 输入通道与当量折算

当前统一输入单位是**喂食当量**，不是物品种类，也不是能量价值。

| 通道 | 解锁/连接条件 | 折算 | 当前限制 |
|---|---|---|---|
| 物品槽 / 右键投料 | 无升级门禁 | 普通物品 `1 个 = 1 当量` | 兼容卡不能作为燃料 |
| 富矿物品槽 | 无升级门禁 | `rich_fuel` 标签物品 `1 个 = 5 当量` | 倍率只作用于物品槽，不作用于 AE 抽取 |
| 流体槽 | `fluid_input` | `100 mB = 1 当量` | 不足 100 mB 的余量留在槽内 |
| 化学品槽 | `chemical_input` + 已安装 Mekanism | `100 化学品单位 = 1 当量` | 放射性化学品还需要 `nuclear_input` |
| AE 网络 | `ae_extract` + 已连接 ME 网格 | `1 个 AEItemKey = 1 当量` | 只抽物品 key；不应用 `rich_fuel` 倍率；当前无核辐射物品门禁 |

### 3.1 富矿倍率为什么不能提高同供料速度下的输出

富矿的 `5×` 表示“一个物理物品值 5 个当量”，不表示“一次可以吞 5 倍批次”。

物品槽先由当量额度反推物理物品数：

```text
maxItems = floor(budget / unitsPerItem)
```

因此富矿只会减少物理物品消耗，不会让 `consumed` 突破 `batch`。在供料速度相同的前提下，它不会提高最终发电量。

当 `budget < unitsPerItem` 时，物品槽有一个防死锁降级：仍按普通燃料单价消费，最多吃掉 `budget` 个物品，但只结算 `budget` 个当量，不跨 tick 欠账。默认批次为 20，不会触发该边界。

### 3.2 共用额度与取整

- 四条通道共享一份 `batch`，不是每条通道各拿一份。
- 物品、流体、化学品、AE 抽取都按整数当量结算。
- 每一步先扣除前序用量，再对剩余额度向下取整。
- 输入槽、流体/化学品槽只承担容量缓冲职责；没有额外的 `pendingUnits` 跨 tick 记账变量。
- 输入能力只进不出，管道不能把刚灌入的燃料原样抽回。

---

## 4. 吞吐模型

### 4.1 单次量与间隔

```text
B = (throughput.base + Σ throughput.batch_bonus)
    × (1 + Σ throughput.batch_ratio)

I = max(1, 20 × Π throughput.interval_remaining)

Q_tick = B / I
```

| 因子 | 默认值 | 合并方式 | 含义 |
|---|---:|---|---|
| `throughput.base` | 20 | ADD（默认规则） | 基础单次批次量 |
| `throughput.batch_bonus` | 0 | ADD only | 单次批次加数 |
| `throughput.batch_ratio` | 0 | ADD only | 单次批次比例，先求和再乘 |
| `throughput.interval_remaining` | 1.0 | MULTIPLY_RAW only | 间隔剩余比例 |

例子：

- 两个节点各写 `batch_ratio = 0.1`：`1 + 0.1 + 0.1 = 1.2`，不是复利 `1.21`。
- 两个节点各写 `interval_remaining = 0.9`：`20 × 0.9 × 0.9 = 16.2 tick`。
- 默认 `B = 20`、`I = 20`，所以 `Q_tick = 1`。

`throughput.base = 20` 是让系统可运行的测试基线，不是最终平衡值。配置项 `bandwidthBase` 仍存在，但当前生产吞吐计算不读取它。

### 4.2 旧因子已退役

`throughput.per_level` 已从 `FactorRegistry` 注册表移除，只保留废弃常量用于诊断旧数据包。当前吞吐由上述四个因子决定。

---

## 5. EMA 与联系度

### 5.1 EMA

```text
W      = max(1, emaWindowTicks)         默认 100
EMA_t  = max(0, EMA_(t-1)) × (1 - 1/W) + consumed_t / W
Q_eff  = min(EMA_t, Q_tick)
```

顺序必须是**先 EMA，后夹吞吐上限**：

- EMA 的职责是描述实际观测到的供料速度。
- `Q_tick` 是核心的长期处理能力。
- 如果先夹 `consumed` 再 EMA，历史高 EMA 会被错误地拖向带宽下限。

`speedRatio = Q_eff / Q_tick` 只用于 GUI 显示，不参与联系度或输出公式。

### 5.2 目标联系度

```text
C_max = min(cap_base + cap_bonus, cap_limit)

C_target = C_max
           × ln(1 + k_g × Q_eff)
           / (4 × ln(1 + k_g × Q_ref))
```

性质：

- `Q_eff <= 0` 或 NaN 时，`C_target = 0`。
- 默认参数下 `Q_eff = Q_ref = 64/t` 时，`C_target = 25% × C_max`；继续增加吞吐才会继续提高目标联系度。
- 普通模式将结果夹在 `[0, C_max]`；编织环完成后，超限模式继续沿曲线增长。
- 任意 `Q_eff > 0` 都产生正目标，没有低速死区。
- 默认 `Q_ref = 64`、`k_g = 1`、`C_max = 1`。

默认 `Q_eff = 1/t` 时目标联系度约 `4.15%`；`Q_eff = 64/t` 达到第一个 `25%` 里程碑；高吞吐继续沿对数曲线增长。

这里的 `k_g = contact.log_bend` 与输出曲线参数 `k = output.contact_curve_k` 是两个不同参数，禁止混用。

### 5.3 上升

```text
gap      = C_target - C
step     = max(contactRiseMin, gap / contactRiseTicks)
C_next   = min(C_target, C + step)
```

默认：

- `contactRiseMin = 0.005`
- `contactRiseTicks = 200`

含义是：`0.005` 是**最低速率**，不是恒定速率；同时任何差距都保证在默认 200 tick（10 秒）内到位。上升会打断正在进行的下降。

### 5.4 下降

当 `C_target < C` 时：

1. 如果当前没有下降进度，记录：
   ```text
   decayStartTick = currentTick
   decayFromContact = C
   ```
2. 按完整 `contactDecayTicks` 线性逼近当前目标：
   ```text
   progress = elapsed / decayTicks
   C = decayFrom - (decayFrom - C_target) × progress
   ```
3. 到达 `decayTicks` 时精确写入 `C_target` 并清除下降进度。

默认 `contactDecayTicks = 20000`，即 1000 秒。目标在下降期间继续变化时，使用当前目标重新插值，但下降起点保持为本次下降开始时的值。

### 5.5 必须持久化的运行期状态

| 状态 | NBT 键 | 用途 |
|---|---|---|
| 当前联系度 | `contact` | 下一 tick 追随起点 |
| EMA | `ema` | 平滑供料速度 |
| 下降起始 tick | `contactDecayStart` | 下降计时 |
| 下降起点联系度 | `contactDecayFrom` | 线性下降基准 |
| 上次成功吞噬 tick | `lastConsumeTick` | 控制吞噬间隔；空料时不推进 |
| FE 缓冲 | `fe` | 兼容卡模式下的已产出能量 |

---

## 6. 输出公式

```text
F(C,k) = expm1(k × C) / expm1(k)

M_C = 1 + output.contact_bonus
M_o = 1 + output.multiplier_bonus

V = output.max_void_energy
    × F(C,k)
    × M_C
    × output.efficiency
    × M_o

P_AE = output.base_ae + V
```

| 输出因子 | 默认值 | 含义 |
|---|---:|---|
| `output.base_ae` | 1 | 独立加性保底输出 |
| `output.max_void_energy` | 36,864 | 虚空能获取基数 |
| `output.contact_bonus` | 0 | 联系度产出倍率增量 `B_C` |
| `output.multiplier_bonus` | 0 | 整体输出倍率增量 `B_o` |
| `output.efficiency` | 1 | 转化效率 `η` |
| `output.contact_curve_k` | 2 | 输出曲线形状 `k` |

边界性质：

- `F(0,k) = 0`，所以 `C = 0` 时 `P_AE = P_base`，默认仍为 `1 AE/t`。
- `F(1,k) = 1`，所以满联系度时曲线项归一。
- `P_base` 不受联系度、`M_C`、`η`、`M_o` 影响。
- 使用 `Math.expm1` 避免小 `k` 时的相消误差。

### 6.1 黄金值

| 条件 | 结果 |
|---|---:|
| 默认因子，`C = 0` | `1 AE/t` |
| 默认因子，`C = 1` | `36,865 AE/t` |
| `B_C = 0.5`，`C = 1` | `55,297 AE/t` |
| `B_o = 0.5`，`C = 1` | `55,297 AE/t` |
| `η = 1.5`，`C = 1` | `55,297 AE/t` |
| `B_C = B_o = 2.5`，`C = 1` | `451,585 AE/t` |

---

## 7. AE / FE 互斥出口

| 兼容卡 | ME 网格 | 能量去向 | 溢出处理 |
|---|---|---|---|
| 无 | 有 | 全部注入 AE 网络 | AE2 返回的余量计入 `wasteAccum` |
| 无 | 无 | 不输出、不缓存 | 不计浪费；没有出口不等于浪费 |
| 有 | 有 | AE 出口关闭，全部折算进 FE 缓冲 | FE 缓冲满的部分计入 `wasteAccum` |
| 有 | 无 | 仍可独立积累 FE | 同上 |

### 7.1 FE 换算与提取

```text
feGain = P_AE × economy.fePerAe
accepted = min(feGain, feBufferCapacity - feStored)
waste   = feGain - accepted
```

- 默认 `fePerAe = 2.0`。
- 默认 `feBufferCapacity = 100000 FE`。
- FE 缓冲内部使用 `double`，避免非整数换算比每 tick 丢小数。
- 对外 `IEnergyStorage` 只暴露整数 FE，抽取时向下取整。
- 抽取前执行 FE → AE → FE 往返夹取，防止浮点误差白送能量。
- `simulate = true` 只模拟，不扣真实缓冲。
- 拔卡只关闭 FE 抽取，不清空已有缓冲。
- `receiveEnergy(...)` 恒返回 0，`canReceive()` 恒 false：核心不接受任何外部 FE，避免灌电刷能。

---

## 8. 因子消费矩阵（当前实现）

当前 `FactorRegistry` 实际注册 **18 个因子**：8 个联系度、4 个吞吐、6 个输出。

### 8.1 已通过 `FactorMerger` 进入生产计算

| 分组 | 因子 | 消费位置 |
|---|---|---|
| 吞吐 | `throughput.base` | `ModifierCollector.batchOf()` |
| 吞吐 | `throughput.batch_bonus` | `ModifierCollector.batchOf()` |
| 吞吐 | `throughput.batch_ratio` | `ModifierCollector.batchOf()` |
| 吞吐 | `throughput.interval_remaining` | `ModifierCollector.intervalOf()` |
| 联系 | `contact.decay_ticks` | `ModifierCollector.contactDecayTicksOf()`，基础配置加节点贡献 |
| 输出 | `output.base_ae` | `CalculationContext.aePerTick()` |
| 输出 | `output.max_void_energy` | `CalculationContext.voidEnergyOutput()` |
| 输出 | `output.contact_bonus` | `CalculationContext.contactOutputMultiplier()` |
| 输出 | `output.multiplier_bonus` | `CalculationContext.outputMultiplier()` |
| 输出 | `output.efficiency` | `CalculationContext.voidEnergyOutput()` |
| 输出 | `output.contact_curve_k` | `CalculationContext.contactCurve()` |

### 8.2 已注册，但当前生产收集路径没有消费合并结果

| 因子 | 当前实际来源 | 状态 |
|---|---|---|
| `contact.q_reference` | `params.contactQReference` | 注册存在，合并值未接入 |
| `contact.log_bend` | `params.contactLogBend` | 注册存在，合并值未接入 |
| `contact.cap_bonus` | 硬编码 `0.0` | 注册存在，合并值未接入 |
| `contact.cap_base` | 硬编码 `1.0` | 注册存在，合并值未接入 |
| `contact.cap_limit` | `params.contactMax` | 注册存在，合并值未接入 |
| `contact.rise_min` | `params.contactRiseMinPerTick` | 注册存在，合并值未接入 |
| `contact.rise_ticks` | `params.contactRiseTicksMax` | 注册存在，合并值未接入 |

> **接入缺口**：当前给这 7 个联系度因子写节点效果，不会通过 `ModifierCollector.collect(...)` 改变生产联系度。衰减时长因子已在收集层接入，不能把节点合并逻辑塞进 `CoreMath`。

### 8.3 模块贡献尚未接入

架构约定允许来源 ID 使用：

```text
upgrade:<nodeId>
module:<moduleId>
```

但当前生产入口 `ModifierCollector.collect(...)` 只调用：

```java
collectContributions(levels, snapshot)
```

因此模块数值提升目前还没有进入 `FactorMerger`。未来模块应复用 `FactorContribution → FactorMerger → CalculationContext` 这条链路，不应在 `PowerCoreBlockEntity` 里另写一套倍率。

---

## 9. 核辐射物品的接入边界

当前 `nuclear_input` 的实际语义是：**允许核心接收放射性化学品**。

已实现：

- `MekanismChemicalHandler.isValid(...)` 对 `ChemicalStack.isRadioactive()` 检查 `nuclear_input`。

尚未实现：

- 物品槽没有核辐射物品判定。
- 右键投料没有核辐射物品判定。
- AE 抽取接受所有 `AEItemKey`，没有核辐射物品过滤。
- 不存在“核辐射物品专属当量”或“核辐射物品专属输出公式”。

因此，如果模块 7 的目标是“解锁核辐射物品输入核心”，正确接入位置是**输入边界**：

1. 物品槽/右键投料/自动化插入处做准入判断。
2. AE 抽取处按 `AEItemKey` 做同样的准入过滤。
3. 在进入 `CoreMath` 前完成当量折算。
4. 如果核辐射物品还会提供数值加成，通过 `module:<id>` 贡献到因子管线。
5. 不要修改 `CoreMath.tick(...)` 的签名，也不要让它认识具体物品。

这样可以保持“相同当量、相同吞吐、相同联系输出一致”的规则不被破坏。

---

## 10. 必须保持的不变式

1. **单一批次预算**：四条输入通道共用一份 `batch`，总消耗不得超过它。
2. **先 EMA 后封顶**：EMA 描述实际供料，吞吐上限只限制有效输入。
3. **脉冲不重复摊销**：`consumedThisTick` 已是本 tick 观测值，不再除以 `interval`。
4. **AE/FE 互斥**：同一 tick 的能量只能走一个出口。
5. **禁止外部能量输入**：FE 能力硬禁接收，不能绕过 `CoreMath` 造电。
6. **`P_base` 独立**：保底项不乘联系度、效率或倍率。
7. **`speedRatio` 仅显示**：不参与联系度追随或输出。
8. **门禁 fail-closed**：未解锁的输入通道即使被存档或调试能力塞入内容，也不能被吞。
9. **确定性收集**：节点按快照定义顺序贡献，不按玩家购买顺序。
10. **状态完整持久化**：联系度、EMA、下降进度、上次吞噬 tick、FE 缓冲都必须存档。

---

## 11. 代码与测试索引

### 11.1 生产代码

| 文件 | 关键符号 |
|---|---|
| `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java` | `tickServer()`、`consumeFromInputSlot()`、`consumeFromFluid()`、`consumeFromChemical()`、`extractFromAe()`、`accumulateFe()` |
| `src/main/java/dev/voidcore/logic/CoreMath.java` | `tick()`、`contactTarget()`、`riseStep()` |
| `src/main/java/dev/voidcore/modifier/CalculationContext.java` | `contactMax()`、`contactCurve()`、`voidEnergyOutput()`、`aePerTick()`、`throughputPerTick()` |
| `src/main/java/dev/voidcore/modifier/ModifierCollector.java` | `collect()`、`collectContributions()`、`batchOf()`、`intervalOf()` |
| `src/main/java/dev/voidcore/modifier/FactorRegistry.java` | 18 个因子的默认值、范围、允许操作 |
| `src/main/java/dev/voidcore/blockentity/FeEnergyHandler.java` | FE 单向输出、整数提取、往返夹取 |
| `src/main/java/dev/voidcore/compat/mekanism/MekanismChemicalHandler.java` | 放射性化学品准入 |

### 11.2 回归测试

| 测试 | 锁定内容 |
|---|---|
| `CoreMathTest` | EMA、目标联系度、上升/下降、GUI 速度比 |
| `NewFormulaGoldenTest` | 新输出公式与倍率黄金值 |
| `CalculationContextGoldenTest` | `F(C,k)`、`P_base` 独立性、边界值 |
| `ThroughputThreeAxisTest` | 批次加数、批次比例、间隔比例 |
| `ModifierCollectorTest` | 节点收集顺序、隔离节点跳过 |
| `FactorRegistrySpecTest` | 因子注册、默认值、范围与操作集 |

---

## 12. 已知文档漂移与遗留配置

以下内容不再代表当前实现：

- `CONTACT_MODEL.md` §4 的旧输出公式、§6 的“Step 3a 未开始”。
- `ENERGY_ECONOMY_MODEL.md` 的燃料价值四层模型、双曲饱和、`C = 0 ⇒ P = 0`。
- `FACTOR_SPEC.md` 中“16 个因子”、`throughput.per_level`、`throughput.base = 1.0`、“MULTIPLY_RAW 未实现”等旧表述。
- `MODIFIER_ARCHITECTURE.md` 顶部“Step 3 暂缓”的旧进度；Step 3a 新公式已经接入生产路径。
- `CoreMath.contactTarget(...)` 注释中“`C = 0 ⇒ P = 0`”是旧表述；实际输出还有独立的 `P_base`。

当前生产计算入口不再读取以下旧配置字段：

```text
bandwidthBase
bandwidthPerLevel
baseAePerTick
maxAePerTick
contactCurveExp
outputBonusPerLevel
contactGainPerUnit
contactDecayPerTick
```

它们可能仍用于旧存档兼容、GUI 或历史诊断，但不能作为当前发电公式的依据。
