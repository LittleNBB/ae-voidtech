# 测试覆盖缺口分析（P2-C3）

> **时效：B 局部过期（数字已失真，方法仍有效）** · 分析 2026-11-30 · 复核 2026-12-06
>
> 🔴 **文中「897 用例」已被取代**：实测 **1080 个 @Test / 66 个文件**（基线 `cc8eae2`）。
> **新增缺口（2026-12-06）**：`src/test` 下**没有 `structure` 包** —— 
> 三套多方块蓝图（球体 49³、转换环 69×64×52、编织环 36×71×72）的几何、成型判定、
> 补装逻辑**全部零自动化测试**，只能实机验。这是当前最大的测试盲区。
> **仍然有效**：包级分布方法、9 个零测试包的判定思路。
> 见 `docs/DOC_STATUS_POLICY.md` §二、§3.1。

- 日期：2026-11-30，分支 `quality/arch-env`
- 数据来源：`src/test/java` 全量清单 + 逐文件 `@Test` 计数（Unicode 源码静态统计）
- 纪律：凡与任务简报或基线文档不符处，**以代码为准**并在 §1 指出

---

## 0. 结论摘要

| # | 结论 |
|---|---|
| 1 | **简报的三条「零测试」里只有 1 条成立。** `Payments` 确实零测试；`UpgradeUnlockEvaluator` 有 **39 个**用例；`UpgradeNodeLoader` 有 4 个契约测试（源码扫描型）。 |
| 2 | **最高优先级缺口是 `Payments`**，但真正可测的不是整个类，而是 `:416-453` 那段**影子库存分配算法** —— 它是纯算术，抽出来后 100% 可测。 |
| 3 | **第二个缺口是「同一套前置规则有三份实现」**：`UpgradeUnlockEvaluator:325-360`（有 39 测试）、`UpgradeTreeScreen:996-1014`（零测试）、`:1638-1650`（零测试）。三者逻辑一致，但**无任何测试证明它们同步**，且客户端把 `max_level` 写死成 `1`（`:947`）而判定器读 `node.maxLevel()` —— 这条差异今天没暴露，明天不一定。 |
| 4 | **`UpgradeNodeLoader` 是伪缺口**：它不可测的原因是 `ResourceManager`/`JsonOps` 是 MC 类型，而非「忘了写」。它真正的覆盖手段是 C1 的 `runServer` 自检（143 个 JSON 实解析），不是 JUnit。 |
| 5 | 897 个用例里 **408 个（45.5%）集中在 `upgrade.queue` + `upgrade.queue.craft`**，而**零测试的 9 个包共 8124 行（29.3%）**。测试密度与风险不成正比。 |

---

## 1. 先校正简报（三处）

> 口径说明：简报的三条行数（445 / 393 / 292）与非空行口径一致；本组实测的总行数是
> 468 / 约430 / 327。**两个数字都对，但混用会让人以为某一方写错了。** 下文统一以
> 「非空行」引用简报数字，需要时给出总行数。

### 1.1 `UpgradeUnlockEvaluator.java` —— **不是零测试**

简报写「393 行零测试」。实测：

| 项 | 实际 |
|---|---|
| 非空行 | **393**（与简报一致 —— 简报用的是非空行口径；总行数未逐一核实，约 430） |
| 直接/间接测试 | **39 个用例**，分布在 3 个文件 |
| 关键原因（为什么容易误判） | 测试类与被测类**同包**（`dev.voidcore.upgrade`），因此**不写 `import`** —— 任何只 grep `import dev.voidcore.upgrade.UpgradeUnlockEvaluator` 的分析都会报「零引用」 |

用例分布：

| 测试文件 | 用例数 | 覆盖内容 |
|---|---|---|
| `upgrade/UpgradePipelineTest.java` | **23** | 四层顺序不可调换、隔离优先于存在性、N-of-M 端到端、`not` 先于 N-of-M、时代入口豁免、`era=0` 陷阱、判定器只读 |
| `upgrade/UpgradePurchaseGateTest.java` | 16 | 委托层（`EraLocked` / `GroupNotSatisfied` / `LevelMaxed` / `NodeDisabled`） |

具体到每个 `BlockReason` 都有断言（`assertInstanceOf(...)`）：`NodeNotFound`、`NodeDisabled`、`LevelMaxed`、`EraLocked`、`NotConditionActive`、`GroupNotSatisfied`、`Quarantined` 七种**全覆盖**（`UpgradePipelineTest.java:149-160`、`:185-240`、`:319-360`、`UpgradePurchaseGateTest.java:97-210`）。

**这条判定应当撤回。** 但它引出一个**真缺口**，见 §3.2。

### 1.2 `UpgradeNodeLoader.java` —— 是「4 个契约测试」，不是零

| 项 | 实际 |
|---|---|
| 非空行 | **292**（与简报一致；总行数实测 **327** —— 两者不是同一口径，别混用） |
| 测试形态 | **源码文本扫描**，不是行为测试 |
| 用例 | `NodeEffectPipelineContractTest.java:189-199`（`withSource` 必须转发 `effects`）、`:203-231`（两处线格式 effects 必须在 costs 之后）、`:172-186`（`withId` 转发） |

它守的是「重构时别把某个字段漏掉」，**不守「143 个 JSON 真的能解析」**。后者是另一个问题，见 §3.3。

### 1.3 `logic/Payments.java` —— 零测试成立，行数需按口径理解

| 项 | 实际 |
|---|---|
| 行数 | 简报的 **445** 与非空行口径一致；总行数实测 **468** |
| 测试 | **0** —— `src/test` 全树 grep `Payments` 只命中其它测试**注释里的提及**，无一处真实调用 |
| 分支数（约） | 24 个 `if`/`return`，含 4 个 `null` 早退、2 个回滚路径 |

---

## 2. 现状：897 用例的分布

### 2.1 按包（手工静态统计，合计 897）

| 包 | 测试文件 | 用例 | 主代码净行（基线 §2.2） | 测试密度评价 |
|---|---|---:|---:|---|
| `upgrade.queue.craft` | 13 | **224** | — | 最厚 |
| `upgrade.queue` | 12 | **184** | — | 最厚 |
| `modifier` | 9 | 172 | 1 761 | 1.76 测试比，最健康 |
| `upgrade`（本体） | 9 | 129 | — | 好 |
| `logic` | 5 | **71** | 1 750 | ⚠ **看着不少，但 `Payments` 占 468 行零覆盖** |
| `upgrade.layout` | 4 | 50 | — | 好（含 golden） |
| `upgrade.client` | 2 | 40 | — | 只有状态机 + 几何 |
| `upgrade.net` | 2 | 12 | — | 预算/契约型 |
| `menu` | 1 | 9 | 1 107 | ⚠ 只测 `BitPacking` 算术 |
| `parts` | 1 | 6 | 370 | 资源/契约型 |
| **合计** | **58 文件**（其中 2 个是无 `@Test` 的辅助类：`NodeBuilder`、`FakeQueueContext`） | **897** | 27 746 | — |

> ⚠ **本表的计数口径与置信度**：上一行合计 897，是按上表十个包手工累加得出的
> （224+184+172+129+71+50+40+12+9+6 = 897）。仓库里 `@Test` 注解**总数为 898**，
> 与 897 差 1 —— 差的正是 `LayoutDumpTest` 那一条（`STATUS.md` §一 记为「1 skipped」）。
> 也就是说「898 个注解 / 897 个实际运行」是自洽的，但**上表各包的分配是按 `@Test`
> 出现次数手工归类的，可能存在 ±1 的归属误差**。若要作为入库数据引用，
> 请以 `mc_gradle test` 的 XML 结果为准（`build/test-results/test/*.xml`），
> 本组未运行构建，故标记为**手工统计**。

### 2.2 零测试的 9 个包（8124 行，占 29.3%）

| 包 | 文件 | 净行 | 里面最大的 | 风险评级 |
|---|---:|---:|---|---|
| `client` | 5 | 2 996 | `UpgradeTreeScreen` 1 539 / `PowerCoreScreen` 723 / `QueuePanel` 514 | 中（UI，错了看得见） |
| `blockentity` | 4 | 2 733 | `PowerCoreBlockEntity` **2 417** | **高**（环引擎 + 钱 + tick 编排） |
| `command` | 1 | 732 | `VoidCoreCommands` 732 | 中（OP-only，可人工验） |
| 根包 | 2 | 521 | `VoidCoreConfig` 382 | 低（参数结构已有反射测试，见下） |
| `registry` | 7 | 336 | `ModCapabilities` 101 | **高**（注册，且 test 源集结构上碰不到） |
| `compat/mekanism` | 3 | 321 | `MekanismChemicalHandler` 192 | 中（软依赖，有静态隔离检查兜底） |
| `event` | 1 | 219 | `GenesisHandler` 219 | 中（合成路径，但漏了只是「合成不出来」） |
| `block` | 2 | 183 | `PowerCoreBlock` 163 | 中（右键分派） |
| `item` | 2 | 83 | `VoidTerminalPartItem` 58 | 低 |

> **注意「根包 521 行零测试」这个说法要打折**：`VoidCoreConfig` 的**参数结构**其实有反射测试 `logic/ParamsStructureTest.java`（4 用例，`:50-51`、`:89`、`:112-114`、`:130-131`），它跨包测根包的类。零覆盖的是 `VoidCore` 本体（139 行）与 config 的**数值语义**。这与基线 §1.1「包粒度成立、结论误导」是同一类问题。

---

## 3. 关键逻辑的缺口逐项分析

### 3.1 `logic/Payments.java`（468 行，0 测试）—— **P0**

#### 为什么没测

不是疏忽，是**结构性**的。它的方法签名全部落在 MC 或 AE2 类型上：

| 方法 | 签名 | 不可测原因 |
|---|---|---|
| `pay` `:51` | `(Player, PowerCoreBlockEntity, UpgradeCost)` | `Player` 是 MC 抽象类，需真实 `ServerPlayer` |
| `payFromMe` `:95` | 同上 | 还要 `MEStorage#extract` 的真实语义（`:143`、`:159`） |
| `canPayFromMe` `:188` | 同上 | 同上 |
| `meAmountOf` `:222` | `(Player, PowerCoreBlockEntity, ItemStack)` | 同上 |
| `inventoryAmountOf` `:268` | `(Player, ItemStack)` | `Player#getInventory()` |
| `canPayFromInventory` `:338` | `(Player, UpgradeCost)` | 同上 |
| `payFromInventory` `:385` | `(Player, UpgradeCost)` | `Player#getAbilities()`（`:55`）、`Inventory#setChanged()` |
| `describe` `:458` | `(List<ItemStack>)` | `ItemStack#getItem()` 的字符串形态需注册表 |

`build.gradle:34-49` 已两次撞墙（FML 类加载器 vs Gradle worker），所以「给 test 加 MC 依赖」这条路**永久关闭**。

#### 但有一段是真可测的

`:416-453` 的 `planInventoryPayment(Inventory, UpgradeCost)`：

```java
// :416-453 的形状
private static List<PlannedTake> planInventoryPayment(Inventory inventory, UpgradeCost cost) {
    int slots = inventory.getContainerSize();
    int[] shadow = new int[slots];           // 影子库存
    for (int s = 0; s < slots; s++) {
        ItemStack stack = inventory.getItem(s);
        shadow[s] = stack.isEmpty() ? 0 : stack.getCount();
    }
    for (ItemStack need : cost.items()) {
        if (need == null || need.isEmpty()) return null;   // ← 空成本项 = 整单失败
        int remaining = need.getCount();
        if (remaining <= 0) return null;                   // ← 非正数 = 整单失败
        for (int s = 0; s < slots && remaining > 0; s++) {
            if (shadow[s] <= 0) continue;
            ItemStack stack = inventory.getItem(s);
            if (!stack.is(need.getItem())) continue;
            int take = Math.min(remaining, shadow[s]);
            shadow[s] -= take;                             // ★ 影子扣减
            remaining -= take;
            plan.add(new PlannedTake(s, take));
        }
        if (remaining > 0) return null;                    // ← 凑不齐 = 整单失败
    }
    return plan;
}
```

**它的全部输入信息只有三样**：`[每格的 (itemId, count)]`、`[每个成本项的 (itemId, count)]`、以及「格子数」。**没有一个字段需要 MC 的运行时能力** —— `ItemStack` 在这里只被用来问「你是哪个物品」（`:440` `stack.is(need.getItem())`）和「你有几个」（`:422`）。

#### 第一步写什么

**不动任何公开签名，只抽一个纯 JDK 的静态 helper。** 这是唯一「既补测试又不改行为」的形态：

```java
// 新增 src/main/java/dev/voidcore/logic/ShadowAllocation.java（新文件，纯 JDK）
// 输入：槽位快照（String itemId + int count），成本项（String itemId + int count）
// 输出：可选的成功计划（slotIndex + take）或 null
public final class ShadowAllocation {
    public record SlotItems(List<String> itemIds, List<Integer> counts) {}
    public record Need(String itemId, int count) {}
    public record Take(int slot, int amount) {}

    /** 语义与 Payments#planInventoryPayment 逐行等价；返回 null = 整单失败。 */
    public static List<Take> plan(SlotItems slots, List<Need> needs) { ... }
}
```

然后 `Payments.planInventoryPayment` 变成两层薄适配（`ItemStack#getItem` 的 id 映射 + 把结果转回 `PlannedTake`）。**`Payments` 的公开 API 一个字不改，`Payments.java:416` 的算法检验从此可以被 JUnit 覆盖。**

可写的断言（每条都对应一个真实的「钱」风险）：

| 断言 | 守的是什么 | 依据行 |
|---|---|---|
| 两件同物品各 5 个，需 8 个 → 成功，plan 为 `[(0,5),(1,3)]` | 跨槽拼凑 | `:435-447` |
| 两件同物品各 5 个，需 11 个 → `null` | 不足即整单失败 | `:448-450` |
| 成本项 `count=0` → `null`（**不能当成免费**） | 空成本项不许静默跳过 | `:432-434` |
| 成本项 `itemId` 为 air → `null` | 同上 | `:427-430` |
| 成本表含重复项（两个 `A`）→ 第二个项看到剩余量而非全量 | **影子库存的核心语义** | `:419`、`:444` |
| 第一个成本项耗尽某槽后，第二个项不能再从该槽取 | 同上的负向形式 | `:436-437` |

**成本**：新增 1 个约 90 行的纯 JDK 类 + 1 个测试文件；`Payments.java` 改约 15 行（适配层）。**零签名变化、零行为变化。**
**这一步的价值**：把 468 行里唯一「算错了会赔玩家材料」的算法拉进 `gradle test`，且**不需要碰 §6 那条被否决的 `PayChannel` 抽象**。

---

### 3.2 前置判定规则的三份实现，零一致性证明 —— **P1（不是 P0）**

> **本节的初稿判错了，特此更正。** 初稿说「客户端那份实现没有时代门禁」——
> **错的**：`UpgradeTreeScreen.stateOf` 的第 ③ 步（`:955-962`）**确实**做了时代判定，
> 且注释明确写着「时代门禁必须在条件之前（判定器 §3.3）」。初稿只读了
> `prereqsSatisfied`（`:996-1014`）那个局部方法，没读调用它的 `stateOf`。
> 这是「只看一个方法就下结论」的典型误判，与 `REGISTRY_LIFECYCLE_TRACE.md` §0
> 记录的那次教训同型。**以代码为准：客户端是有时代门禁的。**

#### 真实的两份实现

| # | 位置 | 做什么 |
|---|---|---|
| A | `upgrade/UpgradeUnlockEvaluator.java:325-360` | 服务端权威：`satisfied >= group.minRequired()`，组间 AND，首次失败组生成 `GroupNotSatisfied` |
| B | `client/UpgradeTreeScreen.java:996-1014`（`prereqsSatisfied`） | 客户端：同款遍历 + 同款比较 |
| B' | `client/UpgradeTreeScreen.java:1638-1650` | 客户端**第三次**：`margin = satisfied - group.minRequired()`，用于视觉提示 |

六层判定在客户端是**完整镜像**的（`stateOf:940-976`）：`enabled` → `not` → 满级 → 时代（含入口豁免）→ 前置 → 外观。**这份镜像本身写得相当仔细**，`:971-974` 还记录了一次真实的顺序 bug 修复。

#### 所以它仍然是一个缺口，但性质变了

不是「行为不一致」，而是**三份独立实现同一套规则，没有任何测试证明它们同步**：

| 维度 | 服务端 `UpgradeUnlockEvaluator` | 客户端 `UpgradeTreeScreen` |
|---|---|---|
| 测试 | **39 用例** | **0** |
| 时代门禁 | `:315-323` | `:960` |
| 入口豁免 | `:315` | `:960`（`!node.isEraEntry()`） |
| `not` 先于 N-of-M | ✅ `:325` 前 | ✅ `:949` 先于 `:965` |
| 满级优先于条件 | ✅ | ✅ `:952` |
| **`max_level` 语义** | **硬编码 1**（`:287-288`：`LevelMaxed(nodeId, currentLevel, 1)`，注释「Phase 3 已退役」） | **硬编码 1**（`TreeNodeState.MAX_LEVEL = 1`，注释「max_level 已退役」） |

> **⚠ 本节结论已被宿主更正（2026-12-02）。**
>
> 初稿判定「`max_level` 是真差异：客户端写死 1，判定器读 `node.maxLevel()`」——**这个判断是错的**。
> 核实结果：
> - 服务端 `UpgradeUnlockEvaluator.java:287-288` **同样硬编码 `1`**，从不读 `node.maxLevel()`
>   （该文件里 `.maxLevel()` 只出现在 `:406` 的日志字符串里，读的是 `BlockReason.LevelMaxed` 的 record 字段，不是节点）
> - 客户端 `TreeNodeState.MAX_LEVEL = 1` 与它**完全同源**，两侧一致
> - 两边都写了「Phase 3 已退役」的注释，是**有意的设计决策**，不是漂移
>
> **真正读 `node.maxLevel()` 的地方是另一处**：`client/PowerCoreScreen.java:763`
> 的 `boolean maxed = level >= node.maxLevel();`——那是核心 GUI 的旧升级按钮列表。
> 但 `PowerCoreScreen:271-272` 在 `menu.isReadOnly()` 时不重建按钮，
> 而按 `ROADMAP` §6.7 第 3 条，可写页已摘到终端、核心 GUI 只剩只读仪表盘。
> 所以这处**今天同样不可达**，但它是真的「两份实现不同源」。
>
> **修正后的结论**：`max_level` 不是需要立刻修的分叉，而是一个**应当在
> `UpgradeTreeValidator` 里显式禁掉 `max_level > 1`** 的数据契约问题——
> 与其让两处代码各自假设「恒为 1」，不如在加载期就拒绝这种数据。
> 优先级 **P2**，不是 P1。
>
> 「三份前置实现」（判定器 / 客户端状态判定 / 客户端 tooltip）这个观察**仍然成立且有价值**，
> 只是它的一致性已经有 `TreeNodeStateTest` 的 41 个用例守住客户端那一份。

#### 第一步写什么

**先写「镜像契约」测试，不要先重构。** 与既有 `readCode` 手法同型：

```java
// 新增 src/test/java/dev/voidcore/upgrade/PrereqMirrorContractTest.java
@Test
void clientStateOfMustConsultEraBeforePrereqs() {
    String screen = readCode("client/UpgradeTreeScreen.java");
    String body = requireBody(screen, "stateOf", "UpgradeTreeScreen.java");
    int era  = body.indexOf("eraRank()");
    int pre  = body.indexOf("prereqsSatisfied");
    assertTrue(era >= 0, "stateOf 必须有时代门禁");
    assertTrue(era < pre, "时代门禁必须在前置之前（判定器 §3.3，顺序不可调换）");
}

@Test
void clientMaxLevelMustNotBeHardcoded() {
    String screen = readCode("client/UpgradeTreeScreen.java");
    assertFalse(screen.contains("int max = 1;"),
            "客户端把 maxLevel 写死为 1，而判定器读 node.maxLevel() —— "
          + "一旦有 max_level > 1 的节点，两侧会分叉（服务端可买、客户端画成 MAXED）");
}
```

**这两条断言今天就会失败**（第二条）。这不是坏事：它精确指出「要么客户端改读 `node.maxLevel()`，要么把 `max_level > 1` 在 `UpgradeTreeValidator` 里显式禁掉」。**两种解法都比现状清晰。**

#### 若要做结构性修复

把 N-of-M 计数抽成纯 JDK 静态方法，三处（`UpgradeUnlockEvaluator`、`prereqsSatisfied`、`margin` 计算）都调它：

```java
// 候选：dev/voidcore/upgrade/PrereqMath.java（纯 JDK，零 MC）
public static int satisfiedCount(List<String> candidates, java.util.function.Predicate<String> isUnlocked);
```

用 `Predicate<String>` 而不是 `UpgradePlayerState`，因为客户端判据是 `menu.levelOfSlot(ref.slot()) >= 1`（`:1005`），不是 `UpgradePlayerState#isUnlocked`。**这个签名差异本身就说明两侧的数据源不同** —— 抽取时要保留这个差异，不要强行统一。

**成本**：约 25 行纯 JDK 类 + 1 个测试；三处调用点各改 5-10 行。**行为不变。**

**优先级：P1，不是 P0。** 因为它今天没有造成错误（除了 `max_level` 那个潜在分叉），而 `Payments` 是当下就在赔材料的风险。

---

### 3.2b `GroupProgress` 在 UI 侧是死代码（独立的小问题）

`UpgradeUnlockEvaluator:122-138` 的 `GroupProgress` record 有 4 个组件 + 1 个方法：

| 成员 | `src/main` 引用 | 测试引用 |
|---|---|---|
| `groupIndex` | 0 | 0 |
| `satisfied` | 0 | `UpgradePipelineTest:115`、`:265` |
| `required` | 0 | `UpgradePipelineTest:266` |
| `satisfiedNodes` | **0** | **0** |
| `isSatisfied()` `:136` | **0** | **0** |

`UnlockResult.satisfiedGroups()` 在 `src/main` 里只有 javadoc 提及（`:216`），零调用点。`PowerCoreBlockEntity:2583` 只用 `describe(decision.reason())`。

**这意味着 §3.2 的「三份实现」里，最好维护的那份（`GroupProgress`，带 `satisfiedNodes` 明细）根本没有被 UI 使用** —— UI 自己重算。`GroupProgress` 的注释（`:111-114`）原话是「要求 UI 能说明『缺哪几个』」，而 `satisfiedNodes` 正是为此设计的字段。

**结论**：这条不单独排期，但应在 §3.2 修复时一并裁决 —— 要么让 UI 消费 `satisfiedGroups`（消掉一份实现），要么把 `GroupProgress` 标 `@Deprecated` 并删掉 `satisfiedNodes`（承认它没接线）。**保留一个「不是废弃也不是在用」的字段是最坏选择。**

---

### 3.3 `upgrade/UpgradeNodeLoader.java`（327 行）—— **伪缺口**

#### 为什么没测（如实说明）

它的核心方法 `prepare(ResourceManager, ProfilerFiller)` 的**第一个参数就是 MC 类型**（`net.minecraft.server.packs.resources.ResourceManager`，`:73`）。而它做的事是：

1. `manager.listResources(DIRECTORY, pred)` —— 需要真实或 mock 的 `ResourceManager`
2. 逐文件 `openAsReader()` + `JsonParser.parseReader` —— `JsonParser` 是 Gson（纯 JDK ✅），但 `Resource#openAsReader` 是 MC
3. `UpgradeNodeCodec.codecWithId(nodeId).parse(JsonOps.INSTANCE, json)` —— `JsonOps` 是 DFU（**MC 的 `DataFixerUpper`，不在 test classpath 上**）
4. `withSource(node, resource)` —— 需 `Resource#getPackId()`

**第 3 步是硬阻断**：`JsonOps` 来自 `com.mojang.serialization`，这在 test 源集里**不可用**（`CostEntryCodecTest.java:28` 已明确记录「JSON `Codec` 的解析同样不能测（还要额外处理 `JsonOps`）」）。

**所以这不是「忘了写测试」，是「结构上测不了」。** 把它列进「补齐清单」会制造一个永远做不完的 TODO。

#### 已有的替代覆盖（不要重复建设）

| 层 | 手段 | 状态 |
|---|---|---|
| `SchemaVersionCheck` 的**判定逻辑** | `CategoryAndSchemaVersionTest`（26 用例，含 `:316` `SUPPORTED`、`:400-402` 反射断言不接收整份文本） | ✅ 已覆盖 |
| `idFromPath` 的**语义** | 无直接测试；`UpgradeTreeScreen:825` 有同口径的客户端副本（注释明说「见 `UpgradeNodeLoader#idFromPath`」） | ⚠ 两份口径，同 §3.2 的风险形态 |
| `withSource`/`withId` **字段转发** | `NodeEffectPipelineContractTest:172-199` | ✅ 契约级 |
| **143 个 JSON 真的能被解析** | ❌ **无**（这才是真缺口） | 见下 |

#### 真缺口：143 个 JSON 的端到端解析

`VoidCore.java:117-127` 的注释已经把答案写出来了：

> 为什么用 reload listener 而不是单测：`UpgradeNodeCodec` 依赖 MC 的 `Codec` / GSON，而本项目的 test 源集是纯 JDK + JUnit。**所以「JSON 写得对不对」只能在运行时验证** —— 服务器启动与 `/reload` 时真的读一遍、走一遍 Codec，坏文件会以 error 级别日志列出「哪个文件、哪个字段」。

**这是正确的判断，且已经有实现**（`UpgradeNodeLoader.java:205-212` 打 error 日志）。缺的不是测试，是**把「启动日志里没有 error」变成一条机器可读的断言** —— 那正是 C1 的方案（`/voidcore selfcheck` 或 `ServerStartedEvent` 断言 `UpgradeTreeHolder.isAvailable() && quarantined().isEmpty()`）。

**结论：`UpgradeNodeLoader` 不进测试补齐清单，它的覆盖责任移交 C1。** 唯一值得现在做的是**把 `idFromPath` 的两份口径合一**（与 §3.2 同一个动作：抽纯 JDK 静态方法，但这需要 `ResourceLocation` → 可用 `(namespace, path)` 两个 `String` 表达）。

---

## 4. 其余值得补但优先级较低的缺口

| # | 缺口 | 为什么没测 | 能测吗 | 第一步 |
|---|---|---|---|---|
| 1 | `menu/PowerCoreMenu` 的 `ContainerData` 下标契约 | `AbstractContainerMenu` 是 MC 类型 | ❌ 不能（`ContainerDataPackingTest:40-44` 已记录实测报错） | 实机开窗 + 数值对照 |
| 2 | `blockentity/PowerCoreBlockEntity`（2417 行） | 继承 AE2 的 `AENetworkedBlockEntity`，需真实 grid | ❌ 不能 | 属基线 §6 P0（拆类），拆完再谈测试 |
| 3 | `logic/UpgradeLevels` 的 NBT 编解码 | `CompoundTag` 在 test 里**理论可跑**（`TEST_CLASSPATH_PROBE_RESULT.md` §二 L3 实测通过），但**当前 `build.gradle` 没开那条路** | ⚠ 需改 `build.gradle`（探针里验证过可行，后被回退） | 属构建改动，不在本组授权内 |
| 4 | `event/GenesisHandler` 的 6 材料判定 | `PlayerInteractEvent` + `Level` | ❌ 不能 | gametest（C1 §3.3）或实机 |
| 5 | `command/VoidCoreCommands` 的参数校验 | Brigadier 可单测但需 `CommandContext` | ⚠ 需 mock | 低价值（OP-only） |
| 6 | `client/QueuePanel` 的文本宽度/换行 | `Font` 需客户端 | ❌ 不能 | `QueuePanelGeometryTest`（21 用例）已覆盖几何部分，够了 |

---

## 5. 优先级清单（按「能测 × 风险高」排序）

| P | 项 | 为什么这个顺序 | 成本 | 能测 | 风险 |
|---|---|---|---|---|---|
| **P0** | **§3.1 `Payments` 影子库存算法抽纯 JDK + 测试** | 唯一「算错就赔玩家材料」且**零覆盖**的路径；抽出后零签名变化 | ~90 行新增 + 15 行改 | ✅ 完全 | **高** |
| **P1** | **§3.2 前置镜像契约测试（先测后改）** | 三份实现 + `max_level` 已有真实分叉；先加断言能精确指出改哪一侧 | ~40 行测试 | ✅ 完全（源码扫描） | 中 |
| P1 | §5-3 `UpgradeLevels` NBT 往返（需开 test classpath） | 探针已验证可行（`CompoundTag` L3 通过），但属 `build.gradle` 改动 | 改 build + 1 测试 | ⚠ 需授权 | 中 |
| P1 | `idFromPath` 与客户端副本合一 | 与 §3.2 同形态，可合并做 | ~15 行 | ✅ 完全 | 中 |
| P2 | §3.2 的 `PrereqMath` 抽取（结构修复） | 有 P1 的测试兜底之后再动 | ~25 行 + 3 处调用点 | ✅ 完全 | 中低 |
| P2 | §3.3 `UpgradeNodeLoader` 端到端 | **移交 C1**（`runServer` 自检），不是 JUnit | 见 C1 | ❌ JUnit | 中 |
| P3 | `GenesisHandler` / `PowerCoreBlock` 右键分派 | 只能 gametest 或实机；失败了玩家看得见 | 高 | ❌ JUnit | 中低 |
| — | `PowerCoreBlockEntity` | **不补测试，先拆类**（基线 §6 P0） | 高 | ❌ | 高 |

### 5.1 如果只能做一件事

**做 P0（`Payments` 算法）。** 理由：

- 它是 468 行里唯一「有明确正确/错误答案」的部分，其余全是 AE2 交互（`extract` 语义、`IActionSource` 权限）—— 那些**天然只能实机验**。
- 它的抽出不改任何公开签名，不动 §6 被否决的 `PayChannel`。
- 六个断言（§3.1 表格）每一条都对应一个真实事故形态，不是「为了覆盖率而写」。

### 5.2 如果只做一件事且想「更省力」

**做 P1（前置镜像契约测试）。** 约 40 行、纯源码扫描、零生产代码改动，就能把「三份实现是否同步」变成 CI 可见的事实。**它今天就会报出 `max_level` 那条真实分叉。**

---

## 6. 不给谁补测试（明确放弃，避免制造 TODO 债）

| 类 | 行数 | 为什么放弃 |
|---|---:|---|
| `blockentity/PowerCoreBlockEntity` | 2417 | 补测试前必须先拆（基线 §6 P0）。对一个 2417 行的类写单测，等于把它的耦合冻结成测试契约 |
| `client/UpgradeTreeScreen` | 1539 | 只剩渲染，纯视觉；`QueuePanelGeometry` 已证明「几何可测」，渲染不可测也无所谓 |
| `command/VoidCoreCommands` | 732 | OP-only，人工可验，自动化收益低 |
| `compat/mekanism/*` | 321 | `checkMekanismIsolation`（`build.gradle:187-192`）已提供**结构性**保障：主代码出现 `mekanism.` 引用即构建失败。这比单测更早、更强 |
| `upgrade/UpgradeNodeLoader` | 327 | §3.3，结构上不可测，覆盖责任移交 C1 |

---

## 7. 与 C1 / C2 的衔接

| 衔接点 | 内容 |
|---|---|
| C3 → C1 | §3.3 的「143 个 JSON 端到端」与 §4-3 的「`UpgradeLevels` NBT」都需要「在 FML 跑起来的 JVM 里断言」，即 C1 的 `runServer` 自检。**C1 的断言清单应加入 `UpgradeTreeHolder.isAvailable()` 与 `quarantined().isEmpty()`**（C1 文档 §6.1-⑤ 已列） |
| C3 → C2 | §3.1 的 `ShadowAllocation` 抽取**与 C2 §6 的 `PayChannel` 无关** —— 前者只搬算术，后者要动 AE2 交互。C2 判定 `PayChannel` 不做，**不影响**这里做 |
| C3 独立的结论 | §3.2（前置镜像契约 + `max_level` 分叉）**不在 C1/C2 的任何清单里**，是本组独立发现；`GroupProgress` 死代码（§3.2b）同理 |

---

## 8. 未验证清单

| # | 项 | 状态 |
|---|---|---|
| U1 | 用例数 897 的按包分解 | **手工静态计数**（10 个包求和 = 897，与 `STATUS.md` 一致；`@Test` 注解总数 898，差 1 = `LayoutDumpTest` 的 skip）。**未运行 `mc_gradle test` 核对 XML**（本组未获授权执行构建），可能存在 ±1 包归属误差 |
| U2 | `UpgradePipelineTest` 对 `UpgradeUnlockEvaluator` 的覆盖是否真的走遍每个 `BlockReason` | 已逐行核对 `assertInstanceOf` 目标（7 种全覆盖），**但未用覆盖率工具确认**（项目无 jacoco） |
| U3 | `UpgradeTreeScreen.stateOf` 的时代门禁是否与判定器等价 | ✅ **已核实存在**（`:955-962`，含 `!node.isEraEntry()` 入口豁免）。客户端用 `approximateEra()`（`:917`），其 javadoc（`:910-916`）**自陈口径与服务端同源但「只用于上色」**，并明确「真正的门禁在服务端判定器」。⇒ 这是**有意为之的近似镜像**，不是漏判。**但「只用于上色」与「`:960` 返回 `LOCKED` 进而影响 `isBuyable()`」之间的措辞张力未解决**：客户端确实会因近似值把节点显示成不可买。真正的安全网是购买请求走服务端（`PowerCoreBlockEntity:2583` 用 `describe(decision.reason())`），所以**画错不会导致买错**，只会导致「看着不能买」 |
| U3b | 客户端 `int max = 1;`（`:947`，注释称「max_level 已退役」）与判定器读 `node.maxLevel()` 是否真的分叉 | 代码上**确实不同源**；但 143 个节点是否全为 `max_level = 1`（从而不暴露）**未逐文件核实** |
| U4 | `GroupProgress` 五成员零生产引用 | **已 grep 确认**（`src/main` 只有 javadoc 提及）。是否属「预留待接线」还是「设计废弃」，需作者裁决 |
| U5 | §3.1 抽出 `ShadowAllocation` 后 `Payments` 的行为等价性 | 逻辑上逐行等价（`:419-451` 无 MC 调用），**但未编译验证** |
