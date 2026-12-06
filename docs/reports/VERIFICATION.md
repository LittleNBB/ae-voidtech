# VERIFICATION.md — 功能验证清单

> **时效：D 历史快照** · 记录 2026-11-27 · 复核 2026-12-06
>
> 🔴 **勿作为现状依据**。清单里的「未验证」项多数已在此后被验或已变对象。
> 现行验证清单见 `docs/plan/SYSTEM_VERIFICATION.md`。
> 见 `docs/DOC_STATUS_POLICY.md` §二。

> M1.5-001 · 任务 D · 2026-11-27
> **性质：可执行测试清单。本文件不修改任何业务代码**（`git diff HEAD` = 0，已核验）。
> 状态图例：✅ 已验证 · ⚠️ 部分验证 · ❌ 未验证 · 🐛 已知缺陷

## 使用须知

- 所有配置键名、默认值、NBT 键名**均从代码核对**（`VoidCoreConfig.java` / `PowerCoreBlockEntity.java`），非记忆。
- 配置文件：`run/config/voidcore-common.toml`。
- ⚠️ **1.21.1 没有 `/config` 命令**（neoforge 未提供）。改配置的正确方式：① 直接编辑 `run/config/voidcore-common.toml`；② NeoForge 用 `FileWatcher` 监听 TOML，**保存后自动热重载，无需重启**（前提是游戏处于运行中且该 config 已被加载）。若自动重载未生效，再重启客户端/服务器。`/reload` 只重载数据包（recipe/loot_table/tags），**不重载 config**。
- 默认值速查（`VoidCoreConfig.java:50-108` [实测]）：

| 配置键 | 默认 | 范围 |
| --- | --- | --- |
| `generation.baseAePerTick` | 1.0 | 0–10000 |
| `generation.maxAePerTick` | 256.0 | 0–100000 |
| `generation.contactCurveExp` | 2.0 | 1.0–6.0 |
| `generation.outputBonusPerLevel` | 0.5 | 0–10 |
| `feeding.bandwidthBase` | 0.05 | 0.001–100 |
| `feeding.bandwidthPerLevel` | 0.05 | 0–100 |
| `feeding.contactGainPerUnit` | 0.0025 | 0–1 |
| `feeding.contactDecayPerTick` | 0.0002 | 0–1 |
| `feeding.emaWindowTicks` | 100 | 5–1200 |
| `feeding.pendingBufferUnits` | 256.0 | 0–10000 |
| `economy.fePerAe` | 2.0 | 0.01–100 |
| `economy.feBufferCapacity` | 100000 | 0–MAX |
| `link.maxDistance` | 32.0 | 0–512 |
| `link.crossDimension` | true | — |
| `debug.logEnergyPerSecond` | false | — |

- NBT 键（`PowerCoreBlockEntity.java:52-58` [实测]）：`contact` / `ema` / `pending` / `waste` / `upg` / `card` / `fe`。

---

## A. 快速冒烟路径（15–25 分钟）

按依赖顺序执行，任一步失败即停止并记录。

| 步 | 动作 | 需要 AE2 | 通过标准 | 对应用例 |
| --- | --- | --- | --- | --- |
| 1 | `gradlew.bat build` | 否 | `BUILD SUCCESSFUL`，产出 jar | 前置 |
| 2 | `gradlew.bat runClient` | 否 | 进主菜单，无 ERROR | 前置 |
| 3 | 创造页找 `Void Core` 页签 | 否 | 4 项：虚空核心/发电核心/面板/兼容卡 | T-REG-01 |
| 4 | 放置 `发电核心`，破坏它 | 否 | 掉落自身 | T-REG-02 |
| 5 | 摆三层结构 + 左键黑曜石 | 否 | 得虚空核心，6 材料各消 1 | T-RITUAL-01 |
| 6 | 手持物品右键发电核心 ×20 | 否 | 物品减少，GUI 联系度上升 | T-SUP-01 |
| 7 | 面板右键核心 → 右键空气 | 否 | 绑定成功 → 打开 GUI | T-GUI-01/02 |
| 8 | 背包放打火石，点升级 | 否 | 等级 +1，打火石 -1 | T-UPG-01 |
| 9 | 退出重进世界 | 否 | 联系度与等级保留 | T-NBT-01 |
| 10 | 接 AE2 线缆 + 能量元件 | **是** | 线缆连上，电量增长 | T-NET-01, T-AE-01 |
| 11 | 升级面板点升级（网络有料） | **是** | 扣网络不扣背包 | T-PAY-02 |

**最该优先跑的 3 条**：T-NET-01（接网，从未验证）→ T-AE-01（发电，从未验证）→ T-CALC-02（数值曲线）。

---

## B. 核心计算公式（T-CALC）

公式源码：`CoreMath.java:74-116`。九步顺序：bandwidth → consumed → EMA → speedRatio → gain → decay → contact → maxAe → aePerTick。

### T-CALC-01 空转时联系度衰减
| 字段 | 内容 |
| --- | --- |
| 前置 | 发电核心已放置，配置全默认，`debug.logEnergyPerSecond=true`，`contact` 已有值（先投料抬高） |
| 操作 | ① 投料把联系度抬到约 30% ② 停止投料，静置 30 秒（600 tick） ③ 看日志 |
| 预期 | `contact` 每 tick 下降 `0.0002`（`decay = contactDecayPerTick × (1 - speedRatio)`；空转 `speedRatio→0`）。600 tick 后约降 `0.12` |
| 判定 | 日志行 `contact=` 值，首末差值 |
| 状态 | ❌ 未验证（无采样记录） |

### T-CALC-02 满速投料联系度上升
| 字段 | 内容 |
| --- | --- |
| 前置 | 同上；准备 100+ 个可投物品（如 `/give @s minecraft:flint 64` ×3） |
| 操作 | 连续右键投料，保持供给不中断 ≥ 60 秒；记录日志 |
| 预期 | `consumed` 恒等于 `bandwidth`（0.05）；`ema` 经 100 tick 收敛到 ≈0.05；`speedRatio` → 1；`contact` 每 tick 涨 `0.0025 × 0.05 × 1 = 0.000125`，即每秒 0.0025 |
| 判定 | 从 0 到 100% 约需 400 秒持续满速投料（400 单位 × 0.0025 = 1.0） |
| 状态 | ❌ 未验证 |
| 备注 | 这个"400 秒到满"是当前默认数值的手感基准，调参以此为参照 |

### T-CALC-03 低速投料收益极低（"看速度不看量"的核心断言）
| 字段 | 内容 |
| --- | --- |
| 前置 | 同 T-CALC-02 |
| 操作 | 每 5 秒投 1 个（约 0.01 单位/tick），持续 2 分钟 |
| 预期 | `ema → 0.01`，`speedRatio = 0.01/0.05 = 0.2`，`gain = 0.0025 × 0.01 × 0.2` 极小；`contact` 几乎不动 |
| 判定 | 与 T-CALC-02 同时间跨度对比，涨幅应差 25 倍以上（`speedRatio` 线性 × `consumed` 线性） |
| 状态 | ❌ 未验证 |

### T-CALC-04 AE 输出曲线
| 字段 | 内容 |
| --- | --- |
| 前置 | 已接网；`contact` 可控 |
| 操作 | 在 `contact` = 0 / 0.25 / 0.5 / 0.75 / 1.0 五个点读 `ae/t` |
| 预期 | `ae = 1 + (256 - 1) × contact^2`，即 ≈ 1.0 / 16.9 / 64.8 / 144.1 / 256.0 |
| 判定 | GUI `AE/t` 或日志 `ae=` 字段 |
| 状态 | ❌ 未验证（从未接网） |

### T-CALC-05 输出升级倍率
| 字段 | 内容 |
| --- | --- |
| 前置 | `contact` 接近 1.0；`output` 等级 0 |
| 操作 | 升级 `output` 到 1 级，观察 `ae/t` |
| 预期 | `maxAe = 256 × (1 + 0.5 × 1) = 384`，故 `contact=1` 时 `ae/t` 从 256 → 384 |
| 判定 | 升级前后 `ae/t` 比值 ≈ 1.5 |
| 状态 | ❌ 未验证 |

### T-CALC-06 带宽升级
| 字段 | 内容 |
| --- | --- |
| 前置 | `bandwidth` 等级 0 |
| 操作 | 升级 `bandwidth` 到 1 级 |
| 预期 | `bandwidth = 0.05 + 0.05 × 1 = 0.10`（每秒 2 个）；GUI「带宽上限」翻倍 |
| 判定 | GUI 带宽显示 / 日志 `bw=` |
| 状态 | ❌ 未验证 |

---

## C. 供给获取与处理（T-SUP）

> ⚠️ **重要**：当前实现是「玩家右键推送」，而 `规划.txt:266` 要求「核心主动向外取」。以下用例测的是**现有行为**，不等于产品要求。Gap 见 §G。

### T-SUP-01 右键投料
| 字段 | 内容 |
| --- | --- |
| 前置 | 发电核心已放置；手持 `minecraft:flint` ×64 |
| 操作 | 右键核心 1 次 |
| 预期 | 手中 flint 减 1；`pending` NBT +1 |
| 判定 | 物品数量；GUI 投料速率变化 |
| 状态 | ✅ 已验证（存档 stats：`voidcore:power_core` 使用 1 次，材料有 pick_up/drop 记录） |

### T-SUP-02 创造模式不扣物品
| 字段 | 内容 |
| --- | --- |
| 前置 | 创造模式，手持物品 |
| 操作 | 右键核心 |
| 预期 | 物品**不减少**，但 `pending` 仍增加（`PowerCoreBlock.java:81` `if (!player.getAbilities().instabuild)`） |
| 判定 | 物品数量不变 + GUI 联系度仍上升 |
| 状态 | ❌ 未验证 |

### T-SUP-03 面板与兼容卡不会被当燃料烧掉
| 字段 | 内容 |
| --- | --- |
| 前置 | 手持升级面板 / 兼容卡 |
| 操作 | 右键发电核心 |
| 预期 | 面板：触发绑定流程（不发燃料）；卡：无反应（`feed()` 拒收，`PowerCoreBlockEntity.java:211-215`） |
| 判定 | 面板不消失；卡不消失 |
| 状态 | ⚠️ 部分验证（面板绑定路径代码已就绪；卡无路径） |

### T-SUP-04 缓冲上限丢弃
| 字段 | 内容 |
| --- | --- |
| 前置 | `feeding.pendingBufferUnits=256`（默认） |
| 操作 | 连续投料 300 个不停 |
| 预期 | `pending` 上限 256，超出部分计入 `waste` |
| 判定 | GUI/日志 `waste` 增长 |
| 状态 | ❌ 未验证 |
| 备注 | 🐛 **这正是 R-A 漏洞**：灌满 256 后可挂机消化 256/0.05 = 5120 tick ≈ 4.3 分钟并持续涨联系 |

---

## D. AE2 网络连接（T-NET）

### T-NET-01 核心接入 ME 网络
| 字段 | 内容 |
| --- | --- |
| 前置 | AE2 已加载（`run/mods` 有 AE2 19.2.20 + GuideME 21.1.1）；准备 `ae2:fluix_glass_cable`、`ae2:energy_cell`、`ae2:energy_acceptor`（或创造能量源） |
| 操作 | ① 放置发电核心 ② 紧贴它放 AE 线缆 ③ 线缆连到能量元件/接受器 ④ 观察 GUI 模式 |
| 预期 | 线缆视觉上连上核心；GUI 模式从「离线」变「AE 直出」 |
| 判定 | GUI `当前模式` 文本；`/ae2` 相关调试或能量元件读数 |
| 状态 | ❌ **从未验证**（存档 stats 无任何 AE2 物品使用记录） |
| 风险 | 若连不上，优先查 `ModCapabilities` 的 `IN_WORLD_GRID_NODE_HOST` 注册是否生效（`ModCapabilities.java:28-31`） |

> 🔴 **重要前置警告（2026-11-27 ROOT 实测追加）**：本条测试存在**冷启动死锁**，裸网络可能永远不通电。
>
> 实测证据（`javap -c` 反编译 AE2 19.2.20）：`isActive()` = `isPowered() && hasGridBooted() && meetsChannelRequirements()`；`isPowered()` → `EnergyService.isNetworkPowered()` → 读字段 `publicHasPower`；而 `publicHasPower` 需要 `extractAEPower(0.1, SIMULATE) > 0`（因为核心 `setIdlePowerUsage(0)`）。
>
> 我们的代码 `if (... && getMainNode().isActive())` 才注入 → **空网络永远不满足 → 永不注入 → 永远空网**。
>
> **执行本条测试前必须**：先放一个**创造模式能量元件并预充电**（或用 `ae2:creative_energy_cell`），让网络有初始电量，核心才能通过 `isActive()` 点亮并开始注入。否则测试员会误判成"接网功能坏了"。
>
> 修复方案见 `docs/design/ARCH_DECISIONS.md` AD-0（1 行改动）。修复后此警告可删除。

### T-NET-02 未接网时不崩溃
| 字段 | 内容 |
| --- | --- |
| 前置 | 不接线缆 |
| 操作 | 投料，观察 |
| 预期 | 联系度照常推进，输出为 0/不输出，GUI 显示「离线」，无异常 |
| 判定 | 无 exception；GUI 模式 = 离线 |
| 状态 | ✅ 已验证（runClient/runServer 无相关异常） |

### T-NET-03 拆线后回到离线
| 字段 | 内容 |
| --- | --- |
| 前置 | 已接网 |
| 操作 | 破坏中间线缆 |
| 预期 | 模式回到「离线」，不再注入能量，联系度继续按公式推进 |
| 判定 | GUI 模式文本 |
| 状态 | ❌ 未验证 |

---

## E. AE 能量输出（T-AE）

### T-AE-01 网络电量增长
| 字段 | 内容 |
| --- | --- |
| 前置 | 已接网；网络里有能量元件（有容量） |
| 操作 | 投料抬高联系度，观察能量元件储量 |
| 预期 | 元件电量随 `ae/t` 增长；`contact` 越高增长越快 |
| 判定 | 能量元件的 GUI 读数（AE2 能量元件显示储量） |
| 状态 | ❌ **从未验证** |
| 源码依据 | `PowerCoreBlockEntity.java:156-165` `injectPower(ae, Actionable.MODULATE)` |

### T-AE-02 网络满时余量计入 waste
| 字段 | 内容 |
| --- | --- |
| 前置 | 已接网；网络储电已满（无容量） |
| 操作 | 观察 `waste` |
| 预期 | `injectPower` 返回余量 = 全部注入量，计入 `wasteAccum` |
| 判定 | 日志 `waste=` 持续增长 |
| 状态 | ❌ 未验证 |

### T-AE-03 无网络容量时不影响联系度
| 字段 | 内容 |
| --- | --- |
| 前置 | 已接网但无储能 |
| 操作 | 持续投料 |
| 预期 | 联系度照常上涨（发电与联系度解耦） |
| 判定 | `contact` 上升 |
| 状态 | ❌ 未验证 |

---

## F. ME 支付（T-PAY）

支付实现：`Payments.java`。通道顺序：`instabuild` → 空成本 → ME（`payFromMe`）→ 背包（`payFromInventory`）。ME 分支先全量 `SIMULATE` 再 `MODULATE`，失败回滚。

### T-PAY-01 背包支付（无网络）
| 字段 | 内容 |
| --- | --- |
| 前置 | 核心未接网；背包有 2 个 `minecraft:flint`；升级成本 = flint×1 |
| 操作 | 打开面板，点带宽升级 |
| 预期 | 升级成功，flint 减 1，等级 +1，消息 `voidcore.msg.upgrade.ok` |
| 判定 | GUI `Lv x/3` 变化 + 背包数量 |
| 状态 | ⚠️ 部分验证（面板被使用过 2 次，但无升级成功的日志证据） |

### T-PAY-02 ME 网络优先扣除
| 字段 | 内容 |
| --- | --- |
| 前置 | 核心已接网；ME 网络存有 flint；玩家背包**没有** flint |
| 操作 | 点升级 |
| 预期 | 从 ME 网络扣 flint，背包不变，升级成功 |
| 判定 | ME 终端查看 flint 数量减少；背包仍空 |
| 状态 | ❌ **从未验证** |
| 源码依据 | `Payments.java:89-152` |

### T-PAY-03 两通道都不足时整体失败、不部分扣
| 字段 | 内容 |
| --- | --- |
| 前置 | 网络和背包加起来 flint 不足 1（或成本改为多种材料且缺其中一种） |
| 操作 | 点升级 |
| 预期 | 升级失败，消息 `voidcore.msg.upgrade.insufficient`；**网络与背包都没被扣** |
| 判定 | 前后材料数量完全一致 + 等级不变 |
| 状态 | ❌ 未验证 |
| 备注 | 这是"防部分支付"的关键断言，务必验证 |

### T-PAY-04 创造模式免支付
| 字段 | 内容 |
| --- | --- |
| 前置 | 创造模式，无任何材料 |
| 操作 | 点升级 |
| 预期 | 直接成功，不扣任何东西（`Payments.java:54-56`） |
| 判定 | 等级 +1，背包无变化 |
| 状态 | ❌ 未验证 |

---

## G. 升级等级变化（T-UPG）

升级树：`UpgradeTree.java`。5 节点：`bandwidth`/`contact`/`output`（各 3 级，生效）、`idle`/`module`（locked）。**成本全部是占位 `minecraft:flint ×1`**。

### T-UPG-01 正常升级
| 字段 | 内容 |
| --- | --- |
| 前置 | 面板已绑定；背包有 flint |
| 操作 | 点 bandwidth 按钮 |
| 预期 | `Lv 0/3` → `Lv 1/3`；flint -1 |
| 判定 | GUI 等级文本 |
| 状态 | ⚠️ 部分验证 |

### T-UPG-02 满级
| 字段 | 内容 |
| --- | --- |
| 前置 | 某节点已 3/3 |
| 操作 | 再看按钮 |
| 预期 | 按钮置灰（`button.active=false`，`PowerCoreScreen.java:218`），文案「已满级」；强行点击不发包 |
| 判定 | 按钮外观 + 点击无效果 |
| 状态 | ❌ 未验证 |

### T-UPG-03 锁定节点（idle/module）
| 字段 | 内容 |
| --- | --- |
| 前置 | — |
| 操作 | 调 `clickMenuButton` 传 idle(3)/module(4) 的下标（GUI 只画前 3 个，需构造包或改 Screen 临时暴露） |
| 预期 | 返回 false，消息 `voidcore.msg.upgrade.locked` |
| 判定 | 等级不变 |
| 状态 | ❌ 未验证 |
| 备注 | `UpgradeTree.isLocked()` 保证；GUI 本身不显示这两个节点，属"防御性"用例 |

### T-UPG-04 升级效果真的生效
| 字段 | 内容 |
| --- | --- |
| 前置 | 记录升级前 `bandwidth` 值 |
| 操作 | 升级 bandwidth 到 1 |
| 预期 | 下一 tick 起 `bandwidth` 从 0.05 → 0.10（`CoreMath.bandwidth()`） |
| 判定 | 日志 `bw=` 变化 |
| 状态 | ❌ 未验证 |
| 风险 | 🐛 `UpgradeTree.applyEffects` 只折 `contact`，`bandwidth`/`output` 在 `CoreMath` 内折——**若在两边都折会翻倍**，验证时要确认没有翻倍 |

### T-UPG-05 contact 升级累乘
| 字段 | 内容 |
| --- | --- |
| 前置 | contact 等级 0 |
| 操作 | 升到 1、2、3 级，各测一次满速投料下的 contact 增速 |
| 预期 | `contactGainPerUnit` 依次 ×1.5、×2.25、×3.375（`applyEffects` 的 `Math.pow(1.5, level)`） |
| 判定 | 相同投料时长下 contact 涨幅比值 |
| 状态 | ❌ 未验证 |

---

## H. NBT 保存与读取（T-NBT）

NBT 键：`contact` / `ema` / `pending` / `waste` / `upg`(IntArray) / `card` / `fe`。读档钩子是 `loadTag`（**`loadAdditional` 是 AE 基类 final，不可覆写**）。

### T-NBT-01 退出重进世界保留状态
| 字段 | 内容 |
| --- | --- |
| 前置 | 核心有非零 contact + 若干升级等级 |
| 操作 | 保存退出 → 重进世界 → 看 GUI |
| 预期 | contact、各等级完全一致 |
| 判定 | 前后 GUI 数值对比 |
| 状态 | ❌ 未验证（审计为"仅静态通过"） |

### T-NBT-02 服务器重启保留
| 字段 | 内容 |
| --- | --- |
| 前置 | 同上 |
| 操作 | 停服 → `runServer` 重启 → 进游戏 |
| 预期 | 状态一致，无 BE 加载异常 |
| 判定 | 日志无 exception + GUI 数值 |
| 状态 | ❌ 未验证 |

### T-NBT-03 损坏数据安全降级
| 字段 | 内容 |
| --- | --- |
| 前置 | 手工把存档 NBT 里的 `contact` 改成 `NaN` 或负数（可用 NBT 编辑器；或在代码里临时注入，但本阶段禁止改代码 → **此用例暂缓**） |
| 操作 | 加载 |
| 预期 | `clamp01` 把 NaN 归 0、负值归 0（`CoreMath.java:129-134`）；`ema`/`pending`/`waste` 有 `Math.max(0,…)` |
| 判定 | 不崩溃，值被夹取 |
| 状态 | ❌ 未验证（需 NBT 工具） |

### T-NBT-04 区块卸载重载
| 字段 | 内容 |
| --- | --- |
| 前置 | 核心有状态 |
| 操作 | 走远到区块卸载（>300 格），再走回 |
| 预期 | 状态保留，节点重新连上网络 |
| 判定 | GUI 数值 + 模式恢复 |
| 状态 | ❌ 未验证 |

### T-NBT-05 兼容卡 NBT 往返
| 字段 | 内容 |
| --- | --- |
| 前置 | 卡槽里有卡（当前无插入途径 → **需先用命令/创造手段放入，或等 GUI 卡槽实装**） |
| 操作 | 重启后破坏方块 |
| 预期 | 卡随 `addAdditionalDrops` 掉出 |
| 判定 | 掉落物 |
| 状态 | ❌ 未验证（且当前无法放卡，见 T-FE-03） |

---

## I. FE 兼容卡（T-FE）

> ✅ **2026-11-27 裁决（含负责人自我修正）**：FE 卡 = **输出类型解锁卡**，**不是加速卡**（docs/design/ARCH_DECISIONS.md AD-4）。
>
> - 不插卡 → 向 AE 网络输出 AE 能量
> - 插卡 → **切换为 FE 输出，不再走 AE**（互斥，非并行）
> - 插卡不增产能、不提吞吐、不改成长速度
>
> ⚠️ **修正我此前在此文件中的错误判定**：我曾写「插卡停止 AE 输出违反加速卡语义」——**该判定不成立**。既然是输出类型解锁卡，「插卡停止 AE 输出」正是正确设计。当前代码方向是对的，**缺的是 FE 输出侧实装**。

现状：装上卡 → 停止 AE 输出（✅ 正确）；`feStored` 不参与计算、无 FE capability、无卡槽（❌ 缺另一半）。

### T-FE-01 🐛 插卡后 AE 停止但无 FE 产出（缺另一半）
| 字段 | 内容 |
| --- | --- |
| 前置 | 已接网，正在发电；设法把兼容卡放进卡槽（当前无 GUI 槽 → 需临时手段） |
| 操作 | 放入卡，观察 |
| 预期（当前实现） | AE 输出**归零**（✅ 符合"切换"语义），但无任何 FE 产出（❌ 缺实装） |
| 预期（产品要求） | AE 停止 + **FE 开始输出**（经 `IEnergyStorage` capability） |
| 判定 | 相邻 FE 储能是否充能 |
| 状态 | ⚠️ **实现一半**：AE 侧切换正确，FE 侧未实装（`PowerCoreBlockEntity.java:156` 之后的 FE 分支不存在） |

### T-FE-05 🆕 AE ↔ FE 能量核算防造电（AD-4c 验收）
| 字段 | 内容 |
| --- | --- |
| 前置 | 插卡，`economy.fePerAe=2.0`（默认），核心正在发电 |
| 操作 | ① 记录 1 分钟内核心的 AE 产能 ② 记录相邻 FE 储能实际收到的 FE ③ 对比 |
| 预期 | `FE收到 ÷ fePerAe` ≈ `AE产能`（无凭空多出、无凭空消失） |
| 换算率非整数时 | 改 `fePerAe=2.5`，重复上述；重点验证**小数/部分提取**不产生额外能量 |
| 判定 | 用 Mekanism 的 24 个用例思路：亚单位、部分插入、向下取整、溢出 |
| 状态 | ❌ 未验证（FE 输出未实装） |
| 参考 | `参考资料与实现要点/05-Mekanism-FE接入机制.md` L186-221（`convertToAndBack` 机制） |

### T-FE-02 🐛 卡装上后模式显示「FE」但无实际功能
| 字段 | 内容 |
| --- | --- |
| 前置 | 同上 |
| 操作 | 看 GUI 模式文本 |
| 预期（当前） | 显示「FE 缓冲」，但没有任何 FE 输出 |
| 判定 | GUI 文本与实际行为不符 |
| 状态 | 🐛 已知缺陷（`PowerCoreMenu.CoreData.modeOf`） |

### T-FE-03 🐛 玩家无法把卡装进核心
| 字段 | 内容 |
| --- | --- |
| 前置 | 手里有兼容卡 |
| 操作 | 尝试各种方式放入核心（右键、GUI、漏斗） |
| 预期（当前） | **全部失败**：GUI 无槽位、`quickMoveStack` 返回 EMPTY、`feed()` 拒收、未注册 `ItemHandler` capability |
| 预期（产品要求，AD-4） | **必须能插入**（输出类型解锁卡）→ 需卡槽 UI + `hasCompatCard()` 判定链 |
| 判定 | 卡始终在背包 |
| 状态 | 🐛 **已知缺陷**（`PowerCoreMenu.java:152-156`） |
| 备注 | 卡槽实现可参考 AE2 `IUpgradeableObject` + `UpgradeInventories.forMachine`（`04-...md` §5），但本卡不是 AE 加速卡，只需一个普通槽位即可 |

### T-FE-04 卡破坏时掉出
| 字段 | 内容 |
| --- | --- |
| 前置 | 卡槽有卡（同上，当前难达成） |
| 操作 | 破坏核心 |
| 预期 | 方块本体 + 卡各掉 1 份（`PowerCoreBlockEntity.addAdditionalDrops`） |
| 判定 | 掉落物数量 |
| 状态 | ❌ 未验证 |
| 风险 | 若与 loot_table 叠加成双份，需按 PLAN §10.3 U10 只保留一处 |

---

## J. 其他已实现项

### T-RITUAL-01 三层压缩仪式（Flux 式）
| 字段 | 内容 |
| --- | --- |
| 前置 | `minecraft:bedrock` ×1、`minecraft:obsidian` ×1、6 种材料各 1：`ae2:charged_certus_quartz_crystal`、`ae2:fluix_crystal`、`minecraft:copper_ingot`、`minecraft:iron_ingot`、`minecraft:flint`、`minecraft:diamond` |
| 操作 | ① 放基岩 ② 基岩上方 1 格**丢入** 6 种材料（物品实体要落在那一格内） ③ 再上方 1 格放黑曜石 ④ **左键**黑曜石 |
| 预期 | 黑曜石消失；6 材料各消 1；原位弹出虚空核心掉落物（无拾取延迟）；音效 `BEACON_ACTIVATE` + `REVERSE_PORTAL` 粒子；提示 `voidcore.msg.genesis.ok` |
| 判定 | 掉落物 + 音效 + 聊天栏消息 |
| 状态 | ⚠️ 部分验证（存档证明仪式被触发过、void_core 到手过，但**无法证明是新的三层几何**而非旧右键版） |
| 几何校验 | 结构判定：`pos` = 黑曜石、`pos.below(2)` = 基岩、材料在 `pos.below()`（`GenesisHandler.java`） |

### T-RITUAL-02 缺料时只提示不消耗
| 字段 | 内容 |
| --- | --- |
| 前置 | 三层结构正确，但只丢 5 种材料（缺 1 种） |
| 操作 | 左键黑曜石 |
| 预期 | 提示 `voidcore.msg.genesis.missing`；**材料一个不少、黑曜石还在**（不取消事件，玩家仍可挖掉黑曜石） |
| 判定 | 材料数量不变 + 黑曜石还在 |
| 状态 | ❌ 未验证 |

### T-RITUAL-03 结构不对时静默
| 字段 | 内容 |
| --- | --- |
| 前置 | 黑曜石下方第二格不是基岩（例如只隔 1 格） |
| 操作 | 左键黑曜石 |
| 预期 | **无任何提示**；正常挖掘黑曜石 |
| 判定 | 无消息 + 黑曜石被正常挖掉 |
| 状态 | ❌ 未验证 |

### T-GUI-01 面板绑定核心
| 字段 | 内容 |
| --- | --- |
| 前置 | 手持面板、目标为发电核心 |
| 操作 | 右键发电核心 |
| 预期 | 消息 `voidcore.msg.linked`（带维度+坐标）；tooltip 从「未绑定」变「已绑定」 |
| 判定 | 聊天栏 + 物品 tooltip |
| 状态 | ⚠️ 部分验证（面板被使用 2 次） |

### T-GUI-02 打开面板 GUI
| 字段 | 内容 |
| --- | --- |
| 前置 | 面板已绑定 |
| 操作 | 右键空气 |
| 预期 | 打开 176×166 GUI：联系度竖条、AE/t、模式、投料速率、3 行升级 + 按钮 |
| 判定 | 视觉确认 |
| 状态 | ⚠️ 部分验证 |

### T-GUI-03 绑定失效自动清除
| 字段 | 内容 |
| --- | --- |
| 前置 | 已绑定某个核心 |
| 操作 | 破坏那个核心，再右键空气开面板 |
| 预期 | 提示 `voidcore.msg.panel.link_broken`；组件被清除；tooltip 回到「未绑定」 |
| 判定 | 消息 + tooltip |
| 状态 | ❌ 未验证 |

### T-GUI-04 距离限制
| 字段 | 内容 |
| --- | --- |
| 前置 | `link.maxDistance=32`；已绑定 |
| 操作 | 跑到 40 格开外，右键空气 |
| 预期 | 提示 `voidcore.msg.link.too_far`；**绑定保留**（不清除） |
| 判定 | 消息 + tooltip 仍是已绑定 |
| 状态 | ❌ 未验证 |

### T-REG-01 创造页内容
| 字段 | 内容 |
| --- | --- |
| 操作 | 创造模式找 `Void Core` 页签 |
| 预期 | 4 项：void_core / power_core / void_core_panel / void_compat_card |
| 状态 | ✅ 已验证（`runClient` 加载无缺项） |

### T-REG-02 方块掉落自身
| 字段 | 内容 |
| --- | --- |
| 操作 | 放置并破坏两个方块 |
| 预期 | 各掉自身 1 个 |
| 状态 | ⚠️ 部分验证（loot_table 存在，未逐一实测） |

### T-REG-03 三个配方可合成
| 字段 | 内容 |
| --- | --- |
| 前置 | 材料齐全（注意需 AE2） |
| 操作 | 工作台合成发电核心/面板/兼容卡 |
| 预期 | 三个配方均出产物（`data/voidcore/recipe/` 3 个文件） |
| 状态 | ⚠️ 部分验证（配方加载成功，1784 recipes 中；未逐一实合成） |

### T-PRINCIPLE-01 🐛 原理文本不显示
| 字段 | 内容 |
| --- | --- |
| 前置 | 任意升级面板 |
| 操作 | 查看升级行、hover 各元素 |
| 预期（当前） | **看不到任何原理文本**（`Upgrade.principleKey()` 全仓 0 处调用，`PowerCoreScreen` 只画名称+Lv） |
| 预期（产品要求） | 原构想要求"每点一个升级，旁边写一段文本" |
| 判定 | GUI 与 tooltip 均无文本 |
| 状态 | 🐛 已知缺陷 |

---

## K. 「吞吐驱动 vs 当前输入驱动」Gap 检查

对照 `规划.txt:291-296` 的四条验收标准：

| # | 规划.txt 标准 | 当前能否通过 | 差在哪 | 需要什么改动 |
| --- | --- | --- | --- | --- |
| 1 | 高速灌入：输出 ≤ 当前吞吐上限，**联系增长不超实际吞噬** | ❌ **不通过** | `pendingUnits` 缓冲让"先灌爆、后挂机消化"成立，联系度会一路涨到满 | 删除缓冲层；核心主动取，取到即结算 |
| 2 | 供给耗尽：输出平滑下降，不报错不崩溃 | ⚠️ 部分 | 会下降（`consumed` 降→`ema` 降→`contact` 衰减），但衰减是 `0.0002/tick` 的慢速曲线，且无"平滑"设计 | 需验证 T-CALC-01；可能需要更明确的过渡曲线 |
| 3 | 升级吞吐：供给充足时输出**立即**按上限提升 | ⚠️ 部分 | 升级 `bandwidth` 后 `consumed` 立即变，但 `contact` 是慢变量，`ae/t` 不会"立即"提升 | `contact` 是输出乘数 → 升级带宽只提升"给料上限"，不直接提升输出。**这是设计问题，需产品确认** |
| 4 | 手动/容器/AE 三种供给方式下，同吞吐同联系输出一致 | ❌ **不通过** | 只有"手动右键"一种供给；容器与 AE 供给**完全未实现** | 实现供给适配器（见 `docs/research/ARCH_RESEARCH.md` §2） |

**结论**：4 条中 0 条完全通过、2 条部分通过、2 条不通过。

---

## L. 覆盖度统计

| 模块 | 用例数 | ✅ | ⚠️ | ❌ | 🐛 |
| --- | --- | --- | --- | --- | --- |
| B 核心公式 | 6 | 0 | 0 | 6 | 0 |
| C 供给获取 | 4 | 1 | 1 | 2 | 0 |
| D AE2 连接 | 3 | 1 | 0 | 2 | 0 |
| E AE 能量输出 | 3 | 0 | 0 | 3 | 0 |
| F ME 支付 | 4 | 0 | 1 | 3 | 0 |
| G 升级 | 5 | 0 | 1 | 4 | 0 |
| H NBT | 5 | 0 | 0 | 5 | 0 |
| I FE 卡 | 4 | 0 | 0 | 1 | 3 |
| J 其他（仪式/GUI/注册） | 9 | 1 | 5 | 3 | 1 |
| **合计** | **43** | **3** | **8** | **29** | **4** |

**核心结论**：43 条中只有 **3 条**真正验证通过（7%）。这不是"质量差"，而是**验证工作几乎还没开始** —— 之前的验证都停留在"能编译、能启动"的层面。
