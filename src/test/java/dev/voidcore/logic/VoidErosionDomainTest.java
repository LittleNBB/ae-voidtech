package dev.voidcore.logic;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VoidErosionDomainTest {
    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void frontAndFogFollowTheLayerBudget(int modules) {
        VoidSphereGeometry sphere = VoidSphereGeometry.ofLevel(modules);
        VoidErosionFieldState state = new VoidErosionFieldState(sphere, 50);
        assertEquals(0, state.activeLayers());
        int ticks = 0;
        while (state.stage() == VoidErosionFieldState.Stage.EXPANDING) {
            int before = state.activeLayers();
            state.advanceExpand(state.expandBudget());
            assertTrue(state.activeLayers() == before || state.activeLayers() == before + 1);
            assertEquals(state.activeLayers() > 0, VoidErosionExposure.covers(state.activeLayers(), 0, 0, 0));
            assertFalse(VoidErosionExposure.covers(state.activeLayers(), state.activeLayers(), 0, 0));
            assertTrue(++ticks <= sphere.totalTickCost());
        }
        assertEquals(sphere.totalTickCost(), ticks);
        assertEquals(sphere.layerCount(), state.activeLayers());
        assertEquals(1.0F, VoidErosionExposure.progress(state.activeLayers(), sphere.radius()));
        assertTrue(state.beginRetract(50 + ticks));
        while (!state.allRetractStepsDone()) {
            int before = state.activeLayers();
            state.advanceRetract(state.retractBudget());
            assertTrue(state.activeLayers() == before || state.activeLayers() == before - 1);
        }
        assertEquals(0, state.activeLayers());
        assertTrue(state.tryFinishRetract());
    }

    @Test
    void cancellationDoesNotRevealUnreachedLayers() {
        VoidErosionFieldState state = new VoidErosionFieldState(VoidSphereGeometry.ofLevel(5), 0);
        for (int tick = 0; tick < 4; tick++) state.advanceExpand(state.expandBudget());
        state.beginRetract(4);
        assertEquals(4, state.activeLayers());
        int ticks = 0;
        while (!state.allRetractStepsDone()) {
            state.advanceRetract(state.retractBudget());
            assertTrue(++ticks <= 4);
        }
        assertEquals(0, state.activeLayers());
    }

    @Test
    void wandReleasesOnlyTheSelectedCellForThisField() {
        VoidErosionFieldState state = new VoidErosionFieldState(VoidSphereGeometry.ofLevel(1), 0);
        assertFalse(state.release(0, -1, 0));
        for (int tick = 0; tick < 3; tick++) state.advanceExpand(state.expandBudget());
        assertTrue(state.convertedAt(0, -1, 0));
        assertTrue(state.release(0, -1, 0));
        assertFalse(state.release(0, -1, 0));
        assertTrue(state.convertedAt(0, -2, 0));
        while (state.stage() == VoidErosionFieldState.Stage.EXPANDING) state.advanceExpand(state.expandBudget());
        assertFalse(state.convertedAt(0, -1, 0));
        assertTrue(state.convertedAt(0, -2, 0));
        assertTrue(state.beginRetract(40));
        assertFalse(state.convertedAt(0, -1, 0));
    }

    @Test
    void wandClearsOwnershipAndMiningCannotBeUndoneByRetraction() {
        VoidErosionFieldState state = new VoidErosionFieldState(VoidSphereGeometry.ofLevel(1), 0);
        for (int tick = 0; tick < 3; tick++) state.advanceExpand(state.expandBudget());
        state.markOwned(0, -1, 0);
        state.markOwned(0, -2, 0);
        assertTrue(state.release(0, -1, 0));
        assertFalse(state.owns(0, -1, 0));
        assertEquals(1, state.restored());
        state.markOwned(0, -1, 0);
        assertFalse(state.owns(0, -1, 0));
        assertTrue(state.owns(0, -2, 0));
        state.beginRetract(10);
        state.markRestored(0, -2, 0);
        while (!state.allRetractStepsDone()) state.advanceRetract(state.retractBudget());
        assertTrue(state.tryFinishRetract());
    }

    @Test
    void partiallyWrittenOuterLayerIsNotSkippedOnCancel() {
        VoidSphereGeometry sphere = VoidSphereGeometry.ofLevel(5);
        VoidErosionFieldState state = new VoidErosionFieldState(sphere, 0);
        while (state.currentExpandLayer() < 13) state.advanceExpand(state.expandBudget());
        state.markOwned(13, 0, 0);
        state.advanceExpand(state.expandBudget());
        assertEquals(13, state.currentExpandLayer());
        assertTrue(state.layerCursor() > 0);
        state.beginRetract(14);
        assertEquals(13, state.currentRetractLayer());
        assertTrue(state.owns(13, 0, 0));
        assertTrue(state.convertedAt(13, 0, 0));
    }

    @Test
    void emptyFieldCanCloseBeforeItsFirstTick() {
        VoidErosionFieldState state = new VoidErosionFieldState(VoidSphereGeometry.ofLevel(1), 0);
        state.beginRetract(0);
        assertEquals(0, state.activeLayers());
        assertTrue(state.tryFinishRetract());
    }

    @Test
    void roundedVoxelShellsCannotShareADiagonalCell() {
        assertTrue(VoidErosionRules.spheresOverlap(32, 1, 0, 16, 16));
        assertTrue(VoidErosionRules.spheresOverlap(-1, 0, -48, 32, 16));
        assertFalse(VoidErosionRules.spheresOverlap(33, 0, 0, 16, 16));
        assertFalse(VoidErosionRules.spheresOverlap(32, 12, 0, 16, 16));
        assertFalse(VoidErosionRules.spheresOverlap(0, 0, 60000000, 32, 32));
    }

    @Test
    void recoveryRequiresOrphanedFieldSnapshotAndUnchangedBlock() {
        assertTrue(VoidErosionRules.recoverable(true, true, false));
        assertFalse(VoidErosionRules.recoverable(false, true, false));
        assertFalse(VoidErosionRules.recoverable(true, false, false));
        assertFalse(VoidErosionRules.recoverable(true, true, true));
    }

    @Test
    void unusableSnapshotDoesNotKeepAFieldOrChunkAlive() {
        VoidErosionFieldState state = new VoidErosionFieldState(VoidSphereGeometry.ofLevel(1), 0);
        state.advanceExpand(1);
        state.markOwned(0, 0, 0);
        state.beginRetract(1);
        state.advanceRetract(1);
        assertFalse(state.recordRestore(0, 0, 0, VoidErosionRules.RestoreDecision.RETRY));
        assertFalse(state.tryFinishRetract());
        assertTrue(state.recordRestore(0, 0, 0, VoidErosionRules.RestoreDecision.ABANDON));
        assertTrue(state.tryFinishRetract());
        assertEquals(1, state.abandoned());
        assertEquals(0, state.restored());
    }

    @Test
    void wandRestoresPreexistingVoidOnceWithoutTakingOwnership() {
        assertEquals(VoidErosionRules.WandAction.RESTORE_EXISTING, VoidErosionRules.wandAction(false, true));
        assertEquals(VoidErosionRules.WandAction.RESTORE_FIELD, VoidErosionRules.wandAction(true, true));
        assertEquals(VoidErosionRules.WandAction.RELEASE_SURFACE, VoidErosionRules.wandAction(false, false));
        assertEquals(VoidErosionRules.WandAction.RELEASE_SURFACE, VoidErosionRules.wandAction(true, false));
    }

    @Test
    void crossingIsOneWayOnlyWhileActiveAndUnarmored() {
        assertFalse(VoidErosionRules.blocksExit(true, false, false, true));
        assertFalse(VoidErosionRules.blocksExit(true, false, true, true));
        assertTrue(VoidErosionRules.blocksExit(true, false, true, false));
        assertFalse(VoidErosionRules.blocksExit(true, true, true, false));
        assertFalse(VoidErosionRules.blocksExit(false, false, true, false));
        assertFalse(VoidErosionRules.blocksExit(true, false, false, false));
    }

    @Test
    void fogGrowsAtVisibleDistancesWithoutChangingFinalVisibility() {
        for (int radius : new int[]{16, 20, 24, 28, 32}) {
            float last = 0;
            for (int layer = 1; layer <= radius + 1; layer++) {
                float strength = VoidErosionExposure.progress(layer, radius);
                float far = VoidErosionExposure.fogEnd(strength, radius);
                float opacity = (radius - 1.5F) / (far - 1.5F);
                assertTrue(opacity > last);
                assertEquals(strength * (radius - 1.5F) / (radius * 1.6F - 1.5F), opacity, 0.0001F);
                last = opacity;
            }
            assertEquals(radius * 1.6F, VoidErosionExposure.fogEnd(1.0F, radius));
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 4, 5})
    void shellContainsExactlyTheOutwardFacesFromTopDown(int modules) {
        VoidSphereGeometry sphere = VoidSphereGeometry.ofLevel(modules);
        int radius = sphere.radius();
        Set<Integer> faces = new HashSet<>();
        int previousHeight = radius;
        int[][] steps = {{0,-1,0}, {0,1,0}, {0,0,-1}, {0,0,1}, {-1,0,0}, {1,0,0}};
        for (VoidErosionExposure.Face face : VoidErosionExposure.shell(sphere)) {
            assertTrue(face.dy() <= previousHeight);
            previousHeight = face.dy();
            assertTrue(faces.add(6 * sphere.ownershipIndex(face.dx(), face.dy(), face.dz()) + face.side()));
        }
        assertEquals(-radius, previousHeight);
        for (int index = 0; index < sphere.cellCount(); index++) {
            int dx = sphere.cellX(index), dy = sphere.cellY(index), dz = sphere.cellZ(index);
            assertTrue(VoidErosionExposure.covers(sphere.layerCount(), dx, dy, dz));
            for (int side = 0; side < steps.length; side++) {
                int[] step = steps[side];
                if (!sphere.inside(dx + step[0], dy + step[1], dz + step[2])) {
                    assertTrue(faces.remove(6 * sphere.ownershipIndex(dx, dy, dz) + side));
                }
            }
        }
        assertTrue(faces.isEmpty());
    }

    @Test
    void noDistantOverflowAndNoSuddenFog() {
        assertFalse(VoidErosionExposure.covers(33, 65536, 0, 0));
        assertFalse(VoidErosionExposure.covers(33, -30000000, 0, 0));
        assertEquals(0, VoidErosionExposure.progress(0, 16));
        assertTrue(VoidErosionExposure.progress(1, 16) < 0.05F);
        assertEquals(0.5F, VoidErosionExposure.progress(8.5F, 16), 0.001F);
        assertEquals(4.0F, VoidErosionRules.FIELD_DAMAGE);
    }

    @Test
    void textureRepeatsEveryFourBlocksOnAllFaces() {
        for (int side = 0; side < 6; side++) {
            for (int cell = -6; cell < 6; cell++) {
                float start = VoidErosionExposure.textureU(side, cell, cell, 0, 0);
                float end = VoidErosionExposure.textureU(side, cell, cell, 1, 1);
                float top = VoidErosionExposure.textureV(side, cell, cell, 0, 0);
                float bottom = VoidErosionExposure.textureV(side, cell, cell, 1, 1);
                assertEquals(0.25F, Math.abs(start - end));
                assertEquals(0.25F, Math.abs(top - bottom));
                assertEquals(start, VoidErosionExposure.textureU(side, cell + 4, cell + 4, 0, 0));
                assertEquals(top, VoidErosionExposure.textureV(side, cell + 4, cell + 4, 0, 0));
                assertEquals(end % 1, VoidErosionExposure.textureU(side, cell + 1, cell + 1, 0, 0) % 1);
                assertEquals(bottom % 1, VoidErosionExposure.textureV(side, cell + 1, cell + 1, 0, 0) % 1);
            }
        }
    }

    @Test
    void aSectionOnlyRebuildsWhenTheMovingFrontCrossesIt() {
        assertFalse(VoidErosionExposure.sectionChanged(0, 0, 0, 30, 31));
        assertTrue(VoidErosionExposure.sectionChanged(-16, 0, 0, 1, 2));
        assertTrue(VoidErosionExposure.sectionChanged(16, 0, 0, 16, 17));
        assertTrue(VoidErosionExposure.sectionChanged(16, 0, 0, 17, 16));
        assertFalse(VoidErosionExposure.sectionChanged(16, 16, 16, 16, 17));
        assertFalse(VoidErosionExposure.sectionChanged(0, 0, 0, 17, 17));
    }

    @ParameterizedTest
    @ValueSource(ints = {16, 20, 24, 28, 32})
    void shellOpensAtTheCrownAndClosesAtTheBottom(int radius) {
        assertEquals(radius + 1, VoidErosionExposure.shellFloor(0, radius));
        assertEquals(radius, VoidErosionExposure.shellFloor(1, radius));
        int last = radius;
        for (int layers = 2; layers <= radius + 1; layers++) {
            int floor = VoidErosionExposure.shellFloor(layers, radius);
            assertTrue(floor < last);
            assertTrue(floor >= -radius);
            last = floor;
        }
        assertEquals(-radius, last);
    }
}
