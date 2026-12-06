# MODIFIER_ARCHITECTURE.md — 可扩展数值升级因子系统：审计与设计

> **时效：B 局部过期** · 更新 2026-11-29 · 复核 2026-12-06 · 基准 `cc8eae2`
>
> **已过期**：开头「Step 1 / Step 2 已完成；Step 3 按用户裁决暂缓」 ——
> **Step 3 早已执行完毕**，`ModifierCollector` / `FactorMerger` / `FactorRegistry` /
> `CalculationContext` 四件套全部在生产路径上。
>
> **仍然有效**：架构分层（谁负责收集、谁负责合并、谁负责计算）与边界理由 —— 这是本文的核心价值。
>
> **§2.7 `ContactGrowthModel` 策略接口**：复核确认**仍未实现**，
> `contactTarget` 直接内联公式（`CoreMath.java`）。若将来要换曲线模型才需要它。
>
> **模块接入**：本文设想的「模块可向任意因子贡献」已落地为
> `ModifierCollector.moduleContributions(...)`，首个使用者是物质转换环
> （`module:matter_conversion_ring`，+25% 批次系数、+10% 效率）。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 状态：**Step 1 / Step 2 / Step 3 均已完成**（原文「Step 3 暂缓」已过期）
- 依据：用户 2026-11-29《架构要求》+ 同日四点裁决与两处设计修正
  + 同日追加裁决《生产链条与因子职责》
- 前置：`docs/design/CONTACT_MODEL.md`、`docs/design/UPGRADE_CONTENT_API.md`
- **数值真相**：全部因子的默认值、范围、允许操作集 → `docs/design/FACTOR_SPEC.md`。
  本文只负责**结构**（因子挂在链条哪一处、接口怎么切、怎么迁移），不存数值。

> **状态更新（2026-11-30）**：Step 3a 的新吞吐与输出公式已接入生产路径。当前完整计算模型见 `POWER_CALCULATION_MODEL.md`；本文保留架构设计、合并规则与改造前审计，涉及 Step 3 进度的旧表述不再代表现状。

---

## 第一部分：现状审计

> **阅读提示**：本部分是 2026-11-29 **改造前**的快照，用来留痕「为什么要做这件事」。
> 其中「`effects` 字段不存在」「三个因子各自硬编码」等表述描述的是**当时**的状态——
> 截至本文更新时，§1.2（`effects` 字段）、§1.3 的硬编码消费点均已在
> Step 1 / Step 2 落地，但 **`UpgradeTree.applyEffects` 的 `Math.pow(1.5, ...)`
> 与 `CoreMath.State` 的两个 level 字段仍在**（那是 Step 3b 的范围，本轮不启动）。
> 审计内容本身**不回头改写**：它记录的判断依据比「现在的状态」更有价值。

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

> ✅ **已解决**：`effects` 字段已在 Step 2 加上（`UpgradeNode` 17 参构造器 +
> 两处线格式）。但这次落地的过程本身又引出一次真实事故——见 **§3.2.1**。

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

### 2.4 因子清单 → 见 `docs/design/FACTOR_SPEC.md`

**本文不再维护因子数值表。** 每个因子的默认值、合法范围、允许操作集
（`allowedOps`）、单位与曲线参数，**唯一真相在 `docs/design/FACTOR_SPEC.md`**。

**为什么不在这里再存一份**：两处各存一份数值必然漂移，这是本项目已经付过学费的
模式——`STATIC.md` 与代码实际值不一致、`docs/design/CONTACT_MODEL.md` 与旧文档口径不同，
两次都是以「文档里那个数」为参照排查，最后发现参照本身是旧的。
因子表的每一行都是会随平衡调整变化的数值，把副本放进架构文档等于给它判了
「迟早过期」。架构文档要回答的是**结构问题**（这个因子挂在链条哪一处、允许什么操作、
谁来消费），这些问题不随数值变化。

**这张清单仍然要存在的意义**：说明因子系统到底要解决什么问题——
让「每级 +多少」从 Java 常量变成数据包可声明的东西（见 §1.1），
同时保证叠加结果可复现（§2.3 固定合并顺序）、越权操作在加载期被拦住（§2.3.1）、
未知因子不炸整棵树（§2.9）。

#### 因子家族概览（只讲改链条哪一处，不列数字）

生产链条（用户 2026-11-29 裁决，互斥分支已标注）：

```
Q_actual = min(Q_supply, Q_throughput)          ← 吞吐
      ↓
C_target = G(Q_actual)                          ← 联系度目标（G 的弯曲度 = k_g）
      ↓
C ⇢ C_target                                    ← 联系度追随
      ↓
F(C, k) × V_max × M_C × η × M_o → AE/FE         ← 输出（AE 与 FE 互斥）
      ↑
      └ P_base 作为独立加性发电量介入（不是虚空能获取量）
```

| 家族 | 改链条的哪一处 | 一句话说明 |
|---|---|---|
| **吞吐** | `Q_actual` 的两个输入之一 `Q_throughput` | 决定核心每 tick 能拿到多少原料，`min()` 让供给不足与吞吐不足都不被掩盖 |
| **联系度目标** | `G`：`Q_actual → C_target` 的映射 | 决定「多少吞吐换多少联系度」，`k_g` 只管这条曲线的弯曲程度 |
| **联系度追随** | `C ⇢ C_target` 的收敛速度 | 上升速率、上升耗时、衰减耗时——决定手感迟滞，不决定上限 |
| **输出三分离** | `V_max` / `η` / `M_o` 三个独立乘子 | 上限、效率、奖励分开建模，否则「改上限」和「改效率」在数值上无法分别调 |
| **联系度放大器 `M_C`** | `M_C = 1 + B_C`，只允许 `ADD` | 见 §2.4.2——因为 `F(1)=1` 与 `k` 无关，光改 `k` 做不到「升级联系度带来的收益」 |
| **保底** | `P_base`：**独立的加性发电量** | 不是「凭空给虚空能」，而是另一条发电项，避免破坏 `V_max·F` 的语义 |
| **上限** | `cap_bonus`（升级）/ `cap_limit`（外部限制） | 见下方拆分理由，**该理由仍然成立** |

#### 联系度上限的组合公式（用户裁决，仍然成立）

```
C_max = min(cap_base + cap_bonus, cap_limit)
```

- `cap_base`：基础允许上限。允许 `OVERRIDE`（作者可整体替换基准）。
- `cap_bonus`：**升级带来的上限提升**，按 `ADD` 累加。默认无提升。
  可以超过 `cap_base`——它表示「开发者希望允许的上限」。
- `cap_limit`：**外部限制**（环境、状态、时代边界），按 `MIN` 取最严。

**为什么这样拆**：若把升级提升也放进 `MIN`，`min(基础值, 提升值) = 基础值`，
升级完全失效且**没有任何报错**——这是最难查的静默失效。

#### 输出三分离（用户裁决，取代原「输出倍率」两分离）

```
AE/FE = V_max × F(C, k) × M_C × η × M_o     （AE 与 FE 互斥，不是两路同时产）
P_base 作为独立加性项另行加入
```

- `output.max_void_energy`（`V_max`，**原 `output.base` 改名**）：基础上限，`MULTIPLY` 可放大。
- `output.efficiency`（`η`，**新增**）：转换效率，与上限分开——否则「效率翻倍」与
  「上限翻倍」在数值上无法区分，平衡时改一个必然连带另一个。
- `output.multiplier_bonus`（`M_o`）：**倍率奖励**，按 `ADD` 累加（**不是复利**）。
  节点每级 +0.5 → 2 级贡献 1.0 → 最终倍率 2.0×，**与现有数值语义一致**。
- 旧 `output.contact_exp` **已删除**，由 `output.contact_curve_k`（`F` 的曲线形状 `k`）取代。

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

### 2.4.2 `k_g` 与 `k` 是两个因子，禁止合并（用户裁决）

| 因子 | 位置 | 管什么 | 合并的后果 |
|---|---|---|---|
| `contact.log_bend`（`k_g`） | `G` 的**输入侧** | `Q_actual → C_target` 曲线的弯曲度 | 与 `k` 混为一谈后，「同样的吞吐为什么换到的联系度变了」和「同样的联系度为什么产出变了」两件事只能一起改 |
| `output.contact_curve_k`（`k`） | `F` 的**输出侧** | `C → 倍率` 曲线的弯曲度 | 同上，反向也解不开 |

两者量纲、定义域、值域都不同（一个吃 items/tick 吐 ratio，一个吃 ratio 吐倍率）。
**禁止合并**——合并会让两个本应独立的手感旋钮耦合，且没有任何数值补偿手段。

### 2.4.3 `F(1)=1` 与 `k` 无关 ⇒ 必须引入 `M_C`（用户裁决）

`F(C, k)` 用归一指数 `(e^{kC} − 1) / (e^k − 1)`，它**必然满足 `F(1)=1`**（对任意 `k`）：
曲线被设计成「联系度打满时倍率恰好为 1」，这样 `V_max` 才有明确含义。

**推论**：联系度升级（把可达到的联系度往上抬）**无法通过修改 `k` 获得收益**——
`F(1)` 恒为 1，改 `k` 只改中间段的形状，不改端点。所以必须引入独立的乘子：

```
M_C = 1 + B_C          # B_C 只允许 ADD
```

- `B_C` 是独立因子，只允许 `ADD`（累加，非复利），与 §2.4 输出家族的 `M_o` 是两个乘子。
- **`M_C` 不是「联系度数值」的替代**：它只表达「联系度投入带来的产能放大」，
  联系度本身仍按 `C ⇢ C_target` 独立演化。
- 这也解释了为什么不能把 `M_C` 折进 `F`：折进去就破坏 `F(1)=1` 这条不变量，
  而那条不变量正是 `V_max` 可解释的前提。

### 2.4.4 `Q_actual` 不得作为独立乘数再乘一次（用户裁决）

`Q_actual` 已经通过 `C_target = G(Q_actual)` 进入发电链。
若再在输出端乘一个 `Q_actual` 项，等于**同一份吞吐被计两次**，
且第二次是乘性的——数值上会随吞吐超线性膨胀，症状是「吞吐升一点，产出炸一截」，
但又不触发任何上限，非常难定位。

**契约**：`CalculationContext` 里 `Q_actual` 只以「求 `C_target` 的输入」这一身份出现，
**不提供**任何把它直接乘进 `F` 的入口。

### 2.5 阶段（Stage）

固定五个阶段，**顺序不可调换**（因子归哪个阶段见 `docs/design/FACTOR_SPEC.md`）：

```
1. THROUGHPUT      吞吐（Q_actual 的输入侧）
2. CONTACT_TARGET  联系度目标映射（G：q_reference / log_bend(k_g) / cap_*）
3. CONTACT_FOLLOW  联系度追随（C ⇢ C_target：rise_min / rise_ticks / decay_ticks）
4. OUTPUT          AE/FE 输出（V_max / η / M_o / M_C / k / P_base）
5. MISC            预留
```

**两条约束**（用户裁决）：

1. 每个因子必须明确属于哪个阶段（`FactorDef.stage` 非 null，构造时断言）。
2. **MISC 不能成为垃圾桶**。新因子如果实际属于某个已有阶段，必须放回对应阶段。
   MISC 只在确实无法归类时使用。

**为什么需要阶段**：同一因子在不同阶段被消费时，合并时机不同。
固定阶段让结果**可复现**，避免「因子叠加顺序产生不确定结果」。

> **注意 `M_C` 归 OUTPUT 而非 CONTACT_TARGET**：它乘在产出端，
> 是「联系度投入→产能」的放大器；放进 CONTACT_TARGET 会让它被误当成
> 改变 `C_target` 的因子，而它根本不参与 `G`。（分类依据见 §2.4.3。）

### 2.6 CalculationContext

> ⚠ **下面这段是 Step 3a 的「目标形态」，不是当前代码。**
> 截至 2026-11-29（Phase C 之后），`CalculationContext.java` **尚未改动**：
> 它仍是 Step 1 的 20 个组件（字段名 `outputBase` / `outputContactExp`、
> `legacyBandwidthLevel` / `legacyOutputLevel` 都还在），且新因子**零消费**。
> 本节描述的是 3a 完成后的契约。之所以先写在这里，是为了让 3a 有明确终点，
> 而不是边写边改。**读代码时不要按这段去理解现状。**

```java
record CalculationContext(
    // ---- 已合并的最终因子值（不可变；字段清单以 docs/design/FACTOR_SPEC.md 为准）----
    double contactQReference,     // k_g 相关
    double contactLogBend,        // k_g（G 的弯曲度）
    double contactCapBonus,       // cap_bonus（ADD）
    double contactCapBase,        // cap_base（OVERRIDE）
    double contactCapLimit,       // cap_limit（MIN）
    double contactRiseMin,
    int    contactRiseTicks,
    int    contactDecayTicks,
    double throughputBase,
    double throughputPerLevel,
    double outputMaxVoidEnergy,   // V_max（原 outputBase 改名）
    double outputEfficiency,      // η（新增）
    double outputMultiplierBonus, // M_o
    double outputContactCurveK,   // k（F 的曲线形状；旧 contact_exp 已删除）
    double contactAmplifier,      // M_C = 1 + B_C（只允许 ADD）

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

/** F(C,k) = (e^{kC} − 1) / (e^k − 1)；恒有 F(1)=1，与 k 无关（见 §2.4.3） */
public double contactCurve(double contact) {
    return (Math.exp(outputContactCurveK * contact) - 1.0D)
         / (Math.exp(outputContactCurveK) - 1.0D);
}

/** 虚空能产出 = V_max × F(C,k) × M_C × η × M_o（AE/FE 互斥，见 §2.4.4） */
public double voidEnergyPerTick(double contact) {
    return outputMaxVoidEnergy * contactCurve(contact)
         * contactAmplifier * outputEfficiency * (1.0D + outputMultiplierBonus);
}
```

> `P_base`（保底加性发电量）**不在** `voidEnergyPerTick()` 里，它是独立加性项，
> 由调用方另行相加——因为它不是「虚空能获取量」，混进这个乘式会破坏
> `V_max` 的语义（见 §2.4 家族表）。

`CoreMath` 只接受这个 record。**加因子 = 往这里加一个字段 + 在 `docs/design/FACTOR_SPEC.md` 加一行**，
`CoreMath` 的**计算流程本身不用改**（除非新因子真的要参与公式）。

> ✅ **`Q_actual` 不在这个 record 里，这是刻意的**（§2.4.4）：
> 它只作为 `G` 的入参流过，不存成可被输出端误用的字段。

### 2.6.1 模块贡献（Phase C 只定约定，不实现）

用户裁决：**模块可以向任意多个因子提供贡献，不存在单一全局 `moduleMultiplier`。**

一个模块可以同时改链条上的多处，例如：

```
module:overclock
  ├─ voidcore:throughput.base       +20%   (MULTIPLY)
  ├─ voidcore:contact.rise_ticks    −10%   (MIN)
  ├─ voidcore:output.contact_bonus  +15%   (ADD)
  └─ voidcore:output.efficiency     +5%    (ADD)
```

四条贡献**彼此独立**地进入合并层，按 §2.3 的固定顺序参与运算。
**没有**「模块总倍率」这种中间量——一旦引入总倍率，就无法表达
「这个模块只加效率不加上限」，也无法让两个模块的同类贡献正常累加。

#### `sourceId` 约定（现在定，避免以后改合并层）

| 来源 | `sourceId` 形式 | 例子 |
|---|---|---|
| 升级节点 | `upgrade:<nodeId>` | `upgrade:bandwidth` |
| 模块 | `module:<moduleId>` | `module:overclock` |

**关键事实：`FactorContribution` 的设计从一开始就没写死「来源只能是升级节点」。**
它的 `sourceId` 是通用 `String`（见 §2.10 的 `FactorTrace` 同款结构），
`FactorMerger` 只按 `(sourceId, op, rawValue)` 处理，**不认识来源类型**。
所以模块接入**不需要改合并层**，只需要多一个产出 `FactorContribution` 的收集器。

> 这正是 §2.1 分层里「收集层是唯一知道来源的地方」的兑现：
> 加一种来源 = 加一个收集器，不是改一层。

**本轮（Phase C）范围**：只留接口与上面两条约定。
`ModuleSourceCollector` / 模块数据格式 / 模块注册表**均不实现**（YAGNI，
与 §3.4 一致）。模块真正接入排在其内容设计定案之后，见 `docs/plan/ROADMAP.md`。


### 2.7 特殊公式：两个策略接口，不合并

用户明确指出「对数型联系度目标映射属于计算模型，不应简单视为普通数值倍率」。

链条上有**两处**需要策略接口，它们是**两个独立接口**：

#### 2.7.1 `ContactGrowthModel` — 只负责 `G(Q)`

```java
public interface ContactGrowthModel {
    ResourceLocation id();
    /** G：由输入吞吐算目标联系度（Q → C）；参数从 context 取。 */
    double targetContact(double qPerTick, CalculationContext ctx);
}
```

**职责边界**：**只管 `G`**——输入 `Q_actual`（items/tick），输出 `C_target`（ratio）。
曲线弯曲度由 `contact.log_bend`（`k_g`）控制，**不是** `output.contact_curve_k`。

实现：`LogarithmicGrowthModel`（当前）、`HyperbolicGrowthModel`（旧，留作对照）、
`LinearGrowthModel`（调试）。通过 `voidcore:contact.growth_model`
（类型 = ID 引用，规则 = `OVERRIDE`）选择，默认对数。

#### 2.7.2 `ContactValueCurve` — 只负责 `F(C)`

```java
public interface ContactValueCurve {
    ResourceLocation id();
    /** F：由联系度算虚空能获取倍率（C → 倍率）；归一曲线，须满足 F(1)=1。 */
    double valueFactor(double contact, CalculationContext ctx);
}
```

**职责边界**：**只管 `F`**——输入联系度（ratio），输出倍率（无量纲）。
曲线形状由 `output.contact_curve_k`（`k`）控制。

**实现契约（硬要求）**：任何实现都必须满足 `F(1) = 1`，与 `k` 取值无关。
这是 `V_max` 可解释的前提（§2.4.3），也是 `M_C` 必须独立存在的原因。
新增实现时这条要写成单元测试断言，而不是只写在注释里。

#### 为什么不能合并成一个接口（用户裁决）

| 维度 | `G` | `F` |
|---|---|---|
| 输入 | `Q_actual`（items/tick） | `C`（ratio, 0..C_max） |
| 输出 | `C_target`（ratio） | 倍率（无量纲） |
| 参数 | `k_g` / `q_reference` | `k` |
| 手感旋钮 | 「多少吞吐换多少联系度」 | 「满联系度时产能放大多少」 |

合并会让「调输入映射」与「调输出曲线」两个本应独立的手感旋钮耦合：
改前者必然连带后者，反之亦然，且因为没有共同的量纲，任何参数化方式都无法
把它们重新解耦。**两者不合并成单一接口。**

> **Step 状态更新**：原计划「Step 1 不实现这个接口」，现已修正为——
> **Step 3a 才接入**（见 §3.2）。Step 1 只把 `CoreMath.contactTarget` 的参数
> 改成从 Context 取，公式本身不动；Step 2 只加数据字段。
> 两个接口都在 **Step 3a** 首次落地。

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
  upgrade:bandwidth    ×3 (add)  +3.00     ← 节点效果
  module:wide_grid     ×1 (add)  +3.00     ← 模块效果
  merge rule: ADD, allowed ops [ADD, MULTIPLY, OVERRIDE], clamped: no

voidcore:output.max_void_energy = 576.00 AE/t
  default          256.00
  upgrade:output    ×2 (multiply) ×1.5     ← 每级 ×1.5 两次
  merge rule: MULTIPLY, allowed ops [MULTIPLY, OVERRIDE], clamped: no
```

> 数值与范围**只是示意**，真实值见 `docs/design/FACTOR_SPEC.md`；这里要固定的是**输出形态**：
> 每条来源都要打印 `sourceId`（`upgrade:` / `module:` 前缀），
> 否则 §2.6.1 的多来源贡献在排查时是不可见的。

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

> ⚠ **Step 3 本轮不启动。** 用户 2026-11-29 裁决：先把规格定案
> （`docs/design/FACTOR_SPEC.md` 落定、链条与因子职责写清），再动公式与消费路径。
> Step 1 / Step 2 已完成。

**Step 1 — 只加基础设施，不改任何行为** ✅ 已完成
- 新增 `FactorDef` / `FactorRegistry` / `MergeRule` / `Stage`
- 新增 `CalculationContext`（字段与当前 `Params` 一一对应）
- `CoreMath` 改成接受 `CalculationContext`，但**行为完全不变**
- 验证：现有测试全绿，实机数值与改造前逐位相同

**Step 2 — 节点声明效果** ✅ 已完成
- `UpgradeNode` 加 `effects` 字段 + Codec + 两处线格式
- `UpgradeTreeValidator` 加 4 条诊断规则（§2.9）
- 把内置节点的效果**写进 JSON**，值与代码常量一致
- 验证：`/reload` 后数值不变（说明 JSON 与硬编码等价）
- ⚠ 本 Step 遗留了一个真实缺陷，见 **§3.2.1**

**Step 3a — 公式替换（⛔ 本轮不启动）**
- `F(C)` 从 `pow(contact, exp)` 换成归一指数 `(e^{kC} − 1) / (e^k − 1)`
- 插入 `V_max` / `η` / `M_C` / `M_o` / `P_base` 五个量（`V_max` = 原 `output.base` 改名）
- 接入 §2.7 的两个策略接口（`ContactGrowthModel` / `ContactValueCurve`）
- **验证标准**：全测试绿 **+ 实机数值符合新公式的手算值**
  （不是「与改造前逐位一致」——这一步**本就要改数值**，
  验收靠手算对照，见 §3.2.2）
- 独立回滚点：回滚后回到 Step 2 的旧公式，数据格式不受影响

**Step 3b — 消费路径切换（⛔ 本轮不启动）**
- `ModifierCollector` 构建 `CalculationContext`
- 删除 `UpgradeTree.applyEffects` 的 `Math.pow(1.5, contactLevel)` 硬编码
- 删除 `CoreMath.State` 的 `bandwidthLevel` / `outputLevel`
- **验证标准**：全测试绿 **+ 实机数值与 3a 逐位一致**
  （3b 只改数据来源，不改公式，所以这里必须是位级相等）
- 独立回滚点：回滚后回到 3a 的取值方式

> **为什么 3a / 3b 必须分开**：两步的验收标准**互相矛盾**——
> 3a 要求数值**变**（符合新手算值），3b 要求数值**不变**（逐位一致）。
> 合在一起做，一个数值异常永远分不清是「公式替换错了」还是
> 「消费路径接错了」，而这两处的排查手段完全不同。

**Step 4 — 加调试命令（⛔ 本轮不启动）**
- `/voidcore factors` + `FactorTrace`
- 验证：输出能对上 Step 2 的 JSON 值

**每步都能独立构建、独立验证、独立回滚。** 任何一步发现问题，停在那一步。

#### 3.2.1 Step 2 数据链事故与修复（真实发生，非假设）

**现象**：`UpgradeNodeCodec.withId`（`UpgradeNodeCodec.java:263`）与
`UpgradeNodeLoader.withSource`（`UpgradeNodeLoader.java:225`）在重建 record 时
用了 **16 参构造器**，把 `effects` 丢成空列表。
后果：**JSON 里写的效果永远到不了校验器**——校验器看到的是空列表，
自然一条诊断都不报，而节点看起来完全正常。

**为什么几百个测试都没发现**：`test` 源集**零 DFU / 零 MC**
（`build.gradle` 的硬约束），**没有任何测试真的解析过节点 JSON**。
现有测试要么直接 `new UpgradeNode(...)` 传 effects，要么只测
`NodeEffect.validate(...)` 这种纯函数——两者都绕过 Codec 与 Loader，
所以「接线断了」这件事在测试里根本不可达。

本项目已有先例：`UpgradeNodeCodecTest` 就是因为同一个原因被删除的
（见 `CostEntryCodecTest` 的注释）。这次是同一类缺陷的第二次出现。

> 更隐蔽的是：record 有一个 16 参兼容重载（见 `NodeEffectTest`
> 「升级节点的 16 参构造器给出空 effects」用例），编译器会**静默选中它**
> 并补 `List.of()`。所以漏字段是**合法代码**，不会编译报错。

**修复方向**：

1. **两处都转发 `effects`**——`withId` / `withSource` 逐字段重建时补上
   `n.effects()` / `node.effects()`。
2. **新增源码文本契约测试**：沿用 `UpgradeBuyRequestChannelTest.readCode`
   的去注释模式，断言这两个方法的构造器参数里出现 `effects()`。
   这样做的理由——这类缺陷**编译期看不出、单测测不到、只在实机或联机时暴露**
   （症状是「升级买了但没效果」），唯一能在 CI 里守住的就是源码文本契约。
   `readCode` 是必需的：两处方法的 javadoc 恰好会解释「别再漏 effects」，
   全文扫描会把**解释本身**判成违规（这正是 `readCode` 注释里写明的理由）。
3. **附带修正（必须一起做，否则是假修复）**：

   | 问题 | 真相 | 只改一半的后果 |
   |---|---|---|
   | 线格式加了 `effects` 但协议版本没升 | 追加字段意味着旧客户端读完 `costs` 就把 `effects` 的字节当成下一个节点 id 读，**整包串位**，症状是「解析出一堆不存在的节点」 | 联机时静默错位，且客户端解析出的是一批「不存在的节点」 |
   | `UpgradeTreeSyncPayload.PROTOCOL_VERSION` 是**死代码**（零引用） | 真正传给 `event.registrar(...)` 的是 `UpgradeTreeSyncSender.PAYLOAD_VERSION` | **只改前者等于假修复**：值改了但没人读 |
   | 两份版本真相 | 现已统一：`UpgradeTreeSyncSender` 直接引用 `UpgradeTreeSyncPayload.PROTOCOL_VERSION`，升号只有一个地方 | 下次升号还会改错 |

   **已查证**：NeoForge 在握手阶段协商通道版本，`NetworkComponentNegotiator`
   发现两端版本字符串不等即判定 `version.mismatch`，下发
   `ModdedNetworkSetupFailedPayload` 并断开（带可读原因）。
   所以升号之后**不需要**写「按版本分支解码」的兼容层——版本号本身就是拒绝条件。

4. **体积预算修正**：`NodeEffectWire.MAX_EFFECTS` 原为 **1024**，
   单个效果约 20 字节（factor 字符串 + op 存在位 + double），
   单节点最多膨胀到几十 KB；与 `MAX_NODES = 2048` 相乘会撞破
   Minecraft 的 **2 MiB** 包上限。已收紧到 **32** 并重算预算
   （`UpgradeTreeSyncSizeBudgetTest` 守住这条，`MAX_NODES` 也从 4096 降到 2048）。

#### 3.2.2 为什么 3a 的验收是「手算值」而不是「逐位一致」

Step 1 的黄金值测试（第五部分）要求改造前后**逐位相等**，因为 Step 1 不改行为。
但 3a **本就要改数值**：`pow(contact, exp)` 与 `(e^{kC}−1)/(e^k−1)` 不是同一个函数，
`V_max·F·M_C·η·M_o` 也不是 `maxAe·(1+bonus)` 的同构形式。

所以 3a 的验收只能是**手算对照**：给定固定的 `(C, k, V_max, η, M_C, M_o)`，
在文档里算出期望值，测试断言 `assertEquals(期望, 实际, 1e-9)`。
这比「与旧值比较」更严——旧值对照只能证明「变了或没变」，
手算对照能证明「变对了」。

### 3.3 输出倍率语义差异（已裁决：选 A）

**输出倍率的旧语义 vs MULTIPLY 语义**

```
现状（写死）：maxAe × (1 + 0.5 × level)     level=1 → 1.5×   level=2 → 2.0×   level=3 → 2.5×
MULTIPLY 每级 ×1.5：                         level=1 → 1.5×   level=2 → 2.25×  level=3 → 3.375×
```

两个 +50% 在复利下是 +125%，在线性下是 +100%。**差 12.5%（level 2）。**

三个选择：

| 选项 | 做法 | 结论 |
|---|---|---|
| **A** | 用 `ADD` 累加：`V_max × (1 + Σ bonus)`，线性 | ✅ **已采纳**（见 §5.1 裁决 #1，落地为 `output.multiplier_bonus`，只允许 `ADD`） |
| B | 用 `MULTIPLY` 复利 | ❌ 会改变现有数值，属于重新平衡，不在本架构升级范围 |
| C | 保留 `outputBonusPerLevel` 特例不走因子系统 | ❌ 等于承认「有一个因子永远是硬编码」，违背 §1.1 的初衷 |

> 本节保留作为**决策留痕**：B 的数值差 12.5% 是当初排除它的依据，
> 将来若有人主张改复利，要看到这条已有结论而不是重新讨论。
> ⚠ Step 3a 会把 `maxAe` 改名为 `V_max`，倍率项仍是 `1 + Σ bonus`（选 A），
> 这一条**不随 3a 改变**。

### 3.4 明确不做的事

- ❌ 不改 `UpgradeLevels` 存档格式（`Map<id, level>` 够用）
- ❌ 不改 `UpgradePurchaseGate`（fail-closed / 幂等与本改造正交）
- ❌ 不改数据包目录结构与 Registry 键
- ❌ 不为「可能将来需要」的因子预留字段（YAGNI）
- ❌ 不把 `CoreMath` 的公式本身数据化（用户明确：特殊公式走策略接口，不是 JSON）
- ❌ **本轮不实现模块系统**（§2.6.1 只留约定）
- ❌ **本轮不启动 Step 3a / 3b**（§3.2）
- ❌ **不做单一全局 `moduleMultiplier`**（§2.6.1，用户裁决）

---

## 第四部分：测试计划

用户列出的 8 项，对应到具体测试：

| 要求 | 测试 |
|---|---|
| 多个相同因子的叠加 | 同一 factor 出现 3 次 `add`，验证累加；3 次 `multiply`，验证连乘 |
| 不同合并规则 | 5 种规则各一个用例，含 MIN/MAX/OVERRIDE 的边界 |
| 多来源效果叠加 | 节点（`upgrade:`）+ 模块（`module:`）两个来源同时作用（§2.6.1） |
| 因子缺省值 | 无任何效果时取 `FactorDef.defaultValue` |
| 非法值/边界值 | value = NaN / ±Inf / 越界 → 夹取或隔离 |
| **因子新增后旧存档兼容** | 旧存档只有 3 个节点等级，新增因子取默认值，等级不丢 |
| 计算结果确定性 | 同输入两次得完全相同结果（已有 `CoreMath` 类似测试，扩展） |
| 特殊公式与普通因子协同 | 换 `ContactGrowthModel` 时，`q_reference` 等因子仍生效 |

另加项目特有（越靠后越是「踩过坑才加的」）：

- **未知因子隔离而非炸树**（§2.9 的 `UNKNOWN_FACTOR` 路径）
- **两处线格式字段顺序一致**（`NODE_CODEC` vs `STREAM_CODEC`，已踩过这个坑）
- **`F(1) = 1` 与 `k` 无关**（§2.4.3）：对多个 `k` 取值断言 `F(1)` 恒为 1。
  这条守住 `M_C` 必须存在的理由——若哪天有人「优化」掉 `M_C`，
  这个测试会说明它不是冗余。
- **`Q_actual` 不出现在输出乘式里**（§2.4.4）：源码文本契约测试，
  断言 `voidEnergyPerTick` 一类输出路径不引用 `qActual` / `throughputBase`。
- **`effects` 接线不被 record 重建丢掉**（§3.2.1）：源码文本契约测试，
  用 `readCode` 去注释后断言 `withId` / `withSource` 的构造器调用含 `effects()`。
  这是本项目**唯一**能在 CI 里守住这类缺陷的手段（test 源集零 MC，无法真解析 JSON）。
- **协议版本只有一个真相**（§3.2.1）：断言 `UpgradeTreeSyncSender` 不再自带
  `PAYLOAD_VERSION = "..."` 常量，而是引用 `UpgradeTreeSyncPayload.PROTOCOL_VERSION`。

---

## 第五部分：裁决结果

### 5.1 2026-11-29 第一批裁决（已落地）

| # | 问题 | 裁决 | 落地位置 |
|---|---|---|---|
| 1 | 输出倍率用 `ADD` 还是 `MULTIPLY` | **`ADD`**（保持现有 2.0× 数值语义） | §2.4 `output.multiplier_bonus`，只允许 `ADD` |
| 2 | 阶段数量 | **5 个够用**；MISC 不得成为垃圾桶 | §2.5 |
| 3 | 节点效果乘 `level` | **是，但按 op 区分语义**（ADD 线性 / MULTIPLY 幂次 / MIN·MAX·OVERRIDE 不乘） | §2.4.1 |
| 4 | 模块效果 | **只留接口不做**；来源设计不写死为只有节点 | §2.6.1 + 约定 `sourceId` 前缀 |

### 5.2 2026-11-29 第二批裁决：生产链条与因子职责（本轮）

| # | 问题 | 裁决 | 落地位置 |
|---|---|---|---|
| 5 | 生产链条 | `Q_actual=min(Q_supply,Q_throughput) → C_target=G → C⇢C_target → F(C,k) → V_max·F·M_C·η·M_o → AE/FE`（互斥） | §2.4 家族表 |
| 6 | 联系度升级怎么才有收益 | `F(1)=1` 与 `k` 无关 ⇒ 必须引入独立 `M_C = 1 + B_C`，只允许 `ADD` | §2.4.3 |
| 7 | `Q_actual` 能否再乘一次 | **不得**；它已通过 `C_target` 进入发电 | §2.4.4 |
| 8 | `k_g` 与 `k` 能否合并 | **禁止合并**，两个因子 | §2.4.2 |
| 9 | `P_base` 是什么 | **独立的加性发电量**，不是虚空能获取量 | §2.4 家族表 |
| 10 | 输出怎么拆 | 三分离：`max_void_energy`(V_max) / `efficiency`(η) / `multiplier_bonus`(M_o)；旧 `contact_exp` 删除，由 `contact_curve_k` 取代 | §2.4 |
| 11 | 模块能不能给多个因子 | **能，任意多个**；不存在单一全局 `moduleMultiplier` | §2.6.1 |
| 12 | `G` 与 `F` 要不要合成一个接口 | **分开**：`ContactGrowthModel` / `ContactValueCurve` | §2.7 |
| 13 | 数值真相放哪 | **只在 `docs/design/FACTOR_SPEC.md`**；本文不存数值 | §2.4 |
| 14 | Step 3 是否启动 | **本轮不启动**，先定规格；且拆成 3a/3b 独立验收 | §3.2 |

### 5.3 用户额外修正的设计（已并入，仍然成立）

**① `contact.max` 拆成三因子**

```
C_max = min(cap_base + cap_bonus, cap_limit)
```

- `cap_bonus`（升级提升）走 `ADD` —— 否则 `min(基础值, 提升值) = 基础值`，升级静默失效
- `cap_limit`（外部限制）走 `MIN` —— 多个限制取最严
- `cap_base`（基础基准）走 `OVERRIDE` —— 作者可整体替换

**② 每个因子必须声明允许的操作集合**

`FactorDef.allowedOps`，数据包写了不在集合里的 op → **加载期隔离该节点**，
错误码 `FACTOR_OP_NOT_ALLOWED`，不是运行时静默忽略。

**③ 等级语义按 op 区分，不统一乘等级**（§2.4.1，仍然成立）

**④ MISC 不得当垃圾桶**（§2.5，仍然成立）

### 5.4 硬性实施要求（用户裁决）

1. **每一步单独提交**；出现行为变化立即停止，不继续下一步。
2. **Step 1 的验收不能只有单元测试通过**，还必须确认**旧公式输出逐位一致**，
   特别是浮点运算顺序与取整行为。
3. **Step 3a 与 3b 的验收标准不同**（3a 要变、3b 要不变），见 §3.2 / §3.2.2。

> 落实方式：Step 1 会加一个「黄金值测试」——在改造前用当前代码跑出一批
> `(输入状态, consumed) → (contact, ema, aePerTick)` 的采样结果并**硬编码进测试**，
> 改造后必须逐位相等（`assertEquals` 无 delta，或 delta ≤ 1e-15）。
> 这比「跑通现有测试」严格得多：那些测试用的是 `delta = 1e-6`。

---

## 附：研究方法的执行记录

按项目约定「先官方源码 → 再 API 文档 → 再调用链 → 最后反编译」：

| 结论 | 依据 |
|---|---|
| `UpgradeNode` 无 `effects` 字段 | 读 `UpgradeNode.java:91-101` 的 record 组件 + grep Codec（**官方源码**） |
| Codec 12 个字段全为拓扑/元数据 | 读 `UpgradeNodeCodec.java` 的 `fieldOf` 列表（**官方源码**） |
| 三个因子各自硬编码 | grep `Math.pow(1.5`, `bandwidthBase +`, `outputBonusPerLevel *`（**官方源码**） |
| 存档是 `Map<id,level>` | 读 `UpgradeLevels.java` + `docs/design/SAVE_MIGRATION_CONTRACT.md`（**项目文档**） |
| `quarantined()` 可承载未知因子 | 读 `UpgradeTreeSnapshot.java:261` + `UpgradeTreeValidator` 隔离逻辑（**官方源码**） |
| §3.2.1 事故：`withId` 曾漏 `effects` | 读 `UpgradeNodeCodec.java:255-268`（javadoc 已记录该缺陷）+ `UpgradeNodeLoader.java:225-239`（**官方源码**） |
| §3.2.1 16 参兼容重载会静默补空列表 | `NodeEffectTest` 用例「升级节点的 16 参构造器给出空 effects」+ 源码注释（**官方源码**） |
| §3.2.1 test 源集零 MC/DFU ⇒ 无测试真解析 JSON | 读 `build.gradle` 的 test 源集依赖块 + `CostEntryCodecTest` 关于 `UpgradeNodeCodecTest` 被删的注释（**项目文档 + 官方源码**） |
| §3.2.1 版本真相统一 | 读 `UpgradeTreeSyncPayload.java:70-94`（已升到 `"2"`）+ `UpgradeTreeSyncSender.java:96-124`（改为引用前者，本类不再自带常量）（**官方源码**） |
| §3.2.1 `MAX_EFFECTS` 已收紧到 32 | 读 `NodeEffectWire.java:52`（**官方源码**） |
| §3.2.1 2 MiB 包上限 / `MAX_NODES=2048` | `UpgradeTreeSyncSizeBudgetTest` 的 `PACKET_LIMIT` 与断言（**项目文档**） |
| `readCode` 去注释模式存在且理由成立 | 读 `UpgradeBuyRequestChannelTest.java:45-67`（**官方源码**） |

**未使用反编译。** 所有结论都能在源码里定位到行。
