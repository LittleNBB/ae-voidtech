package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.wand.VoidSlashClientState.WaveList;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link WaveList} 客户端波形列表的纯 JDK 回归。
 *
 * <p>锁住原实现的两条时序：每 tick 先移除已完成波，再按列表顺序推进剩余波；
 * 推进中才完成的波下一次 tick 才被移除。断开/卸载清空也在这里验证。</p>
 */
class VoidSlashClientStateTest {

    @Test
    @DisplayName("按加入顺序保存并可只读读取")
    void wavesKeepInsertionOrder() {
        WaveList<FakeWave> waves = new WaveList<>();
        FakeWave first = new FakeWave("first");
        FakeWave second = new FakeWave("second");
        waves.add(first);
        waves.add(second);

        assertEquals(List.of(first, second), waves.waves());
        assertEquals(2, waves.size());
        assertFalse(waves.isEmpty());
    }

    @Test
    @DisplayName("tick 先淘汰已完成波，再推进剩余波")
    void tickPrunesBeforeAdvancingRemainingWaves() {
        WaveList<FakeWave> waves = new WaveList<>();
        FakeWave finished = new FakeWave("finished");
        FakeWave first = new FakeWave("first");
        FakeWave second = new FakeWave("second");
        finished.finished = true;
        waves.add(finished);
        waves.add(first);
        waves.add(second);

        List<String> advanced = new ArrayList<>();
        waves.tick(wave -> wave.finished, wave -> {
            advanced.add(wave.id);
            wave.finished = true; // 推进中完成：本 tick 不得被后置移除
        });

        assertEquals(List.of("first", "second"), advanced);
        assertEquals(2, waves.size(), "本 tick 推进中完成的波留到下一 tick");
        assertEquals(List.of(first, second), waves.waves());

        waves.tick(wave -> wave.finished, wave -> advanced.add("unexpected"));
        assertTrue(waves.isEmpty());
        assertEquals(List.of("first", "second"), advanced);
    }

    @Test
    @DisplayName("断开/卸载清空列表且重复调用安全")
    void clearIsIdempotent() {
        WaveList<FakeWave> waves = new WaveList<>();
        waves.add(new FakeWave("a"));
        waves.clear();
        waves.clear();
        assertTrue(waves.isEmpty());
        assertEquals(0, waves.size());
        assertTrue(waves.waves().isEmpty());
    }

    private static final class FakeWave {
        private final String id;
        private boolean finished;

        private FakeWave(String id) {
            this.id = id;
        }
    }
}
