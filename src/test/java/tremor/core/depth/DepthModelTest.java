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
        assertTrue(maxI >= (DepthBody.LENGTH - 60) / 8, "the tail ends at " + maxI);
        // Some 38 across, the head 313 blocks high and wide with its lumps; higher where the crest stands on the back.
        assertTrue(maxJ - minJ + 1 >= 38 && maxJ - minJ + 1 <= 46, (maxJ - minJ + 1) + " high");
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

    @Test
    void theMawsPlatesCoverItShutAndPartUnevenly() {
        for (int f = 0; f < DepthForm.NAMES.length; f++) {
            DepthForm form = DepthForm.of(f);
            String name = DepthForm.NAMES[f];
            DepthModel m = new DepthModel(form, 8, true);
            DepthMaw maw = m.maw;
            assertTrue(maw.count >= 4 && maw.count <= 7, name + ": " + maw.count + " plates");
            boolean[] used = new boolean[maw.count];
            for (int p : m.plateOf) {
                used[p] = true;
            }
            for (int k = 0; k < maw.count; k++) {
                assertTrue(used[k], name + ": plate " + k + " has no cells");
            }
            // Shut, the head is whole: looking down the maw's axis from in front, the first cell met is a plate's.
            int a = (int) Math.floor((maw.mu - 60) / 8), b = (int) Math.floor(maw.mv / 8), c = (int) Math.floor(maw.mw / 8);
            boolean plate = false;
            for (; a < m.i0 + m.ni && !plate && !m.inside(a, b, c); a++) {
                for (int n = 0; n < m.plateI.length; n++) {
                    plate |= m.plateI[n] == a && m.plateJ[n] == b && m.plateK[n] == c;
                }
            }
            assertTrue(plate, name + ": the maw is not covered shut");
            // Each plate shut at first and open after three seconds, not all at the same moment; shutting slower.
            double first = 9, last = 0, lastShut = 0;
            for (int k = 0; k < maw.count; k++) {
                assertEquals(0, maw.amount(k, true, 0, 0), 1e-9);
                assertEquals(1, maw.amount(k, true, 3, 0), 1e-9);
                assertEquals(0, maw.amount(k, false, 6, 1), 1e-9);
                double half = 0;
                while (maw.amount(k, true, half, 0) < 0.5) {
                    half += 0.01;
                }
                first = Math.min(first, half);
                last = Math.max(last, half);
                double shut = 0;
                while (maw.amount(k, false, shut, 1) > 0.5) {
                    shut += 0.01;
                }
                lastShut = Math.max(lastShut, shut);
            }
            assertTrue(last - first > 0.2, name + ": the plates part together");
            assertTrue(lastShut > last, name + ": shuts as fast as it opens");
        }
    }

    @Test
    void aBoxOfTheModelIsTheWholeOnesCellsWithinIt() {
        DepthForm form = DepthForm.of(1);
        DepthModel whole = new DepthModel(form, 8);
        double[] box = {100, 400, -60, 60, -90, 20};
        DepthModel part = new DepthModel(form, 8, false, box);
        int compared = 0;
        for (int n = 0; n < whole.i.length; n++) {
            int a = whole.i[n], b = whole.j[n], c = whole.k[n];
            // Away from the box's faces, where its outside is taken for water.
            if (a * 8 < box[0] + 24 || a * 8 > box[1] - 24 || b * 8 < box[2] + 24 || b * 8 > box[3] - 24
                    || c * 8 < box[4] + 24 || c * 8 > box[5] - 24) {
                continue;
            }
            int m = part.skinAt(a, b, c);
            assertTrue(m >= 0, "a skin cell missing from the box at " + a + " " + b + " " + c);
            assertEquals(whole.smooth[n], part.smooth[m]);
            assertEquals(whole.open[n], part.open[m]);
            compared++;
        }
        assertTrue(compared > 100, compared + " compared");
    }
}
