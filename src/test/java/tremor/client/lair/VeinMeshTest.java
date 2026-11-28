package tremor.client.lair;
import tremor.core.lair.LairShape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tremor.client.hollow.VeinWeb;

class VeinMeshTest {
    @Test
    void theWebLiesOverEveryCavesFloorWallsAndDome() {
        for (long seed = 1; seed <= 3; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            VeinMesh mesh = VeinMesh.build(shape, seed);
            int[] bySide = new int[6];
            Set<Long> webbed = new HashSet<>();
            for (List<VeinMesh.Face> faces : mesh.cells.values()) {
                for (VeinMesh.Face f : faces) {
                    bySide[f.side]++;
                    webbed.add(VeinWeb.key(f.x, f.y, f.z, f.side));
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

    @Test
    void aWonLairsWebDriesAwayFromItsFarEndsInTheDarkTexelsFirst() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        VeinMesh mesh = VeinMesh.build(shape, 21);
        float half = mesh.far / 2;
        int[] in = new int[2], gone = new int[2];
        for (List<VeinMesh.Face> list : mesh.cells.values()) {
            for (VeinMesh.Face face : list) {
                assertEquals(0, face.dried(mesh.far), "nothing gone the moment it is won");
                assertEquals(face.texels.length, face.dried(face.least - VeinMesh.DRYING), "all of it once dried past");
                for (float dry = face.most, was = 0; dry > face.least - VeinMesh.DRYING; dry -= 0.25f) {
                    assertTrue(face.dried(dry) >= was, "none comes back as it dries on");
                    was = face.dried(dry);
                }
                face.dry(half);
                int rest = 0, shown = 0;
                for (int i = 0; i < face.restMiddle.length; i += 4) {
                    rest += (face.restMiddle[i + 2] - face.restMiddle[i]) * (face.restMiddle[i + 3] - face.restMiddle[i + 1]);
                }
                for (int i = 0; i < face.texels.length; i++) {
                    boolean bright = VeinMesh.bright(face.texels[i]);
                    shown += face.shows(i) && bright ? 1 : 0;
                    float x = (face.arcs[i] - half) / VeinMesh.DRYING;
                    if (x > 0 && x < 1) {
                        in[bright ? 1 : 0]++;
                        gone[bright ? 1 : 0] += face.shows(i) ? 0 : 1;
                    }
                }
                assertEquals(shown, rest, "the rest rectangles hold the bright texels still there");
                // From its far ends in: what lies farther than the drying is bare, what lies nearer whole.
                assertEquals(face.least > half + VeinMesh.DRYING ? face.texels.length : face.most < half ? 0 : face.dried,
                        face.dried);
                face.dry(Float.POSITIVE_INFINITY);
                assertTrue(face.restMiddle == face.middle && face.restRim == face.rim, "not won: as built");
            }
        }
        double dark = (double) gone[0] / in[0], bright = (double) gone[1] / in[1];
        assertTrue(dark > 1.5 * bright && bright > 0.05, "the dark texels go first: " + dark + " to " + bright);
    }

    @Test
    void aStrandLeadingOntoNoWebThinsOutToNothingAtThatEdge() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        VeinMesh mesh = VeinMesh.build(shape, 21);
        int[] kept = new int[16], had = new int[16];
        int faces = 0;
        for (List<VeinMesh.Face> list : mesh.cells.values()) {
            for (VeinMesh.Face face : list) {
                assertEquals(face, mesh.at(face.x, face.y, face.z, face.side), "found by its key");
                face.cut(1); // the low u edge leads onto no web
                int restTexels = 0;
                for (int i = 0; i < face.restMiddle.length; i += 4) {
                    restTexels += (face.restMiddle[i + 2] - face.restMiddle[i]) * (face.restMiddle[i + 3] - face.restMiddle[i + 1]);
                }
                int keptTexels = 0;
                for (int t : face.texels) {
                    int u = VeinWeb.u(t);
                    had[u]++;
                    if (face.kept(t)) {
                        kept[u]++;
                        keptTexels += VeinMesh.bright(t) ? 1 : 0;
                    }
                }
                assertEquals(keptTexels, restTexels, "the rest rectangles hold the kept bright texels");
                face.cut(0);
                assertTrue(face.restMiddle == face.middle && face.restRim == face.rim, "uncut: as built");
                faces++;
            }
        }
        assertTrue(faces > 1000);
        // At the edge almost nothing, then more texel by texel, all of them from TAPER texels in.
        double[] share = new double[16];
        for (int u = 0; u < 16; u++) {
            share[u] = (double) kept[u] / had[u];
        }
        assertTrue(share[0] < 0.2, "at the edge: " + share[0]);
        for (int u = 1; u < VeinMesh.TAPER; u++) {
            assertTrue(share[u] > share[u - 1], "thinner toward the edge: " + java.util.Arrays.toString(share));
        }
        for (int u = VeinMesh.TAPER; u < 16; u++) {
            assertEquals(1.0, share[u], "untouched past the taper");
        }
    }
}
