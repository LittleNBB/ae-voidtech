# 升级节点内容 API（作者手册）

- 更新：2026-11-28
- 面向：**整合包作者**、**附属模组开发者**
- 前置阅读：`UPGRADE_TREE_GRAPH_DESIGN.md`（拓扑模型）
- 状态：**接口设计冻结，未实现**

> ## ⚠⚠ 本文档的字段名与当前代码**不一致**，照本文写 JSON 会解析失败
>
> 2026-11-29 核对（M2-059 后）：本文 §3 / §12 展示的节点字段是
> `schema_version` / `category` / `nodeType` / `topologyRole` / `era: "era_1"` / `levels[]`，
> 而实际 `UpgradeNodeCodec` 只认：
>
> ```
> id(由路径推导) / layer / kind / role / pacing / prerequisites{all,any,groups,not}
> / costs / max_level / enabled / era / era_entry / note / effects[{factor,op,value}]
> ```
>
> 也就是说：**`nodeType` → 实际叫 `kind`；`topologyRole` → 实际叫 `role`；
> `schema_version` 与 `category` 代码不认；`levels[]` 不存在（成本是 `costs[]`，
> 等级上限是 `max_level`）；`era` 是整数不是 `"era_1"` 字符串。**
>
> 而且本文说「未实现」，实际**加载器 / Codec / 校验器 / 数据驱动升级树都已实现**
> （`ROADMAP §5.2` ① 标 ✅）。所以本文的「未实现」与「字段名」两处都过时。
>
> **以哪个为准**：以 `data/voidcore/voidcore/upgrade_node/*.json` 的真实文件
> 与 `UpgradeNodeCodec` 为准；`FACTOR_SPEC.md` §2 是因子 id 的权威表。
> 本文的实验性字段命名（`nodeType`/`topologyRole`）从未落地。
>
> 待有人重写本文时，应删掉本节警告并同步为真实字段。

> 本文讲**怎么添加自己的升级节点**，不讲模组内部怎么实现。
> 目标：不修改任何 Java 代码，只靠数据包就能增删改升级树内容。

---

## 1. 你能做什么

| 想做的事 | 怎么做 |
|---|---|
| 改官方节点的名称/描述/图标 | 用**相同 ID** 覆盖整个 JSON 文件 |
| 改官方节点的成本/效果/等级 | 同上 |
| 加自己的节点 | 用**自己的命名空间**新建 JSON |
| 把节点挪个位置 | 只改 `layout` |
| 改节点的解锁条件 | 只改 `prerequisites` |
| 禁用官方节点 | `"enabled": false` |
| 让节点依赖别人的节点 | 在 `prerequisites` 里引用其 ID（跨命名空间可以） |

---

## 2. 文件放哪

```
data/<你的命名空间>/voidcore/upgrade_node/<任意子路径>/<节点名>.json
```

**示例**：

```
data/mypack/voidcore/upgrade_node/throughput/my_bonus.json
   → 节点 ID 是  mypack:throughput/my_bonus
```

> ⚠️ 注意路径里有两个 `voidcore`：
> 第一个是**注册表所属模组**（固定写 `voidcore`），
> 第二个才是**你的节点路径**。这是 NeoForge 自定义注册表的目录规则。

**官方节点**在 `data/voidcore/voidcore/upgrade_node/` 下，ID 前缀是 `voidcore:`。

---

## 3. 一个节点的完整字段

```json
{
  "schema_version": 1,

  "category": "voidcore:throughput",
  "nodeType": "numeric",
  "topologyRole": "mainline",
  "era": "voidcore:era_1",

  "display": {
    "title": "mypack.upgrade.my_bonus.title",
    "description": "mypack.upgrade.my_bonus.desc",
    "icon": "minecraft:iron_ingot"
  },

  "layout": {
    "layer": 3,
    "lane": 0,
    "order": 10
  },

  "prerequisites": {
    "all": [
      { "type": "node_level", "node": "voidcore:throughput/root", "min_level": 1 }
    ]
  },

  "levels": [
    {
      "costs":   [ { "item": "minecraft:iron_ingot", "count": 8 } ],
      "effects": [ { "type": "voidcore:throughput.batch", "amount": 1 } ],
      "unlocks": [],
      "rewards": []
    }
  ],

  "enabled": true
}
```

### 3.1 字段表

| 字段 | 必填 | 取值 | 说明 |
|---|---|---|---|
| `schema_version` | ✅ | `1` | 版本号，未来格式升级用 |
| `category` | ✅ | `throughput` / `contact` / `convenience` | **设计侧分类，玩家不可见** |
| `nodeType` | ✅ | `numeric` / `system` / `content` / `rule` | 决定**形状** |
| `topologyRole` | ✅ | `root` / `mainline` / `branch` / `sub_branch` / `junction` / `leaf_reward` | 决定**拓扑作用** |
| `era` | ✅ | `era_1` / `era_2` / `era_3` | 所属时代 |
| `display.title` | ✅ | 语言键 | 节点名 |
| `display.description` | ✅ | 语言键 | 节点描述 |
| `display.icon` | ❌ | 物品 ID | 图标，不填则按 `nodeType` 画形状 |
| `layout` | ✅ | 见 §4 | 显示位置 |
| `prerequisites` | ✅ | 见 §5 | 购买条件 |
| `levels` | ✅ | 数组，见 §6 | 每级的成本/效果 |
| `enabled` | ❌ | `true`（默认）/ `false` | 是否启用 |

---

## 4. `layout`：只管画在哪

| 字段 | 含义 | 范围 |
|---|---|---|
| `layer` | 垂直层级，**从下往上**，0 是最底部 | 0 … 任意 |
| `lane` | 横向位置，**负数在左，正数在右** | 任意整数 |
| `order` | 同层排序（同层同 `lane` 时决定先后） | 任意 |

**重要**：`layout` **不影响能不能买**。把节点从第 2 层挪到第 5 层，前置条件一点不变。

**同理**：改 `prerequisites` **不会**自动挪动位置。这看似麻烦，实际是保护 —— 调整依赖关系不会打乱全图布局。

---

## 5. `prerequisites`：决定能不能买

### 5.1 三个逻辑组

```json
"prerequisites": {
  "all": [ ... ],    // 全部满足
  "any": [ ... ],    // 至少一个满足（为空 = 不要求）
  "not": [ ... ]     // 任一成立 → 永久不可达成
}
```

**三个可以同时使用**，求值顺序：`all` → `any` → `not`。

### 5.2 条件类型

| `type` | 必填参数 | 语义 |
|---|---|---|
| `node_level` | `node`, `min_level` | 指定节点达到某等级 |
| `contact` | `min`（0.0–1.0） | 联系度达到某值 |
| `era` | `era` | 已到达指定时代 |
| `module_installed` | `module` | 指定模块已安装 |
| `feature_unlocked` | `feature` | 指定能力已解锁 |
| `mod_loaded` | `modid` | 指定模组存在 |
| `structure_formed` | `structure` | **动态**：多方块结构当前成型 |

### 5.3 组合示例

**例 1：必须同时满足两个前置**

```json
"all": [
  { "type": "node_level", "node": "voidcore:throughput/batch_2", "min_level": 3 },
  { "type": "contact", "min": 0.25 }
]
```

**例 2：两条路任选其一**

```json
"any": [
  { "type": "node_level", "node": "voidcore:contact/growth_2", "min_level": 2 },
  { "type": "node_level", "node": "voidcore:contact/milestone_1", "min_level": 1 }
]
```

**例 3：时代入口（主干必须 + 支路任选）**

```json
"all": [
  { "type": "node_level", "node": "voidcore:main/n5", "min_level": 1 }
],
"any": [
  { "type": "node_level", "node": "voidcore:convenience/m5", "min_level": 1 },
  { "type": "node_level", "node": "voidcore:convenience/m6", "min_level": 1 }
]
```

**例 4：动态结构条件**

```json
"all": [
  { "type": "node_level", "node": "voidcore:era2/structure_entry", "min_level": 1 },
  { "type": "structure_formed", "structure": "voidcore:void_resonator" }
]
```

### 5.4 硬性要求

> ⚠️ **多前置时必须显式写 `all` 或 `any`。**
> 不允许写成 `"prerequisites": [A, B]` 让程序猜是「都要」还是「任一」。
> 含糊的写法会在加载期被拒绝。

---

## 6. `levels`：每一级单独配置

**不是** `maxLevel` + 一个公式，而是**逐级显式列表**。

```json
"levels": [
  {
    "costs":   [ { "item": "minecraft:iron_ingot", "count": 8 } ],
    "effects": [ { "type": "voidcore:throughput.batch", "amount": 1 } ]
  },
  {
    "costs":   [ { "item": "minecraft:iron_ingot", "count": 16 } ],
    "effects": [ { "type": "voidcore:throughput.batch", "amount": 1 } ]
  },
  {
    "costs":   [ { "item": "minecraft:gold_ingot", "count": 8 } ],
    "effects": [ { "type": "voidcore:throughput.batch", "amount": 2 } ]
  }
]
```

等级数 = `levels` 数组长度。上例是 3 级。

### 6.1 为什么逐级配置

| 逐级配置 | 公式 |
|---|---|
| 作者能精确控制曲线 | 作者要去理解代码里的倍率 |
| 好排查（哪级不对看那级） | 出错难定位 |
| 代价：节点多时要写很多 | 代价：不灵活 |

第一版选逐级，简单可靠。将来可加**可选**的曲线简写，但显式数据优先。

### 6.2 三类结果分开

| 字段 | 用途 | 示例 |
|---|---|---|
| `effects` | **持续生效**的数值 | 吞吐 +1、联系增速 +15% |
| `unlocks` | **永久解锁**能力 | `voidcore:auto_upgrade` |
| `rewards` | 购买时**一次性**给的东西 | 直接给几个物品 |

**不能混用**。「解锁新能力」不是数值效果，「送物品」不是解锁。

---

## 7. 效果词汇（白名单）

**只能使用下表中的效果**，写别的会在加载期被拒。

| `type` | 参数 | 说明 |
|---|---|---|
| `voidcore:throughput.batch` | `amount` | 单次吞噬量 +N |
| `voidcore:throughput.frequency` | `amount` | 吞噬频率 +N |
| `voidcore:throughput.parallel` | `amount` | 并行通道 +N |
| `voidcore:contact.growth` | `multiplier` | 联系增速 ×N |
| `voidcore:contact.cap` | `amount` | 联系上限 +N |
| `voidcore:contact.milestone` | `id` | 记录一个里程碑 |
| `voidcore:output.multiplier` | `multiplier` | 输出倍率 ×N |
| `voidcore:convenience.range` | `amount` | 作用范围 +N |
| `voidcore:convenience.filter` | `amount` | 过滤槽 +N |

**`unlocks` 的合法值**：

| 值 | 解锁什么 |
|---|---|
| `voidcore:auto_extract` | 从 ME 网络主动抽取 |
| `voidcore:fluid_input` | 流体输入 |
| `voidcore:chemical_input` | 化学品输入 |
| `voidcore:auto_upgrade` | 自动升级队列 |
| `voidcore:module_slot` | 模块槽位 |

---

## 8. 覆盖官方节点

### 8.1 整份覆盖

用**相同的 ID** 写一个文件，内容整份替换官方定义：

```
data/voidcore/voidcore/upgrade_node/throughput/root.json
```

> ⚠️ **整份覆盖，不是字段合并。** 你写的 JSON 缺了哪个字段，那个字段就用**默认值或直接报错**，
> 不会自动继承官方定义。所以覆盖时建议**照抄官方 JSON 再改**。

### 8.2 为什么要整份覆盖

字段级的合并语义难以预测（数组合并还是替换？删元素怎么表达？）。
整份覆盖虽然啰嗦，但行为**确定**。

### 8.3 禁用

```json
{ "$官方文件路径": "...", "enabled": false }
```

禁用后该节点不出现，**但引用它的节点会校验失败** —— 你需要在同一数据包里把这些引用也改掉。

---

## 9. 加载期校验

服务器启动 / `/reload` 时会检查，**失败会明确报出是哪个文件哪一行**。

### 9.1 拒绝加载（❌ 硬错误）

| 检查 | 报错示例 |
|---|---|
| JSON 格式错 | `mypack:throughput/x.json — 第 12 行语法错误` |
| 缺必填字段 | `mypack:throughput/x — 缺 nodeType` |
| 枚举值非法 | `mypack:throughput/x — category "foo" 不在 [throughput, contact, convenience]` |
| **循环依赖** | `mypack:a → mypack:b → mypack:a` |
| **前置指向不存在的节点** | `mypack:x 的前置 mypack:ghost 不存在` |
| `root` 却有前置 | `mypack:x — topologyRole=root 不应有 prerequisites` |
| 非 `root` 却无前置 | `mypack:x — topologyRole=mainline 必须有 prerequisites` |
| 效果类型不在白名单 | `mypack:x — 未知效果 "mypack:my_effect"` |
| 多前置未写 `all`/`any` | `mypack:x — prerequisites 必须是对象（all/any/not），不能是数组` |
| `levels` 为空 | `mypack:x — levels 不能为空` |

### 9.2 警告（⚠️ 能加载，但可能有问题）

| 检查 | 警告 |
|---|---|
| mainline/junction 的 `system`/`rule` 节点缺数值缓冲 | `mypack:x — 主要机制前无数值节点，节奏可能过快` |
| 孤立节点 | `mypack:x — 无前置也无后继，玩家可能永远看不到` |
| `layout` 位置重叠 | `mypack:a 与 mypack:b 在同一 layer/lane/order` |
| `leaf_reward` 有后继 | `mypack:x — leaf_reward 却有人依赖它` |

---

## 10. 常见错误

### 10.1 数组写前置

```json
❌ "prerequisites": [ { "type": "node_level", ... } ]
✅ "prerequisites": { "all": [ { "type": "node_level", ... } ] }
```

### 10.2 把解锁当效果

```json
❌ "effects": [ { "type": "voidcore:auto_upgrade" } ]
✅ "unlocks": [ "voidcore:auto_upgrade" ]
```

### 10.3 用 layout 表达依赖

```json
❌ 把 B 放在 A 正上方，以为这样就是「A 是 B 的前置」
✅ B 的 prerequisites 里显式引用 A
```

**连线只反映 `prerequisites`，不反映位置。**

### 10.4 覆盖时只写想改的字段

```json
❌ 覆盖官方 root.json 时只写 { "enabled": false }  ← 其他字段全丢
✅ 照抄官方完整 JSON，只改想改的字段
```

---

## 11. 给附属模组开发者

数据包只能**组合已有效果**。如果你想发明**全新的机制**（比如一种新的物质转化体系）：

| 谁 | 能做什么 |
|---|---|
| 数据包作者 | 配置内容（用已有效果） |
| 附属模组开发者 | 通过 Java 扩展 API **注册新效果类型** |
| void-core 核心 | 执行已注册的效果 |

**不开放**在 JSON 里写 Java 类名、脚本或任意表达式。

> 扩展 API 的具体形态（接口签名、注册方式）**尚未设计**，等数据驱动框架落地后再定。

---

## 12. 尚未实现

本文是**接口设计**，当前代码里：

| 项 | 状态 |
|---|---|
| `voidcore:upgrade_node` 注册表 | ❌ 未实现 |
| JSON Codec | ❌ 未实现 |
| 校验器 | ❌ 未实现 |
| 效果执行 | ❌ 未实现 |
| 存档迁移（`int[]` → `Map<ResourceLocation,Integer>`） | ❌ 未实现，**这是硬前置** |

现有的 `UpgradeTree` 是硬编码 `List.of(new Upgrade(...))`，**不支持本文描述的任何特性**。

依赖链见 `ROADMAP.md` §5.1。
