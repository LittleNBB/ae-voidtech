package dev.voidcore.resonance.traits;

/** Immutable state for one material resonance slot. */
public record TraitSlot(String traitId, double value, Lock lock) {
    public enum Lock {
        NONE,
        TYPE,
        FULL
    }

    public TraitSlot {
        if (lock == null) {
            throw new NullPointerException("lock");
        }
        if (traitId == null && (value != 0.0D || lock != Lock.NONE)) {
            throw new IllegalArgumentException("An empty slot cannot have a value or lock");
        }
        if (traitId != null && traitId.isBlank()) {
            throw new IllegalArgumentException("Trait id must not be blank");
        }
        if (traitId != null && !Double.isFinite(value)) {
            throw new IllegalArgumentException("Trait value must be finite");
        }
    }

    public static TraitSlot empty() {
        return new TraitSlot(null, 0.0D, Lock.NONE);
    }

    public boolean isEmpty() {
        return traitId == null;
    }

    public TraitSlot withLock(Lock newLock) {
        return new TraitSlot(traitId, value, newLock);
    }
}
