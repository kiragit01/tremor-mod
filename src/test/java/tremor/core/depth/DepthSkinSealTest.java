package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Casts rays at the smooth skin as the renderer draws it far from the camera (a copy of its rule, kept here: the block
 * on the surface with its faces left out, the column's copies with only their lower sides, a covered cell with its open
 * faces, the layer under the skin with its faces toward it) and counts the rays that get deeper than the skin without
 * meeting a face turned to them: cracks through which the water behind the body would show.
 */
class DepthSkinSealTest {
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};

    /** A face to hit: the corner of its box, the face's index. */
    private record Face(double u, double v, double w, int f) {
    }

    /** The faces drawn for the far skin round {@code (cu, cv, cw)}, within {@code r} cells, at {@code t} seconds. */
    private static List<Face> faces(int[][][] slices, double cu, double cv, double cw, int r, double t, boolean under) {
        List<Face> out = new ArrayList<>();
        for (int i = (int) cu - r; i <= (int) cu + r; i++) {
            int[] cells = slices[i][0];
            for (int n = 0; n < cells.length; n++) {
                int p = cells[n], j = DepthBody.j(p), k = DepthBody.k(p);
                if (Math.abs(j + 0.5 - cv) > r || Math.abs(k + 0.5 - cw) > r) {
                    continue;
                }
                int sm = slices[i][2][n];
                int[] e = STEP[DepthBody.face(sm)];
                double breath = DepthLook.breath(i + 0.5, Math.atan2(j + 0.5, k + 0.5) * DepthBody.RADIUS, t);
                if (!DepthBody.drawn(sm)) {
                    add(out, i + e[0] * breath, j + e[1] * breath, k + e[2] * breath, DepthBody.open(p));
                    continue;
                }
                double move = DepthBody.shift(sm) + breath;
                add(out, i + e[0] * move, j + e[1] * move, k + e[2] * move, 63 & ~DepthBody.hidden(sm));
                int sides = DepthBody.lowerSides(sm), steps = (int) Math.ceil(DepthBody.drop(sm) + 0.15);
                for (int m = 1; sides != 0 && m <= steps; m++) {
                    add(out, i + e[0] * (move - m), j + e[1] * (move - m), k + e[2] * (move - m), sides);
                }
            }
            for (int p : under ? slices[i][1] : new int[0]) {
                int j = DepthBody.j(p), k = DepthBody.k(p);
                if (Math.abs(j + 0.5 - cv) <= r && Math.abs(k + 0.5 - cw) <= r) {
                    add(out, i, j, k, DepthBody.open(p));
                }
            }
        }
        return out;
    }

    private static void add(List<Face> out, double u, double v, double w, int faces) {
        for (int f = 0; f < 6; f++) {
            if ((faces >> f & 1) != 0) {
                out.add(new Face(u, v, w, f));
            }
        }
    }

    /** How far along the ray from {@code p} along {@code d} (unit) the nearest face turned to it lies, or infinity. */
    private static double hit(List<Face> faces, double[] p, double[] d) {
        double best = Double.POSITIVE_INFINITY;
        for (Face f : faces) {
            int[] e = STEP[f.f];
            int axis = e[0] != 0 ? 0 : e[1] != 0 ? 1 : 2, sign = e[axis];
            if (d[axis] * sign >= 0) {
                continue; // seen from behind: culled
            }
            double[] o = {f.u, f.v, f.w};
            double t = (o[axis] + (sign > 0 ? 1 : 0) - p[axis]) / d[axis];
            if (t <= 0 || t >= best) {
                continue;
            }
            boolean in = true;
            for (int a = 0; a < 3 && in; a++) {
                double x = p[a] + d[a] * t;
                in = a == axis || x >= o[a] && x <= o[a] + 1;
            }
            if (in) {
                best = t;
            }
        }
        return best;
    }

    /** Of rays aimed at the skin from outside at every slant, how many get more than 3 blocks under it unmet. */
    private static int[] cracks(int[][][] slices, boolean under) {
        java.util.Random random = new java.util.Random(5);
        double[] tilts = {0, 30, 50, 65, 75, 82};
        int rays = 0, cracks = 0;
        for (int patch = 0; patch < 48; patch++) {
            double u = DepthBody.BODY + random.nextDouble() * 120, theta = random.nextDouble() * 2 * Math.PI;
            double rr = DepthBody.radius(u, theta), time = random.nextDouble() * 20;
            List<Face> faces = faces(slices, u, rr * Math.sin(theta), DepthBody.centerW(u) + rr * Math.cos(theta), 11, time, under);
            for (int n = 0; n < 900; n++) {
                double pu = u + (random.nextDouble() - 0.5) * 8, th = theta + (random.nextDouble() - 0.5) * 8 / rr;
                double pr = DepthBody.radius(pu, th);
                double[] s = {pu, pr * Math.sin(th), DepthBody.centerW(pu) + pr * Math.cos(th)}, g = DepthBody.normal(s[0], s[1], s[2]);
                norm(g);
                double tilt = Math.toRadians(tilts[n % tilts.length]), az = random.nextDouble() * 2 * Math.PI;
                double[] t1 = cross(g, Math.abs(g[0]) < 0.9 ? new double[]{1, 0, 0} : new double[]{0, 1, 0});
                norm(t1);
                double[] t2 = cross(g, t1), in = new double[3];
                for (int a = 0; a < 3; a++) {
                    in[a] = -(Math.cos(tilt) * g[a] + Math.sin(tilt) * (Math.cos(az) * t1[a] + Math.sin(az) * t2[a]));
                }
                // Only points seen from outside: none behind a lump on the ray's way in.
                boolean hidden = false;
                for (double x = 1.5; x < 20 && !hidden; x += 0.1) {
                    hidden = DepthBody.outside(s[0] - in[0] * x, s[1] - in[1] * x, s[2] - in[2] * x) < 0.3;
                }
                if (hidden) {
                    continue;
                }
                double[] o = {s[0] - in[0] * 20, s[1] - in[1] * 20, s[2] - in[2] * 20};
                double h = hit(faces, o, in), depth = -99;
                // Near the point aimed at only: the faces are gathered round the patch alone.
                for (double x = 14; x < Math.min(h, 26); x += 0.05) {
                    depth = Math.max(depth, -DepthBody.outside(o[0] + in[0] * x, o[1] + in[1] * x, o[2] + in[2] * x));
                }
                rays++;
                if (depth > 3) {
                    cracks++;
                }
            }
        }
        return new int[]{rays, cracks};
    }

    @Test
    void noRayAtTheFarSkinFromAnySlantPassesThroughIt() {
        int[][][] slices = DepthBody.build();
        int[] without = cracks(slices, false), with = cracks(slices, true);
        assertTrue(with[0] > 20000, "rays " + with[0]);
        // Without the layer under it, the cracks where the skin turns from one axis to another let rays through.
        assertTrue(without[1] > 50, "cracks without the layer under the skin: " + without[1]);
        assertEquals(0, with[1], "rays through the skin of " + with[0]);
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static void norm(double[] a) {
        double l = Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
        for (int n = 0; n < 3; n++) {
            a[n] /= l;
        }
    }
}
