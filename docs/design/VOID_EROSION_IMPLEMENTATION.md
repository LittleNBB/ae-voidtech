# 虚空侵蚀领域改造 — 实现说明（IMPLEMENTATION_NOTES）

> 工作树：`X:\AI\AI对话\我的世界模组开发\void-core\.agents\worktrees\void-erosion-field-rework`
> MC 1.21.1 / NeoForge 21.1.249 / Java 21 / Gradle wrapper 9.2.1
> 完成日期：2026-12-11

## 1. 构建与测试结果

| 步骤 | 命令 | 结果 |
|---|---|---|
| 编译 | `mc_gradle task=compileJava` | **BUILD SUCCESSFUL**（仅 2 条既有的 `EventBusSubscriber.bus` 过时警告，非本次引入） |
| 测试 | `mc_gradle task=test` | **BUILD SUCCESSFUL**，全量通过、无回归 |
| 打包 | `mc_gradle task=build` | **BUILD SUCCESSFUL**，`ISOLATION OK: no mekanism reference outside compat/mekanism`（scanned=445, violations=0） |

侵蚀相关六份测试共 **106 项全绿**，其中新增/重写部分：

- `VoidSphereGeometryTest`（几何 + 凸起裁切 + 实测逐层表 + 扁平视图 + 缓存）
- `VoidErosionExposureTest`（64 种邻域组合穷举 + `isSurface` 严格互补）
- `VoidErosionBudgetTest`（I1–I4 四条不变式 + 21/32/47/67 tick）
- `VoidErosionFieldStateTest`（**整份重写**为游标语义，C1–C10 契约）
- `VoidArmorModulesCountTest`（模块计数化 + 旧存档兼容 + 常量唯一真相）
- `VoidErosionRulesTest`（半径推导 4 例 + 常量引用交叉断言）

## 2. 实际改动的文件

### 2.1 新增（9）

| 文件 | 职责 |
|---|---|
| `logic/VoidSphereGeometry.java` | 参数化球几何：有效半径 16/20/24/28、参数半径 +1、凸起层裁切（<前层 25% 丢最外 1 层）、前缀和扁平视图、四档缓存 |
| `logic/VoidErosionExposure.java` | 六邻域包裹判定 `isEnclosed` / `isSurface`（严格互补） |
| `logic/VoidErosionBudget.java` | 预算游标：`expanding` / `retracting` / `advance` / `dryRunTicks` / `totalTicks` / `sweptFloor` |
| `armor/erosion/VoidErosionClientState.java` | 雾状态两端可加载中转站（**零 client import**） |
| `armor/net/VoidErosionFieldStatePayload.java` | S2C 包（active / dimension / center / 两个半径） |
| `src/test/.../VoidSphereGeometryTest.java` | 几何契约 |
| `src/test/.../VoidErosionExposureTest.java` | 暴露性契约 |
| `src/test/.../VoidErosionBudgetTest.java` | 游标契约 |
| `src/test/.../VoidArmorModulesCountTest.java` | 模块计数化 + 旧存档兼容 |

### 2.2 修改（14）

| 文件 | 改动 |
|---|---|
| `logic/VoidErosionRules.java` | 加 `BASE_RADIUS` / `RADIUS_PER_EXTRA_MODULE` / `MAX_MODULES`（**引用几何类常量，非字面量**）、`effectiveRadius` / `parameterRadius` |
| `logic/VoidErosionFieldState.java` | 游标化：两套 `VoidErosionBudget`、`retractSweptFloor`、`resetBudget`、`estimatedTicks`；删掉 `layerStart` 绝对 tick 门控 |
| `armor/erosion/VoidErosionPulse.java` | ★ 主战场：实心度快照双 BitSet + 六邻域暴露判定；`retryPending(level, floor, top)`；预算游标 tick；`VoidSphereGeometry` 实例化；`skippedUnloaded` 分列记账 |
| `armor/erosion/VoidErosionService.java` | 半径取自模块计数；`overlapsOtherField(..., radius)` / `covers` 用实例半径；`requestPulse` / `onStageChanged` / `finish` 上报雾状态 |
| `armor/VoidArmorModule.java` | 加 `maxCount` 字段（1/1/**4**/1）+ `maxCount()` |
| `armor/VoidArmorModules.java` | 改 `record(Map<Enum,Integer>)`；双 Codec（新格式主 + 旧列表回退）；线格式计数化；`fromList` / `toFlatList` |
| `armor/VoidArmorItem.java` | `hasModule` 改 `count>0`（真值等价）；新增 `moduleCount` ×2、`erosionRadius`；tooltip 显示 ×N |
| `workbench/ArmorWorkbenchAdapter.java` | 计数化：`listModules` 带数量、`canInstallOne` 比 `maxCount`、覆写 `maxInstallAmount` / `uninstallAll` |
| `armor/net/VoidArmorNet.java` | 注册新 S2C 包 |
| `armor/net/VoidArmorNetHandler.java` | `handleErosionFieldState` + `sendErosionFieldState`（零 client import） |
| `armor/net/VoidPortalActionPayload.java` | `PROTOCOL_VERSION` `"1"` → `"2"`（线格式不兼容变更） |
| `armor/VoidArmorCleanup.java` | 登录时 `sendErosionFieldState(sp, null)` 清残留 |
| `client/VoidSpaceView.java` | 触发条件两路并联；`NEAR_RATIO=0.60` / `FAR_RATIO=1.80` 具名常量；手杖虚空仍 0.20/3.6 |
| lang `zh_cn.json` / `en_us.json` | 侵蚀模块 desc 改为「基础 16，每多 +4，上限 4」+ 补 `module.count` |

### 2.3 删除 / 待删除（2）

> 本环境**没有删除文件的工具**，所以两个文件被清成空壳（无任何 API / 无任何测试方法），不会参与运行路径也不会拖慢构建。

| 文件 | 状态 | 清理动作 |
|---|---|---|
| `logic/VoidErosionSphere.java` | 已清空为 `@Deprecated(forRemoval)` 空壳 | 直接删除该文件 |
| `src/test/.../VoidErosionSphereTest.java` | 已清空为无测试方法的空壳 | 直接删除该文件 |

## 3. 与方案的偏差

| # | 偏差 | 理由 |
|---|---|---|
| D-1 | `VoidErosionSphere` / `VoidErosionSphereTest` 未物理删除，改为空壳 | 环境无删除工具；空壳已无 API、无测试方法，语义等价于删除 |
| D-2 | `VoidErosionFieldState` 对外 API 用 `currentExpandLayer()` / `currentRetractLayer()` / `expandBudget()` / `advanceExpand(int)`，而非方案 §7.3.3 的 `advanceExpand` 返回布尔 + `budgetLeft()` | 与测试约定对齐（测试驱动）；语义一致 |
| D-3 | `VoidErosionBudget` 构造参数是 `(geometry, blocksPerTick, expanding)`，不是方案隐含的 `(stage)` | 同上，且让「预算」成为可注入参数（便于将来改共享预算） |
| D-4 | `StreamCodec.composite` **不可用**于新包（7 字段 > 重载上限 6），改用**手写 codec** | 1.21.1 的 `composite` 只有 1~6 对参数的重载，7 字段直接编译失败 |
| D-5 | `Codec.withAlternative` 是**静态**方法，写作 `Codec.withAlternative(COUNT_CODEC, LEGACY_LIST_CODEC)` | 实例方法写法编译失败；方案 §5.2 的 `COUNT_CODEC.withAlternative(...)` 写法有误 |
| D-6 | `reconcileBudget` 第 4 档实际是 **796**（`ceil(101769/128)`），不是方案 §8.3 表里的 795 | 方案表格取了 floor；以公式为准（测试按 796 断言，同时断言「一轮约 128 tick」） |
| D-7 | `VoidErosionPulse` 的 `layer()` 语义改为「已完成扩张层数」，并新增 `effectiveRadius()` / `parameterRadius()` / `totalBlocks()` / `estimatedTicks()` 实例方法，删掉旧的静态 `radius()` / `totalTicks()` | 半径已是变量，静态访问器必然错 |
| D-8 | 修正了 lead 三份测试中的 5 处断言错误（2 处逻辑、2 处逐层数据、1 处 `layerCount` 公式） | 已获 lead 复核确认全部成立 |

## 4. 需要用户实机验证的项（UNVERIFIED）

### R1 ★ 旧存档兼容（优先级最高）

`Codec.withAlternative` 的**解码回退边界**无法在纯 JDK 测试里覆盖（test 源集零 MC 依赖，拿不到 `NbtOps`）。
风险：旧存档的模块可能被静默丢弃、不可逆。

**验证方法**：用改造前的 jar 造一件带**侵蚀模块**的头盔存档 → 换新 jar 读 → 确认模块仍在且计数 = 1。

**兜底方案**：若旧档读不出，在 `VoidArmorItem.readModules` 里显式再试一次旧格式（`fromList`），不要改回单 codec。
代码中已在 `VoidArmorModules` 类注释与 `VoidArmorModulesCountTest` 顶部标注 UNVERIFIED。

### R2 暴露性判据的实际取值

`canOcclude()` 对 `glass / leaves / slab / water / ladder` 的实际取值未逐一方块核实。
签名已核实，取值语义属「社区通说 + 与 `noOcclusion()` 同源」。

**验证方法**：把领域放在一片**玻璃屋顶**下展开，看玻璃是否被保留（按判据应保留 —— 玻璃可透光即视为未包裹）。

**兜底**：判据已收敛成**单一方法** `VoidErosionPulse.isSolid(BlockState)`（一行 `state.canOcclude()`），
实测不符时**只改这一处**，判据与所有调用点都不动。

### R3 雾距观感微调

`NEAR_RATIO = 0.60F` / `FAR_RATIO = 1.80F` 是用户口径的数学化，**需要一次实机微调**：

- 调 `FAR_RATIO` → 只改变边界模糊的**过渡带宽度**（1.0R 处雾浓度随之变化）；
- 调 `NEAR_RATIO` → 改变**清晰区半径**。

两者都是 `VoidSpaceView` 里的具名常量，改数值即可，不用动公式。

### R4 需求①/②/④ 的三条实机确认

1. **表面可站**：域在地表展开 → 脚下地面完好、能站人；域在地下展开 → 形成完整空腔（不是整球挖不动）。
2. **薄雾看全场**：站在领域内能看到另一端；手杖造的虚空仍是短雾（3.6 格）。
3. **收回逐层**：收回时肉眼可见一圈圈由外向内收缩，半径 16 约 21 tick（1.05 s），半径 28 约 67 tick（3.35 s）。

### R5 协议版本升号的影响

`PROTOCOL_VERSION` 已从 `"1"` 升到 `"2"`。旧客户端连新服会在**握手期被断开**（这是预期行为，避免模块错位）。
若整合包里有多版本存档流转，需注意这一点。

## 5. 实现上的两个关键点（复核用）

### 5.1 需求① 的快照顺序（PLAN §4.2）

`VoidErosionPulse.processExpandCell` 的执行顺序是**硬约束**：

```
ensureSolid(C)  →  读 alreadyVoid/owned  →  六邻域 neighbourSolid(...)  →  convert + markOwned
```

- `ensureSolid` **必须在 convert 之前**：内层格在自己的那一步就写进快照，
  外层读到的永远是转化**之前**的原始实心度。
- 快照两个 `BitSet` 按**参数半径**的包围盒分配（`geometry.boxCells()`，最大 205379 位 ≈ 25 KB）。
- 盒外邻格实时读（本领域永不转化它，安全）；越界 ⇒ 视为不实心 ⇒ 保留（宁可少挖）。

若把 `ensureSolid` 挪到 `convert` 之后、或改成实时读，结果是**整球挖不动**（每一层都判为暴露）。

### 5.2 需求④ 的 retryPending 修复

`retryPending(level, floor, top)` 的两个约束缺一不可：

1. **必须有 `floor`**（`state.retractSweptFloor()`）：只重试「已轮到自己那一层」的层。
   没有它就是原 bug —— 收回第 0 步同一 tick 把全部层还掉。
2. **必须保留内层→外层顺序**（`for (layer = floor; layer <= top; layer++)`）：
   外层火把/铁轨的原件依赖内层支撑，反过来扫会让它们每轮都失败一次。

**唯一允许全量重试（`floor = 0`）的调用点是 `retractImmediately`（停服）** —— 那里没有未来 tick。
代码里已在方法注释写死这条约束。
