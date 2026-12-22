package dev.voidcore.world;

import dev.voidcore.VoidCore;
import dev.voidcore.block.VoidSpaceBlock;
import dev.voidcore.logic.VoidErosionExposure;
import dev.voidcore.logic.VoidErosionRules;
import dev.voidcore.logic.VoidErosionRules.RestoreDecision;
import dev.voidcore.registry.ModAttachments;
import dev.voidcore.registry.ModBlocks;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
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
 * {@code NbtUtils.writeBlockState} 的输出；空气不写记录（还原时无记录即空气）。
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
    private static final int FIELD_UPDATE = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    /** 仅由真实内部写入路径使用的窄授权用途；普通外部调用与 TNT/结构施工不建立令牌。 */
    public enum WritePurpose {
        EROSION_EXPANSION,
        EROSION_RETRACTION,
        EROSION_RECOVERY,
        WAND
    }

    private static final ThreadLocal<Deque<InternalWrite>> INTERNAL_WRITES =
            ThreadLocal.withInitial(ArrayDeque::new);

    /**
     * 单次内部写入令牌：绑定实际世界实例、不可变位置、预期新状态、用途与消费位。
     * 消费后仍留在栈顶直到自身 {@code close()}，嵌套调用各自压栈。
     */
    static final class InternalWrite implements AutoCloseable {
        private final Level level;
        private final BlockPos pos;
        private final BlockState expectedState;
        private final WritePurpose purpose;
        private boolean consumed;
        private boolean closed;

        private InternalWrite(Level level, BlockPos pos, BlockState expectedState, WritePurpose purpose) {
            this.level = level;
            this.pos = pos;
            this.expectedState = expectedState;
            this.purpose = purpose;
        }

        WritePurpose purpose() {
            return purpose;
        }

        boolean consumed() {
            return consumed;
        }

        @Override
        public void close() {
            if (closed) return;
            closed = true;
            Deque<InternalWrite> stack = INTERNAL_WRITES.get();
            stack.remove(this);
            if (stack.isEmpty()) INTERNAL_WRITES.remove();
        }
    }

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
        return writeVoid(level, chunk, pos, original, ModBlocks.VOID_SPACE_STANDABLE.get().defaultBlockState(),
                true, WritePurpose.EROSION_EXPANSION);
    }

    /** 转化一格（普通虚空）。只有真正写入成功才返回 {@code true}。 */
    public static boolean convert(ServerLevel level, BlockPos pos) {
        return convertTo(level, pos, ModBlocks.VOID_SPACE.get().defaultBlockState());
    }

    /** 手杖编辑用途入口：仅在真实世界写入点获得一次性窄授权。 */
    public static boolean convertForWand(ServerLevel level, BlockPos pos) {
        return convertTo(level, pos, ModBlocks.VOID_SPACE.get().defaultBlockState(), WritePurpose.WAND);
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
        return convertTo(level, pos, target, null);
    }

    private static boolean convertTo(ServerLevel level, BlockPos pos, BlockState target,
                                     @Nullable WritePurpose purpose) {
        LevelChunk chunk = loadedChunk(level, pos);
        if (chunk == null) {
            return false;
        }

        BlockState original = chunk.getBlockState(pos);
        if (original.hasBlockEntity() || original.is(IMMUNE_TO_VOID_CONVERSION)
                || original.getDestroySpeed(level, pos) < 0.0F) {
            return false;
        }
        return writeVoid(level, chunk, pos, original, target, false, purpose);
    }

    private static boolean writeVoid(ServerLevel level, LevelChunk chunk, BlockPos pos,
                                     BlockState original, BlockState target, boolean erosion,
                                     @Nullable WritePurpose purpose) {
        boolean written;
        InternalWrite token = purpose == null ? null : beginInternalWrite(level, pos, target, purpose);
        try {
            written = level.setBlock(pos, target, erosion ? FIELD_UPDATE : Block.UPDATE_ALL);
        } finally {
            if (token != null) token.close();
        }
        return commitWriteSnapshot(written, () -> chunk.getData(ModAttachments.VOID_TERRAIN),
                pos, original, erosion, () -> chunk.setUnsaved(true));
    }

    /** 只有真实世界写入成功才记录快照与 dirty；失败时保持附件原样。 */
    static boolean commitWriteSnapshot(boolean written, Supplier<CompoundTag> records,
                                       BlockPos pos, BlockState original, boolean erosion, Runnable dirty) {
        if (!written) return false;
        VoidTerrainSnapshots.write(records.get(), pos, original, erosion, dirty);
        return true;
    }

    /** 只有真实世界写入成功才移除快照与 dirty；失败时保留快照供重试。 */
    static boolean commitRestoreSnapshot(boolean written, @Nullable CompoundTag records, BlockPos pos, Runnable dirty) {
        if (!written) return false;
        if (records != null) {
            VoidTerrainSnapshots.remove(records, pos, dirty);
        }
        return true;
    }

    /** 潜行时还原为空气，便于清理原方块已失去支撑的虚空格。 */
    public static boolean restore(ServerLevel level, BlockPos pos, boolean toAir) {
        return restore(level, pos, toAir, false, null) == RestoreDecision.DONE;
    }

    /** 手杖释放/编辑用途入口：仅在真实世界写入点获得一次性窄授权。 */
    public static boolean restoreForWand(ServerLevel level, BlockPos pos, boolean toAir) {
        return restore(level, pos, toAir, false, WritePurpose.WAND) == RestoreDecision.DONE;
    }

    /** 普通还原入口：不建立内部令牌，仍接受最终世界守卫限制。 */
    public static RestoreDecision restoreErosion(ServerLevel level, BlockPos pos) {
        return restore(level, pos, false, true, null);
    }

    /** 领域收回用途入口：仅授权本格真实还原写入。 */
    public static RestoreDecision restoreErosionForRetract(ServerLevel level, BlockPos pos) {
        return restore(level, pos, false, true, WritePurpose.EROSION_RETRACTION);
    }

    /** 手杖释放用途入口：仅授权本格真实还原写入。 */
    public static RestoreDecision restoreErosionForWand(ServerLevel level, BlockPos pos) {
        return restore(level, pos, false, true, WritePurpose.WAND);
    }

    public static void recoverErosion(ServerLevel level, LevelChunk chunk, Predicate<BlockPos> owned) {
        CompoundTag records = chunk.getExistingDataOrNull(ModAttachments.VOID_TERRAIN);
        if (records == null || records.isEmpty()) return;
        for (String key : List.copyOf(records.getAllKeys())) {
            boolean marked = VoidTerrainSnapshots.isErosion(records.getCompound(key));
            if (!marked) continue;
            BlockPos pos;
            try {
                pos = BlockPos.of(Long.parseLong(key));
            } catch (NumberFormatException invalidKey) {
                continue;
            }
            if (pos.getX() >> 4 != chunk.getPos().x || pos.getZ() >> 4 != chunk.getPos().z) continue;
            boolean standable = chunk.getBlockState(pos).is(ModBlocks.VOID_SPACE_STANDABLE.get());
            if (VoidErosionRules.recoverable(marked, standable, owned.test(pos))) {
                restore(level, pos, false, true, WritePurpose.EROSION_RECOVERY);
            }
        }
    }

    private static RestoreDecision restore(ServerLevel level, BlockPos pos, boolean toAir, boolean erosion,
                                           @Nullable WritePurpose purpose) {
        LevelChunk chunk = erosion ? level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) : loadedChunk(level, pos);
        if (chunk == null) return RestoreDecision.RETRY;
        BlockState current = chunk.getBlockState(pos);
        if (erosion ? !current.is(ModBlocks.VOID_SPACE_STANDABLE.get()) : !VoidSpaceBlock.isVoid(current)) {
            return RestoreDecision.ABANDON;
        }

        CompoundTag records = chunk.getExistingDataOrNull(ModAttachments.VOID_TERRAIN);
        if (erosion && (records == null || !VoidTerrainSnapshots.isErosion(records, pos))) {
            return RestoreDecision.ABANDON;
        }
        BlockState original = toAir ? Blocks.AIR.defaultBlockState()
                : VoidTerrainSnapshots.read(records, pos, () -> level.holderLookup(Registries.BLOCK));
        if (original == null || (erosion && original.isAir())) {
            return RestoreDecision.ABANDON;
        }
        if (!erosion && (!level.isUnobstructed(original, pos, CollisionContext.empty())
                || !original.isAir() && !original.canSurvive(level, pos))) {
            return RestoreDecision.RETRY;
        }

        boolean written;
        InternalWrite token = purpose == null ? null : beginInternalWrite(level, pos, original, purpose);
        try {
            written = level.setBlock(pos, original, erosion ? FIELD_UPDATE : Block.UPDATE_ALL);
        } finally {
            if (token != null) token.close();
        }
        return commitRestoreSnapshot(written, records, pos, () -> chunk.setUnsaved(true))
                ? RestoreDecision.DONE : RestoreDecision.RETRY;
    }

    static InternalWrite beginInternalWrite(ServerLevel level, BlockPos pos, BlockState expectedState,
                                            WritePurpose purpose) {
        return beginInternalWrite((Level) level, pos, expectedState, purpose);
    }

    static InternalWrite beginInternalWrite(Level level, BlockPos pos, BlockState expectedState,
                                            WritePurpose purpose) {
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(expectedState, "expectedState");
        Objects.requireNonNull(purpose, "purpose");
        InternalWrite token = new InternalWrite(level, pos.immutable(), expectedState, purpose);
        INTERNAL_WRITES.get().push(token);
        return token;
    }

    /** 由最终世界守卫在服务端 Level.setBlock HEAD 调用；一次消费后保留栈项直至 finally 关闭。 */
    public static boolean consumeInternalWrite(ServerLevel level, BlockPos pos, BlockState newState) {
        return consumeInternalWrite((Level) level, pos, newState);
    }

    static boolean consumeInternalWrite(Level level, BlockPos pos, BlockState newState) {
        Deque<InternalWrite> stack = INTERNAL_WRITES.get();
        InternalWrite top = stack.peek();
        if (top == null || top.consumed || top.level != level
                || !top.pos.equals(pos) || !top.expectedState.equals(newState)) {
            return false;
        }
        top.consumed = true;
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
}
