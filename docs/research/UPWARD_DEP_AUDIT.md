# 剩余向上依赖审查（P2-C2）
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-11-30，分支 `quality/arch-env`（基于 `main` 34715c7）
- 输入基线：`docs/project-compass/VOIDCORE_STRUCTURE_BASELINE.md` §5.2 / §5.2.1
- 方法：**逐条读代码核实基线描述**。凡与基线不符处，以代码为准并在 §1 明确列出
- 纪律：本文只出改法，**不改生产代码**

---

## 0. 结论摘要

| # | 结论 |
|---|---|
| 1 | 基线 §5.2 有一处**计数口径**会被误读（18 行 vs 17 条边 vs 9 条待办），已在 §1.1 拆清 |
| 2 | 基线 §5.2 末尾「**共 3 条同源 —— 一次 wire 类型下沉可全解**」**不成立**。`UpgradeTreeHolder.java:130` 调的是**网络服务方法**，不是 wire 类型，下沉类型解不掉它 |
| 3 | **今天能做：2 项**（`NodeEffectWire`/`QueueItemWire` 下沉、`PowerCoreMenu` 的 `ModMenus` 解耦） |
| 4 | **今天能做但收益低：1 项**（`PowerCoreMenu` 的 `ModItems`/`ModBlocks` 判定，2 处） |
| 5 | **必须等：1 项**（`UpgradeTreeHolder → net` 广播，需调用反转 + 发布顺序回归） |
| 6 | **不做：1 项**（`Payments → blockentity`，理由见 §6） |
| 7 | 两处「今天能做」的项**零测试改动**，且失败模式都是**编译错**而非静默行为变化 —— 这是它们被判为低风险的核心依据 |

---

## 1. 先校正基线（三处）

### 1.1 计数口径：17 条边 / 18 行 / 9 条待办

`VOIDCORE_STRUCTURE_BASELINE.md` §5.2 的表头写「向上依赖 17 条 —— 重构待办全集」，但表内行号从 **1 编到 18**。这不是笔误，是两种计数混用：

| 口径 | 值 | 为什么 |
|---|---|---|
| 包级依赖**边**（去重后） | **17** | `upgrade → upgrade.net` 是**一条边** |
| 表内**行** | **18** | 因为那条边有两个独立调用点，基线条目把 `UpgradeNodeCodec`（第 14 行）与 `UpgradeTreeHolder`（第 15 行）拆成两行 |
| 需要动手的**边** | **9** | ②3（`blockentity`→`registry`/`net`/`queue`）+ ③2（`craft`→`blockentity`/`parts`）+ ⑤⑥4（`upgrade`→`net`、`upgrade.client`→`net`、`logic`→`blockentity`、`menu`→`registry`）= 9 |

**所以「9 条待办」里的 4 条是 5 行**（第 14/15 行同属 `upgrade → net`）。下文的条目编号沿用基线行号，但**按边计费**。

### 1.2 「一次 wire 类型下沉可全解」—— 错，只解 2 条

基线 §5.2 原文：

> 注：`upgrade` 与 `upgrade.client` 各占一条但都指向 `upgrade.net`，**共 3 条同源**——一次「wire 类型下沉」可全解。

实测三处引用，**只有两处是类型依赖**：

| 行 | 位置 | 依赖的是什么 | wire 下沉能解吗 |
|---|---|---|---|
| 14 | `UpgradeNodeCodec.java:163`、`:207` → `NodeEffectWire` | **类型**（静态方法 + `NodeEffect` 读写） | ✅ 能 |
| 18 | `ClientQueueState.java:6` → `QueueItemWire` | **类型**（record） | ✅ 能 |
| 15 | `UpgradeTreeHolder.java:130` → `UpgradeTreeSyncSender.broadcastAfterPublish()` | **服务调用**（静态方法，无参数无返回，内部读 `UpgradeTreeSyncSender` 自己的状态） | ❌ **不能** |

`UpgradeTreeSyncSender.broadcastAfterPublish()` 的定义在 `UpgradeTreeSyncSender.java:169`，是一个 `public static void` 方法。**把 `NodeEffectWire` 移到别的包，第 130 行这一行代码一个字都不会变。** 它需要的是**调用反转**（§4），而不是类型搬家。

> 这条错判的实际代价：如果按「一次下沉全解」订购工作，做到一半会发现还剩一条边，而那条边恰好是**行为风险最高**的一条（§4.1）。**先做 §2/§3，再单独排 §4。**

### 1.3 「Payments 改 6 个方法签名」—— 是 5 个方法 / 6 个调用点

基线 §5.2 行 16 与任务简报都写「6 个方法」。实测 `Payments.java` 里签名带 `PowerCoreBlockEntity` 的方法共 **5 个**：

| 方法 | 行 |
|---|---|
| `pay(Player, PowerCoreBlockEntity, UpgradeCost)` | `:51` |
| `payFromMe(Player, PowerCoreBlockEntity, UpgradeCost)` | `:95` |
| `canPayFromMe(Player, PowerCoreBlockEntity, UpgradeCost)` | `:188` |
| `meAmountOf(Player, PowerCoreBlockEntity, ItemStack)` | `:222` |
| `meStorageOf(Player, PowerCoreBlockEntity)`（private） | `:247` |

外部调用点 **6 处**：`PowerCoreBlockEntity.java:2441`、`CoreQueueContext.java:330-331`、`:361-362`、`UpgradeCost.java:187`。数字差 1 不影响结论（§6 判定为不做），但**报数不准会让人低估或高估工作量**。

### 1.4 核实通过的项（基线描述准确）

| 基线行 | 描述 | 核实结果 |
|---|---|---|
| 14 | `UpgradeNodeCodec.java:163,207` 用 `NodeEffectWire` | ✅ 精确，且是**全限定名**写法（`dev.voidcore.upgrade.net.NodeEffectWire.writeList`），不是 import |
| 15 | `UpgradeTreeHolder.java:130` 的 `broadcastAfterPublish` | ✅ 行号精确 |
| 17 | `PowerCoreMenu.java:7-9` 三个 registry import | ✅ 精确，实际使用点在 `:249`、`:265`、`:438`、`:493` |
| 18 | `ClientQueueState.java:6` 的 `QueueItemWire` | ✅ 精确 |

---

## 2. 【今天能做】wire 类型下沉（解基线第 14、18 条）

### 2.1 问题实质

`upgrade` 是**编解码层**，`upgrade.net` 是**网络层**。`UpgradeNodeCodec` 用全限定名引用 `NodeEffectWire`（`:163`、`:207`），方向是「下层依赖上层」。`ClientQueueState`（`upgrade.client`）import `QueueItemWire`（`:6`），同样。

两处都不是「代码写错了」，而是**这两个 wire 类型放错了包**：

| 类 | 行数 | 真实依赖 | 依据 |
|---|---|---|---|
| `NodeEffectWire` | 102 | `modifier.NodeEffect` + `net.minecraft.network.FriendlyByteBuf` | `NodeEffectWire.java:6-7` |
| `QueueItemWire` | 157 | `io.netty.buffer.ByteBuf` + `net.minecraft.network.codec.*` | `QueueItemWire.java:6-8` |

`NodeEffectWire` 之所以在 `net`，注释写得很清楚（`NodeEffectWire.java:12-16`）：`modifier` 包必须零 MC 依赖，而 `FriendlyByteBuf` 是 MC 类型，所以读写只能挪出去。**这个理由是对的，但「挪到 net」不是唯一解 —— 挪到一个独立 wire 包同样成立，且不带方向错误。**

### 2.2 具体改法

**新建包 `dev.voidcore.wire`，搬两个文件。**

| 动作 | 文件 | 说明 |
|---|---|---|
| 新建 | `src/main/java/dev/voidcore/wire/NodeEffectWire.java` | 内容照搬，只把 `package` 改成 `dev.voidcore.wire` |
| 新建 | `src/main/java/dev/voidcore/wire/QueueItemWire.java` | 同上（含嵌套 `GapWire`） |
| 删除 | `src/main/java/dev/voidcore/upgrade/net/NodeEffectWire.java` | |
| 删除 | `src/main/java/dev/voidcore/upgrade/net/QueueItemWire.java` | |
| 改引用 | `upgrade/UpgradeNodeCodec.java:163`、`:207` | 全限定名 `dev.voidcore.upgrade.net.NodeEffectWire` → `dev.voidcore.wire.NodeEffectWire` |
| 改引用 | `upgrade/net/UpgradeTreeSyncPayload.java:224`、`:273` | 同上（也是全限定名） |
| 改引用 | `upgrade/net/QueueWireMapper.java:47`、`:66`、`:83`、`:104-105`、`:124` | `QueueItemWire` 在同包，原本无需 import；搬走后要加 `import dev.voidcore.wire.QueueItemWire` |
| 改引用 | `upgrade/net/UpgradeTreeSyncPayload.java:41`、`:335-337`、`:365`、`:371-372`、`:401`、`:409`、`:437`、`:440` | `QueueItemWire` 加 import |
| 改引用 | `upgrade/client/ClientQueueState.java:6` | import 改包 |
| 改引用 | `client/QueuePanel.java:10` | import 改包（顺带清掉 `client → upgrade.net`，`client` 在 SCC 外，属净收益） |
| 改引用 | `upgrade/net/UpgradeTreeSyncPayload.java` 的 `GapWire` 引用 | 若有用到 `QueueItemWire.GapWire`，随主类一起改 |

**签名不变，行为不变，只是包的归属变了。**

### 2.3 真实成本

| 项 | 量 |
|---|---|
| 新增文件 | 2 |
| 删除文件 | 2 |
| 修改文件 | 7（`UpgradeNodeCodec`、`UpgradeTreeSyncPayload`、`QueueWireMapper`、`ClientQueueState`、`QueuePanel` + 两个改包的文件本身） |
| 测试改动 | **0** |
| 行为风险 | **0**（纯移动） |
| 编译期失败模式 | 全限定名写错 → 编译错；漏 import → 编译错。**没有任何静默路径** |

### 2.4 为什么测试不用改（这一点是可行的关键）

`NodeEffectPipelineContractTest:209-231` 与 `UpgradeTreeSyncSizeBudgetTest` 对 `NodeEffectWire` 的断言**都是按字符串扫源码**：

```java
int costs  = code.indexOf("CostEntry.writeList");
int effects = code.indexOf("NodeEffectWire.writeList");
```

断言的是 `"NodeEffectWire.writeList"` 这个**子串**，与包名无关（`readCode` 只剥注释、不改字符串）。所以搬包后**断言仍然通过**，且它守的东西（effects 必须写在 costs 之后）确实还没变。这是运气，但也是事实 —— 必须先确认再动手，否则会误以为要改测试。

> ⚠ 唯一要小心的是 `ContainerDataPackingTest:64`：它直接引用 `dev.voidcore.upgrade.net.UpgradeTreeSyncPayload.MAX_NODES`（**全限定名**）。本项不动 `UpgradeTreeSyncPayload`，所以不受影响。但**如果将来有人把 `UpgradeTreeSyncPayload` 也搬包，这个测试会编译失败** —— 那反而是好事（编译错 > 静默）。

### 2.5 收益与代价的诚实评价

- **收益**：去掉 `upgrade → upgrade.net` 与 `upgrade.client → upgrade.net` 两条边。基线 §5.3 说消除环是「九个待办」的目标，这是其中 2 条。
- **代价**：多一个包。基线的包级分析里 `dev.voidcore.wire` 会是新节点，入度来自 `upgrade` / `upgrade.net` / `client`，出度只有 `modifier` + MC ⇒ **不会形成新环**（`wire` 不引 `upgrade` 任何东西）。
- **诚实提醒**：这是**结构整理**，不改任何玩家可见行为，也不降低当前 bug 率。按用户「玩法未定、别大改」的口径，它属于「便宜且可逆」，但不是「更赚钱」。**如果只做一件，做 §3 更有意义**（§3 解的是 `registry ↔ menu` 这对核心互指的一半）。

---

## 3. 【今天能做】`PowerCoreMenu` 的 registry 解耦（解基线第 17 条）

### 3.1 核实：4 处引用，性质不同

| 行 | 代码 | 引用 | 性质 |
|---|---|---|---|
| `:249` | `super(ModMenus.POWER_CORE.get(), containerId)` | `ModMenus` | **结构性**：`AbstractContainerMenu` 构造器强制要 `MenuType` |
| `:265` | `if (!stack.is(ModItems.VOID_COMPAT_CARD.get()))` | `ModItems` | 判定：这格只收兼容卡 |
| `:438` | `if (level == null \|\| !level.getBlockState(corePos).is(ModBlocks.POWER_CORE.get()))` | `ModBlocks` | 校验：坐标上是不是发电核心 |
| `:493` | `if (!inSlot.is(ModItems.VOID_COMPAT_CARD.get()))` | `ModItems` | 判定：`quickMoveStack` 的同一判据 |

基线写「要 `ModBlocks`/`ModItems`/`ModMenus` 的静态实例」—— 准确，但没区分**结构性**（`:249`）与**判据性**（`:265`/`:438`/`:493`）。两者改法完全不同。

### 3.2 `:249` 的改法（结构性的那处，也是唯一有设计含量的一处）

**把 `MenuType` 作为构造参数传入**，与 `UpgradeTreeMenu` 的既有形态对齐 —— 注意 `UpgradeTreeMenu` 已经是这么做的（`UpgradeTreeMenu.java:292` 的 `super(menuType, containerId)`，且它 import 里**没有** registry，见 `:9` 只有 `blockentity`）。

改动：

| 文件 | 改法 |
|---|---|
| `PowerCoreMenu.java:247-249` | 私有主构造器加一个 `MenuType<?> menuType` 首参；`super(menuType, containerId)` |
| `PowerCoreMenu.java:208-210`（3 参服务端构造） | 加 `MenuType<?>` 参 → 转发 |
| `PowerCoreMenu.java:218-221`（4 参服务端构造） | 加 `MenuType<?>` 参 → 转发 |
| `PowerCoreMenu.java:233-237`（客户端 buffer 构造） | 加 `MenuType<?>` 参 → 转发 |
| `block/PowerCoreBlock.java:164` | `new PowerCoreMenu(containerId, inventory, core, true)` → 首参加 `ModMenus.POWER_CORE.get()` |
| `registry/ModMenus.java:27` | `PowerCoreMenu::new` 方法引用**会失效**（参数数变了）→ 改成 lambda，且**必须套 `createUpgradeTreeType()` 那套方法提取** |

`ModMenus.java:27` 那一行是**最容易踩的坑**，而且它的正确写法在同一个文件的 `:42-48` 已经写明：

> lambda 体要取 `UPGRADE_TREE.get()` 拿自己的 MenuType。写在初始化器里，javac 会按 JLS §8.3.3 判成「初始化程序中存在自引用」并报错；挪进一个方法体后，该引用只在运行时求值。

所以正确写法是仿 `createUpgradeTreeType()`（`:53-56`）：

```java
// 伪代码 —— 形状照抄 :53-56 的既有模式
public static final DeferredHolder<MenuType<?>, MenuType<PowerCoreMenu>> POWER_CORE =
        REGISTER.register("power_core", ModMenus::createPowerCoreType);

private static MenuType<PowerCoreMenu> createPowerCoreType() {
    return IMenuTypeExtension.create((containerId, inventory, buf) ->
            new PowerCoreMenu(POWER_CORE.get(), containerId, inventory, buf));
}
```

**关键性质：忘记套方法提取 = JLS §8.3.3 编译错，不是静默 bug。** 这让本项即使做错也不会留下隐患 —— 这是我把它判为「今天能做」的主要依据。

风险面：**开窗路径**。`PowerCoreBlock.java:152-171` 的 `openStatus` 是唯一服务端开窗点，`ModMenus.java` 的 Lambda 是唯一客户端开窗点，两边都用同一个 `MenuType`。改完必须实机点一次发电核心（`runClient` + 空手右键）。这条**不是自动化能覆盖的**。

### 3.3 `:265`/`:438`/`:493` 的改法（判据性的三处）

三处都是「比较物品/方块身份」。最省事且零行为风险的改法是**把判据下沉成构造参数或静态谓词**，但**这三种做法不等价**：

| 方案 | 改法 | 风险 | 评价 |
|---|---|---|---|
| **A（推荐）** | 保留 `ModItems`/`ModBlocks` import，**不动** | 0 | `menu → registry` 边**仍在**，但 `ModMenus` 那一半已断。**收益仍是 2 环变 1 环的一半** |
| B | `mayPlace` 改收 `Predicate<ItemStack>` 构造参数 | 低 | 调用方（`PowerCoreBlock`）本来就要提供 `MenuType`，顺手多给一个谓词不多事；但**客户端构造路径没有 `PowerCoreBlock`**，得从 `ModMenus` 的 lambda 里给 —— 又把 registry 拽回来了 |
| C | 改用 block/item **tag**（`#voidcore:compat_card`） | 低 | 干净，但要新增 tag 文件 + 客户端也读得到；`stack.is(TagKey)` 是纯 MC API，不碰 registry |

**建议 A**，只做 §3.2。理由：`:438` 的 `level.getBlockState(corePos).is(ModBlocks.POWER_CORE.get())` 是**服务端路径**的坐标校验，而 `:265`/`:493` 是**双端**的槽位判据 —— 方案 B/C 会把「客户端如何知道要收哪张卡」这个新问题引进来，而这个问题现在不存在（客户端直接读 `ModItems` 静态实例，零额外状态）。

> **判据性三处保留 `ModItems`/`ModBlocks`，只断 `ModMenus`。** 这样 `menu → registry` 边变成 `menu` 只依赖 2 个静态 holder 而不再依赖注册表的**容器类型**，环的强度显著下降，但不需要引入任何新的跨端状态。**这是「改动小 + 不改行为」的最优折中。** 完全消除这条边留给「玩法定稿后」再说。

### 3.4 真实成本

| 项 | 量 |
|---|---|
| 修改文件 | 3（`PowerCoreMenu`、`PowerCoreBlock`、`ModMenus`） |
| 改动的构造器 | 4 个（3 参/4 参服务端各一、客户端 buffer、私有主构造器） |
| 测试改动 | **0**（`ContainerDataPackingTest:40-51` 明确写着「本类不能引用 `PowerCoreMenu` 常量」，它从未 import 过 `PowerCoreMenu`） |
| 行为风险 | **低**：唯一入口是开窗，改错=编译错；开窗本身需实机验一次 |
| 必须实机 | ✅ 空手右键发电核心能开出状态页（`readOnly` 仍为 true） |

---

## 4. 【必须等】`UpgradeTreeHolder → net` 广播（基线第 15 条）

### 4.1 为什么它比另两条难一个量级

`UpgradeTreeHolder.publish(...)` 的最后一步是（`:129-135`）：

```java
try {
    dev.voidcore.upgrade.net.UpgradeTreeSyncSender.broadcastAfterPublish();
} catch (Throwable t) {
    VoidCore.LOGGER.warn("[voidcore] 升级树广播失败（快照已发布，不影响服务端判定）：{}", t.toString());
}
```

这段代码承载的是一条**已冻结的业务顺序**，`UpgradeTreeSyncSender.java:40-56` 与 `STATUS.md` §2 都写了：

```
构建 → 校验 → 原子发布 → 生成新 generation → 广播
```

注释 `UpgradeTreeHolder.java:123-125` 明确说「放在这里而不是调用方，是为了保证『发布成功』与『广播』不会有人漏掉一边」。

**任何解耦尝试都在动这条顺序保证。** 这不是类型搬家，是**控制流**搬家。

### 4.2 可行的三种改法（按风险升序）

| 方案 | 做法 | 难点 |
|---|---|---|
| **V1 回调注册** | `Holder.setPublisher(Runnable)`，由 `VoidCore` 在启动时注入 `UpgradeTreeSyncSender::broadcastAfterPublish` | 引入一个可变静态字段 ⇒ **违反 `UpgradeTreeHolder` 类注释「没有静态可变字段以外的全局状态」的精神**；且「注入前 publish」会静默不广播 |
| **V2 事件** | 新增 `UpgradeTreePublishedEvent`，Holder `post` 到 `NeoForge.EVENT_BUS`，`net` 侧订阅 | 依赖 `NeoForge` 类型 ⇒ `upgrade` 包**不再零 MC 依赖**。这会**破坏 `upgrade` 包的核心不变量**（`build.gradle:44-49` 与 `STATUS.md` §7.1「四个组件全部零 Minecraft 依赖」）。**直接出局** |
| **V3 纯 JDK 监听器列表** | Holder 持有一个 `List<Runnable>`，`net` 在 `FMLCommonSetupEvent` 里 `addListener` | 不碰 MC 类型 ✅；但**需要一份注册顺序**（谁先注册监听器），而这正好回到 C1 的问题 |

**V3 是唯一不破坏零 MC 依赖的方案**，但它把「广播一定发生」从**编译期保证**降级为**运行期配置保证**。当前形态反而是更强的：漏写 `broadcastAfterPublish` 是不可能的，因为它在 `publish` 内部。

### 4.3 前置条件

| # | 前提 | 状态 |
|---|---|---|
| 1 | 一份「发布→广播顺序」的回归验证 | ❌ 不存在。C1 的 `runServer` 自检能部分覆盖（断言 `generation` 递增 + 广播日志），但**不能证明两者顺序** |
| 2 | 实机验证「/reload 后客户端能收到新树」 | ❌ `SYSTEM_VERIFICATION.md` V10 未做 |
| 3 | 弄清 `apply()` 时服务器可能为 `null` 的边界（`:127-128` 注释已写明） | ⚠ 注释有说明，无测试 |

**判定：必须等 1 与 2。** 在它们之前改这里，等于把一条「结构上不可能漏」的保证换成「配对了才不漏」的保证 —— **收益（-1 条边）远小于风险（静默不广播 = 客户端永远看不到新数据，而 `/reload` 是核心卖点）。**

---

## 5. 三条 `blockentity` 边与两条 `craft` 边（基线第 7/8/9/10/11 条）—— 本轮不动

用户口径是「从 17 条里挑真正低风险的」。这 5 条（`blockentity→registry`/`net`/`queue`、`craft→blockentity`/`parts`）**全部不合格**，理由不是「难」，而是：

| 边 | 为什么不是低风险 |
|---|---|
| 7 `blockentity→registry` | 与 §3 是同一个环的另一半。要断它必须让 `PowerCoreBlockEntity` 不读 `ModBlockEntities`/`ModItems` —— 那是 P0 巨型类（2417 非空行）的**内部**改造，属基线 §6 的 P0 项 |
| 8 `blockentity→net`（10 处） | 与 §4 同源风险：动的是同步时机 |
| 9 `blockentity→queue`（**16 处**） | 单文件最高扇出。动它 = 拆 `PowerCoreBlockEntity`，正是基线 §6 P0 |
| 10/11 `craft→blockentity`/`parts` | `CoreAccessService` 的坐标绑定语义，`PHASE_2B_C_PLAN.md` 已批准其设计 |

**这 5 条的正确入口是基线 §6 的 P0（拆 `PowerCoreBlockEntity`），不是「顺手改一改」。** 本轮明确不动。

---

## 6. `Payments → blockentity`（基线第 16 条）—— 今天不做，理由

用户已裁决不做。我把理由写实，因为「不做」也需要可复核的依据：

### 6.1 改动面

| 项 | 实测 |
|---|---|
| 需改签名的方法 | **5**（`:51`、`:95`、`:188`、`:222`、`:247`） |
| 外部调用点 | **6**（`PowerCoreBlockEntity:2441`、`CoreQueueContext:330`、`:331`、`:361`、`:362`、`UpgradeCost:187`） |
| 要抽的新接口 | `PayChannel`（至少 `isOnline()`、`getGrid()`、`getLevel(String)` 三个方法，从 `:248`、`:251`、`:104` 反推） |

### 6.2 为什么风险高于收益

1. **`Payments` 是「钱」的路径，且零测试**（`src/test` 里 `Payments` 零引用 —— 已 grep 确认）。任何签名改动都没有安全网。
2. **它的正确性依赖 AE2 运行时语义**，而这些语义**只在真机成立**：
   - `payFromMe` 的「先 SIMULATE 全查、再 MODULATE 全扣、不足则逆序 rollback」（`:143-169`、`:311-336`）
   - `MEStorage#extract` 「完全忽略堆叠上限」（`:86` 注释）—— 只按需求量问
   - `IActionSource.ofPlayer` **不提供权限保护**（`:75-79`，M2-038 更正过）⇒ 权限必须在 `canAccessGrid`（`:303`）自己判
   抽 `PayChannel` 后，**这四条语义要靠接口契约重新表达**，而接口写得再细也不能强制一个假实现遵守它们 ⇒ 抽取本身会**制造一个「看起来可测但测得不对」的假安全**。
3. **收益只有 1 条边**（`logic → blockentity`），而 `logic` 包本来就是「有 MC 依赖的纯逻辑」（`UpgradeCost` 引 `BuiltInRegistries`、`CoreLink` 引 `BlockPos`、`CostEntry` 引 `RegistryFriendlyByteBuf`）。**`logic` 不是零 MC 包，这条边不违反任何核心不变量** —— 它只是违反「分层美观」。这是它和 §2（`upgrade` 编解码层依赖网络层）的本质区别：**§2 是方向错，这条只是位置乱。**

### 6.3 不做，但要做的替代品

`Payments` 真正该补的不是抽象，是**测试**。而它唯一可测的那块（影子库存算法，`:416-453`）**不需要动 `PayChannel`**，见 `docs/research/TEST_COVERAGE_GAP.md` §3.1 —— 那是本组的最高优先级测试缺口，且**与本次架构审查解耦**。

---

## 7. 优先级与排期

| 序 | 项 | 解掉 | 成本 | 风险 | 何时 |
|---|---|---|---|---|---|
| 1 | **静态注册审计跑绿**（`tools/registry_order_audit.py`） | 前置条件，非边 | 极低 | 0 | **立刻**（C1 §5.2） |
| 2 | `PowerCoreMenu` 只断 `ModMenus`（§3.2） | `menu→registry` 的强度 | 3 文件 | 低（编译错兜底）+ 一次实机开窗 | **今天** |
| 3 | wire 类型下沉（§2） | 基线 14、18 两条边 | 4 新建/删 + 7 改 | 0（纯移动） | **今天** |
| 4 | `UpgradeTreeHolder→net` 调用反转（§4） | 基线 15 | 1 文件 + 新增监听机制 | **中高**（静默不广播） | 等发布顺序回归 + V10 |
| 5 | `blockentity` 三条 + `craft` 两条 | 5 条边 | 拆 2417 行巨型类 | 高 | 等基线 §6 P0 |
| 6 | `Payments→blockentity`（§6） | 1 条边 | 5 方法 / 6 调用点 | 高 | **不做** |

**如果今天只做一件：做 2（§3.2）。** 它解的是 `registry ↔ menu` 这对**核心互指**的一半，而 `registry` 是基线 §5.3 判定「单次改动收益最大」的那个包（17→11）—— 先把这个环削薄，后面 registry 重构的阻力更小。

---

## 8. 未验证清单

| # | 项 | 状态 |
|---|---|---|
| U1 | `IMenuTypeExtension.create` 的 SAM 在加参后仍匹配（`PowerCoreMenu` 改为 lambda 后） | 高置信但**未编译验证**。`ModMenus.java:35-40` 已记录 `UpgradeTreeMenu` 踩过同类问题，模式可照抄 |
| U2 | `AbstractContainerMenu` 的 `MenuType` 是否可安全传 `nested`/泛型 `MenuType<?>` | **UNVERIFIED**：`UpgradeTreeMenu.java:292` 用的是 `MenuType<UpgradeTreeMenu>`。`PowerCoreMenu` 的 holder 声明是 `MenuType<PowerCoreMenu>`（`ModMenus.java:26`），签名要对齐 |
| U3 | 搬包后 `check-isolation.gradle` 是否受影响 | 低风险：该任务只扫 `mekanism` 类型引用，与包移动无关。**未实测**（本组无 `mc_gradle` 之外的执行授权，且未跑） |
| U4 | `QueueItemWire` 搬包后 `UpgradeTreeSyncSizeBudgetTest` 是否仍过 | 高置信（该测试引用的是 `MAX_EFFECTS` 注释与预算算式，不 import 该类），**未实测** |
| U5 | §3.2 改完后客户端开窗是否仍读对 `readOnly` | **必须实机**：`PowerCoreMenu.java:227` 的读写顺序契约（`writeBlockPos` → `writeBoolean`）与构造参数顺序无关，但改签名时极易顺手改错顺序 |
