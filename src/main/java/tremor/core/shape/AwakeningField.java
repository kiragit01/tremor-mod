package tremor.core.shape;

import java.util.List;
import java.util.Objects;

import tremor.core.math.Vec3;

/**
 * One frame of the ground of an Awakening zone in the real world (SPEC 9, phase 1, and the hill a victor comes out of
 * after the hollow): the displacement along the surface normal at a point, the sum of
 * <pre>
 * breath · zoneFade(p) · swell(p)            the zone breathes, fading out at its edge (AwakeningShape#zoneFade), in
 *                                            broad uneven swells (AwakeningShape#swell) so that flat ground heaves
 * + hill · exp(-|p - focus|²/σ²)             the hill under the swallowed player, standing level from their
 * + lift                                     feet: ground under them (the low side of a step, the floor under
 *                                            shallow water) rises the more, up to LIFT blocks (#lift)
 * + Σ the same for each of the others        the hills of other players' Awakenings near ({@link Hill}), each at
 *                                            its own focus
 * + Σ Ripple.height(ring, |p - origin|, age)  a ring per step
 * </pre>
 * Distances to the hill and to the rings are measured in 3D: on a floor that is the distance along the ground, and in
 * a cave the hill closes the passage from all sides and a ring climbs the walls once it reaches them, each voxel
 * moving along its own normal. Every term is already scaled for the moment of the frame (phase progress, strength of
 * the step, release after the end). Pure math, immutable, allocation-free per query.
 * <p>
 * As a {@link GroundField} it is scanned as the zone plus the reach of the step rings around its centre (the others'
 * hills show where they rise within it), and nothing of it follows anybody; the rings show in full wherever they
 * run; its own hill that rises or settles ({@code hillSpeed}) shakes dust off its flanks.
 */
public final class AwakeningField implements GroundField {
    /**
     * At most this much more the ground under the feet of the swallowed player rises, so that the hill stands level
     * from their feet ({@link #lift}).
     */
    static final double LIFT = 3;

    /** The swells of the breathing at a point ({@link AwakeningShape#swell}, or one that remembers them). */
    @FunctionalInterface
    public interface Swells {
        double at(double x, double y, double z);
    }

    /** A ring running out from a step, as it is drawn this frame. */
    public record Ring(Vec3 origin, double ageSeconds, RippleParams params) {
        public Ring {
            Objects.requireNonNull(origin, "origin");
            Objects.requireNonNull(params, "params");
        }
    }

    /**
     * The hill of another player's Awakening, drawn with this zone's ground (several players taken near each other):
     * where it rises and its peak this frame, shaped as this one's.
     */
    public record Hill(Vec3 focus, double peak) {
        public Hill {
            Objects.requireNonNull(focus, "focus");
            requireNonNegative("peak", peak);
        }
    }

    private final AwakeningParams params;
    private final Vec3 center;
    private final double radius;
    private final double breath;
    private final double peakBreath;
    private final Vec3 focus;
    private final double hill;
    /** The hill as a {@link GroundField.Heave} while it rises or settles, else none. */
    private final List<Heave> heaves;
    /** Beyond this squared distance from the focus the hill is below a thousandth of its peak and is left out. */
    private final double hillCutSq;
    /** The hills of other players' Awakenings near. */
    private final List<Hill> others;
    private final List<Ring> rings;
    private final double[] ringX, ringY, ringZ;
    /** Squared radius of each ring's front: nothing moves at or beyond it. */
    private final double[] frontSq;
    /** Squared radius of each ring's tail, -1 while the train still covers the origin: nothing moves within it. */
    private final double[] tailSq;
    private final double maxHeight;
    private final Swells swells;

    /**
     * @param center     centre of the zone
     * @param radius     horizontal radius of the zone
     * @param breath     height of the breathing well inside the zone this frame ({@link AwakeningShape#breath}, 0 for
     *                   none); must be finite and {@code >= 0}
     * @param peakBreath highest the breathing will get from now on (for baking ahead what will rise); {@code >= 0}
     * @param focus      where the hill rises
     * @param hill       peak of the hill this frame ({@link AwakeningShape#hillPeak}, 0 for none); {@code >= 0}
     * @param rings      the step rings running this frame (inactive ones add nothing)
     * @throws IllegalArgumentException if a height or the radius is negative or not finite
     */
    public AwakeningField(AwakeningParams params, Vec3 center, double radius, double breath, double peakBreath,
                          Vec3 focus, double hill, List<Ring> rings) {
        this(params, center, radius, breath, peakBreath, focus, hill, 0, rings);
    }

    /**
     * The same, with a hill that rises or settles.
     *
     * @param hillSpeed how fast the peak of the hill moves this frame, blocks per second (above 0 rising, below 0
     *                  settling): its flanks shake dust off ({@link #heaves}); must be finite
     * @throws IllegalArgumentException if a height or the radius is negative or not finite, or the speed not finite
     */
    public AwakeningField(AwakeningParams params, Vec3 center, double radius, double breath, double peakBreath,
                          Vec3 focus, double hill, double hillSpeed, List<Ring> rings) {
        this(params, center, radius, breath, peakBreath, focus, hill, hillSpeed, rings, AwakeningShape::swell);
    }

    /**
     * The same, with the swells of the breathing taken from {@code swells} (they never change: the renderer remembers
     * them rather than work the noise out for every voxel every frame).
     */
    public AwakeningField(AwakeningParams params, Vec3 center, double radius, double breath, double peakBreath,
                          Vec3 focus, double hill, double hillSpeed, List<Ring> rings, Swells swells) {
        this(params, center, radius, breath, peakBreath, focus, hill, hillSpeed, rings, swells, List.of());
    }

    /** The same, with the hills of {@code others}' Awakenings near. */
    public AwakeningField(AwakeningParams params, Vec3 center, double radius, double breath, double peakBreath,
                          Vec3 focus, double hill, double hillSpeed, List<Ring> rings, Swells swells,
                          List<Hill> others) {
        this.others = List.copyOf(others);
        this.swells = Objects.requireNonNull(swells, "swells");
        this.params = Objects.requireNonNull(params, "params");
        this.center = Objects.requireNonNull(center, "center");
        this.focus = Objects.requireNonNull(focus, "focus");
        requireNonNegative("radius", radius);
        requireNonNegative("breath", breath);
        requireNonNegative("peakBreath", peakBreath);
        requireNonNegative("hill", hill);
        this.radius = radius;
        this.breath = breath;
        this.peakBreath = peakBreath;
        this.hill = hill;
        if (!Double.isFinite(hillSpeed)) {
            throw new IllegalArgumentException("hillSpeed must be finite: " + hillSpeed);
        }
        this.heaves = hillSpeed == 0 ? List.of() : List.of(new Heave(focus, params.hillSigma(), hillSpeed));
        double cut = params.hillSigma() * Math.sqrt(Math.log(1000));
        this.hillCutSq = cut * cut;
        this.rings = List.copyOf(rings);
        int n = this.rings.size();
        ringX = new double[n];
        ringY = new double[n];
        ringZ = new double[n];
        frontSq = new double[n];
        tailSq = new double[n];
        double max = breath + hill + (hill > 0 ? LIFT * share(hill) : 0);
        for (Hill other : this.others) {
            max += other.peak() + (other.peak() > 0 ? LIFT * share(other.peak()) : 0);
        }
        for (int i = 0; i < n; i++) {
            Ring ring = this.rings.get(i);
            RippleParams p = ring.params();
            ringX[i] = ring.origin().x();
            ringY[i] = ring.origin().y();
            ringZ[i] = ring.origin().z();
            if (!Ripple.active(p, ring.ageSeconds())) {
                frontSq[i] = 0; // no point is closer than 0: the ring adds nothing
                tailSq[i] = -1;
                continue;
            }
            double front = p.speed() * ring.ageSeconds();
            double tail = front - p.waves() * p.wavelength();
            frontSq[i] = front * front;
            tailSq[i] = tail > 0 ? tail * tail : -1;
            max += p.amplitude() * (1 - ring.ageSeconds() / p.duration());
        }
        this.maxHeight = max;
    }

    /** Displacement along the surface normal at the point. */
    @Override
    public double at(double x, double y, double z) {
        double h = 0;
        if (breath > 0) {
            double dx = x - center.x(), dz = z - center.z();
            h += breath * AwakeningShape.zoneFade(params, radius, Math.sqrt(dx * dx + dz * dz), y - center.y())
                    * swells.at(x, y, z);
        }
        h += hill(x, y, z);
        for (int i = 0, n = ringX.length; i < n; i++) {
            double dx = x - ringX[i], dy = y - ringY[i], dz = z - ringZ[i];
            double d2 = dx * dx + dy * dy + dz * dz;
            if (d2 >= frontSq[i] || d2 <= tailSq[i]) {
                continue; // ahead of the front or behind the train: still
            }
            Ring ring = rings.get(i);
            h += Ripple.height(ring.params(), Math.sqrt(d2), ring.ageSeconds());
        }
        return h;
    }

    /** The hills' own part of {@link #at} (this one's and the others'): 0 away from them, or if there are none. */
    public double hill(double x, double y, double z) {
        double h = hill(focus, hill, x, y, z);
        for (int i = 0, n = others.size(); i < n; i++) {
            Hill other = others.get(i);
            h += hill(other.focus(), other.peak(), x, y, z);
        }
        return h;
    }

    /** A hill of {@code peak} rising at {@code focus}, standing level from the feet there ({@link #lift}). */
    private double hill(Vec3 focus, double peak, double x, double y, double z) {
        if (!(peak > 0)) {
            return 0;
        }
        double dx = x - focus.x(), dz = z - focus.z(), dh2 = dx * dx + dz * dz;
        double under = focus.y() - (y + 0.5);
        double dy = levelled(focus, under, y);
        double d2 = dh2 + dy * dy;
        return d2 < hillCutSq ? AwakeningShape.hill(peak, params.hillSigma(), d2) + lift(under, dh2, share(peak)) : 0;
    }

    /**
     * How far up or down from the feet at {@code focus} a voxel counts for its hill: one over them as far as it is; one
     * up to {@link #LIFT} blocks under them as if level with them ({@link #lift}); one deeper by what it lies deeper
     * than that. Depth used not to count at all under the feet: on the edge of a cliff twenty blocks high the whole face
     * under the player was pushed out some six blocks, a buttress as tall as the cliff, and the ground at its foot
     * rose five (the review).
     */
    private static double levelled(Vec3 focus, double under, double y) {
        return under > LIFT ? -(0.5 + under - LIFT) : under > 0 ? -0.5 : y - focus.y();
    }

    /**
     * The hill stands level from the feet of the swallowed player: a voxel whose top is {@code under} blocks under
     * them (the low side of a step they stand on the edge of, the floor under shallow water; the user saw the low side
     * stay open) is measured as if level with them, and rises by that much more, up to {@link #LIFT}, fading out
     * sideways as the hill does ({@code dh2}: the squared distance across) and with the depth beyond {@link #LIFT},
     * with its {@code share} of the full hill.
     */
    private double lift(double under, double dh2, double share) {
        if (under <= 0) {
            return 0;
        }
        double sigma = params.hillSigma(), deeper = Math.max(0, under - LIFT);
        return Math.min(under, LIFT) * share * Math.exp(-(dh2 + deeper * deeper) / (sigma * sigma));
    }

    /** How far a hill of {@code peak} has risen, 0..1 of its full height. */
    private double share(double peak) {
        return params.hillHeight() > 0 ? Math.min(1, peak / params.hillHeight()) : 1;
    }

    /** Upper bound of {@code |at(p)|} anywhere: the breath, the hills and every running ring at full height. */
    @Override
    public double maxHeight() {
        return maxHeight;
    }

    /** {@link #peakBreath}: the breathing grows over the build-up, the rest comes and goes too fast to bake ahead. */
    @Override
    public double ahead(double x, double y, double z) {
        return peakBreath(x, y, z);
    }

    /**
     * Highest the breathing alone will lift the point from now on: {@code peakBreath·zoneFade(p)}. Ground where this
     * reaches the render threshold is going to rise.
     */
    public double peakBreath(double x, double y, double z) {
        double dx = x - center.x(), dz = z - center.z();
        return peakBreath * AwakeningShape.zoneFade(params, radius, Math.sqrt(dx * dx + dz * dz), y - center.y());
    }

    public AwakeningParams params() {
        return params;
    }

    public Vec3 center() {
        return center;
    }

    public double radius() {
        return radius;
    }

    /**
     * Horizontal distance from the centre within which the field can move the ground: the zone plus the farthest a
     * step ring runs out from a step at its edge ({@link Ripple#maxRadius} of {@link AwakeningParams#stepRipple}).
     * The hill rises under a player inside the zone.
     */
    public double reach() {
        return radius + Ripple.maxRadius(params.stepRipple());
    }

    /** The step rings of this frame, as given. */
    @Override
    public List<Ring> rings() {
        return rings;
    }

    /** The focus: a pillar or a ridge the hill rises on swells around the player rather than rising as a column. */
    @Override
    public Vec3 swellCenter() {
        return focus;
    }

    /** The breathing at its peak and the hill at its full height ({@link AwakeningParams#hillHeight}). */
    @Override
    public double swellAhead(double x, double y, double z) {
        double dx = x - focus.x(), dz = z - focus.z(), dh2 = dx * dx + dz * dz;
        double under = focus.y() - (y + 0.5);
        double dy = levelled(focus, under, y);
        return peakBreath(x, y, z) + AwakeningShape.hill(params.hillHeight(), params.hillSigma(), dh2 + dy * dy)
                + lift(under, dh2, 1);
    }

    /** The zone's centre. */
    @Override
    public Vec3 scanCenter() {
        return center;
    }

    /** {@link #reach}. */
    @Override
    public double scanRadius() {
        return reach();
    }

    /** {@link AwakeningParams#verticalReach}. */
    @Override
    public int scanHeight() {
        return params.verticalReach();
    }

    /** The zone stays where it started. */
    @Override
    public boolean scanFollows() {
        return false;
    }

    /** The rings run at their full height everywhere. */
    @Override
    public double ringShare(double x, double y, double z) {
        return 1;
    }

    /**
     * The hill while it rises or settles ({@code hillSpeed != 0}), as far out as it stands at {@code 1/e} of its peak
     * ({@link AwakeningParams#hillSigma}); none otherwise.
     */
    @Override
    public List<Heave> heaves() {
        return heaves;
    }

    private static void requireNonNegative(String name, double value) {
        if (!(value >= 0) || !Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite and >= 0: " + value);
        }
    }
}
