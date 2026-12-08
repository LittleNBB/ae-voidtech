package dev.voidcore.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 虚空方格：手杖转化出来的空洞，半秒一次掉出世界伤害，可自由穿行。
 *
 * <p>属性由 {@code ModBlocks.VOID_SPACE} 提供（{@code noCollission} + {@code noOcclusion}
 * + {@code forceSolidOn}）：无碰撞、不遮挡、液体不占据，均由属性链保证，本类不重复
 * override shape —— {@link Block} 的默认轮廓本来就是满方块。</p>
 *
 * <p>相邻虚空格共享面由 {@code skipRendering} 跳过，仅此一项渲染相关逻辑。</p>
 */
public class VoidSpaceBlock extends Block {

    /** 实体持久数据里的冷却时间戳键，取 {@link Level#getGameTime()}。 */
    private static final String COOLDOWN_KEY = "voidcore.void_space_hurt";

    /** 相邻格共用的伤害冷却：10 tick（半秒）。 */
    private static final int HURT_INTERVAL = 10;

    /** 每次触发的伤害点数（4 点 = 2 颗心）。 */
    private static final float HURT_DAMAGE = 4.0F;

    public VoidSpaceBlock(Properties properties) {
        super(properties);
    }

    /** 相邻虚空格共享的面不渲染。 */
    @Override
    protected boolean skipRendering(BlockState state, BlockState neighbor, Direction side) {
        return neighbor.getBlock() instanceof VoidSpaceBlock;
    }

    /**
     * 只对 {@link LivingEntity} 造成原版 {@code fellOutOfWorld} 伤害，服务端按实体自身
     * 冷却去重，旁观者与免伤实体跳过。
     */
    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        if (!(level instanceof ServerLevel serverLevel) || !(entity instanceof LivingEntity living)) {
            return;
        }
        if (living.isSpectator() || living.isInvulnerableTo(serverLevel.damageSources().fellOutOfWorld())) {
            return;
        }

        var data = living.getPersistentData();
        long now = serverLevel.getGameTime();
        // now >= last 才比较：时钟回退（维度切换/存档回滚）时视为可再次受伤，不会卡死冷却。
        if (data.contains(COOLDOWN_KEY)) {
            long last = data.getLong(COOLDOWN_KEY);
            if (now >= last && now - last < HURT_INTERVAL) {
                return;
            }
        }

        data.putLong(COOLDOWN_KEY, now);
        living.hurt(serverLevel.damageSources().fellOutOfWorld(), HURT_DAMAGE);
    }
}
