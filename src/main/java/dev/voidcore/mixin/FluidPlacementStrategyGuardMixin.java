package dev.voidcore.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.parts.automation.FluidPlacementStrategy;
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
 * AE2 流体放置策略的整次前置拒绝（最终合同第 7 节、平台修订 R2.3）。
 *
 * <p>{@code FluidPlacementStrategy.placeInWorld} 由 Formation Plane 以
 * {@code pos = self.getBlockPos().relative(side)} 构造并保存，所有 SIMULATE 与 MODULATE
 * 都在 HEAD 返回 {@code 0L}：早于 {@code level.getBlockState}、超热蒸发效果、
 * {@code LiquidBlockContainer.placeLiquid}、可替换目标 {@code destroyBlock}、
 * {@code level.setBlock} 与空桶音效。AE2 视为未放置，不抽取 ME 流体；可替换原方块不被破坏；
 * waterlog 也不出现“ME 已扣流体但世界未变”。</p>
 *
 * <p>目标类来自 AE2 19.2.20（非 Minecraft 类，无混淆），字段名与签名按 {@code javap} 核对为
 * {@code private final ServerLevel level; private final BlockPos pos;} 与
 * {@code placeInWorld(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;Z)J}。
 * 因此整类 {@code remap = false}，不做 MC 映射重写。</p>
 */
@Mixin(value = FluidPlacementStrategy.class, remap = false)
public abstract class FluidPlacementStrategyGuardMixin {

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
    private void voidcore$guardFluidPlacement(AEKey key, long amount, Actionable actionable,
            boolean placeAsEntity, CallbackInfoReturnable<Long> cir) {
        if (VoidErosionService.blocksPlacement(level, pos)) {
            cir.setReturnValue(0L);
        }
    }
}
