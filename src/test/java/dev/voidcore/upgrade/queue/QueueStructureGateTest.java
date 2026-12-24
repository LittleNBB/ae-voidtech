package dev.voidcore.upgrade.queue;

import dev.voidcore.structure.FormationState;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import static org.junit.jupiter.api.Assertions.*;

/** 直接调用真实 Planner，覆盖逐项结构等待与既有调度优先级。 */
class QueueStructureGateTest {
    private static final String NODE = "test:missing";
    private static final ItemRequirement GAP = new ItemRequirement("minecraft:iron_ingot", 16);

    private static QueueEntry entry(String node, long sequence) {
        return new QueueEntry(node, sequence, null, null);
    }

    private static FakeQueueContext context(FormationState state) {
        FakeQueueContext context = new FakeQueueContext().gap(NODE, GAP).craftable(GAP.itemId());
        context.structureState = state;
        return context;
    }

    private static QueuePlanner.Plan plan(FakeQueueContext context) {
        return QueuePlanner.plan(List.of(entry(NODE, 1)), context);
    }

    private static void assertNoCraftQueries(FakeQueueContext context) {
        for (String method : List.of("craftGapsFor", "canCraft", "craftRetryReady", "cpuCoolingDown")) {
            assertFalse(context.has(method), method + " 在结构等待时应为零调用");
        }
    }

    @ParameterizedTest
    @EnumSource(FormationState.class)
    @NullSource
    void onlyFormedMayCraftAndEveryOtherFactPreservesGaps(FormationState state) {
        FakeQueueContext context = context(state);
        QueuePlanner.Plan result = plan(context);
        if (state == FormationState.FORMED) {
            assertEquals(new QueueAction.Craft(NODE, GAP), result.action());
            assertEquals(QueueStatus.BLOCKED_MATERIALS, result.outcomes().getFirst().status());
        } else {
            assertInstanceOf(QueueAction.Wait.class, result.action());
            assertEquals(QueueStatus.WAITING_STRUCTURE, result.outcomes().getFirst().status());
            var reason = assertInstanceOf(QueueBlockReason.StructureNotFormed.class,
                    result.outcomes().getFirst().reason());
            assertEquals(List.of(GAP), reason.gaps());
            assertEquals(state == null ? FormationState.CHECKING : state, reason.state());
            assertNoCraftQueries(context);
        }
        assertTrue(context.callLog.indexOf("missingFor") < context.callLog.indexOf("autoCraftStructureState"));
    }

    @ParameterizedTest
    @EnumSource(FormationState.class)
    @NullSource
    void stockReadyDoesNotReadStructure(FormationState state) {
        FakeQueueContext context = context(state).afford(NODE);
        assertEquals(new QueueAction.Execute(NODE), plan(context).action());
        assertFalse(context.has("autoCraftStructureState"));
        assertFalse(context.has("missingFor"));
        assertNoCraftQueries(context);
    }

    @Test
    void laterStockReadyPassesEarlierStructureWaitWithoutReordering() {
        FakeQueueContext context = context(FormationState.CHECKING).afford("test:ready");
        var result = QueuePlanner.plan(List.of(entry(NODE, 1), entry("test:ready", 2)), context);
        assertEquals(new QueueAction.Execute("test:ready"), result.action());
        assertEquals(List.of(NODE, "test:ready"), result.outcomes().stream()
                .map(QueuePlanner.EntryOutcome::nodeId).toList());
        assertEquals(QueueStatus.WAITING_STRUCTURE, result.outcomes().getFirst().status());
        assertNoCraftQueries(context);
    }

    @Test
    void existingAdmissionChecksWinBeforeStructure() {
        FakeQueueContext context = context(FormationState.CHECKING)
                .state(NODE, NodeState.DISABLED).changeOwner(NODE).blockPermanently(NODE)
                .unmet(NODE, "test:prerequisite").contactTooLow(NODE).missingPort(NODE);
        assertInstanceOf(QueueBlockReason.DisabledNode.class, plan(context).outcomes().getFirst().reason());
        context.nodeStates.clear();
        assertInstanceOf(QueueBlockReason.OwnerChanged.class, plan(context).outcomes().getFirst().reason());
        context.ownerChangedIds.clear();
        assertInstanceOf(QueueBlockReason.UnreachableNotCondition.class, plan(context).outcomes().getFirst().reason());
        context.permanentlyBlockedIds.clear();
        assertInstanceOf(QueueBlockReason.WaitingPrerequisite.class, plan(context).outcomes().getFirst().reason());
        context.unmetPrereq.clear();
        assertInstanceOf(QueueBlockReason.ActualContactTooLow.class, plan(context).outcomes().getFirst().reason());
        context.actualContactTooLowIds.clear();
        assertInstanceOf(QueueBlockReason.MissingMatterPort.class, plan(context).outcomes().getFirst().reason());
        assertFalse(context.has("autoCraftStructureState"));
        assertFalse(context.has("canAffordNow"));
        assertNoCraftQueries(context);
    }

    @Test
    void purchasedCleanupAndBothActiveStatesRetainPriority() {
        FakeQueueContext context = context(FormationState.CHECKING).purchase(NODE);
        assertEquals(new QueueAction.Remove(List.of(NODE)), plan(context).action());
        assertFalse(context.has("autoCraftStructureState"));
        for (boolean cancel : List.of(false, true)) {
            context = context(FormationState.CHECKING).purchase(NODE).afford("test:ready")
                    .active(new ActiveCraft(NODE, GAP.itemId(), GAP.amount(), cancel));
            var result = QueuePlanner.plan(List.of(entry(NODE, 1), entry("test:ready", 2)), context);
            assertInstanceOf(QueueAction.Wait.class, result.action());
            assertEquals(cancel ? QueueStatus.CANCEL_REQUESTED : QueueStatus.CRAFTING,
                    result.outcomes().getFirst().status());
            assertTrue(result.toRemove().isEmpty());
            assertFalse(context.has("autoCraftStructureState"));
            assertNoCraftQueries(context);
        }
    }

    @Test
    void recoveryUsesExistingMeGapRecipeCpuAndRetryRules() {
        FakeQueueContext context = context(FormationState.CHECKING);
        assertInstanceOf(QueueAction.Wait.class, plan(context).action());
        context.structureState = FormationState.FORMED;
        assertEquals(new QueueAction.Craft(NODE, GAP), plan(context).action());
        context.craftableItemIds.clear();
        assertEquals(QueueStatus.BLOCKED_RECIPE, plan(context).outcomes().getFirst().status());
        context.craftableItemIds.add(GAP.itemId());
        context.cpuCoolingDown = true;
        assertEquals(QueueStatus.WAITING_CPU, plan(context).outcomes().getFirst().status());
        context.cpuCoolingDown = false;
        context.coolingGap(NODE, GAP.itemId());
        var cooling = plan(context);
        assertInstanceOf(QueueAction.Wait.class, cooling.action());
        assertEquals(QueueStatus.BLOCKED_MATERIALS, cooling.outcomes().getFirst().status());
        context.retryCooling.clear();
        ItemRequirement meGap = new ItemRequirement(GAP.itemId(), 24);
        context.craftGaps(NODE, meGap);
        var result = plan(context);
        assertEquals(new QueueAction.Craft(NODE, meGap), result.action());
        assertEquals(List.of(GAP), assertInstanceOf(QueueBlockReason.MissingMaterials.class,
                result.outcomes().getFirst().reason()).gaps());
    }

    @Test
    void cpuIsReadAtMostOnceAcrossSeveralEligibleItems() {
        FakeQueueContext context = context(FormationState.FORMED).cooling()
                .gap("test:second", GAP).gap("test:third", GAP);
        var result = QueuePlanner.plan(List.of(entry(NODE, 1), entry("test:second", 2),
                entry("test:third", 3)), context);
        assertInstanceOf(QueueAction.Wait.class, result.action());
        assertEquals(1, Collections.frequency(context.callLog, "cpuCoolingDown"));
        assertTrue(result.outcomes().stream().allMatch(outcome -> outcome.status() == QueueStatus.WAITING_CPU));
    }

    @Test
    void missingGapFactsNormalizeBeforeStructureWait() {
        FakeQueueContext context = context(null);
        context.gaps.put(NODE, null);
        var reason = assertInstanceOf(QueueBlockReason.StructureNotFormed.class,
                plan(context).outcomes().getFirst().reason());
        assertTrue(reason.gaps().isEmpty());
        assertEquals(FormationState.CHECKING, reason.state());
        assertNoCraftQueries(context);
    }

    @Test
    void structureReasonCopiesAndProtectsItsContainer() {
        var original = new ArrayList<>(List.of(GAP));
        var reason = new QueueBlockReason.StructureNotFormed(original, null);
        original.clear();
        assertEquals(List.of(GAP), reason.gaps());
        assertThrows(UnsupportedOperationException.class, () -> reason.gaps().clear());
        assertEquals(FormationState.CHECKING, reason.state());
        assertTrue(new QueueBlockReason.StructureNotFormed(null, null).gaps().isEmpty());
    }
}
