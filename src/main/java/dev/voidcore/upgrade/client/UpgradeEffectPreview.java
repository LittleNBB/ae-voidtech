package dev.voidcore.upgrade.client;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.ToIntFunction;

import dev.voidcore.modifier.FactorContribution;
import dev.voidcore.modifier.FactorMerger;
import dev.voidcore.modifier.FactorRegistry;
import dev.voidcore.modifier.ModifierCollector;
import dev.voidcore.upgrade.UpgradeNode;

public record UpgradeEffectPreview(String without, String with) {
    public static String change(FactorContribution effect) {
        double value = effect.value();
        String factor = effect.factor();
        String amount = switch (FactorRegistry.get(factor).unit()) {
            case "ratio" -> number(value * 100) + "%";
            case "AE/t" -> number(value) + " AE/t";
            default -> number(value);
        };
        return switch (effect.rule()) {
            case ADD -> (value >= 0 ? "+" : "") + amount;
            case MULTIPLY -> "×" + number(1 + value);
            case MULTIPLY_RAW -> FactorRegistry.THROUGHPUT_INTERVAL_REMAINING.equals(factor)
                    ? number(Math.abs(1 - value) * 100) + "%" : "×" + number(value);
            case MIN -> "≤ " + amount;
            case MAX -> "≥ " + amount;
            case OVERRIDE -> "= " + amount;
        };
    }

    public static UpgradeEffectPreview compare(UpgradeNode target, String factor, List<UpgradeNode> nodes,
                                               ToIntFunction<String> levels, List<FactorContribution> modules) {
        return new UpgradeEffectPreview(
                value(factor, nodes, id -> target.id().equals(id) ? 0 : levels.applyAsInt(id), modules),
                value(factor, nodes, id -> target.id().equals(id) ? 1 : levels.applyAsInt(id), modules));
    }

    private static String value(String factor, List<UpgradeNode> nodes, ModifierCollector.LevelSource levels,
                                List<FactorContribution> modules) {
        var contributions = new ArrayList<>(ModifierCollector.collectContributionsWith(levels, nodes, Set.of()));
        contributions.addAll(modules);
        FactorMerger.Result merged = FactorMerger.merge(contributions);
        if (FactorRegistry.THROUGHPUT_INTERVAL_REMAINING.equals(factor)) {
            return number(ModifierCollector.intervalOf(merged)) + " tick";
        }
        if (FactorRegistry.THROUGHPUT_BATCH_BONUS.equals(factor)
                || FactorRegistry.THROUGHPUT_BATCH_RATIO.equals(factor) || FactorRegistry.THROUGHPUT_BASE.equals(factor)) {
            return number(ModifierCollector.batchOf(merged));
        }
        double attribute = merged.get(factor);
        if (FactorRegistry.OUTPUT_CONTACT_BONUS.equals(factor) || FactorRegistry.OUTPUT_MULTIPLIER_BONUS.equals(factor)) {
            return "×" + number(1.0D + attribute);
        }
        if (FactorRegistry.OUTPUT_EFFICIENCY.equals(factor)) {
            return number(attribute * 100) + "%";
        }
        return number(attribute) + (FactorRegistry.OUTPUT_BASE_AE.equals(factor) ? " AE/t" : "");
    }

    private static String number(double value) {
        return BigDecimal.valueOf(value).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }
}
