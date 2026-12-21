package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voidcore.armor.VoidArmorModule;
import dev.voidcore.armor.portal.VoidPortalPair;
import dev.voidcore.armor.portal.VoidPortalService;
import dev.voidcore.armor.portal.VoidPortalTraversalState;
import dev.voidcore.armor.state.VoidArmorRuntime;
import dev.voidcore.logic.VoidPortalRules;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 直接针对真实生产 {@link VoidPortalService} 的传送门运行态生命周期行为测试。
 *
 * <p>测试只验证纯内存运行态：真实 {@link VoidPortalPair} 实例、真实
 * {@link Vec3} 临时锚点、真实 {@link ResourceLocation} 维度，以及迁移后的真实
 * {@link VoidPortalTraversalState}。反射只用于私有静态 {@code LIVE} / {@code ANCHORS} /
 * {@code TRAVERSAL} 的播种、检查与测试间隔离清理；不替换、不重实现任何生产方法。</p>
 *
 * <p>测试 JVM 不启动游戏、不接触真实存档；{@code server} 参数传 {@code null}，
 * 因此不经过 {@code VoidPortalSavedData} 的存档读写路径。</p>
 */
class VoidPortalServiceLifecycleTest {

    private static final UUID OWNER_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID OWNER_B = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ABSENT = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final ResourceLocation OVERWORLD = ResourceLocation.parse("minecraft:overworld");

    private static final Field LIVE = privateField("LIVE");
    private static final Field ANCHORS = privateField("ANCHORS");
    private static final Field TRAVERSAL = privateField("TRAVERSAL");

    private static Field privateField(String name) {
        try {
            Field field = VoidPortalService.class.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException("生产字段缺失: " + name, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, VoidPortalPair> live() {
        try {
            return (Map<UUID, VoidPortalPair>) LIVE.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, List<Vec3>> anchors() {
        try {
            return (Map<UUID, List<Vec3>>) ANCHORS.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, VoidPortalTraversalState> traversal() {
        try {
            return (Map<UUID, VoidPortalTraversalState>) TRAVERSAL.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static VoidPortalTraversalState seedTraversal(UUID owner) {
        VoidPortalTraversalState state = new VoidPortalTraversalState();
        traversal().put(owner, state);
        return state;
    }

    private static void clearStaticState() {
        live().clear();
        anchors().clear();
        traversal().clear();
        VoidArmorRuntime.clearAll();
    }

    @BeforeEach
    void clearStaticStateBeforeTest() {
        clearStaticState();
    }

    @AfterEach
    void clearStaticStateAfterTest() {
        clearStaticState();
    }

    private static List<Vec3> anchorPoints(double... xyz) {
        if (xyz.length % 3 != 0) {
            throw new IllegalArgumentException("坐标必须按 x,y,z 成组提供");
        }
        List<Vec3> points = new ArrayList<>();
        for (int i = 0; i < xyz.length; i += 3) {
            points.add(new Vec3(xyz[i], xyz[i + 1], xyz[i + 2]));
        }
        return points;
    }

    private static VoidPortalPair pair(UUID owner, boolean fixed) {
        VoidPortalPair.Side a = new VoidPortalPair.Side(0.0D, 64.0D, 0.0D, 0.0F);
        VoidPortalPair.Side b = new VoidPortalPair.Side(10.0D, 64.0D, 10.0D, 180.0F);
        return new VoidPortalPair(owner, OVERWORLD, a, b, 0L, fixed);
    }

    // =========================================================================
    // 锚点 / 门对 / 服务器清空生命周期（既有行为）
    // =========================================================================

    @Test
    @DisplayName("clearAnchorsFor(A) 只移除 A 的临时锚点，保留其他玩家锚点、运行期门对与遍历状态")
    void clearAnchorsForRemovesOnlyTargetOwner() {
        List<Vec3> anchorsA = anchorPoints(1.0D, 64.0D, 1.0D, 2.0D, 64.0D, 2.0D);
        List<Vec3> anchorsB = anchorPoints(3.0D, 64.0D, 3.0D);
        anchors().put(OWNER_A, anchorsA);
        anchors().put(OWNER_B, anchorsB);
        VoidPortalPair pairA = pair(OWNER_A, false);
        live().put(OWNER_A, pairA);
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        VoidPortalTraversalState traversalB = seedTraversal(OWNER_B);
        traversalA.markPortalTriggered(50L);
        traversalB.markPortalTriggered(60L);

        VoidPortalService.clearAnchorsFor(OWNER_A);

        assertFalse(anchors().containsKey(OWNER_A), "A 的临时锚点应被移除");
        assertEquals(1, anchors().size(), "仅 A 的锚点被移除");
        assertSame(anchorsB, anchors().get(OWNER_B), "B 的锚点列表应原样保留");
        assertEquals(anchorPoints(3.0D, 64.0D, 3.0D), anchors().get(OWNER_B),
                "B 的锚点内容不应被修改");
        assertSame(pairA, VoidPortalService.pairOf(OWNER_A), "clearAnchorsFor 不应触碰 LIVE 门对");
        assertEquals(1, VoidPortalService.liveCount(), "LIVE 计数不应变化");
        assertSame(traversalA, traversal().get(OWNER_A), "clearAnchorsFor 不应触碰 A 的遍历状态");
        assertSame(traversalB, traversal().get(OWNER_B), "clearAnchorsFor 不应触碰 B 的遍历状态");
        assertEquals(50L, traversalA.lastPortalTriggerTick(), "A 的冷却应原样保留");
        assertEquals(60L, traversalB.lastPortalTriggerTick(), "B 的冷却应原样保留");
    }

    @Test
    @DisplayName("clearAnchorsFor(A) 重复调用安全且无副作用")
    void clearAnchorsForRepeatedCallsAreSafe() {
        List<Vec3> anchorsB = anchorPoints(4.0D, 64.0D, 4.0D);
        anchors().put(OWNER_A, anchorPoints(1.0D, 64.0D, 1.0D));
        anchors().put(OWNER_B, anchorsB);

        VoidPortalService.clearAnchorsFor(OWNER_A);
        VoidPortalService.clearAnchorsFor(OWNER_A);
        VoidPortalService.clearAnchorsFor(OWNER_A);

        assertFalse(anchors().containsKey(OWNER_A), "A 的锚点应保持已清除状态");
        assertEquals(1, anchors().size(), "重复清除不应影响其他玩家");
        assertSame(anchorsB, anchors().get(OWNER_B), "B 的锚点应保持不变");
    }

    @Test
    @DisplayName("clearAnchorsFor(null) 与不存在的 owner 均为无副作用调用")
    void clearAnchorsForNullOrAbsentOwnerIsNoOp() {
        List<Vec3> anchorsB = anchorPoints(5.0D, 64.0D, 5.0D);
        anchors().put(OWNER_B, anchorsB);

        VoidPortalService.clearAnchorsFor(null);
        VoidPortalService.clearAnchorsFor(ABSENT);

        assertEquals(1, anchors().size(), "无效应调用不得改变 ANCHORS");
        assertSame(anchorsB, anchors().get(OWNER_B), "B 的锚点应保持不变");
        assertTrue(anchors().containsKey(OWNER_B), "B 的锚点键应保留");
    }

    @Test
    @DisplayName("clearRuntime() 同时清空 LIVE、ANCHORS 与每玩家遍历状态")
    void clearRuntimeClearsLiveAnchorsAndTraversalTogether() {
        VoidPortalPair pairA = pair(OWNER_A, true);
        VoidPortalPair pairB = pair(OWNER_B, false);
        live().put(OWNER_A, pairA);
        live().put(OWNER_B, pairB);
        anchors().put(OWNER_A, anchorPoints(1.0D, 64.0D, 1.0D));
        anchors().put(OWNER_B, anchorPoints(2.0D, 64.0D, 2.0D));
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        VoidPortalTraversalState traversalB = seedTraversal(OWNER_B);
        traversalA.markPortalTriggered(100L);
        traversalB.markPortalTriggered(200L);
        assertEquals(2, VoidPortalService.liveCount(), "播种后 liveCount 应为 2");
        assertEquals(2, anchors().size(), "播种后 ANCHORS 应为 2 个 owner");
        assertEquals(2, traversal().size(), "播种后 TRAVERSAL 应为 2 个 owner");

        VoidPortalService.clearRuntime();

        assertTrue(live().isEmpty(), "LIVE 应被清空");
        assertTrue(anchors().isEmpty(), "ANCHORS 应被清空");
        assertTrue(traversal().isEmpty(), "TRAVERSAL 应被清空");
        assertEquals(0, VoidPortalService.liveCount(), "liveCount 应为 0");
        assertNull(VoidPortalService.pairOf(OWNER_A), "固定门对运行期镜像应被清空");
        assertNull(VoidPortalService.pairOf(OWNER_B), "临时门对运行期镜像应被清空");
    }

    @Test
    @DisplayName("clearRuntime() 清空幂等：对已清空状态重复调用仍安全")
    void clearRuntimeIsIdempotent() {
        live().put(OWNER_A, pair(OWNER_A, true));
        anchors().put(OWNER_A, anchorPoints(6.0D, 64.0D, 6.0D));
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        traversalA.markPortalTriggered(80L);

        VoidPortalService.clearRuntime();
        assertTrue(live().isEmpty(), "首次清空后 LIVE 应为空");
        assertTrue(anchors().isEmpty(), "首次清空后 ANCHORS 应为空");
        assertTrue(traversal().isEmpty(), "首次清空后 TRAVERSAL 应为空");

        VoidPortalService.clearRuntime();

        assertTrue(live().isEmpty(), "重复清空后 LIVE 仍应为空");
        assertTrue(anchors().isEmpty(), "重复清空后 ANCHORS 仍应为空");
        assertTrue(traversal().isEmpty(), "重复清空后 TRAVERSAL 仍应为空");
        assertEquals(0, VoidPortalService.liveCount(), "重复清空后 liveCount 仍应为 0");
    }

    @Test
    @DisplayName("reloadFromSave 重建固定门对镜像时，玩家遍历状态从初值开始")
    void reloadFromSaveStartsTraversalStateFromInitialValues() {
        live().put(OWNER_A, pair(OWNER_A, true));
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        traversalA.markPortalTriggered(100L);

        VoidPortalService.reloadFromSave(null);

        assertTrue(live().isEmpty(), "null server 时 live 镜像被清空且无存档可载入");
        assertTrue(traversal().isEmpty(), "重启后玩家遍历状态应从初值开始（不保留旧冷却）");
    }

    @Test
    @DisplayName("removeTransientFor 保护固定门对：返回 null 且门对与锚点原样保留")
    void removeTransientForProtectsFixedPair() {
        VoidPortalPair fixed = pair(OWNER_A, true);
        List<Vec3> anchorsA = anchorPoints(7.0D, 64.0D, 7.0D);
        live().put(OWNER_A, fixed);
        anchors().put(OWNER_A, anchorsA);
        assertEquals(1, VoidPortalService.liveCount(), "播种后 liveCount 应为 1");

        VoidPortalPair removed = VoidPortalService.removeTransientFor(OWNER_A, null);

        assertNull(removed, "固定门对不得被 removeTransientFor 移除");
        assertSame(fixed, VoidPortalService.pairOf(OWNER_A), "固定门对实例应仍在 LIVE");
        assertEquals(1, VoidPortalService.liveCount(), "固定门对被保护时 liveCount 不变");
        assertSame(anchorsA, anchors().get(OWNER_A), "固定门对被保护时其 owner 锚点不被移除");
    }

    @Test
    @DisplayName("removeTransientFor 移除临时门对并返回原对，同时按既有规则清理该 owner 锚点")
    void removeTransientForRemovesUnfixedPair() {
        VoidPortalPair transientPair = pair(OWNER_B, false);
        List<Vec3> anchorsA = anchorPoints(8.0D, 64.0D, 8.0D);
        live().put(OWNER_B, transientPair);
        anchors().put(OWNER_B, anchorPoints(9.0D, 64.0D, 9.0D));
        anchors().put(OWNER_A, anchorsA);
        assertEquals(1, VoidPortalService.liveCount(), "播种后 liveCount 应为 1");

        VoidPortalPair removed = VoidPortalService.removeTransientFor(OWNER_B, null);

        assertNotNull(removed, "临时门对应被移除并返回");
        assertSame(transientPair, removed, "返回值应是原门对实例");
        assertNull(VoidPortalService.pairOf(OWNER_B), "移除后 pairOf 应为 null");
        assertEquals(0, VoidPortalService.liveCount(), "移除后 liveCount 应为 0");
        assertFalse(anchors().containsKey(OWNER_B), "既有 removeFor 规则应清理被移除 owner 的锚点");
        assertSame(anchorsA, anchors().get(OWNER_A), "其他玩家锚点应原样保留");
    }

    @Test
    @DisplayName("removeTransientFor(null, null) 与不存在的 owner 均安全且不改变运行态")
    void removeTransientForNullOrAbsentOwnerIsSafe() {
        VoidPortalPair fixed = pair(OWNER_A, true);
        List<Vec3> anchorsA = anchorPoints(10.0D, 64.0D, 10.0D);
        live().put(OWNER_A, fixed);
        anchors().put(OWNER_A, anchorsA);

        assertNull(VoidPortalService.removeTransientFor(null, null), "null owner 应返回 null");
        assertEquals(1, VoidPortalService.liveCount(), "null owner 调用不得改变 LIVE");
        assertSame(fixed, VoidPortalService.pairOf(OWNER_A), "null owner 调用不得改变固定门对");
        assertSame(anchorsA, anchors().get(OWNER_A), "null owner 调用不得改变 ANCHORS");

        assertNull(VoidPortalService.removeTransientFor(ABSENT, null), "不存在的 owner 应返回 null");
        assertEquals(1, VoidPortalService.liveCount(), "不存在的 owner 调用不得改变 LIVE");
        assertSame(fixed, VoidPortalService.pairOf(OWNER_A), "不存在的 owner 调用不得改变固定门对");
        assertSame(anchorsA, anchors().get(OWNER_A), "不存在的 owner 调用不得改变 ANCHORS");
    }

    // =========================================================================
    // 遍历状态：按 UUID 隔离、生命周期清理与冷却保留
    // =========================================================================

    @Test
    @DisplayName("clearTraversalFor(A) 只清除 A 的遍历状态，保留 B 的采样与冷却以及门对/锚点")
    void clearTraversalForRemovesOnlyTargetOwnerAndKeepsOtherCooldown() {
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        traversalA.markPortalTriggered(100L);
        VoidPortalTraversalState traversalB = seedTraversal(OWNER_B);
        traversalB.markPortalTriggered(150L);
        VoidPortalPair pairA = pair(OWNER_A, true);
        VoidPortalPair pairB = pair(OWNER_B, false);
        live().put(OWNER_A, pairA);
        live().put(OWNER_B, pairB);
        anchors().put(OWNER_A, anchorPoints(11.0D, 64.0D, 11.0D));
        anchors().put(OWNER_B, anchorPoints(12.0D, 64.0D, 12.0D));

        VoidPortalService.clearTraversalFor(OWNER_A);

        assertFalse(traversal().containsKey(OWNER_A), "A 的遍历状态应被移除");
        assertEquals(1, traversal().size(), "仅 A 的遍历状态被移除");
        assertSame(traversalB, traversal().get(OWNER_B), "B 的遍历状态应原样保留");
        assertEquals(150L, traversalB.lastPortalTriggerTick(), "B 的冷却起点不应被修改");
        long readyAtB = 150L + VoidPortalRules.REENTRY_COOLDOWN_TICKS;
        assertFalse(traversalB.canTriggerAgain(readyAtB - 1L), "B 在自身冷却边界前仍不可触发");
        assertTrue(traversalB.canTriggerAgain(readyAtB), "B 在自身冷却边界后仍可触发");
        assertSame(pairA, VoidPortalService.pairOf(OWNER_A), "clearTraversalFor 不应触碰 A 的门对");
        assertSame(pairB, VoidPortalService.pairOf(OWNER_B), "clearTraversalFor 不应触碰 B 的门对");
        assertEquals(2, anchors().size(), "clearTraversalFor 不应触碰 ANCHORS");
    }

    @Test
    @DisplayName("不同 UUID 的采样与冷却状态相互隔离")
    void traversalStatesAreIsolatedPerPlayerUuid() {
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        VoidPortalTraversalState traversalB = seedTraversal(OWNER_B);
        VoidPortalPair pairA = pair(OWNER_A, false);
        VoidPortalPair pairB = pair(OWNER_B, false);
        Vec3 a0 = new Vec3(0.0D, 64.0D, 0.0D);
        Vec3 a1 = new Vec3(0.5D, 64.0D, 0.0D);
        Vec3 b0 = new Vec3(20.0D, 64.0D, 20.0D);
        Vec3 b1 = new Vec3(20.5D, 64.0D, 20.0D);

        assertNull(traversalA.samplePortalPosition(pairA, a0, 10L), "A 首次采样无上一位置");
        assertNull(traversalB.samplePortalPosition(pairB, b0, 10L), "B 首次采样无上一位置");
        assertEquals(a0, traversalA.samplePortalPosition(pairA, a1, 11L), "A 连续采样应延续");
        assertEquals(b0, traversalB.samplePortalPosition(pairB, b1, 11L), "B 连续采样应延续");

        traversalA.markPortalTriggered(11L);
        assertFalse(traversalA.canTriggerAgain(12L), "A 刚穿门应处于冷却");
        assertTrue(traversalB.canTriggerAgain(12L), "A 的冷却不得影响 B");
        assertEquals(-1L, traversalB.lastPortalTriggerTick(), "B 冷却起点仍为未触发初值");
    }

    @Test
    @DisplayName("clearTraversalFor(A) 重复调用安全且不影响其他 UUID")
    void clearTraversalForRepeatedCallsAreSafe() {
        VoidPortalTraversalState traversalA = seedTraversal(OWNER_A);
        traversalA.markPortalTriggered(10L);
        VoidPortalTraversalState traversalB = seedTraversal(OWNER_B);
        traversalB.markPortalTriggered(20L);

        VoidPortalService.clearTraversalFor(OWNER_A);
        VoidPortalService.clearTraversalFor(OWNER_A);
        VoidPortalService.clearTraversalFor(OWNER_A);

        assertFalse(traversal().containsKey(OWNER_A), "A 的遍历状态应保持已清除状态");
        assertEquals(1, traversal().size(), "重复清除不应影响其他玩家");
        assertSame(traversalB, traversal().get(OWNER_B), "B 的遍历状态应保持不变");
        assertEquals(20L, traversalB.lastPortalTriggerTick(), "B 的冷却起点应保持不变");
    }

    @Test
    @DisplayName("clearTraversalFor(null) 与不存在的 owner 均为无副作用调用")
    void clearTraversalForNullOrAbsentOwnerIsNoOp() {
        VoidPortalTraversalState traversalB = seedTraversal(OWNER_B);
        traversalB.markPortalTriggered(30L);

        VoidPortalService.clearTraversalFor(null);
        VoidPortalService.clearTraversalFor(ABSENT);

        assertEquals(1, traversal().size(), "无效应调用不得改变 TRAVERSAL");
        assertSame(traversalB, traversal().get(OWNER_B), "B 的遍历状态应保持不变");
        assertEquals(30L, traversalB.lastPortalTriggerTick(), "B 的冷却起点应保持不变");
    }

    @Test
    @DisplayName("移除或重建门对不得提前清除仍在计时的玩家冷却与遍历状态")
    void removingOrRebuildingPairDoesNotClearTraversalCooldown() {
        VoidPortalTraversalState traversal = seedTraversal(OWNER_A);
        traversal.markPortalTriggered(200L);
        VoidPortalPair transientPair = pair(OWNER_A, false);
        live().put(OWNER_A, transientPair);

        VoidPortalPair removed = VoidPortalService.removeTransientFor(OWNER_A, null);

        assertSame(transientPair, removed, "临时门对应被移除");
        assertSame(traversal, traversal().get(OWNER_A), "移除门对不得清除遍历状态实例");
        assertEquals(200L, traversal.lastPortalTriggerTick(), "移除门对不得改写冷却起点");
        long readyAt = 200L + VoidPortalRules.REENTRY_COOLDOWN_TICKS;
        assertFalse(traversal.canTriggerAgain(readyAt - 1L), "移除门对后冷却边界前仍不可触发");
        assertTrue(traversal.canTriggerAgain(readyAt), "移除门对不应延长冷却");

        VoidPortalPair rebuilt = pair(OWNER_A, true);
        live().put(OWNER_A, rebuilt);
        assertSame(rebuilt, VoidPortalService.removeFor(OWNER_A, null), "重建后的门对应被 removeFor 移除");
        assertSame(traversal, traversal().get(OWNER_A), "removeFor 不得清除遍历状态实例");
        assertEquals(200L, traversal.lastPortalTriggerTick(), "重建并移除门对不得改写冷却起点");
        assertFalse(traversal.canTriggerAgain(readyAt - 1L), "重建并移除门对后仍不能提前再触发");
    }

    // =========================================================================
    // 遍历状态：连续采样、中断与冷却边界
    // =========================================================================

    @Test
    @DisplayName("同一门对连续两 tick 才返回上一采样位置，后续连续采样持续推进")
    void samplingRequiresSamePairOnConsecutiveTicks() {
        VoidPortalTraversalState state = new VoidPortalTraversalState();
        VoidPortalPair pair = pair(OWNER_A, false);
        Vec3 p0 = new Vec3(0.0D, 64.0D, 0.0D);
        Vec3 p1 = new Vec3(0.5D, 64.0D, 0.0D);
        Vec3 p2 = new Vec3(1.0D, 64.0D, 0.0D);

        assertNull(state.samplePortalPosition(pair, p0, 100L), "首次采样没有上一 tick 位置");
        assertEquals(p0, state.samplePortalPosition(pair, p1, 101L),
                "同一门对连续两 tick 应返回上一 tick 位置");
        assertEquals(p1, state.samplePortalPosition(pair, p2, 102L),
                "后续连续采样应返回紧邻上一 tick 位置");
    }

    @Test
    @DisplayName("换门对对象（即使值相等）必须重新开始连续采样")
    void changingPairObjectRestartsSampling() {
        VoidPortalTraversalState state = new VoidPortalTraversalState();
        VoidPortalPair first = pair(OWNER_A, false);
        VoidPortalPair second = pair(OWNER_A, false);
        assertEquals(first, second, "两个门对值对象内容应相等");
        assertNotSame(first, second, "两个门对必须不是同一对象实例");
        Vec3 p0 = new Vec3(0.0D, 64.0D, 0.0D);
        Vec3 p1 = new Vec3(0.5D, 64.0D, 0.0D);
        Vec3 p2 = new Vec3(1.0D, 64.0D, 0.0D);

        assertNull(state.samplePortalPosition(first, p0, 10L), "首次采样无上一位置");
        assertEquals(p0, state.samplePortalPosition(first, p1, 11L), "同一门对连续采样有效");
        assertNull(state.samplePortalPosition(second, p2, 12L),
                "换门对对象后即使 tick 连续也必须重新开始");
        assertEquals(p2, state.samplePortalPosition(second, p0, 13L),
                "新门对连续两 tick 后才返回上一位置");
        assertNull(state.samplePortalPosition(first, p1, 14L),
                "换回旧门对对象同样必须重新开始");
    }

    @Test
    @DisplayName("中断采样（tick 不连续或回退）后必须重新积累连续两 tick")
    void samplingGapOrClockRollbackRestartsSampling() {
        VoidPortalTraversalState state = new VoidPortalTraversalState();
        VoidPortalPair pair = pair(OWNER_A, false);
        Vec3 p0 = new Vec3(0.0D, 64.0D, 0.0D);
        Vec3 p1 = new Vec3(0.5D, 64.0D, 0.0D);
        Vec3 p2 = new Vec3(1.0D, 64.0D, 0.0D);

        assertNull(state.samplePortalPosition(pair, p0, 50L), "首次采样无上一位置");
        assertNull(state.samplePortalPosition(pair, p1, 52L),
                "tick 间隔 2 构成中断，必须重新开始");
        assertEquals(p1, state.samplePortalPosition(pair, p2, 53L),
                "中断后新的连续两 tick 恢复返回上一位置");
        assertNull(state.samplePortalPosition(pair, p0, 100L), "大跨度中断后重新开始");
        assertNull(state.samplePortalPosition(pair, p1, 99L), "tick 回退不构成连续采样");
        assertEquals(p1, state.samplePortalPosition(pair, p2, 100L),
                "回退后向后连续一 tick 才重新形成采样");
    }

    @Test
    @DisplayName("reset() 清空采样与冷却，重复调用保持初值")
    void resetClearsSamplingAndCooldownRepeatedly() {
        VoidPortalTraversalState state = new VoidPortalTraversalState();
        VoidPortalPair pair = pair(OWNER_A, false);
        Vec3 p0 = new Vec3(0.0D, 64.0D, 0.0D);
        Vec3 p1 = new Vec3(0.5D, 64.0D, 0.0D);
        Vec3 p2 = new Vec3(1.0D, 64.0D, 0.0D);

        assertNull(state.samplePortalPosition(pair, p0, 10L), "首次采样无上一位置");
        state.markPortalTriggered(10L);
        assertEquals(p0, state.samplePortalPosition(pair, p1, 11L), "reset 前采样可延续");
        assertEquals(10L, state.lastPortalTriggerTick(), "reset 前冷却起点应保留");
        assertFalse(state.canTriggerAgain(11L), "reset 前应处于冷却");

        state.reset();

        assertEquals(-1L, state.lastPortalTriggerTick(), "reset 后冷却回到从未触发初值");
        assertTrue(state.canTriggerAgain(11L), "reset 后不再受旧冷却限制");
        assertNull(state.samplePortalPosition(pair, p2, 12L),
                "reset 后即使 tick 连续也必须重新开始采样");
        assertEquals(p2, state.samplePortalPosition(pair, p0, 13L),
                "reset 后重新连续采样可恢复返回上一位置");

        state.reset();
        state.reset();

        assertEquals(-1L, state.lastPortalTriggerTick(), "重复 reset 后冷却仍为初值");
        assertNull(state.samplePortalPosition(pair, p1, 14L), "重复 reset 后采样仍从初值开始");
    }

    @Test
    @DisplayName("冷却边界：从未触发放行，REENTRY_COOLDOWN_TICKS 前禁止、达到边界放行、时钟回退保守禁止")
    void cooldownBoundarySemantics() {
        VoidPortalTraversalState state = new VoidPortalTraversalState();
        assertEquals(-1L, state.lastPortalTriggerTick(), "初始冷却起点应为 -1");
        assertTrue(state.canTriggerAgain(Long.MIN_VALUE), "从未触发时任意时刻均放行");
        assertTrue(state.canTriggerAgain(0L), "从未触发时 0 tick 也放行");

        long triggeredAt = 400L;
        long readyAt = triggeredAt + VoidPortalRules.REENTRY_COOLDOWN_TICKS;
        state.markPortalTriggered(triggeredAt);

        assertEquals(triggeredAt, state.lastPortalTriggerTick(), "markPortalTriggered 应记录时刻");
        assertFalse(state.canTriggerAgain(triggeredAt), "刚触发的同一 tick 仍在冷却");
        assertFalse(state.canTriggerAgain(readyAt - 1L), "冷却边界前一 tick 仍禁止");
        assertTrue(state.canTriggerAgain(readyAt), "恰好达到冷却窗口边界时放行");
        assertTrue(state.canTriggerAgain(readyAt + 1L), "超过冷却窗口后继续放行");
        assertFalse(state.canTriggerAgain(triggeredAt - 1L), "时钟回退按仍在冷却处理");

        long nextTrigger = triggeredAt + 5L;
        state.markPortalTriggered(nextTrigger);
        assertEquals(nextTrigger, state.lastPortalTriggerTick(), "新的穿门应覆盖冷却起点");
        long nextReadyAt = nextTrigger + VoidPortalRules.REENTRY_COOLDOWN_TICKS;
        assertFalse(state.canTriggerAgain(nextReadyAt - 1L), "新冷却边界前仍禁止");
        assertTrue(state.canTriggerAgain(nextReadyAt), "新冷却边界达到后放行");
    }

    // =========================================================================
    // 迁移边界：通用装甲运行态只保留装甲 / 相位职责
    // =========================================================================

    @Test
    @DisplayName("VoidArmorRuntime 不再持有传送门遍历字段/操作，reset 仅复位装甲与相位")
    void armorRuntimeNoLongerOwnsPortalTraversalState() throws Exception {
        Set<String> fieldNames = new HashSet<>();
        for (Field field : VoidArmorRuntime.PlayerState.class.getDeclaredFields()) {
            fieldNames.add(field.getName());
        }
        assertFalse(fieldNames.contains("lastPortalTriggerTick"), "VoidArmorRuntime 不应再持有冷却字段");
        assertFalse(fieldNames.contains("sampledPair"), "VoidArmorRuntime 不应再持有采样门对字段");
        assertFalse(fieldNames.contains("lastPortalPosition"), "VoidArmorRuntime 不应再持有采样位置字段");
        assertFalse(fieldNames.contains("sampleTick"), "VoidArmorRuntime 不应再持有采样 tick 字段");

        Set<String> methodNames = new HashSet<>();
        for (Method method : VoidArmorRuntime.PlayerState.class.getDeclaredMethods()) {
            methodNames.add(method.getName());
        }
        assertFalse(methodNames.contains("samplePortalPosition"), "采样操作应迁出 VoidArmorRuntime");
        assertFalse(methodNames.contains("lastPortalTriggerTick"), "冷却读取应迁出 VoidArmorRuntime");
        assertFalse(methodNames.contains("markPortalTriggered"), "冷却写入应迁出 VoidArmorRuntime");

        VoidArmorRuntime.PlayerState state = VoidArmorRuntime.of(OWNER_A);
        state.replaceActiveModules(EnumSet.of(VoidArmorModule.PHASE));
        state.setPhaseWanted(false);
        state.setPhaseEngaged(true);

        state.reset();

        assertTrue(state.activeModules().isEmpty(), "reset 应清空模块生效集");
        assertTrue(state.phaseWanted(), "reset 应把相位意图复位为默认开启");
        assertFalse(state.phaseEngaged(), "reset 应退出相位");
    }
}
