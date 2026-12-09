package dev.voidcore.world;

import dev.voidcore.VoidCore;
import dev.voidcore.registry.ModAttachments;
import dev.voidcore.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空转化：把普通方块换成 {@code voidcore:void_space}，原状态记进当前区块附件
 * {@link ModAttachments#VOID_TERRAIN}，供手杖与 TNT 原位还原。
 *
 * <p>记录键是 {@link BlockPos#asLong()} 的十进制字符串，值是
 * {@link NbtUtils#writeBlockState} 的输出；空气不写记录（还原时无记录即空气）。
 * 附件是就地改写的，每次写/删后显式 {@code setUnsaved(true)}。</p>
 *
 */
public final class VoidTerrain {

    /** 免转化方块标签：{@code data/voidcore/tags/block/immune_to_void_conversion.json}。 */
    private static final TagKey<Block> IMMUNE_TO_VOID_CONVERSION =
            TagKey.create(Registries.BLOCK,
                    ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "immune_to_void_conversion"));

    private VoidTerrain() {
    }

    /** 转化一格。只有真正写入成功才返回 {@code true}。 */
    public static boolean convert(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) {
            return false;
        }

        BlockState original = chunk.getBlockState(pos);
        if (original.hasBlockEntity() || original.is(IMMUNE_TO_VOID_CONVERSION)
                || original.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        }
        if (!level.setBlock(pos, ModBlocks.VOID_SPACE.get().defaultBlockState(), Block.UPDATE_ALL)) {
            return false;
        }

        CompoundTag records = chunk.getData(ModAttachments.VOID_TERRAIN);
        String key = key(pos);
        if (original.isAir()) {
            // 空气是默认值：顺手清掉这一格可能残留的旧记录，避免还原出过期的方块。
            if (records.contains(key)) {
                records.remove(key);
                chunk.setUnsaved(true);
            }
        } else {
            records.put(key, NbtUtils.writeBlockState(original));
            chunk.setUnsaved(true);
        }
        return true;
    }

    /**
     * 把一格重新设回 {@code void_space}，<b>但不写、不改、不删 {@code VOID_TERRAIN} 快照</b>。
     *
     * <h2>为什么不能改用 {@link #convert}</h2>
     *
     * <p>{@code convert} 会把「当前方块状态」写进快照。若这一格已被别人填成了泥土，
     * convert 记下的「原件」就是泥土，<b>真正的原方块永久丢失</b> ——
     * 这正是本文件里最危险的一条路径。而领域维持期要做的恰恰是
     * 「我的格被人填掉了，把它补回虚空」，此时快照里仍然存着最初的原件，
     * <b>必须原样保留</b>，收回时才能还原成正确的方块。</p>
     *
     * <h2>复用哪些守卫</h2>
     *
     * <p>{@link #loadedChunk} 的三件套全部复用（世界高度、世界边界、
     * <b>绝不触发区块加载</b>）。领域维持期每 tick 都会调用它，
     * 玩家走远导致区块卸载时必须静默失败，不能为了「维持」去加载区块。</p>
     *
     * @return 是否真的写入了（已是虚空块、或区块未载入时返回 {@code false}）
     */
    public static boolean reinstateVoid(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) {
            return false;
        }
        if (chunk.getBlockState(pos).is(ModBlocks.VOID_SPACE.get())) {
            return false;
        }
        // 只写方块本身。刻意**不**碰 VOID_TERRAIN：快照里的原件必须保持最初那一份。
        return level.setBlock(pos, ModBlocks.VOID_SPACE.get().defaultBlockState(), Block.UPDATE_ALL);
    }

    /** 潜行时还原为空气，便于清理原方块已失去支撑的虚空格。 */
    public static boolean restore(ServerLevel level, BlockPos pos, boolean toAir) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) {
            return false;
        }
        if (!chunk.getBlockState(pos).is(ModBlocks.VOID_SPACE.get())) {
            return false;
        }

        CompoundTag records = chunk.getExistingDataOrNull(ModAttachments.VOID_TERRAIN);
        BlockState original = toAir ? Blocks.AIR.defaultBlockState() : originalState(level, records, pos);
        if (original == null) {
            // 记录解析失败（旧档引用了已删除的方块）：宁可不动。
            return false;
        }
        // 用精确形状判定是否卡实体，而不是包围盒 —— 半砖、栏杆之类的非实心块不会被误判。
        if (!level.isUnobstructed(original, pos, CollisionContext.empty())) {
            return false;
        }
        if (!original.isAir() && !original.canSurvive(level, pos)) {
            return false;
        }

        if (!level.setBlock(pos, original, Block.UPDATE_ALL)) {
            return false;
        }
        if (records != null) {
            String key = key(pos);
            if (records.contains(key)) {
                records.remove(key);
                chunk.setUnsaved(true);
            }
        }
        return true;
    }

    /**
     * 载入 + 越界 + 边界三件套，返回已载入区块或 {@code null}。
     * 绝不触发区块加载。
     */
    @Nullable
    private static LevelChunk loadedChunk(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) {
            return null;
        }
        if (!level.getWorldBorder().isWithinBounds(pos)) {
            return null;
        }
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static String key(BlockPos pos) {
        return Long.toString(pos.asLong());
    }

    /** 读取原状态；无记录返回空气，解析失败返回 {@code null}。 */
    @Nullable
    private static BlockState originalState(ServerLevel level, @Nullable CompoundTag records, BlockPos pos) {
        if (records == null) {
            return Blocks.AIR.defaultBlockState();
        }
        String key = key(pos);
        if (!records.contains(key)) {
            return Blocks.AIR.defaultBlockState();
        }
        HolderGetter<Block> blocks = level.holderLookup(Registries.BLOCK);
        try {
            return NbtUtils.readBlockState(blocks, records.getCompound(key));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
