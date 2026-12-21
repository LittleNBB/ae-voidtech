package dev.voidcore.phase2d;

import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import dev.voidcore.blockentity.PowerCoreBlockEntity;
import dev.voidcore.upgrade.*;
import dev.voidcore.upgrade.net.QueueCascadeRemoveRequestPayload;
import dev.voidcore.upgrade.net.QueueRemoveRequestPayload;
import dev.voidcore.upgrade.queue.craft.*;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

/** 真实核心与 requester 的显式级联取消夹具。 */
class QueueCascadeRemovalBehaviorTest {
    @BeforeAll static void bootstrap() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(MinecraftTestFixtures.isAe2Present(),
                "需要真实 AE2 运行时，请使用 stage3RealBehaviorTest 专项任务");
        MinecraftTestFixtures.ensureAe2Environment();
    }

    private static Object field(Object instance, String name) throws Exception {
        Field field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(instance);
    }
    private static UpgradeNode node(String id, String... all) {
        return new UpgradeNode(id, 1, UpgradeNode.Kind.SYSTEM, UpgradeNode.Role.BRANCH,
                UpgradeNode.Pacing.MINOR_UNLOCK, List.of(all), List.of(), List.of(), List.of(),
                List.of(), true, 1, null, "", "builtin", List.of(), "throughput");
    }
    @SuppressWarnings("unchecked")
    private static AtomicReference<UpgradeTreeSnapshot> holder() throws Exception {
        Field field = UpgradeTreeHolder.class.getDeclaredField("CURRENT");
        field.setAccessible(true);
        return (AtomicReference<UpgradeTreeSnapshot>) field.get(null);
    }
    private static UpgradeTreeSnapshot tree() {
        return UpgradeTreeSnapshot.from(List.of(node("a"), node("b", "a"), node("other:keep")),
                new UpgradeTreeValidator.Result(List.of(), List.of(), Map.of(), Set.of()));
    }
    @Test void unsubmittedRemovalPreservesUnrelatedOwnershipAndOrdinarySingleDelete() throws Exception {
        var holder = holder();
        var previous = holder.getAndSet(tree());
        try {
            var core = (PowerCoreBlockEntity) MinecraftTestFixtures.newPowerCore(MinecraftTestFixtures.newFakeLevel());
            var queue = core.upgradeQueueForDiagnostics();
            UUID owner = UUID.randomUUID();
            queue.add("other:keep", owner, owner);
            queue.add("a", owner, owner);
            queue.add("b", owner, owner);
            var keep = queue.entries().getFirst();
            var result = core.removeFromQueueCascadeByPlayer("voidcore:a", owner);
            assertEquals(List.of("a", "b"), result.selectedNodeIds());
            assertEquals(2, result.removed());
            assertEquals(0, result.pending());
            assertEquals(List.of(keep), queue.entries());
            assertEquals(Set.of("a", "b"), queue.playerRejected());
            assertEquals(0, core.removeFromQueueCascadeByPlayer("a", owner).removed());
            queue.addByPlayer("a", owner, owner);
            queue.addByPlayer("b", owner, owner);
            core.removeFromQueueByPlayer("a", owner);
            assertTrue(queue.contains("b"));
            assertEquals(1, core.removeFromQueueCascadeByPlayer("other:keep", owner).removed());
        } finally { holder.set(previous); }
    }

    @Test void selectedCalculationIsAbandonedBeforeAnyLateSubmission() throws Exception {
        var holder = holder();
        var previous = holder.getAndSet(tree());
        try {
            var core = (PowerCoreBlockEntity) MinecraftTestFixtures.newPowerCore(MinecraftTestFixtures.newFakeLevel());
            core.upgradeQueueForDiagnostics().add("a", null, null);
            var requester = core.craftingRequesterForQueue();
            var slot = (CraftCalculationSlot) field(requester, "calculationSlot");
            var attempt = slot.begin("a", "minecraft:stone", 1, null, 1, 0, new Object());
            var future = new CompletableFuture<ICraftingPlan>();
            Field pending = CoreCraftingRequester.class.getDeclaredField("pendingCalculation");
            pending.setAccessible(true);
            pending.set(requester, future);
            core.removeFromQueueCascadeByPlayer("a", null);
            assertFalse(slot.isCurrent(attempt.token()));
            assertTrue(future.isCancelled());
            assertNull(requester.pendingCalculationInfo());
            requester.tickCrafting();
            assertFalse(core.craftTicketsForDiagnostics().hasActiveTicket());
        } finally { holder.set(previous); }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @SuppressWarnings("unchecked")
    void authoritativeTerminalHandlesDelayedAndSynchronousCancellation(boolean synchronous) throws Exception {
        var holder = holder();
        var previous = holder.getAndSet(tree());
        try {
            var core = (PowerCoreBlockEntity) MinecraftTestFixtures.newPowerCore(MinecraftTestFixtures.newFakeLevel());
            var queue = core.upgradeQueueForDiagnostics();
            queue.add("a", null, null);
            queue.add("b", null, null);
            var requester = core.craftingRequesterForQueue();
            var registry = core.craftTicketsForDiagnostics();
            UUID craft = UUID.randomUUID();
            boolean[] canceled = {false};
            // 避免合成 lambda 方法签名捕获 AE2 Requester 实现，允许无 AE2 时发现测试。
            Object callbackRequester = requester;
            ICraftingLink link = (ICraftingLink) Proxy.newProxyInstance(ICraftingLink.class.getClassLoader(),
                    new Class<?>[]{ICraftingLink.class}, (proxy, method, args) -> {
                        return switch (method.getName()) {
                            case "getCraftingID" -> craft;
                            case "isCanceled" -> canceled[0];
                            case "isDone" -> false;
                            case "cancel" -> {
                                assertTrue(queue.isPendingRemoval("a"));
                                assertTrue(queue.playerRejected().containsAll(List.of("a", "b")));
                                if (synchronous) {
                                    canceled[0] = true;
                                    ((CoreCraftingRequester) callbackRequester).jobStateChange((ICraftingLink) proxy);
                                }
                                yield null;
                            }
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            case "toString" -> "级联测试链接";
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
            registry.register(CraftTicket.submitted(craft, "a", "minecraft:stone", 1));
            ((Map<UUID, ICraftingLink>) field(requester, "links")).put(craft, link);
            var result = core.removeFromQueueCascadeByPlayer("a", null);
            assertFalse(queue.contains("b"));
            assertEquals(synchronous ? 2 : 1, result.removed());
            assertEquals(synchronous ? 0 : 1, result.pending());
            if (!synchronous) {
                assertTrue(queue.contains("a"));
                assertTrue(queue.isPendingRemoval("a"));
                var repeated = core.removeFromQueueCascadeByPlayer("a", null);
                assertEquals(1, repeated.pending());
                canceled[0] = true;
                requester.jobStateChange(link);
            }
            assertFalse(queue.contains("a"));
            assertFalse(registry.hasActiveTicket());
            assertTrue(requester.getRequestedJobs().isEmpty());
            requester.jobStateChange(link);
            assertFalse(queue.contains("a"));
        } finally { holder.set(previous); }
    }

    @Test void payloadRoundTripAndOldPayloadBytesStayCompatible() {
        var id = ResourceLocation.parse("other:node");
        var buffer = WireFixtures.registryFriendlyByteBuf();
        var old = WireFixtures.registryFriendlyByteBuf();
        try {
            var payload = new QueueCascadeRemoveRequestPayload(27, id);
            QueueCascadeRemoveRequestPayload.STREAM_CODEC.encode(buffer, payload);
            QueueRemoveRequestPayload.STREAM_CODEC.encode(old, new QueueRemoveRequestPayload(27, id));
            assertArrayEquals(WireFixtures.snapshotReadableBytes(old), WireFixtures.snapshotReadableBytes(buffer));
            assertEquals(payload, QueueCascadeRemoveRequestPayload.STREAM_CODEC.decode(buffer));
            assertEquals(new QueueRemoveRequestPayload(27, id), QueueRemoveRequestPayload.STREAM_CODEC.decode(old));
            assertEquals("voidcore:queue_cascade_remove_request", payload.type().id().toString());
        } finally {
            WireFixtures.release(buffer);
            WireFixtures.release(old);
        }
    }
}
