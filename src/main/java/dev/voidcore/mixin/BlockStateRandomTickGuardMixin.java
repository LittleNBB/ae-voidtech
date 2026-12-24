package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * First-round random-tick freeze for block states inside active fields.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateRandomTickGuardMixin {

    @Inject(
            method = "randomTick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/util/RandomSource;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$freezeRandomTick(ServerLevel level, BlockPos pos,
            RandomSource random, CallbackInfo ci) {
        if (VoidErosionService.blocksPlacement(level, pos)) {
            ci.cancel();
        }
    }
}
