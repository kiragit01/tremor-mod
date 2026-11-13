package tremor.core.behavior;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The numbers and the plain sums of the shards' ritual (a prototype: a batch of shards given to the ground at once
 * calls a multitude of tremors, which come in from every side, join into one huge one as their ring closes, and that
 * one takes the player). Plain Java; every number provisional.
 */
public final class RitualRules {
    /** This many shards taken by the ground... */
    public static final int CALL_SHARDS = 8;
    /** ...this near the latest one (blocks, horizontally) call the multitude... */
    public static final double CALL_RADIUS = 4;
    /**
     * ...this long (game ticks: a second and a half, the owner's number) after the latest was taken. Every shard starts
     * the wait over, and nothing comes for the player before it has run out: what was given builds under the ground.
     */
    public static final int ANSWER_TICKS = 30;

    /** The stillness after the call (game ticks): the world falls silent, nothing moves. */
    public static final int STILL_TICKS = 100;

    /** The multitude is this many tremors and up to {@link #MORE} more, by chance. */
    public static final int FEWEST = 12, MORE = 6;
    /** Each rises this far from the player (blocks), by chance in between. */
    public static final double NEAREST = 38, FARTHEST = 62;
    /** Each is off its even share of the circle by up to this share of that share, either way: never a neat ring. */
    public static final double ANGLE_JITTER = 0.45;
    /** Each rises at a moment of its own, up to this long (game ticks) after the first. */
    public static final int RISE_SPREAD = 90;

    /** The ring the multitude keeps round the player starts this wide (blocks)... */
    public static final double RING_START = 48;
    /** ...and closes by this much a second... */
    public static final double RING_CLOSING = 2.2;
    /** ...down to this. */
    public static final double RING_LEAST = 9;
    /** Two of the multitude this near each other (blocks, horizontally) join. */
    public static final double PAIR_DISTANCE = 14;

    /** The huge one has the player under it once its middle is this many of its side lengths from them... */
    public static final double COVER_SIDES = 1.0;
    /** ...the screen goes dark over this long (client ticks), as the ground closes over the player... */
    public static final int CLOSE_TICKS = 24;
    /** ...and the player is taken this long after it began. */
    public static final int TAKE_TICKS = 30;
    /** The huge one aims this many of its side lengths past the player: it rolls over them, it does not stop on them. */
    public static final double OVERSHOOT_SIDES = 2.5;
    /**
     * The huge one that has not got over the player this long after it was one (game ticks) is not waited for: the oil
     * that holds the player takes them itself.
     */
    public static final int TAKE_CAP_TICKS = 12 * 20;
    /** With no huge one at all (none of the multitude found ground to rise from) the oil takes them after this long. */
    public static final int ALONE_TICKS = 6 * 20;
    /** And after this long (game ticks) from the call whatever the ritual is doing: nothing puts the outcome off. */
    public static final int GIVE_UP_TICKS = 150 * 20;

    private RitualRules() {
    }

    /** A shard the ground took: where, and how many shards (a stack counts each). */
    public record Take(double x, double z, int count) {
    }

    /**
     * How many shards of {@code takes} (those given since the ground last answered, each within {@link #ANSWER_TICKS}
     * of the one before) were taken within {@link #CALL_RADIUS} of {@code x, z}: at {@link #CALL_SHARDS} they call.
     */
    public static int gathered(List<Take> takes, double x, double z) {
        int count = 0;
        for (Take take : takes) {
            if (Math.hypot(take.x() - x, take.z() - z) <= CALL_RADIUS) {
                count += take.count();
            }
        }
        return count;
    }

    /** One of the multitude to come: its way from the player (radians), how far, and how long after the first it rises. */
    public record Riser(double angle, double distance, int delay) {
    }

    /** The multitude, by chance: ragged in number, way, distance and moment. */
    public static List<Riser> multitude(Random random) {
        int n = FEWEST + random.nextInt(MORE + 1);
        double start = random.nextDouble() * 2 * Math.PI, share = 2 * Math.PI / n;
        List<Riser> risers = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            double angle = start + share * (i + (random.nextDouble() * 2 - 1) * ANGLE_JITTER);
            double distance = NEAREST + random.nextDouble() * (FARTHEST - NEAREST);
            int delay = i == 0 ? 0 : random.nextInt(RISE_SPREAD + 1);
            risers.add(new Riser(angle, distance, delay));
        }
        return risers;
    }

    /** How wide the ring is (blocks) {@code ticks} game ticks after the first rose. */
    public static double ring(long ticks) {
        return Math.max(RING_LEAST, RING_START - RING_CLOSING * ticks / 20.0);
    }

    /**
     * Where one of the multitude at {@code x, z} goes while the ring is {@code ring} wide round the player at
     * {@code px, pz}: onto the ring on its own side of the player, never farther out than it is. Returns {@code {x, z}}.
     */
    public static double[] onRing(double x, double z, double px, double pz, double ring) {
        double dx = x - px, dz = z - pz, d = Math.hypot(dx, dz);
        if (d < 1e-6) {
            return new double[]{px, pz};
        }
        double r = Math.min(ring, d);
        return new double[]{px + dx / d * r, pz + dz / d * r};
    }

    /**
     * Pairs to join among the free ones at {@code xz} (each {@code {x, z}}): the nearest pairs within
     * {@link #PAIR_DISTANCE} first, each one in one pair at most; with {@code forced} (the ring is at its least and
     * nothing is joining) the nearest two whatever the distance if no pair is near enough. Returns index pairs.
     */
    public static List<int[]> pairs(double[][] xz, boolean forced) {
        List<int[]> candidates = new ArrayList<>();
        for (int i = 0; i < xz.length; i++) {
            for (int j = i + 1; j < xz.length; j++) {
                candidates.add(new int[]{i, j});
            }
        }
        candidates.sort((a, b) -> Double.compare(distance(xz, a), distance(xz, b)));
        boolean[] taken = new boolean[xz.length];
        List<int[]> pairs = new ArrayList<>();
        for (int[] c : candidates) {
            if (!taken[c[0]] && !taken[c[1]] && (distance(xz, c) <= PAIR_DISTANCE || forced && pairs.isEmpty())) {
                taken[c[0]] = taken[c[1]] = true;
                pairs.add(c);
            }
        }
        return pairs;
    }

    /**
     * Where the huge one at {@code x, z} heads for the player at {@code px, pz}: {@link #OVERSHOOT_SIDES} of its side
     * lengths ({@code sigmaSide}) past them on the line it comes along. Returns {@code {x, z}}.
     */
    public static double[] past(double x, double z, double px, double pz, double sigmaSide) {
        double dx = px - x, dz = pz - z, d = Math.hypot(dx, dz);
        if (d < 1e-6) {
            return new double[]{px, pz};
        }
        double on = OVERSHOOT_SIDES * sigmaSide;
        return new double[]{px + dx / d * on, pz + dz / d * on};
    }

    private static double distance(double[][] xz, int[] pair) {
        return Math.hypot(xz[pair[0]][0] - xz[pair[1]][0], xz[pair[0]][1] - xz[pair[1]][1]);
    }
}
