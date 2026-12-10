# 文档整理方案（2026-12-10）

## 判定依据

1. `DOC_STATUS_POLICY.md` §二：D 档「移 `reports/` 或 `archive/`」；E 档「移 `archive/`」
2. `INDEX.md` §2：`archive/` = 已废弃/被取代/已完成；`reports/` = 时间点历史记录
3. `DOC_AUDIT_2026-12-06.md:47`：`project-compass/` 7 份是「工具产物，每次重跑覆盖，不在索引登记」

## 结论：分类体系本身没错，问题在「工具产物混入手写文档」

## 执行清单

### 1. 工具产物隔离：`docs/project-compass/` → `docs/generated/project-compass/`

理由：`dsh-project-compass@0.1.2` 自动生成，头部自带生成时间，`DOC_AUDIT` 已声明不纳入索引。
体积 282 KB（占全库 16%），其中 `MODULE_MAP.md` 单份 141 KB。
不是删除——它是 2026-11-30 的代码快照，可随时重跑重建，保留但不与手写文档争夺注意力。

影响：2 处引用需改路径（`REGISTRY_LIFECYCLE_VERIFICATION_PLAN.md`、`UPWARD_DEP_AUDIT.md`）。

### 2. `plan/PLAN_V2.md` → 保留原位，不归档

理由：复核后发现它与 `archive/PLAN.md` **不重复**。
- `PLAN_V2` 第一~二部分 = 产品规则（P0/P1 优先级冻结、硬禁区、核心定律、双轴模型、三时代演化）
- `archive/PLAN.md` = 技术实施规格（构建矩阵、里程碑、类职责、实施切片）

`PLAN_V2` 第二部分（技术实施参考）虽已过期，但第一部分仍是产品规则唯一出处，且 `规划.txt` 原稿仍被引用。
**判定：维持 B 档，不动。**

### 3. `plan/DOC_AUDIT_2026-12-06.md` → 保留原位

它是本轮标注工作的方法论记录，`DOC_STATUS_POLICY.md` 的实施凭证，仍有引用价值。

### 4. `STATUS.md` 顶部审计数据更新

现状与实测偏差：
| 项 | 文档写 | 实测 |
|---|---|---|
| 主代码 | 136 文件 / 36645 行 | 209 文件 / 51546 行 |
| 测试 | 1292 个 | 1358 个 |
| 方块 | 18 个 | 22 个 |
| 配置键 | 23/24 个 | 24 个 |
| `cap_bonus` 行号 | `:330` | `:392` |

### 5. `INDEX.md` 更新

反映 `generated/` 新目录 + 修正过期的文档计数。

## 不做的（明确排除）

- 不删除任何文档
- 不移动 D 档（`reports/` 本就是它的正确位置）
- 不动 E 档（`archive/` 已是正确位置）
- 不重写文档内容（只改索引与状态数据）
