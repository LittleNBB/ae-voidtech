package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import dev.voidcore.world.VoidSlashEffect;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * 虚空斩击方块（旧存档兼容与碰撞入口）。
 *
 * <p>方块只保留状态属性与碰撞回调；真正的伤害/冻结语义在
 * {@link VoidSlashEffect}，与斩击波共用同一份实现。保留 {@link #affect} 与
 * {@link #damageOf} 的公开签名只是为了不破坏既有调用方/诊断入口。</p>
 */
public class VoidSlashBlock extends Block {

    /** 缩小阶段：0 最饱满，2 最小，3 tick 寿命走完三档。 */
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 2);
    /** 伤害档位：伤害插件颗数，伤害 = 4 + 4 × 档位。 */
    public static final IntegerProperty DAMAGE = IntegerProperty.create("damage", 0, 4);
    /** 是否冻结实体（装了冻结插件）。 */
    public static final BooleanProperty FREEZE = BooleanProperty.create("freeze");

    public static final MapCodec<VoidSlashBlock> CODEC = simpleCodec(VoidSlashBlock::new);

    public VoidSlashBlock(Properties properties) {
        super(properties);
        registerDefaultState(this.stateDefinition.any()
                .setValue(STAGE, 0)
                .setValue(DAMAGE, 0)
                .setValue(FREEZE, false));
    }

    @Override
    public MapCodec<VoidSlashBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STAGE, DAMAGE, FREEZE);
    }

    /** 单次伤害值（供诊断与测试）；唯一实现放在 {@link VoidSlashEffect}。 */
    public static float damageOf(int damageLevel) {
        return VoidSlashEffect.damageOf(damageLevel);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (level instanceof ServerLevel serverLevel) {
            VoidSlashEffect.affect(serverLevel, entity, state.getValue(DAMAGE), state.getValue(FREEZE));
        }
    }

    /**
     * 碰撞入口的兼容委托。
     *
     * <p>生产路径统一走 {@link VoidSlashEffect#affect}；保留本方法以免既有诊断
     * 或外部调用方因重构失去入口。</p>
     */
    public static void affect(ServerLevel serverLevel, Entity entity, int damageLevel, boolean freeze) {
        VoidSlashEffect.affect(serverLevel, entity, damageLevel, freeze);
    }
}
