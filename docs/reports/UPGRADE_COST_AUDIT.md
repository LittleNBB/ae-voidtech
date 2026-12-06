# 升级成本 / 支付流程 审计报告

> **时效：D 历史快照（其中 P0 已修）** · 审计 2026-11-28 · 复核 2026-12-06
>
> **已过期**：文中 3 个 P0（尤其 Tag AND 语义）**已修** —— 支付改走 `PaymentPlan`，
> tag 语义为「候选合计 count 个」。见 `STATUS.md` §6.1。
> **仍然有效**：支付流程的审计方法与边界分析。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 审计对象：`void-core`（MC 1.21.1 / NeoForge 21.1.249 / AE2 19.2.20）
- 审计时间：2026-11-28
- 审计方式：**只读**（未改动任何源码，仅新增本文件）
- 版本核验：
  - `build.gradle:19` → `compileOnly 'org.appliedenergistics:appliedenergistics2:19.2.20'`（读源码确认）
  - AE2 参考源码分支：`参考模组/Applied-Energistics-2/.git/HEAD` → `ref: refs/heads/1.21.1`（读文件确认）
  - `参考模组/Applied-Energistics-2/gradle.properties:10` → `minecraft_version=1.21.1`（读源码确认）
  - 结论：所引 AE2 源码与项目目标版本线一致。

**证据标注约定**：`[确认]` = 已读源码逐行核对；`[推断]` = 由源码行为合理外推但未运行验证；`[未核实]` = 本环境无法确认，不作结论。

---

## 1. `UpgradeCost` 当前定义

文件：`src/main/java/dev/voidcore/logic/UpgradeCost.java`（全文 27 行）

```java
public record UpgradeCost(List<ItemStack> items) {
    public UpgradeCost { items = List.copyOf(items); }
    public static UpgradeCost free() { return new UpgradeCost(List.of()); }
}
```

| 问题 | 结论 | 证据 |
|---|---|---|
| 字段是什么 | 只有一个字段 `List<ItemStack> items`，唯一性由 record 保证 | `UpgradeCost.java:17` `[确认]` |
| 能否表达多物品组合 | **能**。列表语义天然是多物品；`cost(ItemStack...)` 已给出变参构造入口 | `UpgradeCost.java:17`；`UpgradeTree.java:159-161` `[确认]` |
| 能否表达物品标签（`#forge:ingots/iron`） | **不能**。字段类型是 `ItemStack`，只能锚定单个具体物品；全类无 `Ingredient` / `TagKey` / `HolderSet` 引用 | `UpgradeCost.java:3-4,17`（import 只有 `List` 与 `ItemStack`）`[确认]` |
| 数量怎么表达 | 借 `ItemStack#getCount()` 当「需求量」。这是**语义挪用**：`ItemStack` 的 count 本意是堆叠个数，此处被当成本成本数值 | `UpgradeCost.java:9-10` 注释明示 `getCount()` 是需求量 `[确认]` |
| 有没有 Codec | **没有**。全类无 `Codec` / `MapCodec` / `StreamCodec` 字段，也不是 `Codec` 可推导结构 | `UpgradeCost.java:17-26` 全文 `[确认]` |
| 能否数据包化 | **不能**。`ItemStack` 的 Codec 需要 `RegistryOps`（注册表上下文），而 `UpgradeCost` 是纯 record、无人给它注入 ops | `UpgradeTree.java:143-145`、`ServerUpgradeAccess.java:157-158` 两处注释均自认此事 `[确认]` |
| `free()` 语义 | 返回**空列表**的成本，语义是「无需材料」。在 `Payments.pay` 里空列表会直接返回 `true`（视为已支付）；在 `nextCost` 里它仍是一个**非 null** 成本，所以不会触发「已满级」分支 | `UpgradeCost.java:23-26`；`Payments.java:57-59`；`Upgrade.java:60-65` `[确认]` |
| `free()` 实际调用点 | **0 处**。全局搜索无生产代码调用 `UpgradeCost.free()` | `grep "\.free\(\)"` 无匹配 `[确认]` |

**小结**：`UpgradeCost` 是一个「结构上够用、数据上死路」的类型——能表达多物品，但既不能表达标签，也不能序列化，因此无法数据驱动。

---

## 2. `Upgrade.nextCost()` 与成本表对应关系

文件：`src/main/java/dev/voidcore/logic/Upgrade.java`

```java
public record Upgrade(String id, int maxLevel, List<UpgradeCost> costs,
                      boolean enabled, String displayNameKey) { ... }

public UpgradeCost nextCost(int currentLevel) {
    if (currentLevel < 0 || currentLevel >= maxLevel || currentLevel >= costs.size()) {
        return null;
    }
    return costs.get(currentLevel);
}
```

| 检查项 | 结论 | 证据 |
|---|---|---|
| `costs` 与 `maxLevel` 的契约 | `costs.get(level)` = 从 `level` 升到 `level+1` 的材料，**`size()` 必须 == `maxLevel`** | `Upgrade.java:10-11` javadoc `[确认]` |
| 当前是否满足该契约 | **满足**。所有构造路径都用 `placeholderCosts(maxLevel)` 生成正好 `maxLevel` 项 | `UpgradeTree.java:110-128,151-157`；`ServerUpgradeAccess.java:160-164`；`PowerCoreScreen.java:348-350` `[确认]` |
| 边界：负数等级 | 返回 `null`（与「满级」同一出口）→ 调用方会误报「已满级」而非「数据异常」 | `Upgrade.java:61`；`PowerCoreBlockEntity.java:1183-1186` `[确认]` |
| 边界：`currentLevel >= maxLevel` | 返回 `null` = 已满级，这是**唯一的满级信号**，没有 `isMaxed()` 之类的显式查询 | `Upgrade.java:61-63` `[确认]` |
| 边界：`costs.size() < maxLevel`（数据不全） | 也返回 `null`，**与满级不可区分**。将来成本数据化后若数据包少写一级，该级会静默变成「已满级」，无日志、无告警 | `Upgrade.java:61` `[确认]` `[推断]`（该分支目前不可达，因为 placeholder 恒等长） |
| 满级返回什么 | `null`。调用方 `tryUpgrade` 据此发 `voidcore.msg.upgrade.max` | `Upgrade.java:62`；`PowerCoreBlockEntity.java:1183-1186` `[确认]` |
| 是否存在「非 null 但无成本」歧义 | 存在：`UpgradeCost.free()` 是「非 null + 空列表」，`nextCost` 会照常返回它，`tryUpgrade` 会认为还有下一级并调用 `pay`（后者直接成功） | `UpgradeCost.java:24-25` + `Payments.java:57-59` `[确认]` |

---

## 3. 成本从哪来（真相在哪）

文件：`src/main/java/dev/voidcore/logic/UpgradeTree.java`

### 3.1 占位成本的两个入口

```java
private static final String PLACEHOLDER_COST_ITEM = "minecraft:flint";   // :87

public static List<UpgradeCost> placeholderCostsForMigration(int maxLevel) {  // :147
    return placeholderCosts(maxLevel);
}

private static List<UpgradeCost> placeholderCosts(int maxLevel) {             // :151
    List<UpgradeCost> costs = new ArrayList<>(Math.max(0, maxLevel));
    for (int i = 0; i < maxLevel; i++) {
        costs.add(cost(stack(PLACEHOLDER_COST_ITEM, 1)));   // :154  每级都是 flint × 1
    }
    return List.copyOf(costs);
}
```

- `placeholderCostsForMigration` 只是 `placeholderCosts` 的**公开转发**，两者实现完全一致，无额外逻辑。`[确认]`（`UpgradeTree.java:147-157`）
- 该方法自身 javadoc 明确写着「**这是过渡形态，不是终点**……本方法应当删除」，即作者已认定它是债务。`UpgradeTree.java:143-145` `[确认]`

### 3.2 `stack()` 怎么构造 ItemStack

```java
private static ItemStack stack(String id, int count) {              // :163
    ResourceLocation rl = ResourceLocation.tryParse(id);
    Item item = rl == null ? null : BuiltInRegistries.ITEM.get(rl);
    if (item == null) {
        VoidCore.LOGGER.warn("Unknown item id '{}' while building the upgrade tree", id);
        return ItemStack.EMPTY;      // :168  ★ 静默降级成空气
    }
    return new ItemStack(item, count);   // :170
}
```

| 检查项 | 结论 | 证据 |
|---|---|---|
| 是否可选数据包物品 | 否，从 `BuiltInRegistries.ITEM` 直查，是硬编码字符串 | `UpgradeTree.java:163-170` `[确认]` |
| 解析失败怎么办 | **只打一条 warn，返回 `ItemStack.EMPTY`**，升级成本因此退化为「空需求」 | `UpgradeTree.java:166-169` `[确认]` |
| 懒初始化时机 | 通过 `Holder` 静态内部类，首次 `nodes()` 调用时才解析；注释说明是为了等注册表冻结 | `UpgradeTree.java:96-102` `[确认]` |
| `new ItemStack(item, count)` 是否越界 | 构造器不校验 count 上限，可超过 `getMaxStackSize()`；当前只传 1，无问题 | `UpgradeTree.java:170` `[确认]`（仅当前值） |

### 3.3 当前成本是不是全部 `minecraft:flint × 1`

**是，100% 是。** 全项目只有一处产生成本对象：

- `UpgradeTree.java:87` 唯一常量 `PLACEHOLDER_COST_ITEM = "minecraft:flint"`
- `UpgradeTree.java:154` 唯一构造点，count 硬编码 `1`
- 三个消费入口全部指向它：
  - `ServerUpgradeAccess.java:173-175`（服务端业务层）
  - `PowerCoreScreen.java:349`（客户端 GUI 显示）
  - `UpgradeTree.java:110-128`（废弃硬编码表，仅对照用）
- 数据包侧**完全没有** `cost` 字段：`data/voidcore/voidcore/upgrade_node/*.json` 只有 `max_level`（grep `cost` 无匹配）

即：**9 个节点、17 个等级，每一级的价格都是 1 个打火石**。9 个节点 = bandwidth(3)+contact(3)+output(3)+idle(2)+module(1)+ae_extract(1)+fluid_input(1)+chemical_input(1)+nuclear_input(1)；`[确认]`（`UpgradeTree.java:110-128`）

---

## 4. 支付流程（`Payments.java` 全文精读）

文件：`src/main/java/dev/voidcore/logic/Payments.java`（全文 259 行）

### 4.1 双通道判定顺序

`pay(player, core, cost)` 的判定顺序（`Payments.java:50-67`）：

1. `player == null || cost == null` → `false`（`:51-53`）
2. **创造模式短路**：`player.getAbilities().instabuild` → `true`，**不扣任何东西**（`:54-56`）
3. `cost.items().isEmpty()` → `true`（`:57-59`）
4. **通道 1：ME 网络** —— 条件 `core != null && payFromMe(...)` 为真则返回 `true`（`:62-64`）
5. **通道 2：背包** —— `payFromInventory(...)`（`:66`）

要点：
- **ME 优先**，且 ME 只要整单够付就直接返回，不会再去背包凑差额（即**不支持跨通道拼单**）。`[确认]`（`:62-66`）
- `core == null` 时**跳过** ME 通道 —— `[推断]` 当前位置唯一生产调用点 `PowerCoreBlockEntity.java:1189` 传的是 `this`，永不为 null，故该分支实际是死代码。
- 短路顺序里创造模式排在最前，所以创造模式玩家连「材料解析失败」都感知不到。`[确认]`

### 4.2 ME 通道调用的 AE2 API

`payFromMe`（`Payments.java:89-152`）：

| 调用的 API | 位置 | AE2 源码核验 |
|---|---|---|
| `core.isOnline()` | `Payments.java:98` | 项目内实现 `PowerCoreBlockEntity.java:1112-1114` → `getMainNode().getGrid() != null` `[确认]` |
| `core.getMainNode().getGrid()` | `Payments.java:101` | `IManagedGridNode` / `ManagedGridNode` `[确认]`（`ManagedGridNode.java:210,231` 有 `isActive/isPowered`） |
| `grid.getStorageService().getInventory()` | `Payments.java:107` | `IGrid.java:140-141` → `getService(IStorageService.class)`；`IStorageService.java:41` → `MEStorage getInventory()` `[确认]` |
| `IActionSource.ofPlayer(player)` | `Payments.java:111` | `IActionSource.java:55-57` → `ofPlayer(player, null)` → `new PlayerSource(player, null)`；`PlayerSource.java:31,41,48` `[确认]` |
| `AEItemKey.of(ItemStack)` | `Payments.java:120` | `AEItemKey.java:67-74`，`@Nullable`，空栈返回 `null` `[确认]` |
| `storage.extract(key, amount, SIMULATE, source)` | `Payments.java:124` | `MEStorage.java:86` → `long extract(AEKey what, long amount, Actionable mode, IActionSource source)` `[确认]` |
| `storage.extract(..., MODULATE, ...)` | `Payments.java:140` | 同上 `[确认]` |
| `storage.insert(..., MODULATE, ...)`（回滚） | `Payments.java:143,158` | `MEStorage.java:74` → `long insert(AEKey what, long amount, Actionable mode, IActionSource source)` `[确认]` |
| `Actionable.SIMULATE/MODULATE` | `Payments.java:124,140,143,158` | `Actionable.java:28-37`，**只有这两个取值**（`MODULATE` / `SIMULATE`），另有 `ofSimulate(boolean)` `[确认]` |

**关键 API 语义（AE2 源码确认）**：
- `MEStorage.java:41-43` javadoc：实现必须**完全忽略堆叠上限**，可以 `Integer.MAX_VALUE` 进出。→ `Payments` 只按需求量问、不传 MAX_VALUE 的做法是**正确**的。`[确认]`
- `MEStorage.java:114-119` `checkPreconditions`：要求 `what/mode/source` 非 null、`amount >= 0`。`Payments` 全部满足。`[确认]`
- `NetworkStorage.java:173-201` `extract` 实现：按优先级遍历挂载、`extracted += inv.extract(what, amount - extracted, mode, source)`，`mountsInUse` 时直接返回 `0`（递归保护）。`[确认]`
- `BasicCellInventory.java:406-428` `extract`：`amount >= currentAmount` 时全取并 `remove`，否则 `put(currentAmount - amount)`，**MODULATE 才写盘**。`[确认]`
- `CompositeStorage.java:55-64`：按 `what.getType()` 分发到物品/流体子存储。`[确认]`

**关于 `IActionSource` 的权限假设（重要）**：
- `Payments.java:74-76` 的 javadoc 声称 `ofPlayer` 是「**必须**的」，因为它「触发 AE2 的安全终端/权限校验（别人的网络不给扣）」，并说 `empty()`「会被当作机器，可能绕过权限」。
- **源码核验结果与这条断言不符**：`NetworkStorage.extract`（`NetworkStorage.java:173-201`）、`CompositeStorage.extract`（`CompositeStorage.java:55-64`）、`BasicCellInventory.extract`（`BasicCellInventory.java:406-428`）、`MEInventoryHandler.extract`（`MEInventoryHandler.java:90-96`）**没有任何一处读取 `source.player()` 或做权限判断**，`source` 仅被继续向下传给子存储。
- 在整个 1.21.1 AE2 源码树里搜索 `Security` / `ISecurityGrid` / `SecurityService` / `getSecurityLevel`：**只命中 javadoc 与包名，没有任何安全服务实现类**（唯一 `security_station` 命中是 `assets/ae2/models/item/security_station.json:2` 一个模型文件）。
- 结论：`ofPlayer` 与 `empty()` 在**存储层**可达行为上**没有区别**；「安全终端校验」这条理由在本版本源码里**找不到支撑**。→ 结论标 **未核实**（安全校验可能存在于我未覆盖的其它层，例如终端菜单层而非存储层；但 `Payments` 走的是存储层，不受其保护）。
- 附带结论：`Payments.java:74-76` 的注释属于**未经验证的 API 假设**，是版本脆弱点（见 §8）。

### 4.3 背包通道怎么扣物品

`payFromInventory`（`Payments.java:200-229`）：

1. 先调 `canPayFromInventory`（`:201`），内部 `countInInventory` 逐槽累加（`:232-244`），任一材料不足即 `false`。
2. 创造模式 → `true` 但不扣（`:204-206`）。
3. 逐材料：`remaining = need.getCount()`，循环 `slot < inventory.getContainerSize()`，命中 `stack.is(need.getItem())` 就 `take = min(remaining, stack.getCount())`、`stack.shrink(take)`、`remaining -= take`（`:212-221`）。
4. 任一材料 `remaining > 0` → **直接 `return false`**（`:222-225`）。
5. 全部成功 → `inventory.setChanged()`（`:227`）→ `true`。

| 检查项 | 结论 | 证据 |
|---|---|---|
| 用的扣减 API | `ItemStack#shrink(int)` + `Inventory#setChanged()`，**没有**用 `Inventory#removeItem` / `clearOrCountMatchingItems` | `Payments.java:219,227` `[确认]` |
| 匹配依据 | **仅 `stack.is(item)`**，逐字节忽略 NBT / 数据组件 | `Payments.java:215,236` `[确认]` |
| 扫描范围 | `inventory.getContainerSize()`，**不是 36** —— 1.21 的 `Inventory` 容器含主背包 36 + 盔甲 4 + 副手 1 = 41 格，因此**盔甲与副手也会被扣** | `Payments.java:213,234` `[确认]`（`getContainerSize` 用法）+ `[推断]`（41 格的具体构成未在本次审计中打开 MC 源码逐行核对，标 **未核实**） |
| 槽位越界 | 无：`slot < getContainerSize()` 严格小于 | `Payments.java:213` `[确认]` |
| 扣完不清理空槽 | `shrink` 到 0 会得到 `ItemStack.EMPTY` 语义（count=0 即空栈），无需额外处理 | `Payments.java:219` `[推断]` |

### 4.4 原子性：两通道都要求整单成功，具体怎么保证

**这是本次审计的核心，结论：ME 通道有「预检 + 回滚」两级保证；背包通道有「预检 + 不可达断言」；但整体流程仍存在 3 条会导致「材料已扣、等级未升」的真实路径。**

#### ME 通道的保证（`Payments.java:113-151`）

- **阶段 1（全量 SIMULATE 预检，`:113-129`）**：逐项 `extract(key, need, SIMULATE, source)`，`available < need` 立即 `return false`。此时**一格都没扣**。`[确认]`
- **阶段 2（全量 MODULATE 真扣 + 失败回滚，`:131-150`）**：
  - 某项 `got < need` → 若 `got > 0` 先把**本项**已扣的 `insert` 回去（`:142-144`）→ 再 `rollback(...)` 把**之前成功的项逆序 insert 回去**（`:145`）→ `return false`。`[确认]`
  - `rollback`（`:155-164`）逆序 `insert`，残留 `leftover > 0` 只打 `LOGGER.warn`，**不再尝试其它补偿**。`[确认]`
- 因此「扣了一半就失败」的路径在 ME 通道内被覆盖，前提是 `insert` 能成功。

**但 ME 通道的原子性有 4 个残留缺口**：

1. **回滚不保证「物资归位」只保证「数量归位」**：`insert` 会重新按优先级落库，扣出时来自 A 驱动器（优先级高），回滚时可能落进 B 驱动器或另一张盘。数量对、位置错。`[确认]`（`NetworkStorage.extract:182-193` 按 `priorityInventory.descendingMap()` 取；`insert:93-143` 两趟不同顺序）
2. **阶段 1 → 阶段 2 之间不是事务**：两次调用之间网络可被并行改动（同 tick 的其它机器/玩家、`mountsInUse` 递归保护返回 0 的瞬间）。代码在 `:141-147` 承认了这一点并只做了回滚，没有锁。`[确认]`
3. **`insert` 可能整体失败（返回 `amount` 表示一个都没插进去）**，此时物资**直接蒸发**，只有一条 warn 日志。`[确认]`（`Payments.java:158-162`）
4. **SIMULATE 的返回值被当成「可提取量」用对了，但 `extract` 的实现允许返回 < amount 而不报错**；阶段 1 用 `<` 判足额是正确的。`[确认]`，此处无 bug。

#### 背包通道的保证（`Payments.java:200-229`）

- 先 `canPayFromInventory` 全量校验（`:201`），再逐项扣。
- 逐项扣的中途失败（`:222-225`）**直接 `return false`，不做任何回滚**——注释自称「理论上不可达（canPay 已确认整单够付）」。`[确认]`
- 该断言在**单线程内成立**（同一个 `Player` 的 inventory 在两次调用之间不会被别人改），因此实务上安全。`[推断]` 但若未来引入异步/并发调用，这里就是裸的「扣一半」。`[推断]`

#### **整体的原子性漏洞（最重要的发现）**

`pay` 返回 `true` 之后，`tryUpgrade` 还有 3 个**可能失败或抛异常的步骤，且都没有退款**：

| # | 漏洞 | 证据 | 后果 |
|---|---|---|---|
| **A1** | `pay` 成功后 `UpgradeTree.idOf(node.id())` 返回 `null` → `return false`，**材料已扣、等级未写、无退款** | `PowerCoreBlockEntity.java:1189`（付钱）→ `:1197-1201`（判空后直接 return） | 玩家白付一套材料 |
| **A2** | `this.levels.setLevel(...)` 抛异常 → 材料已扣，异常上抛 | `PowerCoreBlockEntity.java:1202`；`UpgradeLevels.java:64-67` → `UpgradeLevelData.java:142-151` 在 `id == null` 或 `isEmpty` 时抛 `IllegalArgumentException` | 若抛，服务端该 tick 异常，材料丢失 |
| **A3** | `setChanged()` / `markForUpdate()` 之间若异常（如 BE 已 `isRemoved`），等级写入可能未持久化 | `PowerCoreBlockEntity.java:1203-1204` `[推断]` | 材料扣了，存档未落 |

补充：`UpgradeBuyRequestHandler` 侧还有一种「白扣」——`core.tryUpgrade` 返回 `false` 时 handler 只发 `NOT_PURCHASABLE`，**但 `tryUpgrade` 在 `pay` 成功后返回 false 的那条路径（A1/A2）不回滚**。`[确认]`（`UpgradeBuyRequestHandler.java:90-91`）

### 4.5 退款 / 回滚：有没有、在哪

| 回滚点 | 位置 | 范围 |
|---|---|---|
| ME 阶段 2 单次失败 | `Payments.java:142-144` | 仅本项已扣部分 |
| ME 阶段 2 跨项回滚 | `Payments.java:145` → `rollback` `:155-164` | 此前所有成功项（逆序 insert） |
| 背包通道中途失败 | **无回滚**（`Payments.java:222-225` 直接 return） |
| `pay` 之后的升级写入失败 | **无回滚**（`PowerCoreBlockEntity.java:1197-1202`） |
| 玩家断线 / 服务端崩溃 | **无回滚**（无事务、无 journal、无待确认队列） |

**结论：项目里没有「事务型支付」。只有 ME 通道内部的局部补偿性回滚。整条「付钱 → 加等级」不是原子的。**

### 4.6 失败时返回什么

| 函数 | 失败返回 | 证据 |
|---|---|---|
| `pay` | `false`（且契约声称「一格都没扣」） | `Payments.java:48` javadoc、`:51-66` |
| `payFromMe` | `false`（未接网 / 无网格 / 无 storage / 任一项不足 / 回滚后） | `Payments.java:90-110,123,126,146` |
| `payFromInventory` | `false` | `Payments.java:201-202,222-225` |
| `canPayFromInventory` | `false` | `Payments.java:174-191` |
| 上层消息 | `voidcore.msg.upgrade.insufficient`（ME 与背包都凑不齐） | `PowerCoreBlockEntity.java:1189-1192`；lang `zh_cn.json:80` |

所有通道都是**布尔返回，无原因码**——「没接网」「某材料 ME 里差 1 个」「背包盔甲格被算进去了」三种失败对上层完全不可区分。`[确认]`

---

## 5. 调用点清单（全局搜索，`UpgradeCost` + `Payments`）

### `UpgradeCost`

| 文件:行 | 用途 |
|---|---|
| `logic/UpgradeCost.java:17` | record 声明 |
| `logic/UpgradeCost.java:24` | `free()` 定义（**0 调用方**） |
| `logic/Upgrade.java:19` | `costs` 字段类型 |
| `logic/Upgrade.java:28` | 兼容构造器参数 |
| `logic/Upgrade.java:33` | `of(...)` 数据类型 |
| `logic/Upgrade.java:60` | `nextCost` 返回类型（满级 `null`） |
| `logic/UpgradeTree.java:147` | `placeholderCostsForMigration` 返回类型（过渡期公开入口） |
| `logic/UpgradeTree.java:159-161` | `cost(ItemStack...)` 工厂，唯一构造实现 |
| `logic/UpgradeTree.java:264` | `costAt(Upgrade,int)` 转发到 `nextCost` |
| `blockentity/PowerCoreBlockEntity.java:16` | import |
| `blockentity/PowerCoreBlockEntity.java:1182` | 取本次升级成本（服务端真相） |
| `blockentity/PowerCoreBlockEntity.java:1189` | 交给 `Payments.pay` |
| `upgrade/server/ServerUpgradeAccess.java:11` | import |
| `upgrade/server/ServerUpgradeAccess.java:162,173-175` | 适配 `UpgradeNode` 时挂占位成本 |
| `client/PowerCoreScreen.java:349` | 客户端 GUI 用同一占位成本（**客户端也有成本副本**） |
| `logic/Payments.java:50,89,174,200,249` | 三通道 + `describe` 的入参 |

### `Payments`

| 文件:行 | 用途 |
|---|---|
| `logic/Payments.java:31` | 类声明（`final` + 私有构造，纯静态工具类） |
| `logic/Payments.java:62` | `pay` 内调 `payFromMe` |
| `logic/Payments.java:66` | `pay` 内调 `payFromInventory` |
| `logic/Payments.java:201` | `payFromInventory` 内调 `canPayFromInventory` |
| `blockentity/PowerCoreBlockEntity.java:14` | import |
| `blockentity/PowerCoreBlockEntity.java:1189` | **唯一生产调用点**：`Payments.pay(player, this, cost)` |

**关键发现：`Payments` 在整个项目里只有 1 个外部调用点（`PowerCoreBlockEntity.java:1189`），而它只被 `tryUpgrade` 调用，`tryUpgrade` 又只有 2 个入口：`PowerCoreMenu#clickMenuButton`（`PowerCoreMenu.java:324`）和 `UpgradeBuyRequestHandler`（`UpgradeBuyRequestHandler.java:90`）。**

**旁注（架构风险）**：存在**两条并行的购买入口**——旧 `clickMenuButton(int id)` 通道与新的 `UpgradeBuyRequestPayload` 通道。`PowerCoreScreen.java:371-372` 已改走新包，`PowerCoreMenu.java:303-325` 的旧通道**仍可被任意客户端调用**（vanilla `ServerboundContainerButtonClickPacket` 不校验来源语义）。它虽然会经 `ServerUpgradeAccess.all()` 重新解析槽位，但**绕过了 generation 校验**。`[确认]`（`PowerCoreMenu.java:316-324` vs `UpgradeBuyRequestHandler.java:60-67`）

---

## 6. AE2 官方源码核验（1.21.1 分支）

源码根：`X:\AI\AI对话\我的世界模组开发\参考模组\Applied-Energistics-2`

| 待核验项 | 源码结论 | 文件:行 |
|---|---|---|
| `MEStorage.extract` 签名 | `long extract(AEKey what, long amount, Actionable mode, IActionSource source)` —— 是 **default 方法，默认返回 0**；返回「实际提取量」，`amount` 是「最多抽这么多」 | `src/main/java/appeng/api/storage/MEStorage.java:86-88` |
| `MEStorage.insert` 签名 | `long insert(AEKey what, long amount, Actionable mode, IActionSource source)`，返回实际插入量，默认 0 | `MEStorage.java:74-76` |
| 堆叠上限语义 | javadoc：实现**完全忽略**堆叠上限，可 `Integer.MAX_VALUE` 进出 | `MEStorage.java:41-46` |
| 前置条件 | `checkPreconditions`：key/mode/source 非 null，`amount >= 0` | `MEStorage.java:114-119` |
| `getAvailableStacks` | `default KeyCounter getAvailableStacks()` **每次返回新建对象**，可安全持有 | `MEStorage.java:108-112` |
| `IActionSource` 构造 | `empty()`=机器基类；**`ofPlayer(Player)`**；`ofPlayer(Player, IActionHost)`；`ofMachine(IActionHost)` | `src/main/java/appeng/api/networking/security/IActionSource.java:48,55,62,69` |
| `ofPlayer` 的实现 | `new PlayerSource(player, null)`；`PlayerSource.player()` 返回 `Optional.of(player)` | `IActionSource.java:56`；`src/main/java/appeng/me/helpers/PlayerSource.java:31,41,48` |
| `IActionSource` 的三个成员 | `Optional<Player> player()` / `Optional<IActionHost> machine()` / `<T> Optional<T> context(Class<T>)` | `IActionSource.java:81,93,104` |
| `Actionable` 取值 | **只有两个**：`MODULATE(FluidAction.EXECUTE)`、`SIMULATE(FluidAction.SIMULATE)`；另有 `of(FluidAction)`、`ofSimulate(boolean)`、`isSimulate()` | `src/main/java/appeng/api/config/Actionable.java:28-37,45,52,60` |
| 「多少物品」怎么表示 | **不是 `KeyCounter` 单独承担**：`AEKey` 只表示「是什么」（`API.md:37`「Keys do not have counts」）；`GenericStack(AEKey what, long amount)` 才表示「是什么 + 多少」；`KeyCounter` 是 `AEKey -> long` 的多条目容器 | `src/main/java/appeng/api/stacks/GenericStack.java:35`；`KeyCounter.java:46,96,124,219`；`API.md:37-40` |
| `IAEStack` 是否存在 | **不存在**（1.18 起移除）；`API.md:248,256` 明写被 `GenericStack, AEKey` 取代。全源码仅 `ICraftingInventory.java:26` 的注释残留 | `API.md:248-270` |
| `AEItemKey.of(ItemStack)` | `@Nullable`，空栈返回 `null`，否则 `new AEItemKey(stack.copy())` | `src/main/java/appeng/api/stacks/AEItemKey.java:67-74` |
| `AEItemKey` 的相等性 | 构造时 `ItemStack.hashItemAndComponents(stack)`；`equals` 用 `ItemStack.isSameItemSameComponents` | `AEItemKey.java:61,106` |
| `AEItemKey.matches(ItemStack)` | `!stack.isEmpty() && ItemStack.isSameItemSameComponents(this.stack, stack)` → **含数据组件** | `AEItemKey.java:122-124` |
| `IStorageService.getInventory()` | `MEStorage getInventory()` | `src/main/java/appeng/api/networking/storage/IStorageService.java:41` |
| `IGrid.getStorageService()` | `default IStorageService getStorageService() { return getService(IStorageService.class); }` | `src/main/java/appeng/api/networking/IGrid.java:140-141` |
| `NetworkStorage.extract` | 按优先级 `descendingMap()` 累加，`mountsInUse` 时返回 `0` | `src/main/java/appeng/me/storage/NetworkStorage.java:173-201` |
| `BasicCellInventory.extract` | MODULATE 才 `remove`/`put` 并 `saveChanges()` | `src/main/java/appeng/me/cells/BasicCellInventory.java:406-428` |
| `CompositeStorage.extract` | 按 `what.getType()` 分发；MODULATE 后置 `forceCacheRebuild` | `src/main/java/appeng/me/storage/CompositeStorage.java:55-64` |
| `MEInventoryHandler.extract` | 仅做白/黑名单过滤，然后转发 | `src/main/java/appeng/me/storage/MEInventoryHandler.java:90-96` |
| `StorageHelper.poweredExtraction` | 内含 `extractAEPower(...PowerMultiplier.CONFIG)` 扣电——**`Payments` 不用它是正确决策** | `src/main/java/appeng/api/storage/StorageHelper.java:84-116`（尤其 `:94-101`） |
| 安全服务类 | **源码树内未找到** `SecurityService` / `ISecurityGrid` / `getSecurityLevel` 实现；`grep -i security` 仅命中 javadoc/包名/一个模型 json | 全树 grep 结果（`assets/ae2/models/item/security_station.json:2`） |

**核验结论**：`Payments` 用到的 6 个 AE2 API（`MEStorage.extract/insert`、`IActionSource.ofPlayer`、`Actionable`、`AEItemKey.of`、`IGrid.getStorageService/getInventory`）**签名全部正确、在当前版本存在**。`Payments.java:74-76` 关于「安全终端校验」的行为断言**未被源码支持**（见 §4.2）。

---

## 7. 现有成本能否满足需求（逐条判定）

| # | 需求 | 能/不能 | 证据 |
|---|---|---|---|
| 1 | 多个物品成本 | **能（结构层）/ 不能（数据层）** | 结构：`UpgradeCost(List<ItemStack>)` `UpgradeCost.java:17` + `cost(ItemStack...)` `UpgradeTree.java:159-161` —— 类型上完全支持。数据层：唯一生产点硬编码单物品 `UpgradeTree.java:154`，数据包无 `cost` 字段（`upgrade_node/*.json` grep `cost` 无匹配），且无 Codec `UpgradeCost.java:17-26` |
| 2 | **物品标签**（`#forge:ingots/iron`） | **不能** | ① 字段是 `ItemStack`，无法承载标签：`UpgradeCost.java:3-4,17`（无 `Ingredient`/`TagKey` import）；② ME 通道用 `AEItemKey.of(need)` 锁定**具体 key**，`extract(key, ...)` 无法按标签批量取：`Payments.java:120,124` + `MEStorage.java:86`（签名是单一 `AEKey`）；③ 背包通道 `stack.is(need.getItem())` 也只比具体物品：`Payments.java:215`。**要支持标签必须把 `ItemStack` 换成 `Ingredient`/`HolderSet`，并把 ME 通道改成 `getAvailableStacks()` 遍历 + 逐 key 匹配** |
| 3 | 不同等级不同成本 | **能（接口）/ 不能（现实）** | 接口：`costs.get(level)` 就是「逐级不同」，`Upgrade.java:10-11,60-65`。现实：`placeholderCosts` 每级都塞同一个 `flint × 1`，`UpgradeTree.java:151-157`（循环体内无 `i` 项参与构造） |
| 4 | 整合包替换材料 | **不能** | 成本来源是编译期常量 `PLACEHOLDER_COST_ITEM`（`UpgradeTree.java:87`）+ `BuiltInRegistries.ITEM` 直查（`:165`）；无 Codec 无法进数据包（`UpgradeCost.java:17-26`）；`ServerUpgradeAccess.java:157-158` 自认「成本数据化是后续独立的一步」。整合包唯一可改的是 `VoidCoreConfig.Params` 的数值（`VoidCoreConfig.java:115-124`），**不含任何材料表** |
| 5 | 非物品资源（AE / 能量） | **不能** | `UpgradeCost` 只有 `List<ItemStack>`，`UpgradeCost.java:17`。ME 通道传的是 `AEItemKey`（物品专用），`Payments.java:120`。虽然 AE2 的 `AEKey`/`GenericStack` 本身能表达流体/能量（`GenericStack.java:35`、`AEKeyType.fluids()` `AEKeyType.java:103`），但本项目的成本模型**完全没有为非物品留口**。若要做 AE 收费，正确 API 是 `grid.getEnergyService().extractAEPower(amt, mode, pm)`（`IEnergyService` / `EnergyService.java:272`）而不是 `MEStorage`——当前代码里不存在这条路径 |
| 6 | 未知标签 / 负数 / 空成本的**加载期**诊断 | **不能** | ① `UpgradeTreeValidator` **完全没有成本相关规则**（grep `cost` 在 `UpgradeTreeValidator.java` 中 0 匹配，34 条规则全是拓扑/前置/era）；② 未知物品 id 只打 `LOGGER.warn` 并**降级成 `ItemStack.EMPTY`**，`UpgradeTree.java:166-169`；③ 负数/零数量**无任何校验**（`new ItemStack(item, count)` 不检查 `UpgradeTree.java:170`，且 `Payments` 对空项一律 `continue` 跳过 `Payments.java:116-119,182-185,209-211`）。→ 见 §8 的第一条严重问题 |

**能/不能统计：2 能（#1 结构层、#3 接口层）/ 4 不能（#2、#4、#5、#6）。若按「是否已具备可用的数据驱动能力」严格计，则 0 能 / 6 不能。**

---

## 8. 发现的坑与风险

### 🔴 P0-1：未知物品 id 会让升级**免费**（静默降级成空需求）

- 链路：`UpgradeTree.stack()` 解析不到物品 → `return ItemStack.EMPTY`（`UpgradeTree.java:166-169`）→ `UpgradeCost` 里装着空栈（`:154`）→ `Payments.pay` 判 `cost.items().isEmpty()` 为 **false**（列表非空，`:57`）→ `payFromMe` 里 `need.isEmpty()` 命中 `keys.add(null); continue`（`:116-119`）→ 阶段 2 `key == null` 也 `continue`（`:136-138`）→ **`return true`（`:151`）= 支付成功**。
- 背包通道同理：`canPayFromInventory` 跳过空项（`:182-185`）、`payFromInventory` 跳过空项（`:209-211`）。
- 触发条件（`[推断]`）：① 某整合包用 KubeJS/数据包移除了该物品；② 注册表在 `Holder` 初始化时尚未冻结（`UpgradeTree.java:96-102` 的懒初始化本意就是躲这个，但若首个调用发生在注册表冻结前的某条路径，就会永久缓存 EMPTY）；③ 未来把 `PLACEHOLDER_COST_ITEM` 换成 AE2 物品而 AE2 缺失（但 toml 是硬依赖，概率低）。
- 影响：**整个成本表静默失效，所有升级变成 0 成本**，且只在日志里留一条 `warn`（`UpgradeTree.java:167`）。
- 互证：`GenesisHandler.java:89-96` 对同类问题（材料解析失败）会明确 `warn` 数量不足，说明项目内部对这一模式有更好的处理先例。

### 🔴 P0-2：付钱之后、等级落盘之前存在 3 条无退款路径

见 §4.4 表格 A1/A2/A3。最直接的一条：`PowerCoreBlockEntity.java:1189` 已完成扣料，`:1197-1201` 若 `idOf` 返回 null 就直接 `return false`，**注释自己承认「材料已扣」**（`:1196`）。
- 缓解建议方向（不改代码，仅结论）：把 `idOf` 判空提到 `pay` **之前**；或 `pay` 返回一个可回滚的票据对象。

### 🟠 P1-3：`UpgradeCost` javadoc 明令「禁止依赖 NBT / 数据组件」，但 ME 通道**实质依赖**了

- javadoc：`UpgradeCost.java:9-10`「**禁止**依赖 NBT / 数据组件做判定」。
- 违反点：`AEItemKey.of(need)` 在构造时就固化 `ItemStack.hashItemAndComponents(stack)`（`AEItemKey.java:61`），而 `extract` 用的 key 相等性走 `ItemStack.isSameItemSameComponents`（`AEItemKey.java:106,123`）。
- 后果：**两条通道对同一个「打火石」的判定不一致**——
  - ME 网络里存着一个附魔/损坏变体的打火石 → `AEItemKey` 不匹配 → **算作不足**；
  - 玩家背包里放着同一个附魔/损坏变体的打火石 → `stack.is(item)` 匹配 → **算作够付**。
- 这不是「禁止依赖」而是「依赖了但只在一条通道上」，属于**契约与实现的隐性冲突**。当前成本是 `flint`（无组件的简单物品）所以暂不暴露；一旦成本换成有耐久/附魔/NBT 的物品（AE2 的 `fluix_crystal` 无 NBT 尚可，但 `charged_certus_quartz_crystal` 之类、或任何第三方模组带组件的物品）就会立刻表现为「背包能付、ME 不能付」的玩家投诉。`[确认]`（源码级）+ `[推断]`（玩家可感知表现为推断）

### 🟠 P1-4：`Payments.java:74-76` 的「AE2 安全终端校验」是未经验证的假设

- 断言：「`ofPlayer` 是**必须**的，它触发 AE2 的安全终端/权限校验」「不能用 `empty()`，会被当作机器，可能绕过权限」。
- 源码事实：存储层的 4 个 `extract` 实现（`NetworkStorage.java:173-201`、`CompositeStorage.java:55-64`、`BasicCellInventory.java:406-428`、`MEInventoryHandler.java:90-96`）**都不读 `source.player()`**，`source` 只是继续下传；全树 grep 找不到 `SecurityService`/`ISecurityGrid` 实现类。
- 结论：行为上 `ofPlayer` 与 `empty()` 在**本项目走的这条路径上等价**；注释给出的理由在 1.21.1 源码里**找不到支撑**。→ **未核实**（安全校验可能存在于终端菜单层，但 `Payments` 不经过那层）。
- 风险等级：**语义风险 > 行为风险**。用 `ofPlayer` 本身是更保守的选择（也保留了 `AEStats` 统计埋点，见 `StorageHelper.java:104-108`），但注释不能作为「权限已被校验」的依据——**当前代码没有任何 AE 侧权限校验**，若未来有「多人共用网络」的需求，这里是裸的。

### 🟠 P1-5：成本在**两处**各自构造，存在双真相

- 服务端：`ServerUpgradeAccess.java:160-164` → `placeholderCosts(maxLevel)`
- 客户端：`PowerCoreScreen.java:348-350` → `UpgradeTree.placeholderCostsForMigration(node.maxLevel())`
- 两处**都调用同一个函数**，所以当前不会不一致（`[确认]`）。但成本未经网络包传输，客户端是**本地重算**的。
- 风险：成本一旦数据化，若数据只发服务端而客户端仍本地重算（或反之），GUI 会显示一个价格、实际扣另一个价格。`UpgradeNodeCodec.STREAM_CODEC`（`UpgradeNodeCodec.java:113-176`）当前**没有成本字段**，即网络包结构也没预留。

### 🟡 P2-6：背包通道会扣**盔甲格与副手格**

`Payments.java:213,234` 用 `inventory.getContainerSize()` 而非 36。1.21 的 `Inventory` 容器为 36 主 + 4 盔甲 + 1 副手，因此穿着盔甲的玩家其盔甲会被当材料扣走。`[确认]`（调用方式）/ `[未核实]`（41 格的具体构成未在本次审计中逐行核对 MC 源码）。若成立，这是「升级顺手把钻石胸甲吃了」级别的玩法事故。

### 🟡 P2-7：`Stack#shrink` 扣减后没有「先扣哪一格」的策略，且优先扣**前**面的槽位
`Payments.java:213` 从 `slot = 0` 开始，即优先扣快捷栏/背包靠前格，而非优先扣副手/盔甲。这缓解了 P2-6（盔甲格序号靠后），但一旦前置格不足就会扣到装备。`[确认]`

### 🟡 P2-8：两条并行的购买入口，旧入口绕过 generation 校验
`PowerCoreMenu.clickMenuButton`（`PowerCoreMenu.java:303-325`）仍可被客户端直接触发（vanilla 按钮包），它用 `ServerUpgradeAccess.all()` 的**当前**槽位解析，因此不会买错节点，但**不会拒绝「界面已过期」**。`UpgradeBuyRequestHandler` 精心设计的 generation 校验（`:60-67`）在这条路上被完全跳过。`[确认]`

### 🟡 P2-9：`nextCost` 把「数据不全」和「已满级」压成同一个 `null`
`Upgrade.java:61`。成本数据化后若数据包少写一级，玩家会看到「已满级」而非「配置错误」，且无日志。`[确认]`（代码）+ `[推断]`（未来场景）

### 🟡 P2-10：`describe()` 用 `stack.getItem()` 拼 tooltip，未本地化
`Payments.java:249-258` 直接 `sb.append(stack.getItem())` → 输出 `minecraft:flint` 这种注册名。可用于日志，不宜直接进 GUI（当前也确实没有 GUI 调用点，grep `Payments.describe` 无匹配）。`[确认]`

### ⚪ P3-11：`free()` 是死代码，且语义上会让「纯前置节点」白拿
`UpgradeCost.free()` 0 调用方（`[确认]`）；但一旦使用，`nextCost` 会返回非 null 成本（`Upgrade.java:64`），`pay` 直接 `true`（`Payments.java:57-59`），`tryUpgrade` 会正常等级 +1。行为是对的，但「isMaxed 判定」与「成本为空」是两个正交概念，当前用 `null` 一个值同时表达，容易在未来混淆。

### ⚪ P3-12：AE2 API 版本脆弱点清单
| 脆弱点 | 依据 | 失效方式 |
|---|---|---|
| `MEStorage#extract` 的 `IActionSource` 参数 | `MEStorage.java:86`（当前是 `default` 方法） | 上游若改为抽象或改签名，compileOnly 编译期即报错（**这是好事**，能被 D 环抓到） |
| `IActionSource.ofPlayer` 静态工厂 | `IActionSource.java:55` | 上游改动则 `Payments.java:111` 编译失败 |
| `Actionable` 只有 2 个值 | `Actionable.java:28-37` | 若上游加第三值（如 `SIMULATE_STRICT`），现有 `switch` 无覆盖风险（本项目没写 switch，风险低） |
| 安全语义（`ofPlayer` 是否真校验） | 见 P1-4 | **静默失效**：编译不报错、运行不报错，只是「以为有权限保护其实没有」 |
| `AENetworkedBlockEntity` 基类 | `PowerCoreBlockEntity.java:10,61` | AE2 改包名/基类即崩，且这是**非 API 包**（`appeng.blockentity.grid`，不在 `appeng.api.*` 下），属于高脆弱依赖 `[确认]` |
| `AEItemKey.of` 的组件敏感相等性 | `AEItemKey.java:61,106,123` | 上游若改成只比 item，P1-3 的不一致**反而消失**；但不能依赖这种偶然 |

---

## 9. 未核实项清单（明确列出，未编造）

1. **`Inventory#getContainerSize()` 在 1.21.1 是否返回 41（含盔甲+副手）** —— 本次未打开 MC 源码逐行核对，P2-6 的严重度待确认。
2. **AE2 1.21.1 是否存在任何存储层权限校验** —— 全树 grep 未找到安全服务实现类；但可能存在于我未覆盖的生成/反编译差异中，故标「未核实」而非「不存在」。
3. **`ae2:fluix_crystal` / `ae2:charged_certus_quartz_crystal` 是否带数据组件** —— 未核对注册代码，故 P1-3 的实际触发时点未定。
4. **`ServerUpgradeAccess.CACHE` 的线程安全性在真实运行时的表现** —— `AtomicReference` 单槽缓存的「最坏算两遍」论证（`ServerUpgradeAccess.java:100-106`）未压测。
5. **`PowerCoreBlockEntity` 的 `markForUpdate()` 与 `setChanged()` 在异常路径下的持久化保证** —— 未读完整实现，A3 仅为推断。
6. 本次审计**未运行任何构建或测试**（按任务约束，构建由 D 环负责）。

---

## 10. 结论摘要

1. **成本模型是占位级的**：9 节点 / 17 等级的每一级都是 `minecraft:flint × 1`，全部来自 `UpgradeTree.java:87,154` 一处硬编码；无 Codec，无法数据包化，无法做整合包替换。
2. **6 条需求：2 条结构上能（多物品、逐级不同），4 条明确不能（标签、整合包替换、非物品资源、加载期诊断）；若按「可用的数据驱动能力」严格计则 6 条全不能。**
3. **支付流程的 ME 通道设计是扎实的**（SIMULATE 预检 + MODULATE 真扣 + 逆序回滚，`Payments.java:113-164`），AE2 API 用法经源码核验**全部正确**。
4. **最严重的问题是 P0-1（未知物品 id → 免费升级）与 P0-2（付钱后无退款路径）**；两者都不报错、不打错误日志，只在极端条件下暴露，属于「上线后才炸」的类型。
5. **`Payments.java:74-76` 的「AE2 安全终端校验」是未经源码验证的假设**，本项目当前**没有** AE 侧权限保护。
6. 本报告**未改动任何源码**，仅新增 `docs/reports/UPGRADE_COST_AUDIT.md`。
