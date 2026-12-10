# STATUS.md — 当前项目状态

> ## 当前审计（2026-12-10 复核）
>
> 本节按工作树代码、资源、自动化测试和用户提供的实机反馈复核。它优先于下方 2026-12-08 及更早的状态记录；旧条目保留作历史。
>
> | 项目 | 当前结论 |
> |---|---|
> | 审计基线 | `main`，HEAD `5c311c8`；工作区干净 |
> | 构建与自动化验证 | **1,357 个 `@Test` / 81 个测试文件**（2026-12-10 精确计数）；Mekanism 隔离扫描进 `check` |
> | 代码规模 | **209 主文件 / 51,546 行**（2026-12-10 实测；12-08 的 136 文件 / 36,645 行已过期 36%） |
> | 节点数 | **143** 个数据包节点（root 1 + era1 70 + era2 72），其中 2 个 `enabled:false` |
> | 方块数 | **22** 个 `DeferredHolder<Block,>` |
> | 配置键 | **25** 个 `BUILDER.define*` |
> | 终端、升级队列、AE2 合成、FE 路由、三套多方块、空洞动画、虚空 TNT、虚空手杖、虚空装甲 | 实现已在工作树。多方块、合成、FE、装甲和界面仍需用户实机验收 |
> | 装甲传送门 | 对端方块场景、双侧出口映射、相机/速度方向和边缘白雾代码已编译并有逻辑测试。修正后游戏内复测待用户完成 |
> | 虚空质核 | 在 `feature/void-mass-core` 分支开发中，首版生产链 ~95%、面板 ~25%。**该分支 HEAD `438790d` 引用未提交的 `ModMenus.VOID_MASS_CORE` / `VoidMassCoreScreen`，单独检出不可编译** |
> | **已知代码缺口** | ① 13 个节点声明 `contact.cap_bonus`，生产计算仍把 `capBonus` 固定为 `0.0`（`ModifierCollector.java:392`，**行号已从 :330 漂移**），效果未接入；② 实机日志显示 **20 个节点校验失败被隔离**（143 → 生效 123），但**隔离原因未打印**（`UpgradeNodeLoader.java:263-267` 的 `!ok()` 分支只打数量） |
> | 美术 | 当前资源含占位或基础版本。升级树、终端、兼容卡、装甲、TNT、手杖和多方块动画仍需后续整理 |
> | 当前顺序 | 提交本次审计通过的工作树 → 用户实机复测传送门 → 虚空质核最小完整版本 → 集中进行界面与美术优化 |
>
> 不生成 JAR。本次提交不代表传送门或其他玩法已经通过游戏内验收。

> **文档治理（2026-12-10）**：`docs/project-compass/` 的 5 份工具产物已移入 `docs/generated/project-compass/`（每次重跑覆盖，不计入手写文档）；两份人工维护的权威文档移入 `docs/research/`。详见 `docs/CLEANUP_PLAN_2026-12-10.md`。

> **历史复核记录：B 局部过期**（2026-12-02 写成，2026-12-06 复核）· 基准 `cc8eae2`
>
> **⚙ 本文件已于 2026-12-06 22:20 按代码实测重新校准。** 下表是当时写下的旧值，
> 保留是为了让你看到「文档会漂多远」，**不要引用旧值**：
>
> | 条目 | 原文旧值（过期） | 实测（`cc8eae2`） |
> |---|---|---|
> | 代码规模 | 110 文件 / 27746 行 | **136 文件 / 36645 行** |
> | 测试总量 | 897 / 897 | **1080 个 @Test / 66 文件** |
> | 方块数 | （未写） | **18 个** |
> | 配置键 | 14 个 | **23 个** |
> | 时代Ⅱ | 「只有 `era2_entry` 占位」 | **72 个 era=2 节点**（era1 70 / root 1） |
> | 多方块 | §7.3#2「🚧 用户点名优先，未开始」 | **已落地**：三套蓝图 + 建造引擎 + 两个环 |
> | `module:` 通道 | 「只有注释」 | **已实现并接入生产路径** |
> | R11 Tag AND 语义 | §6.1「🔴 高危未修」 | **已修**（`PaymentPlan`） |
> | `MAX_NODES` | （PENDING 写 2048） | **760** |
> | `UpgradeTree` 的 6 个 @Deprecated | §6.2「待删」 | **该类已整个删除** |
>
> 新增待办：**13 个 `contact.cap_bonus` 节点效果为空**（见 §6.2 新条目）。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新时间：**2026-12-02（队列 GUI + 恢复按钮 + 布局性能后）** —— 内容状态，非复核日期

- 2026-12-06 更新。升级队列已接入 AE2 合成 CPU，虚空核心可向同一 ME 网络的 Applied Flux 能源存储元件写入 FE。两项功能待实机验收。
- 当前阶段的目标仍是「验证所有系统可行」，内容与表现优化全部押后。

> **优先级口径（2026-11-29 用户裁决）**：A 系统架构级（系统能不能跑通）> B 内容优化级 > C 表现优化级。
> 当前唯一工作是 A 档；B / C 档只记录不排队。详见 `docs/plan/ROADMAP.md` 第〇章。

> **⚠ 用户裁决（2026-11-29 晚）：剩余实机验证项（V7/V8/V9/V10/V11/V12）暂时都不用验。**
> 供给链路（V3/V4/V6）此前已押后。也就是说：**A 档验证工作当前处于「用户主动暂停」状态**，
> 不是「已完成」。后续若要恢复，从 `docs/plan/SYSTEM_VERIFICATION.md` 的未勾项继续。

> **⚠ D18 裁决（2026-12-02）：合成任务恢复改为「可用性优先」。**
> 放弃「严格恢复原单 / 严格 exactly-once」作为必须目标，改为
> 「能正常玩、出问题能恢复、不永久卡死」。详见 `docs/plan/PHASE_2B_RECOVERY_STRATEGY.md`。
> 合成提交已接通，活动任务继续使用这套恢复策略。

> **⚠ 2026-12-02 第二批（队列 GUI 落地）**：用户裁决「测试延后」，因为
> **方块创建与多方块结构等内容尚未开始**。所以下列工作已落地但**实机零验证**：
> 队列抽屉面板、四个请求包、恢复按钮、布局后台计算。
> 不要再把「队列 GUI 未做」写进待办 —— 它是做了没验。

> ⚠️ **本文件的历史滞后记录**：曾写「38 个测试」（实际 180）、又写「180 个测试」（实际 329）、
> 「329」（实际 709）、「709」（实际 **897**）。**读本文件前先看日期，日期旧于本周就先去代码里核实。**

---

## 一、状态速览

| 项 | 状态 |
| --- | --- |
| 阶段 | **以顶部 2026-12-08 当前审计为准**；旧验证状态只代表当时的用户裁决 |
| 编译 | ✅ 2026-12-08 `gradlew check --offline` 成功 |
| 自动化测试 | ✅ **1,292 个 @Test**，0 失败 |
| 代码规模 | **136 主文件 / 36645 行**；66 测试文件 |
| 节点数 | **143** 个数据包节点（root 1 + era1 70 + era2 72） |
| Mekanism 隔离检查 | ✅ `ISOLATION scanned=229 violations=0`，已挂进 `check` |
| 版本控制 | ✅ git 已初始化，**远程 `ae-voidtech.git`**；`main` 分支，最新 `cc8eae2`（2026-12-06 21:54） |
| 美术资源 | 🟡 占位贴图（属 C 档，用户会自己返工） |
| 实机玩法验证 | ✅ 发电链路 + 升级链路 + 断料保底均已实测 |
| **自动升级队列** | 🟡 已接入 AE2 自动下单，待实机验证。见 §1.2 |
| **升级树 GUI** | 🟢 **完成且已修性能**（打开卡顿 3.6s → 后台算）。见 §1.3 |
| 活跃 Agent | 0 |

### 1.2 自动升级队列（阶段 2B）当前形态

| 子系统 | 状态 | 说明 |
|---|---|---|
| 队列内核（planner / 状态机） | ✅ 完成 | 496 行 planner，纯 JDK 可测 |
| 合成单生命周期 | ✅ 完成 | 六态 + `CraftTicketRegistry` |
| 产物缓冲区 | ✅ 完成 | `CraftIngestBuffer`，容量 8192，跨重启保留 |
| 管理命令 | ✅ 完成 | `inspect` / `retry-recovery` / `acknowledge-orphan`，OP-only |
| 恢复策略（D18） | ✅ 完成 | 连续 20 次探测门槛 + 进度可见 |
| **队列 GUI（抽屉）** | 🟢 **完成，零实机** | `QueuePanel` + `QueuePanelGeometry`，21 几何测试 |
| **队列网络（4 个请求包）** | 🟢 **完成，零实机** | add / remove / move / auto-resume，`PROTOCOL_VERSION="1"` |
| **自动研究 + 恢复按钮** | 🟢 **完成，零实机** | `AutoResearch` + `resumeAutoResearch()`，30+ 测试钉死副作用边界 |
| **真实合成提交** | 🟡 代码已接通 | 异步计算 ME 缺口的合成方案，复核后向 AE2 CPU 提交。产物回库后由队列完成升级支付。 |
| **实机验证** | ❌ **零次** | 四个包的真实往返、抽屉点击精度、中英文案宽度全未看过 |

实机测试步骤见 [自动合成与 FE 直存验收](SYSTEM_VERIFICATION.md#自动合成与-fe-直存验收)。

### 1.3 升级树 GUI 性能（2026-12-02 修复）

**现场故障**：每次点开终端卡一下；进来看 `0.34x`，滚一下变 `0.50x` 且回不去。

| 问题 | 根因 | 修法 | 结果 |
|---|---|---|---|
| 打开卡顿 | `TreeLayout.compute` 143 节点耗时 **3611 ms**，跑在 `init()`（渲染线程） | ① 退火内层 `HashMap<String,Double>` → `int[]` 下标数组 ② 求解移出渲染线程（`TreeLayoutCache` 后台 daemon + 内容指纹失效） | 3611 → **648 ms**，且不再阻塞渲染 |
| 缩放跳变 | 两条写缩放的路径用两个下限：自动适配 `FIT_MIN_ZOOM=0.12`、滚轮 `MIN_ZOOM=0.5` | 合并为单一 `MIN_ZOOM=0.12` | 不变量：当前缩放恒在滚轮可达区间内 |

**布局输出逐字节未变**（SHA256 `13CF8DDF…41E889`）—— 数据结构和线程模型都换了，
但坐标完全一致。有 20 个新测试守住这两条（`TreeLayoutCacheTest` / `FitZoomInvariantTest`）。

### 1.1 电气系统当前形态（M2-059 Step 3a 后）

```
P_AE = P_base + V_max · F(C,k) · M_C · eta · M_o
F(C,k) = expm1(k·C) / expm1(k)        F(0)=0, F(1)=1
M_C = 1 + B_C      M_o = 1 + B_o
```

| 因子 | 默认 | 来源 |
|---|---|---|
| `output.base_ae` | 1.0 | 独立保底，不受任何乘数影响 |
| `output.max_void_energy` | 256 | 虚空能获取基数（原 `output.base` 改名） |
| `output.contact_bonus` | 0.0 | `contact` 节点 ADD +0.5/级 |
| `output.multiplier_bonus` | 0.0 | `output` 节点 ADD +0.5/级 |
| `output.efficiency` | 1.0 | 下限 0.01（已裁决） |
| `output.contact_curve_k` | 2.0 | 范围 [0.01, 20.0]（已裁决） |

**实机已验证的锚点**：`contact`+`output` 都满级、C≈0.1285 时显示 **74.38**
（无升级应为 12.74，仅一方满级应为 30.35）。断料后回到 **1.0**。

---

## 二、已确定的基线（不要改）

| 项 | 值 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249（moddev 2.0.144） |
| Java | 21（toolchain；本机 Temurin 21.0.13.1） |
| AE2 | 19.2.20，`compileOnly`，**硬依赖** `[19.2.0,20.0.0)`（`type = "required"`） |
| Mekanism | 10.7.19.85，`compileOnly`，**软依赖** `[10.7.0,)`（`type = "optional"`） |
| GuideME | 21.1.1（AE2 前置，放 `run/mods`） |
| Gradle wrapper | 9.2.1（腾讯镜像） |
| mod_id / 包 | `voidcore` / `dev.voidcore` |
| mod_name / 版本 / 许可 | `Void Core` / 0.1.0 / MIT |

> **R2（项目身份）已关闭**：`mod_id = voidcore`、`mod_name = Void Core` 已定，
> 「AE虚空科技」是产品名，不用于代码标识。

> **构建环境注意**：`gradle.properties` 里 `file.encoding=GBK` 是**必须的**——非 ASCII 路径下
> Gradle 写 UTF-8 argfile 而 JVM 按 `sun.jnu.encoding`=GBK 读，不一致会让测试全部
> `ClassNotFoundException`。别「顺手修正」成 UTF-8。

---

## 三、功能状态清单

图例：✅ 已实现且已自动化验证 · 🟢 已实现待实机验证 · 🔧 存在问题 · 🚧 未开始 · ❓ 设计未定

### 3.1 核心机制

| 功能 | 状态 | 备注 |
| --- | --- | --- |
| 注册体系（方块/物品/BE/菜单/组件/创造页/能力） | ✅ | 创造页 4 项 |
| 虚空核心合成（左键三层压缩） | 🟢 | 存档证明触发过；几何未系统性复验（V9） |
| 发电核心方块 + BE + AE 网格宿主 | 🟢 | **从未接过 ME 网络** |
| AE 能量直出 `injectPower` | 🟢 | AD-0 冷启动死锁已按官方源码修复，但仍无实机数据 |
| 九步公式（联系度/EMA/带宽/AE 输出） | ✅ | 38 个单测覆盖边界；手感未实机采样 |
| 统一吞吐额度（阶梯扣减，防双倍占用） | ✅ | 物品→流体→化学品→AE，`consumed ≤ throughput` 可归纳证明 |
| 物品输入（槽容量 = 吞吐上限，只进不出） | 🟢 | 对外 `extractItem` 恒空，防反抽刷联系度 |
| 流体输入（`fluid_input` 解锁） | 🟢 | 100 mB = 1 物品当量 |
| 化学品输入（`chemical_input` 解锁，Mekanism 软依赖） | 🟢 | 类隔离已由构建检查强制 |
| **核废料两级闸门（`nuclear_input`）** | 🟢 | 未点节点时 `isValid` 拒收辐射品；用 `ChemicalStack.isRadioactive()`，**不用**已 `forRemoval` 的 `ChemicalAttributes` |
| AE 网络主动抽取（`ae_extract` 解锁） | 🟢 | 未解锁则永不触碰网络 |
| 富矿标签加成（`rich_fuel` ×5） | 🔧 | **已接入吞噬路径**，但标签内容为空集 → 当前无物品可触发 |
| ~~分面 I/O 配置~~ | ⛔ **已删除** | M2-005 改成固定语义：顶面输入、其余五面输出 FE（AD-13） |
| 固定面语义（顶进 / 五面出） | ✅ | 两个纯静态谓词 `isInputFace` / `isFeOutputFace`，无状态 |
| FE 输出（`FeEnergyHandler` + 兼容卡） | 🟡 | 装卡后优先向已供电的 ME 网络写入 Applied Flux FE。盘满或网络不可用时存入本地缓冲。拔卡恢复 AE 直出。 |
| **FE 兼容卡槽位 UI** | 🟢 | 37 槽位（卡槽 0 + 背包 1..36），客户端/服务端同一代码路径产出 |

### 3.2 GUI

| 功能 | 状态 | 备注 |
| --- | --- | --- |
| 面板 GUI（176×260） | 🟢 | 按 AE2 真实布局重做：面板宽 176、背包 bottom 锚定、卡槽挂面板右外侧 |
| 七色调色板（`VoidPalette`） | ✅ | 从 13 个随手色收敛到 07 规范 7 色 + 1 禁用色 |
| 槽位绘制配方 | ✅ | 已对 AE2 真实贴图 `drive.png` 逐像素验证：高光/内凹/填充/步进全对 |
| 面板边框六步 | ✅ | 含「右侧无阴影」的不对称（07 规范明确要求，别改对称） |
| 升级按钮 / 面按钮 / 库存标签 | 🟢 | 纯 `fill` 绘制，不混原版按钮贴图 |
| 升级反馈动画 / 音效 | 🚧 | 未开始 |

### 3.3 美术

| 功能 | 状态 | 备注 |
| --- | --- | --- |
| 6 张 16×16 毛胚贴图 | 🟡 | 程序化生成，内置规范自检；已打进 jar |
| 方块六面（顶浮雕 / 侧无浮雕） | 🟡 | 按 AE `io_port` 做法；**是否被 `AEBaseBlock` 接管未验证** |
| 物品图标（兼容卡 / 面板 / 核心） | 🟡 | 覆盖率 46%–66%，符合 §7.1 |
| 动画贴图 / 呼吸灯 | 🚧 | 12 号规范已给出「1 张遮罩 + 12 组双色」做法，未实施 |
| 3D 模型 / BER | 🚧 | 未开始 |

### 3.4 内容与后期

| 功能 | 状态 | 备注 |
| --- | --- | --- |
| 升级树（**143 节点**，数据驱动） | ✅ | Datapack Registry + Codec + 校验器全通；era1 70 / era2 72 / root 1 |
| 升级树拓扑模型 | ✅ | 分层 DAG + 重心法 + 保序回归 + 模拟退火（`TreeLayout`）。~~代码零实现~~ 已过期 |
| 数据驱动升级树（Datapack Registry） | ✅ | `UpgradeNodeLoader` + `UpgradeNodeCodec`；`/reload` 生效但未实机验（V10） |
| 原理文本（每级一段） | 🔧 | `principleKey()` 仅 1 处定义、**0 处调用**，玩家看不到（未变） |
| 模块系统 / 多方块 | 🚧 | 仅 locked 节点占位。**用户已点名这是下一步** |
| 三时代演化 | 🟡 | era 1/2 节点齐全（70/72），**时代推进逻辑未实机验**（V12） |
| 白洞形态 / 破坏基岩 | 🚧 | 无代码无资源 |
| 物质分层计价 | 🚧 | 仅空标签 `rich_fuel`（内容为空集，当前无物品可触发） |
| 数据驱动内容（JSON 定义节点） | ✅ | 143 个 JSON 已在 `data/voidcore/voidcore/upgrade_node/` |
| 整合包配置面 | ❓ | 14 个配置键；离「作者不改代码」仍有距离 |

---

## 四、当前可执行命令

```powershell
cd 'X:\AI\AI对话\我的世界模组开发\void-core'
```

| 目的 | 命令 |
| --- | --- |
| 构建 + 全量测试 + 隔离检查 | `mc_gradle` 工具 → `task=build` |
| 开发客户端 | `mc_gradle` → `task=runClient` |
| 开发服务端 | `mc_gradle` → `task=runServer`（`run/eula.txt` 已设 true） |
| 重新生成贴图（含规范自检） | `python tools/gen_textures.py` |
| 渲染贴图预览图 | `python tools/render_texture_preview.py` |
| 渲染 GUI 像素预览 | `python tools/render_gui_preview.py` |
| 对 AE2 真实贴图验证槽位配方 | `python tools/verify_slot_recipe.py` |

> **务必用 `mc_gradle` 工具构建**，不要 shell 里直接跑 `gradlew`（项目纪律，且能拿到结构化输出）。

`run/mods/` 内容 [实测]：
- `appliedenergistics2-19.2.20.jar`（8,242,323 B）
- `guideme-21.1.1.jar`（4,646,983 B）

---

## 五、最近验证记录

| 时间 | 动作 | 结果 |
| --- | --- | --- |
| 2026-11-28 | `build`（贴图接入后） | ✅ BUILD SUCCESSFUL in 16s，38/38 测试，`ISOLATION scanned=43 violations=0` |
| 2026-11-28 | `python tools/gen_textures.py` | ✅ 6/6 通过规范自检（曾拦下 1 次覆盖率不足） |
| 2026-11-28 | `python tools/verify_slot_recipe.py` | ✅ `drive.png` 四项全对；发现 AE 有两种槽位样式（连排 18px / 单格 17px） |
| 2026-11-28 | 槽位配方对 AE2 贴图验证 | ✅ 7 色论断经验证：drive/me_chest/extra_panels 均恰好 7 色 |
| 2026-11-27 | `runClient` 实机启动 | ✅ 到主菜单，`Void Core loaded`，AE2 资源已加载（**未进世界操作**） |
| 2026-11-26 | `runServer` | ✅ `Done (5.329s)!`，1784 recipes |

---

## 六、风险清单现状（对应 `docs/plan/RISKS.md`）

| 编号 | 主题 | 现状 |
| --- | --- | --- |
| R1 | 两份设计文档冲突 | ✅ **已关闭** —— AD-0…AD-13 已裁决；但注意 `规划.txt` 只是工作稿，不是需求规格 |
| R2 | 项目身份不一致 | ✅ **已关闭** —— `mod_id=voidcore` / `mod_name=Void Core` 已定 |
| R3 | 核心系统零实机验证 | 🔧 **仍存在**（最大缺口） |
| R4 | FE 卡装上即断电、无法装上 | 🟢 **大部分已修** —— FE 输出已实装、卡槽 UI 已有；仍缺实机验证 |
| R5 | 原理文本玩家看不到 | 🔧 **仍存在**（`principleKey` 0 调用） |
| R6 | 配置面不足 | 🔧 仍存在（14 个键） |
| R7 | 零自动化测试 | ✅ **已关闭** —— **897 个测试** + 隔离检查进 `check` |
| R8 | 无版本控制 | ✅ **已关闭** —— git 已初始化（24 提交，无远程） |
| R9 | 实现层小问题 | 🟢 多数已修（NaN 污染、输入面反抽、升级静默失效、富矿死锁） |
| R10 | 无多人/异常场景验证 | 🔧 仍存在 |
| **R11** | **Tag 成本是 AND 语义，不是 OR** | 🔴 **高危，未修**。见 §6.1 —— 可能让 60+ 个节点买不起 |

### 6.1 R11：Tag 成本 AND 语义（2026-12-02 补记）

> **✅ 本条已于 2026-12-06 复核关闭：R11 已修。**
>
> `UpgradeCost.needs()`（`UpgradeCost.java:119-147`）现在把 tag 交给
> `PaymentPlan.anyOf(ids, entry.count())` —— 语义是「**候选合计 count 个**」，
> 不再按「每个成员各 count 个」展开。
> `Payments` 的 ME 与背包两条路径都改走 `PaymentPlan.plan(...)`
> （`Payments.java:99-130`、`:187-194`、`:366-401`），预检与扣款共用同一份计划。
>
> **旧路径已无生产调用方**：`UpgradeCost.items()`（那个 AND 语义的展开入口）
> 在 tag 支付路径上零调用；`expandOne` 仅剩内部残留。
> 测试：`src/test/java/dev/voidcore/logic/PaymentPlanTest.java`。
>
> 下面保留原始分析，仅作「这个坑曾经长什么样」的溯源记录。

`UpgradeCost.expandOne`（`UpgradeCost.java:121-142`）把 tag 展开成
**每个成员各 count 个**的 `ItemStack`；`Payments.payFromMe`（`:133-147`）与
`planInventoryPayment`（`:314-339`）都**逐项要求全够**。

所以 `c:gems/diamond ×16` 若该 tag 同时有钻石与钻石矿石两个成员，
玩家必须**同时交 16 钻石 + 16 钻石矿石**。

143 个节点里 `c:gems/diamond`（60+ 处）、`c:blocks/iron`、`c:dusts/redstone`、
`c:gems/quartz`、`c:ingots/netherite` 大量使用。

**影响**：多成员 tag 场景下这些升级在实机上**可能根本买不起**。
早期版本可能出现标签材料已凑齐、扣料仍判定不足的情况。见本页开头对 `PaymentPlan` 的复核。

**何时处理**：独立改动，涉及 `UpgradeCost` + `Payments` + `gen_tree.py` 数据。
**不要塞进队列开发**。

**验证成本极低**：查一下 `c:gems/diamond` 在当前整合包里到底有几个成员即可。
若只有钻石，这条自动消失；若有多个，143 个节点的成本全要重估。

---

### 6.2 【2026-12-06 新增】13 个 `contact.cap_bonus` 节点效果为空
**状态：🔴 未修，P0。**

`ModifierCollector.java:392`（**2026-12-10 复核：原文档写的 `:330` 已漂移，真实行号 392**）在构造 `CalculationContext` 时把 `capBonus` 写死：

```java
0.0D,                       // capBonus：暂无节点声明，默认 0
```

注释说「暂无节点声明」，但数据包里**有 13 个节点声明了 `contact.cap_bonus`**：

`capbr_1` `capbr_3` `capbr_4` `con_2` `con_5` `conb2_2`
`e2h_cap` `e2h_cap_a_1` `e2h_cap_a_2` `e2h_con_cap_1` `e2h_con_cap_2` `e2h_con_cap_3` `j_cap_eff`

**后果**：玩家买这 13 个节点后，联系度有效上限不变化 —— 材料白花。
这与 `ROADMAP.md §6.4` 记的 `contact` 空升级是**同一类盲区**（节点声明了效果但没有消费点）。

**为什么测试没发现**：`ModifierCollectorTest` 测的是「等级 → 贡献 → 合并 → Context」，
`cap_bonus` 在收集层就被丢掉了，测试看不到「Context 里的 0 是从哪来的」。

> **🔴 2026-12-10 复核补充：这是双重失效，只接线不够。**
>
> 即便把 `merged.get(FactorRegistry.CONTACT_CAP_BONUS)` 接进去，结果仍恒为 1.0：
>
> | 环节 | 代码位置 | 现状 |
> |---|---|---|
> | 因子合并 | `ModifierCollector.java:392` | `capBonus` 硬编码 `0.0D`，**从未读取** `merged.get(CONTACT_CAP_BONUS)` |
> | 基础上限 | `ModifierCollector.java:393` | `capBase` 硬编码 `1.0D`，也没读 `CONTACT_CAP_BASE` |
> | 外部限制 | `ModifierCollector.java:394` | `capLimit` 取 `params.contactMax`，配置上限 `VoidCoreConfig` 硬顶 1.0 |
> | 最终计算 | `CalculationContext.java:124` | `min(base + bonus, limit)` ⇒ `min(1.0 + bonus, 1.0)` **恒为 1.0** |
>
> **所以修它必须同时决定上限语义**：是让 `cap_bonus` 突破 `contactMax`，还是把 `contactMax`
> 从「硬上限」改成「基础值」。这是设计决策，不是纯 bug 修复。
>
> **受影响节点（13 个）**：`capbr_1/3/4`、`con_2/5`、`conb2_2`、`e2h_cap`、`e2h_cap_a_1/2`、
> `e2h_con_cap_1/2/3`、`j_cap_eff`。其中 12 个**唯一效果就是 cap_bonus**（合计成本
> quartz×115 + diamond×304），买了一点用没有；`j_cap_eff` 另有 `output.efficiency`，半残。
>
> **另有 6 个节点的值越界**：`e2h_cap`/`e2h_con_cap_1/2/3` 写 1.5、`e2h_cap_a_1/2` 写 1.6，
> 而 `CONTACT_CAP_BONUS` 的因子范围是 `[-1, 1]`（`FactorRegistry.java:190`），会被静默夹取。
>
> **界面已自曝**：`client/UpgradeNodeDetails.java:160-162` 为这些节点渲染「联系度上限加成待实装」。
>
> **测试把 bug 钉死了**：`modifier/ProductionConfigSurfaceTest.java:278-279` 断言 `capBonus == 0.0`
> 并注明「硬编码」，防的是漂移而非修复。修的时候这个断言要一起改。

联系度超限需要虚境编织环成型且编织进度达到 100%。编织按进度增加联系度产能。首个 10% 实际联系度里程碑解锁 1% 结晶返还，物质转换环成型时提高为 10%。见 [联系度模型](../design/CONTACT_MODEL.md)。

**修法二选一（需用户裁决）**：
- **A 实现它**：改 `ModifierCollector` 读 `merged.get(FactorRegistry.CONTACT_CAP_BONUS)`，
  并决定它与编织环开关的关系（叠加？取大？）；
- **B 删掉声明**：把这 13 个节点 JSON 的 `cap_bonus` 项移除，让数据与实现一致。

> **不要**先做 A 再发现数值失衡 —— 13 个节点全部叠加后上限会显著抬高，
> 而 `contactMax` 上限是 `1.0`（`VoidCoreConfig.java:157`）。

### 6.3 【2026-12-10 新增】实机有 20 个节点被静默隔离，且原因不可见

**状态：🔴 未修，P0（节点编辑流程的阻塞项）。**

实机日志（2026-12-09 23:47，GBK 编码）原文：

```
[voidcore] 升级节点校验失败：20 个错误 / 7 个警告 / 20 个隔离
[voidcore] 已隔离 20 个节点，其余节点正常工作
[voidcore] 当前升级树：gen=1 节点=123 抽样=...
```

**143 个节点，游戏里只有 123 个生效。** 玩家看不到这 20 个升级项，且没有任何界面提示。

**根因是日志缺口，不是数据错误**：

| 位置 | 行为 |
|---|---|
| `UpgradeNodeLoader.java:263-267` | `!candidate.ok()` 分支**只打数量**，不打原因 |
| `UpgradeNodeLoader.java:268-273` | 带原因的 `quarantined().forEach(...)` 在 `else if` 分支，**有错误时反而不执行** |

即「有错时静默，没错时啰嗦」——正好反了。

**为什么现在必须修**：用户 2026-12-10 明确「节点目前不是完整的内容，后续还要新增节点和调整节点顺序」。
在这个前提下，**校验器必须能明确告诉作者「哪个节点、什么原因」**，否则每次增删节点都可能撞上静默隔离而无从排查。

**修法**：把 `quarantined().forEach(...)` 提到两个分支都执行的位置。

**同时暴露的第二个问题：Java 与 Python 校验器漂移**

| 校验器 | 跑真实 143 节点数据的结果 |
|---|---|
| `tools/dag_rules.py`（Python） | **0 错误 / 1 警告** |
| `UpgradeTreeValidator.java`（Java，实机） | **20 错误 / 7 警告 / 20 隔离** |

Python 侧缺 3 条 Java 有的规则：`ruleEffects`、`ruleCategory`、`ruleCosts`。
所以 `tools/crosscheck_validators.py` 的交叉验证**无法发现真实问题**，形同虚设。

**修法**：给 `dag_rules.py` 补齐这三条规则，让两侧对同一批数据给出一致结论。




---

## 七、下一步

**完整路线见 `docs/plan/ROADMAP.md`。**

### 7.1 升级树数据驱动改造：进度（**2026-12-02 已全部完成**）

| 步骤 | 状态 | 交付 |
|---|---|---|
| ① 存档迁移 `int[]` → `Map<ResourceLocation,Integer>` | ✅ | `UpgradeLevels` + `UpgradeLevelData`，21 测试 |
| ② 字段语义冻结 | ✅ | `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` §5.0 |
| ③ 规则引擎（Python 基准） | ✅ | `tools/dag_rules.py`，43 测试 |
| ④ 规则引擎（Java） | ✅ | `UpgradeTreeValidator`，29 错误码 |
| ⑤ 树快照 | ✅ | `UpgradeTreeSnapshot`（只能由校验器构造） |
| ⑥ 解锁判定器 | ✅ | `UpgradeUnlockEvaluator`（四层顺序） |
| ⑦ Datapack Registry + Codec | ✅ | `UpgradeNodeLoader` + `UpgradeNodeCodec` |
| ⑧ 替换 `UpgradeTree.createNodes()` | ✅ | 143 个 JSON 已生效 |
| ⑨ 自动升级队列 | ✅ 内核 / 🟡 GUI 零实机 | 见 §1.2 |

> ~~测试总量 118~~ / ~~709~~ → **当前 897**（见 §一）。历史数字保留说明，
> 不要在别处引用旧值。

**四个组件都在 `dev.voidcore.upgrade` 包，全部零 Minecraft 依赖**——
它们和 `CoreMath` 跑在同一个无 MC 的 test 源集里，这是架构约束的可执行证明
（`docs/design/RULE_COMPONENTS_DESIGN.md` §7）。

### 7.2 已踩过的坑（写下来防止重复踩）

| 坑 | 症状 | 正确做法 |
|---|---|---|
| **`era=0` 不是「新玩家」** | 判定器对除 root 外**所有**节点返回 `EraLocked`，玩家开局什么都买不了 | `empty()` = 未初始化（era 0）；`fresh()` = 新玩家（era **1**）。`FIRST_ERA = 1`，有测试锁定 |
| **隔离检查必须在存在性之前** | 快照的 `getNode()` 不返回隔离节点，先查存在性会让隔离原因永远显示成「节点不存在」 | 先查 `quarantined()`，再查 `getNode()` |
| **`not` 检查必须在 N-of-M 之前** | 节点对玩家永久关闭，却提示「再买两个前置」——玩家白费力气 | `not` 先判，直接返回 `NotConditionActive` |
| **测试源集不能引入 MC 依赖** | 踩过两次：开 `unitTest` 会触发 AE2 硬依赖；挂 `run/mods` 后 FML 类加载器与 Gradle worker 不共享，**连原本能跑的测试都挂** | 纯逻辑放零 MC 的类；需要 MC 类型的那层压到最薄 |
| **改规则要同步两侧** | Java 与 Python 是两套实现，只改一边就漂移 | `tools/crosscheck_validators.py` + `CrosscheckParityTest` 用同一批数据比对 |
| **界面卡顿不要只在算法里找** | 布局 3.6 秒，第一反应是优化算法；但它是**每次打开都算一遍**且**算在渲染线程** | 三件事分开看：算得贵不贵（算法）、要不要每次算（缓存）、在哪个线程算（线程模型）。本例三者全错，只改算法只能降到 0.65 秒 |
| **浮点求和不满足结合律** | 重写热路径若改变加法顺序，末位差异会被退火的 `trial <= cur` 放大成**完全不同的布局** | 换数据结构时保持求和顺序；用 SHA256 比对布局 dump 证明逐字节一致 |
| **缩放下限必须只有一处** | 自动适配与滚轮用两个下限 → 打开看到 0.34、一滚变 0.50 且回不去 | 不变量：当前缩放必须永远落在「滚轮可到达区间」内。任何写缩放的路径都夹同一对常量 |
| **`StreamCodec.composite` 最多 6 个字段组** | 9 字段的 record 用它编译不过 | 超过 6 个手写 codec（`QueueItemWire`） |

### 7.3 历史排程（2026-12-02 用户点名；当前排程见顶部审计）

> 以下保留 2026-12-02 时的排程背景。方块和多方块之后已实现；后续状态以顶部 2026-12-08 当前审计为准。

| # | 工作 | 状态 | 依赖 / 备注 |
|---|---|---|---|
| **1** | **方块创建**（新增方块） | ✅ **18 个方块已注册**（球体 5 + 转换环 6 + 衬板 1 + 编织环 5 + 核心） | 见 `docs/reports/BLOCK_REGISTRATION_REPORT.md`（仅覆盖阶段 1 的 5 个） |
| **2** | **多方块结构** | ✅ **已落地（2026-12-06），零实机** | 球体 + 转换环 + 虚境编织环三套蓝图；建造引擎 `StructureConstruction`；见 `docs/design/COMPASS_STRUCTURE_LAYOUT.md`、`SYSTEM_VERIFICATION.md` 顶部 8 条验收 |
| 3 | 模块系统（`module:` 通道） | 🟢 **通道已实现**；模块槽位系统仍未做 | `ModifierCollector.moduleContributions` 已接进 `PowerCoreBlockEntity:970`。但「模块物品/槽位」仍不存在 |
| 4 | AE2WTLib 接入 | 🚧 | 需新建 `compat/wtlib/` 并纳入隔离检查；当前 `compat/` 有 Mekanism + **ae2/CoreQuantumLink** |
| 5 | 原理文本接通 | 🔧 | `principleKey()` 仍 0 调用 |
| 6 | 终端贴图 | 🟡 | C 档，用户会自己返工 |
| **7** | **`contact.cap_bonus` 断链** | 🔴 **新增 P0** | 见 §6.2。13 个节点效果为空 |

**已完成的终端化改版**（原 §7.3 内容，全部落地）：核心 GUI 摘掉升级列表 ✅、
虚空升级终端 ✅、背包可折叠 ✅、队列抽屉 ✅。**只剩 AE2WTLib 与贴图未做。**

### 7.4 押后但不可忘记（验证债）

| 项 | 说明 |
|---|---|
| 全部实机验证 | V5/V7/V8/V9/V10/V11/V12 + 队列四包往返 + 抽屉点击精度 |
| AE2 自动下单与 FE 直存 | 见 [验收清单](SYSTEM_VERIFICATION.md#自动合成与-fe-直存验收) |
| R11 Tag AND 语义 | 见 §6.1。**验证成本最低**：查一下 `c:gems/diamond` 有几个成员 |

### 7.5 收尾时再做

- 各项数值平衡（升级成本已数据化，不再是 `flint×1` 占位）
- 英文节点名（143 个是机械转换，`Ae Extract` / `E2 Burst` 这类，不是真翻译）

---

## 八、给下一个 agent 的提醒

1. **先读 `docs/plan/ROADMAP.md`**。`规划.txt` **不是需求规格书**（它自述是「把想法转成文档」的工作稿），它的阶段划分与 P0/P1 条款可以过期，不要拿它来约束工作。
2. **`docs/design/UI_LAYOUT_CONTRACT.md` 的布局数值全部来自 AE2 源码**（含行号），不要凭感觉「优化」。但它描述的是**旧的核心 GUI**，终端是新东西，需要新契约。
3. **主代码禁止 `import mekanism.*`** —— 已有构建期字节码检查强制，违规即构建失败。接入 WTLib 后 `de.mari_023.*` 也纳入同一规则。
4. **不要用 `Math.max(0.0, x)` 清洗存档数值** —— `Math.max(0.0, NaN) == NaN`，NaN 会沿 EMA 永久传播。用 `sanitizeNonNegative`。
5. **吞吐是平衡核心**：任何倍率/加成都不能让 `consumed > throughput`。
6. **`.gradle.properties` 的 `file.encoding=GBK` 别动**，动了测试全挂。
7. **面语义是固定的**（顶面进、五面出），不要再加面配置 GUI。
8. **`ConfigurationSection` 类的东西不要在渲染线程算**。布局 3.6 秒的教训：
   先问「要不要每次算」（缓存）、「在哪个线程算」（线程模型），再问「算法快不快」。
   只优化算法最多降一个数量级，另两者能降到零。
9. **改性能必须证明「输出没变」**。`LayoutDumpTest` + `layout_dump.golden.json`
   就是干这个的：`mc_gradle test --tests "*LayoutDumpTest*" -Dvoidcore.dumpLayout=true`
   然后比 SHA256。没有这条，你无法区分「优化」和「改坏」。
10. **面板几何与渲染必须分离**（`QueuePanelGeometry` vs `QueuePanel`）。
    渲染类继承 MC 类型 → 进不了零 MC 测试源集 → 几何算错也没有测试能发现。
11. **同一个数量的下限只能有一个常量**。`MIN_ZOOM` 曾经有两份（自动适配 0.12 / 滚轮 0.5），
    于是界面能显示一个滚轮永远回不去的缩放值。
12. **`StreamCodec.composite` 上限 6 个字段组**，超过就手写 codec。
13. **文档里的测试数字一律先核实**。本文件曾写 38 / 180 / 329 / 709，实际分别是
    180 / 329 / 709 / **897**。写之前跑一次 `build` 数 XML。
