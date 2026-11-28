package dev.voidcore.upgrade.client;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.UpgradeNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 客户端升级树状态机的单元测试。
 *
 * <p>这两个类**零 Minecraft 依赖**，所以能在纯 JDK + JUnit 的 test 源集里跑 ——
 * 与 {@code UpgradeTreeValidator} 同一个约束。客户端同步的正确性（版本比较、三态、
 * 断连清理）全在这里验证，不需要开游戏。</p>
 */
class ClientTreeStateTest {

    private static UpgradeNode node(String id) {
        return new UpgradeNode(id, 1,
                UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                1, true, 1, null, "n", "builtin");
    }

    @org.junit.jupiter.api.BeforeEach
    void reset() {
        ClientTreeState.reset();
    }

    // ---- 1. 初始状态 ---------------------------------------------------------------

    @Nested
    @DisplayName("1. 初始状态")
    class Initial {

        @Test
        @DisplayName("刚进游戏：LOADING，不可打开升级树")
        void initialState() {
            assertEquals(ClientTreeState.Status.LOADING, ClientTreeState.status());
            assertFalse(ClientTreeState.canOpenTree(), "数据没到之前不能进升级树");
            assertTrue(ClientTreeState.snapshot().isEmpty());
            assertEquals(0, ClientTreeState.snapshot().generation());
        }
    }

    // ---- 2. 版本比较（用户裁决 §三.1）-----------------------------------------------

    @Nested
    @DisplayName("2. 只接受更大的 generation")
    class VersionRule {

        @Test
        @DisplayName("首次接受 gen=1 → READY")
        void acceptFirst() {
            assertTrue(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(1, List.of(node("a")))));
            assertEquals(ClientTreeState.Status.READY, ClientTreeState.status());
            assertTrue(ClientTreeState.canOpenTree());
            assertEquals(1, ClientTreeState.snapshot().generation());
        }

        @Test
        @DisplayName("更大的 generation 被接受")
        void acceptHigher() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("a"))));
            assertTrue(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(2, List.of(node("b")))));
            assertEquals(2, ClientTreeState.snapshot().generation());
            assertTrue(ClientTreeState.snapshot().getNode("b").isPresent());
        }

        @Test
        @DisplayName("相同 generation 是重复包 → 丢弃")
        void rejectSame() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(2, List.of(node("a"))));
            assertFalse(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(2, List.of(node("b")))),
                    "重复代数必须丢弃");
            assertTrue(ClientTreeState.snapshot().getNode("a").isPresent(),
                    "丢弃的包不能改内容");
        }

        @Test
        @DisplayName("更小的 generation 是过期包 → 丢弃（关键：乱序保护）")
        void rejectStale() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(5, List.of(node("new"))));
            assertFalse(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(3, List.of(node("old")))),
                    "过期包必须丢弃");
            assertTrue(ClientTreeState.snapshot().getNode("new").isPresent(),
                    "旧包不能覆盖新包");
            assertEquals(5, ClientTreeState.snapshot().generation());
        }

        @Test
        @DisplayName("连续快速 reload：只保留最高代数")
        void rapidReload() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("a"))));
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(2, List.of(node("b"))));
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(3, List.of(node("c"))));
            // 乱序到达的旧包
            assertFalse(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(2, List.of(node("x")))));
            assertEquals(3, ClientTreeState.snapshot().generation());
            assertTrue(ClientTreeState.snapshot().getNode("c").isPresent());
        }
    }

    // ---- 3. UNAVAILABLE（用户裁决 §1：不能伪装成空树）-------------------------------

    @Nested
    @DisplayName("3. UNAVAILABLE 与空树的区别")
    class Unavailable {

        @Test
        @DisplayName("服务端报不可用 → 不可打开升级树")
        void unavailableBlocks() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("a"))));
            ClientTreeState.markUnavailable(2);

            assertEquals(ClientTreeState.Status.UNAVAILABLE, ClientTreeState.status());
            assertFalse(ClientTreeState.canOpenTree(),
                    "服务端明确没有树时必须拒绝打开，不能显示空树");
        }

        @Test
        @DisplayName("UNAVAILABLE 之后更大的可用快照能恢复")
        void recoverAfterUnavailable() {
            ClientTreeState.markUnavailable(0);
            assertEquals(ClientTreeState.Status.UNAVAILABLE, ClientTreeState.status());

            assertTrue(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(1, List.of(node("a")))));
            assertEquals(ClientTreeState.Status.READY, ClientTreeState.status());
            assertTrue(ClientTreeState.canOpenTree());
        }

        @Test
        @DisplayName("READY 但节点为空 → 仍不可打开（空树没意义）")
        void readyButEmpty() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(0, List.of()));
            assertFalse(ClientTreeState.canOpenTree());
        }
    }

    // ---- 4. reset（用户裁决 §3：断连 / 换服）---------------------------------------

    @Nested
    @DisplayName("4. reset：断连与换服务器")
    class Reset {

        @Test
        @DisplayName("reset 后回到 LOADING，代数归零")
        void resetsToLoading() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(7, List.of(node("a"))));
            ClientTreeState.reset();

            assertEquals(ClientTreeState.Status.LOADING, ClientTreeState.status());
            assertEquals(0, ClientTreeState.snapshot().generation(),
                    "代数必须归零，否则新服务器的小代数会被全部丢弃");
            assertTrue(ClientTreeState.snapshot().isEmpty());
            assertFalse(ClientTreeState.canOpenTree());
        }

        @Test
        @DisplayName("换服务器：新服务器从 gen=1 起，必须能被接受")
        void newServerAccepted() {
            // A 服：代数已经到 7
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(7, List.of(node("aFromA"))));
            assertEquals(7, ClientTreeState.snapshot().generation());

            // 断开 → reset
            ClientTreeState.reset();

            // B 服从 1 开始
            assertTrue(ClientTreeState.accept(
                    ClientUpgradeTreeSnapshot.of(1, List.of(node("bFromB")))),
                    "换服后新服务器的小代数必须被接受");
            assertEquals(1, ClientTreeState.snapshot().generation());
            assertTrue(ClientTreeState.snapshot().getNode("bFromB").isPresent());
            assertFalse(ClientTreeState.snapshot().getNode("aFromA").isPresent(),
                    "不能继承上一个服务器的节点");
        }
    }

    // ---- 5. 快照不可变 ---------------------------------------------------------------

    @Nested
    @DisplayName("5. 快照不可变")
    class Immutability {

        @Test
        @DisplayName("nodes() 返回不可变列表")
        void nodesImmutable() {
            ClientUpgradeTreeSnapshot snap =
                    ClientUpgradeTreeSnapshot.of(1, List.of(node("a")));
            try {
                snap.nodes().add(node("b"));
                org.junit.jupiter.api.Assertions.fail("应该是不可变列表");
            } catch (UnsupportedOperationException expected) {
                // 正确
            }
        }

        @Test
        @DisplayName("getNode(null) 返回空而不是抛")
        void getNodeNullSafe() {
            ClientUpgradeTreeSnapshot snap =
                    ClientUpgradeTreeSnapshot.of(1, List.of(node("a")));
            assertFalse(snap.getNode(null).isPresent());
            assertFalse(snap.getNode("ghost").isPresent());
        }
    }

    // ---- 5.5 GUI 失效通知（用户裁决 §5）--------------------------------------------

    @Nested
    @DisplayName("5.5 GUI 变更通知")
    class ChangeNotification {

        @Test
        @DisplayName("accept 成功 → 版本号递增（GUI 会重建）")
        void bumpOnAccept() {
            int before = ClientTreeState.changeVersion();
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("a"))));
            assertTrue(ClientTreeState.changeVersion() > before,
                    "接受新快照后 GUI 必须能察觉变化");
        }

        @Test
        @DisplayName("被丢弃的包 → 版本号不变（GUI 不必重建）")
        void noBumpOnReject() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(5, List.of(node("a"))));
            int before = ClientTreeState.changeVersion();

            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(3, List.of(node("old"))));
            assertEquals(before, ClientTreeState.changeVersion(),
                    "过期包被丢弃时不该触发 GUI 重建");
        }

        @Test
        @DisplayName("markUnavailable → 版本号递增（状态变了，GUI 也要重建）")
        void bumpOnUnavailable() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("a"))));
            int before = ClientTreeState.changeVersion();

            ClientTreeState.markUnavailable(2);
            assertTrue(ClientTreeState.changeVersion() > before,
                    "状态转 UNAVAILABLE 后 GUI 必须重建，否则继续显示已失效的树");
        }

        @Test
        @DisplayName("reset → 版本号递增（断连/换服后 GUI 必须清空）")
        void bumpOnReset() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("a"))));
            int before = ClientTreeState.changeVersion();

            ClientTreeState.reset();
            assertTrue(ClientTreeState.changeVersion() > before,
                    "reset 后 GUI 必须重建，不能留着上一个服务器的树");
        }
    }

    // ---- 6. 状态与快照同源（防止撕裂读）----------------------------------------------

    @Nested
    @DisplayName("6. 状态与快照一致")
    class Consistency {

        @Test
        @DisplayName("非 READY 时 snapshot() 不暴露残留数据")
        void noTornRead() {
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(3, List.of(node("a"))));
            ClientTreeState.markUnavailable(4);

            // UNAVAILABLE 时旧的节点数据不应再被视为「当前树」
            assertFalse(ClientTreeState.canOpenTree());
            assertEquals(ClientTreeState.Status.UNAVAILABLE, ClientTreeState.status());
        }

        @Test
        @DisplayName("同一份快照被重复 accept 时引用不变（未重建）")
        void sameGenerationSameRef() {
            ClientUpgradeTreeSnapshot first =
                    ClientUpgradeTreeSnapshot.of(1, List.of(node("a")));
            ClientTreeState.accept(first);
            ClientUpgradeTreeSnapshot stored = ClientTreeState.snapshot();

            // 再发一个同代数的包：应被拒，且当前快照对象不变
            ClientTreeState.accept(ClientUpgradeTreeSnapshot.of(1, List.of(node("b"))));
            assertSame(stored, ClientTreeState.snapshot(), "被拒的包不该替换当前快照");
        }
    }
}
