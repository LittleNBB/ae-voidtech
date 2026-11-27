package dev.voidcore.item;

import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.CoreLink;
import dev.voidcore.menu.PowerCoreMenu;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.registry.ModDataComponents;
import dev.voidcore.VoidCoreConfig;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空核心升级面板（PLAN §4.1 #6 / §6.4）。
 *
 * <p>职责：右键发电核心 = 绑定（写 {@link CoreLink} 组件）；右键空中 = 校验绑定并打开核心 GUI；
 * tooltip 显示绑定坐标或「未绑定」。</p>
 *
 * <p>绑定是**纯数据组件**（{@code voidcore:core_link}，persistent + networkSynchronized），
 * 不往物品 NBT 里塞字符串坐标，也不引入任何自定义网络包：打开 GUI 走
 * {@code IPlayerExtension#openMenu(MenuProvider, Consumer<RegistryFriendlyByteBuf>)}
 * （1.21.1 的 NeoForge 没有 {@code NetworkHooks}），缓冲里只写一个 {@link BlockPos}。</p>
 */
public class VoidCorePanelItem extends Item {

    public VoidCorePanelItem(Properties properties) {
        super(properties);
    }

    // ---- 绑定（右键方块）------------------------------------------------------------------

    /**
     * 右键方块：目标若是 {@code voidcore:power_core}，服务端写组件并提示
     * {@code voidcore.msg.linked}（PLAN §6.4）。
     *
     * <p>先判定方块类型再分支 side：这样客户端与服务端对「点到的不是核心」给出同一个
     * {@link InteractionResult#PASS}，不会出现手臂动画和实际结果不一致。</p>
     */
    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        ItemStack stack = context.getItemInHand();
        // 只认发电核心（右键别的方块仍然交给原版/其它模组处理）。
        if (!level.getBlockState(pos).is(ModBlocks.POWER_CORE.get())) {
            return InteractionResult.PASS;
        }
        // 客户端只负责播放动作；真正的绑定必须发生在服务端（PLAN §7.1 服务端权威）。
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        stack.set(ModDataComponents.CORE_LINK.get(), new CoreLink(level.dimension(), pos));
        player.getInventory().setChanged(); // 组件改了：标记背包脏，保证客户端 tooltip 立刻变
        // 现有 lang 的 voidcore.msg.linked 是 4 参："已绑定发电核心：%1$s (%2$s, %3$s, %4$s)"。
        player.displayClientMessage(Component.translatable("voidcore.msg.linked",
                level.dimension().location().toString(),
                pos.getX(), pos.getY(), pos.getZ()), false);
        return InteractionResult.SUCCESS;
    }

    // ---- 打开 GUI（右键空中）--------------------------------------------------------------

    /**
     * 右键空中：读组件 → 校验（BE 存在 / 维度 / 距离）→ 服务端 {@code openMenu}；
     * 绑定点已失效则清组件并发 {@code voidcore.msg.panel.link_broken}（PLAN §6.4）。
     *
     * <p>校验顺序刻意先「目标还在不在」，再「维度政策」，最后「距离」——失效的绑定先被清掉，
     * 玩家不必手动重新绑定同一堆烂数据。</p>
     */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        CoreLink link = stack.get(ModDataComponents.CORE_LINK.get());
        if (link == null) {
            if (!level.isClientSide()) {
                player.displayClientMessage(Component.translatable("voidcore.msg.panel.unbound"), false);
            }
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide()) {
            return InteractionResultHolder.success(stack); // 服务端决定是否真的开窗
        }

        // ---- 以下全部是服务端（level 必为 ServerLevel）----
        if (!(level instanceof ServerLevel current)) {
            return InteractionResultHolder.pass(stack);
        }
        MinecraftServer server = current.getServer();
        ServerLevel target = server == null ? null : server.getLevel(link.dimension());
        PowerCoreBlockEntity core = target == null
                ? null
                : (target.getBlockEntity(link.pos()) instanceof PowerCoreBlockEntity be ? be : null);
        if (core == null) {
            return clearAndPass(player, stack); // 方块被拆 / 区块丢失 / 被换成了别的方块
        }
        // 跨维度政策（config，默认允许；关掉后绑定跨维度即视为失效）。
        if (!target.dimension().equals(current.dimension())
                && !VoidCoreConfig.LINK_CROSS_DIMENSION.get()) {
            return clearAndPass(player, stack);
        }
        // 距离上限（config，0 = 不限）。跨维度时距离无意义，只在同维度校验。
        double maxDistance = VoidCoreConfig.LINK_MAX_DISTANCE.get();
        if (target.dimension().equals(current.dimension()) && maxDistance > 0.0D
                && player.distanceToSqr(Vec3.atCenterOf(link.pos())) > maxDistance * maxDistance) {
            // 走远了不算绑定失效（回来还能用），所以只提示、不清组件。
            player.displayClientMessage(Component.translatable("voidcore.msg.link.too_far"), false);
            return InteractionResultHolder.pass(stack);
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResultHolder.pass(stack);
        }
        // openMenu 的第二个参数是「给客户端构造菜单用的附加数据」写手：
        // 这里只写 BlockPos，客户端由 PowerCoreMenu 的 (int, Inventory, FriendlyByteBuf)
        // 构造函数里的 buf.readBlockPos() 读回（IMenuTypeExtension 的工厂负责分派）。
        BlockPos corePos = core.getBlockPos();
        serverPlayer.openMenu(new SimpleMenuProvider(
                        (containerId, inventory, p) -> new PowerCoreMenu(containerId, inventory, core),
                        Component.translatable("gui.voidcore.power_core")),
                buf -> buf.writeBlockPos(corePos));
        return InteractionResultHolder.success(stack);
    }

    /** 绑定失效的公共出口：清组件 + 提示 + PASS（下次右键会回到「未绑定」状态）。 */
    private static InteractionResultHolder<ItemStack> clearAndPass(Player player, ItemStack stack) {
        stack.set(ModDataComponents.CORE_LINK.get(), null);
        player.getInventory().setChanged(); // 组件清了：同步给客户端，tooltip 回到「未绑定」
        player.displayClientMessage(Component.translatable("voidcore.msg.panel.link_broken"), false);
        return InteractionResultHolder.pass(stack);
    }

    // ---- tooltip -------------------------------------------------------------------------

    /** 绑定状态下显示维度 + 坐标；未绑定显示引导文案（PLAN §6.4）。 */
    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        CoreLink link = stack.get(ModDataComponents.CORE_LINK.get());
        if (link == null) {
            tooltip.add(Component.translatable("item.voidcore.void_core_panel.tooltip.unbound")
                    .withStyle(ChatFormatting.DARK_GRAY));
        } else {
            tooltip.add(Component.translatable("item.voidcore.void_core_panel.tooltip.linked",
                            link.dimension().location().toString(),
                            link.pos().getX(), link.pos().getY(), link.pos().getZ())
                    .withStyle(ChatFormatting.GRAY));
        }
    }
}
