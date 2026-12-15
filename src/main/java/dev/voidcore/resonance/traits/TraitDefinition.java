package dev.voidcore.resonance.traits;

import java.util.Objects;

/** A candidate trait; weights are supplied separately for each material. */
public record TraitDefinition(String id) {
    public TraitDefinition {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Trait id must not be blank");
        }
    }
}
