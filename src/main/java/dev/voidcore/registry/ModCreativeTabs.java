package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 创造模式标签页（PLAN §4.1 #10）。图标 = 发电核心物品。 */
public final class ModCreativeTabs {

    private ModCreativeTabs() {
    }

    public static final DeferredRegister<CreativeModeTab> REGISTER =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, VoidCore.MODID);

    /** M1 的 4 项内容（V3 验收点）。 */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = REGISTER.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.voidcore"))
                    .icon(() -> new ItemStack(ModItems.POWER_CORE.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.VOID_CORE.get());
                        output.accept(ModItems.POWER_CORE.get());
                        output.accept(ModItems.VOID_CORE_PANEL.get());
                        output.accept(ModItems.VOID_COMPAT_CARD.get());
                    })
                    .build());
}
