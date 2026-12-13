package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class VoidErosionExposureTest {
    @ParameterizedTest
    @CsvSource({
            "stone, true, true, false, STANDABLE",
            "buried, true, true, false, STANDABLE",
            "ceiling, true, true, false, STANDABLE",
            "leaves, true, true, false, STANDABLE",
            "glass, true, true, false, STANDABLE",
            "stairs, true, false, false, PROJECT",
            "slab, true, false, false, PROJECT",
            "water, true, false, true, PROJECT",
            "lava, true, false, true, PROJECT",
            "waterlogged, true, true, true, PROJECT",
            "redstone, true, true, true, PROJECT",
            "air, false, false, false, SKIP",
            "existingVoid, false, true, false, SKIP",
            "blockEntity, false, true, true, SKIP",
            "protected, false, true, false, SKIP"
    })
    void collisionAndContentsDetermineConversion(String material, boolean eligible, boolean fullCube,
                                                  boolean preserveState, VoidErosionExposure.Kind expected) {
        assertEquals(expected, VoidErosionExposure.classify(eligible, fullCube, preserveState), material);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void allLayersRoundTripIncludingHollowSurfaces(int moduleCount) {
        VoidSphereGeometry sphere = VoidSphereGeometry.ofLevel(moduleCount);
        VoidErosionFieldState state = new VoidErosionFieldState(sphere, 0);
        int released = 0;
        while (state.stage() == VoidErosionFieldState.Stage.EXPANDING) {
            int layer = state.currentExpandLayer();
            int start = state.expandStartIndex();
            int budget = state.expandBudget();
            state.advanceExpand(budget);
            for (int index = start; index < start + budget; index++) {
                int dx = sphere.offsetX(layer, index), dy = sphere.offsetY(layer, index), dz = sphere.offsetZ(layer, index);
                assertTrue(state.convertedAt(dx, dy, dz));
                if (dy >= 0) continue;
                state.markOwned(dx, dy, dz);
                if (dx == 0 && dz == 0) {
                    assertTrue(state.release(dx, dy, dz));
                    released++;
                }
            }
        }
        assertEquals(sphere.radius(), released);
        assertEquals(state.converted() - released, state.ownedCount());
        state.beginRetract(100);
        while (!state.allRetractStepsDone()) {
            int layer = state.currentRetractLayer();
            int start = state.retractStartIndex();
            int budget = state.retractBudget();
            for (int index = start; index > start - budget; index--) {
                int dx = sphere.offsetX(layer, index), dy = sphere.offsetY(layer, index), dz = sphere.offsetZ(layer, index);
                if (dy >= 0 || (dx == 0 && dz == 0)) {
                    assertFalse(state.owns(dx, dy, dz));
                } else {
                    assertTrue(state.owns(dx, dy, dz));
                    state.markRestored(dx, dy, dz);
                }
            }
            state.advanceRetract(budget);
        }
        assertEquals(state.converted(), state.restored());
        assertTrue(state.tryFinishRetract());
    }

    @Test
    void releasedCellMaskSurvivesClientRoundTrip() {
        VoidSphereGeometry sphere = VoidSphereGeometry.ofLevel(5);
        VoidErosionFieldState state = new VoidErosionFieldState(sphere, 0);
        while (state.stage() == VoidErosionFieldState.Stage.EXPANDING) state.advanceExpand(state.expandBudget());
        assertTrue(state.release(-32, 0, 0));
        assertTrue(state.release(32, 0, 0));
        int[] cells = state.releasedCells();
        assertEquals(2, cells.length);
        var released = VoidErosionFieldState.decodeReleased(sphere, cells);
        assertEquals(2, released.cardinality());
        assertTrue(released.get(sphere.ownershipIndex(-32, 0, 0)));
        assertTrue(released.get(sphere.ownershipIndex(32, 0, 0)));
        assertFalse(released.get(sphere.ownershipIndex(31, 0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> VoidErosionFieldState.decodeReleased(sphere, new int[]{sphere.boxCells()}));
        assertThrows(IllegalArgumentException.class,
                () -> VoidErosionFieldState.decodeReleased(sphere, new int[]{-1}));
    }
}
