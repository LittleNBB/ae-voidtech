# UpgradeCost 与支付流程审计

- 日期：2026-11-28
- 方法：读项目源码 + 读 AE2 官方源码（`1.21.1` 分支，commit `67d2a9b08`）
- **本报告不改任何代码**

---

## 0. 结论摘要

| # | 发现 | 严重度 |
|---|---|---|
| 1 | **背包支付通道存在原子性缺陷**：成本含同一物品多条时，可能扣了料却不升级 | 🔴 **高** |
| 2 | `UpgradeCost` 无法表达物品标签 → **整合包无法替换材料** | 🟡 中（数据化阻塞项） |
| 3 | `UpgradeCost` 没有 Codec → 无法数据包化 | 🟡 中（数据化阻塞项） |
| 4 | 当前全部成本是 `minecraft:flint × 1` 占位 | ℹ️ 已知 |
| 5 | ME 通道的原子性实现是正确的（SIMULATE → MODULATE → 失败回滚） | ✅ |

---

## 1. 当前 `UpgradeCost` 定义

`src/main/java/dev/voidcore/logic/UpgradeCost.java`（全文 30 行）：

```java
public record UpgradeCost(List<ItemStack> items) {
    public UpgradeCost {
        items = List.copyOf(items);
    }
    public static UpgradeCost free() {
        return new UpgradeCost(List.of());
    }
}
```

| 项 | 现状 | 评价 |
|---|---|---|
| 多物品 | ✅ `List<ItemStack>` | 支持 |
| 数量 | ✅ `ItemStack.getCount()` | 支持，但是 `int` |
| **物品标签** | ❌ 只有 `ItemStack`（具体物品） | **不支持整合包替换** |
| Codec | ❌ 没有 | 无法数据包化 |
| NBT / 组件 | 明确禁止（javadoc） | 设计合理，但与 `ItemStack.CODEC` 的默认行为需协调 |

**javadoc 原话**：

> 只用 item + count：{@code ItemStack} 里 {@code getCount()} 是需求量，
> **禁止**依赖 NBT / 数据组件做判定（便于背包与 ME 网络两种支付通道共用）。

这条约束很关键——它意味着**即使引入 `ItemStack.CODEC`，也必须只取 item + count，
丢弃组件**，否则 ME 通道（按 `AEKey` 匹配，不认组件）与背包通道（按 `is()` 匹配）
会出现不一致。

---

## 2. 成本从哪来

`src/main/java/dev/voidcore/logic/UpgradeTree.java`：

```java
private static final String PLACEHOLDER_COST_ITEM = "minecraft:flint";

// :110-128 全部节点都用 placeholderCosts
new Upgrade(BANDWIDTH, 3, placeholderCosts(3)),
new Upgrade(CONTACT, 3, placeholderCosts(3)),
...
```

`placeholderCostsForMigration(int maxLevel)`（M2-020 加的过渡入口）：
每个等级都是 `flint × 1`。

**结论**：当前所有成本都是占位，没有真实设计。

---

## 3. 支付流程（`Payments.java`，259 行）

### 3.1 双通道顺序

```java
// :50 pay()
// 通道 1：ME 网络（payFromMe）
// 通道 2：背包（payFromInventory）
```

ME 优先，失败回退背包。

### 3.2 ME 通道——**实现正确**

| 阶段 | 代码 | 说明 |
|---|---|---|
| 预检 | `:113-124` 逐项 `extract(..., SIMULATE, ...)` | 不改动网络 |
| 真扣 | `:131-140` 逐项 `extract(..., MODULATE, ...)` | 若某项不足 → 回滚 |
| 回滚 | `:143` / `:155 rollback()` 用 `insert` 塞回 | 已扣的全退回 |

**回滚覆盖性是完整的**（复查 `:141-147`）：

```java
long got = storage.extract(key, need, Actionable.MODULATE, source);
if (got < need) {
    if (got > 0L) {
        storage.insert(key, got, Actionable.MODULATE, source);   // 先把刚扣的塞回
    }
    rollback(storage, source, takenKeys, takenAmounts);           // 再回滚之前的
    return false;
}
```

两个回滚点都覆盖到了：**本项已扣部分** + **之前各项全部**。
`pay()`（`:62-66`）在 ME 失败后继续尝试背包也是安全的——那时 ME 已经回滚干净。

**AE2 源码核验**（`src/main/java/appeng/api/storage/MEStorage.java:86`）：

```java
default long extract(AEKey what, long amount, Actionable mode, IActionSource source) {
    return 0;
}
```

签名确认：`(AEKey, long, Actionable, IActionSource) → long`。返回「实际提取量」。
`Actionable.SIMULATE` 不改状态，`MODULATE` 真扣。这正是两阶段提交的基础。

> **项目还有一条重要注释**（`Payments.java:26`）：
> 「**不要**用 `StorageHelper.poweredExtraction`：它会按 `PowerMultiplier.CONFIG` 计电」。
> 这是个真实的坑，已经避开。

### 3.3 背包通道——🔴 **存在原子性缺陷**

```java
// :200 payFromInventory
if (!canPayFromInventory(player, cost)) return false;   // 先整单校验
for (ItemStack need : cost.items()) {
    int remaining = need.getCount();
    for (slot...) { ... stack.shrink(take); remaining -= take; }
    if (remaining > 0) {
        // 理论上不可达（canPay 已确认整单够付）。保守返回失败，不冒险"扣一半"。
        return false;                                    // ← 这里没有回滚
    }
}
```

**缺陷复现**：

```
cost.items() = [ (flint, 8), (flint, 8) ]     ← 同一物品两条记录
玩家背包     = flint × 10

canPayFromInventory:
  条目1 (flint,8)：countInInventory = 10 >= 8 → 通过
  条目2 (flint,8)：countInInventory = 10 >= 8 → 通过   ← 独立检查，没有累加需求
  ⇒ 返回 true

payFromInventory:
  条目1：扣 8，背包剩 2
  条目2：需要 8，只剩 2 → remaining=6 → return false

结果：玩家被扣 8 个，升级失败，且没有回滚
```

**根因**：`canPayFromInventory`（`:186`）对每条记录**独立**检查
`countInInventory(inventory, need) < need.getCount()`，
**没有按物品 id 累加需求**。

**触发条件**：`cost.items()` 里出现同一物品的两条记录。
当前占位成本是 `[flint×1, flint×1, flint×1]`（每个等级一条，但同一等级只有一条），
所以**当前不会触发**。但一旦：
- 数据包作者写了两条同物品记录
- 或成本数据化后自动生成合并错误

就会触发。

**注释本身的判断也是错的**：`// 理论上不可达` —— 它以为 `canPay` 已经保证，
但 `canPay` 的保证是有缺陷的。

---

## 4. 六条需求的可行性判定

| # | 需求 | 现状 | 阻塞点 |
|---|---|---|---|
| 1 | 多个物品成本 | ✅ 能 | 无 |
| 2 | **物品标签** | ❌ **不能** | 需引入 `TagKey` / `HolderSet` |
| 3 | 不同等级不同成本 | ✅ 能（`costs.get(level)`） | 无 |
| 4 | **整合包替换材料** | ❌ 不能 | 依赖 #2 + Codec + 条件机制 |
| 5 | 非物品资源（AE / 能量） | ❌ 不能 | 当前 `UpgradeCost` 只有 `ItemStack` |
| 6 | 加载期诊断 | ❌ 无 | 需在校验器加成本规则 |

**结论：6 条里只有 2 条当前能满足。成本数据化必须先解决标签与 Codec。**

---

## 5. 发现的坑

| # | 坑 | 说明 |
|---|---|---|
| 1 | **背包支付无回滚** | 见 §3.3，🔴 必须修 |
| 2 | `canPay` 未按物品累加需求 | 缺陷 #1 的根因 |
| 3 | **ME 与背包的匹配语义不一致** | ME 用 `AEKey`（不含组件）；背包用 `stack.is(item)`（也不比组件）。**当前一致**，但若未来引入组件就会分裂 |
| 4 | `StorageHelper.poweredExtraction` 会计电 | 已在注释中标注避开（`Payments.java:26`） |
| 5 | ~~背包扣减不检查 setChanged 时机~~ | **此条经复查撤回**：`payFromInventory` 先调 `canPayFromInventory` 整单校验，正常路径下 `remaining > 0` 不会发生，所以 `setChanged()` 的位置在正常路径上是正确的。它只在缺陷 #1 的异常场景下才会出问题，不构成独立缺陷 |

> **撤回说明**：本审计初稿把「`setChanged` 只在成功后调用」列为独立缺陷 #5，
> 复查 `Payments.java:200-229` 后确认这是错的——正常路径下 `remaining > 0` 不可达，
> 所以 `setChanged()` 的位置没问题。这条缺陷只在缺陷 #1 触发时才连带出现，
> 不是独立问题。**保留此更正记录，避免后续读者被初稿误导。**

---

## 6. 对成本数据化的直接要求

由本审计推出，下一阶段的设计**必须**满足：

| # | 要求 | 依据 |
|---|---|---|
| 1 | 成本项要能表达「具体物品」或「标签」 | 需求 #2 / #4 |
| 2 | 必须有 Codec（能数据包化） | 需求 #4 |
| 3 | **同一物品 / 重叠标签的需求必须合并后校验** | 修复缺陷 #1 |
| 4 | 背包通道必须有回滚，或改成「先算总量 → 再一次性扣」 | 修复缺陷 #1 |
| 5 | 加载期必须诊断：未知标签、负数、空成本、**重叠物品** | 需求 #6、缺陷 #1 预防 |
| 6 | 数量用 `int` 还是 `long` 待定 | 后期大数值可能需要 `long` |

> 第 3 条与第 5 条是**同一个问题的两面**：运行时合并，还是加载期拒绝重叠？
>
> 建议**两者都做**：加载期对「完全相同的物品」报错（作者写重了是笔误），
> 运行时对「标签展开后重叠」合并（这是合法但需要正确计算的情况）。

---

## 7. 未核实项

| # | 项 | 为什么未核实 |
|---|---|---|
| 1 | `ItemStack.CODEC` 是否需要 `RegistryOps` | 已交由 `COST_DATAFORM_RESEARCH.md` 调研 |
| 2 | `TagKey` vs `HolderSet` 哪个更适合 | 同上 |
| 3 | `Ingredient` 在 1.21.1 的 Codec 支持 | 同上 |
| 4 | NeoForge `ConditionalOps` 能否用于成本替换 | 同上 |
| 5 | 缺陷 #1 是否在实际游玩中被触发过 | 需实机；当前占位成本不会触发 |
