# 阶段 2B 合成任务恢复策略（可用性优先版）

> **时效：A 现行** · 基准 `cc8eae2`（2026-12-06）· 复核 2026-12-06
>
> D18 裁决未被推翻，本文的三条底线与 R1–R6 验收标准仍然有效。
> 复核确认：`CraftTicketRegistry.SUBMIT_GATE_OPEN` 仍为 `false`，
> 与本文「生产代码未改」的声明一致。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 建立：2026-12-02
- 修订依据：**2026-12-02 用户设计裁决**——放弃「严格恢复原单 / 严格 exactly-once」作为必须目标
- 状态：**策略文档。生产代码未改，`SUBMIT_GATE_OPEN = false`**
- 取代：本文替代 `PHASE_2B_VM_VERIFICATION.md` 中「V2 双侧严格恢复」的验收定位

---

## 零、这次裁决改变了什么

### 0.1 目标变更

| | 旧目标 | **新目标** |
|---|---|---|
| 核心标准 | 原单必须无损恢复，产物必须 exactly-once | **能正常玩、出问题能恢复、不永久卡死** |
| V2 定位 | 必须完成的双侧恢复验证 | **降级为研究性验证，不阻塞开发** |
| 异常处理 | 自动化无损恢复 | **有限重试 + 明确提示 + 人工入口** |

### 0.2 仍然保留的三条底线（用户原文）

1. **不允许因为自动重试而无限创建新任务。**
2. **不允许把尚未确认终止的旧任务直接当作不存在。**
3. **材料支付和产物交付必须尽量避免重复；无法保证时明确提示玩家。**

---

## 一、必须先讲清的技术事实（三条，都影响策略可行性）

以下全部经 AE2 `neoforge/v19.2.20` 源码核验，不是推测。

### 1.1 取消之后材料**不是立即退回**

核验链：

```
CraftingCpuLogic.tickCraftingLogic:146-150
    if (job.link.isCanceled()) {
        cancel();
        return;                      // ← 注意：return
    }

CraftingCpuLogic.cancel:362-371
    if (job == null) return;
    cluster.updateOutput(null);
    finishJob(false);                // → :335 job.link.cancel()

CraftingCpuLogic.finishJob:331-357
    job.link.markDone() 或 job.link.cancel()
    ...
    this.job = null;                 // :354
    this.storeItems();               // :356 ← 退料在这里
```

**关键**：`cancel()` 路径里 `finishJob(false)` **也会**走 `job = null` + `storeItems()`。
所以退料确实发生在 cancel 的同一调用栈内。

**但是**：退料 ≠ 退回成功。`storeItems:376-380`：

```java
public void storeItems() {
    Preconditions.checkState(job == null, ...);
    if (this.inventory.list.isEmpty()) return;   // ← 空就不退
    ...
}
```

而 `tickCraftingLogic:138-143` 里，若 `job == null` 且存料没成功：

```java
if (this.job == null) {
    this.storeItems();
    if (!this.inventory.list.isEmpty()) {
        cantStoreItems = true;        // ← 存不进去会一直标记
    }
    return;
}
```

**结论**：**退料是「每 tick 重试」的过程，不是原子操作。** 网络满 / 离线时材料会滞留在 CPU 内部库存里。

> **对底线 2 的直接影响**：如果我们在「已 cancel 但未退完料」的时刻就重新提交新单，
> 材料账目是**双重占用**状态（旧料还压在 CPU、新单又要扣一次料）。
> 这正是「不能把尚未确认终止的旧任务当作不存在」要防的。

### 1.2 `isCanceled()` 为 true 不等于「材料已退回」

`CraftingLink.isCanceled:70-84`：

```java
if (this.canceled) return true;
if (this.done) return false;
if (this.tie == null) return false;
return this.tie.isCanceled();
```

它读的是**状态位**，与 `storeItems()` 是否跑完**无任何关联**。

**这是本策略最大的风险点**：我们收到的 `CANCELED` 回调，语义是「AE2 认了取消」，
**不是**「材料已回到网络」。

### 1.3 「重新提交」是否可能重复扣料

| 阶段 | 材料在哪 | 能否安全重提 |
|---|---|---|
| 旧单 running | CPU 内部库存 + 网络 | ❌ 重提 = 双份扣料 |
| 旧单 canceled，料未退完 | **CPU 内部库存（滞留）** | ⚠️ 重提会再扣一次，旧料稍后单独退回 → **短期双占，最终会自动平账** |
| 旧单 canceled，`cantStoreItems == false` | 已全部回到网络 | ✅ 安全 |

**「最终会自动平账」需要满足**：CPU 后续 tick 里 `storeItems()` 成功。
若网络一直满，材料会长期滞留在 CPU，形成实际的双重占用。

---

## 二、新的恢复策略（落地设计）

### 2.1 状态与决策表

| 单的状态 | 我方判定 | 动作 |
|---|---|---|
| `SUBMITTED` / `CANCEL_REQUESTED` | 正常运行 | 等待，不干预 |
| `UNKNOWN`（恢复出来的） | 状态待确认 | **有限次探测**（见 §2.2） |
| `UNKNOWN` + 探测超限 | 无法确认 | 转 `ORPHANED`，提示玩家 |
| `CANCELED` | AE2 已确认取消 | **等待退料完成**，再重新评估队列 |
| `DONE` | 已完成 | 释放槽位，继续下一项 |
| `ORPHANED` | 等人工 | 不自动处理，不阻塞玩家用命令介入 |

### 2.2 有限探测机制（对应「有限等待和重试探测」）

**当前已有**：`retryRecovery()` 纯观测（不推进状态），已通过 692 项测试。

**需要新增的**（**设计，未实现**）：

| 参数 | 建议值 | 理由 |
|---|---|---|
| 探测次数上限 | `N = 20` | 20 tick 一次诊断，20 次 ≈ 20 秒 |
| 探测间隔 | 20 tick | 与现有 `tickOrphanDiagnosis` 一致 |
| 超限后动作 | 转 `ORPHANED` | 已有状态，已有命令入口 |
| 是否自动重提 | **否** | 见 §1.3，自动重提有双占风险 |

> **这条设计的关键**：超限后**不自动重提**，而是交给玩家。
> 这是三条底线的直接落实——底线 1 禁止无限创建，底线 2 禁止当旧任务不存在。

### 2.3 重新提交的前置条件（对底线 3 的落实）

**只有在以下全部成立时才允许提交新单**：

| # | 条件 | 如何判定 |
|---|---|---|
| 1 | 无活动单（`!hasActiveTicket()`） | 已有 |
| 2 | 无未解决的 ORPHANED | 已有（ORPHANED 占槽） |
| 3 | **旧单已确认终局**（DONE/CANCELED） | 已有 |
| 4 | **产物缓冲区为空** | **需要新增检查** |
| 5 | **退料已完成**（见 §2.4） | **需要新增，或接受风险** |

**第 4 条**：缓冲区非空说明有产物尚未转存完，此刻提交新单会让产物与新产物混在一起，无法归属。

**第 5 条**：无法从我们这边观测。这是本策略的**已知缺口**。

### 2.4 退料完成的观测手段（需要技术验证）

我们**没有**直接读「CPU 内部库存是否为空」的公开 API。

可用的间接信号：

| 信号 | 可靠性 | 说明 |
|---|---|---|
| `ICraftingCPU.isBusy()` | 低 | cancel 后即为 false，不等退料 |
| `ICraftingService.getCpus()` 遍历查 `CraftingJobStatus` | 中 | 无 item 级信息 |
| 反射读 `CraftingCpuLogic.inventory` | 高 | 内部字段，验证期可用，**不进生产** |
| **超时兜底** | 实用 | 等 N tick 后无论如何都认为可继续 |

**我的建议**：先接受「超时兜底」（CANCELED 后等固定时长，例如 100 tick），
并把「材料可能短期双占」写进玩家提示。这与「以能正常玩为标准」的裁决一致。

---

## 三、验收标准（替换原 V2）

### 3.1 新验收项

| # | 项 | 通过标准（游戏里怎么看） |
|---|---|---|
| **R1** | 正常运行 | 提交 → 完成 → 材料扣对 → 产物到手 → 队列继续 |
| **R2** | 取消后正常恢复 | 打断 → 重启 → 单被推进为 CANCELED/DONE → 槽位释放 |
| **R3** | 无法确认时限流 | UNKNOWN 单在 N 次探测后转 ORPHANED，**不无限重试** |
| **R4** | 不永久卡死 | 任何异常状态下，玩家都能用命令介入并让队列继续 |
| **R5** | 重复扣料提示 | 若发生短期双占，玩家看到明确提示 |
| **R6** | 产物不丢 | 网络满时产物进缓冲区，恢复后自动转存 |

### 3.2 明确不再要求

| 不再要求 | 理由 |
|---|---|
| 原单必须无损恢复 | 依赖 AE2 内部 CPU 恢复时机，不可控 |
| 产物 exactly-once | AE2 自己不保证（`pushItems` 忽略返回值） |
| 材料零重复占用 | 退料是每 tick 重试过程，无法原子 |

---

## 四、对既有文档的处理

| 文档 | 处理 |
|---|---|
| `PHASE_2B_VM_VERIFICATION.md` | **本文件取代**其 V2 章节的验收定位。原技术核验内容仍有效（`isDead` 调用频率、`getActionableNode` 契约等），保留 |
| `V2_TEST_DATA_INJECTION_PLAN.md` | 保留，但**不再阻塞**。方案乙降级为「可选研究」 |
| `REQUESTER_COMPARISON_REPORT.md` | 保留，源码结论仍有效 |
| `V2_PREREQ_SOURCE_VERIFICATION.md` | 保留，三项核验结论仍有效 |

---

## 五、待决事项（需用户裁决后才能实现）

| # | 事项 | 选项 |
|---|---|---|
| 1 | 探测次数上限 N | 建议 20 次（≈20 秒） |
| 2 | CANCELED 后的等待时长 | 建议 100 tick（≈5 秒） |
| 3 | 是否接受「材料短期双占」 | 若接受，写进提示；若不接受，需要更复杂的退料观测 |
| 4 | `ORPHANED` 后是否允许玩家一键「放弃并重提」 | 这是一个新命令，涉及材料账目语义 |
| 5 | 缓冲区非空时是否硬性阻止提交 | 建议是 |

**这些都需要您裁决，我不擅自定。**

---

## 六、本文的性质

**纯策略文档。** 未改任何代码、未改 Gradle、未开 `SUBMIT_GATE_OPEN`、未提交 Git。

§二、§三的设计是**提案**，实现需要单独评审。
