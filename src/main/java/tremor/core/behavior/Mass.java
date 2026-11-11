package tremor.core.behavior;

import tremor.core.shape.BumpParams;

/**
 * How heavy a tremor is: several tremors that have joined are one being with a whole-number mass, 1 for one that never
 * joined. The mass only changes how big its hill is drawn and how fast it crawls; everything else about it stays as
 * it is. The drawn mass may be a fraction while it grows or shrinks, so that nothing jumps in size. Plain Java; a
 * prototype, every number in it provisional.
 */
public final class Mass {
    /** A heavy hill grows no higher than this (blocks), however heavy it is. */
    public static final double MAX_HEIGHT = 8;
    /**
     * A hill shrinking to nothing keeps at least this share of its lengths: a length of 0 is no shape, and by then its
     * height, which falls faster than its lengths, is all but gone.
     */
    static final double MIN_LENGTH_SCALE = 0.3;
    /** Game ticks a hill takes to grow or shrink to a new mass (two seconds), eased at both ends ({@link #eased}). */
    public static final int FLOW_TICKS = 40;

    private Mass() {
    }

    /** The height of a hill of {@code mass}: the configured {@code height} times the square root of the mass, at most {@link #MAX_HEIGHT}. */
    public static double height(double height, double mass) {
        return Math.min(MAX_HEIGHT, height * Math.sqrt(Math.max(0, mass)));
    }

    /** How much longer and wider than one of mass 1 a hill of {@code mass} is: the cube root of the mass. */
    public static double lengthScale(double mass) {
        return Math.max(MIN_LENGTH_SCALE, Math.cbrt(Math.max(0, mass)));
    }

    /**
     * How much slower than one of mass 1 a tremor of {@code mass} crawls: one over the fourth root of the mass. One
     * lighter than 1 (a hill still growing or shrinking) crawls as one of mass 1, never faster.
     */
    public static double speedScale(double mass) {
        return 1 / Math.sqrt(Math.sqrt(Math.max(1, mass)));
    }

    /** The shape of {@code base} (one of mass 1) at {@code mass}: its height and lengths as above. */
    public static BumpParams shape(BumpParams base, double mass) {
        return base.scaled(lengthScale(mass)).withAmplitude(height(base.amplitude(), mass));
    }

    /**
     * The drawn mass {@code share} (clamped to 0..1) of the way from {@code from} to {@code to}, eased in and out, so a
     * hill starts and ends a change of size gently instead of at once.
     */
    public static double eased(double from, double to, double share) {
        double t = Math.max(0, Math.min(1, share));
        return from + (to - from) * t * t * (3 - 2 * t);
    }
}
