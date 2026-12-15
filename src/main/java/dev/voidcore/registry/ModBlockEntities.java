package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.MatterConversionControllerBlockEntity;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.blockentity.VoidComponentWorkbenchBlockEntity;
import dev.voidcore.blockentity.VoidTntBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 方块实体注册表（PLAN §4.1 #5）。 */
public final class ModBlockEntities {

    private ModBlockEntities() {
    }

    public static final DeferredRegister<BlockEntityType<?>> REGISTER =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, VoidCore.MODID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PowerCoreBlockEntity>> POWER_CORE =
            REGISTER.register("power_core", () -> BlockEntityType.Builder
                    .of(PowerCoreBlockEntity::new, ModBlocks.POWER_CORE.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<MatterConversionControllerBlockEntity>>
            MATTER_CONVERSION_CONTROLLER = REGISTER.register("matter_conversion_controller", () -> BlockEntityType.Builder
                    .of(MatterConversionControllerBlockEntity::new, ModBlocks.MATTER_CONVERSION_CONTROLLER.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VoidTntBlockEntity>> VOID_TNT =
            REGISTER.register("void_tnt", () -> BlockEntityType.Builder
                    .of(VoidTntBlockEntity::new, ModBlocks.VOID_TNT.get())
                    .build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VoidComponentWorkbenchBlockEntity>>
            VOID_COMPONENT_WORKBENCH = REGISTER.register("void_component_workbench", () -> BlockEntityType.Builder
                    .of(VoidComponentWorkbenchBlockEntity::new, ModBlocks.VOID_COMPONENT_WORKBENCH.get())
                    .build(null));
}
