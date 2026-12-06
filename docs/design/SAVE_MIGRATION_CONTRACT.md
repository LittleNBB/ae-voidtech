# 存档迁移契约（M2-006 冻结）

> **时效：A 现行（契约内容未变）** · 冻结 2026-11-28 · 复核 2026-12-06
>
> 复核确认：`Map<ResourceLocation, Integer>` 的存档语义仍是现行实现（`UpgradeLevels` / `UpgradeLevelData`）。
> 契约本身不随节点数量变化而失效 —— 这正是当初冻结它的目的。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：2026-11-28（**契约内容 2026-12-06 复核，仍有效**）
- 目的：把升级等级存档从 `int[]`（按下标）迁到 `Map<ResourceLocation, Integer>`（按 ID）
- 约束：**多个子代理并行实现，必须严格遵守本契约的签名**

---

## 1. 为什么必须迁

现有：
```java
tag.putIntArray(NBT_LEVELS, this.levels);   // 下标 = 节点顺序
```

`UpgradeTree.java` 的注释自己写了三遍：
> 「只能**追加在末尾**：`levels[]` 的下标即节点顺序，插在中间会错位旧存档的等级。」

一旦节点要按 AD-16 的 DAG 模型重排、插入、删除，这个格式立刻炸。
**必须迁到按 `ResourceLocation` 存。**

---

## 2. 新数据结构

### 2.1 核心类型

```java
/** 升级等级：节点 ID → 等级。只含等级 ≥ 1 的节点（未解锁的不入表）。 */
public final class UpgradeLevels {
    private final Map<ResourceLocation, Integer> levels;

    public static UpgradeLevels empty();
    public int levelOf(ResourceLocation id);          // 不存在返回 0
    public boolean isUnlocked(ResourceLocation id);   // levelOf(id) >= 1
    public void setLevel(ResourceLocation id, int level);  // level <= 0 时移除
    public Map<ResourceLocation, Integer> asMap();    // 只读视图
    public UpgradeLevels copy();

    // 存档
    public CompoundTag save();
    public static UpgradeLevels load(CompoundTag tag);
}
```

### 2.2 NBT 格式

```java
// 新格式：一个 CompoundTag，键 = 节点 ID 字符串，值 = int 等级
"upg2": {
    "voidcore:bandwidth": 3,
    "voidcore:contact": 1,
    "voidcore:ae_extract": 1
}
```

**键的写法**：完整的 `namespace:path`（`ResourceLocation.toString()`）。

### 2.3 存档兼容（关键）

`load()` 必须处理三种情况：

| 情况 | 处理 |
|---|---|
| 有 `"upg2"` | 正常读新格式 |
| 只有旧的 `"upg"`（`int[]`） | **按旧顺序表迁移**，见 §2.4 |
| 都没有 | 返回 `empty()` |

### 2.4 旧格式迁移表

旧 `int[]` 的下标 → 新 ID。**这是迁移的唯一依据，必须逐条对应**：

| 下标 | 旧 ID（`UpgradeTree` 常量名） | 新 `ResourceLocation` |
|---|---|---|
| 0 | `BANDWIDTH` | `voidcore:bandwidth` |
| 1 | `CONTACT` | `voidcore:contact` |
| 2 | `OUTPUT` | `voidcore:output` |
| 3 | `IDLE` | `voidcore:idle` |
| 4 | `MODULE` | `voidcore:module` |
| 5 | `AE_EXTRACT` | `voidcore:ae_extract` |
| 6 | `FLUID_INPUT` | `voidcore:fluid_input` |
| 7 | `CHEMICAL_INPUT` | `voidcore:chemical_input` |
| 8 | `NUCLEAR_INPUT` | `voidcore:nuclear_input` |

**迁移规则**：
- 逐下标读，`level > 0` 才写入新表
- 数组比 9 长得多的部分**忽略**（未来不会更长）
- 数组短于 9 的，缺的部分视为 0
- 迁移完成后**保留旧键 `"upg"` 不删**（降级回旧版本时旧代码还能读到）

### 2.5 写档

只写 `"upg2"`，**不再写 `"upg"`**（新档不产生旧格式）。旧键若存在则原样保留。

---

## 3. `UpgradeTree` 的 API 变化

### 3.1 保留（签名不变）

```java
public static List<Upgrade> all();
public static int size();
public static Upgrade byId(String id);
public static int indexOf(String id);          // 过渡期保留，内部用 ID 实现
public static UpgradeCost costAt(Upgrade u, int currentLevel);
public static boolean isLocked(Upgrade upgrade);
```

### 3.2 改签名（`int[]` → `UpgradeLevels`）

```java
// 旧
public static boolean isUnlocked(int[] levels, String id);
public static int levelOf(int[] levels, String id);
public static Params applyEffects(int[] levels, Params base);
public static int[] newLevels();

// 新
public static boolean isUnlocked(UpgradeLevels levels, String id);
public static int levelOf(UpgradeLevels levels, String id);
public static Params applyEffects(UpgradeLevels levels, Params base);
// newLevels() 删除，改用 UpgradeLevels.empty()
```

**`String id` 参数保留**（内部转 `ResourceLocation`），这样调用方改动最小。

### 3.3 新增

```java
/** 节点 ID 的正式写法（`voidcore:xxx`），供存档与数据驱动层使用。 */
public static ResourceLocation idOf(String id);
```

---

## 4. 消费方改动清单

| 文件 | 改动 |
|---|---|
| `PowerCoreBlockEntity` | 字段 `int[] levels` → `UpgradeLevels levels`；`saveAdditional`/`loadTag` 换新格式；24 处调用换签名 |
| `PowerCoreMenu` | 3 处：等级读值改 `levels.levelOf(...)` |
| `ModCapabilities` | 1 处：`be.isUnlocked(...)` 委托给 BE，BE 内部换 |
| `MekanismCapabilityRegistrar` | 1 处同上 |
| `MekanismChemicalHandler` | 1 处同上 |

---

## 5. 并行分工（写入范围隔离）

| 代理 | 独占文件 | 任务 |
|---|---|---|
| **A** | `logic/UpgradeLevels.java`（新建） | 数据类 + NBT 存取 + 旧格式迁移 |
| **B** | `logic/UpgradeTree.java` | 改签名，内部委托 `UpgradeLevels` |
| **C** | `blockentity/PowerCoreBlockEntity.java` | 字段与存档换新类型 |
| **D** | `menu/PowerCoreMenu.java` + `registry/ModCapabilities.java` + `compat/mekanism/*` | 调用点适配 |
| **E** | `src/test/java/dev/voidcore/logic/UpgradeLevelsTest.java`（新建） | 迁移正确性单测 |

**依赖顺序**：A 先完成（B/C/D 都依赖它的 API）→ B 与 C/D 并行 → E 最后。

**禁止**：任何代理修改别人文件。若发现必须改，停下来在返回里说明。

---

## 6. 验收

```bash
mc_gradle build            # BUILD SUCCESSFUL
                           # ISOLATION violations=0
                           # 全部单测通过（含新增的迁移测试）
```

**单测必须覆盖**：
1. `empty()` 时任何 ID 都是 0
2. `setLevel` 后 `levelOf` 正确
3. `setLevel(id, 0)` 会移除条目
4. 新格式 save/load 往返一致
5. **旧格式迁移**：`int[]{3,1,0,0,0,1,1,0,0}` → bandwidth=3, contact=1, ae_extract=1, fluid_input=1
6. 旧数组短于 9 时不崩
7. 空 CompoundTag → `empty()`
