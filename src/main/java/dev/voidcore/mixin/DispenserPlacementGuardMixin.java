package dev.voidcore.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.voidcore.armor.erosion.VoidErosionPlacementGuard;
import dev.voidcore.armor.erosion.VoidErosionService;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarvedPumpkinBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.WitherSkullBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * 发射器已核实物品入口的堆叠保全（最终合同第 7 节、平台修订 R3）。
 *
 * <p>用 MixinExtras {@link WrapOperation} 包住 {@code DispenserBlock.dispenseFrom} 内对
 * {@code DispenseItemBehavior.dispense(BlockSource, ItemStack)} 的调用。只有正前目标
 * {@code source.pos().relative(source.state().getValue(DispenserBlock.FACING))} 命中活动领域时
 * 才进入物品条件判定；其余分支一律 {@code original.call(...)} 原样执行。</p>
 *
 * <p>提前返回原 {@code stack}（数量、耐久、组件完全不变）的已确认分支：</p>
 * <ul>
 *   <li>火石：仅当 {@code BaseFireBlock.canBePlacedAt} 成立的原版实际放火分支；工具改状态与
 *       易燃方块点燃分支仍走原行为，由共同状态谓词承担世界写入约束。</li>
 *   <li>凋灵骷髅头 / 雕刻南瓜：仅当原版 {@code isEmptyBlock} + {@code canSpawnMob}/{@code canSpawnGolem}
 *       放置条件成立时；给实体装备的分支继续执行。</li>
 *   <li>蜜脾：{@code HoneycombItem.getWaxed(state)} 存在且候选状态被共享状态谓词拒绝时；
 *       避免世界拒绝但蜜脾被 {@code shrink(1)}。</li>
 *   <li>水瓶（{@code Items.POTION} 且 {@code PotionContents} 为 {@code Potions.WATER}）：
 *       目标为 {@code BlockTags.CONVERTABLE_TO_MUD} 且 MUD 候选状态被共享状态谓词拒绝时；
 *       避免水瓶被换成玻璃瓶但泥土未生成。其他药水原样弹出。</li>
 * </ul>
 *
 * <p>箭矢、普通弹出、实体装备、潜影盒（由 {@link BlockItemPlacementGuardMixin} 处理）与
 * 桶类（由 {@link BucketItemEmptyGuardMixin}/{@link SolidBucketItemEmptyGuardMixin} 处理）均不在
 * 本钩子拦截。{@code dispenseFrom} 把返回值写回槽位；返回同一个未修改的 {@code stack}
 * 即保全发射器槽位。</p>
 */
@Mixin(DispenserBlock.class)
public abstract class DispenserPlacementGuardMixin {

    @WrapOperation(
            method = "dispenseFrom(Lnet/minecraft/server/level/ServerLevel;"
                    + "Lnet/minecraft/world/level/block/state/BlockState;"
                    + "Lnet/minecraft/core/BlockPos;)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/core/dispenser/DispenseItemBehavior;"
                            + "dispense(Lnet/minecraft/core/dispenser/BlockSource;"
                            + "Lnet/minecraft/world/item/ItemStack;)"
                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack voidcore$guardDispenserItem(DispenseItemBehavior behavior, BlockSource source,
            ItemStack stack, Operation<ItemStack> original) {
        ServerLevel level = source.level();
        BlockState dispenserState = source.state();
        Direction facing = dispenserState.getValue(DispenserBlock.FACING);
        BlockPos target = source.pos().relative(facing);
        if (!VoidErosionService.blocksPlacement(level, target)) {
            return original.call(behavior, source, stack);
        }
        if (stack.is(Items.FLINT_AND_STEEL)) {
            if (BaseFireBlock.canBePlacedAt(level, target, facing)) {
                return stack;
            }
        } else if (stack.is(Items.WITHER_SKELETON_SKULL)) {
            if (level.isEmptyBlock(target) && WitherSkullBlock.canSpawnMob(level, target, stack)) {
                return stack;
            }
        } else if (stack.is(Blocks.CARVED_PUMPKIN.asItem())) {
            if (level.isEmptyBlock(target) && ((CarvedPumpkinBlock) Blocks.CARVED_PUMPKIN).canSpawnGolem(level, target)) {
                return stack;
            }
        } else if (stack.is(Items.HONEYCOMB)) {
            Optional<BlockState> waxed = HoneycombItem.getWaxed(level.getBlockState(target));
            if (waxed.isPresent() && VoidErosionPlacementGuard.blocksPlacement(level, target, waxed.get())) {
                return stack;
            }
        } else if (stack.is(Items.POTION)) {
            PotionContents contents = stack.getOrDefault(DataComponents.POTION_CONTENTS, PotionContents.EMPTY);
            if (contents.is(Potions.WATER)
                    && level.getBlockState(target).is(BlockTags.CONVERTABLE_TO_MUD)
                    && VoidErosionPlacementGuard.blocksPlacement(level, target, Blocks.MUD.defaultBlockState())) {
                return stack;
            }
        }
        return original.call(behavior, source, stack);
    }
}
