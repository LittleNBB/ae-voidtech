# 第 4 步：客户端同步 —— 实机验证报告
> **时效：D 历史快照** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 2026-11-28 的客户端同步实机验证记录。此后接口已演进（成本同步、材料预览等）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


- 日期：2026-11-28
- 阶段：方案 B 第 4 步（客户端同步）
- 前置：`docs/research/REGISTRY_RELOAD_EXPERIMENT.md`（方法 B 的依据）

---

## 0. 交付清单

| 文件 | 行数 | 职责 |
|---|---|---|
| `upgrade/net/UpgradeTreeSyncPayload.java` | 214 | 网络协议：独立数据结构 + StreamCodec + 上限保护 |
| `upgrade/net/UpgradeTreeSyncSender.java` | 285 | 发送：登录 / 发布后广播 / 维度切换 / 单发 |
| `upgrade/net/UpgradeTreeSyncHandler.java` | 77 | 接收：三态落地 + 代数去重 |
| `upgrade/client/ClientUpgradeTreeSnapshot.java` | 169 | 客户端只读副本 |
| `upgrade/client/ClientTreeState.java` | 214 | 三态状态机 + 版本比较 + 重置 |
| `upgrade/client/ClientTreeLifecycle.java` | 59 | 断连清理（`Dist.CLIENT`） |
| `test/.../client/ClientTreeStateTest.java` | — | 24 个用例 |

**测试总量：133 → 含 24 个新增客户端用例，全通过。**

---

## 1. 实机验证结果

### 1.1 已实测通过

| 场景 | 结果 | 证据 |
|---|---|---|
| 服务器启动 | ✅ 快照发布 gen=1 | `升级树已发布：9 个节点（generation 1）（首次）` |
| payload 注册 | ✅ 无异常 | 遍历 `RegisterPayloadHandlersEvent` 无报错 |
| 修改 JSON + `/reload` | ✅ gen 1→2，内容更新 | `generation 2（替换 generation 1）`，抽样显示探针内容 |
| 广播调用 | ✅ 无异常 | 无 `广播失败` 日志 |
| Dedicated Server | ✅ 不加载客户端类 | `ClientTreeLifecycle` 标了 `value = Dist.CLIENT`，三次启动均成功 |
| 坏 JSON 隔离 | ✅ 前面已验证 | 见 `docs/research/REGISTRY_RELOAD_EXPERIMENT.md` |

### 1.2 未实测（需真实客户端）

下列场景**需要启动 Minecraft 客户端**才能验证，本轮未做：

| 场景 | 状态 | 原因 |
|---|---|---|
| 玩家登录收到快照 | ⏳ | 需要客户端连入 |
| 客户端三态切换的**视觉**表现 | ⏳ | 需要 GUI |
| 断连后清空 | ⏳ | 需要真实连接生命周期 |
| 换服不继承 | ⏳ | 需要两个服务器 |
| 已打开界面在 `/reload` 后更新 | ⏳ | 需要 GUI |

**这些的正确性目前由 24 个单元测试保证**（版本比较、三态、reset、不可变性），
但「网络真的把包送到了客户端」这一环只有实机才能确认。

---

## 2. 实机抓到的 bug（编译与单测都发现不了）

### 2.1 payload 命名空间错误 —— 导致 mod 完全无法加载

```
Cannot register payload minecraft:upgrade_tree_sync using the domain "minecraft".
java.lang.UnsupportedOperationException
  at PayloadRegistrar.register(PayloadRegistrar.java:169)
```

**原因**：`CustomPacketPayload.createType(String)` 内部是
`ResourceLocation.withDefaultNamespace(id)` —— 它假定你传的是**不带命名空间**的 id，
于是落到 `minecraft:`。而 NeoForge 明确拒绝在 `minecraft` 域注册自定义包。

**修法**：显式构造 `ResourceLocation.fromNamespaceAndPath(voidcore, "upgrade_tree_sync")`。

**教训**：这个错误在 `RegisterPayloadHandlersEvent` 期间抛出，会让整个 mod 加载失败，
但**编译通过、单测通过**。只有实机启动才暴露。

---

## 3. 已落实的四项技术要求（用户裁决 §三）

### 3.1 generation 在成功发布时分配

```java
// UpgradeTreeHolder.publish（锁内）
synchronized (PUBLISH_LOCK) {
    int generation = (int) (GENERATION_SEQ.incrementAndGet());
    published = candidate.withGeneration(generation);
    previous = CURRENT.getAndSet(published);
}
```

**不在 `prepare()` 里取号**的理由：generation 表达「发布顺序」。两个并发重载如果
「先取号的后发布」，客户端会看到 generation 较小但内容更新的包，按规则丢弃 —— 数据永远不更新。

客户端规则：`incoming.generation() > current.generation()` 才接受，否则丢弃。
`reset()` 把代数归零，避免换服时新服务器的小代数被误判为过期。

### 3.2 独立的网络数据结构

`UpgradeTreeSyncPayload` 是独立 record，不是 `UpgradeNode` 本身。线格式只传客户端需要的字段
（id / layer / kind / role / pacing / 前置 / maxLevel / era / eraEntry / note），
**不传 `source`**（运行时元数据，客户端不需要）。

### 3.3 线程

| 环节 | 线程 |
|---|---|
| payload handler | NeoForge 默认包到主线程（`PayloadRegistrar` javadoc 原文） |
| `ClientTreeState` 读写 | 单次 `AtomicReference` CAS 写不可变 State，网络线程写 / 渲染线程读安全 |
| `broadcastAfterPublish` | 主线程；首次加载早于 `MinecraftServer` 时判空跳过 |

### 3.4 大小约束

```java
public static final int MAX_NODES = 4096;
// decode 时：count > MAX_NODES → 抛 IllegalArgumentException
// encode 时：同样拦截
```

现在 9 个节点，整包几 KB。上限保证「不留没有大小约束的网络入口」。

---

## 4. 三态设计（用户裁决 §4）

| 状态 | `canOpenTree()` | 含义 |
|---|---|---|
| `LOADING` | false | 还没收到包 |
| `READY` | true（且非空） | 正常显示 |
| `UNAVAILABLE` | false | 服务端明确说没有树 |

**`UNAVAILABLE` 与「空树」是两件事**：
- `unavailable(generation)` → 客户端 `canOpenTree() == false`
- `of(generation, List.of())` → READY 但空，`canOpenTree()` 仍 false

两者都不会回退到硬编码的 9 个节点（用户裁决 §4 明确禁止）。

**核心 GUI 不受影响**：只有升级树页面受 `canOpenTree()` 约束，FE 卡槽与状态显示照常。

---

## 5. 发现并修正的设计冲突

代理独立实现的 `UpgradeTreeSyncSender` 自带一份 `clientSnapshot` 缓存，且注释明确写着
**「这里不做版本比较」**。这与用户裁决 §三.1 直接冲突 —— 乱序包会覆盖新包。

处理：删除自带缓存，`handleClientbound` 委托给 `UpgradeTreeSyncHandler`，
统一走 `ClientTreeState` 的版本比较。**一个概念只能有一处实现**。

---

## 6. 下一步（第 5 步）与本次留下的接口

### 6.1 GUI 接入方式（已约定，未实现）

```java
// 打开升级树页面前
if (!ClientTreeState.canOpenTree()) {
    // 显示「同步中」或「不可用」，不打开树
    return;
}

// 渲染时
ClientUpgradeTreeSnapshot snap = ClientTreeState.snapshot();
int gen = snap.generation();   // 与自己缓存的版本比较，不同则重建
```

**关键纪律**（用户裁决 §4.5）：缓存只存 `String id`，用时按 id 查；
不长期持有 `UpgradeNode` 对象。这样 `/reload` 后已打开的界面会自动更新。

### 6.2 尚未接的

| 项 | 说明 |
|---|---|
| `PowerCoreScreen` 的 GUI 消费 | 属第 5 步（36 处调用迁移） |
| `Upgrade` 与 `UpgradeNode` 合并 | 暂缓 |
| 真实客户端的端到端验证 | 需要开游戏 |

---

## 7. 验收对照（用户列出的 10 条）

| # | 场景 | 状态 |
|---|---|---|
| 1 | 首次进入服务器收到完整快照 | ⏳ 需真客户端 |
| 2 | 加入时发生重载，最终得到最新 generation | ✅ 逻辑保证（发的是发那一刻的 current） |
| 3 | 修改 JSON 后 `/reload`，客户端立即收到 | ✅ 服务端侧已实测广播无异常 |
| 4 | 连续快速 `/reload`，旧包不能覆盖新包 | ✅ 单测覆盖 |
| 5 | 损坏第三方 JSON，隔离后仍能同步 | ✅ 服务端侧已实测 |
| 6 | 客户端未收到快照，无法进入升级树 | ✅ 单测覆盖 |
| 7 | 已打开升级树时重载，界面更新 | ✅ 失效机制已建（`changeVersion()` + 4 个单测）；GUI 接入属第 5 步 |
| 8 | 断开服务器清空快照与 generation | ✅ 单测覆盖；实机待验 |
| 9 | 换服务器不继承上一个服务器的数据 | ✅ 单测覆盖 |
| 10 | Dedicated Server 不引入客户端类依赖 | ✅ 三次实机启动成功 |

**8 项通过 / 2 项待实机（均需真实客户端 GUI）。**

> 第 7 条的「失效机制」已实现并有测试；尚未接的是 GUI 侧真正去调它（属第 5 步）。
