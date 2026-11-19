package tremor.core.lair;

/**
 * The raid of a lair in the world ({@code tremor.lair.WorldLairs}), plain Java: its clock and its waves. Touched, the
 * heart thumps; the length of the raid is ours (the owner, 2026-11-17: four to six minutes), not the speed of the
 * merging. The sleepers wake in waves, each wave a number of mini tremors let out of them one after another; after
 * each wave's last the sleepers creep a step nearer the middle, so they draw together and flow into each other on the
 * way: the merging is the raid's clock. What is left goes to the middle at the finale and flows into one big one,
 * which rises; the node comes loose. Ticks are counted from the touch. Every number provisional.
 */
public final class RaidRules {
    /** The first wave comes this long after the touch (ticks). */
    public static final int LEAD_TICKS = 8 * 20;
    /** The finale (the sleepers flowing together into one in the middle) takes the last this many ticks of the raid. */
    public static final int FINALE_TICKS = 14 * 20;
    /** Within a wave a mini tremor comes out of a sleeper this often (ticks). */
    public static final int RELEASE_GAP = 26;
    /** After the last wave the sleepers have come this share of their way to the middle. */
    public static final double MAX_DRAWN = 0.8;
    /** No more mini tremors are about than this at once: a release while so many are out waits for the next one. */
    public static final int MAX_ALIVE = 7;
    /** The heart's stages, as the node's look ({@code TrapRules.STAGES}): 0 asleep, the last at the finale. */
    public static final int STAGES = 4;
    /** The cracks of the socket, vanilla's breaking stages: none (-1) to 9. */
    public static final int CRACKS = 9;

    // ---- a mini tremor ----
    /** It comes up out of the ground for a moment when its player is this near (blocks across) and this near up or down. */
    public static final double SURFACE_REACH = 2.4, SURFACE_HEIGHT = 2.5;
    /** Up for this long (ticks): rising over the first RISE_TICKS, sinking over the last SINK_TICKS. */
    public static final int UP_TICKS = 26, RISE_TICKS = 6, SINK_TICKS = 7;
    /** It bites at this tick of its rise, a player this near (blocks); it can be struck from HIT_FROM until HIT_UNTIL. */
    public static final int BITE_AT = 9, HIT_FROM = 3, HIT_UNTIL = UP_TICKS - 4;
    public static final double BITE_REACH = 2.3;
    /** Under the ground again it rests this long and up to as much more by chance before it comes up again (ticks). */
    public static final int REST_TICKS = 30;
    /** It crawls this fast in the ground (blocks a tick), a little faster each wave. */
    public static final double MINI_SPEED = 0.095, MINI_SPEED_WAVE = 0.008;
    /** Struck, it bursts over this many ticks (its blocks fly apart and shrink), then it is gone. */
    public static final int BURST_TICKS = 8;

    private RaidRules() {
    }

    /** The tick of the raid (of {@code length} ticks, {@code waves} waves) at which wave {@code k} (from 1) begins. */
    public static long waveStart(int k, int waves, long length) {
        return LEAD_TICKS + (k - 1) * span(waves, length);
    }

    /** How long each wave lasts (ticks): the raid less its lead and its finale, shared evenly. */
    public static long span(int waves, long length) {
        return Math.max(RELEASE_GAP, (length - LEAD_TICKS - FINALE_TICKS) / Math.max(1, waves));
    }

    /** The wave at tick {@code t}: 0 before the first, at most {@code waves} (the last runs on to the finale). */
    public static int wave(long t, int waves, long length) {
        if (t < LEAD_TICKS) {
            return 0;
        }
        return (int) Math.min(waves, 1 + (t - LEAD_TICKS) / span(waves, length));
    }

    /** The tick the finale begins at: the sleepers stop letting out and go to the middle. */
    public static long finaleStart(long length) {
        return length - FINALE_TICKS;
    }

    /** How many mini tremors wave {@code k} lets out in all: three, then one more each wave. */
    public static int minis(int k) {
        return k <= 0 ? 0 : 2 + k;
    }

    /**
     * Which of its wave's mini tremors comes out at tick {@code t} (from 0), or -1 for none: one every
     * {@link #RELEASE_GAP} from the wave's start, as many as {@link #minis} gives, none in the finale.
     */
    public static int release(long t, int waves, long length) {
        int k = wave(t, waves, length);
        if (k == 0 || t >= finaleStart(length)) {
            return -1;
        }
        long into = t - waveStart(k, waves, length);
        if (into % RELEASE_GAP != 0) {
            return -1;
        }
        long i = into / RELEASE_GAP;
        return i < minis(k) ? (int) i : -1;
    }

    /**
     * How far (a share of the way, 0..1) toward the middle the sleepers are drawn at tick {@code t}: they creep after
     * each wave's last release, a step a wave, {@link #MAX_DRAWN} after the last; all the way in the finale.
     */
    public static double drawn(long t, int waves, long length) {
        if (t >= finaleStart(length)) {
            return 1;
        }
        int k = wave(t, waves, length);
        if (k == 0) {
            return 0;
        }
        boolean released = t - waveStart(k, waves, length) >= (long) minis(k) * RELEASE_GAP;
        int done = released ? k : k - 1;
        return MAX_DRAWN * done / waves;
    }

    /** The heart's stage at tick {@code t} of a raid (it beats faster with it): 1 at the first wave, the last at the end. */
    public static int stage(long t, int waves, long length) {
        if (t >= finaleStart(length)) {
            return STAGES;
        }
        int k = Math.max(1, wave(t, waves, length));
        return waves <= 1 ? STAGES : Math.min(STAGES, 1 + (STAGES - 1) * (k - 1) / (waves - 1));
    }

    /** How cracked the socket is at tick {@code t}: none before the first wave, more each wave, broken through at the end. */
    public static int crack(long t, int waves, long length) {
        if (t >= finaleStart(length)) {
            return CRACKS;
        }
        int k = wave(t, waves, length);
        return k == 0 ? -1 : (int) Math.round(CRACKS * (k - 0.5) / waves);
    }

    /** Two sleepers of these masses flow together once their middles are this near (blocks). */
    public static double contact(int massA, int massB) {
        return 0.6 + 0.7 * (Math.sqrt(massA) + Math.sqrt(massB));
    }

    /** Of two sleepers meeting, whether the first is the one the other flows into: the heavier, or the older. */
    public static boolean firstKeeps(int massA, int idA, int massB, int idB) {
        return massA != massB ? massA > massB : idA < idB;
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
