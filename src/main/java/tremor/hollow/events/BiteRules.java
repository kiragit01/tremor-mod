package tremor.hollow.events;

/**
 * The bites of the hollow's mouths in the floor (the owner, 2026-11-28: the plate, to one who stands on it with
 * nothing to give, «кусает тебя тогда и ты типа теряешь неплохо так здоровья»; the trap, «случайно наступил и здоровье
 * сильно потратил, и чтоб активировать надо чет кинуть»): when each bites and how hard. Plain Java.
 */
public final class BiteRules {
    /** The plate bites one who has stood on it this long (ticks: 3 s), this hard (4 hearts), and then lets them through. */
    public static final int PLATE_STAND_TICKS = 60;
    public static final float PLATE_BITE = 8;
    /** The trap bites this hard (6 hearts) and lies shut this long after (ticks: 3 s, time to cross it) before it opens again. */
    public static final float TRAP_BITE = 12;
    public static final int TRAP_REST_TICKS = 60;

    private BiteRules() {
    }

    /** How long a player has stood on the plate, a tick on from {@code soFar}: stepping off starts it over. */
    public static int stood(int soFar, boolean on) {
        return on ? soFar + 1 : 0;
    }

    /** Whether the plate bites now: stood on long enough, once (it has not {@code bitten}), and not while it swallows a thing. */
    public static boolean plateBites(int stood, boolean bitten, boolean swallowing) {
        return !bitten && !swallowing && stood >= PLATE_STAND_TICKS;
    }

    /**
     * Whether the trap bites one standing on it at {@code now}: never once it has {@code sprung} on a thing thrown onto
     * it, and not while it lies shut after a bite ({@code bitAt}: when it last bit; none: {@link Long#MIN_VALUE}).
     */
    public static boolean trapBites(boolean sprung, long bitAt, long now, boolean stoodOn) {
        return stoodOn && !sprung && !resting(bitAt, now);
    }

    /** Whether the trap lies shut after a bite at {@code now}. */
    public static boolean resting(long bitAt, long now) {
        return bitAt != Long.MIN_VALUE && now - bitAt < TRAP_REST_TICKS;
    }
}
