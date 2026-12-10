package tremor.core.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The tulip of a main nest as built from its seed ({@link MainNest#seed}): its petals, its roots and the lumps of its
 * heart, each its own by the seed. The clients draw it ({@code tremor.client.lair.NestTulip}); the server knows its roots
 * ({@link NestRoots}), the same lumps the clients draw. Plain Java.
 */
public final class TulipShape {
    /**
     * A petal: a chain of blocks from its foot round at {@code a}, out {@code r0}, up {@code y0}; its {phi, curl} shut (a
     * bud, its tip curled in over the heart), its mouth (the tip peeled back on the out-breath), open (holding someone), dead.
     */
    public record Petal(double a, double r0, double y0, double[] sizes, double[] shut, double[] mouth, double[] open,
                        double[] dead, double delay, double span, double twist, double lag, float[] jitter, int[] tone) {
    }

    /**
     * Its heart lies at the bottom of its cup, its middle this high over the floor (blocks): from the side its petals hide
     * it, seen only from right over the rim, looking down into the mouth its out-breath opens (briefs/nestcup.md).
     */
    public static final double HEART_UP = 0.17;

    /** A lump standing on its own (a root's, the heart's): its middle from the nest's (x, up from the floor, z), size, turn, look. */
    public record Lump(double x, double y, double z, double size, float yaw, float tilt, float spin, int look, double u) {
    }

    public final List<Petal> petals;
    /** Its roots' lumps, {@link NestRoots#LUMPS} a root from its foot down into the floor (root i's from i times as many); its heart's. */
    public final List<Lump> roots, core;

    public TulipShape(long seed) {
        Random r = new Random(seed * 131 + 1);
        petals = new ArrayList<>();
        double turn = r.nextDouble() * 2 * Math.PI;
        // A slim cup of seven or eight petals close round its heart, three blocks each: the eye of a player standing
        // against it comes near enough its middle to look down into the mouth, from a step back it sees only the walls.
        int n = 7 + (r.nextDouble() < 0.4 ? 1 : 0);
        for (int i = 0; i < n; i++) {
            double a = turn + 2 * Math.PI * (i + 0.3 * (r.nextDouble() - 0.5)) / n;
            double[] sizes = scaled(new double[]{0.42, 0.38, 0.34}, 3, 0.9 + 0.2 * r.nextDouble());
            petals.add(petal(r, a, 0.33 + 0.04 * r.nextDouble(), 0.18, sizes,
                    new double[]{0.1 + 0.08 * r.nextDouble(), -2.0 - 0.12 * r.nextDouble()},
                    new double[]{0.25 + 0.06 * r.nextDouble(), 1.2 + 0.08 * r.nextDouble()},
                    new double[]{0.98 + 0.14 * r.nextDouble(), 0.05 + 0.08 * r.nextDouble()},
                    new double[]{1.5, 0.05}, 0.15 * r.nextDouble(), 0.85, 0.3, i));
        }
        // Its roots: a few strands of lumps from its foot out and down into the floor, oil where they go in.
        roots = new ArrayList<>();
        int count = 4 + r.nextInt(2);
        for (int i = 0; i < count; i++) {
            double a = turn + 2 * Math.PI * (i + 0.5 + 0.4 * (r.nextDouble() - 0.5)) / count, len = 0.9 + 0.6 * r.nextDouble();
            double bend = (r.nextDouble() - 0.5) * 0.8;
            for (int k = 0; k < NestRoots.LUMPS; k++) {
                double u = k / 4.0, d = 0.55 + len * u, aa = a + bend * u;
                double size = (0.44 - 0.22 * u) * (0.9 + 0.2 * r.nextDouble());
                int look = u > 0.6 && r.nextDouble() < 0.45 ? 4 : r.nextDouble() < 0.4 ? 3 : 0;
                roots.add(new Lump(d * Math.cos(aa), 0.08 - 0.36 * u, d * Math.sin(aa), size, r.nextFloat() * 6.28F,
                        (r.nextFloat() - 0.5F) * 0.8F, r.nextFloat() * 6.28F, look, u));
            }
        }
        // Its heart at the bottom of the cup: a lit lump of flesh with two dull ones against it.
        double up = HEART_UP;
        core = List.of(new Lump(0, up, 0, 0.34, r.nextFloat() * 6.28F, r.nextFloat() * 0.6F, r.nextFloat() * 6.28F, 2, 0),
                new Lump(0.13, up - 0.06, -0.09, 0.24, r.nextFloat() * 6.28F, r.nextFloat() * 0.6F, r.nextFloat() * 6.28F, 0, 0.2),
                new Lump(-0.11, up - 0.07, 0.12, 0.22, r.nextFloat() * 6.28F, r.nextFloat() * 0.6F, r.nextFloat() * 6.28F, 3, 0.4));
    }

    private static Petal petal(Random r, double a, double r0, double y0, double[] sizes, double[] shut, double[] mouth,
                               double[] open, double[] dead, double delay, double span, double twist, double lag) {
        float[] jitter = new float[sizes.length * 3];
        int[] tone = new int[sizes.length];
        for (int k = 0; k < sizes.length; k++) {
            jitter[3 * k] = (r.nextFloat() - 0.5F) * 0.5F; // its yaw off the petal's plane
            jitter[3 * k + 1] = (r.nextFloat() - 0.5F) * 0.35F; // its lean off the curve
            jitter[3 * k + 2] = (r.nextFloat() - 0.5F) * 0.9F; // its own turn
            double u = k / (double) Math.max(1, sizes.length - 1);
            tone[k] = r.nextDouble() < 0.2 + 0.35 * u ? 3 : r.nextDouble() < 0.3 ? 1 : 0; // darker to the tip
        }
        return new Petal(a, r0, y0, sizes, shut, mouth, open, dead, delay, span, twist * (r.nextDouble() - 0.5) * 2, lag, jitter, tone);
    }

    private static double[] scaled(double[] s, int n, double k) {
        double[] out = new double[Math.min(n, s.length)];
        for (int i = 0; i < out.length; i++) {
            out[i] = s[i] * k;
        }
        return out;
    }
}
