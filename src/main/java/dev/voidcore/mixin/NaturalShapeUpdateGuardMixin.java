package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.SoulFireBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Freezes synchronous shape updates for fire, snow layers, vines, soul fire and snowy dirt
 * blocks inside active fields. Positions whose recovery depends on a later shape update are
 * remembered so they can be re-evaluated after the field ends without forcing chunk loads.
 */
@Mixin({FireBlock.class, SnowLayerBlock.class, VineBlock.class, SoulFireBlock.class, SnowyDirtBlock.class})
public abstract class NaturalShapeUpdateGuardMixin {

    @Inject(
            method = "updateShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$freezeShapeUpdate(BlockState state, Direction direction,
            BlockState neighborState, LevelAccessor level, BlockPos pos, BlockPos neighborPos,
            CallbackInfoReturnable<BlockState> cir) {
        if (!(level instanceof ServerLevel serverLevel) || serverLevel.restoringBlockSnapshots) return;
        if (!VoidErosionService.blocksPlacement(serverLevel, pos)) return;
        if (state.getBlock() instanceof SnowLayerBlock || state.getBlock() instanceof VineBlock
                || state.getBlock() instanceof SoulFireBlock || state.getBlock() instanceof SnowyDirtBlock) {
            VoidErosionService.noteShapeRecheck(serverLevel, pos);
        }
        cir.setReturnValue(state);
    }
}
