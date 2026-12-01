package tremor.core.shape;

import tremor.core.noise.PerlinNoise;
import tremor.core.path.PathMap;

import java.util.Arrays;
import java.util.List;

/**
 * The creature's web on the faces of rock, texel by texel, on each face's 16-texel grid as {@link SwallowBlots} lays it
 * (the hollow's {@code tremor.client.hollow.VeinWeb} and a lair's {@code tremor.client.lair.VeinMesh} draw it). It is
 * laid by noise in the world's own coordinates, so a strand runs on unbroken from face to face and round every crease:
 * ragged cords in the creases (where a floor meets a wall, a wall the ceiling, two walls), two sets of thinner strands
 * over the faces crossing each other, thickest where they leave a crease; overgrown stretches and nearly bare ones by a
 * slow noise; denser within about 2 {@link #NEAR} blocks of way from a heart, in every way round it. Nothing in it
 * follows a way or leads anywhere. Plain Java: the server lays it too, under a player's feet in a lair
 * ({@code tremor.core.lair.LairWeb}).
 */
public final class WebTexels {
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
    /**
     * No strand where the noise changes slower than this share of {@link #SLOPE}: there its line would close in a ring;
     * where the strands lie closer together ({@code dense} over 1) the second, or they closed small rings all over.
     */
    private static final double FLAT = 0.25, FLAT_DENSE = 0.45;
    /** How far short of a strand a cross strand breaks off (texels). */
    private static final double GAP = 1.5;
    /**
     * The noise's axes, turned off the world's grid: the faces lie on the grid, and on them the unturned noise drew
     * ruled lines along it.
     */
    private static final double[] TURN = turn(0.83, 0.61, 0.47);
    /** How far a strand's light runs ahead of or behind the others' (blocks, either way): nerves, not marquee lights. */
    public static final double LAG_MOST = 0.7;
    /** The kinds of texel: in a crease's cord, on a strand, on a cross strand. */
    static final int CORD_KIND = 0, STRAND = 1, CROSS_STRAND = 2;
    /** Cords weaving along a crease at most: three where it is overgrown, two more near a heart. */
    private static final int CORDS = 5;

    private WebTexels() {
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
     * The web's texels on the face of the block at {@code bx, by, bz} looking along {@code dir}, as near a heart as its
     * open cell's floor is by way on {@code maps}: a heart thickening it by {@code share} of what it does in the hollow
     * (never more than by its own place in the hollow), and at least as much as {@code least} of a heart's own place does, however far from one.
     */
    public static int[] texels(PathMap.Cells cells, int bx, int by, int bz, int dir, List<PathMap> maps, double share,
                               double least) {
        int[] f = floor(cells, bx + DX[dir], by + DY[dir], bz + DZ[dir]);
        double s = Double.NaN;
        for (PathMap m : maps) {
            double d = m == null ? Double.NaN : m.at(f[0] + 0.5, f[1] + 0.5, f[2] + 0.5);
            if (!Double.isNaN(d) && !(d >= s)) {
                s = d;
            }
        }
        return texels(cells, bx, by, bz, dir, Math.max(least, Math.min(1, share * heart(s))));
    }

    /** 0..1: how near a heart a place this many blocks of way from it is, for the web's thickening. */
    public static double heart(double s) {
        return s >= 0 ? Math.exp(-s / NEAR) : 0;
    }

    /** The open cell over the floor under the open cell {@code x, y, z} (at most 4 down; else the cell itself). */
    public static int[] floor(PathMap.Cells cells, int x, int y, int z) {
        int f = y;
        for (int i = 0; i < 4 && cells.open(x, f - 1, z); i++) {
            f--;
        }
        return cells.open(x, f - 1, z) ? new int[]{x, y, z} : new int[]{x, f, z};
    }

    /**
     * The web's texels on the face of the block at {@code bx, by, bz} looking along {@code dir} into the open cell
     * beside it, packed ({@link #u} and the rest); {@code heart} 0..1, how near a heart it is ({@link #heart}).
     */
    public static int[] texels(PathMap.Cells cells, int bx, int by, int bz, int dir, double heart) {
        return texels(cells, bx, by, bz, dir, heart, 1);
    }

    /**
     * As above, its strands {@code dense} times as close together: the vine set down as a carpet (a block of it carries
     * a web of its own, where the lair's is laid for whole caves; {@code tremor.client.lair.VineCarpets}).
     */
    public static int[] texels(PathMap.Cells cells, int bx, int by, int bz, int dir, double heart, double dense) {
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
        double cordWidth = 0.6 + 0.4 * heart, flat = dense > 1 ? FLAT_DENSE : FLAT;
        int[] out = new int[64];
        int count = 0;
        for (int v = 0; v < 16; v++) {
            for (int u = 0; u < 16; u++) {
                double fu = (u + 0.5) / 16, fv = (v + 0.5) / 16;
                double px = ox + a[0] * fu + b[0] * fv, py = oy + a[1] * fu + b[1] * fv, pz = oz + a[2] * fu + b[2] * fv;
                int tx = (int) Math.floor(px * 16), ty = (int) Math.floor(py * 16), tz = (int) Math.floor(pz * 16);
                double rag = hash(tx, ty, tz, 7);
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
                    kind = strand(px, py, pz, a, b, STRANDS * dense, 1, w1, edge > 2, flat) ? STRAND
                            : w2 > 0 && strand(px, py, pz, a, b, CROSS * dense, 2, w2, edge > 2, flat)
                            && (edge <= 2 || !strand(px, py, pz, a, b, STRANDS * dense, 1, w1 + GAP, false, flat))
                            ? CROSS_STRAND : -1;
                }
                if (kind < 0) {
                    continue;
                }
                double n = hash(tx, ty, tz, 1);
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
                                  boolean open, double flat) {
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
        if (open && slope < flat * SLOPE * f) {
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

    /** A texel's own number, 0..1, by its place on the world's texel grid and a salt. */
    public static double hash(int x, int y, int z, int salt) {
        int h = x * 0x27d4eb2d ^ y * 0x165667b1 ^ z * 0x9e3779b1 ^ salt * 0x85ebca6b;
        h ^= h >>> 15;
        h *= 0x2c1b3c6d;
        h ^= h >>> 12;
        h *= 0x297a2d39;
        h ^= h >>> 15;
        return (h >>> 8) / (double) (1 << 24);
    }
}
