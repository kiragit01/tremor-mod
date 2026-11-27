package tremor.hollow.parts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SurfacePathTest {
    /** A way along x, two wide (z 0, 1) and three high (y 1..3), x 0..40, turning north at x 20 (z -6..1). */
    private static final SurfacePath.Solid BENT = (x, y, z) -> !(y >= 1 && y <= 3
            && (x >= 0 && x <= 21 && z >= 0 && z <= 1 || x >= 20 && x <= 21 && z >= -6 && z <= 1));

    @Test
    void facesPackAndUnpack() {
        long face = SurfacePath.face(-123456, -60, 7654321, 5);
        assertEquals(-123456, SurfacePath.x(face));
        assertEquals(-60, SurfacePath.y(face));
        assertEquals(7654321, SurfacePath.z(face));
        assertEquals(5, SurfacePath.side(face));
    }

    @Test
    void aCordKeepsToTheWallABlockOverTheFloorAndGoesRoundTheBend() {
        long from = SurfacePath.face(3, 2, -1, 3), to = SurfacePath.face(19, 2, -5, 5);
        long[] faces = SurfacePath.find(BENT, from, to, 32);
        assertNotNull(faces);
        assertEquals(from, faces[0]);
        assertEquals(to, faces[faces.length - 1]);
        for (int i = 0; i < faces.length; i++) {
            assertTrue(SurfacePath.open(BENT, faces[i]), "face " + i + " is rock open to the air");
            assertTrue(SurfacePath.side(faces[i]) >= 2, "face " + i + " is a wall's");
            assertEquals(2, SurfacePath.y(faces[i]), "face " + i + " lies a block over the floor");
            if (i > 0) {
                int e = SurfacePath.edge(faces[i - 1], faces[i]);
                assertEquals(faces[i], SurfacePath.next(BENT, faces[i - 1], e), "faces " + (i - 1) + " and " + i);
            }
        }
        double[] line = SurfacePath.line(faces, SurfacePath.middle(from), SurfacePath.middle(to), 7);
        assertEquals(3 * (faces.length + 1), line.length);
        // Along the south wall to the corner (16 blocks), round it and up the side way's wall (4 and a bit).
        double length = SurfacePath.length(line);
        assertTrue(length > 19 && length < 24, "length " + length);
        for (int i = 0; i < line.length; i += 3) {
            assertTrue(line[i + 1] > 2.15 && line[i + 1] < 2.85, "the line keeps off the faces' edges: y " + line[i + 1]);
        }
    }

    @Test
    void noCordToAFaceInTheRock() {
        assertNull(SurfacePath.find(BENT, SurfacePath.face(3, 2, -1, 3), SurfacePath.face(3, 2, -4, 3), 32));
    }
}
