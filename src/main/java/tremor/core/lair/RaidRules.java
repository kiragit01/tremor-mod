package tremor.core.lair;

/**
 * The raid of a lair in the world ({@code tremor.lair.WorldLairs}), plain Java: its waves, which follow the player's
 * own work at the grip on the heart ({@link Grip}; the owner, 2026-11-21). Touched, the heart thumps, and a while
 * later the first wave comes: small ones let out of the sleepers one after another; a while after its last one, a
 * crack opens down a finger of the grip; that finger broken away, the next wave comes, a wave a finger; the last
 * finger gone, the node falls out. Nothing goes on by itself while the player waits but the small ones already out,
 * and one now and then while a crack stands open ({@link #TRICKLE_EVERY}).
 * Ticks are counted from a wave's start. Every number provisional.
 */
public final class RaidRules {
    /** The first wave comes this long after the touch, each next one this long after a finger broke away (ticks). */
    public static final int LEAD_TICKS = 8 * 20, NEXT_TICKS = 3 * 20;
    /** Within a wave a small one comes out of a sleeper this often (ticks). */
    public static final int RELEASE_GAP = 26;
    /** A wave's crack opens this long after its last small one came out (ticks). */
    public static final int WAVE_REST = 5 * 20;
    /**
     * Between waves the sleepers are not wholly quiet (the owner, 2026-11-22: nobody should stand idle at the grip):
     * while a crack stands open, a small one comes out about every TRICKLE_EVERY ticks (and up to TRICKLE_MORE more by
     * chance), one at a time ({@link #surge}: one alone, more with more players), and goes for the nearest player.
     */
    public static final int TRICKLE_EVERY = 8 * 20, TRICKLE_MORE = 4 * 20;
    /** No more small ones are about than this at once: a release while so many are out waits for the next one. */
    public static final int MAX_ALIVE = 7;
    /**
     * More players in the raid, more small ones (the owner, 2026-11-21): each player more in it as a wave begins adds
     * MORE_EACH of one player's wave, counted up to CROWD players; they come out as much the quicker (a wave takes as
     * long as alone) and as many more may be about at once.
     */
    public static final double MORE_EACH = 0.5;
    public static final int CROWD = 4;
    /**
     * A lair grows stronger with each raid on it that failed, nobody left at its heart (the owner, 2026-11-21: a death in
     * the raid is no free retry): its waves FAILED_EACH bigger for each, counted up to FAILED_MOST, let out as much the
     * quicker; and one finger more on its grip for each, up to MORE_FINGERS (a wave a finger). Its heart taken, the
     * count is gone.
     */
    public static final double FAILED_EACH = 0.25;
    public static final int FAILED_MOST = 4, MORE_FINGERS = 2;
    /** The heart's stages, as the node's look ({@code TrapRules.STAGES}): 0 asleep, the last with three fingers gone. */
    public static final int STAGES = 4;
    /**
     * A small one mending the grip climbs onto the finger out of its foot over LATCH_TICKS, mends a point over
     * MEND_TICKS, and drops off back into the floor over DROP_TICKS; a crack mended shut opens again REOPEN_TICKS after
     * the last small one left it.
     */
    public static final int LATCH_TICKS = 10, MEND_TICKS = 30, DROP_TICKS = 10, REOPEN_TICKS = 4 * 20;
    /**
     * A point of a crack bursts at the HITS-th stroke of an iron pickaxe, the HITS_HARD-th of a diamond or netherite one
     * (the owner, 2026-11-21: three, each breaking it further; then iron at least, diamond two, so that a fresh player
     * with a wooden pickaxe cannot take a heart); a weaker pickaxe glances off it. A stroke cracks it CRACKED / its
     * strokes parts of CRACKED, so strokes of either add up; struck no more for EASE_TICKS, its cracking eases back an
     * iron stroke's worth.
     */
    public static final int HITS = 3, HITS_HARD = 2, CRACKED = 6, EASE_TICKS = 3 * 20;
    /**
     * Nobody at the grip (every player farther than AWAY blocks across from the heart, or higher than SURFACE_HEIGHT
     * over its cave's floor), a small one feeds a finger broken away back: it clings to the stone claw FEED_TICKS (a
     * mend's step is MEND_TICKS) and the finger stands again at its last stage, one point from broken.
     */
    public static final int FEED_TICKS = 60;
    public static final double AWAY = 6;

    // ---- a mini tremor ----
    /**
     * It comes up out of the ground for a moment when its player is this near (blocks across) and this near up or down;
     * never where a player is: with a whole cell between its own and any cell a player's box takes (the owner: no
     * blocks rise into or round a player), making for a spot RISE_AT from its player to come up at, and from there its
     * flesh lunges at them.
     */
    public static final double SURFACE_REACH = 3.0, SURFACE_HEIGHT = 2.5, RISE_AT = 2.3;
    public static final int GAP_CELLS = 2;
    /** Up for this long (ticks): rising over the first RISE_TICKS, sinking over the last SINK_TICKS. */
    public static final int UP_TICKS = 26, RISE_TICKS = 6, SINK_TICKS = 7;
    /** It bites at this tick of its rise, a player this near (blocks); it can be struck from HIT_FROM until HIT_UNTIL. */
    public static final int BITE_AT = 9, HIT_FROM = 3, HIT_UNTIL = UP_TICKS - 4;
    public static final double BITE_REACH = 2.9;
    /** Under the ground again it rests this long and up to as much more by chance before it comes up again (ticks). */
    public static final int REST_TICKS = 30;
    /** It crawls this fast in the ground (blocks a tick), a little faster each wave. */
    public static final double MINI_SPEED = 0.095, MINI_SPEED_WAVE = 0.008;
    /** Struck, it bursts over this many ticks (its blocks fly apart and shrink), then it is gone. */
    public static final int BURST_TICKS = 8;

    // ---- the way out ----
    /**
     * Small ones on the way out (the owner, 2026-11-21): while the closing comes on behind whoever carries the node, a
     * small one comes up out of the floor of the way AMBUSH_AHEAD points ahead of them (and up to AMBUSH_SPREAD more),
     * about every AMBUSH_EVERY ticks (and up to AMBUSH_MORE more by chance), no more than AMBUSH_MOST about at once;
     * none while they are in the heart's cave, none within AMBUSH_CLEAR points of the mouth. More players in it, more
     * of them and sooner, by the waves' rule ({@link #crowd}).
     */
    public static final int AMBUSH_EVERY = 8 * 20, AMBUSH_MORE = 3 * 20, AMBUSH_AHEAD = 10, AMBUSH_SPREAD = 4,
            AMBUSH_MOST = 2, AMBUSH_CLEAR = 12;

    private RaidRules() {
    }

    /** How many small ones wave {@code k} (from 1) lets out in all: three, then one more each wave. */
    public static int minis(int k) {
        return k <= 0 ? 0 : 2 + k;
    }

    /** Which of wave {@code k}'s small ones comes out at tick {@code into} of it (from 0), or -1 for none. */
    public static int release(long into, int k) {
        return release(into, k, 1);
    }

    /** Whether wave {@code k} is over at tick {@code into} of it, its crack to open: its last small one out, and its rest. */
    public static boolean over(long into, int k) {
        return over(into, k, 1);
    }

    /** How much bigger a wave is with {@code players} in the raid: 1 alone, MORE_EACH more for each one more, up to CROWD. */
    public static double crowd(int players) {
        return 1 + MORE_EACH * (Math.min(CROWD, Math.max(1, players)) - 1);
    }

    /** How much bigger a lair's waves are after {@code failed} raids on it failed: 1 never, FAILED_EACH more each. */
    public static double strength(int failed) {
        return 1 + FAILED_EACH * Math.min(FAILED_MOST, Math.max(0, failed));
    }

    /** How many fingers more its grip has after {@code failed} raids on it failed. */
    public static int moreFingers(int failed) {
        return Math.min(MORE_FINGERS, Math.max(0, failed));
    }

    /** How many small ones wave {@code k} lets out with {@code players} in the raid as it begins. */
    public static int minis(int k, int players) {
        return minis(k, players, 0);
    }

    /** {@link #minis(int, int)} of a lair whose raids failed {@code failed} times. */
    public static int minis(int k, int players, int failed) {
        return (int) Math.round(minis(k) * crowd(players) * strength(failed));
    }

    /** How often a small one comes out within a wave with {@code players} in the raid (ticks). */
    public static int releaseGap(int players) {
        return releaseGap(players, 0);
    }

    /** {@link #releaseGap(int)} of a lair whose raids failed {@code failed} times. */
    public static int releaseGap(int players, int failed) {
        return (int) Math.round(RELEASE_GAP / (crowd(players) * strength(failed)));
    }

    /** How many small ones may be about at once with {@code players} in the raid. */
    public static int maxAlive(int players) {
        return maxAlive(players, 0);
    }

    /** {@link #maxAlive(int)} of a lair whose raids failed {@code failed} times. */
    public static int maxAlive(int players, int failed) {
        return (int) Math.round(MAX_ALIVE * crowd(players) * strength(failed));
    }

    /**
     * How many more small ones the heart lets out when a small one has mended a point of the grip back or fed a finger
     * back (the owner, 2026-11-21: its strength comes back), with {@code players} in the raid: one alone, more by the
     * waves' rule.
     */
    public static int surge(int players) {
        return (int) Math.round(crowd(players));
    }

    /** How many small ones may be about on the way out at once with {@code players} in it. */
    public static int ambushMost(int players) {
        return (int) Math.round(AMBUSH_MOST * crowd(players));
    }

    /** How long after a small one came up on the way out the next may (ticks, before chance) with {@code players} in it. */
    public static int ambushEvery(int players) {
        return (int) Math.round(AMBUSH_EVERY / crowd(players));
    }

    /** {@link #release(long, int)} of a wave begun with {@code players} in the raid. */
    public static int release(long into, int k, int players) {
        return release(into, k, players, 0);
    }

    /** {@link #release(long, int)} of a wave begun with {@code players} in the raid of a lair failed {@code failed} times. */
    public static int release(long into, int k, int players, int failed) {
        int gap = releaseGap(players, failed);
        if (into < 0 || into % gap != 0) {
            return -1;
        }
        long i = into / gap;
        return i < minis(k, players, failed) ? (int) i : -1;
    }

    /** {@link #over(long, int)} of a wave begun with {@code players} in the raid. */
    public static boolean over(long into, int k, int players) {
        return over(into, k, players, 0);
    }

    /** {@link #over(long, int)} of a wave begun with {@code players} in the raid of a lair failed {@code failed} times. */
    public static boolean over(long into, int k, int players, int failed) {
        return into >= (long) (minis(k, players, failed) - 1) * releaseGap(players, failed) + WAVE_REST;
    }

    /**
     * Who goes on with the raid (the owner, 2026-11-21: one dying among the small ones while others fight on at the
     * heart undoes nothing): its runner while still in it, else whoever of the others is in it nearest the heart, who
     * takes the runner's part; -1 when nobody is left in it, and it fails.
     *
     * @param runner  the runner's index among them, -1 if not there (gone from the game or the level)
     * @param in      whether each player is in the raid: alive, not looking on, by the heart's cave or on the way
     * @param toHeart each one's distance from the heart
     */
    public static int runner(int runner, boolean[] in, double[] toHeart) {
        if (runner >= 0 && in[runner]) {
            return runner;
        }
        int best = -1;
        for (int i = 0; i < in.length; i++) {
            if (in[i] && (best < 0 || toHeart[i] < toHeart[best])) {
                best = i;
            }
        }
        return best;
    }

    /** The heart's stage with {@code broken} fingers of the grip gone: it beats faster with each. */
    public static int stage(int broken) {
        return Math.min(STAGES, 1 + broken);
    }

    /** How much a mini tremor's bite takes from a player (half hearts) at the game's difficulty 0 (peaceful) to 3 (hard). */
    public static float bite(int difficulty) {
        return switch (difficulty) {
            case 0 -> 0;
            case 1 -> 2;
            case 2 -> 3;
            default -> 4.5F;
        };
    }

    /** How fast a mini tremor of wave {@code k} crawls (blocks a tick). */
    public static double miniSpeed(int k) {
        return MINI_SPEED + MINI_SPEED_WAVE * Math.max(0, k - 1);
    }
}
