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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 发电核心方块（PLAN §4.1 #3 / §6.1）：承载 {@link PowerCoreBlockEntity}，接入 ME 网格。
 *
 * <p><b>必须继承 AE2 的 {@link AEBaseEntityBlock}</b>（javap 实测：
 * {@code abstract class AEBaseEntityBlock<P extends AEBaseBlockEntity> extends AEBaseBlock implements EntityBlock}），
 * 理由见 PLAN §6.1A 第 3 条：{@code AEBaseBlockEntity#getItemFromBlockEntity()} 假定方块是 AE 方块，
 * 且 {@code AEBaseBlock} 的朝向/属性/命名逻辑都建立在这个假设上。</p>
 *
 * <p><b>两个“不做”</b>：</p>
 * <ul>
 *   <li>**不覆写 {@code newBlockEntity}**：基类实现是 {@code blockEntityType.create(pos, state)}，
 *       依赖 {@code setBlockEntity(...)} 在 {@code FMLCommonSetupEvent} 里被调用过
 *       （见 {@code VoidCore} 构造函数；不调用 → NPE，PLAN §6.1B 关键约束）。</li>
 *   <li>**不加朝向/变体属性**：基类 {@code getOrientationStrategy()} 默认 {@code OrientationStrategies.none()}，
 *       所以 blockstate 保持 {@code {"variants": {"": ...}}}（PLAN §4.2）。</li>
 * </ul>
 *
 * <h2>右键判定顺序（用户裁决 2026-11：「发电核心点开只能查看状态，在虚空升级终端里才能查看升级」）</h2>
 * <pre>
 *   空手        → 打开只读状态 GUI（Service 端 openMenu，readOnly = true）
 *   手持任意物品 → 投料 1 个（M1 主通道，绝不开窗）
 *   旁观模式    → PASS（不投料、不开窗）
 * </pre>
 *
 * <p>这三条<b>不是</b>在本类里各写一遍 if，而是统一交给
 * {@link PowerCoreInteraction#decide(boolean, boolean)} 判定（纯函数，{@code logic/} 下零 MC 依赖，
 * 由 {@code PowerCoreInteractionTest} 覆盖）。本类只负责执行判定结果 —— 这样「顺序」这条
 * 唯一的逻辑就有单测，而「真的弹窗 / 真的扣物品」留在实机验证。</p>
 *
 * <p>原 {@code void_core_panel} 的特殊分支已删除（该物品已废弃，见 {@code PLAN_V2} 与
 * {@code ModItems} 的注释）：现在<b>没有任何物品能打开 GUI</b>，开窗入口只剩空手，
 * 于是「手持物品」永远只能是投料，投料通道不会被打断。</p>
 */
public class PowerCoreBlock extends AEBaseEntityBlock<PowerCoreBlockEntity> {

    public static final MapCodec<PowerCoreBlock> CODEC = simpleCodec(PowerCoreBlock::new);

    public PowerCoreBlock(Properties properties) {
        super(properties);
    }

    /**
     * 1.20.5+ 每个方块子类都要提供 codec（PLAN §6.1B [UNVERIFIED]：AE 基类是否已提供）。
     *
     * <p>返回类型写成具体类 {@code MapCodec<PowerCoreBlock>}：它能协变匹配任何
     * {@code MapCodec<? extends ...>} 的抽象声明，且 {@code public} 加宽不会与 {@code protected} 冲突。</p>
     */
    @Override
    public MapCodec<PowerCoreBlock> codec() {
        return CODEC;
    }

    /** 基类默认可能是 INVISIBLE，明确要求渲染方块模型（PLAN §4.2 的 blockstate/model）。 */
    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /**
     * 手持物品右键：投料（PLAN §5.2「M1 主通道」）。
     *
     * <p>返回 {@code SUCCESS} 会阻止“手持方块右击放置”的默认行为，保证右键永远是投料
     * （即使手里拿的是方块）。只有服务端改状态，客户端返回 {@code SUCCESS} 仅用于挥臂动作。</p>
     *
     * <p>投料与否由 {@link PowerCoreBlockEntity#feed} 判定：{@code false}（空栈/客户端）时交回
     * AE 基类，保留其记忆卡等工具交互。</p>
     *
     * <p><b>空手必须交回基类</b>：原版 {@code ServerPlayerGameMode#useItemOn} 只有在
     * {@code useItemOn} 返回 {@code PASS_TO_DEFAULT_BLOCK_INTERACTION} + 空栈时才会继续调
     * {@link #useWithoutItem}。这里对空栈返回 {@code super.useItemOn(...)}，正好是那个信号，
     * 所以「空手开窗」走的是原版的既定路径，而不是我们伪造的旁路。</p>
     */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                           Player player, InteractionHand hand, BlockHitResult hitResult) {
        PowerCoreInteraction.Action action = PowerCoreInteraction.decide(stack.isEmpty(), player.isSpectator());
        if (action == PowerCoreInteraction.Action.FEED && !stack.isEmpty()
                && level.getBlockEntity(pos) instanceof PowerCoreBlockEntity core) {
            if (!level.isClientSide() && core.feed(stack, player)) {
                // 物品被虚空吞噬：创造模式不扣（与原版“创造不消耗”一致，方便反复验证）。
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
            return ItemInteractionResult.SUCCESS;
        }
        if (action == PowerCoreInteraction.Action.OPEN_STATUS) {
            // 空手：直接在这里开窗，而不是「返回 PASS 等原版回调 useWithoutItem」。
            //
            // 原版 ServerPlayerGameMode#useItemOn 确实会在「未消费 + 空栈」时回调
            // useWithoutItem，但那是一条**隐式**契约（对 AE 基类的覆写行为有假设）。
            // 这里显式处理，判定顺序就完全由 PowerCoreInteraction 决定，
            // 不依赖基类有没有消费这个交互。useWithoutItem 仍保留同一入口作为兜底
            // （两条路径互斥：本方法返回 SUCCESS 时原版不会回调它）。
            return openStatus(level, pos, player)
                    ? ItemInteractionResult.SUCCESS
                    : ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        // 旁观 / 无 BE：交回 AE 基类（它仍要处理记忆卡等工具交互）。
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    /**
     * 空手右键：打开<b>只读</b>状态 GUI（用户裁决：「发电核心点开只能查看状态」）。
     *
     * <p>这是 {@link #useItemOn} 开窗分支的兜底入口：原版在「交互未被消费且空手」时会走到这里。
     * 两条路径调用同一个 {@link #openStatus}，行为完全一致。</p>
     *
     * @see #openStatus(Level, BlockPos, Player)
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        return openStatus(level, pos, player) ? InteractionResult.SUCCESS : InteractionResult.PASS;
    }

    /**
     * 打开只读状态页（两条右键路径的唯一实现）。
     *
     * <p>开窗必须发生在服务端：{@link ServerPlayer#openMenu} 才是真正的下发路径，
     * 客户端调用 {@code Player#openMenu} 是空实现。所以这里显式先判 {@code isClientSide}
     * 再走 {@link ServerPlayer}，不依赖那个空实现 —— 客户端只返回 {@code SUCCESS} 用于挥臂。</p>
     *
     * <p><b>readOnly 走 buffer 的第二个字段</b>：客户端没有 BE，无法自己推断这个菜单是
     * 状态页还是（未来的）升级终端页。所以服务端把 {@code true} 写进附加数据，
     * 客户端在 {@code PowerCoreMenu(int, Inventory, FriendlyByteBuf)} 里按<b>同样顺序</b>读回。
     * 未来虚空升级终端开同一菜单时要写 {@code false}，否则会把终端也变成只读。</p>
     *
     * @return {@code true} = 已处理（服务端已开窗 / 客户端已挥臂）；{@code false} = 无 BE，交回原版
     */
    private static boolean openStatus(Level level, BlockPos pos, Player player) {
        if (!(level.getBlockEntity(pos) instanceof PowerCoreBlockEntity core)) {
            return false;
        }
        if (level.isClientSide()) {
            return true;   // 只做挥臂；开窗由服务端决定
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
                    buf.writeBoolean(true);   // readOnly —— 客户端构造按同样顺序读
                });
        return true;
    }
}
