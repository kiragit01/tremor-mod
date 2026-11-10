package tremor.core.shape;

import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import tremor.core.math.Vec3;
import tremor.core.noise.PerlinNoise;

/**
 * One frame of the wave of the wasteland: a wall of ground rolling over a flat plain, with a swarm of separate hills
 * running ahead of it that the wall keeps swallowing and letting out again. With {@code d} how far a point lies ahead
 * of the front line now and {@code s} where it lies along the line, the height is
 * <pre>
 * grow(age) · max( crest(s, t) · profile(d),  max_i bump_i(p, t) )
 * </pre>
 * where the profile rises steeply in front of the crest and falls away gently behind it, the crest wanders between
 * {@value #CREST_MIN} and {@value #CREST_MAX} blocks along the front and in time (Perlin noise), and every bump of the
 * swarm sits at its own place along the front, a slowly swinging distance ahead of the crest. Taking the highest of
 * them, rather than the sum, keeps the bound honest and lets the wall swallow a hill without growing out of it. All
 * of it grows from nothing over the first seconds, and every term is continuous in space and time, so nothing pops.
 * Away from the player it fades out ({@link #VIEW_NEAR}..{@link #VIEW_FAR}), so it rises out of the plain where the
 * drawn region ends. Height does not depend on {@code y}: the plain is flat. Pure math, immutable.
 */
public final class FrontField implements GroundField {
    public static final double CREST_MIN = 4;
    public static final double CREST_MAX = 9;
    /**
     * Width of the steep face in front of the crest (Gaussian, blocks): no narrower, or the face of a crest at its
     * highest rises under a point faster than 0.6 blocks a tick at the wave's speed, which the renderer's pop check
     * counts as a jump.
     */
    public static final double FACE = 3.5;
    /** Width of the gentle back behind the crest (Gaussian, blocks). */
    public static final double BACK = 10;
    /** Seconds the whole field takes to grow from nothing. */
    public static final double GROW_SECONDS = 3;
    /** Beyond this far ahead of the front, and this far behind it, nothing is left to draw (blocks). */
    static final double REACH_AHEAD = 40;
    static final double REACH_BEHIND = 50;
    /** The swarm runs this far ahead of the crest, the distance swinging between the two (blocks). */
    static final double SWARM_NEAR = 6;
    static final double SWARM_FAR = 30;
    /** How far along the front, either side of its origin, the swarm is scattered (blocks). */
    static final double SWARM_SPAN = 36;
    static final double BUMP_WIDTH = 3;
    static final double BUMP_MIN = 2;
    static final double BUMP_MAX = 4;
    public static final double SCAN_RADIUS = 72;
    /**
     * The wave fades out between these distances from the viewer (blocks), so it rises out of the plain as it comes
     * into the drawn region instead of being cut off at its edge; the outer one stays within the scan wherever the
     * scan's centre lags behind the viewer (by up to {@code SCAN_RADIUS - VIEW_FAR}).
     */
    public static final double VIEW_NEAR = 44, VIEW_FAR = 60;
    /** Enough for the plain's low relief over and under the scan's centre. */
    public static final int SCAN_HEIGHT = 5;

    private final double originX, originZ, dirX, dirZ, speed, age, grow, seedZ;
    private final Vec3 scanCenter;
    private final double viewX, viewZ;
    private final double[] bumpS, bumpAhead, bumpHeight;

    /**
     * @param originX    where the front line crosses its axis when the wave starts
     * @param dirX       direction the front moves in (horizontal; normalised here)
     * @param speed      blocks per second
     * @param seed       picks the swarm and the noise of the crest
     * @param ageSeconds seconds since the wave started (negative: not yet, nothing)
     * @param scanCenter centre of the region scanned for the ground (near the player)
     * @param viewer     where the player is: the wave fades out from {@value #VIEW_NEAR} to {@value #VIEW_FAR} blocks
     *                   around it; null for no fading
     */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double speed, long seed,
                      double ageSeconds, Vec3 scanCenter, Vec3 viewer) {
        double len = Math.hypot(dirX, dirZ);
        if (!(len > 0) || !Double.isFinite(speed) || !Double.isFinite(ageSeconds)) {
            throw new IllegalArgumentException("bad front: dir " + dirX + "," + dirZ + " speed " + speed);
        }
        this.originX = originX;
        this.originZ = originZ;
        this.dirX = dirX / len;
        this.dirZ = dirZ / len;
        this.speed = speed;
        this.age = ageSeconds;
        this.scanCenter = Objects.requireNonNull(scanCenter, "scanCenter");
        this.viewX = viewer == null ? Double.NaN : viewer.x();
        this.viewZ = viewer == null ? Double.NaN : viewer.z();
        double g = Math.max(0, Math.min(1, ageSeconds / GROW_SECONDS));
        this.grow = g * g * (3 - 2 * g);
        SplittableRandom random = new SplittableRandom(seed);
        this.seedZ = random.nextDouble(0, 200);
        int n = 10 + random.nextInt(5);
        bumpS = new double[n];
        bumpAhead = new double[n];
        bumpHeight = new double[n];
        for (int i = 0; i < n; i++) {
            double s = random.nextDouble(-SWARM_SPAN, SWARM_SPAN);
            double sway = random.nextDouble(0.1, 0.3), swayPhase = random.nextDouble(0, 2 * Math.PI);
            double swing = random.nextDouble(0.15, 0.3), swingPhase = random.nextDouble(0, 2 * Math.PI);
            double height = random.nextDouble(BUMP_MIN, BUMP_MAX), bob = random.nextDouble(0.6, 1.2);
            double mid = (SWARM_NEAR + SWARM_FAR) / 2, half = (SWARM_FAR - SWARM_NEAR) / 2;
            bumpS[i] = s + 3 * Math.sin(sway * ageSeconds + swayPhase);
            bumpAhead[i] = mid + half * Math.sin(swing * ageSeconds + swingPhase);
            // A hill breathes a little as it runs; never below the least height of the swarm.
            bumpHeight[i] = height * (0.9 + 0.1 * Math.sin(bob * ageSeconds + swingPhase));
        }
    }

    /** How far the point lies ahead of the front line now (negative: behind it). */
    public double ahead(double x, double z) {
        return (x - originX) * dirX + (z - originZ) * dirZ - speed * age;
    }

    /** The crest's height at a place along the front, now, before the growth: {@value #CREST_MIN}..{@value #CREST_MAX}. */
    double crest(double s) {
        double t = age;
        double n = 0.7 * PerlinNoise.noise(s / 22 + 0.31, t * 0.12, seedZ)
                + 0.3 * PerlinNoise.noise(s / 7 + 0.77, t * 0.3, seedZ + 31.7);
        double mid = (CREST_MIN + CREST_MAX) / 2, half = (CREST_MAX - CREST_MIN) / 2;
        return mid + half * Math.max(-1, Math.min(1, 1.6 * n));
    }

    /** Steep in front of the crest, gentle behind it; 1 at the crest. */
    static double profile(double d) {
        double w = d >= 0 ? d / FACE : d / BACK;
        return Math.exp(-w * w);
    }

    @Override
    public double at(double x, double y, double z) {
        if (grow <= 0) {
            return 0;
        }
        double d = ahead(x, z);
        if (d > REACH_AHEAD || d < -REACH_BEHIND) {
            return 0;
        }
        double view = 1;
        if (!Double.isNaN(viewX)) {
            double r = Math.hypot(x - viewX, z - viewZ);
            if (r >= VIEW_FAR) {
                return 0;
            }
            double v = Math.max(0, Math.min(1, (VIEW_FAR - r) / (VIEW_FAR - VIEW_NEAR)));
            view = v * v * (3 - 2 * v);
        }
        double s = (x - originX) * -dirZ + (z - originZ) * dirX;
        double h = crest(s) * profile(d);
        for (int i = 0; i < bumpS.length; i++) {
            double ds = s - bumpS[i], dd = d - bumpAhead[i];
            double r2 = (ds * ds + dd * dd) / (BUMP_WIDTH * BUMP_WIDTH);
            if (r2 < 16) {
                h = Math.max(h, bumpHeight[i] * Math.exp(-r2));
            }
        }
        return h * grow * view;
    }

    /** The highest the crest can be, times the growth. */
    @Override
    public double maxHeight() {
        return CREST_MAX * grow;
    }

    /** Everything near the front or ahead of it is about to be lifted by the wall at its highest. */
    @Override
    public double ahead(double x, double y, double z) {
        double d = ahead(x, z);
        return d < -REACH_BEHIND || d > 2 * SCAN_RADIUS ? 0 : CREST_MAX;
    }

    @Override
    public Vec3 scanCenter() {
        return scanCenter;
    }

    @Override
    public double scanRadius() {
        return SCAN_RADIUS;
    }

    @Override
    public int scanHeight() {
        return SCAN_HEIGHT;
    }

    @Override
    public boolean scanFollows() {
        return true;
    }

    @Override
    public List<AwakeningField.Ring> rings() {
        return List.of();
    }

    @Override
    public double ringShare(double x, double y, double z) {
        return 0;
    }

    @Override
    public List<Heave> heaves() {
        return List.of();
    }
}
