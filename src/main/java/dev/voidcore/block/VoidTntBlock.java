package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.VoidTntBlockEntity;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;

public class VoidTntBlock extends BaseEntityBlock {

    public static final MapCodec<VoidTntBlock> CODEC = simpleCodec(VoidTntBlock::new);

    public static final BooleanProperty ARMED = BooleanProperty.create("armed");

    public static final IntegerProperty SIZE = IntegerProperty.create("size", 1, 16);

    public static final int MIN_SIZE = 1;
    public static final int MAX_SIZE = 16;
    public static final int DEFAULT_SIZE = 4;

    public static final int FUSE_TICKS = 40;

    public static final String SIZE_MESSAGE_KEY = "block.voidcore.void_tnt.size";

    public VoidTntBlock(BlockBehaviour.Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(ARMED, Boolean.FALSE)
                .setValue(SIZE, DEFAULT_SIZE));
    }

    @Override
    public MapCodec<VoidTntBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ARMED, SIZE);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new VoidTntBlockEntity(pos, state);
    }

    @Override
    public float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (state.getValue(ARMED)) {
            return 0.0F;
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                           Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }

        if (stack.isEmpty()) {
            if (state.getValue(ARMED)) {
                return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
            }
            adjustSize(level, pos, state, player);
            return ItemInteractionResult.SUCCESS;
        }

        if (stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)) {
            if (level.isClientSide()) {
                return ItemInteractionResult.SUCCESS;
            }
            // 已点燃：直接放行，不重复消耗打火石/火焰弹，也不重置引信。
            if (state.getValue(ARMED)) {
                return ItemInteractionResult.CONSUME;
            }
            ignite(stack, state, level, pos, player, hand);
            return ItemInteractionResult.sidedSuccess(false);
        }

        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (!player.getMainHandItem().isEmpty() || state.getValue(ARMED)) {
            return InteractionResult.PASS;
        }
        adjustSize(level, pos, state, player);
        return InteractionResult.SUCCESS;
    }

    private static void adjustSize(Level level, BlockPos pos, BlockState state, Player player) {
        if (level.isClientSide()) {
            return;
        }
        int current = state.getValue(SIZE);
        int next;
        if (player.isSecondaryUseActive()) {
            next = current <= MIN_SIZE ? MAX_SIZE : current - 1;
        } else {
            next = current >= MAX_SIZE ? MIN_SIZE : current + 1;
        }
        level.setBlock(pos, state.setValue(SIZE, next), Block.UPDATE_ALL);

        player.displayClientMessage(Component.translatable(SIZE_MESSAGE_KEY, next), true);
    }

    private static void ignite(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                               InteractionHand hand) {
        if (state.getValue(ARMED)) {
            return;
        }
        if (!level.setBlock(pos, state.setValue(ARMED, Boolean.TRUE), Block.UPDATE_ALL)) {
            // 置 ARMED 失败就不消耗物品、不点火。
            return;
        }
        if (level.getBlockEntity(pos) instanceof VoidTntBlockEntity entity) {
            entity.beginConversion();
        }
        level.playSound(null, pos, SoundEvents.TNT_PRIMED, SoundSource.BLOCKS, 1.0F, 1.0F);
        level.gameEvent(player, GameEvent.PRIME_FUSE, pos);
        level.scheduleTick(pos, state.getBlock(), FUSE_TICKS);
        player.awardStat(Stats.ITEM_USED.get(stack.getItem()));

        if (!player.getAbilities().instabuild) {
            if (stack.is(Items.FLINT_AND_STEEL)) {
                stack.hurtAndBreak(1, player, LivingEntity.getSlotForHand(hand));
            } else {
                stack.consume(1, player);
            }
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!state.getValue(ARMED)) {
            return;
        }
        if (level.getBlockEntity(pos) instanceof VoidTntBlockEntity entity) {
            entity.tickConversion(state);
        }
    }
}
