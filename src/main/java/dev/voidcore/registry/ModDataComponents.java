package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.logic.CoreLink;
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
}
