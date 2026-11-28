package tremor.hollow.level;

/**
 * The dark answering noise (from the fourth mark, {@link Complications}): how far the hollow's dark has closed in on
 * the player, 0 .. 1. Each loud act ({@link EventLevel#LOUD}: a jump landing, a block broken, a slip at a cache) closes
 * it at once (the client eases it in within a fraction of a second); after {@value #HOLD} ticks of quiet it opens
 * again, evenly, over {@value #FADE} ticks (some 5 seconds from the closest). Walking is quiet. Plain Java.
 */
final class Hush {
    /** A loud act closes it to at least this, and by this much more over what it was, up to 1. */
    static final double STEP = 0.7;
    static final double MORE = 0.3;
    /** Quiet ticks before it opens, and ticks it takes to open from the closest. */
    static final int HOLD = 20;
    static final int FADE = 80;

    private double level;
    private int quiet;

    /** One tick: {@code loud} if a loud act came in it. */
    void tick(boolean loud) {
        if (loud) {
            level = Math.min(1, Math.max(level + MORE, STEP));
            quiet = 0;
        } else if (++quiet > HOLD) {
            level = Math.max(0, level - 1.0 / FADE);
        }
    }

    double level() {
        return level;
    }
}
