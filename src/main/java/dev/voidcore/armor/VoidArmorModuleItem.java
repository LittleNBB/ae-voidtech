package dev.voidcore.armor;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 虚空装甲模块物品的基类（{@code voidcore:void_portal_module} /
 * {@code voidcore:void_phase_module}）。
 *
 * <p>模块物品本身<b>没有行为</b>：它只是「能塞进胸甲的一份凭证」，
 * 装上之后能力由 {@link VoidArmorItem#isModuleActive} 的调用方提供。
 * 所以这里只有 tooltip 与「属于哪种模块」的自述。</p>
 *
 * <p><b>不可堆叠</b>（{@code stacksTo(1)}）：装卸走「光标 1 个换 1 个槽位」，
 * 堆叠会让 {@code overrideOtherStackedOnMe} 里的 {@code shrink(1)} 变得需要额外解释，
 * 而本轮模块是贵重物品，1 个一格的交互最不容易出错。</p>
 */
public class VoidArmorModuleItem extends Item {

    private final VoidArmorModule module;

    public VoidArmorModuleItem(VoidArmorModule module, Properties properties) {
        super(properties.stacksTo(1));
        this.module = module;
    }

    /** 本物品对应的模块种类。 */
    public VoidArmorModule module() {
        return this.module;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        // 键：voidcore.tooltip.void_armor.module.<id>.desc
        tooltip.add(Component.translatable(this.module.tooltipKey() + ".desc")
                .withStyle(ChatFormatting.GRAY));
        // 操作提示：键 voidcore.tooltip.void_armor.module.install_hint
        tooltip.add(Component.translatable("voidcore.tooltip.void_armor.module.install_hint")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        // 模块是贵重物，给附魔光效做视觉区分（本轮不做外观）。
        return true;
    }
}
