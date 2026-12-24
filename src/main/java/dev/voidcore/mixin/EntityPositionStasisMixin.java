package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Position-write guard for Mob stasis and Mob-carrying vehicles in active erosion fields.
 * Movement cancellation still runs vanilla's current-position block contact check so
 * VoidSpaceBlock contact, W2 and damage paths are preserved without applying displacement side
 * effects such as landing or stomping.
 */
@Mixin(Entity.class)
public abstract class EntityPositionStasisMixin {

    @Shadow
    protected abstract void tryCheckInsideBlocks();

    @Inject(
            method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$holdStasisMovement(MoverType type, Vec3 movement, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!VoidErosionService.guardEntityPosition(self, self.getX(), self.getY(), self.getZ())) {
            this.tryCheckInsideBlocks();
            ci.cancel();
        }
    }

    @Inject(method = "setPosRaw(DDD)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void voidcore$holdStasisPosition(double x, double y, double z, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (!VoidErosionService.guardEntityPosition(self, x, y, z)) {
            ci.cancel();
        }
    }

    @Inject(method = "setPosRaw(DDD)V", at = @At("RETURN"), require = 1)
    private void voidcore$captureStasisAfterPosition(double x, double y, double z, CallbackInfo ci) {
        VoidErosionService.captureCommittedStasis((Entity) (Object) this);
    }

    @Inject(method = "teleportTo(DDD)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void voidcore$holdStasisTeleportPosition(double x, double y, double z, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        ServerLevel target = self.level() instanceof ServerLevel serverLevel ? serverLevel : null;
        if (!VoidErosionService.guardEntityTeleport(self, target, x, y, z)) {
            ci.cancel();
        }
    }

    @Inject(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$holdStasisTeleport(ServerLevel targetLevel, double x, double y, double z,
            Set<RelativeMovement> relative, float yRot, float xRot,
            CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (!VoidErosionService.guardEntityTeleport(self, targetLevel, x, y, z)) {
            cir.setReturnValue(false);
        }
    }
}
