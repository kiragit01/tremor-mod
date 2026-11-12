package tremor.core.depth;

import java.util.List;

/**
 * A shape for the Depth's creature, to be looked at as a model ({@link DepthModel}, {@code /tremor depth model form}):
 * its body as a field over its own space ({@code u} along it from the head, {@code v} up, {@code w} across, the eye on
 * the {@code -w} side, all in real blocks) that is negative inside, with the maw carved in as a funnel at the head's
 * front; what each part is made of; where the eye is; and the loose blocks that are no part of the body's skin (the
 * frayed tail, the teeth, a crest, legs, a lure, the trees on its back).
 */
public interface DepthForm {
    /** What a part is made of: the skin of the family shown, dark flesh, or a block of the world it ate. */
    int SKIN = 0, FLESH = 1, STONE = 2, DIRT = 3, COARSE_DIRT = 4, PODZOL = 5, MOSS = 6, GRAVEL = 7, COAL = 8,
            IRON = 9, COPPER = 10, ANDESITE = 11, TUFF = 12, LOG = 13, TOOTH = 14, CHAIN = 15, LANTERN = 16,
            ROOTED_DIRT = 17;
    String[] NAMES = {"teardrop", "moray", "mountain", "segments", "angler", "formless", "world", "livinghide"};

    static DepthForm of(int index) {
        return switch (index) {
            case 1 -> DepthMoray.INSTANCE;
            case 2 -> DepthMountain.INSTANCE;
            case 3 -> DepthSegments.INSTANCE;
            case 4 -> DepthAngler.INSTANCE;
            case 5 -> DepthFormless.INSTANCE;
            case 6 -> DepthWorld.INSTANCE;
            case 7 -> DepthLivingHide.INSTANCE;
            default -> DepthTeardrop.INSTANCE;
        };
    }

    /** The box the body and its pieces lie in: u, v and w from and to (real blocks). */
    double[] bounds();

    /** How far {@code (u, v, w)} lies outside the body (negative inside), about in blocks near the surface. */
    double outside(double u, double v, double w);

    /** As {@link #outside} with the maw shut: the head whole, as the plates close it ({@link DepthMaw}). */
    double closed(double u, double v, double w);

    /** The maw: {@code {u, v, w}} of its rim's middle at the head's front, its radius and its throat's depth. */
    double[] maw();

    /** What the body is made of at {@code (u, v, w)}: {@link #SKIN} and the rest. */
    default int material(double u, double v, double w) {
        return SKIN;
    }

    /** A shade factor for the body at {@code (u, v, w)}: 1, darker down the maw's throat. */
    double shade(double u, double v, double w);

    /** The eye's middle on the surface (real {@code u, v, w}). */
    double[] eye();

    /** The pieces: each {u, v, w, size, material} (its middle and its side in real blocks). */
    List<double[]> pieces();

    /** Whether the form never holds still: its skin moves ({@link #move}) and its pieces travel ({@link #pieces(double)}). */
    default boolean living() {
        return false;
    }

    /**
     * How far the skin at {@code (u, v, w)} stands out of the form's shape at {@code t} seconds (real blocks, outward;
     * each block moves along its own axis by it, as the creature's breath and funnel move it).
     */
    default double move(double u, double v, double w, double t) {
        return 0;
    }

    /** The pieces at {@code t} seconds. */
    default List<double[]> pieces(double t) {
        return pieces();
    }

    /** A smooth noise of time alone, 0..1, never repeating: two incommensurate rates over hashed values. */
    static double drift(double t, int seed) {
        return 0.6 * DepthLook.noise(t, seed * 7.13) + 0.4 * DepthLook.noise(t * 1.618 + 3.7, seed * 3.31 + 19);
    }

    /**
     * 0 most of the time, now and then rising to 1, holding a while and falling back, at uneven times of its own
     * (never a loop): the drift of time past a threshold, steepened, so it starts and stops of a sudden yet smoothly.
     */
    static double bursts(double t, double rate, int seed) {
        double x = Math.max(0, Math.min(1, (drift(t * rate, seed) - 0.5) * 5));
        return x * x * (3 - 2 * x);
    }

    // ---- shared ----

    /** A field over the body's space, negative inside. */
    interface Field {
        double at(double u, double v, double w);
    }

    /** The surface point met going from {@code (u, v, w)} (inside) along {@code (du, dv, dw)} (unit). */
    static double[] surface(Field f, double u, double v, double w, double du, double dv, double dw) {
        double t = 0;
        while (f.at(u + du * t, v + dv * t, w + dw * t) < 0 && t < 2000) {
            t += 1;
        }
        double lo = t - 1, hi = t;
        for (int n = 0; n < 24; n++) {
            double mid = (lo + hi) / 2;
            if (f.at(u + du * mid, v + dv * mid, w + dw * mid) < 0) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return new double[]{u + du * hi, v + dv * hi, w + dw * hi};
    }

    /** The outward normal of the body at {@code (u, v, w)}, unit. */
    static double[] normal(Field f, double u, double v, double w) {
        double h = 0.5;
        double[] g = {f.at(u + h, v, w) - f.at(u - h, v, w), f.at(u, v + h, w) - f.at(u, v - h, w),
                f.at(u, v, w + h) - f.at(u, v, w - h)};
        double l = Math.max(1e-9, Math.sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2]));
        return new double[]{g[0] / l, g[1] / l, g[2] / l};
    }

    /**
     * The maw's cavity, negative inside: a funnel going in along {@code +u} from {@code mu} (the head's front at its
     * middle) round {@code (mv, mw)}, its rim {@code radius} round and uneven, narrowing to a quarter at {@code deep}
     * and closed there, open to the front (as the chase's maw: {@code DepthRenderer.mawInside}).
     */
    static double mawCavity(double u, double v, double w, double mu, double mv, double mw, double radius, double deep) {
        double dv = v - mv, dw = w - mw, t = Math.max(0, (u - mu) / deep);
        double rim = radius * (1 - 0.75 * Math.min(1, t)) * (1 + 0.12 * Math.sin(3 * Math.atan2(dv, dw) + 1)
                + 0.07 * Math.sin(7 * Math.atan2(dv, dw) + 2.3));
        return Math.max(Math.hypot(dv, dw) - rim, u - mu - deep);
    }

    /** The throat's darkening: from most of the light at the rim to a tenth at its back, as the chase's maw. */
    static double throatShade(double u, double v, double w, double mu, double mv, double mw, double radius,
                              double deep) {
        if (mawCavity(u, v, w, mu, mv, mw, radius, deep) > 12 || u < mu - 6) {
            return 1;
        }
        return 0.85 - 0.75 * Math.max(0, Math.min(1, (u - mu) / deep));
    }

    /** Where the head's front lies at {@code (v, w)}: the first {@code u} from {@code from} on that is inside (NaN if none). */
    static double front(Field f, double from, double v, double w) {
        for (double u = from; u < from + 600; u += 0.5) {
            if (f.at(u, v, w) < 0) {
                return u;
            }
        }
        return Double.NaN;
    }

    /**
     * The teeth round a maw's rim (as the chase's, {@code DepthRenderer.teeth}, still): three uneven rows of pale
     * blocks a block each, each tooth a run pointing in toward the maw's middle and a little forward, the inner row's
     * fangs up to {@code longest} long, the outer ones one or two. Into {@code into} as pieces.
     */
    static void teeth(DepthForm f, List<double[]> into, double mv, double mw, double radius, double frontFrom,
                      int longest, int seed) {
        for (int row = 0; row < 3; row++) {
            double ring = radius + 0.4 + row * 1.3;
            int n = Math.max(6, (int) (2 * Math.PI * ring / 1.7));
            for (int k = 0; k < n; k++) {
                double theta = 2 * Math.PI * (k + 0.6 * (DepthLook.unit(row, k, seed, 7) - 0.5)) / n;
                double base = radius * (1 + 0.12 * Math.sin(3 * theta + 1) + 0.07 * Math.sin(7 * theta + 2.3)) + 0.4
                        + row * 1.3;
                int length = row == 0 ? 2 + (int) (DepthLook.unit(row, k, seed, 8) * (longest - 1))
                        : 1 + (int) (DepthLook.unit(row, k, seed, 8) * (3 - row));
                double v0 = mv + base * Math.sin(theta), w0 = mw + base * Math.cos(theta);
                double u0 = front(f::outside, frontFrom, v0, w0);
                if (Double.isNaN(u0) || u0 > frontFrom + 200) {
                    continue; // past the head's outline: no rim there
                }
                for (int m = 0; m < length; m++) {
                    double r = Math.max(0, base - m * 0.9);
                    into.add(new double[]{u0 - 0.6 - m * 0.35, mv + r * Math.sin(theta), mw + r * Math.cos(theta), 1,
                            TOOTH});
                }
            }
        }
    }

    /**
     * The tail fraying into loose blocks from {@code from} to {@code to} along it: denser where the body still is,
     * thinning out and spreading wider behind it, each a little smaller the farther it has come loose; round the tail's
     * line {@code (v(u), w(u))} within {@code radius(u)}.
     */
    static void fray(List<double[]> into, double from, double to, java.util.function.DoubleUnaryOperator radius,
                     java.util.function.DoubleUnaryOperator lineV, java.util.function.DoubleUnaryOperator lineW,
                     int count, int seed, int[] materials) {
        for (int n = 0; n < count; n++) {
            double t = Math.pow(DepthLook.unit(n, seed, 1, 21), 1.6);
            double u = from + (to - from) * t;
            double spread = radius.applyAsDouble(u) * (0.6 + 1.8 * t);
            double a = 2 * Math.PI * DepthLook.unit(n, seed, 2, 22), r = spread * Math.sqrt(DepthLook.unit(n, seed, 3, 23));
            double size = 2 + 5 * (1 - t) * DepthLook.unit(n, seed, 4, 24) + DepthLook.unit(n, seed, 5, 25);
            int material = materials[(int) (DepthLook.unit(n, seed, 6, 26) * materials.length)];
            into.add(new double[]{u, lineV.applyAsDouble(u) + r * Math.sin(a), lineW.applyAsDouble(u) + r * Math.cos(a),
                    size, material});
        }
    }

    /** Smooth union of two fields, blended over about {@code k} blocks. */
    static double smin(double a, double b, double k) {
        double h = Math.max(0, Math.min(1, 0.5 + 0.5 * (b - a) / k));
        return b + (a - b) * h - k * h * (1 - h);
    }

    /** An ellipsoid's field (about in blocks near its surface). */
    static double ellipsoid(double x, double y, double z, double a, double b, double c) {
        double k = Math.sqrt(x * x / (a * a) + y * y / (b * b) + z * z / (c * c));
        return (k - 1) * Math.min(a, Math.min(b, c));
    }
}
