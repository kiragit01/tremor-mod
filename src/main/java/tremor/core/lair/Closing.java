package tremor.core.lair;

/**
 * How the lair in the world closes behind whoever takes its node (the owner, 2026-11-21: its start seen and gradual,
 * then a steady pressure all the way that keeps the runner pushing, surging and easing, never dull, never unfair),
 * plain Java. The node taken, it sets out {@link #SET_OUT} later from a little inside the heart's cave and crosses its
 * floor (nothing closes there) at an even pace in {@link #CROSS}; at the cave's door its own pace grows from a crawl to
 * the full over {@link #RAMP}, so the first cells are seen closing slowly; behind a runner on the way it comes up to
 * a gap between {@link #FAR} and {@link #NEAR} points and keeps it, the gap shrinking in surges now and then and
 * easing back, so a runner who keeps going is never reached and one who stops a few seconds is; one still in the
 * heart's cave once it is past the door is shut in. The front is counted in points of the lair's way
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
            return front + RUN_UP / CROSS; // over the heart cave's floor: one there is shut in once it is past the door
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

    /** Whether a front at {@code front} has a runner at point {@code at} ({@link LairShape#HEART}: in the heart's cave, whose door is {@code foot}). */
    public static boolean caught(double front, int at, int foot) {
        return at >= 0 ? front >= at + 0.6 : front >= foot + SHUT_IN;
    }

    static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
