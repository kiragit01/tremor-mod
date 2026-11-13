package tremor.core.depth;

/**
 * The Depth's answer to whoever swims out of its reach (with a potion of water breathing, say): out of bounds for
 * {@value #OUT_FOR} seconds (farther than {@value #FAR} blocks from the route, or from where the first frame is played
 * before there is a route, or deeper than {@value #FLOOR_Y} over the floor), the same enormous creature comes up from
 * the bottom straight under them and swallows them, "like the moray": for {@value #WARN} seconds a rumble swells from
 * below and the drifting snow begins to be drawn down, while its head creeps up out of the dark to the edge of sight;
 * then over {@value #RISE} seconds it rises, maw first, faster and faster, the maw opening wide, and closes over them,
 * seen all the while. Times are seconds since it began.
 */
public final class DepthLunge {
    public static final double OUT_FOR = 4, FAR = 64, FLOOR_Y = 24;
    public static final double WARN = 2, RISE = 2.5;
    /**
     * How far under the player its tip starts (beyond sight), how far past their middle it goes by the end, and how fast
     * it creeps up while the warning swells (blocks a second): it reaches the edge of sight (46 under them at the
     * visibility of 48) as the rise begins, so the whole rise is seen.
     */
    public static final double FROM = 66, OVER = 8, CREEP = 10;
    /** Where the rise begins, and how fast it gathers speed over it (blocks a second, each second). */
    private static final double EDGE = FROM - CREEP * WARN, SURGE = 2 * (EDGE + OVER - CREEP * RISE) / (RISE * RISE);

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
        double s = Math.max(0, Math.min(WARN + RISE, since));
        if (s <= WARN) {
            return FROM - CREEP * s;
        }
        // Faster and faster from there: a lunge, not a glide.
        double t = s - WARN;
        return EDGE - CREEP * t - SURGE * t * t / 2;
    }

    /**
     * How far open its maw is: already half open as it creeps up into sight over the warning's last second (shut, the
     * teeth lie sunk in the head and the ring is not seen coming), wide by a second into the rise, closing over them at
     * its end.
     */
    public static double maw(double since) {
        double open = 0.5 * smooth(since - (WARN - 1)) + 0.5 * smooth((since - WARN) / 1.0);
        return open * (1 - 0.75 * smooth((since - WARN - 0.82 * RISE) / (0.18 * RISE)));
    }

    /** How strong the warning is (the rumble, the snow drawn down), 0..1, swelling from the start. */
    public static double dread(double since) {
        return smooth(since / (WARN + 0.5 * RISE));
    }

    /** Whether it is over: the player swallowed. */
    public static boolean done(double since) {
        return since >= WARN + RISE;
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
