package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.datafixers.DataFixer;
import dev.voidcore.resonance.network.MaterialResonanceSavedData;
import dev.voidcore.resonance.traits.MaterialResonance;
import dev.voidcore.resonance.traits.RingResonance;
import dev.voidcore.resonance.traits.TraitSlot;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.neoforged.neoforge.common.IOUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * WS-01 真实 {@link DimensionDataStorage} 临时目录自动化测试。
 *
 * <p>目的：在 JUnit 管理的临时目录上构造真实目标版本 {@link DimensionDataStorage}
 * （MC 1.21.1 / NeoForge 21.1.249），以真实 {@link MaterialResonanceSavedData#factory()}
 * 与 {@link MaterialResonanceSavedData#DATA_NAME} 完成真实磁盘保存与新实例重载，验证：</p>
 * <ul>
 *   <li>公开 mutator 改变网络、成员、绑定与环配置后 {@code isDirty()} 为真，
 *       {@code storage.save()} 落盘，同目录全新 {@code DimensionDataStorage} 实例重载后
 *       网络、环、绑定、配置一致；</li>
 *   <li>未知 schema 与损坏 raw 实例经真实 {@code load}/factory 进入 {@code DataStorage}，
 *       保存与新实例重载后仍不可写（依赖已核定的 {@code isWritable()} 纯查询），原始 NBT
 *       逻辑内容保留；raw 实例由 load 构造后不置脏，测试显式调用 {@code setDirty()}
 *       作为落盘前置并明确记录；</li>
 *   <li>正常文件在 {@code dirty=false} 的保存周期前后文件哈希保持（目标 API 的
 *       {@code SavedData.save(File, HolderLookup.Provider)} 在未置脏时直接返回）；</li>
 *   <li>raw 重编码写盘的字节结果只据实记录（日志输出前后 SHA-256 与相等标记），
 *       不作字节相等的伪造断言；逻辑 NBT 内容保留单独断言。</li>
 * </ul>
 *
 * <p>边界：复用包内 {@link MinecraftTestFixtures#ensureMinecraft()} 取得注册表
 * {@link HolderLookup.Provider}，不修改夹具或 {@code build.gradle}；不启动 FML/游戏/服务器，
 * 不覆盖 {@code MaterialResonanceSavedData.get(MinecraftServer)}/overworld 路由、真实 Grid
 * 回调或玩家存档重启。目标版本的 {@code SavedData.save(File, provider)} 经 NeoForge
 * {@link IOUtilities#withIOWorker(Runnable)} 异步写盘（gzip 压缩 + 原子替换）并立即清除
 * dirty；测试每次保存/读盘后调用 {@link IOUtilities#waitUntilIOWorkerComplete()} 等待 I/O
 * 完成，再计算哈希或读取文件。全部断言均为真实磁盘保存 + 新实例读取，不使用 assumption
 * 或忽略掩盖 DataStorage 路径。</p>
 */
class MaterialResonanceDataStorageTest {

    private static final UUID CORE_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID CORE_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID NETWORK_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID RING_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID OTHER_RING_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final String MATERIAL_IRON = "minecraft:iron";
    private static final String MATERIAL_COPPER = "minecraft:copper";

    private static HolderLookup.Provider provider;
    private static DataFixer dataFixer;

    @TempDir
    Path tempDir;

    @BeforeAll
    static void bootstrap() throws Exception {
        provider = MinecraftTestFixtures.ensureMinecraft();
        dataFixer = DataFixers.getDataFixer();
    }

    @Test
    @DisplayName("真实 DataStorage：公开 mutator 置脏、保存落盘、同目录新实例重载后网络/环/绑定/配置一致")
    void mutatorsMarkDirtySaveToDiskAndReloadIntoFreshInstance() throws Exception {
        DimensionDataStorage storage = newStorage();
        MaterialResonanceSavedData data = storage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        assertNotNull(data);
        assertFalse(data.isDirty(), "新建空 SavedData 初始不应置脏");
        saveAndWait(storage);
        assertFalse(Files.exists(dataFile()), "dirty=false 的空数据保存周期不应创建 .dat 文件");

        // 1. 网络：createNetwork 置脏并落盘。
        MaterialResonanceSavedData.NetworkSnapshot created =
                data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        assertTrue(data.isDirty(), "createNetwork 后 isDirty() 必须为 true");
        assertEquals(NETWORK_ID, created.id());
        assertEquals(Set.of(CORE_A), created.members());
        assertEquals(CORE_A, created.rootCoreId());
        assertNull(created.boundRingId());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, created.status());
        assertEquals("", created.diagnostic());
        assertTrue(created.research().isEmpty());
        assertEquals(1L, created.creationOrdinal());
        saveAndWait(storage);
        assertFalse(data.isDirty(), "storage.save() 后 dirty 应复位为 false");
        assertTrue(Files.isRegularFile(dataFile()), "createNetwork 保存后必须生成 .dat 文件");

        MaterialResonanceSavedData afterCreate = loadFreshFromDisk();
        assertNotSame(data, afterCreate, "重载必须来自同目录全新 DataStorage 实例");
        assertFalse(afterCreate.isDirty(), "重载正常实例初始不置脏");
        assertTrue(afterCreate.isWritable(), "正常重载实例应可写");
        assertEquals(created, afterCreate.network(NETWORK_ID), "新实例应读到已保存网络");
        assertTrue(afterCreate.rings().isEmpty());

        // 2. 环配置：setRingResonance 置脏并落盘。
        RingResonance resonance = sampleResonance();
        MaterialResonanceSavedData.RingSnapshot configured =
                data.setRingResonance(RING_ID, resonance);
        assertTrue(data.isDirty(), "setRingResonance 后 isDirty() 必须为 true");
        assertNull(configured.boundNetworkId());
        assertEquals(0L, configured.bindOrdinal());
        assertEquals(resonance, configured.resonance());
        saveAndWait(storage);
        assertFalse(data.isDirty(), "配置保存后 dirty 应复位");

        MaterialResonanceSavedData afterConfig = loadFreshFromDisk();
        assertFalse(afterConfig.isDirty());
        MaterialResonanceSavedData.RingSnapshot reloadedConfig = afterConfig.ring(RING_ID);
        assertNotNull(reloadedConfig, "新实例应读到已保存环记录");
        assertEquals(resonance, reloadedConfig.resonance(), "环配置应随磁盘重载保留");
        assertNull(reloadedConfig.boundNetworkId());
        assertEquals(0L, reloadedConfig.bindOrdinal());
        assertEquals(created, afterConfig.network(NETWORK_ID));

        // 3. 绑定：bindRing 置脏并落盘。
        MaterialResonanceSavedData.NetworkSnapshot bound = data.bindRing(NETWORK_ID, RING_ID);
        assertTrue(data.isDirty(), "bindRing 后 isDirty() 必须为 true");
        assertEquals(RING_ID, bound.boundRingId());
        saveAndWait(storage);
        assertFalse(data.isDirty(), "绑定保存后 dirty 应复位");

        MaterialResonanceSavedData afterBind = loadFreshFromDisk();
        assertFalse(afterBind.isDirty());
        MaterialResonanceSavedData.NetworkSnapshot reloadedBoundNetwork =
                afterBind.network(NETWORK_ID);
        MaterialResonanceSavedData.RingSnapshot reloadedBoundRing = afterBind.ring(RING_ID);
        assertNotNull(reloadedBoundNetwork);
        assertNotNull(reloadedBoundRing);
        assertEquals(RING_ID, reloadedBoundNetwork.boundRingId());
        assertEquals(NETWORK_ID, reloadedBoundRing.boundNetworkId());
        assertEquals(2L, reloadedBoundRing.bindOrdinal(),
                "createNetwork 占 ordinal 1 后，bindRing 应分配 ordinal 2");
        assertEquals(resonance, reloadedBoundRing.resonance(), "绑定重载后配置保持一致");

        // 4. 成员：updateMembers 置脏并落盘。
        MaterialResonanceSavedData.NetworkSnapshot updated =
                data.updateMembers(NETWORK_ID, Set.of(CORE_A, CORE_B), CORE_A, true);
        assertTrue(data.isDirty(), "updateMembers 后 isDirty() 必须为 true");
        assertEquals(Set.of(CORE_A, CORE_B), updated.members());
        assertEquals(CORE_A, updated.rootCoreId());
        assertEquals(RING_ID, updated.boundRingId());
        assertEquals(MaterialResonanceSavedData.NetworkStatus.VALID, updated.status());
        assertEquals("", updated.diagnostic());
        assertTrue(updated.research().isEmpty());
        saveAndWait(storage);
        assertFalse(data.isDirty(), "成员保存后 dirty 应复位");

        MaterialResonanceSavedData afterMembers = loadFreshFromDisk();
        assertNotSame(data, afterMembers);
        assertFalse(afterMembers.isDirty(), "重载后未变更时 isDirty() 应为 false");
        assertEquals(1, afterMembers.networks().size());
        assertEquals(1, afterMembers.rings().size());
        assertEquals(updated, afterMembers.network(NETWORK_ID), "网络、成员与绑定重载一致");
        MaterialResonanceSavedData.RingSnapshot finalRing = afterMembers.ring(RING_ID);
        assertNotNull(finalRing);
        assertEquals(NETWORK_ID, finalRing.boundNetworkId());
        assertEquals(2L, finalRing.bindOrdinal());
        assertEquals(resonance, finalRing.resonance(), "环配置重载一致");
        assertEquals(data.save(new CompoundTag(), provider),
                afterMembers.save(new CompoundTag(), provider), "磁盘重载后保存形状应一致");
        assertEquals(data.save(new CompoundTag(), provider), readDiskPayload(dataFile()),
                "磁盘 data 负载应与当前保存结果逻辑一致");
    }

    @Test
    @DisplayName("正常文件在 dirty=false 保存周期前后哈希保持，新实例重载不置脏")
    void cleanSaveCycleKeepsNormalFileHash() throws Exception {
        DimensionDataStorage storage = newStorage();
        MaterialResonanceSavedData data = storage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        data.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        data.setRingResonance(RING_ID, sampleResonance());
        data.bindRing(NETWORK_ID, RING_ID);
        data.updateMembers(NETWORK_ID, Set.of(CORE_A, CORE_B), CORE_A, true);
        assertTrue(data.isDirty());
        saveAndWait(storage);
        assertFalse(data.isDirty());

        Path file = dataFile();
        assertTrue(Files.isRegularFile(file), "首次保存后必须存在 .dat 文件");
        String hashAfterWrite = sha256(file);
        long sizeAfterWrite = Files.size(file);

        // 目标 API 的 SavedData.save(File, provider) 在 isDirty()==false 时直接返回，不重写文件。
        saveAndWait(storage);
        assertEquals(hashAfterWrite, sha256(file),
                "正常文件在 dirty=false 保存周期前后 SHA-256 必须保持");
        assertEquals(sizeAfterWrite, Files.size(file),
                "正常文件在 dirty=false 保存周期前后字节数必须保持");

        DimensionDataStorage reloadStorage = newStorage();
        MaterialResonanceSavedData reloaded = reloadStorage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        assertNotSame(data, reloaded);
        assertFalse(reloaded.isDirty(), "新实例重载正常文件后 isDirty() 应为 false");
        assertTrue(reloaded.isWritable(), "正常文件重载后可写");
        assertEquals(data.network(NETWORK_ID), reloaded.network(NETWORK_ID));
        assertEquals(data.ring(RING_ID), reloaded.ring(RING_ID));

        saveAndWait(reloadStorage);
        assertEquals(hashAfterWrite, sha256(file),
                "新实例 dirty=false 保存周期前后正常文件哈希保持");
    }

    @Test
    @DisplayName("未知 schema raw 经真实 factory 入 DataStorage，保存与新实例重载后不可写且逻辑内容保留")
    void unknownSchemaRawIsPreservedAcrossRealDiskRoundTrip() throws Exception {
        assertRawRoundTripPreserved(unknownSchemaRaw());
    }

    @Test
    @DisplayName("损坏 raw 经真实 load 入 DataStorage，保存与新实例重载后不可写且逻辑内容保留")
    void corruptedRawIsPreservedAcrossRealDiskRoundTrip() throws Exception {
        assertRawRoundTripPreserved(corruptedSchemaOneRaw());
    }

    @Test
    @DisplayName("raw 重编码文件字节结果只据实记录，不伪造字节相等断言，逻辑内容保持")
    void rawReencodingByteResultIsRecordedWithoutAssertion() throws Exception {
        CompoundTag expectedRaw = unknownSchemaRaw();
        MaterialResonanceSavedData raw = MaterialResonanceSavedData.factory()
                .deserializer().apply(expectedRaw.copy(), provider);
        assertNotNull(raw);
        assertFalse(raw.isWritable());
        assertFalse(raw.isDirty(), "真实 factory/load 创建的 raw 实例初始不置脏");

        DimensionDataStorage storage = newStorage();
        storage.set(MaterialResonanceSavedData.DATA_NAME, raw);
        raw.setDirty();
        saveAndWait(storage);
        Path file = dataFile();
        assertTrue(Files.isRegularFile(file), "raw 实例显式置脏保存后必须生成 .dat 文件");
        String firstHash = sha256(file);

        DimensionDataStorage reloadStorage = newStorage();
        MaterialResonanceSavedData reloaded = reloadStorage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        assertFalse(reloaded.isWritable());
        assertEquals(expectedRaw, reloaded.save(new CompoundTag(), provider));

        // raw 内容再次经真实 DataStorage 显式置脏重编码写盘；字节结果只记录，不断言相等或不相等。
        reloaded.setDirty();
        assertTrue(reloaded.isDirty());
        saveAndWait(reloadStorage);
        String secondHash = sha256(file);
        System.out.println("[WS01-DS] raw re-encode byte observation: firstSha256=" + firstHash
                + " secondSha256=" + secondHash + " bytesEqual=" + firstHash.equals(secondHash));
        assertEquals(expectedRaw, readDiskPayload(file), "重编码写盘后 raw 逻辑内容保持");

        DimensionDataStorage thirdStorage = newStorage();
        MaterialResonanceSavedData thirdReload = thirdStorage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        assertNotSame(reloaded, thirdReload);
        assertFalse(thirdReload.isWritable(), "raw 重编码后新实例仍不可写");
        assertEquals(expectedRaw, thirdReload.save(new CompoundTag(), provider),
                "raw 重编码后新实例逻辑内容保持");
    }

    private void assertRawRoundTripPreserved(CompoundTag rawTag) throws Exception {
        CompoundTag expectedRaw = rawTag.copy();
        // 经真实 factory.deserializer()（即生产 MaterialResonanceSavedData.load）得到 raw 实例。
        MaterialResonanceSavedData raw = MaterialResonanceSavedData.factory()
                .deserializer().apply(expectedRaw.copy(), provider);
        assertNotNull(raw);
        assertFalse(raw.isWritable(), "raw 实例必须报告不可写");
        assertFalse(raw.isDirty(), "真实 load/factory 创建的 raw 实例初始不置脏");
        assertEquals(expectedRaw, raw.save(new CompoundTag(), provider),
                "raw 内存 save 应原样返回逻辑内容");

        DimensionDataStorage storage = newStorage();
        storage.set(MaterialResonanceSavedData.DATA_NAME, raw);
        // 落盘前置记录：factory/load 返回的 raw 实例不置脏，而目标 SavedData.save(File, provider)
        // 仅在 isDirty()==true 时写文件；因此必须在测试中显式 setDirty() 才能让 DataStorage 落盘 raw。
        raw.setDirty();
        assertTrue(raw.isDirty(), "raw 实例落盘前显式置脏");
        saveAndWait(storage);
        assertFalse(raw.isDirty(), "保存后 raw 实例 dirty 复位");
        assertFalse(raw.isWritable(), "保存后 raw 实例仍不可写");

        Path file = dataFile();
        assertTrue(Files.isRegularFile(file), "raw 实例置脏保存后必须生成 .dat 文件");
        assertEquals(expectedRaw, readDiskPayload(file), "磁盘 data 负载必须保留 raw 逻辑内容");

        DimensionDataStorage reloadStorage = newStorage();
        MaterialResonanceSavedData reloaded = reloadStorage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        assertNotSame(raw, reloaded, "新 DataStorage 实例必须经真实读盘重建 raw 实例");
        assertFalse(reloaded.isWritable(), "新实例重载 raw 后仍不可写");
        assertFalse(reloaded.isDirty(), "新实例重载 raw 后不置脏");
        assertEquals(expectedRaw, reloaded.save(new CompoundTag(), provider),
                "新实例重载后 raw NBT 逻辑内容保留");
        assertThrows(IllegalStateException.class,
                () -> reloaded.createNetwork(UUID.randomUUID(), Set.of(CORE_A), CORE_A),
                "raw 实例必须拒绝 mutator");
        assertThrows(IllegalStateException.class,
                () -> reloaded.updateMembers(NETWORK_ID, Set.of(CORE_A), CORE_A, true),
                "raw 实例必须拒绝 updateMembers");
    }

    private DimensionDataStorage newStorage() {
        return new DimensionDataStorage(tempDir.toFile(), dataFixer, provider);
    }

    private MaterialResonanceSavedData loadFreshFromDisk() {
        DimensionDataStorage freshStorage = newStorage();
        MaterialResonanceSavedData loaded = freshStorage.computeIfAbsent(
                MaterialResonanceSavedData.factory(), MaterialResonanceSavedData.DATA_NAME);
        IOUtilities.waitUntilIOWorkerComplete();
        return loaded;
    }

    private static void saveAndWait(DimensionDataStorage storage) {
        storage.save();
        // 目标 NeoForge 的 SavedData.save(File, provider) 通过 IOUtilities.withIOWorker 异步写盘，
        // 必须等待工作线程完成后再计算哈希或读取文件。
        IOUtilities.waitUntilIOWorkerComplete();
    }

    private Path dataFile() {
        return tempDir.resolve(MaterialResonanceSavedData.DATA_NAME + ".dat");
    }

    private static CompoundTag readDiskPayload(Path file) throws IOException {
        try (InputStream input = Files.newInputStream(file)) {
            CompoundTag root = NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap());
            return root.getCompound("data");
        }
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                if (read > 0) {
                    digest.update(buffer, 0, read);
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static RingResonance sampleResonance() {
        MaterialResonance ironResonance = new MaterialResonance(List.of(
                new TraitSlot("focus", 0.25D, TraitSlot.Lock.TYPE),
                new TraitSlot("stability", 0.5D, TraitSlot.Lock.FULL)));
        return new RingResonance(Map.of(
                MATERIAL_IRON, ironResonance,
                MATERIAL_COPPER, MaterialResonance.empty(MaterialResonance.ArrayTier.MK1)));
    }

    private static CompoundTag unknownSchemaRaw() {
        CompoundTag raw = new CompoundTag();
        raw.putInt("schema_version", 2);
        raw.putLong("next_ordinal", 7L);
        raw.putString("future_field", "keep-me");
        raw.putInt("future_version", 99);
        ListTag opaqueList = new ListTag();
        opaqueList.add(StringTag.valueOf("opaque-entry"));
        raw.put("future_list", opaqueList);
        CompoundTag nested = new CompoundTag();
        nested.putByte("flags", (byte) 3);
        nested.putDouble("ratio", 1.5D);
        raw.put("future_nested", nested);
        return raw;
    }

    private static CompoundTag corruptedSchemaOneRaw() {
        MaterialResonanceSavedData valid = MaterialResonanceSavedData.create();
        valid.createNetwork(NETWORK_ID, Set.of(CORE_A), CORE_A);
        valid.setRingResonance(RING_ID, sampleResonance());
        valid.bindRing(NETWORK_ID, RING_ID);
        CompoundTag raw = valid.save(new CompoundTag(), provider);
        // 破坏双向绑定关系：网络引用不存在的 OTHER_RING_ID，真实 load 的关系校验将失败并保留 raw。
        raw.getList("networks", Tag.TAG_COMPOUND).getCompound(0)
                .putUUID("bound_ring", OTHER_RING_ID);
        raw.putString("nonstandard_note", "must-survive-raw");
        return raw;
    }
}
