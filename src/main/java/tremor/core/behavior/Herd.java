package tremor.core.behavior;

/**
 * When an animal runs from a tremor that hunts or is at its peak ({@code tremor.entity.Herds}), as plain rules. Every
 * number provisional.
 */
public final class Herd {
    /**
     * An animal this near it (blocks) senses it: farther than a player hears its rustle (40 blocks), so the animals
     * run before the player hears anything.
     */
    public static final double SENSE = 48;
    /** It runs this long (ticks: 5 s)... */
    public static final int FLEE_TICKS = 100;
    /**
     * ...and runs again only this long (ticks: 30 s) after it began to run, if it is still near: a warning to the
     * player, not a feast on his farm (the owner, 2026-12-12, «Да, как советуешь»: 15 s made a hunt take 22 of 60).
     */
    public static final int AGAIN_TICKS = 600;

    private Herd() {
    }

    /**
     * Whether an animal {@code distance} blocks from the tremor, which began to run {@code sinceRan} ticks ago
     * ({@link Long#MAX_VALUE}: never; negative: the clock turned back, as never), begins to run now.
     */
    public static boolean flees(double distance, long sinceRan) {
        return distance <= SENSE && !remembered(sinceRan);
    }

    /** Whether an animal that began to run {@code sinceRan} ticks ago is running still. */
    public static boolean running(long sinceRan) {
        return sinceRan >= 0 && sinceRan < FLEE_TICKS;
    }

    /** Whether it is too soon for an animal that began to run {@code sinceRan} ticks ago to run again. */
    public static boolean remembered(long sinceRan) {
        return sinceRan >= 0 && sinceRan < AGAIN_TICKS;
    }
}
