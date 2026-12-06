# 阶段 2B-C 实现方案（待裁决）

> **时效：B 局部过期** · 写于 2026-12-02（基线 `bc656b0`）· 复核 2026-12-06（基线 `cc8eae2`）
>
> **仍然有效**：§1–§3 的三项源码核验（`craftTickets` 存什么、AE2 契约边界、恢复语义）
> 是基于源码的取证，未被推翻。
>
> **已过期**：开头的「基线 `bc656b0`」已落后 **16 个提交**。
> 之后落地的：队列 GUI、四个网络包、恢复按钮、布局性能修复、18 个方块、
> 三套多方块蓝图、`PaymentPlan` 材料支付层。
> **实现是否已批准、做到哪一步，本文不作依据** —— 看 `docs/plan/STATUS.md`。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> 写于 2026-12-02。基线 `bc656b0`（**已旧，见上**）。本文件是**方案**，不含实现。
> 按裁决：三项核验已完成（§1–§3），实现待批准。

---

## 1. 核验一：`craftTickets` 到底存了什么

### 1.1 `CraftTicket` 的字段（全部）

```java
record CraftTicket(UUID craftId, String nodeId, String itemId,
                   long amount, CraftTicketState state, boolean cancelRequested)
```

**它不含 link NBT。** 这是关键事实。

### 1.2 link 存在哪里

`CoreCraftingRequester` 有一个**内存** map：

```java
private final java.util.Map<UUID, ICraftingLink> links = new LinkedHashMap<>();
```

它只在 `restoreFromTag` 里被填充（从 NBT 用 `StorageHelper.loadCraftingLink` 反序列化后放入）。

### 1.3 由此推出两条硬结论

| # | 结论 | 后果 |
|---|---|---|
| A | **运行时没有「重新 load」的数据来源**。若一条单在内存里是 `UNKNOWN` 且 `links` 里**没有**对应条目，就无从构造 link —— 没有 NBT 可读，`loadCraftingLink` 需要的那份 `CompoundTag` 不存在 | `retryRecovery` 对这类单**做不了任何事** |
| B | **运行时没有「重新挂接」的公开 API**。见 §2 | 即使手上有 link 对象，也无法让 AE2 重新识别它 |

### 1.4 所以 `retryRecovery()` 的真实能力边界

只剩一件事**确定可做**：**探测**。对 `links` 里已有的 link 调用 `isDone()` / `isCanceled()`，把它们当前的真实状态翻译回 registry。这不是「恢复」，是「重新读一次本地对象」。

**它救不回「links 里没有对象」的单。** 那种单在运行期确实是孤儿候选，但也只能等重启后 `restoreFromTag` 再试（那时 NBT 还在）。

---

## 2. 核验二：AE2 是否提供「重新挂接 link」的 API

### 2.1 `addLink` 不在接口上

```java
// appeng/api/networking/crafting/ICraftingService.java 里没有任何 addLink
// 实际定义在内部实现类：
// appeng/me/service/CraftingService.java:291
public void addLink(CraftingLink link) { ... }
```

`ICraftingService` 是接口，`addLink` 只存在于 `appeng.me.service.CraftingService`（内部包，非 API 包）。

**外部模组若要调用它，必须强转成内部类**——那是绑死实现，AE2 换实现就碎。这与项目一贯纪律（「不 {@code new CraftingLink(...)}，只用 `StorageHelper.loadCraftingLink`」）冲突。

### 2.2 唯一的外部触发路径是 `addNode`

```java
// CraftingService.java:257-263（addNode 内部）
var craftingRequester = gridNode.getService(ICraftingRequester.class);
if (craftingRequester != null) {
    for (ICraftingLink link : craftingRequester.getRequestedJobs()) {
        if (link instanceof CraftingLink) {
            this.addLink((CraftingLink) link);
        }
    }
}
```

`addNode` 由网格在**节点加入时**调用（`GridNode.markReady → Grid.add`）。也就是说：**每次 `create()` 都会自动重挂一遍**。

### 2.3 结论

> **AE2 已经内建了「节点重新加入网格时自动重挂」的机制。**
> 我们不需要、也不应该自己调 `addLink`。

所以 `retryRecovery` **不实现「重挂」**——那要么做不到（无公开 API），要么侵入内部实现（不可接受）。

---

## 3. 核验三：`retryRecovery()` 的可行设计

### 3.1 它应该做什么（严格限定）

```
retryRecovery():
  前提：grid != null && getMainNode().isReady()
        （否则立即返回原因，不做事）

  ① 探测：遍历 links 里每个 link，读 isDone() / isCanceled()
         → 若已终局，走与 jobStateChange 相同的状态推进（复用同一方法，不新写）
         → 若都 false，保持原状态不动
  ② 不触碰：ORPHANED（不降级）、CANCEL_REQUESTED（不清除）、终局（不恢复）
  ③ 不调用 diagnoseOrphans
  ④ 不释放活动槽
  ⑤ 返回结果：{ 探测了几条, 几条变为终局, 几条仍无结论, 前提是否满足 }
```

### 3.2 幂等性表

| 任务状态 | retry 行为 | 理由 |
|---|---|---|
| `SUBMITTED` | 探测 link；仍非终局则不动 | 它本来就该在跑 |
| `CANCEL_REQUESTED` | 探测 link；**不清除 cancelRequested** | 取消意图不得因重试丢失 |
| `UNKNOWN`（links 里有对象） | 探测 link | 这是 retry 唯一有意义的场景 |
| `UNKNOWN`（links 里**没有**对象） | **报告无法恢复，不动** | 无数据来源（§1.3-A），猜不得 |
| `ORPHANED` | **完全不动** | 唯一出口是人工确认 |
| `DONE` / `CANCELED` | 完全不动 | 终局不可回头 |
| 重复调用 | 结果一致（因为只读 + 幂等推进） | 满足幂等要求 |

### 3.3 什么是「恢复流程已执行」这个前提

`diagnoseOrphans(preconditionsMet)` 的第三个前提（「恢复流程已执行」）目前**没有可观测的实现**——`CraftTicketRegistry` 没有记录这件事。

**已裁决：加 `markRecoveryCompleted()`。**

#### 生命周期约束（按裁决逐条）

| # | 约束 | 落实方式 |
|---|---|---|
| 1 | 只能在真实恢复流程完成后调用 | 只在 `restoreFromTag` 的**末尾**调用 |
| 2 | 必须在 Grid 可用 + CraftingService 已注册 + 恢复实际执行完之后 | 调用前检查 `gridSupplier.get() != null && getMainNode().isReady()`；恢复确实跑过（`restoreFromTag` 被调） |
| 3 | **不能在 `create()` 刚调用时就提前标记** | `restoreFromTag` 由 `loadTag` 触发，与 `onReady/create` 是不同时机；**不**在 `onReady` 里标记 |
| 4 | 恢复失败或中断不得标记完成 | `restoreFromTag` 若抛异常或提前 return（无 NBT 键），**不**标记 |
| 5 | 重复调用幂等 | 只是置 true，幂等 |
| 6 | Grid 重建或服务重新注册后必须先清标记 | `onChunkUnloaded` / `setRemoved` / 网格 `destroy` 时 → `invalidateRecovery()` 复位 false |
| 7 | **boolean 不是永久事实** | 它表示「**当前 Grid/服务生命周期内**恢复已完成」，不是「这核心曾经恢复过」。注释必须写死这句 |

#### 需要加的两个方法

```java
// CraftTicketRegistry
private boolean recoveryCompleted;              // 生命周期内有效，不是永久事实
public void markRecoveryCompleted();            // 幂等置 true
public void invalidateRecovery();               // Grid/服务重建时复位
public boolean isRecoveryCompleted();
```

**注意**：这不改变 `diagnoseOrphans` 的签名——它仍接收 `preconditionsMet` 参数，由调用方（MC 侧）组合三个条件后传入。这样纯 JDK 层的可测性不受影响。

---

## 3bis. `retry-recovery` 的精确语义（按裁决收紧）

### 3bis.1 它做什么

```
retryRecovery():
  前提：grid != null && getMainNode().isReady()
        不满足 → 返回 NotReady(原因)，不做事

  对 links 中每条：
     探测 isDone() / isCanceled()
       → 已终局：走与 jobStateChange 相同的推进路径（复用，不新写）
       → 都 false：保持原状态

  ★ 绝不调用 diagnoseOrphans
  ★ 绝不调用 addLink / 不重注册 / 不伪造回调
  ★ 绝不释放活动槽
  ★ 绝不降级 ORPHANED / 不清 CANCEL_REQUESTED
```

### 3bis.2 结果必须区分四种，不能统一成「恢复失败」

```java
sealed interface RetryResult {
    record NotReady(String reason)                      // 前提不满足
    record Probed(int total, int becameTerminal, int stillUnknown, int noLinkData)
    record NothingToDo()                                // 没有可探测的单
}
```

- `noLinkData > 0`：明确表示「**没有恢复数据**」，与「探测后仍然未知」分开计数
- 文案禁止把两者合并成「恢复失败」

### 3bis.3 探测与诊断的边界（写进代码注释）

> **retry 是探测，diagnose 是诊断。**
> 玩家执行 retry 不会顺带把 UNKNOWN 转成 ORPHANED。
> 孤儿诊断仍只由原有生命周期流程显式触发。


---

## 4. `CoreAccessService` 设计

### 4.1 数据结构

```java
record CoreBinding(
    ResourceKey<Level> coreDim, BlockPos corePos,        // 记录的核心
    ResourceKey<Level> terminalDim, BlockPos terminalPos, // 来源终端
    Direction terminalSide,                               // 来源朝向
    long recordedTick)                                    // 记录时刻（诊断用）
```

内存 `Map<UUID, CoreBinding>`，服务端单例。

### 4.2 写入点（唯一）

`UpgradeTreeMenu` 开窗成功时（即 `getCoreForPurchase()` 非 null 且 `terminalPos/side` 可得）。**不改 `UpgradeBuyRequestHandler`**（按裁决）。

### 4.3 清理点

- `PlayerEvent.PlayerLoggedOutEvent` → 移除
- 服务器停止 → 整体清空
- **不**在关窗时清（按裁决）
- 不自行扩大清理规则（死亡/换维度不处理）

### 4.4 命令执行时的五重校验

按裁决逐条实现：

| # | 校验 | 失败信息 |
|---|---|---|
| 1 | 玩家有会话绑定 | 「先打开一次核心升级界面」 |
| 2 | 记录的核心仍存在且是 `PowerCoreBlockEntity` | 「绑定的核心已不存在」 |
| 3 | 记录的 terminal 仍存在且该 side 仍是 `VoidTerminalPart` | 「绑定的终端已失效」 |
| 4 | terminal 的那个 side 仍连到该核心（复用 `VoidTerminalPart.rebind` 的语义） | 「终端与核心的绑定已断开」 |
| 5 | 核心未 removed、可操作 | 「核心当前不可操作」 |

第 4 步复用 `VoidTerminalPart.rebind(level, pos, side, cached)`——它已经实现了这套语义（宿主是线缆？part 是终端？网格上的核心是否换人？），**不新写一套**。

---

## 5. 三个命令的形态

```
/voidcore queue inspect              # 只读，OP-only
/voidcore queue retry-recovery       # OP-only
/voidcore queue acknowledge-orphan <craftId>   # OP-only，高风险
```

### 5.1 `inspect` 输出内容（按裁决逐项）

- 核心：维度 + 坐标 + 网格是否在线
- 队列：每项 `nodeId` + 状态 + 阻塞原因（`QueuePlanner.describe` 或等价）
- 活动任务：`craftId` / `nodeId` / `itemId` / `amount` / 状态 / `cancelRequested`
- link 状态：`isDone()` / `isCanceled()` / `isStandalone()`
- 全局暂停原因
- 孤儿诊断信息：当前是否有 ORPHANED、`diagnoseOrphans` 三前提各自是否满足
- 恢复是否已执行（§3.3 的字段）
- CraftingService 是否已注册

**只读**：不调任何 set 方法、不调 `retryRecovery`、不调 `diagnoseOrphans`。

### 5.2 `acknowledge-orphan <craftId>` 的九条约束（逐条落实）

| # | 约束 | 实现 |
|---|---|---|
| 1 | 只作用于 ORPHANED | 服务端重新读 registry，非 ORPHANED 直接拒 |
| 2 | 不看客户端传入的状态 | 命令只传 `craftId`，状态一律服务端读 |
| 3 | 校验玩家对核心权限 | OP-only（`hasPermission(2)`）+ CoreAccessService 五重校验 |
| 4 | 要求明确确认 | 需要 `confirm` 字面量参数：`... acknowledge-orphan <craftId> confirm` |
| 5 | 记录审计 | LOGGER 记录：执行者 UUID+名、核心维度坐标、craftId、时间、结果 |
| 6 | 不绕过三前提 | 本命令**不调用** `diagnoseOrphans`，只处理已存在的 ORPHANED |
| 7 | 不作用于 UNKNOWN/CRAFTING/CANCEL_REQUESTED/DONE/CANCELED | 逐条判，非 ORPHANED 全拒 |
| 8 | 不伪装成 AE2 取消 | 复用 `acknowledgeOrphan()`，它返回原始单（state 仍是 ORPHANED） |
| 9 | 不走普通队列删除绕过状态机 | 不调用 `UpgradeQueue.remove`，只移除合成单 |

---

## 6. 权限模型（已裁决：OP-only）

```java
private static boolean requireOp(CommandSourceStack source) {
    // 控制台：无会话绑定 → 拒绝（按裁决）
    if (!(source.getEntity() instanceof ServerPlayer player)) return false;
    return player.hasPermission(2);
}
```

**明确边界**（写进代码注释）：这是**管理命令**的权限，不是未来普通玩家使用自动升级队列的最终权限设计。门禁开启前必须重新评估。

---

## 7. 测试计划

| 类别 | 测法 |
|---|---|
| CoreAccessService 绑定写入/更新/清理 | 纯 JDK 结构可测（去掉 MC 类型后抽 `CoreBinding`） |
| 五重校验的拒绝路径 | 需要 MC 运行时 —— **只能实机**，标注为未验证 |
| 命令解析（参数缺失、craftId 非法） | 可测（Brigadier 节点构建不带 MC） |
| OP 权限拒绝 | 需要 `CommandSourceStack` —— 实机 |
| retryRecovery 幂等性 | **可测**：用 `CraftTicketRegistry` + 假 link 探测 |
| retry 不降级 ORPHANED / 不清 CANCEL_REQUESTED | **可测** |
| acknowledgeOrphan 只接受 ORPHANED | **可测**（已有部分测试） |

**诚实标注**：涉及 `CommandSourceStack`、`ServerPlayer`、真实网格的部分**全部只能实机验证**，自动化测试覆盖不到。

---

## 8. 需要裁决的三件事

| # | 问题 | 我的建议 |
|---|---|---|
| 1 | §3.3 的「恢复流程已执行」前提目前无实现，是否加 `markRecoveryCompleted()`？ | 加（保留您三条前提的原语义） |
| 2 | `retryRecovery` 对「links 里没有对象」的 UNKNOWN 单：报告「无法恢复」是否正确？ | 正确。无数据来源就不该假装能恢复 |
| 3 | `acknowledge-orphan` 要求 `confirm` 字面量参数，是否够？ | 够。若您要更强（如二次命令），请指示 |

---

## 9. 不变约束确认

- `SUBMIT_GATE_OPEN = false`（本方案不触碰）
- 不增加真实合成提交路径
- 不改变 AE2 取消/终局回调语义
- 不自动放弃孤儿
- 不改升级树 / 成本语义
- 不自动提交 Git commit
