package tremor.entity;

import java.util.List;
import java.util.function.IntPredicate;

import tremor.core.math.VoxelPos;

/**
 * The rules of what a tremor builds up to a player out of reach ({@link PerchBuild}) that need no game, for tests:
 * the way out of what it built toward the player at whatever angle, and where a core not yet up ends when the player
 * leaves. Cells as {@link VoxelPos} packs (the same longs as the game's block positions).
 */
final class PerchRules {
    /** A pillar of the way leans a block aside from one layer to the next at this chance, at most this far. */
    static final double LEG_LEAN_CHANCE = 0.3;
    static final int LEG_LEAN_MAX = 2;

    private PerchRules() {
    }

    /**
     * A number in [0, 1) drawn from {@code key} (a cell) and {@code seed}: the same every time, unrelated cell to cell
     * (a {@code Random} seeded so gave cells one over the other the same: the shell came in stripes all the way up).
     */
    static double draw(long key, long seed) {
        long h = key ^ seed;
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return ((h ^ (h >>> 33)) >>> 11) * 0x1.0p-53;
    }

    /** The lowest layer over {@code footY} not yet whole ({@code filled}), at most {@code topY}: a cut core ends there. */
    static int cutTop(int footY, int topY, IntPredicate filled) {
        int top = footY + 1;
        while (top < topY && filled.test(top)) {
            top++;
        }
        return top;
    }

    /**
     * The way from {@code a} (not included) to {@code b}, however far and at whatever angle: a trunk straight slantwise
     * to it (the user: a very uneven pillar going at a slant toward where the player builds), up or down and across at
     * once, leaning a block aside now and then at {@value #LEG_LEAN_CHANCE} (at most {@value #LEG_LEAN_MAX} off the
     * straight line, back on it at {@code b}), every cell touching the one before it, into {@code out} (none twice).
     * Drawn from the cells and {@code seed}, so the same way again every time it is laid.
     */
    static void leg(long a, long b, long seed, List<Long> out) {
        int ax = VoxelPos.x(a), ay = VoxelPos.y(a), az = VoxelPos.z(a);
        int dx = VoxelPos.x(b) - ax, dy = VoxelPos.y(b) - ay, dz = VoxelPos.z(b) - az;
        int steps = Math.max(Math.abs(dy), Math.max(Math.abs(dx), Math.abs(dz)));
        int ox = 0, oz = 0, px = ax, py = ay, pz = az;
        for (int k = 1; k <= steps; k++) {
            double t = (double) k / steps;
            int bx = ax + (int) Math.round(dx * t), by = ay + (int) Math.round(dy * t);
            int bz = az + (int) Math.round(dz * t);
            double lean = draw(VoxelPos.pack(bx, by, bz), seed);
            if (lean < LEG_LEAN_CHANCE) {
                int way = (int) (lean / LEG_LEAN_CHANCE * 4);
                ox += way == 0 ? 1 : way == 1 ? -1 : 0;
                oz += way == 2 ? 1 : way == 3 ? -1 : 0;
            }
            int room = Math.min(LEG_LEAN_MAX, steps - k); // back on the line at the end
            ox = Math.max(-room, Math.min(room, ox));
            oz = Math.max(-room, Math.min(room, oz));
            int cx = bx + ox, cz = bz + oz;
            // A lean and a step the same way make two blocks: a cell between, so the trunk holds together.
            while (Math.abs(cx - px) > 1 || Math.abs(by - py) > 1 || Math.abs(cz - pz) > 1) {
                px += Integer.signum(cx - px);
                py += Integer.signum(by - py);
                pz += Integer.signum(cz - pz);
                add(VoxelPos.pack(px, py, pz), out);
            }
            add(VoxelPos.pack(cx, by, cz), out);
            px = cx;
            py = by;
            pz = cz;
        }
    }

    private static void add(long cell, List<Long> out) {
        if (!out.contains(cell)) {
            out.add(cell);
        }
    }
}
