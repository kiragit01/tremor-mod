package tremor.hollow.level;

import java.util.List;

/** Whether a way runs straight up to a cell ({@link LevelSleepers}: the first sleeper is seen before it is heard). Plain Java. */
final class Stretch {
    /** Cells along the way before it, and how far they reach (blocks). */
    static final int STRAIGHT_CELLS = 7;
    static final double STRAIGHT_REACH = 6;

    private Stretch() {
    }

    /**
     * Whether the {@value #STRAIGHT_CELLS} cells of the way before the {@code i}th lie along a line (a block off it at
     * most, level within a block) reaching {@value #STRAIGHT_REACH} blocks: one coming along it sees the sleeper.
     */
    static boolean straight(List<Long> path, int i) {
        if (i < STRAIGHT_CELLS) {
            return false;
        }
        long end = path.get(i);
        long back = path.get(i - STRAIGHT_CELLS);
        double dx = CellKey.x(end) - CellKey.x(back);
        double dz = CellKey.z(end) - CellKey.z(back);
        double length = Math.hypot(dx, dz);
        if (length < STRAIGHT_REACH) {
            return false;
        }
        for (int k = i - STRAIGHT_CELLS; k <= i; k++) {
            long c = path.get(k);
            double off = Math.abs((CellKey.x(c) - CellKey.x(back)) * dz - (CellKey.z(c) - CellKey.z(back)) * dx)
                    / length;
            if (off > 1 || Math.abs(CellKey.y(c) - CellKey.y(end)) > 1) {
                return false;
            }
        }
        return true;
    }
}
