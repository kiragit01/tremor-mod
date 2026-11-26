package tremor.client.hollow;

import tremor.core.path.PathMap;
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
        /** Whether its floor is a heart (no vein drawn over the heart itself). */
        boolean overHeart;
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
                    && twigs == o.twigs && overHeart == o.overHeart;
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
        final float[] along, n, lag;
        final int[] strand;

        Drawing(int[] faces, int count, int[] face, int[] u, int[] v, int[] side, float[] along, float[] n,
                float[] lag, int[] strand) {
            this.lag = lag;
            this.strand = strand;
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
            // Over a heart in the floor the walls are webbed with the vein: the cell over it, every rock side.
            int[] over = {node[0], node[1] + 1, node[2]};
            if (cells.open(over[0], over[1], over[2])) {
                boolean at = end[0] == over[0] && end[1] == over[1] && end[2] == over[2];
                if (at || side(end, over) >= 0) {
                    Cell oc = cell(vein, over, hearts);
                    if (!at) {
                        oc.s[h] = 0.5;
                        link(vein, end, over, h, false);
                    }
                    oc.overHeart = true;
                    for (int e = 0; e < 4; e++) {
                        if (!cells.open(over[0] + DX[e], over[1], over[2] + DZ[e])) {
                            oc.stubs |= 1 << e;
                            oc.hearts[e] |= 1 << h;
                            oc.edge[e][h] = 0;
                        }
                    }
                }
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
                // From the open cell beside the cache nearest the heart, so the twig ends against it, not over it.
                int[] from = cache;
                double fromD = Double.MAX_VALUE;
                for (int side = 0; side < 4; side++) {
                    int nx = cache[0] + DX[side], nz = cache[2] + DZ[side];
                    double d = maps.get(best).at(nx + 0.5, cache[1] + 0.5, nz + 0.5);
                    if (cells.open(nx, cache[1], nz) && d < fromD) {
                        fromD = d;
                        from = new int[]{nx, cache[1], nz};
                    }
                }
                List<int[]> path = descend(cells, maps.get(best), from[0], from[1], from[2], trunk);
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
                if (side >= 0 && !trunk.contains(key(start))) {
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
    static int[] floor(PathMap.Cells cells, int x, int y, int z) {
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

    /** Strands of a trunk across a side this far along the way from its heart (blocks): a plexus near it, one far off. */
    static int strands(double s) {
        return s < 4 ? 6 : s < 8 ? 5 : s < 14 ? 4 : s < 22 ? 3 : s < 35 ? 2 : 1;
    }

    /** A growing list of texels for {@link Drawing}. */
    private static final class Texels {
        int count;
        int[] face = new int[256], u = new int[256], v = new int[256], side = new int[256], strand = new int[256];
        float[] along = new float[256], n = new float[256], lag = new float[256];
        int[] faces = new int[64];
        int nf;
        final Map<Long, Integer> faceIndex = new HashMap<>();
        final java.util.Set<Long> taken = new java.util.HashSet<>();

        /** The index of face {@code dir} of the block, added if new. */
        int face(int bx, int by, int bz, int dir) {
            return faceIndex.computeIfAbsent(key(bx, by, bz) * 8 + dir, k -> {
                if (4 * nf + 4 > faces.length) {
                    faces = java.util.Arrays.copyOf(faces, faces.length * 2);
                }
                faces[4 * nf] = bx;
                faces[4 * nf + 1] = by;
                faces[4 * nf + 2] = bz;
                faces[4 * nf + 3] = dir;
                return nf++;
            });
        }

        void add(int f, int fu, int fv, int e, float a, float number, float l, int k) {
            if (fu < 0 || fu > 15 || fv < 0 || fv > 15 || !taken.add((long) f << 8 | fv << 4 | fu)) {
                return;
            }
            if (count == face.length) {
                int m = count * 2;
                face = java.util.Arrays.copyOf(face, m);
                u = java.util.Arrays.copyOf(u, m);
                v = java.util.Arrays.copyOf(v, m);
                side = java.util.Arrays.copyOf(side, m);
                strand = java.util.Arrays.copyOf(strand, m);
                along = java.util.Arrays.copyOf(along, m);
                n = java.util.Arrays.copyOf(n, m);
                lag = java.util.Arrays.copyOf(lag, m);
            }
            face[count] = f;
            u[count] = fu;
            v[count] = fv;
            side[count] = e;
            strand[count] = k;
            along[count] = a;
            n[count] = number;
            lag[count] = l;
            count++;
        }
    }

    /**
     * How the cell's vein is drawn, texel by texel: from each side it crosses to the middle of the cell, a strand for
     * each of {@link #strands} (a twig: one, on the floor), laid round the passage's cross-section (the floor, the
     * wall on one hand, the ceiling, the wall on the other, those that are rock), each crossing the side at a point of
     * its own (shared with the cell beyond) and the middle at another, wandering a texel either way between, so the
     * strands of the cells along a way run on, split and join, and cross from the floor up a wall and over the
     * ceiling; up the riser where the floor beyond is higher. {@code cells} tells rock from air.
     */
    static Drawing draw(Cell c, PathMap.Cells cells) {
        Texels out = new Texels();
        out.face(c.x, c.y - 1, c.z, UP); // the floor first
        int h = 1;
        while (h < 4 && cells.open(c.x, c.y + h, c.z)) {
            h++;
        }
        for (int e = 0; e < 4; e++) {
            if (c.width[e] == 0) {
                continue;
            }
            boolean twig = (c.twigs >> e & 1) != 0;
            double s = Double.MAX_VALUE;
            for (int i = 0; i < c.edge[e].length; i++) {
                if ((c.hearts[e] >> i & 1) != 0) {
                    s = Math.min(s, c.edge[e][i]);
                }
            }
            int count = twig ? 1 : strands(s) + (Integer.bitCount(c.hearts[e]) > 1 ? 1 : 0);
            int thick = !twig && s < NEAR ? 2 : 1;
            boolean alongX = DX[e] != 0;
            // Across the way: z for a way along x, x for one along z; the high hand toward +z or +x.
            int hx = alongX ? 0 : 1, hz = alongX ? 1 : 0;
            boolean high = !twig && !cells.open(c.x + hx, c.y, c.z + hz);
            boolean low = !twig && !cells.open(c.x - hx, c.y, c.z - hz);
            boolean top = !twig && h < 4 && !cells.open(c.x, c.y + h, c.z);
            int wall = 16 * h, perimeter = 16 + (high ? wall : 0) + (top ? 16 : 0) + (low ? wall : 0);
            int edgeT = DX[e] > 0 ? c.x * 16 + 15 : DX[e] < 0 ? c.x * 16 : DZ[e] > 0 ? c.z * 16 + 15 : c.z * 16;
            int step = DX[e] + DZ[e] > 0 ? -1 : 1;
            int base = alongX ? c.z * 16 : c.x * 16;
            int ex = e == 2 ? c.x - 1 : c.x, ez = e == 3 ? c.z - 1 : c.z;
            for (int k = 0; k < count; k++) {
                double q0, q1;
                if (twig || k == 0) {
                    // The first strand always on the floor (a twig's only one): the way's own line, up every step.
                    q0 = 8 + offset(c.x, c.z, e) + 0.5;
                    q1 = 8 + (int) Math.floor(hash(c.x, c.y, c.z, 23) * 7) - 3 + 0.5;
                } else if (perimeter == 16) {
                    // Open ground, the floor alone: the others spread across it.
                    q0 = 16 * (k + 0.5 + (hash(ex, k, ez, 31 + e % 2) - 0.5) * 0.8) / count;
                    q1 = 16 * (k + 0.5 + (hash(c.x, c.y * 8 + k, c.z, 37) - 0.5) * 0.9) / count;
                } else {
                    // The others spread round the rest of the cross-section, past the floor's middle.
                    q0 = 8 + (perimeter - 16) * (k - 0.5 + (hash(ex, k, ez, 31 + e % 2) - 0.5) * 0.8) / (count - 1)
                            + 8;
                    q1 = 8 + (perimeter - 16) * (k - 0.5 + (hash(c.x, c.y * 8 + k, c.z, 37) - 0.5) * 0.9) / (count - 1)
                            + 8;
                }
                double dq = q1 - q0;
                if (dq > perimeter / 2.0) {
                    dq -= perimeter;
                } else if (dq < -perimeter / 2.0) {
                    dq += perimeter;
                }
                int steps = (int) Math.max(8, Math.ceil(Math.abs(dq)));
                float lag = (float) ((hash(k, e, c.x * 31 + c.z, 41) - 0.5) * 1.5);
                for (int i = 0; i <= steps; i++) {
                    double a = 8.0 * i / steps, q = q0 + dq * i / steps;
                    int t = edgeT + step * (int) Math.min(8, Math.round(a));
                    double r = hash(t, (int) Math.floor(q), k, 11);
                    int jitter = i > 1 && i < steps - 1 ? (r < 0.2 ? -1 : r > 0.8 ? 1 : 0) : 0;
                    int extra = hash(t, (int) Math.floor(q), k, 13) < 0.1 ? 1 : 0;
                    for (int o = 0; o < thick + extra; o++) {
                        int qq = Math.floorMod((int) Math.floor(q) + jitter + o, perimeter);
                        place(out, cells, c, e, k, alongX, hx, hz, high, top, low, h, base, t, qq, (float) (a / 8),
                                (float) hash(t, qq, k, 1), lag);
                    }
                }
                // Up the riser where the floor beyond is higher (the lower cell draws it), for a strand on the floor.
                int qe = Math.floorMod((int) Math.floor(q0), perimeter);
                if (c.dy[e] > 0 && (c.stubs >> e & 1) == 0 && qe < 16) {
                    int across = base + qe;
                    for (int j = 0; j < c.dy[e]; j++) {
                        int bx = c.x + DX[e], by = c.y + j, bz = c.z + DZ[e], f = FACE[(e + 2) % 4];
                        int fi = out.face(bx, by, bz, f);
                        for (int row = 0; row < 16; row++) {
                            double r = hash(across, by * 16 + row, e, 17);
                            int jitter = row > 0 && row < 15 ? (r < 0.15 ? -1 : r > 0.85 ? 1 : 0) : 0;
                            for (int o = 0; o < thick; o++) {
                                int ta = across + jitter + o;
                                double wx = alongX ? bx + (DX[e] > 0 ? 0 : 1) : (ta + 0.5) / 16;
                                double wz = alongX ? (ta + 0.5) / 16 : bz + (DZ[e] > 0 ? 0 : 1);
                                double wy = by + (row + 0.5) / 16;
                                out.add(fi, grid(SwallowBlots.AXIS_U[f], SwallowBlots.ORIGIN[f], bx, by, bz, wx, wy,
                                                wz), grid(SwallowBlots.AXIS_V[f], SwallowBlots.ORIGIN[f], bx, by, bz, wx,
                                                wy, wz), e, 0, (float) hash(ta, by * 16 + row, e, 1), lag, k);
                            }
                        }
                    }
                }
            }
        }
        return new Drawing(java.util.Arrays.copyOf(out.faces, 4 * out.nf), out.count, out.face, out.u, out.v, out.side,
                out.along, out.n, out.lag, out.strand);
    }

    /**
     * Puts the texel {@code q} round the cross-section (the floor, the high wall, the ceiling, the low wall, those
     * present) and {@code t} along the way (world texels) on its face, if that face is rock.
     */
    private static void place(Texels out, PathMap.Cells cells, Cell c, int e, int k, boolean alongX, int hx, int hz,
                              boolean high, boolean top, boolean low, int h, int base, int t, int q, float a,
                              float number, float lag) {
        int wall = 16 * h;
        int bx, by, bz, dir;
        double wc, wy;
        if (q < 16) {
            if (c.overHeart) {
                return; // the floor is the heart
            }
            bx = c.x;
            by = c.y - 1;
            bz = c.z;
            dir = UP;
            wc = (base + q + 0.5) / 16;
            wy = c.y;
        } else if (high && q - 16 < wall) {
            int r = q - 16;
            bx = c.x + hx;
            by = c.y + r / 16;
            bz = c.z + hz;
            dir = alongX ? 2 : 4; // the face toward the cell: north (of the block at +z) or west (of the one at +x)
            wc = alongX ? c.z + 1 : c.x + 1;
            wy = c.y + (r + 0.5) / 16;
        } else {
            int rest = q - 16 - (high ? wall : 0);
            if (top && rest < 16) {
                bx = c.x;
                by = c.y + h;
                bz = c.z;
                dir = 0;
                wc = (base + 15 - rest + 0.5) / 16;
                wy = c.y + h;
            } else {
                rest -= top ? 16 : 0;
                if (!low || rest < 0 || rest >= wall) {
                    return;
                }
                int r = wall - 1 - rest;
                bx = c.x - hx;
                by = c.y + r / 16;
                bz = c.z - hz;
                dir = alongX ? 3 : 5; // south (of the block at -z) or east (of the one at -x)
                wc = alongX ? c.z : c.x;
                wy = c.y + (r + 0.5) / 16;
            }
        }
        if (cells.open(bx, by, bz)) {
            return; // air there: no face to lie on
        }
        double wa = (t + 0.5) / 16;
        double wx = alongX ? wa : wc, wz = alongX ? wc : wa;
        int f = out.face(bx, by, bz, dir);
        out.add(f, grid(SwallowBlots.AXIS_U[dir], SwallowBlots.ORIGIN[dir], bx, by, bz, wx, wy, wz),
                grid(SwallowBlots.AXIS_V[dir], SwallowBlots.ORIGIN[dir], bx, by, bz, wx, wy, wz), e, a, number, lag, k);
    }

    /** The texel along axis {@code a} of a face whose grid starts at {@code b + o}, of the point {@code px, py, pz}. */
    private static int grid(int[] a, int[] o, int bx, int by, int bz, double px, double py, double pz) {
        return (int) Math.floor(16 * (a[0] * (px - bx - o[0]) + a[1] * (py - by - o[1]) + a[2] * (pz - bz - o[2])));
    }
}
