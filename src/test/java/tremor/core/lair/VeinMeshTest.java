package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tremor.client.hollow.VeinWeb;

class VeinMeshTest {
    @Test
    void theWebLiesOverEveryCavesFloorWallsAndDomeAndThickensRoundTheHeart() {
        for (long seed = 1; seed <= 3; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            VeinMesh mesh = VeinMesh.build(shape, seed);
            int[] bySide = new int[6];
            double nearTexels = 0, nearFaces = 0, farTexels = 0, farFaces = 0;
            Set<Long> webbed = new HashSet<>();
            for (List<VeinMesh.Face> faces : mesh.cells.values()) {
                for (VeinMesh.Face f : faces) {
                    bySide[f.side]++;
                    webbed.add(VeinWeb.key(f.x, f.y, f.z, f.side));
                    if (f.side != 1) {
                        continue; // floors against floors: walls and creases are denser anyway
                    }
                    if (f.least < 5) {
                        nearTexels += f.texels.length;
                        nearFaces++;
                    } else if (f.least > 25) {
                        farTexels += f.texels.length;
                        farFaces++;
                    }
                }
            }
            assertTrue(bySide[1] > 300 && bySide[0] > 150 && bySide[2] + bySide[3] + bySide[4] + bySide[5] > 300,
                    "seed " + seed + ": floors, domes, walls and steps alike: " + java.util.Arrays.toString(bySide));
            // Every cave's floor, the heart's and the sleepers' alike, not a strip along the way.
            for (LairShape.Chamber cave : shape.chambers) {
                int floor = 0, laid = 0;
                for (long key : shape.air.keySet()) {
                    int[] c = LairShape.cell(key);
                    if (cave.has(c[0], c[1], c[2]) && !shape.air(c[0], c[1] - 1, c[2])) {
                        floor++;
                        laid += webbed.contains(VeinWeb.key(c[0], c[1] - 1, c[2], 1)) ? 1 : 0;
                    }
                }
                assertTrue(laid > 0.6 * floor, "seed " + seed + ": a cave's floor webbed over " + laid + " of " + floor);
            }
            assertTrue(nearTexels / nearFaces > 1.3 * farTexels / farFaces, "seed " + seed + ": floors denser round the heart: "
                    + nearTexels / nearFaces + " against " + farTexels / farFaces);
        }
    }

    @Test
    void everyTexelLiesOnAFaceOfTheLairOnceWithItsWayFromTheHeart() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        VeinMesh mesh = VeinMesh.build(shape, 21);
        int texels = 0;
        for (List<VeinMesh.Face> faces : mesh.cells.values()) {
            for (VeinMesh.Face face : faces) {
                assertTrue(!shape.air(face.x, face.y, face.z), "a face of a block, not of air");
                assertTrue(shape.air(face.x + VeinWeb.DX[face.side], face.y + VeinWeb.DY[face.side],
                        face.z + VeinWeb.DZ[face.side]), "open to the lair's air");
                boolean[] seen = new boolean[256];
                for (int i = 0; i < face.texels.length; i++) {
                    int cell = VeinWeb.v(face.texels[i]) * 16 + VeinWeb.u(face.texels[i]);
                    assertTrue(!seen[cell], "a texel once");
                    seen[cell] = true;
                    assertTrue(face.arcs[i] >= face.least && face.arcs[i] <= face.most && face.arcs[i] > -1);
                }
                texels += face.texels.length;
            }
        }
        assertEquals(mesh.texels, texels);
        // The same lair, the same web.
        assertEquals(mesh.texels, VeinMesh.build(new LairShape(21, 5, 5, 2, 3), 21).texels);
    }
}
