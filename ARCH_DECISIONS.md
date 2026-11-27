# ARCH_DECISIONS.md — 架构决策清单

> M1.5-001 · ROOT 汇总 · 2026-11-27（2026-11-27 晚更新：AD-1/AD-2/AD-4 已由项目负责人裁决）
> **性质：只列选项与影响，不替负责人裁决。**
> 来源：`CONFLICTS.md`（产品分析 Agent）、`ARCH_RESEARCH.md`（架构 Agent）、`VERIFICATION.md`、`PROJECT_AUDIT.md` + ROOT 独立核实的原文证据。

---

## 0. 裁决状态总览

| # | 决策项 | 状态 | 结论 |
| --- | --- | --- | --- |
| **AD-0** | 冷启动悖论 | ✅ **已确认，待修（1 行）** | 官方源码已核实，bug 成立 |
| **AD-1** | AE2 依赖级别 | ✅ **已裁决** | **AE2 必须安装**（保持 `required`） |
| **AD-2** | 无 ME 网络时电力去哪 | ✅ **已裁决** | **核心可独立工作，输出到其他储能** |
| **AD-3** | `pendingUnits` 缓冲 | ⛔ **待裁决** | 击穿「灌不爆」红线 |
| **AD-4** | FE 兼容卡形态 | ✅ **已裁决** | **类似 AE 加速卡，可插入机器** |
| AD-5 | 供给源范围 | ⛔ 待裁决 | 依赖 AD-3 |
| AD-6~10 | 次要项 | ❓ 待裁决 | 不阻塞 |

---

## AD-0 【必须修】冷启动悖论 ✅ 已用官方源码确认

**问题**：接上 ME 网络后，核心可能**永远不发电**。

**证据链（改用官方源码核实，版本 `neoforge/v19.2.20-2-g67d2a9b08` / 分支 `1.21.1`，与项目的 `19.2.20` 完全一致）**：

`参考模组/Applied-Energistics-2/src/main/java/appeng/me/service/EnergyService.java`：

```java
// L243-249
if (this.drainPerTick > 0.0001) {
    final double drained = this.extractAEPower(this.getIdlePowerUsage(), Actionable.MODULATE, PowerMultiplier.CONFIG);
    currentlyHasPower = drained >= this.drainPerTick - 0.001;
} else {
    currentlyHasPower = this.extractAEPower(0.1, Actionable.SIMULATE, PowerMultiplier.CONFIG) > 0;
}

// L262-263  必须连续 30 tick 有电才对外公布
if (this.hasPower && this.ticksSinceHasPowerChange > 30) {
    this.publicPowerState(true, this.grid);
}

// L423  isNetworkPowered() 只读缓存字段
public boolean isNetworkPowered() { return this.publicHasPower; }
```

而 `isActive()` = `isPowered() && hasGridBooted() && meetsChannelRequirements()`，`isPowered()` 最终读 `isNetworkPowered()`。

**我们的核心** `setIdlePowerUsage(0)` → `drainPerTick = 0` → 走 else 分支 → 需要能从网络抽出 0.1 AE。空网络抽不出 → `publicHasPower` 永远 false → `isActive()` 永远 false → 我们的 `injectPower` 门禁永远不通过。

**官方对照（`appeng/blockentity/misc/VibrationChamberBlockEntity.java` L247-261）**：

```java
var grid = node.getGrid();
var energy = grid.getEnergyService();
...
if (energy.injectPower(1, Actionable.SIMULATE) == 0) { ... }   // 只判能注入，不判 isActive
final double overFlow = energy.injectPower(newPower, Actionable.MODULATE);
```

**振动室全程没有 `isActive()` 门禁**，这就是它能给空网络点火的官方做法。

**修复（1 行）**：

```java
// PowerCoreBlockEntity.java:156
- if (!hasCompatCard() && getMainNode().isActive()) {
+ if (!hasCompatCard() && getMainNode().getGrid() != null) {
```

**附带**：`isOnline()`（GUI 状态显示）同样受 `isPowered()` 影响，需一并改为基于 `getGrid() != null`，否则玩家看到「离线」的假象。

---

## AD-1 【已裁决】AE2 依赖级别 ✅

### 项目负责人裁决（2026-11-27）

> **AE2 必须安装。**

**结论**：
- `neoforge.mods.toml` 保持 `type = "required"`，**当前正确，不改**。
- 产品分析 Agent 的「改为软依赖」方案**否决**。
- 架构 Agent 的解释（「无 ME 网络」指无网格，不是无 AE2）**被采纳为正确解读**。
- `规划.txt:243`「AE 是增强，不是门槛」的正确含义：**核心可以脱离 ME 网格独立工作**（这是 AD-2），不是「可以不装 AE2」。

**据此作废的工作**：
- 类加载隔离（`compat/ae2/` 包 + `GridBridge` 抽象）**不需要做**
- `ModList.get().isLoaded("ae2")` 判空体系**不需要做**
- 构建期 `import appeng.*` 校验**不需要做**
- 现有 `PowerCoreBlockEntity extends AENetworkedBlockEntity` / `PowerCoreBlock extends AEBaseEntityBlock` **保持继承，不改组合**

**保留的低风险优化**：给 `ae2` 依赖加 `ordering = "AFTER"`，确保 AE2 先初始化。

---

## AD-2 【已裁决】无 ME 网络时的输出 ✅

### 项目负责人裁决（2026-11-27）

> **没有 ME 网络时，核心还能独立工作，可以输出到其他储能的地方。**

**结论**：
- 核心**不依赖** `isActive()` 才能发电（与 AD-0 修复方向一致）。
- 未接 ME 网格时：**输出到其他储能**（FE 电池、其他模组的 `IEnergyStorage` 方块等）。
- 也就是说 FE 不是「可选的第二模式」，而是**基础输出能力之一**。

**实现要点**（待设计确认，见 AD-4）：
- 输出优先级待定：有 ME 网格 → 注入 AE；无 ME 网格 → 输出 FE 到相邻储能。
- 「输出到其他储能」的具体机制：主动推送相邻 `IEnergyStorage`，还是被动等抽取？**`规划.txt` 未明确，需确认**（见下方 AD-2b）。
- 与 `规划.txt:218`「FE 兼容从可选插件提升为 1.0 必带」一致 ✅

**待确认的子问题（AD-2b）**：输出到相邻储能的方式——
- ① 主动推送到相邻 FE 方块（每 tick 尝试 insert）
- ② 自身暴露 `IEnergyStorage` capability，等别人来抽
- ③ 两者都做

---

## AD-4 【已裁决】FE 兼容卡 = 类似 AE 加速卡 ✅

### 项目负责人裁决（2026-11-27）

> **FE 兼容卡类似于 AE 中的加速卡，可以插入机器。**

**结论**：
- FE 兼容卡不是「装了切换模式的开关」，而是**可插拔的升级卡**。
- 语义对齐 AE2 的 `Upgrades` 系统：插进机器 → 提供某种加成/能力 → 可取出。

**权威参考（官方源码，非二手资料）**：`参考模组/参考资料与实现要点/04-AppliedEnergistics2-官方源码-AE2附属开发参考.md` §5「升级卡系统」：

| 项 | 内容 |
| --- | --- |
| 注册 | `Upgrades.add(ItemLike upgradeCard, ItemLike upgradableObject, int maxSupported)` |
| 宿主接口 | `IUpgradeableObject`（`getUpgrades()` / `getInstalledUpgrades()` / `isUpgradedWith()`） |
| 库存工厂 | `UpgradeInventories.forMachine(machineType, maxUpgrades, changeCallback)` — 机器用；`forItem(...)` — 物品用 |
| 自定义卡 | `Upgrades.createUpgradeCardItem(Item.Properties)`，自动带「能插进哪些机器」的 tooltip |
| 运行时判断 | `isUpgradedWith(...)` / `getInstalledUpgrades(...)` |

**关键设计选择（需确认，AD-4b）**：文档 §5.3 末尾明确警告——

> 「`Upgrades.add` 注册的是"这张卡能插进哪台机器"，**不是**"机器认哪张卡"。若 void-core 的升级是"消耗 AE 物品来提升等级"而不是"插卡"，那 `Upgrades` 系统**不适用** —— 该用 `MEStorage` 事务。**这两套机制是独立的。**」

因此：
- 若 FE 卡是**插进核心的升级卡** → 用 `IUpgradeableObject` + `UpgradeInventories.forMachine`
- 若 FE 卡是**一次性消耗品** → 用 `MEStorage` 事务
- **当前 `VoidCompatCardItem` 是 `stacksTo(1)` 的持久物品** → 倾向「插卡」语义

**与 AD-0 修复的联动**：当前 `if (!hasCompatCard() && ...)` 把卡当作「停止 AE 输出」的开关，**这个语义与"加速卡"矛盾**。加速卡应当是**增强**（例如提升 FE 输出、提升吞吐），而不是**切断**主功能。这条需要改写。

**待确认的子问题（AD-4b）**：FE 兼容卡装上后具体提供什么？
- ① 提升 FE 输出倍率（类似加速卡提升速度）
- ② 解锁/增强 FE 输出能力（没卡不输出 FE，有卡才输出）
- ③ 提升 AE→FE 转换效率
- ④ 其它

---

## AD-3 【待裁决】`pendingUnits` 缓冲 ⛔

**这是机制级缺陷，两个 Agent 独立发现同一问题。**

**现状**：`feed()` 把物品记入 `pendingUnits`（上限 256），`CoreMath.tick()` 里 `consumed = min(pending, bandwidth)`。

**漏洞**：灌满 256 后可**挂机**消化 256 ÷ 0.05 = **5120 tick ≈ 4.3 分钟**，期间**照常涨联系度**。

**违反**：
- `:268`「超额输入不产生任何收益」
- `:293`「高速灌入：输出 ≤ 当前吞吐上限，**联系增长不超实际吞噬**」
- `:300`「阶段2原型必须验证"**灌不爆**"」

**这是 `VERIFICATION.md` §K 中 4 条验收标准里第 1 条不通过的根因。**

| 选项 | 描述 | 影响 |
| --- | --- | --- |
| **A. 彻底删除缓冲** | 核心每 tick 主动取 `min(吞吐上限, 可用供给)`，取到即结算 | 严格满足"灌不爆"；但需同时实现供给适配器（否则没有供给源） |
| **B. 保留缓冲但"超额不涨联系"** | 缓冲只存不结算，超出当下消费量的部分记为 waste | 保留手感过渡，但语义复杂 |
| **C. 保留现状** | — | **明确违背产品红线**，不建议 |

**注意 A 与 AD-2/供给适配器强耦合**：删了缓冲，就必须有主动取供给的能力，否则玩家右键投料也没用了。所以 **AD-3 选项 A 必须与「供给适配器」一起做**（`ARCH_RESEARCH.md` §2 的 demand-driven pull）。

---

## AD-4（旧章节，已被上方 AD-4 裁决取代）

> ⚠️ 本节是裁决前的旧分析，**结论已被 2026-11-27 的 AD-4 裁决取代**。保留仅为记录历史推理。
> 新裁决：FE 兼容卡 = 类似 AE 加速卡，可插入机器（见上方 AD-4）。

~~FE 兼容卡：完整实装前的保护~~

~~**这是"幸运的死锁"**：因为装不进去，所以还没爆炸。**一旦有人加了卡槽 UI，立刻变成断电事故。**~~

| 选项 | 做法 | 成本 | 状态 |
| --- | --- | --- | --- |
| **A** | 把 `hasCompatCard()` 从输出分支摘掉，1 行 | 极低 | ✅ 该方案仍正确，理由更新为「加速卡不应切断主功能」 |
| B. 禁止装卡 | `isItemValid` 恒 false | 低 | ❌ 与 AD-4 裁决冲突（卡必须能插入） |
| C. 装卡时警告 | 发消息"尚未实装" | 低 | ❌ 与 AD-4 裁决冲突 |

---

## AD-5 供给源的实现范围

按 `ARCH_RESEARCH.md` §2 与 `规划.txt:349`「供给源 | 缓存 / 容器 / AE 开关与范围」：

| 供给源 | 优先级 | 说明 |
| --- | --- | --- |
| 相邻容器（`IItemHandler`） | 高 | 最通用 |
| AE 网络（`MEStorage.extract`） | 高 | 核心卖点 |
| 玩家背包 | 中 | 便捷 |
| 掉落物实体 | 低 | 仪式感，可选 |

**需确认**：是否首批就做全 4 种，还是先做容器 + AE（满足 `:296`「手动/容器/AE 三种供给方式下输出一致」的三分之二）。

---

## AD-6 其他次要决策

| # | 决策项 | 选项 | 说明 |
| --- | --- | --- | --- |
| AD-6 | `mod_id` 是否从 `voidcore` 改 | 改 / 不改 | 不可逆，越早越便宜。`规划.txt:148` 中文名「AE虚空科技」，英文建议「AE2 Void Tech」 |
| AD-7 | 吞吐参数是否可配置 | 是 / 否 | 关系 `规划.txt` 阶段3「作者不改代码就能 retune」；`ARCH_RESEARCH.md` 与 `CONFLICTS.md` 都提到 |
| ~~AD-8~~ | ~~构建期 import 校验~~ | **已作废** | AD-1 裁决 AE2 必须安装 → 无需类加载隔离 → 无需此校验 |
| AD-9 | `CoreMath` 是否补 JUnit | 是 / 否 | 纯函数、零 MC 依赖，单测成本极低（`VERIFICATION.md` 43 条用例中 6 条是公式） |
| AD-10 | 原理文本（`principleKey`）位置 | GUI 内 / tooltip / 暂不做 | 原构想明确要求，当前零调用 |

---

## 决策依赖图（2026-11-27 晚更新，已反映裁决）

```
✅ AD-1（AE2 必须安装）—— 已裁决；类加载隔离/软依赖工作全部作废
        ↓
✅ AD-2（无 ME 网络时输出到其他储能）—— 已裁决；待设计细节 AD-2b
        ↓
✅ AD-4（FE 卡 = 加速卡，可插入）—— 已裁决；待设计细节 AD-4b
        ↓
🔧 AD-0（冷启动悖论）—— 必须修，1 行，与 AD-2 方向一致，不冲突

⛔ AD-3（pendingUnits 缓冲）—— 仍待裁决
        ↓
⛔ AD-5（供给源范围）—— 仍待裁决

❓ AD-2b / AD-4b / AD-6 / AD-7 / AD-9 / AD-10 —— 待确认，不阻塞 AD-0
```

**当前可开工**：AD-0 修复（bug fix）+ AD-2b/AD-4b 设计。
**仍阻塞**：AD-3 / AD-5 未决前，核心机制重构（吞吐驱动改造）不应开工。

---

## 可以立即做的事

| 事项 | 理由 | 风险 |
| --- | --- | --- |
| ✅ **已做**：Git 基线（`e9b78f7`） | 已完成 | 无 |
| ✅ **已做**：`.gitignore` | 已完成（`run/`、`build/` 已排除） | 无 |
| ✅ **已做**：AD-1/AD-2/AD-4 裁决入档 | 已完成 | 无 |
| **修 AD-0 冷启动**（1 行） | bug fix；官方源码已确认；不修则接网功能完全不可用 | 极低 |
| **设计 AD-2b / AD-4b** | 裁决已下，需要具体机制设计 | 无（只写设计） |
| 补 `CoreMath` JUnit | 纯函数，与所有决策无关 | 极低 |
| 跑 `VERIFICATION.md` 快速冒烟步 1–9 | 摸清现状，不改代码 | 无 |
