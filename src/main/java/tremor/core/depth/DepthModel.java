package tremor.core.depth;

/**
 * The creature of the Depth made small to be looked at whole ({@code /tremor depth model}): one of its shapes
 * ({@link DepthForm}: the body as it is, {@link DepthTeardrop}, or another) at 1:{@link #scale}, one model block
 * standing for {@code scale} blocks of the body each way, cut into cells and skinned by the body's own rules
 * ({@link DepthBody#build}): the cells inside with a face open to the outside, each shifted along its own outward axis
 * so that its outer face lies on the smooth surface, the faces to leave out, and how far its column must reach under
 * its lowest neighbour (packed as the body's, read with {@link DepthBody#drawn} and the rest). Its {@code u} runs from
 * the head ({@code i}), {@code v} up and {@code w} across ({@code j} and {@code k}), in model cells within the form's
 * bounds, the body's axis at {@code v = w = 0}, as the body's.
 */
public final class DepthModel {
    public final DepthForm form;
    public final double scale;
    /** The grid's cells: {@code i} in {@code [i0, i0 + ni)} and so on. */
    public final int i0, j0, k0, ni, nj, nk;
    /** The skin cells: where each lies, its open faces and its smooth packing. */
    public final int[] i, j, k, open, smooth;
    /**
     * The layer under the skin (cells inside touching a skin cell, as the body's {@code [i][1]}): where each lies and
     * its faces toward skin cells, the only ones a slit between the skin's shifted blocks can show.
     */
    public final int[] underI, underJ, underK, underFaces;
    /**
     * The maw's plates when it is made of them ({@link DepthMaw}), else null: their cells (no skin of the body's
     * then), each one's plate, the faces it shares with its own plate (left out) and whether it lies on a seam; and for
     * each skin cell whether it is the bed a plate lies on (bared as the plate goes).
     */
    public final DepthMaw maw;
    public final int[] plateI, plateJ, plateK, plateOf, plateHidden;
    public final boolean[] plateSeam, bed;
    private final boolean[] in;
    /** Each cell's plate plus one, 0 for none; null without plates. */
    private final byte[] plate;
    /** Each cell of the grid's skin cell plus one, 0 where there is none. */
    private final int[] index;

    /** Faces' steps in {@code (u, v, w)} by the open bits' order, as the body's: west is {@code +u}. */
    private static final int[][] STEP = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {1, 0, 0}, {-1, 0, 0}};

    public DepthModel(double scale) {
        this(DepthTeardrop.INSTANCE, scale);
    }

    public DepthModel(DepthForm form, double scale) {
        this(form, scale, false);
    }

    public DepthModel(DepthForm form, double scale, boolean withPlates) {
        this(form, scale, withPlates, null);
    }

    /**
     * Only the part of the form within {@code box} (real u, v, w from and to; null for all of it): the near levels of
     * detail of a model at full size ({@code DepthModelLod}), whose whole would be tens of millions of cells. Cells on
     * the box's faces take its outside for water; they are never drawn, the box reaching well past what is.
     */
    public DepthModel(DepthForm form, double scale, boolean withPlates, double[] box) {
        this.form = form;
        this.scale = scale;
        maw = withPlates ? new DepthMaw(form, scale) : null;
        double[] b = form.bounds().clone();
        for (int a = 0; box != null && a < 6; a += 2) {
            b[a] = Math.max(b[a], box[a]);
            b[a + 1] = Math.max(b[a], Math.min(b[a + 1], box[a + 1]));
        }
        i0 = (int) Math.floor(b[0] / scale) - 1;
        j0 = (int) Math.floor(b[2] / scale) - 1;
        k0 = (int) Math.floor(b[4] / scale) - 1;
        ni = (int) Math.ceil(b[1] / scale) + 2 - i0;
        nj = (int) Math.ceil(b[3] / scale) + 2 - j0;
        nk = (int) Math.ceil(b[5] / scale) + 2 - k0;
        in = new boolean[ni * nj * nk];
        plate = maw != null ? new byte[in.length] : null;
        int plates = 0;
        for (int a = i0; a < i0 + ni; a++) {
            for (int c = j0; c < j0 + nj; c++) {
                for (int e = k0; e < k0 + nk; e++) {
                    double u = (a + 0.5) * scale, v = (c + 0.5) * scale, w = (e + 0.5) * scale;
                    int p = -1;
                    if (maw != null && Math.abs(u - maw.mu) < 1.5 * maw.cap && Math.abs(v - maw.mv) < 1.5 * maw.cap
                            && Math.abs(w - maw.mw) < 1.5 * maw.cap) {
                        p = maw.plateAt(u, v, w);
                    }
                    if (p >= 0) {
                        plate[cell(a, c, e)] = (byte) (p + 1);
                        plates++;
                    } else {
                        in[cell(a, c, e)] = outside(a + 0.5, c + 0.5, e + 0.5) < 0;
                    }
                }
            }
        }
        plateI = new int[plates];
        plateJ = new int[plates];
        plateK = new int[plates];
        plateOf = new int[plates];
        plateHidden = new int[plates];
        plateSeam = new boolean[plates];
        plates = 0;
        for (int a = i0; a < i0 + ni && maw != null; a++) {
            for (int c = j0; c < j0 + nj; c++) {
                for (int e = k0; e < k0 + nk; e++) {
                    int p = plate[cell(a, c, e)];
                    if (p == 0) {
                        continue;
                    }
                    int hidden = 0;
                    boolean seam = false;
                    for (int d = 0; d < 6; d++) {
                        int q = plateAt(a + STEP[d][0], c + STEP[d][1], e + STEP[d][2]);
                        hidden |= q == p ? 1 << d : 0;
                        seam |= q != 0 && q != p;
                    }
                    plateI[plates] = a;
                    plateJ[plates] = c;
                    plateK[plates] = e;
                    plateOf[plates] = p - 1;
                    plateHidden[plates] = hidden;
                    plateSeam[plates++] = seam;
                }
            }
        }
        index = new int[in.length];
        int count = 0;
        int[] faces = new int[in.length];
        for (int a = i0; a < i0 + ni; a++) {
            for (int c = j0; c < j0 + nj; c++) {
                for (int e = k0; e < k0 + nk; e++) {
                    if (!in[cell(a, c, e)]) {
                        continue;
                    }
                    int f = 0;
                    for (int d = 0; d < 6; d++) {
                        if (!inside(a + STEP[d][0], c + STEP[d][1], e + STEP[d][2])) {
                            f |= 1 << d;
                        }
                    }
                    if (f != 0) {
                        faces[cell(a, c, e)] = f;
                        index[cell(a, c, e)] = ++count;
                    }
                }
            }
        }
        i = new int[count];
        j = new int[count];
        k = new int[count];
        open = new int[count];
        smooth = new int[count];
        bed = new boolean[count];
        for (int a = i0; a < i0 + ni; a++) {
            for (int c = j0; c < j0 + nj; c++) {
                for (int e = k0; e < k0 + nk; e++) {
                    int n = index[cell(a, c, e)] - 1;
                    if (n >= 0) {
                        i[n] = a;
                        j[n] = c;
                        k[n] = e;
                        open[n] = faces[cell(a, c, e)];
                        for (int d = 0; d < 6; d++) {
                            bed[n] |= plateAt(a + STEP[d][0], c + STEP[d][1], e + STEP[d][2]) != 0;
                        }
                        // The bed stays on the grid, as the plates on it do: no step between them when shut.
                        smooth[n] = bed[n] ? 0 : shift(a, c, e, open[n]);
                    }
                }
            }
        }
        for (int n = 0; n < count; n++) {
            smooth[n] = sides(n, smooth[n]);
        }
        int under = 0;
        for (int a = i0; a < i0 + ni; a++) {
            for (int c = j0; c < j0 + nj; c++) {
                for (int e = k0; e < k0 + nk; e++) {
                    if (in[cell(a, c, e)] && index[cell(a, c, e)] == 0) {
                        int f = 0;
                        for (int d = 0; d < 6; d++) {
                            if (skin(a + STEP[d][0], c + STEP[d][1], e + STEP[d][2])) {
                                f |= 1 << d;
                            }
                        }
                        faces[cell(a, c, e)] = f;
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
        for (int a = i0; a < i0 + ni; a++) {
            for (int c = j0; c < j0 + nj; c++) {
                for (int e = k0; e < k0 + nk; e++) {
                    if (in[cell(a, c, e)] && index[cell(a, c, e)] == 0 && faces[cell(a, c, e)] != 0) {
                        underI[under] = a;
                        underJ[under] = c;
                        underK[under] = e;
                        underFaces[under++] = faces[cell(a, c, e)];
                    }
                }
            }
        }
    }

    /** The plate at model cell {@code (a, b, c)} plus one, 0 for none. */
    private int plateAt(int a, int b, int c) {
        return plate != null && a >= i0 && a < i0 + ni && b >= j0 && b < j0 + nj && c >= k0 && c < k0 + nk
                ? plate[cell(a, b, c)] : 0;
    }

    private boolean skin(int a, int b, int c) {
        return inside(a, b, c) && index[cell(a, b, c)] != 0;
    }

    private int cell(int a, int b, int c) {
        return ((a - i0) * nj + b - j0) * nk + c - k0;
    }

    /** The skin cell at model cell {@code (a, b, c)} (its number in {@link #i} and the rest), or -1. */
    public int skinAt(int a, int b, int c) {
        return a >= i0 && a < i0 + ni && b >= j0 && b < j0 + nj && c >= k0 && c < k0 + nk ? index[cell(a, b, c)] - 1 : -1;
    }

    /** Whether model cell {@code (a, b, c)} is inside the body. */
    public boolean inside(int a, int b, int c) {
        return a >= i0 && a < i0 + ni && b >= j0 && b < j0 + nj && c >= k0 && c < k0 + nk && in[cell(a, b, c)];
    }

    /** How far {@code (u, v, w)} (model blocks) lies outside the model's surface, in model blocks. */
    private double outside(double u, double v, double w) {
        return form.outside(u * scale, v * scale, w * scale) / scale;
    }

    /** The smooth packing of skin cell {@code (a, b, c)} as {@link DepthBody}'s, or 0 if it is no skin cell. */
    private int find(int a, int b, int c) {
        if (a < i0 || a >= i0 + ni || b < j0 || b >= j0 + nj || c < k0 || c >= k0 + nk) {
            return 0;
        }
        int n = index[cell(a, b, c)];
        return n == 0 ? 0 : smooth[n - 1];
    }

    /** As the body's: the cell shifted along its outward axis until its outer face lies on the smooth surface. */
    private int shift(int a, int b, int c, int open) {
        double u = a + 0.5, v = b + 0.5, w = c + 0.5;
        // The gradient is the same at any scale: the body's own at the real point.
        double[] g = DepthForm.normal(form::outside, u * scale, v * scale, w * scale);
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
