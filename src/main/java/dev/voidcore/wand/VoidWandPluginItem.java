package dev.voidcore.wand;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 手杖插件物品。物品本身没有行为 —— 它只是「能装进手杖的一份凭证」，
 * 装上之后效果由 {@link VoidSlashService} 读插件计数决定。
 */
public class VoidWandPluginItem extends Item {

    private final VoidWandPlugin plugin;

    public VoidWandPluginItem(VoidWandPlugin plugin, Properties properties) {
        super(properties.stacksTo(1));
        this.plugin = plugin;
    }

    public VoidWandPlugin plugin() {
        return this.plugin;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        tooltip.add(Component.translatable(this.plugin.tooltipKey + ".desc")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("voidcore.tooltip.void_wand.plugin.install_hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }
}
