package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 虚空核心方块（PLAN §4.1 #1）：三层压缩的合成产物，同时是发电核心的合成材料。
 *
 * <p>惰性方块：没有 BlockEntity、没有交互、没有 tick。硬度/抗爆在 {@code registry/ModBlocks}
 * 里按黑曜石给（50 / 1200）。</p>
 */
public class VoidCoreBlock extends Block {

    public static final MapCodec<VoidCoreBlock> CODEC = simpleCodec(VoidCoreBlock::new);

    public VoidCoreBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }
}
