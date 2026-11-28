package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

import org.junit.jupiter.api.Test;

class DepthTailTest {
    private static final double RATE = DepthTail.RATE, DEEP = 58, TICK = 0.05;
    private static final DoubleFunction<DepthChase.Pose> SCENE = t -> DepthChase.scene(t, 0.5, 160, 0.5, 48);
    /** The route of seed 7, which the chase films use. */
    private static final DepthRoute ROUTE = DepthRoute.of(7, 0.5, 160, 0.5);
    private static final DoubleFunction<DepthChase.Pose> CHASE = c -> DepthChase.pose(ROUTE, c);

    /** The body going straight along x at {@code speed} blocks a second. */
    private static DoubleFunction<DepthChase.Pose> straight(double speed) {
        return t -> DepthChase.Pose.facing(speed * t, 160, 0, new double[]{1, 0, 0});
    }

    /** Every block loose at {@code t}: its number, age and place. */
    private static List<double[]> loose(DoubleFunction<DepthChase.Pose> pose, double t) {
        List<double[]> out = new ArrayList<>();
        double[] p = new double[12];
        for (long n = DepthTail.first(t, RATE); n <= DepthTail.last(t, RATE); n++) {
            if (DepthTail.at(n, RATE, t, pose, DEEP, p)) {
                out.add(new double[]{n, t - DepthTail.born(n, RATE), p[0], p[1], p[2]});
            }
        }
        return out;
    }

    /** How far behind the end of the tail ({@link DepthTail#TO}) each block lies, in bins of two seconds of its age. */
    private static double[] lagByAge(DoubleFunction<DepthChase.Pose> pose, double t) {
        double tip = pose.apply(t).x() - DepthTail.TO;
        double[] lag = new double[10];
        int[] count = new int[10];
        for (double[] b : loose(pose, t)) {
            int bin = Math.min(9, (int) (b[1] / 2));
            lag[bin] += tip - b[2];
            count[bin]++;
        }
        for (int bin = 0; bin < 10; bin++) {
            assertTrue(count[bin] > 3, "too few blocks " + 2 * bin + " to " + (2 * bin + 2) + " seconds old");
            lag[bin] /= count[bin];
        }
        return lag;
    }

    @Test
    void aBlockComesLooseWhollyUnderTheHideWhereverTheBodyIs() {
        double[] p = new double[12];
        int checked = 0;
        for (long n = -200; n < 900; n++) {
            double born = DepthTail.born(n, RATE);
            if (!DepthTail.at(n, RATE, born, SCENE, DEEP, p)) {
                continue;
            }
            double[] b = SCENE.apply(born).body(p[0], p[1], p[2]);
            // Its middle deeper than a turned cube's half diagonal and the skin's breath together.
            assertTrue(DepthBody.outside(b[0], b[1], b[2]) < -1.3, "block " + n + " shows as it comes loose");
            checked++;
        }
        assertTrue(checked > 300);
    }

    @Test
    void theFartherBackTheMoreItLagsAndTheSlowerItGoes() {
        double t = 60;
        double[] lag = lagByAge(straight(15), t);
        for (int bin = 1; bin < 10; bin++) {
            assertTrue(lag[bin] > lag[bin - 1] + 3, "blocks " + 2 * bin + " seconds old lag no more than the younger");
        }
        assertTrue(lag[0] < 15 && lag[9] > 150, "lags " + lag[0] + " .. " + lag[9]);
        double[] along = new double[2];
        double[] p = new double[12];
        for (double[] b : loose(straight(15), t)) {
            if (b[1] < 1 || b[1] > 15) {
                DepthTail.at((long) b[0], RATE, t + TICK, straight(15), DEEP, p);
                along[b[1] < 1 ? 0 : 1] += (p[0] - b[2]) / TICK;
            }
        }
        assertTrue(along[0] / 8 > 3 * along[1] / 40, "the old ones go as fast as the young");
    }

    @Test
    void speedStretchesIt() {
        double[] slow = lagByAge(straight(5), 60), fast = lagByAge(straight(15), 60);
        for (int bin = 1; bin < 10; bin++) {
            assertTrue(fast[bin] > 2.5 * slow[bin], "at " + 2 * bin + " seconds: " + slow[bin] + " and " + fast[bin]);
        }
    }

    @Test
    void aStopLetsTheBlocksBehindComeOnAndSettle() {
        // Going at 15, slowing to a stop over a second from 40 s.
        DoubleFunction<DepthChase.Pose> stopping = t -> DepthChase.Pose.facing(
                15 * (t < 40 ? t : t < 41 ? t - (t - 40) * (t - 40) / 2 : 40.5), 160, 0, new double[]{1, 0, 0});
        double[] p = new double[12], q = new double[12];
        double came = 0, before = 0, after = 0;
        int counted = 0;
        for (double[] b : loose(stopping, 40)) {
            long n = (long) b[0];
            if (!DepthTail.at(n, RATE, 47 + TICK, stopping, DEEP, p) || !DepthTail.at(n, RATE, 47, stopping, DEEP, p)) {
                continue;
            }
            DepthTail.at(n, RATE, 41, stopping, DEEP, q);
            came += p[0] - q[0];
            DepthTail.at(n, RATE, 40 + TICK, stopping, DEEP, q);
            before += Math.abs(q[0] - b[2]) / TICK;
            DepthTail.at(n, RATE, 47 + TICK, stopping, DEEP, q);
            after += Math.abs(q[0] - p[0]) / TICK;
            counted++;
        }
        assertTrue(counted > 60);
        assertTrue(came / counted > 1.5, "they hardly come on once it stopped: " + came / counted);
        assertTrue(after < 0.15 * before, "they do not settle: " + before / counted + " then " + after / counted);
    }

    @Test
    void aTurnFlingsTheBlocksWide() {
        // The body turning about a point near the end of its tail: where the blocks come loose goes round on circles.
        DoubleFunction<DepthChase.Pose> turning = t -> {
            double[] f = {Math.cos(0.25 * t), 0, Math.sin(0.25 * t)};
            return DepthChase.Pose.facing(630 * f[0], 160, 630 * f[2], f);
        };
        double[] p = new double[12];
        double wider = 0;
        int counted = 0;
        for (double[] b : loose(turning, 30)) {
            if (b[1] < 2 || b[1] > 6) {
                continue;
            }
            long n = (long) b[0];
            double[] from = DepthTail.world(turning.apply(DepthTail.born(n, RATE)), DepthTail.loose(n));
            wider += Math.hypot(b[2], b[4]) - Math.hypot(from[0], from[2]);
            counted++;
        }
        assertTrue(counted > 12 && wider / counted > 1, counted + " blocks keep to the circle: " + wider / counted);
    }

    @Test
    void noBlockJumpsBetweenTicks() {
        double[] a = new double[12], m = new double[12], b = new double[12];
        for (int course = 0; course < 2; course++) {
            DoubleFunction<DepthChase.Pose> pose = course == 0 ? SCENE : CHASE;
            for (double t = 0; t < (course == 0 ? 95 : 200); t += 0.25) {
                for (long n = DepthTail.first(t, RATE); n <= DepthTail.last(t + TICK, RATE); n++) {
                    if (!DepthTail.at(n, RATE, t, pose, DEEP, a) || !DepthTail.at(n, RATE, t + TICK, pose, DEEP, b)) {
                        continue;
                    }
                    DepthTail.at(n, RATE, t + TICK / 2, pose, DEEP, m);
                    double move = 0, bend = 0;
                    for (int c = 0; c < 3; c++) {
                        move += (b[c] - a[c]) * (b[c] - a[c]);
                        double off = m[c] - (a[c] + b[c]) / 2;
                        bend += off * off;
                    }
                    // Never faster than the tail's end itself sweeps in the chase's turns (some 2 blocks a tick 620
                    // blocks behind the head, more as far back as it lies), and no step within the tick.
                    assertTrue(Math.sqrt(move) < 2 * DepthTail.TO / 620, "block " + n + " moves " + Math.sqrt(move)
                            + " at " + t + " s");
                    assertTrue(Math.sqrt(bend) < 0.1, "block " + n + " jumps at " + t + " s");
                    for (int c = 3; c < 12; c++) {
                        assertTrue(Math.abs(a[c] - b[c]) < 0.08, "block " + n + " turns at once at " + t + " s");
                    }
                }
            }
        }
    }

    @Test
    void theSpacingIsRaggedAndNoTwoComeLooseEvenly() {
        double[] lags = loose(straight(15), 60).stream().mapToDouble(b -> -b[2]).sorted().toArray();
        double sum = 0, sum2 = 0;
        for (int i = 1; i < lags.length; i++) {
            double gap = lags[i] - lags[i - 1];
            sum += gap;
            sum2 += gap * gap;
        }
        int gaps = lags.length - 1;
        double mean = sum / gaps, spread = Math.sqrt(sum2 / gaps - mean * mean);
        assertTrue(spread > 0.6 * mean, "gaps too even: " + mean + " +- " + spread);
        double least = Double.MAX_VALUE, most = 0;
        for (long n = 0; n < 200; n++) {
            double gap = DepthTail.born(n + 1, RATE) - DepthTail.born(n, RATE);
            least = Math.min(least, gap);
            most = Math.max(most, gap);
        }
        assertTrue(least < 0.4 / RATE && most > 1.6 / RATE, "comes loose too evenly: " + least + " .. " + most);
    }

    @Test
    void fewerComeLooseWhileTheBodyIsStill() {
        int still = loose(straight(0), 60).size(), going = loose(straight(15), 60).size();
        assertTrue(going > 0.85 * RATE * DepthTail.LIFE && still < 0.45 * going, still + " still, " + going + " going");
    }

    @Test
    void byTheEndOfItsLifeABlockLiesFarUnderWhereItCameLoose() {
        double[] p = new double[12];
        for (long n = 400; n < 700; n++) {
            double born = DepthTail.born(n, RATE), end = born + DepthTail.LIFE - 0.01;
            if (!DepthTail.at(n, RATE, born, SCENE, DEEP, p)) {
                continue;
            }
            double from = p[1];
            DepthTail.at(n, RATE, end, SCENE, DEEP, p);
            // Less what its drift, the push out of the hide and the body's own rise and fall may lift it.
            assertTrue(from - p[1] > DEEP - 9, "block " + n + " sank only " + (from - p[1]));
        }
    }

    /** The owner: the tail goes round the player, never through them; and a block passing by moves on smoothly. */
    @Test
    void blocksGoRoundThePlayer() {
        java.util.Random r = new java.util.Random(3);
        for (int i = 0; i < 20000; i++) {
            double[] p = {r.nextGaussian() * 2, r.nextGaussian() * 2, r.nextGaussian() * 2};
            double d0 = Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
            DepthTail.aside(p, 0, 0, 0);
            double d = Math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
            assertTrue(d >= DepthTail.CLEAR - 1e-9, "a block " + d + " from the player's middle");
            assertTrue(d >= d0 - 1e-9 && (d0 < 2 * DepthTail.CLEAR || d == d0), "pushed in, or moved from afar");
        }
        // A block drifting half a block off the player's middle: no jump between two frames (one dead on the middle
        // whips over them faster, the price of never going through).
        double[] last = null;
        for (double x = -5; x <= 5; x += 0.01) {
            double[] p = {x, 0.5, 0};
            DepthTail.aside(p, 0, 0, 0);
            if (last != null) {
                double step = Math.sqrt(Math.pow(p[0] - last[0], 2) + Math.pow(p[1] - last[1], 2));
                assertTrue(step < 0.1, "a jump of " + step + " at x " + x);
            }
            last = p;
        }
    }
}
