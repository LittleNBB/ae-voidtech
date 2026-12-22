package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionPlacementGuard;
import dev.voidcore.world.VoidTerrain;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 最终世界写入守卫：在 {@code Level.setBlock(BlockPos, BlockState, int, int)} HEAD 拦截受限
 * 外部写入并返回 {@code false}。
 *
 * <p>顺序按最终合同 6.1：客户端沿原版；服务端先消费当前精确内部令牌（即使领域外也一次失效），
 * 再放行 NeoForge {@code restoringBlockSnapshots} 回滚，随后由共享守卫执行领域范围与状态谓词。
 * 目标版本 {@link ServerLevel} 继承此实现。</p>
 */
@Mixin(Level.class)
public abstract class LevelPlacementGuardMixin {

    @Inject(
            method = "setBlock(Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardLevelWrite(BlockPos pos, BlockState newState, int flags, int recursionLeft,
            CallbackInfoReturnable<Boolean> cir) {
        Level self = (Level) (Object) this;
        if (self.isClientSide() || !(self instanceof ServerLevel serverLevel)) return;
        if (VoidTerrain.consumeInternalWrite(serverLevel, pos, newState)) return;
        if (serverLevel.restoringBlockSnapshots) return;
        if (VoidErosionPlacementGuard.blocksPlacement(serverLevel, pos, newState)) {
            cir.setReturnValue(false);
        }
    }
}
