# 任务卡总索引

> **给新会话的 agent 的第一句话**：
> 本项目的开发任务已拆成**独立任务卡文件**，一张卡 = 一次会话能完成的事。
> **只读你要做的那一张卡**，不需要读其它卡，也不需要全盘调查项目。

---

## 怎么用

1. 从下表选一个任务
2. **只读那一个 `.md` 文件**
3. 按卡里的「改造要求」做
4. 按「验收标准」检查
5. 更新卡内状态（⬜ → ✅）

---

## 美术任务（用户当前优先）

目录：`docs/tasks/art/`

| # | 文件 | 任务 | 工作量 | 说明 |
|---|---|---|---|---|
| A1 | [`A1-block-models.md`](art/A1-block-models.md) | 方块模型几何重做 | 大 | **17 个重做，5 个中央球体不能动** |
| A2 | [`A2-block-textures.md`](art/A2-block-textures.md) | 方块贴图精修 | 中 | 43 张，风格统一问题 |
| A3 | [`A3-item-icons.md`](art/A3-item-icons.md) | 物品图标重做 | 中 | 15 张，**建议最先做** |
| A4 | [`A4-armor-textures.md`](art/A4-armor-textures.md) | 装甲贴图 | 中 | 2 张层贴图 64×32 |
| A5 | [`A5-wand-icons.md`](art/A5-wand-icons.md) | 手杖与插件图标 | 小 | 4 张，最容易 |
| A6 | [`A6-gui-unify.md`](art/A6-gui-unify.md) | GUI 面板视觉统一 | 中 | 三套界面 |
| A7 | [`A7-particles.md`](art/A7-particles.md) | 粒子与动画特效 | 中 | 四类触发器 |
| A8 | [`A8-sounds.md`](art/A8-sounds.md) | 音效接入 | 小 | 无 sounds.json |

**建议顺序**：A3 → A5 → A4 → A1 → A2 → A6 → A8 → A7

理由：先做纯贴图（不碰代码、风险低、见效快），A1 要改模型 JSON 放后面，A6/A7 要碰渲染代码最后。

---

## 内容优化任务（稍后做）

目录：`docs/tasks/content/`

| # | 文件 | 任务 | 工作量 | 优先级 |
|---|---|---|---|---|
| C1 | [`C1-recipes.md`](content/C1-recipes.md) | 13 个物品补配方 | 中 | **P0** |
| C2 | [`C2-armor-stats.md`](content/C2-armor-stats.md) | 装甲材质数值 | 小 | **P0** |
| C3 | [`C3-cost-curve.md`](content/C3-cost-curve.md) | 升级树成本曲线重排 | 大 | P1 |
| C4 | [`C4-principle-text.md`](content/C4-principle-text.md) | 原理文本上屏 | 中 | P1 |
| C5 | [`C5-cap-bonus.md`](content/C5-cap-bonus.md) | 修复 cap_bonus 断链 | 中 | P1（需决策）|
| C6 | [`C6-validator.md`](content/C6-validator.md) | 校验器可见性 + 对齐 | 小 | P1（建议最先）|
| C7 | [`C7-english-text.md`](content/C7-english-text.md) | 英文文案重写 | 中 | P2 |
| C8 | [`C8-orphan-lang.md`](content/C8-orphan-lang.md) | 孤儿 lang 键清理 | 小 | P3 |

**建议顺序**：C6 → C1 → C2 → C4 → C3 → C5 → C7 → C8

---

## 全局约束（每张卡都适用，只读一次）

| 项 | 值 |
|---|---|
| 项目根 | `X:\AI\AI对话\我的世界模组开发\void-core` |
| MC / 加载器 | 1.21.1 / NeoForge 21.1.249 |
| Java | 21（toolchain） |
| 主代码 | 209 文件 / 51,546 行 |
| 测试 | 81 文件 / 1,357 个 `@Test` |
| 升级节点 | 143 个 json |
| 方块 | 22 个 |
| 物品 | 35 个 |
| 配方 | 19 个（全是方块） |

### 铁律

1. **构建必须用 `mc_gradle` 工具**（`task=build`），不要 shell 里跑 `gradlew`
2. **开发在隔离工作区**（git worktree + 分支），不直接改 main
3. **代码注释用中文**，回复用中文
4. **改数值必须验到实际效果**，不能只验「扣料 + 等级 + 1」
5. **不要动 `gradle.properties` 的 `file.encoding=GBK`**
6. **主代码禁止 `import mekanism.*`**
7. **文档大量过期**，除任务卡外的 `docs/` 内容只当线索，结论以代码为准

### 色彩规范

所有美术资源用 `client/VoidPalette.java` 的 AE2 七色调色板，**不引入新色**。

---

## 需要用户决策的点（卡里已标注）

| 任务 | 待决策 |
|---|---|
| C2 装甲数值 | 完全免伤 vs 高防御？ |
| C5 cap_bonus | 上限语义用哪个方案？ |
| A6 GUI | 「代码绘制」是有意设计还是待改？ |
| A8 音效 | 音效素材从哪来？ |

**这些点没确认就动手，做出来可能不是用户要的。**

---

## 两个待处理的悬案

### 1. 虚空质核分支

`feature/void-mass-core`：
- 落后 main 8 个提交
- 工作全未提交（6 改 + 18 新文件）
- 分支 HEAD `438790d` 单独检出**编译不过**（引用不存在的 `ModMenus.VOID_MASS_CORE`）
- 首版生产链 95%、面板 25%、无配方无贴图

**合并前需要先修好**。

### 2. 中央球体 5 个方块的裁决

A1/A2 卡里已写明**不能动**这 5 个。依据是用户 2026-12-05 的原话裁决。

如果用户改主意想重做，需要先更新 A1/A2 卡。

---

## 历史版本

| 日期 | 变更 |
|---|---|
| 2026-12-10 | 拆分为 16 个独立任务卡文件（原先集中在 `ART_TASKS.md` / `CONTENT_TASKS.md` 两个大文件） |
