package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TumbleTest {
    @Test
    void staysARotationOverTenMinutesOfFrames() {
        Tumble t = new Tumble(5, 0.4, 3);
        for (int f = 0; f < 36000; f++) {
            t.advance(f / 60.0, 1 / 60.0);
        }
        double[][] m = t.matrix();
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                double d = m[i][0] * m[j][0] + m[i][1] * m[j][1] + m[i][2] * m[j][2];
                assertTrue(Math.abs(d - (i == j ? 1 : 0)) < 1e-6, "row " + i + "." + j + " " + d);
            }
        }
    }

    @Test
    void theAxisWandersAndTheSpeedRisesAndFalls() {
        double slowest = 9, fastest = 0, leastAlike = 1;
        double[] first = Tumble.spin(0, 9, 0.4, 3);
        for (double t = 0; t < 60; t += 0.1) {
            double[] w = Tumble.spin(t, 9, 0.4, 3);
            double s = Math.sqrt(w[0] * w[0] + w[1] * w[1] + w[2] * w[2]);
            slowest = Math.min(slowest, s);
            fastest = Math.max(fastest, s);
            double f = Math.sqrt(first[0] * first[0] + first[1] * first[1] + first[2] * first[2]);
            leastAlike = Math.min(leastAlike, (w[0] * first[0] + w[1] * first[1] + w[2] * first[2]) / (s * f));
            assertTrue(s >= 0.4 - 1e-9 && s <= 3 + 1e-9, "speed " + s);
        }
        assertTrue(fastest - slowest > 1.5, "speed range " + slowest + ".." + fastest);
        assertTrue(leastAlike < 0, "the axis turned round: " + leastAlike);
    }

    @Test
    void twoBlocksDoNotTurnAlike() {
        int same = 0;
        for (double t = 0; t < 20; t += 0.5) {
            double[] a = Tumble.spin(t, 1, 0.4, 3), b = Tumble.spin(t, 2, 0.4, 3);
            if (Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]) < 0.2) {
                same++;
            }
        }
        assertTrue(same < 4, "alike " + same + " of 40");
    }

    @Test
    void theDriftKeepsWithinItsReachAndMovesSmoothly() {
        double[] last = Tumble.drift(0, 3, 0.5, 0.2);
        double most = 0;
        for (double t = 0.05; t < 120; t += 0.05) {
            double[] d = Tumble.drift(t, 3, 0.5, 0.2);
            for (int c = 0; c < 3; c++) {
                assertTrue(Math.abs(d[c]) <= 0.5 + 1e-9);
                most = Math.max(most, Math.abs(d[c]));
                assertTrue(Math.abs(d[c] - last[c]) < 0.05, "a jump at " + t);
            }
            last = d;
        }
        assertTrue(most > 0.2, "it does wander: " + most);
    }
}
