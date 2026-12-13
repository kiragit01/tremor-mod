package tremor.core.shape;

import tremor.core.math.Vec3;

/**
 * Shape parameters of the travelling bump (SPEC 6.1). Lengths are in blocks.
 *
 * @param amplitude  {@code A}, peak displacement along the surface normal (may be negative)
 * @param sigmaFront {@code σa} ahead of the centre ({@code a >= 0}); smaller than {@code sigmaBack} gives a steep front
 * @param sigmaBack  {@code σa} behind the centre ({@code a < 0})
 * @param sigmaSide  {@code σb}, half-width across the direction of motion
 * @param trailLag   {@code L}, how far behind the centre the trailing dip sits
 * @param trailSigma {@code σt}, length of the trailing dip
 * @param trailDepth {@code k}, depth of the trailing dip relative to {@code A} ({@code 0} disables it)
 * @param jitter     {@code ε}, noise amplitude relative to {@code A} ({@code 0} disables it)
 * @param ragged     how torn the hill is, {@code 0} (a smooth hill, every ordinary one) to {@code 1}: its outline
 *                   pulled into tongues and bays and its body cut by hollows, clefts and the grit of each block
 *                   ({@link BumpShape}); for a hill of great mass, which is many blocks across and came out as a neat
 *                   stepped pyramid without it
 * @param reach      the way its near side is drawn out toward a player it reaches for, in the world: a grown tremor's
 *                   ({@code tremor.core.behavior.Growth#stretch}), its length the stretch less 1 (0.67: that side 1.67
 *                   times as long), what of it lies along the normal not counting ({@link BumpShape}); null: none
 */
public record BumpParams(double amplitude, double sigmaFront, double sigmaBack, double sigmaSide,
                         double trailLag, double trailSigma, double trailDepth, double jitter, double ragged,
                         Vec3 reach) {

    private static final BumpParams DEFAULTS = new BumpParams(2.0, 1.6, 2.6, 2.2, 4.0, 3.0, 0.3, 0.06);

    /** @throws IllegalArgumentException if a value is non-finite or out of range */
    public BumpParams {
        if (!Double.isFinite(amplitude)) {
            throw new IllegalArgumentException("amplitude must be finite: " + amplitude);
        }
        requirePositive("sigmaFront", sigmaFront);
        requirePositive("sigmaBack", sigmaBack);
        requirePositive("sigmaSide", sigmaSide);
        requirePositive("trailSigma", trailSigma);
        requireNonNegative("trailLag", trailLag);
        requireNonNegative("trailDepth", trailDepth);
        requireNonNegative("jitter", jitter);
        if (!(ragged >= 0 && ragged <= 1)) {
            throw new IllegalArgumentException("ragged must be in 0..1: " + ragged);
        }
        if (reach != null && (!reach.isFinite() || reach.isNearZero())) {
            reach = null;
        }
    }

    /** A hill drawn out toward nobody. */
    public BumpParams(double amplitude, double sigmaFront, double sigmaBack, double sigmaSide,
                      double trailLag, double trailSigma, double trailDepth, double jitter, double ragged) {
        this(amplitude, sigmaFront, sigmaBack, sigmaSide, trailLag, trailSigma, trailDepth, jitter, ragged, null);
    }

    /** A smooth hill ({@code ragged} 0): every hill but one of great mass. */
    public BumpParams(double amplitude, double sigmaFront, double sigmaBack, double sigmaSide,
                      double trailLag, double trailSigma, double trailDepth, double jitter) {
        this(amplitude, sigmaFront, sigmaBack, sigmaSide, trailLag, trailSigma, trailDepth, jitter, 0);
    }

    /** {@code A=2.0, σfront=1.6, σback=2.6, σside=2.2, L=4.0, σt=3.0, k=0.3, ε=0.06}. */
    public static BumpParams defaults() {
        return DEFAULTS;
    }

    /**
     * Distance from the centre beyond which the deterministic part of the shape is negligible:
     * {@code max(3·max(σfront, σback, σside), k > 0 ? L + 3·σt : 0)}, and as much farther as a torn hill's outline is
     * pulled out ({@link BumpShape#warpReach}), the main part as many times as far as it is drawn out ({@link #stretch}).
     */
    public double influenceRadius() {
        double main = (3.0 * Math.max(sigmaFront, Math.max(sigmaBack, sigmaSide)) + BumpShape.warpReach(this))
                * stretch();
        double trail = trailDepth > 0 ? trailLag + 3.0 * trailSigma : 0.0;
        return Math.max(main, trail);
    }

    public BumpParams withAmplitude(double amplitude) {
        return new BumpParams(amplitude, sigmaFront, sigmaBack, sigmaSide, trailLag, trailSigma, trailDepth, jitter,
                ragged, reach);
    }

    /** The same hill drawn out toward {@code reach} ({@link #reach}; null: toward nobody). */
    public BumpParams withReach(Vec3 reach) {
        return new BumpParams(amplitude, sigmaFront, sigmaBack, sigmaSide, trailLag, trailSigma, trailDepth, jitter,
                ragged, reach);
    }

    /** How many times as long its side toward {@link #reach} is at most: 1 with none. */
    public double stretch() {
        return reach == null ? 1 : 1 + reach.length();
    }

    /**
     * The shape {@code share} (clamped to 0..1) of the way from this one to {@code to}, every length, the height and
     * the factors alike: a client draws a hill whose shape the server changes in steps (one growing or shrinking to a
     * new mass, a few ticks apart) on its way from each to the next, so that no block of it moves in steps.
     */
    public BumpParams blend(BumpParams to, double share) {
        double t = Math.max(0, Math.min(1, share));
        if (t >= 1 || equals(to)) {
            return to;
        }
        return new BumpParams(mix(amplitude, to.amplitude, t), mix(sigmaFront, to.sigmaFront, t),
                mix(sigmaBack, to.sigmaBack, t), mix(sigmaSide, to.sigmaSide, t), mix(trailLag, to.trailLag, t),
                mix(trailSigma, to.trailSigma, t), mix(trailDepth, to.trailDepth, t), mix(jitter, to.jitter, t),
                mix(ragged, to.ragged, t), to.reach);
    }

    private static double mix(double from, double to, double t) {
        return from + (to - from) * t;
    }

    /** The same hill torn by {@code ragged} (clamped to 0..1). */

    public BumpParams withRagged(double ragged) {
        return new BumpParams(amplitude, sigmaFront, sigmaBack, sigmaSide, trailLag, trailSigma, trailDepth, jitter,
                Math.max(0, Math.min(1, ragged)), reach);
    }

    /**
     * Same shape stretched by {@code sizeFactor}: all lengths ({@code σfront, σback, σside, L, σt}) are multiplied,
     * amplitude and the relative factors {@code k, ε} are kept.
     *
     * @throws IllegalArgumentException if {@code sizeFactor} is not a finite positive number
     */
    public BumpParams scaled(double sizeFactor) {
        requirePositive("sizeFactor", sizeFactor);
        return new BumpParams(amplitude, sigmaFront * sizeFactor, sigmaBack * sizeFactor, sigmaSide * sizeFactor,
                trailLag * sizeFactor, trailSigma * sizeFactor, trailDepth, jitter, ragged, reach);
    }

    /**
     * The shape lying in wait ({@link tremor.core.behavior.Ambush}), {@code share} (0..1, clamped) of the way there:
     * round (as long ahead and behind as it is wide) and {@code spread} times as wide as its widest, without the
     * trailing dip, which a bump standing still does not leave; the amplitude is kept. The same shape at 0.
     *
     * @throws IllegalArgumentException if {@code spread} is not a finite positive number
     */
    public BumpParams lurking(double share, double spread) {
        requirePositive("spread", spread);
        if (!(share > 0)) {
            return this;
        }
        double s = Math.min(1, share);
        double round = Math.max(sigmaFront, Math.max(sigmaBack, sigmaSide)) * spread;
        return new BumpParams(amplitude, sigmaFront + (round - sigmaFront) * s, sigmaBack + (round - sigmaBack) * s,
                sigmaSide + (round - sigmaSide) * s, trailLag, trailSigma, trailDepth * (1 - s), jitter, ragged, reach);

    }

    private static void requirePositive(String name, double value) {
        if (!(value > 0) || !Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite and > 0: " + value);
        }
    }

    private static void requireNonNegative(String name, double value) {
        if (!(value >= 0) || !Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite and >= 0: " + value);
        }
    }
}
