package tremor.core.shape;

/**
 * What the swallowed player sees from inside the hill (the user, 2026-11-12: whatever the look, after the first second
 * the view from inside is the same cheap texture of the ground's blocks): the faces of the copies round them are
 * painted over in dabs, small rectangles and squares on the 16-texel grid of the block, more of them and bigger until
 * the face is covered, {@link #EATEN} with black (the user's way with the Depth's oil: dabs, more and bigger, then the
 * block black), {@link #FLESH} with the creature's hide. Each face starts at its own time, the nearer the swallowed
 * player the sooner and a little by chance, so the paint spreads ragged from them outward; on a side face the dabs
 * come from below. Chosen on the server ({@code /tremor swallow inside <name>}), sent with the Awakening, and drawn on
 * top of any look ({@link SwallowShape}). Plain Java; every number provisional.
 */
public final class SwallowInside {
    /** The ground's own blocks; eaten into black; turned into the creature's hide. */
    public static final int PLAIN = 0, EATEN = 1, FLESH = 2;
    public static final String[] NAMES = {"plain", "eaten", "flesh"};
    /** Texels along a side of a face. */
    public static final int GRID = 16;
    /** Faces farther than this from the swallowed player (blocks, across) are left as they are. */
    public static final double REACH = 4.5;
    /** The most dabs of one face (every texel a cell of its own). */
    public static final int MAX_DABS = GRID * GRID;
    /**
     * The paint starts this far from the swallowed player's feet (blocks, across): the nearest ground the player sees
     * looking ahead (the eyes 1.62 over it, looking a little down); from there it spreads out, and in toward their feet,
     * slower, so the faces round their eyes are still being painted when the hill closes over them.
     */
    private static final double FROM = 1.8;
    /**
     * How long into the swallowing the first faces start (seconds), how much later for every block farther out and in,
     * how much later at most by chance, and how long a face takes from its first dab to covered: {@link #EATEN} then
     * {@link #FLESH}. The swallowing lasts 2.5 s and the eyes go under the hill at about 1.7 s.
     */
    private static final double[] START = {0, 0.35, 0.3}, OUT = {0, 0.3, 0.3}, IN = {0, 0.4, 0.4},
            CHANCE = {0, 0.45, 0.5}, WINDOW = {0, 0.7, 0.85};
    /** Over this much (blocks) inside {@link #REACH} faces are painted less and less, so its edge is ragged dabs. */
    private static final double EDGE = 1.5;
    /**
     * Ground the hill has raised this high (blocks) starts being painted whatever the time, up to this much higher by
     * chance, and is covered this much higher again: whatever the look, the copies that come up over the player's eyes
     * (the eyes are 1.62 over their feet) are painted as they come, however soon (a wave breaking over them, a fist).
     */
    private static final double RAISED = 1.1, RAISED_CHANCE = 0.6, RAISED_OVER = 0.9;
    /** The share of a face's way a dab takes to grow from its first texel to its whole cell. */
    private static final double GROW = 0.25;
    /** A dab's cell is at most this many texels a side. */
    private static final int CELL = 4;
    /** Ways of cutting a face into cells, each also turned and mirrored eight ways. */
    private static final int[][] CUTS = new int[16][];

    static {
        for (int i = 0; i < CUTS.length; i++) {
            int[] cells = new int[4 * GRID * GRID];
            int n = cut(0x5EED_0000L + i * 7919L, 0, 0, GRID, GRID, cells, 0);
            CUTS[i] = java.util.Arrays.copyOf(cells, n);
        }
    }

    private SwallowInside() {
    }

    /**
     * How far the face is painted {@code seconds} into the swallowing: 0 before its start, 1 once covered, eased
     * nowhere (the dabs come at their own pace, {@link #dabs}); {@code distance} is the face's copy's distance across
     * from the swallowed player's feet (blocks), {@code chance} a number 0..1 of the face's own. 0 for {@link #PLAIN}
     * and beyond {@link #REACH}, never wholly near it.
     */
    public static double progress(int inside, double seconds, double distance, double chance) {
        if (inside <= PLAIN || inside >= NAMES.length || distance > REACH) {
            return 0;
        }
        double start = START[inside] + (distance > FROM ? OUT[inside] * (distance - FROM)
                : IN[inside] * (FROM - distance)) + CHANCE[inside] * chance;
        double edge = Math.min(1, (REACH - distance) / EDGE);
        return Math.max(0, Math.min(edge, (seconds - start) / WINDOW[inside]));
    }

    /**
     * How far the face is painted for the highest its column has been raised by the hill in this swallowing
     * ({@code peak}, blocks): 0 up to {@link #RAISED} (and its chance), 1 once {@link #RAISED_OVER} higher; never
     * less as the hill sinks or breathes, since the peak never comes down. The face is painted as far as the more of
     * this and {@link #progress}. 0 for {@link #PLAIN} and beyond {@link #REACH}, never wholly near it.
     */
    public static double raised(int inside, double peak, double distance, double chance) {
        if (inside <= PLAIN || inside >= NAMES.length || distance > REACH) {
            return 0;
        }
        double edge = Math.min(1, (REACH - distance) / EDGE);
        return Math.max(0, Math.min(edge, (peak - RAISED - RAISED_CHANCE * chance) / RAISED_OVER));
    }

    /**
     * The dabs of a face {@code progress} of the way (0 none, 1 the face wholly covered): rectangles on the
     * {@value #GRID}-texel grid, written to {@code out} as {u0, v0, u1, v1} in texels (upper bounds exclusive), the
     * number of them returned. The face is cut into cells one to {@value #CELL} texels a side, a cut of its own picked
     * and turned by {@code key}; each cell's dab comes at its own time, first a single texel somewhere in it, growing
     * a texel at a time until it fills the cell, so the black (or the hide) comes in specks that grow and run
     * together, never evenly, and has covered every texel at 1. With {@code bottomFirst} (a side face, its v counted
     * from below) the cells low on it come sooner.
     */
    public static int dabs(long key, double progress, boolean bottomFirst, int[] out) {
        if (!(progress > 0)) {
            return 0;
        }
        int[] cells = CUTS[(int) Math.floorMod(key, (long) CUTS.length)];
        int turn = (int) Math.floorMod(key >>> 8, 8L);
        int n = 0;
        for (int c = 0; c < cells.length; c += 4) {
            int u0 = cells[c], v0 = cells[c + 1], u1 = cells[c + 2], v1 = cells[c + 3];
            // Turned and mirrored: (u, v) -> (v, u) if bit 0, u -> GRID - u if bit 1, v -> GRID - v if bit 2.
            if ((turn & 1) != 0) {
                int t = u0;
                u0 = v0;
                v0 = t;
                t = u1;
                u1 = v1;
                v1 = t;
            }
            if ((turn & 2) != 0) {
                int t = u0;
                u0 = GRID - u1;
                u1 = GRID - t;
            }
            if ((turn & 4) != 0) {
                int t = v0;
                v0 = GRID - v1;
                v1 = GRID - t;
            }
            double chance = unit(key, c, 1);
            double order = (1 - GROW) * (bottomFirst ? 0.5 * chance + 0.5 * (v0 + v1) / (2.0 * GRID) : chance);
            double grown = (progress - order) / GROW;
            if (grown <= 0 || n + 4 > out.length) {
                continue;
            }
            grown = Math.min(1, grown);
            int su = u0 + (int) (unit(key, c, 2) * (u1 - u0)), sv = v0 + (int) (unit(key, c, 3) * (v1 - v0));
            out[n] = su - (int) Math.round(grown * (su - u0));
            out[n + 1] = sv - (int) Math.round(grown * (sv - v0));
            out[n + 2] = su + 1 + (int) Math.round(grown * (u1 - 1 - su));
            out[n + 3] = sv + 1 + (int) Math.round(grown * (v1 - 1 - sv));
            n += 4;
        }
        return n / 4;
    }

    /**
     * A number 0..1 of the face {@code i} of copy {@code k} of the column at voxel {@code (x, y, z)}: its chance for
     * {@link #progress}, and (all of it) its key for {@link #dabs}.
     */
    public static long key(int x, int y, int z, int k, int face) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L ^ (k * 6L + face)
                * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        return h ^ (h >>> 29);
    }

    /** {@link #key} as a number 0..1. */
    public static double chance(long key) {
        return (key >>> 11) * 0x1.0p-53;
    }

    /**
     * Cuts the rectangle into cells at most {@value #CELL} texels a side, at random places, the longer side first,
     * some cells left bigger than others; writes them to {@code out} from {@code n} on and returns the new end.
     */
    private static int cut(long seed, int u0, int v0, int u1, int v1, int[] out, int n) {
        int w = u1 - u0, h = v1 - v0;
        long s = mix(seed * 31 + u0 * 1013 + v0 * 7 + w * 131 + h);
        double r = (s >>> 11) * 0x1.0p-53;
        if (w <= CELL && h <= CELL && (w * h <= 2 || r < 0.35 + 0.1 * (CELL * CELL - w * h) / (CELL * CELL))) {
            out[n] = u0;
            out[n + 1] = v0;
            out[n + 2] = u1;
            out[n + 3] = v1;
            return n + 4;
        }
        double r2 = (mix(s) >>> 11) * 0x1.0p-53, r3 = (mix(s + 7) >>> 11) * 0x1.0p-53;
        boolean alongU = w > h || w == h && r2 < 0.5;
        int length = alongU ? w : h;
        int at = 1 + (int) (r3 * (length - 1));
        if (alongU) {
            n = cut(s, u0, v0, u0 + at, v1, out, n);
            return cut(s + 1, u0 + at, v0, u1, v1, out, n);
        }
        n = cut(s, u0, v0, u1, v0 + at, out, n);
        return cut(s + 1, u0, v0 + at, u1, v1, out, n);
    }

    private static double unit(long key, int c, int salt) {
        return (mix(key + c * 0x632BE59BD9B4E019L + salt * 0x9E3779B97F4A7C15L) >>> 11) * 0x1.0p-53;
    }

    private static long mix(long h) {
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 31);
    }
}
