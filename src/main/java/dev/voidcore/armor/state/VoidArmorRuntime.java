package dev.voidcore.armor.state;

import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.portal.VoidPortalPair;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * 虚空装甲的<b>运行时状态</b>（不落盘，纯内存）。
 *
 * <h2>为什么单独一层「运行时」</h2>
 *
 * <p>参考实现（AE2 闪电科技 Celestweave）把玩家侧状态分三档：<b>物品上</b>（DataComponent，
 * 跟着物品走、可存档可同步）、<b>世界里</b>（SavedData，跟着存档走）、<b>运行时</b>
 * （内存 Map，只表示「此刻是否生效」）。这里就是第三档。</p>
 *
 * <p>三档必须分开的理由是<b>生命周期不同</b>：</p>
 * <ul>
 *   <li>「胸甲上装了相位模块」是物品事实 —— 玩家把胸甲放进箱子，事实仍然成立；</li>
 *   <li>「相位此刻正在生效」是玩家事实 —— 脱装、死亡、换维度、离开服务器都必须立刻为假，
 *       而且<b>绝不能</b>写进物品或存档（否则下次登录会带着「我还在穿墙」的错误状态回来）。</li>
 * </ul>
 *
 * <h2>线程与生命周期</h2>
 *
 * <p>只允许服务端主线程访问（{@code ServerPlayer} tick / 网络包处理 / 事件回调都在主线程）。
 * 因此用普通 {@link HashMap} 而不是并发容器 —— 并发容器会掩盖「有人在别的线程碰它」这个
 * 真正的 bug。断线、死亡、换维度、服务器停止时由 {@link #forget(UUID)} / {@link #clearAll()}
 * 显式清理，不做「过期自然消失」这种静默回收。</p>
 *
 * <h2>每个字段的语义</h2>
 *
 * <ul>
 *   <li>{@code activeModules} —— 上一次<b>判定</b>为生效的模块集合。
 *       每次 tick 重新算一遍并与此对比，只对<b>变化</b>触发进入/退出，避免每 tick 重复清理；</li>
 *   <li>{@code phaseWanted} —— 玩家自己的意图（按键开关），默认开启。
 *       「模块装了」不等于「玩家想穿墙」，所以意图与能力分开存；</li>
 *   <li>{@code phaseEngaged} —— 服务端<b>实际</b>是否已经让玩家进入相位状态。
 *       这是唯一的权威事实，客户端只能读同步结果；</li>
 *   <li>{@code lastPortalTriggerTick} —— 上次穿门的游戏时刻，用于冷却，
 *       防止在两扇门之间来回弹跳。</li>
 * </ul>
 */
public final class VoidArmorRuntime {

    private VoidArmorRuntime() {
    }

    /** 全部在线玩家的运行时状态；键是玩家 UUID。 */
    private static final Map<UUID, PlayerState> STATES = new HashMap<>();

    /**
     * 单个玩家的运行时状态。
     *
     * <p>字段刻意做成私有 + 具名方法：相位/传送两套逻辑都会写它，
     * 直接暴露可变字段迟早出现「谁把 phaseEngaged 改成 true 却没人真的关了碰撞」。</p>
     */
    public static final class PlayerState {

        private final UUID playerId;
        private final EnumSet<VoidArmorModule> activeModules = EnumSet.noneOf(VoidArmorModule.class);
        private boolean phaseWanted = true;
        private boolean phaseEngaged;
        private long lastPortalTriggerTick = -1L;
        @Nullable private VoidPortalPair sampledPair;
        @Nullable private Vec3 lastPortalPosition;
        private long sampleTick = Long.MIN_VALUE;

        private PlayerState(UUID playerId) {
            this.playerId = playerId;
        }

        public UUID playerId() {
            return this.playerId;
        }

        /** 该模块上一次判定是否为「生效」。 */
        public boolean isActive(VoidArmorModule module) {
            return module != null && this.activeModules.contains(module);
        }

        /** 生效模块集合的只读快照（避免调用方拿到 EnumSet 后原地改）。 */
        public EnumSet<VoidArmorModule> activeModules() {
            return this.activeModules.isEmpty()
                    ? EnumSet.noneOf(VoidArmorModule.class)
                    : EnumSet.copyOf(this.activeModules);
        }

        /**
         * 用本 tick 的新判定覆盖旧值，返回<b>是否发生了变化</b>。
         *
         * <p>变化判定是整个清理机制的地基：只有变化时才需要执行「退出清理」，
         * 否则每 tick 都会重跑一遍脱困搜索与门对删除。</p>
         */
        public boolean replaceActiveModules(EnumSet<VoidArmorModule> next) {
            EnumSet<VoidArmorModule> normalized = next == null || next.isEmpty()
                    ? EnumSet.noneOf(VoidArmorModule.class)
                    : next;
            if (this.activeModules.equals(normalized)) {
                return false;
            }
            this.activeModules.clear();
            this.activeModules.addAll(normalized);
            return true;
        }

        /** 相位意图（玩家按键开关）。 */
        public boolean phaseWanted() {
            return this.phaseWanted;
        }

        public void setPhaseWanted(boolean wanted) {
            this.phaseWanted = wanted;
        }

        /** 翻转相位意图，返回翻转后的值。 */
        public boolean togglePhaseWanted() {
            this.phaseWanted = !this.phaseWanted;
            return this.phaseWanted;
        }

        /** 服务端权威的「此刻是否处于相位状态」。 */
        public boolean phaseEngaged() {
            return this.phaseEngaged;
        }

        public void setPhaseEngaged(boolean engaged) {
            this.phaseEngaged = engaged;
        }

        /** 只连接同一门对上连续两 tick 的采样。换门、换维度或模块停用后从当前位置重新开始。 */
        @Nullable
        public Vec3 samplePortalPosition(VoidPortalPair pair, Vec3 position, long tick) {
            Vec3 previous = sampledPair == pair && tick == sampleTick + 1 ? lastPortalPosition : null;
            sampledPair = pair;
            lastPortalPosition = position;
            sampleTick = tick;
            return previous;
        }

        /** 上次穿门的时刻，-1 表示从未触发。 */
        public long lastPortalTriggerTick() {
            return this.lastPortalTriggerTick;
        }

        public void markPortalTriggered(long gameTime) {
            this.lastPortalTriggerTick = gameTime;
        }

        /** 清空一切「玩家侧」状态：模块生效集、相位意图复位、相位退出、穿门冷却。 */
        public void reset() {
            this.activeModules.clear();
            // 意图复位成默认值 true：玩家退出再进来时，模块还在就该自动可用，
            // 而不是带着上一次会话里关掉的状态回来（那属于「隐形持久化」，很难排查）。
            this.phaseWanted = true;
            this.phaseEngaged = false;
            this.lastPortalTriggerTick = -1L;
            this.sampledPair = null;
            this.lastPortalPosition = null;
            this.sampleTick = Long.MIN_VALUE;
        }

        @Override
        public String toString() {
            return "PlayerState{" + this.playerId + ", active=" + this.activeModules
                    + ", phaseWanted=" + this.phaseWanted + ", phaseEngaged=" + this.phaseEngaged + "}";
        }
    }

    /**
     * 取（必要时创建）玩家状态。
     *
     * <p>只接受非空的 {@link Player}；调用点都在服务端事件里，顺手拿 UUID。</p>
     */
    public static PlayerState of(Player player) {
        if (player == null) {
            throw new IllegalArgumentException("player 不能为 null");
        }
        return of(player.getUUID());
    }

    public static PlayerState of(UUID playerId) {
        if (playerId == null) {
            throw new IllegalArgumentException("playerId 不能为 null");
        }
        return STATES.computeIfAbsent(playerId, PlayerState::new);
    }

    /** 只读探测：没有状态时返回 {@code null}（不要在只读路径上顺手创建）。 */
    @Nullable
    public static PlayerState peek(@Nullable UUID playerId) {
        return playerId == null ? null : STATES.get(playerId);
    }

    /**
     * 忘记某个玩家的全部运行时状态。
     *
     * <p>断线、死亡重生、换维度、服务器停止都走这里。返回被丢弃的状态，
     * 调用方可以拿它做「需要额外清理什么」的判断（例如相位还在，就得先关掉碰撞）。</p>
     */
    @Nullable
    public static PlayerState forget(@Nullable UUID playerId) {
        return playerId == null ? null : STATES.remove(playerId);
    }

    /** 服务器停止时整体清空（跨世界的运行时状态没有意义）。 */
    public static void clearAll() {
        STATES.clear();
    }

    /** 当前记录的玩家数（诊断/测试用）。 */
    public static int trackedPlayers() {
        return STATES.size();
    }
}
