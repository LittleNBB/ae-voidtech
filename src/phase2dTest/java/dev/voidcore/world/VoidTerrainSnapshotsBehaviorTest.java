package dev.voidcore.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 直接针对真实 {@link VoidTerrainSnapshots} 记账与编解码的行为测试。
 *
 * <p>只用真实 {@link CompoundTag}、{@link BlockPos} 与 vanilla 方块注册表，不创建世界、
 * 不接触存档、不运行 Gradle 之外的任何启动器；{@code @BeforeAll} 只在本文件内初始化
 * vanilla 静态注册表。用例直接调用生产记账方法 {@code write/remove/read/isErosion/key}，
 * 覆盖正负位置键、旧无标记 tag、带标记 tag、空气清理已有记录与缺记录 dirty 零次、
 * 非空气写入 dirty 一次、删除已有记录 dirty 一次与重复删除零次、独立位置、
 * vanilla 方块 NBT 往返及缺记录 AIR（且先于 holderLookup）。</p>
 *
 * <p>注意区分证据类型：本文件是<b>行为测试</b>，只证明 {@link VoidTerrainSnapshots} 本身。
 * {@code VoidTerrain} 中「世界 setBlock 失败不记账 / 不删除」的成功门禁与
 * {@code reinstateVoid} 纯方块写入路径属于<b>静态检查</b>证据，不在本测试内执行。</p>
 */
class VoidTerrainSnapshotsBehaviorTest {

    private static final String EROSION_FLAG = "voidcore:erosion";

    private static HolderGetter<Block> blocks;

    @BeforeAll
    static void bootstrapVanillaRegistry() throws Exception {
        ensureEmptyFmlModLists();
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        blocks = BuiltInRegistries.BLOCK.asLookup();
    }

    /**
     * 与既有 phase2d 夹具一致的静态注册表前置：只补齐空的 LoadingModList/ModList，
     * 不启动 FML 扫描。若 FML 类不在类路径上则退回纯 vanilla bootstrap（方块注册表足够）。
     */
    private static void ensureEmptyFmlModLists() {
        try {
            Class<?> loadingModList = Class.forName("net.neoforged.fml.loading.LoadingModList");
            loadingModList.getMethod("of", List.class, List.class, List.class, List.class, Map.class)
                    .invoke(null, List.of(), List.of(), List.of(), List.of(), Map.of());
            Class<?> modListClass = Class.forName("net.neoforged.fml.ModList");
            Object modList = modListClass.getMethod("of", List.class, List.class)
                    .invoke(null, List.of(), List.of());
            Field indexedMods = modListClass.getDeclaredField("indexedMods");
            indexedMods.setAccessible(true);
            indexedMods.set(modList, Map.of());
        } catch (ClassNotFoundException absentFml) {
            // 无 FML 类的运行时：vanilla Bootstrap 仍会注册 Blocks。
        } catch (ReflectiveOperationException unexpected) {
            throw new IllegalStateException("phase2d 测试夹具初始化失败", unexpected);
        }
    }

    @Test
    @DisplayName("正负坐标键均为 BlockPos.asLong() 的十进制字符串且互不覆盖")
    void keysUseDecimalAsLongForPositiveAndNegativePositions() {
        BlockPos positive = new BlockPos(1, 64, 3);
        BlockPos negative = new BlockPos(-1, 64, -3);
        BlockPos deepNegative = new BlockPos(-30000000, -64, -29999999);

        assertEquals(Long.toString(positive.asLong()), VoidTerrainSnapshots.key(positive));
        assertEquals(Long.toString(negative.asLong()), VoidTerrainSnapshots.key(negative));
        assertEquals(Long.toString(deepNegative.asLong()), VoidTerrainSnapshots.key(deepNegative));
        assertTrue(positive.asLong() > 0L, "正坐标 asLong 应为正");
        assertTrue(negative.asLong() < 0L, "负坐标 asLong 应为负");
        assertNotEquals(VoidTerrainSnapshots.key(positive), VoidTerrainSnapshots.key(negative));

        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState dirt = Blocks.DIRT.defaultBlockState();

        VoidTerrainSnapshots.write(records, positive, stone, false, dirty::incrementAndGet);
        VoidTerrainSnapshots.write(records, negative, dirt, true, dirty::incrementAndGet);

        assertEquals(2, dirty.get());
        assertEquals(2, records.size());
        assertTrue(records.contains(Long.toString(positive.asLong())));
        assertTrue(records.contains(Long.toString(negative.asLong())));
        assertEquals(stone, VoidTerrainSnapshots.read(records, positive, () -> blocks));
        assertEquals(dirt, VoidTerrainSnapshots.read(records, negative, () -> blocks));
        assertFalse(VoidTerrainSnapshots.isErosion(records, positive));
        assertTrue(VoidTerrainSnapshots.isErosion(records, negative));
    }

    @Test
    @DisplayName("非空气写入沿用 NbtUtils 原布局，dirty 恰好一次且无侵蚀标记")
    void nonAirWriteStoresVanillaLayoutAndNotifiesDirtyOnce() {
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        AtomicInteger lookups = new AtomicInteger();
        Supplier<HolderGetter<Block>> lookup = () -> {
            lookups.incrementAndGet();
            return blocks;
        };
        BlockState original = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.EAST)
                .setValue(StairBlock.HALF, Half.TOP);
        BlockPos pos = new BlockPos(7, -60, -9);

        VoidTerrainSnapshots.write(records, pos, original, false, dirty::incrementAndGet);

        assertEquals(1, dirty.get());
        assertEquals(1, records.size());
        String key = Long.toString(pos.asLong());
        assertTrue(records.contains(key));

        CompoundTag stored = records.getCompound(key);
        assertEquals(NbtUtils.writeBlockState(original), stored);
        assertFalse(stored.contains(EROSION_FLAG));
        assertFalse(VoidTerrainSnapshots.isErosion(stored));
        assertFalse(VoidTerrainSnapshots.isErosion(records, pos));

        assertEquals(original, VoidTerrainSnapshots.read(records, pos, lookup));
        assertEquals(1, lookups.get(), "已有记录解码时应查询 holderLookup");
        assertEquals(Direction.EAST, VoidTerrainSnapshots.read(records, pos, lookup).getValue(StairBlock.FACING));
        assertEquals(Half.TOP, VoidTerrainSnapshots.read(records, pos, lookup).getValue(StairBlock.HALF));
    }

    @Test
    @DisplayName("侵蚀写入附加 voidcore:erosion=true，读回原状态不被标记污染")
    void erosionWriteAddsMarkerAndReadsBackOriginalState() {
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        BlockPos pos = new BlockPos(-17, 63, 33);
        BlockState original = Blocks.GRASS_BLOCK.defaultBlockState();

        VoidTerrainSnapshots.write(records, pos, original, true, dirty::incrementAndGet);

        assertEquals(1, dirty.get());
        CompoundTag stored = records.getCompound(Long.toString(pos.asLong()));
        assertTrue(stored.getBoolean(EROSION_FLAG));
        CompoundTag expected = NbtUtils.writeBlockState(original);
        expected.putBoolean(EROSION_FLAG, true);
        assertEquals(expected, stored);
        assertTrue(VoidTerrainSnapshots.isErosion(stored));
        assertTrue(VoidTerrainSnapshots.isErosion(records, pos));
        assertEquals(original, VoidTerrainSnapshots.read(records, pos, () -> blocks));
    }

    @Test
    @DisplayName("旧无标记 tag 视为非侵蚀并可正常读回原状态")
    void legacyTagWithoutMarkerReadsAsNonErosion() {
        CompoundTag records = new CompoundTag();
        BlockPos pos = new BlockPos(2, 5, -6);
        BlockState stone = Blocks.STONE.defaultBlockState();
        CompoundTag legacy = NbtUtils.writeBlockState(stone);
        records.put(Long.toString(pos.asLong()), legacy);

        assertFalse(VoidTerrainSnapshots.isErosion(records, pos));
        assertFalse(VoidTerrainSnapshots.isErosion(records.getCompound(Long.toString(pos.asLong()))));
        assertEquals(stone, VoidTerrainSnapshots.read(records, pos, () -> blocks));
        assertEquals(legacy, records.getCompound(Long.toString(pos.asLong())));
    }

    @Test
    @DisplayName("已有数据中带 voidcore:erosion 标记的 tag 被识别为侵蚀且照常解码")
    void existingTaggedRecordIsReadAsErosion() {
        CompoundTag records = new CompoundTag();
        BlockPos pos = new BlockPos(-4, 12, 8);
        BlockState state = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.WEST)
                .setValue(StairBlock.HALF, Half.BOTTOM);
        CompoundTag tagged = NbtUtils.writeBlockState(state);
        tagged.putBoolean(EROSION_FLAG, true);
        records.put(Long.toString(pos.asLong()), tagged);

        assertTrue(VoidTerrainSnapshots.isErosion(records, pos));
        assertTrue(VoidTerrainSnapshots.isErosion(tagged));
        assertEquals(state, VoidTerrainSnapshots.read(records, pos, () -> blocks));
    }

    @Test
    @DisplayName("空气清理已有记录 dirty 一次，缺记录空气写入 dirty 零次")
    void airClearsExistingRecordAndMissingRecordDoesNotNotifyDirty() {
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        BlockPos existing = new BlockPos(3, 64, 3);
        BlockPos absent = new BlockPos(4, 64, 3);

        VoidTerrainSnapshots.write(records, existing, Blocks.DIRT.defaultBlockState(), false, dirty::incrementAndGet);
        assertEquals(1, dirty.get());
        assertTrue(records.contains(Long.toString(existing.asLong())));

        // 空气写入已有记录：原地删除记录并 dirty 一次
        VoidTerrainSnapshots.write(records, existing, Blocks.AIR.defaultBlockState(), false, dirty::incrementAndGet);
        assertEquals(2, dirty.get());
        assertFalse(records.contains(Long.toString(existing.asLong())));
        assertTrue(records.isEmpty());

        // 空气写入缺记录：不新增记录，也不触发 dirty
        VoidTerrainSnapshots.write(records, absent, Blocks.AIR.defaultBlockState(), true, dirty::incrementAndGet);
        assertEquals(2, dirty.get());
        assertTrue(records.isEmpty());
    }

    @Test
    @DisplayName("删除已有记录 dirty 一次，重复删除与删除缺记录均 dirty 零次")
    void removeNotifiesDirtyOnlyWhenRecordWasPresent() {
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        BlockPos pos = new BlockPos(-8, 20, 40);

        VoidTerrainSnapshots.write(records, pos, Blocks.STONE.defaultBlockState(), true, dirty::incrementAndGet);
        assertEquals(1, dirty.get());

        VoidTerrainSnapshots.remove(records, pos, dirty::incrementAndGet);
        assertEquals(2, dirty.get());
        assertFalse(records.contains(Long.toString(pos.asLong())));
        assertTrue(records.isEmpty());

        VoidTerrainSnapshots.remove(records, pos, dirty::incrementAndGet);
        assertEquals(2, dirty.get());
        VoidTerrainSnapshots.remove(records, new BlockPos(9, 20, 40), dirty::incrementAndGet);
        assertEquals(2, dirty.get());
    }

    @Test
    @DisplayName("相邻及同 xz 不同 y 的位置键各自独立，删除一格不影响其余")
    void independentPositionsKeepSeparateRecords() {
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        BlockPos a = new BlockPos(1, 64, 1);
        BlockPos b = new BlockPos(1, 65, 1);
        BlockPos c = new BlockPos(-1, 64, 1);
        BlockState sa = Blocks.STONE.defaultBlockState();
        BlockState sb = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, Direction.NORTH)
                .setValue(StairBlock.HALF, Half.TOP);
        BlockState sc = Blocks.DIRT.defaultBlockState();

        VoidTerrainSnapshots.write(records, a, sa, false, dirty::incrementAndGet);
        VoidTerrainSnapshots.write(records, b, sb, true, dirty::incrementAndGet);
        VoidTerrainSnapshots.write(records, c, sc, false, dirty::incrementAndGet);

        assertEquals(3, dirty.get());
        assertEquals(3, records.size());
        assertEquals(sa, VoidTerrainSnapshots.read(records, a, () -> blocks));
        assertEquals(sb, VoidTerrainSnapshots.read(records, b, () -> blocks));
        assertEquals(sc, VoidTerrainSnapshots.read(records, c, () -> blocks));
        assertFalse(VoidTerrainSnapshots.isErosion(records, a));
        assertTrue(VoidTerrainSnapshots.isErosion(records, b));
        assertFalse(VoidTerrainSnapshots.isErosion(records, c));

        VoidTerrainSnapshots.remove(records, b, dirty::incrementAndGet);
        assertEquals(4, dirty.get());
        assertEquals(2, records.size());
        assertEquals(sa, VoidTerrainSnapshots.read(records, a, () -> blocks));
        assertEquals(sc, VoidTerrainSnapshots.read(records, c, () -> blocks));
        assertEquals(Blocks.AIR.defaultBlockState(), VoidTerrainSnapshots.read(records, b, () -> blocks));
    }

    @Test
    @DisplayName("缺记录返回 AIR，且先于 holderLookup 查询直接返回")
    void missingRecordReturnsAirBeforeTouchingHolderLookup() {
        CompoundTag records = new CompoundTag();
        BlockPos absent = new BlockPos(100, 64, 100);
        Supplier<HolderGetter<Block>> forbiddenLookup = () -> {
            throw new AssertionError("缺记录时不应查询 holderLookup");
        };

        assertEquals(Blocks.AIR.defaultBlockState(),
                VoidTerrainSnapshots.read(records, absent, forbiddenLookup));
        assertEquals(Blocks.AIR.defaultBlockState(),
                VoidTerrainSnapshots.read(null, absent, forbiddenLookup));
    }

    @Test
    @DisplayName("损坏记录解码抛 RuntimeException 时回退为 null 而不外抛")
    void malformedRecordReturnsNullInsteadOfThrowing() {
        CompoundTag records = new CompoundTag();
        BlockPos pos = new BlockPos(5, 60, 5);
        CompoundTag broken = new CompoundTag();
        broken.putString("Name", "not a valid resource location!");
        records.put(Long.toString(pos.asLong()), broken);

        assertNull(VoidTerrainSnapshots.read(records, pos, () -> blocks));
    }
}
