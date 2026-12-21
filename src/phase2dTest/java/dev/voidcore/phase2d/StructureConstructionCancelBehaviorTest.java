package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.voidcore.structure.StructureConstruction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 真实 {@link StructureConstruction} 的取消行为测试。
 *
 * <p>直接构造真实 {@code StructureConstruction} 实例并传入最小 Host 夹具，取消路径不访问 Host；
 * 通过反射安装真实私有 {@code Job} 与 {@code Progress} 后调用公开 {@code cancel()}。
 * 覆盖：无作业取消幂等、运行中作业取消后状态迁移、重复取消不重写 Progress、cancel(null)
 * 等价无参取消，以及取消不保存/不推进作业进度。</p>
 *
 * <p><b>运行前提</b>：{@code StructureConstruction} 的方法签名引用 AE2 类型（如
 * {@code AEKey}/{@code MEStorage}），类加载需要真实 AE2 运行时；标准 {@code phase2dTest}
 * 的守卫测试要求 AE2 不在类路径，因此本类在标准任务中会被 assumption 跳过，在带真实 AE2
 * jar 的 TEMP 行为验证任务中真实执行。</p>
 */
class StructureConstructionCancelBehaviorTest {

    @BeforeEach
    void requireAe2() {
        assumeTrue(MinecraftTestFixtures.isAe2Present(),
                "StructureConstruction references AE2 types at runtime; run with AE2 on test runtime classpath");
    }

    @Test
    @DisplayName("无作业时 cancel() 不改写 Progress 实例，重复取消保持幂等")
    void cancelWithoutJobIsIdempotentAndKeepsProgressInstance() throws Exception {
        StructureConstruction construction = new StructureConstruction(MinecraftTestFixtures.constructionHost());
        Object initial = construction.progress();
        assertEquals("IDLE", MinecraftTestFixtures.progressComponent(initial, "phase").toString());
        assertNull(MinecraftTestFixtures.progressComponent(initial, "target"));

        construction.cancel();
        Object afterFirst = construction.progress();
        assertSame(initial, afterFirst, "cancel with no job must not replace progress");
        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));

        construction.cancel();
        assertSame(initial, construction.progress());
        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
    }

    @Test
    @DisplayName("运行中作业 cancel() 清除 job，Progress 迁移为 PAUSED 并保留 target/completed/total")
    void cancelRunningJobClearsJobAndPublishesPausedProgress() throws Exception {
        StructureConstruction construction = new StructureConstruction(MinecraftTestFixtures.constructionHost());
        MinecraftTestFixtures.installRunningJob(construction, 7, 10);
        assertTrue(MinecraftTestFixtures.hasConstructionJob(construction));
        Object running = construction.progress();
        assertEquals("RUNNING", MinecraftTestFixtures.progressComponent(running, "phase").toString());

        construction.cancel();

        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
        Object paused = construction.progress();
        assertNotNull(paused);
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(paused, "phase").toString());
        assertEquals("SPHERE", MinecraftTestFixtures.progressComponent(paused, "target").toString());
        assertEquals(7, MinecraftTestFixtures.progressComponent(paused, "completed"));
        assertEquals(10, MinecraftTestFixtures.progressComponent(paused, "total"));
        assertNull(MinecraftTestFixtures.progressComponent(paused, "position"));
        assertNull(MinecraftTestFixtures.progressComponent(paused, "expected"));
    }

    @Test
    @DisplayName("重复 cancel() 不再改写 Progress（返回同一 PAUSED 实例），进度不回退也不清零")
    void repeatedCancelKeepsSamePausedProgressInstance() throws Exception {
        StructureConstruction construction = new StructureConstruction(MinecraftTestFixtures.constructionHost());
        MinecraftTestFixtures.installRunningJob(construction, 4, 9);

        construction.cancel();
        Object firstPaused = construction.progress();
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(firstPaused, "phase").toString());
        assertEquals(4, MinecraftTestFixtures.progressComponent(firstPaused, "completed"));

        construction.cancel();
        Object secondPaused = construction.progress();
        assertSame(firstPaused, secondPaused, "second cancel must be a no-op");
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(secondPaused, "phase").toString());
        assertEquals(4, MinecraftTestFixtures.progressComponent(secondPaused, "completed"));
        assertEquals(9, MinecraftTestFixtures.progressComponent(secondPaused, "total"));
        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
    }

    @Test
    @DisplayName("cancel(null) 与无参 cancel() 等价；取消后再次安装新作业仍可再次取消")
    void cancelWithNullPlayerMatchesNoArgAndCanCancelAgain() throws Exception {
        StructureConstruction construction = new StructureConstruction(MinecraftTestFixtures.constructionHost());
        MinecraftTestFixtures.installRunningJob(construction, 2, 5);

        construction.cancel(null);
        Object firstPaused = construction.progress();
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(firstPaused, "phase").toString());
        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));

        MinecraftTestFixtures.installRunningJob(construction, 3, 5);
        assertTrue(MinecraftTestFixtures.hasConstructionJob(construction));
        construction.cancel();
        Object secondPaused = construction.progress();
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(secondPaused, "phase").toString());
        assertEquals(3, MinecraftTestFixtures.progressComponent(secondPaused, "completed"));
        assertFalse(MinecraftTestFixtures.hasConstructionJob(construction));
    }

    @Test
    @DisplayName("取消只记录进度，不推进 completed/total，不读取 Host")
    void cancelPreservesCountersAndDoesNotRequireCore() throws Exception {
        StructureConstruction construction = new StructureConstruction(MinecraftTestFixtures.constructionHost());
        MinecraftTestFixtures.installRunningJob(construction, 0, 1);

        construction.cancel();
        Object paused = construction.progress();
        assertEquals(0, MinecraftTestFixtures.progressComponent(paused, "completed"));
        assertEquals(1, MinecraftTestFixtures.progressComponent(paused, "total"));
        assertEquals("PAUSED", MinecraftTestFixtures.progressComponent(paused, "phase").toString());
    }
}
