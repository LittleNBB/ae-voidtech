# 联系度因子与 Params 字段分类表
> **时效：A 现行** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 2026-12-02 的联系度因子分类表，带 `path:line` 取证。⚠ 补充：`cap_bonus` 12-06 复核确认断链（`ModifierCollector.java:330`）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


> **生成时间**：2026-12-02
> **依据**：用户裁决「追踪实际用途，明确分类」「尤其不要擅自删除那 8 个因子」
> **方法**：全项目 grep + 逐行读生产消费点，凡结论均带 `path:line`
> **本文不改任何代码，只做分类**

---

## 0. 一句话结论

**8 个联系度因子不是"废弃"，而是"注册了但生产侧绕过了它们"。** 它们与
`VoidCoreConfig.Params` 里的 7 个字段构成**两套平行的同名概念**，而生产代码只读 Params、
把因子侧的合并值硬编码成 `0.0` / `1.0`。

这解释了一个具体的用户可见现象：**改数据包节点不生效，改 toml 才生效。**

---

## 1. 生产侧到底读了什么（唯一真相）

`ModifierCollector.java:219-249` 是**生产侧唯一的采集点**
（即唯一把「配置 + 因子」组装成上下文的地方）。逐字段看：

> ⚠ 措辞精确化（两处易混淆，均已核实）：
>
> 1. `new CalculationContext(...)` 全项目共 5 处，但 `CalculationContext.java` 内的
>    `withTraces:255` / `withState:269` / `withThroughput:283` / `derive:320` 中，
>    前三个是**不可变副本方法**（整字段转发 `this.*`）；第四个 `derive` 名为 `fromLegacy`，
>    确实也读 `p.*` 并硬编码 `0.0D`/`1.0D`（`:324-325`）。
> 2. **但 `fromLegacy` 生产侧零调用**——全部 20 余处调用都在 `src/test` 下
>    （`CoreMathTest` / `CalculationContextGoldenTest` / `ThroughputThreeAxisTest` /
>    `ProductionConfigSurfaceTest`）。`ProductionConfigSurfaceTest:87` 自己注明它是
>    「迁移期过渡入口」。
>
> 因此：**生产的唯一采集点是 `ModifierCollector:219`**；`fromLegacy` 是测试用的等价复现，
> 两者行为必须一致（`CalculationContextGoldenTest` 守这一点）。

| CalculationContext 字段 | 来源 | 位置 |
|---|---|---|
| `contactQReference` | `params.contactQReference` | `:221` |
| `contactLogBend` | `params.contactLogBend` | `:222` |
| `capBonus` | **硬编码 `0.0D`**，注释「暂无节点声明，默认 0」 | `:223` |
| `capBase` | **硬编码 `1.0D`** | `:224` |
| `capLimit` | `params.contactMax` | `:225` |
| `riseMinPerTick` | `params.contactRiseMinPerTick` | `:227` |
| `riseTicksMax` | `params.contactRiseTicksMax` | `:228` |
| `decayTicks` | `params.contactDecayTicks` | `:229` |
| `throughputBatch` | `batchOf(params, merged)` —— 因子 + 配置混合 | `:234` |
| `throughputInterval` | `intervalOf(merged)` —— **纯因子** | `:235` |
| 六个输出因子 | `merged.get(...)` —— **纯因子** | `:237-242` |
| `emaWindowTicks` | `params.emaWindowTicks` | `:244` |

**关键**：联系度侧 8 个字段里，**5 个读 Params、2 个是字面量、1 个（`contactMax`）读 Params 但
对应因子 `contact.cap_limit` 没被读**。所以 `contact.cap_limit` 这个因子即使被节点声明也无效。

---

## 2. 8 个联系度因子的逐个分类

**共同事实**：这 8 个常量在 `FactorRegistry.java:75-82` 定义、`:170-218` 注册，
但**全项目没有任何一处 `merged.get(...)` 读取它们**（已 grep 确认，见 §5 复算命令）。

| # | 因子 id | 注册默认值 | `FactorRegistry` 位置 | 是否有同义 Params 字段 | **分类** |
|---|---|---|---|---|---|
| 1 | `contact.q_reference` | 64.0 | `:170` | ✅ `contactQReference` (`:386`) | **影子字段**：因子未被读，配置生效 |
| 2 | `contact.log_bend` | 10.0 | `:176` | ✅ `contactLogBend` (`:387`) | **影子字段** |
| 3 | `contact.cap_bonus` | 0.0 | `:184` | ❌ 无 | **待接入**：唯一"该由升级驱动"的联系度因子 |
| 4 | `contact.cap_base` | 1.0 | `:190` | ❌ 无 | **待接入**：同上 |
| 5 | `contact.cap_limit` | 1.0 | `:197` | ⚠ `contactMax`(`:388`) 顶替 | **影子字段 + 语义冲突** |
| 6 | `contact.rise_min` | 0.005 | `:204` | ✅ `contactRiseMinPerTick` (`:389`) | **影子字段** |
| 7 | `contact.rise_ticks` | 200 | `:210` | ✅ `contactRiseTicksMax` (`:390`) | **影子字段** |
| 8 | `contact.decay_ticks` | 20000 | `:216` | ✅ `contactDecayTicks` (`:391`) | **影子字段** |

### 分类定义

- **影子字段（5 个）**：`q_reference` / `log_bend` / `rise_min` / `rise_ticks` / `decay_ticks`。
  因子已注册、默认值与 Params 完全一致，但生产侧只读 Params。
  **存在两条通道，只有一条生效** —— 这是"配置看起来生效、实际不生效"的直接成因。
- **影子字段 + 语义冲突（1 个）**：`cap_limit`。因子默认 1.0，Params 的同义字段叫
  `contactMax`、默认也是 1.0，但生产侧 `:225` 明确用 `params.contactMax` 填 `capLimit`，
  注释写「旧 contactMax 作为外部限制」。**两条通道指向同一个概念，且注释承认了这一点。**
- **待接入（2 个）**：`cap_bonus` / `cap_base`。**没有任何 Params 对应物**，生产侧
  在 `:223-224` 直接写死 `0.0D` / `1.0D`。这两个是**唯一真正"尚未接入"**的联系度因子，
  也是用户所说"联系度升级应该影响发电曲线参数"的落点。

---

## 3. `Params` 18 个字段的逐个分类

| # | 字段 | 生产读取处 | **分类** |
|---|---|---|---|
| 1 | `contactQReference` | `ModifierCollector:221` | ✅ **已使用** |
| 2 | `contactLogBend` | `:222` | ✅ **已使用** |
| 3 | `contactMax` | `:225` | ✅ **已使用** |
| 4 | `contactRiseMinPerTick` | `:227` | ✅ **已使用** |
| 5 | `contactRiseTicksMax` | `:228` | ✅ **已使用** |
| 6 | `contactDecayTicks` | `:229` | ✅ **已使用** |
| 7 | `emaWindowTicks` | `:244` | ✅ **已使用** |
| 8 | `contactGainPerUnit` | 仅 `UpgradeTree.applyEffects`（已删） | ⚠ **确认废弃**：M2-059 Step 3a 的输出侧改由因子承载 |
| 9 | `contactDecayPerTick` | 无（衰减改按 `decayTicks` 线性） | ⚠ **确认废弃** |
| 10 | `baseAePerTick` | 无（改由 `output.base_ae` 因子） | ⚠ **确认废弃** |
| 11 | `maxAePerTick` | 无（改由 `output.max_void_energy` 因子） | ⚠ **确认废弃** |
| 12 | `contactCurveExp` | 无（改由 `output.contact_curve_k` 因子） | ⚠ **确认废弃** |
| 13 | `outputBonusPerLevel` | 无（改由 `output.multiplier_bonus` 因子） | ⚠ **确认废弃** |
| 14 | `bandwidthBase` | 无（`bandwidthOf` 已废，见 `:256-259` 注释） | ⚠ **确认废弃** |
| 15 | `bandwidthPerLevel` | 无（同上） | ⚠ **确认废弃** |
| 16–18 | FE 出口 / 面板绑定相关 3 个 | `FeEnergyHandler` / `PowerCoreMenu` | ✅ **已使用（旁路）** |

**7 活 + 8 死 + 3 旁路 = 18**。与 B 组审计结论一致。

> ⚠ 第 10-15 这 6 个"确认废弃"字段都有一个共同点：**它们的替代品是因子，而因子确实被读了**
> （`merged.get` 在 `:237-242`）。所以它们不是"功能没了"，而是"通道换了"。这与
> 联系度那 5 个影子因子**性质完全不同**——后者是"通道换了但旧通道还留着"。

---

## 4. 处理建议（分档，均需用户裁决）

| 档 | 对象 | 建议 | 风险 |
|---|---|---|---|
| **A** | `cap_bonus` / `cap_base` | **优先接入**。它们是「联系度升级影响发电曲线」的落点，且无 Params 竞争。改 `ModifierCollector:223-224` 改为 `merged.get(...)` 即可。 | 中：会改变游戏行为（因子一旦有节点声明就生效） |
| **B** | 5 个影子联系度因子 | **标记为影子并统一通道**：要么删因子、要么让生产读因子。**不要两边都留。** | 低（纯清理，但需先定哪条通道为准） |
| **C** | `cap_limit` | 与 `contactMax` 二选一。建议保留因子、`contactMax` 作为其默认值来源。 | 低 |
| **D** | 8 个废弃 Params 字段 | **退役**（删 toml 键）。 | 中：改变配置表面，老整合包的未知键行为未验证 |
| **E** | 联系度升级映射本身 | 用户已指明「联系度升级应该影响发电曲线参数，而不是联系度增长速度」——这是设计工作，不在本次范围 | — |

**本次不做任何改动**，等用户裁决 A/B/C/D 各档。

---

## 5. 复算命令

```bash
# 1) 联系度 8 个因子是否被读过（应无输出）
grep -rn "merged.get(FactorRegistry.CONTACT_" src/main/java/

# 2) 确认唯一构造点
grep -n "new CalculationContext" src/main/java/dev/voidcore/modifier/ModifierCollector.java

# 3) 确认 capBonus/capBase 是字面量
sed -n '219,230p' src/main/java/dev/voidcore/modifier/ModifierCollector.java
```

---

## 6. 与其它文档的关系

- 数值侧细节见 `docs/research/FACTOR_CONFIGURABILITY_AUDIT.md`（B 组产出）
- 本文只回答「8 个因子到底是什么状态」，不重复那份审计
- 用户裁决要求的「不要擅自删除」已遵守：**本文零代码改动**
