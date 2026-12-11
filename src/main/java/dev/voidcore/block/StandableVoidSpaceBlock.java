package dev.voidcore.block;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 「可站立」的虚空方块：外观与 {@code void_space} 完全一致，但<b>保留满格碰撞箱</b>。
 *
 * <h2>为什么需要这个变体（2026-12 用户裁决）</h2>
 *
 * <p>侵蚀领域展开时，用户要求「所有方块都变成虚空方块」，但<b>必须还能站住</b> ——
 * 否则一开领域人就直直掉进自己挖的洞里。这两条在单一方块上不可能同时成立：
 * {@code void_space} 的属性是 {@code noCollission()}，站不住。</p>
 *
 * <p>所以拆成语义不同的两件东西：</p>
 * <ul>
 *   <li><b>地表层</b> —— 用本类。外观相同（同一白雾面），但碰撞箱是满格，
 *       玩家可以站、可以走。<b>这就是用户说的「地表那一层」</b>；</li>
 *   <li><b>地下层</b> —— 仍用 {@link VoidSpaceBlock}。无碰撞，掉下去就是掉下去。</li>
 * </ul>
 *
 * <h2>为什么用子类而不是给 void_space 加一个 boolean 属性</h2>
 *
 * <p>加属性会让每个已有 {@code void_space} 的方块状态多一个变体，所有既有的
 * {@code .is(ModBlocks.VOID_SPACE.get())} 判定仍然成立，但<b>手杖造的虚空</b>
 * 与<b>存量的存档方块</b>都会被卷进这次语义变化。而「可站立」只属于侵蚀领域
 * 的地表层，是一个<b>新的、局部的</b>概念 —— 用独立的方块注册项表达它，
 * 两种语义各自只有一处真相，不会让既有路径的行为随这次改动漂移。</p>
 *
 * <p>继承 {@link VoidSpaceBlock} 而不是直接继承 {@code Block}：外观、渲染剔除、
 * 每 tick 虚空伤害与冻结那套语义要完整复用，本类只覆写碰撞箱与实体处理两处。</p>
 *
 * <h2>地表格还冻结/伤害实体吗</h2>
 *
 * <p><b>不冻结，也不伤害</b>。地表格存在的唯一目的就是「让人站住」；
 * 如果它照旧把站立者的速度清零并每 tick 扣 20 点，那等于「站着也会死」，
 * 与「玩家要留在领域里」这个前提直接矛盾。所以本类覆写 {@code entityInside}
 * 为<b>空实现</b>，把伤害与冻结留给真正空的那一层（{@link VoidSpaceBlock}）。</p>
 */
public class StandableVoidSpaceBlock extends VoidSpaceBlock {

    public StandableVoidSpaceBlock(Properties properties) {
        super(properties);
    }

    /**
     * 满格碰撞箱：这个方块的唯一职责就是让人站住。
     *
     * <p>用 {@link Shapes.UPPER} 之类的部分形状会让下落/行走出现半格台阶，
     * 所以直接给整格。注册属性里<b>不能</b>带 {@code noCollission()}，
     * 否则父类的 {@code getCollisionShape} 会因 {@code hasCollision == false}
     * 提前返回 {@link Shapes#empty()}，本覆写根本不会被读到。</p>
     */
    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos,
                                           CollisionContext context) {
        return Shapes.block();
    }

    /**
     * 地表格<b>不冻结、不伤害</b>（详见类注释末段）。
     *
     * <p>覆写成空实现而不是加一个条件分支：条件分支留在父类会让「父类何时生效」
     * 变成两个类共享的隐式契约，下一个人改父类时不会想到子类的存在。</p>
     */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, @Nullable Entity entity) {
        // 刻意留空：站立层不参与虚空伤害与冻结。
    }
}
