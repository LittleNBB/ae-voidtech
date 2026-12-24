package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 普通/生物桶倒空的整次前置拒绝（最终合同第 7 节、平台修订 R2.1）。
 *
 * <p>{@code BucketItem.emptyContents} 五参 HEAD 判定真实目标格 {@code pos}，早于
 * {@code destroyBlock}、waterlog 的 {@code placeLiquid}、超热蒸发、音效与生物生成。
 * 目标在活动领域内返回 {@code false}：玩家路径由 {@code BucketItem.use} 转
 * {@code fail(itemstack)} 保留原桶；发射器路径由默认行为把原桶作为物品实体弹出；
 * {@code MobBucketItem} 的 {@code checkExtraContent} 不会执行，不生成鱼/美西螈等。</p>
 *
 * <p>四参重载只是委托此五参，同样经过 HEAD。递归换位（命中格不可替换时以
 * {@code hitResult.getBlockPos().relative(getDirection())} 再调五参）也会重新判定，
 * 相邻候选格命中领域即返回 false，原方块与桶都保留。</p>
 */
@Mixin(BucketItem.class)
public abstract class BucketItemEmptyGuardMixin {

    @Inject(
            method = "emptyContents(Lnet/minecraft/world/entity/player/Player;"
                    + "Lnet/minecraft/world/level/Level;"
                    + "Lnet/minecraft/core/BlockPos;"
                    + "Lnet/minecraft/world/phys/BlockHitResult;"
                    + "Lnet/minecraft/world/item/ItemStack;)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardBucketEmpty(Player player, Level level, BlockPos pos,
            BlockHitResult hitResult, ItemStack container, CallbackInfoReturnable<Boolean> cir) {
        if (level instanceof ServerLevel serverLevel && VoidErosionService.blocksPlacement(serverLevel, pos)) {
            cir.setReturnValue(false);
        }
    }
}
