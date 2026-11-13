package tremor.core.shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class BellyLayoutTest {
    @Test
    void blotsStartAtTheCentreAndStayWithinReachAndTime() {
        for (long seed = 0; seed < 50; seed++) {
            List<int[]> cells = BellyLayout.blots(seed, 3.5, 40);
            boolean centre = false;
            Set<Integer> ticks = new HashSet<>();
            for (int[] c : cells) {
                assertTrue(Math.hypot(c[0], c[1]) <= 4.0, "beyond reach: " + Arrays.toString(c));
                assertTrue(c[2] >= 0 && c[2] <= 40, "out of time: " + Arrays.toString(c));
                centre |= c[0] == 0 && c[1] == 0 && c[2] == 0;
                ticks.add(c[2]);
            }
            assertTrue(centre, "no centre at tick 0, seed " + seed);
            assertTrue(cells.size() >= 12, "too few cells, seed " + seed + ": " + cells.size());
            // Ragged in time: many moments, not a ring turning at once.
            assertTrue(ticks.size() >= 6, "too few moments, seed " + seed);
        }
    }

    @Test
    void blotsAreRaggedNotAFullDisc() {
        int full = 0;
        for (long seed = 0; seed < 50; seed++) {
            if (BellyLayout.blots(seed, 3.5, 40).size() >= 45) { // a disc of radius 4 holds about 49 cells
                full++;
            }
        }
        assertTrue(full < 10, "too many full discs: " + full);
    }

    @Test
    void spreadKeepsOnePlaceToEachPartInAShuffledOrder() {
        double[] at = BellyLayout.spread(3, 8, 1.0);
        assertEquals(8, at.length);
        double[] sorted = at.clone();
        Arrays.sort(sorted);
        for (int i = 0; i < 8; i++) {
            assertTrue(sorted[i] >= -0.5 + i / 8.0 && sorted[i] <= -0.5 + (i + 1) / 8.0);
        }
        assertTrue(!Arrays.equals(sorted, at), "not shuffled");
    }
}
