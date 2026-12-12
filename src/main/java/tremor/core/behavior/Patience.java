package tremor.core.behavior;

/**
 * The patient one ({@link Trait#PATIENT}; the owner, 2026-12-10, «Терпеливая»: «Потеряв тебя, не уходит, а затихает
 * прямо под местом последнего звука и ждёт несколько минут»): having lost the player, it goes to the last sound's
 * place and lies in wait there as an ambush does, its hill almost flat ({@code tremor.entity.TremorMind}), as plain
 * rules. Every number provisional.
 */
public final class Patience {
    /** It waits this long (ticks: 3 min)... */
    public static final int WAIT_TICKS = 3600;
    /** ...having gone to the place this long at most (ticks: 30 s); then it waits where it is. */
    public static final int GO_TICKS = 600;
    /**
     * It lost the player when its search ran out, or when it calmed down out of its hunt having heard a player within
     * this long (ticks: 1 min): the anger of a hunt mostly ebbs before its search is over.
     */
    public static final int LOST_TICKS = 1200;
    /**
     * A player's sound or a thrown thing heard this near (blocks, across) to where it waits springs it: up to the top of
     * its anger, it goes for that sound (a proposal, a question to the owner). A mob's it lets be.
     */
    public static final double NEAR = 12;

    private Patience() {
    }

    /** Whether a sound heard {@code across} blocks from where it waits, a mob's or not, springs it. */
    public static boolean springs(boolean mob, double across) {
        return !mob && across <= NEAR;
    }

    /** Whether it has waited its time, {@code waited} ticks so far. */
    public static boolean over(long waited) {
        return waited >= WAIT_TICKS;
    }
}
