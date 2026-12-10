# C6 — 校验器可见性 + Java/Python 对齐（P1，建议最先做）

> **状态**：⬜ 未开始 ｜ **工作量**：小 ｜ **优先级**：P1（**节点编辑的安全网**）
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。
> **为什么建议最先做**：用户明确「节点后续还要新增和调整顺序」，这个不修，每次编辑节点都可能撞上静默隔离而无从排查。

---

## 一句话目标

节点校验出错时，日志能明确告诉你「哪个节点、什么原因」；Python 和 Java 校验器给出一致结论。

---

## 现状：两个已确认的缺陷

### 缺陷 1：隔离原因打不出来

实机日志（2026-12-09 23:47，GBK 编码）原文：

```
[voidcore] 升级节点校验失败：20 个错误 / 7 个警告 / 20 个隔离
[voidcore] 已隔离 20 个节点，其余节点正常工作
[voidcore] 当前升级树：gen=1 节点=123
```

**143 个节点，游戏里只有 123 个生效。但日志没说是哪 20 个、为什么。**

根因：`UpgradeNodeLoader.java:263-267` 的 `!candidate.ok()` 分支**只打数量**：

```java
if (!candidate.ok()) {
    VoidCore.LOGGER.error("[voidcore] 升级节点校验失败：{} 个错误 / {} 个警告 / {} 个隔离",
            candidate.errors().size(), candidate.warnings().size(),
            candidate.quarantined().size());     // ← 只有数量
} else if (!candidate.warnings().isEmpty() || !candidate.quarantined().isEmpty()) {
    candidate.quarantined().forEach((id, reason) ->
            VoidCore.LOGGER.warn("[voidcore]   隔离 {}：{}", id, reason));   // ← 有原因的日志在这里
}
```

**有错时静默，没错时啰嗦**——正好反了。

### 缺陷 2：Java 与 Python 校验器漂移

| 校验器 | 跑真实 143 节点数据 |
|---|---|
| `tools/dag_rules.py`（Python） | **0 错误 / 1 警告** |
| `UpgradeTreeValidator.java`（实机） | **20 错误 / 7 警告 / 20 隔离** |

Python 缺 3 条 Java 有的规则：`ruleEffects`、`ruleCategory`、`ruleCosts`。

所以 `tools/crosscheck_validators.py` 的交叉验证**无法发现真实问题**，形同虚设。

---

## 必读文件

```
src/main/java/dev/voidcore/upgrade/UpgradeNodeLoader.java        :239-290（apply 方法）
src/main/java/dev/voidcore/upgrade/UpgradeTreeValidator.java     1364 行，规则集
src/main/java/dev/voidcore/upgrade/UpgradeTreeSnapshot.java      快照结构
tools/dag_rules.py                                               Python 规则实现
tools/crosscheck_validators.py                                   交叉验证脚本
src/test/java/dev/voidcore/upgrade/CrosscheckParityTest.java      两侧一致性测试
```

---

## 改造要求

### 第一步：让隔离原因可见（最重要）

把 `quarantined().forEach(...)` 的日志提到两个分支都执行的位置。

改法示意：

```java
if (!candidate.ok()) {
    VoidCore.LOGGER.error("[voidcore] 升级节点校验失败：{} 个错误 / {} 个警告 / {} 个隔离",
            candidate.errors().size(), candidate.warnings().size(),
            candidate.quarantined().size());
    // 新增：逐条打印隔离原因
    candidate.quarantined().forEach((id, reason) ->
            VoidCore.LOGGER.error("[voidcore]   隔离 {}：{}", id, reason));
} else if (...) {
    // 保持原样
}
```

**改完进游戏看日志**，应该能看到 20 个节点的 id + 原因。

### 第二步：Python 补三条规则

对照 Java 的实现补到 `dag_rules.py`：

| Java 规则 | 位置 | Python 要补的 |
|---|---|---|
| `ruleEffects` | `UpgradeTreeValidator.java:227` | 未知因子 / 非法 op / 非有限值 / 越界 |
| `ruleCategory` | `:305` | category 缺失（warn）/ 非法（隔离） |
| `ruleCosts` | `:983` | item/tag 互斥、count > 0、重复项 |

**注意**：Python 的 `Issue` 类只有 `(level, code, message)`，没有 `node_id` 字段。补规则时注意这个差异。

### 第三步：对齐验证

跑交叉验证：

```powershell
python tools/crosscheck_validators.py
```

两侧对 143 个真实节点应给出一致结论。

---

## 技术要求

1. 日志级别：隔离是错误，用 `LOGGER.error`；警告用 `LOGGER.warn`
2. Python 侧 `dag_rules.py` 的规则函数签名是 `def rule_xxx(res, nodes: dict)`
3. 交叉验证测试 `CrosscheckParityTest` 会比对两侧输出，改完要过

---

## 验收标准

- [ ] 实机日志打印出全部 20 个隔离节点的 id 与原因
- [ ] Python 校验器对真实数据报出与 Java 相同的错误
- [ ] `CrosscheckParityTest` 通过
- [ ] `mc_gradle build` 通过
- [ ] 交付报告里附上「那 20 个隔离节点是什么」的清单

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 日志编码 | 实机日志是 GBK，用 `[System.Text.Encoding]::GetEncoding(936)` 读 |
| Python Issue 类 | 没有 `node_id` 字段，补规则时消息里要自带节点 id |
| 不要为了对齐而降低 Java 严格度 | 方向是 Python 补齐，不是 Java 放松 |
| 隔离 ≠ 数据错误 | 20 个隔离可能是校验规则本身有问题，也可能是数据有问题。**先看到原因再判断** |
