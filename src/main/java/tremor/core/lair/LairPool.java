package tremor.core.lair;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which columns of the ground in the middle of a lair become its real oil, the way back into the trial: those the
 * stain reaches within the pool's reach of its radius, on ground that may be taken, less any that would let the oil
 * out: a column stays ground if any of its four sides, at the pool's own height, is neither a column of the pool nor
 * solid; taking one away may open its neighbours, so it is done until nothing changes. What is left is a closed basin
 * of any shape, deep toward the middle and a shallow bed toward its shore. Plain Java; the game says what the ground
 * is ({@link Ground}).
 */
public final class LairPool {
    /** The ground at the pool's height, asked by column. */
    public interface Ground {
        /** Whether the block may become oil: whole, nothing held in it, nothing kept, with open room over it. */
        boolean plain(int x, int z);

        /** Whether the block closes a side of the pool: a whole block, whatever it is. */
        boolean solid(int x, int z);

        /** How much of its radius the stain needs to reach the column's middle (blocks). */
        double need(int x, int z);
    }

    /** A column of the pool and how many blocks of oil it wants: 0 the shallow bed, else that many (as far as it can). */
    public record Cell(int x, int z, int deep) {
    }

    private LairPool() {
    }

    /**
     * The pool round column {@code (cx, cz)} reaching {@code reach} blocks of the stain's radius: its columns, the
     * nearest by need first. Those needing less than {@link LairRules#CORE_DEEP} of the reach are deep (two blocks,
     * three in the very middle), the rest the bed.
     */
    public static List<Cell> cells(int cx, int cz, double reach, Ground ground) {
        int r = (int) Math.ceil(reach) + 1;
        Map<Long, Double> taken = new LinkedHashMap<>();
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) {
                double need = ground.need(x, z);
                if (need < reach && ground.plain(x, z)) {
                    taken.put(key(x, z), need);
                }
            }
        }
        for (boolean changed = true; changed; ) {
            changed = false;
            for (Long cell : List.copyOf(taken.keySet())) {
                int x = (int) (cell >> 32), z = (int) (long) cell;
                if (open(taken, ground, x + 1, z) || open(taken, ground, x - 1, z) || open(taken, ground, x, z + 1)
                        || open(taken, ground, x, z - 1)) {
                    taken.remove(cell);
                    changed = true;
                }
            }
        }
        List<Cell> cells = new ArrayList<>();
        for (Map.Entry<Long, Double> e : taken.entrySet()) {
            double need = e.getValue();
            cells.add(new Cell((int) (e.getKey() >> 32), (int) (long) e.getKey(),
                    need >= reach * LairRules.CORE_DEEP ? 0 : need < reach * LairRules.CORE_DEEPEST ? 3 : 2));
        }
        cells.sort((a, b) -> Double.compare(taken.get(key(a.x, a.z)), taken.get(key(b.x, b.z))));
        return cells;
    }

    private static boolean open(Map<Long, Double> taken, Ground ground, int x, int z) {
        return !taken.containsKey(key(x, z)) && !ground.solid(x, z);
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }
}
