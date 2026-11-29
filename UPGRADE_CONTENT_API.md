# 升级节点内容 API（作者手册）

- 更新：**2026-11-29（M2-060 定稿）**
- 面向：**整合包作者**、**附属模组开发者**
- 状态：**已实现，字段名以本文为准**
- 前置阅读：`UPGRADE_TREE_GRAPH_DESIGN.md`（拓扑模型）、`FACTOR_SPEC.md`（因子 id 权威表）

> 本文讲**怎么添加自己的升级节点**。目标：不修改任何 Java 代码，只靠数据包增删改升级树内容。
>
> **本文已与代码逐字段核对。** 上一版（2026-11-28）用的是从未落地的字段名
> （`nodeType` / `topologyRole` / `levels[]`），照那版写 JSON 会解析失败。
> 现在每个字段都标注了实现位置，且有一份完整示例在 §7。

---

## 1. 你能做什么

| 想做的事 | 怎么做 | 要不要写代码 |
|---|---|---|
| 加一个新升级节点 | 在数据包里加一个 `.json` | ❌ |
| 改某个节点的成本 | 改 `costs` | ❌ |
| 改节点效果数值 | 改 `effects[].value` | ❌ |
| 改节点分类标签 | 改 `category` | ❌ |
| 新增一个**全新因子** | 要改 `FactorRegistry` | ✅ |
| 新增一种 `kind` / `role` | 要改 `UpgradeNode` 枚举 | ✅ |

**关键边界**：数据包能**引用**已有因子，但**不能定义**新因子。
这是用户硬要求（不允许 JSON 指定任意 Java 类、脚本或执行入口），
也是 `FactorRegistry` 存在的意义。未知因子 id 会让该节点在加载期被**隔离**。

---

## 2. 文件放哪里

```
data/<namespace>/voidcore/upgrade_node/<路径>.json
```

- **节点 id 由文件路径推导**，JSON 里<b>不写 id</b>。
- 本模组自己的节点用**裸名**：`bandwidth.json` → 节点 id `bandwidth`。
- 其它命名空间的数据包必须带前缀才能消歧义：`othermod:foo`。
- 子目录保留为路径：`.../throughput/batch_1.json` → `voidcore:throughput/batch_1`。
- 前置引用写**裸名**（`"root"`），不要写 `"voidcore:root"`。

> 实现：`UpgradeNodeLoader.idFromPath`。

---

## 3. 字段总表

> **表的结构即代码的结构**：每一行都能在 `UpgradeNode`（record）与
> `UpgradeNodeCodec`（Codec）里找到对应项。

| 字段 | 必填 | 类型 | 默认 | 说明 | 实现位置 |
|---|---|---|---|---|---|
| `schema_version` | ❌ | int | `1` | **文件格式版本**。不是节点属性，不进模型、不同步 | `SchemaVersionCheck` |
| `category` | ❌ | string | 无 | **设计侧分类**：`throughput` / `contact` / `convenience` | `UpgradeNode.Codec` + `Validator.ruleCategory` |
| `layer` | ✅ | int | — | 层级，决定拓扑高度（小的在下） | `UpgradeNode.layer` |
| `kind` | ✅ | string | — | 节点**机制类型** | `UpgradeNode.Kind` |
| `role` | ✅ | string | — | **拓扑角色** | `UpgradeNode.Role` |
| `pacing` | ✅ | string | — | **节奏定位**（影响「两个大机制间需不需要数值缓冲」的校验） | `UpgradeNode.Pacing` |
| `prerequisites` | ❌ | object | 全空 | 前置条件，见 §4 | `UpgradeNodeCodec.Prereqs` |
| `costs` | ❌ | array | 空 | 升级成本，见 §5 | `logic.CostEntry` |
| `max_level` | ❌ | int | `1` | 等级上限 | `UpgradeNode.maxLevel` |
| `enabled` | ❌ | bool | `true` | 是否启用（`false` = 占位/示例） | `UpgradeNode.enabled` |
| `era` | ❌ | int | 无 | 所属时代编号（**整数**，不是 `"era_1"`） | `UpgradeNode.era` |
| `era_entry` | ❌ | string | 无 | 时代入口声明，值必须是**自己的节点 id** | `UpgradeNode.eraEntry` |
| `note` | ❌ | string | `""` | 作者备注，会下发给客户端（显示用） | `UpgradeNode.note` |
| `effects` | ❌ | array | 空 | **升级效果**，见 §6 | `modifier.NodeEffect` |

### 明确**不支持**的字段

下列字段在旧手册里出现过，但**代码从不解析**。写了不会报错，会被静默忽略
（Minecraft 的 Codec 默认忽略未知字段）——**但不要写，它们没有作用**：

| 字段 | 为什么不存在 |
|---|---|
| `id` | 由文件路径推导（见 §2） |
| `nodeType` | 实际叫 **`kind`** |
| `topologyRole` | 实际叫 **`role`** |
| `levels[]` | 实际是 **`costs[]` + `max_level`**。每级一条成本项 |
| `category` 作为拓扑依据 | `category` 只是元数据，不决定拓扑（见 §3.2） |

---

## 3.1 `schema_version` —— 文件格式版本

```json
{ "schema_version": 1, ... }
```

| 情况 | 行为 |
|---|---|
| 不写 | 按 **1** 解析（兼容所有旧数据包） |
| `1` | 通过 |
| `0` / `2` / `99` / 负数 | **该文件被隔离**，日志报明确错误，其余节点照常加载 |
| 非整数（`"1"`、`1.5`、`true`） | 同上，隔离 |

**为什么要有它**：将来加必填字段时，作者能声明「这个文件是按 v2 写的」。
当前**只支持 v1**，也**不实现版本迁移**（用户裁决）。

**它不进网络同步、不进 `UpgradeNode`** —— 因为它是「文件怎么写的」这件事，
不是「节点是什么」。实机日志里看不到它。

> 实现：`SchemaVersionCheck.checkText`（纯 JDK 类，可单测）；
> 调用点在 `UpgradeNodeLoader.prepare`，隔离即「跳过该文件」。

---

## 3.2 `category` —— 设计侧分类

```json
{ "category": "throughput" }
```

三个合法值：

| 值 | 含义 | 典型节点 |
|---|---|---|
| `throughput` | 提高核心**处理能力** | `bandwidth`、`output` |
| `contact` | 提高**联系度本身的价值**（不是提高联系度数值） | `contact` |
| `convenience` | 自动化、队列、信息展示等**不直接提升产能**的 | `ae_extract`、`fluid_input`、`era2_entry` |

### 它**不**做什么（四条，逐条独立）

| 不做什么 | 依据 |
|---|---|
| **不决定拓扑** | 连接由 `prerequisites` + `layer` 决定 |
| **不决定机制** | 那是 `kind` 的职责 |
| **不参与数值计算** | 效果只由 `effects` 里的因子贡献决定 |
| **不在玩家 GUI 显示** | `ROADMAP` D15：玩家不可见 |

### 诊断规则

| 情况 | 严重性 | 后果 |
|---|---|---|
| 不写 | `CATEGORY_MISSING` **警告** | 节点**照常可用**（兼容旧数据包） |
| 写了合法值 | 无诊断 | — |
| 写了非法值（拼错） | `CATEGORY_INVALID` **错误** | **该节点被隔离**，诊断列出合法值 |

**为什么拼错要隔离而不是当成没写**：作者以为那个分类有效，静默当没写会让他
永远不知道自己错了。而「没写」是合法状态（老数据包），所以只警告。

> 实现：`UpgradeNode` 同时保留原始串 `categoryRaw` 与解析结果 `category()`，
> 校验器靠「原始串非空但解析为 null」识别拼错。这与 `NodeEffect` 存 `op` 字符串
> 是同一个理由（见其类注释）。

---

## 4. `prerequisites` —— 前置条件

```json
"prerequisites": {
  "all":  [ "root" ],
  "any":  [ "ae_extract", "output" ],
  "groups": [ { "nodes": ["a","b","c"], "min_required": 2 } ],
  "not":  [ "nuclear_input" ]
}
```

| 键 | 语义 |
|---|---|
| `all` | **全部**满足 |
| `any` | **任一**满足（等价于 `groups` 里 `min_required: 1`） |
| `groups` | N-of-M：`nodes` 里至少 `min_required` 个 |
| `not` | **排除**：这些节点一个都不能买过 |

**四条硬规则**（违反会报错）：

1. **所有连接只能向上**：前置的 `layer` 必须**严格小于**自己（同层也禁止）。
2. **不能有环**。
3. **`not` 不是出边**：不参与向上规则、不参与可达性、不参与时代边界判定。
4. **`min_required` 必须在 `[1, nodes.size()]`**，且 `nodes` 不能为空。

---

## 5. `costs` —— 升级成本

```json
"costs": [
  { "item": "minecraft:iron_ingot", "count": 8 },
  { "tag":  "c:ingots/copper",      "count": 16 }
]
```

| 键 | 语义 |
|---|---|
| `item` | 具体物品 id（与 `tag` **恰好其一**） |
| `tag` | 物品标签 id（与 `item` **恰好其一**） |
| `count` | 正整数，上限 `CostEntry.MAX_COUNT` |

**与 `max_level` 的关系**：合法形态只有两种——

- `costs` 为空（免费）；
- `costs` 长度 **等于** `max_level`（每级一条成本）。

其它长度会给一条 `COST_LEVEL_MISMATCH` 警告。特别是「只写一条但 `max_level: 3`」——
那**不是**「每级同价」的简写，`Upgrade.nextCost` 会返回 null，玩家升到第 2 级时
界面显示「已满级」。

**同一节点内不允许重复**：重复的 `item` 或重复的 `tag` 会报错（会被扣两次）。

---

## 6. `effects` —— 升级效果

```json
"effects": [
  { "factor": "voidcore:throughput.per_level", "op": "add", "value": 1.0 },
  { "factor": "voidcore:output.contact_bonus", "op": "add", "value": 0.5 }
]
```

| 键 | 必填 | 说明 |
|---|---|---|
| `factor` | ✅ | 必须是 `FACTOR_SPEC.md` §2 里**已注册**的因子 id |
| `op` | ❌ | `add` / `multiply` / `min` / `max` / `override`。省略 = 用该因子的默认规则 |
| `value` | ✅ | 数值。多级节点按 **op 不同**的语义展开（见下表） |

### 等级语义（按 op 区分，用户裁决）

| op | 多级展开 | 理由 |
|---|---|---|
| `add` | `value × level` | 增量线性累加 |
| `multiply` | `value ^ level` | 每级乘一次（复利） |
| `min` / `max` / `override` | **不乘等级** | 约束/覆盖不随等级放松 |

**四条错误规则**（任一触发 → **整个节点被隔离**）：

| 情况 | 错误码 |
|---|---|
| 因子 id 未注册 | `UNKNOWN_FACTOR` |
| `op` 无法识别 | `INVALID_FACTOR_OP` |
| 该因子不允许这个 `op` | `FACTOR_OP_NOT_ALLOWED` |
| `value` 是 NaN / Infinity | `FACTOR_NON_FINITE` |
| `value` 超出该因子范围 | `FACTOR_OUT_OF_RANGE`（**警告**，夹取后继续） |

**为什么一个效果非法就隔离整个节点**：节点的多个效果通常是一个整体
（「+1 吞吐 且 +50% 输出」）。丢掉一半会让玩家付全额成本只买到半个东西，
而他**看不出**自己少了什么 —— 这比买不到更糟。

### 常用因子速查

完整表见 `FACTOR_SPEC.md`。最常用的几个：

| 因子 | 默认 | 允许 op | 用途 |
|---|---|---|---|
| `voidcore:throughput.per_level` | 1.0 | add / multiply | 每级吞吐增量 |
| `voidcore:output.contact_bonus` | 0.0 | **add only** | 联系度产出倍率 `M_C = 1+B_C` |
| `voidcore:output.multiplier_bonus` | 0.0 | **add only** | 输出倍率 `M_o = 1+B_o` |
| `voidcore:output.efficiency` | 1.0 | add / multiply | 转化效率 η |
| `voidcore:output.contact_curve_k` | 2.0 | multiply / override | 输出曲线形状 |

---

## 7. 完整示例

一份可直接使用的节点，覆盖**全部**已实现字段：

```json
{
  "schema_version": 1,
  "category": "contact",
  "layer": 1,
  "kind": "numeric",
  "role": "mainline",
  "pacing": "numeric_progression",
  "max_level": 3,
  "enabled": true,
  "era": 1,
  "note": "联系度产出倍率：每级 +50%（线性累加），提升相同联系度下的虚空能获取量（M_C = 1 + B_C）。满联系度时仍然有效。",
  "costs": [
    { "item": "minecraft:flint", "count": 8 },
    { "tag":  "c:gems/quartz",   "count": 12 },
    { "tag":  "c:ingots/gold",   "count": 6 }
  ],
  "prerequisites": {
    "all": [ "root" ],
    "any": [],
    "groups": [],
    "not": []
  },
  "effects": [
    { "factor": "voidcore:output.contact_bonus", "op": "add", "value": 0.5 }
  ]
}
```

**这是 `data/voidcore/voidcore/upgrade_node/contact.json` 的真实内容**
（字段与数值逐字对应；只是把缩进压缩成易读形式）。

### 一个带 N-of-M 前置与时代入口的示例

```json
{
  "schema_version": 1,
  "category": "convenience",
  "layer": 5,
  "kind": "system",
  "role": "junction",
  "pacing": "milestone",
  "max_level": 1,
  "enabled": true,
  "era": 2,
  "era_entry": "era2_entry",
  "note": "时代Ⅱ入口：两条主干达标 + AE汲取或输出二选一（成本为占位值）",
  "costs": [ { "tag": "c:gems/diamond", "count": 8 } ],
  "prerequisites": {
    "all": [ "bandwidth", "contact" ],
    "any": [ "ae_extract", "output" ],
    "groups": [],
    "not": []
  },
  "effects": []
}
```

这也是 `era2_entry.json` 的真实内容。**注意 `era_entry` 的值必须是自己的节点 id**
（`"era2_entry"`），不是时代编号。时代入口**豁免时代门禁**（D16）——
否则入口会被自己要打开的门挡住。

---

## 8. 向后兼容说明

| 场景 | 行为 |
|---|---|
| 老数据包**没有** `schema_version` | 按 v1 解析，**完全正常** |
| 老数据包**没有** `category` | 一条 `CATEGORY_MISSING` **警告**，节点**照常可用** |
| 老数据包**没有** `effects` | 解析成空列表，节点可用但**无效果**（纯拓扑节点） |
| 老数据包有**未知字段** | 静默忽略（MC Codec 默认行为），不报错 |
| `schema_version` 是 2+ | **该文件被隔离**，其余节点照常 |

**结论：升级到本版本不需要改动任何既有数据包。** 只会多出 `CATEGORY_MISSING` 警告，
提醒你补上分类（不影响运行）。

---

## 9. 加载与隔离机制

理解这一点能省很多排查时间。

```
逐文件加载
  ├─ schema_version 不支持  → 跳过该文件，problems 里记一条
  ├─ JSON 解析失败          → 跳过该文件，problems 里记一条
  └─ 解析成功 → 进入候选集
         │
         ▼
    整树校验（UpgradeTreeValidator）
      ├─ 拓扑/前置/时代错误 → errors（内置节点出错 → 整树拒载）
      ├─ effects 非法       → 该节点**单独隔离**
      ├─ category 非法      → 该节点**单独隔离**
      └─ 隔离会向下游传播（第三方节点）
         │
         ▼
    原子发布（成功才替换旧快照，失败保留旧的）
```

**关键性质**：

- 一个坏文件**不会拖垮整棵树**（逐文件 try/catch）；
- 一个坏节点**不会拖垮整棵树**（隔离机制）；
- **`/reload` 失败时保留旧快照**，不会先清空再尝试；
- 被隔离的节点**不会下发给客户端**（否则玩家会看到永远点不亮的按钮）。

> 实现：`UpgradeNodeLoader`（prepare/apply 双缓冲）+ `UpgradeTreeHolder.publish`。

---

## 10. 调试

| 想确认 | 怎么做 |
|---|---|
| 节点是否被加载 | 看日志 `[voidcore] 当前升级树：gen=N 节点=M 抽样=...` |
| 哪些节点被隔离 | 看日志 `[voidcore] 隔离 xxx：原因` |
| 某个效果为什么不生效 | 检查该节点是否被隔离（`effects` 有错就整节点隔离） |
| 改了 JSON 有没有生效 | `/reload` 后看日志里的 `gen` 是否递增 |

⚠ **`/reload` 只在服务器运行时有效**，改完客户端也要重新打开界面。

---

## 11. 仍未实现的文档概念

以下是设计文档里出现过、但**代码不支持**的东西。写进 JSON 不会报错，但**没有作用**：

| 概念 | 出处 | 现状 |
|---|---|---|
| `levels[]` 数组 | 旧版本本文 | **从未实现**。用 `costs[]` + `max_level` |
| `effects[].curve`（非线性成长） | `MODIFIER_ARCHITECTURE.md` §2.4.1 | **预留字段，未实现**。Codec 里没有这个字段 |
| `lane` / `order`（自定义树布局） | `UPGRADE_TREE_GRAPH_DESIGN.md` §5.0 | **未进数据包**。当前同层节点按 id 字典序自动排布 |
| `neoforge:conditions`（条件加载） | `UPGRADE_COST_DESIGN.md` §4 | **明确延期**。整合包条件化内容暂不支持 |
| `category` 驱动 GUI 上色/筛选 | 设计讨论 | **未实现**。当前 category 纯粹是元数据 |
| 模块（`module`）节点效果 | `DAG_SAMPLE_9NODES.md` | 节点存在但 `enabled: false`；模块系统本身未实现 |
| 原理文本 `principleKey` | `RISKS.md` R5 | **零调用**。玩家看不到升级理由 |

**这些不是 bug，是「设计画了饼但还没做」。** 如果你需要其中某一项，得先让模组作者实现它。
