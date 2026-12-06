package tremor.core.depth;

/**
 * How the Depth's creature looks, cell by cell (the renderer draws what this decides): how its hide is mottled and
 * breathes, its eye (the hide caving into a funnel that follows the player, the staring eye's black and pupils in
 * it), and the oil's stain over the rock: its veins, trails and blots.
 */
public final class DepthLook {
    private DepthLook() {
    }

    // ---- the skin breathing ----

    /**
     * How far the skin stands out of its rest at {@code u} along the body and {@code s} round it (blocks of arc) at

     * {@code t} seconds: a slow swell about half a block high and some 25 blocks long travelling along the body, a
     * breath every seven seconds or so, its phase wandering over the body, and smaller uneven heaves over it.
     */
    public static double breath(double u, double s, double t) {
        double phase = 2 * Math.PI * noise(u / 41 + 7, s / 41);
        double swell = 0.25 * Math.sin(2 * Math.PI * (u / 25 - t / 7.0) + 2 * phase);
        double heave = 0.22 * (noise(u / 8 + t * 0.11, s / 8 - t * 0.07) - 0.5);
        return swell + heave;
    }

    /** The most {@link #breath} ever moves the skin either way (blocks). */
    public static final double BREATH_MOST = 0.25 + 0.22 / 2;

    /** A slow darkening over the body, smooth across blocks: a shade factor about 1 (0.84..1.1). */
    public static double mottle(double u, double s) {
        return 0.84 + 0.26 * noise(u / 17 + 3, s / 17 + 5);
    }

    // ---- the eye: the hide caving into a funnel that follows the player ----

    /**
     * The eyes to choose among: {@code black}, the third pass's (the hide sinking into a funnel that follows the player,

    /** The funnel: how far across its rim (radius, blocks), its throat (radius, wide and tight in the beam), its depth. */
    public static final double FUNNEL_R = 7.5, THROAT_WIDE = 1.5, THROAT_TIGHT = 0.8, FUNNEL_DEEP = 14;

    /** The lens: half its width (along the body) and height, how far under the rim its middle floats. */
    public static final double LENS_A = 2, LENS_B = 2.5, LENS_UNDER = 2.5;

    /** The lip's swelling round the rim: how far out of the rim it reaches (blocks) and how high it stands. */
    private static final double LIP = 2.5, LIP_HIGH = 0.45;

    /**
     * How far the hide is pushed in (blocks, negative: out) at {@code r} blocks from the funnel's middle, the funnel
     * {@code open} (0..1) with its throat {@code throat} blocks round: a bowl steepening to the throat, the throat as deep
     * as {@link #FUNNEL_DEEP}, a slight lip swelling round the rim. Only a depth for each column of the skin, so the
     * funnel opening, travelling and closing is nothing but the columns sliding in and out.
     */
    public static double funnelDepth(double r, double open, double throat) {
        if (open <= 0) {
            return 0;
        }
        if (r <= throat) {
            return FUNNEL_DEEP * open;
        }
        if (r < FUNNEL_R) {
            double a = (FUNNEL_R - r) / (FUNNEL_R - throat);
            return FUNNEL_DEEP * open * Math.pow(a, 2.4);
        }
        if (r < FUNNEL_R + LIP) {
            return -LIP_HIGH * open * Math.sin(Math.PI * (r - FUNNEL_R) / LIP);
        }
        return 0;
    }

    /**
     * Where the funnel wants to be for a camera at {@code (cu, cv, cw)} in the body's space: the point of the flank
     * nearest it, along the body ({@code u}) and round it ({@code theta}), kept on the head's full breadth, between its
     * rounding and its neck: where a moray's eye is.
     */
    public static double[] funnelTarget(double cu, double cv, double cw) {
        double u = Math.max(DepthBody.HEAD + 3, Math.min(DepthBody.NECK - 12, cu));
        return new double[]{u, Math.atan2(cv, cw)};
    }

    /**
     * Where a staring eye opens: the place of the flank the player looks at, for a camera at {@code (cu, cv, cw)}
     * looking along {@code (lu, lv, lw)} (unit; the body's space), so that it opens in the middle of their view
     * however they stand to the creature and whether or not they turned to it; never farther than {@code far} blocks
     * from them (a look that meets the flank beyond that is drawn back along the flank toward the place nearest
     * them), and kept on the full body as {@link #funnelTarget} is. Null where the look does not meet the flank at
     * all: then it opens beside them, as before.
     */
    public static double[] funnelSeen(double cu, double cv, double cw, double lu, double lv, double lw, double far) {
        // The flank as a round wall about the body's axis: where the look first crosses it.
        double a = lv * lv + lw * lw, b = cv * lv + cw * lw, c = cv * cv + cw * cw - DepthBody.RADIUS * DepthBody.RADIUS;
        double disc = b * b - a * c;
        if (a < 1e-9 || c <= 0 || disc < 0) {
            return null;
        }
        double s = (-b - Math.sqrt(disc)) / a;
        if (s <= 0) {
            return null;
        }
        double along = s * lu, theta = Math.atan2(cv + s * lv, cw + s * lw), near = Math.atan2(cv, cw);
        if (s > far) {
            double gap = Math.sqrt(cv * cv + cw * cw) - DepthBody.RADIUS;
            double k = Math.sqrt(Math.max(0, far * far - gap * gap) / Math.max(1e-9, s * s - gap * gap));
            along *= k;
            theta = near + Math.IEEEremainder(theta - near, 2 * Math.PI) * k;
        }
        return new double[]{Math.max(DepthBody.HEAD + 3, Math.min(DepthBody.NECK - 12, cu + along)), theta};
    }

    /** The point {@code depth} blocks under the skin at the funnel's middle {@code (u, theta)}, in the body's space. */
    public static double[] under(double u, double theta, double depth) {
        double r = DepthBody.radius(u, theta) - depth;
        return new double[]{u, r * Math.sin(theta), r * Math.cos(theta)};
    }

    // ---- the swarm-cluster eye ----

    /**
     * How far the swarm-cluster's void reaches at the angle {@code round} round its middle at {@code t} seconds, as a

     * share of the lens (about 0.7 to 1.2): two octaves of noise round it, each drifting at its own slow pace, so the
     * outline is ragged and never still and never on a loop.
     */
    public static double voidEdge(double round, double t) {
        double c = Math.cos(round), s = Math.sin(round);
        double a = noise(1.3 * c + 0.07 * t + 3, 1.3 * s + 11), b = noise(3.1 * c + 20, 3.1 * s - 0.11 * t + 5);
        return 0.95 + 0.38 * (a - 0.5) + 0.2 * (b - 0.5);
    }

    /** The staring eye's pupils as they lie once they hold on the player: a knot of seven, one big in its middle. */
    public static double[][] starePupils() {
        return pupilKnot(7, 1.6, 0.9, 0.52, 0.3, 1);
    }

    /**
     * How far a pupil of the staring eye that holds on the player may be turned off the body's own lines (radians):
     * nearly level, as the game's pixels stand.
     */
    public static double stareRoll() {
        return Math.toRadians(8);
    }

    /**
     * The pupils of a staring eye ({@link DepthGaze}) as they lie in their knot: {@code count} white blocks, the first
     * the biggest ({@code biggest} across) and in the middle, the rest from {@code next} falling to {@code smallest},
     * each laid at the first free place outward along a wandering spiral of its own, never nearer its neighbours than
     * {@code gap} or so, so black shows between them: packed, ragged, no two knots alike. Each one's place (along,
     * round, out of the black) and size.
     */
    public static double[][] pupilKnot(int count, double biggest, double next, double smallest, double gap, int salt) {
        double[][] out = new double[count][];
        for (int n = 0; n < count; n++) {
            double f = count <= 2 ? 0 : (n - 1.0) / (count - 2);
            double size = n == 0 ? biggest : smallest + (next - smallest) * Math.pow(1 - f, 1.5);
            double from = 2 * Math.PI * unit(n, 1, salt, 160);
            for (int step = n == 0 ? 0 : 1; out[n] == null; step++) {
                double r = 0.07 * step, a = from + 0.61 * step, x = r * Math.cos(a), y = 1.15 * r * Math.sin(a);
                boolean clear = true;
                for (int m = 0; m < n && clear; m++) {
                    clear = Math.hypot(x - out[m][0], y - out[m][1])
                            >= (size + out[m][3]) / 2 + gap * (0.8 + 0.6 * unit(n, m, salt, 161));
                }
                if (clear) {
                    out[n] = new double[]{x, y, 0.45 * unit(n, 2, salt, 160), size};
                }
            }
        }
        return out;
    }

    // ---- the oil's stain on the rock: veins running ahead, patches after, dabs over each face ----

    /**
     * Whether rock block {@code (x, y, z)} lies on one of the oil's veins in run {@code seed}: thin wandering paths a

     * block wide along walls, floor and roof, branching where they meet (where a slow noise crosses its middle).
     */
    public static boolean vein(int x, int y, int z, long seed) {
        int s = (int) seed;
        return Math.abs(noise3(x * 0.27, y * 0.27, z * 0.27, s) - 0.5) < 0.05;
    }

    /** How far ahead of the oil's head (blocks) a vein's stain runs at {@code (x, y, z)}: 2 to 5, hashed per run. */
    public static double veinLead(int x, int y, int z, long seed) {
        return 2 + 3 * noise3(x * 0.15 + 40, y * 0.15, z * 0.15, (int) seed + 7);
    }

    /**
     * The time told for a stain of set black the light is burning off: this plus how far it is gone, in thousandths (the
     * client draws it that far gone, whatever the time; Depth's sear).
     */
    public static final long BURNING = Long.MAX_VALUE / 8;

    /**
     * How long after the oil's body comes beside it rock block {@code (x, y, z)} goes black (seconds): patch by patch
     * (a slow noise plus a little of its own), a few islands holding out a second or two more.
     */
    public static double stainDelay(int x, int y, int z, long seed) {
        int s = (int) seed;
        double d = 0.2 + 1.0 * noise3(x * 0.5, y * 0.5, z * 0.5, s + 3) + 0.25 * unit(x, y, z, s + 4);
        return unit(x, y, z, s + 5) < 0.12 ? d + 1 + unit(x, y, z, s + 6) : d;
    }

    /**
     * A blot of the oil's stain in the world: its middle, its own axis (unit) and its half lengths along that axis and
     * across it (a ball where the two are equal, a smear where it is long). It knows nothing of blocks.
     */
    public record Blot(double x, double y, double z, double ax, double ay, double az, double along, double across)
            implements DepthOil.Ink {
        @Override
        public boolean covers(double px, double py, double pz, int axis, double rag) {
            return covers(px, py, pz, rag);
        }

        /** Whether the point lies in it, its edge pushed in or out by {@code rag} (an ink blot's wavering outline). */
        public boolean covers(double px, double py, double pz, double rag) {
            double dx = px - x, dy = py - y, dz = pz - z, a = dx * ax + dy * ay + dz * az;
            double across2 = dx * dx + dy * dy + dz * dz - a * a;
            return a * a / (along * along) + across2 / (across * across) < rag * rag;
        }

        /** How far from its middle any of it can reach (blocks). */
        public double reach() {
            return Math.max(along, across) * RAG_MOST;
        }
    }

    /** The ragged edge's factor stays within these, so a blot's reach is known. */
    private static final double RAG_LEAST = 0.76, RAG_MOST = 1.18;

    /**
     * The ragged edge's factor at texel {@code (tx, ty, tz)} of the world's one pixel grid (16 to a block, the same on
     * every face, so a blot runs on across an edge as it would over one flat face): a slow wavering a few texels
     * long and a little of each texel's own.
     */
    public static double rag(int tx, int ty, int tz) {
        return RAG_LEAST + 0.36 * noise3(tx * 0.21, ty * 0.21, tz * 0.21, 9) + 0.06 * unit(tx, ty, tz, 91);
    }

    /**
     * The blots of the stain coming over block {@code (x, y, z)} at {@code p} (0 the first, 1 the block's turn), the
     * oil coming from {@code (hx, hy, hz)}: one ball growing from the oil's side of it that covers the whole block by its
     * turn (and spills over its neighbours' faces), a smear streaking off it, a few drops flung ahead of its edge that
     * it swallows as it grows. Added to {@code out}.
     */
    public static void blots(int x, int y, int z, double p, double hx, double hy, double hz, java.util.List<? super Blot> out) {
        if (p <= 0) {
            return;
        }
        double[] to = toward(x, y, z, hx, hy, hz);
        double cx = x + 0.5 + 0.3 * to[0] + 0.15 * (unit(x, y, z, 92) - 0.5), cy = y + 0.5 + 0.3 * to[1]
                + 0.15 * (unit(x, y, z, 93) - 0.5), cz = z + 0.5 + 0.3 * to[2] + 0.15 * (unit(x, y, z, 94) - 0.5);
        double most = 0;
        for (int c = 0; c < 8; c++) {
            double dx = x + (c & 1) - cx, dy = y + (c >> 1 & 1) - cy, dz = z + (c >> 2 & 1) - cz;
            most = Math.max(most, Math.sqrt(dx * dx + dy * dy + dz * dz));
        }
        // Wholly over the block by its turn, however its edge wavers.
        double r = most / RAG_LEAST * 1.02 * Math.pow(Math.min(1, p), 0.75);
        out.add(new Blot(cx, cy, cz, 1, 0, 0, r, r));
        double[] s = unitVector(-to[0] + 0.8 * (unit(x, y, z, 95) - 0.5), -to[1] + 0.8 * (unit(x, y, z, 96) - 0.5),
                -to[2] + 0.8 * (unit(x, y, z, 97) - 0.5));
        out.add(new Blot(cx + s[0] * r * 0.55, cy + s[1] * r * 0.55, cz + s[2] * r * 0.55, s[0], s[1], s[2], r * 1.15,
                r * 0.3));
        for (int n = 0; n < 5; n++) {
            double appear = 0.15 + 0.6 * unit(x * 7 + n, y, z, 98);
            if (p <= appear) {
                continue;
            }
            double[] d = unitVector(unit(x, y * 5 + n, z, 99) - 0.5, unit(x, y, z * 3 + n, 100) - 0.5,
                    unit(x + n, y, z, 101) - 0.5);
            double out01 = r * (1.1 + 0.45 * unit(x, y, z + n, 102)), size = (0.05 + 0.07 * unit(n, x, y + z, 103))
                    * Math.min(1, (p - appear) * 5);
            out.add(new Blot(cx + d[0] * out01, cy + d[1] * out01, cz + d[2] * out01, 1, 0, 0, size, size));
        }
    }

    /**
     * A vein's trail over block {@code (x, y, z)}, {@code t} seconds after the oil marked it from {@code (hx, hy, hz)}:
     * a thin ragged smear running along the way from the oil; it never covers the block.
     */
    public static void trail(int x, int y, int z, double t, double hx, double hy, double hz, java.util.List<? super Blot> out) {
        double q = Math.max(0, Math.min(1, t / 0.6));
        if (q <= 0) {
            return;
        }
        // A chain of balls along the way from the oil through the block's middle, each just big enough to break
        // through its faces half a block out, so on a face it is a ragged streak a few texels wide that runs on over
        // the next block's faces, and drops by it.
        double[] to = toward(x, y, z, hx, hy, hz);
        for (int n = 0; n < 5; n++) {
            double along = -0.6 + 0.3 * n + 0.1 * (unit(x, y, z * 3 + n, 104) - 0.5), off = 0.12 * (unit(x * 5 + n, y, z, 105) - 0.5);
            double r = (0.56 + 0.06 * unit(x, y + n, z, 106)) * q;
            out.add(new Blot(x + 0.5 - to[0] * along + to[2] * off, y + 0.5 - to[1] * along + off, z + 0.5 - to[2] * along
                    - to[0] * off, 1, 0, 0, r, r));
        }
    }

    /** The unit way from block {@code (x, y, z)}'s middle toward the oil, or up if it is there. */
    private static double[] toward(int x, int y, int z, double hx, double hy, double hz) {
        double dx = hx - x - 0.5, dy = hy - y - 0.5, dz = hz - z - 0.5;
        return dx * dx + dy * dy + dz * dz < 1e-9 ? new double[]{0, 1, 0} : unitVector(dx, dy, dz);
    }

    private static double[] unitVector(double x, double y, double z) {
        double l = Math.max(1e-9, Math.sqrt(x * x + y * y + z * z));
        return new double[]{x / l, y / l, z / l};
    }

    /** Smooth noise in space, 0..1, from hashed values at whole points eased between. */
    public static double noise3(double x, double y, double z, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double tx = x - x0, ty = y - y0, tz = z - z0;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        tz = tz * tz * (3 - 2 * tz);
        double sum = 0;
        for (int c = 0; c < 8; c++) {
            int a = c & 1, b = c >> 1 & 1, d = c >> 2 & 1;
            double wgt = (a == 1 ? tx : 1 - tx) * (b == 1 ? ty : 1 - ty) * (d == 1 ? tz : 1 - tz);
            sum += wgt * unit(x0 + a, y0 + b, z0 + d, seed + 50);
        }
        return sum;
    }

    /** Smooth noise over the plane, 0..1, from hashed values at whole points eased between. */
    public static double noise(double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double tx = x - x0, ty = y - y0;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        double a = unit(x0, y0, 0, 12), b = unit(x0 + 1, y0, 0, 12), c = unit(x0, y0 + 1, 0, 12), d = unit(x0 + 1, y0 + 1, 0, 12);
        return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
    }

    /** A hash of a cell and a number, 0..1. */
    public static double unit(int i, int j, int k, int n) {
        long h = i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL ^ k * 0x165667B19E3779F9L ^ n * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
