# void-core 静态分析总纲（project-compass 校准版）

> 生成时间：2026-11-29 ｜ 分析工具：dsh-project-compass@0.1.2 + 人工校准
> 口径：模块/符号/依赖数字来自 `.project-compass/ir.json`；项目身份与构建事实来自 `gradle.properties` / `build.gradle` 原文，不采信通用启发式的误判。

## 0. 为什么需要这份文档

project-compass 是通用多语言分析器，它把本项目的 `kinds` 判成 **`cli`**、把依赖判成 **"数据不足（未发现依赖清单）"**——这两条都是错的。
本项目真实身份是 **NeoForge 模组**，不是命令行工具。本文档用于覆盖这些通用启发式的误判，后续 agent 请以本文档 + 源文件为准。

## 1. 项目真实身份（已核验）

| 维度 | 真实值 | 证据 |
| --- | --- | --- |
| 平台 | **NeoForge** | `build.gradle:4` — `id 'net.neoforged.moddev' version '2.0.144'` |
| Minecraft 版本 | **1.21.1** | `gradle.properties:19` — `minecraft_version=1.21.1` |
| NeoForge 版本 | **21.1.249** | `gradle.properties:20` — `neo_version=21.1.249` |
| Mod ID / 名称 | `voidcore` / **Void Core** | `gradle.properties:35-36` |
| 版本 / 许可证 | 0.1.0 / MIT | `gradle.properties:37`、`:40` |
| Java 工具链 | **JDK 21** | `gradle.properties:42` — `jdk-21.0.13.1+2` |
| 一句话定位 | **AE2 附属模组**：给虚空投料 → 获得联系度 → 为 ME 网络发电 | `gradle.properties:41` |

**关键编译约束（改动前必读）**
- `gradle.properties:13` 明确要求 `-Dfile.encoding=GBK`。**不要改成 UTF-8**：zh-CN Windows 下 Gradle 用 daemon 编码写 @argfile、java 用 `sun.jnu.encoding`(GBK) 读，两者不一致会让中文路径被截断，全部测试 `ClassNotFoundException`。
- `gradle.properties:30-33` 要求该文件**保持纯 ASCII**（Gradle 按 ISO-8859-1 读 `.properties`），中文描述只能写在 `neoforge.mods.toml` 里。

## 2. 真实依赖（覆盖"数据不足"）

`build.gradle:17-32` 的依赖全部是 `compileOnly` 或测试专用：

| 依赖 | 坐标 | 性质 | 说明 |
| --- | --- | --- | --- |
| Applied Energistics 2 | `org.appliedenergistics:appliedenergistics2:19.2.20` | `compileOnly` 硬依赖 | 运行期由 `run/mods` 提供，**绝不打包进 jar**（`build.gradle:19`） |
| Mekanism | `mekanism:Mekanism:1.21.1-10.7.19.85` | `compileOnly` **软依赖** | 必须用完整构件而非 `:api` classifier，因为化学品 capability 入口在主 source set（`build.gradle:25`） |
| JUnit | `org.junit:junit-bom:5.10.2` + `junit-jupiter` | `testImplementation` | 仅测零 MC 依赖的纯函数 |

`build.gradle:34-40` 记录了一条**已失败的尝试**，不要重走：给 test 加 MC 依赖两条路都失败（① `unitTest{enable()}` 撞 FML 的 AE2 硬依赖检查；② 挂 `run/mods` 到 `testRuntimeOnly` 后 FML 测试类加载器与 Gradle worker classloader 不共享）。

## 3. 代码规模与结构（project-compass 实测）

- 模块 **39** 个 / 文件 **194** 个 / 符号 **4366** 个 / 代码 **46402** 行
- Java **85** 文件 / **21062** 行；Python **16** 文件 / **5448** 行；Markdown **46** 篇 / **17052** 行；JSON **27** 个
- 模块依赖边 **64** 条、文件依赖边 **132** 条、符号依赖边 **980** 条
- 未解析调用 **5202 / 8319**（62.5%）——反射、DI、Minecraft 注册表查找都会落到这里，**不代表没有依赖**

## 4. 按风险排序的修改优先级

| 优先级 | 模块 | 规模 | 风险分 | 改它之前要知道什么 |
| --- | --- | --- | --- | --- |
| 1 | `src/main/java/dev/voidcore` | 569 行 / 2 文件 | 9 | 扇入 14，改动影响全项目；**孤立文件 `VoidCore.java` 扇入 21、扇出 11**，是全项目最大枢纽 |
| 2 | `menu` | 1010 行 / 2 文件 | 8 | 未解析调用 94/141；GUI 与网络包、BlockEntity 三方耦合 |
| 3 | `registry` | 381 行 / 7 文件 | 8 | 所有 `DeferredRegister` 集中于此，注册顺序敏感 |
| 4 | `logic` | 2044 行 / 10 文件 | 7 | 扇入 9；`CoreMath` 是纯函数核心（有测试覆盖），`Payments` 是双通道支付 |
| 5 | `upgrade` | **3726 行 / 10 文件** | 7 | 全项目最大模块，649 符号；升级树/校验/解锁评估都在这里 |
| 6 | `blockentity` | 1783 行 / 4 文件 | 6 | `PowerCoreBlockEntity` 扇入 12 / 扇出 16，单文件 1430 行 |

**最危险的单文件**：`PowerCoreBlockEntity.java`（67-1430 行，单类超 1300 行）。所有产能、网络同步、GUI 数据源都挤在这一个类里，是重构的第一候选。

**测试覆盖缺口**：`upgrade`、`logic`、`blockentity`、`menu`、`registry` 这 5 个高风险模块**全部没有对应测试目录**。现有测试只覆盖 `logic`、`modifier`、`upgrade`、`upgrade/client`、`upgrade/net`、`parts` 六个包。

## 5. 依赖环（唯一一处，但覆盖 14 个模块）

```
dev/voidcore → block → blockentity → compat/mekanism → item → logic
→ menu → modifier → parts → registry → upgrade → upgrade/client
→ upgrade/net → upgrade/server → (回到 dev/voidcore)
```

这是一个**几乎覆盖整个主源码树的巨型环**，说明包边界只是名义分层、实际互相穿插。根因是 `dev/voidcore`（`VoidCore.java` / `VoidCoreConfig.java`）被所有层反向引用。要拆环，第一步是把 `VoidCoreConfig` 抽成不依赖任何包的配置读取层。文件级还有 1 处小环：`VoidCore.java ↔ PowerCoreBlockEntity.java`。

## 6. 工具侧的三处已知缺陷（实测）

1. **`kinds` 误判为 `cli`**：因为它按"存在 main/CLI 脚本"判定，而本项目 `tools/` 下有 14 个 Python 脚本（出图、模拟、校验），把整个项目带偏。真实类型是 `mod`。
2. **依赖"数据不足"**：扫描器认 `build.gradle`(Groovy) 里的 `dependencies{}` 失败，只统计了 0 个依赖；上表是人工从原文核验的。
3. **「孤立文件」判定不可信**（2026-11-29 追加实测）：`ONBOARDING.md` §7 把 `modifier/FactorContribution.java`、`modifier/FactorDef.java`、`modifier/FactorMerger.java` 列入「孤立文件 22 个」，但它们实际被 `FactorMergerTest`、`CalculationContextGoldenTest` 与 `upgrade` 包大量引用，**是活跃代码**。原因很可能是这几处引用只出现在 `test` 源集或同包内隐式使用，跨模块边没建起来。看到「孤立 / 死代码」结论时**必须先去代码里核实引用**，不要据此删除任何文件。

## 6.1 索引是**定位器**，不是**判定器**

`project_compass_ask` 是抽取式（返回体里 `mode: "extractive"`、`llmUsed: false`），它**只做检索与排序，不推理结论**。
- ✅ 适合：定位符号、找实现文件与行号、确认某概念在哪些文件出现、评估改动波及面。
- ❌ 不适合：回答「是否 / 为什么 / 会不会」这类判断题。问它「X 是否被保留」，它只会把最相关的符号排前面，不会回答保留与否。

实测例：问「effects 字段在 `withSource`/`withId` 重建时是否被保留」，它精准地把 `withId@251`、`withSource@225` 排到第一、第三——**定位准确**；但结论「被丢弃」是逐行读 16 参构造器得出的，不是索引给的。

**因此：用索引缩小范围，用读源码定结论。**

其余结论（规模、符号、依赖图、风险分、枢纽节点）经抽样核对**准确**，可放心使用。

## 7. 下一步该读什么

| 想知道 | 读 |
| --- | --- |
| 项目怎么跑起来 | `docs/generated/project-compass/GETTING_STARTED.md` |
| 分层与模块依赖 | `docs/generated/project-compass/ARCHITECTURE.md` |
| 某个包干什么 | `docs/generated/project-compass/MODULE_MAP.md` |
| 某条业务流程 | `docs/generated/project-compass/KEY_FLOWS.md`（注意：14 条流程里大半是 `tools/` 的 Python CLI，**核心玩法流程没有被识别出来**，需直接用 `project_compass_ask` 追问） |
| 带证据的代码提问 | `project_compass_ask`，用具体符号名（如 `CoreMath.applyFuel`），关键词越具体越准 |
