package dev.voidcore.resonance.traits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class TraitRollerTest {
    private static final List<TraitDefinition> CANDIDATES = List.of(
            new TraitDefinition("alpha"), new TraitDefinition("beta"), new TraitDefinition("gamma"));

    @Test
    void weightedDrawSelectsOnlyCandidatesWithPositiveMaterialWeight() {
        TraitRoller.Request request = request(
                Map.of("alpha", 0.0D, "beta", 3.0D, "gamma", 0.0D),
                Map.of("beta", new TraitRoller.ValueRange(4.0D, 4.0D)), 1L);

        MaterialResonance result = TraitRoller.reroll(
                MaterialResonance.empty(MaterialResonance.ArrayTier.MK1), request);

        assertEquals("beta", result.slots().get(0).traitId());
        assertEquals(4.0D, result.slots().get(0).value());
    }

    @Test
    void completeRerollFiltersEarlierDrawsAndNeverRepeatsTraitTypes() {
        TraitRoller.Request request = request(
                Map.of("alpha", 1.0D, "beta", 1.0D, "gamma", 1.0D),
                Map.of("alpha", new TraitRoller.ValueRange(1.0D, 1.0D),
                        "beta", new TraitRoller.ValueRange(2.0D, 2.0D),
                        "gamma", new TraitRoller.ValueRange(3.0D, 3.0D)), 9L);

        MaterialResonance result = TraitRoller.reroll(
                MaterialResonance.empty(MaterialResonance.ArrayTier.MK3), request);

        assertEquals(3L, result.slots().stream().map(TraitSlot::traitId).distinct().count());
    }

    @Test
    void rerollOfFullRingProcessesEveryUnlockedSlot() {
        MaterialResonance fullRing = new MaterialResonance(List.of(
                new TraitSlot("alpha", 1.0D, TraitSlot.Lock.NONE),
                new TraitSlot("beta", 2.0D, TraitSlot.Lock.NONE),
                new TraitSlot("gamma", 3.0D, TraitSlot.Lock.NONE)));
        TraitRoller.Request request = request(
                Map.of("alpha", 1.0D, "beta", 1.0D, "gamma", 1.0D),
                Map.of("alpha", new TraitRoller.ValueRange(10.0D, 10.0D),
                        "beta", new TraitRoller.ValueRange(20.0D, 20.0D),
                        "gamma", new TraitRoller.ValueRange(30.0D, 30.0D)), 10L);

        MaterialResonance result = TraitRoller.reroll(fullRing, request);

        assertEquals(3, result.slots().size());
        assertEquals(3L, result.slots().stream().map(TraitSlot::traitId).distinct().count());
        assertEquals(Set.of(10.0D, 20.0D, 30.0D), result.slots().stream()
                .map(TraitSlot::value).collect(Collectors.toSet()));
    }

    @Test
    void upgradingArrayAddsEmptySlotsAndPreservesExistingSlotValuesAndLocks() {
        TraitSlot existing = new TraitSlot("alpha", 2.5D, TraitSlot.Lock.TYPE);
        MaterialResonance mk1 = new MaterialResonance(List.of(existing));

        MaterialResonance mk2 = mk1.upgradeTo(MaterialResonance.ArrayTier.MK2);

        assertEquals(existing, mk2.slots().get(0));
        assertEquals(TraitSlot.empty(), mk2.slots().get(1));
        assertNotSame(mk1.slots(), mk2.slots());
        assertEquals(3, mk2.upgradeTo(MaterialResonance.ArrayTier.MK3).slots().size());
        assertThrows(IllegalArgumentException.class,
                () -> mk2.upgradeTo(MaterialResonance.ArrayTier.MK1));
    }

    @Test
    void fullLockPreservesTypeAndValueWhileTypeLockOnlyRerollsValue() {
        TraitSlot full = new TraitSlot("alpha", 1.25D, TraitSlot.Lock.FULL);
        TraitSlot typeLocked = new TraitSlot("beta", 0.0D, TraitSlot.Lock.TYPE);
        MaterialResonance current = new MaterialResonance(List.of(full, typeLocked));
        TraitRoller.Request request = request(
                Map.of("alpha", 1.0D, "beta", 1.0D, "gamma", 1.0D),
                Map.of("beta", new TraitRoller.ValueRange(7.0D, 7.0D)), 2L);

        MaterialResonance result = TraitRoller.reroll(current, request);

        assertEquals(full, result.slots().get(0));
        assertEquals("beta", result.slots().get(1).traitId());
        assertEquals(7.0D, result.slots().get(1).value());
        assertEquals(TraitSlot.Lock.TYPE, result.slots().get(1).lock());
    }

    @Test
    void fullRerollReplacesEveryUnlockedSlotAndHonorsTypeLocks() {
        TraitSlot full = new TraitSlot("alpha", 1.0D, TraitSlot.Lock.FULL);
        TraitSlot typeLocked = new TraitSlot("beta", 2.0D, TraitSlot.Lock.TYPE);
        TraitSlot unlocked = new TraitSlot("gamma", 3.0D, TraitSlot.Lock.NONE);
        MaterialResonance current = new MaterialResonance(List.of(full, typeLocked, unlocked));
        TraitRoller.Request request = request(
                Map.of("alpha", 1.0D, "beta", 1.0D, "gamma", 1.0D),
                Map.of("alpha", new TraitRoller.ValueRange(9.0D, 9.0D),
                        "beta", new TraitRoller.ValueRange(8.0D, 8.0D),
                        "gamma", new TraitRoller.ValueRange(7.0D, 7.0D)), 3L);

        MaterialResonance result = TraitRoller.reroll(current, request);

        assertEquals(full, result.slots().get(0));
        assertEquals(TraitSlot.Lock.TYPE, result.slots().get(1).lock());
        assertEquals(typeLocked.traitId(), result.slots().get(1).traitId());
        assertNotEquals(typeLocked.value(), result.slots().get(1).value());
        assertEquals(8.0D, result.slots().get(1).value());
        assertEquals("gamma", result.slots().get(2).traitId());
        assertEquals(7.0D, result.slots().get(2).value());
    }

    private static TraitRoller.Request request(Map<String, Double> weights,
                                                Map<String, TraitRoller.ValueRange> ranges,
                                                long seed) {
        return new TraitRoller.Request(CANDIDATES, weights, ranges, new Random(seed));
    }
}
