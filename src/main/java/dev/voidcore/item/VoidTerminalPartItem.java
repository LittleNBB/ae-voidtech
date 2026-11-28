package dev.voidcore.item;

import dev.voidcore.parts.VoidTerminalPart;
import appeng.api.parts.IPartItem;
import appeng.items.parts.PartItem;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 「虚空升级终端」的 Part 物品。
 *
 * <h2>为什么是 {@code extends PartItem<...>} 而不是自己 {@code implements IPartItem}</h2>
 * <p>AE2 的 {@code IPartItem} 只声明 {@code getPartClass()} / {@code createPart()} 两个方法，
 * 但“放进线缆”这件事还有三个隐藏契约，全靠 {@code PartItem} 兜住
 * （源码 {@code appeng/items/parts/PartItem.java}，实测）：</p>
 * <ol>
 *   <li>{@code useOn} → {@code PartHelper.usePartItem(context)} → {@code PartPlacement.place(...)}。
 *       {@code PartPlacement} 内部第一步就 {@code partStack.getItem() instanceof IPartItem<?>}
 *       （L38），所以没有 {@code useOn} 的裸 {@code Item} 右键线缆不会有任何反应；</li>
 *   <li>{@code IPartItem#getId / #getNetworkId} 用 {@code BuiltInRegistries.ITEM} 反查 id，
 *       因此物品必须先正常注册进 {@code Registries.ITEM}（见 {@code ModItems}）；</li>
 *   <li>Part 的 NBT / 网络包只存物品 id，不存类名 —— 改类名不破档，
 *       但改<b>注册 id</b>会破档。{@code void_terminal} 这个 id 视为对外契约。</li>
 * </ol>
 *
 * <p>继承而非组合的动机：给 C 环 / GUI 代理留一个只属于本 Part 的覆写点
 * （tooltip、{@code addToMainCreativeTab}、将来可能的配置组件），
 * 这是 AE2 自己对 {@code AnnihilationPlanePart} 的做法（{@code AnnihilationPlanePartItem}）。</p>
 */
public class VoidTerminalPartItem extends PartItem<VoidTerminalPart> {

    /**
     * @param properties 物品属性。注册处传 {@code new Item.Properties()}；
     *                   Part 物品默认按非堆叠处理（AE2 自己的 part 都不改 stacksTo）。
     */
    public VoidTerminalPartItem(Item.Properties properties) {
        super(properties, VoidTerminalPart.class, VoidTerminalPart::new);
    }

    /**
     * 悬浮提示。
     *
     * <p>TODO(C)：这里以后可以补一行“必须接入 ME 网络”的说明 ——
     * 但 {@code gui.voidcore.terminal.no_network} 已经是<b>运行时</b>提示，
     * 骨架阶段不重复写一份静态文案，避免两处措辞漂移。</p>
     */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines,
            TooltipFlag isAdvanced) {
        super.appendHoverText(stack, context, lines, isAdvanced);
    }

    /** 便捷取回 Part 类型（避免调用方写 {@code IPartItem<?>} 强转）。 */
    public static Class<VoidTerminalPart> partClass() {
        return VoidTerminalPart.class;
    }

    /** 编译期自检用：确认这个物品确实是 IPartItem。不会被运行时调用。 */
    @SuppressWarnings("unused")
    private static final boolean IS_PART_ITEM = IPartItem.class.isAssignableFrom(VoidTerminalPartItem.class);
}
