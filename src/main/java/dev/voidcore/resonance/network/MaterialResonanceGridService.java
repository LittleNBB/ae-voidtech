package dev.voidcore.resonance.network;

import appeng.api.networking.GridServices;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IGridService;
import appeng.api.networking.IGridServiceProvider;
import appeng.api.networking.IManagedGridNode;
import dev.voidcore.VoidCore;
import dev.voidcore.blockentity.MatterConversionControllerBlockEntity;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.registry.ModBlocks;
import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import dev.voidcore.structure.StructureCheck;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

/**
 * WS01 物质共振网络的 AE2 Grid Service 生产适配器（每网格一个临时实例，加载期注册）。
 *
 * <p>职责边界：</p>
 * <ul>
 *   <li>只通过 {@link IGridServiceProvider#onServerStartTick()} 每 server tick 推进本服务单调 tick；
 *       {@code pending} 或满 20 tick 时才执行一次观测/协调，其余 tick 不访问 SavedData。</li>
 *   <li>{@code addNode/removeNode} 回调只置 {@code pending=true}，不在回调中信任网格状态或读取世界。</li>
 *   <li>观测逐成员使用其自身 {@link ServerLevel} 读取节点、区块 ticking、结构、控制器与扫描序号；
 *       任何不确定/读取异常都构造不完整观测交给 {@link MaterialResonanceReconciler}。</li>
 *   <li>持久权威仍是 {@link MaterialResonanceSavedData}（经既有 overworld 路由取得）；本实例只持有
 *       连续确认 {@code drift}、可用性结果与限频日志键等瞬态状态，不持久、不跨网格、无静态可变表。</li>
 * </ul>
 *
 * <p><b>未来效果消费者注意</b>：{@code lastAvailability} 仅供本实例日志/诊断，不是稳定公共查询 API；
 * 任何依赖绑定环/网络研究的行为都必须在当前服务端 tick 重新观测并取得 {@code AVAILABLE} 才可执行，
 * 不得缓存跨 tick 的可用性结果或直接凭持久 {@code VALID} 放行。</p>
 */
public final class MaterialResonanceGridService implements IGridService, IGridServiceProvider {
    /** 周期重扫间隔（server tick）；环/控制器方块不是 AE2 节点，需周期观测感知。 */
    private static final long RECONCILE_PERIOD_TICKS = 20L;

    private final IGrid grid;
    private boolean pending;
    private long serverTick;
    private long ticksUntilScan = RECONCILE_PERIOD_TICKS;
    private MaterialResonanceReconciler.DriftConfirmation drift;
    private MaterialResonanceReconciler.RuntimeAvailability lastAvailability;
    private String lastDiagnosticCode = "";
    private String lastLogSignature;

    /**
     * AE2 按唯一 public 构造器为每张网格创建服务实例；不依赖其他网格服务。
     */
    public MaterialResonanceGridService(IGrid grid) {
        this.grid = Objects.requireNonNull(grid, "grid");
    }

    /**
     * 加载期注册本服务（必须只在 mod 构造阶段调用一次）。
     *
     * <p>{@link GridServices#register(Class, Class)} 要求实现类有且仅有一个 public 构造器，
     * 参数只允许 {@link IGrid} 或已注册服务接口；本类仅以 {@link IGrid} 构造。</p>
     */
    public static void register() {
        GridServices.register(MaterialResonanceGridService.class, MaterialResonanceGridService.class);
    }

    @Override
    public void addNode(IGridNode gridNode, @Nullable CompoundTag savedData) {
        // 回调时机不可信网格状态：只置待协调，下一次服务端 tick 的 onServerStartTick 重扫。
        this.pending = true;
    }

    @Override
    public void removeNode(IGridNode gridNode) {
        this.pending = true;
    }

    @Override
    public void onServerStartTick() {
        // 每服务每 server tick 恰好一次，单调计数与 level 数量/gameTime 无关。
        this.serverTick++;
        if (this.ticksUntilScan > 0L) {
            this.ticksUntilScan--;
        }
        if (!this.pending && this.ticksUntilScan > 0L) {
            return;
        }
        this.pending = false;
        this.ticksUntilScan = RECONCILE_PERIOD_TICKS;
        this.reconcileNow();
    }

    private void reconcileNow() {
        ObservationSnapshot snapshot = this.observe(this.grid);
        MaterialResonanceReconciler.Observation observation = snapshot.observation();
        MaterialResonanceSavedData data = null;
        if (observation.observationCertain() && !observation.missingCoreId()) {
            // 仅确定且身份完整的观测访问一次持久权威；R0/R1 不调用 get，保持 data=null。
            data = MaterialResonanceSavedData.get(Objects.requireNonNull(snapshot.server(), "server"));
        }
        MaterialResonanceReconciler.ReconcileOutcome outcome = MaterialResonanceReconciler.reconcile(
                data, observation, this.serverTick, this.drift);
        // 每次覆盖 drift（含 null），并保存瞬态可用性供限频日志/诊断消费。
        this.drift = outcome.nextDrift();
        this.lastAvailability = outcome.availability();
        this.lastDiagnosticCode = outcome.diagnosticCode();
        this.logOutcomeIfChanged(outcome);
    }

    /**
     * 按当前网格构造观测；包内可见，当前供本类实际协调路径使用，后续消费者可按真实调用链复用。
     *
     * <p>观测不访问 SavedData，也不写任何状态。成员完整性/结构/控制器任何不确定或 AE2 读取异常
     * 都返回 {@link MaterialResonanceReconciler.Observation#incomplete(String)}；全部完整性检查完成后
     * 才判定 CoreId 缺失并返回 {@link MaterialResonanceReconciler.Observation#missingIdentity()}。</p>
     */
    MaterialResonanceReconciler.Observation observeGrid(IGrid grid) {
        Objects.requireNonNull(grid, "grid");
        return this.observe(grid).observation();
    }

    private ObservationSnapshot observe(IGrid grid) {
        Objects.requireNonNull(grid, "grid");
        Set<PowerCoreBlockEntity> machines;
        try {
            machines = grid.getMachines(PowerCoreBlockEntity.class);
        } catch (RuntimeException exception) {
            return new ObservationSnapshot(
                    MaterialResonanceReconciler.Observation.incomplete("READ_FAILED"), null);
        }
        if (machines == null || machines.isEmpty()) {
            return new ObservationSnapshot(
                    MaterialResonanceReconciler.Observation.incomplete("NO_MEMBERS"), null);
        }

        List<MaterialResonanceReconciler.MemberFact> members = new ArrayList<>(machines.size());
        boolean missingIdentity = false;
        MinecraftServer server = null;
        for (PowerCoreBlockEntity core : machines) {
            MemberRead read;
            try {
                read = inspectMember(core);
            } catch (RuntimeException exception) {
                // AE2 生命周期/读取 RuntimeException 按不完整观测处理：不读不写并清连续确认。
                return new ObservationSnapshot(
                        MaterialResonanceReconciler.Observation.incomplete("READ_FAILED"), null);
            }
            if (read.incompleteDetail() != null) {
                return new ObservationSnapshot(
                        MaterialResonanceReconciler.Observation.incomplete(read.incompleteDetail()), null);
            }
            if (read.server() != null && server == null) {
                server = read.server();
            }
            if (read.coreId() == null) {
                // 先完成全部成员完整性检查；缺少 CoreId 的判定延后到循环结束。
                missingIdentity = true;
                continue;
            }
            // 重复 CoreId 保留多条 MemberFact，由规则层派生 duplicateCoreId。
            members.add(new MaterialResonanceReconciler.MemberFact(read.coreId(),
                    read.completedScanSerial(), read.structureState(), read.ringFact()));
        }

        if (missingIdentity) {
            return new ObservationSnapshot(MaterialResonanceReconciler.Observation.missingIdentity(), server);
        }
        return new ObservationSnapshot(MaterialResonanceReconciler.Observation.certain(members), server);
    }

    /**
     * 读取单个成员的完整性、结构与控制器事实；任何读写都在调用方的 AE2 读取异常保护内。
     *
     * <p>返回的 {@code coreId == null} 表示该成员 CoreId 缺失/无效（仅在全部完整性/结构检查完成后
     * 才会被观测循环判为 R1）；{@code incompleteDetail != null} 表示必须降级为不完整观测。</p>
     */
    private static MemberRead inspectMember(PowerCoreBlockEntity core) {
        if (core == null || core.isRemoved()) {
            return MemberRead.incomplete("NODE_REMOVED");
        }
        IManagedGridNode managed = core.getMainNode();
        if (managed == null) {
            return MemberRead.incomplete("NODE_NOT_READY");
        }
        IGridNode node = managed.getNode();
        if (node == null) {
            return MemberRead.incomplete("NODE_NOT_READY");
        }
        if (!managed.isReady() || !managed.hasGridBooted() || !node.hasGridBooted()) {
            return MemberRead.incomplete("NODE_NOT_READY");
        }

        // 逐成员使用其自身 ServerLevel，且必须与节点所在 level 为同一实例。
        Level coreLevel = core.getLevel();
        if (!(coreLevel instanceof ServerLevel memberLevel) || node.getLevel() != memberLevel) {
            return MemberRead.incomplete("LEVEL_MISMATCH");
        }
        BlockPos corePos = core.getBlockPos();
        if (!memberLevel.hasChunkAt(corePos)
                || !memberLevel.getChunkSource().isPositionTicking(ChunkPos.asLong(corePos))) {
            return MemberRead.incomplete("MEMBER_NOT_TICKING");
        }
        MinecraftServer server = memberLevel.getServer();
        if (server == null) {
            return MemberRead.incomplete("READ_FAILED");
        }

        // 扫描序号必须在通过区块 ticking 检查后读取，与结构结论同在服务端主线程。
        long completedScanSerial = core.structureCompletedScanSerial();

        StructureCheck ringCheck = core.getRingFormation();
        FormationState ringState = ringCheck == null ? FormationState.CHECKING : ringCheck.state();
        StructureCheck sphereCheck = core.getSphereFormation();
        FormationState sphereState = sphereCheck == null ? FormationState.CHECKING : sphereCheck.state();
        if (ringState == null) {
            return MemberRead.incomplete("STRUCTURE_UNCERTAIN");
        }

        Rotation sphereRotation = core.getSphereRotation();
        MaterialResonanceStructureGate.ExplicitUnformedCheck explicit =
                MaterialResonanceStructureGate.checkExplicitUnformed(corePos, ringState, sphereState,
                        sphereRotation, MaterialResonanceStructureGate.chunkProbe(memberLevel));
        if (explicit.outcome() == MaterialResonanceStructureGate.Outcome.INCOMPLETE) {
            return MemberRead.incomplete(explicit.incompleteDetail());
        }

        MaterialResonanceReconciler.MemberStructureState structureState;
        MaterialResonanceReconciler.RingFact ringFact = null;
        if (explicit.outcome() == MaterialResonanceStructureGate.Outcome.EXPLICITLY_UNFORMED) {
            structureState = MaterialResonanceReconciler.MemberStructureState.EXPLICITLY_UNFORMED;
        } else if (ringState == FormationState.FORMED) {
            Rotation rotation = sphereRotation;
            if (rotation == null) {
                return MemberRead.incomplete("STRUCTURE_UNCERTAIN");
            }
            BlockPos controllerPos = MatterConversionRing.controllerPos(corePos, rotation);
            if (!memberLevel.hasChunkAt(controllerPos)) {
                return MemberRead.incomplete("CONTROLLER_CHUNK_UNLOADED");
            }
            if (!memberLevel.getChunkSource().isPositionTicking(ChunkPos.asLong(controllerPos))) {
                return MemberRead.incomplete("CONTROLLER_NOT_TICKING");
            }
            if (!memberLevel.getBlockState(controllerPos)
                    .is(ModBlocks.MATTER_CONVERSION_CONTROLLER.get())) {
                // 固定控制器位置方块已不是控制器：此刻明确不成型，不信任陈旧结构缓存。
                structureState = MaterialResonanceReconciler.MemberStructureState.EXPLICITLY_UNFORMED;
            } else {
                BlockEntity blockEntity = memberLevel.getBlockEntity(controllerPos);
                if (!(blockEntity instanceof MatterConversionControllerBlockEntity controller)
                        || !controller.hasUsableRingIdentity()
                        || controller.getRingId() == null) {
                    structureState = MaterialResonanceReconciler.MemberStructureState.FORMED_IDENTITY_INVALID;
                } else {
                    structureState = MaterialResonanceReconciler.MemberStructureState.FORMED;
                    String controllerKey = memberLevel.dimension().location() + "@"
                            + controllerPos.getX() + "," + controllerPos.getY() + ","
                            + controllerPos.getZ();
                    ringFact = new MaterialResonanceReconciler.RingFact(
                            controller.getRingId(), controllerKey);
                }
            }
        } else {
            // CHECKING、LOCKED、CHUNKS_UNLOADED 或未来未知结构值：证据不足，按不完整观测。
            return MemberRead.incomplete("STRUCTURE_UNCERTAIN");
        }

        // 身份判定放在完整性/结构/控制器检查之后，由观测循环在全部成员检查完成后统一进入 R1。
        UUID coreId = core.hasUsableMaterialResonanceIdentity()
                ? core.materialResonanceCoreId() : null;
        return new MemberRead(null, server, coreId, completedScanSerial, structureState, ringFact);
    }

    private void logOutcomeIfChanged(MaterialResonanceReconciler.ReconcileOutcome outcome) {
        MaterialResonanceReconciler.RuntimeAvailability availability = this.lastAvailability;
        if (availability == null) {
            return;
        }
        String signature = availability.kind() + "|" + idText(availability.networkId()) + "|"
                + idText(availability.ringId()) + "|" + availability.detail() + "|"
                + this.lastDiagnosticCode;
        if (signature.equals(this.lastLogSignature)) {
            return;
        }
        this.lastLogSignature = signature;
        if (availability.kind() == MaterialResonanceReconciler.RuntimeAvailability.Kind.AVAILABLE) {
            VoidCore.LOGGER.info("[voidcore] 物质共振网络协调：kind={} network={} ring={} changed={}",
                    availability.kind(), idText(availability.networkId()),
                    idText(availability.ringId()), outcome.changed());
        } else {
            VoidCore.LOGGER.warn("[voidcore] 物质共振网络协调：kind={} network={} ring={} detail={} diagnostic={} changed={}",
                    availability.kind(), idText(availability.networkId()),
                    idText(availability.ringId()), availability.detail(), this.lastDiagnosticCode,
                    outcome.changed());
        }
    }

    private static String idText(@Nullable UUID id) {
        return id == null ? "-" : id.toString();
    }

    private record ObservationSnapshot(MaterialResonanceReconciler.Observation observation,
            MinecraftServer server) {
    }

    private record MemberRead(String incompleteDetail, MinecraftServer server, UUID coreId,
            long completedScanSerial,
            MaterialResonanceReconciler.MemberStructureState structureState,
            MaterialResonanceReconciler.RingFact ringFact) {
        static MemberRead incomplete(String detail) {
            return new MemberRead(detail, null, null, 0L, null, null);
        }
    }
}
