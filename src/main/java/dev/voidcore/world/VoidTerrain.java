package dev.voidcore.world;

import dev.voidcore.VoidCore;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidErosionRules.RestoreDecision;
import dev.voidcore.registry.ModAttachments;
import dev.voidcore.registry.ModBlocks;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;

/**
 * 虚空转化：把普通方块换成虚空方块，原状态记进当前区块附件
 * {@link ModAttachments#VOID_TERRAIN}，供手杖与 TNT 原位还原。
 *
 * <p>记录键是 {@link BlockPos#asLong()} 的十进制字符串，值是
 * {@link NbtUtils#writeBlockState} 的输出；空气不写记录（还原时无记录即空气）。
 * 附件是就地改写的，每次写/删后显式 {@code setUnsaved(true)}。</p>
 *
 * <h2>2026-12 起有两个虚空变体</h2>
 *
 * <p>普通虚空 {@code void_space}（无碰撞）与可站立虚空 {@code void_space_standable}
 * （保留碰撞箱，见 {@link VoidSpaceBlock} 与 {@code StandableVoidSpaceBlock}）。
 * 它们<b>外观相同、语义不同</b>：前者是「挖掉的空洞」，后者是「地表站立层」。
 * 快照与还原逻辑对两者完全一致 —— 记的都是被替换掉的真方块。</p>
 */
public final class VoidTerrain {
    private static final String FIELD_SNAPSHOT = "voidcore:erosion";
    private static final int FIELD_UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    /** 免转化方块标签：{@code data/voidcore/tags/block/immune_to_void_conversion.json}。 */
    private static final TagKey<Block> IMMUNE_TO_VOID_CONVERSION =
            TagKey.create(Registries.BLOCK,
                    ResourceLocation.fromNamespaceAndPath(VoidCore.MODID, "immune_to_void_conversion"));

    private VoidTerrain() {
    }

    public static boolean canErode(BlockGetter level, BlockPos pos, BlockState state) {
        return !state.isAir() && !state.hasBlockEntity() && !state.is(IMMUNE_TO_VOID_CONVERSION)
                && !VoidSpaceBlock.isVoid(state) && (state.getBlock() instanceof LiquidBlock
                || state.getDestroySpeed(level, pos) >= 0.0F);
    }

    public static boolean erodeSolid(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) return false;
        BlockState original = chunk.getBlockState(pos);
        if (original.isAir()) return false;
        boolean eligible = canErode(level, pos, original);
        boolean preserve = !original.getFluidState().isEmpty() || original.getBlock().hasDynamicShape()
                || original.isSignalSource() || original.hasAnalogOutputSignal();
        if (VoidErosionExposure.classify(eligible, eligible && !preserve && original.isCollisionShapeFullBlock(level, pos), preserve)
                != VoidErosionExposure.Kind.STANDABLE) return false;
        return writeVoid(level, chunk, pos, original, ModBlocks.VOID_SPACE_STANDABLE.get().defaultBlockState(), true);
    }

    /** 转化一格（普通虚空）。只有真正写入成功才返回 {@code true}。 */
    public static boolean convert(ServerLevel level, BlockPos pos) {
        return convertTo(level, pos, ModBlocks.VOID_SPACE.get().defaultBlockState());
    }

    /**
     * 转化一格，并指定写入的<b>虚空变体</b>。
     *
     * <h2>为什么需要这个重载（2026-12 侵蚀领域「地表可站立」）</h2>
     *
     * <p>侵蚀领域要把<b>所有</b>方块都变成虚空，但地表那一层必须还能站人。
     * 两种变体外观完全相同、只有碰撞箱不同，所以不能各自写一套转化逻辑 ——
     * 快照写入、免疫标签、空气处理这些守卫必须只有一份真相。
     * 调用方只需决定「写哪个变体」，其余全部复用。</p>
     *
     * <p><b>快照语义与 {@link #convert} 完全一致</b>：写进去的 {@code original}
     * 永远是被替换掉的那个真方块，与目标变体无关。收回时据此还原。</p>
     *
     * @param target 要写入的方块状态（普通虚空 / 可站立虚空）
     */
    public static boolean convertTo(ServerLevel level, BlockPos pos, BlockState target) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) {
            return false;
        }

        BlockState original = chunk.getBlockState(pos);
        if (original.hasBlockEntity() || original.is(IMMUNE_TO_VOID_CONVERSION)
                || original.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        }
        return writeVoid(level, chunk, pos, original, target, false);
    }

    private static boolean writeVoid(ServerLevel level, LevelChunk chunk, BlockPos pos,
                                     BlockState original, BlockState target, boolean erosion) {
        if (!level.setBlock(pos, target, erosion ? FIELD_UPDATE : Block.UPDATE_ALL)) {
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
            CompoundTag snapshot = NbtUtils.writeBlockState(original);
            if (erosion) snapshot.putBoolean(FIELD_SNAPSHOT, true);
            records.put(key, snapshot);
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
        BlockState current = chunk.getBlockState(pos);
        if (VoidSpaceBlock.isVoid(current)) {
            return false;
        }
        // 只写方块本身。刻意**不**碰 VOID_TERRAIN：快照里的原件必须保持最初那一份。
        // 维持期补回一律写普通虚空 —— 「可站立」只由扩张期的地表分类决定，
        // 补回时不该凭空把一格升格成站立层（那会让球的形状随玩家填补而漂移）。
        return level.setBlock(pos, ModBlocks.VOID_SPACE.get().defaultBlockState(), Block.UPDATE_ALL);
    }

    /** 潜行时还原为空气，便于清理原方块已失去支撑的虚空格。 */
    public static boolean restore(ServerLevel level, BlockPos pos, boolean toAir) {
        return restore(level, pos, toAir, false) == RestoreDecision.DONE;
    }

    public static RestoreDecision restoreErosion(ServerLevel level, BlockPos pos) {
        return restore(level, pos, false, true);
    }

    public static void recoverErosion(ServerLevel level, LevelChunk chunk, Predicate<BlockPos> owned) {
        CompoundTag records = chunk.getExistingDataOrNull(ModAttachments.VOID_TERRAIN);
        if (records == null || records.isEmpty()) return;
        for (String key : List.copyOf(records.getAllKeys())) {
            boolean marked = records.getCompound(key).getBoolean(FIELD_SNAPSHOT);
            if (!marked) continue;
            BlockPos pos;
            try {
                pos = BlockPos.of(Long.parseLong(key));
            } catch (NumberFormatException invalidKey) {
                continue;
            }
            if (pos.getX() >> 4 != chunk.getPos().x || pos.getZ() >> 4 != chunk.getPos().z) continue;
            boolean standable = chunk.getBlockState(pos).is(ModBlocks.VOID_SPACE_STANDABLE.get());
            if (VoidErosionRules.recoverable(marked, standable, owned.test(pos))) restoreErosion(level, pos);
        }
    }

    private static RestoreDecision restore(ServerLevel level, BlockPos pos, boolean toAir, boolean erosion) {
        LevelChunk chunk = erosion ? level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) : loadedChunk(level, pos);
        if (chunk == null) return RestoreDecision.RETRY;
        BlockState current = chunk.getBlockState(pos);
        if (erosion ? !current.is(ModBlocks.VOID_SPACE_STANDABLE.get()) : !VoidSpaceBlock.isVoid(current)) {
            return RestoreDecision.ABANDON;
        }

        CompoundTag records = chunk.getExistingDataOrNull(ModAttachments.VOID_TERRAIN);
        if (erosion && (records == null || !records.getCompound(key(pos)).getBoolean(FIELD_SNAPSHOT))) {
            return RestoreDecision.ABANDON;
        }
        BlockState original = toAir ? Blocks.AIR.defaultBlockState() : originalState(level, records, pos);
        if (original == null || (erosion && original.isAir())) {
            return RestoreDecision.ABANDON;
        }
        if (!erosion && (!level.isUnobstructed(original, pos, CollisionContext.empty())
                || !original.isAir() && !original.canSurvive(level, pos))) {
            return RestoreDecision.RETRY;
        }

        if (!level.setBlock(pos, original, erosion ? FIELD_UPDATE : Block.UPDATE_ALL)) {
            return RestoreDecision.RETRY;
        }
        if (records != null) {
            String key = key(pos);
            if (records.contains(key)) {
                records.remove(key);
                chunk.setUnsaved(true);
            }
        }
        return RestoreDecision.DONE;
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
