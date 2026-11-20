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
        for (int u = 0; u <= Seam.PIXELS; u++) {
            assertTrue(rows[u] >= 1 && rows[u] <= 14);
            if (u > 0) {
                assertTrue(Math.abs(rows[u] - rows[u - 1]) <= 2);
                turns += rows[u] != rows[u - 1] ? 1 : 0;
            }
        }
        assertTrue(turns >= 3, "not ragged: " + turns + " turns");
        assertEquals(0, Seam.head(rows, 0, 0)[0], 1e-9);
        assertEquals(Seam.PIXELS, Seam.head(rows, 1, 0)[0], 1e-9); // every other stage from the other edge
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
}
