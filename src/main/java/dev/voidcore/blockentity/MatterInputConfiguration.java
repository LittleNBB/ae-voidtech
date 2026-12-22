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

    public enum LimitState {
        UNSET,
        AUTO,
        OFF,
        FIXED
    }

    public record ChannelSettings(boolean whitelistEnabled, List<ResourceLocation> whitelist,
                                  LimitState limitState, int fixedLimit) {
        public ChannelSettings(boolean whitelistEnabled, List<ResourceLocation> whitelist, int manualLimit) {
            this(whitelistEnabled, whitelist, stateFromManualLimit(manualLimit), Math.max(1, manualLimit));
        }

        public ChannelSettings {
            LinkedHashSet<ResourceLocation> cleaned = new LinkedHashSet<>();
            if (whitelist != null) {
                for (ResourceLocation id : whitelist) {
                    if (id != null && id.toString().length() <= MAX_WHITELIST_ID_LENGTH) {
                        cleaned.add(id);
                        if (cleaned.size() == MAX_WHITELIST_ENTRIES) {
                            break;
                        }
                    }
                }
            }
            whitelist = List.copyOf(cleaned);
            limitState = Objects.requireNonNullElse(limitState, LimitState.UNSET);
            fixedLimit = Math.max(1, fixedLimit);
            if (limitState != LimitState.FIXED) {
                fixedLimit = 1;
            }
        }

        public static ChannelSettings defaults() {
            return new ChannelSettings(false, List.of(), LimitState.UNSET, 1);
        }

        public int manualLimit() {
            return switch (this.limitState) {
                case UNSET, AUTO -> -1;
                case OFF -> 0;
                case FIXED -> this.fixedLimit;
            };
        }

        public boolean allows(ResourceLocation id) {
            return !this.whitelistEnabled || (id != null && this.whitelist.contains(id));
        }

        private boolean isDefault() {
            return !this.whitelistEnabled && this.whitelist.isEmpty() && this.limitState == LimitState.UNSET;
        }

        private CompoundTag toTag() {
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("enabled", this.whitelistEnabled);
            ListTag ids = new ListTag();
            for (ResourceLocation id : this.whitelist) {
                ids.add(StringTag.valueOf(id.toString()));
            }
            tag.put("list", ids);
            tag.putInt("limit", manualLimit());
            tag.putString("limitState", this.limitState.name());
            if (this.limitState == LimitState.FIXED) {
                tag.putInt("fixedLimit", this.fixedLimit);
            }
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
                    if (id != null) {
                        ids.add(id);
                        if (ids.size() == MAX_WHITELIST_ENTRIES) {
                            break;
                        }
                    }
                }
            }
            LimitState state;
            int fixedLimit = 1;
            if (tag.contains("limitState", Tag.TAG_STRING)) {
                try {
                    state = LimitState.valueOf(tag.getString("limitState"));
                } catch (IllegalArgumentException exception) {
                    state = legacyState(tag);
                }
                if (state == LimitState.FIXED) {
                    fixedLimit = Math.max(1, tag.contains("fixedLimit", Tag.TAG_INT)
                            ? tag.getInt("fixedLimit") : tag.getInt("limit"));
                }
            } else {
                state = legacyState(tag);
                if (state == LimitState.FIXED) {
                    fixedLimit = tag.getInt("limit");
                }
            }
            return new ChannelSettings(tag.getBoolean("enabled"), List.copyOf(ids), state, fixedLimit);
        }

        private static LimitState legacyState(CompoundTag tag) {
            if (!tag.contains("limit", Tag.TAG_INT)) {
                return LimitState.UNSET;
            }
            int limit = tag.getInt("limit");
            if (limit == -1) {
                return LimitState.AUTO;
            }
            if (limit == 0) {
                return LimitState.OFF;
            }
            return limit > 0 ? LimitState.FIXED : LimitState.OFF;
        }

        private static LimitState stateFromManualLimit(int manualLimit) {
            if (manualLimit == -1) {
                return LimitState.AUTO;
            }
            if (manualLimit == 0) {
                return LimitState.OFF;
            }
            return manualLimit > 0 ? LimitState.FIXED : LimitState.OFF;
        }
    }
}
