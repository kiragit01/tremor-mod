package tremor.core.shape;

/**
 * The oil running off a stained face that a copy carries out past the block beside it (a hill's top, the hollow's ring,
 * a lair's breathing wall): down the side the copy bares there, from every black texel on that edge of the face, a run
 * of one to a few texels, ragged (each texel's own length, from its place on the world's pixel grid, a little like its
 * neighbour's along the edge), never longer than the side is bared (rounded up: the first row as soon as it stands out
 * at all, so no bright line of the side shows between the stain on two copies lifted a little apart). It grows out of
 * the edge texel by texel as the ground rises and draws back as it sinks. Pure; any thread.
 */
public final class StainRun {
    /** The longest run (texels). */
    public static final int MOST = 5;

    private StainRun() {
    }

    /**
     * The runs from edge {@code e} of face {@code f} (a Direction ordinal) of the block at (x, y, z) whose copy stands
     * {@code bared} blocks out past the block beside it there: into {@code lengths[0..15]} the run (texels) from each
     * texel along the edge, 0 where that texel of the face is clean. {@code rows[at..at+15]} is the face's ink (row v
     * along {@link SwallowBlots#AXIS_V}, bit u along {@link SwallowBlots#AXIS_U}). Edges: 0 at u = 0, 1 at u = 15, 2 at
     * v = 0, 3 at v = 15; along edges 0 and 1 the texels go by v, along 2 and 3 by u. Returns the texels inked.
     */
    public static int edge(int[] rows, int at, int f, int e, int x, int y, int z, double bared, int[] lengths) {
        int most = (int) Math.min(MOST, Math.ceil(bared * 16 - 1e-9));
        int[] o = SwallowBlots.ORIGIN[f], a = SwallowBlots.AXIS_U[f], b = SwallowBlots.AXIS_V[f];
        int[] along = e < 2 ? b : a;
        int axis = along[0] != 0 ? 0 : along[1] != 0 ? 1 : 2;
        int count = 0;
        for (int t = 0; t < 16; t++) {
            int u = e == 0 ? 0 : e == 1 ? 15 : t, v = e == 2 ? 0 : e == 3 ? 15 : t;
            if (most <= 0 || (rows[at + v] >> u & 1) == 0) {
                lengths[t] = 0;
                continue;
            }
            int length = Math.min(most, length(pixel(x, o[0], a[0], b[0], u, v), pixel(y, o[1], a[1], b[1], u, v),
                    pixel(z, o[2], a[2], b[2], u, v), axis, 4 * f + e));
            lengths[t] = length;
            count += length;
        }
        return count;
    }

    /** The world's pixel (a sixteenth of a block) of texel (u, v) of a face along one axis of the world. */
    static int pixel(int block, int origin, int a, int b, int u, int v) {
        return 16 * (block + origin) + Math.floorDiv(a * (2 * u + 1) + b * (2 * v + 1), 2);
    }

    /** A texel's own run (texels, 1 to {@link #MOST}): pairs of texels along the edge alike, each a texel more or less. */
    static int length(int px, int py, int pz, int along, int salt) {
        int pair = (int) (unit(along == 0 ? px >> 1 : px, along == 1 ? py >> 1 : py, along == 2 ? pz >> 1 : pz, salt)
                * MOST);
        int jitter = (int) (unit(px, py, pz, salt + 64) * 3) - 1;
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
