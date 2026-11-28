# 升级成本模型设计

- 更新：2026-11-28
- 状态：**设计阶段，未实现**
- 前置：`ENERGY_ECONOMY_MODEL.md`、`ENERGY_ECONOMY_RESULTS.md`
- 审计报告：`UPGRADE_COST_AUDIT.md`、`COST_DATAFORM_RESEARCH.md`

---

## 0. 先讲清一件事：成本数据化 ≠ 成本价值评估

用户裁决明确区分了这两件事，它们是**不同阶段的任务**：

| | 成本数据化 | 成本价值评估 |
|---|---|---|
| 回答 | 这个升级**要什么材料、多少个** | 这些材料**之间怎么比较** |
| 产物 | `UpgradeCost` 的数据结构与 Codec | 资源权重表 `w_i` |
| 难度 | 工程问题（Codec + 校验） | 经济问题（需要产业分析） |
| 本阶段 | ✅ 做 | ❌ 不做（留给阶段 4） |

**混在一起的后果**：为了让「成本可比」而把材料强行换算成一个数字，
会丢失「这个升级要 3 种材料」这个信息，而后者才是整合包作者关心的。

---

## 1. 三层结构（用户裁决 §二）

### 1.1 第一层：成本定义（要什么）

每个节点、每个等级显式配置：

```json
{
  "levels": [
    { "costs": [ { "item": "minecraft:flint", "count": 8 } ] },
    { "costs": [ { "item": "#c:ingots/copper", "count": 16 } ] },
    { "costs": [ { "item": "minecraft:iron_ingot", "count": 24 } ] }
  ]
}
```

**原则**（用户裁决）：

| # | 原则 | 理由 |
|---|---|---|
| 1 | 按节点、按等级显式配置 | 不做成本曲线公式 |
| 2 | 支持具体物品**与**物品标签 | 整合包必须能用标签 |
| 3 | **不引入**成本曲线公式 | 公式会限制作者表达 |
| 4 | **不允许**任意脚本 / Java 类名参与 | 安全与可预测性 |
| 5 | 未知标签 / 负数 / 空成本 → **加载期明确诊断** | 不静默 |

### 1.2 第二层：成本向量（不能直接相加）

**这是整个设计最重要的认识**：

```
Cost = (8 燧石, 16 铜锭, 4 红石)
```

**不能**把它们加起来说「28 单位成本」。10 个燧石、10 个铁锭、10 个下界之星
都被表示为「10 个物品」，但经济成本天差地别。

所以成本首先是**资源向量**：

```
Cost = (c₁, c₂, …, cₙ)
```

只有等资源权重 `w_i` 建立后，才能算加权和：

```
Cost_weighted = Σ cᵢ · wᵢ
```

### 1.3 第三层：投资效率（用真实成本衡量收益）

```
ROI = (相对基准方案新增的累计能源) / (升级投资的加权成本)
```

**前提**：需要 `w_i`。没有权重表，`ROI` 无从计算。

---

## 2. 一个必须强调的区分：燃料价值 ≠ 成本权重

用户裁决：

> **资源权重不能直接复用之前的燃料价值 `V(input)`。**

| | 燃料价值 `V(input)` | 成本权重 `w_i` |
|---|---|---|
| 描述什么 | 物质对**虚空联系上限**的贡献 | 玩家**获取它需要付出的代价** |
| 单位 | 无量纲档位（1 / 4 / 16） | 经济权重 |
| 方向 | 越稀有 → 联系上限越高 | 越稀有 → 权重越大 |
| 用在哪 | `C_target = G(V_fuel)` | `Cost_weighted = Σ cᵢwᵢ` |

**两者可能相关（稀有材料通常既高价值又高成本），但绝不能共用一张表。**

否则会出现荒谬结论：用下界之星当燃料「很值」，因为它同时被算成「很贵」。

---

## 3. 时间模型的拆分（用户裁决 §三）

```
T_total = T_investment + T_contact
```

| 分量 | 含义 | 谁控制 |
|---|---|---|
| `T_investment` | 收集材料、制作、购买升级的时间 | **成本** |
| `T_contact` | 已有吞吐与燃料后，建立联系的时间 | **`r0`** |

**这意味着**：

> 不能再用「玩家 30–60 分钟达到 50% 联系」**同时**反推 `r0` 和升级成本。

必须分别回答三个问题：

| # | 问题 | 由谁回答 |
|---|---|---|
| 1 | 有某吞吐/燃料等级后，多久达到目标联系？ | 能源模拟器（已回答） |
| 2 | 普通玩家多久能收集到这些材料？ | **产业分析**（未做） |
| 3 | 两者相加，从开局到 50% 的总时间？ | 两者相加 |

**问题 2 目前完全空白。** 这是 `T_investment` 无法估算的根本原因，
也是「成本权重 `w_i`」为什么必须单独做一次研究。

---

## 4. 待审计确认的事项（阶段 1）

以下都由 `UPGRADE_COST_AUDIT.md` 与 `COST_DATAFORM_RESEARCH.md` 回答，
本节只列出**需要被回答**的清单：

### 4.1 实现现状

| # | 问题 |
|---|---|
| 1 | `UpgradeCost` 现在的字段能表达「多物品」吗？能表达「标签」吗？ |
| 2 | 有没有 Codec？能否数据包化？ |
| 3 | 成本从哪来？是不是全部 `flint × 1` 占位？ |
| 4 | 支付流程的双通道（ME / 背包）如何保证原子性？有无回滚？ |

### 4.1.5 🔴 已确认的关键限制（2026-11-28 实证）

**`ItemStack.CODEC` 的 count 上限是 99，不能用于成本。**

证据（`net/minecraft/world/item/ItemStack.java:107`）：

```java
ExtraCodecs.intRange(1, 99).fieldOf("count").orElse(1).forGetter(ItemStack::getCount),
```

后果：

| 成本量 | `ItemStack.CODEC` |
|---|---|
| 1–99 | ✅ |
| 100+ | ❌ **解析失败** |

且 `STREAM_CODEC` **不受此限**（网络用 `readInt`），会出现
「存档能存、JSON 不能写」的分裂。

**结论：成本必须自定义 `CostEntry`，不能用 `ItemStack.CODEC`。**
详见 `COST_DATAFORM_RESEARCH.md` §1。

### 4.1.6 加载器的 `RegistryOps` 约束（2026-11-28 实证）

`UpgradeNodeLoader.java:92` 使用的是裸 `JsonOps.INSTANCE`：

```java
var result = UpgradeNodeCodec.codecWithId(nodeId).parse(JsonOps.INSTANCE, json);
```

**后果**：加载期拿不到 `RegistryAccess`，所以任何需要注册表查询的 Codec 都不能用：

| Codec | 能否在加载期用 |
|---|---|
| `ItemStack.CODEC` | ❌ 需要 `RegistryOps` |
| `Ingredient` | ❌ 需要 `RegistryOps` |
| `HolderSet` 相关 | ❌ 需要 `RegistryOps` |
| **`TagKey.codec(...)`** | ✅ **只做 ResourceLocation 解析，不需要注册表** |
| `ResourceLocation.CODEC` | ✅ |

**这直接决定了成本的数据结构**：成本项必须**只存 `ResourceLocation` 纯值**，
把注册表查询推迟到支付时刻（支付时一定在服务端运行时，注册表可用）。

### 4.1.7 可选的架构升级（需裁决）

NeoForge 提供 `ContextAwareReloadListener`
（`net/neoforged/neoforge/resource/ContextAwareReloadListener.java`）：

```java
public abstract class ContextAwareReloadListener implements PreparableReloadListener {
    public void injectContext(ICondition.IContext context, HolderLookup.Provider registryLookup) { ... }
}
```

它提供 `HolderLookup.Provider`，可以构造 `RegistryOps`，从而：

| 能力 | 现在 | 改继承后 |
|---|---|---|
| `TagKey` 成本 | ✅ | ✅ |
| `ItemStack.CODEC` | ❌ | ⚠️ 可用了，但仍有 99 上限 |
| **`neoforge:conditions`**（整合包条件禁用） | ❌ **完全不识别** | ✅ |

**这是一个待裁决的架构选择**，不在本阶段实施：

- **改**：获得条件支持，但 `UpgradeNodeLoader` 的继承链要变（影响 `ModUpgradeNodes`、`VoidCore` 的挂载）
- **不改**：成本只用 `TagKey` 纯值 + 支付时查询，条件禁用靠**整节点覆盖**（现有 Loader 已支持数据包优先级）

> ⚠️ 本阶段**不做这个决策**。它属于下一步实现阶段的架构选择，
> 且会影响已完成的客户端同步链路（`UpgradeNodeLoader` 是当前唯一的数据入口）。

### 4.2 技术可行性

| # | 问题 |
|---|---|
| 5 | `ItemStack.CODEC` 需要 `RegistryOps` 吗？在 gen 阶段与加载阶段行为是否一致？ |
| 6 | `TagKey<Item>` vs `HolderSet<Item>`，哪个更适合做成本？ |
| 7 | 有没有现成类型能表达「物品 或 标签」（`Ingredient` / `SizedIngredient`）？ |
| 8 | NeoForge 的 `ConditionalOps` 能否让整合包按条件替换成本？ |

### 4.3 六条需求的可行性判定

| # | 需求 | 判定 |
|---|---|---|
| 1 | 多个物品成本 | 待定 |
| 2 | **物品标签** | 待定（这是硬需求） |
| 3 | 不同等级不同成本 | 待定 |
| 4 | 整合包替换材料 | 待定 |
| 5 | 非物品资源（AE / 能量） | 待定 |
| 6 | 加载期诊断（未知标签/负数/空） | 待定 |

---

## 5. 本阶段不做什么

| 不做的 | 原因 |
|---|---|
| 不改 `UpgradeCost` 代码 | 用户要求：先设计再实现 |
| 不定具体材料与数量 | 那是内容设计，依赖 `T_investment` 研究 |
| 不建立资源权重 `w_i` | 属阶段 4，需要产业分析 |
| 不重跑能源模拟 | 成本接入后才能重跑（阶段 5–6） |
| **不动能源生产模型** | 用户裁决：两件事同时改会让结果无法归因 |

---

## 6. 交付顺序（用户裁决 §四）

| 阶段 | 工作 | 交付物 | 状态 |
|---|---|---|---|
| 1 | 审计现有 `UpgradeCost` 与支付流程 | `UPGRADE_COST_AUDIT.md` | 进行中 |
| 2 | 设计数据结构 / 标签语义 / 验证规则 | 本文档定稿 | 进行中 |
| 3 | 建立成本数据集 | 成本配置样例 | 未开始 |
| 4 | 设计资源价值评估 | 资源价值表 | 未开始 |
| 5 | 接入经济模拟器 | 成本感知模拟 | 未开始 |
| 6 | 重跑 C 阶段 | 更新报告 | 未开始 |
