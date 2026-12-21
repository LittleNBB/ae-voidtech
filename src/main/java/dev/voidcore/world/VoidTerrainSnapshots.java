package dev.voidcore.world;

import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 区块级 {@code VOID_TERRAIN} 快照的记账与编解码。
 *
 * <p>键是 {@link BlockPos#asLong()} 的十进制字符串，值是
 * {@link NbtUtils#writeBlockState} 的原布局；侵蚀格额外带
 * {@code voidcore:erosion=true}。所有方法都原地操作调用方持有的同一个
 * {@link CompoundTag}，并且只在真正写入或删除记录后调用 dirty 回调。</p>
 */
final class VoidTerrainSnapshots {
    private static final String FIELD_EROSION = "voidcore:erosion";

    private VoidTerrainSnapshots() {
    }

    static String key(BlockPos pos) {
        return Long.toString(pos.asLong());
    }

    /**
     * 写入或清理一格记录：空气清掉可能残留的旧记录，非空气写入方块快照。
     * 只有实际修改了 tag 才通知 dirty。
     */
    static void write(CompoundTag records, BlockPos pos, BlockState original, boolean erosion, Runnable dirty) {
        String key = key(pos);
        if (original.isAir()) {
            remove(records, key, dirty);
            return;
        }
        CompoundTag snapshot = NbtUtils.writeBlockState(original);
        if (erosion) {
            snapshot.putBoolean(FIELD_EROSION, true);
        }
        records.put(key, snapshot);
        dirty.run();
    }

    static void remove(CompoundTag records, BlockPos pos, Runnable dirty) {
        remove(records, key(pos), dirty);
    }

    private static void remove(CompoundTag records, String key, Runnable dirty) {
        if (!records.contains(key)) {
            return;
        }
        records.remove(key);
        dirty.run();
    }

    static boolean isErosion(CompoundTag record) {
        return record.getBoolean(FIELD_EROSION);
    }

    static boolean isErosion(CompoundTag records, BlockPos pos) {
        return isErosion(records.getCompound(key(pos)));
    }

    /**
     * 读取原方块状态；缺记录返回空气（且在查注册表之前返回），解析失败返回 {@code null}。
     */
    @Nullable
    static BlockState read(@Nullable CompoundTag records, BlockPos pos,
                           Supplier<HolderGetter<Block>> blocks) {
        if (records == null) {
            return Blocks.AIR.defaultBlockState();
        }
        String key = key(pos);
        if (!records.contains(key)) {
            return Blocks.AIR.defaultBlockState();
        }
        HolderGetter<Block> holderGetter = blocks.get();
        try {
            return NbtUtils.readBlockState(holderGetter, records.getCompound(key));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
