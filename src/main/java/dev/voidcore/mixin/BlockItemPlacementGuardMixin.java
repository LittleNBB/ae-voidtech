package dev.voidcore.mixin;

import dev.voidcore.armor.erosion.VoidErosionPlacementGuard;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 方块物品放置的整次前置拒绝（最终合同第 7 节、平台修订 R1）。
 *
 * <p>在 {@code BlockItem.place} HEAD 判定，早于 {@code DoubleHighBlockItem} 清空上格、
 * {@code placeBlock} → {@code Level.setBlock}、{@code setPlacedBy}、方块实体组件、音效与
 * {@code itemstack.consume(1)}。目标位置集合由共享核心
 * {@link VoidErosionPlacementGuard#placementTargets} 统一给出：点击格，双高/门/双植物追加
 * {@code above}，床追加水平朝向头格；任一命中活动领域即整次返回
 * {@link InteractionResult#FAIL}，物品数量与组件不变。</p>
 *
 * <p>覆盖玩家、AE2 Formation Plane 物品策略（{@code Item.useOn} 直调）与发射器潜影盒
 * （{@code DirectionalPlaceContext} 直调）三条已确认正常路径。脚手架最终上移目标不在 HEAD
 * 的 {@code getClickedPos()} 内，但其 {@code placeBlock} 失败早于物品消耗，由共同
 * {@code LevelPlacementGuardMixin} 兜底。客户端不判定，保持原版预测。</p>
 */
@Mixin(BlockItem.class)
public abstract class BlockItemPlacementGuardMixin {

    @Inject(
            method = "place(Lnet/minecraft/world/item/context/BlockPlaceContext;)"
                    + "Lnet/minecraft/world/InteractionResult;",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardBlockItemPlacement(BlockPlaceContext context,
            CallbackInfoReturnable<InteractionResult> cir) {
        if (!(context.getLevel() instanceof ServerLevel serverLevel)) return;
        BlockItem item = (BlockItem) (Object) this;
        for (BlockPos target : VoidErosionPlacementGuard.placementTargets(item, context)) {
            if (VoidErosionService.blocksPlacement(serverLevel, target)) {
                cir.setReturnValue(InteractionResult.FAIL);
                return;
            }
        }
    }
}
