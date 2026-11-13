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
    void itRisesFasterAndFasterThenBrakesOverThePlayerAndShutsOnlyBehindThem() {
        assertEquals(DepthLunge.FROM, DepthLunge.below(0), 1e-9);
        assertEquals(DepthLunge.FROM, DepthLunge.below(DepthLunge.WARN), 1e-9);
        assertEquals(-DepthLunge.OVER, DepthLunge.below(DepthLunge.STOP), 1e-9);
        assertEquals(-DepthLunge.OVER, DepthLunge.below(DepthLunge.STOP + 1), 1e-9);
        // Faster and faster while far, then braking evenly to a stop: no jump in place or in speed anywhere.
        // (From its first tenth of a second, far beyond sight, where x^1.25 sets off at a speed already.)
        double dt = 0.001, t0 = DepthLunge.WARN + 0.1;
        double lastV = (DepthLunge.below(t0 - dt) - DepthLunge.below(t0)) / dt, first = DepthLunge.below(DepthLunge.WARN) - DepthLunge.below(DepthLunge.WARN + 0.5);
        double peak = 0;
        for (double t = t0; t < DepthLunge.STOP - dt; t += dt) {
            double v = (DepthLunge.below(t) - DepthLunge.below(t + dt)) / dt;
            assertTrue(v >= 0, "it goes back at " + t);
            assertTrue(Math.abs(v - lastV) < 0.5, "its speed jumps at " + t + ": " + lastV + " to " + v);
            lastV = v;
            peak = Math.max(peak, v);
        }
        assertTrue(peak * 0.5 > first, "no lunge: " + peak + " b/s at most");
        assertTrue(lastV < 1, "it does not stop: " + lastV);
        assertEquals(0, DepthLunge.maw(DepthLunge.WARN - 1), 1e-9);
        // Half open as the rise begins, so its ring of teeth is seen coming as it comes into sight.
        assertEquals(0.5, DepthLunge.maw(DepthLunge.WARN), 1e-9);
        assertEquals(1, DepthLunge.maw(DepthLunge.WARN + 1.5), 1e-9);
        // Wide open until the player is past the rim, inside it; wholly shut behind them by the end.
        for (double t = DepthLunge.WARN + 1.5; t <= DepthLunge.STOP; t += 0.01) {
            if (-DepthLunge.below(t) <= DepthLunge.SHUT_FROM) {
                assertEquals(1, DepthLunge.maw(t), 1e-9, "shutting with the player " + DepthLunge.below(t) + " short");
            }
        }
        assertEquals(0, DepthLunge.maw(DepthLunge.STOP), 1e-9);
        // Shutting takes a while, not a snap: from wide to shut over at least half a second.
        double from = Double.NaN, to = Double.NaN;
        for (double t = DepthLunge.WARN + 1.5; t <= DepthLunge.STOP; t += 0.001) {
            if (Double.isNaN(from) && DepthLunge.maw(t) < 0.99) {
                from = t;
            }
            if (Double.isNaN(to) && DepthLunge.maw(t) < 0.01) {
                to = t;
            }
        }
        assertTrue(to - from > 0.5, "it shuts in " + (to - from) + " s");
        assertTrue(!DepthLunge.done(DepthLunge.STOP));
        assertTrue(DepthLunge.done(DepthLunge.STOP + DepthLunge.HOLD));
        // Head up: the player is ahead of its tip, on its axis.
        double[] b = DepthLunge.pose(DepthLunge.WARN, 5, 100, 5, 1, 0).body(5, 100, 5);
        assertEquals(-DepthLunge.FROM, b[0], 0.5);
        assertEquals(0, Math.hypot(b[1], b[2]), 1e-6);
    }
}
