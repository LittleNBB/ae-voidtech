package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target-position guard for source-outside-to-target-inside fire burn-out writes.
 */
@Mixin(FireBlock.class)
public abstract class FireBlockTargetGuardMixin {

    @Inject(
            method = "checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;ILnet/minecraft/core/Direction;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardFireBurnOut(Level level, BlockPos target, int age,
            RandomSource random, int chance, Direction face, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel
                && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, target)) {
            ci.cancel();
        }
    }
}
