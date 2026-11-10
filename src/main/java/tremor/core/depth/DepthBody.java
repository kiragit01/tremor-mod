package tremor.core.depth;

import java.util.Random;

/**
 * The body of the creature of the Depth (a prototype of 1.5.0) in its own space: a vast lumpy tube lying level along
 * {@code u} (the head end at {@code u = 0}, the tail at {@link #LENGTH}), {@code v} up and {@code w} across, cut into
 * cells of one block, each inside or outside. Its radius is {@link #RADIUS} along most of it, rounded off at the blunt
 * head, tapering along the long tail, with smooth lumps and broad ridges on it, and smooth (no lumps) where the eye is.
 * The same on every run: the noise comes from a fixed seed.
 * <p>
 * Only the cells of its skin are ever drawn, and only those near the camera, so the skin of every slice across the
 * body is worked out once ({@link #build}) and kept: the body never changes shape, it only moves.
 */
public final class DepthBody {
    public static final int LENGTH = 640;
    /** With its lumps never thinner than the farthest view tried (96 blocks) by a third: its edges are never seen. */
    public static final double RADIUS = 142;
    /** Where the head's rounding ends and where the tail begins to taper ({@code u}). */
    public static final double HEAD = 70, TAIL = 230;
    /**
     * The eye: its middle along the body, its width (blocks; its height is 7/12 of that) and the plane of skin cells
     * its lids lie in ({@code w} cell).
     */
    public static final double EYE_U = 75, EYE_WIDTH = 12;
    public static final int EYE_K = -142;
    /** Its side toward the player ({@code -w}, level): the angle {@code atan2(v, w)} of the eye's middle. */
    public static final double EYE_THETA = Math.PI;

    /** Faces of a cell open to the outside, as bits by the world's direction ordinals (down, up, north, south, west, east). */
    public static final int DOWN = 1, UP = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32;

    private static final int WAVES = 22;
    private static final double[] AMP = new double[WAVES], FREQ = new double[WAVES], PHASE = new double[WAVES];
    private static final int[] TURNS = new int[WAVES];
    /** The most the lumps and ridges can add to the radius (blocks). */
    private static final double BUMPS;

    static {
        Random random = new Random(0xDE9741L);
        double sum = 0;
        for (int n = 0; n < WAVES; n++) {
            boolean small = n >= 14;
            // Broad lumps first (tens to a couple of hundred blocks across), then a few smaller ones over them.
            AMP[n] = small ? 0.6 + random.nextDouble() * 0.6 : 3.2 / (1 + n * 0.22) * (0.6 + random.nextDouble() * 0.8);
            double wave = small ? 10 + random.nextDouble() * 18 : 34 + random.nextDouble() * 170;
            FREQ[n] = 2 * Math.PI / wave * (random.nextBoolean() ? 1 : -1);
            TURNS[n] = small ? 35 + random.nextInt(45) : 3 + random.nextInt(30);
            PHASE[n] = random.nextDouble() * 2 * Math.PI;
            sum += AMP[n];
        }
        BUMPS = sum + 2.6 + 2.0;
    }

    private DepthBody() {
    }

    /** The body's radius along it before the lumps: rounded at the head, full, then tapering to nothing at the tail. */
    public static double base(double u) {
        if (u <= 0 || u >= LENGTH) {
            return 0;
        }
        if (u < HEAD) {
            double a = 1 - u / HEAD;
            return RADIUS * Math.sqrt(1 - a * a);
        }
        if (u <= TAIL) {
            return RADIUS;
        }
        return RADIUS * Math.pow(1 - (u - TAIL) / (LENGTH - TAIL), 1.3);
    }

    /** 1 over the eye and a little round it, 0 farther: the skin is smooth there, for the eye to open in. */
    public static double eyeMask(double u, double theta) {
        double turn = Math.abs(Math.IEEEremainder(theta - EYE_THETA, 2 * Math.PI));
        double d = Math.hypot(u - EYE_U, RADIUS * turn);
        double t = Math.max(0, Math.min(1, (22 - d) / 10));
        return t * t * (3 - 2 * t);
    }

    /**
     * Half the height of the eye's almond window {@code a} blocks along the body from its middle, for an eye
     * {@code width} wide; 0 or less outside it.
     */
    public static double eyeHalf(double a, double width) {
        double x = 2 * a / width;
        return width * 7 / 24 * (1 - x * x);
    }

    /** The radius of the surface at {@code u} and angle {@code theta = atan2(v, w)} (blocks). */
    public static double radius(double u, double theta) {
        double base = base(u);
        if (base <= 0) {
            return 0;
        }
        double lumps = 0;
        for (int n = 0; n < WAVES; n++) {
            lumps += AMP[n] * Math.sin(FREQ[n] * u + TURNS[n] * theta + PHASE[n]);
        }
        // Broad ridges ringing the body, a little wavy, and a few long ones down its length.
        double ring = 0.5 + 0.5 * Math.sin(2 * Math.PI * u / 37 + 0.8 * Math.sin(3 * theta + u / 90));
        double along = 0.5 + 0.5 * Math.sin(7 * theta + u / 60);
        lumps += 2.6 * ring * ring * ring + 2.0 * Math.pow(along, 4);
        return base + lumps * (base / RADIUS) * (1 - eyeMask(u, theta));
    }

    /** Whether the cell {@code (i, j, k)} (its middle at {@code (i, j, k) + 0.5}) is inside the body. */
    public static boolean inside(int i, int j, int k) {
        double v = j + 0.5, w = k + 0.5;
        return Math.hypot(v, w) < radius(i + 0.5, Math.atan2(v, w));
    }

    /** How far {@code (u, v, w)} is outside the surface, across the body (negative inside); far ends aside. */
    public static double outside(double u, double v, double w) {
        return Math.hypot(v, w) - radius(u, Math.atan2(v, w));
    }

    // ---- the skin, slice by slice ----

    /** Half the side of the square every slice's cells lie in. */
    static final int HALF = (int) Math.ceil(RADIUS + BUMPS) + 2;
    private static final int SIDE = 2 * HALF;
    private static final int BINS = 2048;

    /** A skin cell packed into an int: {@code j} and {@code k} (offset by 512, ten bits each) and its open faces. */
    public static int pack(int j, int k, int open) {
        return (j + 512) | (k + 512) << 10 | open << 20;
    }

    public static int j(int packed) {
        return (packed & 0x3FF) - 512;
    }

    public static int k(int packed) {
        return (packed >>> 10 & 0x3FF) - 512;
    }

    public static int open(int packed) {
        return packed >>> 20 & 0x3F;
    }

    /**
     * Every slice's skin ({@code [i][0]}: cells inside with a face open to the outside, and those faces) and the layer
     * under it ({@code [i][1]}: cells inside touching a skin cell, open faces 0), for {@code i} in {@code [0, LENGTH)}.
     * A second or so of work, done once.
     */
    public static int[][][] build() {
        int[][][] slices = new int[LENGTH][][];
        boolean[][] in = new boolean[5][];
        boolean[][] skin = new boolean[3][];
        // in[2] is slice i, in[0..4] slices i-2..i+2; skin[1] is slice i, skin[0..2] slices i-1..i+1.
        for (int s = 0; s < 5; s++) {
            in[s] = grid(s - 4);
        }
        for (int s = 0; s < 3; s++) {
            skin[s] = new boolean[SIDE * SIDE];
        }
        for (int i = -1; i <= LENGTH; i++) {
            // Shift the windows on by a slice: in[] now holds i-2..i+2, skin[] i-1..i+1.
            System.arraycopy(in, 1, in, 0, 4);
            in[4] = grid(i + 2);
            boolean[] oldest = skin[0];
            System.arraycopy(skin, 1, skin, 0, 2);
            skin[2] = oldest;
            markSkin(in[2], in[3], in[4], skin[2]);
            if (i >= 0 && i < LENGTH) {
                slices[i] = new int[][]{collectSkin(in[1], in[2], in[3]), collectUnder(in[2], skin)};
            }
        }
        return slices;
    }

    /** The cells of slice {@code i} inside the body, as a grid over the square of side {@link #SIDE}. */
    private static boolean[] grid(int i) {
        boolean[] g = new boolean[SIDE * SIDE];
        if (i < 0 || i >= LENGTH) {
            return g;
        }
        double u = i + 0.5;
        double[] r = new double[BINS + 1];
        double min = Double.MAX_VALUE, max = 0;
        for (int b = 0; b <= BINS; b++) {
            r[b] = radius(u, -Math.PI + 2 * Math.PI * b / BINS);
            min = Math.min(min, r[b]);
            max = Math.max(max, r[b]);
        }
        double min2 = (min - 0.01) * (min - 0.01), max2 = max * max;
        for (int a = 0; a < SIDE; a++) {
            double v = a - HALF + 0.5;
            for (int b = 0; b < SIDE; b++) {
                double w = b - HALF + 0.5, r2 = v * v + w * w;
                if (r2 < min2) {
                    g[a * SIDE + b] = true;
                } else if (r2 < max2) {
                    double f = (Math.atan2(v, w) + Math.PI) / (2 * Math.PI) * BINS;
                    int bin = Math.min(BINS - 1, (int) f);
                    double t = f - bin;
                    g[a * SIDE + b] = Math.sqrt(r2) < r[bin] + (r[bin + 1] - r[bin]) * t;
                }
            }
        }
        return g;
    }

    private static boolean at(boolean[] g, int a, int b) {
        return a >= 0 && b >= 0 && a < SIDE && b < SIDE && g[a * SIDE + b];
    }

    /** The open faces of cell {@code (a, b)} of the middle slice, given the slices before ({@code -u}) and after it. */
    private static int open(boolean[] before, boolean[] mid, boolean[] after, int a, int b) {
        int open = 0;
        if (!at(mid, a - 1, b)) open |= DOWN;
        if (!at(mid, a + 1, b)) open |= UP;
        if (!at(mid, a, b - 1)) open |= NORTH;
        if (!at(mid, a, b + 1)) open |= SOUTH;
        // The body's u runs against the world's x: a cell's +u neighbour lies west of it.
        if (!at(after, a, b)) open |= WEST;
        if (!at(before, a, b)) open |= EAST;
        return open;
    }

    private static void markSkin(boolean[] before, boolean[] mid, boolean[] after, boolean[] into) {
        for (int c = 0; c < SIDE * SIDE; c++) {
            into[c] = mid[c] && open(before, mid, after, c / SIDE, c % SIDE) != 0;
        }
    }

    private static int[] collectSkin(boolean[] before, boolean[] mid, boolean[] after) {
        int[] out = new int[64];
        int n = 0;
        for (int c = 0; c < SIDE * SIDE; c++) {
            if (!mid[c]) {
                continue;
            }
            int open = open(before, mid, after, c / SIDE, c % SIDE);
            if (open != 0) {
                if (n == out.length) {
                    out = java.util.Arrays.copyOf(out, n * 2);
                }
                out[n++] = pack(c / SIDE - HALF, c % SIDE - HALF, open);
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    private static int[] collectUnder(boolean[] mid, boolean[][] skin) {
        int[] out = new int[64];
        int n = 0;
        boolean[] s = skin[1];
        for (int c = 0; c < SIDE * SIDE; c++) {
            if (!mid[c] || s[c]) {
                continue;
            }
            int a = c / SIDE, b = c % SIDE;
            if (at(s, a - 1, b) || at(s, a + 1, b) || at(s, a, b - 1) || at(s, a, b + 1) || skin[0][c] || skin[2][c]) {
                if (n == out.length) {
                    out = java.util.Arrays.copyOf(out, n * 2);
                }
                out[n++] = pack(a - HALF, b - HALF, 0);
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }
}
