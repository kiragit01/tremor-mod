package tremor.client.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.client.hollow.VeinWeb;
import tremor.core.lair.Knot;
import tremor.core.lair.LairShape;

class KnotMeshTest {
    @Test
    void strandsRunIntoTheKnotOverTheRockFromSeveralSidesWhereverItLies() {
        int[] kinds = new int[3];
        for (long seed = 1; seed <= 4; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            for (int i = 0; i < shape.sleepers.size(); i++) {
                KnotMesh knot = KnotMesh.build(shape, i, seed);
                kinds[knot.knot.kind]++;
                int strands = 0;
                for (KnotMesh.Strand s : knot.strands) {
                    strands += s.twig ? 0 : 1;
                    assertTrue(s.length > 0);
                }
                assertTrue(strands >= 2, "seed " + seed + " sleeper " + i + ": from several sides, " + strands);
                int texels = 0, near = 0;
                for (KnotMesh.Face f : knot.faces) {
                    assertTrue(!shape.air(f.x, f.y, f.z), "on a block, not in the air");
                    assertTrue(shape.air(f.x + VeinWeb.DX[f.side], f.y + VeinWeb.DY[f.side], f.z + VeinWeb.DZ[f.side]),
                            "on a face open to the lair: side " + f.side + " at " + f.x + " " + f.y + " " + f.z);
                    double d = Math.sqrt(sq(f.x + 0.5 - knot.knot.mx) + sq(f.y + 0.5 - knot.knot.my) + sq(f.z + 0.5 - knot.knot.mz));
                    assertTrue(d <= knot.reach + 1.5, "within its reach");
                    for (int t = 0; t < f.texels.length; t++) {
                        KnotMesh.Strand s = knot.strands.get(f.strand[t]);
                        assertTrue(f.inward[t] >= 0 && f.inward[t] <= s.length + 1e-3, "in along its strand");
                        near += d < 2 ? 1 : 0;
                    }
                    texels += f.texels.length;
                }
                assertTrue(texels > 40 && near > 10, "seed " + seed + " sleeper " + i + ": " + texels + " texels, "
                        + near + " by the knot");
                // A crown: its lit lump and three at least round it (by a step's edge the rock leaves room for no more).
                assertTrue(knot.lumps.size() >= 4, "a body of lumps: " + knot.lumps.size());
                assertTrue(knot.lumps.stream().anyMatch(l -> l.kind == KnotMesh.CORE), "its lit lump in the middle");
                for (KnotMesh.Lump l : knot.lumps) {
                    // How far its lowest corner goes below its middle, turned as it is drawn (its lean, then its own turn).
                    double low = l.size / 2 * (Math.cos(l.tilt) + Math.sin(l.tilt) * (Math.abs(Math.sin(l.spin)) + Math.abs(Math.cos(l.spin))));
                    assertTrue(l.y - low < 0, "its foot in the rock, nothing standing on air");
                }
                // The same lair, the same knot.
                KnotMesh again = KnotMesh.build(new LairShape(seed, 5, 5, 2, 3), i, seed);
                assertEquals(knot.faces.size(), again.faces.size());
                assertEquals(knot.lumps.size(), again.lumps.size());
            }
        }
        assertTrue(kinds[Knot.WALL] > 0 && kinds[Knot.ROOF] > 0 && kinds[Knot.FLOOR] > 0, java.util.Arrays.toString(kinds));
    }

    @Test
    void noBlockGoesWhereItsLumpsStandButBesideThemItMay() {
        int checked = 0, sizes = 0;
        for (long seed = 1; seed <= 4; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            for (int i = 0; i < shape.sleepers.size(); i++) {
                KnotMesh knot = KnotMesh.build(shape, i, seed);
                Knot k = knot.knot;
                double[] middle = knot.point(0, 0.1, 0);
                assertTrue(knot.cells().contains(LairShape.key((int) Math.floor(middle[0]), (int) Math.floor(middle[1]),
                        (int) Math.floor(middle[2]))), "the cell over its middle");
                for (long key : knot.cells()) {
                    int[] c = LairShape.cell(key);
                    assertTrue(shape.air(c[0], c[1], c[2]), "in the lair's air");
                    int out = (c[0] - k.x) * Knot.DX[k.side] + (c[1] - k.y) * Knot.DY[k.side] + (c[2] - k.z) * Knot.DZ[k.side];
                    assertTrue(out >= 0 && out <= 2, "the layer over its rock (a step up at most): " + out);
                    double across = Math.sqrt(sq(c[0] + 0.5 - middle[0]) + sq(c[1] + 0.5 - middle[1]) + sq(c[2] + 0.5 - middle[2]));
                    assertTrue(across < 1.9, "round its middle, the cells its crown stands in: " + across);
                }
                // A crown up to some two blocks across (less on uneven rock, its lumps pulled in): its middle's cell and
                // a few round it, never the whole ring of eight.
                assertTrue(knot.cells().size() <= 7, "seed " + seed + " sleeper " + i + ": " + knot.cells().size());
                sizes += knot.cells().size();
                checked++;
            }
        }
        assertTrue(checked > 8 && sizes > 2 * checked, "knots looked at: " + checked + ", their cells: " + sizes);
    }

    @Test
    void aBeatComesInAlongEachStrandToTheKnot() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        VeinMesh web = VeinMesh.build(shape, 21);
        int lit = 0, all = 0;
        for (int i = 0; i < shape.sleepers.size(); i++) {
            KnotMesh knot = KnotMesh.build(shape, i, 21);
            knot.arcs(web);
            for (KnotMesh.Strand s : knot.strands) {
                all++;
                if (!Double.isNaN(s.base)) {
                    lit++;
                    assertTrue(s.arrives() > s.base, "it reaches the knot after its outer end");
                }
            }
        }
        assertTrue(lit >= all * 3 / 4, lit + " of " + all + " strands take the web's light");
    }

    private static double sq(double d) {
        return d * d;
    }
}
