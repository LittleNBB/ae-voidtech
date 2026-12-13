package dev.voidcore.logic;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VoidPortalPassageTest {
    private static final VoidPortalRules.Point LEFT = point(0, 0);
    private static final VoidPortalRules.Point RIGHT = point(8, 0);

    private static VoidPortalRules.Point point(double x, double z) {
        return new VoidPortalRules.Point(x, 64, z);
    }

    @Test
    void outerFacesShowTheViewAndAcceptEntryFromEitherEnd() {
        assertTrue(VoidPortalRules.isEntranceSide(LEFT, -90, -1, 0));
        assertTrue(VoidPortalRules.isEntranceSide(RIGHT, 90, 9, 0));
        assertFalse(VoidPortalRules.isEntranceSide(LEFT, -90, 1, 0));
        assertFalse(VoidPortalRules.isEntranceSide(RIGHT, 90, 7, 0));
        assertTrue(VoidPortalRules.crossesEntrance(LEFT, -90, point(-1, 0), point(1, 0)));
        assertTrue(VoidPortalRules.crossesEntrance(RIGHT, 90, point(9, 0), point(7, 0)));
        assertTrue(VoidPortalRules.exitPoint(RIGHT, 90, -0.55).x() > RIGHT.x());
        assertTrue(VoidPortalRules.exitPoint(LEFT, -90, -0.55).x() < LEFT.x());
    }

    @Test
    void passingThroughEitherBackAndContinuingOutIsLocal() {
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, point(1, 0), point(-0.1, 0)));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, point(-0.1, 0), point(-0.3, 0)));
        assertFalse(VoidPortalRules.crossesEntrance(RIGHT, 90, point(7, 0), point(8.1, 0)));
        assertFalse(VoidPortalRules.crossesEntrance(RIGHT, 90, point(8.1, 0), point(8.3, 0)));
    }

    @Test
    void touchingThePlaneTriggersOnceOnlyFromTheOutside() {
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, point(-0.3, 0), point(-0.1, 0)));
        assertTrue(VoidPortalRules.crossesEntrance(LEFT, -90, point(-0.1, 0), LEFT));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, LEFT, LEFT));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, LEFT, point(0.1, 0)));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, point(0.1, 0), LEFT));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -90, LEFT, point(-0.1, 0)));
    }

    @Test
    void fastAndObliqueStepsAreTestedAtTheIntersection() {
        assertTrue(VoidPortalRules.crossesEntrance(LEFT, 0, point(2, -2), point(-2, 2)));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, 0, point(2, -2), point(2, 2)));
        assertTrue(VoidPortalRules.crossesEntrance(LEFT, -45, point(-1, -1), point(1, 1)));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, -45, point(-2, 0), point(0, 2)));
        assertFalse(VoidPortalRules.crossesEntrance(LEFT, 0, new VoidPortalRules.Point(0, 67, -1),
                new VoidPortalRules.Point(0, 67, 1)));
    }
}
