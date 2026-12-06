# Phase 3 迁移设计：`level` → `purchased`
> **时效：E 已废止** · 复核 2026-12-06 · 见 `docs/DOC_STATUS_POLICY.md` §二。
> 保留理由与取代者见 `docs/INDEX.md` §3.5。


> 本文是 Phase 3 的**前置设计**（用户裁决：「Phase 3 需单独设计存档与网络迁移后」）。
> 实施必须严格按本文的边界执行。

## 1. 语义变更

| | 旧 | 新 |
|---|---|---|
| 节点属性 | `max_level: int` | **不存在**（节点一次可买） |
| 玩家状态 | `level: int`（0..max） | `purchased: boolean` |
| 计算层接口 | `forLevel(base, level)` | `forPurchase(base, purchased)` |
| 可重复购买 | 是 | **否** |
| 同效果多份 | 靠等级 | **靠节点副本**（多个 1 级节点） |

**为什么这样改**：用户裁决「同类效果可有任意多个节点副本」。
副本化让「节点数」成为作者可见的显式选择，而不是藏在 `max_level` 里的隐含维度。

## 2. 存档迁移（仅设计，本轮不改实现）

### 2.1 现有格式

```
"upg2": {                      // CompoundTag
    "voidcore:bandwidth": 3,   // 节点 id → 等级 int
    "voidcore:contact": 2
}
"upg": [int]                   // 旧下标数组，仅迁移期读取
```

### 2.2 目标格式

**本轮不改。** NBT 键名、类型、结构全部保持 `"upg2": {id: int}`。

理由：`level >= 1 → purchased = true`，而 `level <= 0` 的项在新实现里**本来就不写入表**
（`fromRawMap` 已有「等级 ≤ 0 → 丢弃」规则）。所以：

| 旧存档值 | 新实现读作 |
|---|---|
| 缺失 / 0 | 未购买（不在表里） |
| 1 | 已购买 |
| 2 或 3 | **已购买**（多出的等级被忽略） |

即 **`>=1 → true` 零成本成立，不需要写迁移代码**。

### 2.3 为什么不做「真 boolean」

若把 NBT 值类型从 `putInt` 改成 `putBoolean`：
- `CompoundTag.getInt(key)` 读布尔值会返回 **0**（类型不匹配）
- 症状：**所有玩家的所有升级静默清零**
- 这是本项目最高风险的一类改动（与 R1 的「静默断链」同源）

**本轮不冒这个险。** 将来若要真正改成 boolean，必须：
1. 写盘前先探测是否有旧格式（`contains(key, TAG_INT)`）
2. 读时双分支兼容（TAG_INT → `>0`；TAG_BYTE → 直接读）
3. 写盘统一成新格式，且**保留旧键不删**（与 `upg` → `upg2` 的契约 §2.4 一致）

### 2.4 `levelOf` 的退场

`UpgradeLevelData.levelOf(id)` 保留为 `@Deprecated`，语义收窄为「0 或 1」。
新增 `isPurchased(id)` 作为唯一推荐读法。这样：
- 现有调用点不会因改名而集体编译失败
- 编译期能通过 `-Xlint:deprecation` 看到还有谁在用旧语义
- 最终删除 `levelOf` 时，调用点已全部清理

## 3. 网络迁移

### 3.1 哪些字段变

| 位置 | 旧 | 新 |
|---|---|---|
| `UpgradeNodeCodec`（JSON） | `"max_level": 3` | **删除字段** |
| `NodeEffectWire`（effect 线格式） | 不变 | 不变 |
| `UpgradeTreeSyncPayload`（树同步） | 节点含 `maxLevel` | **删除该字段** |
| `UpgradeBuyRequestPayload` | `expectedLevel: int` | `expectedPurchased: boolean` |
| `ContainerData` 槽位 | 等级数组 | 购买状态数组（1 bit/节点，仍用 int 槽） |

### 3.2 协议版本

`UpgradeTreeSyncPayload.PROTOCOL_VERSION`: `"3"` → **`"4"`**
`UpgradeBuyRequestPayload.PROTOCOL_VERSION`: `"2"` → **`"3"`**

**为什么必须升**：删除字段会让旧客户端把后续字节当成 `maxLevel` 读，整包串位。
NeoForge 在握手阶段比对版本字符串，不等则拒绝连接 —— 所以旧客户端不会读到错位数据，
它在世界加载前就被挡住。这正是项目不需要「按版本分支解码」的原因。

### 3.3 线格式预算

删除 `maxLevel`（varint，1~2 字节）**让包变小**，不会撞上限。
`MAX_NODES = 760` 保持不变（Phase 1 已按 `multiply_raw` 重算）。

## 4. 状态机变更（购买闸门）

旧：`NO_SNAPSHOT → NO_NODE → DISABLED → STALE_LEVEL → MAXED → ERA_LOCKED/PREREQ`
新：`NO_SNAPSHOT → NO_NODE → DISABLED → STALE_STATE → ALREADY_PURCHASED → ERA_LOCKED/PREREQ`

| 旧枚举 | 新枚举 | 说明 |
|---|---|---|
| `MAXED` | `ALREADY_PURCHASED` | 「已满级」→「已购买」 |
| `STALE_LEVEL` | `STALE_STATE` | 幂等闸门仍在，比较的是「以为没买 vs 实际已买」 |

**`STALE_STATE` 必须仍在 `ALREADY_PURCHASED` 之前**：一次双击的第二个包语义是
「我以为还没买」，此刻节点可能已被第一个包买走。先报「状态过期」才说得清，
先报「已购买」会让日志分不清「真的重复点」与「过期包被拦」。

## 5. `forLevel` → `forPurchase` 的数学

旧（按等级展开）：

| rule | 等级语义 |
|---|---|
| ADD | `value × level` |
| MULTIPLY | `value ^ level` |
| MIN/MAX/OVERRIDE | `value`（不乘） |

新（一次性）：**全部退化为 `value`**。

因为 `level` 恒为 1（已购买）或不存在（未购买）：
- `ADD`: `value × 1 = value`
- `MULTIPLY`: `value ^ 1 = value`
- `MIN/MAX/OVERRIDE`: `value`

**这是一个巨大的简化**：`forLevel` 里那个「一个 level 兼三职（数量/幂次/哨兵）」的设计
（审计里标记为最高风险项）彻底消失。`level` 不再有歧义，因为它不再是参数。

## 6. 取消 `COST_LEVEL_MISMATCH`

旧校验：「`costs.size()` 必须等于 `max_level`」。
新：节点一次购买 → `costs` 应当**恰好 1 项**（或 0 项 = 免费节点）。

新错误码：`COST_COUNT_INVALID`（`costs.size() > 1` 视为作者错误）。
保留「0 项合法」：纯前置/解锁节点不收费是正常设计。

## 7. 实施顺序（必须严格）

1. **数据层**：`UpgradeNode` 删 `maxLevel`；`UpgradeLevelData` 加 `isPurchased`
2. **JSON**：9 个节点文件删 `max_level`，`costs` 裁成 1 项
3. **计算层**：`FactorContribution.forLevel` → `forPurchase`（语义退化）
4. **闸门**：`MAXED` → `ALREADY_PURCHASED`
5. **网络**：两处升号 + 删 `maxLevel` 字段
6. **GUI**：等级显示 → 「已购买 / 可购买」
7. **测试**：全部跟随

每步之后编译 + 跑测试，不允许一次性全改完再编。
