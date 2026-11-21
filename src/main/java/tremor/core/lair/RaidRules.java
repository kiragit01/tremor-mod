package tremor.core.lair;

/**
 * The raid of a lair in the world ({@code tremor.lair.WorldLairs}), plain Java: its waves, which follow the player's
 * own work at the grip on the heart ({@link Grip}; the owner, 2026-11-21). Touched, the heart thumps, and a while
 * later the first wave comes: small ones let out of the sleepers one after another; a while after its last one, a
 * crack opens down a finger of the grip; that finger broken away, the next wave comes, a wave a finger; the last
 * finger gone, the node falls out. Nothing goes on by itself while the player waits but the small ones already out.
 * Ticks are counted from a wave's start. Every number provisional.
 */
public final class RaidRules {
    /** The first wave comes this long after the touch, each next one this long after a finger broke away (ticks). */
    public static final int LEAD_TICKS = 8 * 20, NEXT_TICKS = 3 * 20;
    /** Within a wave a small one comes out of a sleeper this often (ticks). */
    public static final int RELEASE_GAP = 26;
    /** A wave's crack opens this long after its last small one came out (ticks). */
    public static final int WAVE_REST = 5 * 20;
    /** No more small ones are about than this at once: a release while so many are out waits for the next one. */
    public static final int MAX_ALIVE = 7;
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

    private RaidRules() {
    }

    /** How many small ones wave {@code k} (from 1) lets out in all: three, then one more each wave. */
    public static int minis(int k) {
        return k <= 0 ? 0 : 2 + k;
    }

    /** Which of wave {@code k}'s small ones comes out at tick {@code into} of it (from 0), or -1 for none. */
    public static int release(long into, int k) {
        if (into < 0 || into % RELEASE_GAP != 0) {
            return -1;
        }
        long i = into / RELEASE_GAP;
        return i < minis(k) ? (int) i : -1;
    }

    /** Whether wave {@code k} is over at tick {@code into} of it, its crack to open: its last small one out, and its rest. */
    public static boolean over(long into, int k) {
        return into >= (long) (minis(k) - 1) * RELEASE_GAP + WAVE_REST;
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
