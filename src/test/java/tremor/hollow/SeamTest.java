package tremor.hollow;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SeamTest {
    @Test
    void theSeamIsRaggedStaysOnTheFaceAndIsTheSameOnBothSides() {
        int[] rows = Seam.rows(42, 1);
        assertArrayEquals(rows, Seam.rows(42, 1));
        int turns = 0;
        for (int u = 0; u < rows.length; u++) {
            assertTrue(rows[u] >= 1 && rows[u] <= 14);
            if (u > 0) {
                assertTrue(Math.abs(rows[u] - rows[u - 1]) <= 2);
                turns += rows[u] != rows[u - 1] ? 1 : 0;
            }
        }
        assertTrue(turns >= 3, "not ragged: " + turns + " turns");
        assertEquals(Seam.FROM, Seam.head(rows, 0, 0)[0], 1e-9);
        assertEquals(Seam.FROM + Seam.LENGTH, Seam.head(rows, 1, 0)[0], 1e-9); // every other stage from the other edge
    }

    @Test
    void anAimAtAPointOfTheFaceFindsThatPoint() {
        int[][] normals = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
        for (int face = 0; face < 6; face++) {
            double[] p = Seam.point(10, 64, -3, face, 5, 9, 0);
            int[] n = normals[face];
            double[] eye = {p[0] + n[0] * 2 + 0.3, p[1] + n[1] * 2 + 0.2, p[2] + n[2] * 2 - 0.1};
            double[] look = {p[0] - eye[0], p[1] - eye[1], p[2] - eye[2]};
            double[] aim = Seam.aim(10, 64, -3, face, eye, look);
            assertNotNull(aim, "face " + face);
            assertEquals(5, aim[0], 1e-6, "face " + face);
            assertEquals(9, aim[1], 1e-6, "face " + face);
            // From behind the face (inside the block) it is not looked at.
            assertNull(Seam.aim(10, 64, -3, face, eye, new double[] {-look[0], -look[1], -look[2]}));
        }
    }

    @Test
    void theFourSeamsLieInBandsOneUnderTheOtherAndEachEndsOverTheNextsStart() {
        long seed = Seam.seed(123456789L, 2);
        assertEquals(seed, Seam.seed(123456789L, 2));
        assertTrue(seed != Seam.seed(123456789L, 3), "each face its own seams");
        int last = Integer.MAX_VALUE;
        for (int s = 0; s < Seam.STAGES; s++) {
            int[] rows = Seam.rows(seed, s);
            int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
            for (int v : rows) {
                low = Math.min(low, v);
                high = Math.max(high, v);
            }
            assertTrue(high - low <= 1 && high + 2 < last, "stage " + s + ": " + low + ".." + high);
            last = low;
            if (s > 0) { // where the last cut ended (one edge) the next begins
                assertEquals(Seam.head(Seam.rows(seed, s - 1), s - 1, 1)[0], Seam.head(rows, s, 0)[0], 1e-9);
            }
            int[] stitches = Seam.stitches(seed, s);
            int gap = 0;
            for (int at : stitches) {
                gap = at == 0 ? gap + 1 : 0;
                assertTrue(gap <= 3, "stitches too far apart at stage " + s);
            }
        }
    }

    @Test
    void aBeatsKickAloneNeverThrowsAStillAimOffTheKnot() {
        // Both axes kicked at once, the worst, against the tolerance (degrees, the same at any distance).
        assertTrue(Math.hypot(Seam.KICK_DEGREES, Seam.KICK_DEGREES) < Seam.TOLERANCE_DEGREES);
        double[] eye = {0.5, 0.5, -2};
        double[] knot = Seam.point(0, 0, 0, 2, 8, 8, 0);
        double yaw = Math.toRadians(Seam.KICK_DEGREES), pitch = Math.toRadians(Seam.KICK_DEGREES);
        double[] kicked = {Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
        assertTrue(Seam.offDegrees(eye, kicked, knot) < Seam.TOLERANCE_DEGREES);
        // In pixels of the face: about 2.5 at 2 blocks, 3.8 at 3.
        assertEquals(2.52, Math.tan(Math.toRadians(Seam.TOLERANCE_DEGREES)) * 2 * Seam.PIXELS, 0.01);
        assertEquals(3.78, Math.tan(Math.toRadians(Seam.TOLERANCE_DEGREES)) * 3 * Seam.PIXELS, 0.01);
    }
}
