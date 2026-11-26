package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import tremor.core.shape.SwallowBlots;

class LairOilTest {
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};

    /** The part of the lair a wall cell stands by: the least of its air's round it (as LairCells). */
    private static int zone(LairShape shape, int x, int y, int z) {
        int zone = Integer.MAX_VALUE;
        for (int k = 0; k < 6; k++) {
            Integer of = shape.air.get(LairShape.key(x + DX[k], y + DY[k], z + DZ[k]));
            zone = of == null ? zone : Math.min(zone, of);
        }
        return zone;
    }

    /** The tone of texel (u, v) in a face's rows: 0 black, 1 soaked, 2 damp, -1 bare. */
    private static int tone(int[] rows, int u, int v) {
        for (int t = 0; t < 3; t++) {
            if ((rows[16 * t + v] >> u & 1) != 0) {
                return t;
            }
        }
        return -1;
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
                int zone = zone(shape, x, y, z);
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
                if (shape.air(x, y, z) || !LairOil.face(shape, 21, x, y, z, side, zone(shape, x, y, z), rows)) {
                    continue;
                }
                // The face beside it on the same plane, past its high u edge: the tones go on across that edge.
                int[] u = SwallowBlots.AXIS_U[side];
                int nx = x + u[0], ny = y + u[1], nz = z + u[2];
                if (!shape.air(nx, ny, nz) && shape.air(nx + DX[side], ny + DY[side], nz + DZ[side])) {
                    LairOil.face(shape, 21, nx, ny, nz, side, zone(shape, nx, ny, nz), next);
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
