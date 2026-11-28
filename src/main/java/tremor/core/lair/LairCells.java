package tremor.core.lair;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Every cell a lair touches, worked out once from its {@link LairShape}: the seal round its walls (the cells
 * {@link #SEAL} deep about its air beyond the walls, the outermost first: what of the world's caves opens there is built
 * up as the lair forms, so its open space is its own), the walls round its air (each with the part of the lair it
 * stands by, as {@link LairShape#air} names it: by the heart's cave before any other, else the deepest it touches) and
 * then its air. A lair carved at the world's generation ({@code tremor.lair.LairStructure}) carves, chunk by chunk, the
 * cells of this list that fall in the chunk ({@link #in}): the same cells, the same order within a chunk (seal, walls,
 * air), as a lair carved over the ticks.
 */
public final class LairCells {
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    /** How thick the lair's own rock is round its air, its walls among it (blocks): a cave of the world is plugged so deep. */
    public static final int SEAL = 3;

    /** The cells packed by {@link LairShape#key}, the seal first, then the walls; and for each the part of the lair it is of. */
    public final long[] cells;
    public final int[] zones;
    /** How many of {@link #cells} are the seal (before this index), and how many the seal and the walls (the air after). */
    public final int seal, walls;
    private final int[] xs, zs;

    public LairCells(LairShape shape) {
        Map<Long, Integer> wall = new HashMap<>();
        for (Map.Entry<Long, Integer> e : shape.air.entrySet()) {
            int[] c = LairShape.cell(e.getKey());
            for (int[] s : SIDES) {
                long n = LairShape.key(c[0] + s[0], c[1] + s[1], c[2] + s[2]);
                if (!shape.air.containsKey(n)) {
                    wall.merge(n, e.getValue(), Math::min);
                }
            }
        }
        // The seal: layer by layer out from the walls, each cell of the part its layer's nearest stands by.
        java.util.List<Map<Long, Integer>> layers = new java.util.ArrayList<>();
        Map<Long, Integer> last = wall;
        for (int d = 2; d <= SEAL; d++) {
            Map<Long, Integer> next = new HashMap<>();
            for (Map.Entry<Long, Integer> e : last.entrySet()) {
                int[] c = LairShape.cell(e.getKey());
                for (int[] s : SIDES) {
                    long n = LairShape.key(c[0] + s[0], c[1] + s[1], c[2] + s[2]);
                    if (!shape.air.containsKey(n) && !wall.containsKey(n) && layers.stream().noneMatch(l -> l.containsKey(n))) {
                        next.merge(n, e.getValue(), Math::min);
                    }
                }
            }
            layers.add(next);
            last = next;
        }
        int sealed = layers.stream().mapToInt(Map::size).sum();
        int size = sealed + wall.size() + shape.air.size();
        cells = new long[size];
        zones = new int[size];
        xs = new int[size];
        zs = new int[size];
        int i = 0;
        for (int d = layers.size() - 1; d >= 0; d--) {
            for (Map.Entry<Long, Integer> e : layers.get(d).entrySet()) {
                put(i++, e.getKey(), e.getValue());
            }
        }
        seal = i;
        for (Map.Entry<Long, Integer> e : wall.entrySet()) {
            put(i++, e.getKey(), e.getValue());
        }
        walls = i;
        for (Map.Entry<Long, Integer> e : shape.air.entrySet()) {
            put(i++, e.getKey(), e.getValue());
        }
    }

    private void put(int i, long key, int zone) {
        int[] c = LairShape.cell(key);
        cells[i] = key;
        zones[i] = zone;
        xs[i] = c[0];
        zs[i] = c[2];
    }

    /** Each index of {@link #cells} whose column lies in {@code minX..maxX, minZ..maxZ} (inclusive, the lair's grid), in order. */
    public void in(int minX, int minZ, int maxX, int maxZ, IntConsumer each) {
        for (int i = 0; i < cells.length; i++) {
            if (xs[i] >= minX && xs[i] <= maxX && zs[i] >= minZ && zs[i] <= maxZ) {
                each.accept(i);
            }
        }
    }
}
