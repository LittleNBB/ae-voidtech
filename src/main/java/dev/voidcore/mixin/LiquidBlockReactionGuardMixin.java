package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.neoforged.neoforge.fluids.FluidInteractionRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Defers synchronous NeoForge fluid interactions in {@code LiquidBlock.onPlace} and
 * {@code LiquidBlock.neighborChanged}. Returning false keeps vanilla's normal fluid tick
 * scheduling; the deferred position is rechecked against the original registry after the field
 * ends when it is still loaded and still a fluid-containing LiquidBlock.
 */
@Mixin(LiquidBlock.class)
public abstract class LiquidBlockReactionGuardMixin {

    @WrapOperation(
            method = "onPlace(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Z)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/FluidInteractionRegistry;canInteract(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            allow = 1)
    private boolean voidcore$deferPlaceReaction(Level level, BlockPos pos, Operation<Boolean> original) {
        return voidcore$guardReaction(level, pos, original);
    }

    @WrapOperation(
            method = "neighborChanged(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/BlockPos;Z)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/fluids/FluidInteractionRegistry;canInteract(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            allow = 1)
    private boolean voidcore$deferNeighborReaction(Level level, BlockPos pos, Operation<Boolean> original) {
        return voidcore$guardReaction(level, pos, original);
    }

    private boolean voidcore$guardReaction(Level level, BlockPos pos, Operation<Boolean> original) {
        if (level instanceof ServerLevel serverLevel && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, pos)) {
            VoidErosionService.noteFluidReactionRecheck(serverLevel, pos);
            return false;
        }
        return original.call(level, pos);
    }
}
