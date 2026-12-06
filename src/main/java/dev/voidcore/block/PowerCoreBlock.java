package dev.voidcore.block;

import appeng.block.AEBaseEntityBlock;
import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.PowerCoreInteraction;
import dev.voidcore.menu.PowerCoreMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * 发电核心方块：承载 {@link PowerCoreBlockEntity}，接入 ME 网格。
 *
 * <p>必须继承 AE2 的 {@link AEBaseEntityBlock}：{@code AEBaseBlockEntity#getItemFromBlockEntity()}
 * 与基类的朝向/属性/命名逻辑都假定方块是 AE 方块（PLAN §6.1A）。</p>
 *
 * <p>两个“不做”：不覆写 {@code newBlockEntity}（基类靠 {@code setBlockEntity(...)}，
 * 见 {@code VoidCore} 的 {@code FMLCommonSetupEvent}）；不加朝向属性（基类
 * {@code getOrientationStrategy()} 默认 none）。</p>
 *
 * <h2>右键路由</h2>
 * <pre>
 *   旁观                          → 不接管
 *   潜行 + 主手方块物品            → 不接管，原版放置/使用照常
 *   潜行 + 主手非方块物品          → 投料 1 个
 *   其余（普通右键，空手或手持任意物品）→ 只读状态 GUI，不消耗
 * </pre>
 *
 * <p>判定统一在 {@link #interactionFor(ItemStack, Player)}（包装
 * {@link PowerCoreInteraction#decide}），方块层只执行结果。</p>
 *
 * <p>{@link #onRightClickBlock} 存在的原因：1.21.1 的
 * {@code ServerPlayerGameMode#useItemOn} 以
 * {@code getUseBlock().isTrue() || (isDefault() && !(isSecondaryUseActive() && 手非空))}
 * 决定是否调用方块使用，所以潜行手持物品时 {@code useItemOn} 根本不会被调用
 * （随后是 {@code Item#useOn}，即放置）。事件里只设 {@code useBlock=TRUE} 把派发纠正回来，
 * 不动 {@code useItem}，别的物品的 {@code onItemUseFirst} 仍优先。投料被拒时
 * {@code useItemOn} 仍返回 {@code SUCCESS}，因此不会滑到放置。</p>
 */
public class PowerCoreBlock extends AEBaseEntityBlock<PowerCoreBlockEntity> {

    public static final MapCodec<PowerCoreBlock> CODEC = simpleCodec(PowerCoreBlock::new);

    public PowerCoreBlock(Properties properties) {
        super(properties);
    }

    /** 1.20.5+ 方块子类要提供 codec；返回具体类型以协变匹配抽象声明。 */
    @Override
    public MapCodec<PowerCoreBlock> codec() {
        return CODEC;
    }

    /** 基类默认可能是 INVISIBLE，明确要求渲染模型（PLAN §4.2）。 */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /** 两个分发点共用的判定入口：四个入参只在这里写一次。 */
    private static PowerCoreInteraction.Action interactionFor(ItemStack stack, Player player) {
        return PowerCoreInteraction.decide(
                stack.isEmpty(),
                player.isSecondaryUseActive(),
                stack.getItem() instanceof BlockItem,
                player.isSpectator());
    }

    /**
     * 游戏总线监听：把「潜行 + 手持非方块物品右键本方块」的派发纠正回 {@code useItemOn}。
     *
     * <p>只改派发（{@code useBlock=TRUE}），扣物品仍在 {@link #useItemOn}，两端天然一致。
     * 别处已取消、或 {@code useBlock}/{@code useItem} 被显式设为 {@code FALSE} 时不动手。
     * 注册点在 {@code VoidCore} 构造函数。</p>
     */
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (event.getUseBlock().isFalse() || event.getUseItem().isFalse()) {
            return;
        }
        Player player = event.getEntity();
        Level level = player.level();
        BlockPos pos = event.getPos();
        if (!(level.getBlockState(pos).getBlock() instanceof PowerCoreBlock)) {
            return;
        }
        if (!(level.getBlockEntity(pos) instanceof PowerCoreBlockEntity)) {
            return;
        }
        ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
        if (interactionFor(stack, player) != PowerCoreInteraction.Action.FEED) {
            return;
        }
        // 绕过原版潜行旁路。useItem 保持 DEFAULT：其他物品的 onItemUseFirst 仍优先。
        event.setUseBlock(TriState.TRUE);
    }

    /**
     * 主手右键：普通右键开状态页，潜行 + 非方块物品投料。
     *
     * <p>FEED 分支无论 {@code feed} 成败都返回 {@code SUCCESS}：消费动作会让原版
     * 不再走 {@code Item#useOn}，投料被拒（槽满、工具类物品）也不会滑到放置。
     * OPEN_STATUS 分支不碰物品栈。副手不单开一条路，避免弹出两次菜单。</p>
     */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                           Player player, InteractionHand hand, BlockHitResult hitResult) {
        if (hand != InteractionHand.MAIN_HAND) {
            return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
        }
        PowerCoreInteraction.Action action = interactionFor(stack, player);
        if (action == PowerCoreInteraction.Action.FEED) {
            if (!stack.isEmpty() && level.getBlockEntity(pos) instanceof PowerCoreBlockEntity core) {
                if (!level.isClientSide() && core.feed(stack, player) && !player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                return ItemInteractionResult.SUCCESS;
            }
        }
        if (action == PowerCoreInteraction.Action.OPEN_STATUS) {
            return openStatus(level, pos, player)
                    ? ItemInteractionResult.SUCCESS
                    : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        // 旁观 / 潜行放置方块 / 无 BE：交回 AE 基类（工具类交互）。
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    /**
     * 空手右键兜底：只有判定本身就是「开状态页」时才接管，
     * 避免把旁观者或原版潜行放置的右键顺手变成开窗。
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (interactionFor(player.getMainHandItem(), player) != PowerCoreInteraction.Action.OPEN_STATUS) {
            return InteractionResult.PASS;
        }
        return openStatus(level, pos, player) ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    /**
     * 打开只读状态页（两条右键路径的唯一实现）。
     *
     * <p>开窗必须在服务端（{@link ServerPlayer#openMenu}）；客户端调用 {@code Player#openMenu} 是空实现，
     * 所以这里显式分支，客户端只返回用于挥臂。readOnly 通过附加数据下发——客户端没有 BE，
     * 无法自行推断这是状态页还是升级终端页，必须在
     * {@code PowerCoreMenu(int, Inventory, FriendlyByteBuf)} 里按同样顺序读回。</p>
     *
     * @return {@code true} = 已处理；{@code false} = 无 BE，交回原版
     */
    private static boolean openStatus(Level level, BlockPos pos, Player player) {
        if (!(level.getBlockEntity(pos) instanceof PowerCoreBlockEntity core)) {
            return false;
        }
        if (level.isClientSide()) {
            return true;
        }
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        BlockPos corePos = core.getBlockPos();
        serverPlayer.openMenu(new SimpleMenuProvider(
                        (containerId, inventory, p) -> new PowerCoreMenu(containerId, inventory, core, true),
                        Component.translatable("gui.voidcore.power_core.status")),
                buf -> {
                    buf.writeBlockPos(corePos);
                    buf.writeBoolean(true);
                });
        return true;
    }
}
