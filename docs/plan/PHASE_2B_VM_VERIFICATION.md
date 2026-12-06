# 阶段 2B 实机验证准备（V2 修订版）

> **时效：C 已被取代（验收定位部分）** · 写于 2026-12-02 · 复核 2026-12-06
>
> **取代者**：`docs/plan/PHASE_2B_RECOVERY_STRATEGY.md`（D18 裁决，同一日）。
> 该文件放弃了「严格恢复原单 / 严格 exactly-once」作为必须目标，
> 把验收标准改为 R1–R6「能正常玩、出问题能恢复、不永久卡死」，并明确
> **V2「双侧严格恢复验证」降级为研究性项、不再阻塞开发**。
>
> **仍然有效**：§一 / §五 的**技术核验内容**（AE2 requester 契约、恢复边界、
> `getActionableNode()` 行为）是基于源码的取证，未被推翻，仍可查阅。
>
> **已失效**：本文的「验收定位」（把 V2 当作必须通过的关卡）。
> `SUBMIT_GATE_OPEN` 至今仍是 `false`（2026-12-06 核实）。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 建立：2026-12-02（**验收定位已被 D18 取代**）
- 修订：2026-12-02（依据架构评审四项修正 + `REQUESTER_COMPARISON_REPORT.md`）
- 状态：**方案待审。生产代码未改，`SUBMIT_GATE_OPEN = false`**
- 前置：`docs/research/REQUESTER_COMPARISON_REPORT.md`、`docs/research/TEST_CLASSPATH_PROBE_RESULT.md`

---

## 零、这份文档的定位

代码侧能做的已做完。剩下的问题**都不是「再写点代码」能回答的**，
答案是「某个真实进程在某个时刻处于什么状态」。

### 0.1 当前验证状态（四栏分开记账，不合并）

| 维度 | 状态 |
|---|---|
| ① 源码核验 | ✅ 完成。AE2 19.2.20 逐行核验 + 参考实现逐方法对照 |
| ② 自动化测试 | ✅ 692 项 / 0 失败 / 1 跳过；隔离扫描 196 项 / 0 违规 |
| ③ 实机验证 | ❌ **零次** |
| ④ 提交门禁开放 | ❌ 未申请。`SUBMIT_GATE_OPEN == false`，主代码零 `submitJob` |

### 0.2 本轮修订的四处收紧（对应评审意见）

| # | 原表述 | 修订后 | 影响 |
|---|---|---|---|
| 1 | 「61 tick 自灭」「2 tick 就死」 | **「61 次慢速检查」「1–2 次快速检查」** | 直接改变 V2 观测窗口设计 |
| 2 | 「CPU 侧同批恢复就正常」 | **改为待验证的运行时假设**，列入 V2 失败判据 | V2 成功标准升级为双侧 |
| 3 | 「缓冲区容量上限 = 重复交付防护」 | **撤回**。容量 ≠ 幂等，移交 V4 | 不能拿缓冲区存在性当安全论据 |
| 4 | `getActionableNode()` 风险「优先级低」 | **升级为接口契约**，V2 前置研究项 | 见 §五 |

---

## 一、`isDead` 调用频率的准确结论（修订一）

### 1.1 调用链（已逐步核验）

```
NeoForge.EVENT_BUS.addListener(this::onServerTickEnd)     TickHandler.java:98
  └→ ServerTickEvent.Post                                 TickHandler.java:296
       └→ for (Grid g : this.grids.getNetworks())          :298
            └→ g.onServerEndTick()                         :300
                 └→ if (pivot == null) return;             Grid.java:249
                      └→ for (gc : serverEndTickServices()) Grid.java:253
                           └→ CraftingService#onServerEndTick()  CraftingService.java:141
                                └→ craftingLinks.values()
                                     .removeIf(n -> n.isDead(grid, this))  :148
```

**`isDead` 全库唯一调用点**：`CraftingService.java:148`（grep 确认，无第二处）。

### 1.2 计数器语义（这是修订的核心）

`CraftingLinkNexus.tickOfDeath` 是**调用次数计数器**，**不是游戏 tick 计数器**。
源码只保证「每被调用一次，按分支自增」。

| 分支 | 自增 | 触发 cancel 需要 |
|---|---|---|
| `getRequest() == null \|\| cpu == null` | `+1` | **累计 >60，即 61 次检查** |
| `cpu != null` 但 `hasCpu && hasMachine` 为假 | `+60` | **1–2 次检查**（取决于起始值） |

**「1–2 次」的准确推导**：

```
若 tickOfDeath 初始为 0：
  第 1 次 +60 = 60  →  60 > 60? 否 → 存活
  第 2 次 +60 = 120 → 120 > 60? 是 → cancel
  ⇒ 2 次

若之前已进过 +1 分支（例如恢复初期 cpu 为 null），起始值为 1..60：
  第 1 次 +60 ≥ 61 → 立即 cancel
  ⇒ 1 次（最坏情况）
```

> **评审意见的正确表述**：「最多两次快速检查（以初始计数为零为前提）」。
> 补充：**也可能只有 1 次**。

### 1.3 映射到 wall-clock 的三个前提

「61 次检查」等于「61 个服务端 tick」**仅当以下全部成立**：

| 前提 | 依据 | 若不成立 |
|---|---|---|
| ① 该 Grid 存活 | `TickHandler:298` 只遍历 `getNetworks()` | Grid 销毁 → 停止检查，nexus 随之消失 |
| ② `pivot != null` | `Grid.java:249` 早退 | 空网格不 tick |
| ③ `CraftingService` 在该 Grid 的服务集合内 | `Grid.java:253` | 服务缺失 → 不检查 |

**恢复窗口里这三条恰恰不保证同时成立** —— 这正是必须改成「次」而不能写死「tick」的原因。

### 1.4 `tickOfDeath` 是否跨生命周期累积

**不会。** `tickOfDeath` 是 `CraftingLinkNexus` 的实例字段（`:34`），
而 nexus 存放在 `CraftingService.craftingLinks`（`:120`）这个**实例字段**里。
`CraftingService` 属于 Grid 服务集合，**网格销毁即整体消失**。

`tickOfDeath` 的全部 5 个读写点（grep 确认）：

| 行 | 操作 | 触发方 |
|---|---|---|
| `:34` | 初始化 `= 0` | 构造 |
| `:50` | `++` | 慢速分支 |
| `:56` | `= 0` | 两侧健康 |
| `:58` | `+= 60` | 快速分支 |
| `:134` | `= 0` | `removeNode()` |

**注意 `:134`**：`removeNode()` 会重置计数。它由 `Grid.remove → service.removeNode`
（`Grid.java:113`）与 `CraftingService.removeNode`（`:218-239`）触发。
**这意味着「节点被移出网格」不是「立刻判死」，而是「重置计数」** —— 若节点再回来，从头开始计。

---

## 二、V2 修订：双侧恢复认领

### 2.1 成功标准升级（评审意见的核心）

> 只看到我方恢复标记，不能作为完整的恢复成功证据。

**V2 的成功定义从「单侧」升级为「双侧」**：

| 侧 | 内容 | 谁建立 |
|---|---|---|
| requester 侧 | 我方 `CraftingLink`（`cpu == null`） | 我方 `restoreFromTag` + AE2 `addNode` 重挂 |
| **CPU 侧** | `CraftingLink`（`cpu != null`） | **AE2 的 `ExecutingCraftingJob` 自行恢复** |

**两侧以相同 `craftId` 在 `CraftingLinkNexus` 相遇**（`CraftingLinkNexus.add:93-99`）：

```java
void add(CraftingLink link) {
    if (link.getCpu() != null)                this.cpu = link;      // CPU 侧
    else if (link.getRequester() != null)     this.setRequest(link); // requester 侧
}
```

`getCpu()` / `getRequester()` 值来自**构造参数**（`CraftingLink.java:178,182`，包内可见），
**不可能由 NBT 伪造** —— 这是判定「哪一侧」的唯一可靠依据。

### 2.2 六个必须观察的证据点

| # | 证据 | 观测手段 | 判据 |
|---|---|---|---|
| 1 | requester link 从核心 NBT 恢复 | `restoreFromTag` 末尾日志：恢复单数 + `linkCount()` | 均 > 0 |
| 2 | **CPU job 从自身 NBT 恢复 CPU link** | CPU 侧观察（见 §2.4） | 存在 `cpu != null` 的 link |
| 3 | 两侧以相同 craftId 建立 Nexus | `CraftingLinkNexus.getRequest()!=null && cpu!=null` | 两侧均非 null |
| 4 | `getRequestedJobs()` 自动重挂的时机 | 该方法内打日志（全库唯一被 `addNode:258` 调用） | 调用次数 ≥1 且返回含目标 craftId |
| 5 | **CPU 侧恢复与 Nexus 死亡检查的相对时序** | 见 §2.5 | 见下 |
| 6 | 恢复标记只在认领后设置 | `onGridReadyAndClaimed` 日志 | 见 §2.6 |

**第 4 项的限制必须写明**（评审意见）：

> `getRequestedJobs()` 被调用只说明 AE2 **查询**了 requester，
> **不代表某个 link 一定成功进入 nexus**。

所以第 4 项是**调用路径证据**，不是认领证据。认领证据只能是第 3 项。

### 2.3 V2 失败判据（评审指定，逐条落实）

| # | 失败情形 | 如何判定 |
|---|---|---|
| F1 | 只有 requester 侧，没有 CPU 侧 | nexus 的 `cpu == null` 持续存在 |
| F2 | 两侧 `craftId` 不匹配 | nexus 的 `req.getCraftingID() != cpu.getCraftingID()` |
| F3 | Nexus 在双侧就位前被判死 | 收到 `jobStateChange` 且状态为 `CANCELED`，且取消前两侧未同时就位 |
| F4 | `getActionableNode()` 在有效检查期间返回 null | 见 §五 |
| F5 | 我方恢复标记成功但 AE2 未完成双侧关联 | `isRecoveryCompleted()==true` 且 F1 成立 |

> **F3 与「产品正常取消」必须区分**：若在取消前观察到 nexus 从未两侧就位，
> 那是 **F3（恢复失败）**，不是用户取消。这是 `V2_TEST_DATA_INJECTION_PLAN.md` §0 已识别的假象。

### 2.4 CPU 侧观测手段（这是本轮新增，也是最难的一项）

**问题**：CPU 侧 link 归 `ExecutingCraftingJob` 所有，我方无法直接读。

**可用的只读观测点**（按侵入性排序）：

| 手段 | 读什么 | 侵入性 |
|---|---|---|
| A | `CraftingService.hasCpu(ICraftingCPU)` → `craftingCPUClusters.contains` | 低（公开方法） |
| B | `ICraftingService.getCpus()` 遍历，读 `ICraftingCPU.isBusy()` / `getJobStatus()` | 低（接口方法） |
| C | 反射读 `CraftingLinkNexus.cpu` | 中（内部字段） |
| D | 反射读 `ExecutingCraftingJob.link` | 中（内部字段） |

**建议**：以 A + B 为主证据，C 为交叉验证。**不写入生产代码**，仅作 V2 临时探针。

> ⚠️ 手段 C/D 是反射读内部字段，**与「不引入内部 API 依赖」的裁决不冲突**，
> 因为它们只在验证期临时使用、不进生产路径。但仍需您确认可接受。

### 2.5 时序窗口分析（评审第 2 项的落地）

**已知的两条恢复路径时机不同**：

```
我方 requester 侧：
  loadTag（同步，区块加载）
    └→ restoreFromTag → links.put(link, req=我方)
  首 tick: onReady → create() → addNode → getRequestedJobs → addLink
                                                    ↓
                                        nexus.setRequest(我们)

AE2 CPU 侧：
  CraftingBlockEntity.loadTag
    └→ cluster == null ? setPreviousState(data.copy()) : cluster.readFromNBT(...)
  之后某刻: CraftingCPUCalculator → c.done() → readFromNBT
    └→ ExecutingCraftingJob 构造
         └→ new CraftingLink(jobNbt, cpu.cluster)
         └→ if (cpu.cluster.getGrid() != null) addLink(link)
                                                    ↓
                                        nexus.cpu = 那侧
```

**危险窗口的定义**：从「requester 侧首次 addLink 建立 nexus」到「CPU 侧 addLink 完成」之间。

**在这个窗口内**，`isDead` 会走 `cpu == null` 分支，每次 `+1`。

**判定**：

| 危险窗口长度（以 isDead 调用次数计） | 结论 |
|---|---|
| **< 61 次** | ✅ 安全，CPU 侧来得及 |
| **≥ 61 次** | ❌ **F3**：nexus 在双侧就位前被判死 |

**V2 必须实际测量这个窗口**，而不是假设它够短。这正是评审要求的「相对时序」验证。

> **本轮无法给出窗口长度的源码结论**：`c.done()` 由 `CraftingCPUCalculator.updateBlockEntities`
> 在多方块计算时触发，其时机取决于区块加载顺序与邻居更新，
> **没有与 `onReady` 的先后保证**。

### 2.6 恢复标记的时序要求（已实现，需验证）

当前实现：`PowerCoreBlockEntity.onReady()` → `super.onReady()`（内含 `create()`）
→ `craftingRequester.onGridReadyAndClaimed()` → `markRecoveryCompleted()`。

**V2 要验证的是**：这个「认领后置真」在**双侧**意义下是否成立。

**当前实现的缺口（必须如实记录）**：

`onGridReadyAndClaimed()` 只能观测到 **requester 侧**已重挂
（因为 `create()` 返回时 `getRequestedJobs` 已跑完）。
它**无法观测 CPU 侧是否就位**。

因此：
- 现实现保证的是「**requester 侧已认领**」；
- V2 若要求「**双侧已认领**」，则恢复标记的语义需要再收紧 —— **但这属于实现改动，本轮不批准，只记录为待决**。

---

## 三、`addLink` 的两条对照路径（评审指定）

V2 方案需分别说明，**不预设结论**：

| 路径 | 做什么 | 要观察什么 |
|---|---|---|
| **P1（现状，不主动调）** | 只依赖 `addNode → getRequestedJobs` 自动重挂 | ① requester 侧何时就位 ② 危险窗口长度 ③ 是否触发 F3 |
| **P2（候选，主动调）** | 在 grid 可用时主动 `addLink` | ① 是否缩短 requester 侧就位时间 ② 对危险窗口的影响 ③ 对 CPU 侧恢复**有无任何影响** |

### 3.1 P2 的预期（源自对照报告，已评审接受）

- ✅ 能补 requester 侧
- ❌ **不能补 CPU 侧**（`cpu` 只能由 `ExecutingCraftingJob` 填）
- ⚠️ 高版本耦合（内部类 `appeng.me.service.CraftingService` + 强制转型）

### 3.2 P2 的版本耦合量化

参考实现要求同时转型两个内部类：

```java
grid.getCraftingService() instanceof CraftingService   // 内部类
link instanceof CraftingLink                            // 内部类
```

AE2 一旦把 `addLink` 移进接口或改可见性，P2 在**编译期**断裂。
P1 无此风险（只用 `ICraftingService` 公开接口）。

---

## 四、产物与回调安全（移交 V4，不与 V2 合并）

按评审裁决，V4 单独执行。此处只记录必须覆盖的项：

| # | 项 | 当前状态 |
|---|---|---|
| 1 | 部分插入与缓冲 | 实现有，未实机 |
| 2 | **重复回调语义** | **未证明 AE2 保证 exactly-once**（见 §4.1） |
| 3 | SIMULATE 调用频率与行为 | 未验证 |
| 4 | `jobStateChange` / 产物交付 / `retire` / 移除 link 的先后 | 未验证 |
| 5 | 区块卸载、离线、重启期间的交付 | 未验证 |

### 4.1 撤回「容量上限 = 重复交付防护」

**原表述错误**。`CraftingIngestBuffer.accept` 的语义是「收下并累加」，
重复回调会让它**累加两次**。`8192` 只是上界截断，**不判断幂等**。

正确的现状描述：

| 能力 | void-core |
|---|---|
| 部分插入的**剩余量处置** | 进缓冲区（优于参考实现的丢弃） |
| 跨重启保留 | 有 |
| **重复回调防护** | **无显式机制，且 AE2 是否 exactly-once 未核实** |

**V4 必须先回答**：`CraftingCpuLogic#pushItems` 对同一 link 是否可能多次调用
`insertCraftedItems`。若可能，我方是否需要可识别的交付去重。

---

## 五、`getActionableNode()` 接口契约（修订四）

### 5.1 风险的准确机制（与前一轮表述不同）

`CraftingLinkNexus.isDead:53`：

```java
final boolean hasMachine = this.getRequest().getRequester().getActionableNode().getGrid() == g;
```

**无判空。** 若 `getActionableNode()` 返回 null → NPE。

但**机制与我上一轮说的不同**，本轮的核验结果：

| 事实 | 依据 |
|---|---|
| 我方 `getActionableNode` 是 `IGridConnectedBlockEntity` 的**默认实现** | `IGridConnectedBlockEntity.java:99-101` |
| 默认实现 = `getMainNode().getNode()` | 同上 |
| `getNode()` 契约：**`isReady()` 为真时才非 null** | `IManagedGridNode.java:206-209` |
| `isReady()` = `initData == null && node != null`，**`destroy()` 后为 false** | `ManagedGridNode.java:202-204`, `IManagedGridNode.java:51` |

**所以 null 出现的真实时机是**：`create()` 之前 或 `destroy()` 之后。

### 5.2 为什么「不是简单判空」

评审意见原文：不能把一个虚假的节点交给 AE2。这个意见成立，理由如下。

**⚠ 已按 `V2_PREREQ_SOURCE_VERIFICATION.md` 的核验结果修订**（原三条错法表有误）：

| 若返回 | 后果 | 可达性（已核验） |
|---|---|---|
| `null` | `isDead:53` NPE | **理论可达但极难**：需 `destroy` 后 nexus 未被 `removeNode` 清理 |
| 伪造一个能过 `getGrid()==g` 的节点 | 计数归零 → 该取消的单永不取消 | **我方无此路径**（当前实现不伪造） |
| **真实节点但网格已变** | `hasMachine=false` → `+60` → 1–2 次检查 cancel | **最可能**：核心换网络时就会发生 |
| **`isDead` 路径抛任何异常** | `TickHandler:301` 捕获后 **crash 服务器** | 需杜绝 |

**核验修正**：我原以为 NPE 是主要风险，实际**第四种（异常 crash）最严重，第三种（网格不匹配）最可能**。

### 5.3 契约（已定稿）

| 条件 | 契约 | 依据 |
|---|---|---|
| `isReady() == true` 且在同一网格 | 返回真实节点，语义正确 | 正常路径 |
| `isReady() == true` 但网格已变 | 返回真实节点，**不得伪造** | 让它走 `+60` 正确判死（核心真的不在那个网络了，单就该取消） |
| `isReady() == false` | **返回 null 是安全的** | 见下 |
| **任何情况** | **不得抛异常** | `TickHandler:301` 会 crash 服务器 |

**「关键矛盾」已被核验推翻**：

我原以为「`restoreFromTag` 时 `links` 已非空而 `isReady()` 为 false，
若 AE2 此刻检查就是 null」。**核验结果：AE2 在该窗口内不会检查。**

理由：`getRequestedJobs()` 全库唯一调用点是 `CraftingService.addNode:258`，
而 `addNode` 只由 `Grid.add:137` 触发，后者只发生在
`GridNode.setGrid:334`（`create()` 内，`node` 已赋值）或网格合并时。
**两者都在 `isReady() == true` 之后。**

所以 `links` 非空的窗口（读档 → create）内，AE2 没有机会拿到我们的 link，
`isDead` 自然碰不到我们。

**缓解路径的重新评估**：

| 路径 | 结论 |
|---|---|
| a：只在 `isReady()` 后暴露 link | **不需要**（矛盾不存在）。仍需改代码 → 不批准 |
| b：`getRequestedJobs` 只在 `addNode` 时被调 | ✅ **已核验成立**（全库唯一调用点） |
| c：`removeNode` 重置计数 | ⚠️ **表述修正**：它做三件事（`req.setNexus(null)`、`req=null`、`tickOfDeath=0`），之后 `isDead` 走 `getRequest()==null` 分支**仍会 +1 累积**。真正终结靠 `:148` 的 `removeIf` 把 nexus 从 map 删除 |

### 5.4 三项前置核验（已完成）

详见 `docs/research/V2_PREREQ_SOURCE_VERIFICATION.md`。

| # | 问题 | 结论 |
|---|---|---|
| 1 | `CraftingService.removeNode` 是否在某核心离线时被调用？ | **是**。`GridNode.destroy:391 → Grid.remove:113 → CraftingService.removeNode:218`，但只在 `isRequester(ours)` 时生效 |
| 2 | `isDead:53` NPE 是否真的可达？ | **理论可达但极难**。`addNode` 期间**必不 NPE**（`ManagedGridNode:170-171` 先赋值 `node` 后 `markReady`） |
| 3 | 我方 `links` 何时首次非空？ | **`restoreFromTag` 时**（`CoreCraftingRequester:886/893`），此刻 `isReady()` 必为 false；**但该窗口内 AE2 不会访问** |

**当前实现是否满足契约**：`return nodeSupplier.get();`（`:219`）—— 不构造、不抛异常、如实返回。**满足。**

---

## 六、验证项总表（修订后）

| # | 项 | 风险 | 依赖 | 状态 |
|---|---|---|---|---|
| **V2** | **双侧恢复认领** | **最高** | 需真实 NBT | 待验证（方案本文） |
| V1/V7 | NBT 与缓冲区跨重启 | 高 | 无 | 待验证 |
| V3 | 区块卸载 / 重载 | 高 | 无 | 待验证 |
| V4 | 回调与产物交付时序 | 最高 | 需真实合成 | 待验证（独立） |
| — | 端到端验收 | 最高 | 需门禁打开 | **未批准** |

---

## 七、门禁开放的额外前置（未变）

即便 V1–V4 全过，打开 `SUBMIT_GATE_OPEN` 之前仍须完成：

| # | 前置 | 现状 |
|---|---|---|
| 1 | OP-only 权限重新评估 | 当前三命令均 `LEVEL_GAMEMASTERS`，是**阶段限定管理口** |
| 2 | 阶段 3「ME 共享扣款计划」 | 未开始 |
| 3 | 产物丢失的最终方案 | 靠 `CraftingIngestBuffer` 兜底，AE2 侧仍 `finishJob(true)` |
| 4 | 真实提交端到端 | 主代码零 `submitJob` 调用 |

---

## 八、如何记录结果

每验完一项，追加：

```
### V2 实测结果（YYYY-MM-DD）
- 环境：NeoForge 21.1.249 / AE2 19.2.20 / MC 1.21.1
- 结果：通过 / 失败（对应 F1–F5）
- requester 侧就位时刻：<相对基准>
- CPU 侧就位时刻：<相对基准>
- 危险窗口：<isDead 调用次数>
- 观察到：<日志原文>
- 与预期不符处：<逐条>
- 结论：
```

**不要**把多项合并成一句「实机通过」。每一项的失败模式不同，
合并记录会在下次回归时丢失排查线索。
