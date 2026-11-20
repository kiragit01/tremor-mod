package tremor.hollow;

import java.util.Random;

/**
 * The seam of a careful pull out of a cache ({@link CarefulPull}, a mock of the owner's idea: hold and pull something
 * out carefully, "cuts along a seam", while panic presses): a ragged line of hard pixels across the face of the block,
 * one for each of {@value #STAGES} stages, the cut crawling along it edge to edge over {@value #STAGE_TICKS} ticks;
 * the crosshair must be kept on the end of the cut. Both sides compute the same seam from the seed. A face is the
 * game's 3D data value of its direction (0 down, 1 up, 2 north, 3 south, 4 west, 5 east). Plain Java.
 */
public final class Seam {
    public static final int PIXELS = 16;
    public static final int STAGES = 4;
    /** The cut crosses the face in this many ticks a stage. */
    public static final int STAGE_TICKS = 34;
    /** The crosshair may be this far from the end of the cut (pixels)... */
    public static final double TOLERANCE = 3;
    /** ...and off it this many ticks in a row: one more is a slip. */
    public static final int OFF_TICKS = 7;
    /** After a slip the cut starts again after this many ticks. */
    public static final int SLIP_PAUSE = 10;

    private Seam() {
    }

    /** The row (pixels from the bottom of the face, 1..14) of the seam at each column 0..{@value #PIXELS}. */
    public static int[] rows(long seed, int stage) {
        Random r = new Random(seed * 31 + stage * 7919L);
        int[] rows = new int[PIXELS + 1];
        int v = 4 + r.nextInt(8);
        for (int u = 0; u <= PIXELS; u++) {
            rows[u] = v;
            int step = r.nextInt(7);
            v += step == 0 ? -2 : step == 1 ? -1 : step == 5 ? 1 : step == 6 ? 2 : 0;
            v = Math.max(1, Math.min(14, v));
        }
        return rows;
    }

    /** Whether the cut of {@code stage} runs from the right edge to the left (every other stage). */
    public static boolean backwards(int stage) {
        return stage % 2 == 1;
    }

    /** The end of the cut (u, v in pixels) at {@code share} 0..1 of the stage. */
    public static double[] head(int[] rows, int stage, double share) {
        double t = Math.max(0, Math.min(1, share)) * PIXELS;
        int a = (int) Math.min(PIXELS - 1, Math.floor(t));
        double v = rows[a] + (rows[a + 1] - rows[a]) * (t - a) + 0.5;
        return new double[] {backwards(stage) ? PIXELS - t : t, v};
    }

    /** The point of the face {@code face} of the block at {@code x, y, z} at (u, v) pixels, {@code out} off it. */
    public static double[] point(int x, int y, int z, int face, double u, double v, double out) {
        double a = u / PIXELS;
        double b = v / PIXELS;
        return switch (face) {
            case 0 -> new double[] {x + a, y - out, z + b};
            case 1 -> new double[] {x + a, y + 1 + out, z + b};
            case 2 -> new double[] {x + a, y + b, z - out};
            case 3 -> new double[] {x + a, y + b, z + 1 + out};
            case 4 -> new double[] {x - out, y + b, z + a};
            default -> new double[] {x + 1 + out, y + b, z + a};
        };
    }

    /**
     * Where a look from {@code eye} along {@code look} meets the plane of the face (u, v in pixels, maybe off the
     * face), or null if it looks away from it.
     */
    public static double[] aim(int x, int y, int z, int face, double[] eye, double[] look) {
        int axis = face <= 1 ? 1 : face <= 3 ? 2 : 0;
        double plane = (axis == 0 ? x : axis == 1 ? y : z) + (face % 2 == 1 ? 1 : 0);
        if (Math.abs(look[axis]) < 1e-6) {
            return null;
        }
        double t = (plane - eye[axis]) / look[axis];
        if (t <= 0) {
            return null;
        }
        double px = eye[0] + look[0] * t - x;
        double py = eye[1] + look[1] * t - y;
        double pz = eye[2] + look[2] * t - z;
        return switch (axis) {
            case 2 -> new double[] {px * PIXELS, py * PIXELS};
            case 0 -> new double[] {pz * PIXELS, py * PIXELS};
            default -> new double[] {px * PIXELS, pz * PIXELS};
        };
    }
}
