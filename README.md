# Void Core / 虚空核心

Minecraft **1.21.1** + **NeoForge 21.1.249** 的 AE2 联动模组：把「物质吞吐速度」换成「虚空联系度」，
直接为 ME 网络供能。硬依赖 **Applied Energistics 2 19.2.x**（`compileOnly`，不打包）。

- modId：`voidcore`（显示名 `Void Core`）
- 包名：`dev.voidcore`
- 许可：MIT（见 `LICENSE`）

## 文档在哪

⚠ **本文件只讲怎么跑起来。** 设计/计划/交接文档已全部整理进 `docs/`：

| 想知道 | 看 |
|---|---|
| **所有文档的索引与分类标准** | [`docs/INDEX.md`](docs/INDEX.md) ← **从这里开始** |
| 产品到底要什么（原始需求，唯一产品权威） | [`规划.txt`](规划.txt) |
| 计划与技术权威 | [`docs/plan/PLAN_V2.md`](docs/plan/PLAN_V2.md) |
| 现在什么状态 | [`docs/plan/STATUS.md`](docs/plan/STATUS.md) |
| 接下来做什么、什么不能碰 | [`docs/plan/ROADMAP.md`](docs/plan/ROADMAP.md) |
| 架构决策清单 | [`docs/design/ARCH_DECISIONS.md`](docs/design/ARCH_DECISIONS.md) |

> **注意权威层级**（2026-11-30 核实）：
> - **产品规则**以 `规划.txt` 为唯一权威
> - **计划与技术**以 `docs/plan/PLAN_V2.md` 为权威
> - `docs/archive/PLAN.md` 是 v1.0 早期版本，**已被 `PLAN_V2.md` 正式降级为历史技术参考**，
>   产品规则部分过时（其 AE2 集成实测部分仍有效）。旧版本 README 曾误称它是「唯一权威」。

## 构建

```sh
# Windows
gradlew.bat build

# Linux / macOS
./gradlew build
```

产物 `build/libs/voidcore-0.1.0.jar`（`archivesName = mod_id`）。

> 首次构建要走 NeoForm 反编译，耗时可达 10–30 分钟（网络慢时更久），请给足超时。
> 项目路径含中文时若反编译失败，把整个目录复制到纯 ASCII 路径（例如 `%TEMP%\voidcore-build`）再构建。

## 本地运行（必须有 AE2）

`runClient` / `runServer` 需要把 AE2 及其前置 **GuideME** 放进 `run/mods/`：

- `appliedenergistics2-19.2.20.jar`（AE2 19.2.x，与 `gradle.properties` 的依赖版本一致）
- `guideme-21.1.x.jar`（AE2 的 UI 前置，AE2 自身不带）

`runData` 不需要 AE2。`runServer` 首次启动需先建 `run/eula.txt`（`eula=true`）。

## 目录

- `src/main/java/dev/voidcore/VoidCore.java` — `@Mod` 主类：DeferredRegister 挂 mod bus、config 注册
- `src/main/java/dev/voidcore/VoidCoreConfig.java` — 15 个配置项（PLAN §5.3）
- `src/main/java/dev/voidcore/registry/` — 方块 / 物品 / 方块实体 / 容器 / 数据组件 / 创造模式标签 / 能力
- `src/main/java/dev/voidcore/logic/` — `CoreMath`（纯函数手感公式）、`CoreLink`、`NodeIds`（节点 id 解析）
- `src/main/java/dev/voidcore/modifier/` — 数值因子系统（`FactorRegistry` / `ModifierCollector` / `MergeRule`）
- `src/main/java/dev/voidcore/upgrade/` — 升级树加载、校验、购买闸门、快照、网络同步
  - `upgrade/layout/` — `TreeLayout`：分层 DAG 布局（纯 JDK，可单测）
- `src/main/java/dev/voidcore/block|blockentity|item|menu|client|event|parts/` — 玩法实现
- `src/main/resources/assets/voidcore/` — 语言文件、方块状态与模型
- `src/main/resources/data/voidcore/voidcore/upgrade_node/` — **142 个升级节点 JSON**（数据驱动，改这里不用改代码）
- `src/main/resources/META-INF/neoforge.mods.toml` — 1.21.1 形态的元数据（`modLoader="javafml"` 必须有）
- `tools/` — 开发脚本（生成节点、校验、渲染预览图、文档归档），见 `docs/plan/DEV_SCRIPTS.md`
- `docs/` — 全部文档，入口 `docs/INDEX.md`

> 旧版本 README 提到的 `logic/UpgradeTree`（硬编码节点表）**已删除**，
> 升级树现在完全由 `data/voidcore/voidcore/upgrade_node/*.json` 驱动。

## 注意

- `neoforge.mods.toml` 里的 `${...}` 由 `processResources` 在打包时展开（Groovy 模板），
  所以该文件里**除了要展开的占位符，不要写任何其它 `${}` 文本**。
- `gradle.properties` 必须保持纯 ASCII（Gradle 按 ISO-8859-1 读该文件）。
- AE2 只是 `compileOnly`：不要把它打进 jar，也不要在 `src/main/resources` 里复制它的资源。
