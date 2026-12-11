# 虚空侵蚀领域改造方案（PLAN-EROSION）

> 目标项目：`X:\AI\AI对话\我的世界模组开发\void-core\.agents\worktrees\void-erosion-field-rework`
> MC 1.21.1 / NeoForge 21.1.249 / Java 21 / Gradle wrapper 9.2.1
> 勘察日期：2026-12-11　｜　基线：`mc_gradle compileJava` **BUILD SUCCESSFUL**（17s），
> 三个侵蚀测试共 **53 项全部 PASSED**。
>
> 本文件是本轮唯一交付物。**不修改任何源码**，实现由 B/C 阶段执行。

---

## 0. 目标与验收标准

头盔「虚空侵蚀领域」从「半径 8 固定球、雾锁死 3.6 格、收回瞬间消失」升级为
「可堆叠到半径 28、表面可站立、薄雾可见全场、逐层可见收敛」。

| # | 需求 | 验收标准（可判定） |
|---|---|---|
| ① | 表面可站立 | 球在地表时，原地表层方块 0 格被转化；球在地下时，最外圈外侧是石头 → 正常转化，形成完整空腔 |
| ② | 薄雾看全场 | 站在领域内，`farPlaneDistance ≥ 有效半径 + 8`，能看到领域另一端；手杖虚空仍旧短雾 |
| ③ | 半径 + 堆叠 | 侵蚀模块 1/2/3/4 个 → 有效半径 16/20/24/28；旧存档读成计数 1 |
| ④ | 收回逐层 | 收回期间每 tick 至多塌一层，全程 ≥ 21 tick（半径 16），肉眼可见由外向内收缩 |
| ⑤ | 去顶点凸起 | 最外层凸起层被裁掉；有效半径按裁后重定为 16/20/24/28 |
| ⑥ | 性能动态负载 | 内层 1 tick 一层；外层按 2000/tick 预算摊平；每 tick 至多推进一层 |

---

## 1. 平台与版本决策

**维持现状，不换线。** 依据：

- `build.gradle` 用 `net.neoforged.moddev` 2.0.144，元数据是 `META-INF/neoforge.mods.toml`，
  `java.toolchain.languageVersion = 21`，`gradle.properties` 里 `minecraft_version=1.21.1` /
  `neo_version=21.1.249`。落在「Modern 1.20.5–1.21.x：JDK 21 / NeoForge / neoforge.mods.toml」这条线。
- JDK 由 foojay toolchain 自动供给（`org.gradle.java.installations.paths` 已指向 jdk-21.0.13.1+2），
  不需要手工管理 `JAVA_HOME`。
- 本次改造**不新增任何依赖**，不动 `compileOnly` 的 AE2 / Mekanism。

> 结论：**NeoForge 1.21.1，Java 21，Gradle wrapper 9.2.1，零新依赖。**
> 但 `VoidArmorModules` 的**线格式与存档格式会变**（见 §5.1），需升协议版本。

---

## 2. 关键源码事实（全部已读，作为设计前提）

| 文件 | 事实 |
|---|---|
| `VoidErosionSphere` | 全静态常量 `RADIUS=8`、`TICKS_PER_LAYER=2`、`LAYER_COUNT=9`、`TOTAL_TICKS=16`；静态块预计算全部 2109 个偏移；层号 `floor(sqrt(d²))` |
| `VoidErosionFieldState` | 时间表靠 `layerStart(r)=2r` 的**绝对 tick 门控**；`ownership` 是 `BitSet(BOX_CELLS)`；`nextExpandLayer` / `nextRetractStep` 两个游标 |
| `VoidErosionPulse` | `tickExpand` 严格只处理当前层（**正确**）；`tickRetract` 每 tick **无条件**调 `retryPending`（**bug 源**） |
| `VoidTerrain` | `convert` 拒绝「有 BLOCK_ENTITY / 标签免疫 / `destroySpeed<0`」；`loadedChunk` 用 `getChunkNow`，**绝不加载区块**——保留 |
| `VoidSpaceView` | fog 远端硬编码 `paleMist ? 4.5F : 3.6F`；触发条件是 `camera` 所在格是 `void_space` |
| `VoidArmorModules` | `record(List<VoidArmorModule>)`，`CODEC` = `listOf()`，线格式 = `VarInt 数量 + 每项 VarInt ordinal` |
| `VoidWandPlugins` | `record(Map<Enum,Integer>)` + `maxCount` 夹取——**本次样板** |
| `ArmorWorkbenchAdapter` | 只实现 `listModules/canInstallOne/installOne/uninstallOne`，**未覆写** `maxInstallAmount`/`uninstallAll` |

---

## 3. 需求 ⑤ 几何：实测数据与判据

### 3.1 数据来源与独立验算

`GEOMETRY_DATA.md` 的逐层表已由我用 **OEIS A000605**（`Number of points of norm <= n in cubic lattice`）
逐行交叉验算，全部吻合：

```
A000605: a(16)=17077  a(17)=20479  a(20)=33401  a(21)=38911
         a(24)=57777  a(25)=65267  a(28)=91965  a(29)=101943
```

- R=17：全 20479 − 裁掉层 17（102 格）= **20377** ✅
- R=21：38911 − 270 = **38641** ✅
- R=25：65267 − 150 = **65117** ✅
- R=29：101943 − 174 = **101769** ✅

同时验算现有实现：R=8 → `a(8)=2109`，逐层 `{1,26,66,158,234,410,470,738,6}` 与
`VoidErosionSphereTest.blockCounts` 的期望值**逐位一致**。这说明本方案与现行几何口径同源，
不存在「换了一套算法」的风险。

**发现一处需修正：** `GEOMETRY_DATA.md §5` 的「总 tick 估算 ~19/~23/~28/~33」只计入了
「最外层摊成多 tick」，忽略了**次外层到层 12 也有格数 > 2000 的层**。按该文件自己的逐层表
与 2000 预算重算，真实值见 §7.4（21/32/47/67）。本文以重算值为准。

### 3.2 凸起判据

> **判据（采纳 GEOMETRY_DATA 的建议，并加两条护栏）**
> 从最外层向内检查：若 `layerSize(r) < 0.25 * layerSize(r-1)`，判 `r` 为凸起层，整层丢弃。
> **最多只丢最外 1 层**；丢弃后有效半径 = `r - 1`。

**为什么不会误伤内层（三条独立论证）：**

1. **单调性**：内层格数逐层递增。实测相邻比最小值为 `9710/9858` 一侧的倒数——
   即 `layerSize(r)/layerSize(r-1)` 在内层恒 **> 1.0**，离 0.25 的阈值有 4 倍以上余量。
2. **断崖位置固定**：断崖只在**最外一层**出现。四个半径的实测占比：
   `R=17 → 102/3306 = 3.1%`、`R=21 → 5.1%`、`R=25 → 2.0%`、`R=29 → 1.8%`
   ——最高 5.1%，与 25% 阈值之间有 **5 倍余量**。
3. **硬性上限 `最多丢 1 层`**：即使将来某个半径出现「连续两层都小」的病态几何，
   也不可能把完整壳吃掉——判据退化为「只去尖刺」，不会改变球体形状。

### 3.3 最终几何表（实现与测试的唯一真相）

| 侵蚀模块数 | 目标有效半径 | 参数半径 | 裁掉的凸起层 | 裁后球内总格 | 包围盒边长 | 盒格数 | 归属位图 |
|---|---|---|---|---|---|---|---|
| 1 | **16** | 17 | 102 | **20377** | 35 | 42875 | 5.2 KB |
| 2 | **20** | 21 | 270 | **38641** | 43 | 79507 | 9.7 KB |
| 3 | **24** | 25 | 150 | **65117** | 51 | 132651 | 16.2 KB |
| 4 | **28** | 29 | 174 | **101769** | 59 | 205379 | 25.1 KB |

逐层明细（供测试逐项断言，已含裁后）：

```
R=17 → 保留层 0..16，合计 20377
1, 26, 66, 158, 234, 410, 470, 738, 866, 1170, 1358, 1626, 1970, 2366, 2538, 3074, 3306

R=21 → 保留层 0..20，合计 38641
（上行 0..16 同）+ 3926, 4242, 4826, 5270

R=25 → 保留层 0..24，合计 65117
（上行 0..20 同）+ 5754, 6338, 7014, 7370

R=29 → 保留层 0..28，合计 101769
（上行 0..24 同）+ 8330, 8754, 9710, 9858
```

公式：`有效半径 = 16 + 4 × (count − 1)`，`参数半径 = 有效半径 + 1`。

---

## 4. 需求 ① 表面可站立：暴露性判定

### 4.1 API 取舍（已核实签名）

来源：**NeoForge 1.21.1 Javadoc**，`net.minecraft.world.level.block.state.BlockBehaviour.BlockStateBase`
（<https://lexxie.dev/neoforge/1.21.1/net/minecraft/world/level/block/state/BlockBehaviour.BlockStateBase.html>，核对日期 2026-12-11）：

| 方法 | 签名 | 取用 |
|---|---|---|
| `canOcclude()` | `boolean canOcclude()` | ✅ **主判据** |
| `isSolidRender(BlockGetter, BlockPos)` | `boolean isSolidRender(BlockGetter level, BlockPos pos)` | ❌ |
| `isFaceSturdy` | `boolean isFaceSturdy(BlockGetter level, BlockPos pos, Direction direction)`<br>`boolean isFaceSturdy(BlockGetter level, BlockPos pos, Direction face, SupportType supportType)` | ⚠️ 备选 |
| `isCollisionShapeFullBlock(BlockGetter, BlockPos)` | `boolean isCollisionShapeFullBlock(BlockGetter level, BlockPos pos)` | ⚠️ 备选 |
| `isSuffocating` / `isViewBlocking` | `boolean isSuffocating(BlockGetter, BlockPos)` / `boolean isViewBlocking(BlockGetter, BlockPos)` | ❌ |

`SupportType` 常量已核实为 `CENTER` / `FULL` / `RIGID`（同站 `net.minecraft.world.level.block.SupportType`）。

**选 `canOcclude()` 的理由：**

- 它是 `BlockStateBase` 的 `private final boolean` **字段缓存**（javadoc 字段表已列出 `canOcclude`），
  由 `BlockBehaviour.Properties` 期算好，**零世界查询、零形状计算**。而 `isSolidRender` / `isFaceSturdy` /
  `isCollisionShapeFullBlock` 都要传 `BlockGetter` + `BlockPos` 做形状求值，在半径 28 的近 10 万格遍历里
  是数量级的差别。
- 语义正好是「这一格是否会挡住相邻格」——即本需求要的「包裹」。石头/泥土/深板岩 `true`；
  空气/水/火把/活板门 `false`；玻璃因 `noOcclusion()` 为 `false`（**可透光即视为未包裹**，
  这是符合直觉的：玻璃后的方块看得见，不该被挖掉）。

> ⚠️ **UNVERIFIED（需 D 实机抽验一次）**：`canOcclude()` 对我们关心的几个边界方块
> （`glass` / `leaves` / `slab` / `water` / `ladder`）的实际取值。签名已核实，取值语义属
> 「社区通说 + 与 `noOcclusion()` 同源」，未逐一方块验证。验法：领域放在一片玻璃屋顶下，
> 看玻璃是否被保留。**这不阻塞实现**——判据是纯函数，实测不符只改一个 `Predicate` 实现。

`SupportType.FULL` 与三参 `isFaceSturdy` 的**精确内部差异未核实**，因此不采用；
若将来要「按面精度」判定，必须先 `javap` 反编译确认，不得凭记忆接入。

### 4.2 ★ 致命顺序问题（本需求最关键的实现约束）

如果把「暴露性」直接对着**当前世界状态**判，会踩一个必然发生的死锁：

> 扩张是内→外。处理层 3 时，它的内邻（层 2）**已经被我们转成 `void_space`**，
> 而 `void_space` 的 `canOcclude()` 为 `false` → 层 3 的每一格都「有一个面暴露」
> → 整层保留 → **球永远挖不出东西**。

**解法：原始实心度快照（memoized original-solidity）。**

维护两个 `BitSet(boxCells)`：

- `solidKnown` —— 该格的原始实心度是否已读；
- `solidValue` —— 原始实心度。

规则：**任何格在被转化之前，先把它的实心度写进快照**，此后永不重读。

```
处理格 C：
  ensureSolid(C)                  // 未读则读 1 次，写入快照
  for dir in 6方向:
      n = C + dir
      if n 在包围盒内:
          ensureSolid(n)          // 同样只读原始值；内层格早在自己那一步已写入
          s[dir] = solidValue(n)
      else:
          s[dir] = 实时读(n)       // 盒外格本领域永不转化，实时读安全
  if (全 6 向为 true) → convert(C) + markOwned(C)
  else                → 保留（表面/墙面/天花板）
```

**为什么正确**：内层格在自己的 tick 里已 `ensureSolid` 过才转化，所以外层读到的永远是
转化**之前**的原始值。顺序不变量成立。

**为什么便宜**：每格只在「首次被自己或邻格看到」时读一次，均摊 ≈ 1.0–1.2 次
`getBlockState` / 格；不是 7 次。R=29 全程约 11 万次读取，摊到 67 tick 里每 tick ~1700 次，
远低于预算上限。

### 4.3 未加载区块的保守策略

`VoidTerrain.loadedChunk` 用 `getChunkNow`，未加载返回 `null`（**绝不强制加载**，保留）。
本方案的邻近读取同样：**读不到 ⇒ 视为「不实心」⇒ 该格保留**。

方向正确性：宁可少挖（保留），不可多挖（转化）。这与需求 ① 的安全方向一致，
也避免了「边缘区块未加载 → 邻格被误判为实心 → 挖穿边界面」的惨剧。

### 4.4 判据落点

- 纯逻辑：新增 `logic/VoidErosionExposure.java`
  ```java
  /** 六邻域全为实心才算「被包裹」。 */
  public static boolean isEnclosed(boolean nx, boolean px, boolean ny,
                                   boolean py, boolean nz, boolean pz)
  ```
  写成 6 个 `boolean` 而不是数组/枚举，是为了让 JUnit 直接穷举 64 种组合，且调用点零分配。
- MC 侧：`VoidErosionPulse` 持 `BitSet solidKnown/solidValue`，负责实际读取。

---

## 5. 需求 ③ 半径 + 侵蚀模块可堆叠

### 5.1 数据格式：字符串列表 → 按名计数映射

参照 `VoidWandPlugins`（`Map<Enum,Integer>` + 枚举 `maxCount` + 紧凑构造器夹取）。

**`VoidArmorModule` 增加字段 `maxCount`：**

| 枚举 | `maxCount` | 槽位 |
|---|---|---|
| `PORTAL` | 1 | CHEST |
| `PHASE` | 1 | CHEST |
| `EROSION` | **4** | HEAD |
| `SIPHON` | 1 | HEAD |

枚举**只加字段不加方法**（保持「枚举不放行为」的既有纪律）。`ordinal()` 不变 ⇒ **线格式序号不变**。

**`VoidArmorModules` 改型：**

```java
public record VoidArmorModules(Map<VoidArmorModule, Integer> counts) {
    public static final VoidArmorModules EMPTY = new VoidArmorModules(Map.of());
    public int count(VoidArmorModule m);              // 0 表示没装
    public boolean contains(VoidArmorModule m);       // count(m) > 0
    public VoidArmorModules with(VoidArmorModule m);  // +1（夹到 maxCount）
    public VoidArmorModules without(VoidArmorModule m);      // −1
    public VoidArmorModules withoutAll(VoidArmorModule m);   // 清零
    public int size();                                // 种类数（不是总颗数）
    public int totalCount();                          // 总颗数（tooltip 用）
}
```

紧凑构造器：丢 `null` 键、把值夹到 `[0, maxCount]`、丢掉 0 ——**与 `VoidWandPlugins` 逐条同构**。

### 5.2 ★ 旧存档兼容（必须，改动会静默丢模块）

旧持久化形态是 **`ListTag`（字符串数组）**，新形态是 **`CompoundTag`（名→数量）**。
两者在同一个 `DynamicOps`（NBT）树里可以靠「解码失败即回退」区分。

```java
// 新格式
private static final Codec<VoidArmorModules> COUNT_CODEC =
        Codec.unboundedMap(VoidArmorModule.CODEC, Codec.INT)
             .xmap(VoidArmorModules::new, VoidArmorModules::counts);

// 旧格式（只读不写）：字符串列表，每项自动视为计数 1
private static final Codec<VoidArmorModules> LEGACY_LIST_CODEC =
        VoidArmorModule.CODEC.listOf()
             .xmap(list -> {
                 EnumMap<VoidArmorModule,Integer> m = new EnumMap<>(VoidArmorModule.class);
                 for (VoidArmorModule module : list) {
                     if (module != null) m.merge(module, 1, Integer::sum);
                 }
                 return new VoidArmorModules(m);
             }, VoidArmorModules::flatList);

public static final Codec<VoidArmorModules> CODEC =
        COUNT_CODEC.withAlternative(LEGACY_LIST_CODEC);
```

- **编码永远走 `COUNT_CODEC`**（`withAlternative` 的编码侧只用主 codec），所以新存档一律是新格式。
- **解码先试新格式，失败回退旧格式**，旧的 `ListTag` 自动读成计数 1。
- `withAlternative` 存在于 `com.mojang.serialization.Codec`：
  NeoForge 1.20.5 迁移 Primer 明确列为 `withAlternative -> Codec#withAlternative`
  （<https://github.com/neoforged/.github/blob/main/primers/1.20.5/index.md>，核对日期 2026-12-11）。
  1.21.1 晚于 1.20.5，该方法可用。
  ⚠️ **UNVERIFIED**：「解码失败回退」的精确边界（例如部分成功算不算失败）。
  必须由 **`VoidArmorModulesCountTest` 用纯 JDK + NBT 直接断言**覆盖，见 §9。

**线格式（`STREAM_CODEC`）** 同步改成 `VarInt 数量 + 每项 (VarInt ordinal, VarInt 计数)`，
与 `VoidWandPlugins.STREAM_CODEC` 同构；解码时 `count > values().length` 抛 `DecoderException`。

> ⚠️ **这是不兼容的线格式变更**。`VOID_ARMOR_MODULES` 组件的 `networkSynchronized` 用的就是
> 它，旧客户端会按旧格式解析新数据 → 模块错位。
> **决策：`VoidPortalActionPayload.PROTOCOL_VERSION` 从 `"1"` 升到 `"2"`**（`VoidArmorNet`
> 的 registrar 取自这个常量，是唯一真源），让版本不一致的连接在握手期被 NeoForge 断开。
> 见 §11 遗留问题 R4。

### 5.3 `VoidArmorItem`：布尔语义保持不变

> 明确约束：`isModuleActive` 被 **9 处**调用（`VoidErosionService` ×2、`VoidArmorService`、
> `VoidArmorCleanup` ×3、`VoidPhaseService` ×2、`VoidPortalService` ×4、`VoidArmorWirelessLink`），
> **一律不改签名、不改语义**。

```java
public static boolean isModuleActive(Player player, VoidArmorModule module) {
    return module != null && isFullSet(player)
            && hasModule(player.getItemBySlot(module.slot()), module);
}
public static boolean hasModule(ItemStack stack, VoidArmorModule module) {
    return readModules(stack).count(module) > 0;   // ← 唯一改动：contains → count>0
}
```
`count(module) > 0` 与旧 `contains(module)` **真值完全等价**，全部调用点行为不变。

**新增读取数量的方法（侵蚀专用）：**

```java
/** 该玩家身上某模块的生效颗数（不齐套或未装返回 0）。 */
public static int moduleCount(Player player, VoidArmorModule module);
/** 玩家身上/物品上某模块的颗数（不看齐套）。 */
public static int moduleCount(ItemStack stack, VoidArmorModule module);
```

**新增半径推导（唯一真源，放 `VoidArmorModule` 还是 `VoidArmorItem`？）**
→ 放 `logic/VoidErosionRules`（纯 JDK、可单测、MC 侧只做转发）：

```java
public static final int BASE_RADIUS = 16;
public static final int RADIUS_PER_EXTRA_MODULE = 4;
public static final int MAX_MODULES = 4;

/** 有效半径：16 + 4×(count−1)，count 夹到 [1,4]。 */
public static int effectiveRadius(int moduleCount);
/** 参数半径 = 有效半径 + 1（见 §3.3）。 */
public static int parameterRadius(int effectiveRadius);
```

`VoidArmorItem.erosionRadius(Player)` = `VoidErosionRules.effectiveRadius(moduleCount(player, EROSION))`。
冒烟：count=0 → 0（不生效，`requestPulse` 会在 `isModuleActive` 处先拒）。

### 5.4 工作台适配器（照 `WandWorkbenchAdapter` 的形状）

`ArmorWorkbenchAdapter` 补三个覆写：

| 方法 | 装甲新实现 |
|---|---|
| `listModules` | 按枚举序输出 `new ItemStack(module.moduleItem(), count)`（**计数 > 1 的栈**） |
| `canInstallOne` | `accepts(device, m) && count(m) < m.maxCount()` |
| `installOne` | 满了返回 `false`；否则 `with(module)` |
| `uninstallOne` | `count−1`，返回 `createStack()` |
| **`uninstallAll`**（新增覆写） | 清零并返回 `new ItemStack(item, count)` |
| **`maxInstallAmount`**（新增覆写） | `moduleOf(stack).maxCount()`，非模块回 1 |

**模块物品仍是 `stacksTo(1)`**（`VoidArmorModuleItem` 构造器）。`uninstallAll` 返回的
多数量栈由 `VoidComponentWorkbenchMenu.giveToPlayer` 的既有逻辑按 `getMaxStackSize()` 拆开
——**这条路径已经是手杖在用的，无需改动**。

---

## 6. 需求 ② 薄雾：雾距同步

### 6.1 ★ 现有触发条件在需求 ① 之后会失效

`VoidSpaceView.insideVoid()` 判的是「相机所在格是 `void_space`」。
**但需求 ① 要求地表那层保留**——玩家站在领域里通常踩在**保留的地面上**，相机所在格是空气，
`insideVoid` 返回 `false` → **雾根本不会生效**。

**所以触发条件必须改成两路并联：**

```
应加雾 ⟺ (相机所在格是 void_space)                      // 手杖造的虚空（沿用旧判定）
        ∨ (相机坐标落在某个已激活领域的球内)            // 侵蚀领域（新判定，走同步包）
```

### 6.2 包设计（照 `VoidPhaseStatePayload` 的形态）

新增 `armor/net/VoidErosionFieldStatePayload.java`（S2C）：

```java
public record VoidErosionFieldStatePayload(
        boolean active,            // 是否有激活领域（收回中也算，雾要跟着缩）
        ResourceLocation dimension,
        int centerX, int centerY, int centerZ,
        int effectiveRadius,       // 有效半径 16/20/24/28；active=false 时为 0
        int parameterRadius        // 参数半径，供客户端画边界/调试
) implements CustomPacketPayload
```
- `TYPE = voidcore:void_erosion_field_state`，`PROTOCOL_VERSION = "1"`（新包从 1 起）
- `STREAM_CODEC`：`StreamCodec.composite` + `ByteBufCodecs.BOOL` / `.INT` /
  `ResourceLocation.STREAM_CODEC`（与 `VoidPhaseStatePayload` 一样走 `StreamCodec<ByteBuf,...>`，
  不涉及注册表，**不需要 `RegistryFriendlyByteBuf`**）
- 注册：`VoidArmorNet` 的 `playToClient`（与另外两个下行包同一个 registrar）

### 6.3 ★ 专用服务器安全：绝不 import `net.minecraft.client.*`

严格照 `VoidPortalClientMirror` 的三段式：

```
包到达 → VoidArmorNetHandler.handleErosionFieldState(payload, ctx)   // 两端可加载
       → VoidErosionClientState.set(...)                            // 新增，两端可加载，纯数据
       → VoidSpaceView.shortenFog 读它                                // client 包，Dist.CLIENT
```

新增 `armor/erosion/VoidErosionClientState.java`（**零 client import，零 MC 依赖**）：

```java
public final class VoidErosionClientState {
    public record View(ResourceLocation dimension, int cx, int cy, int cz,
                       int effectiveRadius, int parameterRadius) {}
    private static volatile View view;          // null = 没有激活领域

    public static void set(@Nullable View v);
    public static void clear();
    /** 该坐标（在给定维度）是否落在激活领域内。 */
    public static boolean covers(ResourceLocation dimension, int x, int y, int z);
}
```

`handleErosionFieldState` 里**只**出现 `dev.voidcore.armor.erosion.VoidErosionClientState`，
不出现 `VoidSpaceView` / `net.minecraft.client.*`，与 `handlePortalSync` 完全同构。

### 6.4 发送时机（边沿，不刷屏）

| 时机 | 动作 |
|---|---|
| `requestPulse` 成功 | `sendFieldState(sp, pulse)` |
| 阶段切换（`onStageChanged`） | 重发一次（半径不变，但 `active` 语义不变；主要为了客户端重连后对齐） |
| 领域 `finish` / 出队 | `sendFieldState(sp, null)` → 客户端 `clear()` |
| `PlayerLoggedInEvent` | 无条件推一次 `clear()`（清掉上个会话残留，与 `sendPhaseState(sp,false)` 同一个理由） |
| `PlayerLoggedOut` / 死亡 / 换维 | 领域转入收回 → 随阶段切换重发；无需额外分支 |

**只发给所有者本人**（`PacketDistributor.sendToPlayer`）——雾是私人视觉，别人不需要知道你的领域在哪。

### 6.5 雾距公式

`VoidSpaceView.shortenFog`：

```java
float far;
if (fieldCoversCamera) {
    // 薄雾：远端 = 有效半径 + 8 的余量，近端保 0.20 —— 落差大 ⇒ 雾极缓，看得到全场
    far = state.effectiveRadius() + 8.0F;        // 16→24, 20→28, 24→32, 28→36
} else {
    far = paleMist ? 4.5F : 3.6F;                // 手杖虚空：维持原短雾，不动
}
event.setNearPlaneDistance(0.20F);
event.setFarPlaneDistance(far);
event.setFogShape(FogShape.SPHERE);
event.setCanceled(true);
```

**为什么「+8」**：玩家在球心，最远的领域格距离 = 有效半径。`far = R + 8` 让
距离 `R` 处的格还处在雾的 `R/(R+8)` ≈ 67–78% 处，既不是全黑也不是全清 —— 正是「能看清整个领域、
地面方块模糊可见」的形态。近端保持 `0.20F` 不动，避免贴脸时视野被切。

`tintFog`（雾色）**不改**：pale 检测那套语义反转（默认白面用亮雾、pale 包用暗雾）
与半径无关，动了会牵扯材质切换，属于超范围改动。

---

## 7. 需求 ④ + ⑥：收回 bug 修复与预算游标

### 7.1 ★ 需求 ④ 的根因（已定位，与用户判断一致）

`VoidErosionPulse.tickRetract()`（第 383–426 行）结构是：

```
if (layer >= 0) { 处理整层; completeRetractStep(); }   // 只处理"当前一层" —— 正确
retryPending(level);                                    // ★ 每 tick 无条件调用
```

而 `retryPending()`（第 466–492 行）**遍历 `layer = 0 .. LAYER_COUNT-1` 的全部层**，
还原每一个 `owns()` 为真的格。

→ 收回第 0 步（最外层 6 格）刚处理完，同一 tick 内 `retryPending` 立刻把
层 0..7 的**全部**归属格还掉 → **整片在一个 tick 内消失**。

扩张无此问题，因为 `tickExpand` 只调 `convertIfSafe`，没有任何「全量重扫」的旁路。

### 7.2 修复：给 `retryPending` 加「已扫过」下界

**不能简单删掉 `retryPending`** —— 它承担「还原失败格持续重试」的职责，
删掉就等于「一次还不上就永久留洞」，是本特性最严重的后果。
**也不能删它内层→外层的扫描顺序** —— 外层火把/铁轨的原件依赖内层支撑（类注释第 456–464 行）。

**正确做法：把「重试范围」限制在「已经轮到自己那一层并且被扫过的层」。**

收回是外→内，已完成 `nextRetractStep` 步时，**已扫过的层集合**是
`[RADIUS − nextRetractStep + 1, RADIUS]`。未扫到的内层**不得**被重试——它们还有自己的
正式步骤，提前还原就是「瞬间消失」本身。

```java
/** 已扫过的最内层（含）。nextRetractStep==0 时无层可重试 → 返回 RADIUS+1（空区间）。 */
public int retractSweptFloor() {
    return VoidErosionSphere.RADIUS - this.nextRetractStep + 1;
}
```

```java
private void tickRetract(ServerLevel level, long gameTime) {
    // 1) 当前层（预算游标，见 §7.3）
    tickRetractLayer(level);

    // 2) 只重试"已扫过"的层：内层→外层（保留支撑依赖的顺序理由）
    retryPending(level, this.state.retractSweptFloor(), /*top=*/ geometry.parameterRadius() - 1);

    // 3) 收尾判定（不变）
    if (this.state.ownedCount() == 0) { this.blockedSince = -1L; }
    this.state.tryFinishRetract();
}
```

```java
/** 只重试 [floor, top] 区间内的层；内层→外层。 */
private void retryPending(ServerLevel level, int floor, int top) { ... }
```

**`retractImmediately`（停服）保持全量重试**：那里没有未来 tick，必须一次扫完 + 内外两轮补扫
（现有第 570–572 行）。改成调 `retryPending(level, 0, paramRadius-1)` 两次即可，
语义与今完全一致。**这是唯一允许全量重试的调用点**，须在方法注释里写死这条约束。

**修复后的可观察行为**：收回第 k 步只塌层 `RADIUS−k`，重试只作用于它外层那些已经失败过的格。
层的推进由 §7.3 的预算游标控制，不再有「一步吞掉八层」的路径。

### 7.3 时间表语义：从「固定 `layerStart`」改为「预算游标」

#### 7.3.1 旧语义（将被删除）

```
layerStart(r) = 2 * r      →  层 r 固定在启动后第 2r tick 处理
layerAt(t)    = t / 2
sliceFor(layer, t) = (t == layerStart(layer)) ? layerSize(layer) : 0
TOTAL_TICKS   = 2 * RADIUS = 16
```

问题：① 与格数无关，半径 28 的最外层 9858 格也要一 tick 做完（卡顿）；
② 内层 1 格也要等 2 tick（**无谓拖慢**，正是需求 ⑥ 要改的）；
③ 半径变成变量后 `TOTAL_TICKS` 没有意义。

#### 7.3.2 ★ 新语义（精确定义，逐条可测）

每个阶段（EXPANDING / RETRACTING）各持**一对游标**：

```
int layer;        // 当前层。扩张：0→↑；收回：paramRadius-1→↓；越界 = 该阶段完成
int indexInLayer; // 当前层内已处理到的下标，取值 [0, layerSize(layer)]
int budgetLeft;   // 本 tick 剩余预算
```

**常量：** `BLOCKS_PER_TICK_BUDGET = 2000`（每 tick 方块写入预算，用户口径「约 2000」）。

**每 tick 执行（扩张与收回同构，只是方向相反）—— 精确定义：**

```
proceed(phase):
  1. 若 phase 已完成 → 返回 DONE
  2. size = geometry.layerSize(layer)
  3. 本 tick 只处理 [indexInLayer, min(size, indexInLayer + budgetLeft))
        对每个 index 调用 convert/restore（无论成功与否，都消耗 1 点预算）
     indexInLayer 推进到处理完的位置
  4. 若 indexInLayer < size → 返回 PARTIAL（本 tick 结束，下一 tick 续做同一层）
  5. 若 indexInLayer == size → 该层完成：
          扩张：layer++； 若 layer >= LAYER_COUNT → 阶段完成，进入 MAINTAINING
          收回：layer--； 若 layer < 0 → 阶段完成（仍需 ownedCount==0 才 FINISHED）
          indexInLayer = 0
     返回 LAYER_DONE（★ 无论剩余预算多少，本 tick 都到此为止）
```

**四条不变式（测试逐条钉死）：**

- **I1 每 tick 至多推进一层。** 第 5 步无条件返回 —— 即使本层只用了 1 格预算、
  还剩 1999 点，也绝不跨层合并。这是「内层快、外层慢」能显现的前提。
- **I2 预算按「访问格数」计**，不按「成功写入格数」计。跳过（已是虚空 / 未加载 / 界外）
  同样耗预算 —— 否则「跳过一堆」的 tick 会无限拉长，且无法在纯逻辑里单测。
- **I3 内层恒 1 tick 一层。** `layerSize(r) <= 2000` 时第 4 步必然走不到（一层在预算内做完）。
  实测层 0..12 全部 ≤ 1970 ⇒ **13 层各 1 tick**。这就是「内层可以快点」。
- **I4 外层自然摊平。** `ceil(layerSize / 2000)` = 该层所需 tick 数。这就是「外层慢一点」。

**`TOTAL_TICKS` 的替代物（诊断值，不是调度依据）：**

```java
/** 完整展开的预计 tick 数 = Σ ceil(layerSize(r) / budget)。仅用于日志/诊断。 */
public int estimatedTicks();
```

**删除的 API：** `layerStart(int)`、`layerAt(int)`、`sliceFor(int,int)`、`finishedAt(int)`、
静态 `TOTAL_TICKS`、静态 `RADIUS` / `LAYER_COUNT` / `TICKS_PER_LAYER` / `BOX_SIDE` / `BOX_CELLS`。
**理由：** 它们全都在表达「绝对 tick 调度」，与新语义互斥。留着任何一个，实现就会有两套时间表
（`VoidErosionSphere` 原类注释第 27–37 行专门警告过这件事）。

**`gameTime` 的新职责：** 只用于**付费去重**（`paidTick != gameTime`，语义不变），
**不再参与节奏**。`pendingExpandLayer(gameTime)` / `pendingRetractLayer(gameTime)` 的
`elapsed < layerStart(...)` 门控整段删除，改为无参的 `currentLayer()`。

#### 7.3.3 新 `VoidErosionFieldState` 对外 API

```java
public enum Stage { EXPANDING, MAINTAINING, RETRACTING, FINISHED }
public record Slice(int from, int to)

// —— 阶段 / 付费（不变） ——
Stage stage(); boolean finished(); boolean paying(); boolean retracting();
boolean needsPayment(long gameTime); void markPaid(long gameTime);
boolean beginRetract(long gameTime); boolean tryFinishRetract();
boolean allRetractStepsDone();

// —— 游标（新） ——
int currentExpandLayer();   // -1 = 已全部展开
int currentRetractLayer();  // -1 = 已全部收回
int layerCursor();          // 当前层内下标
int budgetLeft();           // 本 tick 剩余预算（诊断）
boolean advanceExpand(int cells);    // 返回"该层因此完成"
boolean advanceRetract(int cells);   // 同上
int retractSweptFloor();             // ★ 供 retryPending 限定范围
void resetBudget(int budget);        // 每个服务器 tick 开头调一次

// —— 归属（不变） ——
boolean owns(int,int,int); void markOwned(...); void markRestored(...);
void abandonOwnership(...); int ownedCount(); int converted(); int restored(); int abandoned();

// —— 巡检（预算改为按半径缩放，见 §8.3） ——
Slice nextReconcileSlice(int budget); void advanceReconcile(int to);
int estimatedTicks();
void forceFinish();
```

### 7.4 实测 tick 数（预算 2000，按 GEOMETRY_DATA 逐层表重算）

| 参数半径 | 有效半径 | 1-tick 层（size ≤ 2000） | 2-tick 层 | 3-tick 层 | 4-tick 层 | 5-tick 层 | **合计 tick** | 约合 |
|---|---|---|---|---|---|---|---|---|
| 17 | 16 | 13 | 4 | 0 | 0 | 0 | **21** | 1.05 s |
| 21 | 20 | 13 | 5 | 3 | 0 | 0 | **32** | 1.60 s |
| 25 | 24 | 13 | 5 | 4 | 3 | 0 | **47** | 2.35 s |
| 29 | 28 | 13 | 5 | 4 | 4 | 4 | **67** | 3.35 s |

（13 个 1-tick 层恒为层 0..12，因为层 12 = 1970 ≤ 2000，层 13 = 2366 > 2000。）

**对比改造前**：半径 8 固定 16 tick。新方案半径 16 全程 21 tick —— 但**内层 13 层只花 13 tick**，
而旧方案内层同样 13 层要花 26 tick。**内层快了一倍**，正是用户要的。
半径 28 的 67 tick（3.35 s）完全摊平，最坏单 tick 2000 格写入，服务器不掉 tick。

### 7.5 需求 ④ 与 ⑥ 的联合验收（收回侧）

收回用同一套游标（`paramRadius−1 → 0` 递减），因此：

- 收回**最外 4~5 层**（R=28 时 9858/9710/8754/8330 格）各需 5 tick → **肉眼可见的一圈圈收缩**
- 收回**最内 13 层**各 1 tick → 收尾干脆利落
- 全程收回 tick 数与展开同阶（21/32/47/67）
- `retryPending` 只碰已扫层 ⇒ 永不出现「一步吞八层」

---

## 8. 需求 ⑥ 之下的 `VoidErosionSphere` 重构

### 8.1 从静态常量类 → 参数化实例

现状：`RADIUS` 是 `static final`，静态初始化块预计算全部偏移。

新设计：**新增 `logic/VoidSphereGeometry.java`**，**删除 `logic/VoidErosionSphere.java`**。

```java
public final class VoidSphereGeometry {
    private final int parameterRadius;   // 17/21/25/29
    private final int effectiveRadius;   // 16/20/24/28（裁掉凸起层后）
    private final int trimmedLayers;     // 0 或 1
    private final int boxSide, boxCells;
    private final int[] layerPrefix;     // 长度 LAYER_COUNT+1 的前缀和
    private final int[][] shellOffsets;  // 每层打包偏移，单 int

    public static VoidSphereGeometry ofEffectiveRadius(int effectiveRadius); // 唯一入口，带缓存
    public static VoidSphereGeometry forModuleCount(int moduleCount);         // 便捷：1..4

    public int parameterRadius(); public int effectiveRadius(); public int trimmedLayers();
    public int layerCount(); public int layerSize(int layer); public int totalBlocks();
    public int boxSide(); public int boxCells();
    public int offsetX/offsetY/offsetZ(int layer, int index);
    public int ownershipIndex(int dx, int dy, int dz);
    // 扁平视图改为算术推导，不再存第二份数组（见 §8.2）
    public int flatToLayer(int flat); public int flatToIndex(int flat);
    public int cellX/Y/Z(int flat);   // = offsetX/Y/Z(flatToLayer, flatToIndex)
    public int[] trimmedLayerSizes(); // 诊断/测试
}
```

**为什么删掉静态类而不是留着做薄壳**：留着 `RADIUS` 常量就等于留着一份「固定半径」的
第二真相，任何一处忘了改就会静默按半径 8 跑。项目里
`VoidErosionSphere` 的引用点只有 `VoidErosionPulse`、`VoidErosionFieldState` 与三个测试，
替换面可控。

### 8.2 预计算策略：懒加载 + 全量缓存（四个半径）

**内存（实测口径）：**

| 半径 | 球内格 | 打包 int[] | + 前缀和 | 归属位图 | 合计/实例 |
|---|---|---|---|---|---|
| 17 | 20377 | 81.5 KB | 72 B | 5.2 KB | ≈ 87 KB |
| 21 | 38641 | 154.6 KB | 88 B | 9.7 KB | ≈ 165 KB |
| 25 | 65117 | 260.5 KB | 104 B | 16.2 KB | ≈ 277 KB |
| 29 | 101769 | 407.1 KB | 120 B | 25.1 KB | ≈ 433 KB |

**四者全缓存 ≈ 962 KB**（归属位图按领域实例另算，见下）。
若照现状再存一份 `CELL_LAYER` + `CELL_PACKED` 扁平数组，每个半径要**翻倍到 ~1.9 MB**。
→ **本方案不存第二份扁平数组**：用一个 `layerPrefix[LAYER_COUNT+1]` 前缀和，
`flatToLayer` 用二分（17~29 个元素，≤5 次比较），`flatToIndex = flat − prefix[layer]`。
省一半内存，代价是巡检路径上每格多一次二分——巡检预算只有几百格/tick，可忽略。

**首次展开耗时（估算，非实测，标注为 ESTIMATE）：**

枚举一次 `[-R,R]³` 的 `dx²+dy²+dz² <= R²` 是纯 int 运算。
R=29 是 59³ = **205 379** 次迭代。现代 JVM 上单次迭代约 1–2 ns ⇒ **≈ 0.2–0.4 ms**，
加上 101 769 个 int 的数组分配与写入（≈ 400 KB，一次大对象分配）⇒ 总计 **< 2 ms**。
**不构成卡顿**，但仍坚持**懒加载**：不在 mod 构造期构建，只在某个半径第一次被使用时构建，
避免为「从没有人用到的半径」付出初始化时间。

**缓存容器**：`private static final Map<Integer, VoidSphereGeometry> CACHE = new ConcurrentHashMap<>();`
`computeIfAbsent`。合法键只有 `{17,21,25,29}` 四个，天然封顶，**无需 LRU**。

**为什么不做「包围盒扫描 + 筛选」**：R=29 的包围盒是 205 379 格，而有效格只有 101 769 格
—— 扫描成本是有效工作的 **2.02 倍**。预计算把「每 tick 只碰该碰的格」这件事做到极致，
在 67 tick × 2000 预算的紧预算下是刚需。

### 8.3 巡检（reconcile）预算随半径缩放

现状 `RECONCILE_BUDGET = 192`，配 2109 格 ⇒ 一轮 11 tick。
半径 28 是 101 769 格 ⇒ 一轮 531 tick ≈ **26.5 秒**，被玩家填掉的格要半分钟才补回，
太长。

**新规则：`reconcileBudget = clamp(ceil(totalBlocks / 128), 192, 1024)`**

| 半径 | 球内格 | 预算 | 一轮 tick |
|---|---|---|---|
| 16 | 20377 | 192 | 107 |
| 20 | 38641 | 302 | 128 |
| 24 | 65117 | 509 | 128 |
| 28 | 101769 | 795 | 128 |

语义不变、成本可控：**一轮巡检恒约 128 tick（6.4 s）**，与半径无关。

### 8.4 区块加载：保留 `getChunkNow`，如实跳过

**保留** `VoidTerrain.loadedChunk` 的 `getChunkNow`（绝不触发加载）。理由不变：
一个半径 28 的领域包围盒边长 59，强制加载会牵动**几十个区块**，代价远超收益。

**修正 GEOMETRY_DATA §8 的一处表述**：半径 28 的包围盒边长 59，**不是跨 4 个区块**。
59 格连续段在 16 格区块网格上跨越的区块数为 **4 或 5**（取决于起始对齐），
所以总量是 **16 ~ 25 个区块**（最坏 5×5）。

**边缘未加载的记账口径（新增，必须显式）：**

```java
// VoidErosionPulse 新增诊断计数
private int skippedUnloaded;   // 因区块未加载而跳过的格数
private int skippedOutOfWorld; // 因越界而跳过的格数（替换现有合并计数的 skipped 分列）
```
- **转化**：未加载 ⇒ 跳过，**不记 owned**（记了也还不了），计入 `skippedUnloaded`。
- **收回**：未加载 ⇒ **不 abandon**、并**保留 owned**，下一 tick 再来（现有
  `retryPending` 的语义正好覆盖）。**绝不因为区块没加载就放弃归属**——那会永久留洞。
- 领域结束时若 `skippedUnloaded > 0`，按 WARN 记一条日志，供运维定位。

---

## 9. 文件改动清单

### 9.1 新增

| # | 路径 | 职责 | 归属 |
|---|---|---|---|
| N1 | `logic/VoidSphereGeometry.java` | 参数化球几何 + 凸起裁切 + 前缀和扁平视图 + 缓存 | **C**（含完整 javadoc 与实测数据注释） |
| N2 | `logic/VoidErosionExposure.java` | 六邻域包裹判定（纯 JDK，64 组合可穷举） | **C** |
| N3 | `logic/VoidErosionBudget.java` | 预算游标（`layer` / `indexInLayer` / `advance`），供两个阶段复用 | **C** |
| N4 | `armor/erosion/VoidErosionClientState.java` | 雾距同步的两端可加载中转站（**零 client import**） | **C** |
| N5 | `armor/net/VoidErosionFieldStatePayload.java` | S2C 包（active / dimension / center / 半径） | **C** |
| N6 | `src/test/java/dev/voidcore/logic/VoidSphereGeometryTest.java` | 几何 + 裁切 + 实测逐层表 | **C** |
| N7 | `src/test/java/dev/voidcore/logic/VoidErosionExposureTest.java` | 64 组合真值表 + 顺序不变量 | **C** |
| N8 | `src/test/java/dev/voidcore/logic/VoidErosionBudgetCursorTest.java` | I1–I4 四条不变式 | **C** |
| N9 | `src/test/java/dev/voidcore/logic/VoidArmorModulesCountTest.java` | 计数化 + **旧存档兼容** | **C** |

### 9.2 修改

| # | 路径 | 改动 | 归属 |
|---|---|---|---|
| M1 | `logic/VoidErosionFieldState.java` | 游标化（§7.3.3 新 API）；删 `layerStart` 门控；加 `retractSweptFloor` / `resetBudget` / `estimatedTicks` | **C** |
| M2 | `logic/VoidErosionRules.java` | 加 `BASE_RADIUS` / `RADIUS_PER_EXTRA_MODULE` / `MAX_MODULES` / `effectiveRadius` / `parameterRadius` / `isEnclosed` | **C** |
| M3 | `armor/erosion/VoidErosionPulse.java` | ★ 主战场：① 实心度快照 + 暴露判定；② `retryPending(level,floor,top)`；③ 预算游标 tick；④ 持 `VoidSphereGeometry` 而非静态半径；⑤ `skippedUnloaded` 记账；⑥ 雾状态上报 | **C** |
| M4 | `armor/erosion/VoidErosionService.java` | 半径取自 `VoidArmorItem.moduleCount`；`overlapsOtherField` / `covers` 用实例半径；`requestPulse` 发送雾状态；`finish` 时 `clear` | **C** |
| M5 | `armor/VoidArmorModule.java` | 加 `maxCount` 字段（1/1/**4**/1），构造器加参 | **C** |
| M6 | `armor/VoidArmorModules.java` | 改 `record(Map<Enum,Integer>)`；`CODEC` 双格式；`STREAM_CODEC` 计数化 | **C** |
| M7 | `armor/VoidArmorItem.java` | `hasModule` 改 `count>0`；新增 `moduleCount` ×2、`erosionRadius`；`appendHoverText` 显示 ×N | **C** |
| M8 | `workbench/ArmorWorkbenchAdapter.java` | 覆写 `maxInstallAmount` / `uninstallAll`；`listModules` 带计数 | **C** |
| M9 | `armor/net/VoidArmorNet.java` | 注册 N5；`PROTOCOL_VERSION` 借主 registrar 升 `"2"` | **C** |
| M10 | `armor/net/VoidArmorNetHandler.java` | 加 `handleErosionFieldState` + `sendErosionFieldState`（**零 client import**） | **C** |
| M11 | `armor/VoidArmorCleanup.java` | 登录时 `sendErosionFieldState(sp, null)` 清残留 | **C** |
| M12 | `client/VoidSpaceView.java` | 触发条件两路并联（§6.1）；雾距按 `VoidErosionClientState` 动态算 | **C** |
| M13 | `resources/assets/voidcore/lang/zh_cn.json` | 侵蚀模块 desc 改为「基础 16 格，每多装 1 个 +4 格（上限 4 个）」；补 `voidcore.tooltip.void_armor.module.count` | **C** |
| M14 | `resources/assets/voidcore/lang/en_us.json` | 同上（英文） | **C** |
| M15 | `src/test/.../VoidErosionSphereTest.java` | **整份重写**为 `VoidSphereGeometryTest` 的内容（或直接删除、用 N6 取代） | **C** |
| M16 | `src/test/.../VoidErosionFieldStateTest.java` | **整份重写**为游标语义 | **C** |
| M17 | `src/test/.../VoidErosionRulesTest.java` | 保留绝大部分；`sphereOverlap` 用例改用新半径（16 而非 8）；新增半径推导 4 例 | **C** |

### 9.3 删除

| # | 路径 | 理由 |
|---|---|---|
| D1 | `logic/VoidErosionSphere.java` | 被 N1 取代；留着 = 第二份「固定半径 8」真相 |
| D2 | `src/test/.../VoidErosionSphereTest.java` | 被 N6 取代（若选择「重写」而非「删除」，则 D2 与 M15 二选一） |

> **不动**：`VoidSpaceBlock`（伤害/冻结语义全部不变）、`VoidTerrain`（`getChunkNow` 策略保留）、
> `VoidArmorModuleItem`（`stacksTo(1)` 保持）、`VoidComponentWorkbenchMenu`（`giveToPlayer` 已能拆栈）、
> `VoidWandPlugins` / `VoidWandPlugin` / `WandWorkbenchAdapter`（本次参照它们，不改它们）。

---

## 10. 测试改造清单

### 10.1 必须重写的两份

**`VoidErosionFieldStateTest`（整份重写）—— 新契约：**

| 契约 | 断言 |
|---|---|
| C1 初始游标 | `currentExpandLayer()==0`、`layerCursor()==0`、阶段 EXPANDING |
| C2 **I1 每 tick 至多一层** | 预算给足（`> totalBlocks`），连调 3 次 `advanceExpand`，`currentExpandLayer` 最多 +3，且**每次调用后若层完成则本 tick 不再前进**（用「一次 `resetBudget + 一次 tick` 序列」验证） |
| C3 **I2 预算按访问格计** | 预算 10、层 0 只有 1 格 ⇒ 一次 tick 完成该层后 **预算剩余 9 也不进层 1** |
| C4 **I3 内层 1 tick** | 对 `layerSize(r) <= 2000` 的每一层断言 `advanceExpand(budget)` 一次即完成 |
| C5 **I4 外层摊平** | R=17：层 16（3306 格）在预算 2000 下需**恰好 2 次** `advanceExpand` |
| C6 `estimatedTicks` | R=17 → 21、R=21 → 32、R=25 → 47、R=29 → 67（§7.4 表） |
| C7 **★ 收回逐层（需求 ④ 回归）** | 构造 maintaining 状态 + 全 9/17 层 markOwned；`beginRetract` 后连续 tick，断言**每次 `advanceRetract` 只让一个层变化**，且 `retractSweptFloor()` 随步数正确推进 |
| C8 **★ `retractSweptFloor` 边界** | `nextRetractStep==0` ⇒ `floor == paramRadius`（区间 `[R,R]` 只含最外层）；走完 N 步 ⇒ `floor == R−N+1` |
| C9 失败格不阻塞 | `markOwned` 一格在已扫层、永不 `markRestored` ⇒ `tryFinishRetract` 恒 false，但层照常推进 |
| C10 收回不可重启 / 付费 / 巡检游标 | 沿用现测试，改为新 API |

**`VoidErosionSphereTest` → `VoidSphereGeometryTest`（整份重写）—— 新契约：**

| 契约 | 断言 |
|---|---|
| G1 常量 | `forModuleCount(1..4)` → 有效半径 `16/20/24/28`、参数半径 `17/21/25/29` |
| G2 裁切 | `trimmedLayers()` 全为 1；裁掉的层格数 `102/270/150/174` |
| G3 总格 | `20377 / 38641 / 65117 / 101769` |
| G4 **逐层表逐项** | §3.3 的四行明细，`layerSize(r)` 逐元素比对 |
| G5 包围盒 | 边长 `35/43/51/59`；盒格 `42875/79507/132651/205379`；`boxCells > totalBlocks` |
| G6 层号口径不变 | `shellIndex(8,0,0)==8`；`(5,5,5)` 在球外（沿用现断言，证明算法同源） |
| G7 前缀和扁平视图 | `flatToLayer`/`flatToIndex` 与逐层偏移**一一对应**（现 `flatViewMatchesShellOffsets` 的等价物） |
| G8 偏移唯一性 | 同一层无重复偏移；解包坐标全在球内、层号自洽 |
| G9 缓存 | `ofEffectiveRadius(16) == ofEffectiveRadius(16)`（同实例）；非法半径抛 `IllegalArgumentException` |

### 10.2 新增的三份

| 测试 | 必须钉死的契约 |
|---|---|
| `VoidErosionExposureTest` | 64 种邻域组合真值表（`isEnclosed` 只在全 true 时为 true）；**顺序不变量**：用「先标记内层已转化」的假状态跑一遍，断言外层判定仍读到**原始**实心度（用假的 `BiPredicate` 提供器模拟，纯 JDK） |
| `VoidErosionBudgetCursorTest` | I1–I4 用最小假几何（自定义 `layerSizes`）逐条验证，不依赖 Minecraft |
| `VoidArmorModulesCountTest` | 夹取到 `maxCount`；`EROSION` 可达 4、`PORTAL` 停在 1；0 值被丢弃；**★ 旧存档兼容**：用 `DynamicOps`（`NbtOps`）+ `new CompoundTag` 手工构造旧 `ListTag` 形态，断言解出「每种计数 1」；再断言新格式可往返；再断言「新编码出的形态是 Compound 而非 List」 |

> `VoidArmorModulesCountTest` 需要 `NbtOps`（`net.minecraft.nbt.NbtOps`，MC 类）。
> ⚠️ **但 `build.gradle` 明令 test 源集零 MC 依赖**（第 34–49 行长注释，试过 `unitTest{enable()}`
> 与挂 run/mods 两条路都失败）。
> **对策**：把「旧格式→计数映射」这段纯粹的数据变换抽成
> `VoidArmorModules.fromList(List<VoidArmorModule>)` 与 `VoidArmorModules.toFlatList()` 两个
> **不碰 Codec** 的方法，测试只断言这两个方法。
> Codec 层的 `withAlternative` 回退行为**无法在纯 JDK 测试里覆盖**，
> → 移交 **D 做一次实机存档验证**（见 §11 R1），并在此标注 **UNVERIFIED**。

### 10.3 保留不动的测试

`VoidErosionRulesTest`（改 1 个用例的半径参数 + 新增 4 例半径推导）、
`VoidSpaceBlockContractTest`（源码契约，`VoidSpaceBlock` 不改）、以及其余 ~80 个测试文件。

---

## 11. 风险与需要裁决的遗留问题

### 11.1 风险

| # | 风险 | 影响 | 缓解 |
|---|---|---|---|
| **R1** | `Codec.withAlternative` 的**解码回退边界**未在 1.21.1 运行期验证（UNVERIFIED） | 旧存档模块全丢——静默、不可逆 | ① 抽出 `fromList/toFlatList` 让纯 JDK 测试覆盖数据变换；② **D 必须做一次实机验证**：用改造前的 jar 造一件带侵蚀模块的头盔存档，换新 jar 读，确认模块还在且计数=1 |
| **R2** | `canOcclude()` 对玻璃/树叶/半砖的实际取值未逐一核实（UNVERIFIED） | 判定偏保守或偏激进，挖多/挖少几层 | 判据是纯函数，实测不符只换一个 `Predicate`；D 实机做「玻璃屋顶」抽验一次 |
| **R3** | **多领域叠加的性能**：`MAX_ACTIVE = 8`，若每领域独立 2000 预算 ⇒ 最坏 **8 × 2000 = 16000 次 `setBlock`/tick** | 服务器明显卡顿/掉 tick | **需用户裁决**（见 R4）。方案内已预留 `resetBudget`，改成「全局共享 2000 预算按领域均分」只需改调用方 |
| **R4** | 半径 28 时单个领域的**内存与区块足迹**：`101769` 格转化、包围盒 5×5 区块潜在摊开 | 一次性 `setBlock` 带宽与区块脏标记压力大 | 预算 2000/tick 已摊平到 5 tick/层；区块脏标记是原版机制，无法避免 |
| **R5** | 线格式变更导致**旧客户端连新服**解析错位 | 模块错乱 | 升 `PROTOCOL_VERSION` 到 `"2"`，握手期即断 |
| **R6** | 需求 ① 让**地表那层保留**，于是领域在地表时"半球是空气"—— `convert` 对空气本来也会写一次空记录 | 无效写入占预算 | 建议在 `convertIfSafe` 前加「空气直接跳过、不记 owned」的短路（**纯优化，不改变语义**） |
| **R7** | 未加载区块在**收回**期会让 `ownedCount` 迟迟不归零 | 领域长期滞留 RETRACTING（但这是**正确**的：不能留洞） | 保留现有 `noteBlocked` 节流告警（100 tick 一条），运维可见 |

### 11.2 需要用户裁决（**已全部裁决，以下为最终口径**）

| # | 问题 | 最终裁决 | 备注 |
|---|---|---|---|
| **Q1** | 2000 预算粒度 | **每领域独立 2000**（用户裁决，**覆盖**方案建议的「全服共享」） | 8 领域并发最坏 16000 `setBlock`/tick，用户接受该风险。`resetBudget` 仍预留，可随时改共享 |
| **Q2** | 收回节奏 | **同一套预算游标**，不另设 2 tick 下限 | 内层 1 tick 一层 |
| **Q3** | `VoidErosionSphere` | **删除**，由 `VoidSphereGeometry` 取代 | |
| **Q4** | 雾距 | **内部清晰 + 领域边界模糊**（用户口径，**不同于**方案的均匀 R+8） | 见下方 11.2.1 |
| **Q5** | 侵蚀模块上限 4 | **第 5 个装不进去**（`canInstallOne` 返回 false） | 与手杖 `maxCount` 一致 |

#### 11.2.1 Q4 细化：内部清晰 + 边界模糊

用户原话：「能看清领域内的东西，但是领域的边界是模糊的」。

这不是「均匀薄雾」，而是**径向渐变**：领域内部（相机近处）几乎无雾，
靠近球面时雾浓度上升，球面之外迅速被雾吞掉，从而没有硬边。

`ViewportEvent.RenderFog` 只能表达 `near/far/FogShape` 三者，
所以用「**留出清晰区 + 拉开 far**」逼近该观感：

```
near = R × NEAR_RATIO     // NEAR_RATIO = 0.60：0 ~ 0.6R 完全清晰
far  = R × FAR_RATIO      // FAR_RATIO  = 1.80：1.8R 之外被雾完全遮蔽
```

玩家位于球心时的雾浓度：

| 相机到目标距离 | 雾浓度 | 观感 |
|---|---|---|
| 0 ~ 0.6R | 0% | 领域内近处，**完全清晰** |
| 1.0R（球面/边界） | 33% | **边界模糊**，可辨地形但不锋利 |
| 1.8R 及以外 | 100% | 领域外被雾吞掉，无硬边 |

`NEAR_RATIO` / `FAR_RATIO` 为**具名常量**，需用户实机微调一次；调 `FAR_RATIO`
只改变边界模糊的过渡带宽度，调 `NEAR_RATIO` 改变清晰区半径。

手杖造的虚空（不属于任何领域）**仍用原固定短线**（near 0.20 / far 3.6），语义不变。

---

## 12. 构建与验证（交给 D，全部走 `mc_gradle`）

| 步骤 | 命令（`projectDir` = 本项目根） | 期望 | 超时建议 |
|---|---|---|---|
| 1 基线 | `task=compileJava` | BUILD SUCCESSFUL（**已由 A 跑过，17 s**） | 900 s |
| 2 编译 | `task=compileJava` | BUILD SUCCESSFUL，无新 warning | 900 s |
| 3 测试 | `task=test` | **全部 PASSED**；重点看 §10.1 的 C1–C10、G1–G9 | 900 s |
| 3' 定点 | `task=test`，`args=["--tests","dev.voidcore.logic.VoidSphereGeometryTest","--tests","dev.voidcore.logic.VoidErosionFieldStateTest","--tests","dev.voidcore.logic.VoidErosionBudgetCursorTest","--tests","dev.voidcore.logic.VoidErosionExposureTest","--tests","dev.voidcore.logic.VoidArmorModulesCountTest","--tests","dev.voidcore.logic.VoidErosionRulesTest"]` | 同上，快得多 | 600 s |
| 4 打包 | `task=build` | BUILD SUCCESSFUL；`checkMekanismIsolation` 通过（挂在 `check` 上） | 900 s |
| 5 静态审计 | `task=check` | 同上 | 900 s |

**不要**跑 `runClient` / `runServer`（需 GUI 与真客户端，不是本轮的验收手段）。

**回归重点（D 必须人工确认的两项）：**
1. **R1 旧存档**：旧 jar 造带模块头盔 → 新 jar 读 → 模块仍在、计数 1。
2. **R2 暴露判定**：领域在地表展开 → 脚下地面完好可站；领域在地下展开 → 形成完整空腔。

---

## 13. API 索引（本次用到的 Minecraft 签名，均已核实或标注）

| 符号 | 签名 | 来源 | 状态 |
|---|---|---|---|
| `BlockStateBase#canOcclude` | `boolean canOcclude()` | NeoForge 1.21.1 Javadoc | ✅ 签名已核实 / ⚠️ 取值未实机抽验 |
| `BlockStateBase#isSolidRender` | `boolean isSolidRender(BlockGetter, BlockPos)` | 同上 | ✅ 签名已核实（未采用） |
| `BlockStateBase#isFaceSturdy` | `boolean isFaceSturdy(BlockGetter, BlockPos, Direction)`<br>`boolean isFaceSturdy(BlockGetter, BlockPos, Direction, SupportType)` | 同上 | ✅ 签名已核实（备选） |
| `BlockStateBase#isCollisionShapeFullBlock` | `boolean isCollisionShapeFullBlock(BlockGetter, BlockPos)` | 同上 | ✅ 签名已核实（备选） |
| `SupportType` | `CENTER` / `FULL` / `RIGID` | 同上 `net.minecraft.world.level.block.SupportType` | ✅ 常量已核实 / ⚠️ `FULL` 与三参 `isFaceSturdy` 的内部差异 **UNVERIFIED**（故不采用） |
| `Codec#withAlternative` | `Codec<A> withAlternative(Codec<A>)` | NeoForge 1.20.5 Primer | ✅ 存在性已核实 / ⚠️ 回退边界 **UNVERIFIED** |
| `Codec#unboundedMap` | 项目内已在用（`VoidWandPlugins:26`） | 本项目源码 | ✅ |
| `StreamCodec#composite` | 项目内已在用（`VoidPhaseStatePayload:46`） | 本项目源码 | ✅ |
| `StreamCodec#unit` | 项目内已在用（`VoidErosionPayload:40`） | 本项目源码 | ✅ |
| `PacketDistributor.sendToPlayer` | 项目内已在用（`VoidArmorNetHandler:240`） | 本项目源码 | ✅ |
| `ViewportEvent.RenderFog#setFarPlaneDistance` | 项目内已在用（`VoidSpaceView:119`） | 本项目源码 | ✅ |

---

## 14. 一句话总结

**把「固定半径 8 / 固定 2 tick 一层 / 收回整片扫」换成「参数化半径 17–29（裁掉凸起层）/ 2000 格预算游标 / 收回只重试已扫层」，
并让暴露性判定读一份"转化前的实心度快照"——前者决定节奏，后者决定地表能不能站人。**
