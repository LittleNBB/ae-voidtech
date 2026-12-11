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
 *
 * <h2>2026-12：从「集合」改成「按名计数」（照 {@code WandWorkbenchAdapter} 的形状）</h2>
 *
 * <p>侵蚀模块可堆叠（1~4 个 → 有效半径 16~28 格），所以本类的三个方法全部改成计数语义：</p>
 * <ul>
 *   <li>{@link #listModules} 输出<b>带数量的栈</b>（计数 &gt; 1 时 {@code getCount() > 1}）；</li>
 *   <li>{@link #canInstallOne} 多一道 {@code count < maxCount} 判定 ——
 *       这就是「第 5 个装不进去」的落点（用户裁决 Q5）；</li>
 *   <li>{@link #uninstallAll} 一次拆下全部颗数并返回多数量栈。</li>
 * </ul>
 *
 * <h2>为什么多数量栈拆得开</h2>
 *
 * <p>模块物品仍是 {@code stacksTo(1)}（见 {@code VoidArmorModuleItem} 构造器），
 * 所以 {@link #uninstallAll} 返回的 {@code count=4} 栈是「超量栈」。
 * 调用链 {@code VoidComponentWorkbenchMenu.giveToPlayer} 已经会按
 * {@code getMaxStackSize()} 拆开逐个发放 —— <b>这条路径手杖早就在用</b>
 * （{@code WandWorkbenchAdapter.uninstallAll} 返回同样的形态），无需改动。</p>
 */
public final class ArmorWorkbenchAdapter implements VoidWorkbenchAdapter {

    public static final ArmorWorkbenchAdapter INSTANCE = new ArmorWorkbenchAdapter();

    private ArmorWorkbenchAdapter() {
    }

    /**
     * 已装模块列表：<b>按枚举序</b>输出，每种一个栈，计数 &gt; 1 的栈带数量。
     *
     * <p>用 {@code VoidArmorModule.values()} 而不是 {@code modules.modules()} 遍历：
     * 后者已经是 EnumMap 的有序键集，但直接按枚举序输出能保证
     * 「同一个模块在同一种装甲上永远出现在同一行」，不受 Map 实现细节影响。</p>
     */
    @Override
    public List<ItemStack> listModules(ItemStack device) {
        VoidArmorModules modules = VoidArmorItem.readModules(device);
        List<ItemStack> list = new ArrayList<>();
        for (VoidArmorModule module : VoidArmorModule.values()) {
            int count = modules.count(module);
            if (count > 0) {
                list.add(new ItemStack(module.moduleItem(), count));
            }
        }
        return List.copyOf(list);
    }

    /**
     * 现在能否再装一颗：槽位对得上、且<b>还没到该模块的上限</b>。
     *
     * <p>上限读 {@link VoidArmorModule#maxCount()}，不在本类硬编码 ——
     * 侵蚀是 4、其余是 1。第 5 个侵蚀模块在这里返回 {@code false}。</p>
     */
    @Override
    public boolean canInstallOne(ItemStack device, ItemStack candidate) {
        VoidArmorModule module = moduleOf(candidate);
        if (module == null || !accepts(device, module)) {
            return false;
        }
        return VoidArmorItem.readModules(device).count(module) < module.maxCount();
    }

    @Override
    public boolean installOne(ItemStack device, ItemStack candidate) {
        VoidArmorModule module = moduleOf(candidate);
        if (module == null || !accepts(device, module)) {
            return false;
        }
        VoidArmorModules current = VoidArmorItem.readModules(device);
        if (current.count(module) >= module.maxCount()) {
            // 已到上限：不覆盖也不叠加（与手杖 installOne 的判定同构）。
            return false;
        }
        VoidArmorItem.writeModules(device, current.with(module));
        return true;
    }

    @Override
    public ItemStack uninstallOne(ItemStack device, String typeId) {
        VoidArmorModules current = VoidArmorItem.readModules(device);
        for (VoidArmorModule module : VoidArmorModule.values()) {
            if (!module.getSerializedName().equals(typeId)) {
                continue;
            }
            if (current.count(module) <= 0) {
                return ItemStack.EMPTY;
            }
            VoidArmorItem.writeModules(device, current.without(module));
            return module.createStack();
        }
        return ItemStack.EMPTY;
    }

    /**
     * 一次拆下该种的全部模块并返回（数量 = 装了几颗）。
     *
     * <p>返回 {@code count=4} 的超量栈，由 {@code giveToPlayer} 按
     * {@code getMaxStackSize()} 拆开发放 —— 与 {@code WandWorkbenchAdapter} 完全同构。</p>
     */
    @Override
    public ItemStack uninstallAll(ItemStack device, String typeId) {
        VoidArmorModules current = VoidArmorItem.readModules(device);
        for (VoidArmorModule module : VoidArmorModule.values()) {
            if (!module.getSerializedName().equals(typeId)) {
                continue;
            }
            int count = current.count(module);
            if (count <= 0) {
                return ItemStack.EMPTY;
            }
            VoidArmorItem.writeModules(device, current.withoutAll(module));
            return new ItemStack(module.moduleItem(), count);
        }
        return ItemStack.EMPTY;
    }

    @Override
    public String moduleTypeId(ItemStack stack) {
        VoidArmorModule module = moduleOf(stack);
        return module == null ? "" : module.getSerializedName();
    }

    /**
     * 这种模块最多能装几颗（读枚举的 {@code maxCount}）。
     *
     * <p>非模块物品回 1（与接口默认值一致）—— 界面据此决定「装」按钮是否还亮着。</p>
     */
    @Override
    public int maxInstallAmount(ItemStack stack) {
        VoidArmorModule module = moduleOf(stack);
        return module == null ? 1 : module.maxCount();
    }

    private static boolean accepts(ItemStack device, VoidArmorModule module) {
        return device.getItem() instanceof VoidArmorItem armor && armor.accepts(module);
    }

    private static VoidArmorModule moduleOf(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : VoidArmorModule.fromItem(stack.getItem());
    }
}
