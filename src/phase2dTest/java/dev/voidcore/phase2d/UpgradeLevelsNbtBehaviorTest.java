package dev.voidcore.phase2d;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import dev.voidcore.logic.UpgradeLevels;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 直接针对真实 {@link UpgradeLevels} 的 NBT 与核心物品等级恢复行为测试。
 *
 * <p>测试只使用真实 Minecraft NBT 类型和内存字节流，不接触存档文件、不启动游戏；
 * 所有期望值都来自当前已确认的 {@code save/load/loadFromItem} 行为。</p>
 */
class UpgradeLevelsNbtBehaviorTest {

    private static final ResourceLocation BANDWIDTH = ResourceLocation.parse("voidcore:bandwidth");
    private static final ResourceLocation CONTACT = ResourceLocation.parse("voidcore:contact");
    private static final ResourceLocation OUTPUT = ResourceLocation.parse("voidcore:output");
    private static final ResourceLocation IDLE = ResourceLocation.parse("voidcore:idle");
    private static final ResourceLocation AE_EXTRACT = ResourceLocation.parse("voidcore:ae_extract");
    private static final ResourceLocation FLUID_INPUT = ResourceLocation.parse("voidcore:fluid_input");

    private static UpgradeLevels levelsWith(Map<String, Integer> entries) {
        UpgradeLevels levels = UpgradeLevels.empty();
        for (Map.Entry<String, Integer> entry : entries.entrySet()) {
            levels.setLevel(ResourceLocation.parse(entry.getKey()), entry.getValue());
        }
        return levels;
    }

    private static Map<String, Integer> rawInts(CompoundTag tag) {
        Map<String, Integer> result = new LinkedHashMap<>();
        for (String key : tag.getAllKeys()) {
            result.put(key, tag.getInt(key));
        }
        return result;
    }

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

    @Test
    @DisplayName("save 只写出 upg2 复合键，真实未压缩 NBT 往返后 load 恢复原等级")
    void saveUsesSingleUpg2CompoundAndRoundTripsThroughRealNbt() throws IOException {
        UpgradeLevels original = levelsWith(Map.of(
                "voidcore:bandwidth", 3,
                "voidcore:contact", 1,
                "voidcore:fluid_input", 2));

        CompoundTag saved = original.save();
        assertEquals(Set.of("upg2"), saved.getAllKeys());
        CompoundTag inner = saved.getCompound("upg2");
        assertEquals(Tag.TAG_COMPOUND, inner.getId());
        assertEquals(Map.of("voidcore:bandwidth", 3, "voidcore:contact", 1, "voidcore:fluid_input", 2),
                rawInts(inner));

        CompoundTag decoded = uncompressedRoundTrip(saved);
        assertEquals(saved, decoded);
        UpgradeLevels loaded = UpgradeLevels.load(decoded);
        assertEquals(original.asMap(), loaded.asMap());
        assertEquals(3, loaded.levelOf(BANDWIDTH));
        assertEquals(1, loaded.levelOf(CONTACT));
        assertEquals(2, loaded.levelOf(FLUID_INPUT));
        assertTrue(loaded.isUnlocked(BANDWIDTH));
    }

    @Test
    @DisplayName("真实压缩 NBT 往返后的物品 upg2 内层 tag 可由 loadFromItem 恢复")
    void loadFromItemRestoresInnerTagAfterCompressedNbtRoundTrip() throws IOException {
        UpgradeLevels original = levelsWith(Map.of(
                "voidcore:bandwidth", 4,
                "voidcore:ae_extract", 1));
        CompoundTag saved = original.save();
        CompoundTag decodedWrapper = compressedRoundTrip(saved);
        assertEquals(saved, decodedWrapper);

        CompoundTag itemLevelsNew = decodedWrapper.getCompound("upg2");
        UpgradeLevels restored = UpgradeLevels.loadFromItem(itemLevelsNew, null);

        assertEquals(original.asMap(), restored.asMap());
        assertEquals(Map.of(BANDWIDTH, 4, AE_EXTRACT, 1), restored.asMap());
        assertEquals(4, restored.levelOf(BANDWIDTH));
        assertEquals(1, restored.levelOf(AE_EXTRACT));
        assertTrue(restored.isUnlocked(AE_EXTRACT));
    }

    @Test
    @DisplayName("loadFromItem 接受未压缩真实 NBT 解码后的 upg2 内层 tag")
    void loadFromItemRestoresInnerTagAfterUncompressedNbtRoundTrip() throws IOException {
        CompoundTag itemLevelsNew = new CompoundTag();
        itemLevelsNew.putInt("voidcore:bandwidth", 3);
        itemLevelsNew.putInt("voidcore:contact", 2);

        CompoundTag decodedInner = uncompressedRoundTrip(itemLevelsNew);
        UpgradeLevels restored = UpgradeLevels.loadFromItem(decodedInner, null);

        assertEquals(Map.of(BANDWIDTH, 3, CONTACT, 2), restored.asMap());
        assertEquals(3, restored.levelOf(BANDWIDTH));
        assertEquals(2, restored.levelOf(CONTACT));
    }

    @Test
    @DisplayName("loadFromItem 在只有旧 upg 数组时沿用已确认的下标迁移")
    void loadFromItemMigratesLegacyArrayWhenNewTagIsNull() {
        int[] legacy = {3, 1, 0, 0, 0, 1, 1, 0, 0};
        UpgradeLevels restored = UpgradeLevels.loadFromItem(null, legacy);

        assertEquals(Map.of(BANDWIDTH, 3, CONTACT, 1, AE_EXTRACT, 1, FLUID_INPUT, 1), restored.asMap());
        assertEquals(0, restored.levelOf(OUTPUT));
        assertFalse(restored.isUnlocked(OUTPUT));
        assertArrayEquals(new int[]{3, 1, 0, 0, 0, 1, 1, 0, 0}, legacy);
    }

    @Test
    @DisplayName("loadFromItem 同时有新 upg2 与旧 upg 时以新格式为准")
    void newTagTakesPrecedenceOverLegacyArrayWhenBothPresent() {
        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 1);
        int[] legacy = {0, 3, 0, 0, 0, 0, 0, 0, 0};

        UpgradeLevels restored = UpgradeLevels.loadFromItem(levelsNew, legacy);

        assertEquals(Map.of(BANDWIDTH, 1), restored.asMap());
        assertEquals(1, restored.levelOf(BANDWIDTH));
        assertEquals(0, restored.levelOf(CONTACT));
        assertFalse(restored.isUnlocked(CONTACT));
        assertArrayEquals(new int[]{0, 3, 0, 0, 0, 0, 0, 0, 0}, legacy);
    }

    @Test
    @DisplayName("loadFromItem 收到空 upg2 复合键时新格式优先，不回退旧 upg 数组")
    void emptyNewCompoundTakesPrecedenceOverLegacyArray() {
        UpgradeLevels restored = UpgradeLevels.loadFromItem(new CompoundTag(), new int[]{2});

        assertTrue(restored.isEmpty());
        assertTrue(restored.asMap().isEmpty());
        assertEquals(0, restored.levelOf(BANDWIDTH));
        assertFalse(restored.isUnlocked(BANDWIDTH));
    }

    @Test
    @DisplayName("缺失的输入与键返回空表，缺单个节点时只读回已存在等级")
    void missingInputsAndKeysFollowCurrentEmptyAndZeroSemantics() {
        for (UpgradeLevels restored : new UpgradeLevels[]{
                UpgradeLevels.loadFromItem(null, null),
                UpgradeLevels.loadFromItem(new CompoundTag(), null),
                UpgradeLevels.load(new CompoundTag())}) {
            assertTrue(restored.isEmpty());
            assertTrue(restored.asMap().isEmpty());
            assertEquals(0, restored.levelOf(BANDWIDTH));
            assertFalse(restored.isUnlocked(BANDWIDTH));
        }

        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 2);
        UpgradeLevels restored = UpgradeLevels.loadFromItem(levelsNew, null);
        assertEquals(Map.of(BANDWIDTH, 2), restored.asMap());
        assertEquals(2, restored.levelOf(BANDWIDTH));
        assertEquals(0, restored.levelOf(CONTACT));
        assertEquals(0, restored.levelOf(null));
        assertFalse(restored.isUnlocked(CONTACT));
    }

    @Test
    @DisplayName("零与负等级被跳过，正等级仍完整保留")
    void nonPositiveLevelsAreSkippedWithoutDroppingPositiveEntries() {
        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 3);
        levelsNew.putInt("voidcore:contact", 0);
        levelsNew.putInt("voidcore:output", -1);
        levelsNew.putInt("voidcore:idle", Integer.MIN_VALUE);
        levelsNew.putInt("voidcore:ae_extract", Integer.MAX_VALUE);

        UpgradeLevels restored = UpgradeLevels.loadFromItem(levelsNew, null);

        assertEquals(Map.of(BANDWIDTH, 3, AE_EXTRACT, Integer.MAX_VALUE), restored.asMap());
        assertEquals(3, restored.levelOf(BANDWIDTH));
        assertEquals(Integer.MAX_VALUE, restored.levelOf(AE_EXTRACT));
        assertEquals(0, restored.levelOf(CONTACT));
        assertEquals(0, restored.levelOf(OUTPUT));
        assertEquals(0, restored.levelOf(IDLE));
        assertFalse(restored.isUnlocked(CONTACT));
        assertFalse(restored.isUnlocked(OUTPUT));
        assertFalse(restored.isUnlocked(IDLE));
    }

    @Test
    @DisplayName("非数值 NBT 值按 getInt 的零值语义忽略，不影响同级正等级")
    void nonNumericValuesAreIgnoredWithoutAffectingOtherEntries() throws IOException {
        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 2);
        levelsNew.put("voidcore:contact", StringTag.valueOf("3"));
        levelsNew.put("voidcore:output", new CompoundTag());
        levelsNew.put("voidcore:idle", new ListTag());

        CompoundTag decoded = uncompressedRoundTrip(levelsNew);
        UpgradeLevels restored = UpgradeLevels.loadFromItem(decoded, null);

        assertEquals(Map.of(BANDWIDTH, 2), restored.asMap());
        assertEquals(2, restored.levelOf(BANDWIDTH));
        assertEquals(0, restored.levelOf(CONTACT));
        assertEquals(0, restored.levelOf(OUTPUT));
        assertEquals(0, restored.levelOf(IDLE));
        assertFalse(restored.isUnlocked(CONTACT));
    }

    @Test
    @DisplayName("空键、无冒号键和非法 ResourceLocation 键会被跳过；默认命名空间和已接受路径按实际解析保留")
    void invalidNodeIdsAreDroppedWhileAcceptedResourceLocationsArePreserved() throws IOException {
        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 2);
        levelsNew.putInt("", 1);
        levelsNew.putInt("nocolon", 3);
        levelsNew.putInt("minecraft:", 4);
        levelsNew.putInt(":flint", 5);
        levelsNew.putInt("UPPER:thing", 6);
        levelsNew.putInt("voidcore:bad path", 7);
        levelsNew.putInt("a:b:c", 8);

        UpgradeLevels restored = UpgradeLevels.loadFromItem(uncompressedRoundTrip(levelsNew), null);

        // 当前 1.21.1 的真实解析行为：空命名空间补为 minecraft，空路径也被接受。
        ResourceLocation normalizedFlint = ResourceLocation.parse("minecraft:flint");
        ResourceLocation emptyPath = ResourceLocation.parse("minecraft:");
        assertEquals(Map.of(BANDWIDTH, 2, normalizedFlint, 5, emptyPath, 4), restored.asMap());
        assertEquals(2, restored.levelOf(BANDWIDTH));
        // asMap 会把 ":flint" 规范成 minecraft:flint；但底层字符串仍保留原键，
        // 因此用规范化后的 ResourceLocation 查询 levelOf 得到 0（当前真实行为）。
        assertEquals(0, restored.levelOf(normalizedFlint));
        assertEquals(4, restored.levelOf(emptyPath));
        assertFalse(restored.isUnlocked(CONTACT));
    }

    @Test
    @DisplayName("输入 upg2 对象不被改写，返回等级与输入后续改动互相隔离")
    void inputNewTagIsIsolatedFromReturnedLevels() {
        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 3);
        levelsNew.putInt("voidcore:contact", 1);
        CompoundTag snapshot = levelsNew.copy();

        UpgradeLevels restored = UpgradeLevels.loadFromItem(levelsNew, null);
        assertEquals(snapshot, levelsNew);

        restored.setLevel(BANDWIDTH, 9);
        restored.setLevel(OUTPUT, 2);
        assertEquals(snapshot, levelsNew);
        assertEquals(3, levelsNew.getInt("voidcore:bandwidth"));
        assertEquals(1, levelsNew.getInt("voidcore:contact"));
        assertFalse(levelsNew.contains("voidcore:output"));

        levelsNew.putInt("voidcore:bandwidth", 7);
        levelsNew.putInt("voidcore:contact", -1);
        levelsNew.putInt("voidcore:output", 5);
        assertEquals(Map.of(BANDWIDTH, 9, CONTACT, 1, OUTPUT, 2), restored.asMap());
    }

    @Test
    @DisplayName("输入旧 upg 数组不被改写，返回等级与数组后续改动互相隔离")
    void inputLegacyArrayIsIsolatedFromReturnedLevels() {
        int[] legacy = {3, 1, 0, 0, 0, 1, 1, 0, 0};
        int[] snapshot = legacy.clone();

        UpgradeLevels restored = UpgradeLevels.loadFromItem(null, legacy);
        assertArrayEquals(snapshot, legacy);

        restored.setLevel(BANDWIDTH, 9);
        restored.setLevel(CONTACT, 0);
        assertArrayEquals(snapshot, legacy);

        legacy[0] = 7;
        legacy[1] = 5;
        legacy[5] = -2;
        assertEquals(Map.of(BANDWIDTH, 9, AE_EXTRACT, 1, FLUID_INPUT, 1), restored.asMap());
    }

    @Test
    @DisplayName("save 返回独立 CompoundTag，修改写出的 tag 不影响返回等级")
    void savedTagIsIndependentFromReturnedLevels() {
        CompoundTag levelsNew = new CompoundTag();
        levelsNew.putInt("voidcore:bandwidth", 2);
        UpgradeLevels restored = UpgradeLevels.loadFromItem(levelsNew, null);

        CompoundTag saved = restored.save();
        saved.getCompound("upg2").putInt("voidcore:bandwidth", 99);
        saved.getCompound("upg2").putInt("voidcore:contact", 4);

        assertEquals(2, restored.levelOf(BANDWIDTH));
        assertEquals(0, restored.levelOf(CONTACT));
        assertEquals(Map.of("voidcore:bandwidth", 2), rawInts(restored.save().getCompound("upg2")));
    }
}
