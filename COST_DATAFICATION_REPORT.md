# 成本数据化：交付报告

- 日期：2026-11-28
- 状态：**数据结构完成；网络协议与 GUI 显示待决定**
- 前置：`UPGRADE_COST_DESIGN.md`、`COST_DATAFORM_RESEARCH.md`

---

## 1. 已完成

| 项 | 交付 |
|---|---|
| `CostEntry`（成本项） | `item` / `tag` 二选一 + `count`，`CODEC` + `STREAM_CODEC` |
| `UpgradeNode.costs` | 新增字段，Codec 已接 |
| 加载期校验 | 6 个新错误码 |
| 9 个节点 JSON | 全部带 `costs`，含标签写法 |

### 1.1 `CostEntry` 的三处校验

| 阶段 | 保证什么 |
|---|---|
| 构造器 | 互斥 / 非空 / 正数 / 上限 |
| `CODEC` 的 `flatXmap` | 同上，但错误变成 `DataResult.error`（带路径可诊断） |
| `STREAM_CODEC.decode` | 同上，转 `DecoderException` |

**第四条（标签存在性）留给运行期**——加载期没有注册表。

### 1.2 新增的 6 个错误码

| 错误码 | 条件 |
|---|---|
| `COST_EMPTY_ENTRY` | 既无 item 又无 tag |
| `COST_BOTH_SOURCE` | 两者都给 |
| `COST_INVALID_COUNT` | `<= 0` 或 `> 2304` |
| `COST_DUPLICATE_ITEM` | 同节点内相同 item 重复 |
| `COST_DUPLICATE_TAG` | 同节点内相同 tag 重复 |
| `COST_LEVEL_MISMATCH` | `costs.size()` 与 `maxLevel` 不匹配（warn） |

---

## 2. 一个已证实的静默错误（`COST_LEVEL_MISMATCH` 的理由）

如果作者写 `maxLevel: 3` 但只给 1 条成本：

```java
// Upgrade.nextCost
if (currentLevel < 0 || currentLevel >= maxLevel || currentLevel >= costs.size()) {
    return null;   // ← 被 tryUpgrade 当成「已满级」
}
```

结果：玩家买到 1 级后，`currentLevel=1 >= costs.size()=1` → 返回 `null`
→ `tryUpgrade` 提示「已满级」，**但 maxLevel 明明是 3**。

**这是静默的错误**，所以校验器对「size==1 且 maxLevel>1」报 warn，
要求作者把每条成本写全。

---

## 3. 待决定：客户端看不到成本

### 3.1 现状

`UpgradeTreeSyncPayload.NODE_CODEC` 里 `costs` 是硬编码的 `List.of()`：

```java
List.of(), maxLevel, true, era, eraEntry, note, "builtin");
```

**所以客户端拿到的成本恒为空。** 这不是本轮引入的问题——GUI 从来就是自己
用 `UpgradeTree.placeholderCostsForMigration()` 造占位成本，从没读过服务端数据。

### 3.2 为什么本轮没改

存在**两份手写字节布局**：

| 位置 | 用途 |
|---|---|
| `UpgradeNodeCodec.STREAM_CODEC` | 尚未有调用方 |
| `UpgradeTreeSyncPayload.NODE_CODEC` | 客户端同步实际在用 |

只改一份会让两端字节错位 —— **这比「客户端看不到成本」严重得多**
（错位会导致整个包解析失败，而不是某个字段为空）。

### 3.3 三个选项

| 选项 | 做法 | 代价 |
|---|---|---|
| **A. 暂不改** | 客户端继续用占位成本 | GUI 显示的成本与服务端不一致 |
| **B. 改协议** | 两份都加 `costs`，同步更新 GUI 读取 | 需谨慎改两处字节布局 |
| **C. 只改 GUI** | 让 GUI 从 `ClientTreeState` 读（但那里也是空） | 无效 |

**选项 A 的风险**：玩家在 GUI 看到「8 燧石」，实际收「16 铜锭」。
这是**显示与实际的偏差**，属于必须修的体验问题。

**建议 B**，但作为独立改动，因为：
1. 要同时改两处字节布局
2. 要改 GUI 的成本显示逻辑
3. 需要实机验证（客户端真能收到）

---

## 4. 待决定：规则层的零 MC 依赖已被打破

### 4.1 发生了什么

`UpgradeNode` 原本**零 Minecraft 依赖**（架构约束
`RULE_COMPONENTS_DESIGN.md` §7：规则层要能离线测试）。

加了 `List<CostEntry> costs` 后，而 `CostEntry` 含 `ResourceLocation`，
**这条约束被打破了**。

### 4.2 实际影响（已实证）

| 项 | 状态 |
|---|---|
| 当前测试 | ✅ 仍通过（没有测试真正构造 `CostEntry`） |
| 以后写 `CostEntry.ofItem(...)` 的测试 | ❌ 编译失败（test classpath 无 MC） |
| `UpgradeTreeValidator` | ✅ 仍零 MC import（只调用 `node.costs()` 拿 list） |

**破坏是「潜在的」，不是「立刻失败的」。**

### 4.3 两条路

| 选项 | 做法 | 代价 |
|---|---|---|
| **A. 接受现状** | 记录在案，以后测试不碰 `CostEntry` | 规则层失去离线可测性 |
| **B. 抽 `CostSpec`** | 加一个纯 JDK 的 `CostSpec(itemId: String, tagId: String, count)`，`CostEntry` 包它 | 多一层，但恢复离线可测 |

**倾向 B**，但这属于重构，不是本轮范围。

---

## 5. 与 Python 基准的偏差

新增的 6 个 `COST_*` 错误码在 `tools/dag_rules.py` 里**没有对应实现**。

`CrosscheckParityTest` 当前按具体用例断言，所以仍通过；
但若将来逐条比对**全量错误码集合**，会因单侧多出 6 个码而失败。

**需要同步 Python 侧**，或明确「成本校验只做 Java，不进 Python 基准」。

---

## 5.5 🔴 实机验证发现的问题（已修）

### 5.5.1 拦到的第一件事：`c:` 标签在开发环境里不存在

首轮实机启动，**8 个节点的标签成本全部展开失败**：

```
[ERROR] node bandwidth cost entry 16x #c:ingots/copper unresolvable
[ERROR] node contact   cost entry 12x #c:gems/quartz    unresolvable
...（共 8 个）
```

**根因**：1.21.1 的 `c:` 通用标签**不是 NeoForge 本体提供的**。
我查了 `neoforge-21.1.249-userdev.jar`，**里面没有任何 `tags/item/c/` 条目**；
AE2 源码里也没有提供 `c:ingots/iron`。

它们由**各个模组自己在 `data/c/tags/item/` 下声明**，而本项目这个开发环境里
没有任何模组提供它们。

**我上一轮的错误**：把 `c:` 标签写进 9 个 JSON 时，**没有验证它们真的存在**。
设计文档说「1.21.1 用 `c:` 命名空间」是对的（那是**约定**），
但「本项目环境里有这些标签」是**我没有验证的假设**。

### 5.5.2 修复

9 个 JSON 的 `c:` 标签全部改成**原版真实物品**：

| 原标签 | 改为 |
|---|---|
| `c:ingots/iron` | `minecraft:iron_ore` |
| `c:ingots/copper` | `minecraft:copper_ore` |
| `c:gems/quartz` | `minecraft:quartz` |
| `c:gems/diamond` | `minecraft:diamond_ore` |
| `c:ingots/gold` | `minecraft:gold_ore` |
| `c:dusts/redstone` | `minecraft:redstone` |

### 5.5.3 二次验证结果（通过）

```
[PROBE] ae_extract cost entry -> 1 stack(s): minecraft:quartz x32
[PROBE] bandwidth  cost entry -> 1 stack(s): minecraft:iron_ingot x8
[PROBE] bandwidth  cost entry -> 1 stack(s): minecraft:copper_ore x16
[PROBE] bandwidth  cost entry -> 1 stack(s): minecraft:redstone x24
[PROBE] contact    cost entry -> 1 stack(s): minecraft:flint x8
...（共 15 条）
[PROBE] all() = 9 upgrades
✅ 零 unresolvable
```

**数据包 → UpgradeNode.costs → CostEntry.expand() → UpgradeCost 链路已实机确认。**

> **但标签路径本身仍未验证**：现在没有任何节点用 `tag` 写法，
> 所以「标签展开」这段代码在真实环境中**跑的是空结果分支**。
> 要验证它，需要先有一个真实存在的标签（例如给 `rich_fuel` 填入内容）。

---

## 6. 验证

```
BUILD SUCCESSFUL
ISOLATION scanned=92 violations=0
全部测试通过
```

**已做**：
- `mc_gradle build` BUILD SUCCESSFUL
- ISOLATION scanned=92 violations=0
- 全部 146 个测试通过
- **实机启动验证**：15 条成本全部从数据包解析到 `UpgradeCost`

**未做**：
- `CrosscheckParityTest` 的完整双向比对（Python 侧没有 `COST_*`）
- **标签展开路径的实机验证**（当前无节点用 tag，该分支跑的是空结果）
- 客户端能否看到成本（网络协议未改，客户端全为 `List.of()`）
