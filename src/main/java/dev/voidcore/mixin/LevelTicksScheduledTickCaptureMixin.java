package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voidcore.armor.erosion.VoidErosionScheduledTickContext;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Captures the current ScheduledTick at the LevelTicks consumer call site so ServerLevel's
 * tickBlock/tickFluid guards can reschedule with the original priority.
 */
@Mixin(LevelTicks.class)
public abstract class LevelTicksScheduledTickCaptureMixin {

    @Shadow
    @Final
    private List<ScheduledTick<?>> alreadyRunThisTick;

    @WrapOperation(
            method = "runCollectedTicks(Ljava/util/function/BiConsumer;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Ljava/util/function/BiConsumer;accept(Ljava/lang/Object;Ljava/lang/Object;)V"),
            require = 1)
    private void voidcore$captureScheduledTick(BiConsumer<BlockPos, Object> consumer,
            Object pos, Object type, Operation<Void> original) {
        BlockPos blockPos = (BlockPos) pos;
        ScheduledTick<?> tick = alreadyRunThisTick.isEmpty()
                ? null
                : alreadyRunThisTick.get(alreadyRunThisTick.size() - 1);
        ScheduledTick<?> previous = VoidErosionScheduledTickContext.set(tick);
        try {
            original.call(consumer, blockPos, type);
        } finally {
            VoidErosionScheduledTickContext.restore(previous);
        }
    }
}
