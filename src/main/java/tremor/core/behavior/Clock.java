package tremor.core.behavior;

/**
 * When a tremor breaks a block that sounds by itself ({@code tremor.entity.Clocks}), as plain rules. A redstone clock
 * held it at a note block or a door for ever; the owner (2026-12-12, «Да, как советуешь»): a block whose noise has no
 * living cause, at which it found nobody through its whole peak, it breaks, as it breaks a jukebox.
 */
public final class Clock {
    /** It breaks such a block this near it (blocks), as a jukebox it came to. */
    public static final double CAME = 8;
    /** A player or a villager this near a block (blocks) as it sounds works it: a button, a lever, a plate by a door. */
    public static final double WORKED_NEAR = 8;
    /** A block a player or a villager worked is spared this long after (ticks: 5 min). */
    public static final int WORKED_TICKS = 6000;

    private Clock() {
    }

    /**
     * Whether a tremor whose peak of {@code peakTicks} has just run out, having reached nobody, breaks a block
     * {@code distance} blocks off that last sounded by itself {@code sinceSounded} ticks ago and that a player or a
     * villager last worked {@code sinceWorked} ticks ago ({@link Long#MAX_VALUE}: never): it sounded during the peak,
     * near it, and nobody worked it lately (a negative time, the clock turned back, spares it).
     */
    public static boolean breaks(double distance, long sinceSounded, long sinceWorked, long peakTicks) {
        return distance <= CAME && sinceSounded >= 0 && sinceSounded <= peakTicks && sinceWorked >= WORKED_TICKS;
    }
}
