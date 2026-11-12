package tremor.core.depth;

/**
 * The creature of the Depth ({@link DepthBody}) made small to be looked at whole ({@code /tremor depth model}): its
 * shape at 1:{@link #scale}, one model block standing for {@code scale} blocks of the body each way, cut into cells
 * and skinned by the body's own rules ({@link DepthBody#build}): the cells inside with a face open to the outside, each
 * shifted along its own outward axis so that its outer face lies on the smooth surface, the faces to leave out, and
 * how far its column must reach under its lowest neighbour (packed as the body's, read with {@link DepthBody#drawn}
 * and the rest). Its {@code u} runs from the head ({@code i} in {@code [0, length)}), {@code v} up and {@code w}
 * across ({@code j} and {@code k} in {@code [-half, half)}), the body's axis at {@code v = w = 0}, as the body's.
 */
public final class DepthModel {
    public final double scale;
    public final int length, half;
    /** The skin cells: where each lies, its open faces and its smooth packing. */
    public final int[] i, j, k, open, smooth;
    /**
     * The layer under the skin (cells inside touching a skin cell, as the body's {@code [i][1]}): where each lies and
     * its faces toward skin cells, the only ones a slit between the skin's shifted blocks can show.
     */
    public final int[] underI, underJ, underK, underFaces;
    private final int side;
    private final boolean[] in;
    /** Each cell of the grid's skin cell plus one, 0 where there is none. */
    private final int[] index;

    /** Faces' steps in {@code (u, v, w)} by the open bits' order, as the body's: west is {@code +u}. */
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};

    public DepthModel(double scale) {
        this.scale = scale;
        length = (int) Math.ceil(DepthBody.LENGTH / scale);
        half = (int) Math.ceil(DepthBody.HALF / scale) + 1;
        side = 2 * half;
        in = new boolean[length * side * side];
        for (int a = 0; a < length; a++) {
            for (int b = -half; b < half; b++) {
                for (int c = -half; c < half; c++) {
                    in[cell(a, b, c)] = outside(a + 0.5, b + 0.5, c + 0.5) < 0;
                }
            }
        }
        index = new int[in.length];
        int count = 0;
        int[] faces = new int[in.length];
        for (int a = 0; a < length; a++) {
            for (int b = -half; b < half; b++) {
                for (int c = -half; c < half; c++) {
                    if (!in[cell(a, b, c)]) {
                        continue;
                    }
                    int f = 0;
                    for (int d = 0; d < 6; d++) {
                        if (!inside(a + STEP[d][0], b + STEP[d][1], c + STEP[d][2])) {
                            f |= 1 << d;
                        }
                    }
                    if (f != 0) {
                        faces[cell(a, b, c)] = f;
                        index[cell(a, b, c)] = ++count;
                    }
                }
            }
        }
        i = new int[count];
        j = new int[count];
        k = new int[count];
        open = new int[count];
        smooth = new int[count];
        for (int a = 0; a < length; a++) {
            for (int b = -half; b < half; b++) {
                for (int c = -half; c < half; c++) {
                    int n = index[cell(a, b, c)] - 1;
                    if (n >= 0) {
                        i[n] = a;
                        j[n] = b;
                        k[n] = c;
                        open[n] = faces[cell(a, b, c)];
                        smooth[n] = shift(a, b, c, open[n]);
                    }
                }
            }
        }
        for (int n = 0; n < count; n++) {
            smooth[n] = sides(n, smooth[n]);
        }
        int under = 0;
        for (int a = 0; a < length; a++) {
            for (int b = -half; b < half; b++) {
                for (int c = -half; c < half; c++) {
                    if (in[cell(a, b, c)] && index[cell(a, b, c)] == 0) {
                        int f = 0;
                        for (int d = 0; d < 6; d++) {
                            if (skin(a + STEP[d][0], b + STEP[d][1], c + STEP[d][2])) {
                                f |= 1 << d;
                            }
                        }
                        faces[cell(a, b, c)] = f;
                        under += f != 0 ? 1 : 0;
                    }
                }
            }
        }
        underI = new int[under];
        underJ = new int[under];
        underK = new int[under];
        underFaces = new int[under];
        under = 0;
        for (int a = 0; a < length; a++) {
            for (int b = -half; b < half; b++) {
                for (int c = -half; c < half; c++) {
                    if (in[cell(a, b, c)] && index[cell(a, b, c)] == 0 && faces[cell(a, b, c)] != 0) {
                        underI[under] = a;
                        underJ[under] = b;
                        underK[under] = c;
                        underFaces[under++] = faces[cell(a, b, c)];
                    }
                }
            }
        }
    }

    private boolean skin(int a, int b, int c) {
        return inside(a, b, c) && index[cell(a, b, c)] != 0;
    }

    /** The most the model reaches from its axis at 1:{@code scale} (blocks), lumps and all. */
    public static double reach(double scale) {
        return (DepthBody.HALF - 2) / scale;
    }

    private int cell(int a, int b, int c) {
        return (a * side + b + half) * side + c + half;
    }

    /** Whether model cell {@code (a, b, c)} is inside the body. */
    public boolean inside(int a, int b, int c) {
        return a >= 0 && a < length && b >= -half && b < half && c >= -half && c < half && in[cell(a, b, c)];
    }

    /** How far {@code (u, v, w)} (model blocks) lies outside the model's surface, in model blocks. */
    private double outside(double u, double v, double w) {
        return DepthBody.outside(u * scale, v * scale, w * scale) / scale;
    }

    /** The smooth packing of skin cell {@code (a, b, c)} as {@link DepthBody}'s, or 0 if it is no skin cell. */
    private int find(int a, int b, int c) {
        if (a < 0 || a >= length || b < -half || b >= half || c < -half || c >= half) {
            return 0;
        }
        int n = index[cell(a, b, c)];
        return n == 0 ? 0 : smooth[n - 1];
    }

    /** As the body's: the cell shifted along its outward axis until its outer face lies on the smooth surface. */
    private int shift(int a, int b, int c, int open) {
        double u = a + 0.5, v = b + 0.5, w = c + 0.5;
        // The gradient is the same at any scale: the body's own at the real point.
        double[] g = DepthBody.normal(u * scale, v * scale, w * scale);
        int axis = Math.abs(g[0]) >= Math.abs(g[1]) && Math.abs(g[0]) >= Math.abs(g[2]) ? 0
                : Math.abs(g[1]) >= Math.abs(g[2]) ? 1 : 2;
        int face = axis == 0 ? (g[0] > 0 ? 4 : 5) : axis == 1 ? (g[1] > 0 ? 1 : 0) : (g[2] > 0 ? 3 : 2);
        if ((open & 1 << face) == 0) {
            return face;
        }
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
     * As the body's: the faces to leave out (the inward one; a side where the neighbour along the same axis stands at
     * least as far out) and the sides where a neighbour's outer face lies lower, with how far the lowest one does. The
     * model does not breathe, so a neighbour need not stand higher by a margin to hide a side.
     */
    private int sides(int n, int sm) {
        if (!DepthBody.drawn(sm)) {
            return sm;
        }
        int face = DepthBody.face(sm), hidden = 1 << (face ^ 1), lower = 0;
        int[] out = STEP[face];
        double s = DepthBody.shift(sm), drop = 0;
        for (int d = 0; d < 6; d++) {
            if (d >> 1 == face >> 1) {
                continue;
            }
            int[] e = STEP[d];
            int a = i[n] + e[0], b = j[n] + e[1], c = k[n] + e[2];
            int other = find(a, b, c);
            boolean same = other != 0 && DepthBody.drawn(other) && DepthBody.face(other) == face;
            if (same && DepthBody.shift(other) >= s - 0.01) {
                hidden |= 1 << d;
            }
            double below;
            if (same) {
                below = s - DepthBody.shift(other);
            } else if (other != 0 || inside(a, b, c)) {
                below = 0;
            } else {
                int inner = find(a - out[0], b - out[1], c - out[2]);
                below = inner != 0 && DepthBody.drawn(inner) && DepthBody.face(inner) == face
                        ? s - DepthBody.shift(inner) + 1 : 1 + Math.max(0, s);
            }
            if (below > 0.02) {
                lower |= 1 << d;
                drop = Math.max(drop, below);
            }
        }
        return sm | hidden << 4 | lower << 22 | (int) Math.min(15, Math.ceil(drop * 4)) << 28;
    }
}
