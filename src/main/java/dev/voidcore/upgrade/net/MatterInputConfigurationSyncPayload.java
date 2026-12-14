package dev.voidcore.upgrade.net;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.MatterInputConfiguration;
import dev.voidcore.menu.UpgradeTreeMenu;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-authoritative settings snapshot for an open upgrade tree menu. */
public record MatterInputConfigurationSyncPayload(int containerId,
                                                  MatterInputConfiguration configuration)
        implements CustomPacketPayload {

    public static final Type<MatterInputConfigurationSyncPayload> TYPE =
            new Type<>(VoidCore.id("matter_input_configuration_sync"));
    public static final StreamCodec<ByteBuf, MatterInputConfigurationSyncPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public MatterInputConfigurationSyncPayload decode(ByteBuf buffer) {
                    return new MatterInputConfigurationSyncPayload(
                            ByteBufCodecs.VAR_INT.decode(buffer), MatterInputConfigurationWire.CODEC.decode(buffer));
                }

                @Override
                public void encode(ByteBuf buffer, MatterInputConfigurationSyncPayload payload) {
                    ByteBufCodecs.VAR_INT.encode(buffer, payload.containerId());
                    MatterInputConfigurationWire.CODEC.encode(buffer, payload.configuration());
                }
            };

    @Override
    public Type<MatterInputConfigurationSyncPayload> type() {
        return TYPE;
    }

    public static void handle(MatterInputConfigurationSyncPayload payload, IPayloadContext context) {
        if (context.player().containerMenu instanceof UpgradeTreeMenu menu) {
            menu.acceptMatterInputConfiguration(payload.containerId(), payload.configuration());
        }
    }
}
