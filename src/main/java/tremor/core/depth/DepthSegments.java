package tremor.core.depth;

import java.util.ArrayList;
import java.util.List;

/**
 * Segments: a chain of fifteen thick plates some 135 across and 105 high, overlapping like scales down its length,
 * each offset and turned against the one before, a lip standing out round each torn rim; the first carries the maw and
 * the eye; the last ones smaller and coming apart, the tail fraying into loose blocks; under every plate a fringe of
 * jointed block legs reaching down and out.
 */
public final class DepthSegments implements DepthForm {
    public static final DepthSegments INSTANCE = new DepthSegments();
    static final int COUNT = 15;
    static final double MAW_V = -8, MAW_R = 30, MAW_DEEP = 45;
    /** Each plate: middle (u, v, w), half thickness, radius, and its turn (yaw, pitch, roll, radians). */
    private final double[][] plates = new double[COUNT][8];
    private final double mawU, end;
    private List<double[]> pieces;

    private DepthSegments() {
        double u = 45;
        for (int k = 0; k < COUNT; k++) {
            double t = Math.max(0, Math.min(1, (k - 7) / 7.0));
            double radius = (k == 0 ? 66 : 60 * (1 - 0.65 * t * t * (3 - 2 * t)))
                    * (1 + 0.16 * (DepthLook.unit(k, 6, 0, 71) - 0.5));
            double half = 6 + 28 * radius / 60;
            double[] p = plates[k];
            if (k > 0) {
                double[] q = plates[k - 1];
                // Overlapping like scales, the last three drawn apart.
                u = q[0] + (k >= COUNT - 3 ? 1.12 : 0.78) * (q[3] + half);
            }
            p[0] = u;
            p[1] = 20 * (DepthLook.unit(k, 1, 0, 71) - 0.5);
            p[2] = 18 * (DepthLook.unit(k, 2, 0, 71) - 0.5);
            p[3] = half;
            p[4] = radius;
            p[5] = 0.44 * (DepthLook.unit(k, 3, 0, 71) - 0.5);
            p[6] = 0.6 * (DepthLook.unit(k, 4, 0, 71) - 0.5);
            p[7] = 1.0 * (DepthLook.unit(k, 5, 0, 71) - 0.5);
        }
        double[] last = plates[COUNT - 1];
        end = last[0] + last[3];
        mawU = DepthForm.front(this::solid, -20, MAW_V, 0);
    }

    /** The point {@code (u, v, w)} in plate {@code p}'s own frame: across its face, up, and through it. */
    private static double[] local(double[] p, double u, double v, double w) {
        double x = u - p[0], y = v - p[1], z = w - p[2];
        double cy = Math.cos(p[5]), sy = Math.sin(p[5]), cp = Math.cos(p[6]), sp = Math.sin(p[6]),
                cr = Math.cos(p[7]), sr = Math.sin(p[7]);
        double x1 = x * cy - z * sy, z1 = x * sy + z * cy;
        double x2 = x1 * cp - y * sp, y2 = x1 * sp + y * cp;
        return new double[]{x2, y2 * cr - z1 * sr, y2 * sr + z1 * cr};
    }

    private double plate(int k, double u, double v, double w) {
        double[] p = plates[k], l = local(p, u, v, w);
        if (Math.abs(l[0]) > p[3] + 20 || Math.hypot(l[1], l[2]) > p[4] + 20) {
            return 20;
        }
        double torn = p[4] * (1 + 0.07 * (DepthLook.noise3(Math.atan2(l[1], l[2]) * 3, k * 2.7, 0, 72) - 0.5) * 2);
        // Wider than high, so its turn shows; a lip standing out round its rim, so each plate's edge reads.
        double disc = DepthForm.ellipsoid(l[0], l[1], l[2], p[3] * 1.25, torn * 0.88, torn * 1.12);
        double r = Math.hypot(l[1] / 0.88, l[2] / 1.12) / torn, lip = Math.max(0, Math.min(1, (r - 0.72) / 0.2));
        return Math.max(disc, Math.abs(l[0]) - p[3] - 5 * lip * lip * (3 - 2 * lip));
    }

    private double solid(double u, double v, double w) {
        double d = 20;
        for (int k = 0; k < COUNT; k++) {
            d = Math.min(d, plate(k, u, v, w));
        }
        return d - 2 * (DepthLook.noise3(u / 17, v / 17, w / 17, 73) - 0.5);
    }

    @Override
    public double[] bounds() {
        return new double[]{-12, end + 170, -150, 95, -120, 120};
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
        return DepthForm.surface(this::outside, plates[0][0] + 4, 22, plates[0][2], 0, 0, -1);
    }

    @Override
    public synchronized List<double[]> pieces() {
        if (pieces == null) {
            pieces = new ArrayList<>();
            DepthForm.teeth(this, pieces, MAW_V, 0, MAW_R, -20, 6, 6);
            for (int k = 0; k < COUNT - 2; k++) {
                legs(k);
            }
            double[] last = plates[COUNT - 1];
            DepthForm.fray(pieces, end - 20, end + 160, u -> Math.max(10, last[4] * 0.8), u -> last[1], u -> last[2],
                    450, 7, new int[]{SKIN});
        }
        return pieces;
    }

    /** A fringe of legs under plate {@code k}: each from its underside down and out, bent at a knee, a little back. */
    private void legs(int k) {
        double[] p = plates[k];
        int count = k == 0 ? 6 : 4 + (int) (DepthLook.unit(k, 6, 0, 74) * 3);
        for (int n = 0; n < count; n++) {
            double phi = Math.toRadians(-58 + 116 * (n + 0.5 + 0.4 * (DepthLook.unit(k, n, 1, 75) - 0.5)) / count);
            double length = (26 + 22 * DepthLook.unit(k, n, 2, 75)) * (0.5 + 0.5 * p[4] / 60);
            double[] at = DepthForm.surface(this::solid, p[0] + 6 * (DepthLook.unit(k, n, 3, 75) - 0.5), p[1],
                    p[2], 0, -Math.cos(phi), Math.sin(phi));
            double du = 0.25, dv = -Math.cos(phi * 1.3), dw = Math.sin(phi * 1.3) * 1.2;
            double l = Math.sqrt(du * du + dv * dv + dw * dw);
            du /= l;
            dv /= l;
            dw /= l;
            double u = at[0], v = at[1] + 2, w = at[2];
            for (double s = 0; s < length; s += 3) {
                if (s > length * 0.45) {
                    // The knee: below it the leg reaches more downward.
                    dv = Math.min(dv, -0.9);
                    double m = Math.sqrt(du * du + dv * dv + dw * dw);
                    du /= m;
                    dv /= m;
                    dw /= m;
                }
                pieces.add(new double[]{u, v, w, s > length * 0.8 ? 3 : 4, SKIN});
                u += du * 3;
                v += dv * 3;
                w += dw * 3;
            }
        }
    }
}
