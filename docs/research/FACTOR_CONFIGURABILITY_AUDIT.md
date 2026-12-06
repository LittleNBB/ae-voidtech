# 数值系统可配置性审计（P1-B1）

> **时效：B 局部过期** · 审计 2026-11-30 · 复核 2026-12-06 · 基准 `cc8eae2` 
>
> **新增发现（2026-12-06）**：本次审计未覆盖 `contact.cap_bonus` 的断链 —— 
> `ModifierCollector.java:330` 把它硬编码 `0.0D`，而 13 个节点 JSON 声明了它。
> 即「13 个节点的数值贡献被收集层丢弃」。见 `STATUS.md` §6.2。
> **仍然有效**：可配置性判据、因子分类方法、源码优先于文档的纪律。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 审计日期：2026-11-30
- 审计基线：`quality/economy-persist`（基于 `main` 的 `34715c7`），`mc_gradle test` 全绿
- 审计范围：`FactorRegistry` / `CalculationContext` / `CoreMath` / `VoidCoreConfig` / `ModifierCollector` / `PowerCoreBlockEntity` 内的数值常量
- 权威依据：源码 > `docs/design/POWER_CALCULATION_MODEL.md`（2026-11-30 快照）> `docs/design/FACTOR_SPEC.md`（其中 F 表已部分过期，见该文档首页自述）
- **前置约束（用户裁决）**：玩法设计未定，今天不做架构改造。因此本文的结论刻意偏向保守 —— 只列「改了默认行为完全不变」的项，其余一律只记录不动手。

---

## 0. 结论摘要

1. **18 个 `VoidCoreConfig` 数值参数里，只有 7 个真正进入生产计算**；8 个是文档已承认的僵尸字段（`POWER_CALCULATION_MODEL.md:460-471`），另有 3 个服务于 FE 出口 / 面板绑定而不是公式。逐项见 §1.2。
2. **`FactorRegistry` 里 8 个联系度因子是「注册了但合并值无人读」的死路**：`ModifierCollector.collect` 对联系度侧直接取 `params.*` 并硬编码 `capBonus=0.0` / `capBase=1.0`（`ModifierCollector.java:221-229`）。所以「把 `contact.q_reference` 配成别的值」这件事今天**有两条互相矛盾的通道**：数据包写节点效果无效、改 toml 有效。这是可配置性上最大的结构问题，但它属于架构改造，本轮不动。
3. **真正「零行为变化」的可配置化项：一个都没有。** 唯一有净收益的落地动作是**加守卫测试**（把「这 8 个字段不影响生产」写成可执行断言），而不是新增 `config` 项。理由见 §2 与 §5。
4. 改动会影响玩家手感的数值有 11 处硬编码常量（§3），其中 `20 tick` 基础吞噬间隔、`100 mB/单位` 换算比、`5×` 富矿倍率、`8192` 缓冲容量是最敏感的四个。这些**必须用户裁决**，不得由代理自行配置化。
5. `FactorRegistry` 的注册机制**在结构上够用**（id / 类型 / 默认值 / 允许 op / 范围 / 阶段六要素齐全，`FactorDef.java:46-56`），**在运营上不够**：缺「配置作为合法来源」这条通道，也缺「注册了但没被消费」的机械检查。补齐这两项都不属于「零风险」范围。

---

## 1. 现状：哪些数值硬编码、哪些已走 config

### 1.1 三个数值来源，职责不同

| 来源 | 代码位置 | 谁改得动 | 典型内容 |
|---|---|---|---|
| **配置文件**（`VoidCoreConfig`） | `VoidCoreConfig.java:115-193` | 整合包作者 / 玩家 | 联系度映射、追随、EMA 窗口、FE 换算 |
| **因子注册表**（`FactorRegistry`） | `FactorRegistry.java:168-358` | **只有开发者**（Java 代码） | 输出六因子、吞吐四因子、联系度上限三拆 |
| **裸常量** | 见 §1.3 | 只有开发者 | 基础间隔 20t、换算比 100、富矿 5×、缓冲 8192 |

数据包只能**引用**因子 id 并提供数值，不能定义因子（`FactorDef.java:11-16`：用户明确禁止 JSON 指定类名/脚本）。所以「因子」不是配置通道，是**内容通道**。

### 1.2 `VoidCoreConfig` 的 18 个数值参数，逐个定性

`Params` 的字段清单在 `VoidCoreConfig.java:205-256`，`Mutable` 的初值在 `:319-346`，配置声明在 `:115-193`。

#### A. 真正进入生产计算（7 个）

| 参数 | 声明 | 进入 `CalculationContext` 的路径 | 影响 |
|---|---|---|---|
| `contact.qReference` | `:151` | `ModifierCollector.java:221` | 对数映射横轴尺度 |
| `contact.logBend` | `:154` | `:222` | 对数曲线弯曲度 |
| `contact.contactMax` | `:157` | `:225`（作为 `capLimit`） | 联系度上限 |
| `contact.riseMinPerTick` | `:161` | `:227` | 上升速率下限 |
| `contact.riseTicksMax` | `:164` | `:228` | 上升时间上限 |
| `contact.decayTicks` | `:167` | `:229` | 满量程下降时长 |
| `feeding.emaWindowTicks` | `:144` | `:244` | EMA 窗口（观测器参数，见 `CalculationContext.java:89-96`） |

#### B. 生产路径完全不读（8 个，**僵尸字段**）

`POWER_CALCULATION_MODEL.md:460-471` 已明确记录这一事实，本次审计核验属实：

| 参数 | 声明 | 现状 | 唯一残余调用点 |
|---|---|---|---|
| `generation.baseAePerTick` | `:118` | 被 `output.base_ae` 因子取代 | `CalculationContext.java:345`（`fromLegacy`，迁移期过渡入口） |
| `generation.maxAePerTick` | `:120` | 被 `output.max_void_energy` 取代 | `CalculationContext.java:346`（同上） |
| `generation.contactCurveExp` | `:122` | 被 `output.contact_curve_k` 取代 | 无（仅 `CoreMathTest` 保留参数位） |
| `generation.outputBonusPerLevel` | `:125` | 被 `output.multiplier_bonus` 取代 | 无 |
| `feeding.bandwidthBase` | `:131` | 被 `throughput.base` 取代；`batchOf` 明确不再读它（`ModifierCollector.java:255-260`） | `VoidCore.java:100-110`（只用于打一条「<1 会取整成 0」的警告）、`CalculationContext.java:340`（`fromLegacy`） |
| `feeding.bandwidthPerLevel` | `:134` | 同上 | `VoidCore.java:100-110`、`CalculationContext.java:341` |
| `feeding.contactGainPerUnit` | `:138` | 旧增益模型，已被对数目标取代 | **无任何调用点**（注释 `:135-137` 自认是兼容残留） |
| `feeding.contactDecayPerTick` | `:141` | 旧衰减模型，已被 `contact.decay_ticks` 取代 | **无任何调用点**（注释 `:139-140` 自认） |

> **注意 `fromLegacy` 不是生产路径。** 它自己在 `CalculationContext.java:298-311` 声明「不参与生产路径」，唯一的生产入口是 `ModifierCollector.collect`。所以上表 B 组的 8 个字段全部是死的。

#### C. 活着但不在公式里（3 个 + 2 个布尔开关）

| 参数 | 声明 | 消费点 | 说明 |
|---|---|---|---|
| `economy.fePerAe` | `:173` | `PowerCoreBlockEntity.java:1425`、`FeEnergyHandler.java:145` | **不能叫僵尸**：它决定 FE 出口换算 |
| `economy.feBufferCapacity` | `:176` | `PowerCoreBlockEntity.java:1434`、`FeEnergyHandler.java:84` | 同上 |
| `link.maxDistance` | `:182` | 面板绑定距离 | 与发电无关 |
| `link.crossDimension` | `:184` | 面板跨维度 | 布尔 |
| `debug.logEnergyPerSecond` | `:189` | `PowerCoreBlockEntity.java:1399` | 布尔，纯诊断 |

> 表中 `PowerCoreBlockEntity.java` 的行号是**本轮 P1-B2 之后**的（新增 `TICKS_PER_SECOND` 把其后全部下移 21 行）。

### 1.3 裸常量（既不在 config、也不在因子里）

| 常量 | 位置 | 值 | 性质 |
|---|---|---|---|
| `ModifierCollector.BASE_INTERVAL_TICKS` | `ModifierCollector.java:305` | `20.0` | **手感基线**（注释 `:299-304` 明确「属于 B 档配置，不该被数据包调」） |
| `FUEL_UNITS_PER_ITEM` | `PowerCoreBlockEntity.java:122` | `1.0` | 当量换算 |
| `RICH_FUEL_MULTIPLIER` | `PowerCoreBlockEntity.java:133` | `5.0` | 富矿倍率 |
| `MB_PER_ITEM` | `PowerCoreBlockEntity.java:153` | `100`（public） | 流体/化学品换算 |
| `SIGNIFICANT` | `PowerCoreBlockEntity.java:156` | `1.0E-6` | 落盘阈值 |
| `TICKS_PER_SECOND` | `PowerCoreBlockEntity.java:177` | `20`（public，P1-B2 新增） | 三个周期任务的同频常量 |
| 周期 `20`（裸字面量 ×3） | **已全部替换为 `TICKS_PER_SECOND`** | `20` | 「一秒一次」的三个周期任务 |
| `CraftIngestBuffer.DEFAULT_CAPACITY` | `CraftIngestBuffer.java:67` | `8192` | 产物缓冲容量 |
| `CraftTicketRegistry.DEFAULT_REQUIRED_PROBES` | `CraftTicketRegistry.java:115` | `20` | 孤儿判定等待次数 |
| `AutoResearch.DEFAULT_MAX_QUEUE_SIZE` | `AutoResearch.java:42` | `8` | 自动研究队列入队上限 |
| `FactorRegistry` 全部默认值 | `:168-358` | 见该文件 | 因子的**唯一**声明处 |

---

## 2. 哪些改配置是「纯粹的安全性改动」

判定标准（三条全满足才算）：① 默认值取现有硬编码值；② 不改任何计算结果；③ 有测试能在改动前后都绿。

**结论：现有的可配置化候选里，一条都不满足第 ②③ 条的组合收益。**

逐项说明为什么不是：

| 候选 | 为什么不列入「安全项」 |
|---|---|
| 把 8 个僵尸 config 字段改成「真配置」 | 它们**已经**是配置项了，只是没人读。改法只有两种：删（改变 toml 表面，老整合包的 `bandwidthBase` 会变成未知键 —— 行为影响面未验证，标 **UNVERIFIED**）或接回生产路径（那会直接推翻 `POWER_CALCULATION_MODEL.md:162` 与 Phase 2 的裁决）。两者都不是零风险。 |
| 给 `BASE_INTERVAL_TICKS` 加 config | `ModifierCollector.java:299-304` 已经把「不做成 config」写成裁决理由：改它等于改整个吞料节奏。加 config 项**本身就是**引入一个新的手感旋钮。 |
| 给 `CraftIngestBuffer` / `CraftTicketRegistry` / `AutoResearch` 的常量加 config | 这三个类是**纯 JDK 内核**（`build.gradle:34-49` 的硬约束：test 源集零 MC 依赖）。`VoidCoreConfig` 引用 `ModConfigSpec`，任何「从 config 读值」的静态引用都会把 MC 类型带进这条链，**会让现有几十个纯 JUnit 测试一起报废**。要接只能注入 `IntSupplier`，那是接口改造而不是配置化。 |
| 把 `RICH_FUEL_MULTIPLIER` / `MB_PER_ITEM` 配置化 | 直接改变玩家手感（富矿价值、流体兑换率）。属于 §3。 |
| 把三个裸 `% 20` 提取成命名常量 | **这一条确实是零风险**，但它不是「配置化」，只是可读性。已按 P1-B2 落地，见 §5。 |

**因此 P1-B2 的正确交付不是新增配置项，而是**：
1. 把三个裸 `20` 提取成 `TICKS_PER_SECOND`（纯重命名，值不变）；
2. **用测试把「上面 8 个字段确实是死的」钉住** —— 这是「零行为变化」里唯一有净收益的落地形式：它让「有人不小心把 `bandwidthBase` 接回生产路径」这种改动必然变红，而不是等到玩家发现速率差 20 倍。

---

## 3. 改了会改变玩家手感（必须用户裁决）

按敏感度降序。**任何一条都不许代理自行配置化或改值。**

| # | 项 | 现值 | 为什么属于裁决项 |
|---|---|---|---|
| 1 | `BASE_INTERVAL_TICKS` 基础吞噬间隔 | 20t | 决定「多久吃一次」。改它同时改变 `Q_tick = batch/interval` 与 GUI 的喂料速度读数，且与 `% 20` 的三个周期任务耦合（改了会让人误以为「每秒」也变了） |
| 2 | `MB_PER_ITEM` 流体/化学品换算 | 100 | 决定「一桶流体能吃几当量」。`PowerCoreBlockEntity.java:138-147` 记录了选 100 的三条理由（十进制整数比、无需除法取整、与 Mekanism 粒度对齐），改它要重审这三条 |
| 3 | `RICH_FUEL_MULTIPLIER` 富矿倍率 | 5 | 直接是富矿物品的「价值」。`PowerCoreBlockEntity.java:124-131` 明确它只放大当量、不放大吞吐，这个边界改配置时最容易破 |
| 4 | `THROUGHPUT_BASE` 默认批次量 | 20 | `FactorRegistry.java:254-260` 自述「这是**测试值**，不是最终平衡设计」。它是最该被裁决、最不该被自动化的一个 |
| 5 | 输出六因子默认值 | 256 / 2 / 0 / 0 / 1 / 1 | 决定整条输出曲线。`FACTOR_SPEC.md:18-22` 声明「全部只是让系统可运行的占位值，不是平衡结论」 |
| 6 | `CraftIngestBuffer.DEFAULT_CAPACITY` | 8192 | 决定「核心能暂存多少产物」。注释 `:60-66` 用 `CostEntry.MAX_COUNT=2304` 反推出 8192，改它要重算这条推导 |
| 7 | `DEFAULT_REQUIRED_PROBES` | 20 | 决定「等多久才判孤儿」（≈20 秒）。改小会让真实恢复中的任务被误判，改大让玩家多等 |
| 8 | `DEFAULT_MAX_QUEUE_SIZE` | 8 | 自动研究一次补几项。同时是面板 `3/8` 的分母（`QueueWireMapper.java:198-205`） |
| 9 | `TICKS_PER_SECOND`（本轮新增常量） | 20 | 三个周期任务的同频点。本轮只做了「提取成命名常量」（值不变），但它**不是** config 项 —— 改它同时改变诊断频率、落盘频率、调度频率，玩家可感知（卡顿与否、回档量） |
| 10 | `SIGNIFICANT` | 1e-6 | 落盘阈值。改小 → 每 tick 落盘，改大 → 断电回档 |
| 11 | 联系度映射 7 参数 | 见 §1.2A | 这些**已经**是 config，但改值与上面 1-5 同级敏感：`qReference=64` 在 `VoidCoreConfig.java:148-150` 自述「TEST VALUE，真实数值未定」 |

> 一条元观察：本项目对「还没定」的数值一直用注释标注（TEST VALUE / 占位值 / 不是平衡设计）。**这个标注习惯本身就说明现在不该把数值沉进 config** —— 一旦沉进去，整合包作者会开始调它，之后再改默认值就变成破坏兼容。

---

## 4. `FactorRegistry` 的注册机制能否承载 config 化

### 4.1 结构上：够

`FactorDef` 有七要素（id / 类型 / 默认值 / 默认规则 / 允许 op 集 / 范围 / 阶段 + 单位 + 文档，`FactorDef.java:46-56`），且构造期硬断言「默认值在范围内」「默认规则在允许集内」（`:66-95`）。`FactorMerger` 的执行顺序固定（`FactorMerger.java:13-24`），并且**遍历全部已注册因子**而不是只遍历有贡献的（`:137-139`），所以「没有任何来源」的因子也能拿到默认值 —— 这一条正是「config 作为另一种来源」能接入的前提。

### 4.2 运营上：缺三样东西

| 缺口 | 证据 | 后果 |
|---|---|---|
| **没有「config 是合法来源」的通道** | `FactorContribution.sourceId()` 的约定只有 `upgrade:` / `module:` 两种（`ModifierCollector.java:28-34`）；`collect` 对联系度侧直接读 `params`（`:221-229`），对输出侧才走 `merged.get`（`:237-242`） | 同一个因子存在两条真相：写数据包节点无效，改 toml 有效。玩家/整合包作者无法从行为判断该改哪边 |
| **没有「注册了但没被消费」的机械检查** | `POWER_CALCULATION_MODEL.md:347-360` 用**文档**列出 8 个未接通因子；代码里没有任何断言。`FactorRegistrySpecTest` 只测声明，不测消费 | 8 个死因子能长期存在而全绿。这是「文档守护代码」而不是「测试守护代码」，正是本项目反复踩过的坑（见 `UpgradeQueueCodec.java:16-19` 对存档 bug 的同类论证） |
| **没有「档位」概念** | `FactorDef` 无 `tier` 字段；`FactorRegistry` 类注释 `:19-20` 明确「不允许数据包定义任意东西」但也没声明哪些因子允许数据包调 | 将来要给某因子加 config 覆写时，无法区分「可被整合包调」与「只读内部基线」 |

### 4.3 如果将来要补（**本轮不做**）

最小改动顺序（每步都可以独立回滚）：

1. 加 `FactorSource.CONFIG` 语义（一个 `Map<String, Double>` 快照 → `List<FactorContribution>`），让 config 与数据包走同一个 `FactorMerger` 漏斗。**这一步能让 §1.2B 的 8 个僵尸字段以「因子来源」的身份体面退场**，而不是继续留在 `Params` 里。
2. 加一个「消费矩阵」测试：`FactorRegistry.ids()` 每个 id 必须能被 `CalculationContext` 的某个字段读到（用反射 + 命名约定，或维护一张显式映射表并由测试断言其覆盖率）。
3. 只有当 1、2 都稳定后，才考虑 `tier` 字段。

三步都属于「架构改造」，与「玩法设计未定」直接冲突，**记为待办，不在本轮**。

---

## 5. 下一步可安全实施的清单

| # | 动作 | 风险 | 收益 | 本轮 |
|---|---|---|---|---|
| 1 | 三个裸 `% 20` → `TICKS_PER_SECOND` 命名常量 | **极低**（纯重命名，值不变，编译期可见） | 让「三个周期任务同频」从注释变成结构事实 | ✅ 已做（P1-B2） |
| 2 | 新增 `ProductionConfigSurfaceTest`：锁「8 个字段是死的」+ 正面控制「7 个是活的」+ 锁生产入口默认基线 `257 AE/t` | **零**（只加测试，不改生产代码） | 让「误把僵尸字段接回生产」必然变红；顺带首次覆盖 `ModifierCollector.collect` 这条**生产入口**的默认值（此前只有 `fromLegacy` 被测过） | ✅ 已做（P1-B2） |
| 3 | 在 `POWER_CALCULATION_MODEL.md §12` 顶部加一行「本节的 8 个僵尸字段已由 `ProductionConfigSurfaceTest` 守护」 | 零（文档） | 把文档结论挂到测试上 | ⏸ 建议宿主做（本文档已交叉引用，但不改 design/ 目录） |
| 4 | 给 `FactorRegistry` 加「消费矩阵」测试 | 低（只加测试，但需要先决定映射表的形态） | 消除 §4.2 第二个缺口 | ⏸ 待裁决 |
| 5 | 让 8 个僵尸 config 字段退役（删除 toml 键） | **中**（改变配置表面；老整合包的未知键行为 **UNVERIFIED**） | 减少 `VoidCoreConfig` 的 44% 面积 | ❌ 不做（需用户裁决 + 实机验证 NeoForge 对未知键的处理） |
| 6 | 把 `BASE_INTERVAL_TICKS` / `RICH_FUEL_MULTIPLIER` / `MB_PER_ITEM` 做成 config | **高**（直接改手感，且与 §3 全部条目同级） | 无（玩法未定，先做旋钮等于先承诺数值） | ❌ 不做 |
| 7 | 给纯 JDK 内核类加 config 读取 | **高**（会把 `ModConfigSpec` 拖进 test 源集，报废现有纯 JUnit 测试链） | 无 | ❌ 不做 |

---

## 6. 不建议做的事（附理由）

1. **不要为了让「因子可配置」而给 `FactorRegistry.reg(...)` 加一个 config 参数。** 那会把「因子默认值」和「配置默认值」变成两个必须同步的数字，而它们今天只有一个（`FactorRegistry.java:142-151` 的 `reg` 已经是唯一声明处）。
2. **不要把 `Params` 的 8 个僵尸字段「顺手」删掉。** 删键改变 toml 表面，老整合包的未知键行为未验证（**UNVERIFIED**）；而且它们现在被 `fromLegacy` 与 `CoreMathTest` 的 90+ 组合引用，删除会牵连测试改造 —— 那是另一件事，不该夹在审计里做。
3. **不要给 `contact.cap_base` / `cap_bonus` 加 config 项。** `ModifierCollector.java:223-224` 把这两个硬编码成 `1.0` / `0.0`，而它们的因子语义已在 `FactorRegistry.java:182-201` 定案（只有 `cap_bonus` 允许 ADD、`cap_limit` 只允许 MIN）。此时再加 config 就是**第三条**真相。
4. **不要用配置项表达「临时关掉某个升级」。** 那属于 `enabled` 字段与数据包，不是数值可配置性。

---

## 7. 与本次实际落地的对应

| 交付 | 文件 | 说明 |
|---|---|---|
| 本审计 | `docs/research/FACTOR_CONFIGURABILITY_AUDIT.md` | 本文 |
| P1-B2 常量提取 | `src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java`（新增 `TICKS_PER_SECOND`，替换 3 处裸 `20`/`20L`） | 值不变，行为不变 |
| P1-B2 守卫测试 | `src/test/java/dev/voidcore/modifier/ProductionConfigSurfaceTest.java` | 22 个用例，6 组：配置表面冻结 / 联系度注册值==生产读值 / 吞吐默认组合 / 输出黄金值 / 旁路字段 / 无幽灵映射 |

> **关于「零风险项一个都没有」这个结论本身**：用户要求的语气是「宁可少列可做项」。本审计因此把 §5 的 7 条里 5 条判为「不做/待裁决」，只留 2 条真正无争议的落地动作。这不是保守过度 —— 8 个僵尸字段的退役与因子消费矩阵都属于「架构改造」，而项目刚刚决定「今天不做架构改造」。
