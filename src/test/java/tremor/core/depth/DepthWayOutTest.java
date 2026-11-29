package tremor.core.depth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DepthWayOutTest {
    /** A box of cells: open ones, the water among them; everything else rock. */
    private static final class Box implements DepthWayOut.Cells {
        final Set<Long> open = new HashSet<>(), water = new HashSet<>();

        void fill(int a0, int b0, int k0, int a1, int b1, int k1, boolean wet) {
            for (int a = a0; a <= a1; a++) {
                for (int b = b0; b <= b1; b++) {
                    for (int k = k0; k <= k1; k++) {
                        open.add(DepthTunnels.key(a, b, k));
                        if (wet) {
                            water.add(DepthTunnels.key(a, b, k));
                        }
                    }
                }
            }
        }

        @Override
        public boolean open(int a, int b, int k) {
            return open.contains(DepthTunnels.key(a, b, k));
        }

        @Override
        public boolean water(int a, int b, int k) {
            return water.contains(DepthTunnels.key(a, b, k));
        }

        /** Every cell of {@code closing} shut but the kept ones and those by the player's feet at {@code at}. */
        void close(Set<Long> closing, Set<Long> kept, int[] at) {
            for (long c : closing) {
                boolean near = Math.abs(DepthTunnels.a(c) - at[0]) <= 1 && Math.abs(DepthTunnels.k(c) - at[2]) <= 1
                        && DepthTunnels.b(c) >= at[1] - 1 && DepthTunnels.b(c) <= at[1] + 2;
                if (!kept.contains(c) && !near) {
                    open.remove(c);
                    water.remove(c);
                }
            }
        }
    }

    private static Set<Long> keep(int[] at, Set<Long> goal, Box box) {
        return DepthWayOut.keep(at, goal, box, c -> false, 5000);
    }

    /** A room ten across on a floor at 3, three high, with a pool two deep in one end; the way out's foot at the other. */
    private static Box room() {
        Box box = new Box();
        box.fill(0, 3, 0, 10, 5, 6, false);
        box.fill(1, 1, 1, 3, 2, 3, true);
        return box;
    }

    private static final Set<Long> FOOT = Set.of(DepthTunnels.key(10, 4, 3), DepthTunnels.key(10, 5, 3));

    @Test
    void underWaterTwoDeepTheRoomOverThePoolsRimIsKept() {
        Box box = room();
        int[] at = {2, 1, 2};
        Set<Long> way = keep(at, FOOT, box);
        assertFalse(way.isEmpty());
        // Out over the rim needs the floor's head height kept: everything else shut, there is still a way.
        box.close(new HashSet<>(box.open), way, at);
        assertFalse(keep(at, FOOT, box).isEmpty(), "walled in under water");
    }

    @Test
    void steppingToAndFroInTheFarCornerNeverShutsTheWay() {
        Box box = room();
        int[] at = {0, 3, 6};
        for (int tick = 0; tick < 40; tick++) {
            Set<Long> way = keep(at, FOOT, box);
            assertFalse(way.isEmpty(), "walled in at tick " + tick);
            box.close(new HashSet<>(box.open), way, at);
            // Aside along the far wall and back, one cell a tick, where it is still open.
            int[] to = {at[0] + (tick / 3 % 2 == 0 ? 1 : -1), at[1], at[2]};
            if (box.open(to[0], to[1], to[2]) && box.open(to[0], to[1] + 1, to[2])) {
                at = to;
            }
        }
    }

    @Test
    void twoCellsTouchingAtACornerAreNoWay() {
        Box box = new Box();
        box.fill(0, 3, 0, 4, 4, 4, false);
        box.fill(5, 3, 5, 9, 4, 9, false); // touches the first only at the corner (4, 4)-(5, 5)
        assertTrue(keep(new int[]{1, 3, 1}, Set.of(DepthTunnels.key(8, 3, 8)), box).isEmpty());
        box.fill(5, 3, 4, 5, 4, 4, false); // a cell beside the corner: now a way
        assertFalse(keep(new int[]{1, 3, 1}, Set.of(DepthTunnels.key(8, 3, 8)), box).isEmpty());
    }

    @Test
    void aStepUpWantsRoomOverTheHeadToJump() {
        Box box = new Box();
        box.fill(0, 3, 0, 2, 4, 0, false);
        box.fill(3, 4, 0, 5, 5, 0, false); // a step a block up
        Set<Long> goal = Set.of(DepthTunnels.key(5, 4, 0));
        assertTrue(keep(new int[]{0, 3, 0}, goal, box).isEmpty(), "no room over the head at the step's foot");
        box.fill(2, 5, 0, 2, 5, 0, false);
        Set<Long> way = keep(new int[]{0, 3, 0}, goal, box);
        assertTrue(way.contains(DepthTunnels.key(2, 5, 0)), "the jump's room kept");
    }

    @Test
    void theWayKeepsToWhatStaysOpenAnyway() {
        Box box = room();
        Set<Long> corridor = new HashSet<>();
        for (int a = 0; a <= 10; a++) {
            for (int b = 3; b <= 5; b++) {
                corridor.add(DepthTunnels.key(a, b, 5)); // along the far side, not the straight way
            }
        }
        corridor.add(DepthTunnels.key(10, 3, 4));
        corridor.add(DepthTunnels.key(10, 4, 4));
        for (int b = 3; b <= 5; b++) {
            corridor.add(DepthTunnels.key(10, b, 3));
        }
        Set<Long> way = DepthWayOut.keep(new int[]{0, 3, 5}, FOOT, box, corridor::contains, 5000);
        assertTrue(corridor.containsAll(way), "left what is kept anyway: " + way.size());
    }

    /**
     * The real caves: from every place a player can stand in one (its floor, its ledges, its pool), with every cell of
     * it shut at once but the way kept and the cells by the player, a way out is still there.
     */
    @Test
    void inTheRealCavesEveryPlaceKeepsItsWayOut() {
        int places = 0, lost = 0;
        for (long seed = 0; seed < 12; seed++) {
            DepthTunnels t = DepthTunnels.of(seed);
            if (t.climb().isEmpty()) {
                continue;
            }
            Set<Long> goal = new HashSet<>(), cave = new HashSet<>();
            for (int[] c : t.climb()) {
                goal.add(DepthTunnels.key(c[0], c[1], c[2]));
            }
            Box world = new Box();
            for (Map.Entry<Long, Integer> c : t.cells().entrySet()) {
                int kind = c.getValue();
                if (DepthTunnels.open(kind)) {
                    world.open.add(c.getKey());
                }
                if (kind == DepthTunnels.WATER || kind == DepthTunnels.CAVE_WATER) {
                    world.water.add(c.getKey());
                }
                if ((kind == DepthTunnels.CAVE_AIR || kind == DepthTunnels.CAVE_LIGHT || kind == DepthTunnels.CAVE_WATER)
                        && !goal.contains(c.getKey())) {
                    cave.add(c.getKey());
                }
            }
            for (long c : cave) {
                int a = DepthTunnels.a(c), b = DepthTunnels.b(c), k = DepthTunnels.k(c);
                boolean stands = world.open(a, b + 1, k) && (world.water(a, b, k) || !world.open(a, b - 1, k));
                if (!stands) {
                    continue;
                }
                int[] at = {a, b, k};
                Set<Long> way = keep(at, goal, world);
                if (way.isEmpty()) {
                    lost++;
                    continue;
                }
                places++;
                Box shut = new Box();
                shut.open.addAll(world.open);
                shut.water.addAll(world.water);
                shut.close(cave, way, at);
                assertFalse(keep(at, goal, shut).isEmpty(), "seed " + seed + " walled in at " + a + " " + b + " " + k);
            }
        }
        assertTrue(places > 500 && lost < places / 20, places + " places, " + lost + " with no way at all");
    }
}
