package tremor.core.behavior;

/**
 * The pure rules of the police prototype (the user, 2026-11-12): a huge tremor ({@link Mass#HUGE}) that cannot get into
 * narrow places emits small tremors, its police, that comb the ground near it. Plain Java; every number in it is
 * provisional.
 */
public final class PoliceRules {
    /** At most this many police of one huge tremor are out at a time... */
    public static final int MAX_OUT = 3;
    /** ...coming out one at a time, this many game ticks apart (0.75 s). */
    public static final int INTERVAL_TICKS = 15;
    /** A police combs the ground around a point this far from the huge one at the least (blocks)... */
    static final double COMB_MIN = 6;
    /** ...and at the most. */
    static final double COMB_MAX = 12;
    /** The golden angle (radians): each next police heads off this far round from the last, never twice the same way. */
    static final double TURN = Math.PI * (3 - Math.sqrt(5));
    /** ...give or take this much by chance (radians), so that no two squads go out alike. */
    static final double TURN_JITTER = Math.toRadians(20);

    private PoliceRules() {
    }

    /**
     * Where the police number {@code index} (0 for the first out) of a huge tremor at {@code x, z} combs the ground: in
     * a direction of its own, round from {@code base} (radians) by the golden angle per police and a little by chance
     * ({@code turn}, 0..1), {@link #COMB_MIN} to {@link #COMB_MAX} blocks out ({@code far}, 0..1). Returns
     * {@code {x, z}}.
     */
    public static double[] combPoint(double x, double z, int index, double base, double turn, double far) {
        double angle = base + index * TURN + (turn * 2 - 1) * TURN_JITTER;
        double distance = COMB_MIN + (COMB_MAX - COMB_MIN) * Math.max(0, Math.min(1, far));
        return new double[]{x + Math.cos(angle) * distance, z + Math.sin(angle) * distance};
    }
}
