package tremor.core.behavior;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RitualRulesTest {
    @Test
    void aFewShardsBringAsManyTremorsUpToFour() {
        assertEquals(1, RitualRules.frenzyTremors(1));
        assertEquals(2, RitualRules.frenzyTremors(2));
        assertEquals(3, RitualRules.frenzyTremors(3));
        assertEquals(4, RitualRules.frenzyTremors(4));
        for (int shards = 5; shards < RitualRules.CALL_SHARDS; shards++) {
            assertEquals(4, RitualRules.frenzyTremors(shards), "the cap, " + shards + " shards");
        }
    }

    @Test
    void tooManyShardsTearTheGround() {
        assertEquals(0, RitualRules.riftLength(RitualRules.CALL_SHARDS), "a batch of 8: it holds");
        assertEquals(0, RitualRules.riftLength(15));
        assertEquals(20, RitualRules.riftLength(16));
        assertEquals(44, RitualRules.riftLength(24), "longer with every shard over 16");
        assertEquals(60, RitualRules.riftLength(30), "at most");
        assertEquals(60, RitualRules.riftLength(640));
    }

    @Test
    void shardsCountOnlyNear() {
        List<RitualRules.Take> takes = List.of(
                new RitualRules.Take(0, 0, 3),
                new RitualRules.Take(1, 1, 2),
                new RitualRules.Take(10, 0, 5), // too far
                new RitualRules.Take(-2, 1, 4));
        assertEquals(9, RitualRules.gathered(takes, 0, 0));
        assertEquals(5, RitualRules.gathered(takes, 10, 0));
    }

    @Test
    void theMultitudeIsRaggedAndOnEverySide() {
        Set<Integer> sizes = new HashSet<>();
        for (long seed = 0; seed < 200; seed++) {
            List<RitualRules.Riser> risers = RitualRules.multitude(new Random(seed));
            sizes.add(risers.size());
            assertTrue(risers.size() >= RitualRules.FEWEST && risers.size() <= RitualRules.FEWEST + RitualRules.MORE);
            boolean[] quarter = new boolean[4];
            double mean = 0;
            for (RitualRules.Riser r : risers) {
                assertTrue(r.distance() >= RitualRules.NEAREST && r.distance() <= RitualRules.FARTHEST);
                assertTrue(r.delay() >= 0 && r.delay() <= RitualRules.RISE_SPREAD);
                double a = ((r.angle() % (2 * Math.PI)) + 2 * Math.PI) % (2 * Math.PI);
                quarter[(int) (a / (Math.PI / 2)) % 4] = true;
                mean += r.distance();
            }
            for (boolean q : quarter) {
                assertTrue(q, "a quarter round the player with none, seed " + seed);
            }
            assertTrue(mean / risers.size() > RitualRules.NEAREST);
        }
        assertTrue(sizes.size() > 3, "the number should vary");
    }

    @Test
    void eachComesStraightInAndNeverBackOut() {
        assertArrayEquals(new double[]{30, 0}, RitualRules.onRing(50, 0, 0, 0, 30), 1e-9);
        assertArrayEquals(new double[]{10, 0}, RitualRules.onRing(10, 0, 0, 0, 30), 1e-9); // never back out
        assertArrayEquals(new double[]{7, 3 - 14}, RitualRules.onRing(7, -40, 7, 3, 14), 1e-9);
    }

    @Test
    void circlingKeepsItsDistanceFromThePlayer() {
        double[] to = RitualRules.circle(14, 0, 0, 0, 14, Math.PI / 2);
        assertArrayEquals(new double[]{0, 14}, to, 1e-9);
        for (double turn = -3; turn <= 3; turn += 0.37) {
            double[] at = RitualRules.circle(5 + 20, -2, 5, -2, 14, turn);
            assertEquals(14, Math.hypot(at[0] - 5, at[1] + 2), 1e-9);
        }
    }

    @Test
    void theyGatherInFrontOfThePlayerGoingRoundThem() {
        // The game's yaw: 0 looks toward +z, 90 toward -x.
        assertArrayEquals(new double[]{0, 14}, RitualRules.gatherAt(0, 0, 0, 14), 1e-9);
        assertArrayEquals(new double[]{-14, 0}, RitualRules.gatherAt(0, 0, 90, 14), 1e-9);
        assertArrayEquals(new double[]{3, 5 - 14}, RitualRules.gatherAt(3, 5, 180, 14), 1e-9);
        // From right behind the player the gathering place is reached going round them, never across them.
        double x = 0.3, z = -14, step = RitualRules.CIRCLE_STEP;
        for (int i = 0; i < 40 && Math.hypot(x, z - 14) > 1e-6; i++) {
            double[] to = RitualRules.toward(x, z, 0, 0, 0, 14, 14, step);
            // The straight way to the next place stays well off the player.
            for (double t = 0; t <= 1; t += 0.1) {
                assertTrue(Math.hypot(x + (to[0] - x) * t, z + (to[1] - z) * t) > 12, "too near the player");
            }
            x = to[0];
            z = to[1];
        }
        assertEquals(0, Math.hypot(x, z - 14), 1e-6, "it gets there");
        // The shorter way round: from the east side toward the north-east, not through the west.
        double[] to = RitualRules.toward(14, 0, 0, 0, 0, 14, 14, step);
        assertTrue(to[0] > 0 && to[1] > 0);
    }

    @Test
    void thoseWithinTheBiggerOnesReachFlowTogetherNearestFirstEachOnce() {
        double[][] xz = {{0, 0}, {5, 0}, {6, 0}, {40, 0}, {48, 0}};
        double[] reach = {5, 5, 5, 5, 9};
        List<int[]> pairs = RitualRules.pairs(xz, reach);
        assertEquals(2, pairs.size());
        assertArrayEquals(new int[]{1, 2}, pairs.get(0));
        assertArrayEquals(new int[]{3, 4}, pairs.get(1)); // 8 apart: within the bigger one's reach of 9
        assertEquals(0, RitualRules.pairs(new double[][]{{0, 0}, {30, 0}, {80, 0}}, new double[]{5, 5, 5}).size());
    }

    @Test
    void noBlockOfACrawlingHillRisesFasterThanAllowed() {
        // A hill crawling at its smooth speed: the height of a block its front passes over, sampled tick by tick.
        for (double[] hill : new double[][]{{2.5, 1.6}, {5, 2.54}, {10, 4.03}}) {
            double height = hill[0], front = hill[1], speed = RitualRules.smoothSpeed(height, front);
            double most = 0, before = 0;
            for (int tick = 0; tick < 400; tick++) {
                double ahead = 20 - speed * tick / 20.0; // the block's distance ahead of the hill's middle
                double h = ahead < 0 ? height : height * Math.exp(-(ahead * ahead) / (front * front));
                most = Math.max(most, h - before);
                before = h;
            }
            assertTrue(most <= RitualRules.MOST_RISE / 20 + 1e-3, "a block rose " + most + " in a tick");
            assertTrue(most > 0.8 * RitualRules.MOST_RISE / 20, "and it is no slower than it need be");
        }
        assertTrue(RitualRules.smoothSpeed(2.5, 1.6) > 7 && RitualRules.smoothSpeed(10, 4.03) > 4.5);
    }

    @Test
    void howFarRoundThePlayer() {
        assertEquals(0, RitualRules.round(0, 9, 0, 0, 0, 14), 1e-9);
        assertEquals(Math.PI / 2, RitualRules.round(9, 0, 0, 0, 0, 14), 1e-9);
        assertEquals(Math.PI / 2, RitualRules.round(-9, 0, 0, 0, 0, 14), 1e-9);
        assertEquals(Math.PI, RitualRules.round(0, -3, 0, 0, 0, 14), 1e-9);
    }

    @Test

    void theHugeOneAimsPastThePlayer() {
        assertArrayEquals(new double[]{10 + 2.5 * 4, 0}, RitualRules.past(0, 0, 10, 0, 4), 1e-9);
    }
}
