package dev.voidcore.block;

import com.mojang.serialization.MapCodec;
import dev.voidcore.armor.VoidArmorItem;
import dev.voidcore.world.VoidDamageSources;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;

public class VoidSlashBlock extends Block {

    /** 缩小阶段：0 最饱满，2 最小，3 tick 寿命走完三档。 */
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 2);
    /** 伤害档位：伤害插件颗数，伤害 = 4 + 4 × 档位。 */
    public static final IntegerProperty DAMAGE = IntegerProperty.create("damage", 0, 4);
    /** 是否冻结实体（装了冻结插件）。 */
    public static final BooleanProperty FREEZE = BooleanProperty.create("freeze");

    public static final MapCodec<VoidSlashBlock> CODEC = simpleCodec(VoidSlashBlock::new);

    /** 独立于 {@code void_space} 的去重键：同一实体同时踩在两种虚空格里时互不干扰。 */
    private static final String LAST_HURT_TICK_KEY = "voidcore.void_slash_last_hurt_tick";

    private static final float BASE_DAMAGE = 4.0F;
    private static final float DAMAGE_PER_LEVEL = 4.0F;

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

    /** 单次伤害值（供诊断与测试）。 */
    public static float damageOf(int damageLevel) {
        return BASE_DAMAGE + DAMAGE_PER_LEVEL * Math.clamp(damageLevel, 0, 4);
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (level instanceof ServerLevel serverLevel) {
            affect(serverLevel, entity, state.getValue(DAMAGE), state.getValue(FREEZE));
        }
    }

    public static void affect(ServerLevel serverLevel, Entity entity, int damageLevel, boolean freeze) {
        if (freeze) {
            entity.setDeltaMovement(Vec3.ZERO);
            entity.hurtMarked = true;
        }

        if (entity instanceof Player player && (player.isCreative() || player.isSpectator())) {
            return;
        }
        if (entity.isSpectator()) {
            return;
        }
        if (entity instanceof Player armored && VoidArmorItem.isFullSet(armored)) {
            return;
        }
        if (!(entity instanceof LivingEntity living) || living.isDeadOrDying()) {
            return;
        }

        long now = serverLevel.getGameTime();
        var data = entity.getPersistentData();
        if (data.contains(LAST_HURT_TICK_KEY) && data.getLong(LAST_HURT_TICK_KEY) == now) {
            return;
        }

        DamageSource source = VoidDamageSources.voidErosion(serverLevel);
        if (living.isInvulnerableTo(source)) {
            return;
        }
        data.putLong(LAST_HURT_TICK_KEY, now);
        living.hurt(source, damageOf(damageLevel));
    }
}
