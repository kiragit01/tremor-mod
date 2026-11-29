package tremor.core.behavior;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The numbers and the plain sums of the shards' ritual (a prototype: a batch of shards given to the ground at once
 * calls a multitude of tremors, which come in from every side, flow together as they close on the player, gather into
 * one huge one before the player's eyes, and that one takes the player). Plain Java; every number provisional.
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

    /**
     * Shards given in a gathering from this many on are more than the ground holds (provisional; the owner,
     * 2026-11-20: "the more, the worse"): once the huge one has taken the player a rift opens through the place,
     * {@link #RIFT_LEAST} blocks long and {@link #RIFT_PER_SHARD} more for every shard over, at most {@link #RIFT_MOST}.
     */
    public static final int RIFT_SHARDS = 16;
    static final int RIFT_LEAST = 20, RIFT_PER_SHARD = 3, RIFT_MOST = 60;

    /** The length (blocks) of the rift {@code shards} given in a gathering tear; 0 under {@link #RIFT_SHARDS}. */
    public static int riftLength(int shards) {
        return shards < RIFT_SHARDS ? 0 : Math.min(RIFT_MOST, RIFT_LEAST + RIFT_PER_SHARD * (shards - RIFT_SHARDS));
    }

    /**
     * A frenzy over fewer shards than {@link #CALL_SHARDS} brings as many tremors as shards, at most this many (the
     * cap: four to seven shards bring three), which flow together on the way into one of their mass (the owner,
     * 2026-11-20).
     */
    public static final int FRENZY_MOST = 4; // the owner, 2026-11-26: four hearts at most (it was three)

    /** How many tremors answer a frenzy over {@code shards}: one for one, at most {@link #FRENZY_MOST}. */
    public static int frenzyTremors(int shards) {
        return Math.max(1, Math.min(FRENZY_MOST, shards));
    }

    /** After the call the oil takes hold and the world falls silent for this long (game ticks) before they rise. */
    public static final int HOLD_TICKS = 40;

    /** The multitude is this many tremors and up to {@link #MORE} more, by chance. */
    public static final int FEWEST = 20, MORE = 8;
    /** Each rises this far from the player (blocks), by chance in between: the horizon of a held player. */
    public static final double NEAREST = 40, FARTHEST = 54;
    /** Each is off its even share of the circle by up to this share of that share, either way: never a neat ring. */
    public static final double ANGLE_JITTER = 0.45;
    /** Each rises at a moment of its own, up to this long (game ticks) after the first. */
    public static final int RISE_SPREAD = 24;

    /**
     * They come in fast (the owner: they gathered very slowly): this speed (blocks a second, before the hunting
     * stage's factor and the mass; a tremor's own is 3) and this acceleration (blocks a second squared; its own is 3),
     * though never faster than a hill may crawl smoothly ({@link #smoothSpeed}), which is what holds most of them.
     */
    public static final double RUSH_SPEED = 6.5, RUSH_ACCELERATION = 9;
    /**
     * No block of a hill of the multitude rises or falls faster than this (blocks a second): half a block a tick, under
     * the 0.6 the renderer's own watch counts as the ground jumping.
     */
    public static final double MOST_RISE = 10;
    /**
     * A hill that is growing, or may be, crawls at this share of its smooth speed (its growing adds to what its
     * crawling does to a block), one flowing into another at this share (its own hill sinks under it as it goes).
     */
    public static final double GROWING_SHARE = 0.9, POURING_SHARE = 0.6;
    /** One flowing into another follows its falling mass in height within this long (seconds; a tremor's own: 0.35). */
    public static final double POUR_SMOOTHING = 0.08;

    /** Each comes straight in to this far from the player (blocks), and circles there until all gather. */
    public static final double RING_LEAST = 14;
    /** Circling, each heads for the place this far round the player from where it is (radians). */
    public static final double CIRCLE_STEP = Math.toRadians(40);
    /**
     * Two of the multitude whose middles are within this many widths ({@code sigmaSide}) of the bigger one's hill flow
     * together...
     */
    public static final double CONTACT_SIDES = 2.2;
    /** ...over this long (game ticks), neither of them stopping for it. */
    public static final int POUR_TICKS = 20;

    /**
     * They gather in front of the player once all have risen and all but this many are within this far of where they
     * circle (blocks)...
     */
    public static final int STRAGGLERS = 2;
    public static final double GATHER_SLACK = 8;
    /** ...or this long (game ticks) after the first rose, whoever is still on its way. */
    public static final int CLOSE_CAP_TICKS = 9 * 20;
    /**
     * As the gathering begins, those farther round the player from the gathering place than this (radians) do not
     * go the long way round: each flows at once into the nearest one that is nearer the place, so the ring falls in
     * toward the front, behind the player's back.
     */
    public static final double FAR_SIDE = Math.toRadians(75);
    /**
     * A gathering that is not one hill this long (game ticks) after it began is hurried: the rest flow into the
     * heaviest from wherever they are.
     */
    public static final int GATHER_CAP_TICKS = 4 * 20;

    /** The huge one comes over the player no faster than this (blocks a second): it is seen coming. */
    public static final double TAKE_SPEED = 3.6;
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
    public static final int TAKE_CAP_TICKS = 8 * 20;
    /** With no huge one at all (none of the multitude found ground to rise from) the oil takes them after this long. */
    public static final int ALONE_TICKS = 5 * 20;
    /** And after this long (game ticks) from the call whatever the ritual is doing: nothing puts the outcome off. */
    public static final int GIVE_UP_TICKS = 40 * 20;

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

    /**
     * Where one of the multitude at {@code x, z} comes in to: the place {@code ring} blocks from the player at
     * {@code px, pz} on its own side of them, never farther out than it is. Returns {@code {x, z}}.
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
     * Where one of the multitude at {@code x, z} heads while it circles the player at {@code px, pz}: the place
     * {@code ring} blocks from the player, {@code turn} radians round them from where it is (positive: from +x toward
     * +z). Returns {@code {x, z}}.
     */
    public static double[] circle(double x, double z, double px, double pz, double ring, double turn) {
        double angle = Math.atan2(z - pz, x - px) + turn;
        return new double[]{px + Math.cos(angle) * ring, pz + Math.sin(angle) * ring};
    }

    /**
     * Where one of the multitude at {@code x, z} heads to gather at {@code gx, gz} without crossing the player at
     * {@code px, pz}: round them, {@code ring} blocks off, the shorter way, by {@code step} radians at most; the
     * gathering place itself once it is within that. Returns {@code {x, z}}.
     */
    public static double[] toward(double x, double z, double px, double pz, double gx, double gz, double ring,
                                  double step) {
        double from = Math.atan2(z - pz, x - px), to = Math.atan2(gz - pz, gx - px);
        double turn = Math.IEEEremainder(to - from, 2 * Math.PI);
        if (Math.abs(turn) <= step) {
            return new double[]{gx, gz};
        }
        return circle(x, z, px, pz, ring, Math.signum(turn) * step);
    }

    /**
     * The fastest a hill {@code height} blocks high whose front is {@code sigmaFront} long may crawl without a block
     * of it rising faster than {@link #MOST_RISE}: the bell's steepest slope, on its front, is its height over that
     * length times the square root of 2/e.
     */
    public static double smoothSpeed(double height, double sigmaFront) {
        return MOST_RISE * sigmaFront / (Math.sqrt(2 / Math.E) * Math.max(height, 1e-6));
    }

    /**
     * How far round the player at {@code px, pz} the place {@code x, z} lies from the place {@code gx, gz} (radians,
     * 0..pi).
     */
    public static double round(double x, double z, double px, double pz, double gx, double gz) {
        return Math.abs(Math.IEEEremainder(Math.atan2(gz - pz, gx - px) - Math.atan2(z - pz, x - px), 2 * Math.PI));
    }

    /**
     * Where they gather: {@code radius} blocks from the player at {@code px, pz} the way the player looks

     * ({@code yaw}, the game's degrees: 0 toward +z, 90 toward -x), so that the huge one forms before their eyes and
     * is seen coming. Returns {@code {x, z}}.
     */
    public static double[] gatherAt(double px, double pz, double yaw, double radius) {
        double a = Math.toRadians(yaw);
        return new double[]{px - Math.sin(a) * radius, pz + Math.cos(a) * radius};
    }

    /**
     * Pairs to flow together among the multitude at {@code xz} (each {@code {x, z}}), each reaching {@code reach}
     * blocks ({@link #CONTACT_SIDES} of its width): two join when they are within the reach of the bigger one, the
     * nearest pairs first, each one in one pair at most. Returns index pairs.
     */
    public static List<int[]> pairs(double[][] xz, double[] reach) {
        List<int[]> candidates = new ArrayList<>();
        for (int i = 0; i < xz.length; i++) {
            for (int j = i + 1; j < xz.length; j++) {
                if (distance(xz, i, j) <= Math.max(reach[i], reach[j])) {
                    candidates.add(new int[]{i, j});
                }
            }
        }
        candidates.sort((a, b) -> Double.compare(distance(xz, a[0], a[1]), distance(xz, b[0], b[1])));
        boolean[] taken = new boolean[xz.length];
        List<int[]> pairs = new ArrayList<>();
        for (int[] c : candidates) {
            if (!taken[c[0]] && !taken[c[1]]) {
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

    private static double distance(double[][] xz, int i, int j) {
        return Math.hypot(xz[i][0] - xz[j][0], xz[i][1] - xz[j][1]);
    }
}
