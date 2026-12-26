package tremor.core.burst;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisitTest {
    /** Out of sight above, fast, ever softer, the nearest and away: with no jump in place or speed. */
    @Test
    void dropsAndIsSnappedBack() {
        assertTrue(Visit.rings(Visit.DROPS) > 400 && Visit.rings(Visit.GONE) > 400);
        assertTrue(Visit.size(Visit.DROPS) == 0 && Visit.size(Visit.LOW) == 1 && Visit.size(Visit.GONE) == 0);
        assertEquals(Visit.NEAR, Visit.rings(Visit.LOW), 1e-9);
        double step = 0.01, was = Visit.rings(Visit.DROPS + step) - Visit.rings(Visit.DROPS);
        for (double s = Visit.DROPS; s < Visit.GONE; s += step) {
            double v = Visit.rings(s + step) - Visit.rings(s);
            assertTrue(Math.abs(v - was) < 0.12, "a jerk at " + s);
            assertTrue(Visit.body(s) > 80 && Visit.body(s) > 3 * Visit.rings(s), "its body at " + Visit.body(s));
            was = v;
        }
    }

    /**
     * Whichever way the player looks: no block of the rings lies in another at any moment, none comes over the player's
     * head nor into the plain they stand on, and when they are nearest an eye is right before the face.
     */
    @Test
    void theRingsComeToTheFaceAndTouchNothing() {
        Rings r = new Rings(7);
        double[] nearest = {9, 9, 9};
        int eyes = 0;
        for (int n = 0; n < 5; n++) {
            double up = Rings.LEAST + (1 - Rings.LEAST) * n / 4, way = 1.3 * n;
            for (double s = Visit.DROPS; s < Visit.GONE; s += 0.02) {
                r.pose(s, Math.cos(way), Math.sin(way), up, 0, 0, 0);
                double[][][] axes = new double[r.count][][];
                for (int j = 0; j < r.count; j++) {
                    double[] m = r.turned[j];
                    axes[j] = new double[][]{{m[0], m[3], m[6]}, {m[1], m[4], m[7]}, {m[2], m[5], m[8]}};
                    double far = Math.sqrt(r.x[j] * r.x[j] + r.y[j] * r.y[j] + r.z[j] * r.z[j]);
                    nearest[r.ring[j]] = Math.min(nearest[r.ring[j]], far - 0.8661 * r.size[j]);
                    double low = r.y[j] - r.size[j] / 2 * (Math.abs(m[3]) + Math.abs(m[4]) + Math.abs(m[5]));
                    assertTrue(low > -1.62, String.format("a block of ring %d in the ground, %.2f, at %.2f, up %.2f", r.ring[j], low, s, up));
                    if (r.eye[j]) {
                        assertEquals(1, -(r.x[j] * m[2] + r.y[j] * m[5] + r.z[j] * m[8]) / far, 1e-6, "an eye looks past the player");
                    }
                }
                for (int i = 0; i < r.count; i++) {
                    for (int j = i + 1; j < r.count; j++) {
                        double[] p = {r.x[j] - r.x[i], r.y[j] - r.y[i], r.z[j] - r.z[i]};
                        if (Math.abs(p[0]) < 3.3 && Math.abs(p[1]) < 3.3 && Math.abs(p[2]) < 3.3) {
                            double deep = AngelTest.depth(p, axes[i], r.size[i], axes[j], r.size[j]);
                            assertTrue(deep < 0.02, String.format("%.2f of a block of ring %d in one of ring %d at %.2f, up %.2f", deep, r.ring[i], r.ring[j], s, up));
                        }
                    }
                }
            }
            r.pose(Visit.LOW, Math.cos(way), Math.sin(way), up, 0, 0, 0);
            double level = Math.sqrt(1 - up * up);
            for (int j = 0; j < r.count; j++) {
                double before = r.x[j] * Math.cos(way) * level + r.y[j] * up + r.z[j] * Math.sin(way) * level;
                eyes += r.eye[j] && before > 2.9 && before < 3.1 && r.x[j] * r.x[j] + r.y[j] * r.y[j] + r.z[j] * r.z[j] - before * before < 0.01 ? 1 : 0;
            }
        }
        System.out.printf("rings: %d pieces, nearest to the player's eyes %.2f, %.2f, %.2f%n", r.count, nearest[0], nearest[1], nearest[2]);
        assertTrue(nearest[0] > 1.3 && nearest[1] > 1.3 && nearest[2] > 1.3, "a block over the head");
        assertEquals(5, eyes, "no eye before the face");
    }
}
