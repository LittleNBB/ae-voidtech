package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;

/**
 * 让物质转换控制器与透镜能沿倾斜环的任一方位放置。
 *
 * <p><b>可继承</b>：本类不是 {@code final}，{@link #codec()} 的返回类型是
 * {@code MapCodec<? extends MatterConversionDirectionalBlock>}，因此子类
 * （如 {@link MatterConversionControllerBlock}）只需提供自己的 codec，
 * 放置 / 旋转 / 镜像逻辑一律继承，不必重写。</p>
 */
public class MatterConversionDirectionalBlock extends DirectionalBlock {

    /** 基类自身的 codec（透镜等直接实例化本类的场景使用）。 */
    public static final MapCodec<MatterConversionDirectionalBlock> CODEC =
            simpleCodec(MatterConversionDirectionalBlock::new);

    public MatterConversionDirectionalBlock(BlockBehaviour.Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<? extends MatterConversionDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }
}
