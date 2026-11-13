package tremor.core.depth;

/**
 * The gaze of the Depth creature's eye: its pupils, white blocks hanging in the black. What makes them pupils is what
 * they do, so all of that is here and none of it is drawn. When the eye opens each darts about the black on its own,
 * tumbling; then, one after another, they find the player: each snaps to its place in one knot, turns a face to the
 * player and is still. They stay still while the player does. The knot moves only in sudden small jumps, an eye's own:
 * when the place it ought to look at has moved far enough, or now and then to correct a small error; and each block
 * turns to the player in the same jump. A small move of the player is a jump of the knot (it is at the opening's edge
 * when they are a dozen degrees off the eye's own way), so it is seen to follow. Light on a pupil that holds on the
 * player shrinks it at once, and the opening the knot lives in draws shut over a moment, the knot with it; both widen
 * slowly once the light is gone: while it still looks for the player the opening stays wide, whatever the light, and
 * draws shut as it finds them. Now and then one pupil breaks off, tumbles for a moment and comes back, so the stare
 * is a living thing's and not a picture's.
 * <p>
 * Everything is in the eye's own axes (along the body, round it, out of the hide), in blocks from the middle of the
 * black, and is carried from frame to frame by {@link #advance}.
 */
public final class DepthGaze {
    /** How long after the eye begins to open it finds the player (seconds), and over how long its pupils then snap on. */
    public static final double FIND_AFTER = 1.1, FIND_OVER = 0.6;
    /** The knot jumps when it is this far from where it ought to look (blocks), or less far once {@link #SETTLE} is up. */
    public static final double DEAD = 0.3, SMALL = 0.06;
    /** The least time between two jumps, and the most a small error is left alone (seconds). */
    public static final double REST = 0.18, SETTLE = 1.1;
    /** The opening in the dark and in the light, as shares of the black's half axes. */
    public static final double OPEN_DARK = 0.85, OPEN_LIT = 0.68;
    /** How much of its size a pupil keeps in the light. */
    public static final double SHRUNK = 0.7;
    /** The most a pupil's facing is off the player (radians): each askew its own way, so none is a flat square. */
    public static final double ASKEW = Math.toRadians(16);
    /** The knot is at the opening's edge when the player is this far off the eye's own way (radians). */
    public static final double EDGE = Math.toRadians(12);
    /** How lively the stare is: pupils break off this many times as often as at first (the owner: livelier). */
    public static final double STIR = 2;

    private final int count, seed;
    /** Each pupil's place in the knot (along, round, out) and its size. */
    private final double[][] place;
    private final double halfA, halfB, knot, roll;
    /** Where each is now, its turning (w, x, y, z), how shrunk by light (0..1), and until when it has broken off. */
    private final double[][] at, turn;
    private final double[] shrunk, loose;
    private final boolean[] found;
    /** The camera the eye is fixed on (set at each jump), and the knot's jump under way. */
    private final double[] held = {0, 0, 1};
    private double gx, gy, fromX, fromY, toX, toY, jumpAt = Double.NaN, jumpFor, checkAt, lit, twitchAt = Double.NaN;
    private double opened, last = Double.NaN;

    /**
     * An eye whose black is {@code halfA} by {@code halfB} (half axes along and round, blocks) with the pupils of
     * {@code place}: each one's place in the knot (along, round, out of the black) and its size. A pupil that holds on
     * the player stands level with the body's own lines, give or take {@code roll} radians of its own.
     */
    public DepthGaze(double[][] place, double halfA, double halfB, double roll, int seed) {
        this.place = place;
        this.count = place.length;
        this.seed = seed;
        this.halfA = halfA;
        this.halfB = halfB;
        this.roll = roll;
        // How far the knot itself reaches from its middle.
        double reach = 0;
        for (double[] p : place) {
            reach = Math.max(reach, Math.hypot(p[0], p[1]) + p[3] / 2);
        }
        this.knot = reach;
        at = new double[count][3];
        turn = new double[count][];
        shrunk = new double[count];
        loose = new double[count];
        found = new boolean[count];
        for (int n = 0; n < count; n++) {
            turn[n] = start(n);
        }
    }

    public int count() {
        return count;
    }

    /** Where pupil {@code n} is now (along, round, out; live: read it, do not keep it). */
    public double[] at(int n) {
        return at[n];
    }

    /** Pupil {@code n}'s size now (blocks). */
    public double size(int n) {
        return place[n][3] * (1 - (1 - SHRUNK) * shrunk[n]);
    }

    /** Pupil {@code n}'s turning now, row by row, in the eye's axes. */
    public double[][] matrix(int n) {
        return matrix(turn[n]);
    }

    /** Whether pupil {@code n} has found the player and holds on them (not darting about, not broken off). */
    public boolean holds(int n) {
        return found[n] && !(loose[n] > 0);
    }

    /** The knot's middle now (along, round). */
    public double[] middle() {
        return new double[]{gx, gy};
    }

    /** How shut the opening is drawn by the light, 0 (dark, wide) to 1. */
    public double lit() {
        return lit;
    }

    /** The opening's half axes now (along, round): where the dark blocks round the black end and the pupils live. */
    public double[] opening() {
        double share = OPEN_DARK + (OPEN_LIT - OPEN_DARK) * smooth(lit);
        return new double[]{halfA * share, halfB * share};
    }

    /** How far the knot is spread now, of its own size: drawn together with the opening. */
    public double spread() {
        return opening()[0] / (halfA * OPEN_DARK);
    }

    /** Forgets everything: the eye is shut, and opens next as if for the first time. */
    public void shut() {
        opened = 0;
        jumpAt = twitchAt = last = Double.NaN;
        gx = gy = lit = 0;
        for (int n = 0; n < count; n++) {
            found[n] = false;
            shrunk[n] = loose[n] = 0;
            at[n][0] = at[n][1] = at[n][2] = 0;
        }
    }

    /**
     * Moves the gaze on by {@code dt} seconds at {@code t}: the camera at {@code (cx, cy, cz)} from the black's middle
     * in the eye's axes, {@code light[n]} how much light falls on pupil {@code n} (0..1).
     */
    public void advance(double t, double dt, double cx, double cy, double cz, double[] light) {
        if (!(dt > 0)) {
            return;
        }
        if (t < last || t > last + 1) {
            // The scene's time was set (a film's cut): what was timed by it starts afresh where it is.
            fromX = toX = gx;
            fromY = toY = gy;
            jumpAt = t - 1;
            jumpFor = 0.05;
            checkAt = t;
            twitchAt = Double.NaN;
        }
        last = t;
        opened += dt;
        double sum = 0;
        for (int n = 0; n < count; n++) {
            // Quick to shrink, slow to widen, as a pupil is; and only one that holds on the player minds the light.
            double want = found[n] ? Math.max(0, Math.min(1, light[n])) : 0;
            shrunk[n] += (want - shrunk[n]) * (1 - Math.exp(-dt / (want > shrunk[n] ? 0.08 : 0.9)));
            sum += want;
        }
        double mean = sum / count;
        lit += (mean - lit) * (1 - Math.exp(-dt / (mean > lit ? 0.25 : 1.6)));
        look(t, cx, cy, cz);
        twitch(t);
        double spread = spread();
        for (int n = 0; n < count; n++) {
            // The first of them (the biggest, the knot's middle) finds the player first, the rest in a ripple after it.
            if (!found[n] && opened >= FIND_AFTER + FIND_OVER * (n + unit(n, 1)) / count) {
                found[n] = true;
            }
            loose[n] = Math.max(0, loose[n] - dt);
            double[] p = at[n];
            if (!found[n]) {
                // Darting about the opening on its own: a new place every quarter to half a second, reached at once.
                double[] to = dart(n, t);
                ease(p, to[0], to[1], to[2], dt, 0.06);
                spin(n, t, dt, 0.6, 4.5);
                continue;
            }
            double x = gx + place[n][0] * spread, y = gy + place[n][1] * spread, z = place[n][2];
            if (loose[n] > 0) {
                // Broken off for a moment: a quick tumble a little way from its place.
                double[] d = Tumble.drift(t, seed + n * 31, 0.22 * spread, 1.4);
                ease(p, x + d[0], y + d[1], z + d[2], dt, 0.08);
                spin(n, t, dt, 4, 8);
                continue;
            }
            // In its place, each a touch later than the next, so a jump ripples through the knot.
            ease(p, x, y, z, dt, 0.012 + 0.03 * unit(n, 2));
            double[] goal = nearest(aim(n, held[0] - x, held[1] - y, held[2] - z), turn[n]);
            turn[n] = toward(turn[n], goal, 1 - Math.exp(-dt / 0.035));
        }
    }

    /** The eye's own jumps: where it is fixed, and the knot's middle on its way there. */
    private void look(double t, double cx, double cy, double cz) {
        if (opened < FIND_AFTER) {
            return;
        }
        boolean first = Double.isNaN(jumpAt);
        double[] want = wanted(cx, cy, cz);
        double off = Math.hypot(want[0] - toX, want[1] - toY);
        boolean resting = !first && t < jumpAt + jumpFor + REST;
        if (first || !resting && (off > DEAD || off > SMALL && t >= checkAt)) {
            held[0] = cx;
            held[1] = cy;
            held[2] = cz;
            fromX = gx;
            fromY = gy;
            // Never quite on the mark: a little short of it, as an eye's jump falls.
            double shortBy = first ? 0 : 0.08 * unit((int) Math.floor(t * 50), 3);
            toX = want[0] - (want[0] - gx) * shortBy;
            toY = want[1] - (want[1] - gy) * shortBy;
            jumpAt = t;
            // The longer the jump the longer it takes, but always a moment only.
            jumpFor = Math.min(0.16, 0.05 + 0.03 * Math.hypot(toX - fromX, toY - fromY));
            checkAt = t + jumpFor + 0.3 + (SETTLE - 0.3) * unit((int) Math.floor(t * 50), 4);
        }
        double k = smooth((t - jumpAt) / jumpFor);
        gx = fromX + (toX - fromX) * k;
        gy = fromY + (toY - fromY) * k;
        // The opening drawing shut pushes the knot in before it: no pupil is ever left under the dark blocks.
        double[] reach = reach();
        double e = Math.sqrt(gx * gx / (reach[0] * reach[0]) + gy * gy / (reach[1] * reach[1]));
        if (e > 1) {
            gx /= e;
            gy /= e;
        }
    }

    /** How far the knot's middle may lie from the black's (along, round) and the whole knot stay in the opening. */
    private double[] reach() {
        double[] open = opening();
        double k = knot * spread();
        // (A tenth short of the opening's edge: the dark blocks round it lean in over it a little.)
        return new double[]{Math.max(0.05, 0.9 * open[0] - k), Math.max(0.05, 0.9 * open[1] - k)};
    }

    /**
     * Where the knot's middle ought to be for a camera at {@code (cx, cy, cz)}: toward the player's side of the
     * opening, the farther the more they are off the eye's own way, at its edge from {@link #EDGE} on and never so far
     * that the knot leaves the opening.
     */
    public double[] wanted(double cx, double cy, double cz) {
        double l = Math.max(1e-6, Math.sqrt(cx * cx + cy * cy + cz * cz)) * Math.sin(EDGE);
        double x = cx / l, y = cy / l, e = Math.hypot(x, y);
        double[] reach = reach();
        return e > 1 ? new double[]{reach[0] * x / e, reach[1] * y / e} : new double[]{reach[0] * x, reach[1] * y};
    }

    /** Now and then, once all hold on the player, one of them breaks off for a moment. */
    private void twitch(double t) {
        if (opened < FIND_AFTER + FIND_OVER + 0.8) {
            return;
        }
        if (Double.isNaN(twitchAt)) {
            twitchAt = t + (1.2 + 2.5 * unit((int) Math.floor(t * 10), 5)) / STIR;
        }
        if (t >= twitchAt) {
            int slot = (int) Math.floor(t * 10);
            // Seldom the biggest (the first): the stare's middle holds.
            int n = (int) (unit(slot, 6) * unit(slot, 7) * count) % count;
            n = count - 1 - n;
            loose[n] = 0.25 + 0.3 * unit(slot, 8);
            twitchAt = t + (1.6 + 3.4 * unit(slot, 9)) / STIR;
        }
    }

    /** Where pupil {@code n}, not yet on the player, darts to at {@code t}: anywhere in the opening, at its own times. */
    private double[] dart(int n, double t) {
        double every = 0.24 + 0.3 * unit(n, 10);
        int slot = (int) Math.floor(t / every + 7 * unit(n, 11));
        double a = 2 * Math.PI * unit(n * 131 + slot, 12), r = 0.85 * Math.sqrt(unit(n * 131 + slot, 13));
        double[] open = opening();
        double ra = Math.max(0, open[0] - place[n][3] / 2), rb = Math.max(0, open[1] - place[n][3] / 2);
        return new double[]{r * ra * Math.cos(a), r * rb * Math.sin(a), place[n][2] + 0.5 * unit(n * 131 + slot, 14)};
    }

    private static void ease(double[] p, double x, double y, double z, double dt, double over) {
        double k = 1 - Math.exp(-dt / over);
        p[0] += (x - p[0]) * k;
        p[1] += (y - p[1]) * k;
        p[2] += (z - p[2]) * k;
    }

    /** Tumbles pupil {@code n} on by {@code dt}, as {@link Tumble} turns a block: a wandering axis, a changing speed. */
    private void spin(int n, double t, double dt, double slow, double fast) {
        double[] w = Tumble.spin(t, seed + n * 17, slow, fast), q = turn[n];
        double h = 0.5 * Math.min(dt, 0.1);
        // The turning's rate: half the spin (as a turning with no real part) times the turning.
        double[] d = mul(new double[]{0, w[0], w[1], w[2]}, q);
        turn[n] = unit(new double[]{q[0] + h * d[0], q[1] + h * d[1], q[2] + h * d[2], q[3] + h * d[3]});
    }

    /** Each starts turned its own way. */
    private double[] start(int n) {
        return unit(new double[]{unit(n, 20) - 0.5, unit(n, 21) - 0.5, unit(n, 22) - 0.5, unit(n, 23) - 0.5});
    }

    /**
     * The turning that puts pupil {@code n}'s face square to {@code (dx, dy, dz)} (the way to the player), its edges
     * level with the body's, then a little askew its own way.
     */
    private double[] aim(int n, double dx, double dy, double dz) {
        double l = Math.max(1e-9, Math.sqrt(dx * dx + dy * dy + dz * dz));
        double fx = dx / l, fy = dy / l, fz = dz / l;
        // Its side: across the way and the eye's round axis (or the long one, looked at from straight along that).
        double sx = fz, sy = 0, sz = -fx, sl = Math.sqrt(sx * sx + sz * sz);
        if (sl < 1e-6) {
            sx = 1;
            sz = 0;
            sl = 1;
        }
        sx /= sl;
        sz /= sl;
        double ux = fy * sz - fz * sy, uy = fz * sx - fx * sz, uz = fx * sy - fy * sx;
        double[] square = turning(new double[][]{{sx, ux, fx}, {sy, uy, fy}, {sz, uz, fz}});
        double a = ASKEW * (0.5 + 0.5 * unit(n, 24)), b = 2 * Math.PI * unit(n, 25), s = Math.sin(a / 2);
        double rolled = roll * (2 * unit(n, 26) - 1), rs = Math.sin(rolled / 2);
        double[] tilt = {Math.cos(a / 2), s * Math.cos(b), s * Math.sin(b), 0};
        return mul(mul(square, tilt), new double[]{Math.cos(rolled / 2), 0, 0, rs});
    }

    // ---- turnings (w, x, y, z) ----

    /** The 24 ways a cube can be turned onto itself. */
    private static final double[][] SAME = same();

    private static double[][] same() {
        java.util.List<double[]> all = new java.util.ArrayList<>();
        all.add(new double[]{1, 0, 0, 0});
        double h = Math.sqrt(0.5);
        double[][] quarter = {{h, h, 0, 0}, {h, 0, h, 0}};
        for (int i = 0; i < all.size(); i++) {
            for (double[] q : quarter) {
                double[] n = mul(all.get(i), q);
                boolean known = false;
                for (double[] o : all) {
                    known |= Math.abs(dot(o, n)) > 1 - 1e-9;
                }
                if (!known) {
                    all.add(n);
                }
            }
        }
        return all.toArray(new double[0][]);
    }

    /** Of the turnings that leave a cube at {@code goal} looking the same, the one nearest {@code from}. */
    private static double[] nearest(double[] goal, double[] from) {
        double[] best = goal;
        double most = -1;
        for (double[] s : SAME) {
            double[] c = mul(goal, s);
            double d = Math.abs(dot(c, from));
            if (d > most) {
                most = d;
                best = c;
            }
        }
        return best;
    }

    /** {@code from} turned {@code k} of the way to {@code to}, the short way round. */
    private static double[] toward(double[] from, double[] to, double k) {
        double sign = dot(from, to) < 0 ? -1 : 1;
        return unit(new double[]{from[0] + (sign * to[0] - from[0]) * k, from[1] + (sign * to[1] - from[1]) * k,
                from[2] + (sign * to[2] - from[2]) * k, from[3] + (sign * to[3] - from[3]) * k});
    }

    private static double[] mul(double[] a, double[] b) {
        return new double[]{a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
                a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
                a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
                a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
    }

    private static double[] unit(double[] q) {
        double l = Math.max(1e-12, Math.sqrt(dot(q, q)));
        return new double[]{q[0] / l, q[1] / l, q[2] / l, q[3] / l};
    }

    /** The matrix of a turning, row by row. */
    static double[][] matrix(double[] q) {
        double w = q[0], x = q[1], y = q[2], z = q[3];
        return new double[][]{
                {1 - 2 * (y * y + z * z), 2 * (x * y - z * w), 2 * (x * z + y * w)},
                {2 * (x * y + z * w), 1 - 2 * (x * x + z * z), 2 * (y * z - x * w)},
                {2 * (x * z - y * w), 2 * (y * z + x * w), 1 - 2 * (x * x + y * y)}};
    }

    /** The turning of a matrix of three unit axes square to each other (row by row, its columns the axes). */
    private static double[] turning(double[][] m) {
        double trace = m[0][0] + m[1][1] + m[2][2];
        double[] q;
        if (trace > 0) {
            double s = Math.sqrt(trace + 1) * 2;
            q = new double[]{s / 4, (m[2][1] - m[1][2]) / s, (m[0][2] - m[2][0]) / s, (m[1][0] - m[0][1]) / s};
        } else if (m[0][0] > m[1][1] && m[0][0] > m[2][2]) {
            double s = Math.sqrt(1 + m[0][0] - m[1][1] - m[2][2]) * 2;
            q = new double[]{(m[2][1] - m[1][2]) / s, s / 4, (m[0][1] + m[1][0]) / s, (m[0][2] + m[2][0]) / s};
        } else if (m[1][1] > m[2][2]) {
            double s = Math.sqrt(1 + m[1][1] - m[0][0] - m[2][2]) * 2;
            q = new double[]{(m[0][2] - m[2][0]) / s, (m[0][1] + m[1][0]) / s, s / 4, (m[1][2] + m[2][1]) / s};
        } else {
            double s = Math.sqrt(1 + m[2][2] - m[0][0] - m[1][1]) * 2;
            q = new double[]{(m[1][0] - m[0][1]) / s, (m[0][2] + m[2][0]) / s, (m[1][2] + m[2][1]) / s, s / 4};
        }
        return unit(q);
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    private double unit(int n, int salt) {
        return DepthLook.unit(n, salt, seed, 801);
    }
}
