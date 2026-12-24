# VoidCore 全项目重构实施路线与责任矩阵

## 首批阶段提交接续（2026-12-21，item123）

G00/G22/G20/G21/G13/G24/G26 七组16路径整批候选已完成生产与普通测试源集强制编译、97项定向回归及 Mekanism 隔离检查，均通过。整批验收及提交树核对的证据见段末报告链接。该整批闭包已形成单一阶段提交 `973965d32d912df062245c2ff879592630a07b36`，推送至 `LittleNBB/refactor-first-batch`。目标 main 的 [Draft PR #2](https://github.com/LittleNBB/ae-voidtech/pull/2) 已创建。权威 `LittleNBB/重构` 工作树及其 dirty 保留，提交与推送沿隔离候选分支完成。

实际提交整树已独立复核通过，与已验候选一致，原编译、97项回归及520类隔离检查证据适用。PR 评审及所有者对 main 合并的明确批准待完成。整批验收覆盖七组累计候选，分组中间树未单独验收。G21 服务端扩展沿 G01/G14 后续闭包推进，真实背包归还与掉落保存、GL 资源与门户切换、创生停止事件、侵蚀时序、注册绑定与模型加载保持 Deferred。G24 原 W2 实现 WorkerID 与独立停写回执缺失的来源限制继续追踪。 [整批验收报告](C:/Users/X3259/.orca/bots/jicheng-yanshou/acceptance/item123-first-batch-20261221/report.md) · [提交树独立复核报告](C:/Users/X3259/.orca/bots/jicheng-yanshou/acceptance/item123-first-batch-20261221/commit-verification.md)

## 晚间调度接续（2026-12-20 23:00 +08:00）

全项目目标为重构旧代码并降低维护开发成本，接续[阶段总交接最新状态](STAGE_HANDOFF_VOIDCORE_2026-12-20.md)。下列既有矩阵保留18:03及更早来源窗口，当前增量如下。

| 既有工作项与域 | 最新事实与责任 | 完成条件与剩余边界 |
| --- | --- | --- |
| item65升级数据发布 | Done e496，错误候选整次拒发，旧snapshot identity/generation保留，Loader解析诊断及候选协调，Holder唯一拥有发布状态 | 已有证据沿item62/65/66登记，首次加载/空集/未知字段OPEN，真实服务器Deferred |
| item105/109、110 | 105/109 Done e953/e955，110 Done e897，64项自动化全过 | 真实GL、事件总线、世界切换Deferred |
| item79、113 | 79 Done e949，迁移文档限定范围PASS，113 Done e934，73+5+5实跑全过 | 组合公式测试侧镜像限制、旧COMMON用户值处置OPEN及运行Deferred保留 |
| item118结构18文件 | ctx_003a3f57f2df因宿主错位stopped，ctx_eb1439dadd34本机SOL high恢复，唯一18代码文件写者 | 等正式停写交付及独立验收，总文档写者送验前停止仓库写入 |
| item118显式级联15文件 | msg_c3faed37be32完整合同已授权，今日不启动 | 明日核对结构独立验收释放后由工程安排，两命令/TEMP init原文见阶段总交接 |
| 总文档、证据与Git | ctx_73006ccab173总文档/共享worker.md，ctx_1145ee4e3595持久证据归档，ctx_7fee7f2781fe Git只读审计 | 候选及审计交付待汇合，按统筹新授权逐切片检查路径/hunk及必要验证 |

Collector180项全过，超限窗口新增4项通过而原135项有2项历史失败，MatterPortGate后续23+135项全过，分别保留原报告。能源两文档23处双边限定复核PASS、字节勘误、缺失worker_done/独立开工副本、TEMP删除矛盾及精确稿重建局限见阶段总交接。全项目重构与世界运行仍待后续证据。旧My Codex/Terra为历史路由，当前模型与服务档位按实际配置核实。Vault模型规范原批次内容保全通过，F1至F5补正ctx_e3a220211095已交付停写，后SHA为5f944b91b718fff758bd37a7c8890d91a008548a75b7b12118a99c69093414ec，同范围独立复核待交。

最新授权允许当前LittleNBB/重构分支分阶段commit、push及指向main的Draft/正式PR，由统筹协调或指定集成人员检查后执行。一个逻辑完整且必要验证充分切片一个commit，选择性stage并保全他人未完成成果，已知完整测试基线失败对照证据。main直接commit、绕过PR的cherry-pick和自动合并均禁止，最终合并须所有者明确批准。Item关联实际Commit，路线图关联Commit/PR，各自维护状态，关项或提交数不能替代全局架构进展。refactor为泛称，实际分支保持LittleNBB/重构。当前处于只读Git审计与计划阶段。

持久证据批次ctx_1145ee4e3595已交付并停写，[说明与批次边界](../../acceptance/69/handoff-2026-12-20/evidence-archive-ctx1145ee4e/README.md)、[集合核验](../../acceptance/69/handoff-2026-12-20/evidence-archive-ctx1145ee4e/completeness.json)记录357文件、5319128字节，源目标SHA/集合检查exit0、缺失与不一致均0，独立归档集合复核限定PASS，原过程完整性INCONCLUSIVE。原TEMP及原证据局限保留，结构当前实施/未来验收和架构私有新候选留后续批次。

统筹统一维护Item及Worktree/提交/PR/路线图。逻辑完整且必要验证通过的切片及时提交并关联Item，方案、Item、Commit、PR创建与PR合并分别维护状态。本路线持续登记目标架构、模块职责、依赖、后续顺序、OPEN/Deferred及实际Commit/PR。阶段PR内容须含关联Item/Commit、模块文件、设计理由、验证、遗留、产品影响及与main实际差异。唯一审计完成后由统筹制定执行分组计划，main已有dirty保全，非核心OPEN按实际依赖处理，独立组可继续推进。以上为所有者长期规则，具体分组与责任人由团队安排。

## 既有路线及七列矩阵的来源窗口

更新日期 2026-12-18。本文将 item32/33 的全域路线、item67 的当前状态报告、item70 的配置静态审计、item68/73 的产品输入、item71/72/74 的架构及实施契约归并为可持续更新的实施台账。工作项状态和源码责任以 Orca item、派工记录与每次 worker 报告为准。

本次跨话题接续入口为 [全项目重构交接](STAGE_HANDOFF_REFACTOR_ITEM69_2026-12-18.md)，首批完整源码与测试证据归档在 item69 的交接附件。

2026-12-20 增补：文末新增“战略—战术七列衔接矩阵”与“当前增量快照（采集时点 2026-12-20T16:45:27+08:00）”。2026-12-18 的现场、批次和交付记录保留为历史快照，不回写。

## 项目现场与完成度

当前权威工作树为 `X:/Projects/orca/void-core/重构`，分支 `LittleNBB/重构`，HEAD `e4e1bf03b95ec309a713f034a8acf1312ff9f0f0`。2026-12-18T17:58:20+08:00 核验的 103 个路径与首批最终验证清单逐项一致。交接现场为 105 项，包括 51 个修改、2 个删除与 52 个未跟踪路径，暂存区为空。新增路径为总交接与产品侧交接，另更新了本台账，源码与构建输入已对照首批清单复核。最终状态及哈希归档于 item69 附件。item67 的 78 项、item72 的 79 项及本台账早先的 83 项均保留为各自时点记录。初始主源码基线为 257 个 Java 文件、35 个包。后续切片按当前现场分配写入权并保护已有成果。

item67 提供全域状态与历史切片清单。本轮新增传送门遍历状态、手杖职责和核心结构 owner 三组整合成果，成本模型、升级树验证与发布、购买用例、能力缓存、创生缓存、NBT、取消和逐玩家广播继续纳入后续域验收。全项目按各完整业务域的职责、调用入口和行为证据持续收口。

首批最终完整标准 test 为 1652 项、31 失败、1 跳过，退出码为 1。最终 XML 与 item42 比较得到 31 个共同失败、当前独有 0 项、异常类型及原始消息差异均为 0 项。基线独有一项旧 PowerCoreLootContractTest 源码形态断言。手杖七类 59 项通过，完整 phase2dTest 为 118 项、0 失败、21 跳过，临时真实 AE2 行为任务为 37 项、0 失败、0 跳过。31 个历史失败继续跟踪。真实服务器及新存档验收为 Deferred，客户端配置与画面验收列入后续清单。

## 目标依赖方向

```mermaid
flowchart TD
    Bootstrap[注册 生命周期 接线] --> Adapter[资源 持久化 AE2 能力适配]
    Bootstrap --> Entry[命令 菜单 网络 事件入口]
    Bootstrap --> Client[客户端表现]
    Entry --> UseCase[服务端用例与应用端口]
    Adapter --> UseCase
    UseCase --> Domain[业务规则 有效数据 权威状态契约]
    Adapter --> Domain
    Client --> View[客户端视图与服务端同步投影]
```

规则与计算表达游戏行为。应用用例组织授权、目标解析、校验、支付、状态写入、补偿和同步触发。资源、持久化、AE2 与平台能力适配负责外部映射。界面、菜单、命令、网络和事件接收平台上下文并委托所属域。状态拆分须一并迁移完整状态转换，明确唯一写入者、线程、持久化和异步回调有效期。仅在现有代码有实际逆向依赖时引入端口。

## 全域责任矩阵

| 领域 | 文件边界和现有成果 | 后续处理目标 | 直接验收入口 |
|---|---|---|---|
| 成长、规则与成本 | `logic/`、`modifier/`、`upgrade/`。复用 CostSpec、Validator 局部校验状态、Snapshot 保真及购买用例 | 清理规则反向依赖平台、网络和 UI 的业务调用，收敛有效节点与等级状态读取，完成未决数据契约 | CostSpec 与规则测试、树验证和购买测试、生产 menu/network 入口 |
| recipes、tags、资源与树发布 | `upgrade/UpgradeNodeCodec.java`、`UpgradeNodeLoader.java`、`UpgradeTreeHolder.java` 与资源管线。复用整次拒发和诊断传播 | 分清资源读取、解析、语义校验、候选构建和原子发布。按产品裁决处理首次加载、空集、清空、未知字段和 override | loader reload 回归、真实多包资源读取自动化、发布广播测试。服务器验收仍 Deferred |
| PowerCore 权威状态与生命周期 | `blockentity/PowerCoreBlockEntity.java`、相应状态域组件、`blockentity/` 和行为测试。复用能力槽、购买用例、读档和取消测试 | 依完整状态域迁移字段和行为，明确结构、成长、队列、FE、化学能力与持久化的 owner、线程、缓存失效及卸载恢复 | BE 与真实平台入口定向测试，load/save/remove/unload、能力门禁和取消恢复契约 |
| queue、craft 与 AE2 | `upgrade/queue/`、`upgrade/queue/craft/`、`compat/ae2/` 及有限网络入口 | 按现有可达行为收敛授权、目标核心、token/link/ticket、槽位、缓冲、取消、重试和卸载顺序。迟到包和违约回调假设只在相应风险经复现后修改 | AE2 与 queue/craft 行为测试、菜单与网络正常入口。保留已确认的 QueueOps 缺失目标同步行为 |
| 服务端用例和交互传输 | `upgrade/server/`、`upgrade/net/`、`menu/`、`command/`。复用 `UpgradePurchaseUseCase` 与逐玩家发布广播 | 入口只负责上下文、解析和映射，规则与事务进入用例。同步接收覆盖断开、切换与有效同 generation 更新 | purchase/use case、menu、command、network 契约和生产入口 |
| 客户端界面与展示 | `client/`、`upgrade/client/` 及对应 payload/view | 客户端只显示当前权威服务器状态投影；本地 CLIENT 设置仅控制列明表现，不写世界状态 | 界面绑定和生命周期自动化，游戏内设置保存与重开由客户端验收 |
| 世界机制和结构 | `world/`、`structure/`、`phase/`、`portal/`、`erosion/`、`resonance/`、`traits/`、`event/` | 按世界或实体范围确定状态 owner，分离规则计算、世界修改和呈现副作用 | 各域正常游戏入口的生命周期、跨维度、加载卸载、停止和结构形成/失效测试 |
| 内容、装备和工作台 | `item/`、`armor/`、`wand/`、`workbench/`、`parts/` 与资源定义 | 保留单一职责注册和声明。内容调用所属规则或用例，收敛重复业务与跨内容静态服务访问 | 使用、交互、tick、卸载和销毁入口以及已确认玩法回归 |
| 配置规格、权限和生效 | `VoidCoreConfig.java`、`VoidCore.java` 注册、`client/ClientSetup.java`、`Params` 读者、配置语言和审计文档 | 按 item78/79 记录的采用方案实施 CLIENT/SERVER、23 旧键去向、TOML、设置页及读取生命周期，玩法与资源处置的 OPEN 各自承接 | 配置 spec 测试、生产读者测试、实际客户端设置保存/重开和授权范围内的联机验证 |
| Bootstrap、注册、事件与集成 | `VoidCore.java`、`registry/`、`event/`、`mixin/`、`compat/` 与 `build.gradle` | 启动负责接线，事件委托给状态 owner。按使用处验证可选依赖、客户端类加载、重复注册和监听生命周期 | 启动、注册和事件自动化。共享构建文件只设一名责任人与整合者 |

上述路径是领域边界，不代表所有同名文件都需修改。每个具体切片在开始前建立文件白名单、调用入口、所需协作契约和测试清单。改动归入保留、迁移、删除或待完成，并提供对应理由与证据。

## 分批次依赖顺序

| 批次 | 输入与完成条件 | 执行范围和调度方式 |
|---|---|---|
| A 现状归并与交付接管 | item32/33/67/70/71。确认当前快照，逐路径纳入领域矩阵，既有切片保留其测试和失败基线 | 统筹更新本台账和 item69，独立领域核对可并行，已有共享变更先指定整合责任 |
| B 跨层契约与首批迁移 | item72 的三组首批切片已整合，并在同一源码快照完成编译、相关定向及完整测试 | item75–77 收口，证据见交接附件。后续状态域迁移继续按 owner、生产调用和生命周期安排，具体玩法 OPEN 挂到对应任务 |
| C 规则和资源数据管线 | 有效节点、成本、loader、codec、recipe/tag/content 来源和发布契约逐项确定 | 以领域及文件集并行迁移。首次失败、空有效集、主动清空、未知字段和 override 等仍按所有者决定实施 |
| D 核心状态及集成 | 核心完整状态域契约、AE2/能力/队列/持久化相互依赖就绪 | 分域实施后统一整合共享 BE 与发布入口。经复现的风险修复可以纳入相应队列切片 |
| E 服务端用例、菜单、网络和客户端 | 应用用例及同步投影稳定，入口和读写权限清单完成 | 独立 menu、command、client 适配按文件边界并行。客户端和服务端联调证据按已授权范围记录 |
| F 世界玩法和内容迁移 | 对应 owner、生命周期和确认玩法边界明确 | 世界机制、装备与内容职责组可并行，跨领域注册和 bootstrap 交由唯一整合者 |
| G 配置完整闭环 | item73 已补齐 23 键及 13 项验收条件，允许统筹在既有授权内采用常规方案。item74 提供 Spec、Params 与读者边界 | 已在 item78/79 记录采用默认启用、静态孔径、14 项 SERVER、9 项退役说明、新文件生成与旧文件核对方案，任务为 Planned。共享启动、语言、BE 和菜单文件在派工前指定唯一写入者 |
| H 全域整合与模块评估 | 各领域变更整合至同一源码快照，路径和差异归属完整 | 逐域复核依赖与行为。沿用单 Gradle 工程，按成熟候选子图的实际隔离、复用与测试收益评估多模块化 |
| I 最终验收 | 依赖图、状态 owner、配置路径和文档与最终代码一致 | 串行运行编译和相关定向、完整标准测试，与 item42/66 基线逐签名比较。提交报告列明完整和未完成范围 |

模块迁移可在各自契约稳定、文件互斥时并行。Gradle 构建、测试、构建脚本修改与共享文件整合由统筹串行排期。每次验证结果注明分支、HEAD、测试命令、完整输出位置与新旧失败归因。

## 产品决策与实施条件

- 升级数据管线需分别记录首次无有效快照时的失败行为、空有效集和主动清空的区别、未知 JSON 字段严重度、自有节点与 builtin override/patch 的边界，以及是否需要第三方效果扩展契约。现有旧方法可按开发期需要重设计，不为虚构的 addon 兼容范围新增稳定 API。
- 队列的跨核心迟到包尚未复现。`successful && link == null` 的制造提交窗口在当前核验路径不可达。两项只影响各自可达风险，不是状态 owner 或其他模块迁移的共同前置条件。
- item73 的矩阵覆盖 23 个现有配置键。统筹已依据其授权在 item78/79 记录常规方案采用，来源状态为 PROPOSED。方案包括默认 true 的 CLIENT 孔径动画、关闭后静态反馈、14 项 SERVER、9 项退役说明，以及新文件生成和旧 COMMON 人工核对路径。服务端在目标线程发布完整 Params，weaving 预览采用服务端同步值。
- 多方块动画开关为 CONFIRMED 功能要求。当前数值与公式按既有实现继续。历史数值重新接线、跨维度门禁及编织或 FE 既有投入的处置变化分别交产品分析和所有者裁决。设置页/TOML 保存、客户端重开和联机行为按 A1–A5/S1–S8 验收。
- 真实服务器和新存档运行验收保持 Deferred。未执行的客户端与联机验收不能从静态配置审计或自动化推断为完成。

## 实施交付记录

下表保留 2026-12-18 台账原记录；2026-12-20 的切片与验收变化见文末“当前增量快照”与“战略—战术七列衔接矩阵”。

| 跟踪对象 | 责任人 | 允许文件 | 前置与验收 | 状态 |
|---|---|---|---|---|
| item67 进度和文件归属 | 技术统筹及报告 worker | `docs/plan/REFACTOR_PROGRESS_REPORT_2026-12-18.md` | 现场与逐域状态可复核 | 已完成，基于报告记录 |
| item70 配置端到端静态审计 | 配置审计 worker | `docs/research/CONFIGURATION_EXISTING_SOURCE_AUDIT_2026-12-18.md` | Spec 到读者、UI、TOML 和权限边界有静态证据 | 已完成，未运行时验收 |
| item71 目标架构与并行迁移复核 | 代码架构 | item71 附件及方案记录 | 分层、十域责任、依赖边界、验收门槛 | 已完成，需按当前文件矩阵校准 |
| item72 首批边界方案 | 代码架构 | item72 附件 | 核心结构状态、传送门、手杖和世界内容域边界、调用入口及验收契约 | 已完成，静态证据；实施由 item69 调度 |
| item73 配置产品矩阵 | 产品设计 | `docs/design/CONFIGURATION_PRODUCT_REQUIREMENTS_2026-12-18.md` | 23 个现有键、动画范围建议及 A1–A5/S1–S8 验收条件 | 已完成；PROPOSED 与 OPEN 保持原状态 |
| item74 配置及资源 Codec 契约 | 二创架构设计 | item74 附件 | CLIENT/SERVER Spec、Params 快照、配置读者、旧 COMMON 迁移和生效时点边界 | 方案已完成，常规方案采用见 item78/79 及本次交接 |
| item75 传送门遍历状态迁移 | Claude / DeepSeek Flash Max | `VoidArmorRuntime.java`、`VoidPortalService.java`、`VoidArmorCleanup.java`、`VoidPortalTraversalState.java`、`VoidPortalServiceLifecycleTest.java` | 状态 owner、采样/冷却、跨 UUID 和死亡/离线/Clone/换维度/重载清理回归 | Done，相关定向回归随完整 phase2dTest 通过 |
| item76 手杖交互与斩击职责迁移 | Claude / DeepSeek Flash Max | item72 第四节的专属文件组及手杖定向测试 | 生产入口委托、会话隔离、短按/长按语义、客户端波形和共享效果回归 | Done，生产编译通过，七类测试最终 59 项、0 失败 |
| item77 核心结构状态 owner 迁移 | My Codex GPT-6.1 Terra | `PowerCoreBlockEntity.java`、`StructureConstruction.java`、`CoreStructureState.java` 及指定 phase2dTest 回归 | 八项状态与时序转换归属、窄 Host 接线、item72 生产入口契约 | Done，标准隔离及临时真实 AE2 行为回归通过 |
| item78 CLIENT 孔径动画 | 技术统筹待派工 | CLIENT Spec、孔径 Renderer/Geometry、注册、双语说明和定向测试 | 默认启用、静态模式及形成时间恢复，A1–A5 | Planned |
| item79 SERVER 权威配置 | 技术统筹待派工 | SERVER Spec、Params、14 项读者、CoreStatus 同步及定向测试 | 完整快照、线程、生效、旧键说明，S1–S8 | Planned |
| item80 世界机制与内容域 | 技术统筹待派工 | 单一审查报告，源码只读 | 逐路径保留、迁移或待完成结论及下一连贯文件组 | Planned |
| 全域整合与验收 | 技术统筹 | `docs/plan/REFACTOR_ROADMAP_EXECUTION_2026-12-18.md` 与最终验收报告 | 同一快照、差异归属、编译测试与失败签名对照 | 未完成 |

## 战略—战术七列衔接矩阵

本矩阵按 item69 e899 的七列口径整理，架构边界沿用 [代码架构交接](CODE_ARCHITECTURE_HANDOFF_2026-12-20.md) 与既有来源，不替代原工作项状态。产品状态、源码事实、实施进度与验收结论分列记录；item113 当前自动化验收结论引用 [修订合同串行复验报告](../../acceptance/item113-reacceptance-2026-12-20/report.md)，旧初验报告保留为历史窗口。

| 战略目标与产品系统 | 产品状态与来源（CONFIRMED/PROPOSED/OPEN） | 架构目标（状态 owner、生命周期、依赖方向、边界） | 当前代码事实（入口、文件、HEAD、证据） | 当前切片与责任人 | 依赖与完成条件 | OPEN/Deferred 与接续入口 |
|---|---|---|---|---|---|---|
| 虚空核心以物质吞噬维持联系度并驱动成长；升级树与时代路线数据驱动；单物态可推进时代二关键路线，早期目标含首座巨构。 | CONFIRMED：物质驱动成长、节点数据驱动、单物态可通关、多物态非必需、25% 基础 1% 返还（[设计交接](../design/VOID_TECH_PROGRESSION_HANDOFF.md)、[时代二草案](../design/ERA2_TREE_DRAFT.md)、item69 e899）。PROPOSED：时代名称/标语、首轮数值、`2^E` 候选。OPEN：首次加载失败、空有效集与主动清空、未知字段严重度、override/patch 边界、第三方效果 API。 | 规则/成本为纯 JDK；loader 按读取、解析、语义校验、候选构建、原子发布分层；唯一权威快照与 generation；规则不反向依赖平台、网络与 UI。 | HEAD `e4e1bf0`；`logic/`、`modifier/`、`upgrade/`、`UpgradeNodeLoader.java`、`UpgradeTreeHolder.java`；item44/47/49/60/65 等为局部切片（item67 报告）；全域 SCC 未重算。 | 当前无活动实施切片；技术统筹派工，代码架构定边界，集成验收按串行门禁判定。 | 依赖产品对数据 OPEN 的裁决与唯一写入者；完成条件：规则单向依赖、有效节点与等级状态收敛、契约与 loader 回归证据；运行场景另计。 | OPEN 同上；Deferred 真实服务器 reload 与客户端诊断；接续 [item67 报告](REFACTOR_PROGRESS_REPORT_2026-12-18.md)、item80/96 审查、item69 新事件。 |
| 配置规格、CLIENT 孔径表现与 SERVER 权威快照；游戏内设置页与 TOML 持久化。 | CONFIRMED：玩家可调的 CLIENT 表现与游戏内设置入口、服务器规则权威、客户端偏好不覆盖玩法（item68、item69 e899）。PROPOSED：item78/79 采用方案（默认 true 孔径动画与静态反馈、14 项 SERVER、9 项退役旧键说明、服务器线程发布 Params、weaving 服务端预览），已按文件边界静态整合。OPEN：动画覆盖清单与最终默认值、旧 TOML 迁移提示、旧 `voidcore-common.toml` 用户数据迁移与处置、最终生效时机、非法值反馈、入口与权限提示。 | 配置规格/注册/读者/快照生命周期分 CLIENT 与 SERVER；SERVER 纯值 Params 在服务器线程发布；CLIENT 只控制列明表现；COMMON 退役去向留档；bootstrap 只接线。静态接线不等于运行验收。 | HEAD `e4e1bf0`；`VoidCore.java`、`VoidCoreServerConfig.java`、`VoidCoreClientConfig.java`、`ServerConfigSchema.java`、`ServerConfigValues.java`、`ServerConfigPublication.java`、`client/ClientSetup.java`、`menu/CoreStatus.java`；item78/79 已按文件边界整合（[整合报告](../../acceptance/69/item78-item79-integration-report.md)）；迁移说明见 [SERVER_CONFIG_MIGRATION_2026-12-19.md](../design/SERVER_CONFIG_MIGRATION_2026-12-19.md)。item113 初验为历史窗口，当前复验配置/客户端 73/73、exit 0。 | item78/79 实施已整合（`ctx_4ab89b0f8b9a`）；item113 已完成修订合同串行复验。报告见 [item113 复验报告](../../acceptance/item113-reacceptance-2026-12-20/report.md)，e933 交付包与原始日志位于 `C:/Users/X3259/AppData/Local/Temp/voidcore-item113-reacceptance-20261220-173255`。代码架构与二创架构责任范围复核仍待返回。 | 当前复验配置/客户端 73/73、quota 普通测试 5/5、phase2d `--rerun-tasks` 实跑 5/5，相关命令均 exit 0；实际执行 `compileJava`、`compileTestJava` 与 `compilePhase2dTestJava`。原 phase2d 命令 exit 0 但 UP-TO-DATE，不计本轮运行。`contact.decay_ticks` 组合公式使用测试侧镜像，未直接调用 private 生产 helper。 | 当前 item113 自动化复验范围 PASS。OPEN 旧 `voidcore-common.toml` 用户数据处置与其他产品边界；Deferred 真实客户端/服务器、TOML 落盘、热重载、配置同步、多人偏好、服务器生命周期和线程时序。架构复核的 133 行快照保留其采集窗口，不被后续 status 270 行或本次现场状态覆盖；接续 [集成验收交接](INTEGRATION_ACCEPTANCE_HANDOFF_2026-12-20.md) 与 [item113 复验报告](../../acceptance/item113-reacceptance-2026-12-20/report.md)。 |
| 时代二物品/流体/化学品三通道额度、白名单与 max-min 公平补位；维持单一物态可完整推进。 | CONFIRMED：UNSET 默认自动参与共享池；显式 -1 为主动 AUTO（同算法、持久区分来源）；0 关闭且不作为候选；正额度为周期硬上限；旧存档缺字段回退 UNSET、旧 -1 解释为 AUTO；三物理通道，放射性为化学品门槛（item98、item99、[产品设计交接](PRODUCT_DESIGN_HANDOFF_2026-12-20.md)、item69 e899）。PROPOSED：`G=0.8B`、`S=0.1B`、借用 `50%`、多物态约 `10%` 候选系数。OPEN：候选系数与仍待裁决边界。 | 纯 JDK `ChannelQuotaAllocator` 负责分配；核心 BE 只取库存快照、一次分配、按 ITEM/ME 扣料并只记实际消耗；配置与轮转游标随核心 NBT 与掉落恢复；请求/同步共用 wire codec；来源意图单一权威。 | HEAD `e4e1bf0`；`logic/ChannelQuotaAllocator.java`、`blockentity/MatterInputConfiguration.java`、`PowerCoreBlockEntity.java`、`upgrade/net/MatterInputConfigurationWire.java`、`MatterInputConfigurationRequestPayload.java`、`MatterInputConfigurationHandler.java`、`client/ConstructionPanel.java`；item113 初验普通命令 4/5 为历史状态，当前修订合同复验普通测试 5/5、phase2d `--rerun-tasks` 实跑 5/5，均 exit 0。 | item99 候选实现 `ctx_5d37ead33dd0` 已交付，item113 修订合同串行复验完成；报告和 e933 原始证据见 [复验报告](../../acceptance/item113-reacceptance-2026-12-20/report.md) 与 `C:/Users/X3259/AppData/Local/Temp/voidcore-item113-reacceptance-20261220-173255`。 | 当前普通测试和 phase2d 自动化覆盖通过；真实 BE 保存/拆放恢复、旧存档迁移、握手拒绝与 UI/服务端往返仍需运行证据。 | OPEN 候选系数；Deferred 真实 BE 保存/拆放恢复、旧存档迁移、旧版本握手拒绝、客户端与服务端交换；接续 item99、[item113 复验报告](../../acceptance/item113-reacceptance-2026-12-20/report.md)、[item99 验收要点](../../acceptance/69/handoff-2026-12-20/ITEM99_ACCEPTANCE_REQUEST_2026-12-20.md)。 |
| 以 FE 发电成长为导向的物质共振（词条池、主动抽取、调谐阵列、网络研究）与结晶筛选器额外返还。 | CONFIRMED：`crystal_sieve_1` 为物质转换环内部模块并与环共同提供额外返还；25% 基础 1% 独立保留；单物态主路线不得削弱，多物态非必需（item101、产品交接）。PROPOSED：item103 共振设计（默认/研究词条、权重、效果与 `2^E` 衔接）。OPEN：额外返还数值/上限/结算时机/叠加与预算模型；共振抽取/锁定资源成本、研究顺序、预算与运行接线。 | 明确共振状态 owner 与身份（环/核心/网络）及持久边界；补物质消耗账本、调谐阵列入口与加权结算；规则计算、世界修改与呈现副作用分离。 | HEAD `e4e1bf0`；当前生产仅 0/1/10 三档结晶返还，`crystal_sieve_1` 无生产效果；`MaterialResonanceSavedData` 与 resonance 值对象无生产调用者，消耗账本与调谐阵列未接线（item106/114 报告）；`e4e1bf0` 只是持久化基础；尚无本项目验收结论。 | 未派发实施切片（等待产品 OPEN 收敛与入口/账本契约）；产品设计负责 item103 规格，代码架构负责 item106 依赖映射，技术统筹决定实施项。 | 依赖产品对额外返还、抽取/锁定成本、预算与研究顺序的裁决，以及架构确定生产入口、账本与网络/阵列状态边界；完成条件：冻结参数后的实现、行为测试与真实运行证据。 | OPEN 同上；Deferred 游戏内抽取与发电效果、AE2 网络协调、存档迁移；接续 [产品设计交接](PRODUCT_DESIGN_HANDOFF_2026-12-20.md) 所载 item103 规格、item106 报告、item69。 |
| 核心方块实体承载结构/成长/队列/FE/化学与持久化；AE2 抽取与 Mekanism 软依赖能力缓存。 | CONFIRMED：AE2 必需、Mekanism 软依赖、顶面输入其余五面输出、输入四层且硬禁电力输入、FE 兼容卡为输出类型解锁、无 pendingUnits 缓冲（[架构决策清单](../design/ARCH_DECISIONS.md) AD-1/3/4/6/7/13）；pendingRemoval 重启不设专门恢复、按持久化队列恢复，未复现低概率边界不扩建机制（item62 e886）。PROPOSED：跨核心迟到包、`successful && link == null` 只在复现后处理。OPEN：剩余数据结构与配置契约按原项。 | 按完整状态域收窄 `PowerCoreBlockEntity`，明确结构/成长/队列/FE/化学能力/持久化的 owner、线程、缓存失效与卸载恢复；queue/craft 收敛授权、目标核心、token/slot/缓冲/取消/重试/卸载顺序；状态转换完整迁移。 | HEAD `e4e1bf0`；`blockentity/PowerCoreBlockEntity.java`、`upgrade/queue/`、`compat/ae2/`、`compat/mekanism/`、`upgrade/server/UpgradePurchaseUseCase.java`、`logic/CostSpec.java`；item48/49/50/51/56/57/60/65 等为局部切片（item67 报告）；尚无完整业务域达到模块完成。 | 当前无活动 BE 域实施切片；技术统筹排期，代码架构定边界，集成验收串行验收。 | 依赖完整状态域契约与共享文件唯一写入者；完成条件：load/save/remove/unload、能力门禁、取消恢复、队列顺序与持久化行为测试及串行验收；真实运行另计。 | OPEN 未复现队列边界与数据契约；Deferred 真实服务器事件与线程时序、新存档、AE2 网络与区块生命周期；接续 [item67 报告](REFACTOR_PROGRESS_REPORT_2026-12-18.md)、item80/96 审查、[代码架构交接](CODE_ARCHITECTURE_HANDOFF_2026-12-20.md)。 |
| portal、structure/phase/erosion/resonance/traits、item/armor/wand/workbench 与事件；保留既有玩法并明确生命周期。 | CONFIRMED：工作台关闭或断线时未安装模块归还玩家背包，背包满则掉落，已安装模块排除，服务端保证物品一致（item108/item111、[二创架构交接](EXTENSION_ARCHITECTURE_HANDOFF_2026-12-20.md)）；其余内容以既有玩法为保留基线。PROPOSED/OPEN：item80/96 指出的静态接线与行为缺口按域逐项确认，新机制与数值按产品 OPEN 处理。 | 按世界/实体范围确定状态 owner；规则计算、世界修改与呈现副作用分离；portal 遍历与清理生命周期、客户端渲染资源生命周期、工作台服务端归还、手杖/斩击会话与效果单一职责。 | HEAD `e4e1bf0`；`armor/portal/VoidPortalTraversalState.java`、`VoidPortalService.java`、`armor/state/VoidArmorRuntime.java`、`client/VoidPortalRenderer.java`、`client/ClientSetup.java`、`wand/VoidSlash*.java`、`menu/VoidComponentWorkbenchMenu.java`、`structure/CoreStructureState.java`、`world/`、`phase/`、`erosion/`、`resonance/`、`traits/`、`event/`；item110 最终报告：四条串行 Gradle 命令退出 0，XML 共 64 项 0 失败/0 错误/0 跳过，item105/108/109 静态生产接线与当前自动化范围 PASS。 | item105/108/109 已在 item110 完成串行验收并关闭；item75–77 等早期切片已整合；二创架构设计负责已交付内容，后续域切片由技术统筹按 item80/96 派工。 | 依赖各域 owner/生命周期契约与文件白名单；完成条件：正常游戏入口的生命周期、跨维度、加载卸载、停止、结构形成/失效测试与 item80/96 缺口逐项收敛；运行场景需真实证据。 | OPEN 各域产品/接线缺口；Deferred 真实客户端 GL、事件总线派发、服务器关闭/断线时序、背包插入与满包掉落、存档；接续 item80/96、[二创架构交接](EXTENSION_ARCHITECTURE_HANDOFF_2026-12-20.md)、item110 最终报告。 |
| 升级终端、菜单、命令、网络与客户端显示；启动、注册、事件与构建接线。 | CONFIRMED：客户端只显示当前权威服务器状态投影，本地 CLIENT 设置仅控制列明表现，服务器规则权威。PROPOSED：旧 PowerCoreScreen 可写分支是否保留、同步/协议扩展只在复现后决定。OPEN：节点索引与文案刷新范围、第三方扩展 API，以及 mixins/bootstrap 的后续结论。 | 入口（menu/command/network/event/client）只负责上下文、解析与映射，规则与事务进入服务端用例；同步接收覆盖断开、切换与同 generation 更新；bootstrap 只接线，事件委托状态 owner，可选依赖按使用处验证，共享构建文件唯一责任人。 | HEAD `e4e1bf0`；`upgrade/server/UpgradePurchaseUseCase.java`、`upgrade/net/`、`menu/`、`command/`、`client/`、`VoidCore.java`、`registry/`、`event/`、`mixin/`、`build.gradle`；item49/60 等局部切片；item110 稳定 64 项证据；item113 初验 67/72 是历史窗口，当前复验配置/客户端 73/73、quota 普通 5/5、phase2d `--rerun-tasks` 实跑 5/5，均 exit 0。 | item110、item113 均由集成验收关闭；后续切片待技术统筹派工，共享文件唯一写入与整合由技术统筹指定。 | 依赖用例与同步投影稳定、入口/读写权限清单与互斥文件组；完成条件：入口薄化、同步生命周期测试与同一快照串行验证；当前复验结果见 item113 报告。 | OPEN 旧客户端可写分支与扩展 API；Deferred 真实客户端、服务器、TOML 与线程时序；接续 [代码架构交接](CODE_ARCHITECTURE_HANDOFF_2026-12-20.md)、[集成验收交接](INTEGRATION_ACCEPTANCE_HANDOFF_2026-12-20.md)。 |

## 历史增量快照（采集时点 2026-12-20T16:45:27+08:00，Asia/Shanghai）

以下记录保留 16:45:27 的采集状态，不覆盖为当前值；历史快照时间与既有批次、交付记录保持原文。

- 权威树：`X:/Projects/orca/void-core/重构`，分支 `LittleNBB/重构`，HEAD `e4e1bf03b95ec309a713f034a8acf1312ff9f0f0`。item110 与 item113 最终报告记录验收稳定源的 `git status --porcelain=v1 --untracked-files=all` 为 269 行、status SHA-256 为 `79d56e47cd1d8ba46d39a100398bf393a4b92fe78d78c6f7a8e50d5755aa9523`、验收前后指纹一致。本次文档编辑前三个目标文档均为未跟踪状态，Orca terminal 列表为空；本次未运行 Gradle、测试或编译，未改动源码、测试与验收证据。
- item110（Done，e897）：最终验收报告验收时间 2026-12-20 16:03–16:07 CST。四条串行 Gradle 命令退出 0；JUnit XML 共 64 项，失败、错误、跳过均为 0；item105/108/109 静态生产接线与当前自动化范围 PASS；真实客户端 GL、实际事件总线、服务器时序、真实工作台行为、存档场景 Deferred。报告证据根目录 `C:/Users/X3259/AppData/Local/Temp/voidcore-item110-acceptance-20261220/run-1558`。
- item113（Done，e905，整体不判 PASS）：最终验收报告验收时间 2026-12-20 16:17–16:22 CST。配置/客户端批次 72 项中 67 通过、5 失败：COMMON 注册旧断言与当前 CLIENT/SERVER 注册合同不一致（后续测试修订改为当前合同），`contact.decay_ticks` 测试应按配置基线叠加节点贡献的组合语义表述（2 项），`V_max=256` 旧预期应依据生产因子路径与现行 [POWER_CALCULATION_MODEL](../design/POWER_CALCULATION_MODEL.md) 更新（2 项，现行文档值 36,864 AE/t，不是新的产品数值裁决）；旧 `voidcore-common.toml` 自定义值迁移与处置仍 OPEN，不从测试失败推导裁决。item99 普通命令 5 项中 4 通过、1 失败在 `MatterInputConfigurationPersistenceContractTest.java:28` 源码字面量断言（后续建议改为稳定行为或结构合同验证，当前只记录为待跟进，绝不能写成 PASS）；两条额度 phase2dTest 5/5 通过；三条命令 `compileJava` 均 UP-TO-DATE，历史 `ConstructionPanel.java:330` 与 `MekanismChemicalHandler.java:87` 编译阻断未重新编译。代码架构与二创架构责任范围复核仍待返回，不写成已完成裁决。报告证据根目录 `C:/Users/X3259/AppData/Local/Temp/voidcore-item113-acceptance-20261220/run-1616`。
- 待跟进：item99 第 28 行源码字面量断言失败记为后续跟进，不写成 PASS，不为修复新建等待门禁；`SERVER_CONFIG_MIGRATION_2026-12-19.md` 在权威树仍不存在（源码引用位置：`PowerCoreMenu.java:853`、`ServerConfigSchema.java:18`、`VoidCoreServerConfig.java:19`），记录为缺失引用与待定最小修订，等待二创架构核对，不新建该文件。
- 报告引用：item110 与 item113 最终验收报告附于对应 Orca 工作项（[item110](item:110)、[item113](item:113)）；分项归因、证据路径和 Deferred 边界以报告原文及 [集成验收交接](INTEGRATION_ACCEPTANCE_HANDOFF_2026-12-20.md) 当前验收状态为准。item112 静态审查、item114 旧额度保存审查与 item80/96 域审查继续作为来源材料，不替代本次串行验收结论。

## 最新 item113 状态（采集时点 2026-12-20T18:03:01+08:00，Asia/Shanghai）

- item113 初验失败报告的 16:17–16:22 CST 采集窗口仍作为历史记录。修订合同串行复验于 17:32–17:38 CST 完成，配置/客户端目标 73/73、quota 普通测试 5/5、phase2d `--rerun-tasks` 实跑 5/5，相关命令 exit 0。phase2d 原命令虽 exit 0 但 UP-TO-DATE，不计为本轮运行。
- 复验实际执行 `compileJava` 与 `compilePhase2dTestJava`，并执行 `compileTestJava`；`contact.decay_ticks` 组合公式采用测试侧镜像，没有直接调用 private 生产 helper。自动化复验范围 PASS。旧 `voidcore-common.toml` 用户数据处置保持 OPEN；真实客户端/服务器、TOML 落盘、热重载、配置同步与线程时序保持 Deferred。item78/79 已采用并静态整合，产品来源仍 PROPOSED；代码架构与二创架构责任范围复核仍待返回。
- 迁移说明见 [SERVER_CONFIG_MIGRATION_2026-12-19.md](../design/SERVER_CONFIG_MIGRATION_2026-12-19.md)。复验报告与 e933 原始证据包见 [item113 复验报告](../../acceptance/item113-reacceptance-2026-12-20/report.md) 和 `C:/Users/X3259/AppData/Local/Temp/voidcore-item113-reacceptance-20261220-173255`。
- status 快照分别保留其来源窗口。item110 与 item113 初验均为 269 行、SHA-256 `79d56e47cd1d8ba46d39a100398bf393a4b92fe78d78c6f7a8e50d5755aa9523`。e933 复验为 270 行、SHA-256 `51a8e2b690c7ca4f0ac3c25b2d88bc08f5d6fcc9671522c3847e228d539bd4e7`。历史文档编辑窗口为 271 行、SHA-256 `cff97ff966f00ba54b0e6217c66794702af671ccb56845c387a93e6ef3b17a47`，相比 e933 多出的 `acceptance/item113-reacceptance-2026-12-20/report.md` 属于集成验收交付。架构复核 133 行快照保留其自身采集时点。上述历史快照均保留各自来源窗口。



## 阶段累计闭包交付登记（2026-12-21）

本阶段关联 item118、item124、item125、item127、item128、item129，代码交付基于首批973965d32d912df062245c2ff879592630a07b36。隔离分支为LittleNBB/refactor-stage2-closure-20261221，实际代码提交为26d4bb8cc0554d486671f4aae3dcf49d7e6977f6，提交tree为08c75e61357787ded4908ff89e3641712d64f2a5，累计108路径，包含37目标与71前置。阶段Draft PR为[PR #3](https://github.com/LittleNBB/ae-voidtech/pull/3)，base为main，依赖仍OPEN/Draft的[首批PR #2](https://github.com/LittleNBB/ae-voidtech/pull/2)，正文说明累计范围。首批远端分支head保持973965d。

本阶段包括CostSpec成本与适配器、Loader/Holder/bootstrap同源发布和拒发、逐玩家广播、SERVER配置采样、等级有效性与持久化、时代超限和实际联系度准入，以及GUI至payload/handler/BE/Planner/reject级联闭包。保留协议13和CoreStatus32槽，30为准入确认，31为连接状态。item118以本阶段级联闭包及真实BE5项为当前覆盖，其他各Item沿限定范围登记，项目总重构仍持续。

独立复验确认三源集fresh编译通过，fresh104项全部通过，另复用输入等价476项，去重580项。真实BE级联仅计5项。初轮8编译错误和7失败证据保留，夹具/G30/后置命令契约三文件修复已有fresh通过结果。验收入口为本地 C:/Users/X3259/.orca/bots/jicheng-yanshou/acceptance/stage2-closure-20261221/reacceptance.md，原始证据位于同目录raw/reacceptance，提交交付记录为 C:/Users/X3259/AppData/Local/Temp/voidcore-stage2-delivery-task_c79f0834f82e/report.md。证据仍为本机路径，PR未上传原始附件。

实际提交树独立复核通过，完整tree、唯一parent及108路径的100个存续blob和8个删除逐项匹配已验候选，详见[提交树独立复核报告](C:/Users/X3259/.orca/bots/jicheng-yanshou/acceptance/stage2-closure-20261221/commit-verification.md)。原三源集fresh编译、104项fresh通过、476项输入等价复用、去重580项证据适用于实际提交26d4bb8cc0554d486671f4aae3dcf49d7e6977f6，本轮提交树核对构建、Gradle与JUnit均执行0次。UpgradeLevels.java仍显示M，其原受验字节、当前字节与提交blob逐字节相同，SHA256均为3d3740da353e5f1fdc5b3e03931c807dbcf7e9e748053cf3913fefe46b325a26。工程已更新并回读PR #3正文，提交树核对已勾选并加入独立报告，当前OPEN/Draft、head保持26d4bb8、checks为空。PR评审待办，所有者main合并批准待办。结构缺料等待、命令cascade别名、G14完整门户、G03 Payments迁移、CalculationContext能源兼容和CoreMath黄金值组及原14路径裁剪继续后置。GUI、联机、存档、TOML与线程时序保持Deferred，旧COMMON配置数据处置保持OPEN。

本段为权威路线图独立文档增量，未纳入上述已验代码提交。原章节与其他dirty沿现场保留，实际提交树独立复核已完成。未纳入的PowerCoreLifecycleCancelBehaviorTest仍未计入本阶段覆盖。


## 第三批结构等待与取消生命周期候选登记（2026-12-21，item130）

本批接续总计划69及事项62，隔离分支LittleNBB/refactor-stage3-structure-20261221，目录X:/Projects/orca/void-core/void-core/refactor-stage3-structure。基线为26d4bb8cc0554d486671f4aae3dcf49d7e6977f6，基线tree为08c75e61357787ded4908ff89e3641712d64f2a5。候选静态交付报告为[第三批报告](C:/Users/X3259/AppData/Local/Temp/voidcore-stage3-task_956d25662b71/report.md)，精确候选tree及逐文件身份见同目录candidate.json与manifest.json。当前待独立验收，编译与JUnit执行0次，Gradle由验收统一串行排期。

本批按正式item118结构十八文件合同补齐中央球体非FORMED时仅缺料自动合成等待、现货继续、完成计划二次复核、结构刷新先于合成和队列心跳。命令queue remove <nodeId> cascade接入前批已有GUI/payload/BE同源级联服务。纳入StructureConstruction.Host窄适配、真实建造取消五项及真实BE取消生命周期五项既有测试与必要夹具。Host读取现有BE结构缓存，结构状态owner沿基线保留，CoreStructureState迁移作为独立后续切片。原合同源码测试的owner专属字面断言随本候选现有owner适配，其他行为断言保留。协议13及CoreStatus32槽沿基线。

正式结构规划ctx_f12f0b6d573f，原结构派发ctx_003a3f57f2df宿主不可达，其后本机实际实施ctx_eb1439dadd34。门禁提取依据C:/Users/X3259/AppData/Local/Temp/voidcore-item118-structure-codex-20261220/session-only.patch与权威当前字节；命令依据正式ITEM118_CASCADE_CONTRACT_2026-12-20.md及工程item118-cascade-20261221成果。来源逐项身份及必要前置/裁剪理由见第三批报告。

前两批文档交付归属继续独立于代码提交。既有路线图全文及第二批登记来自本轮写前权威dirty，与voidcore-stage2-doc-closeout-task_d11c39f0adab/roadmap-after.md逐字节核对结果见本批document-evidence.json。本批候选承接该既有文稿全文并追加本节，可纳入后续第三批文档提交；第二批TEMP交付报告及收口证据保留原路径，其内容未迁移进代码提交。历史章节、历史待办与当时验收窗口保留原文，本节登记当前第三批进展。

前批580项证据仍用于26d4bb8既验输入。第三批修改Planner/Requester/BE/结构Host/共享夹具，相关队列、自动合成、结构、Wire显示与BE行为须fresh复验，原104项fresh及476项复用的总数不能直接登记为本批通过。未变的纯规则/配置/Loader等仅在验收复核完整依赖输入等价后按类复用，具体映射见报告。本批完成条件包含三源集fresh编译、合同内入口与取消生命周期fresh行为、稳定输入、后续实际提交/推送/Draft PR及提交树独立复核。PR2与PR3沿前批登记，本批PR待创建，PR评审待办，所有者main合并批准待办。GUI、联机、存档、TOML、真实退款及线程时序保持Deferred，旧COMMON数据处置保持OPEN。

portal G01/G14及相位回包本批仅登记接续线索，保持权威成果。G01为item43/77测试环境前置，审计未确证唯一原编辑；G14为item75遍历状态迁移及item109门户生命周期，路线图记录Claude / DeepSeek Flash Max，现有归属材料未给出逐hunk唯一dispatch。共享VoidPortalService的SERVER距离读者属G18，VoidArmorCleanup前三hunk与G28相位退出交织，VoidArmorRuntime相位游标属G25。正式来源为既有全树归属shared-hunks.md、all-paths.tsv及item75/109/110交付。相位回包须沿G28网络handler、phase退出服务、清理与payload的现有合同和原逆向保全材料确认唯一原写者及最小依赖，再形成后续候选；本轮未提取。
