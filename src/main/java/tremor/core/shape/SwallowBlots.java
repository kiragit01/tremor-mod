package tremor.core.shape;

/**
 * The swallow's paint as free blots (the user, 2026-11-13: "square and oblong blots, at random, not tied to particular
 * blocks"): one pixel grid over the whole hill, 16 texels to a block, on which squares and oblongs of many sizes land
 * at hashed places, from a few texels to two blocks or so across, crossing block edges freely, each growing from one
 * texel to its whole size and overlapping the others until all is covered. A blot is a box in that grid (three axes), so
 * one that lies over an edge paints both faces there. The grid is the hill's own, unraised: a copy {@code k} below the
 * top of its column paints as the voxel {@code k} below the column, so the copies side by side take up their
 * neighbours' blots wherever the hill has carried them. Each blot comes at its own time, by its own place and chance
 * ({@link SwallowInside#progress}) and an order of its own, so it never comes as a front. The paint heals the way it
 * came, the blots shrinking back to their first texel. {@link #BLOCKS}, the face-by-face dabs before
 * ({@link SwallowInside#dabs}), stays to compare. Plain Java; every number provisional.
 */
public final class SwallowBlots {
    /** The dabs cut face by face; the free blots on one grid. */
    public static final int BLOCKS = 0, FREE = 1;
    public static final String[] NAMES = {"blocks", "free"};
    /** A face's corner and its two axes (u, then v), the first crossed with the second its outward normal, by Direction ordinal. */
    public static final int[][] ORIGIN = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, 0}, {1, 0, 1}};
    public static final int[][] AXIS_U = {{1, 0, 0}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
    public static final int[][] AXIS_V = {{0, 0, 1}, {1, 0, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}};
    private static final int GRID = SwallowInside.GRID;
    /**
     * The blots of each size: one to a cell of these many texels a side, its size along each axis 0.4 to 1.5 of that
     * (a third of them square), anywhere in its cell.
     */
    private static final int[] CELLS = {26, 13, 6};
    /**
     * Last, small squares on a grid of their own, half a cell off the block's, that fill whatever the others left
     * (so all is covered at the end), coming late in the share {@link #FILL_ORDER} of the way.
     */
    private static final int FILL = 4, FILL_OFF = 2;
    private static final double FILL_ORDER = 0.5;
    /** The share of the way a blot takes to grow from its first texel to its whole size; all come before 1 - this. */
    private static final double GROW = 0.3;

    private SwallowBlots() {
    }

    /**
     * The blots that can touch face {@code f} (Direction ordinal) of the voxel {@code (x, y, z)}, and how its texels
     * lie in the grid. Worth keeping: it is the same every frame.
     */
    public static Face face(int x, int y, int z, int f) {
        int[] v = {x, y, z};
        // The face's span in the grid along each axis: 16 texels across it, one along its normal.
        int[] lo = new int[3], hi = new int[3];
        Face face = new Face();
        for (int i = 0; i < 3; i++) {
            int base = GRID * (v[i] + ORIGIN[f][i]);
            if (AXIS_U[f][i] != 0) {
                face.uAxis = i;
                face.uSign = AXIS_U[f][i];
                face.uBase = base;
            } else if (AXIS_V[f][i] != 0) {
                face.vAxis = i;
                face.vSign = AXIS_V[f][i];
                face.vBase = base;
            }
            if (AXIS_U[f][i] < 0 || AXIS_V[f][i] < 0) {
                lo[i] = base - GRID;
                hi[i] = base;
            } else if (AXIS_U[f][i] > 0 || AXIS_V[f][i] > 0) {
                lo[i] = base;
                hi[i] = base + GRID;
            } else {
                lo[i] = base;
                hi[i] = base + 1;
                face.plane = base;
            }
        }
        int[] box = new int[9];
        double[] meta = new double[4];
        for (int level = 0; level <= CELLS.length; level++) {
            int cell = level < CELLS.length ? CELLS[level] : FILL;
            int off = level < CELLS.length ? 0 : FILL_OFF;
            int reach = level < CELLS.length ? cell + cell * 3 / 4 + 2 : 0;
            int[] c0 = new int[3], c1 = new int[3];
            for (int i = 0; i < 3; i++) {
                c0[i] = Math.floorDiv(lo[i] - off - reach, cell);
                c1[i] = Math.floorDiv(hi[i] - 1 - off + reach, cell);
            }
            for (int cx = c0[0]; cx <= c1[0]; cx++) {
                for (int cy = c0[1]; cy <= c1[1]; cy++) {
                    for (int cz = c0[2]; cz <= c1[2]; cz++) {
                        blot(level, cell, off, cx, cy, cz, box, meta);
                        if (box[0] < hi[0] && box[3] > lo[0] && box[1] < hi[1] && box[4] > lo[1] && box[2] < hi[2]
                                && box[5] > lo[2]) {
                            face.add(box, meta);
                        }
                    }
                }
            }
        }
        return face;
    }

    /**
     * Inks the face's texels the blots cover now into {@code rows} from {@code at} on (16 rows along v, bit u set for
     * an inked texel) and returns how many are inked. Each blot is as far as {@link SwallowInside#progress} and
     * {@link SwallowInside#raised} say for its middle and its chance ({@code peak} the highest the hill has raised the
     * face's column, {@code focusX, focusZ} the swallowed player's feet), at most {@code cap}.
     */
    public static int mask(Face face, int inside, double seconds, double focusX, double focusZ, double peak,
                           double cap, int[] rows, int at) {
        java.util.Arrays.fill(rows, at, at + GRID, 0);
        int[] b = face.box;
        double[] m = face.meta;
        int[] grown = new int[6];
        for (int n = 0; n < face.n; n++) {
            double distance = Math.hypot(m[4 * n + 2] - focusX, m[4 * n + 3] - focusZ), chance = m[4 * n + 1];
            double p = Math.min(cap, Math.max(SwallowInside.progress(inside, seconds, distance, chance),
                    SwallowInside.raised(inside, peak, distance, chance)));
            double g = (p - m[4 * n]) / GROW;
            if (g <= 0) {
                continue;
            }
            g = Math.min(1, g);
            int o = 9 * n;
            for (int i = 0; i < 3; i++) {
                int lo = b[o + i], hi = b[o + 3 + i], s = b[o + 6 + i];
                grown[i] = s - (int) Math.round(g * (s - lo));
                grown[3 + i] = s + 1 + (int) Math.round(g * (hi - 1 - s));
            }
            int u0 = local(face.uSign, face.uBase, grown[face.uAxis], grown[3 + face.uAxis], false);
            int u1 = local(face.uSign, face.uBase, grown[face.uAxis], grown[3 + face.uAxis], true);
            int v0 = local(face.vSign, face.vBase, grown[face.vAxis], grown[3 + face.vAxis], false);
            int v1 = local(face.vSign, face.vBase, grown[face.vAxis], grown[3 + face.vAxis], true);
            int normal = 3 - face.uAxis - face.vAxis;
            if (u0 >= u1 || v0 >= v1 || face.plane < grown[normal] || face.plane >= grown[3 + normal]) {
                continue;
            }
            int bits = (1 << u1) - (1 << u0);
            for (int v = v0; v < v1; v++) {
                rows[at + v] |= bits;
            }
        }
        int count = 0;
        for (int v = 0; v < GRID; v++) {
            count += Integer.bitCount(rows[at + v]);
        }
        return count;
    }

    /**
     * The inked texels of {@code rows} (from {@code at}) as few rectangles, {u0, v0, u1, v1} each into {@code out}
     * as {@link SwallowInside#dabs} writes them; the number of them. Clears the rows.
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

    /** The texels along a face's axis that the grid's span {@code [lo, hi)} covers, its first or (with {@code end}) its end, within the face. */
    private static int local(int sign, int base, int lo, int hi, boolean end) {
        int a = sign > 0 ? lo - base : base - hi, b = sign > 0 ? hi - base : base - lo;
        return Math.max(0, Math.min(GRID, end ? b : a));
    }

    /**
     * The blot of a cell: its box in the grid {x0, y0, z0, x1, y1, z1}, the texel it grows from {sx, sy, sz}, and
     * {order, chance, middle x, middle z (blocks)}.
     */
    private static void blot(int level, int cell, int off, int cx, int cy, int cz, int[] box, double[] meta) {
        long h = mix(cx * 0x9E3779B97F4A7C15L ^ cy * 0xC2B2AE3D27D4EB4FL ^ cz * 0x165667B19E3779F9L ^ level * 0x27D4EB2FL);
        int[] c = {cx, cy, cz};
        if (level >= CELLS.length) {
            for (int i = 0; i < 3; i++) {
                box[i] = c[i] * cell + off;
                box[3 + i] = box[i] + cell;
            }
            meta[0] = FILL_ORDER + (1 - GROW - FILL_ORDER) * unit(h, 1);
        } else {
            boolean square = unit(h, 2) < 0.33;
            int side = size(cell, unit(h, 3));
            for (int i = 0; i < 3; i++) {
                int s = square ? side : size(cell, unit(h, 4 + i));
                int middle = c[i] * cell + (int) (unit(h, 7 + i) * cell);
                box[i] = middle - s / 2;
                box[3 + i] = box[i] + s;
            }
            meta[0] = (1 - GROW) * unit(h, 1);
        }
        for (int i = 0; i < 3; i++) {
            box[6 + i] = box[i] + (int) (unit(h, 10 + i) * (box[3 + i] - box[i]));
        }
        meta[1] = unit(h, 13);
        meta[2] = (box[0] + box[3]) / (2.0 * GRID);
        meta[3] = (box[2] + box[5]) / (2.0 * GRID);
    }

    private static int size(int cell, double r) {
        return Math.max(2, (int) Math.round(cell * (0.4 + 1.1 * r)));
    }

    private static double unit(long h, int salt) {
        return (mix(h + salt * 0x632BE59BD9B4E019L) >>> 11) * 0x1.0p-53;
    }

    private static long mix(long h) {
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 31);
    }

    /** The blots that can touch one face, and how its texels lie in the grid ({@link #face}). */
    public static final class Face {
        /** Each axis of the face in the grid (0..2), which way it runs and where its corner is; its normal's place. */
        int uAxis, uSign, uBase, vAxis, vSign, vBase, plane, n;
        int[] box = new int[9 * 16];
        double[] meta = new double[4 * 16];

        void add(int[] b, double[] m) {
            if (9 * (n + 1) > box.length) {
                box = java.util.Arrays.copyOf(box, box.length * 2);
                meta = java.util.Arrays.copyOf(meta, meta.length * 2);
            }
            System.arraycopy(b, 0, box, 9 * n, 9);
            System.arraycopy(m, 0, meta, 4 * n, 4);
            n++;
        }
    }
}
