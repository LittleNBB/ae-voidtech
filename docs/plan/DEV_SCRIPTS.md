# 开发脚本
> **时效：A 现行** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 脚本操作手册。注意 `gradle.properties` 的 `file.encoding=GBK` 不可改。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


三个脚本，覆盖「改代码 → 看到效果」的三种路径。

## 先解决：找不到 runClient

**这是最常见的问题。** `runClient` 不是 IDEA 自带的东西，它是 `build.gradle` 里
`neoForge { runs { client { } } }` 生成的 Gradle 任务。IDEA 只有在**按 Gradle 项目导入**后
才会把它做成运行配置。

本项目的 `.idea/` 里已有 `gradle.xml`（指向本项目、JDK 21），
Gradle 同步也跑过（`external_build_system/modules/void-core.main.xml` 存在），
但 IDE 没有自动生成运行配置。所以我在 `.run/` 下直接写好了两个：

```
.run/runClient.run.xml
.run/runServer.run.xml
```

重开 IDEA 后，右上角运行下拉框就会有 **runClient**。

如果还是没有：

1. `View ▸ Tool Windows ▸ Gradle`
2. 点顶部的 **Reload All Gradle Projects**（循环箭头）
3. 等同步完，`runClient` 出现在下拉框

跑 `.\check-ide.ps1` 可以自动诊断当前状态。

---

## dev-run.ps1 — 启动

```powershell
.\dev-run.ps1                  # 普通启动（改 JSON / 加类 / 改注册后用它）
.\dev-run.ps1 -Debug -Clean    # 调试启动，等 IDEA 附加（改 UI 方法体用这个）
.\dev-run.ps1 -Server -Clean   # 起服务端
```

`-Clean` 会杀掉残留的 Minecraft/Gradle 进程并清空 `run/logs/*.log`。
**这个项目踩过坑**：上一个客户端没退干净会锁住 `latest.log`，启动直接失败。

`-Debug` 做的事：往 forked 游戏 JVM 加
`-agentlib:jdwp=transport=dt_socket,server=y,suspend=n|y,address=*:5005`。
为什么不用 Gradle 的 `--debug-jvm`：那只对 Gradle 自己的测试调试器生效，
传不进 moddev 的 forked run 任务。

---

## dev-reload.ps1 — 热交换

```powershell
.\dev-reload.ps1
```

做两件事：① 增量编译；② 打印哪些改动能换、哪些不能。

**真正的「换进去」是调试器干的，不是这个脚本。** IDEA 在 Debug 会话附加时，
你按 `Ctrl+F9`（Build Project）它就会自动 push。没有调试器附加时，
改了什么都不会生效 —— 这就是为什么 `gradlew runClient` 永远不能热交换。

---

## check-ide.ps1 — 环境自检

```powershell
.\check-ide.ps1
```

检查 Gradle 任务是否存在、IDEA 导入状态、run 配置、JDK、调试端口，
最后给出具体该点哪里。

---

## 三类改动的生效方式

| 改动 | 生效方式 | 重启？ |
|---|---|---|
| **方法体内部**（UI 坐标、颜色、绘制顺序、if 分支、render/init/回调） | Debug 启动 → Build Project → 关掉 GUI 重开 | **否** |
| **贴图 / 语言 / 模型 / JSON** | 游戏内 `F3+T` | **否** |
| **增删类/字段/方法、改签名、改注册、Mixin/事件/网络包** | — | **是** |

### 一个容易忽略的点：常量会被内联

改 `VoidPalette` 里的 `static final int` 颜色值，HotSwap **看不出来** ——
编译期常量会被内联进调用方。要让新值生效，得让调用方也重编译
（IDEA 的 Build Project 通常会连带重编，但如果你只改了常量而没碰调用方，
可能需要 `.\dev-reload.ps1` 或直接重启）。

---

## JBR 增强热交换（可选）

标准 HotSwap 只能换方法体，**不能加方法/加字段**。
JetBrains Runtime (JBR) 提供 `-XX:+AllowEnhancedClassRedefinition` 放宽这个限制。

但**普通 JDK 不认识这个参数，会直接让 JVM 拒绝启动**：

```
Unrecognized VM option 'AllowEnhancedClassRedefinition'
Error: Could not create the Java Virtual Machine.
```

本项目实测确认过（JDK 21.0.13）。所以这个参数**默认关闭**，只有你确认
Gradle 用的是 JBR 时才开：

```powershell
$env:VOIDCORE_JBR = "1"
.\dev-run.ps1 -Debug
```

你的项目用 `java.toolchain.languageVersion = 21`，Gradle 会去下载/复用一个
普通 JDK 21，**不是 JBR**。想用 JBR 增强热交换，得让 IDEA 把 Gradle JVM
也指向 JBR（`Settings ▸ Build Tools ▸ Gradle ▸ Gradle JVM`）。

---

## 已知的坑

| 现象 | 原因 | 处理 |
|---|---|---|
| `Unrecognized VM option 'AllowEnhancedClassRedefinition'` | 用了普通 JDK | 不要设 `VOIDCORE_JBR=1` |
| 启动时 `latest.log` 被占用 | 上个进程没退干净 | `-Clean` |
| 端口 5005 被占 | 旧调试客户端还在 | `-Clean` 或 `-Port 5006` |
| IDEA 报 `HotSwap failed` | 改了不可换的东西 | 重启客户端，这是预期行为 |
| 改了常量但画面没变 | 常量被内联 | 让调用方重编译，或重启 |
