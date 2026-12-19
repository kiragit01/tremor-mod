package tremor.core.shape;

import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import tremor.core.math.Vec3;
import tremor.core.noise.PerlinNoise;

/**
 * One frame of the wave of the wasteland: a front of ground rolling over a flat plain, with a swarm of separate hills
 * running ahead of it that it keeps swallowing and letting out again. It has no ends: it runs on along its length as
 * far as anything is drawn, and away from its axis it bends forward ({@link #lead}), round the one it comes for, so
 * there is no going round it. Along its length it is hills of unequal size run together ({@link #HEAD_CELL}), high
 * heads that lean forward with low saddles between them, its line wandering in tongues and bays: never a wall of
 * equal hills. With {@code s} where a point lies along the front and {@code d} how far it lies ahead of the front's
 * line there, now, the height is
 * <pre>
 * grow(age) · max( crest(s, t) · profile(d, s) + spires(s, d, t),  max_i bump_i(p, t) )
 * </pre>
 * where the profile rises steeply in front of the crest and falls away gently behind it, the crest stands between
 * {@value #CREST_MIN} and {@value #CREST_MAX} blocks along the front, changing slowly, and every bump of the swarm
 * sits at its own place along the front, a slowly swinging distance ahead of the crest. Taking the highest of
 * them, rather than the sum, keeps the bound honest and lets the wall swallow a hill without growing out of it. All
 * of it grows from nothing over the first seconds, and every term is continuous in space and time, so nothing pops.
 * Away from the player it fades out toward the edge of the drawn region, so it rises out of the plain there. Dust is
 * shaken off the face near the viewer ({@link #heaves}). It does not go into the pool of oil round the hole: there
 * the field is nothing; it closes round it as a ring of the same ragged hills along the shore, which watches the
 * player ({@link #ring}), and what is left of the ridge dies away once it has passed the pool. Height does not depend on {@code y}: the plain
 * is flat. Pure math, immutable.
 */
public final class FrontField implements GroundField {
    /**
     * The ridge between the heads (blocks high): {@code RIDGE} give or take {@code RIDGE_BIG} over stretches of about
     * {@code BIG_LENGTH} blocks and {@code RIDGE_SMALL} over a few blocks.
     */
    static final double RIDGE = 22, RIDGE_BIG = 5, RIDGE_SMALL = 4, BIG_LENGTH = 75;
    /**
     * The heads: the hills the front is made of, one to about every {@code HEAD_CELL} blocks of it ({@code HEAD_FILL}
     * of the stretches have one), {@code HEAD_MIN} to {@code HEAD_MAX} blocks high over the ridge, most of them
     * middling and a few great, and the higher the wider ({@code HEAD_NARROW} to {@code HEAD_WIDE}, Gaussian). A head
     * leans forward of the line by up to {@code HEAD_LEAN} blocks and its back reaches up to {@code HEAD_BACK}
     * further.
     */
    static final double HEAD_CELL = 24, HEAD_FILL = 0.8, HEAD_MIN = 8, HEAD_MAX = 26, HEAD_NARROW = 6, HEAD_WIDE = 15;
    static final double HEAD_LEAN = 7, HEAD_BACK = 8;
    /** The crest stands between these along the front (blocks): the lowest saddle, the highest head. */
    public static final double CREST_MIN = RIDGE - RIDGE_BIG - RIDGE_SMALL;
    public static final double CREST_MAX = RIDGE + RIDGE_BIG + RIDGE_SMALL + HEAD_MAX;
    /** Width of the steep face in front of the crest (Gaussian, blocks): it towers. */
    public static final double FACE = 10;
    /**
     * How far behind the crest its back reaches before it is nothing (blocks): {@code BACK} to {@code BACK + BACK_MORE}
     * along the front, and a head's further ({@link #HEAD_BACK}).
     */
    static final double BACK = 18, BACK_MORE = 6, BACK_MAX = BACK + BACK_MORE + HEAD_BACK;
    /**
     * The front's line bends forward away from its axis: by {@code BEND_SLOPE} blocks for each block out, far from the
     * axis, and rounded within about {@code BEND_ROUND} blocks of it. Where the wave begins, 200 blocks behind the
     * player, that is nearly a circle round them, so it rises out of the haze all along their side of the horizon at
     * once; one who runs off to a side runs into it.
     */
    static final double BEND_SLOPE = 0.9, BEND_ROUND = 90;
    /**
     * Along its length the line wanders ahead of the bend and behind it: by up to {@code LOBE} blocks in tongues and
     * bays some {@code LOBE_LENGTH} blocks long and {@code LOBE_SMALL} over about {@code LOBE_SMALL_LENGTH}, all of
     * it changing slowly. On the axis itself it never moves off the line.
     */
    static final double LOBE = 8, LOBE_LENGTH = 55, LOBE_SMALL = 3, LOBE_SMALL_LENGTH = 21;
    /**
     * Narrow spires tearing the crest's silhouette: one to every SPIRE_CELL blocks of the front, each rising up to
     * SPIRE_MAX blocks over the crest and sinking back over SPIRE_LIFE_MIN..SPIRE_LIFE_MAX seconds, then resting a
     * while and rising again somewhere else in its stretch (hashed); SPIRE_WIDTH_MIN..MAX wide along the front
     * (Gaussian), SPIRE_DEPTH across it.
     */
    static final double SPIRE_CELL = 6.5;
    static final double SPIRE_MAX = 12, SPIRE_LIFE_MIN = 1, SPIRE_LIFE_MAX = 2;
    static final double SPIRE_WIDTH_MIN = 1.3, SPIRE_WIDTH_MAX = 2.4, SPIRE_DEPTH = 3;
    /**
     * The carpet running ahead of the wall (only looks: the chaos look draws each of its columns as a changing random
     * block): within CARPET_REACH blocks ahead of the crest the ground is lifted a hair, CARPET_LOW growing to
     * CARPET_HIGH toward the wall's foot (CARPET_FULL ahead of the crest); a column has caught it once the crest is
     * within its own distance, hashed between CARPET_FULL and CARPET_REACH, so it frays out ahead and thickens toward
     * the wall, and a caught column stays caught as the wall comes on. It lies only where the player can see it: all
     * of it within CARPET_SEEN blocks of them, thinning out column by column to none at CARPET_UNSEEN. Beyond that
     * it lay edge-on to the eye, a block high at the most, and was a quarter of all that was drawn of a wave across
     * the horizon.
     */
    // The face itself lifts the ground to a player's catching height some 18 blocks ahead of the crest, so the carpet
    // is all caught from there and frays out to 45, where a running player can see it under their feet.
    static final double CARPET_REACH = 45, CARPET_FULL = 18, CARPET_LOW = 0.12, CARPET_HIGH = 0.4, CARPET_MASK = 0.6;
    static final double CARPET_SEEN = 70, CARPET_UNSEEN = 100;
    /** The ground this high under a player catches them ({@code Wasteland.CATCH_HEIGHT}); lower, it does not yet. */
    static final double CATCH = 1.5;

    /**
     * The wall's or a hill's height where it does not catch yet, held down: the cube of its share of {@link #CATCH},
     * so a foot that lay knee and waist high over three blocks of ground stays a hair high, under the carpet, and
     * rises to the catching height over its last block. The wave keeps a breath behind a sprint-jumper, so the
     * swarm's feet lay under and round the runner: the owner ran inside chaos blocks that caught nobody. Where it
     * catches is where it did.
     */
    static double low(double h) {
        double share = h / CATCH;
        return h >= CATCH ? h : CATCH * share * share * share;
    }

    /**
     * Round the runner the ground swells no higher than the carpet (the owner, having played: blocks stood at his
     * height and above while nothing caught him; the floor should only change, or rise a drop). The wave keeps a breath
     * behind a sprint-jumper, so a hill of the swarm in their lane stands its catching line a block or two behind them,
     * a few blocks high a step further back, and the camera behind them was inside it. The wall and its hills are held
     * down to {@link #CARPET_HIGH} within CLEAR_NEAR blocks of the viewer and come back to their own height over
     * CLEAR_RISE blocks beyond. As the ground under the viewer rises from CLEAR_FROM toward CLEAR_UNTIL, where the
     * screen starts closing ({@code Wasteland.CLOSING_HEIGHT}), the hold lets go, so the ground rises round them as the
     * screen darkens. Looks only (the client's field): the server catches where it did.
     */
    public static final double CLEAR_NEAR = 2.5, CLEAR_RISE = 4.5, CLEAR_FROM = 0.02, CLEAR_UNTIL = 0.5;

    /** The highest the field can be anywhere. */
    public static final double MAX = CREST_MAX + SPIRE_MAX;
    /** Seconds the whole field takes to grow from nothing. */
    public static final double GROW_SECONDS = 3;
    /**
     * Beyond this far ahead of the front nothing is left to draw (blocks), and where no carpet lies, beyond
     * {@code REACH_BARE}: the swarm's furthest foot; behind it, beyond its back.
     */
    static final double REACH_AHEAD = 46, REACH_BARE = 38;
    /**
     * The swarm: a hill to about every SWARM_CELL blocks of the front (SWARM_FILL of the stretches have one), each
     * running between SWARM_NEAR and SWARM_FAR blocks ahead of the crest, the distance swinging, BUMP_MIN to BUMP_MAX
     * high and BUMP_NARROW to BUMP_WIDE wide (Gaussian). A hill wider or higher than the middling one (BUMP_WIDTH wide,
     * BUMP_HIGH high) is kept as much nearer the crest as its foot reaches further, so the ground that catches a
     * runner never runs further ahead of the crest than the middling hill's does at SWARM_FAR.
     */
    static final double SWARM_CELL = 9, SWARM_FILL = 0.85;
    static final double SWARM_NEAR = 6;
    static final double SWARM_FAR = 22;
    static final double BUMP_WIDTH = 5, BUMP_NARROW = 3.5, BUMP_WIDE = 8;
    static final double BUMP_MIN = 7, BUMP_HIGH = 16, BUMP_MAX = 20;
    /** How far along the front a hill of the swarm may reach from the start of its stretch (blocks). */
    private static final double SWARM_REACH = 4 * BUMP_WIDE + 3;
    /** The largest region scanned for the ground (blocks); the client takes less with a shorter render distance. */
    public static final double MAX_SCAN_RADIUS = 200;
    /**
     * The scan's centre follows the viewer once the viewer is this far from it (blocks), and the wave fades out over
     * {@code VIEW_BAND} blocks up to this far inside the scan's edge, so it rises out of the plain as it comes into the
     * drawn region instead of being cut off there, wherever the centre lags behind the viewer.
     */
    public static final double FOLLOW = 24, VIEW_BAND = 20;
    /**
     * Dust is shaken off the moving face at points this far apart along the front, within this far of the viewer
     * (beyond it the haze hides it), each spot this wide and as busy as a hill whose peak moves a block a second.
     */
    static final double DUST_SPACING = 22, DUST_REACH = 100, DUST_RADIUS = 5, DUST_RATE = 1;
    /**
     * The ring round the pool: hills along the shore, none like the next, hashed by the scene ({@link Shore}). Their
     * line wanders between {@code RING_BACK} and {@code RING_BACK + RING_BACK_MORE} blocks back from the oil's edge;
     * they rise steeply on the oil's side (a Gaussian {@code RING_IN} to {@code RING_IN + RING_IN_MORE} wide) and fall
     * away outside over {@code RING_OUT} to {@code RING_OUT + RING_OUT_MORE} blocks. A hill stands to about every
     * {@code RING_HILL} blocks of shore, at its own place in its stretch ({@code RING_FILL} of the stretches have one,
     * so the gaps are unequal), {@code RING_SMALL} to all of the ring's height there and {@code RING_NARROW} to
     * {@code RING_WIDE} blocks wide, a thin spike by a low mound; between hills a low ridge is left, {@code RING_LOW}
     * to {@code RING_LOW + RING_LOW_MORE} of the height along the shore, so there is no way through. The ring is {@code RING_FAR} high on the far side from the player and {@code RING_NEAR} on the
     * side nearest them, where as many hills again swell up among the others ({@code RING_WATCHER} blocks of shore to
     * each); each part rises as the front comes to it, over {@code RING_RISE} blocks of its travel (blocks).
     */
    static final double RING_BACK = 5, RING_BACK_MORE = 7, RING_IN = 2.8, RING_IN_MORE = 1.8, RING_OUT = 9, RING_OUT_MORE = 6;
    static final double RING_HILL = 14, RING_WATCHER = 13, RING_FILL = 0.85, RING_SMALL = 0.25, RING_NARROW = 2.2, RING_WIDE = 6.5;
    static final double RING_LOW = 0.14, RING_LOW_MORE = 0.16, RING_FAR = 10, RING_NEAR = 26, RING_RISE = 25;
    /** The oil reaches no nearer the hole than the first of these anywhere, and no further than the second (blocks). */
    static final double POOL_LEAST = PoolEdge.OUTER - PoolEdge.RAGGED - 2.4, POOL_MOST = PoolEdge.OUTER + PoolEdge.RAGGED + 2.4;
    /** Within this far of the hole the pool and its ring shape the ground (blocks). */
    static final double POOL_REACH = POOL_MOST + 0.1 + RING_BACK + RING_BACK_MORE + RING_OUT + RING_OUT_MORE;
    /** Inside the oil the field is nothing; it comes back over POOL_RAMP blocks beyond the oil's edge, from a block out. */
    static final double POOL_MARGIN = 1, POOL_RAMP = 4;
    /**
     * The travelling ridge dies away once its crest is past {@code RIDGE_DIES} blocks short of the hole (along its
     * line), over {@code RIDGE_DYING} blocks of travel: a few seconds.
     */
    static final double RIDGE_DIES = 10, RIDGE_DYING = 70;
    /** Enough for the plain's low relief over and under the scan's centre. */
    public static final int SCAN_HEIGHT = 5;
    /**
     * A sleeping hill ({@link WaveHills}) is whole while its middle lies this far ahead of the front's line or more,
     * and gone once it lies this far behind it: the wall swallows it on its way, its face then standing higher than
     * the hill over it, so it sinks inside the wall unseen.
     */
    static final double HILL_TAKEN = 2, HILL_GONE = -10;

    private final double originX, originZ, dirX, dirZ, travelled, age, grow, seedZ;
    private final long seed;
    private final Vec3 scanCenter;
    private final double viewX, viewZ, scanRadius, viewNear, viewFar;
    /** Where the line's wandering puts it on the axis now: taken off everywhere, so the axis keeps to the line. */
    private final double wanderOnAxis;
    /** The hole (NaN: none), the pool's noise, the way the player lies from the hole and how much the ring watches. */
    private final double holeX, holeZ, poolPhase, watchX, watchZ, watch, ridge;
    /** Whether the front has gone so far past the pool that every part of the ring has risen. */
    private final boolean ringRisen;
    private final boolean carpet, clear, edge;
    /** The sleeping hills on the way this frame, or null. */
    private final WaveHills.Frame hills;
    /** How much of the hold round the viewer is on this frame ({@link #CLEAR_NEAR}); NaN until first asked. */
    private double hold = Double.NaN;

    /** As the other constructor, with nothing held down round the viewer (the server's, and the tests'). */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double travelled, long seed,
                      double ageSeconds, double holeX, double holeZ, boolean carpet, Vec3 scanCenter, Vec3 viewer,
                      double scanRadius) {
        this(originX, originZ, dirX, dirZ, travelled, seed, ageSeconds, holeX, holeZ, carpet, scanCenter, viewer,
                scanRadius, false, null);
    }

    /** As the last constructor, with no sleeping hills. */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double travelled, long seed,
                      double ageSeconds, double holeX, double holeZ, boolean carpet, Vec3 scanCenter, Vec3 viewer,
                      double scanRadius, boolean clear) {
        this(originX, originZ, dirX, dirZ, travelled, seed, ageSeconds, holeX, holeZ, carpet, scanCenter, viewer,
                scanRadius, clear, null);
    }

    /** As the next constructor, faded out toward the edge of the view. */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double travelled, long seed,
                      double ageSeconds, double holeX, double holeZ, boolean carpet, Vec3 scanCenter, Vec3 viewer,
                      double scanRadius, boolean clear, WaveHills.Frame hills) {
        this(originX, originZ, dirX, dirZ, travelled, seed, ageSeconds, holeX, holeZ, carpet, scanCenter, viewer,
                scanRadius, clear, hills, false);
    }

    /**
     * @param originX    where the front line crosses its axis when the wave starts
     * @param dirX       direction the front moves in (horizontal; normalised here)
     * @param travelled  how far the front line has moved from its origin along its axis ({@link FrontTrajectory}),
     *                   never less than before: its pace changes, it never steps back
     * @param seed       picks the heads, the swarm and the noise of the crest
     * @param ageSeconds seconds since the wave started (negative: not yet, nothing)
     * @param holeX      the hole the pool of oil lies round ({@link PoolEdge}): the wave does not go into it but rings
     *                   it; NaN for none
     * @param carpet     whether the carpet runs ahead of the wall ({@link #CARPET_REACH}): looks only
     * @param scanCenter centre of the region scanned for the ground (near the player)
     * @param viewer     where the player is: the wave fades out toward the scan's edge around it ({@link #FOLLOW},
     *                   {@link #VIEW_BAND}); null for no fading
     * @param scanRadius radius of the region scanned, more than {@code FOLLOW + VIEW_BAND}
     * @param clear      whether the ground is held down round the viewer ({@link #CLEAR_NEAR}): looks only
     * @param hills      the sleeping hills on the way this frame ({@link WaveHills}), swallowed here as the front comes;
     *                   null for none
     * @param edge       whether it stands whole up to the edge of the view and stops there, rather than fading out over
     *                   {@link #VIEW_BAND} before it: what lies beyond is drawn by other means (the client's far wave,
     *                   where the terrain the client has loaded ends nearer than the wave is drawn)
     */
    public FrontField(double originX, double originZ, double dirX, double dirZ, double travelled, long seed,
                      double ageSeconds, double holeX, double holeZ, boolean carpet, Vec3 scanCenter, Vec3 viewer,
                      double scanRadius, boolean clear, WaveHills.Frame hills, boolean edge) {
        this.edge = edge;
        this.carpet = carpet;
        this.hills = hills;
        this.clear = clear && viewer != null;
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
        this.seed = seed;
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
            watchX = watchZ = watch = 0;
        } else {
            double px = viewer.x() - holeX, pz = viewer.z() - holeZ, far = Math.hypot(px, pz);
            watchX = far > 0 ? px / far : 0;
            watchZ = far > 0 ? pz / far : 0;
            // Right over the hole the player lies no way in particular: the ring watches all round evenly there.
            watch = smooth(far / 12);
        }
        double holeAlong = Double.isNaN(holeX) ? Double.POSITIVE_INFINITY
                : (holeX - originX) * this.dirX + (holeZ - originZ) * this.dirZ;
        this.ridge = 1 - smooth((travelled - holeAlong + RIDGE_DIES) / RIDGE_DYING);
        // Past the pool's far side by all its rise takes, and by as far as the line can lag behind its axis' place.
        this.ringRisen = travelled - holeAlong > POOL_REACH + RING_RISE - FACE + 2 * (LOBE + LOBE_SMALL) + HEAD_LEAN;
        double g = Math.max(0, Math.min(1, ageSeconds / GROW_SECONDS));
        this.grow = g * g * (3 - 2 * g);
        this.seedZ = new SplittableRandom(seed).nextDouble(0, 200);
        this.wanderOnAxis = wander(0, head(0));
        if (hills != null) {
            for (int i = 0; i < WaveHills.COUNT; i++) {
                hills.cover(i, smooth((ahead(hills.x(i), hills.z(i)) - HILL_GONE) / (HILL_TAKEN - HILL_GONE)));
            }
        }
    }

    /** The sleeping hills of this frame, the wave's swallowing of them told; null if there are none. */
    public WaveHills.Frame hills() {
        return hills;
    }

    /**
     * How much slower (more than 1) or faster than the chosen pace a copy at this column changes its block in the
     * chaos look: by the sleeping hill there, if any ({@link WaveHills.Frame#churn}).
     */
    public double churn(double x, double z) {
        return hills == null ? 1 : hills.churn(x, z);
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

    /** Noise brought out to -1..1: Perlin's seldom leaves half of that. */
    private static double bound(double n) {
        return Math.max(-1, Math.min(1, n));
    }

    /** How much is left of the travelling ridge: 1 until it has passed the pool, then dying away to 0. */
    public double ridge() {
        return ridge;
    }

    /** Whether every part of the ring round the pool has risen: from then on it is the border. */
    public boolean ringClosed() {
        return ringRisen;
    }

    /**
     * How far beyond the ring's crest a point lies, out from the hole (blocks; less than 0: inside it, toward the
     * oil), or negative infinity with no pool.
     */
    public double beyondRing(double x, double z) {
        double hx = x - holeX, hz = z - holeZ;
        if (Double.isNaN(holeX) || hx == 0 && hz == 0) {
            return Double.NEGATIVE_INFINITY;
        }
        Shore shore = shore();
        double slice = Shore.slice(hx, hz);
        return Math.hypot(hx, hz) - shore.at(Shore.EDGE, slice) - shore.at(Shore.LINE, slice);
    }

    /** Where the point lies along the front: across its axis (blocks). */
    private double along(double x, double z) {
        return (x - originX) * -dirZ + (z - originZ) * dirX;
    }

    /**
     * How far the point lies ahead of the front's line where the line passes it, now (negative: behind it). The pace
     * measures the player from the wave with this, so it keeps as near one who runs beside the axis as one on it.
     */
    public double ahead(double x, double z) {
        return (x - originX) * dirX + (z - originZ) * dirZ - travelled - lead(along(x, z));
    }

    // ---- what depends only on the place along the front

    private static final int SPIRE = 0, BUMP = 1, HEAD = 2;
    /** How long a stretch of the front each kind of hill has to itself, and how many numbers say how it stands now. */
    private static final double[] STRETCH = {SPIRE_CELL, SWARM_CELL, HEAD_CELL};
    private static final int[] VALUES = {3, 4, 3};

    /**
     * The hill of a kind in stretch {@code j} of the front now, into {@code out}. Hashed by the stretch, so the front
     * is the same from wherever it is looked at, and from the server.
     */
    private void work(int kind, int j, double[] out) {
        switch (kind) {
            case SPIRE -> spire(j, out);
            case BUMP -> bump(j, out);
            default -> headOf(j, out);
        }
    }

    /**
     * A spire: where along the front, how high, how wide. It lives in cycles of its own length: it rises and sinks
     * over the first part of a cycle (sin², so it grows and shrinks and is nothing at both ends) and rests for the
     * rest; every cycle puts it at a new hashed place in its stretch and gives it a new height, which changes only
     * while it is nothing.
     */
    private void spire(int j, double[] out) {
        long slot = mix(seed ^ (j * 0x9E3779B97F4A7C15L));
        double life = SPIRE_LIFE_MIN + (SPIRE_LIFE_MAX - SPIRE_LIFE_MIN) * unit(slot);
        double cycle = life * (1.4 + 0.8 * unit(slot >>> 7));
        double at = Math.max(0, age) / cycle + unit(slot >>> 13);
        long n = (long) Math.floor(at);
        double u = (at - n) * cycle / life;
        long h = mix(slot + n * 0xC2B2AE3D27D4EB4FL);
        double rise = u < 1 ? Math.sin(Math.PI * u) : 0;
        out[0] = (j + unit(h)) * SPIRE_CELL;
        out[1] = SPIRE_MAX * (0.4 + 0.6 * unit(h >>> 9)) * rise * rise;
        out[2] = SPIRE_WIDTH_MIN + (SPIRE_WIDTH_MAX - SPIRE_WIDTH_MIN) * unit(h >>> 17);
    }

    /** A hill of the swarm: where along the front, how far ahead of the crest, how high (0: none), how wide. */
    private void bump(int j, double[] out) {
        long h = mix(seed ^ (j * 0xD1B54A32D192ED03L) ^ 0x5851F42D4C957F2DL), h2 = mix(h + 1);
        double width = BUMP_NARROW + (BUMP_WIDE - BUMP_NARROW) * unit(h >>> 7) * unit(h >>> 7);
        double height = BUMP_MIN + (BUMP_MAX - BUMP_MIN) * unit(h >>> 19);
        double sway = 0.1 + 0.2 * unit(h >>> 31), swayPhase = 2 * Math.PI * unit(h2);
        double swing = 0.15 + 0.15 * unit(h2 >>> 11), swingPhase = 2 * Math.PI * unit(h2 >>> 23);
        double bob = 0.6 + 0.6 * unit(h2 >>> 35);
        // As far ahead as a middling hill's foot would reach from SWARM_FAR, and no further.
        double far = Math.min(SWARM_FAR, SWARM_FAR + foot(BUMP_WIDTH, BUMP_HIGH) - foot(width, height));
        out[0] = (j + unit(h >>> 43)) * SWARM_CELL + 3 * Math.sin(sway * age + swayPhase);
        out[1] = SWARM_NEAR + (far - SWARM_NEAR) * (0.5 + 0.5 * Math.sin(swing * age + swingPhase));
        // A hill breathes a little as it runs.
        out[2] = unit(h) < SWARM_FILL ? height * (0.9 + 0.1 * Math.sin(bob * age + swingPhase)) : 0;
        out[3] = width;
    }

    /** How far from its middle a hill this wide and high still lifts the ground to a player's knee (blocks). */
    private static double foot(double width, double height) {
        return width * Math.sqrt(Math.log(height / 1.5));
    }

    /** A head: where along the front, how high over the ridge (0: none), how wide. */
    private void headOf(int j, double[] out) {
        long h = mix(seed ^ (j * 0xA0761D6478BD642FL) ^ 0x2545F4914F6CDD1DL), h2 = mix(h + 1);
        double size = unit(h >>> 7) * unit(h >>> 7);
        double sway = 0.05 + 0.1 * unit(h >>> 31), breath = 0.2 + 0.3 * unit(h2);
        out[0] = (j + unit(h >>> 43)) * HEAD_CELL + 2.5 * Math.sin(sway * age + 2 * Math.PI * unit(h2 >>> 11));
        out[1] = unit(h) < HEAD_FILL ? (HEAD_MIN + (HEAD_MAX - HEAD_MIN) * size)
                * (0.92 + 0.08 * Math.sin(breath * age + 2 * Math.PI * unit(h2 >>> 23))) : 0;
        out[2] = HEAD_NARROW + (HEAD_WIDE - HEAD_NARROW) * (0.6 * size + 0.4 * unit(h >>> 19));
    }

    /** The highest of the hills of a kind (heads or spires) at a place along the front, now. */
    private double highest(int kind, double s) {
        int j0 = (int) Math.floor(s / STRETCH[kind]);
        double high = 0;
        for (int j = j0 - 2; j <= j0 + 2; j++) {
            double[] hill = stretch(kind, j);
            double w = (s - hill[0]) / hill[2];
            if (hill[1] > 0 && w * w < 16) {
                high = Math.max(high, hill[1] * Math.exp(-w * w));
            }
        }
        return high;
    }

    /** How high the heads stand over the ridge at a place along the front, now. */
    private double head(double s) {
        return highest(HEAD, s);
    }

    /** The crest's height at a place along the front, now, before the growth: {@value #CREST_MIN}..{@value #CREST_MAX}. */
    private double crest(double s, double head) {
        double n = 0.7 * PerlinNoise.noise(s / 22 + 0.31, age * 0.12, seedZ)
                + 0.3 * PerlinNoise.noise(s / 7 + 0.77, age * 0.3, seedZ + 31.7);
        return RIDGE + RIDGE_BIG * bound(2 * PerlinNoise.noise(s / BIG_LENGTH + 0.19, age * 0.04, seedZ + 13.7))
                + RIDGE_SMALL * bound(1.6 * n) + head;
    }

    /** How far the line has wandered ahead of the bend at a place along the front, now: its lobes, and a head's lean. */
    private double wander(double s, double head) {
        return LOBE * bound(2 * PerlinNoise.noise(s / LOBE_LENGTH + 0.57, age * 0.03, seedZ + 44.9))
                + LOBE_SMALL * bound(1.6 * PerlinNoise.noise(s / LOBE_SMALL_LENGTH + 0.63, age * 0.11, seedZ + 71.1))
                + HEAD_LEAN * head / HEAD_MAX;
    }

    /** How far behind the crest its back reaches at a place along the front, now. */
    private double back(double s, double head) {
        return BACK + BACK_MORE * (0.5 + 0.5 * bound(2 * PerlinNoise.noise(s / 37 + 0.83, age * 0.05, seedZ + 97.3)))
                + HEAD_BACK * head / HEAD_MAX;
    }

    private static double bend(double s) {
        return BEND_SLOPE * (Math.sqrt(s * s + BEND_ROUND * BEND_ROUND) - BEND_ROUND);
    }

    private static final int LEAD = 0, CREST = 1, BACK_REACH = 2;

    /** The line's lead, the crest's height and the back's reach at a whole block along the front, into {@code out}. */
    private void grid(int i, double[] out) {
        double head = head(i);
        out[LEAD] = bend(i) + wander(i, head) - wanderOnAxis;
        out[CREST] = crest(i, head);
        out[BACK_REACH] = back(i, head);
    }

    /** Steps of the spires' table along the front (blocks): fine enough for the narrowest spire. */
    static final double TABLE_STEP = 0.25;
    private static final int STEPS = (int) Math.round(1 / TABLE_STEP);
    /**
     * This frame, along the stretch of the front that can be asked about (round the viewer, or the scan): the line's
     * lead, the crest's height and the back's reach at whole blocks from {@code tableMin} (three numbers to a block),
     * the spires' height at steps of {@link #TABLE_STEP}, and the hills of each kind by their stretches, from
     * {@code stretchMin}. Null until the field has been asked about more than {@link #UNTABLED} places: the server
     * asks about the player's own place and no other, and for that the tables cost a thousand times the answer.
     */
    private double[] smoothTable, spikeTable;
    private double[][][] stretches;
    private int tableMin, tableSize, asked;
    private static final int UNTABLED = 16;
    private final int[] stretchMin = new int[3];

    /**
     * Fills the tables of what depends only on the place along the front, once per frame (the field is evaluated at
     * tens of thousands of columns a frame, and the noise and the hills are the costly part).
     */
    private void tabulate() {
        boolean viewed = !Double.isNaN(viewX);
        double middle = viewed ? along(viewX, viewZ) : along(scanCenter.x(), scanCenter.z());
        double reach = (viewed ? viewFar : scanRadius) + 2;
        int min = (int) Math.floor(middle - reach), max = (int) Math.ceil(middle + reach);
        double[][][] st = new double[3][][];
        for (int kind = 0; kind < 3; kind++) {
            double margin = kind == BUMP ? SWARM_REACH : 0;
            int low = (int) Math.floor((min - margin) / STRETCH[kind]) - 2;
            int high = (int) Math.floor((max + margin) / STRETCH[kind]) + 2;
            st[kind] = new double[high - low + 1][VALUES[kind]];
            for (int j = low; j <= high; j++) {
                work(kind, j, st[kind][j - low]);
            }
            stretchMin[kind] = low;
        }
        stretches = st;
        double[] smooth = new double[3 * (max - min + 1)], at = new double[3];
        for (int i = min; i <= max; i++) {
            grid(i, at);
            System.arraycopy(at, 0, smooth, 3 * (i - min), 3);
        }
        double[] spike = new double[(max - min) * STEPS + 1];
        for (int k = 0; k < spike.length; k++) {
            spike[k] = highest(SPIRE, (min * STEPS + k) * TABLE_STEP);
        }
        spikeTable = spike;
        tableMin = min;
        tableSize = max - min + 1;
        smoothTable = smooth;
    }

    /** The hill of a kind in a stretch: from this frame's table, or worked out. */
    private double[] stretch(int kind, int j) {
        if (stretches != null) {
            int at = j - stretchMin[kind];
            if (at >= 0 && at < stretches[kind].length) {
                return stretches[kind][at];
            }
        }
        double[] out = new double[VALUES[kind]];
        work(kind, j, out);
        return out;
    }

    /**
     * The line's lead, the crest's height and the back's reach at a place along the front, into {@code out}: straight
     * between their values at the whole blocks either side, from the table where it reaches, worked out anywhere
     * else, the same either way.
     */
    private void smoothAt(double s, double[] out) {
        double f = Math.floor(s), u = s - f;
        int i = 3 * ((int) f - tableMin);
        if (smoothTable != null && i >= 0 && i < 3 * (tableSize - 1)) {
            double[] t = smoothTable;
            for (int k = 0; k < 3; k++) {
                out[k] = t[i + k] + (t[i + 3 + k] - t[i + k]) * u;
            }
        } else {
            double[] a = new double[3], b = new double[3];
            grid((int) f, a);
            grid((int) f + 1, b);
            for (int k = 0; k < 3; k++) {
                out[k] = a[k] + (b[k] - a[k]) * u;
            }
        }
    }

    /**
     * How far ahead of where it stands on its axis the front's line stands {@code s} blocks along it, now: the bend
     * forward ({@link #BEND_SLOPE}), the wandering ({@link #LOBE}) and the heads' lean; nothing on the axis.
     */
    public double lead(double s) {
        double f = Math.floor(s);
        int i = 3 * ((int) f - tableMin);
        if (smoothTable != null && i >= 0 && i < 3 * (tableSize - 1)) {
            return smoothTable[i] + (smoothTable[i + 3] - smoothTable[i]) * (s - f);
        }
        double[] at = new double[3];
        smoothAt(s, at);
        return at[LEAD];
    }

    /** The spires' height over the crest at a place along the front, straight between the table's steps. */
    private double spikes(double s) {
        double f = Math.floor(s / TABLE_STEP), u = s / TABLE_STEP - f;
        int k = (int) f - tableMin * STEPS;
        double a, b;
        if (spikeTable != null && k >= 0 && k + 1 < spikeTable.length) {
            a = spikeTable[k];
            b = spikeTable[k + 1];
        } else {
            a = highest(SPIRE, f * TABLE_STEP);
            b = highest(SPIRE, (f + 1) * TABLE_STEP);
        }
        return a + (b - a) * u;
    }

    @Override
    public double at(double x, double y, double z) {
        return at(x, z, carpet, clear, true);
    }

    /**
     * The field at a column with the sleeping hills' ground left out: the wave's own, which catches, where a hill's only
     * touches ({@code Wasteland}).
     */
    public double waveAt(double x, double z) {
        return at(x, z, carpet, clear, false);
    }

    /**
     * The field at a column, with the carpet or without it (the server measures a player without it), held down round
     * the viewer or not, with the sleeping hills or without them.
     */
    private double at(double x, double z, boolean withCarpet, boolean held, boolean withHills) {
        if (grow <= 0) {
            return 0;
        }
        double view = 1, seen = 0;
        if (!Double.isNaN(viewX)) {
            // (Squares first: this is asked for tens of thousands of columns a frame.)
            seen = (x - viewX) * (x - viewX) + (z - viewZ) * (z - viewZ);
            if (seen >= viewFar * viewFar) {
                return 0;
            }
            if (seen > viewNear * viewNear && !edge) {
                double v = (viewFar - Math.sqrt(seen)) / (viewFar - viewNear);
                view = v * v * (3 - 2 * v);
            }
        }
        double dry = 1, ring = 0;
        if (!Double.isNaN(holeX)) {
            double hx = x - holeX, hz = z - holeZ, r2 = hx * hx + hz * hz;
            if (r2 < POOL_REACH * POOL_REACH) {
                if (r2 <= POOL_LEAST * POOL_LEAST) {
                    return 0; // in the oil wherever its edge wanders
                }
                Shore shore = shore();
                double r = Math.sqrt(r2), slice = Shore.slice(hx, hz), edge = shore.at(Shore.EDGE, slice);
                dry = smooth((r - edge - POOL_MARGIN) / POOL_RAMP);
                if (dry <= 0) {
                    return 0;
                }
                ring = dry * ring(shore, slice, r - edge, hx / r, hz / r, x, z);
            }
        }
        double front = ridge > 0 ? front(x, z, seen, withCarpet) * dry * ridge : 0;
        if (hills != null && withHills) {
            front = Math.max(front, hills.at(x, z) * dry);
        }
        if (held && front > CARPET_HIGH && seen < (CLEAR_NEAR + CLEAR_RISE) * (CLEAR_NEAR + CLEAR_RISE) && hold() > 0) {
            double keep = 1 - hold * (1 - smooth((Math.sqrt(seen) - CLEAR_NEAR) / CLEAR_RISE));
            front = CARPET_HIGH + (front - CARPET_HIGH) * keep;
        }
        return Math.max(front, ring) * grow * view;
    }

    /** All of the hold round the viewer while the ground under them, as the server measures it, is low; then none. */
    private double hold() {
        if (Double.isNaN(hold)) {
            hold = 1 - smooth((at(viewX, viewZ, false, false, true) - CLEAR_FROM) / (CLEAR_UNTIL - CLEAR_FROM));
        }
        return hold;
    }

    /**
     * The wall lifts the ground into sight only in a band along its line, from the end of its back behind it to
     * {@link #REACH_AHEAD} ahead, and in the ring round the pool, both inside the faded edge of the view. Taken a
     * block wider all round, so a rounding error can never leave out a column the field lifts.
     */
    @Override
    public boolean mayRaise(double minX, double minZ, double maxX, double maxZ) {
        if (grow <= 0) {
            return false;
        }
        double cx = (minX + maxX) / 2, cz = (minZ + maxZ) / 2, hx = (maxX - minX) / 2 + 1, hz = (maxZ - minZ) / 2 + 1;
        double seen = Double.isNaN(viewX) ? 0 : nearest(cx, cz, hx, hz, viewX, viewZ);
        if (seen >= viewFar) {
            return false;
        }
        if (hills != null && hills.mayRaise(cx - hx, cz - hz, cx + hx, cz + hz)) {
            return true;
        }
        boolean pool = !Double.isNaN(holeX) && nearest(cx, cz, hx, hz, holeX, holeZ) < POOL_REACH;
        if (pool && ringRisen) {
            return true;
        }
        if (ridge <= 0 && !pool) {
            return false;
        }
        if (smoothTable == null) {
            tabulate();
        }
        // Both measures are linear in the place, so over the box they lie within its centre's plus or minus this.
        double a = (cx - originX) * dirX + (cz - originZ) * dirZ - travelled, aReach = Math.abs(dirX) * hx + Math.abs(dirZ) * hz;
        double s = along(cx, cz), sReach = Math.abs(dirZ) * hx + Math.abs(dirX) * hz;
        int from = (int) Math.floor(s - sReach) - tableMin, to = (int) Math.ceil(s + sReach) - tableMin;
        if (from < 0 || to >= tableSize) {
            return true;
        }
        // The line is straight between the whole blocks, so along the box's stretch of it its lead lies between the
        // least and the most of theirs; and its back reaches no further than the furthest of theirs.
        double least = Double.POSITIVE_INFINITY, most = Double.NEGATIVE_INFINITY, back = 0;
        for (int i = 3 * from; i <= 3 * to; i += 3) {
            least = Math.min(least, smoothTable[i + LEAD]);
            most = Math.max(most, smoothTable[i + LEAD]);
            back = Math.max(back, smoothTable[i + BACK_REACH]);
        }
        // Before it has closed, the ring has risen only where the front has come within FACE of it (ring's rise): the
        // pool's ground far ahead of the front was worked out for nothing, column by column, all the way to the oil.
        if (pool && a - aReach - most < FACE) {
            return true;
        }
        return ridge > 0 && a - aReach - most <= (carpet && seen < CARPET_UNSEEN ? REACH_AHEAD : REACH_BARE)
                && a + aReach - least >= -back;
    }

    /** Distance from a point to the nearest point of a box given by its centre and half sizes. */
    private static double nearest(double cx, double cz, double hx, double hz, double px, double pz) {
        return Math.hypot(Math.max(0, Math.abs(px - cx) - hx), Math.max(0, Math.abs(pz - cz) - hz));
    }

    /**
     * The travelling ridge and its swarm, before the growth and the fading near the edge of the view, at a column
     * {@code seen} blocks squared from the viewer.
     */
    private double front(double x, double z, double seen, boolean withCarpet) {
        if (smoothTable == null && ++asked > UNTABLED) {
            tabulate();
        }
        double s = along(x, z), a = (x - originX) * dirX + (z - originZ) * dirZ - travelled;
        double f = Math.floor(s), u = s - f, lead, crest, back;
        int i = 3 * ((int) f - tableMin);
        if (i >= 0 && i < 3 * (tableSize - 1)) {
            double[] t = smoothTable;
            lead = t[i] + (t[i + 3] - t[i]) * u;
            crest = t[i + 1] + (t[i + 4] - t[i + 1]) * u;
            back = t[i + 2] + (t[i + 5] - t[i + 2]) * u;
        } else {
            double[] at = new double[3];
            smoothAt(s, at);
            lead = at[LEAD];
            crest = at[CREST];
            back = at[BACK_REACH];
        }
        double d = a - lead;
        if (d > REACH_AHEAD || d <= -back) {
            return 0;
        }
        double h;
        if (d >= 0) {
            // Steep in front of the crest (a Gaussian, FACE wide): it towers.
            h = crest * Math.exp(-d * d / (FACE * FACE));
        } else {
            // Gentle behind it, and nothing at all from the end of its back on: no skirt a hair high to be drawn.
            double w = 1 - d * d / (back * back);
            h = crest * w * w;
        }
        double across = d / SPIRE_DEPTH;
        if (across * across < 16) {
            h += spikes(s) * Math.exp(-across * across);
        }
        h = low(h);
        if (withCarpet && d > 0) {
            // Hashed by the column, so a column catches the carpet whole, at its own distance; one that has not caught
            // it yet is not drawn even under the faint tail of the face, so the chaos frays out ahead.
            long c = mix((long) Math.floor(x) * 0x9E3779B97F4A7C15L ^ (long) Math.floor(z) * 0xC2B2AE3D27D4EB4FL);
            if (d < CARPET_FULL + (CARPET_REACH - CARPET_FULL) * unit(c) && (seen <= CARPET_SEEN * CARPET_SEEN
                    || unit(c >>> 24) * (CARPET_UNSEEN - CARPET_SEEN) < CARPET_UNSEEN - Math.sqrt(seen))) {
                double near = Math.max(0, Math.min(1, (CARPET_REACH - d) / (CARPET_REACH - CARPET_FULL)));
                h = Math.max(h, CARPET_LOW + (CARPET_HIGH - CARPET_LOW) * near);
            } else if (h < CARPET_MASK) {
                h = 0;
            }
        }
        if (d > SWARM_NEAR - 4 * BUMP_WIDE) {
            int j1 = (int) Math.floor((s + SWARM_REACH - SWARM_CELL) / SWARM_CELL);
            for (int j = (int) Math.floor((s - SWARM_REACH) / SWARM_CELL); j <= j1; j++) {
                double[] b = stretch(BUMP, j);
                double ds = s - b[0], dd = d - b[1], reach = 16 * b[3] * b[3], r2 = ds * ds + dd * dd;
                if (r2 < reach) {
                    h = Math.max(h, low(b[2] * Math.exp(-16 * r2 / reach)));
                }
            }
        }
        return h;
    }

    /**
     * The ring at a point of the shore, {@code out} blocks beyond the oil's edge in the slice of the circle round the
     * hole that lies the way {@code (wayX, wayZ)} from it. Its hills stand still; it is tallest on the side the player
     * is on, where more of them swell up among the others as the player comes, rather than sliding after them; each
     * part has risen as far as the front has come to it.
     */
    private double ring(Shore shore, double slice, double out, double wayX, double wayZ, double x, double z) {
        double q = out - shore.at(Shore.LINE, slice), profile;
        if (q < 0) {
            double w = q / shore.at(Shore.IN, slice);
            profile = Math.exp(-w * w);
        } else {
            // Nothing at all from the end of its outer slope on, as the wall's back.
            double w = 1 - q * q / (shore.at(Shore.OUT, slice) * shore.at(Shore.OUT, slice));
            if (w <= 0) {
                return 0;
            }
            profile = w * w;
        }
        double rise = 1;
        if (!ringRisen) {
            if (smoothTable == null && ++asked > UNTABLED) {
                tabulate();
            }
            rise = smooth((FACE - ahead(x, z)) / RING_RISE);
            if (rise <= 0) {
                return 0;
            }
        }
        double near = (1 + wayX * watchX + wayZ * watchZ) / 2;
        near *= near * watch;
        double height = RING_FAR + (RING_NEAR - RING_FAR) * near;
        double hills = Math.max(shore.at(Shore.HILLS, slice), near * shore.at(Shore.WATCHERS, slice));
        double alive = 0.85 + 0.15 * PerlinNoise.noise(wayX * 3 + 0.17, wayZ * 3 + age * 0.15, seedZ + 91.3);
        return height * hills * alive * profile * rise;
    }

    /** The shore of this scene's pool, looked up once a frame ({@link #SHORES}). */
    Shore shore() {
        Shore s = shore;
        if (s == null) {
            shore = s = SHORES.computeIfAbsent(seed, Shore::new);
        }
        return s;
    }

    /** This frame's shore, once asked for; null before. */
    private Shore shore;

    /**
     * The scenes' shores by their seeds: each is the same every frame and takes a while to work out. One kept for the
     * last scene asked about was thrown away and worked out again at every turn between two scenes at once: two runs
     * of the trial on a server, or on a world opened to LAN whose own client draws one of them (the server thread and
     * the render thread taking turns). The few asked about last are kept.
     */
    private static final java.util.Map<Long, Shore> SHORES = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Long, Shore> eldest) {
                    return size() > SHORES_KEPT;
                }
            });
    private static final int SHORES_KEPT = 8;

    /**
     * The shore of a scene's pool, slice by slice of the circle round the hole ({@link #slice}): how far the oil
     * reaches, and the ring's hills there, all hashed by the scene's seed and none of it changing while it lasts.
     */
    static final class Shore {
        static final int SLICES = 2048;
        /** In a slice: the oil's edge, the ring's line beyond it, its widths inside and outside, its hills' heights. */
        static final int EDGE = 0, LINE = 1, IN = 2, OUT = 3, HILLS = 4, WATCHERS = 5, VALUES = 6;
        /** About how far from the hole the ring stands: the hills' spacing along the shore is reckoned there. */
        static final double RADIUS = PoolEdge.OUTER + RING_BACK + RING_BACK_MORE / 2;

        final long seed;
        private final double[] table = new double[SLICES * VALUES];

        Shore(long seed) {
            this.seed = seed;
            double phase = PoolEdge.phase(seed);
            double[] angle = new double[SLICES];
            for (int i = 0; i < SLICES; i++) {
                // The way a slice lies from the hole: slice() the other way round.
                double p = i * 4.0 / SLICES, d = p < 2 ? p - 1 : 3 - p;
                angle[i] = Math.atan2(p < 2 ? 1 - Math.abs(d) : Math.abs(d) - 1, d);
                int at = i * VALUES;
                // A hair beyond where the oil is laid, so that a slice's edge is never inside the oil between two.
                table[at + EDGE] = PoolEdge.outer(angle[i], phase) + 0.1;
                table[at + LINE] = RING_BACK + RING_BACK_MORE * (0.5 + 0.5 * PoolEdge.ragged(angle[i], phase + 61, 4.3));
                table[at + IN] = RING_IN + RING_IN_MORE * (0.5 + 0.5 * PoolEdge.ragged(angle[i], phase + 83, 5.7));
                table[at + OUT] = RING_OUT + RING_OUT_MORE * (0.5 + 0.5 * PoolEdge.ragged(angle[i], phase + 97, 3.1));
                table[at + HILLS] = RING_LOW + RING_LOW_MORE * (0.5 + 0.5 * PoolEdge.ragged(angle[i], phase + 113, 9.3));
            }
            hills(angle, HILLS, RING_HILL, seed ^ 0x6A09E667F3BCC909L);
            hills(angle, WATCHERS, RING_WATCHER, seed ^ 0xBB67AE8584CAA73BL);
        }

        /**
         * Hills round the shore, one to about every {@code spacing} blocks of it, each at its own place in its
         * stretch, of its own height and width (the higher the wider), some stretches left empty: the highest of
         * them in every slice.
         */
        private void hills(double[] angle, int value, double spacing, long salt) {
            int count = (int) Math.round(2 * Math.PI * RADIUS / spacing);
            for (int k = 0; k < count; k++) {
                long h = mix(salt + k * 0x9E3779B97F4A7C15L);
                if (unit(h) >= RING_FILL) {
                    continue;
                }
                double middle = (k + unit(h >>> 11)) * 2 * Math.PI / count, size = unit(h >>> 23);
                // A hill's width is its own, whatever its height: thin spikes stand by low mounds.
                double high = RING_SMALL + (1 - RING_SMALL) * size;
                double wide = RING_NARROW + (RING_WIDE - RING_NARROW) * unit(h >>> 37);
                for (int i = 0; i < SLICES; i++) {
                    double w = Math.IEEEremainder(angle[i] - middle, 2 * Math.PI) * RADIUS / wide;
                    if (w * w < 16) {
                        table[i * VALUES + value] = Math.max(table[i * VALUES + value], high * Math.exp(-w * w));
                    }
                }
            }
        }

        /**
         * Which slice a point lies in, 0 to {@link #SLICES} round the hole and on without a break: not its angle but
         * {@code x / (|x| + |z|)} stitched round, which grows with the angle and costs no arctangent.
         */
        static double slice(double x, double z) {
            double p = x / (Math.abs(x) + Math.abs(z));
            return (z < 0 ? 3 - p : 1 + p) * (SLICES / 4.0);
        }

        /** One of the shore's values at a place round it, straight between its slices. */
        double at(int value, double slice) {
            int i = (int) slice;
            double a = table[(i & SLICES - 1) * VALUES + value], b = table[(i + 1 & SLICES - 1) * VALUES + value];
            return a + (b - a) * (slice - i);
        }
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

    /**
     * Everything near the front or ahead of it is about to be lifted by the wall at its highest. Told by the bend alone,
     * the line's wandering taken as far as it can go either way: the exact line costs its noise wherever the frame's
     * table does not reach, and the renderer asks this of every column of a new scan that it has not baked (some
     * 40 ms in one frame once the wave had passed, the ground behind it never baked).
     */
    @Override
    public double ahead(double x, double y, double z) {
        double hx = x - holeX, hz = z - holeZ;
        if (!Double.isNaN(holeX) && hx * hx + hz * hz < POOL_REACH * POOL_REACH) {
            return MAX;
        }
        double d = (x - originX) * dirX + (z - originZ) * dirZ - travelled - bend(along(x, z));
        return d + WANDER_MOST < -BACK_MAX || d - WANDER_MOST > 2 * scanRadius ? 0 : MAX;
    }

    /** The most the line's wandering ({@link #wander}, less that on the axis) can put it off its bend, either way. */
    private static final double WANDER_MOST = 2 * (LOBE + LOBE_SMALL + HEAD_LEAN);

    @Override
    public Vec3 scanCenter() {
        return scanCenter;
    }

    @Override
    public double scanRadius() {
        return scanRadius;
    }

    /** How far from the viewer the wave is drawn (blocks): past it, nothing. */
    public double viewFar() {
        return viewFar;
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
        if (hills != null) {
            out.addAll(hills.heaves(scanCenter.y()));
        }
        if (ridge <= 0) {
            return out;
        }
        double reach = Math.min(DUST_REACH, viewNear), middle = along(viewX, viewZ);
        for (double s = Math.ceil((middle - reach) / DUST_SPACING) * DUST_SPACING; s <= middle + reach; s += DUST_SPACING) {
            double along = travelled + lead(s) + FACE / 2;
            double x = originX + dirX * along - dirZ * s, z = originZ + dirZ * along + dirX * s;
            boolean inPool = !Double.isNaN(holeX) && Math.hypot(x - holeX, z - holeZ)
                    < PoolEdge.outer(Math.atan2(z - holeZ, x - holeX), poolPhase) + POOL_MARGIN + POOL_RAMP / 2;
            if (!inPool && Math.hypot(x - viewX, z - viewZ) < reach) {
                out.add(new Heave(new Vec3(x, scanCenter.y(), z), DUST_RADIUS, DUST_RATE * grow * ridge));
            }
        }
        return out;
    }
}
