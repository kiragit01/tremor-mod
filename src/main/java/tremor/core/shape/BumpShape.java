package tremor.core.shape;

import tremor.core.math.Vec3;
import tremor.core.noise.PerlinNoise;

/**
 * Displacement field of the bump along the surface normal (SPEC 6.1).
 * <p>
 * With {@code d = p - c}, {@code a = d·f} (along the motion) and {@code b = |d - a·f - (d·n)·n|} (across it, in the
 * tangent plane):
 * <pre>
 * h(p) = A·exp(-(a²/σa² + b²/σside²))                  main bump, σa = a >= 0 ? σfront : σback
 *      · (1 - k·exp(-(a + L)²/σt²))                      its back pulled down behind it (the trail), k <= 1
 *      + ε·A·noise(p, t)·exp(-(a²/σa² + b²/σside²))      jitter, faded with the bump
 * </pre>
 * The trail pulls the back down but never through 0: the back fades out as gently as the sides (the user: a crawling
 * tremor's sides end soft, its back in a cliff). It was a dip subtracted once, never drawn (a hole needs the real
 * blocks hidden), that only cut the back off along a straight line where it crossed the bump.
 * Within {@value #PLANE} block of its plane ({@code |d·n|}) the height is independent of where along the normal the
 * sample point lies (a step, a rough floor rise as the ground under them); farther off it fades softly, so the floor
 * before a wall a tremor is on does not rise in a strip as wide as the wall is near (the user: its hill stretched over
 * blocks it should not touch), and a wall by a tremor on the floor goes up a few blocks and ends soft, not cut off at
 * the band it is taken within ({@link #BAND}; the user: it went two blocks up the wall and stopped short).
 * <p>
 * A hill of great mass is torn ({@link BumpParams#ragged}, the owner: the huge one must be ragged, not a neat stepped
 * pyramid). The formula above is one smooth bell whatever its size, and its only roughness, the jitter, is a pebble's:
 * a hill four blocks across is rough anyway, by the grain of the blocks, but one twenty-five across is sampled by
 * hundreds of columns and comes out in even terraces round one middle. So with {@code ragged} the point is first
 * looked up pulled aside within the plane by a slow noise of the world, by up to {@link #WARP} of the hill's width (the
 * outline runs out in tongues and is bitten into bays, the crest is off the middle), and what the bell gives there is
 * cut down, never raised: to a share by clefts (the creases of a second noise, a block or two wide) and by hollows (a
 * noise a quarter as wide as the huge one, so that several heads with saddles between always lie within it wherever
 * it stands; half as wide, the whole hill stood in one hollow at an unlucky place, three blocks high), and
 * then by so many blocks taken off by the grit of each block (a hash of the voxel: no two neighbours end level, down
 * to its foot; taken off as a share it left the low flanks in even terraces). Taken off as blocks too, the hollows
 * ate the flanks whole and left a hill of mass 16 ten blocks across. All of it lies in the world, not on the hill: as the hill
 * crawls on, each block rises as far as its own place lets it. The hollows and the outline sway slowly in time, so
 * that it heaves while it stands.
 * All methods are allocation-free and thread-safe.
 */
public final class BumpShape {
    /** Within this far of its plane (blocks, along the normal) the bump is as on it; beyond, it fades over {@link #OFF_SIGMA}. */
    public static final double PLANE = 0.5;
    static final double OFF_SIGMA = 1.5;
    /** How far off its plane voxels are taken for it at all ({@code SurfaceCollector}): it has faded out by then. */
    public static final double BAND = PLANE + 2.2 * OFF_SIGMA;
    /** Points with {@code |h|} below this are not rendered (SPEC 6.1). */
    public static final double RENDER_THRESHOLD = 0.05;
    /**
     * Up to this height (blocks) a copy is drawn lower than its field says ({@link #shown}), so that it starts from
     * its block.
     */
    public static final double EMERGE = 0.3;

    /**
     * The height a copy is drawn at where its field is {@code h}: nothing up to {@link #RENDER_THRESHOLD}, where it is
     * first drawn, then catching up with {@code h} by {@value #EMERGE}, and {@code h} from there on. A copy showed at
     * once {@value #RENDER_THRESHOLD} of a block over the block it is of, and went the same way: its coming and going
     * could be seen (the user: it should start right from the block). Now it rises out of the block and sinks back
     * into it.
     */
    public static double shown(double h) {
        if (h >= EMERGE) {
            return h;
        }
        return h <= RENDER_THRESHOLD ? 0 : EMERGE * (h - RENDER_THRESHOLD) / (EMERGE - RENDER_THRESHOLD);
    }

    /** A torn hill's outline is pulled aside by up to this share of its width ({@code σside}), times {@code ragged}. */
    static final double WARP = 0.7;
    /**
     * The noise that pulls it runs over this many blocks, the hollows' over this many: lengths of the world, not of
     * the hill. Measured in the hill's widths they slid across the whole hill whenever it grew or shrank a little (the
     * world's own coordinates times a changing scale), and the ground jumped where hills joined.
     */
    static final double WARP_SPAN = 11, HOLLOW_SPAN = 6;
    /**
     * In a hollow a torn hill rises to this share less, in a cleft to this share less; the grit of a block takes up
     * to this share of the hill's full height off it, as blocks.
     */
    static final double HOLLOWS = 0.55, CLEFTS = 0.4, GRIT = 0.15;
    /** The grit is whole where the bell is this share of its height or more, and fades out with it toward the rim. */
    static final double GRIT_FROM = 0.3;
    /** Clefts lie about this far apart (blocks) and are this wide (a share of that) each side of their crease. */
    static final double CLEFT_SPAN = 7, CLEFT_WIDTH = 0.1;
    /**
     * How far the hollows and the outline sway in time (in their noise's own lattice): slowly there and back, on
     * whole numbers of turns of the jitter's period, so the wrapped clock ({@link #JITTER_PERIOD_SECONDS}) shows no seam.
     */
    static final double SWAY = 0.35;

    /** Perlin noise seldom leaves ±0.7: stretched by this and clamped, it fills ±1. */
    static final double NOISE_GAIN = 1.4;

    /** How far beyond the smooth bell's reach a torn hill's outline may be pulled (blocks). */
    public static double warpReach(BumpParams params) {
        return params.ragged() * WARP * params.sigmaSide();
    }

    /** Spatial frequency of the jitter noise, per block. */
    public static final double JITTER_FREQUENCY = 0.55;
    /** Drift of the jitter noise along its y axis, per second. */
    public static final double JITTER_SPEED = 1.7;
    /**
     * Period of the jitter in time, seconds: time moves the noise's y by {@code t·}{@link #JITTER_SPEED} and
     * {@link PerlinNoise} repeats every 256 lattice units, so the shape at {@code t} and {@code t + period} is the
     * same. An animation clock may be taken modulo this to keep it small (it is sent as a float).
     */
    public static final double JITTER_PERIOD_SECONDS = 256.0 / JITTER_SPEED;

    private BumpShape() {
    }

    /** Deterministic part of the shape (main bump minus trailing dip) at world point {@code (px, py, pz)}. */
    public static double height(BumpParams params, BumpFrame frame, double px, double py, double pz) {
        return evaluate(params, frame, px, py, pz, Double.NaN, PLANE);
    }

    /**
     * Full shape including the jitter term {@code ε·A·noise(p·F, p.y·F + t·S, p.z·F)·envelope(p)} with
     * {@code F = }{@link #JITTER_FREQUENCY} and {@code S = }{@link #JITTER_SPEED}.
     * <p>
     * Deviation from the literal SPEC formula: the jitter is faded by the envelope of the bump ({@code 0..1}).
     * Unfaded, it would make the whole influence disc tremble by up to {@code ε·A} and end in a visible hard edge at
     * its radius; faded by the trail too, it raised copies on and off behind the bump.
     *
     * @param timeSeconds animation time in seconds
     */
    public static double height(BumpParams params, BumpFrame frame, double px, double py, double pz,
                                double timeSeconds) {
        return evaluate(params, frame, px, py, pz, timeSeconds, PLANE);
    }

    /**
     * The shape (with the jitter unless {@code timeSeconds} is NaN) on ground that is the bump's own as far as
     * {@code plane} blocks off its plane instead of {@link #PLANE}: as on the plane within that, fading as ever beyond.
     * The point is not moved onto the plane for it: what tears a hill lies in the world, and looked up where the point
     * was moved to, the grit of every block was drawn anew, row after row, as the plane sank with the huge one's
     * middle into a pond, a trench or a tunnel, and the ground jumped by up to a block (the escapes' pop counter).
     */
    public static double height(BumpParams params, BumpFrame frame, double px, double py, double pz,
                                double timeSeconds, double plane) {
        return evaluate(params, frame, px, py, pz, timeSeconds, plane);
    }

    /** Shared evaluation; {@code timeSeconds = NaN} skips the jitter term. */
    private static double evaluate(BumpParams params, BumpFrame frame, double px, double py, double pz,
                                   double timeSeconds, double plane) {
        Vec3 c = frame.center(), n = frame.normal(), f = frame.forward();
        double dx = px - c.x(), dy = py - c.y(), dz = pz - c.z();
        Vec3 toward = params.reach();
        if (toward != null) {
            // Drawn out toward its prey: a point on that side is looked up nearer the middle, as far as it lies that
            // way over the stretch (1 + |reach|), within the plane; the other side and the field's grain as they are.
            double rn = toward.x() * n.x() + toward.y() * n.y() + toward.z() * n.z();
            double tx = toward.x() - rn * n.x(), ty = toward.y() - rn * n.y(), tz = toward.z() - rn * n.z();
            double length = Math.sqrt(tx * tx + ty * ty + tz * tz);
            double u = length > 1e-9 ? (dx * tx + dy * ty + dz * tz) / length : 0;
            if (u > 0) {
                double pull = u / (1 + length);
                dx -= pull * tx;
                dy -= pull * ty;
                dz -= pull * tz;
            }
        }
        double a = dx * f.x() + dy * f.y() + dz * f.z();
        double along = dx * n.x() + dy * n.y() + dz * n.z();
        double rx = dx - a * f.x() - along * n.x();
        double ry = dy - a * f.y() - along * n.y();
        double rz = dz - a * f.z() - along * n.z();
        double b2 = rx * rx + ry * ry + rz * rz;

        double amplitude = params.amplitude();
        double sigmaSide = params.sigmaSide();
        double ragged = params.ragged();
        double whole = 1, grit = 0;
        if (ragged > 0) {
            double sway1 = 0, sway2 = 0;
            if (!Double.isNaN(timeSeconds)) {
                double turn = 2 * Math.PI * timeSeconds / JITTER_PERIOD_SECONDS;
                sway1 = SWAY * Math.sin(9 * turn);
                sway2 = SWAY * Math.cos(7 * turn);
            }
            // The outline: looked up aside within the plane, along two ways of the world's (u = n × z, or n × x where
            // the normal lies along z, and v = n × u), not the hill's own: pulled along its heading and across it, the
            // whole outline swung round with the hill as it turned, and the ground jumped as the huge one set off.
            double fw = 1 / WARP_SPAN, reach = ragged * WARP * sigmaSide;
            double wu = reach * unit(PerlinNoise.noise(px * fw + 31.7, py * fw + sway1, pz * fw - 12.3));
            double wv = reach * unit(PerlinNoise.noise(px * fw - 47.1, py * fw + sway2, pz * fw + 85.9));
            double ux, uy, uz;
            if (Math.abs(n.z()) < 0.9) {
                ux = n.y();
                uy = -n.x();
                uz = 0;
            } else {
                ux = 0;
                uy = n.z();
                uz = -n.y();
            }
            double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
            ux /= ul;
            uy /= ul;
            uz /= ul;
            double vx = n.y() * uz - n.z() * uy, vy = n.z() * ux - n.x() * uz, vz = n.x() * uy - n.y() * ux;
            double ox = wu * ux + wv * vx, oy = wu * uy + wv * vy, oz = wu * uz + wv * vz;
            double of = ox * f.x() + oy * f.y() + oz * f.z();
            a += of;
            rx += ox - of * f.x();
            ry += oy - of * f.y();
            rz += oz - of * f.z();
            b2 = rx * rx + ry * ry + rz * rz;

            // What is left of the bell there: clefts, hollows, the grit of the block.
            double fh = 1 / HOLLOW_SPAN;
            double hollow = 0.5 + 0.5 * unit(PerlinNoise.noise(px * fh + 7.9, py * fh + sway2, pz * fh + 3.3));
            double crease
 = Math.abs(PerlinNoise.noise(px / CLEFT_SPAN - 19.4, py / CLEFT_SPAN, pz / CLEFT_SPAN + 54.2));
            double cleft = crease < CLEFT_WIDTH ? 1 - crease / CLEFT_WIDTH : 0;
            whole = (1 - ragged * CLEFTS * cleft) * (1 - ragged * HOLLOWS * hollow);
            grit = ragged * GRIT * grit(px, py, pz);
        }
        double side = b2 / (sigmaSide * sigmaSide);
        double sigmaA = a >= 0 ? params.sigmaFront() : params.sigmaBack();
        double off = Math.abs(along) - plane;
        double bump = Math.exp(-(a * a / (sigmaA * sigmaA) + side + (off > 0 ? off * off / (OFF_SIGMA * OFF_SIGMA) : 0)));
        if (ragged > 0) {
            // The torn hill's own bell from here on: what the clefts, the hollows and the grit leave of it.
            bump = Math.max(0, bump * whole - grit * Math.min(1, bump / GRIT_FROM));

        }
        double h = amplitude * bump;


        double trailDepth = params.trailDepth();
        if (trailDepth > 0) {
            double t = a + params.trailLag();
            double trailSigma = params.trailSigma();
            h *= 1 - trailDepth * Math.exp(-t * t / (trailSigma * trailSigma));
        }

        double jitter = params.jitter();
        if (jitter == 0 || Double.isNaN(timeSeconds)) {
            return h;
        }
        double noise = PerlinNoise.noise(px * JITTER_FREQUENCY,
                py * JITTER_FREQUENCY + timeSeconds * JITTER_SPEED,
                pz * JITTER_FREQUENCY);
        return h + jitter * amplitude * noise * bump;
    }

    /** Perlin noise stretched to fill ±1 ({@link #NOISE_GAIN}). */
    private static double unit(double noise) {
        return Math.max(-1, Math.min(1, noise * NOISE_GAIN));
    }

    /** The grit of the block the point lies in: 0..1 by a hash of the voxel, the same wherever in it. */
    private static double grit(double px, double py, double pz) {
        long h = (long) Math.floor(px) * 0x9E3779B97F4A7C15L ^ (long) Math.floor(py) * 0xC2B2AE3D27D4EB4FL
                ^ (long) Math.floor(pz) * 0x165667B19E3779F9L;
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        return ((h ^ (h >>> 31)) >>> 11) * 0x1.0p-53;
    }

}
