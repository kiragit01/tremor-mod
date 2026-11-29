package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthRouteTest {
    @Test
    void everyLegIsASprintSwimLongTurningGentlyAndNeverDoublingBack() {
        for (long seed = 0; seed < 300; seed++) {
            DepthRoute r = DepthRoute.of(seed, 0.5, 160, 0.5);
            assertEquals(DepthRoute.SHELTERS + 2, r.count());
            double[] first = leg(r, 0);
            for (int i = 0; i + 1 < r.count(); i++) {
                double[] d = leg(r, i);
                double len = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
                assertTrue(len >= DepthRoute.LEG_MIN - 1e-9 && len <= DepthRoute.LEG_MAX + 1e-9, "leg " + len);
                // 10 to 13 seconds of sprint-swim against 15 of air.
                assertTrue(len / DepthRoute.SWIM >= 9.9 && len / DepthRoute.SWIM <= 13.1, "seconds " + len / DepthRoute.SWIM);
                assertEquals(len, r.s(i + 1) - r.s(i), 1e-9);
                assertTrue(Math.abs(d[1]) <= DepthRoute.DY_MAX + 1e-9 && Math.abs(d[1]) >= DepthRoute.DY_MIN - 1e-9, "dy " + d[1]);
                assertTrue(r.y(i + 1) <= 160 + DepthRoute.ABOVE && r.y(i + 1) >= 160 - DepthRoute.BELOW);
                assertTrue(flatAngle(first, d) <= 60 + 1e-6, "wanders " + flatAngle(first, d));
                if (i > 0) {
                    double turn = flatAngle(leg(r, i - 1), d);
                    assertTrue(turn <= 30 + 1e-6 && turn >= 8 - 1e-6, "turn " + turn);
                }
            }
            // Away from the creature's side (+z).
            assertTrue(first[2] < 0);
        }
    }

    @Test
    void theSameSeedTheSameRouteAndTheWayAlongItIsContinuous() {
        DepthRoute a = DepthRoute.of(42, 0.5, 160, 0.5), b = DepthRoute.of(42, 0.5, 160, 0.5);
        assertArrayEquals(a.point(123.4), b.point(123.4));
        assertNotEquals(a.x(3), DepthRoute.of(43, 0.5, 160, 0.5).x(3));
        assertArrayEquals(new double[]{a.x(2), a.y(2), a.z(2)}, a.point(a.s(2)), 1e-9);
        double[] prev = a.point(-80);
        for (double s = -79.5; s < a.length() + 80; s += 0.5) {
            double[] p = a.point(s);
            assertTrue(dist(prev, p) <= 0.5 + 1e-9 && dist(prev, p) > 0.4, "at " + s); // a chord across a corner is a little short
            prev = p;
            double[] h = a.heading(s);
            assertEquals(1, Math.sqrt(h[0] * h[0] + h[1] * h[1] + h[2] * h[2]), 1e-9);
        }
        // Before the start the route runs straight back along its first leg.
        assertArrayEquals(new double[]{a.x(0), a.y(0), a.z(0)}, a.point(0), 1e-9);
        double[] h = a.heading(-10), d = leg(a, 0);
        assertEquals(1, (h[0] * d[0] + h[1] * d[1] + h[2] * d[2]) / Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]), 1e-9);
    }

    private static double[] leg(DepthRoute r, int i) {
        return new double[]{r.x(i + 1) - r.x(i), r.y(i + 1) - r.y(i), r.z(i + 1) - r.z(i)};
    }

    private static double flatAngle(double[] a, double[] b) {
        double dot = a[0] * b[0] + a[2] * b[2], len = Math.hypot(a[0], a[2]) * Math.hypot(b[0], b[2]);
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, dot / len))));
    }

    @Test
    void theRouteNeverGoesDownWhereTheSwimmerIsHeldOffTheBottom() {
        for (long seed = 0; seed < 300; seed++) {
            for (double start : new double[]{85, 110, 150}) {
                DepthRoute r = DepthRoute.of(seed, 0.5, start, 0.5);
                for (int i = 0; i < r.count(); i++) {
                    org.junit.jupiter.api.Assertions.assertTrue(r.y(i) >= DepthRoute.LOWEST - 1e-9,
                            "seed " + seed + " from " + start + ": point " + i + " at " + r.y(i));
                }
            }
        }
    }

    private static double dist(double[] a, double[] b) {
        return Math.sqrt((a[0] - b[0]) * (a[0] - b[0]) + (a[1] - b[1]) * (a[1] - b[1]) + (a[2] - b[2]) * (a[2] - b[2]));
    }
}
