package tremor.core.behavior;

/**
 * The rules of the trap for tremors (a prototype for 2.0, the owner's design of 2026-11-15): a thumper strikes the
 * ground over a node, and the strike passes into the node through the body of a tremor pressed against it, which is
 * the key and is pulled in. The node holds tremors counted by mass ({@code items.nodeCapacity} places); a merged one is
 * torn off piece by piece, a strike a piece; a huge one does not fit and breaks the thumper. Nearly full, a node may
 * spill a tremor back out on a catch; overfull, it bursts, and broken (not dug out with Silk Touch) it bursts as
 * strongly as what it holds. Plain Java; every number provisional.
 */
public final class TrapRules {
    /** A tremor this heavy (a huge one) does not fit: the strike through it breaks the thumper. */
    public static final int HUGE = Mass.HUGE;
    /** From this share of its places a node is nearly full... */
    static final double NEARLY = 0.75;
    /** ...and a catch then spills one tremor back out with this chance (on every catch it could never overfill). */
    static final double SPILL_CHANCE = 0.5;
    /** The look's stages: 0 empty, 1 to this by quarters of the places. */
    public static final int STAGES = 4;
    /** A burst of less than half the places leaves no crater; from half, one of this radius (blocks)... */
    static final int CRATER_LEAST = 2;
    /** ...growing this much a place-share over half, to at most this. */
    static final double CRATER_GROWTH = 8;
    static final int CRATER_MOST = 7;
    /**
     * A node that went over what it holds bursts into a rift instead of a crater (the owner, 2026-11-15: "an overfull
     * node bursts into a rift"): this many blocks long for every tremor it held, at least and at most this long.
     */
    // The owner, 2026-11-22: the rift of a node's burst far bigger (it was 2.5 a tremor, 12 to 60: 23 at 9), then a
    // little longer and wider still: 150 for a node of 8 bursting at 9. 2.6 times as wide as an Awakening's (it was 1.4):
    // as in the film of the nine waves he took into 2.6.0 (2026-12-25).
    static final double RIFT_PER_HELD = 17;
    static final int RIFT_LEAST = 110;
    public static final int RIFT_MOST = 150;
    public static final double RIFT_WIDE = 2.6;
    /** The oil round a node holding anything reaches this far (blocks), and this much more by how full it is. */
    static final double POOL_LEAST = 0.8, POOL_GROWTH = 2.7;
    /** Cracks reach this far from the node (blocks), and this much more by how full it is. */
    static final double CRACK_LEAST = 1.5, CRACK_GROWTH = 3.5;
    /** Ticks between two beats of a node, by stage: the fuller, the faster. */
    private static final int[] BEAT_TICKS = {64, 48, 32, 16, 10};
    /** A carried node nearly full is heard this loud at full (a step is 3, a door 14). */
    static final double HUM_LOUDNESS = 8;
    /**
     * A thumper's stroke (ticks): its collar lifts on the rod at one speed (a ratchet click every {@code CLICK}),
     * hangs, falls onto the block under it (the blow) and settles back from under its rest.
     */
    public static final int LIFT = 26, HANG = 4, FALL = 2, SETTLE = 2, CLICK = 5;
    /** From a stroke's start to its blow (ticks). */
    public static final int BLOW = LIFT + HANG + FALL;
    /**
     * A thumper beating on without a break this long (ticks: 3 minutes) calls a tremor up out of the ground every
     * {@link #CALL_EVERY} ticks (2 minutes), {@link #CALL_LEAST}..{@link #CALL_MOST} blocks off, as long as the level
     * holds fewer than it may (the owner, 2026-11-22: so that there is no reason to leave it on for good, a farm).
     */
    public static final int CALL_AFTER = 3 * 60 * 20, CALL_EVERY = 2 * 60 * 20;
    public static final double CALL_LEAST = 28, CALL_MOST = 40;
    /** Strokes this far apart (ticks) or nearer are one beating on; a longer gap starts it anew. */
    public static final int CALL_GAP = 60;
    /** How high the collar lifts, and how far under its rest the blow drives it (model pixels). */
    static final double TRAVEL = 8, SINK = 2;

    /** What a strike does to the tremor pressed against the node. */
    public enum Strike {
        /** A huge one: it does not fit, and the thumper breaks. */
        BREAK,
        /** A merged one: one tremor is torn off it into the node, it keeps the rest. */
        TEAR,
        /** One tremor: pulled in whole. */
        PULL
    }

    /** What a catch does to the node, as it holds {@code held} after it. */
    public enum Catch {
        HELD,
        /** One tremor comes back out. */
        SPILL,
        /** Every tremor comes out and the ground tears. */
        BURST
    }

    private TrapRules() {
    }

    /** What a strike through a tremor of {@code mass} does. */
    public static Strike strike(int mass) {
        return mass >= HUGE ? Strike.BREAK : mass > 1 ? Strike.TEAR : Strike.PULL;
    }

    /** What a node of {@code capacity} places holding {@code held} after a catch does; {@code roll} is 0..1 at random. */
    public static Catch afterCatch(int held, int capacity, double roll) {
        if (held > capacity) {
            return Catch.BURST;
        }
        return nearlyFull(held, capacity) && roll < SPILL_CHANCE ? Catch.SPILL : Catch.HELD;
    }

    /** Whether a node holding {@code held} of {@code capacity} is nearly full (it spills, a carried one hums). */
    public static boolean nearlyFull(int held, int capacity) {
        return held > 0 && held >= Math.ceil(capacity * NEARLY);
    }

    /** The look's stage: 0 empty, 1 to {@link #STAGES} by quarters. */
    public static int stage(int held, int capacity) {
        return held <= 0 ? 0 : Math.min(STAGES, Math.max(1, (int) Math.ceil(STAGES * held / (double) capacity)));
    }

    /** A comparator by the node, as by a composter: 0 empty, 15 full, at least 1 for one held. */
    public static int comparator(int held, int capacity) {
        return held <= 0 ? 0 : Math.max(1, Math.min(15, (int) Math.round(15.0 * held / capacity)));
    }

    /** The radius (blocks) of the crater a burst of {@code held} leaves; 0 for none (under half the places). */
    public static int craterRadius(int held, int capacity) {
        double share = held / (double) capacity;
        return share < 0.5 ? 0 : (int) Math.min(CRATER_MOST, Math.round(CRATER_LEAST + CRATER_GROWTH * (share - 0.5)));
    }

    /**
     * The length (blocks) of the rift the burst of a node holding {@code held} of {@code capacity} opens through its
     * place; 0 for none: only one that went over its capacity, a lesser burst leaves its crater ({@link #craterRadius}).
     */
    public static int riftLength(int held, int capacity) {
        return held <= capacity ? 0 : (int) Math.max(RIFT_LEAST, Math.min(RIFT_MOST, Math.round(RIFT_PER_HELD * held)));
    }

    /** How far the oil round the node reaches (blocks); 0 while it is empty. */
    public static double poolRadius(int held, int capacity) {
        return held <= 0 ? 0 : POOL_LEAST + POOL_GROWTH * Math.min(1, held / (double) capacity);
    }

    /**
     * The crack (vanilla's 0 to 9) on a block {@code distance} from the node, which has its own {@code chance} (0..1,
     * kept for the block), the node {@code share} full; -1 for none. Blocks crack in a random order, nearer first, and
     * their cracks deepen as it fills.
     */
    public static int crack(double share, double distance, double chance) {
        if (distance > CRACK_LEAST + CRACK_GROWTH * share) {
            return -1;
        }
        double depth = (share - 0.1 - 0.4 * chance) * 12 - 0.8 * distance;
        return depth < 0 ? -1 : (int) Math.min(9, depth);
    }

    /** Ticks between two beats of a node at {@code stage}. */
    public static int beatTicks(int stage) {
        return BEAT_TICKS[Math.max(0, Math.min(STAGES, stage))];
    }

    /** How loud a carried node is heard every so often; 0 unless it is nearly full. */
    public static double humLoudness(int held, int capacity) {
        return nearlyFull(held, capacity) ? HUM_LOUDNESS * Math.min(1, held / (double) capacity) : 0;
    }

    /** The collar's height over its rest (model pixels) {@code ticks} after its stroke began; 0 before and after it. */
    public static double collar(double ticks) {
        if (!(ticks > 0) || ticks >= BLOW + SETTLE) {
            return 0;
        }
        if (ticks < LIFT) {
            return TRAVEL * ticks / LIFT;
        }
        if (ticks < LIFT + HANG) {
            return TRAVEL;
        }
        if (ticks < BLOW) {
            double f = (ticks - LIFT - HANG) / FALL; // falling, faster and faster
            return TRAVEL - (TRAVEL + SINK) * f * f;
        }
        return -SINK * (1 - (ticks - BLOW) / SETTLE);
    }
}
