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
    /** A veil is this much thinner than its cells either side along the way (blocks): its drawn thickness about. */
    public static final double PLUG_THIN = 0.2;
    /**
     * A shut plug or throat stands in the way this far either side of its middle (blocks), so that the eye of a player
     * pressed against it stays out of its blocks (the owner, 2026-11-28: «игрока не должно подпускать ровно настолько,
     * чтоб он не видел внутренность элемента»): they reach 0.89 off the middle at the most (64,000 drawn lumps
     * measured), the camera's near plane 0.1 past the eye, a player's half width 0.3.
     */
    public static final double PLUG_HALF = 0.7;
    /** The rock round a plug is smeared this many blocks off its cells at the most. */
    public static final int SMEAR_REACH = 4;
    /** A boil's box: this far out of its rock, this far either way across it (blocks). */
    public static final double BUD_OUT = 0.34, BUD_HALF = 0.3;
    /** A game time that never came: a part's moment that has not happened. */
    public static final int NEVER = -1_000_000;
    /** A plug shuts again over this long (ticks): fast, so one who let go of what held it open cannot run through it. */
    public static final double PLUG_CLOSE_TICKS = 12;
    /** A thing laid on a plate sinks into it over this long (ticks), holding the plate down meanwhile. */
    public static final double SWALLOW_TICKS = 160;

    /**
     * How far open a plug is at {@code now}, as ticks of its opening ({@link #PLUG_OPEN_TICKS} and on: open; a fifth
     * more: its rim's shreds gone too), negative while it is shut: it began to open at {@code opened} ({@link #NEVER}:
     * never) and to shut again at {@code closed} ({@link #NEVER}, or before it opened: not shutting). Shutting, it
     * grows back from its rim inward as it had withered open, faster.
     */
    public static double plugOpen(double now, int opened, int closed) {
        if (opened == NEVER) {
            return -1;
        }
        double full = 1.2 * PLUG_OPEN_TICKS;
        if (closed == NEVER || closed < opened) {
            return Math.max(0, Math.min(full, now - opened));
        }
        double left = Math.min(full, closed - opened) - Math.max(0, now - closed) * full / PLUG_CLOSE_TICKS;
        return left > 0 ? left : -1;
    }

    /** Where a cord's signal is at {@code since} ticks after it set out (blocks from its root; negative: none). */
    public static double signal(double since) {
        return since < 0 ? -1 : since / 20 * SIGNAL_SPEED;
    }

    private PartRules() {
    }
}
