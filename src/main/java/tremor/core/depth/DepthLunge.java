package tremor.core.depth;

/**
 * The Depth's answer to whoever swims out of its reach (with a potion of water breathing, say): out of bounds for
 * {@value #OUT_FOR} seconds (farther than {@value #FAR} blocks from the route, or from where the first frame is played
 * before there is a route, or deeper than {@value #FLOOR_Y} over the floor), the same enormous creature comes up from
 * the bottom straight under them and swallows them, "like the moray": for {@value #WARN} seconds a rumble swells from
 * below and the drifting snow begins to be drawn down; then over {@value #RISE} seconds its head rises from far under
 * them, maw first, faster and faster, the maw opening wide, braking as it comes over them, and shuts behind them once
 * they are inside it. Times are seconds since it began.
 */
public final class DepthLunge {
    public static final double OUT_FOR = 4, FAR = 64, FLOOR_Y = 24;
    public static final double WARN = 2, RISE = 2.5;
    /** How far under the player its tip starts (beyond sight), and how far past their middle it goes by the end. */
    public static final double FROM = 90, OVER = 9;
    /**
     * It brakes from when its tip is this far under the player (blocks), gulping them in rather than ramming through;
     * its maw starts to shut only once they are {@link #SHUT_FROM} blocks inside it, past the teeth and the plates.
     */
    public static final double BRAKE = 6, SHUT_FROM = 3;
    /** How long it holds still, shut over them, before they are swallowed (seconds). */
    public static final double HOLD = 0.4;
    /** The rise's speeding part: up to {@link #KNEE} of it the tip goes {@code SPEED_UP * x^1.25}. */
    private static final double KNEE, SPEED_UP;

    static {
        // The braking is even, from the speed the rise reached down to none at OVER past the player, so the knee is
        // where the braking distance (BRAKE + OVER) equals half the speed there times what is left of the rise.
        double ratio = (BRAKE + OVER) / (0.625 * (FROM - BRAKE));
        KNEE = 1 / (1 + ratio);
        SPEED_UP = (FROM - BRAKE) / Math.pow(KNEE, 1.25);
    }

    private DepthLunge() {
    }

    /** Whether a player at {@code (px, py, pz)} is out of bounds: off the route, or round {@code (ax, az)} before it. */
    public static boolean out(double px, double py, double pz, DepthRoute route, double ax, double az) {
        if (py < FLOOR_Y) {
            return true;
        }
        if (route == null) {
            return Math.hypot(px - ax, pz - az) > FAR;
        }
        double best = Double.MAX_VALUE;
        for (int i = 0; i + 1 < route.count(); i++) {
            best = Math.min(best, toSegment(px, py, pz, route, i));
        }
        return best > FAR;
    }

    private static double toSegment(double px, double py, double pz, DepthRoute r, int i) {
        double ax = r.x(i), ay = r.y(i), az = r.z(i), dx = r.x(i + 1) - ax, dy = r.y(i + 1) - ay, dz = r.z(i + 1) - az;
        double l2 = dx * dx + dy * dy + dz * dz;
        double f = l2 < 1e-9 ? 0 : Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy + (pz - az) * dz) / l2));
        double qx = ax + dx * f - px, qy = ay + dy * f - py, qz = az + dz * f - pz;
        return Math.sqrt(qx * qx + qy * qy + qz * qz);
    }

    /** How far under the player's middle its head's tip is (blocks; negative once past them). */
    public static double below(double since) {
        double x = Math.max(0, Math.min(1, (since - WARN) / RISE));
        // Faster and faster, a lunge; then it brakes evenly as its maw comes over them, to a stop with them inside.
        if (x <= KNEE) {
            return FROM - SPEED_UP * Math.pow(x, 1.25);
        }
        double v = 1.25 * SPEED_UP * Math.pow(KNEE, 0.25), d = x - KNEE;
        return BRAKE - v * d + 0.5 * v / (1 - KNEE) * d * d;
    }

    /**
     * How far open its maw is: wide by a second into the rise, and shut only behind the player: wide while they are
     * still at its rim, shutting from {@link #SHUT_FROM} blocks inside to wholly shut half a block short of where it
     * stops, so the teeth or the plates close after them, never through them.
     */
    public static double maw(double since) {
        double open = smooth((since - WARN) / 1.0), inside = -below(since);
        return open * (1 - smooth((inside - SHUT_FROM) / (OVER - 0.5 - SHUT_FROM)));
    }

    /** How strong the warning is (the rumble, the snow drawn down), 0..1, swelling from the start. */
    public static double dread(double since) {
        return smooth(since / (WARN + 0.5 * RISE));
    }

    /** Whether it is over: the player swallowed. */
    public static boolean done(double since) {
        return since >= WARN + RISE + HOLD;
    }

    /** Where its body lies, the player's middle at {@code (px, py, pz)}: head up, a little toward {@code (lx, lz)}. */
    public static DepthChase.Pose pose(double since, double px, double py, double pz, double lx, double lz) {
        double l = Math.max(1e-9, Math.hypot(lx, lz));
        double[] f = {0.08 * lx / l, 1, 0.08 * lz / l};
        double n = Math.sqrt(f[0] * f[0] + 1 + f[2] * f[2]);
        f[0] /= n;
        f[1] /= n;
        f[2] /= n;
        // Its axis through the player: the maw comes straight at them however it leans.
        double back = below(since) / f[1];
        return DepthChase.Pose.facing(px - f[0] * back, py - f[1] * back, pz - f[2] * back, f);
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
