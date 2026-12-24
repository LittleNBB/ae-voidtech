package dev.voidcore.upgrade.net;

import java.util.ArrayList;
import java.util.List;

import dev.voidcore.logic.CostSpec;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

/** Existing non-registry wire encoding used by UpgradeTreeSyncPayload. */
public final class CostSpecFriendlyBufCodec {
    private CostSpecFriendlyBufCodec() {
    }

    public static void writeList(FriendlyByteBuf buf, List<CostSpec> costs) {
        buf.writeVarInt(costs.size());
        for (CostSpec cost : costs) {
            buf.writeBoolean(cost.item() != null);
            if (cost.item() != null) buf.writeUtf(cost.item());
            buf.writeBoolean(cost.tag() != null);
            if (cost.tag() != null) buf.writeUtf(cost.tag());
            buf.writeVarInt(cost.count());
        }
    }

    public static List<CostSpec> readList(FriendlyByteBuf buf) {
        int size = buf.readVarInt();
        List<CostSpec> costs = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            String item = buf.readBoolean() ? readId(buf.readUtf()) : null;
            String tag = buf.readBoolean() ? readId(buf.readUtf()) : null;
            int count = buf.readVarInt();
            try {
                costs.add(new CostSpec(item, tag, count));
            } catch (IllegalArgumentException e) {
                throw new DecoderException("voidcore: 非法成本项", e);
            }
        }
        return List.copyOf(costs);
    }

    private static String readId(String id) {
        try { return ResourceLocation.parse(id).toString(); }
        catch (RuntimeException e) { throw new DecoderException("voidcore: 非法成本 ID " + id, e); }
    }
}
