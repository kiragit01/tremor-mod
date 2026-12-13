package tremor.core.depth;

/**
 * A block tumbling on its own, as a living thing would and a machine would not: the axis it turns about wanders, the
 * speed rises and falls, both from smooth noise in two octaves at rates hashed by its seed, so no two blocks move alike
 * and none of it settles into a steady spin or a loop. Its turning is carried from frame to frame ({@link #advance}),
 * since a wandering axis cannot be written as a function of time alone. {@link #drift} is the stateless small wander
 * of a block about its place.
 */
public final class Tumble {
    /** The turning, row by row. */
    private final double[][] m = {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}};
    private final int seed;
    private final double slow, fast;
    private int steps;

    /** A tumble of its own for {@code seed}, turning between {@code slow} and {@code fast} radians a second. */
    public Tumble(int seed, double slow, double fast) {
        this.seed = seed;
        this.slow = slow;
        this.fast = fast;
        // Each starts turned its own way, so a fresh swarm is not all square to the hide.
        double[] axis = norm(new double[]{unit(seed, 1) - 0.5, unit(seed, 2) - 0.5, unit(seed, 3) - 0.5});
        turn(axis[0], axis[1], axis[2], 2 * Math.PI * unit(seed, 4));
    }

    /** The turning now, row by row (live: read it, do not keep it). */
    public double[][] matrix() {
        return m;
    }

    /**
     * Turns it on by {@code dt} seconds at time {@code t}: {@link #spin} worked out in place, nothing made anew (it runs
     * for every block of the maw's whirl every frame).
     */
    public void advance(double t, double dt) {
        if (!(dt > 0)) {
            return;
        }
        double rate = 0.35 + 0.5 * unit(seed, 10);
        double x = wave(t * rate, seed, 11) - 0.5, y = wave(t * rate, seed, 12) - 0.5, z = wave(t * rate, seed, 13) - 0.5;
        double l = Math.max(1e-9, Math.sqrt(x * x + y * y + z * z));
        double s = Math.max(0, Math.min(1, (wave(t * (0.25 + 0.4 * unit(seed, 14)), seed, 15) - 0.5) * 2.2 + 0.5));
        double speed = slow + (fast - slow) * s;
        if (speed < 1e-9) {
            return;
        }
        turn(x / l, y / l, z / l, speed * Math.min(dt, 0.5));
        // Rounding creeps in over thousands of frames: square the turning up again now and then.
        if (++steps % 64 == 0) {
            orthonormalize();
        }
    }

    /**
     * The turning's speed and axis at {@code t} for {@code seed} (radians a second, as a vector): the axis from three
     * channels of noise, the speed from a fourth, each the sum of two octaves at the block's own rates.
     */
    public static double[] spin(double t, int seed, double slow, double fast) {
        double rate = 0.35 + 0.5 * unit(seed, 10);
        double x = wave(t * rate, seed, 11) - 0.5, y = wave(t * rate, seed, 12) - 0.5, z = wave(t * rate, seed, 13) - 0.5;
        double l = Math.max(1e-9, Math.sqrt(x * x + y * y + z * z));
        // The speed wanders at its own pace, and more than the noise's middle-heavy spread would give.
        double s = Math.max(0, Math.min(1, (wave(t * (0.25 + 0.4 * unit(seed, 14)), seed, 15) - 0.5) * 2.2 + 0.5));
        double speed = slow + (fast - slow) * s;
        return new double[]{x / l * speed, y / l * speed, z / l * speed};
    }

    /**
     * How far a block of {@code seed} has wandered from its place at {@code t}: each of three ways within
     * {@code reach} blocks, slowly ({@code rate} about how many swings a second), never on a loop.
     */
    public static double[] drift(double t, int seed, double reach, double rate) {
        double r = rate * (0.7 + 0.6 * unit(seed, 20));
        return new double[]{reach * (2 * wave(t * r, seed, 21) - 1), reach * (2 * wave(t * r, seed, 22) - 1),
                reach * (2 * wave(t * r, seed, 23) - 1)};
    }

    /**
     * Smooth noise along time, 0..1: two octaves at rates of no common measure, each offset by the seed, so the
     * lattice of either never shows as a beat.
     */
    static double wave(double t, int seed, int salt) {
        double a = DepthLook.noise3(t + 17.3 * unit(seed, salt), seed, salt, 700);
        double b = DepthLook.noise3(t * 2.718 + 5.1 * unit(seed, salt + 100), seed, salt + 37, 701);
        return 0.7 * a + 0.3 * b;
    }

    /**
     * Turns the turning about the unit axis {@code (x, y, z)} by {@code angle} (Rodrigues), the new turn applied after
     * the old, column by column in place.
     */
    private void turn(double x, double y, double z, double angle) {
        double c = Math.cos(angle), s = Math.sin(angle), k = 1 - c;
        double r00 = c + x * x * k, r01 = x * y * k - z * s, r02 = x * z * k + y * s;
        double r10 = y * x * k + z * s, r11 = c + y * y * k, r12 = y * z * k - x * s;
        double r20 = z * x * k - y * s, r21 = z * y * k + x * s, r22 = c + z * z * k;
        for (int j = 0; j < 3; j++) {
            double a = m[0][j], b = m[1][j], d = m[2][j];
            m[0][j] = r00 * a + r01 * b + r02 * d;
            m[1][j] = r10 * a + r11 * b + r12 * d;
            m[2][j] = r20 * a + r21 * b + r22 * d;
        }
    }

    /** Squares the turning up again in place: its first row made unit, the second square to it, the third their cross. */
    private void orthonormalize() {
        double[] a = m[0], b = m[1], c = m[2];
        double l = Math.max(1e-12, Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]));
        a[0] /= l;
        a[1] /= l;
        a[2] /= l;
        double d = a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
        b[0] -= d * a[0];
        b[1] -= d * a[1];
        b[2] -= d * a[2];
        l = Math.max(1e-12, Math.sqrt(b[0] * b[0] + b[1] * b[1] + b[2] * b[2]));
        b[0] /= l;
        b[1] /= l;
        b[2] /= l;
        c[0] = a[1] * b[2] - a[2] * b[1];
        c[1] = a[2] * b[0] - a[0] * b[2];
        c[2] = a[0] * b[1] - a[1] * b[0];
    }

    private static double[] norm(double[] v) {
        double l = Math.max(1e-12, Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]));
        return new double[]{v[0] / l, v[1] / l, v[2] / l};
    }

    private static double unit(int seed, int salt) {
        return DepthLook.unit(seed, salt, 0, 701);
    }
}
