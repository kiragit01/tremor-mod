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
        java.util.Set<Long> socket = Grip.socket(shape, 21);
        int[] rows = new int[48], other = new int[48];
        int edges = 0, cut = 0, along = 0, same = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            for (int k = 0; k < 6; k++) {
                int x = c[0] + DX[k], y = c[1] + DY[k], z = c[2] + DZ[k], side = k ^ 1;
                if (shape.air(x, y, z)) {
                    continue;
                }
                boolean any = LairOil.face(shape, 21, socket, x, y, z, side, LairOil.zone(shape, x, y, z), rows);
                java.util.Map<Long, Integer> mine = tones(x, y, z, side, rows);
                // Round each outer edge of its block (the lair's air beyond it too), on the block's face that looks there.
                for (int s = 0; s < 6; s++) {
                    if (s == side || s == (side ^ 1) || !shape.air(x + DX[s], y + DY[s], z + DZ[s])) {
                        continue;
                    }
                    boolean next = LairOil.face(shape, 21, socket, x, y, z, s, LairOil.zone(shape, x, y, z), other);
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
        java.util.Set<Long> socket = Grip.socket(shape, 21);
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
                boolean any = LairOil.face(shape, 21, socket, x, y, z, k ^ 1, zone, rows);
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
        java.util.Set<Long> socket = Grip.socket(shape, 21);
        int[] rows = new int[48], next = new int[48], out = new int[4 * 256];
        int edged = 0, rects = 0, along = 0, same = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            for (int k = 0; k < 6; k++) {
                int x = c[0] + DX[k], y = c[1] + DY[k], z = c[2] + DZ[k], side = k ^ 1;
                if (shape.air(x, y, z)
                        || !LairOil.face(shape, 21, socket, x, y, z, side, LairOil.zone(shape, x, y, z), rows)) {
                    continue;
                }
                // The face beside it on the same plane, past its high u edge: the tones go on across that edge.
                int[] u = SwallowBlots.AXIS_U[side];
                int nx = x + u[0], ny = y + u[1], nz = z + u[2];
                if (!shape.air(nx, ny, nz) && shape.air(nx + DX[side], ny + DY[side], nz + DZ[side])) {
                    LairOil.face(shape, 21, socket, nx, ny, nz, side, LairOil.zone(shape, nx, ny, nz), next);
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

    @Test
    void theHeartsMoundIsPaintedAsTheHeartsOwnAndRunsOnRoundItsEdges() {
        int[] rows = new int[48], other = new int[48];
        double black = 0, topBlack = 0;
        int faces = 0, tops = 0, edges = 0, cut = 0;
        for (long seed = 1; seed <= 40; seed++) {
            LairShape shape = new LairShape(seed, 5, 5, 2, 3);
            java.util.Set<Long> socket = Grip.socket(shape, seed);
            for (int i = 2; i < shape.socket.size(); i++) { // the mound (the stalk is flesh, never painted)
                int[] s = shape.socket.get(i);
                if (!socket.contains(LairShape.key(s[0], s[1], s[2]))) {
                    continue;
                }
                for (int side = 0; side < 6; side++) {
                    if (!open(shape, socket, s[0] + DX[side], s[1] + DY[side], s[2] + DZ[side])) {
                        continue;
                    }
                    int zone = LairOil.zone(shape, s[0], s[1], s[2]);
                    LairOil.face(shape, seed, socket, s[0], s[1], s[2], side, zone, rows);
                    double share = 0;
                    for (int v = 0; v < 16; v++) {
                        share += Integer.bitCount(rows[v]) / 256.0;
                    }
                    black += share;
                    faces++;
                    topBlack += side == 1 ? share : 0;
                    tops += side == 1 ? 1 : 0;
                    // Round each outer edge onto the face that looks out past it: never black to the edge on one,
                    // bare all along it on the other.
                    java.util.Map<Long, Integer> mine = tones(s[0], s[1], s[2], side, rows);
                    for (int t = 0; t < 6; t++) {
                        if (t == side || t == (side ^ 1)
                                || !open(shape, socket, s[0] + DX[t], s[1] + DY[t], s[2] + DZ[t])) {
                            continue;
                        }
                        LairOil.face(shape, seed, socket, s[0], s[1], s[2], t, zone, other);
                        java.util.Map<Long, Integer> theirs = tones(s[0], s[1], s[2], t, other);
                        int n = 0, blackHere = 0, bareThere = 0;
                        for (java.util.Map.Entry<Long, Integer> e : mine.entrySet()) {
                            Integer there = theirs.get(e.getKey());
                            if (there != null) {
                                n++;
                                blackHere += e.getValue() == 0 ? 1 : 0;
                                bareThere += there == -1 ? 1 : 0;
                            }
                        }
                        edges++;
                        cut += n == 16 && blackHere == 16 && bareThere == 16 ? 1 : 0;
                    }
                }
            }
        }
        assertTrue(faces > 100 && tops > 20, faces + " faces of the mounds open to the air, " + tops + " tops");
        // Black about the heart as its floor is round the mound's foot: the tops all but whole, the sides mostly.
        assertTrue(topBlack / tops > 0.8, "black on the mounds' tops " + topBlack / tops);
        assertTrue(black / faces > 0.7, "black on the mounds' faces " + black / faces);
        // With the mound's blocks taken for air, as the walls' field has it, 6 of 430 (seeds 1 to 40) were cut so.
        assertTrue(cut < 0.005 * edges, cut + " of " + edges + " outer edges black to the edge on one face, bare on the other");
    }

    @Test
    void aBrokenBlocksHoleTakesTheOilOnFromItsRimAndLosesItDeeperIn() {
        LairShape shape = new LairShape(21, 5, 5, 2, 3);
        java.util.Set<Long> socket = Grip.socket(shape, 21);
        int[] rows = new int[48], other = new int[48];
        int edges = 0, cut = 0, along = 0, same = 0, hard = 0;
        double[] black = new double[4];
        int[] walls = new int[4];
        double rimBlack = 0;
        int rims = 0;
        for (long key : shape.air.keySet()) {
            int[] c = LairShape.cell(key);
            int x = c[0], y = c[1] - 1, z = c[2]; // the floor under this air cell, broken out and dug on down
            if (open(shape, socket, x, y, z) || open(shape, socket, x, y - 1, z) || open(shape, socket, x, y - 2, z)) {
                continue;
            }
            int zone = LairOil.zone(shape, x, y, z);
            java.util.Map<Long, int[]> holes = new java.util.HashMap<>();
            for (int d = 1; d <= 3; d++) {
                holes.put(LairShape.key(x, y + 1 - d, z), new int[]{d, zone, 1}); // dug down from the floor
            }
            for (int k = 2; k < 6; k++) {
                int wx = x + DX[k], wz = z + DZ[k];
                // The rim: the floor block beside the hole, the lair's air over it; its face into the hole and its top
                // both laid with the hole open (laid as it was, the top cut a seventh of the rim's texels black on bare).
                if (!open(shape, socket, wx, y, wz) && open(shape, socket, wx, y + 1, wz)) {
                    boolean wall = LairOil.face(shape, 21, socket, wx, y, wz, k ^ 1, holes, rows);
                    boolean top = LairOil.face(shape, 21, socket, wx, y, wz, 1, holes, other);
                    rims++; // all rims, oiled or not, as the walls are counted
                    if (top) {
                        for (int t = 0; t < 256; t++) {
                            rimBlack += tone(other, t & 15, t >> 4) == 0 ? 1 / 256.0 : 0;
                        }
                    }
                    if (wall || top) {
                        java.util.Map<Long, Integer> mine = tones(wx, y, wz, k ^ 1, rows), theirs = tones(wx, y, wz, 1, other);
                        int dark = 0, bare = 0, darkThere = 0, bareHere = 0, n = 0;
                        for (java.util.Map.Entry<Long, Integer> e : mine.entrySet()) {
                            Integer there = theirs.get(e.getKey());
                            if (there != null) {
                                n++;
                                along++;
                                same += there.equals(e.getValue()) ? 1 : 0;
                                hard += (there == 0 && e.getValue() == -1 || there == -1 && e.getValue() == 0) ? 1 : 0;
                                dark += e.getValue() == 0 ? 1 : 0;
                                bareHere += e.getValue() == -1 ? 1 : 0;
                                darkThere += there == 0 ? 1 : 0;
                                bare += there == -1 ? 1 : 0;
                            }
                        }
                        edges++;
                        cut += n == 16 && (dark == 16 && bare == 16 || darkThere == 16 && bareHere == 16) ? 1 : 0;
                    }
                }
                // The tunnel's walls at each depth, where rock stands beside it.
                for (int d = 1; d <= 3; d++) {
                    int wy = y + 1 - d;
                    if (!open(shape, socket, wx, wy, wz)) {
                        walls[d]++;
                        if (LairOil.face(shape, 21, socket, wx, wy, wz, k ^ 1, holes, rows)) {
                            for (int t = 0; t < 256; t++) {
                                black[d] += tone(rows, t & 15, t >> 4) == 0 ? 1 / 256.0 : 0;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(edges > 300, edges + " rims with oil on one side or both");
        assertTrue(same > 0.85 * along, same + " of " + along + " texels the same tone round the rims");
        assertTrue(cut < 0.01 * edges, cut + " of " + edges + " rims black to the edge on one face, bare on the other");
        assertTrue(hard < 0.005 * along, hard + " of " + along + " rim texels black on one face, bare on the other");
        double first = black[1] / walls[1], second = black[2] / walls[2], third = black[3] / walls[3];
        double floor = rimBlack / rims;
        assertTrue(first > 0.6 * floor, "the first block's walls oiled as the floor round it: " + first + ", " + floor);
        assertTrue(second < first && third < 0.25 * first, "thinning out deeper in: " + first + ", " + second + ", " + third);
    }

    /** Open to the oil: the lair's air but the socket's blocks. */
    private static boolean open(LairShape shape, java.util.Set<Long> socket, int x, int y, int z) {
        return shape.air(x, y, z) && !socket.contains(LairShape.key(x, y, z));
    }
}
