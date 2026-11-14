package tremor.core.depth;

import java.util.Random;

/**
 * The Depth's route, made anew for every run from a seed: a start (where the first frame's sequence ends), then
 * {@value #SHELTERS} shelters, then the hole in the wall. Each leg is {@value #LEG_MIN} to {@value #LEG_MAX} blocks long
 * (a sprint-swim of 10 to 13 seconds against 15 seconds of air: vanilla's sprint-swim is {@value #SWIM} blocks a
 * second, its drag holding it there), turned a little to the side of the last (8 to 30 degrees) and a little higher
 * or lower (3 to 10 blocks), so it wanders; but it never strays more than
 * {@value #WANDER_DEGREES} degrees from the way it set off, so it never doubles back, and stays within a band of depth
 * round the start, well under the surface and over the floor.
 * <p>
 * The route is also the creature's way: it comes along it from behind, its head on the route at a distance {@code s}
 * along it ({@link #point}), facing along it ({@link #heading}); before the start the route runs straight back, past
 * the hole straight on.
 */
public final class DepthRoute {
    public static final int SHELTERS = 7;
    /** Vanilla's sprint-swim (blocks a second), measured in the Depth: 0.02 a tick of push against a drag of 0.9. */
    public static final double SWIM = 3.92;
    public static final double LEG_MIN = 39, LEG_MAX = 51;
    public static final double TURN_MIN_DEGREES = 8, TURN_MAX_DEGREES = 30, DY_MIN = 3, DY_MAX = 10;
    public static final double WANDER_DEGREES = 60;
    /** How far the route may go above and below the start (blocks): 20 under the surface, far over the floor. */
    public static final double ABOVE = 18, BELOW = 60;
    /**
     * The lowest the route goes, whatever its start (a height in the Depth, whose bottom is 0): well above
     * {@code DepthLunge.FLOOR_Y}, under which a swimmer is out of bounds and taken from below, and the drag that keeps
     * them 50 blocks off the bottom, which must never be seen (the owner, 2026-11-14).
     */
    public static final double LOWEST = 85;
    /** The way it sets off: away from where the creature passed (+z), within this many degrees of -z. */
    public static final double SET_OFF_DEGREES = 40;
    /** The chord over which the creature's heading is taken: its turns are spread over this much of its way. */
    public static final double CHORD = 50;

    /** Points 0 (start) to {@code SHELTERS + 1} (the hole), and the distance along the route to each. */
    private final double[] x, y, z, s;

    private DepthRoute(double[] x, double[] y, double[] z, double[] s) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.s = s;
    }

    /** The route of {@code seed} from the start {@code (sx, sy, sz)}. */
    public static DepthRoute of(long seed, double sx, double sy, double sz) {
        return of(seed, sx, sy, sz, Double.NaN, Double.NaN);
    }

    /**
     * The route of {@code seed} from the start {@code (sx, sy, sz)}, setting off at the world yaw {@code setOffYaw}
     * (radians; 0 toward -z, a quarter turn toward +x) with a first leg {@code firstLeg} blocks long: laid from where
     * the player is when the chase begins, away from the creature, its first shelter at the edge of sight. Either NaN:
     * drawn from the seed as ever.
     */
    public static DepthRoute of(long seed, double sx, double sy, double sz, double setOffYaw, double firstLeg) {
        return of(seed, sx, sy, sz, setOffYaw, firstLeg, 3);
    }

    /**
     * Each leg's shortest and longest (blocks) on the world's {@code difficulty} (1 easy, 2 normal, 3 hard; anything
     * else as hard), so that the chase stays a breath behind the slowest player as well as the fastest: a player at 60%
     * of a sprint-swim has some 35 blocks of air, and from a pocket to the next one they also drop out and climb up a
     * throat (some 14 blocks more). On easy they reach every pocket with a little air to spare; on normal the legs are
     * longer (the owner swam past every other shelter at 18 to 22), so a slow swimmer must not dawdle; hard keeps the
     * legs a fast player needs. Provisional.
     */
    public static double[] legs(int difficulty) {
        return switch (difficulty) {
            case 1 -> new double[]{13, 17};
            case 2 -> new double[]{26, 32};
            default -> new double[]{LEG_MIN, LEG_MAX};
        };
    }

    /**
     * The first leg on {@code difficulty}: at most {@code shortOfSight} (the edge of sight less a margin), and no longer
     * than the difficulty's longest leg and a throat's climb (from the arrival there is no drop out of a pocket).
     */
    public static double firstLeg(int difficulty, double shortOfSight) {
        return Math.max(12, Math.min(shortOfSight, legs(difficulty)[1] + 7));
    }

    /** {@link #of(long, double, double, double, double, double)} with the legs of {@code difficulty} ({@link #legs}). */
    public static DepthRoute of(long seed, double sx, double sy, double sz, double setOffYaw, double firstLeg,
                                int difficulty) {
        double[] legs = legs(difficulty);
        Random random = new Random(seed);
        int n = SHELTERS + 2;
        double[] x = new double[n], y = new double[n], z = new double[n], s = new double[n];
        x[0] = sx;
        y[0] = sy;
        z[0] = sz;
        double setOff = Math.toRadians((random.nextDouble() * 2 - 1) * SET_OFF_DEGREES), yaw = setOff;
        if (!Double.isNaN(setOffYaw)) {
            setOff = yaw = setOffYaw;
        }
        double wander = Math.toRadians(WANDER_DEGREES);
        for (int i = 1; i < n; i++) {
            if (i > 1) {
                double turn = Math.toRadians(TURN_MIN_DEGREES + random.nextDouble() * (TURN_MAX_DEGREES - TURN_MIN_DEGREES));
                if (random.nextBoolean()) {
                    turn = -turn;
                }
                if (Math.abs(yaw + turn - setOff) > wander) {
                    turn = -turn;
                }
                yaw += turn;
            }
            double dy = DY_MIN + random.nextDouble() * (DY_MAX - DY_MIN);
            if (random.nextBoolean()) {
                dy = -dy;
            }
            double lo = Math.max(sy - BELOW, LOWEST), hi = Math.max(lo, sy + ABOVE);
            if (y[i - 1] + dy > hi || y[i - 1] + dy < lo) {
                dy = -dy;
            }
            double leg = legs[0] + random.nextDouble() * (legs[1] - legs[0]);
            if (i == 1 && !Double.isNaN(firstLeg)) {
                leg = firstLeg;
            }
            // A short leg climbs or sinks less, so the way between pockets is never steep.
            dy = Math.signum(dy) * Math.min(Math.abs(dy), leg / 3);
            // Turned back from one bound, a big step may pass the other where the band is narrow (a low start).
            dy = Math.max(lo, Math.min(hi, y[i - 1] + dy)) - y[i - 1];
            double flat = Math.sqrt(leg * leg - dy * dy);
            x[i] = x[i - 1] + flat * Math.sin(yaw);
            y[i] = y[i - 1] + dy;
            z[i] = z[i - 1] - flat * Math.cos(yaw);
            s[i] = s[i - 1] + leg;
        }
        return new DepthRoute(x, y, z, s);
    }

    /** The number of points: the start, the shelters, the hole. */
    public int count() {
        return x.length;
    }

    public double x(int i) {
        return x[i];
    }

    public double y(int i) {
        return y[i];
    }

    public double z(int i) {
        return z[i];
    }

    /** The distance along the route from the start to point {@code i}. */
    public double s(int i) {
        return s[i];
    }

    /** The distance along the route from the start to the hole. */
    public double length() {
        return s[s.length - 1];
    }

    /** The index of the hole in the wall. */
    public int hole() {
        return x.length - 1;
    }

    /** The point {@code at} blocks along the route (before the start straight back, past the hole straight on). */
    public double[] point(double at) {
        int last = x.length - 1;
        int i = 0;
        if (at >= s[last]) {
            i = last - 1;
        } else if (at > 0) {
            while (s[i + 1] < at) {
                i++;
            }
        }
        double f = (at - s[i]) / (s[i + 1] - s[i]);
        return new double[]{x[i] + (x[i + 1] - x[i]) * f, y[i] + (y[i + 1] - y[i]) * f, z[i] + (z[i + 1] - z[i]) * f};
    }

    /**
     * The way the creature faces with its head {@code at} blocks along the route (a unit vector): from where the route
     * was a {@link #CHORD} back to where its head is, so it turns slowly and never at once.
     */
    public double[] heading(double at) {
        double[] a = point(at - CHORD), b = point(at);
        double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return new double[]{dx / len, dy / len, dz / len};
    }
}
