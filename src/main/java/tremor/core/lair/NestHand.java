package tremor.core.lair;

/**
 * A hand down a main nest's mouth for its heart (the owner, 2026-12-10, on «вместо удара вырывать сердце голой рукой.
 * Держишь кнопку секунду, а если бутон сомкнётся раньше, он хватает за руку»: «это звучит крайне интересно»; 2026-12-22:
 * «можешь кстати наверное и агента на хват руки от гнезда в логове отправить»; 2026-12-25: «вместо дефолт убийства вот
 * сделать эту крутую анимацию»): the attack or the use key held, whatever is in the main hand (with something in it the off
 * arm goes), the arm goes down on the heart ({@link #REACH}) and draws it by jerks ({@link #drawn}) on strands of its own flesh
 * that part one by one ({@link #PARTS}), till it tears out ({@link #TEARS}). Let go before, it sinks back. The nest's
 * out-breath is the clock ({@link #next}): its petals clenching first, on the in-breath or because something angered it,
 * catch the arm and squeeze it ({@link #squeezes}) till they are struck open ({@link #LIFE}) or its strand has come for
 * the legs ({@link #HOLDS}). Plain Java: the server keeps it ({@code tremor.lair.NestHands}), every client draws it from the
 * same times ({@code tremor.client.lair.NestReach}).
 */
public final class NestHand {
    /** What a hand at a nest does: none there, pulling, let go and leaving, out with the heart, caught, out of the bud's hold. */
    public static final int NONE = 0, PULLS = 1, LEAVES = 2, TORN = 3, CAUGHT = 4, FREED = 5;
    /** Told with what it does ({@code TremorNestHeartPayload}): it is the off arm; the heart it has torn out is its owner's to keep. */
    public static final int OFF = 16, KEPT = 32;
    /** An arm reaches the heart from this near the nest's middle (blocks across: at the rim, a step off at the most). */
    public static final double RIM = 1.2;
    /** The arm is down on the heart after this long (ticks), and has torn it out once held this long in all (1.1 s). */
    public static final int REACH = 5, TEARS = 22;
    /**
     * A hand this near to tearing it out (ticks) as the breath turns still does: over a network the server hears of the
     * key a moment late, and it was in time for the one who holds it.
     */
    public static final int LATE = 3;
    /** Its client tells of the key held every other tick; not heard of for this long (ticks), it has let go. */
    public static final int SILENT = 8;
    /** The heart gives at these ticks from the press, by this much of the whole each: three jerks, the last the hardest. */
    public static final int[] JERKS = {8, 13, 18};
    private static final double[] GIVES = {0.28, 0.30, 0.42};
    /** The strands it hangs on part one by one (ticks from the press), the last two as it tears out. */
    public static final double[] PARTS = {13.3, 14.4, 18.2, 19.1, 20.3, TEARS, TEARS + 0.6};
    /** Torn out it beats in the hand at these ticks, slower and slower, then crumbles from {@link #CRUMBLES} on. */
    public static final int[] BEATS = {3, 12, 23, 37};
    public static final int CRUMBLES = 48;
    /**
     * Theirs to keep, it neither dries nor crumbles (the owner, 2026-12-28: «странно что рассыпалось а сердце дали»): its last
     * beat over, the hand takes it away whole from {@link #TAKEN} on ({@link #taken}). By {@link #GONE} either is over: the
     * world is heard as the creature hears it, and the heart kept is in the inventory.
     */
    public static final int TAKEN = 43, GONE = CRUMBLES + 4;
    /** Caught, it is squeezed for half a heart first after this long, then this often (ticks). */
    public static final int SQUEEZE_FIRST = 10, SQUEEZE_EVERY = 20;
    /** Not out of the petals after this long (ticks: 3 s), its strand comes for their legs; never held longer than this in all. */
    public static final int HOLDS = 60, HELD_MOST = 200;
    /** The petals' life by a weapon's damage (three swings of an iron sword), a bare hand's and shears' own strokes. */
    public static final double LIFE = 16;
    public static final int HAND = 3, SHEARS = 1;
    /** Let go, it angers the nest as one sneaking step heard; caught, as a stroke at its heart. */
    public static final double LET_GO_ANGER = 0.04, CAUGHT_ANGER = 0.1;

    private NestHand() {
    }

    /**
     * What a hand that has pulled for {@code held} ticks does now: {@link #LEAVES}, no longer {@code kept} at it (the key
     * let go, something taken in that hand, gone from the rim); {@link #TORN}, held long enough; {@link #CAUGHT}, the nest breathing in
     * ({@code breath} under a half, {@link NestBreath#breath}; begun too late for this out-breath) or {@code angered} since
     * the hand went in; else it pulls on.
     */
    public static int next(long held, double breath, boolean angered, boolean kept) {
        if (!kept) {
            return LEAVES;
        }
        if (held >= TEARS) {
            return TORN;
        }
        return angered || breath < 0.5 && held < TEARS - LATE ? CAUGHT : PULLS;
    }

    /**
     * How far the heart is drawn out of its bed after {@code held} ticks (0 .. 1, about to tear; a little past either as it
     * springs): it gives at each of {@link #JERKS}, at once and too far, and settles.
     */
    public static double drawn(double held) {
        double out = 0;
        for (int j = 0; j < JERKS.length; j++) {
            double t = held - JERKS[j];
            out += t <= 0 ? 0 : GIVES[j] * (1 - Math.exp(-t / 1.3) * Math.cos(1.6 * t));
        }
        return out;
    }

    /** How hard it is being jerked after {@code held} ticks (0 .. 1): at once at each jerk, gone in a few ticks. */
    public static double jerk(double held) {
        double most = 0;
        for (int at : JERKS) {
            double t = held - at;
            most = Math.max(most, t <= 0 ? 0 : t < 1 ? t : Math.exp(-(t - 1) / 1.6));
        }
        return most;
    }

    /** How far the hand has taken the heart it keeps away, {@code t} ticks after it tore it out (0 .. 1, out of sight). */
    public static double taken(double t) {
        double k = Math.max(0, Math.min(1, (t - TAKEN) / (GONE - TAKEN)));
        return k * k * (3 - 2 * k);
    }

    /** Whether a hand caught for {@code t} ticks is squeezed on this one. */
    public static boolean squeezes(long t) {
        return t >= SQUEEZE_FIRST && (t - SQUEEZE_FIRST) % SQUEEZE_EVERY == 0;
    }

    /** How hard the petals tighten round a hand caught for {@code t} ticks (0 .. 1): up at each squeeze, easing off till the next. */
    public static double squeeze(double t) {
        if (t < SQUEEZE_FIRST - 2) {
            return 0;
        }
        double since = (t - SQUEEZE_FIRST + 2) % SQUEEZE_EVERY;
        double up = Math.min(1, since / 3);
        return up * up * (3 - 2 * up) * (since < 3 ? 1 : Math.exp(-(since - 3) / 5));
    }
}
