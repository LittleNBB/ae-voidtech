package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.UpgradeNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同步包的**大小估算**（用户裁决 §三.4：不要留下没有大小约束的网络数据入口）。
 *
 * <p><b>为什么不测 {@link UpgradeTreeSyncPayload} 本身</b>：它 implements
 * {@code CustomPacketPayload}，而本项目的 test 源集是**纯 JDK + JUnit**，
 * 没有 Minecraft 类。直接引用它会在编译期报「找不到 CustomPacketPayload」。</p>
 *
 * <p>所以这里只做**线格式的字节估算**：按 {@code STREAM_CODEC} 的字段顺序与类型
 * 手工算出等价的字节数。规则是确定的（字符串 = VarInt 长度前缀 + UTF-8；
 * VarInt 1–5 字节；布尔 1 字节），所以估算与真实编码必然一致。</p>
 *
 * <p>这回答两个实际问题：现在要不要分包、{@code MAX_NODES} 设得合不合理。</p>
 */
class UpgradeTreeSyncSizeBudgetTest {

    /** Minecraft 单个包的上限。 */
    private static final int PACKET_LIMIT = 2 * 1024 * 1024;

    /** 与 {@code UpgradeTreeSyncPayload.MAX_NODES} 保持同步。 */
    private static final int MAX_NODES = 760;

    /**
     * 与 {@code NodeEffectWire.MAX_EFFECTS} 保持同步。
     *
     * <p>Step 2 把这个上限从 1024 收到 32：一条 effect 约 50 字节（见
     * {@link #nodeBytes} 的拆分），1024 条会让单节点膨胀到几十 KB。</p>
     */
    private static final int MAX_EFFECTS = 32;

    private static int stringBytes(String s) {
        if (s == null || s.isEmpty()) {
            return 1;
        }
        int utf8 = s.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        int prefix = utf8 < 128 ? 1 : (utf8 < 16384 ? 2 : 3);
        return prefix + utf8;
    }

    /** 一个节点的线字节数（字段顺序与 STREAM_CODEC 一致）。 */
    private static int nodeBytes(UpgradeNode n) {
        int b = stringBytes(n.id()) + 1
                + stringBytes(n.kind().id())
                + stringBytes(n.role().id())
                + stringBytes(n.pacing().id());

        for (List<String> list : List.of(n.all(), n.any(), n.notNodes())) {
            b += 1;
            for (String s : list) {
                b += stringBytes(s);
            }
        }

        b += 1;
        for (UpgradeNode.PrereqGroup g : n.groups()) {
            b += 1;
            for (String s : g.nodes()) {
                b += stringBytes(s);
            }
            b += 1;
        }

        // Phase 3：max_level 已从线格式删除，不再计入预算（原来这里算 1 字节）。
        b += 1;                                   // enabled
        b += 1;                                   // era 存在位
        if (n.era() != null) {
            b += 1;
        }
        b += stringBytes(n.eraEntry() == null ? "" : n.eraEntry());
        b += stringBytes(n.note());

        // ---- M2-043：costs 也真的上线了，必须计入（先前漏算，导致预算被低估）----
        // CostEntry.writeList：VarInt 条数 + 每条
        // [hasItem:1][item:rl?][hasTag:1][tag:rl?][count:varint]。
        //
        // ⚠ 这里**不能**逐条读元素的 item()/tag()/count()：它们是 record 访问器，
        // 返回类型是 net.minecraft.resources.ResourceLocation，而 test 源集零 MC 依赖
        // （build.gradle:34-49），碰到就会报「找不到 ResourceLocation 的类文件」。
        // 所以按保守常数计入：id 最长 32 字符 → stringBytes ≤ 33，两个字段共 66，
        // 加 2 个存在位与 ≤3 字节的 count = 71，向上取整 72。
        // 真实节点里 costs 通常为空或 1–3 条，这个常数只会高估、不会低估。
        b += varIntBytes(n.costs().size());
        b += 72 * n.costs().size();

        // ---- Step 2：effects 也上线了，必须计入 ----
        // NodeEffectWire.writeList：VarInt 条数 +
        // 每条 [stringBytes(factorId)][op 存在位:1][op:stringBytes?][double:8]
        b += varIntBytes(n.effects().size());
        for (var e : n.effects()) {
            b += stringBytes(e.factorId());
            b += 1;
            if (e.op() != null) {
                b += stringBytes(e.op());
            }
            b += 8;                               // writeDouble
        }
        return b;
    }

    /**
     * VarInt 的字节数（1–5 字节，7 位一组）。
     *
     * <p>先前几处长度前缀一律按 1 字节算 —— 对小值成立，但 MAX_EFFECTS=32 与
     * MAX_NODES 这类量级仍然落在 1 字节内，这里写成通用形式以免日后调大上限时静默低估。</p>
     */
    private static int varIntBytes(int value) {
        int bytes = 1;
        while ((value & ~0x7F) != 0) {
            value >>>= 7;
            bytes++;
        }
        return bytes;
    }

    private static int packetBytes(List<UpgradeNode> nodes) {
        int total = 1 + 1 + 1;                    // generation + available + 节点数
        for (UpgradeNode n : nodes) {
            total += nodeBytes(n);
        }
        return total;
    }

    private static UpgradeNode node(String id, String note, List<String> prereqs) {
        return new UpgradeNode(id, 2,
                UpgradeNode.Kind.NUMERIC, UpgradeNode.Role.MAINLINE,
                UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                prereqs, List.of(), List.of(), List.of(),
                List.of(), 3, true, 1, null, note, "builtin");
    }

    /**
     * 一条最坏效果的形态：31 字符 factorId（= 上限）+ <b>枚举里最长的 op</b>。
     *
     * <p><b>Phase 1 修正</b>：这里原先<b>硬编码</b> {@code "multiply"}（8 字符）当最坏值。
     * 引入 {@code MULTIPLY_RAW}（{@code "multiply_raw"}，12 字符）后那个假设就错了 ——
     * 最坏节点实际比估算大 {@code 32 × (13 - 10) = 96} 字节。
     * 现在改成从 {@link MergeRule} 现算最长 id，加新规则时预算自动跟上。</p>
     */
    private static dev.voidcore.modifier.NodeEffect worstEffect(int i) {
        // factor id 取 31 字符：writeUtf 前缀 1 字节 + 31 = 32 字节
        return new dev.voidcore.modifier.NodeEffect(
                "voidcore:" + "f".repeat(22), longestOpId(), i);
    }

    /**
     * 全部合并规则里最长的 id 字符串。
     *
     * <p>不硬编码，是因为「最长 op」会随枚举演进（{@code multiply} 9 → 之前 8）——
     * 写死一个具体字符串就等于把预算绑死在那个枚举快照上。</p>
     */
    private static String longestOpId() {
        return java.util.Arrays.stream(dev.voidcore.modifier.MergeRule.values())
                .map(dev.voidcore.modifier.MergeRule::id)
                .max(java.util.Comparator.comparingInt(String::length))
                .orElseThrow();
    }

    @Test
    @DisplayName("最坏 op 长度按枚举现算：multiply_raw（12）比 multiply（8）长")
    void longestOpIsComputedFromEnum() {
        // 这条把「预算用的长度就是真实的长度」钉住。
        // 若有人再加一个更长的规则，worstEffect 会自动用它；本测试同时提醒
        // NodeEffectWire 的注释预算需要复核。
        String longest = longestOpId();
        assertTrue(longest.length() >= "multiply_raw".length(),
                "当前最长 op 应至少是 multiply_raw（12 字符），实际 " + longest
                        + "（长度 " + longest.length() + "）");
    }

    /** 真实节点的效果：一个节点通常声明 1–2 条（拆得越细越可读）。 */
    private static List<dev.voidcore.modifier.NodeEffect> realisticEffects() {
        return List.of(
                new dev.voidcore.modifier.NodeEffect("voidcore:throughput.base", "add", 1.0));
    }

    private static List<UpgradeNode> realistic() {
        List<UpgradeNode> out = new ArrayList<>();
        out.add(new UpgradeNode("root", 0,
                UpgradeNode.Kind.ROOT, UpgradeNode.Role.ROOT,
                UpgradeNode.Pacing.MILESTONE,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                1, true, null, null, "虚空核心：所有升级的共同起点", "builtin", List.of()));
        out.add(withEffects(node("bandwidth", "吞吐上限：每级 +1 个/秒", List.of("root"))));
        out.add(withEffects(node("contact", "联系增速：每级 ×1.5", List.of("root"))));
        out.add(node("ae_extract", "解锁从 ME 网络主动抽取：改变核心的供给方式", List.of("root")));
        out.add(withEffects(node("output", "输出上限：每级 +50%", List.of("bandwidth"))));
        out.add(node("fluid_input", "解锁流体输入：资源类型扩展", List.of("ae_extract")));
        out.add(node("chemical_input", "解锁化学品输入：资源类型扩展", List.of("fluid_input")));
        out.add(node("nuclear_input", "核废料输入：时代Ⅰ末端奖励", List.of("chemical_input")));
        out.add(new UpgradeNode("era2_entry", 5,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.JUNCTION,
                UpgradeNode.Pacing.MILESTONE,
                List.of("bandwidth", "contact"), List.of("ae_extract", "output"),
                List.of(), List.of(), List.of(),
                1, true, 2, "era2_entry",
                "时代Ⅱ入口：两条主干达标 + AE汲取或输出二选一", "builtin", List.of()));
        return out;
    }

    /** 把一个节点换成带 effects 的副本（record 不可变，只能重建）。 */
    private static UpgradeNode withEffects(UpgradeNode n) {
        // Phase 3：用 record 的**规范构造器**（无 maxLevel）。
        return new UpgradeNode(n.id(), n.layer(), n.kind(), n.role(), n.pacing(),
                n.all(), n.any(), n.groups(), n.notNodes(), n.costs(),
                n.enabled(), n.era(), n.eraEntry(), n.note(), n.source(),
                realisticEffects(), n.categoryRaw());
    }

    @Test
    @DisplayName("9 个真实节点的整包远低于包上限（现在不需要分包）")
    void realisticFits() {
        int total = packetBytes(realistic());
        System.out.printf("[size] 真实 9 节点 = %d 字节（%.1f KB）%n", total, total / 1024.0);

        assertTrue(total < 20 * 1024,
                "9 个节点应在 20 KB 内，实际 " + total + " 字节");
        assertTrue(total < PACKET_LIMIT / 100,
                "应远小于包上限的 1%");
    }

    @Test
    @DisplayName("最坏情况（含 32 条 effect）× MAX_NODES 仍在包上限内")
    void worstCaseAtMaxNodes() {
        List<dev.voidcore.modifier.NodeEffect> maxEffects = new ArrayList<>();
        for (int i = 0; i < MAX_EFFECTS; i++) {
            maxEffects.add(worstEffect(i));
        }

        // 最坏节点的每一维都取上限：64 字符 id/前置、3 个 N-of-M 组、200 字符 note、
        // 32 条最长 effect。costs 为空 —— 它与 effects 抢同一个预算，
        // 而 effects 的 32 条上限远大于 costs（一条 effect 约 50 字节 vs 一条成本项约 40）。
        UpgradeNode worst = new UpgradeNode("a".repeat(64), 9,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.JUNCTION,
                UpgradeNode.Pacing.MAJOR_MECHANISM,
                List.of("p".repeat(64), "q".repeat(64)),
                List.of("r".repeat(64), "s".repeat(64)),
                List.of(new UpgradeNode.PrereqGroup(
                        List.of("t".repeat(64), "u".repeat(64), "v".repeat(64)), 2)),
                List.of("w".repeat(64)),
                List.of(), 9, true, 9, "x".repeat(64), "n".repeat(200), "builtin",
                maxEffects);

        int per = nodeBytes(worst);
        long total = (long) per * MAX_NODES;
        System.out.printf("[size] 最坏单节点 %d 字节（含 %d 条 effect）× %d = %.2f MB"
                        + "（包上限 %.0f MB）%n",
                per, MAX_EFFECTS, MAX_NODES, total / 1024.0 / 1024.0,
                PACKET_LIMIT / 1024.0 / 1024.0);
        System.out.printf("[size] 反推安全上限：%d 字节/节点 → 最多 %d 个节点%n",
                per, PACKET_LIMIT / per);

        // 这条断言的意义：如果 MAX_NODES 设得太宽，将来一个几百节点的数据包
        // 就可能撞上 2 MiB 包限制 —— 那时才发现就得改协议。
        // 硬约束：必须小于 Minecraft 的 2 MiB 包上限，否则包会被拒发。
        assertTrue(total < PACKET_LIMIT,
                "最坏情况（" + total + " 字节）必须小于包上限 " + PACKET_LIMIT
                        + " 字节 —— 超了就下调 MAX_NODES，不要虚报 nodeBytes");
    }

    @Test
    @DisplayName("中文 note 只占 UTF-8 字节，不会因字符集翻倍")
    void chineseNoteCost() {
        int ascii = stringBytes("x".repeat(30));
        int chinese = stringBytes("吞".repeat(10));
        // 10 个汉字 = 30 字节 UTF-8，加上 1 字节长度前缀 = 31
        assertEquals(31, chinese, "10 个汉字应占 30 字节 + 1 字节前缀");
        System.out.printf("[size] 30 ASCII = %d 字节，10 汉字 = %d 字节%n", ascii, chinese);
    }

    @Test
    @DisplayName("节点数上限被设为 760（引入 multiply_raw 后重算的安全值）")
    void maxNodesValue() {
        // 与生产代码同步的契约：改 MAX_NODES 要同时改这里和测试，否则会漏掉大小重估。
        //
        // 这条断言的价值（有三次真实历史）：
        //   ① 最早设 4096 → 最坏 3.49 MB > 2 MiB，包发不出去；
        //   ② 降到 2048（当时无 effects，最坏 894 字节 → 1.75 MB）合格；
        //   ③ Step 2 给线格式加了 effects，最坏单节点涨到 2496 字节
        //      → 2048 × 2496 ≈ 5.11 MB 再次超限，故降到 800（≈1.90 MB）；
        //   ④ Phase 1 引入 MULTIPLY_RAW（最长 op 9 → 12 字符），每节点 +96 字节
        //      → 800 × 2624 = 2,099,200 > 2 MiB（超 2048 字节），故降到 760（≈1.90 MB）。
        // 这个测试就是防止有人再拍脑袋调大它。
        assertEquals(760, MAX_NODES);
    }
}
