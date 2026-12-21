package tremor.core.lair;

import tremor.core.lair.TulipShape.Petal;

/**
 * A main nest's petals folding against what is in their cup (an arm, the heart drawn out of it): a petal closes only as
 * far as it can without cutting into it and lies against it there ({@link #closed}), so each stops at its own place, those
 * under the arm pressed down by it, those behind it folded over it. The owner, 2026-12-22: «не люблю когда текстуры
 * наслаиваются, такое точно нам не надо». All in the nest's own frame: from its middle on the floor, x and z across.
 * Plain Java.
 */
public final class PetalFold {
    /**
     * A petal pressed out of the way as far as it goes: {its foot's lean, its curl}, down under an arm, or the narrower
     * way there is before a body bent over it ({@code before} it 1); its flesh gives with it, its foot pushed out and
     * down so far (blocks), squashed by so much of its size.
     */
    private static final double[] PRESSED = {0.75, 1.3}, PRESSED_BEFORE = {0.3, 2.5};
    private static final double PUSHED = 0.05, SUNK = 0.04, SQUASHED = 0.06;
    /** A petal closed over what is not there: past a shut bud's, its tip folded over the middle. */
    public static final double FIST_PHI = -0.05, FIST_CURL = -3.0;
    /** Its way closed is looked along in so many steps, then the step where it meets something halved so many times. */
    private static final int STEPS = 14, HALVES = 5;

    private PetalFold() {
    }

    /**
     * A box standing free: its middle, its half sizes, and its three sides' ways (unit vectors, one after another):
     * {x, y, z, hx, hy, hz, ax, ay, az, bx, by, bz, cx, cy, cz}.
     */
    public static double[] box(double x, double y, double z, double hx, double hy, double hz, double[] a, double[] b, double[] c) {
        return new double[]{x, y, z, hx, hy, hz, a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]};
    }

    /** The cube of {@code size} at {@code x, y, z} turned by {@code yaw}, {@code tilt}, {@code spin} as the tulip's lumps are drawn. */
    public static double[] cube(double x, double y, double z, double size, double yaw, double tilt, double spin) {
        double cy = Math.cos(yaw), sy = Math.sin(yaw), ct = Math.cos(tilt), st = Math.sin(tilt), cs = Math.cos(spin), ss = Math.sin(spin);
        double h = size / 2;
        return new double[]{x, y, z, h, h, h,
                cy * cs - sy * ct * ss, st * ss, -sy * cs - cy * ct * ss, // its own x, spun, tilted, turned
                sy * st, ct, cy * st,
                cy * ss + sy * ct * cs, -st * cs, -sy * ss + cy * ct * cs};
    }

    /** Whether two boxes ({@link #box}) cut into each other: no way at all shows a gap between them. */
    public static boolean meet(double[] p, double[] q) {
        double dx = q[0] - p[0], dy = q[1] - p[1], dz = q[2] - p[2];
        for (int i = 0; i < 3; i++) {
            if (apart(p, q, dx, dy, dz, p[6 + 3 * i], p[7 + 3 * i], p[8 + 3 * i])
                    || apart(p, q, dx, dy, dz, q[6 + 3 * i], q[7 + 3 * i], q[8 + 3 * i])) {
                return false;
            }
        }
        for (int i = 6; i < 15; i += 3) {
            for (int j = 6; j < 15; j += 3) {
                double nx = p[i + 1] * q[j + 2] - p[i + 2] * q[j + 1], ny = p[i + 2] * q[j] - p[i] * q[j + 2],
                        nz = p[i] * q[j + 1] - p[i + 1] * q[j];
                if (nx * nx + ny * ny + nz * nz > 1e-9 && apart(p, q, dx, dy, dz, nx, ny, nz)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether seen along {@code n} there is a gap between the two. */
    private static boolean apart(double[] p, double[] q, double dx, double dy, double dz, double nx, double ny, double nz) {
        double r = 0;
        for (int i = 0; i < 3; i++) {
            r += p[3 + i] * Math.abs(p[6 + 3 * i] * nx + p[7 + 3 * i] * ny + p[8 + 3 * i] * nz)
                    + q[3 + i] * Math.abs(q[6 + 3 * i] * nx + q[7 + 3 * i] * ny + q[8 + 3 * i] * nz);
        }
        return Math.abs(dx * nx + dy * ny + dz * nz) > r;
    }

    /**
     * The lumps of {@code p}, meant to stand at {@code phi, curl}, standing {@code k} of the way there from pressed right
     * out, into {@code out} ({@link TulipShape#chain}).
     */
    public static void chain(Petal p, double phi, double curl, double grow, double sink, double before, double k, double[] out) {
        double f = PRESSED[0] + (PRESSED_BEFORE[0] - PRESSED[0]) * before, c = PRESSED[1] + (PRESSED_BEFORE[1] - PRESSED[1]) * before;
        TulipShape.chain(p, f + (phi - f) * k, c + (curl - c) * k, grow * (1 - SQUASHED * (1 - k)), PUSHED * (1 - k),
                sink + SUNK * (1 - k), out);
    }

    /**
     * How far a petal meant to stand at {@code phi, curl} closes with {@code solids} in the cup ({@link #chain}: 0 pressed
     * right out .. 1 as meant): all the way if nothing is in it, else just short of the first of them it meets. Its foot
     * is not asked: it lies round the heart, out of sight under the hand.
     */
    public static double closed(Petal p, double phi, double curl, double grow, double before, double[][] solids) {
        double clear = 0, meets = -1;
        for (int i = 1; i <= STEPS && meets < 0 && solids.length > 0; i++) {
            double k = i / (double) STEPS;
            if (cuts(p, phi, curl, before, k, grow, solids)) {
                meets = k;
            } else {
                clear = k;
            }
        }
        if (meets < 0) {
            return 1;
        }
        for (int i = 0; i < HALVES; i++) {
            double k = (clear + meets) / 2;
            if (cuts(p, phi, curl, before, k, grow, solids)) {
                meets = k;
            } else {
                clear = k;
            }
        }
        return clear;
    }

    /** Whether a lump of {@code p} but its foot, standing as {@link #chain} has it, cuts into one of {@code solids}. */
    public static boolean cuts(Petal p, double phi, double curl, double before, double k, double grow, double[][] solids) {
        double[] at = new double[TulipShape.CHAIN * p.sizes().length];
        chain(p, phi, curl, grow, 0, before, k, at);
        for (int o = TulipShape.CHAIN; o < at.length; o += TulipShape.CHAIN) {
            double[] lump = cube(at[o], at[o + 1], at[o + 2], at[o + 3], at[o + 4], at[o + 5], at[o + 6]);
            for (double[] solid : solids) {
                if (meet(lump, solid)) {
                    return true;
                }
            }
        }
        return false;
    }
}
