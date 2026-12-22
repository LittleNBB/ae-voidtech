package dev.voidcore.armor.erosion;

import java.util.Objects;
import net.minecraft.world.ticks.ScheduledTick;

/**
 * Narrow ThreadLocal carrier used by {@code LevelTicks.runCollectedTicks} and consumed by
 * {@code ServerLevel.tickBlock/tickFluid}. It is only active around the consumer call and is always
 * restored in a finally block; no tick history is cached or persisted.
 */
public final class VoidErosionScheduledTickContext {
    private static final ThreadLocal<ScheduledTick<?>> CURRENT = new ThreadLocal<>();

    private VoidErosionScheduledTickContext() {}

    public static ScheduledTick<?> current() {
        return CURRENT.get();
    }

    /** Sets the current captured tick and returns the previous value for finally restoration. */
    public static ScheduledTick<?> set(ScheduledTick<?> tick) {
        ScheduledTick<?> previous = CURRENT.get();
        if (tick == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(tick);
        }
        return previous;
    }

    public static void restore(ScheduledTick<?> previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    /**
     * Builds the complete replacement queued tick: same type/position, original priority,
     * gameTime + 1 and the next intra-tick ordering sequence. The original queue applies its
     * type+position uniqueness rule when this object is scheduled.
     */
    public static <T> ScheduledTick<T> defer(ScheduledTick<T> current, long gameTime, long nextSubTickOrder) {
        Objects.requireNonNull(current, "current");
        return new ScheduledTick<>(current.type(), current.pos(), gameTime + 1L,
                current.priority(), nextSubTickOrder);
    }
}
