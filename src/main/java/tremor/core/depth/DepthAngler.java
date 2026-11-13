package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * The angler: head-heavy, some 420 blocks long; a head 250 across nearly all maw (86 round, its throat 120 deep,
 * long pale fangs in its rim), the eye on the head's side over the maw's corner; from the top of the head a stalk of
 * its skin rising and curving forward over the maw, a vanilla chain hanging from its tip and a vanilla lantern at the
 * chain's end (a hard block light, no glow); a short body tapering fast behind the head, the tail fraying into loose
 * blocks.
 */
public final class DepthAngler implements DepthForm {
    public static final DepthAngler INSTANCE = new DepthAngler();
    static final double HEAD_U = 125, HEAD_V = 8, HEAD_A = 128, HEAD_B = 112, HEAD_C = 106, TAIL_END = 420;
    static final double MAW_V = -18, MAW_R = 86, MAW_DEEP = 120;
    /** The lure's stalk: a curve from the head's top up and forward over the maw. */
    static final double[][] STALK = {{62, 100, 0}, {28, 215, 0}, {-62, 242, 0}, {-96, 198, 0}};
    static final int CHAIN_LINKS = 10;
    static final double LINK = 4, LANTERN_SIZE = 10;
    private final double mawU;
    private List<double[]> pieces;

    private DepthAngler() {
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
    }

    /** The body's radius behind the head: fast from the head's girth to a thin tail. */
    static double radius(double u) {
        double t = Math.max(0, Math.min(1, (u - 170) / (TAIL_END - 170)));
        return 88 * Math.pow(1 - t, 1.25) + 12 * (1 - t);
    }

    private double solid(double u, double v, double w) {
        double r = radius(u);
        double lumps = 3 * (DepthLook.noise3(u / 19, v / 19, w / 19, 81) - 0.5)
                + 1.5 * (DepthLook.noise3(u / 8, v / 8, w / 8, 82) - 0.5);
        double tube = (Math.hypot(v / (r * 1.05), w / (r * 0.92)) - 1) * r * 0.92;
        tube = Math.max(tube, Math.max(150 - u, u - TAIL_END - 22 * DepthLook.noise3(v / 6, w / 6, 2, 83)));
        double head = DepthForm.ellipsoid(u - HEAD_U, v - HEAD_V, w, HEAD_A, HEAD_B, HEAD_C);
        return DepthForm.smin(tube, head, 40) - lumps;
    }

    @Override
    public double[] bounds() {
        return new double[]{-115, 540, -120, 250, -120, 120};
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
        return DepthForm.surface(this::outside, 72, 50, 0, 0, 0, -1);
    }

    @Override
    public synchronized List<double[]> pieces() {
        if (pieces == null) {
            pieces = new ArrayList<>();
            DepthForm.teeth(this, pieces, MAW_V, 0, MAW_R, -20, 15, 8);
            // The stalk: blocks of its skin along the curve, thick at the head, thinner to the tip.
            double[] last = null;
            for (double t = 0; t <= 1.0001; t += 0.004) {
                double[] p = bezier(t);
                if (last == null || Math.sqrt(sq(p[0] - last[0]) + sq(p[1] - last[1]) + sq(p[2] - last[2])) >= 3) {
                    pieces.add(new double[]{p[0], p[1], p[2], 9 - 5 * t, SKIN});
                    last = p;
                }
            }
            // The chain from the tip, links one under the other, and the lantern at its end.
            double[] tip = STALK[3];
            for (int n = 0; n < CHAIN_LINKS; n++) {
                pieces.add(new double[]{tip[0], tip[1] - 3 - LINK * (n + 0.5), tip[2], LINK, CHAIN});
            }
            pieces.add(new double[]{tip[0], tip[1] - 3 - LINK * CHAIN_LINKS - LANTERN_SIZE / 2, tip[2], LANTERN_SIZE,
                    DepthForm.LANTERN});
            DepthForm.fray(pieces, 370, 535, u -> Math.max(8, radius(Math.min(u, TAIL_END))), u -> 0, u -> 0, 450, 9,
                    new int[]{SKIN});
        }
        return pieces;
    }

    private static double sq(double x) {
        return x * x;
    }

    private static double[] bezier(double t) {
        double a = (1 - t) * (1 - t) * (1 - t), b = 3 * (1 - t) * (1 - t) * t, c = 3 * (1 - t) * t * t, d = t * t * t;
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            out[i] = a * STALK[0][i] + b * STALK[1][i] + c * STALK[2][i] + d * STALK[3][i];
        }
        return out;
    }
}
