package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * Living hide: a body some 640 long and 125 thick whose dark skin is never still. Packets of ripples cross it, each in
 * its own direction, length and speed, wandering and swelling and dying away at their own uneven times; under them its
 * blocks crawl in and out like cells; here and there outcrops grow out of it like coral, branched and torn, hold a
 * while and crumble, their crumbs drifting back along the body toward the tail and sinking into the skin. Only round
 * the eye and the maw it holds still.
 */
public final class DepthLivingHide implements DepthForm {
    public static final DepthLivingHide INSTANCE = new DepthLivingHide();
    static final double LENGTH = 640, R = 60, MAW_V = -6, MAW_R = 26, MAW_DEEP = 40;
    static final int PACKETS = 8, CORALS = 14, CRUMBS = 9;
    static final double CRUMB_EVERY = 0.6, CRUMB_LIFE = 5;
    private final double mawU;
    private final double[] eye;
    private List<double[]> still;
    /** The ripples' packets and the corals, worked out once for the time last asked (the skin asks thousands of times). */
    private double cachedAt = Double.NaN;
    private final double[][] packets = new double[PACKETS][], coralsNow = new double[CORALS][];

    private DepthLivingHide() {
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
        eye = DepthForm.surface(this::outside, 74, 10, 0, 0, 0, -1);
    }

    static double base(double u) {
        if (u <= 0 || u >= LENGTH) {
            return 0;
        }
        double head = u < 80 ? Math.sqrt(1 - (1 - u / 80) * (1 - u / 80)) : 1;
        double t = Math.max(0, (u - 360) / (LENGTH - 360));
        return R * head * (1 - 0.85 * Math.pow(t, 1.6));
    }

    private double solid(double u, double v, double w) {
        double lumps = 5 * (DepthLook.noise3(u / 25, v / 25, w / 25, 111) - 0.5);
        return Math.max(Math.hypot(v, w) - base(u) - lumps, Math.max(-u, u - LENGTH));
    }

    @Override
    public double[] bounds() {
        return new double[]{-12, LENGTH + 70, -140, 140, -140, 140};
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

    /** Coral {@code k}'s middle on the body (u and its turn round it) and its height at {@code t}. */
    private double[] coral(int k, double t) {
        return new double[]{60 + 470 * DepthForm.drift(t * 0.004 * (1 + 0.1 * k), 300 + k),
                2 * Math.PI * 1.3 * DepthForm.drift(t * 0.003 * (1 + 0.13 * k), 330 + k),
                60 * DepthForm.bursts(t, 0.035 * (1 + 0.05 * k), 360 + k)};
    }

    @Override
    public double move(double u, double v, double w, double t) {
        double e = Math.sqrt(sq(u - eye[0]) + sq(v - eye[1]) + sq(w - eye[2]));
        double calm = smooth((e - 18) / 22) * smooth((Math.sqrt(sq(u - mawU) + sq(v - MAW_V) + sq(w)) - MAW_R - 14) / 26);
        double theta = Math.atan2(v, w), s = theta * R;
        if (t != cachedAt) {
            cachedAt = t;
            for (int m = 0; m < PACKETS; m++) {
                packets[m] = new double[]{40 + 560 * DepthForm.drift(t * 0.01 * (1 + 0.1 * m), 400 + m),
                        2 * Math.PI * R * DepthForm.drift(t * 0.0085 * (1 + 0.12 * m), 430 + m),
                        2 * Math.PI * DepthLook.unit(m, 2, 0, 112) + 0.8 * (DepthForm.drift(t * 0.01, 460 + m) - 0.5),
                        8 + 16 * DepthForm.bursts(t, 0.06 * (1 + 0.1 * m), 490 + m)};
            }
            for (int k = 0; k < CORALS; k++) {
                coralsNow[k] = coral(k, t);
            }
        }
        double ripples = 0;
        for (int m = 0; m < PACKETS; m++) {
            double cu = packets[m][0], cs = packets[m][1];
            double ds = Math.IEEEremainder(s - cs, 2 * Math.PI * R), du = u - cu;
            double width = 60 + 60 * DepthLook.unit(m, 1, 0, 112), d2 = (du * du + ds * ds) / (width * width);
            if (d2 > 4) {
                continue;
            }
            double dir = packets[m][2];
            double length = 20 + 20 * DepthLook.unit(m, 3, 0, 112), speed = 2 + 3 * DepthLook.unit(m, 4, 0, 112);
            double a = packets[m][3];
            // The waves run over the body itself; only their packet wanders.
            ripples += a * Math.exp(-d2) * Math.sin(2 * Math.PI * ((u * Math.cos(dir) + s * Math.sin(dir)) - speed * t)
                    / length);
        }
        double crawl = 18 * (DepthLook.noise3(u / 7 + 0.15 * t, v / 7 - 0.12 * t, w / 7 + 0.09 * t, 113) - 0.5);
        double corals = 0;
        for (int k = 0; k < CORALS; k++) {
            double[] c = coralsNow[k];
            if (c[2] < 0.5) {
                continue;
            }
            for (int b = 0; b < 3; b++) {
                // Branched: three tips round the middle, each its own height, torn at the top.
                double bu = c[0] + 10 * (DepthLook.unit(k, b, 1, 114) - 0.5) * (b > 0 ? 1 : 0);
                double bs = c[1] * R + 10 * (DepthLook.unit(k, b, 2, 114) - 0.5) * (b > 0 ? 1 : 0);
                double r = Math.hypot(u - bu, Math.IEEEremainder(s - bs, 2 * Math.PI * R)), reach = 10 + 7 * (2 - b);
                if (r < reach) {
                    corals = Math.max(corals, c[2] * (1 - 0.3 * b) * Math.pow(1 - r / reach, 0.8)
                            * (0.7 + 0.6 * DepthLook.noise3(u / 4, v / 4, w / 4 + k, 115)));
                }
            }
        }
        return calm * Math.max(-1.6, Math.min(64, ripples + crawl + corals));
    }

    @Override
    public List<double[]> pieces() {
        return pieces(0);
    }

    @Override
    public List<double[]> pieces(double t) {
        List<double[]> out = new ArrayList<>(still());
        // The crumbs: while a coral falls, a crumb breaks off its top every so often and drifts back toward the tail,
        // sinking until it is under the skin again.
        for (int k = 0; k < CORALS; k++) {
            for (int j = 0; j < CRUMBS; j++) {
                // Each crumb by its own release slot, so that it keeps its time and place as the window moves on.
                int slot = (int) Math.floor(t / CRUMB_EVERY) - j;
                double at = slot * CRUMB_EVERY + 0.3 * DepthLook.unit(k, slot, 0, 116);
                double age = t - at;
                if (age < 0 || age > CRUMB_LIFE) {
                    continue;
                }
                double[] c = coral(k, at), later = coral(k, at + 0.2);
                if (c[2] < 4 || later[2] >= c[2]) {
                    continue; // not crumbling then
                }
                double f = age / CRUMB_LIFE, u = c[0] + 22 * age;
                double r = base(Math.min(LENGTH - 1, u)) + c[2] * 0.9 * (1 - f) - 10 * f;
                double theta = c[1] + 0.08 * (DepthLook.unit(k, slot, 3, 117) - 0.5);
                out.add(new double[]{u, r * Math.sin(theta), r * Math.cos(theta), 5 + 5 * DepthLook.unit(k, slot, 4, 117),
                        SKIN});
            }
        }
        return out;
    }

    private synchronized List<double[]> still() {
        if (still == null) {
            still = new ArrayList<>();
            DepthForm.teeth(this, still, MAW_V, 0, MAW_R, -20, 6, 13);
            DepthForm.fray(still, LENGTH - 80, LENGTH + 65, u -> Math.max(8, base(Math.min(u, LENGTH - 1))), u -> 0,
                    u -> 0, 300, 14, new int[]{SKIN});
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
