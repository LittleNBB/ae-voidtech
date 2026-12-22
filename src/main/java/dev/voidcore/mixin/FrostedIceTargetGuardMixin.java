package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FrostedIceBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target-position guard for frosted ice melting a neighboring target inside the field.
 */
@Mixin(FrostedIceBlock.class)
public abstract class FrostedIceTargetGuardMixin {

    @Inject(
            method = "slightlyMelt(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardFrostedIceMelt(BlockState state, Level level, BlockPos pos,
            CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel
                && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, pos)) {
            cir.setReturnValue(false);
        }
    }
}
