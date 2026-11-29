package tremor.hollow.level;

/**
 * The time a hollow of several hearts adds (the user, 2026-11-20: "каждое разбитое добавляет время"): each heart
 * broken while others are left grants some seconds, taken in over {@value #RAMP_TICKS} ticks rather than at once, so
 * neither the clock nor the bar jumps. The time left is counted against the time given on arrival: what is added
 * fills the bar by its share of that (10 s of 60 a sixth of it), and may fill it over the top. The closing keeps to the clock: it goes as far as a hollow of one heart would have closed by the same share
 * of its time used, so time added holds it (until the clock catches up again) and then slows it, never turns it back,
 * and by the end of the clock it has closed exactly as far as with one heart. Plain Java.
 */
public final class HeartClock {
    /** Most hearts a hollow has (the owner, 2026-11-26: four; it was three). */
    public static final int MAX_HEARTS = 4;

    /**
     * Hearts of the hollow of a tremor of {@code mass} (merged ones): as many, 1 to {@value #MAX_HEARTS} (a huge one,
     * when it swallows into the hollow, has the most); always one if {@code byMass} is off.
     */
    public static int hearts(int mass, boolean byMass) {
        return byMass ? Math.max(1, Math.min(MAX_HEARTS, mass)) : 1;
    }

    /**
     * A hollow of the most hearts is copied at least this far around (blocks; 81 wide): four ways of 40 to 60 steps,
     * each in its own end, found no room in the 65-block copy in nearly half the places (the owner, 2026-11-26: four
     * the most; in the planner's test places all four fitted in 36 of 64 there, in 64 of 64 in this one).
     */
    public static final int MOST_HEARTS_RADIUS = 40;

    /**
     * A hollow of three hearts is copied at least this far around (blocks; 73 wide): in the 65-block copy the third
     * way found no room in 4 of the planner's 24 test places, a hollow of two hearts for three shards (the owner,
     * 2026-11-29: «почему на 3 осколка тоже 2 сердца»); in this one in none.
     */
    public static final int THREE_HEARTS_RADIUS = 36;

    /** The copy's horizontal radius for a hollow of {@code hearts}: {@code radius} (the config's), wider for 3 and 4. */
    public static int radius(int radius, int hearts) {
        return Math.max(radius, hearts >= MAX_HEARTS ? MOST_HEARTS_RADIUS : hearts == 3 ? THREE_HEARTS_RADIUS : 0);
    }

    /** Added time is taken in over this many ticks (a second). */
    public static final int RAMP_TICKS = 20;

    /** Ticks granted so far, and taken in so far (up to granted). */
    private double granted;
    private double taken;
    /** Ticks taken in each tick while some are still to come. */
    private double rate;
    /** Ticks of one heart's clock the closing has gone so far ({@link #pace}). */
    private double closing;
    /** The last pace. */
    private double pace = 1;

    /** Grants {@code seconds} more (nothing for 0 or less). */
    public void grant(double seconds) {
        if (seconds <= 0) {
            return;
        }
        granted += seconds * 20;
        rate = Math.max(rate, (granted - taken) / RAMP_TICKS);
    }

    /** One game tick: takes in some of what is still to come. */
    public void tick() {
        if (taken < granted) {
            taken = Math.min(granted, taken + rate);
        }
        if (taken >= granted) {
            rate = 0;
        }
    }

    /** Whether added time is still being taken in. */
    public boolean ramping() {
        return taken < granted;
    }

    /** Seconds added so far (taken in). */
    public double addedSeconds() {
        return taken / 20;
    }

    /**
     * The time left after {@code ticks} of play with {@code baseSeconds} given (0 or less: no limit, always 1), as a
     * share of the time given: 1 on arrival, 0 when it has run out, over 1 while more was added than used.
     */
    public double breath(long ticks, double baseSeconds) {
        if (baseSeconds <= 0) {
            return 1;
        }
        return Math.max(0, (baseSeconds * 20 + taken - ticks) / (baseSeconds * 20));
    }

    /**
     * Once a tick, after {@link #tick}: how fast the closing goes this tick against a hollow of one heart (0 .. 1),
     * after {@code ticks} of play with {@code baseSeconds} given: as fast as one heart's would, but never beyond where
     * one heart's would have got by the same share of its time used.
     */
    public double pace(long ticks, double baseSeconds) {
        double due = baseSeconds <= 0 ? ticks : ticks * baseSeconds * 20 / (baseSeconds * 20 + taken);
        pace = Math.max(0, Math.min(1, due - closing));
        closing += pace;
        return pace;
    }

    /** The last {@link #pace}. */
    public double pace() {
        return pace;
    }
}
