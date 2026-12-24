package dev.voidcore.item;

import dev.voidcore.wand.VoidWandInteraction;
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

/**
 * 虚空手杖物品。
 *
 * <p>本类只保留物品平台回调：开始使用、松手、停止使用与使用动画。服务端按压会话、
 * 短按世界交互、玩家反馈和组件读写分别委托给 {@link VoidWandInteraction} 与
 * {@code VoidWandComponents}，避免物品类继续兼任运行时状态 owner。</p>
 */
public class VoidWandItem extends Item {

    public VoidWandItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        return VoidWandInteraction.begin(player, context.getHand(), context);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        return VoidWandInteraction.use(level, player, hand);
    }

    @Override
    public void onStopUsing(ItemStack stack, LivingEntity entity, int remaining) {
        if (entity instanceof ServerPlayer player) {
            VoidWandInteraction.stopUsing(player);
        }
    }

    @Override
    public void releaseUsing(ItemStack stack, Level level, LivingEntity entity, int timeLeft) {
        if (entity instanceof ServerPlayer player) {
            VoidWandInteraction.releaseUsing(player, stack, timeLeft);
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
