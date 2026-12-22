package dev.voidcore.armor.erosion;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BedItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DoubleHighBlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.PinkPetalsBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TurtleEggBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;

/**
 * 侵蚀领域放置限制的共享判断入口：范围、旧状态非加载读取、统一状态谓词与多格占位。
 *
 * <p>最终 {@code LevelPlacementGuardMixin} 与各前置入口共用本类，不各自复制规则。
 * 状态谓词按当前合同 6.2 的候选共同判据实现；草蔓延、结冰、液体反应、火生成及同类
 * 自然过程受统一谓词限制的目标已由所有者 e2005 确认为 CONFIRMED，但当前谓词对同 Block
 * 属性、空气清除、液体与燃烧及生物实际调用链的缺口仍待架构修订，不能将本类测试外推为
 * 完整自然/生物静止已经实现。</p>
 */
public final class VoidErosionPlacementGuard {

    private VoidErosionPlacementGuard() {
    }

    /**
     * 物品实际目标位置：点击格；双高、门、双植物追加 {@code above}；床追加水平朝向头格。
     * 结果去重且保持点击格在首位，任一目标命中领域即由调用方整次拒绝。
     */
    public static List<BlockPos> placementTargets(BlockItem item, BlockPlaceContext context) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(context, "context");
        return placementTargets(context.getClickedPos(), item, context.getHorizontalDirection());
    }

    static List<BlockPos> placementTargets(BlockPos clickedPos, Item item, Direction horizontalDirection) {
        Objects.requireNonNull(clickedPos, "clickedPos");
        Objects.requireNonNull(item, "item");
        BlockPos clicked = clickedPos.immutable();
        Block block = item instanceof BlockItem blockItem ? blockItem.getBlock() : null;
        Set<BlockPos> targets = new LinkedHashSet<>();
        targets.add(clicked);
        if (item instanceof DoubleHighBlockItem || block instanceof DoorBlock
                || block instanceof DoublePlantBlock) {
            targets.add(clicked.above());
        }
        if (item instanceof BedItem || block instanceof BedBlock) {
            targets.add(clicked.relative(Objects.requireNonNull(horizontalDirection, "horizontalDirection")));
        }
        return List.copyOf(targets);
    }

    /**
     * 候选新状态是否会命中领域放置限制。
     *
     * <p>范围外直接放行；新状态为空气（清空）放行；范围内缺少已加载区块时按新非空气拒绝。
     * 否则以已加载区块旧状态套用 {@link #isBlockedTransition(BlockState, BlockState)}。
     * 该入口供蜜脾、水瓶等已知前置分支与最终世界守卫共用。</p>
     */
    public static boolean blocksPlacement(ServerLevel level, BlockPos pos, BlockState newState) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(newState, "newState");
        if (!VoidErosionService.blocksPlacement(level, pos)) return false;
        if (newState.isAir()) return false;
        BlockState oldState = loadedBlockState(level, pos);
        if (oldState == null) return true;
        return isBlockedTransition(oldState, newState);
    }

    /** 从已加载区块读取旧状态；绝不触发区块加载，越界或未加载时返回 {@code null}。 */
    @Nullable
    public static BlockState loadedBlockState(ServerLevel level, BlockPos pos) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        if (!level.isInWorldBounds(pos)) return null;
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    /**
     * 合同 6.2 统一状态转换谓词；返回 {@code true} 表示应拒绝该世界写入。
     * 仅处理已核实 MC 类型与属性，不按来源豁免。
     */
    public static boolean isBlockedTransition(BlockState oldState, BlockState newState) {
        Objects.requireNonNull(oldState, "oldState");
        Objects.requireNonNull(newState, "newState");
        if (oldState.equals(newState)) return false;
        if (newState.isAir()) return false;

        FluidState oldFluid = oldState.getFluidState();
        FluidState newFluid = newState.getFluidState();
        boolean hasOldFluid = !oldFluid.isEmpty();
        boolean hasNewFluid = !newFluid.isEmpty();
        if (hasOldFluid && newState.getBlock() instanceof LiquidBlock
                && oldFluid.getType().isSame(newFluid.getType())) {
            return false;
        }
        if (hasNewFluid && (!hasOldFluid || !oldFluid.getType().isSame(newFluid.getType()))) {
            return true;
        }

        if (oldState.getBlock() != newState.getBlock()) {
            return true;
        }
        return increasesVerifiedStack(oldState, newState);
    }

    private static boolean increasesVerifiedStack(BlockState oldState, BlockState newState) {
        Block block = oldState.getBlock();
        if (block instanceof SnowLayerBlock) {
            return newState.getValue(SnowLayerBlock.LAYERS) > oldState.getValue(SnowLayerBlock.LAYERS);
        }
        if (block instanceof CandleBlock) {
            return newState.getValue(CandleBlock.CANDLES) > oldState.getValue(CandleBlock.CANDLES);
        }
        if (block instanceof SeaPickleBlock) {
            return newState.getValue(SeaPickleBlock.PICKLES) > oldState.getValue(SeaPickleBlock.PICKLES);
        }
        if (block instanceof TurtleEggBlock) {
            return newState.getValue(TurtleEggBlock.EGGS) > oldState.getValue(TurtleEggBlock.EGGS);
        }
        if (block instanceof PinkPetalsBlock) {
            return newState.getValue(PinkPetalsBlock.AMOUNT) > oldState.getValue(PinkPetalsBlock.AMOUNT);
        }
        if (block instanceof SlabBlock) {
            return oldState.getValue(SlabBlock.TYPE) != SlabType.DOUBLE
                    && newState.getValue(SlabBlock.TYPE) == SlabType.DOUBLE;
        }
        return false;
    }
}
