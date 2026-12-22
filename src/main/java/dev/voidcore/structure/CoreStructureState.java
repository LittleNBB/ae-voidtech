package dev.voidcore.structure;

import java.util.function.IntSupplier;

import org.jetbrains.annotations.Nullable;

import dev.voidcore.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;

/** 核心结构的唯一运行期状态所有者；所有结论均可从世界重新推导，不落盘。 */
public final class CoreStructureState {
    private static final int SCAN_INTERVAL_TICKS = 20;
    private static final int MIN_ERA_RANK = 2;

    private StructureCheck sphereCheck = StructureCheck.of(FormationState.CHECKING);
    private StructureCheck ringCheck = StructureCheck.of(FormationState.CHECKING);
    private StructureCheck weavingRingCheck = StructureCheck.of(FormationState.CHECKING);
    @Nullable private BlockPos matterPortPosition;
    private Rotation sphereRotation = Rotation.NONE;
    private long voidApertureOpenedAt = -1L;
    private long nextStructureScanTick = Long.MIN_VALUE;
    private int structureScanPhase = Integer.MIN_VALUE;
    /** 已完成排期结构扫描的次数；仅在每次实际完成扫描后严格递增，不落盘。 */
    private long completedScanSerial;
    private final StructureInspector inspector;

    record SphereResult(StructureCheck check, Rotation rotation) {
    }

    /** 包内接缝只替换昂贵的世界检查，扫描排期与状态迁移仍走真实实现。 */
    interface StructureInspector {
        SphereResult inspectSphere(ServerLevel level, BlockPos corePos, Rotation preferred);
        StructureCheck inspectRing(ServerLevel level, BlockPos corePos, Rotation rotation);
        StructureCheck inspectWeavingRing(ServerLevel level, BlockPos corePos, Rotation rotation);
        @Nullable BlockPos findMatterPort(ServerLevel level, BlockPos corePos, Rotation rotation);
        boolean chunksLoaded(StructureBlueprint blueprint, ServerLevel level, BlockPos corePos, Rotation rotation);
    }

    public CoreStructureState() {
        this(new StructureInspector() {
            @Override public SphereResult inspectSphere(ServerLevel level, BlockPos corePos, Rotation preferred) {
                CentralSphere.Result result = CentralSphere.inspect(level, corePos, preferred);
                return new SphereResult(result.check(), result.rotation());
            }
            @Override public StructureCheck inspectRing(ServerLevel level, BlockPos corePos, Rotation rotation) {
                return MatterConversionRing.inspect(level, corePos, rotation);
            }
            @Override public StructureCheck inspectWeavingRing(ServerLevel level, BlockPos corePos, Rotation rotation) {
                return StructureBlueprint.VOID_WEAVING_RING.inspect(level, corePos, rotation);
            }
            @Override public BlockPos findMatterPort(ServerLevel level, BlockPos corePos, Rotation rotation) {
                return StructureBlueprint.MATTER_CONVERSION_RING.firstOptionalCellWithBlock(
                        level, corePos, rotation, ModBlocks.MATTER_CONVERSION_INFILL.get(),
                        ModBlocks.MATTER_CONVERSION_PORT.get());
            }
            @Override public boolean chunksLoaded(StructureBlueprint blueprint, ServerLevel level,
                                                 BlockPos corePos, Rotation rotation) {
                return blueprint.chunksLoaded(level, corePos, rotation);
            }
        });
    }

    CoreStructureState(StructureInspector inspector) {
        this.inspector = java.util.Objects.requireNonNull(inspector, "inspector");
    }

    /** 每 tick 先验失载，再决定是否排期并执行完整扫描。 */
    public void tick(ServerLevel level, BlockPos corePos, long now, IntSupplier eraRank) {
        verifyLoadedChunks(level, corePos);
        if (now < this.nextStructureScanTick) return;

        int delay = SCAN_INTERVAL_TICKS;
        if (this.structureScanPhase == Integer.MIN_VALUE) {
            this.structureScanPhase = Math.floorMod(corePos.getX() * 31 + corePos.getZ(), SCAN_INTERVAL_TICKS);
            delay += this.structureScanPhase;
        }
        this.nextStructureScanTick = now + delay;

        if (eraRank.getAsInt() < MIN_ERA_RANK) {
            this.sphereCheck = StructureCheck.of(FormationState.LOCKED);
            this.ringCheck = StructureCheck.of(FormationState.LOCKED);
            this.weavingRingCheck = StructureCheck.of(FormationState.LOCKED);
            this.sphereRotation = Rotation.NONE;
            this.matterPortPosition = null;
            this.completedScanSerial++;
            return;
        }

        SphereResult sphere = this.inspector.inspectSphere(level, corePos, this.sphereRotation);
        this.sphereCheck = sphere.check();
        this.sphereRotation = sphere.rotation();
        if (!this.sphereCheck.formed()) {
            this.ringCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            this.weavingRingCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            this.matterPortPosition = null;
            this.completedScanSerial++;
            return;
        }
        this.ringCheck = this.inspector.inspectRing(level, corePos, this.sphereRotation);
        this.matterPortPosition = this.ringCheck.formed()
                ? this.inspector.findMatterPort(level, corePos, this.sphereRotation)
                : null;
        this.weavingRingCheck = this.inspector.inspectWeavingRing(level, corePos, this.sphereRotation);
        this.completedScanSerial++;
    }

    private void verifyLoadedChunks(ServerLevel level, BlockPos corePos) {
        if (this.sphereCheck.formed()
                && !this.inspector.chunksLoaded(StructureBlueprint.CENTRAL_SPHERE, level, corePos, this.sphereRotation)) {
            this.sphereCheck = StructureCheck.of(FormationState.CHUNKS_UNLOADED);
            this.ringCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            this.weavingRingCheck = StructureCheck.of(FormationState.NEEDS_SPHERE);
            this.matterPortPosition = null;
            return;
        }
        if (this.ringCheck.formed()
                && !this.inspector.chunksLoaded(StructureBlueprint.MATTER_CONVERSION_RING, level, corePos, this.sphereRotation)) {
            this.ringCheck = StructureCheck.of(FormationState.CHUNKS_UNLOADED);
            this.matterPortPosition = null;
        }
        if (this.weavingRingCheck.formed()
                && !this.inspector.chunksLoaded(StructureBlueprint.VOID_WEAVING_RING, level, corePos, this.sphereRotation)) {
            this.weavingRingCheck = StructureCheck.of(FormationState.CHUNKS_UNLOADED);
        }
    }

    /** 重验结构、端口区块和端口方块；任何失效都会清空缓存。 */
    public boolean hasMatterPort(Level level) {
        if (this.matterPortPosition == null) return false;
        if (!this.sphereCheck.formed() || !this.ringCheck.formed() || !level.hasChunkAt(this.matterPortPosition)
                || !level.getBlockState(this.matterPortPosition).is(ModBlocks.MATTER_CONVERSION_PORT.get())) {
            this.matterPortPosition = null;
            return false;
        }
        return true;
    }

    /** 返回空洞开闭边沿的新值；没有边沿时返回 null。 */
    @Nullable public Long updateAperture(long gameTime) {
        boolean formed = this.sphereCheck.formed();
        if (formed == (this.voidApertureOpenedAt >= 0L)) return null;
        this.voidApertureOpenedAt = formed ? gameTime : -1L;
        return this.voidApertureOpenedAt;
    }

    public StructureCheck sphereCheck() { return this.sphereCheck; }
    public StructureCheck ringCheck() { return this.ringCheck; }
    public StructureCheck weavingRingCheck() { return this.weavingRingCheck; }
    public Rotation sphereRotation() { return this.sphereRotation; }
    public long voidApertureOpenedAt() { return this.voidApertureOpenedAt; }
    public boolean apertureFormed() { return this.voidApertureOpenedAt >= 0L; }
    /** 实际完成的排期结构扫描次数（含 LOCKED 分支）；每次完成严格 +1。 */
    public long completedScanSerial() { return this.completedScanSerial; }
}
