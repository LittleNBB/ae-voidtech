# 升级树拓扑设计

- 更新：2026-11-28
- 状态：**拓扑模型冻结，内容未定**。具体节点清单、成本、数值待定。
- 裁决：AD-16（拓扑模型）、AD-14（时代Ⅱ）、AD-15（自动升级队列）

> ⚠️ **本文的旧版本（2026-11-28 早）把「吞吐 / 联系 / 便利」当成了三条并列纵列，该理解已作废。**
> 那三个是**节点的效果类别**，不是升级路线。见 §2。

---

## 1. 拓扑模型：非对称有向无环图

升级树是**自下而上的非对称 DAG**，不是三条直线。

### 1.1 允许的形态

| 形态 | 说明 |
|---|---|
| 主干多次分岔 | 一条主干可以分出多条侧路 |
| 分岔再分岔 | 侧路还能再分（`sub_branch`） |
| **分支汇合** | 两条不同的路在后续节点合并（`junction`） |
| **侧支断头** | 以机制奖励结束，**不接回主干**（`leaf_reward`） |
| 节点无后继 | 允许，不是每个节点都必须往上长 |
| 跨类别前置 | 一个节点可以依赖不同 `category` 的多个前置 |

### 1.2 禁止的形态

| 形态 | 后果 | 检查时机 |
|---|---|---|
| 循环依赖 | 永远无法解锁 | 加载期必须检测 |
| 悬空引用 | 前置指向不存在的节点 | 加载期必须检测 |
| 孤立节点 | 无前置也无后继（除 `root`） | 加载期警告 |

### 1.3 示意图

```
                              ┌──── 时代Ⅲ（远期，未定）
                              │
                    ┌─────────┴─────────┐
                    │  时代Ⅱ入口        │ ← junction（汇合点）
                    └─────────┬─────────┘
                              │
        ┌─────────────────────┼─────────────────────┐
        │                     │                     │
   [N] 数值              [M] 主要机制          [M] 主要机制
        │                     │                     │
   ┌────┴────┐                │                     │
   │         │                │                     │
 [N]数值   [N]数值         [N]数值              ┌────┴────┐
   │         │                │                │         │
 [M]小机制  (断头)          [M]主要机制      [N]数值   [N]数值
 (leaf)         │                │                │         │
            ┌───┴───┐         [N]数值          [M]小机制 (断头)
            │       │            │
        [N]数值  [N]数值       [M]主要机制
            │       │
            └───┬───┘
                │
        ┌───────┴───────┐
        │ 汇合，推动时代 │ ← junction（多前置 AND/OR）
        └───────────────┘
```

**读图要点**：
- 粗线 = 主干路径
- 有两条路在某处**合并** = `junction`
- 有的枝**到末端就停了**，没有接回 = `leaf_reward`
- 同一个位置上下相邻的节点，类别可能不同

---

## 2. 三个维度必须正交

> 用户原话：「吞吐-联系-便利是节点设计的分类，**并不是给玩家看到的分类**，
> 玩家看不到这个分类，只能看到升级树和节点的种类。」

### 2.1 三个独立字段

| 字段 | 取值 | 回答什么问题 | 玩家可见 |
|---|---|---|---|
| **`category`** | `throughput` / `contact` / `convenience` | 主要提升什么 | ❌ **不可见** |
| **`nodeType`** | `numeric` / `system` / `content` / `rule` | 购买后产生什么变化 | ✅ 靠**形状**区分 |
| **`topologyRole`** | `root` / `mainline` / `branch` / `sub_branch` / `junction` / `leaf_reward` | 在树中承担什么作用 | ✅ 靠**位置**感知 |

### 2.2 任意组合都合法

| 组合 | 含义 | 合法？ |
|---|---|---|
| `contact` + `system` + `mainline` | 联系类机制在主线上 | ✅ |
| `throughput` + `numeric` + `branch` | 吞吐类数值在侧支上 | ✅ |
| `convenience` + `system` + `leaf_reward` | 便利小机制在末端断头 | ✅ |
| `throughput` + `rule` + `junction` | 吞吐类规则突破在汇合点 | ✅ |

**类别不决定位置。** 如果以后要把一个「便利机制」放到主干上，只改 `layout` 和 `prerequisites`，不改任何 Java 逻辑。

### 2.3 各字段的用途

| 字段 | 谁用 |
|---|---|
| `category` | **设计者**：组织内容、分工撰写、平衡三类效果 |
| `nodeType` | **玩家 + UI**：节点画成圆/菱/六边形 |
| `topologyRole` | **校验器 + UI**：判断机制节奏、决定是否允许断头、画连线风格 |
| `prerequisites` | **服务端**：决定能不能买 |
| `layout` | **UI**：决定画在哪 |

### 2.4 category 的内容分工（设计侧参考）

| category | 主要负责 | 说明 |
|---|---|---|
| `throughput` | 数值成长（批量 / 频率 / 并行） | **主要提供数值** |
| `contact` | 机制能力（增速 / 上限 / 里程碑） | 也可含必要的数值节点 |
| `convenience` | 机制能力（供给源 / 范围 / 过滤 / 自动抽取） | 也可含必要的数值节点 |

> 这份表是**给写节点内容的人看的**，不是给玩家的。

---

## 3. 机制节奏：分两级，废除全局硬规则

### 3.1 两级机制

| 等级 | 作用 | 典型位置 | 数值缓冲要求 |
|---|---|---|---|
| **主要机制** | 重要系统解锁、时代质变、规则突破 | `mainline` / `junction` | ✅ **必须有** |
| **次要机制** | 局部能力、便利解锁、额外玩法 | `branch` / `sub_branch` / `leaf_reward` | ❌ 无要求，可断头 |

### 3.2 废掉旧规则

> 旧文档说过「主干机制节点之间必须有数值缓冲，不得直连」。
> **这条对「所有机制节点」的全局表述作废**，改为只约束主要机制。

新的判定：

```
if (node.topologyRole == mainline || node.topologyRole == junction)
   && (node.nodeType == system || node.nodeType == rule):
       → 它与上一个 mainline 机制节点之间必须有至少一个 numeric 节点
else:
       → 无此要求
```

**为什么改**：旧规则会把「末端小奖励」也逼出一条数值链，而且吞吐类被迫塞机制节点。
现在按 `topologyRole` 判断，设计灵活性大幅提高。

### 3.3 主要机制的缓冲示例

```
M1 主要机制（mainline）
  ↑
N1 数值（多级）
  ↑
N2 数值（多级）
  ↑
N3 数值（多级）
  ↑
M2 主要机制（mainline）
```

目的不是收「升级税」，而是让玩家在获得下一项重大能力前，确实经历一段持续成长。

### 3.4 次要机制的末端示例

```
       主干 N1
          ↑
       主干 N2
          ↑
      分岔 N3  (branch)
          ↑
     便利数值强化
          ↑
     小型机制奖励 (leaf_reward)  ← 到此为止，不接回主干
```

---

## 4. 时代入口 = 汇合点

### 4.1 不是「三列都升满」

时代入口是 `topologyRole = junction` 的节点，前置条件**由数据配置**，可以 `AND` + `OR` 组合。

### 4.2 示例

```json
"prerequisites": {
  "all": [
    { "type": "node_level", "node": "voidcore:main/throughput_n5", "min_level": 1 },
    { "type": "node_level", "node": "voidcore:contact/mech_m3", "min_level": 1 }
  ],
  "any": [
    { "type": "node_level", "node": "voidcore:convenience/mech_m5", "min_level": 1 },
    { "type": "node_level", "node": "voidcore:convenience/mech_m6", "min_level": 1 }
  ]
}
```

**含义**：主干里程碑必须满足 + 联系机制必须满足 + 便利两个备选**任选其一**。

### 4.3 规则

| 规则 | 说明 |
|---|---|
| 纯奖励支路不参与门槛 | `leaf_reward` 不进任何 `prerequisites` |
| 不要求买光侧支 | 只检查关键里程碑 |
| 允许多条路线满足 | `any` 里可以有多个备选 |
| 每个时代必须有明确的主要机制质变 | 但不强制三个 `category` 各自有一条机制主干 |

> **关于旧规则的说明**：`规划.txt:583` 曾写「每时代每分支至少一个规则质变节点」。
> 在新拓扑下「分支」有歧义（是 category 还是 topology），该表述已被 **AD-16** 取代。
> 新口径：**每个时代有明确的主要机制质变，分布在主干和重要支路中。**
> `规划.txt` 是工作稿，不改动原文，以 AD-16 为准。

---

## 5. 节点数据结构

```json
{
  "schema_version": 1,

  "category": "voidcore:convenience",
  "nodeType": "system",
  "topologyRole": "leaf_reward",

  "era": "voidcore:era_2",

  "display": {
    "title": "voidcore.upgrade.auto_upgrade.title",
    "description": "voidcore.upgrade.auto_upgrade.desc",
    "icon": "minecraft:hopper"
  },

  "layout": { "layer": 5, "lane": 2, "order": 10 },

  "prerequisites": {
    "all": [
      { "type": "node_level", "node": "voidcore:era2/structure_entry", "min_level": 1 },
      { "type": "structure_formed", "structure": "voidcore:void_resonator" }
    ]
  },

  "levels": [
    {
      "costs": [ { "item": "minecraft:iron_ingot", "count": 8 } ],
      "effects": [],
      "unlocks": [ "voidcore:auto_upgrade" ],
      "rewards": []
    }
  ],

  "enabled": true
}
```

### 5.1 五个必须分离的部分

| 部分 | 管什么 | 改它会怎样 |
|---|---|---|
| `category` | 内容归类（设计侧） | 不影响前置、不影响画在哪 |
| `nodeType` | 玩家看到什么形状 | 形状变，其他不变 |
| `topologyRole` | 拓扑作用 + 节奏校验 | 影响是否允许断头、是否要缓冲 |
| `prerequisites` | **能不能买** | 只影响购买资格 |
| `layout` | **画在哪** | 只影响显示位置 |

**挪节点位置不该改前置；改前置不该挪位置；换类别不该影响任何其他字段。**

### 5.2 条件类型

| 类型 | 语义 | 备注 |
|---|---|---|
| `node_level` | 指定节点达到某等级 | |
| `contact` | 联系度达到某值 | |
| `era` | 已到达指定时代 | |
| `module_installed` | 指定模块已安装 | |
| `feature_unlocked` | 指定能力已解锁 | |
| `mod_loaded` | 指定模组存在 | **内容加载条件**，与购买条件分开 |
| `structure_formed` | **动态**：多方块结构成型 | 本设计新增 |

### 5.3 加载期校验（必须实现）

| 检查 | 级别 |
|---|---|
| 循环依赖 | ❌ 拒绝加载 |
| 前置指向不存在的节点 | ❌ 拒绝加载 |
| `topologyRole = root` 却有前置 | ❌ 拒绝加载 |
| `topologyRole ≠ root` 却无前置 | ❌ 拒绝加载 |
| mainline/junction 的主要机制缺数值缓冲 | ⚠️ 警告 |
| 孤立节点（无前置无后继，非 root） | ⚠️ 警告 |
| 效果类型不在白名单 | ❌ 拒绝加载 |

---

## 6. 效果词汇（封闭集合）

数据只能组合这些，**不能在 JSON 里写代码**：

| 类别 | 效果 |
|---|---|
| 吞吐 | `throughput.batch` / `throughput.frequency` / `throughput.parallel` |
| 联系 | `contact.growth` / `contact.cap` / `contact.milestone` |
| 全局 | `output.multiplier` |
| 解锁 | `unlock.supply` / `unlock.era` / `unlock.form` / `unlock.module_slot` / `unlock.auto_upgrade` |
| 便利 | `convenience.auto_extract` / `convenience.range` / `convenience.filter` |

三类结果分开定义：

| 字段 | 用途 |
|---|---|
| `effects` | 持续生效的数值效果 |
| `unlocks` | 永久解锁新能力 |
| `rewards` | 购买时的一次性奖励 |

---

## 7. 时代Ⅱ实例（按新拓扑）

```
                       时代Ⅲ 门槛（未定）
                             ▲
                             │
              ┌──────────────┴──────────────┐
              │  junction：主干里程碑       │
              │  + 指定支路里程碑（AND/OR） │
              └──────────────┬──────────────┘
                             │
     ┌───────────────────────┼───────────────────────┐
     │                       │                       │
 [N] 并行消耗           [M] 模块生效          [N] 物质层级
 (mainline)             (mainline)            (mainline)
     │                       │                       │
 [N] 数值                [N] 数值                ┌────┴────┐
     │                       │                 │         │
 [M] 主要机制            [M] 主要机制       [N]数值   [M]自动升级
     │                       │                 │      (leaf_reward)
 [N] 数值                [N] 数值              │          │
     │                       │            [M]小机制        │
     │                       │            (leaf)          │
     └───────────────────────┴───────────────────────┘
                             │
                    ┌────────┴────────┐
                    │ 【S】时代Ⅱ入口  │  era_entry + junction
                    │   解锁多方块    │
                    └────────┬────────┘
                             │
                       时代Ⅰ 门槛
```

**自动升级**在便利侧支末端（`leaf_reward`），前置含动态条件 `structure_formed`。

### 7.1 时代Ⅱ入口

| 字段 | 值 |
|---|---|
| `nodeType` | `system` |
| `topologyRole` | `junction` |
| 效果 | 解锁模块化多方块的**建造资格** |
| 前置 | 时代Ⅰ的主干里程碑 + 指定支路（`AND`/`OR`） |

> 不为 `era_entry` 新建效果类型。它仍用 `system`，`era_entry` 只是**标记**，用于 UI 表现。

### 7.2 自动升级

| 字段 | 值 |
|---|---|
| `category` | `convenience` |
| `nodeType` | `system` |
| `topologyRole` | `leaf_reward` |
| 前置 | `all`: [时代Ⅱ入口已购，`isStructureFormed`] |
| 效果 | 允许给升级任务下单排队（详见 `AUTO_UPGRADE_QUEUE_DESIGN.md`） |

### 7.3 结构拆除后

| 项 | 行为 |
|---|---|
| 已购的自动升级节点 | **不回收** |
| 队列 | 整队 `PAUSED_GLOBAL` |
| 重新搭好 | 队列自动恢复，订单不清空 |

### 7.4 时代Ⅱ ≠ 只有自动升级

时代Ⅱ的核心玩法变化是三件事（**待独立规划**）：

| 变化 | 归属 |
|---|---|
| 并行消耗 | 吞吐类 |
| 模块生效 | 模块系统 |
| 更宽的物质层级 | 物质分层 |

**自动升级只是便利侧支的一项末端奖励。**

---

## 8. 与 UI 的接口

| UI 需要 | 从哪来 |
|---|---|
| 节点位置 | `layout.layer` / `lane` / `order` |
| 节点**形状** | `nodeType`（圆/菱/六边形） |
| 节点是否可购买 | 实时求值 `prerequisites` |
| **连线从哪到哪** | **只从 `prerequisites` 来** |
| 连线风格 | 可参考 `topologyRole`（主干粗、支路细、断头无出口） |
| 节点**颜色** | ⚠️ **只表达状态，不按 `category`** |

### 8.1 颜色只表达状态

| 状态 | 表现 |
|---|---|
| 已解锁（满级） | 最亮填充 |
| 已解锁（未满级） | 中亮填充 |
| 可购买 | 边框高亮 + 轻微呼吸 |
| 前置未满足 | 暗淡 + 锁形 |
| 不可达成（`not`） | 最暗 |
| 重要突破（`rule`） | **尺寸更大**，不靠颜色 |

### 8.2 三个最容易出的 bug

| Bug | 后果 | 正确做法 |
|---|---|---|
| 按 `layout` 邻近自动连线 | 玩家以为 A 能买 B | 连线**只**反映 `prerequisites` |
| 按 `category` 上色 | 把内部设计暴露成视觉分类 | 颜色只表达状态 |
| 假设「三列布局」 | 无法表达分岔/汇合/断头 | 布局支持任意 DAG |

---

## 9. 待定项

| # | 项 | 卡在哪 |
|---|---|---|
| 1 | 时代Ⅰ的具体节点 | 尚未设计 |
| 2 | 各时代的汇合条件 | 需先定主干里程碑 |
| 3 | 时代Ⅲ / 白洞形态 | 远期 |
| 4 | `output` 的 `category` | 待新公式确认效果语义 |
| 5 | 各节点的成本与数值 | **收尾时填** |
| 6 | 时代Ⅱ三大核心机制的节点 | 独立规划 |
| 7 | 节点总数 | 取决于分岔深度 |

### 关于现有 9 个节点

可作**临时渲染样例**，但**不能据此冻结布局或连接关系**。
画布从第一天就要支持任意 DAG。

---

## 10. 参考

| 文档 | 提供什么 |
|---|---|
| `UPGRADE_CONTENT_API.md` | 作者视角：怎么写节点 JSON、有哪些校验 |
| `AUTO_UPGRADE_QUEUE_DESIGN.md` | 自动升级队列调度规则 |
| `天赋树设计/08-天赋树ui设计.md` | UI 原则（下往上、四态、形状、滚动） |
| `天赋树设计/天赋树节点连接逻辑初步设计.md` | 分岔类型、末端奖励、时代汇合 |
| `天赋树设计/天赋树代码设计初步建议.md` | Datapack Registry、条件系统、效果词汇 |
| `ARCH_DECISIONS.md` AD-14/AD-15/AD-16 | 裁决原文 |
