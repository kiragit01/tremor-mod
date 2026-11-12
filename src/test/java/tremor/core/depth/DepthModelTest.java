package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthModelTest {
    @Test
    void atOneToEightTheModelIsTheBodyEightTimesSmallerClosedAndSmooth() {
        DepthModel m = new DepthModel(8);
        assertEquals(80, m.length);
        int minI = Integer.MAX_VALUE, maxI = Integer.MIN_VALUE, minJ = 0, maxJ = 0, minK = 0, maxK = 0, drawn = 0, on = 0;
        for (int n = 0; n < m.i.length; n++) {
            minI = Math.min(minI, m.i[n]);
            maxI = Math.max(maxI, m.i[n]);
            minJ = Math.min(minJ, m.j[n]);
            maxJ = Math.max(maxJ, m.j[n]);
            minK = Math.min(minK, m.k[n]);
            maxK = Math.max(maxK, m.k[n]);
            // Closed: a face is open exactly where the cell beyond is outside.
            for (int d = 0; d < 6; d++) {
                int[] e = {d == 4 ? 1 : d == 5 ? -1 : 0, d == 0 ? -1 : d == 1 ? 1 : 0, d == 2 ? -1 : d == 3 ? 1 : 0};
                boolean beyond = m.inside(m.i[n] + e[0], m.j[n] + e[1], m.k[n] + e[2]);
                assertEquals(!beyond, (m.open[n] & 1 << d) != 0);
            }
            int sm = m.smooth[n];
            if (DepthBody.drawn(sm)) {
                drawn++;
                // Its outer face on the surface: the body's own surface at the real point it stands for (all but a
                // few at the blunt tip, where the body's radius springs from nothing).
                int face = DepthBody.face(sm);
                double out = 0.5 + DepthBody.shift(sm);
                double u = m.i[n] + 0.5 + (face == 4 ? out : face == 5 ? -out : 0);
                double v = m.j[n] + 0.5 + (face == 1 ? out : face == 0 ? -out : 0);
                double w = m.k[n] + 0.5 + (face == 3 ? out : face == 2 ? -out : 0);
                if (Math.abs(DepthBody.outside(u * 8, v * 8, w * 8) / 8) < 0.1) {
                    on++;
                }
            }
        }
        assertTrue(on > 0.99 * drawn, on + " of " + drawn + " on the surface");
        // From the head's tip to the tail's, but for its last few model blocks, thinner than a model block.
        assertEquals(0, minI);
        assertTrue(maxI >= 74, "the tail ends at " + maxI);
        // Some 38 across: the body is some 313 blocks high and wide with its lumps.
        assertTrue(maxJ - minJ + 1 >= 35 && maxJ - minJ + 1 <= 40, (maxJ - minJ + 1) + " high");
        assertTrue(maxK - minK + 1 >= 35 && maxK - minK + 1 <= 40, (maxK - minK + 1) + " wide");
        assertTrue(drawn > 0.7 * m.i.length && m.i.length < 30000, drawn + " drawn of " + m.i.length);
        // The layer under the skin: inside, no skin itself, each with a face toward the skin.
        java.util.Set<Long> skin = new java.util.HashSet<>();
        for (int n = 0; n < m.i.length; n++) {
            skin.add((long) m.i[n] << 32 | (m.j[n] + 512) << 16 | m.k[n] + 512);
        }
        for (int n = 0; n < m.underI.length; n++) {
            int a = m.underI[n], b = m.underJ[n], c = m.underK[n];
            assertTrue(m.inside(a, b, c) && m.underFaces[n] != 0);
            assertTrue(!skin.contains((long) a << 32 | (b + 512) << 16 | c + 512));
        }
        assertTrue(m.underI.length > m.i.length / 2, m.underI.length + " under " + m.i.length);
    }
}
