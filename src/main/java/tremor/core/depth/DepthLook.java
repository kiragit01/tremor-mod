package tremor.core.depth;

/**
 * How the dark skins of the Depth's creature look, cell by cell (the renderer draws what this decides): which of a
 * family's tiles a cell takes, where the scars of what it ate lie (rare ragged clumps of vanilla's darkest blocks), how
 * much of the lantern's glint it catches, and where its faint specks are.
 */
public final class DepthLook {
    /** The scars' blocks, in the renderer's order: deepslate, blackstone, basalt, obsidian, crying obsidian. */
    public static final int SCAR_KINDS = 5;
    /** How wide the scars' clumps are (blocks between the noise's points). */
    private static final double CLUMP = 7;
    /** The noise above which a cell is scar, give or take its own jitter: a few percent of the skin. */
    private static final double SCAR_ABOVE = 0.87, JITTER = 0.12;
    /**
     * The glint's steps of brightness: the skin's own in the beam, and the two brighter ones of the band, by how near
     * the cell's normal turns to the lantern (the camera): cosines of about 7 and 4 degrees.
     */
    public static final double BASE = 0.66, MID = 0.83, TOP = 1.0;
    private static final double MID_COS = 0.9925, TOP_COS = 0.9976;
    /** One cell in this many carries a speck. */
    public static final int SPECK_EVERY = 40;

    private DepthLook() {
    }

    /** Which of a family's {@code tiles} tiles cell {@code (i, j, k)} takes: at random, so none visibly repeats. */
    public static int tile(int i, int j, int k, int tiles) {
        return Math.min(tiles - 1, (int) (unit(i, j, k, 11) * tiles));
    }

    /** The scar's kind at cell {@code (i, j, k)} ({@code 0..}{@link #SCAR_KINDS}{@code -1}), or -1 where there is none. */
    public static int scar(int i, int j, int k) {
        double s = Math.atan2(j + 0.5, k + 0.5) * DepthBody.RADIUS;
        double n = noise((i + 0.5) / CLUMP, s / CLUMP) + (unit(i, j, k, 13) - 0.5) * JITTER;
        if (n < SCAR_ABOVE) {
            return -1;
        }
        // Each clump mostly of one block, crying obsidian sparingly.
        double pick = 0.7 * unit((int) Math.floor((i + 0.5) / CLUMP), (int) Math.floor(s / CLUMP), 0, 14)
                + 0.3 * unit(i, j, k, 15);
        return pick < 0.27 ? 0 : pick < 0.52 ? 1 : pick < 0.74 ? 2 : pick < 0.95 ? 3 : 4;
    }

    /**
     * The glint at a cell whose smooth normal is {@code (nu, nv, nw)} (unit), the camera (and so the lantern) lying
     * along {@code (tu, tv, tw)} (unit) from it: a band of two steps where the normal turns to the light, the band's
     * edge hashed a little so it is never neat. A shade factor, never above {@link #TOP}.
     */
    public static double glint(int i, int j, int k, double nu, double nv, double nw, double tu, double tv, double tw) {
        double c = nu * tu + nv * tv + nw * tw + (unit(i, j, k, 16) - 0.5) * 0.0012;
        return c > TOP_COS ? TOP : c > MID_COS ? MID : BASE;
    }

    /** Whether cell {@code (i, j, k)} carries a speck. */
    public static boolean speck(int i, int j, int k) {
        return unit(i, j, k, 17) < 1.0 / SPECK_EVERY;
    }

    /**
     * How bright the speck at {@code u} along the body is at {@code t} seconds: dim, a slow wave running along the body
     * from head to tail, never quite out.
     */
    public static double speckGlow(double u, double t, int i, int j, int k) {
        double wave = Math.sin(2 * Math.PI * (u / 48 - t / 7) + unit(i, j, k, 18));
        return 0.12 + 0.3 * Math.max(0, wave) * Math.max(0, wave);
    }

    // ---- the eye: an opening in the skin, a socket, a pupil of blocks ----

    /** The eye's looks: three that glow from the socket, and the dark one, whose pale pupil only the lantern shows. */
    public static final int AMBER = 0, PALE = 1, COLD = 2, DARK = 3;
    public static final String[] EYES = {"amber", "pale", "cold", "dark"};
    /** How deep the socket goes behind the skin (cells). */
    public static final int SOCKET = 3;

    public static boolean glows(int eye) {
        return eye != DARK;
    }

    /**
     * Whether skin cell {@code (i, j)} of the eye's plane lies in its opening, an almond {@code width} wide along the
     * body (and 7/12 of that high) with a ragged, stepped edge: each column's top and bottom are hashed by up to a third
     * of a cell, so the opening is never neat.
     */
    public static boolean window(int i, int j, double width) {
        double a = Math.abs(i + 0.5 - DepthBody.EYE_U);
        double h = DepthBody.eyeHalf(a, width) + (unit(i, j >= 0 ? 1 : 0, 0, 21) - 0.5) * 0.6;
        return h > 0.6 && Math.abs(j + 0.5) < h;
    }

    /** Whether cell {@code (i, j)} is no opening but touches it face to face: the socket's walls behind the skin. */
    public static boolean wall(int i, int j, double width) {
        return !window(i, j, width) && (window(i - 1, j, width) || window(i + 1, j, width) || window(i, j - 1, width)
                || window(i, j + 1, width));
    }

    /** How many cells of column {@code i}'s opening lie above its middle line ({@code upper}) or below it. */
    public static int lidRows(int i, boolean upper, double width) {
        int n = 0;
        for (int j = upper ? 0 : -1; Math.abs(j) < 12; j += upper ? 1 : -1) {
            if (!window(i, j, width)) {
                break;
            }
            n++;
        }
        return n;
    }

    /**
     * The pupil of eye look {@code eye}: its cells' lower corners from its middle across the opening, along the body
     * ({@code u}) and up ({@code v}): a level bar about 7 by 2 with stepped ends (amber), an upright slit 2 by 6 with
     * stepped ends (pale), a square 3 by 3 (cold), a pale mass 3 by 3 short of two corners (dark).
     */
    public static double[][] pupil(int eye) {
        java.util.List<double[]> cells = new java.util.ArrayList<>();
        switch (eye) {
            case AMBER -> {
                for (int a = 0; a < 6; a++) {
                    cells.add(new double[]{-2.5 + a, 0});
                    cells.add(new double[]{-3.5 + a, -1});
                }
            }
            case PALE -> {
                for (int b = 0; b < 5; b++) {
                    cells.add(new double[]{-1, -3 + b});
                    cells.add(new double[]{0, -2 + b});
                }
            }
            default -> {
                for (int a = 0; a < 3; a++) {
                    for (int b = 0; b < 3; b++) {
                        if (eye == DARK && (a == 0 && b == 2 || a == 2 && b == 0)) {
                            continue;
                        }
                        cells.add(new double[]{-1.5 + a, -1.5 + b});
                    }
                }
            }
        }
        return cells.toArray(new double[0][]);
    }

    /**
     * How far the pupil draws in, along the body and up, when the lantern's beam is full on it: its cells slide toward
     * its middle by these shares (the bar grows thinner, the slit narrower, the masses smaller).
     */
    public static double[] narrowing(int eye) {
        return switch (eye) {
            case AMBER -> new double[]{0.15, 0.5};
            case PALE -> new double[]{0.5, 0.1};
            default -> new double[]{0.4, 0.4};
        };
    }

    /**
     * Where the pupil's middle goes in the socket (along the body, up), for the camera {@code (tu, tv, tw)} from the
     * eye's middle: toward it, as the guardian's eye slides, never so far that the pupil leaves the opening's middle
     * ellipse ({@code width} wide, 7/12 of that high, less the pupil's own size).
     */
    public static double[] pupilTarget(int eye, double tu, double tv, double tw, double width) {
        double[][] cells = pupil(eye);
        double minU = 9, maxU = -9, minV = 9, maxV = -9;
        for (double[] c : cells) {
            minU = Math.min(minU, c[0]);
            maxU = Math.max(maxU, c[0] + 1);
            minV = Math.min(minV, c[1]);
            maxV = Math.max(maxV, c[1] + 1);
        }
        double au = Math.max(0.2, width / 2 - (maxU - minU) / 2 - 0.8), av = Math.max(0.2, width * 7 / 24 - (maxV - minV) / 2 - 0.6);
        double len = Math.max(1e-6, Math.sqrt(tu * tu + tv * tv + tw * tw));
        double a = tu / len * au * 1.8, b = tv / len * av * 1.8;
        double e = Math.sqrt(a * a / (au * au) + b * b / (av * av));
        return e > 1 ? new double[]{a / e, b / e} : new double[]{a, b};
    }

    /** Smooth noise over the plane, 0..1, from hashed values at whole points eased between. */
    static double noise(double x, double y) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double tx = x - x0, ty = y - y0;
        tx = tx * tx * (3 - 2 * tx);
        ty = ty * ty * (3 - 2 * ty);
        double a = unit(x0, y0, 0, 12), b = unit(x0 + 1, y0, 0, 12), c = unit(x0, y0 + 1, 0, 12), d = unit(x0 + 1, y0 + 1, 0, 12);
        return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
    }

    /** A hash of a cell and a number, 0..1. */
    public static double unit(int i, int j, int k, int n) {
        long h = i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL ^ k * 0x165667B19E3779F9L ^ n * 0xD6E8FEB86659FD93L;
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
