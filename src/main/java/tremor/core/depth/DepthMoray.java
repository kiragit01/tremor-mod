package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * The moray: much longer and thinner than the teardrop, 800 blocks long and some 45 round all along it (a little
 * taller than wide), lying in an easy S; a broad head (170 across) carrying a maw 34 round, the eye on the head's
 * side; a ragged crest of plates some 14 thick along the back, each leaning back, its top torn; the tail thinning over
 * its last 150 blocks
 * and fraying into loose blocks that trail on for a hundred more.
 */
public final class DepthMoray implements DepthForm {
    public static final DepthMoray INSTANCE = new DepthMoray();
    /** The body's radii (up and down, across), where the tail begins to thin and where the body ends. */
    static final double RV = 50, RW = 42, TAIL_FROM = 610, TAIL_END = 760;
    /** The broad head: its middle along the body and its half sizes. */
    static final double HEAD_U = 92, HEAD_A = 95, HEAD_B = 60, HEAD_C = 84;
    /** The maw: its middle's height, its radius and how deep its throat goes. */
    static final double MAW_V = -10, MAW_R = 34, MAW_DEEP = 70;
    private final double mawU;
    /** The crest's plates: middle along the body, length, height, thickness, lean (its tan). */
    private final List<double[]> plates = new ArrayList<>();
    private List<double[]> pieces;

    private DepthMoray() {
        double u = 150;
        for (int k = 0; u < 640; k++) {
            double length = 16 + 14 * DepthLook.unit(k, 1, 0, 31), mid = u + length / 2;
            // Taller along the middle of the body, lower toward the head and the tail.
            double rise = Math.sin(Math.PI * Math.max(0, Math.min(1, (mid - 140) / 520)));
            plates.add(new double[]{mid, length, (22 + 32 * DepthLook.unit(k, 2, 0, 32)) * (0.45 + 0.55 * rise),
                    12 + 4 * DepthLook.unit(k, 3, 0, 33), 0.3 + 0.35 * DepthLook.unit(k, 4, 0, 34), k});
            u += length + 4 + 9 * DepthLook.unit(k, 5, 0, 35);
        }
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
    }

    static double sway(double u) {
        double t = Math.max(0, Math.min(1, (u - 90) / 160));
        return t * t * (3 - 2 * t);
    }

    /** The body's line: an easy S across and a little up and down, none at the head. */
    static double lineW(double u) {
        return 26 * sway(u) * Math.sin(2 * Math.PI * u / 520 + 0.6);
    }

    static double lineV(double u) {
        return 8 * sway(u) * Math.sin(2 * Math.PI * u / 380 + 1.3);
    }

    /** 1 along the body, thinning to a quarter over the tail. */
    static double taper(double u) {
        double t = Math.max(0, Math.min(1, (u - TAIL_FROM) / (TAIL_END - TAIL_FROM)));
        return 1 - 0.75 * t * t * (3 - 2 * t);
    }

    /** The body without its maw. */
    private double solid(double u, double v, double w) {
        double s = taper(u), dv = v - lineV(u), dw = w - lineW(u);
        double lumps = 3 * (DepthLook.noise3(u / 23, v / 23, w / 23, 5) - 0.5)
                + 1.5 * (DepthLook.noise3(u / 9, v / 9, w / 9, 6) - 0.5);
        double tube = (Math.hypot(dv / (RV * s), dw / (RW * s)) - 1) * RW * s;
        // The tail's end torn, not cut: its last blocks reach out unevenly.
        tube = Math.max(tube, Math.max(40 - u, u - TAIL_END - 25 * DepthLook.noise3(v / 7, w / 7, 0, 9)));
        double head = DepthForm.ellipsoid(u - HEAD_U, v - 2, w, HEAD_A, HEAD_B, HEAD_C);
        double d = DepthForm.smin(tube, head, 25) - lumps;
        return Math.min(d, crest(u, v, w));
    }

    /** The crest: plates standing on the back along the body's line, leaning back, their tops torn. */
    private double crest(double u, double v, double w) {
        double best = Double.MAX_VALUE;
        for (double[] p : plates) {
            if (Math.abs(u - p[0]) > p[1] + p[2]) {
                continue;
            }
            double back = lineV(p[0]) + RV * taper(p[0]) - 5, y = v - back;
            double x = u - p[0] - y * p[4], z = w - lineW(u);
            double top = p[2] * (0.7 + 0.3 * DepthLook.noise3(x / 5, p[5] * 3.1, 0, 41))
                    * Math.sqrt(Math.max(0, 1 - Math.pow(2 * x / p[1], 4)));
            best = Math.min(best, Math.max(Math.max(Math.abs(x) - p[1] / 2, y - top),
                    Math.max(-y - 6, Math.abs(z) - p[3] / 2)));
        }
        return best;
    }

    @Override
    public double[] bounds() {
        return new double[]{-12, 880, -80, 130, -110, 110};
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
        return DepthForm.surface(this::outside, 58, 16, 0, 0, 0, -1);
    }

    @Override
    public synchronized List<double[]> pieces() {
        if (pieces == null) {
            pieces = new ArrayList<>();
            DepthForm.teeth(this, pieces, MAW_V, 0, MAW_R, -20, 7, 2);
            DepthForm.fray(pieces, 640, 870, u -> Math.max(8, RW * taper(u)), DepthMoray::lineV, DepthMoray::lineW,
                    700, 3, new int[]{SKIN});
        }
        return pieces;
    }
}
