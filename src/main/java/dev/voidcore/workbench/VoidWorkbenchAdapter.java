package dev.voidcore.workbench;

import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * 工作台对「一件可配置物品」的全部操作。
 *
 * <p>工作台只认这个接口，不认具体物品：加一件可配置的东西要改的是
 * {@link VoidWorkbenchAdapters} 里的一行注册，工作台本身不动。</p>
 *
 * <h2>mutator 只碰 device，不碰输入栈</h2>
 *
 * <p>{@link #installOne} 与 {@link #uninstallOne} 只读写 {@code device} 自己的数据组件，
 * <b>绝不</b>去动玩家光标或输入槽里的那个栈。输入侧扣减由工作台负责 ——
 * 两边各管一半，复制与吞物品的路径才无处可藏。</p>
 *
 * <h2>moduleTypeId 是模块的归类键</h2>
 *
 * <p>卸载按 {@code typeId} 找，而不是按下标：界面上那一行被别的操作挤动后，
 * 下标会指向别的东西，而 typeId 不会。</p>
 */
public interface VoidWorkbenchAdapter {

    /** 这件物品上当前装着哪些模块（每个一条，顺序稳定）。 */
    List<ItemStack> listModules(ItemStack device);

    /** 现在能否再装一颗 {@code candidate}。 */
    boolean canInstallOne(ItemStack device, ItemStack candidate);

    /**
     * 装一颗 {@code candidate}；成功返回 {@code true}。
     *
     * <p>调用方保证已先问过 {@link #canInstallOne}，但实现仍应自行校验 ——
     * 界面刷新与玩家点击之间可能隔着别的操作。</p>
     */
    boolean installOne(ItemStack device, ItemStack candidate);

    /**
     * 拆下一颗 {@code typeId} 对应的模块并返回它；没装则返回 {@link ItemStack#EMPTY}。
     */
    ItemStack uninstallOne(ItemStack device, String typeId);

    /**
     * 一次拆下该种的全部模块并返回（数量 = 装了几颗）。
     *
     * <p>默认等价于拆一颗 —— 「每种最多 1 个」的物品（装甲）没有「全部」可言。
     * 按类型计数的物品（手杖）要覆写它。</p>
     */
    default ItemStack uninstallAll(ItemStack device, String typeId) {
        return uninstallOne(device, typeId);
    }

    /** 这颗模块的归类键；不是模块则返回空串。 */
    String moduleTypeId(ItemStack stack);

    /**
     * 这种模块最多能装几颗。
     *
     * <p>当前所有模块都是 1（与「每种最多 1 个」同构）。这个方法是为将来
     * 「某种模块可以叠多颗」留的位置：真要放开时，{@code VoidArmorModules}
     * 必须先从集合改成带数量的结构，否则这里返回大于 1 也存不下。</p>
     */
    default int maxInstallAmount(ItemStack stack) {
        return 1;
    }

    /** 物品刚被放进设备槽。 */
    default void onDeviceInserted(ItemStack device) {
    }

    /** 模块集合刚被改动（装或拆）。 */
    default void onModulesChanged(ItemStack device) {
    }
}
