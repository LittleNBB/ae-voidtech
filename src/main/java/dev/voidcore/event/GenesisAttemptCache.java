package dev.voidcore.event;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 创生尝试的同玩家冷却缓存（纯 JDK，零 Minecraft 依赖，便于直接行为测试）。
 *
 * <p>只保存“玩家 UUID → 上一次通过冷却检查的 gameTime”。冷却窗口内被拒绝的点击
 * 不覆盖时间戳，因此不会延长冷却；超过容量阈值时沿用原来的整体清空策略。</p>
 *
 * <p>生命周期：本类不持有服务器或世界引用，必须由事件入口在服务器停止时调用
 * {@link #clear()}；否则同一个 JVM 的下一次服务器会话会沿用上一世界的 gameTime。</p>
 */
final class GenesisAttemptCache {
    private final long cooldownTicks;
    private final int maxTrackedPlayers;
    private final Map<UUID, Long> lastAttempt = new HashMap<>();

    GenesisAttemptCache(long cooldownTicks, int maxTrackedPlayers) {
        this.cooldownTicks = cooldownTicks;
        this.maxTrackedPlayers = maxTrackedPlayers;
    }

    /**
     * 记录一次创生尝试前先检查同玩家冷却。
     *
     * @return true 表示允许本次判定并已记录时间戳；false 表示仍在同玩家冷却窗口内
     */
    boolean tryBegin(UUID playerId, long gameTime) {
        if (lastAttempt.size() > maxTrackedPlayers) {
            lastAttempt.clear();
        }
        Long last = lastAttempt.get(playerId);
        if (last != null && gameTime - last < cooldownTicks) {
            return false;
        }
        lastAttempt.put(playerId, gameTime);
        return true;
    }

    /** 清空全部尝试时间戳；重复调用无副作用。 */
    void clear() {
        lastAttempt.clear();
    }
}
