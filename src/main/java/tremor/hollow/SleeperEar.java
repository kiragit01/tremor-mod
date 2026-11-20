package tremor.hollow;

/**
 * How a sleeper in the hollow's wall ({@link WallSleeper}) answers what it hears: two rings. Sneaking makes no sound,
 * so it is never heard: sneaking past is the right move.
 * <ul>
 *   <li>A walking step in the outer ring ({@value #INNER} to {@value #OUTER} blocks) only makes it FLINCH: the bulge
 *       jerks out a little and back, a dry click, a puff of the wall's dust, and it holds its breath a moment. Any
 *       number of them; it never wakes from these. The hint to start sneaking.</li>
 *   <li>A walking step within {@value #INNER} blocks, or anything loud (a landing, a sprinting step, a block broken),
 *       WAKES it at once: it swells and shuts the way ({@link SleeperSwell}).</li>
 *   <li>Once it has sunk back it is slack and deaf for {@value #DEAF} ticks, so the one who was shut out walks past
 *       instead of waking it again a moment later.</li>
 * </ul>
 * Plain Java; one instance per sleeper, on the server.
 */
public final class SleeperEar {
    /** The rings (blocks, from where the sound was made to the middle of the bulge). */
    public static final double INNER = 4, OUTER = 7;
    /** Sounds closer together than this (ticks) are one (a landing makes more than one vibration). */
    public static final int MERGE = 4;
    /** Slack and deaf this long after it has sunk back (ticks). */
    public static final int DEAF = 60;
    private static final long NEVER = -1_000_000;

    public enum Answer {
        NONE, FLINCH, WAKE
    }

    private long flinched = NEVER, wokeAt = NEVER;

    /** A sound made at {@code made}, {@code blocks} from it ({@code loud}: a loud act): what it does. */
    public Answer hear(long made, double blocks, boolean loud) {
        if (made < wokeAt + SleeperSwell.TOTAL + DEAF || blocks > OUTER) {
            return Answer.NONE; // swollen, or slack and deaf, or out of hearing
        }
        if (loud || blocks <= INNER) {
            wokeAt = made;
            return Answer.WAKE;
        }
        if (made - flinched < MERGE) {
            return Answer.NONE;
        }
        flinched = made;
        return Answer.FLINCH;
    }

    public long wokeAt() {
        return wokeAt;
    }
}
