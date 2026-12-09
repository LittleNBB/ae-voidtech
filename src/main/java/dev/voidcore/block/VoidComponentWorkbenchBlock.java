package dev.voidcore.block;

import appeng.block.AEBaseEntityBlock;
import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.VoidComponentWorkbenchBlockEntity;
import dev.voidcore.menu.VoidComponentWorkbenchMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 虚空元件工作台：本模组物品、装备、工具的<b>唯一</b>配置入口。
 *
 * <p>必须继承 AE2 的 {@link AEBaseEntityBlock}：方块实体是
 * {@code AENetworkedBlockEntity}，基类假定方块是 AE 方块。</p>
 *
 * <p>不覆写 {@code newBlockEntity} —— 基类靠 {@code setBlockEntity(...)}，
 * 见 {@code VoidCore} 的 {@code FMLCommonSetupEvent}。</p>
 */
public class VoidComponentWorkbenchBlock extends AEBaseEntityBlock<VoidComponentWorkbenchBlockEntity> {

    public static final MapCodec<VoidComponentWorkbenchBlock> CODEC =
            simpleCodec(VoidComponentWorkbenchBlock::new);

    public VoidComponentWorkbenchBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<VoidComponentWorkbenchBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof VoidComponentWorkbenchBlockEntity workbench)
                || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        serverPlayer.openMenu(new SimpleMenuProvider(
                        (containerId, inventory, p) ->
                                new VoidComponentWorkbenchMenu(containerId, inventory, workbench),
                        Component.translatable("gui.voidcore.component_workbench.title")),
                buf -> buf.writeBlockPos(pos));
        return InteractionResult.CONSUME;
    }
}
