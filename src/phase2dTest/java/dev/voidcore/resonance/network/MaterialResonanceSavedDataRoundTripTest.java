package dev.voidcore.resonance.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.resonance.traits.MaterialResonance;
import dev.voidcore.resonance.traits.RingResonance;
import dev.voidcore.resonance.traits.TraitSlot;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 直接针对真实 {@link MaterialResonanceSavedData} 的 NBT 往返与原始 tag 保留行为测试。
 *
 * <p>测试与本类同包，直接调用生产 {@code create()}、{@code save(CompoundTag, HolderLookup.Provider)}
 * 与包内 {@code load(CompoundTag, HolderLookup.Provider)}，不复制、不重实现任何生产编解码逻辑。
 * 正常用例使用公开 API 构造网络、环、绑定、研究与词条槽数据，再经真实 {@link NbtIo} 内存字节往返
 * 验证；损坏用例只钉住当前 raw 独立副本保留、拒写与关系校验失败时的已解析记录暴露行为。</p>
 *
 * <p>测试只使用真实 NBT 类型与内存字节流，不启动游戏/服务器、不访问 {@code DataStorage}；
 * {@code load/save} 从不读取 {@code registries} 参数，因此传 {@code null}。正常路径不做
 * vanilla bootstrap；损坏路径会触发生产代码里的 {@code VoidCore.LOGGER.warn}，已只读确认
 * {@code VoidCore} 的静态字段仅常量与 {@code LogUtils.getLogger()}，不触发注册表初始化。</p>
 */
class MaterialResonanceSavedDataRoundTripTest {

    private static final String MATERIAL_IRON = "minecraft:iron";
    private static final String MATERIAL_COPPER = "minecraft:copper";
    private static final String RESEARCH_NODE = "voidcore:bandwidth";

    private static final UUID CORE_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CORE_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NETWORK_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID NEW_NETWORK_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID RING_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID OTHER_RING_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID OTHER_NETWORK_ID = UUID.fromString("77777777-7777-7777-7777-777777777777");

    private static CompoundTag uncompressedRoundTrip(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.write(tag, new DataOutputStream(bytes));
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return NbtIo.read(input);
        }
    }

    private static CompoundTag compressedRoundTrip(CompoundTag tag) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        NbtIo.writeCompressed(tag, bytes);
        try (ByteArrayInputStream input = new ByteArrayInputStream(bytes.toByteArray())) {
            return NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());
        }
    }

    private static CompoundTag validBoundTag() {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.setRingResonance(RING_ID, new RingResonance(Map.of(
                MATERIAL_IRON, MaterialResonance.empty(MaterialResonance.ArrayTier.MK1))));
        data.bindRing(NETWORK_ID, RING_ID);
        return data.save(new CompoundTag(), null);
    }

    private static void assertNetworkAndRingTags(CompoundTag saved) {
        ListTag networks = saved.getList("networks", Tag.TAG_COMPOUND);
        assertEquals(1, networks.size());
        CompoundTag network = networks.getCompound(0);
        assertEquals(NETWORK_ID, network.getUUID("id"));
        assertEquals(Set.of("id", "members", "root_core", "bound_ring", "creation_ordinal",
                "research", "status", "diagnostic"), network.getAllKeys());
        assertEquals(CORE_A, network.getUUID("root_core"));
        assertEquals(RING_ID, network.getUUID("bound_ring"));
        assertEquals(1L, network.getLong("creation_ordinal"));
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID.name(), network.getString("status"));
        assertEquals("", network.getString("diagnostic"));
        assertFalse(network.contains("archived_into"));

        CompoundTag research = network.getCompound("research");
        assertEquals(Set.of(RESEARCH_NODE), research.getAllKeys());
        assertEquals(2, research.getInt(RESEARCH_NODE));

        ListTag members = network.getList("members", Tag.TAG_STRING);
        assertEquals(2, members.size());
        List<String> actualMembers = new ArrayList<>();
        for (Tag member : members) {
            assertEquals(Tag.TAG_STRING, member.getId());
        }
        for (int index = 0; index < members.size(); index++) {
            actualMembers.add(members.getString(index));
        }
        List<String> expectedMembers = new ArrayList<>(List.of(CORE_A.toString(), CORE_B.toString()));
        expectedMembers.sort(String::compareTo);
        assertEquals(expectedMembers, actualMembers);

        ListTag rings = saved.getList("rings", Tag.TAG_COMPOUND);
        assertEquals(1, rings.size());
        CompoundTag ring = rings.getCompound(0);
        assertEquals(RING_ID, ring.getUUID("id"));
        assertEquals(Set.of("id", "bound_network", "bind_ordinal", "materials"), ring.getAllKeys());
        assertEquals(NETWORK_ID, ring.getUUID("bound_network"));
        assertEquals(2L, ring.getLong("bind_ordinal"));

        CompoundTag materials = ring.getCompound("materials");
        assertEquals(Set.of(MATERIAL_IRON, MATERIAL_COPPER), materials.getAllKeys());
        ListTag ironSlots = materials.getCompound(MATERIAL_IRON).getList("slots", Tag.TAG_COMPOUND);
        assertEquals(2, ironSlots.size());
        CompoundTag firstSlot = ironSlots.getCompound(0);
        assertEquals(Set.of("trait", "value", "lock"), firstSlot.getAllKeys());
        assertEquals("focus", firstSlot.getString("trait"));
        assertEquals(0.25D, firstSlot.getDouble("value"), 0.0D);
        assertEquals("TYPE", firstSlot.getString("lock"));
        CompoundTag secondSlot = ironSlots.getCompound(1);
        assertEquals(Set.of("trait", "value", "lock"), secondSlot.getAllKeys());
        assertEquals("stability", secondSlot.getString("trait"));
        assertEquals(0.5D, secondSlot.getDouble("value"), 0.0D);
        assertEquals("FULL", secondSlot.getString("lock"));

        ListTag copperSlots = materials.getCompound(MATERIAL_COPPER).getList("slots", Tag.TAG_COMPOUND);
        assertEquals(1, copperSlots.size());
        CompoundTag emptySlot = copperSlots.getCompound(0);
        assertEquals(Set.of("value", "lock"), emptySlot.getAllKeys());
        assertFalse(emptySlot.contains("trait"));
        assertEquals(0.0D, emptySlot.getDouble("value"), 0.0D);
        assertEquals("NONE", emptySlot.getString("lock"));
    }

    private static void assertRawPreserved(CompoundTag input) {
        CompoundTag expectedRaw = input.copy();

        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(input, null);
        assertEquals(0, loaded.rings().size());
        assertEquals(0, loaded.networks().size());
        assertNull(loaded.ring(RING_ID));
        assertNull(loaded.network(NETWORK_ID));

        CompoundTag firstSave = loaded.save(new CompoundTag(), null);
        assertEquals(expectedRaw, firstSave);
        assertNotSame(input, firstSave);
        assertNotSame(expectedRaw, firstSave);

        CompoundTag target = new CompoundTag();
        target.putString("ignored", "target");
        CompoundTag savedIntoNonNullTarget = loaded.save(target, null);
        assertEquals(expectedRaw, savedIntoNonNullTarget);
        assertNotSame(target, savedIntoNonNullTarget);
        assertFalse(savedIntoNonNullTarget.contains("ignored"));

        input.putString("mutated_after_load", "must-not-leak");
        CompoundTag secondSave = loaded.save(new CompoundTag(), null);
        assertEquals(expectedRaw, secondSave);
        assertFalse(secondSave.contains("mutated_after_load"));

        firstSave.putString("mutated_saved_result", "must-not-leak");
        CompoundTag thirdSave = loaded.save(new CompoundTag(), null);
        assertEquals(expectedRaw, thirdSave);
        assertFalse(thirdSave.contains("mutated_saved_result"));
        assertEquals(expectedRaw, secondSave);

        assertThrows(IllegalStateException.class,
                () -> loaded.setRingResonance(RING_ID, RingResonance.empty()));
        assertThrows(IllegalStateException.class,
                () -> loaded.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A));
        assertThrows(IllegalStateException.class,
                () -> loaded.updateMembers(NETWORK_ID, Set.of(CORE_A), CORE_A, true));
        assertThrows(IllegalStateException.class,
                () -> loaded.setNetworkStatus(NETWORK_ID,
                        MaterialResonanceSavedData.NetworkStatus.CONFLICT, "diagnostic"));
        assertThrows(IllegalStateException.class,
                () -> loaded.bindRing(NETWORK_ID, RING_ID));
        assertThrows(IllegalStateException.class,
                () -> loaded.unbindRing(RING_ID));
        assertThrows(IllegalStateException.class,
                () -> loaded.setResearchLevel(NETWORK_ID, RESEARCH_NODE, 1));
        assertThrows(IllegalStateException.class,
                () -> loaded.mergeNetworks(Set.of(NETWORK_ID, NEW_NETWORK_ID),
                        Set.of(CORE_A, CORE_B), CORE_A, true));
        assertThrows(IllegalStateException.class,
                () -> loaded.splitNetwork(NETWORK_ID,
                        List.of(Set.of(CORE_A), Set.of(CORE_B)), List.of(CORE_A, CORE_B), -1, true));
    }

    private static CompoundTag rawPayload() {
        CompoundTag raw = new CompoundTag();
        raw.putString("future_field", "keep-me");
        raw.putInt("future_version", 99);
        ListTag opaqueList = new ListTag();
        opaqueList.add(StringTag.valueOf("opaque-entry"));
        raw.put("future_list", opaqueList);
        return raw;
    }

    @Test
    @DisplayName("空数据只写四个根键，经真实 NBT 往返后仍为空")
    void emptyDataSavesMinimalShapeAndRoundTrips() throws IOException {
        MaterialResonanceSavedData empty = MaterialResonanceSavedData.create();
        CompoundTag saved = empty.save(new CompoundTag(), null);

        assertEquals(Set.of("schema_version", "next_ordinal", "rings", "networks"), saved.getAllKeys());
        assertTrue(saved.contains("schema_version", Tag.TAG_INT));
        assertEquals(1, saved.getInt("schema_version"));
        assertTrue(saved.contains("next_ordinal", Tag.TAG_LONG));
        assertEquals(1L, saved.getLong("next_ordinal"));
        assertTrue(saved.contains("rings", Tag.TAG_LIST));
        assertTrue(saved.contains("networks", Tag.TAG_LIST));
        assertEquals(0, saved.getList("rings", Tag.TAG_COMPOUND).size());
        assertEquals(0, saved.getList("networks", Tag.TAG_COMPOUND).size());

        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(uncompressedRoundTrip(saved), null);
        assertEquals(0, loaded.rings().size());
        assertEquals(0, loaded.networks().size());
        assertNull(loaded.ring(RING_ID));
        assertNull(loaded.network(NETWORK_ID));
        assertEquals(saved, loaded.save(new CompoundTag(), null));
    }

    @Test
    @DisplayName("完整网络、绑定环、研究与词条槽经保存/真实 NBT/加载后保持并重保存一致")
    void populatedDataRoundTripsThroughRealNbtAndResaves() throws IOException {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A, CORE_B), CORE_A);
        MaterialResonance ironResonance = new MaterialResonance(List.of(
                new TraitSlot("focus", 0.25D, TraitSlot.Lock.TYPE),
                new TraitSlot("stability", 0.5D, TraitSlot.Lock.FULL)));
        RingResonance ringResonance = new RingResonance(Map.of(
                MATERIAL_IRON, ironResonance,
                MATERIAL_COPPER, MaterialResonance.empty(MaterialResonance.ArrayTier.MK1)));
        data.setRingResonance(RING_ID, ringResonance);
        data.bindRing(NETWORK_ID, RING_ID);
        data.setResearchLevel(NETWORK_ID, RESEARCH_NODE, 2);

        MaterialResonanceSavedData.RingSnapshot expectedRing = data.ring(RING_ID);
        MaterialResonanceSavedData.NetworkSnapshot expectedNetwork = data.network(NETWORK_ID);
        assertEquals(NETWORK_ID, expectedRing.boundNetworkId());
        assertEquals(2L, expectedRing.bindOrdinal());
        assertEquals(ringResonance, expectedRing.resonance());
        assertEquals(Set.of(CORE_A, CORE_B), expectedNetwork.members());
        assertEquals(CORE_A, expectedNetwork.rootCoreId());
        assertEquals(RING_ID, expectedNetwork.boundRingId());
        assertEquals(1L, expectedNetwork.creationOrdinal());
        assertEquals(Map.of(RESEARCH_NODE, 2), expectedNetwork.research());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, expectedNetwork.status());
        assertNull(expectedNetwork.archivedInto());
        assertEquals("", expectedNetwork.diagnostic());

        CompoundTag saved = data.save(new CompoundTag(), null);
        assertEquals(Set.of("schema_version", "next_ordinal", "rings", "networks"), saved.getAllKeys());
        assertEquals(1, saved.getInt("schema_version"));
        assertEquals(3L, saved.getLong("next_ordinal"));
        assertNetworkAndRingTags(saved);

        for (CompoundTag decoded : List.of(uncompressedRoundTrip(saved), compressedRoundTrip(saved))) {
            MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(decoded, null);
            assertEquals(expectedRing, loaded.ring(RING_ID));
            assertEquals(expectedNetwork, loaded.network(NETWORK_ID));
            assertEquals(List.of(expectedRing), loaded.rings());
            assertEquals(List.of(expectedNetwork), loaded.networks());

            CompoundTag resaved = loaded.save(new CompoundTag(), null);
            assertEquals(saved, resaved);
            assertNetworkAndRingTags(resaved);
        }
    }

    @Test
    @DisplayName("未绑定网络与未绑定环省略可选字段，绑定序号为 0 并保留空槽")
    void unboundRingAndNetworkOmitOptionalFields() throws IOException {
        MaterialResonanceSavedData data = MaterialResonanceSavedData.create();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.setRingResonance(RING_ID, new RingResonance(Map.of(
                MATERIAL_IRON, MaterialResonance.empty(MaterialResonance.ArrayTier.MK1))));

        CompoundTag saved = data.save(new CompoundTag(), null);
        assertEquals(2L, saved.getLong("next_ordinal"));

        ListTag networks = saved.getList("networks", Tag.TAG_COMPOUND);
        assertEquals(1, networks.size());
        CompoundTag network = networks.getCompound(0);
        assertEquals(NETWORK_ID, network.getUUID("id"));
        assertEquals(Set.of("id", "members", "root_core", "creation_ordinal", "research",
                "status", "diagnostic"), network.getAllKeys());
        assertFalse(network.contains("bound_ring"));
        assertFalse(network.contains("archived_into"));
        assertEquals(CORE_A, network.getUUID("root_core"));
        assertEquals(1L, network.getLong("creation_ordinal"));
        assertTrue(network.getCompound("research").getAllKeys().isEmpty());
        assertEquals("VALID", network.getString("status"));
        assertEquals("", network.getString("diagnostic"));

        ListTag rings = saved.getList("rings", Tag.TAG_COMPOUND);
        assertEquals(1, rings.size());
        CompoundTag ring = rings.getCompound(0);
        assertEquals(RING_ID, ring.getUUID("id"));
        assertEquals(Set.of("id", "bind_ordinal", "materials"), ring.getAllKeys());
        assertFalse(ring.contains("bound_network"));
        assertEquals(0L, ring.getLong("bind_ordinal"));
        ListTag slots = ring.getCompound("materials").getCompound(MATERIAL_IRON)
                .getList("slots", Tag.TAG_COMPOUND);
        assertEquals(1, slots.size());
        CompoundTag emptySlot = slots.getCompound(0);
        assertFalse(emptySlot.contains("trait"));
        assertEquals(0.0D, emptySlot.getDouble("value"), 0.0D);
        assertEquals("NONE", emptySlot.getString("lock"));

        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(uncompressedRoundTrip(saved), null);
        MaterialResonanceSavedData.RingSnapshot ringSnapshot = loaded.ring(RING_ID);
        assertNotNull(ringSnapshot);
        assertNull(ringSnapshot.boundNetworkId());
        assertEquals(0L, ringSnapshot.bindOrdinal());
        assertEquals(MaterialResonance.empty(MaterialResonance.ArrayTier.MK1),
                ringSnapshot.resonance().materials().get(MATERIAL_IRON));
        MaterialResonanceSavedData.NetworkSnapshot networkSnapshot = loaded.network(NETWORK_ID);
        assertNotNull(networkSnapshot);
        assertNull(networkSnapshot.boundRingId());
        assertEquals(Set.of(CORE_A), networkSnapshot.members());
        assertEquals(CORE_A, networkSnapshot.rootCoreId());
        assertEquals(1L, networkSnapshot.creationOrdinal());
        assertTrue(networkSnapshot.research().isEmpty());
        assertEquals(saved, loaded.save(new CompoundTag(), null));
    }

    @Test
    @DisplayName("next_ordinal 低于已存最大 ordinal 时按 Math.max 归一化并驱动下一次 createNetwork")
    void loadNormalizesNextOrdinalAboveLargestStoredOrdinalAndNextCreateUsesIt() throws IOException {
        CompoundTag saved = validBoundTag();
        saved.putLong("next_ordinal", 1L);
        saved.getList("rings", Tag.TAG_COMPOUND).getCompound(0).putLong("bind_ordinal", 5L);
        saved.getList("networks", Tag.TAG_COMPOUND).getCompound(0).putLong("creation_ordinal", 7L);

        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(uncompressedRoundTrip(saved), null);
        assertEquals(5L, loaded.ring(RING_ID).bindOrdinal());
        assertEquals(7L, loaded.network(NETWORK_ID).creationOrdinal());
        assertEquals(8L, loaded.save(new CompoundTag(), null).getLong("next_ordinal"));

        MaterialResonanceSavedData.NetworkSnapshot created =
                loaded.createNetwork(NEW_NETWORK_ID, Set.of(CORE_B), CORE_B);
        assertEquals(8L, created.creationOrdinal());
        CompoundTag resaved = loaded.save(new CompoundTag(), null);
        assertEquals(9L, resaved.getLong("next_ordinal"));
        MaterialResonanceSavedData reloaded = MaterialResonanceSavedData.load(resaved, null);
        assertEquals(created, reloaded.network(NEW_NETWORK_ID));
        assertEquals(9L, reloaded.save(new CompoundTag(), null).getLong("next_ordinal"));
    }

    @Test
    @DisplayName("未知或缺 schema 与错误 schema 类型均保留独立 raw 副本并拒写")
    void unsupportedSchemaVersionsPreserveRawData() {
        CompoundTag missingSchema = rawPayload();
        assertRawPreserved(missingSchema);

        CompoundTag futureSchema = rawPayload();
        futureSchema.putInt("schema_version", 2);
        assertRawPreserved(futureSchema);

        CompoundTag wrongSchemaType = rawPayload();
        wrongSchemaType.putString("schema_version", "1");
        assertRawPreserved(wrongSchemaType);
    }

    @Test
    @DisplayName("schema=1 的解析期损坏标签保留 raw 副本并拒写")
    void malformedSchemaOnePreservesRawData() {
        CompoundTag missingNextOrdinal = validBoundTag();
        missingNextOrdinal.remove("next_ordinal");
        assertRawPreserved(missingNextOrdinal);

        CompoundTag zeroNextOrdinal = validBoundTag();
        zeroNextOrdinal.putLong("next_ordinal", 0L);
        assertRawPreserved(zeroNextOrdinal);

        CompoundTag wrongListType = validBoundTag();
        wrongListType.putString("rings", "not-a-list");
        assertRawPreserved(wrongListType);

        CompoundTag wrongElementType = validBoundTag();
        ListTag wrongRings = new ListTag();
        wrongRings.add(StringTag.valueOf("not-a-compound"));
        wrongElementType.put("rings", wrongRings);
        assertRawPreserved(wrongElementType);

        CompoundTag duplicateRing = validBoundTag();
        ListTag ringList = duplicateRing.getList("rings", Tag.TAG_COMPOUND);
        ringList.add(ringList.getCompound(0).copy());
        assertRawPreserved(duplicateRing);

        CompoundTag duplicateRingOrdinal = validBoundTag();
        ListTag ringsWithDuplicateOrdinal = duplicateRingOrdinal.getList("rings", Tag.TAG_COMPOUND);
        CompoundTag secondRing = ringsWithDuplicateOrdinal.getCompound(0).copy();
        secondRing.putUUID("id", OTHER_RING_ID);
        secondRing.remove("bound_network");
        ringsWithDuplicateOrdinal.add(secondRing);
        assertRawPreserved(duplicateRingOrdinal);

        CompoundTag duplicateNetwork = validBoundTag();
        ListTag networkList = duplicateNetwork.getList("networks", Tag.TAG_COMPOUND);
        networkList.add(networkList.getCompound(0).copy());
        assertRawPreserved(duplicateNetwork);

        CompoundTag duplicateNetworkOrdinal = validBoundTag();
        ListTag networksWithDuplicateOrdinal = duplicateNetworkOrdinal.getList("networks", Tag.TAG_COMPOUND);
        CompoundTag secondNetwork = networksWithDuplicateOrdinal.getCompound(0).copy();
        secondNetwork.putUUID("id", OTHER_NETWORK_ID);
        secondNetwork.remove("bound_ring");
        networksWithDuplicateOrdinal.add(secondNetwork);
        assertRawPreserved(duplicateNetworkOrdinal);

        CompoundTag missingMaterials = validBoundTag();
        missingMaterials.getList("rings", Tag.TAG_COMPOUND).getCompound(0).remove("materials");
        assertRawPreserved(missingMaterials);

        CompoundTag invalidResearchType = validBoundTag();
        invalidResearchType.getList("networks", Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("research").putString("bad_node", "not-an-int");
        assertRawPreserved(invalidResearchType);

        CompoundTag invalidStatus = validBoundTag();
        invalidStatus.getList("networks", Tag.TAG_COMPOUND).getCompound(0)
                .putString("status", "NOT_A_STATUS");
        assertRawPreserved(invalidStatus);

        CompoundTag invalidArchive = validBoundTag();
        invalidArchive.getList("networks", Tag.TAG_COMPOUND).getCompound(0)
                .putUUID("archived_into", OTHER_NETWORK_ID);
        assertRawPreserved(invalidArchive);
    }

    @Test
    @DisplayName("关系校验失败在 putAll 之后发生，已解析记录可读但 raw 仍保留且拒写")
    void relationshipValidationFailureExposesParsedRecordsButPreservesRawTag() {
        CompoundTag corrupted = validBoundTag();
        corrupted.getList("networks", Tag.TAG_COMPOUND).getCompound(0)
                .putUUID("bound_ring", OTHER_RING_ID);
        CompoundTag expectedRaw = corrupted.copy();

        MaterialResonanceSavedData loaded = MaterialResonanceSavedData.load(corrupted, null);
        assertEquals(1, loaded.rings().size());
        assertEquals(1, loaded.networks().size());
        assertNotNull(loaded.ring(RING_ID));
        assertNotNull(loaded.network(NETWORK_ID));
        assertEquals(OTHER_RING_ID, loaded.network(NETWORK_ID).boundRingId());

        CompoundTag saved = loaded.save(new CompoundTag(), null);
        assertEquals(expectedRaw, saved);
        assertNotSame(corrupted, saved);
        assertThrows(IllegalStateException.class,
                () -> loaded.setRingResonance(RING_ID, RingResonance.empty()));
        assertThrows(IllegalStateException.class,
                () -> loaded.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A));

        corrupted.putString("mutated_after_load", "must-not-leak");
        CompoundTag savedAgain = loaded.save(new CompoundTag(), null);
        assertEquals(expectedRaw, savedAgain);
        assertFalse(savedAgain.contains("mutated_after_load"));
    }

    @Test
    @DisplayName("load 在解析前拒绝 null tag")
    void nullTagIsRejectedBeforePreservation() {
        assertThrows(NullPointerException.class, () -> MaterialResonanceSavedData.load(null, null));
    }
}
