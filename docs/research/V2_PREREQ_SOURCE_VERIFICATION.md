# V2 前置源码核验：`getActionableNode()` 契约三项
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-12-02
- 性质：**纯源码研究**。未改代码、未实机、未调用 AE2 API。
- 范围：`PHASE_2B_VM_VERIFICATION.md` §5.4 的三项待核验
- 版本：AE2 `neoforge/v19.2.20`（本地 `参考模组/Applied-Energistics-2`）

---

## 零、三项核验的结论先行

| # | 问题 | 结论 |
|---|---|---|
| 1 | `CraftingService.removeNode` 是否在某核心离线时被调用？ | ⚠️ **是，但有一条硬前提**：只有 `link.isRequester(ours)` 为真才 `removeNode()` |
| 2 | `isDead:53` 的 NPE 是否真的可达？ | ✅ **可达，但窗口极窄**。且**不是唯一风险**——见 §三的三种错法 |
| 3 | 我方 `links` 何时首次非空？ | **`restoreFromTag` 时**，此刻 `isReady()` **必然为 false** |

**最重要的发现**：核验 1 的「路径 c」（依赖 `removeNode` 重置计数）**比我方案里写的更可靠**，
因为它同时还会把 nexus 的 `req` 置空、使 `isDead` 走**更早返回**的分支。

---

## 一、核验 1：`removeNode` 的调用点与时机

### 1.1 调用链（已逐步核验）

`GridNode.destroy()` —— **全库唯一的服务级移除入口**：

```
GridNode.destroy()                       GridNode.java:342
  ├─ :345  this.ready = false;           ← 最先执行
  ├─ :350  第一遍：拆除连接
  ├─ :369  第二遍：重新校验相邻网格
  ├─ :387  connections.clear()
  └─ :390  if (this.myGrid != null)
       └─ :391  this.myGrid.remove(this)
            └─ Grid.remove:111-113
                 └─ for (c : services.services().values())
                      c.removeNode(gridNode)
                       └─ CraftingService.removeNode:218
```

另一处 `myGrid.remove(this)` 在 `GridNode.setGrid:329`（换网格时先脱旧网格）。

**`removeNode` 的全部调用点**（grep 确认，仅 3 处）：

| 文件:行 | 内容 | 性质 |
|---|---|---|
| `Grid.java:113` | `c.removeNode(gridNode)` | **服务级，本文关注** |
| `CraftingService.java:229` | `link.removeNode()` | nexus 级（不同方法） |
| `EnergyService.java:473` | `localStorage.removeNode()` | 无关 |

### 1.2 `CraftingService.removeNode` 的关键守卫（这是重点）

`CraftingService.java:218-239`：

```java
@Override
public void removeNode(IGridNode gridNode) {
    var craftingWatcher = this.craftingWatchers.remove(gridNode);
    if (craftingWatcher != null) craftingWatcher.destroy();

    var requester = gridNode.getService(ICraftingRequester.class);   // :225
    if (requester != null) {
        for (CraftingLinkNexus link : this.craftingLinks.values()) {
            if (link.isRequester(requester)) {                       // :228 ← 守卫
                link.removeNode();                                   // :229
            }
        }
    }
    ...
}
```

`isRequester`（`CraftingLinkNexus.java:124-126`）：

```java
public boolean isRequester(ICraftingRequester requester) {
    return req != null && req.getRequester() == requester;
}
```

**判定依据是 `req.getRequester() == requester` 的对象同一性。**

### 1.3 对「路径 c」的重新评估

`CraftingLinkNexus.removeNode()`（`:128-135`）：

```java
public void removeNode() {
    if (this.getRequest() != null) {
        this.getRequest().setNexus(null);    // ← 让 link 脱离 nexus
    }
    this.setRequest(null);                   // ← nexus.req = null
    this.tickOfDeath = 0;                    // ← 重置计数
}
```

**三个效果，比方案里写的更完整**：

| 效果 | 对 `isDead` 的影响 |
|---|---|
| `req.setNexus(null)` | link 的 `tie` 变 null，`isDone()` / `isCanceled()` 回落到本地快照 |
| `nexus.req = null` | **下次 `isDead` 走 `getRequest() == null` 分支** |
| `tickOfDeath = 0` | 计数归零 |

**关键**：方案 §5.3 路径 c 我写的是「依赖 `removeNode` 重置计数争取时间」，**这个表述太弱**。
实际情况是：`removeNode` 之后 `nexus.req == null`，而

```java
if (this.getRequest() == null || this.cpu == null) {
    this.tickOfDeath++;      // 仍是 +1，不是归零后永久安全
```

**所以它只是「重置 + 继续慢速累积」，不是「永久安全」。** 我方案里的措辞需要修正为：
**`removeNode` 提供一次计数归零，但 nexus 仍会在 61 次检查后再次死亡**——
除非那次 `removeIf` 已经把 nexus 从 `craftingLinks` 里删掉（`:148` 的 `removeIf` 会删）。

### 1.4 一个必须点明的时序缺口

`GridNode.destroy:345` 在 `:391 myGrid.remove(this)` **之前**就把 `ready = false`。

而 `getActionableNode()` → `getMainNode().getNode()` → `ManagedGridNode.getNode()`。

`ManagedGridNode.destroy()`（`:141-146`）才把 `this.node = null`：

```java
public void destroy() {
    if (this.node != null) {
        this.node.destroy();     // ← 内部会走 GridNode.destroy
        this.node = null;        // ← 之后 getNode() 返回 null
    }
}
```

**所以顺序是**：

```
ManagedGridNode.destroy()
  ├─ node.destroy()   → GridNode.destroy → :391 myGrid.remove → removeNode → tickOfDeath=0
  └─ this.node = null → 此后 getNode() 返回 null
```

**`removeNode` 发生在 `getNode()` 变 null 之前**。这意味着：
在 `removeNode` 执行期间，若 `isDead` 被调用，`getActionableNode()` **仍返回非 null 的旧节点**。

但 `isDead` 与 `destroy` 都在服务端主线程，**同一 tick 内不可能交错**（不是并发）。
所以这个缺口**实践上不成立**，仅作记录。

---

## 二、核验 2：`isDead:53` 的 NPE 可达性

### 2.1 NPE 的准确条件

`CraftingLinkNexus.java:49-59`：

```java
if (this.getRequest() == null || this.cpu == null) {
    this.tickOfDeath++;                                    // ← 分支 A，不会 NPE
} else {
    final boolean hasCpu = craftingService.hasCpu(this.cpu.getCpu());
    final boolean hasMachine = this.getRequest().getRequester()   // ← 可能 NPE
            .getActionableNode().getGrid() == g;
    ...
}
```

**NPE 只在分支 B 且 `cpu != null` 时可达。**

### 2.2 `addNode` 时 `isReady()` 是否必为 true

`Grid.add:132-139`：

```java
void add(GridNode gridNode, @Nullable CompoundTag savedData) {
    this.machines.put(gridNode.getOwner().getClass(), gridNode);
    for (var service : services.services().values()) {
        service.addNode(gridNode, savedData);      // ← 这里调 CraftingService.addNode
    }
}
```

调用方是 `GridNode.setGrid:334`：

```java
this.myGrid = grid;
this.myGrid.add(this, savedData);      // ← setGrid 之后
```

而 `setGrid` 由 `Grid.create:90`（`center.setGrid(grid)`）与
`GridConnection` 合并网格时调用。

`ManagedGridNode.createNode:161-172` 的顺序：

```java
var node = initData.createNode();
if (initData.data != null) node.loadFromNBT(tagName, initData.data);
this.node = node;          // :170 ← 先赋值
this.node.markReady();     // :171 ← 再 markReady → updateState → getInternalGrid → Grid.create
```

**`this.node = node` 在 `markReady()` 之前**，所以 `addNode` 执行期间 `getNode()` **必然非 null**。

**结论 2.2**：`addNode` 时 `isReady()` 为 true，`isDead:53` 在那个时刻**不会 NPE**。

### 2.3 那 NPE 什么时候可达

需要同时满足：

| 条件 | 说明 |
|---|---|
| `nexus.cpu != null` | CPU 侧已就位（否则走分支 A） |
| `nexus.req != null` | requester 侧也在 |
| `req.getActionableNode()` 返回 null | 即 `getMainNode().getNode() == null` |
| 该 nexus 仍在 `craftingLinks` 里被遍历 | 未被 `removeNode` 清掉 |

**`getNode() == null` 的时机**（`ManagedGridNode`）：

| 场景 | `node` 状态 |
|---|---|
| `create()` 之前 | null |
| `create()` 之后、`destroy()` 之前 | 非 null |
| `destroy()` 之后 | null（且 `initData` 也已 null，**不可复用**） |

**所以可达窗口是**：requester 侧 link 已进 nexus（说明 create 跑过），
但 BE 随后被 `destroy()`，且 nexus 未被 `removeNode` 清理。

**`removeNode` 的守卫是 `isRequester(requester)`，用的是 `requester` 对象同一性。**
我方 `requester` 是 BE 构造器里创建的单例，**`getService` 返回的就是它**，所以守卫命中。

**结论 2.3**：NPE **理论可达但极难触发**，因为 `destroy` → `remove` → `removeNode`
是同一条同步链，而 `isDead` 只在 `ServerTickEvent.Post` 跑。

### 2.4 但这不是全部风险

**方案 §5.2 列的三种错法，只有第一种是 NPE。** 重新核验后：

| 返回情形 | 实际后果 | 是否可达 |
|---|---|---|
| `null` → NPE | 抛异常，`TickHandler:301` 捕获后 **生成 crash report** | 极难 |
| 伪造有效节点 | `tickOfDeath = 0`，**该取消的单永不取消** | 需我方主动伪造，**当前没有** |
| 真实节点但 `getGrid() != g` | `hasMachine = false` → `+60` → 1–2 次检查 cancel | **正常路径** |

**我方当前实现返回的是「真实节点或 null」，没有伪造路径。** 所以第二种错法不存在。

**真正的风险集中在第三种**：核心在网格 A，而 nexus 属于网格 B。
此时 `getActionableNode().getGrid()` 返回 A，`g` 是 B，`==` 为 false → `+60`。

### 2.5 一个比 NPE 更严重的连带风险

`TickHandler.java:301-304`：

```java
try {
    g.onServerEndTick();
} catch (Throwable t) {
    CrashReport crashReport = CrashReport.forThrowable(t, "Ticking grid on end of server tick");
    ...
    throw new ReportedException(crashReport);
}
```

**`isDead` 里任何未被捕获的异常都会让整个服务器 tick 崩溃（crash report）。**

这比「一张单被取消」严重得多。所以 §5 的契约不只是「不要 NPE」，
而是「**绝不能在 `isDead` 的调用路径上抛任何异常**」。

---

## 三、核验 3：我方 `links` 首次非空的时机

### 3.1 `links` 的三个写入点

`CoreCraftingRequester.java`：

| 行 | 位置 | 时机 |
|---|---|---|
| `:886` | `restoreOne`，`registry.restore(ticket)` 成功后 | **`restoreFromTag` 内** |
| `:893` | `restoreOne`，同 craftId 已存在时顶替 | 同上 |
| `:1104` | `forgetLink`（移除） | 人工放弃孤儿 |

**没有其他写入点**——即 `register()` 路径**从不写 `links`**（因为门禁关闭，无真实提交）。

### 3.2 首次非空的时刻

`restoreFromTag` 由 `PowerCoreBlockEntity.loadTag:1311` 调用，
而 `loadTag` 由 `AEBaseBlockEntity.loadAdditional:166` **同步**调用。

**所以 `links` 首次非空发生在「区块加载、BE 读档时」，此时**：

| 状态 | 值 |
|---|---|
| `getMainNode().getNode()` | **null**（`create()` 还没跑） |
| `isReady()` | **false** |
| `links` | **非空** |

**这就是方案 §5.3 说的「关键矛盾」的准确描述。**

### 3.3 但这个矛盾为什么实际不成立

`getRequestedJobs()` 被谁调用？全库唯一调用点是 `CraftingService.addNode:258`。
而 `addNode` 由 `Grid.add:137` 调用，只发生在：

- `GridNode.setGrid:334`（`create()` 过程中，`node` 已赋值）
- `GridConnection` 合并网格时（此时 `ready` 已 true）

**两次都在 `isReady() == true` 之后。**

所以：**`links` 非空的窗口（读档 → create）内，AE2 根本不会调 `getRequestedJobs`，
也就不会把我们的 link 放进 nexus，`isDead` 自然碰不到我们。**

**结论 3.3**：`getActionableNode()` 的 null 暴露窗口**确实存在**，
但 **AE2 在该窗口内不会访问它**——因为访问入口 `addLink` 只经由 `addNode` 触发。

### 3.4 需要修正方案的一处表述

方案 §5.3 我把这个矛盾描述为「若此刻 AE2 恰好检查，就是 null」。
**核验后：AE2 在该窗口内不会检查**，因为它没有机会拿到我们的 link。

真正的残留风险是另一条（见 §4）。

---

## 四、核验后我发现的方案缺陷（需修订）

### 4.1 方案 §5.3 路径 c 的表述错误

我写的是：

> c：依赖 `removeNode` 重置计数（`:134`）争取时间 —— 已核验存在，但不够

**「不够」这个词被核验证实，但理由和我写的不同**。

准确表述应为：

`removeNode()` 做三件事（`:128-135`）：`req.setNexus(null)`、`req = null`、`tickOfDeath = 0`。
之后 `isDead` 走 `getRequest() == null` 分支，**仍是 `+1` 累积**，不是永久安全。

**所以 `removeNode` 提供的不是「争取时间」，而是「一次归零 + 继续慢速累积」。**
真正让它安全的，是 `CraftingService:148` 的 `removeIf` 会**把 nexus 从 map 里删掉**
（因为 `isDead` 返回 true）。

### 4.2 更重要：我漏掉了一个真正的风险

核验 2.4 发现，真正的风险不是 NPE，而是：

**核心在网格 A，nexus 在网格 B → `hasMachine = false` → `+60` → 1–2 次检查就 cancel。**

这个场景在「核心被拆走 / 换网络」时会发生。而它**比 NPE 更可能**，
因为 NPE 需要 `getNode()` 为 null（要求 `destroy` 后 nexus 未清理），
而网格不匹配只需要**核心换了个网络**。

**方案 §5 没有覆盖这条，需要补。**

### 4.3 `isDead` 抛异常会 crash 服务器

见 §2.5。方案的契约部分只写了「不能返回 null」，**不够**。
应升级为「`getActionableNode()` 及其整条调用路径不得抛异常」。

---

## 五、修订后的契约草案

| 条件 | 契约 | 依据 |
|---|---|---|
| `isReady() == true` 且在同一网格 | 返回真实节点，语义正确 | 正常路径 |
| `isReady() == true` 但网格已变 | 返回真实节点（**不能伪造**） | 让它走 `+60` 正确判死 |
| `isReady() == false` | 返回 null 是**安全**的：AE2 不会在此窗口访问 | §3.3 |
| **任何情况** | **不得抛异常** | `TickHandler:301` 会 crash 服务器 |

**当前实现是否满足**：`return nodeSupplier.get();`（`:219`）——
不构造、不抛异常、如实返回。**满足。**

**残留风险（不在本契约内）**：§4.2 的网格不匹配路径。
那是**正确行为**（核心真的不在那个网络了，单就该被取消），不是缺陷。

---

## 六、三项核验的最终答案

| # | 问题 | 答案 |
|---|---|---|
| 1 | `CraftingService.removeNode` 是否在某核心离线时被调用？ | **是**。`GridNode.destroy:391 → Grid.remove:113 → CraftingService.removeNode:218`，但只在 `isRequester(ours)` 时生效。它做三件事：脱 nexus、清 req、归零计数。**之后仍会 +1 累积**，真正终结靠 `removeIf` 删除 nexus |
| 2 | `isDead:53` NPE 是否可达？ | **理论可达但极难**（需 `destroy` 后 nexus 未被清理）。**`addNode` 期间必不 NPE**（`ManagedGridNode:170-171` 先赋值后 markReady）。**真正风险是网格不匹配的 `+60` 路径，以及异常导致服务器 crash** |
| 3 | 我方 `links` 何时首次非空？ | **`restoreFromTag` 时**（`CoreCraftingRequester:886/893`），此刻 `isReady()` 必为 false。**但该窗口内 AE2 不会访问**，因为唯一入口 `addNode` 只在 `isReady()` 后发生 |

---

## 七、对 V2 方案的具体修订项

| # | 位置 | 修订 |
|---|---|---|
| 1 | §5.3 路径 c | 「争取时间」→「一次归零 + 继续慢速累积；终结靠 `removeIf` 删除」 |
| 2 | §5.3 关键矛盾 | 「若此刻 AE2 恰好检查」→「**该窗口内 AE2 不会访问**，唯一入口是 `addNode`」 |
| 3 | §5.2 三种错法 | 补第四种：**网格不匹配**（`+60`，比 NPE 更可能发生） |
| 4 | §5.3 契约 | 从「不能返回 null」升级为「**不得抛异常**」（否则 crash 服务器） |
| 5 | §5.4 | 三项核验从「待做」改为「已完成」，附结论 |

---

## 八、本文未做的事

- 未改任何代码（生产 / 测试 / 构建配置）
- 未实机、未调用 AE2 API 做试验
- 未打开 `SUBMIT_GATE_OPEN`
- 未提出实现改动建议（只修订验证方案与契约表述）
