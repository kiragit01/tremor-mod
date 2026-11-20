package tremor.core.lair;

import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Every cell a lair touches, worked out once from its {@link LairShape}: the walls round its air (each with the part of
 * the lair it stands by, as {@link LairShape#air} names it: by the heart's cave before any other, else the deepest it
 * touches) and then its air. A lair carved at the world's generation ({@code tremor.lair.LairStructure}) carves, chunk
 * by chunk, the cells of this list that fall in the chunk ({@link #in}): the same cells, the same order within a chunk
 * (walls before air), as a lair carved over the ticks.
 */
public final class LairCells {
    private static final int[][] SIDES = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};

    /** The cells packed by {@link LairShape#key}, the walls first; and for each the part of the lair it is of. */
    public final long[] cells;
    public final int[] zones;
    /** How many of {@link #cells} are walls: those before this index. */
    public final int walls;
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
        int size = wall.size() + shape.air.size();
        cells = new long[size];
        zones = new int[size];
        xs = new int[size];
        zs = new int[size];
        int i = 0;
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
