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
     * A petal pressed out of the way as far as it goes: {its foot's lean, its curl}, down under an arm; its flesh gives
     * with it, its foot pushed out and down so far (blocks), squashed by so much of its size.
     */
    private static final double[] PRESSED = {0.75, 1.3};
    private static final double PUSHED = 0.05, SUNK = 0.04, SQUASHED = 0.06;
    /**
     * Round an arm they close on its forearm, not on the nest's middle: where it passes so high over the heart, no farther
     * out than so (short of a petal's foot). Only so do those beside it stand up against it and those behind it come over
     * the hand: closing on the middle they stood behind it, from the arm's own eyes an open flower.
     */
    private static final double ON = 0.28;
    /** A petal closed over what is not there: past a shut bud's, its tip folded over the middle. */
    public static final double FIST_PHI = -0.05, FIST_CURL = -3.0;
    /** Its way closed is looked along in so many steps, then the step where it meets something halved so many times. */
    private static final int STEPS = 14, HALVES = 5;
    /**
     * Between an arm in the cup and the body bent over it ({@link #fit}) a petal may be squeezed down to these shares of
     * its size; a share of its size given way is worth so much of its way closed.
     */
    private static final double[] SIZES = {1, 0.92, 0.84, 0.76, 0.68, 0.6};
    private static final double YIELDS = 1.2;

    private PetalFold() {
    }

    /**
     * A box standing free: its middle, its half sizes, and its three sides' ways (unit vectors, one after another):
     * {x, y, z, hx, hy, hz, ax, ay, az, bx, by, bz, cx, cy, cz}.
     */
    public static double[] box(double x, double y, double z, double hx, double hy, double hz, double[] a, double[] b, double[] c) {
        return new double[]{x, y, z, hx, hy, hz, a[0], a[1], a[2], b[0], b[1], b[2], c[0], c[1], c[2]};
    }

    /**
     * The point {x, z} petals close on round an arm whose way from its hand to its shoulder is {@code x, y, z} (a unit
     * vector), closed on it {@code fist} of the way (0: on the nest's middle).
     */
    public static double[] on(double x, double y, double z, double fist) {
        double out = Math.sqrt(x * x + z * z), k = fist * ON / Math.max(Math.max(out, y), 1e-6);
        return new double[]{x * k, z * k};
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
        return deep(p, q) > 0;
    }

    /** How deep two boxes cut into each other (blocks): the least that a look along any of their sides shows; 0: a gap between them. */
    public static double deep(double[] p, double[] q) {
        double dx = q[0] - p[0], dy = q[1] - p[1], dz = q[2] - p[2], least = Double.MAX_VALUE;
        double far = Math.sqrt(p[3] * p[3] + p[4] * p[4] + p[5] * p[5]) + Math.sqrt(q[3] * q[3] + q[4] * q[4] + q[5] * q[5]);
        if (dx * dx + dy * dy + dz * dz > far * far) {
            return 0;
        }
        for (int i = 6; i < 15; i += 3) {
            least = Math.min(least, Math.min(over(p, q, dx, dy, dz, p[i], p[i + 1], p[i + 2]), over(p, q, dx, dy, dz, q[i], q[i + 1], q[i + 2])));
            if (least <= 0) {
                return 0;
            }
        }
        for (int i = 6; i < 15; i += 3) {
            for (int j = 6; j < 15; j += 3) {
                double nx = p[i + 1] * q[j + 2] - p[i + 2] * q[j + 1], ny = p[i + 2] * q[j] - p[i] * q[j + 2],
                        nz = p[i] * q[j + 1] - p[i + 1] * q[j];
                if (nx * nx + ny * ny + nz * nz > 1e-9 && over(p, q, dx, dy, dz, nx, ny, nz) <= 0) {
                    return 0;
                }
            }
        }
        return least;
    }

    /** How far the two lie over each other seen along {@code n}; less than none: a gap. */
    private static double over(double[] p, double[] q, double dx, double dy, double dz, double nx, double ny, double nz) {
        double r = 0;
        for (int i = 0; i < 3; i++) {
            r += p[3 + i] * Math.abs(p[6 + 3 * i] * nx + p[7 + 3 * i] * ny + p[8 + 3 * i] * nz)
                    + q[3 + i] * Math.abs(q[6 + 3 * i] * nx + q[7 + 3 * i] * ny + q[8 + 3 * i] * nz);
        }
        return r - Math.abs(dx * nx + dy * ny + dz * nz);
    }

    /**
     * The lumps of {@code p}, meant to stand at {@code phi, curl}, standing {@code k} of the way there from pressed right
     * out (0 .. 1, and on to 2: shut), into {@code out} ({@link TulipShape#chain}), closing on the point {@code on} ({x, z}).
     */
    public static void chain(Petal p, double phi, double curl, double grow, double sink, double[] on, double k, double[] out) {
        if (k > 1) {
            TulipShape.chain(p, phi + (FIST_PHI - phi) * (k - 1), curl + (FIST_CURL - curl) * (k - 1), grow, 0, sink, on[0], on[1], out);
            return;
        }
        double f = PRESSED[0], c = PRESSED[1];
        TulipShape.chain(p, f + (phi - f) * k, c + (curl - c) * k, grow * (1 - SQUASHED * (1 - k)), PUSHED * (1 - k),
                sink + SUNK * (1 - k), on[0], on[1], out);
    }

    /**
     * How a petal meant to stand at {@code phi, curl} stands clear of all of an arm (and heart) in the {@code cup} and of
     * the {@code body} bent over it, as those beside see it: {how far closed ({@link #chain}), its size}, as near as can be
     * to how it is meant; where nothing is clear, as it cuts in least. Its foot is asked only of the body.
     */
    public static double[] fit(Petal p, double phi, double curl, double[] on, double[][] cup, double[][] body) {
        double best = Double.MAX_VALUE, least = Double.MAX_VALUE;
        double[] fits = {1, 1}, at = new double[TulipShape.CHAIN * p.sizes().length];
        for (double size : SIZES) {
            for (int i = 0; i <= 2 * STEPS; i++) { // from as meant, by turns farther out and farther in
                double k = 1 + (i % 2 == 0 ? i / 2 : -(i + 1) / 2) / (double) STEPS, off = YIELDS * (1 - size) + Math.abs(1 - k);
                if (off >= best) {
                    break;
                }
                chain(p, phi, curl, size, 0, on, k, at);
                double cut = 0;
                for (int o = 0; o < at.length; o += TulipShape.CHAIN) {
                    double[] lump = cube(at[o], at[o + 1], at[o + 2], at[o + 3], at[o + 4], at[o + 5], at[o + 6]);
                    for (double[] solid : body) {
                        cut = Math.max(cut, deep(lump, solid));
                    }
                    for (int s = 0; o > 0 && s < cup.length; s++) {
                        cut = Math.max(cut, deep(lump, cup[s]));
                    }
                }
                if (cut <= 0 || best == Double.MAX_VALUE && cut < least) {
                    best = cut <= 0 ? off : best;
                    least = cut;
                    fits = new double[]{k, size};
                }
            }
        }
        return fits;
    }

    /**
     * How far a petal meant to stand at {@code phi, curl} closes with {@code solids} in the cup ({@link #chain}: 0 pressed
     * right out .. 1 as meant): all the way if nothing is in it, else just short of the first of them it meets. Its foot
     * is not asked: it lies round the heart, out of sight under the hand.
     */
    public static double closed(Petal p, double phi, double curl, double grow, double[] on, double[][] solids) {
        double clear = 0, meets = -1;
        for (int i = 1; i <= STEPS && meets < 0 && solids.length > 0; i++) {
            double k = i / (double) STEPS;
            if (cuts(p, phi, curl, on, k, grow, solids)) {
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
            if (cuts(p, phi, curl, on, k, grow, solids)) {
                meets = k;
            } else {
                clear = k;
            }
        }
        return clear;
    }

    /** Whether a lump of {@code p} but its foot, standing as {@link #chain} has it, cuts into one of {@code solids}. */
    public static boolean cuts(Petal p, double phi, double curl, double[] on, double k, double grow, double[][] solids) {
        double[] at = new double[TulipShape.CHAIN * p.sizes().length];
        chain(p, phi, curl, grow, 0, on, k, at);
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
