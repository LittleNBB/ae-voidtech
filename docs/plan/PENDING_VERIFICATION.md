# 遗留事项与客户端验收批次

> **时效：D 历史快照（主体已作废）** · 记录时点 2026-11-28 · 复核 2026-12-06
>
> 🔴 **本文件写于 11-28，之后项目发生了数据驱动改造、成本数据化、队列 GUI、
> 多方块落地四次跳跃，本文件绝大多数条目已不成立。不要拿它当待办清单。**
>
> **逐条失效核实（2026-12-06，基准 `cc8eae2`）**：
>
> | 条目 | 原文 | 实际 |
> |---|---|---|
> | §一 测试总量 144 | 144 | **1080 个 @Test** |
> | §三 `MAX_NODES = 2048` | 整节按 2048 论述 | **760**（`UpgradeTreeSyncPayload.java`），且 `MAX_EFFECTS=32`、收发两端都判上限 |
> | §四 6 个 `@Deprecated` 待删 | `UpgradeTree` 的 6 个方法 | **`UpgradeTree` 类已整个删除** |
> | §五 升级真实成本「仍是 `flint × 1` 占位」 | 占位 | **已数据化**：143 个节点各自带 `costs`，`placeholderCostsForMigration` 零引用 |
> | §五 时代「只有 `era2_entry` 占位」 | 占位 | **72 个 era=2 节点** |
> | M2-043「GUI 仍用占位成本，**概率中**」 | 风险 | **已消除**：`client/PowerCoreScreen.java:459-475` 改为读 `node.costs()` |
> | §二 六项客户端验收 | 全部待做 | 其中第 1/3/5 项已由后续实机与 12-06 的多方块验收覆盖；第 6 项（旧槽位）随接口演进而失去对象 |
>
> **仍然有效的部分**：
> - §三 3.2 的**四项要求**（编码前后限字节、接收端也限、超限给可诊断错误不静默截断）
>   —— 用户裁决至今有效，且 `MAX_NODES` 已两轮下调验证了这条纪律；
> - §M2-043 末尾「test 源集无 MC 依赖，所以字节布局无法用单测锁死」这条**技术限制说明**仍然成立
>   （见 `docs/research/TEST_CLASSPATH_PROBE_RESULT.md`）。
>
> 现状请看 `docs/plan/STATUS.md`。见 `docs/DOC_STATUS_POLICY.md` §二。

- 更新：2026-11-28（内容日期；**已非现状**）
- 状态：**架构迁移完成，内容与实机验收待做**
- 前置：`docs/reports/CLIENT_SYNC_REPORT.md`、`docs/research/REGISTRY_RELOAD_EXPERIMENT.md`

---

## 一、已完成（架构层）

| 阶段 | 内容 | 验证方式 |
|---|---|---|
| ① 存档迁移 | `int[]` → `Map<ResourceLocation,Integer>` | 21 个单测 |
| ② DAG 规则与数据模型 | 字段语义冻结、N-of-M、分级隔离 | 43 个 Python + 33 个 Java 单测 |
| ③ Java 校验与快照 | `UpgradeTreeValidator`、`UpgradeTreeSnapshot` | 管道测试 |
| ④ Resource Loader 与热重载 | `UpgradeNodeLoader` + `UpgradeTreeHolder` | **实机**：/reload 改内容生效 |
| ⑤ 客户端同步 | Payload + `ClientTreeState` + 生命周期 | 23 个单测 + 实机注册 |
| ⑥ 36 处调用迁移 | 服务端 `ServerUpgradeAccess` / 客户端 `ClientTreeState` | 全局搜索零残留 |
| ⑦ 购买请求版本校验 | `UpgradeBuyRequestPayload`（id + generation） | 实机注册 |

**测试总量：144，全绿。`ISOLATION scanned=88 violations=0`。**

---

## 二、待完成的客户端验收（需真实客户端）

这五项**必须开 Minecraft 客户端**才能观察。目前的服务端逻辑、网络注册、
状态机单测都已通过，但「客户端真的收到了吗」「界面真的变了吗」没有被观察过。

| # | 测试 | 通过标准 | 怎么测 |
|---|---|---|---|
| 1 | 首次加入服务器 | 收到完整快照，generation 正确 | 进服后看日志 `已同步升级树：generation N，M 个节点` |
| 2 | 同步前打开 GUI | 显示 LOADING，不能进升级树 | 进服瞬间开核心界面 |
| 3 | 打开 GUI 时 `/reload` | 界面自动重建，无旧节点 | 开着界面执行 `/reload` |
| 4 | 删除当前选中节点 | 自动清除选中，不引用旧对象 | 改 JSON 删掉某节点后 `/reload` |
| 5 | 三态视觉表现 | LOADING / READY / UNAVAILABLE 都正确 | 分别构造三种情况 |
| 6 | **同步过程中点旧槽位** | 请求被拒，提示「升级树已更新」 | 断开网络延迟或掐时机 |

### 第 6 项的测法建议

M6 最难手动构造。可行的做法：

1. 客户端先连上，拿到 generation 1
2. 服务端执行 `/reload`（客户端此时尚未收到新包）
3. 立刻点击升级按钮

预期：日志出现 `购买被拒（STALE_GENERATION）`，玩家收到「升级树已更新」提示。

> 如果客户端总能瞬间收到新包而测不出来，可以用一个更慢的方式：
> 临时在 `UpgradeTreeSyncSender.broadcastAfterPublish` 前加几秒延迟（仅调试用），
> 制造「服务端已 reload、客户端还没收到」的窗口。

---

## 三、待补的网络健壮性（用户裁决 §3）

### 3.1 问题

`MAX_NODES = 2048` 是**节点数**限制，不是**字节数**限制。

实测（`UpgradeTreeSyncSizeBudgetTest`）：

```
真实 9 节点        972 字节
最坏单节点         894 字节
894 × 2048     1.75 MB    ← 勉强在 2 MiB 内，但没算新增字段
```

**一旦给节点扩展字段**（效果列表、成本表、更长的文本），
单节点字节数上升，而节点数仍在 2048 内 → 实际包会突破 `PACKET_LIMIT`。

### 3.2 要求（用户裁决原文）

- 编码前或编码过程中执行**实际字节数**限制
- 达到 `PACKET_LIMIT` 时立即中止，不生成超限 Payload
- **接收端同样执行大小限制**，不能只靠发送端
- 超限时返回**可诊断错误**，不能静默截断

### 3.3 为什么现在不做

当前的编码是流式的（`StreamCodec` 逐字段写），无法预知总长。
要准确计数有两条路：

1. **两遍编码**：先写进临时缓冲算长度，再决定发不发（内存翻倍，但简单）
2. **预估值 + 硬上限**：编码前按「字段数 × 最大长度」估算，超限直接拒

现在 9 个节点不到 1 KB，做这个没有收益。**在开放大量第三方节点或扩展字段之前必须完成。**

---

## 四、清理窗口（不急于做）

6 个 `@Deprecated(forRemoval = true)` 方法保留在 `UpgradeTree`：
`all` / `byId` / `size` / `indexOf` / `isLocked(Upgrade)` / `isLocked(String)`。

**当前零调用方**（2026-11-28 全局搜索确认）。

建议的删除条件：客户端验收批次（§二）全部通过之后。那时可以确认整条数据链路
不再需要硬编码表作为参照。

---

## 五、内容层待办（架构之后）

| 项 | 现状 |
|---|---|
| 升级真实成本 | 仍是 `flint × 1` 占位（`UpgradeTree.placeholderCostsForMigration`） |
| `rich_fuel` 标签 | `"values": []` —— 功能已接但无内容 |
| 时代Ⅰ节点集 | 9 个节点是样例规模，真实内容未设计 |
| 时代Ⅱ及以后 | 只有 `era2_entry` 一个占位 |
| 原理文本 | `principleKey` 零调用（docs/plan/CONFLICTS.md C19） |
| 实机未验证 | AE 接网发电、FE 插拔、辐射闸门、方块六面贴图 |

> 成本数据化是独立一步：`UpgradeCost` 含 `ItemStack`，需要 `RegistryOps` + `ItemStack.CODEC`，
> 比纯 JSON Codec 复杂。做完之后 `placeholderCostsForMigration` 可以删除。

---

## M2-043：成本网络同步（**需实机客户端**）

### 改了什么

两处手写线格式都加上了 `costs` 字段，并统一调用 `CostEntry.writeList/readList`：

| 位置 | 类型 |
|---|---|
| `UpgradeNodeCodec.STREAM_CODEC` | `RegistryFriendlyByteBuf` |
| `UpgradeTreeSyncPayload.NODE_CODEC` | 裸 `ByteBuf`（经 `asFriendly()` 转换） |

字节布局：`[hasItem][item?][hasTag][tag?][count]`，写在 `note` 之后。

### 已验证（服务端）

| 项 | 结果 |
|---|---|
| 构建 | ✅ BUILD SUCCESSFUL |
| 单元测试 | ✅ 146 passed |
| 服务端启动 | ✅ 无异常，9 节点正常发布 |
| 标签展开（服务端） | ✅ 9 节点全部展开成功 |

### **未验证：客户端真的收到了成本**

**这是本次改动的核心风险点，必须实机确认。**

| # | 场景 | 通过标准 |
|---|---|---|
| 1 | 进入游戏，打开升级 GUI | 不崩溃、不卡死 |
| 2 | GUI 显示某节点成本 | 显示**数据包里的真实材料**（如 `iron_ingot × 8`），不是占位的 `flint × 1` |
| 3 | 玩家背包放齐材料，点升级 | 扣的是**显示的那些材料** |
| 4 | `/reload` 后再开 GUI | 成本更新为新配置 |

### 为什么无法用单元测试覆盖

`test` 源集**没有 Minecraft 依赖**（`testRuntimeClasspath` 只有 JUnit）。
`CostEntry` 依赖 `StreamCodec`，所以在测试里连 `Class.forName` 都会失败：

```
java.lang.NoClassDefFoundError: net/minecraft/network/codec/StreamCodec
```

我曾写过一个反射版的字节布局测试，**实测三个用例全部失败**，确认此路不通后删除。
**这是一个诚实的限制，不是遗漏。**

### 具体风险

| 风险 | 后果 | 概率 |
|---|---|---|
| 两处布局字段顺序不一致 | **整包解析失败**，客户端收不到任何节点 | 低（已共用同一套方法） |
| `asFriendly()` 类型转换失败 | 抛 `IllegalStateException`，同步失败 | 低（已加显式检查） |
| GUI 仍用 `placeholderCostsForMigration` | 显示与实收不符 | **中**（GUI 侧未改） |

> 第三项是当前最可能的实际问题：GUI 的显示代码还没改成读 `node.costs()`。