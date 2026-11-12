package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthModelTest {
    @Test
    void atOneToEightTheTeardropIsTheBodyEightTimesSmaller() {
        DepthModel m = new DepthModel(8);
        int minI = Integer.MAX_VALUE, maxI = Integer.MIN_VALUE, minJ = 0, maxJ = 0, minK = 0, maxK = 0;
        for (int n = 0; n < m.i.length; n++) {
            minI = Math.min(minI, m.i[n]);
            maxI = Math.max(maxI, m.i[n]);
            minJ = Math.min(minJ, m.j[n]);
            maxJ = Math.max(maxJ, m.j[n]);
            minK = Math.min(minK, m.k[n]);
            maxK = Math.max(maxK, m.k[n]);
        }
        // From the head's tip to the tail's, but for its last few model blocks, thinner than a model block.
        assertEquals(0, minI);
        assertTrue(maxI >= 74, "the tail ends at " + maxI);
        // Some 38 across: the body is some 313 blocks high and wide with its lumps.
        assertTrue(maxJ - minJ + 1 >= 35 && maxJ - minJ + 1 <= 40, (maxJ - minJ + 1) + " high");
        assertTrue(maxK - minK + 1 >= 35 && maxK - minK + 1 <= 40, (maxK - minK + 1) + " wide");
        // The maw is open at the tip: just inside its rim is water, not body.
        assertTrue(DepthTeardrop.INSTANCE.outside(3, 0, 0) > 0);
        assertFalse(DepthTeardrop.INSTANCE.pieces().isEmpty());
    }

    @Test
    void livingFormsMoveSmoothlyAndNeverRepeat() {
        java.util.Random random = new java.util.Random(5);
        for (int f = 0; f < DepthForm.NAMES.length; f++) {
            DepthForm form = DepthForm.of(f);
            if (!form.living()) {
                continue;
            }
            double[][] points = new double[200][];
            double[] b = form.bounds();
            for (int p = 0; p < points.length; p++) {
                double u = b[0] + 40 + random.nextDouble() * (b[1] - b[0] - 160), a = random.nextDouble() * 2 * Math.PI;
                points[p] = DepthForm.surface(form::outside, u, 0, 0, 0, Math.sin(a), Math.cos(a));
            }
            double worst = 0;
            for (double t = 0; t < 60; t += 0.05) {
                for (double[] p : points) {
                    worst = Math.max(worst, Math.abs(form.move(p[0], p[1], p[2], t + 0.05) - form.move(p[0], p[1], p[2], t)));
                }
            }
            // Never the same field again: half a minute or a minute on it is as far from now as it is from anything.
            for (double later : new double[]{10, 20, 30, 60}) {
                double differ = 0;
                for (double[] p : points) {
                    differ += Math.abs(form.move(p[0], p[1], p[2], 37 + later) - form.move(p[0], p[1], p[2], 37));
                }
                assertTrue(differ / points.length > 1.5, DepthForm.NAMES[f] + ": " + later + " s on, nearly the same");
            }
            assertTrue(worst < 3, DepthForm.NAMES[f] + ": jumps " + worst + " blocks in a twentieth of a second");
        }
    }

    @Test
    void everyFormIsClosedSmoothAndHasItsEyeOnItsSurface() {
        for (int f = 0; f < DepthForm.NAMES.length; f++) {
            DepthForm form = DepthForm.of(f);
            String name = DepthForm.NAMES[f];
            DepthModel m = new DepthModel(form, 8);
            assertTrue(m.i.length > 1000, name + ": " + m.i.length + " skin cells");
            int drawn = 0, on = 0;
            for (int n = 0; n < m.i.length; n++) {
                // Closed: a face is open exactly where the cell beyond is outside.
                for (int d = 0; d < 6; d++) {
                    int[] e = {d == 4 ? 1 : d == 5 ? -1 : 0, d == 0 ? -1 : d == 1 ? 1 : 0, d == 2 ? -1 : d == 3 ? 1 : 0};
                    boolean beyond = m.inside(m.i[n] + e[0], m.j[n] + e[1], m.k[n] + e[2]);
                    assertEquals(!beyond, (m.open[n] & 1 << d) != 0, name);
                }
                int sm = m.smooth[n];
                if (DepthBody.drawn(sm)) {
                    drawn++;
                    // Its outer face on the surface (all but a few at sharp edges and thin ends).
                    int face = DepthBody.face(sm);
                    double out = 0.5 + DepthBody.shift(sm);
                    double u = m.i[n] + 0.5 + (face == 4 ? out : face == 5 ? -out : 0);
                    double v = m.j[n] + 0.5 + (face == 1 ? out : face == 0 ? -out : 0);
                    double w = m.k[n] + 0.5 + (face == 3 ? out : face == 2 ? -out : 0);
                    if (Math.abs(form.outside(u * 8, v * 8, w * 8) / 8) < 0.15) {
                        on++;
                    }
                }
            }
            assertTrue(on > 0.95 * drawn, name + ": " + on + " of " + drawn + " on the surface");
            // The layer under the skin: inside, each with a face toward the skin.
            for (int n = 0; n < m.underI.length; n++) {
                assertTrue(m.inside(m.underI[n], m.underJ[n], m.underK[n]) && m.underFaces[n] != 0, name);
            }
            double[] eye = form.eye();
            assertTrue(Math.abs(form.outside(eye[0], eye[1], eye[2])) < 0.5, name + ": the eye off the surface");
            assertTrue(eye[2] < 0, name + ": the eye on its -w side");
            assertFalse(form.pieces().isEmpty(), name);
            double[] b = form.bounds();
            for (double[] p : form.pieces()) {
                assertTrue(p[0] >= b[0] && p[0] <= b[1] && p[1] >= b[2] && p[1] <= b[3] && p[2] >= b[4] && p[2] <= b[5],
                        name + ": a piece out of the bounds at " + p[0] + " " + p[1] + " " + p[2]);
            }
        }
    }
}
