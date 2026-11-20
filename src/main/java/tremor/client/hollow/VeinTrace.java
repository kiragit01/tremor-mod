package tremor.client.hollow;

import tremor.core.shape.SwallowBlots;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the heart's vein lies on the floor of the ways ({@link HollowVein}): from each living heart along the shortest
 * open way ({@link PathMap}) to the place the player arrived at (its trunk), and from each cache down the way of its
 * nearest heart to the first trunk cell met (a twig); and how each floor cell's stretch of it is drawn, as texels on
 * the faces' 16-texel grid: from each side the vein crosses to a seeded point inside the cell, wandering a texel either
 * way, 3 texels wide within {@link #NEAR} blocks of a heart, 2 within {@link #MIDDLE}, 1 beyond, a texel wider where
 * trunks of two hearts share it; up the riser where the way steps. Plain Java, no game classes.
 */
final class VeinTrace {
    /** The sides of a cell: east (+x), south (+z), west, north. */
    static final int[] DX = {1, 0, -1, 0}, DZ = {0, 1, 0, -1};
    /** The face of a block toward each side, as {@code Direction} ordinals (east 5, south 3, west 4, north 2). */
    private static final int[] FACE = {5, 3, 4, 2};
    private static final int UP = 1;
    /** A trunk is 3 texels wide this near a heart (blocks of way), 2 this near, 1 beyond. */
    static final double NEAR = 10, MIDDLE = 25;

    /** A floor cell the vein crosses: the open cell over the floor. */
    static final class Cell {
        final int x, y, z;
        /** Texels wide across each side; 0 where the vein does not cross it. */
        final int[] width = new int[4];
        /** How much higher the floor beyond each side lies (the riser to draw up). */
        final int[] dy = new int[4];
        /** The hearts (bits by index in {@link #nodes}) whose trunk crosses each side. */
        int[] hearts = new int[4];
        /** Sides ending against a heart or a cache (no floor cell beyond); sides that are a twig's. */
        int stubs, twigs;
        /** Distance along the way to each heart at the middle and at each side, NaN off its trunk. */
        double[] s;
        double[][] edge;
        /** The hearts the trace was made for, by index. */
        List<int[]> nodes;
        /** Game time it came, and went (NaN while it stays): it grows in and fades out texel by texel. */
        double born = Double.NaN, gone = Double.NaN;
        /** How it is drawn ({@link #draw}), worked out when first needed. */
        Drawing drawing;

        Cell(int x, int y, int z, int hearts) {
            this.x = x;
            this.y = y;
            this.z = z;
            s = nan(hearts);
            edge = new double[4][];
            for (int i = 0; i < 4; i++) {
                edge[i] = nan(hearts);
            }
        }

        /** Whether it is drawn as {@code o} is (so a new trace keeps the cell as it is). */
        boolean sameShape(Cell o) {
            return java.util.Arrays.equals(width, o.width) && java.util.Arrays.equals(dy, o.dy) && stubs == o.stubs
                    && twigs == o.twigs;
        }

        /** Takes the new trace's distances and hearts (the shape the same). */
        void take(Cell o) {
            s = o.s;
            edge = o.edge;
            hearts = o.hearts;
            nodes = o.nodes;
        }
    }

    /**
     * The texels of a cell's vein, face by face: {@link #faces} four ints a face (block x, y, z, Direction ordinal),
     * the floor first; per texel its face, u, v (on the face's grid as the belly's stain lays it), the side whose
     * stretch it is, how far along that stretch from the side to the middle (0..1), and its own number (0..1).
     */
    static final class Drawing {
        final int[] faces;
        final int count;
        final int[] face, u, v, side;
        final float[] along, n;

        Drawing(int[] faces, int count, int[] face, int[] u, int[] v, int[] side, float[] along, float[] n) {
            this.faces = faces;
            this.count = count;
            this.face = face;
            this.u = u;
            this.v = v;
            this.side = side;
            this.along = along;
            this.n = n;
        }
    }

    private VeinTrace() {
    }

    static long key(int x, int y, int z) {
        return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | (y & 0xFFF);
    }

    private static double[] nan(int n) {
        double[] a = new double[n];
        java.util.Arrays.fill(a, Double.NaN);
        return a;
    }

    /**
     * The vein of the hearts at {@code nodes} (each with its walked {@code maps}, same order) for a player who arrived
     * at {@code ax, ay, az}, with twigs to the caches at {@code caches}; by {@link #key}.
     */
    static Map<Long, Cell> trace(PathMap.Cells cells, List<PathMap> maps, List<int[]> nodes, int ax, int ay, int az,
                                 List<int[]> caches) {
        Map<Long, Cell> vein = new HashMap<>();
        int hearts = maps.size();
        for (int h = 0; h < hearts; h++) {
            PathMap map = maps.get(h);
            List<int[]> path = descend(cells, map, ax, ay, az, null);
            if (path.isEmpty()) {
                continue;
            }
            for (int i = 0; i < path.size(); i++) {
                int[] f = path.get(i);
                Cell c = cell(vein, f, hearts);
                c.s[h] = map.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5);
                if (i > 0) {
                    link(vein, path.get(i - 1), f, h, false);
                }
            }
            int[] end = path.get(path.size() - 1), node = nodes.get(h);
            int side = side(end, node);
            if (side >= 0) {
                Cell c = vein.get(key(end[0], end[1], end[2]));
                c.stubs |= 1 << side;
                c.hearts[side] |= 1 << h;
                c.edge[side][h] = 0;
            }
        }
        java.util.Set<Long> trunk = new java.util.HashSet<>(vein.keySet());
        if (!trunk.isEmpty()) {
            for (int[] cache : caches) {
                int best = -1;
                double near = Double.MAX_VALUE;
                for (int h = 0; h < hearts; h++) {
                    double d = maps.get(h).at(cache[0] + 0.5, cache[1] + 0.5, cache[2] + 0.5);
                    if (d < near) {
                        near = d;
                        best = h;
                    }
                }
                if (best < 0) {
                    continue;
                }
                List<int[]> path = descend(cells, maps.get(best), cache[0], cache[1], cache[2], trunk);
                if (path.isEmpty() || !trunk.contains(key(path.get(path.size() - 1)))) {
                    continue; // never met a trunk: no twig
                }
                for (int i = 0; i < path.size(); i++) {
                    cell(vein, path.get(i), hearts);
                    if (i > 0) {
                        link(vein, path.get(i - 1), path.get(i), -1, true);
                    }
                }
                int[] start = path.get(0);
                int side = side(start, cache);
                Cell c = vein.get(key(start));
                if (side >= 0 && path.size() > 1 && c.width[side] == 0 && !trunk.contains(key(start))) {
                    c.stubs |= 1 << side;
                    c.twigs |= 1 << side;
                }
            }
        }
        for (Cell c : vein.values()) {
            c.nodes = nodes;
            for (int side = 0; side < 4; side++) {
                int mask = c.hearts[side];
                if (mask != 0) {
                    double s = Double.MAX_VALUE;
                    for (int h = 0; h < hearts; h++) {
                        if ((mask >> h & 1) != 0) {
                            s = Math.min(s, c.edge[side][h]);
                        }
                    }
                    c.width[side] = (s < NEAR ? 3 : s < MIDDLE ? 2 : 1) + (Integer.bitCount(mask) > 1 ? 1 : 0);
                    c.twigs &= ~(1 << side);
                } else if ((c.twigs >> side & 1) != 0) {
                    c.width[side] = 1;
                }
            }
        }
        return vein;
    }

    private static long key(int[] f) {
        return key(f[0], f[1], f[2]);
    }

    private static Cell cell(Map<Long, Cell> vein, int[] f, int hearts) {
        return vein.computeIfAbsent(key(f), k -> new Cell(f[0], f[1], f[2], hearts));
    }

    /** The side of floor cell {@code f} that block {@code b} lies beyond (beside it or beside the floor), or -1. */
    private static int side(int[] f, int[] b) {
        if (b[1] < f[1] - 1 || b[1] > f[1] + 1) {
            return -1;
        }
        for (int side = 0; side < 4; side++) {
            if (f[0] + DX[side] == b[0] && f[2] + DZ[side] == b[2]) {
                return side;
            }
        }
        return -1;
    }

    /** Joins floor cells {@code a} and {@code b} (side by side), on heart {@code h}'s trunk or as a twig. */
    private static void link(Map<Long, Cell> vein, int[] a, int[] b, int h, boolean twig) {
        int side = side(new int[]{a[0], b[1], a[2]}, new int[]{b[0], b[1], b[2]});
        if (side < 0) {
            return;
        }
        Cell ca = vein.get(key(a)), cb = vein.get(key(b));
        int back = (side + 2) % 4;
        ca.dy[side] = b[1] - a[1];
        cb.dy[back] = a[1] - b[1];
        if (twig) {
            ca.twigs |= 1 << side;
            cb.twigs |= 1 << back;
            return;
        }
        ca.hearts[side] |= 1 << h;
        cb.hearts[back] |= 1 << h;
        double s = (ca.s[h] + cb.s[h]) / 2;
        ca.edge[side][h] = s;
        cb.edge[back][h] = s;
    }

    /**
     * The floor cells from the cell at {@code x, y, z} down the map toward its node, each step to the open neighbour
     * nearest the node, every cell taken down to the floor under it; up to the cell beside the node, or the first in
     * {@code stop}.
     */
    static List<int[]> descend(PathMap.Cells cells, PathMap map, int x, int y, int z, java.util.Set<Long> stop) {
        List<int[]> path = new ArrayList<>();
        double d = map.at(x + 0.5, y + 0.5, z + 0.5);
        if (Double.isNaN(d)) {
            return path;
        }
        int[] last = null;
        for (int guard = 0; guard < 4096; guard++) {
            if (cells.open(x, y, z)) {
                int[] f = floor(cells, x, y, z);
                // A floor above or below in the same column (a ledge over a pit) is kept as the one before.
                if (last == null || f[0] != last[0] || f[2] != last[2]) {
                    path.add(f);
                    last = f;
                    if (stop != null && stop.contains(key(f))) {
                        break;
                    }
                }
            }
            int bx = 0, by = 0, bz = 0;
            double bd = d;
            for (int k = 0; k < 6; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0);
                int nz = z + (k == 4 ? 1 : k == 5 ? -1 : 0);
                double nd = map.at(nx + 0.5, ny + 0.5, nz + 0.5);
                if (nd < bd && (nd == 0 || cells.open(nx, ny, nz))) {
                    bd = nd;
                    bx = nx;
                    by = ny;
                    bz = nz;
                }
            }
            if (bd >= d || bd == 0) {
                break; // at the node (or nowhere nearer)
            }
            x = bx;
            y = by;
            z = bz;
            d = bd;
        }
        return path;
    }

    /** The open cell over the floor under the open cell {@code x, y, z} (at most 4 down; else the cell itself). */
    private static int[] floor(PathMap.Cells cells, int x, int y, int z) {
        int f = y;
        for (int i = 0; i < 4 && cells.open(x, f - 1, z); i++) {
            f--;
        }
        return cells.open(x, f - 1, z) ? new int[]{x, y, z} : new int[]{x, f, z};
    }

    /** A number 0..1 by place and salt. */
    static double hash(int x, int y, int z, int salt) {
        return PulseShade.hash(x, y, z, salt);
    }

    /** Texels the point of side {@code side} of the cell at {@code x, z} lies off the side's middle: shared by both cells. */
    private static int offset(int x, int z, int side) {
        int ex = side == 2 ? x - 1 : x, ez = side == 3 ? z - 1 : z;
        return (int) Math.floor(hash(ex, side % 2, ez, 21) * 9) - 4;
    }

    /** How the cell's vein is drawn, texel by texel. */
    static Drawing draw(Cell c) {
        int[] faces = new int[4 * 16];
        int nf = 1;
        faces[0] = c.x;
        faces[1] = c.y - 1;
        faces[2] = c.z;
        faces[3] = UP;
        int cap = 512;
        int[] face = new int[cap], u = new int[cap], v = new int[cap], side = new int[cap];
        float[] along = new float[cap], n = new float[cap];
        boolean[] taken = new boolean[256];
        int count = 0;
        int x0 = c.x * 16, z0 = c.z * 16;
        int cx = x0 + 8 + (int) Math.floor(hash(c.x, c.y, c.z, 23) * 7) - 3;
        int cz = z0 + 8 + (int) Math.floor(hash(c.x, c.y, c.z, 29) * 7) - 3;
        for (int e = 0; e < 4; e++) {
            int w = c.width[e];
            if (w == 0) {
                continue;
            }
            int off = offset(c.x, c.z, e);
            int px = DX[e] > 0 ? x0 + 15 : DX[e] < 0 ? x0 : x0 + 8 + off;
            int pz = DZ[e] > 0 ? z0 + 15 : DZ[e] < 0 ? z0 : z0 + 8 + off;
            int ddx = cx - px, ddz = cz - pz, steps = Math.max(1, Math.max(Math.abs(ddx), Math.abs(ddz)));
            boolean alongX = Math.abs(ddx) >= Math.abs(ddz);
            int qx = alongX ? 0 : 1, qz = alongX ? 1 : 0; // across the line
            for (int k = 0; k <= steps; k++) {
                int bx = px + Math.round((float) ddx * k / steps), bz = pz + Math.round((float) ddz * k / steps);
                double r = hash(bx, c.y, bz, 11);
                int jitter = k > 1 && k < steps - 1 ? (r < 0.2 ? -1 : r > 0.8 ? 1 : 0) : 0;
                int lo = -(w - 1) / 2, hi = w / 2;
                double extra = hash(bx, c.y, bz, 13);
                if (extra < 0.12 && k > 0) {
                    if (extra < 0.06) {
                        lo--;
                    } else {
                        hi++;
                    }
                }
                for (int o = lo; o <= hi; o++) {
                    int tx = bx + qx * (jitter + o), tz = bz + qz * (jitter + o);
                    int i = tx - x0, j = tz - z0;
                    if (i < 0 || i > 15 || j < 0 || j > 15 || taken[i * 16 + j]) {
                        continue;
                    }
                    taken[i * 16 + j] = true;
                    // The floor (Direction.UP): u runs along z, v along x.
                    face[count] = 0;
                    u[count] = j;
                    v[count] = i;
                    side[count] = e;
                    along[count] = (float) k / steps;
                    n[count] = (float) hash(tx, c.y, tz, 1);
                    count++;
                }
            }
            // Up the riser where the floor beyond is higher (the lower cell draws it), at the side's point.
            if (c.dy[e] > 0 && (c.stubs >> e & 1) == 0) {
                int a = (DX[e] != 0 ? pz : px), lo = -(w - 1) / 2, hi = w / 2;
                for (int k = 0; k < c.dy[e] && nf < 16; k++) {
                    int bx = c.x + DX[e], by = c.y + k, bz = c.z + DZ[e], f = FACE[(e + 2) % 4];
                    faces[4 * nf] = bx;
                    faces[4 * nf + 1] = by;
                    faces[4 * nf + 2] = bz;
                    faces[4 * nf + 3] = f;
                    for (int row = 0; row < 16 && count + w + 2 < cap; row++) {
                        double r = hash(a, by * 16 + row, e, 17);
                        int jitter = row > 0 && row < 15 ? (r < 0.15 ? -1 : r > 0.85 ? 1 : 0) : 0;
                        if (k == 0 && row == 0 || k == c.dy[e] - 1 && row == 15) {
                            jitter = 0;
                        }
                        for (int o = lo; o <= hi; o++) {
                            int t = a + jitter + o;
                            // The texel's middle on the face, in blocks.
                            double wx = DX[e] != 0 ? bx + (DX[e] > 0 ? 0 : 1) : (t + 0.5) / 16;
                            double wz = DZ[e] != 0 ? bz + (DZ[e] > 0 ? 0 : 1) : (t + 0.5) / 16;
                            int fu = grid(SwallowBlots.AXIS_U[f], SwallowBlots.ORIGIN[f], bx, by, bz, wx,
                                    by + (row + 0.5) / 16, wz);
                            if (fu < 0 || fu > 15) {
                                continue;
                            }
                            face[count] = nf;
                            u[count] = fu;
                            v[count] = row;
                            side[count] = e;
                            along[count] = 0;
                            n[count] = (float) hash(t, by * 16 + row, e, 1);
                            count++;
                        }
                    }
                    nf++;
                }
            }
        }
        return new Drawing(java.util.Arrays.copyOf(faces, 4 * nf), count, face, u, v, side, along, n);
    }

    /** The texel along axis {@code a} of a face whose grid starts at {@code b + o}, of the point {@code px, py, pz}. */
    private static int grid(int[] a, int[] o, int bx, int by, int bz, double px, double py, double pz) {
        return (int) Math.floor(16 * (a[0] * (px - bx - o[0]) + a[1] * (py - by - o[1]) + a[2] * (pz - bz - o[2])));
    }
}
