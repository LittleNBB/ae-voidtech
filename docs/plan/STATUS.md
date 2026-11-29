# STATUS.md — 当前项目状态

- 更新时间：**2026-11-29（M2-059 Step 3a 后）**
- 一句话：**新发电公式已接入生产路径并实机验证；六个输出因子全部生效；`contact` 空升级已修复。**
- 当前阶段的目标仍是「验证所有系统可行」，内容与表现优化全部押后。

> **优先级口径（2026-11-29 用户裁决）**：A 系统架构级（系统能不能跑通）> B 内容优化级 > C 表现优化级。
> 当前唯一工作是 A 档；B / C 档只记录不排队。详见 `docs/plan/ROADMAP.md` 第〇章。

> **⚠ 用户裁决（2026-11-29 晚）：剩余实机验证项（V7/V8/V9/V10/V11/V12）暂时都不用验。**
> 供给链路（V3/V4/V6）此前已押后。也就是说：**A 档验证工作当前处于「用户主动暂停」状态**，
> 不是「已完成」。后续若要恢复，从 `docs/plan/SYSTEM_VERIFICATION.md` 的未勾项继续。

> ⚠️ **本文件的历史滞后记录**：曾写「38 个测试」（实际 180）、又写「180 个测试」（实际 329）。
> **读本文件前先看日期，日期旧于本周就先去代码里核实。**

---

## 一、状态速览

| 项 | 状态 |
| --- | --- |
| 阶段 | **系统可行验证（用户已暂停）**；A 档未验项见 `docs/plan/SYSTEM_VERIFICATION.md` |
| 编译 | ✅ `BUILD SUCCESSFUL`（0 error，2 个既有弃用警告） |
| 自动化测试 | ✅ **329 / 329 PASSED** |
| 代码规模 | 50+ 主文件；18 个测试文件 |
| Mekanism 隔离检查 | ✅ `ISOLATION scanned=130 violations=0`，已挂进 `check` |
| 版本控制 | ✅ git 已初始化，**无远程**；最新提交 `34c912e` |
| 美术资源 | 🟡 占位贴图（属 C 档，用户会自己返工） |
| 实机玩法验证 | ✅ 发电链路 + 升级链路 + 断料保底均已实测 |
| 活跃 Agent | 0 |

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
| FE 输出（`FeEnergyHandler` + 兼容卡） | 🟢 | 单源互斥：插卡走 FE 则 AE 出口关闭（AD-4） |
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
| 升级树（9 节点：3 数值 + 2 锁定 + 4 系统解锁） | 🔧 | **成本全为占位 `flint×1`**；**等级存档已迁到 `Map<ResourceLocation,Integer>`**（M2-006），但节点表仍是硬编码 |
| 升级树拓扑模型 | 📐 **仅设计** | 非对称 DAG + 三维正交（AD-16），代码零实现 |
| 数据驱动升级树（Datapack Registry） | 🚧 | 未实现，见 `docs/plan/ROADMAP.md` §5.1 依赖链 |
| 原理文本（每级一段） | 🔧 | `principleKey()` 仅 1 处定义、**0 处调用**，玩家看不到 |
| 模块系统 / 多方块 | 🚧 | 仅 locked 节点占位 |
| 三时代演化 | 🚧 | 无时代概念 |
| 白洞形态 / 破坏基岩 | 🚧 | 无代码无资源 |
| 物质分层计价 | 🚧 | 仅空标签 `rich_fuel` |
| 数据驱动内容（JSON 定义节点） | ❓ | 无 loader |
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
| R7 | 零自动化测试 | ✅ **已关闭** —— 38 个单测 + 隔离检查进 `check` |
| R8 | 无版本控制 | ✅ **已关闭** —— git 已初始化（24 提交，无远程） |
| R9 | 实现层小问题 | 🟢 多数已修（NaN 污染、输入面反抽、升级静默失效、富矿死锁） |
| R10 | 无多人/异常场景验证 | 🔧 仍存在 |

---

## 七、下一步

**完整路线见 `docs/plan/ROADMAP.md`。**

### 7.1 升级树数据驱动改造：进度（2026-11-28 更新）

| 步骤 | 状态 | 交付 |
|---|---|---|
| ① 存档迁移 `int[]` → `Map<ResourceLocation,Integer>` | ✅ | `UpgradeLevels` + `UpgradeLevelData`，21 测试 |
| ② 字段语义冻结 | ✅ | `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md` §5.0 |
| ③ 规则引擎（Python 基准） | ✅ | `tools/dag_rules.py`，43 测试 |
| ④ 规则引擎（Java） | ✅ | `UpgradeTreeValidator`，29 错误码 |
| ⑤ 树快照 | ✅ | `UpgradeTreeSnapshot`（只能由校验器构造） |
| ⑥ 解锁判定器 | ✅ | `UpgradeUnlockEvaluator`（四层顺序） |
| ⑦ **Datapack Registry + Codec** | ⏳ **下一步** | — |
| ⑧ 替换 `UpgradeTree.createNodes()` | ⏳ | — |

**测试总量：118 个**（CoreMath 38 / 存档 21 / 校验器 33 / 跨语言 7 / 管道 19）。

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

### 7.3 当前工作：终端化改版

1. **核心 GUI 摘掉升级列表**（只剩状态 + FE 卡槽 + 背包）
2. **虚空升级终端**：物品 + 菜单 + 屏幕，可独立右键打开
3. **背包可折叠**（核心与终端两处）
4. **AE2WTLib 接入**（软依赖，Off/On 隔离）
5. **终端贴图**

### 7.4 与上面并行、不用等的事

- **实机验证一轮** —— AE 接网发电、FE 插拔切换、辐射闸门拦截、方块六面贴图是否被 AE 基类接管。这四条**任何人在游戏里都没跑过**。

### 7.5 收尾时再做

- 升级真实成本（现在是 `flint×1` 占位）、各项数值平衡

---

## 八、给下一个 agent 的提醒

1. **先读 `docs/plan/ROADMAP.md`**。`规划.txt` **不是需求规格书**（它自述是「把想法转成文档」的工作稿），它的阶段划分与 P0/P1 条款可以过期，不要拿它来约束工作。
2. **`docs/design/UI_LAYOUT_CONTRACT.md` 的布局数值全部来自 AE2 源码**（含行号），不要凭感觉「优化」。但它描述的是**旧的核心 GUI**，终端是新东西，需要新契约。
3. **主代码禁止 `import mekanism.*`** —— 已有构建期字节码检查强制，违规即构建失败。接入 WTLib 后 `de.mari_023.*` 也纳入同一规则。
4. **不要用 `Math.max(0.0, x)` 清洗存档数值** —— `Math.max(0.0, NaN) == NaN`，NaN 会沿 EMA 永久传播。用 `sanitizeNonNegative`。
5. **吞吐是平衡核心**：任何倍率/加成都不能让 `consumed > throughput`。
6. **`.gradle.properties` 的 `file.encoding=GBK` 别动**，动了测试全挂。
7. **面语义是固定的**（顶面进、五面出），不要再加面配置 GUI。
