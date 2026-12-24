package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Server-side correction for player-driven vehicles carrying anchored Mobs, plus a main-thread
 * trial scope that covers the whole vanilla collision correction for an unanchored Mob-carrying
 * vehicle entering a field. Network-thread calls still run the original packet entry point so
 * its same-thread handoff and invalid-packet checks stay intact.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerVehicleStasisMixin {

    @Shadow
    public ServerPlayer player;

    @Shadow
    private boolean clientVehicleIsFloating;

    @Shadow
    private int aboveGroundVehicleTickCount;

    @WrapMethod(
            method = "handleMoveVehicle(Lnet/minecraft/network/protocol/game/ServerboundMoveVehiclePacket;)V",
            require = 1)
    private void voidcore$scopeVehicleMovement(ServerboundMoveVehiclePacket packet, Operation<Void> original) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (self.player == null || !self.player.serverLevel().getServer().isSameThread()) {
            original.call(packet);
            return;
        }
        Entity vehicle = self.player.getRootVehicle();
        boolean trial = VoidErosionService.beginEntityPositionTrial(vehicle);
        boolean completed = false;
        try {
            original.call(packet);
            completed = true;
        } finally {
            if (trial) VoidErosionService.endEntityPositionTrial(vehicle, completed);
        }
    }

    @Inject(
            method = "handleMoveVehicle(Lnet/minecraft/network/protocol/game/ServerboundMoveVehiclePacket;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z",
                    ordinal = 0),
            cancellable = true,
            require = 1)
    private void voidcore$correctRestrictedVehicle(ServerboundMoveVehiclePacket packet, CallbackInfo ci) {
        ServerGamePacketListenerImpl self = (ServerGamePacketListenerImpl) (Object) this;
        if (self.player == null) return;
        Entity vehicle = self.player.getRootVehicle();
        if (vehicle == null || vehicle == self.player) return;
        if (!VoidErosionService.blocksEntityStasisExit(vehicle)) return;
        self.send(new ClientboundMoveVehiclePacket(vehicle));
        this.clientVehicleIsFloating = false;
        this.aboveGroundVehicleTickCount = 0;
        ci.cancel();
    }
}
