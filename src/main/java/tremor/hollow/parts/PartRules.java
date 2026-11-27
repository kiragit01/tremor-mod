package tremor.hollow.parts;

/**
 * The paces and sizes of the hollow's parts (a mock of the look, {@link HollowParts}), shared by the server, which
 * times what happens, and the clients, which draw it. Plain Java.
 */
public final class PartRules {
    /** A boil bursts at this many strokes of the hand: about a second of striking. */
    public static final int BURST_HITS = 3;
    /** It flinches for this long after a stroke, and bursts over this long (ticks). */
    public static final double FLINCH_TICKS = 7, BURST_TICKS = 10;
    /** The slack runs along a cut cord this fast, and a signal along a living one (blocks a second): the eye follows. */
    public static final double SLACK_SPEED = 5, SIGNAL_SPEED = 6;
    /** A cord withers this long behind the slack's front (ticks). */
    public static final double WITHER_TICKS = 26;
    /** A plug withers open over this long (ticks); it is walked through from this long after it let go. */
    public static final double PLUG_OPEN_TICKS = 30, PLUG_PASS = 20;
    /** A plug is this much thinner than its cells either side along the way (blocks): its drawn thickness about. */
    public static final double PLUG_THIN = 0.2;
    /** The rock round a plug is smeared this many blocks off its cells at the most. */
    public static final int SMEAR_REACH = 4;
    /** A boil's box: this far out of its rock, this far either way across it (blocks). */
    public static final double BUD_OUT = 0.34, BUD_HALF = 0.3;

    private PartRules() {
    }
}
