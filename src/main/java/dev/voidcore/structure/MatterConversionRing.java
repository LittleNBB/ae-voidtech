package dev.voidcore.structure;

import dev.voidcore.block.MatterConversionDirectionalBlock;
import dev.voidcore.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 物质转换环（晨昏罗盘）的几何与位置换算。
 *
 * <h2>原始手工结构</h2>
 *
 * <p>环是用户手工搭出的倾斜环，原始尺寸 <b>69×64×52</b>，模板坐标系里：</p>
 * <ul>
 *   <li>中央虚空核心（{@code power_core}）位于 {@code (33, 32, 27)} —— <b>规范球心</b>，
 *       整体旋转都绕它进行；</li>
 *   <li>控制器唯一，位于 {@code (53, 4, 37)}，模板朝向 <b>SOUTH</b>。</li>
 * </ul>
 *
 * <p>因此控制器相对球心的固定偏移是 {@code (20, -28, 10)}。运行时只需把这段偏移
 * 按水平 {@link Rotation} 绕球心转过同样的角度，就能得到控制器在世界里的确切位置 ——
 * 不需要任何最近搜索、半径判定或网络查找。</p>
 *
 * <h2>旋转约定</h2>
 *
 * <p>只允许水平旋转。{@code rotation} 的语义是「结构相对模板被转了多少」，
 * 也就是 <b>世界 = 旋转(模板)</b>，于是世界朝向恰为
 * {@code rotation.rotate(Direction.SOUTH)}：</p>
 * <table border="1">
 *   <caption>朝向与旋转的对应</caption>
 *   <tr><th>朝向 FACING</th><th>Rotation</th></tr>
 *   <tr><td>SOUTH</td><td>NONE</td></tr>
 *   <tr><td>WEST</td><td>CLOCKWISE_90</td></tr>
 *   <tr><td>NORTH</td><td>CLOCKWISE_180</td></tr>
 *   <tr><td>EAST</td><td>COUNTERCLOCKWISE_90</td></tr>
 * </table>
 *
 * <p>竖直朝向（UP / DOWN）没有对应旋转，一律视为非法配向。</p>
 */
public final class MatterConversionRing {

    // ---------------------------------------------------------------------
    // 模板常量（来自用户手工搭出的环，勿凭感觉修改）
    // ---------------------------------------------------------------------

    /** 模板中规范球心（中央 power_core）的 X。 */
    public static final int TEMPLATE_CORE_X = 33;
    /** 模板中规范球心（中央 power_core）的 Y。 */
    public static final int TEMPLATE_CORE_Y = 32;
    /** 模板中规范球心（中央 power_core）的 Z。 */
    public static final int TEMPLATE_CORE_Z = 27;

    /** 模板中唯一控制器的 X。 */
    public static final int TEMPLATE_CONTROLLER_X = 53;
    /** 模板中唯一控制器的 Y。 */
    public static final int TEMPLATE_CONTROLLER_Y = 4;
    /** 模板中唯一控制器的 Z。 */
    public static final int TEMPLATE_CONTROLLER_Z = 37;

    /** 模板中控制器朝向（唯一，不允许第二种）。 */
    public static final Direction TEMPLATE_CONTROLLER_FACING = Direction.SOUTH;

    /** 控制器相对球心的偏移 X —— 旋转时随另外两个分量一起转。 */
    public static final int OFFSET_X = TEMPLATE_CONTROLLER_X - TEMPLATE_CORE_X; // 20
    /** 控制器相对球心的偏移 Y —— 水平旋转不改变它。 */
    public static final int OFFSET_Y = TEMPLATE_CONTROLLER_Y - TEMPLATE_CORE_Y; // -28
    /** 控制器相对球心的偏移 Z。 */
    public static final int OFFSET_Z = TEMPLATE_CONTROLLER_Z - TEMPLATE_CORE_Z; // 10

    /** 原版世界的水平半径上限（{@code Level.MAX_LEVEL_SIZE}），用于「世界外」判定。 */
    private static final int MAX_HORIZONTAL = 30_000_000;

    private MatterConversionRing() {
    }

    // ---------------------------------------------------------------------
    // 朝向 ↔ 旋转
    // ---------------------------------------------------------------------

    /**
     * 由控制器朝向反推环的旋转。
     *
     * @return 水平朝向对应的旋转；竖直朝向或 {@code null} 返回 {@code null}（非法配向）
     */
    @Nullable
    public static Rotation rotationFromFacing(@Nullable Direction facing) {
        if (facing == null || !Direction.Plane.HORIZONTAL.test(facing)) {
            return null;
        }
        for (Rotation rotation : Rotation.values()) {
            if (rotation.rotate(TEMPLATE_CONTROLLER_FACING) == facing) {
                return rotation;
            }
        }
        return null;
    }

    /** 给定旋转下控制器应当表现的朝向。 */
    public static Direction controllerFacing(Rotation rotation) {
        return rotation.rotate(TEMPLATE_CONTROLLER_FACING);
    }

    /**
     * 把模板相对偏移按水平旋转转过同样的角度，返回 {@code {dx, dz}}。
     *
     * <p><b>不手写旋转矩阵</b>：直接用同一份 {@link Rotation#rotate(Direction)} 把
     * X 轴（EAST）与 Z 轴（SOUTH）这两个基向量送进去，再把偏移投影到它们的像上。
     * 这样「坐标旋转」与「朝向旋转」共用同一个权威实现，永远不会出现
     * 「朝向转对了、坐标却转反了」这种最难查的错位。</p>
     *
     * <p>自检：{@code CLOCKWISE_90} 下 EAST→SOUTH、SOUTH→WEST，
     * 于是 {@code (20, 10) -> 20*SOUTH + 10*WEST = (0,20) + (-10,0) = (-10, 20)}，
     * 与「控制器朝向 SOUTH→WEST」一致。</p>
     */
    private static int[] rotateOffset(int dx, int dz, Rotation rotation) {
        Direction east = rotation.rotate(Direction.EAST);
        Direction south = rotation.rotate(Direction.SOUTH);
        return new int[] {
                dx * east.getStepX() + dz * south.getStepX(),
                dx * east.getStepZ() + dz * south.getStepZ()
        };
    }

    // ---------------------------------------------------------------------
    // 坐标换算
    // ---------------------------------------------------------------------

    /** 由球心与旋转算出该环的控制器的确切位置。 */
    public static BlockPos controllerPos(BlockPos corePos, Rotation rotation) {
        int[] offset = rotateOffset(OFFSET_X, OFFSET_Z, rotation);
        return corePos.offset(offset[0], OFFSET_Y, offset[1]);
    }

    /**
     * 由控制器位置与旋转反算球心位置（{@link #controllerPos} 的逆运算）。
     *
     * <p>直接减去正向旋转后的偏移，而不是「用逆旋转再转一次偏移」——
     * 两种写法在数学上等价，但这种写法只依赖一份旋转实现，不会出现正逆不一致。</p>
     */
    public static BlockPos corePos(BlockPos controllerPos, Rotation rotation) {
        int[] offset = rotateOffset(OFFSET_X, OFFSET_Z, rotation);
        return controllerPos.offset(-offset[0], -OFFSET_Y, -offset[1]);
    }

    /** 指定旋转下控制器应有的方块状态（含朝向）。 */
    public static BlockState expectedControllerState(Rotation rotation) {
        return ModBlocks.MATTER_CONVERSION_CONTROLLER.get()
                .defaultBlockState()
                .setValue(MatterConversionDirectionalBlock.FACING, controllerFacing(rotation));
    }

    // ---------------------------------------------------------------------
    // 结构检查
    // ---------------------------------------------------------------------

    /**
     * 检查某个已成型球心周围的物质转换环。
     *
     * <p><b>调用前提</b>：中央球体已经成型、核心已达 Era II。因此环的配向不存在歧义，
     * 本方法只按算出来的那一个控制器位置与朝向判定，<b>不做</b>任何半径搜索、
     * 最近控制器选择或网络查询。</p>
     *
     * <p>判定顺序（顺序本身就是语义，勿调整）：</p>
     * <ol>
     *   <li>控制器位置超出世界/建筑高度 → 视为不完整（{@code MISSING_BLOCK}，附期望位置与状态）；</li>
     *   <li>该位置所在区块未加载 → {@code CHUNKS_UNLOADED}，<b>不</b>调用 {@code getBlockState}、不加载区块；</li>
     *   <li>位置上是别的方块 → {@code NO_CONTROLLER}（附期望位置与状态，UI 可提示该往哪建）；</li>
     *   <li>是控制器但朝向不符 → {@code WRONG_STATE}（附期望状态与位置）；</li>
     *   <li>其余方块交给 {@link StructureBlueprint#MATTER_CONVERSION_RING} 逐块比对。</li>
     * </ol>
     *
     * <p>本方法<b>无副作用</b>：不写世界、不改状态、不触发方块实体 tick。
     * 结果与状态文案由中央核心持有。</p>
     */
    public static StructureCheck inspect(ServerLevel level, BlockPos corePos, Rotation rotation) {
        Direction facing = controllerFacing(rotation);
        BlockPos controllerPos = controllerPos(corePos, rotation);
        BlockState expected = expectedControllerState(rotation);

        if (outsideWorld(level, controllerPos)) {
            return new StructureCheck(FormationState.MISSING_BLOCK, controllerPos, expected, 0);
        }
        if (!level.hasChunkAt(controllerPos)) {
            return new StructureCheck(FormationState.CHUNKS_UNLOADED, controllerPos, expected, 0);
        }

        BlockState state = level.getBlockState(controllerPos);
        if (state.getBlock() != ModBlocks.MATTER_CONVERSION_CONTROLLER.get()) {
            return new StructureCheck(FormationState.NO_CONTROLLER, controllerPos, expected, 0);
        }
        if (state.getValue(MatterConversionDirectionalBlock.FACING) != facing) {
            return new StructureCheck(FormationState.WRONG_STATE, controllerPos, expected, 0);
        }

        return StructureBlueprint.MATTER_CONVERSION_RING.inspect(level, corePos, rotation);
    }

    /**
     * 位置是否落在建筑高度之外或世界水平范围之外。
     *
     * <p>公开是为了让控制器方块在碰 {@code getBlockEntity} 之前复用同一条判定，
     * 避免两处各写一份、将来改一处漏一处。</p>
     */
    public static boolean outsideWorld(ServerLevel level, BlockPos pos) {
        return level.isOutsideBuildHeight(pos)
                || Math.abs(pos.getX()) >= MAX_HORIZONTAL
                || Math.abs(pos.getZ()) >= MAX_HORIZONTAL;
    }
}
