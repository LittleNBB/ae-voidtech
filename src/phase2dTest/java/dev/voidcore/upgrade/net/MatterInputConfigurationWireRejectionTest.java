package dev.voidcore.upgrade.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voidcore.blockentity.MatterInputConfiguration;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import java.util.function.Consumer;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("物态输入额度网络解码拒绝非法输入")
class MatterInputConfigurationWireRejectionTest {

    @ParameterizedTest
    @ValueSource(ints = {-1, 4})
    @DisplayName("越界的额度状态序号触发解码拒绝")
    void rejectsOutOfRangeStateIndex(int stateIndex) {
        assertDecoderRejects(buffer -> {
            buffer.writeBoolean(false);
            ByteBufCodecs.VAR_INT.encode(buffer, stateIndex);
        });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("非正的固定额度触发解码拒绝")
    void rejectsNonPositiveFixedLimit(int fixedLimit) {
        assertDecoderRejects(buffer -> {
            buffer.writeBoolean(false);
            ByteBufCodecs.VAR_INT.encode(
                    buffer, MatterInputConfiguration.LimitState.FIXED.ordinal());
            ByteBufCodecs.VAR_INT.encode(buffer, fixedLimit);
        });
    }

    @Test
    @DisplayName("超过上限的白名单数量触发解码拒绝")
    void rejectsOversizedWhitelist() {
        assertDecoderRejects(buffer -> {
            buffer.writeBoolean(false);
            ByteBufCodecs.VAR_INT.encode(
                    buffer, MatterInputConfiguration.LimitState.UNSET.ordinal());
            ByteBufCodecs.VAR_INT.encode(buffer, 1);
            ByteBufCodecs.VAR_INT.encode(
                    buffer, MatterInputConfiguration.MAX_WHITELIST_ENTRIES + 1);
        });
    }

    @Test
    @DisplayName("负的白名单数量触发解码拒绝")
    void rejectsNegativeWhitelistSize() {
        assertDecoderRejects(buffer -> {
            buffer.writeBoolean(false);
            ByteBufCodecs.VAR_INT.encode(
                    buffer, MatterInputConfiguration.LimitState.UNSET.ordinal());
            ByteBufCodecs.VAR_INT.encode(buffer, 1);
            ByteBufCodecs.VAR_INT.encode(buffer, -1);
        });
    }

    @Test
    @DisplayName("超过上限的白名单资源 ID 触发解码拒绝")
    void rejectsOversizedWhitelistId() {
        int prefixLength = "minecraft:".length();
        ResourceLocation oversizedId = ResourceLocation.parse(
                "minecraft:" + "a".repeat(
                        MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH - prefixLength + 1));
        assertEquals(MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH + 1,
                oversizedId.toString().length());

        ByteBuf idProbe = Unpooled.buffer();
        try {
            ResourceLocation.STREAM_CODEC.encode(idProbe, oversizedId);
            assertEquals(oversizedId, ResourceLocation.STREAM_CODEC.decode(idProbe));
        } finally {
            idProbe.release();
        }

        assertDecoderRejects(buffer -> {
            buffer.writeBoolean(false);
            ByteBufCodecs.VAR_INT.encode(
                    buffer, MatterInputConfiguration.LimitState.UNSET.ordinal());
            ByteBufCodecs.VAR_INT.encode(buffer, 1);
            ByteBufCodecs.VAR_INT.encode(buffer, 1);
            ResourceLocation.STREAM_CODEC.encode(buffer, oversizedId);
        });
    }

    private static void assertDecoderRejects(Consumer<ByteBuf> payloadWriter) {
        ByteBuf buffer = Unpooled.buffer();
        try {
            payloadWriter.accept(buffer);
            assertThrows(DecoderException.class,
                    () -> MatterInputConfigurationWire.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }
}
