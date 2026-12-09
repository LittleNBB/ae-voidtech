package dev.voidcore.workbench;

import dev.voidcore.VoidCore;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * 「哪个物品由哪个适配器配置」的注册表。
 *
 * <p>按<b>物品 id 字符串</b>登记而不是按 {@code Item} 实例：注册表在类初始化时
 * 就要填好，那时 {@code ModItems} 的 {@code DeferredHolder} 还没绑定，
 * 取 {@code .get()} 会拿到 null。</p>
 */
public final class VoidWorkbenchAdapters {

    private static final Map<ResourceLocation, VoidWorkbenchAdapter> BY_ITEM = new HashMap<>();

    static {
        register("void_armor_helmet", ArmorWorkbenchAdapter.INSTANCE);
        register("void_armor_chestplate", ArmorWorkbenchAdapter.INSTANCE);
        register("void_armor_leggings", ArmorWorkbenchAdapter.INSTANCE);
        register("void_armor_boots", ArmorWorkbenchAdapter.INSTANCE);
        register("void_wand", WandWorkbenchAdapter.INSTANCE);
    }

    private VoidWorkbenchAdapters() {
    }

    private static void register(String itemId, VoidWorkbenchAdapter adapter) {
        BY_ITEM.put(VoidCore.id(itemId), adapter);
    }

    /** 这件物品能否被工作台配置；不能则 {@link Optional#empty()}。 */
    public static Optional<VoidWorkbenchAdapter> get(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return Optional.ofNullable(BY_ITEM.get(id));
    }
}
