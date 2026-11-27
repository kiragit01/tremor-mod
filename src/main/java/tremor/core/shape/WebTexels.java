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
    public static final double LAG_MOST = 0.7;
    /** The kinds of texel: in a crease's cord, on a strand, on a cross strand. */
    static final int CORD_KIND = 0, STRAND = 1, CROSS_STRAND = 2;
    /** Cords weaving along a crease at most: three where it is overgrown, two more near a heart. */
    private static final int CORDS = 5;
    /**
     * Dev only (autotest {@code probe web-today|web-a|web-b}): how the strands are laid, 0 as published, 1 and 2 the
     * variants for the owner to choose from (the owner, 2026-11-27: «чтобы она выглядела более связной местами... а не
     * имеются красивое начало и конец»; {@link #tipped}, {@link #veins}); the client and the server in one game alike.
     */
    public static volatile int strands;
    /** The variants: a strand is never drawn thinner than this (half, texels): one unbroken line of texels... */
    private static final double THREAD = 0.55;
    /**
     * ...a thinner one goes in runs, at this frequency (a block), as much of its length as its width would cover, and
     * even a wide one keeps only KEEP of it: breaks along every strand, so few run round in a closed ring...
     */
    private static final double RUNS = 0.3, KEEP = 0.85;
    /** ...and each end narrows over this many texels to a tip of one, its last texels the darker shades. */
    private static final double TIP = 4;
    /**
     * Variant B: the strands along the noise's ridges, the cross strands along its troughs, where the noise bends
     * across them by more than this share of how it bends at most (about), full width at twice it...
     */
    private static final double RIDGE = 0.16;
    /** ...not where it bends across by less than this share more than along (a peak's or a pit's top)... */
    private static final double LEAN = 0.4;
    /** ...nor where two texels to either side it lies no farther off by this much (texels; the flank of a cone)... */
    private static final double LINE = 0.4;
    /** ...and as much wider as today's strands as these lines are fewer, so about as many texels are laid. */
    private static final double VEIN = 1.5;
    /** Variant B: near a face's edge (texels) the noise is read in a plane turning toward the face beyond the edge. */
    private static final double BLEND = 6;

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
        int variant = strands;
        double[] lattice = variant == 2 ? lattice(ox, oy, oz, a, b) : null;
        int[] edges = variant == 2 ? edges(cells, bx, by, bz, a, b, crease) : null;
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
                double tip = 1;
                if (kind < 0 && variant > 0) {
                    double w1 = (0.62 + 0.9 * near) * (0.3 + 0.7 * ramp(g, 0.15, 0.55)) + 0.5 * heart;
                    double w2 = g > 0.42 ? (0.55 + 0.6 * near) * ramp(g, 0.42, 0.8) + 0.35 * heart : 0;
                    if (variant == 2) {
                        double[] vein = veins(lattice, edges, u, v, dir, a, b, px, py, pz, VEIN * w1, VEIN * w2);
                        kind = vein == null ? -1 : (int) vein[0];
                        tip = vein == null ? 1 : vein[1];
                    } else {
                        tip = tipped(px, py, pz, STRANDS, 1, w1, a, b, edge > 2);
                        kind = Double.isNaN(tip) ? -1 : STRAND;
                        if (kind < 0 && w2 > 0) {
                            tip = tipped(px, py, pz, CROSS, 2, w2, a, b, edge > 2);
                            // A cross strand narrows to its tip short of a strand it nears, never touching it.
                            tip = Math.min(tip, edge <= 2 ? 1 : beyond(px, py, pz, a, b, STRANDS, 1, w1 + GAP) / TIP);
                            kind = tip > 0 ? CROSS_STRAND : -1;
                        }
                    }
                }
                if (kind < 0 && variant == 0) {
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
                double n = hash(tx, ty, tz, 1);
                double q = n + 0.28 * heart - (kind == CORD_KIND ? 0.12 : 0) - 0.6 * (1 - tip);
                int shade = q < 0.12 ? 0 : q < 0.56 ? 1 : q < 0.93 ? 2 : 3;
                double lag = LAG_MOST * noise(px, py, pz, LAG, 60 + kind);
                if (count == out.length) {
                    out = Arrays.copyOf(out, count * 2);
                }
                out[count++] = pack(u, v, shade, kind, n, lag);
            }
        }
        return variant == 0 ? Arrays.copyOf(out, count) : alone(out, count);
    }

    /**
     * The variants' texels without a strand's texel that has no other round it off the face's rim (where the face
     * beside it may go on with it): never a lone texel here and there.
     */
    private static int[] alone(int[] texels, int count) {
        boolean[] on = new boolean[256];
        for (int i = 0; i < count; i++) {
            on[v(texels[i]) * 16 + u(texels[i])] = true;
        }
        int kept = 0;
        for (int i = 0; i < count; i++) {
            int t = texels[i], u = u(t), v = v(t), next = 0;
            for (int dv = -1; dv <= 1; dv++) {
                for (int du = -1; du <= 1; du++) {
                    int qu = u + du, qv = v + dv;
                    next += (du != 0 || dv != 0) && qu >= 0 && qu < 16 && qv >= 0 && qv < 16 && on[qv * 16 + qu] ? 1 : 0;
                }
            }
            if (next > 0 || (t >> 10 & 3) == CORD_KIND || u == 0 || u == 15 || v == 0 || v == 15) {
                texels[kept++] = t;
            }
        }
        return Arrays.copyOf(texels, kept);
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

    /**
     * Variant A's strand ({@link #strands}): NaN off it, else how far in from its nearest end the point lies, 0 at the
     * tip to 1 at {@link #TIP} texels in or more. Where today's strand would break up into a texel here and there it
     * goes one texel wide in runs, as much of its length as its width would cover, and even a wide one breaks now and
     * then; it ends where a run does and where the noise flattens (off a crease, as today's strand), narrowing to one
     * texel at each end.
     */
    private static double tipped(double px, double py, double pz, double f, int salt, double half, int[] a, int[] b,
                                 boolean open) {
        double n = noise(px, py, pz, f, salt), s0 = SLOPE * f, wide = Math.max(half, THREAD);
        if (Math.abs(n) >= wide * 1.8 * s0) {
            return Double.NaN;
        }
        double au = a[0] / 16.0, av = a[1] / 16.0, aw = a[2] / 16.0, bu = b[0] / 16.0, bv = b[1] / 16.0, bw = b[2] / 16.0;
        double nu = (noise(px + au, py + av, pz + aw, f, salt) - noise(px - au, py - av, pz - aw, f, salt)) / 2;
        double nv = (noise(px + bu, py + bv, pz + bw, f, salt) - noise(px - bu, py - bv, pz - bw, f, salt)) / 2;
        double slope = Math.sqrt(nu * nu + nv * nv);
        double body = run(px, py, pz, half, salt + 50);
        if (open) {
            body = Math.min(body, (slope / s0 - FLAT) / 0.15);
        }
        if (!(body > 0)) {
            return Double.NaN;
        }
        body = Math.min(1, body);
        return Math.abs(n) < (THREAD + (wide - THREAD) * body) * Math.max(slope, 0.08 * s0) ? body : Double.NaN;
    }

    /**
     * How far in from the end of its run a strand {@code half} texels wide is at the point, over {@link #TIP} (none
     * there if not above 0): a thin one keeps as much of its length as its width would cover, a wide one {@link #KEEP}.
     */
    private static double run(double px, double py, double pz, double half, int salt) {
        double share = Math.max(0.03, Math.min(KEEP, half / THREAD)), r = noise(px, py, pz, RUNS, salt);
        return (r - 0.165 * Math.log((1 - share) / share)) / (0.9 * SLOPE * RUNS) / TIP;
    }

    /**
     * Variant B's noise about a face, for {@link #veins}: its slope (x, y, z) and bend (xx, yy, zz, xy, xz, yz), a block
     * and a block squared, at 5 x 5 points from corner to corner, so the faces beside it read the same along an edge.
     */
    private static double[] lattice(double ox, double oy, double oz, int[] a, int[] b) {
        double[] l = new double[25 * 9];
        double h = 1 / 16.0, f = STRANDS;
        for (int j = 0; j <= 4; j++) {
            for (int i = 0; i <= 4; i++) {
                double x = ox + (a[0] * i + b[0] * j) / 4.0, y = oy + (a[1] * i + b[1] * j) / 4.0;
                double z = oz + (a[2] * i + b[2] * j) / 4.0, c = noise(x, y, z, f, 1);
                double xp = noise(x + h, y, z, f, 1), xm = noise(x - h, y, z, f, 1);
                double yp = noise(x, y + h, z, f, 1), ym = noise(x, y - h, z, f, 1);
                double zp = noise(x, y, z + h, f, 1), zm = noise(x, y, z - h, f, 1);
                int k = (j * 5 + i) * 9;
                l[k] = (xp - xm) / (2 * h);
                l[k + 1] = (yp - ym) / (2 * h);
                l[k + 2] = (zp - zm) / (2 * h);
                l[k + 3] = (xp - 2 * c + xm) / (h * h);
                l[k + 4] = (yp - 2 * c + ym) / (h * h);
                l[k + 5] = (zp - 2 * c + zm) / (h * h);
                l[k + 6] = (noise(x + h, y + h, z, f, 1) - xp - yp + 2 * c - xm - ym + noise(x - h, y - h, z, f, 1))
                        / (2 * h * h);
                l[k + 7] = (noise(x + h, y, z + h, f, 1) - xp - zp + 2 * c - xm - zm + noise(x - h, y, z - h, f, 1))
                        / (2 * h * h);
                l[k + 8] = (noise(x, y + h, z + h, f, 1) - yp - zp + 2 * c - ym - zm + noise(x, y - h, z - h, f, 1))
                        / (2 * h * h);
            }
        }
        return l;
    }

    /**
     * Each edge of the face (+u, -u, +v, -v), for {@link #veins}: 1 where it meets rock in a crease, -1 where the face
     * goes round the block's own edge (the block beside it that way is open), 0 where it runs on flat.
     */
    private static int[] edges(PathMap.Cells cells, int bx, int by, int bz, int[] a, int[] b, boolean[] crease) {
        int[] e = new int[4];
        for (int k = 0; k < 4; k++) {
            int[] axis = k < 2 ? a : b;
            int sign = k % 2 == 0 ? 1 : -1;
            e[k] = crease[k] ? 1 : cells.open(bx + sign * axis[0], by + sign * axis[1], bz + sign * axis[2]) ? -1 : 0;
        }
        return e;
    }

    /**
     * Variant B: whether texel {@code u, v} lies on a strand along a ridge of the noise (where it is highest across)
     * or a cross strand along a trough, each where the noise bends across it enough, swelling where it bends most and
     * narrowing to a tip where it bends less; so the strands run into each other and branch as veins do, and end in
     * points. {kind, how far in from its end 0..1}, or null. Read in the face's plane, near an edge in one turning
     * toward the face beyond it, so the two faces read the same line at the edge itself.
     */
    private static double[] veins(double[] l, int[] edges, int u, int v, int dir, int[] a, int[] b, double px, double py,
                                  double pz, double w1, double w2) {
        double[] r = read(l, edges, u + 0.5, v + 0.5, dir, a, b);
        double body = Math.min(Math.min(1, (r[0] - RIDGE) / RIDGE), run(px, py, pz, w1, 51));
        body = Math.min(body, (r[4] - LEAN) / LEAN);
        double wide = Math.max(w1, THREAD);
        if (body > 0 && r[1] < THREAD + (wide - THREAD) * body && line(l, edges, u, v, dir, a, b, r[1], 1, r[5], r[6])) {
            return new double[]{STRAND, body};
        }
        if (w2 <= 0) {
            return null;
        }
        double cross = Math.min(Math.min(1, (r[2] - RIDGE) / RIDGE), run(px, py, pz, w2, 52));
        cross = Math.min(cross, (r[4] - LEAN) / LEAN);
        if (r[0] > RIDGE) { // a cross strand narrows to its tip short of a strand it nears
            cross = Math.min(cross, (r[1] - wide - GAP) / TIP);
        }
        double crossWide = Math.max(w2, THREAD);
        return cross > 0 && r[3] < THREAD + (crossWide - THREAD) * cross
                && line(l, edges, u, v, dir, a, b, r[3], 3, -r[6], r[5]) ? new double[]{CROSS_STRAND, cross} : null;
    }

    /**
     * Whether the line the texel {@code u, v} lies near ({@code off} texels, entry {@code k} of {@link #read}) is a
     * line: two texels to either side across it ({@code du, dv}) it lies farther off by more than a texel. On the
     * flank of a cone of the noise every texel reads as on a ridge, and it would be drawn as a blot.
     */
    private static boolean line(double[] l, int[] edges, int u, int v, int dir, int[] a, int[] b, double off, int k,
                                double du, double dv) {
        double side = 0;
        for (int sign = -1; sign <= 1; sign += 2) {
            double su = Math.max(0, Math.min(16, u + 0.5 + 2 * sign * du)), sv = Math.max(0, Math.min(16, v + 0.5 + 2 * sign * dv));
            side += read(l, edges, su, sv, dir, a, b)[k] / 2;
        }
        return side > off + LINE;
    }

    /**
     * The noise at {@code u, v} on the face (texels), from {@link #lattice}: {how far it bends down across a ridge (over
     * about its most), how far off that ridge's line (texels), the same for a trough, how much more it bends one way
     * than the other (0..1), the ridge's across, u and v}. Read in the face's plane, near an edge in one turning toward
     * the face beyond it, halfway at the edge, so the two faces read the same line there.
     */
    private static double[] read(double[] l, int[] edges, double u, double v, int dir, int[] a, int[] b) {
        double fu = u / 4, fv = v / 4;
        int i = Math.min(3, (int) fu), j = Math.min(3, (int) fv);
        double su = fu - i, sv = fv - j;
        double[] q = new double[9];
        for (int k = 0; k < 9; k++) {
            int c = (j * 5 + i) * 9 + k;
            q[k] = (l[c] * (1 - su) + l[c + 9] * su) * (1 - sv) + (l[c + 45] * (1 - su) + l[c + 54] * su) * sv;
        }
        double[] s = {a[0], a[1], a[2]}, t = {b[0], b[1], b[2]};
        int near = -1;
        double best = BLEND;
        for (int e = 0; e < 4; e++) {
            double d = e == 0 ? 16 - u : e == 1 ? u : e == 2 ? 16 - v : v;
            if (edges[e] != 0 && d < best) {
                best = d;
                near = e;
            }
        }
        if (near >= 0) {
            double turn = Math.PI / 4 * (1 - best / BLEND), cos = Math.cos(turn), sin = Math.sin(turn) * edges[near];
            int[] in = near < 2 ? a : b; // into the face from the edge: -in at the high edge, +in at the low one
            double away = near % 2 == 0 ? -1 : 1;
            double[] w = {away * in[0] * cos + DX[dir] * sin, away * in[1] * cos + DY[dir] * sin,
                    away * in[2] * cos + DZ[dir] * sin};
            if (near < 2) {
                s = w;
            } else {
                t = w;
            }
        }
        double gs = dot(q, s), gt = dot(q, t), ss = bend(q, s, s), tt = bend(q, t, t), st = bend(q, s, t);
        double mid = (ss + tt) / 2, root = Math.sqrt(Math.max(0, (ss - tt) * (ss - tt) / 4 + st * st));
        double low = mid - root, high = mid + root; // the plane's least and most bend
        double eu = Math.abs(st) > 1e-12 ? low - tt : ss <= tt ? 1 : 0, ev = Math.abs(st) > 1e-12 ? st : ss <= tt ? 0 : 1;
        double norm = Math.sqrt(eu * eu + ev * ev);
        eu /= norm;
        ev /= norm;
        double most = Math.pow(2 * Math.PI * STRANDS, 2) * 0.1; // about how far it bends at most, a block squared
        // Across a ridge (bending down most) the slope along that bend is naught: how far off that line (texels).
        return new double[]{-low / most, Math.abs(gs * eu + gt * ev) / Math.max(1e-9, -low) * 16, high / most,
                Math.abs(-gs * ev + gt * eu) / Math.max(1e-9, high) * 16,
                (high - low) / Math.max(1e-9, Math.max(-low, high)), eu, ev};
    }

    private static double dot(double[] q, double[] s) {
        return q[0] * s[0] + q[1] * s[1] + q[2] * s[2];
    }

    /** The bend of the noise {@code q} (as {@link #lattice} keeps it) along {@code s} and {@code t}. */
    private static double bend(double[] q, double[] s, double[] t) {
        return q[3] * s[0] * t[0] + q[4] * s[1] * t[1] + q[5] * s[2] * t[2] + q[6] * (s[0] * t[1] + s[1] * t[0])
                + q[7] * (s[0] * t[2] + s[2] * t[0]) + q[8] * (s[1] * t[2] + s[2] * t[1]);
    }

    /** How many texels farther than {@code half} the point lies from the strand of frequency {@code f} (less: nearer). */
    private static double beyond(double px, double py, double pz, int[] a, int[] b, double f, int salt, double half) {
        double n = noise(px, py, pz, f, salt);
        double nu = noise(px + a[0] / 16.0, py + a[1] / 16.0, pz + a[2] / 16.0, f, salt) - n;
        double nv = noise(px + b[0] / 16.0, py + b[1] / 16.0, pz + b[2] / 16.0, f, salt) - n;
        return Math.abs(n) / Math.max(Math.sqrt(nu * nu + nv * nv), 0.08 * SLOPE * f) - half;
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
