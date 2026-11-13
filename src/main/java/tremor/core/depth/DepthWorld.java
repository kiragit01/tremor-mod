package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * The world as body: some 700 blocks of the world's own matter (stone in bands, dirt, gravel, ores, chunks of wood,
 * moss) gathered into a long creature, the dark skin left only round its face; through it a current runs from head to
 * tail, swells pushing along its length at speeds that share no measure; and the matter keeps moving over it: a stream
 * of loose blocks rises out of it near the head, rides along it and sinks back in, blocks churn out of its head and
 * fall back (gathering as it comes) and spill out of its tail and are drawn back in (coming apart as it goes).
 */
public final class DepthWorld implements DepthForm {
    public static final DepthWorld INSTANCE = new DepthWorld();
    static final double LENGTH = 700, R = 56, MAW_V = -8, MAW_R = 24, MAW_DEEP = 40;
    static final int STREAM = 700, LOOPS = 140;
    static final int[] MATTER = {STONE, STONE, STONE, DIRT, COARSE_DIRT, GRAVEL, ANDESITE, TUFF, COAL, IRON, COPPER, LOG,
            MOSS, ROOTED_DIRT};
    private final double mawU;
    private final double[] eye;
    private List<double[]> still;

    private DepthWorld() {
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
        eye = DepthForm.surface(this::outside, 62, 10, 0, 0, 0, -1);
    }

    static double base(double u) {
        if (u <= 0 || u >= LENGTH) {
            return 0;
        }
        double head = u < 70 ? Math.sqrt(1 - (1 - u / 70) * (1 - u / 70)) : 1;
        double t = Math.max(0, (u - 480) / (LENGTH - 480));
        return R * head * (1 - 0.82 * t * t);
    }

    static double lineW(double u) {
        return 18 * Math.sin(2 * Math.PI * u / 470 + 0.4) * Math.min(1, u / 150);
    }

    private double solid(double u, double v, double w) {
        double lumps = 4 * (DepthLook.noise3(u / 19, v / 19, w / 19, 102) - 0.5);
        return Math.max(Math.hypot(v, w - lineW(u)) - base(u) - lumps, Math.max(-u, u - LENGTH));
    }

    @Override
    public double[] bounds() {
        return new double[]{-60, LENGTH + 130, -150, 150, -170, 170};
    }

    @Override
    public double outside(double u, double v, double w) {
        return Math.max(solid(u, v, w), -DepthForm.mawCavity(u, v, w, mawU, MAW_V, 0, MAW_R, MAW_DEEP));
    }

    @Override
    public double closed(double u, double v, double w) {
        return solid(u, v, w);
    }

    @Override
    public double[] maw() {
        return new double[]{mawU, MAW_V, 0, MAW_R, MAW_DEEP};
    }

    @Override
    public double shade(double u, double v, double w) {
        return DepthForm.throatShade(u, v, w, mawU, MAW_V, 0, MAW_R, MAW_DEEP);
    }

    /** Its matter in bands and clumps, as ground is; the dark skin only round its face. */
    @Override
    public int material(double u, double v, double w) {
        double e = Math.sqrt(sq(u - eye[0]) + sq(v - eye[1]) + sq(w - eye[2]));
        if (e < 30 + 10 * DepthLook.noise3(u / 9, v / 9, w / 9, 103) || u < mawU + 22) {
            return SKIN;
        }
        double n = DepthLook.noise3(u / 23, v / 23, w / 23, 104);
        if (DepthLook.noise3(u / 9, v / 9, w / 9, 105) > 0.8) {
            return n > 0.5 ? LOG : COAL;
        }
        double band = Math.sin((v + u * 0.15 + 12 * n) / 8);
        return n < 0.28 ? DIRT : n < 0.36 ? COARSE_DIRT : n > 0.74 ? GRAVEL : n > 0.68 ? MOSS
                : band > 0.85 ? ANDESITE : band < -0.85 ? TUFF : n > 0.62 ? IRON : n > 0.58 ? COPPER : STONE;
    }

    @Override
    public double[] eye() {
        return eye.clone();
    }

    @Override
    public boolean living() {
        return true;
    }

    @Override
    public double move(double u, double v, double w, double t) {
        double e = Math.sqrt(sq(u - eye[0]) + sq(v - eye[1]) + sq(w - eye[2]));
        double calm = smooth((e - 18) / 22) * smooth((u - mawU - 30) / 30);
        double theta = Math.atan2(v, w - lineW(u));
        double current = 24 * Math.sin(2 * Math.PI * (u / 47 - 0.12 * t) + 1.3 * Math.cos(theta))
                + 18 * Math.sin(2 * Math.PI * (u / 71 - 0.083 * t) + 2 * theta + 0.7)
                + 34 * (DepthLook.noise3(u / 30 - 0.2 * t, v / 30 + 0.04 * t, w / 30, 101) - 0.5);
        return calm * Math.max(-1.6, Math.min(50, current * (0.6 + 0.8 * DepthForm.drift(t * 0.05 + u / 300, 106))));
    }

    @Override
    public List<double[]> pieces() {
        return pieces(0);
    }

    @Override
    public List<double[]> pieces(double t) {
        List<double[]> out = new ArrayList<>(still());
        // The stream: each block rises out of the skin, rides along it a few blocks off and sinks back in, then rests
        // unseen under the skin until its turn comes round again (never in step with another).
        for (int i = 0; i < STREAM; i++) {
            double speed = 16 + 22 * DepthLook.unit(i, 1, 0, 107), from = 20 + 60 * DepthLook.unit(i, 2, 0, 107);
            double to = 300 + 300 * DepthLook.unit(i, 3, 0, 107), ride = (to - from) / speed;
            double period = ride * (1.15 + 0.5 * DepthLook.unit(i, 4, 0, 107));
            double age = (t + period * DepthLook.unit(i, 5, 0, 107)) % period;
            if (age > ride) {
                continue; // under the skin, waiting
            }
            double f = age / ride, u = from + (to - from) * f;
            double lift = (10 + 22 * DepthLook.unit(i, 6, 0, 107)) * Math.sin(Math.PI * f);
            double theta = 2 * Math.PI * DepthLook.unit(i, 7, 0, 107) + 0.6 * (DepthForm.drift(t * 0.2, i) - 0.5);
            double r = base(u) - 8 + lift + 8 * Math.min(1, Math.min(f, 1 - f) * 8);
            out.add(new double[]{u, r * Math.sin(theta), lineW(u) + r * Math.cos(theta),
                    5 + 5 * DepthLook.unit(i, 8, 0, 107), MATTER[(int) (DepthLook.unit(i, 9, 0, 107) * MATTER.length)]});
        }
        // The loops at the head and the tail: out of the skin, out and round, back in.
        for (int i = 0; i < LOOPS; i++) {
            boolean head = i % 2 == 0;
            double period = 4 + 5 * DepthLook.unit(i, 1, 1, 108), age = (t + period * DepthLook.unit(i, 2, 1, 108)) % period;
            double s = Math.sin(Math.PI * age / period), reach = 24 + 60 * DepthLook.unit(i, 3, 1, 108);
            double theta = 2 * Math.PI * DepthLook.unit(i, 4, 1, 108) + age * 0.3;
            double u = head ? 30 - reach * s * 0.8 + 30 * DepthLook.unit(i, 5, 1, 108)
                    : LENGTH - 90 + reach * s * 1.4 + 20 * DepthLook.unit(i, 5, 1, 108);
            double r = base(Math.max(5, Math.min(LENGTH - 5, u))) - 8 + reach * s * (head ? 0.7 : 0.5);
            out.add(new double[]{u, r * Math.sin(theta), lineW(u) + r * Math.cos(theta),
                    5 + 6 * DepthLook.unit(i, 6, 1, 108), MATTER[(int) (DepthLook.unit(i, 7, 1, 108) * MATTER.length)]});
        }
        return out;
    }

    private synchronized List<double[]> still() {
        if (still == null) {
            still = new ArrayList<>();
            DepthForm.teeth(this, still, MAW_V, 0, MAW_R, -20, 6, 12);
        }
        return still;
    }

    private static double sq(double x) {
        return x * x;
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }
}
