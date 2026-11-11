package tremor.core.depth;

/**
 * How the dark skins of the Depth's creature look, cell by cell (the renderer draws what this decides): which of a
 * family's tiles a cell takes, where the scars of what it ate lie (rare ragged clumps of vanilla's darkest blocks), how
 * much of the lantern's glint it catches, and where its faint specks are.
 */
public final class DepthLook {
    /** The scars' blocks, in the renderer's order: deepslate, blackstone, basalt, obsidian, crying obsidian. */
    public static final int SCAR_KINDS = 5;
    /** How wide the scars' clumps are (blocks between the noise's points). */
    private static final double CLUMP = 7;
    /** The noise above which a cell is scar, give or take its own jitter: a few percent of the skin. */
    private static final double SCAR_ABOVE = 0.87, JITTER = 0.12;
    /**
     * The glint's steps of brightness: the skin's own in the beam, and the two brighter ones of the band, by how near
     * the cell's normal turns to the lantern (the camera): cosines of about 7 and 4 degrees.
     */
    public static final double BASE = 0.66, MID = 0.83, TOP = 1.0;
    private static final double MID_COS = 0.9925, TOP_COS = 0.9976;
    /** One cell in this many carries a speck. */
    public static final int SPECK_EVERY = 40;

    private DepthLook() {
    }

    /** Which of a family's {@code tiles} tiles cell {@code (i, j, k)} takes: at random, so none visibly repeats. */
    public static int tile(int i, int j, int k, int tiles) {
        return Math.min(tiles - 1, (int) (unit(i, j, k, 11) * tiles));
    }

    /** The scar's kind at cell {@code (i, j, k)} ({@code 0..}{@link #SCAR_KINDS}{@code -1}), or -1 where there is none. */
    public static int scar(int i, int j, int k) {
        double s = Math.atan2(j + 0.5, k + 0.5) * DepthBody.RADIUS;
        double n = noise((i + 0.5) / CLUMP, s / CLUMP) + (unit(i, j, k, 13) - 0.5) * JITTER;
        if (n < SCAR_ABOVE) {
            return -1;
        }
        // Each clump mostly of one block, crying obsidian sparingly.
        double pick = 0.7 * unit((int) Math.floor((i + 0.5) / CLUMP), (int) Math.floor(s / CLUMP), 0, 14)
                + 0.3 * unit(i, j, k, 15);
        return pick < 0.27 ? 0 : pick < 0.52 ? 1 : pick < 0.74 ? 2 : pick < 0.95 ? 3 : 4;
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

    /** Smooth noise over the plane, 0..1, from hashed values at whole points eased between. */
    static double noise(double x, double y) {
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
