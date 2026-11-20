package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StainRunTest {
    private static int[] top(int... inked) {
        int[] rows = new int[16];
        for (int i = 0; i < inked.length; i += 2) {
            rows[inked[i]] |= 1 << inked[i + 1];
        }
        return rows;
    }

    @Test
    void nothingRunsUnlessLiftedAndFromABlackEdgeTexel() {
        int[] all = new int[16];
        java.util.Arrays.fill(all, 0xFFFF);
        int[] rows = new int[16];
        for (int f = 2; f < 6; f++) {
            assertEquals(0, StainRun.side(all, 0, f, 3, 64, -7, 0, rows, 0), "not lifted, face " + f);
            assertEquals(0, StainRun.side(new int[16], 0, f, 3, 64, -7, 1, rows, 0), "no ink, face " + f);
            assertTrue(StainRun.side(all, 0, f, 3, 64, -7, 1, rows, 0) > 0, "a black edge runs, face " + f);
        }
        // Only the north edge's middle texel (z texel 0, x texel 8) is black: the north face's texel 15 - 8 runs alone.
        int[] one = top(8, 0);
        int found = 0;
        for (int x = 0; x < 40 && found == 0; x++) {
            found = StainRun.side(one, 0, 2, x, 64, 0, 1, rows, 0);
            if (found > 0) {
                for (int r = 0; r < 16; r++) {
                    assertEquals(r >= 16 - found ? 1 << 7 : 0, rows[r], "one run from the top, row " + r);
                }
            }
            assertEquals(0, StainRun.side(one, 0, 3, x, 64, 0, 1, rows, 0), "the south edge is clean");
        }
        assertTrue(found > 0, "some block's texel runs");
    }

    @Test
    void runsAreRaggedAndNeverLongerThanTheSideIsBared() {
        int[] all = new int[16];
        java.util.Arrays.fill(all, 0xFFFF);
        int[] rows = new int[16];
        java.util.Set<Integer> lengths = new java.util.HashSet<>();
        for (int x = 0; x < 20; x++) {
            int full = StainRun.side(all, 0, 3, x, 64, 5, 1, rows, 0);
            for (int u = 0; u < 16; u++) {
                int n = 0;
                for (int r = 15; r >= 0 && (rows[r] >> u & 1) != 0; r--) {
                    n++;
                }
                lengths.add(n);
                int below = 0;
                for (int r = 0; r < 16; r++) {
                    below += rows[r] >> u & 1;
                }
                assertEquals(n, below, "a run hangs unbroken from the top");
                assertTrue(n <= StainRun.MOST);
            }
            assertTrue(StainRun.side(all, 0, 3, x, 64, 5, 2 / 16.0, rows, 0) <= 2 * 16, "two texels bared");
            assertTrue(StainRun.side(all, 0, 3, x, 64, 5, 3 / 16.0, rows, 0) <= full);
        }
        assertTrue(!lengths.contains(0) && lengths.size() >= 3, "every black edge texel runs, ragged: " + lengths);
        assertEquals(16, StainRun.side(all, 0, 3, 0, 64, 5, 0.01, rows, 0), "a hair lifted: the first row at once");
    }
}
