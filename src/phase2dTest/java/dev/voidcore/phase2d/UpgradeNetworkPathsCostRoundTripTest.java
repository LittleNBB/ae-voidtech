package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.logic.CostSpec;
import dev.voidcore.modifier.NodeEffect;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeNodeCodec;
import dev.voidcore.upgrade.net.QueueItemWire;
import dev.voidcore.upgrade.net.UpgradeTreeSyncPayload;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

/**
 * Phase 2D：节点网络编解码路径与 {@code eraEntry} 线格式合同回归。
 *
 * <p>路径 1：{@link UpgradeNodeCodec#STREAM_CODEC}（{@link RegistryFriendlyByteBuf}）。</p>
 * <p>路径 2：{@link UpgradeTreeSyncPayload#STREAM_CODEC}（裸 {@code ByteBuf}，
 * 内部经 {@code asFriendly} 调 {@link CostSpec#writeList}/{@link CostSpec#readList}）。</p>
 *
 * <p><b>{@code eraEntry} 线格式合同（A2 对齐）：</b>两条路径都采用生产 payload 现有的
 * {@code STRING_UTF8} 单字符串 + 空串哨兵：{@code null} 与 {@code ""} 都编码为空串
 * （单字节 {@code 0x00}），解码时空串归约为 {@code null}，非空字符串原样保留；
 * {@code categoryRaw} 仍使用存在位 + 可选 UTF。因此两条路径对同一节点的节点字节
 * 逐字节一致，可双向交叉解码。本测试覆盖三态双向交叉解码、后续字段、字节耗尽、
 * 多节点连续记录、队列尾部，并以实际 payload 字节锁定生产布局。</p>
 */
class UpgradeNetworkPathsCostRoundTripTest {

    private static final String FIXTURE_NODE_ID = "voidcore:test/era_entry_node";
    private static final String ERA_ENTRY_NON_EMPTY = "era2_entry";
    private static final String QUEUE_ACTION = "queue action ✓";
    private static final String PAUSE_REASON = "pause reason ✓";
    private static final int QUEUE_LIMIT = 8;
    private static final boolean AUTO_RESEARCH_PAUSED = true;
    private static final String[] CATEGORY_RAW_CASES = {"throughput", null};

    private record EraEntryCase(String label, String input, String expectedDecoded) {
    }

    private static final List<EraEntryCase> ERA_ENTRY_CASES = List.of(
            new EraEntryCase("null", null, null),
            new EraEntryCase("empty", "", null),
            new EraEntryCase("non-empty", ERA_ENTRY_NON_EMPTY, ERA_ENTRY_NON_EMPTY));

    /** 生产 payload 私有节点 codec；仅用于定位/复核真实节点段字节，不绕过生产解码。 */
    private static final StreamCodec<ByteBuf, UpgradeNode> PAYLOAD_NODE_CODEC = payloadNodeCodec();

    @SuppressWarnings("unchecked")
    private static StreamCodec<ByteBuf, UpgradeNode> payloadNodeCodec() {
        try {
            Field field = UpgradeTreeSyncPayload.class.getDeclaredField("NODE_CODEC");
            field.setAccessible(true);
            return (StreamCodec<ByteBuf, UpgradeNode>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(
                    "UpgradeTreeSyncPayload.NODE_CODEC must remain reflectively reachable", e);
        }
    }

    private static UpgradeNode nodeWithCosts() {
        List<CostSpec> costs = List.of(
                CostSpec.ofItem("minecraft:flint", 8),
                CostSpec.ofTag("c:ingots/copper", 16));
        List<NodeEffect> effects = List.of(NodeEffect.of("voidcore:throughput.base", 1.0D));
        return new UpgradeNode(
                "voidcore:test/cost_node",
                1,
                UpgradeNode.Kind.NUMERIC,
                UpgradeNode.Role.MAINLINE,
                UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                List.of(),
                List.of(),
                List.of(new UpgradeNode.PrereqGroup(List.of("voidcore:root"), 1)),
                List.of(),
                costs,
                true,
                1,
                null,
                "cost round-trip",
                "builtin",
                effects,
                "throughput");
    }

    private static UpgradeNode nodeWithEraEntry(String eraEntry, String categoryRaw) {
        return nodeWithId(FIXTURE_NODE_ID, eraEntry, categoryRaw);
    }

    private static UpgradeNode nodeWithId(String id, String eraEntry, String categoryRaw) {
        List<CostSpec> costs = List.of(
                CostSpec.ofItem("minecraft:flint", 8),
                CostSpec.ofTag("c:ingots/copper", 16));
        List<NodeEffect> effects = List.of(NodeEffect.of("voidcore:throughput.base", 1.0D));
        return new UpgradeNode(
                id,
                2,
                UpgradeNode.Kind.NUMERIC,
                UpgradeNode.Role.MAINLINE,
                UpgradeNode.Pacing.NUMERIC_PROGRESSION,
                List.of("voidcore:root"),
                List.of("voidcore:alternate"),
                List.of(new UpgradeNode.PrereqGroup(
                        List.of("voidcore:root", "voidcore:alternate"), 1)),
                List.of("voidcore:forbidden"),
                costs,
                true,
                2,
                eraEntry,
                "era entry note 时代入口 ✓",
                "builtin",
                effects,
                categoryRaw);
    }

    private static UpgradeTreeSyncPayload payloadWithNode(UpgradeNode node) {
        return UpgradeTreeSyncPayload.of(7, List.of(node));
    }

    private static List<QueueItemWire> sampleQueue(String nodeId) {
        return List.of(new QueueItemWire(
                nodeId,
                42L,
                "BLOCKED",
                List.of(
                        new QueueItemWire.GapWire("minecraft:flint", 3L),
                        new QueueItemWire.GapWire("c:ingots/copper", 7L)),
                1,
                "missing materials 缺料",
                2,
                5,
                true));
    }

    private static UpgradeTreeSyncPayload fullPayload(
            List<UpgradeNode> nodes, List<QueueItemWire> queue) {
        return UpgradeTreeSyncPayload.of(
                7, nodes, queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT, AUTO_RESEARCH_PAUSED);
    }

    private static byte[] encodeWithNodeCodec(UpgradeNode node) {
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, null, ConnectionType.OTHER);
            UpgradeNodeCodec.STREAM_CODEC.encode(buf, node);
            return WireFixtures.snapshotReadableBytes(raw);
        } finally {
            WireFixtures.release(raw);
        }
    }

    private static UpgradeNode decodeWithNodeCodec(byte[] bytes) {
        ByteBuf raw = Unpooled.wrappedBuffer(bytes);
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, null, ConnectionType.OTHER);
            UpgradeNode decoded = UpgradeNodeCodec.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(),
                    "UpgradeNodeCodec.STREAM_CODEC must consume all bytes");
            return decoded;
        } finally {
            WireFixtures.release(raw);
        }
    }

    private static byte[] encodePayloadNode(UpgradeNode node) {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            PAYLOAD_NODE_CODEC.encode(buf, node);
            return WireFixtures.snapshotReadableBytes(raw);
        } finally {
            WireFixtures.release(raw);
        }
    }

    private static byte[] encodePayload(UpgradeTreeSyncPayload payload) {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            UpgradeTreeSyncPayload.STREAM_CODEC.encode(buf, payload);
            return WireFixtures.snapshotReadableBytes(raw);
        } finally {
            WireFixtures.release(raw);
        }
    }

    private static UpgradeTreeSyncPayload decodePayload(byte[] bytes) {
        ByteBuf raw = Unpooled.wrappedBuffer(bytes);
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            UpgradeTreeSyncPayload decoded = UpgradeTreeSyncPayload.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(),
                    "UpgradeTreeSyncPayload.STREAM_CODEC must consume all bytes");
            return decoded;
        } finally {
            WireFixtures.release(raw);
        }
    }

    /**
     * 按 {@link UpgradeTreeSyncPayload#STREAM_CODEC} 的前缀与队列尾部布局拼包，
     * 但节点段故意使用 {@link UpgradeNodeCodec#STREAM_CODEC} 的字节（C → P 交叉方向）。
     */
    private static byte[] assemblePayloadFromNodeCodecBytes(
            List<UpgradeNode> nodes,
            List<QueueItemWire> queue,
            String queueAction,
            String pauseReason,
            int queueLimit,
            boolean autoResearchPaused) {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            buf.writeVarInt(7);
            buf.writeBoolean(true);
            buf.writeVarInt(nodes.size());
            for (UpgradeNode node : nodes) {
                buf.writeBytes(encodeWithNodeCodec(node));
            }
            buf.writeVarInt(queue.size());
            for (QueueItemWire item : queue) {
                QueueItemWire.STREAM_CODEC.encode(buf, item);
            }
            buf.writeUtf(queueAction);
            buf.writeUtf(pauseReason);
            buf.writeVarInt(queueLimit);
            buf.writeBoolean(autoResearchPaused);
            return WireFixtures.snapshotReadableBytes(raw);
        } finally {
            WireFixtures.release(raw);
        }
    }

    private static void assertPayloadTail(
            UpgradeTreeSyncPayload payload,
            List<QueueItemWire> queue,
            String queueAction,
            String pauseReason,
            int queueLimit,
            boolean autoResearchPaused) {
        assertEquals(queue, payload.queue());
        assertEquals(queueAction, payload.queueAction());
        assertEquals(pauseReason, payload.pauseReason());
        assertEquals(queueLimit, payload.queueLimit());
        assertEquals(autoResearchPaused, payload.autoResearchPaused());
    }

    private static int firstDifference(byte[] left, byte[] right) {
        int limit = Math.min(left.length, right.length);
        for (int i = 0; i < limit; i++) {
            if (left[i] != right[i]) {
                return i;
            }
        }
        return limit;
    }

    @Test
    void upgradeNodeCodecRegistryFriendlyByteBufRoundTripPreservesCosts() {
        UpgradeNode original = nodeWithCosts();
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            UpgradeNodeCodec.STREAM_CODEC.encode(buf, original);
            assertFalse(buf.readableBytes() == 0);
            UpgradeNode decoded = UpgradeNodeCodec.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(), "UpgradeNodeCodec.STREAM_CODEC must consume all bytes");
            assertEquals(original, decoded);
            assertEquals(original.costs(), decoded.costs());
        } finally {
            WireFixtures.release(raw);
        }
    }

    @Test
    void upgradeTreeSyncPayloadByteBufRoundTripPreservesCosts() {
        UpgradeNode node = nodeWithCosts();
        UpgradeTreeSyncPayload original = payloadWithNode(node);
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            UpgradeTreeSyncPayload.STREAM_CODEC.encode(buf, original);
            assertFalse(buf.readableBytes() == 0);
            UpgradeTreeSyncPayload decoded = UpgradeTreeSyncPayload.STREAM_CODEC.decode(buf);
            assertEquals(0, buf.readableBytes(), "UpgradeTreeSyncPayload.STREAM_CODEC must consume all bytes");
            assertEquals(original, decoded);
            assertEquals(node.costs(), decoded.nodes().get(0).costs());
        } finally {
            WireFixtures.release(raw);
        }
    }

    @Test
    void upgradeNodeCodecRoundTripNormalizesEraEntryByEmptyStringSentinel() {
        for (EraEntryCase eraCase : ERA_ENTRY_CASES) {
            for (String categoryRaw : CATEGORY_RAW_CASES) {
                UpgradeNode input = nodeWithEraEntry(eraCase.input(), categoryRaw);
                UpgradeNode expected = nodeWithEraEntry(eraCase.expectedDecoded(), categoryRaw);
                byte[] bytes = encodeWithNodeCodec(input);
                assertTrue(bytes.length > 0);
                UpgradeNode decoded = decodeWithNodeCodec(bytes);
                assertEquals(expected, decoded,
                        "eraEntry case=" + eraCase.label() + ", categoryRaw=" + categoryRaw);
                assertEquals(eraCase.expectedDecoded(), decoded.eraEntry(),
                        "empty eraEntry must reduce to null, non-empty must stay verbatim");
            }
        }
    }

    @Test
    void upgradeTreeSyncPayloadRoundTripPreservesEraEntryStatesAndQueueTail() {
        List<QueueItemWire> queue = sampleQueue(FIXTURE_NODE_ID);
        for (EraEntryCase eraCase : ERA_ENTRY_CASES) {
            for (String categoryRaw : CATEGORY_RAW_CASES) {
                UpgradeNode input = nodeWithEraEntry(eraCase.input(), categoryRaw);
                UpgradeNode expectedNode = nodeWithEraEntry(eraCase.expectedDecoded(), categoryRaw);
                UpgradeTreeSyncPayload payload = fullPayload(List.of(input), queue);
                UpgradeTreeSyncPayload expected = fullPayload(List.of(expectedNode), queue);
                byte[] bytes = encodePayload(payload);
                assertTrue(bytes.length > 0);
                UpgradeTreeSyncPayload decoded = decodePayload(bytes);
                assertEquals(expected, decoded,
                        "eraEntry case=" + eraCase.label() + ", categoryRaw=" + categoryRaw);
                assertEquals(expectedNode, decoded.nodes().get(0));
                assertPayloadTail(decoded, queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT,
                        AUTO_RESEARCH_PAUSED);
            }
        }
    }

    @Test
    void payloadNodeBytesDecodeThroughNodeCodecForAllEraEntryStates() {
        List<QueueItemWire> queue = sampleQueue(FIXTURE_NODE_ID);
        for (EraEntryCase eraCase : ERA_ENTRY_CASES) {
            for (String categoryRaw : CATEGORY_RAW_CASES) {
                UpgradeNode input = nodeWithEraEntry(eraCase.input(), categoryRaw);
                UpgradeNode expectedNode = nodeWithEraEntry(eraCase.expectedDecoded(), categoryRaw);
                byte[] payloadBytes = encodePayload(fullPayload(List.of(input), queue));
                ByteBuf raw = Unpooled.wrappedBuffer(payloadBytes);
                try {
                    FriendlyByteBuf buf = new FriendlyByteBuf(raw);
                    assertEquals(7, buf.readVarInt());
                    assertTrue(buf.readBoolean());
                    assertEquals(1, buf.readVarInt());
                    int nodeStart = buf.readerIndex();
                    UpgradeNode payloadNodeDecoded = PAYLOAD_NODE_CODEC.decode(buf);
                    int nodeEnd = buf.readerIndex();
                    byte[] nodeSegment = new byte[nodeEnd - nodeStart];
                    buf.getBytes(nodeStart, nodeSegment);

                    assertEquals(expectedNode, payloadNodeDecoded);
                    UpgradeNode decodedByNodeCodec = decodeWithNodeCodec(nodeSegment);
                    assertEquals(expectedNode, decodedByNodeCodec,
                            "payload node bytes must decode via UpgradeNodeCodec.STREAM_CODEC: "
                                    + "eraEntry case=" + eraCase.label()
                                    + ", categoryRaw=" + categoryRaw);

                    int queueCount = buf.readVarInt();
                    assertEquals(queue.size(), queueCount);
                    for (QueueItemWire item : queue) {
                        assertEquals(item, QueueItemWire.STREAM_CODEC.decode(buf));
                    }
                    assertEquals(QUEUE_ACTION, buf.readUtf());
                    assertEquals(PAUSE_REASON, buf.readUtf());
                    assertEquals(QUEUE_LIMIT, buf.readVarInt());
                    assertEquals(AUTO_RESEARCH_PAUSED, buf.readBoolean());
                    assertEquals(0, buf.readableBytes(),
                            "payload tail must start exactly after the cross-decoded node");
                } finally {
                    WireFixtures.release(raw);
                }
            }
        }
    }

    @Test
    void nodeCodecBytesDecodeInsidePayloadForAllEraEntryStates() {
        List<QueueItemWire> queue = sampleQueue(FIXTURE_NODE_ID);
        for (EraEntryCase eraCase : ERA_ENTRY_CASES) {
            for (String categoryRaw : CATEGORY_RAW_CASES) {
                UpgradeNode input = nodeWithEraEntry(eraCase.input(), categoryRaw);
                UpgradeNode expectedNode = nodeWithEraEntry(eraCase.expectedDecoded(), categoryRaw);
                byte[] assembled = assemblePayloadFromNodeCodecBytes(
                        List.of(input), queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT,
                        AUTO_RESEARCH_PAUSED);
                UpgradeTreeSyncPayload decoded = decodePayload(assembled);
                UpgradeTreeSyncPayload expected = fullPayload(List.of(expectedNode), queue);
                assertEquals(expected, decoded,
                        "UpgradeNodeCodec.STREAM_CODEC bytes must decode inside payload: eraEntry case="
                                + eraCase.label() + ", categoryRaw=" + categoryRaw);
                assertEquals(eraCase.expectedDecoded(), decoded.nodes().get(0).eraEntry(),
                        "empty-string eraEntry must reduce to null, never a NUL character");
                assertPayloadTail(decoded, queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT,
                        AUTO_RESEARCH_PAUSED);
            }
        }
    }

    @Test
    void nodeBytesAreByteForByteEqualBetweenNetworkPaths() {
        for (EraEntryCase eraCase : ERA_ENTRY_CASES) {
            for (String categoryRaw : CATEGORY_RAW_CASES) {
                UpgradeNode node = nodeWithEraEntry(eraCase.input(), categoryRaw);
                byte[] nodeCodecBytes = encodeWithNodeCodec(node);
                byte[] payloadNodeBytes = encodePayloadNode(node);
                assertArrayEquals(payloadNodeBytes, nodeCodecBytes,
                        "UpgradeNodeCodec.STREAM_CODEC and payload NODE_CODEC must emit identical"
                                + " node bytes for eraEntry case=" + eraCase.label()
                                + ", categoryRaw=" + categoryRaw);
            }
        }
        assertArrayEquals(
                encodeWithNodeCodec(nodeWithEraEntry(null, "throughput")),
                encodeWithNodeCodec(nodeWithEraEntry("", "throughput")),
                "null and empty eraEntry must share the empty-string sentinel bytes");
        assertFalse(Arrays.equals(
                encodeWithNodeCodec(nodeWithEraEntry(null, "throughput")),
                encodeWithNodeCodec(nodeWithEraEntry(ERA_ENTRY_NON_EMPTY, "throughput"))),
                "non-empty eraEntry must be preserved on the wire");
    }

    @Test
    void productionPayloadKeepsEraEntryEmptyStringSentinelLayout() {
        assertEquals("13", UpgradeTreeSyncPayload.PROTOCOL_VERSION,
                "eraEntry alignment must keep the shared registrar protocol at 13");
        byte[] utf8Id = ERA_ENTRY_NON_EMPTY.getBytes(StandardCharsets.UTF_8);
        assertEquals(10, utf8Id.length, "fixture eraEntry must stay 10 UTF-8 bytes");
        List<QueueItemWire> queue = sampleQueue(FIXTURE_NODE_ID);
        for (String categoryRaw : CATEGORY_RAW_CASES) {
            UpgradeNode nullNode = nodeWithEraEntry(null, categoryRaw);
            UpgradeNode emptyNode = nodeWithEraEntry("", categoryRaw);
            UpgradeNode nonEmptyNode = nodeWithEraEntry(ERA_ENTRY_NON_EMPTY, categoryRaw);
            byte[] nullBytes = encodePayload(fullPayload(List.of(nullNode), queue));
            byte[] emptyBytes = encodePayload(fullPayload(List.of(emptyNode), queue));
            assertArrayEquals(nullBytes, emptyBytes,
                    "production payload must encode null and empty eraEntry identically, categoryRaw="
                            + categoryRaw);
            byte[] nonEmptyBytes = encodePayload(fullPayload(List.of(nonEmptyNode), queue));
            assertEquals(nullBytes.length + utf8Id.length, nonEmptyBytes.length,
                    "non-empty eraEntry adds exactly its UTF-8 byte length over the empty sentinel");
            int eraEntryOffset = firstDifference(nullBytes, nonEmptyBytes);
            assertTrue(eraEntryOffset > 0 && eraEntryOffset < nullBytes.length,
                    "expected a single sentinel byte to be replaced inside the payload");
            assertEquals(0, nullBytes[eraEntryOffset],
                    "production payload must write the empty-string sentinel (VarInt 0)");
            assertEquals(utf8Id.length, nonEmptyBytes[eraEntryOffset] & 0xFF,
                    "production payload must write the UTF-8 byte length prefix");
            assertArrayEquals(utf8Id,
                    Arrays.copyOfRange(nonEmptyBytes, eraEntryOffset + 1,
                            eraEntryOffset + 1 + utf8Id.length));
            assertArrayEquals(
                    Arrays.copyOfRange(nullBytes, 0, eraEntryOffset),
                    Arrays.copyOfRange(nonEmptyBytes, 0, eraEntryOffset));
            assertArrayEquals(
                    Arrays.copyOfRange(nullBytes, eraEntryOffset + 1, nullBytes.length),
                    Arrays.copyOfRange(nonEmptyBytes, eraEntryOffset + 1 + utf8Id.length,
                            nonEmptyBytes.length));
        }
    }

    @Test
    void multiNodePayloadRoundTripPreservesMixedEraEntryStatesAndQueueTail() {
        UpgradeNode first = nodeWithId("voidcore:test/era_node_1", ERA_ENTRY_NON_EMPTY, "throughput");
        UpgradeNode second = nodeWithId("voidcore:test/era_node_2", null, null);
        UpgradeNode third = nodeWithId("voidcore:test/era_node_3", "", "throughput");
        List<QueueItemWire> queue = sampleQueue(first.id());
        UpgradeTreeSyncPayload payload = fullPayload(List.of(first, second, third), queue);
        UpgradeTreeSyncPayload expected = fullPayload(
                List.of(first, second, nodeWithId("voidcore:test/era_node_3", null, "throughput")),
                queue);
        byte[] bytes = encodePayload(payload);
        UpgradeTreeSyncPayload decoded = decodePayload(bytes);
        assertEquals(expected, decoded, "multi-node payload must not bleed offsets between records");
        assertEquals(3, decoded.nodes().size());
        for (int i = 0; i < expected.nodes().size(); i++) {
            assertEquals(expected.nodes().get(i), decoded.nodes().get(i), "node index " + i);
        }
        assertPayloadTail(decoded, queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT,
                AUTO_RESEARCH_PAUSED);
    }

    @Test
    void nodeCodecMultiNodeRecordsEmbedInPayloadAndDecodeWithQueueTail() {
        UpgradeNode first = nodeWithId("voidcore:test/era_node_1", ERA_ENTRY_NON_EMPTY, "throughput");
        UpgradeNode second = nodeWithId("voidcore:test/era_node_2", "", null);
        UpgradeNode third = nodeWithId("voidcore:test/era_node_3", null, "throughput");
        List<QueueItemWire> queue = sampleQueue(first.id());
        byte[] assembled = assemblePayloadFromNodeCodecBytes(
                List.of(first, second, third), queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT,
                AUTO_RESEARCH_PAUSED);
        UpgradeTreeSyncPayload decoded = decodePayload(assembled);
        UpgradeTreeSyncPayload expected = fullPayload(
                List.of(first, nodeWithId("voidcore:test/era_node_2", null, null), third),
                queue);
        assertEquals(expected, decoded,
                "consecutive UpgradeNodeCodec.STREAM_CODEC records must align through payload decode");
        assertEquals(3, decoded.nodes().size());
        assertNull(decoded.nodes().get(1).eraEntry(),
                "empty-string eraEntry must reduce to null inside a multi-node payload");
        assertPayloadTail(decoded, queue, QUEUE_ACTION, PAUSE_REASON, QUEUE_LIMIT,
                AUTO_RESEARCH_PAUSED);
    }
}
