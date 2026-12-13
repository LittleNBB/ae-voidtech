# 虚空手杖斩波续接 · 2026-12-13

已在隔离工作树 `C:/Users/X3259/.codex/worktrees/void-wand-rift/void-core` 完成第一版，detached HEAD `826a0b9`。未暂存、提交或合并。继续前用 `git status -sb` 核对。主目录有独立的语言和渲染改动，保留原样。游戏内验证由用户进行。

## 操作和实现

- `item/VoidWandItem` 保存起手目标、面、潜行和手杖。少于 6 tick 的点按在松手时执行原有转化或还原。长按未划动、切换、取消、缺包不改方块。挥动优先于点按，未装距离插件不能发射。
- `wand/VoidSlashClient` 和 `logic/VoidSlashGesture` 记录起止视线。划过 5° 后按任意角度形成裂口，快划沿三维角平分线发射。停稳 2 tick 后锁角并可移动视角微调。`wand/VoidSlashNetwork` 在原版松手包之前传最终意图，服务端校验会话并向附近玩家同步发射。
- `logic/VoidSlashSweep` 和 `wand/VoidSlashPath` 供两端共用。裂口长 2 格，通常出现在眼前 2 格，遇近墙会提前停下。以 1 格/tick 飞行，每颗距离插件增加 4 格，最多 16 格。整条线段碰撞后停止，3 tick 弥合。`wand/VoidSlashService` 只判定裂口及走过的拖痕，排除施放者，复用 `VoidSlashBlock.affect` 的伤害、冻结和去重。保留旧方块注册兼容存档，斩波不写入地形。
- `wand/VoidSlashRenderer` 与 `shaders/core/void_slash` 绘制暗边、流动雾白虚空和双层拖痕。暂按成功释放一次扣 1 颗虚空结晶，创造、预览和取消免耗。收费、起划阈值、近墙表现待用户体验后确认。

## 验证与下一步

- 修复了 4.9° 到 5.1° 被抖动过滤误判点按、拖痕从眼睛起算、近墙过早消失和插帧超出已检查区间的问题。
- 使用 JDK 21 执行 `.\gradlew.bat --offline check --console=plain` 成功。1449 项中通过 1448，原有 `LayoutDumpTest` 跳过 1 项。新增 12 项手势、7 项扫掠全部通过。两种语言 JSON 与着色器资源通过检查。
- `build/rift-probe` 为本地忽略目录。`PacketProbe` 验证点按、挥斩、飞行包编码往返。`RiftProbe` 直接调用实际顶点生成代码及 GLSL，在 RTX 4060 离屏绘制。`void-slash.mp4` 为正面与侧面四分之一速预览，未启动游戏。
- 待用户实机核对箱子或工作台上点按与快划、锁角微调、取消与扣费、斜向擦墙及多人视角。关注高延迟下松手与发射之间的间隔，以及两端对移动障碍判定的差异。
