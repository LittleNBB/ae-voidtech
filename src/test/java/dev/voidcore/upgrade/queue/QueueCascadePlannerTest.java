package dev.voidcore.upgrade.queue;

import dev.voidcore.upgrade.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class QueueCascadePlannerTest {
    private static UpgradeNode node(String id, List<String> all, List<String> any,
                                    List<UpgradeNode.PrereqGroup> groups, List<String> not,
                                    boolean enabled, int era, boolean entry) {
        return new UpgradeNode(id, 1, UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK, all, any, groups, not, List.of(), enabled, era,
                entry ? id : null, "", "builtin", List.of(), "throughput");
    }
    private static UpgradeNode node(String id, String... all) {
        return node(id, List.of(all), List.of(), List.of(), List.of(), true, 1, false);
    }
    private static UpgradeTreeSnapshot snapshot(UpgradeNode... nodes) {
        return UpgradeTreeSnapshot.from(List.of(nodes),
                new UpgradeTreeValidator.Result(List.of(), List.of(), Map.of(), Set.of()));
    }
    private static List<QueueEntry> entries(String... ids) {
        List<QueueEntry> result = new ArrayList<>();
        for (String id : ids) result.add(new QueueEntry(id, result.size(), null, null));
        return result;
    }
    private static List<String> plan(UpgradeTreeSnapshot tree, String... ids) {
        return QueueCascadePlanner.plan(tree, UpgradePlayerState.fresh(), entries(ids), Set.of(), "a");
    }

    @Test void unavailableUnqueuedPrerequisiteStillCascades() {
        var tree = snapshot(node("a", "x"), node("b", "a"), node("unrelated"));
        assertEquals(List.of("a", "b"), plan(tree, "unrelated", "a", "b"));
        UpgradeQueue queue = new UpgradeQueue();
        queue.add("a", null, null);
        queue.add("b", null, null);
        queue.removeByPlayer("a");
        assertTrue(queue.contains("b"));
    }

    @Test void independentOrRequiresCompleteAllAndAlternative() {
        var b = node("b", List.of("z"), List.of("a", "c"), List.of(), List.of(), true, 1, false);
        var tree = snapshot(node("a"), b, node("c", "d"), node("d"), node("z"));
        assertEquals(List.of("a", "b"), plan(tree, "a", "b", "c", "d"));
        assertEquals(List.of("a"), plan(tree, "a", "b", "c", "d", "z"));
        assertEquals(List.of("a", "b"), plan(tree, "a", "b", "c", "z"));
        assertEquals(List.of("a"), QueueCascadePlanner.plan(tree,
                UpgradePlayerState.of(Map.of("c", 1, "z", 1), 1), entries("a", "b"), Set.of(), "a"));
    }

    @Test void disabledQuarantinedAndNotBlockedAlternativesCannotProtect() {
        var b = node("b", List.of(), List.of("a", "c"), List.of(), List.of(), true, 1, false);
        for (var c : List.of(
                node("c", List.of(), List.of(), List.of(), List.of(), false, 1, false),
                node("c", "missing"),
                node("c", List.of(), List.of(), List.of(), List.of("p"), true, 1, false))) {
            var tree = snapshot(node("a"), b, c);
            assertEquals(List.of("a", "b"), QueueCascadePlanner.plan(tree,
                    UpgradePlayerState.of(Map.of("p", 1), 1), entries("a", "b", "c"), Set.of(), "a"));
        }
        var tree = UpgradeTreeSnapshot.from(List.of(node("a"), b, node("c")),
                new UpgradeTreeValidator.Result(List.of(), List.of(), Map.of("c", "隔离"), Set.of()));
        assertEquals(List.of("a", "b"), plan(tree, "a", "b", "c"));
    }

    @Test void nOfUsesOneJointStateAndSupportsBoundaries() {
        for (int required : List.of(2, 3)) {
            var b = node("b", List.of(), List.of(),
                    List.of(new UpgradeNode.PrereqGroup(List.of("a", "c", "d", "e"), required)),
                    List.of(), true, 1, false);
            assertEquals(List.of("a"), plan(snapshot(node("a"), b, node("c"), node("d"), node("e")),
                    "a", "b", "c", "d", "e"));
            assertEquals(List.of("a", "b"), plan(snapshot(node("a"), b, node("c")), "a", "b", "c"));
        }
        var b = node("b", List.of(), List.of(),
                List.of(new UpgradeNode.PrereqGroup(List.of("a", "c", "d"), 2)), List.of(), true, 1, false);
        var c = node("c", List.of(), List.of(), List.of(), List.of("d"), true, 1, false);
        var d = node("d", List.of(), List.of(), List.of(), List.of("c"), true, 1, false);
        assertEquals(List.of("a", "b"), plan(snapshot(node("a"), b, c, d), "a", "b", "c", "d"));
        assertEquals(List.of("a"), plan(snapshot(node("a"), b, c, node("d")), "a", "b", "c", "d"));
    }

    @Test void backtracksAcrossLocallySuccessfulAlternativeWitnesses() {
        var b = node("b", List.of("c", "d"), List.of("a", "c"), List.of(), List.of(), true, 1, false);
        var c = node("c", List.of(), List.of("x", "y"), List.of(), List.of(), true, 1, false);
        var d = node("d", "y");
        var x = node("x", List.of(), List.of(), List.of(), List.of("y"), true, 1, false);
        var y = node("y", List.of(), List.of(), List.of(), List.of("x"), true, 1, false);
        assertEquals(List.of("a"), plan(snapshot(node("a"), b, c, d, x, y), "a", "b", "c", "d", "x", "y"));
    }

    @Test void purchasedFactsPendingRootAbsenceDuplicatesAndNamespaces() {
        var tree = snapshot(node("a"), node("other:b", "a"));
        assertEquals(List.of("a"), QueueCascadePlanner.plan(tree,
                UpgradePlayerState.of(Map.of("a", 1), 1), entries("a", "other:b"), Set.of("a"), "a"));
        assertEquals(List.of("a", "other:b"), plan(tree, "other:b", "other:b"));
        assertEquals(List.of("a"), plan(tree));
        var alternative = snapshot(node("a"), node("b", List.of(), List.of("a", "c"),
                List.of(), List.of(), true, 1, false), node("c"));
        assertEquals(List.of("a", "b"), QueueCascadePlanner.plan(alternative, UpgradePlayerState.fresh(),
                entries("a", "b", "c"), Set.of("c"), "a"));
        assertThrows(UnsupportedOperationException.class, () -> plan(tree).add("x"));
    }

    @Test void eraDependenciesAndRecoverableContactWait() {
        var a = node("a", List.of(), List.of(), List.of(), List.of(), true, 3, true);
        var b = node("b", List.of(), List.of(), List.of(), List.of(), true, 3, false);
        var c = node("c", List.of(), List.of(), List.of(), List.of(), true, 3, true);
        var tree = snapshot(a, b, c);
        assertEquals(List.of("a", "b"), plan(tree, "a", "b"));
        assertEquals(List.of("a"), plan(tree, "a", "b", "c"));
        assertEquals(List.of("a"), QueueCascadePlanner.plan(tree,
                UpgradePlayerState.of(Map.of("c", 1), 3), entries("a", "b"), Set.of(), "a"));
        assertEquals(List.of("a", "b", "c"), plan(snapshot(a, b,
                node("c", List.of("a"), List.of(), List.of(), List.of(), true, 3, true)), "a", "b", "c"));
        assertFalse(UpgradeUnlockEvaluator.evaluate(tree, UpgradePlayerState.fresh(), "c").canPurchase());
    }

    @Test void ninetySixEntriesAndQueuePermutationKeepDeletionSet() {
        List<UpgradeNode> nodes = new ArrayList<>();
        List<QueueEntry> entries = new ArrayList<>();
        for (int i = 0; i < 96; i++) {
            String id = i == 0 ? "a" : "n" + i;
            nodes.add(node(id, i == 0 ? new String[0] : new String[]{i == 1 ? "a" : "n" + (i - 1)}));
            entries.add(new QueueEntry(id, i, null, null));
        }
        var tree = snapshot(nodes.toArray(UpgradeNode[]::new));
        var expected = QueueCascadePlanner.plan(tree, UpgradePlayerState.fresh(), entries, Set.of(), "a");
        assertEquals(96, expected.size());
        Collections.reverse(entries);
        assertEquals(new HashSet<>(expected), new HashSet<>(QueueCascadePlanner.plan(
                tree, UpgradePlayerState.fresh(), entries, Set.of(), "a")));
        assertEquals(List.of("absent"), QueueCascadePlanner.plan(tree, UpgradePlayerState.fresh(), entries, Set.of(), "absent"));
    }

    private static String body(String path, String signature) throws Exception {
        String source = Files.readString(Path.of("src/main/java/dev/voidcore/" + path));
        int start = source.indexOf(signature);
        assertTrue(start >= 0);
        start = source.indexOf("{", start);
        int depth = 1;
        int end = start + 1;
        while (depth > 0) {
            char c = source.charAt(end++);
            if (c == '{') depth++;
            if (c == '}') depth--;
        }
        return source.substring(start, end);
    }
    @Test void productionEntrypointsAndOrderingAreConnected() throws Exception {
        String be = body("blockentity/PowerCoreBlockEntity.java", "public QueueCascadeRemoveResult removeFromQueueCascadeByPlayer(");
        assertTrue(be.indexOf("QueueCascadePlanner.plan") < be.indexOf("rejectByPlayer"));
        assertTrue(be.indexOf("rejectByPlayer") < be.indexOf("removeFromQueueByPlayer"));
        String handler = body("upgrade/net/QueueOpsHandler.java", "public static void handleCascadeRemove(");
        assertTrue(handler.indexOf("resolve(") < handler.indexOf("removeFromQueueCascadeByPlayer"));
        assertTrue(body("command/VoidCoreCommands.java", "private static int removeFromQueueCascade(").contains("removeFromQueueCascadeByPlayer"));
        assertTrue(body("upgrade/net/QueueOpsHandler.java", "public static void handleRemove(").contains("removeFromQueueByPlayer"));
        assertTrue(body("command/VoidCoreCommands.java", "private static int removeFromQueue(").contains("removeFromQueueByPlayer"));
        assertTrue(body("client/UpgradeTreeScreen.java", "private void handleQueueHit(").contains("QueueCascadeRemoveRequestPayload"));
        String tooltip = body("client/UpgradeTreeScreen.java", "private void renderTreeTooltip(");
        assertTrue(tooltip.indexOf("queuePanel.hitAt") < tooltip.indexOf("if (!treeVisible())"));
        assertTrue(tooltip.contains("drawerInteractive() && queueDrawerHeight() > 0"));
        assertTrue(tooltip.contains("cascade_remove_hint"));
    }
}
