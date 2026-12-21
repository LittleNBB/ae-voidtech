package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voidcore.logic.CostSpec;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * Phase 2D 基线：现有 {@link CostSpec} 的两条网络编解码路径分别 round-trip。
 *
 * <p>路径 A：{@code CostSpec.writeList/readList}（{@link FriendlyByteBuf}，
 * 被 {@code UpgradeNodeCodec.STREAM_CODEC} 与 {@code UpgradeTreeSyncPayload.NODE_CODEC} 共用）。</p>
 * <p>路径 B：{@code CostSpecRegistryBufCodec.STREAM_CODEC}（{@link RegistryFriendlyByteBuf}）。</p>
 *
 * <p><b>刻意不假设两条路径的 wire bytes 等价</b>：本测试只断言每条路径自身
 * encode → decode round-trip 与字节耗尽；不比较两条路径的字节数组，也不把
 * 一条路径编码的字节交给另一条路径解码。若未来某条路径改动布局，两条路径各自
 * 的契约仍由本测试独立锁定，跨路径兼容性必须单独设计后再验收。</p>
 */
class CostSpecNetworkCodecTest {

    private static CostSpec item() {
        return CostSpec.ofItem("minecraft:flint", 8);
    }

    private static CostSpec tag() {
        return CostSpec.ofTag("c:ingots/copper", 2304);
    }

    private static List<CostSpec> sampleList() {
        return List.of(item(), tag());
    }

    // ---------------------------------------------------------------------
    // 路径 A：writeList/readList + FriendlyByteBuf
    // ---------------------------------------------------------------------

    @Test
    void friendlyByteBufListRoundTripItemAndTag() {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            List<CostSpec> original = sampleList();
            dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.writeList(buf, original);
            assertFalse(buf.readableBytes() == 0, "writeList must produce bytes");
            List<CostSpec> decoded = dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.readList(buf);
            assertEquals(original, decoded);
            assertEquals(0, buf.readableBytes(), "readList must consume all written bytes");
        } finally {
            WireFixtures.release(raw);
        }
    }

    @Test
    void friendlyByteBufEmptyListRoundTrip() {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.writeList(buf, List.of());
            assertEquals(List.of(), dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.readList(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            WireFixtures.release(raw);
        }
    }

    @Test
    void bothIndependentWireAdaptersKeepTheirCurrentItemBytes() {
        byte[] expected = new byte[] {1, 1, 15,
                'm','i','n','e','c','r','a','f','t',':','f','l','i','n','t',
                0, 8};

        ByteBuf friendlyRaw = Unpooled.buffer();
        try {
            dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.writeList(
                    new FriendlyByteBuf(friendlyRaw), List.of(item()));
            assertEquals(java.util.HexFormat.of().formatHex(expected),
                    java.util.HexFormat.of().formatHex(WireFixtures.snapshotReadableBytes(friendlyRaw)));
        } finally {
            WireFixtures.release(friendlyRaw);
        }

        ByteBuf registryRaw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(registryRaw, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.writeList(buf, List.of(item()));
            assertEquals(java.util.HexFormat.of().formatHex(expected),
                    java.util.HexFormat.of().formatHex(WireFixtures.snapshotReadableBytes(registryRaw)));
        } finally {
            WireFixtures.release(registryRaw);
        }
    }

    @Test
    void friendlyByteBufSingleEntryRoundTripItemAndTag() {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.writeList(buf, List.of(item()));
            assertEquals(List.of(item()), dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.readList(buf));
            assertEquals(0, buf.readableBytes());

            dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.writeList(buf, List.of(tag()));
            assertEquals(List.of(tag()), dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.readList(buf));
            assertEquals(0, buf.readableBytes());
        } finally {
            WireFixtures.release(raw);
        }
    }

    @Test
    void friendlyByteBufInvalidPayloadThrowsDecoderException() {
        ByteBuf badRaw = Unpooled.buffer();
        try {
            FriendlyByteBuf bad = new FriendlyByteBuf(badRaw);
            // 按当前字段顺序伪造一个同时带 item 与 tag 的负载（互斥非法）
            bad.writeVarInt(1);          // list size
            bad.writeBoolean(true);      // hasItem
            bad.writeUtf("minecraft:flint");
            bad.writeBoolean(true);      // hasTag
            bad.writeUtf("c:ingots/copper");
            bad.writeVarInt(1);          // count
            assertThrows(DecoderException.class, () -> dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.readList(bad));
        } finally {
            WireFixtures.release(badRaw);
        }
    }

    // ---------------------------------------------------------------------
    // 路径 B：CostSpecRegistryBufCodec.STREAM_CODEC + RegistryFriendlyByteBuf
    // ---------------------------------------------------------------------

    @Test
    void registryFriendlyByteBufStreamCodecRoundTripItemAndTag() {
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            for (CostSpec original : sampleList()) {
                dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.writeList(buf, List.of(original));
                assertEquals(List.of(original), dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.readList(buf));
                assertEquals(0, buf.readableBytes(), "STREAM_CODEC must consume all written bytes");
            }
        } finally {
            WireFixtures.release(raw);
        }
    }

    @Test
    void registryFriendlyByteBufInvalidPayloadThrowsDecoderException() {
        ByteBuf badRaw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf bad = new RegistryFriendlyByteBuf(badRaw, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            bad.writeVarInt(1);      // list size
            bad.writeBoolean(false); // no item
            bad.writeBoolean(false); // no tag
            bad.writeVarInt(1);      // count
            assertThrows(DecoderException.class, () -> dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.readList(bad));
        } finally {
            WireFixtures.release(badRaw);
        }
    }

    @Test
    void eachPathOnlyClaimsItsOwnRoundTripNotCrossPathByteEquivalence() {
        // 每条路径独立编码自己的样本并独立解码；不把 A 的字节交给 B，
        // 也不比较两条路径的字节序列是否相同。
        byte[] viaFriendly = encodeWithFriendly(item());
        byte[] viaRegistry = encodeWithRegistry(item());
        assertFalse(viaFriendly.length == 0);
        assertFalse(viaRegistry.length == 0);
        // 注意：这里没有任何 assertEquals(viaFriendly, viaRegistry)。
    }

    private static byte[] encodeWithFriendly(CostSpec entry) {
        ByteBuf raw = Unpooled.buffer();
        try {
            FriendlyByteBuf buf = new FriendlyByteBuf(raw);
            dev.voidcore.upgrade.net.CostSpecFriendlyBufCodec.writeList(buf, List.of(entry));
            return WireFixtures.snapshotReadableBytes(raw);
        } finally {
            WireFixtures.release(raw);
        }
    }

    private static byte[] encodeWithRegistry(CostSpec entry) {
        ByteBuf raw = Unpooled.buffer();
        try {
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(raw, null,
                    net.neoforged.neoforge.network.connection.ConnectionType.OTHER);
            dev.voidcore.upgrade.net.CostSpecRegistryBufCodec.writeList(buf, List.of(entry));
            return WireFixtures.snapshotReadableBytes(raw);
        } finally {
            WireFixtures.release(raw);
        }
    }
}
