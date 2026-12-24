package dev.voidcore.logic;

import dev.voidcore.logic.VoidSlashGesture.Aim;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoidSlashSweepTest {
    private static final double EPSILON = 1.0e-6;

    @Test
    void travelAndCutStayPerpendicularAtEveryPitch() {
        for (int pitch : new int[]{-90, -46, 0, 72, 90}) {
            for (int yaw : new int[]{-178, -80, 0, 25, 179}) {
                for (int angle : new int[]{-126, -11, 0, 49, 90}) {
                    var cut = new VoidSlashSweep(new Aim(yaw, pitch, angle));
                    assertEquals(1, cut.forward().dot(cut.forward()), EPSILON);
                    assertEquals(1, cut.axis().dot(cut.axis()), EPSILON);
                    assertEquals(0, cut.forward().dot(cut.axis()), EPSILON);
                }
            }
        }
    }

    @Test
    void tipsTravelTogetherAndHitThinObstaclesBetweenTicks() {
        var cut = new VoidSlashSweep(new Aim(0, 0, 0));
        assertEquals(2.37, cut.contact(2, 3, .96, -.2, 2.37, 1.2, .2, 2.38), EPSILON);
        assertEquals(Double.POSITIVE_INFINITY, cut.contact(2, 3, 1.01, -.2, 2.37, 1.2, .2, 2.38));
        assertEquals(Double.POSITIVE_INFINITY, cut.contact(2, 3, -.5, -.5, 3.01, .5, .5, 4));
    }

    @Test
    void ascendingCutDoesNotHitTheEmptyCornersOfItsBoundingBox() {
        var cut = new VoidSlashSweep(new Aim(0, 0, 45));
        assertEquals(1.5, cut.contact(0, 2, -.7, .6, 1.5, -.6, .7, 1.7), EPSILON);
        assertEquals(Double.POSITIVE_INFINITY, cut.contact(0, 2, .6, .6, 1.5, .7, .7, 1.7));
    }

    @Test
    void canFlyStraightUpDownAndAcrossANonCardinalView() {
        var up = new VoidSlashSweep(new Aim(77, -90, 0));
        var down = new VoidSlashSweep(new Aim(27, 90, -60));
        assertEquals(3.1, up.contact(3, 4, -.1, 3.1, -.1, .1, 3.2, .1), EPSILON);
        assertEquals(3.1, down.contact(3, 4, -.1, -3.2, -.1, .1, -3.1, .1), EPSILON);
        var diagonal = new VoidSlashSweep(new Aim(-45, 0, 90));
        assertEquals(Math.sqrt(8), diagonal.contact(0, 4, 2, .3, 2, 3, .4, 3), EPSILON);
    }

    @Test
    void threeTickWakeRetractsAfterImpactAndNeverOvershoots() {
        double stop = 4.25;
        assertEquals(2, VoidSlashSweep.front(0, stop), EPSILON);
        assertEquals(3.5, VoidSlashSweep.front(1.5, stop), EPSILON);
        assertEquals(stop, VoidSlashSweep.front(4, stop), EPSILON);
        assertEquals(2, VoidSlashSweep.rear(1, stop), EPSILON);
        assertEquals(3, VoidSlashSweep.rear(4, stop), EPSILON);
        assertEquals(stop, VoidSlashSweep.rear(5.25, stop), EPSILON);
        assertEquals(.45, VoidSlashSweep.front(0, .45), EPSILON);
        assertEquals(.45, VoidSlashSweep.rear(3, .45), EPSILON);
    }

    @Test
    void wakeOnlyCoversPointsPassedByTheVisibleCut() {
        var cut = new VoidSlashSweep(new Aim(0, 0, 0));
        for (int age = 0; age < 7; age++) {
            double from = VoidSlashSweep.rear(age, 6);
            double to = VoidSlashSweep.front(age, 6);
            assertEquals(Double.POSITIVE_INFINITY, cut.contact(from, to, -.1, -.1, -.3, .1, .1, 1.999));
            assertTrue(from <= to && to - from <= VoidSlashSweep.TRAIL_TICKS);
        }
    }

    @Test
    void nearbyWallClosesInPlaceForThreeTicks() {
        for (double stop : new double[]{.45, 1.99, 2, 2.25, 6, 18}) {
            double impact = Math.max(0, stop - VoidSlashSweep.REACH);
            assertEquals(impact + 3, VoidSlashSweep.duration(stop), EPSILON);
            assertEquals(Math.min(2, stop), VoidSlashSweep.rear(0, stop), EPSILON);
            assertEquals(stop, VoidSlashSweep.front(impact, stop), EPSILON);
            assertEquals(stop, VoidSlashSweep.rear(impact + 3, stop), EPSILON);
        }
    }

    @Test
    void zeroStopHasNoVisibleTravelButStillCloses() {
        assertEquals(0, VoidSlashSweep.front(0, 0), EPSILON);
        assertEquals(0, VoidSlashSweep.rear(0, 0), EPSILON);
        assertEquals(3, VoidSlashSweep.duration(0), EPSILON);
        assertEquals(0, VoidSlashSweep.front(2, 0), EPSILON);
    }
}
