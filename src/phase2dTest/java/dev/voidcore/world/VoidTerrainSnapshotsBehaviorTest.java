package dev.voidcore.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
import net.minecraft.world.level.Level;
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
 * <p>本文件同时覆盖 {@link VoidTerrain} 的窄写入令牌（精确世界实例/不可变位置/预期新状态、
 * 一次消费、消费后留栈至 finally、嵌套独立与异常关闭）及写入成功门禁提交帮助方法
 * {@code commitWriteSnapshot}/{@code commitRestoreSnapshot} 的失败不记账/不删除、dirty 一致性。
 * 令牌测试通过既有 phase2d 夹具的真实 {@code Level} 子类执行包内 {@code Level} 重载；
 * 真实服务端 {@code ServerLevel.setBlock}、Mixin 注入与最终世界守卫仍不属于本测试的可执行范围，
 * 由后继唯一构建/运行窗口取证。</p>
 *
 * <p>产品状态说明：所有者 e2005 已确认自然转化与生物位置静止为现行 CONFIRMED 目标；本文件只验证
 * 令牌与快照记账，不代表自然/生物路径已实现。当前谓词与自然路径的精确修订待架构 142 附录。</p>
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

    @Test
    @DisplayName("令牌精确匹配世界实例、不可变位置与新状态，只消费栈顶一次")
    void internalWriteTokenBindsExactWorldPositionStateAndConsumesOnce() throws Exception {
        Level levelA = newFakeLevel();
        Level levelB = newFakeLevel();
        BlockPos pos = new BlockPos(4, 64, -7);
        BlockState expected = Blocks.STONE.defaultBlockState();
        BlockState other = Blocks.DIRT.defaultBlockState();

        try (VoidTerrain.InternalWrite token = VoidTerrain.beginInternalWrite(
                levelA, pos, expected, VoidTerrain.WritePurpose.WAND)) {
            assertEquals(VoidTerrain.WritePurpose.WAND, token.purpose());
            assertFalse(token.consumed());
            assertFalse(VoidTerrain.consumeInternalWrite(levelB, pos, expected), "不同世界实例不得匹配");
            assertFalse(VoidTerrain.consumeInternalWrite(levelA, pos.above(), expected), "不同位置不得匹配");
            assertFalse(VoidTerrain.consumeInternalWrite(levelA, pos, other), "不同新状态不得匹配");
            assertFalse(token.consumed(), "不匹配不得标记已消费");
            assertTrue(VoidTerrain.consumeInternalWrite(levelA, new BlockPos(pos), expected));
            assertTrue(token.consumed());
            assertFalse(VoidTerrain.consumeInternalWrite(levelA, pos, expected), "一次消费后不得再次消费");
        }
        assertFalse(VoidTerrain.consumeInternalWrite(levelA, pos, expected), "关闭后令牌应已出栈");
    }

    @Test
    @DisplayName("令牌保存不可变位置副本，可变 BlockPos 后续变化不影响匹配")
    void internalWriteTokenStoresImmutablePositionCopy() throws Exception {
        Level level = newFakeLevel();
        BlockState expected = Blocks.COBBLESTONE.defaultBlockState();
        BlockPos.MutableBlockPos mutable = new BlockPos.MutableBlockPos(1, 2, 3);

        try (VoidTerrain.InternalWrite token = VoidTerrain.beginInternalWrite(
                level, mutable, expected, VoidTerrain.WritePurpose.EROSION_EXPANSION)) {
            mutable.set(9, 9, 9);
            assertFalse(VoidTerrain.consumeInternalWrite(level, mutable, expected), "变化后的可变位置不匹配");
            assertTrue(VoidTerrain.consumeInternalWrite(level, new BlockPos(1, 2, 3), expected));
            assertTrue(token.consumed());
        }
    }

    @Test
    @DisplayName("嵌套令牌各自独立，内层消费后留栈至关闭，关闭幂等且不泄漏")
    void nestedInternalWriteTokensAreIndependentAndCloseIdempotently() throws Exception {
        Level level = newFakeLevel();
        BlockPos pos = new BlockPos(8, 70, 8);
        BlockState outerState = Blocks.STONE.defaultBlockState();
        BlockState innerState = Blocks.OAK_PLANKS.defaultBlockState();

        try (VoidTerrain.InternalWrite outer = VoidTerrain.beginInternalWrite(
                level, pos, outerState, VoidTerrain.WritePurpose.EROSION_RETRACTION)) {
            try (VoidTerrain.InternalWrite inner = VoidTerrain.beginInternalWrite(
                    level, pos, innerState, VoidTerrain.WritePurpose.EROSION_RECOVERY)) {
                assertEquals(VoidTerrain.WritePurpose.EROSION_RETRACTION, outer.purpose());
                assertEquals(VoidTerrain.WritePurpose.EROSION_RECOVERY, inner.purpose());
                assertFalse(VoidTerrain.consumeInternalWrite(level, pos, outerState), "内层在栈顶时外层不可消费");
                assertTrue(VoidTerrain.consumeInternalWrite(level, pos, innerState));
                assertFalse(VoidTerrain.consumeInternalWrite(level, pos, outerState), "内层未关闭前外层仍不可消费");
                inner.close();
                inner.close();
                assertTrue(VoidTerrain.consumeInternalWrite(level, pos, outerState), "内层关闭后外层可独立消费");
                assertFalse(VoidTerrain.consumeInternalWrite(level, pos, outerState));
            }
        }
        assertFalse(VoidTerrain.consumeInternalWrite(level, pos, outerState), "全部关闭后栈应清空");
    }

    @Test
    @DisplayName("异常路径由 finally 关闭令牌，不遗留可消费栈项")
    void internalWriteTokenClosesOnExceptionalExit() throws Exception {
        Level level = newFakeLevel();
        BlockPos pos = new BlockPos(-3, 40, 12);
        BlockState expected = Blocks.DIRT.defaultBlockState();

        try {
            try (VoidTerrain.InternalWrite ignored = VoidTerrain.beginInternalWrite(
                    level, pos, expected, VoidTerrain.WritePurpose.WAND)) {
                throw new IllegalStateException("simulated write failure");
            }
        } catch (IllegalStateException expectedFailure) {
            assertEquals("simulated write failure", expectedFailure.getMessage());
        }
        assertFalse(VoidTerrain.consumeInternalWrite(level, pos, expected));
    }

    @Test
    @DisplayName("写入失败不提交快照或 dirty，模拟 HEAD 消费后令牌仍保持一次性")
    void failedWriteLeavesSnapshotAndDirtyUntouched() throws Exception {
        Level level = newFakeLevel();
        BlockPos pos = new BlockPos(2, 64, 2);
        BlockState original = Blocks.STONE.defaultBlockState();
        BlockState target = Blocks.DIRT.defaultBlockState();
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        AtomicInteger recordLookups = new AtomicInteger();

        try (VoidTerrain.InternalWrite token = VoidTerrain.beginInternalWrite(
                level, pos, target, VoidTerrain.WritePurpose.WAND)) {
            assertTrue(VoidTerrain.consumeInternalWrite(level, pos, target), "守卫在 HEAD 先消费精确令牌");
            assertTrue(token.consumed());
            // 模拟随后真实世界写入被拒绝/失败：令牌已消费并在 finally 关闭，不进入快照提交。
        }
        assertFalse(VoidTerrain.consumeInternalWrite(level, pos, target), "失败写入同样消耗一次性令牌");
        assertFalse(VoidTerrain.commitWriteSnapshot(false, () -> {
            recordLookups.incrementAndGet();
            return records;
        }, pos, original, true, dirty::incrementAndGet));
        assertEquals(0, recordLookups.get(), "失败时不得读取/创建区块附件");
        assertEquals(0, dirty.get());
        assertTrue(records.isEmpty());
    }

    @Test
    @DisplayName("世界写入成功后提交写快照与移除快照才更新附件和 dirty，失败时保留原快照")
    void snapshotCommitGateUpdatesOnlyAfterSuccessfulWrite() {
        CompoundTag records = new CompoundTag();
        AtomicInteger dirty = new AtomicInteger();
        BlockPos pos = new BlockPos(6, 64, 6);
        BlockState original = Blocks.GRASS_BLOCK.defaultBlockState();

        assertTrue(VoidTerrain.commitWriteSnapshot(true, () -> records, pos, original, true,
                dirty::incrementAndGet));
        assertEquals(1, dirty.get());
        assertTrue(VoidTerrainSnapshots.isErosion(records, pos));
        assertEquals(original, VoidTerrainSnapshots.read(records, pos, () -> blocks));

        assertFalse(VoidTerrain.commitWriteSnapshot(false, () -> records, pos, original, true,
                dirty::incrementAndGet));
        assertEquals(1, dirty.get());
        assertTrue(VoidTerrainSnapshots.isErosion(records, pos), "失败写入不得覆盖或清除既有快照");

        assertFalse(VoidTerrain.commitRestoreSnapshot(false, records, pos, dirty::incrementAndGet));
        assertEquals(1, dirty.get());
        assertTrue(VoidTerrainSnapshots.isErosion(records, pos), "还原失败不得移除快照");

        assertTrue(VoidTerrain.commitRestoreSnapshot(true, records, pos, dirty::incrementAndGet));
        assertEquals(2, dirty.get());
        assertFalse(records.contains(Long.toString(pos.asLong())));
        assertTrue(VoidTerrain.commitRestoreSnapshot(true, null, pos, dirty::incrementAndGet));
        assertEquals(2, dirty.get(), "无附件记录时还原成功不触发 dirty");
    }

    private static Level newFakeLevel() throws Exception {
        Class<?> fixtures = Class.forName("dev.voidcore.phase2d.MinecraftTestFixtures");
        Method newFakeLevel = fixtures.getDeclaredMethod("newFakeLevel");
        newFakeLevel.setAccessible(true);
        return (Level) newFakeLevel.invoke(null);
    }
}
