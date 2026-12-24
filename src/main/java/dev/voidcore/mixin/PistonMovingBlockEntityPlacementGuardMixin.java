package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 活动侵蚀领域内的活塞动画暂停。
 *
 * <p>合同第 8 节：{@code PistonEvent.Pre} 只能拦截尚未启动的移动；如果领域在
 * 动画开始后才生效，{@code PistonMovingBlockEntity} 的 {@code tick} 会继续推进，
 * 并在结算时先 {@code removeBlockEntity}/{@code setRemoved} 再写真实方块，
 * 低层的 {@code Level.setBlock} 拒绝只会留下无法自动完成的 MOVING_PISTON 残留。
 * 因此在 {@code tick} 与 {@code finalTick} 的 HEAD 暂停：不推进进度、不移动碰撞实体、
 * 不移除 BE、不写方块，保留完整动画状态，等领域结束后由原版路径自然续行。</p>
 *
 * <p>只处理服务端，且必须同时满足“当前位置仍是 MOVING_PISTON”与活动领域点查询命中。
 * 真实替换路径（{@code MovingPistonBlock.onRemove} 调用 {@code finalTick()}）发生时，
 * {@code LevelChunk.setBlockState} 已先把当前位置写成新方块，因此这里的当前位置条件为
 * false，原清理会照常完成。{@code tick} 额外要求 BE 未被移除。</p>
 */
@Mixin(PistonMovingBlockEntity.class)
public abstract class PistonMovingBlockEntityPlacementGuardMixin {

    @Inject(
            method = "tick(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/world/level/block/piston/PistonMovingBlockEntity;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private static void voidcore$pauseInFieldTick(Level level, BlockPos pos, BlockState state,
            PistonMovingBlockEntity be, CallbackInfo ci) {
        if (level instanceof ServerLevel serverLevel
                && !be.isRemoved()
                && level.getBlockState(pos).is(Blocks.MOVING_PISTON)
                && VoidErosionService.blocksPlacement(serverLevel, pos)) {
            ci.cancel();
        }
    }

    @Inject(method = "finalTick()V", at = @At("HEAD"), cancellable = true, require = 1)
    private void voidcore$pauseInFieldFinalTick(CallbackInfo ci) {
        PistonMovingBlockEntity self = (PistonMovingBlockEntity) (Object) this;
        Level level = self.getLevel();
        if (level instanceof ServerLevel serverLevel
                && level.getBlockState(self.getBlockPos()).is(Blocks.MOVING_PISTON)
                && VoidErosionService.blocksPlacement(serverLevel, self.getBlockPos())) {
            ci.cancel();
        }
    }
}
