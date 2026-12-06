# UpgradeTree 数据化改造：影响分析与架构方案

> **时效：D 历史快照（方案已实施完毕）** · 分析 2026-11-28 · 复核 2026-12-06
>
> **已过期**：开头「评估完成，未实施」—— 改造**早已全部落地**，UpgradeTree 类本身已删除。
> 现行实现见 `docs/design/UPGRADE_CONTENT_API.md` 与 `STATUS.md` §7.1。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：2026-11-28
- 状态：**评估完成，未实施**
- 裁决依据：用户 2026-11-28 裁决 —— C 作为兼容目标，Snapshot 作为数据核心，明确上下文提供正确快照，**不允许**无区分的全局 `initialize(snapshot)`
- 前置：`docs/design/RULE_COMPONENTS_DESIGN.md`（四组件）、`docs/design/PREREQUISITE_MODEL.md`（前置与隔离）

---

## 0. 结论摘要

| 项 | 结论 |
|---|---|
| 调用点总数 | **36 处**（不是 24），分布 8 个文件 |
| 静态初始化期调用 | **0 处**（Q1 无风险，但有延迟初始化的坑） |
| 能取得上下文 | **34 / 36 能**；2 处不能（需要改造） |
| 长期缓存 `Upgrade` | **1 处**（`PowerCoreScreen.visibleNodes`） |
| 网络 Codec | **⚠️ 配错**：注册时传了 `CODEC` 而非 `STREAM_CODEC`（Q4 发现真问题） |
| 重载失败保留旧快照 | **当前无任何机制**（Q5 待实现） |

**推荐方向**：C（保留 API 形状）+ `UpgradeTreeAccess` 作为快照的持有者与提供者，
由**服务端上下文**创建与替换；不引入任何无上下文的全局可变快照。

---

## 1. 36 处调用点影响表

### 1.1 `blockentity/PowerCoreBlockEntity.java` — 17 处（**服务端运行时**）

| 行 | 所在方法 | 调用的 API | 上下文可得性 | 改造方式 |
|---|---|---|---|---|
| 284 | `tickServer` | `applyEffects(levels, params)` | ✅ BE 自身有 `level` | 加 `access` 参数 |
| 286 | `tickServer` | `levelOf(levels, BANDWIDTH)` | ✅ | 同上 |
| 287 | `tickServer` | `levelOf(levels, OUTPUT)` | ✅ | 同上 |
| 515 | `consumeFromFluid` | `isUnlocked(levels, FLUID_INPUT)` | ✅ | 同上 |
| 549 | `consumeFromChemical` | `isUnlocked(levels, CHEMICAL_INPUT)` | ✅ | 同上 |
| 616 | `extractFromAe` | `isUnlocked(levels, AE_EXTRACT)` | ✅ | 同上 |
| 677 | `throughputPerTick` | `levelOf(levels, BANDWIDTH)` | ✅ | 同上 |
| 997 | `isUnlocked(String)` | `isUnlocked(levels, nodeId)` | ✅ | 同上 |
| 1039 | `isAeExtractUnlocked` | `isUnlocked(levels, AE_EXTRACT)` | ✅ | 同上 |
| 1133 | `getModeName` | **注释里**提到 `all()` | — | 仅注释，无需改 |
| 1141 | `getLevel` | `levelOf(levels, id)` | ✅ | 加 `access` |
| 1157 | `getContactPermille` | **注释里**提到 `idOf` | — | 仅注释 |
| 1170 | `tryUpgrade` | `byId(id)` | ✅ | 加 `access` |
| 1172 | `tryUpgrade` | `isLocked(node)` | ✅ | 同上 |
| 1179 | `tryUpgrade` | `levelOf(levels, node.id())` | ✅ | 同上 |
| 1180 | `tryUpgrade` | `costAt(node, current)` | ✅ | 同上 |
| 1195 | `tryUpgrade` | `idOf(node.id())` | ✅ | 同上 |

**实际调用 15 处**（1133 / 1157 是注释）。

> **成本字段**：`UpgradeEdge` 的 `costs` 目前是占位 `flint×1`。数据化后成本要进 JSON，
> 但 `UpgradeCost` 含 `ItemStack`，**不能用纯 Codec 序列化**（需要 `RegistryOps` +
> `ItemStack.CODEC`）。这是独立的一步，不在本次替换范围内。

### 1.2 `client/PowerCoreScreen.java` — 9 处（**客户端**）

| 行 | 所在方法 | 调用的 API | 上下文可得性 | 改造方式 |
|---|---|---|---|---|
| 42 | 类注释 | 提到 `all()` | — | 仅注释 |
| 241 | `init` | `indexOf(node.id())` | ✅ 有 `menu` | 改从菜单取下标 |
| 316 | `collectVisibleNodes` | `all()` | ❌ **静态方法，无上下文** | **必须改**：由 Menu 传入节点列表 |
| 317 | `collectVisibleNodes` | `isLocked(node)` | ❌ | 同上 |
| 318 | `collectVisibleNodes` | `CHEMICAL_INPUT` | — | 常量，无需上下文 |
| 319 | `collectVisibleNodes` | `NUCLEAR_INPUT` | — | 常量 |
| 333 | `upgradeLabel` | `indexOf(node.id())` | ✅ | 改从菜单取 |
| 466 | `render` | `indexOf(node.id())` | ✅ | 同上 |
| 495 | `refreshButtons` | `indexOf(node.id())` | ✅ | 同上 |

> **这 9 处是最大风险点**：`collectVisibleNodes` 是 `private static`，拿不到任何上下文。
> 而且**客户端本来就没有 datapack registry 数据**（除非网络同步成功，见 Q4）。

### 1.3 `menu/PowerCoreMenu.java` — 5 处（**服务端 + 客户端共用**）

| 行 | 所在方法 | 调用的 API | 运行侧 | 改造方式 |
|---|---|---|---|---|
| 292 | `clickMenuButton` | `all().size()` | 仅服务端 | 从注入的 access 取 |
| 298 | `clickMenuButton` | `all().get(id).id()` | 仅服务端 | 同上 |
| 408 | `CoreData.get` | `size()` | **服务端 + 客户端** | 客户端也需要节点数量 |
| 414 | `CoreData.get` | `all().get(nodeIndex).id()` | **服务端 + 客户端** | ⚠️ 客户端要有数据 |
| 415 | `CoreData.get` | `levelOf(core.getLevels(), nodeId)` | 仅服务端（core 非 null） | 同上 |

> **408/414 是关键**：`CoreData` 在**客户端也被构造**（`core == null` 时），
> 那里调 `UpgradeTree.all()` 会读**客户端自己的**节点表。如果客户端没有同步到节点，
> GUI 会显示空白或崩溃。

### 1.4 其余 5 处

| 文件 | 行 | API | 侧 | 说明 |
|---|---|---|---|---|
| `MekanismCapabilityRegistrar` | 43 | `isUnlocked(CHEMICAL_INPUT)` | 服务端 | 已委托给 BE，**无需改** |
| `MekanismChemicalHandler` | 164 | `isUnlocked(NUCLEAR_INPUT)` | 服务端 | 同上 |
| `ModCapabilities` | 85 | `isUnlocked(FLUID_INPUT)` | 服务端 | 同上 |
| `CoreMath` | 115 | **注释** | — | 无 |
| `UpgradeLevels` | 34 | **注释** | — | 无 |

**这 3 处已经通过 `be.isUnlocked(...)` 委托，BE 改了它们自动跟随。**

---

## 2. 五个必答问题

### Q1. 是否存在注册表加载前就调用 `all()` / `byId()` 的代码？

**答：没有静态初始化块/静态字段直接调用。**

```java
// 检查结果：全仓 0 处
static { ... UpgradeTree.xxx ... }        // ❌ 无
static final X = UpgradeTree.xxx;         // ❌ 无
```

**但有一个更隐蔽的问题**：`UpgradeTree` 自己是 `Holder` 延迟初始化：

```java
private static final class Holder {
    private static final List<Upgrade> NODES = createNodes();  // 首次访问时构建
}
```

**第一次调用 `UpgradeTree.all()` 的时刻**才构建节点表。如果那次调用发生在
datapack 加载之前（例如某个 capability provider 在 mod 构造期被触发），
拿到的是**旧硬编码表**，且此后不会更新 —— 这是「延迟初始化碰运气」，必须消除。

### Q2. 36 处调用是否都能取得正确的服务端/客户端上下文？

**答：34 处能，2 处不能。**

| 不能的 | 原因 | 解法 |
|---|---|---|
| `PowerCoreScreen.collectVisibleNodes`（`private static`） | 静态方法无实例 | 改为实例方法，或由 `PowerCoreMenu` 提供节点列表 |
| `PowerCoreMenu.CoreData.get` 的**客户端分支** | 客户端 `core == null`，且可能没有节点数据 | 见 Q4 |

**结论：不需要为了保留旧签名而设全局状态。**

### Q3. 是否有代码把节点对象长期缓存？

**答：有 1 处。**

```java
// PowerCoreScreen.java:206
private List<Upgrade> visibleNodes = List.of();
// :229 在 init() 里赋值
this.visibleNodes = collectVisibleNodes();
```

**风险**：`/reload` 替换快照后，这个字段仍持有**旧 `Upgrade` 对象**。
如果 `Upgrade` 改成不可变值对象（record），影响可控；但如果升级成本等字段变了，
GUI 会显示旧数据直到重开界面。

**解法**：`visibleNodes` 只存 **id 列表**，每次渲染按 id 从当前快照查。
这样 `/reload` 后自动生效。

### Q4. Datapack Registry 是否配置了网络 Codec？⚠️ **配错了**

```java
// ModUpgradeNodes.java:46 —— 当前实际代码
event.dataPackRegistry(REGISTRY_KEY, UpgradeNodeCodec.CODEC, UpgradeNodeCodec.CODEC);
```

第三个参数是 networkCodec，传的是 `CODEC`（JSON Codec），**不是 `STREAM_CODEC`**。
代理注释说「`STREAM_CODEC` 留给将来，当前不需要」—— 这个判断是错的：

- `PowerCoreMenu.CoreData.get` 的**客户端分支**需要 `UpgradeTree.all()`（408/414 行）
- 没有网络同步 → 客户端拿不到节点定义 → **GUI 打开就出错**

**必须验证**：`CODEC` 当 networkCodec 用时能否正确在网络上传（它用 `optionalFieldOf`
和字符串键，网络传输应该用 `STREAM_CODEC` 的二进制格式）。

**这是评估阶段发现的一个真实缺陷**。

### Q5. 无效数据包重载后如何保留旧快照？

**答：当前没有任何机制。**

- `UpgradeNodeSelfCheck` 只打日志，**不持有状态**
- 没有 `currentSnapshot` 之类的东西
- datapack registry 重载失败时，MC 自己会怎样？**未验证**

**必须实现**：维护一份「上一份有效快照」，重载校验失败时保留它，不发布半成品。

---

## 3. 架构方案

### 3.1 三个层次（用户裁决的结构）

```
┌─────────────────────────────────────────────────────────────┐
│ ① UpgradeTreeSnapshot（已有）                               │
│    不可变节点集合 + 索引。创建后不再修改                     │
└───────────────────────┬─────────────────────────────────────┘
                        │ 被持有
┌───────────────────────▼─────────────────────────────────────┐
│ ② UpgradeTreeAccess（新建）                                 │
│    持有 snapshot，提供 all() / byId() / size() / ...         │
│    ★ 有明确生命周期，由宿主创建与替换                        │
└───────────────────────┬─────────────────────────────────────┘
                        │ 被提供
        ┌───────────────┴───────────────┐
        ▼                               ▼
┌──────────────────┐          ┌──────────────────┐
│ 服务端上下文      │          │ 客户端上下文      │
│ ServerLevel      │          │ ClientPacketListener│
│ .registryAccess()│          │ .registryAccess()   │
└──────────────────┘          └──────────────────┘
```

### 3.2 `UpgradeTreeAccess` 的形状（接口方向，不定签名）

```java
public interface UpgradeTreeAccess {
    List<UpgradeNode> all();
    Optional<UpgradeNode> byId(String id);
    int size();
    boolean isUnlocked(UpgradeLevels levels, String id);
    int levelOf(UpgradeLevels levels, String id);
}
```

**关键约束**：

| 约束 | 理由 |
|---|---|
| **没有静态可变字段** | 集成服务器里客户端与服务端在同一 JVM，共享一个全局快照必然错 |
| **实例由宿主创建** | 服务端从 `ServerLevel.registryAccess()`，客户端从连接对象 |
| **不可变** | 替换 = 换一个新实例，不是改字段 |

### 3.3 谁来持有它

| 宿主 | 持有者 | 创建时机 | 替换时机 |
|---|---|---|---|
| 服务端 | `MinecraftServer` 级的单例（或用 `ServerLifecycleHooks`） | 首次 datapack 加载后 | 每次 `/reload` 成功 |
| 客户端 | `ClientPacketListener` 关联 | 登录收到 registry 同步后 | 重新连接时 |
| BE | 从 `level.getServer()` 或缓存的 access 取 | — | — |

### 3.4 兼容策略（C 的核心）

**保留 `UpgradeTree` 的 API 形状**，但**去掉它的静态数据**：

```java
public final class UpgradeTree {
    // ❌ 删掉 Holder 延迟初始化与 createNodes()
    // ❌ 删掉所有无 access 参数的重载

    // ✅ 保留常量（BANDWIDTH / CONTACT / ...）—— 它们是字符串，与数据无关
    public static final String BANDWIDTH = "bandwidth";

    // ✅ 保留纯函数（只依赖 UpgradeLevels 与常量）
    public static int levelOf(UpgradeLevels levels, String id);
    public static boolean isUnlocked(UpgradeLevels levels, String id);

    // ⚠️ 需要 access 的改为显式传参
    public static int costAt(UpgradeNode node, int currentLevel);
}
```

**调用方**：
```java
// 旧
UpgradeTree.all().stream()...
// 新
access.all().stream()...
```

---

## 4. 生命周期（含 `/reload`）

```
① 数据包首次加载
      ↓
② 从 RegistryAccess 读出全部 UpgradeNode
      ↓
③ UpgradeTreeValidator.validate(nodes)      ← 已实现
      ↓
    ├─ 通过 → ④ 构建 UpgradeTreeSnapshot    ← 已实现
    │          ↓
    │       ⑤ 发布为「当前快照」（原子替换 access）
    │
    └─ 失败 → ⑥ 保留上一份有效快照 + 打 error 日志
                  （首次启动失败则无快照可用，此时拒绝启用升级功能）
```

**触发点**：`AddReloadListenerEvent`（已在用）**每次重载都触发**，
不是只在 `ServerStartedEvent` 跑一次。

### 4.1 「半成品」的防护

```
重载开始 → 构建候选快照（不影响当前）
          → 校验
          → 通过才替换；不通过保持原样
```

**绝不**先清空再填充。

---

## 5. 验收场景（用户列出 8 条）

| # | 场景 | 预期 | 当前状态 |
|---|---|---|---|
| 1 | 首次启动 | 读取 9 个数据驱动节点 | ✅ 已验证（自检日志） |
| 2 | 正常查询 | `all()` / `byId()` 正确 | ⏳ 待实现 |
| 3 | 正常 `/reload` | 新定义生效 | ⏳ 待实现 |
| 4 | 错误 `/reload` | 保留上一份有效快照 | ⏳ **无机制** |
| 5 | 客户端打开升级树 | 与服务端一致 | ⚠️ **网络 Codec 配错** |
| 6 | 退出再进入 | 不残留上一个世界的快照 | ⏳ 待实现 |
| 7 | 节点 JSON 顺序改变 | 玩家存档不受影响 | ✅ 已实现（按 id 存） |
| 8 | Dedicated Server | 不引用客户端类 | ✅ 已验证（ISOLATION + runServer） |

---

## 6. 实施顺序（评估通过后）

| 步 | 内容 | 风险 |
|---|---|---|
| 1 | 修网络 Codec（`CODEC` → `STREAM_CODEC`） | 低，1 行 + 验证 |
| 2 | 新建 `UpgradeTreeAccess`（纯逻辑，零 MC） | 低，可单测 |
| 3 | 服务端侧的 access 创建 + 重载替换 | 中，需 `AddReloadListenerEvent` 拿到 registry |
| 4 | BE 的 15 处改用 access | 中，机械改造 |
| 5 | Menu 5 处 + 客户端同步验证 | **高**，涉及 GUI |
| 6 | Screen 9 处（`visibleNodes` 改存 id） | 中 |
| 7 | 删 `Holder` / `createNodes()` / 无 access 的重载 | 最后做，确认无调用 |

---

## 7. 本阶段不做的事

- **不改任何代码**（用户明确要求）
- 不做 A 方案（实例化 + 全面依赖注入）
- 不做无区分的全局 `initialize(snapshot)`
- 不把 `UpgradeCost`（含 `ItemStack`）纳入本次数据化（需要 `RegistryOps`，独立一步）

---

## 8. 待用户裁决

| # | 问题 | 我的建议 |
|---|---|---|
| 1 | 服务端的 `UpgradeTreeAccess` 存在哪里？`MinecraftServer` 单例、还是 `ServerLifecycleHooks` 挂载、还是自己维护一个 `volatile` 字段 | 倾向「服务端级单例 + `ServerStoppedEvent` 清理」，但需要验证 `/reload` 时 `ServerLevel.registryAccess()` 是否已更新 |
| 2 | 客户端拿不到节点时 GUI 怎么办？拒绝打开、显示空、还是回退到硬编码 | 倾向「拒绝打开 + 明确提示」，避免显示错误数据 |
| 3 | `Upgrade` record 要不要合并进 `UpgradeNode`？现在两套（旧的运行时用 `Upgrade`，新的数据用 `UpgradeNode`） | 倾向最终合并，但那是第 7 步之后的事 |
