package dev.voidcore.event;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 创生尝试运行态缓存的直接行为回归（纯 JDK）。 */
class GenesisAttemptCacheTest {
    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    @DisplayName("同会话同玩家在冷却窗口内去重，窗口结束后放行")
    void sameSessionCooldown() {
        GenesisAttemptCache cache = new GenesisAttemptCache(5L, 512);
        assertTrue(cache.tryBegin(PLAYER, 100L));
        assertFalse(cache.tryBegin(PLAYER, 101L));
        assertFalse(cache.tryBegin(PLAYER, 104L));
        assertTrue(cache.tryBegin(PLAYER, 105L));
        assertFalse(cache.tryBegin(PLAYER, 106L));
        assertTrue(cache.tryBegin(OTHER_PLAYER, 106L), "不同玩家不共享冷却");
    }

    @Test
    @DisplayName("不同世界或服务器会话清空后不会沿用旧 gameTime 冷却")
    void differentSessionsAreIsolated() {
        GenesisAttemptCache cache = new GenesisAttemptCache(5L, 512);
        assertTrue(cache.tryBegin(PLAYER, 1000L));
        assertFalse(cache.tryBegin(PLAYER, 1004L), "旧会话内仍去重");

        cache.clear(); // 世界/服务器停止时的清理边界
        assertTrue(cache.tryBegin(PLAYER, 0L), "新世界 gameTime 回退到 0 也不得被旧时间戳挡住");
        assertFalse(cache.tryBegin(PLAYER, 4L));
        assertTrue(cache.tryBegin(PLAYER, 5L));
    }

    @Test
    @DisplayName("重复关闭幂等且不改变已记录的同会话冷却")
    void repeatedClearIsIdempotent() {
        GenesisAttemptCache cache = new GenesisAttemptCache(5L, 512);
        assertTrue(cache.tryBegin(PLAYER, 100L));
        cache.clear();
        cache.clear();
        cache.clear();
        assertTrue(cache.tryBegin(PLAYER, 100L));
        cache.clear();
        assertTrue(cache.tryBegin(PLAYER, 100L));
    }

    @Test
    @DisplayName("超过容量阈值时整体清空，保留原策略")
    void capacityOverflowStillClears() {
        GenesisAttemptCache cache = new GenesisAttemptCache(5L, 2);
        assertTrue(cache.tryBegin(UUID.randomUUID(), 10L));
        assertTrue(cache.tryBegin(UUID.randomUUID(), 10L));
        assertTrue(cache.tryBegin(UUID.randomUUID(), 10L));
        assertTrue(cache.tryBegin(PLAYER, 0L), "整体清空后旧玩家也可重新记录");
        assertFalse(cache.tryBegin(PLAYER, 1L));
    }
}
