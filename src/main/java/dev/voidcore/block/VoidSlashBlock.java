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

/**
 * 虚空斩波方块：斩波扫过空气时生成的<b>临时</b>虚空格，寿命 3 tick。
 *
 * <h2>和 {@code void_space} 的区别</h2>
 *
 * <p>{@code void_space} 是<b>方块转化</b>的产物：有碰撞语义上的历史、有
 * {@code VOID_TERRAIN} 快照、可以还原；斩波方块是<b>空气转化</b>的产物，
 * 不碰快照，寿命到了直接回到原状（空气就变回空气）。</p>
 *
 * <p>因为寿命只有 3 tick，视觉上做成 3 档逐渐缩小（{@link #STAGE}），
 * 玩家看到的是「一道波扫过去，身后的虚空迅速收窄消失」。</p>
 *
 * <h2>伤害</h2>
 *
 * <p>默认<b>只伤害不冻结</b> —— 冻结会把玩家自己卡在波里。
 * 装了冻结插件才冻结（{@link #FREEZE}）。伤害 = 4 + 4 × {@link #DAMAGE} 档位，
 * 封顶 20，与侵蚀领域同高。</p>
 */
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
        if (!(level instanceof ServerLevel serverLevel)) {
            return;
        }
        // 冻结（仅装了冻结插件时）：放在伤害豁免之前，被冻结的占用者才走得出波。
        if (state.getValue(FREEZE)) {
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
        // 同一 tick 的后续回调只合并，不重复扣 —— AABB 覆盖多格时原版每格调一次。
        if (data.contains(LAST_HURT_TICK_KEY) && data.getLong(LAST_HURT_TICK_KEY) == now) {
            return;
        }

        DamageSource source = VoidDamageSources.voidErosion(serverLevel);
        if (living.isInvulnerableTo(source)) {
            return;
        }
        data.putLong(LAST_HURT_TICK_KEY, now);
        living.hurt(source, damageOf(state.getValue(DAMAGE)));
    }
}
