package dev.voidcore.mixin;

import dev.voidcore.client.VoidErosionTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClipContext.class)
public abstract class ErosionOutlineMixin {
    @Shadow @Final private ClipContext.Block block;

    @Inject(method = "getBlockShape", at = @At("HEAD"), cancellable = true, require = 1)
    private void voidcore$ignoreHiddenPlants(BlockState state, BlockGetter level, BlockPos pos,
                                             CallbackInfoReturnable<VoxelShape> result) {
        if (block == ClipContext.Block.OUTLINE && VoidErosionTerrain.hiddenPlant(level, pos, state)) {
            result.setReturnValue(Shapes.empty());
        }
    }
}
