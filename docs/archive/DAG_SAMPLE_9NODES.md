# 9 节点 DAG 样例（供审查）
> **时效：E 已废止** · 复核 2026-12-06 · 见 `docs/DOC_STATUS_POLICY.md` §二。
> 保留理由与取代者见 `docs/INDEX.md` §3.5。


- 更新：2026-11-28（第二版，按裁决修订）
- 状态：**样例内容，非最终升级树**
- 裁决依据：AD-16、AD-14、AD-15，以及 2026-11-28 的六项修订裁决
- **本文件不产生任何代码**

---

## 0. 第二版改了什么

| 裁决 | 落实情况 |
|---|---|
| ① 所有连接只能向上 | 新增 `layer` 字段 + 校验器第 3 项（独立于循环检测） |
| ② 流体/化学品不算重大机制 | 新增 `pacingRole` 字段，缓冲规则改按它判定 |
| ③ 加 3~5 个占位节点 | 加了 **5 个**（`ph_a` / `ph_b` / `ph_c` / `ph_merge` / `ph_d`） |
| ④ `idle` 保留但禁用 | `enabled=false`，标注「效果未设计」 |
| ⑤ `module` 前置改时代Ⅱ入口 | 已改 |
| ⑥ 校验器补规则 | 从 8 项扩到 12 项 |

**加上占位节点后共 16 个节点（9 启用 + 7 禁用）**，拓扑覆盖度：

```
分岔点（出度≥2）：4
汇合点（真 AND）：2      ← era2_entry（AND+OR） + ph_merge（纯 AND 两路汇合）
sub_branch：1           ← ph_c（分岔再分岔）
leaf_reward：2          ← nuclear_input + ph_d
可达：16 / 16
```

---

## 1. 完整节点表

**字段说明**：
- `layer`：垂直层，`layer(目标) > layer(前置)` 是硬规则
- `pacing`：节奏定位，决定是否需要数值缓冲
- 灰底行 = `enabled=false`（样例专用，不进游戏）

| # | id | layer | category | nodeType | topologyRole | pacingRole | 前置 | 启用 |
|---|---|---|---|---|---|---|---|---|
| 1 | `root` | 0 | — | `root` | `root` | `milestone` | — | ✅ |
| 2 | `bandwidth` | 1 | `throughput` | `numeric` | `mainline` | `numeric_progression` | root | ✅ |
| 3 | `contact` | 1 | `contact` | `numeric` | `mainline` | `numeric_progression` | root | ✅ |
| 4 | `ae_extract` | 1 | `convenience` | `system` | `mainline` | **`major_mechanism`** | root | ✅ |
| 5 | `output` | 2 | `contact` | `numeric` | `mainline` | `numeric_progression` | bandwidth | ✅ |
| 6 | ~~`idle`~~ | 2 | `contact` | `numeric` | `branch` | `numeric_progression` | contact | ❌ 效果未设计 |
| 7 | `fluid_input` | 2 | `convenience` | `system` | `mainline` | **`minor_unlock`** | ae_extract | ✅ |
| 8 | `era2_entry` | 2 | — | `system` | `junction` | `milestone` | bandwidth≥2 **AND** contact≥2 | ✅ |
| 9 | `chemical_input` | 3 | `convenience` | `system` | `mainline` | **`minor_unlock`** | fluid_input | ✅ |
| 10 | ~~`module`~~ | 3 | `convenience` | `system` | `branch` | `minor_unlock` | era2_entry | ❌ 模块系统未设计 |
| 11 | `nuclear_input` | 4 | `convenience` | `system` | `leaf_reward` | `minor_unlock` | chemical_input | ✅ |
| 12 | ~~`ph_a`~~ | 3 | — | `system` | `branch` | `minor_unlock` | output | ❌ 样例：二次分岔 |
| 13 | ~~`ph_b`~~ | 3 | — | `system` | `branch` | `minor_unlock` | fluid_input | ❌ 样例：AND 汇合左支 |
| 14 | ~~`ph_c`~~ | 4 | — | `system` | `sub_branch` | `minor_unlock` | ph_a | ❌ 样例：分岔再分岔 |
| 15 | ~~`ph_merge`~~ | 5 | — | `system` | `junction` | `milestone` | ph_b **AND** ph_c | ❌ 样例：纯 AND 汇合 |
| 16 | ~~`ph_d`~~ | 6 | — | `system` | `leaf_reward` | `minor_unlock` | ph_merge | ❌ 样例：汇合后末端 |

### 1.1 时代Ⅱ入口的完整条件

```json
"prerequisites": {
  "all": [
    { "type": "node_level", "node": "voidcore:bandwidth", "min_level": 2 },
    { "type": "node_level", "node": "voidcore:contact",  "min_level": 2 }
  ],
  "any": [
    { "type": "node_level", "node": "voidcore:ae_extract", "min_level": 1 },
    { "type": "node_level", "node": "voidcore:output",     "min_level": 2 }
  ]
}
```

**含义**：吞吐 ≥2 **且** 联系 ≥2，然后「接了 ME 网络」**或**「输出 ≥2」任选其一。

### 1.2 两种汇合结构（重点区别）

| 汇合点 | 结构 | 语义 |
|---|---|---|
| `era2_entry` | **`AND` + `OR`** | 两条主干必须达标（AND），第三条路有两个备选（OR） |
| `ph_merge` | **纯 `AND`** | 两条不同分支**都必须完成**才能抵达 |

**两种都要支持，且分别验证。** 前者是「主线门槛 + 备选路线」，后者是「真·两路并行都必须走完」。

---

## 2. 向上延伸规则（硬约束）

```
∀ 边 (A → B):  layer(B) > layer(A)
```

### 2.1 为什么这是独立于「无环」的规则

```
A(layer=3) → B(layer=1)     ← 无环，但向下
```

**一个完全无环的图，完全可能有一条向下的边。** 所以校验器必须：

| 检查 | 抓什么 |
|---|---|
| 循环检测（DFS） | `A → B → A` |
| **层序检测** | `layer(B) <= layer(A)` |

**两条规则独立实现、独立报错。** 把它们合成一条会漏掉「无环但向下」的情况。

### 2.2 本样例的层序

```
L0  root
L1  bandwidth  contact  ae_extract
L2  output  idle  fluid_input  era2_entry
L3  chemical_input  module  ph_a  ph_b
L4  nuclear_input  ph_c
L5  ph_merge
L6  ph_d
```

每一层都严格大于前置层，校验器已确认。

---

## 3. `pacingRole` 如何修正了首版的假警告

首版校验报了两条：

```
⚠️ fluid_input（system）与上一个主干机制 ae_extract 之间无数值缓冲
⚠️ chemical_input（system）与上一个主干机制 fluid_input 之间无数值缓冲
```

**这是旧判据（按 `nodeType=system`）的错误。** 按 `pacingRole` 重新判定：

| 节点 | pacingRole | 是否需要缓冲 | 理由 |
|---|---|---|---|
| `ae_extract` | `major_mechanism` | 需要（但它是第一个，无上游重大机制） | 改变核心供给方式：手动 → 网络自动 |
| `fluid_input` | `minor_unlock` | ❌ 不需要 | 只是多了一种资源类型，玩家行为没变 |
| `chemical_input` | `minor_unlock` | ❌ 不需要 | 同上 |

**修正后的结果：0 条警告。**

> **原则**：不要为了消除警告而删除规则，要**修正规则的判据**。
> 规则保留、判据换 `pacingRole`，假警告消失，而真正的节奏问题仍会被抓。

---

## 4. 样例专用占位节点（禁用，只验证拓扑）

这 5 个节点全部 `enabled=false`，性质是「**拓扑验证节点**」，不是「布局占位」。

| id | 验证什么 |
|---|---|
| `ph_a` | 主干**二次分岔**（output → ph_a） |
| `ph_b` | AND 汇合的**左支** |
| `ph_c` | **分岔再分岔**（ph_a → ph_c，`sub_branch`） |
| `ph_merge` | **纯 AND 汇合**：ph_b 与 ph_c 都必须完成 |
| `ph_d` | 汇合之后的**末端断头** |

### 4.1 硬约束：真实节点不得依赖占位节点

校验器第 6 项专门查这个：

```
❌ 启用节点 {X} 依赖了禁用节点 {ph_Y}（删占位内容会把实际升级树弄断）
```

本样例**没有**这种依赖 —— 所有启用节点的前置都是启用节点。

> 这是「空节点只能解决视觉衔接，不能掩盖依赖设计问题」这条原则的技术落实。

### 4.2 禁用的两种原因要分开记

| 节点 | 禁用原因 |
|---|---|
| `idle` | **效果未设计**（要设计它的实际作用） |
| `module` | **模块系统未设计**（等时代Ⅱ的模块玩法） |
| `ph_*` | **样例专用**（验证完可整批删除） |

前两个是「将来会做」，后五个是「永远不进游戏」。**混在一起会让人误删前者或误留后者。**

---

## 5. 校验器

`tools/validate_dag_sample.py`，12 项检查：

| # | 检查 | 级别 |
|---|---|---|
| 1 | 悬空引用 | ❌ |
| 2 | root 有前置 / 非 root 无前置 | ❌ |
| 3 | **向下或同层连接** | ❌ |
| 4 | 循环依赖 | ❌ |
| 5 | 启用节点不可达 | ❌ |
| 6 | **启用节点依赖禁用节点** | ❌ |
| 7 | 时代入口 OR 分支是禁用节点 | ❌ |
| 8 | `major_mechanism` 缺数值缓冲 | ⚠️ |
| 9 | `leaf_reward` 有后继 | ⚠️ |
| 10 | 孤立节点 | ⚠️ |
| 11 | 禁用节点未标注原因 | ⚠️ |
| 12 | 禁用样例节点不可达 | ⚠️ |

**当前结果：0 硬错误 / 0 警告。**

> ⚠️ 注意：这个 Python 校验器证明的是「**这些规则可以被形式化，且样例能触发检查**」。
> 它**不能**证明未来 Java 加载器的校验已经正确实现 —— 那是数据驱动阶段的工作。

---

## 6. 待你确认的事项

| # | 事项 | 我的处理 |
|---|---|---|
| 1 | `module` 前置改为 `era2_entry` | ✅ 已改（是否还要运行时要求结构成型，标注为「待定」） |
| 2 | `idle` 保留禁用 | ✅ 已办 |
| 3 | 占位节点 5 个够不够 | 覆盖了二次分岔 / sub_branch / 纯 AND 汇合 / 汇合后末端 |
| 4 | 时代Ⅱ入口的 `any` 分支是否合理 | 「AE 汲取」或「输出≥2」，让早期接不了网的人有路走 |

---

## 7. 下一步（审查通过后）

1. 定义 `UpgradeNode` 记录 + JSON Codec
2. 注册 `voidcore:upgrade_node`（Datapack Registry）
3. 实现 §5.3 的 12 项校验（用 Java 重写，Python 版作为对照）
4. 用注册表替换 `UpgradeTree.createNodes()` 的硬编码列表
5. 让 UI 与购买逻辑消费同一份经校验的数据

**本文件不产生任何代码改动。** `UpgradeTree.createNodes()` 保持原样，等④一起替换。

---

## 8. 一条设计原则（写进规范）

> **升级树的形状应该由玩法的成长关系决定**，不能为了排版强行制造玩法分支；
> 但排版也不能反过来扭曲已经确定的成长关系。
> **空节点可以解决视觉衔接，不能拿来掩盖依赖设计本身的问题。**
