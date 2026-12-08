package dev.voidcore.item;

import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModItems;
import dev.voidcore.world.VoidTerrain;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 右键转化或还原格位。潜行时改为转化普通方块外侧的空气，或将虚空清回空气。
 *
 * <p>用 {@code onItemUseFirst} 统一拦截：它在方块自己的 {@code useItemOn} 之前触发，
 * 工作台、箱子这类右键开界面的方块不会被吞掉点击。客户端拿着手杖点击时返回
 * {@link InteractionResult#SUCCESS} 让本地交互停下，服务端才做实际判定。</p>
 *
 * <p>成功才扣 1 颗 {@code voidcore:void_core}（创造免耗），失败不扣。</p>
 */
public class VoidWandItem extends Item {

    private static final String NEED_CRYSTAL = "item.voidcore.void_wand.need_crystal";

    private static final String PROTECTED = "item.voidcore.void_wand.protected";

    public VoidWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getLevel().isClientSide()) {
            // 客户端先停下本地交互，避免工作台之类在服务端被拦后仍开了界面。
            return InteractionResult.SUCCESS;
        }
        if (!(context.getLevel() instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }

        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }

        BlockPos clicked = context.getClickedPos();
        // 边界/载入都先确认，避免 getBlockState 在未加载区块上触发加载。
        if (!serverLevel.isInWorldBounds(clicked) || !serverLevel.hasChunkAt(clicked)) {
            return InteractionResult.PASS;
        }
        BlockState clickedState = serverLevel.getBlockState(clicked);
        boolean restoring = clickedState.is(ModBlocks.VOID_SPACE.get());
        boolean sneaking = player.isShiftKeyDown();

        // 目标格：命中虚空就还原它；否则默认转化被点格。
        BlockPos target = clicked;
        if (!restoring && sneaking) {
            BlockPos adjacent = clicked.relative(context.getClickedFace());
            // 潜行模式只在外侧是可放置的空气时生效，绝不在被占时回退毁掉点击的方块。
            if (!isOpenAir(serverLevel, adjacent)) {
                return fail(player, PROTECTED);
            }
            target = adjacent;
        }

        // 先找待扣的结晶：缺货直接拦下，不执行任何改动。
        ItemStack crystal = findCrystal(player);
        if (crystal == null) {
            return fail(player, NEED_CRYSTAL);
        }

        if (!mayEdit(serverLevel, player, target, stack, context.getClickedFace())) {
            return fail(player, PROTECTED);
        }

        boolean applied = restoring
                ? VoidTerrain.restore(serverLevel, target, sneaking)
                : VoidTerrain.convert(serverLevel, target);
        if (!applied) {
            return fail(player, PROTECTED);
        }

        // 只扣查过的那一栈；创造模式免耗。
        if (!player.getAbilities().instabuild) {
            crystal.shrink(1);
            player.getInventory().setChanged();
        }
        return InteractionResult.CONSUME;
    }

    /** 与放置方块同级的权限检查；{@code mayUseItemAt} 用调用方传入的手杖栈。 */
    private boolean mayEdit(ServerLevel level, Player player, BlockPos pos, ItemStack stack, Direction face) {
        if (!player.mayBuild()) {
            return false;
        }
        if (!level.mayInteract(player, pos)) {
            return false;
        }
        return player.mayUseItemAt(pos, face, stack);
    }

    /**
     * 这一格是否是可放置的空空气 —— 先查边界与区块载入，避免读未加载区块。
     */
    private boolean isOpenAir(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos) || !level.hasChunkAt(pos)) {
            return false;
        }
        return level.getBlockState(pos).isAir();
    }

    /** 背包里第一颗待扣的结晶；创造模式返回空栈占位，缺货返回 {@code null}。 */
    private ItemStack findCrystal(Player player) {
        if (player.getAbilities().instabuild) {
            return ItemStack.EMPTY;
        }
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack slot = inventory.getItem(i);
            if (slot.is(ModItems.VOID_CORE.get())) {
                return slot;
            }
        }
        return null;
    }

    private InteractionResult fail(Player player, String messageKey) {
        player.displayClientMessage(
                Component.translatable(messageKey).withStyle(ChatFormatting.GRAY), true);
        return InteractionResult.FAIL;
    }
}
