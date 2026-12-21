package dev.voidcore.armor.portal;

import dev.voidcore.logic.VoidPortalRules;
import javax.annotation.Nullable;
import net.minecraft.world.phys.Vec3;

/**
 * 单个玩家的虚空传送门<b>遍历状态</b>（纯内存、不落盘）。
 *
 * <h2>为什么独立于通用装甲运行态</h2>
 *
 * <p>连续位置采样与穿门冷却只属于传送门遍历这一件事。把它们从
 * {@code VoidArmorRuntime} 迁出，由 {@link VoidPortalService} 按玩家 UUID 持有，
 * 通用装甲运行态只保留模块生效集与相位状态。遍历状态不跨会话持久化：
 * 玩家死亡、断线、重生复制、换维度时显式清除该 UUID 的状态，服务器停止时整体清空，
 * 重启后从初值开始。</p>
 *
 * <h2>采样与冷却语义</h2>
 *
 * <ul>
 *   <li><b>连续采样</b>：只有<b>同一个门对对象</b>且<b>恰好相邻的下一游戏刻</b>采样过，
 *       {@link #samplePortalPosition} 才返回上一 tick 的位置；换门对对象、中断采样或
 *       首次采样都返回 {@code null}，调用方必须从当前位置重新积累连续两 tick。</li>
 *   <li><b>再触发冷却</b>：唯一权威是 {@link #lastPortalTriggerTick()}。冷却判定委托给
 *      纯逻辑 {@link VoidPortalRules#canTriggerAgain(long, long)}；实际穿门完成传送、
 *       速度与摔落距离写入后，才通过 {@link #markPortalTriggered(long)} 写入新的冷却起点。</li>
 * </ul>
 */
public final class VoidPortalTraversalState {

    /** 从未触发穿门时 {@code lastPortalTriggerTick} 的初值。 */
    private static final long NEVER_TRIGGERED_TICK = -1L;

    /** 尚无采样时 {@code sampleTick} 的哨兵值。 */
    private static final long NO_SAMPLE_TICK = Long.MIN_VALUE;

    private long lastPortalTriggerTick = NEVER_TRIGGERED_TICK;
    @Nullable private VoidPortalPair sampledPair;
    @Nullable private Vec3 lastPortalPosition;
    private long sampleTick = NO_SAMPLE_TICK;

    /** 创建一份初值遍历状态：从未触发穿门，也没有有效采样。 */
    public VoidPortalTraversalState() {
    }

    /**
     * 记录本 tick 对门对的采样，并返回上一 tick 可用于穿越判定的位置。
     *
     * <p>只有同一个门对对象且 tick 恰好连续时，上一位置才是有效采样；否则返回
     * {@code null}，但本次采样仍会被记录，供下一 tick 判断连续性。</p>
     *
     * @return 上一 tick 的位置；本次不构成连续采样时返回 {@code null}
     */
    @Nullable
    public Vec3 samplePortalPosition(VoidPortalPair pair, Vec3 position, long tick) {
        if (pair == null || position == null) {
            throw new IllegalArgumentException("pair/position 不能为 null");
        }
        Vec3 previous = this.sampledPair == pair && tick == this.sampleTick + 1
                ? this.lastPortalPosition
                : null;
        this.sampledPair = pair;
        this.lastPortalPosition = position;
        this.sampleTick = tick;
        return previous;
    }

    /** 上次实际穿门的游戏时刻；{@link #NEVER_TRIGGERED_TICK}（-1）表示从未触发。 */
    public long lastPortalTriggerTick() {
        return this.lastPortalTriggerTick;
    }

    /** 本 tick 是否已脱离再触发冷却（与 {@link VoidPortalRules#canTriggerAgain} 同一判定）。 */
    public boolean canTriggerAgain(long nowTick) {
        return VoidPortalRules.canTriggerAgain(nowTick, this.lastPortalTriggerTick);
    }

    /** 记录一次实际穿门发生时的游戏时刻，作为后续再触发冷却的起点。 */
    public void markPortalTriggered(long gameTime) {
        this.lastPortalTriggerTick = gameTime;
    }

    /** 清空采样与冷却，回到「从未触发、无采样」的初值。可重复调用。 */
    public void reset() {
        this.lastPortalTriggerTick = NEVER_TRIGGERED_TICK;
        this.sampledPair = null;
        this.lastPortalPosition = null;
        this.sampleTick = NO_SAMPLE_TICK;
    }
}
