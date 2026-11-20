package tremor.core.lair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LairMoundsTest {
    @Test
    void lumpsRoundTheRimWithGapsNeverARampart() {
        for (long seed = 1; seed <= 8; seed++) {
            int radius = 9, reach = LairMounds.reach(radius), blocks = 0, highest = 0;
            // By direction: how high the heap stands at its highest that way.
            int[] byDirection = new int[24];
            for (int dx = -reach - 3; dx <= reach + 3; dx++) {
                for (int dz = -reach - 3; dz <= reach + 3; dz++) {
                    int h = LairMounds.height(seed, radius, 3, dx, dz);
                    double d = Math.hypot(dx, dz);
                    assertTrue(h == 0 || d <= reach && d >= radius * 0.7, "a heap " + d + " blocks out");
                    assertTrue(h >= 0 && h <= 4);
                    blocks += h;
                    highest = Math.max(highest, h);
                    if (h >= 2) {
                        int a = (int) Math.floor((Math.atan2(dz, dx) / (2 * Math.PI) + 1) % 1 * 24);
                        byDirection[a] = Math.max(byDirection[a], h);
                    }
                }
            }
            int open = 0;
            for (int h : byDirection) {
                open += h == 0 ? 1 : 0;
            }
            assertTrue(highest >= 2, "seed " + seed + ": something to see from far off");
            assertTrue(blocks > 60 && blocks < 900, "seed " + seed + ": " + blocks + " blocks");
            assertTrue(open >= 3 && open <= 20, "seed " + seed + ": " + open + " of 24 directions open");
        }
    }

    @Test
    void aHeapComesUpWithinFiveSecondsRaggedly() {
        java.util.Set<Integer> starts = new java.util.HashSet<>();
        for (int dx = -12; dx <= 12; dx++) {
            for (int dz = -12; dz <= 12; dz++) {
                int delay = LairMounds.riseDelay(3, dx, dz), ticks = LairMounds.riseTicks(3, dx, dz);
                assertTrue(delay >= 0 && ticks >= 30 && delay + ticks <= 100, dx + " " + dz + ": " + delay + "+" + ticks);
                starts.add(delay);
            }
        }
        assertTrue(starts.size() > 15, "not one even lift: " + starts.size() + " different starts");
    }

    @Test
    void theSameForTheSameSeedAndNoneWithoutACrater() {
        int differ = 0;
        for (int dx = -20; dx <= 20; dx++) {
            for (int dz = -20; dz <= 20; dz++) {
                assertEquals(LairMounds.height(5, 9, 3, dx, dz), LairMounds.height(5, 9, 3, dx, dz));
                assertEquals(0, LairMounds.height(5, 0, 3, dx, dz));
                assertEquals(0, LairMounds.height(5, 9, 0, dx, dz));
                differ += LairMounds.height(5, 9, 3, dx, dz) != LairMounds.height(6, 9, 3, dx, dz) ? 1 : 0;
            }
        }
        assertTrue(differ > 20, "two seeds, two rims");
    }

    @Test
    void lowerRoundASmallerCrater() {
        int small = 0, big = 0;
        for (int dx = -24; dx <= 24; dx++) {
            for (int dz = -24; dz <= 24; dz++) {
                small += LairMounds.height(3, 3, 1.4, dx, dz);
                big += LairMounds.height(3, 9, 3, dx, dz);
            }
        }
        assertTrue(small > 0 && small < big, small + " and " + big);
    }
}
