package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class StainRunTest {
    private static int[] face(int... inked) {
        int[] rows = new int[16];
        for (int i = 0; i < inked.length; i += 2) {
            rows[inked[i]] |= 1 << inked[i + 1];
        }
        return rows;
    }

    @Test
    void nothingRunsUnlessBaredAndFromABlackEdgeTexel() {
        int[] all = new int[16];
        java.util.Arrays.fill(all, 0xFFFF);
        int[] lengths = new int[16];
        for (int f = 0; f < 6; f++) {
            for (int e = 0; e < 4; e++) {
                assertEquals(0, StainRun.edge(all, 0, f, e, 3, 64, -7, 0, lengths), "not bared, face " + f + " edge " + e);
                assertEquals(0, StainRun.edge(new int[16], 0, f, e, 3, 64, -7, 1, lengths), "no ink, face " + f);
                assertTrue(StainRun.edge(all, 0, f, e, 3, 64, -7, 1, lengths) > 0, "a black edge runs, face " + f);
            }
        }
        // Only texel (u 0, v 8) of the top is black: it runs from edge 0 alone, at texel 8 along it.
        int[] one = face(8, 0);
        for (int x = 0; x < 20; x++) {
            assertTrue(StainRun.edge(one, 0, 1, 0, x, 64, 0, 1, lengths) > 0);
            for (int t = 0; t < 16; t++) {
                assertEquals(t == 8, lengths[t] > 0, "one run, at texel " + t);
            }
            for (int e = 1; e < 4; e++) {
                assertEquals(0, StainRun.edge(one, 0, 1, e, x, 64, 0, 1, lengths), "edge " + e + " is clean");
            }
        }
    }

    @Test
    void runsAreRaggedAndNeverLongerThanTheSideIsBared() {
        int[] all = new int[16];
        java.util.Arrays.fill(all, 0xFFFF);
        int[] lengths = new int[16];
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int x = 0; x < 20; x++) {
            for (int f = 0; f < 6; f++) {
                for (int e = 0; e < 4; e++) {
                    StainRun.edge(all, 0, f, e, x, 64, 5, 1, lengths);
                    for (int t = 0; t < 16; t++) {
                        assertTrue(lengths[t] >= 1 && lengths[t] <= StainRun.MOST);
                        seen.add(lengths[t]);
                    }
                    StainRun.edge(all, 0, f, e, x, 64, 5, 2 / 16.0, lengths);
                    for (int t = 0; t < 16; t++) {
                        assertTrue(lengths[t] >= 1 && lengths[t] <= 2, "two texels bared");
                    }
                }
            }
        }
        assertTrue(seen.size() >= 4, "ragged: " + seen);
        assertEquals(16, StainRun.edge(all, 0, 1, 3, 0, 64, 5, 0.01, lengths), "a hair out: the first row at once");
    }

    @Test
    void neighboursAlongAnEdgeRunAlikeAndTheWorldsGridDecides() {
        int[] all = new int[16];
        java.util.Arrays.fill(all, 0xFFFF);
        int[] a = new int[16], b = new int[16];
        int near = 0, total = 0;
        for (int x = 0; x < 40; x++) {
            StainRun.edge(all, 0, 1, 2, x, 64, 5, 1, a);
            StainRun.edge(all, 0, 1, 2, x, 64, 5, 1, b);
            assertEquals(java.util.Arrays.toString(a), java.util.Arrays.toString(b), "the same place, the same runs");
            for (int t = 0; t + 1 < 16; t++) {
                near += Math.abs(a[t] - a[t + 1]) <= 2 ? 1 : 0;
                total++;
            }
        }
        assertTrue(near > total * 0.7, "side by side a texel or two apart mostly: " + near + " of " + total);
        // A texel's place on the world's grid: along x, texel v 4 of a top is pixel 16 x + 4; texel u 0 of a north face
        // (its u runs west from the block's east side) is the block's last pixel, 16 x + 15.
        assertEquals(16 * 3 + 4, StainRun.pixel(3, 0, 0, 1, 15, 4));
        assertEquals(16 * 3 + 15, StainRun.pixel(3, 1, -1, 0, 0, 7));
    }
}
