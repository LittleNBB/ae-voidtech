package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.logic.CrystalReturn;
import dev.voidcore.registry.ModItems;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import dev.voidcore.structure.StructureCheck;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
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

        // 成型时**复用投入后的进度反馈**，而不是只说一句「已成型」：
        // 玩家空手右键这台机器的实际意图几乎总是「我这环搭好了，进度到哪了、还能不能投」。
        // 已满额时用「已完成」文案（与手持结晶右键的第 11 步同一条 key），
        // 未满额时与第 13 步完全同一句（同一组三个占位符），所以两条路径永远说同一件事。
        // 未成型仍沿用 StructureCheck 的结构消息（缺哪块、期望朝向）—— 那才是玩家此刻需要的下一步。
        actionBar(player, weaving.formed()
                ? weavingProgressMessage(core)
                : weaving.statusMessage());

        Component detail = weaving.detailMessage();
        if (detail != null) {
            // 细节可能很长（缺哪块、期望朝向、坐标），走聊天栏而不是挤在 actionbar。
            player.displayClientMessage(detail.copy().withStyle(ChatFormatting.GRAY), false);
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * 「这台机器的编织进度」那一句话 —— <b>空手右键与手持结晶右键的唯一来源</b>。
     *
     * <p><b>为什么抽成一个方法</b>：两条路径此前各说一句（一条「已成型」、一条「x% · a / b」），
     * 于是玩家看到的话取决于他手上有没有拿结晶 —— 同一台机器两种描述。
     * 现在两条路径都从这里取，改文案只需要改一处。</p>
     *
     * <p>已满额时返回「已完成」文案：此时进度条没有下一步，再报百分比只是噪音。</p>
     */
    private static Component weavingProgressMessage(PowerCoreBlockEntity core) {
        int target = core.weavingTarget();
        int invested = core.weavingInvested();
        if (CrystalReturn.isWeavingComplete(invested, target)) {
            return Component.translatable("gui.voidcore.weaving.controller.complete");
        }
        // 【参数约定】三个实参，顺序固定：① 已投入 ② 满额目标 ③ 百分比整数（0..100，向下取整）。
        // lang 里的占位符必须按同样顺序写（见 zh_cn/en_us 的 progress 键）。
        int percent = (int) Math.min(100L,
                Math.max(0L, (long) invested * 100L / Math.max(1L, (long) target)));
        return Component.translatable("gui.voidcore.weaving.controller.progress",
                invested, target, percent);
    }

    /**
     * 手持虚空结晶右键：把它投入编织环的进度条。
     *
     * <p><b>为什么单独一条路而不是复用 {@code useWithoutItem}</b>：空手右键的语义是
     * 「把这台机器现在的状态读给我」，而手持结晶的语义是「我要往里面放东西」。
     * 两者混在一个方法里会让空手分支多出一堆「手上是什么」的判断，
     * 而 {@code useWithoutItem} 的存在本身就是「原版已经替你判过手是空的」。</p>
     *
     * <p><b>任何一步不满足都 {@code return super}</b>：让原版/AE 照常处理（例如手持其他
     * 物品时的正常放置/使用）。这条纪律保证我们只接管「确实该我们管」的那一种右键。</p>
     *
     * <p><b>操作权静默失败</b>：{@code mayInteract} 为假时返回 SUCCESS 但一句话都不说 ——
     * 那通常是「这块地不归你」，而给出任何提示（哪怕是「你不能用」）都在告诉对方
     * 「这里藏着一个成型结构」。静默挥手与「右键了空气」不可区分，这才是想要的。</p>
     */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        // 1. 只认主手：副手再走一遍会让同一次点击扣两次。
        if (hand != InteractionHand.MAIN_HAND) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        // 2. 只有结晶走这条路。空手那条仍归 useWithoutItem（不要在两边各判一次）。
        if (stack.isEmpty() || !stack.is(ModItems.VOID_CORE.get())) {
            return super.useItemOn(stack, state, level, pos, player, hand, hit);
        }
        // 3. 客户端只挥手：账本与扣除只在服务端。
        if (!(level instanceof ServerLevel serverLevel)) {
            return ItemInteractionResult.SUCCESS;
        }

        // 4. 朝向 → 旋转。竖直朝向的倾斜环没有配向。
        Rotation rotation = MatterConversionRing.rotationFromFacing(state.getValue(FACING));
        if (rotation == null) {
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.vertical"));
            return ItemInteractionResult.SUCCESS;
        }

        // 5. 先判越界/未加载，再碰方块实体（hasChunkAt 不会加载区块）。
        BlockPos corePos = corePos(pos, rotation);
        if (MatterConversionRing.outsideWorld(serverLevel, corePos)) {
            actionBar(player, StructureCheck.of(FormationState.MISSING_BLOCK).statusMessage());
            return ItemInteractionResult.SUCCESS;
        }
        if (!serverLevel.hasChunkAt(corePos)) {
            actionBar(player, StructureCheck.of(FormationState.CHUNKS_UNLOADED).statusMessage());
            return ItemInteractionResult.SUCCESS;
        }

        // 6. 核心必须在。
        PowerCoreBlockEntity core = coreAt(serverLevel, corePos);
        if (core == null) {
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.no_core",
                    corePos.getX(), corePos.getY(), corePos.getZ()));
            return ItemInteractionResult.SUCCESS;
        }

        // 7. 球体按另一套旋转成型 → 本控制器配向错了（与 useWithoutItem 同一判据）。
        StructureCheck sphere = core.getSphereFormation();
        Rotation sphereRotation = core.getSphereRotation();
        if (sphere != null && sphere.formed() && sphereRotation != null && sphereRotation != rotation) {
            BlockPos expected = controllerPos(corePos, sphereRotation);
            actionBar(player, Component.translatable("gui.voidcore.structure.controller.wrong_alignment",
                    expected.getX(), expected.getY(), expected.getZ()));
            return ItemInteractionResult.SUCCESS;
        }

        // 8. 编织环必须成型：没搭好时投入会「存进一个不存在的进度条」，扣了等于白扣。
        StructureCheck weaving = core.getWeavingRingFormation();
        if (weaving == null || !weaving.formed()) {
            actionBar(player, weaving == null
                    ? StructureCheck.of(FormationState.NEEDS_SPHERE).statusMessage()
                    : weaving.statusMessage());
            return ItemInteractionResult.SUCCESS;
        }

        // 9. 操作权：静默（理由见方法注释）。
        if (!serverLevel.mayInteract(player, pos)) {
            return ItemInteractionResult.SUCCESS;
        }
        // 10. 旁观者不参与任何消耗。
        if (player.isSpectator()) {
            return ItemInteractionResult.SUCCESS;
        }
        // 11. 已满额：说清楚，不扣。
        if (CrystalReturn.isWeavingComplete(core.weavingInvested(), core.weavingTarget())) {
            actionBar(player, weavingProgressMessage(core));
            return ItemInteractionResult.SUCCESS;
        }
        // 12. 真投入。返回 0 = 一个都没进去（满额/无剩余），不扣也不报错。
        int moved = core.investWeavingCrystals(stack, player);
        if (moved <= 0) {
            return ItemInteractionResult.SUCCESS;
        }
        // 13. 成功提示 —— 与空手右键（{@code useWithoutItem}）同一句话。
        actionBar(player, weavingProgressMessage(core));
        return ItemInteractionResult.SUCCESS;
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
