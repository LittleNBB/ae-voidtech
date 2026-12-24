package dev.voidcore.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.parts.automation.ItemPlacementStrategy;
import dev.voidcore.armor.erosion.VoidErosionService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2 物品放置模式的整次前置拒绝（最终合同第 7 节）。
 *
 * <p>仅当 {@code placeAsEntity == false}（方块物品经 {@code Item.useOn} →
 * {@code BlockItem.place} 的真实放置模式）且策略保存的 {@code pos} 命中活动领域时，
 * SIMULATE 与 MODULATE 都在 HEAD 返回 {@code 0L}；早于假玩家构造、{@code i.useOn}、
 * 方块写入与 ME 抽取。返回 0 时 {@code FormationPlanePart} 不抽取物品，物品临时栈不会被消耗。</p>
 *
 * <p>{@code placeAsEntity == true} 保持原行为：该分支生成 {@code ItemEntity} 输出，不写方块世界，
 * 不属于本合同的方块放置范围。AE2 19.2.20 的类/字段与 {@link FluidPlacementStrategyGuardMixin}
 * 同样按 {@code javap} 核对，整类 {@code remap = false}。</p>
 */
@Mixin(value = ItemPlacementStrategy.class, remap = false)
public abstract class ItemPlacementStrategyGuardMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private BlockPos pos;

    @Inject(
            method = "placeInWorld(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;Z)J",
            at = @At("HEAD"),
            cancellable = true,
            require = 1,
            remap = false)
    private void voidcore$guardItemPlacement(AEKey key, long amount, Actionable actionable,
            boolean placeAsEntity, CallbackInfoReturnable<Long> cir) {
        if (!placeAsEntity && VoidErosionService.blocksPlacement(level, pos)) {
            cir.setReturnValue(0L);
        }
    }
}
