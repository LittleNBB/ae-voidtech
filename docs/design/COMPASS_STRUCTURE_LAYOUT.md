# 晨昏罗盘结构坐标
> **时效：A 现行** · 复核 2026-12-06 · 基准 `cc8eae2`
>
> 与代码**逐值吻合**（49³ / 69×64×52 / 36×71×72、球心、控制器偏移 `(-6,-33,14)`、4272/2684/854）。本文件是多方块结构的权威坐标来源。
> 见 `docs/DOC_STATUS_POLICY.md` §二。


分色图用于定位原地图的环。图上的颜色标示提取区域，方块材质以模组蓝图为准。球心位于地图坐标 `(-749, 21, 53)`。游戏内以放置的虚空核心为原点，球体与两个环一起沿用球体的水平配向。 [原作「晨昏罗盘」](https://www.orangemc.com/builds/38)

![提取时的环形分色图](../images/structure/compass-ring-selection.png)

| 图中位置 | 模组结构 | 模板尺寸（格） | 模板内球心 |
| --- | --- | --- | --- |
| 蓝色球体和金色纹路 | [中央球体](../../src/main/resources/data/voidcore/structure/void_core_sphere.nbt) | 49 × 49 × 49 | `(24, 24, 24)` |
| 黄绿色斜环 | [物质转换环](../../src/main/resources/data/voidcore/structure/matter_conversion_ring.nbt) | 69 × 64 × 52 | `(33, 32, 27)` |
| 红色斜环 | [虚境编织环](../../src/main/resources/data/voidcore/structure/void_weaving_ring.nbt) | 36 × 71 × 72 | `(16, 35, 36)` |

红环沿原地图提取 4,235 个格位。147 格与物质转换环重合，沿用同一格的方块和朝向。其中 136 格是物质转换导轨，11 格是物质转换锚块。青色环和底部木结构供辨认原地图。

## 编织环设备

| 构件 | 数量 | 位置与用途 |
| --- | ---: | --- |
| 虚境编织框架 | 3,026 | 支撑环带 |
| 虚境编织线束 | 1,062 | 沿环形成交织纹路 |
| 虚境编织耦合器 | 12 | 两处交会各装两组三连件，衔接共享轨段 |
| 虚境相位校准器 | 24 | 四处校准站，每处在环的两面各装三块 |
| 虚境编织环控制器 | 1 | 球心相对坐标 `(-6, -33, 14)`，模板朝南。空手右键查状态，手持虚空结晶右键投入 |

37 个新增设备都装在环旁的空位，编织环的必需格位总数为 4,272。已有早期版时，终端会列出剩余设备。补齐设备和朝向后可投入结晶，编织进度达到 100% 时开放联系度超限。

物质转换环有 2,684 个必需格位和 854 个补装衬板。衬板选自最初提取的原环轮廓，填在原双轨的空格里。与编织环的 51 个潜在冲突格留给编织环，两个结构可以按同一组坐标合建。

## 提取资料

工作区的 `art-workspace/voidcore-multiblock-refs/compass-extraction/` 存放原地图采样、原始选区、拟合参数、分色图和红环导出脚本。体素数组按 X、Y、Z 排列，`source.npz` 中的 `center` 和 `margin` 用于换算世界坐标。

| 文件 | 用途 |
| --- | --- |
| `source.npz` 与 `states.json` | 以原地图球心为中心的 141³ 格采样和方块状态表 |
| `camera_grouped.png` 与 `orthogonal.png` | 分色图和正投影视图 |
| `original-selection.npz` | 首次提取时的球体和物质转换环选区 |
| `ring_extraction.json` 与 `weaving-extraction.json` | 黄绿环与红环的裁切参数 |
| `weaving-selection.npz` | 红环的原始坐标选区 |
| `weaving-hardware-layout.json` | 37 个设备相对球心的坐标与朝向 |
| `void_weaving_ring-base.nbt` | 新增设备前的红环蓝图，用于验证补装路径 |
| `export-weaving-ring.py` | 读取归档采样和现有转换环蓝图，导出红环 NBT 并核对交会格位 |
| `matter_conversion_ring-structural.nbt` 与 `export-matter-infill.py` | 归档转换环原有的必需格位，从原组选区恢复两轨之间的衬板 |

在模组仓库根目录用 pwsh 重建蓝图与预览。先更新红环，再重新排除转换环衬板的交会格。

```powershell
$compassArchive = '../art-workspace/voidcore-multiblock-refs/compass-extraction'
python (Join-Path $compassArchive 'draw-weaving-hardware.py')
python (Join-Path $compassArchive 'export-weaving-ring.py')
python (Join-Path $compassArchive 'export-matter-infill.py')
python (Join-Path $compassArchive 'verify-compass-layout.py')
python (Join-Path $compassArchive 'render-weaving-ring.py')
```
