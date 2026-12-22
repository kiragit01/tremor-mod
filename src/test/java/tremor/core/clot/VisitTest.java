package tremor.core.clot;

import org.junit.jupiter.api.Test;
import tremor.core.noise.PerlinNoise;

import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VisitTest {
    /** Out of sight above, fast, ever softer, still for a moment at the lowest and away: with no jump in place or speed. */
    @Test
    void dropsAndIsSnappedBack() {
        assertTrue(Visit.over(Visit.DROPS) > 1000 && Visit.over(Visit.GONE) > 1000);
        assertTrue(Visit.size(Visit.DROPS) == 0 && Visit.size(Visit.LOW) == 1 && Visit.size(Visit.GONE) == 0);
        assertEquals(0, Visit.over(Visit.LOW), 1e-9);
        assertEquals(0, Visit.over(Visit.SNAPS), 1e-9);
        double step = 0.01, was = Visit.over(0.01) - Visit.over(0);
        for (double s = 0.01; s < Visit.GONE; s += step) {
            double v = Visit.over(s + step) - Visit.over(s);
            assertTrue(Math.abs(v - was) < 0.15, "a jerk at " + s);
            assertTrue(Visit.drawn(s) >= 0 && Visit.drawn(s) <= 1);
            was = v;
        }
    }

    /** It comes as near as may be on a plain; among hills and trees it stops over whatever stands there. */
    @Test
    void stopsRightBeforeTheEyes() {
        assertEquals(65.62 + Visit.NEAR, Visit.lowest(0.5, 0.5, 65.62, (x, z) -> 64), 1e-9);
        for (int n = 0; n < 8; n++) {
            double salt = 13.7 * n;
            IntBinaryOperator tops = (x, z) -> 64 + (int) (50 * Math.max(0, PerlinNoise.noise(x / 40.0 + salt, 0.5, z / 40.0)));
            double low = Visit.lowest(0.5, 0.5, tops.applyAsInt(0, 0) + 1.62, tops);
            for (int x = -26; x <= 26; x++) {
                for (int z = -26; z <= 26; z++) {
                    double q = Math.hypot(x, z);
                    assertTrue(q >= Visit.WIDE || low - Visit.BODY * Math.sqrt(1 - q * q / (Visit.WIDE * Visit.WIDE)) >= tops.applyAsInt(x, z));
                    assertTrue(q < 12 || q > 25 || low - Visit.UNDER >= tops.applyAsInt(x, z));
                }
            }
        }
    }
}
