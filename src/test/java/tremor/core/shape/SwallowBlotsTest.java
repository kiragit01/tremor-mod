package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SwallowBlotsTest {
    private static final double FX = 0.5, FZ = 0.5;

    private static int[] mask(int x, int y, int z, int f, double seconds, double cap) {
        int[] rows = new int[16];
        SwallowBlots.mask(SwallowBlots.face(x, y, z, f), SwallowInside.EATEN, seconds, FX, FZ, 0, cap, rows, 0);
        return rows;
    }

    private static int count(int[] rows) {
        int n = 0;
        for (int r : rows) {
            n += Integer.bitCount(r);
        }
        return n;
    }

    @Test
    void nothingAtFirstNeverLessAndAllCoveredAtTheEnd() {
        for (int x = -1; x <= 1; x++) {
            for (int z = -1; z <= 1; z++) {
                for (int f = 0; f < 6; f++) {
                    int before = 0;
                    for (double s = 0; s < 4; s += 0.1) {
                        int now = count(mask(x, 64, z, f, s, 1));
                        assertTrue(s > 0 || now == 0, "nothing at first");
                        assertTrue(now >= before, "never less: " + before + " then " + now + " at " + s);
                        before = now;
                    }
                    assertEquals(256, count(mask(x, 64, z, f, 10, 1)), "covered at the end, face " + f);
                }
            }
        }
    }

    @Test
    void theBlotsCrossBlockEdgesAndComeRaggedNotFaceByFace() {
        int agree = 0, edges = 0, inked = 0;
        java.util.Set<Integer> counts = new java.util.HashSet<>();
        double mid = 1.0;
        for (int x = -2; x <= 1; x++) {
            for (int z = -2; z <= 2; z++) {
                // UP: u runs along z, v along x, so row 15 of one face meets row 0 of the next along x.
                int[] a = mask(x, 64, z, 1, mid, 1), b = mask(x + 1, 64, z, 1, mid, 1);
                for (int u = 0; u < 16; u++) {
                    boolean ia = (a[15] >> u & 1) != 0, ib = (b[0] >> u & 1) != 0;
                    agree += ia == ib ? 1 : 0;
                    edges++;
                }
                inked += count(a);
                counts.add(count(a));
            }
        }
        double share = inked / (256.0 * 20);
        assertTrue(share > 0.15 && share < 0.85, "half way, part eaten: " + share);
        assertTrue(agree > 0.8 * edges, "a blot runs on over the edge: " + agree + " of " + edges);
        assertTrue(counts.size() > 10, "every face its own share, no even front: " + counts);
    }

    @Test
    void theRectanglesAreTheInkedTexelsAndTheInkHealsAsItCame() {
        int[] out = new int[4 * 256];
        int before = 256;
        for (double cap = 1; cap >= 0; cap -= 0.1) {
            int[] rows = mask(0, 64, 0, 3, 1.4, cap), copy = rows.clone(), drawn = new int[16];
            int n = SwallowBlots.rects(rows, 0, out);
            for (int i = 0; i < n; i++) {
                int u0 = out[4 * i], v0 = out[4 * i + 1], u1 = out[4 * i + 2], v1 = out[4 * i + 3];
                for (int v = v0; v < v1; v++) {
                    assertEquals(0, drawn[v] & ((1 << u1) - (1 << u0)), "no texel drawn twice");
                    drawn[v] |= (1 << u1) - (1 << u0);
                }
            }
            assertTrue(java.util.Arrays.equals(copy, drawn), "the rectangles are the ink");
            assertTrue(count(copy) <= before, "healing, never more");
            before = count(copy);
        }
        assertEquals(0, before, "healed at the end");
    }
}
