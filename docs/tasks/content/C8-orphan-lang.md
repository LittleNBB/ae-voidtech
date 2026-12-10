# C8 — 孤儿 lang 键清理（P3）

> **状态**：⬜ 未开始 ｜ **工作量**：小 ｜ **优先级**：P3（不影响玩家，只影响维护）
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

删掉 lang 里指向不存在节点的死键。

---

## 现状（实测）

- `zh_cn.json` 和 `en_us.json` 各有 **623 键**
- 其中 **125 个孤儿键**指向不存在的节点

**孤儿键样本**：
```
voidcore.upgrade.bandwidth.1
voidcore.upgrade.contact.1  ~ .12
voidcore.upgrade.contact_1  ~ .12
voidcore.upgrade.idle.1/2
voidcore.upgrade.module.1
```

这些是**旧世代**的键（`contact_1`、`bandwidth` 这些 id 在现在的 143 个节点里不存在）。

---

## 必读文件

```
src/main/resources/assets/voidcore/lang/zh_cn.json        623 键
src/main/resources/assets/voidcore/lang/en_us.json        623 键
src/main/resources/data/voidcore/voidcore/upgrade_node/   143 个真实节点 id
src/main/java/dev/voidcore/client/UpgradeNodeDetails.java 看代码怎么拼键名
```

---

## 改造要求

### 1. 先确认代码怎么拼键名

`UpgradeNodeDetails.java:121` 附近，代码只拼 `nameKey() + ".name"`。

确认：
- 只用了 `.name` 还是也用了 `.desc` / `.1` / `.2` / `.3`
- 有没有别的类拼这些键

**这决定哪些键是「真的没引用」vs「我没找全」。**

### 2. 写脚本对比

对比逻辑：
```
lang 里所有 voidcore.upgrade.*.name 的键
  → 提取出节点 id
  → 看这个 id 在 143 个节点里存不存在
  → 不存在 = 孤儿
```

### 3. 删除孤儿键

**注意**：删之前先 `git grep` 一遍，确认真的没代码引用。

### 4. 保留「占位文本」

lang 里有 16 条值为「占位文本」的键，例如：
```
voidcore.upgrade.ae_extract.1 = 占位文本
voidcore.upgrade.bandwidth.1 = 占位文本
```

**这些不要删**——它们是 C4 任务要填成真实文案的（或者确认属于孤儿键后删）。

**先跟 C4 任务协调**，别两边都改同一个文件。

---

## 技术要求

1. JSON 格式必须保持合法（删键时注意逗号）
2. 中英文两个文件同步删
3. 删完跑构建确认无功能键被误删

---

## 验收标准

- [ ] 孤儿键清零
- [ ] 无功能键被误删（进游戏验证界面正常）
- [ ] 中英文键数一致
- [ ] `mc_gradle build` 通过
- [ ] 进游戏点开几个节点，确认名字显示正常

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 删错功能键 | 删之前 `git grep` 确认无引用 |
| JSON 逗号 | 删最后一个键时注意去掉前面的逗号 |
| 和 C4 冲突 | C4 要改 16 条「占位文本」，本任务可能要删它们，先协调 |
| 中英文不同步 | 两个文件要一起改，否则切换语言会出问题 |
