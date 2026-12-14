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

    /**
     * M1 的 4 项内容 + 阶段 1 的 5 个球体结构方块（（{@code void_core_panel} 已按用户裁决废弃，
     * 由 {@code void_terminal} 接替）。
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN = REGISTER.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.voidcore"))
                    .icon(() -> new ItemStack(ModItems.POWER_CORE.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.VOID_CORE.get());
                        output.accept(ModItems.VOID_SINGULARITY.get());
                        output.accept(ModItems.POWER_CORE.get());
                        // 中央球体结构方块：用户裁决「暂时只从创造模式物品栏获得」，
                        // 因此这里就是它们**唯一**的获取入口（没有配方）。
                        output.accept(ModItems.VOID_DOME_PANEL.get());
                        output.accept(ModItems.VOID_MEMBRANE.get());
                        output.accept(ModItems.VOID_LATTICE.get());
                        output.accept(ModItems.VOID_STABILIZER.get());
                        output.accept(ModItems.VOID_CONVERGENCE_NODE.get());
                        // 物质转换环硬件：本轮只有硬件本身，多方块运行时是独立任务。
                        output.accept(ModItems.MATTER_CONVERSION_CONTROLLER.get());
                        output.accept(ModItems.MATTER_CONVERSION_RAIL.get());
                        output.accept(ModItems.MATTER_CONVERSION_COIL.get());
                        output.accept(ModItems.MATTER_CONVERSION_LENS.get());
                        output.accept(ModItems.MATTER_CONVERSION_JUNCTION.get());
                        output.accept(ModItems.MATTER_CONVERSION_ANCHOR.get());
                        output.accept(ModItems.MATTER_CONVERSION_INFILL.get());
                        output.accept(ModItems.MATTER_CONVERSION_PORT.get());
                        // 虚境编织环自有硬件（共享的导轨/锚块沿用上面两项，不重复列入）。
                        output.accept(ModItems.VOID_WEAVING_FRAME.get());
                        output.accept(ModItems.VOID_WEAVING_FILAMENT.get());
                        output.accept(ModItems.VOID_WEAVING_COUPLER.get());
                        output.accept(ModItems.VOID_WEAVING_PHASE_ALIGNER.get());
                        output.accept(ModItems.VOID_WEAVING_CONTROLLER.get());
                        output.accept(ModItems.VOID_COMPAT_CARD.get());
                        output.accept(ModItems.VOID_TERMINAL.get());
                        output.accept(ModItems.VOID_TNT.get());
                        output.accept(ModItems.VOID_WAND.get());
                        // 手杖插件：在虚空元件工作台里装进手杖。
                        output.accept(ModItems.VOID_WAND_PLUGIN_RANGE.get());
                        output.accept(ModItems.VOID_WAND_PLUGIN_FREEZE.get());
                        output.accept(ModItems.VOID_WAND_PLUGIN_DAMAGE.get());
                        // 虚空装甲：本轮无配方，创造页是唯一获取入口。
                        // 四件按「头盔→胸甲→护腿→靴」顺序，模块紧跟在胸甲后面。
                        output.accept(ModItems.VOID_ARMOR_HELMET.get());
                        output.accept(ModItems.VOID_ARMOR_CHESTPLATE.get());
                        output.accept(ModItems.VOID_ARMOR_LEGGINGS.get());
                        output.accept(ModItems.VOID_ARMOR_BOOTS.get());
                        output.accept(ModItems.VOID_PORTAL_MODULE.get());
                        output.accept(ModItems.VOID_PHASE_MODULE.get());
                        // 虚空侵蚀模块：装在头盔上，按 R 启动球形侵蚀脉冲。
                        output.accept(ModItems.VOID_EROSION_MODULE.get());
                        // 虚空汲取模块：装在头盔上，让结晶消耗可以走 ME 网络。
                        output.accept(ModItems.VOID_SIPHON_MODULE.get());
                        // 虚空元件工作台：模块装卸的唯一入口。
                        output.accept(ModItems.VOID_COMPONENT_WORKBENCH.get());
                    })
                    .build());
}
