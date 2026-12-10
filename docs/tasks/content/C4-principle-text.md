# C4 — 原理文本上屏（P1）

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **优先级**：P1
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

玩家点开升级节点时，能看到「这个升级在讲什么」，而不是只有数字。

---

## 现状（实测）

| 项 | 状态 |
|---|---|
| `principleKey()` 定义 | `logic/Upgrade.java:51` |
| `principleKey()` 调用 | **0 次** |
| 节点 JSON 的 `note` 字段 | 有内容（如「联系深度 1：联系度 +0.25」）但**不上屏** |
| lang 里「占位文本」 | **16 条** |

**玩家点开节点只能看到**：时代、效果数值、前置条件。**看不到解释。**

---

## 必读文件

```
src/main/java/dev/voidcore/client/UpgradeNodeDetails.java     :135 describe 方法（界面渲染）
src/main/java/dev/voidcore/logic/Upgrade.java                 :51 principleKey
src/main/resources/assets/voidcore/lang/zh_cn.json            16 条「占位文本」
src/main/resources/assets/voidcore/lang/en_us.json
src/main/resources/data/voidcore/voidcore/upgrade_node/       note 字段
```

---

## 改造要求

### 1. 先决定文案来源

两个候选：

| 来源 | 优点 | 缺点 |
|---|---|---|
| **节点 JSON 的 `note`** | 数据包里已有内容，作者改 JSON 就能改文案 | 只在数据包里，lang 里没有 |
| **`principleKey()` → lang** | 支持多语言 | 143 个节点要写 143×2 条文案 |

**建议用 `note`**：
- 143 个节点已有 note，不用重写
- 数据驱动，符合项目「内容数据化」的方向
- 缺点是多语言只能靠数据包作者自己写

**但要注意**：如果 `note` 直接上屏，英文环境下会显示中文。需要确认用户接受。

### 2. 在 `UpgradeNodeDetails.describe` 里加显示

当前 `describe` 方法构造 `List<Row>`，每行是一个 `(Component, Tone, nodeId)`。

加一行显示 note：

```java
// 在合适位置加
if (!node.note().isBlank()) {
    rows.add(new Row(Component.literal(node.note()), Tone.MUTED, null));
}
```

**注意位置**：应该放在效果数值之后、前置条件之前（解释为什么有这个效果）。

### 3. 补全 16 条「占位文本」

lang 里这些键：

```
voidcore.upgrade.ae_extract.1 = 占位文本
voidcore.upgrade.bandwidth.1/2/3 = 占位文本
voidcore.upgrade.chemical_input.1 = 占位文本
voidcore.upgrade.contact.1/2/3 = 占位文本
voidcore.upgrade.fluid_input.1 = 占位文本
voidcore.upgrade.idle.1/2 = 占位文本
voidcore.upgrade.module.1 = 占位文本
voidcore.upgrade.nuclear_input.1 = 占位文本
voidcore.upgrade.output.1/2/3 = 占位文本
```

**注意**：这些键名（`bandwidth` / `contact` / `idle` / `module` / `output`）**不是当前节点 id**，是旧世代的键。它们可能是 C8 任务要清理的孤儿键。

**先确认**：这 16 条是否真的被引用。如果没被引用，它们属于 C8 的清理范围，本任务不用管。

---

## 技术要求

1. 文本要换行适配（`UpgradeNodeDetails` 的行宽有限）
2. 长文本要截断或换行，不能溢出面板
3. 中文/英文都要测

---

## 验收标准

- [ ] 玩家点开节点能看到一句解释
- [ ] 解释文本不溢出面板
- [ ] 无「占位文本」残留（或确认它们属于 C8 清理范围）
- [ ] `mc_gradle build` 通过
- [ ] **重要成果给画面**：渲染界面预览图给用户看

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| note 直接上屏的语言问题 | 数据包里的 note 是中文，英文环境会显示中文 |
| 面板溢出 | `UpgradeNodeDetails` 的行宽有限，长 note 会溢出 |
| 16 条占位文本可能是孤儿键 | 先确认引用关系，别白改 |
