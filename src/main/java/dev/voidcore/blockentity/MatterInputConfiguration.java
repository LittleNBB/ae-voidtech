package dev.voidcore.blockentity;

import dev.voidcore.logic.ChannelQuotaAllocator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

/** Per-channel whitelist and manual input quota settings for a power core. */
public record MatterInputConfiguration(
        ChannelSettings item,
        ChannelSettings fluid,
        ChannelSettings chemical) {

    public static final int MAX_WHITELIST_ENTRIES = 128;
    public static final int MAX_WHITELIST_ID_LENGTH = 255;

    public MatterInputConfiguration {
        item = Objects.requireNonNullElseGet(item, ChannelSettings::defaults);
        fluid = Objects.requireNonNullElseGet(fluid, ChannelSettings::defaults);
        chemical = Objects.requireNonNullElseGet(chemical, ChannelSettings::defaults);
    }

    public static MatterInputConfiguration defaults() {
        return new MatterInputConfiguration(null, null, null);
    }

    public ChannelSettings forChannel(ChannelQuotaAllocator.Channel channel) {
        return switch (Objects.requireNonNull(channel, "channel")) {
            case ITEM -> this.item;
            case FLUID -> this.fluid;
            case CHEMICAL -> this.chemical;
        };
    }

    public boolean allows(ChannelQuotaAllocator.Channel channel, ResourceLocation id) {
        return forChannel(channel).allows(id);
    }

    public boolean hasNonDefaultSettings() {
        return !this.item.isDefault() || !this.fluid.isDefault() || !this.chemical.isDefault();
    }

    CompoundTag toTag() {
        CompoundTag tag = new CompoundTag();
        tag.put("item", this.item.toTag());
        tag.put("fluid", this.fluid.toTag());
        tag.put("chemical", this.chemical.toTag());
        return tag;
    }

    static MatterInputConfiguration fromTag(CompoundTag tag) {
        return new MatterInputConfiguration(
                readChannel(tag, "item"),
                readChannel(tag, "fluid"),
                readChannel(tag, "chemical"));
    }

    private static ChannelSettings readChannel(CompoundTag parent, String key) {
        return parent.contains(key, Tag.TAG_COMPOUND)
                ? ChannelSettings.fromTag(parent.getCompound(key))
                : ChannelSettings.defaults();
    }

    public record ChannelSettings(boolean whitelistEnabled, List<ResourceLocation> whitelist, int manualLimit) {
        public ChannelSettings {
            LinkedHashSet<ResourceLocation> cleaned = new LinkedHashSet<>();
            if (whitelist != null) {
                for (ResourceLocation id : whitelist) {
                    if (id != null) {
                        if (id.toString().length() > MAX_WHITELIST_ID_LENGTH) {
                            continue;
                        }
                        cleaned.add(id);
                        if (cleaned.size() == MAX_WHITELIST_ENTRIES) {
                            break;
                        }
                    }
                }
            }
            whitelist = List.copyOf(cleaned);
            manualLimit = manualLimit == -1 ? -1 : Math.max(0, manualLimit);
        }

        public static ChannelSettings defaults() {
            return new ChannelSettings(false, List.of(), -1);
        }

        public boolean allows(ResourceLocation id) {
            return !this.whitelistEnabled || (id != null && this.whitelist.contains(id));
        }

        private boolean isDefault() {
            return !this.whitelistEnabled && this.whitelist.isEmpty() && this.manualLimit == -1;
        }

        private CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("enabled", this.whitelistEnabled);
            ListTag ids = new ListTag();
            for (ResourceLocation id : this.whitelist) {
                ids.add(StringTag.valueOf(id.toString()));
            }
            tag.put("list", ids);
            tag.putInt("limit", this.manualLimit);
            return tag;
        }

        private static ChannelSettings fromTag(CompoundTag tag) {
            LinkedHashSet<ResourceLocation> ids = new LinkedHashSet<>();
            if (tag.contains("list", Tag.TAG_LIST)) {
                ListTag list = tag.getList("list", Tag.TAG_STRING);
                for (int index = 0; index < list.size(); index++) {
                    String value = list.getString(index);
                    if (value.length() > MAX_WHITELIST_ID_LENGTH) {
                        continue;
                    }
                    ResourceLocation id = value.isEmpty() ? null : ResourceLocation.tryParse(value);
                    if (id != null && id.toString().length() <= MAX_WHITELIST_ID_LENGTH) {
                        ids.add(id);
                        if (ids.size() == MAX_WHITELIST_ENTRIES) {
                            break;
                        }
                    }
                }
            }
            return new ChannelSettings(
                    tag.getBoolean("enabled"),
                    List.copyOf(ids),
                    tag.contains("limit", Tag.TAG_INT) ? tag.getInt("limit") : -1);
        }
    }
}
