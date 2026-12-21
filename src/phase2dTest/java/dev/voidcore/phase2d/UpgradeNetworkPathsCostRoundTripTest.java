package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.logic.CostSpec;
import dev.voidcore.modifier.NodeEffect;
import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeNodeCodec;
import dev.voidcore.upgrade.net.UpgradeTreeSyncPayload;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Phase 2D 基线：现有两条「节点成本网络编解码路径」分别做 round-trip。
 *
 * <p>路径 1：{@link UpgradeNodeCodec#STREAM_CODEC}（{@link RegistryFriendlyByteBuf}）。</p>
 * <p>路径 2：{@link UpgradeTreeSyncPayload#STREAM_CODEC}（裸 {@code ByteBuf}，
 * 内部经 {@code asFriendly} 调 {@link CostSpec#writeList}/{@link CostSpec#readList}）。</p>
 *
 * <p><b>不能假设两条路径 wire bytes 等价</b>：本测试对每条路径分别编码、分别解码，
 * 并只断言各自 round-trip 后成本列表一致且字节耗尽；<b>不</b>比较两条路径的字节序列，
 * <b>不</b>交叉解码，也不把「两处字节相同」当作当前或未来的契约。</p>
 */
class UpgradeNetworkPathsCostRoundTripTest {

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

    private static UpgradeTreeSyncPayload payloadWithNode(UpgradeNode node) {
        return UpgradeTreeSyncPayload.of(7, List.of(node));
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
    void twoNetworkPathsAreVerifiedIndependentlyNotAssumedByteEquivalent() {
        UpgradeNode node = nodeWithCosts();

        byte[] bytesFromNodeCodec;
        ByteBuf raw1 = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw1, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            UpgradeNodeCodec.STREAM_CODEC.encode(buf, node);
            bytesFromNodeCodec = WireFixtures.snapshotReadableBytes(raw1);
        } finally {
            WireFixtures.release(raw1);
        }

        byte[] bytesFromPayloadCodec;
        ByteBuf raw2 = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw2, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            UpgradeTreeSyncPayload.STREAM_CODEC.encode(buf, payloadWithNode(node));
            bytesFromPayloadCodec = WireFixtures.snapshotReadableBytes(raw2);
        } finally {
            WireFixtures.release(raw2);
        }

        // 两条路径各自都产生了字节；这里不比较两条路径的字节序列，
        // 也不做交叉解码或字节相等假设。
        assertTrue(bytesFromNodeCodec.length > 0);
        assertTrue(bytesFromPayloadCodec.length > 0);
    }
}
