package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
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

    /** Where along z the front line is on its axis at that age. */
    private static double frontZ(double age) {
        return 216.5 - SPEED * age;
    }

    /** Where along z the front line is at {@code x}: beside the axis it stands further forward, and it wanders. */
    private static double lineZ(FrontField f, double age, double x) {
        return frontZ(age) - f.lead(x - 0.5);
    }

    @Test
    void nothingBeforeTheStartNorFarAhead() {
        assertEquals(0, field(0).at(0, 64, 216.5));
        FrontField f = field(10);
        for (double x = -60; x <= 60; x += 3) {
            assertEquals(0, f.at(x, 64, lineZ(f, 10, x) - 50), "far ahead at x " + x);
        }
    }

    @Test
    void crestHeightOnceGrown() {
        FrontField f = field(10);
        for (double x = -50; x <= 50; x += 2) {
            double h = f.at(x, 64, lineZ(f, 10, x));
            assertTrue(h >= FrontField.CREST_MIN - 1e-9 && h <= FrontField.MAX + 1e-9, "crest " + h + " at x " + x);
        }
    }

    /** On its axis the line is where the pace has brought it; beside the axis it also wanders, slowly. */
    @Test
    void crestMovesAtTheSpeed() {
        assertEquals(SPEED * 2, crestZ(field(10), 0.5) - crestZ(field(12), 0.5), 0.3);
        for (double age = 0; age <= 30; age += 1.7) {
            assertEquals(0, field(age).lead(0), 1e-9);
        }
        for (double x = -30; x <= 30; x += 10) {
            double a = crestZ(field(10), x), b = crestZ(field(12), x);
            assertEquals(SPEED * 2, a - b, 4, "at x " + x);
        }
    }

    /** It has no ends: its crest stands as far along it as one cares to look. */
    @Test
    void noEnds() {
        FrontField f = field(10);
        for (double x = -3000; x <= 3000; x += 37) {
            double h = f.at(x, 64, lineZ(f, 10, x));
            assertTrue(h >= FrontField.CREST_MIN - 1e-9, "crest " + h + " at x " + x);
        }
    }

    /** It bends forward round whoever is on its axis: one who runs off to a side runs into it. */
    @Test
    void bendsForwardAwayFromItsAxis() {
        for (double age = 0; age <= 30; age += 3.1) {
            FrontField f = field(age);
            for (double s = 60; s <= 600; s += 45) {
                for (double side : new double[]{-s, s}) {
                    // By its slope beyond the rounded middle, less all the wandering there can be.
                    double least = FrontField.BEND_SLOPE * (Math.hypot(s, FrontField.BEND_ROUND) - FrontField.BEND_ROUND)
                            - 2 * (FrontField.LOBE + FrontField.LOBE_SMALL + FrontField.HEAD_LEAN);
                    assertTrue(f.lead(side) >= least - 1e-9, "lead " + f.lead(side) + " at " + side);
                }
            }
            assertTrue(f.lead(150) > 40 && f.lead(-150) > 40, f.lead(150) + " " + f.lead(-150));
            // The same measure the pace takes of the player: beside the axis the line is that much nearer.
            assertEquals(f.ahead(0.5, 100) - f.lead(150), f.ahead(150.5, 100), 1e-9);
        }
    }

    /** Hills of unequal size run together, never a wall of equal ones: along any stretch the crest goes high and low. */
    @Test
    void theCrestIsRagged() {
        FrontField f = field(10);
        for (double from = -1200; from < 1200; from += 300) {
            double low = Double.MAX_VALUE, high = 0;
            for (double x = from; x < from + 300; x += 1) {
                double h = f.at(x, 64, lineZ(f, 10, x));
                low = Math.min(low, h);
                high = Math.max(high, h);
            }
            assertTrue(high - low > 18, "from " + from + ": " + low + " to " + high);
        }
    }

    /**
     * The server asks about one point, the client about a region round the player (tables): the ground is the same
     * to both, and whatever the region.
     */
    @Test
    void theSameFromWhereverItIsAsked() {
        for (double age = 1; age <= 20; age += 4.3) {
            FrontField all = field(age);
            Vec3 near = new Vec3(40.5, 64, frontZ(age) - 30), far = new Vec3(-55.5, 64, frontZ(age) - 80);
            FrontField a = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN, Double.NaN, false, near, near, 200);
            FrontField b = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN, Double.NaN, false, far, far, 200);
            for (double x = -90; x <= 90; x += 3.7) {
                for (double z = frontZ(age) - 70; z <= frontZ(age) + 40; z += 2.3) {
                    // Within the full view of each (156 blocks; it fades out beyond).
                    if (Math.hypot(x - near.x(), z - near.z()) < 150) {
                        assertEquals(all.at(x, 64, z), a.at(x, 64, z), 1e-9, "at " + x + "," + z);
                    }
                    if (Math.hypot(x - far.x(), z - far.z()) < 150) {
                        assertEquals(all.at(x, 64, z), b.at(x, 64, z), 1e-9, "at " + x + "," + z);
                    }
                }
            }
            assertEquals(all.lead(77.7), a.lead(77.7), 1e-9);
            assertEquals(all.lead(-433.3), b.lead(-433.3), 1e-9);
        }
    }

    /**
     * The pace keeps the wave a breath behind a runner by where its ground comes up to catch them: no hill of the
     * swarm may put that further ahead of the crest than the swarm's middling hill does at its furthest.
     */
    @Test
    void theSwarmNeverCatchesFurtherAheadThanItsMiddlingHill() {
        double furthest = FrontField.SWARM_FAR + FrontField.BUMP_WIDTH * Math.sqrt(Math.log(FrontField.BUMP_HIGH / 1.5));
        for (double age = 3; age <= 40; age += 0.9) {
            FrontField f = field(age);
            for (double x = -400; x <= 400; x += 1.5) {
                double line = lineZ(f, age, x);
                for (double d = FrontField.REACH_AHEAD; d > furthest + 0.05; d -= 0.5) {
                    assertTrue(f.at(x, 64, line - d) < 1.5, "knee high " + d + " ahead at x " + x + " age " + age);
                }
            }
        }
    }

    /**
     * Where the ground does not catch yet it keeps low (the owner ran inside chaos blocks to the waist that caught
     * nobody): a block and a half beyond the furthest the swarm catches, nothing stands higher than the carpet lies.
     */
    @Test
    void underTheCatchingHeightTheGroundKeepsLow() {
        assertEquals(1.5, FrontField.low(1.5), 1e-12);
        assertEquals(7, FrontField.low(7), 1e-12);
        assertTrue(FrontField.low(1.49) > 1.45 && FrontField.low(1.0) < 0.45 && FrontField.low(0.7) < 0.16);
        double furthest = FrontField.SWARM_FAR + FrontField.BUMP_WIDTH * Math.sqrt(Math.log(FrontField.BUMP_HIGH / 1.5));
        for (double age = 3; age <= 40; age += 0.9) {
            FrontField f = field(age);
            for (double x = -400; x <= 400; x += 1.5) {
                double line = lineZ(f, age, x);
                for (double d = FrontField.REACH_AHEAD; d > furthest + 1.5; d -= 0.5) {
                    assertTrue(f.at(x, 64, line - d) < FrontField.CARPET_HIGH + 0.05,
                            "over the carpet " + d + " ahead at x " + x + " age " + age);
                }
            }
        }
    }

    @Test
    void roundTheRunnerOnlyTheCarpetUntilTheGroundClosesOverThem() {
        int held = 0, letGo = 0;
        for (double age = 6; age <= 30; age += 4.7) {
            FrontField probe = field(age);
            for (double x = -60; x <= 60; x += 9.7) {
                double line = lineZ(probe, age, x);
                for (double d = 12; d <= 32; d += 0.7) {
                    // Moving toward -z, a runner d blocks ahead of the line stands at z = line - d.
                    Vec3 runner = new Vec3(x, 64, line - d);
                    FrontField bare = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN, Double.NaN,
                            true, runner, runner, 72);
                    FrontField f = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN, Double.NaN,
                            true, runner, runner, 72, true);
                    FrontField server = new FrontField(0.5, 216.5, 0, -1, SPEED * age, SEED, age, Double.NaN,
                            Double.NaN, false, runner, runner, 72);
                    double under = server.at(runner.x(), 64, runner.z());
                    for (double r = 0; r <= 8; r += 0.5) {
                        for (int k = 0; k < 12; k++) {
                            double px = runner.x() + r * Math.cos(k * Math.PI / 6), pz = runner.z() + r * Math.sin(k * Math.PI / 6);
                            double b = bare.at(px, 64, pz), h = f.at(px, 64, pz);
                            assertTrue(h <= b + 1e-9, "only ever held down");
                            if (under < FrontField.CLEAR_FROM && r <= FrontField.CLEAR_NEAR) {
                                assertTrue(h <= FrontField.CARPET_HIGH + 1e-9, "over the carpet by the runner: " + h);
                                held += b > 1 ? 1 : 0;
                            }
                            if (under >= FrontField.CLEAR_UNTIL || r >= FrontField.CLEAR_NEAR + FrontField.CLEAR_RISE) {
                                assertEquals(b, h, 1e-9, "the ground as it is once it closes, and away from the runner");
                                letGo += under >= FrontField.CLEAR_UNTIL && b > 1 ? 1 : 0;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(held > 100 && letGo > 100, "the wave came by the runner: " + held + " held, " + letGo + " let go");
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
                    // The face (10 blocks, up to 57 high, spires on it) passes at 14 blocks a second: up to ~5 a tick there.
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

    /**
     * Two scenes at once (two runs, or a LAN world's server and its client) take turns asking for their shores: each
     * is worked out once and kept, not thrown away at every turn.
     */
    @Test
    void eachScenesShoreIsKeptWhileAnotherIsAskedAbout() {
        Vec3 viewer = new Vec3(0.5, 64, 130.5);
        FrontField.Shore mine = withPool(116, viewer).shore();
        FrontField other = new FrontField(0.5, 216.5, 0, -1, 116, SEED + 1, 116 / SPEED, 0.5, 100.5, false, viewer,
                viewer, 200);
        assertNotSame(mine, other.shore(), "another scene's shore");
        assertSame(mine, withPool(200, viewer).shore(), "worked out again after the other scene's turn");
        assertSame(other.shore(), other.shore(), "asked twice in one frame");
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

    /** The ring's height at an angle round the hole: the highest ground on the way out from the oil's edge there. */
    private static double ringAt(FrontField f, double a) {
        return f.at(0.5 + ringR(f, a) * Math.cos(a), 64, 100.5 + ringR(f, a) * Math.sin(a));
    }

    /** How far from the hole the ring stands highest at an angle round it: its line wanders in and out. */
    private static double ringR(FrontField f, double a) {
        double best = -1, at = 0;
        for (double r = edge(a); r <= edge(a) + 16; r += 0.25) {
            double h = f.at(0.5 + r * Math.cos(a), 64, 100.5 + r * Math.sin(a));
            if (h > best) {
                best = h;
                at = r;
            }
        }
        return at;
    }

    /**
     * The ring is the border once it has closed (the owner, 2026-11-17): closed only after the front has gone past the
     * pool, and a point beyond its crest is told from one inside it all round.
     */
    @Test
    void theRingClosesOnceTheFrontHasPassedAndTellsWhoIsOutside() {
        Vec3 viewer = new Vec3(0.5, 64, 130.5);
        assertFalse(withPool(116, viewer).ringClosed(), "closed as the front reaches the hole");
        FrontField closed = withPool(400, viewer);
        assertTrue(closed.ringClosed(), "not closed long after");
        for (double a = -Math.PI; a < Math.PI; a += 0.1) {
            double r = ringR(closed, a);
            assertTrue(closed.beyondRing(0.5 + (r - 1) * Math.cos(a), 100.5 + (r - 1) * Math.sin(a)) < 0, "inside at " + a);
            assertTrue(closed.beyondRing(0.5 + (r + 1) * Math.cos(a), 100.5 + (r + 1) * Math.sin(a)) > 0, "outside at " + a);
            assertTrue(closed.beyondRing(0.5 + edge(a) / 2 * Math.cos(a), 100.5 + edge(a) / 2 * Math.sin(a)) < 0, "oil at " + a);
        }
    }

    @Test
    void theRingRisesInTheOrderTheFrontComesAndWatchesThePlayer() {
        // The near shore (+z, the way the wave comes from) rises before the far shore (-z).
        Vec3 viewer = new Vec3(0.5, 64, 120.5);
        FrontField midway = withPool(216 - 100 + 5, viewer);
        assertTrue(ringAt(midway, Math.PI / 2) > 3, "near shore " + ringAt(midway, Math.PI / 2));
        assertEquals(0, ringAt(midway, -Math.PI / 2), 1e-3);
        // Long after: all round, and the ridge beyond the pool gone.
        FrontField after = withPool(216 - 100 + 160, viewer);
        double near = ringAt(after, Math.PI / 2), far = ringAt(after, -Math.PI / 2);
        assertTrue(far > 1.5 && near > 3, "near " + near + " far " + far);
        assertEquals(0, after.at(0.5, 64, 100.5 - 60 - 40), 1e-9);
        assertEquals(0, after.at(90.5, 64, 100.5 - 60), 1e-9);
        // It stands tallest on the player's side: the player walks round to the other side, and the ring turns with them.
        FrontField turned = withPool(216 - 100 + 160, new Vec3(0.5, 64, 80.5));
        assertTrue(ringAt(turned, -Math.PI / 2) > 2 * far, ringAt(turned, -Math.PI / 2) + " over " + far);
        assertTrue(near > 2 * ringAt(turned, Math.PI / 2), near + " over " + ringAt(turned, Math.PI / 2));
    }

    /** No two hills of the ring alike: their heights, the gaps between them and how far they stand from the oil differ. */
    @Test
    void theRingIsRagged() {
        // Seen from over the hole the ring watches no side: only its own hills make it differ.
        FrontField f = withPool(216 - 100 + 300, new Vec3(0.5, 64, 100.5));
        java.util.List<Double> peaks = new java.util.ArrayList<>(), gaps = new java.util.ArrayList<>();
        double step = 0.005, last = Double.NaN, nearest = Double.MAX_VALUE, furthest = 0;
        for (double a = -Math.PI; a < Math.PI; a += step) {
            double h = ringAt(f, a), out = ringR(f, a) - edge(a);
            nearest = Math.min(nearest, out);
            furthest = Math.max(furthest, out);
            // A hill: higher than the ring a little way to either side, and well over the low ridge between hills.
            if (h > 4 && h >= ringAt(f, a - step) && h > ringAt(f, a + step) && h > ringAt(f, a - 0.06) + 0.3
                    && h > ringAt(f, a + 0.06) + 0.3) {
                peaks.add(h);
                if (!Double.isNaN(last)) {
                    gaps.add(a - last);
                }
                last = a;
            }
        }
        assertTrue(peaks.size() >= 10, "hills " + peaks.size());
        assertTrue(java.util.Collections.max(peaks) > 1.8 * java.util.Collections.min(peaks), "heights " + peaks);
        assertTrue(java.util.Collections.max(gaps) > 2.5 * java.util.Collections.min(gaps), "gaps " + gaps);
        assertTrue(furthest - nearest > 4, "from the oil " + nearest + " to " + furthest);
    }

    /** Wherever the player comes to the shore the ring stands in the way: no gap between its hills to walk out through. */
    @Test
    void theRingLeavesNoWayOut() {
        for (double a = -Math.PI; a < Math.PI; a += 0.013) {
            Vec3 player = new Vec3(0.5 + (edge(a) - 2) * Math.cos(a), 64, 100.5 + (edge(a) - 2) * Math.sin(a));
            FrontField f = withPool(216 - 100 + 300, player);
            // (A knee high catches: 1.5.)
            assertTrue(ringAt(f, a) > 2, "at " + a + ": " + ringAt(f, a));
        }
    }

    @Test
    void theRingIsSmoothAsThePlayerMoves() {
        for (double a = -Math.PI; a < Math.PI; a += 0.1) {
            Vec3 p = new Vec3(0.5 + 20 * Math.cos(a), 64, 100.5 + 20 * Math.sin(a));
            Vec3 q = new Vec3(0.5 + 20 * Math.cos(a + 0.01), 64, 100.5 + 20 * Math.sin(a + 0.01));
            FrontField f = withPool(400, p), g = withPool(400, q);
            for (double b = -Math.PI; b < Math.PI; b += 0.07) {
                double r = edge(b) + FrontField.RING_BACK + 3;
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
