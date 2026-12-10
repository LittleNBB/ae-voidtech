# C7 — 英文文案重写（P2）

> **状态**：⬜ 未开始 ｜ **工作量**：中 ｜ **优先级**：P2
>
> **给 agent**：本卡自包含。只读「必读文件」列出的路径。

---

## 一句话目标

英文节点名从「id 去下划线」变成有意义的英文。

---

## 现状（实测）

```
voidcore.upgrade.con_1.name = Con 1
voidcore.upgrade.thr_1.name = Thr 1
voidcore.upgrade.out_1.name = Out 1
voidcore.upgrade.void_1.name = Void 1
```

直接把节点 id 去掉下划线。

**问题**：`con_1` 实际是「联系深度 1」，英文成了无意义的 "Con 1"（Con 在英文里是「骗子」的缩写）。

---

## 必读文件

```
src/main/resources/assets/voidcore/lang/en_us.json        623 键
src/main/resources/assets/voidcore/lang/zh_cn.json        623 键（对照中文）
src/main/resources/data/voidcore/voidcore/upgrade_node/   143 个 json（note 字段含中文含义）
```

---

## 改造要求

### 1. 建立命名映射

节点 id 前缀的含义：

| 前缀 | 中文含义 | 英文建议 |
|---|---|---|
| `con` | 联系深度 | `Contact Depth` |
| `thr` | 吞吐 | `Throughput` |
| `out` | 输出 | `Output` |
| `void` | 虚空 | `Void` |
| `capbr` | 联系扩容 | `Contact Cap` |
| `conb2` | 联系回响 | `Contact Echo` |
| `ratiobr` | 比例支路 | `Ratio Branch` |
| `pbasebr` | 基础支路 | `Base Branch` |
| `effbr` | 效率支路 | `Efficiency Branch` |
| `thrb2` | 吞吐回响 | `Throughput Echo` |
| `j_` | 汇合点 | `Junction` |
| `e2h_` | 时代Ⅱ | `Era II` |
| `ae_extract` | 虚空抽取 | `Void Extraction` |
| `auto_research` | 自动研究 | `Auto Research` |
| `fluid_input` | 流体侵蚀 | `Fluid Intake` |
| `chemical_input` | 化学侵蚀 | `Chemical Intake` |
| `nuclear_input` | 核废料 | `Nuclear Waste` |

### 2. 按 note 字段重写

每个节点的 JSON 里有 `note` 字段写着中文含义，例如：

```json
"note": "联系深度 1：联系度 +0.25"
```

英文应写成：`Contact Depth 1`（名字）+ `Contact +0.25`（描述）。

**不要直译**，要用英文玩家熟悉的表达。

### 3. 保持中英语义对应

英文名和中文名要表达同一件事，但不要逐字翻译。

---

## 技术要求

1. 英文名首字母大写（Title Case）
2. 不要用缩写（`Con` → `Contact`，不是 `Cnt`）
3. 长度控制：太长会在 UI 里溢出（参考中文长度）

---

## 验收标准

- [ ] 英文名有意义，不是 id 去下划线
- [ ] 中英文语义一致
- [ ] 英文名不溢出 UI
- [ ] `mc_gradle build` 通过

---

## 踩坑提示

| 坑 | 说明 |
|---|---|
| 机械翻译 | `Con 1` 这种是「去下划线」不是翻译，英文玩家看不懂 |
| 长度溢出 | 英文通常比中文长，注意 UI 宽度 |
| 143 个节点 × 2（名字 + 描述） | 工作量大，建议写脚本批量处理 |
| 孤儿键 | 有 125 个孤儿键指向不存在的节点，别白翻译（见 C8） |
