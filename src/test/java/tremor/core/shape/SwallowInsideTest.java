package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwallowInsideTest {
    private static final int[] OUT = new int[4 * SwallowInside.MAX_DABS];

    /** Texels of the face the dabs cover, 16 x 16, [v][u]. */
    private static boolean[][] covered(long key, double progress, boolean bottomFirst) {
        boolean[][] grid = new boolean[SwallowInside.GRID][SwallowInside.GRID];
        int n = SwallowInside.dabs(key, progress, bottomFirst, OUT);
        for (int i = 0; i < n; i++) {
            int u0 = OUT[4 * i], v0 = OUT[4 * i + 1], u1 = OUT[4 * i + 2], v1 = OUT[4 * i + 3];
            assertTrue(0 <= u0 && u0 < u1 && u1 <= 16 && 0 <= v0 && v0 < v1 && v1 <= 16,
                    "a dab on the grid: " + u0 + " " + v0 + " " + u1 + " " + v1);
            for (int v = v0; v < v1; v++) {
                for (int u = u0; u < u1; u++) {
                    grid[v][u] = true;
                }
            }
        }
        return grid;
    }

    private static int count(boolean[][] grid, int vFrom, int vTo) {
        int n = 0;
        for (int v = vFrom; v < vTo; v++) {
            for (boolean b : grid[v]) {
                n += b ? 1 : 0;
            }
        }
        return n;
    }

    @Test
    void theDabsComeMoreAndBiggerAndCoverTheFaceAtTheEnd() {
        int faces = 0, specks = 0;
        for (long key = 1; key < 400; key += 7) {
            long k = SwallowInside.key((int) key, 64, (int) -key, 1, (int) (key % 6));
            assertEquals(0, SwallowInside.dabs(k, 0, true, OUT), "nothing at first");
            int before = 0;
            for (double p = 0.05; p < 1.001; p += 0.05) {
                int now = count(covered(k, p, key % 2 == 0), 0, 16);
                assertTrue(now >= before, "never less: " + before + " then " + now + " at " + p);
                before = now;
            }
            assertEquals(256, count(covered(k, 1, false), 0, 16), "covered at the end");
            faces++;
            specks += count(covered(k, 0.08, false), 0, 16);
        }
        assertTrue(specks > faces && specks < 16 * faces, "a few specks early: " + specks + " over " + faces);
    }

    @Test
    void onASideFaceTheDabsComeFromBelow() {
        int low = 0, high = 0;
        for (long key = 1; key < 200; key++) {
            boolean[][] grid = covered(SwallowInside.key((int) key, 70, 3, 0, 2), 0.4, true);
            low += count(grid, 0, 8);
            high += count(grid, 8, 16);
        }
        assertTrue(low > 1.5 * high, "the lower half first: " + low + " against " + high);
    }

    @Test
    void thePaintSpreadsFromTheGroundAheadOfThePlayerOutAndInAndEachFaceTakesItsTime() {
        int eaten = SwallowInside.EATEN;
        assertEquals(0, SwallowInside.progress(eaten, 0.3, 1.8, 0), "not at the start of the swallowing");
        double ahead = SwallowInside.progress(eaten, 1.0, 1.8, 0.5);
        assertTrue(ahead > SwallowInside.progress(eaten, 1.0, 3.5, 0.5), "farther out later");
        assertTrue(ahead > SwallowInside.progress(eaten, 1.0, 0, 0.5), "under the player later");
        double underEyes = SwallowInside.progress(eaten, 1.75, 0, 0.5);
        assertTrue(underEyes > 0 && underEyes < 1, "round the eyes still painting as they go under: " + underEyes);
        assertEquals(1, SwallowInside.progress(eaten, 2.5, 0, 1), "covered by the end of the swallowing round them");
        assertEquals(1, SwallowInside.progress(eaten, 2.5, 1, 1), "and a block out");
        assertTrue(SwallowInside.progress(eaten, 9, SwallowInside.REACH - 0.3, 0) < 0.5, "only dabs near the reach");
        assertEquals(0, SwallowInside.progress(SwallowInside.PLAIN, 2.5, 0, 0), "plain is never painted");
        assertEquals(0, SwallowInside.progress(eaten, 9, SwallowInside.REACH + 0.5, 0), "nothing beyond the reach");
        assertEquals(0, SwallowInside.raised(eaten, 0.8, 0, 0), "ground raised low waits for its time");
        assertEquals(1, SwallowInside.raised(eaten, 2.7, 0, 1), "over the eyes painted whatever the time");
        assertEquals(0, SwallowInside.raised(SwallowInside.PLAIN, 5, 0, 0), "plain never");
        double last = 0;
        for (double s = 0; s < 4; s += 0.05) {
            double p = SwallowInside.progress(SwallowInside.FLESH, s, 1.3, 0.7);
            assertTrue(p >= last, "never back while it runs");
            last = p;
        }
    }
}
