package dev.voidcore.item;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 虚空兼容卡（PLAN §4.1 #7 / §5.7）。
 *
 * <p>纯物品：本身没有行为，装入发电核心的卡槽后由 {@code PowerCoreBlockEntity} 把输出模式
 * 从 AE 直出切换为 FE 缓冲。tooltip 只解释用途。</p>
 */
public class VoidCompatCardItem extends Item {

    public VoidCompatCardItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable("item.voidcore.void_compat_card.tooltip")
                .withStyle(ChatFormatting.DARK_GRAY));
    }
}
