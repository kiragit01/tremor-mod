package tremor.core.depth;

import java.util.function.DoubleFunction;

/**
 * The Depth creature's tail of lagging blocks: what it ate coming loose from the end of its body ({@link DepthBody})
 * and falling behind it along its way. Each block comes loose inside the last stretch of the tapering tail, hidden
 * under the hide and moving with it, is pushed out of the hide, keeps the speed it had and loses it to the water's
 * drag, so it lags; it goes on following a share of the body's going a moment before (its wake), drifts off on its own,
 * sways with the current, a slow wave running down the tail, tumbles slowly and sinks, slowly at first, deeper and
 * deeper, so that by the end of its life it lies far under the fog. The farther back, the more it lags, spreads and
 * slows. A turn flings the blocks that come loose then wide (they keep the sideways speed the tail had), a stop lets
 * those in flight coast up and settle, speed stretches it all. Fewer come loose while the body is still.
 * <p>
 * Nothing here keeps a state: where block {@code n} is at any time follows from when it came loose and the body's
 * pose since, so a jump of the scene's time moves every block where it belongs, and between two moments close
 * together a block moves only a little. All the numbers are provisional (mine, 2026-11-12), for the owner to judge.
 */
public final class DepthTail {
    /** Blocks that come loose a second while the body goes at full speed (the default of {@code /tremor depth tail}). */
    public static final double RATE = 8;
    /** How long each block is followed (seconds); by then it has sunk under the fog. */
    public static final double LIFE = 20;
    /** Where along the body blocks come loose: the end of the tail short of its torn tip, more of them near it. */
    public static final double FROM = DepthBody.LENGTH - 72, TO = DepthBody.LENGTH - DepthBody.TORN - 4;
    /** How far inside the surface a block comes loose, so that it is wholly under the hide until it slides out. */
    public static final double INSIDE = 1.6;
    /** The share of the body's going a loose block keeps following (its wake), and the drag that takes its own speed. */
    static final double WAKE_MIN = 0.12, WAKE_MAX = 0.32, DRAG_MIN = 0.35, DRAG_MAX = 0.8;
    /** Its own drift and its first sinking (blocks a second). */
    static final double DRIFT_MIN = 0.15, DRIFT_MAX = 0.7, SINK_MIN = 0.1, SINK_MAX = 0.45;
    /** The current's sway: how far each sways (blocks), the wave's period, and how much later it reaches the next. */
    static final double SWAY_MIN = 0.4, SWAY_MAX = 1.6, SWAY_PERIOD = 5, SWAY_WAVE = 3;
    /** How fast it tumbles (radians a second). */
    static final double SPIN_MIN = 0.25, SPIN_MAX = 1.0;
    /**
     * The hide pushing it out as it comes loose: straight out from the body's axis (blocks a second, fading over
     * {@code PUSH_FADE} seconds), so it leaves the hide at once instead of sliding along it as a dark patch.
     */
    static final double PUSH_MIN = 1.5, PUSH_MAX = 3.5, PUSH_FADE = 0.8;
    /** Over this long (seconds) its own drift, sinking, sway and tumbling come in: nothing starts at once. */
    static final double EASE = 2;
    /** The share of blocks that come loose while the body is still, and its speed (blocks a second) from which all do. */
    static final double SHED_STILL = 0.3, SHED_FULL = 8;
    /** The body's speed where a block comes loose is taken over this many seconds either side, and never above this. */
    static final double STEP = 0.05, MOST = 40;

    private DepthTail() {
    }

    /** When block {@code n} comes loose (seconds into the scene): one every {@code 1/rate} seconds, each a little off. */
    public static double born(long n, double rate) {
        return (n + 0.9 * (unit(n, 1) - 0.5)) / rate;
    }

    /** The first block that may be loose at {@code t}. */
    public static long first(double t, double rate) {
        return (long) Math.floor((t - LIFE) * rate) - 1;
    }

    /** The last block that may be loose at {@code t}. */
    public static long last(double t, double rate) {
        return (long) Math.ceil(t * rate) + 1;
    }

    /** Which of what it ate block {@code n} is: a share, 0..1, for the renderer's pick by weight. */
    public static double kind(long n) {
        return unit(n, 20);
    }

    /** Where block {@code n} comes loose in the body's space ({@code u, v, w}): inside the hide by {@link #INSIDE}. */
    public static double[] loose(long n) {
        double x = unit(n, 12), u = TO - (TO - FROM) * x * x, theta = 2 * Math.PI * unit(n, 13);
        double rho = Math.max(0, DepthBody.radius(u, theta) - INSIDE) * Math.sqrt(unit(n, 14));
        return new double[]{u, rho * Math.sin(theta), DepthBody.centerW(u) + rho * Math.cos(theta)};
    }

    /**
     * Where block {@code n} is at {@code t}: into {@code into[0..2]} the world position of its middle and into
     * {@code into[3..11]} where its own x, y and z axes point in the world; false if it is not loose at {@code t} (not
     * yet, followed long enough, or one that never came loose). {@code pose} gives the body's pose at any time on the
     * course it was on when the block came loose; {@code deep} is how far under the place it came loose it has sunk by
     * the end of its life.
     */
    public static boolean at(long n, double rate, double t, DoubleFunction<DepthChase.Pose> pose, double deep,
                             double[] into) {
        double born = born(n, rate), tau = t - born;
        if (tau < 0 || tau > LIFE) {
            return false;
        }
        double[] b = loose(n);
        DepthChase.Pose p0 = pose.apply(born);
        double[] at0 = world(p0, b), before = world(pose.apply(born - STEP), b), after = world(pose.apply(born + STEP), b);
        double vx = (after[0] - before[0]) / (2 * STEP), vy = (after[1] - before[1]) / (2 * STEP),
                vz = (after[2] - before[2]) / (2 * STEP), speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (unit(n, 2) >= SHED_STILL + (1 - SHED_STILL) * Math.min(1, speed / SHED_FULL)) {
            return false;
        }
        if (speed > MOST) {
            // Only where the body's course jumps (to the route, beyond sight): no block flung off at its speed.
            vx *= MOST / speed;
            vy *= MOST / speed;
            vz *= MOST / speed;
        }
        double wake = lerp(WAKE_MIN, WAKE_MAX, unit(n, 3)), drag = lerp(DRAG_MIN, DRAG_MAX, unit(n, 4));
        // The speed it had on the body, lost to the drag; and its wake: a share of the body's going as it was a moment
        // before (that moment coming in as the speed goes), so that when the body stops the blocks behind come on a
        // little and settle.
        double coast = (1 - Math.exp(-drag * tau)) / drag;
        double[] wakeAt = world(pose.apply(born + tau - coast), b);
        // Time eased in: no speed of its own at first, its own speed after a few seconds.
        double eased = tau - EASE * (1 - Math.exp(-tau / EASE)), grown = 1 - Math.exp(-tau / EASE);
        // Its drift mostly level, a little up or down, so it never undoes the sinking.
        double heading = 2 * Math.PI * unit(n, 5), dx = Math.cos(heading), dy = 0.3 * (unit(n, 6) * 2 - 1), dz = Math.sin(heading);
        double drift = lerp(DRIFT_MIN, DRIFT_MAX, unit(n, 8));
        double sink = lerp(SINK_MIN, SINK_MAX, unit(n, 9)), end = tau / LIFE;
        double depth = sink * eased + Math.max(0, deep - sink * (LIFE - EASE)) * end * end * end;
        double sway = lerp(SWAY_MIN, SWAY_MAX, unit(n, 10)) * grown * grown;
        double phase = 2 * Math.PI * (t / (SWAY_PERIOD * (0.85 + 0.3 * unit(n, 11))) + born / SWAY_WAVE);
        double across = sway * Math.sin(phase), up = 0.35 * sway * Math.sin(0.8 * phase + 1.3);
        double[] side0 = p0.side(), up0 = p0.up();
        double[] v = {vx, vy, vz}, d = {dx, dy, dz};
        double theta = 2 * Math.PI * unit(n, 13), out = lerp(PUSH_MIN, PUSH_MAX, unit(n, 19)) * PUSH_FADE
                * (1 - Math.exp(-tau / PUSH_FADE)), outV = out * Math.sin(theta), outW = out * Math.cos(theta);
        for (int c = 0; c < 3; c++) {
            into[c] = at0[c] + wake * (wakeAt[c] - at0[c]) + v[c] * coast + d[c] * drift * eased + across * side0[c]
                    + up * up0[c] + outV * up0[c] + outW * side0[c];
        }
        into[1] -= depth;
        // Tumbling: from the body's own axes as it came loose, turned slowly about an axis of its own.
        double ax = unit(n, 15) * 2 - 1, ay = unit(n, 16) * 2 - 1, az = unit(n, 17) * 2 - 1;
        double al = Math.max(1e-6, Math.sqrt(ax * ax + ay * ay + az * az)), angle = lerp(SPIN_MIN, SPIN_MAX, unit(n, 18)) * eased;
        double[] axis = {ax / al, ay / al, az / al};
        turn(p0.f(), axis, angle, into, 3);
        turn(up0, axis, angle, into, 6);
        turn(side0, axis, angle, into, 9);
        return true;
    }

    /** How far from the player's middle a block's middle is kept (blocks): its corner clears a standing player. */
    public static final double CLEAR = 1.8;

    /**
     * Moves the block's middle in {@code into[0..2]} round the player whose middle is at {@code (px, py, pz)}, never
     * through them (the owner): within {@code 2 * CLEAR} it is pushed outward, by {@code CLEAR} at the middle and by
     * nothing at {@code 2 * CLEAR}, smoothly and without ever folding back, so the blocks part round the player as
     * they drift on and close again behind, and a block that came to the player's place steps aside rather than
     * popping. Still a function of where things are, so nothing is kept from frame to frame.
     */
    public static void aside(double[] into, double px, double py, double pz) {
        double dx = into[0] - px, dy = into[1] - py, dz = into[2] - pz, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double reach = 2 * CLEAR;
        if (d >= reach) {
            return;
        }
        double gap = 1 - d / reach;
        if (d < 1e-6) {
            // Right at the middle: up.
            dx = 0;
            dy = 1;
            dz = 0;
            d = 1;
        }
        double push = CLEAR * gap * gap / d;
        into[0] += dx * push;
        into[1] += dy * push;
        into[2] += dz * push;
    }

    /** The world point of {@code (u, v, w)} on a body in pose {@code p}. */
    static double[] world(DepthChase.Pose p, double[] b) {
        double[] f = p.f(), up = p.up(), side = p.side();
        return new double[]{p.x() - b[0] * f[0] + b[1] * up[0] + b[2] * side[0],
                p.y() - b[0] * f[1] + b[1] * up[1] + b[2] * side[1], p.z() - b[0] * f[2] + b[1] * up[2] + b[2] * side[2]};
    }

    /** {@code v} turned by {@code angle} about the unit {@code axis}, into {@code into[at..at+2]}. */
    private static void turn(double[] v, double[] axis, double angle, double[] into, int at) {
        double cos = Math.cos(angle), sin = Math.sin(angle), dot = axis[0] * v[0] + axis[1] * v[1] + axis[2] * v[2];
        double cx = axis[1] * v[2] - axis[2] * v[1], cy = axis[2] * v[0] - axis[0] * v[2], cz = axis[0] * v[1] - axis[1] * v[0];
        into[at] = v[0] * cos + cx * sin + axis[0] * dot * (1 - cos);
        into[at + 1] = v[1] * cos + cy * sin + axis[1] * dot * (1 - cos);
        into[at + 2] = v[2] * cos + cz * sin + axis[2] * dot * (1 - cos);
    }

    private static double lerp(double a, double b, double x) {
        return a + (b - a) * x;
    }

    /** A hash of block {@code n} and a number, 0..1. */
    static double unit(long n, int salt) {
        return DepthLook.unit((int) n, (int) (n >>> 32), 0x7A11, salt);
    }
}
