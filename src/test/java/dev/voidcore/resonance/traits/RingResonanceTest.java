package dev.voidcore.resonance.traits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RingResonanceTest {
    @Test
    void storesIndependentConfigurationsForEachMaterial() {
        RingResonance ring = RingResonance.empty()
                .withMaterial("mod:first", new MaterialResonance(List.of(
                        new TraitSlot("alpha", 0.1D, TraitSlot.Lock.NONE))))
                .withMaterial("mod:second", new MaterialResonance(List.of(
                        new TraitSlot("beta", 0.2D, TraitSlot.Lock.NONE))));

        assertEquals("alpha", ring.forMaterial("mod:first", MaterialResonance.ArrayTier.MK1)
                .slots().get(0).traitId());
        assertEquals("beta", ring.forMaterial("mod:second", MaterialResonance.ArrayTier.MK1)
                .slots().get(0).traitId());
        assertEquals(Map.of("mod:first", new MaterialResonance(List.of(
                        new TraitSlot("alpha", 0.1D, TraitSlot.Lock.NONE))),
                "mod:second", new MaterialResonance(List.of(
                        new TraitSlot("beta", 0.2D, TraitSlot.Lock.NONE)))), ring.materials());
    }

    @Test
    void arrayUpgradeAddsEmptySlotsWithoutChangingSavedMaterialTraits() {
        MaterialResonance stored = new MaterialResonance(List.of(
                new TraitSlot("alpha", 0.1D, TraitSlot.Lock.FULL)));
        RingResonance ring = RingResonance.empty().withMaterial("mod:first", stored);

        RingResonance upgraded = ring.upgradeTo(MaterialResonance.ArrayTier.MK2);

        assertEquals(stored, ring.materials().get("mod:first"));
        assertEquals(stored.slots().get(0), upgraded.materials().get("mod:first").slots().get(0));
        assertEquals(TraitSlot.empty(), upgraded.materials().get("mod:first").slots().get(1));
        assertNotEquals(ring, upgraded);
    }

    @Test
    void unknownMaterialStartsWithEmptySlotsAtCurrentArrayTier() {
        MaterialResonance resonance = RingResonance.empty()
                .forMaterial("mod:unknown", MaterialResonance.ArrayTier.MK3);

        assertEquals(List.of(TraitSlot.empty(), TraitSlot.empty(), TraitSlot.empty()), resonance.slots());
    }
}
