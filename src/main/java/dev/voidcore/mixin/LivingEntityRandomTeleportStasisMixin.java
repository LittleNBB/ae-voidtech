package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Keeps vanilla random-teleport probing and rollback inside a per-instance, same-dimension trial
 * scope for unanchored Mob entities. Restricted entities fail immediately without stopping
 * navigation, and only a successful outermost scope captures the actual landing position.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityRandomTeleportStasisMixin {

    @WrapMethod(method = "randomTeleport(DDDZ)Z", require = 1)
    private boolean voidcore$scopeRandomTeleport(double x, double y, double z, boolean showParticles,
            Operation<Boolean> original) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (VoidErosionService.blocksEntityStasisExit(self)) return false;
        boolean trial = VoidErosionService.beginEntityPositionTrial(self);
        boolean result = false;
        try {
            result = original.call(x, y, z, showParticles);
            return result;
        } finally {
            if (trial) VoidErosionService.endEntityPositionTrial(self, result);
        }
    }
}
