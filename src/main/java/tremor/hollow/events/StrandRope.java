package tremor.hollow.events;

/**
 * One strand across the way as a rope (event 10, {@link Tentacles}; the owner, 2026-12-05: «можно дать очень хорошую
 * физику жгутам и чел сам будет решать как с ними бороться»): points a little apart along it, both ends held in the
 * rock, each point going on as it went and falling, then held to its neighbours as far apart as the strand is long
 * there, and never farther from an end in the rock than the strand is long from that end (so it does not stretch under
 * its own weight). It sags under its own weight; what comes into it (a body: {@link Keep}) pushes its points out and
 * so pulls it taut, and how much longer than itself the way round that body is ({@link #taut}) is how hard it holds;
 * torn ({@link #tear}), its two halves swing from their own ends. Plain Java: the server lays the strands by how they hang at rest
 * ({@link TentacleRules}), each client steps its own a tick at a time.
 */
public final class StrandRope {
    /** Its points lie this far apart along it at rest (blocks). */
    public static final double SPACING = 0.14;
    /** A point falls this much faster a tick (blocks) and keeps this share of its speed. */
    public static final double WEIGHT = 0.045, KEEP = 0.93;
    /** It is held to itself in so many passes a tick. */
    public static final int PASSES = 8;

    /** What a strand's points are kept out of: a point {@code i} that has come into something is put out of it. */
    public interface Keep {
        /** {@code last}: the tick's last pass (the blocks are asked once a tick, the bodies every pass). */
        void out(StrandRope rope, int i, boolean last);
    }

    public final int n;
    /** Its points now, a tick ago (their speed) and at the last tick's end (drawn between the two). */
    public final double[] x, y, z, px, py, pz, ox, oy, oz;
    /** Each stretch between two points: how long as laid, and how many times that now (wounded or pulled loose: more). */
    public final double[] rest, more;
    /** The stretch torn through (-1: whole). */
    public int torn = -1;
    /** How long it is from its first end to each point, by itself, now. */
    private final double[] arc;

    /** A strand {@code length} long from {@code a} to {@code b} ({@code x, y, z}), hanging at rest. */
    public StrandRope(double[] a, double[] b, double length) {
        n = Math.max(4, (int) Math.ceil(length / SPACING) + 1);
        x = new double[n];
        y = new double[n];
        z = new double[n];
        arc = new double[n];
        rest = new double[n - 1];
        more = new double[n - 1];
        double chord = Math.sqrt(sq(b[0] - a[0]) + sq(b[1] - a[1]) + sq(b[2] - a[2]));
        // Begun as a shallow bow under its chord, about as deep as its slack lets it hang; then let hang.
        double sag = Math.hypot(b[0] - a[0], b[2] - a[2]) * Math.sqrt(Math.max(0, 0.375 * (length / Math.max(1e-6, chord) - 1)));
        for (int i = 0; i < n; i++) {
            double t = i / (double) (n - 1);
            x[i] = a[0] + (b[0] - a[0]) * t;
            y[i] = a[1] + (b[1] - a[1]) * t - sag * 4 * t * (1 - t);
            z[i] = a[2] + (b[2] - a[2]) * t;
        }
        java.util.Arrays.fill(rest, length / (n - 1));
        java.util.Arrays.fill(more, 1);
        px = x.clone();
        py = y.clone();
        pz = z.clone();
        ox = x.clone();
        oy = y.clone();
        oz = z.clone();
        settle(60, null);
    }

    /** So many ticks pass with nobody watching: it hangs still after (nothing drawn starts mid-swing). */
    public void settle(int ticks, Keep keep) {
        for (int k = 0; k < ticks; k++) {
            step(keep);
            for (int i = 0; i < n; i++) { // half its speed gone each tick: it comes to rest soon
                px[i] += (x[i] - px[i]) * 0.5;
                py[i] += (y[i] - py[i]) * 0.5;
                pz[i] += (z[i] - pz[i]) * 0.5;
            }
        }
        System.arraycopy(x, 0, ox, 0, n);
        System.arraycopy(y, 0, oy, 0, n);
        System.arraycopy(z, 0, oz, 0, n);
    }

    /** Point {@code i} is given this much more speed (blocks a tick); an end in the rock takes none. */
    public void push(int i, double dx, double dy, double dz) {
        if (i > 0 && i < n - 1) {
            px[i] -= dx;
            py[i] -= dy;
            pz[i] -= dz;
        }
    }

    /** One tick. */
    public void step(Keep keep) {
        for (int i = 0; i < n; i++) {
            ox[i] = x[i];
            oy[i] = y[i];
            oz[i] = z[i];
            if (i == 0 || i == n - 1) {
                continue;
            }
            double vx = (x[i] - px[i]) * KEEP, vy = (y[i] - py[i]) * KEEP, vz = (z[i] - pz[i]) * KEEP;
            px[i] = x[i];
            py[i] = y[i];
            pz[i] = z[i];
            x[i] += vx;
            y[i] += vy - WEIGHT;
            z[i] += vz;
        }
        for (int i = 0; i + 1 < n; i++) {
            arc[i + 1] = arc[i] + rest[i] * more[i];
        }
        for (int pass = 0; pass < PASSES; pass++) {
            for (int k = 0; k + 1 < n; k++) {
                int i = pass % 2 == 0 ? k : n - 2 - k; // from one end, then from the other
                if (i == torn) {
                    continue;
                }
                double dx = x[i + 1] - x[i], dy = y[i + 1] - y[i], dz = z[i + 1] - z[i];
                double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < 1e-9) {
                    continue;
                }
                double off = (d - rest[i] * more[i]) / d;
                double a = i == 0 ? 0 : i + 1 == n - 1 ? 1 : 0.5, b = i + 1 == n - 1 ? 0 : i == 0 ? 1 : 0.5;
                x[i] += dx * off * a;
                y[i] += dy * off * a;
                z[i] += dz * off * a;
                x[i + 1] -= dx * off * b;
                y[i + 1] -= dy * off * b;
                z[i + 1] -= dz * off * b;
            }
            for (int i = 1; i < n - 1; i++) { // no farther from an end it still hangs from than it is long from there
                if (torn < 0 || i <= torn) {
                    within(i, 0, arc[i]);
                }
                if (torn < 0 || i > torn) {
                    within(i, n - 1, arc[n - 1] - arc[i]);
                }
            }
            if (keep != null) {
                for (int i = 1; i < n - 1; i++) {
                    keep.out(this, i, pass == PASSES - 1);
                }
            }
        }
    }

    private void within(int i, int end, double most) {
        double dx = x[i] - x[end], dy = y[i] - y[end], dz = z[i] - z[end], d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d > most) {
            x[i] = x[end] + dx * most / d;
            y[i] = y[end] + dy * most / d;
            z[i] = z[end] + dz * most / d;
        }
    }

    /** Whether it hangs through cell {@code x, y, z}: a point of it lies there (a block is not put into it). */
    public boolean passes(int x, int y, int z) {
        for (int i = 0; i < n; i++) {
            if (Math.floor(this.x[i]) == x && Math.floor(this.y[i]) == y && Math.floor(this.z[i]) == z) {
                return true;
            }
        }
        return false;
    }

    /** It is torn through between points {@code i} and {@code i + 1}: each half hangs from its own end from now on. */
    public void tear(int i) {
        torn = Math.max(1, Math.min(n - 3, i));
    }

    /**
     * How much longer than the strand is by itself the way from its one end to point {@code a}, along it to point
     * {@code b} and on to its other end is (0.03: by three hundredths): what holds points {@code a} to {@code b} out
     * (a body) pulls it that taut; nothing or less: it is slack round it.
     */
    public double taut(int a, int b) {
        double way = Math.sqrt(sq(x[a] - x[0]) + sq(y[a] - y[0]) + sq(z[a] - z[0]))
                + Math.sqrt(sq(x[n - 1] - x[b]) + sq(y[n - 1] - y[b]) + sq(z[n - 1] - z[b])), own = 0;
        for (int i = 0; i + 1 < n; i++) {
            own += rest[i] * more[i];
            if (i >= a && i < b) {
                way += Math.sqrt(sq(x[i + 1] - x[i]) + sq(y[i + 1] - y[i]) + sq(z[i + 1] - z[i]));
            }
        }
        return way / own - 1;
    }

    /**
     * Where the place {@code f} along its points (2.5: halfway between points 2 and 3) is, {@code partial} of the way
     * from the last tick's end to now, into {@code out}; torn, a place on the torn stretch is its nearer end.
     */
    public void point(double f, double partial, double[] out) {
        f = Math.max(0, Math.min(n - 1, f));
        int i = Math.min(n - 2, (int) f);
        double t = f - i;
        if (i == torn) {
            t = t < 0.5 ? 0 : 1;
        }
        double ax = ox[i] + (x[i] - ox[i]) * partial, ay = oy[i] + (y[i] - oy[i]) * partial, az = oz[i] + (z[i] - oz[i]) * partial;
        double bx = ox[i + 1] + (x[i + 1] - ox[i + 1]) * partial, by = oy[i + 1] + (y[i + 1] - oy[i + 1]) * partial;
        double bz = oz[i + 1] + (z[i + 1] - oz[i + 1]) * partial;
        out[0] = ax + (bx - ax) * t;
        out[1] = ay + (by - ay) * t;
        out[2] = az + (bz - az) * t;
    }

    private static double sq(double v) {
        return v * v;
    }
}
