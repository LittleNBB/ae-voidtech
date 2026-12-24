package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import dev.voidcore.structure.StructureConstruction;
import java.lang.reflect.Field;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 {@code PowerCoreBlockEntity} 在 {@code setRemoved()} / {@code onChunkUnloaded()} 路径上
 * 驱动真实 {@code StructureConstruction.cancel()} 的行为测试。
 *
 * <p>覆盖：生命周期钩子清除运行中作业并发布 PAUSED 进度、重复调用保持幂等（不重写进度实例）、
 * 已提交合成单的恢复标记被作废，以及取消不改变待保存的槽位/等级/联系度等持久化状态。</p>
 *
 * <p><b>运行前提</b>：同 {@link PowerCoreLoadTagHandlerBehaviorTest}，需要 AE2 运行时；
 * 标准 {@code phase2dTest} 中由 assumption 跳过，TEMP 真实 AE2 任务中执行。</p>
 */
class PowerCoreLifecycleCancelBehaviorTest {

    private static HolderLookup.Provider provider;

    @BeforeAll
    static void bootstrap() throws Exception {
        assumeTrue(MinecraftTestFixtures.isAe2Present(),
                "PowerCoreBlockEntity requires AE2 runtime types; run with AE2 on test runtime classpath");
        provider = MinecraftTestFixtures.ensureAe2Environment();
    }

    private CompoundTag validTag() {
        CompoundTag tag = new CompoundTag();
        tag.put("card", MinecraftTestFixtures.serializedHandler(provider,
                MinecraftTestFixtures.stack(MinecraftTestFixtures.item(MinecraftTestFixtures.COMPAT_CARD_ID), 1)));
        tag.put("input", MinecraftTestFixtures.serializedHandler(provider,
                MinecraftTestFixtures.stack(net.minecraft.world.item.Items.STONE, 5)));
        tag.put("quantumSingularity", MinecraftTestFixtures.serializedHandler(provider,
                MinecraftTestFixtures.stack(MinecraftTestFixtures.item(MinecraftTestFixtures.AE2_QUANTUM_ID), 1)));
        tag.putDouble("contact", 0.42D);
        return tag;
    }

    @Test
    @DisplayName("BE Host 在非服务端世界与移除后拒绝提供服务")
    void constructionHostRejectsUnavailableCore() throws Exception {
        MinecraftTestFixtures.FakeLevel level = MinecraftTestFixtures.newFakeLevel();
        BlockEntity core = MinecraftTestFixtures.newPowerCore(level);
        Object construction = MinecraftTestFixtures.construction(core);
        Field hostField = construction.getClass().getDeclaredField("host");
        hostField.setAccessible(true);
        StructureConstruction.Host host = (StructureConstruction.Host) hostField.get(construction);

        assertEquals(core.getBlockPos(), host.corePos());
        assertNull(host.serverLevel(), "plain test Level is not an available server world");
        assertNull(host.onlineMeStorage(), "an unconnected core has no ME storage");
        core.setRemoved();
        assertNull(host.serverLevel(), "removed core must not expose its world");
        assertNull(host.onlineMeStorage(), "removed core must not expose network storage");
    }

    @Test
    @DisplayName("setRemoved() 调用真实 construction.cancel()：清 job、进度 PAUSED、待保存 tag 不变")
    void setRemovedCancelsConstructionAndLeavesPersistedStateUnchanged() throws Exception {
        MinecraftTestFixtures.FakeLevel level = MinecraftTestFixtures.newFakeLevel();
        BlockEntity core = MinecraftTestFixtures.newPowerCore(level);
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        CompoundTag before = MinecraftTestFixtures.saveAdditional(core, provider);

        Object construction = MinecraftTestFixtures.construction(core);
        MinecraftTestFixtures.installRunningJob(construction, 6, 12);
        assertTrue(MinecraftTestFixtures.hasConstructionJob(construction));

        core.setRemoved();

        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
        Object paused = MinecraftTestFixtures.constructionProgress(construction);
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(paused, "phase").toString());
        assertEquals(6, MinecraftTestFixtures.progressComponent(paused, "completed"));
        assertEquals(12, MinecraftTestFixtures.progressComponent(paused, "total"));
        assertTrue(core.isRemoved());

        CompoundTag after = MinecraftTestFixtures.saveAdditional(core, provider);
        assertEquals(before, after, "cancelling construction must not alter persisted block entity state");
    }

    @Test
    @DisplayName("重复 setRemoved() 幂等：同一 PAUSED 进度实例，不重置 completed/total")
    void repeatedSetRemovedIsIdempotentForConstructionProgress() throws Exception {
        MinecraftTestFixtures.FakeLevel level = MinecraftTestFixtures.newFakeLevel();
        BlockEntity core = MinecraftTestFixtures.newPowerCore(level);
        Object construction = MinecraftTestFixtures.construction(core);
        MinecraftTestFixtures.installRunningJob(construction, 3, 8);

        core.setRemoved();
        Object firstPaused = MinecraftTestFixtures.constructionProgress(construction);
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(firstPaused, "phase").toString());

        core.setRemoved();
        Object secondPaused = MinecraftTestFixtures.constructionProgress(construction);
        assertSame(firstPaused, secondPaused, "second setRemoved must not rewrite progress");
        assertEquals(3, MinecraftTestFixtures.progressComponent(secondPaused, "completed"));
        assertEquals(8, MinecraftTestFixtures.progressComponent(secondPaused, "total"));
    }

    @Test
    @DisplayName("onChunkUnloaded() 调用真实 construction.cancel()，并作废合成单恢复完成标记")
    void onChunkUnloadedCancelsConstructionAndInvalidatesRecovery() throws Exception {
        MinecraftTestFixtures.FakeLevel level = MinecraftTestFixtures.newFakeLevel();
        BlockEntity core = MinecraftTestFixtures.newPowerCore(level);
        MinecraftTestFixtures.loadTag(core, validTag(), provider);
        CompoundTag before = MinecraftTestFixtures.saveAdditional(core, provider);
        Object construction = MinecraftTestFixtures.construction(core);
        MinecraftTestFixtures.installRunningJob(construction, 9, 15);
        Object tickets = MinecraftTestFixtures.craftTickets(core);
        MinecraftTestFixtures.markRecoveryCompleted(tickets);
        assertTrue(MinecraftTestFixtures.isRecoveryCompleted(tickets));

        core.onChunkUnloaded();

        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
        Object paused = MinecraftTestFixtures.constructionProgress(construction);
        assertNotNull(paused);
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(paused, "phase").toString());
        assertEquals(9, MinecraftTestFixtures.progressComponent(paused, "completed"));
        assertEquals(15, MinecraftTestFixtures.progressComponent(paused, "total"));
        assertFalse(MinecraftTestFixtures.isRecoveryCompleted(tickets),
                "onChunkUnloaded must invalidate the recovery-completed marker");

        CompoundTag after = MinecraftTestFixtures.saveAdditional(core, provider);
        assertEquals(before, after, "onChunkUnloaded must not alter persisted block entity state");
    }

    @Test
    @DisplayName("无作业时 setRemoved()/onChunkUnloaded() 不改写 IDLE 进度实例，仍保持幂等")
    void lifecycleHooksWithoutJobKeepIdleProgressInstance() throws Exception {
        MinecraftTestFixtures.FakeLevel level = MinecraftTestFixtures.newFakeLevel();
        BlockEntity core = MinecraftTestFixtures.newPowerCore(level);
        Object construction = MinecraftTestFixtures.construction(core);
        Object initial = MinecraftTestFixtures.constructionProgress(construction);
        assertEquals("IDLE", MinecraftTestFixtures.progressComponent(initial, "phase").toString());

        core.onChunkUnloaded();
        assertSame(initial, MinecraftTestFixtures.constructionProgress(construction));

        core.setRemoved();
        assertSame(initial, MinecraftTestFixtures.constructionProgress(construction));
        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
    }
}
