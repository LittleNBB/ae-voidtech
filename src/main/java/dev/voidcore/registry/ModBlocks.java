package dev.voidcore.registry;

import dev.voidcore.VoidCore;
import dev.voidcore.block.PowerCoreBlock;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 方块注册表（PLAN §4.1 #1 / #3）。
 *
 * <p><b>2026-12-03 用户裁决</b>：原 {@code void_core}（虚空核心方块）<b>已删除</b>，
 * 它改为材料物品，登记在 {@link ModItems#VOID_CORE}（显示名「虚空结晶」）。
 * 连带删除：{@code block/VoidCoreBlock.java}、
 * {@code assets/voidcore/blockstates/void_core.json}、
 * {@code assets/voidcore/models/block/void_core.json}、
 * {@code assets/voidcore/textures/block/void_core.png}、
 * {@code data/voidcore/loot_table/blocks/void_core.json}，
 * 以及 {@code data/minecraft/tags/block/mineable/pickaxe.json} 里对它的引用。
 * 旧存档中<b>已放置</b>的该方块会消失（开发期可接受，用户明确认可）。</p>
 */
public final class ModBlocks {

    private ModBlocks() {
    }

    public static final DeferredRegister<Block> REGISTER =
            DeferredRegister.create(Registries.BLOCK, VoidCore.MODID);

    /**
     * 虚空核心（发电机器）：承载 BlockEntity，接 ME 网格。显示名由「发电核心」改为「虚空核心」。
     *
     * <p><b>已完成（不再是 TODO）</b>：{@link PowerCoreBlock} 自 S3 起已经是
     * {@code AEBaseEntityBlock<PowerCoreBlockEntity>}（{@code block/PowerCoreBlock.java:55}），
     * 且 {@code setBlockEntity(...)} 已在 {@code VoidCore} 的 {@code FMLCommonSetupEvent}
     * 里调用（不调用 → {@code newBlockEntity} 里 NPE，见 PLAN §6.1B）。
     * 早先那条「本环用原版基类保证可编译」的说明描述的是 S3 之前的状态，已过时。</p>
     */
    public static final DeferredHolder<Block, PowerCoreBlock> POWER_CORE = REGISTER.register("power_core",
            () -> new PowerCoreBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(50.0F, 1200.0F)
                    .sound(SoundType.STONE)));
}
