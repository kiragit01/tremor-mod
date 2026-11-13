package tremor.core.depth;

/**
 * How the creature's body bends and swims ({@link DepthBody} lies straight in its own space): every slice of it lies
 * where the head's tip passed as far back along the head's own path as the slice is along the body, so it bends
 * through its turns as a moray does instead of sweeping round behind its head like a rod; and a slow swimming wave runs
 * down it from head to tail, growing toward the tail, made of a few waves of unrelated lengths and paces so that it
 * never shows a pattern.
 * <p>
 * The bend is given as each slice's offset across the head's straight axis ({@code v} up and {@code w} across, in the
 * head's axes): the blocks only slide, never turn, so the skin's lattice stays whole. The head, the eye and the maw (up
 * to {@link #RIGID}) stay rigid with the head; the offsets come in over the next stretch, and a slice never stands
 * farther across from its neighbour than {@link #MAX_SLOPE} a block, so a sharp turn (or one in place) is cut short
 * rather than tearing the body.
 * <p>
 * The head's path is recorded as it goes ({@link #record}); the shape itself ({@link #offsets}) is pure: the path, the
 * head's pose and the time.
 */
public final class DepthSpine {
    /** Rigid with the head up to here ({@code u}); bending wholly from {@link #BEND_FULL}. */
    public static final double RIGID = 100, BEND_FULL = 200;
    /** The most a slice stands across from the one before it (blocks a block). */
    public static final double MAX_SLOPE = 1;
    /** A move of the head farther than this between two records is a cut (a teleport): the path starts afresh. */
    public static final double JUMP = 16;
    /** Points nearer together than this are not recorded. */
    private static final double SPACING = 0.5;
    private static final int CAP = 4096;
    /**
     * The swimming waves across ({@code w}) and up ({@code v}): each its height at the tail (blocks), its length
     * (blocks) and its period (seconds; positive: the crests run toward the tail) and its phase. Lengths and periods
     * share no ratio, so the sum never repeats.
     */
    static final double[][] ACROSS = {{7, 233, 13.1, 0.3}, {4, 151, 8.3, 2.1}, {1.6, 89, 5.3, 4.4}};
    private static final double[][] UP = {{3, 197, 11.7, 1.2}, {1.3, 113, 7.1, 3.0}};

    private final double[] xs = new double[CAP], ys = new double[CAP], zs = new double[CAP];
    /** The newest point's index and how many there are (a ring). */
    private int newest = -1, count;

    /** Forgets the path: the body lies straight behind the head again. */
    public void clear() {
        newest = -1;
        count = 0;
    }

    /** How many points of the path are kept. */
    public int size() {
        return count;
    }

    /** Records where the head's tip is now; a jump starts the path afresh. */
    public void record(double x, double y, double z) {
        if (count > 0) {
            double dx = x - xs[newest], dy = y - ys[newest], dz = z - zs[newest], d2 = dx * dx + dy * dy + dz * dz;
            if (d2 > JUMP * JUMP) {
                clear();
            } else if (d2 < SPACING * SPACING) {
                return;
            }
        }
        newest = (newest + 1) % CAP;
        xs[newest] = x;
        ys[newest] = y;
        zs[newest] = z;
        count = Math.min(CAP, count + 1);
    }

    /**
     * Each slice's offset across the head's axis at {@code t} seconds, into {@code dv} (up) and {@code dw} (across),
     * one per slice of {@link DepthBody} (its middle at {@code u = i + 0.5}): where the head's path lies that far back
     * along it, faded in past {@link #RIGID}, plus the swimming wave, kept within {@link #MAX_SLOPE} of the slice before.
     * Behind the oldest point of the path it goes on straight the way the path last went.
     */
    public void offsets(DepthChase.Pose pose, double t, double[] dv, double[] dw) {
        double[] f = pose.f();
        // Walking back from the tip: the current segment runs from (ax..) at arc sa to (bx..) at arc sb.
        double ax = pose.x(), ay = pose.y(), az = pose.z(), sa = 0;
        double bx = ax - f[0], by = ay - f[1], bz = az - f[2], sb = 1;
        double dirX = -f[0], dirY = -f[1], dirZ = -f[2];
        int left = count, at = newest;
        boolean straight = count == 0;
        if (!straight) {
            bx = xs[at];
            by = ys[at];
            bz = zs[at];
            sb = Math.sqrt(sq(bx - ax) + sq(by - ay) + sq(bz - az));
        }
        int n = Math.min(dv.length, dw.length);
        for (int i = 0; i < n; i++) {
            double a = i + 0.5;
            while (!straight && sb < a) {
                // On to the next older point; the last one's way goes on straight behind it.
                double l = sb - sa;
                if (l > 1e-9) {
                    dirX = (bx - ax) / l;
                    dirY = (by - ay) / l;
                    dirZ = (bz - az) / l;
                }
                ax = bx;
                ay = by;
                az = bz;
                sa = sb;
                left--;
                if (left <= 0) {
                    straight = true;
                    break;
                }
                at = (at - 1 + CAP) % CAP;
                bx = xs[at];
                by = ys[at];
                bz = zs[at];
                sb = sa + Math.sqrt(sq(bx - ax) + sq(by - ay) + sq(bz - az));
            }
            double qx, qy, qz;
            if (straight) {
                qx = ax + dirX * (a - sa);
                qy = ay + dirY * (a - sa);
                qz = az + dirZ * (a - sa);
            } else {
                double k = sb - sa > 1e-9 ? (a - sa) / (sb - sa) : 0;
                qx = ax + (bx - ax) * k;
                qy = ay + (by - ay) * k;
                qz = az + (bz - az) * k;
            }
            double[] b = pose.body(qx, qy, qz);
            double blend = smooth((a - RIGID) / (BEND_FULL - RIGID));
            double v = blend * b[1] + wave(UP, a, t), w = blend * b[2] + wave(ACROSS, a, t);
            if (i > 0) {
                v = Math.max(dv[i - 1] - MAX_SLOPE, Math.min(dv[i - 1] + MAX_SLOPE, v));
                w = Math.max(dw[i - 1] - MAX_SLOPE, Math.min(dw[i - 1] + MAX_SLOPE, w));
            }
            dv[i] = v;
            dw[i] = w;
        }
    }

    /** The swimming wave {@code waves} at {@code u} along the body: nothing to the rigid head, growing to the tail. */
    static double wave(double[][] waves, double u, double t) {
        double e = Math.max(0, Math.min(1, (u - RIGID) / (DepthBody.LENGTH - RIGID)));
        if (e <= 0) {
            return 0;
        }
        double sum = 0;
        for (double[] k : waves) {
            sum += k[0] * Math.sin(2 * Math.PI * (u / k[1] - t / k[2]) + k[3]);
        }
        return sum * Math.pow(e, 1.4);
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    private static double sq(double x) {
        return x * x;
    }
}
