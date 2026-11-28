package tremor.core.shape;

/**
 * Painting a block's face in texels, 16 a side, for whatever lays its own pixels over the game's blocks (a lair's oil
 * and web, the hollow's flesh, the wasteland's stains): how a face lies in the block ({@link #ORIGIN}, {@link #AXIS_U},
 * {@link #AXIS_V}) and its inked texels turned into as few rectangles as can be ({@link #rects}). Named after the
 * swallow's paint it was first made for (its looks removed, 2026-11-28). Plain Java.
 */
public final class SwallowBlots {
    /** A face's corner and its two axes (u, then v), the first crossed with the second its outward normal, by Direction ordinal. */
    public static final int[][] ORIGIN = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, 0}, {1, 0, 1}};
    public static final int[][] AXIS_U = {{1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    public static final int[][] AXIS_V = {{0, 0, 1}, {1, 0, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}};
    /** Texels along a side of a face. */
    private static final int GRID = 16;

    private SwallowBlots() {
    }

    /**
     * The inked texels of {@code rows} (from {@code at}: 16 rows along v, bit u set for an inked texel) as few
     * rectangles, {u0, v0, u1, v1} each into {@code out}; the number of them. Clears the rows.
     */
    public static int rects(int[] rows, int at, int[] out) {
        int n = 0;
        for (int v = 0; v < GRID; v++) {
            while (rows[at + v] != 0 && n + 4 <= out.length) {
                int row = rows[at + v];
                int u0 = Integer.numberOfTrailingZeros(row);
                int u1 = u0 + Integer.numberOfTrailingZeros(~(row >>> u0));
                int bits = (1 << u1) - (1 << u0);
                int v1 = v + 1;
                while (v1 < GRID && (rows[at + v1] & bits) == bits) {
                    rows[at + v1] &= ~bits;
                    v1++;
                }
                rows[at + v] &= ~bits;
                out[n] = u0;
                out[n + 1] = v;
                out[n + 2] = u1;
                out[n + 3] = v1;
                n += 4;
            }
        }
        return n / 4;
    }
}
