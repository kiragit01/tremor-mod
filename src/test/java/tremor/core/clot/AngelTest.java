package tremor.core.clot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AngelTest {
    /** Whether the cubes of pieces {@code i} and {@code j} share any room (the separating axes of two boxes). */
    private static double depth(Angel a, int i, int j) {
        double[] p = {a.x[j] - a.x[i], a.y[j] - a.y[i], a.z[j] - a.z[i]};
        double[][] u = axes(a, i), v = axes(a, j);
        double least = 9;
        for (int n = 0; n < 15; n++) {
            double[] l = n < 3 ? u[n] : n < 6 ? v[n - 3] : cross(u[(n - 6) / 3], v[(n - 6) % 3]);
            double len = Math.sqrt(dot(l, l));
            if (len < 1e-4) {
                continue;
            }
            double reach = 0;
            for (int k = 0; k < 3; k++) {
                reach += a.size[i] / 2 * Math.abs(dot(u[k], l)) + a.size[j] / 2 * Math.abs(dot(v[k], l));
            }
            least = Math.min(least, (reach - Math.abs(dot(p, l))) / len);
        }
        return least;
    }

    private static double[][] axes(Angel g, int j) {
        double a = g.qw[j], b = g.qx[j], c = g.qy[j], d = g.qz[j];
        return new double[][]{{1 - 2 * (c * c + d * d), 2 * (b * c + a * d), 2 * (b * d - a * c)},
                {2 * (b * c - a * d), 1 - 2 * (b * b + d * d), 2 * (c * d + a * b)},
                {2 * (b * d + a * c), 2 * (c * d - a * b), 1 - 2 * (b * b + c * c)}};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    @Test
    void noBlockOfItLiesInAnother() {
        Angel a = new Angel(7);
        int looked = 0, laid = 0;
        double worst = 0;
        java.util.Map<String, Integer> who = new java.util.TreeMap<>();
        for (int f = 0; f <= 60 * 90; f++) {
            a.advance(f / 60.0);
            if (f < 60 * 10 || f % 45 != 0) {
                continue;
            }
            for (int i = 0; i < a.count; i++) {
                looked++;
                for (int j = i + 1; j < a.count; j++) {
                    if (Math.abs(a.x[i] - a.x[j]) < 3 && Math.abs(a.y[i] - a.y[j]) < 3 && Math.abs(a.z[i] - a.z[j]) < 3) {
                        double d = depth(a, i, j);
                        if (d > 0.02) {
                            laid++;
                            who.merge(a.part[i] + "-" + a.part[j], 1, Integer::sum);
                            worst = Math.max(worst, d);
                        }
                    }
                }
            }
        }
        System.out.printf("angel: %d pieces, %d of %d looked at in another, the deepest %.2f, by parts %s%n", a.count, laid, looked, worst, who);
        assertTrue(laid < looked * 0.0005, laid + " of " + looked + " blocks lay in another, the deepest by " + worst);
    }

    @Test
    void itHangsClearOfTheGroundAndMovesWithoutJumps() {
        Angel a = new Angel(7);
        double[] x = null, y = null, z = null;
        for (int f = 0; f <= 60 * 30; f++) {
            a.advance(f / 60.0);
            if (x != null) {
                for (int j = 0; j < a.count; j++) {
                    double d = Math.sqrt(Math.pow(a.x[j] - x[j], 2) + Math.pow(a.y[j] - y[j], 2) + Math.pow(a.z[j] - z[j], 2));
                    assertTrue(d < (f < 60 * 10 ? 1.3 : 0.6), "a block went " + d + " in a frame at " + f / 60.0);
                    assertTrue(f < 60 * 10 || a.y[j] > -29.5, "a block at " + a.y[j]);
                }
            }
            x = a.x.clone();
            y = a.y.clone();
            z = a.z.clone();
        }
        assertTrue(a.whole());
    }
}
