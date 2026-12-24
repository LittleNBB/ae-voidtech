package dev.voidcore.upgrade.net;

import dev.voidcore.blockentity.MatterInputConfiguration;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("物态输入额度网络编解码")
class MatterInputConfigurationWireRoundTripTest {

    @Test
    @DisplayName("请求与同步编解码保留额度状态")
    void codecPreservesAllStates() {
        var configuration = new MatterInputConfiguration(
                new MatterInputConfiguration.ChannelSettings(false, List.of(),
                        MatterInputConfiguration.LimitState.UNSET, 1),
                new MatterInputConfiguration.ChannelSettings(false, List.of(),
                        MatterInputConfiguration.LimitState.AUTO, 1),
                new MatterInputConfiguration.ChannelSettings(true,
                        List.of(ResourceLocation.parse("minecraft:water")),
                        MatterInputConfiguration.LimitState.FIXED, 9));
        ByteBuf buffer = Unpooled.buffer();
        try {
            MatterInputConfigurationWire.CODEC.encode(buffer, configuration);
            assertEquals(configuration, MatterInputConfigurationWire.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    @DisplayName("OFF 在网络往返中区别于自动分配")
    void offRemainsDistinctOnWire() {
        var configuration = new MatterInputConfiguration(
                new MatterInputConfiguration.ChannelSettings(false, List.of(),
                        MatterInputConfiguration.LimitState.OFF, 1), null, null);
        ByteBuf buffer = Unpooled.buffer();
        try {
            MatterInputConfigurationWire.CODEC.encode(buffer, configuration);
            var restored = MatterInputConfigurationWire.CODEC.decode(buffer);
            assertEquals(MatterInputConfiguration.LimitState.OFF, restored.item().limitState());
            assertEquals(0, restored.item().manualLimit());
        } finally {
            buffer.release();
        }
    }
}
