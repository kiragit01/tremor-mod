package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DepthGazeTest {
    private static final double DT = 1 / 60.0;
    /** The big eye's black, and the two knots drawn in it. */
    private static final double A = 5.28, B = 6.6;

    private static double[][] several() {
        return DepthLook.starePupils(0);
    }

    private static double[][] many() {
        return DepthLook.starePupils(1);
    }

    private static double[][] ring() {
        return DepthLook.starePupils(2);
    }

    @Test
    void itOpensWhereThePlayerLooksAtTheFlank() {
        // The first act's opening: the player 12 blocks off the flank, looking 30 degrees off its line (the creature
        // came from where they look), beside the head: the look meets the flank 24 blocks out, and there the eye opens.
        double gap = 12, w = -(DepthBody.RADIUS + gap), c = Math.cos(Math.toRadians(30)), s = Math.sin(Math.toRadians(30));
        double[] seen = DepthLook.funnelSeen(90, 0, w, c, 0, s, 28);
        assertEquals(90 + gap / Math.tan(Math.toRadians(30)), seen[0], 1e-6);
        assertEquals(Math.PI, Math.abs(seen[1]), 1e-9);
        // Looked at squarely it opens at the place nearest them, as before.
        double[] square = DepthLook.funnelSeen(90, 0, w, 0, 0, 1, 28), near = DepthLook.funnelTarget(90, 0, w);
        assertEquals(near[0], square[0], 1e-9);
        assertEquals(near[1], square[1], 1e-9);
        // A look that skims the flank is drawn back to within reach, still on the side they look to.
        double[] far = DepthLook.funnelSeen(90, 0, w, Math.cos(Math.toRadians(8)), 0, Math.sin(Math.toRadians(8)), 28);
        assertEquals(Math.sqrt(28 * 28 - gap * gap), far[0] - 90, 1e-6);
        // Looking away from it, or along it, there is no such place.
        assertEquals(null, DepthLook.funnelSeen(90, 0, w, c, 0, -s, 28));
        assertEquals(null, DepthLook.funnelSeen(90, 0, w, 1, 0, 0, 28));
    }

    @Test
    void aRingsPupilsLieApartRoundABlackMiddle() {
        double[][] ring = ring();
        for (int i = 0; i < ring.length; i++) {
            assertTrue(Math.hypot(ring[i][0], ring[i][1]) - ring[i][3] / 2 > 0.6, "the middle is left black: " + i);
            for (int j = 0; j < i; j++) {
                double gap = Math.hypot(ring[i][0] - ring[j][0], ring[i][1] - ring[j][1]) - (ring[i][3] + ring[j][3]) / 2;
                assertTrue(gap > 0.04, "pupils " + i + " and " + j + " touch: " + gap);
            }
        }
    }

    /** Runs {@code g} from {@code from} to {@code to} seconds, the camera and the light given by the time. */
    private static void run(DepthGaze g, double from, double to, java.util.function.DoubleFunction<double[]> camera,
                            java.util.function.DoubleUnaryOperator light) {
        double[] l = new double[g.count()];
        for (double t = from; t < to - 1e-9; t += DT) {
            double[] c = camera.apply(t);
            java.util.Arrays.fill(l, light.applyAsDouble(t));
            g.advance(t, DT, c[0], c[1], c[2], l);
        }
    }

    @Test
    void aKnotsPupilsLieApartTheBiggestInTheMiddle() {
        for (double[][] knot : new double[][][]{several(), many()}) {
            assertTrue(Math.hypot(knot[0][0], knot[0][1]) < 1e-9, "the biggest in the middle");
            for (int i = 0; i < knot.length; i++) {
                assertTrue(i == 0 || knot[i][3] <= knot[i - 1][3], "sizes fall");
                for (int j = 0; j < i; j++) {
                    double gap = Math.hypot(knot[i][0] - knot[j][0], knot[i][1] - knot[j][1]) - (knot[i][3] + knot[j][3]) / 2;
                    assertTrue(gap > 0.04, "pupils " + i + " and " + j + " touch: " + gap);
                }
                assertTrue(Math.hypot(knot[i][0], knot[i][1]) + knot[i][3] / 2 < 3, "a knot, not a scatter: " + i);
            }
        }
    }

    @Test
    void theyDartAboutThenAllFindThePlayerAndAreStill() {
        DepthGaze g = new DepthGaze(several(), A, B, 0.14, 5);
        run(g, 0, 0.8, t -> new double[]{2, 1, 12}, t -> 0);
        int held = 0;
        for (int n = 0; n < g.count(); n++) {
            held += g.holds(n) ? 1 : 0;
        }
        assertEquals(0, held, "none has found the player before the eye has");
        run(g, 0.8, DepthGaze.FIND_AFTER + DepthGaze.FIND_OVER + 0.5, t -> new double[]{2, 1, 12}, t -> 0);
        for (int n = 0; n < g.count(); n++) {
            assertTrue(g.holds(n), "pupil " + n + " holds on the player");
        }
        // Still: over a second with the player still, the knot's middle does not move at all, and at most one pupil
        // (one broken off for a moment) moves or turns.
        double[] middle = g.middle().clone();
        double[][] at = new double[g.count()][], turned = new double[g.count()][];
        for (int n = 0; n < g.count(); n++) {
            at[n] = g.at(n).clone();
            turned[n] = g.matrix(n)[2].clone();
        }
        run(g, 2.2, 3.2, t -> new double[]{2, 1, 12}, t -> 0);
        assertEquals(middle[0], g.middle()[0], 1e-12);
        assertEquals(middle[1], g.middle()[1], 1e-12);
        int moved = 0;
        for (int n = 0; n < g.count(); n++) {
            double[] p = g.at(n), r = g.matrix(n)[2];
            double d = Math.abs(p[0] - at[n][0]) + Math.abs(p[1] - at[n][1]) + Math.abs(p[2] - at[n][2])
                    + Math.abs(r[0] - turned[n][0]) + Math.abs(r[1] - turned[n][1]) + Math.abs(r[2] - turned[n][2]);
            moved += d > 1e-3 ? 1 : 0;
        }
        assertTrue(moved <= 1, moved + " pupils moved while it stared");
    }

    @Test
    void everyPupilThatHoldsTurnsAFaceToThePlayer() {
        DepthGaze g = new DepthGaze(several(), A, B, 0.14, 6);
        double[] camera = {-5, 3, 9};
        run(g, 0, 3, t -> camera, t -> 0);
        for (int n = 0; n < g.count(); n++) {
            if (!g.holds(n)) {
                continue;
            }
            double[] p = g.at(n);
            double dx = camera[0] - p[0], dy = camera[1] - p[1], dz = camera[2] - p[2], l = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double[][] m = g.matrix(n);
            double best = 0;
            for (int axis = 0; axis < 3; axis++) {
                best = Math.max(best, Math.abs(m[0][axis] * dx + m[1][axis] * dy + m[2][axis] * dz) / l);
            }
            assertTrue(best > Math.cos(DepthGaze.ASKEW + Math.toRadians(2)), "pupil " + n + " is " + Math.toDegrees(Math.acos(best))
                    + " degrees off the player");
            assertTrue(best < 1 - 1e-5, "pupil " + n + " is a flat square to the player");
        }
    }

    @Test
    void itFollowsASwimmingPlayerInJumpsAndKeepsUp() {
        DepthGaze g = new DepthGaze(several(), A, B, 0.14, 7);
        run(g, 0, 3, t -> new double[]{-4, 0, 12}, t -> 0);
        // The player swims past at a block and a half a second.
        double[] last = g.middle().clone();
        int frames = 0, moving = 0;
        double farthest = 0;
        double[] l = new double[g.count()];
        for (double t = 3; t < 8; t += DT, frames++) {
            double x = -4 + 1.5 * (t - 3);
            g.advance(t, DT, x, 0, 12, l);
            double[] m = g.middle(), want = g.wanted(x, 0, 12);
            moving += Math.hypot(m[0] - last[0], m[1] - last[1]) > 1e-9 ? 1 : 0;
            farthest = Math.max(farthest, Math.hypot(m[0] - want[0], m[1] - want[1]));
            last = m.clone();
        }
        assertTrue(moving > 0 && moving < frames * 0.45, "it moves in jumps: " + moving + " of " + frames + " frames");
        assertTrue(farthest < DepthGaze.DEAD + 0.25, "it keeps up: " + farthest + " behind at the most");
        assertTrue(g.middle()[0] > 0.2, "and looks the way the player went: " + g.middle()[0]);
    }

    @Test
    void lightShrinksThemAtOnceAndTheyWidenSlowly() {
        DepthGaze g = new DepthGaze(several(), A, B, 0.14, 8);
        run(g, 0, 3, t -> new double[]{0, 0, 12}, t -> 0);
        double full = g.size(0), wide = g.opening()[0];
        run(g, 3, 3.25, t -> new double[]{0, 0, 12}, t -> 1);
        assertTrue(g.size(0) < full * (DepthGaze.SHRUNK + 0.05), "shrunk within a quarter second: " + g.size(0) / full);
        run(g, 3.25, 4.5, t -> new double[]{0, 0, 12}, t -> 1);
        assertTrue(g.opening()[0] < wide * (DepthGaze.OPEN_LIT / DepthGaze.OPEN_DARK + 0.03), "the opening has drawn shut: "
                + g.opening()[0] / wide);
        run(g, 4.5, 5, t -> new double[]{0, 0, 12}, t -> 0);
        assertTrue(g.size(0) < full * 0.85, "still small half a second after the light went: " + g.size(0) / full);
        run(g, 5, 12, t -> new double[]{0, 0, 12}, t -> 0);
        assertTrue(g.size(0) > full * 0.97 && g.opening()[0] > wide * 0.97, "wide again in the dark");
    }

    @Test
    void noPupilIsEverOutsideTheOpening() {
        for (double[][] knot : new double[][][]{several(), many(), ring()}) {
            DepthGaze g = new DepthGaze(knot, A, B, 0.14, 9);
            double[] l = new double[g.count()];
            // The player swimming round and far aside, the light coming and going.
            for (double t = 0; t < 40; t += DT) {
                double x = 30 * Math.sin(t * 0.7), y = 14 * Math.sin(t * 0.31 + 1), light = Math.sin(t * 0.9) > 0.3 ? 1 : 0;
                java.util.Arrays.fill(l, light);
                g.advance(t, DT, x, y, 12, l);
                double[] open = g.opening();
                for (int n = 0; n < g.count(); n++) {
                    double[] p = g.at(n);
                    double e = Math.sqrt(p[0] * p[0] / (open[0] * open[0]) + p[1] * p[1] / (open[1] * open[1]));
                    assertTrue(e < 1, "pupil " + n + " under the dark blocks at " + t + ": " + e);
                }
            }
        }
    }

    @Test
    void itsTurningsStayTurnings() {
        DepthGaze g = new DepthGaze(many(), A, B, 0.14, 10);
        double[] l = new double[g.count()];
        for (double t = 0; t < 120; t += DT) {
            g.advance(t, DT, 20 * Math.sin(t), 5, 12, l);
        }
        for (int n = 0; n < g.count(); n++) {
            double[][] m = g.matrix(n);
            for (int i = 0; i < 3; i++) {
                for (int j = 0; j < 3; j++) {
                    double d = m[i][0] * m[j][0] + m[i][1] * m[j][1] + m[i][2] * m[j][2];
                    assertEquals(i == j ? 1 : 0, d, 1e-9);
                }
            }
        }
    }
}
