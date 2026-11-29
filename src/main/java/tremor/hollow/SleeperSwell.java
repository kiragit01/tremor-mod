package tremor.hollow;

/**
 * How far a sleeper in the hollow's wall ({@link WallSleeper}) stands out of its wall, from the ticks since it woke
 * and since it last flinched ({@link SleeperEar}); the same numbers for its solid box (server and client) and its
 * drawn bulge. Everything eased: nothing pops. Plain Java.
 * <ul>
 *   <li>Asleep it breathes slowly in and out, {@value #ASLEEP} of a block out, by {@value #BREATH} of that.</li>
 *   <li>A flinch jerks it {@value #JERK} further out and back within {@value #FLINCH} ticks, and it holds its breath
 *       some {@value #HOLD_BREATH} ticks.</li>
 *   <li>Woken it swells across the way over {@value #RISE} ticks, holds {@value #HOLD}, sinks over {@value #SINK}:
 *       the way is shut some 4 seconds of its {@value #TOTAL}.</li>
 *   <li>Slack (sinking, then {@link SleeperEar#DEAF} ticks after it has sunk) it lies flush with its wall, no breath;
 *       over the last {@value #COME_BACK} ticks of it the breath comes back.</li>
 * </ul>
 */
public final class SleeperSwell {
    public static final int RISE = 10;
    public static final int HOLD = 64;
    public static final int SINK = 30;
    public static final int TOTAL = RISE + HOLD + SINK;
    /** One breath, in and out (ticks): slow. */
    public static final int BREATH_TICKS = 76;
    /** Asleep it stands out this far (blocks), swinging by this share of it with each breath. */
    public static final double ASLEEP = 0.34, BREATH = 0.45;
    /** A flinch: this much further out (blocks: 3 pixels) and back, within this many ticks; then the breath held. */
    public static final double JERK = 0.19;
    public static final int FLINCH = 8, HOLD_BREATH = 20;
    /** Swollen it reaches this much past the way's width, into the far wall, so that no gap is left. */
    public static final double OVERLAP = 0.3;
    /** Over the last ticks of its slack time its breath comes back. */
    public static final int COME_BACK = 20;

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

    /** How slack it is {@code sinceWoke} ticks after it woke, 0..1: from the start of the sink to its breath's return. */
    public static double slack(double sinceWoke) {
        double t = sinceWoke - RISE - HOLD;
        double end = SINK + SleeperEar.DEAF;
        if (t <= 0 || t >= end) {
            return 0;
        }
        return t < SINK ? smooth(t / SINK) : 1 - smooth((t - end + COME_BACK) / COME_BACK);
    }

    /** How far its breath is held {@code sinceFlinch} ticks after a flinch, 0..1. */
    static double held(double sinceFlinch) {
        if (sinceFlinch <= 0) {
            return 0;
        }
        double still = FLINCH + HOLD_BREATH;
        return sinceFlinch < 4 ? smooth(sinceFlinch / 4) : 1 - smooth((sinceFlinch - still) / 10);
    }

    /** How far out of its wall the flinch has jerked it {@code sinceFlinch} ticks after (blocks). */
    static double jerk(double sinceFlinch) {
        if (sinceFlinch <= 0 || sinceFlinch >= FLINCH) {
            return 0;
        }
        double s = Math.sin(Math.PI * sinceFlinch / FLINCH);
        return JERK * s * s;
    }

    /**
     * How far it stands out of its wall (blocks, from the wall's face) at game time {@code ticks}: its breath (phased
     * by {@code id}), a flinch {@code sinceFlinch} ticks ago, a waking {@code sinceWoke} ticks ago, over a way
     * {@code reach} blocks wide.
     */
    public static double out(double ticks, int id, double sinceWoke, double sinceFlinch, double reach) {
        double breath = ASLEEP * (1 + BREATH * (1 - held(sinceFlinch))
                * Math.sin(2 * Math.PI * ticks / BREATH_TICKS + id * 1.7));
        double rest = (breath + jerk(sinceFlinch)) * (1 - slack(sinceWoke));
        return rest + (reach + OVERLAP - rest) * share(sinceWoke);
    }

    static double smooth(double t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }
}
