package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import dev.voidcore.structure.StructureCheck;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/** 通过蓝图锚点找到对应的虚空核心，显示该编织环的成型状态。 */
public class VoidWeavingControllerBlock extends MatterConversionDirectionalBlock {

    public static final MapCodec<VoidWeavingControllerBlock> CODEC =
            simpleCodec(VoidWeavingControllerBlock::new);

    /**
     * 控制器相对球心的规范偏移（球心 → 控制器），模板朝向 SOUTH。
     *
     * <p>朝向→旋转沿用物质转换环的 {@link MatterConversionRing#rotationFromFacing}：
     * 两个环的模板规范朝向都是 SOUTH，共用同一张表可以避免两处各写一份而转反。</p>
     */
    public static final int OFFSET_X = -6;
    public static final int OFFSET_Y = -33;
    public static final int OFFSET_Z = 14;

    public VoidWeavingControllerBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends MatterConversionDirectionalBlock> codec() {
        return CODEC;
    }

    /**
     * 空手右键：把编织环的成型状态发给玩家。
     *
     * <p>只在服务端执行（客户端返回 {@code SUCCESS} 让手臂正常摆动），文本因此只有一个来源。</p>
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        Rotation rotation = MatterConversionRing.rotationFromFacing(state.getValue(FACING));
        if (rotation == null) {
            // 竖直朝向：倾斜环没有这种配向。
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.vertical"));
            return InteractionResult.SUCCESS;
        }

        BlockPos corePos = corePos(pos, rotation);

        // 先判越界/未加载，再碰方块实体 —— hasChunkAt 不会加载区块。
        if (MatterConversionRing.outsideWorld(serverLevel, corePos)) {
            actionBar(player, StructureCheck.of(FormationState.MISSING_BLOCK).statusMessage());
            return InteractionResult.SUCCESS;
        }
        if (!serverLevel.hasChunkAt(corePos)) {
            actionBar(player, StructureCheck.of(FormationState.CHUNKS_UNLOADED).statusMessage());
            return InteractionResult.SUCCESS;
        }

        PowerCoreBlockEntity core = coreAt(serverLevel, corePos);
        if (core == null) {
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.no_core",
                    corePos.getX(), corePos.getY(), corePos.getZ()));
            return InteractionResult.SUCCESS;
        }

        // 球体已按另一套旋转成型 → 本控制器配向错了，直接给出正确坐标。
        StructureCheck sphere = core.getSphereFormation();
        Rotation sphereRotation = core.getSphereRotation();
        if (sphere != null && sphere.formed() && sphereRotation != null && sphereRotation != rotation) {
            BlockPos expected = controllerPos(corePos, sphereRotation);
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.wrong_alignment",
                    expected.getX(), expected.getY(), expected.getZ()));
            return InteractionResult.SUCCESS;
        }

        StructureCheck weaving = core.getWeavingRingFormation();
        if (weaving == null) {
            actionBar(player, StructureCheck.of(FormationState.NEEDS_SPHERE).statusMessage());
            return InteractionResult.SUCCESS;
        }

        // 成型时用编织环专用文案，其余状态直接复用 StructureCheck 的状态键。
        actionBar(player, weaving.formed()
                ? Component.translatable("gui.voidcore.structure.weaving_ring.active")
                : weaving.statusMessage());

        Component detail = weaving.detailMessage();
        if (detail != null) {
            // 细节可能很长（缺哪块、期望朝向、坐标），走聊天栏而不是挤在 actionbar。
            player.displayClientMessage(detail.copy().withStyle(ChatFormatting.GRAY), false);
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * 由控制器位置与旋转反算球心位置。
     *
     * <p>偏移用 {@link BlockPos#rotate} 旋转（与模板/世界同一套约定：世界 = 旋转(模板)），
     * 再<b>减去</b>它 —— 规范偏移是「球心 → 控制器」，这里要走反方向。</p>
     */
    public static BlockPos corePos(BlockPos controllerPos, Rotation rotation) {
        BlockPos rotated = new BlockPos(OFFSET_X, OFFSET_Y, OFFSET_Z).rotate(rotation);
        return controllerPos.offset(-rotated.getX(), -rotated.getY(), -rotated.getZ());
    }

    /** {@link #corePos} 的逆运算：给定球心与旋转，算出控制器应在的位置。 */
    public static BlockPos controllerPos(BlockPos corePos, Rotation rotation) {
        return corePos.offset(new BlockPos(OFFSET_X, OFFSET_Y, OFFSET_Z).rotate(rotation));
    }

    /** 取核心方块实体；类型不符或缺失一律返回 {@code null}。 */
    @Nullable
    private static PowerCoreBlockEntity coreAt(ServerLevel level, BlockPos corePos) {
        return level.getBlockEntity(corePos) instanceof PowerCoreBlockEntity core ? core : null;
    }

    /** actionbar 文本（{@code true} = 显示在 actionbar，不进聊天记录）。 */
    private static void actionBar(Player player, Component message) {
        player.displayClientMessage(message, true);
    }
}
