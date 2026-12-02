package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;
import tremor.core.path.PathMap;

class VineSpreadTest {
    /** A floor at y 100 and a wall two high across x = 5 from z -3 to 3; the carpet on the floor at 3 100 0. */
    private static final PathMap.Cells YARD = (x, y, z) -> y >= 100 && !(x == 5 && y <= 101 && Math.abs(z) <= 3);
    private static final VineSpread.Laid FLOOR = (x, y, z, side) -> side == 0 && y == 100 && (x == 3 || x == 0) && z == 0;

    @Test
    void itGrowsOverTheFacesRoundItAsFarAsItsReachAndNoFarther() {
        List<VineSpread.Face> faces = VineSpread.faces(YARD, FLOOR, 3, 100, 0, 4, List.of(), 1, 2);
        double near = 0, far = 0;
        int nearFaces = 0, farFaces = 0;
        boolean wall = false;
        for (VineSpread.Face f : faces) {
            assertTrue(f.way() <= 4, "past its reach: " + f);
            assertFalse(f.x() == 3 && f.y() == 99 && f.z() == 0, "its own face is drawn as its own");
            wall |= f.x() == 5 && f.side() == 4; // up the wall's near side
            if (f.way() < 1.5) {
                near += f.texels().length;
                nearFaces++;
            } else if (f.way() > 2.5) {
                far += f.texels().length;
                farFaces++;
            }
        }
        assertTrue(wall, "up the wall beside it");
        assertTrue(nearFaces > 0 && farFaces > 0 && near / nearFaces > 1.5 * far / farFaces,
                "thinner the farther: " + near / nearFaces + " texels a face by it, " + far / farFaces + " far");
    }

    @Test
    void neverThroughAWallNorOntoAnotherCarpetsFaces() {
        List<VineSpread.Face> faces = VineSpread.faces(YARD, FLOOR, 3, 100, 0, 4, List.<int[]>of(new int[]{0, 100, 0}),
                1, 2);
        for (VineSpread.Face f : faces) {
            assertFalse(f.x() >= 6 && Math.abs(f.z()) <= 1, "behind the wall, round it more than its reach: " + f);
            assertFalse(f.x() <= 1 && f.y() == 99, "nearer the other carpet, its to draw: " + f);
        }
        assertFalse(faces.isEmpty());
    }

    @Test
    void itGrowsOutInTimeEachTexelByItsOwnNumber() {
        List<VineSpread.Face> faces = VineSpread.faces(YARD, FLOOR, 3, 100, 0, 4, List.of(), 1, 2);
        int at2 = 0, grownNow = 0, grownSoon = 0, grownLate = 0;
        for (VineSpread.Face f : faces) {
            if (Math.abs(f.way() - 2) > 0.01) {
                continue;
            }
            for (int t : f.texels()) {
                at2++;
                grownNow += VineSpread.grown(t, f.way(), 0) ? 1 : 0;
                grownSoon += VineSpread.grown(t, f.way(), 2.5) ? 1 : 0;
                grownLate += VineSpread.grown(t, f.way(), 2 + WebTexels.LAG_MOST + VineSpread.RAGGED) ? 1 : 0;
            }
        }
        assertTrue(at2 > 0);
        assertEquals(0, grownNow, "nothing two blocks out as it is laid");
        assertTrue(grownSoon > 0 && grownSoon < at2, "some, as the front passes: " + grownSoon + " of " + at2);
        assertEquals(at2, grownLate, "all, once it is past");
    }
}
