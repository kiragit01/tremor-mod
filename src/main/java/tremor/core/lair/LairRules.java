package tremor.core.lair;

import java.util.ArrayList;
import java.util.List;

/**
 * What a pool of oil left where a player was taken does over time (the owner, 2026-11-13): it lies there while the
 * player is in the trial; a win draws it back into the ground and cleanses the place; a death makes it a lair, which
 * grows by stages over game time (the stain spreads, the ground sinks into a crater, tremors gather) and is ended only
 * by a win of a run entered through it. The sizes and counts of every stage, how a run's end is told, and what a death
 * past the limit of lairs does. Plain Java; the numbers that are not the config's are provisional.
 */
public final class LairRules {
    /** The pool where a player was taken reaches this far at its farthest tongue (blocks): a few blocks across. */
    public static final double POOL_RADIUS = 3.6;
    /** The pool spreads from nothing to that over this long (game ticks). */
    public static final int POOL_SPREAD_TICKS = 34;
    /** A stage a command grew spreads its stain over this long instead of the stage's own time (game ticks). */
    public static final int GROW_TICKS = 240;
    /** A stain draws back at least this long (game ticks), and this much longer for every block of its radius. */
    static final int RECEDE_LEAST = 60, RECEDE_PER_BLOCK = 28;
    /**
     * A run is not looked at for this long after its taking (game ticks): the screen is still going black and the
     * player has not been moved yet.
     */
    public static final int TAKING_TICKS = 100;
    /** A winner must have been back by their pool this long (game ticks) before it draws back: they have risen out of it. */
    public static final int HOME_TICKS = 160;
    /** The real oil in the middle of a lair, the way back in, reaches this far (blocks of the stain's radius)... */
    static final double CORE_FIRST = 2.4;
    /** ...and at the bottom of a crater this share of the crater's radius, but no less than at first. */
    static final double CORE_SHARE = 0.55;
    /**
     * Its columns that need less than this share of that are deep (one sinks there); the rest are shallow, a shore.
     * Those that need less than CORE_DEEPEST of it are a block deeper still.
     */
    public static final double CORE_DEEP = 0.72, CORE_DEEPEST = 0.4;

    /**
     * Of a stain reaching {@code radius} blocks, how far the creature's black itself reaches (the oil, opaque): all of
     * a pool, and of a lair's growth past a pool's size only this share, about its crater's bottom. Beyond it the
     * ground is darkened by it, not covered.
     */
    public static double black(double radius) {
        return Math.min(radius, POOL_RADIUS + Math.max(0, radius - POOL_RADIUS) * BLACK_SHARE);
    }

    /** ...and how far the ground is soaked dark; from there to the stain's edge it is only damp, less dark. */
    public static double soaked(double radius) {
        double black = black(radius);
        return black + (radius - black) * SOAKED_SHARE;
    }

    static final double BLACK_SHARE = 0.16, SOAKED_SHARE = 0.62;

    /** What happens to the pool of a death once the world holds as many lairs as it may. */
    public enum Past {
        /** No new lair: that pool draws back into the ground. */
        NO_NEW,
        /** The oldest lair ends (its stain draws back, its tremors scatter, its crater stays) and the new one begins. */
        REPLACE_OLDEST
    }

    /** What a death makes of its pool ({@link #death}). */
    public enum Fate { LAIR, LAIR_FOR_OLDEST, GONE }

    private LairRules() {
    }

    /**
     * How far the stain reaches once stage {@code stage} of {@code stages} has spread out (blocks): the pool's own
     * reach at 0, {@code greatest} at the last, evenly in between.
     */
    public static double radius(int stage, int stages, double greatest) {
        double share = Math.max(0, Math.min(1, stage / (double) Math.max(1, stages)));
        return POOL_RADIUS + (Math.max(POOL_RADIUS, greatest) - POOL_RADIUS) * share;
    }

    /**
     * How far the stain reaches at game time {@code now}, spreading (or drawing back) evenly from {@code r0} at
     * {@code t0} to {@code r1} at {@code t1}.
     */
    public static double radiusAt(double r0, long t0, double r1, long t1, double now) {
        if (now >= t1 || t1 <= t0) {
            return r1;
        }
        return now <= t0 ? r0 : r0 + (r1 - r0) * (now - t0) / (t1 - t0);
    }

    /**
     * The crater's share of its greatest size at stage {@code stage} of {@code stages}: none at the first (the pool
     * only spreads), then evenly up to the whole at the last; the whole at once if there is but one stage.
     */
    private static double craterShare(int stage, int stages) {
        return stage < 1 ? 0 : stages <= 1 ? 1 : Math.max(0, Math.min(1, (stage - 1) / (double) (stages - 1)));
    }

    /** The crater's radius at a stage (blocks; 0: none yet), up to {@code greatest} at the last. */
    public static int craterRadius(int stage, int stages, int greatest) {
        return (int) Math.round(greatest * craterShare(stage, stages));
    }

    /** The crater's depth at a stage (blocks), at least 3 once there is one (its rim is a drop of three). */
    public static int craterDepth(int stage, int stages, int greatest) {
        double share = craterShare(stage, stages);
        return share == 0 ? 0 : Math.max(Math.min(3, greatest), (int) Math.round(greatest * share));
    }

    /**
     * How many tremors may gather at a lair at a stage: none at the first (a pool that only spreads), then evenly up to
     * {@code most} at the last, at least one from the second on.
     */
    public static int tremors(int stage, int stages, int most) {
        double share = craterShare(stage, stages);
        return share == 0 || most <= 0 ? 0 : Math.max(1, (int) Math.round(most * share));
    }

    /**
     * How high the earth dug out lies heaped round the crater at a stage (blocks; {@link LairMounds}): none before
     * there is a crater, then from a little over one block up to {@code most} at the last stage.
     */
    public static double mounds(int stage, int stages, int most) {
        double share = craterShare(stage, stages);
        return share == 0 || most <= 0 ? 0 : 1 + (most - 1) * share;
    }

    /** The ground heaves up round a new lair's oil in lumps about this far from its middle (blocks)... */
    public static final int HEAVE_RADIUS = 4;

    /**
     * ...the highest about this high (blocks): seven tenths of the config's highest heap, but at least two and a half,
     * so it stands over tall grass from 40 blocks off; none if heaps are off ({@code most} 0).
     */
    public static double heave(int most) {
        return most <= 0 ? 0 : Math.max(2.5, 0.7 * most);
    }

    /** Whether a big one keeps to the lair: only once it is at its last stage. */
    public static boolean big(int stage, int stages) {
        return stage >= Math.max(1, stages);
    }

    /** How far the real oil in the middle reaches (blocks of the stain's radius), with a crater of {@code crater} blocks. */
    public static double core(int crater) {
        return Math.max(CORE_FIRST, CORE_SHARE * crater);
    }

    /** How long a stain of {@code radius} blocks takes to draw back into the ground (game ticks). */
    public static int recedeTicks(double radius) {
        return Math.max(RECEDE_LEAST, (int) Math.round(RECEDE_PER_BLOCK * radius));
    }

    /**
     * What the death of a player makes of their pool: a lair, unless lairs are off; with {@code lairs} in the world
     * already and {@code most} allowed, what {@code past} says.
     */
    public static Fate death(boolean enabled, int lairs, int most, Past past) {
        if (!enabled || most <= 0) {
            return Fate.GONE;
        }
        return lairs < most ? Fate.LAIR : past == Past.REPLACE_OLDEST ? Fate.LAIR_FOR_OLDEST : Fate.GONE;
    }

    /**
     * Whether the run a pool waits for is over, {@code ticks} after its taking: its player is gone from the server, or
     * is no longer in the trial's places. (Every end that is not told as a win is a death.)
     */
    public static boolean over(boolean online, boolean inTrial, long ticks) {
        return ticks >= TAKING_TICKS && !(online && inTrial);
    }

    /**
     * How many blocks of oil a column of a lair's pool wants ({@link LairPool.Cell#deep}: 0 the shore's bed, else 2 or
     * 3), deepened so that one who has sunk {@code sinkDepth} blocks under its surface can be there: the deep columns
     * at least that deep, the very middle a block deeper.
     */
    public static int columnDeep(int cellDeep, double sinkDepth) {
        return cellDeep == 0 ? 0 : cellDeep + Math.max(0, (int) Math.ceil(sinkDepth - 1e-6) - 2);
    }

    /**
     * Whether one whose feet are at {@code feetY}, in a column of the pool's oil whose topmost block is at
     * {@code topY}, has sunk {@code sinkDepth} blocks under its surface (the top of that block) and is taken.
     */
    public static boolean sunk(int topY, double feetY, double sinkDepth) {
        return topY + 1 - feetY >= sinkDepth - 1e-3;
    }

    /** What a lair's pool does at a place of it it keeps, seeing there something else ({@link #answer}). */
    public enum Answer {
        /** It is as the pool keeps it, or a crust's place is closed by something whole all the same. */
        NONE,
        /** Emptied or flooded (a bucket, a command, water, lava, its own leak): the pool's own wells back. */
        WELL,
        /** A block put into it or onto it: swallowed, sinking out of sight, and its own back over it. */
        SWALLOW,
        /**
         * A block holding things or tagged tremor:protected, put into its oil or onto its surface: spat out whole with
         * what it holds onto its shore ({@link #spitTo}), and its own back over it, so it cannot be plugged with chests.
         */
        SPIT
    }

    /**
     * What the pool does at one of its places: {@code same}, what is there is what it keeps; {@code crust}, the place
     * is a crust closing its side, which anything {@code whole} closes as well; {@code empty}, air, a fluid or a plant;
     * {@code kept}, a block holding things (a chest, a sign, a bed), one the mod keeps or one that cannot be broken:
     * the pool never replaces such a block by any path; {@code spat}, one of them it spits out onto its shore (one
     * holding things that can be broken, or one tagged tremor:protected), as it does in its oil and the air over it,
     * not at a crust, which only closes a side. The rest of them it gives way to.
     */
    public static Answer answer(boolean same, boolean crust, boolean empty, boolean whole, boolean kept, boolean spat) {
        if (same || crust && (whole || kept)) {
            return Answer.NONE;
        }
        if (kept) {
            return spat ? Answer.SPIT : Answer.NONE;
        }
        return empty ? Answer.WELL : Answer.SWALLOW;
    }

    /**
     * A block the pool spits out lands within the reach of its whole pool and SPIT_BEYOND blocks of its shore across
     * ({@link #spitTo}), from SPIT_FALL blocks under to SPIT_RISE over the pool's surface (a bank, a crater's slope).
     */
    public static final int SPIT_BEYOND = 4, SPIT_RISE = 3, SPIT_FALL = 2;

    /** The shore of a lair's pool as a block it spits out asks it ({@link #spitTo}). */
    public interface Shore {
        /** Whether column {@code (x, z)} is the pool's. */
        boolean pool(int x, int z);

        /**
         * The room at {@code (x, y, z)}: 0 none (a block, a fluid, a place of the pool, another spat block's landing);
         * 1 open, but nothing solid under it or somebody there; 2 free: a block may be set down there.
         */
        int room(int x, int y, int z);
    }

    /**
     * Where a block the pool of a crater of {@code crater} blocks spits out of its column {@code (x, z)} lands,
     * {@code top} being the pool's surface there: on the free place nearest it on the shore, outside the pool's
     * columns, the highest of a column's first open stretch from above (never one under a block below such a stretch,
     * as a cave under the shore), a block of height off the surface counting as two across, so that spat blocks lie
     * along the shore rather than stacked on each other; with none within reach, on the nearest open place, where it
     * breaks into its things. Equally near places are taken in an order of {@code seed}'s, so they do not pile up on
     * one side. As {x, y, z, room} (2 set down whole, 1 broken), or null: no room at all, and it is left where it is.
     */
    public static int[] spitTo(int x, int top, int z, int crater, long seed, Shore shore) {
        int reach = 2 * (int) Math.ceil(core(crater)) + 2 + SPIT_BEYOND;
        java.util.Random random = new java.util.Random(seed);
        List<int[]> around = new ArrayList<>();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz <= reach * reach) {
                    around.add(new int[]{dx, dz, (dx * dx + dz * dz) * 1000 + random.nextInt(1000)});
                }
            }
        }
        around.sort(java.util.Comparator.comparingInt(o -> o[2]));
        for (int least = 2; least >= 1; least--) {
            int[] best = null;
            int bestScore = Integer.MAX_VALUE;
            for (int[] o : around) {
                if (o[2] >= bestScore) {
                    break; // farther across alone than the best place found
                }
                if (shore.pool(x + o[0], z + o[1])) {
                    continue;
                }
                boolean open = false;
                for (int y = top + SPIT_RISE; y >= top - SPIT_FALL; y--) {
                    int room = shore.room(x + o[0], y, z + o[1]);
                    if (room >= least) {
                        int score = o[2] + 4000 * (y - top) * (y - top);
                        if (score < bestScore) {
                            bestScore = score;
                            best = new int[]{x + o[0], y, z + o[1], least};
                        }
                        break;
                    }
                    if (room == 0 && open) {
                        break; // a block under an open stretch: what lies below it is covered
                    }
                    open |= room > 0;
                }
            }
            if (best != null) {
                return best;
            }
        }
        return null;
    }

    /** What a side or the bottom of a place of the pool's oil is to it ({@link #side}). */
    public enum Side {
        /** Closed by a whole block. */
        CLOSED,
        /** Open: closed by the pool's crust. */
        CRUST,
        /** A kept block (a chest, a sign, a bed; one the mod keeps): never replaced, the oil there gives way to crust. */
        GIVE_WAY
    }

    /** What the pool does at a side of its oil where the block is {@code whole} or {@code kept}. */
    public static Side side(boolean whole, boolean kept) {
        return whole ? Side.CLOSED : kept ? Side.GIVE_WAY : Side.CRUST;
    }

    /** Whether {@code (x, z)} lies in a place cleansed round {@code (cx, cz)} out to {@code distance} until {@code until}. */
    public static boolean cleansed(double x, double z, double cx, double cz, double distance, long now, long until) {
        return now < until && (x - cx) * (x - cx) + (z - cz) * (z - cz) < distance * distance;
    }
}
