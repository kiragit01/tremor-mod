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
    void shardsCountOnlyNearAndRecent() {
        List<RitualRules.Take> takes = List.of(
                new RitualRules.Take(0, 0, 0, 3), // too long ago by now = 250
                new RitualRules.Take(1, 1, 100, 2),
                new RitualRules.Take(10, 0, 150, 5), // too far
                new RitualRules.Take(-2, 1, 240, 4));
        assertEquals(6, RitualRules.gathered(takes, 0, 0, 250));
        assertEquals(9, RitualRules.gathered(takes, 0, 0, 200));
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
    void theRingClosesToItsLeast() {
        assertEquals(RitualRules.RING_START, RitualRules.ring(0), 1e-9);
        assertEquals(RitualRules.RING_START - RitualRules.RING_CLOSING, RitualRules.ring(20), 1e-9);
        assertEquals(RitualRules.RING_LEAST, RitualRules.ring(100_000), 1e-9);
        assertArrayEquals(new double[]{30, 0}, RitualRules.onRing(50, 0, 0, 0, 30), 1e-9);
        assertArrayEquals(new double[]{10, 0}, RitualRules.onRing(10, 0, 0, 0, 30), 1e-9); // never back out
    }

    @Test
    void nearestPairsFirstEachOnce() {
        double[][] xz = {{0, 0}, {5, 0}, {6, 0}, {40, 0}, {48, 0}};
        List<int[]> pairs = RitualRules.pairs(xz, false);
        assertEquals(2, pairs.size());
        assertArrayEquals(new int[]{1, 2}, pairs.get(0));
        assertArrayEquals(new int[]{3, 4}, pairs.get(1));
        double[][] far = {{0, 0}, {30, 0}, {80, 0}};
        assertEquals(0, RitualRules.pairs(far, false).size());
        assertEquals(1, RitualRules.pairs(far, true).size());
        assertArrayEquals(new int[]{0, 1}, RitualRules.pairs(far, true).get(0));
    }

    @Test
    void theHugeOneAimsPastThePlayer() {
        assertArrayEquals(new double[]{10 + 2.5 * 4, 0}, RitualRules.past(0, 0, 10, 0, 4), 1e-9);
    }
}
