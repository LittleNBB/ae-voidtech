package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voidcore.armor.erosion.VoidErosionScheduledTickContext;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Defers due scheduled block/fluid ticks inside active fields and guards each precipitation
 * branch at its actual target position inside {@code ServerLevel.tickPrecipitation}.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelNaturalTickGuardMixin {

    @Inject(
            method = "tickBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$deferBlockTick(BlockPos pos, Block block, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (!VoidErosionService.blocksPlacement(self, pos)) return;
        if (!self.getBlockState(pos).is(block)) return;
        ScheduledTick<?> captured = VoidErosionScheduledTickContext.current();
        if (captured != null && captured.type() == block && captured.pos().equals(pos)) {
            @SuppressWarnings("unchecked")
            ScheduledTick<Block> old = (ScheduledTick<Block>) (ScheduledTick<?>) captured;
            self.getBlockTicks().schedule(VoidErosionScheduledTickContext.defer(
                    old, self.getGameTime(), self.nextSubTickCount()));
        } else {
            self.scheduleTick(pos.immutable(), block, 1);
        }
        ci.cancel();
    }

    @Inject(
            method = "tickFluid(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/Fluid;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$deferFluidTick(BlockPos pos, Fluid fluid, CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (!VoidErosionService.blocksPlacement(self, pos)) return;
        if (!self.getFluidState(pos).is(fluid)) return;
        ScheduledTick<?> captured = VoidErosionScheduledTickContext.current();
        if (captured != null && captured.type() == fluid && captured.pos().equals(pos)) {
            @SuppressWarnings("unchecked")
            ScheduledTick<Fluid> old = (ScheduledTick<Fluid>) (ScheduledTick<?>) captured;
            self.getFluidTicks().schedule(VoidErosionScheduledTickContext.defer(
                    old, self.getGameTime(), self.nextSubTickCount()));
        } else {
            self.scheduleTick(pos.immutable(), fluid, 1);
        }
        ci.cancel();
    }

    @WrapOperation(
            method = "tickPrecipitation(Lnet/minecraft/core/BlockPos;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/biome/Biome;shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            allow = 1)
    private boolean voidcore$guardFreezeTarget(Biome biome, LevelReader level, BlockPos below,
            Operation<Boolean> original) {
        if (level instanceof ServerLevel serverLevel && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, below)) {
            return false;
        }
        return original.call(biome, level, below);
    }

    @WrapOperation(
            method = "tickPrecipitation(Lnet/minecraft/core/BlockPos;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1,
            allow = 1)
    private boolean voidcore$guardSnowTarget(Biome biome, LevelReader level, BlockPos surface,
            Operation<Boolean> original) {
        if (level instanceof ServerLevel serverLevel && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, surface)) {
            return false;
        }
        return original.call(biome, level, surface);
    }

    @WrapOperation(
            method = "tickPrecipitation(Lnet/minecraft/core/BlockPos;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/block/Block;handlePrecipitation(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/biome/Biome$Precipitation;)V"),
            require = 1,
            allow = 1)
    private void voidcore$guardPrecipitationTarget(Block block, BlockState state, Level level,
            BlockPos target, Biome.Precipitation precipitation, Operation<Void> original) {
        if (level instanceof ServerLevel serverLevel && !serverLevel.restoringBlockSnapshots
                && VoidErosionService.blocksPlacement(serverLevel, target)) {
            return;
        }
        original.call(block, state, level, target, precipitation);
    }
}
