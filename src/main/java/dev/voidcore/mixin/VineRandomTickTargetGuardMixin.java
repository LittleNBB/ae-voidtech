package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target-position guard for the nine {@code ServerLevel.setBlock} calls in
 * {@code VineBlock.randomTick}. The target descriptor appears exactly nine times in the verified
 * 21.1.249 bytecode; {@code require = 9} makes all nine matches a startup requirement.
 */
@Mixin(VineBlock.class)
public abstract class VineRandomTickTargetGuardMixin {

    @WrapOperation(
            method = "randomTick(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"),
            require = 9,
            allow = 9)
    private boolean voidcore$guardVineSetBlock(ServerLevel level, BlockPos target,
            BlockState newState, int flags, Operation<Boolean> original) {
        if (!level.restoringBlockSnapshots && VoidErosionService.blocksPlacement(level, target)) {
            return false;
        }
        return original.call(level, target, newState, flags);
    }
}
