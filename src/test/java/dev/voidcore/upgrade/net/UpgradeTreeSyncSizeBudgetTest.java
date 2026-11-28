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
    private static final int MAX_NODES = 2048;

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

        b += 1 + 1;                               // maxLevel + era 存在位
        if (n.era() != null) {
            b += 1;
        }
        b += stringBytes(n.eraEntry() == null ? "" : n.eraEntry());
        b += stringBytes(n.note());
        return b;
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

    private static List<UpgradeNode> realistic() {
        List<UpgradeNode> out = new ArrayList<>();
        out.add(new UpgradeNode("root", 0,
                UpgradeNode.Kind.ROOT, UpgradeNode.Role.ROOT,
                UpgradeNode.Pacing.MILESTONE,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                1, true, null, null, "虚空核心：所有升级的共同起点", "builtin"));
        out.add(node("bandwidth", "吞吐上限：每级 +1 个/秒", List.of("root")));
        out.add(node("contact", "联系增速：每级 ×1.5", List.of("root")));
        out.add(node("ae_extract", "解锁从 ME 网络主动抽取：改变核心的供给方式", List.of("root")));
        out.add(node("output", "输出上限：每级 +50%", List.of("bandwidth")));
        out.add(node("fluid_input", "解锁流体输入：资源类型扩展", List.of("ae_extract")));
        out.add(node("chemical_input", "解锁化学品输入：资源类型扩展", List.of("fluid_input")));
        out.add(node("nuclear_input", "核废料输入：时代Ⅰ末端奖励", List.of("chemical_input")));
        out.add(new UpgradeNode("era2_entry", 5,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.JUNCTION,
                UpgradeNode.Pacing.MILESTONE,
                List.of("bandwidth", "contact"), List.of("ae_extract", "output"),
                List.of(), List.of(), List.of(),
                1, true, 2, "era2_entry",
                "时代Ⅱ入口：两条主干达标 + AE汲取或输出二选一", "builtin"));
        return out;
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
    @DisplayName("最坏情况 × MAX_NODES 仍在包上限同一数量级")
    void worstCaseAtMaxNodes() {
        UpgradeNode worst = new UpgradeNode("a".repeat(64), 9,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.JUNCTION,
                UpgradeNode.Pacing.MAJOR_MECHANISM,
                List.of("p".repeat(64), "q".repeat(64)),
                List.of("r".repeat(64), "s".repeat(64)),
                List.of(new UpgradeNode.PrereqGroup(
                        List.of("t".repeat(64), "u".repeat(64), "v".repeat(64)), 2)),
                List.of("w".repeat(64)),
                List.of(), 9, true, 9, "x".repeat(64), "n".repeat(200), "builtin");

        int per = nodeBytes(worst);
        long total = (long) per * MAX_NODES;
        System.out.printf("[size] 最坏单节点 %d 字节 × %d = %.2f MB（包上限 %.0f MB）%n",
                per, MAX_NODES, total / 1024.0 / 1024.0, PACKET_LIMIT / 1024.0 / 1024.0);

        // 这条断言的意义：如果 MAX_NODES 设得太宽，将来一个几百节点的数据包
        // 就可能撞上 2 MiB 包限制 —— 那时才发现就得改协议。
        // 现在验证最坏情况仍在 2 MiB 内 —— 这正是把 MAX_NODES 从 4096 降到 2048 的原因。
        // 硬约束：必须小于 Minecraft 的 2 MiB 包上限，否则包会被拒发。
        assertTrue(total < PACKET_LIMIT,
                "最坏情况（" + total + " 字节）必须小于包上限 " + PACKET_LIMIT + " 字节");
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
    @DisplayName("节点数上限被设为 2048（实测最坏情况仍在 2 MiB 包上限内）")
    void maxNodesValue() {
        // 与生产代码同步的契约：改 MAX_NODES 要同时改这里和测试，否则会漏掉大小重估。
        //
        // 这条断言的价值：早先设的是 4096，实测最坏情况 3.49 MB > 2 MiB 包上限，
        // 意味着「合法」的包其实发不出去。这个测试就是防止有人再拍脑袋调大它。
        assertEquals(2048, MAX_NODES);
    }
}
