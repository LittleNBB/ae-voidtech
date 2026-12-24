package dev.voidcore.logic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoidSlashGestureTest {
    private static final double EPSILON = 1.0e-5;

    @Test
    void onlyShortStillPressIsATap() {
        var gesture = new VoidSlashGesture(12, -5);
        gesture.update(13, -6, 5);
        assertNull(gesture.aim());
        assertTrue(gesture.isTap(5));
        assertFalse(gesture.isTap(6));
        assertFalse(gesture.isTap(120));
    }

    @Test
    void fastSwipeUsesMidpointAndNeverEditsABlock() {
        var gesture = new VoidSlashGesture(-18, 0);
        gesture.update(32, 0, 1);
        assertFalse(gesture.isTap(1));
        assertEquals(7, gesture.aim().yaw(), EPSILON);
        assertEquals(0, gesture.aim().pitch(), EPSILON);
        assertEquals(0, gesture.aim().angle(), EPSILON);
    }

    @Test
    void sameFrameReleaseKeepsItsLastMotionAndIgnoresLaterTurns() {
        var gesture = new VoidSlashGesture(-18, 0);
        gesture.finish(32, 0, 0);
        gesture.update(70, 14, 1);
        assertFalse(gesture.isTap(1));
        assertEquals(7, gesture.aim().yaw(), EPSILON);
        assertEquals(0, gesture.aim().pitch(), EPSILON);
    }

    @Test
    void motionAfterATapDoesNotCreateASlash() {
        var gesture = new VoidSlashGesture(0, 0);
        gesture.finish(2, 1, 0);
        gesture.update(57, 8, 1);
        assertTrue(gesture.isTap(1));
        assertNull(gesture.aim());
    }

    @Test
    void finalFractionOfADegreeCanCrossTheSwipeThreshold() {
        var gesture = new VoidSlashGesture(0, 0);
        gesture.update(4.9F, 0, 1);
        gesture.finish(5.1F, 0, 1);
        assertFalse(gesture.isTap(1));
        assertEquals(2.55, gesture.aim().yaw(), EPSILON);
    }

    @Test
    void crossingNorthTakesTheShortArc() {
        var gesture = new VoidSlashGesture(167, 0);
        gesture.update(-173, 0, 2);
        assertEquals(177, gesture.aim().yaw(), EPSILON);
        assertEquals(0, gesture.aim().angle(), EPSILON);
    }

    @Test
    void diagonalUsesTrueThreeDimensionalBisectorAndContinuousAngle() {
        var gesture = new VoidSlashGesture(-30, -20);
        gesture.update(30, -60, 2);
        var aim = gesture.aim();
        assertEquals(cosine(aim, -30, -20), cosine(aim, 30, -60), EPSILON);
        assertEquals(-10, aim.yaw(), EPSILON);
        assertEquals(-43.657089, aim.pitch(), EPSILON);
        assertEquals(48.411427, aim.angle(), EPSILON);
    }

    @Test
    void upwardAndDownwardCutsKeepTheirDrawingDirection() {
        var up = new VoidSlashGesture(58, -32);
        up.update(58, -88, 3);
        assertEquals(-60, up.aim().pitch(), EPSILON);
        assertEquals(90, up.aim().angle(), EPSILON);
        var down = new VoidSlashGesture(58, -88);
        down.update(58, -32, 3);
        assertEquals(-90, down.aim().angle(), EPSILON);
    }

    @Test
    void pauseLocksAngleThenTheWholeCutTracksViewCorrections() {
        var gesture = new VoidSlashGesture(0, 0);
        gesture.update(10, 1, 1);
        gesture.update(30, -12, 2);
        var locked = gesture.aim();
        gesture.update(30, -12, 3);
        gesture.update(30, -12, 4);
        gesture.update(43, -4, 5);
        assertEquals(locked.angle(), gesture.aim().angle(), EPSILON);
        assertEquals(locked.yaw() + 13, gesture.aim().yaw(), EPSILON);
        assertEquals(locked.pitch() + 8, gesture.aim().pitch(), EPSILON);
    }

    @Test
    void returningAfterAPauseKeepsTheCutAtTheMidpointThroughRelease() {
        var gesture = new VoidSlashGesture(-20, 0);
        gesture.update(20, 0, 1);
        var midpoint = gesture.aim();
        gesture.update(20, 0, 3);
        gesture.update(12, 0, 4);
        assertEquals(midpoint, gesture.aim());
        gesture.update(4, 0, 5);
        assertEquals(midpoint, gesture.aim());
        gesture.finish(0, 0, 6);
        assertEquals(0, gesture.aim().yaw(), EPSILON);
        assertEquals(midpoint.angle(), gesture.aim().angle(), EPSILON);
    }

    @Test
    void beginsReturningTowardTheMidpointWithoutMovingTheCut() {
        var gesture = new VoidSlashGesture(-20, 0);
        gesture.update(20, 0, 1);
        var midpoint = gesture.aim();
        gesture.update(10, 0, 2);
        assertEquals(midpoint, gesture.aim());
        gesture.update(1, 0, 3);
        assertEquals(midpoint, gesture.aim());
        gesture.finish(0, 0, 3);
        assertEquals(0, gesture.aim().yaw(), EPSILON);
        assertEquals(midpoint.angle(), gesture.aim().angle(), EPSILON);
    }

    @Test
    void sameTickReturnKeepsTheOriginalVerticalCutEvenInsideTheTapThreshold() {
        var gesture = new VoidSlashGesture(12, -4);
        gesture.update(12, 4, 0);
        var midpoint = gesture.aim();
        gesture.update(12, 2, 0);
        assertEquals(midpoint, gesture.aim());
        gesture.finish(12, 0, 0);
        assertFalse(gesture.isTap(0));
        assertEquals(0, gesture.aim().pitch(), EPSILON);
        assertEquals(-90, gesture.aim().angle(), EPSILON);
    }

    @Test
    void diagonalReturnHandsAimToTheCrosshairAtTheThreeDimensionalMidpoint() {
        var gesture = new VoidSlashGesture(-30, -20);
        gesture.update(30, -60, 1);
        var midpoint = gesture.aim();
        gesture.update(8, -51, 2);
        assertEquals(midpoint, gesture.aim());
        gesture.update(midpoint.yaw(), midpoint.pitch(), 3);
        assertEquals(midpoint, gesture.aim());
        gesture.finish(4, -50, 4);
        assertEquals(new VoidSlashGesture.Aim(4, -50, midpoint.angle()), gesture.aim());
    }

    @Test
    void fastReturnAcrossTheMidpointAndYawWrapKeepsTheOriginalAngle() {
        var gesture = new VoidSlashGesture(164, 0);
        gesture.update(-156, 0, 1);
        assertEquals(-176, gesture.aim().yaw(), EPSILON);
        gesture.update(-175, 0, 2);
        assertEquals(-176, gesture.aim().yaw(), EPSILON);
        gesture.finish(-176, 0, 3);
        assertEquals(-176, gesture.aim().yaw(), EPSILON);
        assertEquals(0, gesture.aim().pitch(), EPSILON);
        assertEquals(0, gesture.aim().angle(), EPSILON);
    }

    @Test
    void returningWithinMouseToleranceAllowsFineTuningBackTowardTheEnd() {
        var gesture = new VoidSlashGesture(23, 0);
        gesture.update(-23, 0, 1);
        gesture.update(-0.2F, 0, 2);
        gesture.finish(-0.2F, 0.1F, 3);
        assertEquals(-0.2, gesture.aim().yaw(), EPSILON);
        assertEquals(0.1, gesture.aim().pitch(), EPSILON);
        assertEquals(180, Math.abs(gesture.aim().angle()), EPSILON);
    }

    @Test
    void waitingBeforeFirstMovementDoesNotLockTheStartPoint() {
        var gesture = new VoidSlashGesture(1, 0);
        gesture.update(1, 0, 30);
        gesture.update(12, 0, 31);
        gesture.update(27, 0, 32);
        assertEquals(14, gesture.aim().yaw(), EPSILON);
    }

    @Test
    void oppositeViewsAndPolesHaveFiniteDirections() {
        var halfTurn = new VoidSlashGesture(15, 0);
        halfTurn.update(195, 0, 2);
        assertEquals(105, halfTurn.aim().yaw(), EPSILON);
        assertTrue(halfTurn.aim().valid());
        var pole = new VoidSlashGesture(-90, -80);
        pole.update(90, -80, 2);
        assertEquals(-90, pole.aim().pitch(), EPSILON);
        assertTrue(pole.aim().valid());
    }

    @Test
    void invalidAnglesAreRejected() {
        assertFalse(new VoidSlashGesture.Aim(Float.NaN, 0, 0).valid());
        assertFalse(new VoidSlashGesture.Aim(0, 91, 0).valid());
        assertFalse(new VoidSlashGesture.Aim(0, 0, Float.POSITIVE_INFINITY).valid());
    }

    @Test
    void aimValidityKeepsInclusiveDocumentedBounds() {
        assertTrue(new VoidSlashGesture.Aim(-180, -90, -180).valid());
        assertTrue(new VoidSlashGesture.Aim(180, 90, 180).valid());
        assertFalse(new VoidSlashGesture.Aim(0, -91, 0).valid());
        assertFalse(new VoidSlashGesture.Aim(181, 0, 0).valid());
        assertFalse(new VoidSlashGesture.Aim(0, 0, -181).valid());
    }

    private static double cosine(VoidSlashGesture.Aim aim, double yaw, double pitch) {
        double first = Math.toRadians(aim.pitch());
        double second = Math.toRadians(pitch);
        return Math.sin(first) * Math.sin(second)
                + Math.cos(first) * Math.cos(second) * Math.cos(Math.toRadians(aim.yaw() - yaw));
    }
}
