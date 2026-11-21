package tremor.client.lair;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import tremor.core.lair.Knot;
import tremor.core.lair.LairShape;
import tremor.core.math.SeedMix;
import tremor.core.shape.SwallowBlots;

/**
 * A knot of the creature's web where a lair's sleeper lies ({@link Knot}: on the floor, a wall or the roof; the owner,
 * 2026-11-21: lower than the old swelling, as if plugged into the common web, and anywhere the web runs): a low swelling
 * of the web's flesh on the rock, its lumps half sunk into it over a low dome, and strands of the web running into it
 * from several sides, each its own way, thick where it comes in and rising into it as cords, thinning out into the web
 * farther off, here and there forking; over the rock as the web is, round every corner and edge (up a step, off a wall
 * onto the floor). With how far along its strand each texel lies from the strand's outer end, by which the painter
 * ({@link LairKnots}) runs each beat of the heart in along the strands into the knot. Worked out once a knot from the
 * lair's shape, as on every client (its seed and the sleeper's number), in the lair's own blocks (from its mouth). Its
 * frame: across along the face's v axis ({@link #B}), out along its normal ({@link #N}), along its u axis ({@link #A}).
 * Plain Java.
 */
public final class KnotMesh {
    /** The kinds of lump: the knot's middle, its body round the middle, a cord where a strand comes in. */
    public static final int CORE = 0, BODY = 1, CORD = 2;
    /** Nothing of a strand is laid this near the middle (a share of the knot's radius): its body lies over it there. */
    private static final double HIDDEN = 0.72;
    /** The knot's middle stands this high off its rock at rest (blocks): low, the dome falling away to its rim. */
    private static final double HIGH = 0.46;
    /** Texels are laid this far apart along a strand (blocks): half a texel, so a strand never breaks on a bend. */
    private static final double STEP = 1 / 32.0;

    /**
     * A lump of the knot: where its middle is on the knot's face (blocks across and along from the knot's middle), the
     * rock under it (levels out from the knot's face: a step), its sizes across, along and out, how far its top stands
     * off that rock at rest (its foot is always in it), its turn and lean, the strand it lies on (-1: none), its bearing
     * from the knot's middle and its own share of the breath.
     */
    public static final class Lump {
        public final int kind, strand;
        public final double x, z, floor, w, l, h, top, bearing, phase;
        public final float yaw, tilt;

        Lump(int kind, int strand, double x, double z, double floor, double w, double l, double h, double top,
             float yaw, float tilt, double phase) {
            this.kind = kind;
            this.strand = strand;
            this.x = x;
            this.z = z;
            this.floor = floor;
            this.w = w;
            this.l = l;
            this.h = h;
            this.top = top;
            this.yaw = yaw;
            this.tilt = tilt;
            this.bearing = Math.atan2(z, x);
            this.phase = phase;
        }
    }

    /**
     * A strand into the knot (or a twig forking off one): how long it is from its first texel to its outer end
     * (blocks), and the web's way from the heart at that outer end once it is known (NaN: not yet, or no web there): a
     * beat's light comes to its outer end with the web's and runs in along it, reaching its first texel at
     * {@link #arrives}.
     */
    public static final class Strand {
        public final boolean twig;
        public final double length;
        /** The block its outer end lies on (the lair's). */
        final int ex, ey, ez;
        public double base = Double.NaN;

        Strand(boolean twig, double length, int ex, int ey, int ez) {
            this.twig = twig;
            this.length = length;
            this.ex = ex;
            this.ey = ey;
            this.ez = ez;
        }

        /** The way from the heart (blocks) by which a beat's light comes in along it to the knot. */
        public double arrives() {
            return base + length;
        }
    }

    /** A face of a block with strands on it. */
    public static final class Face {
        /** The block (the lair's) and which of its faces (0 down, 1 up, 2 north, 3 south, 4 west, 5 east). */
        public final int x, y, z, side;
        /** The texels, packed: u, v (4 bits each) on the face's grid as {@link SwallowBlots} lays it, shade (2), number (8). */
        public final int[] texels;
        /** How far each texel lies from its strand's outer end along it (blocks), and whose it is. */
        public final float[] inward;
        public final byte[] strand;
        /** The texels at rest as few rectangles, {u0, v0, u1, v1} each: the bright ones and the dark ones. */
        public final int[] middle, rim;
        /** The painter's: the light on it, the frame it was last looked at, whether its block is there and open. */
        public int light, looked = -100000;
        public boolean shown;

        Face(int x, int y, int z, int side, int[] texels, float[] inward, byte[] strand) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            this.texels = texels;
            this.inward = inward;
            this.strand = strand;
            middle = rects(texels, true);
            rim = rects(texels, false);
        }
    }

    /** Where it lies. */
    public final Knot knot;
    /** Its frame: across (the face's v axis), out (the face's normal) and along (its u axis), each {x, y, z}. */
    public final int[] B, N, A;
    /** How far its body reaches from its middle (blocks), and the farthest of its strands. */
    public final double radius, reach;
    public final List<Lump> lumps = new ArrayList<>();
    /** Its strands, each strand's twigs after it. */
    public final List<Strand> strands = new ArrayList<>();
    public final List<Face> faces = new ArrayList<>();
    /** Whether the strands' bases have been looked up in the web. */
    public boolean arcs;

    private final LairShape shape;
    private final Random random;
    private final Map<Long, Grid> grids = new HashMap<>();
    private double far;

    /** The texels laid on one face while the strands are worked out. */
    private static final class Grid {
        final int x, y, z, side;
        final int[] shade = new int[256];
        final float[] inward = new float[256];
        final byte[] strand = new byte[256];

        Grid(int x, int y, int z, int side) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.side = side;
            java.util.Arrays.fill(shade, -1);
        }
    }

    private KnotMesh(LairShape shape, int index, long seed) {
        this.shape = shape;
        knot = Knot.of(shape, seed, index);
        A = SwallowBlots.AXIS_U[knot.side];
        B = SwallowBlots.AXIS_V[knot.side];
        N = new int[]{Knot.DX[knot.side], Knot.DY[knot.side], Knot.DZ[knot.side]};
        random = new Random(SeedMix.of(seed ^ 0x4B4E4F54L, index));
        radius = 1.15 + 0.3 * random.nextDouble();
        lay();
        reach = far;
    }

    /** The knot of sleeper {@code index} of {@code shape} (the lair of seed {@code seed}). */
    public static KnotMesh build(LairShape shape, int index, long seed) {
        KnotMesh knot = new KnotMesh(shape, index, seed);
        for (Grid g : knot.grids.values()) {
            int n = 0;
            for (int c = 0; c < 256; c++) {
                n += g.shade[c] >= 0 ? 1 : 0;
            }
            int[] texels = new int[n];
            float[] inward = new float[n];
            byte[] strand = new byte[n];
            n = 0;
            for (int c = 0; c < 256; c++) {
                if (g.shade[c] >= 0) {
                    int u = c & 15, v = c >> 4;
                    texels[n] = u | v << 4 | g.shade[c] << 8 | number(g.x, g.y, g.z, g.side, c) << 12;
                    inward[n] = g.inward[c];
                    strand[n++] = g.strand[c];
                }
            }
            knot.faces.add(new Face(g.x, g.y, g.z, g.side, texels, inward, strand));
        }
        knot.grids.clear();
        return knot;
    }

    /** The point {@code x} across, {@code h} out and {@code z} along from the knot's middle (the lair's blocks). */
    public double[] point(double x, double h, double z) {
        return new double[]{knot.mx + B[0] * x + N[0] * h + A[0] * z, knot.my + B[1] * x + N[1] * h + A[1] * z,
                knot.mz + B[2] * x + N[2] * h + A[2] * z};
    }

    // ---- a texel, packed ----

    public static int u(int t) {
        return t & 15;
    }

    public static int v(int t) {
        return t >> 4 & 15;
    }

    public static int shade(int t) {
        return t >> 8 & 3;
    }

    /** The texel's own number, 0..1: which of them a weak beat lights, which go first as the knot sinks away. */
    public static float n(int t) {
        return ((t >> 12 & 255) + 0.5f) / 256;
    }

    private static int number(int x, int y, int z, int side, int cell) {
        return (int) (SeedMix.of(((long) x * 31 + y) * 31 + z, side * 256L + cell) >>> 56);
    }

    // ---- the knot ----

    /**
     * The strands, each rising off the rock into the knot as a cord or two where it comes in; the knot's body over a
     * low dome, its lumps big in the middle and smaller to the rim, each leaning out, the outer ones each on the strand
     * that comes in nearest.
     */
    private void lay() {
        int n = 3 + random.nextInt(4);
        double turn = random.nextDouble() * 2 * Math.PI;
        List<double[]> entries = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            // Each comes in its own way: not from the middle straight out, a few of them short stubs.
            double bearing = turn + 2 * Math.PI * (i + 0.45 * (random.nextDouble() - 0.5)) / n;
            double from = bearing + (random.nextDouble() - 0.5) * 0.9, r0 = 0.3 + 0.3 * random.nextDouble();
            int k = strands.size();
            double[] path = strand(false, point(r0 * Math.cos(from), 0, r0 * Math.sin(from)), knot.side,
                    direction(bearing + (random.nextDouble() - 0.5) * 0.8),
                    random.nextDouble() < 0.25 ? 1.2 + 0.8 * random.nextDouble() : 2.4 + 2.4 * random.nextDouble());
            if (path == null) {
                continue; // no rock that way
            }
            double[] e = local(path, point(path, radius * 0.8));
            entries.add(new double[]{Math.atan2(e[1], e[0]), k});
            for (int c = 0; c < (random.nextDouble() < 0.5 ? 2 : 1); c++) {
                int p = point(path, radius * (c == 0 ? 0.95 + 0.1 * random.nextDouble() : 0.76 + 0.08 * random.nextDouble()));
                double[] at = local(path, p), prev = local(path, Math.max(0, p - 4));
                double heading = Math.atan2(at[1] - prev[1], at[0] - prev[0]);
                double top = c == 0 ? 0.1 + 0.05 * random.nextDouble() : 0.17 + 0.06 * random.nextDouble();
                add(new Lump(CORD, k, at[0], at[1], 0, 0.2 + 0.08 * random.nextDouble(), 0.42 + 0.16 * random.nextDouble(),
                        top + 0.1 + 0.04 * random.nextDouble(), top,
                        (float) (Math.PI / 2 - heading + (random.nextDouble() - 0.5) * 0.3),
                        (float) -(0.2 + 0.15 * random.nextDouble()), random.nextDouble()));
            }
        }
        int count = 10 + random.nextInt(4);
        double spin = random.nextDouble() * 2 * Math.PI;
        for (int i = 0; i < count; i++) {
            double share = Math.sqrt((i + 0.3 + 0.4 * random.nextDouble()) / count), r = radius * 0.86 * share;
            double a = spin + i * 2.39996 + (random.nextDouble() - 0.5) * 0.5;
            double dome = Math.pow(1 - 0.85 * share * share, 0.8);
            double w = 0.42 + 0.42 * (1 - share) + 0.14 * random.nextDouble();
            double top = HIGH * dome * (0.85 + 0.25 * random.nextDouble());
            int strand = -1;
            double best = r > 0.42 * radius ? 1.2 : 0;
            for (double[] e : entries) {
                double off = Math.abs(Math.IEEEremainder(a - e[0], 2 * Math.PI));
                if (off < best) {
                    best = off;
                    strand = (int) e[1];
                }
            }
            add(new Lump(r < 0.42 * radius ? CORE : BODY, strand, r * Math.cos(a), r * Math.sin(a), 0, w,
                    w * (0.75 + 0.5 * random.nextDouble()), top + 0.12 + 0.08 * random.nextDouble(), top,
                    (float) (Math.PI / 2 - a + (random.nextDouble() - 0.5) * 0.9),
                    (float) (0.08 + 0.4 * share * (0.6 + 0.6 * random.nextDouble())), random.nextDouble()));
        }
    }

    /** The knot's own direction at {@code bearing} on its face: across at 0, along at a quarter turn. */
    private double[] direction(double bearing) {
        double c = Math.cos(bearing), s = Math.sin(bearing);
        return new double[]{B[0] * c + A[0] * s, B[1] * c + A[1] * s, B[2] * c + A[2] * s};
    }

    /** Point {@code p} of {@code path} on the knot's own face: {across, along} from its middle. */
    private double[] local(double[] path, int p) {
        double dx = path[3 * p] - knot.mx, dy = path[3 * p + 1] - knot.my, dz = path[3 * p + 2] - knot.mz;
        return new double[]{dx * B[0] + dy * B[1] + dz * B[2], dx * A[0] + dy * A[1] + dz * A[2]};
    }

    /** The first point of {@code path} {@code r} blocks or more from the knot's middle (its last if none). */
    private int point(double[] path, double r) {
        int p = 0;
        while (p < path.length / 3 - 1 && Math.sqrt(sq(path[3 * p] - knot.mx) + sq(path[3 * p + 1] - knot.my)
                + sq(path[3 * p + 2] - knot.mz)) < r) {
            p++;
        }
        return p;
    }

    private static double sq(double d) {
        return d * d;
    }

    /**
     * A lump, on the rock under it: where that rock is not one level all under it (a step's edge, a hollow, a corner),
     * it is pulled in toward the middle, and left out if it still is (nothing of it standing over a drop).
     */
    private void add(Lump lump) {
        double reach = 0.4 * Math.max(lump.w, lump.l);
        for (double in = 1; in > 0.35; in -= 0.3) {
            double lx = lump.x * in, lz = lump.z * in;
            int level = Integer.MIN_VALUE;
            boolean even = true;
            for (int c = 0; c < 5 && even; c++) {
                int l = level(lx + (c == 1 ? reach : c == 2 ? -reach : 0), lz + (c == 3 ? reach : c == 4 ? -reach : 0));
                even = l != Integer.MIN_VALUE && (c == 0 || l == level);
                level = l;
            }
            if (even) {
                lumps.add(new Lump(lump.kind, lump.strand, lx, lz, level, lump.w, lump.l, lump.h, lump.top, lump.yaw,
                        lump.tilt, lump.phase));
                return;
            }
        }
    }

    /**
     * The level of the rock under {@code (x, z)} on the knot's face: 0 its own face's, one out (a step up off a floor),
     * one in (a step down); MIN_VALUE if none of these is rock open to the air.
     */
    private int level(double x, double z) {
        for (int k : new int[]{0, 1, -1}) {
            double[] p = point(x, k, z);
            int bx = (int) Math.floor(p[0] - N[0] * 0.5), by = (int) Math.floor(p[1] - N[1] * 0.5);
            int bz = (int) Math.floor(p[2] - N[2] * 0.5);
            if (solid(bx, by, bz) && !solid(bx + N[0], by + N[1], bz + N[2])) {
                return k;
            }
        }
        return Integer.MIN_VALUE;
    }

    // ---- the strands ----

    /**
     * A strand from point {@code p} on a face {@code side} of the rock, heading along {@code d} (on that face), for up
     * to {@code length} blocks (a twig forking off one: {@code twig}): over the rock as the web is, on over the next
     * block, up the face before it at a hollow corner, round the block's own edge at an outer one, wandering as it goes;
     * its texels laid, its forks grown. Returns its path {x, y, z} a point every {@link #STEP}, or null if it could not
     * start.
     */
    private double[] strand(boolean twig, double[] p, int side, double[] d, double length) {
        int bx = (int) Math.floor(p[0] - Knot.DX[side] * 0.5), by = (int) Math.floor(p[1] - Knot.DY[side] * 0.5);
        int bz = (int) Math.floor(p[2] - Knot.DZ[side] * 0.5);
        int k = strands.size();
        if (!solid(bx, by, bz) || solid(bx + Knot.DX[side], by + Knot.DY[side], bz + Knot.DZ[side]) || k > 126) {
            return null;
        }
        strands.add(null); // its place, for its twigs to come after it
        double px = p[0], py = p[1], pz = p[2], dx = d[0], dy = d[1], dz = d[2];
        double curl = (random.nextDouble() - 0.5) * 0.04, thick = twig ? 1 : 0.7 + 0.6 * random.nextDouble();
        double[] path = new double[3 * ((int) (length / STEP) + 2)];
        int points = 0;
        List<double[]> forks = new ArrayList<>();
        double nextFork = twig ? Double.MAX_VALUE : radius + 0.2 + random.nextDouble() * 1.2;
        double rag = 0, t = 0;
        for (; t < length; t += STEP) {
            int nx = Knot.DX[side], ny = Knot.DY[side], nz = Knot.DZ[side];
            // It wanders as the web's strands do, its bend drifting; on the knot's own face pulled back once it strays
            // far from where it set out, off that face straightening as it goes.
            curl = Math.max(-0.05, Math.min(0.05, curl + (random.nextDouble() - 0.5) * 0.02));
            if (side == knot.side) {
                double c = dx * d[0] + dy * d[1] + dz * d[2];
                double s = (ny * dz - nz * dy) * d[0] + (nz * dx - nx * dz) * d[1] + (nx * dy - ny * dx) * d[2];
                double off = Math.atan2(-s, c);
                if (Math.abs(off) > (twig ? 1.5 : 1.2)) {
                    curl -= Math.signum(off) * 0.004;
                }
            } else {
                curl *= 0.97;
            }
            // Turned about the face's normal by its bend.
            double qx = ny * dz - nz * dy, qy = nz * dx - nx * dz, qz = nx * dy - ny * dx;
            double cc = Math.cos(curl), ss = Math.sin(curl);
            dx = dx * cc + qx * ss;
            dy = dy * cc + qy * ss;
            dz = dz * cc + qz * ss;
            double fx = px + dx * STEP, fy = py + dy * STEP, fz = pz + dz * STEP;
            int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
            double u = (fx - bx - o[0]) * a[0] + (fy - by - o[1]) * a[1] + (fz - bz - o[2]) * a[2];
            double v = (fx - bx - o[0]) * b[0] + (fy - by - o[1]) * b[1] + (fz - bz - o[2]) * b[2];
            if (u < 0 || u >= 1 || v < 0 || v >= 1) {
                // Off the face over one of its edges: onto the next face of the rock there.
                boolean byU = Math.max(-u, u - 1) >= Math.max(-v, v - 1);
                int sign = byU ? (u < 0 ? -1 : 1) : (v < 0 ? -1 : 1);
                int[] axis = byU ? a : b;
                int ex = sign * axis[0], ey = sign * axis[1], ez = sign * axis[2];
                double de = dx * ex + dy * ey + dz * ez;
                if (solid(bx + nx + ex, by + ny + ey, bz + nz + ez)) {
                    bx += nx + ex; // a hollow corner: up the face before it
                    by += ny + ey;
                    bz += nz + ez;
                    side = side(-ex, -ey, -ez);
                    dx += de * (nx - ex);
                    dy += de * (ny - ey);
                    dz += de * (nz - ez);
                } else if (solid(bx + ex, by + ey, bz + ez)) {
                    bx += ex; // on over the next block
                    by += ey;
                    bz += ez;
                } else {
                    side = side(ex, ey, ez); // round the block's own edge
                    dx -= de * (ex + nx);
                    dy -= de * (ey + ny);
                    dz -= de * (ez + nz);
                }
                double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (len < 1e-6) {
                    break;
                }
                dx /= len;
                dy /= len;
                dz /= len;
                double[] on = onto(fx, fy, fz, bx, by, bz, side);
                fx = on[0];
                fy = on[1];
                fz = on[2];
            }
            px = fx;
            py = fy;
            pz = fz;
            path[3 * points] = px;
            path[3 * points + 1] = py;
            path[3 * points + 2] = pz;
            points++;
            if ((int) (t / STEP) % 6 == 0) {
                rag = (random.nextDouble() - 0.5) * 0.9; // ragged: wider and narrower in short runs
            }
            across(px, py, pz, dx, dy, dz, bx, by, bz, side, thick * width(twig, t, length) + rag, t, length, k);
            if (t >= nextFork) {
                forks.add(new double[]{px, py, pz, dx, dy, dz, side});
                nextFork = random.nextDouble() < 0.5 ? t + 0.8 + random.nextDouble() * 1.4 : Double.MAX_VALUE;
            }
        }
        if (points == 0) {
            strands.remove(k);
            return null;
        }
        strands.set(k, new Strand(twig, t, bx, by, bz));
        far = Math.max(far, Math.sqrt(sq(px - knot.mx) + sq(py - knot.my) + sq(pz - knot.mz)) + 0.5);
        for (double[] f : forks) {
            int fs = (int) f[6];
            double turn = (random.nextBoolean() ? 1 : -1) * (0.45 + 0.5 * random.nextDouble());
            double cx = Knot.DY[fs] * f[5] - Knot.DZ[fs] * f[4], cy = Knot.DZ[fs] * f[3] - Knot.DX[fs] * f[5];
            double cz = Knot.DX[fs] * f[4] - Knot.DY[fs] * f[3];
            strand(true, new double[]{f[0], f[1], f[2]}, fs, new double[]{f[3] * Math.cos(turn) + cx * Math.sin(turn),
                    f[4] * Math.cos(turn) + cy * Math.sin(turn), f[5] * Math.cos(turn) + cz * Math.sin(turn)},
                    0.6 + 1.3 * random.nextDouble());
        }
        // The texels of its strand lie this far in from where its light comes in.
        for (Grid g : grids.values()) {
            for (int c = 0; c < 256; c++) {
                if (g.shade[c] >= 0 && g.strand[c] == k) {
                    g.inward[c] = (float) (t - g.inward[c]);
                }
            }
        }
        return java.util.Arrays.copyOf(path, 3 * points);
    }

    /** A point brought onto face {@code side} of block {@code (bx, by, bz)}, just inside its edges. */
    private static double[] onto(double fx, double fy, double fz, int bx, int by, int bz, int side) {
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        double u = (fx - bx - o[0]) * a[0] + (fy - by - o[1]) * a[1] + (fz - bz - o[2]) * a[2];
        double v = (fx - bx - o[0]) * b[0] + (fy - by - o[1]) * b[1] + (fz - bz - o[2]) * b[2];
        u = Math.max(1e-3, Math.min(1 - 1e-3, u));
        v = Math.max(1e-3, Math.min(1 - 1e-3, v));
        return new double[]{bx + o[0] + a[0] * u + b[0] * v, by + o[1] + a[1] * u + b[1] * v, bz + o[2] + a[2] * u + b[2] * v};
    }

    private boolean solid(int x, int y, int z) {
        return !shape.air(x, y, z);
    }

    /** The side (Direction ordinal) that looks along (dx, dy, dz). */
    private static int side(int dx, int dy, int dz) {
        int k = 0;
        while (Knot.DX[k] != dx || Knot.DY[k] != dy || Knot.DZ[k] != dz) {
            k++;
        }
        return k;
    }

    /** How wide a strand is {@code t} blocks along (texels): thick where it comes into the knot, one far off. */
    private double width(boolean twig, double t, double length) {
        if (twig) {
            return 1.6 - 0.8 * Math.min(1, t / length);
        }
        double in = 0.75 * radius; // from a little under the body's rim (it starts under the body)
        if (t < in) {
            return 2.6;
        }
        double out = Math.max(0, 1 - (t - in) / Math.max(0.5, 0.7 * length - in));
        return 1 + 1.6 * Math.pow(out, 1.3);
    }

    /**
     * The texels across a strand at {@code (px, py, pz)} on its face: the middle ones bright, the edges dark (those off
     * the face left out); in the last half block of its length fewer and fewer, the dark ones first, so it breaks up
     * into the web and never ends square; none under the knot's body.
     */
    private void across(double px, double py, double pz, double dx, double dy, double dz, int bx, int by, int bz,
                        int side, double width, double t, double length, int k) {
        int nx = Knot.DX[side], ny = Knot.DY[side], nz = Knot.DZ[side];
        double qx = ny * dz - nz * dy, qy = nz * dx - nx * dz, qz = nx * dy - ny * dx, half = Math.max(0.5, width / 2);
        double fade = Math.min(1, (length - t) / 0.55);
        int[] o = SwallowBlots.ORIGIN[side], a = SwallowBlots.AXIS_U[side], b = SwallowBlots.AXIS_V[side];
        for (double off = -half; off <= half + 1e-9; off += 0.5) {
            double wx = px + qx * off / 16, wy = py + qy * off / 16, wz = pz + qz * off / 16;
            if (Math.sqrt(sq(wx - knot.mx) + sq(wy - knot.my) + sq(wz - knot.mz)) < HIDDEN * radius) {
                continue; // under the knot's body
            }
            int u = (int) Math.floor(16 * ((wx - bx - o[0]) * a[0] + (wy - by - o[1]) * a[1] + (wz - bz - o[2]) * a[2]));
            int v = (int) Math.floor(16 * ((wx - bx - o[0]) * b[0] + (wy - by - o[1]) * b[1] + (wz - bz - o[2]) * b[2]));
            if (u < 0 || u > 15 || v < 0 || v > 15) {
                continue; // off this face
            }
            double hash = unit((long) Math.floor(wx * 16), (long) Math.floor(wy * 16) * 7 + side, (long) Math.floor(wz * 16));
            boolean bright = Math.abs(off) < 0.75;
            if (fade < 1 && hash > fade * (bright ? 1.3 : 0.8)) {
                continue;
            }
            mark(bx, by, bz, side, u, v, bright ? (hash < 0.3 ? 3 : 2) : (hash < 0.35 ? 0 : 1), t, k);
        }
    }

    /**
     * A texel on face {@code side} of block {@code (bx, by, bz)} at {@code (u, v)}: {@code t} blocks along strand
     * {@code k} (made the way in from its outer end once the strand is laid). Laid twice, it keeps the brighter shade
     * and its first strand's nearest place.
     */
    private void mark(int bx, int by, int bz, int side, int u, int v, int shade, double t, int k) {
        Grid g = grids.computeIfAbsent(((long) bx * 4096 + by) * 4096 * 8 + (long) bz * 8 + side,
                key -> new Grid(bx, by, bz, side));
        int c = v * 16 + u;
        if (g.shade[c] < 0 || g.strand[c] == k && t < g.inward[c]) {
            g.inward[c] = (float) t;
            g.strand[c] = (byte) k;
        }
        g.shade[c] = Math.max(g.shade[c], shade);
    }

    private static double unit(long a, long b, long c) {
        return (SeedMix.of((a * 73856093L) ^ (b * 19349663L), c * 83492791L) >>> 11) * 0x1.0p-53;
    }

    // ---- the light ----

    /**
     * The strands' bases looked up in the web: the least way from the heart of the web's texels on the rock round each
     * strand's outer end (none within a couple of blocks: that strand takes no light).
     */
    public void arcs(VeinMesh mesh) {
        for (Strand s : strands) {
            double best = Double.NaN;
            for (int r = 0; r <= 2 && Double.isNaN(best); r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dy = -r; dy <= r; dy++) {
                        for (int dz = -r; dz <= r; dz++) {
                            for (int side = 0; side < 6; side++) {
                                VeinMesh.Face f = mesh.at(s.ex + dx, s.ey + dy, s.ez + dz, side);
                                if (f != null && !(f.least >= best)) {
                                    best = f.least;
                                }
                            }
                        }
                    }
                }
            }
            s.base = best;
        }
        arcs = true;
    }

    private static int[] rects(int[] texels, boolean bright) {
        int[] rows = new int[16], out = new int[4 * 256];
        for (int t : texels) {
            if (shade(t) >= 2 == bright) {
                rows[v(t)] |= 1 << u(t);
            }
        }
        return java.util.Arrays.copyOf(out, 4 * SwallowBlots.rects(rows, 0, out));
    }
}
