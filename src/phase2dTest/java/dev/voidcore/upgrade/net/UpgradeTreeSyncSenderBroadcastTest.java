package dev.voidcore.upgrade.net;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import dev.voidcore.modifier.NodeEffect;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeHolder;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeTreeValidator;
import dev.voidcore.upgrade.client.ClientQueueState;
import dev.voidcore.upgrade.client.ClientTreeState;
import dev.voidcore.upgrade.client.ClientUpgradeTreeSnapshot;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 升级树发布广播的逐玩家队列回归测试（真实 payload + 生产发包最小单元）。
 *
 * <p>缺陷：发布后旧广播发送的是 {@code buildCurrentPayload()} 的默认空队列载荷，
 * 客户端 {@link UpgradeTreeSyncHandler} 无条件接受队列段，于是热重载把在线玩家
 * 已经看到的队列视图清空。修复后广播逐玩家复用 {@code buildPayloadFor} 的队列填充语义。</p>
 *
 * <p>运行边界：本测试使用真实 {@link UpgradeTreeSyncPayload} 与客户端状态机，但不启动
 * Minecraft 服务器、菜单事件或真实网络连接；这些接线由纯 JDK 契约测试静态核对。</p>
 */
@DisplayName("升级树发布广播逐玩家队列")
class UpgradeTreeSyncSenderBroadcastTest {

    @Test
    @DisplayName("效果线格式32条往返，33条保持解码拒绝")
    void effectWireRetainsCountBoundary() {
        List<NodeEffect> effects = java.util.Collections.nCopies(32,
                new NodeEffect("voidcore:throughput.batch_bonus", "add", 1.0));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            NodeEffectWire.writeList(buffer, effects);
            List<NodeEffect> decoded = NodeEffectWire.readList(buffer);
            assertEquals(32, decoded.size());
            assertEquals(effects, decoded);
            assertEquals(0, buffer.readableBytes());
            buffer.clear();
            NodeEffectWire.writeList(buffer, java.util.Collections.nCopies(33, effects.getFirst()));
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                    () -> NodeEffectWire.readList(buffer));
            assertTrue(error.getMessage().contains("33"), error.getMessage());
        } finally {
            buffer.release();
        }
    }

    private static final List<QueueItemWire> EMPTY_QUEUE = List.of();

    @BeforeEach
    void resetState() {
        UpgradeTreeHolder.clear();
        ClientTreeState.reset();
        ClientQueueState.clear();
    }

    @AfterEach
    void cleanupState() {
        UpgradeTreeHolder.clear();
        ClientTreeState.reset();
        ClientQueueState.clear();
    }

    private static UpgradeNode node(String id, int layer, UpgradeNode.Kind kind,
                                    UpgradeNode.Role role, UpgradeNode.Pacing pacing,
                                    List<String> all) {
        return new UpgradeNode(id, layer, kind, role, pacing, all,
                List.of(), List.of(), List.of(), List.of(),
                true, null, null, "test " + id, "builtin", List.of(), (String) null);
    }

    private static UpgradeTreeSnapshot publishSampleTree() {
        UpgradeNode root = node("root", 0, UpgradeNode.Kind.ROOT, UpgradeNode.Role.ROOT,
                UpgradeNode.Pacing.MILESTONE, List.of());
        UpgradeNode a = node("a", 1, UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK, List.of("root"));
        UpgradeNode b = node("b", 1, UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK, List.of("root"));
        List<UpgradeNode> nodes = List.of(root, a, b);
        UpgradeTreeSnapshot snapshot = UpgradeTreeSnapshot.from(
                nodes, UpgradeTreeValidator.validate(nodes));
        assertTrue(UpgradeTreeHolder.publish(snapshot), "测试树必须可发布");
        assertTrue(UpgradeTreeHolder.isAvailable(), "测试树必须可用");
        return UpgradeTreeHolder.current();
    }

    private static QueueItemWire item(String nodeId, long sequence) {
        return new QueueItemWire(nodeId, sequence, "READY", List.of(), 0, "", 0, 0, false);
    }

    private static ClientQueueState.Snapshot queueSnapshot(UpgradeTreeSyncPayload payload) {
        return new ClientQueueState.Snapshot(payload.queue(), payload.queueAction(),
                payload.pauseReason(), payload.queueLimit(), payload.autoResearchPaused());
    }

    private static UpgradeTreeSyncPayload payloadWithQueue(UpgradeTreeSyncPayload base,
                                                           List<QueueItemWire> queue,
                                                           String action,
                                                           String pauseReason,
                                                           int queueLimit,
                                                           boolean autoPaused) {
        return UpgradeTreeSyncPayload.of(base.generation(), base.nodes(), queue,
                action, pauseReason, queueLimit, autoPaused);
    }

    /** 测试用核心：只负责把本核心的真实队列填入已发布基础载荷，语义同 BE 的生产填充。 */
    private record TestCore(String name, List<QueueItemWire> queue, String action,
                            String pauseReason, int queueLimit, boolean autoPaused) {
        UpgradeTreeSyncSender.QueuePayloadBuilder payloadBuilder() {
            return base -> payloadWithQueue(base, queue, action, pauseReason,
                    queueLimit, autoPaused);
        }

        UpgradeTreeSyncPayload payloadFor(UpgradeTreeSyncPayload base) {
            return payloadBuilder().build(base);
        }
    }

    private record TestPlayer(String name, TestCore core) {
    }

    private static final TestCore CORE_A = new TestCore("core-a",
            List.of(item("a", 0L), item("b", 1L)), "购买 a", "", 8, false);
    private static final TestCore CORE_B = new TestCore("core-b",
            List.of(item("b", 9L)), "等待", "ME 网络断开或所有者不在线", 8, true);
    private static final TestCore EMPTY_CORE = new TestCore("core-empty",
            EMPTY_QUEUE, "", "", 8, false);

    // ---------------------------------------------------------------------------------------
    // 1. 精确复现旧广播缺陷：默认空队列覆盖客户端队列视图
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("旧广播基础载荷默认空队列，客户端无条件接受后清空旧队列视图")
    void oldBroadcastDefaultEmptyQueueClearsClientQueueView() {
        publishSampleTree();
        UpgradeTreeSyncPayload oldBroadcastPayload =
                UpgradeTreeSyncSender.buildCurrentPayloadPublic();

        assertTrue(oldBroadcastPayload.available());
        assertTrue(oldBroadcastPayload.queue().isEmpty(), "旧广播基础载荷默认空队列");
        assertEquals(0, oldBroadcastPayload.queueLimit(), "默认空队列载荷的 queueLimit 为 0");

        ClientQueueState.Snapshot before = queueSnapshot(CORE_A.payloadFor(oldBroadcastPayload));
        ClientQueueState.accept(before);
        assertEquals(2, ClientQueueState.snapshot().items().size());
        assertEquals(8, ClientQueueState.snapshot().limit());

        // 旧实现把这份默认空队列载荷直接 sendToAllPlayers；这里模拟客户端收到它。
        UpgradeTreeSyncHandler.handle(oldBroadcastPayload, null);

        assertTrue(ClientQueueState.snapshot().items().isEmpty(),
                "旧广播的默认空队列载荷会清空在线玩家的队列视图（本缺陷的复现）");
        assertEquals(0, ClientQueueState.snapshot().limit());
        assertEquals(oldBroadcastPayload.generation(),
                ClientTreeState.snapshot().generation(),
                "树本身仍按 generation 正常更新");
    }

    // ---------------------------------------------------------------------------------------
    // 2. 修复路径：两个在线玩家来自不同核心，各自收到正确队列
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("两个玩家来自不同核心时，各自载荷包含本核心队列且树快照同一代")
    void broadcastSendsEachPlayerTheirOwnCoreQueue() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();

        TestPlayer alice = new TestPlayer("alice", CORE_A);
        TestPlayer bob = new TestPlayer("bob", CORE_B);
        List<TestPlayer> onlinePlayers = List.of(alice, bob);

        Map<String, UpgradeTreeSyncPayload> delivered = new LinkedHashMap<>();
        int sent = UpgradeTreeSyncSender.broadcastPayloads(
                onlinePlayers,
                base,
                (player, publishedBase) -> UpgradeTreeSyncSender.fillQueue(
                        publishedBase, player.core().payloadBuilder()),
                (player, payload) -> delivered.put(player.name(), payload));

        assertEquals(2, sent);
        assertEquals(2, delivered.size());
        UpgradeTreeSyncPayload alicePayload = delivered.get("alice");
        UpgradeTreeSyncPayload bobPayload = delivered.get("bob");
        assertEquals(base.generation(), alicePayload.generation());
        assertEquals(base.generation(), bobPayload.generation());
        assertEquals(base.nodes(), alicePayload.nodes());
        assertEquals(base.nodes(), bobPayload.nodes());
        assertTrue(alicePayload.available());
        assertTrue(bobPayload.available());

        assertEquals(CORE_A.queue(), alicePayload.queue());
        assertEquals(CORE_A.action(), alicePayload.queueAction());
        assertEquals(CORE_A.pauseReason(), alicePayload.pauseReason());
        assertEquals(CORE_A.queueLimit(), alicePayload.queueLimit());
        assertEquals(CORE_A.autoPaused(), alicePayload.autoResearchPaused());

        assertEquals(CORE_B.queue(), bobPayload.queue());
        assertEquals(CORE_B.action(), bobPayload.queueAction());
        assertEquals(CORE_B.pauseReason(), bobPayload.pauseReason());
        assertEquals(CORE_B.queueLimit(), bobPayload.queueLimit());
        assertEquals(CORE_B.autoPaused(), bobPayload.autoResearchPaused());

        assertNotEquals(alicePayload.queue(), bobPayload.queue(),
                "不同核心的队列必须分别发送，不能共用一份全局队列");
    }

    @Test
    @DisplayName("逐玩家广播载荷经真实 STREAM_CODEC 往返后仍保持各自队列")
    void perPlayerPayloadRoundTripsThroughRealCodec() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        Map<String, UpgradeTreeSyncPayload> delivered = new LinkedHashMap<>();
        UpgradeTreeSyncSender.broadcastPayloads(
                List.of(new TestPlayer("alice", CORE_A), new TestPlayer("bob", CORE_B)),
                base,
                (player, publishedBase) -> UpgradeTreeSyncSender.fillQueue(
                        publishedBase, player.core().payloadBuilder()),
                (player, payload) -> delivered.put(player.name(), payload));

        for (UpgradeTreeSyncPayload payload : delivered.values()) {
            ByteBuf raw = Unpooled.buffer();
            try {
                FriendlyByteBuf buf = new FriendlyByteBuf(raw);
                UpgradeTreeSyncPayload.STREAM_CODEC.encode(buf, payload);
                UpgradeTreeSyncPayload decoded = UpgradeTreeSyncPayload.STREAM_CODEC.decode(buf);
                assertEquals(payload, decoded, "线格式必须保持现有队列字段布局");
                assertEquals(0, buf.readableBytes());
            } finally {
                if (raw.refCnt() > 0) {
                    raw.release();
                }
            }
        }
    }

    // ---------------------------------------------------------------------------------------
    // 3. 真实空队列仍须能清空旧视图
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("授权核心的真实空队列仍以 queueLimit=8 发送并清空旧队列视图")
    void realEmptyQueueStillClearsOldClientView() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        UpgradeTreeSyncPayload nonEmpty = CORE_A.payloadFor(base);
        UpgradeTreeSyncHandler.handle(nonEmpty, null);
        assertEquals(2, ClientQueueState.snapshot().items().size());
        assertEquals(base.generation(), ClientTreeState.snapshot().generation());

        List<UpgradeTreeSyncPayload> delivered = new ArrayList<>();
        UpgradeTreeSyncSender.broadcastPayloads(
                List.of(new TestPlayer("alice", EMPTY_CORE)),
                base,
                (player, publishedBase) -> UpgradeTreeSyncSender.fillQueue(
                        publishedBase, player.core().payloadBuilder()),
                (player, payload) -> delivered.add(payload));

        assertEquals(1, delivered.size());
        UpgradeTreeSyncPayload emptyPayload = delivered.get(0);
        assertTrue(emptyPayload.available());
        assertTrue(emptyPayload.queue().isEmpty());
        assertEquals(8, emptyPayload.queueLimit(), "真实核心空队列仍携带核心上限");
        assertEquals(base.generation(), emptyPayload.generation());

        UpgradeTreeSyncHandler.handle(emptyPayload, null);
        assertTrue(ClientQueueState.snapshot().items().isEmpty(),
                "真实空队列必须仍能清空旧视图");
        assertEquals(8, ClientQueueState.snapshot().limit());
    }

    // ---------------------------------------------------------------------------------------
    // 4. 无授权核心 / 无在线玩家 / 不可用树保持原规则
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("无授权核心时发送基础载荷（空队列），不伪造队列数据")
    void noAuthorizedCoreSendsBasePayload() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();

        assertSame(base, UpgradeTreeSyncSender.fillQueue(base, null));
        assertSame(base, UpgradeTreeSyncSender.buildPayloadFor(null, base),
                "没有授权核心时必须原样返回基础载荷");
        UpgradeTreeSyncPayload publicSingle = UpgradeTreeSyncSender.buildPayloadFor(null);
        assertEquals(base.generation(), publicSingle.generation());
        assertTrue(publicSingle.available());
        assertTrue(publicSingle.queue().isEmpty());
        assertEquals(0, publicSingle.queueLimit());

        List<UpgradeTreeSyncPayload> delivered = new ArrayList<>();
        UpgradeTreeSyncSender.broadcastPayloads(
                List.of(new TestPlayer("no-core", null)),
                base,
                (player, publishedBase) -> UpgradeTreeSyncSender.fillQueue(
                        publishedBase,
                        player.core() == null ? null : player.core().payloadBuilder()),
                (player, payload) -> delivered.add(payload));
        assertEquals(1, delivered.size());
        assertSame(base, delivered.get(0));
        assertTrue(delivered.get(0).queue().isEmpty());
        assertEquals(0, delivered.get(0).queueLimit());
    }

    @Test
    @DisplayName("无在线玩家时不构建载荷也不发送")
    void noOnlinePlayersDoesNotBuildOrSend() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        AtomicInteger builds = new AtomicInteger();
        AtomicInteger sends = new AtomicInteger();

        int sent = UpgradeTreeSyncSender.broadcastPayloads(
                List.of(),
                base,
                (player, publishedBase) -> {
                    builds.incrementAndGet();
                    return publishedBase;
                },
                (player, payload) -> sends.incrementAndGet());

        assertEquals(0, sent);
        assertEquals(0, builds.get());
        assertEquals(0, sends.get());

        int nullSent = UpgradeTreeSyncSender.broadcastPayloads(
                null,
                base,
                (player, publishedBase) -> {
                    builds.incrementAndGet();
                    return publishedBase;
                },
                (player, payload) -> sends.incrementAndGet());
        assertEquals(0, nullSent);
        assertEquals(0, builds.get());
        assertEquals(0, sends.get());
    }

    @Test
    @DisplayName("没有服务器时发布广播安全跳过，不触碰客户端状态")
    void broadcastAfterPublishWithoutServerIsSafe() {
        assertDoesNotThrow(UpgradeTreeSyncSender::broadcastAfterPublish);
        assertEquals(ClientTreeState.Status.LOADING, ClientTreeState.status());
        assertTrue(ClientQueueState.snapshot().items().isEmpty());
    }

    @Test
    @DisplayName("不可用树保持 available=false 与基础空队列，且不调用核心队列构造")
    void unavailableTreeKeepsUnavailableBaseAndDoesNotCallCore() {
        // 从未成功发布过：generation=0 哨兵不可用载荷
        UpgradeTreeSyncPayload neverPublished = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        assertFalse(neverPublished.available());
        assertEquals(0, neverPublished.generation());
        assertTrue(neverPublished.queue().isEmpty());
        AtomicInteger calls = new AtomicInteger();
        UpgradeTreeSyncSender.QueuePayloadBuilder throwingCore = base -> {
            calls.incrementAndGet();
            throw new AssertionError("不可用树不得调用核心队列构造");
        };
        assertSame(neverPublished, UpgradeTreeSyncSender.fillQueue(neverPublished, throwingCore));
        assertSame(neverPublished, UpgradeTreeSyncSender.buildPayloadFor(null, neverPublished));
        assertEquals(0, calls.get());

        UpgradeTreeSyncHandler.handle(neverPublished, null);
        assertEquals(ClientTreeState.Status.UNAVAILABLE, ClientTreeState.status());
        assertFalse(ClientTreeState.canOpenTree());
        assertTrue(ClientQueueState.snapshot().items().isEmpty());

        // 已发布但有效节点为空（全部被隔离）：真实代数 + available=false，仍不调用核心队列构造
        UpgradeNode quarantined = node("bad", 0, UpgradeNode.Kind.ROOT,
                UpgradeNode.Role.ROOT, UpgradeNode.Pacing.MILESTONE, List.of());
        UpgradeTreeSnapshot emptySnapshot = UpgradeTreeSnapshot.from(
                List.of(quarantined),
                new UpgradeTreeValidator.Result(
                        List.of(new UpgradeTreeValidator.Issue(
                                "BAD_NODE", "全部隔离", "bad")),
                        List.of(),
                        Map.of("bad", "测试隔离"),
                        java.util.Set.of()));
        assertTrue(UpgradeTreeHolder.publish(emptySnapshot));
        assertFalse(UpgradeTreeHolder.isAvailable());
        UpgradeTreeSyncPayload unavailableWithGeneration =
                UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        assertFalse(unavailableWithGeneration.available());
        assertTrue(unavailableWithGeneration.generation() > 0);
        assertTrue(unavailableWithGeneration.queue().isEmpty());
        assertSame(unavailableWithGeneration,
                UpgradeTreeSyncSender.fillQueue(unavailableWithGeneration, throwingCore));
        assertEquals(0, calls.get());
    }

    @Test
    @DisplayName("队列构造抛异常时降级为基础载荷（树仍可送达）")
    void queueBuilderFailureFallsBackToBase() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        UpgradeTreeSyncPayload fallback = UpgradeTreeSyncSender.fillQueue(base, b -> {
            throw new IllegalStateException("队列求值失败");
        });
        assertSame(base, fallback);
        assertTrue(fallback.available());
        assertTrue(fallback.queue().isEmpty());
    }

    // ---------------------------------------------------------------------------------------
    // 5. 同 generation 队列更新与旧树 watermark 语义不变
    // ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("同 generation 的队列更新仍覆盖客户端队列，但树快照不重建")
    void sameGenerationQueueUpdateStillApplies() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        UpgradeTreeSyncPayload first = payloadWithQueue(base, List.of(item("a", 0L)),
                "购买 a", "", 8, false);
        UpgradeTreeSyncPayload second = payloadWithQueue(base, List.of(item("b", 3L)),
                "等待", "", 8, false);

        UpgradeTreeSyncHandler.handle(first, null);
        ClientUpgradeTreeSnapshot stored = ClientTreeState.snapshot();
        assertEquals(List.of(item("a", 0L)), ClientQueueState.snapshot().items());

        UpgradeTreeSyncHandler.handle(second, null);
        assertSame(stored, ClientTreeState.snapshot(),
                "同 generation 的树包必须被 watermark 拒绝，不能替换树快照");
        assertEquals(List.of(item("b", 3L)), ClientQueueState.snapshot().items(),
                "同 generation 的队列更新必须无条件覆盖");
        assertEquals("等待", ClientQueueState.snapshot().action());
    }

    @Test
    @DisplayName("旧 generation 树包不覆盖新树，但队列段仍按现有语义更新")
    void staleTreeWatermarkStillRejectsOlderTree() {
        publishSampleTree();
        UpgradeTreeSyncPayload base = UpgradeTreeSyncSender.buildCurrentPayloadPublic();
        int newerGeneration = base.generation() + 5;
        UpgradeTreeSyncPayload newerTree = UpgradeTreeSyncPayload.of(
                newerGeneration, base.nodes(), List.of(item("b", 1L)),
                "购买 b", "", 8, false);
        UpgradeTreeSyncPayload staleTree = UpgradeTreeSyncPayload.of(
                base.generation(), base.nodes(), List.of(item("a", 2L)),
                "等待", "", 8, false);

        UpgradeTreeSyncHandler.handle(newerTree, null);
        ClientUpgradeTreeSnapshot stored = ClientTreeState.snapshot();
        assertEquals(newerGeneration, stored.generation());

        UpgradeTreeSyncHandler.handle(staleTree, null);
        assertSame(stored, ClientTreeState.snapshot(),
                "旧 generation 的树包必须被 watermark 拒绝");
        assertEquals(newerGeneration, ClientTreeState.snapshot().generation());
        assertEquals(List.of(item("a", 2L)), ClientQueueState.snapshot().items(),
                "队列段保持与 generation 无关的既有接受语义");
    }
}
