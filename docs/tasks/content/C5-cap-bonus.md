# C5 — 修复 cap_bonus 断链（P1，需设计决策）

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **优先级**：P1
> **⚠️ 动手前必须先定上限语义**
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

13 个声明了 `contact.cap_bonus` 的节点，买完后联系度上限真的会变。

---

## 现状（实测：双重失效）

| 环节 | 代码位置 | 现状 |
|---|---|---|
| 因子合并 | `ModifierCollector.java:392` | `capBonus` 硬编码 `0.0D`，**从未读取** `merged.get(CONTACT_CAP_BONUS)` |
| 基础上限 | `ModifierCollector.java:393` | `capBase` 硬编码 `1.0D` |
| 外部限制 | `ModifierCollector.java:394` | `capLimit` 取 `params.contactMax`（配置硬顶 1.0） |
| 最终计算 | `CalculationContext.java:124` | `min(base + bonus, limit)` ⇒ **恒为 1.0** |

**所以即使把 `merged.get` 接进去，结果仍恒为 1.0。修它必须先决定上限语义。**

---

## 受影响的 13 个节点

| 节点 | cap_bonus 值 | 其它效果 |
|---|---|---|
| `capbr_1` | 1 | — |
| `capbr_3` | 1 | — |
| `capbr_4` | 1 | — |
| `con_2` | 1 | — |
| `con_5` | 1 | — |
| `conb2_2` | 1 | — |
| `e2h_cap` | **1.5** | — |
| `e2h_cap_a_1` | **1.6** | — |
| `e2h_cap_a_2` | **1.6** | — |
| `e2h_con_cap_1` | **1.5** | — |
| `e2h_con_cap_2` | **1.5** | — |
| `e2h_con_cap_3` | **1.5** | — |
| `j_cap_eff` | 1 | 另有 `output.efficiency`（半残） |

**其中 12 个唯一效果就是 cap_bonus**（合计成本 quartz×115 + diamond×304），买了一点用没有。

**另有 6 个值越界**：1.5 / 1.6 超出 `CONTACT_CAP_BONUS` 的因子范围 `[-1, 1]`（`FactorRegistry.java:190`），会被静默夹取。

---

## ⚠️ 必须先做的设计决策

**问用户**：联系度上限的语义是什么？

| 方案 | 含义 | 改动 |
|---|---|---|
| **A. cap_bonus 能突破 contactMax** | 把 `contactMax` 当「基础值」而非「硬上限」 | 改 `CalculationContext.java:124` 的计算逻辑 |
| **B. 放开 contactMax 的上限** | 把配置范围从 `[0, 1]` 改到 `[0, 2]` 或更高 | 改 `VoidCoreConfig.java:161` |
| **C. 删掉这 13 个节点的声明** | 承认这个机制不做 | 改 13 个 JSON |

**不确认就动手，做出来的数值可能完全失衡。**

---

## 必读文件

```
src/main/java/dev/voidcore/modifier/ModifierCollector.java          :380-420
src/main/java/dev/voidcore/modifier/CalculationContext.java         :124（min 计算）、:324
src/main/java/dev/voidcore/modifier/FactorRegistry.java             :184-190（cap_bonus 定义与范围）
src/main/java/dev/voidcore/VoidCoreConfig.java                      :157-161（contactMax）
src/test/java/dev/voidcore/modifier/ProductionConfigSurfaceTest.java :278-279（旧断言）
src/main/java/dev/voidcore/client/UpgradeNodeDetails.java           :160-162（界面已自曝「待实装」）
```

---

## 改造要求

### 若选方案 A

1. `ModifierCollector.java:392` 改成 `merged.get(FactorRegistry.CONTACT_CAP_BONUS)`
2. `:393` 的 `capBase` 改成 `merged.get(FactorRegistry.CONTACT_CAP_BASE)`
3. 改 `CalculationContext.java:124` 的计算逻辑，让 bonus 能突破 limit
4. 修 6 个越界值（1.5/1.6 → 合理值，或扩大因子范围）

### 若选方案 B

1. 接线（同上第 1、2 步）
2. 改 `VoidCoreConfig.java:161` 的 `contactMax` 范围上限
3. 确认 13 个节点叠加后的总上限是多少（可能远超 2.0）

### 若选方案 C

1. 删掉 13 个 JSON 里的 `cap_bonus` 效果
2. 更新这 13 个节点的 note（现在写着「联系上限 +1.0」）
3. 更新 `UpgradeNodeDetails.java:160-162` 的「待实装」提示

---

## 必须一起改的测试

`ProductionConfigSurfaceTest.java:278-279` 断言 `capBonus == 0.0` 并注明「硬编码」。

**这个断言把 bug 钉死了**，修的时候要一起改成期望新行为。

---

## 验收标准

- [ ] 玩家买这 13 个节点后，联系度上限**实测**变化（不是只看等级 +1）
- [ ] `ProductionConfigSurfaceTest` 的旧断言已更新
- [ ] 6 个越界值已处理
- [ ] `UpgradeNodeDetails` 的「待实装」提示已移除
- [ ] `mc_gradle build` 通过

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 只接线不改 min | 接完线结果还是 1.0，因为 `min(base+bonus, limit)` |
| 13 个节点全部叠加 | 上限会显著抬高，可能远超设计预期 |
| 测试钉死旧行为 | `ProductionConfigSurfaceTest:278` 会失败，必须一起改 |
| 因子范围 | `[-1, 1]` 是 `FactorRegistry` 定的，改范围要同步改那里 |
| 历史教训 | 项目记过：「升级买了有反应」必须验到**数值**，不能只验「扣料 + 等级 + 1」 |
