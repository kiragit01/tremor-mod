package tremor.core.lair;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * The tulip of a main nest as built from its seed ({@link MainNest#seed}): its petals and the lumps of its heart, each its
 * own by the seed. The clients draw it ({@code tremor.client.lair.NestTulip}). Plain Java.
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

    /**
     * Open as a cup (holding someone, or flinching), its heart comes up this high, where it stood before the cup: that
     * fight takes many strokes, it is no stealth kill. The owner, 2026-12-10: «ну пусть при дыхании оно будет вот ниже но
     * типа с одного удара сноситься, а когда типа держит оно может чуть выше вылезти но это и не стелс убийство».
     */
    public static final double HEART_OPEN_UP = 1.0;

    /** How high its heart's middle stands with its cup {@code shown} open (0 shut .. 1 a cup, eased): up as it opens, down as it shuts. */
    public static double heartUp(double shown) {
        return HEART_UP + (HEART_OPEN_UP - HEART_UP) * Math.max(0, Math.min(1, shown));
    }

    /** A lump of its heart: its middle from the nest's (x, up from the floor, z), size, turn, look. */
    public record Lump(double x, double y, double z, double size, float yaw, float tilt, float spin, int look, double u) {
    }

    public final List<Petal> petals;
    /** Its heart's lumps. */
    public final List<Lump> core;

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
        // Its heart at the bottom of the cup: a lit lump of flesh with two dull ones against it.
        double up = HEART_UP;
        core = List.of(new Lump(0, up, 0, 0.34, r.nextFloat() * 6.28F, r.nextFloat() * 0.6F, r.nextFloat() * 6.28F, 2, 0),
                new Lump(0.13, up - 0.06, -0.09, 0.24, r.nextFloat() * 6.28F, r.nextFloat() * 0.6F, r.nextFloat() * 6.28F, 0, 0.2),
                new Lump(-0.11, up - 0.07, 0.12, 0.22, r.nextFloat() * 6.28F, r.nextFloat() * 0.6F, r.nextFloat() * 6.28F, 3, 0.4));
    }

    /** Numbers a lump of {@link #chain}: its middle from the nest's (x, up from the floor, z), size, yaw, tilt, spin. */
    public static final int CHAIN = 7;

    /**
     * The lumps of {@code p} standing at {@code phi} (its foot's lean outward) and {@code curl} (the lean gained a block
     * of its way), {@code grow} times its size, its foot {@code push} farther out and {@code sink} lower than it grew,
     * into {@code out} ({@link #CHAIN} numbers each). It leans to and from {@code onX, onZ}: the nest's middle (0, 0), or
     * a point nearer than its foot ({@link PetalFold}).
     */
    public static void chain(Petal p, double phi, double curl, double grow, double push, double sink, double onX, double onZ, double[] out) {
        double fx = Math.cos(p.a()) * p.r0() - onX, fz = Math.sin(p.a()) * p.r0() - onZ, off = Math.sqrt(fx * fx + fz * fz);
        double rad = off + push, y = p.y0() - sink, ca = fx / off, sa = fz / off, yaw = Math.PI / 2 - Math.atan2(fz, fx);
        double[] s = p.sizes();
        for (int k = 0; k < s.length; k++) {
            double side = p.twist() * k * 0.12;
            int o = CHAIN * k;
            out[o] = onX + ca * rad - sa * side;
            out[o + 1] = y;
            out[o + 2] = onZ + sa * rad + ca * side;
            out[o + 3] = s[k] * grow;
            out[o + 4] = yaw + p.jitter()[3 * k];
            out[o + 5] = phi + p.jitter()[3 * k + 1];
            out[o + 6] = p.jitter()[3 * k + 2];
            if (k + 1 < s.length) {
                double step = 0.75 * (s[k] + s[k + 1]) / 2 * grow, phi2 = phi + curl * step / grow, m = (phi + phi2) / 2;
                rad += Math.sin(m) * step;
                y += Math.cos(m) * step;
                phi = phi2;
            }
        }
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
