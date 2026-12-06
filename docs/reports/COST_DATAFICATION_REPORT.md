# 成本数据化：交付报告

> **时效：D 历史快照（交付已完成）** · 交付 2026-11-28 · 复核 2026-12-06
>
> **已过期**：开头「网络协议与 GUI 显示待决定」—— 两项**都已决定并实现**：
> `UpgradeTreeSyncPayload` 携带 `costs`；GUI 改为读 `node.costs()`（`PowerCoreScreen.java:459-475`）。
> 现状见 `STATUS.md`。见 `docs/DOC_STATUS_POLICY.md` §二。

- 日期：2026-11-28
- 状态：**数据结构完成；网络协议与 GUI 显示待决定**
- 前置：`docs/design/UPGRADE_COST_DESIGN.md`、`docs/research/COST_DATAFORM_RESEARCH.md`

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
`docs/design/RULE_COMPONENTS_DESIGN.md` §7：规则层要能离线测试）。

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

### 5.5.2 🔴 我的第一次诊断是错的

我最初判断「NeoForge 里没有任何 `c:` 标签」，据此把 9 个 JSON 全改成原版物品。
**那个判断是错的** —— 我的 jar 搜索匹配式写错了。

实际核查（`neoforge-21.1.249-sources.jar`）：

```
data/c/tags/ 下的子目录：
  block: 134   item: 277   fluid: 13   worldgen: 94   entity_type: 6
```

**277 个 `c:` item 标签真实存在**，且我用的六个全在：
`c:ingots/iron`、`c:ingots/copper`、`c:ingots/gold`、
`c:gems/quartz`、`c:gems/diamond`、`c:dusts/redstone`。

`c:ingots/iron.json` 的内容：

```json
{"values": ["minecraft:iron_ingot", {"id": "#forge:ingots/iron", "required": false}]}
```

### 5.5.3 真正的根因：**展开时机太早**

加诊断后拿到决定性对照：

```
[PROBE2]    AddReloadListenerEvent 阶段:  present=true  size=0
[TAGPROBE3] ServerStartedEvent 之后:      present=true  size=1
```

**标签存在且已被绑定，但内容还没填充。** 我在构建升级树时展开标签，
那个时间点（数据包重载阶段）标签内容仍为空。

这是**生命周期问题**，不是「标签不存在」。

### 5.5.4 正确修法：**惰性展开**

`UpgradeCost` 不再在构建时展开，改为保存原始 `CostEntry`，
在 `items()` 被调用时（支付时）才展开：

```java
public static UpgradeCost ofEntries(List<CostEntry> entries)  // 懒展开
public List<ItemStack> items()      // 此时才解析标签
public boolean unusable()           // 标签空 → 买不了（不是免费）
```

`ServerUpgradeAccess.buildCosts()` 只传 `CostEntry`，不展开。

### 5.5.5 最终验证（通过）

服务器启动后实测所有 9 个节点的 L1 成本：

| 节点 | 标签来源 | 展开结果 |
|---|---|---|
| `chemical_input` | `c:ingots/gold` | **minecraft:gold_ingot × 8** |
| `fluid_input` | `c:ingots/copper` | **minecraft:copper_ingot × 16** |
| `ae_extract` | `c:gems/quartz` | **minecraft:quartz × 32** |
| `era2_entry` | `c:gems/diamond` | **minecraft:diamond × 8** |
| `output` | `c:ingots/iron` | **minecraft:iron_ingot × 12** |

**`gold_ingot` 而不是 `gold_ore`** —— 这是我中途误改的值，
现在被标签解引用成正确物品，证明标签真的生效了。

全部 `unusable=false`，零错误。

### 5.5.6 二次验证结果（旧，已作废）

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
