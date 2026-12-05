package tremor.hollow.events;

/**
 * The bites of the hollow's mouths in the floor, its traps (the owner, 2026-11-28: «случайно наступил и здоровье
 * сильно потратил, и чтоб активировать надо чет кинуть»): when one bites and how hard. Plain Java.
 */
public final class BiteRules {
    /** The trap bites this hard (6 hearts) and lies shut this long after (ticks: 3 s, time to cross it) before it opens again. */
    public static final float TRAP_BITE = 12;
    public static final int TRAP_REST_TICKS = 60;
    /**
     * Sprung, its jaws first draw back and quiver this long (ticks), then close this long, fast and eased, and meet at
     * the end of it, where the bite lands; past it they overshoot a little and settle (the owner, 2026-12-04: «анимация
     * капкана слишком резко сжимается, или когда предмет кидаешь он будто сразу пасть сжимает»).
     */
    public static final int TRAP_WINDUP_TICKS = 5, TRAP_CLOSE_TICKS = 4, TRAP_MEET_TICKS = TRAP_WINDUP_TICKS + TRAP_CLOSE_TICKS;
    /** It begins to open again this long after it is sprung (ticks), wide open 20 later: as the clients draw it. */
    public static final int TRAP_OPENS_TICKS = TRAP_MEET_TICKS + TRAP_REST_TICKS - 22;

    private BiteRules() {
    }

    /**
     * Whether the trap bites one standing on it at {@code now}: never once it has {@code sprung} on a thing thrown onto
     * it, and not while it lies shut after a bite ({@code bitAt}: when it last bit; none: {@link Long#MIN_VALUE}).
     */
    public static boolean trapBites(boolean sprung, long bitAt, long now, boolean stoodOn) {
        return stoodOn && !sprung && !resting(bitAt, now);
    }

    /** Whether the trap, sprung by a step at {@code bitAt}, is still closing or lies shut after its bite at {@code now}. */
    public static boolean resting(long bitAt, long now) {
        return bitAt != Long.MIN_VALUE && now - bitAt < TRAP_MEET_TICKS + TRAP_REST_TICKS;
    }

    /**
     * How shut the jaws are {@code t} ticks after the trap is sprung: 0 open, 1 met; below 0 drawn back, over 1 the
     * overshoot. Drawn back and quivering through the build-up, closing faster and faster, met at
     * {@link #TRAP_MEET_TICKS}, a little past and settled some 10 ticks later.
     */
    public static double trapShut(double t) {
        if (t <= 0) {
            return 0;
        }
        if (t < TRAP_WINDUP_TICKS) {
            double u = t / TRAP_WINDUP_TICKS;
            return -0.3 * u * u * (3 - 2 * u) + 0.08 * Math.sin(t * 2.4) * Math.sin(Math.PI * u);
        }
        if (t < TRAP_MEET_TICKS) {
            double u = (t - TRAP_WINDUP_TICKS) / TRAP_CLOSE_TICKS;
            return -0.3 + 1.4 * u * u;
        }
        double s = t - TRAP_MEET_TICKS;
        return 1 + 0.1 * Math.cos(s * 1.1) * Math.exp(-s / 2.5);
    }
}
