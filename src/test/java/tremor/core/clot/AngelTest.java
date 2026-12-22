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
                reach += a.shown[i] / 2 * Math.abs(dot(u[k], l)) + a.shown[j] / 2 * Math.abs(dot(v[k], l));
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
    void theHeartIsSeldomInTheMiddleAndNoBlockReachesIntoItsHollow() {
        Angel a = new Angel(7);
        int near = 0, looked = 0;
        for (int f = 0; f <= 60 * 90; f++) {
            a.advance(f / 60.0);
            if (f < 60 * 10) {
                continue;
            }
            double off = Math.sqrt(Math.pow(a.hx - a.cx, 2) + Math.pow(a.hy - a.cy, 2) + Math.pow(a.hz - a.cz, 2));
            assertTrue(off < 5.2, "the heart " + off + " from the middle");
            looked++;
            near += off < 1.5 ? 1 : 0;
            for (int j = 0; j < a.count; j++) {
                double d = Math.sqrt(Math.pow(a.x[j] - a.hx, 2) + Math.pow(a.y[j] - a.hy, 2) + Math.pow(a.z[j] - a.hz, 2));
                assertTrue(a.shown[j] == 0 || d - a.shown[j] * 0.8661 > Angel.HEART - 0.02, "a block " + d + " from the heart");
            }
        }
        assertTrue(near < looked * 0.12, "by the middle " + near + " of " + looked);
    }

    @Test
    void noBlockOfItLiesInAnother() {
        check(new Angel(7), false, 0.0008);
    }

    @Test
    void norWhileArrowsFlyThroughIt() {
        check(new Angel(7), true, 0.004);
    }

    /**
     * Falling out of the sky, drawn out over the player and snapped back, its wheels sliding along its body: as it is in
     * the scene, where its shell opens under its heart at the lowest, and three times later in its life.
     */
    @Test
    void norOnItsBand() {
        int looked = 0, laid = 0;
        double worst = 0;
        java.util.Map<String, Integer> who = new java.util.TreeMap<>();
        for (int n = 0; n < 4; n++) {
            Angel a = new Angel(7);
            a.hung = true;
            double from = Visit.BEATS * Angel.BEAT - Visit.LOW - 0.1 + 0.9 * n;
            for (int f = 0; f <= 60 * (from + Visit.GONE); f++) {
                double s = f / 60.0 - from;
                a.drawn = s < 0 ? 0 : Visit.drawn(s);
                a.advance(f / 60.0);
                if (s < Visit.DROPS || f % 9 != 0) {
                    continue;
                }
                double up = Visit.wheels(s);
                for (int j = 0; j < a.count; j++) {
                    a.y[j] += a.part[j] < Angel.WHEEL ? 0 : up;
                }
                for (int i = 0; i < a.count; i++) {
                    looked++;
                    for (int j = i + 1; j < a.count; j++) {
                        if (Math.abs(a.x[i] - a.x[j]) < 3 && Math.abs(a.y[i] - a.y[j]) < 3 && Math.abs(a.z[i] - a.z[j]) < 3) {
                            double d = depth(a, i, j);
                            if (d > 0.02) {
                                laid++;
                                who.merge(a.part[i] + "/" + a.row[i] + "-" + a.part[j] + "/" + a.row[j], 1, Integer::sum);
                                worst = Math.max(worst, d);
                            }
                        }
                    }
                }
                for (int j = 0; j < a.count; j++) {
                    double low = Visit.over(s) + a.y[j] - a.cy, half = a.shown[j] / 2, eyes = low + Visit.NEAR, heart = Visit.over(s) + a.hy - a.cy + Visit.NEAR;
                    assertTrue(n > 0 || low - half > (a.part[j] < Angel.WHEEL ? -Visit.BODY : -Visit.UNDER), "a block of " + a.part[j] + " " + low + " under its lowest middle at " + s);
                    a.y[j] -= a.part[j] < Angel.WHEEL ? 0 : up;
                    if (n == 0 && s > Visit.LOW - 0.1 && s < Visit.SNAPS + 0.1 && a.part[j] == Angel.SHELL && eyes > 0.3 && eyes < heart) {
                        double off = Math.hypot((a.x[j] - a.cx) / eyes - (a.hx - a.cx) / heart, (a.z[j] - a.cz) / eyes - (a.hz - a.cz) / heart);
                        assertTrue(off > 0.2 + half / eyes, "its shell before its heart at " + s);
                    }
                }
            }
        }
        System.out.printf("angel on its band: %d of %d looked at in another, the deepest %.2f, by parts %s%n", laid, looked, worst, who);
        assertTrue(laid < looked * 0.004, laid + " of " + looked + " blocks lay in another, the deepest by " + worst);
    }

    private static void check(Angel a, boolean shot, double most) {
        int looked = 0, laid = 0;
        double worst = 0;
        java.util.Map<String, Integer> who = new java.util.TreeMap<>();
        for (int f = 0; f <= 60 * 90; f++) {
            if (shot && f > 600) {
                // An arrow every four seconds, each its own way at somewhere in the clot.
                int n = (f - 600) / 240;
                double way = n * 2.4, s = (f - 600) % 240 / 60.0 * 50 - 45, off = 5 * Math.sin(n * 1.7);
                if (s < 30) {
                    a.arrow(n, Math.cos(way) * s - Math.sin(way) * off, 0.3 * s + 3 * Math.cos(n), Math.sin(way) * s + Math.cos(way) * off,
                            50 * Math.cos(way), 15, 50 * Math.sin(way));
                }
            }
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
                            who.merge(a.part[i] + "/" + a.row[i] + "-" + a.part[j] + "/" + a.row[j], 1, Integer::sum);
                            worst = Math.max(worst, d);
                        }
                    }
                }
            }
        }
        System.out.printf("angel%s: %d pieces, %d of %d looked at in another, the deepest %.2f, by parts %s%n", shot ? " shot through" : "", a.count, laid, looked, worst, who);
        assertTrue(laid < looked * most, laid + " of " + looked + " blocks lay in another, the deepest by " + worst);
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
                    assertTrue(f < 60 * 10 || a.y[j] > -30.5, "a block at " + a.y[j]);
                }
            }
            x = a.x.clone();
            y = a.y.clone();
            z = a.z.clone();
        }
        assertTrue(a.whole());
    }
}
