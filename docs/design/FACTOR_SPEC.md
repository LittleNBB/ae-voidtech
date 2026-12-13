# FACTOR_SPEC.md — 数值因子权威规格表

> **时效：B 局部过期** · 更新 2026-11-29 · 复核 2026-12-06 · 基准 `cc8eae2`
>
> **已过期**：开头「状态：**实现未启动**」—— 实现**早已落地**：
> `FactorRegistry`（因子注册与范围夹取）、`FactorMerger`（按 `MergeRule` 合并）、
> `ModifierCollector`（从等级收集贡献 → Context）、`CalculationContext`（`CoreMath` 唯一入参）。
>
> **仍然有效**：本文的**因子表本身**（id、类型、默认值、允许的合并操作、范围）
> 仍是增删改因子的参照 —— 但**具体数值以 `FactorRegistry` 代码为准**。
>
> 🔴 **复核发现的断链**：`contact.cap_bonus` 在 `FactorRegistry` 里注册正常、
> 13 个节点 JSON 也声明了它，但 `ModifierCollector.java:330` 在装配 Context 时
> 把它写死为 `0.0D` → **该因子当前不生效**。见 `STATUS.md` §6.2。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：**2026-11-29**（**「实现未启动」的说法已过期**）
- 状态：**规格已定案 / 实现未启动**（Step 3 本轮不做，见 §5）
- 进度：**Step A 已执行**（2026-11-29）——原 3 处 `OPEN` 项已由用户正式裁决并回写本文档与代码，当前**无 `OPEN` 项**。
- 定位：后续**所有**数值因子增删改的**唯一权威表**。代码与本文档冲突时，先改文档、再改代码，或在本文档记下偏离理由。
- 上级文档：`docs/design/MODIFIER_ARCHITECTURE.md`（分层与合并规则）、`docs/design/CONTACT_MODEL.md`（联系度模型现状）、`docs/plan/ROADMAP.md`（A/B/C 判档）
- 事实依据：本文档所有「现状」结论都来自源码，逐条给出 `path:line`。

> **部分过期（2026-11-30）**：当前实现的因子数量、默认值与实际消费位置以 `POWER_CALCULATION_MODEL.md` §8 和 `FactorRegistry.java` 为准。本文旧表中的 `throughput.per_level` 已退役，`throughput.base` 实际为 20，`MULTIPLY_RAW` 已实现；联系度因子的注册值与生产消费值目前尚未全部接通。

---

## 〇、开工前必须读到的三条声明

### 声明 1：本表是**结构规格**，不是数值平衡

表里的默认值（`1.0`、`256`、`0.005`、`20000`……）**全部只是「让系统可运行」的占位值**，不是平衡结论。它们的作用只有一个：让 `FactorRegistry` 能通过构造期断言、让测试有可断言的黄金值、让实机验证能跑起来。

判断依据来自 `docs/plan/ROADMAP.md:16`：「**当前阶段的判据只有一条：每个系统「能不能跑通」**」，以及 `docs/plan/ROADMAP.md:28` 的判档提问——「不做的后果是『系统跑不通』还是『不够好看/不够丰富』？」。

因此：**任何以「这个数不合理」为理由改动本表的提案，都属于 B 档，应当先记进 `docs/plan/ROADMAP.md` 第四章，不排队。**

### 声明 2：数值收敛属 B 档

引用 `docs/plan/ROADMAP.md:20-29` 的三档判据：

| 档 | 含义（原文） | 本表相关的内容 |
|---|---|---|
| A 系统架构级 | 系统是否**存在并可运行** | 因子是否存在、是否被消费、公式是否接通 |
| **B 内容优化级** | 材料选择、**成本数值**、节点内容量、原理文本 | **默认值调到多少、`Q_ref` 该是 64 还是百万、曲线多陡** |
| C 表现优化级 | 面板显示、布局微调、动画、音效 | GUI 上怎么显示这些因子的贡献 |

一句话：**本表保证「链条通」，不保证「链条爽」。** 后者是 B 档，收尾时做。

### 声明 3：标 `OPEN` 的项是**待裁决**，不是已定案数值

> **现状更新（Step A，2026-11-29）**：本文档曾经有 3 处 `OPEN`（`output.contact_curve_k` 的默认值/操作集/范围、`output.efficiency` 的下界 `ε`）。这 3 处已由用户于 **2026-11-29 正式裁决**，现已全部回写为裁决值，**当前文档内无 `OPEN` 项**。

下面的规则保留，用于将来新出现的待裁决项：

本文档出现 `OPEN` 的格子，代表：

1. 用户**尚未裁决**该数值；
2. 任何 agent **不得**自行填入一个「看起来合理」的数字；
3. 任何 agent **不得**据 `OPEN` 项启动 Step 3 的实现（缺了它 `FactorRegistry` 根本注册不进去，见 §2.4）；
4. 需要推进时，先回来把 `OPEN` 改成裁决值，再动代码。

---

## 〇·五、三个必须分开的概念（2026-11-29 M2-061 裁决）

> **这一节是理解后续所有内容的前提。** 之前的设计把「升级节点有等级、等级影响数值」
> 当成基本假设，M2-061 推翻了这个假设。

| 概念 | 定义 | 唯一标识 | 生命周期 |
|---|---|---|---|
| **节点实例** | 升级树里一个可购买对象 | `nodeId` | `purchased: false → true`，**一次性** |
| **效果贡献** | 节点购买后向某个因子提供的贡献 | `(nodeId, factorId)` | 与节点同时诞生 |
| **计算参数** | 多个贡献按聚合规则算出的最终值 | `factorId` | 每 tick 重新合并 |

### 关键推论（四条）

1. **节点是一次性的**：一个 `nodeId` 只能买一次，`purchased` 只有 false→true。
   **没有「升到 2 级/3 级」这回事。**
2. **同一效果可由多个节点贡献**：`throughput.batch_bonus` 可以被 5 个不同节点各 +10，
   累加得 +50。**相同 factorId 绝不去重。**
3. **一个节点可以贡献多个因子**：一个节点可以同时加基数、加比例、降间隔。
4. **计算层不知道节点**：`CoreMath` 只接收合并后的标量，不知道值来自哪个节点、哪个时代。

### 为什么必须放弃 `level`

旧语义 `value × level`（ADD）与 `value ^ level`（MULTIPLY）在「一次性购买」下全部退化：
`level` 恒为 0 或 1 时，`×1` 与 `^1` 都等于原值，等级这个概念就没有存在的意义。

**所以 `level` 不是「暂时保留」，而是从计算层彻底移除。** `max_level` 从数据格式退役。

> **旧存档迁移**（仅设计说明，本轮不实现）：旧等级 `0 → false`，`>= 1 → true`。
> 已买 3 级的玩家迁移后只算「买过」。用户明确「现在只有我在开发，没有别的玩家」，
> 这条迁移将来做成一次性、可丢弃的代码即可。

---

## 一、定案生产链条

这一节是「因子的作用位置」的全局图。因子表（§2）只是给这张图的每个旋钮起名字。

### 1.1 公式（定案）

```
Q_actual = min(Q_supply, Q_throughput)                      ①
C_target = C_max · ln(1 + k_g·Q_actual) / ln(1 + k_g·Q_ref)  ②
C        ⇢ C_target                                          （平滑追随，上升快下降慢）
F(C, k)  = (e^{kC} − 1) / (e^k − 1)      F(0)=0, F(1)=1      ③
M_C = 1 + B_C                                               ④
M_o = 1 + B_o
P_AE     = P_base + V_max · F(C,k) · M_C · η · M_o           ⑤
P_FE     = (P_AE 的可转换部分) · r_FE                        ⑥
```

其中：

| 符号 | 含义 | 载体（因子 id） | 所在环节 |
|---|---|---|---|
| `Q_supply` | 玩家实际喂料速度（EMA 平滑后） | 观测值，不是因子 | ① |
| `Q_throughput` | 核心的处理能力上限（带宽） | `throughput.base` / `throughput.per_level` | ① |
| `Q_actual` | 真正进入联系度映射的吞吐 | 派生量，**不是因子** | ①→② |
| `Q_ref` | 达到 `C_max` 所需的参考吞吐（横轴尺度） | `contact.q_reference` | ② |
| `k_g` | 对数映射的弯曲度（**G 的 k**） | `contact.log_bend` | ② |
| `C_max` | 联系度上限 | `contact.cap_base` / `cap_bonus` / `cap_limit` 组合 | ② |
| `C` | 当前联系度 | 运行期状态（带上升/下降速率） | ③ |
| `k` | 输出曲线的形状参数（**F 的 k**） | `output.contact_curve_k` | ③ |
| `B_C` | 联系度升级带来的增量倍率 | `output.contact_bonus` | ④ |
| `B_o` | 输出升级带来的增量倍率 | `output.multiplier_bonus` | ④ |
| `V_max` | 输出上限的尺度 | `output.max_void_energy` | ⑤ |
| `η` | 效率（损耗/加成） | `output.efficiency` | ⑤ |
| `P_base` | **独立保底发电量**（不是虚空能获取量） | `output.base_ae` | ⑤ |
| `r_FE` | AE→FE 转换比 | 输出目标切换（`OVERRIDE` 语义） | ⑥ |

**关于 `C_max` 的组合公式**（现有实现，`CalculationContext.java:86-88`）：

```
C_max = min(cap_base + cap_bonus, cap_limit)
```

**关于「AE/FE 互斥」**：`P_FE` 不是额外的一路收益，它是 `P_AE` 的**可转换部分**换算过去。同一条生产来源只能领取一次——若允许 AE 与 FE 各自按 `P_AE` 全额结算，等于凭空多出一份能量，违反 §1.2 第 6 条不变式。

### 1.2 六条不变式（用户已裁决，不可协商）

| # | 不变式 | 为什么（违反后的可观测后果） |
|---|---|---|
| 1 | `C=0` 时仍有基础输出（`P_base`） | 断料即归零等于「核心变成一次性开关」，`docs/plan/SYSTEM_VERIFICATION.md:89` 的 V5 通过标准明确要求「最终稳定在 `baseAePerTick`，不是 0」 |
| 2 | `C=1` 时，联系度升级仍然有效（靠 `M_C`，不靠 `k`） | 因为 `F(1)=1` 恒成立且与 `k` 无关，若升级只改 `k`，满联系度玩家买升级后数值完全不动（详见 ADR-F1） |
| 3 | `Q_actual` 不重复进入最终发电公式 | 它已经通过 `C_target` 进入发电；再乘一次等于把供料速度算两遍，收益被平方化（详见 ADR-F2） |
| 4 | `k_g` 和 `k` 是两个不同的因子 | 一个是「喂多少才满」，一个是「满到什么形状」；合并后两个本应独立的旋钮会联动（详见 ADR-F3） |
| 5 | 提高 `V_max`、`η`、`M_C` 的含义互不混淆 | 三者都乘在输出上，但语义分别是「尺度」「效率」「联系度升级收益」。混淆后作者无法表达「只提高上限不动效率」这类精确意图，且诊断信息失去可解释性 |
| 6 | 输出倍率与模块贡献不能绕过资源守恒与输出转换规则 | `M_C`/`M_o`/`η` 只能缩放 `P_AE`，不能生成新的能量输入路径；AE/FE 不得对同一份产出双重记账 |

> 补充：`F(C,k)` 的归一化（`F(0)=0`、`F(1)=1`）是第 1、2 条的前提。若换成 `C^k` 这类非归一化形式，`C=1` 处永远是 1，`M_C` 就成了唯一的升级出口——这正是现状的做法，也是本次要修的地方。

---

## 一·五、合并规则：六种（2026-11-29 M2-061 新增 `MULTIPLY_RAW`）

| 规则 | 数学定义 | 典型用途 | 默认值必须是 |
|---|---|---|---|
| `ADD` | `x + v` | 基数增加、增量奖励 | **0** |
| `MULTIPLY` | `x × (1 + v)` | 比例加成（写 0.2 = +20%） | **1** |
| **`MULTIPLY_RAW`** | **`x × v`** | **剩余比例、倍率直接相乘** | **1** |
| `MIN` | `min(x, v)` | 上限约束（外部限制） | 视因子 |
| `MAX` | `max(x, v)` | 下限保底 | 视因子 |
| `OVERRIDE` | `v` | 唯一语义的覆盖 | 视因子 |

### 为什么 `MULTIPLY_RAW` 不能是 `MULTIPLY` 的别名

吞间隔的「剩余比例」是最清楚的反例：

```
基准间隔 20t，节点 A 降低 10%，节点 B 降低 10%
  期望：20 × 0.9 × 0.9 = 16.2t   ← 缩短 19%，不是 20%
  MULTIPLY_RAW（存 0.9）：1 × 0.9 × 0.9 = 0.81  ✅
  MULTIPLY（存 0.9）：    1 × 1.9 × 1.9 = 3.61  ❌ 间隔反而变长 3.6 倍
```

**根本差别**：`MULTIPLY` 的语义是「加成的复利」（`×(1+v)`），
`MULTIPLY_RAW` 是「剩余量的连乘」（`×v`）。两者在 v 接近 1 时行为南辕北辙。

> **注意**：目前代码里 `MergeRule` 只有 5 种，`MULTIPLY_RAW` 是**本次新增**，
> 尚未实现。加它需要同步改 `MergeRule.executionOrder()`、`FactorDef` 构造期断言、
> `FactorMerger` 的遍历、以及若干测试。详见重构方案。

### 统一执行顺序（不可调换）

```
默认值
→ ADD            （先加基数）
→ MULTIPLY       （再乘比例加成）
→ MULTIPLY_RAW   （再连乘剩余比例）
→ MIN            （施加外部上限，必须在数值定型后）
→ MAX            （施加保底）
→ OVERRIDE       （最后压过一切）
→ 夹到 [min, max]（FactorDef.clamp）
```

**`MULTIPLY_RAW` 排在 `MULTIPLY` 之后**：两者都作用在「已加了基数」的值上，
但 `MULTIPLY` 处理的是「+x% 类加成」，`MULTIPLY_RAW` 处理的是「×比例」。
先算加成再连锁比例，符合「加成先聚合、比例最后缩放」的直觉。

> **每个因子仍必须声明自己允许哪些 op。** 统一的执行顺序只是协议，
> 不代表作者可以对任意因子用任意规则。例如 `batch_ratio` 只允许 `ADD`
> （它的语义是「求和后 1+Σ」，自己不是乘数）。

---

## 一·六、吞吐量是三维结构，不是单一数值（M2-061）

### 公式

```
B = B_base + Σ batch_bonus          ← 单次吞吐的基数（默认 1.0，可被节点累加）
M = 1 + Σ batch_ratio               ← 单次吞吐的比例（默认 0，求和后加 1）
I = max(1, I_base × Π interval_remaining)   ← 吞噬间隔（默认 20t，剩余比例连乘）

Q_batch  = B × M                    ← 单次吞噬量（个/次）
Q_second = Q_batch × 20 / I         ← 每秒吞吐（个/秒）
Q_tick   = Q_batch / I              ← 每 tick 吞吐（个/tick）★ 联系度公式用这个
```

### 单位必须显式区分

| 量 | 单位 | 用在哪 |
|---|---|---|
| `Q_batch` | 个/次 | 吞噬结算（一次吃多少） |
| `Q_second` | 个/秒 | 给玩家看的速率、GUI 显示 |
| **`Q_tick`** | **个/tick** | **联系度公式的输入** |

**`contact.qReference` 的单位是 `items/tick`**（默认 64，测试值）。
任何 `items/second` 的量代入联系度公式前**必须除以 20**，否则数值差 20 倍。

> 代码里变量名必须能区分：`qPerSecond` / `qPerTick` / `batch` / `interval`。
> 见到裸的 `q` 或 `throughput` 要警惕——那正是这个 bug 的温床。

### 第一批已知的吞吐因子（不是完整清单）

| 因子 | 聚合 | 默认 | 单位 | 说明 |
|---|---|---|---|---|
| `throughput.batch_base` | `OVERRIDE` | 1.0 | 个/次 | 基础单次量，一般只有配置/模块改它 |
| `throughput.batch_bonus` | `ADD` | 0.0 | 个/次 | 节点累加的单次量基数 |
| `throughput.batch_ratio` | `ADD` | 0.0 | ratio | 节点累加的比例（求和后 `1+Σ`） |
| `throughput.interval_remaining` | `MULTIPLY_RAW` | 1.0 | ratio | 剩余间隔比例，`0.9` = 缩短 10% |

> **这四个不是吞吐的完整定义。** 将来还会出现：固定 tick 减少、材料专属效率、
> 并行吞噬、条件性加成等独立因素。**不要把三维结构写成封闭定义** ——
> 它只是「目前已知的因素集合」，加新因素时按 `FactorRegistry` 的既有流程追加。

### 数值状态

**上面所有默认值（1.0 / 0.0 / 20t / 64 等）都是测试值。**
已确定的是**计算结构与单位语义**，数值平衡另行设计（属 B 档）。

---

## 二、因子规格表

> **命名空间**：下表的 id 是路径部分，真实 id 恒为 `voidcore:` + 路径（`FactorRegistry.java:78-80` 的 `id(path)`）。数据包写 `voidcore:output.max_void_energy`。用命名空间前缀是为了让因子 id 未来能写进数据包而不和别的模组撞名。
>
> **表的结构即代码的结构**：一行 = `FactorRegistry` 的一次 `reg(...)` 调用（`FactorRegistry.java:88-97`）。列的顺序与 `reg` 的参数顺序一致，便于逐列抄成代码。

| 链条位置 | 因子 id | 类型 | 默认 | 允许 op | 范围 | 阶段 |
|---|---|---|---|---|---|---|
| G(Q) 尺度 | `contact.q_reference` | DOUBLE | 64 | MULTIPLY/OVERRIDE | [1e-6, 1e9] | CONTACT_TARGET |
| G(Q) 弯曲 | `contact.log_bend`（= `k_g`） | DOUBLE | 1 | MULTIPLY/OVERRIDE | [1e-6, 1e6] | CONTACT_TARGET |
| 联系度上限 | `contact.cap_base` | DOUBLE | 1.0 | OVERRIDE only | [0, 1] | CONTACT_TARGET |
| 联系度上限 | `contact.cap_bonus` | DOUBLE | 0.0 | **ADD only** | [-1, 1] | CONTACT_TARGET |
| 联系度上限 | `contact.cap_limit` | DOUBLE | 1.0 | **MIN only** | [0, 1] | CONTACT_TARGET |
| 追随 | `contact.rise_min` | DOUBLE | 0.005 | MULTIPLY/OVERRIDE | [1e-6, 1] | CONTACT_FOLLOW |
| 追随 | `contact.rise_ticks` | INT | 200 | MIN/OVERRIDE | [1, 20000] | CONTACT_FOLLOW |
| 追随 | `contact.decay_ticks` | INT | 0 | ADD only | [0, 180000] | CONTACT_FOLLOW |
| 吞吐 | `throughput.base` | DOUBLE | 20.0 | ADD/MULTIPLY/OVERRIDE | [0, 1e9] | THROUGHPUT |
| 吞吐 | `throughput.batch_bonus` | DOUBLE | 0.0 | ADD only | [0, 1e9] | THROUGHPUT |
| 吞吐 | `throughput.batch_ratio` | DOUBLE | 0.0 | ADD only | [-0.99, 1e6] | THROUGHPUT |
| 吞吐 | `throughput.interval_remaining` | DOUBLE | 1.0 | MULTIPLY_RAW only | [0.01, 100] | THROUGHPUT |
| **F(C) 形状** | **`output.contact_curve_k`**（= `k`） | DOUBLE | **2.0** | **MULTIPLY/OVERRIDE** | **[0.01, 20.0]** | OUTPUT |
| **M_C** | **`output.contact_bonus`**（= `B_C`） | DOUBLE | 0.0 | **ADD only** | [0, 100] | OUTPUT |
| **V_max** | **`output.max_void_energy`** | DOUBLE | 36864 | ADD/MULTIPLY/OVERRIDE | [0, 1e9] | OUTPUT |
| **η** | **`output.efficiency`** | DOUBLE | 1.0 | ADD/MULTIPLY | **[0.01, 4.0]** | OUTPUT |
| **M_o** | `output.multiplier_bonus`（= `B_o`） | DOUBLE | 0.0 | **ADD only** | [0, 100] | OUTPUT |
| **P_base** | **`output.base_ae`** | DOUBLE | 1.0 | ADD/OVERRIDE | [0, 1e6] | OUTPUT |
| ~~曲线指数~~ | ~~`output.contact_exp`~~ | — | — | — | — | **删除，由 `contact_curve_k` 取代** |

**共 18 个当前因子，全部已注册**（8 个联系度、4 个吞吐、6 个输出）。`throughput.per_level` 已退役，不再注册。`output.max_void_energy` 的 ADD 表示增加基数，随后再执行乘区缩放。

> `output.contact_curve_k` 的默认值 `2.0`、允许 op `MULTIPLY/OVERRIDE`、范围 `[0.01, 20.0]`，以及 `output.efficiency` 的下限 `0.01`，均为用户 **2026-11-29 正式裁决值**（原 `OPEN` 项，见 §〇 声明 3 与文末附录）。粗体行是本次链条定案带来的新增或语义变更项。

### 2.1 命名变更记录

| 旧 id | 新 id | 动作 | 理由 |
|---|---|---|---|
| `output.base` | `output.max_void_energy` | 改名 | 它代表的是 **`V_max`**——输出曲线的**尺度**，不是「最终 AE/t 的硬上限」。旧名会被作者和玩家读成「产出不能超过 256」，而实际上 `M_C`、`η`、`M_o` 都会把它放大，最终产出可以远超这个数。名字与语义不符会直接诱发错误配置。 |
| `output.contact_exp` | — | 删除 | `pow(C, exp)` 被归一化指数 `F(C,k)` 取代。`exp` 与 `k` 不是同一个量，不能靠改名保留：`exp` 控制的是「曲线陡度」而 `k` 控制的是「归一化指数的弯曲」，两者在 `C→0`/`C→1` 端的行为不同（`C^exp` 在 `C=1` 处恒为 1，且没有 `F(1)=1` 与 `k` 无关的显式性质）。 |

**改名的数据面影响（已核实）**：这两个旧 id 在全部 `src/main/resources/**` 的数据文件中**零引用**。现有节点 JSON 只引用两个因子——`upgrade_node/output.json:10` 用 `voidcore:output.multiplier_bonus`，`upgrade_node/bandwidth.json:10` 用 `voidcore:throughput.per_level`。因此**改名不影响任何数据包，也不需要存档迁移。**

**但代码面有引用**（这一点必须一起改，不能只改 `FactorRegistry`）：

- `FactorRegistry.java:62` 常量 `OUTPUT_BASE = id("output.base")`；
- `FactorRegistry.java:64` 常量 `OUTPUT_CONTACT_EXP = id("output.contact_exp")`；
- `FactorRegistry.java:188-192`（`output.base` 注册体）与 `:201-205`（`output.contact_exp` 注册体）；
- `CalculationContext.java:50-52` 字段 `outputBase` / `outputMultiplierBonus` / `outputContactExp`；
- 测试：`FactorMergerTest.java:91-96, 237, 274, 276, 306`（走常量）与 `NodeEffectTest.java:134`（原**硬编码字符串** `"voidcore:output.base"`，Phase C 已改为引用 `FactorRegistry.OUTPUT_MAX_VOID_ENERGY` 常量，否则改名后 `validate()` 会返回 `UNKNOWN_FACTOR` 而让该测试静默变成在测另一条路径）。

> 因此「改名」的验收标准不是「数据包还能加载」（那是必然的），而是**上列 7 处引用全部同步，且 `NodeEffectTest:134` 的硬编码字符串不再指向一个已不存在的 id**。

### 2.2 `M_C` 的定义说明（`output.contact_bonus`）

```
存的是 B_C（增量），不是倍率本身
实际倍率恒为 M_C = 1 + B_C
```

**为什么存增量而不是存倍率**：若因子直接存倍率且默认为「0」，那么「没买升级」的玩家得到的是 `M_C = 0` → 输出恒为 0，公式在无升级状态下直接死掉。存增量则默认 0 表示「无加成」，倍率退化为 1——**恒等元是 1，不是 0**。这与现有 `output.multiplier_bonus` 的设计完全一致（`FactorRegistry.java:194-199` 的注释：「最终倍率 = 1 + 本值」）。

**第一版只允许 `ADD`**：与 `output.multiplier_bonus`、`contact.cap_bonus` 保持同一裁决口径。理由是合并歧义——若同时允许 `ADD` 与 `MULTIPLY`，则「先加 0.5 再乘 0.5」和「先乘再加」会给出不同结果，而 `MergeRule.executionOrder()`（`MergeRule.java:117-119`）的固定顺序（ADD → MULTIPLY → MIN → MAX → OVERRIDE）会让作者以为自己在写数学表达式。单一操作集把这个歧义从「语义问题」降级为「不可能写出来」。

将来若确实需要「联系度升级之间复利」，再扩展 `allowedOps` 并在此处记下裁决——那是扩展，不是缺陷修复。

### 2.3 每个因子的「职责一句话」

让读者能回答「**它改链条的哪一处**」。同一位置不得有两个因子语义重叠（这是 §2 表的完整性依据）。

| 因子 id | 职责一句话 | 改的是公式里的哪一处 |
|---|---|---|
| `throughput.base` | 核心**不吃升级**时的处理能力 | ① 的 `Q_throughput` 常数项 |
| `throughput.per_level` | 每级吞吐升级**多处理多少** | ① 的 `Q_throughput` 斜率项 |
| `contact.q_reference` | **喂到多少**就能吃满联系度 | ② 分母 `ln(1+k_g·Q_ref)`，横轴尺度 |
| `contact.log_bend` | **喂多少才满**这件事的陡峭程度 | ② 的 `k_g`（曲线的横向弯曲） |
| `contact.cap_base` | 作者设定的**基准**联系度上限 | ②→`C_max` 的第一项 |
| `contact.cap_bonus` | **升级**把联系度上限抬高多少 | `C_max` 的第二项（加在 base 上） |
| `contact.cap_limit` | **外部**（时代/环境/状态）把上限压到多低 | `C_max` 的外层 `min` |
| `contact.rise_min` | 联系度**上升的最慢速度** | ③ 上升步长下限 |
| `contact.rise_ticks` | 任何上升**必须在多少 tick 内**完成 | ③ 上升步长的时间项 `gap/rise_ticks` |
| `contact.decay_ticks` | 断料后**降得多慢** | ③ 下降的进度分母 |
| `output.contact_curve_k` | 联系度**越接近满，收益涨得多快** | ③ `F(C,k)` 的形状 |
| `output.contact_bonus` | **联系度升级**在满联系度处给多少额外产出 | ④→⑤ `M_C = 1+B_C` |
| `output.max_void_energy` | 输出曲线的**尺度**（`F=1`、无加成时的产出） | ⑤ 的 `V_max` |
| `output.efficiency` | 同样一份联系度**能换出多少有效能量**（损耗/加成） | ⑤ 的 `η` |
| `output.multiplier_bonus` | **输出升级**给多少额外倍率 | ⑤ 的 `M_o = 1+B_o` |
| `output.base_ae` | 完全不喂料时的**独立保底发电量** | ⑤ 的 `P_base` |

**重叠检查**：`output.contact_bonus`（联系度升级）与 `output.multiplier_bonus`（输出升级）是两条**不同的升级线**，语义不重叠；`output.max_void_energy`（尺度）与 `output.efficiency`（效率）都是乘子但含义不同（ADR 第 5 条不变式）。`contact.log_bend` 与 `output.contact_curve_k` 分别作用在链条的**输入侧**与**输出侧**，互不相干（ADR-F3）。其余每个位置唯一。

### 2.4 注册期的硬约束（当初 `OPEN` 为什么挡住了实现）

`FactorDef` 的紧凑构造器有四条断言，任一不满足就**抛异常、类加载失败**（`FactorDef.java:75-93`）：

1. `allowedOps` 不能为空（`:75-78`）；
2. `defaultRule` 必须属于 `allowedOps`（`:79-84`）；
3. `min <= max`（`:85-88`）；
4. `defaultValue` 必须在 `[min, max]` 闭区间内（`:89-93`）。

**当年（`OPEN` 时期）这两条结论曾直接挡住实现，现已全部解决**：

- **`output.contact_curve_k` 的默认/操作集/范围全 `OPEN` ⇒ 那一行当时无法注册。** 没有数值就填不进四条断言中的任何一条，类加载会直接失败。Step 3a 在裁决前必然卡死，这不是实现难度问题，是拒绝非法数据。→ **2026-11-29 已裁决（默认 2.0 / `MULTIPLY, OVERRIDE` / `[0.01, 20.0]`），该因子已注册。**
- **`output.efficiency` 的 `ε` 未定 ⇒ `min` 未知，第 4 条断言无法编译成常量。** 注意这里 `ε` 只能取**严格大于 0** 的量级，因为该因子参与乘法且是 `η`：`η=0` 会让整条输出归零，且若将来允许 `ADD`，`0` 与 `MULTIPLY` 的 `(1+v)` 语义会产生「写 0 表示 ×1」的荒诞结果。→ **2026-11-29 已裁决 `ε = 0.01`，取代原先「取 1e-6 一类量级」的猜想。**

> **教育价值（为什么当初会挡住）**：这两条不是文档洁癖，而是 `FactorDef` 故意立的墙 —— 它宁可让类加载失败，也不允许「一个没有数值的因子」混进注册表，因为那种因子会在数据包引用时才炸，且现象是「某条升级线静默无效」这类最难查的错误。**任何将来新增的 `OPEN` 项都会重新触发同样的墙**，处理方式只有一条：先裁决、再写代码。

> 另注：`defaultRule`（合并默认规则）不在本表列内，因为它由「允许 op」+ 语义唯一确定：累加型（`ADD` 为主）取 `ADD`，整体替换型取 `OVERRIDE`，约束型取 `MIN`/`MAX`。两个历史例外已于 2026-11-29 一并裁决：`contact_curve_k` 取 `MULTIPLY`、`output.efficiency` 取 `MULTIPLY`（`ADD`/`MULTIPLY` 并存、语义偏「放大」）。

---

## 三、架构决策记录（ADR）

四份 ADR 的共同点：它们都记录**「本可以这么做，但没有这么做」**的取舍，以及**不这么做会出现什么可观测的坏现象**。没有反例的 ADR 只是口号。

### ADR-F1 · `M_C` 必须独立于曲线参数 `k`

**裁决**：联系度升级的效果必须由独立因子 `output.contact_bonus`（`B_C`）承载，**不得**通过调整 `output.contact_curve_k`（`k`）来表达。

**理由**：`F(C,k)` 是归一化曲线，`F(1)=1` 对任意 `k` 恒成立（见 §1.1 的公式约束）。也就是说，`k` 只改变曲线**中间段**的形状，**在满联系度处完全不影响输出**。若把「联系度升级」实现成「提高 `k`」：

- 满联系度玩家（`C=1`）买升级前后，`F(1,k)` 都是 1 → **收益恰好为零**；
- 低联系度玩家反而拿到最多收益 → 升级价值与玩家进度**反向**；
- 症状在数值上表现为「终局升级买了没反应」，在代码上却完全合法（没有除零、没有越界、没有异常）。

**反例/症状**：玩家在终局花材料买了联系度升级，GUI 显示等级 +1、成本已扣、无任何报错，但 `AE/t` **一位小数都不变**。且因为 `k` 同时改变中间段曲线，玩家在低联系度时反而感觉「有变化」，于是这个 bug 会被误报成「显示同步问题」而不是公式问题——排查方向从第一天就是错的。

### ADR-F2 · `Q_actual` 不得作为独立乘数再乘一次

**裁决**：`Q_actual` 的唯一去处是 ② 的 `C_target`。最终发电公式（⑤）里**不得**再出现 `Q_actual`（或与之等价的 `speedRatio`、`emaRate`、`consumed`）。

**理由**：`Q_actual` 已经通过 `C_target → C` 进入发电，且 ② 是对数映射（边际收益递减）。再乘一次等于把「供料速度」这件事算了两遍：一次作为联系度的成因，一次作为产出的直接系数。数学后果是收益**平方化**——吞吐翻倍时输出不是按对数曲线增长，而是额外再乘一个 2，中后期曲线会变成近似线性，对数模型的整个设计意图（前期便宜、后期昂贵）失效。

历史证据：旧实现曾用 `gain = gainPerUnit × consumed × speedRatio`（`CoreMath.java:47, 56` 的类注释仍在描述这段历史），其中 `speedRatio` 与 `consumed` 相乘即「平方关系」。当前实现已改为「目标 + 追随」，`speedRatio` 被明确降级为**仅供 GUI 显示**（`CoreMath.java:201-203`：「speedRatio 只留给 GUI 显示，不参与联系度计算（消除旧的平方关系）」）。本 ADR 的作用是**把这条已经落地的修正写成不变式**，防止 Step 3 重写公式时又把它加回来。

**反例/症状**：喂料速度翻倍，`AE/t` 涨得远超过对数曲线应有的幅度；`Q` 极大时输出突破 `V_max × M_o` 的物理上限（因为多了一个无界乘数）；诊断里出现「联系度只有 0.6 但输出已接近满值」这种自相矛盾的读数。

### ADR-F3 · `k_g` 与 `k` 是不同参数，禁止共用同一个因子 id

**裁决**：`contact.log_bend`（`k_g`，G 的弯曲度，**输入侧**）与 `output.contact_curve_k`（`k`，F 的形状，**输出侧**）各自独立注册，各自独立的操作集与范围，**不得**为了「少一个因子」而合并。

**理由**：两者作用在链条的不同段，回答的是完全不同的问题：

| | `k_g`（`contact.log_bend`） | `k`（`output.contact_curve_k`） |
|---|---|---|
| 回答的问题 | **喂多少才满** | **满了之后曲线什么形状** |
| 作用点 | ② `C_target` 的横轴 | ③ `F(C,k)` 的纵轴归一化 |
| 调大后的效果 | 曲线更接近硬阈值（不到量就几乎没联系度） | 收益更集中在高联系度段（低联系度更亏） |
| 是否影响 `Q_ref` 的语义 | **是**（`Q_ref` 只有在给定 `k_g` 下才有意义） | 否 |

**反例/症状**：作者想做一条「低联系度就很划算」的输出曲线，结果把因子填进 `log_bend`，于是**喂料需求同时被改了**——原本 8 个/t 就能吃满的核心，变成需要 640 个/t。玩家看到的是「我明明只改了产出曲线，为什么核心突然吃不饱了」。更糟的是两个旋钮共用一个 id 时，`allowedOps` 与 `[min,max]` 也只能取并集/交集，`log_bend` 的 `[1e-6, 1e6]` 会污染 `k` 的可行域，`k` 的强约束（比如必须 > 0 且量级有限）无法单独施加。

### ADR-F4 · `P_base` 的定位：独立保底发电量，不是虚空能获取量

**裁决**：`output.base_ae`（`P_base`）是**独立于联系度链条的保底发电量**，加在 `V_max·F·M_C·η·M_o` 这一项**之外**。它不是「从虚空白拿的虚空能」，不是「无输入时的转化率」，也不是「`V_max` 的下限」。

**理由**：

1. **它保护既有验收行为。** `docs/plan/SYSTEM_VERIFICATION.md:78-94` 的 V5（断料平滑衰减）通过标准明确写着「最终稳定在一个低值（`baseAePerTick`，不是 0）」，「不通过的现象」里有一条是「变成 0 → 保底输出丢了（`contact=0` 时应有 `baseAePerTick`）」。现有实现 `CoreMath.java:299-300` 正是 `base + (max−base)·pow(C,exp)`，`C=0` 时给出 `baseAePerTick`（配置默认 1.0，`VoidCoreConfig.java:118`）。
2. **它保护现有 6 项输出曲线测试的断言值。** `CoreMathTest.java` 第 5 组（`:399-459`）与第 6 组（`:466-505`）逐条锁定了 `1.0`、`256.0`、`64.75`、`11.2`、`52.0` 这些数，其中每一个都建立在「`P_base=1.0` 是加性常数」之上。若把 `P_base` 改成 `V_max` 的下限（即 `V_max = max(base, …)`），`C=0.5` 的输出会从 `64.75` 变成另一种值，6 条断言同时失效。
3. **它是唯一的「退出开关」。** 日后若决定让核心**完全**依赖联系度发电（`C=0 ⇒ P=0`），只需把 `output.base_ae` 的默认值改成 `0`（或由数据包 `OVERRIDE` 成 0），公式一字不改。反过来，若把保底藏进曲线（例如 `F(C,k)+ε`），想关掉它就得去曲线公式里找一个看不见的常数——那正是「静默失效」的温床。

**反例/症状**：若把 `P_base` 当作「虚空能获取量」再乘 `η` 或 `M_o`，断料后的保底输出会随升级浮动，V5 的「稳定在一个低值」无法判定；若把它写成 `V_max` 的下限，玩家在极低联系度时的产出会被「下限」而不是「曲线」决定，`F(C,k)` 在 `C` 小处的设计意图（近乎零收益）被抹平，且第 2 条的测试全线变红。

---

## 四、与现有代码的现状对照

> **本节已于 2026-11-29 M2-059 Step 3a 后回写。**
> 下表是**当前代码的真实状态**；它曾经有三行标「待 Step 3b」，那些工作在 3a 里
> 一起做完了（用户把 3a/3b 合并）。

| 链条环节 | 文档要求 | 代码现状 | 结论 |
|---|---|---|---|
| `Q_actual = min(Q_supply, Q_throughput)` | ① 式 | `CoreMath.tick` 里 `effectiveQ = Math.min(emaRate, bandwidthPerTick)`，且注释明确「先 EMA 后夹带宽」的顺序理由 | ✅ **一致** |
| `C_target` 对数映射 | ② 式 | `CoreMath.contactTarget(qPerTick, CalculationContext)`，取 `ctx.contactLogBend()` / `ctx.contactQReference()` / 外层夹到 `ctx.contactMax()` | ✅ **一致** |
| `C_max = min(cap_base+cap_bonus, cap_limit)` | §1.1 附式 | `CalculationContext.contactMax()` | ✅ **一致** |
| 平滑追随（上升快/下降慢） | ③ | `CoreMath.riseStep(gap, ctx)` = `max(floor, gap/riseTicks)`；下降按 `decayStartTick` / `decayTicks` 线性插值 | ✅ **一致** |
| `Q_actual` 不重复乘 | 不变式 3 / ADR-F2 | `speedRatio` 只进 `Result` 给 GUI，不参与输出计算 | ✅ **一致** |
| `P_AE = P_base + V_max·F(C,k)·M_C·η·M_o` | ⑤ 式 | `CalculationContext.aePerTick(contact)`；`contactCurve()` 用 `Math.expm1(k*C)/Math.expm1(k)`；`voidEnergyOutput()` 是去掉 `P_base` 的乘式 | ✅ **一致**（Step 3a） |
| 旧因子语义（`output.base` / `contact_exp`） | §2 表（改名 / 删除） | `output.base` → `output.max_void_energy`；`output.contact_exp` 已删除 | ✅ **一致** |
| 模块向多因子贡献 | 因子表可被任意来源填充 | `ModifierCollector` **已存在**，`FactorContribution.sourceId` 用 `upgrade:<id>` / 约定 `module:<id>`。**模块系统本身未实现**（只有接口约定） | ✅ 约定就绪 / ⏳ 模块未做 |
| 升级等级 → 因子贡献 | 收集层折算 | `ModifierCollector.collect(levels, snapshot, params, ...)` 走完「等级 → `NodeEffect.toContribution` → `FactorMerger` → Context」。隔离节点不贡献 | ✅ **一致**（Step 3a） |
| 旧等级字段是否可删 | 不再需要 | `CoreMath.State` 只剩 `contact` / `emaRate` / `decayStartTick` / `decayFromContact` 四个字段；`legacyBandwidthLevel` / `legacyOutputLevel` 已从 Context 删除 | ✅ **已删**（Step 3a） |
| 因子注册表可承载新表 | 16 个注册 | ✅ 16 个全部已注册，无 `OPEN` 项 | ✅ **一致** |
| `applyEffects` 硬编码 | 应删除 | 已删除（其唯一职责是折已废弃的 `contactGainPerUnit`） | ✅ **已删** |

**一句话总结**：**整条链条（①–⑤）现在都是文档要求的样子，且 `CoreMath` 已不认识等级。
剩下的只是「模块系统」与「`/voidcore factors` 调试命令」两件外围工作。**


---

## 五、迁移步骤（只写规格，不实施）

> **本轮不启动 Step 3。** 下面只是把「将来怎么做」写成可验收的两段，避免真正开工时又变成一次性重写。

### Step 3a · 公式替换（独立验收、独立回滚）

**范围**：

1. `FactorRegistry`：删 `output.contact_exp`，加 `output.contact_curve_k` / `output.contact_bonus` / `output.efficiency` / `output.base_ae`，改 `output.base` → `output.max_void_energy`（共 16 行）。**→ 这一步已于 Step A（2026-11-29）完成，16 个因子全部注册。**
2. `CalculationContext`：字段与 `outputMaxAe()`/`aePerTick()` 同步（`CalculationContext.java:50-52, 96-98`）。
3. `CoreMath.aePerTick`：`base + (max−base)·pow(c,exp)` → `P_base + V_max·F(C,k)·M_C·η·M_o`，`F` 为归一化指数（`CoreMath.java:295-301`）。
4. 同步 §2.1 列出的 7 处引用（含 `NodeEffectTest.java:134` 的硬编码字符串）。

**验收**：`CoreMathTest` 第 5/6 组（`:399-505`）与 `CalculationContextGoldenTest`（`:122-183`）需按新公式重算期望值——**这是预期的断言变更，不是回归**；V5 的「断料后稳定在 `P_base`」必须仍然通过。

**回滚点**：3a 只改「从联系度到 AE/t」这一段。回滚 = 还原 `FactorRegistry` + `CoreMath.aePerTick` + 测试期望值，与 3b 无耦合。

### Step 3b · 消费路径切换（独立验收、独立回滚）

**范围**：

1. 新建 `ModifierCollector`：节点等级 → `FactorContribution` 列表 → `CalculationContext`（现在**不存在**，见 §4）。
2. 删 `UpgradeTree.applyEffects` 的 `Math.pow(1.5, level)` 硬编码（`UpgradeTree.java:374`）。
3. 删 `CoreMath.State` 的 `bandwidthLevel` / `outputLevel`（`CoreMath.java:87, 96`），改由 Context 提供的因子值承担。
4. `PowerCoreBlockEntity` 改走 `ModifierCollector` 构建 Context（`docs/design/MODIFIER_ARCHITECTURE.md:396` 已写明该目标）。

**验收**：现有 `upgrade_node/*.json`（尤其是 `output.json:10` 的 `output.multiplier_bonus` ADD 0.5）经新路径算出的数值需与 3a 后的旧路径**逐位一致**——3b 是**换消费路径**，不是改数值。任何数值漂移都说明收集层写错了。

**回滚点**：3b 只改「谁往里写值」这一段。回滚 = 恢复 `applyEffects` 与 `State` 的两个等级字段，3a 的公式不动。

**两步为什么必须分开**：3a 改动的是数学，3b 改动的是数据流。混在一起时，验收失败无法判断是「公式错了」还是「收集层漏了因子」——而这两类错误的现象（输出偏小/偏大）一模一样。

---

## 附：待裁决清单（本表唯一的「未定项」出口）

> **2026-11-29 全部 5 项已由用户正式裁决，当前无待裁决项。** 下表保留裁决结果作为历史记录；将来新增待裁决项请追加行并把状态改回 `OPEN`。

| # | 项目 | 当前状态 | 裁决值（2026-11-29） | 原阻塞什么 |
|---|---|---|---|---|
| 1 | `output.contact_curve_k` 的默认值 | ✅ **已裁决** | `2.0` | Step 3a 无法注册该因子 |
| 2 | `output.contact_curve_k` 的允许 op 集 | ✅ **已裁决** | `MULTIPLY, OVERRIDE` | 同上（`allowedOps` 非空断言） |
| 3 | `output.contact_curve_k` 的范围 `[min,max]` | ✅ **已裁决** | `[0.01, 20.0]`（原占位值 `[1, 20]` 作废） | 同上（`min<=max`、`default∈[min,max]` 断言） |
| 4 | `output.efficiency` 的下界 `ε` | ✅ **已裁决** | `0.01`（η=0 会让产出归零且除零风险高） | Step 3a 无法写出 `min` 常量 |
| 5 | `output.efficiency` 与 `output.base_ae` 的 `defaultRule` | ✅ **已裁决** | `output.efficiency = MULTIPLY`、`output.base_ae = ADD` | 注册时须显式取 `allowedOps` 内一项 |

> 表内仍有 `OPEN` 行时，**唯一正确的动作是回到本文档把它改成裁决值**，而不是在代码里挑一个「先能跑」的数——那会让占位值伪装成设计结论。

### 附.1 代码当前如何对待每一项（Phase C 落地实况，2026-11-29；Step A 已回写裁决值）

| # | 代码里的处理 | 是否替用户裁决 |
|---|---|---|
| 1–3 | `output.contact_curve_k` **已注册**：默认 `2.0`、`MULTIPLY/OVERRIDE`、范围 `[0.01, 20.0]`。常量与注册同时存在，`get()` 正常返回该因子，数据包可引用。`FactorRegistrySpecTest.contactCurveKIsRuled` 锁住裁决值。 | ✅ **已裁决**（2026-11-29），非 agent 代裁。 |
| 4 | `output.efficiency` 已注册，`min = 0.01`。 | ✅ **已裁决**（2026-11-29）：0.01 是设计下限，不再是「技术性下限」。 |
| 5 | `efficiency.defaultRule = MULTIPLY`、`base_ae.defaultRule = ADD`。 | ✅ **已裁决**（2026-11-29）：`MULTIPLY` / `ADD` 均为用户确认值，二者都在各自 `allowedOps` 内。 |

**结论**：Step 3a 的注册期阻塞**已全部解除** —— 16 个因子全部注册成功，无 `OPEN` 项残留。剩余工作只是 §5 的公式替换与消费路径切换（3a / 3b）。
