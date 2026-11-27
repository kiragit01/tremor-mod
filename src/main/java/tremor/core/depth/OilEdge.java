package tremor.core.depth;

/**
 * The oil closing over the eyes as the player climbs out of the Depth's cave (and drawing back off them in the shaft
 * on the wasteland's side): which cells of a coarse grid over the screen it covers at a coverage, and in what tone.
 * It comes in from the screen's edges, the corners first, its front ragged by a noise that slides down as the oil runs;
 * here and there a run of it reaches further down from the top edge, swelling and shrinking a little; a few cells of
 * its front catch the light. At 0 nothing, at 1 every cell. Pure, so it is tested without the game.
 */
public final class OilEdge {
    /** What a cell is: clear, the oil, the oil a shade lighter, its wet front catching the light. */
    public static final int CLEAR = 0, DARK = 1, MID = 2, GLINT = 3;
    /** How far the noise moves the front in and out (a share of the way from the edge to the middle). */
    static final double RAGGED = 0.16;
    /** How fast the front's noise slides down the screen (cells a second). */
    static final double RUN = 1.6;
    /**
     * The climb out ({@link #climb}): the oil comes half over the eyes, then goes on over them by itself; it comes and
     * goes at a whole screen in {@link #CLOSE_TICKS} as the player climbs (a step's share in half a second), and goes on
     * from half at a whole in {@link #FINISH_TICKS}; it comes in over the {@link #RISE} steps below the last but one.
     */
    public static final double HALF = 0.5;
    public static final int CLOSE_TICKS = 60, FINISH_TICKS = 40, RISE = 3;

    private OilEdge() {
    }

    /**
     * How far the oil is to close over the eyes (0..{@link #HALF}) with the player last standing {@code stood} steps up a
     * stair of {@code steps}: by the step stood on, so a jump on a step leaves it as it is (the owner, 2026-11-27: up the
     * steps it swung between the whole screen and half of it as he jumped, and left him two or three pixels to find his
     * way by); a share more a step from {@link #RISE} steps below the last but one (from the cave's floor on a short
     * stair), half on it, where it goes on by itself.
     */
    public static double climb(int stood, int steps) {
        int from = Math.max(0, steps - 1 - RISE), span = Math.max(1, steps - 1 - from);
        return HALF * Math.max(0, Math.min(1, (stood - from) / (double) span));
    }

    /** The tone of cell (x, y) of a grid {@code cols} by {@code rows} at coverage {@code c} (0..1), {@code t} seconds in. */
    public static int at(int x, int y, int cols, int rows, double c, double t) {
        if (c <= 0) {
            return CLEAR;
        }
        double tone = unit(x, y, 7);
        if (c >= 1) {
            return tone < 0.25 ? MID : DARK;
        }
        double d = depth(x, y, cols, rows, t);
        // Scaled so the last cell (the middle, with all its noise) is covered just as the coverage reaches 1.
        double reach = c * (1 + RAGGED + 0.02);
        if (d >= reach) {
            return CLEAR;
        }
        if (reach - d < 0.035 && unit(x, y, 31 + (long) Math.floor(t * 5)) < 0.4) {
            return GLINT;
        }
        return tone < 0.25 ? MID : DARK;
    }

    /**
     * How deep in from the edges cell (x, y) lies: 0 at the corners, 1 at the middle (an ellipse of the screen's
     * shape), moved in and out by the front's sliding noise, the top edge's runs reaching further down.
     */
    static double depth(int x, int y, int cols, int rows, double t) {
        double u = 2 * (x + 0.5) / cols - 1, v = 2 * (y + 0.5) / rows - 1;
        // A run down from the top edge: in its column the oil comes further down, its length swelling a little.
        double run = unit(x, 0, 3) < 0.18 ? 0.35 + 0.4 * unit(x, 0, 5) : 0;
        if (run > 0 && v < 0) {
            run *= 0.85 + 0.15 * Math.sin(t * 1.7 + 6.3 * unit(x, 0, 11));
            v = -1 + (v + 1) * (1 - run);
        }
        double r = Math.sqrt((u * u + v * v) / 2);
        double n = 0.65 * noise(x / 4.0, (y - t * RUN) / 4.0) + 0.35 * noise(x / 1.7 + 17, (y - t * RUN * 1.3) / 1.7);
        return 1 - r + RAGGED * (n - 0.5) * 2 + 0.03 * (unit(x, y, 13) - 0.5);
    }

    /** Smooth noise 0..1: the numbers of the lattice's corners round (x, y) eased into each other. */
    static double noise(double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double fx = x - x0, fy = y - y0;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        double a = unit(x0, y0, 1), b = unit(x0 + 1, y0, 1), c = unit(x0, y0 + 1, 1), d = unit(x0 + 1, y0 + 1, 1);
        return a + (b - a) * fx + (c - a) * fy + (a - b - c + d) * fx * fy;
    }

    /** A number 0..1 of its own for (x, y) and {@code salt}. */
    static double unit(int x, int y, long salt) {
        return (tremor.core.math.SeedMix.of(salt, (long) x << 32 ^ (y & 0xFFFFFFFFL)) >>> 11) * 0x1.0p-53;
    }
}
