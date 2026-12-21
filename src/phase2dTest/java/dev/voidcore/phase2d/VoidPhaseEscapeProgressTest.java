package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.state.VoidArmorRuntime;
import dev.voidcore.logic.VoidPhaseRules;
import java.util.EnumSet;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 {@link VoidArmorRuntime} 的相位脱困续点（{@code phaseEscapeCursor}）生命周期测试。
 *
 * <p>与 {@link VoidPortalServiceLifecycleTest} 相同：只验证纯内存运行态，不启动游戏、
 * 不接触存档；每个用例前后调用 {@link VoidArmorRuntime#clearAll()} 做隔离。</p>
 */
class VoidPhaseEscapeProgressTest {

    private static final UUID OWNER_A = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID OWNER_B = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID ABSENT = UUID.fromString("66666666-6666-6666-6666-666666666666");

    @BeforeEach
    void clearRuntimeBeforeTest() {
        VoidArmorRuntime.clearAll();
    }

    @AfterEach
    void clearRuntimeAfterTest() {
        VoidArmorRuntime.clearAll();
    }

    @Test
    @DisplayName("of(UUID) 创建的 PlayerState 初值：未 engaged、意图开启、游标为 0")
    void initialValuesOfFreshPlayerStates() {
        VoidArmorRuntime.PlayerState a = VoidArmorRuntime.of(OWNER_A);
        VoidArmorRuntime.PlayerState b = VoidArmorRuntime.of(OWNER_B);

        assertNotNull(a);
        assertNotNull(b);
        assertNotSame(a, b, "两个 UUID 应得到两份独立 PlayerState");
        assertSame(a, VoidArmorRuntime.of(OWNER_A), "同一 UUID 应返回同一状态实例");
        assertEquals(OWNER_A, a.playerId());
        assertEquals(OWNER_B, b.playerId());
        assertFalse(a.phaseEngaged(), "新状态默认未进入相位");
        assertFalse(b.phaseEngaged(), "新状态默认未进入相位");
        assertTrue(a.phaseWanted(), "新状态相位意图默认开启");
        assertTrue(b.phaseWanted(), "新状态相位意图默认开启");
        assertEquals(0, a.phaseEscapeCursor(), "新状态脱困游标初值应为 0");
        assertEquals(0, b.phaseEscapeCursor(), "新状态脱困游标初值应为 0");
        assertTrue(a.activeModules().isEmpty(), "新状态生效模块集为空");
        assertTrue(b.activeModules().isEmpty(), "新状态生效模块集为空");
        assertEquals(2, VoidArmorRuntime.trackedPlayers());
    }

    @Test
    @DisplayName("两份 PlayerState 的游标独立推进，互不影响")
    void cursorsProgressIndependently() {
        VoidArmorRuntime.PlayerState a = VoidArmorRuntime.of(OWNER_A);
        VoidArmorRuntime.PlayerState b = VoidArmorRuntime.of(OWNER_B);

        a.setPhaseEscapeCursor(8);
        assertEquals(8, a.phaseEscapeCursor(), "A 的游标应写为 8");
        assertEquals(0, b.phaseEscapeCursor(), "A 写游标不得影响 B");

        b.setPhaseEscapeCursor(96);
        assertEquals(8, a.phaseEscapeCursor(), "B 写游标不得影响 A");
        assertEquals(96, b.phaseEscapeCursor(), "B 的游标应写为 96");

        // 用纯规则步进验证：游标经 PlayerState 往返后能接着下一轮继续。
        int candidateCount = VoidPhaseRules.escapeOffsets().length;
        VoidPhaseRules.EscapeStep aStep = VoidPhaseRules.stepEscapeSearch(
                a.phaseEscapeCursor(), candidateCount, index -> index == 8);
        assertEquals(8, aStep.foundIndex(), "A 从存储游标 8 出发应立即命中 8");
        a.setPhaseEscapeCursor(aStep.nextCursor());
        assertEquals(0, a.phaseEscapeCursor(), "命中后写回 nextCursor 应清零 A 的游标");
        assertEquals(96, b.phaseEscapeCursor(), "A 推进不得改变 B 的游标");

        VoidPhaseRules.EscapeStep bFirst = VoidPhaseRules.stepEscapeSearch(
                b.phaseEscapeCursor(), candidateCount, index -> false);
        b.setPhaseEscapeCursor(bFirst.nextCursor());
        assertEquals(-1, bFirst.foundIndex());
        assertEquals(4, b.phaseEscapeCursor(), "B 全堵一轮后游标应回绕到 4");
        assertEquals(0, a.phaseEscapeCursor(), "B 推进不得改变 A 的游标");
    }

    @Test
    @DisplayName("按 UUID 隔离：peek/of/forget 只作用于目标玩家")
    void playerStatesAreIsolatedByUuid() {
        VoidArmorRuntime.PlayerState a = VoidArmorRuntime.of(OWNER_A);
        VoidArmorRuntime.PlayerState b = VoidArmorRuntime.of(OWNER_B);
        a.setPhaseEngaged(true);
        a.setPhaseEscapeCursor(17);
        b.setPhaseEngaged(false);
        b.setPhaseEscapeCursor(33);

        assertSame(a, VoidArmorRuntime.peek(OWNER_A), "peek(A) 应返回 A 的状态");
        assertSame(b, VoidArmorRuntime.peek(OWNER_B), "peek(B) 应返回 B 的状态");
        assertNull(VoidArmorRuntime.peek(ABSENT), "不存在的 UUID 的 peek 应为 null");
        assertNull(VoidArmorRuntime.peek(null), "null 的 peek 应为 null");

        VoidArmorRuntime.PlayerState removed = VoidArmorRuntime.forget(OWNER_A);

        assertSame(a, removed, "forget(A) 应返回被丢弃的 A 状态");
        assertNull(VoidArmorRuntime.peek(OWNER_A), "forget(A) 后 A 不再被跟踪");
        assertSame(b, VoidArmorRuntime.peek(OWNER_B), "forget(A) 不得移除 B 的状态");
        assertEquals(33, b.phaseEscapeCursor(), "forget(A) 不得改写 B 的游标");
        assertFalse(b.phaseEngaged(), "forget(A) 不得改写 B 的相位状态");
        assertEquals(1, VoidArmorRuntime.trackedPlayers());
    }

    @Test
    @DisplayName("setPhaseEngaged(true/false) 每次调用都清零脱困游标")
    void setPhaseEngagedClearsCursorEveryCall() {
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(OWNER_A);
        state.setPhaseEscapeCursor(8);

        state.setPhaseEngaged(true);
        assertTrue(state.phaseEngaged(), "setPhaseEngaged(true) 应进入相位");
        assertEquals(0, state.phaseEscapeCursor(), "切入相位应清零游标");

        state.setPhaseEscapeCursor(42);
        state.setPhaseEngaged(true);
        assertTrue(state.phaseEngaged(), "重复写入 true 状态保持 engaged");
        assertEquals(0, state.phaseEscapeCursor(), "每次调用 setPhaseEngaged 都应清零游标");

        state.setPhaseEscapeCursor(12);
        state.setPhaseEngaged(false);
        assertFalse(state.phaseEngaged(), "setPhaseEngaged(false) 应退出相位");
        assertEquals(0, state.phaseEscapeCursor(), "退出相位应清零游标");

        state.setPhaseEscapeCursor(5);
        state.setPhaseEngaged(false);
        assertFalse(state.phaseEngaged(), "重复写入 false 状态保持未 engaged");
        assertEquals(0, state.phaseEscapeCursor(), "每次调用 setPhaseEngaged(false) 也应清零游标");
    }

    @Test
    @DisplayName("reset() 复位模块集、意图、相位状态与脱困游标")
    void resetClearsCursorAndOtherPlayerState() {
        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(OWNER_A);
        state.replaceActiveModules(EnumSet.of(VoidArmorModule.PHASE));
        state.setPhaseWanted(false);
        state.setPhaseEngaged(true);
        // setPhaseEngaged 已清零游标，这里再写入以模拟退出搜索中断时的真实进度。
        state.setPhaseEscapeCursor(64);

        state.reset();

        assertTrue(state.activeModules().isEmpty(), "reset 应清空模块生效集");
        assertTrue(state.phaseWanted(), "reset 应把相位意图复位为默认开启");
        assertFalse(state.phaseEngaged(), "reset 应退出相位");
        assertEquals(0, state.phaseEscapeCursor(), "reset 应清零脱困游标");

        state.setPhaseEscapeCursor(27);
        state.reset();
        state.reset();
        assertEquals(0, state.phaseEscapeCursor(), "重复 reset 后游标仍为 0");
    }

    @Test
    @DisplayName("forget 丢弃状态后重建：同一 UUID 得到全新状态且游标清零")
    void forgetThenRebuildStartsFromZero() {
        VoidArmorRuntime.PlayerState original = VoidArmorRuntime.of(OWNER_A);
        original.replaceActiveModules(EnumSet.of(VoidArmorModule.PHASE));
        original.setPhaseWanted(false);
        original.setPhaseEngaged(true);
        original.setPhaseEscapeCursor(40);
        assertEquals(40, original.phaseEscapeCursor(), "forget 前原状态保存了游标");

        VoidArmorRuntime.PlayerState discarded = VoidArmorRuntime.forget(OWNER_A);

        assertSame(original, discarded, "forget 应返回被丢弃的原状态");
        assertNull(VoidArmorRuntime.peek(OWNER_A), "forget 后不应再有该玩家状态");
        assertEquals(0, VoidArmorRuntime.trackedPlayers());

        VoidArmorRuntime.PlayerState rebuilt = VoidArmorRuntime.of(OWNER_A);

        assertNotSame(original, rebuilt, "forget 后重建必须是新实例");
        assertSame(rebuilt, VoidArmorRuntime.of(OWNER_A), "重建后同一 UUID 复用新实例");
        assertFalse(rebuilt.phaseEngaged(), "重建状态不得继承旧 engaged");
        assertTrue(rebuilt.phaseWanted(), "重建状态意图回到默认开启");
        assertTrue(rebuilt.activeModules().isEmpty(), "重建状态不得继承旧模块集");
        assertEquals(0, rebuilt.phaseEscapeCursor(), "重建状态游标必须清零");
    }
}
