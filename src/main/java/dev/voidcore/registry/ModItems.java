package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.item.VoidCompatCardItem;
import dev.voidcore.item.VoidCorePanelItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 物品注册表（PLAN §4.1 #2 / #4 / #6 / #7）。 */
public final class ModItems {

    private ModItems() {
    }

    public static final DeferredRegister<Item> REGISTER =
            DeferredRegister.create(Registries.ITEM, VoidCore.MODID);

    /** 虚空核心的 BlockItem：物品栏图标走 {@code voidcore:block/void_core} 模型。 */
    public static final DeferredHolder<Item, BlockItem> VOID_CORE = REGISTER.register("void_core",
            () -> new BlockItem(ModBlocks.VOID_CORE.get(), new Item.Properties()));

    public static final DeferredHolder<Item, BlockItem> POWER_CORE = REGISTER.register("power_core",
            () -> new BlockItem(ModBlocks.POWER_CORE.get(), new Item.Properties()));

    /** 升级面板：随身物品，不可堆叠（要携带 CoreLink 组件）。 */
    public static final DeferredHolder<Item, VoidCorePanelItem> VOID_CORE_PANEL = REGISTER.register("void_core_panel",
            () -> new VoidCorePanelItem(new Item.Properties().stacksTo(1)));

    /** 兼容卡：装入发电核心的卡槽后输出转 FE。 */
    public static final DeferredHolder<Item, VoidCompatCardItem> VOID_COMPAT_CARD = REGISTER.register("void_compat_card",
            () -> new VoidCompatCardItem(new Item.Properties().stacksTo(1)));
}
