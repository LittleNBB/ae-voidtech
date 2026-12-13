package dev.voidcore.upgrade.client;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.voidcore.modifier.FactorRegistry;
import dev.voidcore.modifier.ModifierCollector;
import dev.voidcore.modifier.NodeEffect;
import dev.voidcore.upgrade.UpgradeNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UpgradeEffectPreviewTest {
    private static UpgradeNode node(String id, List<String> parents, NodeEffect... effects) {
        return new UpgradeNode(id, 1, UpgradeNode.Kind.NUMERIC, UpgradeNode.Role.MAINLINE,
                UpgradeNode.Pacing.NUMERIC_PROGRESSION, parents, List.of(), List.of(), List.of(),
                List.of(), true, 1, null, "", "builtin", List.of(effects), (String) null);
    }

    @Test
    void formatsTheSingleUpgradeIndependentlyOfItsStackedValue() {
        assertEquals("13%", change(new NodeEffect(FactorRegistry.THROUGHPUT_INTERVAL_REMAINING, null, 0.87)));
        assertEquals("+11.6%", change(new NodeEffect(FactorRegistry.THROUGHPUT_BATCH_RATIO, "add", 0.116)));
        assertEquals("+20", change(new NodeEffect(FactorRegistry.THROUGHPUT_BATCH_BONUS, "add", 20)));
        assertEquals("+4 AE/t", change(new NodeEffect(FactorRegistry.OUTPUT_BASE_AE, "add", 4)));
        assertEquals("×1.1", change(new NodeEffect(FactorRegistry.OUTPUT_EFFICIENCY, null, 0.1)));
        assertEquals("= 32 AE/t", change(new NodeEffect(FactorRegistry.OUTPUT_BASE_AE, "override", 32)));
    }

    private static String change(NodeEffect effect) {
        return UpgradeEffectPreview.change(effect.toContribution(1, "target", effect.validate()));
    }

    @Test
    void previewsAnUnpurchasedNodeWithOnlyTheOtherPurchasedUpgrades() {
        String interval = FactorRegistry.THROUGHPUT_INTERVAL_REMAINING;
        var current = node("current", List.of(), new NodeEffect(interval, null, 0.5));
        var target = node("target", List.of("missing"), new NodeEffect(interval, "multiply_raw", 0.87));
        var later = node("later", List.of("target"), new NodeEffect(interval, null, 0.25));
        var preview = UpgradeEffectPreview.compare(target, interval, List.of(current, target, later),
                id -> id.equals("current") ? 1 : 0, List.of());
        assertEquals("10 tick", preview.without());
        assertEquals("8.7 tick", preview.with());
    }

    @Test
    void removesOnlyTheSelectedUpgradeKeepingItsDescendantsAndTheRing() {
        String batch = FactorRegistry.THROUGHPUT_BATCH_BONUS;
        var target = node("target", List.of(), new NodeEffect(batch, "add", 20));
        var later = node("later", List.of("target"), new NodeEffect(FactorRegistry.THROUGHPUT_BATCH_RATIO, "add", 0.1));
        var preview = UpgradeEffectPreview.compare(target, batch, List.of(target, later), id -> 1,
                ModifierCollector.moduleContributions(true, true));
        assertEquals("27", preview.without());
        assertEquals("54", preview.with());
    }

    @Test
    void appliesTheWholeNodeAndReportsTheHoveredAttributeWithItsOwnUnit() {
        String batch = FactorRegistry.THROUGHPUT_BATCH_RATIO;
        String base = FactorRegistry.OUTPUT_BASE_AE;
        var target = node("target", List.of(), new NodeEffect(batch, "add", 0.1),
                new NodeEffect(FactorRegistry.THROUGHPUT_BATCH_BONUS, "add", 10),
                new NodeEffect(base, "add", 5));
        var nodes = List.of(target);
        assertEquals("33", UpgradeEffectPreview.compare(target, batch, nodes, id -> 0, List.of()).with());
        assertEquals("6 AE/t", UpgradeEffectPreview.compare(target, base, nodes, id -> 0, List.of()).with());
    }

    @Test
    void respectsTheIntervalFloorAndEfficiencyCeiling() {
        String interval = FactorRegistry.THROUGHPUT_INTERVAL_REMAINING;
        String efficiency = FactorRegistry.OUTPUT_EFFICIENCY;
        var target = node("target", List.of(), new NodeEffect(interval, null, 0.01),
                new NodeEffect(efficiency, "add", 3));
        var modules = ModifierCollector.moduleContributions(true, true);
        var nodes = List.of(target);
        assertEquals("1 tick", UpgradeEffectPreview.compare(target, interval, nodes, id -> 0, modules).with());
        var preview = UpgradeEffectPreview.compare(target, efficiency, nodes, id -> 0, modules);
        assertEquals("110%", preview.without());
        assertEquals("400%", preview.with());
    }

    @Test
    void retainsWeavingProgressWhenComparingContactMultipliers() {
        String contact = FactorRegistry.OUTPUT_CONTACT_BONUS;
        var target = node("target", List.of(), new NodeEffect(contact, "add", 0.29));
        var preview = UpgradeEffectPreview.compare(target, contact, List.of(target), id -> 1,
                ModifierCollector.moduleContributions(true, true, true, 0.125));
        assertEquals("×1.125", preview.without());
        assertEquals("×1.415", preview.with());
    }
}
