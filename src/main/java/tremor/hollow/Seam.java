package tremor.hollow;

import java.util.Random;

/**
 * The seams of a careful pull out of a cache ({@link CarefulPull}, a mock of the owner's idea: hold and pull something
 * out carefully, "cuts along a seam", while panic presses): {@value #STAGES} ragged rows of stitches across a face of
 * the block, one under the other, each in its own band, every other one cut from the other edge (the end of one is
 * over the start of the next); the cut crawls along a row edge to edge over {@value #STAGE_TICKS} ticks and the
 * crosshair must be kept on its end. A face's seams follow from its block and side alone ({@link #seed}), so the
 * client draws them before any pull. A face is the game's 3D data value of its direction (0 down, 1 up, 2 north,
 * 3 south, 4 west, 5 east). Plain Java.
 */
public final class Seam {
    public static final int PIXELS = 16;
    /**
     * A seam runs over the columns {@value #FROM}.. of the face, {@value #LENGTH} of them, two in from either edge,
     * so that a crosshair kept on the knot stays on the block (off it, the game tells the server mining stopped).
     */
    public static final int FROM = 2, LENGTH = 12;
    public static final int STAGES = 4;
    /**
     * The cut crosses its {@value #LENGTH} columns in this many ticks a stage: at 2.5 blocks that is about 17
     * degrees, so the aim is led at about 10 degrees a second, an easy hand.
     */
    public static final int STAGE_TICKS = 34;
    /**
     * The look may be this far from the end of the cut (degrees, seen from the eye, so the same at any distance: 2.5
     * pixels of the face at 2 blocks, 3.8 at 3)...
     */
    public static final double TOLERANCE_DEGREES = 4.5;
    /**
     * ...the beat kicks the aim by up to this much on each axis (degrees): even both at once (3.1) leave a still aim on
     * the knot within the tolerance...
     */
    public static final double KICK_DEGREES = 2.2;
    /** ...and off it this many ticks in a row (a third of a second): one more is a slip. */
    public static final int OFF_TICKS = 7;
    /** After a slip the cut starts again after this many ticks (the lost stitches sew themselves back meanwhile). */
    public static final int SLIP_PAUSE = 16;
    /**
     * Each stage's knot waits this many ticks at the start of its row before the cut sets off (meanwhile that row's
     * stitches run in ahead of it).
     */
    public static final int STAGE_GAP = 10;

    private Seam() {
    }

    /** The seams of the face {@code face} of the block at {@code pos} ({@code BlockPos.asLong}). */
    public static long seed(long pos, int face) {
        long h = (pos ^ 0x5DEECE66DL) * 0x9E3779B97F4A7C15L + face * 0xBF58476D1CE4E5B9L;
        return h ^ h >>> 31;
    }

    /**
     * The row (pixels from the bottom of the face, 1..14) of the seam at each step 0..{@value #LENGTH} along its cut
     * (from the right edge on {@link #backwards} stages): one of the two rows of its band, 13 and 14 for the first
     * stage, 4 lower each next one, so that the bands with their stitches (a row over and under) tile the face.
     */
    public static int[] rows(long seed, int stage) {
        Random r = new Random(seed * 31 + stage * 7919L);
        int[] rows = new int[LENGTH + 1];
        int c = 13 - 4 * stage;
        int v = c + r.nextInt(2);
        for (int u = 0; u <= LENGTH; u++) {
            rows[u] = v;
            if (r.nextInt(3) == 0) {
                v = v == c ? c + 1 : c;
            }
        }
        return rows;
    }

    /**
     * The stitches across the seam at each step 0..{@value #LENGTH}-1 along its cut: 0 none, 1 straight, 2 its top
     * leaning back along the cut, 3 forward; three or now and then two or four steps apart.
     */
    public static int[] stitches(long seed, int stage) {
        Random r = new Random(seed * 17 + stage * 104729L);
        int[] at = new int[LENGTH];
        for (int i = r.nextInt(2); i < LENGTH; i += 2 + (r.nextInt(5) == 0 ? 0 : 1) + (r.nextInt(5) == 0 ? 1 : 0)) {
            int lean = r.nextInt(4);
            at[i] = lean == 0 ? 2 : lean == 1 ? 3 : 1;
        }
        return at;
    }

    /** Whether the cut of {@code stage} runs from the right edge to the left (every other stage). */
    public static boolean backwards(int stage) {
        return stage % 2 == 1;
    }

    /** The end of the cut (u, v in pixels) at {@code share} 0..1 of the stage. */
    public static double[] head(int[] rows, int stage, double share) {
        double t = Math.max(0, Math.min(1, share)) * LENGTH;
        int a = (int) Math.min(LENGTH - 1, Math.floor(t));
        double v = rows[a] + (rows[a + 1] - rows[a]) * (t - a) + 0.5;
        return new double[] {backwards(stage) ? FROM + LENGTH - t : FROM + t, v};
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

    /** How far a look from {@code eye} along {@code look} is from {@code point} (degrees). */
    public static double offDegrees(double[] eye, double[] look, double[] point) {
        double dx = point[0] - eye[0], dy = point[1] - eye[1], dz = point[2] - eye[2];
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz), l = Math.sqrt(look[0] * look[0] + look[1] * look[1]
                + look[2] * look[2]);
        if (d < 1e-9 || l < 1e-9) {
            return 0;
        }
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (dx * look[0] + dy * look[1] + dz * look[2]) / (d * l)))));
    }

    /**
     * How far a look from {@code eye} along {@code look} is from the end of the cut of {@code stage} at {@code share}
     * on the face {@code face} of the block at {@code x, y, z} (degrees).
     */
    public static double offKnot(int x, int y, int z, int face, long seed, int stage, double share, double[] eye,
                                 double[] look) {
        double[] head = head(rows(seed, stage), stage, share);
        return offDegrees(eye, look, point(x, y, z, face, head[0], head[1], 0));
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
