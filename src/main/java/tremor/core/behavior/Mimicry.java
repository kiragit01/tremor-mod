package tremor.core.behavior;

/**
 * When the mimic plays back a sound it heard ({@code tremor.entity.Mimic}), as plain rules. Every number provisional.
 */
public final class Mimicry {
    /** It plays one back only once it has not heard a player for this long (ticks: 10 s)... */
    public static final int QUIET_TICKS = 200;
    /** ...and this long after the one before at least, and at most (ticks: 15 s, 40 s). */
    public static final int GAP_MIN = 300, GAP_MAX = 800;
    /** A sound is kept this long (ticks: 3 min) and played back no sooner than this after it was heard (5 s). */
    public static final int REMEMBERED = 3600, AGED = 100;
    /** It keeps this many sounds at most, the latest of each kind. */
    public static final int KEPT = 16;
    /** Played back this much lower than it was heard. */
    public static final float LOWER = 0.75f;
    /**
     * It stops this long (ticks) before it plays one back, its rustle dying down (else the rustle of its searching
     * drowns the sound: seen in game), and stands still this long in all (ticks) unless it hears a player first.
     */
    public static final int HUSH = 40, STILL = 80;

    private Mimicry() {
    }

    /**
     * Whether it plays one back now: it searches, it has not heard a player for {@code sincePlayer} ticks (at least
     * {@link #QUIET_TICKS}), and the one before was {@code sinceLast} ticks ago, at least {@code gap}.
     */
    public static boolean due(boolean searching, long sincePlayer, long sinceLast, long gap) {
        return searching && sincePlayer >= QUIET_TICKS && sinceLast >= gap;
    }

    /** The gap after one played back, from {@code r} in [0, 1). */
    public static long gap(double r) {
        return GAP_MIN + (long) (r * (GAP_MAX - GAP_MIN));
    }

    /** Whether a sound heard {@code age} ticks ago may be played back now. */
    public static boolean playable(long age) {
        return age >= AGED && age <= REMEMBERED;
    }

    /**
     * How loud it is played back, of the loudness it was heard at: four times, between half and full (a step is very
     * quiet: played back so it would hardly be heard through the ground).
     */
    public static float volume(float heard) {
        return Math.max(0.5f, Math.min(1, heard * 4));
    }
}
