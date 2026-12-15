package dev.voidcore.resonance.traits;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Independent immutable resonance state for one material conversion ring. */
public record MaterialResonance(List<TraitSlot> slots) {
    public enum ArrayTier {
        MK1(1),
        MK2(2),
        MK3(3);

        private final int slotCount;

        ArrayTier(int slotCount) {
            this.slotCount = slotCount;
        }

        public int slotCount() {
            return slotCount;
        }
    }

    public MaterialResonance {
        Objects.requireNonNull(slots, "slots");
        slots = List.copyOf(slots);
        if (slots.stream().anyMatch(Objects::isNull)) {
            throw new NullPointerException("slots must not contain null");
        }
        long populated = slots.stream().filter(slot -> !slot.isEmpty()).count();
        long distinct = slots.stream().filter(slot -> !slot.isEmpty())
                .map(TraitSlot::traitId).distinct().count();
        if (populated != distinct) {
            throw new IllegalArgumentException("A material cannot repeat a trait type");
        }
    }

    public static MaterialResonance empty(ArrayTier tier) {
        Objects.requireNonNull(tier, "tier");
        return new MaterialResonance(java.util.Collections.nCopies(tier.slotCount(), TraitSlot.empty()));
    }

    public MaterialResonance upgradeTo(ArrayTier tier) {
        Objects.requireNonNull(tier, "tier");
        if (tier.slotCount() < slots.size()) {
            throw new IllegalArgumentException("Array upgrades cannot remove slots");
        }
        if (tier.slotCount() == slots.size()) {
            return this;
        }
        List<TraitSlot> upgraded = new ArrayList<>(slots);
        while (upgraded.size() < tier.slotCount()) {
            upgraded.add(TraitSlot.empty());
        }
        return new MaterialResonance(upgraded);
    }
}
