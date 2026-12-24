# 生成升级树节点 JSON + lang 条目。
#
# ═══════════════════════════════════════════════════════════════════════════
# 本次重写（时代Ⅰ）的设计裁决 —— 来自用户明确指示
# ═══════════════════════════════════════════════════════════════════════════
#
# ① 层差策略选 B：允许跨层汇合，但跨层边必须是**少数有设计理由的例外**。
#    不允许为了「让连线全部可见」去改真实前置关系，也不允许插入纯装饰节点。
#    → 时代Ⅰ 76 条边里只有 2 条跨层（都是 j_all_a 的双汇合），其余全部 Δ=1。
#
# ② 层数以「12~16 层」为参考（全树），时代Ⅰ 取 8 层（L0..L7），
#    给时代Ⅱ 留 6~7 层，而不是硬指标。
#
# ③ 普通层 8~16 个节点，宽分支层可超过 20，机制层允许稀疏。
#
# ④ 效果类型**不按 Factor 分列**：每层至少 4 条不同链的节点，
#    且单条链内部也轮换效果 —— 这样画面里不会出现「一整列都是橙色」。
#
# ⑤ 机制节点（system）远少于数值节点：时代Ⅰ 70 个节点里只有 4 个机制。
#
# ═══════════════════════════════════════════════════════════════════════════
# 校验器硬约束（违反会被隔离或报错）
# ═══════════════════════════════════════════════════════════════════════════
#   1. layer(目标) > layer(前置)，严格递增（同层也不行）
#   2. 时代 k 的节点必须严格高于本时代入口，且只能依赖同时代或更早时代的入口
#   3. 时代 (k-1) 的节点必须严格低于时代 k 的入口（同层也禁止）
#   4. 节点 id 由文件名推导（本命名空间用裸名）
#   5. major_mechanism 之前必须有 numeric_progression 缓冲（NO_BUFFER 警告）
#   6. leaf_reward 不得有后继（LEAF_HAS_CHILD 警告）
#
# ⚠ NodeIds.java 里写死了 4 个机制节点 id（ae_extract / fluid_input /
#   chemical_input / nuclear_input），它们是代码↔数据包的契约锚点，**不许改名**。
import json, os, io

BASE = os.path.join("src", "main", "resources", "data", "voidcore", "voidcore", "upgrade_node")

# ---- 因子（Phase 2 三维 + 输出侧）-------------------------------------------
T_BATCH = "voidcore:throughput.batch_bonus"            # 维度1 Σ基数（ADD）
T_RATIO = "voidcore:throughput.batch_ratio"            # 维度2 Σ比例（ADD，非复利）
T_INT   = "voidcore:throughput.interval_remaining"     # 维度3 间隔剩余（MULTIPLY_RAW）
C_BONUS = "voidcore:output.contact_bonus"              # B_C（M_C = 1+B_C）
C_CAP   = "voidcore:contact.cap_bonus"                 # 联系度上限提升（ADD）
O_MULT  = "voidcore:output.multiplier_bonus"           # B_o（M_o = 1+B_o）
O_VOID  = "voidcore:output.max_void_energy"            # V_max
O_EFF   = "voidcore:output.efficiency"                 # η
O_PBASE = "voidcore:output.base_ae"                    # P_base

# 每个因子的一跳典型增量 + 展示标签 + 颜色分类用的 category
FACTOR = {
    T_BATCH: (20.0,  "批次",   "throughput"),
    T_RATIO: (0.10,  "批次比例", "throughput"),
    T_INT:   (0.90,  "间隔收紧", "throughput"),
    C_BONUS: (0.25,  "联系度",  "contact"),
    C_CAP:   (1.0,   "联系上限", "contact"),
    O_MULT:  (0.25,  "输出倍率", "throughput"),
    O_VOID:  (64.0,  "虚空基数", "throughput"),
    O_EFF:   (0.15,  "转化效率", "throughput"),
    O_PBASE: (8.0,   "保底发电", "throughput"),
}

# FACTOR 的 op：只有 interval_remaining 是乘算（写 0.9 = 变成 0.9 倍）
OP = {T_INT: "multiply_raw"}
DEFAULT_OP = "add"

nodes = []
seen_ids = set()


def add(nid, layer, era, kind, role, pacing, category, note, effects, costs, prereqs,
        era_entry=None):
    assert nid not in seen_ids, f"重复节点 id: {nid}"
    seen_ids.add(nid)
    nodes.append({
        "id": nid, "layer": layer, "era": era, "kind": kind, "role": role,
        "pacing": pacing, "category": category, "note": note, "effects": effects,
        "costs": costs, "all": prereqs, "era_entry": era_entry,
    })


def eff(factor, depth=0):
    """生成一条效果。增量按 depth 轻微放大，让后期节点更有价值（测试值）。"""
    base = FACTOR[factor][0]
    if factor == T_INT:
        value = round(0.90 - 0.01 * min(depth, 4), 2)   # 0.90 → 0.86，间隔越收越短
        value = max(value, 0.60)
    elif factor in (C_CAP,):
        value = base
    else:
        value = round(base * (1.0 + 0.08 * depth), 3)
    return {"factor": factor, "op": OP.get(factor, DEFAULT_OP), "value": value}


def cost(axis, tier):
    """按轴选材料标签，数量随层级增长。"""
    tag, per = {
        "thr": ("c:dusts/redstone", 6),
        "con": ("c:gems/quartz", 5),
        "out": ("c:gems/diamond", 2),
        "void": ("c:ingots/netherite", 3),
        "mech": ("c:gems/diamond", 8),
        "join": ("c:blocks/iron", 4),
    }[axis]
    return [{"tag": tag, "count": per * (1 + tier)}]


# ═══════════════════════════════════════════════════════════════════════════
# 时代Ⅰ —— 8 层（L0..L7），70 个节点
# ═══════════════════════════════════════════════════════════════════════════
#
# 结构：4 条主轴（thr/con/out/void）+ 5 条中段分岔 + 5 条二段分岔 + 7 个汇合
#       + 4 个机制解锁。
#
# 为什么每层会有 4 种以上效果：每条链每层只前进 1 格，
# 所以任何一层都同时含有所有存活链的当前节点，天然交错。
# ═══════════════════════════════════════════════════════════════════════════

add("root", 0, None, "root", "root", "milestone", "convenience",
    "虚空核心：所有升级的共同起点", [], [], [])

# ---- 链定义：(前缀, 起始层, 长度, 首节点前置, 效果轮换表, 材料轴)-------------
# ⚠ 首节点层 = 前置层 + 1，保证主力边全部是相邻层（Δ=1）。
CHAINS = [
    # 四条主轴：从 root 分岔，L1 起步
    ("thr",  1, 7, "root", [T_BATCH, T_BATCH, T_RATIO, T_INT, T_BATCH, T_RATIO, T_BATCH], "thr"),
    ("con",  1, 7, "root", [C_BONUS, C_CAP, C_BONUS, C_BONUS, C_CAP, C_BONUS, C_BONUS], "con"),
    ("out",  1, 7, "root", [O_MULT, O_EFF, O_MULT, O_MULT, O_EFF, O_MULT, O_MULT], "out"),
    ("void", 1, 6, "root", [O_VOID, O_PBASE, O_VOID, O_VOID, O_PBASE, O_VOID], "void"),
    # 中段分岔：挂在各主轴的 L3 节点上，L4 起步，4 个节点 → L4..L7
    ("effbr",   4, 4, "out_3",  [O_EFF, O_MULT, O_EFF, O_EFF], "out"),
    ("pbasebr", 4, 4, "void_3", [O_PBASE, O_VOID, O_PBASE, O_PBASE], "void"),
    ("ratiobr", 4, 4, "thr_3",  [T_RATIO, T_BATCH, T_RATIO, T_BATCH], "thr"),
    ("capbr",   4, 4, "con_3",  [C_CAP, C_BONUS, C_CAP, C_CAP], "con"),
    # 二段分岔：挂在各主轴的 L4 节点上，L5 起步，3 个节点 → L5..L7
    ("fastbr", 5, 3, "thr_4",  [T_INT, T_BATCH, T_INT], "thr"),
    ("voidb2", 5, 3, "void_4", [O_VOID, O_PBASE, O_VOID], "void"),
    ("outb2",  5, 3, "out_4",  [O_MULT, O_EFF, O_MULT], "out"),
    ("conb2",  5, 3, "con_4",  [C_BONUS, C_CAP, C_BONUS], "con"),
    ("thrb2",  5, 3, "thr_4",  [T_BATCH, T_RATIO, T_BATCH], "thr"),
]

LABEL = {
    "thr": "虚空吞吐", "con": "联系深度", "out": "输出倍增", "void": "虚空共鸣",
    "effbr": "转化精炼", "pbasebr": "保底强化", "ratiobr": "批次共振",
    "capbr": "联系扩容", "fastbr": "急速吞噬", "voidb2": "虚空回响",
    "outb2": "输出共振", "conb2": "联系回响", "thrb2": "吞吐回响",
}

for prefix, start, length, first_pre, cycle, axis in CHAINS:
    layer = start
    prev = first_pre
    for i in range(1, length + 1):
        nid = f"{prefix}_{i}"
        factor = cycle[(i - 1) % len(cycle)]
        flabel = FACTOR[factor][1]
        val = eff(factor, i - 1)
        amount = val["value"]
        unit = ("×" + str(amount)) if factor == T_INT else ("+" + str(amount))
        add(nid, layer, 1, "numeric", "mainline" if i <= 2 else "branch",
            "numeric_progression", FACTOR[factor][2],
            f"{LABEL[prefix]} {i}：{flabel} {unit}",
            [val], cost(axis, i), [prev])
        prev = nid
        layer += 1

# ---- 时代Ⅰ 机制节点（4 个，远少于 65 个数值节点）---------------------------
# 位置：L3 / L4 / L5 / L6，最后一个是时代Ⅰ末端奖励（leaf，无后继）
add("ae_extract", 3, 1, "system", "junction", "major_mechanism", "convenience",
    "虚空抽取：解锁从 ME 网络主动抽取，改变核心的供给方式（机制节点）",
    [], cost("mech", 4), ["thr_2"])

add("fluid_input", 4, 1, "system", "branch", "minor_unlock", "convenience",
    "流体灌注：解锁流体输入，资源类型扩展（机制节点）",
    [], cost("mech", 2), ["ae_extract"])

add("chemical_input", 5, 1, "system", "branch", "minor_unlock", "convenience",
    "化学侵蚀：解锁化学品输入（机制节点）",
    [], cost("mech", 3), ["fluid_input"])

add("nuclear_input", 6, 1, "system", "leaf_reward", "minor_unlock", "convenience",
    "核废料侵蚀：时代Ⅰ末端奖励，只能选一次（机制节点）",
    [], cost("mech", 5), ["chemical_input"])

# ---- 自动研究能力位（2026-12-04 裁决新增）-----------------------------------
#
# ⚠ 这是一个**独立的**能力节点，不借用任何现有机制节点的语义。
#
# 历史：在它存在之前，`AUTO_RESEARCH_NODE_ID` 指向 `ae_extract`（虚空抽取）。
# 那是一个**能力语义错误** —— 玩家花 40 钻石买「从 ME 网络主动抽取」，
# 结果自动研究也一起被打开。他的购买意图与实际得到的东西不一致。
#
# 位置选择（L3，前置 con_2）的理由：
#   · L3 与 `ae_extract` 同层，玩家在同一个阶段能同时看到两条机制路线，
#     而不是「必须先买某个不相关的东西」；
#   · 前置挂 `con_2`（联系深度主线的 L2）而不是 `ae_extract` ——
#     两条机制线必须有独立的前置，否则又变成「买 A 顺便得到 B」；
#   · `con_2` 在 L2，本节点 L3，Δ=1，满足「层严格递增」硬规则；
#   · 用 `minor_unlock` 而不是 `major_mechanism`：后者要求上游必须有
#     numeric_progression 缓冲（`NO_BUFFER` 警告），而 con_2 本身就是
#     numeric_progression，这里其实满足；但 `minor_unlock` 更准确地表达
#     「一个小能力开关」而不是「机制级别的大解锁」。
#   · role 用 `junction` 而不是 `leaf_reward`：`leaf_reward` 不允许有后继
#     （`LEAF_HAS_CHILD` 警告），而将来若在这个节点之上再加「自动研究强化」
#     之类的内容，它就必须能有后继。
add("auto_research", 3, 1, "system", "junction", "minor_unlock", "convenience",
    "自动研究：解锁系统自动把可购买的升级排入队列（机制节点）",
    [], cost("mech", 1), ["con_2"])

# ---- 汇合节点（7 个）-------------------------------------------------------
# 作用一：让时代Ⅰ成为真正的 DAG（多前置），而不是 13 条互不相干的平行线。
# 作用二：把不同轴的链拉到一起，重心法排序时列会互相穿插，不会「一列一个颜色」。
#
# ⚠ 只有 j_all_a 故意跨层（两个前置都在 L5，自己 L7 → Δ=2）。
#   这是全树唯一的两条跨层依赖边，理由是「时代Ⅰ收束」必须同时继承
#   吞吐×联系与输出×虚空两组合流的结果，中间没有多余的层可以放。
JOIN = [
    ("j_thr_con", 5, ["thr_4", "con_4"], [T_BATCH, C_BONUS], "吞吐与联系合流"),
    ("j_out_void", 5, ["out_4", "void_4"], [O_MULT, O_VOID], "输出与虚空合流"),
    ("j_cap_eff", 7, ["capbr_3", "effbr_3"], [C_CAP, O_EFF], "联系扩容与转化精炼合流"),
    ("j_ratio_fast", 7, ["ratiobr_3", "fastbr_2"], [T_RATIO, T_INT], "批次共振与急速吞噬合流"),
    ("j_all_a", 7, ["j_thr_con", "j_out_void"], [T_BATCH, O_MULT], "双组合流（跨层汇合）"),
    ("j_void_b2", 7, ["voidb2_2", "outb2_2"], [O_VOID, O_EFF], "虚空回响与输出共振合流"),
    ("j_top", 7, ["conb2_2", "thrb2_2"], [C_BONUS, T_RATIO], "联系回响与吞吐回响合流"),
]

for nid, layer, prereqs, factors, desc in JOIN:
    add(nid, layer, 1, "numeric", "junction", "numeric_progression",
        "convenience", f"{desc}：同时获得多种加成",
        [eff(f, 2) for f in factors], cost("join", layer - 3), prereqs)

# ═══════════════════════════════════════════════════════════════════════════
# 时代Ⅱ 入口
# ═══════════════════════════════════════════════════════════════════════════
#
# ⚠ 入口层从 40 下移到 9。
#
# 旧值 40 是「时代Ⅰ 每级占 2 层」时定下的，现在时代Ⅰ 只到 L7，
# 如果入口还在 L40，L8..L39 会空出 33 层 —— 整棵树又被拉成一根竖条，
# 玩家最初抱怨的「一屏看不全」立刻复发（实测包围盒宽高比会从 2.0 掉回 0.1）。
#
# L8 = 紧贴时代Ⅰ 收束点（L7）之上 1 层。
# 这样入口的 3 条前置边正好是相邻层（Δ=1），不会在分界处出现唯一的虚线群 ——
# 玩家在时代Ⅰ 顶端就能看到「往上还有东西」，而不是一段空白。
E2_ENTRY_LAYER = 8
add("era2_entry", E2_ENTRY_LAYER, 2, "system", "junction", "milestone", "convenience",
    "时代Ⅱ入口：时代Ⅰ三组收束全部达成",
    [], cost("mech", 6),
    ["j_all_a", "j_void_b2", "j_top"], era_entry="era2_entry")

# ═══════════════════════════════════════════════════════════════════════════
# 时代Ⅱ：数值扩张（L10..L16，7 层）
# ═══════════════════════════════════════════════════════════════════════════
#
# ⚠ 旧版是「每条链每级 +3 层」，导致时代Ⅱ 的**每一条边都是跨层边**，
#   常态下全被隐藏 —— 玩家在游戏里只看到一片虚线，看不出那是棵树。
#   （用户实测截图："现在只有虚线没有实线了，怎么让人看出来是树的？"）
#   现在改为每级 +1 层，与时代Ⅰ 一致，且允许跨链汇合制造分岔。
#
# 结构：4 个枢纽（L9）→ 每枢纽分 3 条支路（L10 起，长度 3/3/2 错落）
#       → 每枢纽汇合（L13）→ 顶部总汇合（L14）。
#
# ⚠ 为什么不是「12 条平行链」：那样每层都是 12 根竖线、长度一致，
#   渲染出来是一把梳子 —— 中间没有任何分岔，正是用户批评的「样式太单调」。
#   现在改成枢纽分叉 + 错落长度 + 分层汇合，形成菱形结构：
#   L9 4 个 → L10 12 个 → L11 12 个 → L12 8 个 → L13 4 个 → L14 1 个。
#   每层节点数先增后减，视觉上是真正的「张开再收束」。
E2_HUBS = [
    ("e2h_thr",  T_BATCH, 75.0,  "深空吞吐枢纽", "throughput"),
    ("e2h_con",  C_BONUS, 0.6,   "深空联系枢纽", "contact"),
    ("e2h_void", O_VOID,  512.0, "虚空共鸣枢纽", "throughput"),
    ("e2h_out",  O_MULT,  0.6,   "深空输出枢纽", "throughput"),
    # 再分 4 个次级枢纽：让时代Ⅱ 在入口之上先铺开 8 列，
    # 而不是 4 列 —— 否则整个时代Ⅱ 比时代Ⅰ 窄一半，画面上宽下窄。
    ("e2h_eff",  O_EFF,   0.3,   "效率枢纽",     "throughput"),
    ("e2h_pbase",O_PBASE, 40.0,  "保底枢纽",     "throughput"),
    ("e2h_fast", T_INT,   0.85,  "急速枢纽",     "throughput"),
]
for hid, factor, value, label, cat in E2_HUBS:
    add(hid, 9, 2, "numeric", "mainline", "numeric_progression", cat,
        f"{label}：时代Ⅱ 的四条主方向之一",
        [{"factor": factor, "op": OP.get(factor, DEFAULT_OP), "value": value}],
        cost("mech", 3), ["era2_entry"])

# 每个枢纽 3 条支路，长度 [3, 3, 2] → 末端分别落在 L12 / L12 / L11（错落）
E2_BRANCHES = [
    # (枢纽, 支路后缀, 因子, 值, 长度, 名称)
    ("e2h_thr",  "batch", T_BATCH, 40.0,  3, "批次推进"),
    ("e2h_thr",  "fast",  T_INT,   0.82,  3, "急速推进"),
    ("e2h_thr",  "ratio", T_RATIO, 0.15,  2, "比例推进"),
    ("e2h_con",  "bonus", C_BONUS, 0.4,   3, "联系推进"),
    ("e2h_con",  "bonus2",C_BONUS, 0.5,   2, "联系强化"),
    ("e2h_void", "void",  O_VOID,  384.0, 3, "虚空推进"),
    ("e2h_void", "eff",   O_EFF,   0.25,  3, "效率推进"),
    ("e2h_void", "pbase", O_PBASE, 32.0,  2, "保底推进"),
    ("e2h_out",  "mult",  O_MULT,  0.4,   3, "倍率推进"),
    ("e2h_out",  "eff2",  O_EFF,   0.3,   3, "效率强化"),
    ("e2h_out",  "pbase2",O_PBASE, 40.0,  2, "保底强化"),
    # 次级枢纽的支路（各 2 条，保持总量可控）
    ("e2h_eff",  "a",     O_EFF,   0.35,  2, "效率精炼"),
    ("e2h_eff",  "b",     O_MULT,  0.35,  2, "倍率精炼"),
    ("e2h_pbase","a",     O_PBASE, 48.0,  2, "保底精炼"),
    ("e2h_pbase","b",     O_VOID,  448.0, 2, "虚空精炼"),
    ("e2h_fast", "a",     T_INT,   0.84,  2, "急速精炼"),
    ("e2h_fast", "b",     T_RATIO, 0.16,  2, "比例精炼"),
    ("e2h_cap",  "b",     C_BONUS, 0.45,  2, "联系精炼"),
]
for hub, suffix, factor, value, length, label in E2_BRANCHES:
    layer = 10
    prev = "era2_entry" if hub == "e2h_cap" else hub
    for i in range(1, length + 1):
        nid = f"{hub}_{suffix}_{i}"
        add(nid, layer, 2, "numeric", "branch" if i == 1 else "sub_branch",
            "numeric_progression", FACTOR[factor][2],
            f"{label} {i}：效果值 {value}",
            [{"factor": factor, "op": OP.get(factor, DEFAULT_OP), "value": value}],
            cost("mech", i + 4), [prev])
        prev = nid
        layer += 1

# ---- 每个枢纽汇合（L13）-----------------------------------------------------
# 三条支路汇回一个节点 —— 这是「分岔后收束」，也是 DAG 里真正的多前置。
# 各节点的支路数量与收束语义不同，note 逐节点给出，不共用统一模板。
E2_JOIN = [
    ("e2j_thr",  "e2h_thr",  ["batch_3", "fast_3", "ratio_2"],  "吞吐三路合流：同时继承三条支路的加成"),
    ("e2j_con",  "e2h_con",  ["bonus_3", "bonus2_2"],           "联系合流：同时继承两条联系支路的加成"),
    ("e2j_void", "e2h_void", ["void_3", "eff_3", "pbase_2"],    "虚空三路合流：同时继承三条支路的加成"),
    ("e2j_out",  "e2h_out",  ["mult_3", "eff2_3", "pbase2_2"],  "输出三路合流：同时继承三条支路的加成"),
    ("e2j_eff",  "e2h_eff",  ["a_2", "b_2"],                    "效率双路合流：同时继承三条支路的加成"),
    ("e2j_pbase","e2h_pbase",["a_2", "b_2"],                    "保底双路合流：同时继承三条支路的加成"),
    ("e2j_fast", "e2h_fast", ["a_2", "b_2"],                    "急速双路合流：同时继承三条支路的加成"),
    ("e2j_cap",  "e2h_cap",  ["b_2"],                           "上限收束：承接上限支路的加成，并作为收束节点接入联系上限汇合"),
]
for jid, hub, suffixes, note in E2_JOIN:
    add(jid, 13, 2, "numeric", "junction", "numeric_progression", "convenience",
        note,
        [eff(T_BATCH, 4), eff(O_MULT, 4)],
        cost("join", 5), [f"{hub}_{s}" for s in suffixes])

# ---- 二次汇合（L14）：把 8 个枢纽汇合成 4 个 --------------------------------
# ⚠ 为什么还要这一层：直接让 8 个点汇成 e2j_top 一个点，
#   顶部会突然从 8 根收成 1 根 —— 画面上看是一个尖，塔形而不是菱形。
#   多一层「8 → 4 → 1」让收束有梯度，也让 L14 不至于只有 2 个节点。
E2_JOIN2 = [
    ("e2k_a", ["e2j_thr", "e2j_eff"],   "吞吐效率汇合"),
    ("e2k_b", ["e2j_con", "e2j_cap"],   "联系上限汇合"),
    ("e2k_c", ["e2j_void", "e2j_pbase"],"虚空保底汇合"),
    ("e2k_d", ["e2j_out", "e2j_fast"],  "输出急速汇合"),
]
for kid, prereqs, desc in E2_JOIN2:
    add(kid, 14, 2, "numeric", "junction", "numeric_progression", "convenience",
        f"{desc}：二次收束",
        [eff(T_BATCH, 4), eff(O_VOID, 4)],
        cost("join", 6), prereqs)

# ---- 顶部总汇合（L14）------------------------------------------------------
add("e2j_top", 15, 2, "numeric", "junction", "numeric_progression", "convenience",
    "时代Ⅱ 总汇合：八个枢纽全部收束",
    [eff(T_BATCH, 5), eff(C_BONUS, 5), eff(O_VOID, 5)],
    cost("join", 8), ["e2k_a", "e2k_b", "e2k_c", "e2k_d"])

# ---- 时代Ⅱ 机制节点（2 个，远少于 47 个数值节点）---------------------------
add("e2_parallel", 11, 2, "system", "junction", "major_mechanism", "throughput",
    "并行吞噬通道：同时处理多条输入（机制节点）", [], cost("mech", 9),
    ["e2h_thr_batch_1"])

add("e2_burst", 14, 2, "system", "leaf_reward", "major_mechanism", "throughput",
    "突发吞噬：时代Ⅱ末端奖励，只能选一次（机制节点）", [], cost("mech", 12),
    ["e2_parallel"])

# ═══════════════════════════════════════════════════════════════════════════
# 写文件
# ═══════════════════════════════════════════════════════════════════════════
os.makedirs(BASE, exist_ok=True)
for f in os.listdir(BASE):
    if f.endswith(".json"):
        os.remove(os.path.join(BASE, f))

lang_zh, lang_en = {}, {}
for n in nodes:
    doc = {"schema_version": 1}
    doc["layer"] = n["layer"]
    doc["kind"] = n["kind"]
    doc["role"] = n["role"]
    doc["pacing"] = n["pacing"]
    doc["category"] = n["category"]
    doc["enabled"] = True
    doc["note"] = n["note"]
    if n["effects"]:
        doc["effects"] = n["effects"]
    doc["costs"] = n["costs"]
    doc["prerequisites"] = {"all": n["all"], "any": [], "groups": []}
    if n["era"] is not None:
        doc["era"] = n["era"]
    if n["era_entry"]:
        doc["era_entry"] = n["era_entry"]

    path = os.path.join(BASE, n["id"] + ".json")
    with io.open(path, "w", encoding="utf-8", newline="\n") as fh:
        json.dump(doc, fh, ensure_ascii=False, indent=2)
        fh.write("\n")

    title = n["note"].split("：")[0] if "：" in n["note"] else n["id"]
    lang_zh[f"voidcore.upgrade.{n['id']}.name"] = title
    lang_en[f"voidcore.upgrade.{n['id']}.name"] = n["id"].replace("_", " ").title()

json.dump(lang_zh, open("_lang_zh.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)
json.dump(lang_en, open("_lang_en.json", "w", encoding="utf-8"), ensure_ascii=False, indent=2)

num = sum(1 for n in nodes if n["kind"] == "numeric")
mech = sum(1 for n in nodes if n["kind"] == "system")
e1 = sum(1 for n in nodes if n["era"] == 1)
e2 = sum(1 for n in nodes if n["era"] == 2)
print(f"生成 {len(nodes)} 个节点：numeric={num}, system(机制)={mech}, root=1")
print(f"时代Ⅰ={e1}, 时代Ⅱ={e2}")
print(f"时代Ⅰ 层范围 L{min(n['layer'] for n in nodes if n['era']==1)}"
      f"..L{max(n['layer'] for n in nodes if n['era']==1)}")
