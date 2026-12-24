package dev.voidcore.resonance.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.resonance.network.MaterialResonanceReconciler.DriftConfirmation;
import dev.voidcore.resonance.network.MaterialResonanceReconciler.MemberFact;
import dev.voidcore.resonance.network.MaterialResonanceReconciler.MemberStructureState;
import dev.voidcore.resonance.network.MaterialResonanceReconciler.Observation;
import dev.voidcore.resonance.network.MaterialResonanceReconciler.ReconcileOutcome;
import dev.voidcore.resonance.network.MaterialResonanceReconciler.RingFact;
import dev.voidcore.resonance.network.MaterialResonanceReconciler.RuntimeAvailability;
import dev.voidcore.resonance.traits.MaterialResonance;
import dev.voidcore.resonance.traits.RingResonance;
import dev.voidcore.resonance.traits.TraitSlot;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * WS01-F01 适配器明确不成型分支的控制器位置区块共同前置回归。
 *
 * <p>标准 phase2d 无 AE2 运行时，因此测试直接执行生产 {@code inspectMember} 调用的
 * {@link MaterialResonanceStructureGate} 规则，并用真实 {@link MaterialResonanceReconciler}
 * 与真实 {@link MaterialResonanceSavedData} 断言完整协调结果；生产接线由源文件顺序核对。</p>
 */
class MaterialResonanceGridServiceObservationTest {

    private static final UUID CORE_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID NETWORK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID RING_1 = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final String KEY_A = "minecraft:overworld@10,64,20";
    private static final BlockPos CORE_POS = new BlockPos(10, 64, 20);
    private static final String MATERIAL_IRON = "minecraft:iron";
    private static final RingResonance CONFIGURED_RESONANCE = new RingResonance(Map.of(
            MATERIAL_IRON,
            new MaterialResonance(List.of(new TraitSlot("focus", 0.25D, TraitSlot.Lock.TYPE)))));
    private static final String GRID_SERVICE_SOURCE =
            "src/main/java/dev/voidcore/resonance/network/MaterialResonanceGridService.java";
    private static final String STRUCTURE_GATE_SOURCE =
            "src/main/java/dev/voidcore/resonance/network/MaterialResonanceStructureGate.java";

    @Test
    @DisplayName("球 FORM 且环明确不成型：对应 controllerPos 未加载/non-ticking 不完整，可信 NONE 单点合法")
    void formedSphereExplicitRingChecksTrustedControllerPositionLoadedThenTicking() {
        Rotation rotation = Rotation.CLOCKWISE_90;
        BlockPos controllerPos = MatterConversionRing.controllerPos(CORE_POS, rotation);

        RecordingProbe unloaded = new RecordingProbe();
        unloaded.unloaded.add(controllerPos);
        MaterialResonanceStructureGate.ExplicitUnformedCheck unloadedCheck =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, unloaded);
        assertIncomplete(unloadedCheck, "CONTROLLER_CHUNK_UNLOADED");
        assertEquals(List.of("loaded:" + key(controllerPos)), unloaded.events);

        RecordingProbe nonTicking = new RecordingProbe();
        nonTicking.nonTicking.add(controllerPos);
        MaterialResonanceStructureGate.ExplicitUnformedCheck nonTickingCheck =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, nonTicking);
        assertIncomplete(nonTickingCheck, "CONTROLLER_NOT_TICKING");
        assertEquals(List.of("loaded:" + key(controllerPos), "ticking:" + key(controllerPos)),
                nonTicking.events);

        RecordingProbe ready = new RecordingProbe();
        MaterialResonanceStructureGate.ExplicitUnformedCheck readyCheck =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, ready);
        assertExplicit(readyCheck);
        assertEquals(List.of("loaded:" + key(controllerPos), "ticking:" + key(controllerPos)),
                ready.events);

        // 已成型球体的可信 NONE 是合法方向，只检查 NONE 对应单点而不是四方向。
        BlockPos nonePos = MatterConversionRing.controllerPos(CORE_POS, Rotation.NONE);
        RecordingProbe trustedNone = new RecordingProbe();
        MaterialResonanceStructureGate.ExplicitUnformedCheck noneCheck =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.NO_CONTROLLER, FormationState.FORMED, Rotation.NONE, trustedNone);
        assertExplicit(noneCheck);
        assertEquals(List.of("loaded:" + key(nonePos), "ticking:" + key(nonePos)),
                trustedNone.events);
    }

    @Test
    @DisplayName("球明确不成型/旋转缺失/默认 NONE：四方向去重、先 loaded 后 ticking，任一不可观测即不完整")
    void unformedSphereMissingRotationAndDefaultNoneEnumerateFourUniquePositions() {
        List<BlockPos> expected = List.of(
                new BlockPos(30, 36, 30),
                new BlockPos(0, 36, 40),
                new BlockPos(-10, 36, 10),
                new BlockPos(20, 36, 0));
        assertEquals(expected, fourPositions(CORE_POS));
        assertEquals(4, new HashSet<>(expected).size(), "four rotated fixed positions must be distinct");

        assertEquals(expected, MaterialResonanceStructureGate.controllerPositions(
                CORE_POS, FormationState.MISSING_BLOCK, null));
        assertEquals(expected, MaterialResonanceStructureGate.controllerPositions(
                CORE_POS, FormationState.MISSING_BLOCK, Rotation.NONE));
        assertEquals(expected, MaterialResonanceStructureGate.controllerPositions(
                CORE_POS, FormationState.FORMED, null));
        assertEquals(List.of(expected.get(0)), MaterialResonanceStructureGate.controllerPositions(
                CORE_POS, FormationState.FORMED, Rotation.NONE));
        assertEquals(List.of(expected.get(1)), MaterialResonanceStructureGate.controllerPositions(
                CORE_POS, FormationState.FORMED, Rotation.CLOCKWISE_90));

        List<String> allReadyEvents = new ArrayList<>();
        for (BlockPos pos : expected) {
            allReadyEvents.add("loaded:" + key(pos));
            allReadyEvents.add("ticking:" + key(pos));
        }
        RecordingProbe allReady = new RecordingProbe();
        MaterialResonanceStructureGate.ExplicitUnformedCheck ready =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK,
                        Rotation.NONE, allReady);
        assertExplicit(ready);
        assertEquals(allReadyEvents, allReady.events);

        RecordingProbe missingRotation = new RecordingProbe();
        MaterialResonanceStructureGate.ExplicitUnformedCheck missingRotationCheck =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.MISSING_BLOCK, FormationState.FORMED, null, missingRotation);
        assertExplicit(missingRotationCheck);
        assertEquals(allReadyEvents, missingRotation.events);

        RecordingProbe oneUnloaded = new RecordingProbe();
        oneUnloaded.unloaded.add(expected.get(1));
        MaterialResonanceStructureGate.ExplicitUnformedCheck unloaded =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK, null, oneUnloaded);
        assertIncomplete(unloaded, "CONTROLLER_CHUNK_UNLOADED");
        assertEquals(List.of(
                "loaded:" + key(expected.get(0)), "ticking:" + key(expected.get(0)),
                "loaded:" + key(expected.get(1))), oneUnloaded.events);

        RecordingProbe oneNonTicking = new RecordingProbe();
        oneNonTicking.nonTicking.add(expected.get(2));
        MaterialResonanceStructureGate.ExplicitUnformedCheck nonTicking =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK,
                        Rotation.NONE, oneNonTicking);
        assertIncomplete(nonTicking, "CONTROLLER_NOT_TICKING");
        assertEquals(List.of(
                "loaded:" + key(expected.get(0)), "ticking:" + key(expected.get(0)),
                "loaded:" + key(expected.get(1)), "ticking:" + key(expected.get(1)),
                "loaded:" + key(expected.get(2)), "ticking:" + key(expected.get(2))),
                oneNonTicking.events);

        RecordingProbe unused = new RecordingProbe();
        MaterialResonanceStructureGate.ExplicitUnformedCheck positionFailure =
                MaterialResonanceStructureGate.checkExplicitUnformed(null,
                        FormationState.MISSING_BLOCK, FormationState.MISSING_BLOCK,
                        Rotation.NONE, unused);
        assertIncomplete(positionFailure, "STRUCTURE_UNCERTAIN");
        assertTrue(unused.events.isEmpty(), "position calculation failure must not probe chunks");
    }

    @Test
    @DisplayName("NEEDS_SPHERE 且球明确不成型：候选不可观测清确认保记录；全可观测后重新首次确认")
    void needsSphereExplicitSphereUnobservableKeepsBindingAndRestartsConfirmation() {
        MaterialResonanceSavedData data = configuredBoundNetwork();
        List<BlockPos> positions = fourPositions(CORE_POS);

        RecordingProbe allReady = new RecordingProbe();
        Observation firstObservation = observationFromExplicitGate(
                FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK, Rotation.NONE,
                allReady, 1L);
        ReconcileOutcome first = reconcile(data, firstObservation, 0L, null);
        assertZeroWrite(data, first);
        assertPending(first);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);
        assertEquals(0L, drift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 1L), drift.firstScanSerials());
        assertEquals(1, drift.count());

        RecordingProbe oneUnloaded = new RecordingProbe();
        oneUnloaded.unloaded.add(positions.get(1));
        Observation unloadedObservation = observationFromExplicitGate(
                FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK, Rotation.NONE,
                oneUnloaded, 2L);
        data.setDirty(false);
        ReconcileOutcome unloaded = reconcile(data, unloadedObservation, 5L, drift);
        assertIncompletePreserves(data, unloaded, "CONTROLLER_CHUNK_UNLOADED");

        RecordingProbe restoredAfterUnloaded = new RecordingProbe();
        Observation restoredObservation = observationFromExplicitGate(
                FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK, Rotation.NONE,
                restoredAfterUnloaded, 3L);
        data.setDirty(false);
        ReconcileOutcome restarted = reconcile(data, restoredObservation, 6L, null);
        assertZeroWrite(data, restarted);
        assertPending(restarted);
        DriftConfirmation restartedDrift = restarted.nextDrift();
        assertNotNull(restartedDrift);
        assertEquals(6L, restartedDrift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 3L), restartedDrift.firstScanSerials());
        assertEquals(1, restartedDrift.count());

        RecordingProbe oneNonTicking = new RecordingProbe();
        oneNonTicking.nonTicking.add(positions.get(2));
        Observation nonTickingObservation = observationFromExplicitGate(
                FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK, Rotation.NONE,
                oneNonTicking, 4L);
        data.setDirty(false);
        ReconcileOutcome nonTicking = reconcile(data, nonTickingObservation, 7L, restartedDrift);
        assertIncompletePreserves(data, nonTicking, "CONTROLLER_NOT_TICKING");

        RecordingProbe restoredAgain = new RecordingProbe();
        Observation restoredAgainObservation = observationFromExplicitGate(
                FormationState.NEEDS_SPHERE, FormationState.MISSING_BLOCK, Rotation.NONE,
                restoredAgain, 5L);
        data.setDirty(false);
        ReconcileOutcome secondRestart = reconcile(data, restoredAgainObservation, 8L, null);
        assertZeroWrite(data, secondRestart);
        assertPending(secondRestart);
        DriftConfirmation secondRestartDrift = secondRestart.nextDrift();
        assertNotNull(secondRestartDrift);
        assertEquals(8L, secondRestartDrift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 5L), secondRestartDrift.firstScanSerials());
        assertEquals(1, secondRestartDrift.count());
        List<String> allReadyEvents = new ArrayList<>();
        for (BlockPos pos : positions) {
            allReadyEvents.add("loaded:" + key(pos));
            allReadyEvents.add("ticking:" + key(pos));
        }
        assertEquals(allReadyEvents, allReady.events);
    }

    @Test
    @DisplayName("首次确认后控制器转 non-ticking 清确认；恢复后新首次确认满足 20 tick 与 serial 推进才解绑")
    void controllerNonTickingClearsConfirmationAndFreshCycleRequiresGapAndSerialAdvance() {
        MaterialResonanceSavedData data = configuredBoundNetwork();
        Rotation rotation = Rotation.CLOCKWISE_90;
        BlockPos controllerPos = MatterConversionRing.controllerPos(CORE_POS, rotation);

        RecordingProbe ready = new RecordingProbe();
        Observation firstObservation = observationFromExplicitGate(
                FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, ready, 5L);
        ReconcileOutcome first = reconcile(data, firstObservation, 0L, null);
        assertZeroWrite(data, first);
        assertPending(first);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);
        assertEquals(0L, drift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 5L), drift.firstScanSerials());

        RecordingProbe nonTicking = new RecordingProbe();
        nonTicking.nonTicking.add(controllerPos);
        Observation nonTickingObservation = observationFromExplicitGate(
                FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, nonTicking, 6L);
        data.setDirty(false);
        ReconcileOutcome interrupted = reconcile(data, nonTickingObservation, 10L, drift);
        assertIncompletePreserves(data, interrupted, "CONTROLLER_NOT_TICKING");

        RecordingProbe restored = new RecordingProbe();
        Observation restoredObservation = observationFromExplicitGate(
                FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, restored, 7L);
        data.setDirty(false);
        ReconcileOutcome restarted = reconcile(data, restoredObservation, 11L, null);
        assertZeroWrite(data, restarted);
        assertPending(restarted);
        DriftConfirmation freshDrift = restarted.nextDrift();
        assertNotNull(freshDrift);
        assertEquals(11L, freshDrift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 7L), freshDrift.firstScanSerials());
        assertEquals(1, freshDrift.count());

        data.setDirty(false);
        ReconcileOutcome shortGap = reconcile(data, unformed(7L), 30L, freshDrift);
        assertZeroWrite(data, shortGap);
        assertPending(shortGap);
        assertEquals(freshDrift, shortGap.nextDrift());

        data.setDirty(false);
        ReconcileOutcome staleSerial = reconcile(data, unformed(7L), 31L, freshDrift);
        assertZeroWrite(data, staleSerial);
        assertPending(staleSerial);
        assertEquals(freshDrift, staleSerial.nextDrift());
        assertEquals(RING_1, data.network(NETWORK_ID).boundRingId());
        assertEquals(NETWORK_ID, data.ring(RING_1).boundNetworkId());

        data.setDirty(false);
        ReconcileOutcome confirmed = reconcile(data, unformed(8L), 32L, freshDrift);
        assertTrue(confirmed.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, confirmed.availability().kind());
        assertEquals(NETWORK_ID, confirmed.availability().networkId());
        assertNull(confirmed.availability().ringId());
        assertEquals("", confirmed.diagnosticCode());
        assertNull(confirmed.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot unbound = data.network(NETWORK_ID);
        assertNotNull(unbound);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, unbound.status());
        assertNull(unbound.boundRingId());
        MaterialResonanceSavedData.RingSnapshot retainedRing = data.ring(RING_1);
        assertNotNull(retainedRing);
        assertNull(retainedRing.boundNetworkId());
        assertEquals(2L, retainedRing.bindOrdinal());
        assertEquals(CONFIGURED_RESONANCE, retainedRing.resonance());
    }

    @Test
    @DisplayName("区块条件全满足的正常明确不成型：解绑、同 RingId 恢复与 RingRecord/配置保全")
    void normalExplicitUnformedUnbindsAndSameRingRecoveryPreservesConfig() {
        MaterialResonanceSavedData data = configuredBoundNetwork();
        Rotation rotation = Rotation.COUNTERCLOCKWISE_90;
        RecordingProbe ready = new RecordingProbe();
        Observation firstObservation = observationFromExplicitGate(
                FormationState.MISSING_BLOCK, FormationState.FORMED, rotation, ready, 5L);
        ReconcileOutcome first = reconcile(data, firstObservation, 0L, null);
        assertZeroWrite(data, first);
        assertPending(first);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);

        data.setDirty(false);
        ReconcileOutcome confirmed = reconcile(data, unformed(6L), 20L, drift);
        assertTrue(confirmed.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, confirmed.availability().kind());
        MaterialResonanceSavedData.NetworkSnapshot unbound = data.network(NETWORK_ID);
        assertNotNull(unbound);
        assertNull(unbound.boundRingId());
        assertEquals(Set.of(CORE_A), unbound.members());
        MaterialResonanceSavedData.RingSnapshot retained = data.ring(RING_1);
        assertNotNull(retained);
        assertNull(retained.boundNetworkId());
        assertEquals(2L, retained.bindOrdinal());
        assertEquals(CONFIGURED_RESONANCE, retained.resonance());
        assertEquals(3L, data.save(new net.minecraft.nbt.CompoundTag(), null).getLong("next_ordinal"));

        data.setDirty(false);
        Observation sameRingBack = Observation.certain(List.of(new MemberFact(CORE_A, 7L,
                MemberStructureState.FORMED, new RingFact(RING_1, KEY_A))));
        ReconcileOutcome resumed = reconcile(data, sameRingBack, 21L, null);
        assertTrue(resumed.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.AVAILABLE, resumed.availability().kind());
        assertEquals(NETWORK_ID, resumed.availability().networkId());
        assertEquals(RING_1, resumed.availability().ringId());
        MaterialResonanceSavedData.NetworkSnapshot rebound = data.network(NETWORK_ID);
        assertNotNull(rebound);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, rebound.status());
        assertEquals(RING_1, rebound.boundRingId());
        MaterialResonanceSavedData.RingSnapshot reused = data.ring(RING_1);
        assertNotNull(reused);
        assertEquals(NETWORK_ID, reused.boundNetworkId());
        assertEquals(2L, reused.bindOrdinal());
        assertEquals(CONFIGURED_RESONANCE, reused.resonance());
        assertEquals(3L, data.save(new net.minecraft.nbt.CompoundTag(), null).getLong("next_ordinal"));

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, sameRingBack, 41L, null);
        assertZeroWrite(data, repeat);
        assertEquals(RuntimeAvailability.Kind.AVAILABLE, repeat.availability().kind());
        assertEquals(reused, data.ring(RING_1));
    }

    @Test
    @DisplayName("规则只接管既有明确不成型分支，其他结构状态分类保持原样")
    void gateAppliesOnlyToExplicitUnformedBranchesAndPreservesOtherStates() {
        for (FormationState state : List.of(FormationState.FORMED, FormationState.CHECKING,
                FormationState.LOCKED, FormationState.CHUNKS_UNLOADED)) {
            RecordingProbe probe = new RecordingProbe();
            MaterialResonanceStructureGate.ExplicitUnformedCheck check =
                    MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS, state,
                            FormationState.FORMED, Rotation.NONE, probe);
            assertEquals(MaterialResonanceStructureGate.Outcome.NOT_APPLICABLE, check.outcome());
            assertNull(check.incompleteDetail());
            assertTrue(probe.events.isEmpty());
        }

        RecordingProbe sphereUncertainProbe = new RecordingProbe();
        MaterialResonanceStructureGate.ExplicitUnformedCheck sphereUncertain =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS,
                        FormationState.NEEDS_SPHERE, FormationState.CHECKING, Rotation.NONE,
                        sphereUncertainProbe);
        assertIncomplete(sphereUncertain, "SPHERE_UNCERTAIN");
        assertTrue(sphereUncertainProbe.events.isEmpty());

        for (FormationState ringState : List.of(FormationState.MISSING_BLOCK,
                FormationState.WRONG_STATE, FormationState.NO_CONTROLLER,
                FormationState.BLUEPRINT_UNAVAILABLE)) {
            RecordingProbe probe = new RecordingProbe();
            MaterialResonanceStructureGate.ExplicitUnformedCheck check =
                    MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS, ringState,
                            FormationState.MISSING_BLOCK, null, probe);
            assertExplicit(check);
            assertEquals(8, probe.events.size(),
                    "unformed sphere must check all four positions loaded then ticking");
        }
    }

    @Test
    @DisplayName("生产接线：inspectMember 在 EXPLICITLY_UNFORMED 前调用共同规则并使用成员自身 ServerLevel 探针")
    void productionInspectMemberWiresSharedGateBeforeExplicitlyUnformed() throws IOException {
        String gridService = Files.readString(Path.of(GRID_SERVICE_SOURCE),
                StandardCharsets.UTF_8);
        int gateCall = gridService.indexOf(
                "MaterialResonanceStructureGate.checkExplicitUnformed(");
        int gateProbe = gridService.indexOf(
                "MaterialResonanceStructureGate.chunkProbe(memberLevel)");
        int incompleteBranch = gridService.indexOf(
                "explicit.outcome() == MaterialResonanceStructureGate.Outcome.INCOMPLETE");
        int explicitBranch = gridService.indexOf(
                "explicit.outcome() == MaterialResonanceStructureGate.Outcome.EXPLICITLY_UNFORMED");
        int explicitAssignment = gridService.indexOf(
                "structureState = MaterialResonanceReconciler.MemberStructureState.EXPLICITLY_UNFORMED;",
                gateCall);
        assertTrue(gateCall >= 0, "inspectMember must call the shared structure gate");
        assertTrue(gateProbe >= 0, "controller chunk probe must use this member's ServerLevel");
        assertTrue(incompleteBranch > gateCall,
                "incomplete gate result must be handled before structure state assignment");
        assertTrue(explicitAssignment > explicitBranch && explicitBranch > gateCall,
                "EXPLICITLY_UNFORMED must be reached only after the gate check");
        assertFalse(gridService.contains("private static boolean isExplicitlyUnformed"),
                "explicit unformed classification must live in the shared production rule");

        String gate = Files.readString(Path.of(STRUCTURE_GATE_SOURCE), StandardCharsets.UTF_8);
        int loaded = gate.indexOf("return level.hasChunkAt(pos);");
        int ticking = gate.indexOf(
                "return level.getChunkSource().isPositionTicking(ChunkPos.asLong(pos));");
        assertTrue(loaded >= 0, "ServerLevel probe must check hasChunkAt");
        assertTrue(ticking > loaded,
                "ServerLevel probe must check chunk loaded before isPositionTicking");
        assertTrue(gate.contains("new LinkedHashSet<>()"),
                "four-direction positions must be de-duplicated");
    }

    private static MaterialResonanceSavedData configuredBoundNetwork() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.bindRing(NETWORK_ID, RING_1);
        data.setRingResonance(RING_1, CONFIGURED_RESONANCE);
        data.setDirty(false);
        return data;
    }

    private static Observation observationFromExplicitGate(FormationState ringState,
            FormationState sphereState, Rotation rotation,
            MaterialResonanceStructureGate.ChunkProbe probe, long completedScanSerial) {
        MaterialResonanceStructureGate.ExplicitUnformedCheck check =
                MaterialResonanceStructureGate.checkExplicitUnformed(CORE_POS, ringState,
                        sphereState, rotation, probe);
        if (check.outcome() == MaterialResonanceStructureGate.Outcome.INCOMPLETE) {
            return Observation.incomplete(check.incompleteDetail());
        }
        assertEquals(MaterialResonanceStructureGate.Outcome.EXPLICITLY_UNFORMED,
                check.outcome());
        return unformed(completedScanSerial);
    }

    private static Observation unformed(long completedScanSerial) {
        return Observation.certain(List.of(new MemberFact(CORE_A, completedScanSerial,
                MemberStructureState.EXPLICITLY_UNFORMED, null)));
    }

    private static ReconcileOutcome reconcile(MaterialResonanceSavedData data,
            Observation observation, long serverTick, DriftConfirmation previousDrift) {
        return MaterialResonanceReconciler.reconcile(data, observation, serverTick, previousDrift);
    }

    private static List<BlockPos> fourPositions(BlockPos corePos) {
        return List.of(
                MatterConversionRing.controllerPos(corePos, Rotation.NONE),
                MatterConversionRing.controllerPos(corePos, Rotation.CLOCKWISE_90),
                MatterConversionRing.controllerPos(corePos, Rotation.CLOCKWISE_180),
                MatterConversionRing.controllerPos(corePos, Rotation.COUNTERCLOCKWISE_90));
    }

    private static void assertExplicit(
            MaterialResonanceStructureGate.ExplicitUnformedCheck check) {
        assertEquals(MaterialResonanceStructureGate.Outcome.EXPLICITLY_UNFORMED,
                check.outcome());
        assertNull(check.incompleteDetail());
    }

    private static void assertIncomplete(
            MaterialResonanceStructureGate.ExplicitUnformedCheck check, String expectedDetail) {
        assertEquals(MaterialResonanceStructureGate.Outcome.INCOMPLETE, check.outcome());
        assertEquals(expectedDetail, check.incompleteDetail());
    }

    private static void assertPending(ReconcileOutcome outcome) {
        assertEquals(RuntimeAvailability.Kind.BOUND_RING_NOT_OBSERVED_PENDING,
                outcome.availability().kind());
        assertEquals(NETWORK_ID, outcome.availability().networkId());
        assertEquals(RING_1, outcome.availability().ringId());
        assertEquals("", outcome.availability().detail());
        assertEquals("", outcome.diagnosticCode());
        assertFalse(outcome.changed());
    }

    private static void assertZeroWrite(MaterialResonanceSavedData data, ReconcileOutcome outcome) {
        assertFalse(outcome.changed());
        assertFalse(data.isDirty());
    }

    private static void assertIncompletePreserves(MaterialResonanceSavedData data,
            ReconcileOutcome outcome, String expectedDetail) {
        assertEquals(RuntimeAvailability.Kind.INCOMPLETE_OBSERVATION,
                outcome.availability().kind());
        assertNull(outcome.availability().networkId());
        assertNull(outcome.availability().ringId());
        assertEquals(expectedDetail, outcome.availability().detail());
        assertEquals(expectedDetail, outcome.diagnosticCode());
        assertNull(outcome.nextDrift());
        assertFalse(outcome.changed());
        assertFalse(data.isDirty());
        MaterialResonanceSavedData.NetworkSnapshot network = data.network(NETWORK_ID);
        assertNotNull(network);
        assertEquals(RING_1, network.boundRingId());
        MaterialResonanceSavedData.RingSnapshot ring = data.ring(RING_1);
        assertNotNull(ring);
        assertEquals(NETWORK_ID, ring.boundNetworkId());
        assertEquals(2L, ring.bindOrdinal());
        assertEquals(CONFIGURED_RESONANCE, ring.resonance());
    }

    private static String key(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private static final class RecordingProbe
            implements MaterialResonanceStructureGate.ChunkProbe {
        private final Set<BlockPos> unloaded = new HashSet<>();
        private final Set<BlockPos> nonTicking = new HashSet<>();
        private final List<String> events = new ArrayList<>();

        @Override
        public boolean hasChunkAt(BlockPos pos) {
            events.add("loaded:" + key(pos));
            return !unloaded.contains(pos);
        }

        @Override
        public boolean isPositionTicking(BlockPos pos) {
            events.add("ticking:" + key(pos));
            return !nonTicking.contains(pos);
        }
    }
}
