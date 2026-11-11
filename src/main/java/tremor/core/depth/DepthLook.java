package tremor.core.depth;

/**
 * How the dark skins of the Depth's creature look, cell by cell (the renderer draws what this decides): which way a
 * cell's tile is turned, where the scars of what it ate lie (rare ragged clumps of vanilla's darkest blocks), how much
 * of the lantern's glint it catches, where its faint specks are, how it breathes, and its eye: the hide caving into a
 * funnel that follows the player.
 */
public final class DepthLook {
    /** How wide the scars' clumps are (blocks between the noise's points). */
    private static final double CLUMP = 7;
    /** The noise above which a cell is scar, give or take its own jitter: a few percent of the skin. */
    private static final double SCAR_ABOVE = 0.9, JITTER = 0.12;
    /**
     * The glint's steps of brightness: the skin's own in the beam, and the two brighter ones of the band, by how near
     * the cell's normal turns to the lantern (the camera): cosines of about 7 and 4 degrees.
     */
    public static final double BASE = 0.85, MID = 0.93, TOP = 1.0;
    private static final double MID_COS = 0.9925, TOP_COS = 0.9976;
    /** One cell in this many carries a speck. */
    public static final int SPECK_EVERY = 40;

    private DepthLook() {
    }

    /**
     * Which way cell {@code (i, j, k)}'s tile is turned and mirrored, of {@code tiles} (a family's one seamless tile in
     * its eight orientations): at random, so no grid shows and no cell differs from its neighbour in brightness.
     */
    public static int tile(int i, int j, int k, int tiles) {
        return Math.min(tiles - 1, (int) (unit(i, j, k, 11) * tiles));
    }

    /**
     * The scar at cell {@code (i, j, k)}: which of a family's {@code kinds} scar blocks (vanilla's, of the skin's own
     * brightness), or -1 where there is none.
     */
    public static int scar(int i, int j, int k, int kinds) {
        double s = Math.atan2(j + 0.5, k + 0.5) * DepthBody.RADIUS;
        double n = noise((i + 0.5) / CLUMP, s / CLUMP) + (unit(i, j, k, 13) - 0.5) * JITTER;
        if (n < SCAR_ABOVE) {
            return -1;
        }
        // Each clump mostly of one block.
        double pick = 0.7 * unit((int) Math.floor((i + 0.5) / CLUMP), (int) Math.floor(s / CLUMP), 0, 14)
                + 0.3 * unit(i, j, k, 15);
        return Math.min(kinds - 1, (int) (pick * kinds));
    }

    /**
     * The glint at a cell whose smooth normal is {@code (nu, nv, nw)} (unit), the camera (and so the lantern) lying
     * along {@code (tu, tv, tw)} (unit) from it: a band of two steps where the normal turns to the light, the band's
     * edge hashed a little so it is never neat. A shade factor, never above {@link #TOP}.
     */
    public static double glint(int i, int j, int k, double nu, double nv, double nw, double tu, double tv, double tw) {
        double c = nu * tu + nv * tv + nw * tw + (unit(i, j, k, 16) - 0.5) * 0.0012;
        return c > TOP_COS ? TOP : c > MID_COS ? MID : BASE;
    }

    /** Whether cell {@code (i, j, k)} carries a speck. */
    public static boolean speck(int i, int j, int k) {
        return unit(i, j, k, 17) < 1.0 / SPECK_EVERY;
    }

    /**
     * How bright the speck at {@code u} along the body is at {@code t} seconds: dim, a slow wave running along the body
     * from head to tail, never quite out.
     */
    public static double speckGlow(double u, double t, int i, int j, int k) {
        double wave = Math.sin(2 * Math.PI * (u / 48 - t / 7) + unit(i, j, k, 18));
        return 0.12 + 0.3 * Math.max(0, wave) * Math.max(0, wave);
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

    /** A slow darkening over the body, smooth across blocks: a shade factor about 1 (0.84..1.1). */
    public static double mottle(double u, double s) {
        return 0.84 + 0.26 * noise(u / 17 + 3, s / 17 + 5);
    }

    // ---- the eye: the hide caving into a funnel that follows the player ----

    /**
     * The eye's ways, the funnel the socket of each: {@code black} (a lens of pure unlit black floating in it, a
     * silhouette that narrows to a slit in the beam), {@code white} (the same lens shining white at the player with real
     * light), {@code deep} (a throat with no end, and very far down a point of white that turns to the player).
     */
    public static final int BLACK = 0, WHITE = 1, DEEP = 2;
    public static final String[] EYES = {"black", "white", "deep"};
    /** The funnel: how far across its rim (radius, blocks), its throat (radius, wide and tight), how deep it goes. */
    public static final double FUNNEL_R = 7.5, THROAT_WIDE = 1.5, THROAT_TIGHT = 0.8, FUNNEL_DEEP = 14;
    /** The {@code deep} funnel: its throat's depth (more than any light reaches) and radius. */
    public static final double DEEP_DEEP = 34, DEEP_THROAT = 1.1;
    /** The lens: half its width (along the body) and height, half its width drawn to a slit, how far under the rim. */
    public static final double LENS_A = 2, LENS_B = 2.5, LENS_SLIT = 0.5, LENS_UNDER = 2.5;
    /** The lip's swelling round the rim: how far out of the rim it reaches (blocks) and how high it stands. */
    private static final double LIP = 2.5, LIP_HIGH = 0.45;
    /** It opens over this long (seconds) and fills back slower. */
    public static final double FUNNEL_OPENING = 0.15, FUNNEL_CLOSING = 0.8;

    /**
     * How far the hide is pushed in (blocks, negative: out) at {@code r} blocks from the funnel's middle, the funnel
     * {@code open} (0..1) with its throat {@code throat} blocks round: a bowl steepening to the throat, the throat as deep
     * as {@link #FUNNEL_DEEP}, a slight lip swelling round the rim.
     */
    public static double funnelDepth(double r, double open, double throat) {
        return funnelDepth(r, open, throat, FUNNEL_DEEP);
    }

    /** {@link #funnelDepth(double, double, double)} for a throat {@code deep} blocks deep. */
    public static double funnelDepth(double r, double open, double throat, double deep) {
        if (open <= 0) {
            return 0;
        }
        if (r <= throat) {
            return deep * open;
        }
        if (r < FUNNEL_R) {
            double a = (FUNNEL_R - r) / (FUNNEL_R - throat);
            // The bowl as the ordinary funnel's, then a deeper throat going on down.
            double bowl = FUNNEL_DEEP * Math.pow(a, 2.4);
            return open * (deep > FUNNEL_DEEP && a > 0.75 ? bowl + (deep - FUNNEL_DEEP) * Math.pow((a - 0.75) / 0.25, 3) : bowl);
        }
        if (r < FUNNEL_R + LIP) {
            return -LIP_HIGH * open * Math.sin(Math.PI * (r - FUNNEL_R) / LIP);
        }
        return 0;
    }

    /** How far open the funnel is at {@code t} seconds into the scene: opening at its time, filling back as it leaves. */
    public static double funnelOpen(double t) {
        double opened = Math.max(0, Math.min(1, (t - DepthMotion.OPEN_AT) / FUNNEL_OPENING));
        double closed = Math.max(0, Math.min(1, (t - DepthMotion.LEAVE_AT) / FUNNEL_CLOSING));
        double o = opened * (1 - closed);
        return o * o * (3 - 2 * o);
    }

    /**
     * Where the funnel wants to be for a camera at {@code (cu, cv, cw)} in the body's space: the point of the flank
     * nearest it, along the body ({@code u}) and round it ({@code theta}), kept on the full body away from the head's
     * rounding and the tail's taper.
     */
    public static double[] funnelTarget(double cu, double cv, double cw) {
        double u = Math.max(DepthBody.HEAD + 3, Math.min(DepthBody.TAIL - 12, cu));
        return new double[]{u, Math.atan2(cv, cw)};
    }

    /** The point {@code depth} blocks under the skin at the funnel's middle {@code (u, theta)}, in the body's space. */
    public static double[] under(double u, double theta, double depth) {
        double r = DepthBody.radius(u, theta) - depth;
        return new double[]{u, r * Math.sin(theta), r * Math.cos(theta)};
    }

    /**
     * The lens's cubes, their middles across it (along the body, up), the lens {@code narrow} drawn in (0 round, 1 a
     * slit): cubes of a block at half-block steps over an ellipse shrunk by half a block, so their union's outline is
     * smooth (they are pure black or pure white, so where they overlap nothing shows).
     */
    public static java.util.List<double[]> lens(double narrow) {
        double a = LENS_A + (LENS_SLIT - LENS_A) * narrow - 0.5, b = LENS_B - 0.5;
        java.util.List<double[]> out = new java.util.ArrayList<>();
        for (double y = -b; y <= b + 1e-9; y += 0.5) {
            double half = a * Math.sqrt(Math.max(0, 1 - y * y / (b * b)));
            for (double x = -half; x < half - 1e-9; x += 0.5) {
                out.add(new double[]{x, y});
            }
            out.add(new double[]{half, y});
        }
        return out;
    }

    // ---- the oil creature's eyes ----

    /**
     * Whether oil eye {@code eye} (0 or 1) is shut at {@code seconds} of game time: each blinks on its own now and then,
     * for a moment, at uneven times (the server puts out its light by the same rule).
     */
    public static boolean oilEyeShut(int eye, double seconds) {
        double period = eye == 0 ? 3.7 : 4.9, cycle = Math.floor(seconds / period), local = seconds - cycle * period;
        double at = 0.3 + (period - 0.6) * unit((int) cycle, eye, 0, 31);
        return local > at && local < at + 0.13;
    }

    /** How far oil eye {@code eye} has wandered from its place at {@code seconds}, in texels across and up (-1..1). */
    public static int[] oilEyeWander(int eye, double seconds) {
        int slot = (int) Math.floor(seconds / (0.6 + 0.25 * eye));
        return new int[]{(int) Math.floor(unit(slot, eye, 1, 32) * 3) - 1, (int) Math.floor(unit(slot, eye, 2, 33) * 3) - 1};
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
