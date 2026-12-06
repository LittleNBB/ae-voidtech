# test classpath 可行性探测报告（A 阶段）
> **时效：A 现行（源码取证类，长期有效）** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 本文是对**外部源码**（AE2 / NeoForge / MC）的取证，不随本项目代码变动而失效。
> 项目内部实现若已改变，不影响本文结论。见 `docs/DOC_STATUS_POLICY.md` §3.1。


- 日期：2026-12-02
- 授权：用户批准「仅限技术探测」
- 状态：**已完成并回退，无遗留**

---

## 零、一句话结论

**三层全部通过。** `test` 源集能编译、加载并**实际运行** MC 的纯数据类（`CompoundTag` / `ListTag`），
无需启用 `neoForge.unitTest`、不触发 FML 启动流程、不需要注册表。

但「不启动 FML」这个说法**需要修正**：FML 的 jar **确实在 classpath 上**，
只是它的启动入口没有被执行。这个区别对本项目很重要，见 §四。

---

## 一、探测方法

参照参考模组 `OmniSequence-Transfinite` 的 `build.gradle:257-277`，在 `void-core` 临时加了两段：

```groovy
// ===== 临时探测（PROBE-TEMP，结束后整段删除）=====
tasks.named('compileTestJava', JavaCompile).configure {
    classpath += sourceSets.main.compileClasspath
}
tasks.named('test', Test).configure {
    classpath += sourceSets.main.compileClasspath + sourceSets.main.runtimeClasspath
}
// ===== PROBE-TEMP 结束 =====
```

**关键教训：两处都必须改。** 第一次只加了 `compileTestJava`，结果：

```
Caused by: java.lang.NoClassDefFoundError: net/minecraft/nbt/Tag
    at ReflectionUtils.getDefaultMethods(:1594)      ← JUnit 发现测试类时
Caused by: java.lang.ClassNotFoundException: net/minecraft/nbt/Tag
```

注意报的是 `Tag` 而不是 `CompoundTag`：编译期通过了（所以 `CompoundTag` 能解析），
但 JUnit 在运行时加载测试类、解析其方法的返回类型/父类型链时，找不到 `Tag`。

**这说明失败点在运行期 classpath，不是路径本身不可行。**

---

## 二、三层结果

| 层 | 结果 | 证据 |
|---|---|---|
| **L1 编译层** | ✅ 通过 | `compileTestJava` 成功；测试源码 `import net.minecraft.nbt.CompoundTag` |
| **L2 类加载层** | ✅ 通过 | `CompoundTag.class` 成功解析，`getName()` 返回正确全限定名 |
| **L3 运行层** | ✅ 通过 | 见下 |

### L3 的具体验证项（全部 PASSED）

```
L3 运行层：能实际 new CompoundTag() 并读写 UUID / boolean          PASSED
L3 运行层：能构造嵌套 compound 与 list（AE2 的实际用法）              PASSED
```

实测可用的操作：

| 操作 | 结果 |
|---|---|
| `new CompoundTag()` | ✅ |
| `putUUID` / `getUUID` | ✅ UUID 原样往返 |
| `putBoolean` / `getBoolean` | ✅ |
| `contains(String)` | ✅（`CraftingLink:47` 依赖它） |
| `put` / `getCompound` | ✅ 嵌套 compound |
| `new ListTag()` / `add` / `put` / `getList(name, 10)` | ✅ |
| `copy()` | ✅ |
| `isEmpty()` | ✅ |

---

## 三、负向检查：两条，一过一败

用户要求：「不能仅凭测试没有报错就认定没有启动 FML」。我写了两条负向检查，
**其中一条失败，而那条失败揭示了真相**。

### 3.1 失败的那条（重要）

```
NEG 负向检查：FML 启动入口未被加载   FAILED
AssertionFailedError: FML/ModLauncher 类不该出现在 test 运行时 classpath 上：
net.neoforged.fml.ModLoader ==> expected: <false> but was: <true>
```

**`net.neoforged.fml.ModLoader` 确实在 classpath 上。**

原因是 `classpath += sourceSets.main.runtimeClasspath` 把 NeoForge 的完整运行时
classpath（含 FML jar）都拉进来了。

### 3.2 通过的那条

```
NEG 负向检查：不是通过 neoForge.unitTest 跑的（无 FML 系统属性）   PASSED
```

| 检查项 | 结果 |
|---|---|
| `fml.mcVersion` 缺失 | ✅ |
| `fml.modFolders` 缺失 | ✅ |
| `neoforge.normalize` 缺失 | ✅ |
| `voidcore.dumpLayout` 存在（证明是标准 Gradle Test worker） | ✅ |

FML 的启动流程会注入这批系统属性。它们全部缺席 —— **FML 的 `Launcher`/`ModLoader`
没有被执行过。**

---

## 四、正确的结论表述（修正我原来的说法）

### ❌ 错误说法

> 不启动 FML 就能用 MC 类。

### ✅ 正确说法

> **FML 的 jar 在 test 运行时 classpath 上，但它的启动流程（`Launcher` / `ModLoader`）
> 没有被执行。因此使用 MC 的纯数据类不需要 FML 初始化。**

这个区别的实践意义：

| 类别 | 能否在 test 里跑 | 原因 |
|---|---|---|
| `CompoundTag` / `ListTag` / `Tag` / `StringTag` 等 NBT 数据类 | ✅ | 纯数据结构，无静态初始化依赖 |
| `CraftingLink`（含 5 键构造与 `writeToNBT`） | ✅ **理论可行**，本次未验证 | 构造只读 NBT + 校验 `req`，无注册表 |
| `CraftingLinkNexus`（含 `isDead` / `markDone`） | ⚠️ 待验证 | 构造是纯 JDK；但 `isDead` 需要 `IGrid` 与 `CraftingService` 实参 |
| `AEItemKey.of(Item)` | ❌ | 需要 `BuiltInRegistries` |
| `GenericStack.readTag(...)` | ❌ | 需要 `RegistryAccess` |
| 任何 `BuiltInRegistries` / `RegistryAccess` 访问 | ❌ | 注册表未初始化 |
| `CraftingService` 的真实 grid 生命周期 | ❌ | 需要真实 Grid |

**分界线是：数据类可跑，注册表与世界不可跑。**

---

## 五、回退确认

按用户纪律执行，**未使用 `git reset` / `git restore`**（避免影响其他未提交工作）：

1. 探测前：`Copy-Item build.gradle build.gradle.probe-backup`
2. 探测后：`Copy-Item build.gradle.probe-backup build.gradle` + 删备份
3. 删除 `src/test/java/dev/voidcore/probe/` 整个目录

### 回退验证

```
=== build.gradle 回退确认 ===
build.gradle: 无差异（回退干净）

=== probe 目录确认已删 ===
probe 目录: 不存在（已清理）

=== 基线测试 ===
BUILD SUCCESSFUL，692 tests（与探测前一致）
```

`git status --short` 与探测前完全一致，无遗留探测配置或临时测试代码。

---

## 六、对 V2 方案的影响

### 6.1 可以降级为自动化的证据点

| V2 证据点 | 原计划 | 探测后 |
|---|---|---|
| NBT codec 正确性（真实 5 键往返） | 实机 | ✅ **可自动化** |
| `CraftingLink` 的 5 键构造与 `standalone`/`req` 校验 | 实机 | ✅ **可自动化** |
| `CraftingLinkNexus` 的 `tickOfDeath` 计数逻辑 | 实机 | ⚠️ 需确认为何传入 `IGrid`（可能需 mock） |
| `addService` 时序 | 实机日志 | ❌ 仍需实机（构造器 vs create 的真实顺序） |
| `create()` → `addNode` → `getRequestedJobs` 链路 | 实机 | ❌ 仍需实机（真实 Grid） |
| 恢复标记在认领后置真 | 实机 | ❌ 仍需实机 |

### 6.2 对 61 tick 校准实验的影响（重要）

探测前，61 tick 实验只能靠「实机 + 日志」观察。
探测后，`CraftingLinkNexus.isDead(IGrid, CraftingService)` 的**计数逻辑本身**可能可以在
JUnit 里跑 —— 前提是能构造出可用的 `IGrid` / `CraftingService` 实参。

**但用户的授权边界明确禁止**：

> 构造真实 `CraftingService` 并模拟完整 Grid

所以本次**不做**。留待您在看到本报告后裁决：

- 若允许用 `java.lang.reflect.Proxy` 造一个只回应必要方法的假 `IGrid`，则 61 tick 的
  **计数逻辑**可自动化（但仍不能证明真实 nexus 的自杀时机）。
- 若不允许，61 tick 必须是实机实验。

**我倾向于：两者都做。** 自动化版证明「计数逻辑正确」，实机版证明「真实环境下的实际 tick 数」。
前者是后者的前提，且成本低。

### 6.3 需要修正的既有认知

`PHASE_2B_VM_VERIFICATION.md` §三里我写过：

> 具体怀疑点：真实 `CompoundTag` 的 `getList` 在类型不匹配时返回空列表还是抛异常，
> 这与 `MapTagNode` 的约定可能有细微差别。

**这条现在可以自动验证了。** 它是 V1 最可能的失败点，而它不再需要实机。

---

## 七、遗留与未验证

| 项 | 状态 |
|---|---|
| `CraftingLink` 能否在 test 里真实构造 | **未验证**（授权边界内本可验证，但为控制范围未做） |
| `CraftingLinkNexus` 能否在 test 里构造 | 未验证 |
| `CompoundTag` 的 `getList` 类型不匹配行为 | **未验证**（探测中发现可测，未测） |
| 这套配置对 `checkMekanismIsolation` 的影响 | 未测（探测期间未运行该任务） |

这几项都可在下一轮授权内补齐，成本很低。

---

## 八、建议的下一步

按用户既定顺序，原本是「先 61 tick 实验，再修订版 V2 方案」。

基于本报告，我建议调整：

| 顺序 | 工作 | 理由 |
|---|---|---|
| 1 | 补齐 §七 的 4 项小探测 | 成本极低，且直接减少 V2 的实机依赖 |
| 2 | 设计 61 tick 实验（含自动化 + 实机两版） | 有了 §6.2 的信息才能定方案 |
| 3 | 提交修订版 V2 方案 | 依赖 1、2 的结论 |

**但这是建议，不是决定。** 等您裁决。
