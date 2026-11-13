package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.Test;
import tremor.core.math.Vec3;

class BumpShapeTest {
    private static final BumpParams DEFAULTS = BumpParams.defaults();
    /** Floor bump at an arbitrary position, moving along +x. */
    private static final BumpFrame FLOOR = BumpFrame.of(new Vec3(10.25, 64, -7.5), Vec3.UNIT_Y, Vec3.UNIT_X);

    private static double h(BumpParams params, BumpFrame frame, Vec3 p) {
        return BumpShape.height(params, frame, p.x(), p.y(), p.z());
    }

    /** World point at local coordinates (a along forward, b along side, s along normal). */
    private static Vec3 local(BumpFrame frame, double a, double b, double s) {
        return frame.center().add(frame.forward().scale(a)).add(frame.side().scale(b)).add(frame.normal().scale(s));
    }

    private static double expectedAtCenter(BumpParams p) {
        double lag = p.trailLag() / p.trailSigma();
        return p.amplitude() * (1 - p.trailDepth() * Math.exp(-lag * lag));
    }

    private static BumpFrame[] frames() {
        return new BumpFrame[]{
                FLOOR,
                BumpFrame.of(new Vec3(0.5, 30, 0.5), Vec3.UNIT_Y.negate(), new Vec3(0, 0, 1)),     // ceiling
                BumpFrame.of(new Vec3(-3, 12, 8), Vec3.UNIT_X, new Vec3(0, 1, 1)),                // wall facing +x
                BumpFrame.of(new Vec3(100, -20, 3), new Vec3(1, 1, 0), new Vec3(0.3, -0.2, 1)),  // 45° slope
                BumpFrame.of(new Vec3(5, 5, 5), new Vec3(-0.2, 0.3, -1), Vec3.ZERO),             // degenerate velocity
        };
    }

    @Test
    void valueAtCenter() {
        for (BumpFrame frame : frames()) {
            Vec3 c = frame.center();
            assertEquals(expectedAtCenter(DEFAULTS), h(DEFAULTS, frame, c), 1e-12);
        }
        BumpParams noTrail = new BumpParams(1.7, 1, 2, 3, 4, 5, 0, 0);
        assertEquals(1.7, h(noTrail, FLOOR, FLOOR.center()), 1e-12);
        BumpParams custom = new BumpParams(-3, 1, 2, 3, 1.5, 2.5, 0.4, 0);
        assertEquals(expectedAtCenter(custom), h(custom, FLOOR, FLOOR.center()), 1e-12);
    }

    @Test
    void symmetricAcrossTheDirectionOfMotion() {
        for (BumpFrame frame : frames()) {
            for (double a = -12; a <= 12; a += 0.75) {
                for (double b = 0.1; b <= 8; b += 0.65) {
                    double left = h(DEFAULTS, frame, local(frame, a, b, 0));
                    double right = h(DEFAULTS, frame, local(frame, a, -b, 0));
                    assertEquals(left, right, 1e-12, "a=" + a + " b=" + b);
                }
            }
        }
    }

    @Test
    void nearItsPlaneTheHeightIsAsOnItAndFartherOffItFades() {
        // A step up or down rises as the ground under it; the floor before a wall a tremor is on does not (the user).
        for (BumpFrame frame : frames()) {
            for (double a = -8; a <= 8; a += 1.3) {
                for (double b = -5; b <= 5; b += 1.1) {
                    double onPlane = h(DEFAULTS, frame, local(frame, a, b, 0));
                    for (double s : new double[]{-BumpShape.PLANE, -BumpShape.PLANE / 2, BumpShape.PLANE / 2, BumpShape.PLANE}) {
                        assertEquals(onPlane, h(DEFAULTS, frame, local(frame, a, b, s)), 1e-12);
                    }
                    double two = h(DEFAULTS, frame, local(frame, a, b, 2)), three = h(DEFAULTS, frame, local(frame, a, b, -3));
                    assertTrue(Math.abs(two) <= Math.abs(onPlane) + 1e-12 && Math.abs(three) <= Math.abs(two) + 1e-12,
                            "fades off the plane at a=" + a + " b=" + b);
                    assertEquals(0, h(DEFAULTS, frame, local(frame, a, b, 10)), 1e-6);
                    // Faded out by the band it is taken within: a wall by it ends soft, not cut off (the user).
                    assertTrue(Math.abs(h(DEFAULTS, frame, local(frame, a, b, BumpShape.BAND))) < BumpShape.RENDER_THRESHOLD);
                }
            }
        }
    }

    @Test
    void frontFallsOffFasterThanBack() {
        BumpParams p = new BumpParams(2, 1.6, 2.6, 2.2, 4, 3, 0, 0); // no trail: compare the main bump alone
        for (double a = 0.5; a <= 6; a += 0.5) {
            double front = h(p, FLOOR, local(FLOOR, a, 0, 0));
            double back = h(p, FLOOR, local(FLOOR, -a, 0, 0));
            assertTrue(front < back, "a=" + a + ": front " + front + " back " + back);
        }
        // Also with the default trail, just behind the peak.
        assertTrue(h(DEFAULTS, FLOOR, local(FLOOR, 1.5, 0, 0)) < h(DEFAULTS, FLOOR, local(FLOOR, -1.5, 0, 0)));
    }

    @Test
    void peakIsAtCenterAndMonotoneOnBothSides() {
        BumpParams p = new BumpParams(2, 1.6, 2.6, 2.2, 4, 3, 0, 0);
        double prev = h(p, FLOOR, FLOOR.center());
        for (double a = 0.25; a <= 6; a += 0.25) {
            double v = h(p, FLOOR, local(FLOOR, a, 0, 0));
            assertTrue(v < prev);
            prev = v;
        }
    }

    @Test
    void theTrailPullsTheBackDownButItFadesAsGentlyAsTheSides() {
        double lag = DEFAULTS.trailLag();
        double atTrail = h(DEFAULTS, FLOOR, local(FLOOR, -lag, 0, 0));
        // Main bump there: A·exp(-(L/σback)²) ≈ 0.19, pulled down by the trail's k = 0.3.
        double expected = DEFAULTS.amplitude() * Math.exp(-Math.pow(lag / DEFAULTS.sigmaBack(), 2))
                * (1 - DEFAULTS.trailDepth());
        assertEquals(expected, atTrail, 1e-12);
        // Never below 0, and from where it is a block high down to nothing it falls no faster than at the side (the
        // user: the sides ended soft, the back in a cliff where the dip crossed the bump).
        double steepestBack = steepest(a -> h(DEFAULTS, FLOOR, local(FLOOR, -a, 0, 0)));
        double steepestSide = steepest(b -> h(DEFAULTS, FLOOR, local(FLOOR, 0, b, 0)));
        assertTrue(steepestBack <= steepestSide * 1.1, "back " + steepestBack + ", side " + steepestSide);
        for (double a = -15; a <= 12; a += 0.25) {
            assertTrue(h(DEFAULTS, FLOOR, local(FLOOR, a, 0, 0)) >= 0, "a=" + a);
        }
    }

    /** The steepest fall per block of {@code height} outward, where it is between a block and the render threshold. */
    private static double steepest(java.util.function.DoubleUnaryOperator height) {
        double worst = 0;
        for (double x = 0; x < 15; x += 0.05) {
            double v = height.applyAsDouble(x), next = height.applyAsDouble(x + 0.05);
            if (v <= 1 && v >= BumpShape.RENDER_THRESHOLD) {
                worst = Math.max(worst, (v - next) / 0.05);
            }
        }
        return worst;
    }

    @Test
    void negligibleBeyondInfluenceRadius() {
        BumpParams[] paramSets = {
                DEFAULTS,
                DEFAULTS.scaled(0.5),
                DEFAULTS.scaled(1.7),
                new BumpParams(3, 1, 4, 2, 2, 2, 0.4, 0),
                new BumpParams(-2, 2, 2, 2, 6, 1, 0.2, 0),
                new BumpParams(1.5, 1.2, 1.2, 3, 3, 2, 0, 0),
        };
        for (BumpParams p : paramSets) {
            double r = p.influenceRadius();
            for (BumpFrame frame : frames()) {
                for (int i = 0; i < 360; i += 5) {
                    double angle = Math.toRadians(i);
                    for (double dist : new double[]{r, r * 1.01, r * 1.5, r * 3}) {
                        double a = dist * Math.cos(angle), b = dist * Math.sin(angle);
                        double v = h(p, frame, local(frame, a, b, 0.7));
                        assertTrue(Math.abs(v) < 1e-3 * Math.abs(p.amplitude()),
                                p + " at a=" + a + " b=" + b + ": " + v);
                    }
                }
            }
        }
    }

    @Test
    void zeroJitterGivesDeterministicHeight() {
        BumpParams p = new BumpParams(2, 1.6, 2.6, 2.2, 4, 3, 0.3, 0);
        Random random = new Random(11);
        for (int i = 0; i < 2000; i++) {
            double x = FLOOR.center().x() + random.nextGaussian() * 5;
            double y = FLOOR.center().y() + random.nextGaussian() * 2;
            double z = FLOOR.center().z() + random.nextGaussian() * 5;
            double t = random.nextDouble() * 1000;
            assertEquals(BumpShape.height(p, FLOOR, x, y, z), BumpShape.height(p, FLOOR, x, y, z, t));
        }
    }

    @Test
    void jitterIsBoundedAndAnimated() {
        BumpParams p = DEFAULTS.withAmplitude(-2.5);
        double bound = p.jitter() * Math.abs(p.amplitude());
        Random random = new Random(12);
        double maxDiff = 0;
        boolean changesOverTime = false;
        for (int i = 0; i < 20_000; i++) {
            double x = FLOOR.center().x() + random.nextGaussian() * 6;
            double y = FLOOR.center().y() + random.nextGaussian() * 3;
            double z = FLOOR.center().z() + random.nextGaussian() * 6;
            double t = random.nextDouble() * 600;
            double base = BumpShape.height(p, FLOOR, x, y, z);
            double diff = BumpShape.height(p, FLOOR, x, y, z, t) - base;
            assertTrue(Math.abs(diff) <= bound, "jitter " + diff + " exceeds " + bound);
            maxDiff = Math.max(maxDiff, Math.abs(diff));
            if (Math.abs(BumpShape.height(p, FLOOR, x, y, z, t + 0.3) - base - diff) > 1e-6) {
                changesOverTime = true;
            }
        }
        assertTrue(maxDiff > 0.3 * bound, "jitter should be visible, max " + maxDiff);
        assertTrue(changesOverTime, "jitter should move with time");
    }

    @Test
    void jitterFadesOutWithTheBump() {
        double r = DEFAULTS.influenceRadius();
        for (double angle = 0; angle < 2 * Math.PI; angle += 0.1) {
            double x = FLOOR.center().x() + Math.cos(angle) * r;
            double z = FLOOR.center().z() + Math.sin(angle) * r;
            for (double t = 0; t < 30; t += 0.7) {
                double diff = BumpShape.height(DEFAULTS, FLOOR, x, FLOOR.center().y(), z, t)
                        - BumpShape.height(DEFAULTS, FLOOR, x, FLOOR.center().y(), z);
                assertTrue(Math.abs(diff) < 1e-3 * DEFAULTS.amplitude(), "jitter at the rim: " + diff);
            }
        }
    }

    @Test
    void wallAndCeilingFramesBehaveLikeTheFloor() {
        // The shape only depends on local coordinates, so every orientation gives the same profile.
        for (BumpFrame frame : frames()) {
            for (double a = -10; a <= 6; a += 0.8) {
                for (double b = -6; b <= 6; b += 0.9) {
                    double expected = h(DEFAULTS, FLOOR, local(FLOOR, a, b, 0));
                    assertEquals(expected, h(DEFAULTS, frame, local(frame, a, b, 0.3)), 1e-12,
                            frame + " a=" + a + " b=" + b);
                }
            }
        }
        // Ceiling bump moving along +z: a point below the ceiling centre and ahead of it is in front.
        BumpFrame ceiling = BumpFrame.of(new Vec3(0.5, 30, 0.5), Vec3.UNIT_Y.negate(), new Vec3(0, 0, 1));
        assertTrue(BumpShape.height(DEFAULTS, ceiling, 0.5, 29.5, 2.5) < BumpShape.height(DEFAULTS, ceiling, 0.5, 29.5, -1.5));
        // Wall facing +x: near it the height does not depend on x (the normal axis).
        BumpFrame wall = BumpFrame.of(new Vec3(-3, 12, 8), Vec3.UNIT_X, new Vec3(0, 1, 0));
        assertEquals(BumpShape.height(DEFAULTS, wall, -3, 13, 9), BumpShape.height(DEFAULTS, wall, -3 + BumpShape.PLANE, 13, 9),
                1e-12);
        assertTrue(BumpShape.height(DEFAULTS, wall, -3, 13, 9) > BumpShape.RENDER_THRESHOLD);
    }

    /** A hill of great mass: as wide and as high as sixteen tremors joined, wholly torn. */
    private static final BumpParams TORN = tremor.core.behavior.Mass.shape(DEFAULTS, 16);

    @Test
    void aTornHillIsCutDownNeverRaisedAndKeepsToItsReach() {
        assertEquals(1, TORN.ragged(), 0);
        BumpParams bell = TORN.withRagged(0);
        double top = Math.abs(TORN.amplitude()), reach = BumpShape.warpReach(TORN);
        assertTrue(reach > 2, "its outline is pulled out by blocks, not by pixels: " + reach);
        Random random = new Random(31);
        for (int i = 0; i < 20_000; i++) {
            double a = random.nextGaussian() * 9, b = random.nextGaussian() * 9;
            Vec3 p = local(FLOOR, a, b, 0);
            double v = h(TORN, FLOOR, p);
            assertTrue(v >= 0 && v <= top + 1e-9, "at a=" + a + " b=" + b + ": " + v);
            if (i % 20 == 0) {
                // No higher than the smooth bell somewhere within its warp of the point.
                assertTrue(v <= mostWithin(bell, a, b, reach) + 1e-9, "at a=" + a + " b=" + b + ": " + v);
            }
        }
        double r = TORN.influenceRadius();
        for (int i = 0; i < 360; i += 3) {
            double angle = Math.toRadians(i);
            double v = h(TORN, FLOOR, local(FLOOR, r * Math.cos(angle), r * Math.sin(angle), 0));
            assertTrue(v < BumpShape.RENDER_THRESHOLD, "beyond its reach at " + i + " degrees: " + v);
        }
    }

    /** The most the smooth bell gives anywhere within {@code reach} of the point (a, b), looked for on a fine grid. */
    private static double mostWithin(BumpParams bell, double a, double b, double reach) {

        double most = 0;
        for (int i = 0; i < 72; i++) {
            double angle = Math.toRadians(i * 5);
            for (double step = 0; step <= 1.0001; step += 0.125) {
                most = Math.max(most, h(bell, FLOOR, local(FLOOR, a + reach * step * Math.cos(angle),
                        b + reach * step * Math.sin(angle), 0)));
            }
        }
        return most * 1.02; // the grid's own slack
    }

    @Test
    void aTornHillIsUneven() {
        BumpParams bell = TORN.withRagged(0);
        // Round the middle at half its width the smooth bell is nearly level; the torn one is all heights.
        double low = Double.MAX_VALUE, high = 0, bellLow = Double.MAX_VALUE, bellHigh = 0;
        for (int i = 0; i < 360; i++) {
            Vec3 p = local(FLOOR, 0.5 * TORN.sigmaSide() * Math.cos(Math.toRadians(i)),
                    0.5 * TORN.sigmaSide() * Math.sin(Math.toRadians(i)), 0);
            double v = h(TORN, FLOOR, p), w = h(bell, FLOOR, p);
            low = Math.min(low, v);
            high = Math.max(high, v);
            bellLow = Math.min(bellLow, w);
            bellHigh = Math.max(bellHigh, w);
        }
        assertTrue(bellHigh - bellLow < 0.25 * bellHigh, "the bell is even: " + bellLow + ".." + bellHigh);
        assertTrue(high - low > 0.4 * bellHigh, "the torn hill is not: " + low + ".." + high);
        // Neighbouring blocks seldom end level: a staircase of even treads is what read as a pyramid.
        int uneven = 0, pairs = 0;
        Vec3 c = FLOOR.center();
        for (int x = -6; x < 6; x++) {
            for (int z = -6; z < 6; z++) {
                double here = BumpShape.height(TORN, FLOOR, Math.floor(c.x()) + x + 0.5, c.y(), Math.floor(c.z()) + z + 0.5);
                double next = BumpShape.height(TORN, FLOOR, Math.floor(c.x()) + x + 1.5, c.y(), Math.floor(c.z()) + z + 0.5);
                pairs++;
                if (Math.abs(here - next) > 0.25) {
                    uneven++;
                }
            }
        }
        assertTrue(uneven > 0.6 * pairs, uneven + " of " + pairs + " neighbours a quarter of a block apart or more");
    }

    @Test
    void aTornHillHeavesWithoutASeamAtTheClocksWrap() {
        Random random = new Random(32);
        boolean heaves = false;
        for (int i = 0; i < 2000; i++) {
            Vec3 p = local(FLOOR, random.nextGaussian() * 5, random.nextGaussian() * 5, 0);
            double t = random.nextDouble() * BumpShape.JITTER_PERIOD_SECONDS;
            double now = BumpShape.height(TORN, FLOOR, p.x(), p.y(), p.z(), t);
            assertEquals(now, BumpShape.height(TORN, FLOOR, p.x(), p.y(), p.z(), t + BumpShape.JITTER_PERIOD_SECONDS),
                    1e-6);
            double soon = BumpShape.height(TORN, FLOOR, p.x(), p.y(), p.z(), t + 0.05);
            assertTrue(Math.abs(soon - now) < 0.3, "a tick moves a block by less than a pop: " + (soon - now));
            heaves |= Math.abs(BumpShape.height(TORN, FLOOR, p.x(), p.y(), p.z(), t + 4) - now) > 0.5;
        }
        assertTrue(heaves, "it changes while it stands");
    }

    /** A copy starts from its block ({@link BumpShape#shown}): no height at the threshold, the field's from EMERGE. */
    @Test
    void aCopyStartsFromItsBlock() {

        assertEquals(0, BumpShape.shown(0), 0);
        assertEquals(0, BumpShape.shown(BumpShape.RENDER_THRESHOLD), 0);
        assertEquals(BumpShape.EMERGE, BumpShape.shown(BumpShape.EMERGE), 1e-12);
        assertEquals(1.7, BumpShape.shown(1.7), 0);
        double before = 0;
        for (double h = BumpShape.RENDER_THRESHOLD; h <= 0.5; h += 0.001) {
            double shown = BumpShape.shown(h);
            assertTrue(shown >= before && shown <= h + 1e-12, "it only rises, and never over its field: " + h);
            assertTrue(shown - before <= 0.002, "without a step at " + h);
            before = shown;
        }
    }
}
