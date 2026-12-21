package tremor.core.clot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClotTest {
    private static final int SKIN = 900, LINING = 400;
    /** Level ground, the rift running along z (yaw 0), eight wide. */
    private static final Clot.Floor FLOOR = (x, z) -> Math.abs(x) < 4 ? Double.NaN : 0;

    /** A clot whose blocks were dug out of the rift's top layers from the first second on, run to {@code to}. */
    private static Clot run(double fps, double to) {
        Clot clot = new Clot(SKIN, LINING, 0, 11);
        for (int j = 0; j < SKIN; j++) {
            clot.ground(j, j % 7 - 3, -0.5 - j / 7 / 43, j / 7 % 43 - 21);
        }
        clot.advance(0, FLOOR);
        for (int f = 1; f <= to * fps; f++) {
            if (f == (int) fps) {
                for (int j = 0; j < SKIN; j++) {
                    clot.dug(j);
                }
            }
            clot.advance(f / fps, FLOOR);
        }
        return clot;
    }

    private static double off(Clot c, int j) {
        return Math.sqrt(Math.pow(c.x[j] - c.cx, 2) + Math.pow(c.y[j] - c.cy, 2) + Math.pow(c.z[j] - c.cz, 2));
    }

    @Test
    void itStandsOverTheRiftWholeAtAnyFrameRate() {
        double[] mean = new double[2];
        for (int k = 0; k < 2; k++) {
            Clot c = run(k == 0 ? 30 : 144, 18);
            int body = 0, away = 0;
            double top = -99;
            for (int j = 0; j < SKIN; j++) {
                if (c.state[j] == Clot.BODY && off(c, j) > 2.5 && off(c, j) < 17) {
                    body++;
                    mean[k] += off(c, j);
                    top = Math.max(top, c.y[j]);
                } else {
                    away++; // shaken off, or on its way up again
                }
            }
            assertTrue(away < SKIN * 0.05, away + " of the skin's blocks not on it");
            mean[k] /= body;
            assertTrue(body > SKIN * 0.95, body + " of the skin's blocks stand");
            assertTrue(top > 13 && top < 23, "its crown at " + top);
        }
        assertEquals(mean[0], mean[1], 0.35);
    }

    @Test
    void nothingJumpsAndNothingComesUpThroughTheWholeGround() {
        Clot c = new Clot(SKIN, LINING, 0, 11);
        for (int j = 0; j < SKIN; j++) {
            c.ground(j, j % 7 - 3, -0.5 - j / 7 / 43, j / 7 % 43 - 21);
        }
        c.advance(0, FLOOR);
        double[] x = new double[c.count], y = new double[c.count], z = new double[c.count];
        int through = 0;
        for (int f = 1; f <= 60 * 16; f++) {
            byte[] was = c.state.clone();
            System.arraycopy(c.x, 0, x, 0, c.count);
            System.arraycopy(c.y, 0, y, 0, c.count);
            System.arraycopy(c.z, 0, z, 0, c.count);
            if (f == 60) {
                for (int j = 0; j < SKIN; j++) {
                    c.dug(j);
                }
            }
            c.advance(f / 60.0, FLOOR);
            for (int j = 0; j < c.count; j++) {
                if (was[j] == Clot.DOWN || c.state[j] == Clot.DOWN) {
                    continue; // out of sight
                }
                double d = Math.sqrt(Math.pow(c.x[j] - x[j], 2) + Math.pow(c.y[j] - y[j], 2) + Math.pow(c.z[j] - z[j], 2));
                assertTrue(d < 0.75, "a block went " + d + " in a frame at " + f / 60.0);
                if (c.state[j] == Clot.BODY && y[j] < 0 && c.y[j] >= 0 && Math.abs(c.x[j]) > 5.2) {
                    through++;
                }
            }
        }
        assertTrue(through < c.count / 50, through + " blocks came up through whole ground");
    }

    @Test
    void anArrowFliesThroughAGapThatShutsBehindIt() {
        Clot c = run(60, 17);
        // Across the way it faces: along x it would be leaning into the arrow's way, along z it lies square to it.
        double t = 17, ax = c.cx - 24, speed = 45;
        int before = inWay(c, 0.9);
        assertTrue(before > 5, "whole before it: " + before);
        int least = 99;
        for (int f = 1; f <= 60 * 5; f++) {
            t += 1 / 60.0;
            ax += speed / 60;
            if (ax < c.cx + 20) {
                c.arrow(7, ax, c.cy, c.cz, speed, 0, 0);
            }
            c.advance(t, FLOOR);
            if (Math.abs(ax - c.cx) < 9) {
                for (int j = 0; j < c.count; j++) {
                    boolean hit = c.state[j] == Clot.BODY && Math.abs(c.x[j] - ax) < 0.5
                            && Math.hypot(c.y[j] - c.cy, c.z[j] - c.cz) < 0.55;
                    assertTrue(!hit, "the arrow went through a block");
                }
            }
            least = Math.min(least, inWay(c, 0.9));
        }
        assertEquals(0, least, "the gap was clear");
        assertTrue(inWay(c, 0.9) > before / 2, "shut again: " + inWay(c, 0.9) + " of " + before);
    }

    /** How many blocks lie within {@code r} of the line through its middle along x. */
    private static int inWay(Clot c, double r) {
        int n = 0;
        for (int j = 0; j < c.count; j++) {
            n += c.state[j] == Clot.BODY && Math.hypot(c.y[j] - c.cy, c.z[j] - c.cz) < r ? 1 : 0;
        }
        return n;
    }
}
