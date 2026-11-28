package tremor.hollow.events;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TwinsTest {
    private static String key(int[] c) {
        return c[0] + " " + c[1] + " " + c[2];
    }

    @Test
    void everyWayComesFirstInSomeHollowAndAForcedOneAlways() {
        EnumSet<TwinWays.Way> firsts = EnumSet.noneOf(TwinWays.Way.class);
        for (long seed = 0; seed < 200; seed++) {
            List<TwinWays.Way> order = TwinWays.order(seed, null);
            assertEquals(EnumSet.allOf(TwinWays.Way.class), EnumSet.copyOf(order));
            assertEquals(order, TwinWays.order(seed, null), "the same hollow, the same way");
            firsts.add(order.get(0));
            assertEquals(TwinWays.Way.ROUND, TwinWays.order(seed, TwinWays.Way.ROUND).get(0));
            assertEquals(4, TwinWays.order(seed, TwinWays.Way.ROUND).size());
        }
        assertEquals(EnumSet.allOf(TwinWays.Way.class), firsts);
    }

    @Test
    void whatIsDugLiesInsideTheRockAskedForAndTheTwinIsNotDugAway() {
        for (TwinWays.Way way : new TwinWays.Way[]{TwinWays.Way.WALL, TwinWays.Way.ROUND, TwinWays.Way.TUNNEL}) {
            TwinWays.Plan plan = TwinWays.plan(way, 7);
            Set<String> dug = new HashSet<>();
            for (List<int[]> cells : List.of(plan.dug(), plan.veil(), List.of(plan.twin()))) {
                for (int[] c : cells) {
                    assertTrue(c[0] >= 1 && c[0] <= plan.box()[0] && c[1] >= plan.box()[1] && c[1] <= plan.box()[2]
                            && c[2] >= 0 && c[2] <= 1, way + ": " + key(c));
                    // A wall of rock stays all round what is dug: nothing opens into another cave.
                    assertTrue(c[0] < plan.box()[0] && c[1] > plan.box()[1] && c[1] < plan.box()[2], way + ": " + key(c));
                }
            }
            plan.dug().forEach(c -> dug.add(key(c)));
            plan.veil().forEach(c -> dug.add(key(c)));
            assertFalse(dug.contains(key(plan.twin())), way + ": the twin stands in rock");
            int[] t = plan.twin();
            assertTrue(dug.contains(key(new int[]{t[0] - 1, t[1], t[2]})), way + ": the twin is seen from the mouth's side");
        }
    }

    @Test
    void theVeilFillsTheWayToItsTwin() {
        TwinWays.Plan wall = TwinWays.plan(TwinWays.Way.WALL, 0);
        assertEquals(2, wall.veil().size());
        assertTrue(wall.dug().isEmpty(), "nothing open past the veil: the twin is reached only through it");
    }

    @Test
    void theSlotOfTheWayRoundIsTooLowToPassAndTooLongToReachThrough() {
        TwinWays.Plan round = TwinWays.plan(TwinWays.Way.ROUND, 0);
        Set<String> dug = new HashSet<>();
        round.dug().forEach(c -> dug.add(key(c)));
        int[] t = round.twin();
        int slot = 0;
        for (int f = t[0] - 1; dug.contains(key(new int[]{f, 0, 1})) && !dug.contains(key(new int[]{f, 0, 0})); f--) {
            slot++;
        }
        assertTrue(slot >= 5, "a hand reaches 4.5 blocks: " + slot);
        // The way round: from the mouth's cell on, every dug cell two high is joined to the next, to beside the twin.
        Set<String> seen = new HashSet<>();
        java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
        open.add(new int[]{1, 0, 0});
        int[] far = null;
        while (!open.isEmpty()) {
            int[] c = open.poll();
            if (!dug.contains(key(c)) || !dug.contains(key(new int[]{c[0], c[1], 1})) || !seen.add(key(c))) {
                continue;
            }
            far = c[0] == t[0] && Math.abs(c[1] - t[1]) == 1 ? c : far;
            open.add(new int[]{c[0] + 1, c[1], 0});
            open.add(new int[]{c[0] - 1, c[1], 0});
            open.add(new int[]{c[0], c[1] + 1, 0});
            open.add(new int[]{c[0], c[1] - 1, 0});
        }
        assertTrue(far != null, "the way round comes out beside the twin");
        assertEquals(round.steps(), seen.size(), "its count is its walk");
    }

    @Test
    void theCountGrowsWithTheWay() {
        assertEquals(8, TwinWays.seconds(7));
        assertEquals(10, TwinWays.seconds(13));
        assertTrue(TwinWays.seconds(9 + TwinWays.ROUND_STEPS) > TwinWays.seconds(9 + 1));
    }
}
