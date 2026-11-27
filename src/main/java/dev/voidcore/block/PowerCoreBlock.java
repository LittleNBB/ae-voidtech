package dev.voidcore.block;

import appeng.block.AEBaseEntityBlock;
import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.registry.ModItems;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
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
     * 右键投料（PLAN §5.2 「M1 主通道」）：手持任意物品右键 → 投 1 个。
     *
     * <p>返回 {@code SUCCESS} 会阻止“手持方块右击放置”的默认行为，保证右键永远是投料
     * （即使手里拿的是方块）。只有服务端改状态，客户端返回 {@code SUCCESS} 仅用于挥臂动作。</p>
     *
     * <p>投料与否由 {@link PowerCoreBlockEntity#feed} 判定：{@code false}（空栈/客户端）时交回
     * AE 基类，保留其记忆卡等工具交互。</p>
     */
    @Override
    public ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                           Player player, InteractionHand hand, BlockHitResult hitResult) {
        // 升级面板要自己处理右击（绑定 / 开窗，PLAN §6.4），不能被当成燃料吞掉：
        // 1.21.1 里方块的 useItemOn 先于 Item#useOn 执行，所以必须先在这里让路。
        if (stack.is(ModItems.VOID_CORE_PANEL.get())) {
            return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
        }
        if (!stack.isEmpty() && !player.isSpectator()
                && level.getBlockEntity(pos) instanceof PowerCoreBlockEntity core) {
            if (!level.isClientSide() && core.feed(stack, player)) {
                // 物品被虚空吞噬：创造模式不扣（与原版“创造不消耗”一致，方便 D 环反复验证）。
                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
            }
            return ItemInteractionResult.SUCCESS;
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hitResult);
    }

    /**
     * 空手右键：M1 不做空手交互（面板 GUI 走物品，S6），返回 {@code PASS} 让原版继续。
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        return InteractionResult.PASS;
    }
}
