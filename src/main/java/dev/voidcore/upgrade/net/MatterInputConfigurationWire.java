package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import dev.voidcore.blockentity.MatterInputConfiguration;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

final class MatterInputConfigurationWire {

    private MatterInputConfigurationWire() {
    }

    static final StreamCodec<ByteBuf, MatterInputConfiguration> CODEC = new StreamCodec<>() {
        @Override
        public MatterInputConfiguration decode(ByteBuf buffer) {
            return new MatterInputConfiguration(
                    decodeChannel(buffer), decodeChannel(buffer), decodeChannel(buffer));
        }

        @Override
        public void encode(ByteBuf buffer, MatterInputConfiguration configuration) {
            encodeChannel(buffer, configuration.item());
            encodeChannel(buffer, configuration.fluid());
            encodeChannel(buffer, configuration.chemical());
        }
    };

    private static MatterInputConfiguration.ChannelSettings decodeChannel(ByteBuf buffer) {
        boolean enabled = buffer.readBoolean();
        int stateIndex = ByteBufCodecs.VAR_INT.decode(buffer);
        MatterInputConfiguration.LimitState[] states = MatterInputConfiguration.LimitState.values();
        if (stateIndex < 0 || stateIndex >= states.length) {
            throw new DecoderException("Matter input limit state is invalid");
        }
        int fixedLimit = ByteBufCodecs.VAR_INT.decode(buffer);
        if (fixedLimit < 1) {
            throw new DecoderException("Matter input fixed limit must be positive");
        }
        int size = ByteBufCodecs.VAR_INT.decode(buffer);
        if (size < 0 || size > MatterInputConfiguration.MAX_WHITELIST_ENTRIES) {
            throw new DecoderException("Matter input whitelist size exceeds its limit");
        }
        List<ResourceLocation> whitelist = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            ResourceLocation id = ResourceLocation.STREAM_CODEC.decode(buffer);
            if (id.toString().length() > MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH) {
                throw new DecoderException("Matter input whitelist ID exceeds its length limit");
            }
            whitelist.add(id);
        }
        return new MatterInputConfiguration.ChannelSettings(enabled, whitelist, states[stateIndex], fixedLimit);
    }

    private static void encodeChannel(ByteBuf buffer, MatterInputConfiguration.ChannelSettings settings) {
        if (settings.whitelist().size() > MatterInputConfiguration.MAX_WHITELIST_ENTRIES
                || settings.limitState() == null || settings.fixedLimit() < 1) {
            throw new IllegalArgumentException("Matter input configuration is out of range");
        }
        buffer.writeBoolean(settings.whitelistEnabled());
        ByteBufCodecs.VAR_INT.encode(buffer, settings.limitState().ordinal());
        ByteBufCodecs.VAR_INT.encode(buffer, settings.fixedLimit());
        ByteBufCodecs.VAR_INT.encode(buffer, settings.whitelist().size());
        for (ResourceLocation id : settings.whitelist()) {
            if (id.toString().length() > MatterInputConfiguration.MAX_WHITELIST_ID_LENGTH) {
                throw new IllegalArgumentException("Matter input whitelist ID exceeds its length limit");
            }
            ResourceLocation.STREAM_CODEC.encode(buffer, id);
        }
    }
}
