package tremor.core.shape;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AbyssFunnelTest {
    private static final int DEEPEST = 61;

    /** Open cells at depth {@code d} (0: the top). */
    private static int area(double phase, int d) {
        int n = 0;
        for (int dx = -12; dx <= 12; dx++) {
            for (int dz = -12; dz <= 12; dz++) {
                n += AbyssFunnel.depth(dx, dz, phase, ((dx * 7 + dz * 13) & 15) / 15.0, DEEPEST) > d ? 1 : 0;
            }
        }
        return n;
    }

    @Test
    void aFunnelNarrowingToAThroatOpenAllTheWayDown() {
        for (double phase : new double[]{0, 3.7, 11.2, 40.5}) {
            for (int[] c : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                assertEquals(DEEPEST, AbyssFunnel.depth(c[0], c[1], phase, 0.5, DEEPEST), "the throat at " + c[0] + " " + c[1]);
            }
            int top = area(phase, 0), mid = area(phase, 7), throat = area(phase, 20);
            assertTrue(top > 100 && top > 1.6 * mid && mid > throat, "narrowing: " + top + " " + mid + " " + throat);
        }
    }

    @Test
    void itsRimIsTornNotRound() {
        double phase = 5.3;
        double least = Double.MAX_VALUE, most = 0;
        for (int i = 0; i < 64; i++) {
            double a = i * Math.PI / 32;
            int r = 0;
            while (AbyssFunnel.open((int) Math.round(Math.cos(a) * (r + 1)), (int) Math.round(Math.sin(a) * (r + 1)), 0, phase, 0.5)) {
                r++;
            }
            least = Math.min(least, r);
            most = Math.max(most, r);
        }
        assertTrue(most - least >= 2, "the rim's reach " + least + " to " + most);
        for (int dx = -14; dx <= 14; dx++) {
            for (int dz = -14; dz <= 14; dz++) {
                if (Math.hypot(dx, dz) > AbyssFunnel.REACH) {
                    assertEquals(0, AbyssFunnel.depth(dx, dz, phase, 1, DEEPEST), "beyond its reach at " + dx + " " + dz);
                }
            }
        }
    }
}
