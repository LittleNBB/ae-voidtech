package dev.voidcore.wand;

import dev.voidcore.VoidCore;
import dev.voidcore.logic.VoidSlashGesture.Aim;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

/**
 * 手杖释放与斩击飞行网络载荷。
 *
 * <p>服务端释放入口只负责把 {@link Release} 的 nullable {@link Aim} 交给
 * {@link VoidWandInteraction}；客户端飞行入口把波形交给
 * {@link VoidSlashClientState}。网络类不再持有客户端波形列表，也不直接调用物品类。</p>
 */
public final class VoidSlashNetwork {

    private VoidSlashNetwork() {}

    public record Release(@Nullable Aim aim) implements CustomPacketPayload {
        private static final Type<Release> TYPE = new Type<>(VoidCore.id("wand_release"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Release> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeBoolean(message.aim != null);
                    if (message.aim != null) {
                        writeAim(buffer, message.aim);
                    }
                }, buffer -> new Release(buffer.readBoolean() ? readAim(buffer) : null));

        @Override
        public Type<Release> type() {
            return TYPE;
        }
    }

    record Flight(ResourceKey<Level> dimension, Vec3 origin, Aim aim, double stop) implements CustomPacketPayload {
        private static final Type<Flight> TYPE = new Type<>(VoidCore.id("slash_flight"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Flight> CODEC = StreamCodec.of(
                (buffer, message) -> {
                    buffer.writeResourceKey(message.dimension);
                    buffer.writeVec3(message.origin);
                    writeAim(buffer, message.aim);
                    buffer.writeDouble(message.stop);
                }, buffer -> new Flight(buffer.readResourceKey(Registries.DIMENSION), buffer.readVec3(),
                        readAim(buffer), buffer.readDouble()));

        @Override
        public Type<Flight> type() {
            return TYPE;
        }
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Release.TYPE, Release.CODEC,
                (message, context) -> VoidWandInteraction.submit((ServerPlayer) context.player(), message.aim()));
        registrar.playToClient(Flight.TYPE, Flight.CODEC, (message, context) -> {
            Level level = context.player().level();
            VoidSlashClientState.acceptFlight(message.dimension(), level, message.origin(), message.aim(), message.stop());
        });
    }

    private static void writeAim(RegistryFriendlyByteBuf buffer, Aim aim) {
        buffer.writeFloat(aim.yaw());
        buffer.writeFloat(aim.pitch());
        buffer.writeFloat(aim.angle());
    }

    private static Aim readAim(RegistryFriendlyByteBuf buffer) {
        return new Aim(buffer.readFloat(), buffer.readFloat(), buffer.readFloat());
    }
}
