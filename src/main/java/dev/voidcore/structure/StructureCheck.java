package dev.voidcore.structure;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/**
 * 一次结构检测的完整结论：状态 + 出问题的世界坐标 + 该位置应有的方块状态 + 已匹配格数。
 *
 * <p><b>为什么把细节放进 record 而不是只给一句话</b>：界面要显示「第 (x,y,z) 处应有
 * 虚空晶格，朝向 UP」这类信息，光有状态字符串做不到。</p>
 *
 * <p><b>不伪造坐标</b>：{@link FormationState#CHUNKS_UNLOADED}、{@link FormationState#NO_CONTROLLER}、
 * {@link FormationState#BLUEPRINT_UNAVAILABLE}、{@link FormationState#CHECKING} 这些「没看到具体方块」的
 * 结论里 {@code position}/{@code expected} 都是 {@code null}，{@link #detailMessage()} 返回 {@code null}。
 * 只有真正比对了某个方块（{@link FormationState#MISSING_BLOCK} / {@link FormationState#WRONG_STATE}）
 * 才带坐标 —— 否则界面会指着一个无辜的方块说「这里不对」。</p>
 *
 * @param state    判定结论
 * @param position 出问题的世界坐标；无具体位置时为 {@code null}
 * @param expected 该坐标应有的方块状态（已按旋转变换）；无具体位置时为 {@code null}
 * @param matched  在遇到该问题前已匹配的格数，用于「进度 1234/7672」与多候选方向择优
 */
public record StructureCheck(FormationState state,
                            @Nullable BlockPos position,
                            @Nullable BlockState expected,
                            int matched) {

    /** 压缩构造器：状态为 null 视为「检测中」，匹配数不允许为负。 */
    public StructureCheck {
        if (state == null) {
            state = FormationState.CHECKING;
        }
        if (matched < 0) {
            matched = 0;
        }
    }

    /** 只有状态的结论（无坐标、无期望方块、匹配数为 0）。 */
    public static StructureCheck of(FormationState state) {
        return new StructureCheck(state, null, null, 0);
    }

    /** 只有状态、但已知已匹配格数的结论。 */
    public static StructureCheck of(FormationState state, int matched) {
        return new StructureCheck(state, null, null, matched);
    }

    /** 带具体不匹配位置的结论（{@code MISSING_BLOCK} / {@code WRONG_STATE} 用这个）。 */
    public static StructureCheck mismatch(FormationState state, BlockPos position, BlockState expected, int matched) {
        return new StructureCheck(state, position, expected, matched);
    }

    /** 结构是否已完全成立。界面与轮询都以它为准，不要去比 {@code state == FORMED} 的字面量。 */
    public boolean formed() {
        return this.state == FormationState.FORMED;
    }

    /** 一句话状态文案，键为 {@code gui.voidcore.structure.state.<state>}。 */
    public Component statusMessage() {
        return Component.translatable(this.state.translationKey());
    }

    /**
     * 细节文案：世界坐标 + 期望方块的本地化名字（+ 朝向 / 轴向）。
     *
     * <p>返回 {@code null} 表示「这条结论没有可指的方块」，调用方应当只显示状态文案。
     * 具体地说，只有 {@link FormationState#MISSING_BLOCK} 与 {@link FormationState#WRONG_STATE}
     * 且确实带了坐标时才有内容。</p>
     *
     * <p>朝向/轴向的读取是<b>宽容</b>的：只有方块状态里真的存在 {@code FACING} /
     * {@code AXIS} 属性时才追加那一段 —— 球体方块（界膜、晶格……）没有这些属性，
     * 硬取会抛 {@code IllegalArgumentException}。</p>
     */
    @Nullable
    public Component detailMessage() {
        if (this.position == null || this.expected == null) {
            return null;
        }
        MutableComponent message = Component.translatable("gui.voidcore.structure.expected",
                this.expected.getBlock().getName(),
                this.position.getX(),
                this.position.getY(),
                this.position.getZ());

        if (this.expected.hasProperty(BlockStateProperties.FACING)) {
            Direction facing = this.expected.getValue(BlockStateProperties.FACING);
            message.append(Component.literal(" ")).append(Component.translatable(
                    "gui.voidcore.structure.facing",
                    Component.translatable("gui.voidcore.structure.direction." + facing.getSerializedName())));
        } else if (this.expected.hasProperty(RotatedPillarBlock.AXIS)) {
            Direction.Axis axis = this.expected.getValue(RotatedPillarBlock.AXIS);
            message.append(Component.literal(" ")).append(Component.translatable(
                    "gui.voidcore.structure.axis",
                    Component.translatable("gui.voidcore.structure.axis." + axis.getSerializedName())));
        }
        return message;
    }
}
