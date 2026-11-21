package tremor.core.lair;

/**
 * How the lair in the world closes behind whoever takes its node (the owner, 2026-11-21: its start seen and gradual,
 * then a steady pressure all the way that keeps the runner pushing, surging and easing, never dull, never unfair),
 * plain Java. The node taken, it sets out {@link #SET_OUT} later and crosses the heart's cave at an even pace in
 * {@link #CROSS}, the cave squeezing in on its door meanwhile ({@link #squeeze}); at the door its own pace grows from
 * a crawl to the full over {@link #RAMP}, so the first cells of the tunnel are seen closing slowly; behind a runner on
 * the way it comes up to a gap between {@link #FAR} and {@link #NEAR} points and keeps it, the gap shrinking in surges
 * now and then and easing back, so a runner who keeps going is never reached and one who stops a few seconds is; one
 * still in the heart's cave is taken as the squeeze reaches them. The front is counted in points of the lair's way
 * ({@link LairShape#route}, about a block apart); the closing itself is {@code tremor.lair.WorldLairs}'. Every number
 * provisional.
 */
public final class Closing {
    /** It sets out this long after the node is taken (ticks), from this many points short of the heart cave's door. */
    public static final int SET_OUT = 50;
    public static final double RUN_UP = 6;
    /** It crosses those points of the heart cave's floor in this long (ticks), at an even pace: at the door it is so long after it set out. */
    public static final int CROSS = 84;
    /** Over this long from the door (ticks) its own pace grows from LEAST of the way's full pace to all of it. */
    public static final int RAMP = 80;
    public static final double LEAST = 0.12;
    /** The gap it keeps behind a runner on the way (points): this far easing, this near at a surge's height. */
    public static final double FAR = 12, NEAR = 6;
    /** Coming up to its gap it takes this share of what is left a tick, never faster than CHASE (points a tick). */
    public static final double CATCH = 0.3, CHASE = 0.42;
    /** Its pace once full, it is never farther behind its runner than this (points): one gone far by a shaft of their own is followed all the same. */
    public static final double MOST = 16;
    /** One still in the heart's cave is shut in once it is this far past the door (points). */
    public static final double SHUT_IN = 2;
    /** Its surges: two slow swells out of step, of these periods (ticks). */
    static final double SWELL = 140, SWELL2 = 223;

    private Closing() {
    }

    /** How far it is surging {@code t} ticks after it reached the door, 0 easing to 1 at its nearest; each lair its own {@code phase}. */
    public static double surge(double t, double phase) {
        double s = 0.6 * Math.sin(2 * Math.PI * t / SWELL + phase) + 0.4 * Math.sin(2 * Math.PI * t / SWELL2 + 2.3 * phase);
        return smooth(s + 0.2);
    }

    /** The gap it keeps behind a runner on the way then (points). */
    public static double gap(double t, double phase) {
        return FAR - (FAR - NEAR) * surge(t, phase);
    }

    /**
     * Its front a tick on from {@code front}: {@code t} ticks after it set out, its runner at point {@code at} of the
     * way ({@link LairShape#HEART}: still in the heart's cave), the way's own full pace there {@code pace} (points a
     * tick: slower up the descent).
     */
    public static double step(double front, int at, double t, double pace, double phase) {
        if (t < CROSS) {
            return front + RUN_UP / CROSS; // across the heart's cave, squeezing it in toward its door
        }
        t -= CROSS;
        double ramp = smooth(t / RAMP);
        double v = pace * (LEAST + (1 - LEAST) * ramp);
        if (at >= 0) {
            v = Math.max(v, Math.min(CHASE * ramp, (at - gap(t, phase) - front) * CATCH));
        }
        double next = front + v;
        return at >= 0 && ramp >= 1 ? Math.max(next, at - MOST) : next;
    }

    /**
     * Whether a front at {@code front} has a runner at point {@code at} ({@link LairShape#HEART}: in the heart's cave,
     * whose door is {@code foot}: there the squeeze takes them first, as it reaches the cell they stand in).
     */
    public static boolean caught(double front, int at, int foot) {
        return at >= 0 ? front >= at + 0.6 : front >= foot + SHUT_IN;
    }

    static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** The heart cave's squeeze: its sides close this much before the line from its door to its middle, its dome before its floor (per block), ragged by patches of this many blocks. */
    static final double SIDES = 0.6, DOME = 0.35, PATCHES = 4.5, SPECKS = 1.2;

    /**
     * The heart's cave closes in the closing's run-up, squeezing in toward its door (the owner, 2026-11-21: from its
     * own walls, not only from the start of its tunnel, so a player sees where to run): each of its cells of air under
     * the mouth's level (keyed as {@link LairShape#key}) closes when the front passes a point of the way between
     * {@code foot - RUN_UP} (the cells farthest from the door, off to the sides and up in the dome) and {@code foot}
     * (the door's own), the edge between shut and open ragged in patches and specks. The front crosses that in
     * {@link #CROSS}, as before; a player still in the cave is caught once it is past the point of the cell they stand in.
     */
    public static java.util.Map<Long, Double> squeeze(LairShape shape, long seed) {
        double[] door = shape.route.get(shape.foot);
        double ax = shape.heart.x - door[0], az = shape.heart.z - door[2], along = Math.max(1e-6, Math.hypot(ax, az));
        java.util.Map<Long, Double> at = new java.util.HashMap<>();
        double most = 1e-6;
        for (java.util.Map.Entry<Long, Integer> e : shape.air.entrySet()) {
            int[] c = LairShape.cell(e.getKey());
            if (e.getValue() != LairShape.HEART || c[1] >= 0) {
                continue;
            }
            double dx = c[0] - door[0], dz = c[2] - door[2];
            double s = Math.hypot(dx, dz) + SIDES * Math.abs(dx * az - dz * ax) / along
                    + DOME * Math.max(0, c[1] - shape.heart.floorAt(c[0], c[2]))
                    + PATCHES * (patch(seed, c[0] / PATCHES, c[1] / PATCHES, c[2] / PATCHES) - 0.5)
                    + SPECKS * (unit(seed, c[0], c[1], c[2]) - 0.5);
            at.put(e.getKey(), Math.max(0, s));
            most = Math.max(most, s);
        }
        for (java.util.Map.Entry<Long, Double> e : at.entrySet()) {
            e.setValue(shape.foot - RUN_UP * e.getValue() / most);
        }
        return at;
    }

    /** A number 0..1 of the cell's own. */
    private static double unit(long seed, int x, int y, int z) {
        return (tremor.core.math.SeedMix.of(seed ^ 0x5E2E, LairShape.key(x, y, z)) >>> 11) * 0x1.0p-53;
    }

    /** Smooth noise 0..1: the whole cells' numbers round {@code (x, y, z)} eased into each other. */
    private static double patch(long seed, double x, double y, double z) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        double fx = smooth(x - x0), fy = smooth(y - y0), fz = smooth(z - z0), sum = 0;
        for (int c = 0; c < 8; c++) {
            int dx = c & 1, dy = c >> 1 & 1, dz = c >> 2;
            sum += unit(seed ^ 0x9A7C, x0 + dx, y0 + dy, z0 + dz) * (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy)
                    * (dz == 0 ? 1 - fz : fz);
        }
        return sum;
    }
}
