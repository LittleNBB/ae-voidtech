package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 细雪桶 {@code SolidBucketItem.emptyContents} 四参 HEAD 拒绝（最终合同第 7 节、平台修订 R2.2）。
 *
 * <p>{@code SolidBucketItem} 继承 {@code BlockItem} 而不是 {@code BucketItem}，其四参
 * {@code emptyContents} 直接 {@code setBlock} 且忽略返回值、总是播放音效并返回 true。本钩子覆盖
 * 发射器细雪桶（{@code DispenseItemBehavior} 的容器行为调用新 NeoForge 五参默认实现，后者转调
 * 此四参）与直接 API 调用：目标在活动领域内返回 {@code false}，默认发射行为弹出原细雪桶，
 * 原桶保留、不生成细雪。玩家细雪桶由 {@link BlockItemPlacementGuardMixin} 的
 * {@code BlockItem.place} HEAD 同时覆盖，两条路径互为保险。</p>
 */
@Mixin(SolidBucketItem.class)
public abstract class SolidBucketItemEmptyGuardMixin {

    @Inject(
            method = "emptyContents(Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardSolidBucketEmpty(Player player, Level level, BlockPos pos,
            BlockHitResult hitResult, CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel && VoidErosionService.blocksPlacement(serverLevel, pos)) {
            cir.setReturnValue(false);
        }
    }
}
