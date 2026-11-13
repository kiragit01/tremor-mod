package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * The mountain: a heavy body some 600 blocks long and 175 across whose back is a chunk of the world it ate, two humps
 * of torn ground some 130 and 80 blocks over its back (stone with veins of ore and bands of andesite and tuff, soil and
 * moss on top, gravel in patches, the mouth of a cave in the flank of the big hump, two dead trees), so that a wall of
 * stone met in the dark turns out to be its flank; under the ground the dark skin, the eye low on it; its belly dark
 * flesh; the tail thinning and fraying into loose blocks of all three.
 */
public final class DepthMountain implements DepthForm {
    public static final DepthMountain INSTANCE = new DepthMountain();
    /** The body: up, down and across radii, where the tail begins to thin and where it ends. */
    static final double UP = 60, DOWN = 70, ACROSS = 88, TAIL_FROM = 450, TAIL_END = 600;
    static final double HEAD_U = 92;
    static final double MAW_V = -30, MAW_R = 38, MAW_DEEP = 60;
    /** The cave's mouth in the big hump's flank, and how far in it goes. */
    static final double CAVE_U = 300, CAVE_V = 82, CAVE_W = -24, CAVE_DEEP = 42;
    private final double mawU;
    private List<double[]> pieces;

    private DepthMountain() {
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
    }

    static double taper(double u) {
        double t = Math.max(0, Math.min(1, (u - TAIL_FROM) / (TAIL_END - TAIL_FROM)));
        return 1 - 0.75 * t * t * (3 - 2 * t);
    }

    private static double bump(double u, double from, double peak, double to) {
        double t = u < peak ? (u - from) / (peak - from) : (to - u) / (to - peak);
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    /** The body's own top at {@code (u, w)} (under the ground it carries), or NaN beyond its sides. */
    static double backAt(double u, double w) {
        double s = taper(u), x = w / (ACROSS * s);
        return Math.abs(x) >= 1 ? Double.NaN : UP * s * Math.sqrt(1 - x * x);
    }

    /** How high the ground stands over the body's back at {@code (u, w)}: two humps, torn. */
    static double ground(double u, double w) {
        double ridge = 125 * bump(u, 130, 265, 420) + 75 * bump(u, 330, 430, 525);
        double across = Math.pow(Math.max(0, 1 - (w / 72) * (w / 72)), 0.9);
        if (ridge * across <= 0) {
            return 0;
        }
        double torn = 44 * (DepthLook.noise3(u / 45, w / 45, 0, 51) - 0.5) + 18 * (DepthLook.noise3(u / 15, w / 15, 0, 52)
                - 0.5) + 6 * (DepthLook.noise3(u / 6, w / 6, 0, 53) - 0.5);
        return Math.max(0, (ridge + torn) * across);
    }

    /** The ground's top, the body's back with the ground on it, at {@code (u, w)}. */
    static double topAt(double u, double w) {
        double back = backAt(u, w);
        return Double.isNaN(back) ? Double.NaN : back + ground(u, w);
    }

    private double solid(double u, double v, double w) {
        double s = taper(u), dw = w / (ACROSS * s), dv = v / ((v > 0 ? UP : DOWN) * s);
        double lumps = 3 * (DepthLook.noise3(u / 21, v / 21, w / 21, 54) - 0.5);
        double tube = (Math.hypot(dv, dw) - 1) * UP * s;
        tube = Math.max(tube, Math.max(40 - u, u - TAIL_END - 25 * DepthLook.noise3(v / 7, w / 7, 1, 55)));
        double head = DepthForm.ellipsoid(u - HEAD_U, v + 4, w, HEAD_U + 2, 66, ACROSS);
        double d = DepthForm.smin(tube, head, 30) - lumps;
        double back = backAt(u, w);
        if (!Double.isNaN(back) && v > back - 14) {
            double g = ground(u, w);
            if (g > 0) {
                d = Math.min(d, v - back - g);
            }
        }
        return d;
    }

    private static double cave(double u, double v, double w) {
        return DepthForm.ellipsoid(u - CAVE_U, v - CAVE_V, w - CAVE_W, 16, 11, CAVE_DEEP);
    }

    @Override
    public double[] bounds() {
        return new double[]{-12, 740, -85, 255, -105, 105};
    }

    @Override
    public double outside(double u, double v, double w) {
        return Math.max(closed(u, v, w), -DepthForm.mawCavity(u, v, w, mawU, MAW_V, 0, MAW_R, MAW_DEEP));
    }

    @Override
    public double closed(double u, double v, double w) {
        return Math.max(solid(u, v, w), -cave(u, v, w));
    }

    @Override
    public double[] maw() {
        return new double[]{mawU, MAW_V, 0, MAW_R, MAW_DEEP};
    }

    @Override
    public double shade(double u, double v, double w) {
        double s = DepthForm.throatShade(u, v, w, mawU, MAW_V, 0, MAW_R, MAW_DEEP);
        if (cave(u, v, w) < 10) {
            // The cave goes black inward from its mouth.
            s *= 1 - 0.85 * Math.max(0, Math.min(1, (w - CAVE_W + CAVE_DEEP * 0.75) / CAVE_DEEP));
        }
        return s;
    }

    /** The ground's layers by depth under its top, the dark skin on the flank under it, the belly's flesh. */
    @Override
    public int material(double u, double v, double w) {
        double belt = 12 + 14 * (DepthLook.noise3(u / 37, w / 37, 2, 56) - 0.5);
        double belly = -26 + 12 * (DepthLook.noise3(u / 29, w / 29, 3, 57) - 0.5);
        if (v < belly) {
            return FLESH;
        }
        if (v < belt) {
            return SKIN;
        }
        double top = topAt(u, w), depth = Double.isNaN(top) ? 99 : top - v;
        if (depth < 8) {
            double patch = DepthLook.noise3(u / 19, w / 19, 4, 58);
            if (DepthLook.noise3(u / 13, w / 13, 5, 59) > 0.7) {
                return GRAVEL;
            }
            return patch < 0.3 ? COARSE_DIRT : patch < 0.45 ? PODZOL : patch < 0.62 ? DIRT : patch < 0.8 ? MOSS
                    : ROOTED_DIRT;
        }
        double ore = DepthLook.noise3(u / 7, v / 7, w / 7, 60);
        if (ore > 0.8) {
            return ore > 0.9 ? IRON : ore > 0.86 ? COPPER : COAL;
        }
        double band = Math.sin((v + 9 * DepthLook.noise3(u / 40, w / 40, 6, 61)) / 7);
        return band > 0.8 ? ANDESITE : band < -0.85 ? TUFF : STONE;
    }

    @Override
    public double[] eye() {
        return DepthForm.surface(this::outside, 112, -12, 0, 0, 0, -1);
    }

    @Override
    public synchronized List<double[]> pieces() {
        if (pieces == null) {
            pieces = new ArrayList<>();
            DepthForm.teeth(this, pieces, MAW_V, 0, MAW_R, -20, 6, 4);
            tree(235, -14, 1);
            tree(452, 20, 2);
            DepthForm.fray(pieces, 520, 730, u -> Math.max(10, ACROSS * taper(u)), u -> 0, u -> 0, 650, 5,
                    new int[]{SKIN, SKIN, STONE, FLESH, DIRT, GRAVEL});
        }
        return pieces;
    }

    /** A dead tree on the ground: a leaning trunk of logs three blocks thick, a few bare branches. */
    private void tree(double u, double w, int seed) {
        double v = topAt(u, w) - 2, leanU = 0.18 * (DepthLook.unit(seed, 0, 0, 62) - 0.5),
                leanW = 0.18 * (DepthLook.unit(seed, 1, 0, 62) - 0.5);
        int height = 7 + (int) (DepthLook.unit(seed, 2, 0, 62) * 3);
        for (int n = 0; n < height; n++) {
            pieces.add(new double[]{u + leanU * n * 3, v + n * 3, w + leanW * n * 3, 3, LOG});
        }
        for (int b = 0; b < 4; b++) {
            double a = 2 * Math.PI * DepthLook.unit(seed, b, 3, 63), at = 3 + (height - 3) * DepthLook.unit(seed, b, 4, 63);
            double bu = u + leanU * at * 3, bv = v + at * 3, bw = w + leanW * at * 3;
            for (int n = 1; n <= 2 + (int) (DepthLook.unit(seed, b, 5, 63) * 2); n++) {
                pieces.add(new double[]{bu + Math.cos(a) * n * 2.6, bv + n * 1.8, bw + Math.sin(a) * n * 2.6, 2.5, LOG});
            }
        }
    }
}
