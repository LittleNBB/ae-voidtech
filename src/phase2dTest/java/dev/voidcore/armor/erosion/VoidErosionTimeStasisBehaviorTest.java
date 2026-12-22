package dev.voidcore.armor.erosion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import dev.voidcore.logic.VoidErosionFieldState;
import dev.voidcore.logic.VoidSphereGeometry;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import net.minecraft.world.ticks.TickPriority;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 ScheduledTick/LevelChunkTicks/LevelTicks 与可构造 Mob/Pulse 的静止行为回归。
 *
 * <p>覆盖：生产重排 helper 保留 type/pos/priority 并设置 gameTime+1 与新 subTickOrder；
 * 真实队列的 type+pos 去重、优先级顺序、下一 tick 续行；上下文窄作用域恢复；
 * Pulse 在初始尚未扩张层数的完整球边界捕获真实敌对/被动/村民 Mob，按实例身份隔离同 UUID，
 * 重叠 Pulse 各自持锚、收回期保留及释放。测试不构造真实 ServerLevel、不启动 Mixin；
 * {@code captureLoaded/holdStasis}、Service/Events 的 ServerLevel 入口、实际世界注入与
 * 载具/收回碰撞行为留给后续运行窗口。</p>
 */
class VoidErosionTimeStasisBehaviorTest {

    @BeforeAll
    static void bootstrapVanillaRegistry() throws Exception {
        newFakeLevel();
        bindNeoForgeHolders();
    }

    @AfterEach
    void clearScheduledTickContext() {
        VoidErosionScheduledTickContext.restore(null);
    }

    @Test
    @DisplayName("上下文窄作用域可嵌套恢复，生产重排 helper 生成完整新 ScheduledTick")
    void scheduledTickContextRestoresAndDeferBuildsCompleteReplacement() {
        ScheduledTick<Block> first = new ScheduledTick<>(
                Blocks.STONE, new BlockPos(1, 64, 2), 5L, TickPriority.HIGH, 10L);
        ScheduledTick<Block> second = new ScheduledTick<>(
                Blocks.DIRT, new BlockPos(3, 65, 4), 6L, TickPriority.LOW, 20L);

        assertSame(null, VoidErosionScheduledTickContext.current());
        assertSame(null, VoidErosionScheduledTickContext.set(first));
        assertSame(first, VoidErosionScheduledTickContext.current());
        assertSame(first, VoidErosionScheduledTickContext.set(second));
        assertSame(second, VoidErosionScheduledTickContext.current());
        VoidErosionScheduledTickContext.restore(first);
        assertSame(first, VoidErosionScheduledTickContext.current());
        VoidErosionScheduledTickContext.restore(null);
        assertSame(null, VoidErosionScheduledTickContext.current());

        ScheduledTick<Block> replacement = VoidErosionScheduledTickContext.defer(first, 5L, 37L);
        assertSame(first.type(), replacement.type());
        assertEquals(first.pos(), replacement.pos());
        assertEquals(6L, replacement.triggerTick());
        assertEquals(first.priority(), replacement.priority());
        assertEquals(37L, replacement.subTickOrder());
    }

    @Test
    @DisplayName("真实 LevelTicks 中 Block 计划按完整排队对象延后到 gameTime+1 并保留 type/pos/priority")
    void realBlockQueueDefersCompleteObjectToNextTick() {
        BlockPos pos = new BlockPos(2, 64, -3);
        Block block = Blocks.STONE;
        LevelChunkTicks<Block> container = new LevelChunkTicks<>();
        LevelTicks<Block> ticks = new LevelTicks<>(chunkPos -> true, () -> InactiveProfiler.INSTANCE);
        ticks.addContainer(new ChunkPos(pos), container);
        ScheduledTick<Block> original = new ScheduledTick<>(
                block, pos, 5L, TickPriority.HIGH, 11L);
        ticks.schedule(original);

        List<ScheduledTick<?>> scheduledDeferrals = new ArrayList<>();
        ScheduledTick<?> previous = VoidErosionScheduledTickContext.set(original);
        try {
            ticks.tick(5L, 1024, (tickPos, tickType) -> {
                assertEquals(pos, tickPos);
                assertSame(block, tickType);
                ScheduledTick<?> captured = VoidErosionScheduledTickContext.current();
                assertNotNull(captured);
                assertSame(original, captured);
                @SuppressWarnings("unchecked")
                ScheduledTick<Block> replacement = VoidErosionScheduledTickContext.defer(
                        (ScheduledTick<Block>) captured, 5L, 37L);
                scheduledDeferrals.add(replacement);
                ticks.schedule(replacement);
            });
        } finally {
            VoidErosionScheduledTickContext.restore(previous);
        }

        assertEquals(1, scheduledDeferrals.size());
        @SuppressWarnings("unchecked")
        ScheduledTick<Block> deferred = (ScheduledTick<Block>) scheduledDeferrals.get(0);
        assertSame(block, deferred.type());
        assertEquals(pos, deferred.pos());
        assertEquals(6L, deferred.triggerTick());
        assertEquals(TickPriority.HIGH, deferred.priority());
        assertEquals(37L, deferred.subTickOrder());
        assertEquals(1, container.count());
        assertEquals(deferred, container.peek());
        assertTrue(ticks.hasScheduledTick(pos, block));

        ticks.tick(5L, 1024, (tickPos, tickType) -> fail("延后计划不应在当前 gameTime 执行"));
        List<Block> executedAtSix = new ArrayList<>();
        ticks.tick(6L, 1024, (tickPos, tickType) -> {
            assertEquals(pos, tickPos);
            executedAtSix.add(tickType);
        });
        assertEquals(List.of(block), executedAtSix);
        assertEquals(0, container.count());
    }

    @Test
    @DisplayName("真实 LevelTicks 中 Fluid 计划沿同一生产重排 helper 延后到下一 tick")
    void realFluidQueueDefersCompleteObjectToNextTick() {
        BlockPos pos = new BlockPos(-4, 70, 8);
        Fluid fluid = Fluids.WATER;
        LevelChunkTicks<Fluid> container = new LevelChunkTicks<>();
        LevelTicks<Fluid> ticks = new LevelTicks<>(chunkPos -> true, () -> InactiveProfiler.INSTANCE);
        ticks.addContainer(new ChunkPos(pos), container);
        ScheduledTick<Fluid> original = new ScheduledTick<>(
                fluid, pos, 12L, TickPriority.EXTREMELY_HIGH, 5L);
        ticks.schedule(original);

        List<ScheduledTick<?>> scheduledDeferrals = new ArrayList<>();
        ScheduledTick<?> previous = VoidErosionScheduledTickContext.set(original);
        try {
            ticks.tick(12L, 1024, (tickPos, tickType) -> {
                assertEquals(pos, tickPos);
                assertSame(fluid, tickType);
                ScheduledTick<?> captured = VoidErosionScheduledTickContext.current();
                assertSame(original, captured);
                @SuppressWarnings("unchecked")
                ScheduledTick<Fluid> replacement = VoidErosionScheduledTickContext.defer(
                        (ScheduledTick<Fluid>) captured, 12L, 88L);
                scheduledDeferrals.add(replacement);
                ticks.schedule(replacement);
            });
        } finally {
            VoidErosionScheduledTickContext.restore(previous);
        }

        assertEquals(1, scheduledDeferrals.size());
        @SuppressWarnings("unchecked")
        ScheduledTick<Fluid> deferred = (ScheduledTick<Fluid>) scheduledDeferrals.get(0);
        assertSame(fluid, deferred.type());
        assertEquals(pos, deferred.pos());
        assertEquals(13L, deferred.triggerTick());
        assertEquals(TickPriority.EXTREMELY_HIGH, deferred.priority());
        assertEquals(88L, deferred.subTickOrder());
        assertEquals(1, container.count());
        assertEquals(deferred, container.peek());

        ticks.tick(12L, 1024, (tickPos, tickType) -> fail("流体延后计划不应在当前 gameTime 执行"));
        List<Fluid> executedAtThirteen = new ArrayList<>();
        ticks.tick(13L, 1024, (tickPos, tickType) -> {
            assertEquals(pos, tickPos);
            executedAtThirteen.add(tickType);
        });
        assertEquals(List.of(fluid), executedAtThirteen);
        assertEquals(0, container.count());
    }

    @Test
    @DisplayName("真实 LevelChunkTicks 按 type+pos 去重保留原计划，不同 Block 同位置可并存")
    void realChunkQueueDeduplicatesTypeAndPosition() {
        BlockPos pos = new BlockPos(5, 64, 5);
        LevelChunkTicks<Block> container = new LevelChunkTicks<>();
        ScheduledTick<Block> original = new ScheduledTick<>(
                Blocks.STONE, pos, 5L, TickPriority.HIGH, 10L);
        ScheduledTick<Block> duplicate = new ScheduledTick<>(
                Blocks.STONE, pos, 9L, TickPriority.LOW, 99L);
        container.schedule(original);
        container.schedule(duplicate);
        assertEquals(1, container.count());
        assertSame(original, container.peek(), "同 type+pos 的重复调度保留首次计划");
        assertTrue(container.hasScheduledTick(pos, Blocks.STONE));

        ScheduledTick<Block> differentType = new ScheduledTick<>(
                Blocks.DIRT, pos, 7L, TickPriority.NORMAL, 20L);
        container.schedule(differentType);
        assertEquals(2, container.count(), "不同 type 同位置是独立唯一键");
        assertTrue(container.hasScheduledTick(pos, Blocks.DIRT));
        assertEquals(original, container.poll());
        assertEquals(differentType, container.poll());
        assertFalse(container.hasScheduledTick(pos, Blocks.STONE));
    }

    @Test
    @DisplayName("真实 LevelTicks 同 tick 到期计划按 TickPriority 排序执行")
    void realQueueDrainsHigherPriorityFirst() {
        BlockPos highPos = new BlockPos(0, 64, 0);
        BlockPos lowPos = new BlockPos(1, 64, 0);
        LevelChunkTicks<Block> container = new LevelChunkTicks<>();
        LevelTicks<Block> ticks = new LevelTicks<>(chunkPos -> true, () -> InactiveProfiler.INSTANCE);
        ticks.addContainer(new ChunkPos(highPos), container);
        container.schedule(new ScheduledTick<>(
                Blocks.STONE, highPos, 5L, TickPriority.HIGH, 20L));
        container.schedule(new ScheduledTick<>(
                Blocks.DIRT, lowPos, 5L, TickPriority.LOW, 1L));

        List<BlockPos> order = new ArrayList<>();
        ticks.tick(5L, 1024, (tickPos, tickType) -> order.add(tickPos));
        assertEquals(List.of(highPos, lowPos), order);
    }

    @Test
    @DisplayName("真实 Mob 在尚未扩张层数的完整球边界按实例捕获，同 UUID 实例互相隔离")
    void pulseCapturesRealMobsInFullSphereByIdentity() throws Exception {
        Level level = newFakeLevel();
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(1);
        BlockPos center = new BlockPos(0, 64, 0);
        VoidErosionPulse pulse = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000101"),
                Level.OVERWORLD, center, geometry, 0L);
        VoidErosionPulse other = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000102"),
                Level.OVERWORLD, center, geometry, 0L);

        assertTrue(Mob.class.isAssignableFrom(Zombie.class));
        assertTrue(Mob.class.isAssignableFrom(Cow.class));
        assertTrue(Mob.class.isAssignableFrom(Villager.class));
        assertFalse(Mob.class.isAssignableFrom(ArmorStand.class));

        Zombie zombie = new Zombie(EntityType.ZOMBIE, level);
        zombie.setPos(16.5D, 64.0D, 0.5D);
        assertEquals(new BlockPos(16, 64, 0), zombie.blockPosition());
        assertEquals(0, pulse.state().activeLayers());
        assertFalse(pulse.covers(zombie.blockPosition()), "初始未扩张层数不应命中旧曝光覆盖");
        assertTrue(pulse.withinRange(zombie.blockPosition()), "完整球边界仍应命中");
        pulse.captureStasis(zombie);
        assertTrue(pulse.holdsStasis(zombie));

        Cow outside = new Cow(EntityType.COW, level);
        outside.setPos(17.5D, 64.0D, 0.5D);
        assertEquals(new BlockPos(17, 64, 0), outside.blockPosition());
        pulse.captureStasis(outside);
        assertFalse(pulse.holdsStasis(outside));

        Cow cow = new Cow(EntityType.COW, level);
        cow.setPos(0.5D, 64.0D, 0.5D);
        pulse.captureStasis(cow);
        assertTrue(pulse.holdsStasis(cow));

        Villager villager = new Villager(EntityType.VILLAGER, level);
        villager.setPos(-5.5D, 64.0D, 3.5D);
        assertEquals(new BlockPos(-6, 64, 3), villager.blockPosition());
        pulse.captureStasis(villager);
        assertTrue(pulse.holdsStasis(villager));

        ArmorStand armorStand = new ArmorStand(EntityType.ARMOR_STAND, level);
        armorStand.setPos(0.5D, 64.0D, 0.5D);
        assertFalse(Mob.class.isInstance(armorStand), "非 Mob 实体不属于新位置静止资格");

        Zombie sameUuid = new Zombie(EntityType.ZOMBIE, level);
        sameUuid.setUUID(zombie.getUUID());
        sameUuid.setPos(0.5D, 64.0D, 0.5D);
        assertTrue(pulse.holdsStasis(zombie));
        assertFalse(pulse.holdsStasis(sameUuid), "同 UUID 的不同实例不应视为同一锚点");
        pulse.captureStasis(sameUuid);
        assertTrue(pulse.holdsStasis(sameUuid));

        other.captureStasis(sameUuid);
        assertTrue(other.holdsStasis(sameUuid));
        assertFalse(other.holdsStasis(zombie), "另一个 Pulse 按实例身份独立持有");
        other.forgetStasis(sameUuid);
        assertFalse(other.holdsStasis(sameUuid));
        assertTrue(pulse.holdsStasis(sameUuid));

        pulse.forgetStasis(cow);
        assertFalse(pulse.holdsStasis(cow));
        assertTrue(pulse.holdsStasis(villager));
        pulse.clearStasis();
        assertFalse(pulse.holdsStasis(zombie));
        assertFalse(pulse.holdsStasis(sameUuid));
        assertFalse(pulse.holdsStasis(villager));
    }

    @Test
    @DisplayName("重叠 Pulse 各自持锚；收回期保持锚定，各 Pulse 独立释放并在 FINISHED 解除")
    void overlappingPulsesKeepIndependentAnchorsThroughRetract() throws Exception {
        Level level = newFakeLevel();
        VoidSphereGeometry geometry = VoidSphereGeometry.ofLevel(1);
        BlockPos center = new BlockPos(0, 64, 0);
        VoidErosionPulse first = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000201"),
                Level.OVERWORLD, center, geometry, 0L);
        VoidErosionPulse second = new VoidErosionPulse(
                UUID.fromString("00000000-0000-0000-0000-000000000202"),
                Level.OVERWORLD, center, geometry, 0L);
        Zombie mob = new Zombie(EntityType.ZOMBIE, level);
        mob.setPos(0.5D, 64.0D, 0.5D);

        first.captureStasis(mob);
        second.captureStasis(mob);
        assertTrue(first.holdsStasis(mob));
        assertTrue(second.holdsStasis(mob));

        assertTrue(first.requestRetract(10L, VoidErosionPulse.RetractCause.PLAYER));
        assertEquals(VoidErosionFieldState.Stage.RETRACTING, first.stage());
        assertTrue(first.holdsStasis(mob), "收回期间锚点持续到领域结束");
        assertTrue(second.holdsStasis(mob), "另一个活动的重叠 Pulse 不受收回影响");

        first.clearStasis();
        assertFalse(first.holdsStasis(mob));
        assertTrue(second.holdsStasis(mob), "一个 Pulse 释放不应解除另一个 Pulse 的锚定");

        second.forgetStasis(mob);
        assertFalse(second.holdsStasis(mob));

        first.captureStasis(mob);
        assertTrue(first.holdsStasis(mob));
        first.state().forceFinish();
        assertEquals(VoidErosionFieldState.Stage.FINISHED, first.stage());
        assertFalse(first.holdsStasis(mob), "FINISHED 领域不再持锚");
    }

    @Test
    @DisplayName("Pulse 与服务公开静止/自然入口方法签名符合实施合同")
    void publicStasisAndNaturalEntryPointSignaturesMatchContract() throws Exception {
        assertInstanceMethod(VoidErosionPulse.class, void.class, "captureStasis", Mob.class);
        assertInstanceMethod(VoidErosionPulse.class, void.class, "captureLoaded", ServerLevel.class);
        assertInstanceMethod(VoidErosionPulse.class, boolean.class, "holdsStasis", Mob.class);
        assertInstanceMethod(VoidErosionPulse.class, void.class, "holdStasis", ServerLevel.class);
        assertInstanceMethod(VoidErosionPulse.class, void.class, "forgetStasis", Mob.class);
        assertInstanceMethod(VoidErosionPulse.class, void.class, "clearStasis");

        assertStaticMethod(VoidErosionService.class, void.class, "captureStasisOnJoin",
                ServerLevel.class, Entity.class);
        assertStaticMethod(VoidErosionService.class, void.class, "forgetStasis",
                ServerLevel.class, Entity.class);
        assertStaticMethod(VoidErosionService.class, boolean.class, "blocksStasisMount", Entity.class);
        assertStaticMethod(VoidErosionService.class, boolean.class, "blocksEntityStasisExit", Entity.class);
        assertStaticMethod(VoidErosionService.class, boolean.class, "guardEntityPosition",
                Entity.class, double.class, double.class, double.class);
        assertStaticMethod(VoidErosionService.class, void.class, "captureCommittedStasis", Entity.class);
        assertStaticMethod(VoidErosionService.class, boolean.class, "guardEntityTeleport",
                Entity.class, ServerLevel.class, double.class, double.class, double.class);
        assertStaticMethod(VoidErosionService.class, boolean.class, "beginEntityPositionTrial", Entity.class);
        assertStaticMethod(VoidErosionService.class, void.class, "endEntityPositionTrial",
                Entity.class, boolean.class);
        assertStaticMethod(VoidErosionService.class, void.class, "noteShapeRecheck",
                ServerLevel.class, BlockPos.class);
        assertStaticMethod(VoidErosionService.class, void.class, "noteFluidReactionRecheck",
                ServerLevel.class, BlockPos.class);

        Method process = VoidErosionService.class.getDeclaredMethod(
                "processNaturalRechecks", MinecraftServer.class);
        assertTrue(Modifier.isPrivate(process.getModifiers()));
        assertTrue(Modifier.isStatic(process.getModifiers()));
        assertEquals(void.class, process.getReturnType());
    }

    private static Method assertInstanceMethod(Class<?> owner, Class<?> returnType,
            String name, Class<?>... parameters) throws Exception {
        Method method = owner.getMethod(name, parameters);
        assertTrue(Modifier.isPublic(method.getModifiers()));
        assertFalse(Modifier.isStatic(method.getModifiers()));
        assertEquals(returnType, method.getReturnType());
        return method;
    }

    private static Method assertStaticMethod(Class<?> owner, Class<?> returnType,
            String name, Class<?>... parameters) throws Exception {
        Method method = owner.getMethod(name, parameters);
        assertTrue(Modifier.isPublic(method.getModifiers()));
        assertTrue(Modifier.isStatic(method.getModifiers()));
        assertEquals(returnType, method.getReturnType());
        return method;
    }

    private static Level newFakeLevel() throws Exception {
        Class<?> fixtures = Class.forName("dev.voidcore.phase2d.MinecraftTestFixtures");
        Method newFakeLevel = fixtures.getDeclaredMethod("newFakeLevel");
        newFakeLevel.setAccessible(true);
        return (Level) newFakeLevel.invoke(null);
    }

    /**
     * Bootstraps only the three NeoForge vanilla FluidType holders used by Entity field
     * initialization. Standard phase2d does not start FML's registry lifecycle, so the lazy
     * DeferredHolders would otherwise have no neoforge:fluid_type registry to bind against.
     * Binding the existing holder objects to direct holders keeps all real Mob constructors
     * intact without adding production test branches.
     */
    private static void bindNeoForgeHolders() throws Exception {
        Class<?> neoForgeMod = Class.forName("net.neoforged.neoforge.common.NeoForgeMod");
        Class<?> fluidTypeClass = Class.forName("net.neoforged.neoforge.fluids.FluidType");
        Class<?> propertiesClass = Class.forName("net.neoforged.neoforge.fluids.FluidType$Properties");
        Object properties = propertiesClass.getMethod("create").invoke(null);
        Object fluidType = fluidTypeClass.getConstructor(propertiesClass).newInstance(properties);
        Object directFluidType = net.minecraft.core.Holder.direct(fluidType);
        for (String name : List.of("EMPTY_TYPE", "WATER_TYPE", "LAVA_TYPE")) {
            bindHolder(neoForgeMod.getField(name).get(null), directFluidType);
        }
        bindHolder(neoForgeMod.getField("SWIM_SPEED").get(null),
                net.minecraft.core.Holder.direct(new TestAttribute("voidcore.test.swim_speed")));
        bindHolder(neoForgeMod.getField("NAMETAG_DISTANCE").get(null),
                net.minecraft.core.Holder.direct(new TestAttribute("voidcore.test.nametag_distance")));
        bindHolder(neoForgeMod.getField("CREATIVE_FLIGHT").get(null),
                net.minecraft.core.Holder.direct(new TestAttribute("voidcore.test.creative_flight")));
    }

    private static void bindHolder(Object deferredHolder, Object directHolder) throws Exception {
        java.lang.reflect.Field holderField = deferredHolder.getClass().getDeclaredField("holder");
        holderField.setAccessible(true);
        holderField.set(deferredHolder, directHolder);
    }

    private static final class TestAttribute extends net.minecraft.world.entity.ai.attributes.Attribute {
        TestAttribute(String descriptionId) {
            super(descriptionId, 1.0D);
        }
    }
}
