package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.menu.PowerCoreMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 容器菜单注册表（PLAN §4.1 #8）。 */
public final class ModMenus {

    private ModMenus() {
    }

    public static final DeferredRegister<MenuType<?>> REGISTER =
            DeferredRegister.create(Registries.MENU, VoidCore.MODID);

    /**
     * 发电核心 GUI。无实际 Slot，只靠 ContainerData 同步显示值。
     * {@code IMenuTypeExtension.create} 提供 {@code (int, Inventory, FriendlyByteBuf)} 工厂，
     * 让客户端能从额外的 buffer 里读到核心坐标。
     */
    public static final DeferredHolder<MenuType<?>, MenuType<PowerCoreMenu>> POWER_CORE =
            REGISTER.register("power_core", () -> IMenuTypeExtension.create(PowerCoreMenu::new));
}
