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
 * Away from the player it fades out toward the edge of the drawn region, so it rises out of the plain there, and it
 * fades out sideways at both ends of a front about {@code 2 HALF_WIDTH} wide, ragged. Dust is shaken off the face
 * near the viewer ({@link #heaves}). Height does not depend on {@code y}: the plain is flat. Pure math, immutable.
 */
public final class FrontField implements GroundField {
    /** The crest wanders between these (blocks): about 16 high on average, a wall that towers over the player. */
    public static final double CREST_MIN = 11;
    public static final double CREST_MAX = 22;
    /** Width of the steep face in front of the crest (Gaussian, blocks), wide enough to read as a slope of ground. */
    public static final double FACE = 8;
    /** Width of the long back behind the crest (Gaussian, blocks). */
    public static final double BACK = 20;
    /** Seconds the whole field takes to grow from nothing. */
    public static final double GROW_SECONDS = 3;
    /** Beyond this far ahead of the front, and this far behind it, nothing is left to draw (blocks). */
    static final double REACH_AHEAD = 40;
    static final double REACH_BEHIND = 70;
    /** The swarm runs this far ahead of the crest, the distance swinging between the two (blocks). */
    static final double SWARM_NEAR = 6;
    static final double SWARM_FAR = 22;
    /** How far along the front, either side of its origin, the swarm is scattered (blocks). */
    static final double SWARM_SPAN = 95;
    static final double BUMP_WIDTH = 4;
    static final double BUMP_MIN = 4;
    static final double BUMP_MAX = 9;
    /** The largest region scanned for the ground (blocks); the client takes less with a shorter render distance. */
    public static final double MAX_SCAN_RADIUS = 200;
    /**
     * The scan's centre follows the viewer once the viewer is this far from it (blocks), and the wave fades out over
     * {@code VIEW_BAND} blocks up to this far inside the scan's edge, so it rises out of the plain as it comes into the
     * drawn region instead of being cut off there, wherever the centre lags behind the viewer.
     */
    public static final double FOLLOW = 24, VIEW_BAND = 20;
    /**
     * The wave is not endless sideways: full within about HALF_WIDTH - SIDE_FADE of its axis, nothing beyond about
     * HALF_WIDTH (blocks), the ends ragged by up to SIDE_RAGGED.
     */
    static final double HALF_WIDTH = 110, SIDE_FADE = 30, SIDE_RAGGED = 10;
    /**
     * Dust is shaken off the moving face at points this far apart along the front, within this far of the viewer
     * (beyond it the haze hides it), each spot this wide and as busy as a hill whose peak moves a block a second.
     */
    static final double DUST_SPACING = 22, DUST_REACH = 100, DUST_RADIUS = 5, DUST_RATE = 1;
    /** Enough for the plain's low relief over and under the scan's centre. */
    public static final int SCAN_HEIGHT = 5;

    private final double originX, originZ, dirX, dirZ, travelled, age, grow, seedZ;
    private final Vec3 scanCenter;
    private final double viewX, viewZ, scanRadius, viewNear, viewFar;
    private final double[] bumpS, bumpAhead, bumpHeight;

    /**
     * @param originX    where the front line crosses its axis when the wave starts
     * @param dirX       direction the front moves in (horizontal; normalised here)
     * @param travelled  how far the front line has moved from its origin ({@link FrontTrajectory}), never less than
     *                   before: its pace changes, it never steps back
     * @param seed       picks the swarm and the noise of the crest
     * @param ageSeconds seconds since the wave started (negative: not yet, nothing)
     * @param scanCenter centre of the region scanned for the ground (near the player)
     * @param viewer     where the player is: the wave fades out toward the scan's edge around it ({@link #FOLLOW},
     *                   {@link #VIEW_BAND}); null for no fading
     * @param scanRadius radius of the region scanned, more than {@code FOLLOW + VIEW_BAND}
     */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double travelled, long seed,
                      double ageSeconds, Vec3 scanCenter, Vec3 viewer, double scanRadius) {
        double len = Math.hypot(dirX, dirZ);
        if (!(len > 0) || !Double.isFinite(travelled) || !Double.isFinite(ageSeconds)
                || !(scanRadius > FOLLOW + VIEW_BAND)) {
            throw new IllegalArgumentException("bad front: dir " + dirX + "," + dirZ + " travelled " + travelled);
        }
        this.originX = originX;
        this.originZ = originZ;
        this.dirX = dirX / len;
        this.dirZ = dirZ / len;
        this.travelled = travelled;
        this.age = ageSeconds;
        this.scanCenter = Objects.requireNonNull(scanCenter, "scanCenter");
        this.viewX = viewer == null ? Double.NaN : viewer.x();
        this.viewZ = viewer == null ? Double.NaN : viewer.z();
        this.scanRadius = scanRadius;
        this.viewFar = scanRadius - FOLLOW;
        this.viewNear = viewFar - VIEW_BAND;
        double g = Math.max(0, Math.min(1, ageSeconds / GROW_SECONDS));
        this.grow = g * g * (3 - 2 * g);
        SplittableRandom random = new SplittableRandom(seed);
        this.seedZ = random.nextDouble(0, 200);
        int n = 16 + random.nextInt(7);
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
        return (x - originX) * dirX + (z - originZ) * dirZ - travelled;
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
            if (r >= viewFar) {
                return 0;
            }
            double v = Math.max(0, Math.min(1, (viewFar - r) / (viewFar - viewNear)));
            view = v * v * (3 - 2 * v);
        }
        double s = (x - originX) * -dirZ + (z - originZ) * dirX;
        if (Math.abs(s) >= HALF_WIDTH + SIDE_RAGGED) {
            return 0;
        }
        double edge = HALF_WIDTH + SIDE_RAGGED * PerlinNoise.noise(s / 13 + 0.41, age * 0.2, seedZ + 57.3);
        double side = Math.max(0, Math.min(1, (edge - Math.abs(s)) / SIDE_FADE));
        if (side <= 0) {
            return 0;
        }
        side = side * side * (3 - 2 * side);
        double h = crest(s) * profile(d);
        for (int i = 0; i < bumpS.length; i++) {
            double ds = s - bumpS[i], dd = d - bumpAhead[i];
            double r2 = (ds * ds + dd * dd) / (BUMP_WIDTH * BUMP_WIDTH);
            if (r2 < 16) {
                h = Math.max(h, bumpHeight[i] * Math.exp(-r2));
            }
        }
        return h * grow * view * side;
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
        double s = (x - originX) * -dirZ + (z - originZ) * dirX;
        return d < -REACH_BEHIND || d > 2 * scanRadius || Math.abs(s) > HALF_WIDTH + SIDE_RAGGED ? 0 : CREST_MAX;
    }

    @Override
    public Vec3 scanCenter() {
        return scanCenter;
    }

    @Override
    public double scanRadius() {
        return scanRadius;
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

    /** Spots along the moving face, near the viewer, that shake dust off as the ground rises under them. */
    @Override
    public List<Heave> heaves() {
        if (grow <= 0 || Double.isNaN(viewX)) {
            return List.of();
        }
        List<Heave> out = new java.util.ArrayList<>();
        double along = travelled + FACE / 2;
        for (double s = -HALF_WIDTH + SIDE_FADE / 2; s <= HALF_WIDTH - SIDE_FADE / 2; s += DUST_SPACING) {
            double x = originX + dirX * along - dirZ * s, z = originZ + dirZ * along + dirX * s;
            if (Math.hypot(x - viewX, z - viewZ) < Math.min(DUST_REACH, viewNear)) {
                out.add(new Heave(new Vec3(x, scanCenter.y(), z), DUST_RADIUS, DUST_RATE * grow));
            }
        }
        return out;
    }
}
