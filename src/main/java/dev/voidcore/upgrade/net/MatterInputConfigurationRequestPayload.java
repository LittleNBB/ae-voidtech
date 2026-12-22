package dev.voidcore.upgrade.net;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.MatterInputConfiguration;
import java.util.Objects;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Client request for the current settings or a replacement configuration. */
public record MatterInputConfigurationRequestPayload(int containerId,
                                                     MatterInputConfiguration configuration)
        implements CustomPacketPayload {

    public static final Type<MatterInputConfigurationRequestPayload> TYPE =
            new Type<>(VoidCore.id("matter_input_configuration_request"));
    public static final String PROTOCOL_VERSION = "2";
    public static final StreamCodec<ByteBuf, MatterInputConfigurationRequestPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public MatterInputConfigurationRequestPayload decode(ByteBuf buffer) {
                    int containerId = ByteBufCodecs.VAR_INT.decode(buffer);
                    return new MatterInputConfigurationRequestPayload(
                            containerId, MatterInputConfigurationWire.CODEC.decode(buffer));
                }

                @Override
                public void encode(ByteBuf buffer, MatterInputConfigurationRequestPayload payload) {
                    ByteBufCodecs.VAR_INT.encode(buffer, payload.containerId());
                    MatterInputConfigurationWire.CODEC.encode(buffer, payload.configuration());
                }
            };

    public MatterInputConfigurationRequestPayload {
        Objects.requireNonNull(configuration, "configuration");
    }

    @Override
    public Type<MatterInputConfigurationRequestPayload> type() {
        return TYPE;
    }
}
