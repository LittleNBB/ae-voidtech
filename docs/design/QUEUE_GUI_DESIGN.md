# 自动升级队列 GUI 设计方案
> **时效：A 现行** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 已实施。注意：实际做的是**底部抽屉**，不是原设计的右侧栏（§11 实施记录已说明）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


> 状态：**已实施（2026-12-02）**。本文档现在部分是对已落地代码的说明，
> 部分是仍未做的后续项（见 §11 实施记录）。
> 目标：让玩家能看见并操作自动升级队列，而不是只能靠 OP 命令。
> 前置：`docs/design/AUTO_UPGRADE_QUEUE_DESIGN.md`、`docs/design/UI_LAYOUT_CONTRACT.md`、`docs/design/UI_SPEC.md`

> ⚠️ **本文与实现的差异（读前必看）**：§2.1 画的布局是「右侧一栏」，
> **实际实现是底部抽屉**。原因见 §11.2 —— 面板宽度被 `clamp(width-12, 200, 420)`
> 限死最多 420px，切两栏后树画布不足 200px，而树有 143 个节点要横向展开。
> 底部抽屉是同一个意图在真实空间里的可行形态。**以 §11 与代码为准，§2.1 保留原设计供对照。**

---

## 0. 一句话结论

队列面板**并入现有升级树全屏界面**，作为右侧一栏；队列数据**扩展现有全量同步包**，
不新增网络通道；操作通过**两个新增的请求包**发往服务端，服务端复用已有的
`UpgradeQueue` / `QueuePlanner` / `QueueExecutor`，**不新写一套队列逻辑**。

---

## 1. 现状核实（设计的前提，全部来自源码）

| 事实 | 证据 | 对设计的影响 |
|---|---|---|
| 升级树是全屏 `Screen` | `UpgradeTreeScreen.java`（1280 行），`ClientSetup:26` 注册 | 有横向空间放第二栏 |
| 升级树数据走独立全量包 | `UpgradeTreeSyncPayload`（PROTOCOL_VERSION="3"）+ `UpgradeTreeSyncSender` | 队列可以搭同一个包的车 |
| 菜单数据是 `ContainerData` | `UpgradeTreeMenu`：`DATA_COUNT = 2 + 64`，节点状态用**位打包** | 队列项**不适合**塞进 ContainerData（见 §3.3） |
| 购买走独立请求包 | `UpgradeBuyRequestPayload`（PROTOCOL_VERSION="2"），服务端 `UpgradeBuyRequestHandler` | 队列操作照同一模式加包 |
| 队列**完全未联网** | 全项目 grep：`client/`、`menu/` 对 `UpgradeQueue` 引用数 = 0 | 这是最大缺口 |
| AE 视觉已可 100% 程序复现 | `VoidPalette`：7 色 + `drawPanel` / `drawSlot` / `drawCardPanel`，逐像素对过 AE 源码 | 不需要新美术资源 |

---

## 2. 界面结构

### 2.1 布局

全屏界面横向分三栏（沿用现有全屏尺寸）：

```
┌──────────────────────────────────────────────────────────────────────┐
│  虚空升级终端                                      [核心: 在线] [网络:✓] │
├───────────────────────────────────────┬──────────────────────────────┤
│                                       │  自动升级队列      (3/8)      │
│          升级树画布                    │ ┌──────────────────────────┐ │
│      （现有，保持不变）                 │ │ ① capbr_1      [合成中]  │ │
│                                       │ │   40x c:gems/diamond     │ │
│   ┌────┐   ┌────┐                     │ │                    [×][↑]│ │
│   │节点│───│节点│                     │ ├──────────────────────────┤ │
│   └────┘   └────┘                     │ │ ② thr_2      [缺材料]    │ │
│     │                                 │ │   等前置 root            │ │
│     ▼                                 │ │                    [×][↓]│ │
│   ┌────┐                              │ ├──────────────────────────┤ │
│   │节点│                              │ │ ③ root          [可购买] │ │
│   └────┘                              │ │                    [×][↑]│ │
│                                       │ └──────────────────────────┘ │
│                                       │  本轮动作：购买 root          │
├───────────────────────────────────────┴──────────────────────────────┤
│  节点详情：xxx  |  [立即购买]  [加入队列]                              │
└──────────────────────────────────────────────────────────────────────┘
```

### 2.2 两个入口（用户裁决：必须独立）

选中一个节点后，底部按钮栏出现**两个并列按钮**：

| 按钮 | 语义 | 行为 |
|---|---|---|
| **立即购买** | 现有行为，不变 | 发 `UpgradeBuyRequestPayload` → `tryUpgrade` → 立刻扣料买下 |
| **加入队列** | 新增 | 发 `QueueAddRequestPayload` → **只入队，不扣任何材料** |

**硬约束（用户裁决原文）**：

- 「立即购买不应该悄悄变成入队」→ 两个按钮**各自独立发送不同的包**，
  绝不能做成「材料不够就自动转成入队」。后者会让玩家的即时购买意图被静默改写。
- 「加入队列不扣材料」→ 服务端处理 `QueueAddRequestPayload` 时**只调 `addByPlayer`**，
  不碰 `Payments`、不碰 `tryUpgrade`。

按钮在以下情况置灰并给出原因（tooltip）：
- 节点已购买 → 「已购买」（且它本来就会从队列里出队）
- 节点已在本队列 → 「已在队列中」
- 节点被隔离/禁用/不存在 → 沿用现有 `NodeState` 的文案

### 2.3 队列项渲染（每一项）

```
┌──────────────────────────────────────────────┐
│ ① capbr_1                          [合成中]  │   ← 序号 = sequence，状态徽章
│    40x c:gems/diamond                        │   ← 缺口（或「材料已齐」）
│    已连续观测 5/20 次                         │   ← 仅 UNKNOWN 时显示
│                                     [×] [↑]  │   ← 取消 / 上移
└──────────────────────────────────────────────┘
```

- **序号**用 `sequence`，**不是**列表下标。玩家看到的是「谁先排的」。
- **状态徽章**直接来自 `QueuePlanner.EntryOutcome.status()`，用
  `VoidPalette` 的离散档位色（不用渐变）：
  | 状态 | 颜色 | 文案 |
  |---|---|---|
  | `READY` | `WHITE` | 可购买 |
  | `BLOCKED_MATERIALS` | `SLOT` | 缺材料 |
  | `BLOCKED_RECIPE` | `DISABLED` | 缺配方 |
  | `WAITING_PREREQUISITE` | `SHADOW` | 等前置 |
  | `CRAFTING` | `HIGHLIGHT` | 合成中 |
  | `CANCEL_REQUESTED` | `SHADOW` | 取消中 |
  | `UNREACHABLE` | `DISABLED` | 不可达 |
  | `PAUSED_GLOBAL` | `DISABLED` | 暂停 |
- **缺口行**来自 `QueueBlockReason.MissingMaterials.gaps()`，最多显示 3 项 + 「等 N 项」。
- **取消按钮**：发 `QueueRemoveRequestPayload`。服务端若该项正在合成，**不会真删**，
  而是标记待移除并回一条提示（复用第一阶段已实现的两段式保护）。
- **上移/下移**：调整队列顺序，见 §4.4。

---

## 3. 同步设计

### 3.1 为什么不新增独立同步通道（用户裁决：扩展现有全量包）

`UpgradeTreeSyncPayload` 已经是「全量 + 事件触发」模式，且队列上限只有 8 项
（`AutoResearch.DEFAULT_MAX_QUEUE_SIZE`）。把队列塞进同一个包：

- **优点**：一次往返拿到节点树 + 队列状态，两者**永远同一时刻的视图**。
  分成两个包就会出现「树上显示已购买、队列里还挂着」的瞬时不一致。
- **风险**：包体积。实测当前 9 个节点约 1 KB；队列 8 项，每项
  （nodeId 32 + sequence 8 + status 1 + 缺口 3×24）≈ 112 字节，合计 < 1 KB。
  **远低于 `MAX_NODES` 的余量**。

### 3.2 协议变更

在 `UpgradeTreeSyncPayload` 追加一个字段：

```java
public record UpgradeTreeSyncPayload(
        int generation,
        boolean available,
        List<UpgradeNode> nodes,
        List<QueueItemWire> queue,        // ← 新增
        String queueAction,               // ← 新增：本轮动作的一行描述
        String pauseReason                // ← 新增：整队暂停原因（NONE / NETWORK_DOWN / ...）
) implements CustomPacketPayload
```

`QueueItemWire`（新增，网络专用 record，**不复用内核类型**）：

```java
public record QueueItemWire(
        String nodeId,
        long sequence,
        String status,          // QueueStatus.name()
        List<GapWire> gaps,     // 缺口（最多 3 项，超出用 gapOverflow 表示）
        int gapOverflow,        // 还有多少项没显示
        String blockReason,     // 一句人类可读的原因（服务端算好，客户端不再推导）
        int probesDone,         // 仅 UNKNOWN 活动单有意义
        int probesRequired,
        boolean inFlight        // 是否占着活动槽（决定取消按钮是否走两段式）
) { }
```

**`PROTOCOL_VERSION` 必须从 "3" 升到 "4"**。理由与历史上 "2"→"3" 一致：
追加字段意味着旧客户端读完 `nodes` 后会把队列字节当成下一个节点解析，整包串位，
症状是「解析出一堆不存在的节点」而不是「干脆失败」。

### 3.3 为什么队列项不走 `ContainerData`

`UpgradeTreeMenu` 的 `ContainerData` 只有 66 个 int（`DATA_COUNT`），
节点购买状态用**位打包**塞在 64 个槽里（`BITS_PER_NODE = 1`）。

队列项需要携带**变长字符串**（nodeId、物品 id、原因文案），
`ContainerData` 只能传 int —— 硬塞需要自己再造一套字符串表协议，
那是把同步机制从「一个包」退化成「两个包 + 一张字符串表」，明显更差。

**所以：节点购买状态继续走 `ContainerData`（不变），队列走同步包（新增）。**

### 3.4 服务端权威（用户裁决：不能客户端自己推算）

硬约束：

1. **每项的状态与缺口由服务端算好放进包里**。客户端**只渲染**，不做任何推导 ——
   包括不自己判断「材料够不够」、不自己算「是否已购买」。
2. **动作后必须重发全量包**，而不是客户端本地乐观更新。即使操作成功，
   也等服务端回包再改显示 —— 否则服务端拒绝时客户端会显示错误状态。
3. **同步触发点**：
   | 事件 | 触发 |
   |---|---|
   | 玩家登录 | `UpgradeTreeSyncSender.onPlayerJoin`（已有） |
   | 升级树重载 | `broadcastAfterPublish`（已有） |
   | 打开终端界面 | 新增：`sendTo(player)`（复用现有方法） |
   | 队列被改动 | **新增**：`addByPlayer` / `removeByPlayer` / `markPendingRemoval` / `confirmRemoval` 之后 |
   | 购买成功（项出队） | 购买路径末尾 |
   | 队列求值结果变化 | **新增**：`tickUpgradeQueue` 发现 `plan` 与上一轮不同时 |

   最后一条是关键的取舍：队列状态每 20 tick 重算一次（材料可能自己到齐），
   若只在「操作时」同步，玩家会看到「缺材料」一直不变，即使材料早就够了。
   做法是**比对 plan 的指纹**（每项 status 的拼接串），变了才发包，避免每 20 tick 刷流量。

---

## 4. 网络包设计

### 4.1 客户端 → 服务端：三个请求包

| 包 | 字段 | 服务端入口 | 副作用 |
|---|---|---|---|
| `QueueAddRequestPayload` | `ResourceLocation nodeId` | `QueueOpsHandler.handleAdd` | 只入队 |
| `QueueRemoveRequestPayload` | `ResourceLocation nodeId` | `QueueOpsHandler.handleRemove` | 出队或标记待移除 |
| `QueueMoveRequestPayload` | `ResourceLocation nodeId`, `int delta`（-1 上移 / +1 下移） | `QueueOpsHandler.handleMove` | 只改顺序 |

**为什么不合并成一个包 + 一个 op 枚举**：三个操作的前置校验与拒绝原因完全不同
（加入要查树里有没有、删除要查活动单、移动要查边界）。合成一个包会让
「op 字段是否与其余字段匹配」变成一个运行期校验，而分成三个包由类型系统保证。

**必须带服务端校验**（用户裁决：玩家只能操作自己有权限访问的核心）：

复用 `CoreAccessService.resolve(player)` 的五重校验 —— 它已经在用：
1. 玩家有绑定记录（开过界面）
2. 绑定维度与玩家当前维度一致
3. 核心仍存在且类型正确
4. 终端仍连到该核心
5. 核心未处于移除中

**绝不接受客户端传坐标**（现有纪律，`CoreAccessService` 类注释已写明）。

### 4.2 `QueueAddRequestPayload` 的服务端处理

```
① CoreAccessService.resolve(player) → 核心 或 拒绝原因
② 节点存在性：ServerUpgradeAccess.node(nodeId) 非空，否则拒（复用命令层的校验）
③ queue.addByPlayer(nodeId, player.getUUID(), currentOwnerId)
   ← ownerAtEnqueue 必须记当前所有者（第一阶段裁决）
④ 若 addByPlayer 返回 false（已在队列）→ 回一个「已在队列」提示，不算错误
⑤ markQueueChanged() + 重发同步包
```

**不碰 `Payments`、不碰 `tryUpgrade`** —— 这是「加入队列不扣材料」的实现点。

### 4.3 `QueueRemoveRequestPayload` 的服务端处理

```
① CoreAccessService.resolve
② activeTicketFor(nodeId)  → 有活动单？
   是 → markPendingRemoval + 提示「合成中，已标记待移除」
   否 → removeByPlayer  → 真删 + 记拒绝名单（自动研究不再加回）
③ markQueueChanged() + 重发同步包
```

这段逻辑与 `/voidcore queue remove` 命令**完全一致**，所以抽成一个共享方法
`PowerCoreBlockEntity.removeFromQueueByPlayer(nodeId)`，命令与网络包都调它 ——
两处各写一遍必然漂移。

### 4.4 `QueueMoveRequestPayload` 的服务端处理

**这是本方案唯一需要动队列数据结构的地方。**

现状：`UpgradeQueue` 的 `sequence` 由 `add` 单调分配，`entries()` 按它排序。
**没有重排能力**。

新增 `UpgradeQueue#move(String nodeId, int delta)`：

```java
public boolean move(String nodeId, int delta)
```

实现方式：取出有序列表 → 找到目标下标 → 与相邻项**交换 sequence 值**。

**为什么交换 `sequence` 而不是新增一个 `order` 字段**：
- 新增字段会让「哪个才是排序权威」变成两份真相；
- 交换 sequence 保持「排序键唯一」这条不变量；
- **代价**：`sequence` 不再是「入队时刻」的严格证据。可接受 —— 它的既定用途是
  「谁的意图在前」，玩家手动移动后那个新顺序**就是**他的意图。
  `QueueEntry` 的注释需要同步更新（现在写的是「全局单调递增的入队序号」）。

**为什么不用拖拽代替上移/下移**：拖拽需要逐帧鼠标追踪 + 命中测试 + 插入位置指示线，
在 `Screen` 里是一大块自定义代码；上移/下移是两个按钮、语义清晰、且不涉及
「拖到一半松手在界面外」这类边界。**第一版用按钮，拖拽留作后续优化。**

**活动任务保护（用户裁决：调整顺序不能破坏活动合成任务的生命周期）**：

- **允许**移动一个正在合成的项 —— 移动只改 `sequence`，不碰 `CraftTicket`。
  合成单是通过 `nodeId` 与队列项关联的，`nodeId` 不变则关联不变。
- **禁止**移动正在 `pendingRemoval` 的项 —— 它已经要被删了，移动它没有意义，
  且会让「玩家以为还能操作它」。
- 移动后 planner 下一轮会按新顺序重新求值；若活动槽仍被占，动作仍是 `Wait`，
  **不会**因为顺序变了就重复提交（`③-2` 分支保证）。

### 4.5 服务端 → 客户端：复用现有包

不新增下行包，只在 `UpgradeTreeSyncPayload` 里加字段（§3.2）。

---

## 5. 需要新增 / 修改的文件清单

### 新增

| 文件 | 行数估计 | 职责 |
|---|---|---|
| `upgrade/net/QueueAddRequestPayload.java` | ~90 | 加入队列请求 |
| `upgrade/net/QueueRemoveRequestPayload.java` | ~90 | 移除队列请求 |
| `upgrade/net/QueueMoveRequestPayload.java` | ~100 | 移动队列请求 |
| `upgrade/net/QueueOpsHandler.java` | ~220 | 三个请求的统一服务端处理 |
| `upgrade/net/QueueItemWire.java` | ~80 | 队列项线格式 |
| `client/QueuePanel.java` | ~340 | 右侧队列面板渲染 + 命中测试 |

### 修改

| 文件 | 改动 | 风险 |
|---|---|---|
| `upgrade/net/UpgradeTreeSyncPayload.java` | 加 3 个字段、`PROTOCOL_VERSION` 3→4、加 `QueueItemWire` 的 codec | **中**：线格式变更，需同步改大小预算测试 |
| `upgrade/net/UpgradeTreeSyncSender.java` | 构造 payload 时填队列数据 | 低 |
| `upgrade/queue/UpgradeQueue.java` | 新增 `move(nodeId, delta)` | 中：动核心数据结构 |
| `upgrade/queue/QueueEntry.java` | 更新 `sequence` 的语义注释 | 低 |
| `client/UpgradeTreeScreen.java` | 布局分栏、按钮栏、委托 `QueuePanel`、点击处理 | **高**：1280 行的现有文件 |
| `blockentity/PowerCoreBlockEntity.java` | 抽取 `removeFromQueueByPlayer`；队列变化时触发同步 | 中 |
| `command/VoidCoreCommands.java` | `removeFromQueue` 改为调共享方法 | 低 |
| `VoidCore.java` | 在 `modEventBus` 上加一行 `addListener(QueueOpsHandler::registerPayloads)` | 低 |

**注意**：项目里**没有**一个集中的 payload 注册表（`registry/` 下只有方块/物品/菜单）。
每个包族自己暴露 `static void registerPayloads(RegisterPayloadHandlersEvent)`，
由 `VoidCore:64,70` 逐个 `addListener`。新包必须照这个模式，不要另造一个注册中心。

---

## 6. AE 风格的具体落点

用户要求「所有的 GUI 都要类 AE 风格」。本方案全部用 `VoidPalette`，**零新增美术资源**：

| 元素 | 用哪个配方 |
|---|---|
| 队列面板底板 | `VoidPalette.drawPanel(...)` |
| 每个队列项的底 | `VoidPalette.drawSlot(...)`（复用物品格配方，高度按内容拉伸需新增 `drawSlotTall`） |
| 状态徽章 | `VoidPalette` 的 7 色离散档位（§2.3 表） |
| 按钮（加入队列 / 立即购买） | `drawSlot` 底 + 居中文字；hover 时底换成 `HIGHLIGHT` |
| 上下移箭头 | 用 `fill` 画 3×5 的三角形（纯像素，符合 07「无渐变、整数矩形」铁律） |

**红线（`VoidPalette` 类注释已写明）**：本方案之外不允许出现任何颜色字面量；
不允许渐变；不允许发明第 9 色。

需要新增的绘制配方只有一个：`drawSlotTall(g, left, top, height)` ——
现有 `drawSlot` 固定 16×15 填充，队列项需要更高的行。实现必须严格遵循
「高光跨 18、内凹/填充跨 16、上沿 top-1」这三条既有比值。

---

## 7. 明确不做（本方案范围外）

| 不做 | 原因 |
|---|---|
| 打开 `SUBMIT_GATE_OPEN` | 需单独评审（产物接收 / 部分插入 / 离线恢复三类验证未过） |
| 替换 `AUTO_RESEARCH_NODE_ID` 锚点 | 需动 `upgrade_node/*.json` 与 `gen_tree.py`，未授权 |
| 拖拽排序 | 第一版用按钮，拖拽留作优化 |
| 自动研究开关的 GUI | 它现在是升级节点（`ae_extract`），等节点替换后再做 |
| 队列容量上限的 GUI 配置 | 现在固定 8（`AutoResearch.DEFAULT_MAX_QUEUE_SIZE`） |

---

## 8. 实施顺序建议（分三个可独立验收的切片）

| 切片 | 内容 | 验收标准 |
|---|---|---|
| **A** | `UpgradeQueue#move` + 单元测试 | 交换 sequence、边界、pendingRemoval 拒绝、活动项可移动 |
| **B** | 三个请求包 + `QueueOpsHandler` + 同步包扩展 | 服务端受理性测试；`PROTOCOL_VERSION` 升级；大小预算测试通过 |
| **C** | `QueuePanel` 渲染 + `UpgradeTreeScreen` 接线 | 实机可看、可点、可移 |

**A 可以纯逻辑测试，B 的服务端处理也可以（CoreAccessService 之外的部分），
C 只能实机验证。** 建议按此顺序，每个切片完成即跑全量 build。

---

## 9. 待审查的开放问题

1. **同步触发频率**：§3.4 提议「plan 指纹变化才发包」。是否接受这个折中？
   替代方案是固定每 20 tick 无脑发包（简单但持续占流量）。
2. **移动语义**：交换 `sequence` 会让它不再是「入队时刻」的证据（§4.4）。
   若您认为「入队时刻」必须可追溯，则需新增独立字段，代价是两份排序真相。
3. **队列上限的可视化**：现在 8 项满了之后自动研究静默停止。
   面板上是否要显示「已达上限，自动研究暂停」？（建议显示，否则玩家不知道自己被限了）
4. **`drawSlotTall` 是否要抽成独立配方**，还是给 `drawSlot` 加一个高度参数？
   （抽独立方法能保住现有 37 个槽位调用点不动。）

---

## 11. 实施记录（2026-12-02）

本节记录**实际落地时**与上面设计的差异、关键决策与验收状态。
上面的 §1–§9 保留为设计意图，本节是事实。

### 11.1 落地清单

| 层 | 文件 | 说明 |
|---|---|---|
| 状态 | `upgrade/queue/UpgradeQueue.java` | 纯 JDK，`sequence` 排序键 + `autoResearchPaused` |
| 编解码 | `upgrade/queue/UpgradeQueueCodec.java` | NBT，`K_AUTO_PAUSED` 随队列同存 |
| 指纹 | `upgrade/queue/QueueFingerprint.java` | 决定「要不要发包」，纯 JDK |
| 自动研究 | `upgrade/queue/AutoResearch.java` | 候选排序：era → layer → id |
| 客户端态 | `upgrade/client/ClientQueueState.java` | 不可变快照，`AtomicReference` 发布 |
| 几何 | `upgrade/client/QueuePanelGeometry.java` | **纯 JDK**，因此可在零 MC 测试源集单测 |
| 渲染 | `client/QueuePanel.java` | 抽屉绘制 + 命中测试 |
| 协议 | `upgrade/net/QueueItemWire.java` | 手写 codec（`StreamCodec.composite` 最多 6 组，本类 9 字段） |
| 协议 | `upgrade/net/QueueAdd/Remove/Move/AutoResumeRequestPayload.java` | 四个请求包，`PROTOCOL_VERSION = "1"` |
| 协议 | `upgrade/net/QueueOpsHandler.java` | 四个 `playToServer` 注册 |
| 接入 | `upgrade/net/UpgradeTreeSyncPayload.java` | `PROTOCOL_VERSION = "6"`，队列段 + `autoResearchPaused` |
| 命令 | `command/VoidCoreCommands.java` | `queue inspect/clear/move/pause/autoresume`，OP-only |

### 11.2 三个与设计不同的决定

**① 抽屉而不是右侧一栏。** 见顶部警告。面板上限定死 420px，切两栏后树画布不足 200px，
而树有 143 个节点。抽屉高度夹到面板高度的一半（`QueuePanelGeometry`），
折叠时只留标题栏 —— 玩家始终知道队列功能存在。

**② `QueuePanelGeometry` 独立成一个类，不是 `QueuePanel` 的私有方法。**
原因：`QueuePanel` 继承 MC 的 `Screen` 侧类型，无法进零 MC 测试源集。
把「高度 / 可见行数 / 按钮矩形」这些纯数值抽出来，才让 21 个几何测试跑得起来
（`heightCappedBeyondVisibleRows` 曾因此抓出一个真 bug：判据用了
`itemCount > MAX_VISIBLE_ROWS` 而不是 `itemCount > rows`）。

**③ `QueueItemWire` 手写 codec。** `StreamCodec.composite` 最多 6 个字段组，
本类有 9 个字段，用它会编译失败。手写后大小可精确预算，进了同步包字节预算测试。

### 11.3 恢复按钮：只做恢复，什么都不顺手清

用户裁决原文约束（逐条都有测试钉住，见 `AutoResearchResumeTest`）：

| 约束 | 测试 |
|---|---|
| 恢复不清空队列项 | ✅ |
| 恢复不清空拒绝名单（`playerRejected`） | ✅ |
| 恢复不重排（`sequence` 逐项比对） | ✅ |
| 恢复不解除待移除标记 | ✅ |
| 客户端只发请求，不自行改暂停状态 | ✅ |
| 服务端复用 `resumeAutoResearch()`，不复制一份 | ✅ |

「恢复」看着只有一行 `setAutoResearchPaused(false)`，但它还有两个必须一起做的收尾：
**标脏**（让暂停标志落盘）与**重发同步**（让 ⏸ 消失）。三件事分散在命令层与网络层
各写一遍，迟早出现「命令恢复后面板还显示暂停」。所以抽成
`PowerCoreBlockEntity#resumeAutoResearch(player)`，两处都调它。返回 `boolean`
区分「真的恢复了」与「本来就运行中」——不返回 `void`，因为玩家点了按钮却什么都不发生、
且没有提示，会让他怀疑按钮坏了。

### 11.4 验收状态（四栏必须分开读）

| 栏 | 状态 |
|---|---|
| 源码核验 | ✅ 全部落地，隔离检查 `scanned=229 violations=0` |
| 自动化测试 | ✅ **897 项全绿**（队列相关 ~150 项） |
| 构建 | ✅ `BUILD SUCCESSFUL`，jar 0.55 MB |
| **实机验证** | ❌ **零次**。四个请求包的真实往返、抽屉点击命中精度、中英文案宽度下的按钮矩形，全部未在游戏里看过 |

### 11.5 仍未做

| 项 | 说明 |
|---|---|
| `QueueExecutor` 的 `Craft` 分支 | **只记日志，不提交**。`SUBMIT_GATE_OPEN = false`，整条链路最后一步是空的 |
| `cpuCoolingDown()` | 恒返回 `false`，开门禁时必须实现 |
| 队列上限满时的提示 | §9 问题 3 未采纳，现在静默停止 |
| 实机验证 | 见 §11.4 |

### 11.6 §9 开放问题的裁决结果

| # | 问题 | 结果 |
|---|---|---|
| 1 | 同步触发频率 | **采纳指纹方案**。`QueueFingerprint` 覆盖 items/action/reason/limit/autoPaused —— 任何一项变了才发包。**`queue clear` 必须改变指纹**，否则面板永远不更新（已修） |
| 2 | 移动语义 | **接受**。「入队时刻」不再是语义，`sequence` 改成「当前排序键」。不新增字段，避免两份排序真相 |
| 3 | 上限可视化 | **未采纳**（静默停止） |
| 4 | `drawSlotTall` | 抽出为独立配方，37 个既有调用点未动 |
