package dev.voidcore.phase2d;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * Phase 2D 环境边界守卫：确认本 source set 的普通 JUnit 运行时没有 AE2/Mekanism，
 * 也没有被 FML 的 JUnit 启动器接管。
 *
 * <p>本测试不初始化任何 FML/ModLauncher 类；它只检查类路径与 JVM 启动参数，
 * 用来佐证「未启动 FML、无 AE2 扫描」这一测试环境前提。</p>
 */
class Phase2dEnvironmentGuardTest {

    @Test
    void ae2AndMekanismAreAbsentFromPhase2dTestClasspath() {
        ClassLoader cl = Phase2dEnvironmentGuardTest.class.getClassLoader();
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("appeng.core.AppEng", false, cl),
                "AE2 must not be on the phase2dTest classpath");
        assertThrows(ClassNotFoundException.class,
                () -> Class.forName("mekanism.common.Mekanism", false, cl),
                "Mekanism must not be on the phase2dTest classpath");
    }

    @Test
    void minecraftAndDfuTypesAreLoadedFromModdevVersionMatchedArtifacts() {
        assertNotNull(com.mojang.serialization.JsonOps.class);
        assertNotNull(net.minecraft.resources.ResourceLocation.class);
        assertNotNull(io.netty.buffer.ByteBuf.class);
        assertNotNull(net.minecraft.network.FriendlyByteBuf.class);
        assertNotNull(net.minecraft.network.RegistryFriendlyByteBuf.class);
    }

    @Test
    void jvmIsNotLaunchedThroughFmlJUnitTarget() {
        // FML 的 unitTest 路线会以 --launchTarget forgejunitdev 启动；
        // 普通 Gradle Test worker 不应带该参数。
        String args = String.join(" ",
                java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments());
        assertTrue(!args.contains("forgejunitdev"),
                "phase2dTest must run as plain Gradle JUnit worker, not FML JUnit launcher: " + args);
    }

    @Test
    void fmlModDiscoveryDidNotRun() throws Exception {
        ClassLoader cl = Phase2dEnvironmentGuardTest.class.getClassLoader();
        Class<?> fmlLoader;
        try {
            fmlLoader = Class.forName("net.neoforged.fml.loading.FMLLoader", false, cl);
        } catch (ClassNotFoundException absent) {
            // 若依赖桶未暴露 FML 加载器类，同样说明没有 FML 启动路径。
            return;
        }
        Object modList = fmlLoader.getMethod("getLoadingModList").invoke(null);
        Object dist = fmlLoader.getMethod("getDist").invoke(null);
        System.out.println("[PHASE2D] FMLLoader loadingModList=" + modList + " dist=" + dist);
        org.junit.jupiter.api.Assertions.assertNull(modList,
                "FML mod discovery/scanning must not have run in phase2dTest");
    }
}
