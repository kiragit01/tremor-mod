package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthLungeTest {
    @Test
    void outOfBoundsIsFarFromTheRouteOrNearTheFloor() {
        DepthRoute r = DepthRoute.of(7, 0.5, 110, 0.5);
        assertFalse(DepthLunge.out(r.x(3), r.y(3), r.z(3), r, 0, 0));
        assertTrue(DepthLunge.out(r.x(3) + DepthLunge.FAR + 10, r.y(3), r.z(3), r, 0, 0));
        assertTrue(DepthLunge.out(r.x(3), DepthLunge.FLOOR_Y - 1, r.z(3), r, 0, 0));
        assertFalse(DepthLunge.out(30, 110, 30, null, 0, 0));
        assertTrue(DepthLunge.out(90, 110, 0, null, 0, 0));
    }

    @Test
    void itRisesFromBeyondSightFasterAndFasterAndClosesOverThePlayer() {
        assertEquals(DepthLunge.FROM, DepthLunge.below(0), 1e-9);
        // At the edge of sight (the visibility of 48) as the rise begins: the whole rise is seen.
        assertTrue(DepthLunge.below(DepthLunge.WARN) < 48 && DepthLunge.below(DepthLunge.WARN) > 40);
        assertEquals(-DepthLunge.OVER, DepthLunge.below(DepthLunge.WARN + DepthLunge.RISE), 1e-9);
        double early = DepthLunge.below(DepthLunge.WARN) - DepthLunge.below(DepthLunge.WARN + 0.5);
        double late = DepthLunge.below(DepthLunge.WARN + 2) - DepthLunge.below(DepthLunge.WARN + 2.5);
        assertTrue(late > 1.5 * early);
        assertEquals(0, DepthLunge.maw(DepthLunge.WARN - 1), 1e-9);
        // Half open as the rise begins, so its ring of teeth is seen coming from the edge of sight.
        assertEquals(0.5, DepthLunge.maw(DepthLunge.WARN), 1e-9);
        assertEquals(1, DepthLunge.maw(DepthLunge.WARN + 1.5), 1e-9);
        assertTrue(DepthLunge.maw(DepthLunge.WARN + DepthLunge.RISE) < 0.3);
        assertTrue(DepthLunge.done(DepthLunge.WARN + DepthLunge.RISE));
        // Head up: the player is ahead of its tip, on its axis.
        double[] b = DepthLunge.pose(DepthLunge.WARN, 5, 100, 5, 1, 0).body(5, 100, 5);
        assertEquals(-DepthLunge.below(DepthLunge.WARN), b[0], 0.5);
        assertEquals(0, Math.hypot(b[1], b[2]), 1e-6);
    }
}
