package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The oil closing over the eyes ({@link OilEdge}): from the edges in, ragged, nothing at 0 and everything at 1. */
class OilEdgeTest {
    static final int COLS = 96, ROWS = 54;

    static int covered(double c, double t) {
        int n = 0;
        for (int x = 0; x < COLS; x++) {
            for (int y = 0; y < ROWS; y++) {
                n += OilEdge.at(x, y, COLS, ROWS, c, t) != OilEdge.CLEAR ? 1 : 0;
            }
        }
        return n;
    }

    @Test
    void nothingAtNoneAndEverythingAtWhole() {
        for (double t : new double[]{0, 1.3, 7.9}) {
            assertEquals(0, covered(0, t));
            assertEquals(COLS * ROWS, covered(1, t));
        }
    }

    @Test
    void aCellOnceCoveredStaysCoveredAsItClosesIn() {
        for (double t : new double[]{0, 2.2}) {
            for (int x = 0; x < COLS; x += 3) {
                for (int y = 0; y < ROWS; y += 2) {
                    boolean was = false;
                    for (double c = 0; c <= 1.0001; c += 0.02) {
                        boolean now = OilEdge.at(x, y, COLS, ROWS, c, t) != OilEdge.CLEAR;
                        assertTrue(now || !was, "cell " + x + " " + y + " cleared again at " + c);
                        was = now;
                    }
                }
            }
        }
    }

    @Test
    void itComesInFromTheEdgesTheCornersFirstTheMiddleLast() {
        double corner = 1, middle = 0;
        for (double c = 0.02; c <= 1; c += 0.02) {
            if (corner == 1 && OilEdge.at(0, ROWS - 1, COLS, ROWS, c, 0) != OilEdge.CLEAR) {
                corner = c;
            }
            if (middle == 0 && OilEdge.at(COLS / 2, ROWS / 2, COLS, ROWS, c, 0) != OilEdge.CLEAR) {
                middle = c;
            }
        }
        assertTrue(corner < 0.15, "the corner at " + corner);
        assertTrue(middle > 0.6 && middle > 3 * corner, "the middle at " + middle);
        // Half way, a fair share is covered, and it grows.
        assertTrue(covered(0.5, 0) > COLS * ROWS / 4 && covered(0.5, 0) < covered(0.7, 0));
    }

    @Test
    void itsFrontIsRaggedAndRunsDown() {
        // Along the top rows the front stands at different depths column by column: not a smooth curve.
        int[] reach = new int[COLS];
        for (int x = 0; x < COLS; x++) {
            while (reach[x] < ROWS && OilEdge.at(x, reach[x], COLS, ROWS, 0.45, 0) != OilEdge.CLEAR) {
                reach[x]++;
            }
        }
        int jumps = 0;
        for (int x = 1; x < COLS; x++) {
            jumps += Math.abs(reach[x] - reach[x - 1]) >= 2 ? 1 : 0;
        }
        assertTrue(jumps >= 4, "a smooth front: " + jumps + " jumps");
        // In time its cells change: the noise slides down.
        int changed = 0;
        for (int x = 0; x < COLS; x++) {
            for (int y = 0; y < ROWS; y++) {
                changed += (OilEdge.at(x, y, COLS, ROWS, 0.45, 0) == OilEdge.CLEAR)
                        != (OilEdge.at(x, y, COLS, ROWS, 0.45, 1.5) == OilEdge.CLEAR) ? 1 : 0;
            }
        }
        assertNotEquals(0, changed);
        assertTrue(changed < COLS * ROWS / 6, "it jumps about: " + changed);
    }
}
