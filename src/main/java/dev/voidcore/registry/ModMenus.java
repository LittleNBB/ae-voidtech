package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.menu.PowerCoreMenu;
import dev.voidcore.menu.UpgradeTreeMenu;
import dev.voidcore.menu.VoidComponentWorkbenchMenu;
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

    /**
     * 虚空升级终端 GUI（M2-046）。
     *
     * <p>客户端构造时从 buffer 读终端坐标；数据槽随后由
     * {@code ClientboundContainerSetDataPacket} 灌入（长度必须与服务端一致）。</p>
     *
     * <p><b>为什么不是 {@code UpgradeTreeMenu::new}</b>：{@code IMenuTypeExtension.create(...)}
     * 的 SAM 是 {@code (int containerId, Inventory inv, FriendlyByteBuf buf)} 三参，
     * 而 {@code UpgradeTreeMenu} 只有四参（带 {@code MenuType}）与五参构造器 ——
     * 直接写方法引用会编译失败（"方法引用中的参数类型不兼容"）。所以必须显式补上
     * {@code MenuType} 这一个参数。{@code PowerCoreMenu} 之所以能写方法引用，
     * 只是因为它恰好有一个三参的客户端构造器。</p>
     *
     * <p><b>为什么把 lambda 放进 {@link #createUpgradeTreeType()} 而不是直接写在
     * 字段初始化器里</b>：lambda 体要取 {@code UPGRADE_TREE.get()} 拿自己的 MenuType。
     * 写在初始化器里，javac 会按 JLS §8.3.3 判成「初始化程序中存在自引用」并报错；
     * 挪进一个方法体后，该引用只在<b>运行时</b>求值（此时字段早已赋值），
     * 既绕开限制又没有行为差异。不要为了省这几行改成传 {@code null} ——
     * {@code ServerPlayer#initMenu} 要用 {@code menu.getType()} 的注册表 id 才能发开窗包，
     * null 会在开菜单时直接崩。</p>
     */
    public static final DeferredHolder<MenuType<?>, MenuType<UpgradeTreeMenu>> UPGRADE_TREE =
            REGISTER.register("upgrade_tree", ModMenus::createUpgradeTreeType);

    private static MenuType<UpgradeTreeMenu> createUpgradeTreeType() {
        return IMenuTypeExtension.create((containerId, inventory, buf) -> new UpgradeTreeMenu(
                UPGRADE_TREE.get(), containerId, inventory, buf));
    }

    /**
     * 虚空元件工作台 GUI。
     *
     * <p>显式写 lambda 而不是方法引用：{@code VoidComponentWorkbenchMenu} 有两个三参构造器
     * （服务端收方块实体、客户端收 buffer），方法引用会在这两个之间产生歧义。</p>
     */
    public static final DeferredHolder<MenuType<?>, MenuType<VoidComponentWorkbenchMenu>>
            VOID_COMPONENT_WORKBENCH = REGISTER.register("void_component_workbench",
                    () -> IMenuTypeExtension.create((containerId, inventory, buf) ->
                            new VoidComponentWorkbenchMenu(containerId, inventory, buf)));
}
