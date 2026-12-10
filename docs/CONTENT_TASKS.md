# 内容优化任务卡索引（2026-12-10）

> **给新会话的 agent**：这是一组**自包含**的内容优化任务卡。
> 用户明确：**美术优先，内容优化稍后做**。本文件先备好，轮到内容优化时直接按卡开工。
>
> **不需要重新全盘调查项目**，只读卡片指定的文件即可。

---

## 全局约束（所有内容任务共用）

| 约束 | 内容 |
|---|---|
| 项目根 | `X:\AI\AI对话\我的世界模组开发\void-core` |
| MC 版本 | 1.21.1 / NeoForge 21.1.249 |
| 节点目录 | `src/main/resources/data/voidcore/voidcore/upgrade_node/`（143 个 json） |
| 节点布局 | `src/main/resources/assets/voidcore/upgrade_tree_layout.tsv`（143 行手写坐标） |
| 构建 | 用 `mc_gradle` 工具（`task=build`），不要 shell 跑 gradlew |
| 隔离 | 在 worktree 分支开发，不直接改 main |
| 关键纪律 | **改数值必须验到实际效果**，不能只验「扣料+等级+1」（项目历史上踩过坑） |

---

## 任务卡清单

| # | 任务 | 状态 | 工作量 | 优先级 |
|---|---|---|---|---|
| C1 | 14 个物品补配方 | ⬜ 未开始 | 中 | **P0** |
| C2 | 装甲材质数值 | ⬜ 未开始 | 小 | **P0** |
| C3 | 升级树成本曲线重排 | ⬜ 未开始 | 大 | P1 |
| C4 | 原理文本上屏 | ⬜ 未开始 | 中 | P1 |
| C5 | 修复 cap_bonus 断链 | ⬜ 未开始 | 中 | P1（需设计决策） |
| C6 | 校验器可见性 + Java/Python 对齐 | ⬜ 未开始 | 小 | P1（节点编辑安全网） |
| C7 | 英文文案重写 | ⬜ 未开始 | 中 | P2 |
| C8 | 孤儿 lang 键清理 | ⬜ 未开始 | 小 | P3 |

**建议顺序**：C6 → C1 → C2 → C4 → C3 → C5 → C7 → C8

理由：C6 是安全网（后续所有节点编辑都靠它），C1/C2 是功能缺陷，C4 影响理解，C3/C5 牵扯设计决策需先讨论。

---

# C6 — 校验器可见性 + Java/Python 对齐（建议最先做）

## 现状（两个已确认的缺陷）

**缺陷 1：隔离原因打不出来**

实机日志（2026-12-09）：
```
[voidcore] 升级节点校验失败：20 个错误 / 7 个警告 / 20 个隔离
[voidcore] 已隔离 20 个节点，其余节点正常工作
[voidcore] 当前升级树：gen=1 节点=123
```

143 个节点，游戏里只有 123 个生效。**但日志没说是哪 20 个、为什么。**

根因：`UpgradeNodeLoader.java:263-267` 的 `!candidate.ok()` 分支**只打数量**，
带原因的 `quarantined().forEach(...)` 在 `:268-273` 的 `else if` 分支——有错时反而不执行。

**缺陷 2：Java 与 Python 校验器漂移**

| 校验器 | 跑真实 143 节点数据 |
|---|---|
| `tools/dag_rules.py` | **0 错误 / 1 警告** |
| `UpgradeTreeValidator.java`（实机） | **20 错误 / 7 警告 / 20 隔离** |

Python 缺 3 条 Java 有的规则：`ruleEffects`、`ruleCategory`、`ruleCosts`。
所以 `tools/crosscheck_validators.py` 的交叉验证**无法发现真实问题**。

## 必读文件

```
src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java         （:239-290 apply 方法）
src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java      （1364 行，规则集）
src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java
tools/dag_rules.py                                                （Python 规则实现）
tools/crosscheck_validators.py                                    （交叉验证）
src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java
```

## 改造要求

**第一步：让隔离原因可见**
把 `quarantined().forEach(...)` 的日志提到两个分支都执行的位置。
改完后进游戏，日志应打印每个隔离节点的 id + 原因。

**第二步：Python 补三条规则**
- `rule_effects` — 对应 Java 的 `ruleEffects`（未知因子 / 非法 op / 非有限值 / 越界）
- `rule_category` — 对应 `ruleCategory`
- `rule_costs` — 对应 `ruleCosts`（item/tag 互斥、count > 0、重复项）

**第三步：对齐验证**
跑 `python tools/crosscheck_validators.py`，两侧对 143 个真实节点应给出一致结论。

## 验收标准

- [ ] 实机日志打印出全部 20 个隔离节点的 id 与原因
- [ ] Python 校验器对真实数据报出与 Java 相同的错误
- [ ] `CrosscheckParityTest` 通过
- [ ] `mc_gradle build` 通过

---

# C1 — 14 个物品补配方（P0）

## 现状

**19 个配方全部是方块，35 个物品里 14 个纯物品没有配方。**

| 类别 | 物品 | 配方 |
|---|---|---|
| 装甲 | 头盔/胸甲/护腿/靴子 | ❌ |
| 模块 | 传送门/相位/侵蚀/汲取 | ❌ |
| 手杖插件 | 射程/冻结/伤害 | ❌ |
| 其它 | 虚空手杖、虚空核心、兼容卡、终端 | ❌ |

后果：**整条装备线在生存模式里做不出来**，只能从创造页拿。

## 必读文件

```
src/main/resources/data/voidcore/recipe/          （19 个现有配方，参考格式）
src/main/java/dev/voidcore/registry/ModItems.java （35 个物品，含注册名）
src/main/java/dev/voidcore/registry/ModCreativeTabs.java （:32,60 明示「创造页是唯一获取入口」）
```

## 改造要求

1. 先读现有 19 个配方，确认用的是 `minecraft:crafting_shaped` 还是 `crafting_shapeless` 还是 `stonecutting`
2. 为 14 个物品各写一个配方
3. 材料选择：**当前阶段可用占位材料**（用户原话「材料随便选的」），但必须能实际合成
4. 优先保证「可达」，数值平衡留给 C3

## 验收标准

- [ ] 14 个物品在生存模式全部可合成
- [ ] 每个配方在 JEI/REI 里能查到
- [ ] `mc_gradle build` 通过

---

# C2 — 装甲材质数值（P0）

## 现状

`ModArmorMaterials.java:61-69`：

```java
Map.of(
    ArmorItem.Type.HELMET, 0,
    ArmorItem.Type.CHESTPLATE, 0,
    ArmorItem.Type.LEGGINGS, 0,
    ArmorItem.Type.BOOTS, 0),
0,              // 韧性
SoundEvents.ARMOR_EQUIP_GENERIC,
() -> Ingredient.EMPTY,
List.of(...),
0.0F,           // 击退抗性
0.0F
```

四件甲**防御 0、韧性 0、击退抗性 0**。免伤完全靠 `VoidArmorEvents.java:89` 把伤害归零。

风险：一旦事件漏判某个伤害类型，玩家就是裸奔。

## 必读文件

```
src/main/java/dev/voidcore/registry/ModArmorMaterials.java   （:55-71）
src/main/java/dev/voidcore/armor/VoidArmorEvents.java        （免伤逻辑，:89 附近）
src/main/java/dev/voidcore/armor/VoidArmorItem.java
```

## 改造要求

1. 先读 `VoidArmorEvents` 搞清「免伤」覆盖了哪些伤害类型
2. 决定装甲定位：**是「完全免伤」还是「高防御 + 部分免伤」**
   - 若完全免伤：防御值可以保持 0，但要确保事件覆盖全部伤害类型
   - 若高防御：给合理的防御值（参考钻石甲 20/8/0）
3. 这是设计决策，**动手前先跟用户确认定位**

## 验收标准

- [ ] 玩家穿全套甲后，面对各类伤害有明确表现（不裸奔）
- [ ] `mc_gradle build` 通过

---

# C3 — 升级树成本曲线重排（P1）

## 现状

按 layer 统计平均成本，**有两处倒挂**：

| layer | 节点数 | 平均成本 | 问题 |
|---|---|---|---|
| 3 | 6 | 20 | |
| **4** | **9** | **15.1** | ⚠️ 比 layer 3 低 |
| 5 | 16 | 15.2 | ⚠️ 几乎没涨 |
| 12 | 8 | 64 | |
| **13** | **8** | **24** | ⚠️ 暴跌 62% |
| 14 | 5 | 43.2 | |

玩家会感觉「越往深处越便宜」。

## 必读文件

```
src/main/resources/data/voidcore/voidcore/upgrade_node/    （143 个 json，看 costs）
docs/design/UPGRADE_COST_DESIGN.md                        （成本设计规格，若仍有效）
tools/stage_c_balance.py                                  （可能的平衡脚本）
```

## 改造要求

1. 先导出全部 143 节点的 (layer, costs) 表
2. 设计一条单调递增的成本曲线
3. 批量调整节点 JSON 的 `costs`
4. **注意**：143 个文件手改易错，建议写脚本批量处理

## 验收标准

- [ ] 成本随 layer 单调递增，无倒挂
- [ ] 玩家实机感受「越深越贵」
- [ ] `mc_gradle build` 通过

---

# C4 — 原理文本上屏（P1）

## 现状

- `principleKey()` 在 `logic/Upgrade.java:51` **定义但 0 调用**
- 节点 JSON 的 `note` 字段（如「联系深度 1：联系度 +0.25」）**不上屏**
- lang 里有 **16 条字面写着「占位文本」**
- 玩家点开节点只能看到时代、效果数值，看不到解释

## 必读文件

```
src/main/java/dev/voidcore/client/UpgradeNodeDetails.java   （:135 describe 方法）
src/main/java/dev/voidcore/logic/Upgrade.java               （:51 principleKey）
src/main/resources/assets/voidcore/lang/zh_cn.json          （16 条「占位文本」）
src/main/resources/data/voidcore/voidcore/upgrade_node/     （note 字段）
```

## 改造要求

1. 决定用 `note` 还是 `principleKey` 作为文案来源（建议 `note`，因为数据包里已有内容）
2. 在 `UpgradeNodeDetails.describe` 里加一行显示 note
3. 补全 16 条「占位文本」为真实文案

## 验收标准

- [ ] 玩家点开节点能看到一句解释
- [ ] 无「占位文本」残留
- [ ] 中英文都有

---

# C5 — 修复 cap_bonus 断链（P1，需设计决策）

## 现状（双重失效）

| 环节 | 代码位置 | 现状 |
|---|---|---|
| 因子合并 | `ModifierCollector.java:392` | `capBonus` 硬编码 `0.0D`，从未读 `merged.get(CONTACT_CAP_BONUS)` |
| 基础上限 | `:393` | `capBase` 硬编码 `1.0D` |
| 外部限制 | `:394` | `capLimit` 取 `contactMax`，配置顶 1.0 |
| 最终计算 | `CalculationContext.java:124` | `min(base + bonus, limit)` ⇒ 恒为 1.0 |

**所以即使接线，结果仍恒为 1.0。修它必须先决定上限语义。**

影响 13 个节点，其中 12 个唯一效果就是 cap_bonus（合计成本 quartz×115 + diamond×304）。

**另有 6 个节点值越界**：`e2h_cap`/`e2h_con_cap_1/2/3` 写 1.5、`e2h_cap_a_1/2` 写 1.6，因子范围是 `[-1, 1]`。

**测试把 bug 钉死了**：`ProductionConfigSurfaceTest.java:278-279` 断言 `capBonus == 0.0` 并注明「硬编码」。

## 必读文件

```
src/main/java/dev/voidcore/modifier/ModifierCollector.java     （:380-420）
src/main/java/dev/voidcore/modifier/CalculationContext.java     （:124, :324）
src/main/java/dev/voidcore/modifier/FactorRegistry.java         （:184-190 cap_bonus 定义）
src/main/java/dev/voidcore/VoidCoreConfig.java                  （:157-161 contactMax）
src/test/java/dev/voidcore/modifier/ProductionConfigSurfaceTest.java （:278-279）
src/main/java/dev/voidcore/client/UpgradeNodeDetails.java       （:160-162 界面已自曝「待实装」）
```

## 改造要求

**必须先做设计决策**（跟用户确认）：
- 方案 A：让 `cap_bonus` 能突破 `contactMax`（把 contactMax 当基础值）
- 方案 B：把 contactMax 从「硬上限」改成「上限的上限」，放开到 2.0
- 方案 C：删掉这 13 个节点的 cap_bonus 声明

## 验收标准

- [ ] 玩家买这 13 个节点后，联系度上限**实测**变化
- [ ] 修改 `ProductionConfigSurfaceTest` 的旧断言
- [ ] `mc_gradle build` 通过

---

# C7 — 英文文案重写（P2）

## 现状

```
voidcore.upgrade.con_1.name = Con 1
voidcore.upgrade.thr_1.name = Thr 1
voidcore.upgrade.out_1.name = Out 1
voidcore.upgrade.void_1.name = Void 1
```

直接把节点 id 去掉下划线。`con_1` 实际是「联系深度 1」，英文成了无意义的 "Con 1"。

## 必读文件

```
src/main/resources/assets/voidcore/lang/en_us.json   （623 键）
src/main/resources/assets/voidcore/lang/zh_cn.json   （623 键，对照中文）
src/main/resources/data/voidcore/voidcore/upgrade_node/  （node 的 note 字段含中文含义）
```

## 改造要求

1. 按 `note` 字段的中文含义重写英文名
2. `con` → `Contact Depth`，`thr` → `Throughput`，`out` → `Output`，`void` → `Void`
3. 保持与中文语义对应，不要直译

## 验收标准

- [ ] 英文名有意义，不是 id 去下划线
- [ ] 中英文语义一致

---

# C8 — 孤儿 lang 键清理（P3）

## 现状

- lang 有 623 键，其中 **125 个孤儿键**（`voidcore.upgrade.contact_1.name` 这类旧世代，指向不存在的节点）
- 16 条字面写着「占位文本」

## 必读文件

```
src/main/resources/assets/voidcore/lang/zh_cn.json
src/main/resources/assets/voidcore/lang/en_us.json
src/main/resources/data/voidcore/voidcore/upgrade_node/   （143 个真实节点 id）
```

## 改造要求

1. 用脚本对比 lang 键与真实节点 id
2. 删除孤儿键（**注意**：先确认它们真的无引用，`UpgradeNodeDetails` 只拼 `nameKey()+".name"`）
3. 「占位文本」的 16 条**不要删**，它们在 C4 里要被填成真实文案

## 验收标准

- [ ] 孤儿键清零
- [ ] 无功能键被误删（进游戏验证界面正常）

---

## 状态更新记录

| 日期 | 变更 |
|---|---|
| 2026-12-10 | 建立内容优化任务卡，8 张卡 |
