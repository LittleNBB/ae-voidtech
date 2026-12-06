package dev.voidcore.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;

/** 中央球体方向择优：四个水平旋转逐个试，按证据取「最像成立」的一个。 */
public final class CentralSphere {
    private CentralSphere() {
    }

    /** 择优结论：选中的方向 + 该方向的检测结果。 */
    public record Result(Rotation rotation, StructureCheck check) {
        public Result {
            if (rotation == null || check == null) {
                throw new IllegalArgumentException("Result 参数不能为 null");
            }
        }
    }

    /**
     * 依次试 preferred 与其余方向。FORMED / BLUEPRINT_UNAVAILABLE 立刻返回（换方向同一结论）；
     * 其余按 matched 择优，平手偏向有具体诊断者（MISSING_BLOCK/WRONG_STATE 能指出修哪一块），
     * 都无诊断则保留先出现的 preferred —— 同一局面永远给同一方向。
     */
    public static Result inspect(ServerLevel level, BlockPos corePos, Rotation preferred) {
        Rotation bestRotation = preferred;
        StructureCheck best = StructureBlueprint.CENTRAL_SPHERE.inspect(level, corePos, preferred);
        if (settled(best)) {
            return new Result(bestRotation, best);
        }
        for (Rotation rotation : Rotation.values()) {
            if (rotation == preferred) {
                continue;
            }
            StructureCheck candidate = StructureBlueprint.CENTRAL_SPHERE.inspect(level, corePos, rotation);
            if (settled(candidate)) {
                return new Result(rotation, candidate);
            }
            if (rank(candidate) > rank(best)) {
                bestRotation = rotation;
                best = candidate;
            }
        }
        return new Result(bestRotation, best);
    }

    /** 已能定论：成立，或蓝图不可用。 */
    private static boolean settled(StructureCheck check) {
        return check.formed() || check.state() == FormationState.BLUEPRINT_UNAVAILABLE;
    }

    /** 排序键 = 匹配格数翻倍 + 诊断位：诊断压过 CHUNKS_UNLOADED，同键保留先出现的。 */
    private static int rank(StructureCheck check) {
        boolean diag = check.state() == FormationState.MISSING_BLOCK
                || check.state() == FormationState.WRONG_STATE;
        return check.matched() * 2 + (diag ? 1 : 0);
    }
}
