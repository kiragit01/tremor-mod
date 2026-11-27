package tremor.core.shape;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WallSmearTest {
    /** A way along x, two wide (z 0, 1) and three high (y 1..3), x 0..40. */
    private static final WallSmear.Rock WAY = (x, y, z) -> !(y >= 1 && y <= 3 && z >= 0 && z <= 1 && x >= 0 && x <= 40);
    /** What shuts it at x 10: its six cells. */
    private static final int[] CELLS = {10, 1, 0, 10, 2, 0, 10, 3, 0, 10, 1, 1, 10, 2, 1, 10, 3, 1};

    @Test
    void theFacesRoundItAreTheWayOwnWithinReach() {
        int[] faces = WallSmear.faces(WAY, CELLS, 3);
        assertEquals(4 * 70, faces.length); // 7 slices of the way, each of 10 faces
        int[] bySide = new int[6];
        for (int i = 0; i < faces.length; i += 4) {
            int x = faces[i], y = faces[i + 1], z = faces[i + 2], s = faces[i + 3];
            int[] dir = {0, 0, 0, 0, -1, 1, -1, 1, 0, 0, 0, 0, 0, 0, -1, 1, 0, 0};
            assertTrue(WAY.solid(x, y, z) && !WAY.solid(x + dir[s], y + dir[6 + s], z + dir[12 + s]), "face " + i / 4);
            assertTrue(Math.abs(x - 10) <= 3, "x " + x);
            bySide[s]++;
        }
        assertArrayEquals(new int[]{14, 14, 21, 21, 0, 0}, bySide); // roof, floor, the walls either side
    }

    @Test
    void itIsAllButWholeByItsCellsAndThinsOutRaggedly() {
        int[] faces = WallSmear.faces(WAY, CELLS, 5);
        byte[] tone = new byte[256], thick = new byte[256];
        float[] from = new float[256];
        int[] covered = new int[12], all = new int[12];
        int[] east = new int[48]; // how much of each row of texels of the south wall east of the cells is smeared
        int thickNear = 0;
        for (int i = 0; i < faces.length; i += 4) {
            WallSmear.face(faces[i], faces[i + 1], faces[i + 2], faces[i + 3], CELLS, 0, 9, tone, thick, from);
            for (int c = 0; c < 256; c++) {
                int band = Math.min(11, (int) (2 * from[c]));
                all[band]++;
                if (tone[c] == WallSmear.NONE) {
                    continue;
                }
                covered[band]++;
                assertTrue(thick[c] == 0 || from[c] < 2.5, "thick only where it is dense: " + from[c]);
                thickNear += thick[c] == 2 && from[c] < 0.5 ? 1 : 0;
                if (faces[i + 3] == 3 && faces[i] >= 11) {
                    east[16 * (faces[i + 1] - 1) + (c >> 4)]++;
                }
            }
        }
        double near = covered[0] / (double) all[0], mid = covered[3] / (double) all[3], far = covered[7] / (double) all[7];
        assertTrue(near > 0.85, "all but whole by its cells: " + near);
        assertTrue(mid < near - 0.1 && far < mid, "thinning out: " + near + ", " + mid + ", " + far);
        assertTrue(thickNear > 50, "thick by its cells: " + thickNear);
        int least = Integer.MAX_VALUE, most = 0;
        for (int row : east) {
            least = Math.min(least, row);
            most = Math.max(most, row);
        }
        assertTrue(most - least > 12, "not as far along every row of the wall: " + least + " to " + most + " texels");
    }

    @Test
    void keptInStepABlockPushedOutTakesTheSmearWhereItStands() {
        WallSmear.Kept kept = new WallSmear.Kept(CELLS, 0, 4, 9);
        assertTrue(kept.update(WAY));
        assertFalse(kept.update(WAY), "nothing moved, nothing new");
        // The wall block beside the plug at x 11, y 2, z -1 pushed out into the way, to z 0, as the hollow's walls do.
        WallSmear.Rock pushed = (x, y, z) -> x == 11 && y == 2 && (z == 0 || z != -1 && WAY.solid(x, y, z))
                || !(x == 11 && y == 2) && WAY.solid(x, y, z);
        assertTrue(kept.update(pushed));
        int onIt = 0;
        for (WallSmear.Face face : kept.faces()) {
            onIt += face.x() == 11 && face.y() == 2 && face.z() == 0 ? 1 : 0;
            assertFalse(face.x() == 11 && face.y() == 2 && face.z() == -1, "none on the face it left");
        }
        assertTrue(onIt >= 4, "the smear on the block where it stands: " + onIt + " faces");
        assertTrue(kept.update(WAY), "pushed back");
    }
}
