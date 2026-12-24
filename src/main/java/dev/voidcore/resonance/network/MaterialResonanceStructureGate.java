package dev.voidcore.resonance.network;

import dev.voidcore.structure.FormationState;
import dev.voidcore.structure.MatterConversionRing;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import org.jetbrains.annotations.Nullable;

/**
 * WS01 适配器纯规则接缝：明确不成型分支的结构分类与控制器位置区块共同前置。
 *
 * <p>本类只依赖 Minecraft 类型与结构 owner 的既有只读枚举/几何换算，不依赖 AE2；
 * 生产 {@code MaterialResonanceGridService.inspectMember} 直接调用本类，标准 phase2d
 * 测试通过 {@link ChunkProbe} 语义等价地执行位置与区块检查规则。</p>
 */
final class MaterialResonanceStructureGate {
    private MaterialResonanceStructureGate() {
    }

    /** 当前成员自身 {@link ServerLevel} 的区块标志读取探针。 */
    interface ChunkProbe {
        boolean hasChunkAt(BlockPos pos);

        boolean isPositionTicking(BlockPos pos);
    }

    enum Outcome {
        NOT_APPLICABLE,
        EXPLICITLY_UNFORMED,
        INCOMPLETE
    }

    record ExplicitUnformedCheck(Outcome outcome, @Nullable String incompleteDetail) {
        static ExplicitUnformedCheck notApplicable() {
            return new ExplicitUnformedCheck(Outcome.NOT_APPLICABLE, null);
        }

        static ExplicitUnformedCheck explicitlyUnformed() {
            return new ExplicitUnformedCheck(Outcome.EXPLICITLY_UNFORMED, null);
        }

        static ExplicitUnformedCheck incomplete(String detail) {
            return new ExplicitUnformedCheck(Outcome.INCOMPLETE,
                    Objects.requireNonNull(detail, "detail"));
        }
    }

    /** 生产入口：直接读取当前成员自己的 ServerLevel，每位置先 loaded 再 ticking。 */
    static ChunkProbe chunkProbe(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        return new ChunkProbe() {
            @Override
            public boolean hasChunkAt(BlockPos pos) {
                return level.hasChunkAt(pos);
            }

            @Override
            public boolean isPositionTicking(BlockPos pos) {
                return level.getChunkSource().isPositionTicking(ChunkPos.asLong(pos));
            }
        };
    }

    /**
     * 在成员形成 certain 的 {@code EXPLICITLY_UNFORMED} 前执行统一前置：
     * 环明确不成型，或环为 {@code NEEDS_SPHERE} 且球明确不成型。
     *
     * <p>其他分支返回 {@link Outcome#NOT_APPLICABLE}，由调用方保持既有 FORMED/不确定处理。
     * 位置未加载、loaded but non-ticking 或位置计算失败均返回 {@link Outcome#INCOMPLETE}。</p>
     */
    static ExplicitUnformedCheck checkExplicitUnformed(BlockPos corePos, FormationState ringState,
            FormationState sphereState, @Nullable Rotation sphereRotation, ChunkProbe chunkProbe) {
        Objects.requireNonNull(chunkProbe, "chunkProbe");
        boolean explicitRing = isExplicitlyUnformed(ringState);
        boolean needSphereExplicit = ringState == FormationState.NEEDS_SPHERE
                && isExplicitlyUnformed(sphereState);
        if (!explicitRing && !needSphereExplicit) {
            return ringState == FormationState.NEEDS_SPHERE
                    ? ExplicitUnformedCheck.incomplete("SPHERE_UNCERTAIN")
                    : ExplicitUnformedCheck.notApplicable();
        }

        List<BlockPos> positions;
        try {
            positions = controllerPositions(corePos, sphereState, sphereRotation);
        } catch (RuntimeException positionFailure) {
            return ExplicitUnformedCheck.incomplete("STRUCTURE_UNCERTAIN");
        }
        String incompleteDetail = checkPositionsLoadedThenTicking(positions, chunkProbe);
        if (incompleteDetail != null) {
            return ExplicitUnformedCheck.incomplete(incompleteDetail);
        }
        return ExplicitUnformedCheck.explicitlyUnformed();
    }

    /**
     * 球扫描结果为 FORM 且旋转非空时方向可信（可信 NONE 合法），只返回该方向固定位置；
     * 球明确不成型、旋转缺失或方向来源不可信时，逐一计算四个 Rotation 并去重。
     */
    static List<BlockPos> controllerPositions(BlockPos corePos, FormationState sphereState,
            @Nullable Rotation sphereRotation) {
        Objects.requireNonNull(corePos, "corePos");
        if (sphereState == FormationState.FORMED && sphereRotation != null) {
            return List.of(MatterConversionRing.controllerPos(corePos, sphereRotation));
        }
        Set<BlockPos> uniquePositions = new LinkedHashSet<>();
        for (Rotation rotation : Rotation.values()) {
            uniquePositions.add(MatterConversionRing.controllerPos(corePos, rotation));
        }
        return List.copyOf(uniquePositions);
    }

    /** 每个位置先 hasChunkAt，再 isPositionTicking；任一失败即返回对应不完整 detail。 */
    @Nullable
    static String checkPositionsLoadedThenTicking(List<BlockPos> positions, ChunkProbe chunkProbe) {
        Objects.requireNonNull(positions, "positions");
        Objects.requireNonNull(chunkProbe, "chunkProbe");
        for (BlockPos position : positions) {
            boolean loaded;
            try {
                loaded = chunkProbe.hasChunkAt(position);
            } catch (RuntimeException readFailure) {
                return "READ_FAILED";
            }
            if (!loaded) {
                return "CONTROLLER_CHUNK_UNLOADED";
            }
            boolean ticking;
            try {
                ticking = chunkProbe.isPositionTicking(position);
            } catch (RuntimeException readFailure) {
                return "READ_FAILED";
            }
            if (!ticking) {
                return "CONTROLLER_NOT_TICKING";
            }
        }
        return null;
    }

    static boolean isExplicitlyUnformed(@Nullable FormationState state) {
        return state == FormationState.MISSING_BLOCK
                || state == FormationState.WRONG_STATE
                || state == FormationState.NO_CONTROLLER
                || state == FormationState.BLUEPRINT_UNAVAILABLE;
    }
}
