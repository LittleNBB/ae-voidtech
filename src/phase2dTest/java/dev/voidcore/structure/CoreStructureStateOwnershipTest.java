package dev.voidcore.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.world.level.block.Rotation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CoreStructureStateOwnershipTest {

    @Test
    @DisplayName("结构状态从 CHECKING 开始，且八项运行时真值只由状态所有者保存")
    void stateStartsCheckingAndOwnsRuntimeFacts() throws Exception {
        assumeTrue(isAe2Present(),
                "PowerCoreBlockEntity field ownership requires AE2 runtime types");
        Class<?> blockEntity = powerCoreClass();
        CoreStructureState state = new CoreStructureState();
        assertEquals(FormationState.CHECKING, state.sphereCheck().state());
        assertEquals(FormationState.CHECKING, state.ringCheck().state());
        assertEquals(FormationState.CHECKING, state.weavingRingCheck().state());
        assertEquals(Rotation.NONE, state.sphereRotation());
        assertEquals(-1L, state.voidApertureOpenedAt());
        for (String name : new String[] {"sphereCheck", "ringCheck", "weavingRingCheck",
                "matterPortPosition", "sphereRotation", "voidApertureOpenedAt",
                "nextStructureScanTick", "structureScanPhase"}) {
            assertTrue(hasField(CoreStructureState.class, name), name);
            assertFalse(hasField(blockEntity, name), name);
        }
    }

    @Test
    @DisplayName("空洞开闭只在成型边沿更新一次")
    void apertureTimestampChangesOnlyOnEdges() throws Exception {
        CoreStructureState state = new CoreStructureState();
        assertNull(state.updateAperture(10L));
        Field sphere = CoreStructureState.class.getDeclaredField("sphereCheck");
        sphere.setAccessible(true);
        sphere.set(state, StructureCheck.of(FormationState.FORMED));
        assertEquals(12L, state.updateAperture(12L));
        assertNull(state.updateAperture(13L));
        sphere.set(state, StructureCheck.of(FormationState.MISSING_BLOCK));
        assertEquals(-1L, state.updateAperture(14L));
        assertNull(state.updateAperture(15L));
    }

    @Test
    @DisplayName("首 tick 立即完整扫描，坐标相位只推迟下一轮，后续固定 20 tick 且仅到期求时代")
    void immediateScanPhasedSecondScanAndFixedInterval() throws Exception {
        FakeInspector inspector = new FakeInspector();
        CoreStructureState state = new CoreStructureState(inspector);
        int[] eraReads = {0};
        BlockPos pos = new BlockPos(1, 2, 3); // floorMod(1*31+3, 20) = 14

        state.tick(null, pos, 100L, () -> { eraReads[0]++; return 2; });
        assertEquals(1, inspector.sphereCalls);
        assertEquals(1, eraReads[0]);
        assertEquals(134L, nextScan(state));

        state.tick(null, pos, 133L, () -> { eraReads[0]++; return 2; });
        assertEquals(1, inspector.sphereCalls);
        assertEquals(1, eraReads[0], "era is not requested before a complete scan is due");
        state.tick(null, pos, 134L, () -> { eraReads[0]++; return 2; });
        assertEquals(2, inspector.sphereCalls);
        assertEquals(2, eraReads[0]);
        assertEquals(154L, nextScan(state), "phase must not lengthen later scan intervals");

        state.tick(null, pos, 153L, () -> { eraReads[0]++; return 2; });
        assertEquals(2, inspector.sphereCalls);
        state.tick(null, pos, 154L, () -> { eraReads[0]++; return 2; });
        assertEquals(3, inspector.sphereCalls);
        assertEquals(3, eraReads[0]);
        assertEquals(List.of(Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_90, Rotation.CLOCKWISE_90),
                inspector.ringRotations, "both rings must use the sphere rotation from this scan");
        assertEquals(inspector.ringRotations, inspector.weavingRotations);
    }

    @Test
    @DisplayName("每 tick 失载降级先于时代求值，失载时不扫描或读取时代")
    void unloadedStructureDowngradesBeforeEraRead() {
        FakeInspector inspector = new FakeInspector();
        CoreStructureState state = new CoreStructureState(inspector);
        int[] eraReads = {0};
        BlockPos pos = new BlockPos(0, 0, 0);
        state.tick(null, pos, 20L, () -> { eraReads[0]++; return 2; });
        assertTrue(state.sphereCheck().formed());
        assertTrue(state.ringCheck().formed());
        assertTrue(state.weavingRingCheck().formed());

        inspector.loaded = false;
        inspector.events.clear();
        state.tick(null, pos, 21L, () -> { eraReads[0]++; return 2; });

        assertEquals(1, eraReads[0]);
        assertEquals(1, inspector.sphereCalls, "unloaded path must not run another structure scan");
        assertEquals(List.of("chunks:CENTRAL_SPHERE"), inspector.events);
        assertEquals(FormationState.CHUNKS_UNLOADED, state.sphereCheck().state());
        assertEquals(FormationState.NEEDS_SPHERE, state.ringCheck().state());
        assertEquals(FormationState.NEEDS_SPHERE, state.weavingRingCheck().state());
    }

    private static long nextScan(CoreStructureState state) throws Exception {
        Field field = CoreStructureState.class.getDeclaredField("nextStructureScanTick");
        field.setAccessible(true);
        return field.getLong(state);
    }

    private static final class FakeInspector implements CoreStructureState.StructureInspector {
        private boolean loaded = true;
        private int sphereCalls;
        private final List<Rotation> ringRotations = new ArrayList<>();
        private final List<Rotation> weavingRotations = new ArrayList<>();
        private final List<String> events = new ArrayList<>();

        @Override
        public CoreStructureState.SphereResult inspectSphere(ServerLevel level, BlockPos corePos, Rotation preferred) {
            sphereCalls++;
            return new CoreStructureState.SphereResult(StructureCheck.of(FormationState.FORMED),
                    Rotation.CLOCKWISE_90);
        }

        @Override
        public StructureCheck inspectRing(ServerLevel level, BlockPos corePos, Rotation rotation) {
            ringRotations.add(rotation);
            return StructureCheck.of(FormationState.FORMED);
        }

        @Override
        public StructureCheck inspectWeavingRing(ServerLevel level, BlockPos corePos, Rotation rotation) {
            weavingRotations.add(rotation);
            return StructureCheck.of(FormationState.FORMED);
        }

        @Override
        public BlockPos findMatterPort(ServerLevel level, BlockPos corePos, Rotation rotation) {
            return null;
        }

        @Override
        public boolean chunksLoaded(StructureBlueprint blueprint, ServerLevel level,
                                    BlockPos corePos, Rotation rotation) {
            events.add("chunks:" + (blueprint == StructureBlueprint.CENTRAL_SPHERE
                    ? "CENTRAL_SPHERE" : "OTHER"));
            return loaded;
        }
    }

    private static boolean hasField(Class<?> type, String name) {
        try {
            type.getDeclaredField(name);
            return true;
        } catch (NoSuchFieldException absent) {
            return false;
        }
    }

    private static boolean isAe2Present() {
        try {
            Class.forName("appeng.api.storage.MEStorage", false, CoreStructureStateOwnershipTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException absent) {
            return false;
        }
    }

    private static Class<?> powerCoreClass() throws ClassNotFoundException {
        return Class.forName("dev.voidcore.blockentity.PowerCoreBlockEntity");
    }
}
