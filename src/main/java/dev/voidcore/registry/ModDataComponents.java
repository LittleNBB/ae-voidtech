package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.armor.VoidArmorModules;
import dev.voidcore.logic.CoreLink;
import dev.voidcore.wand.VoidWandPlugins;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 数据组件注册表（PLAN §4.1 #9 / §6.4）。 */
public final class ModDataComponents {

    private ModDataComponents() {
    }

    public static final DeferredRegister<DataComponentType<?>> REGISTER =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, VoidCore.MODID);

    /**
     * 面板 → 核心的绑定数据（维度 + 坐标）。
     *
     * <p>{@code persistent} 用于存档，{@code networkSynchronized} 用于物品同步；
     * 两者至少给一个，否则 Builder 会 NPE（PLAN §6.4）。物品上不设默认值：
     * {@code ItemStack#get(CORE_LINK)} 返回 {@code null} 即「未绑定」。</p>
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<CoreLink>> CORE_LINK =
            REGISTER.register("core_link", () -> DataComponentType.<CoreLink>builder()
                    .persistent(CoreLink.CODEC)
                    .networkSynchronized(CoreLink.STREAM_CODEC)
                    .build());

    /**
     * 虚空装甲已装模块集合（{@code voidcore:void_armor_modules}）。
     *
     * <p>本轮只挂在<b>胸甲</b>上；值是 {@link VoidArmorModules} —— 一个不可变 record，
     * 每种模块最多 1 个。{@code persistent} 进存档，{@code networkSynchronized} 让客户端
     * 能直接读组件画 tooltip（不需要额外的同步包）。</p>
     *
     * <p><b>不设默认值</b>：{@code ItemStack#get} 返回 {@code null} 即「没有模块」。
     * 拆卸到空集时调用方必须 {@code remove} 掉组件而不是写空集
     * （见 {@code VoidArmorItem#writeModules}），否则组件会无意义地扩散到每件胸甲。</p>
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<VoidArmorModules>> VOID_ARMOR_MODULES =
            REGISTER.register("void_armor_modules", () -> DataComponentType.<VoidArmorModules>builder()
                    .persistent(VoidArmorModules.CODEC)
                    .networkSynchronized(VoidArmorModules.STREAM_CODEC)
                    .build());

    /**
     * 虚空手杖已装插件计数（{@code voidcore:void_wand_plugins}）。
     *
     * <p>与装甲的集合不同：手杖插件是<b>按类型计数</b>的（伤害插件可叠多颗），
     * 所以值是带数量的 {@link VoidWandPlugins}。同样不设默认值 ——
     * 没装插件时组件不存在。</p>
     */
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<VoidWandPlugins>> VOID_WAND_PLUGINS =
            REGISTER.register("void_wand_plugins", () -> DataComponentType.<VoidWandPlugins>builder()
                    .persistent(VoidWandPlugins.CODEC)
                    .networkSynchronized(VoidWandPlugins.STREAM_CODEC)
                    .build());
}
