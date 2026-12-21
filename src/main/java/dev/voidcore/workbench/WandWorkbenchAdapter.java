package dev.voidcore.workbench;

import dev.voidcore.wand.VoidWandComponents;
import dev.voidcore.wand.VoidWandPlugin;
import dev.voidcore.wand.VoidWandPlugins;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * 虚空手杖的工作台适配器。
 *
 * <p>与装甲不同：装甲是「每种最多 1 个」的集合，手杖是<b>按类型计数</b>，
 * 所以 {@link #maxInstallAmount} 返回的是该种插件自己的上限，
 * {@link #listModules} 给出的是带数量的栈。</p>
 */
public final class WandWorkbenchAdapter implements VoidWorkbenchAdapter {

    public static final WandWorkbenchAdapter INSTANCE = new WandWorkbenchAdapter();

    private WandWorkbenchAdapter() {
    }

    @Override
    public List<ItemStack> listModules(ItemStack device) {
        VoidWandPlugins plugins = VoidWandComponents.readPlugins(device);
        List<ItemStack> list = new ArrayList<>();
        for (VoidWandPlugin plugin : VoidWandPlugin.values()) {
            int count = plugins.count(plugin);
            if (count > 0) {
                list.add(new ItemStack(plugin.moduleItem(), count));
            }
        }
        return List.copyOf(list);
    }

    @Override
    public boolean canInstallOne(ItemStack device, ItemStack candidate) {
        VoidWandPlugin plugin = pluginOf(candidate);
        return plugin != null
                && VoidWandComponents.readPlugins(device).count(plugin) < plugin.maxCount;
    }

    @Override
    public boolean installOne(ItemStack device, ItemStack candidate) {
        VoidWandPlugin plugin = pluginOf(candidate);
        if (plugin == null) {
            return false;
        }
        VoidWandPlugins current = VoidWandComponents.readPlugins(device);
        if (current.count(plugin) >= plugin.maxCount) {
            return false;
        }
        VoidWandComponents.writePlugins(device, current.with(plugin, current.count(plugin) + 1));
        return true;
    }

    @Override
    public ItemStack uninstallOne(ItemStack device, String typeId) {
        VoidWandPlugins current = VoidWandComponents.readPlugins(device);
        for (VoidWandPlugin plugin : VoidWandPlugin.values()) {
            if (plugin.getSerializedName().equals(typeId) && current.count(plugin) > 0) {
                VoidWandComponents.writePlugins(device, current.with(plugin, current.count(plugin) - 1));
                return plugin.createStack();
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack uninstallAll(ItemStack device, String typeId) {
        VoidWandPlugins current = VoidWandComponents.readPlugins(device);
        for (VoidWandPlugin plugin : VoidWandPlugin.values()) {
            if (!plugin.getSerializedName().equals(typeId)) {
                continue;
            }
            int count = current.count(plugin);
            if (count <= 0) {
                return ItemStack.EMPTY;
            }
            VoidWandComponents.writePlugins(device, current.with(plugin, 0));
            return new ItemStack(plugin.moduleItem(), count);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public String moduleTypeId(ItemStack stack) {
        VoidWandPlugin plugin = pluginOf(stack);
        return plugin == null ? "" : plugin.getSerializedName();
    }

    @Override
    public int maxInstallAmount(ItemStack stack) {
        VoidWandPlugin plugin = pluginOf(stack);
        return plugin == null ? 1 : plugin.maxCount;
    }

    private static VoidWandPlugin pluginOf(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : VoidWandPlugin.fromItem(stack.getItem());
    }
}
