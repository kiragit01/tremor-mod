package tremor.client.hollow;

import tremor.core.noise.PerlinNoise;
import tremor.core.path.PathMap;
import tremor.core.shape.SwallowBlots;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The creature's web over the ways of the hollow ({@link HollowWeb}): which faces of rock carry it, and its texels on
 * each face's 16-texel grid. It is laid by noise in the world's own coordinates, so a strand runs on unbroken from face
 * to face and round every crease: ragged cords in the creases (where a floor meets a wall, a wall the ceiling, two
 * walls), two sets of thinner strands over the faces crossing each other, thickest where they leave a crease;
 * overgrown stretches and nearly bare ones by a slow noise; denser within about 2 {@link #NEAR} blocks of
 * way from a heart, in every way round it. Nothing in it follows a way or leads anywhere. And how the light of a beat
 * runs through it ({@link #strength}, {@link #border}, {@link #level}). Plain Java, no game classes.
 */
public final class VeinWeb {
    /** The step to each side, by Direction ordinal: down, up, north, south, west, east. */
    public static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    /** Blocks of way over which a heart thickens the web round it ({@link #heart}): felt within about twice this. */
    static final double NEAR = 6;
    /**
     * Frequencies (a block) of the strands, the cross strands, the overgrowth, a cord's wandering over its crease and
     * its stretches and gaps along it, the lag.
     */
    private static final double STRANDS = 0.42, CROSS = 0.78, GROWTH = 0.11, CORD = 0.85, CORD_RUN = 0.32, LAG = 0.3;
    /** How much the strands' noise changes across a texel, a unit of frequency, about: for a quick no. */
    private static final double SLOPE = 1.7 / 16;
    /** No strand where the noise changes slower than this share of {@link #SLOPE}: there its line would close in a ring. */
    private static final double FLAT = 0.25;
    /** How far short of a strand a cross strand breaks off (texels). */
    private static final double GAP = 1.5;
    /**
     * The noise's axes, turned off the world's grid: the faces lie on the grid, and on them the unturned noise drew
     * ruled lines along it.
     */
    private static final double[] TURN = turn(0.83, 0.61, 0.47);
    /** How far a strand's light runs ahead of or behind the others' (blocks, either way): nerves, not marquee lights. */
    static final double LAG_MOST = 0.7;
    /** A beat's light at a heart is all of it, and falls over this many blocks of way to {@link #FAR_STRENGTH}... */
    private static final double FALL = 14, FAR_STRENGTH = 0.45;
    /** ...a beat weaker than this takes the darker shades of the light. */
    private static final double DIM = 0.5;
    /** A heart's light dies out over this many blocks of way toward where another heart's region begins. */
    static final double BORDER = 2.5;
    /** The kinds of texel: in a crease's cord, on a strand, on a cross strand. */
    static final int CORD_KIND = 0, STRAND = 1, CROSS_STRAND = 2;
    /** Cords weaving along a crease at most: three where it is overgrown, two more near a heart. */
    private static final int CORDS = 5;

    private VeinWeb() {
    }

    /** A face of rock the web lies on: where, the texels on it ({@link #texels}) and as rectangles by shade at rest. */
    public static final class Face {
        final long key;
        final int bx, by, bz, dir;
        public final int[] texels, rects;
        /** {@link HollowWeb}'s: game time it came, and went (NaN while it stays): it grows in and fades texel by texel. */
        double born = Double.NaN, gone = Double.NaN;
        /** {@link HollowWeb}'s: its open cell's {@link #ways} as of the maps' version {@link #waysVersion}. */
        public float[] ways;
        int waysVersion = Integer.MIN_VALUE;

        Face(long key, int[] texels) {
            this.key = key;
            bx = x(key);
            by = y(key);
            bz = z(key);
            dir = dir(key);
            this.texels = texels;
            rects = rects(texels);
        }

        int ax() {
            return bx + DX[dir];
        }

        int ay() {
            return by + DY[dir];
        }

        int az() {
            return bz + DZ[dir];
        }
    }

    /** What a new reading of the hollow's blocks changes: the faces gone, and those to make, nearest first. */
    record Change(long[] gone, long[] make) {
    }

    /** The face of the block at {@code x, y, z} looking along {@code dir}: x and z within 2^23, y within 2^11. */
    public static long key(int x, int y, int z, int dir) {
        return ((long) x & 0xFFFFFF) << 39 | ((long) z & 0xFFFFFF) << 15 | (long) (y & 0xFFF) << 3 | dir;
    }

    static int x(long key) {
        return (int) (key >> 39) << 8 >> 8;
    }

    static int z(long key) {
        return (int) (key >> 15 & 0xFFFFFF) << 8 >> 8;
    }

    static int y(long key) {
        return (int) (key >> 3 & 0xFFF) << 20 >> 20;
    }

    static int dir(long key) {
        return (int) (key & 7);
    }

    // ---- a texel, packed: u, v (4 bits each), the shade at rest (2), the kind (2), its own number (8), its lag (8) ----

    public static int u(int t) {
        return t & 15;
    }

    public static int v(int t) {
        return t >> 4 & 15;
    }

    public static int shade(int t) {
        return t >> 8 & 3;
    }

    static int kind(int t) {
        return t >> 10 & 3;
    }

    /** The texel's own number, 0..1. */
    public static float n(int t) {
        return ((t >> 12 & 255) + 0.5f) / 256;
    }

    /** Blocks the texel's light runs behind its heart's front (ahead if negative). */
    public static float lag(int t) {
        return (byte) (t >> 20) / 100f;
    }

    private static int pack(int u, int v, int shade, int kind, double n, double lag) {
        int n8 = Math.min(255, (int) (n * 256)), l = (int) Math.round(Math.max(-1.27, Math.min(1.27, lag)) * 100);
        return u | v << 4 | shade << 8 | kind << 10 | n8 << 12 | (l & 0xFF) << 20;
    }

    /**
     * The faces of rock the web lies on now, compared with the faces {@code had} (made over the cells {@code before},
     * or null): those gone (no longer rock looking into an open cell some heart's way reaches) and those to make (new,
     * or whose creases changed), nearest {@code px, py, pz} first. {@code box}: the cells' x, y, z and sizes along
     * them; {@code bare}: blocks ({@link VeinTrace#key}) no web lies on (the hearts, the caches).
     */
    static Change change(PathMap.Cells cells, int[] box, PathMap.Cells before, Set<Long> had, List<PathMap> maps,
                         Set<Long> bare, double px, double py, double pz) {
        long[] make = new long[4096];
        int count = 0;
        Set<Long> seen = new HashSet<>();
        int x0 = box[0], y0 = box[1], z0 = box[2], x1 = x0 + box[3], y1 = y0 + box[4], z1 = z0 + box[5];
        for (int y = y0; y < y1; y++) {
            for (int z = z0; z < z1; z++) {
                for (int x = x0; x < x1; x++) {
                    if (!cells.open(x, y, z) || !reached(maps, x, y, z)) {
                        continue;
                    }
                    for (int k = 0; k < 6; k++) {
                        int nx = x + DX[k], ny = y + DY[k], nz = z + DZ[k];
                        if (nx < x0 || ny < y0 || nz < z0 || nx >= x1 || ny >= y1 || nz >= z1
                                || cells.open(nx, ny, nz) || bare.contains(VeinTrace.key(nx, ny, nz))) {
                            continue; // air, beyond what was read, or a heart or a cache
                        }
                        long key = key(nx, ny, nz, k ^ 1);
                        seen.add(key);
                        if (had.contains(key) && (before == null || !creasesChanged(before, cells, key))) {
                            continue;
                        }
                        if (count == make.length) {
                            make = Arrays.copyOf(make, count * 2);
                        }
                        make[count++] = key;
                    }
                }
            }
        }
        long[] gone = had.stream().filter(k -> !seen.contains(k)).mapToLong(Long::longValue).toArray();
        long[] near = new long[count];
        for (int i = 0; i < count; i++) {
            double dx = x(make[i]) - px, dy = y(make[i]) - py, dz = z(make[i]) - pz;
            near[i] = (long) Math.min(Integer.MAX_VALUE, (dx * dx + dy * dy + dz * dz) * 16) << 32 | i;
        }
        Arrays.sort(near);
        long[] sorted = new long[count];
        for (int i = 0; i < count; i++) {
            sorted[i] = make[(int) near[i]];
        }
        return new Change(gone, sorted);
    }

    private static boolean reached(List<PathMap> maps, int x, int y, int z) {
        for (PathMap m : maps) {
            if (m != null && !Double.isNaN(m.at(x + 0.5, y + 0.5, z + 0.5))) {
                return true;
            }
        }
        return false;
    }

    /** Whether any cell beside the face's open cell across its edges is rock in one of the readings and not the other. */
    private static boolean creasesChanged(PathMap.Cells before, PathMap.Cells now, long key) {
        int dir = dir(key), ax = x(key) + DX[dir], ay = y(key) + DY[dir], az = z(key) + DZ[dir];
        int[] a = SwallowBlots.AXIS_U[dir], b = SwallowBlots.AXIS_V[dir];
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? a : b;
            int sign = e % 2 == 0 ? 1 : -1;
            int cx = ax + sign * axis[0], cy = ay + sign * axis[1], cz = az + sign * axis[2];
            if (before.open(cx, cy, cz) != now.open(cx, cy, cz)) {
                return true;
            }
        }
        return false;
    }

    /** The face of {@code key} with its web, as near a heart as its open cell's floor is by way on {@code maps}. */
    public static Face face(PathMap.Cells cells, long key, List<PathMap> maps) {
        return face(cells, key, maps, 1);
    }

    /** As above, a heart thickening it by {@code share} of what it does in the hollow. */
    public static Face face(PathMap.Cells cells, long key, List<PathMap> maps, double share) {
        return face(cells, key, maps, share, 0);
    }

    /** As above, thickened at least as much as {@code least} of a heart's own place does, however far from one. */
    public static Face face(PathMap.Cells cells, long key, List<PathMap> maps, double share, double least) {
        int dir = dir(key), ax = x(key) + DX[dir], ay = y(key) + DY[dir], az = z(key) + DZ[dir];
        int[] f = VeinTrace.floor(cells, ax, ay, az);
        double s = Double.NaN;
        for (PathMap m : maps) {
            double d = m == null ? Double.NaN : m.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5);
            if (!Double.isNaN(d) && !(d >= s)) {
                s = d;
            }
        }
        return new Face(key, texels(cells, x(key), y(key), z(key), dir, Math.max(least, share * heart(s))));
    }

    /** 0..1: how near a heart a place this many blocks of way from it is, for the web's thickening. */
    static double heart(double s) {
        return s >= 0 ? Math.exp(-s / NEAR) : 0;
    }

    /**
     * The web's texels on the face of the block at {@code bx, by, bz} looking along {@code dir} into the open cell
     * beside it, packed ({@link #u} and the rest); {@code heart} 0..1, how near a heart it is ({@link #heart}).
     */
    static int[] texels(PathMap.Cells cells, int bx, int by, int bz, int dir, double heart) {
        int ax = bx + DX[dir], ay = by + DY[dir], az = bz + DZ[dir];
        int[] o = SwallowBlots.ORIGIN[dir], a = SwallowBlots.AXIS_U[dir], b = SwallowBlots.AXIS_V[dir];
        double ox = bx + o[0], oy = by + o[1], oz = bz + o[2];
        // The overgrowth at the face's corners, shared with the faces round it; between them, bilinear.
        double g00 = growth(ox, oy, oz), g10 = growth(ox + a[0], oy + a[1], oz + a[2]);
        double g01 = growth(ox + b[0], oy + b[1], oz + b[2]);
        double g11 = growth(ox + a[0] + b[0], oy + a[1] + b[1], oz + a[2] + b[2]);
        // The creases, edge by edge (+u, -u, +v, -v): where the cell beside the open one that way is rock. In each, a
        // few cords weave along it, each wandering from one of its faces over the corner onto the other and back: a
        // cord's offset from the corner is worked out at the point on the edge itself, the same for both faces, and
        // the face it lies on is told by its sign (the face of the lower Direction ordinal takes it when positive).
        boolean[] crease = new boolean[4];
        float[] cord = new float[4 * CORDS * 16];
        Arrays.fill(cord, Float.NaN);
        for (int e = 0; e < 4; e++) {
            int[] axis = e < 2 ? a : b, along = e < 2 ? b : a;
            int sign = e % 2 == 0 ? 1 : -1;
            crease[e] = !cells.open(ax + sign * axis[0], ay + sign * axis[1], az + sign * axis[2]);
            if (!crease[e]) {
                continue;
            }
            int other = 0;
            while (DX[other] != -sign * axis[0] || DY[other] != -sign * axis[1] || DZ[other] != -sign * axis[2]) {
                other++;
            }
            int side = dir < other ? 1 : -1;
            double across = e % 2 == 0 ? 1 : 0;
            for (int i = 0; i < 16; i++) {
                double t = (i + 0.5) / 16;
                double qx = ox + axis[0] * across + along[0] * t, qy = oy + axis[1] * across + along[1] * t;
                double qz = oz + axis[2] * across + along[2] * t;
                double g = Math.min(1, bilerp(g00, g10, g01, g11, e < 2 ? across : t, e < 2 ? t : across) + 0.9 * heart);
                for (int k = 0; k < CORDS; k++) {
                    // In stretches with gaps between (more of them where it is overgrown), never one line all along.
                    if (k < 3 ? g > 0.12 + 0.17 * k && noise(qx, qy, qz, CORD_RUN, 40 + k) > 0.25 - 0.35 * g
                            : heart > 0.25 + 0.3 * (k - 3)) {
                        cord[(e * CORDS + k) * 16 + i] = (float) (side * 7 * noise(qx, qy, qz, CORD, 23 + k));
                    }
                }
            }
        }
        double cordWidth = 0.6 + 0.4 * heart;
        int[] out = new int[64];
        int count = 0;
        for (int v = 0; v < 16; v++) {
            for (int u = 0; u < 16; u++) {
                double fu = (u + 0.5) / 16, fv = (v + 0.5) / 16;
                double px = ox + a[0] * fu + b[0] * fv, py = oy + a[1] * fu + b[1] * fv, pz = oz + a[2] * fu + b[2] * fv;
                int tx = (int) Math.floor(px * 16), ty = (int) Math.floor(py * 16), tz = (int) Math.floor(pz * 16);
                double rag = PulseShade.hash(tx, ty, tz, 7);
                int kind = -1, edge = 99;
                for (int e = 0; e < 4; e++) {
                    if (!crease[e]) {
                        continue;
                    }
                    int d = e == 0 ? 15 - u : e == 1 ? u : e == 2 ? 15 - v : v;
                    edge = Math.min(edge, d);
                    for (int k = 0; k < CORDS && d < 6; k++) {
                        float off = cord[(e * CORDS + k) * 16 + (e < 2 ? v : u)];
                        // On this face (or in the corner itself), a texel either way ragged now and then.
                        if (off > -0.5f && Math.abs(d + 0.5 - Math.max(0, off)) < cordWidth
                                + (rag < 0.12 ? -0.5 : rag > 0.88 ? 0.5 : 0)) {
                            kind = CORD_KIND;
                        }
                    }
                }
                double g = Math.min(1, bilerp(g00, g10, g01, g11, fu, fv) + 0.9 * heart);
                double near = edge == 99 ? 0 : Math.exp(-edge / 2.5);
                if (kind < 0) {
                    // Never quite bare: where the web is thin its strands break up into a texel here and there.
                    double w1 = (0.62 + 0.9 * near) * (0.3 + 0.7 * ramp(g, 0.15, 0.55)) + 0.5 * heart;
                    double w2 = g > 0.42 ? (0.55 + 0.6 * near) * ramp(g, 0.42, 0.8) + 0.35 * heart : 0;
                    // A cross strand breaks off a texel short of a strand it meets (away from creases): the two sets
                    // crossing twice closed little rings between them (the owner, 2026-11-22).
                    kind = strand(px, py, pz, a, b, STRANDS, 1, w1, edge > 2) ? STRAND
                            : w2 > 0 && strand(px, py, pz, a, b, CROSS, 2, w2, edge > 2)
                            && (edge <= 2 || !strand(px, py, pz, a, b, STRANDS, 1, w1 + GAP, false)) ? CROSS_STRAND : -1;
                }
                if (kind < 0) {
                    continue;
                }
                double n = PulseShade.hash(tx, ty, tz, 1);
                double q = n + 0.28 * heart - (kind == CORD_KIND ? 0.12 : 0);
                int shade = q < 0.12 ? 0 : q < 0.56 ? 1 : q < 0.93 ? 2 : 3;
                double lag = LAG_MOST * noise(px, py, pz, LAG, 60 + kind);
                if (count == out.length) {
                    out = Arrays.copyOf(out, count * 2);
                }
                out[count++] = pack(u, v, shade, kind, n, lag);
            }
        }
        return Arrays.copyOf(out, count);
    }

    /**
     * Whether the point lies within {@code half} texels of a strand: of the line on the face (along {@code a}, {@code b})
     * where the noise of frequency {@code f} is naught, told by the noise there over how fast it changes across a
     * texel, so a strand is about as wide where the noise is flat (a knot, not a puddle).
     */
    private static boolean strand(double px, double py, double pz, int[] a, int[] b, double f, int salt, double half,
                                  boolean open) {
        double n = noise(px, py, pz, f, salt);
        if (Math.abs(n) >= half * 1.8 * SLOPE * f) {
            return false; // too far off even where the noise changes fastest
        }
        double nu = noise(px + a[0] / 16.0, py + a[1] / 16.0, pz + a[2] / 16.0, f, salt) - n;
        double nv = noise(px + b[0] / 16.0, py + b[1] / 16.0, pz + b[2] / 16.0, f, salt) - n;
        double slope = Math.sqrt(nu * nu + nv * nv);
        // Where the noise is nearly flat its naught line curls shut round a low peak (the owner, 2026-11-22: the
        // breathing lines made closed circles): no strand there, so the line breaks off instead of closing. Not by a
        // crease ({@code open} false), where the strand must run on over it to the next face.
        if (open && slope < FLAT * SLOPE * f) {
            return false;
        }
        return Math.abs(n) < half * Math.max(slope, 0.08 * SLOPE * f);
    }

    /** Gradient noise of frequency {@code f} a block at the point, on axes turned off the grid, {@code salt} its own. */
    private static double noise(double x, double y, double z, double f, int salt) {
        double[] r = TURN;
        return PerlinNoise.noise((r[0] * x + r[1] * y + r[2] * z) * f + salt * 31.7,
                (r[3] * x + r[4] * y + r[5] * z) * f + salt * 17.3, (r[6] * x + r[7] * y + r[8] * z) * f + salt * 9.1);
    }

    /** The rotation by {@code a} about z, then {@code b} about x, then {@code c} about y, row by row. */
    private static double[] turn(double a, double b, double c) {
        double ca = Math.cos(a), sa = Math.sin(a), cb = Math.cos(b), sb = Math.sin(b), cc = Math.cos(c), sc = Math.sin(c);
        double[] z = {ca, -sa, 0, sa, ca, 0, 0, 0, 1}, x = {1, 0, 0, 0, cb, -sb, 0, sb, cb};
        double[] y = {cc, 0, sc, 0, 1, 0, -sc, 0, cc};
        return times(y, times(x, z));
    }

    private static double[] times(double[] p, double[] q) {
        double[] r = new double[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                r[3 * i + j] = p[3 * i] * q[j] + p[3 * i + 1] * q[3 + j] + p[3 * i + 2] * q[6 + j];
            }
        }
        return r;
    }

    /** How overgrown the web is about a point, 0 (bare) to 1, by a slow noise. */
    private static double growth(double x, double y, double z) {
        return ramp(noise(x, y, z, GROWTH, 5), -0.35, 0.45);
    }

    private static double bilerp(double g00, double g10, double g01, double g11, double fu, double fv) {
        return (g00 * (1 - fu) + g10 * fu) * (1 - fv) + (g01 * (1 - fu) + g11 * fu) * fv;
    }

    private static double ramp(double x, double lo, double hi) {
        double t = Math.max(0, Math.min(1, (x - lo) / (hi - lo)));
        return t * t * (3 - 2 * t);
    }

    /**
     * The texels at rest as few rectangles, each shade apart, packed: u0, v0, u1 - 1, v1 - 1 (4 bits each), the shade
     * (2 bits).
     */
    static int[] rects(int[] texels) {
        int[] rows = new int[64], tmp = new int[4 * 256], out = new int[texels.length];
        for (int t : texels) {
            rows[shade(t) * 16 + v(t)] |= 1 << u(t);
        }
        int n = 0;
        for (int s = 0; s < 4; s++) {
            int c = SwallowBlots.rects(rows, s * 16, tmp);
            for (int k = 0; k < c; k++) {
                out[n++] = tmp[4 * k] | tmp[4 * k + 1] << 4 | (tmp[4 * k + 2] - 1) << 8 | (tmp[4 * k + 3] - 1) << 12
                        | s << 16;
            }
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * The open cell's way from each heart of {@code maps} (a null map: none) taken at its floor, so the floor, the
     * walls and the ceiling of a passage light together, and how it changes along x and along z: three floats a heart.
     */
    public static float[] ways(PathMap.Cells cells, List<PathMap> maps, int ax, int ay, int az) {
        int[] f = VeinTrace.floor(cells, ax, ay, az);
        float[] w = new float[3 * maps.size()];
        for (int h = 0; h < maps.size(); h++) {
            PathMap m = maps.get(h);
            double c = m == null ? Double.NaN : m.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5);
            w[3 * h] = (float) c;
            w[3 * h + 1] = (float) slope(c, column(cells, m, f, 1, 0), column(cells, m, f, -1, 0));
            w[3 * h + 2] = (float) slope(c, column(cells, m, f, 0, 1), column(cells, m, f, 0, -1));
        }
        return w;
    }

    /** The way at the floor of the column beside the floor cell {@code f} (one step up at most), or NaN. */
    private static double column(PathMap.Cells cells, PathMap m, int[] f, int dx, int dz) {
        int x = f[0] + dx, z = f[2] + dz;
        if (m == null) {
            return Double.NaN;
        }
        if (cells.open(x, f[1], z)) {
            int[] g = VeinTrace.floor(cells, x, f[1], z);
            return m.at(g[0] + 0.5, g[1] + 0.5, g[2] + 0.5);
        }
        return cells.open(x, f[1] + 1, z) ? m.at(x + 0.5, f[1] + 1.5, z + 0.5) : Double.NaN;
    }

    private static double slope(double c, double plus, double minus) {
        boolean p = !Double.isNaN(plus), m = !Double.isNaN(minus);
        double g = p && m ? (plus - minus) / 2 : p ? plus - c : m ? c - minus : 0;
        return Double.isNaN(g) ? 0 : Math.max(-1.5, Math.min(1.5, g));
    }

    /**
     * The way from heart {@code h} at texel {@code t} of the face (from its {@link Face#ways}, along the slope at the
     * texel's place in the cell), its own lag added.
     */
    public static double way(Face f, int h, int t) {
        float[] w = f.ways;
        int[] o = SwallowBlots.ORIGIN[f.dir], a = SwallowBlots.AXIS_U[f.dir], b = SwallowBlots.AXIS_V[f.dir];
        double fu = (u(t) + 0.5) / 16, fv = (v(t) + 0.5) / 16;
        double dx = o[0] + a[0] * fu + b[0] * fv - DX[f.dir] - 0.5, dz = o[2] + a[2] * fu + b[2] * fv - DZ[f.dir] - 0.5;
        return w[3 * h] + w[3 * h + 1] * dx + w[3 * h + 2] * dz + lag(t);
    }

    /** How bright a heart's beat is this far along the way from it (blocks): all of it at the heart, dimmer out. */
    public static double strength(double s) {
        return FAR_STRENGTH + (1 - FAR_STRENGTH) * Math.exp(-Math.max(0, s) / FALL);
    }

    /**
     * How much of a heart's light is left this far along its way ({@code own}) where another heart that counts is
     * {@code other} blocks of way off (NaN: none): none where the two ways are equal, all of it {@link #BORDER} in.
     */
    static double border(double own, double other) {
        if (Double.isNaN(other)) {
            return 1;
        }
        double x = (other - own) / BORDER;
        return !(x > 0) ? 0 : x >= 1 ? 1 : x * x * (3 - 2 * x);
    }

    /**
     * The light level (0 unlit, else 1..6 as {@link PulseShade#shade} gives) of a texel with its own number {@code n}
     * at {@code t} along a band's tail, the band this strong: a weak band lights fewer texels, in darker shades.
     */
    public static int level(double t, double n, double strength) {
        int level = PulseShade.shade(t, n, strength, false);
        return level > 2 && strength < DIM ? level - 2 : level;
    }

    /** As {@link #level(double, double, double)} for {@code texel}'s own number, which of its pair it takes looked up. */
    public static int level(double t, int texel, double strength) {
        int level = PulseShade.shade(t, n(texel), strength, false, ODD[texel >> 12 & 255]);
        return level > 2 && strength < DIM ? level - 2 : level;
    }

    /** {@link PulseShade#odd} of each of the 256 own numbers a texel can have (costly worked out texel by texel). */
    private static final boolean[] ODD = new boolean[256];

    static {
        for (int k = 0; k < 256; k++) {
            ODD[k] = PulseShade.odd(n(k << 12));
        }
    }
}
