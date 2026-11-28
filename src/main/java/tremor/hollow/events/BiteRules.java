package tremor.hollow.events;

/**
 * The bites of the hollow's mouths in the floor, its traps (the owner, 2026-11-28: «случайно наступил и здоровье
 * сильно потратил, и чтоб активировать надо чет кинуть»): when one bites and how hard. Plain Java.
 */
public final class BiteRules {
    /** The trap bites this hard (6 hearts) and lies shut this long after (ticks: 3 s, time to cross it) before it opens again. */
    public static final float TRAP_BITE = 12;
    public static final int TRAP_REST_TICKS = 60;
    /** It begins to open again this long after a bite (ticks), wide open 20 later: as the clients draw it. */
    public static final int TRAP_OPENS_TICKS = TRAP_REST_TICKS - 22;

    private BiteRules() {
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
