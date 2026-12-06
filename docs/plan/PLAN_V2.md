# AE虚空科技 — PLAN v2

> **时效：B 局部过期（两半的寿命不同）** · 编制 2026-11-27 · 复核 2026-12-06 · 基准 `cc8eae2`
>
> **本文件按部分判断，不要整份使用**：
>
> | 部分 | 时效 | 说明 |
> |---|---|---|
> | **第一部分 产品规则**（对 `规划.txt` 的转述） | ✅ **A 现行** | 只是转述，`规划.txt` 未变，转述仍成立 |
> | **第二部分 技术实施参考** | ⚠ **B 严重过期** | 写于 11-27，当时无 datapack、无 codec、无校验器、无队列、无多方块。**这四样现在全都有了**（`UpgradeNodeLoader`、`UpgradeTreeValidator`、`CraftTicketRegistry`、`StructureConstruction`）。**不要按它实施** |
> | 第四部分 未决问题 | 🟡 部分已决 | Q1（`mod_id` 是否改名）仍未决；部分由 AD-0…AD-16 与 D1–D18 裁决 |
>
> **实测差距举例**：文中「技术实施」描述的「`UpgradeTree.java` 硬编码 5 节点」
> —— 该类**已被整个删除**，现在是 143 个 JSON 节点。
>
> **要了解当前技术实现，读 `docs/design/POWER_CALCULATION_MODEL.md`
> 与 `docs/plan/STATUS.md`，不要读本文第二部分。**
>
> 见 `docs/DOC_STATUS_POLICY.md` §二、§3.1。

> 本文件是 `void-core` 项目的**新版产品设计与技术实施文档**。
> 编制：产品分析 Agent（M1.5-001 任务 B）· 2026-11-27（**第二部分技术实施已过期，见上**）
> 前置阅读：`docs/plan/CONFLICTS.md`（冲突清单）、`规划.txt`（产品最高权威）

---

## 版本与权威声明

| 项 | 内容 |
| --- | --- |
| 本文档版本 | v2.0（2026-11-27） |
| 产品权威 | **`规划.txt`（850 行）= 产品设计的唯一权威。** 本文档第一部分的每一句都是对它的转述/归纳/结构化，不改规则、不加约束、不删验收标准 |
| 技术权威 | 本文档第二部分（技术实施参考）。技术实现允许调整，**但不得反向改变第一部分的产品规则** |
| `docs/archive/PLAN.md` 地位 | **正式降级为历史技术参考**（v1.0，2026-11-25，1,046 行）。它包含的大量 AE2 集成实测信息仍然有效（第二部分保留）；它的**产品规则已过时**，凡与 `规划.txt` 冲突者一律作废（逐条见 `docs/plan/CONFLICTS.md`） |
| 冲突处理 | 本文档与 `规划.txt` 冲突 → **以 `规划.txt` 为准**，并回写 `docs/plan/CONFLICTS.md`；本文档与代码冲突 → 以本文档第一部分为准，代码为待改造方 |
| 产品未决 | 凡是 `规划.txt` 没有规定、需要产品负责人拍板的点，一律进**第四部分「未决问题」**，本文档不替产品做决定 |

### 三个标签的含义

| 标签 | 含义 | 允许谁改 |
| --- | --- | --- |
| `[产品·规划.txt:行号]` | 产品需求，直接来自 `规划.txt` | **只有产品负责人**（改 `规划.txt` 才能改） |
| `[技术·来源]` | 技术实施，来自 `docs/archive/PLAN.md` 实测 / 代码现状 / 本次核对 | 技术方案可以修正，需记录理由 |
| `[待定·Qn]` | 需要产品拍板，见第四部分 | 产品负责人 |

### 证据等级约定（全文统一）

| 标记 | 含义 |
| --- | --- |
| `[实测·编译]` | 当前代码能编译通过 → 该 API/签名确实存在且用法成立 |
| `[实测·运行]` | 在 `runClient` / `runServer` 中实际跑过并看到结果 |
| `[实测·存档]` | 有存档 stats / NBT 作为证据 |
| `[静态]` | 只读了代码，没有运行证据 |
| `[UNVERIFIED]` | 既无编译也无运行证据，必须由后续阶段验证 |

---

# 第一部分 · 产品需求（源自 规划.txt，不得擅改）

## 1.1 项目定位与核心承诺

### 1.1.1 项目标识 `[产品·规划.txt:148-151]`

| 项 | 内容 |
| --- | --- |
| 中文正式名 | **AE虚空科技** |
| 英文名（建议） | **AE2 Void Tech**（对齐 AE2 Lightning Tech 的命名结构） |
| 命名含义 | 虚空 = 主题；科技 = 体量承诺（完整科技线） |
| 待办 | 四平台同名/近似名检索，发布前复核 |

> 代码现状：`mod_id=voidcore`、显示名 `Void Core`。命名冲突见 `docs/plan/CONFLICTS.md` C6，处置待 CEO 拍板（本文档第四部分 Q1）。

### 1.1.2 一句话定位（两版并存，v1.1 取代 v1.0）`[产品·规划.txt:154, :201]`

- v1.0（已被取代）：一个把"发电"本身做成增量玩法的 AE 大型附属。
- **v1.1（现行）**：「AE虚空科技用一台可成长的虚空核心，替代所有"为发电而发电"的燃料产线：物质→电量走最短路径，**一台核心从开局走到终局**，靠升级树与扩展模块匹配需求，而不是逼玩家不断更换发电方式。」

电梯陈述验收（v1.0 保留）`[产品·规划.txt:156]`：听者能复述三个词——**发电即玩法、增量爽感、AE 物质终点**。

### 1.1.3 核心承诺（四条，v1.1 替换版）`[产品·规划.txt:206-210]`

| # | 承诺 | 含义 |
| --- | --- | --- |
| 1 | **替代性** | 砍掉燃料产线，物质直接换电 |
| 2 | **单核心全程** | 升级是叠加，不是报废换代 |
| 3 | **增量爽感** | 数值爆炸 + 规则质变 + 可见演化 |
| 4 | **框架优先** | 默认曲线可玩，材料 / 成本 / 曲线 / 开关交给包作者 |

> 注：v1.0 的三条（发电即玩法 / 增量爽感 / 框架优先）被 v1.1 的四条**替换**，不是叠加。

## 1.2 目标用户与非目标

### 1.2.1 目标用户 `[产品·规划.txt:204]`

**全阶段科技包玩家（开局 / 中期 / 终局）+ 整合包作者。**

> v1.0 的「科技包中后期玩家（物质溢出者）」已被**删除**（`规划.txt:204` 原文："删除'仅中后期物质溢出者'"）。

### 1.2.2 非目标（v1.1 修正版）`[产品·规划.txt:212-215]`

**删除项**（v1.0 写过，已作废）：
- ~~不做开局/通用发电机的替代品~~ —— `规划.txt:213` 明确"**这条反了**"。

**新增项**：
- 不做需要专门燃料产线的发电。
- 不做"几小时就报废换下一代"的发电机梯队。

**保留项**（v1.0 延续）`[产品·规划.txt:167-171, :215]`：
- 不做小工具合集（命名即承诺）。
- 不为特定整合包写死联动。
- 不追求"出厂即完美平衡"。
- 不拼高精度模型；虚空用光、粒子、极简几何表达。
- 不做"第二台闪电科技"：不堆能量机器，堆玩法演化；不靠堆机器数量体现体量。

### 1.2.3 新增验收标准（可测试）`[产品·规划.txt:223-226]`

| # | 验收 | 可测试化 |
| --- | --- | --- |
| N1 | 玩家全程**不需要拆除上一代发电设备** | 全程任意时刻不出现"拆除旧设备"的提示或必需步骤 |
| N2 | 同一核心在三种阶段配置下都能满足当时需求，且**不碾压下一阶段** | 低/中/高三种配置各有供需目标区间；高配置不得让下一阶段内容失去意义 |
| N3 | 开局入口**不依赖任何专用发电机器** | 首个核心的获取路径不含任何发电机器的输入 |

## 1.3 优先级冻结（P0/P1/P2，v1.1 修正版）

`[产品·规划.txt:176-178, :217-221]`

| 级别 | 内容 | 规则 |
| --- | --- | --- |
| **P0** | 核心循环、增量成长结构、可配置升级树框架、AE 网络抽取升级；**开局可获取**且**无 ME 网络时也能运行**；低/中/高三段供需曲线都成立；**FE 兼容提升为 1.0 必带（仍做成可开关插件）** | **未验收不得开 P1 量产** |
| **P1** | 模块化多方块、三阶段演化逻辑（含白洞形态）、叙事文本、整合包指南 | **1.0 必须完整** |
| **P2** | 破坏基岩、跨模组联动、额外终局内容 | 允许进 1.x |
| 美术 | 高精度贴图 / 模型 / 特效 / 音效精修**独立为最后阶段** | 规格早冻结，资产最后量产 |

> P0 的三条新增（`规划.txt:218`）：① 开局可获取；② 无 ME 网络也能运行；③ FE 兼容从"可选插件"提升为"1.0 必带"。
> 美术条目的含义（`规划.txt:221`）：**规格早定、资产晚做**，不是"美术不重要"。

## 1.4 硬禁区

`[产品·规划.txt:180-185]`

1. 不写死材料与数值。
2. 核心循环未验证，不量产美术。
3. 框架未冻结，不铺内容。
4. 默认配置"可玩但不毁包"，爆炸曲线留给包作者。
5. 全程开源，无闭源组件。

### 1.4.1 三条硬约束（`规划.txt:241-245`，标注为"如否决请指出"，视为已生效）

| # | 约束 | 原文要点 |
| --- | --- | --- |
| H1 | **AE 是增强，不是门槛** | 无 ME 网络时核心必须可运行，AE 联动负责"自动化与抽取升级"，不负责"能不能开机" |
| H2 | **物质通用但分层计价** | 防止圆石机等无限源在早期失衡；分层与门禁写进框架，具体数值后置 |
| H3 | **美术不得阻塞玩法验收** | 任何阶段用占位资产都必须能通过验收 |

### 1.4.2 三条硬规则（阶段流程层面）`[产品·规划.txt:125-134]`

1. 核心循环没成立，不做美术量产（美术规格可以早定，资产量产不能早）。
2. 框架没成立，不铺满升级树（否则每加一个节点都在补债）。
3. 每阶段必须有可检查交付物（没有交付物，就不算进入下一阶段）。

## 1.5 核心定律（吞吐驱动）

`[产品·规划.txt:250-303]` —— `规划.txt:250` 明确定性："这条不是细节，是**底层规则级修正**……同步写入宪章硬禁区和第二章"。

### 1.5.1 核心定律公式（替换 v1.0）

```
输出       = 实际吞吐 × 虚空联系 × 升级倍率 × 模块倍率
实际吞吐   = min（核心吞吐上限，可用供给）
核心吞吐上限 = 每次抽取量 × 抽取频率 × 并行能力
```

`[产品·规划.txt:258-260]`；**外部输入速度只影响可用供给，不进入输出公式** `[产品·规划.txt:262]`。

### 1.5.2 三条硬规则 `[产品·规划.txt:266-268]`

1. **核心主动向外取**：外部只能提供供给，不能推送结算。
2. **每次取多少、多久取一次，由核心决定**，不由管道 / 漏斗 / 玩家手速决定。
3. **联系度、成长资源、发电量只按实际吞噬结算**；超额输入不产生任何收益。

### 1.5.3 设计意图（为什么必须是吞吐驱动）`[产品·规划.txt:250, :285]`

- 堵死"高速管道 / 漏斗灌爆"的平衡漏洞。
- 增量爽感来自**核心胃口变大**，不是玩家手速。
- 手动点击、高速管道只能**填供给**，不能瞬间拉高输出。

### 1.5.4 术语替换（全文强制）`[产品·规划.txt:303]`

- 文档中"输入速度" **全部替换**为「**核心吞吐 / 实际吞吐**」。
- 「供给速度」**仅**用于描述供应链。
- 升级树"速度分支"改名为「**吞吐分支**」。

## 1.6 双轴模型

`[产品·规划.txt:270-277]`

| 轴 | 含义 | 由什么决定 |
| --- | --- | --- |
| 轴1 | **核心吞吐上限**（胃口） | 由升级、模块决定 |
| 轴2 | **虚空联系**（效率） | 由**实际吞噬**与里程碑决定 |

**供给链是约束条件，不是成长轴。** `[产品·规划.txt:277]`

玩家目标：让**吞吐上限匹配用电需求**，并保证**供给喂饱它**。

### 1.6.1 玩家行为（三阶段修订版）`[产品·规划.txt:279-285]`

| 阶段 | 行为 |
| --- | --- |
| 前期 | 投放 / 指定供给 → 核心按自身吞吐消耗 → 升级吞吐或联系 |
| 中期 | 接 AE / 容器供料 → 扩模块提高吞吐上限 → 保障供给链 |
| 后期 | 巨量供给保障 + 白洞吞吐质变 |

### 1.6.2 供给方式一致性（硬验收）`[产品·规划.txt:296]`

手动 / 容器 / AE **三种供给方式**下，**同吞吐同联系输出必须一致**。

## 1.7 阶段路线（阶段 0–8，对应 规划.txt 各章）

> `规划.txt` 的阶段体系是 **0 → 1 → 2 → 3 → 4 → 5 → 6 → 6.5 → 7 → 8**（含第六章修订 R1、第四章修订 R1）。
> `docs/archive/PLAN.md` 的 M1–M4 体系**已被取代**（见 `docs/plan/CONFLICTS.md` C11）。

| 阶段 | 章 | 目标 | 关键交付物 | 验收标准 | 禁止提前做 |
| --- | --- | --- | --- | --- | --- |
| **0** | 第一章 | 冻结项目定位 | 一页项目宪章（是什么/不是什么/爽点/优先级/禁区）+ 查重记录 + 优先级清单 | 30 秒能解释"不是又一个发电机，是把发电做成增量玩法"；非目标能砍掉至少 3 个"听起来不错"的点子；P0/P1/P2 无争议 | 不写代码、不画最终贴图、不铺完整升级树、不做终极科技 `:18` |
| **1** | 第二章 + R1 | 确定玩家在玩什么 | 核心玩法文档：核心循环图、阶段演化表、玩家行为列表、增量爽点来源；**全阶段供需匹配曲线**（不只中后期）` :234` | 没有美术也能看出玩法成立；每个大阶段至少一次**规则变化**而非单纯倍率；低/中/高三种配置均成立 `:235` | 不纠结具体配方、不填数值表、不做多方块细节 `:31` |
| **2** | 第二章 | 验证"发电本身有玩法" | 可运行原型 + 试玩记录 | 10–15 分钟内至少两次明显成长反馈；玩家知道"为什么点下一个升级"；**"灌不爆"被验证** `:300`；高速灌入输出 ≤ 吞吐上限、联系增长不超实际吞噬 `:293`；供给耗尽输出平滑下降不报错 `:294`；升级吞吐后输出立即按上限提升 `:295`；三种供给方式输出一致 `:296` | 不做最终美术、不做多方块、不做破坏基岩、不做完整叙事 `:44` |
| **3** | 第四章 + R1 | 让模组成为整合包作者可改造的框架 | 框架规格文档（配置面 + 效果词汇 + 门禁 + 扩展点 + 校验 + 迁移）、默认配置说明、作者指南草稿、框架验收记录 | 见 1.13.3；核心一句：**作者不改代码就能 retune，约 1 小时调成自己包的节奏** `:410` | 不大规模铺内容；先保证"加内容的方式"正确 `:57` |
| **4** | 第五章 | 用一个完整小样证明气质 | 切片演示 + 存档、30 秒 GIF、美术规格书、UI 线框、反馈触发器表、已知问题 | 见 1.13.4 | 不量产全部贴图、不铺满升级树、不做所有后期功能 `:70` |
| **5** | 第六章 + R1 | 把已验证的框架填满 | 内容总表（树 / 模块 / 时代 / 物质 / 叙事）、单版默认配置、内容校验记录、全时代长跑试玩、已知问题 | 见 1.13.5 | 不新增效果种类、不改核心逻辑、不量产最终美术 `:83` |
| **6** | 第七章 | 让整合包作者**能改、敢改、改得动** | 作者指南、配置参考、默认配置说明、兼容矩阵、排错手册、示例改法、适配验收记录 | 见 1.13.6 | 不为特定包写死逻辑；不提供预设切换 `:96, :714` |
| **6.5** | 第八章 | 表现力总装：占位换最终资产、定稿手感 | 最终资产清单、UI 皮肤、特效/音效清单、反馈定稿表、性能记录、资产覆盖指南、文案定稿 | 见 1.13.7 | 不改逻辑、不改平衡、不改框架、不加机制 `:785` |
| **7** | 第一章 §7 | 达到可公开发布状态 | RC 版本 + 发布清单 + README + 许可证 + 更新日志 + Issue 模板 | 干净环境可安装运行；关键流程无阻断；文档够玩家与包作者上手 | 不在发布前临时加大功能 `:109` |
| **8** | — | 让社区能接手和扩展 | 维护文档：分支策略、版本命名、贡献指南、已知问题、未来方向 | 外部开发者能看懂结构、能提问题能贡献；知道哪些该收、哪些该拒 | — |

### 1.7.1 「阶段路线涟漪」（v1.1 修订带来的阶段改动）`[产品·规划.txt:230-237]`

| 阶段 | 修订 |
| --- | --- |
| 阶段1 | 核心产出改为**全阶段供需匹配曲线**，不只设计中后期 |
| 阶段2 | 验收改为"同一核心在低 / 中 / 高三种配置下均成立" |
| 阶段4 | **只用占位美术**验证布局与反馈逻辑，不做精修 |
| 阶段7 之前 | **新增「表现力总装」阶段**（= 6.5）：集中量产美术资产，完成后才进 RC |

## 1.8 三时代演化

`[产品·规划.txt:599-607]`

| 时代 | 形态 | 规则质变 | 叙事揭示 |
| --- | --- | --- | --- |
| **Ⅰ 物质** | 单方块 | 解锁 AE 自动供料 | 它在基岩上诞生 |
| **Ⅱ 结构** | 核心 + 结构方块 | 并行消耗、模块生效、更宽物质层级 | 结构是放大器 |
| **Ⅲ 虚空** | 白洞占位 | 联系突破软上限、终极门禁预留 | 核心成为世界事件 |

**每个时代的验收（四条）** `[产品·规划.txt:607]`：
1. 形态变化
2. 规则质变
3. 叙事揭示
4. **满足需求锚点且不碾压下一阶段**

> 补充硬规则 `[产品·规划.txt:225, :812]`：
> - 同一核心在三种阶段配置下都能满足当时需求，且**不碾压下一阶段**。
> - 三时代视觉必须可区分，但**单核心身份不变**。
> - 阶段4 切片必须包含「时代Ⅰ完整 + **一次进入时代Ⅱ的演化演出**」`[产品·规划.txt:469]`。

## 1.9 升级树三层节点结构（系统级 / 内容级 / 规则级）

`[产品·规划.txt:661-690]`，第一原则：**机制解锁是主干，数值提升是节奏**。增量爽感来自"我能做以前做不到的事"，不是"+15%"。

### 1.9.1 三层结构 `[产品·规划.txt:667-673]`

| 层 | 职责 | 示例 |
| --- | --- | --- |
| **系统级解锁** | 开放一个新系统 | 解锁 AE 吞吐、解锁多模块配置、解锁新输出接口 |
| **内容级解锁** | 开放系统内新选项 | 解锁具体模块、具体供给源、具体物质层级 |
| **规则级解锁** | 改变成长规则 | 软上限突破、形态演化、终极门禁 |

**数值节点只做节奏填充，连接机制节点，不得单独构成时代质变。** `[产品·规划.txt:675]`

### 1.9.2 硬规则 `[产品·规划.txt:677-683]`

1. 升级树**主干必须由机制节点构成**。
2. 每时代**至少一个机制节点**作为质变。
3. 机制节点必须落在封闭效果词汇的「**解锁类**」。
4. 量产顺序：**先机制骨架 → 再数值填充 → 最后便利优化**。
5. 一个机制节点 = **一个明确新动词**；少而关键，防复杂度爆炸。

### 1.9.3 三分支工作结构 `[产品·规划.txt:569, :582-586]`

| 分支 | 效果域（封闭词汇内） |
| --- | --- |
| **吞吐** | 批量 / 频率 / 并行 |
| **联系** | 增速 / 上限 / 里程碑 |
| **便利** | 供给源 / 范围 / 过滤 / 自动抽取 |

补充 `[产品·规划.txt:583-586]`：
- 每时代每分支至少一个**规则质变节点**，不只倍率。
- 节点只组合封闭效果词汇；前置用门禁条件表达。
- **无废节点**：每个节点必须改变玩法或提供明确效率选择。
- **投资全保留，无代际淘汰**。

### 1.9.4 机制节点验收 `[产品·规划.txt:685-690]`

- 系统级解锁后，玩家**立即能做一件以前做不到的事**。
- 内容级解锁后，配置界面出现**新可选项**。
- 规则级解锁后，成长规则发生**可见变化**。
- 试玩者能说出"我刚解锁了什么新能力"，而不是"数字变大了"。

## 1.10 物质分层计价

`[产品·规划.txt:244, :611-615]`

| 规则 | 内容 |
| --- | --- |
| 前提 | **物质通用**：几乎所有物质都能喂 |
| 但 | **分层计价**：防止圆石机等无限源在早期失衡 |
| 框架要求 | 分层与门禁**写进框架**，具体数值后置 |
| 默认 | 默认分层防止无限源早期击穿；**具体清单作者可改** |
| 边界（关键） | 计价**只影响联系 / 成长资源效率**，**不改变吞吐上限** |
| 红线 | 吞吐仍由核心决定，"**灌不爆**"红线贯穿全部内容 |

配置域对应 `[产品·规划.txt:343]`：「物质与计价 | 材料、标签、层级、价值」。

## 1.11 效果词汇表（封闭）

`[产品·规划.txt:357-371]`

### 1.11.1 五类效果（框架只认识这些）

| 类 | 效果 |
| --- | --- |
| **吞吐类** | 批量 / 频率 / 并行 |
| **联系类** | 增速 / 上限 / 里程碑 |
| **全局倍率** | — |
| **解锁类** | 供给源 / 时代 / 形态 / 模块槽 |
| **便利类** | 自动抽取 / 范围 / 过滤 |

### 1.11.2 硬规则 `[产品·规划.txt:367-371]`

1. **内容只组合已有效果**；新效果种类 = **框架变更**，必须走版本升级。
2. 加节点 / 模块 / 时代**不改核心逻辑**。
3. 关闭任何可选功能必须有**兜底路径**，主流程不断。
4. 配置面原则：**封闭词汇 + 开放组合**，不做脚本引擎。

## 1.12 配置面（作者必能改的域）

`[产品·规划.txt:339-353]`（第四章 v1.0 列 11 个域）→ **经第四章 R1 删除「曲线预设」后为 10 个实际配置域** `[产品·规划.txt:439]`。
| # | 配置域 | 作者能改什么 |
| --- | --- | --- |
| 1 | 物质与计价 | 材料、标签、层级、价值 |
| 2 | 吞吐 | 批量、频率、并行能力，按时代 / 层级 |
| 3 | 联系 | 增速曲线、里程碑、软上限 |
| 4 | 升级树 | 节点、成本、效果、前置、文本 |
| 5 | 时代与门禁 | 时代门槛、需求锚点 |
| 6 | 模块 | 槽位、类型、效果 |
| 7 | 供给源 | 缓存 / 容器 / AE 开关与范围 |
| 8 | 输出 | FE 开关与映射 |
| 9 | 功能开关 | 仪式、模块、基岩、后期内容 |
| 10 | 文本 | 全部叙事与 UI 文案 |
| ~~11~~ | ~~曲线预设~~ | **已删除**（第四章 R1，`规划.txt:439-444`） |

### 1.12.1 取消预设切换（第四章 R1，v1.1 冻结）

`[产品·规划.txt:437-444]`（`规划.txt:391-396` 原文的三档预设已被 R1 作废）

- 删除"曲线预设 / 一键切换"配置域与三档预设。
- 交付**一版默认配置**：可玩、不毁包、能体现增量爽感。
- **作者平衡路径 = 直接改配置面**（数值 / 材料 / 门禁），不提供预设切换。
- 验收删除"切换预设"项；"改值即生效"已覆盖。
- 交付物「默认预设说明」改为「**默认配置说明**」。
- 默认曲线只是起点，不是承诺平衡。

> 后续任何文档/代码不得重新引入预设（`规划.txt:473, :574, :714, :796` 均把「预设切换」列为排除项）。

### 1.12.2 门禁条件与校验 `[产品·规划.txt:377-379]`

- 前置条件可表达：联系阈值、时代、已拥有节点、模块在位、功能开关。
- **加载期必须校验**：未知材料、未知效果、前置循环、缺失文本。
- 校验失败必须给**作者友好、可定位**的错误，**不崩溃**。

### 1.12.3 存档与兼容边界 `[产品·规划.txt:385-387]`

- 持久化状态：**吞吐层级、联系、已拥有节点、模块、时代**。
- 数据增删**不得坏档**；未知 / 被移除内容必须**安全降级并提示**。
- 版本语义区分：**内容变更** vs **框架变更**。

### 1.12.4 框架化范围（纳入/排除）`[产品·规划.txt:327-335]`

| 纳入 | 排除 |
| --- | --- |
| 配置面：作者必能改的域 | 内容量产（完整树 / 模块目录 / 叙事 bulk） |
| 内容定义方式：节点 / 模块 / 物质层级 / 时代 | 最终美术 |
| 封闭效果词汇表 | 具体数值平衡 |
| 门禁条件与加载期校验 | 为特定包写死联动 |
| 存档与迁移边界 | 随意新增效果种类 |
| 默认曲线预设 ~~（已删除）~~ | |
| 扩展点：供给源 / 输出接口 / 模块 / 时代 | |

### 1.12.5 框架风险红线 `[产品·规划.txt:422-429]`

- 配置面过窄 → 作者被迫改代码。
- 配置面过宽 → 变成脚本引擎，复杂度爆炸。
- 效果词汇蔓延 → 框架失稳。
- 校验缺失 → 作者排错困难。
- 存档脆弱 → 更新即坏档。
- 默认曲线毁包 → 违背"可玩但不毁包"。

## 1.13 各阶段验收标准

### 1.13.1 阶段0 验收 `[产品·规划.txt:192]`

- 电梯陈述通过（听者能复述三个词）。
- 非目标清单能砍掉至少 3 个"听起来不错"的点子。
- P0/P1/P2 无争议。
- 门禁：宪章冻结后才进阶段1。

### 1.13.2 阶段1/2 验收

- 阶段1 `[产品·规划.txt:30]`：没有美术、没有具体数值也能看出玩法成立；每个大阶段至少一次规则变化，不是单纯倍率提升。
- 阶段2 `[产品·规划.txt:43, :293-296, :300]`：
  - 10–15 分钟内至少两次明显成长反馈。
  - 玩家知道"我为什么要点下一个升级"。
  - **高速灌入：输出 ≤ 当前吞吐上限，联系增长不超实际吞噬。**
  - **供给耗尽：输出平滑下降，不报错、不崩溃。**
  - **升级吞吐：供给充足时输出立即按上限提升。**
  - **手动 / 容器 / AE 三种供给方式下，同吞吐同联系输出一致。**
  - 原型必须验证"**灌不爆**"。

### 1.13.3 阶段3 框架验收 `[产品·规划.txt:402-410]`

| 测试 | 通过标准 |
| --- | --- |
| 改材料 / 成本 / 曲线 / 门禁 | **不改代码即生效** |
| 新增节点 / 模块 / 时代 | **数据定义即生效，不改核心** |
| 关闭 FE / 模块 / 仪式 / 基岩 | **主流程仍完整** |
| 故意写错配置 | 加载期报错定位，不崩溃 |
| ~~切换预设~~ | **已删除**（第四章 R1） |
| 旧存档增删内容 | 仍可加载，安全降级 |
| 作者 retune | 约 **1 小时**内能调成自己包的节奏 |

门禁 `[产品·规划.txt:418]`：框架验收通过 → **冻结框架** → 才允许阶段4 与阶段5。**未通过不得铺内容。**

### 1.13.4 阶段4 垂直切片验收 `[产品·规划.txt:517-532]`

| 测试 | 通过标准 |
| --- | --- |
| 30 秒 GIF | 能传达"发电即玩法 + 增量成长" |
| 瓶颈诊断 | 试玩者能分清**吞吐 / 供给 / 联系** |
| 升级爽感 | 抽取演出 + 数值跳动让人想点下一个 |
| 演化仪式 | 时代切换有明显"它变大了"的感受 |
| 美术可替换 | 换占位资产不改逻辑 |
| **AE 抽取** | **真实从网络扣除，非模拟** |

切片范围（纳入/排除）`[产品·规划.txt:467-477]`：
- 纳入：时代Ⅰ完整 + 一次进入时代Ⅱ的演化演出；真实 AE 网络抽取升级；完整 UI 布局（占位）；核心视觉状态（单方块 → 结构占位）；数字/进度条/升级/演化反馈（占位音效粒子）；瓶颈诊断 UI；单版默认配置；30 秒 GIF / 演示存档。
- 排除：完整升级树 / 全部时代；模块目录 / 多方块完整体；最终贴图/模型/着色器/音效精修；破坏基岩 / 终极科技；预设切换；为特定包写死。

门禁 `[产品·规划.txt:532]`：切片通过 → **冻结美术 / UX 规格** → 进阶段5；最终资产留到"表现力总装"。

风险红线 `[产品·规划.txt:538-541]`：把占位当最终美术精修；反馈遮挡信息；**AE 抽取做成开机门槛**；切片膨胀成完整模组。

### 1.13.5 阶段5 内容验收 `[产品·规划.txt:629-637]`

| 测试 | 通过标准 |
| --- | --- |
| 全树加载 | 校验通过，无未知效果 / 循环前置 |
| 时代质变 | 每时代能一句话说出质变 |
| 无废内容 | 无废节点 / 废模块 |
| 单核心全程 | 任何时刻不提示拆除旧设备 |
| **灌不爆** | 全部内容下高速灌入仍不超吞吐上限 |
| 默认配置 | 可玩、不毁包 |
| 功能开关 | 关闭可选功能主流程完整 |

内容验收另需满足 1.9.4 的机制节点四条验收。
风险红线 `[产品·规划.txt:651-656]`：内容膨胀成第二套机器车间；只堆倍率无质变；**偷偷新增效果种类**；**输入驱动回潮**；美术提前量产；默认曲线毁包。

### 1.13.6 阶段6 适配验收 `[产品·规划.txt:739-747]`

| 测试 | 通过标准 |
| --- | --- |
| 作者 retune | 约 1 小时内调成自己包节奏 |
| 改机制门禁 | 解锁条件改后即生效 |
| 换材料 | 标签 / 层级替换即生效 |
| 关功能 | 主流程仍完整 |
| 改错配置 | 加载期报错定位，不崩溃 |
| 文档覆盖 | 全部配置域有说明与示例改法 |
| 旧档兼容 | 内容增删后仍可加载 |

作者指南必含 8 章 `[产品·规划.txt:726-733]`：快速上手 / 配置域参考 / 机制节点门禁 / 物质层级 / 曲线调整 / 功能开关 / 排错 / 迁移。
风险红线 `[产品·规划.txt:761-765]`：只写"有什么"不写"怎么改"；机制门禁藏太深；关功能后流程断裂；校验错误不可定位；**默认配置被误读为"官方平衡"**。

### 1.13.7 阶段6.5 表现力总装验收 `[产品·规划.txt:818-827]`

| 测试 | 通过标准 |
| --- | --- |
| 身份传达 | 最终资产 30 秒 GIF 仍能传达"发电即玩法 + 增量" |
| 可读性 | 最大特效下数字 / 进度 / 瓶颈诊断仍清晰 |
| 爽感 | 升级 / 演化反馈让人想继续；微反馈不烦 |
| 静音 / 强度 | 可静音、反馈强度可调 |
| 性能 | 低端预设可玩，特效不造成 tick 尖峰 |
| 可替换 | 资源包覆盖 / 主题色配置生效，不牵动逻辑 |
| 文案 | 无占位字符串，暂挂命名关闭 |
| 逻辑不变 | 换资产不影响吞吐 / 联系 / 平衡 |

量产硬规则 `[产品·规划.txt:806-812]`：
- 严格执行切片冻结的美术规格：静谧、诡异、吞噬、伤口；极简几何 + 边缘发光 + 粒子。
- 占位 → 最终**不得改变判定箱、UI 布局、逻辑**；要改布局必须回切片规格修订。
- 每个最终资产必须有**覆盖路径**；包作者可 reskin。
- 特效 / 音效必须遵守反馈触发器表；微反馈节流；**数字与进度条永远第一**。
- 三时代视觉必须可区分，但单核心身份不变。

门禁 `[产品·规划.txt:835-836]`：总装验收通过 → 阶段7。若发现必须改逻辑 / 平衡 → 回框架或内容阶段，**不得在美术阶段偷改**。

### 1.13.8 阶段7 验收 `[产品·规划.txt:106-108]`

- 干净环境可安装运行。
- 关键流程无阻断。
- 文档足够让玩家和整合包作者上手。
- 完整测试项：安装、存档、升级、多人/单人、可选依赖、配置重置、性能、崩溃恢复。

---

# 第二部分 · 技术实施（源自 docs/archive/PLAN.md 有效部分 + 代码现状，可被技术方案修正）

> 本部分**不含产品规则**。凡与第一部分冲突的技术选择，以第一部分为准并改造技术。
> `docs/archive/PLAN.md` 中仍然有效的技术章节：§2（版本矩阵）、§4（注册清单）、§5.1（仪式实现）、§5.2–5.3（投料/公式，**作为历史实现记录**）、§5.6/5.7（输出与 FE）、§6（AE2 集成，全部有效）、§7（线程/存档/同步）、§8（文件树）、§10.1（环境风险）、§10.3（UNVERIFIED 清单）。
> `docs/archive/PLAN.md` 中已失效的产品章节：§1（定位/闭环，被 v1.1 取代）、§3（M1–M4 里程碑）、§5.5（升级树节点表，被三分支/三层结构取代）、§9（切片划分中的产品口径）、§10.4（未决项，部分已由 `规划.txt` 回答）。

## 2.1 版本与构建矩阵

### 2.1.1 钉选值（全部 `[实测·编译]` 或 `[实测·运行]`）

| 项 | 值 | 证据 |
| --- | --- | --- |
| Minecraft | **1.21.1** | `gradle.properties:10` `[静态]`；mod list 显示 `Minecraft 1.21.1` `[实测·运行]` |
| Mod 加载器 | **NeoForge 21.1.249** | `gradle.properties:11`；`run/logs` mod list `NeoForge 21.1.249` `[实测·运行]` |
| Gradle 插件 | **`net.neoforged.moddev` 2.0.144** | `build.gradle:4` `[实测·编译]` |
| Gradle wrapper | **9.2.1**（distributionUrl 已换腾讯镜像，`networkTimeout=120000`） | `gradle/wrapper/gradle-wrapper.properties`；`build` 成功 `[实测·运行]` |
| JDK | **21**（toolchain 声明 21；实跑 Temurin 21.0.13.1+2 LTS） | `build.gradle:27`；run logs `JVM identified as ... 21.0.13.1+2-LTS` `[实测·运行]` |
| AE2 编译依赖 | `org.appliedenergistics:appliedenergistics2:19.2.20`，**无 classifier（完整 jar，8,242,323 B）**，`compileOnly` | `build.gradle:17`；Maven Central 实测 `[实测·编译]` |
| AE2 运行时 | `appliedenergistics2-19.2.20.jar` + `guideme-21.1.1.jar` 放 `run/mods/` | `run/mods/` 实际存在两个 jar `[实测·运行]` |
| GuideME | `21.1.1`（AE2 的 UI 前置；**不在本项目 toml 里声明**，由 AE2 自己声明） | `run/logs` mod list `GuideME 21.1.1` `[实测·运行]` |
| 映射 | 官方 mojmap（moddev 默认，无需 Parchment） | `docs/archive/PLAN.md:74` `[技术·docs/archive/PLAN.md §2.1]` |
| 仓库 | `mavenCentral()` + `maven.neoforged.net/releases` | `build.gradle:8-13` `[实测·编译]` |
| 许可证 | MIT（项目）；AE2 API = MIT、AE2 实现 = LGPL-3.0-or-later | `LICENSE`、`docs/archive/PLAN.md:164-171` `[技术·docs/archive/PLAN.md §2.4]` |
| 版本号 | 0.1.0 | `gradle.properties:28` |

### 2.1.2 时代判定（era reasoning）

- 元数据文件：`src/main/resources/META-INF/neoforge.mods.toml` → **NeoForge 现代线**（1.20.5+ 的命名形态）。
- MC 1.21.1 落在「Modern 1.20.5–1.21.x」band → **JDK 21 强制**（不是 17）。
- moddev 插件 + Gradle 9.x + kotlin/groovy DSL（本项目 Groovy）→ 现代工具链，JDK 由 toolchain + 显式 `org.gradle.java.installations.paths` 提供。
- 结论：**现代线、无原版 MCP 映射问题、`neoforge.mods.toml` 为唯一元数据、无 `mcmod.info`/`mods.toml`。**

### 2.1.3 本机环境特殊项（已固化，勿删）

`[实测·运行]`，来源 `gradle.properties:4, :33-37`：

| 项 | 值 | 为什么 |
| --- | --- | --- |
| JDK21 路径 | `C:/Users/X3259/.jdks/jdk-21.0.13.1+2` | foojay 自动下载走不通，JDK21 是手动装的 |
| HTTP/HTTPS 代理 | `127.0.0.1:7890` | Java 直连 `maven.neoforged.net` 会超时 |
| IPv4 优先 | `-Djava.net.preferIPv4Stack=true` | 避免解析到不可达的 IPv6 |
| 编码 | `-Dfile.encoding=UTF-8` + `options.encoding = 'UTF-8'` | 源码含中文，必须 UTF-8 |
| 内存 | `-Xmx3G` | 反编译阶段需要 |

> `gradle.properties` **必须纯 ASCII**（Gradle 按 ISO-8859-1 读，中文注释会乱码并破坏 `neoforge.mods.toml` 的占位符展开）。这是 `docs/archive/PLAN.md:111` 与 `docs/archive/NOTES.md:23` 都写过的坑。

## 2.2 项目结构

### 2.2.1 现状（24 个 Java 文件 / 2,229 行；19 个资源文件；零 PNG）`[静态]`

```
void-core/
├─ 规划.txt                  ← 产品权威（850 行）
├─ docs/archive/PLAN.md                   ← 历史技术参考（1,046 行，产品规则已过时）
├─ docs/plan/PLAN_V2.md                ← 本文档
├─ docs/plan/CONFLICTS.md              ← 冲突清单
├─ docs/reports/PROJECT_AUDIT.md / docs/plan/RISKS.md / docs/plan/STATUS.md / docs/archive/NOTES.md / README.md / docs/archive/AGENT_ROLES.md
├─ LICENSE / build.gradle / settings.gradle / gradle.properties
├─ gradlew / gradlew.bat / gradle/wrapper/
├─ _artifacts 外层：AE2 + GuideME jar（运行原料）
├─ src/main/java/dev/voidcore/
│  ├─ VoidCore.java                  @Mod 主类：挂 6 个 DeferredRegister、注册 config、FMLCommonSetupEvent 里 setBlockEntity
│  ├─ VoidCoreConfig.java            15 个 ModConfigSpec 键 + Params record
│  ├─ registry/ (7)
│  │  ├─ ModBlocks                  void_core（普通 Block）、power_core（AEBaseEntityBlock）
│  │  ├─ ModItems                   + 2 个 BlockItem、面板（stacksTo 1）、兼容卡（stacksTo 1）
│  │  ├─ ModBlockEntities           BlockEntityType.Builder.of(PowerCoreBlockEntity::new, POWER_CORE)
│  │  ├─ ModMenus                   IMenuTypeExtension.create(PowerCoreMenu::new)
│  │  ├─ ModDataComponents          voidcore:core_link（persistent + networkSynchronized）
│  │  ├─ ModCreativeTabs            main 页 4 项
│  │  └─ ModCapabilities            仅注册 AECapabilities.IN_WORLD_GRID_NODE_HOST
│  ├─ block/  VoidCoreBlock（+codec）、PowerCoreBlock（AEBaseEntityBlock，useItemOn=投料）
│  ├─ blockentity/ PowerCoreBlockEntity  AENetworkedBlockEntity：tick/BE 状态/NBT/卡槽/掉落
│  ├─ event/ GenesisHandler           左键三层压缩仪式
│  ├─ item/ VoidCorePanelItem（绑定+开窗+tooltip）、VoidCompatCardItem（仅 tooltip）
│  ├─ menu/ PowerCoreMenu             9 个 ContainerData + clickMenuButton + stillValid
│  ├─ client/ ClientSetup、PowerCoreScreen（纯 fill/drawString + 3 个 Button）
│  └─ logic/ CoreMath（九步纯函数）、Upgrade、UpgradeCost、UpgradeTree、CoreLink、Payments
└─ src/main/resources/
   ├─ META-INF/neoforge.mods.toml    modLoader="javafml" + 3 个 required 依赖
   ├─ pack.mcmeta
   ├─ assets/voidcore/lang/{zh_cn,en_us}.json
   ├─ assets/voidcore/blockstates/{void_core,power_core}.json
   ├─ assets/voidcore/models/block/{void_core,power_core}.json
   ├─ assets/voidcore/models/item/{void_core,power_core,void_core_panel,void_compat_card}.json
   ├─ data/voidcore/recipe/{power_core,void_core_panel,void_compat_card}.json
   ├─ data/voidcore/loot_table/blocks/{void_core,power_core}.json
   ├─ data/voidcore/tags/item/rich_fuel.json      （空集 values: []）
   └─ data/minecraft/tags/block/mineable/pickaxe.json
```

### 2.2.2 分层依赖（关键架构事实）`[静态]`

```
VoidCore（主类）
  ├─→ registry/* ──→ block/* ──→ blockentity/*
  │                            ├→ blockentity ──→ logic/CoreMath ──→ VoidCoreConfig.Params
  │                            ├→ blockentity ──→ logic/UpgradeTree ──→ Upgrade, UpgradeCost
  │                            └→ blockentity ──→ logic/Payments ──→ AE2 MEStorage
  ├─→ menu/PowerCoreMenu ──→ blockentity, logic/UpgradeTree
  ├─→ client/PowerCoreScreen ──→ menu, logic/UpgradeTree（仅客户端）
  └─→ event/GenesisHandler ──→ registry/ModItems
logic/CoreMath ← 只依赖 VoidCoreConfig.Params（纯函数，无 BE / 无 MC 类型）★ 唯一可单测层
item/VoidCorePanelItem ──→ logic/CoreLink, menu/PowerCoreMenu, blockentity
```

**这是当前架构最好的部分**：`logic` 层除 `Payments` 外均无 AE2 依赖；`CoreMath` 完全纯净。
**改造要求**：C2（吞吐驱动）的改造必须**保住这个分层**——新的吞吐/供给计算仍然放进 `logic` 的纯函数，不要把 AE2 或 tick 逻辑渗进去。

## 2.3 注册清单

### 2.3.1 注册总表 `[静态]` + `[实测·运行]`（创造页 4 项已加载）

命名空间 `voidcore`；包名 `dev.voidcore`（**命名待 Q1 裁决，见 docs/plan/CONFLICTS.md C6**）。

| # | 注册类型 | id | Java 类 | 职责 |
| --- | --- | --- | --- | --- |
| 1 | `Block` | `voidcore:void_core` | `block/VoidCoreBlock` | 惰性方块：仪式产物、合成材料；无 BE；`strength(50, 1200)` |
| 2 | `BlockItem` | `voidcore:void_core` | （`ModItems`） | 可放置/可合成形态 |
| 3 | `Block` | `voidcore:power_core` | `block/PowerCoreBlock` | 发电核心（`AEBaseEntityBlock`），承载 BE 与交互 |
| 4 | `BlockItem` | `voidcore:power_core` | — | 物品形态 |
| 5 | `BlockEntityType` | `voidcore:power_core` | `blockentity/PowerCoreBlockEntity` | 网格节点、投料、联系度、能量输出、卡槽 |
| 6 | `Item` | `voidcore:void_core_panel` | `item/VoidCorePanelItem` | 可合成、随身打开 GUI、存 `CoreLink` 组件 |
| 7 | `Item` | `voidcore:void_compat_card` | `item/VoidCompatCardItem` | **FE 输出类型解锁卡**（已裁决 AD-4）：不插卡→AE 输出；插卡→切换为 FE 输出。不增产能、不依赖 Mekanism。当前仅 tooltip |
| 8 | `MenuType` | `voidcore:power_core` | `menu/PowerCoreMenu` | 面板 GUI 容器（无 Slot，只有 `ContainerData`） |
| 9 | `DataComponentType` | `voidcore:core_link` | `logic/CoreLink` | 面板 ↔ 核心绑定（维度 + 坐标） |
| 10 | `CreativeModeTab` | `voidcore:main` | `registry/ModCreativeTabs` | 创造标签页，4 项，图标 = `power_core` |
| 11 | 能力 | `AECapabilities.IN_WORLD_GRID_NODE_HOST` × `POWER_CORE` | `registry/ModCapabilities` | 线缆能找到网格宿主 |
| 12 | 配方（有序）×3 | `voidcore:{power_core,void_core_panel,void_compat_card}` | JSON | 见 `docs/archive/PLAN.md §5.4`（**产品口径待 C5 复核**） |
| 13 | 战利品表 ×2 | `voidcore:blocks/{void_core,power_core}` | JSON | 掉自身 |
| 14 | 方块标签 | `minecraft:mineable/pickaxe` 追加两项 | JSON | 镐子可挖 |
| 15 | 物品标签 | `voidcore:rich_fuel`（空集） | JSON | 富矿白名单（**语义待 C14 改造**） |

### 2.3.2 资源约定（1.21.1 特有）`[实测·运行]`

- `pack.mcmeta`：`pack_format = 34`（1.21.1 资源包格式）。
- 数据包目录为**单数**：`data/voidcore/recipe/`、`data/voidcore/loot_table/`、`data/voidcore/tags/item/`、`data/minecraft/tags/block/`。
- 配方 `result` 用 `{"id": ..., "count": ...}`（1.21 形态）。
- **零二进制资源策略仍然有效**：模型 JSON 直接引用原版贴图（`minecraft:block/obsidian`、`minecraft:block/crying_obsidian`、`minecraft:item/ender_eye`、`minecraft:item/paper`）。后续换美术只需改 1 行 JSON。
  - 该策略符合 `规划.txt:245`（美术不阻塞验收）与 `规划.txt:810`（资产必须有覆盖路径）。
- `neoforge.mods.toml` 的 `${...}` 由 `processResources` 展开（Groovy 模板）→ **该文件里除要展开的占位符外不得出现任何其它 `${}` 文本**，否则构建以模板解析失败报错。

## 2.4 AE2 集成签名

> 来源：AE2 源码分支 `neoforge/v19.2.20`（与 Maven `appliedenergistics2-19.2.20-sources.jar` 同源），`docs/archive/PLAN.md` 记录核实日期 2026-11-25；本次核对补充证据等级。
> **用法已成立**：`[实测·编译]`（当前代码用这些签名编译通过）。
> **运行行为未验证**：`[UNVERIFIED]`（存档无任何 AE2 物品使用记录 → 从未真的接过 ME 网络）。

### 2.4.1 接入 ME 网格

| 项 | 结论 | 等级 |
| --- | --- | --- |
| BE 基类 | `PowerCoreBlockEntity extends appeng.blockentity.grid.AENetworkedBlockEntity` | `[实测·编译]` |
| 方块基类 | `PowerCoreBlock extends appeng.block.AEBaseEntityBlock<PowerCoreBlockEntity>` | `[实测·编译]` |
| 必须做的三件事 | ① 构造器里对 `getMainNode()` 调链式 setter（`setIdlePowerUsage(0)`）<br>② **不要**自己管节点 `create/destroy/load/save`（基类已做）<br>③ **不要**在构造器里 `create(...)` | `[技术·docs/archive/PLAN.md §6.1A]` |
| `setBlockEntity(...)` 必须调用 | `AEBaseEntityBlock#newBlockEntity` 实现是 `blockEntityType.create(pos, state)` → 不调用则 NPE。<br>安全时机：`FMLCommonSetupEvent`（mod 总线），用 `ModBlocks.POWER_CORE.get()` + `ModBlockEntities.POWER_CORE.get()` | `[实测·运行]`（`runServer`/`runClient` 无 NPE） |
| ticker | 服务端专用：`setBlockEntity(..., null, PowerCoreBlockEntity::serverTick)`，签名 `(Level, BlockPos, BlockState, BE) -> void` | `[实测·编译]` + `[实测·运行]` |
| 线缆连接类型 | 默认 `getCableConnectionType(Direction)` = `AECableType.SMART`；M1 保持默认 | `[技术·docs/archive/PLAN.md §6.1C]`；连上与否 `[UNVERIFIED]` |
| 网格宿主能力 | `event.registerBlockEntity(AECapabilities.IN_WORLD_GRID_NODE_HOST, ModBlockEntities.POWER_CORE.get(), (be, side) -> be)` | `[实测·编译]` + `[实测·运行]`（无 "provider already registered" 崩溃） |
| 掉落钩子 | `addAdditionalDrops(Level, BlockPos, List<ItemStack>)` 覆写；基类会自动生成掉落物。**方块本体由 loot_table 负责**，此处只加卡 | `[实测·编译]` |

### 2.4.2 向 ME 网格注入能量

**结论：`IEnergyService#injectPower(double, Actionable)`，经 `IGrid#getEnergyService()`。**
不要实现 `IPassiveEnergyGenerator`（语义是恒定被动供能、需注册为 grid service），不要实现 `IAEPowerStorage`（那是存储方块的对外接口）。

| 项 | 签名 / 语义 | 等级 |
| --- | --- | --- |
| `double injectPower(double amt, Actionable mode)` | 注入能量，**返回网络无法接收的多余量**（0 = 全吸收） | `[实测·编译]`；返回值语义 `[技术·docs/archive/PLAN.md §6.2]` |
| `IEnergyService getEnergyService()` | `IGrid` 的 default 便捷方法 | `[实测·编译]` |
| `isNetworkPowered()` / `getStoredPower()` / `getMaxStoredPower()` | 网络是否已供电 / 现存电量 / 容量 | `[技术·docs/archive/PLAN.md §6.2]`，本项目未用 |
| 试探能否吃下 1 AE | `energy.injectPower(1, Actionable.SIMULATE) == 0` | `[技术·docs/archive/PLAN.md §6.2]`（`VibrationChamberBlockEntity` 同款），本项目未用 |
| `Actionable` 包名 | `appeng.api.config.Actionable` | `[实测·编译]`（`docs/archive/PLAN.md:697` 曾标 UNVERIFIED，现已证实） |

**我们与振动室的差异（技术决策，仍然有效）**：振动室用 `IGridTickable` + `TickingRequest(TickRates.VibrationChamber, ...)`，涉及**非 API 类** `appeng.core.settings.TickRates` 与休眠机制。本项目**不用 `IGridTickable`**，改用 `AEBaseEntityBlock#setBlockEntity` 注入的普通 `BlockEntityTicker`。
代价：无玩家时也每 tick 跑一次（`injectPower` 很轻，可接受）。`[技术·docs/archive/PLAN.md §6.2]`

### 2.4.3 从 ME 网络抽取材料（支付升级）

**结论**：`grid.getStorageService().getInventory().extract(AEItemKey.of(stack), amount, Actionable.SIMULATE|MODULATE, IActionSource.ofPlayer(player))`，**先 SIMULATE 全量校验、再 MODULATE 实际扣**，失败逆序回滚。
**不用** `StorageHelper.poweredExtraction`（它会按 `PowerMultiplier.CONFIG` 从 `IEnergySource` 扣 AE 搬运费，语义是"机器用电搬东西"）。

| API | 签名 | 等级 |
| --- | --- | --- |
| `IStorageService#getInventory()` | `MEStorage getInventory()` | `[实测·编译]` |
| `MEStorage#extract` | `long extract(AEKey what, long amount, Actionable mode, IActionSource source)` | `[实测·编译]` |
| `MEStorage#insert` | `long insert(AEKey what, long amount, Actionable mode, IActionSource source)` | `[实测·编译]` |
| `AEItemKey.of(ItemStack)` | 空栈 → `null` | `[实测·编译]` |
| `IActionSource.ofPlayer(Player)` | **必须用这个**（触发 AE2 安全终端/权限校验；`empty()` 会被当机器，可能绕过权限） | `[技术·docs/archive/PLAN.md §6.3]` |

**两个必须记住的坑** `[技术·docs/archive/PLAN.md §6.3]`：
1. **`MEStorage#extract` 完全忽略堆叠上限** → 按需求量抽取，绝不传 `Integer.MAX_VALUE`。
2. **`getCachedInventory()` 只读且每 tick 至多刷新一次** → 只能做"够不够"的快速预判，扣料必须走 `extract(..., MODULATE, ...)`。

**当前实现的状态**：`Payments.payFromMe` 已实现"全量 SIMULATE → 全量 MODULATE → 逆序回滚"，逻辑完整 `[实测·编译]`，但 **ME 分支从未跑过** `[UNVERIFIED]`。
**产品口径提醒**：`规划.txt:243` 要求「无 ME 网络时核心必须可运行」→ 该通道必须始终是**增强**而非必需（见 docs/plan/CONFLICTS.md C1）。

### 2.4.4 面板 ↔ 核心绑定

**结论：自定义 `DataComponentType` + `record CoreLink(ResourceKey<Level> dimension, BlockPos pos)`。**

| 项 | 内容 | 等级 |
| --- | --- | --- |
| 注册 | `DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MODID)`，`.persistent(CODEC)` + `.networkSynchronized(STREAM_CODEC)` | `[实测·编译]` + `[实测·运行]` |
| 硬约束 | `DataComponentType.Builder` 必须至少给 `persistent` 或 `networkSynchronized` 之一，否则 NPE | `[技术·docs/archive/PLAN.md §6.4]` |
| 未绑定表示 | 不给默认值（record 不可 null）；`ItemStack#get(CORE_LINK)` 返回 `null` 即"未绑定" | `[实测·编译]` |
| 备选方案否决理由 | AE2 `GridLinkables`（语义是网格内链接，非物品远程指针）；`custom_data`（无类型约束与 Codec 校验）；面板+核心共用 BE（面板是随身物品，无 BE） | `[技术·docs/archive/PLAN.md §6.4]` |
| `BlockPos.STREAM_CODEC` | 存在（`docs/archive/PLAN.md:767` 曾标 UNVERIFIED，现已证实） | `[实测·编译]` |
| 绑定/打开流程 | `useOn`（右键 power_core）写组件；`use`（右键空气）校验 维度存在 + BE 类型 + 距离 + 跨维度开关，全通过才 `openMenu`，否则发消息并**清除失效组件** | `[实测·编译]`；实机 `[实测·存档]`（面板被使用 2 次） |

### 2.4.5 FE（NeoForge Energy）能力

| 项 | 值 / 签名 | 等级 |
| --- | --- | --- |
| 接口 | `net.neoforged.neoforge.energy.IEnergyStorage`：`receiveEnergy(int, boolean)`、`extractEnergy(int, boolean)`、`getEnergyStored()`、`getMaxEnergyStored()`、`canExtract()`、`canReceive()` | `[技术·docs/archive/PLAN.md §6.5]` |
| 现成实现 | `EnergyStorage`（可子类化覆写 `canExtract/canReceive`）、`ComponentEnergyStorage`、`EmptyEnergyStorage` | 同上 |
| 能力类型 | `Capabilities.EnergyStorage.BLOCK`（`BlockCapability<IEnergyStorage, @Nullable Direction>`） | 同上 |
| 注册 | `event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ModBlockEntities.POWER_CORE.get(), (be, side) -> be.hasCompatCard() ? be.getFeHandler() : null)` | 同上 |
| 动态开关 | 装/卸卡后**必须** `level.invalidateCapabilities(pos)`（否则邻接机器缓存里仍是旧 provider） | 同上；具体重载 `[技术·docs/archive/PLAN.md §10.3 U7]` |
| **当前状态** | **完全未实装**：`ModCapabilities` 明确注释"不注册 EnergyStorage"；`feStored` 只存 NBT 不参与计算；卡槽无 UI 入口 | `[静态]` |

> 产品要求：FE 兼容**提升为 1.0 必带且仍可开关**（`规划.txt:218`）→ 该能力必须实装，且开关语义是「换出口」不是「断电」（docs/plan/CONFLICTS.md C7）。

### 2.4.6 AE2 集成「禁用清单」（rv6 老机制，编译必炸）`[技术·docs/archive/PLAN.md §6.6]`

| 已移除 / 不存在 | 替代 |
| --- | --- |
| `@AEPlugin`、`AEApi.instance()`、`AEApi#grid()` | 无插件注册表概念；用 `GridHelper.createManagedNode` / `IManagedGridNode` |
| `MENetworkEvent` / `MENetworkPowerStorageEvent` | `IGrid#postEvent(GridEvent)` / `GridServices.register` / `GridHelper.addEventHandler` |
| `IGridCache`、`IGridHost`、`IGridTileEntity` | `IGridNode`、`IManagedGridNode`、`IGridService`、`IGridNodeService` |
| `IAEStack`、`IMEMonitor`、`IAEItemStack` | `AEKey` / `AEItemKey` / `MEStorage` / `KeyCounter` |
| `IStorageGrid`、`IEnergyGrid`（老名字） | `IStorageService`、`IEnergyService` |
| `TileEntity` / `ITickableTileEntity` | 1.21 是 `BlockEntity`；tick 用 `EntityBlock#getTicker` 或 `IGridTickable` |

## 2.5 线程 / 存档 / 同步约定

### 2.5.1 服务端权威 `[技术·docs/archive/PLAN.md §7.1]` + `[静态]`

- **所有**状态修改只在服务端（`if (level.isClientSide()) return;`；ticker 已按 `clientTicker == null` 只在服务端跑）。
- 客户端只做显示：`PowerCoreScreen` 从 `menu` 的 `ContainerData` 读值，**不**直接读 BE 字段（跨线程 + 未同步）。

### 2.5.2 NBT 键表 `[静态]`

| 字段 | 类型 | NBT key | 说明 |
| --- | --- | --- | --- |
| `contact` | double | `"contact"` | 联系度 0..1 |
| `emaRate` | double | `"ema"` | 投料速度 EMA（**C2 改造后降级为诊断量**） |
| `pendingUnits` | double | `"pending"` | 待消化（**C3 改造对象**） |
| `wasteAccum` | double | `"waste"` | 统计 |
| `levels` | int[] | `"upg"`（`IntArrayTag`） | 各升级等级（**C9 改造对象：改为 id→level 映射**） |
| 卡槽 | — | `"card"` | `ItemStackHandler#serializeNBT(HolderLookup.Provider)` |
| FE 缓冲 | int | `"fe"` | 仅兼容卡模式有意义（**当前不参与计算**） |

### 2.5.3 存档钩子（AE2 特有坑）`[实测·编译]` + `[技术·docs/archive/PLAN.md §7.2]`

- 覆写 **`saveAdditional(CompoundTag, HolderLookup.Provider)`** 与 **`loadTag(CompoundTag, HolderLookup.Provider)`**。
- **AE2 把 vanilla 的 `load` 改名成 `loadTag`**，且 `loadAdditional` 在 AE 基类里是 **final**（不可覆写）→ 覆写错方法会"存得住但读不回"，是本项目最容易踩的坑之一。
- 读档要做 NaN / 负值夹取（当前 `loadTag` 已做）。
- 改值后调 `setChanged()`；**不要**每 tick 调（区块脏标记刷爆）。当前策略：显著变化 + 每 20 tick。
- 基类已处理 `getMainNode().saveToNBT/loadFromNBT` → 子类**不要**再存节点。

### 2.5.4 客户端同步（两条通道）`[技术·docs/archive/PLAN.md §7.3]` + `[静态]`

| 需求 | 机制 | 现状 |
| --- | --- | --- |
| GUI 内的联系度/输出/等级 | `AbstractContainerMenu` + `ContainerData`（9 个 int：`[contactPermille, emaRateMilli, aePerTickX100, mode, level0..level4]`） | 已实现 |
| 方块外观（时代Ⅱ形态、白洞） | `getUpdateTag()` + `getUpdatePacket()` + `sendBlockUpdated(...)`，或在 `updateBlockStateFromBlockEntity` 里换 BlockState | **未做**，`PowerCoreBlock` 保留覆写点 |
| 客户端 tick | `setBlockEntity(..., clientTicker = null, ...)` | 无客户端 tick |

- `stillValid` `[静态]`：`player.isAlive()` + 核心方块仍是 `POWER_CORE` + 同维度时距离 ≤ `link.maxDistance`（0 = 不限）+ 跨维度直接放行。
- 升级按钮走 **vanilla `clickMenuButton`**（`ServerboundContainerButtonClickPacket` 自带）→ **不需要自定义网络包**。这是当前实现的关键简化，不要退回自定义包。

### 2.5.5 生命周期清单（BE）`[技术·docs/archive/PLAN.md §7.4]` + `[静态]`

| 时机 | 做什么 | 谁做 |
| --- | --- | --- |
| 构造 | `super(...)`；`getMainNode().setIdlePowerUsage(0)` | 我们 |
| `onReady()` | 基类 `getMainNode().create(level, pos)` | 基类 |
| `setRemoved()` / `onChunkUnloaded()` | 基类 `destroy()` | 基类 |
| 每 tick（服务端） | 公式推进 + 输出 | 我们 |
| 被破坏 | 基类掉 `addAdditionalDrops`（卡槽里的卡） | 覆写 |
| 存档/读档 | `saveAdditional` / `loadTag` | 我们 + 基类（节点） |
| 卡槽变化 | `setChanged()` + `invalidateCapabilities()` + `markForUpdate()` | 我们 |

## 2.6 已知实现约束与坑

### 2.6.1 AE2 基类的强制约束（违反即运行期 NPE / 静默失效）

| # | 约束 | 后果 | 证据 |
| --- | --- | --- | --- |
| K1 | `setBlockEntity(...)` 必须在 `FMLCommonSetupEvent` 里调用（不能在方块注册 lambda 里 `.get()` BlockEntityType） | `newBlockEntity` NPE | `VoidCore.java:64-70` `[实测·运行]` |
| K2 | 方块**必须**继承 AE 方块基类（`AEBaseBlock`/`AEBaseEntityBlock`） | `getItemFromBlockEntity()` 假定方块是 AE 方块 → NPE | `[技术·docs/archive/PLAN.md §6.1A 第 3 条]` |
| K3 | **不要**覆写 `loadAdditional`（final），覆写 `loadTag` | 存得住但读不回 | `[实测·编译]`（代码注释明确） |
| K4 | **不要**自己管网格节点的 create/destroy/load/save | 节点重复创建 / 泄漏 | `[技术·docs/archive/PLAN.md §6.1A 第 2 条]` |
| K5 | 每个 `Block` 子类 1.20.5+ 要 `codec()`；`AEBaseBlock` 是否已提供需试 | 编译报"未实现抽象方法" | `[实测·编译]` 已解决：`PowerCoreBlock.CODEC = simpleCodec(...)`，返回类型写具体类可协变 |
| K6 | `getRenderShape` 基类默认可能是 INVISIBLE | 方块不可见 | `[实测·编译]` 已显式 `return RenderShape.MODEL` |
| K7 | 投料走 `useItemOn`，且**必须让面板物品先走 `super`** | 面板被 `feed()` 当燃料销毁 | `PowerCoreBlock.java:74-76` `[实测·编译]` |
| K8 | `AEBaseEntityBlock#onRemove` 会掉 `addAdditionalDrops` 里的东西 | 与 loot_table 叠加会掉两份 | `[技术·docs/archive/PLAN.md §10.3 U10]`；当前只加卡，方块本体归 loot_table |

### 2.6.2 AE2 符号的 UNVERIFIED 残留（`docs/archive/PLAN.md §10.3` 原清单，本次核对后的状态）

| # | 待确认项 | 当前状态 |
| --- | --- | --- |
| U1 | AE2 是否已自动为 BE 注册 `IN_WORLD_GRID_NODE_HOST` | **已解决**：需自注册，否则线缆连不上；`runServer` 无 "provider already registered" `[实测·运行]` |
| U2 | `AEBaseBlock`/`AEBaseEntityBlock` 是否已提供 `codec()` | **已解决**：需自己提供 `simpleCodec(...)` `[实测·编译]` |
| U3 | `AEBaseEntityBlock#setBlockEntity` 泛型形态 | **已解决**：可直接传 `PowerCoreBlockEntity.class` `[实测·编译]` |
| U4 | `appeng.api.config.Actionable` 包名 | **已解决** `[实测·编译]` |
| U5 | `BlockPos.STREAM_CODEC` / `ResourceKey.streamCodec(...)` | **已解决** `[实测·编译]` |
| U6 | `DeferredRegister.createDataComponents(...)` 是否存在 | 未试；保守写法已工作，不必改 |
| U7 | `Level#invalidateCapabilities(BlockPos)` 的准确重载 | 代码已调用且编译通过 `[实测·编译]`；**运行期行为 `[UNVERIFIED]`**（FE 能力未注册，无实际切换可测） |
| U8 | 1.21.1 配方 `result` 格式 | **已解决**：`{"id":..., "count":...}`；`runServer` 加载 1784 recipes 无解析错误 `[实测·运行]` |
| U9 | `guideme-21.1.1.jar` 的 Maven 路径 | **已解决**：`run/mods/guideme-21.1.1.jar` 存在且加载 `[实测·运行]` |
| U10 | `getDrops` 与 loot_table 是否掉两份 | 当前设计：loot_table 掉方块本体，`addAdditionalDrops` 只掉卡 → 未出现双掉 `[实测·存档]` |
| **U11（新增）** | `injectPower` 返回值语义（余量）在 19.2.20 的实际行为 | `[UNVERIFIED]`（从未接网跑过） |
| **U12（新增）** | 线缆是否真的能连上 `PowerCoreBlockEntity`（`AECableType.SMART` 默认值 + 6 面无朝向变体） | `[UNVERIFIED]` |
| **U13（新增）** | `IManagedGridNode#setFlags()` 空参调用是否可接受 | **已解决**：编译通过且运行无异常 `[实测·运行]` |
| **U14（新增）** | 多项升级同时点击时的服务端并发安全（单人创造模式未测） | `[UNVERIFIED]` |

### 2.6.3 环境坑（按严重度）`[技术·docs/archive/PLAN.md §10.1]` + `[实测·运行]`

| # | 坑 | 影响 | 缓解 |
| --- | --- | --- | --- |
| E1 | **非 ASCII 路径**（`X:\AI\AI对话\我的世界模组开发\void-core`） | NeoForm 解压/反编译偶发 `MalformedInputException`；`gradle.properties` 写中文会因 ISO-8859-1 读取而乱码 | ① `gradle.properties` / `build.gradle` **纯 ASCII**；② 源码 UTF-8；③ 首个失败信号就 `robocopy` 到 `%TEMP%\voidcore-build` 构建，成功回拷 `build/libs`。**不要**为绕路径改代码 |
| E2 | 首次构建下载 NeoForm/NeoForge 并反编译（10–30 分钟） | `mc_gradle` 超时被杀 → 误判失败 | 首次 `build` 用大超时（≥30 分钟）；被中断直接重跑（Gradle 缓存会续）；先看 `build/` 是否已有 `neoForm` 产物再判失败 |
| E3 | 本机 `JAVA_HOME` = JDK 17（非 21） | 直接用 17 编译会 `invalid release 21` | 靠 toolchain 21 + 显式 `org.gradle.java.installations.paths`。**不要**改 `JAVA_HOME`，**不要**降级 `sourceCompatibility` |
| E4 | `runClient` 缺 AE2/GuideME → FML 拒载 | 误判"代码错" | 两个 jar 放 `run/mods/`（已在位） |
| E5 | wrapper 9.2.1 与 moddev 2.0.144 兼容性 | 配置阶段 `UnknownPluginException` | 已实测可用；若炸，唯一允许的调整是把 wrapper 降到 8.14.3 并在文档记一行，**不要**改插件版本 |
| E6 | AE2 `:api` classifier 只含 `appeng.api` | `AEBaseEntityBlock` / `AENetworkedBlockEntity` 全部 cannot find symbol | **必须用完整 artifact**（无 classifier）；`build.gradle:17` 已正确 |
| E7 | `gradle.properties` 里的代理与 JDK 路径 | 删了就无法构建 | 见 2.1.3，**勿删** |

### 2.6.4 当前实现的具体缺陷（技术债，按对产品的伤害排序）

| # | 缺陷 | 位置 | 对应产品后果 |
| --- | --- | --- | --- |
| D1 | `consumed` 完全由 `feed()` 供给，核心不主动取 | `CoreMath.java:80`、`PowerCoreBlockEntity.java:204` | 违背 `规划.txt:266`（核心主动向外取） |
| D2 | `pendingUnits` 缓冲允许"先灌爆后慢慢赚" | `CoreMath.java:79-89` | 违背 `规划.txt:268`（超额输入无收益）、`:293`（灌不爆） |
| D3 | 输出公式无「实际吞吐」项、无「模块倍率」项 | `CoreMath.java:109-113` | 违背 `规划.txt:258` |
| D4 | `getLevels()` 返回内部数组引用 | `PowerCoreBlockEntity.java:363-365` | 调用方可改内部状态（当前调用方只读） |
| D5 | 装兼容卡 → AE 输出停止且无 FE 产出 | `PowerCoreBlockEntity.java:156` | 违背 `规划.txt:370`（关功能兜底）、`:218`（FE 必带） |
| D6 | 原理文本 `principleKey` 零调用 | `Upgrade.java:20` / `PowerCoreScreen` | 违背 `规划.txt:621`（节点一句） |
| D7 | 等级存档按下标且长度不等即清零 | `PowerCoreBlockEntity.java:301-306` | 违背 `规划.txt:386`（不得坏档） |
| D8 | 升级节点/成本/材料/文本硬编码在 Java | `UpgradeTree.java:33, :53-59` | 违背 `规划.txt:181`（不写死材料与数值）、`:404`（改值即生效） |
| D9 | 无数据驱动层（无 codec / 无 loader / 无加载期校验） | 全仓 | 违背 `规划.txt:377-379`、`:405` |
| D10 | `ClientSetup` 用弃用的 `EventBusSubscriber.Bus.MOD` | `client/ClientSetup.java` | 仅编译警告 |
| D11 | `Params.fromConfig()` 每 tick 调 10 次 `get()` | `tickServer()` | 极小开销；机器数量上去后需缓存 |
| D12 | `rich_fuel` 标签为空集 + ×5 二元倍率 | `data/.../rich_fuel.json`、`PowerCoreBlockEntity.java:68` | 违背 `规划.txt:244`（分层计价） |
| D13 | 零自动化测试（`test NO-SOURCE`） | `src/test` 不存在 | `CoreMath` 是最适合单测的纯函数，改系数会静默破坏手感 |
| D14 | 无版本控制（`void-core/.git` 不存在） | — | 误改不可回滚，改造前无法留基线 |

## 2.7 参考来源与核实日期

| # | 主题 | 来源 | 日期 | 结论 |
| --- | --- | --- | --- | --- |
| S1 | AE2 1.21.1 版本线 | AE2 仓库分支 `neoforge/v19.2.20` 的 `gradle.properties` | 2026-11-25（`docs/archive/PLAN.md` 记录） | `minecraft_version=1.21.1`、`java_version=21`、`guideme_version=21.1.1` |
| S2 | AE2 Maven 产物 | Maven Central `org/appliedenergistics/appliedenergistics2/19.2.20/` | 2026-11-25 | 完整 jar 8,242,323 B；`:api` 663,342 B（不含 `appeng.block.*`） |
| S3 | AE2 下载页（版本线复核） | [appliedenergistics.org/download](https://appliedenergistics.org/download) | 本次核对 | Minecraft 1.21.1 ↔ AE2 **19.2.20** 对应关系成立 |
| S4 | NeoForge 依赖 type 语义 | [NeoForge 1.21.x 文档（中文译）](https://www.mcmod.cn/post/4403.html#2) / [IModInfo.DependencyType](https://aldak0.ru/javadoc/1.21.10-21.10.x/net/neoforged/neoforgespi/language/IModInfo.DependencyType.html) | 本次核对 | `required` 缺失阻止加载；`optional` 缺失不阻止；`incompatible` 阻止；`discouraged` 警告。**C1 改造依据** |
| S5 | 许可证 | `appeng/api/storage/MEStorage.java`（MIT 头）、`VibrationChamberBlockEntity.java`（LGPL 头） | 2026-11-25 | API = MIT，实现 = LGPL → 只能 compileOnly，不得打包 |
| S6 | 网格接入 / 能量注入 / 库存读写 / 能力定义 | `AENetworkedBlockEntity`、`AEBaseEntityBlock`、`IEnergyService`、`IStorageService`、`MEStorage`、`AEItemKey`、`IActionSource`、`AECapabilities` | 2026-11-25 + 本次编译复核 | 见 2.4 各小节 |
| S7 | NeoForge 能量与能力失效 | `IEnergyStorage` / `EnergyStorage` / `Capabilities.EnergyStorage.BLOCK` / `ILevelExtension.invalidateCapabilities` | 2026-11-25 | 见 2.4.5 |
| S8 | 数据组件 | NeoForge 文档 `docs.neoforged.net/docs/items/datacomponents` | 2026-11-25 | `persistent`/`networkSynchronized` 至少其一 |
| S9 | **技能参考文件过时条目（更正）** | `minecraft-major-mods/references/api/mods-modern.md` | 2026-11-25 | 该文件写"AE2 1.21.1 = 16.x"——**已过时/错误**。1.21.1 线为 **19.2.x**（最新 19.2.20）。本文档与实现一律以 19.2.x 为准 |

---

# 第三部分 · 开发任务（可执行的工作项）

## 3.1 当前已完成（M1 框架，附证据）

> 口径：`[实测·运行]` = 构建/启动实际跑过；`[实测·存档]` = 玩家行为有存档痕迹；`[静态]` = 只有代码。

| # | 已完成项 | 状态 | 证据 |
| --- | --- | --- | --- |
| 1 | 构建链路（moddev 2.0.144 + Gradle 9.2.1 + JDK21 + AE2 compileOnly） | ✅ | `mc_gradle build` → BUILD SUCCESSFUL in 14s，产物 `build/libs/voidcore-0.1.0.jar`（72,820 B）`[实测·运行]` |
| 2 | 服务端启动 | ✅ | `Done (5.329s)!`，Mod List 5 项含 `Void Core 0.1.0 (voidcore)` + `ae2 19.2.20` + `guideme 21.1.1`；`Loaded 1784 recipes` `[实测·运行]` |
| 3 | 客户端启动 | ✅ | 到主菜单，`ERROR/Exception 行数: 0` `[实测·运行]` |
| 4 | 注册体系（2 方块 + 4 物品 + 1 BE + 1 菜单 + 1 数据组件 + 1 创造页 + 1 能力） | ✅ | 创造页 4 项经 `runClient` 加载；存档 stats 记录 `void_core`/`power_core`/`void_core_panel` 被使用 `[实测·运行]` + `[实测·存档]` |
| 5 | 「虚空核心」诞生仪式（左键三层压缩） | ✅（几何待人工复验） | 存档 stats：`bedrock:9`、`obsidian:8`、六种材料各被 pick_up/dropped、`void_core` 被使用 2 次 → 仪式产出链真实触发过 `[实测·存档]` |
| 6 | 发电核心方块 + BE + AE 网格宿主 | 🟡 代码完整，未验证 | `PowerCoreBlock extends AEBaseEntityBlock`、`AENetworkedBlockEntity`、`ModCapabilities` 已注册；**存档无任何 AE2 物品使用记录 → 从未接过 ME 网络** `[静态]` |
| 7 | AE 能量直出 `injectPower` | 🟡 代码完整，未验证 | `tickServer()` 调 `injectPower(ae, MODULATE)`；从未实机跑到 `[静态]` |
| 8 | 投料（右键喂 1 个） | ✅ | `power_core` 被使用；材料有 pick_up/drop 记录 `[实测·存档]` |
| 9 | 九步公式（联系度/EMA/带宽/AE 输出） | 🟡 代码完整，未验证 | `CoreMath.tick()` 与 `docs/archive/PLAN.md §5.3` 逐条对应；**无单测、无实机采样**（`logEnergyPerSecond` 默认 false，0 条采样）`[静态]` |
| 10 | 升级树（3 生效 + 2 锁定，占位成本 flint×1） | ✅（等级递增待复验） | `void_core_panel` 被使用 2 次；`upgrade.ok` 消息路径存在；但无日志证明等级真 +1 `[实测·存档]` |
| 11 | 升级面板 GUI（176×166，纯 `fill`/`drawString`） | ✅（渲染质量待确认） | `runClient` 无 GUI 崩溃；玩家打开过面板 2 次 `[实测·运行]` + `[实测·存档]` |
| 12 | 面板 ↔ 核心绑定（数据组件） | ✅ | `useOn` 写组件、`use` 校验后 `openMenu`；无绑定异常 `[实测·运行]` |
| 13 | 双通道支付 | 🟡 代码完整，ME 分支未验证 | `Payments` 逻辑完整、有回滚；ME 分支从未跑过（无 AE 网络）`[静态]` |
| 14 | 配置生成 | ✅ | `run/config/voidcore-common.toml` 生成，15 键默认值正确 `[实测·运行]` |
| 15 | 资源完整性 | ✅ | 19 个资源文件，零 PNG，模型引用原版贴图 `[静态]` |
| 16 | 文档基础 | ✅ | `docs/reports/PROJECT_AUDIT.md` / `docs/plan/RISKS.md` / `docs/plan/STATUS.md` / `docs/archive/NOTES.md` / `README.md` / `docs/plan/CONFLICTS.md` / 本文档 |

**框架骨架的判定（诚实结论，2026-11-27 更新）**：M1 完成了「能编译、能启动、能注册、能走 UI 路径」的**骨架**，但 `规划.txt` 的 **P0 仍未验收**：① 无 ME 网络也能运行 ✗（当前无网格时零输出；已裁决应输出到其他储能）；② 吞吐驱动 ✗（输入驱动）；③ 三段供需曲线 ✗（无时代概念）；④ FE 必带 ✗（空壳）。

> ✅ **已裁决澄清（2026-11-27）**：① 的「无 ME 网络」指**没有连接 ME 网格**，不是「没有安装 AE2」。AE2 作为模组**必须安装**（`type="required"` 正确）。核心需在无网格时输出到其他储能。

## 3.2 按 规划.txt 阶段划分的待办任务

> 任务编号 `T<阶段>-<序号>`。每条标注：**触发冲突 / 依赖 / 验收依据 / 是否需要产品裁决**。
> 明确：**当前项目定位在「阶段2 未完成」，不是阶段3。** 因为阶段2 的核心验收（灌不爆、三种供给一致、三种配置成立）全部未通过，且底层规则违反 `规划.txt` R1。

### 阶段 0（宪章）— 需要一次复核

| 编号 | 任务 | 说明 |
| --- | --- | --- |
| T0-1 | 用 `规划.txt` + 本文档第一部分替换旧宪章 | 旧宪章（`docs/archive/PLAN.md §1`）的目标用户是「中后期物质溢出者」，已被 `规划.txt:204` 删除 |
| T0-2 | 冻结 P0/P1/P2（v1.1 版） | 重点确认：FE 兼容升入 P0/P1、开局可获取、无 ME 可运行 |
| T0-3 | 命名裁决与查重记录 | `规划.txt:151` 要求四平台检索；`mod_id` 改不改见 Q1 |

### 阶段 1（核心玩法骨架）— 文档层重做

| 编号 | 任务 | 依赖 | 验收依据 |
| --- | --- | --- | --- |
| T1-1 | 重写核心循环图（吞吐驱动版） | T0-2 | `规划.txt:28-30` |
| T1-2 | 编写三层节点结构（系统级/内容级/规则级）的**骨架**节点清单 | T1-1 | `规划.txt:667-683` |
| T1-3 | 编写**全阶段供需匹配曲线**（低/中/高三种配置） | T1-1 | `规划.txt:234-235` |
| T1-4 | 定义需求锚点与「不碾压下一阶段」的量化口径 | T1-3 | `规划.txt:225`、`:607` |
| T1-5 | 三时代演化表（形态 / 规则质变 / 叙事揭示） | T1-2 | `规划.txt:601-607` |
| T1-6 | 物质分层方案（层数 + 效率映射 + 门禁） | T1-1 | `规划.txt:244`、`:611-615`；层数见 Q6 |

### 阶段 2（最小可玩原型）— **当前项目真正的位置**

| 编号 | 任务 | 依赖 | 验收依据 |
| --- | --- | --- | --- |
| **T2-1** | **吞吐驱动改造：核心主动取供给**（新增供给源抽象 + tick 级主动抽取） | T1-1 | `规划.txt:266-268`、`:296`；冲突 C2/C15 |
| **T2-2** | **删除「超额输入产生收益」通道**（供给缓存容量由吞吐上限派生） | T2-1 | `规划.txt:268`、`:293`；冲突 C3 |
| **T2-3** | **输出公式重写**：`输出 = 实际吞吐 × 联系 × 升级倍率 × 模块倍率` | T2-1 | `规划.txt:258-260`；冲突 C2 |
| **T2-4** | ~~AE 依赖降级为 optional + AE 缺失分支~~ | — | ✅ **已废止（2026-11-27 裁决）**：AE2 必须安装，不做降级。见 docs/design/ARCH_DECISIONS.md AD-1 |
| T2-5 | 供给耗尽平滑下降（不报错不崩溃） | T2-3 | `规划.txt:294` |
| T2-6 | 三种供给方式（手动/容器/AE）输出一致性实现 | T2-1 | `规划.txt:296` |
| T2-7 | **瓶颈三态诊断 UI**（吞吐受限/供给不足/联系偏低 + 三个数值） | T2-3 | `规划.txt:287-289`、`:520`；冲突 C16 |
| T2-8 | 开局入口改造：仪式材料不依赖 AE2 中期材料 | T2-4 | `规划.txt:204`、`:218`、`:226`；冲突 C5；具体清单见 Q4 |
| T2-9 | `CoreMath` 单元测试（纯函数，零依赖） | T2-3 | 技术债 D13；`规划.txt:293-296` 的可测试化前提 |
| T2-10 | 建立 git 仓库 + 首次提交（含 `.gitignore` 排除 `build/`、`run/`） | 无（**建议最先做**） | 技术债 D14；改造前必须留基线 |
| T2-11 | 等级存档改为 id→level 映射（防坏档） | 无 | `规划.txt:386`；冲突 C9 |

### 阶段 3（框架化）— 不得在阶段2 验收前开始铺内容

| 编号 | 任务 | 依赖 | 验收依据 |
| --- | --- | --- | --- |
| T3-1 | 数据驱动内容层（datapack JSON + codec + content registry） | T2-* | `规划.txt:404-405`、`:369`；冲突 C8 |
| T3-2 | **封闭效果词汇枚举**（五类）+ 集中效果求值器 | T3-1 | `规划.txt:359-371`；冲突 C20 |
| T3-3 | 升级节点数据模型：id / 层级 / 效果引用 / 前置门禁 / 成本 / 文本 | T3-2 | `规划.txt:667-683`、`:346`；冲突 C4/C10 |
| T3-4 | 三分支结构（吞吐 / 联系 / 便利）落地；`output` 分支并入或删除 | T3-3 | `规划.txt:569`、`:582`；冲突 C4 |
| T3-5 | 加载期校验（未知材料 / 未知效果 / 前置循环 / 缺失文本）+ 可定位错误 | T3-1 | `规划.txt:377-379` |
| T3-6 | 存档迁移与安全降级（未知/被移除内容） | T3-3 | `规划.txt:385-387` |
| T3-7 | 10 个配置域全部可外部修改（删掉预设域） | T3-1 | `规划.txt:339-353`、`:439` |
| T3-8 | 功能开关 + 兜底路径（关 FE / 模块 / 仪式 / 基岩后主流程完整） | T3-1 | `规划.txt:370`、`:406` |
| T3-9 | 物质分层计价框架（层级 + 效率，不改吞吐上限） | T3-1 | `规划.txt:611-615`；冲突 C14 |
| T3-10 | 单版默认配置（可玩、不毁包） | T3-7 | `规划.txt:440-444`；**不提供预设** |
| **门禁** | 框架验收通过 → **冻结框架** | T3-1~10 | `规划.txt:418` |

### 阶段 4（垂直切片）

| 编号 | 任务 | 依赖 | 验收依据 |
| --- | --- | --- | --- |
| T4-1 | 时代Ⅰ完整 + 一次进入时代Ⅱ的演化演出 | T1-5、T3-* | `规划.txt:469` |
| T4-2 | 真实 AE 网络抽取升级（真实扣除，非模拟） | T3-* | `规划.txt:470`、`:524` |
| T4-3 | 完整 UI 布局（按 1.x 信息层级：输出大数字第一眼） | T2-7 | `规划.txt:490-498`；冲突 C17 |
| T4-4 | 四类反馈触发器（微反馈节流 / 里程碑 / 升级抽取演出 / 演化形态） | T4-3 | `规划.txt:504-511`；冲突 C18 |
| T4-5 | 原理文本上屏（每节点每级一句） | T3-3 | `规划.txt:621`；冲突 C19 |
| T4-6 | 美术规格书（情绪关键词 / 形态语言 / 色彩方向，**不产资产**） | 无 | `规划.txt:480-486` |
| T4-7 | 30 秒 GIF / 演示存档 | T4-1~5 | `规划.txt:519` |
| **门禁** | 切片通过 → **冻结美术 / UX 规格** | T4-* | `规划.txt:532` |

### 阶段 5（内容量产）— 先机制骨架，再数值填充，最后便利优化

| 编号 | 任务 | 依赖 | 验收依据 |
| --- | --- | --- | --- |
| T5-1 | 机制骨架节点（每时代每分支至少一个规则质变） | T3-3 | `规划.txt:679-683` |
| T5-2 | 数值填充节点（连接机制节点） | T5-1 | `规划.txt:675` |
| T5-3 | 便利优化节点（供给源 / 范围 / 过滤 / 自动抽取） | T5-2 | `规划.txt:582` |
| T5-4 | 三时代完整规则与门禁 | T1-5 | `规划.txt:601-607` |
| T5-5 | 模块目录（少种类、槽位化、改变"怎么吃/怎么供/怎么长"） | T3-3 | `规划.txt:592-595`；冲突 C13 |
| T5-6 | 白洞形态逻辑与演出占位 | T5-4 | `规划.txt:605` |
| T5-7 | 叙事文本量产（节点一句 + 时代一段，全走配置层） | T5-1 | `规划.txt:621-623` |
| T5-8 | FE 兼容插件**实装**（换出口语义、可开关） | T3-8 | `规划.txt:218`、`:575`；冲突 C7 |
| T5-9 | 物质层级默认清单（作者可整体替换） | T3-9 | `规划.txt:611-613` |
| T5-10 | 内容校验 + 全时代长跑试玩 | T5-1~9 | `规划.txt:630-637` |

### 阶段 6 / 6.5 / 7 / 8

| 编号 | 任务 | 依赖 | 验收依据 |
| --- | --- | --- | --- |
| T6-1 | 作者指南 8 章 | T3-* | `规划.txt:726-733` |
| T6-2 | 配置域参考 + 示例改法 | T3-7 | `规划.txt:746` |
| T6-3 | 排错手册（常见校验错误与定位） | T3-5 | `规划.txt:745` |
| T6-4 | 兼容矩阵与迁移政策 | T3-6 | `规划.txt:719`、`:747` |
| T6.5-1 | 最终贴图/材质（核心、结构方块、模块、物品、UI 底纹） | T4-6 | `规划.txt:793` |
| T6.5-2 | 三时代方块形态（单方块 / 结构 / 白洞） | T5-4 | `规划.txt:794` |
| T6.5-3 | 最终 UI 皮肤（**层级不变**） | T4-3 | `规划.txt:795` |
| T6.5-4 | 最终特效 + 音效（可静音、强度可调） | T4-4 | `规划.txt:796-797`、`:799` |
| T6.5-5 | 文案定稿（无占位字符串） | T5-7 | `规划.txt:798`、`:826` |
| T6.5-6 | 资产覆盖规格（资源包 / 主题色可替换） | T6.5-1 | `规划.txt:800`、`:810` |
| T6.5-7 | 性能记录（低端预设可玩，无 tick 尖峰） | T6.5-4 | `规划.txt:824` |
| T7-1 | 完整测试矩阵（安装/存档/升级/多人/可选依赖/配置重置/性能/崩溃恢复） | 全部 | `规划.txt:106` |
| T7-2 | 发布材料（README / 许可证 / 更新日志 / Issue 模板） | T6-1~4 | `规划.txt:107` |
| T8-1 | 维护文档（分支策略 / 版本命名 / 贡献指南 / 已知问题 / 未来方向） | T7-* | `规划.txt:120` |

## 3.3 任务依赖关系图

```
                          ┌──────────────────────────────────────────┐
                          │  T0-1 宪章复核                           │
                          │  T0-2 P0/P1/P2 冻结（v1.1）              │
                          │  T0-3 命名裁决 + 查重                    │
                          └───────────────┬──────────────────────────┘
                                          │
             ┌────────────────────────────┼────────────────────────────┐
             ▼                            ▼                            ▼
   ┌──────────────────┐        ┌────────────────────┐      ┌────────────────────┐
   │ T2-10 git 基线   │        │ 阶段1 骨架文档      │      │ Q1–Q8 产品裁决      │
   │ （建议立即做）   │        │ T1-1 循环图         │      │ （阻塞 T2-4/T2-8/   │
   └────────┬─────────┘        │ T1-2 三层节点       │      │  T5-5/T5-8 的最终态）│
            │                  │ T1-3 供需曲线       │      └─────────┬──────────┘
            │                  │ T1-4 需求锚点       │                │
            │                  │ T1-5 三时代         │                │
            │                  │ T1-6 物质分层       │                │
            │                  └─────────┬───────────┘                │
            │                            │                            │
            ▼                            ▼                            │
   ┌────────────────────────────────────────────────────────────┐     │
   │ 阶段2 最小可玩原型（当前真正位置）                          │     │
   │  T2-1 供给源抽象 + 核心主动取  ──┐                          │     │
   │  T2-2 删除超额输入收益通道    ──┤                          │     │
   │  T2-3 输出公式重写            ──┴─→ T2-9 CoreMath 单测     │     │
   │  T2-4 AE 依赖降级 optional  ──────→ T2-8 开局入口改造 ◄────┼─────┘
   │  T2-5 供给耗尽平滑下降                                       │
   │  T2-6 三种供给一致性                                         │
   │  T2-7 瓶颈三态诊断 UI                                        │
   │  T2-11 等级存档改 id 映射                                     │
   └───────────────────────────┬────────────────────────────────┘
                               │ 阶段2 验收通过（灌不爆/三供给一致/三配置成立）
                               ▼
   ┌────────────────────────────────────────────────────────────┐
   │ 阶段3 框架化（门禁：冻结框架，未过不得铺内容）              │
   │  T3-1 数据驱动层 → T3-2 效果词汇 → T3-3 节点模型            │
   │      → T3-4 三分支 → T3-5 加载期校验 → T3-6 存档迁移         │
   │  T3-7 十个配置域（无预设） → T3-8 功能开关兜底                │
   │  T3-9 分层计价框架 → T3-10 单版默认配置                       │
   └───────────────────────────┬────────────────────────────────┘
                               │ ★ 框架冻结
                               ▼
   ┌────────────────────────────────────────────────────────────┐
   │ 阶段4 垂直切片 → 门禁：冻结美术/UX 规格                      │
   │  T4-1 时代Ⅰ+Ⅱ演化 → T4-2 真实 AE 抽取 → T4-3 UI 重排         │
   │  T4-4 四类反馈 → T4-5 原理文本 → T4-6 美术规格 → T4-7 GIF     │
   └───────────────────────────┬────────────────────────────────┘
                               ▼
   ┌────────────────────────────────────────────────────────────┐
   │ 阶段5 内容量产（先机制 → 再数值 → 再便利）                   │
   │  T5-1 机制骨架 → T5-2 数值 → T5-3 便利                       │
   │  T5-4 三时代 → T5-5 模块 → T5-6 白洞 → T5-7 叙事             │
   │  T5-8 FE 实装 → T5-9 分层清单 → T5-10 全内容验收             │
   └───────────────────────────┬────────────────────────────────┘
                               ▼
   阶段6 整合包适配（T6-1~4）→ 阶段6.5 表现力总装（T6.5-1~7）
                               → 阶段7 发布候选（T7-1~2）→ 阶段8 开源维护（T8-1）
```

**关键路径（最短到可用）**：
`T2-10（git 基线）` → `T1-1/T1-3（循环图 + 供需曲线）` → `T2-1/T2-2/T2-3（吞吐驱动三项）` → `T2-9（单测）` → `T2-7（诊断 UI）` → `T2-4/T2-8（无 AE 可运行 + 开局入口）` → 阶段2 验收。

**并行机会**：
- `T2-10`（git）与 `T2-11`（存档改造）与其余任务无依赖，可最先做。
- `T2-4`（AE 降级）与 `T2-1/2/3`（公式改造）可并行，但两者都触及 `PowerCoreBlockEntity`，**建议串行以避免冲突**。
- 产品裁决 Q1–Q8 与阶段1 文档工作可并行，但会阻塞 T2-4 最终形态与 T5-5/T5-8。

## 3.4 本阶段禁止项（M1.5 约束复述）

M1.5 是**文档阶段**，不是开发阶段。以下禁令对本次任务与后续接手者都有效：

| # | 禁止 | 依据 |
| --- | --- | --- |
| F1 | **不得修改 `src/` 下任何文件**（Java、资源 JSON、lang） | 本次任务约束 1 |
| F2 | **不得修改 `build.gradle` / `gradle.properties` / `settings.gradle` / wrapper** | 本次任务约束 1 |
| F3 | **不得修改 `docs/archive/PLAN.md`**（降级为历史参考，不删除、不改写） | 本次任务约束 5 |
| F4 | **不得擅自决定未确认的产品问题**（开局材料清单、FE 换算比、供给缓存容量、mod_id 是否改、时代三段的数值区间…）→ 全部进第四部分 | 本次任务约束 3 |
| F5 | **不得添加未经批准的新功能**（如自动投料 UI、手册系统、额外插件、跨模组联动） | 本次任务约束 4 |
| F6 | **不得改变 `规划.txt` 已写明的设计**（吞吐驱动、三分支、三层节点、三时代、10 个配置域、无预设） | 本次任务约束 4 |
| F7 | **不得在本阶段新增任何效果种类**（框架未冻结） | `规划.txt:368`、`:653` |
| F8 | **不得重新引入曲线预设 / 一键切换** | `规划.txt:439`、`:473`、`:574`、`:714`、`:796` |
| F9 | **不得在框架未冻结时铺内容**（不加节点、不加模块、不加时代内容） | `规划.txt:131`（硬规则 2）、`:418` |
| F10 | **不得在核心循环未验收时做美术资产**（美术规格可以写） | `规划.txt:127-128`（硬规则 1）、`:245` |

> 本阶段唯一合法的产出类型：**文档**（`docs/plan/CONFLICTS.md`、`docs/plan/PLAN_V2.md`）+ 产品裁决答复。

---

# 第四部分 · 未决问题（需产品负责人拍板）

> 以下问题 `规划.txt` **没有规定**，或规定了原则但没给具体值。本文档**不替产品做决定**。
> 「建议倾向」只表示技术/设计上的可行性排序，不是决定。

| 编号 | 问题 | 可选项 | 影响 | 建议倾向 |
| --- | --- | --- | --- | --- |
| **Q1** | 项目 `mod_id` 与包名是否随名称改为「AE虚空科技 / AE2 Void Tech」？ | A) 只改显示名（`mod_name`/`displayName`/lang），`mod_id` 保持 `voidcore`、包保持 `dev.voidcore`<br>B) 显示名 + `mod_id` + 包名全部改（如 `aevoidtech` / `dev.aevoidtech`）<br>C) 全部保持 `voidcore` / `Void Core` | B 最彻底但成本最高：改 `@Mod`、toml、全部 `ResourceLocation` 命名空间、`assets/`+`data/` 目录、全部 lang key 前缀、3 配方、2 loot_table、2 tag、README、脚本。**发布后不可改** | **待定**。技术上 A 成本最低且满足 `规划.txt:167`「命名即承诺」的对外表达；B 需在首次发布前一次性完成。**这是不可逆决策，必须产品拍板** |
| **Q2** | ✅ **已裁决（2026-11-27）**：无 ME 网络时，核心**可独立工作，输出到其他储能的地方**（FE 电池等 `IEnergyStorage` 方块） | 原选项 A 内部缓冲 / B FE 出口 / C 新增储能方块 | **裁决 = B 方向**（输出到其他储能）。待确认子问题 AD-2b：主动推送到相邻 FE 方块，还是暴露 capability 等抽取 | **已定** |
| **Q3** | `规划.txt:235/:225` 的「低 / 中 / 高三种配置」指什么？ | A) 玩家用升级/模块自由组成的三种配置（同一核心，不同进度）<br>B) 整合包作者预设的三档（**但预设已被 `规划.txt:439` 取消**）<br>C) 三个时代的对应配置（Ⅰ/Ⅱ/Ⅲ） | 决定阶段2 验收如何执行；B 与第四章 R1 冲突，基本可排除 | **待定**（A 与 C 可以同时成立：三种进度配置 ≈ 三个时代的配置。倾向 A+C 合并解释） |
| **Q4** | 开局入口的具体材料清单（不依赖 AE2 中期材料，但 `规划.txt` 未给清单） | A) 保留三层压缩仪式，只换材料（铁/铜/燧石/黑曜石/红石类）<br>B) 仪式保留，但改为「任意 6 种不同物品」<br>C) 另开一条开局入口（如工作台配方），仪式留给后期 | 决定 `规划.txt:204`/`:218`/`:226` 能否成立；决定 `GenesisHandler` 是否重写 | **待定**（A 改动最小、保留仪式手感；B 最开放但削弱仪式感） |
| **Q5** | 供给缓存容量与吞吐上限的关系 | A) 缓存 = 吞吐上限 × 固定秒数（如 5 秒）<br>B) 缓存 = 吞吐上限 × 可升级倍数（作为「便利」分支内容）<br>C) 完全无缓存（每 tick 现取，最严格） | 决定 C3 的整改方式与「灌不爆」的数学边界；B 会给便利分支一个明确内容位 | **待定**（B 最能同时满足 `规划.txt:268` 与「便利分支有事可做」） |
| **Q6** | 物质分层计价：分几层？层与效率如何映射？ | A) 3 层（普通/进阶/稀有），效率 ×1 / ×2 / ×4<br>B) 5 层<br>C) 层数由作者在数据文件里自行定义，框架不预设数量 | 决定 `规划.txt:244`/`:611` 的框架形状；A/B 给默认清单，C 最开放但需要作者自己填 | **待定**（C 作为框架能力 + A 作为默认清单，可并存） |
| **Q7** | FE 换算比（AE → FE） | A) 2 FE/AE（AE2 能量接受器惯例，`docs/archive/PLAN.md` 默认值）<br>B) 1 FE/AE<br>C) 由配置决定，默认取 A | 决定 `规划.txt:218`「替代其他发电」在数值上是否成立 | **待定**（倾向 C，默认 A；`docs/archive/PLAN.md:1043` 已标为「仅默认值」） |
| **Q8** | 「便利」分支与「模块」的分工边界 | A) 便利分支 = 供给源/范围/过滤/自动抽取的**系统解锁**；模块 = 具体供给源/过滤器的**实例**<br>B) 便利分支只做自动抽取，其余归模块<br>C) 两者合并（只有模块，没有便利分支） | 决定 T3-4 / T5-5 的内容划分；C 与 `规划.txt:582`（三分支）冲突，可排除 | **待定**（A 与 `规划.txt:364` 的「解锁类：供给源/时代/形态/模块槽」最贴合） |
| **Q9** | 破坏基岩在 1.0 是否只做门禁预留、完全不实现功能？ | A) 只留门禁与配置开关，无破坏行为<br>B) 1.0 就实装 | `规划.txt:178` 把破坏基岩放在 P2/1.x；`规划.txt:605` 要求时代Ⅲ「终极门禁预留」 | **待定**（倾向 A，与 `规划.txt:178`+`:572` 一致） |
| **Q10** | 原理文本的呈现位置 | A) GUI 升级行下方截断 1–2 行<br>B) 节点按钮 tooltip<br>C) 两者都有 | 决定 T4-5 的实现位置与 UI 空间（`docs/archive/PLAN.md:861` 定的 176×166 窗口已经很挤） | **待定**（倾向 C，但需阶段4 UI 规格确认） |
| **Q11** | 首个核心的获取是否允许创造模式/指令跳过 | A) 仅生存路径，创造可用但不算验收<br>B) 完全不限制 | 不影响产品设计，但影响 D 环验收方式（当前 `docs/archive/PLAN.md` 允许创造取得） | **待定**（倾向 A，验收必须走生存路径） |
| **Q12** | 是否需要给 `void-core` 建 git 仓库并纳入本次范围 | A) 立即建（含首次提交与 `.gitignore`）<br>B) 暂不建 | 现状：不是 git 仓库，任何改造不可回滚（技术债 D14） | **待定**（强倾向 A，且建议在任何代码改造前完成） |

**未决问题数量：12 条（Q1–Q12）。**

> 其中 **Q1 / Q2 / Q3 / Q4** 会阻塞阶段2 的最终形态（T2-4、T2-8 及阶段1 文档）；其余可在对应阶段开始前答复。
> 在这些问题有答案前，**不建议进行任何代码改造**（尤其 T2-1/T2-3：改错了要重写两遍公式）。

---

# 第五部分 · 冲突处置汇总（引用 docs/plan/CONFLICTS.md）

完整逐条分析见 **`docs/plan/CONFLICTS.md`**（22 条，含行号原文与影响面）。此处只列结论口径。

## 5.1 处置总则

| 原则 | 内容 |
| --- | --- |
| P1 | 产品规则一律以 `规划.txt` 为准。`docs/archive/PLAN.md` 的产品章节（§1 定位/闭环、§3 里程碑、§5.5 节点表、§10.4 未决项）**作废** |
| P2 | `docs/archive/PLAN.md` 的技术章节（§2 版本矩阵、§4 注册清单、§5.1 仪式实现、§5.6/5.7 输出与 FE、§6 AE2 集成、§7 线程/存档/同步、§8 文件树、§10.1/10.3 风险）**保留**，作为第二部分来源 |
| P3 | 代码与 `规划.txt` 冲突处，代码是**待改造方**，不得以「已经这样实现了」为由修改产品规则 |
| P4 | `规划.txt` 未规定的点 → 第四部分未决问题，不在代码或文档里默认决定 |

## 5.2 22 条冲突的处置结论（摘要）

| 编号 | 主题 | 结论 | 落地任务 |
| --- | --- | --- | --- |
| C1 | AE2 硬依赖 vs AE 是增强 | ✅ **已裁决（2026-11-27）**：AE2 **必须安装**，`type="required"` 保持不变。「AE 是增强」指核心可主动从 ME 抽取 + 无 ME 网格时可独立工作，**不**指可不装 AE2 | 无需改动；仅建议加 `ordering="AFTER"` |
| C2 | 输入驱动 vs 吞吐驱动 | 公式与成长driver 全部重写为吞吐驱动 | T2-1、T2-3 |
| C3 | `pendingUnits` 击穿「灌不爆」 | 供给缓存由吞吐上限派生，不得成为收益通道 | T2-2（依赖 Q5） |
| C4 | 三分支 vs bandwidth/contact/output | 改吞吐/联系/便利三支，`output` 并入或删除 | T3-4 |
| C5 | 开局可获取 vs 中期仪式材料 | 仪式材料改开局可得，AE2 材料后置 | T2-8（依赖 Q4） |
| C6 | 命名 AE虚空科技 vs voidcore | 显示名必改；`mod_id` 待裁决 | T0-3（依赖 Q1） |
| C7 | FE 必带 vs 空壳断电 | FE 实装 + 开关语义为「换出口」 | T5-8、T3-8 |
| C8 | 配置面 vs 全硬编码 | 建数据驱动层 + 10 配置域 | T3-1、T3-7 |
| C9 | 存档不得坏档 vs 等级清零 | 等级改 id→level 映射 | T2-11、T3-6 |
| C10 | 三层节点 + 机制优先 vs 纯数值节点 | 节点模型加层级与效果引用 | T3-3、T5-1~3 |
| C11 | 三时代与三段曲线缺失 / 里程碑体系不一致 | 采用阶段0–8 体系 + 引入时代与需求锚点 | T0-1、T1-3、T1-5（依赖 Q3） |
| C12 | P1 必达 vs 多方块/白洞远期 | 列入 1.0 必达清单 | T5-4、T5-5、T5-6 |
| C13 | 模块 vs 多方块混淆 | 模块 = 槽位插件；多方块 = 形态 | T5-5（依赖 Q8） |
| C14 | 分层计价 vs 二元 ×5 | 建层级 + 效率（不改吞吐上限） | T3-9、T5-9（依赖 Q6） |
| C15 | 三供给一致 vs 手动唯一 | 建供给源抽象，核心主动取 | T2-1、T2-6 |
| C16 | 瓶颈三态诊断 vs 只有两组数 | GUI 加瓶颈枚举 + 三个数值 | T2-7 |
| C17 | 输出大数字第一眼 vs 竖条占主位 | 信息层级重排 | T4-3 |
| C18 | 四类反馈 vs 只有仪式有反馈 | 四类全部落地，微反馈节流 | T4-4、T6.5-4 |
| C19 | 原理文本 vs 零调用 | 文本上屏（位置待 Q10） | T4-5 |
| C20 | 封闭词汇 vs 效果散落代码 | 效果枚举 + 集中求值器 | T3-2 |
| C21 | 不写死材料数值 vs Java 常量 | 全部移出 Java（占位态是已批准临时态） | T3-1、T3-3 |
| C22 | 破坏基岩 P2 vs M4 主线 | 留 P2，1.0 只做门禁预留 | T5-6（依赖 Q9） |

## 5.3 已对齐项（无需处置）

| 项 | 结论 |
| --- | --- |
| 取消曲线预设 / 一键切换 | 已一致（`规划.txt:439`；代码与 `docs/archive/PLAN.md` 均无预设实现）→ 后续不得重新引入 |
| 升级不可退款 / 不可降级 | 已一致（`规划.txt:586`；`docs/archive/PLAN.md:1042` A6；`tryUpgrade` 只增） |
| 美术不得阻塞玩法验收 | 已一致（`规划.txt:245`；零 PNG 策略符合「资产可替换」） |
| 开源 / 无闭源组件 | 基本一致（`规划.txt:185`；MIT）；许可证 MIT vs LGPL 二选一尚待最终确认（不阻塞） |
| 不引入 GUI 库 / 无自定义网络包 | 已一致（`docs/archive/PLAN.md:1045` A9；代码只用 `GuiGraphics` + vanilla `clickMenuButton`） |
| 阶段2 禁止项（不做美术/多方块/破基岩/完整叙事） | 已一致（`规划.txt:44`；`docs/archive/PLAN.md:234` M1 不要求） |

## 5.4 给产品负责人的一句话结论

**当前代码是一份技术合格、产品方向错误的骨架**：它把 `规划.txt:250` 明确否定的「输入驱动」实现成了九步公式，把「AE 是增强」实现成了硬依赖，把「三分支 + 三层节点 + 三时代」实现成了 3 个倍率节点。这不是打磨问题，`CoreMath` / `feed()` / `UpgradeTree` / `neoforge.mods.toml` 四处都要改。**建议在任何代码改动前先答复 Q1–Q4**，并把 `git` 基线建好（技术债 D14）。

---

## 附录 A · 本文档与旧文档的关系

| 文档 | 状态 | 说明 |
| --- | --- | --- |
| `规划.txt` | **产品唯一权威** | 850 行，2026-11-27 修订（含宪章 v1.1、第二章 R1、第四章 R1、第六章 R1） |
| `docs/plan/PLAN_V2.md`（本文档） | 产品需求 + 技术实施参考 | 产品部分转述 `规划.txt`；技术部分继承 `docs/archive/PLAN.md` 有效内容并更新为当前代码现状 |
| `docs/archive/PLAN.md` | **降级为历史技术参考** | 1,046 行；产品规则作废，技术章节保留（见 5.1 P2） |
| `docs/plan/CONFLICTS.md` | 冲突裁决记录 | 22 条，逐条给行号原文与影响面 |
| `docs/reports/PROJECT_AUDIT.md` / `docs/plan/RISKS.md` / `docs/plan/STATUS.md` | 现状与风险快照 | 2026-11-27；R1/R2 两项 P0 已由本文档给出处置方向（C12/C6），但**最终仍待产品拍板** |
| `docs/archive/NOTES.md` | 开发笔记 | 技术不变式仍然有效；其「用户口径：M1 内容占位」已获批准，属临时态 |

## 附录 B · 名词对照（避免新旧术语混用）

| 旧术语（`docs/archive/PLAN.md` / 代码） | 新术语（`规划.txt`） | 说明 |
| --- | --- | --- |
| 投料速度 / 输入速度 | **核心吞吐 / 实际吞吐** | `规划.txt:303` 强制替换 |
| 带宽（bandwidth） | **吞吐**（分支名） | 语义从「消化速度上限」改为「核心胃口上限」 |
| `output` 分支（输出倍增） | 并入**吞吐**或**联系**，或由机制节点提供全局倍率 | `规划.txt:258` 的输出不是独立成长轴 |
| 升级节点（扁平 5 个） | **三层结构**（系统级/内容级/规则级）+ **三分支**（吞吐/联系/便利） | `规划.txt:667-683`、`:582` |
| 模块化（module 节点 = 解锁多方块） | **模块**（槽位插件）与**形态**（多方块）分离 | docs/plan/CONFLICTS.md C13 |
| 富矿 ×5 | **物质分层计价**（层级 + 效率） | `规划.txt:244` |
| M1 / M2 / M3 / M4 | **阶段 0–8（含 6.5）** | `规划.txt:7-121` |
| 预设（三档曲线） | **已删除**，只有一版默认配置 | `规划.txt:439` |

---

**文档结束。** 本文件不修改任何业务代码；所有产品规则以 `规划.txt` 为准；所有未确认事项见第四部分。
