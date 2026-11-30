package dev.voidcore.upgrade.queue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * 守护 {@link QueueFingerprint} 的<b>覆盖面</b>。
 *
 * <h2>为什么这个测试类最重要</h2>
 * <p>裁决要求「服务端队列快照发生变化时才同步」，并逐条列出了必须覆盖的七类内容：
 * 状态、缺口及数量、阻塞原因、探测进度、活动/待删除状态、本轮动作、暂停原因。</p>
 *
 * <p>若指纹漏掉某一类，那一类变化就<b>永远不会推送到客户端</b> ——
 * 玩家会看到面板停在一个过时的状态，且没有任何报错、没有任何日志。
 * 这是本项目里最隐蔽的一类失败：它看起来像「界面不刷新」的显示 bug，
 * 而根因在服务端的一个字符串拼接漏了一个字段。</p>
 *
 * <p>所以这里<b>逐条对应裁决的七项</b>各写一条断言。任何一项被删掉，
 * 对应测试立刻变红。</p>
 *
 * <p><b>零 Minecraft 依赖</b>：只用 {@code java.util}。</p>
 */
class QueueFingerprintTest {

    // =====================================================================================
    // A. 稳定性
    // =====================================================================================

    @Nested
    @DisplayName("A. 相同内容必须得到相同指纹（否则每轮都会发包）")
    class Stability {

        @Test
        @DisplayName("完全相同的输入 → 相同指纹")
        void identicalInputs() {
            assertEquals(build(one("n", "READY", "", 0, 0, false, List.of()), "等待", "", 8),
                    build(one("n", "READY", "", 0, 0, false, List.of()), "等待", "", 8));
        }

        @Test
        @DisplayName("null 参数被规范化，不抛 NPE")
        void nullSafe() {
            String a = QueueFingerprint.of(null, null, null, 0);
            String b = QueueFingerprint.of(List.of(), "", "", 0);
            assertEquals(a, b, "null 与空应当等价，否则首次同步会多发一次");
        }
    }

    // =====================================================================================
    // B. 七类内容逐条覆盖（对应裁决）
    // =====================================================================================

    @Nested
    @DisplayName("B. 七类变化必须被认出（逐条对应裁决）")
    class SevenCoveredClasses {

        private String baseline() {
            return build(one("n", "READY", "", 0, 0, false, List.of()), "等待", "", 8);
        }

        @Test
        @DisplayName("① 状态变化")
        void status() {
            assertNotEquals(baseline(),
                    build(one("n", "BLOCKED_MATERIALS", "", 0, 0, false, List.of()),
                            "等待", "", 8));
        }

        @Test
        @DisplayName("② 缺口种类变化")
        void gapKind() {
            assertNotEquals(baseline(),
                    build(one("n", "READY", "", 0, 0, false, List.of(gap("iron", 1L))),
                            "等待", "", 8));
        }

        @Test
        @DisplayName("★ ② 缺口数量变化（种类不变）")
        void gapAmount() {
            String one_ = build(one("n", "READY", "", 0, 0, false, List.of(gap("iron", 1L))),
                    "等待", "", 8);
            String forty = build(one("n", "READY", "", 0, 0, false, List.of(gap("iron", 40L))),
                    "等待", "", 8);

            assertNotEquals(one_, forty,
                    "缺 1 个与缺 40 个在面板上完全不同，只比 itemId 会漏掉这一整类情况");
        }

        @Test
        @DisplayName("② 缺口溢出数变化")
        void gapOverflow() {
            QueueFingerprint.Item withOverflow = new QueueFingerprint.Item(
                    "n", "READY", "", 0, 0, false, 5, List.of());
            assertNotEquals(baseline(),
                    build(List.of(withOverflow), "等待", "", 8));
        }

        @Test
        @DisplayName("③ 阻塞原因文案变化")
        void reasonText() {
            assertNotEquals(baseline(),
                    build(one("n", "READY", "等前置 root", 0, 0, false, List.of()),
                            "等待", "", 8));
        }

        @Test
        @DisplayName("④ 探测进度变化")
        void probeProgress() {
            String p5 = build(one("n", "UNKNOWN", "", 5, 20, true, List.of()), "等待", "", 8);
            String p6 = build(one("n", "UNKNOWN", "", 6, 20, true, List.of()), "等待", "", 8);

            assertNotEquals(p5, p6, "探测进度是玩家判断「还要等多久」的唯一信息");
        }

        @Test
        @DisplayName("④ 探测目标数变化（requirement 改了也要重画）")
        void probesRequired() {
            assertNotEquals(
                    build(one("n", "UNKNOWN", "", 5, 20, true, List.of()), "等待", "", 8),
                    build(one("n", "UNKNOWN", "", 5, 10, true, List.of()), "等待", "", 8));
        }

        @Test
        @DisplayName("⑤ 活动 / 待删除状态变化")
        void inFlight() {
            assertNotEquals(baseline(),
                    build(one("n", "READY", "", 0, 0, true, List.of()), "等待", "", 8));
        }

        @Test
        @DisplayName("⑥ 本轮动作变化")
        void action() {
            assertNotEquals(build(List.of(), "等待", "", 8),
                    build(List.of(), "购买 root", "", 8));
        }

        @Test
        @DisplayName("⑦ 暂停原因变化")
        void pauseReason() {
            assertNotEquals(build(List.of(), "等待", "", 8),
                    build(List.of(), "等待", "ME 网络断开或所有者不在线", 8));
        }
    }

    // =====================================================================================
    // C. 隐式覆盖：顺序与项数
    // =====================================================================================

    @Nested
    @DisplayName("C. 隐式覆盖：顺序与项数（没显式写，但必须成立）")
    class ImplicitCoverage {

        @Test
        @DisplayName("★ 两项互换顺序 → 指纹变化（玩家排序后必须重画）")
        void orderChange() {
            String ab = build(List.of(
                    item("a", "READY", List.of()),
                    item("b", "READY", List.of())), "", "", 8);
            String ba = build(List.of(
                    item("b", "READY", List.of()),
                    item("a", "READY", List.of())), "", "", 8);

            assertNotEquals(ab, ba);
        }

        @Test
        @DisplayName("★ 项数增减 → 指纹变化")
        void countChange() {
            assertNotEquals(build(List.of(), "", "", 8),
                    build(one("n", "READY", "", 0, 0, false, List.of()), "", "", 8));
        }

        @Test
        @DisplayName("★ queueLimit 变化 → 指纹变化（面板显示 3/8，上限变了要重画）")
        void queueLimitChange() {
            assertNotEquals(build(List.of(), "", "", 8), build(List.of(), "", "", 64));
        }

        @Test
        @DisplayName("★ 自动研究暂停状态变化 → 指纹变化（否则面板永远不显示「已暂停」）")
        void autoPausedChangeDetected() {
            String running = QueueFingerprint.of(List.of(), "", "", 8, false);
            String paused = QueueFingerprint.of(List.of(), "", "", 8, true);

            assertNotEquals(running, paused,
                    "玩家 queue clear 之后，面板必须能看出自动研究被暂停了");
        }

        @Test
        @DisplayName("★ 暂停状态相同的两次调用 → 指纹相同（不因它反复发包）")
        void autoPausedStable() {
            assertEquals(QueueFingerprint.of(List.of(), "", "", 8, true),
                    QueueFingerprint.of(List.of(), "", "", 8, true));
        }

        @Test
        @DisplayName("旧签名（无暂停参数）等价于未暂停")
        void legacySignatureDefaultsToRunning() {
            assertEquals(QueueFingerprint.of(List.of(), "", "", 8),
                    QueueFingerprint.of(List.of(), "", "", 8, false));
        }

        @Test
        @DisplayName("★ 缺口顺序变化 → 指纹变化（玩家看到的两行换了位置）")
        void gapOrderChange() {
            String ab = build(one("n", "READY", "", 0, 0, false,
                    List.of(gap("a", 1L), gap("b", 2L))), "", "", 8);
            String ba = build(one("n", "READY", "", 0, 0, false,
                    List.of(gap("b", 2L), gap("a", 1L))), "", "", 8);

            assertNotEquals(ab, ba);
        }

        @Test
        @DisplayName("★ 拼接歧义防护：不同内容不得拼出同一串")
        void noDelimiterAmbiguity() {
            // 若用普通的 '|' 作分隔符，这两者可能拼成同一串：
            //   nodeId="a|b", status="c"    vs    nodeId="a", status="b|c"
            // 而节点 id 与状态名都不含控制字符，所以用 \u0001-\u0004 是安全的。
            String x = build(one("a|b", "c", "", 0, 0, false, List.of()), "", "", 8);
            String y = build(one("a", "b|c", "", 0, 0, false, List.of()), "", "", 8);

            assertNotEquals(x, y, "分隔符必须是不可能出现在内容里的字符");
        }

        @Test
        @DisplayName("null 项被跳过（不抛 NPE，也不污染指纹）")
        void nullItemSkipped() {
            List<QueueFingerprint.Item> withNull = new ArrayList<>();
            withNull.add(item("a", "READY", List.of()));
            withNull.add(null);

            assertEquals(build(List.of(item("a", "READY", List.of())), "", "", 8),
                    build(withNull, "", "", 8));
        }
    }

    // =====================================================================================
    // D. 刻意不覆盖
    // =====================================================================================

    @Nested
    @DisplayName("D. 刻意不覆盖的内容")
    class Exclusions {

        @Test
        @DisplayName("指纹不含 generation：它的签名里根本没有这个参数")
        void generationNotInSignature() {
            // 这是一条「结构断言」：只要有人给 of() 加了 generation 参数，编译就会失败，
            // 从而强制重新审视「树重载是否该触发队列同步」这个决定。
            String a = QueueFingerprint.of(List.of(), "", "", 8);
            String b = QueueFingerprint.of(List.of(), "", "", 8);
            assertEquals(a, b);
        }
    }

    // =====================================================================================
    // 辅助
    // =====================================================================================

    private static String build(List<QueueFingerprint.Item> items, String action,
                                String pause, int limit) {
        return QueueFingerprint.of(items, action, pause, limit);
    }

    private static List<QueueFingerprint.Item> one(String nodeId, String status, String reason,
                                                   int probesDone, int probesRequired,
                                                   boolean inFlight,
                                                   List<QueueFingerprint.Gap> gaps) {
        return List.of(new QueueFingerprint.Item(nodeId, status, reason,
                probesDone, probesRequired, inFlight, 0, gaps));
    }

    /** 单个项（用于需要多项的场合，如顺序测试）。 */
    private static QueueFingerprint.Item item(String nodeId, String status,
                                              List<QueueFingerprint.Gap> gaps) {
        return new QueueFingerprint.Item(nodeId, status, "", 0, 0, false, 0, gaps);
    }

    private static QueueFingerprint.Gap gap(String itemId, long amount) {
        return new QueueFingerprint.Gap(itemId, amount);
    }
}
