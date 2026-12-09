package dev.voidcore.workbench;

import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.VoidArmorModules;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * 虚空装甲的工作台适配器。
 *
 * <p>四件装甲共用一个实例：「哪种模块能装进哪一件」的唯一真相是
 * {@link VoidArmorItem#accepts}（它又读 {@link VoidArmorModule#slot()}），
 * 本类<b>不</b>再存一份槽位 —— 两张表迟早会漂移成「装得上但永远不生效」。</p>
 */
public final class ArmorWorkbenchAdapter implements VoidWorkbenchAdapter {

    public static final ArmorWorkbenchAdapter INSTANCE = new ArmorWorkbenchAdapter();

    private ArmorWorkbenchAdapter() {
    }

    @Override
    public List<ItemStack> listModules(ItemStack device) {
        VoidArmorModules modules = VoidArmorItem.readModules(device);
        List<ItemStack> list = new ArrayList<>(modules.size());
        for (VoidArmorModule module : modules.modules()) {
            list.add(module.createStack());
        }
        return List.copyOf(list);
    }

    @Override
    public boolean canInstallOne(ItemStack device, ItemStack candidate) {
        VoidArmorModule module = moduleOf(candidate);
        return module != null
                && accepts(device, module)
                && !VoidArmorItem.readModules(device).contains(module);
    }

    @Override
    public boolean installOne(ItemStack device, ItemStack candidate) {
        VoidArmorModule module = moduleOf(candidate);
        if (module == null || !accepts(device, module)) {
            return false;
        }
        VoidArmorModules current = VoidArmorItem.readModules(device);
        if (current.contains(module)) {
            // 每种最多 1 个；已装则拒绝，不覆盖也不叠加。
            return false;
        }
        VoidArmorItem.writeModules(device, current.with(module));
        return true;
    }

    @Override
    public ItemStack uninstallOne(ItemStack device, String typeId) {
        VoidArmorModules current = VoidArmorItem.readModules(device);
        for (VoidArmorModule module : current.modules()) {
            if (module.getSerializedName().equals(typeId)) {
                VoidArmorItem.writeModules(device, current.without(module));
                return module.createStack();
            }
        }
        return ItemStack.EMPTY;
    }

    @Override
    public String moduleTypeId(ItemStack stack) {
        VoidArmorModule module = moduleOf(stack);
        return module == null ? "" : module.getSerializedName();
    }

    private static boolean accepts(ItemStack device, VoidArmorModule module) {
        return device.getItem() instanceof VoidArmorItem armor && armor.accepts(module);
    }

    private static VoidArmorModule moduleOf(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : VoidArmorModule.fromItem(stack.getItem());
    }
}
