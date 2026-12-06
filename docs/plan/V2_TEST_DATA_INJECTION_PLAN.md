# V2 测试数据注入方案（Grid 恢复认领实机验证）

> **时效：B 局部过期** · 写于 2026-12-02 · 复核 2026-12-06 · 基准 `cc8eae2`
>
> **仍然有效**：本文的技术结论（requester 侧 link 单独注入会被 `isDead` 在约 61 tick
> 后自动 cancel，且会伪装成「恢复成功后取消」）是**基于 AE2 源码的取证**，未被推翻。
>
> **已过期**：§状态行的「目标验证项：`PHASE_2B_VM_VERIFICATION.md` 的 V2」——
> `PHASE_2B_VM_VERIFICATION.md` 的验收定位**已被 `PHASE_2B_RECOVERY_STRATEGY.md`（D18）取代**，
> V2「双侧严格恢复」已降级为研究性项、**不再阻塞开发**。
> 因此本文的**优先级已降为可选研究**，不是待办。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 建立：2026-12-02
- 状态：**方案待审。未执行任何测试，未修改任何生产代码。**（D18 后降级为可选）

---

## 零、结论先行：存在一个必须先裁决的阻塞点

**「手工注入一张孤立的 requester link」这条路走不通，而且会失败得很有迷惑性。**

原因不是我们的代码有 bug，而是 AE2 的设计：requester 侧 link 的存活依赖于
CPU 侧 link 同时存在于同一个 nexus 上。只注入 requester 侧，nexus 会在
**约 61 tick（3 秒）后被 `isDead` 判定并自动 `cancel()`**。

更麻烦的是：这个 cancel 会通过 `jobStateChange` 回调进来，
我们的代码会**正确地**把它处理成 `CANCELED`。于是观测者会看到
「恢复成功了，然后任务被取消了」——一个看起来像产品行为、实际上是注入方式错误的假象。

**因此本方案不提供「手写 link NBT」的选项**，而是给出两条真正成立的路径，
并在下面论证为什么其他看似可行的路都不行。

---

## 一、测试单从哪里来（用户问题 1）

### 1.1 先排除：为什么不手写 link NBT

`CraftingLink` 的 5 个键格式很简单（已核验 `CraftingLink.java:124-130`）：

```java
tag.putUUID("craftId", craftId);
tag.putBoolean("canceled", isCanceled());
tag.putBoolean("done", isDone());
tag.putBoolean("standalone", standalone);
tag.putBoolean("req", getRequester() != null);
```

构造函数只额外校验 `data.contains("req") && data.getBoolean("req")`
（`CraftingLink.java:47-49`）。所以「手写一个能通过反序列化的 tag」技术上**很容易**。

**正因为容易，所以必须拒绝。** 用户裁决原文：

> 不能随意手写一个看起来像 link 的 CompoundTag，然后把它当成真实 AE2 恢复验证。

理由是可证伪的：手写的 tag 能证明的只是「我们自己的 codec 往返正确」
（那部分已有纯 JDK 测试覆盖），它**证明不了**「AE2 在真实恢复路径上会认领它」——
而后者才是 V2 的问题。用一个人造的、AE2 从未真正产生过的对象去验证 AE2 的行为，
验证的是我们的想象。

### 1.2 候选路径与取舍

| 路径 | 可行性 | 结论 |
|---|---|---|
| **A. 真实运行的捕获** | 需要真实提交一次合成 | **推荐**。唯一能产生「AE2 自己写的 link」的来源 |
| **B. 隔离测试夹具（自建 CPU job）** | 技术上可行，但要伪造 CPU 侧 job NBT | 备选，见 §1.4 的风险 |
| C. 手写 requester link | 会被 `isDead` 在 61 tick 内 cancel | **否决**，见 §0 |
| D. 用 AE2 的接口手工调 `submitJob` | 等于变相打开门禁 | **否决**，见 §1.3 |

### 1.3 为什么 D 不可接受

用户裁决：「不能为了注入测试单而打开真实合成提交门禁。」

`CraftingCPUCluster#submitJob` 是 AE2 的公开入口，调它就能拿到一张真实的
`linkReq`（`CraftingCpuLogic.java:121`）。但这与我们自己的
`CraftTicketRegistry#register` 是**两条独立路径**：

- 门禁 `SUBMIT_GATE_OPEN` 拦的是**我们的**登记；
- 直接调 AE2 的 `submitJob` 绕开的是**AE2 的**提交。

那么「在测试代码里直接调 AE2 的 submitJob」算不算违反裁决？

我的判断是**算**。理由是：裁决的实质不是「哪个 boolean 不能改」，而是
「不能在未经批准的情况下让本模组发起真实合成」。测试里发起的同样是真实合成，
消耗同样真实，且它让我们绕过了一次本该有的设计评审。
**判据应该看行为，不看代码位置。**

### 1.4 推荐路径 A 的具体做法

**核心思路：让 V2 复用一次本来就要发生的真实合成，而不是为它专门造一次。**

但这里有个先有鸡还是先有蛋的问题：真实合成要求门禁打开，而门禁打开要求 V2 通过。

**所以路径 A 需要一个前置裁决。** 见 §五。

---

## 二、测试数据有效性（用户问题 2）

### 2.1 link 的 5 个字段与语义

| 键 | 类型 | 语义 | 我们关心什么 |
|---|---|---|---|
| `craftId` | UUID | 任务身份 | 必须与 sidecar 里的一致 |
| `canceled` | boolean | 保存瞬间的快照 | **不可信**，恢复时会强制 UNKNOWN |
| `done` | boolean | 同上 | **不可信**，同上 |
| `standalone` | boolean | 是否无 requester | 必须为 `false`，否则 `addLink` 直接 return |
| `req` | boolean | 是否为 requester 侧 | 必须为 `true`，否则构造函数抛 `IllegalStateException` |

`standalone` 与 `req` 是两个独立的陷阱：

- `standalone == true` → `CraftingService#addLink:292` 第一行就 `return`，
  **link 根本不会进 nexus**。此时恢复标记仍会置真、日志一切正常，
  但 AE2 从未认领 —— 这是**假通过**。
- `req == false` → `new CraftingLink(data, req)` 抛异常，恢复失败。

### 2.2 AE2 反序列化入口（已核验）

```
StorageHelper.loadCraftingLink(data, req)          StorageHelper.java:53
  └→ new CraftingLink(data, req)                   CraftingLink.java:41
       ├→ 读 5 个键
       ├→ 校验 req 存在且为 true                    :47-49
       └→ this.req = req（cpu = null）              :51-52
```

注意 `cpu = null` —— 这正是 §0 那个 61 tick 问题的根源。

### 2.3 `getRequestedJobs()` 如何找到它

```
CraftingService#addNode                              CraftingService.java:242
  └→ gridNode.getService(ICraftingRequester.class)   :256
       └→ 我方 addService 注册的 CoreCraftingRequester（构造器末尾，早于 create）
  └→ for (link : requester.getRequestedJobs())       :258
       └→ 我方返回 links.values() 的不可变拷贝       CoreCraftingRequester.java:229
  └→ addLink(link)                                   :260
       ├→ standalone ? return : 继续                  :292
       └→ link.setNexus(nexus)                        :301
```

**这条链决定了：只要 `links` map 里有一个 `standalone=false` 的 link，
AE2 就必然会认领它。** 前提是 `getRequestedJobs()` 被调用 —— 而它只在
`addNode` 里被调用（全库唯一调用点，已 grep 确认）。

### 2.4 有效性自检清单

注入任何数据之前，以下全部必须为真，否则测的不是 V2：

| # | 条件 | 怎么确认 |
|---|---|---|
| 1 | `req == true`、`standalone == false` | 打印解析后的两个布尔 |
| 2 | `links` map 在 `restoreFromTag` 之后非空 | `linkCount() > 0` |
| 3 | `getRequestedJobs()` 的返回含该 craftId | 临时日志 |
| 4 | 构造器末尾的 `addService` 未被改动 | 代码审查 |
| 5 | CPU 侧存在同 craftId 的 job | 见 §三 |

---

## 三、如何确认 AE2 确实认领（用户问题 3）

### 3.1 为什么现有信号都不够

用户裁决原文：

> 不能只看 `onGridReadyAndClaimed()` 被调用，也不能只看恢复标记变为 true。

这两条我完全同意，而且它们的不足是**结构性**的：

| 信号 | 能证明什么 | 不能证明什么 |
|---|---|---|
| `onGridReadyAndClaimed()` 被调用 | 我们的代码执行到了这里 | AE2 真的遍历了 |
| `isRecoveryCompleted() == true` | 一个 boolean 被置真 | 同上 |
| 日志出现「已认领」 | 我们打了这句话 | 同上（**这是自我循环的**） |

第三条尤其危险：日志文本是我们自己写的，它描述的是我们的**假设**，
不是 AE2 的**事实**。

### 3.2 独立证据链（按强度排序）

**证据 1（最强）：`link.isDone()` / `isCanceled()` 从 false 变为能反映 nexus 状态**

`CraftingLink.isDone()` 的实现（`CraftingLink.java:86-101`）：

```java
if (this.done) return true;        // 本地快照
if (this.canceled) return false;
if (this.tie == null) return false;  // ← 没有 nexus
return this.tie.isDone();            // ← 有 nexus，问 nexus
```

恢复后 `tie` 从 null 变为 nexus 对象。所以：**如果 `tie` 成功挂上，
且 CPU 侧后续 `markDone()`，`isDone()` 会从 false 变 true。**
这是一个只能由 AE2 侧驱动的转变 —— 我们无法伪造。

**证据 2（直接）：CPU 侧 job 被标记完成**

在 CPU 侧的 `ExecutingCraftingJob` 完成后观察其 link 状态。
这需要读 AE2 内部状态，可以用 `CraftingService#hasCpu` + 遍历 CPU 簇。

**证据 3（间接但可靠）：`jobStateChange` 被回调**

nexus 的 `markDone()`（`CraftingLinkNexus.java:109-122`）会调用
`requester.jobStateChange(req)`。**这个回调只能来自 nexus，而 nexus 只在
`addLink` 里创建。** 所以收到回调 ⟹ 认领发生过。

**这是最干净的证据**：它不需要读 AE2 内部字段，只需要证明「我们收到了一个
只有认领后才会发生的事件」。

**证据 4（排除性）：`tickOfDeath` 未累积到 cancel**

如果 nexus 在 61 tick 后被 cancel，说明 CPU 侧没挂上（见 §四）。
观察 `jobStateChange` 收到的状态是 `DONE` 还是 `CANCELED` 即可区分。

### 3.3 建议的判定表

| 观察到 | 结论 |
|---|---|
| 收到 `jobStateChange`，状态 `DONE` | ✅ 认领成功且任务正常完成 |
| 收到 `jobStateChange`，状态 `CANCELED` | ❌ 认领了但 CPU 侧缺失（§四） |
| 无任何回调，`isDone()` 恒 false | ❌ 未认领（`standalone`？`addService`？） |
| 恢复标记 true 但以上均无 | ❌ 假通过，标记置真不代表认领 |

---

## 四、必须记录的证据点（用户问题 4）

用户列了 6 个点。我在每一点后面补了**「怎么记才算数」**，
因为「打一条日志」很容易变成「打一条我们想看到的日志」。

| # | 证据点 | 记录方式 | 为什么要这样记 |
|---|---|---|---|
| 1 | `restoreFromTag` 正常完成 | 在方法**末尾**（`restoredThisLifecycle = true` 之后）打，含恢复到的单数与 link 数 | 打在中途会掩盖「后面抛异常」 |
| 2 | `super.onReady()` 开始 / 返回 | 两个时间戳（`System.nanoTime`） | 证明 `create()` 确在其中同步执行 |
| 3 | AE2 requester 被服务发现 | 在 `getRequestedJobs()` 内打：调用次数 + 返回条数 | **这是 addNode 真的走到我们的直接证据**（该方法全局唯一调用点） |
| 4 | link 被认领 | 在 `jobStateChange` 内打 craftId + `isDone` + `isCanceled` | 见 §3.2 证据 3 |
| 5 | `onGridReadyAndClaimed()` 执行 | 打，含 `restoredThisLifecycle` 的值 | 区分「执行了但没置真」与「没执行」 |
| 6 | `diagnoseOrphans()` 前置条件与结果 | 打三前提的**各自**取值 + 返回的新孤儿数 | 只打 `preconditionsMet` 会丢失是哪一条不满足 |

### 4.1 关于第 3 点的特别说明

`getRequestedJobs()` 是**全库唯一被 `CraftingService#addNode` 调用**的方法
（已 grep 确认）。所以在它里面打日志，等于给「AE2 认领流程是否真的走到我们」
装了一个无法伪造的探针。

**这比在 `onGridReadyAndClaimed()` 里打日志强得多** —— 后者只能证明
我们自己的代码跑到了那里。

### 4.2 时间顺序的重要性

用户要求「记录时间顺序」。建议统一用 `System.nanoTime()` 并输出相对首条的差值，
因为：

- `System.currentTimeMillis()` 在同一 tick 内分辨率不够；
- 顺序错乱（例如 `getRequestedJobs` 在 `onReady` 返回之后才被调用）
  会直接推翻 §三的整个判定。

---

## 五、阻塞点与需要裁决的事项

### 5.1 阻塞点：路径 A 需要一次真实合成

要在不违反门禁的前提下拿到一份**真实的、AE2 自己写的** link NBT，
就必须有一次真实的 `submitJob` 发生。而那是门禁打开之后才能做的事。

**这个循环必须由您来打破。** 三个可选解法：

| 方案 | 做法 | 代价 | 我的评价 |
|---|---|---|---|
| **甲** | 临时为 V2 单独开一次门禁，只做一次合成、捕获 NBT、立刻关回 | 一次真实合成；需改一个 boolean | 最直接，但需要一次明确授权 |
| **乙** | 用 AE2 自己的 Interface / ExportBus 等**原版设备**发起一次合成（不经我们的代码） | 不碰我们的门禁 | 值得研究，见 §5.2 |
| 丙 | 用备份存档里已有的真实 link NBT | 需要您手上正好有 | 最干净，但不可控 |

### 5.2 关于方案乙（我倾向先试这个）

AE2 的 `InterfaceLogic` 与 `ExportBusPart` 都实现了 `ICraftingRequester`
（`InterfaceLogic.java:115` / `ExportBusPart.java:87` 都有 `addService`）。
它们发起合成走的是 **AE2 自己的路径**，与我们的门禁完全无关。

如果能用「ME 接口 + 合成卡」触发一次自动合成，就能得到一份真实的 link NBT，
**全程不碰我们的代码、不碰门禁**。

但有一个前提要先验证：我们需要的是**挂在虚空核心上**的 link，
而不是挂在接口上的。这两者能转换吗？

**不能直接转换** —— `req` 字段是布尔，`CraftingLink` 的 `req` 对象是构造时注入的。
我们只能拿到 NBT（5 个键），而这 5 个键**不含 requester 身份**。
所以任何 5 键 NBT 都可以被我们重新反序列化成「挂在核心上」的 link。

**这正是方案乙的价值**：AE2 产生的合法 NBT + 我们自己的 requester 对象 = 真实的恢复验证。
NBT 来自真实运行，绑定关系由我方代码决定（那本来就是恢复机制要做的事）。

**但仍有残留风险**：这份 NBT 原本对应的 CPU job 属于接口那次合成，
与我们的 craftId 是同一个。若那次合成已完成，CPU 侧 job 已不存在，
则会退化成 §0 的 61 tick 问题。

**所以方案乙需要「捕获时刻」在合成**进行中**。

### 5.3 需要您裁决的三件事

1. **选哪条路径**（甲 / 乙 / 丙）？
2. 若选乙：允许我用 AE2 原版设备（ME 接口 + 合成卡）在测试世界里发起合成吗？
   这不经我们任何代码，但仍是一次真实合成。
3. 若上述都不可行：是否接受「V2 暂缓，先做 V1/V7（纯 NBT 往返，不需要真实 link）」？

---

## 六、失败时如何处理（用户问题 5）

用户裁决原文列出了三条禁止：

> 不得通过手工调用 `markRecoveryCompleted()`、直接修改 ticket 状态
> 或跳过 AE2 服务注册来让测试通过。

我无条件接受，并把它们落成可检查的规则：

| 禁止行为 | 为什么它是作弊 | 替代做法 |
|---|---|---|
| 手工调 `markRecoveryCompleted()` | 该方法的唯一合法调用点是 `onGridReadyAndClaimed`。手工调等于伪造「AE2 已认领」 | 如实记录「未认领」，把 V2 判为失败 |
| 直接改 ticket 状态 | 状态只能由 AE2 回调推进 | 保持 UNKNOWN，记录它停在那里 |
| 跳过 `addService` 注册 | 跳过它等于让 `getService` 返回 null，`addNode` 整段跳过 | 若 `addService` 有问题，那是要修的 bug，不是要绕的障碍 |

### 6.1 失败时的正确动作

1. **停**。不要连续试三个变体直到有一个「看起来过了」。
2. 记录完整证据链（§四的 6 点），包括失败的取值。
3. 按 §3.3 判定表定位到具体环节。
4. 在 `PHASE_2B_VM_VERIFICATION.md` 追加实测结果，如实写「失败」。
5. **不改生产代码**，把结论交回评审。

### 6.2 我特别想强调的一条

如果 V2 失败在「`getRequestedJobs()` 从未被调用」，那说明
**`create()` 的同步性假设被推翻了** —— 那是本轮全部修复的基础。
此时正确的做法是**回到源码重新核验**，而不是调整测试让它通过。

我在 `PHASE_2B_VM_VERIFICATION.md` 的 V2 排查顺序里已经写了这一条，
这里再确认一次：那不是一个可以「再试试」的分支，是一个需要重新做证的结论。

---

## 七、本方案不做什么

明确列出，防止越界：

- ❌ 不修改任何生产代码（含日志）。§四的探针如实施，属**临时**改动，测完删除
- ❌ 不打开 `SUBMIT_GATE_OPEN`
- ❌ 不新增生产环境调试命令
- ❌ 不改升级树 / 成本语义 / 队列调度规则
- ❌ 不提交 Git commit
- ❌ 不在未获批准前执行任何一次真实合成

---

## 八、待您批准的最小行动

如果批准，我下一步只做一件事：

**验证方案乙的可行性** —— 即「用 AE2 原版设备发起一次合成，在**进行中**捕获其
link NBT」是否真的能产出可用于恢复测试的数据。

这件事可以在**不碰我们任何代码**的前提下用命令/日志探查，
如果不可行，回来报告并请您在甲 / 丙之间选。

**在您批准之前，我不动任何文件。**
