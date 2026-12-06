# Datapack Registry 重载行为：源码 + 实测双重验证报告
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-11-28
- 基线：MC 1.21.1 / NeoForge 21.1.249
- 方法：先读官方源码 → 再用**实机对照实验**验证
- 生产代码：**未改动**（探针代码已全部移除，构建复验通过）

---

## 0. 结论先行

> **`voidcore:upgrade_node` 这类自定义 Datapack Registry 只在「世界加载」时读取，
> `/reload` 不会重新读取它。**

**源码与实测一致，双重确认。**

这直接决定了方案抉择：**用户提出的方案 B（专用 Resource Reload Listener）
是唯一能支持热重载的做法。**

---

## 1. 实测设计（可复现）

### 1.1 方法

1. 在 `run/world/datapacks/zz_probe/` 放一个数据包，覆盖 `bandwidth` 节点的 `note`
2. 在 `UpgradeNodeSelfCheck.apply()` 临时加一行只读探针：
   ```java
   var registry = server.registryAccess().registry(ModUpgradeNodes.REGISTRY_KEY);
   LOGGER.info("[PROBE] registry size={} bandwidth.note={}",
               reg.size(), reg.get(id("bandwidth")).note());
   ```
3. 用 RCON 发 `/reload` 驱动实验
4. 分三个阶段对比

### 1.2 三阶段结果

| 阶段 | 操作 | 注册表读到的 note | 说明 |
|---|---|---|---|
| 启动 | 文件已是 v2 | — | 启动时 apply 拿不到 server 对象 |
| **`/reload`** | 文件已是 **v2** | **v2** | ✅ 世界加载时读的 |
| `/reload` | 文件改成 **v3** | **v2** | ❌ **`/reload` 没更新** |
| **重启** | 文件仍是 v3 | **v3** | ✅ 重启后才读到 v3 |

**关键对照**：第 3 行是决定性的 —— 文件已经是 v3，`/reload` 之后注册表里**仍是 v2**。

### 1.3 实验日志原文

```
[17:24:35] [minecraft/RecipeManager]: Loaded 1784 recipes          ← 配方重载了
[17:24:35] [minecraft/AdvancementTree]: Loaded 1806 advancements   ← 进度重载了
[17:24:35] [de.vo.VoidCore/]: [PROBE] registry size=9 bandwidth.note=PROBE_RELOAD_TEST_v2
                                                                    ↑ 文件已是 v3，注册表还是 v2

[17:26:03] [de.vo.VoidCore/]: [PROBE] registry size=9 bandwidth.note=PROBE_RELOAD_TEST_v3
                                                                    ↑ 重启后才是 v3
```

**同一个 `/reload` 里，recipe/advancement 更新了，我们的 registry 没有。** 这就是分界线。

---

## 2. 源码侧的证据链

### 2.1 自定义 registry 被加入「启动时加载」的列表

```java
// DataPackRegistriesHooks.java:25
private static final List<RegistryDataLoader.RegistryData<?>> DATA_PACK_REGISTRIES
        = new ArrayList<>(RegistryDataLoader.WORLDGEN_REGISTRIES);

// :52-54  ← javadoc 原文
/**
 * {@return An unmodifiable view of the list of datapack registries}.
 * These registries are loaded from per-world datapacks on server startup.
 */
public static List<RegistryDataLoader.RegistryData<?>> getDataPackRegistries() {
    return DATA_PACK_REGISTRIES_VIEW;
}
```

**「on server startup」** 是最直接的证据。

### 2.2 唯一的加载点在世界加载流程里

```java
// WorldLoader.java:34-41
LayeredRegistryAccess<RegistryLayer> layeredregistryaccess = RegistryLayer.createRegistryAccess();
LayeredRegistryAccess<RegistryLayer> layeredregistryaccess1 = loadAndReplaceLayer(
    closeableresourcemanager, layeredregistryaccess, RegistryLayer.WORLDGEN,
    DataPackRegistriesHooks.getDataPackRegistries()      // ← 全仓唯一的读取点
);
```

`WorldLoader.load()` 只在**创建/加载世界**时被调用。

### 2.3 `/reload` 走的是另一条路，且只重载 LootDataType

```java
// ReloadableServerRegistries.java:45-56
public static CompletableFuture<LayeredRegistryAccess<RegistryLayer>> reload(...) {
    RegistryAccess.Frozen registryaccess$frozen = p_335950_.getAccessForLoading(RegistryLayer.RELOADABLE);
    RegistryOps<JsonElement> registryops = ...;
    List<CompletableFuture<WritableRegistry<?>>> list = LootDataType.values()   // ← 只有 LootDataType
        .map(p_335899_ -> scheduleElementParse(...))
        .toList();
    ...
}
```

**`LootDataType.values()` 是唯一的加载对象** —— 即 loot table / advancement 之类。
`DATA_PACK_REGISTRIES`（含我们的 `upgrade_node`）**完全不在其中**。

### 2.4 `MinecraftServer.registries` 是 final，`/reload` 不写它

```java
// MinecraftServer.java:213
private final LayeredRegistryAccess<RegistryLayer> registries;

// :1477-1525 reloadResources() 全文不写 this.registries
```

这与实测完全吻合。

---

## 3. 回答你的五个问题

| # | 问题 | 答案 |
|---|---|---|
| 1 | `ServerLevel.registryAccess()` 重载后有效吗 | 有效，内容是**世界加载时**那一份 |
| 2 | `MinecraftServer.registryAccess()` 反映当前吗 | 是它自己那一份，`/reload` **不更新** |
| 3 | `AddReloadListenerEvent` 的 access 能直接建快照吗 | **能取，但内容是旧的** —— 事件提供的 access 是 `ReloadableServerRegistries.reload` 的产物，而那个方法只重载 LootDataType |
| 4 | 校验失败如何不影响旧快照 | **自己做双缓冲**，框架不提供 |
| 5 | 何时原子发布 | reload listener 的 `apply()`（但要先解决数据来源） |

> ⚠️ 第 3 条是对我上一轮说法的修正：我上次说「事件提供的 access 是唯一正确来源」——
> 那是**只看了 access 的传递链**，没验证**它的 registry 内容是否被重新加载**。
> 实测证明：access 对象是新的，但里面 `upgrade_node` 的数据是旧的。

---

## 4. 顺带回答：单个坏 JSON 会不会拖垮整个 registry？

**会，而且很严重。**

```java
// RegistryDataLoader.java:237-246
try {
    loadElementFromResource(...);
} catch (Exception exception) {
    p_321649_.put(resourcekey, new IllegalStateException(
        "Failed to parse %s from pack %s", ...));
}

// :152-154  ← 上层：只要有一个错误
if (!map.isEmpty()) {
    logErrors(map);
    throw new IllegalStateException("Failed to load registries due to above errors");
}
```

**一个第三方数据包的坏 JSON → 整个 registry 加载抛异常。**

这对我们「一个坏附属包不该拖垮整棵树」的原则是**直接冲突**的。

> 这也给方案 B 增加了一个理由：自定义 loader 可以自己决定「跳过坏文件、保留其余」，
> 而框架的 `RegistryDataLoader` 是「全有或全无」。

---

## 5. 方案抉择

### 5.1 两个方案对照

| | 方案 A：保留 Datapack Registry | 方案 B：专用 Resource Reload Listener |
|---|---|---|
| 热重载 | ❌ 需重启世界 | ✅ `/reload` 生效 |
| 单个坏包 | ❌ **整个 registry 加载失败** | ✅ 可自行隔离 |
| 客户端同步 | ✅ 自动（networkCodec） | ⚠️ 需自己写网络包 |
| 数据包优先级语义 | ✅ 框架提供 | ⚠️ 需自己实现 |
| 代码量 | 已完成 | 需重做加载层 |
| 与项目原则一致性 | ⚠️ 违背「坏包不拖垮」 | ✅ 符合 |

### 5.2 我的判断

**同意你的初步倾向：方案 B 更符合项目目标。** 除了热重载，还有两条硬理由：

1. **坏包隔离**：`RegistryDataLoader` 全有或全无，与我们已定的
   「隔离错误节点、保留其余」（`docs/design/PREREQUISITE_MODEL.md` §7）**根本冲突**。
   用方案 A 就意味着放弃这条原则。
2. **与已有组件天然契合**：`UpgradeTreeValidator` / `Snapshot` / `Evaluator`
   本来就是纯逻辑、自己管理生命周期。方案 B 只是把「数据来源」从 registry
   换成 `ResourceManager`，**四个核心组件一行都不用改**。

### 5.3 方案 B 要自己实现的三件事（不能忘）

| # | 事项 | 难度 |
|---|---|---|
| 1 | 数据包优先级（多个包覆盖同一节点时谁赢） | 中 —— `ResourceManager.listResources` 已按优先级返回，取第一个即可 |
| 2 | 客户端同步（自己写网络包发 Snapshot） | 中 —— 需要 `CustomPacketPayload` + 登录时发送 |
| 3 | 重载失败保留旧快照 | 低 —— 双缓冲 |

> ⚠️ 注意：**不能两套并存**。一旦改用 ResourceManager，就必须**取消
> `ModUpgradeNodes` 的 datapack registry 注册**，否则两个数据源会打架
> （registry 里是旧的、loader 读的是新的）。

---

## 6. 下一步（仍未动生产代码）

建议顺序：

1. **先做决定**：方案 A 还是 B（我建议 B）
2. 若选 B：
   - 删除 `ModUpgradeNodes` 的 registry 注册（或保留键但不再注册内容）
   - 把 `UpgradeNodeSelfCheck` 升级为真正的 loader（prepare 读 + validate + apply 发布）
   - 实现快照的双缓冲与原子替换
   - 补客户端同步
3. 之后再动 `UpgradeTree` 的 36 处调用点

---

## 7. 实验痕迹清理

| 项 | 状态 |
|---|---|
| `run/world/datapacks/zz_probe/` | ✅ 已删除 |
| `UpgradeNodeSelfCheck` 里的 PROBE 代码 | ✅ 已删除 |
| `server.properties` 的 `enable-rcon` | ✅ 已恢复 false |
| 构建 | ✅ BUILD SUCCESSFUL，118 测试全通过 |
| 生产代码改动 | **0** |
