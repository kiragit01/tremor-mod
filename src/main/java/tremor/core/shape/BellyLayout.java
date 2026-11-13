package tremor.core.shape;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Where the belly's ending puts things, as pure math: the ragged blots a patch of oil spreads in ({@link #blots}) and
 * the scattered places along a stretch of shore ({@link #spread}). Never neat: blots of their own sizes landing at their
 * own moments, places jittered and coming up in no order.
 */
public final class BellyLayout {
    private BellyLayout() {
    }

    /**
     * A patch of oil spreading in blots round a centre: one blot under the centre itself at once, then three or more
     * of their own sizes, landing farther out the later (with a jitter), each growing from its middle; a cell's edge
     * frayed by a per-cell hash. Each entry is {dx, dz, tick}: the cell and the tick (0..{@code ticks}) it turns at.
     * The centre is always there, at tick 0; nothing lies beyond {@code radius + 0.5}.
     */
    public static List<int[]> blots(long seed, double radius, int ticks) {
        Random random = new Random(seed);
        int n = 3 + (int) Math.round(radius * 1.2);
        double grow = ticks * 0.3;
        double[][] blot = new double[n][];
        blot[0] = new double[]{0, 0, Math.max(0.9, radius * (0.35 + 0.2 * random.nextDouble())), 0};
        for (int i = 1; i < n; i++) {
            double a = random.nextDouble() * 2 * Math.PI, d = radius * (0.25 + 0.6 * Math.sqrt(random.nextDouble()));
            double r = Math.max(0.8, radius * (0.2 + 0.3 * random.nextDouble()));
            double start = Math.min(ticks - grow, ticks * (0.05 + 0.55 * d / radius) * (0.6 + 0.8 * random.nextDouble()));
            blot[i] = new double[]{Math.cos(a) * d, Math.sin(a) * d, r, Math.max(0, start)};
        }
        List<int[]> cells = new ArrayList<>();
        int reach = (int) Math.ceil(radius) + 1;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (Math.hypot(dx, dz) > radius + 0.5) {
                    continue;
                }
                double fray = (hash(dx, dz, seed) - 0.5) * 0.8;
                double best = Double.POSITIVE_INFINITY;
                for (double[] b : blot) {
                    double d = Math.hypot(dx - b[0], dz - b[1]) + fray;
                    if (d <= b[2]) {
                        best = Math.min(best, b[3] + Math.max(0, d) / b[2] * grow);
                    }
                }
                if (dx == 0 && dz == 0) {
                    best = 0;
                }
                if (best <= ticks) {
                    cells.add(new int[]{dx, dz, (int) Math.round(best)});
                }
            }
        }
        return cells;
    }

    /**
     * {@code n} places along a stretch {@code width} wide (any unit, centred on 0), one to each of n equal parts but
     * jittered within it, in a shuffled order: the order they come up in.
     */
    public static double[] spread(long seed, int n, double width) {
        Random random = new Random(seed);
        double[] at = new double[n];
        for (int i = 0; i < n; i++) {
            at[i] = -width / 2 + width * (i + 0.15 + 0.7 * random.nextDouble()) / n;
        }
        for (int i = n - 1; i > 0; i--) {
            int j = random.nextInt(i + 1);
            double t = at[i];
            at[i] = at[j];
            at[j] = t;
        }
        return at;
    }

    /**
     * {@code n} places beyond {@code inner} on either side of 0, reaching {@code width} further, scattered as
     * {@link #spread} scatters them over both sides together (so in a shuffled order, the sides mixed).
     */
    public static double[] flanks(long seed, int n, double inner, double width) {
        double[] at = spread(seed, n, 2 * width);
        for (int i = 0; i < n; i++) {
            at[i] = Math.signum(at[i]) * (inner + Math.abs(at[i]));
        }
        return at;
    }

    /** A per-cell hash, 0..1. */
    public static double hash(int x, int z, long seed) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ seed * 0x5DEECE66DL;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 32)) >>> 11) * 0x1.0p-53;
    }
}
