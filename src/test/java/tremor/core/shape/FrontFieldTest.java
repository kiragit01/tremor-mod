package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import tremor.core.math.Vec3;

class FrontFieldTest {
    private static final double SPEED = 14;
    private static final long SEED = 0x5EEDL;

    /** A front starting at z = 216 and moving toward -z, as in the wasteland. */
    private static FrontField field(double age) {
        return new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN, Double.NaN, false, new Vec3(0, 64, 100), null, 72);
    }

    /** Where along z the front line is at that age. */
    private static double frontZ(double age) {
        return 216.5 - SPEED * age;
    }

    @Test
    void nothingBeforeTheStartNorFarAhead() {
        assertEquals(0, field(0).at(0, 64, 216.5));
        FrontField f = field(10);
        for (double x = -60; x <= 60; x += 3) {
            assertEquals(0, f.at(x, 64, frontZ(10) - 50), "far ahead at x " + x);
        }
    }

    @Test
    void crestHeightOnceGrown() {
        FrontField f = field(10);
        // Within the full width of the front; it fades out toward its ends.
        for (double x = -50; x <= 50; x += 2) {
            double h = f.at(x, 64, frontZ(10));
            assertTrue(h >= FrontField.CREST_MIN - 1e-9 && h <= FrontField.MAX + 1e-9, "crest " + h + " at x " + x);
        }
    }

    @Test
    void crestMovesAtTheSpeed() {
        for (double x = -30; x <= 30; x += 10) {
            double a = crestZ(field(10), x), b = crestZ(field(12), x);
            assertEquals(SPEED * 2, a - b, 0.3, "at x " + x);
        }
    }

    /** z of the highest point along x within the ridge (behind the swarm). */
    private static double crestZ(FrontField f, double x) {
        double best = -1, bestZ = Double.NaN;
        // Moving toward -z, how far z = 0 lies ahead of the line is the line's own z.
        double z0 = f.ahead(x, 0);
        for (double z = z0 - 3; z <= z0 + 15; z += 0.01) {
            double h = f.at(x, 64, z);
            if (h > best) {
                best = h;
                bestZ = z;
            }
        }
        return bestZ;
    }

    @Test
    void fadesAwayFromTheViewer() {
        Vec3 viewer = new Vec3(0.5, 64, frontZ(10) - 20);
        FrontField f = new FrontField(0.5, 216.5, 0, -1, SPEED * 10, SEED, 10, Double.NaN, Double.NaN, false, viewer, viewer, 84);
        assertEquals(field(10).at(0.5, 64, frontZ(10)), f.at(0.5, 64, frontZ(10)), 1e-9);
        assertEquals(0, f.at(84 - FrontField.FOLLOW + 1, 64, frontZ(10)));
        assertEquals(0, field(10).at(FrontField.HALF_WIDTH + FrontField.SIDE_RAGGED + 1, 64, frontZ(10)));
    }

    @Test
    void withinBoundsAndSmooth() {
        withinBoundsAndSmooth(null);
        withinBoundsAndSmooth(new Vec3(3, 64, 120));
    }

    private static void withinBoundsAndSmooth(Vec3 viewer) {
        for (double age = 0; age <= 20; age += 0.37) {
            FrontField f = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN, Double.NaN, false, new Vec3(0, 64, 100), viewer, 72);
            FrontField g = new FrontField(0.5, 216.5, 0, -1, SPEED * (age + 0.05), SEED, age + 0.05, Double.NaN, Double.NaN, false, new Vec3(0, 64, 100), viewer, 72);
            double fz = frontZ(age);
            for (double x = -50; x <= 50; x += 1.3) {
                for (double z = fz - 55; z <= fz + 45; z += 0.9) {
                    double h = f.at(x, 64, z);
                    assertTrue(h >= 0 && h <= f.maxHeight() + 1e-9, "bounds " + h + " max " + f.maxHeight());
                    assertTrue(Math.abs(f.at(x + 0.05, 64, z) - h) < 0.6, "step in x at " + x + "," + z);
                    assertTrue(Math.abs(f.at(x, 64, z + 0.05) - h) < 0.6, "step in z at " + x + "," + z);
                    // The face (10 blocks, up to 44 high, spires on it) passes at 14 blocks a second: up to ~4 a tick there.
                    assertTrue(Math.abs(g.at(x, 64, z) - h) < 6.0, "step in time at " + x + "," + z + " age " + age);
                }
            }
        }
    }

    /** A hole 116 blocks down the front's way, its pool round it; the player at {@code viewer}. */
    private static FrontField withPool(double travelled, Vec3 viewer) {
        return new FrontField(0.5, 216.5, 0, -1, travelled, SEED, travelled / SPEED, 0.5, 100.5, false, viewer, viewer, 200);
    }

    private static double edge(double angle) {
        return PoolEdge.outer(angle, PoolEdge.phase(SEED));
    }

    @Test
    void nothingInTheOil() {
        Vec3 viewer = new Vec3(0.5, 64, 130.5);
        for (double travelled = 0; travelled <= 300; travelled += 7) {
            FrontField f = withPool(travelled, viewer);
            for (double a = -Math.PI; a < Math.PI; a += 0.05) {
                for (double r = 0; r < edge(a) + FrontField.POOL_MARGIN; r += 1.5) {
                    assertEquals(0, f.at(0.5 + r * Math.cos(a), 64, 100.5 + r * Math.sin(a)), "r " + r + " a " + a);
                }
            }
        }
    }

    /** The ring's height at an angle round the hole, at its hills' line. */
    private static double ringAt(FrontField f, double a) {
        double r = edge(a) + FrontField.RING_BACK, best = 0;
        // The highest within a few degrees: the hills along the shore leave gaps between them.
        for (double da = -0.25; da <= 0.25; da += 0.01) {
            best = Math.max(best, f.at(0.5 + r * Math.cos(a + da), 64, 100.5 + r * Math.sin(a + da)));
        }
        return best;
    }

    @Test
    void theRingRisesInTheOrderTheFrontComesAndWatchesThePlayer() {
        // The near shore (+z, the way the wave comes from) rises before the far shore (-z).
        Vec3 viewer = new Vec3(0.5, 64, 120.5);
        FrontField midway = withPool(216 - 100 + 5, viewer);
        assertTrue(ringAt(midway, Math.PI / 2) > 3, "near shore " + ringAt(midway, Math.PI / 2));
        assertEquals(0, ringAt(midway, -Math.PI / 2), 1e-9);
        // Long after: all round, tallest on the player's side, and the ridge beyond the pool gone.
        FrontField after = withPool(216 - 100 + 160, viewer);
        double near = ringAt(after, Math.PI / 2), far = ringAt(after, -Math.PI / 2);
        assertTrue(far > 2 && near > 2 * far, "near " + near + " far " + far);
        assertEquals(0, after.at(0.5, 64, 100.5 - 60 - 40), 1e-9);
        assertEquals(0, after.at(90.5, 64, 100.5 - 60), 1e-9);
        // The player walks round to the other side: the ring turns with them.
        FrontField turned = withPool(216 - 100 + 160, new Vec3(0.5, 64, 80.5));
        assertTrue(ringAt(turned, -Math.PI / 2) > 2 * ringAt(turned, Math.PI / 2));
    }

    @Test
    void theRingIsSmoothAsThePlayerMoves() {
        for (double a = -Math.PI; a < Math.PI; a += 0.1) {
            Vec3 p = new Vec3(0.5 + 20 * Math.cos(a), 64, 100.5 + 20 * Math.sin(a));
            Vec3 q = new Vec3(0.5 + 20 * Math.cos(a + 0.01), 64, 100.5 + 20 * Math.sin(a + 0.01));
            FrontField f = withPool(400, p), g = withPool(400, q);
            for (double b = -Math.PI; b < Math.PI; b += 0.07) {
                double r = edge(b) + FrontField.RING_BACK;
                double x = 0.5 + r * Math.cos(b), z = 100.5 + r * Math.sin(b);
                assertTrue(Math.abs(f.at(x, 64, z) - g.at(x, 64, z)) < 0.5, "at " + b + " player at " + a);
            }
        }
    }

    /** The renderer leaves out whatever {@code mayRaise} rules out: none of it may be lifted into sight. */
    @Test
    void mayRaiseNeverRulesOutGroundInSight() {
        Vec3 viewer = new Vec3(0.5, 64, 130.5);
        java.util.SplittableRandom random = new java.util.SplittableRandom(3);
        int ruledOut = 0, kept = 0;
        for (double travelled = 0; travelled <= 300; travelled += 23) {
            // Straight down the axis with the pool, and a slanting one with the carpet.
            FrontField[] fields = {withPool(travelled, viewer), new FrontField(-80.5, 190.5, 0.6, -0.8, travelled, SEED,
                    travelled / SPEED, 0.5, 100.5, true, viewer, viewer, 200)};
            for (FrontField f : fields) {
                for (int k = 0; k < 400; k++) {
                    double minX = random.nextInt(-200, 200) + 0.5, minZ = random.nextInt(-100, 300) + 0.5;
                    double maxX = minX + 7, maxZ = minZ + 7;
                    if (f.mayRaise(minX, minZ, maxX, maxZ)) {
                        kept++;
                        continue;
                    }
                    ruledOut++;
                    for (double x = minX; x <= maxX; x += 0.5) {
                        for (double z = minZ; z <= maxZ; z += 0.5) {
                            assertTrue(f.at(x, 64, z) < BumpShape.RENDER_THRESHOLD, "lifted at " + x + "," + z);
                        }
                    }
                }
            }
        }
        assertTrue(ruledOut > 1000 && kept > 1000, "ruled out " + ruledOut + ", kept " + kept);
    }
}
