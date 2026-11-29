package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.block.PowerCoreBlock;
import dev.voidcore.block.VoidCoreBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 方块注册表（PLAN §4.1 #1 / #3）。 */
public final class ModBlocks {

    private ModBlocks() {
    }

    public static final DeferredRegister<Block> REGISTER =
            DeferredRegister.create(Registries.BLOCK, VoidCore.MODID);

    /**
     * 虚空核心：三层压缩的合成产物，同时是发电核心的合成材料。惰性方块，无 BlockEntity。
     * 硬度/抗爆照黑曜石（50 / 1200），创造模式仍可一击破坏。
     */
    public static final DeferredHolder<Block, VoidCoreBlock> VOID_CORE = REGISTER.register("void_core",
            () -> new VoidCoreBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, 1200.0F)
                    .sound(SoundType.STONE)));

    /**
     * 发电核心：承载 BlockEntity，接 ME 网格。
     *
     * <p>TODO(C)：S3 起改为 {@code AEBaseEntityBlock<PowerCoreBlockEntity>}（PLAN §6.1），
     * 并在 FMLCommonSetupEvent 里 {@code setBlockEntity(...)}；本环用原版基类保证可编译。</p>
     */
    public static final DeferredHolder<Block, PowerCoreBlock> POWER_CORE = REGISTER.register("power_core",
            () -> new PowerCoreBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, 1200.0F)
                    .sound(SoundType.STONE)));
}
