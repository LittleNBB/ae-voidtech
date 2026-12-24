package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * First-round random-tick freeze for fluid states inside active fields.
 */
@Mixin(FluidState.class)
public abstract class FluidStateRandomTickGuardMixin {

    @Inject(
            method = "randomTick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$freezeFluidRandomTick(Level level, BlockPos pos,
            RandomSource random, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel
                && VoidErosionService.blocksPlacement(serverLevel, pos)) {
            ci.cancel();
        }
    }
}
