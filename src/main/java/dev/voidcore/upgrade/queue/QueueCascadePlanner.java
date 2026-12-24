package dev.voidcore.upgrade.queue;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradePlayerState;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeUnlockEvaluator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** 显式取消的纯计划器，只投影节点购买事实，不执行支付或合成。 */
public final class QueueCascadePlanner {
    private QueueCascadePlanner() {}

    public static List<String> plan(UpgradeTreeSnapshot snapshot, UpgradePlayerState purchasedState,
                                    List<QueueEntry> orderedEntries, Set<String> pendingRemoval,
                                    String rootId) {
        if (rootId == null || rootId.isBlank()) {
            return List.of();
        }
        Set<String> retained = new LinkedHashSet<>();
        for (QueueEntry entry : orderedEntries) {
            if (!entry.nodeId().equals(rootId) && !pendingRemoval.contains(entry.nodeId())) {
                retained.add(entry.nodeId());
            }
        }
        Set<String> affected = new HashSet<>();
        affected.add(rootId);
        boolean changed;
        do {
            changed = false;
            for (UpgradeNode node : snapshot.allNodes()) {
                if (!affected.contains(node.id())
                        && prerequisites(snapshot, purchasedState, node).stream().anyMatch(affected::contains)) {
                    changed |= affected.add(node.id());
                }
            }
        } while (changed);

        Set<String> selected = new LinkedHashSet<>();
        selected.add(rootId);
        for (QueueEntry entry : orderedEntries) {
            String target = entry.nodeId();
            if (affected.contains(target) && !purchasedState.isUnlocked(target)) {
                Set<String> relevant = new LinkedHashSet<>();
                collectRelevant(snapshot, purchasedState, target, relevant);
                relevant.retainAll(retained);
                if (!reachable(snapshot, purchasedState, target, relevant, Set.of(), new HashSet<>())) {
                    selected.add(target);
                }
            }
        }
        return List.copyOf(selected);
    }

    private static Set<String> prerequisites(UpgradeTreeSnapshot snapshot, UpgradePlayerState state,
                                              UpgradeNode node) {
        Set<String> result = new LinkedHashSet<>(node.allPrereqIds());
        if (!node.isEraEntry() && state.era() < node.eraRank()) {
            for (UpgradeNode entry : snapshot.allNodes()) {
                if (entry.isEraEntry() && entry.eraRank() >= node.eraRank()) {
                    result.add(entry.id());
                }
            }
        }
        return result;
    }

    private static void collectRelevant(UpgradeTreeSnapshot snapshot, UpgradePlayerState state,
                                        String id, Set<String> visited) {
        if (!visited.add(id) || state.isUnlocked(id)) {
            return;
        }
        snapshot.getNode(id).ifPresent(node -> {
            for (String prerequisite : prerequisites(snapshot, state, node)) {
                collectRelevant(snapshot, state, prerequisite, visited);
            }
        });
    }

    private static boolean reachable(UpgradeTreeSnapshot snapshot, UpgradePlayerState initial,
                                     String target, Set<String> candidates, Set<String> bought,
                                     Set<Set<String>> failed) {
        Set<String> projected = new LinkedHashSet<>(bought);
        List<String> legal;
        while (true) {
            UpgradePlayerState state = project(snapshot, initial, projected);
            if (state.isUnlocked(target)) {
                return true;
            }
            legal = new ArrayList<>();
            for (String id : candidates) {
                var result = UpgradeUnlockEvaluator.evaluate(snapshot, state, id);
                if (result.canPurchase()
                        || result.blockedBy() instanceof UpgradeUnlockEvaluator.BlockReason.ActualContactTooLow) {
                    legal.add(id);
                }
            }
            Set<String> unsafe = new HashSet<>();
            for (String id : candidates) {
                if (!state.isUnlocked(id)) {
                    snapshot.getNode(id).ifPresent(node -> unsafe.addAll(node.notNodes()));
                }
            }
            boolean expanded = false;
            for (String id : legal) {
                if (!unsafe.contains(id)) {
                    expanded |= projected.add(id);
                }
            }
            if (!expanded) {
                break;
            }
        }
        Set<String> key = Set.copyOf(projected);
        if (failed.contains(key)) {
            return false;
        }
        for (String id : legal) {
            Set<String> branch = new LinkedHashSet<>(projected);
            branch.add(id);
            if (reachable(snapshot, initial, target, candidates, branch, failed)) {
                return true;
            }
        }
        failed.add(key);
        return false;
    }

    private static UpgradePlayerState project(UpgradeTreeSnapshot snapshot, UpgradePlayerState initial,
                                               Set<String> bought) {
        int era = initial.era();
        for (String id : bought) {
            UpgradeNode node = snapshot.getNode(id).orElseThrow();
            if (node.isEraEntry()) {
                era = Math.max(era, node.eraRank());
            }
        }
        final int projectedEra = era;
        return new UpgradePlayerState() {
            @Override public int levelOf(String id) {
                return bought.contains(id) ? 1 : initial.levelOf(id);
            }
            @Override public int era() { return projectedEra; }
            @Override public double actualContact() { return initial.actualContact(); }
        };
    }
}
