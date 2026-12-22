package dev.voidcore.resonance.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 直接针对真实 {@link MaterialResonanceReconciler} 与真实 {@link MaterialResonanceSavedData}
 * 的规则层自动化测试。
 *
 * <p>测试不复制任何生产规则或编解码逻辑：每个场景都构造真实 SavedData，经真实 mutator、
 * 真实 NBT 内存往返（{@link NbtIo}）与 {@code isDirty()} 断言验证；不启动游戏/服务器、
 * 不访问 DataStorage、不引入 AE2 类型。测试只调用本切片允许的既有 setup mutator，
 * 不调用 {@code mergeNetworks/splitNetwork/setResearchLevel/setRingResonance}。</p>
 */
class MaterialResonanceReconcilerTest {

    private static final UUID CORE_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CORE_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID CORE_C = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID NETWORK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID OTHER_NETWORK_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID RING_1 = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID RING_2 = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID RING_3 = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final String KEY_A = "minecraft:overworld@10,64,20";
    private static final String KEY_B = "minecraft:overworld@11,64,20";
    private static final String KEY_C = "minecraft:overworld@12,64,20";
    private static final String MATERIAL_IRON = "minecraft:iron";
    private static final RingResonance CONFIGURED_RESONANCE = new RingResonance(Map.of(
            MATERIAL_IRON,
            new MaterialResonance(List.of(new TraitSlot("focus", 0.25D, TraitSlot.Lock.TYPE)))));

    // ---------------------------------------------------------------------
    // 基础构造与断言辅助
    // ---------------------------------------------------------------------

    private static Observation observed(MemberFact... members) {
        return Observation.certain(java.util.Arrays.asList(members));
    }

    private static MemberFact unformed(UUID coreId, long completedScanSerial) {
        return new MemberFact(coreId, completedScanSerial,
                MemberStructureState.EXPLICITLY_UNFORMED, null);
    }

    private static MemberFact formed(UUID coreId, long completedScanSerial,
            UUID ringId, String controllerKey) {
        return new MemberFact(coreId, completedScanSerial, MemberStructureState.FORMED,
                new RingFact(ringId, controllerKey));
    }

    private static MemberFact invalidIdentity(UUID coreId, long completedScanSerial) {
        return new MemberFact(coreId, completedScanSerial,
                MemberStructureState.FORMED_IDENTITY_INVALID, null);
    }

    private static ReconcileOutcome reconcile(MaterialResonanceSavedData data, Observation observation,
            long serverTick, DriftConfirmation previousDrift) {
        return MaterialResonanceReconciler.reconcile(data, observation, serverTick, previousDrift);
    }

    private static void assertAvailable(ReconcileOutcome outcome, UUID networkId, UUID ringId) {
        assertEquals(RuntimeAvailability.Kind.AVAILABLE, outcome.availability().kind());
        assertEquals(networkId, outcome.availability().networkId());
        assertEquals(ringId, outcome.availability().ringId());
        assertEquals("", outcome.availability().detail());
        assertEquals("", outcome.diagnosticCode());
        assertNull(outcome.nextDrift());
    }

    private static void assertPending(ReconcileOutcome outcome, UUID networkId, UUID ringId) {
        assertEquals(RuntimeAvailability.Kind.BOUND_RING_NOT_OBSERVED_PENDING,
                outcome.availability().kind());
        assertEquals(networkId, outcome.availability().networkId());
        assertEquals(ringId, outcome.availability().ringId());
        assertEquals("", outcome.availability().detail());
        assertEquals("", outcome.diagnosticCode());
    }

    private static void assertZeroWrite(MaterialResonanceSavedData data, ReconcileOutcome outcome) {
        assertFalse(outcome.changed());
        assertFalse(data.isDirty());
    }

    private static MaterialResonanceSavedData.NetworkSnapshot requireNetwork(
            MaterialResonanceSavedData data, UUID networkId) {
        MaterialResonanceSavedData.NetworkSnapshot network = data.network(networkId);
        assertNotNull(network, "network record must exist");
        return network;
    }

    private static CompoundTag uncompressedRoundTrip(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return NbtIo.read(input);
        }
    }

    private static MaterialResonanceSavedData reloaded(MaterialResonanceSavedData data) throws IOException {
        CompoundTag saved = data.save(new CompoundTag(), null);
        return MaterialResonanceSavedData.load(uncompressedRoundTrip(saved), null);
    }

    private static MaterialResonanceSavedData boundNetwork(Set<UUID> members, UUID root, UUID ringId) {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, members, root);
        data.bindRing(NETWORK_ID, ringId);
        return data;
    }

    /**
     * 用真实 NBT 形状预先写入环配置，再经真实 {@code load} 恢复，避免测试调用
     * {@code setRingResonance}；从而验证协调器只复用/保留既有配置而不写入或复制配置值。
     */
    private static MaterialResonanceSavedData configuredBoundNetwork(Set<UUID> members, UUID root,
            UUID ringId) throws IOException {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, members, root);
        data.bindRing(NETWORK_ID, ringId);
        CompoundTag saved = data.save(new CompoundTag(), null);
        ListTag rings = saved.getList("rings", Tag.TAG_COMPOUND);
        boolean found = false;
        for (int index = 0; index < rings.size(); index++) {
            CompoundTag ring = rings.getCompound(index);
            if (ringId.equals(ring.getUUID("id"))) {
                CompoundTag materials = new CompoundTag();
                CompoundTag material = new CompoundTag();
                ListTag slots = new ListTag();
                CompoundTag slot = new CompoundTag();
                slot.putString("trait", "focus");
                slot.putDouble("value", 0.25D);
                slot.putString("lock", "TYPE");
                slots.add(slot);
                material.put("slots", slots);
                materials.put(MATERIAL_IRON, material);
                ring.put("materials", materials);
                found = true;
                break;
            }
        }
        assertTrue(found, "ring record must exist before seeding config");
        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(
                uncompressedRoundTrip(saved), null);
        assertTrue(loaded.isWritable());
        return loaded;
    }

    // ---------------------------------------------------------------------
    // §9.2-1 / §9.2-2：新拓扑、root 排序、首次分批加载增长
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("新拓扑单环登记：真实 mutator、root 字典序最小、NBT 往返与重复观测零写")
    void newTopologySingleRingRegistersCompleteRecordAndRoundTrips() throws IOException {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        assertTrue(data.isWritable());
        data.setDirty(false);
        Observation observation = observed(
                formed(CORE_A, 3L, RING_1, KEY_A),
                unformed(CORE_B, 3L));

        ReconcileOutcome outcome = reconcile(data, observation, 0L, null);
        assertTrue(outcome.changed());
        assertTrue(data.isDirty());
        assertTrue(outcome.availability().kind() == RuntimeAvailability.Kind.AVAILABLE);
        UUID networkId = outcome.availability().networkId();
        assertNotNull(networkId);
        assertAvailable(outcome, networkId, RING_1);

        MaterialResonanceSavedData.NetworkSnapshot network = requireNetwork(data, networkId);
        assertEquals(Set.of(CORE_A, CORE_B), network.members());
        assertEquals(CORE_A, network.rootCoreId());
        assertEquals(RING_1, network.boundRingId());
        assertEquals(1L, network.creationOrdinal());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, network.status());
        assertEquals("", network.diagnostic());
        assertNull(network.archivedInto());
        assertTrue(network.research().isEmpty());

        MaterialResonanceSavedData.RingSnapshot ring = data.ring(RING_1);
        assertNotNull(ring);
        assertEquals(networkId, ring.boundNetworkId());
        assertEquals(2L, ring.bindOrdinal());
        assertEquals(RingResonance.empty(), ring.resonance());

        CompoundTag saved = data.save(new CompoundTag(), null);
        assertEquals(3L, saved.getLong("next_ordinal"));
        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(
                uncompressedRoundTrip(saved), null);
        assertTrue(loaded.isWritable());
        assertEquals(network, loaded.network(networkId));
        assertEquals(ring, loaded.ring(RING_1));
        assertEquals(3L, loaded.save(new CompoundTag(), null).getLong("next_ordinal"));

        loaded.setDirty(false);
        ReconcileOutcome repeat = reconcile(loaded, observation, 20L, null);
        assertZeroWrite(loaded, repeat);
        assertAvailable(repeat, networkId, RING_1);
        assertEquals(network, loaded.network(networkId));
        assertEquals(ring, loaded.ring(RING_1));
        assertEquals(3L, loaded.save(new CompoundTag(), null).getLong("next_ordinal"));
    }

    @Test
    @DisplayName("新拓扑 root 取 UUID.toString 字典序最小，不按 UUID 有符号自然序")
    void newTopologyRootUsesUuidToStringOrdering() {
        UUID high = UUID.fromString("f0000000-0000-0000-0000-000000000001");
        UUID low = UUID.fromString("10000000-0000-0000-0000-000000000002");
        assertTrue(high.toString().compareTo(low.toString()) > 0);

        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        ReconcileOutcome outcome = reconcile(data,
                observed(formed(high, 1L, RING_1, KEY_A), unformed(low, 1L)), 0L, null);
        assertTrue(outcome.changed());
        UUID networkId = outcome.availability().networkId();
        assertNotNull(networkId);
        assertAvailable(outcome, networkId, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot network = requireNetwork(data, networkId);
        assertEquals(Set.of(high, low), network.members());
        assertEquals(low, network.rootCoreId());
    }

    @Test
    @DisplayName("A1 首次分批加载：B 先登记后严格超集增长保留 root、绑定与映射，NBT 往返成员完整")
    void firstBatchLoadGrowsMembersAndPreservesOriginalRoot() throws IOException {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.setDirty(false);
        ReconcileOutcome register = reconcile(data,
                observed(formed(CORE_B, 1L, RING_1, KEY_A)), 0L, null);
        assertTrue(register.changed());
        assertTrue(data.isDirty());
        UUID networkId = register.availability().networkId();
        assertNotNull(networkId);
        assertAvailable(register, networkId, RING_1);

        MaterialResonanceSavedData.NetworkSnapshot before = requireNetwork(data, networkId);
        assertEquals(Set.of(CORE_B), before.members());
        assertEquals(CORE_B, before.rootCoreId());
        MaterialResonanceSavedData.RingSnapshot ringBefore = data.ring(RING_1);
        assertNotNull(ringBefore);
        assertEquals(2L, ringBefore.bindOrdinal());
        assertEquals(3L, data.save(new CompoundTag(), null).getLong("next_ordinal"));

        data.setDirty(false);
        Observation grown = observed(
                formed(CORE_B, 2L, RING_1, KEY_A),
                unformed(CORE_A, 2L));
        ReconcileOutcome growth = reconcile(data, grown, 5L, null);
        assertTrue(growth.changed());
        assertTrue(data.isDirty());
        assertAvailable(growth, networkId, RING_1);

        MaterialResonanceSavedData.NetworkSnapshot after = requireNetwork(data, networkId);
        assertEquals(Set.of(CORE_A, CORE_B), after.members());
        // 新成员 CORE_A 的 UUID.toString 更小，但 root 必须保留首次登记原值。
        assertEquals(CORE_B, after.rootCoreId());
        assertEquals(RING_1, after.boundRingId());
        assertEquals(before.creationOrdinal(), after.creationOrdinal());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, after.status());
        assertEquals("", after.diagnostic());
        assertTrue(after.research().isEmpty());
        assertEquals(ringBefore, data.ring(RING_1));
        assertEquals(3L, data.save(new CompoundTag(), null).getLong("next_ordinal"));

        MaterialResonanceSavedData loaded = reloaded(data);
        assertEquals(after, loaded.network(networkId));
        assertEquals(ringBefore, loaded.ring(RING_1));
        assertEquals(Set.of(CORE_A, CORE_B), loaded.network(networkId).members());
        assertEquals(CORE_B, loaded.network(networkId).rootCoreId());
        assertEquals(3L, loaded.save(new CompoundTag(), null).getLong("next_ordinal"));

        loaded.setDirty(false);
        ReconcileOutcome repeat = reconcile(loaded, grown, 25L, null);
        assertZeroWrite(loaded, repeat);
        assertAvailable(repeat, networkId, RING_1);
        assertEquals(after, loaded.network(networkId));
        assertEquals(ringBefore, loaded.ring(RING_1));
    }

    // ---------------------------------------------------------------------
    // §9.2-3：重启子集零写与精确恢复
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("A2 重启子集与重叠观测零写保留记录，精确观测零写恢复可用")
    void restartSubsetAndOverlapObservationsStayZeroWriteUntilExactRecovery() throws IOException {
        MaterialResonanceSavedData data = configuredBoundNetwork(Set.of(CORE_A, CORE_B), CORE_A, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot originalNetwork = requireNetwork(data, NETWORK_ID);
        MaterialResonanceSavedData.RingSnapshot originalRing = data.ring(RING_1);
        assertNotNull(originalRing);
        assertEquals(CONFIGURED_RESONANCE, originalRing.resonance());
        CompoundTag originalTag = data.save(new CompoundTag(), null);
        data.setDirty(false);

        DriftConfirmation staleDrift = new DriftConfirmation(NETWORK_ID, RING_1, 1L,
                Map.of(CORE_A, 4L, CORE_B, 4L), 1);
        for (Observation subset : List.of(observed(unformed(CORE_A, 4L)), observed(unformed(CORE_B, 4L)))) {
            data.setDirty(false);
            ReconcileOutcome outcome = reconcile(data, subset, 25L, staleDrift);
            assertZeroWrite(data, outcome);
            assertEquals(RuntimeAvailability.Kind.MEMBER_SNAPSHOT_NOT_CONFIRMED,
                    outcome.availability().kind());
            assertEquals(NETWORK_ID, outcome.availability().networkId());
            assertNull(outcome.availability().ringId());
            assertEquals("SUBSET", outcome.diagnosticCode());
            assertNull(outcome.nextDrift());
            assertEquals(originalNetwork, data.network(NETWORK_ID));
            assertEquals(originalRing, data.ring(RING_1));
            assertEquals(originalTag, data.save(new CompoundTag(), null));
        }

        data.setDirty(false);
        ReconcileOutcome overlap = reconcile(data,
                observed(unformed(CORE_B, 4L), unformed(CORE_C, 4L)), 30L, staleDrift);
        assertZeroWrite(data, overlap);
        assertEquals(RuntimeAvailability.Kind.MEMBER_SNAPSHOT_NOT_CONFIRMED,
                overlap.availability().kind());
        assertEquals("OVERLAP", overlap.diagnosticCode());
        assertNull(overlap.nextDrift());
        assertEquals(originalTag, data.save(new CompoundTag(), null));

        data.setDirty(false);
        Observation exact = observed(
                formed(CORE_A, 5L, RING_1, KEY_A),
                unformed(CORE_B, 5L));
        ReconcileOutcome recovery = reconcile(data, exact, 40L, null);
        assertZeroWrite(data, recovery);
        assertAvailable(recovery, NETWORK_ID, RING_1);
        assertEquals(originalNetwork, data.network(NETWORK_ID));
        assertEquals(originalRing, data.ring(RING_1));
        assertEquals(originalTag, data.save(new CompoundTag(), null));
    }

    // ---------------------------------------------------------------------
    // §9.2-4：成员增长清零确认、不计合格；多条记录触碰冲突
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("G1 增长当次清空确认且不计合格，后续精确观测重新计数并可确认解绑")
    void memberGrowthResetsConfirmationAndDoesNotCountAsFirstQualification() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A, CORE_B), CORE_A, RING_1);
        MaterialResonanceSavedData.RingSnapshot ringBefore = data.ring(RING_1);
        assertNotNull(ringBefore);
        data.setDirty(false);

        Observation beforeGrowth = observed(unformed(CORE_A, 5L), unformed(CORE_B, 5L));
        ReconcileOutcome first = reconcile(data, beforeGrowth, 0L, null);
        assertZeroWrite(data, first);
        assertPending(first, NETWORK_ID, RING_1);
        DriftConfirmation initialDrift = first.nextDrift();
        assertNotNull(initialDrift);
        assertEquals(NETWORK_ID, initialDrift.networkId());
        assertEquals(RING_1, initialDrift.ringId());
        assertEquals(0L, initialDrift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 5L, CORE_B, 5L), initialDrift.firstScanSerials());
        assertEquals(1, initialDrift.count());

        data.setDirty(false);
        Observation growth = observed(
                unformed(CORE_A, 9L), unformed(CORE_B, 9L), unformed(CORE_C, 9L));
        ReconcileOutcome grown = reconcile(data, growth, 25L, initialDrift);
        assertTrue(grown.changed());
        assertTrue(data.isDirty());
        assertPending(grown, NETWORK_ID, RING_1);
        // 增长当次清空确认状态，不启动新的第一次，也不因序列推进而解绑。
        assertNull(grown.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot afterGrowth = requireNetwork(data, NETWORK_ID);
        assertEquals(Set.of(CORE_A, CORE_B, CORE_C), afterGrowth.members());
        assertEquals(CORE_A, afterGrowth.rootCoreId());
        assertEquals(RING_1, afterGrowth.boundRingId());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, afterGrowth.status());
        assertEquals("", afterGrowth.diagnostic());
        assertEquals(ringBefore, data.ring(RING_1));

        data.setDirty(false);
        Observation exactAfterGrowth = observed(
                unformed(CORE_A, 10L), unformed(CORE_B, 10L), unformed(CORE_C, 10L));
        ReconcileOutcome recount = reconcile(data, exactAfterGrowth, 30L, grown.nextDrift());
        assertZeroWrite(data, recount);
        assertPending(recount, NETWORK_ID, RING_1);
        DriftConfirmation secondDrift = recount.nextDrift();
        assertNotNull(secondDrift);
        assertEquals(NETWORK_ID, secondDrift.networkId());
        assertEquals(RING_1, secondDrift.ringId());
        assertEquals(30L, secondDrift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 10L, CORE_B, 10L, CORE_C, 10L),
                secondDrift.firstScanSerials());
        assertEquals(1, secondDrift.count());

        data.setDirty(false);
        Observation rescanned = observed(
                unformed(CORE_A, 11L), unformed(CORE_B, 11L), unformed(CORE_C, 11L));
        ReconcileOutcome confirmed = reconcile(data, rescanned, 50L, secondDrift);
        assertTrue(confirmed.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, confirmed.availability().kind());
        assertEquals(NETWORK_ID, confirmed.availability().networkId());
        assertNull(confirmed.availability().ringId());
        assertEquals("", confirmed.diagnosticCode());
        assertNull(confirmed.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot finalNetwork = requireNetwork(data, NETWORK_ID);
        assertNull(finalNetwork.boundRingId());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, finalNetwork.status());
        assertEquals("", finalNetwork.diagnostic());
        assertTrue(finalNetwork.research().isEmpty());
        MaterialResonanceSavedData.RingSnapshot ringAfter = data.ring(RING_1);
        assertNotNull(ringAfter);
        assertNull(ringAfter.boundNetworkId());
        assertEquals(ringBefore.resonance(), ringAfter.resonance());
        assertEquals(ringBefore.bindOrdinal(), ringAfter.bindOrdinal());
    }

    @Test
    @DisplayName("G1 增长与另一活动记录相交：零写 AMBIGUOUS_PERSISTENCE，不合并")
    void memberGrowthConflictingWithAnotherActiveRecordStaysZeroWrite() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A, CORE_B), CORE_A);
        data.bindRing(NETWORK_ID, RING_1);
        data.createNetwork(OTHER_NETWORK_ID, Set.of(CORE_C), CORE_C);
        MaterialResonanceSavedData.NetworkSnapshot beforeA = requireNetwork(data, NETWORK_ID);
        MaterialResonanceSavedData.NetworkSnapshot beforeB = requireNetwork(data, OTHER_NETWORK_ID);
        MaterialResonanceSavedData.RingSnapshot ringBefore = data.ring(RING_1);
        CompoundTag beforeTag = data.save(new CompoundTag(), null);
        data.setDirty(false);

        ReconcileOutcome outcome = reconcile(data,
                observed(unformed(CORE_A, 3L), unformed(CORE_B, 3L), unformed(CORE_C, 3L)),
                25L, new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                        Map.of(CORE_A, 2L, CORE_B, 2L), 1));
        assertZeroWrite(data, outcome);
        assertEquals(RuntimeAvailability.Kind.AMBIGUOUS_PERSISTENCE, outcome.availability().kind());
        assertNull(outcome.availability().networkId());
        assertNull(outcome.availability().ringId());
        assertEquals("touching=2", outcome.availability().detail());
        assertEquals("", outcome.diagnosticCode());
        assertNull(outcome.nextDrift());
        assertEquals(beforeA, data.network(NETWORK_ID));
        assertEquals(beforeB, data.network(OTHER_NETWORK_ID));
        assertEquals(ringBefore, data.ring(RING_1));
        assertEquals(beforeTag, data.save(new CompoundTag(), null));
        assertTrue(beforeA.research().isEmpty());
        assertTrue(beforeB.research().isEmpty());
    }

    // ---------------------------------------------------------------------
    // §9.2-5：历史环 + 额外环
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("B1 历史绑定环优先保留：额外环不改写不建配置，自有诊断可恢复为 VALID")
    void historicalBoundRingWinsOverExtraRingAndOwnedDiagnosticRestores() throws IOException {
        MaterialResonanceSavedData data = configuredBoundNetwork(Set.of(CORE_A, CORE_B), CORE_A, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot originalNetwork = requireNetwork(data, NETWORK_ID);
        MaterialResonanceSavedData.RingSnapshot originalRing = data.ring(RING_1);
        assertNotNull(originalRing);
        assertEquals(CONFIGURED_RESONANCE, originalRing.resonance());
        CompoundTag originalTag = data.save(new CompoundTag(), null);
        data.setDirty(false);

        Observation bothRings = observed(
                formed(CORE_A, 2L, RING_1, KEY_A),
                formed(CORE_B, 2L, RING_2, KEY_B));
        ReconcileOutcome kept = reconcile(data, bothRings, 10L, null);
        assertZeroWrite(data, kept);
        assertAvailable(kept, NETWORK_ID, RING_1);
        assertEquals(originalNetwork, data.network(NETWORK_ID));
        assertEquals(originalRing, data.ring(RING_1));
        assertNull(data.ring(RING_2));
        assertEquals(originalTag, data.save(new CompoundTag(), null));

        data.setNetworkStatus(NETWORK_ID, MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS);
        data.setDirty(false);
        ReconcileOutcome restored = reconcile(data, bothRings, 30L, null);
        assertTrue(restored.changed());
        assertTrue(data.isDirty());
        assertAvailable(restored, NETWORK_ID, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot repaired = requireNetwork(data, NETWORK_ID);
        assertEquals(originalNetwork, repaired);
        assertEquals(RING_1, repaired.boundRingId());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, repaired.status());
        assertEquals("", repaired.diagnostic());
        assertEquals(originalRing, data.ring(RING_1));
        assertNull(data.ring(RING_2));
        assertTrue(repaired.research().isEmpty());

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, bothRings, 50L, null);
        assertZeroWrite(data, repeat);
        assertAvailable(repeat, NETWORK_ID, RING_1);
        assertEquals(originalRing, data.ring(RING_1));
        assertNull(data.ring(RING_2));
    }

    // ---------------------------------------------------------------------
    // §9.2-6：无历史多环
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("C1 无历史多环：首次写 AMBIGUOUS 一次、重复零写、单环恢复 VALID 并绑定")
    void noHistoryMultipleRingsBecomesAmbiguousOnceAndSingleRingRecovers() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A, CORE_B), CORE_A);
        data.setDirty(false);

        Observation twoRings = observed(
                formed(CORE_A, 1L, RING_1, KEY_A),
                formed(CORE_B, 1L, RING_2, KEY_B));
        ReconcileOutcome first = reconcile(data, twoRings, 5L, null);
        assertTrue(first.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.MULTIPLE_RINGS, first.availability().kind());
        assertEquals(NETWORK_ID, first.availability().networkId());
        assertNull(first.availability().ringId());
        assertEquals(MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS, first.diagnosticCode());
        assertNull(first.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot ambiguous = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS, ambiguous.status());
        assertEquals(MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS, ambiguous.diagnostic());
        assertNull(ambiguous.boundRingId());
        assertNull(data.ring(RING_1));
        assertNull(data.ring(RING_2));

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, twoRings, 25L, null);
        assertZeroWrite(data, repeat);
        assertEquals(RuntimeAvailability.Kind.MULTIPLE_RINGS, repeat.availability().kind());
        assertEquals(MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS, repeat.diagnosticCode());
        assertEquals(ambiguous, data.network(NETWORK_ID));

        data.setDirty(false);
        Observation singleRing = observed(
                formed(CORE_A, 2L, RING_1, KEY_A),
                unformed(CORE_B, 2L));
        ReconcileOutcome recovered = reconcile(data, singleRing, 45L, null);
        assertTrue(recovered.changed());
        assertTrue(data.isDirty());
        assertAvailable(recovered, NETWORK_ID, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot valid = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, valid.status());
        assertEquals("", valid.diagnostic());
        assertEquals(RING_1, valid.boundRingId());
        assertEquals(Set.of(CORE_A, CORE_B), valid.members());
        assertEquals(CORE_A, valid.rootCoreId());
        assertTrue(valid.research().isEmpty());
        MaterialResonanceSavedData.RingSnapshot ring = data.ring(RING_1);
        assertNotNull(ring);
        assertEquals(NETWORK_ID, ring.boundNetworkId());
        assertEquals(2L, ring.bindOrdinal());
        assertEquals(RingResonance.empty(), ring.resonance());
        assertNull(data.ring(RING_2));
    }

    @Test
    @DisplayName("R5 新拓扑无记录：多环或零环均零写不登记")
    void newTopologyWithoutHistoryRegistersNothingForMultipleOrZeroRings() {
        MaterialResonanceSavedData multiple = MaterialResonanceSavedData.create();
        multiple.setDirty(false);
        ReconcileOutcome multiOutcome = reconcile(multiple,
                observed(formed(CORE_A, 1L, RING_1, KEY_A), formed(CORE_B, 1L, RING_2, KEY_B)),
                0L, null);
        assertZeroWrite(multiple, multiOutcome);
        assertEquals(RuntimeAvailability.Kind.MULTIPLE_RINGS, multiOutcome.availability().kind());
        assertNull(multiOutcome.availability().networkId());
        assertNull(multiOutcome.availability().ringId());
        assertEquals(MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS, multiOutcome.diagnosticCode());
        assertNull(multiOutcome.nextDrift());
        assertTrue(multiple.networks().isEmpty());
        assertTrue(multiple.rings().isEmpty());

        MaterialResonanceSavedData empty = MaterialResonanceSavedData.create();
        empty.setDirty(false);
        ReconcileOutcome emptyOutcome = reconcile(empty, observed(unformed(CORE_A, 1L)), 0L, null);
        assertZeroWrite(empty, emptyOutcome);
        assertEquals(RuntimeAvailability.Kind.NO_RING, emptyOutcome.availability().kind());
        assertNull(emptyOutcome.availability().networkId());
        assertNull(emptyOutcome.availability().ringId());
        assertEquals("", emptyOutcome.diagnosticCode());
        assertNull(emptyOutcome.nextDrift());
        assertTrue(empty.networks().isEmpty());
        assertTrue(empty.rings().isEmpty());
    }

    // ---------------------------------------------------------------------
    // §9.2-7：连续确认、扫描序号新鲜性、loaded but non-ticking、同 RingId 恢复
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("D1/D3 phase=19 同缓存不解绑：短间隔/序号未推进保持首次确认，严格推进后解绑并复用同 RingId 配置")
    void phase19SameCacheScanSerialGateHoldsBindingThenSameRingRecoveryReusesConfig() throws IOException {
        MaterialResonanceSavedData data = configuredBoundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        MaterialResonanceSavedData.RingSnapshot ringBefore = data.ring(RING_1);
        assertNotNull(ringBefore);
        assertEquals(CONFIGURED_RESONANCE, ringBefore.resonance());
        assertEquals(2L, ringBefore.bindOrdinal());
        assertEquals(3L, data.save(new CompoundTag(), null).getLong("next_ordinal"));
        data.setDirty(false);

        Observation staleScan = observed(unformed(CORE_A, 5L));
        ReconcileOutcome first = reconcile(data, staleScan, 0L, null);
        assertZeroWrite(data, first);
        assertPending(first, NETWORK_ID, RING_1);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);
        assertEquals(NETWORK_ID, drift.networkId());
        assertEquals(RING_1, drift.ringId());
        assertEquals(0L, drift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 5L), drift.firstScanSerials());
        assertEquals(1, drift.count());

        for (long tick : new long[] {5L, 10L, 19L}) {
            data.setDirty(false);
            ReconcileOutcome held = reconcile(data, staleScan, tick, drift);
            assertZeroWrite(data, held);
            assertPending(held, NETWORK_ID, RING_1);
            assertEquals(drift, held.nextDrift());
            assertEquals(0L, held.nextDrift().firstQualifiedTick());
            assertEquals(Map.of(CORE_A, 5L), held.nextDrift().firstScanSerials());
        }

        // phase=19：间隔达到 20 server tick，但第二次观测仍读取首轮同一份扫描缓存（serial 未推进）。
        data.setDirty(false);
        ReconcileOutcome sameCache = reconcile(data, staleScan, 20L, drift);
        assertZeroWrite(data, sameCache);
        assertPending(sameCache, NETWORK_ID, RING_1);
        assertEquals(drift, sameCache.nextDrift());
        assertEquals(0L, sameCache.nextDrift().firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 5L), sameCache.nextDrift().firstScanSerials());
        assertEquals(RING_1, requireNetwork(data, NETWORK_ID).boundRingId());
        assertEquals(NETWORK_ID, data.ring(RING_1).boundNetworkId());

        data.setDirty(false);
        ReconcileOutcome second = reconcile(data, observed(unformed(CORE_A, 6L)), 21L, drift);
        assertTrue(second.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, second.availability().kind());
        assertEquals(NETWORK_ID, second.availability().networkId());
        assertNull(second.availability().ringId());
        assertEquals("", second.diagnosticCode());
        assertNull(second.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot unbound = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, unbound.status());
        assertNull(unbound.boundRingId());
        assertEquals(Set.of(CORE_A), unbound.members());
        MaterialResonanceSavedData.RingSnapshot retainedRing = data.ring(RING_1);
        assertNotNull(retainedRing);
        assertNull(retainedRing.boundNetworkId());
        assertEquals(2L, retainedRing.bindOrdinal());
        assertEquals(CONFIGURED_RESONANCE, retainedRing.resonance());
        assertEquals(3L, data.save(new CompoundTag(), null).getLong("next_ordinal"));

        MaterialResonanceSavedData loaded = reloaded(data);
        assertNull(loaded.network(NETWORK_ID).boundRingId());
        assertEquals(retainedRing, loaded.ring(RING_1));

        loaded.setDirty(false);
        Observation sameRingBack = observed(formed(CORE_A, 7L, RING_1, KEY_A));
        ReconcileOutcome resumed = reconcile(loaded, sameRingBack, 41L, null);
        assertTrue(resumed.changed());
        assertTrue(loaded.isDirty());
        assertAvailable(resumed, NETWORK_ID, RING_1);
        assertEquals(RING_1, loaded.network(NETWORK_ID).boundRingId());
        MaterialResonanceSavedData.RingSnapshot reused = loaded.ring(RING_1);
        assertNotNull(reused);
        assertEquals(NETWORK_ID, reused.boundNetworkId());
        assertEquals(2L, reused.bindOrdinal());
        assertEquals(CONFIGURED_RESONANCE, reused.resonance());
        assertEquals(3L, loaded.save(new CompoundTag(), null).getLong("next_ordinal"));
        assertTrue(loaded.network(NETWORK_ID).research().isEmpty());

        loaded.setDirty(false);
        ReconcileOutcome repeat = reconcile(loaded, sameRingBack, 61L, null);
        assertZeroWrite(loaded, repeat);
        assertAvailable(repeat, NETWORK_ID, RING_1);
        assertEquals(reused, loaded.ring(RING_1));
    }

    @Test
    @DisplayName("部分成员 completedScanSerial 推进保持首次确认原值，全部严格推进才解绑")
    void partialMemberScanSerialAdvanceKeepsFirstConfirmation() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A, CORE_B), CORE_A, RING_1);
        data.setDirty(false);

        ReconcileOutcome first = reconcile(data,
                observed(unformed(CORE_A, 7L), unformed(CORE_B, 9L)), 10L, null);
        assertZeroWrite(data, first);
        assertPending(first, NETWORK_ID, RING_1);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);
        assertEquals(10L, drift.firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 7L, CORE_B, 9L), drift.firstScanSerials());

        data.setDirty(false);
        ReconcileOutcome partial = reconcile(data,
                observed(unformed(CORE_A, 8L), unformed(CORE_B, 9L)), 30L, drift);
        assertZeroWrite(data, partial);
        assertPending(partial, NETWORK_ID, RING_1);
        assertEquals(drift, partial.nextDrift());
        assertEquals(10L, partial.nextDrift().firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 7L, CORE_B, 9L), partial.nextDrift().firstScanSerials());
        assertEquals(RING_1, requireNetwork(data, NETWORK_ID).boundRingId());

        data.setDirty(false);
        ReconcileOutcome confirmed = reconcile(data,
                observed(unformed(CORE_A, 9L), unformed(CORE_B, 10L)), 35L, drift);
        assertTrue(confirmed.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, confirmed.availability().kind());
        assertNull(confirmed.nextDrift());
        assertNull(requireNetwork(data, NETWORK_ID).boundRingId());
        MaterialResonanceSavedData.RingSnapshot ring = data.ring(RING_1);
        assertNotNull(ring);
        assertNull(ring.boundNetworkId());
        assertEquals(2L, ring.bindOrdinal());
    }

    @Test
    @DisplayName("D4 loaded but non-ticking 与结构不确定观测：清空确认、零写、不计解绑")
    void loadedButNonTickingAndUncertainObservationsClearConfirmationWithoutWrite() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        data.setDirty(false);

        ReconcileOutcome first = reconcile(data, observed(unformed(CORE_A, 5L)), 0L, null);
        assertZeroWrite(data, first);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);

        data.setDirty(false);
        ReconcileOutcome nonTicking = reconcile(data, Observation.incomplete("MEMBER_NOT_TICKING"),
                25L, drift);
        assertZeroWrite(data, nonTicking);
        assertEquals(RuntimeAvailability.Kind.INCOMPLETE_OBSERVATION,
                nonTicking.availability().kind());
        assertNull(nonTicking.availability().networkId());
        assertNull(nonTicking.availability().ringId());
        assertEquals("MEMBER_NOT_TICKING", nonTicking.availability().detail());
        assertEquals("MEMBER_NOT_TICKING", nonTicking.diagnosticCode());
        assertNull(nonTicking.nextDrift());
        assertEquals(RING_1, requireNetwork(data, NETWORK_ID).boundRingId());
        assertEquals(NETWORK_ID, data.ring(RING_1).boundNetworkId());

        data.setDirty(false);
        ReconcileOutcome restarted = reconcile(data, observed(unformed(CORE_A, 5L)), 26L,
                nonTicking.nextDrift());
        assertZeroWrite(data, restarted);
        assertPending(restarted, NETWORK_ID, RING_1);
        assertNotNull(restarted.nextDrift());
        assertEquals(26L, restarted.nextDrift().firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 5L), restarted.nextDrift().firstScanSerials());
        assertEquals(1, restarted.nextDrift().count());

        for (String detail : List.of("CONTROLLER_NOT_TICKING", "CONTROLLER_CHUNK_UNLOADED",
                "STRUCTURE_UNCERTAIN", "SPHERE_UNCERTAIN", "NODE_NOT_READY")) {
            data.setDirty(false);
            ReconcileOutcome incomplete = reconcile(data, Observation.incomplete(detail), 50L,
                    restarted.nextDrift());
            assertZeroWrite(data, incomplete);
            assertEquals(RuntimeAvailability.Kind.INCOMPLETE_OBSERVATION,
                    incomplete.availability().kind());
            assertEquals(detail, incomplete.availability().detail());
            assertNull(incomplete.nextDrift());
            assertEquals(RING_1, requireNetwork(data, NETWORK_ID).boundRingId());
        }

        // R0 不访问 SavedData：data 可为 null，仍清确认零写。
        ReconcileOutcome withoutData = reconcile(null, Observation.incomplete("MEMBER_NOT_TICKING"),
                60L, drift);
        assertEquals(RuntimeAvailability.Kind.INCOMPLETE_OBSERVATION,
                withoutData.availability().kind());
        assertFalse(withoutData.changed());
        assertNull(withoutData.nextDrift());
    }

    @Test
    @DisplayName("历史绑定环重现按 B1 保留绑定并清空待确认状态")
    void boundRingReappearanceClearsPendingConfirmationWithoutWrite() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        data.setDirty(false);
        ReconcileOutcome first = reconcile(data, observed(unformed(CORE_A, 5L)), 0L, null);
        assertZeroWrite(data, first);
        assertPending(first, NETWORK_ID, RING_1);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);

        data.setDirty(false);
        ReconcileOutcome reappeared = reconcile(data, observed(formed(CORE_A, 9L, RING_1, KEY_A)),
                25L, drift);
        assertZeroWrite(data, reappeared);
        assertAvailable(reappeared, NETWORK_ID, RING_1);
        assertNull(reappeared.nextDrift());
        assertEquals(RING_1, requireNetwork(data, NETWORK_ID).boundRingId());
        assertEquals(NETWORK_ID, data.ring(RING_1).boundNetworkId());
    }

    @Test
    @DisplayName("待确认记录身份/绑定改变时重置为新第一次，不沿用旧首次数值")
    void confirmationRestartsWhenDriftRecordIdentityOrBindingChanges() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        data.setDirty(false);
        DriftConfirmation foreignNetwork = new DriftConfirmation(OTHER_NETWORK_ID, RING_1, 0L,
                Map.of(CORE_A, 1L), 1);
        ReconcileOutcome resetNetwork = reconcile(data, observed(unformed(CORE_A, 9L)), 30L,
                foreignNetwork);
        assertZeroWrite(data, resetNetwork);
        assertPending(resetNetwork, NETWORK_ID, RING_1);
        assertNotNull(resetNetwork.nextDrift());
        assertEquals(NETWORK_ID, resetNetwork.nextDrift().networkId());
        assertEquals(RING_1, resetNetwork.nextDrift().ringId());
        assertEquals(30L, resetNetwork.nextDrift().firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 9L), resetNetwork.nextDrift().firstScanSerials());
        assertEquals(1, resetNetwork.nextDrift().count());

        data.setDirty(false);
        DriftConfirmation wrongRing = new DriftConfirmation(NETWORK_ID, RING_2, 0L,
                Map.of(CORE_A, 1L), 1);
        ReconcileOutcome resetRing = reconcile(data, observed(unformed(CORE_A, 9L)), 31L,
                wrongRing);
        assertZeroWrite(data, resetRing);
        assertPending(resetRing, NETWORK_ID, RING_1);
        assertNotNull(resetRing.nextDrift());
        assertEquals(RING_1, resetRing.nextDrift().ringId());
        assertEquals(31L, resetRing.nextDrift().firstQualifiedTick());
        assertEquals(Map.of(CORE_A, 9L), resetRing.nextDrift().firstScanSerials());
    }

    @Test
    @DisplayName("B7 B2 期间自有诊断保留待重评且仍可计数，第二次确认解绑后恢复 VALID")
    void boundRingAbsenceKeepsOwnedDiagnosticWhilePendingAndRestoresAfterUnbind() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        data.setNetworkStatus(NETWORK_ID, MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS);
        MaterialResonanceSavedData.NetworkSnapshot before = requireNetwork(data, NETWORK_ID);
        data.setDirty(false);

        ReconcileOutcome first = reconcile(data, observed(unformed(CORE_A, 5L)), 0L, null);
        assertZeroWrite(data, first);
        assertPending(first, NETWORK_ID, RING_1);
        assertEquals(before, data.network(NETWORK_ID));
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);
        assertEquals(1, drift.count());

        data.setDirty(false);
        ReconcileOutcome confirmed = reconcile(data, observed(unformed(CORE_A, 6L)), 20L, drift);
        assertTrue(confirmed.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, confirmed.availability().kind());
        assertNull(confirmed.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot after = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, after.status());
        assertEquals("", after.diagnostic());
        assertNull(after.boundRingId());
        MaterialResonanceSavedData.RingSnapshot ring = data.ring(RING_1);
        assertNotNull(ring);
        assertNull(ring.boundNetworkId());
        assertEquals(2L, ring.bindOrdinal());
    }

    // ---------------------------------------------------------------------
    // §9.2-8 / §9.2-9：局部异常、归属冲突、他域诊断与 raw
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("R1 CoreId 缺失：不访问数据、零写、清确认并返回 MISSING_CORE_ID")
    void missingCoreIdObservationStaysZeroWriteWithoutTouchingData() {
        MaterialResonanceSavedData data = boundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        CompoundTag before = data.save(new CompoundTag(), null);
        data.setDirty(false);
        DriftConfirmation drift = new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                Map.of(CORE_A, 1L), 1);

        ReconcileOutcome outcome = reconcile(data, Observation.missingIdentity(), 25L, drift);
        assertFalse(outcome.changed());
        assertFalse(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, outcome.availability().kind());
        assertNull(outcome.availability().networkId());
        assertNull(outcome.availability().ringId());
        assertEquals("MISSING_CORE_ID", outcome.availability().detail());
        assertEquals("MISSING_CORE_ID", outcome.diagnosticCode());
        assertNull(outcome.nextDrift());
        assertEquals(before, data.save(new CompoundTag(), null));

        ReconcileOutcome withoutData = reconcile(null, Observation.missingIdentity(), 25L, drift);
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, withoutData.availability().kind());
        assertEquals("MISSING_CORE_ID", withoutData.availability().detail());
        assertFalse(withoutData.changed());
        assertNull(withoutData.nextDrift());
    }

    @Test
    @DisplayName("E1 重复 CoreId：写 CONFLICT 自有诊断一次、重复零写，异常消失后恢复 VALID")
    void duplicateCoreIdWritesConflictDiagnosticOnceAndRecovers() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.setDirty(false);
        DriftConfirmation drift = new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                Map.of(CORE_A, 1L), 1);

        Observation duplicate = observed(
                formed(CORE_A, 2L, RING_1, KEY_A),
                unformed(CORE_A, 2L));
        ReconcileOutcome first = reconcile(data, duplicate, 25L, drift);
        assertTrue(first.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, first.availability().kind());
        assertEquals(NETWORK_ID, first.availability().networkId());
        assertEquals("DUPLICATE_CORE_ID", first.availability().detail());
        assertEquals("DUPLICATE_CORE_ID", first.diagnosticCode());
        assertNull(first.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot conflicted = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.CONFLICT, conflicted.status());
        assertEquals(MaterialResonanceReconciler.DIAG_DUPLICATE_CORE_ID, conflicted.diagnostic());
        assertNull(conflicted.boundRingId());

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, duplicate, 50L, null);
        assertZeroWrite(data, repeat);
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, repeat.availability().kind());
        assertEquals("DUPLICATE_CORE_ID", repeat.availability().detail());
        assertEquals(conflicted, data.network(NETWORK_ID));

        data.setDirty(false);
        ReconcileOutcome recovered = reconcile(data, observed(unformed(CORE_A, 4L)), 75L, null);
        assertTrue(recovered.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, recovered.availability().kind());
        assertEquals(NETWORK_ID, recovered.availability().networkId());
        assertEquals("", recovered.diagnosticCode());
        MaterialResonanceSavedData.NetworkSnapshot valid = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, valid.status());
        assertEquals("", valid.diagnostic());
        assertEquals(Set.of(CORE_A), valid.members());
        assertEquals(CORE_A, valid.rootCoreId());
        assertTrue(valid.research().isEmpty());
        assertTrue(data.rings().isEmpty());
    }

    @Test
    @DisplayName("E1 环身份无效：写 AMBIGUOUS(ws01:ring_id_invalid) 一次、重复零写、异常消失恢复")
    void ringIdentityInvalidWritesAmbiguousDiagnosticOnceAndRecovers() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.setDirty(false);
        DriftConfirmation drift = new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                Map.of(CORE_A, 1L), 1);
        Observation invalid = observed(invalidIdentity(CORE_A, 2L));

        ReconcileOutcome first = reconcile(data, invalid, 25L, drift);
        assertTrue(first.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, first.availability().kind());
        assertEquals(NETWORK_ID, first.availability().networkId());
        assertEquals("RING_ID_INVALID", first.availability().detail());
        assertEquals("RING_ID_INVALID", first.diagnosticCode());
        assertNull(first.nextDrift());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                requireNetwork(data, NETWORK_ID).status());
        assertEquals(MaterialResonanceReconciler.DIAG_RING_ID_INVALID,
                requireNetwork(data, NETWORK_ID).diagnostic());
        assertTrue(data.rings().isEmpty());

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, invalid, 50L, null);
        assertZeroWrite(data, repeat);
        assertEquals("RING_ID_INVALID", repeat.availability().detail());

        data.setDirty(false);
        ReconcileOutcome recovered = reconcile(data, observed(unformed(CORE_A, 3L)), 75L, null);
        assertTrue(recovered.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, recovered.availability().kind());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID,
                requireNetwork(data, NETWORK_ID).status());
        assertEquals("", requireNetwork(data, NETWORK_ID).diagnostic());
        assertTrue(data.rings().isEmpty());
    }

    @Test
    @DisplayName("R3 局部异常优先级：重复 CoreId > 环身份无效 > 重复 RingId，诊断切换仅写一次")
    void localAnomalyPriorityAndDiagnosticSwitchWriteOnce() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A, CORE_B, CORE_C), CORE_A);
        data.setDirty(false);

        // 环身份无效与重复 RingId 同时存在时，优先环身份无效。
        ReconcileOutcome invalidFirst = reconcile(data, observed(
                formed(CORE_A, 1L, RING_1, KEY_A),
                formed(CORE_B, 1L, RING_1, KEY_B),
                invalidIdentity(CORE_C, 1L)), 25L, null);
        assertTrue(invalidFirst.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, invalidFirst.availability().kind());
        assertEquals("RING_ID_INVALID", invalidFirst.availability().detail());
        assertEquals("RING_ID_INVALID", invalidFirst.diagnosticCode());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                requireNetwork(data, NETWORK_ID).status());
        assertEquals(MaterialResonanceReconciler.DIAG_RING_ID_INVALID,
                requireNetwork(data, NETWORK_ID).diagnostic());

        // 再有重复 CoreId 时优先重复 CoreId；从自有诊断 AMBIGUOUS 切到 CONFLICT 仅写一次。
        Observation duplicateCoreAndInvalid = observed(
                invalidIdentity(CORE_A, 2L),
                formed(CORE_A, 2L, RING_1, KEY_A),
                unformed(CORE_B, 2L),
                unformed(CORE_C, 2L));
        data.setDirty(false);
        ReconcileOutcome switched = reconcile(data, duplicateCoreAndInvalid, 50L, null);
        assertTrue(switched.changed());
        assertTrue(data.isDirty());
        assertEquals("DUPLICATE_CORE_ID", switched.availability().detail());
        assertEquals("DUPLICATE_CORE_ID", switched.diagnosticCode());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.CONFLICT,
                requireNetwork(data, NETWORK_ID).status());
        assertEquals(MaterialResonanceReconciler.DIAG_DUPLICATE_CORE_ID,
                requireNetwork(data, NETWORK_ID).diagnostic());

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, duplicateCoreAndInvalid, 75L, null);
        assertZeroWrite(data, repeat);
        assertEquals("DUPLICATE_CORE_ID", repeat.availability().detail());
    }

    @Test
    @DisplayName("E1 重复 RingId：写 CONFLICT(ws01:duplicate_ring_id) 一次、重复零写、单环后恢复并绑定")
    void duplicateRingIdWritesConflictDiagnosticOnceAndRecovers() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A, CORE_B), CORE_A);
        data.setDirty(false);
        Observation duplicate = observed(
                formed(CORE_A, 1L, RING_1, KEY_A),
                formed(CORE_B, 1L, RING_1, KEY_B));

        ReconcileOutcome first = reconcile(data, duplicate, 25L, null);
        assertTrue(first.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.IDENTITY_CONFLICT, first.availability().kind());
        assertEquals(NETWORK_ID, first.availability().networkId());
        assertEquals("DUPLICATE_RING_ID", first.availability().detail());
        assertEquals("DUPLICATE_RING_ID", first.diagnosticCode());
        MaterialResonanceSavedData.NetworkSnapshot conflicted = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.CONFLICT, conflicted.status());
        assertEquals(MaterialResonanceReconciler.DIAG_DUPLICATE_RING_ID, conflicted.diagnostic());
        assertNull(conflicted.boundRingId());
        assertTrue(data.rings().isEmpty());

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, duplicate, 50L, null);
        assertZeroWrite(data, repeat);
        assertEquals("DUPLICATE_RING_ID", repeat.availability().detail());
        assertEquals(conflicted, data.network(NETWORK_ID));

        data.setDirty(false);
        ReconcileOutcome recovered = reconcile(data, observed(
                formed(CORE_A, 2L, RING_1, KEY_A),
                unformed(CORE_B, 2L)), 75L, null);
        assertTrue(recovered.changed());
        assertTrue(data.isDirty());
        assertAvailable(recovered, NETWORK_ID, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot valid = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, valid.status());
        assertEquals("", valid.diagnostic());
        assertEquals(RING_1, valid.boundRingId());
        assertEquals(Set.of(CORE_A, CORE_B), valid.members());
        assertEquals(CORE_A, valid.rootCoreId());
        assertTrue(valid.research().isEmpty());
        MaterialResonanceSavedData.RingSnapshot ring = data.ring(RING_1);
        assertNotNull(ring);
        assertEquals(NETWORK_ID, ring.boundNetworkId());
        assertEquals(2L, ring.bindOrdinal());
        assertEquals(RingResonance.empty(), ring.resonance());
    }

    @Test
    @DisplayName("E1 环已绑定他网：仅标本记录 AMBIGUOUS、不改他网/环，新拓扑零写，异常消失后恢复")
    void ringBoundElsewhereMarksOnlyLocalRecordAndRecovers() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(OTHER_NETWORK_ID, Set.of(CORE_C), CORE_C);
        data.bindRing(OTHER_NETWORK_ID, RING_2);
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        MaterialResonanceSavedData.NetworkSnapshot otherBefore = requireNetwork(data, OTHER_NETWORK_ID);
        MaterialResonanceSavedData.RingSnapshot ringBefore = data.ring(RING_2);
        assertNotNull(ringBefore);
        data.setDirty(false);

        Observation seesForeignRing = observed(formed(CORE_A, 1L, RING_2, KEY_B));
        ReconcileOutcome first = reconcile(data, seesForeignRing, 25L, null);
        assertTrue(first.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.RING_BOUND_ELSEWHERE, first.availability().kind());
        assertEquals(NETWORK_ID, first.availability().networkId());
        assertEquals(RING_2, first.availability().ringId());
        assertEquals(MaterialResonanceReconciler.DIAG_RING_BOUND_ELSEWHERE, first.diagnosticCode());
        assertNull(first.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot local = requireNetwork(data, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS, local.status());
        assertEquals(MaterialResonanceReconciler.DIAG_RING_BOUND_ELSEWHERE, local.diagnostic());
        assertNull(local.boundRingId());
        assertEquals(otherBefore, data.network(OTHER_NETWORK_ID));
        assertEquals(ringBefore, data.ring(RING_2));
        assertTrue(local.research().isEmpty());

        data.setDirty(false);
        ReconcileOutcome repeat = reconcile(data, seesForeignRing, 50L, null);
        assertZeroWrite(data, repeat);
        assertEquals(RuntimeAvailability.Kind.RING_BOUND_ELSEWHERE, repeat.availability().kind());
        assertEquals(MaterialResonanceReconciler.DIAG_RING_BOUND_ELSEWHERE, repeat.diagnosticCode());
        assertEquals(otherBefore, data.network(OTHER_NETWORK_ID));
        assertEquals(ringBefore, data.ring(RING_2));

        data.setDirty(false);
        ReconcileOutcome recovered = reconcile(data, observed(unformed(CORE_A, 2L)), 75L, null);
        assertTrue(recovered.changed());
        assertTrue(data.isDirty());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, recovered.availability().kind());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID,
                requireNetwork(data, NETWORK_ID).status());
        assertEquals("", requireNetwork(data, NETWORK_ID).diagnostic());
        assertEquals(otherBefore, data.network(OTHER_NETWORK_ID));
        assertEquals(ringBefore, data.ring(RING_2));

        // R5：新拓扑遇到已绑定他网的环，不登记、零写。
        MaterialResonanceSavedData fresh = MaterialResonanceSavedData.create();
        fresh.createNetwork(OTHER_NETWORK_ID, Set.of(CORE_C), CORE_C);
        fresh.bindRing(OTHER_NETWORK_ID, RING_2);
        MaterialResonanceSavedData.NetworkSnapshot freshOther = requireNetwork(fresh, OTHER_NETWORK_ID);
        MaterialResonanceSavedData.RingSnapshot freshRing = fresh.ring(RING_2);
        fresh.setDirty(false);
        ReconcileOutcome blocked = reconcile(fresh, observed(formed(CORE_A, 1L, RING_2, KEY_B)),
                25L, null);
        assertZeroWrite(fresh, blocked);
        assertEquals(RuntimeAvailability.Kind.RING_BOUND_ELSEWHERE, blocked.availability().kind());
        assertNull(blocked.availability().networkId());
        assertEquals(RING_2, blocked.availability().ringId());
        assertEquals(MaterialResonanceReconciler.DIAG_RING_BOUND_ELSEWHERE, blocked.diagnosticCode());
        assertEquals(1, fresh.networks().size());
        assertEquals(freshOther, fresh.network(OTHER_NETWORK_ID));
        assertEquals(freshRing, fresh.ring(RING_2));
    }

    @Test
    @DisplayName("他域未解除诊断与 UNKNOWN：零写保留原状态/诊断，增长亦不调用 updateMembers")
    void foreignAndUnknownDiagnosticsArePreservedWithoutWrite() {
        List<Map.Entry<MaterialResonanceSavedData.NetworkStatus, String>> cases = List.of(
                Map.entry(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                        "A second network claims this ring"),
                Map.entry(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                        "Merge topology is ambiguous"),
                Map.entry(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                        "Member topology or the persistent root core could not be confirmed"),
                Map.entry(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS,
                        "unknown foreign diagnostic"),
                Map.entry(MaterialResonanceSavedData.NetworkStatus.VALID,
                        "foreign diagnostic on valid"),
                Map.entry(MaterialResonanceSavedData.NetworkStatus.UNKNOWN,
                        "unknown status diagnostic"));
        for (Map.Entry<MaterialResonanceSavedData.NetworkStatus, String> entry : cases) {
            MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
            data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
            data.setNetworkStatus(NETWORK_ID, entry.getKey(), entry.getValue());
            MaterialResonanceSavedData.NetworkSnapshot before = requireNetwork(data, NETWORK_ID);
            CompoundTag beforeTag = data.save(new CompoundTag(), null);
            data.setDirty(false);
            DriftConfirmation drift = new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                    Map.of(CORE_A, 1L), 1);

            ReconcileOutcome outcome = reconcile(data, observed(unformed(CORE_A, 5L)), 25L, drift);
            assertZeroWrite(data, outcome);
            assertEquals(RuntimeAvailability.Kind.UNRESOLVED_DIAGNOSTIC,
                    outcome.availability().kind());
            assertEquals(NETWORK_ID, outcome.availability().networkId());
            assertEquals("status=" + entry.getKey().name() + ", diagnostic=" + entry.getValue(),
                    outcome.availability().detail());
            assertEquals(entry.getValue(), outcome.diagnosticCode());
            assertNull(outcome.nextDrift());
            assertEquals(before, data.network(NETWORK_ID));
            assertEquals(beforeTag, data.save(new CompoundTag(), null));
            assertTrue(data.rings().isEmpty());

            // 即使观测成员严格超集，R7 也先于 R9：不得借增长清除他域诊断或改写成员。
            data.setDirty(false);
            ReconcileOutcome growthBlocked = reconcile(data,
                    observed(unformed(CORE_A, 6L), unformed(CORE_B, 6L)), 50L, drift);
            assertZeroWrite(data, growthBlocked);
            assertEquals(RuntimeAvailability.Kind.UNRESOLVED_DIAGNOSTIC,
                    growthBlocked.availability().kind());
            assertEquals(entry.getValue(), growthBlocked.diagnosticCode());
            assertEquals(before, data.network(NETWORK_ID));
            assertEquals(beforeTag, data.save(new CompoundTag(), null));
        }
    }

    @Test
    @DisplayName("既有 bindRing 双网争环诊断视为他域冲突：零写保留双方记录")
    void existingDoubleBindDiagnosticIsTreatedAsForeignAndPreserved() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(OTHER_NETWORK_ID, Set.of(CORE_B), CORE_B);
        data.bindRing(OTHER_NETWORK_ID, RING_1);
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.bindRing(NETWORK_ID, RING_1);
        MaterialResonanceSavedData.NetworkSnapshot firstBefore = requireNetwork(data, NETWORK_ID);
        MaterialResonanceSavedData.NetworkSnapshot secondBefore = requireNetwork(data, OTHER_NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS, firstBefore.status());
        assertEquals("A second network claims this ring", firstBefore.diagnostic());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS, secondBefore.status());
        assertEquals("A second network claims this ring", secondBefore.diagnostic());
        CompoundTag beforeTag = data.save(new CompoundTag(), null);
        data.setDirty(false);

        ReconcileOutcome outcome = reconcile(data, observed(unformed(CORE_A, 5L)), 25L,
                new DriftConfirmation(NETWORK_ID, RING_1, 0L, Map.of(CORE_A, 1L), 1));
        assertZeroWrite(data, outcome);
        assertEquals(RuntimeAvailability.Kind.UNRESOLVED_DIAGNOSTIC, outcome.availability().kind());
        assertEquals(NETWORK_ID, outcome.availability().networkId());
        assertEquals("status=AMBIGUOUS, diagnostic=A second network claims this ring",
                outcome.availability().detail());
        assertEquals("A second network claims this ring", outcome.diagnosticCode());
        assertNull(outcome.nextDrift());
        assertEquals(firstBefore, data.network(NETWORK_ID));
        assertEquals(secondBefore, data.network(OTHER_NETWORK_ID));
        assertEquals(beforeTag, data.save(new CompoundTag(), null));
    }

    @Test
    @DisplayName("F1 raw/损坏数据：isWritable=false、零写、raw 原样保留并清除待确认")
    void rawInstancesAreNeverWrittenAndDiscardPendingConfirmation() {
        CompoundTag future = new CompoundTag();
        future.putString("future_field", "keep-me");
        future.putInt("schema_version", 99);
        CompoundTag malformed = new CompoundTag();
        malformed.putInt("schema_version", 1);
        malformed.put("rings", new ListTag());
        malformed.put("networks", new ListTag());

        for (CompoundTag source : List.of(future, malformed)) {
            CompoundTag expectedRaw = source.copy();
            MaterialResonanceSavedData data = MaterialResonanceSavedData.load(expectedRaw, null);
            assertFalse(data.isWritable());
            assertFalse(data.isDirty());
            assertTrue(data.networks().isEmpty());
            assertTrue(data.rings().isEmpty());

            DriftConfirmation drift = new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                    Map.of(CORE_A, 1L), 1);
            ReconcileOutcome outcome = reconcile(data,
                    observed(formed(CORE_A, 9L, RING_1, KEY_A)), 25L, drift);
            assertFalse(outcome.changed());
            assertFalse(data.isDirty());
            assertEquals(RuntimeAvailability.Kind.RAW_PRESERVED, outcome.availability().kind());
            assertNull(outcome.availability().networkId());
            assertNull(outcome.availability().ringId());
            assertEquals("", outcome.availability().detail());
            assertEquals("", outcome.diagnosticCode());
            assertNull(outcome.nextDrift());
            assertEquals(expectedRaw, data.save(new CompoundTag(), null));
            assertTrue(data.networks().isEmpty());
            assertTrue(data.rings().isEmpty());
        }
    }

    // ---------------------------------------------------------------------
    // §9.2-10：解绑后新 RingId 不继承旧配置、旧记录保留
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("解绑后新 RingId 新建空配置且旧 RingRecord 保留不复制；研究恒空")
    void newRingIdAfterUnbindCreatesEmptyConfigAndKeepsOldRingRecord() throws IOException {
        MaterialResonanceSavedData data = configuredBoundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        MaterialResonanceSavedData.RingSnapshot oldBefore = data.ring(RING_1);
        assertNotNull(oldBefore);
        assertEquals(CONFIGURED_RESONANCE, oldBefore.resonance());
        assertEquals(2L, oldBefore.bindOrdinal());
        data.setDirty(false);

        ReconcileOutcome first = reconcile(data, observed(unformed(CORE_A, 5L)), 0L, null);
        DriftConfirmation drift = first.nextDrift();
        assertNotNull(drift);
        data.setDirty(false);
        ReconcileOutcome confirmed = reconcile(data, observed(unformed(CORE_A, 6L)), 20L, drift);
        assertTrue(confirmed.changed());
        assertEquals(RuntimeAvailability.Kind.NO_BOUND_RING, confirmed.availability().kind());
        assertNull(requireNetwork(data, NETWORK_ID).boundRingId());
        MaterialResonanceSavedData.RingSnapshot oldRetained = data.ring(RING_1);
        assertNotNull(oldRetained);
        assertNull(oldRetained.boundNetworkId());
        assertEquals(CONFIGURED_RESONANCE, oldRetained.resonance());
        assertEquals(2L, oldRetained.bindOrdinal());
        assertEquals(3L, data.save(new CompoundTag(), null).getLong("next_ordinal"));

        data.setDirty(false);
        ReconcileOutcome newRing = reconcile(data, observed(formed(CORE_A, 7L, RING_3, KEY_C)),
                21L, confirmed.nextDrift());
        assertTrue(newRing.changed());
        assertTrue(data.isDirty());
        assertAvailable(newRing, NETWORK_ID, RING_3);
        MaterialResonanceSavedData.RingSnapshot fresh = data.ring(RING_3);
        assertNotNull(fresh);
        assertEquals(NETWORK_ID, fresh.boundNetworkId());
        assertEquals(3L, fresh.bindOrdinal());
        assertEquals(RingResonance.empty(), fresh.resonance());
        assertEquals(oldRetained, data.ring(RING_1));
        assertNull(data.ring(RING_2));
        assertEquals(4L, data.save(new CompoundTag(), null).getLong("next_ordinal"));
        MaterialResonanceSavedData.NetworkSnapshot network = requireNetwork(data, NETWORK_ID);
        assertEquals(RING_3, network.boundRingId());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, network.status());
        assertTrue(network.research().isEmpty());

        MaterialResonanceSavedData reloaded = reloaded(data);
        assertEquals(oldRetained, reloaded.ring(RING_1));
        assertEquals(fresh, reloaded.ring(RING_3));
        assertEquals(network, reloaded.network(NETWORK_ID));
    }

    @Test
    @DisplayName("B3 第二次确认解绑后同 tick 继续：新单环绑定空配置，多环写 AMBIGUOUS")
    void confirmedUnbindContinuesSameTickIntoNewRingBindingOrMultipleRings() throws IOException {
        // 分支一：成员已换为有效新 RingId RING_2，证明旧绑定环不再存在；解绑后同 tick 绑定 RING_2。
        MaterialResonanceSavedData single = configuredBoundNetwork(Set.of(CORE_A), CORE_A, RING_1);
        single.setDirty(false);
        Observation newSingleRing = observed(formed(CORE_A, 5L, RING_2, KEY_B));
        ReconcileOutcome firstSingle = reconcile(single, newSingleRing, 0L, null);
        assertZeroWrite(single, firstSingle);
        assertPending(firstSingle, NETWORK_ID, RING_1);
        DriftConfirmation singleDrift = firstSingle.nextDrift();
        assertNotNull(singleDrift);
        single.setDirty(false);
        ReconcileOutcome rebound = reconcile(single,
                observed(formed(CORE_A, 6L, RING_2, KEY_B)), 20L, singleDrift);
        assertTrue(rebound.changed());
        assertTrue(single.isDirty());
        assertAvailable(rebound, NETWORK_ID, RING_2);
        MaterialResonanceSavedData.NetworkSnapshot reboundNetwork = requireNetwork(single, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, reboundNetwork.status());
        assertEquals(RING_2, reboundNetwork.boundRingId());
        MaterialResonanceSavedData.RingSnapshot oldRing = single.ring(RING_1);
        assertNotNull(oldRing);
        assertNull(oldRing.boundNetworkId());
        assertEquals(CONFIGURED_RESONANCE, oldRing.resonance());
        assertEquals(2L, oldRing.bindOrdinal());
        MaterialResonanceSavedData.RingSnapshot newRing = single.ring(RING_2);
        assertNotNull(newRing);
        assertEquals(NETWORK_ID, newRing.boundNetworkId());
        assertEquals(3L, newRing.bindOrdinal());
        assertEquals(RingResonance.empty(), newRing.resonance());
        assertEquals(4L, single.save(new CompoundTag(), null).getLong("next_ordinal"));

        // 分支二：解绑后当前观测有两个有效环 → 同 tick 写 AMBIGUOUS(DIAG_MULTIPLE_RINGS)。
        MaterialResonanceSavedData multiple = boundNetwork(Set.of(CORE_A, CORE_B), CORE_A, RING_1);
        multiple.setDirty(false);
        Observation newTwoRings = observed(
                formed(CORE_A, 7L, RING_2, KEY_B),
                formed(CORE_B, 7L, RING_3, KEY_C));
        ReconcileOutcome firstMultiple = reconcile(multiple, newTwoRings, 0L, null);
        assertZeroWrite(multiple, firstMultiple);
        assertPending(firstMultiple, NETWORK_ID, RING_1);
        DriftConfirmation multipleDrift = firstMultiple.nextDrift();
        assertNotNull(multipleDrift);
        multiple.setDirty(false);
        ReconcileOutcome ambiguous = reconcile(multiple,
                observed(formed(CORE_A, 8L, RING_2, KEY_B), formed(CORE_B, 8L, RING_3, KEY_C)),
                20L, multipleDrift);
        assertTrue(ambiguous.changed());
        assertTrue(multiple.isDirty());
        assertEquals(RuntimeAvailability.Kind.MULTIPLE_RINGS, ambiguous.availability().kind());
        assertEquals(NETWORK_ID, ambiguous.availability().networkId());
        assertNull(ambiguous.availability().ringId());
        assertEquals(MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS, ambiguous.diagnosticCode());
        assertNull(ambiguous.nextDrift());
        MaterialResonanceSavedData.NetworkSnapshot ambiguousNetwork = requireNetwork(multiple, NETWORK_ID);
        assertEquals(MaterialResonanceSavedData.NetworkStatus.AMBIGUOUS, ambiguousNetwork.status());
        assertEquals(MaterialResonanceReconciler.DIAG_MULTIPLE_RINGS, ambiguousNetwork.diagnostic());
        assertNull(ambiguousNetwork.boundRingId());
        MaterialResonanceSavedData.RingSnapshot retained = multiple.ring(RING_1);
        assertNotNull(retained);
        assertNull(retained.boundNetworkId());
        assertEquals(2L, retained.bindOrdinal());
        assertNull(multiple.ring(RING_2));
        assertNull(multiple.ring(RING_3));
    }

    // ---------------------------------------------------------------------
    // API 值对象语义（空值归一化、不可变与形状校验）
    // ---------------------------------------------------------------------

    @Test
    @DisplayName("API 值对象：null detail 归一化、不可变集合与形状校验")
    void apiValueObjectsEnforceDocumentedNullAndShapeRules() {
        assertEquals("", Observation.incomplete(null).incompleteDetail());
        assertFalse(Observation.incomplete("x").observationCertain());
        assertTrue(Observation.missingIdentity().observationCertain());
        assertTrue(Observation.missingIdentity().missingCoreId());
        assertTrue(Observation.missingIdentity().members().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> Observation.certain(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new RingFact(RING_1, " "));
        assertThrows(NullPointerException.class, () -> new RingFact(null, KEY_A));
        assertThrows(IllegalArgumentException.class,
                () -> new MemberFact(CORE_A, 0L, MemberStructureState.FORMED, null));
        assertThrows(IllegalArgumentException.class,
                () -> new MemberFact(CORE_A, 0L, MemberStructureState.EXPLICITLY_UNFORMED,
                        new RingFact(RING_1, KEY_A)));

        DriftConfirmation drift = new DriftConfirmation(NETWORK_ID, RING_1, 0L,
                Map.of(CORE_A, 5L), 1);
        assertThrows(UnsupportedOperationException.class,
                () -> drift.firstScanSerials().put(CORE_B, 1L));
        assertThrows(IllegalArgumentException.class,
                () -> new DriftConfirmation(NETWORK_ID, RING_1, 0L, Map.of(CORE_A, 5L), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new RuntimeAvailability(RuntimeAvailability.Kind.AVAILABLE, null, null, ""));

        RuntimeAvailability normalized = new RuntimeAvailability(
                RuntimeAvailability.Kind.NO_RING, null, null, null);
        assertEquals("", normalized.detail());
        ReconcileOutcome normalizedOutcome = new ReconcileOutcome(false, normalized, null, null);
        assertEquals("", normalizedOutcome.diagnosticCode());
    }
}
