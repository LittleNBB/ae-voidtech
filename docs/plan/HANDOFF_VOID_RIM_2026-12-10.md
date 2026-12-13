# 虚空雾边修复交接

原始记录更新于 2026-12-10。2026-12-11 的最新状态和下一步见文末“最新交接”，并以该节为准。用户准备开新对话继续修改。

## 目标与已对齐的外观

- 虚空方块保持用户喜欢的黑灰色雾边。边缘由柔和半透明光雾构成，具有喷枪晕染、充分羽化、缓慢流动和自然消散的效果，参考现有虚空传送门，尺寸更薄更小。
- 用户先前反复指出向内锯齿、粗糙颗粒、实体描边和整体外凸的问题。后续以用户截图中的实际观感为依据。
- 最新反馈包含棱边透出背景、倒 T 形拐角的雾边连接缺失，以及明显的直线边框。
- 虚空界膜已按此前要求改为雾白，保留原始 alpha。该部分已有工作应保留。

## 工作树快照

- 仓库为 `X:\AI\AI对话\我的世界模组开发\void-core`。
- 分支为 `main`，HEAD 为 `c895d94128a04967b0ac386dfb9a0f96bf3bc999`。
- 工作树包含大量既有修改和未跟踪文件，涉及装甲、传送门、语言资源、设计文档等并行工作。当前主线新增的代码修改仅涉及 `VoidSpaceModel.java` 和 `VoidSpaceView.java`，本交接文件也由本轮新增。
- 保留既有未提交修改、未跟踪资源和已有文件删除。提交、推送、打包等操作由用户明确授权。
- 游戏实测由用户执行。可进行编译、自动测试、只读源码检查和模型离线验证。
- 按最小必要范围继续修改。优先读取相关源码、截图和验证脚本。

## 本轮已完成的修改

### 恢复完整白色表面的遮挡

[VoidSpaceModel.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidSpaceModel.java)

上一轮 `featherMist` 把白色实体面向内缩 `1/16` 格，随后用外端 alpha 为零的透明边裙补齐。这直接造成棱边透空。本轮删除该内缩和透明边裙，白面恢复完整方形并走 solid 层。

同步收敛了相关结构，移除 `MistFace`、`MIST_ATTRIBUTES` 和 `Surface.outerMask`，`mist` 恢复保存完整面的 UV 分块。黑灰雾条仍由 translucent 层绘制，当前拼角算法和雾条贴图沿用进入本轮时的版本。

### 屏蔽虚空方块选中框

[VoidSpaceView.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidSpaceView.java:66)

新增 `hideSelectionOutline(RenderHighlightEvent.Block)`，目标为 `ModBlocks.VOID_SPACE` 时取消高亮事件。最新截图里围绕准星所在单块的细黑矩形包含原版选中轮廓，已核对 NeoForge 的 `LevelRenderer` 高亮入口。

这是根据用户对明显边框的反馈作出的实现决定，游戏观感仍待用户复验。

## 当前仍需处理

1. 倒 T 的立体凹角连接需要继续修复。本轮尚未调整 `innerJoin`、`outerJoin` 或 `shapeRim`。
2. 白面恢复完整遮挡后，离线预览中仍能看到较清晰的方块棱线。选中框处理覆盖细黑矩形，雾边本身的柔和度还需要改善。
3. 旧验证曾采用每像素理想透明排序，用户实机暴露了它遗漏的遮挡和转角问题。本轮增加了按四边形中心排序、透明深度写入和背面剔除的软件模拟，仍需结合真实渲染路径判断。

### 待验证的线索

- 在 `VoidSpaceModel.java` 约 145 行，`innerJoin` 对 `next != Cell.EXPOSED` 一律采用 `TRIM`。立体凹角处的 COVERED 边与相邻正面轮廓交汇时，可能裁掉了需要连接的一角。
- 雾条位于面法线外 `0.025/16` 格。不同法线的透明面在角落相交，四边形中心排序和透明深度写入可能影响交汇区域的显色。
- 恢复完整白面后，原贴图根部的有效 alpha 约为 `0.08…0.34`。白面与背景之间的颜色跳变仍可能穿过较淡的雾边形成直线，需要通过截面和实际合成结果定位。
- 上述三点为排查方向，继续修改前需用几何或渲染证据确认。

## 关键资源与现有实现

- [雾边模型 JSON](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/resources/assets/voidcore/models/block/void_space_rims.json) 按六面各四条存放 24 条雾边。外宽为 `2/16` 格，代码镜像生成内宽 `1/16` 格，每条预烘焙 18 个拼接变体。
- 邻格状态为 `EMPTY / EXPOSED / COVERED`。`getModelData` 根据所在面、面内相邻格与对角格选择边及拼接变体。
- `void_space_mist.png` 为完全不透明的 `64×1536`，24 帧，`frametime=4`。白面按世界坐标在四格范围连续采样并满亮。
- 主资源和 `resourcepacks/pale_void` 内的 `void_space_rim.png` 当前一致，为 `128×3072`，96 帧，每帧 `128×32`，`frametime=1`。本轮保持贴图内容。最小贴图 alpha 为 1，雾条外端顶点 alpha 为零。
- Minecraft 的 `MipmapGenerator` 对包含全透明像素的贴图应用 alpha 阈值，原实现因此使用最小 alpha 为 1 的贴图。顶点 alpha 在当前 NeoForge `VertexConsumer.putBulkData` 中确实参与计算。
- 当前 vanilla translucent shader 直接输出采样与顶点颜色的乘积，透明几何参与深度写入。考虑修改贴图或几何时应一并验证这些实际行为。
- 传送门参考位于 [void_portal.fsh](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/resources/assets/voidcore/shaders/core/void_portal.fsh:61) 和 [VoidPortalSurface.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidPortalSurface.java)。它们包含既有并行工作，可按需读取。

## 已验证结果

- 本轮 `gradlew.bat --console=plain --quiet compileJava processResources test` 成功。
- 随后再次执行 `gradlew.bat --console=plain --quiet test` 成功。
- 当前 XML 汇总为 319 份报告、1361 项测试，其中通过 1360、跳过 1、失败 0、错误 0。
- 编译输出包含 `ClientSetup` 中 `EventBusSubscriber.bus` 的既有弃用警告。
- `run.py` 成功使用 Minecraft `FaceBakery` 烘焙当前模型并重新导出 `quads.json`。六种布局的雾条数分别为 single 48、row 112、tee 108、turned 108、ceiling 108、corner 126。
- `check_fog.py` 当前在第 107 行失败，因为它仍要求每个白面含有透明边裙。该断言与本轮恢复完整白面的修改冲突，脚本需要更新。现有输出只能支持它执行到失败点之前的检查。
- 本轮的软件预览已生成并查看。游戏里的透明排序、观感与选中框效果仍待用户验证。

## 临时工具与截图

临时验证目录为 `C:\Users\X3259\AppData\Local\Temp\void-rim-check-1ejhjtuu`。

- `run.py` 编译并执行 `RimCheck.java`，使用 `build/classes/java/main` 和 `build/resources/main`，因此源码修改后先运行 `compileJava processResources`。
- `RimCheck.java` 导出真实烘焙模型的位置、UV、顶点 alpha、面方向和布局。
- `check_fog.py` 需要先更新白面相关断言，再用于当前版本。
- 新增 `render_depth.py` 按面方向剔除背面，将透明四边形按中心深度排序并模拟深度写入，生成 `depth-before.png`、`depth-after.png`、`depth-no-write.png` 和 `depth-comparison.png`。
- [合成对照图](/C:/Users/X3259/AppData/Local/Temp/void-rim-check-1ejhjtuu/depth-comparison.png) 从上至下为本轮进入时、恢复完整白面后、关闭透明深度写入的诊断模拟。图像为软件模拟。
- `render_fog.py` 为之前的逐像素透明排序预览，可作为历史验证材料。
- 本轮修改前备份为 `VoidSpaceModel.java.before-latest`、`VoidSpaceView.java.before-latest`、`void_space_rim.png.before-latest` 和 `quads-before-latest.json`，均在该临时目录。
- [最新实机截图](/C:/Users/X3259/AppData/Local/Temp/codex-clipboard-44679ee3-2f56-49d2-aa7a-000e4ac0e2c5.png) 展示透明棱边、角落和选中框。
- [早期红箭头截图](/C:/Users/X3259/AppData/Local/Temp/codex-clipboard-3160593f-589a-4b06-ac00-9cf75c71bdfa.png) 标出两处倒 T 凹角和右侧直线边框。
- [另一次失败外观](/C:/Users/X3259/AppData/Local/Temp/codex-clipboard-4095019e-df7f-49d9-ab39-6dea69b9468f.png) 展示早前的蓝色透空缝和清晰选中框。

常用命令在仓库根目录执行。

```powershell
.\gradlew.bat --console=plain --quiet compileJava processResources test
python C:/Users/X3259/AppData/Local/Temp/void-rim-check-1ejhjtuu/run.py
python C:/Users/X3259/AppData/Local/Temp/void-rim-check-1ejhjtuu/render_depth.py
```

## 新会话下一步

先读取本文件、当前 `VoidSpaceModel.java` 和最新截图，保留本轮完整白面的修复，重点定位三维凹角的雾条裁切与交汇。更新针对完整白面、立体凹角和真实透明绘制顺序的验证，再调整外观。完成后编译和测试，向用户清楚区分离线验证与游戏实测的结果。

## 2026-12-11 最新交接

本节覆盖上文中针对旧平面雾条模型的“当前仍需处理”和“新会话下一步”。上文保留作历史背景。最新目标是让虚空方块外露棱边被一圈窄而连续的暗色流体带包覆，流纹沿棱移动并连续转过拐角。用户明确区分了气态雾和流体感，认可当前平滑、连贯的流体外观，随后要求将宽度收至只比棱边宽一点。

### 当前实现与已确认的外观方向

- [VoidSpaceRimRenderer.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidSpaceRimRenderer.java) 从体素占用提取外露网格棱边，使用切片体积在 `AFTER_PARTICLES` 绘制。半径当前为 `0.12` 格，切片步长为 `0.01` 格。
- [void_space_rim.fsh](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/resources/assets/voidcore/shaders/core/void_space_rim.fsh) 以连续流体主体和较窄的表面流纹为基础，流动沿棱方向。主体宽度当前约为 `0.09` 格，噪声轻微扰动宽度。节点处混合相邻棱的流场。
- `ownsJunction` 使用距离和方向编号的严格顺序选唯一棱所有者。旧 epsilon 比较不具传递性，曾导致三条相邻棱互相剔除并留下转角缝。
- 边缘缓存核对当前区块和周围 8 个区块的 `LevelChunk` 对象身份，包含未加载邻区块的 `null`。世界卸载时清缓存，以覆盖边界卸载和快速重载后的旧拓扑。
- [VoidPortalRenderer.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidPortalRenderer.java) 在半透明区块层绘制返回后重绑门户离屏 `TextureTarget`，再绘制雾边。外围 `finally` 会重新绑定主画布。
- [VoidSpaceModel.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidSpaceModel.java) 继续提供完整不透明雾白表面，体积流体边缘由独立渲染器绘制。[VoidSpaceView.java](/X:/AI/AI对话/我的世界模组开发/void-core/src/main/java/dev/voidcore/client/VoidSpaceView.java) 仍负责隐藏虚空方块选中框。

### 验证状态与工作树

- 当前分支 `main`，`HEAD` 为 `c895d94128a04967b0ac386dfb9a0f96bf3bc999`，相对 `origin/main` ahead 49。工作树有大量装甲、传送门及资源相关的并行修改、删除和未跟踪文件。不要清理、覆盖、暂存、提交或回退它们。
- 最近一次 `compileJava processResources test` 已通过，完整命令如下。

```powershell
.\gradlew.bat --console=plain --quiet compileJava processResources test
```

- 离线数值检查 `check_flow_strict_order.py` 覆盖 single、row、tee、turned、ceiling、corner、diagonal 七种布局，共 73,152 个采样点，没有 owner gap 或外侧雾缝。转角流场权重连续，GameTime 周期、棱向平移和相机跨 16 格原点误差低于 `1e-13`。
- `run_volume.py` 使用当前 Java 切片网格和真实 GLSL，在本机 OpenGL 3.3 编译并绘制通过，生成正面、侧面、转角与 24 帧动画预览。临时目录为 `C:\Users\X3259\AppData\Local\Temp\void-rim-check-1ejhjtuu`，包含 `volume-front.png`、`volume-side.png`、`volume-corner.png` 和 `volume-flow-0.png` 至 `volume-flow-23.png`。预览显示收窄后的连续流体带。离线验证已完成，游戏内观感仍待用户确认。
- 旧 `check_fog.py` 仍断言白面应有透明边裙，与完整不透明白面实现冲突。不要把旧失败当作当前体积雾边回归。需要重用该脚本时先更新断言。
- 游戏实测由用户执行。不启动 `runClient` 或 `runServer`，不加载或修改存档。

### 新对话继续步骤

1. 先查看用户最新游戏截图或反馈，确认 `0.12` 格半径是否符合“只比棱边宽一点”，以及转角连贯性和流动方向。
2. 若需微调宽度，同步检查 `VoidSpaceRimRenderer.RADIUS`、着色器 `width` 和 shader JSON 的 `Radius` 默认值。保留当前连续流体主体与端点共享流场，不退回云团式气雾。
3. 根据用户实测反馈按最小范围修改，运行上方 Gradle 命令和 `python C:/Users/X3259/AppData/Local/Temp/void-rim-check-1ejhjtuu/run_volume.py`，重新查看正面、侧面、转角和动画帧。
4. 保留工作树里的其他并行修改，并在汇报中区分离线预览和用户的游戏实测。
