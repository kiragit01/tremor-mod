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
 * grow(age) · max( crest(s, t) · profile(d) + spires(s, d, t),  max_i bump_i(p, t) )
 * </pre>
 * where the profile rises steeply in front of the crest and falls away gently behind it, the crest wanders between
 * {@value #CREST_MIN} and {@value #CREST_MAX} blocks along the front and in time (Perlin noise), and every bump of the
 * swarm sits at its own place along the front, a slowly swinging distance ahead of the crest. Taking the highest of
 * them, rather than the sum, keeps the bound honest and lets the wall swallow a hill without growing out of it. All
 * of it grows from nothing over the first seconds, and every term is continuous in space and time, so nothing pops.
 * Away from the player it fades out toward the edge of the drawn region, so it rises out of the plain there, and it
 * fades out sideways at both ends of a front about {@code 2 HALF_WIDTH} wide, ragged. Dust is shaken off the face
 * near the viewer ({@link #heaves}). It does not go into the pool of oil round the hole: there the field is nothing;
 * it closes round it as a ring of hills along the shore that watches the player ({@link #ring}), and what is left of
 * the ridge dies away once it has passed the pool. Height does not depend on {@code y}: the plain is flat. Pure math, immutable.
 */
public final class FrontField implements GroundField {
    /** The crest wanders between these (blocks): about 34 high on average, a wall that towers over the player. */
    public static final double CREST_MIN = 26;
    public static final double CREST_MAX = 44;
    /** Width of the steep face in front of the crest (Gaussian, blocks): it towers. */
    public static final double FACE = 10;
    /** Width of the back behind the crest (Gaussian, blocks). */
    public static final double BACK = 16;
    /**
     * Narrow spires tearing the crest's silhouette: SPIRES of them, each rising up to SPIRE_MAX blocks over the crest
     * and sinking back over SPIRE_LIFE_MIN..SPIRE_LIFE_MAX seconds, then resting a while and rising again somewhere
     * else along the front (hashed); SPIRE_WIDTH_MIN..MAX wide along the front (Gaussian), SPIRE_DEPTH across it.
     */
    static final int SPIRES = 30;
    static final double SPIRE_MAX = 12, SPIRE_LIFE_MIN = 1, SPIRE_LIFE_MAX = 2;
    static final double SPIRE_WIDTH_MIN = 1.3, SPIRE_WIDTH_MAX = 2.4, SPIRE_DEPTH = 3;
    /**
     * The carpet running ahead of the wall (only looks: the chaos look draws each of its columns as a changing random
     * block): within CARPET_REACH blocks ahead of the crest the ground is lifted a hair, CARPET_LOW growing to
     * CARPET_HIGH toward the wall's foot (CARPET_FULL ahead of the crest); a column has caught it once the crest is
     * within its own distance, hashed between CARPET_FULL and CARPET_REACH, so it frays out ahead and thickens toward
     * the wall, and a caught column stays caught as the wall comes on.
     */
    // The face itself lifts the ground to a player's catching height some 18 blocks ahead of the crest, so the carpet
    // is all caught from there and frays out to 45, where a running player can see it under their feet.
    static final double CARPET_REACH = 45, CARPET_FULL = 18, CARPET_LOW = 0.12, CARPET_HIGH = 0.4, CARPET_MASK = 0.6;
    /** The highest the field can be anywhere. */
    public static final double MAX = CREST_MAX + SPIRE_MAX;
    /** Seconds the whole field takes to grow from nothing. */
    public static final double GROW_SECONDS = 3;
    /** Beyond this far ahead of the front, and this far behind it, nothing is left to draw (blocks). */
    static final double REACH_AHEAD = 46;
    static final double REACH_BEHIND = 70;
    /** The swarm runs this far ahead of the crest, the distance swinging between the two (blocks). */
    static final double SWARM_NEAR = 6;
    static final double SWARM_FAR = 22;
    /** How far along the front, either side of its origin, the swarm is scattered (blocks). */
    static final double SWARM_SPAN = 95;
    static final double BUMP_WIDTH = 5;
    static final double BUMP_MIN = 8;
    static final double BUMP_MAX = 16;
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
    /**
     * The ring round the pool: hills along the shore {@code RING_BACK} blocks back from the oil's edge, rising steeply
     * on the oil's side ({@code RING_IN}) and falling away gently outside ({@code RING_OUT}), {@code RING_FAR} high on
     * the far side from the player and {@code RING_NEAR} on the side nearest them, {@code RING_HILLS} of them round the
     * shore, twice as many toward the player; each part rises as the front comes to it, over {@code RING_RISE} blocks of
     * its travel (blocks).
     */
    static final double RING_BACK = 6, RING_IN = 3.5, RING_OUT = 6, RING_FAR = 10, RING_NEAR = 26, RING_RISE = 25;
    static final int RING_HILLS = 16;
    /** Within this far of the hole the pool and its ring shape the ground (blocks). */
    static final double POOL_REACH = PoolEdge.OUTER + PoolEdge.RAGGED + 2.4 + RING_BACK + 3 * RING_OUT;
    /** Inside the oil the field is nothing; it comes back over POOL_RAMP blocks beyond the oil's edge, from a block out. */
    static final double POOL_MARGIN = 1, POOL_RAMP = 4;
    /**
     * The travelling ridge dies away once its crest is past {@code RIDGE_DIES} blocks short of the hole (along its
     * line), over {@code RIDGE_DYING} blocks of travel: a few seconds.
     */
    static final double RIDGE_DIES = 10, RIDGE_DYING = 70;
    /** Enough for the plain's low relief over and under the scan's centre. */
    public static final int SCAN_HEIGHT = 5;

    private final double originX, originZ, dirX, dirZ, travelled, age, grow, seedZ;
    private final Vec3 scanCenter;
    private final double viewX, viewZ, scanRadius, viewNear, viewFar;
    private final double[] bumpS, bumpAhead, bumpHeight;
    /** The spires now: where along the front, how high and how wide (none at height 0). */
    private final double[] spireS, spireHeight, spireWidth;
    /** The hole (NaN: none), the pool's noise, the way the player lies from the hole and how much the ring watches. */
    private final double holeX, holeZ, poolPhase, watchAngle, watch, ridge;
    private final boolean carpet;

    /**
     * @param originX    where the front line crosses its axis when the wave starts
     * @param dirX       direction the front moves in (horizontal; normalised here)
     * @param travelled  how far the front line has moved from its origin ({@link FrontTrajectory}), never less than
     *                   before: its pace changes, it never steps back
     * @param seed       picks the swarm and the noise of the crest
     * @param ageSeconds seconds since the wave started (negative: not yet, nothing)
     * @param holeX      the hole the pool of oil lies round ({@link PoolEdge}): the wave does not go into it but rings
     *                   it; NaN for none
     * @param carpet     whether the carpet runs ahead of the wall ({@link #CARPET_REACH}): looks only
     * @param scanCenter centre of the region scanned for the ground (near the player)
     * @param viewer     where the player is: the wave fades out toward the scan's edge around it ({@link #FOLLOW},
     *                   {@link #VIEW_BAND}); null for no fading
     * @param scanRadius radius of the region scanned, more than {@code FOLLOW + VIEW_BAND}
     */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double travelled, long seed,
                      double ageSeconds, double holeX, double holeZ, boolean carpet, Vec3 scanCenter, Vec3 viewer,
                      double scanRadius) {
        this.carpet = carpet;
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
        this.holeX = holeX;
        this.holeZ = holeZ;
        this.poolPhase = PoolEdge.phase(seed);
        if (Double.isNaN(holeX) || viewer == null) {
            watchAngle = 0;
            watch = 0;
        } else {
            double px = viewer.x() - holeX, pz = viewer.z() - holeZ;
            watchAngle = Math.atan2(pz, px);
            // Right over the hole the player lies no way in particular: the ring watches all round evenly there.
            watch = smooth(Math.hypot(px, pz) / 12);
        }
        double holeAlong = Double.isNaN(holeX) ? Double.POSITIVE_INFINITY
                : (holeX - originX) * this.dirX + (holeZ - originZ) * this.dirZ;
        this.ridge = 1 - smooth((travelled - holeAlong + RIDGE_DIES) / RIDGE_DYING);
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
        spireS = new double[SPIRES];
        spireHeight = new double[SPIRES];
        spireWidth = new double[SPIRES];
        spires(seed, ageSeconds);
    }

    /**
     * Each spire slot lives in cycles of its own length: it rises and sinks over the first part of a cycle
     * (sin², so it grows and shrinks and is nothing at both ends) and rests for the rest; every cycle puts it at a new
     * hashed place along the front and gives it a new height, which changes only while it is nothing.
     */
    private void spires(long seed, double age) {
        for (int i = 0; i < SPIRES; i++) {
            long slot = mix(seed ^ (i * 0x9E3779B97F4A7C15L));
            double life = SPIRE_LIFE_MIN + (SPIRE_LIFE_MAX - SPIRE_LIFE_MIN) * unit(slot);
            double cycle = life * (1.4 + 0.8 * unit(slot >>> 7));
            double at = Math.max(0, age) / cycle + unit(slot >>> 13);
            long n = (long) Math.floor(at);
            double u = (at - n) * cycle / life;
            long h = mix(slot + n * 0xC2B2AE3D27D4EB4FL);
            double rise = u < 1 ? Math.sin(Math.PI * u) : 0;
            spireS[i] = (2 * unit(h) - 1) * (HALF_WIDTH - SIDE_FADE / 2);
            spireHeight[i] = SPIRE_MAX * (0.4 + 0.6 * unit(h >>> 9)) * rise * rise;
            spireWidth[i] = SPIRE_WIDTH_MIN + (SPIRE_WIDTH_MAX - SPIRE_WIDTH_MIN) * unit(h >>> 17);
        }
    }

    private static long mix(long h) {
        h = (h ^ (h >>> 33)) * 0xFF51AFD7ED558CCDL;
        h = (h ^ (h >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return h ^ (h >>> 33);
    }

    /** 0..1 from the low bits of a hash. */
    private static double unit(long h) {
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }

    /** How much is left of the travelling ridge: 1 until it has passed the pool, then dying away to 0. */
    public double ridge() {
        return ridge;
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
        double view = 1;
        if (!Double.isNaN(viewX)) {
            double r = Math.hypot(x - viewX, z - viewZ);
            if (r >= viewFar) {
                return 0;
            }
            double v = Math.max(0, Math.min(1, (viewFar - r) / (viewFar - viewNear)));
            view = v * v * (3 - 2 * v);
        }
        double front = ridge > 0 ? front(x, z) : 0, ring = 0;
        if (!Double.isNaN(holeX)) {
            double hx = x - holeX, hz = z - holeZ, r = Math.hypot(hx, hz);
            if (r < POOL_REACH) {
                double angle = Math.atan2(hz, hx), edge = PoolEdge.outer(angle, poolPhase);
                double dry = smooth((r - edge - POOL_MARGIN) / POOL_RAMP);
                front *= dry;
                ring = dry > 0 ? dry * ring(angle, r - edge - RING_BACK, edge) : 0;
            }
        }
        return Math.max(front * ridge, ring) * grow * view;
    }

    /**
     * Behind the crest only its gentle back is left (the swarm runs ahead, the spires stand on the crest), and from
     * this far behind even the highest crest with a spire on it lifts the ground less than the threshold of drawing.
     */
    static final double DRAWN_BEHIND = BACK * Math.sqrt(Math.log(MAX / BumpShape.RENDER_THRESHOLD));

    /**
     * The wall lifts the ground into sight only in a band across its line, {@link #DRAWN_BEHIND} behind it to
     * {@link #REACH_AHEAD} ahead and as long as the front with its ragged ends, and in the ring round the pool, both
     * inside the faded edge of the view. Taken a block wider all round, so a rounding error can never leave out a
     * column the field lifts.
     */
    @Override
    public boolean mayRaise(double minX, double minZ, double maxX, double maxZ) {
        if (grow <= 0) {
            return false;
        }
        double cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2, hx = (maxX - minX) / 2 + 1, hz = (maxZ - minZ) / 2 + 1;
        if (!Double.isNaN(viewX) && nearest(cx, cz, hx, hz, viewX, viewZ) >= viewFar) {
            return false;
        }
        if (!Double.isNaN(holeX) && nearest(cx, cz, hx, hz, holeX, holeZ) < POOL_REACH) {
            return true;
        }
        // Both measures are linear in the place, so over the box they lie within its centre's plus or minus this.
        double d = ahead(cx, cz), dReach = Math.abs(dirX) * hx + Math.abs(dirZ) * hz;
        double s = (cx - originX) * -dirZ + (cz - originZ) * dirX, sReach = Math.abs(dirZ) * hx + Math.abs(dirX) * hz;
        return ridge > 0 && d - dReach <= REACH_AHEAD && d + dReach >= -DRAWN_BEHIND
                && Math.abs(s) - sReach < HALF_WIDTH + SIDE_RAGGED;
    }

    /** Distance from a point to the nearest point of a box given by its centre and half sizes. */
    private static double nearest(double cx, double cz, double hx, double hz, double px, double pz) {
        return Math.hypot(Math.max(0, Math.abs(px - cx) - hx), Math.max(0, Math.abs(pz - cz) - hz));
    }

    /** The travelling ridge and its swarm, before the growth and the fading near the edge of the view. */
    private double front(double x, double z) {
        double d = ahead(x, z);
        if (d > REACH_AHEAD || d < -REACH_BEHIND) {
            return 0;
        }
        double s = (x - originX) * -dirZ + (z - originZ) * dirX;
        if (Math.abs(s) >= HALF_WIDTH + SIDE_RAGGED) {
            return 0;
        }
        if (along == null) {
            tabulate();
        }
        // Everything that depends only on the place along the front, from the tables (linear between their steps).
        double f = (s + HALF_WIDTH + SIDE_RAGGED) / TABLE_STEP;
        int i0 = Math.min((int) f, along[0].length - 2);
        double t = f - i0;
        double side = along[0][i0] + (along[0][i0 + 1] - along[0][i0]) * t;
        if (side <= 0) {
            return 0;
        }
        double h = (along[1][i0] + (along[1][i0 + 1] - along[1][i0]) * t) * profile(d);
        double across = d / SPIRE_DEPTH;
        if (across * across < 16) {
            h += (along[2][i0] + (along[2][i0 + 1] - along[2][i0]) * t) * Math.exp(-across * across);
        }
        if (carpet && d > 0) {
            // Hashed by the column, so a column catches the carpet whole, at its own distance; one that has not caught
            // it yet is not drawn even under the faint tail of the face, so the chaos frays out ahead.
            long c = mix((long) Math.floor(x) * 0x9E3779B97F4A7C15L ^ (long) Math.floor(z) * 0xC2B2AE3D27D4EB4FL);
            if (d < CARPET_FULL + (CARPET_REACH - CARPET_FULL) * unit(c)) {
                double near = Math.max(0, Math.min(1, (CARPET_REACH - d) / (CARPET_REACH - CARPET_FULL)));
                h = Math.max(h, CARPET_LOW + (CARPET_HIGH - CARPET_LOW) * near);
            } else if (h < CARPET_MASK) {
                h = 0;
            }
        }
        for (int i = 0; i < bumpS.length; i++) {
            double ds = s - bumpS[i], dd = d - bumpAhead[i];
            double r2 = (ds * ds + dd * dd) / (BUMP_WIDTH * BUMP_WIDTH);
            if (r2 < 16) {
                h = Math.max(h, bumpHeight[i] * Math.exp(-r2));
            }
        }
        return h * side;
    }

    /** Steps of the tables along the front (blocks): fine enough for the narrowest spire. */
    static final double TABLE_STEP = 0.25;
    /** Along the front, this frame: the sideways fade at its ends, the crest's height, the spires' height. */
    private double[][] along;

    /**
     * Fills the tables of what depends only on the place along the front, once per frame (the field is evaluated at
     * tens of thousands of columns a frame, and the noise and the spires are the costly part).
     */
    private void tabulate() {
        int n = (int) Math.ceil(2 * (HALF_WIDTH + SIDE_RAGGED) / TABLE_STEP) + 2;
        double[][] t = new double[3][n];
        for (int i = 0; i < n; i++) {
            double s = i * TABLE_STEP - HALF_WIDTH - SIDE_RAGGED;
            double edge = HALF_WIDTH + SIDE_RAGGED * PerlinNoise.noise(s / 13 + 0.41, age * 0.2, seedZ + 57.3);
            double side = Math.max(0, Math.min(1, (edge - Math.abs(s)) / SIDE_FADE));
            t[0][i] = side * side * (3 - 2 * side);
            t[1][i] = crest(s);
            double spike = 0;
            for (int k = 0; k < SPIRES; k++) {
                double w = (s - spireS[k]) / spireWidth[k];
                if (spireHeight[k] > 0 && w * w < 16) {
                    spike = Math.max(spike, spireHeight[k] * Math.exp(-w * w));
                }
            }
            t[2][i] = spike;
        }
        along = t;
    }

    /**
     * The ring at a point of the shore: {@code q} blocks outward of the line its hills stand on, at this angle round
     * the hole, whose oil reaches {@code edge} there. Its hills stand tallest and closest together on the side the
     * player is on (twice as many there, the ones between swelling up as the player comes), and follow the player
     * round smoothly;
     * each part has risen as far as the front has come to it.
     */
    private double ring(double angle, double q, double edge) {
        double w = q < 0 ? q / RING_IN : q / RING_OUT;
        if (w * w > 16) {
            return 0;
        }
        double ringR = edge + RING_BACK;
        double along = (holeX + ringR * Math.cos(angle) - originX) * dirX
                + (holeZ + ringR * Math.sin(angle) - originZ) * dirZ;
        double rise = smooth((travelled + FACE - along) / RING_RISE);
        if (rise <= 0) {
            return 0;
        }
        double off = Math.IEEEremainder(angle - watchAngle, 2 * Math.PI);
        double near = (1 + Math.cos(off)) / 2;
        near *= near * watch;
        double height = RING_FAR + (RING_NEAR - RING_FAR) * near;
        // The hills stand still; toward the player more of them swell up between, rather than sliding after them.
        double hills = 0.6 + 0.4 * Math.cos(RING_HILLS * angle) * (1 - near)
                + 0.4 * Math.cos(2 * RING_HILLS * angle) * near;
        double alive = 0.85 + 0.15 * PerlinNoise.noise(Math.cos(angle) * 3 + 0.17, Math.sin(angle) * 3 + age * 0.15,
                seedZ + 91.3);
        return height * hills * alive * Math.exp(-w * w) * rise;
    }

    private static double smooth(double v) {
        v = Math.max(0, Math.min(1, v));
        return v * v * (3 - 2 * v);
    }

    /** The highest the crest can be, times the growth. */
    @Override
    public double maxHeight() {
        return MAX * grow;
    }

    /** Everything near the front or ahead of it is about to be lifted by the wall at its highest. */
    @Override
    public double ahead(double x, double y, double z) {
        double d = ahead(x, z);
        double s = (x - originX) * -dirZ + (z - originZ) * dirX;
        if (!Double.isNaN(holeX) && Math.hypot(x - holeX, z - holeZ) < POOL_REACH) {
            return MAX;
        }
        return d < -REACH_BEHIND || d > 2 * scanRadius || Math.abs(s) > HALF_WIDTH + SIDE_RAGGED ? 0 : MAX;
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
            boolean inPool = !Double.isNaN(holeX) && Math.hypot(x - holeX, z - holeZ)
                    < PoolEdge.outer(Math.atan2(z - holeZ, x - holeX), poolPhase) + POOL_MARGIN + POOL_RAMP / 2;
            if (ridge > 0 && !inPool && Math.hypot(x - viewX, z - viewZ) < Math.min(DUST_REACH, viewNear)) {
                out.add(new Heave(new Vec3(x, scanCenter.y(), z), DUST_RADIUS, DUST_RATE * grow * ridge));
            }
        }
        return out;
    }
}
