# 存档与状态一致性审计（P1-B3）

> **时效：A 现行（结论未变）** · 审计 2026-11-30 · 复核 2026-12-06
>
> 复核确认：跨字段存档不变量的结论仍成立，相关测试（`PersistenceCrossFieldInvariantsTest` 等）仍在。
> 注意：审计基线的 `SUBMIT_GATE_OPEN` 仍为 `false`，与文中假设一致。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 审计日期：2026-11-30
- 审计基线：`quality/economy-persist`（基于 `main` 的 `34715c7`）
- 审计对象：`PowerCoreBlockEntity` 的存档写入 + 三个纯 JDK 编解码器 + 队列/合成单状态机
- **范围限制（用户明令）**：不改 `PowerCoreBlockEntity.java` 的存档写入逻辑。本文只审计、只补测，不动写入顺序，不动键名。
- 配套测试：`src/test/java/dev/voidcore/upgrade/queue/craft/PersistenceCrossFieldInvariantsTest.java`
- **行号基准**：本文所有 `PowerCoreBlockEntity.java` 行号都是**本轮 P1-B2 改动之后**的（新增 `TICKS_PER_SECOND` 占 21 行，把其后全部下移）。改动前请各行号减 21。

---

## 0. 结论摘要

1. **一张 tag 有 3 个写者、4 个顶层键、10 个 BE 标量键，此前没有任何测试检查它们不撞车。**（§1.1）撞车不报错，症状是「队列莫名少项」或「合成单的 nodeId 变成队列的 nodeId」。已补 I1（§3）。
2. **`levels` 与 `legacyLevels` 的关系是「一个权威 + 一个字节级保管」，且代码与用户描述完全一致**，没有描述偏差。但「迁移后旧键不删」这条契约**在纯 JUnit 里无法验证** —— `UpgradeLevels.save/load` 的签名带 `CompoundTag`。（§2.1）
3. **「有队列项但无 ticket」是合法态且是常态**（队列是计划表，ticket 只在真实提交时才有）；**「有 ticket 但队列项已不存在」也是合法态**（`onCraftTicketTerminal` 明确处理了这种情况，`PowerCoreBlockEntity.java:581-599`）。真正危险的是第三种：**「有 ticket 但 link 对象丢失」** —— 它在写档时被跳过（`CoreCraftingRequester.java:733-739`），所以重启后那张单<b>静默消失</b>，而队列项还在。（§2.3）
4. **`pendingRemoval` 不落盘是正确取舍，但它产生了一个真实的、此前无测试记录的副作用**：重启后玩家删过的项会回来；更细节的是，「对不存在 id 的陈旧标记」会让之后的 `removeByPlayer` **静默不记拒绝名单**（§3 I4）。这是当前代码的真实语义，已在测试里如实钉住。
5. **`ingestBuffer` 与 ticket 的关系没有任何「归属」记录**，这是 `canAcceptSubmission` 第三条闸门存在的全部理由（`CraftTicketRegistry.java:195-200`）。该闸门此前只测了「恒为 false」，没测「严格更强」。已补 I3。

---

## 1. 存档的物理形状（先看清有多少写者）

### 1.1 一张 `CompoundTag` 上的所有键

`PowerCoreBlockEntity.saveAdditional`（`:1869-1926`）的执行顺序：

```text
super.saveAdditional(tag)                    ← AE2 基类（节点数据、proxy 标记）
├─ 10 个自己的标量/容器键                    ← :1872-1899
├─ craftingRequester.saveToTag(tag)          ← :1910（合成单 + 产物缓冲区）
│    ├─ CraftPersistCodec.K_TICKETS          ← "voidcoreCraftTickets"
│    └─ CraftPersistCodec.K_BUFFER           ← "voidcoreIngestBuffer"
└─ UpgradeQueueCodec.encode(wrap(tag), …)    ← :1923-1925
     ├─ UpgradeQueueCodec.K_QUEUE            ← "voidcoreUpgradeQueue"
     └─ UpgradeQueueCodec.K_AUTO_PAUSED      ← "autoResearchPaused"
```

BE 自己的 10 个键（`:70-112`）：

| 键 | 常量 | 类型 | 行 |
|---|---|---|---|
| `contact` | `NBT_CONTACT` | DOUBLE | `:70` |
| `ema` | `NBT_EMA` | DOUBLE | `:90` |
| `waste` | `NBT_WASTE` | DOUBLE | `:91` |
| `contactDecayStart` | `NBT_CONTACT_DECAY_START` | LONG | `:93` |
| `contactDecayFrom` | `NBT_CONTACT_DECAY_FROM` | DOUBLE | `:95` |
| `lastConsumeTick` | `NBT_LAST_CONSUME_TICK` | LONG | `:101` |
| `upg` | `NBT_LEVELS_LEGACY` | INT_ARRAY | `:109` |
| `card` | `NBT_CARD` | COMPOUND | `:110` |
| `fe` | `NBT_FE` | DOUBLE（旧档 INT） | `:111` |
| `input` | `NBT_INPUT` | COMPOUND | `:112` |

加上 `UpgradeLevels.save()` 产的 `upg2`（`:1885-1888` 逐键并入），以及 AE2 基类自己写的东西。

**四个写者共用一张表，任意两者撞键都不会报错。** 这是本次审计发现的最大的「无测试防区」。

### 1.2 读档顺序（这是硬约束，不是风格）

`loadTag`（`:1928-2036`）的顺序：

```text
① super.loadTag                          ← AE2 基类
② 10 个标量（含 NaN/Infinity 清洗）      ← :1932-1960
③ this.levels = UpgradeLevels.load(tag)  ← :1967（三分支：upg2 / upg / 空）
④ legacyLevels = tag 里的原样 int[]      ← :1970-1974
⑤ cardHandler / inputHandler             ← :1975-1980
⑥ craftingRequester.restoreFromTag(tag)  ← :1996（先缓冲区、后合成单）
⑦ UpgradeQueueCodec.decodeInto(tag, …)   ← :2007-2010
```

**⑥ 必须早于 ⑦**（`:1986-1995` 的注释）：串行策略要求「先恢复旧 link，再允许队列提交新任务」。若反了，区块重载后的头几 tick 里旧任务还没重挂进 nexus，调度器却以为活动槽是空的 → 提交第二单 → 两单并行、两笔账改同一份库存。

**这条顺序没有任何纯 JDK 的借口可以观测。** 它只由注释与人工评审守护。已在测试里显式记录为「覆盖不到」（`PersistenceCrossFieldInvariantsTest$NotCoveredHere`）。

### 1.3 写档的触发条件

`tickServer`（`:1395-1398`）：

```java
boolean significant = Math.abs(contact - prevContact) > SIGNIFICANT
        || consumed > 0
        || out.waste() > SIGNIFICANT
        || Math.abs(feStored - feBefore) > SIGNIFICANT;
if (significant || tickCounter % TICKS_PER_SECOND == 0L) setChanged();
```

即「每 20 tick 至少落一次盘」。这解释了为什么「退出重进能把联系度钉高」这类利用被堵住了 —— 但也意味着**最坏情况下 20 tick 的状态会丢**。这与 §2.2 的下降进度、吞噬节流进度是同一个设计取舍（都必须落盘，否则会被反复重进利用）。

---

## 2. 跨字段不变量（逐条，带 path:line）

### 2.1 `levels` 与 `legacyLevels`

| 项 | 事实 | 位置 |
|---|---|---|
| `levels` 是**唯一权威** | 新格式只写 `upg2` | `UpgradeLevels.java:100-115`、`PowerCoreBlockEntity.java:1882-1888` |
| `legacyLevels` 是**字节级保管** | 读进来什么样、写回去什么样 | `PowerCoreBlockEntity.java:415-431`（字段注释）、`:1889-1894`、`:1967-1973` |
| 新档**不产生** `upg` | `legacyLevels == null` 时不写 | `:1892` |
| 迁移后旧键**不删** | 契约 §2.4 | `SAVE_MIGRATION_CONTRACT.md:89` |
| 旧键会**停在迁移那一刻** | 玩家迁移后新买的等级不进旧键 | `:425-426` 明确写出这是刻意取舍 |

**不变量**：`legacyLevels != null` ⟺ 读到过 `upg` AND `upg` 是 INT_ARRAY。

**用户描述与代码一致**（「旧键只是降级兜底，权威数据只有 upg2」），无偏差。

**之前有测试吗？** 部分：
- `UpgradeLevelDataTest` 穷举了**纯数据层**的迁移（`LEGACY_ORDER` 逐下标、短/长数组、负等级），用独立冻结快照交叉验证（`:38-48`）。
- **没有**任何测试覆盖 `UpgradeLevels.save/load` 那层薄适配（`upg2` 优先、`upg` 回落、`legacyLevels` 原样搬运）。

**风险等级：中。** 那层薄适配是 30 行纯转发，但它有一个非平凡分支：`:132-134` 的「`upg2` 里又套了一层 `upg2` 时自动下沉一层」。这是真踩过的坑（调用方把 `save()` 的返回值整个再 `put` 一层），而且它**只在实机上才会发生**。

**建议**：无法补纯测试（`CompoundTag` 是 MC 类型）。只能靠 `UpgradeLevels.java:124-151` 的编译期类型检查 + 实机存档验证。已记为遗留风险（§5）。

### 2.2 「有队列项但无对应 ticket」——合法，而且是常态

| 状态组合 | 合法？ | 依据 |
|---|---|---|
| 队列项有、ticket 无 | ✅ **常态** | 队列是「玩家想要什么」（`QueueEntry.java:11-16`），ticket 只在 `CraftTicketRegistry.register` 时才有；而 `register` 被 `SUBMIT_GATE_OPEN=false` 拦死（`CraftTicketRegistry.java:71`、`:234-247`）。**当前版本永远不会产生真实 ticket** |
| ticket 有、队列项无 | ✅ **合法** | 玩家删了正在合成的项 → 两段式：标记 `pendingRemoval` → 等终局。但 `onCraftTicketTerminal`（`:581-599`）在终局时 `confirmRemoval`，所以正常路径下两者会一起消失。**异常路径**：玩家用 `acknowledge-orphan` 放弃了一张孤儿单，而队列项从未被标记 → 队列项留下、ticket 消失 |
| ticket 有、队列项无、且**link 对象丢失** | ⚠️ **危险** | 见 2.3 |

**「有 ticket 但队列项已被删」是合法态的证据**：`QueuePlanner` 的活动项分支（`:298-304`）只按 `active.nodeId().equals(nodeId)` 匹配，匹配不到就不影响任何项。所以一张 ticket 的 nodeId 即使不在队列里，planner 也不会崩、不会误删别的项。

**之前有测试吗？** 有，且覆盖得好：
- `QueueActiveCraftRemovalTest$ActiveTicketLookup`：`activeTicketFor` 按 nodeId 定位、别的节点返回 null、大小写敏感。
- `QueueActiveCraftRemovalTest$TwoPhaseRemoval`：标记后删不掉、确认后才删、未标记的 `confirmRemoval` 什么都不做。
- `CraftTicketRegistryGateTest$RestoreIsNotGated`：恢复的普通单必须占槽（2026-12-02 那次修正的回归）。

**风险等级：低。** 这条链的测试密度是全项目最高的之一。

### 2.3 ⚠️ 真正危险的那条：ticket 有、link 无

`CoreCraftingRequester.saveToTag`（`:726-756`）：

```java
for (CraftTicket ticket : registry.allTickets()) {
    ICraftingLink link = links.get(ticket.craftId());
    if (link == null) {
        // 有账无 link：这张单无法与 AE2 重建关联，写了也只是垃圾。
        VoidCore.LOGGER.warn("[voidcore] 合成单 {} 没有对应的 link，跳过落盘（{}）", …);
        continue;   // ← 静默跳过
    }
    …
}
```

**后果链**：
1. 那张单**不写进存档**；
2. 重启后 `restoreFromTag` 读不到它 → registry 里没有它；
3. 活动槽**看起来是空的**；
4. `QueuePlanner` 第 ③-2 支（`:338-340`）不再 `Wait` → 下一轮可能 `Execute` 或 `Craft`；
5. 而 AE2 那边**可能仍在跑那一单**。

这正是 `CraftTicketRegistry` 类注释里反复强调要防的「两单并行、两笔账改同一份 ME 库存」。

**为什么它是「有意的取舍」而不是 bug**：没有 link 就无法重建关联，写一条「有账无 link」的记录到盘上，恢复时也只会被 `CraftPersistCodec.decodeTickets` 以「缺少 link 子节点」丢弃。所以**写与不写的结果相同** —— 代码选了不写并打 WARN。

**但 WARN 之后的后果没有任何补偿**：没有任何机制记住「这里曾经有一张单」。所以严格说，这是一个**已知的、被接受的、但缺少兜底的缺口**。

**风险等级：中高。** 触发条件需要 link 丢失（`forgetLink` 只在 `acknowledge-orphan` 后调用，`onChunkUnloaded`/`setRemoved` 不清 links），所以不是常见路径；但一旦触发就是静默的资产/账目风险。

**是否该修？** **不属于本组范围**。修法有三种，每一种都需要用户裁决：
- (a) 允许写「无 link 的 ticket」，并让 `CraftPersistCodec` 接受它（恢复成 `ORPHANED`）—— 改变存档格式，**明确禁止**；
- (b) 把 `links` 的生命周期从 BE 提到不随 chunk 卸载清空的地方 —— 架构改造；
- (c) 打 ERROR 并让 `craftTickets` 保留一个「不可落盘的单」标记，让诊断命令能看见 —— 中等改动。

**推荐 (c)，但必须用户批准。** 已列进 §4 的建议清单并标为「待裁决」。

### 2.4 `ingestBuffer` 与 ticket 的关系

| 事实 | 位置 |
|---|---|
| 缓冲区**不记录归属**（按 itemId 聚合，不记哪一单的产物） | `CraftIngestBuffer.java:71-75`、`CraftTicketRegistry.java:195-200` |
| 因此「缓冲区非空」必须阻止新提交 | `CraftTicketRegistry.java:208-210` 第三条闸门 |
| 缓冲区**比单活得更久**（单结束、物品还在缓冲） | `CoreCraftingRequester.java:722-724` |
| 所以缓冲区**独立落盘**，与 ticket 列表并列 | `CraftPersistCodec.encodeBuffer`（`:221-235`），零 ticket 时也写 |
| 恢复时容量**以当前实例为准**，盘上的 capacity 只用于诊断 | `CoreCraftingRequester.java:906-935`、`CraftPersistCodec.java:243-245` |
| 容量不足时**按顺序部分收下 + 如实报告 dropped** | `CraftIngestBuffer.java:257-270` |

**不变量**：`buffer.isEmpty()` ⟹ 可以提交（前提另两道闸门也开）。反向不成立。

**之前有测试吗？** 有：
- `CraftIngestBufferTest$Persistence`：NBT 往返、容量超限按序收下 + dropped 非零、坏条目不算 dropped。
- `CraftPersistCodecTest$BufferRoundTrip`：空缓冲区不写键、同物品累加成一笔账、`amount ≤ 0` 丢弃、编解码产物能被更小的缓冲区消费并报告容量损失。

**缺口**：`canAcceptSubmission(boolean)` 的三条闸门**只测了「恒为 false」**（`CraftTicketRegistryGateTest:85-101`），**没测「第三条严格更强」**。已补 I3。

**风险等级：低。**

### 2.5 联系度 / 吞噬节流 / FE 缓冲：三个「必须落盘否则被重进利用」的字段

| 字段 | 不落盘会怎样 | 位置 |
|---|---|---|
| `contactDecayStartTick` + `contactDecayFrom` | 玩家反复退出重进可把联系度永久钉高（绕过 1000 秒衰减） | `PowerCoreBlockEntity.java:1874-1877` |
| `lastConsumeTick` | 反复重进可把吞噬频率钉在最高 | `:1878-1881` |
| `feStored` | 断电/重载回档到上次落盘的缓冲量（玩家可见的丢电） | `:1392-1394`、`:1897-1898` |

三个都有 `sanitizeNonNegative` / `clamp01` 清洗（`:1931-1959`、`:2049-2054`）。`Math.max(0.0, NaN)` 返回 NaN 这个 IEEE 754 陷阱已被显式处理，且有测试（`CoreMathTest` §8）。

**风险等级：低。**

### 2.6 `TICKS_PER_SECOND`（本次新增）与三个周期任务

`tickServer` 里有三个「每 20 tick」的周期，此前是三个裸字面量：

| 用途 | 原写法 | 现写法 |
|---|---|---|
| 孤儿诊断 + 自动研究 + 队列调度 + 同步 | `% 20 == 0` | `% TICKS_PER_SECOND == 0`（`:1257`） |
| 落盘刷盘 | `% 20L == 0L` | `% TICKS_PER_SECOND == 0L`（`:1395`） |
| 诊断日志 | `% 20L == 0L` | `% TICKS_PER_SECOND == 0L`（`:1400`） |

`tickServer` 的注释写明「与孤儿诊断保持同一频率，让『每 tick 干什么』只有一种节奏」（`:734-737`），但三处裸字面量让这条约束只存在于注释里。提取后改节奏必须改常量，一次改全三处。

**注意**：它与 `ModifierCollector.BASE_INTERVAL_TICKS`（也是 20）**语义不同** —— 后者是「多久吃一次」，是手感基线。**不能合并。** 已在测试里钉住这个区别（`ProductionConfigSurfaceTest$ThroughputDefaults`）。

---

## 3. 新增测试覆盖的不变量

`PersistenceCrossFieldInvariantsTest`（23 个用例）钉住五组，**全部是既有测试的缺口**：

### I1 键名互不相交（4 用例）

| 断言 | 为什么此前没人发现 |
|---|---|
| 两个 codec 的顶层键不相交 | `UpgradeQueueCodecTest` 只碰队列键，`CraftPersistCodecTest` 只碰合成单/缓冲键，**没有任何测试同时看两边** |
| codec 键与 BE 的 10 个标量键不相交 | BE 的键在 MC 类里，纯 JUnit 触达不到 |
| 顶层键恰好 4 个、非空非空白 | 防止 `K_*` 被改成空串（空串会让 `tag.contains("")` 恒假或恒真） |
| 合成单 `amount` 与缓冲区 `amount` 同名是**有意复用** | 用注释 + 断言把「这不是撞车」写成事实 |

### I2 共用一张表（4 用例）

| 断言 | 覆盖的真实形状 |
|---|---|
| 队列 + 合成单 + 缓冲区同存一个 root，三者全部原样读回 | BE 的真实写法（一个 tag、两次 encode） |
| 空 root 上三者都返回空且零丢弃 | 旧存档是正常路径，不该刷告警 |
| 只有队列（从没合成过） | 最常见的形状 |
| 只有合成单、没有队列 | 2A 期间不会发生，但恢复必须安全 |

### I3 提交门禁的第三条闸门（4 用例）

| 断言 | 意义 |
|---|---|
| `canAcceptSubmission(false)` 恒 false | 缓冲区非空必须拒绝（此前只测了不带参数的重载） |
| 第三条严格更强：`canAcceptSubmission(false)` ⊑ `canAcceptSubmission()` | 把「不能把三条判断复制到调用点」写成可执行关系 |
| 两条判断只在缓冲区状态上分叉 | 缓冲区为空时两者必须相等，否则说明有隐藏的第四条判据 |
| `isSubmitGateOpen` 传 `true` 是安全的 | 它依赖「门禁恒关所以传什么都是 false」。门禁一开，这条会红并提示复核 `PowerCoreBlockEntity.java:317-327` |

### I4 陈旧 pendingRemoval（5 用例）

| 断言 | 意义 |
|---|---|
| 对不存在的 id 标记 → `add` 仍成功 | `UpgradeQueue.java:129-133` 的注释要求这一支放行 |
| 入队后立刻「取消中」：`removeByPlayer` 返回 false **且不记拒绝名单** | ⚠️ **本次审计发现的真实语义**：玩家说「我不要」，系统却不记拒绝，自动研究下一轮可能加回来 |
| `confirmRemoval` 是唯一自愈路径 | 它会同时清标记与删项 |
| 标记不落盘 → 重启后自然消失 | 设计上唯一的安全阀 |
| `clear()` 不会清掉「只对不存在 id 生效」的标记 | 逐项语义的边界，此前无记录 |

### I5 `nextSequence` 不归零（4 用例）

| 断言 | 意义 |
|---|---|
| `clear()` 之后新项序号仍 > 清空前最大值 | 类注释声明「不因 clear() 归零」（`UpgradeQueue.java:94-97`），**此前没有任何测试能发现它被改成 0** |
| `restore` → `clear` → `add` 仍越过历史最大值 | 两条路径的组合 |
| 删掉最大序号项后入队不复用序号 | 空洞不回收 |
| `move()` 交换后不改变 `nextSequence` | 交换只互换既有值 |

**加上 P1-B2 的 `ProductionConfigSurfaceTest`（22 用例）**，本轮共新增 45 个用例，`mc_gradle test` 从 897 → 942，全绿。

---

## 4. 不变量总表 + 建议补测清单

| # | 不变量 | 当前有测试守卫？ | 风险 | 建议 |
|---|---|---|---|---|
| 1 | 四个写者的键互不相交 | ✅ 本轮新增 | （原为中） | 已补 |
| 2 | 三者共写一张表仍各读各的 | ✅ 本轮新增 | （原为中） | 已补 |
| 3 | `levels` 权威、`legacyLevels` 保管 | ❌ **纯 JUnit 不可达** | 中 | 只能实机验证 |
| 4 | `upg2` 里套 `upg2` 时自动下沉一层 | ❌ 同上 | 中 | 只能实机验证 |
| 5 | 读档顺序：先合成单、后队列 | ❌ **无任何可观测性** | 中 | 注释 + 评审 |
| 6 | 写档/tick 顺序：先 flush、后诊断 | ❌ 同上 | 低 | 注释 + 评审 |
| 7 | 有队列项无 ticket 是合法态 | ✅ 已有（`QueueActiveCraftRemovalTest`） | 低 | — |
| 8 | 有 ticket 但 link 丢失会静默丢单 | ❌ **无测试、无兜底** | **中高** | 见 §4.1 |
| 9 | 缓冲区非空必拒提交（第三条闸门） | ✅ 本轮新增 | （原为低） | 已补 |
| 10 | 下降进度/吞噬节流/FE 必须落盘 | ❌ 纯 JUnit 不可达 | 低 | 只能实机验证 |
| 11 | NaN/Infinity 清洗 | ✅ 已有（`CoreMathTest` §8） | 低 | — |
| 12 | 陈旧 pendingRemoval 的语义 | ✅ 本轮新增 | （原为中） | 已补 |
| 13 | `nextSequence` 不归零 | ✅ 本轮新增 | （原为中） | 已补 |
| 14 | `ORPHANED` 跨重启保留 | ✅ 已有（`CraftOrphanPolicyTest`） | 低 | — |
| 15 | 恢复时 `ORPHANED` 之外的终局一律降级 UNKNOWN | ✅ 已有（`CraftPersistCodecTest`、`CraftTicketRegistryGateTest`） | 低 | — |

### 4.1 唯一建议动手的项（**需用户批准**）

**给「ticket 有、link 无」加一个可见的兜底**（不改存档格式，不改写入顺序）：

在 `CoreCraftingRequester.saveToTag` 的 `link == null` 分支里，除了现在的 `LOGGER.warn`，再把这批 craftId 记进一个 `transient` 的只读视图，由 `/voidcore queue inspect` 显示「本轮有 N 张单无法落盘」。

- **改动量**：约 15 行 + 一个诊断字段。
- **收益**：把「静默丢单」变成「运维一眼可见」。
- **风险**：低（纯诊断，不落盘、不改变任何状态机）。
- **为什么仍要批准**：它触及 `CoreCraftingRequester`（不属于本组明确授权的文件范围），且属于「功能增量」而不是「修 bug」。

**本组未做**：纪律要求「不改 `PowerCoreBlockEntity.java` 的存档写入逻辑」，而这条改动虽然不在那个文件里，但属于同一类「存档行为变更」。按保守原则留给用户裁决。

---

## 5. 尚存风险（无法用纯测试消除）

| 风险 | 为什么测不到 | 缓解 |
|---|---|---|
| `UpgradeLevels.save/load` 的 MC 适配层 | `CompoundTag` 是 MC 类型；`build.gradle:34-49` 记录了两次加 MC 测试依赖的失败 | 该层压到 30 行纯转发；纯数据层 `UpgradeLevelData` 已被穷举测试 |
| `CoreCraftingRequester.CompoundTagNode` 每个方法的类型判据 | 同上 | 与 `MapTagNode` 的契约逐条对齐（`MapTagNode` 的类注释说明了它为什么放在 main 而不是 test：它是契约示范） |
| `putUUID` 写 INT_ARRAY、NBT 布尔是 BYTE、`ListTag` 混装类型 | 同上 | `CompoundTagNode.getBoolean` 用 `contains(key, TAG_BYTE)`；`getUuid` 先判 `TAG_INT_ARRAY` 再取 |
| `saveAdditional` / `loadTag` 的语句顺序 | 无任何可观测借口 | 注释写得极详细（含反例后果），已在测试里显式记为「覆盖不到」 |
| `ticket 有、link 无` 的静默丢单 | 需要真实 AE2 link 对象 | 见 §4.1 |
| 实机存档往返（最根本的验证） | 需要开游戏 | **本轮所有「纯 JUnit 不可达」的项，最终都只能靠实机存档验证** |

---

## 6. 与用户描述的一致性核对

| 用户描述 | 代码事实 | 一致？ |
|---|---|---|
| 「`levels` 与 `legacyLevels`：旧键只是降级兜底，权威数据只有 upg2」 | `PowerCoreBlockEntity.java:415-431`、`SAVE_MIGRATION_CONTRACT.md:89-93` | ✅ **完全一致**，且注释里把「代价」也写清了（旧键停在迁移那一刻） |
| 「`upgradeQueue` 条目 vs `craftTickets` 活动单：是否存在『有队列项但无对应 ticket』的合法态」 | **是**，而且是**常态**（`register` 被门禁拦死，当前版本永不产生真实 ticket） | ✅ 一致，比描述更彻底 |
| 「`ingestBuffer` 与 ticket 的关系（孤儿单 ORPHANED 的处理）」 | 缓冲区**不记录归属**；ORPHANED 与缓冲区的交集是「ORPHANED 单会让活动槽继续被占 → 第三条闸门恒关 → 不提交新单」 | ✅ 一致 |
| 「`PowerCoreBlockEntity.java`（2417 行）」 | 实际 **2618 行**（本轮改动后；改动前 2596 行） | ⚠️ **行数不符**。以代码为准 |

**没有发现描述与代码矛盾的地方。** 唯一偏差是行数（用户说 2417，实际改动前 2596、改动后 2618）—— 这不影响任何结论，但按「以代码为准」的口径记录在此。

---

## 7. 交付清单

| 交付 | 文件 | 用例数 |
|---|---|---|
| 本文 | `docs/research/PERSISTENCE_INVARIANTS_AUDIT.md` | — |
| 跨字段不变量测试 | `src/test/java/dev/voidcore/upgrade/queue/craft/PersistenceCrossFieldInvariantsTest.java` | 23 |
| 配置表面测试（P1-B2） | `src/test/java/dev/voidcore/modifier/ProductionConfigSurfaceTest.java` | 22 |
| 常量提取（P1-B2） | `PowerCoreBlockEntity.TICKS_PER_SECOND`（新增）+ 3 处裸 `20` 替换 | — |
