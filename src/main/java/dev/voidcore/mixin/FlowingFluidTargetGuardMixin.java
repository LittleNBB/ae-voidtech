package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.LavaFluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target-position guard for both {@link FlowingFluid#spreadTo} and the {@link LavaFluid#spreadTo}
 * override that can write stone without calling super.
 */
@Mixin({FlowingFluid.class, LavaFluid.class})
public abstract class FlowingFluidTargetGuardMixin {

    @Inject(
            method = "spreadTo(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/material/FluidState;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardFluidSpread(LevelAccessor level, BlockPos target,
            BlockState state, Direction direction, FluidState fluidState, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel
                && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, target)) {
            ci.cancel();
        }
    }
}
