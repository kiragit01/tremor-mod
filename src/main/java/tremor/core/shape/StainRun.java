package tremor.core.shape;

/**
 * The oil running off a stained top that the ground lifts (a hill's copy, the hollow's ring): down each side face the
 * lift bares, from every black texel on the top's edge, a run of one to a few texels, ragged (each texel's own length,
 * from its place on the world's pixel grid, a little like its neighbour's), never longer than the side is bared
 * (rounded up: the first row as soon as it lifts at all, so no bright line of the side shows between the stain on two
 * copies lifted a little apart). It grows out of the edge texel by texel as the ground rises and draws back as it
 * sinks. Pure; any thread.
 */
public final class StainRun {
    /** The longest run (texels). */
    public static final int MOST = 5;

    private StainRun() {
    }

    /**
     * The run-off on side face {@code f} (a Direction ordinal, 2 to 5) of the block at (x, y, z) whose top is lifted
     * {@code lifted} blocks, into {@code rows[at..at+15]} (row 0 the bottom, bit u the texel across, as
     * {@link SwallowBlots#AXIS_U} runs); {@code top} the top face's ink as {@link SwallowStain#mask} lays it (row r the
     * texel along x, bit u along z). Returns the texels inked.
     */
    public static int side(int[] top, int topAt, int f, int x, int y, int z, double lifted, int[] rows, int at) {
        int bared = (int) Math.min(MOST, Math.ceil(lifted * 16 - 1e-9));
        int count = 0;
        for (int r = 0; r < 16; r++) {
            rows[at + r] = 0;
        }
        if (bared <= 0) {
            return 0;
        }
        for (int u = 0; u < 16; u++) {
            int r, bit, along, plane;
            switch (f) {
                case 2 -> { r = 15 - u; bit = 0; along = 16 * x + 15 - u; plane = z; }
                case 3 -> { r = u; bit = 15; along = 16 * x + u; plane = z + 1; }
                case 4 -> { r = 0; bit = u; along = 16 * z + u; plane = x; }
                case 5 -> { r = 15; bit = 15 - u; along = 16 * z + 15 - u; plane = x + 1; }
                default -> throw new IllegalArgumentException("not a side: " + f);
            }
            if ((top[topAt + r] >> bit & 1) == 0) {
                continue;
            }
            int length = Math.min(bared, length(along, plane, y, f));
            for (int k = 0; k < length; k++) {
                rows[at + 15 - k] |= 1 << u;
            }
            count += length;
        }
        return count;
    }

    /** A texel's own run (texels, 1 to {@link #MOST}): pairs of texels alike, each a texel more or less. */
    static int length(int along, int plane, int y, int f) {
        int pair = (int) (unit(along >> 1, plane, y, f) * MOST);
        int jitter = (int) (unit(along, plane, y, f + 8) * 3) - 1;
        return Math.max(1, Math.min(MOST, pair + jitter));
    }

    private static double unit(int a, int b, int c, int salt) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ c * 0x165667B19E3779F9L ^ salt * 0x27D4EB2F165667C5L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
