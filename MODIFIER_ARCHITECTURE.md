# MODIFIER_ARCHITECTURE.md — 可扩展数值升级因子系统：审计与设计

- 状态：**设计已裁决，进入 Step 1**
- 依据：用户 2026-11-29《架构要求》+ 同日四点裁决与两处设计修正
- 前置：`CONTACT_MODEL.md`、`UPGRADE_CONTENT_API.md`

---

## 第一部分：现状审计

### 1.1 三个升级效果，三种硬编码方式

这是最核心的发现。当前**没有**统一的升级效果机制，三个数值因子各走各的路：

| 因子 | 声明位置 | 消费位置 | 硬编码形式 |
|---|---|---|---|
| **带宽** | JSON 只写 `max_level` | `CoreMath.bandwidth()` | `base + perLevel × level`（线性，写死在公式里） |
| **输出倍率** | JSON 只写 `max_level` | `CoreMath.aePerTick()` | `maxAe × (1 + bonus × level)`（写死在公式里） |
| **联系增速** | JSON 只写 `max_level` | `UpgradeTree.applyEffects()` | `gain × 1.5^level`（指数，写死在方法里） |

**关键事实**：三份 JSON 里**一个效果字段都没有**。`bandwidth.json` 的全部内容是
`layer / kind / role / pacing / max_level / enabled / note / costs / prerequisites / era`。
「带宽每级 +1」这件事只写在 `note` 的自然语言里，代码完全不读它。

**后果**：数据包作者改不了效果。他能改 `max_level`，但「每级 +多少」是 Java 常量。
想让某个节点「每级 +2」必须改代码。

### 1.2 `UpgradeNode` 没有 `effects` 字段

grep `effects` 在 `UpgradeNodeCodec` 中**零命中**。Codec 的 12 个字段全是拓扑与元数据。

所以「节点声明效果」这件事**当前不存在**，是从零开始建。

### 1.3 三个因子的消费点分散在两层

```
PowerCoreBlockEntity.tickServer()
    ├─ UpgradeTree.applyEffects(levels, config)   → 只改 contactGainPerUnit
    │      └─ 硬编码 Math.pow(1.5, contactLevel)
    └─ CoreMath.tick(state, consumed, params, tick)
           ├─ bandwidth(params, state.bandwidthLevel)     ← 等级从 State 传进来
           └─ aePerTick(contact, state.outputLevel, params) ← 等级从 State 传进来
```

**`CoreMath.State` 里存了 `bandwidthLevel` 和 `outputLevel` 两个 int**。这意味着
每加一个「按等级线性/指数增长」的因子，都要往 `State` 加一个 int 字段、
往 `CoreMath.tick` 加一处消费、往 `PowerCoreBlockEntity` 加一处取值。
这正是用户说的「反复修改 CoreMath 的核心计算流程」。

### 1.4 存档结构

`UpgradeLevels` 是 `Map<ResourceLocation, Integer>`（节点 id → 等级），NBT 存 `"levels"` 复合标签。
**这个结构支持 0/1 也支持多级，无需为因子系统改动。** 新因子只是新 key。

### 1.5 已有的可复用基础设施

| 设施 | 位置 | 能否复用 |
|---|---|---|
| Datapack Registry | `data/voidcore/voidcore/upgrade_node/` | ✅ 直接扩展字段 |
| Codec + 校验器 | `UpgradeNodeCodec` / `UpgradeTreeValidator` | ✅ 加字段 + 加校验规则 |
| 加载期隔离 | `UpgradeTreeSnapshot.quarantined()` | ✅ 未知因子应走「隔离该节点」而非「整树不可用」 |
| 双线格式 | `UpgradeNodeCodec.STREAM_CODEC` + `UpgradeTreeSyncPayload.NODE_CODEC` | ⚠ 两处必须同步改（项目已踩过这个坑） |
| fail-closed 闸门 | `UpgradePurchaseGate` | ✅ 与本改造正交，不动 |

---

## 第二部分：设计

### 2.1 分层

```
┌─────────────────────────────────────────────────────────────┐
│ 数据层   节点 JSON 声明 effects: [{factor, op, value}, ...]   │
├─────────────────────────────────────────────────────────────┤
│ 收集层   ModifierCollector：节点等级 → 效果列表               │
│          （唯一知道「哪个节点买了、效果是什么」的地方）        │
├─────────────────────────────────────────────────────────────┤
│ 合并层   FactorRegistry：按因子定义合并成最终值               │
│          （唯一知道「ADD/MULTIPLY/MIN/MAX/OVERRIDE」的地方）   │
├─────────────────────────────────────────────────────────────┤
│ 上下文   CalculationContext（不可变，含全部最终因子值）        │
├─────────────────────────────────────────────────────────────┤
│ 计算层   CoreMath（纯数学，只读 Context，不再看等级）          │
│          特殊公式走独立策略接口（ContactGrowthModel 等）        │
└─────────────────────────────────────────────────────────────┘
```

**边界**：`CoreMath` 从此**不认识 `UpgradeLevels`、不认识节点 id、不认识等级**。
它只接受一个 `CalculationContext`。这是「不用反复改 CoreMath」的关键。

### 2.2 因子定义（Factor）

每个因子是一份**不可变声明**，与数值参数（`VoidCoreConfig`）分开：

```java
record FactorDef(
    ResourceLocation id,          // 稳定 ID，如 voidcore:bandwidth_base
    FactorType type,              // DOUBLE / INT
    double defaultValue,          // 没有任何来源时的值
    MergeRule rule,               // ADD / MULTIPLY / MIN / MAX / OVERRIDE
    double min, double max,       // 合法范围（合并后夹取）
    Stage stage,                  // 生效阶段（见 §2.5）
    String unit,                  // 单位（"items/tick" / "ratio" / "AE/t"）
    String doc                    // 一句话说明
)
```

**约束**：`FactorDef` 是**代码里注册的静态表**，不是数据包内容。
数据包只能**引用**因子 ID，不能定义新因子——这是用户要求的
「不允许通过 JSON 指定任意 Java 类名、脚本或代码执行入口」。

### 2.3 合并规则

| 规则 | 语义 | 公式 | 典型用途 |
|---|---|---|---|
| `ADD` | 累加基数 | `base + Σv` | 带宽基数、输出倍率奖励、上限提升 |
| `MULTIPLY` | 累乘比例 | `base × Π(1+v)` | 输出基础上限放大 |
| `MIN` | 取最小 | `min(base, v₁, v₂…)` | **外部约束**（环境/状态限制） |
| `MAX` | 取最大 | `max(base, v₁, v₂…)` | 最低保底 |
| `OVERRIDE` | 最后写入者胜 | 最后一个非 null 值 | 模式开关（必须唯一） |

**全局执行顺序固定**（不可调换）：

```
默认值 → ADD 全部 → MULTIPLY 全部 → MIN 全部 → MAX 全部 → OVERRIDE 全部 → 夹到 [min,max]
```

理由：先加后乘是收益计算的常规语义；MIN/MAX 必须在数值定型后施加，
否则会被后续乘法放大；OVERRIDE 最后因为它要压过一切。

### 2.3.1 每个因子必须声明允许的操作集合（用户裁决）

> 「不能允许每个因子无条件使用全部五种操作。FactorRegistry 必须声明每个因子允许哪些操作。
> 不合法的操作应该在数据加载阶段隔离对应节点，而不是运行时默默忽略。」

`FactorDef` 增加字段：

```java
Set<MergeRule> allowedOps   // 允许被数据包使用的操作集合
```

- 数据包写了不在这个集合里的 `op` → **加载期 error + 隔离该节点**
- 错误码 `FACTOR_OP_NOT_ALLOWED`，诊断信息要包含「该因子允许哪些 op」
- 因子自身的默认规则（`MergeRule rule`）**必须**在 `allowedOps` 里（构造时断言）

### 2.4 因子清单（最小完整集，9 个因子）

> 依据用户裁决：`contact.max` 必须拆成 `cap_bonus`（升级提升，ADD）
> 与 `cap_limit`（外部限制，MIN）——否则「把上限从 1.0 提到 1.2」会被
> `min(1.0, 1.2) = 1.0` 静默吃掉，升级完全失效。
>
> 同理 `output.max_ae` 拆成 `output.base`（基础上限）与
> `output.multiplier_bonus`（倍率奖励），不让一个因子承担两种职责。

| # | 因子 ID | 类型 | 默认 | 默认规则 | **允许的 op** | 范围 | 阶段 | 单位 |
|---|---|---|---|---|---|---|---|---|
| 1 | `voidcore:contact.q_reference` | DOUBLE | 64 | `MULTIPLY` | `MULTIPLY`, `OVERRIDE` | [1e-6, 1e9] | `CONTACT_TARGET` | items/tick |
| 2 | `voidcore:contact.log_bend` | DOUBLE | 10 | `MULTIPLY` | `MULTIPLY`, `OVERRIDE` | [1e-6, 1e6] | `CONTACT_TARGET` | — |
| 3 | `voidcore:contact.cap_bonus` | DOUBLE | 0.0 | `ADD` | **`ADD` only** | [-1, +1] | `CONTACT_TARGET` | ratio |
| 4 | `voidcore:contact.cap_base` | DOUBLE | 1.0 | `OVERRIDE` | `OVERRIDE` only | [0, 1] | `CONTACT_TARGET` | ratio |
| 5 | `voidcore:contact.cap_limit` | DOUBLE | 1.0 | `MIN` | **`MIN` only** | [0, 1] | `CONTACT_TARGET` | ratio |
| 6 | `voidcore:contact.rise_min` | DOUBLE | 0.005 | `MULTIPLY` | `MULTIPLY`, `OVERRIDE` | [1e-6, 1] | `CONTACT_FOLLOW` | ratio/tick |
| 7 | `voidcore:contact.rise_ticks` | INT | 200 | `MIN` | `MIN`, `OVERRIDE` | [1, 20000] | `CONTACT_FOLLOW` | ticks |
| 8 | `voidcore:contact.decay_ticks` | INT | 20000 | `MAX` | `MAX`, `OVERRIDE` | [200, 200000] | `CONTACT_FOLLOW` | ticks |
| 9 | `voidcore:throughput.base` | DOUBLE | 1.0 | `ADD` | `ADD`, `MULTIPLY`, `OVERRIDE` | [0, 1e9] | `THROUGHPUT` | items/tick |
| 10 | `voidcore:throughput.per_level` | DOUBLE | 1.0 | `ADD` | `ADD`, `MULTIPLY` | [0, 1e9] | `THROUGHPUT` | items/tick/level |
| 11 | `voidcore:output.base` | DOUBLE | 256 | `MULTIPLY` | `MULTIPLY`, `OVERRIDE` | [0, 1e9] | `OUTPUT` | AE/t |
| 12 | `voidcore:output.multiplier_bonus` | DOUBLE | 0.0 | `ADD` | **`ADD` only** | [0, 100] | `OUTPUT` | ratio |
| 13 | `voidcore:output.contact_exp` | DOUBLE | 2.0 | `MULTIPLY` | `MULTIPLY`, `OVERRIDE` | [1, 6] | `OUTPUT` | — |

**共 13 个因子**（原方案 9 个，因拆分 `cap` 与 `output` 各 +2）。

#### 联系度上限的组合公式（用户裁决）

```
C_max = min(cap_base + cap_bonus, cap_limit)
```

- `cap_base`：基础允许上限（默认 1.0）。允许 `OVERRIDE`（作者可整体替换基准）。
- `cap_bonus`：**升级带来的上限提升**，按 `ADD` 累加。默认 0（无提升）。
  可以超过 `cap_base`——它表示「开发者希望允许的上限」。
- `cap_limit`：**外部限制**（环境、状态、时代边界），按 `MIN` 取最严。默认 1.0。

**为什么这样拆**：若把升级提升也放进 `MIN`，`min(1.0, 1.2) = 1.0`，
升级完全失效且**没有任何报错**——这是最难查的静默失效。

#### 输出倍率的组合公式（用户裁决）

```
最终输出上限 = output.base × (1 + output.multiplier_bonus)
```

- `output.base`：基础输出上限（默认 256 AE/t）。`MULTIPLY` 允许被放大。
- `output.multiplier_bonus`：**倍率奖励**，按 `ADD` 累加（**不是复利**）。
  节点每级 +0.5 → 2 级贡献 1.0 → 最终倍率 2.0×，**与现状完全一致**。

**为什么用 ADD 不用 MULTIPLY**：用户裁决明确——现有 2 级是 2.0×，
改复利会变 2.25×，那是重新平衡数值，不属于架构升级的范围。

### 2.4.1 节点效果的等级语义（用户裁决）

> 「不能简单地对所有操作统一乘等级。」

| 操作 | 多级节点的等级语义 | 说明 |
|---|---|---|
| `ADD` | `value × level` | 默认线性 |
| `MULTIPLY` | `value ^ level` | 复利累积（每级乘一次） |
| `MIN` | **不自动乘等级** | 它是约束，不是增量。多级 MIN 无意义，取最严即可 |
| `MAX` | **不自动乘等级** | 同上 |
| `OVERRIDE` | **不自动乘等级** | 覆盖值只有一个，等级不影响它 |

**默认线性，特殊曲线显式声明。** 需要非线性成长的节点，
在 `effects` 里写 `"curve": "..."`（预留字段，Step 2 才实现）。
Step 1 只实现默认线性与 `MULTIPLY` 的幂次语义。

### 2.5 阶段（Stage）

固定五个阶段，**顺序不可调换**：

```
1. THROUGHPUT      吞吐相关（throughput.base / per_level）
2. CONTACT_TARGET  联系度目标映射（q_reference / log_bend / cap_*）
3. CONTACT_FOLLOW  联系度追随（rise_min / rise_ticks / decay_ticks）
4. OUTPUT          AE 输出（output.base / multiplier_bonus / contact_exp）
5. MISC            预留
```

**两条约束**（用户裁决）：

1. 每个因子必须明确属于哪个阶段（`FactorDef.stage` 非 null，构造时断言）。
2. **MISC 不能成为垃圾桶**。新因子如果实际属于某个已有阶段，必须放回对应阶段。
   MISC 只在确实无法归类时使用。

**为什么需要阶段**：同一因子在不同阶段被消费时，合并时机不同。
固定阶段让结果**可复现**，避免「因子叠加顺序产生不确定结果」。

### 2.6 CalculationContext

```java
record CalculationContext(
    // ---- 已合并的最终因子值（不可变，13 个）----
    double contactQReference,
    double contactLogBend,
    double contactCapBonus,
    double contactCapBase,
    double contactCapLimit,
    double contactRiseMin,
    int    contactRiseTicks,
    int    contactDecayTicks,
    double throughputBase,
    double throughputPerLevel,
    double outputBase,
    double outputMultiplierBonus,
    double outputContactExp,

    // ---- 运行期状态（不是因子，但计算需要）----
    double currentContact,
    double emaRate,
    long   tickStartDecay,       // 下降进度
    double decayFromContact,

    // ---- 诊断（调试用，见 §2.10）----
    @Nullable Map<ResourceLocation, FactorTrace> traces
)
```

派生方法（不在 record 里存，避免两个真相）：

```java
/** C_max = min(cap_base + cap_bonus, cap_limit) */
public double contactMax() {
    return Math.min(contactCapBase + contactCapBonus, contactCapLimit);
}

/** 输出上限 = output.base × (1 + multiplier_bonus)，再乘 (1 + perLevel×level) 由旧路径提供 */
public double outputMaxAe() {
    return outputBase * (1.0D + outputMultiplierBonus);
}
```

`CoreMath` 只接受这个 record。**加因子 = 往这里加一个字段 + 在因子表加一行**，
`CoreMath` 的**计算流程本身不用改**（除非新因子真的要参与公式）。

### 2.7 特殊公式：策略接口

用户明确指出「对数型联系度目标映射属于计算模型，不应简单视为普通数值倍率」。

```java
public interface ContactGrowthModel {
    ResourceLocation id();
    /** 由输入吞吐算目标联系度；参数从 context 取。 */
    double targetContact(double qPerTick, CalculationContext ctx);
}
```

实现：`LogarithmicGrowthModel`（当前）、`HyperbolicGrowthModel`（旧，留作对照）、
`LinearGrowthModel`（调试）。通过 `voidcore:contact.growth_model`
（类型 = ID 引用，规则 = `OVERRIDE`）选择，默认对数。

> **Step 1 不实现这个接口**。Step 1 只把 `CoreMath.contactTarget` 的参数
> 改成从 Context 取，公式本身不动。策略接口在 Step 3 接入。

### 2.8 数据格式（节点 JSON 扩展）

```json
{
  "layer": 1,
  "kind": "numeric",
  "max_level": 3,
  "effects": [
    { "factor": "voidcore:throughput.base", "op": "add", "value": 1.0 }
  ],
  "costs": [ ... ],
  "prerequisites": { ... }
}
```

- `factor`：**必须是已注册的因子 ID**。未知 ID → 加载期诊断（见 §2.9）
- `op`：`add` / `multiply` / `min` / `max` / `override`。
  **可以省略**，省略时用该因子的默认规则（`FactorDef.rule`）
- `value`：数值。多级节点按 `value × level` 施加（保持现有 `max_level` 语义）

**不允许**：`class` / `script` / `expression` 之类的字段。Codec 里根本不声明它们，
JSON 里写了也会被忽略（Minecraft 的 Codec 默认忽略未知字段），
但校验器会额外警告，见 §2.9。

### 2.9 未知因子的处理（用户硬要求）

> 「未知因子必须在加载阶段给出明确诊断，不能静默忽略，更不能导致整个有效升级树不可用。」

三级处理：

| 情况 | 诊断 | 节点状态 | 整树 |
|---|---|---|---|
| 因子 ID 未知 | `UNKNOWN_FACTOR` **error** | **隔离该节点** | 仍可用 |
| `op` 非法 | `INVALID_OP` **error** | 隔离该节点 | 仍可用 |
| `value` 越界 | `FACTOR_OUT_OF_RANGE` **warn** | 该效果被夹取，节点保留 | 仍可用 |
| 节点有 `effects` 但全无效 | `ALL_EFFECTS_INVALID` **error** | 隔离该节点 | 仍可用 |

**关键**：走 `UpgradeTreeSnapshot.quarantined()` 这条既有路径，不是新的失败模式。
隔离节点不下发给客户端（`validNodes()` 已剔除），且购买时 `UpgradePurchaseGate`
会返回 `NO_NODE`。

### 2.10 调试与可观测（用户硬要求）

> 「必须能够查看每个最终因子的基础值、各来源贡献、合并方式和最终值。」

新增 `/voidcore factors` 命令（或 GUI 调试页），输出：

```
voidcore:throughput.base  = 7.00 items/tick
  default            1.00
  voidcore:bandwidth ×3 (add)  +3.00     ← 节点效果
  voidcore:mod_wide   ×1 (add) +3.00     ← 模块效果
  merge rule: ADD, range [0, 1e9], clamped: no

voidcore:output.max_ae    = 576.00 AE/t
  default          256.00
  voidcore:output ×2 (multiply) ×1.5     ← 每级 ×1.5 两次
  merge rule: MULTIPLY, range [0, ...], clamped: no
```

实现：`CalculationContext.traces` 里每个因子带一条 `FactorTrace`，
记录每个来源的 `(sourceId, op, rawValue, afterValue)`。**只在调试命令里构建**
（正常 tick 不构建，避免每 tick 分配对象）。

---

## 第三部分：迁移方案

### 3.1 哪些能直接迁移

| 现有因子 | 迁移方式 | 风险 |
|---|---|---|
| 带宽（`bandwidthBase + perLevel × level`） | ✅ 转 `voidcore:throughput.base` + `add`，每级 +`perLevel` | 低。数值等价 |
| 输出倍率（`maxAe × (1 + bonus × level)`） | ⚠ 转 `MULTIPLY` 后语义微变（见 §3.3） | **中**。需要决定是否接受 |
| 联系增速（`× 1.5^level`） | ⚠ 这是指数，`MULTIPLY` 每级 ×1.5 正好等价 | 低，但**该因子在新模型里已不被使用**（对数模型不用 `contactGainPerUnit`） |
| 联系度上限 `C_cap` | ⚠ **尚未实现**（`contactMax` 只是输入映射上限） | 需新增，不是迁移 |
| 所有 `contact.*` 新参数 | ✅ 本来就是纯数值，直接变成因子 | 低 |

### 3.2 分步迁移（不一次性重写）

**Step 1 — 只加基础设施，不改任何行为**
- 新增 `FactorDef` / `FactorRegistry` / `MergeRule` / `Stage`
- 新增 `CalculationContext`（字段与当前 `Params` 一一对应）
- `CoreMath` 改成接受 `CalculationContext`，但**行为完全不变**
- 验证：183 个现有测试全绿，实机数值与改造前逐位相同

**Step 2 — 节点声明效果**
- `UpgradeNode` 加 `effects` 字段 + Codec + 两处线格式
- `UpgradeTreeValidator` 加 4 条诊断规则（§2.9）
- 把现有 3 个内置节点的效果**写进 JSON**，值与代码常量一致
- 验证：`/reload` 后数值不变（说明 JSON 与硬编码等价）

**Step 3 — 切换消费路径**
- `PowerCoreBlockEntity` 改用 `ModifierCollector` 构建 Context
- 删除 `UpgradeTree.applyEffects` 的硬编码
- 删除 `CoreMath.State` 里的 `bandwidthLevel` / `outputLevel`
- 验证：全测试绿 + 实机数值不变

**Step 4 — 加调试命令**
- `/voidcore factors` + `FactorTrace`
- 验证：输出能对上 Step 2 的 JSON 值

**每步都能独立构建、独立验证、独立回滚。** 任何一步发现问题，停在那一步。

### 3.3 一处必须你裁决的语义差异

**输出倍率的旧语义 vs MULTIPLY 语义**

```
现状（写死）：maxAe × (1 + 0.5 × level)     level=1 → 1.5×   level=2 → 2.0×   level=3 → 2.5×
MULTIPLY 每级 ×1.5：                         level=1 → 1.5×   level=2 → 2.25×  level=3 → 3.375×
```

两个 +50% 在复利下是 +125%，在线性下是 +100%。**差 12.5%（level 2）。**

三个选择：
- **A** 用 `ADD` 累加：`maxAe × (1 + Σ 0.5)` = 线性，**与现状完全等价**，但语义是「所有 +50% 相加」
- **B** 用 `MULTIPLY` 复利：更符合「倍率」的直觉，但会改变现有数值
- **C** 保留 `outputBonusPerLevel` 这个特例逻辑不走因子系统

我倾向 **A**（迁移零风险，且 `ADD` + 一个 `1 +` 的公式形态可以保留），
但这影响手感，要你定。

### 3.4 明确不做的事

- ❌ 不改 `UpgradeLevels` 存档格式（`Map<id, level>` 够用）
- ❌ 不改 `UpgradePurchaseGate`（fail-closed / 幂等与本改造正交）
- ❌ 不改数据包目录结构与 Registry 键
- ❌ 不为「可能将来需要」的因子预留字段（YAGNI）
- ❌ 不把 `CoreMath` 的公式本身数据化（用户明确：特殊公式走策略接口，不是 JSON）

---

## 第四部分：测试计划

用户列出的 8 项，对应到具体测试：

| 要求 | 测试 |
|---|---|
| 多个相同因子的叠加 | 同一 factor 出现 3 次 `add`，验证累加；3 次 `multiply`，验证连乘 |
| 不同合并规则 | 5 种规则各一个用例，含 MIN/MAX/OVERRIDE 的边界 |
| 多来源效果叠加 | 节点 + 模块两个来源同时作用 |
| 因子缺省值 | 无任何效果时取 `FactorDef.defaultValue` |
| 非法值/边界值 | value = NaN / ±Inf / 越界 → 夹取或隔离 |
| **因子新增后旧存档兼容** | 旧存档只有 3 个节点等级，新增因子取默认值，等级不丢 |
| 计算结果确定性 | 同输入两次得完全相同结果（已有 `CoreMath` 类似测试，扩展） |
| 特殊公式与普通因子协同 | 换 `ContactGrowthModel` 时，`q_reference` 等因子仍生效 |

另加两条项目特有：
- **未知因子隔离而非炸树**（§2.9 的 `UNKNOWN_FACTOR` 路径）
- **两处线格式字段顺序一致**（`NODE_CODEC` vs `STREAM_CODEC`，已踩过这个坑）

---

## 第五部分：裁决结果（2026-11-29 已定）

| # | 问题 | 裁决 | 落地位置 |
|---|---|---|---|
| 1 | 输出倍率用 `ADD` 还是 `MULTIPLY` | **`ADD`**（保持现有 2.0× 数值语义） | §2.4 `output.multiplier_bonus`，只允许 `ADD` |
| 2 | 阶段数量 | **5 个够用**；MISC 不得成为垃圾桶 | §2.5 |
| 3 | 节点效果乘 `level` | **是，但按 op 区分语义**（ADD 线性 / MULTIPLY 幂次 / MIN·MAX·OVERRIDE 不乘） | §2.4.1 |
| 4 | 模块效果 | **只留接口不做**；来源设计不写死为只有节点 | §2.6 + Step 1 只实现 `UpgradeNodeSource` |

### 用户额外修正的两处设计（已并入）

**① `contact.max` 拆成三因子**

```
C_max = min(cap_base + cap_bonus, cap_limit)
```

- `cap_bonus`（升级提升）走 `ADD` —— 否则 `min(1.0, 1.2) = 1.0`，升级静默失效
- `cap_limit`（外部限制）走 `MIN` —— 多个限制取最严
- `cap_base`（基础基准）走 `OVERRIDE` —— 作者可整体替换

**② 每个因子必须声明允许的操作集合**

`FactorDef.allowedOps`，数据包写了不在集合里的 op → **加载期隔离该节点**，
错误码 `FACTOR_OP_NOT_ALLOWED`，不是运行时静默忽略。

### 两条硬性实施要求（用户裁决）

1. **每一步单独提交**；出现行为变化立即停止，不继续下一步。
2. **Step 1 的验收不能只有单元测试通过**，还必须确认**旧公式输出逐位一致**，
   特别是浮点运算顺序与取整行为。

> 落实方式：Step 1 会加一个「黄金值测试」——在改造前用当前代码跑出一批
> `(输入状态, consumed) → (contact, ema, aePerTick)` 的采样结果并**硬编码进测试**，
> 改造后必须逐位相等（`assertEquals` 无 delta，或 delta ≤ 1e-15）。
> 这比「跑通现有 183 个测试」严格得多：那些测试用的是 `delta = 1e-6`。

---

## 附：研究方法的执行记录

按项目约定「先官方源码 → 再 API 文档 → 再调用链 → 最后反编译」：

| 结论 | 依据 |
|---|---|
| `UpgradeNode` 无 `effects` 字段 | 读 `UpgradeNode.java:91-101` 的 record 组件 + grep Codec（**官方源码**） |
| Codec 12 个字段全为拓扑/元数据 | 读 `UpgradeNodeCodec.java` 的 `fieldOf` 列表（**官方源码**） |
| 三个因子各自硬编码 | grep `Math.pow(1.5`, `bandwidthBase +`, `outputBonusPerLevel *`（**官方源码**） |
| 存档是 `Map<id,level>` | 读 `UpgradeLevels.java` + `SAVE_MIGRATION_CONTRACT.md`（**项目文档**） |
| `quarantined()` 可承载未知因子 | 读 `UpgradeTreeSnapshot.java:261` + `UpgradeTreeValidator` 隔离逻辑（**官方源码**） |

**未使用反编译。** 所有结论都能在源码里定位到行。
