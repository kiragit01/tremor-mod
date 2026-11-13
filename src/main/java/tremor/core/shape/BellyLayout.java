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

    /**
     * Where the caches of the belly's ending lie before the place the player arrives at, each as {along the shore,
     * beyond the oil's edge} in blocks (the arrival is {0, arrive}, looking at the oil): the player's own on the
     * shore between the player and the oil, in sight as the black lifts, the first of them straight ahead four or
     * five blocks off, the rest scattered to both sides of it; the old ones far along the shore both ways. Each takes
     * the first place tried that lies four blocks clear of the others, or else the roomiest of thirty, so they keep
     * apart without ever failing to find a place. The player's own come first in the result, then the old.
     */
    public static double[][] caches(long seed, int own, int old, double arrive) {
        Random random = new Random(seed);
        double[][] at = new double[own + old][];
        int side = random.nextBoolean() ? 1 : -1;
        for (int i = 0; i < at.length; i++) {
            double most = -1;
            for (int k = 0; k < 30; k++) {
                double[] p;
                if (i == 0 && own > 0) {
                    p = new double[]{(random.nextDouble() - 0.5) * 1.4, arrive - 4 - random.nextDouble()};
                } else if (i < own) {
                    double ahead = 3 + (arrive - 4.5) * random.nextDouble();
                    p = new double[]{(2 * random.nextDouble() - 1) * 1.6 * ahead, arrive - ahead};
                } else {
                    p = new double[]{side * (16 + 22 * random.nextDouble()), 3 + 8 * random.nextDouble()};
                }
                double room = Double.MAX_VALUE;
                for (int j = 0; j < i; j++) {
                    room = Math.min(room, Math.hypot(p[0] - at[j][0], p[1] - at[j][1]));
                }
                if (room > most) {
                    most = room;
                    at[i] = p;
                }
                if (room >= 4) {
                    break;
                }
            }
            if (i >= own) {
                side = -side;
            }
        }
        return at;
    }

    /**
     * The seed of the {@code index}-th generator drawn from one seed. Mixed through: {@code seed + index} gives
     * {@link Random} nearly the same first numbers for neighbouring indices, and for neighbouring seeds.
     */
    public static long mix(long seed, long index) {
        long h = seed + 0x9E3779B97F4A7C15L * (index + 1);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 31);
    }

    /** A per-cell hash, 0..1. */
    public static double hash(int x, int z, long seed) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ seed * 0x5DEECE66DL;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 32)) >>> 11) * 0x1.0p-53;
    }
}
