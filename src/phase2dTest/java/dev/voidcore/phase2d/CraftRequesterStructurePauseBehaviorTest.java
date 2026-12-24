package dev.voidcore.phase2d;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import dev.voidcore.structure.FormationState;
import dev.voidcore.upgrade.queue.craft.CoreCraftingRequester;
import dev.voidcore.upgrade.queue.craft.CraftCalculationSlot;
import dev.voidcore.upgrade.queue.craft.CraftEnvironment;
import dev.voidcore.upgrade.queue.craft.CraftIngestBuffer;
import dev.voidcore.upgrade.queue.craft.CraftRetryThrottle;
import dev.voidcore.upgrade.queue.craft.CraftTicketRegistry;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;

import static org.junit.jupiter.api.Assertions.*;

/** 真实 Requester 与槽、退避、注册表、缓冲区配合 AE2 接口夹具的行为证据。 */
class CraftRequesterStructurePauseBehaviorTest {
    private static final String NODE = "test:research";
    private static final String ITEM = "minecraft:iron_ingot";
    private static final long AMOUNT = 16;
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-000000000118");

    @BeforeAll
    static void bootstrap() throws Exception {
        // 标准任务缺少 AE2 时跳过，真实 AE2 专项任务执行全部行为断言。
        org.junit.jupiter.api.Assumptions.assumeTrue(MinecraftTestFixtures.isAe2Present(),
                "需要真实 AE2 运行时，请使用 stage3RealBehaviorTest 专项任务");
        MinecraftTestFixtures.ensureAe2Environment();
    }

    @ParameterizedTest
    @EnumSource(value = FormationState.class, names = "FORMED", mode = EnumSource.Mode.EXCLUDE)
    @NullSource
    void unformedRequestDefersBeforeGridOrCalculation(FormationState state) throws Exception {
        Fixture fixture = new Fixture();
        fixture.env.structure = state;
        var outcome = assertInstanceOf(CoreCraftingRequester.SubmitOutcome.Deferred.class, fixture.request());
        assertTrue(outcome.why().contains("中央球体"));
        assertEquals(0, fixture.env.gridReads);
        assertEquals(0, fixture.beginCalls);
        assertEquals(0, fixture.submitCalls);
        assertEquals(0, fixture.planReads);
        fixture.assertIdle();
        assertEquals(0, fixture.throttle().failuresOf(NODE, ITEM));
    }

    @Test
    void structureWaitRetainsExistingRetryRecordAndSerialRetryPriority() throws Exception {
        Fixture fixture = new Fixture();
        fixture.throttle().recordFailure(NODE, ITEM, fixture.env.now);
        fixture.env.structure = FormationState.CHECKING;
        String before = fixture.throttle().describe(fixture.env.now);
        var cooling = assertInstanceOf(CoreCraftingRequester.SubmitOutcome.Deferred.class, fixture.request());
        assertTrue(cooling.why().contains("退避"));
        assertEquals(0, fixture.env.structureReads);
        fixture.env.now += 1000;
        var waiting = assertInstanceOf(CoreCraftingRequester.SubmitOutcome.Deferred.class, fixture.request());
        assertTrue(waiting.why().contains("中央球体"));
        assertEquals(1, fixture.throttle().failuresOf(NODE, ITEM));
        assertEquals(0, fixture.throttle().remainingCooldown(NODE, ITEM, fixture.env.now));
        assertTrue(before.contains("失败 1 次"));
        fixture.assertIdle();
    }

    @ParameterizedTest
    @EnumSource(value = FormationState.class, names = {"CHECKING", "CHUNKS_UNLOADED"})
    void completedPlanDuringStructureWaitIsDiscardedWithoutChangingRetryHistory(FormationState state)
            throws Exception {
        Fixture fixture = new Fixture();
        fixture.throttle().recordFailure(NODE, ITEM, 0);
        fixture.throttle().recordFailure("test:other", ITEM, fixture.env.now);
        String before = fixture.throttle().describe(fixture.env.now);
        CraftCalculationSlot.Attempt first = fixture.start();
        fixture.env.structure = state;
        fixture.future.complete(fixture.plan);
        assertTrue(fixture.requester.tickCrafting());
        assertEquals(0, fixture.submitCalls);
        assertEquals(0, fixture.planReads);
        assertEquals(0, fixture.env.gapReads);
        assertEquals(before, fixture.throttle().describe(fixture.env.now));
        assertEquals(1, fixture.throttle().failuresOf(NODE, ITEM));
        fixture.assertIdle();
        assertNull(fixture.pendingFuture());

        fixture.env.structure = FormationState.FORMED;
        fixture.future = new CompletableFuture<>();
        CraftCalculationSlot.Attempt second = fixture.start();
        assertTrue(second.token() > first.token());
        fixture.future.complete(fixture.plan);
        assertTrue(fixture.requester.tickCrafting());
        assertEquals(2, fixture.beginCalls);
        assertEquals(1, fixture.submitCalls);
        assertTrue(fixture.registry.hasActiveTicket());
        assertEquals(0, fixture.throttle().failuresOf(NODE, ITEM));
        assertEquals(1, fixture.throttle().failuresOf("test:other", ITEM));
        assertEquals(AMOUNT, fixture.registry.activeTicket().amount());
        assertNull(fixture.requester.pendingCalculationInfo());
    }

    @Test
    void recoveredBeforeFutureCompletionUsesOriginalPlanThroughExistingGate() throws Exception {
        Fixture fixture = new Fixture();
        var attempt = fixture.start();
        fixture.env.structure = FormationState.CHECKING;
        assertFalse(fixture.requester.tickCrafting());
        assertSame(attempt, fixture.requester.pendingCalculationInfo());
        assertTrue(fixture.requester.hasPendingWork());
        fixture.env.structure = FormationState.FORMED;
        fixture.future.complete(fixture.plan);
        assertTrue(fixture.requester.tickCrafting());
        assertEquals(1, fixture.beginCalls);
        assertEquals(1, fixture.submitCalls);
        assertTrue(fixture.registry.hasActiveTicket());
        assertTrue(fixture.env.gapReads > 0);
        assertTrue(fixture.planReads > 0);
    }

    enum Drift {
        SEQUENCE, OWNER, PREREQUISITE, GAP
    }

    @ParameterizedTest
    @EnumSource(Drift.class)
    void restoredStructureStillRejectsChangedSequenceOwnerPrerequisiteOrGap(Drift drift) throws Exception {
        Fixture fixture = new Fixture();
        fixture.start();
        fixture.env.structure = FormationState.CHECKING;
        assertFalse(fixture.requester.tickCrafting());
        switch (drift) {
            case SEQUENCE -> fixture.env.sequence++;
            case OWNER -> fixture.env.owner = UUID.fromString("00000000-0000-0000-0000-000000000119");
            case PREREQUISITE -> fixture.env.prerequisites = false;
            case GAP -> fixture.env.gap--;
        }
        fixture.env.structure = FormationState.FORMED;
        fixture.future.complete(fixture.plan);
        assertTrue(fixture.requester.tickCrafting());
        assertEquals(0, fixture.submitCalls);
        fixture.assertIdle();
        assertTrue(fixture.planReads > 0);
        assertTrue(fixture.env.gapReads > 0);
        // GAP_CHANGED 为既有可重试拒绝，其余三种意图变化按既有 Gate 无退避作废。
        assertEquals(drift == Drift.GAP ? 1 : 0, fixture.throttle().failuresOf(NODE, ITEM));
    }

    @Test
    void waitingCompletionCannotReleaseNewerCalculationToken() throws Exception {
        Fixture fixture = new Fixture();
        var old = fixture.start();
        CraftCalculationSlot slot = fixture.slot();
        slot.release(old.token());
        var newer = slot.begin(NODE, ITEM, AMOUNT, OWNER, 2, fixture.env.now, fixture.grid);
        fixture.env.structure = FormationState.CHECKING;
        Method submit = CoreCraftingRequester.class.getDeclaredMethod("submitCalculatedPlan",
                CraftCalculationSlot.Attempt.class, ICraftingPlan.class);
        submit.setAccessible(true);
        assertEquals(true, submit.invoke(fixture.requester, old, fixture.plan));
        assertSame(newer, slot.current());
        assertEquals(0, fixture.submitCalls);
        assertEquals(0, fixture.throttle().failuresOf(NODE, ITEM));
    }

    @ParameterizedTest
    @EnumSource(value = FormationState.class, names = {"CHECKING", "CHUNKS_UNLOADED", "LOCKED"})
    void activeOrderCanCancelAndAuthoritativeTerminalCallbackStaysIdempotent(FormationState state)
            throws Exception {
        Fixture fixture = new Fixture();
        fixture.start();
        fixture.future.complete(fixture.plan);
        assertTrue(fixture.requester.tickCrafting());
        assertTrue(fixture.registry.hasActiveTicket());
        fixture.env.structure = state;
        assertTrue(fixture.requester.cancelActiveCraft(fixture.craftId));
        assertEquals(1, fixture.cancelCalls);
        assertTrue(fixture.registry.activeTicket().cancelRequested());
        assertTrue(fixture.requester.hasPendingWork());
        assertTrue(fixture.terminals.isEmpty());
        fixture.canceled = true;
        fixture.requester.jobStateChange(fixture.link);
        fixture.assertIdle();
        assertEquals(List.of(NODE), fixture.terminals);
        assertTrue(fixture.requester.getRequestedJobs().isEmpty());
        fixture.requester.jobStateChange(fixture.link);
        assertEquals(List.of(NODE), fixture.terminals);
        assertEquals(1, fixture.submitCalls);
    }

    private static final class Fixture {
        final CraftTicketRegistry registry = new CraftTicketRegistry();
        final CraftIngestBuffer buffer = new CraftIngestBuffer();
        final List<String> terminals = new ArrayList<>();
        final UUID craftId = UUID.fromString("00000000-0000-0000-0000-000000000120");
        CompletableFuture<ICraftingPlan> future = new CompletableFuture<>();
        int beginCalls;
        int submitCalls;
        int planReads;
        int cancelCalls;
        boolean canceled;
        final ICraftingLink link;
        final ICraftingPlan plan;
        final ICraftingService service;
        final IGrid grid;
        final FakeCraftEnvironment env;
        final CoreCraftingRequester requester;

        Fixture() throws Exception {
            registry.markRecoveryCompleted();
            link = proxy(ICraftingLink.class, (object, method, args) -> switch (method.getName()) {
                case "getCraftingID" -> craftId;
                case "isCanceled" -> canceled;
                case "isDone", "isStandalone" -> false;
                case "cancel" -> {
                    cancelCalls++;
                    yield null;
                }
                default -> throw new AssertionError("未声明的 link 调用 " + method);
            });
            plan = proxy(ICraftingPlan.class, (object, method, args) -> {
                planReads++;
                return switch (method.getName()) {
                    case "finalOutput" -> new GenericStack(AEItemKey.of(Items.IRON_INGOT), AMOUNT);
                    case "simulation" -> false;
                    default -> throw new AssertionError("未声明的 plan 调用 " + method);
                };
            });
            ICraftingSubmitResult result = proxy(ICraftingSubmitResult.class, (object, method, args) ->
                    switch (method.getName()) {
                        case "successful" -> true;
                        case "errorCode", "errorDetail" -> null;
                        case "link" -> link;
                        default -> throw new AssertionError("未声明的 result 调用 " + method);
                    });
            service = proxy(ICraftingService.class, (object, method, args) -> switch (method.getName()) {
                case "beginCraftingCalculation" -> {
                    beginCalls++;
                    assertEquals(AMOUNT, args[3]);
                    yield future;
                }
                case "submitJob" -> {
                    submitCalls++;
                    assertSame(plan, args[0]);
                    yield result;
                }
                default -> throw new AssertionError("未声明的 service 调用 " + method);
            });
            grid = proxy(IGrid.class, (object, method, args) -> switch (method.getName()) {
                case "getCraftingService" -> service;
                default -> throw new AssertionError("未声明的 grid 调用 " + method);
            });
            env = new FakeCraftEnvironment(grid, MinecraftTestFixtures.newFakeLevel());
            requester = new CoreCraftingRequester(registry, buffer, env, terminals::add);
        }

        CoreCraftingRequester.SubmitOutcome request() {
            return requester.requestCraft(new CoreCraftingRequester.CraftRequest(
                    NODE, 1, ITEM, AMOUNT, OWNER, env.now));
        }

        CraftCalculationSlot.Attempt start() {
            return assertInstanceOf(CoreCraftingRequester.SubmitOutcome.Started.class, request()).attempt();
        }

        CraftRetryThrottle throttle() {
            return requester.retryThrottle();
        }

        CraftCalculationSlot slot() throws Exception {
            Field slot = CoreCraftingRequester.class.getDeclaredField("calculationSlot");
            slot.setAccessible(true);
            return (CraftCalculationSlot) slot.get(requester);
        }

        Object pendingFuture() throws Exception {
            Field pending = CoreCraftingRequester.class.getDeclaredField("pendingCalculation");
            pending.setAccessible(true);
            return pending.get(requester);
        }

        void assertIdle() {
            assertNull(requester.pendingCalculationInfo());
            assertFalse(requester.hasPendingWork());
            assertFalse(registry.hasActiveTicket());
            assertTrue(buffer.isEmpty());
        }
    }

    /** 显式提供每条 Gate 事实，漂移用例只修改对应字段。 */
    private static final class FakeCraftEnvironment implements CraftEnvironment {
        final IGrid grid;
        final Level level;
        FormationState structure = FormationState.FORMED;
        long sequence = 1;
        UUID owner = OWNER;
        long now = 1000;
        long gap = AMOUNT;
        boolean prerequisites = true;
        int gridReads;
        int structureReads;
        int gapReads;

        FakeCraftEnvironment(IGrid grid, Level level) {
            this.grid = grid;
            this.level = level;
        }

        @Override
        public FormationState autoCraftStructureState() {
            structureReads++;
            return structure;
        }

        @Override
        public IGrid grid() {
            gridReads++;
            return grid;
        }

        @Override
        public Object gridIdentity() { return grid; }

        @Override
        public boolean networkActive() { return true; }

        @Override
        public IActionSource source() { return null; }

        @Override
        public IGridNode actionableNode() { return null; }

        @Override
        public Level level() { return level; }

        @Override
        public boolean corePresent() { return true; }

        @Override
        public long queueSequenceOf(String nodeId) { return sequence; }

        @Override
        public UUID ownerId() { return owner; }

        @Override
        public long nowTick() { return now; }

        @Override
        public long meGapOf(String nodeId, String itemId) {
            gapReads++;
            return gap;
        }

        @Override
        public boolean prerequisitesStillSatisfied(String nodeId) { return prerequisites; }

        @Override
        public boolean alreadySatisfied(String nodeId) { return false; }
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (object, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "equals" -> object == args[0];
                            case "hashCode" -> System.identityHashCode(object);
                            case "toString" -> "结构门禁夹具 " + type.getSimpleName();
                            default -> throw new AssertionError(method);
                        };
                    }
                    return handler.invoke(object, method, args);
                }));
    }
}
