package dev.voidcore.upgrade;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 限定方法正文的源码接线证据，运行行为由 phase2d 专项测试覆盖。 */
class StructureCraftWiringContractTest {
    private static final Path MAIN = Path.of("src/main/java/dev/voidcore");

    private static String code(String path) throws IOException {
        return Files.readString(MAIN.resolve(path)).replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//.*$", "");
    }

    private static String method(String path, String signature) throws IOException {
        String source = code(path);
        int start = source.indexOf(signature);
        assertTrue(start >= 0, "缺少方法 " + signature);
        int open = source.indexOf('{', start);
        assertTrue(open >= 0);
        int depth = 1;
        for (int at = open + 1; at < source.length(); at++) {
            char current = source.charAt(at);
            if (current == '{') depth++;
            if (current == '}' && --depth == 0) {
                return source.substring(open + 1, at).replaceAll("\\s+", "");
            }
        }
        throw new AssertionError("方法正文未闭合 " + signature);
    }

    private static void before(String body, String first, String second) {
        assertTrue(body.contains(first), "缺少 " + first);
        assertTrue(body.contains(second), "缺少 " + second);
        assertTrue(body.indexOf(first) < body.indexOf(second), first + " 应早于 " + second);
    }

    @Test
    void bothAdaptersDelegateToTheSameReadOnlyCentralSphereFact() throws IOException {
        for (String adapter : new String[] {"upgrade/queue/CoreQueueContext.java",
                "blockentity/PowerCoreCraftEnvironment.java"}) {
            assertEquals("returnthis.core.autoCraftStructureState();",
                    method(adapter, "public FormationState autoCraftStructureState()"));
        }
        String be = method("blockentity/PowerCoreBlockEntity.java",
                "public FormationState autoCraftStructureState()");
        assertEquals("StructureCheckcheck=getSphereFormation();returncheck==null||check.state()==null?"
                + "FormationState.CHECKING:check.state();", be);
        assertEquals("returnthis.structureState.sphereCheck();",
                method("blockentity/PowerCoreBlockEntity.java", "public StructureCheck getSphereFormation()"));
    }

    @Test
    void globalPauseKeepsSnapshotNetworkAndPayerScope() throws IOException {
        String pause = method("upgrade/queue/CoreQueueContext.java", "public PauseCause globalPause()");
        assertTrue(pause.contains("this.snapshot==null"));
        assertTrue(pause.contains("this.core.getMainNode().getGrid()==null"));
        assertTrue(pause.contains("this.payer==null"));
        assertFalse(pause.contains("autoCraftStructureState"));
        assertFalse(pause.contains("STRUCTURE_NOT_FORMED"));
        assertFalse(pause.contains("getSphereFormation"));
    }

    @Test
    void calculationStartChecksStructureAfterSerialAndRetryBeforeGrid() throws IOException {
        String request = method("upgrade/queue/craft/CoreCraftingRequester.java",
                "public SubmitOutcome requestCraft(CraftRequest request)");
        before(request, "registry.hasActiveTicket()", "env.autoCraftStructureState()");
        before(request, "calculationSlot.hasPending()", "env.autoCraftStructureState()");
        before(request, "retryThrottle.isCoolingDown(", "env.autoCraftStructureState()");
        before(request, "env.autoCraftStructureState()", "IGridgrid=env.grid();");
        before(request, "env.autoCraftStructureState()", "calculationSlot.begin(");
        before(request, "env.autoCraftStructureState()", "svc.beginCraftingCalculation(");
        assertTrue(request.contains("if(env.autoCraftStructureState()!=FormationState.FORMED){"
                + "returnnewSubmitOutcome.Deferred(\"中央球体等待成型\");}"));
    }

    @Test
    void completedPlanStructureWaitReleasesOnlyItsTokenAndReturnsBeforeFacts() throws IOException {
        String submit = method("upgrade/queue/craft/CoreCraftingRequester.java",
                "private boolean submitCalculatedPlan(CraftCalculationSlot.Attempt attempt, ICraftingPlan plan)");
        String wait = submit.substring(0, submit.indexOf("IGridgrid=env.grid();"));
        assertTrue(wait.startsWith("if(env.autoCraftStructureState()!=FormationState.FORMED){"
                + "calculationSlot.release(attempt.token());"));
        assertTrue(wait.endsWith("returntrue;}"));
        assertFalse(wait.contains("retryThrottle"));
        assertFalse(wait.contains("meGapOf"));
        assertFalse(wait.contains("safeFinalOutput"));
        before(submit, "returntrue;", "safeFinalOutput(plan)");
        before(submit, "returntrue;", "meGapOf(");
        before(submit, "CraftSubmitGate.check(", "submitJobSafely(");
        String tick = method("upgrade/queue/craft/CoreCraftingRequester.java", "public boolean tickCrafting()");
        before(tick, "finally{pendingCalculation=null;}", "submitCalculatedPlan(attempt,plan)");
    }

    @Test
    void oneStructureRefreshPrecedesCraftingAndBothHeartbeatConsumers() throws IOException {
        String tick = method("blockentity/PowerCoreBlockEntity.java", "private void tickServer()");
        assertEquals(1, tick.split("tickStructure\\(\\);", -1).length - 1);
        before(tick, "flushIngestBuffer();", "tickStructure();");
        before(tick, "tickStructure();", "tickCrafting()");
        before(tick, "tickStructure();", "tickAutoResearch();");
        before(tick, "tickStructure();", "tickUpgradeQueue();");
        before(tick, "tickStructure();", "updateVoidAperture();");
    }

    @Test
    void wireCommandAndPanelCarryStructureReasonTogetherWithGaps() throws IOException {
        String wire = method("upgrade/net/QueueWireMapper.java", "private static QueueItemWire toWireOne(");
        assertTrue(wire.contains("caseQueueBlockReason.StructureNotFormedstructure->structure.gaps();"));
        assertTrue(wire.contains("QueueItemWire.MAX_GAPS"));
        assertTrue(wire.contains("overflow++"));
        String command = method("command/VoidCoreCommands.java",
                "private static String describeReason(dev.voidcore.upgrade.queue.QueueBlockReason reason)");
        assertTrue(command.contains("QueueWireMapper.describeReason(s)"));
        assertTrue(command.contains("describeGaps(s.gaps())"));
        assertTrue(method("client/QueuePanel.java", "private static String statusText(String status)")
                .contains("case\"WAITING_STRUCTURE\"->\"等结构\";"));
        assertTrue(method("client/QueuePanel.java", "private static int statusColor(String status)")
                .contains("case\"WAITING_STRUCTURE\"->VoidPalette.SHADOW;"));
        String gaps = method("client/QueuePanel.java", "private static String gapText(QueueItemWire item)");
        assertTrue(gaps.contains("\"WAITING_STRUCTURE\".equals(item.status())"));
        assertTrue(gaps.contains("sb.append(item.reasonText())"));
        assertTrue(gaps.contains("gap.amount()"));
        String draw = method("client/QueuePanel.java", "private void drawRow(");
        assertTrue(draw.contains("Stringdetail=gapText(item);"));
        assertTrue(draw.contains("clip(font,detail,detailSpace)"));
    }
}
