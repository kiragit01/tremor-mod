package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthBodyTest {
    @Test
    void theBodyIsThickerThanTheLongestViewAndHollowNowhereButInside() {
        assertTrue(DepthBody.inside(150, 0, 0));
        assertTrue(DepthBody.inside(150, 0, -100));
        assertFalse(DepthBody.inside(150, 0, -160));
        assertFalse(DepthBody.inside(-1, 0, 0));
        for (double theta = -Math.PI; theta < Math.PI; theta += 0.01) {
            assertTrue(DepthBody.radius(100, theta) >= 1.3 * 96, "thin at " + theta);
        }
        // Behind the neck its top and bottom stay beyond the farthest view from beside it.
        for (double u = DepthBody.BODY; u <= DepthBody.TAIL; u += 3) {
            assertTrue(DepthBody.radius(u, Math.PI / 2) > 96 && DepthBody.radius(u, -Math.PI / 2) > 96, "low at " + u);
        }
    }

    @Test
    void theMorayNarrowsIntoATornBladeOfATailWhoseNearFlankRunsOnAsTheHeadsAndCarriesACrest() {
        for (double u = DepthBody.HEAD; u < DepthBody.LENGTH - DepthBody.TORN - 2; u += 2) {
            double near = DepthBody.centerW(u) - DepthBody.radius(u, Math.PI);
            assertTrue(Math.abs(near + DepthBody.RADIUS) < 18, "near flank " + near + " at " + u);
        }
        // Along the body its near flank goes by at a steady distance: no lump pokes out at the swimmer.
        double most = -1e9, least = 1e9;
        for (double u = DepthBody.BODY; u <= DepthBody.TAIL; u += 0.5) {
            double near = DepthBody.centerW(u) - DepthBody.radius(u, Math.PI);
            most = Math.max(most, near);
            least = Math.min(least, near);
        }
        assertTrue(most - least < 9, "the near flank wanders " + (most - least) + " blocks");
        double end = DepthBody.LENGTH - 10;
        assertTrue(DepthBody.halfV(end) < 16 && DepthBody.halfV(end) > 2 * DepthBody.halfW(end), "a blade at the end");
        boolean torn = false;
        for (double theta = -Math.PI; theta < Math.PI; theta += 0.05) {
            torn |= DepthBody.radius(DepthBody.LENGTH - 3, theta) == 0;
        }
        assertTrue(torn, "the end is torn back somewhere round it");
        int raised = 0;
        for (double u = DepthBody.BODY; u < DepthBody.TAIL; u += 1) {
            raised += DepthBody.radius(u, Math.PI / 2) > DepthBody.halfV(u) + 20 ? 1 : 0;
        }
        assertTrue(raised > 60 && raised < 240, "plates along the back with gaps between: " + raised);
    }

    @Test
    void theSkinOfEverySliceIsFoundWithItsOpenFacesAndTheEyeLiesInItsPlane() {
        int[][][] slices = DepthBody.build();
        assertEquals(DepthBody.LENGTH, slices.length);
        int eye = (int) DepthBody.EYE_U;
        boolean found = false;
        for (int p : slices[eye][0]) {
            if (DepthBody.j(p) == 0 && DepthBody.k(p) == DepthBody.EYE_K) {
                found = (DepthBody.open(p) & DepthBody.NORTH) != 0;
            }
        }
        assertTrue(found, "the eye's middle is skin facing the player");
        // The layer under the skin is inside, each cell knowing its faces toward the skin.
        for (int p : slices[300][1]) {
            assertTrue(DepthBody.inside(300, DepthBody.j(p), DepthBody.k(p)));
            assertTrue(DepthBody.open(p) != 0);
        }
        assertTrue(slices[300][0].length > 600 && slices[300][0].length < 3000, "" + slices[300][0].length);
    }

    @Test
    void theSmoothSkinPutsEveryDrawnBlocksOuterFaceOnTheSurfaceAndNeighboursDifferByFractions() {
        int[][][] slices = DepthBody.build();
        int[][] step = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};
        for (int i : new int[]{20, 75, 150, 300, 500}) {
            int[] cells = slices[i][0], smooth = slices[i][2];
            assertEquals(cells.length, smooth.length);
            int drawn = 0;
            for (int n = 0; n < cells.length; n++) {
                int s = smooth[n];
                if (!DepthBody.drawn(s)) {
                    continue;
                }
                drawn++;
                int face = DepthBody.face(s);
                assertTrue((DepthBody.open(cells[n]) & 1 << face) != 0, "drawn only where its outward face is open");
                assertTrue((DepthBody.hidden(s) & 1 << (face ^ 1)) != 0 && (DepthBody.hidden(s) & 1 << face) == 0);
                double shift = DepthBody.shift(s);
                if (Math.abs(DepthBody.j(cells[n]) + 0.5) > DepthBody.halfV(i + 0.5) - 14
                        && Math.abs(DepthBody.k(cells[n]) + 0.5 - DepthBody.centerW(i + 0.5)) < 14) {
                    continue; // on or by a plate of the crest: torn, its blocks may stand off its jagged edge
                }
                assertTrue(Math.abs(shift) <= 0.75, "shift " + shift + " at " + i);
                int[] e = step[face];
                double t = 0.5 + shift;
                double out = DepthBody.outside(i + 0.5 + e[0] * t, DepthBody.j(cells[n]) + 0.5 + e[1] * t,
                        DepthBody.k(cells[n]) + 0.5 + e[2] * t);
                assertTrue(Math.abs(out) < 0.08, "outer face " + out + " off the surface at " + i);
            }
            assertTrue(drawn > cells.length / 2, "most of the skin is drawn: " + drawn + " of " + cells.length);
        }
        // The eye's skin stays on the lattice, so its lids and window still fit it.
        for (int n = 0; n < slices[(int) DepthBody.EYE_U][0].length; n++) {
            int p = slices[(int) DepthBody.EYE_U][0][n];
            if (DepthBody.j(p) == 0 && DepthBody.k(p) == DepthBody.EYE_K) {
                assertEquals(0, DepthBody.shift(slices[(int) DepthBody.EYE_U][2][n]), 0.01);
            }
        }
    }

    @Test
    void theMotionNeverJumpsAndBringsTheEyeToThePlayer() {
        double px = 0.5, vis = 48;
        double lastX = DepthMotion.headX(0, px), lastGap = DepthMotion.gap(0, vis);
        for (double t = 0.05; t < DepthMotion.END; t += 0.05) {
            double x = DepthMotion.headX(t, px), gap = DepthMotion.gap(t, vis);
            assertTrue(Math.abs(x - lastX) < DepthMotion.LEAVE_SPEED * 0.05 + 1e-6, "x jumps at " + t);
            assertTrue(Math.abs(gap - lastGap) < 1, "gap jumps at " + t);
            lastX = x;
            lastGap = gap;
        }
        assertEquals(vis + DepthMotion.BEYOND, DepthMotion.gap(DepthMotion.VOID_END, vis), 1e-9);
        assertEquals(DepthMotion.WALL_GAP, DepthMotion.gap(DepthMotion.DRIFT_END + 10, vis), 1e-9);
        assertEquals(px, DepthMotion.headX(DepthMotion.OPEN_AT + 2, px) - DepthBody.EYE_U, 1e-9);
        assertEquals(0, DepthMotion.eyeLid(DepthMotion.OPEN_AT - 1), 1e-9);
        double quiver = 0;
        for (double t = DepthMotion.OPEN_AT - 0.5; t < DepthMotion.OPEN_AT; t += 0.01) {
            quiver = Math.max(quiver, DepthMotion.eyeLid(t));
        }
        assertTrue(quiver > 0.05 && quiver <= DepthMotion.QUIVER + 1e-9, "quiver " + quiver);
        // Open over three ticks, seen on the way, then blinking now and then.
        double half = DepthMotion.eyeLid(DepthMotion.OPEN_AT + 0.075);
        assertTrue(half > 0.3 * DepthMotion.LID_OPEN && half < 0.9 * DepthMotion.LID_OPEN, "opening " + half);
        assertEquals(DepthMotion.LID_OPEN, DepthMotion.eyeLid(DepthMotion.OPEN_AT + 0.15), 1e-9);
        double shut = 1;
        for (double t = DepthMotion.OPEN_AT + 1; t < DepthMotion.OPEN_AT + 8; t += 0.05) {
            shut = Math.min(shut, DepthMotion.eyeLid(t) / DepthMotion.LID_OPEN);
        }
        assertTrue(shut < 0.1, "it blinks");
    }

    @Test
    void aSlicesCellsLieRowByRowAndTheFirstOfARowIsFound() {
        int[][][] slices = DepthBody.build();
        for (int i : new int[]{0, 3, 40, 150, 400, 639}) {
            for (int layer = 0; layer < 2; layer++) {
                int[] cells = slices[i][layer];
                for (int n = 1; n < cells.length; n++) {
                    assertTrue(DepthBody.j(cells[n - 1]) <= DepthBody.j(cells[n]), "rows in order");
                }
                for (int j = -160; j <= 160; j += 7) {
                    int first = DepthBody.firstRow(cells, j);
                    assertTrue(first == cells.length || DepthBody.j(cells[first]) >= j, "none before it is skipped");
                    assertTrue(first == 0 || DepthBody.j(cells[first - 1]) < j, "it is the first");
                }
            }
        }
    }
}
