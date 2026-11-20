package tremor.hollow;

/**
 * How a sleeper in the hollow's wall ({@link WallSleeper}) swells across the way when woken and sinks back, as a share
 * 0..1 of the way's width, from the ticks since it woke: it swells over {@value #RISE} ticks, holds {@value #HOLD},
 * sinks over {@value #SINK} (eased both ways: nothing pops), then sleeps again and cannot be woken for {@value #REST}
 * ticks more. The way is shut while the share is over what a player needs to squeeze by: some 4 to 5 seconds of its
 * {@value #TOTAL}. Plain Java.
 */
public final class SleeperSwell {
    public static final int RISE = 22;
    public static final int HOLD = 60;
    public static final int SINK = 30;
    public static final int TOTAL = RISE + HOLD + SINK;
    /** After sinking it sleeps a moment before it can be woken again (ticks). */
    public static final int REST = 20;

    private SleeperSwell() {
    }

    /** The share of the way it fills {@code ticks} after it woke (negative or past the end: 0). */
    public static double share(double ticks) {
        if (ticks <= 0 || ticks >= TOTAL) {
            return 0;
        }
        if (ticks < RISE) {
            return smooth(ticks / RISE);
        }
        return ticks < RISE + HOLD ? 1 : 1 - smooth((ticks - RISE - HOLD) / SINK);
    }

    /** Whether it may be woken {@code ticks} after it last woke. */
    public static boolean wakeable(double ticks) {
        return ticks < 0 || ticks >= TOTAL + REST;
    }

    static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
