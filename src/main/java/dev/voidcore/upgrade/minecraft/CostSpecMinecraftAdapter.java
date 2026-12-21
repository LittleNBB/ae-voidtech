package dev.voidcore.upgrade.minecraft;

import java.util.ArrayList;
import java.util.List;

import dev.voidcore.logic.CostSpec;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Resolves pure cost ids against Minecraft registries and materializes item stacks. */
public final class CostSpecMinecraftAdapter {
    private CostSpecMinecraftAdapter() {
    }

    public static List<ItemStack> expand(CostSpec cost) {
        if (cost.isTag()) {
            TagKey<Item> key = TagKey.create(Registries.ITEM, location(cost.tag()));
            var named = BuiltInRegistries.ITEM.getTag(key);
            if (named.isEmpty()) return List.of();
            List<ItemStack> stacks = new ArrayList<>();
            for (Holder<Item> holder : named.get()) {
                Item item = holder.value();
                if (item != Items.AIR) stacks.add(new ItemStack(item, cost.count()));
            }
            return stacks;
        }
        Item item = BuiltInRegistries.ITEM.get(location(cost.item()));
        return item == null || item == Items.AIR ? List.of() : List.of(new ItemStack(item, cost.count()));
    }

    public static ItemStack icon(CostSpec cost) {
        if (cost.isTag()) {
            List<ItemStack> expanded = expand(cost);
            return expanded.isEmpty() ? ItemStack.EMPTY : expanded.get(0).copyWithCount(1);
        }
        Item item = BuiltInRegistries.ITEM.get(location(cost.item()));
        return item == null || item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
    }

    public static String itemId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    public static ResourceLocation location(String id) {
        return ResourceLocation.parse(id);
    }
}
