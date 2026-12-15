package dev.voidcore.resonance.traits;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/** Immutable trait configurations stored by material for one conversion ring. */
public record RingResonance(Map<String, MaterialResonance> materials) {
    public RingResonance {
        Objects.requireNonNull(materials, "materials");
        materials = Map.copyOf(materials);
        if (materials.entrySet().stream().anyMatch(entry -> entry.getKey().isBlank()
                || entry.getValue() == null)) {
            throw new IllegalArgumentException("Material ids and resonance states must be valid");
        }
    }

    public static RingResonance empty() {
        return new RingResonance(Map.of());
    }

    public MaterialResonance forMaterial(String materialId, MaterialResonance.ArrayTier tier) {
        Objects.requireNonNull(materialId, "materialId");
        Objects.requireNonNull(tier, "tier");
        if (materialId.isBlank()) {
            throw new IllegalArgumentException("materialId must not be blank");
        }
        return this.materials.getOrDefault(materialId, MaterialResonance.empty(tier)).upgradeTo(tier);
    }

    public RingResonance withMaterial(String materialId, MaterialResonance resonance) {
        Objects.requireNonNull(materialId, "materialId");
        Objects.requireNonNull(resonance, "resonance");
        if (materialId.isBlank()) {
            throw new IllegalArgumentException("materialId must not be blank");
        }
        Map<String, MaterialResonance> updated = new HashMap<>(this.materials);
        updated.put(materialId, resonance);
        return new RingResonance(updated);
    }

    public RingResonance upgradeTo(MaterialResonance.ArrayTier tier) {
        Objects.requireNonNull(tier, "tier");
        Map<String, MaterialResonance> upgraded = new HashMap<>();
        this.materials.forEach((id, resonance) -> upgraded.put(id, resonance.upgradeTo(tier)));
        return new RingResonance(upgraded);
    }
}
