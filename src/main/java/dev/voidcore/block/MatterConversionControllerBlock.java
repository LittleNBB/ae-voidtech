package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.MatterConversionControllerBlockEntity;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import dev.voidcore.structure.StructureCheck;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * 物质转换环控制器（晨昏罗盘上唯一的交互方块）。
 *
 * <h2>为什么是 {@link MatterConversionDirectionalBlock} 的子类</h2>
 *
 * <p>放置、{@code rotate}、{@code mirror} 全部沿用基类的 {@code DirectionalBlock} 语义
 * （6 向放置、随结构旋转/镜像一起转），本类<b>一行都不重写</b> —— 只补自己的 {@code codec()}。
 * 注册名、几何与贴图均不变。</p>
 *
 * <h2>交互职责</h2>
 *
 * <p>空手右键只做一件事：把<b>本控制器所对环的成型状态</b>用本地化文本告诉玩家。
 * 具体分三步，且每一步都先做无副作用的边界/加载判定，<b>绝不</b>为了看一眼状态去加载区块：</p>
 * <ol>
 *   <li>朝向竖直 → 直接说明必须水平对齐（倾斜环只用水平旋转，竖直朝向没有对应配向）；</li>
 *   <li>由朝向反推旋转、由旋转算出<b>唯一</b>的球心位置 → 越界/未加载先拦下；</li>
 *   <li>球心存在但<b>球体已按别的旋转成型</b> → 告诉玩家那个球的控制器该在哪（而不是笼统报错）；</li>
 *   <li>否则直接把核心持有的 {@code getRingFormation()} 状态转述出来，长诊断另走聊天栏。</li>
 * </ol>
 *
 * <p><b>本方块刻意不做的事</b>：没有自定义 GUI、不自动搭建或拆除结构、不持有自己的
 * 能量输入输出、不缓存成型结果。成型判定的唯一权威是中央核心
 * （{@link PowerCoreBlockEntity#getRingFormation()}），本方块只是它的一个只读查询入口。</p>
 */
public class MatterConversionControllerBlock extends MatterConversionDirectionalBlock implements EntityBlock {

    public static final MapCodec<MatterConversionControllerBlock> CODEC =
            simpleCodec(MatterConversionControllerBlock::new);

    public MatterConversionControllerBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends MatterConversionDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MatterConversionControllerBlockEntity(pos, state);
    }

    /**
     * 空手右键：把环的成型状态发给玩家。
     *
     * <p>只在服务端执行（客户端直接返回 {@code SUCCESS} 让手臂正常摆动），
     * 这样文本来自唯一权威、也避免双端各发一次。</p>
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.SUCCESS;
        }

        Direction facing = state.getValue(FACING);
        Rotation rotation = MatterConversionRing.rotationFromFacing(facing);
        if (rotation == null) {
            // 竖直朝向：倾斜环没有这种配向，说明必须水平对齐。
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.vertical"));
            return InteractionResult.SUCCESS;
        }

        BlockPos corePos = MatterConversionRing.corePos(pos, rotation);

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
            // 算出来的位置没有核心：把坐标直接给玩家，省得自己猜。
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.no_core",
                    corePos.getX(), corePos.getY(), corePos.getZ()));
            return InteractionResult.SUCCESS;
        }

        // 球体已按另一套旋转成型 → 本控制器配向错了，直接告出正确坐标。
        StructureCheck sphere = core.getSphereFormation();
        Rotation sphereRotation = core.getSphereRotation();
        if (sphere != null && sphere.formed() && sphereRotation != null && sphereRotation != rotation) {
            BlockPos expected = MatterConversionRing.controllerPos(corePos, sphereRotation);
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.wrong_alignment",
                    expected.getX(), expected.getY(), expected.getZ()));
            return InteractionResult.SUCCESS;
        }

        // 正常路径：转述核心持有的环状态。
        StructureCheck ring = core.getRingFormation();
        if (ring == null) {
            actionBar(player, StructureCheck.of(FormationState.NEEDS_SPHERE).statusMessage());
            return InteractionResult.SUCCESS;
        }

        actionBar(player, ring.statusMessage());

        Component detail = ring.detailMessage();
        if (detail != null) {
            // 细节可能较长（缺哪块、期望朝向、坐标），走聊天栏而不是挤在 actionbar。
            // displayClientMessage(…, false) = 聊天栏；只用这一个方法，不额外引入 sendSystemMessage。
            player.displayClientMessage(detail.copy().withStyle(ChatFormatting.GRAY), false);
        }
        return InteractionResult.SUCCESS;
    }

    /** 取核心方块实体；类型不符或缺失一律返回 {@code null}。 */
    @Nullable
    private static PowerCoreBlockEntity coreAt(ServerLevel level, BlockPos corePos) {
        return level.getBlockEntity(corePos) instanceof PowerCoreBlockEntity core ? core : null;
    }

    /** actionbar 文本（{@code false} = 不走聊天栏）。 */
    private static void actionBar(Player player, Component message) {
        player.displayClientMessage(message, true);
    }
}
