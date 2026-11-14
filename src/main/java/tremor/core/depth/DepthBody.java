package tremor.core.depth;

import java.util.Random;

/**
 * The body of the creature of the Depth (a prototype of 1.5.0) in its own space: the moray the owner chose among the
 * forms (2026-11-13), at the trial's size, lying level along {@code u} (the head end at {@code u = 0}, the tail at
 * {@link #LENGTH}), {@code v} up and {@code w} across, cut into cells of one block, each inside or outside. A broad
 * round head, blunt in front where the maw opens, {@link #RADIUS} round where it is fullest; behind it the head narrows
 * into the neck and the long body, taller than wide; a ragged crest of torn plates leaning back runs along its back and
 * another under the tail; behind the head it lies in an easy curve toward the eye's side ({@link #centerW}); the tail
 * narrows to its end and ends torn, its last blocks sticking out every way, not yet come loose ({@link DepthTail} has
 * those that have). Smooth lumps and broad
 * ridges all over it, and smooth (no lumps) where the eye is. The same on every run: the noise comes from fixed seeds.
 * <p>
 * Only the cells of its skin are ever drawn, and only those near the camera, so the skin of every slice across the
 * body is worked out once ({@link #build}) and kept: the body never changes shape, it only moves.
 */
public final class DepthBody {
    public static final int LENGTH = 800;
    /**
     * The head where it is fullest: with its lumps never thinner than the farthest view tried (96 blocks) by a third,
     * so beside it its edges are never seen.
     */
    public static final double RADIUS = 142;
    /** Where the head's rounding ends and where its full breadth ends, narrowing into the neck ({@code u}). */
    public static final double HEAD = 70, NECK = 140;
    /**
     * The body behind the neck from {@code BODY} on: its half height (never nearer the middle of its side than the
     * farthest view tried, lumps and all, so its top and bottom are never seen from beside it) and half width; and
     * where the tail begins to narrow.
     */
    public static final double BODY_V = 112, BODY_W = 92, BODY = 260, TAIL = 520;
    /** The tail's end: the half height and half width it narrows to, and how far back its end is torn at most. */
    static final double END_V = 8, END_W = 4, TORN = 24;
    /** How much of its narrowing behind the head the body's line curls toward the eye's side ({@code -w}). */
    static final double CURL = 0.95;
    /** The crest's plates at their tallest (a share of the half height they stand on) and where it starts. */
    static final double CREST_MOST = 0.75, CREST_FROM = 165, KEEL_FROM = 420;
    /** Over the tail's last stretch its blocks stick out, up to this far at its end. */
    static final double FRAY = 70, FRAY_MOST = 7;
    /**
     * The eye: its middle along the body, its width (blocks; its height is 7/12 of that) and the plane of skin cells
     * its lids lie in ({@code w} cell).
     */
    public static final double EYE_U = 75, EYE_WIDTH = 13;
    public static final int EYE_K = -142;
    /** Its side toward the player ({@code -w}, level): the angle {@code atan2(v, w)} of the eye's middle. */
    public static final double EYE_THETA = Math.PI;

    /** Faces of a cell open to the outside, as bits by the world's direction ordinals (down, up, north, south, west, east). */
    public static final int DOWN = 1, UP = 2, NORTH = 4, SOUTH = 8, WEST = 16, EAST = 32;

    private static final int WAVES = 22;
    /**
     * How much of their old height the broad lumps keep: the hide was blistered, its hills bulging now strongly and now
     * weakly, so that some poked at the swimmer while others passed far off (the owner, 2026-11-14); now it is ragged in
     * smaller, more even lumps and the flank goes by at a steady distance.
     */
    private static final double BROAD = 0.3;
    private static final double[] AMP = new double[WAVES], FREQ = new double[WAVES], PHASE = new double[WAVES];
    private static final int[] TURNS = new int[WAVES];
    /** The ridges' heights: round the body and along it (blocks). */
    private static final double RING = 1.0, ALONG = 0.8;
    /** The most the lumps and ridges can add to the radius (blocks). */
    private static final double BUMPS;

    static {
        Random random = new Random(0xDE9741L);
        double sum = 0;
        for (int n = 0; n < WAVES; n++) {
            boolean small = n >= 14;
            // Broad lumps first (tens to a couple of hundred blocks across), then a few smaller ones over them.
            AMP[n] = small ? 0.45 + random.nextDouble() * 0.45
                    : BROAD * 3.2 / (1 + n * 0.22) * (0.6 + random.nextDouble() * 0.8);
            double wave = small ? 10 + random.nextDouble() * 18 : 34 + random.nextDouble() * 170;
            FREQ[n] = 2 * Math.PI / wave * (random.nextBoolean() ? 1 : -1);
            TURNS[n] = small ? 35 + random.nextInt(45) : 3 + random.nextInt(30);
            PHASE[n] = random.nextDouble() * 2 * Math.PI;
            sum += AMP[n];
        }
        BUMPS = sum + RING + ALONG;
    }

    /**
     * The crest's plates along the back ({@code +v}) and under the tail ({@code -v}), each: its start along the body,
     * its length, its height as a share of the half height there, its half thickness as a share of the body's, how far
     * off the middle line it stands, its seed, and which side (1 up, -1 down).
     */
    private static final double[][] PLATES;
    /** The plate over each whole {@code u} of the back and of the belly (an index into {@link #PLATES}, or -1). */
    private static final int[] TOP = new int[LENGTH + 1], UNDER = new int[LENGTH + 1];

    static {
        java.util.List<double[]> plates = new java.util.ArrayList<>();
        java.util.Arrays.fill(TOP, -1);
        java.util.Arrays.fill(UNDER, -1);
        for (int side = 1; side >= -1; side -= 2) {
            Random random = new Random(side > 0 ? 0xC2E57L : 0x4EE1L);
            double u = side > 0 ? CREST_FROM : KEEL_FROM;
            while (u < LENGTH - 12) {
                double length = 14 + 18 * random.nextDouble();
                // Lower behind the head, tallest along the body; under the tail lower still.
                double rise = side > 0 ? 0.35 + 0.65 * smooth((u - CREST_FROM) / 140) : 0.6;
                double tall = (0.35 + 0.4 * random.nextDouble()) * rise;
                plates.add(new double[]{u, length, tall, 0.06 + 0.03 * random.nextDouble(),
                        (random.nextDouble() - 0.5) * 5, plates.size(), side});
                int[] over = side > 0 ? TOP : UNDER;
                for (int n = (int) Math.ceil(u); n <= Math.min(LENGTH, u + length); n++) {
                    over[n] = plates.size() - 1;
                }
                u += length + 3 + 9 * random.nextDouble();
            }
        }
        PLATES = plates.toArray(new double[0][]);
    }

    private DepthBody() {
    }

    private static double smooth(double x) {
        double t = Math.max(0, Math.min(1, x));
        return t * t * (3 - 2 * t);
    }

    /** The body's half height along it before the lumps: the round head, the neck, the body, the narrowing tail. */
    public static double halfV(double u) {
        return half(u, BODY_V, END_V, 1.2);
    }

    /** The body's half width along it before the lumps; the tail narrows faster across than up, a blade. */
    public static double halfW(double u) {
        return half(u, BODY_W, END_W, 2);
    }

    private static double half(double u, double body, double end, double power) {
        if (u <= 0 || u >= LENGTH) {
            return 0;
        }
        if (u < HEAD) {
            double a = 1 - u / HEAD;
            return RADIUS * Math.sqrt(1 - a * a);
        }
        if (u <= NECK) {
            return RADIUS;
        }
        if (u < BODY) {
            return RADIUS + (body - RADIUS) * smooth((u - NECK) / (BODY - NECK));
        }
        if (u <= TAIL) {
            return body;
        }
        // Easing into the narrowing (no crease where it starts), down to the end's size.
        double s = (u - TAIL) / (LENGTH - TAIL);
        return end + (body - end) * Math.pow(1 - s, power) * (1 + power * s);
    }

    /**
     * How far the body's line lies toward {@code -w} (the eye's side) at {@code u}: none along the head, then by most
     * of what the body has narrowed from the head's breadth, so the flank on that side runs on nearly as the head's
     * does and the narrower body and the tail's end pass within sight of whoever the head passed (every slice follows
     * the head's path, {@link DepthSpine}; the first frame passes the player on that side). Seen from above the body
     * lies in an easy curve away from the head.
     */
    public static double centerW(double u) {
        return u <= NECK ? 0 : -CURL * (RADIUS - halfW(u));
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

    /**
     * The radius of the surface at {@code u} and angle {@code theta = atan2(v, w - centerW(u))}, from the body's line
     * (blocks); 0 where there is none (past the ends, and where the tail's end is torn).
     */
    public static double radius(double u, double theta) {
        double hv = halfV(u), hw = halfW(u), c = Math.cos(theta), s = Math.sin(theta);
        // Noise round the end taken on a circle, so it is the same whichever turn the angle is given in.
        if (hv <= 0 || u > LENGTH - TORN && u > LENGTH - TORN * DepthLook.noise3(c * 2.2 + 9, s * 2.2, 0.5, 71)) {
            return 0;
        }
        double cw = c / hw, sv = s / hv;
        double base = 1 / Math.sqrt(cw * cw + sv * sv);
        double lumps = 0;
        for (int n = 0; n < WAVES; n++) {
            lumps += AMP[n] * Math.sin(FREQ[n] * u + TURNS[n] * theta + PHASE[n]);
        }
        // Low ridges ringing the body, a little wavy, and a few long ones down its length.
        double ring = 0.5 + 0.5 * Math.sin(2 * Math.PI * u / 37 + 0.8 * Math.sin(3 * theta + u / 90));
        double along = 0.5 + 0.5 * Math.sin(7 * theta + u / 60);
        lumps += RING * ring * ring * ring + ALONG * Math.pow(along, 4);
        double r = base + lumps * Math.min(1, Math.sqrt(hv * hw) / RADIUS) * (1 - eyeMask(u, theta));
        if (u > LENGTH - FRAY) {
            // The end: its last blocks stick out every way, more toward the tip, never in a pattern.
            double q = (u - LENGTH + FRAY) / FRAY, jut = DepthLook.noise3(u / 2.6, c * 3.1, s * 3.1, 72);
            r += FRAY_MOST * q * q * Math.max(0, jut - 0.45) / 0.55;
        }
        return Math.max(r, plate(s > 0 ? TOP : UNDER, u, c, s, hv, hw, r));
    }

    /**
     * The radius a plate of the crest gives at {@code u} round {@code (c, s)} (the angle's cosine and sine), standing on
     * the back or the belly of half height {@code hv} and half width {@code hw}; 0 off every plate. Each leans back: it
     * rises slowly from its front to its top seven tenths along and drops steeply behind; its top torn.
     */
    private static double plate(int[] over, double u, double c, double s, double hv, double hw, double r) {
        int at = u < 0 || u > LENGTH ? -1 : over[(int) Math.floor(u)];
        if (at < 0) {
            return 0;
        }
        double[] p = PLATES[at];
        double x = (u - p[0]) / p[1];
        if (x <= 0 || x >= 1) {
            return 0;
        }
        double rise = x < 0.7 ? Math.pow(x / 0.7, 0.7) : (1 - x) / 0.3;
        double torn = 0.68 + 0.32 * DepthLook.noise3(u / 5, p[5] * 7.1, 0, 73);
        double top = hv * (1 + p[2] * rise * torn);
        // Its thickness across, on the body's middle line or a little off it, its sides steep but not cut.
        double half = Math.max(1.6, p[3] * Math.max(hw, 0.35 * BODY_W)), off = top * c - p[4];
        double k = Math.max(0, Math.min(1, (half - Math.abs(off)) / 1.2 + 0.5));
        return k <= 0 || Math.abs(s) < 0.5 ? 0 : r + (top - r) * k;
    }

    /** Whether the cell {@code (i, j, k)} (its middle at {@code (i, j, k) + 0.5}) is inside the body. */
    public static boolean inside(int i, int j, int k) {
        return outside(i + 0.5, j + 0.5, k + 0.5) < 0;
    }

    /** How far {@code (u, v, w)} is outside the surface, across the body (negative inside); far ends aside. */
    public static double outside(double u, double v, double w) {
        double dw = w - centerW(u);
        return Math.hypot(v, dw) - radius(u, Math.atan2(v, dw));
    }

    // ---- the skin, slice by slice ----

    /** Half the side of the square every slice's cells lie in: the head, or the crest on the body, lumps and all. */
    static final int HALF = (int) Math.ceil(Math.max(RADIUS, BODY_V * (1 + CREST_MOST)) + BUMPS) + 2;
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
     * The first of a slice's packed cells in row {@code j} or a later one (their count if there is none): the cells of
     * {@link #build} lie row by row, by {@code j} and then {@code k}, so a renderer goes through only the rows near
     * the camera instead of every cell of the slice.
     */
    public static int firstRow(int[] cells, int j) {
        int lo = 0, hi = cells.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (j(cells[mid]) < j) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return lo;
    }

    /**
     * Every slice's skin ({@code [i][0]}: cells inside with a face open to the outside, and those faces) and the layer
     * under it ({@code [i][1]}: cells inside touching a skin cell, with their faces toward the skin as open faces), for
     * {@code i} in {@code [0, LENGTH)}.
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
                int[] cells = collectSkin(in[1], in[2], in[3]);
                slices[i] = new int[][]{cells, collectUnder(in[2], skin), null, null};
            }
        }
        // The smooth skin's shifts, once every slice's cells are known (a neighbour's shift decides a side face).
        for (int i = 0; i < LENGTH; i++) {
            int[] cells = slices[i][0], smooth = new int[cells.length], normals = new int[cells.length];
            for (int n = 0; n < cells.length; n++) {
                double[] g = normal(i + 0.5, j(cells[n]) + 0.5, k(cells[n]) + 0.5);
                smooth[n] = shift(i, j(cells[n]), k(cells[n]), open(cells[n]), g);
                normals[n] = packNormal(g);
            }
            slices[i][2] = smooth;
            slices[i][3] = normals;
        }
        for (int i = 0; i < LENGTH; i++) {
            int[] cells = slices[i][0], smooth = slices[i][2];
            for (int n = 0; n < cells.length; n++) {
                smooth[n] = sides(slices, i, j(cells[n]), k(cells[n]), smooth[n]);
            }
        }
        return slices;
    }

    // ---- the smooth skin ----

    /**
     * The smooth skin ({@code [i][2]} of {@link #build}, one int per skin cell of {@code [i][0]}): each block still
     * square to the body's lattice, but shifted along its own outward axis (the surface normal's dominant one) so its
     * outer face lies on the smooth surface, as the hill's blocks do; neighbours then differ by fractions of a block and
     * the flank is a swell of whole blocks, not a staircase. Packed: the outward face (a {@link #DOWN}.. bit's index),
     * whether the cell is drawn at all (only the outermost along its axis is: a deeper one would stand in the same
     * place), the faces to leave out, and the shift (blocks, outward positive).
     */
    public static boolean drawn(int smooth) {
        return (smooth & 8) != 0;
    }

    /** The outward face's index (0 down, 1 up, 2 north, 3 south, 4 west, 5 east, as the open bits). */
    public static int face(int smooth) {
        return smooth & 7;
    }

    /** The faces of a drawn smooth cell to leave out, as open bits. */
    public static int hidden(int smooth) {
        return smooth >>> 4 & 63;
    }

    public static double shift(int smooth) {
        return (smooth >>> 10 & 0xFFF) / 1024.0 - 2;
    }

    /** How much higher a neighbour must stand to hide a block's side face, so the breath never opens a slit. */
    private static final double BREATH_MARGIN = 0.3;

    /** The unit steps of each face's direction in {@code (u, v, w)}: west is +u (the body's u runs against x). */
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};

    /** The gradient of {@link #outside} at {@code (u, v, w)}: the surface's outward normal there, near unit length. */
    public static double[] normal(double u, double v, double w) {
        double h = 0.5;
        return new double[]{(outside(u + h, v, w) - outside(u - h, v, w)) / (2 * h),
                (outside(u, v + h, w) - outside(u, v - h, w)) / (2 * h),
                (outside(u, v, w + h) - outside(u, v, w - h)) / (2 * h)};
    }

    /** Cell {@code (i, j, k)}'s smooth packing without its hidden faces (see {@link #drawn}), its normal {@code g}. */
    static int shift(int i, int j, int k, int open, double[] g) {
        double u = i + 0.5, v = j + 0.5, w = k + 0.5;
        int axis = Math.abs(g[0]) >= Math.abs(g[1]) && Math.abs(g[0]) >= Math.abs(g[2]) ? 0
                : Math.abs(g[1]) >= Math.abs(g[2]) ? 1 : 2;
        int face = axis == 0 ? (g[0] > 0 ? 4 : 5) : axis == 1 ? (g[1] > 0 ? 1 : 0) : (g[2] > 0 ? 3 : 2);
        if ((open & 1 << face) == 0) {
            return face; // not the outermost along its axis: the cell beyond covers it
        }
        // Where the surface crosses the cell's outward line: a few secant steps from its middle.
        int[] e = STEP[face];
        double t0 = 0, f0 = outside(u, v, w), t = -f0 / Math.max(0.3, Math.abs(g[axis]));
        for (int n = 0; n < 4; n++) {
            double f = outside(u + e[0] * t, v + e[1] * t, w + e[2] * t);
            if (Math.abs(f) < 1e-4 || f == f0) {
                break;
            }
            double next = t - f * (t - t0) / (f - f0);
            t0 = t;
            f0 = f;
            t = Math.max(-2, Math.min(2, next));
        }
        double s = Math.max(-1, Math.min(1, t - 0.5));
        return face | 8 | (int) Math.round((s + 2) * 1024) << 10;
    }

    /**
     * A cell's smooth normal (as {@link #normal(double, double, double)} gives it) packed for {@code [i][3]} of {@link #build} (for the glint): its
     * {@code v} and {@code w} in 16 bits each; {@code u}, small along the body, follows from them with its sign in the
     * low bit of {@code v}'s.
     */
    static int packNormal(double[] g) {
        double l = Math.max(1e-9, Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]));
        int v = (int) Math.round((g[1] / l + 1) * 16383) << 1 | (g[0] < 0 ? 1 : 0);
        int w = (int) Math.round((g[2] / l + 1) * 32767);
        return v | w << 16;
    }

    /** A normal from {@link #packNormal}, into {@code n} as {@code (u, v, w)}. */
    public static void normal(int packed, double[] n) {
        double v = ((packed & 0xFFFF) >>> 1) / 16383.0 - 1, w = (packed >>> 16) / 32767.0 - 1;
        double u = Math.sqrt(Math.max(0, 1 - v * v - w * w));
        n[0] = (packed & 1) != 0 ? -u : u;
        n[1] = v;
        n[2] = w;
    }

    /**
     * Adds the faces to leave out: the inward one always; a side face only where the lattice neighbour that way is a
     * drawn cell shifted along the same axis at least as far out, which covers it. Elsewhere it shows, so no gap opens
     * between two blocks at different heights.
     */
    private static int sides(int[][][] slices, int i, int j, int k, int smooth) {
        if (!drawn(smooth)) {
            return smooth;
        }
        int face = face(smooth), hidden = 1 << (face ^ 1), lower = 0;
        int[] out = STEP[face];
        double s = shift(smooth), drop = 0;
        for (int d = 0; d < 6; d++) {
            if (d >> 1 == face >> 1) {
                continue;
            }
            int[] e = STEP[d];
            int other = find(slices, i + e[0], j + e[1], k + e[2]);
            // With a margin: the skin breathes, and neighbours' heights shift against each other by a little.
            if (other != 0 && drawn(other) && face(other) == face && shift(other) >= s + BREATH_MARGIN) {
                hidden |= 1 << d;
            }
            // How far the neighbour's outer face lies under this one's: the column must reach below it.
            double below;
            if (other != 0 && drawn(other) && face(other) == face) {
                below = s - shift(other);
            } else if (other != 0 || inside(i + e[0], j + e[1], k + e[2])) {
                below = 0; // covered along this axis: its column stands higher
            } else {
                int inner = find(slices, i + e[0] - out[0], j + e[1] - out[1], k + e[2] - out[2]);
                below = inner != 0 && drawn(inner) && face(inner) == face ? s - shift(inner) + 1 : 1 + Math.max(0, s);
            }
            if (below > 0.02) {
                lower |= 1 << d;
                drop = Math.max(drop, below);
            }
        }
        return smooth | hidden << 4 | lower << 22 | (int) Math.min(15, Math.ceil(drop * 4)) << 28;
    }

    /** The side faces (open bits) of a drawn smooth cell whose neighbour stands lower: its column shows there. */
    public static int lowerSides(int smooth) {
        return smooth >>> 22 & 63;
    }

    /** How far (blocks) a drawn smooth cell's lowest neighbour's outer face lies under its own. */
    public static double drop(int smooth) {
        return (smooth >>> 28 & 15) / 4.0;
    }

    /** The smooth packing of skin cell {@code (i, j, k)}, or 0 if it is no skin cell. */
    private static int find(int[][][] slices, int i, int j, int k) {
        if (i < 0 || i >= LENGTH) {
            return 0;
        }
        // The cells are collected row by row: ordered by j, then k.
        int[] cells = slices[i][0];
        int want = j * 2048 + k, lo = 0, hi = cells.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1, at = j(cells[mid]) * 2048 + k(cells[mid]);
            if (at == want) {
                return slices[i][2][mid];
            }
            if (at < want) {
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return 0;
    }

    /** The cells of slice {@code i} inside the body, as a grid over the square of side {@link #SIDE}. */
    private static boolean[] grid(int i) {
        boolean[] g = new boolean[SIDE * SIDE];
        if (i < 0 || i >= LENGTH) {
            return g;
        }
        double u = i + 0.5, mid = centerW(u);
        double[] r = new double[BINS + 1];
        double min = Double.MAX_VALUE, max = 0, beside = 0;
        for (int b = 0; b <= BINS; b++) {
            double theta = -Math.PI + 2 * Math.PI * b / BINS;
            r[b] = radius(u, theta);
            min = Math.min(min, r[b]);
            max = Math.max(max, r[b]);
            if (Math.abs(Math.sin(theta)) < 0.5) {
                beside = Math.max(beside, r[b]);
            }
        }
        // The plates stand only up and down: a cell more beside the line than that, beyond its widest there, is out.
        double min2 = (min - 0.01) * (min - 0.01), max2 = max * max, beside2 = (beside + 0.01) * (beside + 0.01);
        for (int a = 0; a < SIDE; a++) {
            double v = a - HALF + 0.5;
            for (int b = 0; b < SIDE; b++) {
                double w = b - HALF + 0.5 - mid, r2 = v * v + w * w;
                if (r2 < min2) {
                    g[a * SIDE + b] = true;
                } else if (r2 < max2 && (r2 < beside2 || 4 * v * v >= r2 * 0.99)) {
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

    /**
     * The layer under the skin: cells inside touching a skin cell, each packed with the faces toward its skin
     * neighbours in place of open faces (as {@link #open} reads them): the only faces of it a crack in the shifted
     * skin can bare.
     */
    private static int[] collectUnder(boolean[] mid, boolean[][] skin) {
        int[] out = new int[64];
        int n = 0;
        boolean[] s = skin[1];
        for (int c = 0; c < SIDE * SIDE; c++) {
            if (!mid[c] || s[c]) {
                continue;
            }
            int a = c / SIDE, b = c % SIDE;
            int toward = (at(s, a - 1, b) ? DOWN : 0) | (at(s, a + 1, b) ? UP : 0) | (at(s, a, b - 1) ? NORTH : 0)
                    | (at(s, a, b + 1) ? SOUTH : 0) | (skin[2][c] ? WEST : 0) | (skin[0][c] ? EAST : 0);
            if (toward != 0) {
                if (n == out.length) {
                    out = java.util.Arrays.copyOf(out, n * 2);
                }
                out[n++] = pack(a - HALF, b - HALF, toward);
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }
}
