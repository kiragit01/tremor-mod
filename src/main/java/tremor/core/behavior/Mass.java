package tremor.core.behavior;

import tremor.core.shape.BumpParams;

/**
 * How heavy a tremor is: several tremors that have joined are one being with a whole-number mass, 1 for one that never
 * joined. The mass only changes how big its hill is drawn and how fast it crawls; everything else about it stays as
 * it is. The drawn mass may be a fraction while it grows or shrinks, so that nothing jumps in size. Plain Java; a
 * prototype, every number in it provisional.
 */
public final class Mass {
    /** A heavy hill grows no higher than this (blocks), however heavy it is. */
    public static final double MAX_HEIGHT = 8;
    /**
     * A hill shrinking to nothing keeps at least this share of its lengths: a length of 0 is no shape, and by then its
     * height, which falls faster than its lengths, is all but gone.
     */
    static final double MIN_LENGTH_SCALE = 0.3;
    /** Game ticks a hill takes to grow or shrink to a new mass (two seconds), eased at both ends ({@link #eased}). */
    public static final int FLOW_TICKS = 40;

    /**
     * A tremor this heavy is huge (the user's police, 2026-11-12; the number is a proposal): it no longer gets into
     * passages much narrower than its hill ({@link tremor.core.surface.Room}), and emits police to go there instead.
     */
    public static final int HUGE = 4;

    /** Whether a tremor of {@code mass} is huge ({@link #HUGE}). */
    public static boolean huge(int mass) {
        return mass >= HUGE;
    }

    /** Two tremors join by themselves only this near each other (blocks, horizontally). */
    public static final double JOIN_DISTANCE = 16;
    /** Two tremors join by themselves only into a tremor at most this heavy. */
    public static final int MAX_JOINED = 9;
    /**
     * Two joining tremors flow together once their centres are within this many {@code sigmaSide} of the bigger one's
     * hill: one and a half of its widths across (two {@code sigmaSide}). Nearer, the two hills, drawn one on top of the
     * other, rose into a tower higher than either while the one flowing in still had most of its height (the film).
     */
    public static final double CONTACT_SIDES = 3;

    /** Two going to each other to join slow down to this (blocks a second) by the time they flow together... */
    static final double MEET_SPEED = 1;
    /** ...each gaining a block a second of top speed for every this many blocks they are farther apart than that. */
    static final double MEET_SLOWING = 2;

    private Mass() {
    }

    /**
     * The top speed (blocks a second) of a tremor going to another to join, {@code distance} apart, which flow together
     * at {@code contact}: from far off as fast as it likes, slowing as they near, so that they do not rush into each
     * other and stack their hills into a tower before one has begun to shrink (the film).
     */
    public static double meetingSpeed(double distance, double contact) {
        return MEET_SPEED + Math.max(0, distance - contact) / MEET_SLOWING;
    }

    /**
     * Whether two tremors would join by themselves wherever they are: both hunting or angrier, after the same player
     * (the last one each heard; {@code null} for none, which is nobody's), together no heavier than
     * {@link #MAX_JOINED}. While this holds they do not keep apart ({@link Crowding}): else they would never come near
     * enough to join.
     */
    public static boolean wouldJoin(Stage a, Object quarryA, int massA, Stage b, Object quarryB, int massB) {
        return hunting(a) && hunting(b) && quarryA != null && quarryA.equals(quarryB) && massA + massB <= MAX_JOINED;
    }

    /** {@link #wouldJoin}, and they are within {@link #JOIN_DISTANCE} of each other ({@code distance}, blocks). */
    public static boolean joinsByItself(Stage a, Object quarryA, int massA, Stage b, Object quarryB, int massB,
                                        double distance) {
        return distance <= JOIN_DISTANCE && wouldJoin(a, quarryA, massA, b, quarryB, massB);
    }

    /**
     * Of two joining tremors, whether the first is the one that stays and grows while the other flows into it: the
     * heavier, the older (lower instance number) if they weigh the same.
     */
    public static boolean firstKeeps(int massA, int instanceA, int massB, int instanceB) {
        return massA != massB ? massA > massB : instanceA < instanceB;
    }

    /**
     * The two of {@code xz} (each {@code {x, z}}) nearest to each other, as their indices, the lower first; null for
     * fewer than two. A command's group of tremors joins pair by pair, the nearest two first, so none crawls far.
     */
    public static int[] nearestPair(double[][] xz) {
        int[] best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (int i = 0; i < xz.length; i++) {
            for (int j = i + 1; j < xz.length; j++) {
                double d = Math.hypot(xz[i][0] - xz[j][0], xz[i][1] - xz[j][1]);
                if (d < bestDistance) {
                    bestDistance = d;
                    best = new int[]{i, j};
                }
            }
        }
        return best;
    }

    /** A heavy tremor divides once it has been DORMANT, its calmest stage, this long (game ticks: 30 seconds). */
    public static final int CALM_TICKS = 30 * 20;
    /** The half that divides off crawls this many side lengths ({@code sigmaSide}) of the heavy hill away... */
    static final double AWAY_SIDES = 3;
    /** ...and up to this many blocks more, by chance. */
    static final double AWAY_MORE = 3;
    /** ...to one side, turned up to this much (radians) to the front or back by chance: never the same way twice. */
    static final double AWAY_TURN = Math.toRadians(35);

    /** The masses a tremor of {@code mass} divides into: the half it keeps (the bigger one) and the half that goes. */
    public static int[] halves(int mass) {
        return new int[]{(mass + 1) / 2, mass / 2};
    }

    /**
     * Where the half that divides off a tremor at {@code x, z} heading {@code forwardX, forwardZ} crawls to: to one
     * side of it ({@code side} below 0.5 its left, else its right), {@link #AWAY_SIDES} side lengths ({@code sigmaSide},
     * of the dividing hill) away and up to {@link #AWAY_MORE} more ({@code more}, 0..1), turned by {@code turn} (0..1:
     * up to {@link #AWAY_TURN} to the back, to the front). Returns {@code {x, z}}.
     */
    public static double[] away(double x, double z, double forwardX, double forwardZ, double sigmaSide, double side,
                                double more, double turn) {
        double length = Math.hypot(forwardX, forwardZ);
        double heading = length < 1e-9 ? 0 : Math.atan2(forwardZ, forwardX);
        double angle = heading + (side < 0.5 ? -Math.PI / 2 : Math.PI / 2) + (turn * 2 - 1) * AWAY_TURN;
        double distance = AWAY_SIDES * sigmaSide + AWAY_MORE * more;
        return new double[]{x + Math.cos(angle) * distance, z + Math.sin(angle) * distance};
    }

    private static boolean hunting(Stage stage) {
        return stage == Stage.HUNTING || stage == Stage.AWAKENING;
    }

    /** The height of a hill of {@code mass}: the configured {@code height} times the square root of the mass, at most {@link #MAX_HEIGHT}. */
    public static double height(double height, double mass) {
        return Math.min(MAX_HEIGHT, height * Math.sqrt(Math.max(0, mass)));
    }

    /** How much longer and wider than one of mass 1 a hill of {@code mass} is: the cube root of the mass. */
    public static double lengthScale(double mass) {
        return Math.max(MIN_LENGTH_SCALE, Math.cbrt(Math.max(0, mass)));
    }

    /**
     * How much slower than one of mass 1 a tremor of {@code mass} crawls: not at all below {@link #HUGE} (the owner,
     * 2026-11-20: merged ones must not fall behind for nothing, it should get harder), and one over the fourth root of
     * the mass from there up, where the huge one's own rules and its police do the catching.
     */
    public static double speedScale(double mass) {
        return mass < HUGE ? 1 : 1 / Math.sqrt(Math.sqrt(mass));
    }

    /** The old {@link #speedScale}, one over the fourth root of the mass at every mass: the lair's big one keeps it. */
    public static double heavyScale(double mass) {
        return 1 / Math.sqrt(Math.sqrt(Math.max(1, mass)));
    }

    /**
     * One tremor (mass 1, or less while it flows away) is the smooth lump a tremor always was; two flowed together
     * (mass {@link #TORN_MASS}) are wholly torn. Torn only from mass 3 to 11, the heaps of the ritual's gathering read
     * as even stepped cones for a second or two after each joining (the film), while their drawn mass was still low.
     */
    static final double SMOOTH_MASS = 1, TORN_MASS = 2;

    /**
     * How torn a hill of {@code mass} is ({@link BumpParams#ragged}), 0..1: every heap of joined tremors, from the
     * first joining on (the owner: everything the creature makes is torn and random, never a neat stepped pyramid);
     * eased in between, so a hill tears as it grows, over the time its mass takes to grow.
     */
    public static double ragged(double mass) {
        return eased(0, 1, (mass - SMOOTH_MASS) / (TORN_MASS - SMOOTH_MASS));
    }

    /** The shape of {@code base} (one of mass 1) at {@code mass}: its height and lengths as above, torn as above. */
    public static BumpParams shape(BumpParams base, double mass) {
        return base.scaled(lengthScale(mass)).withAmplitude(height(base.amplitude(), mass)).withRagged(ragged(mass));
    }


    /**
     * The drawn mass {@code share} (clamped to 0..1) of the way from {@code from} to {@code to}, eased in and out, so a
     * hill starts and ends a change of size gently instead of at once.
     */
    public static double eased(double from, double to, double share) {
        double t = Math.max(0, Math.min(1, share));
        return from + (to - from) * t * t * (3 - 2 * t);
    }
}
