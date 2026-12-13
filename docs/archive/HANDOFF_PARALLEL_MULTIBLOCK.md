# 并行开发交接：多方块工作线

> **时效：D 历史快照（任务已完成）** · 写于 2026-11-29 · 复核 2026-12-06
>
> **这份交接的接收方已经把活干完了。** 2026-12-06 多方块（球体 + 转换环 + 虚境编织环
> 三套蓝图、建造引擎、两个环控制器）全部落地。本文件作为**当时的开工依据**保留，
> 但现在读它有两个前置更正：
>
> | 本文断言 | 2026-12-06 实际 |
> |---|---|
> | §2.2 `ModifierCollector` 的 `module:<id>` 通道「**只有一行注释**（`ModifierCollector.java:32`），零实现」 | ✅ **已完整实现**：`MODULE_MATTER_CONVERSION_RING` 常量 + 不可变贡献表 + `moduleContributions(sphereFormed, ringFormed)` 方法，并已接进生产路径 `PowerCoreBlockEntity.java:970-973` |
> | §2.2 `structure_formed` 动态前置条件「代码里不存在」 | ✅ **这条仍然成立**：全 `src` 零匹配，`UpgradeUnlockEvaluator` 的 7 种 `BlockReason` 里也没有这一种 |
> | §2.4「一对多的核心选择」问题 | ✅ 已解决：`VoidTerminalPart` 现有 `resolve(pos, dim)` 精确定位，不再依赖 `findFirst()` |
> | §4.2「把贪心相邻换位换成退火」待办 | ✅ 已完成：`TreeLayout` 已实现模拟退火（`trial <= cur` 接受判据），布局 3611ms → 648ms 且移出渲染线程 |
>
> **【重要】§3.1 的警告仍然要遵守**：`gen_tree.py` 会 `os.remove` 掉目录里所有 `*.json` 再写。
> 现在目录里有 143 个节点 JSON，跑之前务必确认它不会清掉手动添加的节点。
>
> 多方针块的最新设计说明见 `docs/design/COMPASS_STRUCTURE_LAYOUT.md`；
> 验收清单见 `docs/plan/SYSTEM_VERIFICATION.md` 顶部 8 条。
>
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 写于 2026-11-29 23:35（**历史记录**）。作者是「升级树/布局」工作线的 agent。
> 目的：**让另一条工作线（多方块 + 自动研究）能立刻开工，且不与我撞车。**

---

## 0. 一句话边界

| 谁 | 负责 | 不要碰 |
|---|---|---|
| **本条线（你）** | 多方块框架、结构检测、模块系统、自动研究 | `upgrade/layout/`、`UpgradeTreeScreen.java`、`gen_tree.py` |
| **我的线（已停）** | 升级树布局算法、节点拓扑、交叉消解 | 已固化，见文末「我的未完成项」 |

**唯一真正共享的文件**：`data/voidcore/voidcore/upgrade_node/*.json`（142 个）。
我在改节点数据，你在加多方块机制节点 —— **这里必撞**。见 §3。

---

## 1. 项目现状（我刚跑完项目罗盘，数字是最新的）

```
模块 42 ｜ 文件 357 ｜ 符号 5832 ｜ 路由 0 ｜ 关键流程 14 ｜ 风险条目 26
代码 61095 行
未解析调用 7225 / 11290（64%）
```

**索引已刷新到当前代码**（含 Phase 5 新增的 `TreeLayout`、`BitPacking`、`NodeIds`，已删除的 `UpgradeTree` 不在里面）。
索引位置：`.project-compass/index.json`（4841 块，329k tokens）。

**怎么用**（比 grep 快，带 `path:line` 引用）：
```
project_compass_ask(projectPath=".../void-core", question="多方块结构检测在哪实现")
```
⚠ 提问要**带具体类名/符号名**，纯自然语言会命中日志符号。
⚠ **改了文件之后必须 `project_compass_update`**，否则索引和代码不一致（我这次就踩了：`update` 报了 `changed:0`，因为我改的文件在上一轮已进缓存，而真正新增的文件被 IR 的文件上限挡住了 —— 需要 `analyze(force=true)` 才可靠）。

---

## 2. 你这条线要做的：多方块（时代Ⅱ）

### 2.1 已有的设计裁决（不要重新发明）

| 编号 | 裁决 | 出处 |
|---|---|---|
| **D10** | 时代Ⅱ入口 = 解锁**模块化多方块**的开始节点；**自动升级是时代Ⅱ内部的机制节点**，属便利分支。两者不是一回事 | `docs/plan/ROADMAP.md:65` |
| C12 | P1「1.0 必须完整」vs PLAN 把多方块推到 M3/M4 远期 —— **这是未解决的排期冲突** | `docs/plan/CONFLICTS.md:27` |

### 2.2 已经留好的「接口」（先看清哪些是真的）

⚠ **我核实过代码，这两条比文档描述的「水」，别当成现成的**：

| 文档说法 | 代码实际情况 | 你要做的 |
|---|---|---|
| `ModifierCollector` 已留好 `module:<id>` 约定 | **只有一行注释**（`ModifierCollector.java:32`），零实现 | 要自己实现这条通道 |
| `structure_formed` 动态前置条件 | **代码里不存在**（我全局搜过），仅 `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md:484` 有设计 | 要自己实现条件求值 |

`NodeIds` 里 4 个机制节点常量是**代码↔数据包的契约锚点**，多方块若要新增机制节点，**必须同步**：
- 在 `NodeIds` 加常量
- 在 `data/.../upgrade_node/` 加同名 JSON
- 否则代码查不到 = 永远未解锁

### 2.3 已经登记但 locked 的占位

`UpgradeTree` 里曾有 `MODULE` 节点，已随硬编码表删除。现在**没有**多方块占位节点了。
你需要在 `gen_tree.py`（或你自己的生成脚本）里新增。

### 2.4 一个必须提前处理的问题：一对多的核心选择

⚠ **先说明：`docs/plan/ROADMAP.md:373` 里写的 `getClass() == PowerCoreBlockEntity.class` 精确匹配已经不存在了。**

我核对了当前代码（`VoidTerminalPart.java:256-263`）：

```java
public PowerCoreBlockEntity findCore() {
    IGrid grid = getMainNode().getGrid();
    if (grid == null) return null;
    Set<PowerCoreBlockEntity> cores = grid.getMachines(PowerCoreBlockEntity.class);
    return cores.stream().findFirst().orElse(null);
}
```

用的是 `grid.getMachines(...)`，**这对子类是安全的** —— 你给核心加子类（多方块版）不会导致终端绑定失败。
ROADMAP 那条风险描述的是早期实现，已修复。

**但仍然存在的问题**：`findFirst()` 在**同一网络有多个核心**时返回迭代顺序里的第一个（`ImmutableSet` 顺序，既不是「最近放置」也不是「坐标最小」）。

- 现在**无害**：玩家只有一个核心
- 时代Ⅱ **多方块会变成真的问题**：如果多方块核心与原版核心共网，终端可能绑到错误的那个

**建议改法**（在动多方块之前定）：
- 把核心坐标存进 Part 的 NBT，或用内存卡指定
- 或者：多方块核心**不继承** `PowerCoreBlockEntity`，而是注册一个不同的 machine 类型，终端按类型查

---

## 3. 冲突面（重点）

### 3.1 必撞：`upgrade_node/*.json`

我和你都往这个目录加文件。142 个现有文件属于升级树（数值节点 + 7 个机制节点）。

**建议的避让方式**（三选一，你定）：

| 方案 | 做法 | 优点 | 缺点 |
|---|---|---|---|
| **A（推荐）** | 你只**新增**文件，不改我已有的 142 个；文件名统一前缀 `mb_`（multiblock） | 零冲突 | `era2_entry` 需要加前置时得改我的文件 |
| B | 你写独立生成脚本 `gen_multiblock.py`，输出到同一目录 | 职责清晰 | 两个脚本都会「先清空目录再写」，会互删 |
| C | 你等我把拓扑定稿 | 零冲突 | 你要等 |

⚠ **不管选哪个：目录里现有的生成脚本 `gen_tree.py` 会 `os.remove` 掉所有 `*.json` 再写。**
如果你的文件在同一目录，跑一次 `gen_tree.py` 就全没了。**必须改成不清别人的文件**，或者你用 B 且加前缀保护。

### 3.2 必撞：`era2_entry` 的前置

`era2_entry` 目前前置是 `j_all_a` / `j_void_b2` / `j_top`（时代Ⅰ 的三个收束点）。
多方块是时代Ⅱ 的**开始节点**，按 D10 应该在 `era2_entry` **之后**，不冲突。
但如果你要改动 `era2_entry` 本身，我们就会撞同一个文件。

### 3.3 不撞（可以放心并行）

- 我的 `upgrade/layout/`（`TreeLayout.java` + 测试）
- `client/UpgradeTreeScreen.java`（布局/连线/缩放）
- `gen_tree.py` / `check_tree.py` / `measure_tree.py` / `diag_*.py` / `render_layout.py`

---

## 4. 我这条线停在哪（如果要接着做，从这继续）

### 4.1 已经完成且验证过的

| 阶段 | 内容 | 状态 |
|---|---|---|
| Phase 0 | R1/R2/R3 三个回归修复 | ✅ |
| Phase 1 | `MULTIPLY_RAW` 合并规则 | ✅ |
| Phase 2 | 吞吐三维分解（基数/比例/间隔） | ✅ |
| Phase 3 | 一次性购买，退役 `max_level` | ✅ |
| Phase 4 | 槽位容量 + 位打包（32 节点/int） | ✅ |
| Phase 5 | 分层 DAG 布局 + 长边隐藏 + 动态缩放 | ✅ |
| 数据重组 | 142 节点 / 16 层 / 跨层边 8.9% | ✅ |

**测试 441 项全绿**（含 Mekanism 隔离检查），`build` 通过。

### 4.2 未完成：交叉消解（我停在这里）

**当前状态**：16 层、142 节点、包围盒 818×678（1.21:1）、适配缩放 0.366x、**33 条交叉**。

**已经用实验证明的事实**（不要重做这些）：

| 实验 | 结论 |
|---|---|
| B 汇合点横向滑动 | **0 改善** → 单点位置不是瓶颈 |
| C 全 x 自由优化（25 候选 × 30 轮） | **0 改善** → PAVA 坐标已是给定顺序下的最优 |
| D 退火改层内顺序（8 重启 × 8000 迭代） | **33 → 26**，改善 7 条 |
| E 成组改拓扑 | **33 → 19**（E8 组合） |
| A 逐条删边 | **16 减 / 7 无关 / 26 增** → 逐边贪心行不通 |

**关键结论**：交叉分两类，`20/33` 含多前置汇合节点，`13/33` 是纯普通边。
- 纯普通边那 13 条 → **布局算法问题**（退火能吃掉 7 条）
- 汇合那 20 条 → 部分拓扑问题，但**不能逐条删**（实验 A 证明删一条可能让另 26 条变多）

**下一步该做的（按优先级）**：
1. 把 `TreeLayout` 的贪心相邻换位换成退火（零风险，不动 JSON，预期 33→26）
2. 修 `e2_parallel` 的重心吸附（它的前置在 x=−210，自己被排到 x=−0.3，横拉 5.2 个 lane，独自贡献 5 条交叉）
3. **成组**重设计拓扑：`j_void_b2` / `j_top` / `j_ratio_fast` / `j_cap_eff` 是脚本产物（删掉收益高、设计意义低），`j_thr_con` / `j_out_void` 是设计上有意义的（保留），`era2_entry` 出度 8 要归并

**不要做的事**：
- 不要为了让连线好看改前置的真值
- 不要插入纯装饰性的中转节点
- 不要承诺零交叉（DAG 做不到）

### 4.3 复现工具（都在项目根目录）

| 脚本 | 用途 |
|---|---|
| `gen_tree.py` | 生成 142 个节点 JSON（**注意：会清空目录**）|
| `check_tree.py` | 校验器规则自查，必须 `错误=0 警告=0` |
| `measure_tree.py` | 数据质量指标（跨层边比例、层分布、S(v)）|
| `diag_crossings.py` | **布局复刻，已校验与 Java 逐坐标一致（偏差 0.0）**；可查交叉明细、S(v) |
| `diag_sensitivity.py` | 四个实验 A/B/C/D/E（`python diag_sensitivity.py B`）|
| `render_layout.py` | 渲染预览图（读 `layout_dump.json`，**Y 轴不取负，与 `toScreenY` 一致**）|

导出真实布局数据：
```
gradlew.bat test --tests "*LayoutDump*" -Dvoidcore.dumpLayout=true [-Dvoidcore.dumpEra=1]
```
`-Dvoidcore.dumpEra=1` 可只导出时代Ⅰ（时代Ⅱ 会撑高包围盒，单独验收时代Ⅰ 时用）。

---

## 5. 三条硬约束（踩过坑的，别重犯）

1. **`test` 源集零 Minecraft 依赖**（JUnit + 纯 JDK）。任何要测的类必须能脱离 MC 编译 —— `TreeLayout`、`BitPacking` 就是因此抽出来的。想测 MC 类，抽纯逻辑部分出来。
2. **`file.encoding=GBK`** 在 `gradle.properties` 里，**不要改**。中文源文件按 GBK 读。
3. **线格式必须字节一致**。`UpgradeNodeCodec` / `UpgradeTreeSyncPayload` 的布局改一处，两端必须同步 —— 曾因不一致崩过（VarInt too big，M2-045）。

---

## 6. 我建议的开工顺序（多方块）

1. **先定「多个核心共存时终端绑哪个」**（见 §2.4），否则多方块接入后 GUI 会绑错核心
2. 读 `docs/design/UPGRADE_TREE_GRAPH_DESIGN.md:484` 的 `structure_formed` 设计（**文档有、代码无**，要自己实现条件求值并接进 `UpgradeUnlockEvaluator`）
3. 定多方块的结构规格（几×几×几、需要哪些模块方块）
4. 在 `gen_tree.py` 或独立脚本里加机制节点（`mb_*` 前缀，见 §3.1），同步加 `NodeIds` 常量
5. 实现结构检测 + `structure_formed` 条件求值
6. 实现 `ModifierCollector` 的 `module:<id>` 通道（目前只有注释）

---

## 7. 可以直接问我的

我在这个会话里还在。卡住的话可以问我：
- 升级树的节点数据怎么生成/校验
- 布局算法的具体行为
- 交叉实验的数据
- 任何 Phase 0–5 的历史决策原因

**但请不要让我改多方块的代码** —— 我这条线已经停了，避免两边同时改同一个文件。
