package dev.voidcore.armor.net;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.erosion.VoidErosionPulse;
import dev.voidcore.logic.VoidSphereGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

public record VoidErosionFieldStatePayload(ResourceLocation dimension, BlockPos center, int radius,
                                           int layers, int[] released) implements CustomPacketPayload {
    public static final Type<VoidErosionFieldStatePayload> TYPE = new Type<>(VoidCore.id("void_erosion_field_state"));
    public static final StreamCodec<FriendlyByteBuf, VoidErosionFieldStatePayload> STREAM_CODEC =
            StreamCodec.ofMember(VoidErosionFieldStatePayload::write, VoidErosionFieldStatePayload::read);

    private static VoidErosionFieldStatePayload read(FriendlyByteBuf buffer) {
        ResourceLocation dimension = buffer.readResourceLocation();
        BlockPos center = buffer.readBlockPos();
        int radius = buffer.readUnsignedByte();
        int layers = buffer.readUnsignedByte();
        int cells = radius == 0 ? 0 : VoidSphereGeometry.ofEffectiveRadius(radius).cellCount();
        if (layers > radius + 1) throw new IllegalArgumentException("Invalid erosion layer count");
        return new VoidErosionFieldStatePayload(dimension, center, radius, layers,
                buffer.readVarIntArray(cells));
    }

    private void write(FriendlyByteBuf buffer) {
        buffer.writeResourceLocation(dimension);
        buffer.writeBlockPos(center);
        buffer.writeByte(radius);
        buffer.writeByte(layers);
        buffer.writeVarIntArray(released);
    }

    @Override
    public Type<VoidErosionFieldStatePayload> type() { return TYPE; }

    public static VoidErosionFieldStatePayload of(VoidErosionPulse pulse) {
        return new VoidErosionFieldStatePayload(pulse.dimension().location(), pulse.center(), pulse.effectiveRadius(),
                pulse.state().activeLayers(), pulse.state().releasedCells());
    }

    public static VoidErosionFieldStatePayload clear(ServerLevel level) {
        return new VoidErosionFieldStatePayload(level.dimension().location(), BlockPos.ZERO, 0, 0, new int[0]);
    }
}
