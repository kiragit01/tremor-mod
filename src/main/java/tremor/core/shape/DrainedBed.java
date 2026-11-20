package tremor.core.shape;

/**
 * The shape of the wasteland's lake drained into the Depth's tunnels ({@code tremor.wasteland.WastelandScene.drain}):
 * where its oil still reaches, the three terraces of the bed it left, and how the last of it goes down once the player
 * is on the shore. Pure numbers, so they can be tested without the game.
 */
public final class DrainedBed {
    /** The drained oil reaches this share of its old reach ({@link #outer}). */
    public static final double SHARE = 0.55;
    /** Ticks the last of the oil holds at its first level (the cover lifts and the player climbs the fissure in them), then sinks over. */
    public static final int HOLD = 40, SINK_TICKS = 200;

    private DrainedBed() {
    }

    /**
     * How far the drained oil reaches from the hole at this angle (blocks), before each cell's fraying: a share of the
     * old reach, wandering on its own, so the new shore line does not copy the old one.
     */
    public static double outer(double angle, double phase) {
        return SHARE * PoolEdge.outer(angle, phase) + 2.5 * PoolEdge.ragged(angle, phase + 53, 3.1);
    }

    /**
     * What the drained lake is at a cell this far from the hole at this angle: 0 its oil, 1 the lowest terrace, 2 the
     * middle, 3 the upper; plus how far across its terrace the cell lies, 0 at its inner edge to nearly 1 at the step
     * up (each step wandering with the angle and fraying cell by cell, so no run of it is round).
     */
    public static double tide(double r, double angle, int x, int z, double phase) {
        double inner = outer(angle, phase) + (hash(x * 7, z * 3) - 0.5) * 1.6;
        if (r <= inner) {
            return 0;
        }
        double u = (r - inner) / Math.max(1, PoolEdge.outer(angle, phase) - inner);
        double first = 0.3 + 0.1 * PoolEdge.ragged(angle, phase + 67, 5.3) + (hash(z * 3, x * 7) - 0.5) * 0.07;
        double second = 0.64 + 0.1 * PoolEdge.ragged(angle, phase + 79, 4.1) + (hash(x * 11, z * 5) - 0.5) * 0.07;
        double v = u <= first ? 1 + u / first : u <= second ? 2 + (u - first) / (second - first)
                : 3 + Math.min(1, (u - second) / (1 - second));
        return Math.min(Math.min(v, Math.floor(v) + 0.999), 3.999);
    }

    /**
     * The bed's surface where each terrace begins, and the old shore's (eighths of a block over the bottom of the
     * lake's floor block): the oil's edge a block up, the old shore at the plain's top, five blocks up.
     */
    public static final int[] LEVELS = {8, 17, 27, 40};
    /** No two neighbouring columns of the bed differ by more than this many eighths: the plain's own rule. */
    public static final int STEP = 2;

    /**
     * The bed's surface at a cell of this {@link #tide} (eighths over the bottom of the lake's floor block): rising
     * across each terrace, gently over its inner half and a little quicker toward the next, so the terraces are there
     * to the eye without a step; the tide's fraying gives each cell a height of its own.
     */
    public static double height(double tide) {
        int kind = Math.max(1, Math.min(3, (int) tide));
        double t = Math.max(0, Math.min(1, tide - kind));
        double s = Math.max(0, Math.min(1, (t - 0.5) / 0.5));
        s = s * s * (3 - 2 * s);
        return LEVELS[kind - 1] + (LEVELS[kind] - LEVELS[kind - 1]) * (0.55 * t + 0.45 * s);
    }

    /**
     * Raises the cells of a square grid ({@code size} a side) until none stands more than {@code step} under a
     * neighbour: the bed's slopes made walkable from the old shore down. {@code MIN_VALUE} is no part of it; a fixed
     * cell (the oil, the old shore) is never raised but holds up its neighbours.
     */
    public static void relax(int[] h, boolean[] fixed, int size, int step) {
        // The highest first: each cell, once taken, holds up its neighbours to a step under it (one pass, exact).
        java.util.PriorityQueue<Long> queue = new java.util.PriorityQueue<>(java.util.Comparator.reverseOrder());
        for (int i = 0; i < h.length; i++) {
            if (h[i] != Integer.MIN_VALUE) {
                queue.add((long) h[i] << 32 | i);
            }
        }
        while (!queue.isEmpty()) {
            long top = queue.poll();
            int i = (int) top, at = (int) (top >> 32);
            if (at != h[i]) {
                continue; // raised since it was queued
            }
            int x = i % size;
            for (int j : new int[]{x > 0 ? i - 1 : -1, x < size - 1 ? i + 1 : -1, i - size, i + size}) {
                if (j >= 0 && j < h.length && !fixed[j] && h[j] != Integer.MIN_VALUE && at - step > h[j]) {
                    h[j] = at - step;
                    queue.add((long) h[j] << 32 | j);
                }
            }
        }
    }

    /**
     * The last of the oil's level (absolute height) this many ticks after the player came up, the bed at {@code lake}:
     * just under the upper terrace, sinking quick at first and slowing as it settles, to under its bed's top.
     */
    public static double level(int ticks, int lake) {
        double from = lake + 3.1, to = lake + 0.94;
        double u = Math.max(0, Math.min(1, (ticks - HOLD) / (double) SINK_TICKS));
        return from - (from - to) * (1 - (1 - u) * (1 - u));
    }

    /** A per-block hash, 0..1 (the wasteland scene's own). */
    public static double hash(int x, int z) {
        long h = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ 0x5DEECE66DL;
        h = (h ^ (h >>> 29)) * 0xBF58476D1CE4E5B9L;
        return ((h ^ (h >>> 32)) >>> 11) * 0x1.0p-53;
    }
}
