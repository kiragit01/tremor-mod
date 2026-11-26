package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.shape.SwallowBlots;

class LairOilTest {
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};

    /** The tone of texel (u, v) in a face's rows: 0 black, 1 soaked, 2 damp, -1 bare. */
    private static int tone(int[] rows, int u, int v) {
        for (int t = 0; t < 3; t++) {
            if ((rows[16 * t + v] >> u & 1) != 0) {
                return t;
            }
        }
        return -1;
    }

    /** The tones of a face by its texels' places on the world's grid (as LairStain#face counts them, packed). */
    private static java.util.Map<Long, Integer> tones(int x, int y, int z, int side, int[] rows) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        int[] v = {x, y, z}, base = new int[3];
        for (int i = 0; i < 3; i++) {
            base[i] = 16 * (v[i] + o[i]) - (a[i] < 0 || b[i] < 0 ? 1 : 0) - (a[i] == 0 && b[i] == 0 && o[i] == 1 ? 1 : 0);
        }
        java.util.Map<Long, Integer> tones = new java.util.HashMap<>();
        for (int row = 0; row < 16; row++) {
            for (int u = 0; u < 16; u++) {
                tones.put(LairShape.key(base[0] + a[0] * u + b[0] * row, base[1] + a[1] * u + b[1] * row,
                        base[2] + a[2] * u + b[2] * row), tone(rows, u, row));
            }
        }
        return tones;
    }

    @Test
    void theOilRunsOnRoundABlocksOuterEdgesNeverCutOffAlongThem() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        int[] rows = new int[48], other = new int[48];
        int edges = 0, cut = 0, along = 0, same = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            for (int k = 0; k < 6; k++) {
                int x = c[0] + DX[k], y = c[1] + DY[k], z = c[2] + DZ[k], side = k ^ 1;
                if (shape.air(x, y, z)) {
                    continue;
                }
                boolean any = LairOil.face(shape, 21, x, y, z, side, LairOil.zone(shape, x, y, z), rows);
                java.util.Map<Long, Integer> mine = tones(x, y, z, side, rows);
                // Round each outer edge of its block (the lair's air beyond it too), on the block's face that looks there.
                for (int s = 0; s < 6; s++) {
                    if (s == side || s == (side ^ 1) || !shape.air(x + DX[s], y + DY[s], z + DZ[s])) {
                        continue;
                    }
                    boolean next = LairOil.face(shape, 21, x, y, z, s, LairOil.zone(shape, x, y, z), other);
                    if (!any && !next) {
                        continue;
                    }
                    java.util.Map<Long, Integer> theirs = tones(x, y, z, s, other);
                    int black = 0, bare = 0, n = 0;
                    for (java.util.Map.Entry<Long, Integer> e : mine.entrySet()) {
                        Integer there = theirs.get(e.getKey());
                        if (there == null) {
                            continue; // not on the edge they share
                        }
                        n++;
                        along++;
                        same += there.equals(e.getValue()) ? 1 : 0;
                        black += e.getValue() == 0 ? 1 : 0;
                        bare += there == -1 ? 1 : 0;
                    }
                    edges++;
                    cut += n == 16 && black == 16 && bare == 16 ? 1 : 0; // black to the edge here, bare along it there
                }
            }
        }
        assertTrue(edges > 1000, edges + " outer edges with oil on one side or both");
        assertTrue(same > 0.85 * along, same + " of " + along + " texels the same tone round the outer edges");
        assertTrue(cut < 0.01 * edges, cut + " of " + edges + " outer edges black to the edge on one face, bare on the other");
    }

    @Test
    void theBlotsKeepToTheOiledStonesZonesAndNoneByTheMouth() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        int[] rows = new int[48];
        double blackOiled = 0, blackPlain = 0;
        int oiled = 0, plain = 0, mouth = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            for (int k = 0; k < 6; k++) {
                int x = c[0] + DX[k], y = c[1] + DY[k], z = c[2] + DZ[k];
                if (shape.air(x, y, z)) {
                    continue;
                }
                int zone = LairOil.zone(shape, x, y, z);
                boolean any = LairOil.face(shape, 21, x, y, z, k ^ 1, zone, rows);
                if (zone != LairShape.HEART && zone >= shape.route.size() - LairOil.MOUTH) {
                    mouth += any ? 1 : 0;
                    continue;
                }
                int black = 0;
                for (int v = 0; v < 16; v++) {
                    black += Integer.bitCount(rows[v]);
                }
                if (LairOil.oiled(shape, 21, x, y, z, zone, shape.air(x, y + 1, z))) {
                    oiled++;
                    blackOiled += black / 256.0;
                } else {
                    plain++;
                    blackPlain += black / 256.0;
                }
            }
        }
        assertTrue(mouth == 0, mouth + " faces with oil by the mouth");
        assertTrue(oiled > 1000 && plain > 1000, oiled + " oiled, " + plain + " plain");
        // Where the oiled stone was the rock is mostly black; where it was not, mostly bare.
        assertTrue(blackOiled / oiled > 0.6 && blackPlain / plain < 0.3,
                "black on the oiled stone's faces " + blackOiled / oiled + ", on the others' " + blackPlain / plain);
    }

    @Test
    void theirEdgesAreRaggedAndRunOnOverTheBlocksEdges() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        int[] rows = new int[48], next = new int[48], out = new int[4 * 256];
        int edged = 0, rects = 0, along = 0, same = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            for (int k = 0; k < 6; k++) {
                int x = c[0] + DX[k], y = c[1] + DY[k], z = c[2] + DZ[k], side = k ^ 1;
                if (shape.air(x, y, z) || !LairOil.face(shape, 21, x, y, z, side, LairOil.zone(shape, x, y, z), rows)) {
                    continue;
                }
                // The face beside it on the same plane, past its high u edge: the tones go on across that edge.
                int[] u = SwallowBlots.AXIS_U[side];
                int nx = x + u[0], ny = y + u[1], nz = z + u[2];
                if (!shape.air(nx, ny, nz) && shape.air(nx + DX[side], ny + DY[side], nz + DZ[side])) {
                    LairOil.face(shape, 21, nx, ny, nz, side, LairOil.zone(shape, nx, ny, nz), next);
                    for (int v = 0; v < 16; v++) {
                        along++;
                        same += tone(rows, 15, v) == tone(next, 0, v) ? 1 : 0;
                    }
                }
                int black = 0;
                for (int v = 0; v < 16; v++) {
                    black += Integer.bitCount(rows[v]);
                }
                if (black > 24 && black < 232) {
                    edged++;
                    rects += SwallowBlots.rects(java.util.Arrays.copyOf(rows, 16), 0, out);
                }
            }
        }
        assertTrue(edged > 300, edged + " faces an edge of the black crosses");
        // An edge crossing a face is never one straight line: many rectangles to a face's black.
        assertTrue(rects > 5.0 * edged, rects / (double) edged + " rectangles of black to a face an edge crosses");
        assertTrue(same > 0.85 * along, same + " of " + along + " texels the same tone across the blocks' edges");
    }
}
