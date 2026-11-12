package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * Formless: no fixed outline. Round a lumpy mass some 560 blocks long and 130 thick the skin never rests: broad swells
 * of up to some 40 blocks drift over it along directions and at rates that share no measure; outgrowths wander over it
 * and now and then, each at its own uneven time, burst out up to some 60 blocks, hold, and pull back in, starting and
 * stopping of a sudden; lumps
 * of it split off, drift away and sink back in elsewhere. Nothing of it repeats. Only round the eye and the maw it
 * holds still, so the face stays.
 */
public final class DepthFormless implements DepthForm {
    public static final DepthFormless INSTANCE = new DepthFormless();
    static final double LENGTH = 560, R = 64, MAW_V = -6, MAW_R = 26, MAW_DEEP = 40;
    static final int SITES = 12, LUMPS = 12;
    private final double mawU;
    private final double[] eye;
    private List<double[]> still;
    /** The outgrowths' height, place along the body and turn round it, worked out once for the time last asked. */
    private double sitesAt = Double.NaN;
    private final double[] siteA = new double[SITES], siteU = new double[SITES], siteT = new double[SITES];

    private DepthFormless() {
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
        eye = DepthForm.surface(this::outside, 72, 12, 0, 0, 0, -1);
    }

    /** The mass's radius along it: a round head, a long fall to the tail. */
    static double base(double u) {
        if (u <= 0 || u >= LENGTH) {
            return 0;
        }
        double head = u < 90 ? Math.sqrt(1 - (1 - u / 90) * (1 - u / 90)) : 1;
        double t = Math.max(0, (u - 300) / (LENGTH - 300));
        return R * head * (1 - 0.8 * t * t);
    }

    private double solid(double u, double v, double w) {
        double r = base(u) * (1 + 0.3 * (DepthLook.noise3(u / 70, Math.atan2(v, w) * 1.3, 0, 94) - 0.5));
        double lumps = 24 * (DepthLook.noise3(u / 45, v / 45, w / 45, 95) - 0.5);
        return Math.max(Math.hypot(v, w) - r - lumps, Math.max(-u, u - LENGTH));
    }

    @Override
    public double[] bounds() {
        return new double[]{-12, LENGTH + 60, -190, 190, -190, 190};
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

    @Override
    public double[] eye() {
        return eye.clone();
    }

    @Override
    public boolean living() {
        return true;
    }

    /** 1 away from the eye and the maw, 0 at them: there the skin keeps still. */
    private double calm(double u, double v, double w) {
        double e = Math.sqrt(sq(u - eye[0]) + sq(v - eye[1]) + sq(w - eye[2]));
        double m = Math.sqrt(sq(u - mawU) + sq(v - MAW_V) + sq(w));
        return smooth((e - 18) / 22) * smooth((m - MAW_R - 14) / 26);
    }

    @Override
    public double move(double u, double v, double w, double t) {
        double swell = 76 * (DepthLook.noise3(u / 60 + 0.031 * t + 0.4 * Math.sin(0.017 * t), v / 60 + 0.023 * t,
                w / 60 - 0.0191 * t, 91) - 0.5)
                + 18 * (DepthLook.noise3(u / 21 - 0.043 * t, v / 21 + 0.0371 * t, w / 21 + 0.0293 * t, 92) - 0.5);
        double out = 0, theta = Math.atan2(v, w);
        if (t != sitesAt) {
            // Once a frame, not once a block: the skin is asked thousands of times for the same moment.
            sitesAt = t;
            for (int k = 0; k < SITES; k++) {
                siteA[k] = 58 * DepthForm.bursts(t, 0.035 * (1 + 0.06 * k), 100 + k);
                siteU[k] = 50 + 420 * DepthForm.drift(t * 0.011 * (1 + 0.17 * k), k);
                siteT[k] = 2 * Math.PI * 1.6 * DepthForm.drift(t * 0.008 * (1 + 0.11 * k), 50 + k);
            }
        }
        for (int k = 0; k < SITES; k++) {
            double a = siteA[k];
            if (a < 0.5) {
                continue;
            }
            double su = siteU[k], st = siteT[k];
            double reach = 22 + 18 * DepthLook.unit(k, 0, 0, 96);
            double r = Math.hypot(u - su, Math.IEEEremainder(theta - st, 2 * Math.PI) * Math.max(20, base(su)));
            if (r < reach) {
                out += a * Math.pow(1 - r / reach, 1.3) * (0.75 + 0.5 * DepthLook.noise3(u / 6, v / 6, w / 6 + k, 93));
            }
        }
        return calm(u, v, w) * Math.max(-1.6, Math.min(60, swell + out));
    }

    @Override
    public List<double[]> pieces() {
        return pieces(0);
    }

    @Override
    public List<double[]> pieces(double t) {
        List<double[]> out = new ArrayList<>(still());
        // The lumps: each a clump of blocks riding a slow wandering line in and out of the mass, out of it (split
        // off) or under its skin (merged back) as it goes.
        for (int m = 0; m < LUMPS; m++) {
            double u = 60 + 380 * DepthForm.drift(t * 0.013 * (1 + 0.09 * m), 200 + m);
            double theta = 2 * Math.PI * 1.5 * DepthForm.drift(t * 0.009 * (1 + 0.07 * m), 230 + m);
            double h = -34 + 110 * DepthForm.drift(t * 0.03 * (1 + 0.1 * m), 260 + m);
            double r = base(u) + h, cv = r * Math.sin(theta), cw = r * Math.cos(theta);
            for (int b = 0; b < 12; b++) {
                out.add(new double[]{u + 16 * (DepthLook.unit(m, b, 1, 97) - 0.5), cv + 16 * (DepthLook.unit(m, b, 2, 97) - 0.5),
                        cw + 16 * (DepthLook.unit(m, b, 3, 97) - 0.5), 7 + 7 * DepthLook.unit(m, b, 4, 97), SKIN});
            }
        }
        return out;
    }

    private synchronized List<double[]> still() {
        if (still == null) {
            still = new ArrayList<>();
            DepthForm.teeth(this, still, MAW_V, 0, MAW_R, -20, 6, 10);
            DepthForm.fray(still, LENGTH - 60, LENGTH + 55, u -> Math.max(8, base(Math.min(u, LENGTH - 1))), u -> 0,
                    u -> 0, 260, 11, new int[]{SKIN});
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
