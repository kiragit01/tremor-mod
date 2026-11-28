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
    void theWayRoundIsStoppedByOneBlockSeenOverAndWalkedRoundToATwinOnTheFloor() {
        TwinWays.Plan round = TwinWays.plan(TwinWays.Way.ROUND, 0);
        Set<String> dug = new HashSet<>();
        round.dug().forEach(c -> dug.add(key(c)));
        int[] t = round.twin();
        assertEquals(0, t[2], "the twin on the tunnel's floor");
        // Straight on from the mouth: one block of rock in the way, open over it, and past it two high to the twin.
        assertTrue(dug.contains(key(new int[]{1, 0, 0})) && !dug.contains(key(new int[]{2, 0, 0}))
                && dug.contains(key(new int[]{2, 0, 1})), "one block, seen over");
        for (int f = 3; f < t[0]; f++) {
            assertTrue(dug.contains(key(new int[]{f, 0, 0})) && dug.contains(key(new int[]{f, 0, 1})), "the tunnel at " + f);
        }
        assertTrue(t[0] - 3 >= 3, "a tunnel to walk, not a niche");
        // The way round: over cells dug two high, each joined to the next, from the mouth to beside the twin.
        java.util.Map<String, Integer> steps = new java.util.HashMap<>();
        java.util.ArrayDeque<int[]> open = new java.util.ArrayDeque<>();
        open.add(new int[]{1, 0, 0});
        steps.put(key(new int[]{1, 0, 0}), 1);
        while (!open.isEmpty()) {
            int[] c = open.poll();
            for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int[] n = {c[0] + d[0], c[1] + d[1], 0};
                if (dug.contains(key(n)) && dug.contains(key(new int[]{n[0], n[1], 1})) && !steps.containsKey(key(n))) {
                    steps.put(key(n), steps.get(key(c)) + 1);
                    open.add(n);
                }
            }
        }
        Integer walked = steps.get(key(new int[]{t[0] - 1, 0, 0}));
        assertEquals(round.steps(), walked, "the count goes by the real walk");
        // Its walk, cell by cell (a test's walk round): that shortest way, ending beside the twin.
        java.util.List<int[]> walk = round.walk();
        assertEquals(round.steps(), walk.size());
        for (int k = 0; k < walk.size(); k++) {
            int[] c = walk.get(k);
            assertTrue(dug.contains(key(c)) && dug.contains(key(new int[]{c[0], c[1], 1})), "walked over cell " + k);
            int[] last = k == 0 ? new int[]{0, 0, 0} : walk.get(k - 1);
            assertEquals(1, Math.abs(c[0] - last[0]) + Math.abs(c[1] - last[1]), "a step to cell " + k);
        }
        assertEquals(key(new int[]{t[0] - 1, 0, 0}), key(walk.get(walk.size() - 1)));
    }

    @Test
    void theCountGrowsWithTheWay() {
        assertEquals(8, TwinWays.seconds(7));
        assertEquals(10, TwinWays.seconds(13));
        assertTrue(TwinWays.seconds(9 + TwinWays.ROUND_STEPS) > TwinWays.seconds(9 + 1));
        assertTrue(TwinWays.TURNS >= 2, "the way round's turns and the look down at its twin are given time");
    }
}
