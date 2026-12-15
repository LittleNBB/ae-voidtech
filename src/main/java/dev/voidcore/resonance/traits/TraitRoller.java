package dev.voidcore.resonance.traits;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.random.RandomGenerator;

/** Pure domain operations for drawing and rerolling a material's resonance slots. */
public final class TraitRoller {
    private TraitRoller() {
    }

    public record ValueRange(double minimum, double maximum) {
        public ValueRange {
            if (!Double.isFinite(minimum) || !Double.isFinite(maximum) || minimum > maximum) {
                throw new IllegalArgumentException("Invalid trait value range");
            }
        }

        double draw(RandomGenerator random) {
            if (minimum == maximum) {
                return minimum;
            }
            return random.nextDouble(minimum, maximum);
        }
    }

    /** Caller supplies candidates eligible for the requested research and array level. */
    public record Request(List<TraitDefinition> candidates,
                          Map<String, Double> materialWeights,
                          Map<String, ValueRange> valueRanges,
                          RandomGenerator random) {
        public Request {
            candidates = List.copyOf(Objects.requireNonNull(candidates, "candidates"));
            materialWeights = Map.copyOf(Objects.requireNonNull(materialWeights, "materialWeights"));
            valueRanges = Map.copyOf(Objects.requireNonNull(valueRanges, "valueRanges"));
            Objects.requireNonNull(random, "random");
            Set<String> ids = new HashSet<>();
            for (TraitDefinition candidate : candidates) {
                if (!ids.add(candidate.id())) {
                    throw new IllegalArgumentException("Duplicate candidate trait: " + candidate.id());
                }
            }
            materialWeights.forEach((id, weight) -> {
                if (id == null || weight == null || !Double.isFinite(weight) || weight < 0.0D) {
                    throw new IllegalArgumentException("Trait weights must be finite and non-negative");
                }
            });
        }
    }

    /** Rerolls every unlocked slot. Existing slot types are excluded from each other draw. */
    public static MaterialResonance reroll(MaterialResonance current, Request request) {
        Objects.requireNonNull(current, "current");
        Objects.requireNonNull(request, "request");
        List<TraitSlot> result = new ArrayList<>(current.slots().size());
        Set<String> used = new HashSet<>();

        for (TraitSlot slot : current.slots()) {
            if (slot.lock() == TraitSlot.Lock.FULL) {
                used.add(slot.traitId());
            } else if (slot.lock() == TraitSlot.Lock.TYPE) {
                if (!used.add(slot.traitId())) {
                    throw new IllegalArgumentException("Locked slots repeat trait type: " + slot.traitId());
                }
            }
        }

        for (TraitSlot slot : current.slots()) {
            if (slot.lock() == TraitSlot.Lock.FULL) {
                result.add(slot);
            } else if (slot.lock() == TraitSlot.Lock.TYPE) {
                result.add(new TraitSlot(slot.traitId(), drawValue(slot.traitId(), request), slot.lock()));
            } else {
                TraitDefinition selected = drawType(request, used);
                used.add(selected.id());
                result.add(new TraitSlot(selected.id(), drawValue(selected.id(), request), TraitSlot.Lock.NONE));
            }
        }
        return new MaterialResonance(result);
    }

    private static TraitDefinition drawType(Request request, Set<String> excluded) {
        List<TraitDefinition> available = request.candidates().stream()
                .filter(candidate -> !excluded.contains(candidate.id()))
                .filter(candidate -> request.materialWeights().getOrDefault(candidate.id(), 0.0D) > 0.0D)
                .toList();
        if (available.isEmpty()) {
            throw new IllegalStateException("No weighted candidate remains for the unlocked slots");
        }
        double maxWeight = available.stream()
                .mapToDouble(candidate -> request.materialWeights().get(candidate.id())).max().orElseThrow();
        double total = available.stream()
                .mapToDouble(candidate -> request.materialWeights().get(candidate.id()) / maxWeight).sum();
        double choice = request.random().nextDouble(total);
        for (TraitDefinition candidate : available) {
            choice -= request.materialWeights().get(candidate.id()) / maxWeight;
            if (choice < 0.0D) {
                return candidate;
            }
        }
        return available.get(available.size() - 1);
    }

    private static double drawValue(String traitId, Request request) {
        ValueRange range = request.valueRanges().get(traitId);
        if (range == null) {
            throw new IllegalArgumentException("Missing value range for trait: " + traitId);
        }
        return range.draw(request.random());
    }
}
