package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import dev.voidcore.logic.CostSpec;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** Existing registry-friendly wire encoding used by UpgradeNodeCodec. */
public final class CostSpecRegistryBufCodec {
    private CostSpecRegistryBufCodec() {
    }

    public static void writeList(RegistryFriendlyByteBuf buf, List<CostSpec> costs) {
        buf.writeVarInt(costs.size());
        for (CostSpec cost : costs) {
            buf.writeBoolean(cost.item() != null);
            if (cost.item() != null) ResourceLocation.STREAM_CODEC.encode(buf, ResourceLocation.parse(cost.item()));
            buf.writeBoolean(cost.tag() != null);
            if (cost.tag() != null) ResourceLocation.STREAM_CODEC.encode(buf, ResourceLocation.parse(cost.tag()));
            buf.writeVarInt(cost.count());
        }
    }

    public static List<CostSpec> readList(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<CostSpec> costs = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String item = buf.readBoolean() ? ResourceLocation.STREAM_CODEC.decode(buf).toString() : null;
            String tag = buf.readBoolean() ? ResourceLocation.STREAM_CODEC.decode(buf).toString() : null;
            int count = buf.readVarInt();
            try { costs.add(new CostSpec(item, tag, count)); }
            catch (IllegalArgumentException e) { throw new DecoderException("voidcore: 非法成本项", e); }
        }
        return List.copyOf(costs);
    }
}
