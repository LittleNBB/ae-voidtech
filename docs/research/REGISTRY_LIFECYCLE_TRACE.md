# RegistryAccess 生命周期源码追踪报告
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-11-28
- 源码基线：`neoforge-21.1.249-sources.jar` + MC 1.21.1（NeoForm 20240808.144430）
- 方法：**先读官方源码**（按约定顺序，未使用反编译）
- 本报告**不改任何生产代码**，只给证据与结论

---

## 0. 先纠正一个我之前的误判

我在上一轮说「网络 Codec 配错了，应该传 `STREAM_CODEC`」——**这是错的**。

`DataPackRegistryEvent.NewRegistry` 源码原文：

```java
public <T> void dataPackRegistry(ResourceKey<Registry<T>> registryKey, Codec<T> codec,
                                 @Nullable Codec<T> networkCodec)

@param networkCodec the codec to be used for syncing loaded data to clients.
                    If {@code networkCodec} is null, data will not be synced,
                    and clients are not required to have this registry...
```

**第三个参数类型就是 `Codec<T>`**，传 `CODEC` 正是「开启同步」的正确写法；传 `null` 才是不同步。

当前代码 `event.dataPackRegistry(REGISTRY_KEY, CODEC, CODEC)` **没有配置错误**。
`STREAM_CODEC` 确实是另一条路径（`StreamCodec` 接口），但 datapack registry 的同步不走它。

> 教训：上一轮我根据「函数名像网络」就下了结论，没有读签名。这次先读源码。

---

## 1. 五个必答问题

### Q1. `ServerLevel.registryAccess()` 在 `/reload` 前后是否仍然有效？

**答：仍然有效，但指向的是「旧的」那一份 —— 它不会因为 `/reload` 而更新。**

证据链：

```java
// MinecraftServer.java:213
private final LayeredRegistryAccess<RegistryLayer> registries;   // ← final

// MinecraftServer.java:1947
public RegistryAccess.Frozen registryAccess() {
    return this.registries.compositeAccess();
}
```

`registries` 是 **`private final`**，`registryAccess()` 永远返回它的 composite view。

而 `MinecraftServer.reloadResources()`（`:1477-1525`）的完整实现里：

| 行 | 做了什么 | 是否动 `this.registries` |
|---|---|---|
| 1485-1493 | `ReloadableServerResources.loadResources(..., this.registries, ...)` | 只**读**它 |
| 1499 | `new MinecraftServer.ReloadableResources(resourceManager, managers)` | ❌ 不含 registry |
| 1504-1505 | `this.resources.close(); this.resources = p_335203_;` | ❌ 换的是 `resources` |
| 1511 | `this.resources.managers.updateRegistryTags()` | ❌ 更新 tag |
| 1513 | `this.getPlayerList().reloadResources()` | ❌ 玩家列表 |
| 1514 | `this.functionManager.replaceLibrary(...)` | ❌ 函数库 |
| 1515 | `this.structureTemplateManager.onResourceManagerReload(...)` | ❌ 结构模板 |

**整个方法没有一行写 `this.registries`。**

> ⚠️ 但别急着下「`/reload` 完全不重载 registry」的结论 —— 见 Q2 的对照。

### Q2. `MinecraftServer.registryAccess()` 是否始终反映当前版本？

**答：是的，但它用的是 `this.registries` —— 而 datapack registry 的重载发生在
`ReloadableServerRegistries.reload` 里，结果被放进了 `ReloadableServerResources`，
**没有回写 `MinecraftServer.registries`**。**

两条路径的对照：

```
路径 A（server 自己的 registries）：
  MinecraftServer.registries (final)
      ↓ compositeAccess()
  MinecraftServer.registryAccess()
      ↓ 被 ServerLevel 持有
  ServerLevel.registryAccess()
  状态：/reload 后**不更新**

路径 B（本次重载新建的 registries）：
  ReloadableServerRegistries.reload(this.registries, resourceManager, executor)
      ↓ 返回**新的** LayeredRegistryAccess
  ReloadableServerResources.loadResources()
      ↓ :111  p_335211_.compositeAccess()
  new ReloadableServerResources(newAccess, ...)
      ↓ :114
  EventHooks.onResourceReload(resources, newAccess)
      ↓ :819
  new AddReloadListenerEvent(serverResources, newAccess)
  状态：**本次重载的新数据，只在这里可见**
```

**关键源码**：

```java
// ReloadableServerResources.java:98-114
public static CompletableFuture<ReloadableServerResources> loadResources(
        ResourceManager p_248588_,
        LayeredRegistryAccess<RegistryLayer> p_335667_,   // ← 旧的传进来
        ...) {
    return ReloadableServerRegistries.reload(p_335667_, p_248588_, p_249136_)  // ← 出新的一份
        .thenCompose(p_335211_ -> {
            ReloadableServerResources reloadableserverresources = new ReloadableServerResources(
                p_335211_.compositeAccess(), ...);          // ← 用新的
            ...
            listeners.addAll(net.neoforged.neoforge.event.EventHooks.onResourceReload(
                reloadableserverresources, p_335211_.compositeAccess()));  // ← 新的一并传出去
```

### Q3. `AddReloadListenerEvent` 提供的 `RegistryAccess` 能否直接用于构建候选快照？

**答：能，而且它正是唯一正确的来源。**

```java
// EventHooks.java:818-821
public static List<PreparableReloadListener> onResourceReload(
        ReloadableServerResources serverResources, RegistryAccess registryAccess) {
    AddReloadListenerEvent event = new AddReloadListenerEvent(serverResources, registryAccess);
    NeoForge.EVENT_BUS.post(event);
    return event.getListeners();
}
```

事件源码：

```java
// AddReloadListenerEvent.java
private final RegistryAccess registryAccess;

/** @return The RegistryAccess context for the currently active reload. */
public RegistryAccess getRegistryAccess() {
    return registryAccess;
}
```

**注释原文就是「for the currently active reload」** —— 这正是我们需要的语义：
它对应**这一次**重载产生的新数据。

> ⚠️ **重要限制**：这个 `RegistryAccess` 只在**事件触发时**有效，
> 事件分发结束后没有对外暴露的持有者（它存在 `ReloadableServerResources`
> 的 `fullRegistryHolder` 里，但那个对象是 `private final` 字段，
> 要通过 `fullRegistries()` 取）。

### Q4. 如果新快照校验失败，如何不影响上一份有效快照？

**答：靠「先构建候选、校验通过才替换」的双缓冲，不靠框架提供什么。**

框架层面**没有任何保护**：`ReloadableServerResources` 是每次重载新 `new` 的，
旧的被 `this.resources.close()` 丢弃（`:1504`）。datapack registry 里坏掉的 JSON
走 `RegistryDataLoader` 自己的错误处理（打日志、跳过该元素），**不会回滚**。

所以我们**必须自己实现**：

```
重载开始
    ↓
候选 = 从 event.getRegistryAccess() 读出节点
    ↓
validate(候选)
    ├─ 通过 → 原子替换 currentSnapshot = 候选
    └─ 失败 → 保持 currentSnapshot 不变（旧快照继续服务）
```

**这是本项目自己的责任，不能指望 MC。**

### Q5. 最终应该在哪个阶段原子发布新快照？

**答：在 reload listener 的 `apply()` 阶段，而不是 `prepare()`。**

依据 `SimplePreparableReloadListener` 生命周期：

```
prepare(ResourceManager, ProfilerFiller)   ← 后台线程，可并行，只读不写
        ↓ 所有 listener 的 prepare 都完成后
apply(结果, ResourceManager, ProfilerFiller)  ← 主线程，独占
```

**`apply()` 才是安全发布点**：
- 它在所有 `prepare` 完成后调用（此时数据已就绪）
- 它在主线程执行（替换引用无需锁）

我们的 `UpgradeNodeSelfCheck` 目前正是这个形状（`prepare` 解析 → `apply` 打日志），
**改造时把 `apply` 里的「打日志」换成「校验 + 原子替换快照」即可。**

> ⚠️ 但有一个新问题：`prepare()` 拿不到 `event.getRegistryAccess()`。
> 事件只在 listener **创建时**给一次 `RegistryAccess`，而 `prepare` 是之后才调用的。
> 所以需要：
> 1. 在 `AddReloadListenerEvent` 里**捕获** `getRegistryAccess()` 存到 listener 字段
> 2. `prepare()` 里用它读节点
>
> **这一点很关键，是当前 `UpgradeNodeSelfCheck` 没做的**（它用 `ResourceManager`
> 自己扫文件，绕过了 registry）。改造时两种做法都行，但走 registry 更准确
> （registry 里是**合并了所有数据包并经过 MC 自己解析**的结果）。

---

## 2. 关键源码摘录（可复核）

| 文件 | 行 | 内容 |
|---|---|---|
| `MinecraftServer.java` | 213 | `private final LayeredRegistryAccess<RegistryLayer> registries;` |
| `MinecraftServer.java` | 1947-1949 | `registryAccess()` → `this.registries.compositeAccess()` |
| `MinecraftServer.java` | 1477-1525 | `reloadResources()` **全文不写 `this.registries`** |
| `MinecraftServer.java` | 1504-1505 | `this.resources.close(); this.resources = new;` |
| `ReloadableServerResources.java` | 98-114 | `loadResources` → `ReloadableServerRegistries.reload(...)` → **新 access** |
| `ReloadableServerResources.java` | 35 | `private final ReloadableServerRegistries.Holder fullRegistryHolder;` |
| `ReloadableServerResources.java` | 60-62 | `fullRegistries()` 可取得 holder |
| `ReloadableServerResources.java` | 114 | `EventHooks.onResourceReload(resources, newAccess)` |
| `EventHooks.java` | 818-821 | `new AddReloadListenerEvent(serverResources, registryAccess)` |
| `AddReloadListenerEvent.java` | — | `getRegistryAccess()` = 「currently active reload」 |
| `ReloadableServerRegistries.java` | 45 | `reload(...)` 返回 `LayeredRegistryAccess` |

---

## 3. 结论与方案影响

### 3.1 直接结论

| 问题 | 答案 |
|---|---|
| `ServerLevel.registryAccess()` 重载后有效吗 | 有效，但**是旧的** |
| `MinecraftServer.registryAccess()` 反映当前版本吗 | 是它自己那一份，**但 `/reload` 不更新它** |
| `AddReloadListenerEvent` 的 access 能用吗 | **能，且是唯一正确来源**（当前重载的新数据） |
| 校验失败如何不影响旧快照 | **自己做双缓冲**，框架不提供回滚 |
| 何时原子发布 | reload listener 的 **`apply()`** 阶段 |

### 3.2 这对「服务端 Access 存哪」意味着什么

**不能简单地「从 `ServerLevel.registryAccess()` 取」** —— 那会拿到重载前的旧树。

正确的做法是在 `AddReloadListenerEvent` 触发时：

```
① 捕获 event.getRegistryAccess()（本次重载的新 registry）
② 从中读出全部 UpgradeNode
③ 校验
④ 通过 → 构建 Snapshot → 发布到「当前 access」的持有者
```

### 3.3 关于存储位置（对应你的裁决 ②）

你说「不批准直接冻结单例 + ServerStoppedEvent 清理」，我先给出**事实**，不做决定：

| 候选来源 | 能否拿到重载后的新 registry | 备注 |
|---|---|---|
| `ServerLevel.registryAccess()` | ❌ **旧的** | 本次报告已证 |
| `MinecraftServer.registryAccess()` | ❌ **旧的**（`registries` 是 final，reload 不写回） | 同上 |
| `AddReloadListenerEvent.getRegistryAccess()` | ✅ **新的** | **唯一正确来源** |
| `ReloadableServerResources.fullRegistries().get()` | ✅ 新的 | 但要先拿到 `ReloadableServerResources` |

**所以 `Access` 的「当前快照」只能在 reload 流程里被更新** ——
这就把「存哪」的问题简化成了：「谁来接收 reload 事件并发布」。

### 3.4 一个必须在实施前验证的疑点

本报告证明了 `MinecraftServer.registries` 不被 `/reload` 更新。
但**还有一个问题没回答**：

> 如果 `/reload` 不更新 `MinecraftServer.registries`，那么 MC 自己怎么让
> **recipe / loot table / advancement**（它们也在 datapack 里）生效？

答案是它们**不在 registry 里**，而在 `ReloadableServerResources` 的
`recipes` / `tagManager` / `advancements` 字段里，通过 `this.resources = new` 整体替换。

**真正在 datapack registry 里的内容（如 `damage_type`、`trim_pattern`、我们的
`voidcore:upgrade_node`）—— 需要确认它们在 `/reload` 后到底更不更新。**

这是**下一个必须验证的点**，因为它直接决定：
- 如果 registry 内容 `/reload` 后确实更新了（在某个我能拿到的 access 里），
  那么按 §3.2 的做法即可；
- 如果 `/reload` **根本不重载 datapack registry**，那「改 JSON 不用重启」这个
  前提本身不成立，方案要重新设计。

---

## 4. 下一步（仍不改代码）

| # | 要验证的 | 方法 |
|---|---|---|
| 1 | datapack registry 内容在 `/reload` 后是否真的更新 | 源码追 `RegistryDataLoader` 的调用点，确认是否被 `ReloadableServerRegistries.reload` 覆盖 |
| 2 | `RegistryDataLoader.load` 对已存在的 registry 是「替换」还是「跳过」 | 读源码 |
| 3 | 客户端 `getConnection().registryAccess()` 是否含 `voidcore:upgrade_node` | 实机 + 日志（临时只读探测） |
| 4 | `ServerStoppedEvent` / 世界退出后快照是否残留 | 实机验证 |

**拿到 1、2 的结果，才能确定 `/reload` 这条路走不走得通。**
