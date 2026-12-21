package dev.voidcore.upgrade.server;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import dev.voidcore.upgrade.UpgradeNode;
import dev.voidcore.upgrade.UpgradeTreeSnapshot;
import dev.voidcore.upgrade.UpgradeTreeValidator;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 购买请求服务端用例的边界行为测试（纯 JDK + JUnit）。
 *
 * <p>这里只使用无成本的节点，不构造 MC 类型，也不假装验证真实的支付、等级写入或菜单绑定；
 * 后者由核心/菜单编译与游戏内验证负责。</p>
 */
class UpgradePurchaseUseCaseTest {

    private static UpgradeNode node(String id, boolean enabled) {
        return new UpgradeNode(id, 0,
                UpgradeNode.Kind.ROOT, UpgradeNode.Role.ROOT,
                UpgradeNode.Pacing.MILESTONE,
                List.of(), List.of(), List.of(), List.of(), List.of(),
                enabled, null, null, "test", "builtin", List.of(), (String) null);
    }

    private static UpgradeTreeSnapshot snapshot(UpgradeNode... nodes) {
        List<UpgradeNode> definitions = List.of(nodes);
        UpgradeTreeValidator.Result result = UpgradeTreeValidator.validate(definitions);
        return UpgradeTreeSnapshot.from(definitions, result);
    }

    @Test
    @DisplayName("准入通过后按服务端节点 id 调用既有购买用例，并原样转发期望等级")
    void delegatesNormalizedNodeAndExpectedLevel() {
        UpgradeTreeSnapshot snap = snapshot(node("bandwidth", true));
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> nodeId = new AtomicReference<>();
        AtomicReference<Integer> expectedLevel = new AtomicReference<>();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                snap, snap.generation(), "voidcore:bandwidth", 3, () -> (id, level) -> {
                    calls.incrementAndGet();
                    nodeId.set(id);
                    expectedLevel.set(level);
                    return true;
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.PURCHASED, outcome);
        assertEquals(1, calls.get());
        assertEquals("bandwidth", nodeId.get());
        assertEquals(3, expectedLevel.get());
    }

    @Test
    @DisplayName("核心拒绝购买时保留拒绝结果，不把核心失败当成购买成功")
    void propagatesPurchaseRefusal() {
        UpgradeTreeSnapshot snap = snapshot(node("bandwidth", true));
        AtomicInteger calls = new AtomicInteger();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                snap, snap.generation(), "bandwidth", 0, () -> (id, level) -> {
                    calls.incrementAndGet();
                    return false;
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.REFUSED, outcome);
        assertEquals(1, calls.get());
    }

    @Test
    @DisplayName("无服务端快照时拒绝，不反查核心也不调用购买")
    void missingSnapshotStopsBeforeAuthorization() {
        AtomicInteger lookups = new AtomicInteger();
        AtomicInteger purchases = new AtomicInteger();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                null, 0, "bandwidth", 0, () -> {
                    lookups.incrementAndGet();
                    return (id, level) -> {
                        purchases.incrementAndGet();
                        return true;
                    };
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.UNAVAILABLE, outcome);
        assertEquals(0, lookups.get());
        assertEquals(0, purchases.get());
    }

    @Test
    @DisplayName("过期 generation 先于节点存在性拒绝，不反查核心或购买")
    void staleGenerationStopsBeforeLookupAndAuthorization() {
        UpgradeTreeSnapshot snap = snapshot(node("bandwidth", true));
        AtomicInteger lookups = new AtomicInteger();
        AtomicInteger purchases = new AtomicInteger();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                snap, snap.generation() + 1, "missing_node", 0, () -> {
                    lookups.incrementAndGet();
                    return (id, level) -> {
                        purchases.incrementAndGet();
                        return true;
                    };
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.STALE_GENERATION, outcome);
        assertEquals(0, lookups.get());
        assertEquals(0, purchases.get());
    }

    @Test
    @DisplayName("当前快照没有请求节点时拒绝，不反查核心或购买")
    void unknownNodeStopsBeforeAuthorization() {
        UpgradeTreeSnapshot snap = snapshot(node("bandwidth", true));
        AtomicInteger lookups = new AtomicInteger();
        AtomicInteger purchases = new AtomicInteger();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                snap, snap.generation(), "missing_node", 0, () -> {
                    lookups.incrementAndGet();
                    return (id, level) -> {
                        purchases.incrementAndGet();
                        return true;
                    };
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.NODE_NOT_FOUND, outcome);
        assertEquals(0, lookups.get());
        assertEquals(0, purchases.get());
    }

    @Test
    @DisplayName("节点被禁用时拒绝，不反查核心或购买")
    void disabledNodeStopsBeforeAuthorization() {
        UpgradeTreeSnapshot snap = snapshot(node("disabled_node", false));
        AtomicInteger lookups = new AtomicInteger();
        AtomicInteger purchases = new AtomicInteger();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                snap, snap.generation(), "voidcore:disabled_node", 0, () -> {
                    lookups.incrementAndGet();
                    return (id, level) -> {
                        purchases.incrementAndGet();
                        return true;
                    };
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.NODE_DISABLED, outcome);
        assertEquals(0, lookups.get());
        assertEquals(0, purchases.get());
    }

    @Test
    @DisplayName("菜单授权未给出目标时拒绝，不尝试购买")
    void missingAuthorizedTargetIsRejected() {
        UpgradeTreeSnapshot snap = snapshot(node("bandwidth", true));
        AtomicInteger lookups = new AtomicInteger();

        UpgradePurchaseUseCase.Outcome outcome = UpgradePurchaseUseCase.execute(
                snap, snap.generation(), "bandwidth", 0, () -> {
                    lookups.incrementAndGet();
                    return null;
                });

        assertEquals(UpgradePurchaseUseCase.Outcome.NO_AUTHORIZED_CORE, outcome);
        assertEquals(1, lookups.get());
    }

}
