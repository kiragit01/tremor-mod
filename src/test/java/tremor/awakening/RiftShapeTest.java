package tremor.awakening;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

class RiftShapeTest {
    @Test
    void movedAsideItSparesAPool() {
        for (long seed = 1; seed <= 40; seed++) {
            for (double yaw : new double[]{0, 37, 90, 211}) {
                RiftShape shape = new RiftShape(20 + (int) (seed % 5) * 10, yaw, seed);
                assertTrue(!shape.spares(0, 0, 5.6), "through the place it cuts the pool");
                int[] shift = shape.sparing(0.3, -0.4, 5.6);
                String what = "seed " + seed + " yaw " + yaw;
                assertTrue(shift != null, what);
                assertTrue(shape.spares(0.3 - shift[0], -0.4 - shift[1], 5.6), what);
                double along = -shift[0] * Math.sin(Math.toRadians(yaw)) + shift[1] * Math.cos(Math.toRadians(yaw));
                assertTrue(Math.abs(along) <= 0.75, "sideways, not along: " + what);
                assertTrue(Math.hypot(shift[0], shift[1]) <= shape.reach() + 6, "within its reach: "
                        + what);
            }
        }
    }

    private static final long[] SEEDS = {0, 1, 42, -7, 123456789L, Long.MIN_VALUE, 99, 2024};
    private static final double[] YAWS = {0, 90, 33.3, -120, 180, 225};
    /** 0 picks one by the seed. */
    private static final int[] LENGTHS = {0, RiftShape.SHORTEST, 20, 45, 60, 96};

    @Test
    void withinItsBounds() {
        for (long seed : SEEDS) {
            for (double yaw : YAWS) {
                for (int length : LENGTHS) {
                    RiftShape shape = new RiftShape(length, yaw, seed);
                    String what = shape + " seed " + seed + " yaw " + yaw;
                    assertTrue(shape.depth() >= RiftShape.MIN_DEPTH && shape.depth() <= RiftShape.MAX_DEPTH, what);
                    assertEquals(shape.depth(), shape.depthAt(0, 0), what);
                    if (length == 0) {
                        assertTrue(shape.length() >= RiftShape.MIN_LENGTH && shape.length() <= RiftShape.MAX_LENGTH,
                                what);
                    } else {
                        assertEquals(length, shape.length());
                    }
                    int reach = shape.reach();
                    for (int dz = -reach - 3; dz <= reach + 3; dz++) {
                        for (int dx = -reach - 3; dx <= reach + 3; dx++) {
                            int depth = shape.depthAt(dx, dz);
                            int roof = shape.roofAt(dx, dz);
                            int rubble = shape.rubbleAt(dx, dz);
                            String at = what + " at " + dx + " " + dz;
                            assertTrue(depth >= 0 && depth <= shape.depth(), at + ": " + depth);
                            if (Math.abs(dx) > reach || Math.abs(dz) > reach) {
                                assertEquals(0, depth, at + " beyond the reach " + reach);
                            }
                            if (depth == 0) {
                                assertEquals(0, roof + rubble, at);
                                continue;
                            }
                            // A lip has some of the column under it; the rubble leaves the floor 3 blocks deep at least.
                            assertTrue(roof == 0 || roof >= RiftShape.ROOF_MIN && roof + 2 <= depth, at + ": " + roof);
                            assertTrue(rubble >= 0 && rubble <= 2 && (rubble == 0 || depth - rubble >= 3), at);
                        }
                    }
                }
            }
        }
    }

    @Test
    void longNarrowAndDeepestInTheMiddle() {
        for (long seed : SEEDS) {
            RiftShape shape = new RiftShape(0, 0, seed);
            Map<String, int[]> columns = columns(shape);
            // Along z (yaw 0): as long as asked, give or take its tips and its cracks.
            int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
            for (int[] column : columns.values()) {
                minZ = Math.min(minZ, column[1]);
                maxZ = Math.max(maxZ, column[1]);
            }
            assertTrue(maxZ - minZ + 1 >= shape.length() - 4 && maxZ - minZ + 1 <= shape.length() + 16,
                    shape + ": " + (maxZ - minZ + 1) + " long");
            // Across: most rows of its middle half 2 to 12 wide (a band 3 wide covers 2 to 4 columns; a row where it
            // runs aslant, or through a crack, is wider), 3 to 10 in the middle of them (a band 9 wide covers up to 10
            // columns), not all alike.
            int rows = 0, fit = 0;
            Set<Integer> widths = new HashSet<>();
            List<Integer> all = new ArrayList<>();
            double middle = 0, ends = 0;
            int middleRows = 0, endRows = 0;
            Map<Integer, Integer> deepestOf = new HashMap<>();
            for (int dz = minZ; dz <= maxZ; dz++) {
                int width = 0, deepest = 0;
                for (int dx = -40; dx <= 40; dx++) {
                    if (shape.depthAt(dx, dz) > 0 && shape.roofAt(dx, dz) == 0) {
                        width++;
                        deepest = Math.max(deepest, shape.depthAt(dx, dz));
                    }
                }
                deepestOf.put(dz, deepest);
                if (Math.abs(dz) <= 0.25 * shape.length()) {
                    rows++;
                    all.add(width);
                    fit += width >= 2 && width <= 12 ? 1 : 0;
                    widths.add(width);
                }
                if (Math.abs(dz) <= shape.length() / 6) {
                    middle += deepest;
                    middleRows++;
                } else if (Math.abs(dz) >= shape.length() / 3) {
                    ends += deepest;
                    endRows++;
                }
            }
            assertTrue(fit >= 0.6 * rows, shape + ": only " + fit + " of " + rows + " rows 2 to 12 wide");
            List<Integer> sorted = new ArrayList<>(all);
            sorted.sort(null);
            int median = sorted.get(sorted.size() / 2);
            assertTrue(median >= 3 && median <= 10, shape + ": " + median + " wide in the middle " + sorted);
            assertTrue(widths.size() >= 3, shape + ": the width does not change: " + widths);
            assertTrue(middle / middleRows > 1.5 * (ends / endRows), shape + ": not deepest in the middle");
            // Tapering: shallow at its tips.
            assertTrue(Math.max(deepestOf.get(minZ), deepestOf.get(minZ + 1)) <= shape.depth() / 3, shape + " at " + minZ);
            assertTrue(Math.max(deepestOf.get(maxZ), deepestOf.get(maxZ - 1)) <= shape.depth() / 3, shape + " at " + maxZ);
        }
    }

    @Test
    void raggedAndNotSymmetric() {
        int overhangs = 0, cracked = 0, ledged = 0;
        for (long seed : SEEDS) {
            RiftShape shape = new RiftShape(0, 0, seed);
            Map<String, int[]> columns = columns(shape);
            int differs = 0, differsEnds = 0;
            for (int[] column : columns.values()) {
                differs += shape.depthAt(-column[0], column[1]) != column[2] ? 1 : 0;
                differsEnds += shape.depthAt(column[0], -column[1]) != column[2] ? 1 : 0;
            }
            assertTrue(differs >= 0.3 * columns.size(), shape + ": its walls mirror each other");
            assertTrue(differsEnds >= 0.3 * columns.size(), shape + ": its ends mirror each other");
            // The walls are not straight: the west wall (the first open column of a row) lies at several places.
            Set<Integer> wall = new HashSet<>();
            for (int dz = -15; dz <= 15; dz++) {
                for (int dx = -30; dx <= 30; dx++) {
                    if (shape.depthAt(dx, dz) > 0) {
                        wall.add(dx);
                        break;
                    }
                }
            }
            assertTrue(wall.size() >= 3, shape + ": a straight wall " + wall);
            boolean overhang = false, ledge = false;
            // A side crack: a row of its middle part open in two runs apart, or wider than the rift gets.
            boolean crack = false;
            for (int dz = (int) (-0.35 * shape.length()); dz <= 0.35 * shape.length(); dz++) {
                int runs = 0, run = 0, widest = 0;
                for (int dx = -40; dx <= 41; dx++) {
                    boolean open = shape.depthAt(dx, dz) > 0 && shape.roofAt(dx, dz) == 0;
                    runs += open && run == 0 ? 1 : 0;
                    run = open ? run + 1 : 0;
                    widest = Math.max(widest, run);
                }
                crack |= runs >= 2 || widest > RiftShape.MAX_WIDTH + 1;
            }
            for (int[] column : columns.values()) {
                overhang |= column[3] > 0;
                // A column of the rift's floor 10 blocks or more deeper beside one open from the top: a ledge or a step.
                for (int[] step : new int[][]{{1, 0}, {-1, 0}}) {
                    int[] beside = columns.get((column[0] + step[0]) + " " + column[1]);
                    ledge |= beside != null && beside[3] == 0 && column[3] == 0 && column[4] > 0
                            && column[2] - beside[2] >= 6 && beside[2] >= 3;
                }
            }
            overhangs += overhang ? 1 : 0;
            cracked += crack ? 1 : 0;
            ledged += ledge ? 1 : 0;
        }
        assertTrue(overhangs >= SEEDS.length / 2, "overhangs in only " + overhangs + " of " + SEEDS.length);
        assertTrue(cracked >= SEEDS.length / 2, "side cracks in only " + cracked + " of " + SEEDS.length);
        assertTrue(ledged >= SEEDS.length / 2, "ledges in only " + ledged + " of " + SEEDS.length);
    }

    @Test
    void oneConnectedHollow() {
        // Every block it carves under flat ground (an open column from the ground down, a column under a lip from
        // under the lip down) touches the rest of it face to face.
        for (long seed : SEEDS) {
            for (double yaw : YAWS) {
                for (int length : LENGTHS) {
                    RiftShape shape = new RiftShape(length, yaw, seed);
                    Set<String> cells = new HashSet<>();
                    for (int[] column : columns(shape).values()) {
                        for (int y = -Math.max(1, column[3]); y >= -column[2]; y--) {
                            cells.add(column[0] + " " + y + " " + column[1]);
                        }
                    }
                    Set<String> reached = new HashSet<>();
                    ArrayDeque<int[]> open = new ArrayDeque<>();
                    open.add(new int[]{0, -1, 0});
                    reached.add("0 -1 0");
                    int[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
                    while (!open.isEmpty()) {
                        int[] at = open.poll();
                        for (int[] f : faces) {
                            String next = (at[0] + f[0]) + " " + (at[1] + f[1]) + " " + (at[2] + f[2]);
                            if (cells.contains(next) && reached.add(next)) {
                                open.add(new int[]{at[0] + f[0], at[1] + f[1], at[2] + f[2]});
                            }
                        }
                    }
                    assertEquals(cells.size(), reached.size(), shape + " seed " + seed + " yaw " + yaw
                            + ": blocks apart from the rest");
                }
            }
        }
    }

    @Test
    void itsCachesLieOnItsFloor() {
        // The rubble, and so the caches of a defeat (CraterCaches: on the columns with rubble), lie on the floor: never
        // on a ledge (a column beside it across the axis much deeper) nor under a lip.
        for (long seed : SEEDS) {
            for (double yaw : new double[]{0, 90}) {
                RiftShape shape = new RiftShape(0, yaw, seed);
                Map<String, int[]> columns = columns(shape);
                List<CacheLayout.Spot> spots = new ArrayList<>();
                int[][] across = yaw == 0 ? new int[][]{{1, 0}, {-1, 0}} : new int[][]{{0, 1}, {0, -1}};
                for (int[] column : columns.values()) {
                    if (column[4] == 0) {
                        continue;
                    }
                    assertEquals(0, column[3], shape + ": rubble under a lip");
                    for (int[] step : across) {
                        int[] beside = columns.get((column[0] + step[0]) + " " + (column[1] + step[1]));
                        assertTrue(beside == null || beside[2] - column[2] <= 3, shape + ": rubble on a ledge at "
                                + column[0] + " " + column[1]);
                    }
                    spots.add(new CacheLayout.Spot(column[0], column[1]));
                }
                assertTrue(spots.size() >= 30, shape + ": a floor of " + spots.size() + " columns");
                List<CacheLayout.Cache> caches = CacheLayout.plan(40, spots, seed);
                assertEquals(CacheLayout.MAX_CACHES, caches.size());
            }
        }
    }

    @Test
    void theGroundSplitsFromTheSwallowPointOutwards() {
        RiftShape shape = new RiftShape(50, 0, 3);
        assertTrue(shape.delayAt(0, 0) <= 1);
        // Along z (yaw 0): half a layer for every block along, and up to 3 more at random.
        for (int dz = -20; dz <= 20; dz += 5) {
            int delay = shape.delayAt(0, dz);
            double split = Math.abs(dz) * RiftShape.SPLIT;
            assertTrue(delay >= split - 0.5 && delay <= split + CraterShape.JITTER + 0.5, dz + ": " + delay);
        }
        Set<Integer> jitter = new HashSet<>();
        for (int dx = -6; dx <= 6; dx++) {
            jitter.add(shape.delayAt(dx, 0));
        }
        assertEquals(Set.of(0, 1, 2, 3), jitter);
    }

    @Test
    void theLineRunsAlongItsMiddle() {
        for (long seed : SEEDS) {
            RiftShape shape = new RiftShape(0, 60, seed);
            List<int[]> line = shape.line();
            assertEquals(0, line.get(0)[0]);
            assertEquals(0, line.get(0)[1]);
            Set<String> seen = new HashSet<>();
            int farthest = 0;
            for (int[] point : line) {
                assertTrue(shape.depthAt(point[0], point[1]) > 0, "off the rift");
                assertTrue(seen.add(point[0] + " " + point[1]), "twice");
                farthest = Math.max(farthest, point[2]);
            }
            assertTrue(farthest >= 0.4 * shape.length(), shape + ": the line reaches " + farthest);
            // Each point beside one before it (the line runs on), but where it goes the other way from the middle.
            for (int i = 1; i < line.size(); i++) {
                int[] point = line.get(i);
                boolean beside = point[2] <= 1;
                for (int j = 0; j < i && !beside; j++) {
                    beside = Math.abs(line.get(j)[0] - point[0]) + Math.abs(line.get(j)[1] - point[1]) == 1;
                }
                assertTrue(beside, shape + ": the line jumps at " + point[0] + " " + point[1]);
            }
        }
    }

    @Test
    void theSeedPicksIt() {
        assertEquals(columns(new RiftShape(0, 30, 5)).keySet(), columns(new RiftShape(0, 30, 5)).keySet());
        assertNotEquals(columns(new RiftShape(0, 30, 5)).keySet(), columns(new RiftShape(0, 30, 6)).keySet());
        assertThrows(IllegalArgumentException.class, () -> new RiftShape(RiftShape.SHORTEST - 1, 0, 1));
    }

    /** The columns of the shape by "dx dz": {dx, dz, depth, roof, rubble}. */
    private static Map<String, int[]> columns(RiftShape shape) {
        Map<String, int[]> columns = new HashMap<>();
        int reach = shape.reach();
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                int depth = shape.depthAt(dx, dz);
                if (depth > 0) {
                    columns.put(dx + " " + dz, new int[]{dx, dz, depth, shape.roofAt(dx, dz), shape.rubbleAt(dx, dz)});
                }
            }
        }
        return columns;
    }
}
