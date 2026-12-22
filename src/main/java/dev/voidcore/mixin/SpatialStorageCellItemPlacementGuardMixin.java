package dev.voidcore.mixin;

import appeng.api.implementations.items.ISpatialStorageCell;
import appeng.items.storage.SpatialStorageCellItem;
import dev.voidcore.compat.ae2.VoidErosionSpatialGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2 {@link SpatialStorageCellItem#doSpatialTransition} 的统一前置拒绝点。
 *
 * <p>合同第 9 节：该 HEAD 必须早于 plot 分配、{@code lastTransition} 写入、
 * 元件组件修改与 {@code swapRegions}。命中领域时返回 {@code false}，正常端口
 * 因此不会扣 MODULATE 能量、不会把输入槽元件移到输出槽；直接调用方也收到 false。
 * 范围重建全部交给 {@link VoidErosionSpatialGuard}，本 Mixin 不做几何判断。</p>
 */
@Mixin(SpatialStorageCellItem.class)
public abstract class SpatialStorageCellItemPlacementGuardMixin {

    @Inject(
            method = "doSpatialTransition(Lnet/minecraft/world/item/ItemStack;"
                    + "Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;I)Z",
            at = @At("HEAD"),
            cancellable = true,
            require = 1)
    private void voidcore$guardSpatialTransition(ItemStack stack, ServerLevel level, BlockPos min, BlockPos max,
            int playerId, CallbackInfoReturnable<Boolean> cir) {
        ISpatialStorageCell cell = (ISpatialStorageCell) (Object) this;
        if (VoidErosionSpatialGuard.blocksTransition(cell, stack, level, min, max)) {
            cir.setReturnValue(false);
        }
    }
}
