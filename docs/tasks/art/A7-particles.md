# A7 — 粒子与动画特效

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **依赖**：无
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

按「四类反馈触发器」补齐粒子特效，让玩家操作有反馈感。

---

## 现状（实测）

**已有的特效**：

| 行为 | 特效 | 位置 |
|---|---|---|
| 侵蚀领域展开 | 有粒子 | `armor/VoidErosionPulse.java`（596 行）|
| 手杖斩波 | 有特效 | `wand/VoidSlashService.java` + `void_slash_0/1/2` 三帧模型 |
| 传送门 | 有雾 | `armor/portal/` |

**完全没有特效的**：

| 行为 | 现状 |
|---|---|
| 吞噬物品 | 无 |
| 发电运行 | 无 |
| 里程碑达成 | 无 |
| 升级完成 | 无 |

---

## 必读文件

```
src/main/java/dev/voidcore/armor/erosion/VoidErosionPulse.java          现有粒子实现，作参考
src/main/java/dev/voidcore/blockentity/PowerCoreBlockEntity.java 吞噬/发电逻辑（3653 行，只看相关段）
src/main/java/dev/voidcore/wand/VoidSlashService.java            斩波特效
src/main/java/dev/voidcore/armor/portal/VoidPortalService.java   传送门
src/main/resources/assets/voidcore/textures/block/void_slash.png 斩波贴图
```

---

## 改造要求

### 四类反馈触发器

| # | 触发器 | 应有表现 | 建议实现 |
|---|---|---|---|
| 1 | **吞噬物品** | 物品被吸入的粒子流 | 物品实体位置向核心聚拢的粒子 |
| 2 | **发电运行** | 核心运转感 | 核心表面周期性脉冲粒子 |
| 3 | **里程碑达成** | 重要节点反馈 | 光环扩散 / 爆发 |
| 4 | **升级完成** | 购买成功反馈 | 终端节点闪光 |
| 5 | 传送门使用 | 传送瞬间爆发 | 已有雾，补粒子 |

### 实现方式

用原版 `ParticleOptions`，不引入新粒子类型（除非必要）。

参考 `VoidErosionPulse` 的现有做法。

---

## 技术要求

1. **性能**：粒子数量要控制。大量粒子时测试帧率
2. **服务端 vs 客户端**：粒子只在客户端生成（`Level.addParticle` 在客户端侧）
3. 不要在 `tickServer` 里发粒子包（会占带宽）

---

## 验收标准

- [ ] 四类触发器都有可见反馈
- [ ] 大量粒子时帧率不明显下降（建议 < 200 粒子同时在屏）
- [ ] `mc_gradle build` 通过
- [ ] **重要成果给画面**：截图或录制 GIF 给用户看

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 在服务端发粒子 | 服务端 `addParticle` 无效果，必须客户端侧 |
| 粒子刷屏 | 每 tick 生成会瞬间爆量，用计数或概率控制 |
| 不要用 `sendParticles` 广播给所有人 | 除非确实需要其他玩家看到 |
