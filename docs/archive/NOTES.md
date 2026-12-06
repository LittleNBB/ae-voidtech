# void-core 开发笔记（M1 框架）

> **时效：E 已废止** · 记录 2026-11-25 · 复核 2026-12-06
>
> 🔴 M1 时期的开发笔记。文中「先读 PLAN.md（设计权威）」**已失效** —— PLAN.md 已降级归档。
> 技术栈章节（NeoForge 1.21.1 / Java 21 / AE2 19.2.20）仍准确，但已在 `STATUS.md` §二 维护。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> 给后续 agent / 自己：先读本文件，再读 `docs/archive/PLAN.md`（设计权威），再读代码。
> 当前状态（2026-11-25）：**M1 框架已跑通**（注册 → 仪式 → 接 AE 网直出 → 投料/联系度 → 升级占位 → 面板绑定/GUI），`build` 绿、`runServer`/`runClient` 冒烟通过。

## 1. 技术栈（已钉选，不要改）

| 项 | 值 |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249 |
| moddev 插件 | 2.0.144 |
| Gradle wrapper | 9.2.1 |
| JDK | 21（Temurin 21.0.13.1），路径 `C:\Users\X3259\.jdks\jdk-21.0.13.1+2` |
| AE2 | 19.2.20，Maven Central `org.appliedenergistics:appliedenergistics2:19.2.20`（**完整 jar**，不是 `:api`），compileOnly |
| GuideME | 21.1.1（AE2 运行期硬依赖） |
| mod id / 包 | `voidcore` / `dev.voidcore` |

## 2. 本机构建环境（踩过的坑，照做即可）

- `gradle/wrapper/gradle-wrapper.properties`：`distributionUrl` 已换腾讯镜像 `https\://mirrors.cloud.tencent.com/gradle/gradle-9.2.1-bin.zip`，`networkTimeout=120000`（services.gradle.org 直连会 10s 超时）。
- `GRADLE_USER_HOME=X:\dsh-cc-migrated\gradle-caches`：wrapper dists 实际缓存在这里，不是 `~/.gradle`。
- `gradle.properties` 关键项（不要删）：
  - `org.gradle.java.installations.paths=C:/Users/X3259/.jdks/jdk-21.0.13.1+2`（foojay 自动下载走不通，JDK21 是手动装的）
  - `org.gradle.jvmargs=-Xmx3G -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true`
  - `systemProp.http.proxyHost=127.0.0.1` / `systemProp.http.proxyPort=7890` / 同理 https（系统代理；Java 直连 maven.neoforged.net 会超时，PowerShell 走 WinINET 代理所以能通）
- 构建一律用 `mc_gradle`（tool），不要 shell 里直接 `gradlew`。
- 首次 `runServer` 会下载 790MiB 资源并生成 `run/server.properties`、`run/world`，属正常。

## 3. 运行期准备

- `run/mods/` 必须有：`appliedenergistics2-19.2.20.jar`、`guideme-21.1.1.jar`（源文件在项目外层 `_artifacts\`，已拷过一份）。
- `run/eula.txt` = `eula=true`。
- 冒烟：`mc_gradle runServer`（等日志出现 `Done (x.xxxs)!` 后手动停）、`mc_gradle runClient`（到主菜单即可）。
- 日志：`run/logs/latest.log`（最后一次运行，会被覆盖）。

## 4. 代码地图（M1）

```
src/main/java/dev/voidcore/
  VoidCore.java            主类 + FMLCommonSetupEvent（setBlockEntity 绑定 ticker）
  VoidCoreConfig.java      15 个 config 键 + Params.fromConfig()
  registry/                7 个 DeferredRegister（blocks/items/BE/menus/components/creative/capabilities）
  block/VoidCoreBlock     普通方块；PowerCoreBlock 继承 AEBaseEntityBlock
  blockentity/PowerCoreBlockEntity  AENetworkedBlockEntity：tick 公式、injectPower、NBT、卡槽、addAdditionalDrops
  event/GenesisHandler     左键三层压缩仪式（Flux 式：基岩-below(2)、材料-below()、黑曜石-pos；先 removeBlock 后扣料、弹出掉落物）
  logic/CoreMath           九步公式（PLAN §5.3）
  logic/UpgradeTree        节点表 + 占位成本（flint×1）+ 等级效果
  logic/Payments           ME 优先、背包回退；先全量 SIMULATE 再 MODULATE
  logic/CoreLink           DataComponent 值（维度+坐标）
  menu/PowerCoreMenu       8 个 ContainerData；clickMenuButton 升级；stillValid 用 BE 维度
  client/                  菜单屏幕注册 + PowerCoreScreen（纯 fill/drawString）
  item/VoidCorePanelItem   绑定核心 / 打开 GUI
```

资源要点：零 PNG，模型引用原版贴图；数据包目录 1.21.1 单数（`recipe/`、`loot_table/`、`tags/item/`、`tags/block/`）；`neoforge.mods.toml` 依赖 `type="required"`。

## 5. 不变式（改代码前必读）

- 方块实体必须 `AENetworkedBlockEntity`；ticker 在 `FMLCommonSetupEvent` 里 `setBlockEntity(...)` 绑定，否则 `newBlockEntity` NPE。
- 能量输出：`grid.getEnergyService().injectPower(ae, Actionable.MODULATE)`，返回余量，不缓存 AE。
- ME 取物：`grid.getStorageService().getInventory().extract(AEItemKey.of(stack), n, mode, IActionSource.ofPlayer(p))`；先 SIMULATE 全查再 MODULATE。
- NBT：`saveAdditional` 可覆写，**`loadAdditional` 是 final**，覆写 `loadTag`。
- 网格节点 capability：`AECapabilities.IN_WORLD_GRID_NODE_HOST` 必须我们为 `POWER_CORE` 自己注册（AE2 只注册自己的 BE 类型）。
- 升级/按钮：`AbstractContainerMenu#clickMenuButton`（vanilla 包），不写自定义网络包；GUI 无 Slot。
- 面板：`voidcore:core_link` DataComponent 存 `CoreLink(ResourceKey<Level>, BlockPos)`；`useOn` 绑定、`use` 开菜单。
- `PowerCoreBlock#useItemOn` 必须让面板物品先走 `super`，否则会被 `feed()` 当燃料销毁。
- 用户口径：**M1 内容占位**——升级成本全 `minecraft:flint`×1、原理文本“占位文本”，不做数值调优。

## 6. 已知限制 / M2 清单

- AE 自动支付（S7）与 FE 兼容卡（S8）只留了接口/字段，未实装：卡本身可合成，但 M1 **没有插入途径**（GUI 卡槽是 M2 的事）；`feed()` 已显式拒收面板与兼容卡，避免右键被当燃料烧掉。装卡后的模式切换逻辑已接，但 FE 输出尚未产生。
- 跨维度面板：`stillValid` 已改用 BE 维度，但跨维度距离语义按「不做距离判定」处理。
- `ClientSetup` 的 `EventBusSubscriber.Bus.MOD` 有弃用警告（不影响运行，M2 清理）。
- 升级树 idle/module 节点已登记但 locked（M3 多方块用）。
- 破坏基岩、白洞、多方块均未实装（M3/M4）。
- 生存获取链：S2 仪式已通；`void_core` 目前无其它获取途径（M1 允许创造取得）。

## 7. 下一步建议

1. M2：FE 兼容卡真正输出 + AE 自动支付 + 升级文本/数值填真。
2. 进游戏按 PLAN §3.1 V6–V9 手动验收一次（仪式、投料涨落、接网发电、面板升级/绑定校验）。
3. 若要发布：`gradlew build` 产物在 `build\libs\voidcore-0.1.0.jar`，运行需 AE2 19.2.20 + GuideME 21.1.1 同装。

## 8. M1 验证记录（2026-11-25）

- `build`：BUILD SUCCESSFUL，jar `build\libs\voidcore-0.1.0.jar`（约 64KB）。
- `runServer`：Mod List 含 `Void Core 0.1.0 (voidcore)` + `ae2 19.2.20` + `guideme 21.1.1`；`Loaded 1784 recipes`；`Done (6.318s)`；无 voidcore 异常；`run/config/voidcore-common.toml` 生成。
- `runClient`：到主菜单，资源加载无缺模型/崩溃报错。
- 静态验收（D 环）：V1–V10 全过（V10 的「重启持久化」仅静态）；U1/U3/U4/U5/U6 闭环，U2（AE2 基类是否吞面板右键）留给进游戏第一次右键验证。
- 已修：跨维度 `stillValid`、`DATA_COUNT` 8→9（M2 加 module 行不越界）、`feed()` 拒收面板/兼容卡。
