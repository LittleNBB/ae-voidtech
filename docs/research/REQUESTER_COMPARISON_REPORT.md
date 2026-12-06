# ResearchMaterialOrderService × CoreCraftingRequester 逐方法源码对照
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-12-02
- 性质：**纯源码研究**。未改任何代码、未运行实验、未打开门禁。
- 研究顺序：AE2 官方源码 → 参考模组源码 → 调用链追踪。未使用反编译。

---

## 零、三个必须先说清的前提

### 0.1 版本基线

| 对象 | 版本 | 路径 |
|---|---|---|
| AE2 官方源码 | 分支 `1.21.1`，`neoforge/v19.2.20-2-g67d2a9b08` | `参考模组/Applied-Energistics-2/` |
| 参考模组 | OmniSequence-Transfinite，分支 `1.21.1-neoforge` | `参考模组/OmniSequence-Transfinite/` |
| 我方 | void-core，AE2 `19.2.20` | `void-core/` |

AE2 HEAD 与 tag 差 2 个提交，只改了 `ChargerBlockEntity` 与 `MatterCannonItem`，与本文涉及的类无关。

### 0.2 参考实现的定位（用户明确要求牢记）

> 参考模组的实现能证明某种做法在它自己的生命周期中成立，
> 不自动证明在我们的核心 BE 生命周期中成立。

**本文所有「参考实现这么做」的陈述，都不构成「我方也可以这么做」的结论。**

### 0.3 两条实现的生命周期差异（这是全篇的根）

| 维度 | OmniSequence | void-core |
|---|---|---|
| 宿主 | `MatterFabricationBlockEntity`（多方块控制器） | `PowerCoreBlockEntity`（单方块核心） |
| 排队模型 | **多单并行**：`requested` Map + `links` Set + `inFlight` Map | **串行**：一核最多一单 |
| 订单粒度 | 按 `Target(owner, key)` 聚合多种材料 | 按 `nodeId` 的单一升级需求 |
| 产物去向 | 优先进研究预备料，否则进网络 | 网络，失败进 `CraftIngestBuffer` 缓冲 |
| 持久化 | `requested` + `submitted` 两个 ListTag | `tickets` + `buffer` 两个结构 |

**并行 vs 串行是最大的结构性差异**，很多做法不能直接平移。

---

## 一、逐方法对照表

### 1.1 `ICraftingRequester` 四个接口方法

| 方法 | OmniSequence（`ResearchMaterialOrderService`） | void-core（`CoreCraftingRequester`） | 差异评价 |
|---|---|---|---|
| `getRequestedJobs()` | `:304-306` `ImmutableSet.copyOf(links)` | `:242-253` `ImmutableSet.copyOf(new ArrayList<>(links.values()))` | **等价**。都做了防外部持有的拷贝 |
| `insertCraftedItems()` | `:308-323` | `:266-345` | **我方更保守**，见 §4 |
| `jobStateChange()` | `:325-335` | `:378-432` | **语义相近，清理时机不同** |
| `getActionableNode()` | `:354-356` `machine.getMainNode().getNode()` | `:218-220` `nodeSupplier.get()` | 等价 |

### 1.2 `jobStateChange` 逐行对照

**OmniSequence `:325-335`**：

```java
@Override public void jobStateChange(ICraftingLink link) {
    if (link != null && (link.isDone() || link.isCanceled())) {
        links.remove(link);
        var request = inFlight.remove(link);
        machine.saveChanges();
        if (link.isCanceled() && request != null && request.amount() > 0) {
            requested.merge(request.target(), request.amount(), saturatedAdd);
            diagnostics.put(request.target(), new Diagnostic("canceled", request.amount(), List.of()));
        }
    }
}
```

**void-core `:378-432`**：

```java
public void jobStateChange(ICraftingLink link) {
    if (link == null) return;
    UUID craftId = link.getCraftingID();
    if (craftId == null) { warn; return; }
    // isCanceled 优先于 isDone（取消意味着退料，误判完成会算错账）
    CraftTicketState newState = link.isCanceled() ? CANCELED
            : link.isDone() ? DONE : UNKNOWN;
    boolean advanced = registry.onStateChanged(craftId, newState);
    ...
    if (newState.isTerminal() && registry.retire(craftId)) {
        links.remove(craftId);
    }
}
```

| 维度 | OmniSequence | void-core | 评价 |
|---|---|---|---|
| 非终局回调 | **直接忽略**（`if` 条件里要求 done 或 canceled） | 翻译成 `UNKNOWN`，保持占槽 | **我方更保守**，符合「不确定时不放行」 |
| 取消 vs 完成优先级 | 隐含（先判 canceled 才退料） | **显式**：canceled 优先 | 我方更明确 |
| 状态机 | 无（直接增删 Set） | **有**（`CraftTicketState` 六态 + `onStateChanged` 幂等） | 我方有完整状态机 |
| 兵力/串行保障 | 靠 `links` Set 自然去重 | 靠 `occupiesSlot()` + `hasActive` | 我方为串行策略服务 |
| 失败恢复 | 把数量退回 `requested` 重排队 | 转 ORPHANED 等人工裁决 | **策略完全不同** |

> **关键发现**：OmniSequence 的「取消后退回 `requested` 重排队」是一个**自动重试**机制。
> 我方没有这道机制，而是走「UNKNOWN → 诊断 → ORPHANED → 人工确认」。
> 这是**设计选择不同**，不是缺陷：我方串行策略下自动重试反而会造成重复提交。
> 但这也意味着：**我方目前没有「被取消后自动重排」的路径，需人工介入。**

### 1.3 持久化对照

| 维度 | OmniSequence `:363-402` | void-core `:631-737` |
|---|---|---|
| 键结构 | `requested` (ListTag) + `submitted` (ListTag) | `tickets` + `buffer`（结构化） |
| link 存储方式 | 每条 request 里嵌一个 `link` 子 compound<br>`link.writeToNBT(savedLink)` `:375` | 每条 ticket 里嵌一个 `link` 子 compound<br>`link.writeToNBT(linkTag)` `:651` |
| 恢复方式 | `new CraftingLink(raw.getCompound("link"), this)` `:392` | 走 `CraftPersistCodec` + `CompoundTagNode`，内部同样 `loadCraftingLink` |
| 终局过滤 | `if (!link.isDone() && !link.isCanceled())` 才收 `:393` | **一律恢复为 UNKNOWN**，等 AE2 结论 |
| 已取消处理 | `else if (link.isCanceled())` → 数量退回 `requested` `:394` | 恢复后仍是 UNKNOWN，交诊断处理 |
| 损坏字段 | `catch(RuntimeException ignored) { }` `:397` —— **静默吞掉** | 记 ERROR + 逐条原因（fail-closed） |
| 恢复后重挂 | **主动调 `addLink`** `:399-401` | **不调**，等 `create()` → `addNode` |

**两处值得注意的差异**：

1. **终局过滤**：OmniSequence 在 `load()` 时就把 `done`/`canceled` 的 link 丢掉。
   我方一律恢复成 UNKNOWN。**我方更保守**——因为盘上的终局是保存瞬间的快照，不可信
   （这一点在 `CraftTicketState` 的类注释里有完整论证）。
2. **损坏处理**：OmniSequence `catch(RuntimeException ignored) {}` 是**静默丢数据**。
   我方记 ERROR 并列出原因。**我方更严格**，不可退让。

### 1.4 主动 `addLink` 专项（对应任务第 5 项）

**OmniSequence `:399-401`**：

```java
var grid = machine.getMainNode().getGrid();
if (grid != null && grid.getCraftingService() instanceof appeng.me.service.CraftingService crafting)
    for (var link : links) if (link instanceof appeng.crafting.CraftingLink nativeLink)
        crafting.addLink(nativeLink);
```

#### 幂等性的准确边界（已核验）

`CraftingService.addLink`（`:291-302`）：

```java
public void addLink(CraftingLink link) {
    if (link.isStandalone()) return;                                    // ① 幽灵通道
    CraftingLinkNexus nexus = this.craftingLinks.get(link.getCraftingID());
    if (nexus == null)
        this.craftingLinks.put(link.getCraftingID(), nexus = new CraftingLinkNexus(...));
    link.setNexus(nexus);                                              // ② 复用同一 nexus
}
```

`CraftingLink.setNexus`（`:137-153`）：

```java
public void setNexus(CraftingLinkNexus n) {
    if (this.tie != null) this.tie.remove(this);   // ← 先脱旧
    if (this.isCanceled() && n != null) { n.cancel(); this.tie = null; return; }
    this.tie = n;
    if (n != null) n.add(this);                     // ← 再挂新
}
```

**幂等的边界必须这样表述**：

| 断言 | 成立？ | 依据 |
|---|---|---|
| 同一 craftId 重复 `addLink`，nexus 实例复用 | ✅ | `craftingLinks.get` 命中则不新建 |
| 同一 link 重复 `setNexus`，最终状态一致 | ✅ | 先 `remove` 再 `add` |
| `getRequestedJobs` 重挂 + 显式 `addLink` 叠加 | ✅ 安全 | 同上 |
| `standalone=true` 时 `addLink` 无效 | ✅ | `:292` 直接 return |
| **跨版本签名稳定** | ❌ **不保证** | `addLink` 在**内部类** `appeng.me.service.CraftingService`，不是 `ICraftingService` 接口 |
| **能弥补 CPU 侧缺失** | ❌ **不能**，见 §3 |

#### 版本耦合风险（量化）

`ResearchMaterialOrderService` 用了**两个内部类强制转型**：

```java
grid.getCraftingService() instanceof appeng.me.service.CraftingService   // 内部类
link instanceof appeng.crafting.CraftingLink                            // 内部类
```

这意味着 AE2 一旦把 `addLink` 移进接口、或把 `CraftingLink` 改成非 public，
参考模组会在**编译期**炸。它接受这个风险是因为它锁定了 AE2 版本区间。

**我方要不要接受，用户已裁决「尚未证明」，本文不提出应该接受的结论。**

### 1.5 自动研究 §9 的四个业务模式（对应任务第 6 项）

### 1.5.1 心跳 `tick()` 每 20 tick

`MatterResearchProgress.java:316-329`（文档 10 §9.3 转录）：

```java
if (gameTime % 20 == 0) refund(machine);                    // ① 先退料
if (!autoStart.isEmpty() && % 20 == 0 && ready(machine)) {
    for (var id : List.copyOf(autoStart)) { ... }           // ② 拷贝再遍历
}
```

**三个要点，只有第 2 条是通用的**：

| 要点 | 归属 | 能否移植 |
|---|---|---|
| `% 20 == 0` 而非每 tick | **可靠性模式** | ✅ 可直接借用 |
| `List.copyOf` 防并发修改 | **可靠性模式** | ✅ 可直接借用 |
| 先 `refund` 后 `replenish` | **业务语义** | ⚠️ 仅当有「退款队列」概念时适用 |

**我方现状**：`PowerCoreBlockEntity:606` 也是 `gameTime % 20 == 0` 调 `tickOrphanDiagnosis()`。
频率一致，但用途完全不同（诊断 vs 排队），不能混为一谈。

### 1.5.2 `!hasRefunds()` 门

`MatterResearchProgress.java:60`：

```java
private boolean hasRefunds() { return !refunds.isEmpty() || !unavailableRefunds.isEmpty(); }
```

出现在 `:70`（下单）、`:100`（补料）、`:164`（开工）、`:190`（恢复）四处。

**它解决的问题**：上一单退款还没结算就开下一单 → 账目混乱。

**这是纯业务逻辑**（多单并行 + 独立退款队列）。我方是串行 + 单活动槽，
「上一单没结束就不开下一单」由 `occupiesSlot()` 天然保证，**不需要这道门**。

⚠️ **但有一个可借鉴的思想**：在「有未结算的中间态」时拒绝新动作。
我方的对应物是 `CraftIngestBuffer` 非空时是否应限制提交 —— 目前 `canReserveFor()` 管容量，
不管「缓冲区还有未转存的物品」。**这是一个我方可能缺失的检查，但不是本轮任务。**

### 1.5.3 库存指纹缓存

`MatterResearchProgress.java:90-97`：

```java
if (preparationStock == null || tick != preparationStockTick
        || grid != preparationStockGrid || index != preparationStockIndex) {
    preparationStock = liveInventory(machine);
    ...
}
```

**缓存键是四元组：`tick + grid + index + 非空`。**

**这是可靠性模式**，解决「每 tick 都可能查网络，但不能真每 tick 查」。
`index` 变化（`/reload`）也要失效，这一点容易漏。

**我方适用性**：我方目前每 tick 调 `flushIngestBuffer()`（`:588`），它内部会碰网络。
但缓冲区非空的情况很少，且 `flush` 本身是幂等且短路的。
**当前没有性能问题，不急于引入。** 若未来出现每 tick 查存储的路径，应照此实现。

### 1.5.4 `ready()` 三条件

`MatterResearchProgress.java:203-206`：

```java
private boolean ready(...) {
    return machine.getLevel() != null && !machine.getLevel().isClientSide()
        && machine.isStructureFormed()        // 多方块必须成型
        && !machine.isBuilding() && !machine.isDismantling()
        && machine.getMainNode().isActive();  // AE 网络必须活跃
}
```

**五项，不是三项**（文档 10 概括为三条件）。

**这是业务前置条件**：结构成型、非建造中、网络活跃。
我方对应物是 `tickOrphanDiagnosis` 里的 `gridOk && serviceOk && recoveryOk` 三前提。
**两者用途不同**（它是「能否下单」，我方是「能否诊断」），不能直接互换。

⚠️ **但有一个值得警惕的差异**：它的 `ready()` 要求 `isStructureFormed()`。
我方的 `PowerCoreBlockEntity` 是单方块，没有多方块结构概念。
**若未来核心变成多方块，恢复诊断也需要加类似的前置判断。**

---

## 二、`CraftingLink` 生命周期图

```
                    ┌──────────────────────────────┐
                    │  真实提交（我方当前不可达）      │
                    │  CraftingCpuLogic.trySubmitJob│
                    │  :109  craftId = UUID.random  │
                    │  :110  linkCpu = new CraftingLink(..., cluster)   [cpu != null]
                    │  :121  linkReq = new CraftingLink(..., requester) [req != null, cpu = null]
                    │  :124  craftingService.addLink(linkCpu)  ← 先 CPU
                    │  :125  craftingService.addLink(linkReq)  ← 后 requester
                    └───────────────┬──────────────┘
                                    │  两侧同 craftId
                                    ▼
                    ┌──────────────────────────────┐
                    │  CraftingLinkNexus (craftId)  │
                    │  req = linkReq                │
                    │  cpu = linkCpu                │
                    └───────────────┬──────────────┘
                                    │
        ┌───────────────────────────┼───────────────────────────┐
        │                           │                           │
        ▼                           ▼                           ▼
  ┌───────────┐             ┌──────────────┐            ┌──────────────┐
  │ 保存       │             │ 恢复（我方）    │            │ 结束          │
  │ writeToNBT │             │ loadCraftingLink│           │ markDone/cancel│
  │ 5 键       │             │ 只重建 req 侧   │           │ → jobStateChange│
  └───────────┘             │ cpu 仍为 null   │           └──────────────┘
                            └───────┬──────┘
                                    │
                    ┌───────────────┴──────────────┐
                    │                              │
                    ▼                              ▼
        ┌───────────────────────┐      ┌──────────────────────────┐
        │ CPU 侧也恢复了吗？        │      │ getRequestedJobs 重挂      │
        │ ExecutingCraftingJob  │      │ CraftingService.addNode   │
        │ :95 new CraftingLink  │      │ :258 → addLink → setNexus │
        │ :98 addLink(link)     │      └──────────────────────────┘
        └───────┬───────────────┘
                │
      ┌─────────┴─────────┐
      ▼                   ▼
  ┌────────┐        ┌─────────┐
  │ cpu 有  │        │ cpu 无   │
  │ 正常    │        │ 61 tick  │
  │ 完成    │        │ 后 cancel│
  └────────┘        └─────────┘
```

### 2.1 五个阶段的关键事实

| 阶段 | 谁创建 | 关键点 |
|---|---|---|
| **创建** | `CraftingCpuLogic.trySubmitJob:110/121` | 同一 `craftId`，CPU 侧 `cpu != null`，requester 侧 `cpu == null` |
| **保存** | `CraftingLink.writeToNBT:124-130` | 5 个键，**不含 requester/cpu 身份** |
| **恢复（requester）** | `new CraftingLink(data, req)` | 只填 `req`，`cpu` 永远 null |
| **恢复（CPU）** | `ExecutingCraftingJob:95-99` | 从 job NBT 恢复，**且立即 `addLink`** |
| **重挂** | `CraftingService.addNode:258` | 遍历 `getRequestedJobs()` → `addLink` |

---

## 三、CPU 关联专项分析（对应任务第 3 项）

这是全篇最重要的部分。

### 3.1 `isDead` 的判据（已核验）

`CraftingLinkNexus.java:44-68`：

```java
public boolean isDead(IGrid g, CraftingService craftingService) {
    if (this.canceled || this.done) return true;
    if (this.getRequest() == null || this.cpu == null) {
        this.tickOfDeath++;                    // ← 慢速累积
    } else {
        boolean hasCpu = craftingService.hasCpu(this.cpu.getCpu());
        boolean hasMachine = this.getRequest().getRequester().getActionableNode().getGrid() == g;
        if (hasCpu && hasMachine) this.tickOfDeath = 0;
        else this.tickOfDeath += 60;           // ← 快速累积
    }
    if (this.tickOfDeath > 60) { this.cancel(); return true; }
    return false;
}
```

**注意两个累积速度不同**：

| 情况 | 每 tick 增量 | 触发所需 tick 数 |
|---|---|---|
| `cpu == null`（孤立 requester link） | +1 | **61** |
| `cpu != null` 但 CPU 不在网格 或 机器不在网格 | +60 | **2** |

**后一种情况更快**，这我之前没注意到。若 CPU 侧在但网格不匹配，**2 tick 就判死**。

### 3.2 两侧 nexus 关联建立时机

`CraftingLinkNexus.add`（`:93-99`）：

```java
void add(CraftingLink craftingLink) {
    if (craftingLink.getCpu() != null)      this.cpu = craftingLink;   // CPU 侧
    else if (craftingLink.getRequester() != null) this.setRequest(craftingLink);  // requester 侧
}
```

`getCpu()` / `getRequester()` 都是**包内可见**（`CraftingLink.java:178,182`），
值来自构造参数，**不可能被 NBT 伪造**。

### 3.3 恢复场景下的时序判定

| 场景 | `cpu` 侧 | `req` 侧 | `isDead` 结果 | 我方能否修复 |
|---|---|---|---|---|
| 真实提交（未中断） | ✅ `trySubmitJob:124` | ✅ `:125` | 正常 | — |
| 中断后恢复，**CPU 侧同批恢复** | ✅ `ExecutingCraftingJob:98` | ✅ `addNode:258` | 正常 | 不需要修 |
| 中断后恢复，**CPU 侧缺失** | ❌ null | ✅ | **61 tick 后 cancel** | **无法修复** |
| 我方手工注入孤立 link | ❌ null | ✅ | **61 tick 后 cancel** | **无法修复** |

### 3.4 结论（对 61 tick 问题的定论）

**主动 `addLink` 只能补 `req` 侧。`cpu` 侧只能由 `ExecutingCraftingJob` 填。**
后者需要一个真实的、同 `craftId` 的 CPU job 从 NBT 恢复。

因此：

1. **主动 `addLink` 不能消除 61 tick 自灭** —— 这条结论**保持不变**，未被打翻。
2. 它能加速「`req` 侧就位」，但**不改变 `isDead` 的判定式**。
3. 在「CPU 侧缺失」的场景下，加不加主动 `addLink`，结果都是 61 tick 后 cancel。

> **对用户提问的直接回答**：参考实现**有** CPU 侧关联（因为它走的是真实
> `submitJob` 路径，CPU 侧由 `trySubmitJob:124` 建立），所以它的场景**不需要**
> 解决 61 tick 问题。它主动 `addLink` 的作用是「world reload 后立刻重连」，
> 而不是「弥补 CPU 侧缺失」。
>
> **因此它不能作为「解决 61 tick 自灭」的证据。**

### 3.5 一个附带发现：`nodeSupplier.get()` 返回 null 的风险

`CraftingLinkNexus.isDead:53`：

```java
boolean hasMachine = this.getRequest().getRequester().getActionableNode().getGrid() == g;
```

**若 `getActionableNode()` 返回 null，这里会 NPE。**
我方 `:218-220` 是 `return nodeSupplier.get();` —— 可能为 null。
我方注释里已经写了这条（"不能返回 null 除非核心真的离线"），但没有强制保护。

**这是一个潜在的真实缺陷**，但发生在 CPU 侧存在的前提下。
优先级低于 61 tick，不代表可以忽略。

---

## 四、产物交付专项分析（对应任务第 4 项）

### 4.1 OmniSequence `insertCraftedItems:308-323`

```java
@Override public long insertCraftedItems(ICraftingLink link, AEKey key, long amount, Actionable mode) {
    var grid = machine.getMainNode().getGrid();
    if (grid == null || amount <= 0) return 0;
    var request = inFlight.get(link);
    long inserted = request != null && request.owner() != null && key instanceof AEItemKey item
            && machine.getResearch().isPreparing(request.owner())
            ? machine.getResearch().acceptOrderedMaterial(machine, request.owner(), item, amount, mode)
            : grid.getStorageService().getInventory().insert(key, amount, mode, source);
    if (mode == Actionable.MODULATE && inserted > 0 && link != null) {
        inFlight.computeIfPresent(link, (ignored, current) -> key.equals(current.key())
                ? new Request(current.owner(), current.key(), Math.max(0, current.amount() - inserted))
                : current);
        machine.saveChanges();
    }
    return inserted;
}
```

**它做对了**：`mode == MODULATE` 才扣 `inFlight.amount`。

**它没做**：**不处理部分插入的剩余量**。返回 `inserted` 后交给 AE2，
而 AE2 的 `CraftingCpuLogic#pushItems` **忽略返回值并 `finishJob(true)`**。

**这意味着 OmniSequence 同样存在产物丢失风险**，只是它的产物优先进研究预备料
（`acceptOrderedMaterial`），那条路径可能总是成功，所以没暴露问题。

### 4.2 void-core `insertCraftedItems:266-345`

我方多了一层 `CraftIngestBuffer`：网络收不下的部分进缓冲区，下个 tick 重试转存。

| 能力 | OmniSequence | void-core |
|---|---|---|
| 部分插入 | 返回实际插入量 | 返回实际插入量 |
| **未插入部分的处置** | **丢弃** | **进缓冲区** |
| 跨重启保留 | ❌ | ✅（`saveToTag` 也存 buffer） |
| SIMULATE 处理 | 未特判 | 特判（返回 amount，不改状态） |
| 重复交付防护 | 无显式防护 | 缓冲区 `accept` 容量上限 8192 |

**我方在产物安全上更强。** 但有一个未验证点：见 §6「需实机验证」。

### 4.3 重复交付与卸载期间回调

| 场景 | OmniSequence | void-core |
|---|---|---|
| 同一 link 重复交付 | `inFlight` 按 link 去重，amount 递减 | 缓冲区 `accept` 累加，靠容量上限 |
| 卸载期间回调 | `tick()` 首行 `if grid == null return` 跳过 | `flushIngestBuffer` 在 `grid == null` 时短路 |
| link 已不在 `inFlight` | `request == null` → 直接进网络 | 不依赖 link（按 itemId 存） |

**我方不依赖 link 存在性**，这比参考实现更鲁棒——因为 link 可能被提前摘掉。
但代价是：**无法区分「这堆产物属于哪一单」**。在串行策略下可接受（同时只有一单）。

---

## 五、`addLink` 专项结论（对应任务第 5 项）

| 问题 | 结论 |
|---|---|
| 幂等性 | ✅ 成立，但仅限 `nexus` 关联层面 |
| 线程要求 | 未核验。`CraftingService` 全部在服务端主线程，推定必须主线程调用 |
| 调用时机 | 无强制要求，但 `grid` 必须可用（`instanceof` 失败就静默跳过） |
| 版本耦合 | ⚠️ **高**。内部类 + 强制转型，AE2 升级可能断裂 |
| **能否补足我方缺口** | ❌ **不能**。补不了 CPU 侧 |
| 是否值得引入 | **本文不下结论**。用户已裁决「尚未证明」 |

### 5.1 一个必须点明的坑

OmniSequence 的 `load():399-401` 有 `if (grid != null)` 判断。
**如果 `load()` 时 grid 为 null，它就不会重挂**，然后依赖 `addNode` 兜底。

这与我们发现的时序问题**完全同构**：`loadTag` 比 `onReady` 早。
**OmniSequence 也没有解决这个时序，它只是多了一条兜底路径。**

---

## 六、最终建议分类（对应任务第 7 项）

### 6.1 可以直接借鉴的设计

| # | 设计 | 出处 | 理由 |
|---|---|---|---|
| 1 | `ImmutableSet.copyOf` 防外部持有内部集合 | `:304-306` | 我方已有等价实现 |
| 2 | `% 20 == 0` 心跳频率 | `MatterResearchProgress:316` | 我方已一致 |
| 3 | `List.copyOf` 遍历前拷贝 | 同上 `:329` | 通用可靠性模式 |
| 4 | 库存指纹缓存含 `tick+grid+index` | `:90-97` | 含 `index` 失效这点容易漏，值得记录 |

### 6.2 需要改造后才能借鉴

| # | 设计 | 改造点 |
|---|---|---|
| 1 | 主动 `addLink` 重挂 | 只能补 `req` 侧，需明确标注「不解决 CPU 侧」；版本耦合需封装隔离 |
| 2 | `!hasRefunds()` 门 | 我方无退款队列，对应物应是「缓冲区非空时限制提交」—— **但需先论证是否真的需要** |
| 3 | `ready()` 前置条件 | 我方是单方块，无 `isStructureFormed()`；若未来多方块化需要补 |

### 6.3 不适合我方的设计

| # | 设计 | 为什么不适合 |
|---|---|---|
| 1 | 取消后退回 `requested` 自动重排队 | 我方串行策略下会导致重复提交。我方走 ORPHANED + 人工 |
| 2 | `links` Set 作为活动单记录 | 我方需要状态机（UNKNOWN/ORPHANED），`Set` 表达不了 |
| 3 | `catch(RuntimeException ignored) {}` 静默丢数据 | 违反 fail-closed。**明确拒绝** |
| 4 | `load()` 时按 `isDone/isCanceled` 过滤 | 盘上终局不可信，我方一律恢复 UNKNOWN |
| 5 | 多单并行模型 | 与 AD-15 §5.4「一核最多一单」冲突 |

### 6.4 仍需实机验证的假设

| # | 假设 | 为什么测试证明不了 |
|---|---|---|
| 1 | 真实恢复后 `cpu` 侧能否及时就位 | 取决于 CPU job 是否也恢复，与存档时机有关 |
| 2 | `insertCraftedItems` 的 SIMULATE 穿透频率 | 取决于 AE2 内部调用序 |
| 3 | `getActionableNode()` 返回 null 是否真会 NPE | 需真实网格断连场景 |
| 4 | `jobStateChange` 的 retire+remove 时序 | 见 V4，已知未验证 |
| 5 | `CompoundTag` 的 `getList` 类型不匹配行为 | 探测已确认「可自动化」，但尚未做 |

---

## 七、对既有结论的修正声明

| # | 原结论 | 修正后 | 依据 |
|---|---|---|---|
| 1 | 「`addLink` 不在接口上，所以我们不需要也不应该自己调」 | 前半句仍对。**「不应该调」过于绝对** —— 参考实现在调，且是唯一能主动选时机的手段 | `ResearchMaterialOrderService:399-401` |
| 2 | 「`getRequestedJobs` 是唯一重挂路径」 | **不是唯一**。`addLink` 是第二条，两者幂等共存 | `CraftingService:291-302` + `CraftingLink.setNexus:137-153` |
| 3 | 「`isDead` 的 `tickOfDeath` 每 tick +1」 | **不完整**。`cpu != null` 但不匹配时是 **+60**，2 tick 就死 | `CraftingLinkNexus:58` |

**未修正（经复核仍成立）**：61 tick 自灭、`standalone` 幽灵通道、
`getRequestedJobs` 是 `addNode` 唯一调用点、`onReady` 晚于 `loadTag`。

---

## 八、本文未做的事

- 未改任何生产代码 / 测试代码 / Gradle 配置 / 文档
- 未打开 `SUBMIT_GATE_OPEN`
- 未调用任何 AE2 内部 API 做试验
- 未运行实验（探测已在上一轮完成并回退）
- 未提出「应该引入 `addLink`」的结论

**本文只提供事实与对照，不替用户做架构裁决。**
