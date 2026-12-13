package dev.voidcore.item;

import dev.voidcore.armor.erosion.VoidErosionService;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.compat.ae2.VoidArmorWirelessLink;
import dev.voidcore.logic.VoidSlashGesture;
import dev.voidcore.registry.ModDataComponents;
import dev.voidcore.wand.VoidSlashNetwork;
import dev.voidcore.wand.VoidSlashService;
import dev.voidcore.wand.VoidWandPlugins;
import dev.voidcore.world.VoidTerrain;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public class VoidWandItem extends Item {

    private static final String NEED_CRYSTAL = "item.voidcore.void_wand.need_crystal";

    private static final String PROTECTED = "item.voidcore.void_wand.protected";
    private static final Map<ServerPlayer, Press> PRESSES = new HashMap<>();

    private record Target(BlockPos pos, Direction face, BlockState state, boolean sneaking) {}

    private static final class Press {
        final ServerLevel level;
        final InteractionHand hand;
        final ItemStack wand;
        final Target target;
        VoidSlashNetwork.Release release;

        Press(ServerPlayer player, InteractionHand hand, @Nullable Target target) {
            this.level = player.serverLevel();
            this.hand = hand;
            this.wand = player.getItemInHand(hand);
            this.target = target;
        }

        boolean active(ServerPlayer player) {
            return player.isAlive() && !player.isRemoved() && !player.isSpectator() && player.level() == level
                    && player.isUsingItem() && player.getUsedItemHand() == hand
                    && player.getItemInHand(hand) == wand && player.getUseItem() == wand;
        }
    }

    public VoidWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        return begin(player, context.getHand(), context);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!VoidSlashService.canSlash(stack)) {
            return InteractionResultHolder.pass(stack);
        }
        return new InteractionResultHolder<>(begin(player, hand, null), stack);
    }

    private InteractionResult begin(Player player, InteractionHand hand, @Nullable UseOnContext context) {
        if (player.isUsingItem()) {
            return InteractionResult.CONSUME;
        }
        player.startUsingItem(hand);
        if (player instanceof ServerPlayer serverPlayer && player.isUsingItem()) {
            Target target = null;
            if (context != null) {
                BlockPos pos = context.getClickedPos().immutable();
                Level level = player.level();
                if (level.isInWorldBounds(pos) && level.hasChunkAt(pos)) {
                    target = new Target(pos, context.getClickedFace(), level.getBlockState(pos), player.isShiftKeyDown());
                }
            }
            PRESSES.put(serverPlayer, new Press(serverPlayer, hand, target));
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide());
    }

    public static void submit(ServerPlayer player, VoidSlashNetwork.Release release) {
        Press press = PRESSES.get(player);
        if (press != null && press.active(player) && press.release == null) {
            press.release = release;
        }
    }

    public static void discardInvalidPresses() {
        PRESSES.entrySet().removeIf(entry -> !entry.getValue().active(entry.getKey()));
    }

    public static void clearPresses() {
        PRESSES.clear();
    }

    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) {
            PRESSES.remove(player);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (!(entity instanceof ServerPlayer player)) {
            return;
        }
        Press press = PRESSES.remove(player);
        if (press == null || !press.active(player) || press.release == null) {
            return;
        }
        var aim = press.release.aim();
        if (aim != null) {
            if (aim.valid()) {
                VoidSlashService.launch(player, stack, aim);
            }
        } else if (press.target != null && getUseDuration(stack, player) - timeLeft < VoidSlashGesture.HOLD_TICKS) {
            editBlock(player, stack, press.target);
        }
    }

    private void editBlock(ServerPlayer player, ItemStack stack, Target hit) {
        ServerLevel serverLevel = player.serverLevel();
        BlockPos clicked = hit.pos;
        if (!player.canInteractWithBlock(clicked, 1.0) || !serverLevel.hasChunkAt(clicked)
                || !serverLevel.mayInteract(player, clicked) || serverLevel.getBlockState(clicked) != hit.state) {
            return;
        }
        // 命中任一虚空变体都算「在还原」—— 领域地表层的可站立虚空也要能用手杖还原。
        // inField 单独记一份：领域内的格子要走 release（逐格释放并重算转化范围），
        // 不能走 VoidTerrain.restore —— 后者只还原单个方块，领域状态不会跟着更新。
        boolean inField = VoidErosionService.protectedBlock(serverLevel, clicked);
        boolean restoring = inField || VoidSpaceBlock.isVoid(hit.state);
        boolean sneaking = hit.sneaking;

        // 目标格：命中虚空就还原它；否则默认转化被点格。
        BlockPos target = clicked;
        if (!restoring && sneaking) {
            BlockPos adjacent = clicked.relative(hit.face);
            // 潜行模式只在外侧是可放置的空气时生效，绝不在被占时回退毁掉点击的方块。
            if (!isOpenAir(serverLevel, adjacent)) {
                fail(player, PROTECTED);
                return;
            }
            target = adjacent;
        }

        // 先确认付得起（背包或网络）：缺货直接拦下，不执行任何改动。
        if (!VoidArmorWirelessLink.hasVoidCrystal(player)) {
            needCrystal(player);
            return;
        }

        if (!mayEdit(serverLevel, player, target, stack, hit.face)) {
            fail(player, PROTECTED);
            return;
        }

        boolean applied = inField ? VoidErosionService.release(serverLevel, target) : restoring
                ? VoidTerrain.restore(serverLevel, target, sneaking)
                : VoidTerrain.convert(serverLevel, target);
        if (!applied) {
            fail(player, PROTECTED);
            return;
        }

        // 改动成功才扣；创造模式不扣。
        VoidArmorWirelessLink.consumeVoidCrystal(player);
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

    public static void needCrystal(Player player) {
        fail(player, NEED_CRYSTAL);
    }

    private static void fail(Player player, String messageKey) {
        player.displayClientMessage(
                Component.translatable(messageKey).withStyle(ChatFormatting.GRAY), true);
    }

    // =========================================================================
    // 插件读写
    // =========================================================================

    /** 读插件计数：没有组件时返回空。 */
    public static VoidWandPlugins readPlugins(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return VoidWandPlugins.EMPTY;
        }
        VoidWandPlugins plugins = stack.get(ModDataComponents.VOID_WAND_PLUGINS.get());
        return plugins == null ? VoidWandPlugins.EMPTY : plugins;
    }

    /** 写插件计数：空集时移除整个组件，不给每根手杖都存一个空组件。 */
    public static void writePlugins(ItemStack stack, VoidWandPlugins plugins) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (plugins == null || plugins.isEmpty()) {
            stack.remove(ModDataComponents.VOID_WAND_PLUGINS.get());
        } else {
            stack.set(ModDataComponents.VOID_WAND_PLUGINS.get(), plugins);
        }
    }

    @Override
    public int getUseDuration(ItemStack stack, LivingEntity entity) {
        return 72000;
    }

    @Override
    public UseAnim getUseAnimation(ItemStack stack) {
        return UseAnim.NONE;
    }

}
