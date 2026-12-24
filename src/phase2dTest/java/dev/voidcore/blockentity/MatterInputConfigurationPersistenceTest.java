package dev.voidcore.blockentity;

import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("物态输入额度 NBT 持久化")
class MatterInputConfigurationPersistenceTest {

    @Test
    @DisplayName("四种额度状态均可通过 NBT 往返")
    void allStatesSurviveNbtRoundTrip() {
        var item = new MatterInputConfiguration.ChannelSettings(false, List.of(),
                MatterInputConfiguration.LimitState.UNSET, 1);
        var fluid = new MatterInputConfiguration.ChannelSettings(false, List.of(),
                MatterInputConfiguration.LimitState.AUTO, 1);
        var chemical = new MatterInputConfiguration.ChannelSettings(true,
                List.of(ResourceLocation.parse("minecraft:water")),
                MatterInputConfiguration.LimitState.FIXED, 7);
        var configuration = new MatterInputConfiguration(item, fluid, chemical);
        var offConfiguration = new MatterInputConfiguration(
                new MatterInputConfiguration.ChannelSettings(false, List.of(),
                        MatterInputConfiguration.LimitState.OFF, 1), null, null);

        assertEquals(configuration, MatterInputConfiguration.fromTag(configuration.toTag()));
        assertEquals(offConfiguration, MatterInputConfiguration.fromTag(offConfiguration.toTag()));
    }

    @Test
    @DisplayName("旧额度字段缺失回退 UNSET，旧 -1 保持 AUTO")
    void legacyMissingFieldsAndStoredMinusOneRemainDistinct() {
        CompoundTag root = new CompoundTag();
        CompoundTag item = new CompoundTag();
        root.put("item", item);
        CompoundTag fluid = new CompoundTag();
        fluid.putInt("limit", -1);
        root.put("fluid", fluid);

        var restored = MatterInputConfiguration.fromTag(root);

        assertEquals(MatterInputConfiguration.LimitState.UNSET, restored.item().limitState());
        assertEquals(MatterInputConfiguration.LimitState.AUTO, restored.fluid().limitState());
        assertEquals(MatterInputConfiguration.LimitState.UNSET, restored.chemical().limitState());
        assertEquals(-1, restored.item().manualLimit());
        assertEquals(-1, restored.fluid().manualLimit());
    }

    @Test
    @DisplayName("UNSET 和 AUTO 映射到同一分配结果，OFF 映射为零")
    void statesMapToAllocatorInputs() {
        var unset = MatterInputConfiguration.ChannelSettings.defaults();
        var automatic = new MatterInputConfiguration.ChannelSettings(false, List.of(),
                MatterInputConfiguration.LimitState.AUTO, 1);
        var off = new MatterInputConfiguration.ChannelSettings(false, List.of(),
                MatterInputConfiguration.LimitState.OFF, 1);
        var fixed = new MatterInputConfiguration.ChannelSettings(false, List.of(),
                MatterInputConfiguration.LimitState.FIXED, 4);

        assertEquals(-1, unset.manualLimit());
        assertEquals(-1, automatic.manualLimit());
        assertEquals(0, off.manualLimit());
        assertEquals(4, fixed.manualLimit());
    }

    @Test
    @DisplayName("MatterInputConfiguration 纯 NBT：显式 AUTO 与默认 UNSET 保留意图差异")
    void explicitAutoAndDefaultUnsetKeepDistinctIntentAcrossConfigurationNbt() {
        // 仅覆盖配置自身的 NBT，不涉及方块实体的保存或加载生命周期。
        var explicitAutoChannel = new MatterInputConfiguration.ChannelSettings(false, List.of(),
                MatterInputConfiguration.LimitState.AUTO, 1);
        var explicitAuto = new MatterInputConfiguration(explicitAutoChannel, null, null);
        var unset = MatterInputConfiguration.defaults();

        CompoundTag autoRoot = explicitAuto.toTag();
        assertTrue(autoRoot.contains("item", Tag.TAG_COMPOUND));
        CompoundTag itemTag = autoRoot.getCompound("item");
        assertTrue(itemTag.contains("enabled", Tag.TAG_BYTE));
        assertFalse(itemTag.getBoolean("enabled"));
        assertTrue(itemTag.contains("list", Tag.TAG_LIST));
        assertTrue(itemTag.getList("list", Tag.TAG_STRING).isEmpty());
        assertTrue(itemTag.contains("limit", Tag.TAG_INT));
        assertEquals(-1, itemTag.getInt("limit"));
        assertTrue(itemTag.contains("limitState", Tag.TAG_STRING));
        assertEquals("AUTO", itemTag.getString("limitState"));
        assertFalse(itemTag.contains("fixedLimit"));

        var restoredAuto = MatterInputConfiguration.fromTag(autoRoot);
        var restoredUnset = MatterInputConfiguration.fromTag(unset.toTag());

        assertEquals(explicitAuto, restoredAuto);
        assertEquals(MatterInputConfiguration.LimitState.AUTO, restoredAuto.item().limitState());
        assertEquals(-1, restoredAuto.item().manualLimit());
        assertTrue(restoredAuto.hasNonDefaultSettings());

        assertEquals(unset, restoredUnset);
        assertEquals(MatterInputConfiguration.LimitState.UNSET, restoredUnset.item().limitState());
        assertEquals(-1, restoredUnset.item().manualLimit());
        assertFalse(restoredUnset.hasNonDefaultSettings());
    }
}
